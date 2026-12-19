package com.example.core.sync

import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.ConflictFieldDetailEntity
import com.example.data.local.host.entity.ConflictRecordEntity
import com.example.data.local.host.entity.ConflictResolutionHistoryEntity
import org.json.JSONArray
import org.json.JSONObject

data class ConflictFieldSpec(
    val fieldName: String,
    val fieldLabel: String,
    val fieldGroup: String? = null,
    val isSensitive: Boolean = false,
    val allowAutoMerge: Boolean = true,
    val editableOnManualResolution: Boolean = true,
)

data class ConflictDomainRule(
    val entityType: String,
    val displayLabel: String,
    val allowAutoMergeDisjoint: Boolean,
    val allowManualFieldResolution: Boolean,
    val allowAcceptClientChange: Boolean,
    val requiresCorrectionRecord: Boolean,
    val requiredResolvePermission: String,
    val lockstepGroups: Set<String> = emptySet(),
    val fieldSpecs: List<ConflictFieldSpec> = emptyList(),
    val immutableNotice: String = "",
)

data class ConflictFieldDetailDto(
    val fieldDetailId: String,
    val conflictId: String,
    val fieldName: String,
    val fieldLabel: String,
    val fieldGroup: String? = null,
    val isSensitive: Boolean = false,
    val baseValue: String? = null,
    val hostValue: String? = null,
    val clientValue: String? = null,
    val resolvedValue: String? = null,
    val fieldStatus: String,
    val chosenSource: String? = null,
)

data class ConflictResolutionHistoryDto(
    val historyId: String,
    val conflictId: String,
    val action: String,
    val previousStatus: String? = null,
    val newStatus: String,
    val strategy: String? = null,
    val actorUserId: String? = null,
    val actorDeviceId: String? = null,
    val note: String,
    val createdAt: Long,
)

data class ConflictSummaryDto(
    val conflictId: String,
    val mutationId: String? = null,
    val entityType: String,
    val entityId: String,
    val entityDisplayLabel: String? = null,
    val operationType: String,
    val conflictType: String,
    val conflictStatus: String,
    val severity: String,
    val clientBaseVersion: Long,
    val currentHostVersion: Long,
    val sourceDeviceId: String? = null,
    val sourceUserId: String? = null,
    val safeSummary: String,
    val reasonCode: String,
    val autoMergeEligible: Boolean = false,
    val resolutionStrategy: String? = null,
    val resolutionNote: String? = null,
    val correctionEntityId: String? = null,
    val detectedAt: Long,
    val resolvedAt: Long? = null,
    val updatedAt: Long,
)

data class ConflictDetailDto(
    val summary: ConflictSummaryDto,
    val baseSnapshotJson: String? = null,
    val hostSnapshotJson: String? = null,
    val clientSnapshotJson: String? = null,
    val mergedSnapshotJson: String? = null,
    val fieldDetails: List<ConflictFieldDetailDto> = emptyList(),
    val history: List<ConflictResolutionHistoryDto> = emptyList(),
)

data class ConflictListResponse(
    val conflicts: List<ConflictSummaryDto>,
    val unresolvedCount: Int,
    val generatedAtHost: Long,
)

data class ResolveConflictRequest(
    val strategy: String,
    val expectedHostVersion: Long? = null,
    val resolutionNote: String = "",
    val manualFieldChoices: Map<String, String> = emptyMap(),
    val manualFieldValues: Map<String, String?> = emptyMap(),
    val correctionNote: String? = null,
)

data class ResolveConflictResult(
    val success: Boolean,
    val conflictId: String,
    val conflictStatus: String,
    val resolutionStrategy: String,
    val newHostVersion: Long? = null,
    val correctionEntityId: String? = null,
    val errorCode: String? = null,
    val safeMessage: String,
    val detail: ConflictDetailDto? = null,
)

fun ConflictRecordEntity.toSummaryDto(): ConflictSummaryDto = ConflictSummaryDto(
    conflictId = conflictId,
    mutationId = mutationId,
    entityType = entityType,
    entityId = entityId,
    entityDisplayLabel = entityDisplayLabel?.let { SafeSyncLogSanitizer.sanitizeMessage(it) },
    operationType = operationType,
    conflictType = conflictType,
    conflictStatus = conflictStatus,
    severity = severity,
    clientBaseVersion = clientBaseVersion,
    currentHostVersion = currentHostVersion,
    sourceDeviceId = sourceDeviceId,
    sourceUserId = sourceUserId,
    safeSummary = SafeSyncLogSanitizer.sanitizeMessage(safeSummary),
    reasonCode = reasonCode,
    autoMergeEligible = autoMergeEligible,
    resolutionStrategy = resolutionStrategy,
    resolutionNote = resolutionNote?.let { SafeSyncLogSanitizer.sanitizeMessage(it) },
    correctionEntityId = correctionEntityId,
    detectedAt = detectedAt,
    resolvedAt = resolvedAt,
    updatedAt = updatedAt,
)

fun ConflictFieldDetailEntity.toDto(): ConflictFieldDetailDto = ConflictFieldDetailDto(
    fieldDetailId = fieldDetailId,
    conflictId = conflictId,
    fieldName = fieldName,
    fieldLabel = fieldLabel,
    fieldGroup = fieldGroup,
    isSensitive = isSensitive,
    baseValue = if (isSensitive) "[TERLINDUNG]" else baseValue?.let { SafeSyncLogSanitizer.sanitizeMessage(it) },
    hostValue = if (isSensitive) "[TERLINDUNG]" else hostValue?.let { SafeSyncLogSanitizer.sanitizeMessage(it) },
    clientValue = if (isSensitive) "[TERLINDUNG]" else clientValue?.let { SafeSyncLogSanitizer.sanitizeMessage(it) },
    resolvedValue = if (isSensitive) "[TERLINDUNG]" else resolvedValue?.let { SafeSyncLogSanitizer.sanitizeMessage(it) },
    fieldStatus = fieldStatus,
    chosenSource = chosenSource,
)

fun ConflictResolutionHistoryEntity.toDto(): ConflictResolutionHistoryDto = ConflictResolutionHistoryDto(
    historyId = historyId,
    conflictId = conflictId,
    action = action,
    previousStatus = previousStatus,
    newStatus = newStatus,
    strategy = strategy,
    actorUserId = actorUserId,
    actorDeviceId = actorDeviceId,
    note = SafeSyncLogSanitizer.sanitizeMessage(note),
    createdAt = createdAt,
)

object ConflictProtocolCodec {

    fun encodeSummary(dto: ConflictSummaryDto): JSONObject = JSONObject().apply {
        put("conflict_id", dto.conflictId)
        put("mutation_id", dto.mutationId ?: JSONObject.NULL)
        put("entity_type", dto.entityType)
        put("entity_id", dto.entityId)
        put("entity_display_label", dto.entityDisplayLabel ?: JSONObject.NULL)
        put("operation_type", dto.operationType)
        put("conflict_type", dto.conflictType)
        put("conflict_status", dto.conflictStatus)
        put("severity", dto.severity)
        put("client_base_version", dto.clientBaseVersion)
        put("current_host_version", dto.currentHostVersion)
        put("source_device_id", dto.sourceDeviceId ?: JSONObject.NULL)
        put("source_user_id", dto.sourceUserId ?: JSONObject.NULL)
        put("safe_summary", SafeSyncLogSanitizer.sanitizeMessage(dto.safeSummary))
        put("reason_code", dto.reasonCode)
        put("auto_merge_eligible", dto.autoMergeEligible)
        put("resolution_strategy", dto.resolutionStrategy ?: JSONObject.NULL)
        put("resolution_note", dto.resolutionNote?.let { SafeSyncLogSanitizer.sanitizeMessage(it) } ?: JSONObject.NULL)
        put("correction_entity_id", dto.correctionEntityId ?: JSONObject.NULL)
        put("detected_at", dto.detectedAt)
        put("resolved_at", dto.resolvedAt ?: JSONObject.NULL)
        put("updated_at", dto.updatedAt)
    }

    fun decodeSummary(obj: JSONObject): ConflictSummaryDto = ConflictSummaryDto(
        conflictId = obj.optString("conflict_id", ""),
        mutationId = obj.optNullable("mutation_id"),
        entityType = obj.optString("entity_type", ""),
        entityId = obj.optString("entity_id", ""),
        entityDisplayLabel = obj.optNullable("entity_display_label"),
        operationType = obj.optString("operation_type", ""),
        conflictType = obj.optString("conflict_type", DatabaseConstants.ConflictType.VERSION_CONFLICT),
        conflictStatus = obj.optString("conflict_status", DatabaseConstants.ConflictStatus.OPEN),
        severity = obj.optString("severity", DatabaseConstants.ConflictSeverity.MEDIUM),
        clientBaseVersion = obj.optLong("client_base_version", 0L),
        currentHostVersion = obj.optLong("current_host_version", 0L),
        sourceDeviceId = obj.optNullable("source_device_id"),
        sourceUserId = obj.optNullable("source_user_id"),
        safeSummary = SafeSyncLogSanitizer.sanitizeMessage(obj.optString("safe_summary", "-")),
        reasonCode = obj.optString("reason_code", "CONFLICT"),
        autoMergeEligible = obj.optBoolean("auto_merge_eligible", false),
        resolutionStrategy = obj.optNullable("resolution_strategy"),
        resolutionNote = obj.optNullable("resolution_note"),
        correctionEntityId = obj.optNullable("correction_entity_id"),
        detectedAt = obj.optLong("detected_at", 0L),
        resolvedAt = obj.optNullableLong("resolved_at"),
        updatedAt = obj.optLong("updated_at", 0L),
    )

    fun encodeListResponse(response: ConflictListResponse): JSONObject {
        val arr = JSONArray()
        response.conflicts.forEach { arr.put(encodeSummary(it)) }
        return JSONObject().apply {
            put("conflicts", arr)
            put("unresolved_count", response.unresolvedCount)
            put("generated_at_host", response.generatedAtHost)
        }
    }

    fun decodeListResponse(json: JSONObject): ConflictListResponse {
        val arr = json.optJSONArray("conflicts") ?: JSONArray()
        val list = mutableListOf<ConflictSummaryDto>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { list += decodeSummary(it) }
        }
        return ConflictListResponse(
            conflicts = list,
            unresolvedCount = json.optInt("unresolved_count", list.count { DatabaseConstants.ConflictStatus.isUnresolved(it.conflictStatus) }),
            generatedAtHost = json.optLong("generated_at_host", System.currentTimeMillis()),
        )
    }

    fun encodeDetail(detail: ConflictDetailDto): JSONObject {
        val fieldsArr = JSONArray()
        detail.fieldDetails.forEach { f ->
            fieldsArr.put(
                JSONObject().apply {
                    put("field_detail_id", f.fieldDetailId)
                    put("conflict_id", f.conflictId)
                    put("field_name", f.fieldName)
                    put("field_label", f.fieldLabel)
                    put("field_group", f.fieldGroup ?: JSONObject.NULL)
                    put("is_sensitive", f.isSensitive)
                    put("base_value", if (f.isSensitive) "[TERLINDUNG]" else f.baseValue ?: JSONObject.NULL)
                    put("host_value", if (f.isSensitive) "[TERLINDUNG]" else f.hostValue ?: JSONObject.NULL)
                    put("client_value", if (f.isSensitive) "[TERLINDUNG]" else f.clientValue ?: JSONObject.NULL)
                    put("resolved_value", if (f.isSensitive) "[TERLINDUNG]" else f.resolvedValue ?: JSONObject.NULL)
                    put("field_status", f.fieldStatus)
                    put("chosen_source", f.chosenSource ?: JSONObject.NULL)
                },
            )
        }
        val histArr = JSONArray()
        detail.history.forEach { h ->
            histArr.put(
                JSONObject().apply {
                    put("history_id", h.historyId)
                    put("conflict_id", h.conflictId)
                    put("action", h.action)
                    put("previous_status", h.previousStatus ?: JSONObject.NULL)
                    put("new_status", h.newStatus)
                    put("strategy", h.strategy ?: JSONObject.NULL)
                    put("actor_user_id", h.actorUserId ?: JSONObject.NULL)
                    put("actor_device_id", h.actorDeviceId ?: JSONObject.NULL)
                    put("note", SafeSyncLogSanitizer.sanitizeMessage(h.note))
                    put("created_at", h.createdAt)
                },
            )
        }
        return JSONObject().apply {
            put("summary", encodeSummary(detail.summary))
            put("base_snapshot_json", detail.baseSnapshotJson?.let { SafeSyncLogSanitizer.buildMaskedPreview(it) } ?: JSONObject.NULL)
            put("host_snapshot_json", detail.hostSnapshotJson?.let { SafeSyncLogSanitizer.buildMaskedPreview(it) } ?: JSONObject.NULL)
            put("client_snapshot_json", detail.clientSnapshotJson?.let { SafeSyncLogSanitizer.buildMaskedPreview(it) } ?: JSONObject.NULL)
            put("merged_snapshot_json", detail.mergedSnapshotJson?.let { SafeSyncLogSanitizer.buildMaskedPreview(it) } ?: JSONObject.NULL)
            put("field_details", fieldsArr)
            put("history", histArr)
        }
    }

    fun decodeDetail(json: JSONObject): ConflictDetailDto {
        val summary = decodeSummary(json.optJSONObject("summary") ?: json)
        val fieldsArr = json.optJSONArray("field_details") ?: JSONArray()
        val fields = mutableListOf<ConflictFieldDetailDto>()
        for (i in 0 until fieldsArr.length()) {
            val f = fieldsArr.optJSONObject(i) ?: continue
            fields += ConflictFieldDetailDto(
                fieldDetailId = f.optString("field_detail_id", ""),
                conflictId = f.optString("conflict_id", summary.conflictId),
                fieldName = f.optString("field_name", ""),
                fieldLabel = f.optString("field_label", ""),
                fieldGroup = f.optNullable("field_group"),
                isSensitive = f.optBoolean("is_sensitive", false),
                baseValue = f.optNullable("base_value"),
                hostValue = f.optNullable("host_value"),
                clientValue = f.optNullable("client_value"),
                resolvedValue = f.optNullable("resolved_value"),
                fieldStatus = f.optString("field_status", DatabaseConstants.ConflictFieldStatus.CONFLICTING),
                chosenSource = f.optNullable("chosen_source"),
            )
        }
        val histArr = json.optJSONArray("history") ?: JSONArray()
        val hist = mutableListOf<ConflictResolutionHistoryDto>()
        for (i in 0 until histArr.length()) {
            val h = histArr.optJSONObject(i) ?: continue
            hist += ConflictResolutionHistoryDto(
                historyId = h.optString("history_id", ""),
                conflictId = h.optString("conflict_id", summary.conflictId),
                action = h.optString("action", ""),
                previousStatus = h.optNullable("previous_status"),
                newStatus = h.optString("new_status", ""),
                strategy = h.optNullable("strategy"),
                actorUserId = h.optNullable("actor_user_id"),
                actorDeviceId = h.optNullable("actor_device_id"),
                note = h.optString("note", ""),
                createdAt = h.optLong("created_at", 0L),
            )
        }
        return ConflictDetailDto(
            summary = summary,
            baseSnapshotJson = json.optNullable("base_snapshot_json"),
            hostSnapshotJson = json.optNullable("host_snapshot_json"),
            clientSnapshotJson = json.optNullable("client_snapshot_json"),
            mergedSnapshotJson = json.optNullable("merged_snapshot_json"),
            fieldDetails = fields,
            history = hist,
        )
    }

    fun encodeResolveRequest(req: ResolveConflictRequest): JSONObject = JSONObject().apply {
        put("strategy", req.strategy)
        put("expected_host_version", req.expectedHostVersion ?: JSONObject.NULL)
        put("resolution_note", SafeSyncLogSanitizer.sanitizeMessage(req.resolutionNote))
        put("manual_field_choices", JSONObject(req.manualFieldChoices))
        val valObj = JSONObject()
        req.manualFieldValues.forEach { (k, v) -> valObj.put(k, v ?: JSONObject.NULL) }
        put("manual_field_values", valObj)
        put("correction_note", req.correctionNote?.let { SafeSyncLogSanitizer.sanitizeMessage(it) } ?: JSONObject.NULL)
    }

    fun decodeResolveRequest(json: JSONObject): ResolveConflictRequest {
        val choicesObj = json.optJSONObject("manual_field_choices")
        val choices = mutableMapOf<String, String>()
        choicesObj?.keys()?.forEach { key ->
            choices[key] = choicesObj.optString(key, "").trim()
        }
        val valuesObj = json.optJSONObject("manual_field_values")
        val values = mutableMapOf<String, String?>()
        valuesObj?.keys()?.forEach { key ->
            values[key] = if (valuesObj.isNull(key)) null else valuesObj.optString(key, "")
        }
        return ResolveConflictRequest(
            strategy = json.optString("strategy", "").trim().uppercase(),
            expectedHostVersion = json.optNullableLong("expected_host_version"),
            resolutionNote = json.optString("resolution_note", "").trim(),
            manualFieldChoices = choices,
            manualFieldValues = values,
            correctionNote = json.optNullable("correction_note"),
        )
    }

    fun encodeResolveResult(res: ResolveConflictResult): JSONObject = JSONObject().apply {
        put("success", res.success)
        put("conflict_id", res.conflictId)
        put("conflict_status", res.conflictStatus)
        put("resolution_strategy", res.resolutionStrategy)
        put("new_host_version", res.newHostVersion ?: JSONObject.NULL)
        put("correction_entity_id", res.correctionEntityId ?: JSONObject.NULL)
        put("error_code", res.errorCode ?: JSONObject.NULL)
        put("safe_message", SafeSyncLogSanitizer.sanitizeMessage(res.safeMessage))
        if (res.detail != null) {
            put("detail", encodeDetail(res.detail))
        }
    }

    fun decodeResolveResult(json: JSONObject): ResolveConflictResult {
        val detailObj = json.optJSONObject("detail")
        return ResolveConflictResult(
            success = json.optBoolean("success", false),
            conflictId = json.optString("conflict_id", ""),
            conflictStatus = json.optString("conflict_status", ""),
            resolutionStrategy = json.optString("resolution_strategy", ""),
            newHostVersion = json.optNullableLong("new_host_version"),
            correctionEntityId = json.optNullable("correction_entity_id"),
            errorCode = json.optNullable("error_code"),
            safeMessage = SafeSyncLogSanitizer.sanitizeMessage(json.optString("safe_message", "")),
            detail = detailObj?.let { decodeDetail(it) },
        )
    }

    private fun JSONObject.optNullable(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = optString(key, "").trim()
        return v.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun JSONObject.optNullableLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        val v = optLong(key, -1L)
        return v.takeIf { it >= 0L }
    }
}
