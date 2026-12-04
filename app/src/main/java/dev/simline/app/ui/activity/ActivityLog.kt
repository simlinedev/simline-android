package dev.simline.app.ui.activity

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import dev.simline.app.sms.SmsActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId

@Serializable
enum class ActivityKind {
    Queued, Sending, Sent, Delivered, Failed, Received, Forwarded;

    val outbound: Boolean get() = this != Received && this != Forwarded
}

/**
 * One row of the Home activity list: the latest step of one message. Never holds message
 * text, only what the row and its details show.
 */
@Serializable
data class ActivityItem(
    /** Message id (outbound), `localId` (inbound) or `test-…` for a test message. */
    val id: String,
    val kind: ActivityKind,
    /** The other party's number or sender name. */
    val peer: String,
    val atMillis: Long,
    val simSlot: Int? = null,
    val parts: Int = 0,
    val errorCode: String? = null,
    /** Delivered: hand-off to the radio → last delivery report. */
    val deliveryMs: Long? = null,
    /** Test mode (no SIM): nothing left the phone. */
    val simulated: Boolean = false,
)

/** Today's numbers for the three stat tiles on Home. */
data class TodayCounts(val sent: Int = 0, val received: Int = 0, val queued: Int = 0)

/** What survives a restart: the newest rows and today's counters. */
@Serializable
data class ActivityLogState(
    val items: List<ActivityItem> = emptyList(),
    /** Local date (epoch day) [sent] and [received] belong to. */
    val day: Long = 0,
    val sent: Int = 0,
    val received: Int = 0,
) {
    /** Counters for the local day of [now]; zero once that day is over (local midnight). */
    fun countsAt(now: Long, zone: ZoneId, queued: Int): TodayCounts =
        if (day == epochDay(now, zone)) TodayCounts(sent, received, queued) else TodayCounts(queued = queued)

    /**
     * Adds a row, or replaces the row with the same id and moves it to the top (newest event
     * first), keeping [max] rows. "Sent today" counts a message once, when it first reaches
     * `sent`; "Received" counts each new inbound message once.
     */
    fun record(item: ActivityItem, zone: ZoneId, max: Int = MAX_ITEMS): ActivityLogState {
        val today = epochDay(item.atMillis, zone)
        val base = if (today == day) this else copy(day = today, sent = 0, received = 0)
        val previous = base.items.firstOrNull { it.id == item.id }
        val sentNow = item.kind == ActivityKind.Sent && previous?.kind != ActivityKind.Sent
        val receivedNow = item.kind == ActivityKind.Received && previous == null
        return base.copy(
            items = (listOf(item) + base.items.filterNot { it.id == item.id }).take(max),
            sent = base.sent + if (sentNow) 1 else 0,
            received = base.received + if (receivedNow) 1 else 0,
        )
    }

    companion object {
        const val MAX_ITEMS = 50

        fun epochDay(millis: Long, zone: ZoneId): Long =
            Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()
    }
}

fun SmsActivity.toItem(): ActivityItem = ActivityItem(
    id = id,
    kind = when (kind) {
        SmsActivity.Kind.Queued -> ActivityKind.Queued
        SmsActivity.Kind.Sending -> ActivityKind.Sending
        SmsActivity.Kind.Sent -> ActivityKind.Sent
        SmsActivity.Kind.Delivered -> ActivityKind.Delivered
        SmsActivity.Kind.Failed -> ActivityKind.Failed
        SmsActivity.Kind.Received -> ActivityKind.Received
        SmsActivity.Kind.Forwarded -> ActivityKind.Forwarded
    },
    peer = peer,
    atMillis = atMs,
    simSlot = simSlot,
    parts = parts,
    errorCode = errorCode,
    deliveryMs = deliveryMs,
)

/**
 * The Home feed, persisted in DataStore. Fed by the SMS engine (after each persisted change)
 * and by test messages. Writes are applied one at a time in arrival order.
 */
class ActivityLog(
    private val dataStore: DataStore<ActivityLogState>,
    scope: CoroutineScope,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val pending = Channel<ActivityItem>(Channel.UNLIMITED)

    val state: StateFlow<ActivityLogState> =
        dataStore.data.stateIn(scope, SharingStarted.Eagerly, ActivityLogState())

    init {
        scope.launch {
            for (item in pending) {
                runCatching { dataStore.updateData { it.record(item, zone()) } }
            }
        }
    }

    fun record(item: ActivityItem) {
        pending.trySend(item)
    }

    fun onEngine(events: List<SmsActivity>) = events.forEach { record(it.toItem()) }

    companion object {
        fun create(file: File, scope: CoroutineScope): ActivityLog = ActivityLog(
            DataStoreFactory.create(
                serializer = ActivityLogSerializer,
                // The feed is a convenience: an unreadable file starts empty.
                corruptionHandler = ReplaceFileCorruptionHandler { ActivityLogState() },
                scope = scope,
                produceFile = { file },
            ),
            scope,
        )

        fun create(context: Context, scope: CoroutineScope): ActivityLog =
            create(File(context.filesDir, "datastore/activity.json"), scope)
    }
}

object ActivityLogSerializer : Serializer<ActivityLogState> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    override val defaultValue = ActivityLogState()

    override suspend fun readFrom(input: InputStream): ActivityLogState {
        val text = input.readBytes().decodeToString()
        if (text.isBlank()) return defaultValue
        return try {
            json.decodeFromString(ActivityLogState.serializer(), text)
        } catch (e: SerializationException) {
            throw CorruptionException("Unreadable activity log", e)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Unreadable activity log", e)
        }
    }

    override suspend fun writeTo(t: ActivityLogState, output: OutputStream) {
        output.write(json.encodeToString(ActivityLogState.serializer(), t).encodeToByteArray())
    }
}
