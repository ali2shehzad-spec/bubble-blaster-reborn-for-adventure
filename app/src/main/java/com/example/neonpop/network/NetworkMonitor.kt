package com.example.neonpop.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Monitors live device internet connectivity using [ConnectivityManager] and
 * validates that an active network actually has internet access.
 */
class NetworkMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _isConnected = MutableStateFlow(checkConnectivityNow())
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

    private var callbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            updateFromSystem()
        }

        override fun onLost(network: Network) {
            updateFromSystem()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            updateFromSystem()
        }

        override fun onUnavailable() {
            _isConnected.value = false
        }
    }

    init {
        registerCallback()
    }

    private fun registerCallback() {
        val cm = connectivityManager ?: return
        if (callbackRegistered) return
        try {
            cm.registerDefaultNetworkCallback(networkCallback)
            callbackRegistered = true
        } catch (_: Throwable) {
            callbackRegistered = false
        }
    }

    @Volatile
    private var isStopped = false

    fun checkConnectivityNow(): Boolean {
        return isNetworkValidated(connectivityManager)
    }

    fun refreshStatus() {
        updateFromSystem()
    }

    private fun updateFromSystem() {
        if (isStopped) return
        val systemConnected = checkConnectivityNow()
        _isConnected.value = systemConnected
        if (!systemConnected && hasTransportWithInternetCapability(connectivityManager)) {
            verifyConnectionAsync()
        }
    }

    fun verifyConnectionAsync() {
        if (isStopped) return
        scope.launch {
            if (isStopped || _isChecking.value) return@launch
            _isChecking.value = true
            try {
                val cmConnected = checkConnectivityNow()
                if (cmConnected) {
                    _isConnected.value = true
                    return@launch
                }
                if (!hasTransportWithInternetCapability(connectivityManager)) {
                    _isConnected.value = false
                    return@launch
                }
                val reachable = withContext(Dispatchers.IO) {
                    probeInternetReachability()
                }
                if (!isStopped) {
                    _isConnected.value = reachable
                }
            } finally {
                _isChecking.value = false
            }
        }
    }

    fun stop() {
        isStopped = true
        val cm = connectivityManager
        if (cm != null && callbackRegistered) {
            try {
                cm.unregisterNetworkCallback(networkCallback)
            } catch (_: Throwable) {}
            callbackRegistered = false
        }
        scope.cancel()
    }

    private fun probeInternetReachability(): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL("https://clients3.google.com/generate_204")
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 2500
                readTimeout = 2500
                requestMethod = "HEAD"
                useCaches = false
                instanceFollowRedirects = false
            }
            connection.connect()
            val code = connection.responseCode
            code in 200..399
        } catch (_: Throwable) {
            false
        } finally {
            try {
                connection?.disconnect()
            } catch (_: Throwable) {}
        }
    }

    companion object {
        fun isNetworkValidated(cm: ConnectivityManager?): Boolean {
            if (cm == null) return false
            return try {
                val activeNetwork = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } catch (_: Throwable) {
                false
            }
        }

        fun hasTransportWithInternetCapability(cm: ConnectivityManager?): Boolean {
            if (cm == null) return false
            return try {
                val activeNetwork = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } catch (_: Throwable) {
                false
            }
        }
    }
}
