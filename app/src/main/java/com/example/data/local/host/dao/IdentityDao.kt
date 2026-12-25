package com.example.data.local.host.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.DuplicateParticipantException
import com.example.data.local.common.DuplicateRecordException
import com.example.data.local.host.entity.CategoryCountRow
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.FamilyWithParticipants
import com.example.data.local.host.entity.ParticipantCategoryHistoryEntity
import com.example.data.local.host.entity.ParticipantContactEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantFullDetails
import com.example.data.local.host.entity.ParticipantQrEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface IdentityDao {

    // --- Families ---
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFamilyRaw(family: FamilyEntity)

    @Update
    suspend fun updateFamilyRaw(family: FamilyEntity)

    @Query("SELECT * FROM families WHERE family_card_number = :kkNumber AND is_deleted = 0 LIMIT 1")
    suspend fun findActiveFamilyByCardNumber(kkNumber: String): FamilyEntity?

    @Transaction
    suspend fun insertFamilySafe(family: FamilyEntity) {
        val kk = family.familyCardNumber?.trim()?.takeIf { it.isNotEmpty() }
        if (kk != null) {
            val existing = findActiveFamilyByCardNumber(kk)
            if (existing != null) {
                throw DuplicateRecordException("Nomor KK '$kk' sudah terdaftar pada keluarga '${existing.headOfFamilyName}'.")
            }
        }
        insertFamilyRaw(family)
    }

    @Transaction
    suspend fun updateFamilySafe(updated: FamilyEntity) {
        val kk = updated.familyCardNumber?.trim()?.takeIf { it.isNotEmpty() }
        if (kk != null) {
            val existing = findActiveFamilyByCardNumber(kk)
            if (existing != null && existing.familyId != updated.familyId) {
                throw DuplicateRecordException("Nomor KK '$kk' sudah digunakan oleh keluarga '${existing.headOfFamilyName}'.")
            }
        }
        updateFamilyRaw(updated)
    }

    @Query("SELECT * FROM families WHERE family_id = :familyId AND is_deleted = 0 LIMIT 1")
    suspend fun getActiveFamilyById(familyId: String): FamilyEntity?

    @Query("SELECT * FROM families WHERE family_id = :familyId LIMIT 1")
    suspend fun getFamilyByIdIncludingDeleted(familyId: String): FamilyEntity?

    @Query("SELECT * FROM families WHERE is_deleted = 0 ORDER BY head_of_family_name ASC")
    fun observeActiveFamilies(): Flow<List<FamilyEntity>>

    @Transaction
    @Query("SELECT * FROM families WHERE family_id = :familyId AND is_deleted = 0 LIMIT 1")
    suspend fun getFamilyWithParticipants(familyId: String): FamilyWithParticipants?

    @Transaction
    @Query("SELECT * FROM families WHERE family_id = :familyId AND is_deleted = 0 LIMIT 1")
    fun observeFamilyWithParticipants(familyId: String): Flow<FamilyWithParticipants?>

    @Query(
        """
        UPDATE families
        SET is_deleted = 1,
            deleted_at = :deletedAt,
            deleted_by_user_id = :deletedByUserId,
            updated_at = :updatedAt,
            updated_by_user_id = :deletedByUserId,
            version = version + 1
        WHERE family_id = :familyId AND is_deleted = 0
        """,
    )
    suspend fun softDeleteFamily(
        familyId: String,
        deletedAt: Long,
        deletedByUserId: String?,
        updatedAt: Long,
    ): Int

    // --- Participants ---
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertParticipantRaw(participant: ParticipantEntity)

    @Update
    suspend fun updateParticipantRaw(participant: ParticipantEntity)

    @Query("SELECT * FROM participants WHERE nik_normalized = :nikNormalized AND is_deleted = 0 LIMIT 1")
    suspend fun findActiveParticipantByNik(nikNormalized: String): ParticipantEntity?

    @Query(
        """
        SELECT * FROM participants
        WHERE normalized_name = :normalizedName
          AND birth_date = :birthDate
          AND ((:familyId IS NULL AND family_id IS NULL) OR family_id = :familyId)
          AND is_deleted = 0
        LIMIT 1
        """,
    )
    suspend fun findActiveParticipantByIdentity(
        normalizedName: String,
        birthDate: String,
        familyId: String?,
    ): ParticipantEntity?

    @Transaction
    suspend fun insertParticipantSafe(participant: ParticipantEntity) {
        val nik = participant.nikNormalized?.trim()?.takeIf { it.isNotEmpty() }
        if (nik != null) {
            val existingByNik = findActiveParticipantByNik(nik)
            if (existingByNik != null) {
                throw DuplicateParticipantException(
                    message = "Peserta dengan NIK '$nik' sudah terdaftar atas nama '${existingByNik.fullName}'.",
                    existingParticipantId = existingByNik.participantId,
                )
            }
        }
        val existingByIdentity = findActiveParticipantByIdentity(
            normalizedName = participant.normalizedName,
            birthDate = participant.birthDate,
            familyId = participant.familyId,
        )
        if (existingByIdentity != null) {
            throw DuplicateParticipantException(
                message = "Peserta '${participant.fullName}' dengan tanggal lahir ${participant.birthDate} sudah terdaftar dalam keluarga yang sama.",
                existingParticipantId = existingByIdentity.participantId,
            )
        }
        insertParticipantRaw(participant)
    }

    @Transaction
    suspend fun updateParticipantSafe(updated: ParticipantEntity) {
        val nik = updated.nikNormalized?.trim()?.takeIf { it.isNotEmpty() }
        if (nik != null) {
            val existingByNik = findActiveParticipantByNik(nik)
            if (existingByNik != null && existingByNik.participantId != updated.participantId) {
                throw DuplicateParticipantException(
                    message = "NIK '$nik' sudah digunakan oleh peserta lain ('${existingByNik.fullName}').",
                    existingParticipantId = existingByNik.participantId,
                )
            }
        }
        val existingByIdentity = findActiveParticipantByIdentity(
            normalizedName = updated.normalizedName,
            birthDate = updated.birthDate,
            familyId = updated.familyId,
        )
        if (existingByIdentity != null && existingByIdentity.participantId != updated.participantId) {
            throw DuplicateParticipantException(
                message = "Biodata '${updated.fullName}' (${updated.birthDate}) bentrok dengan peserta lain.",
                existingParticipantId = existingByIdentity.participantId,
            )
        }
        updateParticipantRaw(updated)
    }

    @Query("SELECT * FROM participants WHERE participant_id = :participantId AND is_deleted = 0 LIMIT 1")
    suspend fun getActiveParticipantById(participantId: String): ParticipantEntity?

    @Query("SELECT * FROM participants WHERE participant_id = :participantId LIMIT 1")
    suspend fun getParticipantByIdIncludingDeleted(participantId: String): ParticipantEntity?

    @Query("SELECT * FROM participants WHERE is_deleted = 0 ORDER BY full_name ASC")
    fun observeActiveParticipants(): Flow<List<ParticipantEntity>>

    @Query("SELECT * FROM participants WHERE is_deleted = 1 ORDER BY deleted_at DESC, full_name ASC")
    fun observeArchivedParticipants(): Flow<List<ParticipantEntity>>

    @Query("SELECT * FROM participants ORDER BY is_deleted ASC, full_name ASC")
    fun observeAllParticipantsIncludingArchived(): Flow<List<ParticipantEntity>>

    @Query("SELECT COUNT(*) FROM participants")
    suspend fun countAllParticipants(): Int

    @Query("SELECT * FROM participants WHERE participant_code = :code LIMIT 1")
    suspend fun findParticipantByCode(code: String): ParticipantEntity?

    @Query("SELECT * FROM participants WHERE family_id = :familyId AND is_deleted = 0 ORDER BY birth_date ASC")
    suspend fun getActiveParticipantsByFamily(familyId: String): List<ParticipantEntity>

    @Query("SELECT * FROM participants WHERE family_id = :familyId AND is_deleted = 0 ORDER BY birth_date ASC")
    fun observeParticipantsByFamily(familyId: String): Flow<List<ParticipantEntity>>

    @Query("SELECT * FROM participants ORDER BY is_deleted ASC, full_name ASC")
    suspend fun getAllParticipantsIncludingDeleted(): List<ParticipantEntity>

    @Query("SELECT * FROM families WHERE is_deleted = 0 ORDER BY head_of_family_name ASC")
    suspend fun getAllActiveFamilies(): List<FamilyEntity>

    @Query("SELECT * FROM families ORDER BY is_deleted ASC, head_of_family_name ASC")
    suspend fun getAllFamiliesIncludingDeleted(): List<FamilyEntity>

    @Query("SELECT * FROM participants WHERE is_deleted = 0 ORDER BY full_name ASC")
    suspend fun getAllActiveParticipants(): List<ParticipantEntity>

    @Query("SELECT * FROM participant_contacts WHERE is_deleted = 0 ORDER BY is_primary DESC, created_at ASC")
    suspend fun getAllActiveContacts(): List<ParticipantContactEntity>

    @Query("SELECT * FROM participant_qr WHERE is_active = 1 AND is_deleted = 0 ORDER BY issued_at DESC")
    suspend fun getAllActiveQrCodes(): List<ParticipantQrEntity>

    @Query(
        """
        SELECT * FROM participants
        WHERE normalized_name = :normalizedName
          AND birth_date = :birthDate
          AND is_deleted = 0
        """,
    )
    suspend fun findActiveParticipantsByNormalizedNameAndBirthDate(
        normalizedName: String,
        birthDate: String,
    ): List<ParticipantEntity>

    @Query(
        """
        SELECT * FROM participants
        WHERE is_deleted = 0
          AND (full_name LIKE '%' || :query || '%' OR participant_code LIKE '%' || :query || '%')
        ORDER BY full_name ASC
        """,
    )
    fun searchActiveParticipants(query: String): Flow<List<ParticipantEntity>>

    @Query(
        """
        SELECT primary_category AS category, COUNT(*) AS total
        FROM participants
        WHERE is_deleted = 0
        GROUP BY primary_category
        """,
    )
    fun observeActiveCategoryCounts(): Flow<List<CategoryCountRow>>

    @Transaction
    @Query("SELECT * FROM participants WHERE participant_id = :participantId AND is_deleted = 0 LIMIT 1")
    suspend fun getParticipantFullDetails(participantId: String): ParticipantFullDetails?

    @Query(
        """
        UPDATE participants
        SET is_deleted = 1,
            status = '${DatabaseConstants.ParticipantStatus.ARSIP}',
            deleted_at = :deletedAt,
            deleted_by_user_id = :deletedByUserId,
            updated_at = :updatedAt,
            updated_by_user_id = :deletedByUserId,
            version = version + 1
        WHERE participant_id = :participantId AND is_deleted = 0
        """,
    )
    suspend fun softDeleteParticipant(
        participantId: String,
        deletedAt: Long,
        deletedByUserId: String?,
        updatedAt: Long,
    ): Int

    @Query(
        """
        UPDATE participants
        SET is_deleted = 0,
            status = '${DatabaseConstants.ParticipantStatus.AKTIF}',
            deleted_at = NULL,
            deleted_by_user_id = NULL,
            updated_at = :updatedAt,
            updated_by_user_id = :restoredByUserId,
            version = version + 1
        WHERE participant_id = :participantId AND is_deleted = 1
        """,
    )
    suspend fun restoreParticipant(
        participantId: String,
        updatedAt: Long,
        restoredByUserId: String?,
    ): Int

    // --- Contacts ---
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertContact(contact: ParticipantContactEntity)

    @Update
    suspend fun updateContact(contact: ParticipantContactEntity)

    @Query("SELECT * FROM participant_contacts WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY is_primary DESC, created_at ASC")
    suspend fun getActiveContactsForParticipant(participantId: String): List<ParticipantContactEntity>

    @Query("SELECT * FROM participant_contacts WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY is_primary DESC, created_at ASC")
    fun observeContactsForParticipant(participantId: String): Flow<List<ParticipantContactEntity>>

    @Query(
        """
        UPDATE participant_contacts
        SET is_deleted = 1,
            deleted_at = :deletedAt,
            deleted_by_user_id = :deletedByUserId,
            updated_at = :updatedAt,
            updated_by_user_id = :deletedByUserId,
            version = version + 1
        WHERE contact_id = :contactId AND is_deleted = 0
        """,
    )
    suspend fun softDeleteContact(
        contactId: String,
        deletedAt: Long,
        deletedByUserId: String?,
        updatedAt: Long,
    ): Int

    // --- QR ---
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertParticipantQr(qr: ParticipantQrEntity)

    @Query("SELECT * FROM participant_qr WHERE qr_token = :qrToken AND is_active = 1 AND is_deleted = 0 LIMIT 1")
    suspend fun findActiveQrByToken(qrToken: String): ParticipantQrEntity?

    @Query("SELECT * FROM participant_qr WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY issued_at DESC")
    suspend fun getQrCodesForParticipant(participantId: String): List<ParticipantQrEntity>

    @Query("SELECT * FROM participant_qr WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY issued_at DESC")
    fun observeQrCodesForParticipant(participantId: String): Flow<List<ParticipantQrEntity>>

    @Query(
        """
        UPDATE participant_qr
        SET is_active = 0,
            revoked_at = :revokedAt,
            updated_at = :updatedAt,
            updated_by_user_id = :updatedByUserId,
            version = version + 1
        WHERE participant_id = :participantId AND is_active = 1 AND is_deleted = 0
        """,
    )
    suspend fun revokeActiveQrCodesForParticipant(
        participantId: String,
        revokedAt: Long,
        updatedAt: Long,
        updatedByUserId: String?,
    ): Int

    // --- Category History ---
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCategoryHistory(entry: ParticipantCategoryHistoryEntity)

    @Query(
        """
        UPDATE participant_category_history
        SET is_active = 0,
            effective_until = :effectiveUntil,
            updated_at = :updatedAt,
            updated_by_user_id = :updatedByUserId,
            version = version + 1
        WHERE participant_id = :participantId AND is_active = 1 AND is_deleted = 0
        """,
    )
    suspend fun closeActiveCategoryHistory(
        participantId: String,
        effectiveUntil: Long,
        updatedAt: Long,
        updatedByUserId: String?,
    ): Int

    @Query("SELECT * FROM participant_category_history WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY effective_from DESC, created_at DESC")
    suspend fun getCategoryHistory(participantId: String): List<ParticipantCategoryHistoryEntity>

    @Query("SELECT * FROM participant_category_history WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY effective_from DESC, created_at DESC")
    fun observeCategoryHistory(participantId: String): Flow<List<ParticipantCategoryHistoryEntity>>
}
