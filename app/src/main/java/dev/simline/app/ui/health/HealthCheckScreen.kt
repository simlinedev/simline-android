package dev.simline.app.ui.health

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.simline.app.R
import dev.simline.app.ui.DeviceFacts
import dev.simline.app.ui.components.GlyphBadge
import dev.simline.app.ui.components.PrimaryButton
import dev.simline.app.ui.components.SecondaryButton
import dev.simline.app.ui.components.SimlineCard
import dev.simline.app.ui.theme.Simline
import dev.simline.app.ui.theme.SimlineShapes
import dev.simline.app.ui.theme.SimlineTheme

/** Result of "Send to Simline support". */
enum class DiagnosticsSendState { Sending, Sent, TooMany, Failed }

/**
 * Artboard 11 · Health check ("Keep Simline running"). Battery and SIM fixes explain first,
 * then open system settings; [onFix] is called once the user confirms.
 *
 * The restricted-settings card ([restrictedHelp], sideloaded installs on Android 13+
 * only) and the diagnostics card ([onShareDiagnostics], [onSendDiagnostics]).
 */
@Composable
fun HealthCheckScreen(
    items: List<HealthItem>,
    oem: Oem,
    onBack: () -> Unit,
    onFix: (HealthCheck) -> Unit,
    onSendTest: () -> Unit,
    /** A step of the maker's guide ([OemGuides]) wants a settings screen opened. */
    onGuideAction: (GuideAction) -> Unit = {},
    restrictedHelp: Boolean = false,
    onOpenAppInfo: () -> Unit = {},
    onShareDiagnostics: (() -> Unit)? = null,
    onSendDiagnostics: (() -> Unit)? = null,
    diagnosticsSend: DiagnosticsSendState? = null,
) {
    var explain by rememberSaveable { mutableStateOf<HealthCheck?>(null) }
    var confirmSend by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.back))
            }
        }
        item {
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.health_title), style = MaterialTheme.typography.headlineLarge)
                Text(
                    stringResource(R.string.health_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (restrictedHelp) item { RestrictedSettingsCard(onOpenAppInfo) }
        item {
            SimlineCard(Modifier.fillMaxWidth(), padding = 8.dp) {
                items.forEachIndexed { i, item ->
                    if (i > 0) HorizontalDivider(color = Simline.colors.outline, modifier = Modifier.padding(horizontal = 12.dp))
                    HealthRow(item, onFix = {
                        when (item.check) {
                            HealthCheck.Battery, HealthCheck.DefaultSmsSim -> explain = item.check
                            else -> onFix(item.check)
                        }
                    })
                }
            }
        }
        OemGuides.of(oem)?.let { guide -> item { GuideCard(guide, onGuideAction) } }
        item {
            PrimaryButton(onClick = onSendTest, modifier = Modifier.padding(top = 4.dp)) {
                Text(stringResource(R.string.health_test_message))
            }
        }
        oem.hint?.let { hint ->
            item {
                Text(
                    stringResource(hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
        if (onShareDiagnostics != null) {
            item {
                DiagnosticsCard(
                    onShare = onShareDiagnostics,
                    onSend = onSendDiagnostics?.let { { confirmSend = true } },
                    sendState = diagnosticsSend,
                )
            }
        }
    }

    if (confirmSend && onSendDiagnostics != null) {
        AlertDialog(
            onDismissRequest = { confirmSend = false },
            shape = SimlineShapes.Card,
            title = { Text(stringResource(R.string.diagnostics_send_title)) },
            text = { Text(stringResource(R.string.diagnostics_send_body)) },
            confirmButton = {
                TextButton(onClick = { confirmSend = false; onSendDiagnostics() }) { Text(stringResource(R.string.diagnostics_send_confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirmSend = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    explain?.let { check ->
        val (title, body, confirm) = when (check) {
            HealthCheck.Battery -> Triple(R.string.health_battery_dialog_title, R.string.health_battery_dialog_body, R.string.health_battery_dialog_open)
            else -> Triple(R.string.health_sim_dialog_title, R.string.health_sim_dialog_body, R.string.health_open_settings)
        }
        AlertDialog(
            onDismissRequest = { explain = null },
            shape = SimlineShapes.Card,
            title = { Text(stringResource(title)) },
            text = { Text(stringResource(body)) },
            confirmButton = { TextButton(onClick = { explain = null; onFix(check) }) { Text(stringResource(confirm)) } },
            dismissButton = { TextButton(onClick = { explain = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Numbered maker-specific steps (e.g. Tecno), with buttons where a screen can be opened. */
@Composable
private fun GuideCard(guide: OemGuide, onAction: (GuideAction) -> Unit) {
    SimlineCard(Modifier.fillMaxWidth(), padding = 20.dp) {
        Text(stringResource(guide.title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(guide.intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        guide.steps.forEachIndexed { i, step ->
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.Top) {
                GlyphBadge("${i + 1}", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, size = 26.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(step.text), style = MaterialTheme.typography.bodyMedium)
                    step.action?.let { action ->
                        Spacer(Modifier.height(6.dp))
                        Button(
                            onClick = { onAction(action) },
                            shape = SimlineShapes.Button,
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            modifier = Modifier.height(36.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        ) {
                            Text(
                                stringResource(
                                    when (action) {
                                        GuideAction.BatteryOptimisation -> R.string.guide_open_battery
                                        GuideAction.AutoStart -> R.string.guide_open_autostart
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        }
        guide.note?.let { note ->
            Spacer(Modifier.height(14.dp))
            Text(stringResource(note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Share the local diagnostics log, or send it to support. */
@Composable
private fun DiagnosticsCard(onShare: () -> Unit, onSend: (() -> Unit)?, sendState: DiagnosticsSendState?) {
    SimlineCard(Modifier.fillMaxWidth(), padding = 20.dp) {
        Text(stringResource(R.string.diagnostics_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.diagnostics_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        SecondaryButton(onClick = onShare) { Text(stringResource(R.string.diagnostics_share)) }
        if (onSend != null) {
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = onSend,
                enabled = sendState != DiagnosticsSendState.Sending && sendState != DiagnosticsSendState.Sent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(if (sendState == DiagnosticsSendState.Sending) R.string.diagnostics_sending else R.string.diagnostics_send))
            }
        }
        val status = when (sendState) {
            DiagnosticsSendState.Sent -> R.string.diagnostics_sent
            DiagnosticsSendState.TooMany -> R.string.diagnostics_too_many
            DiagnosticsSendState.Failed -> R.string.diagnostics_failed
            DiagnosticsSendState.Sending, null -> null
        }
        status?.let {
            Text(
                stringResource(it),
                style = MaterialTheme.typography.bodySmall,
                color = if (sendState == DiagnosticsSendState.Sent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun HealthRow(item: HealthItem, onFix: () -> Unit) {
    val status = stringResource(if (item.ok) R.string.health_ok else R.string.health_needs_attention)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(12.dp).semantics(mergeDescendants = true) { contentDescription = status },
    ) {
        if (item.ok) {
            GlyphBadge("✓", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary)
        } else {
            GlyphBadge("!", Simline.colors.attention, Simline.colors.onAttention)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(item.title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(item.detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!item.ok && item.fixable) {
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onFix,
                shape = SimlineShapes.Button,
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier.height(36.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) { Text(stringResource(R.string.health_fix)) }
        }
    }
}

internal fun sampleHealthItems() = healthItems(
    smsGranted = true,
    notificationsEnabled = true,
    ignoringBatteryOptimisations = false,
    facts = DeviceFacts(simReady = true, carrier = "Vodafone", slotCount = 2, hasDefaultSmsSim = true),
    pushWakeAvailable = false,
)

@Preview(name = "Health check", widthDp = 393, heightDp = 852)
@Composable
private fun HealthPreview() = SimlineTheme(darkTheme = false) {
    HealthCheckScreen(sampleHealthItems(), Oem.Samsung, {}, {}, {})
}

@Preview(name = "Health check · Tecno", widthDp = 393, heightDp = 1400)
@Composable
private fun HealthTranssionPreview() = SimlineTheme(darkTheme = false) {
    HealthCheckScreen(sampleHealthItems(), Oem.Transsion, {}, {}, {})
}
