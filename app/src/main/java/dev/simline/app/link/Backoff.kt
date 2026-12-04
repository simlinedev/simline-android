package dev.simline.app.link

import kotlin.math.min
import kotlin.random.Random

/**
 * Capped exponential backoff with "equal jitter": each delay is between half and all of
 * `min(maxMs, baseMs * 2^attempt)`, so a fleet of phones reconnecting after a server deploy
 * does not arrive in lockstep.
 */
class Backoff(
    private val baseMs: Long = 1_000,
    private val maxMs: Long = 60_000,
    private val random: Random? = Random.Default,
) {
    var attempt: Int = 0
        private set

    /** The ceiling for the current attempt, without jitter. */
    fun ceilingMs(): Long = min(maxMs, baseMs shl min(attempt, MAX_SHIFT))

    fun next(): Long {
        val ceiling = ceilingMs()
        attempt++
        val r = random ?: return ceiling
        val half = ceiling / 2
        return half + r.nextLong(ceiling - half + 1)
    }

    fun reset() {
        attempt = 0
    }

    private companion object {
        const val MAX_SHIFT = 20
    }
}
