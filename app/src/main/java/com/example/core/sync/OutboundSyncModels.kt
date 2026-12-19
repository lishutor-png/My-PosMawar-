package com.example.core.sync

import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Status respons Host untuk setiap item mutasi pada pengiriman batch (Tahap 8B).
 */
enum class HostMutationResponseStatus(val code: String, val label: String) {
    ACCEPTED("ACCEPTED", "Diterima Host"),
    ALREADY_APPLIED("ALREADY_APPLIED", "Sudah Diterapkan (Idempoten)"),
    RETRYABLE("RETRYABLE", "Coba Lagi Nanti"),
    CONFLICT("CONFLICT", "Konflik Versi/Data"),
    REJECTED("REJECTED", "Ditolak Host"),
    AUTH_REQUIRED("AUTH_REQUIRED", "Autentikasi Diperlukan");

    companion object {
        fun fromCode(code: String?): HostMutationResponseStatus? {
            return entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) }
        }
    }
}

object OutboundSyncBatchConstants {
    const val MAX_BATCH_MUTATIONS = 10
    const val MAX_BATCH_BYTES = 128 * 1024
    const val MAX_SINGLE_PAYLOAD_BYTES = 16 * 1024
    const val DEFAULT_SEQUENCE_GAP_RETRY_AFTER_MS = 5_000L
    const val DEFAULT_TRANSIENT_RETRY_AFTER_MS = 3_000L
    const val DEFAULT_IDEMPOTENCY_TTL_MS = 30L * 24L * 60L * 60L * 1000L
}

data class OutboundMutationWireItem(
    val mutationId: String,
    val idempotencyKey: String,
    val sequenceNumber: Long,
    val entityType: String,
    val entityId: String,
    val operationType: String,
    val baseVersion: Long,
    val payloadVersion: Int,
    val payload: JSONObject,
    val actorUserId: String,
    val createdAtClient: Long,
    val dependsOnMutationId: String? = null,
    val dependsOnSequenceNumber: Long? = null,
)

data class OutboundMutationBatchRequest(
    val batchId: String,
    val clientDeviceId: String,
    val mutations: List<OutboundMutationWireItem>,
    val sentAtClient: Long = System.currentTimeMillis(),
)

data class OutboundMutationResultItem(
    val batchId: String,
    val mutationId: String,
    val status: HostMutationResponseStatus,
    val hostTransactionId: String? = null,
    val acknowledgedAtHost: Long? = null,
    val errorCode: String? = null,
    val safeErrorMessage: String? = null,
    val retryAfterMs: Long? = null,
    val conflictId: String? = null,
    val conflictType: String? = null,
    val conflictStatus: String? = null,
    val resolutionStrategy: String? = null,
    val currentHostVersion: Long? = null,
    val autoMerged: Boolean = false,
)

data class OutboundBatchResponse(
    val batchId: String,
    val processedAtHost: Long,
    val results: List<OutboundMutationResultItem>,
)

data class HostMutationLookupResponse(
    val found: Boolean,
    val mutationId: String,
    val status: HostMutationResponseStatus? = null,
    val hostTransactionId: String? = null,
    val acknowledgedAtHost: Long? = null,
    val errorCode: String? = null,
    val safeErrorMessage: String? = null,
    val conflictId: String? = null,
    val conflictType: String? = null,
    val conflictStatus: String? = null,
    val currentHostVersion: Long? = null,
)

data class OutboundBatchUploadSummary(
    val batchId: String? = null,
    val evaluatedCount: Int = 0,
    val acceptedCount: Int = 0,
    val alreadyAppliedCount: Int = 0,
    val retryableCount: Int = 0,
    val conflictCount: Int = 0,
    val rejectedCount: Int = 0,
    val authRequiredCount: Int = 0,
    val haltedDueToConnectionState: ClientConnectionState? = null,
    val safeMessage: String = "",
    val processedAtEpochMs: Long? = null,
    val correlationId: String? = null,
) {
    val totalSyncedCount: Int get() = acceptedCount + alreadyAppliedCount
}

object OutboundSyncProtocolCodec {

    private const val META_DEP_MUTATION_KEY = "_dependsOnMutationId"
    private const val META_DEP_SEQUENCE_KEY = "_dependsOnSequenceNumber"

    fun attachDependencyMetadata(
        plainPayloadJson: String,
        dependsOnMutationId: String?,
        dependsOnSequenceNumber: Long?,
    ): String {
        if (dependsOnMutationId.isNullOrBlank() && dependsOnSequenceNumber == null) {
            return plainPayloadJson
        }
        val obj = JSONObject(plainPayloadJson)
        if (!dependsOnMutationId.isNullOrBlank()) {
            obj.put(META_DEP_MUTATION_KEY, dependsOnMutationId.trim())
        }
        if (dependsOnSequenceNumber != null && dependsOnSequenceNumber > 0L) {
            obj.put(META_DEP_SEQUENCE_KEY, dependsOnSequenceNumber)
        }
        return obj.toString()
    }

    fun extractDependencyAndCleanPayload(plainPayloadJson: String): Triple<JSONObject, String?, Long?> {
        val raw = JSONObject(plainPayloadJson)
        val depMutId = raw.optString(META_DEP_MUTATION_KEY).trim().takeIf { it.isNotEmpty() && it != "null" }
        val depSeq = if (raw.has(META_DEP_SEQUENCE_KEY) && !raw.isNull(META_DEP_SEQUENCE_KEY)) {
            raw.optLong(META_DEP_SEQUENCE_KEY).takeIf { it > 0L }
        } else {
            null
        }
        val clean = JSONObject()
        val keys = raw.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k != META_DEP_MUTATION_KEY && k != META_DEP_SEQUENCE_KEY) {
                clean.put(k, raw.get(k))
            }
        }
        return Triple(clean, depMutId, depSeq)
    }

    fun encodeBatchRequest(request: OutboundMutationBatchRequest): JSONObject {
        val arr = JSONArray()
        request.mutations.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("mutation_id", item.mutationId)
                    put("idempotency_key", item.idempotencyKey)
                    put("sequence_number", item.sequenceNumber)
                    put("entity_type", item.entityType)
                    put("entity_id", item.entityId)
                    put("operation_type", item.operationType)
                    put("base_version", item.baseVersion)
                    put("payload_version", item.payloadVersion)
                    put("payload", item.payload)
                    put("actor_user_id", item.actorUserId)
                    put("created_at_client", item.createdAtClient)
                    if (!item.dependsOnMutationId.isNullOrBlank()) {
                        put("depends_on_mutation_id", item.dependsOnMutationId)
                    }
                    if (item.dependsOnSequenceNumber != null && item.dependsOnSequenceNumber > 0L) {
                        put("depends_on_sequence_number", item.dependsOnSequenceNumber)
                    }
                },
            )
        }
        return JSONObject().apply {
            put("batch_id", request.batchId)
            put("client_device_id", request.clientDeviceId)
            put("sent_at_client", request.sentAtClient)
            put("mutations", arr)
        }
    }

    fun decodeBatchRequest(json: JSONObject): OutboundMutationBatchRequest {
        val batchId = json.optString("batch_id", "").trim()
        val clientDeviceId = json.optString("client_device_id", "").trim()
        val sentAtClient = json.optLong("sent_at_client", 0L)
        val mutArray = json.optJSONArray("mutations") ?: JSONArray()
        val items = mutableListOf<OutboundMutationWireItem>()
        for (i in 0 until mutArray.length()) {
            val obj = mutArray.optJSONObject(i)
                ?: throw IllegalArgumentException("Item mutasi pada indeks $i harus berupa objek JSON.")
            val payloadObj = obj.optJSONObject("payload")
                ?: throw IllegalArgumentException("Field 'payload' pada mutasi indeks $i harus berupa objek JSON.")
            val depMutId = obj.optString("depends_on_mutation_id", "")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
            val depSeq = if (obj.has("depends_on_sequence_number") && !obj.isNull("depends_on_sequence_number")) {
                obj.optLong("depends_on_sequence_number", 0L).takeIf { it > 0L }
            } else {
                null
            }
            items += OutboundMutationWireItem(
                mutationId = obj.optString("mutation_id", "").trim(),
                idempotencyKey = obj.optString("idempotency_key", "").trim(),
                sequenceNumber = obj.optLong("sequence_number", -1L),
                entityType = obj.optString("entity_type", "").trim(),
                entityId = obj.optString("entity_id", "").trim(),
                operationType = obj.optString("operation_type", "").trim(),
                baseVersion = obj.optLong("base_version", -1L),
                payloadVersion = obj.optInt("payload_version", -1),
                payload = payloadObj,
                actorUserId = obj.optString("actor_user_id", "").trim(),
                createdAtClient = obj.optLong("created_at_client", 0L),
                dependsOnMutationId = depMutId,
                dependsOnSequenceNumber = depSeq,
            )
        }
        return OutboundMutationBatchRequest(
            batchId = batchId,
            clientDeviceId = clientDeviceId,
            mutations = items,
            sentAtClient = sentAtClient,
        )
    }

    fun encodeBatchResponse(response: OutboundBatchResponse): JSONObject {
        val arr = JSONArray()
        response.results.forEach { res ->
            arr.put(
                JSONObject().apply {
                    put("batch_id", res.batchId)
                    put("mutation_id", res.mutationId)
                    put("status", res.status.code)
                    put("host_transaction_id", res.hostTransactionId ?: JSONObject.NULL)
                    put("acknowledged_at_host", res.acknowledgedAtHost ?: JSONObject.NULL)
                    put("error_code", res.errorCode ?: JSONObject.NULL)
                    put("safe_error_message", res.safeErrorMessage ?: JSONObject.NULL)
                    put("retry_after", res.retryAfterMs ?: JSONObject.NULL)
                    put("conflict_id", res.conflictId ?: JSONObject.NULL)
                    put("conflict_type", res.conflictType ?: JSONObject.NULL)
                    put("conflict_status", res.conflictStatus ?: JSONObject.NULL)
                    put("resolution_strategy", res.resolutionStrategy ?: JSONObject.NULL)
                    put("current_host_version", res.currentHostVersion ?: JSONObject.NULL)
                    put("auto_merged", res.autoMerged)
                },
            )
        }
        return JSONObject().apply {
            put("batch_id", response.batchId)
            put("processed_at_host", response.processedAtHost)
            put("results", arr)
        }
    }

    fun decodeBatchResponse(json: JSONObject): OutboundBatchResponse {
        val batchId = json.optString("batch_id", "").trim()
        val processedAtHost = json.optLong("processed_at_host", System.currentTimeMillis())
        val arr = json.optJSONArray("results") ?: JSONArray()
        val list = mutableListOf<OutboundMutationResultItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val status = HostMutationResponseStatus.fromCode(obj.optString("status"))
                ?: HostMutationResponseStatus.RETRYABLE
            val hostTrx = obj.optString("host_transaction_id", "")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
            val ackAt = if (obj.has("acknowledged_at_host") && !obj.isNull("acknowledged_at_host")) {
                obj.optLong("acknowledged_at_host", 0L).takeIf { it > 0L }
            } else {
                null
            }
            val errCode = obj.optString("error_code", "")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
            val errMsg = obj.optString("safe_error_message", "")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
            val retryAfter = if (obj.has("retry_after") && !obj.isNull("retry_after")) {
                obj.optLong("retry_after", 0L).takeIf { it > 0L }
            } else {
                null
            }
            val conflictId = obj.optString("conflict_id", "")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
            val conflictType = obj.optString("conflict_type", "")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
            val conflictStatus = obj.optString("conflict_status", "")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
            val resolutionStrategy = obj.optString("resolution_strategy", "")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
            val currentHostVer = if (obj.has("current_host_version") && !obj.isNull("current_host_version")) {
                obj.optLong("current_host_version", -1L).takeIf { it >= 0L }
            } else {
                null
            }
            val autoMerged = obj.optBoolean("auto_merged", false)
            list += OutboundMutationResultItem(
                batchId = obj.optString("batch_id", batchId).ifBlank { batchId },
                mutationId = obj.optString("mutation_id", "").trim(),
                status = status,
                hostTransactionId = hostTrx,
                acknowledgedAtHost = ackAt,
                errorCode = errCode,
                safeErrorMessage = errMsg,
                retryAfterMs = retryAfter,
                conflictId = conflictId,
                conflictType = conflictType,
                conflictStatus = conflictStatus,
                resolutionStrategy = resolutionStrategy,
                currentHostVersion = currentHostVer,
                autoMerged = autoMerged,
            )
        }
        return OutboundBatchResponse(
            batchId = batchId,
            processedAtHost = processedAtHost,
            results = list,
        )
    }

    fun encodeLookupResponse(res: HostMutationLookupResponse): JSONObject {
        return JSONObject().apply {
            put("found", res.found)
            put("mutation_id", res.mutationId)
            put("status", res.status?.code ?: JSONObject.NULL)
            put("host_transaction_id", res.hostTransactionId ?: JSONObject.NULL)
            put("acknowledged_at_host", res.acknowledgedAtHost ?: JSONObject.NULL)
            put("error_code", res.errorCode ?: JSONObject.NULL)
            put("safe_error_message", res.safeErrorMessage ?: JSONObject.NULL)
            put("conflict_id", res.conflictId ?: JSONObject.NULL)
            put("conflict_type", res.conflictType ?: JSONObject.NULL)
            put("conflict_status", res.conflictStatus ?: JSONObject.NULL)
            put("current_host_version", res.currentHostVersion ?: JSONObject.NULL)
        }
    }

    fun decodeLookupResponse(json: JSONObject): HostMutationLookupResponse {
        val status = HostMutationResponseStatus.fromCode(json.optString("status"))
        return HostMutationLookupResponse(
            found = json.optBoolean("found", false),
            mutationId = json.optString("mutation_id", "").trim(),
            status = status,
            hostTransactionId = json.optString("host_transaction_id", "").trim().takeIf { it.isNotEmpty() && it != "null" },
            acknowledgedAtHost = if (json.has("acknowledged_at_host") && !json.isNull("acknowledged_at_host")) {
                json.optLong("acknowledged_at_host", 0L).takeIf { it > 0L }
            } else {
                null
            },
            errorCode = json.optString("error_code", "").trim().takeIf { it.isNotEmpty() && it != "null" },
            safeErrorMessage = json.optString("safe_error_message", "").trim().takeIf { it.isNotEmpty() && it != "null" },
            conflictId = json.optString("conflict_id", "").trim().takeIf { it.isNotEmpty() && it != "null" },
            conflictType = json.optString("conflict_type", "").trim().takeIf { it.isNotEmpty() && it != "null" },
            conflictStatus = json.optString("conflict_status", "").trim().takeIf { it.isNotEmpty() && it != "null" },
            currentHostVersion = if (json.has("current_host_version") && !json.isNull("current_host_version")) {
                json.optLong("current_host_version", -1L).takeIf { it >= 0L }
            } else {
                null
            },
        )
    }

    /**
     * Kanonisasi JSON + digest SHA-256 deterministik untuk pemeriksaan kesamaan payload idempotency key.
     */
    fun computeMutationFingerprintSha256(item: OutboundMutationWireItem): String {
        val canonicalEnvelope = buildCanonicalJsonString(
            JSONObject().apply {
                put("entity_type", item.entityType.trim().uppercase())
                put("entity_id", item.entityId.trim())
                put("operation_type", item.operationType.trim().uppercase())
                put("base_version", item.baseVersion)
                put("payload_version", item.payloadVersion)
                put("payload", item.payload)
            },
        )
        return sha256Hex(canonicalEnvelope)
    }

    fun buildCanonicalJsonString(value: Any?): String {
        return when (value) {
            null, JSONObject.NULL -> "null"
            is JSONObject -> {
                val sortedKeys = value.keys().asSequence().toList().sorted()
                sortedKeys.joinToString(prefix = "{", postfix = "}", separator = ",") { key ->
                    "${JSONObject.quote(key)}:${buildCanonicalJsonString(value.get(key))}"
                }
            }
            is JSONArray -> {
                (0 until value.length()).joinToString(prefix = "[", postfix = "]", separator = ",") { idx ->
                    buildCanonicalJsonString(value.get(idx))
                }
            }
            is String -> JSONObject.quote(value)
            else -> value.toString()
        }
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
