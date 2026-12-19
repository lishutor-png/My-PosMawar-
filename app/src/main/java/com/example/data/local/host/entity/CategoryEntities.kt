package com.example.data.local.host.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "pregnancies",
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
        Index(value = ["is_deleted"]),
    ],
)
data class PregnancyEntity(
    @PrimaryKey
    @ColumnInfo(name = "pregnancy_id")
    val pregnancyId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "pregnancy_order")
    val pregnancyOrder: Int = 1,
    @ColumnInfo(name = "hpht_date")
    val hphtDate: String? = null,
    @ColumnInfo(name = "estimated_due_date")
    val estimatedDueDate: String? = null,
    @ColumnInfo(name = "pregnancy_status")
    val pregnancyStatus: String = "AKTIF",
    @ColumnInfo(name = "risk_note")
    val riskNote: String? = null,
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
    tableName = "mothers",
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
        Index(value = ["is_deleted"]),
    ],
)
data class MotherEntity(
    @PrimaryKey
    @ColumnInfo(name = "mother_id")
    val motherId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "maternal_phase")
    val maternalPhase: String,
    @ColumnInfo(name = "delivery_date")
    val deliveryDate: String? = null,
    @ColumnInfo(name = "breastfeeding_status")
    val breastfeedingStatus: String? = null,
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
    tableName = "children",
    foreignKeys = [
        ForeignKey(
            entity = ParticipantEntity::class,
            parentColumns = ["participant_id"],
            childColumns = ["participant_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ParticipantEntity::class,
            parentColumns = ["participant_id"],
            childColumns = ["mother_participant_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["participant_id"]),
        Index(value = ["mother_participant_id"]),
        Index(value = ["is_deleted"]),
    ],
)
data class ChildEntity(
    @PrimaryKey
    @ColumnInfo(name = "child_id")
    val childId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "mother_participant_id")
    val motherParticipantId: String? = null,
    @ColumnInfo(name = "age_group")
    val ageGroup: String,
    @ColumnInfo(name = "birth_weight_grams")
    val birthWeightGrams: Int? = null,
    @ColumnInfo(name = "birth_length_cm")
    val birthLengthCm: Double? = null,
    @ColumnInfo(name = "birth_order")
    val birthOrder: Int? = null,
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
    tableName = "elderly",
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
        Index(value = ["is_deleted"]),
    ],
)
data class ElderlyEntity(
    @PrimaryKey
    @ColumnInfo(name = "elderly_id")
    val elderlyId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "independence_status")
    val independenceStatus: String = "MANDIRI",
    @ColumnInfo(name = "chronic_risk_summary")
    val chronicRiskSummary: String? = null,
    @ColumnInfo(name = "caregiver_contact_name")
    val caregiverContactName: String? = null,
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
