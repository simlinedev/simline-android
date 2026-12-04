package dev.simline.app.sms

import dev.simline.app.link.DeviceFrame
import dev.simline.app.link.ServerFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/**
 * The outbound queue, the per-part result folding and the inbound outbox, all persisted in
 * one [SmsState] document. Guarantees (the server's protocol, "Message lifecycle"):
 *
 *  - A `send` is acked only after it is on disk (acked then dropped).
 *  - One final status per message, never one per part . `sent` once every part left
 *    the radio, `delivered` only when every part has a COMPLETE report , `failed` as soon
 *    as any part fails. A newer `attempt` replaces an older one .
 *  - A message is marked as handed to the radio *before* SmsManager is called, so a crash can
 *    never cause a double send. After a restart, a message whose sent callbacks the radio no
 *    longer holds is failed with RADIO_RESULT_LOST: exactly one final status.
 *  - Status frames sit in a persisted outbox until handed to a socket, and are re-sent after
 *    a reconnect within [RESEND_WINDOW_MS] (the protocol has no status ack; the server
 *    ignores duplicates).
 *
 * While [SmsState.sendingPaused] is set (the Home switch), sends are accepted and queued but
 * not handed to the radio; resuming drains the queue within the rate limit.
 *
 * All public operations are serialized by a mutex. Pure JVM: no Android APIs here.
 */
class SmsEngine(
    private val store: SmsStateStore,
    private val radio: Radio,
    val sims: SimResolver,
    /** The live socket, or null. Returns false when the frame could not be handed off. */
    private val link: () -> ((DeviceFrame) -> Boolean)?,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String, Throwable?) -> Unit = { _, _ -> },
    /**
     * Told what happened after each persisted change (for the Home activity feed). Called
     * under the engine lock: must be quick and must not call back into the engine.
     */
    private val activity: (List<SmsActivity>) -> Unit = {},
) {
    private val mutex = Mutex()
    @Volatile private var state: SmsState? = null
    private val states = MutableStateFlow(SmsState())

    /** Last persisted state (empty until loaded). For UI and heartbeat. */
    val snapshot: SmsState get() = state ?: SmsState()

    /** [snapshot] as a flow: queue depth, sending paused, rate. */
    val stateFlow: StateFlow<SmsState> = states.asStateFlow()

    // ── Server frames ────────────────────────────────────────────────────────

    suspend fun onSend(frame: ServerFrame.Send): Unit = mutex.withLock {
        var s = loadLocked()
        val now = clock()
        val existing = s.outbound[frame.id]
        if (existing != null && existing.attempt >= frame.attempt) {
            // Re-dispatch of something we already hold (our ack was lost): ack again, nothing else.
            sendFrame(DeviceFrame.Ack(frame.id))
            return
        }
        val expiresAt = runCatching { Instant.parse(frame.expiresAt).toEpochMilli() }.getOrNull()
        val message = OutboundMessage(
            id = frame.id,
            to = frame.to,
            body = frame.body,
            simSlot = frame.simSlot,
            attempt = frame.attempt,
            expiresAtMs = expiresAt ?: 0L,
            seq = s.nextSeq,
            acceptedAtMs = now,
        )
        s = s.copy(nextSeq = s.nextSeq + 1).put(message)
        val rejection = when {
            expiresAt == null -> SmsErrors.INVALID_EXPIRES_AT
            frame.body.length > MAX_BODY_LENGTH -> SmsErrors.BODY_TOO_LONG
            frame.body.isEmpty() -> SmsErrors.EMPTY_BODY
            else -> null
        }
        if (rejection != null) {
            // Never a silent drop: accepted, then a failed status with the reason.
            s = s.finish(message.copy(parts = partCount(frame.body)), FAILED, rejection, now)
        }
        commit(s) // persisted before the ack
        sendFrame(DeviceFrame.Ack(frame.id))
        flushLocked()
    }

    /** Cancels a message that has not been handed to the radio. Later phases cannot be unsent. */
    suspend fun onCancel(id: String): Unit = mutex.withLock {
        val s = loadLocked()
        val m = s.outbound[id]?.takeIf { it.phase == OutboundPhase.QUEUED } ?: return
        commit(s.finish(m.copy(parts = partCount(m.body)), FAILED, SmsErrors.CANCELLED, clock()))
        flushLocked()
    }

    suspend fun onConfig(sendRatePerMinute: Int): Unit = mutex.withLock {
        val s = loadLocked()
        val rate = sendRatePerMinute.coerceAtLeast(1)
        if (s.sendRatePerMinute != rate) commit(s.copy(sendRatePerMinute = rate))
    }

    /** The Home switch. Persisted, so a paused phone stays paused after a restart. */
    suspend fun setSendingPaused(paused: Boolean) {
        mutex.withLock {
            val s = loadLocked()
            if (s.sendingPaused != paused) commit(s.copy(sendingPaused = paused))
        }
        poke() // resuming: drain the queue now
    }

    // ── Radio results ────────────────────────────────────────────────────────

    suspend fun onSentResult(id: String, attempt: Int, part: Int, ok: Boolean, errorCode: String?): Unit =
        mutex.withLock {
            var s = loadLocked()
            val m = s.inFlight(id, attempt, part) ?: return
            val now = clock()
            if (!ok) {
                // A failure for a part that was already reported sent is a contradiction; ignore it.
                if (m.phase == OutboundPhase.RADIO && part !in m.sentParts) {
                    s = s.finish(m, FAILED, errorCode ?: "RESULT_ERROR_UNKNOWN", now)
                    commit(s)
                    flushLocked()
                }
                return
            }
            if (part in m.sentParts) return
            s = s.advance(m.copy(sentParts = m.sentParts + part), now)
            commit(s)
            flushLocked()
        }

    suspend fun onDeliveryReport(id: String, attempt: Int, part: Int, outcome: DeliveryOutcome): Unit =
        mutex.withLock {
            var s = loadLocked()
            val m = s.inFlight(id, attempt, part) ?: return
            val now = clock()
            s = when (outcome) {
                DeliveryOutcome.Pending -> return
                is DeliveryOutcome.Failed -> s.finish(m, FAILED, outcome.errorCode, now)
                DeliveryOutcome.Complete -> {
                    if (part in m.deliveredParts) return
                    // A delivery report implies the part was sent.
                    s.advance(m.copy(sentParts = m.sentParts + part, deliveredParts = m.deliveredParts + part), now)
                }
            }
            commit(s)
            flushLocked()
        }

    // ── Queue ────────────────────────────────────────────────────────────────

    /**
     * Expires, times out and hands queued messages to the radio within each SIM's rate limit.
     * Returns when it next needs to run (epoch ms), or null if nothing is waiting on time.
     */
    suspend fun pump(): Long? = mutex.withLock {
        var s = loadLocked()
        val now = clock()
        var next: Long? = null
        fun wakeAt(t: Long) { next = next?.let { minOf(it, t) } ?: t }

        // Expiry, timeouts and housekeeping.
        for (m in s.outbound.values) {
            when (m.phase) {
                OutboundPhase.QUEUED ->
                    if (m.expiresAtMs <= now) s = s.finish(m.copy(parts = partCount(m.body)), FAILED, SmsErrors.EXPIRED, now)
                OutboundPhase.RADIO -> {
                    val deadline = (m.radioAtMs ?: now) + SENT_RESULT_TIMEOUT_MS
                    if (deadline <= now) s = s.finish(m, FAILED, SmsErrors.RADIO_RESULT_TIMEOUT, now) else wakeAt(deadline)
                }
                OutboundPhase.SENT -> {
                    // Many carriers never send delivery reports; `sent` stays the final word.
                    val deadline = (m.radioAtMs ?: now) + DELIVERY_WAIT_MS
                    if (deadline <= now) s = s.close(m, now) else wakeAt(deadline)
                }
                OutboundPhase.DONE ->
                    if ((m.finishedAtMs ?: now) + TOMBSTONE_MS <= now) s = s.copy(outbound = s.outbound - m.id)
            }
        }
        s = s.copy(
            sendLog = s.sendLog.mapValues { (_, ts) -> ts.filter { it > now - RATE_WINDOW_MS } }.filterValues { it.isNotEmpty() },
            statusOutbox = s.statusOutbox.filter { it.handedOffAtMs == null || it.handedOffAtMs > now - RESEND_WINDOW_MS },
        )
        if (s != state) commit(s)

        // Hand-offs, FIFO per SIM. Paused: keep everything queued, wake only to expire.
        val blocked = mutableSetOf<String>()
        val queued = s.outbound.values.filter { it.phase == OutboundPhase.QUEUED }.sortedBy { it.seq }
        if (s.sendingPaused) queued.forEach { wakeAt(it.expiresAtMs) }
        for (m in if (s.sendingPaused) emptyList() else queued) {
            val target = sims.resolve(m.simSlot)
            if (target == null) {
                s = s.finish(m.copy(parts = partCount(m.body)), FAILED, SmsErrors.SIM_UNAVAILABLE, now)
                commit(s)
                continue
            }
            if (sims.isSendingDisabled(target)) {
                // Safety net: the server should not dispatch to a SIM turned off in the dashboard.
                s = s.finish(m.copy(parts = partCount(m.body)), FAILED, SmsErrors.SIM_DISABLED, now)
                commit(s)
                continue
            }
            val key = target.rateKey
            if (key in blocked) { wakeAt(m.expiresAtMs); continue }
            val window = s.sendLog[key].orEmpty()
            if (window.size >= s.sendRatePerMinute) {
                blocked += key
                wakeAt(window.min() + RATE_WINDOW_MS)
                wakeAt(m.expiresAtMs)
                continue
            }
            val parts = try {
                radio.divide(m.body, target.subscriptionId)
            } catch (e: Exception) {
                s = s.finish(m.copy(parts = 1), FAILED, SmsErrors.RADIO_EXCEPTION_PREFIX + e.javaClass.simpleName, now)
                commit(s)
                continue
            }
            if (parts.isEmpty()) {
                s = s.finish(m.copy(parts = 1), FAILED, SmsErrors.EMPTY_BODY, now)
                commit(s)
                continue
            }
            val handed = m.copy(
                phase = OutboundPhase.RADIO,
                parts = parts.size,
                subscriptionId = target.subscriptionId,
                radioAtMs = now,
                body = "",
            )
            s = s.put(handed).copy(sendLog = s.sendLog + (key to (window + now)))
            // On disk BEFORE the radio sees it: a crash here means "lost", never "sent twice".
            commit(s)
            try {
                radio.send(m.id, m.attempt, m.to, parts, target.subscriptionId)
                wakeAt(now + SENT_RESULT_TIMEOUT_MS)
            } catch (e: Exception) {
                log("SmsManager rejected ${m.id}", e)
                s = s.finish(handed, FAILED, SmsErrors.RADIO_EXCEPTION_PREFIX + e.javaClass.simpleName, now)
                commit(s)
            }
        }
        flushLocked()
        next
    }

    // ── Link ─────────────────────────────────────────────────────────────────

    /** Call after every (re)connect: re-sends recent statuses that may not have arrived. */
    suspend fun onLinkOpen(): Unit = mutex.withLock {
        val firstLoad = state == null
        val s = loadLocked(flush = false) // flushed once below, not twice
        // The link sent `unacknowledgedInbound()` on open, which is empty before the first load.
        if (firstLoad) link()?.let { send -> s.inbound.sortedBy { it.receivedAt }.forEach { send(it) } }
        val now = clock()
        val outbox = s.statusOutbox
            .filter { it.handedOffAtMs == null || it.handedOffAtMs > now - RESEND_WINDOW_MS }
            .map { it.copy(handedOffAtMs = null) }
        if (outbox != s.statusOutbox) commit(s.copy(statusOutbox = outbox))
        flushLocked()
    }

    /** Hands pending status frames to the socket, oldest first. */
    suspend fun flushStatuses(): Unit = mutex.withLock {
        loadLocked()
        flushLocked()
    }

    // ── Inbound ──────────────────────────────────────────────────────────────

    /** Persists a received SMS. Returns false if it was already in the outbox (duplicate broadcast). */
    suspend fun addInbound(frame: DeviceFrame.Inbound): Boolean = mutex.withLock {
        val s = loadLocked()
        if (s.inbound.any { it.localId == frame.localId }) return false
        commit(s.copy(inbound = s.inbound + frame))
        true
    }

    suspend fun ackInbound(localId: String): Unit = mutex.withLock {
        val s = loadLocked()
        if (s.inbound.none { it.localId == localId }) return
        commit(s.copy(inbound = s.inbound.filterNot { it.localId == localId }))
    }

    fun unacknowledgedInbound(): List<DeviceFrame.Inbound> = snapshot.inbound.sortedBy { it.receivedAt }

    // ── Driver ───────────────────────────────────────────────────────────────

    private val frames = Channel<ServerFrame>(Channel.UNLIMITED)
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Queues a server frame. Frames are processed strictly in arrival order. */
    fun submit(frame: ServerFrame) {
        frames.trySend(frame)
    }

    /** Asks the pump to run now. */
    fun poke() {
        wake.trySend(Unit)
    }

    /** Loads (and recovers) the state, then processes frames and runs the pump until [scope] ends. */
    fun start(scope: CoroutineScope) {
        scope.launch {
            try {
                mutex.withLock { loadLocked() }
            } catch (e: Exception) {
                log("Could not load SMS state", e)
            }
            launch {
                for (frame in frames) {
                    try {
                        when (frame) {
                            is ServerFrame.Send -> onSend(frame)
                            is ServerFrame.Cancel -> onCancel(frame.id)
                            is ServerFrame.Config -> {
                                frame.sims?.let(sims::applyConfig)
                                onConfig(frame.sendRatePerMinute)
                            }
                            is ServerFrame.InboundAck -> ackInbound(frame.localId)
                            is ServerFrame.Ping, is ServerFrame.UpdateRequired -> Unit
                        }
                    } catch (e: Exception) {
                        // Not persisted ⇒ not acked; the server re-dispatches it.
                        log("Failed to handle $frame", e)
                    }
                    poke()
                }
            }
            while (isActive) {
                val next = try {
                    pump()
                } catch (e: Exception) {
                    log("SMS pump failed", e)
                    clock() + RETRY_AFTER_ERROR_MS
                }
                val waitMs = next?.let { (it - clock()).coerceAtLeast(0) }
                when {
                    waitMs == 0L -> continue
                    waitMs == null -> wake.receive()
                    else -> withTimeoutOrNull(waitMs) { wake.receive() }
                }
            }
        }
    }

    // ── Internals ────────────────────────────────────────────────────────────

    private suspend fun loadLocked(flush: Boolean = true): SmsState {
        state?.let { return it }
        val loaded = store.read()
        val recovered = recover(loaded, clock())
        if (recovered != loaded) store.write(recovered)
        state = recovered
        states.value = recovered
        report(loaded, recovered)
        if (!flush) return recovered
        // Frames that were waiting before the process died.
        flushLocked()
        val send = link()
        if (send != null) recovered.inbound.sortedBy { it.receivedAt }.forEach { send(it) }
        return state!! // includes the hand-off marks written by the flush
    }

    /**
     * Process-death recovery. QUEUED messages simply stay queued. A message the radio had
     * (RADIO / SENT) keeps waiting only while the radio still holds a callback for a missing
     * part; otherwise (force-stop, or died between persisting and calling SmsManager) no result
     * can ever arrive, so it gets its final status now.
     */
    private fun recover(s0: SmsState, now: Long): SmsState {
        var s = s0
        for (m in s0.outbound.values) {
            when (m.phase) {
                OutboundPhase.RADIO -> {
                    val missing = (0 until m.parts).filter { it !in m.sentParts }
                    if (missing.none { radio.isAwaitingResult(ReportKind.SENT, m.id, m.attempt, it) }) {
                        s = s.finish(m, FAILED, SmsErrors.RADIO_RESULT_LOST, now)
                    }
                }
                OutboundPhase.SENT -> {
                    val missing = (0 until m.parts).filter { it !in m.deliveredParts }
                    if (missing.none { radio.isAwaitingResult(ReportKind.DELIVERED, m.id, m.attempt, it) }) {
                        s = s.close(m, now) // `sent` was already reported and stays final
                    }
                }
                else -> Unit
            }
        }
        return s
    }

    private suspend fun commit(s: SmsState) {
        val before = state ?: SmsState()
        store.write(s)
        state = s
        states.value = s
        report(before, s)
    }

    /** After the change is on disk: tells [activity] what it means for the feed. */
    private fun report(before: SmsState, after: SmsState) {
        val events = SmsActivity.between(before, after, clock(), slotOf = { sub -> sims.slotForSubscription(sub) })
        if (events.isEmpty()) return
        try {
            activity(events)
        } catch (e: Exception) {
            log("Activity listener failed", e)
        }
    }

    private suspend fun flushLocked() {
        val s = state ?: return
        val send = link() ?: return
        val now = clock()
        var changed = false
        val outbox = s.statusOutbox.toMutableList()
        for (i in outbox.indices) {
            if (outbox[i].handedOffAtMs != null) continue
            if (!send(outbox[i].frame)) break
            outbox[i] = outbox[i].copy(handedOffAtMs = now)
            changed = true
        }
        if (changed) commit(s.copy(statusOutbox = outbox))
    }

    private fun sendFrame(frame: DeviceFrame) {
        link()?.invoke(frame)
    }

    private fun partCount(body: String): Int =
        runCatching { radio.divide(body, null).size }.getOrDefault(1).coerceAtLeast(1)

    private fun SmsState.put(m: OutboundMessage) = copy(outbound = outbound + (m.id to m))

    private fun SmsState.inFlight(id: String, attempt: Int, part: Int): OutboundMessage? =
        outbound[id]?.takeIf {
            it.attempt == attempt &&
                (it.phase == OutboundPhase.RADIO || it.phase == OutboundPhase.SENT) &&
                part in 0 until it.parts
        }

    /** Applies new part results: RADIO → SENT once all parts are sent, → DONE(delivered) once all delivered. */
    private fun SmsState.advance(m: OutboundMessage, now: Long): SmsState {
        var s = this
        var msg = m
        if (msg.phase == OutboundPhase.RADIO && msg.sentParts.size == msg.parts) {
            msg = msg.copy(phase = OutboundPhase.SENT)
            s = s.emit(msg, SENT, null, now)
        }
        return if (msg.deliveredParts.size == msg.parts) s.finish(msg, DELIVERED, null, now) else s.put(msg)
    }

    private fun SmsState.finish(m: OutboundMessage, finalState: String, errorCode: String?, now: Long): SmsState =
        put(
            m.copy(
                phase = OutboundPhase.DONE,
                body = "",
                finishedAtMs = now,
                finalState = finalState,
                errorCode = errorCode,
            ),
        ).emit(m, finalState, errorCode, now)

    /** DONE without a new status: the last reported state (`sent`) stays final. */
    private fun SmsState.close(m: OutboundMessage, now: Long): SmsState =
        put(m.copy(phase = OutboundPhase.DONE, body = "", finishedAtMs = now, finalState = SENT))

    private fun SmsState.emit(m: OutboundMessage, st: String, errorCode: String?, now: Long): SmsState =
        copy(
            statusOutbox = statusOutbox + PendingStatus(
                DeviceFrame.Status(
                    id = m.id,
                    attempt = m.attempt,
                    state = st,
                    parts = m.parts.coerceAtLeast(1),
                    errorCode = errorCode,
                    at = Instant.ofEpochMilli(now).toString(),
                ),
            ),
        )

    companion object {
        const val SENT = "sent"
        const val DELIVERED = "delivered"
        const val FAILED = "failed"

        const val RATE_WINDOW_MS = 60_000L
        /** Sent results normally arrive within seconds; this only catches a radio that never answers. */
        const val SENT_RESULT_TIMEOUT_MS = 15 * 60_000L
        /** How long to wait for delivery reports (typical SMSC validity period). */
        const val DELIVERY_WAIT_MS = 72 * 3_600_000L
        /** DONE records are kept this long to deduplicate re-dispatched `send` frames. */
        const val TOMBSTONE_MS = 7 * 24 * 3_600_000L
        const val RESEND_WINDOW_MS = 10 * 60_000L
        private const val RETRY_AFTER_ERROR_MS = 30_000L
    }
}
