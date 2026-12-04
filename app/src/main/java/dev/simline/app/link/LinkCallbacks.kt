package dev.simline.app.link

import android.content.Context
import dev.simline.app.AppVariant
import dev.simline.app.SimlineApp

/**
 * What a [GatewayLink] does when it opens and for each server frame. Shared by the foreground
 * [GatewayService] and the short check-in connection ([ShortLink]), so both speak the protocol
 * the same way.
 */
internal object LinkCallbacks {

    /** `hello` first, then everything that waited for a connection. */
    fun onOpen(app: SimlineApp, link: GatewayLink) {
        val hello = app.helloFrame()
        val sent = link.send(hello)
        app.diagnostics.record(
            "hello",
            "sent=$sent sims=${hello.sims.joinToString(",") { "${it.slot + 1}${if (it.isDefault) "*" else ""}" }.ifEmpty { "none" }} " +
                "battery=${hello.battery.level}%${if (hello.battery.charging) "+" else ""} outbox=${app.inboundOutbox.size}",
        )
        app.flushPendingStatuses()
        app.inboundOutbox.unacknowledged().forEach { link.send(it) }
        AppVariant.syncPushToken()
        app.filterSync.syncIfNeeded()
    }

    fun onFrame(app: SimlineApp, link: GatewayLink, frame: ServerFrame) {
        when (frame) {
            // The SMS engine persists before it acks, and handles expiry, cancel and rate limits.
            is ServerFrame.Send, is ServerFrame.Cancel -> app.smsEngine.submit(frame)
            is ServerFrame.InboundAck -> app.inboundOutbox.ack(frame.localId)
            is ServerFrame.Ping -> link.send(DeviceFrame.Pong(frame.t))
            // heartbeatSeconds is applied in GatewayLink; sendRatePerMinute goes to the SMS engine;
            // latestVersionCode drives the "Update available" banner; inboundFilters
            // are cached and applied to new texts.
            is ServerFrame.Config -> {
                app.diagnostics.record(
                    "config",
                    "rate=${frame.sendRatePerMinute}/min heartbeat=${frame.heartbeatSeconds}s sims=${frame.sims?.size ?: "-"} " +
                        "filters=${frame.inboundFilters?.let { "${it.rules.size} rules, otp=${it.blockOneTimeCodes}, slots=${it.simSlots ?: "all"}" } ?: "-"}" +
                        (frame.latestVersionCode?.let { " latest=$it" } ?: ""),
                )
                frame.inboundFilters?.let(app.inboundFilters::applyFromServer)
                app.smsEngine.submit(frame)
                app.updates.onConfig(frame)
            }
            // GatewayLink stops itself and reports it through onUpdateRequired; never reached.
            is ServerFrame.UpdateRequired -> app.updates.onUpdateRequired(frame)
        }
    }

    fun heartbeat(context: Context, app: SimlineApp): DeviceFrame.Heartbeat = DeviceFrame.Heartbeat(
        battery = DeviceVitals.battery(context),
        queueDepth = app.outboundQueueDepth().coerceAtLeast(0),
        signal = DeviceVitals.signal(context),
    )
}
