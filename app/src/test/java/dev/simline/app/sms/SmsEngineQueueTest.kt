package dev.simline.app.sms

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Rate limiting per SIM (`config.sendRatePerMinute`) and dual-SIM selection. */
class SmsEngineQueueTest {

    private val h = Harness()
    private val engine get() = h.engine

    @Test
    fun `rate limit holds messages until the one minute window frees up`() = runBlocking {
        engine.onConfig(2)
        (1..5).forEach { engine.onSend(h.send("msg_$it")) }

        val next = engine.pump()
        assertEquals(listOf("msg_1", "msg_2"), h.radio.sends.map { it.id })
        assertEquals(h.now + 60_000, next)

        h.now += 30_000
        engine.pump()
        assertEquals(2, h.radio.sends.size)

        h.now += 30_000
        engine.pump()
        assertEquals(listOf("msg_1", "msg_2", "msg_3", "msg_4"), h.radio.sends.map { it.id })
    }

    @Test
    fun `queue is FIFO`() = runBlocking {
        engine.onConfig(1)
        listOf("msg_c", "msg_a", "msg_b").forEach { engine.onSend(h.send(it)) }
        repeat(3) { engine.pump(); h.now += 60_000 }
        assertEquals(listOf("msg_c", "msg_a", "msg_b"), h.radio.sends.map { it.id })
    }

    @Test
    fun `each SIM has its own rate limit`() = runBlocking {
        engine.onConfig(1)
        engine.onSend(h.send("msg_1", simSlot = 0))
        engine.onSend(h.send("msg_2", simSlot = 0))
        engine.onSend(h.send("msg_3", simSlot = 1))
        engine.pump()
        assertEquals(listOf("msg_1", "msg_3"), h.radio.sends.map { it.id })
    }

    @Test
    fun `omitted simSlot shares the default SIM's limit`() = runBlocking {
        engine.onConfig(1)
        engine.onSend(h.send("msg_1"))
        engine.onSend(h.send("msg_2", simSlot = 0))
        engine.pump()
        assertEquals(listOf("msg_1"), h.radio.sends.map { it.id })
    }

    @Test
    fun `config is persisted and survives a restart`() = runBlocking {
        engine.onConfig(1)
        h.restart()
        h.engine.onSend(h.send("msg_1"))
        h.engine.onSend(h.send("msg_2"))
        h.engine.pump()
        assertEquals(1, h.radio.sends.size)
    }

    @Test
    fun `a zero or negative rate is clamped to one per minute`() = runBlocking {
        engine.onConfig(0)
        assertEquals(1, engine.snapshot.sendRatePerMinute)
    }

    @Test
    fun `simSlot selects that SIM's subscription`() = runBlocking {
        engine.onSend(h.send("msg_1", simSlot = 1))
        engine.onSend(h.send("msg_2", simSlot = 0))
        engine.onSend(h.send("msg_3"))
        engine.pump()
        assertEquals(listOf(22, 11, 11), h.radio.sends.map { it.subscriptionId })
        assertEquals(22, engine.snapshot.outbound.getValue("msg_1").subscriptionId)
    }

    @Test
    fun `default SIM follows the phone's default SMS SIM`() = runBlocking {
        h.sims.defaultSlot = 1
        engine.onSend(h.send("msg_1"))
        engine.pump()
        assertEquals(22, h.radio.sends.single().subscriptionId)
    }

    @Test
    fun `unavailable SIM slot fails instead of sending from another SIM`() = runBlocking {
        h.sims.available = mapOf(0 to 11)
        engine.onSend(h.send("msg_1", simSlot = 1))
        engine.pump()
        assertEquals(emptyList<RadioSend>(), h.radio.sends)
        assertEquals(SmsErrors.SIM_UNAVAILABLE, h.statuses.single().errorCode)
    }

    @Test
    fun `SIM is resolved when the message reaches the radio, not when it is accepted`() = runBlocking {
        h.sims.available = emptyMap()
        engine.onSend(h.send("msg_1", simSlot = 1))
        assertNull(h.statuses.firstOrNull())
        h.sims.available = mapOf(1 to 33)
        engine.pump()
        assertEquals(33, h.radio.sends.single().subscriptionId)
    }
}
