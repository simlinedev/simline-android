package dev.simline.app.sms

import dev.simline.app.link.DeviceFrame
import dev.simline.app.link.ServerFrame
import dev.simline.app.link.Sim
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant

/** Only the serialized bytes survive a "process death", exactly like a file on disk. */
class FakeDisk : SmsStateStore {
    var bytes: ByteArray? = null
    var writes = 0

    override suspend fun read(): SmsState =
        bytes?.let { SmsStateSerializer.readFrom(ByteArrayInputStream(it)) } ?: SmsState()

    override suspend fun write(state: SmsState) {
        val out = ByteArrayOutputStream()
        SmsStateSerializer.writeTo(state, out)
        bytes = out.toByteArray()
        writes++
    }
}

data class RadioSend(val id: String, val attempt: Int, val to: String, val parts: List<String>, val subscriptionId: Int?)

/** Splits every 10 chars so multipart is easy to produce. Tracks which callbacks the "radio" still holds. */
class FakeRadio : Radio {
    val sends = mutableListOf<RadioSend>()
    val awaiting = mutableSetOf<Triple<ReportKind, String, Int>>() // kind, "id/attempt", part
    var throwOnSend: Exception? = null

    override fun divide(body: String, subscriptionId: Int?): List<String> = body.chunked(10)

    override fun send(id: String, attempt: Int, to: String, parts: List<String>, subscriptionId: Int?) {
        throwOnSend?.let { throw it }
        sends += RadioSend(id, attempt, to, parts, subscriptionId)
        parts.indices.forEach {
            awaiting += Triple(ReportKind.SENT, "$id/$attempt", it)
            awaiting += Triple(ReportKind.DELIVERED, "$id/$attempt", it)
        }
    }

    override fun isAwaitingResult(kind: ReportKind, id: String, attempt: Int, part: Int) =
        Triple(kind, "$id/$attempt", part) in awaiting

    /** Android drops every PendingIntent of a force-stopped app. */
    fun forceStop() = awaiting.clear()

    fun reported(kind: ReportKind, id: String, attempt: Int, part: Int) {
        awaiting -= Triple(kind, "$id/$attempt", part)
    }
}

/** Dual-SIM phone: slot 0 → sub 11 (default), slot 1 → sub 22. */
class FakeSims(var available: Map<Int, Int> = mapOf(0 to 11, 1 to 22), var defaultSlot: Int = 0) : SimResolver {
    override fun resolve(simSlot: Int?): SimTarget? {
        val slot = simSlot ?: defaultSlot
        return available[slot]?.let { SimTarget(slot, it) }
    }
    override fun sims(): List<Sim> = available.keys.sorted().map { Sim(it, "Carrier $it", it == defaultSlot) }
    override fun slotForSubscription(subscriptionId: Int): Int? =
        available.entries.firstOrNull { it.value == subscriptionId }?.key
}

/** A phone process: engine + the socket it talks to. [restart] simulates process death. */
class Harness(
    val disk: FakeDisk = FakeDisk(),
    val radio: FakeRadio = FakeRadio(),
    val sims: FakeSims = FakeSims(),
    var now: Long = T0,
) {
    val frames = mutableListOf<DeviceFrame>()
    var connected = true
    var engine = newEngine()
        private set

    private fun newEngine() = SmsEngine(
        store = disk,
        radio = radio,
        sims = sims,
        link = { if (connected) { f -> frames += f; true } else null },
        clock = { now },
    )

    fun restart() {
        engine = newEngine()
    }

    val statuses: List<DeviceFrame.Status> get() = frames.filterIsInstance<DeviceFrame.Status>()
    fun statesOf(id: String) = statuses.filter { it.id == id }.map { it.state }
    val acks: List<String> get() = frames.filterIsInstance<DeviceFrame.Ack>().map { it.id }

    fun send(
        id: String,
        body: String = "hello",
        attempt: Int = 1,
        simSlot: Int? = null,
        expiresInMs: Long = 3_600_000,
        to: String = "+251911234567",
    ) = ServerFrame.Send(
        id = id,
        to = to,
        body = body,
        simSlot = simSlot,
        attempt = attempt,
        expiresAt = Instant.ofEpochMilli(now + expiresInMs).toString(),
    )

    companion object {
        val T0: Long = Instant.parse("2026-11-27T10:00:00Z").toEpochMilli()
    }
}
