package dev.simline.app.filters

import dev.simline.app.AppVariant
import dev.simline.app.data.Pairing
import dev.simline.app.link.InboundFilterRule
import dev.simline.app.link.InboundFilters
import dev.simline.app.link.ProtocolJson
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * `PUT /v1/devices/{deviceId}/inbound-filters` with the device token: uploads filters edited in
 * the app. The server stores them and sends them back in `config.inboundFilters` (to this phone
 * and the dashboard). Call off the main thread.
 */
class FilterClient(
    private val client: OkHttpClient = OkHttpClient(),
    /** The paired server, read for every call. */
    private val baseUrl: () -> String,
) {
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    private data class Body(
        @EncodeDefault val simSlots: List<Int>? = null,
        @EncodeDefault val blockOneTimeCodes: Boolean = false,
        @EncodeDefault val rules: List<InboundFilterRule> = emptyList(),
    )

    sealed interface Result {
        data class Ok(val stored: InboundFilters) : Result
        data object Unauthorized : Result
        data object Failed : Result
    }

    fun upload(deviceId: String, deviceToken: String, filters: InboundFilters): Result {
        val body = Body(filters.simSlots, filters.blockOneTimeCodes, filters.rules)
        val request = Request.Builder()
            .url("${baseUrl()}/v1/devices/$deviceId/inbound-filters")
            .header("Authorization", "Bearer $deviceToken")
            .put(ProtocolJson.encodeToString(Body.serializer(), body).toRequestBody(JSON))
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful ->
                        Result.Ok(ProtocolJson.decodeFromString(InboundFilters.serializer(), response.body.string()))
                    response.code == 401 -> Result.Unauthorized
                    else -> Result.Failed
                }
            }
        } catch (e: Exception) {
            Result.Failed
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}

/**
 * Uploads a pending local edit. Called right after an edit and after every connect, so an edit
 * made offline reaches the server (and the dashboard) the next time the phone is online.
 */
class FilterSync(
    private val store: FilterStore,
    private val pairing: () -> Pairing?,
    private val client: FilterClient = FilterClient(baseUrl = { AppVariant.apiBaseUrl(pairing()) }),
    private val io: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "simline-filters").apply { isDaemon = true } },
    private val log: (String) -> Unit = {},
) {
    fun syncIfNeeded() {
        io.execute {
            val state = store.state.value
            if (!state.pendingUpload) return@execute
            val p = pairing() ?: return@execute
            val sent = state.filters
            when (val result = client.upload(p.deviceId, p.deviceToken, sent)) {
                is FilterClient.Result.Ok -> {
                    store.uploaded(sent, result.stored)
                    log("filters uploaded (${result.stored.rules.size} rules)")
                }
                // The socket's own 401 handling unpairs; retried after the next connect otherwise.
                FilterClient.Result.Unauthorized, FilterClient.Result.Failed -> log("filters upload failed; retry after next connect")
            }
        }
    }
}
