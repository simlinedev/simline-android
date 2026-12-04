package dev.simline.app.diagnostics

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import dev.simline.app.BuildConfig
import dev.simline.app.SimlineApp
import dev.simline.app.link.DropLog
import dev.simline.app.AppVariant
import dev.simline.app.link.GatewayService
import dev.simline.app.ui.health.InstallSource
import dev.simline.app.ui.health.readHealth
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * The text file "Share diagnostics" hands to the share sheet (and "Send to Simline support"
 * uploads): a summary of this phone's state, then the last 7 days of [DiagnosticsLog]. Like the
 * log, it holds no message text, no tokens and no unmasked numbers; every line goes through
 * [Redact].
 */
object DiagnosticsReport {

    /** One fact per line, `key: value`. Pure apart from the facts passed in, so it is unit-tested. */
    fun render(summary: List<Pair<String, String>>, log: String, now: Long, zone: ZoneId): String = buildString {
        appendLine("Simline diagnostics")
        appendLine("Generated: ${Instant.ofEpochMilli(now)} (${zone.id})")
        appendLine("Contains no message text, no tokens, and phone numbers are masked.")
        appendLine()
        for ((key, value) in summary) appendLine(Redact.line("$key: $value"))
        appendLine()
        appendLine("── Log (last 7 days, oldest first) ──")
        append(log.ifBlank { "(empty)" })
        appendLine()
    }

    fun build(context: Context, now: Long = System.currentTimeMillis()): String {
        val app = context.applicationContext as SimlineApp
        return render(summary(app), app.diagnostics.read(), now, ZoneId.systemDefault())
    }

    private fun summary(app: SimlineApp): List<Pair<String, String>> {
        val power = app.getSystemService(PowerManager::class.java)
        val activity = app.getSystemService(ActivityManager::class.java)
        val connectivity = app.getSystemService(ConnectivityManager::class.java)
        val sms = app.smsEngine.snapshot
        val filters = app.inboundFilters.state.value
        val pairing = app.store.pairing
        val facts = mutableListOf(
            "App" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})${if (BuildConfig.DEBUG) " debug" else ""}",
            "Installed from" to InstallSource.read(app).label,
            "Device" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Paired" to (pairing?.let { "yes (${it.deviceId})" } ?: "no"),
            "Link" to "${app.linkState.value}; foreground service ${if (app.arbiter.foregroundActive) "running" else "not running"}",
            "Reconnect at" to (GatewayService.retryAt.value?.let { Instant.ofEpochMilli(it).toString() } ?: "-"),
            "Push wake-ups" to when {
                !AppVariant.pushConfigured -> "not in this build"
                app.store.fcmToken == null -> "no token yet"
                app.store.fcmToken == app.store.fcmTokenSynced -> "ready"
                else -> "token not confirmed by the server"
            },
            "Wakes needed (24 h)" to DropLog.of(app).count(System.currentTimeMillis()).toString(),
            "Battery optimisation" to if (power?.isIgnoringBatteryOptimizations(app.packageName) == true) "off (unrestricted)" else "on",
            "Power saver" to (power?.isPowerSaveMode == true).toString(),
            "Background restricted" to
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && activity?.isBackgroundRestricted == true).toString(),
            "Notifications" to if (NotificationManagerCompat.from(app).areNotificationsEnabled()) "on" else "off",
            "Data saver" to when (connectivity?.restrictBackgroundStatus) {
                ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED -> "on (restricted)"
                ConnectivityManager.RESTRICT_BACKGROUND_STATUS_WHITELISTED -> "on (Simline allowed)"
                else -> "off"
            },
            "Health checks" to readHealth(app).joinToString(", ") { "${it.check}=${if (it.ok) "ok" else "fix"}" },
            "SIMs" to app.smsEngine.sims.sims().joinToString(", ") { "slot ${it.slot + 1}${if (it.isDefault) " (default)" else ""}: ${it.carrier.ifBlank { "?" }}" }
                .ifEmpty { "none ready" },
            "Queue" to "outbound ${sms.queueDepth}, inbound outbox ${sms.inbound.size}, statuses waiting ${sms.statusOutbox.count { it.handedOffAtMs == null }}, sending ${if (sms.sendingPaused) "paused" else "on"}, ${sms.sendRatePerMinute}/min",
            "Inbound filters" to "${filters.filters.rules.size} rules, one-time codes ${if (filters.filters.blockOneTimeCodes) "held back" else "forwarded"}, SIMs ${filters.filters.simSlots?.joinToString { "${it + 1}" } ?: "all"}${if (filters.pendingUpload) ", edit not synced yet" else ""}",
            "Not forwarded today" to app.inboundFilters.blockedToday().toString(),
            "Last catch-up" to (app.catchUpStatus.last()?.let { "${Instant.ofEpochMilli(it.atMillis)}: ${it.outcome}" } ?: "never"),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val bucket = app.getSystemService(UsageStatsManager::class.java)?.appStandbyBucket
            facts += "Standby bucket" to when (bucket) {
                UsageStatsManager.STANDBY_BUCKET_ACTIVE -> "active"
                UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> "working set"
                UsageStatsManager.STANDBY_BUCKET_FREQUENT -> "frequent"
                UsageStatsManager.STANDBY_BUCKET_RARE -> "rare"
                UsageStatsManager.STANDBY_BUCKET_RESTRICTED -> "restricted"
                null -> "?"
                else -> bucket.toString()
            }
        }
        return facts
    }

    /** Writes the report to the app's cache and returns a share-sheet intent for it (FileProvider). */
    fun shareIntent(context: Context, report: String, now: Long = System.currentTimeMillis()): Intent {
        val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // only ever the latest one
        val file = File(dir, "simline-diagnostics-${Instant.ofEpochMilli(now).toString().replace(":", "").substringBefore('.')}.txt")
        file.writeText(report)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.diagnostics", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "Simline diagnostics")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Must match res/xml/diagnostics_paths.xml. */
    private const val SHARE_DIR = "diagnostics"
}
