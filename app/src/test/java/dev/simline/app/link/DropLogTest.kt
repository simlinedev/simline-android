package dev.simline.app.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DropLogTest {
    private var stored: String? = null
    private val log = DropLog(read = { stored }, write = { stored = it })
    private val hour = 3_600_000L
    private val t0 = 1_800_000_000_000L

    @Test fun `three drops in 24 hours are frequent`() {
        log.record(t0)
        log.record(t0 + hour)
        assertFalse(log.frequent(t0 + hour))
        log.record(t0 + 2 * hour)
        assertTrue(log.frequent(t0 + 2 * hour))
        assertEquals(3, log.count(t0 + 2 * hour))
    }

    @Test fun `drops older than a day stop counting and are pruned`() {
        log.record(t0)
        log.record(t0 + hour)
        log.record(t0 + 2 * hour)
        assertEquals(2, log.count(t0 + DropLog.WINDOW_MS + hour / 2))
        log.record(t0 + DropLog.WINDOW_MS + 3 * hour)
        assertEquals(listOf(t0 + DropLog.WINDOW_MS + 3 * hour), stored!!.split(',').map { it.toLong() })
    }

    @Test fun `survives garbage in storage`() {
        stored = "x,,12,"
        assertEquals(0, log.count(t0))
        log.record(t0)
        assertEquals(1, log.count(t0))
    }
}
