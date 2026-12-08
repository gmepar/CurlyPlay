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
 * Emits onNetworkLost when all internet-capable networks vanish, and waits 1.2s after
 * onAvailable before firing onNetworkRecovered so DHCP/DNS can settle cleanly.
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

    private val settleRecoveryRunnable = Runnable {
        if (networkLost && availableNetworks.isNotEmpty()) {
            networkLost = false
            onNetworkRecovered()
        }
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            availableNetworks.add(network)
            mainHandler.post {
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
                        networkLost = true
                        onNetworkLost()
                    }
                }
            }
        }

        override fun onUnavailable() {
            mainHandler.post {
                if (availableNetworks.isEmpty() && !hasActiveInternet()) {
                    mainHandler.removeCallbacks(settleRecoveryRunnable)
                    if (!networkLost) {
                        networkLost = true
                        onNetworkLost()
                    }
                }
            }
        }
    }

    fun isOffline(): Boolean = networkLost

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
        private const val DNS_SETTLE_DELAY_MS = 1_200L
    }
}
