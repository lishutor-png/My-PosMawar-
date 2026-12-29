package com.example.core.hostserver

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

data class LocalInterfaceAddress(
    val interfaceName: String,
    val ipAddress: String,
    val isUp: Boolean,
    val isLoopback: Boolean,
    val isSiteLocal: Boolean,
)

fun interface NetworkInterfaceScanner {
    fun scanInterfaces(): List<LocalInterfaceAddress>
}

interface LocalNetworkStateProvider {
    val networkState: StateFlow<NetworkConnectivityState>
    fun refreshNow(): NetworkConnectivityState
    fun startMonitoring()
    fun stopMonitoring()
}

/**
 * Memantau kondisi Wi-Fi dan antarmuka jaringan lokal secara nyata menggunakan
 * ConnectivityManager + NetworkInterface sistem Android tanpa pernah membuat IP palsu.
 */
class AndroidLocalNetworkMonitor(
    context: Context,
    private val interfaceScanner: NetworkInterfaceScanner = SystemNetworkInterfaceScanner(),
) : LocalNetworkStateProvider {

    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _networkState = MutableStateFlow(readCurrentState())
    override val networkState: StateFlow<NetworkConnectivityState> = _networkState.asStateFlow()

    private val isRegistered = AtomicBoolean(false)

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refreshNow()
        }

        override fun onLost(network: Network) {
            refreshNow()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities,
        ) {
            refreshNow()
        }

        override fun onLinkPropertiesChanged(
            network: Network,
            linkProperties: android.net.LinkProperties,
        ) {
            refreshNow()
        }
    }

    override fun refreshNow(): NetworkConnectivityState {
        val next = readCurrentState()
        _networkState.value = next
        return next
    }

    override fun startMonitoring() {
        if (!isRegistered.compareAndSet(false, true)) {
            refreshNow()
            return
        }
        val cm = connectivityManager
        if (cm != null) {
            runCatching {
                val wifiRequest = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build()
                cm.registerNetworkCallback(wifiRequest, wifiCallback)
            }.onFailure {
                isRegistered.set(false)
            }
        }
        refreshNow()
    }

    override fun stopMonitoring() {
        if (!isRegistered.compareAndSet(true, false)) {
            return
        }
        connectivityManager?.let { cm ->
            runCatching { cm.unregisterNetworkCallback(wifiCallback) }
        }
    }

    private fun readCurrentState(): NetworkConnectivityState {
        val cm = connectivityManager
        var wifiTransportActive = false
        var ethernetTransportActive = false
        var cellularTransportActive = false
        val cmLinkIps = mutableListOf<String>()

        if (cm != null) {
            runCatching {
                @Suppress("DEPRECATION")
                val networks = cm.allNetworks
                for (network in networks) {
                    val caps = cm.getNetworkCapabilities(network) ?: continue
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        wifiTransportActive = true
                        cm.getLinkProperties(network)?.linkAddresses?.forEach { linkAddr ->
                            val addr = linkAddr.address
                            if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                                addr.hostAddress?.let(cmLinkIps::add)
                            }
                        }
                    }
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                        ethernetTransportActive = true
                        cm.getLinkProperties(network)?.linkAddresses?.forEach { linkAddr ->
                            val addr = linkAddr.address
                            if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                                addr.hostAddress?.let(cmLinkIps::add)
                            }
                        }
                    }
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                        cellularTransportActive = true
                    }
                }
            }
        }

        val scannedInterfaces = runCatching { interfaceScanner.scanInterfaces() }.getOrDefault(emptyList())
        val localLanInterfaces = scannedInterfaces.filter { entry ->
            entry.isUp &&
                !entry.isLoopback &&
                entry.isSiteLocal &&
                isLanOrHotspotInterfaceName(entry.interfaceName) &&
                LocalHostAuthGuard.isPrivateSiteLocalIpv4(entry.ipAddress)
        }

        val distinctIps = (cmLinkIps + localLanInterfaces.map { it.ipAddress })
            .filter { LocalHostAuthGuard.isPrivateSiteLocalIpv4(it) }
            .distinct()

        val preferredInterface = localLanInterfaces.firstOrNull { isPreferredHotspotOrWifiName(it.interfaceName) }
            ?: localLanInterfaces.firstOrNull()

        val selectedIp = cmLinkIps.firstOrNull { LocalHostAuthGuard.isPrivateSiteLocalIpv4(it) }
            ?: preferredInterface?.ipAddress

        val hotspotLikelyActive = !wifiTransportActive && localLanInterfaces.any {
            val lower = it.interfaceName.lowercase()
            lower.startsWith("ap") ||
                lower.startsWith("swlan") ||
                lower.startsWith("wlan") ||
                lower.startsWith("rndis") ||
                lower.startsWith("eth")
        }

        return NetworkConnectivityState(
            wifiConnected = wifiTransportActive || (ethernetTransportActive && selectedIp != null),
            hotspotActive = hotspotLikelyActive,
            localIpAddress = selectedIp,
            availableLocalIpv4s = distinctIps,
            activeInterfaceName = preferredInterface?.interfaceName,
            hasCellularConnection = cellularTransportActive,
            lastUpdatedEpochMs = System.currentTimeMillis(),
        )
    }

    private fun isLanOrHotspotInterfaceName(name: String): Boolean {
        val lower = name.lowercase()
        // Tolak antarmuka seluler / terowongan publik agar tidak membocorkan koneksi internet
        if (
            lower.startsWith("rmnet") ||
            lower.startsWith("ccmni") ||
            lower.startsWith("pdp") ||
            lower.startsWith("tun") ||
            lower.startsWith("ppp") ||
            lower.startsWith("lo") ||
            lower.startsWith("v4-") ||
            lower.startsWith("clat")
        ) {
            return false
        }
        return true
    }

    private fun isPreferredHotspotOrWifiName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.startsWith("ap") ||
            lower.startsWith("swlan") ||
            lower.startsWith("softap") ||
            lower.startsWith("wlan") ||
            lower.startsWith("eth") ||
            lower.startsWith("rndis") ||
            lower.startsWith("tether")
    }
}

class SystemNetworkInterfaceScanner : NetworkInterfaceScanner {
    override fun scanInterfaces(): List<LocalInterfaceAddress> {
        val result = mutableListOf<LocalInterfaceAddress>()
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
        for (iface in Collections.list(interfaces)) {
            val isUp = runCatching { iface.isUp }.getOrDefault(false)
            val isLoopback = runCatching { iface.isLoopback }.getOrDefault(false)
            for (addr in Collections.list(iface.inetAddresses)) {
                if (addr is Inet4Address) {
                    val ip = addr.hostAddress ?: continue
                    result += LocalInterfaceAddress(
                        interfaceName = iface.name.orEmpty(),
                        ipAddress = ip,
                        isUp = isUp,
                        isLoopback = isLoopback || addr.isLoopbackAddress,
                        isSiteLocal = addr.isSiteLocalAddress,
                    )
                }
            }
        }
        return result
    }
}
