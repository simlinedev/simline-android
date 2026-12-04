package dev.simline.app.link

import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceNoticeTest {
    @Test fun `connected with nothing queued is ready`() =
        assertEquals(ServiceNotice.Ready, ServiceNotice.of(LinkState.Connected, sendingPaused = false, queued = 0))

    @Test fun `connected with a queue says sending and how many`() =
        assertEquals(ServiceNotice.Sending(3), ServiceNotice.of(LinkState.Connected, sendingPaused = false, queued = 3))

    @Test fun `paused wins over the link state`() {
        assertEquals(ServiceNotice.Paused(2), ServiceNotice.of(LinkState.Connected, sendingPaused = true, queued = 2))
        assertEquals(ServiceNotice.Paused(0), ServiceNotice.of(LinkState.Disconnected, sendingPaused = true, queued = 0))
    }

    @Test fun `not connected is reconnecting`() {
        assertEquals(ServiceNotice.Reconnecting(1), ServiceNotice.of(LinkState.Connecting, sendingPaused = false, queued = 1))
        assertEquals(ServiceNotice.Reconnecting(0), ServiceNotice.of(LinkState.Disconnected, sendingPaused = false, queued = -1))
    }
}
