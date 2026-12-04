package dev.simline.app.sms

import dev.simline.app.link.DeviceFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Received SMS waiting for the server's `inboundAck`, persisted by [SmsEngine]. Everything here
 * is re-sent after each reconnect, so nothing received while offline or before a process
 * death is lost.
 *
 * [admit] is the inbound filter (`filters/FilterStore.admit`): it runs before
 * anything is stored, so a text it refuses is never written to disk and never sent.
 */
class InboundOutbox(
    private val engine: SmsEngine,
    private val scope: CoroutineScope,
    private val admit: (DeviceFrame.Inbound) -> Boolean = { true },
) {
    /** Called after a new message is persisted; the link sends it right away if connected. */
    @Volatile var onAdded: ((DeviceFrame.Inbound) -> Unit)? = null

    /**
     * Returns only after the message is on disk. Duplicate broadcasts are ignored. Returns false
     * when the filters stopped it (nothing stored) or it was a duplicate.
     */
    suspend fun add(frame: DeviceFrame.Inbound): Boolean {
        if (!admit(frame)) return false
        if (!engine.addInbound(frame)) return false
        onAdded?.invoke(frame)
        return true
    }

    fun ack(localId: String) {
        scope.launch { engine.ackInbound(localId) }
    }

    fun unacknowledged(): List<DeviceFrame.Inbound> = engine.unacknowledgedInbound()

    val size: Int get() = engine.snapshot.inbound.size
}
