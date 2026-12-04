package dev.simline.app.ui.activity

import androidx.annotation.StringRes
import dev.simline.app.R
import dev.simline.app.sms.SmsErrors
import java.time.Instant
import java.time.ZoneId

/** How long ago an activity row happened, as the row shows it. */
sealed interface RelativeTime {
    data object Now : RelativeTime
    data class MinutesAgo(val minutes: Int) : RelativeTime
    /** Earlier today: show the clock time. */
    data object Today : RelativeTime
    data object Yesterday : RelativeTime
    /** Older: show the date. */
    data object Earlier : RelativeTime

    companion object {
        fun of(at: Long, now: Long, zone: ZoneId): RelativeTime {
            val ago = now - at
            val day = ActivityLogState.epochDay(at, zone)
            val today = ActivityLogState.epochDay(now, zone)
            return when {
                ago < 60_000 -> Now
                ago < 60 * 60_000 -> MinutesAgo((ago / 60_000).toInt())
                day == today -> Today
                day == today - 1 -> Yesterday
                else -> Earlier
            }
        }

        fun localDate(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone)
    }
}

/** Short, human reason for an `errorCode` (shown in the row; the raw code is in the details). */
@StringRes
fun failureReason(errorCode: String?): Int = when {
    errorCode == null -> R.string.activity_error_unknown
    errorCode == "RESULT_ERROR_NO_SERVICE" -> R.string.activity_error_no_service
    errorCode == "RESULT_ERROR_RADIO_OFF" -> R.string.activity_error_radio_off
    errorCode == "RESULT_ERROR_LIMIT_EXCEEDED" -> R.string.activity_error_limit
    errorCode.startsWith("RESULT_ERROR_SHORT_CODE") -> R.string.activity_error_short_code
    errorCode.startsWith("RESULT_ERROR_") -> R.string.activity_error_carrier
    errorCode.startsWith("TP_STATUS_") || errorCode == SmsErrors.DELIVERY_FAILED -> R.string.activity_error_not_delivered
    errorCode == SmsErrors.EXPIRED -> R.string.activity_error_expired
    errorCode == SmsErrors.CANCELLED -> R.string.activity_error_cancelled
    errorCode == SmsErrors.SIM_UNAVAILABLE -> R.string.activity_error_sim
    errorCode == SmsErrors.RADIO_RESULT_LOST -> R.string.activity_error_lost
    errorCode == SmsErrors.RADIO_RESULT_TIMEOUT -> R.string.activity_error_timeout
    errorCode == SmsErrors.BODY_TOO_LONG -> R.string.activity_error_too_long
    errorCode == SmsErrors.EMPTY_BODY -> R.string.activity_error_empty
    errorCode.startsWith(SmsErrors.RADIO_EXCEPTION_PREFIX) -> R.string.activity_error_rejected
    else -> R.string.activity_error_unknown
}
