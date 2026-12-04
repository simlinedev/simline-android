package dev.simline.app.ui.sims

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import dev.simline.app.ui.theme.SimlineShapes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.simline.app.R
import dev.simline.app.link.Sim
import dev.simline.app.link.SimConfig
import dev.simline.app.ui.components.GlyphBadge
import dev.simline.app.ui.components.SecondaryButton
import dev.simline.app.ui.components.SimlineCard
import dev.simline.app.ui.components.StatusDot
import dev.simline.app.ui.theme.Simline
import dev.simline.app.ui.theme.SimlineTheme

/** One SIM as the SIMs screen shows it: what the phone sees plus the dashboard settings. */
data class SimRowUi(
    val slot: Int,
    val carrier: String,
    val label: String?,
    val phoneNumber: String?,
    val sendingEnabled: Boolean,
    val isDefaultSender: Boolean,
    /** The phone's own default SMS SIM (system setting). */
    val isPhoneDefault: Boolean,
)

data class SimsUiState(
    val sims: List<SimRowUi>,
    /** The server has sent `config.sims` at least once. */
    val settingsKnown: Boolean,
    /** Android 8–9 with more than one slot: only the default SIM can send. */
    val singleSimOnly: Boolean,
    val androidRelease: String,
)

/**
 * Joins the SIMs the phone reports (`hello.sims`) with the dashboard settings (`config.sims`)
 * by slot. Before the first settings arrive every SIM can send and none is named.
 */
fun simsUiState(phoneSims: List<Sim>, settings: List<SimConfig>?, canChooseSim: Boolean, androidRelease: String): SimsUiState =
    SimsUiState(
        sims = phoneSims.sortedBy { it.slot }.map { sim ->
            val config = settings?.firstOrNull { it.slot == sim.slot }
            SimRowUi(
                slot = sim.slot,
                carrier = sim.carrier,
                label = config?.label?.takeIf { it.isNotBlank() },
                phoneNumber = config?.phoneNumber,
                sendingEnabled = config?.sendingEnabled ?: true,
                isDefaultSender = config?.isDefaultSender ?: (settings == null && sim.isDefault),
                isPhoneDefault = sim.isDefault,
            )
        },
        settingsKnown = settings != null,
        singleSimOnly = !canChooseSim,
        androidRelease = androidRelease,
    )

/** The SIM messages go out on by default: the dashboard's default sender (or the phone's default before settings arrive). */
fun defaultSim(state: SimsUiState): SimRowUi? = state.sims.firstOrNull { it.isDefaultSender }

/** Home's "Sending enabled" sub-line names the default sender SIM by its dashboard label. */
fun defaultSimLabel(state: SimsUiState): String? = defaultSim(state)?.label

/** Home's "SIMs" row (HomeScreen `simsEntry` slot): how many SIMs, which one sends by default. */
@Composable
fun SimsEntry(state: SimsUiState, onOpen: () -> Unit) {
    val default = defaultSim(state)
    val summary = when {
        state.sims.isEmpty() -> stringResource(R.string.sims_none_title)
        else -> buildString {
            append(pluralStringResource(R.plurals.sims_count, state.sims.size, state.sims.size))
            if (default != null) {
                append(" · ")
                append(stringResource(R.string.sims_entry_default, default.label ?: default.carrier.ifBlank { stringResource(R.string.sims_slot, default.slot + 1) }))
            }
            val off = state.sims.count { !it.sendingEnabled }
            if (off > 0) append(" · ").append(pluralStringResource(R.plurals.sims_entry_off, off, off))
        }
    }
    SimlineCard(Modifier.fillMaxWidth().clip(SimlineShapes.Card).clickable(onClick = onOpen), padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphBadge(state.sims.size.toString(), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.home_sims), style = MaterialTheme.typography.titleSmall)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SimsScreen(state: SimsUiState, onBack: () -> Unit, onOpenDashboard: () -> Unit) {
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
                Text(
                    stringResource(R.string.sims_title),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.sims_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.singleSimOnly) item { LegacyNotice(state.androidRelease) }
        if (state.sims.isEmpty()) {
            item { NoSim() }
        } else {
            items(state.sims, key = { it.slot }) { SimCard(it) }
        }
        if (state.sims.isNotEmpty() && !state.settingsKnown) {
            item { Note(stringResource(R.string.sims_waiting)) }
        }
        item {
            SecondaryButton(onClick = onOpenDashboard, modifier = Modifier.padding(top = 4.dp)) {
                Text(stringResource(R.string.sims_edit_in_dashboard))
            }
        }
        item { Note(stringResource(R.string.sims_number_note)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SimCard(sim: SimRowUi) {
    SimlineCard(Modifier.fillMaxWidth(), padding = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphBadge((sim.slot + 1).toString(), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, size = 40.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    sim.label ?: stringResource(R.string.sims_unnamed),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (sim.label == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOf(stringResource(R.string.sims_slot, sim.slot + 1), sim.carrier.ifBlank { stringResource(R.string.home_carrier_unknown) })
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.padding(top = 14.dp))
        HorizontalDivider(color = Simline.colors.outline)
        Spacer(Modifier.padding(top = 12.dp))
        Text(
            sim.phoneNumber ?: stringResource(R.string.sims_number_missing),
            style = MaterialTheme.typography.bodyMedium,
            color = if (sim.phoneNumber == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.padding(top = 10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sim.sendingEnabled) {
                Chip(stringResource(R.string.sims_sending_on), dot = Simline.colors.success)
            } else {
                Chip(stringResource(R.string.sims_sending_off), dot = MaterialTheme.colorScheme.error)
            }
            if (sim.isDefaultSender) Chip(stringResource(R.string.sims_default_sender), highlighted = true)
            if (sim.isPhoneDefault) Chip(stringResource(R.string.sims_phone_default))
        }
    }
}

@Composable
private fun Chip(text: String, dot: Color? = null, highlighted: Boolean = false) {
    // Neutral chips use the page tone so they read as chips on the white card.
    val bg = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background
    val fg = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.background(bg, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        if (dot != null) {
            StatusDot(dot, size = 8.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = fg)
    }
}

@Composable
private fun LegacyNotice(release: String) {
    SimlineCard(Modifier.fillMaxWidth(), padding = 16.dp) {
        Row(verticalAlignment = Alignment.Top) {
            GlyphBadge("!", Simline.colors.attention, Simline.colors.onAttention)
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.sims_legacy_title, release), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.sims_legacy_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NoSim() {
    SimlineCard(Modifier.fillMaxWidth(), padding = 20.dp) {
        Text(stringResource(R.string.sims_none_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.padding(top = 4.dp))
        Text(
            stringResource(R.string.sims_none_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 8.dp),
    )
}

internal fun sampleSimsState(singleSimOnly: Boolean = false): SimsUiState =
    simsUiState(
        phoneSims = listOf(
            Sim(slot = 0, carrier = "Verizon", isDefault = true, subscriptionId = 1),
            Sim(slot = 1, carrier = "T-Mobile", isDefault = false, subscriptionId = 2),
        ),
        settings = listOf(
            SimConfig(slot = 0, label = "Support line", phoneNumber = "+12125550142", sendingEnabled = true, isDefaultSender = true),
            SimConfig(slot = 1, label = "Personal", sendingEnabled = false, isDefaultSender = false),
        ),
        canChooseSim = !singleSimOnly,
        androidRelease = if (singleSimOnly) "9" else "15",
    )

@Preview(name = "SIMs", widthDp = 393, heightDp = 900)
@Composable
private fun SimsPreview() = SimlineTheme(darkTheme = false) {
    SimsScreen(sampleSimsState(), {}, {})
}

@Preview(name = "SIMs · dark", widthDp = 393, heightDp = 900)
@Composable
private fun SimsDarkPreview() = SimlineTheme(darkTheme = true) {
    SimsScreen(sampleSimsState(), {}, {})
}
