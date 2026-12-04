package dev.simline.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairCodeTest {

    @Test fun `parses the dashboard QR url`() {
        assertEquals("KQ74XM", PairCode.parse("https://simline.dev/pair/KQ74XM"))
        assertEquals("KQ74XM", PairCode.parse("https://simline.dev/pair/kq7-4xm/"))
        assertEquals("KQ74XM", PairCode.parse("https://www.simline.dev/pair/KQ74XM?src=qr"))
    }

    @Test fun `accepts a bare code`() {
        assertEquals("KQ74XM", PairCode.parse(" kq7-4xm "))
    }

    @Test fun `rejects other QR codes`() {
        assertNull(PairCode.parse("https://evil.example/pair/KQ74XM"))
        assertNull(PairCode.parse("http://simline.dev/pair/KQ74XM"))
        assertNull(PairCode.parse("https://simline.dev/pair/KQ74"))
        assertNull(PairCode.parse("WIFI:S:home;T:WPA;P:secret;;"))
        assertNull(PairCode.parse(null))
    }

    @Test fun `normalizes typed input`() {
        assertEquals("AB12CD", PairCode.normalize("ab-12 cd99"))
        assertTrue(PairCode.isComplete("AB12CD"))
        assertFalse(PairCode.isComplete("AB12C"))
    }
}
