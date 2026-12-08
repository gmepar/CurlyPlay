package io.github.gmepar.curlyplay.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import java.util.Collections

/**
 * Lightweight ConnectivityManager watchdog for Android TV Wi-Fi/Ethernet drops.
 * - Debounces network loss by 1.2s so brief Wi-Fi handoffs never flicker the offline overlay.
 * - Waits 1.2s after onAvailable before firing onNetworkRecovered so DHCP/DNS settle cleanly.
 */
class NetworkWatchdog(
    context: Context,
    private val mainHandler: Handler,
    private val onNetworkLost: () -> Unit,
    private val onNetworkRecovered: () -> Unit
) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val availableNetworks = Collections.synchronizedSet(HashSet<Network>())
    private var registered = false
    private var networkLost = false

    private val debounceLossRunnable = Runnable {
        if (availableNetworks.isEmpty() && !hasActiveInternet()) {
            if (!networkLost) {
                networkLost = true
                onNetworkLost()
            }
        }
    }

    private val settleRecoveryRunnable = Runnable {
        if (networkLost && (availableNetworks.isNotEmpty() || hasActiveInternet())) {
            networkLost = false
            onNetworkRecovered()
        }
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            availableNetworks.add(network)
            mainHandler.post {
                mainHandler.removeCallbacks(debounceLossRunnable)
                if (networkLost) {
                    mainHandler.removeCallbacks(settleRecoveryRunnable)
                    mainHandler.postDelayed(settleRecoveryRunnable, DNS_SETTLE_DELAY_MS)
                }
            }
        }

        override fun onLost(network: Network) {
            availableNetworks.remove(network)
            mainHandler.post {
                if (availableNetworks.isEmpty() && !hasActiveInternet()) {
                    mainHandler.removeCallbacks(settleRecoveryRunnable)
                    if (!networkLost) {
                        mainHandler.removeCallbacks(debounceLossRunnable)
                        mainHandler.postDelayed(debounceLossRunnable, LOSS_DEBOUNCE_DELAY_MS)
                    }
                }
            }
        }

        override fun onUnavailable() {
            mainHandler.post {
                if (availableNetworks.isEmpty() && !hasActiveInternet()) {
                    mainHandler.removeCallbacks(settleRecoveryRunnable)
                    if (!networkLost) {
                        mainHandler.removeCallbacks(debounceLossRunnable)
                        mainHandler.postDelayed(debounceLossRunnable, LOSS_DEBOUNCE_DELAY_MS)
                    }
                }
            }
        }
    }

    fun isOffline(): Boolean = networkLost

    /**
     * Manual probe invoked by the offline overlay's Retry button.
     * Returns true if connectivity is currently available (and transitions to recovered).
     */
    fun checkNowAndRecoverIfOnline(): Boolean {
        val onlineNow = availableNetworks.isNotEmpty() || hasActiveInternet()
        if (onlineNow) {
            mainHandler.removeCallbacks(debounceLossRunnable)
            mainHandler.removeCallbacks(settleRecoveryRunnable)
            if (networkLost) {
                networkLost = false
                onNetworkRecovered()
            }
        }
        return onlineNow
    }

    fun start() {
        if (registered) return
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, callback)
            registered = true
        } catch (_: Exception) {
            registered = false
        }
    }

    fun stop() {
        mainHandler.removeCallbacks(debounceLossRunnable)
        mainHandler.removeCallbacks(settleRecoveryRunnable)
        if (!registered) return
        try {
            connectivityManager.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
            // Safe cleanup if already unregistered
        }
        availableNetworks.clear()
        registered = false
        networkLost = false
    }

    private fun hasActiveInternet(): Boolean {
        return try {
            val active = connectivityManager.activeNetwork ?: return false
            val caps = connectivityManager.getNetworkCapabilities(active) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val LOSS_DEBOUNCE_DELAY_MS = 1_200L
        private const val DNS_SETTLE_DELAY_MS = 1_200L
    }
}
