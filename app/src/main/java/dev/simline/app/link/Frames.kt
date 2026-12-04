package dev.simline.app.link

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonClassDiscriminator

/**
 * Kotlin mirror of the server's src/protocol (the server's protocol). Field names and `type` values must
 * match the TypeScript schemas exactly; the server rejects anything else.
 */
const val PROTOCOL_VERSION = 1

@OptIn(ExperimentalSerializationApi::class)
val ProtocolJson = Json {
    classDiscriminator = "type"
    ignoreUnknownKeys = true // newer servers may add optional fields
    explicitNulls = false
}

// ── Server → device ───────────────────────────────────────────────────────────

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("type")
sealed interface ServerFrame {
    @Serializable @SerialName("send")
    data class Send(
        val id: String,
        val to: String,
        val body: String,
        val simSlot: Int? = null,
        val attempt: Int,
        val expiresAt: String,
        /** null = SMS. Only Simline for Mac is ever sent "imessage" / "sms_or_imessage". */
        val channel: String? = null,
    ) : ServerFrame

    @Serializable @SerialName("cancel")
    data class Cancel(val id: String) : ServerFrame

    @Serializable @SerialName("inboundAck")
    data class InboundAck(val localId: String) : ServerFrame

    /**
     * `sims` / `inboundFilters` are null when the server did not send them (older server, or
     * never set): keep the last ones.
     * [latestVersionCode] / [updateUrl]: a newer app is out and the server wants
     * this version to offer it ("Update available"). Null = no prompt.
     */
    @Serializable @SerialName("config")
    data class Config(
        val sendRatePerMinute: Int,
        val heartbeatSeconds: Int,
        val sims: List<SimConfig>? = null,
        val inboundFilters: InboundFilters? = null,
        val latestVersionCode: Int? = null,
        val updateUrl: String? = null,
    ) : ServerFrame

    @Serializable @SerialName("ping")
    data class Ping(val t: Long) : ServerFrame

    /**
     * This app is below the server's minimum supported version. The server closes
     * the socket right after with [CLOSE_UPDATE_REQUIRED]; the app stops reconnecting and asks
     * the user to update. [updateUrl] is the Play listing, [fallbackUrl] the APK page.
     */
    @Serializable @SerialName("updateRequired")
    data class UpdateRequired(
        val minVersionCode: Int,
        val latestVersionCode: Int,
        val updateUrl: String,
        val fallbackUrl: String? = null,
        val message: String? = null,
    ) : ServerFrame
}

/** WebSocket close code after `updateRequired` (the app is too old). */
const val CLOSE_UPDATE_REQUIRED = 4003

/** HTTP status of a connect the server turns away while this version is refused. */
const val HTTP_UPDATE_REQUIRED = 426

/** Upgrade-request header with the app's version code, so an updated app isn't throttled. */
const val APP_VERSION_HEADER = "Simline-App-Version"

/** Dashboard settings for the SIM in [slot] (`config.sims`). The number is user-entered there. */
@Serializable
data class SimConfig(
    val slot: Int,
    val label: String? = null,
    val phoneNumber: String? = null,
    val sendingEnabled: Boolean,
    val isDefaultSender: Boolean,
)

/**
 * Which incoming texts this phone forwards (`config.inboundFilters`). Applied by
 * `filters/InboundFilter` before a text is stored, so a text they stop never leaves the phone.
 * [simSlots] null = every SIM. [updatedAt]: epoch ms on the server's clock, 0 = never set.
 */
@Serializable
data class InboundFilters(
    val simSlots: List<Int>? = null,
    val blockOneTimeCodes: Boolean = false,
    val rules: List<InboundFilterRule> = emptyList(),
    val updatedAt: Long = 0,
) {
    companion object {
        val NONE = InboundFilters()
        const val MAX_RULES = 50
        const val MAX_VALUE_LENGTH = 64
    }
}

/**
 * [action]: "block" | "allow". [match]: "sender" (the whole sender, number formatting and case
 * ignored), "senderPrefix" (the sender starts with it), "keyword" (the text contains it).
 */
@Serializable
data class InboundFilterRule(val id: String, val action: String, val match: String, val value: String) {
    companion object {
        const val BLOCK = "block"
        const val ALLOW = "allow"
        const val SENDER = "sender"
        const val SENDER_PREFIX = "senderPrefix"
        const val KEYWORD = "keyword"
    }
}

/** `status.errorCode` for a `send` to a SIM whose sending is turned off in the dashboard. */
const val SIM_DISABLED = "SIM_DISABLED"

// ── Device → server ───────────────────────────────────────────────────────────

@Serializable
data class Battery(val level: Int, val charging: Boolean)

/**
 * [subscriptionId]: Android's id for the card in this slot (API 29+, read without any
 * permission). Lets the server recognise a SIM that is swapped out and back in.
 */
@Serializable
data class Sim(val slot: Int, val carrier: String, val isDefault: Boolean, val subscriptionId: Int? = null)

/**
 * `hello.capabilities`: what the device can do. Simline for Mac (an iPhone through the Mac) has
 * no delivery reports, so for it `sent` is final. [channels]: "sms", "imessage".
 */
@Serializable
data class Capabilities(val deliveryReports: Boolean, val channels: List<String>) {
    companion object {
        /** What the server assumes when `hello` has no capabilities (every Android phone). */
        val ANDROID = Capabilities(deliveryReports = true, channels = listOf(CHANNEL_SMS))
    }
}

/** Channel names (`send.channel`, `inbound.channel`, `capabilities.channels`). */
const val CHANNEL_SMS = "sms"
const val CHANNEL_IMESSAGE = "imessage"
const val CHANNEL_SMS_OR_IMESSAGE = "sms_or_imessage"

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("type")
sealed interface DeviceFrame {
    @Serializable @SerialName("hello")
    data class Hello(
        // Always on the wire: kotlinx skips default values, and builds up to 0.2.1 omitted it.
        @EncodeDefault val protocolVersion: Int = PROTOCOL_VERSION,
        val appVersionCode: Int,
        val sims: List<Sim>,
        val battery: Battery,
        val network: String,
        /** null = "android" (the server's default). The Android app leaves it out. */
        val platform: String? = null,
        /** null = [Capabilities.ANDROID] (the server's default). The Android app leaves it out. */
        val capabilities: Capabilities? = null,
        /**
         * This app answers FCM check-ins (`{ "type": "checkin" }`). Always sent, so
         * the server only sends check-ins to builds that handle them (0.2.2+).
         */
        @EncodeDefault val checkins: Boolean = true,
    ) : DeviceFrame

    @Serializable @SerialName("ack")
    data class Ack(val id: String) : DeviceFrame

    @Serializable @SerialName("status")
    data class Status(
        val id: String,
        val attempt: Int,
        val state: String, // "sent" | "delivered" | "failed"
        val parts: Int,
        val errorCode: String? = null,
        val at: String,
    ) : DeviceFrame

    @Serializable @SerialName("inbound")
    data class Inbound(
        val localId: String,
        val from: String,
        val body: String,
        val simSlot: Int? = null,
        val receivedAt: String,
        /** null = SMS. */
        val channel: String? = null,
    ) : DeviceFrame

    @Serializable @SerialName("heartbeat")
    data class Heartbeat(val battery: Battery, val queueDepth: Int, val signal: Int) : DeviceFrame

    @Serializable @SerialName("pong")
    data class Pong(val t: Long) : DeviceFrame
}

fun DeviceFrame.encode(): String = ProtocolJson.encodeToString(DeviceFrame.serializer(), this)

fun decodeServerFrame(text: String): ServerFrame = ProtocolJson.decodeFromString(ServerFrame.serializer(), text)
