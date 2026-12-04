package dev.simline.app.diagnostics

import android.content.Context
import dev.simline.app.sms.SmsActivity
import java.io.File
import java.time.Instant
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * A rolling, local record of what the app did, for "Share diagnostics" on the health
 * screen: connects and disconnects with reasons, `hello`s, wakes and check-ins, catch-up runs,
 * sends (message id, SIM slot, result code), inbound counts and filter decisions.
 *
 * Never message text, never tokens, numbers masked: callers log ids and codes only, and every
 * line goes through [Redact] before it is written. Kept for [maxAgeMs] (7 days) and at most
 * [maxBytes] (2 MB) in two files: when the current one is full it replaces the previous one.
 * Nothing leaves the phone unless the user shares or sends it.
 *
 * Writes run on one background thread in call order; [record] never blocks the caller.
 */
class DiagnosticsLog(
    private val dir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxBytes: Long = MAX_BYTES,
    private val maxAgeMs: Long = MAX_AGE_MS,
    private val io: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "simline-diagnostics").apply { isDaemon = true } },
) {
    private val current get() = File(dir, "diagnostics-0.log")
    private val previous get() = File(dir, "diagnostics-1.log")
    private val lock = Any()

    /** One line: `2026-11-28T10:00:00.123Z link   connected`. */
    fun record(category: String, message: String) {
        val at = clock()
        io.execute {
            val line = "${Instant.ofEpochMilli(at)} ${category.padEnd(CATEGORY_WIDTH)} ${Redact.line(message)}\n"
            runCatching { append(line) }
        }
    }

    /** SMS engine events (persisted changes): ids, slots and result codes, never peers or text. */
    fun onEngine(events: List<SmsActivity>) {
        for (e in events) {
            val sim = e.simSlot?.let { " sim=${it + 1}" } ?: ""
            when (e.kind) {
                SmsActivity.Kind.Queued -> record("send", "accepted ${e.id}$sim")
                SmsActivity.Kind.Sending -> record("send", "to radio ${e.id}$sim parts=${e.parts}")
                SmsActivity.Kind.Sent -> record("send", "sent ${e.id}$sim parts=${e.parts}")
                SmsActivity.Kind.Delivered -> record("send", "delivered ${e.id}$sim after=${e.deliveryMs ?: "?"}ms")
                SmsActivity.Kind.Failed -> record("send", "failed ${e.id}$sim error=${e.errorCode ?: "?"}")
                SmsActivity.Kind.Received -> record("inbound", "stored$sim")
                SmsActivity.Kind.Forwarded -> record("inbound", "acked by server$sim")
            }
        }
    }

    /** Lines from the last [maxAgeMs], oldest first. Waits for pending writes. */
    fun read(): String {
        val done = java.util.concurrent.CountDownLatch(1)
        io.execute { done.countDown() }
        done.await(2, java.util.concurrent.TimeUnit.SECONDS)
        val cutoff = Instant.ofEpochMilli(clock() - maxAgeMs).toString()
        return synchronized(lock) {
            listOf(previous, current).filter { it.exists() }.flatMap { it.readLines() }
                // ISO-8601 instants sort as text; a line that doesn't start with one is dropped.
                .filter { it.length > 20 && it[4] == '-' && it.substringBefore(' ') >= cutoff }
                .joinToString("\n")
        }
    }

    fun clear() {
        io.execute { synchronized(lock) { current.delete(); previous.delete() } }
    }

    private fun append(line: String) = synchronized(lock) {
        dir.mkdirs()
        if (current.length() + line.length > maxBytes / 2) {
            previous.delete()
            current.renameTo(previous)
        }
        current.appendText(line)
    }

    companion object {
        const val MAX_BYTES = 2L * 1024 * 1024
        const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        private const val CATEGORY_WIDTH = 7

        fun create(context: Context) = DiagnosticsLog(File(context.filesDir, "diagnostics"))
    }
}
