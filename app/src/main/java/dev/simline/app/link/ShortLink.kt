package dev.simline.app.link

import android.util.Log
import dev.simline.app.AppVariant
import dev.simline.app.BuildConfig
import dev.simline.app.SimlineApp
import dev.simline.app.catchup.LinkArbiter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A short connection without the foreground service. Used when an FCM push
 * arrives but Android won't let the app start [GatewayService] from the background, and by the
 * background catch-up ([dev.simline.app.catchup.CatchUpWorker]): open the link, say `hello`
 * (battery, SIMs, last seen), flush pending statuses and inbound texts, handle any `send` the
 * server has, and close once things go quiet or the window ends.
 *
 * Never runs alongside another connection: it takes the process's [LinkArbiter] first, and the
 * foreground service taking the link stops it on the spot.
 *
 * Runs on the calling thread (FCM's or WorkManager's worker thread) and blocks it for at most
 * the window. No foreground service, no new permission.
 */
object ShortLink {
    private const val TAG = "ShortLink"

    /** FCM gives `onMessageReceived` about 20 s; stay inside it. */
    const val WINDOW_MS = 18_000L

    /** After `hello`, close once nothing was sent or received for this long. */
    const val IDLE_MS = 5_000L

    enum class Outcome {
        /** The foreground link or another short connection holds the link; nothing done. */
        Busy,
        /** Connected and caught up. */
        Opened,
        /** Never connected (no network, server unreachable). */
        NoConnection,
        /** `401`: the device was unpaired; the pairing was cleared. */
        Unauthorized,
        /** This app version is refused: nothing is opened until it is updated. */
        UpdateRequired,
    }

    fun run(app: SimlineApp, windowMs: Long = WINDOW_MS, reason: String = "push"): Outcome {
        if (app.updates.required.value != null) return Outcome.UpdateRequired
        if (app.linkSender != null) return Outcome.Busy
        val done = CountDownLatch(1)
        lateinit var link: GatewayLink
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val opened = AtomicBoolean(false)
        val unauthorized = AtomicBoolean(false)
        val updateRequired = AtomicBoolean(false)
        val lastActivity = AtomicLong(System.currentTimeMillis())
        link = GatewayLink(
            url = GatewayLink.connectUrl(AppVariant.apiBaseUrl(app.store.pairing)),
            client = GatewayService.client,
            scope = scope,
            token = { app.store.pairing?.deviceToken },
            onFrame = { frame ->
                lastActivity.set(System.currentTimeMillis())
                LinkCallbacks.onFrame(app, link, frame)
            },
            onOpen = {
                opened.set(true)
                lastActivity.set(System.currentTimeMillis())
                LinkCallbacks.onOpen(app, link)
            },
            onUnauthorized = {
                unauthorized.set(true)
                app.store.clearPairing()
                done.countDown()
            },
            heartbeat = { LinkCallbacks.heartbeat(app, app) },
            log = { msg, t -> Log.i(TAG, msg, t); app.diagnostics.record("short", msg + (t?.let { " (${it.javaClass.simpleName})" } ?: "")) },
            appVersionCode = BuildConfig.VERSION_CODE,
            onUpdateRequired = { frame ->
                updateRequired.set(true)
                app.updates.onUpdateRequired(frame)
                done.countDown()
            },
        )
        val handle = LinkArbiter.ShortHandle {
            app.diagnostics.record("short", "stopped: foreground link took over")
            link.stop()
            done.countDown()
        }
        if (!app.arbiter.tryAcquireShort(handle)) {
            scope.cancel()
            return Outcome.Busy
        }
        val sender: (DeviceFrame) -> Boolean = { frame -> link.send(frame).also { if (it) lastActivity.set(System.currentTimeMillis()) } }
        app.linkSender = sender
        app.inboundOutbox.onAdded = { frame -> sender(frame) }
        app.diagnostics.record("short", "start ($reason, window ${windowMs / 1000}s)")
        val started = System.currentTimeMillis()
        try {
            link.start()
            while (!done.await(TICK_MS, TimeUnit.MILLISECONDS)) {
                val now = System.currentTimeMillis()
                if (now - started >= windowMs) break
                if (opened.get() && now - lastActivity.get() >= IDLE_MS) break
            }
        } finally {
            link.stop()
            // Only undo our own wiring: the service may have started meanwhile.
            if (app.linkSender === sender) {
                app.linkSender = null
                app.inboundOutbox.onAdded = null
            }
            scope.cancel()
            app.arbiter.releaseShort(handle)
        }
        val outcome = when {
            unauthorized.get() -> Outcome.Unauthorized
            updateRequired.get() -> Outcome.UpdateRequired
            opened.get() -> Outcome.Opened
            else -> Outcome.NoConnection
        }
        app.diagnostics.record("short", "end: $outcome after ${(System.currentTimeMillis() - started) / 1000}s")
        return outcome
    }

    private const val TICK_MS = 250L
}
