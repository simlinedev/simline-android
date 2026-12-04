package dev.simline.app.ui.filters

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.simline.app.R
import dev.simline.app.link.InboundFilterRule
import dev.simline.app.link.InboundFilters
import dev.simline.app.ui.components.GlyphBadge
import dev.simline.app.ui.components.SecondaryButton
import dev.simline.app.ui.components.SimlineCard
import dev.simline.app.ui.theme.Simline
import dev.simline.app.ui.theme.SimlineShapes
import dev.simline.app.ui.theme.SimlineTheme
import java.util.UUID

/** A SIM the user can choose to forward from. */
data class FilterSim(val slot: Int, val title: String, val subtitle: String)

data class FiltersUiState(
    val filters: InboundFilters,
    /** SIMs in the phone now; the SIM choice is only shown with two or more. */
    val sims: List<FilterSim>,
    val blockedToday: Int,
    /** Changed on this phone and not yet saved to the workspace. */
    val pendingSync: Boolean,
) {
    val hasAllowRules: Boolean get() = filters.rules.any { it.action == InboundFilterRule.ALLOW }

    fun isSimForwarded(slot: Int): Boolean = filters.simSlots?.contains(slot) ?: true
}

/**
 * Pure edits the screen makes (unit-tested). Ticking every SIM again means "every SIM" (null),
 * so a SIM put in later is forwarded too.
 */
object FilterEdits {
    fun toggleSim(filters: InboundFilters, allSlots: List<Int>, slot: Int, forward: Boolean): InboundFilters {
        val current = filters.simSlots ?: allSlots
        val next = if (forward) (current + slot).distinct() else current - slot
        val all = allSlots.all { it in next }
        return filters.copy(simSlots = if (all) null else next.sorted())
    }

    /** Adds a rule unless the same one exists; the value is trimmed and capped. */
    fun addRule(filters: InboundFilters, action: String, match: String, value: String, id: String = newId()): InboundFilters {
        val v = value.trim().take(InboundFilters.MAX_VALUE_LENGTH)
        if (v.isEmpty() || filters.rules.size >= InboundFilters.MAX_RULES) return filters
        val duplicate = filters.rules.any { it.action == action && it.match == match && it.value.equals(v, ignoreCase = true) }
        return if (duplicate) filters else filters.copy(rules = filters.rules + InboundFilterRule(id, action, match, v))
    }

    fun removeRule(filters: InboundFilters, id: String): InboundFilters = filters.copy(rules = filters.rules.filterNot { it.id == id })

    private fun newId() = "r" + UUID.randomUUID().toString().replace("-", "").take(12)
}

/** Settings → Incoming texts: which received texts this phone forwards. */
@Composable
fun FiltersScreen(state: FiltersUiState, onBack: () -> Unit, onChange: (InboundFilters) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    val filters = state.filters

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
                    stringResource(R.string.filters_title),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(R.string.filters_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { BlockedTodayCard(state.blockedToday) }
        if (state.sims.size > 1) {
            item {
                SimlineCard(Modifier.fillMaxWidth(), padding = 8.dp) {
                    SectionLabel(stringResource(R.string.filters_sims_title), Modifier.padding(start = 12.dp, top = 10.dp, bottom = 2.dp))
                    state.sims.forEach { sim ->
                        val checked = state.isSimForwarded(sim.slot)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .toggleable(checked, role = Role.Checkbox) { on ->
                                    onChange(FilterEdits.toggleSim(filters, state.sims.map { it.slot }, sim.slot, on))
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = null,
                                colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary),
                                modifier = Modifier.padding(12.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(sim.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    sim.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (filters.simSlots?.isEmpty() == true) {
                        Note(stringResource(R.string.filters_sims_none), Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp))
                    }
                }
            }
        }
        item {
            SimlineCard(Modifier.fillMaxWidth(), padding = 20.dp) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().toggleable(filters.blockOneTimeCodes, role = Role.Switch) { on ->
                        onChange(filters.copy(blockOneTimeCodes = on))
                    },
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.filters_otp_title), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.filters_otp_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = filters.blockOneTimeCodes,
                        onCheckedChange = null,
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
        item {
            SimlineCard(Modifier.fillMaxWidth(), padding = 8.dp) {
                SectionLabel(stringResource(R.string.filters_rules_title), Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp))
                if (filters.rules.isEmpty()) {
                    Note(
                        stringResource(if (filters.blockOneTimeCodes) R.string.filters_rules_empty_otp else R.string.filters_rules_empty),
                        Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                    )
                }
                filters.rules.forEachIndexed { i, rule ->
                    if (i > 0) HorizontalDivider(color = Simline.colors.outline, modifier = Modifier.padding(horizontal = 12.dp))
                    RuleRow(rule, onRemove = { onChange(FilterEdits.removeRule(filters, rule.id)) })
                }
                if (state.hasAllowRules) {
                    Note(stringResource(R.string.filters_allow_note), Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 4.dp))
                }
                TextButton(
                    onClick = { adding = true },
                    enabled = filters.rules.size < InboundFilters.MAX_RULES,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                ) {
                    Text("+  " + stringResource(R.string.filters_add_rule), fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item {
            Note(
                stringResource(if (state.pendingSync) R.string.filters_sync_pending else R.string.filters_sync_done),
                Modifier.padding(horizontal = 8.dp),
            )
        }
    }

    if (adding) {
        AddRuleDialog(
            onDismiss = { adding = false },
            onAdd = { action, match, value ->
                adding = false
                onChange(FilterEdits.addRule(filters, action, match, value))
            },
        )
    }
}

@Composable
private fun BlockedTodayCard(count: Int) {
    SimlineCard(Modifier.fillMaxWidth(), padding = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(count.toString(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(pluralStringResource(R.plurals.filters_blocked_today, count), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.filters_blocked_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RuleRow(rule: InboundFilterRule, onRemove: () -> Unit) {
    val block = rule.action == InboundFilterRule.BLOCK
    val label = stringResource(if (block) R.string.filters_block else R.string.filters_allow)
    val what = stringResource(matchLabel(rule.match))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
    ) {
        ActionChip(
            label,
            background = if (block) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
            foreground = if (block) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(rule.value, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val description = stringResource(R.string.filters_remove_rule, "$label · $what ${rule.value}")
        IconButton(onClick = onRemove, modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description }) {
            Text("✕", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ActionChip(text: String, background: Color, foreground: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = foreground,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .widthIn(min = 56.dp)
            .background(background, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        textAlign = TextAlign.Center,
    )
}

private fun matchLabel(match: String): Int = when (match) {
    InboundFilterRule.SENDER_PREFIX -> R.string.filters_match_sender_prefix
    InboundFilterRule.KEYWORD -> R.string.filters_match_keyword
    else -> R.string.filters_match_sender
}

@Composable
private fun AddRuleDialog(onDismiss: () -> Unit, onAdd: (action: String, match: String, value: String) -> Unit) {
    var action by rememberSaveable { mutableStateOf(InboundFilterRule.BLOCK) }
    var match by rememberSaveable { mutableStateOf(InboundFilterRule.SENDER) }
    var value by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = SimlineShapes.Card,
        title = { Text(stringResource(R.string.filters_add_rule)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (a in listOf(InboundFilterRule.BLOCK, InboundFilterRule.ALLOW)) {
                        Choice(
                            stringResource(if (a == InboundFilterRule.BLOCK) R.string.filters_block else R.string.filters_allow),
                            selected = action == a,
                            onClick = { action = a },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                for (m in listOf(InboundFilterRule.SENDER, InboundFilterRule.SENDER_PREFIX, InboundFilterRule.KEYWORD)) {
                    Choice(stringResource(matchLabel(m)), selected = match == m, onClick = { match = m })
                }
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(InboundFilters.MAX_VALUE_LENGTH) },
                    label = { Text(stringResource(if (match == InboundFilterRule.KEYWORD) R.string.filters_value_word else R.string.filters_value_sender)) },
                    placeholder = {
                        Text(
                            stringResource(
                                when (match) {
                                    InboundFilterRule.SENDER_PREFIX -> R.string.filters_hint_prefix
                                    InboundFilterRule.KEYWORD -> R.string.filters_hint_keyword
                                    else -> R.string.filters_hint_sender
                                },
                            ),
                        )
                    },
                    singleLine = true,
                    shape = SimlineShapes.Button,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (action == InboundFilterRule.ALLOW) {
                    Note(stringResource(R.string.filters_allow_note), Modifier.padding(top = 4.dp))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = value.isNotBlank(), onClick = { onAdd(action, match, value) }) { Text(stringResource(R.string.filters_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(end = 8.dp),
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = modifier.semantics { heading() })
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

/** Home row (HomeScreen `filtersEntry` slot): opens the filters, says how many were held back today. */
@Composable
fun FiltersEntry(rules: Int, blockOneTimeCodes: Boolean, blockedToday: Int, onOpen: () -> Unit) {
    val summary = when {
        blockedToday > 0 -> pluralStringResource(R.plurals.filters_entry_blocked, blockedToday, blockedToday)
        rules == 0 && !blockOneTimeCodes -> stringResource(R.string.filters_entry_all)
        else -> pluralStringResource(R.plurals.filters_entry_rules, rules + if (blockOneTimeCodes) 1 else 0, rules + if (blockOneTimeCodes) 1 else 0)
    }
    SimlineCard(Modifier.fillMaxWidth().clip(SimlineShapes.Card).clickable(onClick = onOpen), padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphBadge("↙", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.filters_title), style = MaterialTheme.typography.titleSmall)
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

internal fun sampleFiltersState(): FiltersUiState = FiltersUiState(
    filters = InboundFilters(
        simSlots = listOf(0),
        blockOneTimeCodes = true,
        rules = listOf(
            InboundFilterRule("r1", InboundFilterRule.BLOCK, InboundFilterRule.SENDER, "MyBank"),
            InboundFilterRule("r2", InboundFilterRule.BLOCK, InboundFilterRule.KEYWORD, "promo"),
            InboundFilterRule("r3", InboundFilterRule.ALLOW, InboundFilterRule.SENDER_PREFIX, "+44 20"),
        ),
    ),
    sims = listOf(
        FilterSim(0, "Support line", "SIM 1 · Verizon"),
        FilterSim(1, "Personal", "SIM 2 · T-Mobile"),
    ),
    blockedToday = 7,
    pendingSync = false,
)

@Preview(name = "Incoming text filters", widthDp = 393, heightDp = 1100)
@Composable
private fun FiltersPreview() = SimlineTheme(darkTheme = false) {
    FiltersScreen(sampleFiltersState(), {}, {})
}
