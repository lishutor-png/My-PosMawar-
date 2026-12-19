package com.example.data.local.host.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.ConflictFieldDetailEntity
import com.example.data.local.host.entity.ConflictRecordEntity
import com.example.data.local.host.entity.ConflictResolutionHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ConflictDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertConflictRecord(record: ConflictRecordEntity)

    @Update
    suspend fun updateConflictRecord(record: ConflictRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFieldDetails(details: List<ConflictFieldDetailEntity>)

    @Update
    suspend fun updateFieldDetails(details: List<ConflictFieldDetailEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertResolutionHistory(entry: ConflictResolutionHistoryEntity)

    @Transaction
    suspend fun insertConflictWithDetailsAndHistory(
        record: ConflictRecordEntity,
        fieldDetails: List<ConflictFieldDetailEntity>,
        historyEntry: ConflictResolutionHistoryEntity,
    ) {
        insertConflictRecord(record)
        if (fieldDetails.isNotEmpty()) {
            insertFieldDetails(fieldDetails)
        }
        insertResolutionHistory(historyEntry)
    }

    @Query("SELECT * FROM conflict_records WHERE conflict_id = :conflictId LIMIT 1")
    suspend fun getConflictById(conflictId: String): ConflictRecordEntity?

    @Query("SELECT * FROM conflict_records WHERE dedup_key = :dedupKey LIMIT 1")
    suspend fun findConflictByDedupKey(dedupKey: String): ConflictRecordEntity?

    @Query(
        """
        SELECT * FROM conflict_records
        WHERE mutation_id = :mutationId
        ORDER BY detected_at DESC
        LIMIT 1
        """,
    )
    suspend fun findLatestConflictByMutationId(mutationId: String): ConflictRecordEntity?

    @Query("SELECT * FROM conflict_records WHERE mutation_id IN (:mutationIds) ORDER BY detected_at DESC")
    suspend fun findConflictsByMutationIds(mutationIds: List<String>): List<ConflictRecordEntity>

    @Query(
        """
        SELECT * FROM conflict_records
        WHERE conflict_status IN ('${DatabaseConstants.ConflictStatus.OPEN}', '${DatabaseConstants.ConflictStatus.UNDER_REVIEW}', '${DatabaseConstants.ConflictStatus.DEFERRED}')
        ORDER BY
            CASE severity
                WHEN 'CRITICAL' THEN 0
                WHEN 'HIGH' THEN 1
                WHEN 'MEDIUM' THEN 2
                ELSE 3
            END ASC,
            detected_at DESC
        """,
    )
    suspend fun getUnresolvedConflicts(): List<ConflictRecordEntity>

    @Query("SELECT * FROM conflict_records ORDER BY detected_at DESC LIMIT :limit")
    suspend fun getAllConflicts(limit: Int = 200): List<ConflictRecordEntity>

    @Query("SELECT * FROM conflict_records ORDER BY detected_at DESC LIMIT :limit")
    fun observeAllConflicts(limit: Int = 200): Flow<List<ConflictRecordEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM conflict_records
        WHERE conflict_status IN ('${DatabaseConstants.ConflictStatus.OPEN}', '${DatabaseConstants.ConflictStatus.UNDER_REVIEW}', '${DatabaseConstants.ConflictStatus.DEFERRED}')
        """,
    )
    fun observeUnresolvedConflictCount(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM conflict_records
        WHERE conflict_status IN ('${DatabaseConstants.ConflictStatus.OPEN}', '${DatabaseConstants.ConflictStatus.UNDER_REVIEW}', '${DatabaseConstants.ConflictStatus.DEFERRED}')
        """,
    )
    suspend fun countUnresolvedConflicts(): Int

    @Query("SELECT * FROM conflict_field_details WHERE conflict_id = :conflictId ORDER BY field_name ASC")
    suspend fun getFieldDetailsForConflict(conflictId: String): List<ConflictFieldDetailEntity>

    @Query("SELECT * FROM conflict_resolution_history WHERE conflict_id = :conflictId ORDER BY created_at DESC")
    suspend fun getHistoryForConflict(conflictId: String): List<ConflictResolutionHistoryEntity>
}
