package dev.simline.app.ui.state

import android.content.Context
import androidx.core.content.edit

/**
 * UI-owned settings. The Home "Sending enabled" switch is not here: it lives in the SMS
 * engine's persisted state (`SmsState.sendingPaused`) so the queue honours it after a restart.
 */
class UiPrefs private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("simline_ui", Context.MODE_PRIVATE)

    /** Numbers typed into "Send a test message", so they needn't be retyped. */
    var lastTestNumber: String
        get() = prefs.getString(KEY_TEST_NUMBER, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_TEST_NUMBER, value) }

    /**
     * The last SMS permission request came back denied with no dialog (Android won't ask again):
     * one of the signs of "restricted settings" on a sideloaded install.
     */
    var smsDeniedWithoutDialog: Boolean
        get() = prefs.getBoolean(KEY_SMS_DENIED_NO_DIALOG, false)
        set(value) = prefs.edit { putBoolean(KEY_SMS_DENIED_NO_DIALOG, value) }

    companion object {
        private const val KEY_TEST_NUMBER = "last_test_number"
        private const val KEY_SMS_DENIED_NO_DIALOG = "sms_denied_no_dialog"
        @Volatile private var instance: UiPrefs? = null

        fun get(context: Context): UiPrefs =
            instance ?: synchronized(this) {
                instance ?: UiPrefs(context.applicationContext).also { instance = it }
            }
    }
}
