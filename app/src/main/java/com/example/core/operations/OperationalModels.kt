package com.example.core.operations

import com.example.core.session.SessionClosingSummary
import com.example.core.visit.VisitLeaseSummary

data class StageChecklistItem(
    val stageCode: String,
    val stageLabel: String,
    val stageOrder: Int,
    val queueStatus: String,
    val stageDisposition: String,
    val stageDispositionLabel: String,
    val exceptionCode: String?,
    val exceptionCodeLabel: String?,
    val exceptionReason: String?,
    val exceptionByUserId: String?,
    val exceptionByName: String?,
    val exceptionAt: Long?,
    val handledByUserId: String?,
    val handledByName: String?,
    val completedByUserId: String?,
    val completedByName: String?,
    val startedAt: Long?,
    val finishedAt: Long?,
    val notes: String?,
    val hasTransactionRecord: Boolean,
    val transactionSummary: String,
    val activeLease: VisitLeaseSummary?,
    val isSatisfiedForCompletion: Boolean,
)

data class VisitCompletionChecklistSummary(
    val visitId: String,
    val visitVersion: Long,
    val sessionId: String,
    val sessionCode: String,
    val sessionTitle: String,
    val sessionDate: String,
    val sessionStatus: String,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val categoryAtVisit: String,
    val categoryLabel: String,
    val queueNumber: Int,
    val visitStatus: String,
    val visitStatusLabel: String,
    val currentStage: String,
    val currentStageLabel: String,
    val arrivedAt: Long,
    val registeredAt: Long,
    val completedAt: Long?,
    val completedByUserId: String?,
    val completedByName: String?,
    val completedDeviceId: String?,
    val completionDecision: String?,
    val completionDecisionLabel: String?,
    val completionNote: String?,
    val requiresCorrection: Boolean,
    val lastCorrectedAt: Long?,
    val lastCorrectedByUserId: String?,
    val lastCorrectedByName: String?,
    val lastCorrectionReason: String?,
    val stages: List<StageChecklistItem>,
    val activeLease: VisitLeaseSummary?,
    val isLeaseHeldByOther: Boolean,
    val leaseBlockingMessage: String?,
    val openFollowUpsCount: Int,
    val unfinishedReferralsCount: Int,
    val uncompletedRequiredStages: List<String>,
    val canCompleteVisit: Boolean,
    val completionBlockReason: String?,
    val canUserComplete: Boolean,
    val canUserCorrect: Boolean,
    val canUserRecordException: Boolean,
)

data class RecordStageExceptionRequest(
    val stationCode: String,
    val exceptionCode: String,
    val reason: String,
    val expectedVersion: Long? = null,
)

data class CompleteVisitRequest(
    val completionDecision: String,
    val completionNote: String? = null,
    val idempotencyKey: String? = null,
    val expectedVersion: Long? = null,
)

data class CorrectCompletedVisitRequest(
    val action: String,
    val reason: String,
    val completionNote: String? = null,
    val targetStage: String? = null,
    val expectedVersion: Long? = null,
)

data class VisitSummaryMeasurementItem(
    val measurementGroupId: String,
    val measuredAt: Long,
    val recordedByName: String?,
    val primarySummaryLine: String,
    val notes: String?,
    val recordStatusLabel: String,
)

data class VisitSummaryExaminationItem(
    val examinationId: String,
    val examinedAt: Long,
    val recordedByName: String?,
    val workflowStatus: String,
    val workflowStatusLabel: String,
    val complaintStatusLabel: String,
    val complaintText: String?,
    val generalCondition: String?,
    val clinicalFinding: String?,
    val professionalAssessment: String?,
    val followUpPlan: String?,
    val dangerSignsCount: Int,
    val referralStatusLabel: String,
    val referralDestination: String?,
)

data class VisitSummaryServiceItem(
    val serviceId: String,
    val serviceName: String,
    val recordingKindLabel: String,
    val serviceStatus: String,
    val serviceStatusLabel: String,
    val providedByName: String?,
    val providedAt: Long,
    val productSummary: String?,
    val reasonOrNote: String?,
    val followUpStatusLabel: String?,
)

data class VisitSummaryFollowUpItem(
    val followUpId: String,
    val participantId: String,
    val participantName: String,
    val categoryName: String,
    val activityTypeLabel: String,
    val priorityLabel: String,
    val status: String,
    val statusLabel: String,
    val plannedDate: String?,
    val assignedToName: String?,
    val reason: String,
)

data class VisitSummaryReferralItem(
    val referralId: String,
    val participantId: String,
    val participantName: String,
    val destinationFacility: String,
    val referralDate: String,
    val status: String,
    val statusLabel: String,
    val referralReason: String,
    val approvedByName: String?,
)

data class VisitOperationalSummaryBundle(
    val visit: VisitCompletionChecklistSummary,
    val measurements: List<VisitSummaryMeasurementItem>,
    val measurementsHiddenByPermission: Boolean,
    val examinations: List<VisitSummaryExaminationItem>,
    val examinationsHiddenByPermission: Boolean,
    val clinicalFindingsRestricted: Boolean,
    val servicesProvided: List<VisitSummaryServiceItem>,
    val servicesNotProvidedOrDeferred: List<VisitSummaryServiceItem>,
    val followUps: List<VisitSummaryFollowUpItem>,
    val referrals: List<VisitSummaryReferralItem>,
    val involvedOfficers: List<String>,
    val nonDiagnosticNotice: String,
)

data class SessionCategoryOperationalCount(
    val categoryGroup: String,
    val categoryLabel: String,
    val visitCount: Int,
)

data class SessionAttentionVisitItem(
    val visitId: String,
    val queueNumber: Int,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val categoryLabel: String,
    val visitStatus: String,
    val visitStatusLabel: String,
    val currentStage: String,
    val currentStageLabel: String,
    val attentionReason: String,
    val requiresCorrection: Boolean,
    val openFollowUpsCount: Int,
    val unfinishedReferralsCount: Int,
)

data class SessionOperationalSummaryBundle(
    val sessionId: String,
    val sessionVersion: Long,
    val sessionCode: String,
    val sessionTitle: String,
    val sessionDate: String,
    val locationName: String,
    val sessionStatus: String,
    val sessionStatusLabel: String,
    val targetCategoryScope: String,
    val targetCategoryScopeLabel: String,
    val personInChargeName: String?,
    val openedByName: String?,
    val openedAt: Long?,
    val closedByName: String?,
    val closedAt: Long?,
    val closingNote: String?,
    val lastCorrectedAt: Long?,
    val lastCorrectedByName: String?,
    val lastCorrectionReason: String?,
    val correctionCount: Int,
    val totalVisits: Int,
    val uniqueParticipantsCount: Int,
    val completedVisits: Int,
    val unfinishedVisits: Int,
    val cancelledVisits: Int,
    val categoryBreakdown: List<SessionCategoryOperationalCount>,
    val measurementsCount: Int,
    val examinationsCount: Int,
    val servicesProvidedCount: Int,
    val servicesNotProvidedOrDeferredCount: Int,
    val followUpsCreatedCount: Int,
    val openFollowUpsCount: Int,
    val referralsCount: Int,
    val unfinishedReferralsCount: Int,
    val visitsNeedingAttentionCount: Int,
    val attentionVisits: List<SessionAttentionVisitItem>,
    val isClosed: Boolean,
    val canCloseWithReview: Boolean,
    val canCorrectClosedSession: Boolean,
    val preservationGuaranteeNote: String,
    val nonDiagnosticNotice: String,
)

data class SessionClosingReviewBundle(
    val operationalSummary: SessionOperationalSummaryBundle,
    val closingSummarySnapshot: SessionClosingSummary?,
    val unfinishedVisitItems: List<SessionAttentionVisitItem>,
    val openFollowUpsPreview: List<VisitSummaryFollowUpItem>,
    val unfinishedReferralsPreview: List<VisitSummaryReferralItem>,
    val auditNotice: String,
)

data class CloseSessionWithReviewRequest(
    val closingNote: String? = null,
    val idempotencyKey: String? = null,
    val expectedVersion: Long? = null,
)

data class CorrectClosedSessionRequest(
    val reason: String,
    val closingNote: String? = null,
    val expectedVersion: Long? = null,
)
