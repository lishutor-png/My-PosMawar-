package com.example.core.sync

import android.content.Context
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientInboundSyncStateEntity
import com.example.data.local.client.entity.ClientSyncLogEntity
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Kontrak pemantauan status koneksi Host secara terpusat.
 */
interface ConnectionMonitor {
    val connectionSnapshot: StateFlow<ClientConnectionSnapshot>
    suspend fun refreshFromStorage()
    suspend fun checkNow(triggerReason: String = "MANUAL"): HostConnectivityCheckResult
    suspend fun onAppOpened(): HostConnectivityCheckResult
    suspend fun onAppResumed(): HostConnectivityCheckResult
    suspend fun onPostRequestFailure(errorCode: String? = null): HostConnectivityCheckResult
    fun startPeriodicChecks(scope: CoroutineScope, intervalMs: Long = DEFAULT_PERIODIC_INTERVAL_MS)
    fun stopPeriodicChecks()

    companion object {
        const val DEFAULT_PERIODIC_INTERVAL_MS = 30_000L
    }
}

class DefaultConnectionMonitor(
    private val connectivityChecker: HostConnectivityChecker,
    private val clientDatabase: PosMawarClientDatabase,
    private val credentialStore: ClientSecureCredentialStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val syncMetadataStore: ClientSyncMetadataStore? = null,
) : ConnectionMonitor {

    constructor(context: Context) : this(
        connectivityChecker = PinnedHttpsHostConnectivityChecker(context),
        clientDatabase = PosMawarDatabaseManager.getInstance(context).clientDatabase,
        credentialStore = ClientSecureCredentialStore(context),
        syncMetadataStore = ClientSyncMetadataStore(context),
    )

    private val dao = clientDatabase.clientLocalDao()
    private val checkMutex = Mutex()
    private val _connectionSnapshot = MutableStateFlow(ClientConnectionSnapshot())
    override val connectionSnapshot: StateFlow<ClientConnectionSnapshot> = _connectionSnapshot.asStateFlow()

    private var periodicJob: Job? = null

    override suspend fun refreshFromStorage() {
        val state = dao.getClientDeviceState()
        val creds = credentialStore.load()
        _connectionSnapshot.update { prev ->
            ClientConnectionSnapshot(
                connectionState = state?.connectionStatus?.let { ClientConnectionState.fromCode(it) } ?: prev.connectionState,
                isChecking = prev.isChecking,
                lastCheckedAtEpochMs = state?.lastCheckedAt ?: prev.lastCheckedAtEpochMs,
                lastConnectedAtEpochMs = state?.lastConnectedAt ?: prev.lastConnectedAtEpochMs,
                pairedHostDeviceId = state?.pairedHostDeviceId ?: creds?.hostUuid,
                pairedHostIp = state?.pairedHostIp ?: creds?.hostIp,
                pairedHostPort = state?.pairedHostPort ?: creds?.hostPort,
                clientDeviceId = state?.clientDeviceId ?: creds?.clientDeviceId,
                deviceAuthStatus = DeviceAuthCheckStatus.fromCode(state?.lastAuthStatus),
                userSessionStatus = prev.userSessionStatus,
                certPinStatus = CertificatePinStatus.fromCode(state?.lastCertStatus),
                lastErrorCode = state?.lastErrorCode,
                safeStatusMessage = state?.lastErrorMessage ?: prev.safeStatusMessage,
            )
        }
    }

    override suspend fun checkNow(triggerReason: String): HostConnectivityCheckResult = checkMutex.withLock {
        val currentState = _connectionSnapshot.value.connectionState
        if (currentState != ClientConnectionState.ONLINE) {
            _connectionSnapshot.update {
                it.copy(
                    connectionState = ClientConnectionState.RECONNECTING,
                    isChecking = true,
                    safeStatusMessage = "Memeriksa koneksi aman HTTPS ke Host ($triggerReason)...",
                )
            }
        } else {
            _connectionSnapshot.update { it.copy(isChecking = true) }
        }

        val result = connectivityChecker.checkHostConnectivity(triggerReason)
        val creds = credentialStore.load()
        val previousPersisted = dao.getClientDeviceState()
        val previousCode = previousPersisted?.connectionStatus

        val connectedAt = if (result.connectionState == ClientConnectionState.ONLINE) {
            result.checkedAtEpochMs
        } else {
            previousPersisted?.lastConnectedAt ?: _connectionSnapshot.value.lastConnectedAtEpochMs
        }

        dao.upsertConnectionTelemetry(
            clientDeviceId = creds?.clientDeviceId ?: previousPersisted?.clientDeviceId,
            pairedHostDeviceId = creds?.hostUuid ?: previousPersisted?.pairedHostDeviceId,
            pairedHostIp = creds?.hostIp ?: previousPersisted?.pairedHostIp,
            pairedHostPort = creds?.hostPort ?: previousPersisted?.pairedHostPort,
            connectionStatus = result.connectionState.code,
            checkedAtEpochMs = result.checkedAtEpochMs,
            connectedAtEpochMs = connectedAt,
            authStatus = "${result.deviceAuthStatus.code}|${result.userSessionStatus.code}",
            certStatus = result.certPinStatus.code,
            errorCode = result.errorCode,
            errorMessage = SafeSyncLogSanitizer.sanitizeMessage(result.safeMessage),
        )

        val scopeKey = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY
        if (result.latestHostCursor != null) {
            syncMetadataStore?.saveLatestHostCursor(scopeKey, result.latestHostCursor)
        }
        if (result.hostSyncEpoch != null) {
            val prevEpoch = syncMetadataStore?.getHostSyncEpoch(scopeKey)
            val currentInbound = dao.getInboundSyncState(scopeKey)
            if (prevEpoch != null && prevEpoch != result.hostSyncEpoch) {
                if (currentInbound == null || !currentInbound.fullResyncRequired || currentInbound.resyncReason != "HOST_RESTORED_RESYNC_REQUIRED") {
                    val updatedInbound = (currentInbound ?: ClientInboundSyncStateEntity(
                        syncScopeKey = scopeKey,
                        updatedAt = result.checkedAtEpochMs,
                    )).copy(
                        inboundStatus = DatabaseConstants.InboundSyncStatus.FULL_RESYNC_REQUIRED,
                        fullResyncRequired = true,
                        resyncReason = "HOST_RESTORED_RESYNC_REQUIRED",
                        lastSafeErrorMessage = "Host telah dipulihkan dari backup. Full resync non-destruktif diperlukan untuk menyamakan data.",
                        updatedAt = result.checkedAtEpochMs,
                    )
                    dao.saveInboundSyncState(updatedInbound)
                    runCatching {
                        dao.insertClientSyncLog(
                            ClientSyncLogEntity(
                                logId = IdGenerator.newPermanentId("cslog"),
                                clientDeviceId = creds?.clientDeviceId ?: previousPersisted?.clientDeviceId,
                                connectionStatus = result.connectionState.code,
                                errorCode = "HOST_RESTORED_RESYNC_REQUIRED",
                                outcome = "HOST_RESTORE_DETECTED",
                                message = SafeSyncLogSanitizer.sanitizeMessage(
                                    "Perubahan epoch Host terdeteksi setelah restore backup. Full resync non-destruktif dijadwalkan tanpa menghapus antrean lokal.",
                                ),
                                loggedAt = result.checkedAtEpochMs,
                            ),
                        )
                    }
                }
            } else if (prevEpoch == null && currentInbound != null && currentInbound.lastCursor > 0L && result.hostSyncEpoch == DEFAULT_HOST_SYNC_EPOCH) {
                syncMetadataStore?.saveHostSyncEpoch(scopeKey, DEFAULT_HOST_SYNC_EPOCH)
            }
        }
        if (result.connectionState != ClientConnectionState.ONLINE && result.errorCode != null) {
            syncMetadataStore?.recordCycleDiagnostics(
                correlationId = null,
                safeErrorSummary = result.safeMessage,
                errorTimestampEpochMs = result.checkedAtEpochMs,
            )
        } else if (result.connectionState == ClientConnectionState.ONLINE) {
            syncMetadataStore?.clearSafeError()
        }

        if (previousCode != result.connectionState.code) {
            runCatching {
                dao.insertClientSyncLog(
                    ClientSyncLogEntity(
                        logId = IdGenerator.newPermanentId("cslog"),
                        clientDeviceId = creds?.clientDeviceId ?: previousPersisted?.clientDeviceId,
                        connectionStatus = result.connectionState.code,
                        errorCode = result.errorCode,
                        outcome = "CONNECTION_${result.connectionState.code}",
                        message = SafeSyncLogSanitizer.sanitizeMessage(
                            "Status koneksi berubah menjadi ${result.connectionState.label} ($triggerReason): ${result.safeMessage}",
                        ),
                        loggedAt = result.checkedAtEpochMs,
                    ),
                )
            }
        }

        _connectionSnapshot.value = ClientConnectionSnapshot(
            connectionState = result.connectionState,
            isChecking = false,
            lastCheckedAtEpochMs = result.checkedAtEpochMs,
            lastConnectedAtEpochMs = connectedAt,
            pairedHostDeviceId = creds?.hostUuid ?: previousPersisted?.pairedHostDeviceId,
            pairedHostIp = creds?.hostIp ?: previousPersisted?.pairedHostIp,
            pairedHostPort = creds?.hostPort ?: previousPersisted?.pairedHostPort,
            clientDeviceId = creds?.clientDeviceId ?: previousPersisted?.clientDeviceId,
            deviceAuthStatus = result.deviceAuthStatus,
            userSessionStatus = result.userSessionStatus,
            certPinStatus = result.certPinStatus,
            lastErrorCode = result.errorCode,
            safeStatusMessage = result.safeMessage,
        )
        result
    }

    override suspend fun onAppOpened(): HostConnectivityCheckResult = checkNow("APP_OPEN")

    override suspend fun onAppResumed(): HostConnectivityCheckResult = checkNow("APP_RESUME")

    override suspend fun onPostRequestFailure(errorCode: String?): HostConnectivityCheckResult {
        return checkNow(if (errorCode.isNullOrBlank()) "POST_REQUEST_FAILURE" else "FAILURE_$errorCode")
    }

    override fun startPeriodicChecks(scope: CoroutineScope, intervalMs: Long) {
        if (periodicJob?.isActive == true) return
        val safeInterval = intervalMs.coerceAtLeast(10_000L)
        periodicJob = scope.launch {
            while (isActive) {
                delay(safeInterval)
                runCatching { checkNow("PERIODIC") }
            }
        }
    }

    override fun stopPeriodicChecks() {
        periodicJob?.cancel()
        periodicJob = null
    }
}
