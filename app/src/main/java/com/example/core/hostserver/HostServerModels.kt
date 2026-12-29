package com.example.core.hostserver

import com.example.data.local.common.DatabaseConstants

object HostServerConstants {
    const val DEFAULT_PORT = 8787
    const val MIN_PORT = 1024
    const val MAX_PORT = 65535
    const val API_VERSION = "v1"
    const val API_BASE_PATH = "/api/v1"
    const val PROTOCOL_SCHEME = "https"
    const val APP_NAME = "PosMawar"
    const val POSYANDU_NAME = "Posyandu Mawar Indah RW 04 Kelurahan Manyaran"
    const val DATA_SYNC_FGS_POLICY_NOTE =
        "Tipe layanan: dataSync (maksimal 6 jam/24 jam di latar belakang pada Android 15+; reset otomatis saat aplikasi dibuka ke latar depan)."
}

enum class HostServerState(val label: String) {
    STOPPED("Berhenti"),
    STARTING("Memulai Server HTTPS"),
    RUNNING("Berjalan (HTTPS)"),
    STOPPING("Menghentikan"),
    ERROR("Gangguan"),
}

enum class DatabaseHealthStatus(
    val code: String,
    val label: String,
) {
    READY("READY", "Siap"),
    ERROR("ERROR", "Belum Siap"),
}

data class DatabaseHealthSnapshot(
    val status: DatabaseHealthStatus = DatabaseHealthStatus.ERROR,
    val databaseVersion: Int = DatabaseConstants.HOST_DATABASE_VERSION,
    val isOpen: Boolean = false,
    val detailMessage: String = "Status database belum diperiksa.",
)

data class NetworkConnectivityState(
    val wifiConnected: Boolean = false,
    val hotspotActive: Boolean = false,
    val localIpAddress: String? = null,
    val availableLocalIpv4s: List<String> = emptyList(),
    val activeInterfaceName: String? = null,
    val hasCellularConnection: Boolean = false,
    val lastUpdatedEpochMs: Long = System.currentTimeMillis(),
    val hotspotIpAddress: String? = null,
    val wifiIpAddress: String? = null,
) {
    val hasLocalNetwork: Boolean
        get() = wifiConnected || hotspotActive

    val isReadyForLocalHost: Boolean
        get() = !localIpAddress.isNullOrBlank()

    val statusSummary: String
        get() = when {
            hotspotActive && !hotspotIpAddress.isNullOrBlank() && localIpAddress == hotspotIpAddress ->
                "Hotspot HP aktif ($hotspotIpAddress)"
            wifiConnected && !localIpAddress.isNullOrBlank() ->
                "Wi-Fi lokal aktif ($localIpAddress)"
            hotspotActive && !localIpAddress.isNullOrBlank() ->
                "Hotspot / antarmuka lokal aktif ($localIpAddress)"
            wifiConnected ->
                "Wi-Fi terhubung, IP lokal belum diperoleh"
            else ->
                "Wi-Fi atau Hotspot lokal belum aktif"
        }
}

data class HostServerStatusSnapshot(
    val state: HostServerState = HostServerState.STOPPED,
    val hostId: String = "",
    val bindHost: String? = null,
    val displayIpAddress: String? = null,
    val port: Int = HostServerConstants.DEFAULT_PORT,
    val certFingerprintSha256: String? = null,
    val startedAtEpochMs: Long? = null,
    val activeConnections: Int = 0,
    val databaseHealth: DatabaseHealthSnapshot = DatabaseHealthSnapshot(),
    val networkState: NetworkConnectivityState = NetworkConnectivityState(),
    val errorCode: HostServerErrorCode? = null,
    val errorMessage: String? = null,
    val userExplicitlyStopped: Boolean = false,
    val foregroundServiceActive: Boolean = false,
    val foregroundServiceTimeoutReached: Boolean = false,
) {
    val isRunning: Boolean
        get() = state == HostServerState.RUNNING

    fun baseUrl(): String? {
        val ip = displayIpAddress?.takeUnless { it == "0.0.0.0" }
            ?: bindHost?.takeUnless { it == "0.0.0.0" }
            ?: return null
        return if (state == HostServerState.RUNNING) "${HostServerConstants.PROTOCOL_SCHEME}://$ip:$port" else null
    }

    fun uptimeSeconds(nowEpochMs: Long = System.currentTimeMillis()): Long {
        val started = startedAtEpochMs ?: return 0L
        if (state != HostServerState.RUNNING) return 0L
        return ((nowEpochMs - started).coerceAtLeast(0L)) / 1000L
    }
}

enum class HostServerErrorCode {
    NETWORK_UNAVAILABLE,
    NO_LOCAL_IP,
    INVALID_PORT,
    PORT_IN_USE,
    DATABASE_NOT_READY,
    TLS_INIT_FAILED,
    FGS_TIMEOUT_REACHED,
    FGS_START_NOT_ALLOWED,
    START_FAILED,
}

sealed class HostServerStartResult {
    data class Started(val snapshot: HostServerStatusSnapshot) : HostServerStartResult()
    data class AlreadyRunning(val snapshot: HostServerStatusSnapshot) : HostServerStartResult()
    data class Failed(
        val errorCode: HostServerErrorCode,
        val reason: String,
        val snapshot: HostServerStatusSnapshot,
    ) : HostServerStartResult()
}
