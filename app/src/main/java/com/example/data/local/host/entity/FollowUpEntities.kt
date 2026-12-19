package com.example.data.local.host.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "follow_up_categories",
    indices = [
        Index(value = ["category_code"], unique = true),
        Index(value = ["is_active"]),
        Index(value = ["is_deleted"]),
    ],
)
data class FollowUpCategoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "category_id")
    val categoryId: String,
    @ColumnInfo(name = "category_code")
    val categoryCode: String,
    @ColumnInfo(name = "category_name")
    val categoryName: String,
    @ColumnInfo(name = "description")
    val description: String,
    @ColumnInfo(name = "default_activity_type")
    val defaultActivityType: String,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 100,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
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
    tableName = "follow_ups",
    foreignKeys = [
        ForeignKey(
            entity = ParticipantEntity::class,
            parentColumns = ["participant_id"],
            childColumns = ["participant_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = VisitEntity::class,
            parentColumns = ["visit_id"],
            childColumns = ["visit_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = PosyanduSessionEntity::class,
            parentColumns = ["session_id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = FollowUpCategoryEntity::class,
            parentColumns = ["category_id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["user_id"],
            childColumns = ["assigned_to_user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["participant_id"]),
        Index(value = ["visit_id"]),
        Index(value = ["session_id"]),
        Index(value = ["category_id"]),
        Index(value = ["category_code"]),
        Index(value = ["source_type"]),
        Index(value = ["source_record_id"]),
        Index(value = ["status"]),
        Index(value = ["priority"]),
        Index(value = ["planned_date"]),
        Index(value = ["assigned_to_user_id"]),
        Index(value = ["active_source_key"], unique = true),
        Index(value = ["idempotency_key"], unique = true),
        Index(value = ["is_deleted"]),
    ],
)
data class FollowUpEntity(
    @PrimaryKey
    @ColumnInfo(name = "follow_up_id")
    val followUpId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "visit_id")
    val visitId: String? = null,
    @ColumnInfo(name = "session_id")
    val sessionId: String? = null,
    @ColumnInfo(name = "source_type")
    val sourceType: String,
    @ColumnInfo(name = "source_record_id")
    val sourceRecordId: String? = null,
    @ColumnInfo(name = "source_measurement_group_id")
    val sourceMeasurementGroupId: String? = null,
    @ColumnInfo(name = "source_examination_id")
    val sourceExaminationId: String? = null,
    @ColumnInfo(name = "source_service_id")
    val sourceServiceId: String? = null,
    @ColumnInfo(name = "participant_category")
    val participantCategory: String,
    @ColumnInfo(name = "category_id")
    val categoryId: String? = null,
    @ColumnInfo(name = "category_code")
    val categoryCode: String,
    @ColumnInfo(name = "category_name")
    val categoryName: String,
    @ColumnInfo(name = "activity_type")
    val activityType: String,
    @ColumnInfo(name = "reason")
    val reason: String,
    @ColumnInfo(name = "description")
    val description: String? = null,
    @ColumnInfo(name = "priority")
    val priority: String,
    @ColumnInfo(name = "created_date")
    val createdDate: String,
    @ColumnInfo(name = "planned_date")
    val plannedDate: String? = null,
    @ColumnInfo(name = "assigned_to_user_id")
    val assignedToUserId: String? = null,
    @ColumnInfo(name = "assigned_by_user_id")
    val assignedByUserId: String? = null,
    @ColumnInfo(name = "assigned_at")
    val assignedAt: Long? = null,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "execution_status")
    val executionStatus: String? = null,
    @ColumnInfo(name = "executed_at")
    val executedAt: Long? = null,
    @ColumnInfo(name = "executed_by_user_id")
    val executedByUserId: String? = null,
    @ColumnInfo(name = "execution_notes")
    val executionNotes: String? = null,
    @ColumnInfo(name = "declined_reason")
    val declinedReason: String? = null,
    @ColumnInfo(name = "cancellation_reason")
    val cancellationReason: String? = null,
    @ColumnInfo(name = "cancelled_at")
    val cancelledAt: Long? = null,
    @ColumnInfo(name = "cancelled_by_user_id")
    val cancelledByUserId: String? = null,
    @ColumnInfo(name = "completed_at")
    val completedAt: Long? = null,
    @ColumnInfo(name = "completed_by_user_id")
    val completedByUserId: String? = null,
    @ColumnInfo(name = "completion_result")
    val completionResult: String? = null,
    @ColumnInfo(name = "active_source_key")
    val activeSourceKey: String? = null,
    @ColumnInfo(name = "idempotency_key")
    val idempotencyKey: String? = null,
    @ColumnInfo(name = "recorded_device_id")
    val recordedDeviceId: String? = null,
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
    tableName = "follow_up_history",
    foreignKeys = [
        ForeignKey(
            entity = FollowUpEntity::class,
            parentColumns = ["follow_up_id"],
            childColumns = ["follow_up_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ParticipantEntity::class,
            parentColumns = ["participant_id"],
            childColumns = ["participant_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["follow_up_id"]),
        Index(value = ["participant_id"]),
        Index(value = ["occurred_at"]),
    ],
)
data class FollowUpHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "history_id")
    val historyId: String,
    @ColumnInfo(name = "follow_up_id")
    val followUpId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "action_type")
    val actionType: String,
    @ColumnInfo(name = "from_status")
    val fromStatus: String? = null,
    @ColumnInfo(name = "to_status")
    val toStatus: String? = null,
    @ColumnInfo(name = "summary")
    val summary: String,
    @ColumnInfo(name = "detail_note")
    val detailNote: String? = null,
    @ColumnInfo(name = "actor_user_id")
    val actorUserId: String? = null,
    @ColumnInfo(name = "actor_name_snapshot")
    val actorNameSnapshot: String? = null,
    @ColumnInfo(name = "actor_device_id")
    val actorDeviceId: String? = null,
    @ColumnInfo(name = "occurred_at")
    val occurredAt: Long,
)

@Entity(
    tableName = "referrals",
    foreignKeys = [
        ForeignKey(
            entity = FollowUpEntity::class,
            parentColumns = ["follow_up_id"],
            childColumns = ["follow_up_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ParticipantEntity::class,
            parentColumns = ["participant_id"],
            childColumns = ["participant_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = VisitEntity::class,
            parentColumns = ["visit_id"],
            childColumns = ["visit_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = PosyanduSessionEntity::class,
            parentColumns = ["session_id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["user_id"],
            childColumns = ["recommending_officer_user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["follow_up_id"]),
        Index(value = ["participant_id"]),
        Index(value = ["visit_id"]),
        Index(value = ["session_id"]),
        Index(value = ["recommending_officer_user_id"]),
        Index(value = ["status"]),
        Index(value = ["referral_date"]),
        Index(value = ["idempotency_key"], unique = true),
        Index(value = ["is_deleted"]),
    ],
)
data class ReferralEntity(
    @PrimaryKey
    @ColumnInfo(name = "referral_id")
    val referralId: String,
    @ColumnInfo(name = "follow_up_id")
    val followUpId: String? = null,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "visit_id")
    val visitId: String? = null,
    @ColumnInfo(name = "session_id")
    val sessionId: String? = null,
    @ColumnInfo(name = "source_examination_id")
    val sourceExaminationId: String? = null,
    @ColumnInfo(name = "source_service_id")
    val sourceServiceId: String? = null,
    @ColumnInfo(name = "participant_category")
    val participantCategory: String,
    @ColumnInfo(name = "referral_reason")
    val referralReason: String,
    @ColumnInfo(name = "basis_findings")
    val basisFindings: String? = null,
    @ColumnInfo(name = "recommending_officer_user_id")
    val recommendingOfficerUserId: String? = null,
    @ColumnInfo(name = "recommending_officer_name")
    val recommendingOfficerName: String? = null,
    @ColumnInfo(name = "destination_facility")
    val destinationFacility: String,
    @ColumnInfo(name = "referral_date")
    val referralDate: String,
    @ColumnInfo(name = "document_number")
    val documentNumber: String? = null,
    @ColumnInfo(name = "document_notes")
    val documentNotes: String? = null,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "approved_by_user_id")
    val approvedByUserId: String? = null,
    @ColumnInfo(name = "approved_by_name")
    val approvedByName: String? = null,
    @ColumnInfo(name = "approved_at")
    val approvedAt: Long? = null,
    @ColumnInfo(name = "approval_note")
    val approvalNote: String? = null,
    @ColumnInfo(name = "result_notes")
    val resultNotes: String? = null,
    @ColumnInfo(name = "completed_at")
    val completedAt: Long? = null,
    @ColumnInfo(name = "completed_by_user_id")
    val completedByUserId: String? = null,
    @ColumnInfo(name = "cancellation_reason")
    val cancellationReason: String? = null,
    @ColumnInfo(name = "cancelled_at")
    val cancelledAt: Long? = null,
    @ColumnInfo(name = "cancelled_by_user_id")
    val cancelledByUserId: String? = null,
    @ColumnInfo(name = "idempotency_key")
    val idempotencyKey: String? = null,
    @ColumnInfo(name = "recorded_device_id")
    val recordedDeviceId: String? = null,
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
