package dev.simline.app.sms

import dev.simline.app.link.DeviceFrame
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Process death and reconnects. [Harness.restart] throws away everything in memory; only the
 * bytes on the fake disk and the PendingIntents the radio still holds survive.
 */
class SmsEngineRecoveryTest {

    private val h = Harness()

    /** Status frames the server saw, deduplicated the way the server does (id + attempt + state). */
    private fun serverView(id: String) =
        h.statuses.filter { it.id == id }.map { it.attempt to it.state }.distinct().map { it.second }

    @Test
    fun `queued messages survive process death and are sent after restart`() = runBlocking {
        h.engine.onConfig(1)
        h.engine.onSend(h.send("msg_1"))
        h.engine.onSend(h.send("msg_2"))
        h.engine.pump()

        h.restart()
        h.now += 60_000
        h.engine.pump()
        assertEquals(listOf("msg_1", "msg_2"), h.radio.sends.map { it.id })
    }

    @Test
    fun `rate limit window survives a restart`() = runBlocking {
        h.engine.onConfig(1)
        h.engine.onSend(h.send("msg_1"))
        h.engine.onSend(h.send("msg_2"))
        h.engine.pump()
        h.restart()
        h.engine.pump()
        assertEquals(1, h.radio.sends.size)
    }

    @Test
    fun `process death mid-send - results arriving after restart give exactly one final status`() = runBlocking {
        h.engine.onSend(h.send("msg_1", body = "x".repeat(20))) // 2 parts
        h.engine.pump()
        h.engine.onSentResult("msg_1", 1, 0, ok = true, errorCode = null)
        h.radio.reported(ReportKind.SENT, "msg_1", 1, 0)

        h.restart() // killed by the system; PendingIntents survive
        h.engine.onSentResult("msg_1", 1, 1, ok = true, errorCode = null)
        h.engine.onDeliveryReport("msg_1", 1, 0, DeliveryOutcome.Complete)
        h.engine.onDeliveryReport("msg_1", 1, 1, DeliveryOutcome.Complete)

        assertEquals(listOf("sent", "delivered"), h.statesOf("msg_1"))
    }

    @Test
    fun `force-stop mid-send - after restart the server gets exactly one final status`() = runBlocking {
        h.engine.onSend(h.send("msg_1", body = "x".repeat(20)))
        h.engine.pump()
        h.engine.onSentResult("msg_1", 1, 0, ok = true, errorCode = null)
        h.connected = false // the socket died with the process

        h.radio.forceStop()
        h.restart()
        h.connected = true
        h.engine.onLinkOpen()
        h.engine.pump()
        // Even if a stray result shows up, nothing changes.
        h.engine.onSentResult("msg_1", 1, 1, ok = true, errorCode = null)
        h.engine.onLinkOpen() // and another reconnect

        assertEquals(listOf("failed"), serverView("msg_1"))
        assertEquals(SmsErrors.RADIO_RESULT_LOST, h.statuses.first { it.id == "msg_1" }.errorCode)
        assertEquals(1, h.radio.sends.size) // never re-sent by the device
    }

    @Test
    fun `death between persisting and calling SmsManager is reported lost, never sent twice`() = runBlocking {
        h.radio.throwOnSend = IllegalStateException("process killed here")
        // Simulate: hand-off persisted, then the process died before SmsManager ran.
        val disk = h.disk
        h.engine.onSend(h.send("msg_1"))
        val queued = disk.read()
        val m = queued.outbound.getValue("msg_1")
        disk.write(queued.copy(outbound = queued.outbound + ("msg_1" to m.copy(phase = OutboundPhase.RADIO, parts = 1, radioAtMs = h.now, body = ""))))
        h.radio.throwOnSend = null

        h.restart()
        h.engine.pump()

        assertTrue(h.radio.sends.isEmpty())
        assertEquals(listOf("failed"), h.statesOf("msg_1"))
        assertEquals(SmsErrors.RADIO_RESULT_LOST, h.statuses.single().errorCode)
    }

    @Test
    fun `force-stop after sent keeps sent as the final status`() = runBlocking {
        h.engine.onSend(h.send("msg_1"))
        h.engine.pump()
        h.engine.onSentResult("msg_1", 1, 0, ok = true, errorCode = null)
        h.radio.forceStop()
        h.restart()
        h.engine.pump()

        assertEquals(listOf("sent"), h.statesOf("msg_1"))
        assertEquals(OutboundPhase.DONE, h.engine.snapshot.outbound.getValue("msg_1").phase)
    }

    @Test
    fun `statuses produced while offline are persisted and sent on the next connect`() = runBlocking {
        h.connected = false
        h.engine.onSend(h.send("msg_1"))
        h.engine.pump()
        h.engine.onSentResult("msg_1", 1, 0, ok = true, errorCode = null)
        h.engine.onDeliveryReport("msg_1", 1, 0, DeliveryOutcome.Complete)
        assertTrue(h.frames.isEmpty())

        h.restart()
        h.connected = true
        h.engine.onLinkOpen()
        assertEquals(listOf("sent", "delivered"), h.statesOf("msg_1"))
    }

    @Test
    fun `a status handed to a socket that then died is re-sent after reconnecting`() = runBlocking {
        h.engine.onSend(h.send("msg_1", expiresInMs = -1))
        h.engine.pump()
        assertEquals(1, h.statuses.size)

        h.restart()
        h.now += 60_000
        h.engine.onLinkOpen()
        assertEquals(2, h.statuses.size)
        assertEquals(listOf("failed"), serverView("msg_1"))
    }

    @Test
    fun `handed-off statuses are not re-sent after the resend window`() = runBlocking {
        h.engine.onSend(h.send("msg_1", expiresInMs = -1))
        h.engine.pump()
        h.now += SmsEngine.RESEND_WINDOW_MS + 1
        h.engine.onLinkOpen()
        assertEquals(1, h.statuses.size)
        assertTrue(h.engine.snapshot.statusOutbox.isEmpty())
    }

    @Test
    fun `status order is preserved across a restart`() = runBlocking {
        h.connected = false
        (1..3).forEach { h.engine.onSend(h.send("msg_$it", expiresInMs = -1)) }
        h.engine.pump()
        h.restart()
        h.connected = true
        h.engine.onLinkOpen()
        assertEquals(listOf("msg_1", "msg_2", "msg_3"), h.statuses.map { it.id })
    }

    @Test
    fun `a rejected socket write keeps the status for later`() = runBlocking {
        var accept = false
        val engine = SmsEngine(h.disk, h.radio, h.sims, link = { { f -> if (accept) h.frames += f; accept } }, clock = { h.now })
        engine.onSend(h.send("msg_1", expiresInMs = -1))
        engine.pump()
        assertTrue(h.statuses.isEmpty())
        accept = true
        engine.onLinkOpen()
        assertEquals(1, h.statuses.size)
    }

    @Test
    fun `inbound texts survive process death until the server acks them`() = runBlocking {
        val inbound = InboundMessages.frame("MyBank", listOf("Your code ", "is 1234"), h.now, simSlot = 1, subscriptionId = 22)
        assertTrue(h.engine.addInbound(inbound))
        assertTrue(!h.engine.addInbound(inbound)) // duplicate broadcast

        h.connected = false
        h.restart()
        h.engine.pump()
        assertEquals(listOf(inbound), h.engine.unacknowledgedInbound())

        h.connected = true
        h.restart() // loading with a live link re-sends the outbox
        h.engine.pump()
        assertEquals(listOf(inbound), h.frames.filterIsInstance<DeviceFrame.Inbound>())

        h.engine.ackInbound(inbound.localId)
        h.restart()
        h.engine.pump()
        assertTrue(h.engine.unacknowledgedInbound().isEmpty())
    }
}
