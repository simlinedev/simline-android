package dev.simline.app.sms

import dev.simline.app.link.DeviceFrame
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every transition of the server's protocol, "Message lifecycle" that the device drives:
 * accepted (ack), accepted → sent, sent → delivered, sent → failed, accepted → failed/expired.
 */
class SmsEngineLifecycleTest {

    private val h = Harness()
    private val engine get() = h.engine

    @Test
    fun `send is acked only after it is persisted`() = runBlocking {
        var persistedAtAck: SmsState? = null
        val h = Harness()
        val engine = SmsEngine(h.disk, h.radio, h.sims, link = {
            { f -> if (f is DeviceFrame.Ack) persistedAtAck = runBlocking { h.disk.read() }; true }
        }, clock = { h.now })

        engine.onSend(h.send("msg_1"))

        val persisted = persistedAtAck
        assertNotNull(persisted)
        assertEquals(OutboundPhase.QUEUED, persisted!!.outbound.getValue("msg_1").phase)
    }

    @Test
    fun `accepted then sent then delivered, one status each, for a multipart text`() = runBlocking {
        engine.onSend(h.send("msg_1", body = "x".repeat(25))) // 3 parts
        engine.pump()
        assertEquals(listOf("msg_1"), h.acks)
        assertEquals(3, h.radio.sends.single().parts.size)

        (0..2).forEach { engine.onSentResult("msg_1", 1, it, ok = true, errorCode = null) }
        assertEquals(listOf("sent"), h.statesOf("msg_1"))
        (0..2).forEach { engine.onDeliveryReport("msg_1", 1, it, DeliveryOutcome.Complete) }

        assertEquals(listOf("sent", "delivered"), h.statesOf("msg_1"))
        assertTrue(h.statuses.all { it.parts == 3 && it.attempt == 1 })
        assertEquals(OutboundPhase.DONE, engine.snapshot.outbound.getValue("msg_1").phase)
    }

    @Test
    fun `sent then failed when the carrier rejects delivery`() = runBlocking {
        engine.onSend(h.send("msg_1"))
        engine.pump()
        engine.onSentResult("msg_1", 1, 0, ok = true, errorCode = null)
        engine.onDeliveryReport("msg_1", 1, 0, DeliveryOutcome.Failed("TP_STATUS_0x41"))

        assertEquals(listOf("sent", "failed"), h.statesOf("msg_1"))
        assertEquals("TP_STATUS_0x41", h.statuses.last().errorCode)
    }

    @Test
    fun `accepted then failed when the radio fails a part`() = runBlocking {
        engine.onSend(h.send("msg_1"))
        engine.pump()
        engine.onSentResult("msg_1", 1, 0, ok = false, errorCode = "RESULT_ERROR_NO_SERVICE")

        assertEquals(listOf("failed"), h.statesOf("msg_1"))
        assertEquals("RESULT_ERROR_NO_SERVICE", h.statuses.single().errorCode)
    }

    @Test
    fun `expired before reaching the radio fails with EXPIRED`() = runBlocking {
        engine.onSend(h.send("msg_1", expiresInMs = 1_000))
        h.now += 1_000
        engine.pump()

        assertTrue(h.radio.sends.isEmpty())
        assertEquals(listOf("failed"), h.statesOf("msg_1"))
        assertEquals(SmsErrors.EXPIRED, h.statuses.single().errorCode)
    }

    @Test
    fun `a send that arrives already expired is acked then failed, never dropped`() = runBlocking {
        engine.onSend(h.send("msg_1", expiresInMs = -5_000))
        engine.pump()

        assertEquals(listOf("msg_1"), h.acks)
        assertEquals(SmsErrors.EXPIRED, h.statuses.single().errorCode)
        assertTrue(h.radio.sends.isEmpty())
    }

    @Test
    fun `a message waiting on the rate limit still expires on time`() = runBlocking {
        engine.onConfig(1)
        engine.onSend(h.send("msg_1"))
        engine.onSend(h.send("msg_2", expiresInMs = 10_000))
        val next = engine.pump()
        assertEquals(h.now + 10_000, next)

        h.now += 10_000
        engine.pump()
        assertEquals(listOf("failed"), h.statesOf("msg_2"))
        assertEquals(SmsErrors.EXPIRED, h.statuses.single { it.id == "msg_2" }.errorCode)
    }

    @Test
    fun `cancel before the radio fails with CANCELLED and nothing is sent`() = runBlocking {
        engine.onConfig(1)
        engine.onSend(h.send("msg_1"))
        engine.onSend(h.send("msg_2"))
        engine.pump() // msg_1 goes out, msg_2 waits for the rate limit
        engine.onCancel("msg_2")
        h.now += 60_000
        engine.pump()

        assertEquals(listOf("msg_1"), h.radio.sends.map { it.id })
        assertEquals(listOf("failed"), h.statesOf("msg_2"))
        assertEquals(SmsErrors.CANCELLED, h.statuses.single { it.id == "msg_2" }.errorCode)
    }

    @Test
    fun `cancel after the radio has it is ignored and the radio's result wins`() = runBlocking {
        engine.onSend(h.send("msg_1"))
        engine.pump()
        engine.onCancel("msg_1")
        engine.onSentResult("msg_1", 1, 0, ok = true, errorCode = null)

        assertEquals(listOf("sent"), h.statesOf("msg_1"))
    }

    @Test
    fun `cancel for an unknown or finished message does nothing`() = runBlocking {
        engine.onCancel("msg_unknown")
        engine.onSend(h.send("msg_1", expiresInMs = -1))
        engine.pump()
        engine.onCancel("msg_1")

        assertEquals(listOf("failed"), h.statesOf("msg_1"))
        assertEquals(SmsErrors.EXPIRED, h.statuses.single().errorCode)
    }

    @Test
    fun `body over MAX_BODY_LENGTH is acked and failed, not dropped`() = runBlocking {
        engine.onSend(h.send("msg_1", body = "x".repeat(MAX_BODY_LENGTH + 1)))
        engine.pump()

        assertEquals(listOf("msg_1"), h.acks)
        assertEquals(listOf("failed"), h.statesOf("msg_1"))
        assertEquals(SmsErrors.BODY_TOO_LONG, h.statuses.single().errorCode)
        assertTrue(h.radio.sends.isEmpty())
        // Ack goes out before the status.
        assertTrue(h.frames.indexOfFirst { it is DeviceFrame.Ack } < h.frames.indexOfFirst { it is DeviceFrame.Status })
    }

    @Test
    fun `body of exactly MAX_BODY_LENGTH is sent`() = runBlocking {
        engine.onSend(h.send("msg_1", body = "x".repeat(MAX_BODY_LENGTH)))
        engine.pump()
        assertEquals(MAX_BODY_LENGTH / 10, h.radio.sends.single().parts.size)
    }

    @Test
    fun `empty body and unparseable expiresAt fail with a reason`() = runBlocking {
        engine.onSend(h.send("msg_1", body = ""))
        engine.onSend(h.send("msg_2").copy(expiresAt = "tomorrow"))

        assertEquals(SmsErrors.EMPTY_BODY, h.statuses.single { it.id == "msg_1" }.errorCode)
        assertEquals(SmsErrors.INVALID_EXPIRES_AT, h.statuses.single { it.id == "msg_2" }.errorCode)
        assertEquals(listOf("msg_1", "msg_2"), h.acks)
    }

    @Test
    fun `SmsManager throwing fails the message with the exception name`() = runBlocking {
        h.radio.throwOnSend = IllegalArgumentException("bad address")
        engine.onSend(h.send("msg_1"))
        engine.pump()

        assertEquals(listOf("failed"), h.statesOf("msg_1"))
        assertEquals("RADIO_EXCEPTION_IllegalArgumentException", h.statuses.single().errorCode)
    }

    @Test
    fun `failed then retried as attempt 2 ends delivered`() = runBlocking {
        engine.onSend(h.send("msg_1"))
        engine.pump()
        engine.onSentResult("msg_1", 1, 0, ok = false, errorCode = "RESULT_ERROR_RADIO_OFF")

        engine.onSend(h.send("msg_1", attempt = 2))
        engine.pump()
        engine.onSentResult("msg_1", 2, 0, ok = true, errorCode = null)
        engine.onDeliveryReport("msg_1", 2, 0, DeliveryOutcome.Complete)

        assertEquals(listOf("failed", "sent", "delivered"), h.statesOf("msg_1"))
        assertEquals(listOf(1, 2, 2), h.statuses.map { it.attempt })
        assertEquals(2, h.radio.sends.size)
    }

    @Test
    fun `results for an old attempt are ignored`() = runBlocking {
        engine.onSend(h.send("msg_1", attempt = 2))
        engine.pump()
        engine.onSentResult("msg_1", attempt = 1, part = 0, ok = false, errorCode = "OLD")
        engine.onSentResult("msg_1", attempt = 2, part = 0, ok = true, errorCode = null)

        assertEquals(listOf("sent"), h.statesOf("msg_1"))
        assertEquals(2, h.statuses.single().attempt)
    }

    @Test
    fun `re-dispatched send with the same or older attempt is re-acked, never re-sent`() = runBlocking {
        engine.onSend(h.send("msg_1", attempt = 2))
        engine.pump()
        engine.onSend(h.send("msg_1", attempt = 2))
        engine.onSend(h.send("msg_1", attempt = 1))
        engine.pump()

        assertEquals(listOf("msg_1", "msg_1", "msg_1"), h.acks)
        assertEquals(1, h.radio.sends.size)
    }

    @Test
    fun `sent result never arriving times out as failed`() = runBlocking {
        engine.onSend(h.send("msg_1"))
        val next = engine.pump()
        assertEquals(h.now + SmsEngine.SENT_RESULT_TIMEOUT_MS, next)

        h.now += SmsEngine.SENT_RESULT_TIMEOUT_MS
        engine.pump()
        assertEquals(listOf("failed"), h.statesOf("msg_1"))
        assertEquals(SmsErrors.RADIO_RESULT_TIMEOUT, h.statuses.single().errorCode)

        // A late result changes nothing.
        engine.onSentResult("msg_1", 1, 0, ok = true, errorCode = null)
        assertEquals(listOf("failed"), h.statesOf("msg_1"))
    }

    @Test
    fun `no delivery report within the wait leaves sent as the final status`() = runBlocking {
        engine.onSend(h.send("msg_1"))
        engine.pump()
        engine.onSentResult("msg_1", 1, 0, ok = true, errorCode = null)
        h.now += SmsEngine.DELIVERY_WAIT_MS
        engine.pump()

        assertEquals(listOf("sent"), h.statesOf("msg_1"))
        val m = engine.snapshot.outbound.getValue("msg_1")
        assertEquals(OutboundPhase.DONE, m.phase)
        assertEquals("sent", m.finalState)
    }

    @Test
    fun `tombstones are purged after a week`() = runBlocking {
        engine.onSend(h.send("msg_1", expiresInMs = -1))
        engine.pump()
        h.now += SmsEngine.TOMBSTONE_MS
        engine.pump()
        assertNull(engine.snapshot.outbound["msg_1"])
    }

    @Test
    fun `message content is not kept after it is handed to the radio`() = runBlocking {
        engine.onSend(h.send("msg_1", body = "secret code 1234"))
        engine.pump()
        assertEquals("", h.disk.read().outbound.getValue("msg_1").body)
    }

    @Test
    fun `queue depth counts messages not yet resolved by the radio`() = runBlocking {
        engine.onConfig(1)
        engine.onSend(h.send("msg_1"))
        engine.onSend(h.send("msg_2"))
        engine.pump()
        assertEquals(2, engine.snapshot.queueDepth)
        engine.onSentResult("msg_1", 1, 0, ok = true, errorCode = null)
        assertEquals(1, engine.snapshot.queueDepth)
    }
}
