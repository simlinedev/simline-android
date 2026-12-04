package dev.simline.app.ui.health

import android.Manifest
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.simline.app.R
import dev.simline.app.ui.DeviceFacts

enum class HealthCheck { SmsPermissions, Notifications, BackgroundRestricted, Battery, DefaultSmsSim, PushWake }

data class HealthItem(
    val check: HealthCheck,
    val ok: Boolean,
    @StringRes val title: Int,
    @StringRes val detail: Int,
    /** False when the app can't help (e.g. no SIM, or push not built yet). */
    val fixable: Boolean,
)

enum class Oem { Samsung, Xiaomi, Transsion, Other;

    /** One-line hint under the checklist, for makers without a step-by-step [OemGuide]. */
    @get:StringRes val hint: Int?
        get() = when (this) {
            Samsung -> R.string.health_hint_samsung
            Xiaomi -> R.string.health_hint_xiaomi
            Transsion, Other -> null
        }

    companion object {
        /** Transsion Holdings brands (HiOS / XOS / itel OS). */
        private val TRANSSION = setOf("tecno", "infinix", "itel")

        /** From `Build.MANUFACTURER`, compared case-insensitively ("TECNO", "Infinix", "itel"). */
        fun of(manufacturer: String): Oem {
            val m = manufacturer.trim().lowercase()
            return when {
                m == "samsung" -> Samsung
                m in setOf("xiaomi", "redmi", "poco") -> Xiaomi
                // Some builds report e.g. "INFINIX MOBILITY LIMITED".
                TRANSSION.any { m == it || m.startsWith("$it ") } -> Transsion
                else -> Other
            }
        }
    }
}

/** A settings screen a guide step can open. */
enum class GuideAction { BatteryOptimisation, AutoStart }

data class GuideStep(@StringRes val text: Int, val action: GuideAction? = null)

/**
 * Step-by-step "keep Simline running" instructions for one phone maker. Data, so more makers
 * (Xiaomi, Samsung, Oppo, Vivo…) can be added in [OemGuides] without touching the screen.
 */
data class OemGuide(
    @StringRes val title: Int,
    @StringRes val intro: Int,
    val steps: List<GuideStep>,
    /** e.g. "menu names vary by HiOS version". */
    @StringRes val note: Int? = null,
    /** Home banner text when Android keeps stopping Simline on this maker's phones. */
    @StringRes val bannerBody: Int,
)

object OemGuides {
    val TRANSSION = OemGuide(
        title = R.string.guide_transsion_title,
        intro = R.string.guide_transsion_intro,
        steps = listOf(
            GuideStep(R.string.guide_transsion_step_battery, GuideAction.BatteryOptimisation),
            GuideStep(R.string.guide_transsion_step_autostart, GuideAction.AutoStart),
            GuideStep(R.string.guide_transsion_step_lock),
            GuideStep(R.string.guide_transsion_step_cleaner),
        ),
        note = R.string.guide_transsion_note,
        bannerBody = R.string.home_reliability_transsion_body,
    )

    fun of(oem: Oem): OemGuide? = when (oem) {
        Oem.Transsion -> TRANSSION
        Oem.Samsung, Oem.Xiaomi, Oem.Other -> null
    }
}

/**
 * Makers' own auto-start / app-launch screens, tried in order. They are not public API and
 * move between OS versions, so each is resolved through PackageManager before it is opened,
 * with the app's details page as the fallback (see [SettingsIntents.autoStart]).
 */
object AutoStartScreens {
    data class Screen(val pkg: String, val cls: String)

    /** Transsion's Phone Master (HiOS / XOS): auto-start management, then the app itself. */
    private val TRANSSION = listOf(
        Screen("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
        Screen("com.transsion.phonemaster", "com.cyin.himgr.widget.activity.MainActivity"),
    )

    fun candidates(oem: Oem): List<Screen> = when (oem) {
        Oem.Transsion -> TRANSSION
        Oem.Samsung, Oem.Xiaomi, Oem.Other -> emptyList()
    }

    /** The first candidate that [resolves], or null (then open the app's details page). */
    fun pick(oem: Oem, resolves: (Screen) -> Boolean): Screen? = candidates(oem).firstOrNull { runCatching { resolves(it) }.getOrDefault(false) }
}

/** Pure: turns observed facts into checklist rows (unit-tested). */
fun healthItems(
    smsGranted: Boolean,
    notificationsEnabled: Boolean,
    ignoringBatteryOptimisations: Boolean,
    facts: DeviceFacts,
    pushWakeAvailable: Boolean,
    /** ActivityManager.isBackgroundRestricted: the user (or the OS) limited Simline in the background. */
    backgroundRestricted: Boolean = false,
): List<HealthItem> = listOfNotNull(
    HealthItem(
        HealthCheck.SmsPermissions, smsGranted, R.string.health_sms_title,
        if (smsGranted) R.string.health_sms_ok else R.string.health_sms_missing, fixable = true,
    ),
    HealthItem(
        HealthCheck.Notifications, notificationsEnabled, R.string.health_notifications_title,
        if (notificationsEnabled) R.string.health_notifications_ok else R.string.health_notifications_missing, fixable = true,
    ),
    // Only listed when it applies: most phones never restrict a foreground-service app.
    if (backgroundRestricted) {
        HealthItem(
            HealthCheck.BackgroundRestricted, false, R.string.health_background_title,
            R.string.health_background_restricted, fixable = true,
        )
    } else {
        null
    },
    HealthItem(
        HealthCheck.Battery, ignoringBatteryOptimisations, R.string.health_battery_title,
        if (ignoringBatteryOptimisations) R.string.health_battery_ok else R.string.health_battery_missing, fixable = true,
    ),
    HealthItem(
        HealthCheck.DefaultSmsSim, facts.hasDefaultSmsSim, R.string.health_sim_title,
        when {
            !facts.simReady -> R.string.health_sim_none
            facts.hasDefaultSmsSim -> R.string.health_sim_ok
            else -> R.string.health_sim_ask
        },
        fixable = facts.simReady,
    ),
    HealthItem(
        HealthCheck.PushWake, pushWakeAvailable, R.string.health_push_title,
        if (pushWakeAvailable) R.string.health_push_ok else R.string.health_push_missing,
        fixable = false,
    ),
)

/** Reads the live state of every check. No extra permissions needed. */
fun readHealth(context: Context, pushWakeAvailable: Boolean = false): List<HealthItem> {
    val sms = listOf(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS).all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    val power = context.getSystemService(PowerManager::class.java)
    val restricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        context.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true
    return healthItems(
        smsGranted = sms,
        notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled(),
        ignoringBatteryOptimisations = power?.isIgnoringBatteryOptimizations(context.packageName) == true,
        facts = DeviceFacts.read(context),
        pushWakeAvailable = pushWakeAvailable,
        backgroundRestricted = restricted,
    )
}

/**
 * Settings screens the Fix buttons open. Battery opens the app's own details page first (its
 * Battery entry is on every phone we've seen), with the optimisation list
 * (ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) as the fallback: on HiOS that list opens filtered
 * to "Not optimised", so Simline wasn't visible. Never ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
 * which needs a policy-sensitive permission on Play.
 */
object SettingsIntents {
    fun batteryOptimisation(): Intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    fun appNotifications(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    fun simSettings(): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Intent("android.settings.MANAGE_ALL_SIM_PROFILES_SETTINGS")
        } else {
            Intent(Settings.ACTION_WIRELESS_SETTINGS)
        }

    fun appDetails(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    /**
     * The maker's auto-start screen if one resolves on this phone (Transsion's Phone Master),
     * else the app's details page. Only packages listed in the manifest's `<queries>` are
     * visible to the lookup on Android 11+; no permission is involved.
     */
    fun autoStart(context: Context, oem: Oem): Intent {
        val screen = AutoStartScreens.pick(oem) { s ->
            context.packageManager.resolveActivity(Intent().setComponent(ComponentName(s.pkg, s.cls)), 0) != null
        }
        return screen?.let { Intent().setComponent(ComponentName(it.pkg, it.cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            ?: appDetails(context)
    }

    /**
     * Starts [intent], falling back to [fallback] if the OEM removed the screen or doesn't let
     * other apps open it (not exported: SecurityException).
     */
    fun open(context: Context, intent: Intent, fallback: Intent = Intent(Settings.ACTION_SETTINGS)) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try { context.startActivity(fallback) } catch (_: Exception) { }
        } catch (_: SecurityException) {
            try { context.startActivity(fallback) } catch (_: Exception) { }
        }
    }
}
