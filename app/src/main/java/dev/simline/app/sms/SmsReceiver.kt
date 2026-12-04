package dev.simline.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import dev.simline.app.SimlineApp
import kotlinx.coroutines.launch

/**
 * New incoming SMS (RECEIVE_SMS). Joins multipart PDUs into one message, records which SIM
 * received it, and persists it in the inbound outbox before the broadcast completes. The
 * outbox re-sends it to Simline until the server acknowledges it.
 * The app never queries the SMS content provider, so it does not need READ_SMS.
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return
        val from = parts.first().displayOriginatingAddress ?: parts.first().originatingAddress ?: return

        val app = context.applicationContext as SimlineApp
        val extras = intent.extras
        val intExtra: (String) -> Int? = { key ->
            @Suppress("DEPRECATION")
            if (extras?.containsKey(key) == true) extras.get(key) as? Int else null
        }
        val frame = InboundMessages.frame(
            from = from,
            bodies = parts.map { it.displayMessageBody },
            timestampMs = parts.first().timestampMillis,
            simSlot = InboundMessages.simSlot(intExtra, app.smsEngine.sims::slotForSubscription),
            subscriptionId = InboundMessages.subscriptionId(intExtra),
        )

        // Keep the process alive until the message is on disk.
        val pending = goAsync()
        app.appScope.launch {
            try {
                app.inboundOutbox.add(frame)
            } finally {
                pending.finish()
            }
        }
    }
}
