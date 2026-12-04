package dev.simline.app.sms

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.simline.app.link.ProtocolJson
import dev.simline.app.link.SimConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer

/**
 * The dashboard's per-SIM settings (label, user-entered number, sending on/off, default
 * sender), from the server's `config.sims` (the server's protocol, "Multi-SIM"). Persisted so a send
 * that arrives right after a restart is still checked against them.
 *
 * `null` until the server has sent them: every SIM may send.
 */
class SimSettings(private val prefs: SharedPreferences) {

    private val _sims = MutableStateFlow(load())
    val sims: StateFlow<List<SimConfig>?> = _sims.asStateFlow()

    /** A `config` frame with `sims` replaces the whole list. */
    @Synchronized
    fun apply(sims: List<SimConfig>) {
        val sorted = sims.sortedBy { it.slot }
        if (sorted == _sims.value) return
        prefs.edit(commit = true) { putString(KEY, ProtocolJson.encodeToString(SERIALIZER, sorted)) }
        _sims.value = sorted
    }

    /** Unpaired: the next workspace sends its own settings. */
    @Synchronized
    fun clear() {
        prefs.edit(commit = true) { remove(KEY) }
        _sims.value = null
    }

    fun forSlot(slot: Int): SimConfig? = _sims.value?.firstOrNull { it.slot == slot }

    /** Only an explicit "off" from the dashboard blocks a SIM; unknown slots may send. */
    fun isSendingDisabled(slot: Int?): Boolean = slot != null && forSlot(slot)?.sendingEnabled == false

    fun defaultSender(): SimConfig? = _sims.value?.firstOrNull { it.isDefaultSender }

    private fun load(): List<SimConfig>? =
        prefs.getString(KEY, null)?.let { runCatching { ProtocolJson.decodeFromString(SERIALIZER, it) }.getOrNull() }

    companion object {
        private const val KEY = "sim_config_v1"
        private val SERIALIZER = ListSerializer(SimConfig.serializer())

        fun create(context: Context) = SimSettings(context.getSharedPreferences("simline_sims", Context.MODE_PRIVATE))
    }
}
