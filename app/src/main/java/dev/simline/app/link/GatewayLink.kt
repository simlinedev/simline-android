package dev.simline.app.link

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * [UpdateRequired]: the server refused this app version (`updateRequired`, close
 * 4003 or HTTP 426). Like [Unauthorized], the link has stopped and does not retry by itself.
 */
enum class LinkState { Disconnected, Connecting, Connected, Unauthorized, UpdateRequired }

/**
 * The live WebSocket to the device Durable Object (the server's protocol, "Transport").
 *
 * - At most one socket at a time. Every connect bumps a generation number and callbacks
 *   from an older socket are ignored, so a network change, an FCM wake and a backoff timer
 *   firing together never leave two sockets open.
 * - Reconnects with capped, jittered exponential backoff ([Backoff]); [reconnectNow] skips
 *   the wait (network came back, FCM `wake`).
 * - `401` on connect means the device was unpaired: the link stops for good and
 *   [onUnauthorized] runs. It never retries with a revoked token.
 * - `updateRequired` (or close 4003, or HTTP 426 on connect) means this app version is no
 *   longer supported: the link stops and [onUpdateRequired] runs with the frame
 *   (null when only the close code or status said so). [start] tries again.
 * - Sends `heartbeat` frames every `heartbeatSeconds` from the server `config` frame.
 *
 * Thread-safe: OkHttp callbacks, coroutine timers and callers may race; state changes are
 * made under one lock and user callbacks run outside it.
 */
class GatewayLink(
    private val url: String,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val token: () -> String?,
    private val onFrame: (ServerFrame) -> Unit,
    private val onOpen: () -> Unit,
    private val onUnauthorized: () -> Unit,
    private val heartbeat: () -> DeviceFrame.Heartbeat,
    private val backoff: Backoff = Backoff(),
    private val stateFlow: MutableStateFlow<LinkState> = MutableStateFlow(LinkState.Disconnected),
    /** Tests shrink time; production heartbeats are whole seconds. */
    private val millisPerSecond: Long = 1_000,
    private val log: (String, Throwable?) -> Unit = { _, _ -> },
    /** When the backoff timer will reconnect (epoch ms) while [LinkState.Disconnected]; else null. */
    private val retryAtFlow: MutableStateFlow<Long?> = MutableStateFlow(null),
    private val clock: () -> Long = System::currentTimeMillis,
    /** Sent as [APP_VERSION_HEADER] on every connect; null = no header. */
    private val appVersionCode: Int? = null,
    private val onUpdateRequired: (ServerFrame.UpdateRequired?) -> Unit = {},
) {
    val state: StateFlow<LinkState> = stateFlow
    /** For the Home "Reconnecting in 12s" countdown. */
    val retryAt: StateFlow<Long?> = retryAtFlow

    private val lock = Any()
    private var generation = 0
    private var socket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var heartbeatJob: Job? = null
    private var heartbeatSeconds: Int? = null
    private var stopped = true

    fun start(): Unit = synchronized(lock) {
        if (!stopped) return
        stopped = false
        backoff.reset()
        connectLocked()
    }

    fun stop(): Unit = synchronized(lock) {
        stopped = true
        generation++
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        socket?.close(1000, "stopped")
        socket = null
        retryAtFlow.value = null
        if (stateFlow.value != LinkState.Unauthorized && stateFlow.value != LinkState.UpdateRequired) {
            stateFlow.value = LinkState.Disconnected
        }
    }

    /**
     * Connect right away instead of waiting for the backoff timer.
     *
     * @param force also replace a socket that is open or opening. Used when the default
     *   network changed: a socket bound to the old network is dead even if it looks open.
     */
    fun reconnectNow(force: Boolean = false): Unit = synchronized(lock) {
        if (stopped) return
        when (stateFlow.value) {
            LinkState.Unauthorized, LinkState.UpdateRequired -> return
            LinkState.Connected, LinkState.Connecting -> if (!force) return
            LinkState.Disconnected -> Unit
        }
        log("reconnectNow(force=$force) from ${stateFlow.value}", null)
        backoff.reset()
        connectLocked()
    }

    /** Returns false when the socket is not open; callers keep the frame for the next connect. */
    fun send(frame: DeviceFrame): Boolean {
        val s = synchronized(lock) { socket.takeIf { stateFlow.value == LinkState.Connected } }
        return s?.send(frame.encode()) ?: false
    }

    private fun connectLocked() {
        log("connecting", null)
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        socket?.cancel()
        socket = null
        retryAtFlow.value = null
        val gen = ++generation
        val bearer = token()
        if (bearer == null) {
            unauthorizedLocked()
            scope.launch { onUnauthorized() }
            return
        }
        stateFlow.value = LinkState.Connecting
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $bearer")
            .apply { appVersionCode?.let { header(APP_VERSION_HEADER, it.toString()) } }
            .build()
        socket = client.newWebSocket(request, Listener(gen))
    }

    private fun disconnectedLocked() {
        generation++ // ignore any further callbacks from this socket
        socket = null
        heartbeatJob?.cancel()
        stateFlow.value = LinkState.Disconnected
        if (stopped) return
        val delayMs = backoff.next()
        log("disconnected; reconnecting in ${delayMs}ms (attempt ${backoff.attempt})", null)
        retryAtFlow.value = clock() + delayMs
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            synchronized(lock) {
                if (!stopped && stateFlow.value == LinkState.Disconnected) connectLocked()
            }
        }
    }

    private fun unauthorizedLocked() {
        stopped = true
        generation++
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        socket = null
        retryAtFlow.value = null
        stateFlow.value = LinkState.Unauthorized
    }

    private fun updateRequiredLocked() {
        stopped = true
        generation++
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        socket?.close(1000, "update required")
        socket = null
        retryAtFlow.value = null
        stateFlow.value = LinkState.UpdateRequired
    }

    private fun startHeartbeatLocked() {
        heartbeatJob?.cancel()
        val seconds = heartbeatSeconds ?: return
        if (seconds <= 0) return
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(seconds * millisPerSecond)
                val frame = runCatching(heartbeat).onFailure { log("heartbeat failed", it) }.getOrNull()
                if (frame != null) send(frame)
            }
        }
    }

    private inner class Listener(private val gen: Int) : WebSocketListener() {
        private fun current() = gen == generation

        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(lock) {
                if (!current()) return
                stateFlow.value = LinkState.Connected
                startHeartbeatLocked()
            }
            log("connected", null)
            onOpen()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = runCatching { decodeServerFrame(text) }
                .onFailure { log("Ignoring unknown frame", it) }
                .getOrNull() ?: return
            if (frame is ServerFrame.UpdateRequired) {
                synchronized(lock) {
                    if (!current()) return
                    log("server requires an app update (min ${frame.minVersionCode})", null)
                    updateRequiredLocked()
                }
                onUpdateRequired(frame)
                return
            }
            synchronized(lock) {
                if (!current()) return
                // The server talked to us: the connection is healthy, so the next drop starts
                // from the shortest delay. (Not reset on open, so a server that accepts and
                // immediately closes still backs off.)
                backoff.reset()
                if (frame is ServerFrame.Config && frame.heartbeatSeconds != heartbeatSeconds) {
                    heartbeatSeconds = frame.heartbeatSeconds
                    startHeartbeatLocked()
                }
            }
            onFrame(frame)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            closed(code, reason)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            closed(code, reason)
        }

        private fun closed(code: Int, reason: String) {
            val updateRequired = synchronized(lock) {
                if (!current()) return
                log("closed by server: $code ${reason.take(40)}", null)
                if (code == CLOSE_UPDATE_REQUIRED) {
                    updateRequiredLocked()
                    true
                } else {
                    disconnectedLocked()
                    false
                }
            }
            if (updateRequired) onUpdateRequired(null)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val outcome = synchronized(lock) {
                if (!current()) return
                when (response?.code) {
                    401 -> {
                        unauthorizedLocked() // device was unpaired; never retry with this token
                        LinkState.Unauthorized
                    }
                    HTTP_UPDATE_REQUIRED -> {
                        updateRequiredLocked() // this version is refused; don't hammer the server
                        LinkState.UpdateRequired
                    }
                    else -> {
                        log("socket failed (${response?.code})", t)
                        disconnectedLocked()
                        LinkState.Disconnected
                    }
                }
            }
            when (outcome) {
                LinkState.Unauthorized -> onUnauthorized()
                LinkState.UpdateRequired -> onUpdateRequired(null)
                else -> Unit
            }
        }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            // Detects a dead socket (e.g. NAT timeout while dozing) within ~2 intervals.
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .build()

        fun connectUrl(apiBaseUrl: String): String =
            apiBaseUrl.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/v1/device/connect"
    }
}
