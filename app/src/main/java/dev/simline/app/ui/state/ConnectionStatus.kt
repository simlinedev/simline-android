package dev.simline.app.ui.state

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.simline.app.link.LinkState

/** What the Home connection card says. */
sealed interface ConnectionStatus {
    data object Connected : ConnectionStatus
    /** Connected, but the "Sending enabled" switch is off. */
    data object Paused : ConnectionStatus
    data object Connecting : ConnectionStatus
    /** Waiting for the backoff timer; [inSeconds] is null when the retry time is unknown. */
    data class Reconnecting(val inSeconds: Int?) : ConnectionStatus
    /** The phone has no network at all. */
    data object Offline : ConnectionStatus
    /** The server rejected the device token. */
    data object Unpaired : ConnectionStatus

    companion object {
        /** Link problems come first: "Paused" only shows on a working link. */
        fun of(link: LinkState, online: Boolean, sendingPaused: Boolean, retryAtMs: Long?, now: Long): ConnectionStatus =
            when {
                link == LinkState.Unauthorized -> Unpaired
                !online && link != LinkState.Connected -> Offline
                link == LinkState.Connected -> if (sendingPaused) Paused else Connected
                link == LinkState.Connecting -> Connecting
                else -> Reconnecting(retryAtMs?.let { ((it - now + 999) / 1000).coerceAtLeast(0).toInt() })
            }
    }
}

/** True when Android has a default network with internet. Needs only ACCESS_NETWORK_STATE. */
fun isOnline(context: Context): Boolean {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
    val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull() ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}
