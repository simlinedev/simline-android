package dev.simline.app.ui

/**
 * Where to pair, from a QR code or deep link: the code, and the server when the link names one
 * (Simline Community's `simline://pair?code=…&server=…`, the server's protocol, "Pairing").
 */
data class PairTarget(val code: String, val server: String? = null)
