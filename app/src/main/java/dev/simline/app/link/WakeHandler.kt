package dev.simline.app.link

/**
 * FCM data messages the server sends (the server's protocol, "FCM wake-ups and check-ins"):
 * - `{ "type": "wake" }`, high priority: there is work, connect now.
 * - `{ "type": "checkin" }`, normal priority: nothing waits, but the phone has been
 *   disconnected for a while; connect briefly so the server sees battery, SIMs and last seen.
 */
enum class PushKind {
    Wake, Checkin;

    companion object {
        fun of(data: Map<String, String>): PushKind? = when (data["type"]) {
            "wake" -> Wake
            "checkin" -> Checkin
            else -> null
        }
    }
}

/** Decides what a push does. Pure, so it is unit-tested; [WakeMessagingService] wires it. */
object WakeHandler {
    enum class Outcome {
        /** Not ours, or not paired. */
        Ignored,
        /** The service is alive in this process: its link reconnects now. */
        LinkNudged,
        /** The foreground service was started (or restarted) and connects. */
        ServiceStarted,
        /** Android refused the foreground service: a short connection instead ([ShortLink]). */
        ShortConnect,
    }

    /**
     * @param linkConnected the link was open when the push arrived (then it is only a nudge).
     * @param nudgeRunning reconnect a running service's link; false if no service is running.
     * @param startService start [GatewayService]; false if Android refused (background start
     *   restrictions, e.g. ForegroundServiceStartNotAllowedException for a normal-priority push).
     * @param recordDrop the server had to push because Android stopped Simline ([DropLog]).
     */
    fun handle(
        kind: PushKind?,
        paired: Boolean,
        linkConnected: Boolean,
        nudgeRunning: () -> Boolean,
        startService: () -> Boolean,
        shortConnect: () -> Unit,
        recordDrop: () -> Unit,
    ): Outcome {
        if (kind == null || !paired) return Outcome.Ignored
        if (!linkConnected) recordDrop()
        if (nudgeRunning()) return Outcome.LinkNudged
        if (startService()) return Outcome.ServiceStarted
        shortConnect()
        return Outcome.ShortConnect
    }
}
