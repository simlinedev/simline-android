package dev.simline.app.filters

import java.text.Normalizer
import java.util.Locale

/**
 * "Don't forward one-time codes": recognises verification / sign-in / one-time
 * password texts in English and French. A text counts when it has both
 *  - a code: 4–8 digits ("482913"), digits in two groups ("482 913", "482-913"), or a short
 *    capitals-and-digits token with mostly digits ("G-482913", "A7K2P9"); and
 *  - a word that says it is one ("code", "OTP", "verification", "mot de passe", "connexion"…).
 *
 * Both are required so "Your order 48291 has shipped" or "Use code SAVE20" are still forwarded.
 * It errs towards matching: a text it holds back stays on the phone, where the user can read it.
 */
object OneTimeCodes {

    fun looksLikeOneTimeCode(body: String): Boolean {
        if (body.isBlank()) return false
        val text = plain(body)
        return hasKeyword(text) && hasCode(body)
    }

    internal fun hasKeyword(plainText: String): Boolean =
        KEYWORDS.any { plainText.contains(it) } || WORD_KEYWORDS.containsMatchIn(plainText)

    internal fun hasCode(body: String): Boolean =
        DIGIT_CODES.any { it.containsMatchIn(body) } ||
            MIXED_CODE.findAll(body).any { m ->
                val digits = m.value.count(Char::isDigit)
                val letters = m.value.count(Char::isLetter)
                letters > 0 && digits >= 2 && digits >= letters
            }

    /** Lowercase without accents, so "Vérification" and "verification" read the same. */
    private fun plain(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)

    /** Matched anywhere (already lowercase, without accents). */
    private val KEYWORDS = listOf(
        // English
        "verification", "verify", "one-time", "one time", "passcode", "password", "security code",
        "login code", "log in", "log-in", "sign in", "sign-in", "signin", "authentication", "authenticate",
        "confirmation code", "access code", "do not share", "don't share", "never share",
        // French
        "code de verification", "code de confirmation", "code de securite", "code d'acces", "code d acces",
        "mot de passe", "usage unique", "authentification", "connexion", "identification",
        "ne le partagez", "ne partagez", "ne communiquez", "ne transmettez",
    )

    /** Matched as whole words only ("code" but not "barcode"; "otp" but not "otpx"). */
    private val WORD_KEYWORDS = Regex("\\b(?:codes?|otp|pin|2fa|mfa|tan|mdp)\\b")

    private val DIGIT_CODES = listOf(
        // 4–8 digits on their own (not part of a longer or spaced-out number, a date, a time or
        // an amount).
        Regex("(?<![\\d.,:/+]|\\d[ -]|[€\\$£]\\s?)\\d{4,8}(?![.,:/ -]\\d|\\d|\\s?[€\\$£%])"),
        // Two groups of 3–4 digits: "482 913", "482-913".
        Regex("(?<![\\d.,:/+]|\\d[ -]|[€\\$£]\\s?)\\d{3,4}[ -]\\d{3,4}(?![.,:/ -]\\d|\\d|\\s?[€\\$£%])"),
    )

    /**
     * Prefixed or mixed tokens: "G-482913", "A7K2P9". Only counted with at least as many digits
     * as letters, so promo codes like "SAVE20" are not.
     */
    private val MIXED_CODE = Regex("\\b[A-Z0-9]{1,4}-?[A-Z0-9]{3,8}\\b")
}
