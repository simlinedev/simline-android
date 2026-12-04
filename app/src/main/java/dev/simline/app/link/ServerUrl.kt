package dev.simline.app.link

/**
 * The server address typed (or scanned) on the Pair screen → the origin every API call and the
 * WebSocket use. https only; plain http is allowed in debug builds for a server on this machine
 * or network (localhost, the emulator's 10.0.2.2, private LAN addresses) so `wrangler dev` works.
 */
object ServerUrl {
    sealed interface Result {
        /** `https://host[:port]`, without a path. */
        data class Ok(val origin: String) : Result
        data object Empty : Result
        data object Invalid : Result
        /** http:// where only https:// is allowed. */
        data object NeedsHttps : Result
    }

    /**
     * @param allowLocalHttp debug builds: http:// to a local or private-network host.
     */
    fun parse(input: String, allowLocalHttp: Boolean): Result {
        val text = input.trim().trimEnd('/')
        if (text.isEmpty()) return Result.Empty
        // "sms.example.com" means https://sms.example.com.
        val withScheme = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(text)) text else "https://$text"
        val scheme = withScheme.substringBefore("://").lowercase()
        if (scheme != "https" && scheme != "http") return Result.Invalid
        val afterScheme = withScheme.substringAfter("://")
        // A path, query or fragment means it isn't a server address (the API is at the root).
        val authority = afterScheme.substringBefore('/')
        if (afterScheme.length > authority.length || '?' in authority || '#' in authority) return Result.Invalid
        if ('@' in authority || ' ' in authority) return Result.Invalid
        val origin = PairingLink.origin(withScheme) ?: return Result.Invalid
        val host = hostOf(origin)
        if (!host.contains('.') && host != "localhost" && !host.startsWith("[")) return Result.Invalid
        if (scheme == "http" && !(allowLocalHttp && isLocal(host))) return Result.NeedsHttps
        return Result.Ok(origin)
    }

    private fun hostOf(origin: String): String {
        val rest = origin.substringAfter("://")
        return if (rest.startsWith("[")) rest.substringBefore("]") + "]" else rest.substringBefore(':')
    }

    /** localhost, loopback, the emulator's host alias, and private (RFC 1918) IPv4 addresses. */
    fun isLocal(host: String): Boolean {
        val h = host.lowercase()
        if (h == "localhost" || h == "[::1]" || h == "10.0.2.2") return true
        val parts = h.split('.').map { it.toIntOrNull() ?: return false }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return false
        val (a, b) = parts
        return a == 127 || a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168)
    }
}
