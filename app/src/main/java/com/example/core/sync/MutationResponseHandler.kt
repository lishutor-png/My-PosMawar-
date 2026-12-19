package com.example.core.sync

import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientConflictSummaryEntity
import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.common.DatabaseConstants

/**
 * Memproses respons per item mutasi dari Host dan memperbarui antrean lokal Client secara ketat:
 * - ACCEPTED & ALREADY_APPLIED -> ACKNOWLEDGED (idempoten, butuh hostTransactionId & acknowledgedAtHost)
 * - RETRYABLE -> RETRY_WAIT (mematuhi retry_after atau backoff eksponensial + batas maksimum retry)
 * - CONFLICT -> CONFLICT (dipertahankan untuk audit & resolusi manual)
 * - REJECTED -> REJECTED (dipertahankan untuk audit, tidak pernah dihapus diam-diam)
 * - AUTH_REQUIRED -> RETRY_WAIT tanpa menaikkan retryCount (menghentikan batch)
 */
class MutationResponseHandler(
    private val mutationStore: MutationStore,
    private val statusManager: MutationStatusManager,
    private val clientDatabase: PosMawarClientDatabase,
    private val maxRetryCount: Int = DefaultSyncScheduler.DEFAULT_MAX_RETRY_COUNT,
    private val backoffCalculator: (Int) -> Long = { retryIndex ->
        val raw = 2_000L * (1L shl retryIndex.coerceIn(0, 6))
        raw.coerceAtMost(120_000L)
    },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun applyBatchResponse(
        sentEntities: List<ClientPendingMutationEntity>,
        response: OutboundBatchResponse,
    ): OutboundBatchUploadSummary {
        val byId = response.results.associateBy { it.mutationId }
        val now = clock()
        var accepted = 0
        var alreadyApplied = 0
        var retryable = 0
        var conflicts = 0
        var rejected = 0
        var authRequired = 0

        for (entity in sentEntities) {
            val res = byId[entity.mutationId]
            if (res == null) {
                val delayMs = backoffCalculator(entity.retryCount)
                statusManager.markRetryWait(
                    mutationId = entity.mutationId,
                    nextRetryAtEpochMs = now + delayMs,
                    errorCode = "MISSING_ITEM_RESULT",
                    errorMessage = "Host tidak menyertakan hasil mutasi pada respons batch; dijadwalkan ulang aman.",
                    incrementRetryCount = true,
                    connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                )
                retryable++
                continue
            }

            when (res.status) {
                HostMutationResponseStatus.ACCEPTED -> {
                    val trxId = res.hostTransactionId.orEmpty()
                    val ackAt = res.acknowledgedAtHost ?: response.processedAtHost
                    val ackRes = statusManager.markAcknowledged(
                        mutationId = entity.mutationId,
                        hostTransactionId = trxId,
                        acknowledgedAtHostEpochMs = ackAt,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                    )
                    if (ackRes.isSuccess) {
                        if (res.autoMerged && !res.conflictId.isNullOrBlank()) {
                            upsertClientConflictSummary(
                                entity = entity,
                                conflictId = res.conflictId,
                                conflictType = res.conflictType ?: DatabaseConstants.ConflictType.FIELD_CONFLICT,
                                conflictStatus = res.conflictStatus ?: DatabaseConstants.ConflictStatus.AUTO_MERGED,
                                currentHostVersion = res.currentHostVersion ?: entity.baseVersion,
                                safeSummary = res.safeErrorMessage ?: "Perubahan digabung otomatis secara aman di Host.",
                                resolutionStrategy = res.resolutionStrategy ?: DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE,
                                resolvedAt = ackAt,
                                now = now,
                            )
                        }
                        clearPendingConflictFlagIfNoRemaining(entity)
                        accepted++
                    } else {
                        statusManager.markRetryWait(
                            mutationId = entity.mutationId,
                            nextRetryAtEpochMs = now + backoffCalculator(entity.retryCount),
                            errorCode = "MISSING_HOST_ACK_METADATA",
                            errorMessage = ackRes.exceptionOrNull()?.message ?: "Konfirmasi Host tidak lengkap.",
                            incrementRetryCount = true,
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                        )
                        retryable++
                    }
                }

                HostMutationResponseStatus.ALREADY_APPLIED -> {
                    val trxId = res.hostTransactionId?.takeIf { it.isNotBlank() } ?: "idem_${entity.mutationId}"
                    val ackAt = res.acknowledgedAtHost ?: response.processedAtHost
                    statusManager.markAcknowledged(
                        mutationId = entity.mutationId,
                        hostTransactionId = trxId,
                        acknowledgedAtHostEpochMs = ackAt,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                    )
                    clearPendingConflictFlagIfNoRemaining(entity)
                    alreadyApplied++
                }

                HostMutationResponseStatus.RETRYABLE -> {
                    val nextAttempt = entity.retryCount + 1
                    val errCode = res.errorCode ?: "HOST_RETRYABLE"
                    val errMsg = res.safeErrorMessage ?: "Host meminta coba ulang sementara."
                    if (nextAttempt >= maxRetryCount) {
                        statusManager.markRejected(
                            mutationId = entity.mutationId,
                            errorCode = "MAX_RETRY_EXCEEDED",
                            errorMessage = "Batas maksimum percobaan ($maxRetryCount) tercapai ($errCode): $errMsg",
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                        )
                        rejected++
                    } else {
                        val delayMs = res.retryAfterMs?.takeIf { it > 0L } ?: backoffCalculator(entity.retryCount)
                        statusManager.markRetryWait(
                            mutationId = entity.mutationId,
                            nextRetryAtEpochMs = now + delayMs,
                            errorCode = errCode,
                            errorMessage = errMsg,
                            incrementRetryCount = true,
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                        )
                        retryable++
                    }
                }

                HostMutationResponseStatus.CONFLICT -> {
                    val errorCode = res.errorCode ?: "VERSION_CONFLICT"
                    val safeMsg = res.safeErrorMessage ?: "Konflik versi dengan data resmi di Host."
                    statusManager.markConflict(
                        mutationId = entity.mutationId,
                        errorCode = errorCode,
                        errorMessage = safeMsg,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                    )
                    upsertClientConflictSummary(
                        entity = entity,
                        conflictId = res.conflictId ?: "cfl_local_${entity.mutationId}",
                        conflictType = res.conflictType ?: errorCode,
                        conflictStatus = res.conflictStatus ?: DatabaseConstants.ConflictStatus.OPEN,
                        currentHostVersion = res.currentHostVersion ?: entity.baseVersion,
                        safeSummary = safeMsg,
                        resolutionStrategy = res.resolutionStrategy,
                        resolvedAt = null,
                        now = now,
                    )
                    setEntityPendingConflictFlag(entity.entityType, entity.entityId, true)
                    conflicts++
                }

                HostMutationResponseStatus.REJECTED -> {
                    statusManager.markRejected(
                        mutationId = entity.mutationId,
                        errorCode = res.errorCode ?: "HOST_REJECTED",
                        errorMessage = res.safeErrorMessage ?: "Mutasi ditolak oleh validasi Host.",
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                    )
                    rejected++
                }

                HostMutationResponseStatus.AUTH_REQUIRED -> {
                    statusManager.markRetryWait(
                        mutationId = entity.mutationId,
                        nextRetryAtEpochMs = now + backoffCalculator(entity.retryCount),
                        errorCode = res.errorCode ?: "AUTH_REQUIRED",
                        errorMessage = res.safeErrorMessage ?: "Autentikasi ulang kader diperlukan.",
                        incrementRetryCount = false,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.AUTH_REQUIRED,
                    )
                    authRequired++
                }
            }
        }

        val syncTimestamp = response.processedAtHost.takeIf { it > 0L } ?: now
        clientDatabase.clientLocalDao().updateLastSyncEpochMs(syncTimestamp, now)

        val evaluated = sentEntities.size
        return OutboundBatchUploadSummary(
            batchId = response.batchId,
            evaluatedCount = evaluated,
            acceptedCount = accepted,
            alreadyAppliedCount = alreadyApplied,
            retryableCount = retryable,
            conflictCount = conflicts,
            rejectedCount = rejected,
            authRequiredCount = authRequired,
            haltedDueToConnectionState = if (authRequired > 0) ClientConnectionState.AUTH_REQUIRED else null,
            safeMessage = buildSummaryMessage(evaluated, accepted, alreadyApplied, retryable, conflicts, rejected, authRequired),
            processedAtEpochMs = syncTimestamp,
        )
    }

    suspend fun revertBatchOnTransportFailure(
        sentEntities: List<ClientPendingMutationEntity>,
        errorCode: String,
        safeMessage: String,
        connectionStatus: String,
        incrementRetryCount: Boolean,
        pauseRetryIndefinitely: Boolean = false,
    ) {
        val now = clock()
        for (entity in sentEntities) {
            val latest = mutationStore.getById(entity.mutationId) ?: entity
            val st = MutationSyncState.fromCode(latest.status)
            if (st == MutationSyncState.ACKNOWLEDGED || st == MutationSyncState.CANCELLED ||
                st == MutationSyncState.REJECTED || st == MutationSyncState.CONFLICT
            ) {
                continue
            }
            if (incrementRetryCount && latest.retryCount + 1 >= maxRetryCount) {
                statusManager.markRejected(
                    mutationId = latest.mutationId,
                    errorCode = "MAX_RETRY_EXCEEDED",
                    errorMessage = "Batas percobaan maksimum ($maxRetryCount) tercapai ($errorCode): $safeMessage",
                    connectionStatus = connectionStatus,
                )
            } else {
                val nextRetry = if (pauseRetryIndefinitely) {
                    Long.MAX_VALUE / 2L
                } else {
                    now + backoffCalculator(latest.retryCount)
                }
                statusManager.markRetryWait(
                    mutationId = latest.mutationId,
                    nextRetryAtEpochMs = nextRetry,
                    errorCode = errorCode,
                    errorMessage = safeMessage,
                    incrementRetryCount = incrementRetryCount,
                    connectionStatus = connectionStatus,
                )
            }
        }
    }

    suspend fun recordConflictFromLookup(
        entity: ClientPendingMutationEntity,
        lookup: HostMutationLookupResponse,
    ) {
        val now = clock()
        val errorCode = lookup.errorCode ?: lookup.conflictType ?: "VERSION_CONFLICT"
        val safeMsg = lookup.safeErrorMessage ?: "Konflik versi dengan data resmi di Host."
        statusManager.markConflict(
            mutationId = entity.mutationId,
            errorCode = errorCode,
            errorMessage = safeMsg,
            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
        )
        upsertClientConflictSummary(
            entity = entity,
            conflictId = lookup.conflictId ?: "cfl_local_${entity.mutationId}",
            conflictType = lookup.conflictType ?: errorCode,
            conflictStatus = lookup.conflictStatus ?: DatabaseConstants.ConflictStatus.OPEN,
            currentHostVersion = lookup.currentHostVersion ?: entity.baseVersion,
            safeSummary = safeMsg,
            resolutionStrategy = null,
            resolvedAt = null,
            now = now,
        )
        setEntityPendingConflictFlag(entity.entityType, entity.entityId, true)
    }

    private suspend fun upsertClientConflictSummary(
        entity: ClientPendingMutationEntity,
        conflictId: String,
        conflictType: String,
        conflictStatus: String,
        currentHostVersion: Long,
        safeSummary: String,
        resolutionStrategy: String?,
        resolvedAt: Long?,
        now: Long,
    ) {
        val canonicalType = DatabaseConstants.InboundSyncEntityType.normalize(entity.entityType)
        clientDatabase.clientLocalDao().upsertConflictSummary(
            ClientConflictSummaryEntity(
                conflictId = conflictId,
                mutationId = entity.mutationId,
                entityType = canonicalType,
                entityId = entity.entityId,
                entityDisplayLabel = "$canonicalType ${entity.entityId}",
                conflictType = conflictType,
                conflictStatus = conflictStatus,
                severity = if (DatabaseConstants.ConflictStatus.isTerminal(conflictStatus)) {
                    DatabaseConstants.ConflictSeverity.INFO
                } else {
                    DatabaseConstants.ConflictSeverity.MEDIUM
                },
                clientBaseVersion = entity.baseVersion,
                currentHostVersion = currentHostVersion,
                safeSummary = SafeSyncLogSanitizer.sanitizeMessage(safeSummary),
                resolutionStrategy = resolutionStrategy,
                resolutionNote = null,
                detectedAt = now,
                resolvedAt = resolvedAt,
                updatedAt = now,
            ),
        )
    }

    private suspend fun setEntityPendingConflictFlag(
        entityType: String,
        entityId: String,
        hasConflict: Boolean,
    ) {
        val dao = clientDatabase.clientLocalDao()
        when (DatabaseConstants.InboundSyncEntityType.normalize(entityType)) {
            DatabaseConstants.InboundSyncEntityType.FAMILY -> dao.setFamilyPendingConflict(entityId, hasConflict)
            DatabaseConstants.InboundSyncEntityType.PARTICIPANT -> dao.setParticipantPendingConflict(entityId, hasConflict)
            DatabaseConstants.InboundSyncEntityType.SESSION -> dao.setSessionPendingConflict(entityId, hasConflict)
        }
    }

    private suspend fun clearPendingConflictFlagIfNoRemaining(entity: ClientPendingMutationEntity) {
        val dao = clientDatabase.clientLocalDao()
        val canonical = DatabaseConstants.InboundSyncEntityType.normalize(entity.entityType)
        val remaining = dao.getActivePendingMutationsForEntity(
            entityId = entity.entityId,
            entityTypeAliases = listOf(canonical, entity.entityType),
        )
        if (remaining.isEmpty()) {
            setEntityPendingConflictFlag(entity.entityType, entity.entityId, false)
        }
    }

    private fun buildSummaryMessage(
        evaluated: Int,
        accepted: Int,
        alreadyApplied: Int,
        retryable: Int,
        conflicts: Int,
        rejected: Int,
        authRequired: Int,
    ): String = buildString {
        append("Sinkronisasi selesai: $evaluated mutasi diproses")
        val parts = mutableListOf<String>()
        if (accepted > 0) parts += "$accepted diterima Host"
        if (alreadyApplied > 0) parts += "$alreadyApplied sudah diterapkan (idempoten)"
        if (retryable > 0) parts += "$retryable menunggu coba ulang"
        if (conflicts > 0) parts += "$conflicts konflik"
        if (rejected > 0) parts += "$rejected ditolak"
        if (authRequired > 0) parts += "$authRequired butuh login ulang"
        if (parts.isNotEmpty()) {
            append(" (${parts.joinToString(", ")})")
        }
        append(".")
    }
}
