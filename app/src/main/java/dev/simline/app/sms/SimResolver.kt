package dev.simline.app.sms

import android.content.Context
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import dev.simline.app.link.Sim
import dev.simline.app.link.SimConfig

/** Which SIM a send goes out on. `subscriptionId == null` means "SmsManager's default". */
data class SimTarget(val slot: Int?, val subscriptionId: Int?) {
    /** Rate limits are per SIM. */
    val rateKey: String get() = slot?.let { "slot:$it" } ?: "default"
}

interface SimResolver {
    /** null when the requested slot cannot be used: the send fails with SIM_UNAVAILABLE. */
    fun resolve(simSlot: Int?): SimTarget?
    /** The `sims` list for the `hello` frame. */
    fun sims(): List<Sim>
    fun slotForSubscription(subscriptionId: Int): Int?
    /** Dashboard settings from `config.sims` (the server's protocol, "Multi-SIM"). */
    fun applyConfig(sims: List<SimConfig>) {}
    /** Sending is turned off for this SIM in the dashboard: the send fails with SIM_DISABLED. */
    fun isSendingDisabled(target: SimTarget): Boolean = false
}

/**
 * Raw telephony facts. Every call here works WITHOUT `READ_PHONE_STATE` (Play policy: the app
 * holds only SEND_SMS / RECEIVE_SMS). In particular we never call
 * `getActiveSubscriptionInfoList()`; slot ↔ subscription mapping uses the static
 * `SubscriptionManager.getSubscriptionId(slot)` (API 34) / `getSubscriptionIds(slot)` (API 29)
 * and `getSlotIndex(subId)` (API 29), which need no permission.
 */
interface TelephonyFacts {
    val sdkInt: Int
    fun modemCount(): Int
    /** null below API 29 (no permission-free mapping) or when the slot has no subscription. */
    fun subscriptionIdForSlot(slot: Int): Int?
    fun slotForSubscription(subscriptionId: Int): Int?
    /** null when there is no default SMS subscription (e.g. "ask every time"). */
    fun defaultSmsSubscriptionId(): Int?
    fun isSimReady(slot: Int): Boolean
    fun carrierName(subscriptionId: Int?): String
}

class TelephonySimResolver(
    private val t: TelephonyFacts,
    private val settings: SimSettings? = null,
) : SimResolver {

    private val slotCount: Int get() = t.modemCount().coerceIn(1, MAX_SLOTS)
    private val canMapSlots: Boolean get() = t.sdkInt >= Build.VERSION_CODES.Q

    override fun resolve(simSlot: Int?): SimTarget? {
        if (simSlot == null) return resolveDefault()
        if (simSlot !in 0 until slotCount || !t.isSimReady(simSlot)) return null
        if (canMapSlots) {
            val sub = t.subscriptionIdForSlot(simSlot) ?: return null
            return SimTarget(simSlot, sub)
        }
        // Android 8–9: a single-SIM phone's only slot is the default; other slots cannot be
        // addressed without READ_PHONE_STATE, so they fail instead of going out on the wrong SIM.
        return if (slotCount == 1 && simSlot == 0) SimTarget(0, null) else null
    }

    private fun resolveDefault(): SimTarget {
        val sub = t.defaultSmsSubscriptionId()
        if (sub != null) return SimTarget(t.slotForSubscription(sub), sub)
        if (canMapSlots) {
            // No default SMS SIM ("ask every time"): use the lowest ready slot rather than
            // letting the system show a SIM picker nobody will answer.
            for (slot in 0 until slotCount) {
                if (!t.isSimReady(slot)) continue
                val s = t.subscriptionIdForSlot(slot) ?: continue
                return SimTarget(slot, s)
            }
        }
        return SimTarget(if (slotCount == 1) 0 else null, null)
    }

    override fun sims(): List<Sim> {
        val defaultSub = t.defaultSmsSubscriptionId()
        if (canMapSlots) {
            val sims = (0 until slotCount).mapNotNull { slot ->
                if (!t.isSimReady(slot)) return@mapNotNull null
                val sub = t.subscriptionIdForSlot(slot) ?: return@mapNotNull null
                Sim(slot = slot, carrier = t.carrierName(sub), isDefault = sub == defaultSub, subscriptionId = sub)
            }
            // One SIM is the default by definition, even if no default is configured.
            return if (sims.size == 1 && !sims[0].isDefault) listOf(sims[0].copy(isDefault = true)) else sims
        }
        // Android 8–9: only the default SIM can be addressed (simSlot omitted).
        val readySlot = (0 until slotCount).firstOrNull { t.isSimReady(it) } ?: return emptyList()
        return listOf(Sim(slot = readySlot, carrier = t.carrierName(defaultSub), isDefault = true))
    }

    override fun slotForSubscription(subscriptionId: Int): Int? = t.slotForSubscription(subscriptionId)

    override fun applyConfig(sims: List<SimConfig>) {
        settings?.apply(sims)
    }

    override fun isSendingDisabled(target: SimTarget): Boolean {
        val s = settings ?: return false
        // Android 8–9 (and "default SIM" sends on a phone with an unknown slot): the SIM that
        // goes out is the one `hello` reported as default.
        val slot = target.slot ?: sims().firstOrNull { it.isDefault }?.slot
        return s.isSendingDisabled(slot)
    }

    /** Can this phone address each SIM by slot? False on Android 8–9 with more than one slot. */
    val canChooseSim: Boolean get() = canMapSlots || slotCount == 1

    companion object {
        /** the server's src/protocol `SimSlot` is 0..7. */
        const val MAX_SLOTS = 8
    }
}

class AndroidTelephonyFacts(context: Context) : TelephonyFacts {
    private val tm = context.getSystemService(TelephonyManager::class.java)
    private val sm = context.getSystemService(SubscriptionManager::class.java)

    // Guards below read Build.VERSION.SDK_INT directly so Android lint can see the API checks.
    override val sdkInt: Int = Build.VERSION.SDK_INT

    override fun modemCount(): Int = safe(1) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tm.activeModemCount else @Suppress("DEPRECATION") tm.phoneCount
    }

    override fun subscriptionIdForSlot(slot: Int): Int? = safe(null) {
        val id = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> SubscriptionManager.getSubscriptionId(slot)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> @Suppress("DEPRECATION") sm?.getSubscriptionIds(slot)?.firstOrNull()
            else -> null
        }
        id?.takeIf { isValid(it) }
    }

    override fun slotForSubscription(subscriptionId: Int): Int? = safe(null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@safe null
        SubscriptionManager.getSlotIndex(subscriptionId).takeIf { it in 0 until TelephonySimResolver.MAX_SLOTS }
    }

    override fun defaultSmsSubscriptionId(): Int? = safe(null) {
        SubscriptionManager.getDefaultSmsSubscriptionId().takeIf { isValid(it) }
    }

    override fun isSimReady(slot: Int): Boolean = safe(false) {
        tm.getSimState(slot) == TelephonyManager.SIM_STATE_READY
    }

    override fun carrierName(subscriptionId: Int?): String = safe("") {
        val scoped = subscriptionId?.let { tm.createForSubscriptionId(it) } ?: tm
        scoped.simOperatorName.orEmpty().ifEmpty { scoped.networkOperatorName.orEmpty() }
    }

    // INVALID_SUBSCRIPTION_ID is -1; DEFAULT_SUBSCRIPTION_ID is Int.MAX_VALUE.
    private fun isValid(id: Int) = id >= 0 && id != Int.MAX_VALUE

    // Some OEM builds throw SecurityException even for permission-free calls; degrade instead.
    private inline fun <T> safe(fallback: T, block: () -> T): T =
        try { block() } catch (e: RuntimeException) { fallback }
}
