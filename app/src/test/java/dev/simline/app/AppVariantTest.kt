package dev.simline.app

import dev.simline.app.data.Pairing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Simline Community uses the server stored with the pairing for every call. */
class AppVariantTest {
    private val pairing = Pairing("dev_1", "sdt_x", "Acme", "Pixel 8", server = "https://sms.example.com")

    @Test
    fun `every call goes to the paired server`() {
        assertEquals("https://sms.example.com", AppVariant.apiBaseUrl(pairing))
        assertEquals("https://sms.example.com", AppVariant.dashboardUrl(pairing))
        assertTrue(AppVariant.pairingUsable(pairing))
    }

    @Test
    fun `without a server nothing leaves the phone and the pairing must be redone`() {
        assertTrue(AppVariant.apiBaseUrl(null).endsWith(".invalid"))
        assertFalse(AppVariant.pairingUsable(pairing.copy(server = null)))
    }

    @Test
    fun `no push and no Play`() {
        assertFalse(AppVariant.pushConfigured)
        assertNull(AppVariant.pushToken())
        assertFalse(AppVariant.UPDATE_URL.contains("play.google"))
    }
}
