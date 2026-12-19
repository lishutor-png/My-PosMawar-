package com.example.core.service

import com.example.core.measurement.MeasurementRecordSummary
import com.example.core.model.ParticipantCategory
import com.example.core.visit.VisitDetailBundle
import com.example.core.visit.VisitLeaseSummary
import com.example.data.local.common.DatabaseConstants
import java.util.Locale

enum class ServiceCategoryGroup {
    BAYI_BALITA,
    IBU_HAMIL,
    IBU_NIFAS_MENYUSUI,
    LANSIA,
    ;

    val displayLabel: String
        get() = when (this) {
            BAYI_BALITA -> "Bayi & Balita"
            IBU_HAMIL -> "Ibu Hamil"
            IBU_NIFAS_MENYUSUI -> "Ibu Nifas / Menyusui"
            LANSIA -> "Lansia"
        }

    companion object {
        fun fromParticipantCategory(categoryCode: String?): ServiceCategoryGroup {
            return when (categoryCode?.trim()?.uppercase(Locale.ROOT)) {
                ParticipantCategory.BAYI.name,
                ParticipantCategory.BALITA.name,
                DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
                -> BAYI_BALITA
                ParticipantCategory.IBU_HAMIL.name -> IBU_HAMIL
                ParticipantCategory.IBU_NIFAS_MENYUSUI.name -> IBU_NIFAS_MENYUSUI
                ParticipantCategory.LANSIA.name -> LANSIA
                else -> BAYI_BALITA
            }
        }
    }
}

data class ServiceCorrectionHistoryEntry(
    val correctedAt: Long,
    val correctedByUserId: String,
    val correctedByName: String,
    val deviceId: String?,
    val reason: String,
    val summary: String,
)

data class ServiceDetailAttribute(
    val key: String,
    val value: String,
    val unit: String? = null,
)

data class ServiceExaminationReferenceSummary(
    val examinationId: String,
    val workflowStatus: String,
    val workflowStatusLabel: String,
    val complaintStatus: String,
    val complaintStatusLabel: String,
    val complaintText: String?,
    val summaryNote: String?,
    val clinicalFinding: String?,
    val followUpStatus: String?,
    val followUpPlan: String?,
    val referralStatus: String,
    val referralDestination: String?,
    val needsAttentionFlag: Boolean,
    val dangerSignLabels: List<String>,
    val examinedAt: Long,
)

data class ServiceCatalogItemSummary(
    val catalogItemId: String,
    val serviceCode: String,
    val serviceName: String,
    val categoryGroup: String,
    val categoryGroupLabel: String,
    val serviceKind: String,
    val serviceKindLabel: String,
    val description: String,
    val defaultUnit: String?,
    val requiresAuthorizedClinicalRole: Boolean,
    val sortOrder: Int,
    val isActive: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val version: Long,
)

data class CatalogUpsertPayload(
    val serviceCode: String,
    val serviceName: String,
    val categoryGroup: String,
    val serviceKind: String,
    val description: String,
    val defaultUnit: String? = null,
    val requiresAuthorizedClinicalRole: Boolean = false,
    val sortOrder: Int = 100,
    val isActive: Boolean = true,
)

data class ServiceInputPayload(
    val catalogItemId: String? = null,
    val serviceCode: String? = null,
    val serviceType: String? = null,
    val serviceName: String,
    val serviceDescription: String? = null,
    val recordingKind: String = DatabaseConstants.ServiceRecordingKind.SERVICE_GIVEN,
    val serviceStatus: String? = null,
    val providedAtMs: Long? = null,
    val notes: String? = null,
    val notProvidedReason: String? = null,
    val deferralReason: String? = null,
    val educationTopic: String? = null,
    val productName: String? = null,
    val productQuantity: Double? = null,
    val productUnit: String? = null,
    val productGivenAtMs: Long? = null,
    val followUpReason: String? = null,
    val followUpType: String? = null,
    val followUpPlannedDate: String? = null,
    val followUpStatus: String? = null,
    val followUpNotes: String? = null,
    val extraDetails: List<ServiceDetailAttribute> = emptyList(),
    val idempotencyKey: String? = null,
)

data class ServiceRecordSummary(
    val serviceId: String,
    val visitId: String,
    val sessionId: String,
    val sessionCode: String,
    val sessionTitle: String,
    val sessionDate: String,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val categoryAtService: String,
    val categoryLabel: String,
    val categoryGroup: ServiceCategoryGroup,
    val catalogItemId: String?,
    val serviceCode: String,
    val serviceType: String,
    val serviceName: String,
    val serviceDescription: String?,
    val recordingKind: String,
    val recordingKindLabel: String,
    val serviceStatus: String,
    val serviceStatusLabel: String,
    val providedAt: Long,
    val providedByUserId: String?,
    val providedByName: String?,
    val deviceId: String?,
    val deviceName: String?,
    val notes: String?,
    val notProvidedReason: String?,
    val deferralReason: String?,
    val productName: String?,
    val productQuantity: Double?,
    val productUnit: String?,
    val productGivenAt: Long?,
    val followUpReason: String?,
    val followUpType: String?,
    val followUpSuggestedByUserId: String?,
    val followUpSuggestedByName: String?,
    val followUpPlannedDate: String?,
    val followUpStatus: String?,
    val followUpStatusLabel: String?,
    val followUpNotes: String?,
    val completedAt: Long?,
    val completedByUserId: String?,
    val completedByName: String?,
    val recordStatus: String,
    val recordStatusLabel: String,
    val version: Long,
    val correctionReason: String?,
    val correctedAt: Long?,
    val correctedByName: String?,
    val correctionHistory: List<ServiceCorrectionHistoryEntry>,
    val details: List<ServiceDetailAttribute>,
    val idempotencyKey: String?,
    val primarySummaryLine: String,
)

data class ServiceFormContext(
    val visitId: String,
    val sessionId: String,
    val sessionCode: String,
    val sessionTitle: String,
    val sessionStatus: String,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val gender: String,
    val birthDate: String,
    val categoryAtVisit: String,
    val categoryLabel: String,
    val categoryGroup: ServiceCategoryGroup,
    val ageDisplayText: String?,
    val measurementReference: MeasurementRecordSummary?,
    val examinationReference: ServiceExaminationReferenceSummary?,
    val currentStage: String,
    val visitStatus: String,
    val examinationCompleted: Boolean,
    val actorUserId: String,
    val actorName: String,
    val actorRoleCode: String,
    val activeLease: VisitLeaseSummary?,
    val isLeaseOwnedByActor: Boolean,
    val canView: Boolean,
    val canCreate: Boolean,
    val canEdit: Boolean,
    val canComplete: Boolean,
    val canRecordProduct: Boolean,
    val canRecordFollowUp: Boolean,
    val canManageCatalog: Boolean,
    val hasClinicalProductAuthority: Boolean,
    val catalogItems: List<ServiceCatalogItemSummary>,
    val existingServices: List<ServiceRecordSummary>,
    val hostCurrentTimeMs: Long,
)

data class ParticipantServiceHistoryBundle(
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val currentCategory: String,
    val currentCategoryLabel: String,
    val gender: String,
    val birthDate: String,
    val records: List<ServiceRecordSummary>,
)

data class SessionServiceCategoryCount(
    val categoryGroup: String,
    val categoryLabel: String,
    val total: Int,
)

data class SessionServiceStatusCount(
    val serviceStatus: String,
    val statusLabel: String,
    val total: Int,
)

data class SessionServiceSummaryBundle(
    val sessionId: String,
    val sessionCode: String,
    val sessionTitle: String,
    val sessionDate: String,
    val sessionStatus: String,
    val totalServiceRecords: Int,
    val uniqueParticipantsServed: Int,
    val completedVisitsCount: Int,
    val productAidCount: Int,
    val educationCounselingCount: Int,
    val notProvidedCount: Int,
    val deferredCount: Int,
    val followUpCount: Int,
    val byCategory: List<SessionServiceCategoryCount>,
    val byStatus: List<SessionServiceStatusCount>,
    val records: List<ServiceRecordSummary>,
)

data class SaveServiceOutcome(
    val record: ServiceRecordSummary,
    val visitDetail: VisitDetailBundle,
)

class ServiceValidationException(
    val code: String,
    override val message: String,
    val fieldErrors: Map<String, String> = emptyMap(),
) : IllegalArgumentException(message)
