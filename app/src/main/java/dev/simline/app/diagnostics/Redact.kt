package dev.simline.app.diagnostics

/**
 * Masking for everything that goes into the diagnostics log. Callers never pass
 * message text or tokens in the first place; this is the safety net that runs on every line:
 *  - phone numbers (7+ digits, with or without spaces, dashes, brackets) keep only the
 *    international prefix and the last two digits: "+44 7700 900123" → "+44•••••••23";
 *  - device tokens (`sdt_…`) and any other long opaque string (FCM tokens, keys) are replaced.
 */
object Redact {

    private const val MASK = '•'

    /** A run of 7+ digits, possibly separated by spaces, dots, dashes or brackets. */
    private val NUMBER = Regex("\\+?\\(?\\d(?:[\\d\\s().-]*\\d){6,}")
    /** ISO dates ("2026-11-28") look like numbers but are kept. */
    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
    private val DEVICE_TOKEN = Regex("sdt_[A-Za-z0-9_-]+")
    /** 40+ characters with no space: FCM registration tokens, API keys, JWTs. */
    private val OPAQUE = Regex("[A-Za-z0-9_:.=+/-]{40,}")

    fun line(text: String): String {
        var s = text.replace('\n', ' ').replace('\r', ' ')
        s = DEVICE_TOKEN.replace(s, "sdt_[redacted]")
        s = OPAQUE.replace(s) { m -> if (m.value.startsWith("sdt_")) m.value else "[redacted]" }
        s = NUMBER.replace(s) { m -> if (DATE.matches(m.value)) m.value else phone(m.value) }
        return s
    }

    /** "+44 7700 900123" → "+44•••••••23"; "0911234567" → "09••••••67". Short values: all masked. */
    fun phone(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        if (digits.length < 5) return MASK.toString().repeat(digits.length.coerceAtLeast(1))
        val plus = raw.trimStart().startsWith("+")
        val head = digits.take(2)
        val tail = digits.takeLast(2)
        return (if (plus) "+" else "") + head + MASK.toString().repeat(digits.length - 4) + tail
    }

    /**
     * A sender for display in diagnostics: numbers masked as [phone], names ("MyBank") reduced to
     * their first letter, so support can tell kinds of senders apart without learning who.
     */
    fun sender(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return "?"
        return if (s.count { it.isDigit() } >= 5) phone(s) else s.first() + MASK.toString().repeat(3)
    }
}
