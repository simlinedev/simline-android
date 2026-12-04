package dev.simline.app.sms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager

enum class ReportKind { SENT, DELIVERED }

/** The phone's radio, as the engine sees it. Faked in unit tests. */
interface Radio {
    /** Splits a body into SMS parts (GSM-7 / UCS-2 aware). */
    fun divide(body: String, subscriptionId: Int?): List<String>

    /** Hands every part to the radio with one sent + one delivery callback per part. May throw. */
    fun send(id: String, attempt: Int, to: String, parts: List<String>, subscriptionId: Int?)

    /**
     * Whether the radio still holds the callback for this part, i.e. a result may still arrive.
     * False after a force-stop (Android drops the app's PendingIntents) or if the text never
     * reached the radio.
     */
    fun isAwaitingResult(kind: ReportKind, id: String, attempt: Int, part: Int): Boolean
}

/** [Radio] on top of `SmsManager`. Results arrive in [SmsStatusReceiver]. */
class SmsSender(private val context: Context) : Radio {

    override fun divide(body: String, subscriptionId: Int?): List<String> =
        smsManager(subscriptionId).divideMessage(body) ?: arrayListOf()

    override fun send(id: String, attempt: Int, to: String, parts: List<String>, subscriptionId: Int?) {
        val sentIntents = ArrayList<PendingIntent>(parts.size)
        val deliveryIntents = ArrayList<PendingIntent>(parts.size)
        parts.indices.forEach { part ->
            sentIntents += statusIntent(ReportKind.SENT, id, attempt, part, PendingIntent.FLAG_UPDATE_CURRENT)!!
            deliveryIntents += statusIntent(ReportKind.DELIVERED, id, attempt, part, PendingIntent.FLAG_UPDATE_CURRENT)!!
        }
        smsManager(subscriptionId).sendMultipartTextMessage(to, null, ArrayList(parts), sentIntents, deliveryIntents)
    }

    override fun isAwaitingResult(kind: ReportKind, id: String, attempt: Int, part: Int): Boolean =
        statusIntent(kind, id, attempt, part, PendingIntent.FLAG_NO_CREATE) != null

    private fun smsManager(subscriptionId: Int?): SmsManager = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val base = context.getSystemService(SmsManager::class.java)
            if (subscriptionId != null) base.createForSubscriptionId(subscriptionId) else base
        }
        subscriptionId != null -> @Suppress("DEPRECATION") SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
        else -> @Suppress("DEPRECATION") SmsManager.getDefault()
    }

    private fun statusIntent(kind: ReportKind, id: String, attempt: Int, part: Int, flags: Int): PendingIntent? {
        val action = if (kind == ReportKind.SENT) SmsStatusReceiver.ACTION_SENT else SmsStatusReceiver.ACTION_DELIVERED
        // The data URI makes every (message, attempt, part, kind) a distinct PendingIntent, so
        // two messages can never share one and overwrite each other's extras.
        val intent = Intent(context, SmsStatusReceiver::class.java)
            .setAction(action)
            .setData(Uri.parse("simline-sms://${kind.name.lowercase()}/$id/$attempt/$part"))
            .putExtra(SmsStatusReceiver.EXTRA_ID, id)
            .putExtra(SmsStatusReceiver.EXTRA_ATTEMPT, attempt)
            .putExtra(SmsStatusReceiver.EXTRA_PART, part)
        // Mutable: the telephony stack fills in the result extras (pdu, format, errorCode).
        return PendingIntent.getBroadcast(context, 0, intent, flags or PendingIntent.FLAG_MUTABLE)
    }
}
