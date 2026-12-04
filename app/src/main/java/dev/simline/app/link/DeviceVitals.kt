package dev.simline.app.link

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.telephony.TelephonyManager

/** Battery and signal for `heartbeat` frames. Needs no permissions. */
object DeviceVitals {

    fun battery(context: Context): Battery {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else 0
        return Battery(level = percent.coerceIn(0, 100), charging = plugged)
    }

    /** Signal bars 0-4 of the default SIM; 0 when unknown (API < 28, no SIM). */
    fun signal(context: Context): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return 0
        val telephony = context.getSystemService(TelephonyManager::class.java) ?: return 0
        return runCatching { telephony.signalStrength?.level ?: 0 }.getOrDefault(0).coerceIn(0, 4)
    }
}
