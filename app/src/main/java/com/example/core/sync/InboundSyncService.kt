package com.example.core.sync

import android.content.Context
import com.example.core.auth.ClientUserSessionStore
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientInboundSyncStateEntity
import com.example.data.local.client.entity.ClientSyncLogEntity
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

interface InboundSyncResultRepository {
    val lastInboundSummary: StateFlow<InboundBatchSummary?>
    fun publishResult(summary: InboundBatchSummary)
    fun clearResult()
}

class DefaultInboundSyncResultRepository : InboundSyncResultRepository {
    private val _lastInboundSummary = MutableStateFlow<InboundBatchSummary?>(null)
    override val lastInboundSummary: StateFlow<InboundBatchSummary?> = _lastInboundSummary.asStateFlow()

    override fun publishResult(summary: InboundBatchSummary) {
        _lastInboundSummary.value = summary
    }

    override fun clearResult() {
        _lastInboundSummary.value = null
    }
}

/**
 * Orkestrator sinkronisasi inbound Host -> Client (Tahap 8C):
 * - Single-flight mutex untuk mencegah balapan antar permintaan sinkronisasi bersamaan.
 * - Initial sync via snapshot ter-paginasi, lalu delta incremental cursor berbasis `change_sequence`.
 * - Deteksi cursor invalid / kedaluwarsa (`requiresFullResync`) dan pemulihan penuh non-destruktif terhadap mutasi lokal tertunda.
 * - Penghentian otomatis pada status `AUTH_REQUIRED` dan `CERTIFICATE_ERROR`, serta backoff + jitter pada gangguan sementara.
 */
class InboundSyncService(
    private val connectionMonitor: ConnectionMonitor,
    private val inboundRepository: InboundSyncRepository,
    private val changeApplier: ClientChangeApplier,
    private val clientDatabase: PosMawarClientDatabase,
    private val credentialStore: ClientSecureCredentialStore,
    private val userSessionStore: ClientUserSessionStore,
    private val resultRepository: InboundSyncResultRepository = DefaultInboundSyncResultRepository(),
    private val deltaPageLimit: Int = InboundSyncProtocolConstants.DEFAULT_DELTA_LIMIT,
    private val snapshotPageLimit: Int = InboundSyncProtocolConstants.DEFAULT_SNAPSHOT_LIMIT,
    private val maxPagesPerRun: Int = 25,
    private val baseBackoffMs: Long = DefaultSyncScheduler.DEFAULT_BASE_BACKOFF_MS,
    private val maxBackoffMs: Long = DefaultSyncScheduler.DEFAULT_MAX_BACKOFF_MS,
    private val jitterRatio: Double = DefaultSyncScheduler.DEFAULT_JITTER_RATIO,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val jitterRandom: () -> Double = { Random.nextDouble() },
    private val syncMetadataStore: ClientSyncMetadataStore? = null,
) {
    private val syncMutex = Mutex()
    private val dao = clientDatabase.clientLocalDao()

    constructor(
        context: Context,
        connectionMonitor: ConnectionMonitor,
        resultRepository: InboundSyncResultRepository = DefaultInboundSyncResultRepository(),
    ) : this(
        connectionMonitor = connectionMonitor,
        inboundRepository = PinnedHttpsInboundSyncRepository(context),
        changeApplier = ClientChangeApplier(PosMawarDatabaseManager.getInstance(context).clientDatabase),
        clientDatabase = PosMawarDatabaseManager.getInstance(context).clientDatabase,
        credentialStore = ClientSecureCredentialStore(context),
        userSessionStore = ClientUserSessionStore(context),
        resultRepository = resultRepository,
        syncMetadataStore = ClientSyncMetadataStore(context),
    )

    fun computeBackoffDelayMs(failureCountIndex: Int, jitterSample: Double? = null): Long {
        val exp = failureCountIndex.coerceIn(0, 12)
        val raw = (baseBackoffMs.toDouble() * 2.0.pow(exp.toDouble())).toLong()
        val capped = min(raw, maxBackoffMs)
        val clampedSample = (jitterSample ?: jitterRandom()).coerceIn(0.0, 1.0)
        val jitterRange = (capped.toDouble() * jitterRatio).toLong().coerceAtLeast(0L)
        val jitterOffset = (clampedSample * jitterRange.toDouble()).toLong()
        return (capped + jitterOffset).coerceAtLeast(baseBackoffMs)
    }

    suspend fun syncInbound(
        triggerReason: String = "MANUAL",
        syncScopeKey: String = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY,
        scopes: Set<String> = emptySet(),
        respectBackoff: Boolean = false,
        correlationId: String = IdGenerator.newPermanentId("corr"),
    ): InboundBatchSummary = syncMutex.withLock {
        val now = clock()
        syncMetadataStore?.recordCycleDiagnostics(correlationId = correlationId)
        val existingState = dao.getInboundSyncState(syncScopeKey)
        if (respectBackoff &&
            existingState?.nextRetryAtEpochMs != null &&
            now < existingState.nextRetryAtEpochMs
        ) {
            val waiting = InboundBatchSummary(
                syncScopeKey = syncScopeKey,
                mode = "NONE",
                previousCursor = existingState.lastCursor,
                newCursor = existingState.lastCursor,
                haltedDueToConnectionState = ClientConnectionState.HOST_UNAVAILABLE,
                safeMessage = "Menunggu jendela retry sinkronisasi inbound berikutnya.",
                correlationId = correlationId,
            )
            resultRepository.publishResult(waiting)
            return@withLock waiting
        }

        val check = connectionMonitor.checkNow("INBOUND_SYNC_$triggerReason")
        if (check.connectionState != ClientConnectionState.ONLINE) {
            return@withLock recordConnectionHaltedState(
                syncScopeKey = syncScopeKey,
                connectionState = check.connectionState,
                errorCode = check.errorCode ?: check.connectionState.name,
                safeMessage = check.safeMessage,
                existingState = existingState,
                now = now,
                correlationId = correlationId,
            )
        }

        return@withLock executeOnlineInboundSync(
            syncScopeKey = syncScopeKey,
            scopes = scopes,
            forceFullResync = false,
            existingState = existingState,
            correlationId = correlationId,
        )
    }

    suspend fun triggerFullResync(
        triggerReason: String = "MANUAL_RESYNC",
        syncScopeKey: String = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY,
        scopes: Set<String> = emptySet(),
        correlationId: String = IdGenerator.newPermanentId("corr"),
    ): InboundBatchSummary = syncMutex.withLock {
        val now = clock()
        syncMetadataStore?.recordCycleDiagnostics(correlationId = correlationId)
        val existingState = dao.getInboundSyncState(syncScopeKey)
        val check = connectionMonitor.checkNow("INBOUND_FULL_RESYNC_$triggerReason")
        if (check.connectionState != ClientConnectionState.ONLINE) {
            return@withLock recordConnectionHaltedState(
                syncScopeKey = syncScopeKey,
                connectionState = check.connectionState,
                errorCode = check.errorCode ?: check.connectionState.name,
                safeMessage = check.safeMessage,
                existingState = existingState,
                now = now,
                correlationId = correlationId,
            )
        }

        return@withLock executeOnlineInboundSync(
            syncScopeKey = syncScopeKey,
            scopes = scopes,
            forceFullResync = true,
            existingState = existingState,
            correlationId = correlationId,
        )
    }

    private suspend fun executeOnlineInboundSync(
        syncScopeKey: String,
        scopes: Set<String>,
        forceFullResync: Boolean,
        existingState: ClientInboundSyncStateEntity?,
        correlationId: String,
    ): InboundBatchSummary {
        val creds = credentialStore.load()
        val session = userSessionStore.load()
        val clientDeviceId = creds?.clientDeviceId
        val actorUserId = session?.userId

        if (forceFullResync ||
            existingState == null ||
            existingState.fullResyncRequired ||
            existingState.lastCursor == 0L
        ) {
            val modeLabel = if (forceFullResync || existingState?.fullResyncRequired == true) {
                "FULL_RESYNC"
            } else {
                "INITIAL_SNAPSHOT"
            }
            return runSnapshotSyncInternal(
                syncScopeKey = syncScopeKey,
                scopes = scopes,
                modeLabel = modeLabel,
                existingState = existingState,
                clientDeviceId = clientDeviceId,
                actorUserId = actorUserId,
                correlationId = correlationId,
            )
        }

        var workingCursor = existingState.lastCursor
        val startingCursor = workingCursor
        val knownHostEpoch = syncMetadataStore?.getHostSyncEpoch(syncScopeKey)
        var latestEpoch = knownHostEpoch
        var latestHostCursor: Long? = null
        var totalApplied = 0
        var totalSkipped = 0
        var totalDeferred = 0
        var totalTombstones = 0

        for (page in 0 until maxPagesPerRun) {
            when (
                val outcome = inboundRepository.fetchChanges(
                    cursor = workingCursor,
                    limit = deltaPageLimit,
                    scopes = scopes,
                    expectedHostEpoch = knownHostEpoch,
                )
            ) {
                is InboundChangesTransportOutcome.Success -> {
                    val resp = outcome.response
                    latestEpoch = resp.hostSyncEpoch
                    latestHostCursor = resp.latestHostCursor
                    if (resp.requiresFullResync) {
                        val markResyncState = (dao.getInboundSyncState(syncScopeKey)
                            ?: ClientInboundSyncStateEntity(syncScopeKey = syncScopeKey, updatedAt = clock()))
                            .copy(
                                inboundStatus = DatabaseConstants.InboundSyncStatus.FULL_RESYNC_REQUIRED,
                                fullResyncRequired = true,
                                resyncReason = resp.resyncReason ?: "HOST_REQUESTED_FULL_RESYNC",
                                updatedAt = clock(),
                            )
                        dao.saveInboundSyncState(markResyncState)
                        return runSnapshotSyncInternal(
                            syncScopeKey = syncScopeKey,
                            scopes = scopes,
                            modeLabel = "FULL_RESYNC",
                            existingState = markResyncState,
                            clientDeviceId = clientDeviceId,
                            actorUserId = actorUserId,
                            correlationId = correlationId,
                        )
                    }

                    val applyResult = changeApplier.applyDeltaBatch(
                        syncScopeKey = syncScopeKey,
                        response = resp,
                        clientDeviceId = clientDeviceId,
                        actorUserId = actorUserId,
                    )
                    workingCursor = applyResult.newCursor
                    totalApplied += applyResult.appliedCount
                    totalSkipped += applyResult.skippedCount
                    totalDeferred += applyResult.deferredConflictCount
                    totalTombstones += applyResult.tombstoneCount

                    if (!resp.hasMore) break
                }

                is InboundChangesTransportOutcome.CertificateFailure -> {
                    connectionMonitor.onPostRequestFailure(outcome.errorCode)
                    return recordConnectionHaltedState(
                        syncScopeKey = syncScopeKey,
                        connectionState = ClientConnectionState.CERTIFICATE_ERROR,
                        errorCode = outcome.errorCode,
                        safeMessage = outcome.safeMessage,
                        existingState = dao.getInboundSyncState(syncScopeKey),
                        now = clock(),
                        correlationId = correlationId,
                    )
                }

                is InboundChangesTransportOutcome.AuthFailure -> {
                    connectionMonitor.onPostRequestFailure(outcome.errorCode)
                    return recordConnectionHaltedState(
                        syncScopeKey = syncScopeKey,
                        connectionState = ClientConnectionState.AUTH_REQUIRED,
                        errorCode = outcome.errorCode,
                        safeMessage = outcome.safeMessage,
                        existingState = dao.getInboundSyncState(syncScopeKey),
                        now = clock(),
                        correlationId = correlationId,
                    )
                }

                is InboundChangesTransportOutcome.TransientFailure -> {
                    connectionMonitor.onPostRequestFailure(outcome.errorCode)
                    return recordConnectionHaltedState(
                        syncScopeKey = syncScopeKey,
                        connectionState = ClientConnectionState.HOST_UNAVAILABLE,
                        errorCode = outcome.errorCode,
                        safeMessage = outcome.safeMessage,
                        existingState = dao.getInboundSyncState(syncScopeKey),
                        now = clock(),
                        correlationId = correlationId,
                    )
                }

                is InboundChangesTransportOutcome.ProtocolError -> {
                    return recordConnectionHaltedState(
                        syncScopeKey = syncScopeKey,
                        connectionState = ClientConnectionState.HOST_UNAVAILABLE,
                        errorCode = outcome.errorCode,
                        safeMessage = outcome.safeMessage,
                        existingState = dao.getInboundSyncState(syncScopeKey),
                        now = clock(),
                        correlationId = correlationId,
                    )
                }
            }
        }

        val now = clock()
        syncMetadataStore?.saveHostSyncEpoch(syncScopeKey, latestEpoch)
        syncMetadataStore?.saveLatestHostCursor(syncScopeKey, maxOf(workingCursor, latestHostCursor ?: workingCursor))
        syncMetadataStore?.clearSafeError()

        val msg = buildString {
            append("Sinkronisasi inbound delta selesai (cursor $startingCursor -> $workingCursor): ")
            append("$totalApplied diterapkan")
            if (totalSkipped > 0) append(", $totalSkipped dilewati")
            if (totalDeferred > 0) append(", $totalDeferred ditangguhkan demi mutasi lokal")
            append(".")
        }
        val summary = InboundBatchSummary(
            syncScopeKey = syncScopeKey,
            mode = "DELTA",
            appliedCount = totalApplied,
            skippedStaleOrDuplicateCount = totalSkipped,
            deferredConflictCount = totalDeferred,
            tombstoneCount = totalTombstones,
            previousCursor = startingCursor,
            newCursor = workingCursor,
            safeMessage = msg,
            syncedAtEpochMs = now,
            correlationId = correlationId,
            hostSyncEpoch = latestEpoch,
            latestHostCursor = maxOf(workingCursor, latestHostCursor ?: workingCursor),
        )
        resultRepository.publishResult(summary)
        return summary
    }

    private suspend fun runSnapshotSyncInternal(
        syncScopeKey: String,
        scopes: Set<String>,
        modeLabel: String,
        existingState: ClientInboundSyncStateEntity?,
        clientDeviceId: String?,
        actorUserId: String?,
        correlationId: String,
    ): InboundBatchSummary {
        var offset = 0
        var initialWatermark: Long? = null
        var latestWatermark = 0L
        var resolvedHostEpoch: String? = null
        val collected = mutableListOf<InboundSyncChangeItem>()

        for (page in 0 until maxPagesPerRun) {
            when (
                val outcome = inboundRepository.fetchSnapshot(
                    offset = offset,
                    limit = snapshotPageLimit,
                    scopes = scopes,
                    watermark = initialWatermark,
                )
            ) {
                is InboundSnapshotTransportOutcome.Success -> {
                    val resp = outcome.response
                    if (initialWatermark == null) {
                        initialWatermark = resp.snapshotWatermark
                    }
                    latestWatermark = resp.snapshotWatermark
                    resolvedHostEpoch = resp.hostSyncEpoch
                    collected += resp.items
                    if (!resp.hasMore || resp.nextOffset <= offset) {
                        break
                    }
                    offset = resp.nextOffset
                }

                is InboundSnapshotTransportOutcome.CertificateFailure -> {
                    connectionMonitor.onPostRequestFailure(outcome.errorCode)
                    return recordConnectionHaltedState(
                        syncScopeKey = syncScopeKey,
                        connectionState = ClientConnectionState.CERTIFICATE_ERROR,
                        errorCode = outcome.errorCode,
                        safeMessage = outcome.safeMessage,
                        existingState = existingState,
                        now = clock(),
                        correlationId = correlationId,
                    )
                }

                is InboundSnapshotTransportOutcome.AuthFailure -> {
                    connectionMonitor.onPostRequestFailure(outcome.errorCode)
                    return recordConnectionHaltedState(
                        syncScopeKey = syncScopeKey,
                        connectionState = ClientConnectionState.AUTH_REQUIRED,
                        errorCode = outcome.errorCode,
                        safeMessage = outcome.safeMessage,
                        existingState = existingState,
                        now = clock(),
                        correlationId = correlationId,
                    )
                }

                is InboundSnapshotTransportOutcome.TransientFailure -> {
                    connectionMonitor.onPostRequestFailure(outcome.errorCode)
                    return recordConnectionHaltedState(
                        syncScopeKey = syncScopeKey,
                        connectionState = ClientConnectionState.HOST_UNAVAILABLE,
                        errorCode = outcome.errorCode,
                        safeMessage = outcome.safeMessage,
                        existingState = existingState,
                        now = clock(),
                        correlationId = correlationId,
                    )
                }

                is InboundSnapshotTransportOutcome.ProtocolError -> {
                    return recordConnectionHaltedState(
                        syncScopeKey = syncScopeKey,
                        connectionState = ClientConnectionState.HOST_UNAVAILABLE,
                        errorCode = outcome.errorCode,
                        safeMessage = outcome.safeMessage,
                        existingState = existingState,
                        now = clock(),
                        correlationId = correlationId,
                    )
                }
            }
        }

        val effectiveWatermark = initialWatermark ?: latestWatermark
        val applyRes = changeApplier.applyFullSnapshot(
            syncScopeKey = syncScopeKey,
            snapshotWatermark = effectiveWatermark,
            items = collected,
            modeLabel = modeLabel,
            clientDeviceId = clientDeviceId,
            actorUserId = actorUserId,
        )

        var totalApplied = applyRes.appliedCount
        var totalSkipped = applyRes.skippedCount
        var totalDeferred = applyRes.deferredConflictCount
        var totalTombstones = applyRes.tombstoneCount
        var finalCursor = applyRes.newCursor

        // Jika selama paginasi snapshot terjadi perubahan baru di Host, segera tarik selisih delta dari watermark awal
        if (latestWatermark > effectiveWatermark) {
            val deltaTail = executeDeltaTailAfterSnapshot(
                syncScopeKey = syncScopeKey,
                startCursor = effectiveWatermark,
                scopes = scopes,
                clientDeviceId = clientDeviceId,
                actorUserId = actorUserId,
            )
            totalApplied += deltaTail.appliedCount
            totalSkipped += deltaTail.skippedStaleOrDuplicateCount
            totalDeferred += deltaTail.deferredConflictCount
            totalTombstones += deltaTail.tombstoneCount
            finalCursor = maxOf(finalCursor, deltaTail.newCursor)
            deltaTail.hostSyncEpoch?.let { resolvedHostEpoch = it }
        }

        val now = clock()
        syncMetadataStore?.saveHostSyncEpoch(syncScopeKey, resolvedHostEpoch ?: DEFAULT_HOST_SYNC_EPOCH)
        syncMetadataStore?.saveLatestHostCursor(syncScopeKey, finalCursor)
        syncMetadataStore?.clearSafeError()

        val msg = buildString {
            append("$modeLabel selesai (watermark=$finalCursor): $totalApplied item diterapkan")
            if (totalDeferred > 0) append(", $totalDeferred ditangguhkan demi mutasi lokal")
            append(".")
        }
        val summary = InboundBatchSummary(
            syncScopeKey = syncScopeKey,
            mode = modeLabel,
            appliedCount = totalApplied,
            skippedStaleOrDuplicateCount = totalSkipped,
            deferredConflictCount = totalDeferred,
            tombstoneCount = totalTombstones,
            previousCursor = applyRes.previousCursor,
            newCursor = finalCursor,
            safeMessage = msg,
            syncedAtEpochMs = now,
            correlationId = correlationId,
            hostSyncEpoch = resolvedHostEpoch ?: DEFAULT_HOST_SYNC_EPOCH,
            latestHostCursor = finalCursor,
        )
        resultRepository.publishResult(summary)
        return summary
    }

    private suspend fun executeDeltaTailAfterSnapshot(
        syncScopeKey: String,
        startCursor: Long,
        scopes: Set<String>,
        clientDeviceId: String?,
        actorUserId: String?,
    ): InboundBatchSummary {
        var cursor = startCursor
        var applied = 0
        var skipped = 0
        var deferred = 0
        var tombstones = 0
        for (page in 0 until maxPagesPerRun) {
            val resp = when (
                val res = inboundRepository.fetchChanges(cursor = cursor, limit = deltaPageLimit, scopes = scopes)
            ) {
                is InboundChangesTransportOutcome.Success -> res.response
                else -> break
            }
            if (resp.requiresFullResync) break
            val appliedBatch = changeApplier.applyDeltaBatch(
                syncScopeKey = syncScopeKey,
                response = resp,
                clientDeviceId = clientDeviceId,
                actorUserId = actorUserId,
            )
            cursor = appliedBatch.newCursor
            applied += appliedBatch.appliedCount
            skipped += appliedBatch.skippedCount
            deferred += appliedBatch.deferredConflictCount
            tombstones += appliedBatch.tombstoneCount
            if (!resp.hasMore) break
        }
        return InboundBatchSummary(
            syncScopeKey = syncScopeKey,
            mode = "DELTA",
            appliedCount = applied,
            skippedStaleOrDuplicateCount = skipped,
            deferredConflictCount = deferred,
            tombstoneCount = tombstones,
            previousCursor = startCursor,
            newCursor = cursor,
        )
    }

    private suspend fun recordConnectionHaltedState(
        syncScopeKey: String,
        connectionState: ClientConnectionState,
        errorCode: String,
        safeMessage: String,
        existingState: ClientInboundSyncStateEntity?,
        now: Long,
        correlationId: String,
    ): InboundBatchSummary {
        val prevCursor = existingState?.lastCursor ?: 0L
        val cleanMsg = SafeSyncLogSanitizer.sanitizeMessage(safeMessage)
        syncMetadataStore?.recordCycleDiagnostics(
            correlationId = correlationId,
            safeErrorSummary = cleanMsg,
            errorTimestampEpochMs = now,
        )
        val (statusCode, failures, nextRetry) = when (connectionState) {
            ClientConnectionState.CERTIFICATE_ERROR -> Triple(
                DatabaseConstants.InboundSyncStatus.CERTIFICATE_ERROR,
                (existingState?.consecutiveFailures ?: 0) + 1,
                null,
            )
            ClientConnectionState.AUTH_REQUIRED -> Triple(
                DatabaseConstants.InboundSyncStatus.AUTH_REQUIRED,
                (existingState?.consecutiveFailures ?: 0) + 1,
                null,
            )
            ClientConnectionState.OFFLINE -> {
                val nextCount = (existingState?.consecutiveFailures ?: 0) + 1
                Triple(
                    DatabaseConstants.InboundSyncStatus.OFFLINE,
                    nextCount,
                    now + computeBackoffDelayMs(nextCount - 1),
                )
            }
            else -> {
                val nextCount = (existingState?.consecutiveFailures ?: 0) + 1
                Triple(
                    DatabaseConstants.InboundSyncStatus.FAILED,
                    nextCount,
                    now + computeBackoffDelayMs(nextCount - 1),
                )
            }
        }

        val updated = (existingState ?: ClientInboundSyncStateEntity(
            syncScopeKey = syncScopeKey,
            updatedAt = now,
        )).copy(
            inboundStatus = statusCode,
            consecutiveFailures = failures,
            nextRetryAtEpochMs = nextRetry,
            lastErrorCode = errorCode,
            lastSafeErrorMessage = cleanMsg,
            updatedAt = now,
        )
        dao.saveInboundSyncState(updated)
        dao.insertClientSyncLog(
            ClientSyncLogEntity(
                logId = IdGenerator.newPermanentId("cslog"),
                connectionStatus = connectionState.code,
                errorCode = errorCode,
                outcome = statusCode,
                message = SafeSyncLogSanitizer.sanitizeMessage("[$correlationId] $cleanMsg"),
                loggedAt = now,
            ),
        )

        val summary = InboundBatchSummary(
            syncScopeKey = syncScopeKey,
            mode = "NONE",
            previousCursor = prevCursor,
            newCursor = prevCursor,
            haltedDueToConnectionState = connectionState,
            safeMessage = cleanMsg,
            correlationId = correlationId,
        )
        resultRepository.publishResult(summary)
        return summary
    }
}
