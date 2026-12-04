package dev.simline.app.sms

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Home "Sending enabled" switch: paused sends are accepted and queued, never failed or dropped. */
class SmsEnginePauseTest {

    private val h = Harness()
    private val engine get() = h.engine

    @Test
    fun `while paused sends are acked and queued but not handed to the radio`() = runBlocking {
        engine.setSendingPaused(true)
        engine.onSend(h.send("msg_1"))
        engine.onSend(h.send("msg_2"))
        engine.pump()

        assertEquals(listOf("msg_1", "msg_2"), h.acks)
        assertTrue(h.radio.sends.isEmpty())
        assertTrue(h.statuses.isEmpty())
        assertEquals(2, engine.snapshot.queueDepth) // reported in heartbeat.queueDepth
        assertTrue(engine.stateFlow.value.sendingPaused)
    }

    @Test
    fun `pause survives a restart`() = runBlocking {
        engine.setSendingPaused(true)
        engine.onSend(h.send("msg_1"))
        h.restart()
        engine.pump()

        assertTrue(engine.snapshot.sendingPaused)
        assertTrue(h.radio.sends.isEmpty())
        assertEquals(OutboundPhase.QUEUED, engine.snapshot.outbound.getValue("msg_1").phase)
    }

    @Test
    fun `resuming drains the queue at the configured rate`() = runBlocking {
        engine.onConfig(2)
        engine.setSendingPaused(true)
        (1..3).forEach { engine.onSend(h.send("msg_$it")) }
        engine.pump()
        assertTrue(h.radio.sends.isEmpty())

        engine.setSendingPaused(false)
        val next = engine.pump()

        assertEquals(listOf("msg_1", "msg_2"), h.radio.sends.map { it.id })
        assertEquals(Harness.T0 + SmsEngine.RATE_WINDOW_MS, next)
        h.now += SmsEngine.RATE_WINDOW_MS
        engine.pump()
        assertEquals(listOf("msg_1", "msg_2", "msg_3"), h.radio.sends.map { it.id })
        assertFalse(engine.snapshot.sendingPaused)
    }

    @Test
    fun `a paused message still expires and can still be cancelled`() = runBlocking {
        engine.setSendingPaused(true)
        engine.onSend(h.send("msg_1", expiresInMs = 1_000))
        engine.onSend(h.send("msg_2"))
        val next = engine.pump()
        assertEquals(Harness.T0 + 1_000, next) // wakes to expire it

        engine.onCancel("msg_2")
        h.now += 1_000
        engine.pump()

        assertEquals(SmsErrors.EXPIRED, h.statuses.single { it.id == "msg_1" }.errorCode)
        assertEquals(SmsErrors.CANCELLED, h.statuses.single { it.id == "msg_2" }.errorCode)
        assertTrue(h.radio.sends.isEmpty())
    }
}
