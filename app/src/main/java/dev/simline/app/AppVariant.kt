package dev.simline.app

import android.content.Context
import dev.simline.app.data.DeviceStore
import dev.simline.app.data.Pairing
import dev.simline.app.link.PairingLink
import dev.simline.app.ui.PairTarget

/**
 * Simline Community: the app pairs with the self-hosted server the user chooses, and has no
 * Firebase and no Google Play services.
 */
object AppVariant {
    /** The app's releases: installs and updates (never Google Play). */
    const val RELEASES_URL = "https://github.com/simlinedev/android/releases"

    /** The server chosen when pairing. Changing it means unpairing and pairing again. */
    fun apiBaseUrl(pairing: Pairing?): String = pairing?.server ?: NO_SERVER

    /** A pairing without a server (it can't happen in this build) is unusable: pair again. */
    fun pairingUsable(pairing: Pairing): Boolean = pairing.server != null

    /** `simline://pair?code=…&server=…` (or a bare code) from an opened link. */
    fun pairTarget(link: String?): PairTarget? = link?.let(PairingLink::parse)

    /**
     * No Firebase in this build: the phone stays reachable through its live connection and the
     * background catch-up. TODO: wake-ups through the server's own Firebase project
     * (`FCM_SERVICE_ACCOUNT`) need that project's app config in the build.
     */
    val pushConfigured: Boolean get() = false

    @Suppress("UNUSED_PARAMETER")
    fun initPush(context: Context, store: DeviceStore) = Unit

    fun pushToken(): String? = null

    fun syncPushToken() = Unit

    const val PRIVACY_URL = "https://github.com/simlinedev/android/blob/main/PRIVACY.md"
    const val TERMS_URL = "https://github.com/simlinedev/android/blob/main/LICENSE"

    /** The dashboard is served by the same server as the API. */
    fun dashboardUrl(pairing: Pairing?): String = pairing?.server ?: RELEASES_URL

    const val UPDATE_URL = "$RELEASES_URL/latest"
    const val APK_PAGE_URL = "$RELEASES_URL/latest"

    /** Never resolves (RFC 2606), so a call made without a server fails without leaving the phone. */
    private const val NO_SERVER = "https://server-not-set.invalid"
}
