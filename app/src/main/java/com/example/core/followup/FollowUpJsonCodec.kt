package com.example.core.followup

import com.example.data.local.common.DatabaseConstants
import org.json.JSONArray
import org.json.JSONObject

object FollowUpJsonCodec {

    private fun JSONObject.optClean(key: String): String? =
        optString(key, "").takeIf { it.isNotEmpty() && it != "null" }

    private fun JSONObject.optLongOrNull(key: String): Long? =
        if (has(key) && !isNull(key)) optLong(key) else null

    fun toCategoryJson(cat: FollowUpCategorySummary): JSONObject = JSONObject().apply {
        put("categoryId", cat.categoryId)
        put("categoryCode", cat.categoryCode)
        put("categoryName", cat.categoryName)
        put("description", cat.description)
        put("defaultActivityType", cat.defaultActivityType)
        put("defaultActivityTypeLabel", cat.defaultActivityTypeLabel)
        put("sortOrder", cat.sortOrder)
        put("isActive", cat.isActive)
        put("version", cat.version)
    }

    fun fromCategoryJson(obj: JSONObject): FollowUpCategorySummary = FollowUpCategorySummary(
        categoryId = obj.getString("categoryId"),
        categoryCode = obj.getString("categoryCode"),
        categoryName = obj.getString("categoryName"),
        description = obj.optString("description", ""),
        defaultActivityType = obj.optString("defaultActivityType", DatabaseConstants.FollowUpActivityType.OTHER),
        defaultActivityTypeLabel = obj.optString(
            "defaultActivityTypeLabel",
            DatabaseConstants.FollowUpActivityType.displayLabel(obj.optString("defaultActivityType")),
        ),
        sortOrder = obj.optInt("sortOrder", 100),
        isActive = obj.optBoolean("isActive", true),
        version = obj.optLong("version", 1L),
    )

    fun toCategoryUpsertJson(payload: FollowUpCategoryUpsertPayload): JSONObject = JSONObject().apply {
        put("categoryCode", payload.categoryCode)
        put("categoryName", payload.categoryName)
        put("description", payload.description)
        put("defaultActivityType", payload.defaultActivityType)
        put("sortOrder", payload.sortOrder)
        put("isActive", payload.isActive)
    }

    fun fromCategoryUpsertJson(obj: JSONObject): FollowUpCategoryUpsertPayload = FollowUpCategoryUpsertPayload(
        categoryCode = obj.optString("categoryCode", ""),
        categoryName = obj.optString("categoryName", ""),
        description = obj.optString("description", ""),
        defaultActivityType = obj.optString("defaultActivityType", DatabaseConstants.FollowUpActivityType.OTHER),
        sortOrder = obj.optInt("sortOrder", 100),
        isActive = obj.optBoolean("isActive", true),
    )

    fun toWarningsJson(w: FollowUpWarningFlags): JSONObject = JSONObject().apply {
        put("isOverdue", w.isOverdue)
        put("isUnassigned", w.isUnassigned)
        put("isUnfinished", w.isUnfinished)
        put("isUrgentPriority", w.isUrgentPriority)
        put("administrativeNotices", JSONArray(w.administrativeNotices))
    }

    fun fromWarningsJson(obj: JSONObject?): FollowUpWarningFlags {
        if (obj == null) {
            return FollowUpWarningFlags(
                isOverdue = false,
                isUnassigned = false,
                isUnfinished = false,
                isUrgentPriority = false,
                administrativeNotices = emptyList(),
            )
        }
        val arr = obj.optJSONArray("administrativeNotices")
        val notices = if (arr != null) List(arr.length()) { arr.optString(it, "") }.filter { it.isNotBlank() } else emptyList()
        return FollowUpWarningFlags(
            isOverdue = obj.optBoolean("isOverdue", false),
            isUnassigned = obj.optBoolean("isUnassigned", false),
            isUnfinished = obj.optBoolean("isUnfinished", false),
            isUrgentPriority = obj.optBoolean("isUrgentPriority", false),
            administrativeNotices = notices,
        )
    }

    fun toHistoryEntryJson(entry: FollowUpHistoryEntry): JSONObject = JSONObject().apply {
        put("historyId", entry.historyId)
        put("followUpId", entry.followUpId)
        put("participantId", entry.participantId)
        put("actionType", entry.actionType)
        put("fromStatus", entry.fromStatus)
        put("toStatus", entry.toStatus)
        put("summary", entry.summary)
        put("detailNote", entry.detailNote)
        put("actorUserId", entry.actorUserId)
        put("actorName", entry.actorName)
        put("actorDeviceId", entry.actorDeviceId)
        put("occurredAt", entry.occurredAt)
    }

    fun fromHistoryEntryJson(obj: JSONObject): FollowUpHistoryEntry = FollowUpHistoryEntry(
        historyId = obj.getString("historyId"),
        followUpId = obj.getString("followUpId"),
        participantId = obj.getString("participantId"),
        actionType = obj.optString("actionType", ""),
        fromStatus = obj.optClean("fromStatus"),
        toStatus = obj.optClean("toStatus"),
        summary = obj.optString("summary", ""),
        detailNote = obj.optClean("detailNote"),
        actorUserId = obj.optClean("actorUserId"),
        actorName = obj.optClean("actorName"),
        actorDeviceId = obj.optClean("actorDeviceId"),
        occurredAt = obj.optLong("occurredAt", 0L),
    )

    fun toFollowUpRecordJson(rec: FollowUpRecordSummary): JSONObject = JSONObject().apply {
        put("followUpId", rec.followUpId)
        put("participantId", rec.participantId)
        put("participantCode", rec.participantCode)
        put("participantName", rec.participantName)
        put("participantCategory", rec.participantCategory)
        put("participantCategoryLabel", rec.participantCategoryLabel)
        put("visitId", rec.visitId)
        put("sessionId", rec.sessionId)
        put("sessionCode", rec.sessionCode)
        put("sessionTitle", rec.sessionTitle)
        put("sessionDate", rec.sessionDate)
        put("sourceType", rec.sourceType)
        put("sourceTypeLabel", rec.sourceTypeLabel)
        put("sourceRecordId", rec.sourceRecordId)
        put("sourceMeasurementGroupId", rec.sourceMeasurementGroupId)
        put("sourceExaminationId", rec.sourceExaminationId)
        put("sourceServiceId", rec.sourceServiceId)
        put("sourceSummaryText", rec.sourceSummaryText)
        put("categoryId", rec.categoryId)
        put("categoryCode", rec.categoryCode)
        put("categoryName", rec.categoryName)
        put("activityType", rec.activityType)
        put("activityTypeLabel", rec.activityTypeLabel)
        put("reason", rec.reason)
        put("description", rec.description)
        put("priority", rec.priority)
        put("priorityLabel", rec.priorityLabel)
        put("createdDate", rec.createdDate)
        put("plannedDate", rec.plannedDate)
        put("assignedToUserId", rec.assignedToUserId)
        put("assignedToName", rec.assignedToName)
        put("assignedByUserId", rec.assignedByUserId)
        if (rec.assignedAt != null) put("assignedAt", rec.assignedAt)
        put("status", rec.status)
        put("statusLabel", rec.statusLabel)
        put("notes", rec.notes)
        put("executionStatus", rec.executionStatus)
        if (rec.executedAt != null) put("executedAt", rec.executedAt)
        put("executedByUserId", rec.executedByUserId)
        put("executedByName", rec.executedByName)
        put("executionNotes", rec.executionNotes)
        put("declinedReason", rec.declinedReason)
        put("cancellationReason", rec.cancellationReason)
        if (rec.cancelledAt != null) put("cancelledAt", rec.cancelledAt)
        put("cancelledByUserId", rec.cancelledByUserId)
        put("cancelledByName", rec.cancelledByName)
        if (rec.completedAt != null) put("completedAt", rec.completedAt)
        put("completedByUserId", rec.completedByUserId)
        put("completedByName", rec.completedByName)
        put("completionResult", rec.completionResult)
        put("warnings", toWarningsJson(rec.warnings))
        put("linkedReferralsCount", rec.linkedReferralsCount)
        put("recordedDeviceId", rec.recordedDeviceId)
        put("deviceName", rec.deviceName)
        put("createdByUserId", rec.createdByUserId)
        put("createdByName", rec.createdByName)
        put("createdAt", rec.createdAt)
        put("updatedAt", rec.updatedAt)
        put("version", rec.version)
    }

    fun fromFollowUpRecordJson(obj: JSONObject): FollowUpRecordSummary = FollowUpRecordSummary(
        followUpId = obj.getString("followUpId"),
        participantId = obj.getString("participantId"),
        participantCode = obj.optString("participantCode", "-"),
        participantName = obj.optString("participantName", "Peserta"),
        participantCategory = obj.optString("participantCategory", ""),
        participantCategoryLabel = obj.optString("participantCategoryLabel", "-"),
        visitId = obj.optClean("visitId"),
        sessionId = obj.optClean("sessionId"),
        sessionCode = obj.optClean("sessionCode"),
        sessionTitle = obj.optClean("sessionTitle"),
        sessionDate = obj.optClean("sessionDate"),
        sourceType = obj.optString("sourceType", DatabaseConstants.FollowUpSourceType.MANUAL),
        sourceTypeLabel = obj.optString("sourceTypeLabel", "-"),
        sourceRecordId = obj.optClean("sourceRecordId"),
        sourceMeasurementGroupId = obj.optClean("sourceMeasurementGroupId"),
        sourceExaminationId = obj.optClean("sourceExaminationId"),
        sourceServiceId = obj.optClean("sourceServiceId"),
        sourceSummaryText = obj.optClean("sourceSummaryText"),
        categoryId = obj.optClean("categoryId"),
        categoryCode = obj.optString("categoryCode", ""),
        categoryName = obj.optString("categoryName", ""),
        activityType = obj.optString("activityType", DatabaseConstants.FollowUpActivityType.OTHER),
        activityTypeLabel = obj.optString("activityTypeLabel", "-"),
        reason = obj.optString("reason", ""),
        description = obj.optClean("description"),
        priority = obj.optString("priority", DatabaseConstants.FollowUpPriority.NORMAL),
        priorityLabel = obj.optString("priorityLabel", "Normal"),
        createdDate = obj.optString("createdDate", ""),
        plannedDate = obj.optClean("plannedDate"),
        assignedToUserId = obj.optClean("assignedToUserId"),
        assignedToName = obj.optClean("assignedToName"),
        assignedByUserId = obj.optClean("assignedByUserId"),
        assignedAt = obj.optLongOrNull("assignedAt"),
        status = obj.optString("status", DatabaseConstants.FollowUpStatus.OPEN),
        statusLabel = obj.optString("statusLabel", "Terbuka"),
        notes = obj.optClean("notes"),
        executionStatus = obj.optClean("executionStatus"),
        executedAt = obj.optLongOrNull("executedAt"),
        executedByUserId = obj.optClean("executedByUserId"),
        executedByName = obj.optClean("executedByName"),
        executionNotes = obj.optClean("executionNotes"),
        declinedReason = obj.optClean("declinedReason"),
        cancellationReason = obj.optClean("cancellationReason"),
        cancelledAt = obj.optLongOrNull("cancelledAt"),
        cancelledByUserId = obj.optClean("cancelledByUserId"),
        cancelledByName = obj.optClean("cancelledByName"),
        completedAt = obj.optLongOrNull("completedAt"),
        completedByUserId = obj.optClean("completedByUserId"),
        completedByName = obj.optClean("completedByName"),
        completionResult = obj.optClean("completionResult"),
        warnings = fromWarningsJson(obj.optJSONObject("warnings")),
        linkedReferralsCount = obj.optInt("linkedReferralsCount", 0),
        recordedDeviceId = obj.optClean("recordedDeviceId"),
        deviceName = obj.optClean("deviceName"),
        createdByUserId = obj.optClean("createdByUserId"),
        createdByName = obj.optClean("createdByName"),
        createdAt = obj.optLong("createdAt", 0L),
        updatedAt = obj.optLong("updatedAt", 0L),
        version = obj.optLong("version", 1L),
    )

    fun toReferralRecordJson(rec: ReferralRecordSummary): JSONObject = JSONObject().apply {
        put("referralId", rec.referralId)
        put("followUpId", rec.followUpId)
        put("participantId", rec.participantId)
        put("participantCode", rec.participantCode)
        put("participantName", rec.participantName)
        put("participantCategory", rec.participantCategory)
        put("participantCategoryLabel", rec.participantCategoryLabel)
        put("visitId", rec.visitId)
        put("sessionId", rec.sessionId)
        put("sessionCode", rec.sessionCode)
        put("sessionTitle", rec.sessionTitle)
        put("sessionDate", rec.sessionDate)
        put("sourceExaminationId", rec.sourceExaminationId)
        put("sourceServiceId", rec.sourceServiceId)
        put("referralReason", rec.referralReason)
        put("basisFindings", rec.basisFindings)
        put("recommendingOfficerUserId", rec.recommendingOfficerUserId)
        put("recommendingOfficerName", rec.recommendingOfficerName)
        put("destinationFacility", rec.destinationFacility)
        put("referralDate", rec.referralDate)
        put("documentNumber", rec.documentNumber)
        put("documentNotes", rec.documentNotes)
        put("status", rec.status)
        put("statusLabel", rec.statusLabel)
        put("approvedByUserId", rec.approvedByUserId)
        put("approvedByName", rec.approvedByName)
        if (rec.approvedAt != null) put("approvedAt", rec.approvedAt)
        put("approvalNote", rec.approvalNote)
        put("resultNotes", rec.resultNotes)
        if (rec.completedAt != null) put("completedAt", rec.completedAt)
        put("completedByUserId", rec.completedByUserId)
        put("completedByName", rec.completedByName)
        put("cancellationReason", rec.cancellationReason)
        if (rec.cancelledAt != null) put("cancelledAt", rec.cancelledAt)
        put("cancelledByUserId", rec.cancelledByUserId)
        put("cancelledByName", rec.cancelledByName)
        put("recordedDeviceId", rec.recordedDeviceId)
        put("deviceName", rec.deviceName)
        put("createdAt", rec.createdAt)
        put("updatedAt", rec.updatedAt)
        put("version", rec.version)
    }

    fun fromReferralRecordJson(obj: JSONObject): ReferralRecordSummary = ReferralRecordSummary(
        referralId = obj.getString("referralId"),
        followUpId = obj.optClean("followUpId"),
        participantId = obj.getString("participantId"),
        participantCode = obj.optString("participantCode", "-"),
        participantName = obj.optString("participantName", "Peserta"),
        participantCategory = obj.optString("participantCategory", ""),
        participantCategoryLabel = obj.optString("participantCategoryLabel", "-"),
        visitId = obj.optClean("visitId"),
        sessionId = obj.optClean("sessionId"),
        sessionCode = obj.optClean("sessionCode"),
        sessionTitle = obj.optClean("sessionTitle"),
        sessionDate = obj.optClean("sessionDate"),
        sourceExaminationId = obj.optClean("sourceExaminationId"),
        sourceServiceId = obj.optClean("sourceServiceId"),
        referralReason = obj.optString("referralReason", ""),
        basisFindings = obj.optClean("basisFindings"),
        recommendingOfficerUserId = obj.optClean("recommendingOfficerUserId"),
        recommendingOfficerName = obj.optClean("recommendingOfficerName"),
        destinationFacility = obj.optString("destinationFacility", ""),
        referralDate = obj.optString("referralDate", ""),
        documentNumber = obj.optClean("documentNumber"),
        documentNotes = obj.optClean("documentNotes"),
        status = obj.optString("status", DatabaseConstants.FollowUpReferralStatus.RECOMMENDED),
        statusLabel = obj.optString("statusLabel", "Direkomendasikan"),
        approvedByUserId = obj.optClean("approvedByUserId"),
        approvedByName = obj.optClean("approvedByName"),
        approvedAt = obj.optLongOrNull("approvedAt"),
        approvalNote = obj.optClean("approvalNote"),
        resultNotes = obj.optClean("resultNotes"),
        completedAt = obj.optLongOrNull("completedAt"),
        completedByUserId = obj.optClean("completedByUserId"),
        completedByName = obj.optClean("completedByName"),
        cancellationReason = obj.optClean("cancellationReason"),
        cancelledAt = obj.optLongOrNull("cancelledAt"),
        cancelledByUserId = obj.optClean("cancelledByUserId"),
        cancelledByName = obj.optClean("cancelledByName"),
        recordedDeviceId = obj.optClean("recordedDeviceId"),
        deviceName = obj.optClean("deviceName"),
        createdAt = obj.optLong("createdAt", 0L),
        updatedAt = obj.optLong("updatedAt", 0L),
        version = obj.optLong("version", 1L),
    )

    fun toOverviewItemJson(item: FollowUpOverviewItem): JSONObject = JSONObject().apply {
        put("followUpId", item.followUpId)
        put("participantId", item.participantId)
        put("participantCode", item.participantCode)
        put("participantName", item.participantName)
        put("participantCategoryLabel", item.participantCategoryLabel)
        put("categoryName", item.categoryName)
        put("activityTypeLabel", item.activityTypeLabel)
        put("priority", item.priority)
        put("priorityLabel", item.priorityLabel)
        put("status", item.status)
        put("statusLabel", item.statusLabel)
        put("plannedDate", item.plannedDate)
        put("assignedToName", item.assignedToName)
        put("warnings", toWarningsJson(item.warnings))
    }

    fun fromOverviewItemJson(obj: JSONObject): FollowUpOverviewItem = FollowUpOverviewItem(
        followUpId = obj.getString("followUpId"),
        participantId = obj.getString("participantId"),
        participantCode = obj.optString("participantCode", "-"),
        participantName = obj.optString("participantName", "Peserta"),
        participantCategoryLabel = obj.optString("participantCategoryLabel", "-"),
        categoryName = obj.optString("categoryName", "-"),
        activityTypeLabel = obj.optString("activityTypeLabel", "-"),
        priority = obj.optString("priority", DatabaseConstants.FollowUpPriority.NORMAL),
        priorityLabel = obj.optString("priorityLabel", "Normal"),
        status = obj.optString("status", DatabaseConstants.FollowUpStatus.OPEN),
        statusLabel = obj.optString("statusLabel", "Terbuka"),
        plannedDate = obj.optClean("plannedDate"),
        assignedToName = obj.optClean("assignedToName"),
        warnings = fromWarningsJson(obj.optJSONObject("warnings")),
    )

    fun toDashboardJson(summary: FollowUpDashboardSummary): JSONObject = JSONObject().apply {
        put("referenceDate", summary.referenceDate)
        put("openCount", summary.openCount)
        put("scheduledCount", summary.scheduledCount)
        put("inProgressCount", summary.inProgressCount)
        put("unreachableCount", summary.unreachableCount)
        put("overdueCount", summary.overdueCount)
        put("urgentCount", summary.urgentCount)
        put("unassignedCount", summary.unassignedCount)
        put("completedCount", summary.completedCount)
        put("unfinishedReferralsCount", summary.unfinishedReferralsCount)
        put("urgentItems", JSONArray().apply { summary.urgentItems.forEach { put(toOverviewItemJson(it)) } })
        put("overdueItems", JSONArray().apply { summary.overdueItems.forEach { put(toOverviewItemJson(it)) } })
        put("upcomingItems", JSONArray().apply { summary.upcomingItems.forEach { put(toOverviewItemJson(it)) } })
        put("openItems", JSONArray().apply { summary.openItems.forEach { put(toOverviewItemJson(it)) } })
        put("unfinishedReferrals", JSONArray().apply { summary.unfinishedReferrals.forEach { put(toReferralRecordJson(it)) } })
        put("privacyNotice", summary.privacyNotice)
    }

    fun fromDashboardJson(obj: JSONObject): FollowUpDashboardSummary {
        fun readOverview(key: String): List<FollowUpOverviewItem> {
            val arr = obj.optJSONArray(key) ?: return emptyList()
            return List(arr.length()) { fromOverviewItemJson(arr.getJSONObject(it)) }
        }
        val refArr = obj.optJSONArray("unfinishedReferrals")
        val refs = if (refArr != null) List(refArr.length()) { fromReferralRecordJson(refArr.getJSONObject(it)) } else emptyList()
        return FollowUpDashboardSummary(
            referenceDate = obj.optString("referenceDate", ""),
            openCount = obj.optInt("openCount", 0),
            scheduledCount = obj.optInt("scheduledCount", 0),
            inProgressCount = obj.optInt("inProgressCount", 0),
            unreachableCount = obj.optInt("unreachableCount", 0),
            overdueCount = obj.optInt("overdueCount", 0),
            urgentCount = obj.optInt("urgentCount", 0),
            unassignedCount = obj.optInt("unassignedCount", 0),
            completedCount = obj.optInt("completedCount", 0),
            unfinishedReferralsCount = obj.optInt("unfinishedReferralsCount", 0),
            urgentItems = readOverview("urgentItems"),
            overdueItems = readOverview("overdueItems"),
            upcomingItems = readOverview("upcomingItems"),
            openItems = readOverview("openItems"),
            unfinishedReferrals = refs,
            privacyNotice = obj.optString(
                "privacyNotice",
                "Ringkasan dashboard hanya menampilkan status administratif tindak lanjut/rujukan tanpa NIK, alamat detail, atau isi klinis sensitif.",
            ),
        )
    }

    fun toAssignableOfficerJson(item: FollowUpAssignableOfficer): JSONObject = JSONObject().apply {
        put("userId", item.userId)
        put("fullName", item.fullName)
        put("roleCode", item.roleCode)
        put("roleDisplayName", item.roleDisplayName)
    }

    fun fromAssignableOfficerJson(obj: JSONObject): FollowUpAssignableOfficer = FollowUpAssignableOfficer(
        userId = obj.getString("userId"),
        fullName = obj.getString("fullName"),
        roleCode = obj.optString("roleCode", ""),
        roleDisplayName = obj.optString("roleDisplayName", ""),
    )

    fun toSourcePreviewJson(p: FollowUpSourcePreview): JSONObject = JSONObject().apply {
        put("sourceType", p.sourceType)
        put("sourceTypeLabel", p.sourceTypeLabel)
        put("sourceRecordId", p.sourceRecordId)
        put("visitId", p.visitId)
        put("sessionId", p.sessionId)
        put("sourceMeasurementGroupId", p.sourceMeasurementGroupId)
        put("sourceExaminationId", p.sourceExaminationId)
        put("sourceServiceId", p.sourceServiceId)
        put("summaryText", p.summaryText)
    }

    fun fromSourcePreviewJson(obj: JSONObject): FollowUpSourcePreview = FollowUpSourcePreview(
        sourceType = obj.optString("sourceType", ""),
        sourceTypeLabel = obj.optString("sourceTypeLabel", ""),
        sourceRecordId = obj.optClean("sourceRecordId"),
        visitId = obj.optClean("visitId"),
        sessionId = obj.optClean("sessionId"),
        sourceMeasurementGroupId = obj.optClean("sourceMeasurementGroupId"),
        sourceExaminationId = obj.optClean("sourceExaminationId"),
        sourceServiceId = obj.optClean("sourceServiceId"),
        summaryText = obj.optString("summaryText", ""),
    )

    fun toFollowUpFormContextJson(ctx: FollowUpFormContext): JSONObject = JSONObject().apply {
        put("participantId", ctx.participantId)
        put("participantCode", ctx.participantCode)
        put("participantName", ctx.participantName)
        put("participantCategory", ctx.participantCategory)
        put("participantCategoryLabel", ctx.participantCategoryLabel)
        put("visitId", ctx.visitId)
        put("sessionId", ctx.sessionId)
        put("sessionCode", ctx.sessionCode)
        put("sessionTitle", ctx.sessionTitle)
        put("sessionDate", ctx.sessionDate)
        put("categories", JSONArray().apply { ctx.categories.forEach { put(toCategoryJson(it)) } })
        put("assignableOfficers", JSONArray().apply { ctx.assignableOfficers.forEach { put(toAssignableOfficerJson(it)) } })
        put("sourcePreviews", JSONArray().apply { ctx.sourcePreviews.forEach { put(toSourcePreviewJson(it)) } })
        put("existingFollowUp", ctx.existingFollowUp?.let { toFollowUpRecordJson(it) } ?: JSONObject.NULL)
    }

    fun fromFollowUpFormContextJson(obj: JSONObject): FollowUpFormContext {
        val catArr = obj.optJSONArray("categories") ?: JSONArray()
        val offArr = obj.optJSONArray("assignableOfficers") ?: JSONArray()
        val srcArr = obj.optJSONArray("sourcePreviews") ?: JSONArray()
        return FollowUpFormContext(
            participantId = obj.getString("participantId"),
            participantCode = obj.optString("participantCode", "-"),
            participantName = obj.optString("participantName", "Peserta"),
            participantCategory = obj.optString("participantCategory", ""),
            participantCategoryLabel = obj.optString("participantCategoryLabel", "-"),
            visitId = obj.optClean("visitId"),
            sessionId = obj.optClean("sessionId"),
            sessionCode = obj.optClean("sessionCode"),
            sessionTitle = obj.optClean("sessionTitle"),
            sessionDate = obj.optClean("sessionDate"),
            categories = List(catArr.length()) { fromCategoryJson(catArr.getJSONObject(it)) },
            assignableOfficers = List(offArr.length()) { fromAssignableOfficerJson(offArr.getJSONObject(it)) },
            sourcePreviews = List(srcArr.length()) { fromSourcePreviewJson(srcArr.getJSONObject(it)) },
            existingFollowUp = obj.optJSONObject("existingFollowUp")?.let(::fromFollowUpRecordJson),
        )
    }

    fun toReferralFormContextJson(ctx: ReferralFormContext): JSONObject = JSONObject().apply {
        put("participantId", ctx.participantId)
        put("participantCode", ctx.participantCode)
        put("participantName", ctx.participantName)
        put("participantCategory", ctx.participantCategory)
        put("participantCategoryLabel", ctx.participantCategoryLabel)
        put("visitId", ctx.visitId)
        put("sessionId", ctx.sessionId)
        put("sessionCode", ctx.sessionCode)
        put("sessionTitle", ctx.sessionTitle)
        put("sessionDate", ctx.sessionDate)
        put("followUpId", ctx.followUpId)
        put("sourceExaminationId", ctx.sourceExaminationId)
        put("sourceServiceId", ctx.sourceServiceId)
        put("defaultBasisFindings", ctx.defaultBasisFindings)
        put("existingReferral", ctx.existingReferral?.let { toReferralRecordJson(it) } ?: JSONObject.NULL)
    }

    fun fromReferralFormContextJson(obj: JSONObject): ReferralFormContext = ReferralFormContext(
        participantId = obj.getString("participantId"),
        participantCode = obj.optString("participantCode", "-"),
        participantName = obj.optString("participantName", "Peserta"),
        participantCategory = obj.optString("participantCategory", ""),
        participantCategoryLabel = obj.optString("participantCategoryLabel", "-"),
        visitId = obj.optClean("visitId"),
        sessionId = obj.optClean("sessionId"),
        sessionCode = obj.optClean("sessionCode"),
        sessionTitle = obj.optClean("sessionTitle"),
        sessionDate = obj.optClean("sessionDate"),
        followUpId = obj.optClean("followUpId"),
        sourceExaminationId = obj.optClean("sourceExaminationId"),
        sourceServiceId = obj.optClean("sourceServiceId"),
        defaultBasisFindings = obj.optClean("defaultBasisFindings"),
        existingReferral = obj.optJSONObject("existingReferral")?.let(::fromReferralRecordJson),
    )

    fun toFollowUpDetailBundleJson(bundle: FollowUpDetailBundle): JSONObject = JSONObject().apply {
        put("record", toFollowUpRecordJson(bundle.record))
        put("history", JSONArray().apply { bundle.history.forEach { put(toHistoryEntryJson(it)) } })
        put("linkedReferrals", JSONArray().apply { bundle.linkedReferrals.forEach { put(toReferralRecordJson(it)) } })
        put("assignableOfficers", JSONArray().apply { bundle.assignableOfficers.forEach { put(toAssignableOfficerJson(it)) } })
    }

    fun fromFollowUpDetailBundleJson(obj: JSONObject): FollowUpDetailBundle {
        val histArr = obj.optJSONArray("history") ?: JSONArray()
        val refArr = obj.optJSONArray("linkedReferrals") ?: JSONArray()
        val offArr = obj.optJSONArray("assignableOfficers") ?: JSONArray()
        return FollowUpDetailBundle(
            record = fromFollowUpRecordJson(obj.getJSONObject("record")),
            history = List(histArr.length()) { fromHistoryEntryJson(histArr.getJSONObject(it)) },
            linkedReferrals = List(refArr.length()) { fromReferralRecordJson(refArr.getJSONObject(it)) },
            assignableOfficers = List(offArr.length()) { fromAssignableOfficerJson(offArr.getJSONObject(it)) },
        )
    }

    fun toParticipantFollowUpBundleJson(bundle: ParticipantFollowUpBundle): JSONObject = JSONObject().apply {
        put("participantId", bundle.participantId)
        put("participantCode", bundle.participantCode)
        put("participantName", bundle.participantName)
        put("participantCategory", bundle.participantCategory)
        put("participantCategoryLabel", bundle.participantCategoryLabel)
        put("followUps", JSONArray().apply { bundle.followUps.forEach { put(toFollowUpRecordJson(it)) } })
        put("referrals", JSONArray().apply { bundle.referrals.forEach { put(toReferralRecordJson(it)) } })
        put("history", JSONArray().apply { bundle.history.forEach { put(toHistoryEntryJson(it)) } })
        put("activeCount", bundle.activeCount)
        put("overdueCount", bundle.overdueCount)
    }

    fun fromParticipantFollowUpBundleJson(obj: JSONObject): ParticipantFollowUpBundle {
        val fuArr = obj.optJSONArray("followUps") ?: JSONArray()
        val refArr = obj.optJSONArray("referrals") ?: JSONArray()
        val histArr = obj.optJSONArray("history") ?: JSONArray()
        return ParticipantFollowUpBundle(
            participantId = obj.getString("participantId"),
            participantCode = obj.optString("participantCode", "-"),
            participantName = obj.optString("participantName", "Peserta"),
            participantCategory = obj.optString("participantCategory", ""),
            participantCategoryLabel = obj.optString("participantCategoryLabel", "-"),
            followUps = List(fuArr.length()) { fromFollowUpRecordJson(fuArr.getJSONObject(it)) },
            referrals = List(refArr.length()) { fromReferralRecordJson(refArr.getJSONObject(it)) },
            history = List(histArr.length()) { fromHistoryEntryJson(histArr.getJSONObject(it)) },
            activeCount = obj.optInt("activeCount", 0),
            overdueCount = obj.optInt("overdueCount", 0),
        )
    }

    fun toCreatePayloadJson(payload: FollowUpCreatePayload): JSONObject = JSONObject().apply {
        put("participantId", payload.participantId)
        put("visitId", payload.visitId)
        put("sessionId", payload.sessionId)
        put("sourceType", payload.sourceType)
        put("sourceRecordId", payload.sourceRecordId)
        put("sourceMeasurementGroupId", payload.sourceMeasurementGroupId)
        put("sourceExaminationId", payload.sourceExaminationId)
        put("sourceServiceId", payload.sourceServiceId)
        put("categoryCode", payload.categoryCode)
        put("activityType", payload.activityType)
        put("reason", payload.reason)
        put("description", payload.description)
        put("priority", payload.priority)
        put("plannedDate", payload.plannedDate)
        put("assignedToUserId", payload.assignedToUserId)
        put("notes", payload.notes)
        put("idempotencyKey", payload.idempotencyKey)
    }

    fun fromCreatePayloadJson(obj: JSONObject): FollowUpCreatePayload = FollowUpCreatePayload(
        participantId = obj.optString("participantId", ""),
        visitId = obj.optClean("visitId"),
        sessionId = obj.optClean("sessionId"),
        sourceType = obj.optString("sourceType", DatabaseConstants.FollowUpSourceType.MANUAL),
        sourceRecordId = obj.optClean("sourceRecordId"),
        sourceMeasurementGroupId = obj.optClean("sourceMeasurementGroupId"),
        sourceExaminationId = obj.optClean("sourceExaminationId"),
        sourceServiceId = obj.optClean("sourceServiceId"),
        categoryCode = obj.optString("categoryCode", ""),
        activityType = obj.optClean("activityType"),
        reason = obj.optString("reason", ""),
        description = obj.optClean("description"),
        priority = obj.optString("priority", DatabaseConstants.FollowUpPriority.NORMAL),
        plannedDate = obj.optClean("plannedDate"),
        assignedToUserId = obj.optClean("assignedToUserId"),
        notes = obj.optClean("notes"),
        idempotencyKey = obj.optClean("idempotencyKey"),
    )

    fun toEditPayloadJson(payload: FollowUpEditPayload): JSONObject = JSONObject().apply {
        put("categoryCode", payload.categoryCode)
        put("activityType", payload.activityType)
        put("reason", payload.reason)
        put("description", payload.description)
        put("priority", payload.priority)
        put("plannedDate", payload.plannedDate)
        put("notes", payload.notes)
        put("editNote", payload.editNote)
    }

    fun fromEditPayloadJson(obj: JSONObject): FollowUpEditPayload = FollowUpEditPayload(
        categoryCode = obj.optString("categoryCode", ""),
        activityType = obj.optClean("activityType"),
        reason = obj.optString("reason", ""),
        description = obj.optClean("description"),
        priority = obj.optString("priority", DatabaseConstants.FollowUpPriority.NORMAL),
        plannedDate = obj.optClean("plannedDate"),
        notes = obj.optClean("notes"),
        editNote = obj.optClean("editNote"),
    )

    fun toAssignPayloadJson(payload: FollowUpAssignPayload): JSONObject = JSONObject().apply {
        put("assignedToUserId", payload.assignedToUserId)
        put("plannedDate", payload.plannedDate)
        put("activityType", payload.activityType)
        put("notes", payload.notes)
    }

    fun fromAssignPayloadJson(obj: JSONObject): FollowUpAssignPayload = FollowUpAssignPayload(
        assignedToUserId = obj.optClean("assignedToUserId"),
        plannedDate = obj.optClean("plannedDate"),
        activityType = obj.optClean("activityType"),
        notes = obj.optClean("notes"),
    )

    fun toStatusUpdatePayloadJson(payload: FollowUpStatusUpdatePayload): JSONObject = JSONObject().apply {
        put("newStatus", payload.newStatus)
        put("notes", payload.notes)
        put("declinedReason", payload.declinedReason)
        put("executionStatus", payload.executionStatus)
        if (payload.executedAtMs != null) put("executedAtMs", payload.executedAtMs)
        put("executionNotes", payload.executionNotes)
    }

    fun fromStatusUpdatePayloadJson(obj: JSONObject): FollowUpStatusUpdatePayload = FollowUpStatusUpdatePayload(
        newStatus = obj.optString("newStatus", ""),
        notes = obj.optClean("notes"),
        declinedReason = obj.optClean("declinedReason"),
        executionStatus = obj.optClean("executionStatus"),
        executedAtMs = obj.optLongOrNull("executedAtMs"),
        executionNotes = obj.optClean("executionNotes"),
    )

    fun toCompletePayloadJson(payload: FollowUpCompletePayload): JSONObject = JSONObject().apply {
        put("completionResult", payload.completionResult)
        put("notes", payload.notes)
        if (payload.executedAtMs != null) put("executedAtMs", payload.executedAtMs)
    }

    fun fromCompletePayloadJson(obj: JSONObject): FollowUpCompletePayload = FollowUpCompletePayload(
        completionResult = obj.optString("completionResult", ""),
        notes = obj.optClean("notes"),
        executedAtMs = obj.optLongOrNull("executedAtMs"),
    )

    fun toReferralCreatePayloadJson(payload: ReferralCreatePayload): JSONObject = JSONObject().apply {
        put("participantId", payload.participantId)
        put("followUpId", payload.followUpId)
        put("visitId", payload.visitId)
        put("sessionId", payload.sessionId)
        put("sourceExaminationId", payload.sourceExaminationId)
        put("sourceServiceId", payload.sourceServiceId)
        put("referralReason", payload.referralReason)
        put("basisFindings", payload.basisFindings)
        put("destinationFacility", payload.destinationFacility)
        put("referralDate", payload.referralDate)
        put("documentNumber", payload.documentNumber)
        put("documentNotes", payload.documentNotes)
        put("idempotencyKey", payload.idempotencyKey)
    }

    fun fromReferralCreatePayloadJson(obj: JSONObject): ReferralCreatePayload = ReferralCreatePayload(
        participantId = obj.optString("participantId", ""),
        followUpId = obj.optClean("followUpId"),
        visitId = obj.optClean("visitId"),
        sessionId = obj.optClean("sessionId"),
        sourceExaminationId = obj.optClean("sourceExaminationId"),
        sourceServiceId = obj.optClean("sourceServiceId"),
        referralReason = obj.optString("referralReason", ""),
        basisFindings = obj.optClean("basisFindings"),
        destinationFacility = obj.optString("destinationFacility", ""),
        referralDate = obj.optString("referralDate", ""),
        documentNumber = obj.optClean("documentNumber"),
        documentNotes = obj.optClean("documentNotes"),
        idempotencyKey = obj.optClean("idempotencyKey"),
    )

    fun toReferralApprovePayloadJson(payload: ReferralApprovePayload): JSONObject = JSONObject().apply {
        put("approvalNote", payload.approvalNote)
        put("documentNumber", payload.documentNumber)
        put("documentNotes", payload.documentNotes)
    }

    fun fromReferralApprovePayloadJson(obj: JSONObject): ReferralApprovePayload = ReferralApprovePayload(
        approvalNote = obj.optClean("approvalNote"),
        documentNumber = obj.optClean("documentNumber"),
        documentNotes = obj.optClean("documentNotes"),
    )

    fun toReferralStatusUpdatePayloadJson(payload: ReferralStatusUpdatePayload): JSONObject = JSONObject().apply {
        put("newStatus", payload.newStatus)
        put("resultNotes", payload.resultNotes)
        put("cancellationReason", payload.cancellationReason)
        put("documentNumber", payload.documentNumber)
        put("documentNotes", payload.documentNotes)
    }

    fun fromReferralStatusUpdatePayloadJson(obj: JSONObject): ReferralStatusUpdatePayload = ReferralStatusUpdatePayload(
        newStatus = obj.optString("newStatus", ""),
        resultNotes = obj.optClean("resultNotes"),
        cancellationReason = obj.optClean("cancellationReason"),
        documentNumber = obj.optClean("documentNumber"),
        documentNotes = obj.optClean("documentNotes"),
    )
}
