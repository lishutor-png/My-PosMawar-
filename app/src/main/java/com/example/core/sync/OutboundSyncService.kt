package com.example.core.sync

import android.content.Context
import com.example.core.auth.ClientUserSessionStore
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.common.DatabaseConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface SyncResultRepository {
    val lastUploadSummary: StateFlow<OutboundBatchUploadSummary?>
    fun publishResult(summary: OutboundBatchUploadSummary)
    fun clearResult()
}

class DefaultSyncResultRepository : SyncResultRepository {
    private val _lastUploadSummary = MutableStateFlow<OutboundBatchUploadSummary?>(null)
    override val lastUploadSummary: StateFlow<OutboundBatchUploadSummary?> = _lastUploadSummary.asStateFlow()

    override fun publishResult(summary: OutboundBatchUploadSummary) {
        _lastUploadSummary.value = summary
    }

    override fun clearResult() {
        _lastUploadSummary.value = null
    }
}

/**
 * Layanan utama Sinkronisasi Mutasi Outbound Client -> Host (Tahap 8B):
 * - Memeriksa koneksi, autentikasi perangkat, sesi pengguna, dan pin sertifikat TLS sebelum mengirim.
 * - Memulihkan mutasi `SYNCING` yang terputus di tengah jalan via endpoint lookup status Host.
 * - Mengirim batch bounded melalui HTTPS pinned SHA-256 dan mencatat hasil per mutasi secara persisten.
 * - Mendukung selective retry per mutasi (`retrySingleMutation`) dan menghentikan retry saat `CERTIFICATE_ERROR`.
 */
class OutboundSyncService(
    private val connectionMonitor: ConnectionMonitor,
    private val mutationStore: MutationStore,
    private val statusManager: MutationStatusManager,
    private val batchBuilder: MutationBatchBuilder,
    private val uploadRepository: MutationUploadRepository,
    private val responseHandler: MutationResponseHandler,
    private val credentialStore: ClientSecureCredentialStore,
    private val userSessionStore: ClientUserSessionStore,
    private val resultRepository: SyncResultRepository = DefaultSyncResultRepository(),
    private val maxBatchesPerRun: Int = 20,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val syncMetadataStore: ClientSyncMetadataStore? = null,
) {
    private val syncMutex = Mutex()

    constructor(
        context: Context,
        connectionMonitor: ConnectionMonitor,
        resultRepository: SyncResultRepository = DefaultSyncResultRepository(),
    ) : this(
        connectionMonitor = connectionMonitor,
        mutationStore = RoomMutationStore(PosMawarDatabaseManager.getInstance(context).clientDatabase),
        statusManager = DefaultMutationStatusManager(RoomMutationStore(PosMawarDatabaseManager.getInstance(context).clientDatabase)),
        batchBuilder = MutationBatchBuilder(),
        uploadRepository = PinnedHttpsMutationUploadRepository(context),
        responseHandler = MutationResponseHandler(
            mutationStore = RoomMutationStore(PosMawarDatabaseManager.getInstance(context).clientDatabase),
            statusManager = DefaultMutationStatusManager(RoomMutationStore(PosMawarDatabaseManager.getInstance(context).clientDatabase)),
            clientDatabase = PosMawarDatabaseManager.getInstance(context).clientDatabase,
        ),
        credentialStore = ClientSecureCredentialStore(context),
        userSessionStore = ClientUserSessionStore(context),
        resultRepository = resultRepository,
        syncMetadataStore = ClientSyncMetadataStore(context),
    )

    suspend fun uploadPendingMutations(
        triggerReason: String = "MANUAL",
        correlationId: String = com.example.data.local.common.IdGenerator.newPermanentId("corr"),
    ): OutboundBatchUploadSummary =
        syncMutex.withLock {
            syncMetadataStore?.recordCycleDiagnostics(correlationId = correlationId)
            val check = connectionMonitor.checkNow("OUTBOUND_SYNC_$triggerReason")
            if (check.connectionState != ClientConnectionState.ONLINE) {
                val safeMsg = when (check.connectionState) {
                    ClientConnectionState.CERTIFICATE_ERROR ->
                        "Sinkronisasi dihentikan total: sertifikat TLS Host tidak cocok pin. Lakukan verifikasi pairing ulang."
                    ClientConnectionState.AUTH_REQUIRED ->
                        "Sinkronisasi ditahan: ${check.safeMessage}"
                    else ->
                        "Sinkronisasi ditunda: ${check.safeMessage}"
                }
                syncMetadataStore?.recordCycleDiagnostics(
                    correlationId = correlationId,
                    safeErrorSummary = safeMsg,
                    errorTimestampEpochMs = clock(),
                )
                val halted = OutboundBatchUploadSummary(
                    haltedDueToConnectionState = check.connectionState,
                    safeMessage = safeMsg,
                    correlationId = correlationId,
                )
                resultRepository.publishResult(halted)
                return@withLock halted
            }

            val creds = credentialStore.load()
            val session = userSessionStore.load()
            val activeDeviceId = creds?.clientDeviceId
            val activeUserId = session?.userId

            // Pulihkan mutasi SYNCING yang tertinggal akibat putus koneksi / crash sebelum selesai ack
            val recoveryOutcome = recoverInFlightSyncingInternal(activeDeviceId, activeUserId)
            if (recoveryOutcome.haltedState != null) {
                syncMetadataStore?.recordCycleDiagnostics(
                    correlationId = correlationId,
                    safeErrorSummary = recoveryOutcome.safeMessage,
                    errorTimestampEpochMs = clock(),
                )
                val halted = OutboundBatchUploadSummary(
                    acceptedCount = recoveryOutcome.recoveredAckCount,
                    haltedDueToConnectionState = recoveryOutcome.haltedState,
                    safeMessage = recoveryOutcome.safeMessage,
                    correlationId = correlationId,
                )
                resultRepository.publishResult(halted)
                return@withLock halted
            }

            var totalEvaluated = recoveryOutcome.recoveredAckCount
            var totalAccepted = 0
            var totalAlreadyApplied = recoveryOutcome.recoveredAckCount
            var totalRetryable = 0
            var totalConflict = 0
            var totalRejected = 0
            var totalAuthReq = 0
            var lastBatchId: String? = null
            var lastProcessedAt: Long? = null
            var haltedState: ClientConnectionState? = null
            var haltedMsg: String? = null

            for (batchRound in 0 until maxBatchesPerRun) {
                val now = clock()
                val due = mutationStore.getDueRetryable(now)
                val allAsc = mutationStore.getAllAscending()
                val built = batchBuilder.buildNextBatch(
                    dueMutations = due,
                    allMutationsAscending = allAsc,
                    activeDeviceId = activeDeviceId,
                    activeActorUserId = activeUserId,
                )

                // Tandai item lokal yang gagal lolos allowlist / skema sebelum menyentuh jaringan
                built.locallyRejected.forEach { bad ->
                    statusManager.markRejected(
                        mutationId = bad.entity.mutationId,
                        errorCode = bad.errorCode,
                        errorMessage = bad.safeMessage,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                    )
                    totalEvaluated++
                    totalRejected++
                }

                val request = built.request ?: break
                lastBatchId = request.batchId

                val syncingEntities = mutableListOf<ClientPendingMutationEntity>()
                for (entity in built.includedEntities) {
                    val markRes = statusManager.markSyncing(
                        mutationId = entity.mutationId,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                    )
                    if (markRes.isSuccess) {
                        syncingEntities += markRes.getOrThrow()
                    }
                }
                if (syncingEntities.isEmpty()) break

                when (val transport = uploadRepository.uploadBatch(request)) {
                    is UploadBatchTransportOutcome.Success -> {
                        val batchSummary = responseHandler.applyBatchResponse(
                            sentEntities = syncingEntities,
                            response = transport.response,
                        )
                        totalEvaluated += batchSummary.evaluatedCount
                        totalAccepted += batchSummary.acceptedCount
                        totalAlreadyApplied += batchSummary.alreadyAppliedCount
                        totalRetryable += batchSummary.retryableCount
                        totalConflict += batchSummary.conflictCount
                        totalRejected += batchSummary.rejectedCount
                        totalAuthReq += batchSummary.authRequiredCount
                        lastProcessedAt = batchSummary.processedAtEpochMs
                        if (batchSummary.haltedDueToConnectionState != null) {
                            haltedState = batchSummary.haltedDueToConnectionState
                            haltedMsg = batchSummary.safeMessage
                            connectionMonitor.onPostRequestFailure("AUTH_REQUIRED")
                            break
                        }
                    }

                    is UploadBatchTransportOutcome.CertificateFailure -> {
                        responseHandler.revertBatchOnTransportFailure(
                            sentEntities = syncingEntities,
                            errorCode = transport.errorCode,
                            safeMessage = transport.safeMessage,
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.CERTIFICATE_ERROR,
                            incrementRetryCount = false,
                            pauseRetryIndefinitely = true,
                        )
                        connectionMonitor.onPostRequestFailure(transport.errorCode)
                        haltedState = ClientConnectionState.CERTIFICATE_ERROR
                        haltedMsg = "Sinkronisasi dihentikan: ${transport.safeMessage}"
                        totalEvaluated += syncingEntities.size
                        totalRetryable += syncingEntities.size
                        break
                    }

                    is UploadBatchTransportOutcome.AuthFailure -> {
                        responseHandler.revertBatchOnTransportFailure(
                            sentEntities = syncingEntities,
                            errorCode = transport.errorCode,
                            safeMessage = transport.safeMessage,
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.AUTH_REQUIRED,
                            incrementRetryCount = false,
                        )
                        connectionMonitor.onPostRequestFailure(transport.errorCode)
                        haltedState = ClientConnectionState.AUTH_REQUIRED
                        haltedMsg = "Sinkronisasi dihentikan: ${transport.safeMessage}"
                        totalEvaluated += syncingEntities.size
                        totalAuthReq += syncingEntities.size
                        break
                    }

                    is UploadBatchTransportOutcome.TransientFailure -> {
                        responseHandler.revertBatchOnTransportFailure(
                            sentEntities = syncingEntities,
                            errorCode = transport.errorCode,
                            safeMessage = transport.safeMessage,
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.HOST_UNAVAILABLE,
                            incrementRetryCount = true,
                        )
                        connectionMonitor.onPostRequestFailure(transport.errorCode)
                        haltedState = ClientConnectionState.HOST_UNAVAILABLE
                        haltedMsg = transport.safeMessage
                        totalEvaluated += syncingEntities.size
                        totalRetryable += syncingEntities.size
                        break
                    }

                    is UploadBatchTransportOutcome.BatchProtocolError -> {
                        for (ent in syncingEntities) {
                            statusManager.markRejected(
                                mutationId = ent.mutationId,
                                errorCode = transport.errorCode,
                                errorMessage = transport.safeMessage,
                                connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                            )
                        }
                        totalEvaluated += syncingEntities.size
                        totalRejected += syncingEntities.size
                        break
                    }
                }
            }

            val finalMsg = haltedMsg ?: if (totalEvaluated == 0) {
                "Host online; tidak ada mutasi siap kirim saat ini."
            } else {
                buildString {
                    append("Sinkronisasi selesai: $totalEvaluated mutasi diproses")
                    val parts = mutableListOf<String>()
                    if (totalAccepted > 0) parts += "$totalAccepted diterima"
                    if (totalAlreadyApplied > 0) parts += "$totalAlreadyApplied sudah diterapkan"
                    if (totalRetryable > 0) parts += "$totalRetryable coba ulang"
                    if (totalConflict > 0) parts += "$totalConflict konflik"
                    if (totalRejected > 0) parts += "$totalRejected ditolak"
                    if (parts.isNotEmpty()) append(" (${parts.joinToString(", ")})")
                    append(".")
                }
            }

            if (haltedMsg != null) {
                syncMetadataStore?.recordCycleDiagnostics(
                    correlationId = correlationId,
                    safeErrorSummary = haltedMsg,
                    errorTimestampEpochMs = clock(),
                )
            } else if (totalRejected == 0 && totalRetryable == 0) {
                syncMetadataStore?.clearSafeError()
            }

            val summary = OutboundBatchUploadSummary(
                batchId = lastBatchId,
                evaluatedCount = totalEvaluated,
                acceptedCount = totalAccepted,
                alreadyAppliedCount = totalAlreadyApplied,
                retryableCount = totalRetryable,
                conflictCount = totalConflict,
                rejectedCount = totalRejected,
                authRequiredCount = totalAuthReq,
                haltedDueToConnectionState = haltedState,
                safeMessage = finalMsg,
                processedAtEpochMs = lastProcessedAt,
                correlationId = correlationId,
            )
            resultRepository.publishResult(summary)
            return@withLock summary
        }

    suspend fun retrySingleMutation(mutationId: String): Result<OutboundBatchUploadSummary> = syncMutex.withLock {
        val currentCheck = connectionMonitor.checkNow("SELECTIVE_RETRY")
        if (currentCheck.connectionState == ClientConnectionState.CERTIFICATE_ERROR) {
            return@withLock Result.failure(
                SecurityException("Retry ditolak: sertifikat TLS Host bermasalah (${currentCheck.errorCode ?: "TLS_PIN_MISMATCH"})."),
            )
        }
        if (currentCheck.connectionState != ClientConnectionState.ONLINE) {
            return@withLock Result.failure(
                IllegalStateException("Tidak dapat mencoba ulang sekarang (${currentCheck.connectionState.label}): ${currentCheck.safeMessage}"),
            )
        }

        val item = mutationStore.getById(mutationId)
            ?: return@withLock Result.failure(IllegalArgumentException("Mutasi tidak ditemukan."))

        val currentState = MutationSyncState.fromCode(item.status)
        if (currentState != MutationSyncState.PENDING && currentState != MutationSyncState.RETRY_WAIT) {
            return@withLock Result.failure(
                IllegalStateException("Hanya mutasi berstatus Menunggu Kirim / Menunggu Coba Ulang yang boleh diulang (status saat ini: ${currentState.label})."),
            )
        }

        val activeDeviceId = credentialStore.load()?.clientDeviceId
        val activeUserId = userSessionStore.load()?.userId
        if (item.clientDeviceId != activeDeviceId || item.actorUserId != activeUserId) {
            return@withLock Result.failure(
                SecurityException("Mutasi ini terkunci untuk akun/perangkat pemiliknya."),
            )
        }

        val allAsc = mutationStore.getAllAscending()
        val built = batchBuilder.buildNextBatch(
            dueMutations = listOf(item),
            allMutationsAscending = allAsc,
            activeDeviceId = activeDeviceId,
            activeActorUserId = activeUserId,
        )

        if (built.locallyRejected.isNotEmpty()) {
            val bad = built.locallyRejected.first()
            statusManager.markRejected(
                mutationId = bad.entity.mutationId,
                errorCode = bad.errorCode,
                errorMessage = bad.safeMessage,
                connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
            )
            val summary = OutboundBatchUploadSummary(
                evaluatedCount = 1,
                rejectedCount = 1,
                safeMessage = bad.safeMessage,
            )
            resultRepository.publishResult(summary)
            return@withLock Result.success(summary)
        }

        val request = built.request
            ?: return@withLock Result.failure(IllegalStateException("Mutasi tidak dapat disiapkan untuk dikirim ulang."))

        val syncing = statusManager.markSyncing(
            mutationId = item.mutationId,
            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
        ).getOrElse { ex -> return@withLock Result.failure(ex) }

        return@withLock when (val transport = uploadRepository.uploadBatch(request)) {
            is UploadBatchTransportOutcome.Success -> {
                val summary = responseHandler.applyBatchResponse(listOf(syncing), transport.response)
                resultRepository.publishResult(summary)
                Result.success(summary)
            }
            is UploadBatchTransportOutcome.CertificateFailure -> {
                responseHandler.revertBatchOnTransportFailure(
                    sentEntities = listOf(syncing),
                    errorCode = transport.errorCode,
                    safeMessage = transport.safeMessage,
                    connectionStatus = DatabaseConstants.ClientConnectionStatus.CERTIFICATE_ERROR,
                    incrementRetryCount = false,
                    pauseRetryIndefinitely = true,
                )
                connectionMonitor.onPostRequestFailure(transport.errorCode)
                Result.failure(SecurityException(transport.safeMessage))
            }
            is UploadBatchTransportOutcome.AuthFailure -> {
                responseHandler.revertBatchOnTransportFailure(
                    sentEntities = listOf(syncing),
                    errorCode = transport.errorCode,
                    safeMessage = transport.safeMessage,
                    connectionStatus = DatabaseConstants.ClientConnectionStatus.AUTH_REQUIRED,
                    incrementRetryCount = false,
                )
                connectionMonitor.onPostRequestFailure(transport.errorCode)
                Result.failure(IllegalStateException(transport.safeMessage))
            }
            is UploadBatchTransportOutcome.TransientFailure -> {
                responseHandler.revertBatchOnTransportFailure(
                    sentEntities = listOf(syncing),
                    errorCode = transport.errorCode,
                    safeMessage = transport.safeMessage,
                    connectionStatus = DatabaseConstants.ClientConnectionStatus.HOST_UNAVAILABLE,
                    incrementRetryCount = true,
                )
                connectionMonitor.onPostRequestFailure(transport.errorCode)
                Result.failure(IllegalStateException(transport.safeMessage))
            }
            is UploadBatchTransportOutcome.BatchProtocolError -> {
                statusManager.markRejected(
                    mutationId = syncing.mutationId,
                    errorCode = transport.errorCode,
                    errorMessage = transport.safeMessage,
                    connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                )
                val summary = OutboundBatchUploadSummary(
                    evaluatedCount = 1,
                    rejectedCount = 1,
                    safeMessage = transport.safeMessage,
                )
                resultRepository.publishResult(summary)
                Result.success(summary)
            }
        }
    }

    suspend fun recoverInFlightSyncingMutations(): Int = syncMutex.withLock {
        val creds = credentialStore.load()
        val session = userSessionStore.load()
        recoverInFlightSyncingInternal(creds?.clientDeviceId, session?.userId).recoveredAckCount
    }

    private data class InFlightRecoveryOutcome(
        val recoveredAckCount: Int,
        val haltedState: ClientConnectionState? = null,
        val safeMessage: String = "",
    )

    private suspend fun recoverInFlightSyncingInternal(
        activeDeviceId: String?,
        activeUserId: String?,
    ): InFlightRecoveryOutcome {
        if (activeDeviceId.isNullOrBlank() || activeUserId.isNullOrBlank()) {
            return InFlightRecoveryOutcome(0)
        }
        val inFlight = mutationStore.getAllAscending().filter {
            MutationSyncState.fromCode(it.status) == MutationSyncState.SYNCING &&
                it.clientDeviceId == activeDeviceId &&
                it.actorUserId == activeUserId
        }
        if (inFlight.isEmpty()) return InFlightRecoveryOutcome(0)

        var recoveredAck = 0
        val now = clock()
        for (item in inFlight) {
            when (val lookup = uploadRepository.fetchMutationStatus(item.mutationId)) {
                is MutationStatusLookupTransportOutcome.Success -> {
                    val resp = lookup.response
                    if (resp.found && (resp.status == HostMutationResponseStatus.ALREADY_APPLIED ||
                            resp.status == HostMutationResponseStatus.ACCEPTED)
                    ) {
                        statusManager.markAcknowledged(
                            mutationId = item.mutationId,
                            hostTransactionId = resp.hostTransactionId ?: "trx_${item.mutationId}",
                            acknowledgedAtHostEpochMs = resp.acknowledgedAtHost ?: now,
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                        )
                        recoveredAck++
                    } else if (resp.found && resp.status == HostMutationResponseStatus.CONFLICT) {
                        responseHandler.recordConflictFromLookup(item, resp)
                    } else if (resp.found && resp.status == HostMutationResponseStatus.REJECTED) {
                        statusManager.markRejected(
                            mutationId = item.mutationId,
                            errorCode = resp.errorCode ?: "HOST_REJECTED",
                            errorMessage = resp.safeErrorMessage ?: "Mutasi sebelumnya ditolak Host.",
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                        )
                    } else {
                        // Belum tercatat di Host -> kembalikan ke RETRY_WAIT siap kirim tanpa menambah retryCount
                        statusManager.markRetryWait(
                            mutationId = item.mutationId,
                            nextRetryAtEpochMs = now,
                            errorCode = "RECOVERED_FROM_INTERRUPTED_SYNC",
                            errorMessage = "Memulihkan pengiriman mutasi yang terputus sebelumnya untuk dikirim ulang idempoten.",
                            incrementRetryCount = false,
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                        )
                    }
                }
                is MutationStatusLookupTransportOutcome.CertificateFailure -> {
                    connectionMonitor.onPostRequestFailure(lookup.errorCode)
                    return InFlightRecoveryOutcome(
                        recoveredAckCount = recoveredAck,
                        haltedState = ClientConnectionState.CERTIFICATE_ERROR,
                        safeMessage = lookup.safeMessage,
                    )
                }
                is MutationStatusLookupTransportOutcome.AuthFailure -> {
                    connectionMonitor.onPostRequestFailure(lookup.errorCode)
                    return InFlightRecoveryOutcome(
                        recoveredAckCount = recoveredAck,
                        haltedState = ClientConnectionState.AUTH_REQUIRED,
                        safeMessage = lookup.safeMessage,
                    )
                }
                is MutationStatusLookupTransportOutcome.TransientFailure -> {
                    statusManager.markRetryWait(
                        mutationId = item.mutationId,
                        nextRetryAtEpochMs = now,
                        errorCode = lookup.errorCode,
                        errorMessage = lookup.safeMessage,
                        incrementRetryCount = false,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.HOST_UNAVAILABLE,
                    )
                    connectionMonitor.onPostRequestFailure(lookup.errorCode)
                    return InFlightRecoveryOutcome(
                        recoveredAckCount = recoveredAck,
                        haltedState = ClientConnectionState.HOST_UNAVAILABLE,
                        safeMessage = lookup.safeMessage,
                    )
                }
            }
        }
        return InFlightRecoveryOutcome(recoveredAck)
    }
}
