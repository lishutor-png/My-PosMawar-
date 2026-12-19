package com.example.data.local.host.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "measurements",
    foreignKeys = [
        ForeignKey(
            entity = VisitEntity::class,
            parentColumns = ["visit_id"],
            childColumns = ["visit_id"],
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
    ],
    indices = [
        Index(value = ["visit_id"]),
        Index(value = ["participant_id"]),
        Index(value = ["recorded_by_user_id"]),
        Index(value = ["is_deleted"]),
        Index(value = ["session_id"]),
        Index(value = ["measurement_group_id"]),
        Index(value = ["device_id"]),
        Index(value = ["measured_at"]),
        Index(value = ["record_status"]),
    ],
)
data class MeasurementEntity(
    @PrimaryKey
    @ColumnInfo(name = "measurement_id")
    val measurementId: String,
    @ColumnInfo(name = "visit_id")
    val visitId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "measurement_type")
    val measurementType: String,
    @ColumnInfo(name = "value_numeric")
    val valueNumeric: Double? = null,
    @ColumnInfo(name = "value_text")
    val valueText: String? = null,
    @ColumnInfo(name = "unit")
    val unit: String,
    @ColumnInfo(name = "recorded_at")
    val recordedAt: Long,
    @ColumnInfo(name = "recorded_by_user_id")
    val recordedByUserId: String? = null,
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
    @ColumnInfo(name = "measurement_group_id")
    val measurementGroupId: String? = null,
    @ColumnInfo(name = "category_at_measurement")
    val categoryAtMeasurement: String? = null,
    @ColumnInfo(name = "device_id")
    val deviceId: String? = null,
    @ColumnInfo(name = "measured_at", defaultValue = "0")
    val measuredAt: Long = recordedAt,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "record_status", defaultValue = "'ACTIVE'")
    val recordStatus: String = "ACTIVE",
    @ColumnInfo(name = "correction_reason")
    val correctionReason: String? = null,
    @ColumnInfo(name = "corrected_at")
    val correctedAt: Long? = null,
    @ColumnInfo(name = "corrected_by_user_id")
    val correctedByUserId: String? = null,
    @ColumnInfo(name = "confirm_extreme_acknowledged", defaultValue = "0")
    val confirmExtremeAcknowledged: Boolean = false,
)

@Entity(
    tableName = "examinations",
    foreignKeys = [
        ForeignKey(
            entity = VisitEntity::class,
            parentColumns = ["visit_id"],
            childColumns = ["visit_id"],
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
            childColumns = ["examined_by_user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["visit_id"]),
        Index(value = ["participant_id"]),
        Index(value = ["examined_by_user_id"]),
        Index(value = ["is_deleted"]),
        Index(value = ["session_id"]),
        Index(value = ["workflow_status"]),
        Index(value = ["record_status"]),
        Index(value = ["examined_at"]),
    ],
)
data class ExaminationEntity(
    @PrimaryKey
    @ColumnInfo(name = "examination_id")
    val examinationId: String,
    @ColumnInfo(name = "visit_id")
    val visitId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "exam_category")
    val examCategory: String,
    @ColumnInfo(name = "summary_note")
    val summaryNote: String? = null,
    @ColumnInfo(name = "clinical_note")
    val clinicalNote: String? = null,
    @ColumnInfo(name = "examined_at")
    val examinedAt: Long,
    @ColumnInfo(name = "examined_by_user_id")
    val examinedByUserId: String? = null,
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
    @ColumnInfo(name = "category_at_examination")
    val categoryAtExamination: String? = null,
    @ColumnInfo(name = "device_id")
    val deviceId: String? = null,
    @ColumnInfo(name = "recorded_at", defaultValue = "0")
    val recordedAt: Long = examinedAt,
    @ColumnInfo(name = "recorded_by_user_id")
    val recordedByUserId: String? = null,
    @ColumnInfo(name = "workflow_status", defaultValue = "'NOT_EXAMINED'")
    val workflowStatus: String = "NOT_EXAMINED",
    @ColumnInfo(name = "record_status", defaultValue = "'ACTIVE'")
    val recordStatus: String = "ACTIVE",
    @ColumnInfo(name = "complaint_status")
    val complaintStatus: String? = null,
    @ColumnInfo(name = "complaint_text")
    val complaintText: String? = null,
    @ColumnInfo(name = "general_condition")
    val generalCondition: String? = null,
    @ColumnInfo(name = "visible_observation_note")
    val visibleObservationNote: String? = null,
    @ColumnInfo(name = "kader_admin_note")
    val kaderAdminNote: String? = null,
    @ColumnInfo(name = "category_specific_json")
    val categorySpecificJson: String? = null,
    @ColumnInfo(name = "clinical_finding")
    val clinicalFinding: String? = null,
    @ColumnInfo(name = "professional_assessment")
    val professionalAssessment: String? = null,
    @ColumnInfo(name = "assessed_at")
    val assessedAt: Long? = null,
    @ColumnInfo(name = "assessed_by_user_id")
    val assessedByUserId: String? = null,
    @ColumnInfo(name = "follow_up_status")
    val followUpStatus: String? = null,
    @ColumnInfo(name = "follow_up_plan")
    val followUpPlan: String? = null,
    @ColumnInfo(name = "needs_attention_flag", defaultValue = "0")
    val needsAttentionFlag: Boolean = false,
    @ColumnInfo(name = "danger_signs_json")
    val dangerSignsJson: String? = null,
    @ColumnInfo(name = "guideline_source_name")
    val guidelineSourceName: String? = null,
    @ColumnInfo(name = "guideline_version")
    val guidelineVersion: String? = null,
    @ColumnInfo(name = "guideline_effective_date")
    val guidelineEffectiveDate: String? = null,
    @ColumnInfo(name = "referral_status", defaultValue = "'NONE'")
    val referralStatus: String = "NONE",
    @ColumnInfo(name = "referral_reason")
    val referralReason: String? = null,
    @ColumnInfo(name = "referral_destination")
    val referralDestination: String? = null,
    @ColumnInfo(name = "referred_by_user_id")
    val referredByUserId: String? = null,
    @ColumnInfo(name = "referred_at")
    val referredAt: Long? = null,
    @ColumnInfo(name = "measurement_group_id_ref")
    val measurementGroupIdRef: String? = null,
    @ColumnInfo(name = "correction_reason")
    val correctionReason: String? = null,
    @ColumnInfo(name = "corrected_at")
    val correctedAt: Long? = null,
    @ColumnInfo(name = "corrected_by_user_id")
    val correctedByUserId: String? = null,
    @ColumnInfo(name = "correction_history_json")
    val correctionHistoryJson: String? = null,
)

@Entity(
    tableName = "services",
    foreignKeys = [
        ForeignKey(
            entity = VisitEntity::class,
            parentColumns = ["visit_id"],
            childColumns = ["visit_id"],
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
            childColumns = ["provided_by_user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["visit_id"]),
        Index(value = ["participant_id"]),
        Index(value = ["provided_by_user_id"]),
        Index(value = ["is_deleted"]),
        Index(value = ["session_id"]),
        Index(value = ["catalog_item_id"]),
        Index(value = ["service_status"]),
        Index(value = ["recording_kind"]),
        Index(value = ["record_status"]),
        Index(value = ["provided_at"]),
        Index(value = ["idempotency_key"], unique = true),
    ],
)
data class ServiceEntity(
    @PrimaryKey
    @ColumnInfo(name = "service_id")
    val serviceId: String,
    @ColumnInfo(name = "visit_id")
    val visitId: String,
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "service_type")
    val serviceType: String,
    @ColumnInfo(name = "service_status")
    val serviceStatus: String = "COMPLETED",
    @ColumnInfo(name = "provided_at")
    val providedAt: Long,
    @ColumnInfo(name = "provided_by_user_id")
    val providedByUserId: String? = null,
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
    @ColumnInfo(name = "category_at_service")
    val categoryAtService: String? = null,
    @ColumnInfo(name = "device_id")
    val deviceId: String? = null,
    @ColumnInfo(name = "catalog_item_id")
    val catalogItemId: String? = null,
    @ColumnInfo(name = "service_code")
    val serviceCode: String? = null,
    @ColumnInfo(name = "service_name")
    val serviceName: String? = null,
    @ColumnInfo(name = "service_description")
    val serviceDescription: String? = null,
    @ColumnInfo(name = "recording_kind", defaultValue = "'SERVICE_GIVEN'")
    val recordingKind: String = "SERVICE_GIVEN",
    @ColumnInfo(name = "provider_name_snapshot")
    val providerNameSnapshot: String? = null,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "not_provided_reason")
    val notProvidedReason: String? = null,
    @ColumnInfo(name = "deferral_reason")
    val deferralReason: String? = null,
    @ColumnInfo(name = "product_name")
    val productName: String? = null,
    @ColumnInfo(name = "product_quantity")
    val productQuantity: Double? = null,
    @ColumnInfo(name = "product_unit")
    val productUnit: String? = null,
    @ColumnInfo(name = "product_given_at")
    val productGivenAt: Long? = null,
    @ColumnInfo(name = "follow_up_reason")
    val followUpReason: String? = null,
    @ColumnInfo(name = "follow_up_type")
    val followUpType: String? = null,
    @ColumnInfo(name = "follow_up_suggested_by_user_id")
    val followUpSuggestedByUserId: String? = null,
    @ColumnInfo(name = "follow_up_suggested_by_name")
    val followUpSuggestedByName: String? = null,
    @ColumnInfo(name = "follow_up_planned_date")
    val followUpPlannedDate: String? = null,
    @ColumnInfo(name = "follow_up_status")
    val followUpStatus: String? = null,
    @ColumnInfo(name = "follow_up_notes")
    val followUpNotes: String? = null,
    @ColumnInfo(name = "completed_at")
    val completedAt: Long? = null,
    @ColumnInfo(name = "completed_by_user_id")
    val completedByUserId: String? = null,
    @ColumnInfo(name = "record_status", defaultValue = "'ACTIVE'")
    val recordStatus: String = "ACTIVE",
    @ColumnInfo(name = "correction_reason")
    val correctionReason: String? = null,
    @ColumnInfo(name = "corrected_at")
    val correctedAt: Long? = null,
    @ColumnInfo(name = "corrected_by_user_id")
    val correctedByUserId: String? = null,
    @ColumnInfo(name = "correction_history_json")
    val correctionHistoryJson: String? = null,
    @ColumnInfo(name = "idempotency_key")
    val idempotencyKey: String? = null,
)

@Entity(
    tableName = "service_details",
    foreignKeys = [
        ForeignKey(
            entity = ServiceEntity::class,
            parentColumns = ["service_id"],
            childColumns = ["service_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["service_id"]),
        Index(value = ["service_id", "detail_key"]),
        Index(value = ["is_deleted"]),
    ],
)
data class ServiceDetailEntity(
    @PrimaryKey
    @ColumnInfo(name = "service_detail_id")
    val serviceDetailId: String,
    @ColumnInfo(name = "service_id")
    val serviceId: String,
    @ColumnInfo(name = "detail_key")
    val detailKey: String,
    @ColumnInfo(name = "detail_value")
    val detailValue: String,
    @ColumnInfo(name = "unit")
    val unit: String? = null,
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
    tableName = "service_catalog",
    indices = [
        Index(value = ["service_code"], unique = true),
        Index(value = ["category_group"]),
        Index(value = ["service_kind"]),
        Index(value = ["is_active"]),
        Index(value = ["is_deleted"]),
    ],
)
data class ServiceCatalogEntity(
    @PrimaryKey
    @ColumnInfo(name = "catalog_item_id")
    val catalogItemId: String,
    @ColumnInfo(name = "service_code")
    val serviceCode: String,
    @ColumnInfo(name = "service_name")
    val serviceName: String,
    @ColumnInfo(name = "category_group")
    val categoryGroup: String,
    @ColumnInfo(name = "service_kind")
    val serviceKind: String,
    @ColumnInfo(name = "description")
    val description: String,
    @ColumnInfo(name = "default_unit")
    val defaultUnit: String? = null,
    @ColumnInfo(name = "requires_authorized_clinical_role", defaultValue = "0")
    val requiresAuthorizedClinicalRole: Boolean = false,
    @ColumnInfo(name = "sort_order", defaultValue = "100")
    val sortOrder: Int = 100,
    @ColumnInfo(name = "is_active", defaultValue = "1")
    val isActive: Boolean = true,
    @ColumnInfo(name = "is_deleted", defaultValue = "0")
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
    @ColumnInfo(name = "version", defaultValue = "1")
    val version: Long = 1L,
)
