package com.example.core.operations

import com.example.core.session.SessionClosingSummary
import com.example.core.visit.VisitLeaseSummary
import org.json.JSONArray
import org.json.JSONObject

/**
 * Codec JSON untuk Tahap 7B-6 (Penyelesaian Kunjungan, Ringkasan Kunjungan, Rekap Operasional Sesi,
 * dan Tinjauan Penutupan Sesi) pada jalur HTTPS ter-pinning Host-Client.
 *
 * ATURAN PRIVASI KETAT:
 * - Tidak pernah menyerialisasikan NIK, PIN, hash password/PIN, maupun token sesi pengguna/perangkat.
 */
object OperationalJsonCodec {

    fun toChecklistJson(model: VisitCompletionChecklistSummary): JSONObject = JSONObject().apply {
        put("visitId", model.visitId)
        put("visitVersion", model.visitVersion)
        put("sessionId", model.sessionId)
        put("sessionCode", model.sessionCode)
        put("sessionTitle", model.sessionTitle)
        put("sessionDate", model.sessionDate)
        put("sessionStatus", model.sessionStatus)
        put("participantId", model.participantId)
        put("participantCode", model.participantCode)
        put("participantName", model.participantName)
        put("categoryAtVisit", model.categoryAtVisit)
        put("categoryLabel", model.categoryLabel)
        put("queueNumber", model.queueNumber)
        put("visitStatus", model.visitStatus)
        put("visitStatusLabel", model.visitStatusLabel)
        put("currentStage", model.currentStage)
        put("currentStageLabel", model.currentStageLabel)
        put("arrivedAt", model.arrivedAt)
        put("registeredAt", model.registeredAt)
        put("completedAt", model.completedAt ?: JSONObject.NULL)
        put("completedByUserId", model.completedByUserId ?: JSONObject.NULL)
        put("completedByName", model.completedByName ?: JSONObject.NULL)
        put("completedDeviceId", model.completedDeviceId ?: JSONObject.NULL)
        put("completionDecision", model.completionDecision ?: JSONObject.NULL)
        put("completionDecisionLabel", model.completionDecisionLabel ?: JSONObject.NULL)
        put("completionNote", model.completionNote ?: JSONObject.NULL)
        put("requiresCorrection", model.requiresCorrection)
        put("lastCorrectedAt", model.lastCorrectedAt ?: JSONObject.NULL)
        put("lastCorrectedByUserId", model.lastCorrectedByUserId ?: JSONObject.NULL)
        put("lastCorrectedByName", model.lastCorrectedByName ?: JSONObject.NULL)
        put("lastCorrectionReason", model.lastCorrectionReason ?: JSONObject.NULL)
        put("stages", JSONArray().apply { model.stages.forEach { put(toStageJson(it)) } })
        put("activeLease", model.activeLease?.let(::toLeaseJson) ?: JSONObject.NULL)
        put("isLeaseHeldByOther", model.isLeaseHeldByOther)
        put("leaseBlockingMessage", model.leaseBlockingMessage ?: JSONObject.NULL)
        put("openFollowUpsCount", model.openFollowUpsCount)
        put("unfinishedReferralsCount", model.unfinishedReferralsCount)
        put("uncompletedRequiredStages", JSONArray(model.uncompletedRequiredStages))
        put("canCompleteVisit", model.canCompleteVisit)
        put("completionBlockReason", model.completionBlockReason ?: JSONObject.NULL)
        put("canUserComplete", model.canUserComplete)
        put("canUserCorrect", model.canUserCorrect)
        put("canUserRecordException", model.canUserRecordException)
    }

    fun fromChecklistJson(obj: JSONObject): VisitCompletionChecklistSummary {
        val stagesArr = obj.optJSONArray("stages") ?: JSONArray()
        val uncompArr = obj.optJSONArray("uncompletedRequiredStages") ?: JSONArray()
        return VisitCompletionChecklistSummary(
            visitId = obj.optString("visitId"),
            visitVersion = obj.optLong("visitVersion", 1L),
            sessionId = obj.optString("sessionId"),
            sessionCode = obj.optString("sessionCode"),
            sessionTitle = obj.optString("sessionTitle"),
            sessionDate = obj.optString("sessionDate"),
            sessionStatus = obj.optString("sessionStatus"),
            participantId = obj.optString("participantId"),
            participantCode = obj.optString("participantCode"),
            participantName = obj.optString("participantName"),
            categoryAtVisit = obj.optString("categoryAtVisit"),
            categoryLabel = obj.optString("categoryLabel"),
            queueNumber = obj.optInt("queueNumber", 0),
            visitStatus = obj.optString("visitStatus"),
            visitStatusLabel = obj.optString("visitStatusLabel"),
            currentStage = obj.optString("currentStage"),
            currentStageLabel = obj.optString("currentStageLabel"),
            arrivedAt = obj.optLong("arrivedAt", 0L),
            registeredAt = obj.optLong("registeredAt", 0L),
            completedAt = optNullableLong(obj, "completedAt"),
            completedByUserId = optNullableString(obj, "completedByUserId"),
            completedByName = optNullableString(obj, "completedByName"),
            completedDeviceId = optNullableString(obj, "completedDeviceId"),
            completionDecision = optNullableString(obj, "completionDecision"),
            completionDecisionLabel = optNullableString(obj, "completionDecisionLabel"),
            completionNote = optNullableString(obj, "completionNote"),
            requiresCorrection = obj.optBoolean("requiresCorrection", false),
            lastCorrectedAt = optNullableLong(obj, "lastCorrectedAt"),
            lastCorrectedByUserId = optNullableString(obj, "lastCorrectedByUserId"),
            lastCorrectedByName = optNullableString(obj, "lastCorrectedByName"),
            lastCorrectionReason = optNullableString(obj, "lastCorrectionReason"),
            stages = List(stagesArr.length()) { fromStageJson(stagesArr.getJSONObject(it)) },
            activeLease = obj.optJSONObject("activeLease")?.let(::fromLeaseJson),
            isLeaseHeldByOther = obj.optBoolean("isLeaseHeldByOther", false),
            leaseBlockingMessage = optNullableString(obj, "leaseBlockingMessage"),
            openFollowUpsCount = obj.optInt("openFollowUpsCount", 0),
            unfinishedReferralsCount = obj.optInt("unfinishedReferralsCount", 0),
            uncompletedRequiredStages = List(uncompArr.length()) { uncompArr.optString(it) },
            canCompleteVisit = obj.optBoolean("canCompleteVisit", false),
            completionBlockReason = optNullableString(obj, "completionBlockReason"),
            canUserComplete = obj.optBoolean("canUserComplete", false),
            canUserCorrect = obj.optBoolean("canUserCorrect", false),
            canUserRecordException = obj.optBoolean("canUserRecordException", false),
        )
    }

    fun toStageJson(stage: StageChecklistItem): JSONObject = JSONObject().apply {
        put("stageCode", stage.stageCode)
        put("stageLabel", stage.stageLabel)
        put("stageOrder", stage.stageOrder)
        put("queueStatus", stage.queueStatus)
        put("stageDisposition", stage.stageDisposition)
        put("stageDispositionLabel", stage.stageDispositionLabel)
        put("exceptionCode", stage.exceptionCode ?: JSONObject.NULL)
        put("exceptionCodeLabel", stage.exceptionCodeLabel ?: JSONObject.NULL)
        put("exceptionReason", stage.exceptionReason ?: JSONObject.NULL)
        put("exceptionByUserId", stage.exceptionByUserId ?: JSONObject.NULL)
        put("exceptionByName", stage.exceptionByName ?: JSONObject.NULL)
        put("exceptionAt", stage.exceptionAt ?: JSONObject.NULL)
        put("handledByUserId", stage.handledByUserId ?: JSONObject.NULL)
        put("handledByName", stage.handledByName ?: JSONObject.NULL)
        put("completedByUserId", stage.completedByUserId ?: JSONObject.NULL)
        put("completedByName", stage.completedByName ?: JSONObject.NULL)
        put("startedAt", stage.startedAt ?: JSONObject.NULL)
        put("finishedAt", stage.finishedAt ?: JSONObject.NULL)
        put("notes", stage.notes ?: JSONObject.NULL)
        put("hasTransactionRecord", stage.hasTransactionRecord)
        put("transactionSummary", stage.transactionSummary)
        put("activeLease", stage.activeLease?.let(::toLeaseJson) ?: JSONObject.NULL)
        put("isSatisfiedForCompletion", stage.isSatisfiedForCompletion)
    }

    fun fromStageJson(obj: JSONObject): StageChecklistItem = StageChecklistItem(
        stageCode = obj.optString("stageCode"),
        stageLabel = obj.optString("stageLabel"),
        stageOrder = obj.optInt("stageOrder", 0),
        queueStatus = obj.optString("queueStatus"),
        stageDisposition = obj.optString("stageDisposition"),
        stageDispositionLabel = obj.optString("stageDispositionLabel"),
        exceptionCode = optNullableString(obj, "exceptionCode"),
        exceptionCodeLabel = optNullableString(obj, "exceptionCodeLabel"),
        exceptionReason = optNullableString(obj, "exceptionReason"),
        exceptionByUserId = optNullableString(obj, "exceptionByUserId"),
        exceptionByName = optNullableString(obj, "exceptionByName"),
        exceptionAt = optNullableLong(obj, "exceptionAt"),
        handledByUserId = optNullableString(obj, "handledByUserId"),
        handledByName = optNullableString(obj, "handledByName"),
        completedByUserId = optNullableString(obj, "completedByUserId"),
        completedByName = optNullableString(obj, "completedByName"),
        startedAt = optNullableLong(obj, "startedAt"),
        finishedAt = optNullableLong(obj, "finishedAt"),
        notes = optNullableString(obj, "notes"),
        hasTransactionRecord = obj.optBoolean("hasTransactionRecord", false),
        transactionSummary = obj.optString("transactionSummary"),
        activeLease = obj.optJSONObject("activeLease")?.let(::fromLeaseJson),
        isSatisfiedForCompletion = obj.optBoolean("isSatisfiedForCompletion", false),
    )

    fun toVisitOperationalSummaryJson(bundle: VisitOperationalSummaryBundle): JSONObject = JSONObject().apply {
        put("visit", toChecklistJson(bundle.visit))
        put("measurements", JSONArray().apply { bundle.measurements.forEach { put(toMeasurementItemJson(it)) } })
        put("measurementsHiddenByPermission", bundle.measurementsHiddenByPermission)
        put("examinations", JSONArray().apply { bundle.examinations.forEach { put(toExaminationItemJson(it)) } })
        put("examinationsHiddenByPermission", bundle.examinationsHiddenByPermission)
        put("clinicalFindingsRestricted", bundle.clinicalFindingsRestricted)
        put("servicesProvided", JSONArray().apply { bundle.servicesProvided.forEach { put(toServiceItemJson(it)) } })
        put("servicesNotProvidedOrDeferred", JSONArray().apply { bundle.servicesNotProvidedOrDeferred.forEach { put(toServiceItemJson(it)) } })
        put("followUps", JSONArray().apply { bundle.followUps.forEach { put(toFollowUpItemJson(it)) } })
        put("referrals", JSONArray().apply { bundle.referrals.forEach { put(toReferralItemJson(it)) } })
        put("involvedOfficers", JSONArray(bundle.involvedOfficers))
        put("nonDiagnosticNotice", bundle.nonDiagnosticNotice)
    }

    fun fromVisitOperationalSummaryJson(obj: JSONObject): VisitOperationalSummaryBundle {
        val measArr = obj.optJSONArray("measurements") ?: JSONArray()
        val examArr = obj.optJSONArray("examinations") ?: JSONArray()
        val svcProvArr = obj.optJSONArray("servicesProvided") ?: JSONArray()
        val svcNotArr = obj.optJSONArray("servicesNotProvidedOrDeferred") ?: JSONArray()
        val fuArr = obj.optJSONArray("followUps") ?: JSONArray()
        val refArr = obj.optJSONArray("referrals") ?: JSONArray()
        val offArr = obj.optJSONArray("involvedOfficers") ?: JSONArray()
        return VisitOperationalSummaryBundle(
            visit = fromChecklistJson(obj.getJSONObject("visit")),
            measurements = List(measArr.length()) { fromMeasurementItemJson(measArr.getJSONObject(it)) },
            measurementsHiddenByPermission = obj.optBoolean("measurementsHiddenByPermission", false),
            examinations = List(examArr.length()) { fromExaminationItemJson(examArr.getJSONObject(it)) },
            examinationsHiddenByPermission = obj.optBoolean("examinationsHiddenByPermission", false),
            clinicalFindingsRestricted = obj.optBoolean("clinicalFindingsRestricted", false),
            servicesProvided = List(svcProvArr.length()) { fromServiceItemJson(svcProvArr.getJSONObject(it)) },
            servicesNotProvidedOrDeferred = List(svcNotArr.length()) { fromServiceItemJson(svcNotArr.getJSONObject(it)) },
            followUps = List(fuArr.length()) { fromFollowUpItemJson(fuArr.getJSONObject(it)) },
            referrals = List(refArr.length()) { fromReferralItemJson(refArr.getJSONObject(it)) },
            involvedOfficers = List(offArr.length()) { offArr.optString(it) },
            nonDiagnosticNotice = obj.optString("nonDiagnosticNotice"),
        )
    }

    fun toSessionOperationalSummaryJson(bundle: SessionOperationalSummaryBundle): JSONObject = JSONObject().apply {
        put("sessionId", bundle.sessionId)
        put("sessionVersion", bundle.sessionVersion)
        put("sessionCode", bundle.sessionCode)
        put("sessionTitle", bundle.sessionTitle)
        put("sessionDate", bundle.sessionDate)
        put("locationName", bundle.locationName)
        put("sessionStatus", bundle.sessionStatus)
        put("sessionStatusLabel", bundle.sessionStatusLabel)
        put("targetCategoryScope", bundle.targetCategoryScope)
        put("targetCategoryScopeLabel", bundle.targetCategoryScopeLabel)
        put("personInChargeName", bundle.personInChargeName ?: JSONObject.NULL)
        put("openedByName", bundle.openedByName ?: JSONObject.NULL)
        put("openedAt", bundle.openedAt ?: JSONObject.NULL)
        put("closedByName", bundle.closedByName ?: JSONObject.NULL)
        put("closedAt", bundle.closedAt ?: JSONObject.NULL)
        put("closingNote", bundle.closingNote ?: JSONObject.NULL)
        put("lastCorrectedAt", bundle.lastCorrectedAt ?: JSONObject.NULL)
        put("lastCorrectedByName", bundle.lastCorrectedByName ?: JSONObject.NULL)
        put("lastCorrectionReason", bundle.lastCorrectionReason ?: JSONObject.NULL)
        put("correctionCount", bundle.correctionCount)
        put("totalVisits", bundle.totalVisits)
        put("uniqueParticipantsCount", bundle.uniqueParticipantsCount)
        put("completedVisits", bundle.completedVisits)
        put("unfinishedVisits", bundle.unfinishedVisits)
        put("cancelledVisits", bundle.cancelledVisits)
        put(
            "categoryBreakdown",
            JSONArray().apply {
                bundle.categoryBreakdown.forEach { c ->
                    put(
                        JSONObject().apply {
                            put("categoryGroup", c.categoryGroup)
                            put("categoryLabel", c.categoryLabel)
                            put("visitCount", c.visitCount)
                        },
                    )
                }
            },
        )
        put("measurementsCount", bundle.measurementsCount)
        put("examinationsCount", bundle.examinationsCount)
        put("servicesProvidedCount", bundle.servicesProvidedCount)
        put("servicesNotProvidedOrDeferredCount", bundle.servicesNotProvidedOrDeferredCount)
        put("followUpsCreatedCount", bundle.followUpsCreatedCount)
        put("openFollowUpsCount", bundle.openFollowUpsCount)
        put("referralsCount", bundle.referralsCount)
        put("unfinishedReferralsCount", bundle.unfinishedReferralsCount)
        put("visitsNeedingAttentionCount", bundle.visitsNeedingAttentionCount)
        put("attentionVisits", JSONArray().apply { bundle.attentionVisits.forEach { put(toAttentionVisitJson(it)) } })
        put("isClosed", bundle.isClosed)
        put("canCloseWithReview", bundle.canCloseWithReview)
        put("canCorrectClosedSession", bundle.canCorrectClosedSession)
        put("preservationGuaranteeNote", bundle.preservationGuaranteeNote)
        put("nonDiagnosticNotice", bundle.nonDiagnosticNotice)
    }

    fun fromSessionOperationalSummaryJson(obj: JSONObject): SessionOperationalSummaryBundle {
        val catArr = obj.optJSONArray("categoryBreakdown") ?: JSONArray()
        val attArr = obj.optJSONArray("attentionVisits") ?: JSONArray()
        return SessionOperationalSummaryBundle(
            sessionId = obj.optString("sessionId"),
            sessionVersion = obj.optLong("sessionVersion", 1L),
            sessionCode = obj.optString("sessionCode"),
            sessionTitle = obj.optString("sessionTitle"),
            sessionDate = obj.optString("sessionDate"),
            locationName = obj.optString("locationName"),
            sessionStatus = obj.optString("sessionStatus"),
            sessionStatusLabel = obj.optString("sessionStatusLabel"),
            targetCategoryScope = obj.optString("targetCategoryScope"),
            targetCategoryScopeLabel = obj.optString("targetCategoryScopeLabel"),
            personInChargeName = optNullableString(obj, "personInChargeName"),
            openedByName = optNullableString(obj, "openedByName"),
            openedAt = optNullableLong(obj, "openedAt"),
            closedByName = optNullableString(obj, "closedByName"),
            closedAt = optNullableLong(obj, "closedAt"),
            closingNote = optNullableString(obj, "closingNote"),
            lastCorrectedAt = optNullableLong(obj, "lastCorrectedAt"),
            lastCorrectedByName = optNullableString(obj, "lastCorrectedByName"),
            lastCorrectionReason = optNullableString(obj, "lastCorrectionReason"),
            correctionCount = obj.optInt("correctionCount", 0),
            totalVisits = obj.optInt("totalVisits", 0),
            uniqueParticipantsCount = obj.optInt("uniqueParticipantsCount", 0),
            completedVisits = obj.optInt("completedVisits", 0),
            unfinishedVisits = obj.optInt("unfinishedVisits", 0),
            cancelledVisits = obj.optInt("cancelledVisits", 0),
            categoryBreakdown = List(catArr.length()) { idx ->
                val c = catArr.getJSONObject(idx)
                SessionCategoryOperationalCount(
                    categoryGroup = c.optString("categoryGroup"),
                    categoryLabel = c.optString("categoryLabel"),
                    visitCount = c.optInt("visitCount", 0),
                )
            },
            measurementsCount = obj.optInt("measurementsCount", 0),
            examinationsCount = obj.optInt("examinationsCount", 0),
            servicesProvidedCount = obj.optInt("servicesProvidedCount", 0),
            servicesNotProvidedOrDeferredCount = obj.optInt("servicesNotProvidedOrDeferredCount", 0),
            followUpsCreatedCount = obj.optInt("followUpsCreatedCount", 0),
            openFollowUpsCount = obj.optInt("openFollowUpsCount", 0),
            referralsCount = obj.optInt("referralsCount", 0),
            unfinishedReferralsCount = obj.optInt("unfinishedReferralsCount", 0),
            visitsNeedingAttentionCount = obj.optInt("visitsNeedingAttentionCount", 0),
            attentionVisits = List(attArr.length()) { fromAttentionVisitJson(attArr.getJSONObject(it)) },
            isClosed = obj.optBoolean("isClosed", false),
            canCloseWithReview = obj.optBoolean("canCloseWithReview", false),
            canCorrectClosedSession = obj.optBoolean("canCorrectClosedSession", false),
            preservationGuaranteeNote = obj.optString("preservationGuaranteeNote"),
            nonDiagnosticNotice = obj.optString("nonDiagnosticNotice"),
        )
    }

    fun toSessionClosingReviewJson(bundle: SessionClosingReviewBundle): JSONObject = JSONObject().apply {
        put("operationalSummary", toSessionOperationalSummaryJson(bundle.operationalSummary))
        put(
            "closingSummarySnapshot",
            bundle.closingSummarySnapshot?.let { JSONObject(it.toJsonString()) } ?: JSONObject.NULL,
        )
        put("unfinishedVisitItems", JSONArray().apply { bundle.unfinishedVisitItems.forEach { put(toAttentionVisitJson(it)) } })
        put("openFollowUpsPreview", JSONArray().apply { bundle.openFollowUpsPreview.forEach { put(toFollowUpItemJson(it)) } })
        put("unfinishedReferralsPreview", JSONArray().apply { bundle.unfinishedReferralsPreview.forEach { put(toReferralItemJson(it)) } })
        put("auditNotice", bundle.auditNotice)
    }

    fun fromSessionClosingReviewJson(obj: JSONObject): SessionClosingReviewBundle {
        val unfinArr = obj.optJSONArray("unfinishedVisitItems") ?: JSONArray()
        val fuArr = obj.optJSONArray("openFollowUpsPreview") ?: JSONArray()
        val refArr = obj.optJSONArray("unfinishedReferralsPreview") ?: JSONArray()
        val snapRaw = obj.optJSONObject("closingSummarySnapshot")?.toString()
        return SessionClosingReviewBundle(
            operationalSummary = fromSessionOperationalSummaryJson(obj.getJSONObject("operationalSummary")),
            closingSummarySnapshot = SessionClosingSummary.fromJsonOrNull(snapRaw),
            unfinishedVisitItems = List(unfinArr.length()) { fromAttentionVisitJson(unfinArr.getJSONObject(it)) },
            openFollowUpsPreview = List(fuArr.length()) { fromFollowUpItemJson(fuArr.getJSONObject(it)) },
            unfinishedReferralsPreview = List(refArr.length()) { fromReferralItemJson(refArr.getJSONObject(it)) },
            auditNotice = obj.optString("auditNotice"),
        )
    }

    fun toRecordStageExceptionJson(req: RecordStageExceptionRequest): JSONObject = JSONObject().apply {
        put("stationCode", req.stationCode)
        put("exceptionCode", req.exceptionCode)
        put("reason", req.reason)
        put("expectedVersion", req.expectedVersion ?: JSONObject.NULL)
    }

    fun fromRecordStageExceptionJson(obj: JSONObject): RecordStageExceptionRequest = RecordStageExceptionRequest(
        stationCode = obj.optString("stationCode"),
        exceptionCode = obj.optString("exceptionCode"),
        reason = obj.optString("reason"),
        expectedVersion = optNullableLong(obj, "expectedVersion"),
    )

    fun toCompleteVisitJson(req: CompleteVisitRequest): JSONObject = JSONObject().apply {
        put("completionDecision", req.completionDecision)
        put("completionNote", req.completionNote ?: JSONObject.NULL)
        put("idempotencyKey", req.idempotencyKey ?: JSONObject.NULL)
        put("expectedVersion", req.expectedVersion ?: JSONObject.NULL)
    }

    fun fromCompleteVisitJson(obj: JSONObject): CompleteVisitRequest = CompleteVisitRequest(
        completionDecision = obj.optString("completionDecision"),
        completionNote = optNullableString(obj, "completionNote"),
        idempotencyKey = optNullableString(obj, "idempotencyKey"),
        expectedVersion = optNullableLong(obj, "expectedVersion"),
    )

    fun toCorrectCompletedVisitJson(req: CorrectCompletedVisitRequest): JSONObject = JSONObject().apply {
        put("action", req.action)
        put("reason", req.reason)
        put("completionNote", req.completionNote ?: JSONObject.NULL)
        put("targetStage", req.targetStage ?: JSONObject.NULL)
        put("expectedVersion", req.expectedVersion ?: JSONObject.NULL)
    }

    fun fromCorrectCompletedVisitJson(obj: JSONObject): CorrectCompletedVisitRequest = CorrectCompletedVisitRequest(
        action = obj.optString("action"),
        reason = obj.optString("reason"),
        completionNote = optNullableString(obj, "completionNote"),
        targetStage = optNullableString(obj, "targetStage"),
        expectedVersion = optNullableLong(obj, "expectedVersion"),
    )

    fun toCloseSessionWithReviewJson(req: CloseSessionWithReviewRequest): JSONObject = JSONObject().apply {
        put("closingNote", req.closingNote ?: JSONObject.NULL)
        put("idempotencyKey", req.idempotencyKey ?: JSONObject.NULL)
        put("expectedVersion", req.expectedVersion ?: JSONObject.NULL)
    }

    fun fromCloseSessionWithReviewJson(obj: JSONObject): CloseSessionWithReviewRequest = CloseSessionWithReviewRequest(
        closingNote = optNullableString(obj, "closingNote"),
        idempotencyKey = optNullableString(obj, "idempotencyKey"),
        expectedVersion = optNullableLong(obj, "expectedVersion"),
    )

    fun toCorrectClosedSessionJson(req: CorrectClosedSessionRequest): JSONObject = JSONObject().apply {
        put("reason", req.reason)
        put("closingNote", req.closingNote ?: JSONObject.NULL)
        put("expectedVersion", req.expectedVersion ?: JSONObject.NULL)
    }

    fun fromCorrectClosedSessionJson(obj: JSONObject): CorrectClosedSessionRequest = CorrectClosedSessionRequest(
        reason = obj.optString("reason"),
        closingNote = optNullableString(obj, "closingNote"),
        expectedVersion = optNullableLong(obj, "expectedVersion"),
    )

    private fun toMeasurementItemJson(item: VisitSummaryMeasurementItem): JSONObject = JSONObject().apply {
        put("measurementGroupId", item.measurementGroupId)
        put("measuredAt", item.measuredAt)
        put("recordedByName", item.recordedByName ?: JSONObject.NULL)
        put("primarySummaryLine", item.primarySummaryLine)
        put("notes", item.notes ?: JSONObject.NULL)
        put("recordStatusLabel", item.recordStatusLabel)
    }

    private fun fromMeasurementItemJson(obj: JSONObject): VisitSummaryMeasurementItem = VisitSummaryMeasurementItem(
        measurementGroupId = obj.optString("measurementGroupId"),
        measuredAt = obj.optLong("measuredAt", 0L),
        recordedByName = optNullableString(obj, "recordedByName"),
        primarySummaryLine = obj.optString("primarySummaryLine"),
        notes = optNullableString(obj, "notes"),
        recordStatusLabel = obj.optString("recordStatusLabel"),
    )

    private fun toExaminationItemJson(item: VisitSummaryExaminationItem): JSONObject = JSONObject().apply {
        put("examinationId", item.examinationId)
        put("examinedAt", item.examinedAt)
        put("recordedByName", item.recordedByName ?: JSONObject.NULL)
        put("workflowStatus", item.workflowStatus)
        put("workflowStatusLabel", item.workflowStatusLabel)
        put("complaintStatusLabel", item.complaintStatusLabel)
        put("complaintText", item.complaintText ?: JSONObject.NULL)
        put("generalCondition", item.generalCondition ?: JSONObject.NULL)
        put("clinicalFinding", item.clinicalFinding ?: JSONObject.NULL)
        put("professionalAssessment", item.professionalAssessment ?: JSONObject.NULL)
        put("followUpPlan", item.followUpPlan ?: JSONObject.NULL)
        put("dangerSignsCount", item.dangerSignsCount)
        put("referralStatusLabel", item.referralStatusLabel)
        put("referralDestination", item.referralDestination ?: JSONObject.NULL)
    }

    private fun fromExaminationItemJson(obj: JSONObject): VisitSummaryExaminationItem = VisitSummaryExaminationItem(
        examinationId = obj.optString("examinationId"),
        examinedAt = obj.optLong("examinedAt", 0L),
        recordedByName = optNullableString(obj, "recordedByName"),
        workflowStatus = obj.optString("workflowStatus"),
        workflowStatusLabel = obj.optString("workflowStatusLabel"),
        complaintStatusLabel = obj.optString("complaintStatusLabel"),
        complaintText = optNullableString(obj, "complaintText"),
        generalCondition = optNullableString(obj, "generalCondition"),
        clinicalFinding = optNullableString(obj, "clinicalFinding"),
        professionalAssessment = optNullableString(obj, "professionalAssessment"),
        followUpPlan = optNullableString(obj, "followUpPlan"),
        dangerSignsCount = obj.optInt("dangerSignsCount", 0),
        referralStatusLabel = obj.optString("referralStatusLabel"),
        referralDestination = optNullableString(obj, "referralDestination"),
    )

    private fun toServiceItemJson(item: VisitSummaryServiceItem): JSONObject = JSONObject().apply {
        put("serviceId", item.serviceId)
        put("serviceName", item.serviceName)
        put("recordingKindLabel", item.recordingKindLabel)
        put("serviceStatus", item.serviceStatus)
        put("serviceStatusLabel", item.serviceStatusLabel)
        put("providedByName", item.providedByName ?: JSONObject.NULL)
        put("providedAt", item.providedAt)
        put("productSummary", item.productSummary ?: JSONObject.NULL)
        put("reasonOrNote", item.reasonOrNote ?: JSONObject.NULL)
        put("followUpStatusLabel", item.followUpStatusLabel ?: JSONObject.NULL)
    }

    private fun fromServiceItemJson(obj: JSONObject): VisitSummaryServiceItem = VisitSummaryServiceItem(
        serviceId = obj.optString("serviceId"),
        serviceName = obj.optString("serviceName"),
        recordingKindLabel = obj.optString("recordingKindLabel"),
        serviceStatus = obj.optString("serviceStatus"),
        serviceStatusLabel = obj.optString("serviceStatusLabel"),
        providedByName = optNullableString(obj, "providedByName"),
        providedAt = obj.optLong("providedAt", 0L),
        productSummary = optNullableString(obj, "productSummary"),
        reasonOrNote = optNullableString(obj, "reasonOrNote"),
        followUpStatusLabel = optNullableString(obj, "followUpStatusLabel"),
    )

    private fun toFollowUpItemJson(item: VisitSummaryFollowUpItem): JSONObject = JSONObject().apply {
        put("followUpId", item.followUpId)
        put("participantId", item.participantId)
        put("participantName", item.participantName)
        put("categoryName", item.categoryName)
        put("activityTypeLabel", item.activityTypeLabel)
        put("priorityLabel", item.priorityLabel)
        put("status", item.status)
        put("statusLabel", item.statusLabel)
        put("plannedDate", item.plannedDate ?: JSONObject.NULL)
        put("assignedToName", item.assignedToName ?: JSONObject.NULL)
        put("reason", item.reason)
    }

    private fun fromFollowUpItemJson(obj: JSONObject): VisitSummaryFollowUpItem = VisitSummaryFollowUpItem(
        followUpId = obj.optString("followUpId"),
        participantId = obj.optString("participantId"),
        participantName = obj.optString("participantName"),
        categoryName = obj.optString("categoryName"),
        activityTypeLabel = obj.optString("activityTypeLabel"),
        priorityLabel = obj.optString("priorityLabel"),
        status = obj.optString("status"),
        statusLabel = obj.optString("statusLabel"),
        plannedDate = optNullableString(obj, "plannedDate"),
        assignedToName = optNullableString(obj, "assignedToName"),
        reason = obj.optString("reason"),
    )

    private fun toReferralItemJson(item: VisitSummaryReferralItem): JSONObject = JSONObject().apply {
        put("referralId", item.referralId)
        put("participantId", item.participantId)
        put("participantName", item.participantName)
        put("destinationFacility", item.destinationFacility)
        put("referralDate", item.referralDate)
        put("status", item.status)
        put("statusLabel", item.statusLabel)
        put("referralReason", item.referralReason)
        put("approvedByName", item.approvedByName ?: JSONObject.NULL)
    }

    private fun fromReferralItemJson(obj: JSONObject): VisitSummaryReferralItem = VisitSummaryReferralItem(
        referralId = obj.optString("referralId"),
        participantId = obj.optString("participantId"),
        participantName = obj.optString("participantName"),
        destinationFacility = obj.optString("destinationFacility"),
        referralDate = obj.optString("referralDate"),
        status = obj.optString("status"),
        statusLabel = obj.optString("statusLabel"),
        referralReason = obj.optString("referralReason"),
        approvedByName = optNullableString(obj, "approvedByName"),
    )

    private fun toAttentionVisitJson(item: SessionAttentionVisitItem): JSONObject = JSONObject().apply {
        put("visitId", item.visitId)
        put("queueNumber", item.queueNumber)
        put("participantId", item.participantId)
        put("participantCode", item.participantCode)
        put("participantName", item.participantName)
        put("categoryLabel", item.categoryLabel)
        put("visitStatus", item.visitStatus)
        put("visitStatusLabel", item.visitStatusLabel)
        put("currentStage", item.currentStage)
        put("currentStageLabel", item.currentStageLabel)
        put("attentionReason", item.attentionReason)
        put("requiresCorrection", item.requiresCorrection)
        put("openFollowUpsCount", item.openFollowUpsCount)
        put("unfinishedReferralsCount", item.unfinishedReferralsCount)
    }

    private fun fromAttentionVisitJson(obj: JSONObject): SessionAttentionVisitItem = SessionAttentionVisitItem(
        visitId = obj.optString("visitId"),
        queueNumber = obj.optInt("queueNumber", 0),
        participantId = obj.optString("participantId"),
        participantCode = obj.optString("participantCode"),
        participantName = obj.optString("participantName"),
        categoryLabel = obj.optString("categoryLabel"),
        visitStatus = obj.optString("visitStatus"),
        visitStatusLabel = obj.optString("visitStatusLabel"),
        currentStage = obj.optString("currentStage"),
        currentStageLabel = obj.optString("currentStageLabel"),
        attentionReason = obj.optString("attentionReason"),
        requiresCorrection = obj.optBoolean("requiresCorrection", false),
        openFollowUpsCount = obj.optInt("openFollowUpsCount", 0),
        unfinishedReferralsCount = obj.optInt("unfinishedReferralsCount", 0),
    )

    private fun toLeaseJson(lease: VisitLeaseSummary): JSONObject = JSONObject().apply {
        put("leaseId", lease.leaseId)
        put("visitId", lease.visitId)
        put("sessionId", lease.sessionId)
        put("stationType", lease.stationType)
        put("stationLabel", lease.stationLabel)
        put("userId", lease.userId)
        put("userName", lease.userName)
        put("deviceId", lease.deviceId)
        put("deviceName", lease.deviceName ?: JSONObject.NULL)
        put("claimedAt", lease.claimedAt)
        put("expiresAt", lease.expiresAt)
        put("lastRenewedAt", lease.lastRenewedAt)
        put("releasedAt", lease.releasedAt ?: JSONObject.NULL)
        put("releaseReason", lease.releaseReason ?: JSONObject.NULL)
        put("isActive", lease.isActive)
    }

    private fun fromLeaseJson(obj: JSONObject): VisitLeaseSummary = VisitLeaseSummary(
        leaseId = obj.optString("leaseId"),
        visitId = obj.optString("visitId"),
        sessionId = obj.optString("sessionId"),
        stationType = obj.optString("stationType"),
        stationLabel = obj.optString("stationLabel"),
        userId = obj.optString("userId"),
        userName = obj.optString("userName"),
        deviceId = obj.optString("deviceId"),
        deviceName = optNullableString(obj, "deviceName"),
        claimedAt = obj.optLong("claimedAt", 0L),
        expiresAt = obj.optLong("expiresAt", 0L),
        lastRenewedAt = obj.optLong("lastRenewedAt", 0L),
        releasedAt = optNullableLong(obj, "releasedAt"),
        releaseReason = optNullableString(obj, "releaseReason"),
        isActive = obj.optBoolean("isActive", false),
    )

    private fun optNullableString(obj: JSONObject, key: String): String? =
        if (!obj.has(key) || obj.isNull(key)) null
        else obj.optString(key).takeIf { it.isNotBlank() && it != "null" }

    private fun optNullableLong(obj: JSONObject, key: String): Long? =
        if (!obj.has(key) || obj.isNull(key)) null
        else obj.optLong(key)
}
