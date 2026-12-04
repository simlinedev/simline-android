package dev.simline.app.sms

import dev.simline.app.link.DeviceFrame
import kotlinx.serialization.Serializable

/** Mirrors `MAX_BODY_LENGTH` in the server's src/protocol (UTF-16 code units, like JS `length`). */
const val MAX_BODY_LENGTH = 1600

/** Used until the server's first `config` frame arrives (then persisted). */
const val DEFAULT_SEND_RATE_PER_MINUTE = 20

/** `errorCode` values the device reports on a `failed` status, besides radio result names. */
object SmsErrors {
    /** `expiresAt` passed before the message was handed to the radio. */
    const val EXPIRED = "EXPIRED"
    /** A `cancel` frame arrived before the message was handed to the radio. */
    const val CANCELLED = "CANCELLED"
    const val BODY_TOO_LONG = "BODY_TOO_LONG"
    const val EMPTY_BODY = "EMPTY_BODY"
    const val INVALID_EXPIRES_AT = "INVALID_EXPIRES_AT"
    /** The requested SIM slot has no usable SIM (absent, locked, or not addressable). */
    const val SIM_UNAVAILABLE = "SIM_UNAVAILABLE"
    /** Sending is turned off for the target SIM in the dashboard (`config.sims`). */
    const val SIM_DISABLED = dev.simline.app.link.SIM_DISABLED
    /**
     * After a restart the radio no longer holds the sent callback for a part (the app was
     * force-stopped, or died between persisting and handing the text to the radio).
     * The outcome cannot be known, so the message is failed and never re-sent by the device.
     */
    const val RADIO_RESULT_LOST = "RADIO_RESULT_LOST"
    /** The radio never reported a sent result within [SmsEngine.SENT_RESULT_TIMEOUT_MS]. */
    const val RADIO_RESULT_TIMEOUT = "RADIO_RESULT_TIMEOUT"
    const val DELIVERY_FAILED = "DELIVERY_FAILED"
    /** Prefix for exceptions thrown by SmsManager, e.g. `RADIO_EXCEPTION_IllegalArgumentException`. */
    const val RADIO_EXCEPTION_PREFIX = "RADIO_EXCEPTION_"
}

/**
 * Where an outbound message is on the phone. Every transition is persisted before it has
 * any effect outside the process (an `ack`, a `status`, or a hand-off to the radio).
 *
 * ```
 * QUEUED ──► RADIO ──► SENT ──► DONE(delivered)
 *   │          │         └────► DONE(failed) / DONE(sent, delivery reports never came)
 *   └──────────┴──────────────► DONE(failed: expired, cancelled, radio error, …)
 * ```
 */
@Serializable
enum class OutboundPhase {
    /** Persisted and acked; waiting for its turn (rate limit) or its SIM. */
    QUEUED,
    /** Handed to the radio; waiting for a sent result for every part. */
    RADIO,
    /** Every part left the radio (`sent` reported); waiting for delivery reports. */
    SENT,
    /** Final. Kept as a tombstone so re-dispatched frames are deduplicated. */
    DONE,
}

@Serializable
data class OutboundMessage(
    val id: String,
    val to: String,
    /** Cleared once handed to the radio: the phone does not keep message content it no longer needs. */
    val body: String,
    val simSlot: Int? = null,
    val attempt: Int,
    val expiresAtMs: Long,
    /** Arrival order; the queue is FIFO per SIM. */
    val seq: Long,
    val acceptedAtMs: Long,
    val phase: OutboundPhase = OutboundPhase.QUEUED,
    val parts: Int = 0,
    val sentParts: Set<Int> = emptySet(),
    val deliveredParts: Set<Int> = emptySet(),
    val subscriptionId: Int? = null,
    val radioAtMs: Long? = null,
    val finishedAtMs: Long? = null,
    /** Last state reported for a DONE message: "delivered", "failed" or "sent". */
    val finalState: String? = null,
    val errorCode: String? = null,
)

/**
 * A status frame waiting to reach the server. The protocol has no status ack, so a frame
 * handed to the socket is kept for [SmsEngine.RESEND_WINDOW_MS] and re-sent after a
 * reconnect (the server ignores duplicates by id + attempt + state).
 */
@Serializable
data class PendingStatus(val frame: DeviceFrame.Status, val handedOffAtMs: Long? = null)

/** Everything the SMS engine must not lose on process death. Stored as one JSON document. */
@Serializable
data class SmsState(
    val sendRatePerMinute: Int = DEFAULT_SEND_RATE_PER_MINUTE,
    val nextSeq: Long = 0,
    val outbound: Map<String, OutboundMessage> = emptyMap(),
    val statusOutbox: List<PendingStatus> = emptyList(),
    val inbound: List<DeviceFrame.Inbound> = emptyList(),
    /** Hand-off times per SIM rate key within the last minute. */
    val sendLog: Map<String, List<Long>> = emptyMap(),
    /**
     * The Home "Sending enabled" switch, off. New `send` frames are still accepted, persisted
     * and acked, but nothing is handed to the radio until sending is resumed.
     */
    val sendingPaused: Boolean = false,
) {
    /** Messages the phone still has to hand to the radio or hear back about. */
    val queueDepth: Int
        get() = outbound.values.count { it.phase == OutboundPhase.QUEUED || it.phase == OutboundPhase.RADIO }
}
