package dev.simline.app.link

import android.os.Build
import dev.simline.app.AppVariant
import dev.simline.app.BuildConfig
import dev.simline.app.data.Pairing
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** POST /v1/pairing/claim — see the server's protocol, "Pairing". Call off the main thread. */
class PairingClient(
    private val client: OkHttpClient = OkHttpClient(),
    /** FCM registration token: none in this build (no Firebase). */
    private val fcmToken: () -> String? = AppVariant::pushToken,
    /** The server to pair with, the one the user chose. */
    private val baseUrl: String = AppVariant.apiBaseUrl(null),
) {

    @Serializable
    private data class DeviceInfo(
        val model: String,
        val manufacturer: String,
        val androidVersion: String,
        val appVersion: String,
        val appVersionCode: Int,
        val fcmToken: String? = null,
    )

    @Serializable
    private data class ClaimRequest(val code: String, val device: DeviceInfo)

    @Serializable
    private data class ClaimResponse(
        val deviceId: String,
        val deviceToken: String,
        val workspaceName: String,
        val deviceName: String,
    )

    sealed interface Result {
        data class Paired(val pairing: Pairing) : Result
        data object InvalidCode : Result
        data class Error(val message: String) : Result
    }

    fun claim(rawCode: String): Result {
        val code = rawCode.uppercase().filter { it.isLetterOrDigit() }
        val body = ProtocolJson.encodeToString(
            ClaimRequest.serializer(),
            ClaimRequest(
                code = code,
                device = DeviceInfo(
                    model = Build.MODEL,
                    manufacturer = Build.MANUFACTURER,
                    androidVersion = Build.VERSION.RELEASE,
                    appVersion = BuildConfig.VERSION_NAME,
                    appVersionCode = BuildConfig.VERSION_CODE,
                    fcmToken = fcmToken(),
                ),
            ),
        )
        val request = Request.Builder()
            .url("$baseUrl/v1/pairing/claim")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> {
                        val r = ProtocolJson.decodeFromString(ClaimResponse.serializer(), response.body.string())
                        Result.Paired(Pairing(r.deviceId, r.deviceToken, r.workspaceName, r.deviceName))
                    }
                    response.code == 404 || response.code == 410 -> Result.InvalidCode
                    else -> Result.Error("Server returned ${response.code}")
                }
            }
        } catch (e: Exception) {
            Result.Error(e.message ?: "Network error")
        }
    }
}
