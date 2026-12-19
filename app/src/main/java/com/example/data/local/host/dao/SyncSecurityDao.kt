package com.example.data.local.host.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.DataTransferHistoryEntity
import com.example.data.local.host.entity.HostChangeJournalEntity
import com.example.data.local.host.entity.IdempotencyKeyEntity
import com.example.data.local.host.entity.SyncLogEntity
import com.example.data.local.host.entity.SyncQueueEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncSecurityDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSyncQueue(item: SyncQueueEntity)

    @Update
    suspend fun updateSyncQueue(item: SyncQueueEntity)

    @Query("SELECT * FROM sync_queue WHERE queue_id = :queueId LIMIT 1")
    suspend fun findSyncQueueById(queueId: String): SyncQueueEntity?

    @Query("SELECT * FROM sync_queue WHERE idempotency_key = :idempotencyKey LIMIT 1")
    suspend fun findSyncQueueByIdempotencyKey(idempotencyKey: String): SyncQueueEntity?

    @Query("SELECT entity_version FROM sync_queue WHERE target_device_id = :deviceId AND operation_type LIKE 'INBOUND:%' AND status = '${DatabaseConstants.SyncStatus.SYNCED}' AND entity_version > 0")
    suspend fun getInboundSyncedSequencesForDevice(deviceId: String): List<Long>

    @Query("SELECT queue_id FROM sync_queue WHERE target_device_id = :deviceId AND operation_type LIKE 'INBOUND:%' AND status = '${DatabaseConstants.SyncStatus.SYNCED}'")
    suspend fun getInboundSyncedQueueIdsForDevice(deviceId: String): List<String>

    @Query("SELECT * FROM sync_queue WHERE status = '${DatabaseConstants.SyncStatus.PENDING}' ORDER BY created_at ASC")
    fun observePendingSyncQueue(): Flow<List<SyncQueueEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSyncLog(log: SyncLogEntity)

    @Query("SELECT * FROM sync_logs ORDER BY logged_at DESC LIMIT :limit")
    fun observeRecentSyncLogs(limit: Int = 50): Flow<List<SyncLogEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAuditLog(auditLog: AuditLogEntity)

    @Query("SELECT * FROM audit_logs WHERE table_name = :tableName AND record_id = :recordId ORDER BY created_at DESC")
    suspend fun getAuditLogsForRecord(tableName: String, recordId: String): List<AuditLogEntity>

    @Query("SELECT * FROM audit_logs ORDER BY created_at DESC LIMIT :limit")
    fun observeRecentAuditLogs(limit: Int = 50): Flow<List<AuditLogEntity>>

    @Query(
        """
        SELECT * FROM audit_logs
        WHERE table_name IN ('devices', 'pairing_invitations', 'pairing_auth', 'host_certificate')
        ORDER BY created_at DESC LIMIT :limit
        """,
    )
    fun observePairingAuditLogs(limit: Int = 100): Flow<List<AuditLogEntity>>

    @Query(
        """
        SELECT * FROM audit_logs
        WHERE table_name IN ('devices', 'pairing_invitations', 'pairing_auth', 'host_certificate')
        ORDER BY created_at DESC LIMIT :limit
        """,
    )
    suspend fun getPairingAuditLogs(limit: Int = 100): List<AuditLogEntity>

    @Query(
        """
        SELECT * FROM audit_logs
        WHERE table_name IN ('users', 'roles', 'permissions', 'user_permissions', 'user_sessions', 'auth_access_control')
        ORDER BY created_at DESC LIMIT :limit
        """,
    )
    fun observeUserSecurityAuditLogs(limit: Int = 150): Flow<List<AuditLogEntity>>

    @Query(
        """
        SELECT * FROM audit_logs
        WHERE table_name IN ('users', 'roles', 'permissions', 'user_permissions', 'user_sessions', 'auth_access_control')
        ORDER BY created_at DESC LIMIT :limit
        """,
    )
    suspend fun getUserSecurityAuditLogs(limit: Int = 150): List<AuditLogEntity>

    @Query(
        """
        SELECT * FROM audit_logs
        WHERE actor_user_id = :userId OR record_id = :userId
        ORDER BY created_at DESC LIMIT :limit
        """,
    )
    fun observeAuditLogsForUser(userId: String, limit: Int = 100): Flow<List<AuditLogEntity>>

    @Query(
        """
        SELECT * FROM audit_logs
        WHERE actor_user_id = :userId OR record_id = :userId
        ORDER BY created_at DESC LIMIT :limit
        """,
    )
    suspend fun getAuditLogsForUser(userId: String, limit: Int = 100): List<AuditLogEntity>

    @Query(
        """
        SELECT * FROM audit_logs
        WHERE (table_name IN ('posyandu_sessions', 'session_cadres') AND record_id = :sessionId)
           OR (table_name = 'session_cadres' AND record_id LIKE :sessionPrefix)
        ORDER BY created_at DESC LIMIT :limit
        """,
    )
    suspend fun getSessionAuditLogs(
        sessionId: String,
        sessionPrefix: String = "$sessionId:%",
        limit: Int = 100,
    ): List<AuditLogEntity>

    @Query(
        """
        SELECT * FROM audit_logs
        WHERE table_name IN ('posyandu_sessions', 'session_cadres')
        ORDER BY created_at DESC LIMIT :limit
        """,
    )
    fun observeAllSessionAuditLogs(limit: Int = 150): Flow<List<AuditLogEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIdempotencyKey(key: IdempotencyKeyEntity): Long

    @Query("SELECT * FROM idempotency_keys WHERE idempotency_key = :key LIMIT 1")
    suspend fun findIdempotencyKey(key: String): IdempotencyKeyEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDataTransferHistory(entry: DataTransferHistoryEntity)

    @Query("SELECT * FROM data_transfer_history WHERE transfer_type = :transferType ORDER BY created_at DESC")
    fun observeTransferHistoryByType(transferType: String): Flow<List<DataTransferHistoryEntity>>

    @Query("SELECT * FROM data_transfer_history WHERE transfer_type = :transferType ORDER BY created_at DESC")
    suspend fun getTransferHistoryByType(transferType: String): List<DataTransferHistoryEntity>

    @Query("SELECT * FROM data_transfer_history WHERE transfer_type IN (:transferTypes) ORDER BY created_at DESC")
    fun observeTransferHistoryByTypes(transferTypes: List<String>): Flow<List<DataTransferHistoryEntity>>

    @Query("SELECT * FROM data_transfer_history WHERE transfer_type IN (:transferTypes) ORDER BY created_at DESC")
    suspend fun getTransferHistoryByTypes(transferTypes: List<String>): List<DataTransferHistoryEntity>

    // --- Host Change Journal (Tahap 8C) ---
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertHostChangeJournal(entry: HostChangeJournalEntity): Long

    @Query("SELECT MAX(change_sequence) FROM host_change_journal")
    suspend fun getMaxHostChangeSequence(): Long?

    @Query("SELECT MIN(change_sequence) FROM host_change_journal")
    suspend fun getMinHostChangeSequence(): Long?

    @Query("SELECT COUNT(*) FROM host_change_journal")
    suspend fun countHostChangeJournalEntries(): Int

    @Query(
        """
        SELECT * FROM host_change_journal
        WHERE change_sequence > :afterCursor
        ORDER BY change_sequence ASC
        LIMIT :limit
        """,
    )
    suspend fun getHostChangesAfterCursor(afterCursor: Long, limit: Int): List<HostChangeJournalEntity>

    @Query(
        """
        SELECT * FROM host_change_journal
        WHERE change_sequence > :afterCursor
          AND entity_type IN (:entityTypes)
        ORDER BY change_sequence ASC
        LIMIT :limit
        """,
    )
    suspend fun getHostChangesAfterCursorForTypes(
        afterCursor: Long,
        entityTypes: List<String>,
        limit: Int,
    ): List<HostChangeJournalEntity>

    @Query("SELECT * FROM host_change_journal WHERE entity_type = :entityType AND entity_id = :entityId ORDER BY change_sequence DESC")
    suspend fun getJournalEntriesForEntity(entityType: String, entityId: String): List<HostChangeJournalEntity>

    @Query(
        """
        SELECT * FROM host_change_journal
        WHERE entity_type = :entityType
          AND entity_id = :entityId
          AND entity_version = :entityVersion
        ORDER BY change_sequence DESC
        LIMIT 1
        """,
    )
    suspend fun getJournalEntryForEntityVersion(
        entityType: String,
        entityId: String,
        entityVersion: Long,
    ): HostChangeJournalEntity?

    @Query(
        """
        SELECT * FROM host_change_journal
        WHERE entity_type = :entityType
          AND entity_id = :entityId
          AND entity_version <= :maxVersion
        ORDER BY entity_version DESC, change_sequence DESC
        LIMIT 1
        """,
    )
    suspend fun getLatestJournalEntryAtOrBeforeVersion(
        entityType: String,
        entityId: String,
        maxVersion: Long,
    ): HostChangeJournalEntity?

    @Query("DELETE FROM host_change_journal WHERE change_sequence <= :upToSequence")
    suspend fun pruneJournalUpToSequence(upToSequence: Long): Int
}
