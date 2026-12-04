package dev.simline.app.update

import android.content.Context
import androidx.core.content.edit
import dev.simline.app.AppVariant
import dev.simline.app.link.ServerFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where this build updates when the server names no page: [AppVariant.UPDATE_URL]. */
const val DEFAULT_UPDATE_URL = AppVariant.UPDATE_URL

/** The APK download page ([AppVariant.APK_PAGE_URL]). */
const val APK_PAGE_URL = AppVariant.APK_PAGE_URL

/** 203 → "0.2.3" (versionCode = major * 10000 + minor * 100 + patch). */
fun versionNameOf(code: Int): String = "${code / 10_000}.${code / 100 % 100}.${code % 100}"

/**
 * The server refused this app version: `updateRequired`, close 4003 or HTTP 426.
 * Persisted, so the app doesn't reconnect after a restart until it is updated.
 *
 * @param refusedVersionCode the app version that was refused; an update (or any other version)
 *   clears it on the next start.
 */
@Serializable
data class UpdateRequirement(
    val minVersionCode: Int,
    val latestVersionCode: Int? = null,
    val updateUrl: String = DEFAULT_UPDATE_URL,
    val fallbackUrl: String? = APK_PAGE_URL,
    val message: String? = null,
    val refusedVersionCode: Int,
)

/** A newer version the server wants this one to offer (`config.latestVersionCode`). */
data class UpdateOffer(val latestVersionCode: Int, val updateUrl: String)

/** Where the requirement is kept. */
interface UpdateStore {
    fun load(): String?
    fun save(value: String?)
    fun dismissedOffer(): Int
    fun setDismissedOffer(versionCode: Int)
}

/**
 * Update prompts. [required] drives the blocking "Update required" screen and keeps
 * the link from reconnecting; [offer] drives the dismissible "Update available" banner. Pure
 * (no Android types beyond [UpdateStore]), so it is unit-tested.
 */
class AppUpdates(private val store: UpdateStore, private val currentVersionCode: Int) {

    private val requiredFlow = MutableStateFlow(loadRequirement())
    val required: StateFlow<UpdateRequirement?> = requiredFlow

    private val offerFlow = MutableStateFlow<UpdateOffer?>(null)
    /** The banner to show: newer than this app and not dismissed for that version. Null = none. */
    val offer: StateFlow<UpdateOffer?> = offerFlow

    private var latestOffer: UpdateOffer? = null

    private fun loadRequirement(): UpdateRequirement? {
        val stored = store.load()?.let { runCatching { json.decodeFromString(UpdateRequirement.serializer(), it) }.getOrNull() }
        // Updated (or reinstalled another version) since: try again.
        if (stored == null || stored.refusedVersionCode != currentVersionCode) {
            if (store.load() != null) store.save(null)
            return null
        }
        return stored
    }

    /** `updateRequired` from the server; null when only close 4003 / HTTP 426 said so. */
    fun onUpdateRequired(frame: ServerFrame.UpdateRequired?) {
        val previous = requiredFlow.value
        val requirement = if (frame != null) {
            UpdateRequirement(
                minVersionCode = frame.minVersionCode,
                latestVersionCode = frame.latestVersionCode,
                updateUrl = frame.updateUrl,
                fallbackUrl = frame.fallbackUrl,
                message = frame.message,
                refusedVersionCode = currentVersionCode,
            )
        } else {
            previous ?: UpdateRequirement(minVersionCode = currentVersionCode + 1, refusedVersionCode = currentVersionCode)
        }
        store.save(json.encodeToString(UpdateRequirement.serializer(), requirement))
        requiredFlow.value = requirement
    }

    /** Every `config`: the soft prompt is there or not (absent = no prompt). */
    fun onConfig(config: ServerFrame.Config) {
        val latest = config.latestVersionCode
        latestOffer = if (latest != null && latest > currentVersionCode) {
            UpdateOffer(latest, config.updateUrl ?: DEFAULT_UPDATE_URL)
        } else {
            null
        }
        publishOffer()
    }

    /** "Check again" on the blocking screen: forget the refusal so the link connects once more. */
    fun clearRequirement() {
        store.save(null)
        requiredFlow.value = null
    }

    /** The banner's close button: hidden until an even newer version is offered. */
    fun dismissOffer() {
        latestOffer?.let { store.setDismissedOffer(it.latestVersionCode) }
        publishOffer()
    }

    private fun publishOffer() {
        offerFlow.value = latestOffer?.takeIf { it.latestVersionCode != store.dismissedOffer() }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun create(context: Context, currentVersionCode: Int): AppUpdates {
            val prefs = context.getSharedPreferences("simline_updates", Context.MODE_PRIVATE)
            val store = object : UpdateStore {
                override fun load(): String? = prefs.getString(KEY_REQUIRED, null)
                override fun save(value: String?) = prefs.edit { if (value == null) remove(KEY_REQUIRED) else putString(KEY_REQUIRED, value) }
                override fun dismissedOffer(): Int = prefs.getInt(KEY_DISMISSED, 0)
                override fun setDismissedOffer(versionCode: Int) = prefs.edit { putInt(KEY_DISMISSED, versionCode) }
            }
            return AppUpdates(store, currentVersionCode)
        }

        private const val KEY_REQUIRED = "update_required"
        private const val KEY_DISMISSED = "dismissed_offer"
    }
}
