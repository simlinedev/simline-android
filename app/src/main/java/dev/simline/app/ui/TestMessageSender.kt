package dev.simline.app.ui

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import dev.simline.app.R
import dev.simline.app.ui.activity.ActivityItem
import dev.simline.app.ui.activity.ActivityKind
import dev.simline.app.ui.activity.ActivityLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * "Send a test message to myself": shows the send feature working. The user types
 * the number (reading the phone's own number would need another permission).
 *
 * Deliberately separate from the workspace send path (`sms/SmsSender`): a test message is
 * not a workspace message, so no status frame goes to the server. Without a SIM the send is
 * simulated and marked as such (test mode).
 */
class TestMessageSender(
    context: Context,
    private val feed: ActivityLog,
    private val scope: CoroutineScope,
) {
    private val app = context.applicationContext

    sealed interface Outcome {
        data object Started : Outcome
        data object Simulated : Outcome
        data object NoPermission : Outcome
    }

    fun send(number: String, simReady: Boolean): Outcome {
        val to = number.trim()
        val id = "test-" + UUID.randomUUID()
        val text = app.getString(R.string.test_message_text)
        fun item(kind: ActivityKind, errorCode: String? = null, simulated: Boolean = false) =
            ActivityItem(id, kind, to, System.currentTimeMillis(), parts = 1, errorCode = errorCode, simulated = simulated)

        if (!simReady) {
            scope.launch {
                feed.record(item(ActivityKind.Sending, simulated = true))
                delay(600)
                feed.record(item(ActivityKind.Sent, simulated = true))
                delay(600)
                feed.record(item(ActivityKind.Delivered, simulated = true))
            }
            return Outcome.Simulated
        }
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return Outcome.NoPermission
        }

        ensureReceiver()
        feed.record(item(ActivityKind.Sending))
        val sms = app.getSystemService(SmsManager::class.java)
        try {
            sms.sendTextMessage(to, null, text, statusIntent(ACTION_SENT, id, to), statusIntent(ACTION_DELIVERED, id, to))
        } catch (e: Exception) {
            feed.record(item(ActivityKind.Failed, errorCode = "RADIO_EXCEPTION_" + e.javaClass.simpleName))
        }
        return Outcome.Started
    }

    private fun statusIntent(action: String, id: String, to: String): PendingIntent {
        val intent = Intent(action).setPackage(app.packageName).putExtra(EXTRA_ID, id).putExtra(EXTRA_TO, to)
        return PendingIntent.getBroadcast(app, (action + id).hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun ensureReceiver() {
        if (registered) return
        synchronized(TestMessageSender::class.java) {
            if (registered) return
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val id = intent.getStringExtra(EXTRA_ID) ?: return
                    val to = intent.getStringExtra(EXTRA_TO).orEmpty()
                    val now = System.currentTimeMillis()
                    val kind = when (intent.action) {
                        ACTION_SENT -> if (resultCode == Activity.RESULT_OK) ActivityKind.Sent else ActivityKind.Failed
                        ACTION_DELIVERED -> ActivityKind.Delivered
                        else -> return
                    }
                    val error = if (kind == ActivityKind.Failed) "RESULT_ERROR_$resultCode" else null
                    val item = ActivityItem(id, kind, to, now, parts = 1, errorCode = error)
                    feed.record(item)
                }
            }
            val filter = IntentFilter().apply { addAction(ACTION_SENT); addAction(ACTION_DELIVERED) }
            ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
        }
    }

    private companion object {
        const val ACTION_SENT = "dev.simline.app.TEST_SMS_SENT"
        const val ACTION_DELIVERED = "dev.simline.app.TEST_SMS_DELIVERED"
        const val EXTRA_ID = "id"
        const val EXTRA_TO = "to"
        @Volatile var registered = false
    }
}
