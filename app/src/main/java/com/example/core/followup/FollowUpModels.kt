package com.example.core.followup

import com.example.core.model.ParticipantCategory
import com.example.data.local.common.DatabaseConstants
import java.util.Locale

class FollowUpValidationException(
    val code: String,
    override val message: String,
    val fieldErrors: Map<String, String> = emptyMap(),
) : IllegalArgumentException(message)

data class FollowUpCategorySummary(
    val categoryId: String,
    val categoryCode: String,
    val categoryName: String,
    val description: String,
    val defaultActivityType: String,
    val defaultActivityTypeLabel: String,
    val sortOrder: Int,
    val isActive: Boolean,
    val version: Long,
)

data class FollowUpCategoryUpsertPayload(
    val categoryCode: String,
    val categoryName: String,
    val description: String,
    val defaultActivityType: String = DatabaseConstants.FollowUpActivityType.OTHER,
    val sortOrder: Int = 100,
    val isActive: Boolean = true,
)

data class FollowUpWarningFlags(
    val isOverdue: Boolean,
    val isUnassigned: Boolean,
    val isUnfinished: Boolean,
    val isUrgentPriority: Boolean,
    val administrativeNotices: List<String>,
) {
    val hasAnyWarning: Boolean
        get() = isOverdue || isUnassigned || isUnfinished || isUrgentPriority
}

data class FollowUpHistoryEntry(
    val historyId: String,
    val followUpId: String,
    val participantId: String,
    val actionType: String,
    val fromStatus: String?,
    val toStatus: String?,
    val summary: String,
    val detailNote: String?,
    val actorUserId: String?,
    val actorName: String?,
    val actorDeviceId: String?,
    val occurredAt: Long,
)

data class FollowUpRecordSummary(
    val followUpId: String,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val participantCategory: String,
    val participantCategoryLabel: String,
    val visitId: String?,
    val sessionId: String?,
    val sessionCode: String?,
    val sessionTitle: String?,
    val sessionDate: String?,
    val sourceType: String,
    val sourceTypeLabel: String,
    val sourceRecordId: String?,
    val sourceMeasurementGroupId: String?,
    val sourceExaminationId: String?,
    val sourceServiceId: String?,
    val sourceSummaryText: String?,
    val categoryId: String?,
    val categoryCode: String,
    val categoryName: String,
    val activityType: String,
    val activityTypeLabel: String,
    val reason: String,
    val description: String?,
    val priority: String,
    val priorityLabel: String,
    val createdDate: String,
    val plannedDate: String?,
    val assignedToUserId: String?,
    val assignedToName: String?,
    val assignedByUserId: String?,
    val assignedAt: Long?,
    val status: String,
    val statusLabel: String,
    val notes: String?,
    val executionStatus: String?,
    val executedAt: Long?,
    val executedByUserId: String?,
    val executedByName: String?,
    val executionNotes: String?,
    val declinedReason: String?,
    val cancellationReason: String?,
    val cancelledAt: Long?,
    val cancelledByUserId: String?,
    val cancelledByName: String?,
    val completedAt: Long?,
    val completedByUserId: String?,
    val completedByName: String?,
    val completionResult: String?,
    val warnings: FollowUpWarningFlags,
    val linkedReferralsCount: Int,
    val recordedDeviceId: String?,
    val deviceName: String?,
    val createdByUserId: String?,
    val createdByName: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val version: Long,
)

data class ReferralRecordSummary(
    val referralId: String,
    val followUpId: String?,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val participantCategory: String,
    val participantCategoryLabel: String,
    val visitId: String?,
    val sessionId: String?,
    val sessionCode: String?,
    val sessionTitle: String?,
    val sessionDate: String?,
    val sourceExaminationId: String?,
    val sourceServiceId: String?,
    val referralReason: String,
    val basisFindings: String?,
    val recommendingOfficerUserId: String?,
    val recommendingOfficerName: String?,
    val destinationFacility: String,
    val referralDate: String,
    val documentNumber: String?,
    val documentNotes: String?,
    val status: String,
    val statusLabel: String,
    val approvedByUserId: String?,
    val approvedByName: String?,
    val approvedAt: Long?,
    val approvalNote: String?,
    val resultNotes: String?,
    val completedAt: Long?,
    val completedByUserId: String?,
    val completedByName: String?,
    val cancellationReason: String?,
    val cancelledAt: Long?,
    val cancelledByUserId: String?,
    val cancelledByName: String?,
    val recordedDeviceId: String?,
    val deviceName: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val version: Long,
)

data class FollowUpAssignableOfficer(
    val userId: String,
    val fullName: String,
    val roleCode: String,
    val roleDisplayName: String,
)

data class FollowUpOverviewItem(
    val followUpId: String,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val participantCategoryLabel: String,
    val categoryName: String,
    val activityTypeLabel: String,
    val priority: String,
    val priorityLabel: String,
    val status: String,
    val statusLabel: String,
    val plannedDate: String?,
    val assignedToName: String?,
    val warnings: FollowUpWarningFlags,
)

data class FollowUpDashboardSummary(
    val referenceDate: String,
    val openCount: Int,
    val scheduledCount: Int,
    val inProgressCount: Int,
    val unreachableCount: Int,
    val overdueCount: Int,
    val urgentCount: Int,
    val unassignedCount: Int,
    val completedCount: Int,
    val unfinishedReferralsCount: Int,
    val urgentItems: List<FollowUpOverviewItem>,
    val overdueItems: List<FollowUpOverviewItem>,
    val upcomingItems: List<FollowUpOverviewItem>,
    val openItems: List<FollowUpOverviewItem>,
    val unfinishedReferrals: List<ReferralRecordSummary>,
    val privacyNotice: String =
        "Ringkasan dashboard hanya menampilkan status administratif tindak lanjut/rujukan tanpa NIK, alamat detail, atau isi klinis sensitif.",
)

data class FollowUpFilterQuery(
    val searchQuery: String = "",
    val status: String? = null,
    val priority: String? = null,
    val categoryCode: String? = null,
    val assignedToUserId: String? = null,
    val fromDate: String? = null,
    val toDate: String? = null,
    val onlyOverdue: Boolean = false,
    val onlyUnassigned: Boolean = false,
)

data class FollowUpSourcePreview(
    val sourceType: String,
    val sourceTypeLabel: String,
    val sourceRecordId: String?,
    val visitId: String?,
    val sessionId: String?,
    val sourceMeasurementGroupId: String?,
    val sourceExaminationId: String?,
    val sourceServiceId: String?,
    val summaryText: String,
)

data class FollowUpFormContext(
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val participantCategory: String,
    val participantCategoryLabel: String,
    val visitId: String?,
    val sessionId: String?,
    val sessionCode: String?,
    val sessionTitle: String?,
    val sessionDate: String?,
    val categories: List<FollowUpCategorySummary>,
    val assignableOfficers: List<FollowUpAssignableOfficer>,
    val sourcePreviews: List<FollowUpSourcePreview>,
    val existingFollowUp: FollowUpRecordSummary? = null,
)

data class ReferralFormContext(
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val participantCategory: String,
    val participantCategoryLabel: String,
    val visitId: String?,
    val sessionId: String?,
    val sessionCode: String?,
    val sessionTitle: String?,
    val sessionDate: String?,
    val followUpId: String?,
    val sourceExaminationId: String?,
    val sourceServiceId: String?,
    val defaultBasisFindings: String?,
    val existingReferral: ReferralRecordSummary? = null,
)

data class ParticipantFollowUpBundle(
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val participantCategory: String,
    val participantCategoryLabel: String,
    val followUps: List<FollowUpRecordSummary>,
    val referrals: List<ReferralRecordSummary>,
    val history: List<FollowUpHistoryEntry>,
    val activeCount: Int,
    val overdueCount: Int,
)

data class FollowUpDetailBundle(
    val record: FollowUpRecordSummary,
    val history: List<FollowUpHistoryEntry>,
    val linkedReferrals: List<ReferralRecordSummary>,
    val assignableOfficers: List<FollowUpAssignableOfficer>,
)

data class FollowUpCreatePayload(
    val participantId: String,
    val visitId: String? = null,
    val sessionId: String? = null,
    val sourceType: String = DatabaseConstants.FollowUpSourceType.MANUAL,
    val sourceRecordId: String? = null,
    val sourceMeasurementGroupId: String? = null,
    val sourceExaminationId: String? = null,
    val sourceServiceId: String? = null,
    val categoryCode: String,
    val activityType: String? = null,
    val reason: String,
    val description: String? = null,
    val priority: String = DatabaseConstants.FollowUpPriority.NORMAL,
    val plannedDate: String? = null,
    val assignedToUserId: String? = null,
    val notes: String? = null,
    val idempotencyKey: String? = null,
)

data class FollowUpEditPayload(
    val categoryCode: String,
    val activityType: String? = null,
    val reason: String,
    val description: String? = null,
    val priority: String,
    val plannedDate: String? = null,
    val notes: String? = null,
    val editNote: String? = null,
)

data class FollowUpAssignPayload(
    val assignedToUserId: String?,
    val plannedDate: String? = null,
    val activityType: String? = null,
    val notes: String? = null,
)

data class FollowUpStatusUpdatePayload(
    val newStatus: String,
    val notes: String? = null,
    val declinedReason: String? = null,
    val executionStatus: String? = null,
    val executedAtMs: Long? = null,
    val executionNotes: String? = null,
)

data class FollowUpCompletePayload(
    val completionResult: String,
    val notes: String? = null,
    val executedAtMs: Long? = null,
)

data class FollowUpCancelPayload(
    val cancellationReason: String,
)

data class ReferralCreatePayload(
    val participantId: String,
    val followUpId: String? = null,
    val visitId: String? = null,
    val sessionId: String? = null,
    val sourceExaminationId: String? = null,
    val sourceServiceId: String? = null,
    val referralReason: String,
    val basisFindings: String? = null,
    val destinationFacility: String,
    val referralDate: String,
    val documentNumber: String? = null,
    val documentNotes: String? = null,
    val idempotencyKey: String? = null,
)

data class ReferralApprovePayload(
    val approvalNote: String? = null,
    val documentNumber: String? = null,
    val documentNotes: String? = null,
)

data class ReferralStatusUpdatePayload(
    val newStatus: String,
    val resultNotes: String? = null,
    val cancellationReason: String? = null,
    val documentNumber: String? = null,
    val documentNotes: String? = null,
)

object FollowUpLabelHelper {
    fun participantCategoryLabel(code: String?): String {
        val clean = code?.trim()?.uppercase(Locale.ROOT) ?: return "-"
        return ParticipantCategory.entries.firstOrNull { it.name == clean }?.title ?: clean
    }
}
