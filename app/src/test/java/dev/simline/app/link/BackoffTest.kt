package dev.simline.app.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BackoffTest {

    @Test
    fun `doubles from the base and caps at the max`() {
        val backoff = Backoff(baseMs = 1_000, maxMs = 60_000, random = null)
        val delays = List(9) { backoff.next() }
        assertEquals(listOf(1_000L, 2_000, 4_000, 8_000, 16_000, 32_000, 60_000, 60_000, 60_000), delays)
    }

    @Test
    fun `reset starts again from the base`() {
        val backoff = Backoff(baseMs = 500, maxMs = 10_000, random = null)
        repeat(5) { backoff.next() }
        backoff.reset()
        assertEquals(0, backoff.attempt)
        assertEquals(500L, backoff.next())
    }

    @Test
    fun `jitter stays between half and all of the ceiling`() {
        val backoff = Backoff(baseMs = 1_000, maxMs = 60_000, random = Random(42))
        repeat(200) {
            val ceiling = backoff.ceilingMs()
            val d = backoff.next()
            assertTrue("$d not in [${ceiling / 2}, $ceiling]", d in ceiling / 2..ceiling)
        }
    }

    @Test
    fun `does not overflow after many attempts`() {
        val backoff = Backoff(baseMs = 1_000, maxMs = 60_000, random = null)
        repeat(10_000) { backoff.next() }
        assertEquals(60_000L, backoff.next())
    }
}
