package dev.simline.app.sms

import dev.simline.app.link.Sim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeliveryReportsTest {

    @Test
    fun `3gpp TP-Status ranges`() {
        assertEquals(DeliveryOutcome.Complete, DeliveryReports.classify("3gpp", 0x00))
        assertEquals(DeliveryOutcome.Complete, DeliveryReports.classify("3gpp", 0x02))
        assertEquals(DeliveryOutcome.Pending, DeliveryReports.classify("3gpp", 0x20))
        assertEquals(DeliveryOutcome.Pending, DeliveryReports.classify("3gpp", 0x3F))
        assertEquals(DeliveryOutcome.Failed("TP_STATUS_0x41"), DeliveryReports.classify("3gpp", 0x41))
        assertEquals(DeliveryOutcome.Failed("TP_STATUS_0x60"), DeliveryReports.classify("3gpp", 0x60))
        assertEquals(DeliveryOutcome.Pending, DeliveryReports.classify("3gpp", -1)) // STATUS_NONE
        assertEquals(DeliveryOutcome.Complete, DeliveryReports.classify(null, 0x00))
    }

    private fun cdma(errorClass: Int, messageStatus: Int) = ((errorClass shl 8) or messageStatus) shl 16

    @Test
    fun `3gpp2 status is decoded from the shifted bearer data fields`() {
        assertEquals(DeliveryOutcome.Complete, DeliveryReports.classify("3gpp2", cdma(0x00, 0x02))) // delivered
        assertEquals(DeliveryOutcome.Pending, DeliveryReports.classify("3gpp2", cdma(0x00, 0x00))) // only accepted
        assertEquals(DeliveryOutcome.Pending, DeliveryReports.classify("3gpp2", cdma(0x02, 0x04))) // temporary
        assertEquals(DeliveryOutcome.Pending, DeliveryReports.classify("3gpp2", cdma(0xFF, 0xFF))) // no status
        assertEquals(DeliveryOutcome.Failed("CDMA_STATUS_0x0307"), DeliveryReports.classify("3gpp2", cdma(0x03, 0x07)))
    }

    @Test
    fun `a 3gpp2 permanent error is never read as a GSM success`() {
        // The raw value would be "complete" if decoded as TP-Status by mistake.
        val raw = cdma(0x03, 0x00)
        assertEquals(DeliveryOutcome.Failed("CDMA_STATUS_0x0300"), DeliveryReports.classify("3gpp2", raw))
    }
}

class InboundMessagesTest {

    @Test
    fun `parts are joined and alphanumeric senders pass through`() {
        val f = InboundMessages.frame("MyBank", listOf("Your code ", null, "is 1234"), 0L, simSlot = 1, subscriptionId = 3)
        assertEquals("MyBank", f.from)
        assertEquals("Your code is 1234", f.body)
        assertEquals(1, f.simSlot)
        assertEquals("1970-01-01T00:00:00Z", f.receivedAt)
        assert(f.localId.matches(Regex("^in_[A-Za-z0-9]+$")))
    }

    @Test
    fun `localId is stable for the same message and differs otherwise`() {
        val a = InboundMessages.localId("+1555", "hi", 1L, 3)
        assertEquals(a, InboundMessages.localId("+1555", "hi", 1L, 3))
        assertNotEquals(a, InboundMessages.localId("+1555", "hi", 2L, 3))
        assertNotEquals(a, InboundMessages.localId("+1555", "hi", 1L, 4))
    }

    @Test
    fun `sim slot comes from the slot extra, else from the subscription`() {
        val slotExtra = mapOf("android.telephony.extra.SLOT_INDEX" to 1, "subscription" to 9)
        assertEquals(1, InboundMessages.simSlot(slotExtra::get) { 0 })

        val legacy = mapOf("slot" to 0)
        assertEquals(0, InboundMessages.simSlot(legacy::get) { null })

        val subOnly = mapOf("android.telephony.extra.SUBSCRIPTION_INDEX" to 22)
        assertEquals(1, InboundMessages.simSlot(subOnly::get) { if (it == 22) 1 else null })

        val invalid = mapOf("slot" to -1, "subscription" to -1)
        assertNull(InboundMessages.simSlot(invalid::get) { 0 })
    }
}

class TelephonySimResolverTest {

    private class Facts(
        override val sdkInt: Int = 34,
        val slots: Map<Int, Int> = mapOf(0 to 11, 1 to 22),
        val ready: Set<Int> = setOf(0, 1),
        val defaultSub: Int? = 11,
        val modems: Int = 2,
    ) : TelephonyFacts {
        override fun modemCount() = modems
        override fun subscriptionIdForSlot(slot: Int) = if (sdkInt >= 29) slots[slot] else null
        override fun slotForSubscription(subscriptionId: Int) =
            if (sdkInt >= 29) slots.entries.firstOrNull { it.value == subscriptionId }?.key else null
        override fun defaultSmsSubscriptionId() = defaultSub
        override fun isSimReady(slot: Int) = slot in ready
        override fun carrierName(subscriptionId: Int?) = "C$subscriptionId"
    }

    @Test
    fun `dual SIM maps slots to subscriptions`() {
        val r = TelephonySimResolver(Facts())
        assertEquals(SimTarget(0, 11), r.resolve(0))
        assertEquals(SimTarget(1, 22), r.resolve(1))
        assertEquals(SimTarget(0, 11), r.resolve(null))
        assertEquals(listOf(Sim(0, "C11", true, 11), Sim(1, "C22", false, 22)), r.sims())
    }

    @Test
    fun `default SMS SIM in slot 2`() {
        val r = TelephonySimResolver(Facts(defaultSub = 22))
        assertEquals(SimTarget(1, 22), r.resolve(null))
        assertEquals(listOf(false, true), r.sims().map { it.isDefault })
    }

    @Test
    fun `empty, locked or out of range slots are unavailable`() {
        val r = TelephonySimResolver(Facts(ready = setOf(0)))
        assertNull(r.resolve(1))
        assertNull(r.resolve(2))
        assertNull(r.resolve(-1))
        assertEquals(listOf(Sim(0, "C11", true, 11)), r.sims())
    }

    @Test
    fun `no default SMS SIM uses the lowest ready slot instead of a SIM picker`() {
        val r = TelephonySimResolver(Facts(defaultSub = null, ready = setOf(1)))
        assertEquals(SimTarget(1, 22), r.resolve(null))
        assertEquals(listOf(Sim(1, "C22", true, 22)), r.sims()) // a lone SIM is the default
    }

    @Test
    fun `no SIM at all reports an empty list`() {
        val r = TelephonySimResolver(Facts(ready = emptySet(), defaultSub = null))
        assertEquals(emptyList<Sim>(), r.sims())
        assertNull(r.resolve(0))
    }

    @Test
    fun `Android 8-9 single SIM uses the default SmsManager`() {
        val r = TelephonySimResolver(Facts(sdkInt = 28, modems = 1, ready = setOf(0)))
        assertEquals(SimTarget(0, null), r.resolve(0))
        assertEquals(11, r.resolve(null)?.subscriptionId)
        assertEquals(listOf(Sim(0, "C11", true)), r.sims())
    }

    @Test
    fun `Android 8-9 dual SIM cannot address a slot without READ_PHONE_STATE, so it fails`() {
        val r = TelephonySimResolver(Facts(sdkInt = 28))
        assertNull(r.resolve(1))
        assertNull(r.resolve(0))
        assertEquals(11, r.resolve(null)?.subscriptionId) // the default SMS SIM still works
        assertEquals(1, r.sims().size)
    }
}
