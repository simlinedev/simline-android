package dev.simline.app.link

import android.content.Context
import androidx.core.content.edit

/**
 * When the server had to wake Simline over FCM because its connection was down: each one
 * means Android stopped or froze the app in the background. Persisted (a short
 * list of epoch-ms times, the last 24 h), so Home can show the reliability banner prominently
 * when it keeps happening. Nothing leaves the phone.
 */
class DropLog(private val read: () -> String?, private val write: (String) -> Unit) {

    @Synchronized
    fun record(now: Long) {
        write((times(now) + now).takeLast(MAX_ENTRIES).joinToString(","))
    }

    /** Drops in the last [WINDOW_MS]. */
    fun count(now: Long): Int = times(now).size

    /** Enough drops that Android is clearly stopping Simline. */
    fun frequent(now: Long): Boolean = count(now) >= FREQUENT

    private fun times(now: Long): List<Long> =
        read().orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.filter { it <= now && now - it < WINDOW_MS }

    companion object {
        const val WINDOW_MS = 24 * 60 * 60 * 1000L
        const val FREQUENT = 3
        private const val MAX_ENTRIES = 20
        private const val PREFS = "simline_reliability"
        private const val KEY = "drops"

        fun of(context: Context): DropLog {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return DropLog(read = { prefs.getString(KEY, null) }, write = { prefs.edit { putString(KEY, it) } })
        }
    }
}
