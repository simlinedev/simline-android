package dev.simline.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.simline.app.R
import dev.simline.app.ui.components.GlyphBadge
import dev.simline.app.ui.components.PrimaryButton
import dev.simline.app.ui.components.SecondaryButton
import dev.simline.app.ui.components.SimlineCard
import dev.simline.app.ui.theme.Simline
import dev.simline.app.ui.theme.SimlineShapes
import dev.simline.app.ui.theme.SimlineTheme
import dev.simline.app.update.UpdateRequirement
import dev.simline.app.update.versionNameOf

/**
 * The server refused this app version. Blocks the app (texts aren't sent or received
 * until it is updated) and says why. [onUpdate]: the server's update link;
 * [onOpenApkPage]: the download page; [onCheckAgain]: reconnect once.
 */
@Composable
fun UpdateRequiredScreen(
    requirement: UpdateRequirement,
    currentVersionName: String,
    onUpdate: () -> Unit,
    onOpenApkPage: (() -> Unit)?,
    onCheckAgain: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        GlyphBadge("↑", Simline.colors.attention, Simline.colors.onAttention, size = 48.dp)
        Text(stringResource(R.string.update_required_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.update_required_body), style = MaterialTheme.typography.bodyLarge)
        SimlineCard(Modifier.fillMaxWidth(), padding = 20.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VersionRow(stringResource(R.string.update_required_this_version), currentVersionName)
                VersionRow(stringResource(R.string.update_required_min_version), versionNameOf(requirement.minVersionCode))
                requirement.latestVersionCode?.takeIf { it > requirement.minVersionCode }?.let {
                    VersionRow(stringResource(R.string.update_required_latest_version), versionNameOf(it))
                }
            }
        }
        requirement.message?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            stringResource(R.string.update_required_queue),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        PrimaryButton(onClick = onUpdate) { Text(stringResource(R.string.update_now)) }
        onOpenApkPage?.let { open ->
            SecondaryButton(onClick = open) { Text(stringResource(R.string.update_apk_page)) }
        }
        TextButton(onClick = onCheckAgain, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.update_check_again))
        }
    }
}

@Composable
private fun VersionRow(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}

/** Home banner: a newer version is out. Dismissible until an even newer one. */
@Composable
fun UpdateAvailableBanner(latestVersionCode: Int, onUpdate: () -> Unit, onDismiss: () -> Unit) {
    SimlineCard(
        Modifier.fillMaxWidth().border(1.dp, Simline.colors.outline, SimlineShapes.Card),
        padding = 16.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphBadge("↑", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.update_available_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.update_available_body, versionNameOf(latestVersionCode)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onUpdate) { Text(stringResource(R.string.update_short)) }
            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                Box(
                    Modifier.size(28.dp).background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("×", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

internal fun sampleRequirement() = UpdateRequirement(
    minVersionCode = 202,
    latestVersionCode = 203,
    message = "Versions before 0.2.2 can miss texts after a restart.",
    refusedVersionCode = 201,
)

@Preview(name = "Update required", widthDp = 393, heightDp = 852)
@Composable
private fun UpdateRequiredPreview() = SimlineTheme(darkTheme = false) {
    UpdateRequiredScreen(sampleRequirement(), "0.2.1", {}, {}, {})
}
