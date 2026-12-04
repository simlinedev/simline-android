package dev.simline.app.link

import dev.simline.app.ui.PairCode
import dev.simline.app.ui.PairTarget
import java.net.URI
import java.net.URLDecoder

/**
 * A Simline server's pairing QR code / deep link (mirrors `parsePairingLink` in the server's
 * src/protocol):
 *
 *     simline://pair?code=KQ74XM&server=https%3A%2F%2Fsms.example.com
 *
 * Also takes `https://simline.dev/pair/{code}` and a bare code (code only, no server). Whether
 * the server may be plain http is [ServerUrl]'s call, made before connecting.
 */
object PairingLink {
    private val SIMLINE = Regex("^simline://pair/?\\?(.*)$", RegexOption.IGNORE_CASE)

    fun parse(value: String): PairTarget? {
        val text = value.trim()
        if (text.startsWith("simline:", ignoreCase = true)) {
            val query = SIMLINE.find(text)?.groupValues?.get(1) ?: return null
            val params = queryParams(query)
            val code = normalizeCode(params["code"].orEmpty()) ?: return null
            val rawServer = params["server"]
            if (rawServer.isNullOrEmpty()) return PairTarget(code)
            val server = origin(rawServer) ?: return null
            return PairTarget(code, server)
        }
        return PairCode.parse(text)?.let { PairTarget(it) }
    }

    /** `https://host[:port]` (lower-case scheme and host, no default port), or null. */
    internal fun origin(raw: String): String? {
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        if (uri.rawUserInfo != null) return null
        val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val port = uri.port.takeIf { it != -1 && it != defaultPort(scheme) }
        return "$scheme://$host" + (port?.let { ":$it" } ?: "")
    }

    private fun defaultPort(scheme: String) = if (scheme == "https") 443 else 80

    private fun normalizeCode(raw: String): String? =
        raw.uppercase().filter { it != '-' && !it.isWhitespace() }.takeIf { PairCode.isComplete(it) }

    /** First value wins; `+` is a space, like a form. */
    private fun queryParams(query: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            val key = decode(if (eq < 0) part else part.substring(0, eq))
            if (key !in out) out[key] = if (eq < 0) "" else decode(part.substring(eq + 1))
        }
        return out
    }

    private fun decode(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault("")
}
