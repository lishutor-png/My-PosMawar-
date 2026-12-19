package com.example.core.sync

import android.content.Context
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.UserAuthAccountManager
import com.example.core.hostserver.AndroidLocalNetworkMonitor
import com.example.core.hostserver.HostServerConstants
import com.example.core.hostserver.LocalNetworkStateProvider
import com.example.core.pairing.ClientCredentialRecord
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.PairingDeviceStatus
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.core.pairing.TlsPinningException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

/**
 * Pemeriksa kesiapan koneksi Host yang sebenarnya.
 * Wi-Fi aktif saja TIDAK pernah dianggap ONLINE; Client harus lolos:
 * 1. Antarmuka jaringan lokal/Wi-Fi aktif
 * 2. Alamat Host & port terkonfigurasi dan dapat dijangkau
 * 3. Handshake HTTPS TLS + verifikasi SHA-256 certificate pinning (TANPA fallback HTTP)
 * 4. Token perangkat valid (/api/v1/client/status)
 * 5. Token sesi pengguna aktif valid (/api/v1/user-auth/me)
 * 6. Respons status Host (/api/v1/health) valid ("UP")
 */
interface HostConnectivityChecker {
    suspend fun checkHostConnectivity(triggerReason: String = "MANUAL"): HostConnectivityCheckResult
}

class PinnedHttpsHostConnectivityChecker(
    private val networkStateProvider: LocalNetworkStateProvider,
    private val credentialStore: ClientSecureCredentialStore,
    private val userSessionStore: ClientUserSessionStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : HostConnectivityChecker {

    constructor(context: Context) : this(
        networkStateProvider = AndroidLocalNetworkMonitor(context),
        credentialStore = ClientSecureCredentialStore(context),
        userSessionStore = ClientUserSessionStore(context),
    )

    override suspend fun checkHostConnectivity(triggerReason: String): HostConnectivityCheckResult =
        withContext(Dispatchers.IO) {
            val now = clock()
            val netState = networkStateProvider.refreshNow()
            val wifiOrLanAvailable = netState.wifiConnected ||
                netState.hotspotActive ||
                !netState.localIpAddress.isNullOrBlank()

            if (!wifiOrLanAvailable) {
                return@withContext HostConnectivityCheckResult(
                    connectionState = ClientConnectionState.OFFLINE,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = false,
                    hostAddressReachable = false,
                    tlsPinValid = false,
                    deviceAuthStatus = if (credentialStore.load() == null) DeviceAuthCheckStatus.UNPAIRED else DeviceAuthCheckStatus.UNKNOWN,
                    userSessionStatus = if (userSessionStore.load() == null) UserSessionCheckStatus.LOGGED_OUT else UserSessionCheckStatus.UNKNOWN,
                    certPinStatus = CertificatePinStatus.UNVERIFIED,
                    errorCode = "NETWORK_OFFLINE",
                    safeMessage = "Wi-Fi atau jaringan lokal tidak aktif. Perangkat beroperasi dalam mode offline.",
                    triggerReason = triggerReason,
                )
            }

            val creds = credentialStore.load()
                ?: return@withContext HostConnectivityCheckResult(
                    connectionState = ClientConnectionState.OFFLINE,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = true,
                    hostAddressReachable = false,
                    tlsPinValid = false,
                    deviceAuthStatus = DeviceAuthCheckStatus.UNPAIRED,
                    userSessionStatus = if (userSessionStore.load() == null) UserSessionCheckStatus.LOGGED_OUT else UserSessionCheckStatus.UNKNOWN,
                    certPinStatus = CertificatePinStatus.NOT_CONFIGURED,
                    errorCode = "DEVICE_NOT_PAIRED",
                    safeMessage = "Wi-Fi aktif, namun perangkat Client belum dipairing dengan Host Posyandu.",
                    triggerReason = triggerReason,
                )

            if (creds.pairingStatus == PairingDeviceStatus.REVOKED || creds.pairingStatus == PairingDeviceStatus.REJECTED) {
                return@withContext HostConnectivityCheckResult(
                    connectionState = ClientConnectionState.AUTH_REQUIRED,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = true,
                    hostAddressReachable = false,
                    tlsPinValid = false,
                    deviceAuthStatus = DeviceAuthCheckStatus.REVOKED,
                    userSessionStatus = if (userSessionStore.load() == null) UserSessionCheckStatus.LOGGED_OUT else UserSessionCheckStatus.UNKNOWN,
                    certPinStatus = CertificatePinStatus.UNVERIFIED,
                    errorCode = "DEVICE_REVOKED",
                    safeMessage = "Akses perangkat Client telah dicabut atau ditolak. Lakukan pairing ulang di perangkat Host.",
                    triggerReason = triggerReason,
                )
            }

            val pinnedClient = try {
                PinnedHttpsClientFactory.buildPinnedClient(creds.pinnedCertFingerprintSha256)
            } catch (ex: TlsPinningException) {
                return@withContext HostConnectivityCheckResult(
                    connectionState = ClientConnectionState.CERTIFICATE_ERROR,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = true,
                    hostAddressReachable = false,
                    tlsPinValid = false,
                    deviceAuthStatus = DeviceAuthCheckStatus.UNKNOWN,
                    userSessionStatus = if (userSessionStore.load() == null) UserSessionCheckStatus.LOGGED_OUT else UserSessionCheckStatus.UNKNOWN,
                    certPinStatus = CertificatePinStatus.PIN_MISMATCH,
                    errorCode = "INVALID_PIN_CONFIG",
                    safeMessage = "Konfigurasi pin sertifikat TLS Host tidak valid. Tidak ada fallback HTTP.",
                    triggerReason = triggerReason,
                )
            }

            val baseUrl = "${HostServerConstants.PROTOCOL_SCHEME}://${creds.hostIp}:${creds.hostPort}${HostServerConstants.API_BASE_PATH}"

            // Langkah 1: Verifikasi jangkauan Host, TLS pinning SHA-256, dan status health JSON Host
            val healthResp = try {
                PinnedHttpsClientFactory.executeGet(
                    client = pinnedClient,
                    url = "$baseUrl/health",
                )
            } catch (ex: TlsPinningException) {
                return@withContext HostConnectivityCheckResult(
                    connectionState = ClientConnectionState.CERTIFICATE_ERROR,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = true,
                    hostAddressReachable = true,
                    tlsPinValid = false,
                    deviceAuthStatus = DeviceAuthCheckStatus.UNKNOWN,
                    userSessionStatus = if (userSessionStore.load() == null) UserSessionCheckStatus.LOGGED_OUT else UserSessionCheckStatus.UNKNOWN,
                    certPinStatus = CertificatePinStatus.PIN_MISMATCH,
                    errorCode = "TLS_CERTIFICATE_PIN_MISMATCH",
                    safeMessage = "Verifikasi sertifikat TLS Host gagal (fingerprint tidak cocok). Koneksi ditolak tanpa fallback HTTP.",
                    triggerReason = triggerReason,
                )
            } catch (ex: IOException) {
                return@withContext HostConnectivityCheckResult(
                    connectionState = ClientConnectionState.HOST_UNAVAILABLE,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = true,
                    hostAddressReachable = false,
                    tlsPinValid = false,
                    deviceAuthStatus = DeviceAuthCheckStatus.UNKNOWN,
                    userSessionStatus = if (userSessionStore.load() == null) UserSessionCheckStatus.LOGGED_OUT else UserSessionCheckStatus.UNKNOWN,
                    certPinStatus = CertificatePinStatus.UNVERIFIED,
                    errorCode = "HOST_UNREACHABLE",
                    safeMessage = "Wi-Fi aktif, tetapi Host (${creds.hostIp}:${creds.hostPort}) tidak dapat dijangkau.",
                    triggerReason = triggerReason,
                )
            }

            val healthJson = runCatching { JSONObject(healthResp.body) }.getOrNull()
            val hostHealthStatus = healthJson?.optString("status", "")?.uppercase()
            val healthCertFingerprint = healthJson?.optString("certFingerprintSha256", "")
            val normalizedPinned = HostCertificateManager.normalizeFingerprintHex(creds.pinnedCertFingerprintSha256)
            val normalizedHealthPin = HostCertificateManager.normalizeFingerprintHex(healthCertFingerprint.orEmpty())
            if (healthResp.statusCode !in 200..299 || healthJson == null || hostHealthStatus != "UP" ||
                (normalizedPinned != null && normalizedHealthPin != null && normalizedPinned != normalizedHealthPin)
            ) {
                val isCertBad = normalizedPinned != null && normalizedHealthPin != null && normalizedPinned != normalizedHealthPin
                return@withContext HostConnectivityCheckResult(
                    connectionState = if (isCertBad) ClientConnectionState.CERTIFICATE_ERROR else ClientConnectionState.HOST_UNAVAILABLE,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = true,
                    hostAddressReachable = true,
                    tlsPinValid = !isCertBad,
                    deviceAuthStatus = DeviceAuthCheckStatus.UNKNOWN,
                    userSessionStatus = if (userSessionStore.load() == null) UserSessionCheckStatus.LOGGED_OUT else UserSessionCheckStatus.UNKNOWN,
                    certPinStatus = if (isCertBad) CertificatePinStatus.PIN_MISMATCH else CertificatePinStatus.PINNED_OK,
                    errorCode = if (isCertBad) "TLS_CERTIFICATE_PIN_MISMATCH" else "HOST_HEALTH_UNAVAILABLE",
                    safeMessage = if (isCertBad) {
                        "Fingerprint sertifikat pada respons Host tidak sesuai pin."
                    } else {
                        "Server Host merespons namun layanan belum siap (${healthResp.statusCode})."
                    },
                    triggerReason = triggerReason,
                )
            }
            val hostTimeEpochMs = healthJson.optLong("serverTimeEpochMs").takeIf { it > 0L }

            // Langkah 2: Verifikasi token perangkat Client (/api/v1/client/status)
            val deviceResp = try {
                PinnedHttpsClientFactory.executeGet(
                    client = pinnedClient,
                    url = "$baseUrl/client/status",
                    headers = mapOf("Authorization" to "Bearer ${creds.accessToken}"),
                )
            } catch (ex: TlsPinningException) {
                return@withContext certMismatchResult(now, triggerReason)
            } catch (ex: IOException) {
                return@withContext hostUnavailableAfterPing(now, creds, triggerReason)
            }

            val deviceJson = runCatching { JSONObject(deviceResp.body) }.getOrNull()
            if (deviceResp.statusCode == 401 || deviceResp.statusCode == 403) {
                val code = deviceJson?.optString("error", "DEVICE_AUTH_FAILED") ?: "DEVICE_AUTH_FAILED"
                val isRevoked = code == "DEVICE_REVOKED" || deviceResp.statusCode == 403
                if (isRevoked) {
                    credentialStore.save(creds.copy(pairingStatus = PairingDeviceStatus.REVOKED, lastVerifiedAtEpochMs = now))
                }
                return@withContext HostConnectivityCheckResult(
                    connectionState = ClientConnectionState.AUTH_REQUIRED,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = true,
                    hostAddressReachable = true,
                    tlsPinValid = true,
                    deviceAuthStatus = if (isRevoked) DeviceAuthCheckStatus.REVOKED else DeviceAuthCheckStatus.TOKEN_INVALID_OR_EXPIRED,
                    userSessionStatus = if (userSessionStore.load() == null) UserSessionCheckStatus.LOGGED_OUT else UserSessionCheckStatus.UNKNOWN,
                    certPinStatus = CertificatePinStatus.PINNED_OK,
                    hostTimeEpochMs = hostTimeEpochMs,
                    errorCode = code,
                    safeMessage = if (isRevoked) {
                        "Perangkat Client telah dicabut atau ditolak oleh Host ($code)."
                    } else {
                        "Token perangkat Client tidak valid atau kedaluwarsa ($code). Refresh token atau pairing ulang diperlukan."
                    },
                    triggerReason = triggerReason,
                )
            }
            if (deviceResp.statusCode !in 200..299 || deviceJson == null) {
                return@withContext hostUnavailableAfterPing(now, creds, triggerReason)
            }

            val reportedHostUuid = deviceJson.optString("hostUuid", "").trim().takeIf {
                it.isNotEmpty() && it != "null"
            }
            if (reportedHostUuid != null && reportedHostUuid != creds.hostUuid) {
                return@withContext HostConnectivityCheckResult(
                    connectionState = ClientConnectionState.CERTIFICATE_ERROR,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = true,
                    hostAddressReachable = true,
                    tlsPinValid = false,
                    deviceAuthStatus = DeviceAuthCheckStatus.UNKNOWN,
                    userSessionStatus = if (userSessionStore.load() == null) UserSessionCheckStatus.LOGGED_OUT else UserSessionCheckStatus.UNKNOWN,
                    certPinStatus = CertificatePinStatus.PIN_MISMATCH,
                    hostTimeEpochMs = hostTimeEpochMs,
                    errorCode = "HOST_IDENTITY_MISMATCH",
                    safeMessage = "Identitas Host tidak cocok dengan perangkat yang dipairing. Koneksi dihentikan demi keamanan.",
                    triggerReason = triggerReason,
                    reportedHostUuid = reportedHostUuid,
                )
            }

            val latestHostCursor = if (deviceJson.has("latestJournalCursor") && !deviceJson.isNull("latestJournalCursor")) {
                deviceJson.optLong("latestJournalCursor", -1L).takeIf { it >= 0L }
            } else {
                null
            }
            val hostSyncEpoch = deviceJson.optString("hostSyncEpoch", "").trim().takeIf {
                it.isNotEmpty() && it != "null"
            }

            // Langkah 3: Verifikasi token sesi pengguna aktif (/api/v1/user-auth/me)
            val activeSession = userSessionStore.load()
            if (activeSession == null) {
                return@withContext HostConnectivityCheckResult(
                    connectionState = ClientConnectionState.AUTH_REQUIRED,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = true,
                    hostAddressReachable = true,
                    tlsPinValid = true,
                    deviceAuthStatus = DeviceAuthCheckStatus.VALID,
                    userSessionStatus = UserSessionCheckStatus.LOGGED_OUT,
                    certPinStatus = CertificatePinStatus.PINNED_OK,
                    hostTimeEpochMs = hostTimeEpochMs,
                    errorCode = "MISSING_USER_SESSION",
                    safeMessage = "Host terjangkau & perangkat valid, tetapi belum ada kader yang login.",
                    triggerReason = triggerReason,
                    reportedHostUuid = reportedHostUuid,
                    latestHostCursor = latestHostCursor,
                    hostSyncEpoch = hostSyncEpoch,
                )
            }
            if (activeSession.expiresAtEpochMs <= now) {
                return@withContext HostConnectivityCheckResult(
                    connectionState = ClientConnectionState.AUTH_REQUIRED,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = true,
                    hostAddressReachable = true,
                    tlsPinValid = true,
                    deviceAuthStatus = DeviceAuthCheckStatus.VALID,
                    userSessionStatus = UserSessionCheckStatus.EXPIRED_OR_INVALID,
                    certPinStatus = CertificatePinStatus.PINNED_OK,
                    hostTimeEpochMs = hostTimeEpochMs,
                    errorCode = "USER_SESSION_EXPIRED",
                    safeMessage = "Sesi kader telah kedaluwarsa. Login ulang diperlukan sebelum sinkronisasi.",
                    triggerReason = triggerReason,
                    reportedHostUuid = reportedHostUuid,
                    latestHostCursor = latestHostCursor,
                    hostSyncEpoch = hostSyncEpoch,
                )
            }

            val userResp = try {
                PinnedHttpsClientFactory.executeGet(
                    client = pinnedClient,
                    url = "$baseUrl/user-auth/me",
                    headers = mapOf(
                        "Authorization" to "Bearer ${creds.accessToken}",
                        UserAuthAccountManager.HEADER_USER_SESSION_TOKEN to activeSession.sessionToken,
                    ),
                )
            } catch (ex: TlsPinningException) {
                return@withContext certMismatchResult(now, triggerReason)
            } catch (ex: IOException) {
                return@withContext hostUnavailableAfterPing(now, creds, triggerReason)
            }

            val userJson = runCatching { JSONObject(userResp.body) }.getOrNull()
            if (userResp.statusCode == 401 || userResp.statusCode == 403 || userJson == null) {
                val errCode = userJson?.optString("error", "USER_SESSION_INVALID") ?: "USER_SESSION_INVALID"
                return@withContext HostConnectivityCheckResult(
                    connectionState = ClientConnectionState.AUTH_REQUIRED,
                    checkedAtEpochMs = now,
                    wifiOrLanAvailable = true,
                    hostAddressReachable = true,
                    tlsPinValid = true,
                    deviceAuthStatus = DeviceAuthCheckStatus.VALID,
                    userSessionStatus = UserSessionCheckStatus.EXPIRED_OR_INVALID,
                    certPinStatus = CertificatePinStatus.PINNED_OK,
                    hostTimeEpochMs = hostTimeEpochMs,
                    errorCode = errCode,
                    safeMessage = "Sesi pengguna di Host tidak lagi valid atau telah dicabut ($errCode).",
                    triggerReason = triggerReason,
                    reportedHostUuid = reportedHostUuid,
                    latestHostCursor = latestHostCursor,
                    hostSyncEpoch = hostSyncEpoch,
                )
            }

            if (userResp.statusCode !in 200..299 || userJson.optString("userId", "").isBlank()) {
                return@withContext hostUnavailableAfterPing(now, creds, triggerReason)
            }

            return@withContext HostConnectivityCheckResult(
                connectionState = ClientConnectionState.ONLINE,
                checkedAtEpochMs = now,
                wifiOrLanAvailable = true,
                hostAddressReachable = true,
                tlsPinValid = true,
                deviceAuthStatus = DeviceAuthCheckStatus.VALID,
                userSessionStatus = UserSessionCheckStatus.VALID,
                certPinStatus = CertificatePinStatus.PINNED_OK,
                hostTimeEpochMs = hostTimeEpochMs,
                errorCode = null,
                safeMessage = "Terhubung aman ke Host (${creds.hostIp}:${creds.hostPort}) via HTTPS TLS & autentikasi ganda.",
                triggerReason = triggerReason,
                reportedHostUuid = reportedHostUuid,
                latestHostCursor = latestHostCursor,
                hostSyncEpoch = hostSyncEpoch,
            )
        }

    private fun certMismatchResult(now: Long, triggerReason: String) = HostConnectivityCheckResult(
        connectionState = ClientConnectionState.CERTIFICATE_ERROR,
        checkedAtEpochMs = now,
        wifiOrLanAvailable = true,
        hostAddressReachable = true,
        tlsPinValid = false,
        deviceAuthStatus = DeviceAuthCheckStatus.UNKNOWN,
        userSessionStatus = UserSessionCheckStatus.UNKNOWN,
        certPinStatus = CertificatePinStatus.PIN_MISMATCH,
        errorCode = "TLS_CERTIFICATE_PIN_MISMATCH",
        safeMessage = "Verifikasi sertifikat TLS Host gagal saat validasi token.",
        triggerReason = triggerReason,
    )

    private fun hostUnavailableAfterPing(
        now: Long,
        creds: ClientCredentialRecord,
        triggerReason: String,
    ) = HostConnectivityCheckResult(
        connectionState = ClientConnectionState.HOST_UNAVAILABLE,
        checkedAtEpochMs = now,
        wifiOrLanAvailable = true,
        hostAddressReachable = false,
        tlsPinValid = false,
        deviceAuthStatus = DeviceAuthCheckStatus.UNKNOWN,
        userSessionStatus = UserSessionCheckStatus.UNKNOWN,
        certPinStatus = CertificatePinStatus.UNVERIFIED,
        errorCode = "HOST_CONNECTION_LOST",
        safeMessage = "Koneksi ke Host (${creds.hostIp}:${creds.hostPort}) terputus saat verifikasi.",
        triggerReason = triggerReason,
    )
}
