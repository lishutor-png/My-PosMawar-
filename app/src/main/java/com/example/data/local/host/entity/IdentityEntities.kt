package com.example.data.local.host.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.local.common.DatabaseConstants

@Entity(
    tableName = "families",
    indices = [
        Index(value = ["family_card_number"]),
        Index(value = ["head_of_family_name"]),
        Index(value = ["is_deleted"]),
    ],
)
data class FamilyEntity(
    @PrimaryKey
    @ColumnInfo(name = "family_id")
    val familyId: String,
    @ColumnInfo(name = "family_card_number")
    val familyCardNumber: String? = null,
    @ColumnInfo(name = "head_of_family_name")
    val headOfFamilyName: String,
    @ColumnInfo(name = "address")
    val address: String,
    @ColumnInfo(name = "rt")
    val rt: String? = null,
    @ColumnInfo(name = "rw")
    val rw: String = "RW 04",
    @ColumnInfo(name = "village")
    val village: String = "Kelurahan Manyaran",
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
    @ColumnInfo(name = "deleted_by_user_id")
    val deletedByUserId: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "created_by_user_id")
    val createdByUserId: String? = null,
    @ColumnInfo(name = "updated_by_user_id")
    val updatedByUserId: String? = null,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)

@Entity(
    tableName = "participants",
    foreignKeys = [
        ForeignKey(
            entity = FamilyEntity::class,
            parentColumns = ["family_id"],
            childColumns = ["family_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["participant_code"], unique = true),
        Index(value = ["family_id"]),
        Index(value = ["nik_normalized"]),
        Index(value = ["normalized_name", "birth_date"]),
        Index(value = ["primary_category", "is_deleted"]),
        Index(value = ["is_deleted"]),
    ],
)
data class ParticipantEntity(
    @PrimaryKey
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "family_id")
    val familyId: String? = null,
    @ColumnInfo(name = "participant_code")
    val participantCode: String,
    @ColumnInfo(name = "nik_normalized")
    val nikNormalized: String? = null,
    @ColumnInfo(name = "full_name")
    val fullName: String,
    @ColumnInfo(name = "normalized_name")
    val normalizedName: String,
    @ColumnInfo(name = "gender")
    val gender: String,
    @ColumnInfo(name = "birth_date")
    val birthDate: String,
    @ColumnInfo(name = "primary_category")
    val primaryCategory: String,
    @ColumnInfo(name = "address")
    val address: String,
    @ColumnInfo(name = "status")
    val status: String = DatabaseConstants.ParticipantStatus.AKTIF,
    @ColumnInfo(name = "guardian_name")
    val guardianName: String? = null,
    @ColumnInfo(name = "guardian_relationship")
    val guardianRelationship: String? = null,
    @ColumnInfo(name = "registration_note")
    val registrationNote: String? = null,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
    @ColumnInfo(name = "deleted_by_user_id")
    val deletedByUserId: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "created_by_user_id")
    val createdByUserId: String? = null,
    @ColumnInfo(name = "updated_by_user_id")
    val updatedByUserId: String? = null,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)

@Entity(
    tableName = "participant_contacts",
    foreignKeys = [
        ForeignKey(
            entity = ParticipantEntity::class,
            parentColumns = ["participant_id"],
            childColumns = ["participant_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["participant_id"]),
        Index(value = ["participant_id", "is_primary"]),
        Index(value = ["is_deleted"]),
    ],
)
data class ParticipantContactEntity(
    @PrimaryKey
    @ColumnInfo(name = "contact_id")
    val contactId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "contact_type")
    val contactType: String,
    @ColumnInfo(name = "contact_value")
    val contactValue: String,
    @ColumnInfo(name = "contact_label")
    val contactLabel: String? = null,
    @ColumnInfo(name = "is_primary")
    val isPrimary: Boolean = false,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
    @ColumnInfo(name = "deleted_by_user_id")
    val deletedByUserId: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "created_by_user_id")
    val createdByUserId: String? = null,
    @ColumnInfo(name = "updated_by_user_id")
    val updatedByUserId: String? = null,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)

@Entity(
    tableName = "participant_qr",
    foreignKeys = [
        ForeignKey(
            entity = ParticipantEntity::class,
            parentColumns = ["participant_id"],
            childColumns = ["participant_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["participant_id"]),
        Index(value = ["qr_token"], unique = true),
        Index(value = ["is_deleted"]),
    ],
)
data class ParticipantQrEntity(
    @PrimaryKey
    @ColumnInfo(name = "qr_id")
    val qrId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "qr_token")
    val qrToken: String,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "issued_at")
    val issuedAt: Long,
    @ColumnInfo(name = "revoked_at")
    val revokedAt: Long? = null,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
    @ColumnInfo(name = "deleted_by_user_id")
    val deletedByUserId: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "created_by_user_id")
    val createdByUserId: String? = null,
    @ColumnInfo(name = "updated_by_user_id")
    val updatedByUserId: String? = null,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)

@Entity(
    tableName = "participant_category_history",
    foreignKeys = [
        ForeignKey(
            entity = ParticipantEntity::class,
            parentColumns = ["participant_id"],
            childColumns = ["participant_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["participant_id"]),
        Index(value = ["participant_id", "is_active"]),
        Index(value = ["is_deleted"]),
    ],
)
data class ParticipantCategoryHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "history_id")
    val historyId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "category_code")
    val categoryCode: String,
    @ColumnInfo(name = "effective_from")
    val effectiveFrom: Long,
    @ColumnInfo(name = "effective_until")
    val effectiveUntil: Long? = null,
    @ColumnInfo(name = "change_reason")
    val changeReason: String? = null,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "created_by_user_id")
    val createdByUserId: String? = null,
    @ColumnInfo(name = "updated_by_user_id")
    val updatedByUserId: String? = null,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)
