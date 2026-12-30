package com.sdmusic.app.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.sdmusic.app.player.MediaCacheProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Observes real-time device network connectivity via ConnectivityManager
 * so the UI and repositories can react cleanly to offline/online transitions.
 */
class NetworkMonitor(context: Context) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _isOnline = MutableStateFlow(checkCurrentConnectivity())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _isConstrainedNetwork = MutableStateFlow(checkConstrainedNetwork())
    val isConstrainedNetwork: StateFlow<Boolean> = _isConstrainedNetwork.asStateFlow()

    @Volatile
    private var lastNetwork: Network? = null

    private val _networkEpoch = MutableStateFlow(0L)
    val networkEpoch: StateFlow<Long> = _networkEpoch.asStateFlow()

    @Volatile
    var onConnectionReset: (() -> Unit)? = null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val wasOnline = _isOnline.value
            val previousNetwork = lastNetwork
            lastNetwork = network
            val nowOnline = checkCurrentConnectivity()
            _isOnline.value = nowOnline
            _isConstrainedNetwork.value = checkConstrainedNetwork()
            val switchedOrReconnected = (previousNetwork != null && previousNetwork != network) ||
                (!wasOnline && nowOnline)
            if (switchedOrReconnected) {
                MediaCacheProvider.evictIdleStreamConnections()
                onConnectionReset?.invoke()
                _networkEpoch.update { it + 1L }
            }
        }

        override fun onLost(network: Network) {
            val stillOnline = checkCurrentConnectivity()
            if (!stillOnline || lastNetwork == network) {
                lastNetwork = null
            }
            MediaCacheProvider.evictIdleStreamConnections()
            onConnectionReset?.invoke()
            _isOnline.value = stillOnline
            _isConstrainedNetwork.value = checkConstrainedNetwork()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            val wasOnline = _isOnline.value
            val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val nowOnline = hasInternet || checkCurrentConnectivity()
            _isOnline.value = nowOnline
            val isMetered = connectivityManager?.isActiveNetworkMetered == true || (
                networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                    !networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                )
            _isConstrainedNetwork.value = isConstrainedBandwidth(
                downstreamKbps = networkCapabilities.linkDownstreamBandwidthKbps,
                isMetered = isMetered
            )
            if (!wasOnline && nowOnline) {
                lastNetwork = network
                MediaCacheProvider.evictIdleStreamConnections()
                onConnectionReset?.invoke()
                _networkEpoch.update { it + 1L }
            }
        }

        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            val wasOnline = _isOnline.value
            val nowOnline = if (blocked) false else checkCurrentConnectivity()
            if (blocked && lastNetwork == network) {
                lastNetwork = null
            }
            _isOnline.value = nowOnline
            _isConstrainedNetwork.value = checkConstrainedNetwork()
            if (!wasOnline && nowOnline) {
                lastNetwork = network
                MediaCacheProvider.evictIdleStreamConnections()
                onConnectionReset?.invoke()
                _networkEpoch.update { it + 1L }
            }
        }
    }

    init {
        runCatching {
            connectivityManager?.registerDefaultNetworkCallback(networkCallback)
        }
    }

    fun isSlowOrConstrainedNetwork(): Boolean {
        val constrained = checkConstrainedNetwork()
        _isConstrainedNetwork.value = constrained
        return constrained
    }

    private fun checkConstrainedNetwork(): Boolean {
        val cm = connectivityManager ?: return false
        return runCatching {
            val active = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
            val isMetered = cm.isActiveNetworkMetered || (
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                )
            isConstrainedBandwidth(
                downstreamKbps = caps.linkDownstreamBandwidthKbps,
                isMetered = isMetered
            )
        }.getOrDefault(false)
    }

    fun refreshCurrentConnectivity(): Boolean {
        val online = checkCurrentConnectivity()
        _isOnline.value = online
        _isConstrainedNetwork.value = checkConstrainedNetwork()
        return online
    }

    fun checkCurrentConnectivity(): Boolean {
        val cm = connectivityManager ?: return true
        return runCatching {
            val active = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && (
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                )
        }.getOrDefault(true)
    }

    fun release() {
        runCatching {
            connectivityManager?.unregisterNetworkCallback(networkCallback)
        }
    }

    internal companion object {
        internal const val SLOW_DOWNSTREAM_KBPS_THRESHOLD = 2_000
        internal const val METERED_SLOW_DOWNSTREAM_KBPS_THRESHOLD = 5_000

        internal fun isConstrainedBandwidth(
            downstreamKbps: Int,
            isMetered: Boolean
        ): Boolean {
            if (downstreamKbps in 1..SLOW_DOWNSTREAM_KBPS_THRESHOLD) return true
            if (isMetered && (downstreamKbps <= 0 || downstreamKbps <= METERED_SLOW_DOWNSTREAM_KBPS_THRESHOLD)) {
                return true
            }
            return false
        }
    }
}
