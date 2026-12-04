package dev.simline.app.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.core.net.toUri
import dev.simline.app.AppVariant

/**
 * Starts an app update. Simline Community is installed from an APK, so an update is a newer
 * APK from the release page: the server's `updateUrl` / `fallbackUrl` when they point at a
 * download page, else the app's GitHub Releases. Never Google Play: a Play copy is a different
 * app (another package and signing key).
 */
object AppUpdater {
    private const val TAG = "AppUpdater"

    /** There is no in-app update flow in this build: [start] just opens the download page. */
    @Suppress("UNUSED_PARAMETER")
    fun start(
        activity: Activity,
        launcher: ActivityResultLauncher<IntentSenderRequest>,
        immediate: Boolean,
        updateUrl: String,
        fallbackUrl: String?,
    ) = openStore(activity, updateUrl, fallbackUrl)

    /** "Update now" already opens the download page: no second button. */
    @Suppress("UNUSED_PARAMETER")
    fun apkPageUrl(context: Context, fallbackUrl: String?): String? = null

    fun openStore(context: Context, updateUrl: String, fallbackUrl: String?) {
        for (url in downloadUrls(updateUrl, fallbackUrl)) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: ActivityNotFoundException) {
                Log.i(TAG, "No app for $url", e)
            }
        }
    }

    /** Pages to try, in order: the server's, unless they are Google Play, then the releases. */
    fun downloadUrls(updateUrl: String?, fallbackUrl: String?): List<String> =
        (listOfNotNull(updateUrl, fallbackUrl).filter(::isDownloadPage) + AppVariant.UPDATE_URL).distinct()

    /**
     * An https page that isn't Google Play, nor the hosted service's APK page (simline.dev/android,
     * a different app that older servers name by default).
     */
    fun isDownloadPage(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (!lower.startsWith("https://")) return false
        val rest = lower.removePrefix("https://")
        val host = rest.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        val path = rest.removePrefix(rest.substringBefore('/')).substringBefore('?').substringBefore('#')
        if (host == "play.google.com" || host.endsWith(".play.google.com")) return false
        val hostedApkPage = (host == "simline.dev" || host == "www.simline.dev") && (path == "/android" || path.startsWith("/android/"))
        return !hostedApkPage
    }
}
