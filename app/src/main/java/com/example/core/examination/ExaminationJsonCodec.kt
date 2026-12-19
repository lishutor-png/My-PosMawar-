package com.example.core.examination

import com.example.core.measurement.MeasurementJsonCodec
import com.example.core.visit.VisitQueueJsonCodec
import com.example.data.local.common.DatabaseConstants
import org.json.JSONArray
import org.json.JSONObject

/**
 * Codec JSON bersama untuk DTO Pemeriksaan Kesehatan Tahap 7B-3 antara server HTTPS Host dan Client.
 * Tidak pernah menyertakan NIK peserta pada payload jaringan.
 */
object ExaminationJsonCodec {

    fun toCategorySpecificJson(details: CategorySpecificExamDetails): JSONObject {
        return JSONObject().apply {
            put(
                "bayiBalita",
                details.bayiBalita?.let { b ->
                    JSONObject().apply {
                        put("appetiteStatus", b.appetiteStatus ?: JSONObject.NULL)
                        put("activityStatus", b.activityStatus ?: JSONObject.NULL)
                        put("developmentObservation", b.developmentObservation ?: JSONObject.NULL)
                        put("additionalObservation", b.additionalObservation ?: JSONObject.NULL)
                    }
                } ?: JSONObject.NULL,
            )
            put(
                "ibuHamil",
                details.ibuHamil?.let { h ->
                    JSONObject().apply {
                        put("pregnancyComplaintSummary", h.pregnancyComplaintSummary ?: JSONObject.NULL)
                        put("fetalMovementNote", h.fetalMovementNote ?: JSONObject.NULL)
                        put("maternalPregnancyNote", h.maternalPregnancyNote ?: JSONObject.NULL)
                        put("nutritionSupportNote", h.nutritionSupportNote ?: JSONObject.NULL)
                    }
                } ?: JSONObject.NULL,
            )
            put(
                "ibuNifas",
                details.ibuNifas?.let { n ->
                    JSONObject().apply {
                        put("postpartumRecoveryStatus", n.postpartumRecoveryStatus ?: JSONObject.NULL)
                        put("breastfeedingStatus", n.breastfeedingStatus ?: JSONObject.NULL)
                        put("postpartumComplaint", n.postpartumComplaint ?: JSONObject.NULL)
                        put("lactationObservation", n.lactationObservation ?: JSONObject.NULL)
                    }
                } ?: JSONObject.NULL,
            )
            put(
                "lansia",
                details.lansia?.let { l ->
                    JSONObject().apply {
                        put("dailyActivityStatus", l.dailyActivityStatus ?: JSONObject.NULL)
                        put("mobilityObservation", l.mobilityObservation ?: JSONObject.NULL)
                        put("chronicComplaintNote", l.chronicComplaintNote ?: JSONObject.NULL)
                        put("elderlySupportNote", l.elderlySupportNote ?: JSONObject.NULL)
                    }
                } ?: JSONObject.NULL,
            )
        }
    }

    fun fromCategorySpecificJson(obj: JSONObject?): CategorySpecificExamDetails {
        if (obj == null) return CategorySpecificExamDetails()
        val b = obj.optJSONObject("bayiBalita")?.let {
            BayiBalitaExamDetails(
                appetiteStatus = it.optNullableString("appetiteStatus"),
                activityStatus = it.optNullableString("activityStatus"),
                developmentObservation = it.optNullableString("developmentObservation"),
                additionalObservation = it.optNullableString("additionalObservation"),
            )
        }
        val h = obj.optJSONObject("ibuHamil")?.let {
            IbuHamilExamDetails(
                pregnancyComplaintSummary = it.optNullableString("pregnancyComplaintSummary"),
                fetalMovementNote = it.optNullableString("fetalMovementNote"),
                maternalPregnancyNote = it.optNullableString("maternalPregnancyNote"),
                nutritionSupportNote = it.optNullableString("nutritionSupportNote"),
            )
        }
        val n = obj.optJSONObject("ibuNifas")?.let {
            IbuNifasExamDetails(
                postpartumRecoveryStatus = it.optNullableString("postpartumRecoveryStatus"),
                breastfeedingStatus = it.optNullableString("breastfeedingStatus"),
                postpartumComplaint = it.optNullableString("postpartumComplaint"),
                lactationObservation = it.optNullableString("lactationObservation"),
            )
        }
        val l = obj.optJSONObject("lansia")?.let {
            LansiaExamDetails(
                dailyActivityStatus = it.optNullableString("dailyActivityStatus"),
                mobilityObservation = it.optNullableString("mobilityObservation"),
                chronicComplaintNote = it.optNullableString("chronicComplaintNote"),
                elderlySupportNote = it.optNullableString("elderlySupportNote"),
            )
        }
        return CategorySpecificExamDetails(
            bayiBalita = b,
            ibuHamil = h,
            ibuNifas = n,
            lansia = l,
        )
    }

    fun toCatalogEntryJson(entry: DangerSignCatalogEntry): JSONObject {
        return JSONObject().apply {
            put("code", entry.code)
            put("formGroup", entry.formGroup.name)
            put("label", entry.label)
            put("description", entry.description)
            put("sourceName", entry.sourceName)
            put("guidelineVersion", entry.guidelineVersion)
            put("effectiveDate", entry.effectiveDate)
            put("isVerifiedOfficialSource", entry.isVerifiedOfficialSource)
        }
    }

    fun fromCatalogEntryJson(obj: JSONObject): DangerSignCatalogEntry {
        return DangerSignCatalogEntry(
            code = obj.optString("code", ""),
            formGroup = runCatching { ExaminationFormGroup.valueOf(obj.optString("formGroup", "BAYI_BALITA")) }
                .getOrElse { ExaminationFormGroup.BAYI_BALITA },
            label = obj.optString("label", ""),
            description = obj.optString("description", ""),
            sourceName = obj.optString("sourceName", ""),
            guidelineVersion = obj.optString("guidelineVersion", ""),
            effectiveDate = obj.optString("effectiveDate", ""),
            isVerifiedOfficialSource = obj.optBoolean("isVerifiedOfficialSource", false),
        )
    }

    fun toRecordedDangerSignsJsonArray(items: List<RecordedDangerSign>): JSONArray {
        return JSONArray().apply {
            items.forEach { d ->
                put(
                    JSONObject().apply {
                        put("code", d.code)
                        put("label", d.label)
                        put("formGroup", d.formGroup.name)
                        put("sourceName", d.sourceName)
                        put("guidelineVersion", d.guidelineVersion)
                        put("effectiveDate", d.effectiveDate)
                        put("verifiedOfficialSource", d.verifiedOfficialSource)
                        put("recordedByUserId", d.recordedByUserId)
                        put("recordedByName", d.recordedByName)
                        put("recordedByRoleType", d.recordedByRoleType)
                        put("recordedAt", d.recordedAt)
                    },
                )
            }
        }
    }

    fun fromRecordedDangerSignsJsonArray(arr: JSONArray?): List<RecordedDangerSign> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    RecordedDangerSign(
                        code = obj.optString("code", ""),
                        label = obj.optString("label", ""),
                        formGroup = runCatching { ExaminationFormGroup.valueOf(obj.optString("formGroup", "BAYI_BALITA")) }
                            .getOrElse { ExaminationFormGroup.BAYI_BALITA },
                        sourceName = obj.optString("sourceName", ""),
                        guidelineVersion = obj.optString("guidelineVersion", ""),
                        effectiveDate = obj.optString("effectiveDate", ""),
                        verifiedOfficialSource = obj.optBoolean("verifiedOfficialSource", false),
                        recordedByUserId = obj.optString("recordedByUserId", ""),
                        recordedByName = obj.optString("recordedByName", ""),
                        recordedByRoleType = obj.optString("recordedByRoleType", ExaminationValidationEngine.ROLE_TYPE_KADER),
                        recordedAt = obj.optLong("recordedAt", 0L),
                    ),
                )
            }
        }
    }

    fun toCorrectionHistoryJsonArray(entries: List<CorrectionHistoryEntry>): JSONArray {
        return JSONArray().apply {
            entries.forEach { c ->
                put(
                    JSONObject().apply {
                        put("correctedAt", c.correctedAt)
                        put("correctedByUserId", c.correctedByUserId)
                        put("correctedByName", c.correctedByName)
                        put("deviceId", c.deviceId ?: JSONObject.NULL)
                        put("reason", c.reason)
                        put("summary", c.summary)
                    },
                )
            }
        }
    }

    fun fromCorrectionHistoryJsonArray(arr: JSONArray?): List<CorrectionHistoryEntry> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    CorrectionHistoryEntry(
                        correctedAt = obj.optLong("correctedAt", 0L),
                        correctedByUserId = obj.optString("correctedByUserId", ""),
                        correctedByName = obj.optString("correctedByName", ""),
                        deviceId = obj.optNullableString("deviceId"),
                        reason = obj.optString("reason", ""),
                        summary = obj.optString("summary", ""),
                    ),
                )
            }
        }
    }

    fun toInputPayloadJson(
        payload: ExaminationInputPayload,
        participantId: String? = null,
        sessionId: String? = null,
        correctionReason: String? = null,
    ): JSONObject {
        return JSONObject().apply {
            if (!participantId.isNullOrBlank()) put("participantId", participantId)
            if (!sessionId.isNullOrBlank()) put("sessionId", sessionId)
            if (!correctionReason.isNullOrBlank()) put("correctionReason", correctionReason)
            put("complaintStatus", payload.complaintStatus)
            put("complaintText", payload.complaintText ?: JSONObject.NULL)
            put("generalCondition", payload.generalCondition ?: JSONObject.NULL)
            put("visibleObservationNote", payload.visibleObservationNote ?: JSONObject.NULL)
            put("kaderAdminNote", payload.kaderAdminNote ?: JSONObject.NULL)
            put("summaryNote", payload.summaryNote ?: JSONObject.NULL)
            put("categorySpecific", toCategorySpecificJson(payload.categorySpecific))
            put("clinicalFinding", payload.clinicalFinding ?: JSONObject.NULL)
            put("professionalAssessment", payload.professionalAssessment ?: JSONObject.NULL)
            put("followUpStatus", payload.followUpStatus ?: JSONObject.NULL)
            put("followUpPlan", payload.followUpPlan ?: JSONObject.NULL)
            put("needsAttentionFlag", payload.needsAttentionFlag)
            put("workflowStatus", payload.workflowStatus ?: JSONObject.NULL)
            put(
                "selectedDangerSigns",
                JSONArray().apply {
                    payload.selectedDangerSigns.forEach { sel ->
                        put(
                            JSONObject().apply {
                                put("code", sel.code)
                                put("recordedByRoleType", sel.recordedByRoleType ?: JSONObject.NULL)
                            },
                        )
                    }
                },
            )
            put("referralRequested", payload.referralRequested)
            put("referralReason", payload.referralReason ?: JSONObject.NULL)
            put("referralDestination", payload.referralDestination ?: JSONObject.NULL)
        }
    }

    fun fromInputPayloadJson(obj: JSONObject): ExaminationInputPayload {
        val dangerArr = obj.optJSONArray("selectedDangerSigns") ?: JSONArray()
        val selected = buildList {
            for (i in 0 until dangerArr.length()) {
                val item = dangerArr.optJSONObject(i) ?: continue
                add(
                    SelectedDangerSignInput(
                        code = item.optString("code", ""),
                        recordedByRoleType = item.optNullableString("recordedByRoleType"),
                    ),
                )
            }
        }
        return ExaminationInputPayload(
            complaintStatus = obj.optString("complaintStatus", DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED),
            complaintText = obj.optNullableString("complaintText"),
            generalCondition = obj.optNullableString("generalCondition"),
            visibleObservationNote = obj.optNullableString("visibleObservationNote"),
            kaderAdminNote = obj.optNullableString("kaderAdminNote"),
            summaryNote = obj.optNullableString("summaryNote"),
            categorySpecific = fromCategorySpecificJson(obj.optJSONObject("categorySpecific")),
            clinicalFinding = obj.optNullableString("clinicalFinding"),
            professionalAssessment = obj.optNullableString("professionalAssessment"),
            followUpStatus = obj.optNullableString("followUpStatus"),
            followUpPlan = obj.optNullableString("followUpPlan"),
            needsAttentionFlag = obj.optBoolean("needsAttentionFlag", false),
            workflowStatus = obj.optNullableString("workflowStatus"),
            selectedDangerSigns = selected,
            referralRequested = obj.optBoolean("referralRequested", false),
            referralReason = obj.optNullableString("referralReason"),
            referralDestination = obj.optNullableString("referralDestination"),
        )
    }

    fun toFormContextJson(ctx: ExaminationFormContext): JSONObject {
        return JSONObject().apply {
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
            put("formGroup", ctx.formGroup.name)
            put("ageDisplayText", ctx.ageDisplayText ?: JSONObject.NULL)
            put("pregnancyReference", ctx.pregnancyReference?.let { MeasurementJsonCodec.toPregnancyReferenceJson(it) } ?: JSONObject.NULL)
            put("childReference", ctx.childReference?.let { toChildRefJson(it) } ?: JSONObject.NULL)
            put("motherReference", ctx.motherReference?.let { toMotherRefJson(it) } ?: JSONObject.NULL)
            put("elderlyReference", ctx.elderlyReference?.let { toElderlyRefJson(it) } ?: JSONObject.NULL)
            put("measurementReference", ctx.measurementReference?.let { MeasurementJsonCodec.toRecordSummaryJson(it) } ?: JSONObject.NULL)
            put("currentStage", ctx.currentStage)
            put("visitStatus", ctx.visitStatus)
            put("actorUserId", ctx.actorUserId)
            put("actorName", ctx.actorName)
            put("actorRoleCode", ctx.actorRoleCode)
            put("activeLease", ctx.activeLease?.let { VisitQueueJsonCodec.toLeaseJson(it) } ?: JSONObject.NULL)
            put("isLeaseOwnedByActor", ctx.isLeaseOwnedByActor)
            put("canView", ctx.canView)
            put("canCreate", ctx.canCreate)
            put("canEdit", ctx.canEdit)
            put("canRecordObservation", ctx.canRecordObservation)
            put("canRecordClinicalFinding", ctx.canRecordClinicalFinding)
            put("canRecordProfessionalAssessment", ctx.canRecordProfessionalAssessment)
            put("canRecordFollowUp", ctx.canRecordFollowUp)
            put(
                "verifiedDangerSignCatalog",
                JSONArray().apply { ctx.verifiedDangerSignCatalog.forEach { put(toCatalogEntryJson(it)) } },
            )
            put("dangerSignRegistryNotice", ctx.dangerSignRegistryNotice)
            put("existingRecord", ctx.existingRecord?.let { toRecordSummaryJson(it) } ?: JSONObject.NULL)
            put("hostCurrentTimeMs", ctx.hostCurrentTimeMs)
        }
    }

    fun fromFormContextJson(obj: JSONObject): ExaminationFormContext {
        val catArr = obj.optJSONArray("verifiedDangerSignCatalog") ?: JSONArray()
        return ExaminationFormContext(
            visitId = obj.getString("visitId"),
            sessionId = obj.getString("sessionId"),
            sessionCode = obj.optString("sessionCode", "-"),
            sessionTitle = obj.optString("sessionTitle", "Sesi Posyandu"),
            sessionStatus = obj.optString("sessionStatus", "OPEN"),
            participantId = obj.getString("participantId"),
            participantCode = obj.optString("participantCode", "-"),
            participantName = obj.optString("participantName", "-"),
            gender = obj.optString("gender", ""),
            birthDate = obj.optString("birthDate", ""),
            categoryAtVisit = obj.optString("categoryAtVisit", ""),
            categoryLabel = obj.optString("categoryLabel", ""),
            formGroup = runCatching { ExaminationFormGroup.valueOf(obj.getString("formGroup")) }
                .getOrElse { ExaminationFormGroup.BAYI_BALITA },
            ageDisplayText = obj.optNullableString("ageDisplayText"),
            pregnancyReference = obj.optJSONObject("pregnancyReference")?.let { MeasurementJsonCodec.fromPregnancyReferenceJson(it) },
            childReference = obj.optJSONObject("childReference")?.let { fromChildRefJson(it) },
            motherReference = obj.optJSONObject("motherReference")?.let { fromMotherRefJson(it) },
            elderlyReference = obj.optJSONObject("elderlyReference")?.let { fromElderlyRefJson(it) },
            measurementReference = obj.optJSONObject("measurementReference")?.let { MeasurementJsonCodec.fromRecordSummaryJson(it) },
            currentStage = obj.optString("currentStage", ""),
            visitStatus = obj.optString("visitStatus", ""),
            actorUserId = obj.optString("actorUserId", ""),
            actorName = obj.optString("actorName", ""),
            actorRoleCode = obj.optString("actorRoleCode", ""),
            activeLease = obj.optJSONObject("activeLease")?.let { VisitQueueJsonCodec.fromLeaseJson(it) },
            isLeaseOwnedByActor = obj.optBoolean("isLeaseOwnedByActor", false),
            canView = obj.optBoolean("canView", false),
            canCreate = obj.optBoolean("canCreate", false),
            canEdit = obj.optBoolean("canEdit", false),
            canRecordObservation = obj.optBoolean("canRecordObservation", false),
            canRecordClinicalFinding = obj.optBoolean("canRecordClinicalFinding", false),
            canRecordProfessionalAssessment = obj.optBoolean("canRecordProfessionalAssessment", false),
            canRecordFollowUp = obj.optBoolean("canRecordFollowUp", false),
            verifiedDangerSignCatalog = List(catArr.length()) { idx -> fromCatalogEntryJson(catArr.getJSONObject(idx)) },
            dangerSignRegistryNotice = obj.optString("dangerSignRegistryNotice", DangerSignRegistry.EMPTY_REGISTRY_NOTICE),
            existingRecord = obj.optJSONObject("existingRecord")?.let { fromRecordSummaryJson(it) },
            hostCurrentTimeMs = obj.optLong("hostCurrentTimeMs", System.currentTimeMillis()),
        )
    }

    fun toRecordSummaryJson(rec: ExaminationRecordSummary): JSONObject {
        return JSONObject().apply {
            put("examinationId", rec.examinationId)
            put("visitId", rec.visitId)
            put("sessionId", rec.sessionId)
            put("sessionCode", rec.sessionCode)
            put("sessionTitle", rec.sessionTitle)
            put("sessionDate", rec.sessionDate)
            put("participantId", rec.participantId)
            put("participantCode", rec.participantCode)
            put("participantName", rec.participantName)
            put("categoryAtExamination", rec.categoryAtExamination)
            put("categoryLabel", rec.categoryLabel)
            put("formGroup", rec.formGroup.name)
            put("examinedAt", rec.examinedAt)
            put("recordedAt", rec.recordedAt)
            put("recordedByUserId", rec.recordedByUserId ?: JSONObject.NULL)
            put("recordedByName", rec.recordedByName ?: JSONObject.NULL)
            put("deviceId", rec.deviceId ?: JSONObject.NULL)
            put("deviceName", rec.deviceName ?: JSONObject.NULL)
            put("workflowStatus", rec.workflowStatus)
            put("workflowStatusLabel", rec.workflowStatusLabel)
            put("recordStatus", rec.recordStatus)
            put("recordStatusLabel", rec.recordStatusLabel)
            put("version", rec.version)
            put("complaintStatus", rec.complaintStatus)
            put("complaintStatusLabel", rec.complaintStatusLabel)
            put("complaintText", rec.complaintText ?: JSONObject.NULL)
            put("generalCondition", rec.generalCondition ?: JSONObject.NULL)
            put("visibleObservationNote", rec.visibleObservationNote ?: JSONObject.NULL)
            put("kaderAdminNote", rec.kaderAdminNote ?: JSONObject.NULL)
            put("summaryNote", rec.summaryNote ?: JSONObject.NULL)
            put("categorySpecific", toCategorySpecificJson(rec.categorySpecific))
            put("clinicalFinding", rec.clinicalFinding ?: JSONObject.NULL)
            put("professionalAssessment", rec.professionalAssessment ?: JSONObject.NULL)
            put("assessedAt", rec.assessedAt ?: JSONObject.NULL)
            put("assessedByUserId", rec.assessedByUserId ?: JSONObject.NULL)
            put("assessedByName", rec.assessedByName ?: JSONObject.NULL)
            put("followUpStatus", rec.followUpStatus ?: JSONObject.NULL)
            put("followUpPlan", rec.followUpPlan ?: JSONObject.NULL)
            put("needsAttentionFlag", rec.needsAttentionFlag)
            put("dangerSigns", toRecordedDangerSignsJsonArray(rec.dangerSigns))
            put("guidelineSourceName", rec.guidelineSourceName ?: JSONObject.NULL)
            put("guidelineVersion", rec.guidelineVersion ?: JSONObject.NULL)
            put("guidelineEffectiveDate", rec.guidelineEffectiveDate ?: JSONObject.NULL)
            put("referralStatus", rec.referralStatus)
            put("referralStatusLabel", rec.referralStatusLabel)
            put("referralReason", rec.referralReason ?: JSONObject.NULL)
            put("referralDestination", rec.referralDestination ?: JSONObject.NULL)
            put("referredByUserId", rec.referredByUserId ?: JSONObject.NULL)
            put("referredByName", rec.referredByName ?: JSONObject.NULL)
            put("referredAt", rec.referredAt ?: JSONObject.NULL)
            put("measurementGroupIdRef", rec.measurementGroupIdRef ?: JSONObject.NULL)
            put("measurementReference", rec.measurementReference?.let { MeasurementJsonCodec.toRecordSummaryJson(it) } ?: JSONObject.NULL)
            put("correctionReason", rec.correctionReason ?: JSONObject.NULL)
            put("correctedAt", rec.correctedAt ?: JSONObject.NULL)
            put("correctedByName", rec.correctedByName ?: JSONObject.NULL)
            put("correctionHistory", toCorrectionHistoryJsonArray(rec.correctionHistory))
            put("primarySummaryLine", rec.primarySummaryLine)
        }
    }

    fun fromRecordSummaryJson(obj: JSONObject): ExaminationRecordSummary {
        return ExaminationRecordSummary(
            examinationId = obj.getString("examinationId"),
            visitId = obj.getString("visitId"),
            sessionId = obj.optString("sessionId", ""),
            sessionCode = obj.optString("sessionCode", "-"),
            sessionTitle = obj.optString("sessionTitle", "Sesi Posyandu"),
            sessionDate = obj.optString("sessionDate", ""),
            participantId = obj.getString("participantId"),
            participantCode = obj.optString("participantCode", "-"),
            participantName = obj.optString("participantName", "-"),
            categoryAtExamination = obj.optString("categoryAtExamination", ""),
            categoryLabel = obj.optString("categoryLabel", ""),
            formGroup = runCatching { ExaminationFormGroup.valueOf(obj.getString("formGroup")) }
                .getOrElse { ExaminationFormGroup.BAYI_BALITA },
            examinedAt = obj.optLong("examinedAt", 0L),
            recordedAt = obj.optLong("recordedAt", 0L),
            recordedByUserId = obj.optNullableString("recordedByUserId"),
            recordedByName = obj.optNullableString("recordedByName"),
            deviceId = obj.optNullableString("deviceId"),
            deviceName = obj.optNullableString("deviceName"),
            workflowStatus = obj.optString("workflowStatus", DatabaseConstants.ExaminationWorkflowStatus.NOT_EXAMINED),
            workflowStatusLabel = obj.optString("workflowStatusLabel", "Belum Diperiksa"),
            recordStatus = obj.optString("recordStatus", DatabaseConstants.ExaminationRecordStatus.ACTIVE),
            recordStatusLabel = obj.optString("recordStatusLabel", "Tercatat"),
            version = obj.optLong("version", 1L),
            complaintStatus = obj.optString("complaintStatus", DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED),
            complaintStatusLabel = obj.optString("complaintStatusLabel", "Belum Diperiksa"),
            complaintText = obj.optNullableString("complaintText"),
            generalCondition = obj.optNullableString("generalCondition"),
            visibleObservationNote = obj.optNullableString("visibleObservationNote"),
            kaderAdminNote = obj.optNullableString("kaderAdminNote"),
            summaryNote = obj.optNullableString("summaryNote"),
            categorySpecific = fromCategorySpecificJson(obj.optJSONObject("categorySpecific")),
            clinicalFinding = obj.optNullableString("clinicalFinding"),
            professionalAssessment = obj.optNullableString("professionalAssessment"),
            assessedAt = obj.optNullableLong("assessedAt"),
            assessedByUserId = obj.optNullableString("assessedByUserId"),
            assessedByName = obj.optNullableString("assessedByName"),
            followUpStatus = obj.optNullableString("followUpStatus"),
            followUpPlan = obj.optNullableString("followUpPlan"),
            needsAttentionFlag = obj.optBoolean("needsAttentionFlag", false),
            dangerSigns = fromRecordedDangerSignsJsonArray(obj.optJSONArray("dangerSigns")),
            guidelineSourceName = obj.optNullableString("guidelineSourceName"),
            guidelineVersion = obj.optNullableString("guidelineVersion"),
            guidelineEffectiveDate = obj.optNullableString("guidelineEffectiveDate"),
            referralStatus = obj.optString("referralStatus", DatabaseConstants.ReferralStatus.NONE),
            referralStatusLabel = obj.optString("referralStatusLabel", "Tidak Dirujuk"),
            referralReason = obj.optNullableString("referralReason"),
            referralDestination = obj.optNullableString("referralDestination"),
            referredByUserId = obj.optNullableString("referredByUserId"),
            referredByName = obj.optNullableString("referredByName"),
            referredAt = obj.optNullableLong("referredAt"),
            measurementGroupIdRef = obj.optNullableString("measurementGroupIdRef"),
            measurementReference = obj.optJSONObject("measurementReference")?.let { MeasurementJsonCodec.fromRecordSummaryJson(it) },
            correctionReason = obj.optNullableString("correctionReason"),
            correctedAt = obj.optNullableLong("correctedAt"),
            correctedByName = obj.optNullableString("correctedByName"),
            correctionHistory = fromCorrectionHistoryJsonArray(obj.optJSONArray("correctionHistory")),
            primarySummaryLine = obj.optString("primarySummaryLine", ""),
        )
    }

    fun toHistoryBundleJson(bundle: ParticipantExaminationHistoryBundle): JSONObject {
        return JSONObject().apply {
            put("participantId", bundle.participantId)
            put("participantCode", bundle.participantCode)
            put("participantName", bundle.participantName)
            put("currentCategory", bundle.currentCategory)
            put("currentCategoryLabel", bundle.currentCategoryLabel)
            put("gender", bundle.gender)
            put("birthDate", bundle.birthDate)
            put(
                "records",
                JSONArray().apply { bundle.records.forEach { put(toRecordSummaryJson(it)) } },
            )
        }
    }

    fun fromHistoryBundleJson(obj: JSONObject): ParticipantExaminationHistoryBundle {
        val arr = obj.optJSONArray("records") ?: JSONArray()
        return ParticipantExaminationHistoryBundle(
            participantId = obj.getString("participantId"),
            participantCode = obj.optString("participantCode", "-"),
            participantName = obj.optString("participantName", "-"),
            currentCategory = obj.optString("currentCategory", ""),
            currentCategoryLabel = obj.optString("currentCategoryLabel", ""),
            gender = obj.optString("gender", ""),
            birthDate = obj.optString("birthDate", ""),
            records = List(arr.length()) { idx -> fromRecordSummaryJson(arr.getJSONObject(idx)) },
        )
    }

    fun toSaveOutcomeJson(outcome: SaveExaminationOutcome): JSONObject {
        return JSONObject().apply {
            put("record", toRecordSummaryJson(outcome.record))
            put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(outcome.visitDetail))
        }
    }

    fun fromSaveOutcomeJson(obj: JSONObject): SaveExaminationOutcome {
        return SaveExaminationOutcome(
            record = fromRecordSummaryJson(obj.getJSONObject("record")),
            visitDetail = VisitQueueJsonCodec.fromVisitDetailJson(obj.getJSONObject("visitDetail")),
        )
    }

    private fun toChildRefJson(ref: ChildExamReference) = JSONObject().apply {
        put("birthOrder", ref.birthOrder ?: JSONObject.NULL)
        put("birthWeightKg", ref.birthWeightKg ?: JSONObject.NULL)
        put("birthLengthCm", ref.birthLengthCm ?: JSONObject.NULL)
        put("deliveryType", ref.deliveryType ?: JSONObject.NULL)
        put("motherName", ref.motherName ?: JSONObject.NULL)
    }

    private fun fromChildRefJson(obj: JSONObject) = ChildExamReference(
        birthOrder = if (obj.has("birthOrder") && !obj.isNull("birthOrder")) obj.optInt("birthOrder") else null,
        birthWeightKg = obj.optNullableDouble("birthWeightKg"),
        birthLengthCm = obj.optNullableDouble("birthLengthCm"),
        deliveryType = obj.optNullableString("deliveryType"),
        motherName = obj.optNullableString("motherName"),
    )

    private fun toMotherRefJson(ref: MotherExamReference) = JSONObject().apply {
        put("lastDeliveryDate", ref.lastDeliveryDate ?: JSONObject.NULL)
        put("breastfeedingStatus", ref.breastfeedingStatus ?: JSONObject.NULL)
        put("notes", ref.notes ?: JSONObject.NULL)
    }

    private fun fromMotherRefJson(obj: JSONObject) = MotherExamReference(
        lastDeliveryDate = obj.optNullableString("lastDeliveryDate"),
        breastfeedingStatus = obj.optNullableString("breastfeedingStatus"),
        notes = obj.optNullableString("notes"),
    )

    private fun toElderlyRefJson(ref: ElderlyExamReference) = JSONObject().apply {
        put("mobilityStatus", ref.mobilityStatus ?: JSONObject.NULL)
        put("livingArrangement", ref.livingArrangement ?: JSONObject.NULL)
        put("medicalNotes", ref.medicalNotes ?: JSONObject.NULL)
    }

    private fun fromElderlyRefJson(obj: JSONObject) = ElderlyExamReference(
        mobilityStatus = obj.optNullableString("mobilityStatus"),
        livingArrangement = obj.optNullableString("livingArrangement"),
        medicalNotes = obj.optNullableString("medicalNotes"),
    )

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "")
        return value.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }

    private fun JSONObject.optNullableLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key)
    }

    private fun JSONObject.optNullableDouble(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val d = optDouble(key, Double.NaN)
        return if (d.isNaN() || d.isInfinite()) null else d
    }
}
