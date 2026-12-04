package dev.simline.app.link

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper

/**
 * "Disconnect this phone" stops the service; its "Simline is running" notification must go with
 * it. On a real phone a late "Reconnecting…" update re-posted it after the service was destroyed
 * (fixed in GatewayService.onDestroy). Robolectric cancels lifecycleScope before that update can
 * run, so this guards the end state rather than reproducing the race.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GatewayServiceNotificationTest {

    private val nm get() = ApplicationProvider.getApplicationContext<Context>()
        .getSystemService(NotificationManager::class.java)

    @Test
    fun `stopping the service leaves no notification behind`() {
        val controller = Robolectric.buildService(GatewayService::class.java).create()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("ongoing notification while running", 1, shadowOf(nm).allNotifications.size)
        // As on a real phone: connected ("Ready"), so stopping changes the text to "Reconnecting…".
        GatewayService.sharedState.value = LinkState.Connected
        shadowOf(Looper.getMainLooper()).idle()

        controller.destroy()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(emptyList<Any>(), shadowOf(nm).allNotifications)
    }
}
