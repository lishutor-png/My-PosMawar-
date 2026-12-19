package com.example.core.sync

import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class PosMawarSyncCycleSummary(
    val correlationId: String,
    val triggerReason: String,
    val connectionResult: HostConnectivityCheckResult,
    val outboundSummary: OutboundBatchUploadSummary? = null,
    val inboundSummary: InboundBatchSummary? = null,
    val schedulerSummary: SyncSchedulerRunSummary? = null,
    val haltedState: ClientConnectionState? = null,
    val safeMessage: String,
    val completedAtEpochMs: Long,
)

/**
 * Koordinator tunggal siklus sinkronisasi (Tahap 8E):
 * - Menggunakan `pipelineMutex` tunggal agar pemicu manual, periodic monitor, dan resume lifecycle
 *   tidak pernah berjalan paralel atau menimpa state antrean/inbound.
 * - Menerbitkan Correlation ID (`corr_...`) untuk seluruh rantai Outbound -> Inbound dalam satu siklus.
 * - Menghentikan eksekusi seketika pada status `CERTIFICATE_ERROR` atau `AUTH_REQUIRED` tanpa retry loop liar.
 */
class PosMawarSyncCoordinator(
    private val connectionMonitor: ConnectionMonitor,
    private val clientDatabase: PosMawarClientDatabase,
    private val outboundSyncService: OutboundSyncService? = null,
    private val inboundSyncService: InboundSyncService? = null,
    private val syncScheduler: SyncScheduler? = null,
    private val syncMetadataStore: ClientSyncMetadataStore? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val pipelineMutex = Mutex()
    private val dao = clientDatabase.clientLocalDao()

    private val _isCycleRunning = MutableStateFlow(false)
    val isCycleRunning: StateFlow<Boolean> = _isCycleRunning.asStateFlow()

    private val _lastCycleSummary = MutableStateFlow<PosMawarSyncCycleSummary?>(null)
    val lastCycleSummary: StateFlow<PosMawarSyncCycleSummary?> = _lastCycleSummary.asStateFlow()

    suspend fun runFullSyncCycle(triggerReason: String = "MANUAL"): PosMawarSyncCycleSummary =
        pipelineMutex.withLock {
            _isCycleRunning.value = true
            try {
                executeCycleLocked(triggerReason)
            } finally {
                _isCycleRunning.value = false
            }
        }

    /**
     * Dipanggil saat lifecycle `ON_RESUME` / startup: memeriksa koneksi satu kali dan hanya menjalankan
     * siklus pemulihan apabila Host `ONLINE` serta ada mutasi tertunda/terputus (`SYNCING`),
     * inbound terputus (`SYNCING`), `fullResyncRequired`, atau perubahan Host yang belum diterapkan.
     */
    suspend fun recoverOnResumeIfNeeded(triggerReason: String = "APP_RESUME"): PosMawarSyncCycleSummary? {
        if (pipelineMutex.isLocked) return null
        return pipelineMutex.withLock {
            _isCycleRunning.value = true
            try {
                val connCheck = connectionMonitor.checkNow("RESUME_CHECK_$triggerReason")
                if (connCheck.connectionState != ClientConnectionState.ONLINE) {
                    return@withLock null
                }

                val now = clock()
                val counts = dao.getMutationCountsSnapshot()
                val dueCount = dao.getDueRetryableMutations(now).size
                val inbound = dao.getInboundSyncState(InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY)
                val latestHostCursor = connCheck.latestHostCursor
                    ?: syncMetadataStore?.getLatestHostCursor(InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY)
                val hasInboundLag = latestHostCursor != null && latestHostCursor > (inbound?.lastCursor ?: 0L)
                val hasInterruptedInbound = inbound?.inboundStatus == DatabaseConstants.InboundSyncStatus.SYNCING ||
                    inbound?.fullResyncRequired == true ||
                    (inbound == null && latestHostCursor != null)

                val needsRecovery = counts.syncingCount > 0 ||
                    dueCount > 0 ||
                    hasInterruptedInbound ||
                    hasInboundLag

                if (!needsRecovery) {
                    return@withLock null
                }
                executeCycleLocked("RECOVERY_$triggerReason", precheckedConnectivity = connCheck)
            } finally {
                _isCycleRunning.value = false
            }
        }
    }

    private suspend fun executeCycleLocked(
        triggerReason: String,
        precheckedConnectivity: HostConnectivityCheckResult? = null,
    ): PosMawarSyncCycleSummary {
        val correlationId = IdGenerator.newPermanentId("corr")
        syncMetadataStore?.recordCycleDiagnostics(correlationId = correlationId)

        val check = precheckedConnectivity ?: connectionMonitor.checkNow("COORDINATOR_$triggerReason")
        if (check.connectionState != ClientConnectionState.ONLINE) {
            val haltedSummary = PosMawarSyncCycleSummary(
                correlationId = correlationId,
                triggerReason = triggerReason,
                connectionResult = check,
                haltedState = check.connectionState,
                safeMessage = check.safeMessage,
                completedAtEpochMs = clock(),
            )
            syncMetadataStore?.recordCycleDiagnostics(
                correlationId = correlationId,
                safeErrorSummary = check.safeMessage,
                errorTimestampEpochMs = haltedSummary.completedAtEpochMs,
            )
            _lastCycleSummary.value = haltedSummary
            return haltedSummary
        }

        var outSummary: OutboundBatchUploadSummary? = null
        var schedSummary: SyncSchedulerRunSummary? = null
        var haltedState: ClientConnectionState? = null
        val messageParts = mutableListOf<String>()

        if (outboundSyncService != null) {
            val res = outboundSyncService.uploadPendingMutations(
                triggerReason = triggerReason,
                correlationId = correlationId,
            )
            outSummary = res
            messageParts += res.safeMessage
            val halted = res.haltedDueToConnectionState
            if (halted == ClientConnectionState.CERTIFICATE_ERROR ||
                halted == ClientConnectionState.AUTH_REQUIRED ||
                halted == ClientConnectionState.OFFLINE ||
                halted == ClientConnectionState.HOST_UNAVAILABLE
            ) {
                haltedState = halted
            }
        } else if (syncScheduler != null) {
            val res = syncScheduler.runScheduledCycle(triggerReason)
            schedSummary = res
            messageParts += res.safeMessage
            if (res.haltedDueToConnectionState != null) {
                haltedState = res.haltedDueToConnectionState
            }
        }

        var inSummary: InboundBatchSummary? = null
        if (inboundSyncService != null && haltedState == null) {
            val res = inboundSyncService.syncInbound(
                triggerReason = triggerReason,
                correlationId = correlationId,
            )
            inSummary = res
            messageParts += res.safeMessage
            if (res.haltedDueToConnectionState != null) {
                haltedState = res.haltedDueToConnectionState
            }
        }

        val combinedMsg = SafeSyncLogSanitizer.sanitizeMessage(
            messageParts.filter { it.isNotBlank() }.joinToString(" ").ifBlank {
                "Siklus sinkronisasi selesai."
            },
        )
        val done = PosMawarSyncCycleSummary(
            correlationId = correlationId,
            triggerReason = triggerReason,
            connectionResult = check,
            outboundSummary = outSummary,
            inboundSummary = inSummary,
            schedulerSummary = schedSummary,
            haltedState = haltedState,
            safeMessage = combinedMsg,
            completedAtEpochMs = clock(),
        )
        if (haltedState == null) {
            syncMetadataStore?.clearSafeError()
        } else {
            syncMetadataStore?.recordCycleDiagnostics(
                correlationId = correlationId,
                safeErrorSummary = combinedMsg,
                errorTimestampEpochMs = done.completedAtEpochMs,
            )
        }
        _lastCycleSummary.value = done
        return done
    }
}
