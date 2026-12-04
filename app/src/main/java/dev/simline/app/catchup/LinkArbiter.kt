package dev.simline.app.catchup

/**
 * Who may hold a connection to Simline right now: at most one socket per process.
 *
 * - The foreground service's link ([dev.simline.app.link.GatewayService]) always wins: taking
 *   it stops a running short connection first, synchronously, before the service connects.
 * - A short connection ([dev.simline.app.link.ShortLink], from an FCM push or a catch-up run)
 *   only starts when nothing else holds the link, so two never overlap.
 *
 * Pure and thread-safe; the handles' [ShortHandle.stop] runs outside the lock.
 */
class LinkArbiter {

    fun interface ShortHandle {
        /** Close the short connection now and let its runner return. */
        fun stop()
    }

    private var foreground = false
    private var short: ShortHandle? = null

    /** The foreground service holds the link (connected or reconnecting). */
    val foregroundActive: Boolean @Synchronized get() = foreground

    /** A short connection is open. */
    val shortActive: Boolean @Synchronized get() = short != null

    /** False when the foreground link or another short connection holds it. */
    @Synchronized
    fun tryAcquireShort(handle: ShortHandle): Boolean {
        if (foreground || short != null) return false
        short = handle
        return true
    }

    @Synchronized
    fun releaseShort(handle: ShortHandle) {
        if (short === handle) short = null
    }

    /** The service is about to connect: any short connection is stopped first. */
    fun acquireForeground() {
        val preempted = synchronized(this) {
            foreground = true
            short.also { short = null }
        }
        preempted?.stop()
    }

    @Synchronized
    fun releaseForeground() {
        foreground = false
    }
}
