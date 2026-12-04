package dev.simline.app.sms

import dev.simline.app.link.DeviceFrame
import java.security.MessageDigest
import java.time.Instant

/** Pure helpers for turning an SMS_RECEIVED broadcast into an `inbound` frame. */
object InboundMessages {

    /**
     * Same message → same `localId`, so a re-delivered broadcast is deduplicated instead of
     * reaching the server twice.
     */
    fun localId(from: String, body: String, timestampMs: Long, subscriptionId: Int?): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$from\u0000$timestampMs\u0000${subscriptionId ?: -1}\u0000$body".encodeToByteArray())
        return "in_" + digest.take(16).joinToString("") { "%02x".format(it) }
    }

    /**
     * Which SIM slot received the broadcast. Telephony puts the slot and subscription in the
     * intent extras (names vary across Android versions and OEMs); [slotForSubscription] maps a
     * subscription id to a slot without READ_PHONE_STATE (API 29+).
     */
    fun simSlot(intExtra: (String) -> Int?, slotForSubscription: (Int) -> Int?): Int? {
        for (key in SLOT_EXTRAS) {
            intExtra(key)?.takeIf { it in 0 until TelephonySimResolver.MAX_SLOTS }?.let { return it }
        }
        return subscriptionId(intExtra)?.let(slotForSubscription)
    }

    fun subscriptionId(intExtra: (String) -> Int?): Int? =
        SUBSCRIPTION_EXTRAS.firstNotNullOfOrNull { key -> intExtra(key)?.takeIf { it >= 0 && it != Int.MAX_VALUE } }

    /**
     * Joins the PDUs of one (possibly concatenated) message. Senders may be alphanumeric
     * ("MyBank"), which the protocol allows, so the address is passed through.
     */
    fun frame(
        from: String,
        bodies: List<String?>,
        timestampMs: Long,
        simSlot: Int?,
        subscriptionId: Int?,
    ): DeviceFrame.Inbound {
        val body = bodies.joinToString(separator = "") { it.orEmpty() }
        return DeviceFrame.Inbound(
            localId = localId(from, body, timestampMs, subscriptionId),
            from = from,
            body = body,
            simSlot = simSlot,
            receivedAt = Instant.ofEpochMilli(timestampMs).toString(),
        )
    }

    // SubscriptionManager.EXTRA_SLOT_INDEX (API 30), then legacy PhoneConstants / OEM keys.
    private val SLOT_EXTRAS = listOf("android.telephony.extra.SLOT_INDEX", "slot", "slot_id", "simSlot")
    // SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX (API 26), then the legacy key.
    private val SUBSCRIPTION_EXTRAS = listOf("android.telephony.extra.SUBSCRIPTION_INDEX", "subscription")
}
