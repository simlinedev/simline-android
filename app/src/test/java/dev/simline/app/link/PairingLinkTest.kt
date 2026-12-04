package dev.simline.app.link

import dev.simline.app.AppVariant
import dev.simline.app.ui.PairTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Mirrors the `pairing links` tests in the server's src/protocol. */
class PairingLinkTest {

    @Test
    fun `a dashboard QR code gives the code and the server`() {
        assertEquals(
            PairTarget("KQ74XM", "https://sms.example.com"),
            PairingLink.parse("simline://pair?code=KQ74XM&server=https%3A%2F%2Fsms.example.com"),
        )
        // Any order, any case, a dashed code, a trailing slash, a non-default port.
        assertEquals(
            PairTarget("KQ74XM", "https://sms.example.com:8443"),
            PairingLink.parse("  SIMLINE://pair?server=https%3A%2F%2FSMS.example.com%3A8443%2F&code=kq7-4xm "),
        )
        // The default port is dropped, like a browser's origin.
        assertEquals(
            PairTarget("KQ74XM", "https://sms.example.com"),
            PairingLink.parse("simline://pair?code=KQ74XM&server=https%3A%2F%2Fsms.example.com%3A443"),
        )
        assertEquals(
            PairTarget("KQ74XM", "http://10.0.2.2:8787"),
            PairingLink.parse("simline://pair/?code=KQ74XM&server=http%3A%2F%2F10.0.2.2%3A8787"),
        )
    }

    @Test
    fun `a link without a server, the hosted link and a bare code give the code only`() {
        assertEquals(PairTarget("KQ74XM"), PairingLink.parse("simline://pair?code=KQ74XM"))
        assertEquals(PairTarget("KQ74XM"), PairingLink.parse("simline://pair?code=KQ74XM&server="))
        assertEquals(PairTarget("KQ74XM"), PairingLink.parse("https://simline.dev/pair/KQ74XM"))
        assertEquals(PairTarget("KQ74XM"), PairingLink.parse("kq7-4xm"))
    }

    @Test
    fun `anything else is not a pairing link`() {
        for (value in listOf(
            "",
            "simline://pair?code=KQ74",
            "simline://unpair?code=KQ74XM",
            "simline://pair?code=KQ74XM&server=ftp%3A%2F%2Fexample.com",
            "simline://pair?code=KQ74XM&server=https%3A%2F%2Fuser%3Apw%40example.com",
            "simline://pair?code=KQ74XM&server=not%20a%20url",
            "https://example.com/pair/KQ74XM",
            "hello world",
        )) {
            assertNull(value, PairingLink.parse(value))
        }
    }

    @Test
    fun `opened links go through the same parser`() {
        assertEquals(
            PairTarget("KQ74XM", "https://sms.example.com"),
            AppVariant.pairTarget("simline://pair?code=KQ74XM&server=https%3A%2F%2Fsms.example.com"),
        )
        assertNull(AppVariant.pairTarget(null))
    }
}
