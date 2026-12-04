package dev.simline.app.diagnostics

import dev.simline.app.link.ProtocolJson
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * "Send to Simline support": `POST /v1/devices/{deviceId}/diagnostics` with the device token.
 * The server keeps it 30 days for support. Only ever sent when the user taps the button and
 * confirms. Call off the main thread.
 */
class DiagnosticsUpload(
    private val client: OkHttpClient = OkHttpClient(),
    /** The paired server: it goes to the server's owner. */
    private val baseUrl: String,
) {
    @Serializable
    private data class Body(val text: String)

    enum class Result { Sent, TooMany, Failed }

    fun send(deviceId: String, deviceToken: String, report: String): Result {
        val request = Request.Builder()
            .url("$baseUrl/v1/devices/$deviceId/diagnostics")
            .header("Authorization", "Bearer $deviceToken")
            .post(ProtocolJson.encodeToString(Body.serializer(), Body(trim(report))).toRequestBody(JSON))
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> Result.Sent
                    response.code == 429 -> Result.TooMany
                    else -> Result.Failed
                }
            }
        } catch (e: Exception) {
            Result.Failed
        }
    }

    companion object {
        /** The server accepts up to 1,000,000 characters; keep the summary and the newest lines. */
        const val MAX_CHARS = 900_000
        private val JSON = "application/json".toMediaType()

        fun trim(report: String, max: Int = MAX_CHARS): String {
            if (report.length <= max) return report
            val marker = "── Log"
            val split = report.indexOf(marker).takeIf { it >= 0 } ?: return report.takeLast(max)
            val head = report.substring(0, split)
            val tail = report.substring(split).takeLast(max - head.length - 40).substringAfter('\n')
            return head + "── Log (older lines left out) ──\n" + tail
        }
    }
}
