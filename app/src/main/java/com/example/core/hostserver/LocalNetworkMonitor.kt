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

        val cmPrivateIps = cmLinkIps.filter { LocalHostAuthGuard.isPrivateSiteLocalIpv4(it) }.distinct()
        val hasWlan0 = localLanInterfaces.any { it.interfaceName.lowercase() == "wlan0" }

        val hotspotInterface = localLanInterfaces.firstOrNull { entry ->
            isHotspotInterfaceName(entry.interfaceName, hasWlan0) && !cmPrivateIps.contains(entry.ipAddress)
        } ?: localLanInterfaces.firstOrNull { entry ->
            isHotspotInterfaceName(entry.interfaceName, hasWlan0)
        }
        val wifiInterface = localLanInterfaces.firstOrNull { entry ->
            entry.interfaceName.lowercase().startsWith("wlan") && entry != hotspotInterface
        } ?: localLanInterfaces.firstOrNull { entry ->
            isPreferredWifiName(entry.interfaceName) && entry != hotspotInterface
        }

        val hotspotIp = hotspotInterface?.ipAddress
        val wifiIp = cmPrivateIps.firstOrNull() ?: wifiInterface?.ipAddress

        // Urutkan agar Hotspot tampil pertama saat aktif bersamaan dengan Wi-Fi router,
        // namun tetap simpan semua IP lokal valid agar Ketua bisa memilih jaringan QR 1-ketuk.
        val distinctIps = (listOfNotNull(hotspotIp) + cmPrivateIps + localLanInterfaces.map { it.ipAddress })
            .filter { LocalHostAuthGuard.isPrivateSiteLocalIpv4(it) }
            .distinct()

        val selectedIp = hotspotIp
            ?: wifiIp
            ?: localLanInterfaces.firstOrNull()?.ipAddress

        val activeIface = when (selectedIp) {
            hotspotIp -> hotspotInterface?.interfaceName
            wifiInterface?.ipAddress -> wifiInterface?.interfaceName
            else -> localLanInterfaces.firstOrNull { it.ipAddress == selectedIp }?.interfaceName
        }

        val hotspotLikelyActive = hotspotIp != null || (!wifiTransportActive && localLanInterfaces.any {
            val lower = it.interfaceName.lowercase()
            isHotspotInterfaceName(lower, hasWlan0) ||
                lower.startsWith("wlan") ||
                lower.startsWith("eth")
        })

        return NetworkConnectivityState(
            wifiConnected = wifiTransportActive || (ethernetTransportActive && wifiIp != null),
            hotspotActive = hotspotLikelyActive,
            localIpAddress = selectedIp,
            availableLocalIpv4s = distinctIps,
            activeInterfaceName = activeIface,
            hasCellularConnection = cellularTransportActive,
            lastUpdatedEpochMs = System.currentTimeMillis(),
            hotspotIpAddress = hotspotIp,
            wifiIpAddress = wifiIp,
        )
    }

    private fun isLanOrHotspotInterfaceName(name: String): Boolean {
        val lower = name.lowercase()
        // Tolak antarmuka seluler / terowongan publik / dummy / Wi-Fi Direct agar IP QR tetap akurat
        if (
            lower.startsWith("rmnet") ||
            lower.startsWith("ccmni") ||
            lower.startsWith("pdp") ||
            lower.startsWith("tun") ||
            lower.startsWith("ppp") ||
            lower.startsWith("lo") ||
            lower.startsWith("v4-") ||
            lower.startsWith("clat") ||
            lower.startsWith("dummy") ||
            lower.startsWith("sit") ||
            lower.startsWith("ip6tnl") ||
            lower.startsWith("p2p")
        ) {
            return false
        }
        return true
    }

    private fun isHotspotInterfaceName(name: String, hasWlan0: Boolean): Boolean {
        val lower = name.lowercase()
        if (
            lower.startsWith("ap") ||
            lower.startsWith("swlan") ||
            lower.startsWith("softap") ||
            lower.startsWith("rndis") ||
            lower.startsWith("tether")
        ) {
            return true
        }
        // Beberapa perangkat Qualcomm/MediaTek memakai wlan1/wlan2 untuk hotspot saat wlan0 dipakai Wi-Fi
        return hasWlan0 && (lower == "wlan1" || lower == "wlan2")
    }

    private fun isPreferredWifiName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.startsWith("wlan") || lower.startsWith("eth")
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
