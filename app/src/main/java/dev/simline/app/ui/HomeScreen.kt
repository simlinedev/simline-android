package dev.simline.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.simline.app.R
import dev.simline.app.link.LinkState
import dev.simline.app.sms.DEFAULT_SEND_RATE_PER_MINUTE
import dev.simline.app.ui.activity.ActivityCard
import dev.simline.app.ui.activity.ActivityDetailsDialog
import dev.simline.app.ui.activity.ActivityItem
import dev.simline.app.ui.activity.ActivityKind
import dev.simline.app.ui.activity.TodayCounts
import dev.simline.app.ui.components.GlyphBadge
import dev.simline.app.ui.components.HaloDot
import dev.simline.app.ui.components.PrimaryButton
import dev.simline.app.ui.components.SecondaryButton
import dev.simline.app.ui.components.SimlineCard
import dev.simline.app.ui.state.ConnectionStatus
import dev.simline.app.ui.state.ReliabilityBanner
import dev.simline.app.ui.state.ReliabilityIssue
import dev.simline.app.ui.theme.Simline
import dev.simline.app.ui.theme.SimlineColors
import dev.simline.app.ui.theme.SimlineShapes
import dev.simline.app.ui.theme.SimlineTheme
import dev.simline.app.update.UpdateOffer
import java.time.ZoneId
import java.time.ZoneOffset

/** Everything artboard 10 · Home shows. Built in MainActivity from the engine, link and feed. */
data class HomeUiState(
    val deviceName: String,
    val workspaceName: String,
    val connection: ConnectionStatus,
    val sendingEnabled: Boolean,
    val simReady: Boolean,
    /** 0-based slot of the SIM texts go out on; shown as "SIM n". */
    val simSlot: Int = 0,
    val carrier: String,
    /** From the server's `config` frame (persisted by the SMS engine). */
    val ratePerMinute: Int = DEFAULT_SEND_RATE_PER_MINUTE,
    val counts: TodayCounts,
    /** Newest first. */
    val activity: List<ActivityItem>,
    /** Banner with a one-tap fix, or null when Android leaves Simline alone. */
    val reliability: ReliabilityBanner? = null,
    /** This phone maker's banner text when the banner is prominent (e.g. Tecno), else generic. */
    @StringRes val reliabilityGuide: Int? = null,
    /** Other health checks that fail (not counting [reliability]). */
    val healthIssues: Int,
    /** For relative times ("Now", "3 min ago"). */
    val nowMillis: Long,
    /** A newer app version the server offers; null = no banner. */
    val update: UpdateOffer? = null,
    val zone: ZoneId = ZoneId.systemDefault(),
) {
    val testMode: Boolean get() = !simReady
}

@Composable
fun HomeScreen(
    state: HomeUiState,
    onSendingChange: (Boolean) -> Unit,
    onOpenHealth: () -> Unit,
    onFixReliability: (ReliabilityIssue) -> Unit,
    onSendTest: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onUnpair: () -> Unit,
    /** Opens the license. */
    onOpenTerms: () -> Unit = {},
    /**
     * SLOT for the multi-SIM issue : its "SIMs" row / button goes here, between the
     * connection card and the stats. Null (no row) by default.
     */
    simsEntry: (@Composable () -> Unit)? = null,
    /** The "Incoming texts" filters row, under the SIMs row. Null (no row) by default. */
    filtersEntry: (@Composable () -> Unit)? = null,
    /** The "Update available" banner's buttons. */
    onUpdate: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
) {
    var confirmUnpair by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<ActivityItem?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            AppBar(
                deviceName = state.deviceName,
                workspaceName = state.workspaceName,
                onOpenHealth = onOpenHealth,
                onSendTest = onSendTest,
                onOpenPrivacy = onOpenPrivacy,
                onOpenTerms = onOpenTerms,
                onUnpair = { confirmUnpair = true },
            )
        }
        if (state.testMode) item { TestModeNotice() }
        item { ConnectionCard(state, onSendingChange) }
        state.update?.let { offer ->
            item { UpdateAvailableBanner(offer.latestVersionCode, onUpdate = onUpdate, onDismiss = onDismissUpdate) }
        }
        // Android keeps stopping Simline: say so right under the connection card.
        state.reliability?.takeIf { it.prominent }?.let { banner ->
            item { ProminentReliabilityBanner(banner.issue, state.reliabilityGuide, onFix = { onFixReliability(banner.issue) }) }
        }
        // ── Multi-SIM  entry slot ──
        simsEntry?.let { entry -> item { entry() } }
        filtersEntry?.let { entry -> item { entry() } }
        item { Stats(state.counts) }
        state.reliability?.takeIf { !it.prominent }?.let { banner ->
            item { ReliabilityBanner(banner.issue, onFix = { onFixReliability(banner.issue) }) }
        }
        if (state.healthIssues > 0) item { HealthRow(state.healthIssues, onOpenHealth) }
        item {
            ActivityCard(
                items = state.activity,
                now = state.nowMillis,
                zone = state.zone,
                sendingPaused = !state.sendingEnabled,
                onOpen = { details = it },
            )
        }
        item {
            SecondaryButton(onClick = onSendTest) {
                Text(stringResource(R.string.home_test_message))
            }
        }
    }

    details?.let { ActivityDetailsDialog(it, state.zone, onDismiss = { details = null }) }

    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text(stringResource(R.string.home_unpair_confirm_title)) },
            text = { Text(stringResource(R.string.home_unpair_confirm_body)) },
            confirmButton = {
                TextButton(onClick = { confirmUnpair = false; onUnpair() }) {
                    Text(stringResource(R.string.home_unpair), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmUnpair = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun AppBar(
    deviceName: String,
    workspaceName: String,
    onOpenHealth: () -> Unit,
    onSendTest: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenTerms: () -> Unit,
    onUnpair: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
    ) {
        Box(
            modifier = Modifier.size(40.dp).background(SimlineColors.Evergreen, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_simline_mark), contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(deviceName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                workspaceName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(
                onClick = { menu = true },
                modifier = Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f)),
            ) {
                Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.home_settings), modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.home_health_title)) }, onClick = { menu = false; onOpenHealth() })
                DropdownMenuItem(text = { Text(stringResource(R.string.home_test_message)) }, onClick = { menu = false; onSendTest() })
                DropdownMenuItem(text = { Text(stringResource(R.string.home_privacy)) }, onClick = { menu = false; onOpenPrivacy() })
                DropdownMenuItem(text = { Text(stringResource(R.string.home_terms)) }, onClick = { menu = false; onOpenTerms() })
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_unpair), color = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; onUnpair() },
                )
            }
        }
    }
}

@Composable
private fun ConnectionCard(state: HomeUiState, onSendingChange: (Boolean) -> Unit) {
    val c = state.connection
    val dot = when (c) {
        ConnectionStatus.Connected -> Simline.colors.success
        ConnectionStatus.Paused, ConnectionStatus.Connecting, is ConnectionStatus.Reconnecting -> Simline.colors.attention
        ConnectionStatus.Offline -> MaterialTheme.colorScheme.onSurfaceVariant
        ConnectionStatus.Unpaired -> MaterialTheme.colorScheme.error
    }
    val title = when (c) {
        ConnectionStatus.Connected -> R.string.home_connected
        ConnectionStatus.Paused -> R.string.home_paused
        ConnectionStatus.Connecting -> R.string.home_connecting
        is ConnectionStatus.Reconnecting -> R.string.home_reconnecting
        ConnectionStatus.Offline -> R.string.home_offline
        ConnectionStatus.Unpaired -> R.string.home_unpaired
    }
    val body = when (c) {
        ConnectionStatus.Connected -> stringResource(R.string.home_link_body)
        ConnectionStatus.Paused -> if (state.counts.queued > 0) {
            pluralStringResource(R.plurals.home_link_body_paused_queued, state.counts.queued, state.counts.queued, state.ratePerMinute)
        } else {
            stringResource(R.string.home_link_body_paused)
        }
        ConnectionStatus.Connecting -> stringResource(R.string.home_link_body_connecting)
        is ConnectionStatus.Reconnecting -> c.inSeconds?.takeIf { it > 0 }
            ?.let { stringResource(R.string.home_link_body_retry_in, it) }
            ?: stringResource(R.string.home_link_body_retry_now)
        ConnectionStatus.Offline -> stringResource(R.string.home_link_body_offline)
        ConnectionStatus.Unpaired -> stringResource(R.string.home_link_body_unpaired)
    }
    SimlineCard(Modifier.fillMaxWidth(), padding = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HaloDot(dot)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(12.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        val switchLabel = stringResource(R.string.home_sending_switch)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.background)
                .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(if (state.sendingEnabled) R.string.home_sending_enabled else R.string.home_sending_paused),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    if (state.simReady) {
                        stringResource(
                            R.string.home_sim_line,
                            state.simSlot + 1,
                            state.carrier.ifBlank { stringResource(R.string.home_carrier_unknown) },
                            state.ratePerMinute,
                        )
                    } else {
                        stringResource(R.string.home_sim_line_no_sim)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.sendingEnabled,
                onCheckedChange = onSendingChange,
                modifier = Modifier.semantics { contentDescription = switchLabel },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    uncheckedTrackColor = Simline.colors.card,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

@Composable
private fun Stats(counts: TodayCounts) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Stat(R.string.home_stat_sent, counts.sent, Modifier.weight(1f))
        Stat(R.string.home_stat_received, counts.received, Modifier.weight(1f))
        Stat(R.string.home_stat_queued, counts.queued, Modifier.weight(1f))
    }
}

@Composable
private fun Stat(label: Int, value: Int, modifier: Modifier) {
    SimlineCard(modifier, padding = 16.dp, shape = RoundedCornerShape(12.dp)) {
        Text(value.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** One-tap route to the system setting that stops Android pausing Simline. */
@Composable
private fun ReliabilityBanner(issue: ReliabilityIssue, onFix: () -> Unit) {
    val (title, body) = when (issue) {
        ReliabilityIssue.BackgroundRestricted -> R.string.home_reliability_background_title to R.string.home_reliability_background_body
        ReliabilityIssue.BatteryOptimised -> R.string.home_reliability_battery_title to R.string.home_reliability_battery_body
        ReliabilityIssue.KeepsStopping -> R.string.home_reliability_stopping_title to R.string.home_reliability_stopping_body
    }
    SimlineCard(Modifier.fillMaxWidth().clip(SimlineShapes.Card).clickable(onClick = onFix), padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphBadge("!", Simline.colors.attention, Simline.colors.onAttention)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(4.dp))
            TextButton(onClick = onFix) { Text(stringResource(R.string.home_reliability_fix)) }
        }
    }
}

/**
 * The reliability banner when Android keeps stopping Simline: outlined in the
 * attention colour, with the maker-specific guidance ([guide], e.g. Tecno) or the generic
 * "set battery use to Unrestricted", and a full-width Fix button.
 */
@Composable
private fun ProminentReliabilityBanner(issue: ReliabilityIssue, @StringRes guide: Int?, onFix: () -> Unit) {
    val body = guide ?: when (issue) {
        ReliabilityIssue.BackgroundRestricted -> R.string.home_reliability_background_body
        ReliabilityIssue.BatteryOptimised -> R.string.home_reliability_battery_body
        ReliabilityIssue.KeepsStopping -> R.string.home_reliability_stopping_body
    }
    SimlineCard(
        Modifier.fillMaxWidth().border(2.dp, Simline.colors.attention, SimlineShapes.Card),
        padding = 20.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphBadge("!", Simline.colors.attention, Simline.colors.onAttention)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.home_reliability_stopping_title), style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(10.dp))
        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        PrimaryButton(onClick = onFix) { Text(stringResource(R.string.home_reliability_fix_now)) }
    }
}

@Composable
private fun HealthRow(issues: Int, onOpen: () -> Unit) {
    SimlineCard(Modifier.fillMaxWidth().clip(SimlineShapes.Card).clickable(onClick = onOpen), padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphBadge("!", Simline.colors.attention, Simline.colors.onAttention)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.home_health_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    pluralStringResource(R.plurals.home_health_issues, issues, issues),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 2025-11-24 16:00 UTC; screenshots and previews render in UTC so times are stable. */
internal const val SAMPLE_NOW = 1_764_000_000_000L

internal fun sampleHomeState(
    testMode: Boolean = false,
    connection: ConnectionStatus = ConnectionStatus.Connected,
    sendingEnabled: Boolean = true,
    empty: Boolean = false,
): HomeUiState {
    val t = SAMPLE_NOW
    return HomeUiState(
        deviceName = "Support line",
        workspaceName = "Acme Support",
        connection = connection,
        sendingEnabled = sendingEnabled,
        simReady = !testMode,
        carrier = "Vodafone",
        counts = if (empty) TodayCounts() else TodayCounts(sent = 128, received = 41, queued = if (sendingEnabled) 3 else 12),
        activity = if (empty) emptyList() else listOf(
            ActivityItem("1", ActivityKind.Sending, "+44 7700 900123", t - 20_000, simSlot = 0, parts = 1),
            ActivityItem("2", ActivityKind.Forwarded, "+44 7700 900456", t - 8 * 60_000, simSlot = 0),
            ActivityItem("3", ActivityKind.Delivered, "+44 7700 900789", t - 29 * 60_000, simSlot = 0, parts = 2, deliveryMs = 1_600),
            ActivityItem("4", ActivityKind.Failed, "+44 7700 900111", t - 46 * 60_000, simSlot = 0, parts = 1, errorCode = "RESULT_ERROR_GENERIC_FAILURE"),
            ActivityItem("5", ActivityKind.Received, "MyBank", t - 3 * 3_600_000, simSlot = 0),
        ),
        healthIssues = 0,
        nowMillis = t,
        zone = ZoneOffset.UTC,
    )
}

@Preview(name = "Home", widthDp = 393, heightDp = 1000)
@Composable
private fun HomePreview() = SimlineTheme(darkTheme = false) {
    HomeScreen(sampleHomeState(), {}, {}, {}, {}, {}, {})
}

@Preview(name = "Home · dark", widthDp = 393, heightDp = 1000)
@Composable
private fun HomeDarkPreview() = SimlineTheme(darkTheme = true) {
    HomeScreen(sampleHomeState(), {}, {}, {}, {}, {}, {})
}
