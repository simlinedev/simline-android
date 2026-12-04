package dev.simline.app.ui.filters

import dev.simline.app.link.InboundFilterRule
import dev.simline.app.link.InboundFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Edits made on the filters screen. */
class FilterEditsTest {

    @Test fun `unticking a SIM lists the others, ticking all of them again means every SIM`() {
        val all = listOf(0, 1)
        val one = FilterEdits.toggleSim(InboundFilters.NONE, all, slot = 1, forward = false)
        assertEquals(listOf(0), one.simSlots)
        val none = FilterEdits.toggleSim(one, all, slot = 0, forward = false)
        assertEquals(emptyList<Int>(), none.simSlots)
        assertNull(FilterEdits.toggleSim(FilterEdits.toggleSim(none, all, 0, true), all, 1, true).simSlots)
    }

    @Test fun `rules are trimmed, capped, and not added twice`() {
        var f = FilterEdits.addRule(InboundFilters.NONE, InboundFilterRule.BLOCK, InboundFilterRule.SENDER, "  MyBank ", id = "a")
        f = FilterEdits.addRule(f, InboundFilterRule.BLOCK, InboundFilterRule.SENDER, "mybank", id = "b")
        f = FilterEdits.addRule(f, InboundFilterRule.BLOCK, InboundFilterRule.KEYWORD, "   ", id = "c")
        f = FilterEdits.addRule(f, InboundFilterRule.ALLOW, InboundFilterRule.KEYWORD, "x".repeat(80), id = "d")
        assertEquals(listOf("a" to "MyBank", "d" to "x".repeat(64)), f.rules.map { it.id to it.value })
        assertEquals(listOf("d"), FilterEdits.removeRule(f, "a").rules.map { it.id })
    }

    @Test fun `no more than 50 rules`() {
        var f = InboundFilters.NONE
        repeat(60) { f = FilterEdits.addRule(f, InboundFilterRule.BLOCK, InboundFilterRule.KEYWORD, "w$it") }
        assertEquals(InboundFilters.MAX_RULES, f.rules.size)
    }
}
