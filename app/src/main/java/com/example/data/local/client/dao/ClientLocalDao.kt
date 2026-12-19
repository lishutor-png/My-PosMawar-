package com.example.data.local.client.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.local.client.entity.ClientCachedFamilyEntity
import com.example.data.local.client.entity.ClientCachedParticipantEntity
import com.example.data.local.client.entity.ClientCachedSessionEntity
import com.example.data.local.client.entity.ClientConflictSummaryEntity
import com.example.data.local.client.entity.ClientDeviceStateEntity
import com.example.data.local.client.entity.ClientInboundSyncStateEntity
import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.client.entity.ClientSyncLogEntity
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.entity.CategoryCountRow
import kotlinx.coroutines.flow.Flow

data class ClientMutationCountsRow(
    val pendingCount: Int = 0,
    val syncingCount: Int = 0,
    val retryWaitCount: Int = 0,
    val conflictCount: Int = 0,
    val rejectedCount: Int = 0,
    val acknowledgedCount: Int = 0,
    val cancelledCount: Int = 0,
) {
    val waitingCount: Int get() = pendingCount + syncingCount + retryWaitCount
    val failedOrConflictCount: Int get() = rejectedCount + conflictCount
    val activeUnacknowledgedCount: Int get() = waitingCount + failedOrConflictCount
}

@Dao
interface ClientLocalDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedFamilies(families: List<ClientCachedFamilyEntity>)

    @Query("SELECT * FROM client_cached_families WHERE family_id = :familyId LIMIT 1")
    suspend fun getCachedFamilyById(familyId: String): ClientCachedFamilyEntity?

    @Query("SELECT * FROM client_cached_families ORDER BY head_of_family_name ASC")
    suspend fun getAllCachedFamilies(): List<ClientCachedFamilyEntity>

    @Query("DELETE FROM client_cached_families WHERE family_id = :familyId")
    suspend fun deleteCachedFamilyById(familyId: String)

    @Query("SELECT * FROM client_cached_families WHERE is_deleted = 0 ORDER BY head_of_family_name ASC")
    fun observeCachedFamilies(): Flow<List<ClientCachedFamilyEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedParticipants(participants: List<ClientCachedParticipantEntity>)

    @Query("SELECT * FROM client_cached_participants WHERE participant_id = :participantId LIMIT 1")
    suspend fun getCachedParticipantById(participantId: String): ClientCachedParticipantEntity?

    @Query("SELECT * FROM client_cached_participants ORDER BY full_name ASC")
    suspend fun getAllCachedParticipants(): List<ClientCachedParticipantEntity>

    @Query("DELETE FROM client_cached_participants WHERE participant_id = :participantId")
    suspend fun deleteCachedParticipantById(participantId: String)

    @Query("SELECT * FROM client_cached_participants WHERE is_deleted = 0 ORDER BY full_name ASC")
    fun observeCachedParticipants(): Flow<List<ClientCachedParticipantEntity>>

    @Query(
        """
        SELECT * FROM client_cached_participants
        WHERE is_deleted = 0
          AND (full_name LIKE '%' || :query || '%' OR participant_code LIKE '%' || :query || '%')
        ORDER BY full_name ASC
        """,
    )
    fun searchCachedParticipants(query: String): Flow<List<ClientCachedParticipantEntity>>

    @Query(
        """
        SELECT primary_category AS category, COUNT(*) AS total
        FROM client_cached_participants
        WHERE is_deleted = 0
        GROUP BY primary_category
        """,
    )
    fun observeCachedCategoryCounts(): Flow<List<CategoryCountRow>>

    @Query("SELECT * FROM client_cached_participants WHERE qr_token = :qrToken AND is_deleted = 0 LIMIT 1")
    suspend fun findCachedParticipantByQrToken(qrToken: String): ClientCachedParticipantEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedSessions(sessions: List<ClientCachedSessionEntity>)

    @Query("SELECT * FROM client_cached_sessions WHERE session_id = :sessionId LIMIT 1")
    suspend fun getCachedSessionById(sessionId: String): ClientCachedSessionEntity?

    @Query("SELECT * FROM client_cached_sessions ORDER BY session_date DESC")
    suspend fun getAllCachedSessions(): List<ClientCachedSessionEntity>

    @Query("DELETE FROM client_cached_sessions WHERE session_id = :sessionId")
    suspend fun deleteCachedSessionById(sessionId: String)

    @Query("SELECT * FROM client_cached_sessions WHERE is_deleted = 0 ORDER BY session_date DESC")
    fun observeCachedSessions(): Flow<List<ClientCachedSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun enqueuePendingMutation(mutation: ClientPendingMutationEntity)

    @Update
    suspend fun updatePendingMutation(mutation: ClientPendingMutationEntity)

    @Query("SELECT * FROM client_pending_mutations WHERE status IN ('PENDING', 'RETRY_WAIT') ORDER BY sequence_number ASC, created_at ASC")
    fun observePendingMutations(): Flow<List<ClientPendingMutationEntity>>

    @Query("SELECT COUNT(*) FROM client_pending_mutations WHERE status IN ('PENDING', 'SYNCING', 'RETRY_WAIT')")
    fun observePendingMutationCount(): Flow<Int>

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.PENDING}' THEN 1 ELSE 0 END), 0) AS pendingCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.SYNCING}' THEN 1 ELSE 0 END), 0) AS syncingCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.RETRY_WAIT}' THEN 1 ELSE 0 END), 0) AS retryWaitCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.CONFLICT}' THEN 1 ELSE 0 END), 0) AS conflictCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.REJECTED}' THEN 1 ELSE 0 END), 0) AS rejectedCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED}' THEN 1 ELSE 0 END), 0) AS acknowledgedCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.CANCELLED}' THEN 1 ELSE 0 END), 0) AS cancelledCount
        FROM client_pending_mutations
        """,
    )
    fun observeMutationCounts(): Flow<ClientMutationCountsRow>

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.PENDING}' THEN 1 ELSE 0 END), 0) AS pendingCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.SYNCING}' THEN 1 ELSE 0 END), 0) AS syncingCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.RETRY_WAIT}' THEN 1 ELSE 0 END), 0) AS retryWaitCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.CONFLICT}' THEN 1 ELSE 0 END), 0) AS conflictCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.REJECTED}' THEN 1 ELSE 0 END), 0) AS rejectedCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED}' THEN 1 ELSE 0 END), 0) AS acknowledgedCount,
            COALESCE(SUM(CASE WHEN status = '${DatabaseConstants.ClientMutationStatus.CANCELLED}' THEN 1 ELSE 0 END), 0) AS cancelledCount
        FROM client_pending_mutations
        """,
    )
    suspend fun getMutationCountsSnapshot(): ClientMutationCountsRow

    @Query("SELECT * FROM client_pending_mutations ORDER BY sequence_number DESC, created_at DESC")
    fun observeAllMutations(): Flow<List<ClientPendingMutationEntity>>

    @Query("SELECT * FROM client_pending_mutations ORDER BY sequence_number ASC, created_at ASC")
    suspend fun getAllMutationsAscending(): List<ClientPendingMutationEntity>

    @Query("SELECT * FROM client_pending_mutations WHERE mutation_id = :mutationId LIMIT 1")
    suspend fun getMutationById(mutationId: String): ClientPendingMutationEntity?

    @Query("SELECT * FROM client_pending_mutations WHERE mutation_id = :mutationId LIMIT 1")
    fun observeMutationById(mutationId: String): Flow<ClientPendingMutationEntity?>

    @Query("SELECT * FROM client_pending_mutations WHERE idempotency_key = :idempotencyKey LIMIT 1")
    suspend fun getMutationByIdempotencyKey(idempotencyKey: String): ClientPendingMutationEntity?

    @Query(
        """
        SELECT * FROM client_pending_mutations
        WHERE status IN ('${DatabaseConstants.ClientMutationStatus.PENDING}', '${DatabaseConstants.ClientMutationStatus.RETRY_WAIT}')
          AND (next_retry_at IS NULL OR next_retry_at <= :nowEpochMs)
        ORDER BY sequence_number ASC, created_at ASC
        """,
    )
    suspend fun getDueRetryableMutations(nowEpochMs: Long): List<ClientPendingMutationEntity>

    @Query("SELECT MAX(sequence_number) FROM client_pending_mutations WHERE client_device_id = :clientDeviceId")
    suspend fun getMaxSequenceNumberForDevice(clientDeviceId: String): Long?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertClientSyncLog(log: ClientSyncLogEntity)

    @Query("SELECT * FROM client_sync_logs WHERE mutation_id = :mutationId ORDER BY logged_at DESC")
    fun observeLogsForMutation(mutationId: String): Flow<List<ClientSyncLogEntity>>

    @Query("SELECT * FROM client_sync_logs ORDER BY logged_at DESC LIMIT :limit")
    fun observeRecentSyncLogs(limit: Int = 50): Flow<List<ClientSyncLogEntity>>

    @Query("SELECT * FROM client_sync_logs ORDER BY logged_at DESC LIMIT :limit")
    suspend fun getRecentSyncLogs(limit: Int = 100): List<ClientSyncLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveClientDeviceState(state: ClientDeviceStateEntity)

    @Query("SELECT * FROM client_device_state WHERE state_id = 'singleton_client_state' LIMIT 1")
    fun observeClientDeviceState(): Flow<ClientDeviceStateEntity?>

    @Query("SELECT * FROM client_device_state WHERE state_id = 'singleton_client_state' LIMIT 1")
    suspend fun getClientDeviceState(): ClientDeviceStateEntity?

    @Transaction
    suspend fun updateLastSyncEpochMs(syncEpochMs: Long, updatedAt: Long = syncEpochMs) {
        val current = getClientDeviceState()
        val updated = (current ?: ClientDeviceStateEntity(updatedAt = updatedAt)).copy(
            lastSyncEpochMs = syncEpochMs,
            updatedAt = updatedAt,
        )
        saveClientDeviceState(updated)
    }

    @Query("DELETE FROM client_device_state")
    suspend fun clearClientDeviceState()

    @Transaction
    suspend fun enqueueMutationAtomically(
        mutationTemplate: ClientPendingMutationEntity,
        initialLogMessage: String,
        connectionStatus: String,
    ): ClientPendingMutationEntity {
        val currentState = getClientDeviceState()
        val deviceId = mutationTemplate.clientDeviceId.ifBlank {
            currentState?.clientDeviceId ?: currentState?.pairedHostDeviceId ?: "local_client"
        }
        val maxInTable = getMaxSequenceNumberForDevice(deviceId) ?: 0L
        val stateLastSeq = if (currentState?.clientDeviceId == null || currentState.clientDeviceId == deviceId) {
            currentState?.lastSequenceNumber ?: 0L
        } else {
            0L
        }
        val assignedSequence = maxOf(maxInTable, stateLastSeq) + 1L
        val finalMutation = mutationTemplate.copy(
            clientDeviceId = deviceId,
            sequenceNumber = assignedSequence,
            createdAtClient = if (mutationTemplate.createdAtClient > 0L) mutationTemplate.createdAtClient else mutationTemplate.createdAt,
        )
        enqueuePendingMutation(finalMutation)

        val nextState = (currentState ?: ClientDeviceStateEntity(updatedAt = finalMutation.updatedAt)).copy(
            clientDeviceId = currentState?.clientDeviceId ?: deviceId,
            lastSequenceNumber = assignedSequence,
            updatedAt = finalMutation.updatedAt,
        )
        saveClientDeviceState(nextState)

        insertClientSyncLog(
            ClientSyncLogEntity(
                logId = IdGenerator.newPermanentId("cslog"),
                mutationId = finalMutation.mutationId,
                clientDeviceId = finalMutation.clientDeviceId,
                actorUserId = finalMutation.actorUserId,
                connectionStatus = connectionStatus,
                outcome = DatabaseConstants.ClientMutationStatus.PENDING,
                message = initialLogMessage,
                loggedAt = finalMutation.createdAt,
            ),
        )
        return finalMutation
    }

    @Transaction
    suspend fun transitionMutationAndLog(
        updatedMutation: ClientPendingMutationEntity,
        logOutcome: String,
        logMessage: String,
        connectionStatus: String? = null,
        errorCode: String? = null,
    ) {
        updatePendingMutation(updatedMutation)
        insertClientSyncLog(
            ClientSyncLogEntity(
                logId = IdGenerator.newPermanentId("cslog"),
                mutationId = updatedMutation.mutationId,
                clientDeviceId = updatedMutation.clientDeviceId,
                actorUserId = updatedMutation.actorUserId,
                connectionStatus = connectionStatus,
                errorCode = errorCode,
                outcome = logOutcome,
                message = logMessage,
                loggedAt = updatedMutation.updatedAt,
            ),
        )
    }

    @Transaction
    suspend fun upsertConnectionTelemetry(
        clientDeviceId: String?,
        pairedHostDeviceId: String?,
        pairedHostIp: String?,
        pairedHostPort: Int?,
        connectionStatus: String,
        checkedAtEpochMs: Long,
        connectedAtEpochMs: Long?,
        authStatus: String?,
        certStatus: String?,
        errorCode: String?,
        errorMessage: String?,
    ) {
        val current = getClientDeviceState()
        val updated = (current ?: ClientDeviceStateEntity(updatedAt = checkedAtEpochMs)).copy(
            clientDeviceId = clientDeviceId ?: current?.clientDeviceId,
            pairedHostDeviceId = pairedHostDeviceId ?: current?.pairedHostDeviceId,
            pairedHostIp = pairedHostIp ?: current?.pairedHostIp,
            pairedHostPort = pairedHostPort ?: current?.pairedHostPort,
            connectionStatus = connectionStatus,
            lastConnectedAt = connectedAtEpochMs ?: current?.lastConnectedAt,
            lastCheckedAt = checkedAtEpochMs,
            lastAuthStatus = authStatus,
            lastCertStatus = certStatus,
            lastErrorCode = errorCode,
            lastErrorMessage = errorMessage,
            updatedAt = checkedAtEpochMs,
        )
        saveClientDeviceState(updated)
    }

    // --- Stage 8C: Pending Mutation Protection & Inbound Sync State ---

    @Query(
        """
        SELECT * FROM client_pending_mutations
        WHERE entity_id = :entityId
          AND UPPER(entity_type) IN (:entityTypeAliases)
          AND status IN (
              '${DatabaseConstants.ClientMutationStatus.PENDING}',
              '${DatabaseConstants.ClientMutationStatus.SYNCING}',
              '${DatabaseConstants.ClientMutationStatus.RETRY_WAIT}',
              '${DatabaseConstants.ClientMutationStatus.CONFLICT}',
              '${DatabaseConstants.ClientMutationStatus.REJECTED}'
          )
        ORDER BY sequence_number ASC
        """,
    )
    suspend fun getActivePendingMutationsForEntity(
        entityId: String,
        entityTypeAliases: List<String>,
    ): List<ClientPendingMutationEntity>

    @Query(
        """
        SELECT * FROM client_pending_mutations
        WHERE status IN (
              '${DatabaseConstants.ClientMutationStatus.PENDING}',
              '${DatabaseConstants.ClientMutationStatus.SYNCING}',
              '${DatabaseConstants.ClientMutationStatus.RETRY_WAIT}',
              '${DatabaseConstants.ClientMutationStatus.CONFLICT}',
              '${DatabaseConstants.ClientMutationStatus.REJECTED}'
          )
        ORDER BY sequence_number ASC
        """,
    )
    suspend fun getAllActiveUnacknowledgedMutations(): List<ClientPendingMutationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveInboundSyncState(state: ClientInboundSyncStateEntity)

    @Query("SELECT * FROM client_inbound_sync_state WHERE sync_scope_key = :scopeKey LIMIT 1")
    suspend fun getInboundSyncState(scopeKey: String = "DEFAULT"): ClientInboundSyncStateEntity?

    @Query("SELECT * FROM client_inbound_sync_state WHERE sync_scope_key = :scopeKey LIMIT 1")
    fun observeInboundSyncState(scopeKey: String = "DEFAULT"): Flow<ClientInboundSyncStateEntity?>

    @Query("SELECT * FROM client_inbound_sync_state ORDER BY sync_scope_key ASC")
    fun observeAllInboundSyncStates(): Flow<List<ClientInboundSyncStateEntity>>

    // --- Stage 8D: Client Conflict Summaries & Pending Conflict Flag Helpers ---

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConflictSummary(summary: ClientConflictSummaryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConflictSummaries(summaries: List<ClientConflictSummaryEntity>)

    @Query("SELECT * FROM client_conflict_summaries WHERE conflict_id = :conflictId LIMIT 1")
    suspend fun getConflictSummaryById(conflictId: String): ClientConflictSummaryEntity?

    @Query("SELECT * FROM client_conflict_summaries WHERE mutation_id = :mutationId LIMIT 1")
    suspend fun getConflictSummaryByMutationId(mutationId: String): ClientConflictSummaryEntity?

    @Query("SELECT * FROM client_conflict_summaries ORDER BY updated_at DESC")
    suspend fun getAllConflictSummaries(): List<ClientConflictSummaryEntity>

    @Query("SELECT * FROM client_conflict_summaries ORDER BY updated_at DESC")
    fun observeConflictSummaries(): Flow<List<ClientConflictSummaryEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM client_conflict_summaries
        WHERE conflict_status IN ('${DatabaseConstants.ConflictStatus.OPEN}', '${DatabaseConstants.ConflictStatus.UNDER_REVIEW}', '${DatabaseConstants.ConflictStatus.DEFERRED}')
        """,
    )
    fun observeUnresolvedClientConflictCount(): Flow<Int>

    @Query("UPDATE client_cached_families SET has_pending_conflict = :hasConflict WHERE family_id = :familyId")
    suspend fun setFamilyPendingConflict(familyId: String, hasConflict: Boolean)

    @Query("UPDATE client_cached_participants SET has_pending_conflict = :hasConflict WHERE participant_id = :participantId")
    suspend fun setParticipantPendingConflict(participantId: String, hasConflict: Boolean)

    @Query("UPDATE client_cached_sessions SET has_pending_conflict = :hasConflict WHERE session_id = :sessionId")
    suspend fun setSessionPendingConflict(sessionId: String, hasConflict: Boolean)
}
