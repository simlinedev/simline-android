package dev.simline.app.link

import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultNetworkTrackerTest {

    private val tracker = DefaultNetworkTracker()

    @Test
    fun `first callback after registering only ensures a connection`() {
        assertEquals(NetworkChange.Available, tracker.onAvailable("wifi"))
    }

    @Test
    fun `airplane mode off after on replaces the socket`() {
        tracker.onAvailable("lte")
        tracker.onLost("lte") // airplane mode on
        assertEquals(NetworkChange.Switched, tracker.onAvailable("lte")) // airplane mode off
    }

    @Test
    fun `wifi to mobile hand-over replaces the socket`() {
        tracker.onAvailable("wifi")
        assertEquals(NetworkChange.Switched, tracker.onAvailable("lte"))
    }

    @Test
    fun `repeated callback for the same network does not churn the socket`() {
        tracker.onAvailable("wifi")
        assertEquals(NetworkChange.Available, tracker.onAvailable("wifi"))
    }

    @Test
    fun `losing a network that is not the default is ignored`() {
        tracker.onAvailable("wifi")
        tracker.onLost("lte")
        assertEquals(NetworkChange.Available, tracker.onAvailable("wifi"))
    }
}
