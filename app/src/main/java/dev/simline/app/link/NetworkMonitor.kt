package dev.simline.app.link

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network

/**
 * Reconnects on network changes instead of waiting for the backoff timer or the OkHttp ping
 * timeout. Airplane mode off, Wi-Fi <-> mobile hand-over and Doze maintenance windows all
 * show up here as a (new) default network.
 *
 * Uses the default-network callback (needs only ACCESS_NETWORK_STATE, a normal permission).
 */
class NetworkMonitor(context: Context, private val onChange: (NetworkChange) -> Unit) {

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val tracker = DefaultNetworkTracker()
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = onChange(tracker.onAvailable(network.toString()))
        override fun onLost(network: Network) = tracker.onLost(network.toString())
    }

    fun start() {
        if (registered) return
        runCatching { connectivity?.registerDefaultNetworkCallback(callback) }
            .onSuccess { registered = true }
    }

    fun stop() {
        if (!registered) return
        runCatching { connectivity?.unregisterNetworkCallback(callback) }
        registered = false
    }
}

/** What a default-network change means for the socket. */
enum class NetworkChange {
    /** Same network as before, or the first callback after registering: make sure we are connected. */
    Available,

    /** A different network, or one that came back after a loss: the old socket is dead, replace it. */
    Switched,
}

/** Pure decision logic for [NetworkMonitor], unit-tested without Android. */
class DefaultNetworkTracker {
    private var current: String? = null
    private var lostSinceLastAvailable = false

    @Synchronized
    fun onAvailable(network: String): NetworkChange {
        val switched = lostSinceLastAvailable || (current != null && current != network)
        current = network
        lostSinceLastAvailable = false
        return if (switched) NetworkChange.Switched else NetworkChange.Available
    }

    @Synchronized
    fun onLost(network: String) {
        if (current == null || current == network) {
            current = null
            lostSinceLastAvailable = true
        }
    }
}
