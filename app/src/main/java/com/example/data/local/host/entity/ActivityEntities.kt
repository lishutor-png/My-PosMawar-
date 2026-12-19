package com.example.data.local.host.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.local.common.DatabaseConstants

@Entity(
    tableName = "posyandu_sessions",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["user_id"],
            childColumns = ["opened_by_user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["session_code"], unique = true),
        Index(value = ["session_date"]),
        Index(value = ["opened_by_user_id"]),
        Index(value = ["person_in_charge_user_id"]),
        Index(value = ["status", "is_deleted"]),
        Index(value = ["closing_review_idempotency_key"], unique = true),
        Index(value = ["is_deleted"]),
    ],
)
data class PosyanduSessionEntity(
    @PrimaryKey
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "session_code")
    val sessionCode: String,
    @ColumnInfo(name = "session_date")
    val sessionDate: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "location_name")
    val locationName: String = "Posyandu Mawar Indah RW 04",
    @ColumnInfo(name = "status")
    val status: String = DatabaseConstants.SessionStatus.DRAFT,
    @ColumnInfo(name = "opened_by_user_id")
    val openedByUserId: String? = null,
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
    @ColumnInfo(name = "planned_start_time")
    val plannedStartTime: String? = null,
    @ColumnInfo(name = "planned_end_time")
    val plannedEndTime: String? = null,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "target_category_scope", defaultValue = "'SEMUA'")
    val targetCategoryScope: String = DatabaseConstants.SessionCategoryScope.SEMUA,
    @ColumnInfo(name = "person_in_charge_user_id")
    val personInChargeUserId: String? = null,
    @ColumnInfo(name = "opened_at")
    val openedAt: Long? = null,
    @ColumnInfo(name = "closed_at")
    val closedAt: Long? = null,
    @ColumnInfo(name = "closed_by_user_id")
    val closedByUserId: String? = null,
    @ColumnInfo(name = "closing_note")
    val closingNote: String? = null,
    @ColumnInfo(name = "closing_summary_json")
    val closingSummaryJson: String? = null,
    @ColumnInfo(name = "cancelled_at")
    val cancelledAt: Long? = null,
    @ColumnInfo(name = "cancelled_by_user_id")
    val cancelledByUserId: String? = null,
    @ColumnInfo(name = "cancellation_reason")
    val cancellationReason: String? = null,
    @ColumnInfo(name = "closing_review_idempotency_key")
    val closingReviewIdempotencyKey: String? = null,
    @ColumnInfo(name = "last_corrected_at")
    val lastCorrectedAt: Long? = null,
    @ColumnInfo(name = "last_corrected_by_user_id")
    val lastCorrectedByUserId: String? = null,
    @ColumnInfo(name = "last_correction_reason")
    val lastCorrectionReason: String? = null,
    @ColumnInfo(name = "correction_count", defaultValue = "0")
    val correctionCount: Int = 0,
)

@Entity(
    tableName = "session_cadres",
    foreignKeys = [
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
            childColumns = ["user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["session_id", "user_id"], unique = true),
        Index(value = ["session_id"]),
        Index(value = ["user_id"]),
        Index(value = ["session_id", "is_active"]),
    ],
)
data class SessionCadreEntity(
    @PrimaryKey
    @ColumnInfo(name = "session_cadre_id")
    val sessionCadreId: String,
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "assignment_role")
    val assignmentRole: String = DatabaseConstants.SessionCadreRole.KADER_PELAKSANA,
    @ColumnInfo(name = "assigned_by_user_id")
    val assignedByUserId: String? = null,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "assigned_at")
    val assignedAt: Long,
    @ColumnInfo(name = "removed_at")
    val removedAt: Long? = null,
    @ColumnInfo(name = "removed_by_user_id")
    val removedByUserId: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)

@Entity(
    tableName = "visits",
    foreignKeys = [
        ForeignKey(
            entity = PosyanduSessionEntity::class,
            parentColumns = ["session_id"],
            childColumns = ["session_id"],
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
            entity = UserEntity::class,
            parentColumns = ["user_id"],
            childColumns = ["recorded_by_user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = DeviceEntity::class,
            parentColumns = ["device_id"],
            childColumns = ["recorded_device_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["session_id"]),
        Index(value = ["participant_id"]),
        Index(value = ["session_id", "participant_id"]),
        Index(value = ["session_id", "queue_number"]),
        Index(value = ["active_registration_key"], unique = true),
        Index(value = ["session_id", "visit_status"]),
        Index(value = ["session_id", "current_stage"]),
        Index(value = ["recorded_by_user_id"]),
        Index(value = ["recorded_device_id"]),
        Index(value = ["completion_idempotency_key"], unique = true),
        Index(value = ["is_deleted"]),
    ],
)
data class VisitEntity(
    @PrimaryKey
    @ColumnInfo(name = "visit_id")
    val visitId: String,
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "category_at_visit")
    val categoryAtVisit: String,
    @ColumnInfo(name = "queue_number")
    val queueNumber: Int,
    @ColumnInfo(name = "visit_status")
    val visitStatus: String = DatabaseConstants.VisitStatus.MENUNGGU,
    @ColumnInfo(name = "arrived_at")
    val arrivedAt: Long,
    @ColumnInfo(name = "completed_at")
    val completedAt: Long? = null,
    @ColumnInfo(name = "recorded_by_user_id")
    val recordedByUserId: String? = null,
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
    @ColumnInfo(name = "active_registration_key")
    val activeRegistrationKey: String? = null,
    @ColumnInfo(name = "participant_code")
    val participantCode: String? = null,
    @ColumnInfo(name = "current_stage", defaultValue = "'REGISTRATION'")
    val currentStage: String = DatabaseConstants.VisitStage.REGISTRATION,
    @ColumnInfo(name = "registered_at")
    val registeredAt: Long? = null,
    @ColumnInfo(name = "registered_by_user_id")
    val registeredByUserId: String? = null,
    @ColumnInfo(name = "registered_device_id")
    val registeredDeviceId: String? = null,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "cancelled_at")
    val cancelledAt: Long? = null,
    @ColumnInfo(name = "cancelled_by_user_id")
    val cancelledByUserId: String? = null,
    @ColumnInfo(name = "cancellation_reason")
    val cancellationReason: String? = null,
    @ColumnInfo(name = "completed_by_user_id")
    val completedByUserId: String? = null,
    @ColumnInfo(name = "completed_device_id")
    val completedDeviceId: String? = null,
    @ColumnInfo(name = "completion_decision")
    val completionDecision: String? = null,
    @ColumnInfo(name = "completion_note")
    val completionNote: String? = null,
    @ColumnInfo(name = "completion_idempotency_key")
    val completionIdempotencyKey: String? = null,
    @ColumnInfo(name = "requires_correction", defaultValue = "0")
    val requiresCorrection: Boolean = false,
    @ColumnInfo(name = "last_corrected_at")
    val lastCorrectedAt: Long? = null,
    @ColumnInfo(name = "last_corrected_by_user_id")
    val lastCorrectedByUserId: String? = null,
    @ColumnInfo(name = "last_correction_reason")
    val lastCorrectionReason: String? = null,
)

@Entity(
    tableName = "visit_stations",
    foreignKeys = [
        ForeignKey(
            entity = VisitEntity::class,
            parentColumns = ["visit_id"],
            childColumns = ["visit_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["user_id"],
            childColumns = ["handled_by_user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["visit_id"]),
        Index(value = ["handled_by_user_id"]),
        Index(value = ["visit_id", "station_code"]),
        Index(value = ["session_id", "station_code", "queue_status"]),
        Index(value = ["session_id", "station_code", "queue_number"]),
        Index(value = ["is_deleted"]),
    ],
)
data class VisitStationEntity(
    @PrimaryKey
    @ColumnInfo(name = "station_id")
    val stationId: String,
    @ColumnInfo(name = "visit_id")
    val visitId: String,
    @ColumnInfo(name = "station_code")
    val stationCode: String,
    @ColumnInfo(name = "station_status")
    val stationStatus: String = DatabaseConstants.VisitStatus.MENUNGGU,
    @ColumnInfo(name = "handled_by_user_id")
    val handledByUserId: String? = null,
    @ColumnInfo(name = "started_at")
    val startedAt: Long? = null,
    @ColumnInfo(name = "finished_at")
    val finishedAt: Long? = null,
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
    @ColumnInfo(name = "session_id")
    val sessionId: String? = null,
    @ColumnInfo(name = "stage_order", defaultValue = "0")
    val stageOrder: Int = 0,
    @ColumnInfo(name = "queue_number", defaultValue = "0")
    val queueNumber: Int = 0,
    @ColumnInfo(name = "queue_status", defaultValue = "'QUEUED'")
    val queueStatus: String = DatabaseConstants.StationQueueStatus.QUEUED,
    @ColumnInfo(name = "queued_at")
    val queuedAt: Long? = null,
    @ColumnInfo(name = "completed_by_user_id")
    val completedByUserId: String? = null,
    @ColumnInfo(name = "completed_device_id")
    val completedDeviceId: String? = null,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "stage_disposition")
    val stageDisposition: String? = null,
    @ColumnInfo(name = "exception_code")
    val exceptionCode: String? = null,
    @ColumnInfo(name = "exception_reason")
    val exceptionReason: String? = null,
    @ColumnInfo(name = "exception_by_user_id")
    val exceptionByUserId: String? = null,
    @ColumnInfo(name = "exception_at")
    val exceptionAt: Long? = null,
)

@Entity(
    tableName = "visit_events",
    foreignKeys = [
        ForeignKey(
            entity = VisitEntity::class,
            parentColumns = ["visit_id"],
            childColumns = ["visit_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["user_id"],
            childColumns = ["actor_user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = DeviceEntity::class,
            parentColumns = ["device_id"],
            childColumns = ["actor_device_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["visit_id"]),
        Index(value = ["session_id"]),
        Index(value = ["actor_user_id"]),
        Index(value = ["actor_device_id"]),
        Index(value = ["occurred_at"]),
    ],
)
data class VisitEventEntity(
    @PrimaryKey
    @ColumnInfo(name = "event_id")
    val eventId: String,
    @ColumnInfo(name = "visit_id")
    val visitId: String,
    @ColumnInfo(name = "event_type")
    val eventType: String,
    @ColumnInfo(name = "event_detail")
    val eventDetail: String? = null,
    @ColumnInfo(name = "actor_user_id")
    val actorUserId: String? = null,
    @ColumnInfo(name = "actor_device_id")
    val actorDeviceId: String? = null,
    @ColumnInfo(name = "occurred_at")
    val occurredAt: Long,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
    @ColumnInfo(name = "session_id")
    val sessionId: String? = null,
    @ColumnInfo(name = "previous_status")
    val previousStatus: String? = null,
    @ColumnInfo(name = "new_status")
    val newStatus: String? = null,
    @ColumnInfo(name = "station_type")
    val stationType: String? = null,
)

@Entity(
    tableName = "visit_leases",
    foreignKeys = [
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
            childColumns = ["user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = DeviceEntity::class,
            parentColumns = ["device_id"],
            childColumns = ["device_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["active_lease_key"], unique = true),
        Index(value = ["visit_id"]),
        Index(value = ["session_id"]),
        Index(value = ["user_id"]),
        Index(value = ["device_id"]),
        Index(value = ["station_type"]),
        Index(value = ["expires_at"]),
        Index(value = ["is_active"]),
    ],
)
data class VisitLeaseEntity(
    @PrimaryKey
    @ColumnInfo(name = "lease_id")
    val leaseId: String,
    @ColumnInfo(name = "visit_id")
    val visitId: String,
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "station_type")
    val stationType: String,
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "device_id")
    val deviceId: String,
    @ColumnInfo(name = "active_lease_key")
    val activeLeaseKey: String? = null,
    @ColumnInfo(name = "claimed_at")
    val claimedAt: Long,
    @ColumnInfo(name = "expires_at")
    val expiresAt: Long,
    @ColumnInfo(name = "last_renewed_at")
    val lastRenewedAt: Long,
    @ColumnInfo(name = "released_at")
    val releasedAt: Long? = null,
    @ColumnInfo(name = "release_reason")
    val releaseReason: String? = null,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)
