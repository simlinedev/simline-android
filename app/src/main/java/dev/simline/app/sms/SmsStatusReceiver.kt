package dev.simline.app.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.telephony.SmsMessage
import dev.simline.app.SimlineApp
import kotlinx.coroutines.launch

/**
 * Receives the per-part sent and delivered PendingIntents created by [SmsSender] and folds them
 * into the persisted message state. Works after a process restart too: the engine loads the
 * message from disk.
 */
class SmsStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val attempt = intent.getIntExtra(EXTRA_ATTEMPT, 1)
        val part = intent.getIntExtra(EXTRA_PART, 0)
        val app = context.applicationContext as SimlineApp
        val engine = app.smsEngine

        val action: suspend () -> Unit = when (intent.action) {
            ACTION_SENT -> {
                val ok = resultCode == Activity.RESULT_OK
                val error = if (ok) null else sentErrorName(resultCode)
                suspend { engine.onSentResult(id, attempt, part, ok, error) }
            }
            ACTION_DELIVERED -> {
                val outcome = deliveryOutcome(intent)
                suspend { engine.onDeliveryReport(id, attempt, part, outcome) }
            }
            else -> return
        }

        val pending = goAsync()
        app.appScope.launch {
            try {
                action()
            } finally {
                pending.finish()
            }
        }
    }

    private fun deliveryOutcome(intent: Intent): DeliveryOutcome {
        val pdu = intent.getByteArrayExtra("pdu") ?: return DeliveryOutcome.Pending
        val format = intent.getStringExtra("format") ?: DeliveryReports.FORMAT_3GPP
        val status = runCatching { SmsMessage.createFromPdu(pdu, format)?.status }.getOrNull()
            ?: return DeliveryOutcome.Pending // an unreadable report proves nothing either way
        return DeliveryReports.classify(format, status)
    }

    private fun sentErrorName(code: Int): String = when (code) {
        SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "RESULT_ERROR_GENERIC_FAILURE"
        SmsManager.RESULT_ERROR_NO_SERVICE -> "RESULT_ERROR_NO_SERVICE"
        SmsManager.RESULT_ERROR_NULL_PDU -> "RESULT_ERROR_NULL_PDU"
        SmsManager.RESULT_ERROR_RADIO_OFF -> "RESULT_ERROR_RADIO_OFF"
        SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> "RESULT_ERROR_LIMIT_EXCEEDED"
        SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED -> "RESULT_ERROR_SHORT_CODE_NOT_ALLOWED"
        SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED -> "RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED"
        else -> "RESULT_ERROR_$code"
    }

    companion object {
        const val ACTION_SENT = "dev.simline.app.SMS_SENT"
        const val ACTION_DELIVERED = "dev.simline.app.SMS_DELIVERED"
        const val EXTRA_ID = "id"
        const val EXTRA_ATTEMPT = "attempt"
        const val EXTRA_PART = "part"
    }
}
