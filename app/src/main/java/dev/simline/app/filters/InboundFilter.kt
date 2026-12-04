package dev.simline.app.filters

import dev.simline.app.link.InboundFilterRule
import dev.simline.app.link.InboundFilters
import java.util.Locale

/** Why a text was or wasn't forwarded. Only the reason is ever logged, never the text or sender. */
sealed interface FilterDecision {
    data object Forward : FilterDecision
    data object ForwardAllowed : FilterDecision
    data class Block(val reason: BlockReason) : FilterDecision

    val forwarded: Boolean get() = this !is Block
}

enum class BlockReason {
    /** Received on a SIM that isn't selected. */
    Sim,
    /** A Block rule matched. */
    Rule,
    /** "Don't forward one-time codes". */
    OneTimeCode,
    /** Allow rules exist and none matched. */
    NotAllowed,
}

/**
 * Decides whether an incoming text is forwarded (the server's protocol, "Inbound filters"). Pure, so
 * it is unit-tested; the phone calls it before a text is stored, so a blocked text never leaves
 * the phone.
 *
 * Order:
 *  1. SIMs: when [InboundFilters.simSlots] is set and the slot is known and not in it, block.
 *     An unknown slot (Android 8–9, some OEM broadcasts) passes: better forwarded than lost.
 *  2. An Allow rule that matches forwards (it wins over Block rules and the one-time code rule).
 *  3. A Block rule that matches blocks.
 *  4. "Don't forward one-time codes" blocks what [OneTimeCodes] recognises.
 *  5. When any Allow rule exists, a text none of them matched is blocked (allowlist).
 */
object InboundFilter {

    fun decide(filters: InboundFilters, from: String, body: String, simSlot: Int?): FilterDecision {
        val slots = filters.simSlots
        if (slots != null && simSlot != null && simSlot !in slots) return FilterDecision.Block(BlockReason.Sim)
        val allows = filters.rules.filter { it.action == InboundFilterRule.ALLOW }
        if (allows.any { matches(it, from, body) }) return FilterDecision.ForwardAllowed
        if (filters.rules.any { it.action == InboundFilterRule.BLOCK && matches(it, from, body) }) {
            return FilterDecision.Block(BlockReason.Rule)
        }
        if (filters.blockOneTimeCodes && OneTimeCodes.looksLikeOneTimeCode(body)) return FilterDecision.Block(BlockReason.OneTimeCode)
        if (allows.isNotEmpty()) return FilterDecision.Block(BlockReason.NotAllowed)
        return FilterDecision.Forward
    }

    fun matches(rule: InboundFilterRule, from: String, body: String): Boolean {
        val value = rule.value.trim()
        if (value.isEmpty()) return false
        return when (rule.match) {
            InboundFilterRule.SENDER -> senderKey(from) == senderKey(value)
            InboundFilterRule.SENDER_PREFIX -> senderKey(from).startsWith(senderKey(value))
            InboundFilterRule.KEYWORD -> fold(body).contains(fold(value))
            else -> false // a kind this build doesn't know never blocks anything
        }
    }

    /**
     * How senders are compared. A number ("+44 7700-900 123", "0044 7700900123") becomes its
     * digits with one leading "+" for an international prefix; a name ("MyBank", "MY BANK") is
     * lowercased with spaces removed.
     */
    fun senderKey(sender: String): String {
        val s = sender.trim()
        if (s.isNotEmpty() && s.all { it.isDigit() || it in NUMBER_PUNCTUATION }) {
            val digits = s.filter { it.isDigit() }
            return when {
                s.startsWith("+") -> "+$digits"
                digits.startsWith("00") -> "+" + digits.removePrefix("00")
                else -> digits
            }
        }
        return fold(s).filterNot { it.isWhitespace() }
    }

    private fun fold(s: String): String = s.lowercase(Locale.ROOT)

    private const val NUMBER_PUNCTUATION = "+ -(). "
}
