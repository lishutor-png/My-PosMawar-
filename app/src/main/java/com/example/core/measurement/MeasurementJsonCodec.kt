package com.example.core.measurement

import com.example.core.visit.VisitQueueJsonCodec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Codec JSON bersama untuk DTO Pengukuran Dasar Tahap 7B-2 antara server HTTPS Host dan Client.
 * Tidak pernah menyertakan NIK peserta pada payload jaringan.
 */
object MeasurementJsonCodec {

    fun toFormContextJson(ctx: MeasurementFormContext): JSONObject {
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
            put("ageMonthsExact", ctx.ageMonthsExact ?: JSONObject.NULL)
            put(
                "pregnancyReference",
                ctx.pregnancyReference?.let { toPregnancyReferenceJson(it) } ?: JSONObject.NULL,
            )
            put("currentStage", ctx.currentStage)
            put("visitStatus", ctx.visitStatus)
            put("actorUserId", ctx.actorUserId)
            put("actorName", ctx.actorName)
            put("activeLease", ctx.activeLease?.let { VisitQueueJsonCodec.toLeaseJson(it) } ?: JSONObject.NULL)
            put("isLeaseOwnedByActor", ctx.isLeaseOwnedByActor)
            put("canCreate", ctx.canCreate)
            put("canEdit", ctx.canEdit)
            put("existingRecord", ctx.existingRecord?.let { toRecordSummaryJson(it) } ?: JSONObject.NULL)
            put("hostCurrentTimeMs", ctx.hostCurrentTimeMs)
        }
    }

    fun fromFormContextJson(obj: JSONObject): MeasurementFormContext {
        return MeasurementFormContext(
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
            formGroup = runCatching { MeasurementFormGroup.valueOf(obj.getString("formGroup")) }
                .getOrElse { MeasurementFormGroup.BAYI_BALITA },
            ageDisplayText = obj.optNullableString("ageDisplayText"),
            ageMonthsExact = obj.optNullableDouble("ageMonthsExact"),
            pregnancyReference = obj.optJSONObject("pregnancyReference")?.let { fromPregnancyReferenceJson(it) },
            currentStage = obj.optString("currentStage", ""),
            visitStatus = obj.optString("visitStatus", ""),
            actorUserId = obj.optString("actorUserId", ""),
            actorName = obj.optString("actorName", ""),
            activeLease = obj.optJSONObject("activeLease")?.let { VisitQueueJsonCodec.fromLeaseJson(it) },
            isLeaseOwnedByActor = obj.optBoolean("isLeaseOwnedByActor", false),
            canCreate = obj.optBoolean("canCreate", false),
            canEdit = obj.optBoolean("canEdit", false),
            existingRecord = obj.optJSONObject("existingRecord")?.let { fromRecordSummaryJson(it) },
            hostCurrentTimeMs = obj.optLong("hostCurrentTimeMs", System.currentTimeMillis()),
        )
    }

    fun toPregnancyReferenceJson(info: PregnancyReferenceInfo): JSONObject {
        return JSONObject().apply {
            put("pregnancyOrder", info.pregnancyOrder)
            put("hphtDate", info.hphtDate ?: JSONObject.NULL)
            put("estimatedDueDate", info.estimatedDueDate ?: JSONObject.NULL)
            put("estimatedWeeksText", info.estimatedWeeksText ?: JSONObject.NULL)
            put("pregnancyStatus", info.pregnancyStatus)
            put("riskNote", info.riskNote ?: JSONObject.NULL)
        }
    }

    fun fromPregnancyReferenceJson(obj: JSONObject): PregnancyReferenceInfo {
        return PregnancyReferenceInfo(
            pregnancyOrder = obj.optInt("pregnancyOrder", 1),
            hphtDate = obj.optNullableString("hphtDate"),
            estimatedDueDate = obj.optNullableString("estimatedDueDate"),
            estimatedWeeksText = obj.optNullableString("estimatedWeeksText"),
            pregnancyStatus = obj.optString("pregnancyStatus", "AKTIF"),
            riskNote = obj.optNullableString("riskNote"),
        )
    }

    fun toRecordSummaryJson(rec: MeasurementRecordSummary): JSONObject {
        return JSONObject().apply {
            put("measurementGroupId", rec.measurementGroupId)
            put("visitId", rec.visitId)
            put("sessionId", rec.sessionId)
            put("sessionCode", rec.sessionCode)
            put("sessionTitle", rec.sessionTitle)
            put("sessionDate", rec.sessionDate)
            put("participantId", rec.participantId)
            put("participantCode", rec.participantCode)
            put("participantName", rec.participantName)
            put("categoryAtMeasurement", rec.categoryAtMeasurement)
            put("categoryLabel", rec.categoryLabel)
            put("formGroup", rec.formGroup.name)
            put("measuredAt", rec.measuredAt)
            put("recordedAt", rec.recordedAt)
            put("recordedByUserId", rec.recordedByUserId ?: JSONObject.NULL)
            put("recordedByName", rec.recordedByName ?: JSONObject.NULL)
            put("deviceId", rec.deviceId ?: JSONObject.NULL)
            put("deviceName", rec.deviceName ?: JSONObject.NULL)
            put("notes", rec.notes ?: JSONObject.NULL)
            put("recordStatus", rec.recordStatus)
            put("recordStatusLabel", rec.recordStatusLabel)
            put("version", rec.version)
            put("correctionReason", rec.correctionReason ?: JSONObject.NULL)
            put("correctedAt", rec.correctedAt ?: JSONObject.NULL)
            put("correctedByName", rec.correctedByName ?: JSONObject.NULL)
            put("confirmExtremeAcknowledged", rec.confirmExtremeAcknowledged)
            put("weightKg", rec.weightKg ?: JSONObject.NULL)
            put("lengthOrHeightCm", rec.lengthOrHeightCm ?: JSONObject.NULL)
            put("heightMethod", rec.heightMethod ?: JSONObject.NULL)
            put("heightMethodLabel", rec.heightMethodLabel ?: JSONObject.NULL)
            put("measurementPosition", rec.measurementPosition ?: JSONObject.NULL)
            put("measurementPositionLabel", rec.measurementPositionLabel ?: JSONObject.NULL)
            put("headCircumferenceCm", rec.headCircumferenceCm ?: JSONObject.NULL)
            put("ageAtMeasurementMonths", rec.ageAtMeasurementMonths ?: JSONObject.NULL)
            put("lilaCm", rec.lilaCm ?: JSONObject.NULL)
            put("bpSystolicMmHg", rec.bpSystolicMmHg ?: JSONObject.NULL)
            put("bpDiastolicMmHg", rec.bpDiastolicMmHg ?: JSONObject.NULL)
            put("bloodGlucoseMgDl", rec.bloodGlucoseMgDl ?: JSONObject.NULL)
            put("bloodGlucoseType", rec.bloodGlucoseType ?: JSONObject.NULL)
            put("bloodGlucoseTypeLabel", rec.bloodGlucoseTypeLabel ?: JSONObject.NULL)
            put("bpDisplayText", rec.bpDisplayText)
            put("bloodGlucoseDisplayText", rec.bloodGlucoseDisplayText)
            put("primarySummaryLine", rec.primarySummaryLine)
            put(
                "correctionHistory",
                JSONArray().apply {
                    rec.correctionHistory.forEach { entry ->
                        put(
                            JSONObject().apply {
                                put("correctedAt", entry.correctedAt)
                                put("correctedByUserId", entry.correctedByUserId ?: JSONObject.NULL)
                                put("correctedByName", entry.correctedByName)
                                put("summary", entry.summary)
                                put("previousVersion", entry.previousVersion ?: JSONObject.NULL)
                                put("newVersion", entry.newVersion ?: JSONObject.NULL)
                            },
                        )
                    }
                },
            )
        }
    }

    fun fromRecordSummaryJson(obj: JSONObject): MeasurementRecordSummary {
        return MeasurementRecordSummary(
            measurementGroupId = obj.getString("measurementGroupId"),
            visitId = obj.getString("visitId"),
            sessionId = obj.optString("sessionId", ""),
            sessionCode = obj.optString("sessionCode", "-"),
            sessionTitle = obj.optString("sessionTitle", "Sesi Posyandu"),
            sessionDate = obj.optString("sessionDate", ""),
            participantId = obj.getString("participantId"),
            participantCode = obj.optString("participantCode", "-"),
            participantName = obj.optString("participantName", "-"),
            categoryAtMeasurement = obj.optString("categoryAtMeasurement", ""),
            categoryLabel = obj.optString("categoryLabel", ""),
            formGroup = runCatching { MeasurementFormGroup.valueOf(obj.getString("formGroup")) }
                .getOrElse { MeasurementFormGroup.BAYI_BALITA },
            measuredAt = obj.optLong("measuredAt", 0L),
            recordedAt = obj.optLong("recordedAt", 0L),
            recordedByUserId = obj.optNullableString("recordedByUserId"),
            recordedByName = obj.optNullableString("recordedByName"),
            deviceId = obj.optNullableString("deviceId"),
            deviceName = obj.optNullableString("deviceName"),
            notes = obj.optNullableString("notes"),
            recordStatus = obj.optString("recordStatus", "ACTIVE"),
            recordStatusLabel = obj.optString("recordStatusLabel", "Tercatat"),
            version = obj.optLong("version", 1L),
            correctionReason = obj.optNullableString("correctionReason"),
            correctedAt = obj.optNullableLong("correctedAt"),
            correctedByName = obj.optNullableString("correctedByName"),
            confirmExtremeAcknowledged = obj.optBoolean("confirmExtremeAcknowledged", false),
            weightKg = obj.optNullableDouble("weightKg"),
            lengthOrHeightCm = obj.optNullableDouble("lengthOrHeightCm"),
            heightMethod = obj.optNullableString("heightMethod"),
            heightMethodLabel = obj.optNullableString("heightMethodLabel"),
            measurementPosition = obj.optNullableString("measurementPosition"),
            measurementPositionLabel = obj.optNullableString("measurementPositionLabel"),
            headCircumferenceCm = obj.optNullableDouble("headCircumferenceCm"),
            ageAtMeasurementMonths = obj.optNullableDouble("ageAtMeasurementMonths"),
            lilaCm = obj.optNullableDouble("lilaCm"),
            bpSystolicMmHg = obj.optNullableDouble("bpSystolicMmHg"),
            bpDiastolicMmHg = obj.optNullableDouble("bpDiastolicMmHg"),
            bloodGlucoseMgDl = obj.optNullableDouble("bloodGlucoseMgDl"),
            bloodGlucoseType = obj.optNullableString("bloodGlucoseType"),
            bloodGlucoseTypeLabel = obj.optNullableString("bloodGlucoseTypeLabel"),
            bpDisplayText = obj.optString("bpDisplayText", "Tidak dilakukan"),
            bloodGlucoseDisplayText = obj.optString("bloodGlucoseDisplayText", "Tidak dilakukan"),
            primarySummaryLine = obj.optString("primarySummaryLine", ""),
            correctionHistory = obj.optJSONArray("correctionHistory")?.let { arr ->
                List(arr.length()) { idx ->
                    val item = arr.getJSONObject(idx)
                    MeasurementCorrectionEntry(
                        correctedAt = item.optLong("correctedAt", 0L),
                        correctedByUserId = item.optNullableString("correctedByUserId"),
                        correctedByName = item.optString("correctedByName", "-"),
                        summary = item.optString("summary", ""),
                        previousVersion = item.optNullableLong("previousVersion"),
                        newVersion = item.optNullableLong("newVersion"),
                    )
                }
            }.orEmpty(),
        )
    }

    fun toComparisonJson(comp: MeasurementComparisonSummary): JSONObject {
        return JSONObject().apply {
            put("previousRecord", toRecordSummaryJson(comp.previousRecord))
            put("currentRecord", toRecordSummaryJson(comp.currentRecord))
            put("weightDeltaKg", comp.weightDeltaKg ?: JSONObject.NULL)
            put("heightDeltaCm", comp.heightDeltaCm ?: JSONObject.NULL)
            put("headCircDeltaCm", comp.headCircDeltaCm ?: JSONObject.NULL)
            put("lilaDeltaCm", comp.lilaDeltaCm ?: JSONObject.NULL)
            put("bpSystolicDelta", comp.bpSystolicDelta ?: JSONObject.NULL)
            put("bpDiastolicDelta", comp.bpDiastolicDelta ?: JSONObject.NULL)
            put("bloodGlucoseDelta", comp.bloodGlucoseDelta ?: JSONObject.NULL)
        }
    }

    fun fromComparisonJson(obj: JSONObject): MeasurementComparisonSummary {
        return MeasurementComparisonSummary(
            previousRecord = fromRecordSummaryJson(obj.getJSONObject("previousRecord")),
            currentRecord = fromRecordSummaryJson(obj.getJSONObject("currentRecord")),
            weightDeltaKg = obj.optNullableDouble("weightDeltaKg"),
            heightDeltaCm = obj.optNullableDouble("heightDeltaCm"),
            headCircDeltaCm = obj.optNullableDouble("headCircDeltaCm"),
            lilaDeltaCm = obj.optNullableDouble("lilaDeltaCm"),
            bpSystolicDelta = obj.optNullableDouble("bpSystolicDelta"),
            bpDiastolicDelta = obj.optNullableDouble("bpDiastolicDelta"),
            bloodGlucoseDelta = obj.optNullableDouble("bloodGlucoseDelta"),
        )
    }

    fun toHistoryBundleJson(bundle: ParticipantMeasurementHistoryBundle): JSONObject {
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
                JSONArray().apply {
                    bundle.records.forEach { put(toRecordSummaryJson(it)) }
                },
            )
            put(
                "comparison",
                bundle.comparison?.let { toComparisonJson(it) } ?: JSONObject.NULL,
            )
        }
    }

    fun fromHistoryBundleJson(obj: JSONObject): ParticipantMeasurementHistoryBundle {
        val arr = obj.optJSONArray("records") ?: JSONArray()
        return ParticipantMeasurementHistoryBundle(
            participantId = obj.getString("participantId"),
            participantCode = obj.optString("participantCode", "-"),
            participantName = obj.optString("participantName", "-"),
            currentCategory = obj.optString("currentCategory", ""),
            currentCategoryLabel = obj.optString("currentCategoryLabel", ""),
            gender = obj.optString("gender", ""),
            birthDate = obj.optString("birthDate", ""),
            records = List(arr.length()) { idx -> fromRecordSummaryJson(arr.getJSONObject(idx)) },
            comparison = obj.optJSONObject("comparison")?.let { fromComparisonJson(it) },
        )
    }

    fun toSaveOutcomeJson(outcome: SaveMeasurementOutcome): JSONObject {
        return JSONObject().apply {
            put("record", toRecordSummaryJson(outcome.record))
            put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(outcome.visitDetail))
            put(
                "warningsAcknowledged",
                JSONArray().apply {
                    outcome.warningsAcknowledged.forEach { w ->
                        put(
                            JSONObject().apply {
                                put("fieldKey", w.fieldKey)
                                put("message", w.message)
                            },
                        )
                    }
                },
            )
        }
    }

    fun fromSaveOutcomeJson(obj: JSONObject): SaveMeasurementOutcome {
        val warnArr = obj.optJSONArray("warningsAcknowledged") ?: JSONArray()
        return SaveMeasurementOutcome(
            record = fromRecordSummaryJson(obj.getJSONObject("record")),
            visitDetail = VisitQueueJsonCodec.fromVisitDetailJson(obj.getJSONObject("visitDetail")),
            warningsAcknowledged = List(warnArr.length()) { idx ->
                val item = warnArr.getJSONObject(idx)
                TechnicalPlausibilityWarning(
                    fieldKey = item.optString("fieldKey", ""),
                    message = item.optString("message", ""),
                )
            },
        )
    }

    fun toInputPayloadJson(
        payload: MeasurementInputPayload,
        participantId: String? = null,
        sessionId: String? = null,
        correctionReason: String? = null,
    ): JSONObject {
        return JSONObject().apply {
            if (!participantId.isNullOrBlank()) put("participantId", participantId)
            if (!sessionId.isNullOrBlank()) put("sessionId", sessionId)
            if (!correctionReason.isNullOrBlank()) put("correctionReason", correctionReason)
            put("weightInput", payload.weightInput)
            put("heightOrLengthInput", payload.heightOrLengthInput)
            put("headCircumferenceInput", payload.headCircumferenceInput)
            put("heightMethod", payload.heightMethod ?: JSONObject.NULL)
            put("measurementPosition", payload.measurementPosition ?: JSONObject.NULL)
            put("lilaInput", payload.lilaInput)
            put("bpSystolicInput", payload.bpSystolicInput)
            put("bpDiastolicInput", payload.bpDiastolicInput)
            put("bloodGlucoseInput", payload.bloodGlucoseInput)
            put("bloodGlucoseType", payload.bloodGlucoseType ?: JSONObject.NULL)
            put("notes", payload.notes ?: JSONObject.NULL)
            put("confirmExtremeValues", payload.confirmExtremeValues)
        }
    }

    fun fromInputPayloadJson(obj: JSONObject): MeasurementInputPayload {
        return MeasurementInputPayload(
            weightInput = obj.optString("weightInput", ""),
            heightOrLengthInput = obj.optString("heightOrLengthInput", ""),
            headCircumferenceInput = obj.optString("headCircumferenceInput", ""),
            heightMethod = obj.optNullableString("heightMethod"),
            measurementPosition = obj.optNullableString("measurementPosition"),
            lilaInput = obj.optString("lilaInput", ""),
            bpSystolicInput = obj.optString("bpSystolicInput", ""),
            bpDiastolicInput = obj.optString("bpDiastolicInput", ""),
            bloodGlucoseInput = obj.optString("bloodGlucoseInput", ""),
            bloodGlucoseType = obj.optNullableString("bloodGlucoseType"),
            notes = obj.optNullableString("notes"),
            confirmExtremeValues = obj.optBoolean("confirmExtremeValues", false),
        )
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "")
        return value.takeIf { it.isNotBlank() && it != "null" }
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
