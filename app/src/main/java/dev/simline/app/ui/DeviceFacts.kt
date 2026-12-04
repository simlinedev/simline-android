package dev.simline.app.ui

import android.content.Context
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

/**
 * Phone facts the screens show. Everything here is readable without READ_PHONE_STATE or any
 * other extra permission (Play compliance: no new dangerous permissions).
 */
data class DeviceFacts(
    val simReady: Boolean,
    val carrier: String,
    /** Number of SIM slots the modem supports (not the number of inserted SIMs). */
    val slotCount: Int,
    val hasDefaultSmsSim: Boolean,
) {
    /** Test mode: no usable SIM, so sends are simulated. */
    val testMode: Boolean get() = !simReady

    companion object {
        fun read(context: Context): DeviceFacts {
            val tm = context.getSystemService(TelephonyManager::class.java)
            val simReady = tm?.simState == TelephonyManager.SIM_STATE_READY
            val slots = when {
                tm == null -> 0
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> tm.activeModemCount
                else -> @Suppress("DEPRECATION") tm.phoneCount
            }
            val defaultSms = SubscriptionManager.getDefaultSmsSubscriptionId() != SubscriptionManager.INVALID_SUBSCRIPTION_ID
            return DeviceFacts(
                simReady = simReady,
                carrier = tm?.networkOperatorName.orEmpty(),
                slotCount = slots,
                // Single-slot phones always send from their one SIM.
                hasDefaultSmsSim = simReady && (slots <= 1 || defaultSms),
            )
        }
    }
}
