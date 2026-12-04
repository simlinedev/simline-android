package dev.simline.app.link

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * GatewayLink against a fake device endpoint (OkHttp MockWebServer speaking WebSocket).
 * Time is shrunk: backoff in tens of ms, one "heartbeat second" = 50 ms.
 */
class GatewayLinkTest {

    /** Server half of every socket the link opens. */
    private class FakeDeviceSession : WebSocketListener() {
        val sockets = CopyOnWriteArrayList<WebSocket>()
        val messages = CopyOnWriteArrayList<String>()
        val endedSockets = CopyOnWriteArrayList<WebSocket>()

        override fun onOpen(webSocket: WebSocket, response: Response) { sockets += webSocket }
        override fun onMessage(webSocket: WebSocket, text: String) { messages += text }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            endedSockets += webSocket
        }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { endedSockets += webSocket }

        fun liveSockets() = sockets.count { it !in endedSockets }
    }

    private val server = MockWebServer()
    private val session = FakeDeviceSession()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = OkHttpClient()
    private val frames = CopyOnWriteArrayList<ServerFrame>()
    private val opens = AtomicInteger()
    private val unauthorized = AtomicInteger()
    private var token: String? = "sdt_test"
    private lateinit var link: GatewayLink

    @Before
    fun setUp() {
        server.start()
    }

    @After
    fun tearDown() {
        if (::link.isInitialized) link.stop()
        scope.cancel()
        server.close()
        client.dispatcher.executorService.shutdown()
    }

    private fun newLink(backoff: Backoff = Backoff(baseMs = 20, maxMs = 100, random = null)) = GatewayLink(
        url = server.url("/v1/device/connect").toString(),
        client = client,
        scope = scope,
        token = { token },
        onFrame = { frames += it },
        onOpen = { opens.incrementAndGet(); link.send(DeviceFrame.Pong(1)) },
        onUnauthorized = { unauthorized.incrementAndGet() },
        heartbeat = { DeviceFrame.Heartbeat(Battery(50, false), queueDepth = 2, signal = 3) },
        backoff = backoff,
        millisPerSecond = 50,
    ).also { link = it }

    private fun upgrade() = server.enqueue(MockResponse.Builder().webSocketUpgrade(session).build())

    private fun httpError(code: Int) = server.enqueue(MockResponse.Builder().code(code).build())

    private fun eventually(timeoutMs: Long = 3_000, what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError("Timed out waiting for: $what")
    }

    @Test
    fun `connects with the device token and sends the first frame on open`() {
        upgrade()
        newLink().start()

        eventually(what = "connected") { link.state.value == LinkState.Connected }
        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("Bearer sdt_test", request.headers["Authorization"])
        assertEquals("/v1/device/connect", request.url.encodedPath)
        eventually(what = "pong on server") { session.messages.any { it.contains("\"type\":\"pong\"") } }
    }

    @Test
    fun `reconnects after the server closes the socket`() {
        upgrade(); upgrade()
        newLink().start()
        eventually(what = "first connect") { session.sockets.size == 1 && link.state.value == LinkState.Connected }

        session.sockets.first().close(1001, "deploy")

        eventually(what = "second connect") { session.sockets.size == 2 && link.state.value == LinkState.Connected }
        assertEquals(2, opens.get())
        eventually(what = "one live socket") { session.liveSockets() == 1 }
    }

    @Test
    fun `reconnects with backoff after a failed connect`() {
        httpError(503); httpError(503); upgrade()
        newLink().start()

        eventually(what = "connected after two failures") { link.state.value == LinkState.Connected }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `exposes when the next retry happens while disconnected`() {
        httpError(503); upgrade()
        val before = System.currentTimeMillis()
        newLink(Backoff(baseMs = 10_000, maxMs = 10_000, random = null)).start()

        eventually(what = "waiting to retry") { link.state.value == LinkState.Disconnected && link.retryAt.value != null }
        val retryAt = link.retryAt.value!!
        assertTrue("retry about 10s out", retryAt - before in 9_000..11_000)

        link.reconnectNow()
        eventually(what = "connected") { link.state.value == LinkState.Connected }
        assertEquals(null, link.retryAt.value)
    }

    @Test
    fun `401 stops the link for good and reports unauthorized`() {
        httpError(401)
        upgrade() // must never be used
        newLink().start()

        eventually(what = "unauthorized") { link.state.value == LinkState.Unauthorized }
        Thread.sleep(300) // several backoff periods
        assertEquals(1, server.requestCount)
        assertEquals(1, unauthorized.get())

        link.reconnectNow(force = true) // e.g. a network change or FCM wake afterwards
        Thread.sleep(100)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `no token means unauthorized without touching the network`() {
        token = null
        newLink().start()

        eventually(what = "unauthorized callback") { unauthorized.get() == 1 }
        assertEquals(LinkState.Unauthorized, link.state.value)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `config frame starts heartbeats at the server's interval`() {
        upgrade()
        newLink().start()
        eventually(what = "connected") { session.sockets.size == 1 && link.state.value == LinkState.Connected }
        assertTrue(session.messages.none { it.contains("heartbeat") })

        session.sockets.first().send("""{"type":"config","sendRatePerMinute":20,"heartbeatSeconds":1}""")

        eventually(what = "config delivered") { frames.any { it is ServerFrame.Config } }
        eventually(what = "3 heartbeats") { session.messages.count { it.contains("\"type\":\"heartbeat\"") } >= 3 }
        val beat = ProtocolJson.decodeFromString(
            DeviceFrame.serializer(),
            session.messages.first { it.contains("heartbeat") },
        ) as DeviceFrame.Heartbeat
        assertEquals(DeviceFrame.Heartbeat(Battery(50, false), queueDepth = 2, signal = 3), beat)
    }

    @Test
    fun `heartbeats stop while disconnected`() {
        upgrade()
        newLink(Backoff(baseMs = 60_000, maxMs = 60_000, random = null)).start()
        eventually(what = "connected") { session.sockets.size == 1 && link.state.value == LinkState.Connected }
        session.sockets.first().send("""{"type":"config","sendRatePerMinute":20,"heartbeatSeconds":1}""")
        eventually(what = "a heartbeat") { session.messages.any { it.contains("heartbeat") } }

        session.sockets.first().close(1000, "bye")
        eventually(what = "disconnected") { link.state.value == LinkState.Disconnected }
        val count = session.messages.size
        Thread.sleep(200) // four heartbeat intervals
        assertEquals(count, session.messages.size)
        assertFalse(link.send(DeviceFrame.Pong(2)))
    }

    @Test
    fun `reconnectNow skips the backoff wait`() {
        httpError(503); upgrade()
        newLink(Backoff(baseMs = 60_000, maxMs = 60_000, random = null)).start()
        eventually(what = "first attempt failed") { server.requestCount == 1 && link.state.value == LinkState.Disconnected }

        link.reconnectNow()

        eventually(timeoutMs = 2_000, what = "connected without waiting 60 s") { link.state.value == LinkState.Connected }
    }

    @Test
    fun `reconnectNow while connected keeps the socket unless forced`() {
        upgrade(); upgrade()
        newLink().start()
        eventually(what = "connected") { session.sockets.size == 1 && link.state.value == LinkState.Connected }

        link.reconnectNow(force = false) // e.g. FCM wake while already online
        Thread.sleep(150)
        assertEquals(1, server.requestCount)

        link.reconnectNow(force = true) // default network changed: old socket is dead
        eventually(what = "replaced") { session.sockets.size == 2 && link.state.value == LinkState.Connected }
        eventually(what = "old socket closed") { session.liveSockets() == 1 }
        Thread.sleep(150) // the cancelled socket's failure callback must not trigger another connect
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `concurrent wake-ups open exactly one socket`() {
        httpError(503); repeat(5) { upgrade() }
        newLink(Backoff(baseMs = 60_000, maxMs = 60_000, random = null)).start()
        eventually(what = "first attempt failed") { link.state.value == LinkState.Disconnected && server.requestCount == 1 }

        val go = CountDownLatch(1)
        val threads = List(10) { Thread { go.await(); link.reconnectNow(force = false) }.apply { start() } }
        go.countDown()
        threads.forEach { it.join() }

        eventually(what = "connected") { link.state.value == LinkState.Connected }
        Thread.sleep(150)
        assertEquals(2, server.requestCount)
        assertEquals(1, session.liveSockets())
    }

    @Test
    fun `stop closes the socket and does not reconnect`() {
        upgrade(); upgrade()
        newLink().start()
        eventually(what = "connected") { session.sockets.size == 1 && link.state.value == LinkState.Connected }

        link.stop()

        eventually(what = "server saw close") { session.liveSockets() == 0 }
        Thread.sleep(200)
        assertEquals(1, server.requestCount)
        assertEquals(LinkState.Disconnected, link.state.value)
    }

    @Test
    fun `unknown frames are ignored and the socket stays up`() {
        upgrade()
        newLink().start()
        eventually(what = "connected") { session.sockets.size == 1 && link.state.value == LinkState.Connected }

        session.sockets.first().send("""{"type":"somethingNew","x":1}""")
        session.sockets.first().send("""{"type":"ping","t":7}""")

        eventually(what = "ping delivered") { frames.contains(ServerFrame.Ping(7)) }
        assertEquals(LinkState.Connected, link.state.value)
    }

    // ──: update required ──────────────────────────────────────────────

    private val updateRequired = CopyOnWriteArrayList<ServerFrame.UpdateRequired?>()

    private fun newVersionedLink() = GatewayLink(
        url = server.url("/v1/device/connect").toString(),
        client = client,
        scope = scope,
        token = { token },
        onFrame = { frames += it },
        onOpen = { opens.incrementAndGet() },
        onUnauthorized = { unauthorized.incrementAndGet() },
        heartbeat = { DeviceFrame.Heartbeat(Battery(50, false), queueDepth = 0, signal = 3) },
        backoff = Backoff(baseMs = 20, maxMs = 100, random = null),
        millisPerSecond = 50,
        appVersionCode = 201,
        onUpdateRequired = { updateRequired += it },
    ).also { link = it }

    @Test
    fun `updateRequired stops the link without reconnecting and reports the frame`() {
        upgrade()
        upgrade() // must never be used
        newVersionedLink().start()
        eventually(what = "connected") { session.sockets.size == 1 && link.state.value == LinkState.Connected }
        assertEquals("201", server.takeRequest(1, TimeUnit.SECONDS)!!.headers[APP_VERSION_HEADER])

        session.sockets.first().send(
            """{"type":"updateRequired","minVersionCode":202,"latestVersionCode":203,"updateUrl":"https://play.example","fallbackUrl":"https://example.com/simline.apk"}""",
        )
        session.sockets.first().close(CLOSE_UPDATE_REQUIRED, "update required")

        eventually(what = "update required") { link.state.value == LinkState.UpdateRequired }
        Thread.sleep(300) // several backoff periods
        assertEquals(1, server.requestCount)
        assertEquals(listOf(ServerFrame.UpdateRequired(202, 203, "https://play.example", "https://example.com/simline.apk")), updateRequired.toList())
        assertTrue("not passed on as an ordinary frame", frames.none { it is ServerFrame.UpdateRequired })

        link.reconnectNow(force = true) // a network change or push afterwards does nothing
        Thread.sleep(100)
        assertEquals(1, server.requestCount)
        // "Check again": start() connects once more.
        link.start()
        eventually(what = "second connect") { server.requestCount == 2 }
    }

    @Test
    fun `close 4003 without the frame also means update required`() {
        upgrade()
        newVersionedLink().start()
        eventually(what = "connected") { session.sockets.size == 1 && link.state.value == LinkState.Connected }
        session.sockets.first().close(CLOSE_UPDATE_REQUIRED, "update required")
        eventually(what = "update required") { link.state.value == LinkState.UpdateRequired }
        assertEquals(listOf<ServerFrame.UpdateRequired?>(null), updateRequired.toList())
    }

    @Test
    fun `HTTP 426 on connect means update required, not a retry`() {
        httpError(HTTP_UPDATE_REQUIRED)
        upgrade() // must never be used
        newVersionedLink().start()
        eventually(what = "update required") { link.state.value == LinkState.UpdateRequired }
        Thread.sleep(300)
        assertEquals(1, server.requestCount)
        assertEquals(listOf<ServerFrame.UpdateRequired?>(null), updateRequired.toList())
    }
}
