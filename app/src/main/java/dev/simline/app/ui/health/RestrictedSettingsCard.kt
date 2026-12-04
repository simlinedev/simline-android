package dev.simline.app.ui.health

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.simline.app.R
import dev.simline.app.ui.components.GlyphBadge
import dev.simline.app.ui.components.PrimaryButton
import dev.simline.app.ui.components.SimlineCard
import dev.simline.app.ui.theme.Simline
import dev.simline.app.ui.theme.SimlineShapes

/**
 * Android 13+ blocked SMS access because Simline was installed from an APK ("restricted
 * settings", see [RestrictedSettings]). Steps to allow it, and a button to App info. Never shown
 * for Play installs.
 */
@Composable
fun RestrictedSettingsCard(onOpenAppInfo: () -> Unit, modifier: Modifier = Modifier) {
    SimlineCard(
        modifier.fillMaxWidth().border(2.dp, Simline.colors.attention, SimlineShapes.Card),
        padding = 20.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphBadge("!", Simline.colors.attention, Simline.colors.onAttention)
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(R.string.restricted_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.restricted_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        listOf(R.string.restricted_step_1, R.string.restricted_step_2, R.string.restricted_step_3).forEachIndexed { i, step ->
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Top) {
                GlyphBadge("${i + 1}", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, size = 26.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(step), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(16.dp))
        PrimaryButton(onClick = onOpenAppInfo) { Text(stringResource(R.string.restricted_open_app_info)) }
    }
}
