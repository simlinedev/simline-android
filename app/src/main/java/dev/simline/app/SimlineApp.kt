package dev.simline.app

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log
import dev.simline.app.catchup.CatchUp
import dev.simline.app.catchup.CatchUpStatus
import dev.simline.app.catchup.LinkArbiter
import dev.simline.app.data.DeviceStore
import dev.simline.app.diagnostics.DiagnosticsLog
import dev.simline.app.filters.FilterStore
import dev.simline.app.filters.FilterSync
import dev.simline.app.link.Battery
import dev.simline.app.link.DeviceFrame
import dev.simline.app.link.LinkState
import dev.simline.app.link.NetworkMonitor
import dev.simline.app.sms.AndroidTelephonyFacts
import dev.simline.app.sms.DataStoreSmsStateStore
import dev.simline.app.sms.InboundOutbox
import dev.simline.app.sms.SimSettings
import dev.simline.app.sms.SmsEngine
import dev.simline.app.sms.SmsSender
import dev.simline.app.sms.TelephonySimResolver
import dev.simline.app.ui.activity.ActivityLog
import dev.simline.app.update.AppUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Process-wide wiring. Kept deliberately small; a DI framework can come later if needed.
 */
class SimlineApp : Application() {

    lateinit var store: DeviceStore
        private set
    /** Process-wide scope for work that must outlive a screen or the service (SMS engine). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var smsEngine: SmsEngine
        private set
    lateinit var inboundOutbox: InboundOutbox
        private set
    /** Dashboard SIM settings from `config.sims` (SIMs screen, SIM_DISABLED safety net). */
    lateinit var simSettings: SimSettings
    /** The Home activity feed and today's counters (persisted). */
    lateinit var activityLog: ActivityLog
        private set
    /** Inbound filters: applied before a received text is stored. */
    lateinit var inboundFilters: FilterStore
        private set
    lateinit var filterSync: FilterSync
        private set
    /** Rolling local log for "Share diagnostics". Masked; nothing leaves the phone. */
    lateinit var diagnostics: DiagnosticsLog
        private set
    lateinit var catchUpStatus: CatchUpStatus
        private set
    /** At most one connection at a time: the foreground link, or one short connection. */
    val arbiter = LinkArbiter()
    /** Rings the background catch-up when a network shows up while the service isn't running. */
    private var network: NetworkMonitor? = null
    /** Update prompts: "Update required" (persisted) and "Update available". */
    lateinit var updates: AppUpdates
        private set

    /** Set by GatewayService while the link exists. */
    @Volatile var linkSender: ((DeviceFrame) -> Boolean)? = null
    @Volatile var linkState: StateFlow<LinkState> = MutableStateFlow(LinkState.Disconnected)

    /** Outbound messages waiting in the local queue, for `heartbeat.queueDepth`. Set by the SMS engine. */
    @Volatile var outboundQueueDepth: () -> Int = { 0 }

    override fun onCreate() {
        super.onCreate()
        store = DeviceStore(this)
        // A pairing without a server stored can't be used: pair again.
        store.pairing?.let { if (!AppVariant.pairingUsable(it)) store.clearPairing() }
        updates = AppUpdates.create(this, BuildConfig.VERSION_CODE)
        simSettings = SimSettings.create(this)
        val diagnostics = DiagnosticsLog.create(this).also { diagnostics = it }
        diagnostics.record("app", "process start, ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), paired=${store.isPaired}")
        catchUpStatus = CatchUpStatus.create(this)
        val activityLog = ActivityLog.create(this, appScope).also { activityLog = it }
        val filters = FilterStore.create(this).also { inboundFilters = it }
        filters.onBlocked = { reason -> diagnostics.record("filter", "incoming text not forwarded: $reason") }
        filterSync = FilterSync(filters, pairing = { store.pairing }, log = { diagnostics.record("filter", it) })
        smsEngine = SmsEngine(
            store = DataStoreSmsStateStore.create(this),
            radio = SmsSender(this),
            sims = TelephonySimResolver(AndroidTelephonyFacts(this), simSettings),
            link = { linkSender },
            log = { msg, e -> Log.w("SmsEngine", msg, e) },
            activity = { events ->
                activityLog.onEngine(events)
                diagnostics.onEngine(events)
            },
        )
        inboundOutbox = InboundOutbox(smsEngine, appScope, admit = filters::admit)
        smsEngine.start(appScope)
        outboundQueueDepth = { smsEngine.snapshot.queueDepth }
        AppVariant.initPush(this, store) // no-op: this build has no FCM
        if (store.isPaired) CatchUp.schedule(this)
        // A network showed up and the foreground link isn't running → catch up now.
        network = NetworkMonitor(this) {
            if (store.isPaired && !arbiter.foregroundActive && updates.required.value == null) CatchUp.ring(this)
        }.also { it.start() }
    }

    /**
     * Call after every connect. Status reports are never dropped: they are persisted and wait
     * for the next connect; recent ones are re-sent in case the socket died under them.
     */
    fun flushPendingStatuses() {
        appScope.launch { smsEngine.onLinkOpen() }
    }

    fun helloFrame(): DeviceFrame.Hello {
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = (batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        return DeviceFrame.Hello(
            appVersionCode = BuildConfig.VERSION_CODE,
            sims = smsEngine.sims.sims(),
            battery = Battery(level = if (level >= 0) level * 100 / scale else 0, charging = plugged),
            network = "unknown",
        )
    }
}
