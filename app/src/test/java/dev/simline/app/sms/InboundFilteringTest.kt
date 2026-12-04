package dev.simline.app.sms

import dev.simline.app.filters.InboundFilter
import dev.simline.app.link.DeviceFrame
import dev.simline.app.link.InboundFilterRule
import dev.simline.app.link.InboundFilters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The inbound filters run before a text is persisted, so a blocked text is never
 * written to disk, never handed to the link and never shows up in the activity feed.
 */
class InboundFilteringTest {

    private val filters = InboundFilters(
        blockOneTimeCodes = true,
        rules = listOf(InboundFilterRule("r1", "block", "sender", "MyBank")),
    )

    private fun inbound(from: String, body: String, slot: Int? = 0) = InboundMessages.frame(
        from = from,
        bodies = listOf(body),
        timestampMs = Harness.T0,
        simSlot = slot,
        subscriptionId = 11,
    )

    private fun outbox(h: Harness, sent: MutableList<DeviceFrame.Inbound>) =
        InboundOutbox(h.engine, CoroutineScope(Dispatchers.Unconfined), admit = { InboundFilter.decide(filters, it.from, it.body, it.simSlot).forwarded })
            .also { it.onAdded = { frame -> sent += frame } }

    @Test fun `a blocked text is neither stored nor sent`() = runBlocking {
        val h = Harness()
        val sent = mutableListOf<DeviceFrame.Inbound>()
        val out = outbox(h, sent)

        assertFalse(out.add(inbound("MyBank", "Your balance is 1,234.56")))
        assertFalse(out.add(inbound("+447700900123", "Your verification code is 482913")))
        assertEquals(0, out.size)
        assertTrue(sent.isEmpty())
        // Nothing about them reached the disk: not the text, not the sender.
        val disk = h.disk.bytes?.decodeToString().orEmpty()
        assertFalse(disk.contains("balance"))
        assertFalse(disk.contains("MyBank"))
        assertFalse(disk.contains("482913"))
        assertTrue(h.frames.none { it is DeviceFrame.Inbound })
    }

    @Test fun `an allowed text is persisted before it is sent, and survives a restart`() = runBlocking {
        val h = Harness()
        val sent = mutableListOf<DeviceFrame.Inbound>()
        val out = outbox(h, sent)

        assertTrue(out.add(inbound("+447700900123", "Can I change the address?")))
        assertEquals(1, sent.size)
        assertTrue(h.disk.bytes!!.decodeToString().contains("Can I change the address?"))
        h.restart()
        assertEquals(listOf("Can I change the address?"), h.engine.unacknowledgedInboundAfterLoad().map { it.body })
    }

    private suspend fun SmsEngine.unacknowledgedInboundAfterLoad(): List<DeviceFrame.Inbound> {
        flushStatuses() // loads the state from disk
        return unacknowledgedInbound()
    }
}
