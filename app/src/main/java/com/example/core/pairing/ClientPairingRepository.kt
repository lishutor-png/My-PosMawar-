package com.example.core.pairing

import android.content.Context
import android.os.Build
import com.example.core.hostserver.HostServerConstants
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientDeviceStateEntity
import com.example.data.local.client.entity.ClientSyncLogEntity
import com.example.data.local.common.IdGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject

sealed class ClientPairingStepOutcome {
    data class WaitingHostApproval(
        val pairingRequestId: String,
        val clientDeviceId: String,
        val pollSecret: String,
        val hostPayload: HostPairingQrPayload,
    ) : ClientPairingStepOutcome()

    data class Paired(val credentials: ClientCredentialRecord) : ClientPairingStepOutcome()
    data class Rejected(val reason: String) : ClientPairingStepOutcome()
    data class Failed(val code: String, val message: String) : ClientPairingStepOutcome()
}

/**
 * Repositori sisi Client untuk pairing QR aman ke Host PosMawar:
 * - Memvalidasi format & masa berlaku QR Koneksi Host (menolak QR peserta `POSMAWAR:PID`).
 * - Menghubungi Host wajib melalui HTTPS dengan pin SHA-256 sertifikat dari QR.
 * - Mengirim permintaan pairing lalu polling hingga disetujui kader Host.
 * - Menyimpan kredensial (`client_device_id`, access & refresh token, cert pin) terenkripsi
 *   AndroidKeyStore serta memperbarui metadata koneksi `client_device_state` di DB Client.
 */
class ClientPairingRepository(
    private val clientDatabase: PosMawarClientDatabase,
    private val credentialStore: ClientSecureCredentialStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val deviceNameProvider: () -> String = {
        "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}".trim().ifEmpty { "Perangkat Android" }
    },
    private val deviceModelProvider: () -> String = { Build.MODEL.orEmpty().ifEmpty { "Android" } },
    private val osVersionProvider: () -> String = { "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT}" },
) {
    constructor(context: Context) : this(
        clientDatabase = PosMawarDatabaseManager.getInstance(context).clientDatabase,
        credentialStore = ClientSecureCredentialStore(context),
    ) {
        PinnedHttpsClientFactory.configureLocalNetworkContext(context.applicationContext)
    }

    private val _uiState = MutableStateFlow(buildUiSnapshotFromStore())
    val uiState: StateFlow<ClientPairingUiSnapshot> = _uiState.asStateFlow()

    fun observeClientDeviceState(): Flow<ClientDeviceStateEntity?> {
        return clientDatabase.clientLocalDao().observeClientDeviceState()
    }

    fun reloadFromStorage(): ClientPairingUiSnapshot {
        val snap = buildUiSnapshotFromStore()
        _uiState.value = snap
        return snap
    }

    suspend fun startPairingFromQrText(
        rawQrText: String,
        customDeviceName: String? = null,
    ): ClientPairingStepOutcome = withContext(Dispatchers.IO) {
        val now = clock()
        when (val parsed = HostPairingQrCodec.parseAndValidate(rawQrText, nowEpochMs = now)) {
            is HostQrParseResult.Invalid -> {
                _uiState.update {
                    it.copy(
                        isWaitingApproval = false,
                        errorMessage = parsed.reason,
                        statusMessage = null,
                    )
                }
                return@withContext ClientPairingStepOutcome.Failed(
                    code = parsed.code.name,
                    message = parsed.reason,
                )
            }

            is HostQrParseResult.Valid -> {
                val payload = parsed.payload
                return@withContext submitRequestToHost(payload, customDeviceName)
            }
        }
    }

    suspend fun submitRequestToHost(
        payload: HostPairingQrPayload,
        customDeviceName: String? = null,
    ): ClientPairingStepOutcome = withContext(Dispatchers.IO) {
        val baseUrl = "${HostServerConstants.PROTOCOL_SCHEME}://${payload.ipAddress}:${payload.port}"
        val pinnedClient = try {
            PinnedHttpsClientFactory.buildPinnedClient(payload.certFingerprintSha256)
        } catch (ex: TlsPinningException) {
            _uiState.update { it.copy(errorMessage = ex.message, isWaitingApproval = false) }
            return@withContext ClientPairingStepOutcome.Failed("INVALID_PIN", ex.message)
        }

        val reqJson = JSONObject().apply {
            put("invitationId", payload.invitationId)
            put("inviteToken", payload.inviteToken)
            put("deviceName", customDeviceName?.trim()?.takeIf { it.isNotEmpty() } ?: deviceNameProvider())
            put("deviceModel", deviceModelProvider())
            put("osVersion", osVersionProvider())
            put("appVersion", "1.0")
        }.toString()

        val response = try {
            PinnedHttpsClientFactory.executePostJson(
                client = pinnedClient,
                url = "$baseUrl${HostServerConstants.API_BASE_PATH}/pairing/request",
                jsonBody = reqJson,
            )
        } catch (ex: TlsPinningException) {
            _uiState.update {
                it.copy(
                    isWaitingApproval = false,
                    errorMessage = ex.message,
                    statusMessage = null,
                )
            }
            return@withContext ClientPairingStepOutcome.Failed("TLS_PIN_MISMATCH", ex.message)
        } catch (ex: Exception) {
            val msg = PinnedHttpsClientFactory.formatConnectionFailureMessage(
                targetIp = payload.ipAddress,
                targetPort = payload.port,
                ex = ex,
            )
            _uiState.update { it.copy(isWaitingApproval = false, errorMessage = msg) }
            return@withContext ClientPairingStepOutcome.Failed("CONNECTION_FAILED", msg)
        }

        val respObj = runCatching { JSONObject(response.body) }.getOrNull()
        if (response.statusCode !in 200..299 || respObj == null) {
            val errCode = respObj?.optString("error", "PAIRING_REJECTED") ?: "PAIRING_REJECTED"
            val errMsg = respObj?.optString("message", "Permintaan pairing ditolak oleh Host (${response.statusCode}).")
                ?: "Permintaan pairing ditolak."
            _uiState.update { it.copy(isWaitingApproval = false, errorMessage = errMsg, statusMessage = null) }
            return@withContext ClientPairingStepOutcome.Failed(errCode, errMsg)
        }

        val requestId = respObj.getString("pairingRequestId")
        val clientDeviceId = respObj.getString("clientDeviceId")
        val pollSecret = respObj.getString("pollSecret")

        _uiState.update {
            it.copy(
                isWaitingApproval = true,
                errorMessage = null,
                statusMessage = "Permintaan dikirim (ID: ${clientDeviceId.take(8)}…). Menunggu persetujuan kader di perangkat Host.",
            )
        }

        ClientPairingStepOutcome.WaitingHostApproval(
            pairingRequestId = requestId,
            clientDeviceId = clientDeviceId,
            pollSecret = pollSecret,
            hostPayload = payload,
        )
    }

    suspend fun diagnoseClientPairingTarget(rawQrText: String): PairingDiagnosticReport = withContext(Dispatchers.IO) {
        val now = clock()
        when (val parsed = HostPairingQrCodec.parseAndValidate(rawQrText, nowEpochMs = now)) {
            is HostQrParseResult.Invalid -> {
                PairingDiagnosticReport(
                    ok = false,
                    summaryTitle = "QR Pairing tidak valid (${parsed.code.name})",
                    detailMessage = parsed.reason,
                    stepNetworkOk = false,
                    stepTcpOk = false,
                    stepTlsHealthOk = false,
                )
            }
            is HostQrParseResult.Valid -> {
                PinnedHttpsClientFactory.diagnoseHostReachability(parsed.payload)
            }
        }
    }

    suspend fun pollOnce(
        waiting: ClientPairingStepOutcome.WaitingHostApproval,
    ): ClientPairingStepOutcome = withContext(Dispatchers.IO) {
        val payload = waiting.hostPayload
        val baseUrl = "${HostServerConstants.PROTOCOL_SCHEME}://${payload.ipAddress}:${payload.port}"
        val pinnedClient = PinnedHttpsClientFactory.buildPinnedClient(payload.certFingerprintSha256)

        val response = try {
            PinnedHttpsClientFactory.executeGet(
                client = pinnedClient,
                url = "$baseUrl${HostServerConstants.API_BASE_PATH}/pairing/status/${waiting.pairingRequestId}",
                headers = mapOf(HEADER_PAIRING_POLL_TOKEN to waiting.pollSecret),
            )
        } catch (ex: TlsPinningException) {
            _uiState.update { it.copy(isWaitingApproval = false, errorMessage = ex.message) }
            return@withContext ClientPairingStepOutcome.Failed("TLS_PIN_MISMATCH", ex.message)
        } catch (ex: Exception) {
            return@withContext ClientPairingStepOutcome.Failed(
                "POLL_NETWORK_ERROR",
                "Menunggu sambungan HTTPS ke Host: ${ex.message ?: "gangguan jaringan"}",
            )
        }

        val json = runCatching { JSONObject(response.body) }.getOrNull()
        if (response.statusCode !in 200..299 || json == null) {
            val code = json?.optString("error", "POLL_FAILED") ?: "POLL_FAILED"
            val msg = json?.optString("message", "Gagal memeriksa status pairing.") ?: "Gagal memeriksa status pairing."
            return@withContext withLockFail(code, msg)
        }

        return@withContext when (val statusStr = json.optString("status", "")) {
            PairingDeviceStatus.PENDING.name -> waiting

            PairingDeviceStatus.REJECTED.name -> {
                val reason = json.optString("message", "Permintaan perangkat ditolak oleh Host.")
                _uiState.update {
                    it.copy(isWaitingApproval = false, errorMessage = reason, statusMessage = null)
                }
                ClientPairingStepOutcome.Rejected(reason)
            }

            PairingDeviceStatus.REVOKED.name -> {
                val reason = json.optString("message", "Akses perangkat dicabut oleh Host.")
                _uiState.update {
                    it.copy(isWaitingApproval = false, errorMessage = reason, statusMessage = null)
                }
                ClientPairingStepOutcome.Rejected(reason)
            }

            PairingDeviceStatus.ACTIVE.name, PairingDeviceStatus.APPROVED.name -> {
                val now = clock()
                val creds = ClientCredentialRecord(
                    clientDeviceId = json.getString("clientDeviceId"),
                    hostUuid = json.getString("hostUuid"),
                    hostName = json.optString("hostName", payload.hostName),
                    hostIp = payload.ipAddress,
                    hostPort = payload.port,
                    pinnedCertFingerprintSha256 = payload.certFingerprintSha256,
                    accessToken = json.getString("accessToken"),
                    accessTokenExpiresAtEpochMs = json.getLong("accessTokenExpiresAtEpochMs"),
                    refreshToken = json.getString("refreshToken"),
                    refreshTokenExpiresAtEpochMs = json.getLong("refreshTokenExpiresAtEpochMs"),
                    pairingStatus = PairingDeviceStatus.ACTIVE,
                    pairedAtEpochMs = now,
                    lastVerifiedAtEpochMs = now,
                )
                persistPairedCredentials(creds)
                ClientPairingStepOutcome.Paired(creds)
            }

            else -> {
                ClientPairingStepOutcome.Failed("UNKNOWN_STATUS", "Status pairing tidak dikenal: $statusStr")
            }
        }
    }

    suspend fun awaitHostApproval(
        waiting: ClientPairingStepOutcome.WaitingHostApproval,
        timeoutMs: Long = 120_000L,
        pollIntervalMs: Long = 1_500L,
    ): ClientPairingStepOutcome {
        val deadline = clock() + timeoutMs
        while (clock() < deadline) {
            when (val res = pollOnce(waiting)) {
                is ClientPairingStepOutcome.WaitingHostApproval -> delay(pollIntervalMs)
                else -> return res
            }
        }
        val msg = "Waktu tunggu persetujuan kader Host habis."
        _uiState.update { it.copy(isWaitingApproval = false, errorMessage = msg) }
        return ClientPairingStepOutcome.Failed("APPROVAL_TIMEOUT", msg)
    }

    suspend fun verifyConnectionStatus(): Result<ClientPairingUiSnapshot> = withContext(Dispatchers.IO) {
        val current = credentialStore.load()
            ?: return@withContext Result.failure(IllegalStateException("Perangkat Client belum dipasangkan ke Host."))
        val baseUrl = "${HostServerConstants.PROTOCOL_SCHEME}://${current.hostIp}:${current.hostPort}"
        val pinnedClient = PinnedHttpsClientFactory.buildPinnedClient(current.pinnedCertFingerprintSha256)

        val statusRes = runCatching {
            PinnedHttpsClientFactory.executeGet(
                client = pinnedClient,
                url = "$baseUrl${HostServerConstants.API_BASE_PATH}/client/status",
                headers = mapOf("Authorization" to "Bearer ${current.accessToken}"),
            )
        }.getOrElse { ex ->
            _uiState.update { it.copy(errorMessage = ex.message) }
            return@withContext Result.failure(ex)
        }

        val now = clock()
        if (statusRes.statusCode == 200) {
            val updated = current.copy(
                pairingStatus = PairingDeviceStatus.ACTIVE,
                lastVerifiedAtEpochMs = now,
            )
            credentialStore.save(updated)
            val snap = buildUiSnapshotFromStore(statusMsg = "Terhubung aman melalui HTTPS TLS ke Host.")
            _uiState.value = snap
            return@withContext Result.success(snap)
        }

        val errJson = runCatching { JSONObject(statusRes.body) }.getOrNull()
        val errCode = errJson?.optString("error", "")
        if (statusRes.statusCode == 403 && errCode == "DEVICE_REVOKED") {
            val revokedRecord = current.copy(
                pairingStatus = PairingDeviceStatus.REVOKED,
                lastVerifiedAtEpochMs = now,
            )
            credentialStore.save(revokedRecord)
            val snap = buildUiSnapshotFromStore(errorMsg = "Akses perangkat telah dicabut oleh perangkat Host.")
            _uiState.value = snap
            return@withContext Result.failure(PairingSecurityException("DEVICE_REVOKED", snap.errorMessage!!))
        }

        val msg = errJson?.optString("message", "Status token ditolak (${statusRes.statusCode}).")
            ?: "Status token ditolak (${statusRes.statusCode})."
        _uiState.update { it.copy(errorMessage = msg) }
        Result.failure(PairingSecurityException(errCode ?: "AUTH_ERROR", msg))
    }

    suspend fun refreshAccessToken(): Result<ClientCredentialRecord> = withContext(Dispatchers.IO) {
        val current = credentialStore.load()
            ?: return@withContext Result.failure(IllegalStateException("Belum ada kredensial Client tersimpan."))
        val baseUrl = "${HostServerConstants.PROTOCOL_SCHEME}://${current.hostIp}:${current.hostPort}"
        val pinnedClient = PinnedHttpsClientFactory.buildPinnedClient(current.pinnedCertFingerprintSha256)

        val bodyJson = JSONObject().apply {
            put("clientDeviceId", current.clientDeviceId)
            put("refreshToken", current.refreshToken)
        }.toString()

        val resp = runCatching {
            PinnedHttpsClientFactory.executePostJson(
                client = pinnedClient,
                url = "$baseUrl${HostServerConstants.API_BASE_PATH}/auth/refresh",
                jsonBody = bodyJson,
            )
        }.getOrElse { ex ->
            _uiState.update { it.copy(errorMessage = ex.message) }
            return@withContext Result.failure(ex)
        }

        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            val code = json?.optString("error", "REFRESH_FAILED") ?: "REFRESH_FAILED"
            val msg = json?.optString("message", "Gagal memperbarui token akses.") ?: "Gagal memperbarui token akses."
            if (code == "DEVICE_REVOKED") {
                credentialStore.save(current.copy(pairingStatus = PairingDeviceStatus.REVOKED))
                _uiState.value = buildUiSnapshotFromStore(errorMsg = msg)
            } else {
                _uiState.update { it.copy(errorMessage = msg) }
            }
            return@withContext Result.failure(PairingSecurityException(code, msg))
        }

        val now = clock()
        val updated = current.copy(
            accessToken = json.getString("accessToken"),
            accessTokenExpiresAtEpochMs = json.getLong("accessTokenExpiresAtEpochMs"),
            refreshToken = json.getString("refreshToken"),
            refreshTokenExpiresAtEpochMs = json.getLong("refreshTokenExpiresAtEpochMs"),
            pairingStatus = PairingDeviceStatus.ACTIVE,
            lastVerifiedAtEpochMs = now,
        )
        credentialStore.save(updated)
        _uiState.value = buildUiSnapshotFromStore(statusMsg = "Token akses & refresh token berhasil dirotasi.")
        Result.success(updated)
    }

    /**
     * Memperbarui alamat IP / port Host ketika IP router/hotspot berubah tanpa menghapus token pairing,
     * sesi pengguna, atau antrean mutasi offline. Tetap mewajibkan HTTPS + pin SHA-256 TLS + kecocokan `hostUuid`.
     */
    suspend fun updateHostAddress(
        newHostIp: String,
        newHostPort: Int? = null,
    ): Result<ClientPairingUiSnapshot> = withContext(Dispatchers.IO) {
        val current = credentialStore.load()
            ?: return@withContext Result.failure(IllegalStateException("Perangkat Client belum dipasangkan ke Host."))
        if (current.pairingStatus == PairingDeviceStatus.REVOKED || current.pairingStatus == PairingDeviceStatus.REJECTED) {
            return@withContext Result.failure(
                PairingSecurityException("DEVICE_REVOKED", "Akses perangkat sudah dicabut. Pairing ulang diperlukan."),
            )
        }

        val cleanIp = newHostIp.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore(":")
            .trim()
        if (cleanIp.isEmpty() || cleanIp.any { it.isWhitespace() }) {
            val msg = "Alamat IP Host baru tidak valid."
            _uiState.update { it.copy(errorMessage = msg) }
            return@withContext Result.failure(IllegalArgumentException(msg))
        }
        val targetPort = newHostPort ?: current.hostPort
        if (targetPort !in HostServerConstants.MIN_PORT..HostServerConstants.MAX_PORT) {
            val msg = "Port Host harus di antara ${HostServerConstants.MIN_PORT}–${HostServerConstants.MAX_PORT}."
            _uiState.update { it.copy(errorMessage = msg) }
            return@withContext Result.failure(IllegalArgumentException(msg))
        }

        val baseUrl = "${HostServerConstants.PROTOCOL_SCHEME}://$cleanIp:$targetPort${HostServerConstants.API_BASE_PATH}"
        val pinnedClient = runCatching {
            PinnedHttpsClientFactory.buildPinnedClient(current.pinnedCertFingerprintSha256)
        }.getOrElse { ex ->
            val msg = ex.message ?: "Konfigurasi pin sertifikat TLS tidak valid."
            _uiState.update { it.copy(errorMessage = msg) }
            return@withContext Result.failure(ex)
        }

        // 1. Verifikasi endpoint /host/info menggunakan SHA-256 cert pin yang sudah dipercaya dan cocokan hostUuid
        val infoResp = try {
            PinnedHttpsClientFactory.executeGet(client = pinnedClient, url = "$baseUrl/host/info")
        } catch (ex: TlsPinningException) {
            val msg = "Sertifikat TLS Host di alamat $cleanIp:$targetPort tidak cocok pin yang dipercaya. Alamat ditolak."
            _uiState.update { it.copy(errorMessage = msg) }
            return@withContext Result.failure(ex)
        } catch (ex: Exception) {
            val msg = PinnedHttpsClientFactory.formatConnectionFailureMessage(cleanIp, targetPort, ex)
            _uiState.update { it.copy(errorMessage = msg) }
            return@withContext Result.failure(ex)
        }

        val infoJson = runCatching { JSONObject(infoResp.body) }.getOrNull()
        val targetHostUuid = infoJson?.optString("hostId", "")?.trim().orEmpty()
        if (infoResp.statusCode !in 200..299 || targetHostUuid.isBlank()) {
            val msg = "Host pada $cleanIp:$targetPort tidak memberikan identitas yang valid."
            _uiState.update { it.copy(errorMessage = msg) }
            return@withContext Result.failure(IllegalStateException(msg))
        }
        if (targetHostUuid != current.hostUuid) {
            val msg = "Alamat $cleanIp:$targetPort mengarah ke Host lain (hostUuid berbeda). Pairing lokal dipertahankan."
            _uiState.update { it.copy(errorMessage = msg) }
            return@withContext Result.failure(PairingSecurityException("HOST_IDENTITY_MISMATCH", msg))
        }

        // 2. Verifikasi token perangkat di alamat Host baru (/client/status)
        val statusResp = try {
            PinnedHttpsClientFactory.executeGet(
                client = pinnedClient,
                url = "$baseUrl/client/status",
                headers = mapOf("Authorization" to "Bearer ${current.accessToken}"),
            )
        } catch (ex: TlsPinningException) {
            val msg = "Sertifikat TLS gagal diverifikasi ulang saat pindah alamat."
            _uiState.update { it.copy(errorMessage = msg) }
            return@withContext Result.failure(ex)
        } catch (ex: Exception) {
            val msg = "Alamat Host $cleanIp:$targetPort merespons, namun verifikasi token gagal: ${ex.message ?: "gangguan jaringan"}"
            _uiState.update { it.copy(errorMessage = msg) }
            return@withContext Result.failure(ex)
        }

        val now = clock()
        if (statusResp.statusCode == 403 || statusResp.statusCode == 401) {
            val errJson = runCatching { JSONObject(statusResp.body) }.getOrNull()
            val errCode = errJson?.optString("error", "DEVICE_AUTH_FAILED") ?: "DEVICE_AUTH_FAILED"
            if (errCode == "DEVICE_REVOKED" || statusResp.statusCode == 403) {
                credentialStore.save(current.copy(pairingStatus = PairingDeviceStatus.REVOKED, lastVerifiedAtEpochMs = now))
            }
            val msg = errJson?.optString("message", "Token perangkat ditolak oleh Host ($errCode).")
                ?: "Token perangkat ditolak oleh Host ($errCode)."
            _uiState.value = buildUiSnapshotFromStore(errorMsg = msg)
            return@withContext Result.failure(PairingSecurityException(errCode, msg))
        }
        if (statusResp.statusCode !in 200..299) {
            val msg = "Host pada $cleanIp:$targetPort menolak verifikasi status (${statusResp.statusCode})."
            _uiState.update { it.copy(errorMessage = msg) }
            return@withContext Result.failure(IllegalStateException(msg))
        }

        val updatedCreds = current.copy(
            hostIp = cleanIp,
            hostPort = targetPort,
            pairingStatus = PairingDeviceStatus.ACTIVE,
            lastVerifiedAtEpochMs = now,
        )
        credentialStore.save(updatedCreds)
        val existingState = clientDatabase.clientLocalDao().getClientDeviceState()
        clientDatabase.clientLocalDao().saveClientDeviceState(
            (existingState ?: ClientDeviceStateEntity(updatedAt = now)).copy(
                stateId = "singleton_client_state",
                clientDeviceId = updatedCreds.clientDeviceId,
                pairedHostDeviceId = updatedCreds.hostUuid,
                pairedHostIp = cleanIp,
                pairedHostPort = targetPort,
                lastConnectedAt = now,
                lastCheckedAt = now,
                lastCertStatus = "PINNED_OK",
                updatedAt = now,
            ),
        )
        runCatching {
            clientDatabase.clientLocalDao().insertClientSyncLog(
                ClientSyncLogEntity(
                    logId = IdGenerator.newPermanentId("cslog"),
                    clientDeviceId = updatedCreds.clientDeviceId,
                    connectionStatus = existingState?.connectionStatus,
                    outcome = "HOST_ADDRESS_UPDATED",
                    message = "Alamat Host diperbarui aman ke https://$cleanIp:$targetPort (hostUuid & pin TLS terverifikasi tanpa pairing ulang).",
                    loggedAt = now,
                ),
            )
        }
        val snap = buildUiSnapshotFromStore(
            statusMsg = "Alamat Host berhasil diperbarui ke $cleanIp:$targetPort tanpa perlu pairing ulang.",
        )
        _uiState.value = snap
        Result.success(snap)
    }

    suspend fun clearLocalPairingCredentials() = withContext(Dispatchers.IO) {
        credentialStore.clear()
        clientDatabase.clientLocalDao().clearClientDeviceState()
        _uiState.value = ClientPairingUiSnapshot(
            statusMessage = "Kredensial pairing lokal telah dihapus dari perangkat ini.",
        )
    }

    private suspend fun persistPairedCredentials(creds: ClientCredentialRecord) {
        credentialStore.save(creds)
        val existing = clientDatabase.clientLocalDao().getClientDeviceState()
        clientDatabase.clientLocalDao().saveClientDeviceState(
            (existing ?: ClientDeviceStateEntity(updatedAt = creds.pairedAtEpochMs)).copy(
                stateId = "singleton_client_state",
                clientDeviceId = creds.clientDeviceId,
                pairedHostDeviceId = creds.hostUuid,
                pairedHostIp = creds.hostIp,
                pairedHostPort = creds.hostPort,
                connectionStatus = com.example.data.local.common.DatabaseConstants.ClientConnectionStatus.AUTH_REQUIRED,
                lastConnectedAt = creds.pairedAtEpochMs,
                lastCheckedAt = creds.pairedAtEpochMs,
                lastAuthStatus = "DEVICE_VALID_USER_REQUIRED",
                lastCertStatus = "PINNED_OK",
                lastSyncEpochMs = creds.pairedAtEpochMs,
                updatedAt = creds.pairedAtEpochMs,
            ),
        )
        runCatching {
            clientDatabase.clientLocalDao().insertClientSyncLog(
                ClientSyncLogEntity(
                    logId = IdGenerator.newPermanentId("cslog"),
                    clientDeviceId = creds.clientDeviceId,
                    connectionStatus = com.example.data.local.common.DatabaseConstants.ClientConnectionStatus.AUTH_REQUIRED,
                    outcome = "PAIRED",
                    message = "Perangkat Client (${creds.clientDeviceId.take(8)}…) terhubung aman via HTTPS ke Host ${creds.hostIp}:${creds.hostPort}",
                    loggedAt = creds.pairedAtEpochMs,
                ),
            )
        }
        _uiState.value = buildUiSnapshotFromStore(statusMsg = "Perangkat berhasil dipasangkan dan kredensial tersimpan aman.")
    }

    private fun buildUiSnapshotFromStore(
        statusMsg: String? = null,
        errorMsg: String? = null,
    ): ClientPairingUiSnapshot {
        val creds = credentialStore.load() ?: return ClientPairingUiSnapshot(
            statusMessage = statusMsg,
            errorMessage = errorMsg,
        )
        return ClientPairingUiSnapshot(
            isPaired = creds.pairingStatus == PairingDeviceStatus.ACTIVE,
            pairingStatus = creds.pairingStatus,
            clientDeviceId = creds.clientDeviceId,
            hostUuid = creds.hostUuid,
            hostName = creds.hostName,
            hostIp = creds.hostIp,
            hostPort = creds.hostPort,
            pinnedCertFingerprintSha256 = creds.pinnedCertFingerprintSha256,
            accessTokenExpiresAtEpochMs = creds.accessTokenExpiresAtEpochMs,
            refreshTokenExpiresAtEpochMs = creds.refreshTokenExpiresAtEpochMs,
            lastVerifiedAtEpochMs = creds.lastVerifiedAtEpochMs,
            isWaitingApproval = false,
            statusMessage = statusMsg,
            errorMessage = errorMsg,
        )
    }

    private fun withLockFail(code: String, msg: String): ClientPairingStepOutcome.Failed {
        _uiState.update { it.copy(isWaitingApproval = false, errorMessage = msg) }
        return ClientPairingStepOutcome.Failed(code, msg)
    }

    companion object {
        const val HEADER_PAIRING_POLL_TOKEN = "X-Pairing-Poll-Token"
    }
}
