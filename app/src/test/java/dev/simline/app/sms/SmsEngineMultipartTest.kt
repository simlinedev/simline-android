package dev.simline.app.sms

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** One final status per message, whatever order and multiplicity the per-part results come in. */
class SmsEngineMultipartTest {

    private val h = Harness()
    private val engine get() = h.engine

    @Before
    fun threeParts() = runBlocking {
        engine.onSend(h.send("msg_1", body = "x".repeat(30)))
        engine.pump()
        assertEquals(3, h.radio.sends.single().parts.size)
    }

    private fun sent(part: Int, ok: Boolean = true, code: String? = null) =
        runBlocking { engine.onSentResult("msg_1", 1, part, ok, code) }

    private fun delivered(part: Int, outcome: DeliveryOutcome = DeliveryOutcome.Complete) =
        runBlocking { engine.onDeliveryReport("msg_1", 1, part, outcome) }

    @Test
    fun `sent is reported only when the last part is sent, in any order`() {
        sent(2); sent(0)
        assertTrue(h.statuses.isEmpty())
        sent(1)
        assertEquals(listOf("sent"), h.statesOf("msg_1"))
    }

    @Test
    fun `duplicate part results are counted once`() {
        sent(0); sent(0); sent(1)
        assertTrue(h.statuses.isEmpty())
        sent(2); sent(2)
        delivered(0); delivered(0); delivered(1)
        assertEquals(listOf("sent"), h.statesOf("msg_1"))
        delivered(2)
        assertEquals(listOf("sent", "delivered"), h.statesOf("msg_1"))
    }

    @Test
    fun `out of range part indexes are ignored`() {
        sent(3); sent(-1); sent(0); sent(1)
        assertTrue(h.statuses.isEmpty())
    }

    @Test
    fun `one failed part fails the whole message and later results are ignored`() {
        sent(0)
        sent(1, ok = false, code = "RESULT_ERROR_GENERIC_FAILURE")
        sent(2)
        delivered(0); delivered(1); delivered(2)

        assertEquals(listOf("failed"), h.statesOf("msg_1"))
        assertEquals("RESULT_ERROR_GENERIC_FAILURE", h.statuses.single().errorCode)
        assertEquals(3, h.statuses.single().parts)
    }

    @Test
    fun `a failure for a part already reported sent is ignored`() {
        sent(0); sent(1); sent(2)
        sent(1, ok = false, code = "RESULT_ERROR_GENERIC_FAILURE")
        assertEquals(listOf("sent"), h.statesOf("msg_1"))
    }

    @Test
    fun `one part rejected by the carrier fails the message after sent`() {
        sent(0); sent(1); sent(2)
        delivered(0)
        delivered(1, DeliveryOutcome.Failed("TP_STATUS_0x41"))
        delivered(2)
        assertEquals(listOf("sent", "failed"), h.statesOf("msg_1"))
    }

    @Test
    fun `pending delivery reports wait for the final one`() {
        sent(0); sent(1); sent(2)
        delivered(0, DeliveryOutcome.Pending)
        delivered(0); delivered(1)
        delivered(2, DeliveryOutcome.Pending)
        assertEquals(listOf("sent"), h.statesOf("msg_1"))
        delivered(2)
        assertEquals(listOf("sent", "delivered"), h.statesOf("msg_1"))
    }

    @Test
    fun `delivery reports racing ahead of sent results still give sent then delivered`() {
        delivered(0); delivered(1)
        sent(0)
        assertTrue(h.statuses.isEmpty())
        delivered(2)
        assertEquals(listOf("sent", "delivered"), h.statesOf("msg_1"))
        // Late sent results after the final status change nothing.
        sent(1); sent(2)
        assertEquals(listOf("sent", "delivered"), h.statesOf("msg_1"))
    }

    @Test
    fun `single part message`() = runBlocking {
        engine.onSend(h.send("msg_2", body = "short"))
        engine.pump()
        engine.onSentResult("msg_2", 1, 0, ok = true, errorCode = null)
        engine.onDeliveryReport("msg_2", 1, 0, DeliveryOutcome.Complete)
        assertEquals(listOf("sent", "delivered"), h.statesOf("msg_2"))
        assertTrue(h.statuses.filter { it.id == "msg_2" }.all { it.parts == 1 })
    }
}
