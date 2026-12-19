package com.example.core.service

import com.example.core.examination.ExaminationJsonCodec
import com.example.core.measurement.MeasurementJsonCodec
import com.example.core.visit.VisitQueueJsonCodec
import com.example.data.local.common.DatabaseConstants
import org.json.JSONArray
import org.json.JSONObject

object ServiceJsonCodec {

    fun toCatalogItemJson(item: ServiceCatalogItemSummary): JSONObject = JSONObject().apply {
        put("catalogItemId", item.catalogItemId)
        put("serviceCode", item.serviceCode)
        put("serviceName", item.serviceName)
        put("categoryGroup", item.categoryGroup)
        put("categoryGroupLabel", item.categoryGroupLabel)
        put("serviceKind", item.serviceKind)
        put("serviceKindLabel", item.serviceKindLabel)
        put("description", item.description)
        put("defaultUnit", item.defaultUnit)
        put("requiresAuthorizedClinicalRole", item.requiresAuthorizedClinicalRole)
        put("sortOrder", item.sortOrder)
        put("isActive", item.isActive)
        put("createdAt", item.createdAt)
        put("updatedAt", item.updatedAt)
        put("version", item.version)
    }

    fun fromCatalogItemJson(obj: JSONObject): ServiceCatalogItemSummary = ServiceCatalogItemSummary(
        catalogItemId = obj.getString("catalogItemId"),
        serviceCode = obj.getString("serviceCode"),
        serviceName = obj.getString("serviceName"),
        categoryGroup = obj.getString("categoryGroup"),
        categoryGroupLabel = obj.optString("categoryGroupLabel", obj.getString("categoryGroup")),
        serviceKind = obj.getString("serviceKind"),
        serviceKindLabel = obj.optString("serviceKindLabel", obj.getString("serviceKind")),
        description = obj.optString("description", ""),
        defaultUnit = obj.optString("defaultUnit", "").takeIf { it.isNotEmpty() && it != "null" },
        requiresAuthorizedClinicalRole = obj.optBoolean("requiresAuthorizedClinicalRole", false),
        sortOrder = obj.optInt("sortOrder", 100),
        isActive = obj.optBoolean("isActive", true),
        createdAt = obj.optLong("createdAt", 0L),
        updatedAt = obj.optLong("updatedAt", 0L),
        version = obj.optLong("version", 1L),
    )

    fun toCatalogUpsertJson(payload: CatalogUpsertPayload): JSONObject = JSONObject().apply {
        put("serviceCode", payload.serviceCode)
        put("serviceName", payload.serviceName)
        put("categoryGroup", payload.categoryGroup)
        put("serviceKind", payload.serviceKind)
        put("description", payload.description)
        put("defaultUnit", payload.defaultUnit)
        put("requiresAuthorizedClinicalRole", payload.requiresAuthorizedClinicalRole)
        put("sortOrder", payload.sortOrder)
        put("isActive", payload.isActive)
    }

    fun fromCatalogUpsertJson(obj: JSONObject): CatalogUpsertPayload = CatalogUpsertPayload(
        serviceCode = obj.optString("serviceCode", ""),
        serviceName = obj.optString("serviceName", ""),
        categoryGroup = obj.optString("categoryGroup", DatabaseConstants.SessionCategoryScope.BAYI_BALITA),
        serviceKind = obj.optString("serviceKind", DatabaseConstants.ServiceCatalogKind.LAYANAN),
        description = obj.optString("description", ""),
        defaultUnit = obj.optString("defaultUnit", "").takeIf { it.isNotEmpty() && it != "null" },
        requiresAuthorizedClinicalRole = obj.optBoolean("requiresAuthorizedClinicalRole", false),
        sortOrder = obj.optInt("sortOrder", 100),
        isActive = obj.optBoolean("isActive", true),
    )

    fun toInputPayloadJson(payload: ServiceInputPayload): JSONObject = JSONObject().apply {
        put("catalogItemId", payload.catalogItemId)
        put("serviceCode", payload.serviceCode)
        put("serviceType", payload.serviceType)
        put("serviceName", payload.serviceName)
        put("serviceDescription", payload.serviceDescription)
        put("recordingKind", payload.recordingKind)
        put("serviceStatus", payload.serviceStatus)
        if (payload.providedAtMs != null) put("providedAtMs", payload.providedAtMs)
        put("notes", payload.notes)
        put("notProvidedReason", payload.notProvidedReason)
        put("deferralReason", payload.deferralReason)
        put("educationTopic", payload.educationTopic)
        put("productName", payload.productName)
        if (payload.productQuantity != null) put("productQuantity", payload.productQuantity)
        put("productUnit", payload.productUnit)
        if (payload.productGivenAtMs != null) put("productGivenAtMs", payload.productGivenAtMs)
        put("followUpReason", payload.followUpReason)
        put("followUpType", payload.followUpType)
        put("followUpPlannedDate", payload.followUpPlannedDate)
        put("followUpStatus", payload.followUpStatus)
        put("followUpNotes", payload.followUpNotes)
        put("idempotencyKey", payload.idempotencyKey)
        put(
            "extraDetails",
            JSONArray().apply {
                payload.extraDetails.forEach { d ->
                    put(
                        JSONObject().apply {
                            put("key", d.key)
                            put("value", d.value)
                            put("unit", d.unit)
                        },
                    )
                }
            },
        )
    }

    fun fromInputPayloadJson(obj: JSONObject): ServiceInputPayload {
        val extras = mutableListOf<ServiceDetailAttribute>()
        val extraArr = obj.optJSONArray("extraDetails")
        if (extraArr != null) {
            for (i in 0 until extraArr.length()) {
                val item = extraArr.getJSONObject(i)
                extras += ServiceDetailAttribute(
                    key = item.getString("key"),
                    value = item.getString("value"),
                    unit = item.optString("unit", "").takeIf { it.isNotEmpty() && it != "null" },
                )
            }
        }
        fun optClean(key: String): String? =
            obj.optString(key, "").takeIf { it.isNotEmpty() && it != "null" }

        return ServiceInputPayload(
            catalogItemId = optClean("catalogItemId"),
            serviceCode = optClean("serviceCode"),
            serviceType = optClean("serviceType"),
            serviceName = obj.optString("serviceName", ""),
            serviceDescription = optClean("serviceDescription"),
            recordingKind = obj.optString("recordingKind", DatabaseConstants.ServiceRecordingKind.SERVICE_GIVEN),
            serviceStatus = optClean("serviceStatus"),
            providedAtMs = if (obj.has("providedAtMs") && !obj.isNull("providedAtMs")) obj.getLong("providedAtMs") else null,
            notes = optClean("notes"),
            notProvidedReason = optClean("notProvidedReason"),
            deferralReason = optClean("deferralReason"),
            educationTopic = optClean("educationTopic"),
            productName = optClean("productName"),
            productQuantity = if (obj.has("productQuantity") && !obj.isNull("productQuantity")) obj.getDouble("productQuantity") else null,
            productUnit = optClean("productUnit"),
            productGivenAtMs = if (obj.has("productGivenAtMs") && !obj.isNull("productGivenAtMs")) obj.getLong("productGivenAtMs") else null,
            followUpReason = optClean("followUpReason"),
            followUpType = optClean("followUpType"),
            followUpPlannedDate = optClean("followUpPlannedDate"),
            followUpStatus = optClean("followUpStatus"),
            followUpNotes = optClean("followUpNotes"),
            extraDetails = extras,
            idempotencyKey = optClean("idempotencyKey"),
        )
    }

    fun toCorrectionHistoryJsonArray(items: List<ServiceCorrectionHistoryEntry>): JSONArray = JSONArray().apply {
        items.forEach { entry ->
            put(
                JSONObject().apply {
                    put("correctedAt", entry.correctedAt)
                    put("correctedByUserId", entry.correctedByUserId)
                    put("correctedByName", entry.correctedByName)
                    put("deviceId", entry.deviceId)
                    put("reason", entry.reason)
                    put("summary", entry.summary)
                },
            )
        }
    }

    fun fromCorrectionHistoryJsonArray(arr: JSONArray?): List<ServiceCorrectionHistoryEntry> {
        if (arr == null) return emptyList()
        val list = mutableListOf<ServiceCorrectionHistoryEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            list += ServiceCorrectionHistoryEntry(
                correctedAt = obj.optLong("correctedAt", 0L),
                correctedByUserId = obj.optString("correctedByUserId", ""),
                correctedByName = obj.optString("correctedByName", ""),
                deviceId = obj.optString("deviceId", "").takeIf { it.isNotEmpty() && it != "null" },
                reason = obj.optString("reason", ""),
                summary = obj.optString("summary", ""),
            )
        }
        return list
    }

    fun toServiceRecordJson(rec: ServiceRecordSummary): JSONObject = JSONObject().apply {
        put("serviceId", rec.serviceId)
        put("visitId", rec.visitId)
        put("sessionId", rec.sessionId)
        put("sessionCode", rec.sessionCode)
        put("sessionTitle", rec.sessionTitle)
        put("sessionDate", rec.sessionDate)
        put("participantId", rec.participantId)
        put("participantCode", rec.participantCode)
        put("participantName", rec.participantName)
        put("categoryAtService", rec.categoryAtService)
        put("categoryLabel", rec.categoryLabel)
        put("categoryGroup", rec.categoryGroup.name)
        put("catalogItemId", rec.catalogItemId)
        put("serviceCode", rec.serviceCode)
        put("serviceType", rec.serviceType)
        put("serviceName", rec.serviceName)
        put("serviceDescription", rec.serviceDescription)
        put("recordingKind", rec.recordingKind)
        put("recordingKindLabel", rec.recordingKindLabel)
        put("serviceStatus", rec.serviceStatus)
        put("serviceStatusLabel", rec.serviceStatusLabel)
        put("providedAt", rec.providedAt)
        put("providedByUserId", rec.providedByUserId)
        put("providedByName", rec.providedByName)
        put("deviceId", rec.deviceId)
        put("deviceName", rec.deviceName)
        put("notes", rec.notes)
        put("notProvidedReason", rec.notProvidedReason)
        put("deferralReason", rec.deferralReason)
        put("productName", rec.productName)
        if (rec.productQuantity != null) put("productQuantity", rec.productQuantity)
        put("productUnit", rec.productUnit)
        if (rec.productGivenAt != null) put("productGivenAt", rec.productGivenAt)
        put("followUpReason", rec.followUpReason)
        put("followUpType", rec.followUpType)
        put("followUpSuggestedByUserId", rec.followUpSuggestedByUserId)
        put("followUpSuggestedByName", rec.followUpSuggestedByName)
        put("followUpPlannedDate", rec.followUpPlannedDate)
        put("followUpStatus", rec.followUpStatus)
        put("followUpStatusLabel", rec.followUpStatusLabel)
        put("followUpNotes", rec.followUpNotes)
        if (rec.completedAt != null) put("completedAt", rec.completedAt)
        put("completedByUserId", rec.completedByUserId)
        put("completedByName", rec.completedByName)
        put("recordStatus", rec.recordStatus)
        put("recordStatusLabel", rec.recordStatusLabel)
        put("version", rec.version)
        put("correctionReason", rec.correctionReason)
        if (rec.correctedAt != null) put("correctedAt", rec.correctedAt)
        put("correctedByName", rec.correctedByName)
        put("correctionHistory", toCorrectionHistoryJsonArray(rec.correctionHistory))
        put(
            "details",
            JSONArray().apply {
                rec.details.forEach { d ->
                    put(
                        JSONObject().apply {
                            put("key", d.key)
                            put("value", d.value)
                            put("unit", d.unit)
                        },
                    )
                }
            },
        )
        put("idempotencyKey", rec.idempotencyKey)
        put("primarySummaryLine", rec.primarySummaryLine)
    }

    fun fromServiceRecordJson(obj: JSONObject): ServiceRecordSummary {
        fun optClean(key: String): String? =
            obj.optString(key, "").takeIf { it.isNotEmpty() && it != "null" }

        val detailsArr = obj.optJSONArray("details")
        val details = mutableListOf<ServiceDetailAttribute>()
        if (detailsArr != null) {
            for (i in 0 until detailsArr.length()) {
                val item = detailsArr.getJSONObject(i)
                details += ServiceDetailAttribute(
                    key = item.getString("key"),
                    value = item.getString("value"),
                    unit = item.optString("unit", "").takeIf { it.isNotEmpty() && it != "null" },
                )
            }
        }
        return ServiceRecordSummary(
            serviceId = obj.getString("serviceId"),
            visitId = obj.getString("visitId"),
            sessionId = obj.optString("sessionId", ""),
            sessionCode = obj.optString("sessionCode", "-"),
            sessionTitle = obj.optString("sessionTitle", "Sesi Posyandu"),
            sessionDate = obj.optString("sessionDate", ""),
            participantId = obj.getString("participantId"),
            participantCode = obj.optString("participantCode", "-"),
            participantName = obj.optString("participantName", "Peserta"),
            categoryAtService = obj.optString("categoryAtService", "BALITA"),
            categoryLabel = obj.optString("categoryLabel", "Balita"),
            categoryGroup = ServiceCategoryGroup.valueOf(obj.getString("categoryGroup")),
            catalogItemId = optClean("catalogItemId"),
            serviceCode = obj.optString("serviceCode", obj.getString("serviceType")),
            serviceType = obj.getString("serviceType"),
            serviceName = obj.optString("serviceName", obj.getString("serviceType")),
            serviceDescription = optClean("serviceDescription"),
            recordingKind = obj.optString("recordingKind", DatabaseConstants.ServiceRecordingKind.SERVICE_GIVEN),
            recordingKindLabel = obj.optString("recordingKindLabel", ""),
            serviceStatus = obj.getString("serviceStatus"),
            serviceStatusLabel = obj.optString("serviceStatusLabel", obj.getString("serviceStatus")),
            providedAt = obj.getLong("providedAt"),
            providedByUserId = optClean("providedByUserId"),
            providedByName = optClean("providedByName"),
            deviceId = optClean("deviceId"),
            deviceName = optClean("deviceName"),
            notes = optClean("notes"),
            notProvidedReason = optClean("notProvidedReason"),
            deferralReason = optClean("deferralReason"),
            productName = optClean("productName"),
            productQuantity = if (obj.has("productQuantity") && !obj.isNull("productQuantity")) obj.getDouble("productQuantity") else null,
            productUnit = optClean("productUnit"),
            productGivenAt = if (obj.has("productGivenAt") && !obj.isNull("productGivenAt")) obj.getLong("productGivenAt") else null,
            followUpReason = optClean("followUpReason"),
            followUpType = optClean("followUpType"),
            followUpSuggestedByUserId = optClean("followUpSuggestedByUserId"),
            followUpSuggestedByName = optClean("followUpSuggestedByName"),
            followUpPlannedDate = optClean("followUpPlannedDate"),
            followUpStatus = optClean("followUpStatus"),
            followUpStatusLabel = optClean("followUpStatusLabel"),
            followUpNotes = optClean("followUpNotes"),
            completedAt = if (obj.has("completedAt") && !obj.isNull("completedAt")) obj.getLong("completedAt") else null,
            completedByUserId = optClean("completedByUserId"),
            completedByName = optClean("completedByName"),
            recordStatus = obj.optString("recordStatus", DatabaseConstants.ServiceRecordStatus.ACTIVE),
            recordStatusLabel = obj.optString("recordStatusLabel", "Tercatat"),
            version = obj.optLong("version", 1L),
            correctionReason = optClean("correctionReason"),
            correctedAt = if (obj.has("correctedAt") && !obj.isNull("correctedAt")) obj.getLong("correctedAt") else null,
            correctedByName = optClean("correctedByName"),
            correctionHistory = fromCorrectionHistoryJsonArray(obj.optJSONArray("correctionHistory")),
            details = details,
            idempotencyKey = optClean("idempotencyKey"),
            primarySummaryLine = obj.optString("primarySummaryLine", ""),
        )
    }

    fun toExaminationRefJson(ref: ServiceExaminationReferenceSummary): JSONObject = JSONObject().apply {
        put("examinationId", ref.examinationId)
        put("workflowStatus", ref.workflowStatus)
        put("workflowStatusLabel", ref.workflowStatusLabel)
        put("complaintStatus", ref.complaintStatus)
        put("complaintStatusLabel", ref.complaintStatusLabel)
        put("complaintText", ref.complaintText)
        put("summaryNote", ref.summaryNote)
        put("clinicalFinding", ref.clinicalFinding)
        put("followUpStatus", ref.followUpStatus)
        put("followUpPlan", ref.followUpPlan)
        put("referralStatus", ref.referralStatus)
        put("referralDestination", ref.referralDestination)
        put("needsAttentionFlag", ref.needsAttentionFlag)
        put("dangerSignLabels", JSONArray(ref.dangerSignLabels))
        put("examinedAt", ref.examinedAt)
    }

    fun fromExaminationRefJson(obj: JSONObject): ServiceExaminationReferenceSummary {
        fun optClean(key: String): String? =
            obj.optString(key, "").takeIf { it.isNotEmpty() && it != "null" }

        val dsArr = obj.optJSONArray("dangerSignLabels")
        val dsList = mutableListOf<String>()
        if (dsArr != null) {
            for (i in 0 until dsArr.length()) {
                dsList += dsArr.getString(i)
            }
        }
        return ServiceExaminationReferenceSummary(
            examinationId = obj.getString("examinationId"),
            workflowStatus = obj.getString("workflowStatus"),
            workflowStatusLabel = obj.optString("workflowStatusLabel", obj.getString("workflowStatus")),
            complaintStatus = obj.optString("complaintStatus", DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED),
            complaintStatusLabel = obj.optString("complaintStatusLabel", ""),
            complaintText = optClean("complaintText"),
            summaryNote = optClean("summaryNote"),
            clinicalFinding = optClean("clinicalFinding"),
            followUpStatus = optClean("followUpStatus"),
            followUpPlan = optClean("followUpPlan"),
            referralStatus = obj.optString("referralStatus", DatabaseConstants.ReferralStatus.NONE),
            referralDestination = optClean("referralDestination"),
            needsAttentionFlag = obj.optBoolean("needsAttentionFlag", false),
            dangerSignLabels = dsList,
            examinedAt = obj.optLong("examinedAt", 0L),
        )
    }

    fun toFormContextJson(ctx: ServiceFormContext): JSONObject = JSONObject().apply {
        put("visitId", ctx.visitId)
        put("sessionId", ctx.sessionId)
        put("sessionCode", ctx.sessionCode)
        put("sessionTitle", ctx.sessionTitle)
        put("sessionStatus", ctx.sessionStatus)
        put("participantId", ctx.participantId)
        put("participantCode", ctx.participantCode)
        put("participantName", ctx.participantName)
        put("gender", ctx.gender)
        put("birthDate", ctx.birthDate)
        put("categoryAtVisit", ctx.categoryAtVisit)
        put("categoryLabel", ctx.categoryLabel)
        put("categoryGroup", ctx.categoryGroup.name)
        put("ageDisplayText", ctx.ageDisplayText)
        if (ctx.measurementReference != null) {
            put("measurementReference", MeasurementJsonCodec.toRecordSummaryJson(ctx.measurementReference))
        }
        if (ctx.examinationReference != null) {
            put("examinationReference", toExaminationRefJson(ctx.examinationReference))
        }
        put("currentStage", ctx.currentStage)
        put("visitStatus", ctx.visitStatus)
        put("examinationCompleted", ctx.examinationCompleted)
        put("actorUserId", ctx.actorUserId)
        put("actorName", ctx.actorName)
        put("actorRoleCode", ctx.actorRoleCode)
        if (ctx.activeLease != null) {
            put("activeLease", VisitQueueJsonCodec.toLeaseJson(ctx.activeLease))
        }
        put("isLeaseOwnedByActor", ctx.isLeaseOwnedByActor)
        put("canView", ctx.canView)
        put("canCreate", ctx.canCreate)
        put("canEdit", ctx.canEdit)
        put("canComplete", ctx.canComplete)
        put("canRecordProduct", ctx.canRecordProduct)
        put("canRecordFollowUp", ctx.canRecordFollowUp)
        put("canManageCatalog", ctx.canManageCatalog)
        put("hasClinicalProductAuthority", ctx.hasClinicalProductAuthority)
        put(
            "catalogItems",
            JSONArray().apply { ctx.catalogItems.forEach { put(toCatalogItemJson(it)) } },
        )
        put(
            "existingServices",
            JSONArray().apply { ctx.existingServices.forEach { put(toServiceRecordJson(it)) } },
        )
        put("hostCurrentTimeMs", ctx.hostCurrentTimeMs)
    }

    fun fromFormContextJson(obj: JSONObject): ServiceFormContext {
        fun optClean(key: String): String? =
            obj.optString(key, "").takeIf { it.isNotEmpty() && it != "null" }

        val catalogArr = obj.optJSONArray("catalogItems")
        val catalogItems = mutableListOf<ServiceCatalogItemSummary>()
        if (catalogArr != null) {
            for (i in 0 until catalogArr.length()) {
                catalogItems += fromCatalogItemJson(catalogArr.getJSONObject(i))
            }
        }
        val existingArr = obj.optJSONArray("existingServices")
        val existingServices = mutableListOf<ServiceRecordSummary>()
        if (existingArr != null) {
            for (i in 0 until existingArr.length()) {
                existingServices += fromServiceRecordJson(existingArr.getJSONObject(i))
            }
        }
        return ServiceFormContext(
            visitId = obj.getString("visitId"),
            sessionId = obj.getString("sessionId"),
            sessionCode = obj.getString("sessionCode"),
            sessionTitle = obj.getString("sessionTitle"),
            sessionStatus = obj.getString("sessionStatus"),
            participantId = obj.getString("participantId"),
            participantCode = obj.getString("participantCode"),
            participantName = obj.getString("participantName"),
            gender = obj.getString("gender"),
            birthDate = obj.getString("birthDate"),
            categoryAtVisit = obj.getString("categoryAtVisit"),
            categoryLabel = obj.getString("categoryLabel"),
            categoryGroup = ServiceCategoryGroup.valueOf(obj.getString("categoryGroup")),
            ageDisplayText = optClean("ageDisplayText"),
            measurementReference = obj.optJSONObject("measurementReference")?.let {
                MeasurementJsonCodec.fromRecordSummaryJson(it)
            },
            examinationReference = obj.optJSONObject("examinationReference")?.let {
                fromExaminationRefJson(it)
            },
            currentStage = obj.getString("currentStage"),
            visitStatus = obj.getString("visitStatus"),
            examinationCompleted = obj.optBoolean("examinationCompleted", false),
            actorUserId = obj.getString("actorUserId"),
            actorName = obj.getString("actorName"),
            actorRoleCode = obj.getString("actorRoleCode"),
            activeLease = obj.optJSONObject("activeLease")?.let { VisitQueueJsonCodec.fromLeaseJson(it) },
            isLeaseOwnedByActor = obj.optBoolean("isLeaseOwnedByActor", false),
            canView = obj.optBoolean("canView", false),
            canCreate = obj.optBoolean("canCreate", false),
            canEdit = obj.optBoolean("canEdit", false),
            canComplete = obj.optBoolean("canComplete", false),
            canRecordProduct = obj.optBoolean("canRecordProduct", false),
            canRecordFollowUp = obj.optBoolean("canRecordFollowUp", false),
            canManageCatalog = obj.optBoolean("canManageCatalog", false),
            hasClinicalProductAuthority = obj.optBoolean("hasClinicalProductAuthority", false),
            catalogItems = catalogItems,
            existingServices = existingServices,
            hostCurrentTimeMs = obj.optLong("hostCurrentTimeMs", 0L),
        )
    }

    fun toParticipantHistoryJson(bundle: ParticipantServiceHistoryBundle): JSONObject = JSONObject().apply {
        put("participantId", bundle.participantId)
        put("participantCode", bundle.participantCode)
        put("participantName", bundle.participantName)
        put("currentCategory", bundle.currentCategory)
        put("currentCategoryLabel", bundle.currentCategoryLabel)
        put("gender", bundle.gender)
        put("birthDate", bundle.birthDate)
        put("records", JSONArray().apply { bundle.records.forEach { put(toServiceRecordJson(it)) } })
    }

    fun fromParticipantHistoryJson(obj: JSONObject): ParticipantServiceHistoryBundle {
        val arr = obj.optJSONArray("records")
        val records = mutableListOf<ServiceRecordSummary>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                records += fromServiceRecordJson(arr.getJSONObject(i))
            }
        }
        return ParticipantServiceHistoryBundle(
            participantId = obj.getString("participantId"),
            participantCode = obj.getString("participantCode"),
            participantName = obj.getString("participantName"),
            currentCategory = obj.getString("currentCategory"),
            currentCategoryLabel = obj.getString("currentCategoryLabel"),
            gender = obj.getString("gender"),
            birthDate = obj.getString("birthDate"),
            records = records,
        )
    }

    fun toSessionSummaryJson(summary: SessionServiceSummaryBundle): JSONObject = JSONObject().apply {
        put("sessionId", summary.sessionId)
        put("sessionCode", summary.sessionCode)
        put("sessionTitle", summary.sessionTitle)
        put("sessionDate", summary.sessionDate)
        put("sessionStatus", summary.sessionStatus)
        put("totalServiceRecords", summary.totalServiceRecords)
        put("uniqueParticipantsServed", summary.uniqueParticipantsServed)
        put("completedVisitsCount", summary.completedVisitsCount)
        put("productAidCount", summary.productAidCount)
        put("educationCounselingCount", summary.educationCounselingCount)
        put("notProvidedCount", summary.notProvidedCount)
        put("deferredCount", summary.deferredCount)
        put("followUpCount", summary.followUpCount)
        put(
            "byCategory",
            JSONArray().apply {
                summary.byCategory.forEach { c ->
                    put(
                        JSONObject().apply {
                            put("categoryGroup", c.categoryGroup)
                            put("categoryLabel", c.categoryLabel)
                            put("total", c.total)
                        },
                    )
                }
            },
        )
        put(
            "byStatus",
            JSONArray().apply {
                summary.byStatus.forEach { s ->
                    put(
                        JSONObject().apply {
                            put("serviceStatus", s.serviceStatus)
                            put("statusLabel", s.statusLabel)
                            put("total", s.total)
                        },
                    )
                }
            },
        )
        put("records", JSONArray().apply { summary.records.forEach { put(toServiceRecordJson(it)) } })
    }

    fun fromSessionSummaryJson(obj: JSONObject): SessionServiceSummaryBundle {
        val byCat = mutableListOf<SessionServiceCategoryCount>()
        obj.optJSONArray("byCategory")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                byCat += SessionServiceCategoryCount(
                    categoryGroup = c.getString("categoryGroup"),
                    categoryLabel = c.getString("categoryLabel"),
                    total = c.getInt("total"),
                )
            }
        }
        val byStatus = mutableListOf<SessionServiceStatusCount>()
        obj.optJSONArray("byStatus")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.getJSONObject(i)
                byStatus += SessionServiceStatusCount(
                    serviceStatus = s.getString("serviceStatus"),
                    statusLabel = s.getString("statusLabel"),
                    total = s.getInt("total"),
                )
            }
        }
        val records = mutableListOf<ServiceRecordSummary>()
        obj.optJSONArray("records")?.let { arr ->
            for (i in 0 until arr.length()) {
                records += fromServiceRecordJson(arr.getJSONObject(i))
            }
        }
        return SessionServiceSummaryBundle(
            sessionId = obj.getString("sessionId"),
            sessionCode = obj.getString("sessionCode"),
            sessionTitle = obj.getString("sessionTitle"),
            sessionDate = obj.getString("sessionDate"),
            sessionStatus = obj.getString("sessionStatus"),
            totalServiceRecords = obj.optInt("totalServiceRecords", 0),
            uniqueParticipantsServed = obj.optInt("uniqueParticipantsServed", 0),
            completedVisitsCount = obj.optInt("completedVisitsCount", 0),
            productAidCount = obj.optInt("productAidCount", 0),
            educationCounselingCount = obj.optInt("educationCounselingCount", 0),
            notProvidedCount = obj.optInt("notProvidedCount", 0),
            deferredCount = obj.optInt("deferredCount", 0),
            followUpCount = obj.optInt("followUpCount", 0),
            byCategory = byCat,
            byStatus = byStatus,
            records = records,
        )
    }

    fun toSaveOutcomeJson(outcome: SaveServiceOutcome): JSONObject = JSONObject().apply {
        put("record", toServiceRecordJson(outcome.record))
        put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(outcome.visitDetail))
    }

    fun fromSaveOutcomeJson(obj: JSONObject): SaveServiceOutcome = SaveServiceOutcome(
        record = fromServiceRecordJson(obj.getJSONObject("record")),
        visitDetail = VisitQueueJsonCodec.fromVisitDetailJson(obj.getJSONObject("visitDetail")),
    )

    // Keep ExaminationJsonCodec import clean in case helper needed in future
    @Suppress("unused")
    private val unusedRef = ExaminationJsonCodec::class
}
