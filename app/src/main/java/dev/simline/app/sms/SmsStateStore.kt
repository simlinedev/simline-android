package dev.simline.app.sms

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Durable storage for [SmsState]. [write] returns only after the state is on disk. */
interface SmsStateStore {
    suspend fun read(): SmsState
    suspend fun write(state: SmsState)
}

/**
 * Jetpack DataStore (core, with a kotlinx.serialization JSON serializer). DataStore writes to
 * a temp file, fsyncs and renames, so a crash mid-write leaves the previous state intact.
 */
class DataStoreSmsStateStore(private val dataStore: DataStore<SmsState>) : SmsStateStore {
    override suspend fun read(): SmsState = dataStore.data.first()
    override suspend fun write(state: SmsState) {
        dataStore.updateData { state }
    }

    companion object {
        fun create(
            file: File,
            scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        ): DataStoreSmsStateStore = DataStoreSmsStateStore(
            DataStoreFactory.create(
                serializer = SmsStateSerializer,
                // Unreadable file (should not happen with atomic writes): start empty rather
                // than crash-loop the app and block every future send.
                corruptionHandler = ReplaceFileCorruptionHandler { SmsState() },
                scope = scope,
                produceFile = { file },
            ),
        )

        fun create(context: Context): DataStoreSmsStateStore =
            create(File(context.filesDir, "datastore/sms_state.json"))
    }
}

object SmsStateSerializer : Serializer<SmsState> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    override val defaultValue: SmsState = SmsState()

    override suspend fun readFrom(input: InputStream): SmsState {
        val text = input.readBytes().decodeToString()
        if (text.isBlank()) return defaultValue
        return try {
            json.decodeFromString(SmsState.serializer(), text)
        } catch (e: SerializationException) {
            throw CorruptionException("Unreadable SMS state", e)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Unreadable SMS state", e)
        }
    }

    override suspend fun writeTo(t: SmsState, output: OutputStream) {
        output.write(json.encodeToString(SmsState.serializer(), t).encodeToByteArray())
    }
}
