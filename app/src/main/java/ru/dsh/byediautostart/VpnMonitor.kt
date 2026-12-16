package ru.dsh.byediautostart

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build

/** Проверяет системный VPN по событиям сети, а не постоянным перебором всех сетей. */
class VpnMonitor(context: Context) {

    private val cm = context.getSystemService(ConnectivityManager::class.java)
    @Volatile private var vpnUp: Boolean = detect()
    @Volatile private var listening = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            vpnUp = detect()
        }

        override fun onLost(network: Network) {
            vpnUp = detect()
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            vpnUp = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || detect()
        }
    }

    init {
        val manager = cm
        if (manager != null) {
            try {
                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                    .build()
                manager.registerNetworkCallback(request, callback)
                listening = true
            } catch (e: Exception) {
                // На некоторых прошивках VPN-callback недоступен — остаётся разовый опрос.
                listening = false
            }
        }
    }

    fun isVpnUp(): Boolean {
        // Callback может не прийти для уже существующей VPN-сети на некоторых прошивках;
        // обновляем состояние из ConnectivityManager при каждой проверке.
        vpnUp = detect()
        return vpnUp
    }

    /** UID приложения, которое сейчас держит VPN-сеть (Android 10+). */
    fun activeVpnUid(): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val manager = cm ?: return null
        return try {
            manager.allNetworks.firstOrNull { network ->
                manager.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }?.let { network ->
                manager.getNetworkCapabilities(network)?.ownerUid
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun detect(): Boolean {
        val manager = cm ?: return false
        return try {
            manager.allNetworks.any { network ->
                manager.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }
        } catch (e: Exception) {
            false
        }
    }
}
