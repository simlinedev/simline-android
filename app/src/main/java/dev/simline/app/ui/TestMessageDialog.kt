package dev.simline.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.simline.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.simline.app.ui.theme.SimlineShapes

/** Asks for the number to text. Without a SIM it explains that the send is simulated. */
@Composable
fun TestMessageDialog(
    initialNumber: String,
    testMode: Boolean,
    onSend: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var number by rememberSaveable { mutableStateOf(initialNumber) }
    val valid = number.count { it.isDigit() } >= 3
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = SimlineShapes.Card,
        title = { Text(stringResource(R.string.test_message_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.test_message_body), style = MaterialTheme.typography.bodyMedium)
                if (testMode) TestModeNotice()
                OutlinedTextField(
                    value = number,
                    onValueChange = { v -> number = v.filter { it.isDigit() || it in "+ -()" }.take(20) },
                    label = { Text(stringResource(R.string.test_message_number)) },
                    singleLine = true,
                    shape = SimlineShapes.Button,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSend(number) }) { Text(stringResource(R.string.test_message_send)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Shown on Home and in the test dialog when the phone has no SIM (test devices). */
@Composable
fun TestModeNotice(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            stringResource(R.string.test_mode_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Text(
            stringResource(R.string.test_mode_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}
