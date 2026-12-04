package dev.simline.app.filters

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.simline.app.link.DeviceFrame
import dev.simline.app.link.InboundFilters
import dev.simline.app.link.ProtocolJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId

/** What the filters screen shows besides the filters themselves. */
data class FilterState(
    val filters: InboundFilters = InboundFilters.NONE,
    /** Edited on this phone and not yet confirmed by the server. */
    val pendingUpload: Boolean = false,
    /** Local date (epoch day) of [blockedCount]. */
    val blockedDay: Long = 0,
    /** Texts not forwarded on [blockedDay]. A count only: nothing about them is kept. */
    val blockedCount: Int = 0,
) {
    fun blockedOn(day: Long): Int = if (day == blockedDay) blockedCount else 0
}

/**
 * The phone's inbound filters, cached so they apply while offline and after a
 * restart, plus the "N texts not forwarded today" counter. The server copy (from
 * `config.inboundFilters`) replaces the local one, except while a local edit waits to be
 * uploaded ([FilterState.pendingUpload]): then the local edit wins and [FilterSync] sends it.
 *
 * [admit] is the gate the inbound outbox calls before it stores a text.
 */
class FilterStore(
    private val prefs: SharedPreferences,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<FilterState> = _state.asStateFlow()

    val filters: InboundFilters get() = _state.value.filters

    /** Told about each text that was not forwarded (the reason only), e.g. for diagnostics. */
    @Volatile var onBlocked: (BlockReason) -> Unit = {}

    /**
     * True if [frame] may be stored and forwarded. A blocked text is counted and dropped here:
     * it is never written to disk and never reaches the link.
     */
    fun admit(frame: DeviceFrame.Inbound): Boolean {
        val decision = InboundFilter.decide(filters, frame.from, frame.body, frame.simSlot)
        if (decision is FilterDecision.Block) {
            recordBlocked()
            runCatching { onBlocked(decision.reason) }
        }
        return decision.forwarded
    }

    /** `config.inboundFilters` from the server. Ignored while a local edit waits to upload. */
    @Synchronized
    fun applyFromServer(filters: InboundFilters) {
        val s = _state.value
        if (s.pendingUpload || s.filters == filters) return
        save(s.copy(filters = filters))
    }

    /** Edited in the app: applies right away, then [FilterSync] uploads it. */
    @Synchronized
    fun edit(filters: InboundFilters) {
        save(_state.value.copy(filters = filters, pendingUpload = true))
    }

    /** The server stored [sent] and answered [stored]. A newer local edit stays pending. */
    @Synchronized
    fun uploaded(sent: InboundFilters, stored: InboundFilters) {
        val s = _state.value
        if (s.filters != sent) return
        save(s.copy(filters = stored, pendingUpload = false))
    }

    /** Unpaired: the next workspace has its own filters. The counter stays (it's this phone's). */
    @Synchronized
    fun clear() {
        save(_state.value.copy(filters = InboundFilters.NONE, pendingUpload = false))
    }

    fun blockedToday(now: Long = clock()): Int = _state.value.blockedOn(epochDay(now))

    @Synchronized
    private fun recordBlocked() {
        val s = _state.value
        val today = epochDay(clock())
        save(s.copy(blockedDay = today, blockedCount = s.blockedOn(today) + 1))
    }

    private fun epochDay(now: Long) = Instant.ofEpochMilli(now).atZone(zone()).toLocalDate().toEpochDay()

    private fun save(s: FilterState) {
        prefs.edit(commit = true) {
            putString(KEY_FILTERS, ProtocolJson.encodeToString(InboundFilters.serializer(), s.filters))
            putBoolean(KEY_PENDING, s.pendingUpload)
            putLong(KEY_BLOCKED_DAY, s.blockedDay)
            putInt(KEY_BLOCKED_COUNT, s.blockedCount)
        }
        _state.value = s
    }

    private fun load(): FilterState = FilterState(
        filters = prefs.getString(KEY_FILTERS, null)
            ?.let { runCatching { ProtocolJson.decodeFromString(InboundFilters.serializer(), it) }.getOrNull() }
            ?: InboundFilters.NONE,
        pendingUpload = prefs.getBoolean(KEY_PENDING, false),
        blockedDay = prefs.getLong(KEY_BLOCKED_DAY, 0),
        blockedCount = prefs.getInt(KEY_BLOCKED_COUNT, 0),
    )

    companion object {
        private const val KEY_FILTERS = "inbound_filters_v1"
        private const val KEY_PENDING = "pending_upload"
        private const val KEY_BLOCKED_DAY = "blocked_day"
        private const val KEY_BLOCKED_COUNT = "blocked_count"

        fun create(context: Context) = FilterStore(context.getSharedPreferences("simline_filters", Context.MODE_PRIVATE))
    }
}
