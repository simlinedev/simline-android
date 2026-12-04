package dev.simline.app.filters

import dev.simline.app.link.InboundFilterRule
import dev.simline.app.link.InboundFilterRule.Companion.ALLOW
import dev.simline.app.link.InboundFilterRule.Companion.BLOCK
import dev.simline.app.link.InboundFilterRule.Companion.KEYWORD
import dev.simline.app.link.InboundFilterRule.Companion.SENDER
import dev.simline.app.link.InboundFilterRule.Companion.SENDER_PREFIX
import dev.simline.app.link.InboundFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which incoming texts are forwarded. */
class InboundFilterTest {

    private fun rule(action: String, match: String, value: String) = InboundFilterRule("r-$action-$match-$value", action, match, value)

    private fun decide(filters: InboundFilters, from: String = "+447700900123", body: String = "Hi there", slot: Int? = 0) =
        InboundFilter.decide(filters, from, body, slot)

    private val block = FilterDecision.Block(BlockReason.Rule)

    @Test fun `no filters forward everything`() {
        assertEquals(FilterDecision.Forward, decide(InboundFilters.NONE))
        assertEquals(FilterDecision.Forward, decide(InboundFilters.NONE, slot = null))
    }

    @Test fun `only the selected SIMs forward, and an unknown slot passes the SIM check`() {
        val sim0 = InboundFilters(simSlots = listOf(0))
        assertEquals(FilterDecision.Forward, decide(sim0, slot = 0))
        assertEquals(FilterDecision.Block(BlockReason.Sim), decide(sim0, slot = 1))
        // Android 8–9 or an OEM broadcast without the slot: better forwarded than silently lost.
        assertEquals(FilterDecision.Forward, decide(sim0, slot = null))
        // No SIM selected at all: nothing with a known slot is forwarded.
        assertEquals(FilterDecision.Block(BlockReason.Sim), decide(InboundFilters(simSlots = emptyList()), slot = 0))
    }

    @Test fun `the SIM check comes before allow rules`() {
        val f = InboundFilters(simSlots = listOf(1), rules = listOf(rule(ALLOW, SENDER, "MyBank")))
        assertEquals(FilterDecision.Block(BlockReason.Sim), decide(f, from = "MyBank", slot = 0))
    }

    @Test fun `sender rules ignore number formatting and the international prefix style`() {
        val f = InboundFilters(rules = listOf(rule(BLOCK, SENDER, "+44 7700 900-123")))
        assertEquals(block, decide(f, from = "+447700900123"))
        assertEquals(block, decide(f, from = "00447700900123"))
        assertEquals(block, decide(f, from = "+44 (7700) 900123"))
        assertEquals(FilterDecision.Forward, decide(f, from = "+447700900124"))
        assertEquals(FilterDecision.Forward, decide(f, from = "+4477009001234"))
    }

    @Test fun `alphanumeric sender names match whole and case-insensitively`() {
        val f = InboundFilters(rules = listOf(rule(BLOCK, SENDER, "MyBank")))
        assertEquals(block, decide(f, from = "MyBank"))
        assertEquals(block, decide(f, from = "MYBANK"))
        assertEquals(block, decide(f, from = "My Bank"))
        assertEquals(FilterDecision.Forward, decide(f, from = "MyBank2"))
        assertEquals(FilterDecision.Forward, decide(f, from = "NotMyBank"))
    }

    @Test fun `sender prefixes match the start of a number or a name`() {
        val f = InboundFilters(rules = listOf(rule(BLOCK, SENDER_PREFIX, "+2519"), rule(BLOCK, SENDER_PREFIX, "AD-")))
        assertEquals(block, decide(f, from = "+251911234567"))
        assertEquals(block, decide(f, from = "00251911234567"))
        assertEquals(FilterDecision.Forward, decide(f, from = "+251711234567"))
        assertEquals(block, decide(f, from = "ad-SHOPCO"))
    }

    @Test fun `keywords match anywhere in the text, case-insensitively`() {
        val f = InboundFilters(rules = listOf(rule(BLOCK, KEYWORD, "Promo")))
        assertEquals(block, decide(f, body = "Big PROMO this weekend"))
        assertEquals(block, decide(f, body = "promotion inside"))
        assertEquals(FilterDecision.Forward, decide(f, body = "Can I change the address?"))
    }

    @Test fun `allow rules win over block rules and the one-time code rule`() {
        val f = InboundFilters(
            blockOneTimeCodes = true,
            rules = listOf(rule(BLOCK, KEYWORD, "code"), rule(ALLOW, SENDER, "MyBank")),
        )
        assertEquals(FilterDecision.ForwardAllowed, decide(f, from = "MyBank", body = "Your code is 482913"))
    }

    @Test fun `with any allow rule, a text no allow rule matches is not forwarded`() {
        val f = InboundFilters(rules = listOf(rule(ALLOW, SENDER_PREFIX, "+44")))
        assertEquals(FilterDecision.ForwardAllowed, decide(f, from = "+447700900123"))
        assertEquals(FilterDecision.Block(BlockReason.NotAllowed), decide(f, from = "+33612345678"))
        assertEquals(FilterDecision.Block(BlockReason.NotAllowed), decide(f, from = "MyBank"))
    }

    @Test fun `one-time codes are held back only when the switch is on`() {
        val otp = "Your verification code is 482913. Don't share it."
        assertEquals(FilterDecision.Forward, decide(InboundFilters.NONE, body = otp))
        assertEquals(FilterDecision.Block(BlockReason.OneTimeCode), decide(InboundFilters(blockOneTimeCodes = true), body = otp))
        assertEquals(FilterDecision.Forward, decide(InboundFilters(blockOneTimeCodes = true), body = "See you at 6?"))
    }

    @Test fun `empty values and unknown rule kinds never match`() {
        val f = InboundFilters(rules = listOf(rule(BLOCK, KEYWORD, "  "), InboundFilterRule("x", BLOCK, "regex", ".*")))
        assertEquals(FilterDecision.Forward, decide(f, body = "anything"))
        assertTrue(decide(f).forwarded)
        assertFalse(FilterDecision.Block(BlockReason.Rule).forwarded)
    }
}
