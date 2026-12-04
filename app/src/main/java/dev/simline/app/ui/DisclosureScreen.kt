package dev.simline.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.simline.app.R
import dev.simline.app.ui.components.PrimaryButton
import dev.simline.app.ui.components.SimlineCard
import dev.simline.app.ui.health.RestrictedSettingsCard
import dev.simline.app.ui.theme.SimlineTheme
import androidx.compose.ui.tooling.preview.Preview

/**
 * Prominent disclosure: shown before the system SMS permission prompt, in the app, describing
 * exactly what SMS data is accessed and why. Accept → runtime permission request. Change the
 * wording only together with PRIVACY.md and PERMISSIONS.md.
 */
@Composable
fun DisclosureScreen(
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    /** Android blocked SMS access for this sideloaded APK; show how to allow it. */
    restrictedHelp: Boolean = false,
    onOpenAppInfo: () -> Unit = {},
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
        Text(stringResource(R.string.disclosure_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.disclosure_intro), style = MaterialTheme.typography.bodyLarge)
        SimlineCard(Modifier.fillMaxWidth(), padding = 20.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                DisclosurePoint(R.string.disclosure_send_title, R.string.disclosure_send_body)
                DisclosurePoint(R.string.disclosure_receive_title, R.string.disclosure_receive_body)
                DisclosurePoint(R.string.disclosure_never_title, R.string.disclosure_never_body)
            }
        }
        Text(stringResource(R.string.disclosure_privacy), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (restrictedHelp) RestrictedSettingsCard(onOpenAppInfo)
        Spacer(Modifier.height(8.dp))
        PrimaryButton(onClick = onAccept) {
            Text(stringResource(R.string.disclosure_accept))
        }
        TextButton(onClick = onDecline, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.disclosure_decline))
        }
    }
}

@Composable
private fun DisclosurePoint(title: Int, body: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Preview(name = "Disclosure", widthDp = 393, heightDp = 1000)
@Composable
private fun DisclosurePreview() = SimlineTheme(darkTheme = false) {
    DisclosureScreen(onAccept = {}, onDecline = {})
}
