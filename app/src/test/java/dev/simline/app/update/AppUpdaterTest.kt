package dev.simline.app.update

import dev.simline.app.AppVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    private val releases = "https://github.com/simlinedev/android/releases/latest"

    @Test
    fun `updates come from GitHub Releases by default, never Google Play`() {
        assertEquals(releases, AppVariant.UPDATE_URL)
        assertEquals(releases, DEFAULT_UPDATE_URL)
        assertEquals(releases, APK_PAGE_URL)
        assertEquals(
            listOf(releases),
            AppUpdater.downloadUrls("https://play.google.com/store/apps/details?id=dev.simline.app", null),
        )
        assertEquals(listOf(releases), AppUpdater.downloadUrls("market://details?id=dev.simline.app", "http://insecure.example.com/app.apk"))
    }

    @Test
    fun `the server's own download page comes first`() {
        assertEquals(
            listOf("https://sms.example.com/simline.apk", releases),
            AppUpdater.downloadUrls("https://play.google.com/store/apps/details?id=dev.simline.app", "https://sms.example.com/simline.apk"),
        )
        assertEquals(listOf(releases), AppUpdater.downloadUrls(releases, releases))
    }

    @Test
    fun `download pages`() {
        assertTrue(AppUpdater.isDownloadPage("https://github.com/simlinedev/android/releases"))
        assertFalse(AppUpdater.isDownloadPage("https://play.google.com/store/apps/details?id=x"))
        assertFalse(AppUpdater.isDownloadPage("http://example.com/app.apk"))
        assertTrue(AppUpdater.isDownloadPage("https://sms.example.com/android"))
        assertTrue(AppUpdater.isDownloadPage("https://simline.dev/androids-guide"))
    }

    @Test
    fun `never the hosted service's APK page, which is a different app`() {
        assertFalse(AppUpdater.isDownloadPage("https://simline.dev/android"))
        assertFalse(AppUpdater.isDownloadPage("https://www.simline.dev/android/?from=app"))
        assertEquals(
            listOf(releases),
            AppUpdater.downloadUrls("https://play.google.com/store/apps/details?id=dev.simline.app", "https://simline.dev/android"),
        )
    }
}
