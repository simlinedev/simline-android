package dev.simline.app.ui.activity

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.simline.app.R
import dev.simline.app.ui.components.SimlineCard
import dev.simline.app.ui.theme.Simline
import dev.simline.app.ui.theme.SimlineColors
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The "Activity" card of artboard 10: newest first, tap a row for details. */
@Composable
fun ActivityCard(
    items: List<ActivityItem>,
    now: Long,
    zone: ZoneId,
    sendingPaused: Boolean,
    onOpen: (ActivityItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    SimlineCard(modifier.fillMaxWidth(), padding = 0.dp) {
        Text(
            stringResource(R.string.home_activity),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
        )
        if (items.isEmpty()) {
            HorizontalDivider(color = Simline.colors.outline, modifier = Modifier.padding(horizontal = 20.dp))
            Text(
                stringResource(R.string.home_activity_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 20.dp),
            )
        } else {
            items.forEach { item ->
                HorizontalDivider(color = Simline.colors.outline, modifier = Modifier.padding(horizontal = 20.dp))
                ActivityRow(item, now, zone, sendingPaused, onClick = { onOpen(item) })
            }
            Spacer(Modifier.padding(bottom = 6.dp))
        }
    }
}

@Composable
private fun ActivityRow(item: ActivityItem, now: Long, zone: ZoneId, sendingPaused: Boolean, onClick: () -> Unit) {
    val (glyph, color) = glyphFor(item.kind)
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            glyph,
            color = color,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(22.dp).padding(top = 1.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(titleFor(item.kind), item.peer),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subline(item, now, zone, sendingPaused),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun subline(item: ActivityItem, now: Long, zone: ZoneId, sendingPaused: Boolean): String {
    val parts = mutableListOf(relativeTime(item.atMillis, now, zone))
    when (item.kind) {
        ActivityKind.Queued ->
            parts += stringResource(if (sendingPaused) R.string.activity_waiting_paused else R.string.activity_waiting)
        ActivityKind.Delivered -> item.deliveryMs?.let { parts += formatSeconds(it) }
        ActivityKind.Failed -> parts += stringResource(failureReason(item.errorCode))
        ActivityKind.Received -> parts += stringResource(R.string.activity_not_forwarded)
        ActivityKind.Forwarded -> parts += stringResource(R.string.activity_forwarded)
        ActivityKind.Sending, ActivityKind.Sent -> Unit
    }
    if (item.parts > 1) parts += pluralStringResource(R.plurals.activity_parts, item.parts, item.parts)
    if (item.simulated) parts += stringResource(R.string.simulated)
    return parts.joinToString(" · ")
}

@Composable
private fun relativeTime(at: Long, now: Long, zone: ZoneId): String {
    val local = RelativeTime.localDate(at, zone)
    return when (val r = RelativeTime.of(at, now, zone)) {
        RelativeTime.Now -> stringResource(R.string.activity_now)
        is RelativeTime.MinutesAgo -> stringResource(R.string.activity_minutes_ago, r.minutes)
        RelativeTime.Today -> local.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault()))
        RelativeTime.Yesterday -> stringResource(R.string.activity_yesterday)
        RelativeTime.Earlier -> local.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault()))
    }
}

private fun formatSeconds(ms: Long): String =
    if (ms < 60_000) String.format(Locale.getDefault(), "%.1fs", ms / 1000.0) else "${ms / 60_000} min"

private fun titleFor(kind: ActivityKind): Int = when (kind) {
    ActivityKind.Queued -> R.string.activity_title_queued
    ActivityKind.Sending -> R.string.activity_title_sending
    ActivityKind.Sent -> R.string.activity_title_sent
    ActivityKind.Delivered -> R.string.activity_title_delivered
    ActivityKind.Failed -> R.string.activity_title_failed
    ActivityKind.Received, ActivityKind.Forwarded -> R.string.activity_title_received
}

private fun statusFor(kind: ActivityKind): Int = when (kind) {
    ActivityKind.Queued -> R.string.activity_status_queued
    ActivityKind.Sending -> R.string.activity_status_sending
    ActivityKind.Sent -> R.string.activity_status_sent
    ActivityKind.Delivered -> R.string.activity_status_delivered
    ActivityKind.Failed -> R.string.activity_status_failed
    ActivityKind.Received -> R.string.activity_status_received
    ActivityKind.Forwarded -> R.string.activity_status_forwarded
}

/** Arrow / check / bang in the design's status colours (info blue, orange, success, error). */
@Composable
private fun glyphFor(kind: ActivityKind): Pair<String, Color> {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val info = if (dark) Color(0xFF7DB8FF) else Color(0xFF0074E2)
    val inbound = if (dark) Color(0xFFFFA65C) else Color(0xFFEB6E00)
    return when (kind) {
        ActivityKind.Queued -> "↗" to MaterialTheme.colorScheme.onSurfaceVariant
        ActivityKind.Sending, ActivityKind.Sent -> "↗" to info
        ActivityKind.Delivered -> "✓" to Simline.colors.success
        ActivityKind.Failed -> "!" to if (dark) Color(0xFFFF8A8F) else SimlineColors.Error
        ActivityKind.Received, ActivityKind.Forwarded -> "↙" to inbound
    }
}

/** Tap on a row: number, SIM, parts and error code. */
@Composable
fun ActivityDetailsDialog(item: ActivityItem, zone: ZoneId, onDismiss: () -> Unit) {
    val time = RelativeTime.localDate(item.atMillis, zone)
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(Locale.getDefault()))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(statusFor(item.kind))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Detail(stringResource(if (item.kind.outbound) R.string.activity_detail_to else R.string.activity_detail_from), item.peer)
                Detail(
                    stringResource(R.string.activity_detail_sim),
                    item.simSlot?.let { stringResource(R.string.activity_sim_slot, it + 1) }
                        ?: stringResource(R.string.activity_sim_default),
                )
                if (item.kind.outbound && item.parts > 0) Detail(stringResource(R.string.activity_detail_parts), item.parts.toString())
                item.deliveryMs?.let { Detail(stringResource(R.string.activity_detail_delivery_time), formatSeconds(it)) }
                if (item.kind == ActivityKind.Failed) {
                    Detail(
                        stringResource(R.string.activity_detail_error),
                        stringResource(failureReason(item.errorCode)) + (item.errorCode?.let { "\n$it" } ?: ""),
                    )
                }
                Detail(stringResource(R.string.activity_detail_time), time)
                if (item.simulated) {
                    Text(
                        stringResource(R.string.activity_detail_simulated),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun Detail(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
