package dev.simline.app.ui

/**
 * Pairing codes are 6 uppercase letters/digits (the server's protocol, "Pairing"). The dashboard
 * QR code encodes `https://simline.dev/pair/{code}`; the same URL is an App Link.
 */
object PairCode {
    const val LENGTH = 6
    private val CODE = Regex("^[A-Z0-9]{$LENGTH}$")
    private val PAIR_URL = Regex("^https://(www\\.)?simline\\.dev/pair/([A-Za-z0-9-]+)/?(\\?.*)?$")

    /** Keeps letters and digits, uppercased, at most 6 — for the code boxes. */
    fun normalize(raw: String): String =
        raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(LENGTH)

    fun isComplete(code: String): Boolean = CODE.matches(code)

    /** A scanned QR value or deep link → code, or null if it isn't a Simline pairing code. */
    fun parse(scanned: String?): String? {
        val value = scanned?.trim().orEmpty()
        if (value.isEmpty()) return null
        PAIR_URL.find(value)?.let { match ->
            val code = match.groupValues[2].uppercase().filter { it != '-' }
            return code.takeIf(::isComplete)
        }
        val bare = value.uppercase().filter { it != '-' && it != ' ' }
        return bare.takeIf(::isComplete)
    }
}
