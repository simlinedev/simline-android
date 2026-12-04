package dev.simline.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import dev.simline.app.catchup.CatchUp
import dev.simline.app.data.Pairing
import dev.simline.app.diagnostics.DiagnosticsReport
import dev.simline.app.diagnostics.DiagnosticsUpload
import dev.simline.app.link.DropLog
import dev.simline.app.link.GatewayService
import dev.simline.app.link.LinkState
import dev.simline.app.ui.DeviceFacts
import dev.simline.app.ui.DisclosureScreen
import dev.simline.app.ui.HomeScreen
import dev.simline.app.ui.HomeUiState
import dev.simline.app.ui.PairTarget
import dev.simline.app.ui.PairScreen
import dev.simline.app.ui.TestMessageDialog
import dev.simline.app.ui.TestMessageSender
import dev.simline.app.ui.filters.FilterSim
import dev.simline.app.ui.filters.FiltersEntry
import dev.simline.app.ui.filters.FiltersScreen
import dev.simline.app.ui.filters.FiltersUiState
import dev.simline.app.ui.health.DiagnosticsSendState
import dev.simline.app.ui.UpdateRequiredScreen
import dev.simline.app.update.APK_PAGE_URL
import dev.simline.app.update.AppUpdater
import dev.simline.app.ui.health.GuideAction
import dev.simline.app.ui.health.HealthCheck
import dev.simline.app.ui.health.HealthCheckScreen
import dev.simline.app.ui.health.Oem
import dev.simline.app.ui.health.OemGuides
import dev.simline.app.ui.health.RestrictedSettings
import dev.simline.app.ui.health.SettingsIntents
import dev.simline.app.ui.health.readHealth
import dev.simline.app.ui.sims.SimsEntry
import dev.simline.app.ui.sims.SimsScreen
import dev.simline.app.ui.sims.SimsUiState
import dev.simline.app.ui.sims.defaultSim
import dev.simline.app.ui.sims.simsUiState
import dev.simline.app.ui.state.ConnectionStatus
import dev.simline.app.ui.state.ReliabilityIssue
import dev.simline.app.ui.state.UiPrefs
import dev.simline.app.ui.state.isOnline
import dev.simline.app.ui.state.reliabilityBanner
import dev.simline.app.ui.state.reliabilityOf
import dev.simline.app.ui.theme.SimlineTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/**
 * Flow: prominent disclosure → system permission prompt → pairing → home (→ health check).
 * The SMS permission prompt is only ever launched from the disclosure's "Agree and continue"
 * (Play requirement); every other path to SMS access routes back through the disclosure.
 */
class MainActivity : ComponentActivity() {

    private enum class Step { Disclosure, Pair, Home, Health, Sims, Filters }

    private var step by mutableStateOf(Step.Disclosure)
    /** From a pairing link ([AppVariant.pairTarget]); survives the disclosure step. */
    private var pendingPair by mutableStateOf<PairTarget?>(null)
    /** Bumped on resume and after permission results so checks re-read system state. */
    private var refreshTick by mutableIntStateOf(0)
    private var showTestDialog by mutableStateOf(false)
    /** "Send to Simline support": last result, shown on the health screen. */
    private var diagnosticsSend by mutableStateOf<DiagnosticsSendState?>(null)

    private val app get() = application as SimlineApp
    private val uiPrefs by lazy { UiPrefs.get(this) }
    private val testSender by lazy { TestMessageSender(this, app.activityLog, app.appScope) }

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val smsGranted = SMS_PERMISSIONS.all { results[it] == true || hasPermission(it) }
            val noDialog = !smsGranted && SMS_PERMISSIONS.none(::shouldShowRequestPermissionRationale)
            uiPrefs.smsDeniedWithoutDialog = noDialog
            refreshTick++
            if (smsGranted) {
                app.store.disclosureAccepted = true
                step = nextStep()
                if (step == Step.Home) GatewayService.start(this)
            } else if (noDialog && !restrictedHelp()) {
                // Denied for good: Android no longer shows the dialog, so open App info. (A
                // sideloaded install blocked by restricted settings shows the steps instead.)
                SettingsIntents.open(this, SettingsIntents.appDetails(this))
            }
            // Otherwise stay on the disclosure; the app cannot work without SMS access.
        }

    /** An in-app update flow's result (none in this build); it only means "look again". */
    private val updateFlow =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { refreshTick++ }

    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            refreshTick++
            if (!granted) SettingsIntents.open(this, SettingsIntents.appNotifications(this))
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingPair = pairTargetFrom(intent)
        step = nextStep()
        if (step == Step.Home) GatewayService.start(this)
        // Unpaired server side (401 on connect): GatewayService clears the pairing; go back to pairing.
        lifecycleScope.launch {
            app.store.pairingFlow.collect { if (it == null && step == Step.Home) step = Step.Pair }
        }

        setContent {
            SimlineTheme {
                val dark = isSystemInDarkTheme()
                LaunchedEffect(step, dark) {
                    // Light status bar icons over the dark Pair viewfinder.
                    val bar = if (step == Step.Pair || dark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = bar)
                }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    Content()
                }
            }
        }
    }

    @Composable
    private fun Content() {
        val insets = Modifier.fillMaxSize().safeDrawingPadding()
        // The server refused this version. Paired screens are replaced until updated.
        val required by app.updates.required.collectAsState()
        val blocking = required
        if (blocking != null && step in setOf(Step.Home, Step.Health, Step.Sims)) {
            Box(insets) {
                UpdateRequiredScreen(
                    requirement = blocking,
                    currentVersionName = BuildConfig.VERSION_NAME,
                    onUpdate = {
                        AppUpdater.start(this@MainActivity, updateFlow, immediate = true, blocking.updateUrl, blocking.fallbackUrl)
                    },
                    onOpenApkPage = AppUpdater.apkPageUrl(this@MainActivity, blocking.fallbackUrl)
                        ?.let { url -> { AppUpdater.openStore(this@MainActivity, url, url) } },
                    onCheckAgain = {
                        app.updates.clearRequirement()
                        GatewayService.start(this@MainActivity)
                    },
                )
            }
            return
        }
        when (step) {
            Step.Disclosure -> Box(insets) {
                val tick = refreshTick
                val restricted = remember(tick) { restrictedHelp() }
                DisclosureScreen(
                    onAccept = { requestPermissions.launch(runtimePermissions()) },
                    onDecline = { finish() },
                    restrictedHelp = restricted,
                    onOpenAppInfo = { SettingsIntents.open(this@MainActivity, SettingsIntents.appDetails(this@MainActivity)) },
                )
            }
            Step.Pair -> PairScreen(
                initial = pendingPair,
                onPaired = { pairing ->
                    app.simSettings.clear() // the new workspace sends its own SIM settings
                    app.inboundFilters.clear() // …and its own inbound filters
                    app.store.savePairing(pairing)
                    pendingPair = null
                    GatewayService.start(this)
                    CatchUp.schedule(this)
                    step = Step.Home
                },
            )
            Step.Home -> Box(insets) { Home() }
            Step.Sims -> Box(insets) {
                BackHandler { step = Step.Home }
                val deviceId = app.store.pairing?.deviceId
                val dashboard = AppVariant.dashboardUrl(app.store.pairing)
                SimsScreen(
                    state = simsState(),
                    onBack = { step = Step.Home },
                    onOpenDashboard = {
                        val url = if (deviceId != null) "$dashboard/devices/$deviceId" else "$dashboard/devices"
                        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                    },
                )
            }
            Step.Filters -> Box(insets) {
                BackHandler { step = Step.Home }
                FiltersScreen(
                    state = filtersState(),
                    onBack = { step = Step.Home },
                    onChange = { filters ->
                        app.inboundFilters.edit(filters)
                        app.filterSync.syncIfNeeded()
                    },
                )
            }
            Step.Health -> Box(insets) {
                BackHandler { step = Step.Home }
                val tick = refreshTick
                val items = remember(tick) { readHealth(this@MainActivity, pushWakeReady()) }
                val restricted = remember(tick) { restrictedHelp() }
                HealthCheckScreen(
                    items = items,
                    oem = Oem.of(Build.MANUFACTURER),
                    onBack = { step = Step.Home },
                    onFix = ::fix,
                    onSendTest = { showTestDialog = true },
                    onGuideAction = ::openGuideAction,
                    restrictedHelp = restricted,
                    onOpenAppInfo = { SettingsIntents.open(this@MainActivity, SettingsIntents.appDetails(this@MainActivity)) },
                    onShareDiagnostics = ::shareDiagnostics,
                    onSendDiagnostics = app.store.pairing?.let { pairing -> { sendDiagnostics(pairing) } },
                    diagnosticsSend = diagnosticsSend,
                )
            }
        }
        if (showTestDialog) TestDialog()
    }

    @Composable
    private fun Home() {
        val pairing = app.store.pairing ?: run {
            LaunchedEffect(Unit) { step = Step.Pair }
            return
        }
        val tick = refreshTick
        val facts = remember(tick) { DeviceFacts.read(this) }
        val defaultSim = remember(tick) { app.smsEngine.sims.sims().firstOrNull { it.isDefault } }
        val (issue, otherIssues) = remember(tick) { reliabilityOf(readHealth(this, pushWakeReady())) }
        // The server had to wake Simline 3+ times in 24 h → banner up top, with the
        // maker's guidance (Tecno/Infinix/itel) when there is one.
        val oem = remember { Oem.of(Build.MANUFACTURER) }
        val guide = OemGuides.of(oem)
        val reliability = remember(tick) { reliabilityBanner(issue, DropLog.of(this).frequent(System.currentTimeMillis())) }
        // Drives relative times, the reconnect countdown, the midnight reset and the offline check.
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var online by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            while (true) {
                now = System.currentTimeMillis()
                online = isOnline(this@MainActivity)
                delay(1_000)
            }
        }
        val linkFlow = remember { liveLinkState() }
        val link by linkFlow.collectAsState(LinkState.Disconnected)
        val retryAt by GatewayService.retryAt.collectAsState()
        val sms by app.smsEngine.stateFlow.collectAsState()
        val log by app.activityLog.state.collectAsState()
        val zone = remember(tick) { ZoneId.systemDefault() }
        val sims = simsState()
        val updateOffer by app.updates.offer.collectAsState()
        // The default sender SIM (dashboard), else the phone's default SMS SIM.
        val homeSim = defaultSim(sims)

        HomeScreen(
            state = HomeUiState(
                deviceName = pairing.deviceName,
                workspaceName = pairing.workspaceName,
                connection = ConnectionStatus.of(link, online, sms.sendingPaused, retryAt, now),
                sendingEnabled = !sms.sendingPaused,
                simReady = facts.simReady,
                simSlot = homeSim?.slot ?: defaultSim?.slot ?: 0,
                // The default sender's dashboard label ("Support line"), else its carrier.
                carrier = homeSim?.let { it.label ?: it.carrier.takeIf(String::isNotBlank) }
                    ?: defaultSim?.carrier?.takeIf { it.isNotBlank() } ?: facts.carrier,
                ratePerMinute = sms.sendRatePerMinute,
                counts = log.countsAt(now, zone, sms.queueDepth),
                activity = log.items,
                reliability = reliability,
                reliabilityGuide = guide?.bannerBody,
                healthIssues = otherIssues,
                nowMillis = now,
                zone = zone,
                update = updateOffer,
            ),
            onSendingChange = { enabled -> app.appScope.launch { app.smsEngine.setSendingPaused(!enabled) } },
            onFixReliability = { fixIssue ->
                // A maker guide has several steps: show them all on the health screen.
                val showGuide = guide != null && reliability?.prominent == true
                when {
                    showGuide || fixIssue == ReliabilityIssue.KeepsStopping -> { refreshTick++; step = Step.Health }
                    fixIssue == ReliabilityIssue.BatteryOptimised ->
                        SettingsIntents.open(this, SettingsIntents.appDetails(this), SettingsIntents.batteryOptimisation())
                    else -> SettingsIntents.open(this, SettingsIntents.appDetails(this))
                }
            },
            onOpenHealth = { refreshTick++; step = Step.Health },
            onSendTest = { showTestDialog = true },
            onOpenPrivacy = { startActivity(Intent(Intent.ACTION_VIEW, AppVariant.PRIVACY_URL.toUri())) },
            onOpenTerms = { startActivity(Intent(Intent.ACTION_VIEW, AppVariant.TERMS_URL.toUri())) },
            simsEntry = { SimsEntry(sims, onOpen = { refreshTick++; step = Step.Sims }) },
            filtersEntry = {
                val f by app.inboundFilters.state.collectAsState()
                FiltersEntry(
                    rules = f.filters.rules.size,
                    blockOneTimeCodes = f.filters.blockOneTimeCodes,
                    blockedToday = f.blockedOn(java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()),
                    onOpen = { refreshTick++; step = Step.Filters },
                )
            },
            onUpdate = {
                updateOffer?.let { AppUpdater.start(this, updateFlow, immediate = false, it.updateUrl, APK_PAGE_URL) }
            },
            onDismissUpdate = { app.updates.dismissOffer() },
            onUnpair = {
                GatewayService.stop(this)
                CatchUp.cancel(this)
                app.simSettings.clear()
                app.inboundFilters.clear()
                app.store.clearPairing()
                step = Step.Pair
            },
        )
    }

    /** Phone SIMs (re-read on resume) joined with the dashboard settings (live). */
    @Composable
    private fun simsState(): SimsUiState {
        val tick = refreshTick
        val settings by app.simSettings.sims.collectAsState()
        val phoneSims = remember(tick) { app.smsEngine.sims.sims() }
        val facts = remember(tick) { DeviceFacts.read(this) }
        // Android 8–9 cannot address a slot without READ_PHONE_STATE (never requested).
        val canChooseSim = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || facts.slotCount <= 1
        return simsUiState(phoneSims, settings, canChooseSim, Build.VERSION.RELEASE)
    }

    /** Filters (live) with the phone's SIMs named like the SIMs screen does. */
    @Composable
    private fun filtersState(): FiltersUiState {
        val f by app.inboundFilters.state.collectAsState()
        val sims = simsState()
        val now = System.currentTimeMillis()
        return FiltersUiState(
            filters = f.filters,
            sims = sims.sims.map { sim ->
                val slotName = getString(R.string.sims_slot, sim.slot + 1)
                val carrier = sim.carrier.ifBlank { getString(R.string.home_carrier_unknown) }
                FilterSim(sim.slot, title = sim.label ?: slotName, subtitle = if (sim.label != null) "$slotName · $carrier" else carrier)
            },
            blockedToday = app.inboundFilters.blockedToday(now),
            pendingSync = f.pendingUpload,
        )
    }

    /** Android 13+ blocked SMS for this sideloaded APK (never for Play installs). */
    private fun restrictedHelp(): Boolean =
        RestrictedSettings.showHelp(RestrictedSettings.read(this, uiPrefs.smsDeniedWithoutDialog))

    private fun shareDiagnostics() {
        lifecycleScope.launch {
            val intent = withContext(Dispatchers.IO) {
                app.diagnostics.record("health", "diagnostics shared")
                DiagnosticsReport.shareIntent(this@MainActivity, DiagnosticsReport.build(this@MainActivity))
            }
            runCatching { startActivity(intent) }
        }
    }

    private fun sendDiagnostics(pairing: Pairing) {
        diagnosticsSend = DiagnosticsSendState.Sending
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                app.diagnostics.record("health", "diagnostics sent to support")
                DiagnosticsUpload(baseUrl = AppVariant.apiBaseUrl(pairing))
                    .send(pairing.deviceId, pairing.deviceToken, DiagnosticsReport.build(this@MainActivity))
            }
            diagnosticsSend = when (result) {
                DiagnosticsUpload.Result.Sent -> DiagnosticsSendState.Sent
                DiagnosticsUpload.Result.TooMany -> DiagnosticsSendState.TooMany
                DiagnosticsUpload.Result.Failed -> DiagnosticsSendState.Failed
            }
        }
    }

    @Composable
    private fun TestDialog() {
        val facts = remember(refreshTick) { DeviceFacts.read(this) }
        TestMessageDialog(
            initialNumber = uiPrefs.lastTestNumber,
            testMode = facts.testMode,
            onDismiss = { showTestDialog = false },
            onSend = { number ->
                showTestDialog = false
                uiPrefs.lastTestNumber = number
                if (testSender.send(number, facts.simReady) == TestMessageSender.Outcome.NoPermission) {
                    Toast.makeText(this, R.string.test_message_no_permission, Toast.LENGTH_LONG).show()
                }
                step = if (step == Step.Health) Step.Home else step
            },
        )
    }

    private fun fix(check: HealthCheck) {
        when (check) {
            // Never request SMS directly: go back through the prominent disclosure.
            HealthCheck.SmsPermissions -> step = Step.Disclosure
            HealthCheck.Notifications ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPermission(Manifest.permission.POST_NOTIFICATIONS)) {
                    requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    SettingsIntents.open(this, SettingsIntents.appNotifications(this))
                }
            HealthCheck.BackgroundRestricted -> SettingsIntents.open(this, SettingsIntents.appDetails(this))
            HealthCheck.Battery -> SettingsIntents.open(this, SettingsIntents.appDetails(this), SettingsIntents.batteryOptimisation())
            HealthCheck.DefaultSmsSim -> SettingsIntents.open(this, SettingsIntents.simSettings())
            HealthCheck.PushWake -> Unit
        }
    }

    private fun openGuideAction(action: GuideAction) {
        when (action) {
            GuideAction.BatteryOptimisation ->
                SettingsIntents.open(this, SettingsIntents.appDetails(this), SettingsIntents.batteryOptimisation())
            GuideAction.AutoStart ->
                SettingsIntents.open(this, SettingsIntents.autoStart(this, Oem.of(Build.MANUFACTURER)), SettingsIntents.appDetails(this))
        }
    }

    /** FCM token exists and the server has it, so a `wake` push can reach this phone. */
    private fun pushWakeReady(): Boolean {
        val token = app.store.fcmToken
        return token != null && app.store.fcmTokenSynced == token
    }

    /**
     * SimlineApp.linkState is replaced when GatewayService (re)creates its link, so follow
     * the current reference rather than capturing it once.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun liveLinkState(): Flow<LinkState> =
        flow {
            while (true) {
                emit(app.linkState)
                delay(1_000)
            }
        }.distinctUntilChanged().flatMapLatest { it }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Prefills the Pair screen. An already-paired phone keeps its pairing; the code is
        // used if the user disconnects and pairs again.
        pairTargetFrom(intent)?.let { pendingPair = it }
    }

    override fun onResume() {
        super.onResume()
        refreshTick++
        // Permission revoked in system settings while away: back to the disclosure.
        if (step != Step.Disclosure && !SMS_PERMISSIONS.all(::hasPermission)) step = Step.Disclosure
    }

    private fun pairTargetFrom(intent: Intent?): PairTarget? =
        intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString?.let(AppVariant::pairTarget)

    private fun nextStep(): Step = when {
        !app.store.disclosureAccepted || !SMS_PERMISSIONS.all(::hasPermission) -> Step.Disclosure
        app.store.pairing == null -> Step.Pair
        else -> Step.Home
    }

    private fun hasPermission(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun runtimePermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            SMS_PERMISSIONS + Manifest.permission.POST_NOTIFICATIONS
        } else {
            SMS_PERMISSIONS
        }

    private companion object {
        val SMS_PERMISSIONS = arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS)
    }
}
