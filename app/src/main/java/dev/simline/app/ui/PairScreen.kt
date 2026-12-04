package dev.simline.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import dev.simline.app.BuildConfig
import dev.simline.app.R
import dev.simline.app.data.Pairing
import dev.simline.app.link.PairingClient
import dev.simline.app.link.PairingLink
import dev.simline.app.link.ServerCheck
import dev.simline.app.link.ServerUrl
import dev.simline.app.ui.theme.SimlineShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Artboard 09 · Pair, for Simline Community: the server address, then the code. The address is
 * checked (`GET /health`) before the code is claimed, and stored with the pairing; changing it
 * means unpairing.
 *
 * QR codes from a Simline Community dashboard are `simline://pair?code=…&server=…`. The phone's
 * camera app opens them here ([initial]); "Tap to scan" hands off to a QR scanner app the phone
 * already has (this build has no Google Play services and no CAMERA permission).
 */
@Composable
fun PairScreen(
    initial: PairTarget?,
    onPaired: (Pairing) -> Unit,
    checkServer: suspend (String) -> ServerCheck.Result = { origin ->
        withContext(Dispatchers.IO) { ServerCheck().check(origin) }
    },
    claim: suspend (origin: String, code: String) -> PairingClient.Result = { origin, code ->
        withContext(Dispatchers.IO) { PairingClient(baseUrl = origin).claim(code) }
    },
) {
    var server by rememberSaveable { mutableStateOf(initial?.server.orEmpty()) }
    var code by rememberSaveable { mutableStateOf(PairCode.normalize(initial?.code.orEmpty())) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val invalidCode = stringResource(R.string.pair_invalid)
    val notSimline = stringResource(R.string.pair_not_simline_qr)
    val noScanner = stringResource(R.string.pair_scan_no_app)
    val errorTemplate = stringResource(R.string.pair_error)
    val serverMissing = stringResource(R.string.pair_server_missing)
    val serverInvalid = stringResource(R.string.pair_server_invalid)
    val serverNeedsHttps = stringResource(R.string.pair_server_needs_https)
    val serverUnreachable = stringResource(R.string.pair_server_unreachable)
    val serverNotSimline = stringResource(R.string.pair_server_not_simline)

    fun apply(target: PairTarget) {
        target.server?.let { server = it }
        code = PairCode.normalize(target.code)
        error = null
    }

    // A newer deep link replaces whatever was typed.
    LaunchedEffect(initial) { initial?.let(::apply) }

    fun connect() {
        if (busy || !PairCode.isComplete(code)) return
        val origin = when (val parsed = ServerUrl.parse(server, allowLocalHttp = BuildConfig.DEBUG)) {
            is ServerUrl.Result.Ok -> parsed.origin
            ServerUrl.Result.Empty -> { error = serverMissing; return }
            ServerUrl.Result.Invalid -> { error = serverInvalid; return }
            ServerUrl.Result.NeedsHttps -> { error = serverNeedsHttps; return }
        }
        busy = true
        error = null
        server = origin
        scope.launch {
            when (val checked = checkServer(origin)) {
                ServerCheck.Result.Ok -> Unit
                ServerCheck.Result.NotSimline -> { busy = false; error = serverNotSimline.format(origin); return@launch }
                is ServerCheck.Result.Unreachable -> { busy = false; error = serverUnreachable.format(origin, checked.message); return@launch }
            }
            val result = claim(origin, code)
            busy = false
            when (result) {
                is PairingClient.Result.Paired -> onPaired(result.pairing.copy(server = origin))
                PairingClient.Result.InvalidCode -> error = invalidCode
                is PairingClient.Result.Error -> error = errorTemplate.format(result.message)
            }
        }
    }

    // Any scanner app that answers the common SCAN intent (e.g. Binary Eye, ZXing-based apps).
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val target = result.data?.getStringExtra(SCAN_RESULT)?.let(PairingLink::parse)
        if (target == null) {
            error = notSimline
        } else {
            apply(target)
            if (target.server != null) connect()
        }
    }

    fun scan() {
        val intent = Intent(SCAN_ACTION).putExtra("SCAN_MODE", "QR_CODE_MODE").putExtra("SCAN_FORMATS", "QR_CODE")
        try {
            scanner.launch(intent)
        } catch (e: ActivityNotFoundException) {
            error = noScanner
        }
    }

    PairContent(
        code = code,
        onCodeChange = { input ->
            // A pasted pairing link fills in both fields.
            val pasted = input.takeIf { it.contains("://") }?.let(PairingLink::parse)
            if (pasted != null) apply(pasted) else { code = PairCode.normalize(input); error = null }
        },
        busy = busy,
        error = error,
        onScan = ::scan,
        onConnect = ::connect,
        canConnect = PairCode.isComplete(code) && server.isNotBlank(),
        serverField = {
            OutlinedTextField(
                value = server,
                onValueChange = { input ->
                    val pasted = input.takeIf { it.startsWith("simline:", ignoreCase = true) }?.let(PairingLink::parse)
                    if (pasted != null) apply(pasted) else { server = input.trim(); error = null }
                },
                label = { Text(stringResource(R.string.pair_server_label)) },
                placeholder = { Text(stringResource(R.string.pair_server_placeholder)) },
                singleLine = true,
                enabled = !busy,
                shape = SimlineShapes.Button,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
        },
    )
}

private const val SCAN_ACTION = "com.google.zxing.client.android.SCAN"
private const val SCAN_RESULT = "SCAN_RESULT"
