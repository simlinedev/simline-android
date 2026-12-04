package dev.simline.app.link

import android.app.Notification
import android.app.PendingIntent
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import dev.simline.app.AppVariant
import dev.simline.app.BuildConfig
import dev.simline.app.R
import dev.simline.app.SimlineApp
import dev.simline.app.catchup.CatchUp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Foreground service (type remoteMessaging) that owns the [GatewayLink] while the phone is
 * paired. It shows the persistent "Simline is running" notification Play requires for
 * long-running work.
 *
 * Lifecycle:
 * - `START_STICKY`: if the process is killed, Android recreates the service and it reconnects.
 *   One service instance owns one [GatewayLink], which holds at most one socket.
 * - Started by the app, [BootReceiver] (reboot / app update) and [WakeMessagingService]
 *   (FCM wake or check-in). Repeated starts only nudge the existing link
 *   ([GatewayLink.reconnectNow]); a push to a running service nudges it directly ([nudge]).
 * - Stops itself when the phone is not paired, and on `401` (unpaired server side) after
 *   clearing the pairing, which sends the UI back to the pairing screen.
 * - Stops itself when the server refuses this app version (`updateRequired` /
 *   4003 / 426) and doesn't connect again until the app is updated or the user checks again.
 */
class GatewayService : LifecycleService() {

    private var link: GatewayLink? = null
    private var network: NetworkMonitor? = null
    private var foreground = false
    /** Set first thing in [onDestroy]: no notification may be posted after that. */
    @Volatile private var destroyed = false
    private var noticeJob: Job? = null
    private val app get() = application as SimlineApp

    override fun onCreate() {
        super.onCreate()
        if (!startInForeground()) {
            app.diagnostics.record("service", "could not enter foreground; stopping")
            stopSelf()
            return
        }
        // This version was refused; don't connect until it is updated or the user
        // taps "Check again".
        if (app.updates.required.value != null) {
            app.diagnostics.record("service", "not connecting: app update required")
            stopSelf()
            return
        }
        app.diagnostics.record("service", "started")
        // One connection at a time: a short catch-up / check-in connection closes first.
        app.arbiter.acquireForeground()
        foreground = true
        val link = GatewayLink(
            url = GatewayLink.connectUrl(AppVariant.apiBaseUrl(app.store.pairing)),
            client = client,
            scope = lifecycleScope,
            token = { app.store.pairing?.deviceToken },
            onFrame = ::handle,
            onOpen = ::onLinkOpen,
            onUnauthorized = { lifecycleScope.launch { onUnpairedByServer() } },
            heartbeat = { LinkCallbacks.heartbeat(this, app) },
            stateFlow = sharedState,
            log = { msg, t ->
                Log.i(TAG, msg, t)
                app.diagnostics.record("link", msg + (t?.let { " (${it.javaClass.simpleName})" } ?: ""))
            },
            retryAtFlow = sharedRetryAt,
            appVersionCode = BuildConfig.VERSION_CODE,
            onUpdateRequired = { frame ->
                Log.w(TAG, "Server requires an app update; stopping")
                app.updates.onUpdateRequired(frame)
                lifecycleScope.launch { stopSelf() }
            },
        )
        this.link = link
        activeLink = link
        app.linkSender = { frame -> link.send(frame) }
        app.inboundOutbox.onAdded = { frame -> link.send(frame) }
        app.linkState = sharedState
        network = NetworkMonitor(this) { change ->
            app.diagnostics.record("network", if (change == NetworkChange.Switched) "switched" else "available")
            link.reconnectNow(force = change == NetworkChange.Switched)
        }.also { it.start() }
        link.start()
        // Keep the ongoing notification truthful: "Sending · 3 queued", "Paused", "Reconnecting…".
        noticeJob = lifecycleScope.launch {
            combine(sharedState, app.smsEngine.stateFlow) { linkState, sms ->
                ServiceNotice.of(linkState, sms.sendingPaused, sms.queueDepth)
            }.distinctUntilChanged().collect(::showNotice)
        }
    }

    private fun showNotice(notice: ServiceNotice) {
        if (destroyed) return
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(noticeText(notice)))
        }.onFailure { Log.w(TAG, "Could not update the notification", it) }
    }

    private fun noticeText(n: ServiceNotice): String = when (n) {
        ServiceNotice.Ready -> getString(R.string.notification_text)
        is ServiceNotice.Sending -> resources.getQuantityString(R.plurals.notification_sending_queued, n.queued, n.queued)
        is ServiceNotice.Paused -> if (n.queued == 0) {
            getString(R.string.notification_paused)
        } else {
            resources.getQuantityString(R.plurals.notification_paused_queued, n.queued, n.queued)
        }
        is ServiceNotice.Reconnecting -> if (n.queued == 0) {
            getString(R.string.notification_reconnecting)
        } else {
            resources.getQuantityString(R.plurals.notification_reconnecting_queued, n.queued, n.queued)
        }
    }

    private fun notification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_simline)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .build()

    private fun openAppIntent(): PendingIntent? =
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!app.store.isPaired || link == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Already running: an FCM wake or an app start means "connect now if you are not".
        link?.reconnectNow(force = false)
        return START_STICKY
    }

    private fun onLinkOpen() {
        LinkCallbacks.onOpen(app, link ?: return)
    }

    private fun handle(frame: ServerFrame) {
        LinkCallbacks.onFrame(app, link ?: return, frame)
    }

    /** `401` on connect: the token was revoked. Forget it and stop; the UI shows pairing. */
    private fun onUnpairedByServer() {
        Log.w(TAG, "Device token rejected (401); clearing pairing")
        app.diagnostics.record("link", "device token rejected (401): unpaired by the server")
        CatchUp.cancel(this)
        app.store.clearPairing()
        stopSelf()
    }

    override fun onDestroy() {
        // Stop updating the notification before link.stop() flips the state to Disconnected:
        // otherwise a late "Reconnecting…" update re-posts it after Android removed the
        // foreground notification, and it stays forever (seen after "Disconnect this phone").
        destroyed = true
        noticeJob?.cancel()
        network?.stop()
        if (activeLink === link) activeLink = null
        link?.stop()
        app.linkSender = null
        app.inboundOutbox.onAdded = null
        if (foreground) {
            app.arbiter.releaseForeground()
            app.diagnostics.record("service", "stopped (paired=${app.store.isPaired})")
            // Still paired (the OS or the user stopped the service): catch up in the background.
            if (app.store.isPaired && app.updates.required.value == null) CatchUp.ring(this)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        runCatching { getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID) }
        super.onDestroy()
    }

    private fun startInForeground(): Boolean {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val notification = notification(getString(R.string.notification_text))
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            true
        } catch (e: Exception) {
            // e.g. ForegroundServiceStartNotAllowedException; the next app open or FCM wake retries.
            Log.w(TAG, "Could not enter foreground", e)
            false
        }
    }

    companion object {
        private const val TAG = "GatewayService"
        private const val CHANNEL_ID = "gateway"
        private const val NOTIFICATION_ID = 1

        /**
         * One client (connection pool, threads) for the process, reused across service restarts
         * and by [ShortLink].
         */
        internal val client by lazy { GatewayLink.defaultClient() }

        /** The running service's link, if any (same process). */
        @Volatile private var activeLink: GatewayLink? = null

        /** A push arrived while the service runs: connect now if not connected. False if not running. */
        fun nudge(): Boolean {
            val link = activeLink ?: return false
            link.reconnectNow(force = false)
            return true
        }

        /** Survives service restarts so the UI can keep observing one flow. */
        /** Internal for tests (set the link state the notification follows). */
        internal val sharedState = MutableStateFlow(LinkState.Disconnected)
        val state: StateFlow<LinkState> = sharedState

        private val sharedRetryAt = MutableStateFlow<Long?>(null)
        /** When the link retries (epoch ms) while disconnected; null otherwise. */
        val retryAt: StateFlow<Long?> = sharedRetryAt

        /** Returns false if Android refused the start (background start restrictions). */
        fun start(context: Context): Boolean = try {
            context.startForegroundService(Intent(context, GatewayService::class.java))
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not start GatewayService", e)
            false
        }

        /** FCM `wake`: start the service, or make the running one connect now. */
        fun wake(context: Context): Boolean = start(context)

        fun stop(context: Context) {
            context.stopService(Intent(context, GatewayService::class.java))
        }
    }
}

/** What the ongoing notification says. Pure, so it is unit-tested. */
sealed interface ServiceNotice {
    data object Ready : ServiceNotice
    data class Sending(val queued: Int) : ServiceNotice
    data class Paused(val queued: Int) : ServiceNotice
    data class Reconnecting(val queued: Int) : ServiceNotice

    companion object {
        fun of(link: LinkState, sendingPaused: Boolean, queued: Int): ServiceNotice {
            val q = queued.coerceAtLeast(0)
            return when {
                sendingPaused -> Paused(q)
                link != LinkState.Connected -> Reconnecting(q)
                q > 0 -> Sending(q)
                else -> Ready
            }
        }
    }
}
