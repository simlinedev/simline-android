package dev.simline.app.ui.state

import dev.simline.app.link.LinkState
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionStatusTest {
    private fun of(link: LinkState, online: Boolean = true, paused: Boolean = false, retryAt: Long? = null, now: Long = 0) =
        ConnectionStatus.of(link, online, paused, retryAt, now)

    @Test fun connected() = assertEquals(ConnectionStatus.Connected, of(LinkState.Connected))

    @Test fun `paused only on a working link`() {
        assertEquals(ConnectionStatus.Paused, of(LinkState.Connected, paused = true))
        assertEquals(ConnectionStatus.Reconnecting(3), of(LinkState.Disconnected, paused = true, retryAt = 2_500))
    }

    @Test fun `reconnecting counts down to the backoff timer`() {
        assertEquals(ConnectionStatus.Reconnecting(12), of(LinkState.Disconnected, retryAt = 12_000))
        assertEquals(ConnectionStatus.Reconnecting(1), of(LinkState.Disconnected, retryAt = 12_000, now = 11_500))
        assertEquals(ConnectionStatus.Reconnecting(0), of(LinkState.Disconnected, retryAt = 12_000, now = 13_000))
        assertEquals(ConnectionStatus.Reconnecting(null), of(LinkState.Disconnected))
    }

    @Test fun `no network is offline, not reconnecting`() {
        assertEquals(ConnectionStatus.Offline, of(LinkState.Disconnected, online = false, retryAt = 5_000))
        assertEquals(ConnectionStatus.Offline, of(LinkState.Connecting, online = false))
    }

    @Test fun connecting() = assertEquals(ConnectionStatus.Connecting, of(LinkState.Connecting))

    @Test fun `unpaired wins`() = assertEquals(ConnectionStatus.Unpaired, of(LinkState.Unauthorized, online = false, paused = true))
}
