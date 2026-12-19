package com.example.data.local.host.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.host.entity.FollowUpCategoryEntity
import com.example.data.local.host.entity.FollowUpEntity
import com.example.data.local.host.entity.FollowUpHistoryEntity
import com.example.data.local.host.entity.ReferralEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FollowUpDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCategory(category: FollowUpCategoryEntity)

    @Update
    suspend fun updateCategory(category: FollowUpCategoryEntity)

    @Query("SELECT * FROM follow_up_categories WHERE category_id = :categoryId AND is_deleted = 0 LIMIT 1")
    suspend fun getCategoryById(categoryId: String): FollowUpCategoryEntity?

    @Query("SELECT * FROM follow_up_categories WHERE UPPER(category_code) = UPPER(:categoryCode) AND is_deleted = 0 LIMIT 1")
    suspend fun getCategoryByCode(categoryCode: String): FollowUpCategoryEntity?

    @Query("SELECT * FROM follow_up_categories WHERE is_deleted = 0 ORDER BY sort_order ASC, category_name ASC")
    suspend fun getAllCategories(): List<FollowUpCategoryEntity>

    @Query("SELECT * FROM follow_up_categories WHERE is_deleted = 0 AND is_active = 1 ORDER BY sort_order ASC, category_name ASC")
    suspend fun getActiveCategories(): List<FollowUpCategoryEntity>

    @Query("SELECT * FROM follow_up_categories WHERE is_deleted = 0 ORDER BY sort_order ASC, category_name ASC")
    fun observeAllCategories(): Flow<List<FollowUpCategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFollowUp(followUp: FollowUpEntity)

    @Update
    suspend fun updateFollowUp(followUp: FollowUpEntity)

    @Query("SELECT * FROM follow_ups WHERE follow_up_id = :followUpId AND is_deleted = 0 LIMIT 1")
    suspend fun getFollowUpById(followUpId: String): FollowUpEntity?

    @Query("SELECT * FROM follow_ups WHERE idempotency_key = :idempotencyKey AND is_deleted = 0 LIMIT 1")
    suspend fun getFollowUpByIdempotencyKey(idempotencyKey: String): FollowUpEntity?

    @Query("SELECT * FROM follow_ups WHERE active_source_key = :activeSourceKey AND is_deleted = 0 LIMIT 1")
    suspend fun getFollowUpByActiveSourceKey(activeSourceKey: String): FollowUpEntity?

    @Query("SELECT * FROM follow_ups WHERE is_deleted = 0 ORDER BY updated_at DESC, created_at DESC")
    suspend fun getAllFollowUps(): List<FollowUpEntity>

    @Query("SELECT * FROM follow_ups WHERE is_deleted = 0 ORDER BY updated_at DESC, created_at DESC")
    fun observeAllFollowUps(): Flow<List<FollowUpEntity>>

    @Query("SELECT * FROM follow_ups WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY created_at DESC, updated_at DESC")
    suspend fun getFollowUpsForParticipant(participantId: String): List<FollowUpEntity>

    @Query("SELECT * FROM follow_ups WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY created_at DESC, updated_at DESC")
    fun observeFollowUpsForParticipant(participantId: String): Flow<List<FollowUpEntity>>

    @Query("SELECT * FROM follow_ups WHERE visit_id = :visitId AND is_deleted = 0 ORDER BY created_at DESC")
    suspend fun getFollowUpsForVisit(visitId: String): List<FollowUpEntity>

    @Query("SELECT * FROM follow_ups WHERE session_id = :sessionId AND is_deleted = 0 ORDER BY created_at DESC")
    suspend fun getFollowUpsForSession(sessionId: String): List<FollowUpEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertHistoryEntry(entry: FollowUpHistoryEntity)

    @Query("SELECT * FROM follow_up_history WHERE follow_up_id = :followUpId ORDER BY occurred_at DESC, history_id DESC")
    suspend fun getHistoryForFollowUp(followUpId: String): List<FollowUpHistoryEntity>

    @Query("SELECT * FROM follow_up_history WHERE participant_id = :participantId ORDER BY occurred_at DESC, history_id DESC")
    suspend fun getHistoryForParticipant(participantId: String): List<FollowUpHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertReferral(referral: ReferralEntity)

    @Update
    suspend fun updateReferral(referral: ReferralEntity)

    @Query("SELECT * FROM referrals WHERE referral_id = :referralId AND is_deleted = 0 LIMIT 1")
    suspend fun getReferralById(referralId: String): ReferralEntity?

    @Query("SELECT * FROM referrals WHERE idempotency_key = :idempotencyKey AND is_deleted = 0 LIMIT 1")
    suspend fun getReferralByIdempotencyKey(idempotencyKey: String): ReferralEntity?

    @Query("SELECT * FROM referrals WHERE follow_up_id = :followUpId AND is_deleted = 0 ORDER BY created_at DESC")
    suspend fun getReferralsForFollowUp(followUpId: String): List<ReferralEntity>

    @Query("SELECT * FROM referrals WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY created_at DESC")
    suspend fun getReferralsForParticipant(participantId: String): List<ReferralEntity>

    @Query("SELECT * FROM referrals WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY created_at DESC")
    fun observeReferralsForParticipant(participantId: String): Flow<List<ReferralEntity>>

    @Query("SELECT * FROM referrals WHERE visit_id = :visitId AND is_deleted = 0 ORDER BY created_at DESC")
    suspend fun getReferralsForVisit(visitId: String): List<ReferralEntity>

    @Query("SELECT * FROM referrals WHERE is_deleted = 0 ORDER BY updated_at DESC, created_at DESC")
    suspend fun getAllReferrals(): List<ReferralEntity>

    @Query("SELECT * FROM referrals WHERE is_deleted = 0 ORDER BY updated_at DESC, created_at DESC")
    fun observeAllReferrals(): Flow<List<ReferralEntity>>
}
