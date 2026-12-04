package dev.simline.app.catchup

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** The last catch-up run, for the diagnostics summary. */
class CatchUpStatus(private val prefs: SharedPreferences) {

    data class Last(val atMillis: Long, val outcome: String)

    fun record(atMillis: Long, outcome: CatchUp.Outcome) {
        prefs.edit { putLong(KEY_AT, atMillis); putString(KEY_OUTCOME, outcome.name) }
    }

    fun last(): Last? {
        val at = prefs.getLong(KEY_AT, 0)
        val outcome = prefs.getString(KEY_OUTCOME, null) ?: return null
        return if (at > 0) Last(at, outcome) else null
    }

    companion object {
        private const val KEY_AT = "last_at"
        private const val KEY_OUTCOME = "last_outcome"

        fun create(context: Context) = CatchUpStatus(context.getSharedPreferences("simline_catchup", Context.MODE_PRIVATE))
    }
}
