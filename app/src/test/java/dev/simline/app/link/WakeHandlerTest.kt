package dev.simline.app.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How an FCM push (`wake` and `checkin`) is handled. */
class WakeHandlerTest {

    private class Calls {
        val log = mutableListOf<String>()
    }

    private fun handle(
        data: Map<String, String>,
        paired: Boolean = true,
        linkConnected: Boolean = false,
        serviceRunning: Boolean = false,
        serviceStarts: Boolean = true,
        calls: Calls = Calls(),
    ): Pair<WakeHandler.Outcome, List<String>> {
        val outcome = WakeHandler.handle(
            kind = PushKind.of(data),
            paired = paired,
            linkConnected = linkConnected,
            nudgeRunning = { calls.log += "nudge"; serviceRunning },
            startService = { calls.log += "start"; serviceStarts },
            shortConnect = { calls.log += "short" },
            recordDrop = { calls.log += "drop" },
        )
        return outcome to calls.log
    }

    @Test fun `parses wake and checkin, ignores anything else`() {
        assertEquals(PushKind.Wake, PushKind.of(mapOf("type" to "wake")))
        assertEquals(PushKind.Checkin, PushKind.of(mapOf("type" to "checkin")))
        assertNull(PushKind.of(mapOf("type" to "promo")))
        assertNull(PushKind.of(emptyMap()))
        // The issue sketched `t`; the server keeps `type`, which 0.2.1 already reads.
        assertNull(PushKind.of(mapOf("t" to "checkin")))
    }

    @Test fun `unknown push or unpaired phone does nothing`() {
        assertEquals(WakeHandler.Outcome.Ignored to emptyList<String>(), handle(mapOf("type" to "promo")))
        assertEquals(WakeHandler.Outcome.Ignored to emptyList<String>(), handle(mapOf("type" to "checkin"), paired = false))
    }

    @Test fun `a check-in starts the service like a wake`() {
        assertEquals(WakeHandler.Outcome.ServiceStarted to listOf("drop", "nudge", "start"), handle(mapOf("type" to "checkin")))
        assertEquals(WakeHandler.Outcome.ServiceStarted to listOf("drop", "nudge", "start"), handle(mapOf("type" to "wake")))
    }

    @Test fun `when Android refuses the foreground service, a check-in connects briefly instead`() {
        assertEquals(
            WakeHandler.Outcome.ShortConnect to listOf("drop", "nudge", "start", "short"),
            handle(mapOf("type" to "checkin"), serviceStarts = false),
        )
    }

    @Test fun `a running service only reconnects its link`() {
        assertEquals(
            WakeHandler.Outcome.LinkNudged to listOf("drop", "nudge"),
            handle(mapOf("type" to "wake"), serviceRunning = true),
        )
    }

    @Test fun `a push while connected is not a drop`() {
        assertEquals(
            WakeHandler.Outcome.LinkNudged to listOf("nudge"),
            handle(mapOf("type" to "checkin"), linkConnected = true, serviceRunning = true),
        )
    }
}
