package dev.simline.app.link

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.simline.app.SimlineApp

/**
 * Restarts the link after a reboot or an app update, **only if the phone is paired**.
 * Both broadcasts are exempt from Android 12+ background foreground-service start limits,
 * and `remoteMessaging` is not one of the types Android 15 forbids starting from
 * BOOT_COMPLETED.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as SimlineApp
        if (!app.store.isPaired) return
        GatewayService.start(context)
    }
}
