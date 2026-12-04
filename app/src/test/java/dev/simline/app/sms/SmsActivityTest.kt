package dev.simline.app.sms

import dev.simline.app.link.DeviceFrame
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The engine tells the Home feed about each persisted step, once, with no message text. */
class SmsActivityTest {

    private val events = mutableListOf<SmsActivity>()
    private val h = Harness()
    private val engine = newEngine { true }

    private fun newEngine(connected: () -> Boolean) = SmsEngine(
        h.disk, h.radio, h.sims,
        link = { if (connected()) { _ -> true } else null },
        clock = { h.now },
        activity = { events += it },
    )

    private fun kinds(id: String) = events.filter { it.id == id }.map { it.kind }

    @Test
    fun `queued, sending, sent, delivered for a multipart text`() = runBlocking {
        engine.onSend(h.send("msg_1", body = "x".repeat(25), simSlot = 1))
        engine.pump()
        h.now += 1_600
        (0..2).forEach { engine.onSentResult("msg_1", 1, it, ok = true, errorCode = null) }
        (0..2).forEach { engine.onDeliveryReport("msg_1", 1, it, DeliveryOutcome.Complete) }

        assertEquals(
            listOf(SmsActivity.Kind.Queued, SmsActivity.Kind.Sending, SmsActivity.Kind.Sent, SmsActivity.Kind.Delivered),
            kinds("msg_1"),
        )
        val delivered = events.last()
        assertEquals(3, delivered.parts)
        assertEquals(1, delivered.simSlot)
        assertEquals(1_600L, delivered.deliveryMs)
        assertEquals("+251911234567", delivered.peer)
    }

    @Test
    fun `a delivery report before the sent result still reports sent once`() = runBlocking {
        engine.onSend(h.send("msg_1"))
        engine.pump()
        engine.onDeliveryReport("msg_1", 1, 0, DeliveryOutcome.Complete)
        engine.onSentResult("msg_1", 1, 0, ok = true, errorCode = null)

        assertEquals(
            listOf(SmsActivity.Kind.Queued, SmsActivity.Kind.Sending, SmsActivity.Kind.Sent, SmsActivity.Kind.Delivered),
            kinds("msg_1"),
        )
    }

    @Test
    fun `failures carry the error code, rejected sends fail straight away`() = runBlocking {
        engine.onSend(h.send("msg_1"))
        engine.pump()
        engine.onSentResult("msg_1", 1, 0, ok = false, errorCode = "RESULT_ERROR_NO_SERVICE")
        engine.onSend(h.send("msg_2", body = ""))

        assertEquals(SmsActivity.Kind.Failed, events.last { it.id == "msg_1" }.kind)
        assertEquals("RESULT_ERROR_NO_SERVICE", events.last { it.id == "msg_1" }.errorCode)
        assertEquals(listOf(SmsActivity.Kind.Failed), kinds("msg_2"))
        assertEquals(SmsErrors.EMPTY_BODY, events.last().errorCode)
    }

    @Test
    fun `a re-dispatched send is not reported twice`() = runBlocking {
        engine.onSend(h.send("msg_1"))
        engine.onSend(h.send("msg_1"))
        assertEquals(listOf(SmsActivity.Kind.Queued), kinds("msg_1"))
    }

    @Test
    fun `received then forwarded on the server's ack`() = runBlocking {
        val frame = DeviceFrame.Inbound("in_1", "MyBank", "code 1234", simSlot = 0, receivedAt = Instant.ofEpochMilli(h.now).toString())
        engine.addInbound(frame)
        engine.addInbound(frame) // duplicate broadcast
        engine.ackInbound("in_1")

        assertEquals(listOf(SmsActivity.Kind.Received, SmsActivity.Kind.Forwarded), kinds("in_1"))
        assertEquals("MyBank", events.first().peer)
    }

    @Test
    fun `lost radio results after a restart are reported as failed`() = runBlocking {
        engine.onSend(h.send("msg_1"))
        engine.pump()
        h.radio.forceStop()
        val restarted = newEngine { false }
        restarted.flushStatuses() // loads and recovers

        assertEquals(SmsActivity.Kind.Failed, events.last().kind)
        assertEquals(SmsErrors.RADIO_RESULT_LOST, events.last().errorCode)
        assertTrue(events.none { it.kind == SmsActivity.Kind.Sent })
    }
}
