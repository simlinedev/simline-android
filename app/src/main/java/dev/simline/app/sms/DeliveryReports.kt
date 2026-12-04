package dev.simline.app.sms

sealed interface DeliveryOutcome {
    /** The recipient's handset has the part. */
    data object Complete : DeliveryOutcome
    /** The network is still trying, or the report says nothing final. Wait for another one. */
    data object Pending : DeliveryOutcome
    /** Permanent failure (carrier rejection, expired at the SMSC, …). */
    data class Failed(val errorCode: String) : DeliveryOutcome
}

/**
 * Decodes `SmsMessage.getStatus()` of a delivery report. Only a definite "delivered" counts
 * (reported carrier rejections as delivered).
 */
object DeliveryReports {
    const val FORMAT_3GPP = "3gpp"
    const val FORMAT_3GPP2 = "3gpp2"

    fun classify(format: String?, status: Int): DeliveryOutcome =
        if (format == FORMAT_3GPP2) classify3gpp2(status) else classify3gpp(status)

    /**
     * 3GPP TS 23.040 §9.2.3.15 TP-Status:
     * 0x00–0x1F transaction completed, 0x20–0x3F temporary error (SC still trying),
     * 0x40–0x5F permanent error, 0x60–0x7F temporary error (SC stopped trying),
     * 0x80+ reserved / SC specific (treated as failure). -1 is `STATUS_NONE` (no status).
     */
    private fun classify3gpp(status: Int): DeliveryOutcome = when {
        status < 0 -> DeliveryOutcome.Pending
        status < 0x20 -> DeliveryOutcome.Complete
        status < 0x40 -> DeliveryOutcome.Pending
        else -> DeliveryOutcome.Failed("TP_STATUS_0x%02X".format(status and 0xFF))
    }

    /**
     * 3GPP2 C.S0015 bearer data: Android's CDMA `SmsMessage.getStatus()` returns
     * `((errorClass << 8) | messageStatus) << 16`, so the class sits in bits 24–31 and the
     * message status in bits 16–23 (shifted to stay clear of GSM TP-Status values).
     */
    private fun classify3gpp2(status: Int): DeliveryOutcome {
        val errorClass = (status ushr 24) and 0xFF
        val messageStatus = (status ushr 16) and 0xFF
        return when (errorClass) {
            CDMA_ERROR_NONE -> when (messageStatus) {
                // "Accepted" by the message center is not "delivered".
                CDMA_STATUS_ACCEPTED -> DeliveryOutcome.Pending
                else -> DeliveryOutcome.Complete
            }
            CDMA_ERROR_TEMPORARY -> DeliveryOutcome.Pending
            // No MSG_STATUS subparameter: the report proves nothing either way.
            CDMA_ERROR_UNDEFINED -> DeliveryOutcome.Pending
            else -> DeliveryOutcome.Failed("CDMA_STATUS_0x%02X%02X".format(errorClass, messageStatus))
        }
    }

    private const val CDMA_ERROR_NONE = 0x00
    private const val CDMA_ERROR_TEMPORARY = 0x02
    private const val CDMA_ERROR_UNDEFINED = 0xFF
    private const val CDMA_STATUS_ACCEPTED = 0x00
}
