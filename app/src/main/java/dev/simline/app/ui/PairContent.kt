package dev.simline.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.simline.app.R
import dev.simline.app.ui.components.PrimaryButton
import dev.simline.app.ui.theme.Simline
import dev.simline.app.ui.theme.SimlineShapes
import dev.simline.app.ui.theme.SimlineTheme

/**
 * The Pair screen's layout (artboard 09): the scan area, then a sheet with the code boxes.
 * [serverField] (the server address) goes between the intro and the code; [canConnect] defaults
 * to a complete code.
 */
@Composable
fun PairContent(
    code: String,
    onCodeChange: (String) -> Unit,
    busy: Boolean,
    error: String?,
    onScan: () -> Unit,
    onConnect: () -> Unit,
    serverField: (@Composable () -> Unit)? = null,
    canConnect: Boolean = PairCode.isComplete(code),
) {
    Column(Modifier.fillMaxSize().background(Simline.colors.viewfinder)) {
        Viewfinder(onScan, Modifier.weight(1f).fillMaxWidth())
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer, SimlineShapes.Sheet)
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 40.dp, height = 4.dp)
                    .background(Simline.colors.outline, RoundedCornerShape(2.dp)),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.pair_title), style = MaterialTheme.typography.headlineSmall)
                Text(
                    stringResource(R.string.pair_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            serverField?.invoke()
            CodeBoxes(code = code, onCodeChange = onCodeChange, isError = error != null, onDone = onConnect)
            if (error != null) {
                Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            PrimaryButton(onClick = onConnect, enabled = !busy && canConnect) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.pair_connecting))
                } else {
                    Text(stringResource(R.string.pair_connect))
                }
            }
        }
    }
}

@Composable
private fun Viewfinder(onScan: () -> Unit, modifier: Modifier = Modifier) {
    val tap = stringResource(R.string.pair_scan_tap)
    Box(
        modifier = modifier
            .statusBarsPadding()
            .clickable(onClickLabel = tap, onClick = onScan)
            .semantics { contentDescription = tap },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.padding(24.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(220.dp)
                    .border(BorderStroke(3.dp, Color.White), SimlineShapes.Card)
                    .background(Color.White.copy(alpha = 0.04f), SimlineShapes.Card),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_qr_scan),
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(40.dp),
                    )
                    Text(tap, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
                }
            }
            Text(
                stringResource(R.string.pair_scan_hint),
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Six boxes (3 – 3) backed by one text field, so paste, IME and accessibility just work. */
@Composable
private fun CodeBoxes(code: String, onCodeChange: (String) -> Unit, isError: Boolean, onDone: () -> Unit) {
    val label = stringResource(R.string.pair_code_label)
    BasicTextField(
        value = TextFieldValue(code, selection = TextRange(code.length)),
        onValueChange = { onCodeChange(it.text) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        decorationBox = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                for (i in 0 until PairCode.LENGTH) {
                    if (i == 3) {
                        Text("–", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    CodeBox(
                        char = code.getOrNull(i),
                        focused = i == code.length.coerceAtMost(PairCode.LENGTH - 1) && code.length < PairCode.LENGTH,
                        isError = isError,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
    )
}

@Composable
private fun CodeBox(char: Char?, focused: Boolean, isError: Boolean, modifier: Modifier = Modifier) {
    val borderColor = when {
        isError -> MaterialTheme.colorScheme.error
        focused -> MaterialTheme.colorScheme.primary
        else -> Simline.colors.outline
    }
    Box(
        modifier = modifier
            .height(56.dp)
            .background(
                if (char != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background,
                SimlineShapes.Button,
            )
            .border(if (focused || isError) 2.dp else 1.dp, borderColor, SimlineShapes.Button),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            char?.toString().orEmpty(),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Preview(name = "Pair", widthDp = 393, heightDp = 852)
@Composable
private fun PairPreview() = SimlineTheme(darkTheme = false) {
    PairContent(code = "KQ7", onCodeChange = {}, busy = false, error = null, onScan = {}, onConnect = {})
}
