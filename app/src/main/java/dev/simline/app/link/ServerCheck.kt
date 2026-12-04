package dev.simline.app.link

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Before pairing: is there a Simline server at this address? `GET /health` answers
 * `{ "ok": true, "app": { "android": {...}, ... } }` (the server's protocol, "App updates"). Call off
 * the main thread.
 */
class ServerCheck(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build(),
) {
    sealed interface Result {
        data object Ok : Result
        /** It answered, but not like a Simline server. */
        data object NotSimline : Result
        /** No answer: wrong address, server down, no network, TLS failure. */
        data class Unreachable(val message: String) : Result
    }

    fun check(origin: String): Result {
        val request = Request.Builder().url("$origin/health").header("Accept", "application/json").build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return Result.NotSimline
                val body = runCatching { ProtocolJson.parseToJsonElement(response.body.string()) as? JsonObject }.getOrNull()
                val ok = body?.get("ok")?.jsonPrimitive?.booleanOrNull == true
                val app = body?.get("app") as? JsonObject
                if (ok && app?.get("android") is JsonObject) Result.Ok else Result.NotSimline
            }
        } catch (e: Exception) {
            Result.Unreachable(e.message ?: e.javaClass.simpleName)
        }
    }
}
