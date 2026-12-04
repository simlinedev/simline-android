package dev.simline.app.ui.health

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process

/** Where this copy of the app came from. Restricted settings never apply to Play installs. */
sealed interface InstallSource {
    data object Play : InstallSource
    /** Another store (Galaxy Store, AppGallery…): installed through the session API. */
    data class Store(val installer: String) : InstallSource
    /** An APK opened from a browser, file manager or chat app ("sideloaded"). */
    data class Sideloaded(val installer: String?) : InstallSource
    /** adb / Android Studio: never restricted. */
    data object Developer : InstallSource

    val label: String get() = when (this) {
        Play -> "Google Play"
        is Store -> "store ($installer)"
        is Sideloaded -> "sideloaded (${installer ?: "unknown installer"})"
        Developer -> "developer install"
    }

    companion object {
        private const val PLAY = "com.android.vending"
        private val PACKAGE_INSTALLERS = setOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller",
        )
        private val DEVELOPER = setOf("com.android.shell", "adb")

        /**
         * From the installing / initiating package names (PackageManager.getInstallSourceInfo
         * on Android 11+). The system package installer handles APKs opened from other apps,
         * so it (or no installer at all) means sideloaded.
         */
        fun of(installer: String?, initiator: String? = null): InstallSource {
            val who = installer ?: initiator
            return when {
                who == PLAY || initiator == PLAY -> Play
                who != null && who in DEVELOPER -> Developer
                who == null || who in PACKAGE_INSTALLERS -> Sideloaded(initiator?.takeIf { it !in PACKAGE_INSTALLERS } ?: who)
                else -> Store(who)
            }
        }

        fun read(context: Context): InstallSource = runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val info = pm.getInstallSourceInfo(context.packageName)
                of(info.installingPackageName, info.initiatingPackageName)
            } else {
                @Suppress("DEPRECATION")
                of(pm.getInstallerPackageName(context.packageName))
            }
        }.getOrElse { Sideloaded(null) }
    }
}

/** What the "Allow restricted settings" app-op says, when Android lets the app read it. */
enum class RestrictedOp { Allowed, Restricted, Unknown }

/**
 * Android 13+ blocks SMS permissions ("restricted settings") for apps installed from an APK
 * outside an app store, until the user turns on App info → ⋮ → Allow restricted settings. The
 * permission dialog then never appears: the system shows a "Restricted setting" notice and the
 * request comes back denied.
 *
 * There is no public API for this, so the help card is shown when every sign points to it:
 * Android 13+, not a Play (or other store / developer) install, SMS not granted, and either the
 * restricted-settings app-op says so or the last request was denied without a dialog.
 * Pure, so it is unit-tested; [read] gathers the facts.
 */
object RestrictedSettings {

    data class Facts(
        val sdkInt: Int,
        val source: InstallSource,
        val smsGranted: Boolean,
        val op: RestrictedOp,
        /** The last SMS permission request came back denied and Android won't show the dialog again. */
        val deniedWithoutDialog: Boolean,
    )

    fun showHelp(f: Facts): Boolean = when {
        f.sdkInt < Build.VERSION_CODES.TIRAMISU -> false
        f.source !is InstallSource.Sideloaded -> false
        f.smsGranted -> false
        f.op == RestrictedOp.Allowed -> false
        f.op == RestrictedOp.Restricted -> true
        else -> f.deniedWithoutDialog
    }

    /**
     * The app-op behind the "Allow restricted settings" menu item. Hidden API: read by name and
     * any failure is [RestrictedOp.Unknown].
     */
    fun op(context: Context): RestrictedOp {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return RestrictedOp.Unknown
        return runCatching {
            val ops = context.getSystemService(AppOpsManager::class.java) ?: return RestrictedOp.Unknown
            @Suppress("DEPRECATION") // its replacement needs API 36; this one reads the same op
            val mode = ops.unsafeCheckOpNoThrow(OP_ACCESS_RESTRICTED_SETTINGS, Process.myUid(), context.packageName)
            when (mode) {
                AppOpsManager.MODE_ALLOWED -> RestrictedOp.Allowed
                AppOpsManager.MODE_ERRORED, AppOpsManager.MODE_IGNORED -> RestrictedOp.Restricted
                else -> RestrictedOp.Unknown
            }
        }.getOrDefault(RestrictedOp.Unknown)
    }

    fun read(context: Context, deniedWithoutDialog: Boolean): Facts = Facts(
        sdkInt = Build.VERSION.SDK_INT,
        source = InstallSource.read(context),
        smsGranted = SMS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED },
        op = op(context),
        deniedWithoutDialog = deniedWithoutDialog,
    )

    private const val OP_ACCESS_RESTRICTED_SETTINGS = "android:access_restricted_settings"
    private val SMS = listOf(android.Manifest.permission.SEND_SMS, android.Manifest.permission.RECEIVE_SMS)
}
