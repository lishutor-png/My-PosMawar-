package com.example.core.sync

import com.example.data.local.common.DatabaseConstants
import org.json.JSONArray
import org.json.JSONObject

object InboundSyncProtocolConstants {
    const val SCHEMA_VERSION = 1
    const val DEFAULT_DELTA_LIMIT = 50
    const val MAX_DELTA_LIMIT = 200
    const val DEFAULT_SNAPSHOT_LIMIT = 100
    const val MAX_SNAPSHOT_LIMIT = 300
    const val DEFAULT_SCOPE_KEY = "DEFAULT"
}

/**
 * Item perubahan data dari Host ke Client pada protokol inbound sync (Tahap 8C).
 */
data class InboundSyncChangeItem(
    val changeId: String,
    val sequence: Long,
    val entityType: String,
    val entityId: String,
    val operation: String,
    val entityVersion: Long,
    val changedAt: Long,
    val tombstone: Boolean,
    val payload: JSONObject,
)

data class InboundChangesResponse(
    val currentCursor: Long,
    val nextCursor: Long,
    val hasMore: Boolean,
    val requiresFullResync: Boolean,
    val resyncReason: String? = null,
    val serverTimestamp: Long,
    val schemaVersion: Int = InboundSyncProtocolConstants.SCHEMA_VERSION,
    val hostSyncEpoch: String = DEFAULT_HOST_SYNC_EPOCH,
    val latestHostCursor: Long = nextCursor,
    val changes: List<InboundSyncChangeItem>,
)

data class InboundSnapshotResponse(
    val snapshotWatermark: Long,
    val offset: Int,
    val nextOffset: Int,
    val hasMore: Boolean,
    val totalItems: Int,
    val serverTimestamp: Long,
    val schemaVersion: Int = InboundSyncProtocolConstants.SCHEMA_VERSION,
    val hostSyncEpoch: String = DEFAULT_HOST_SYNC_EPOCH,
    val items: List<InboundSyncChangeItem>,
)

data class InboundBatchSummary(
    val syncScopeKey: String = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY,
    val mode: String = "NONE", // DELTA, INITIAL_SNAPSHOT, FULL_RESYNC, NONE
    val appliedCount: Int = 0,
    val skippedStaleOrDuplicateCount: Int = 0,
    val deferredConflictCount: Int = 0,
    val tombstoneCount: Int = 0,
    val previousCursor: Long = 0L,
    val newCursor: Long = 0L,
    val haltedDueToConnectionState: ClientConnectionState? = null,
    val safeMessage: String = "",
    val syncedAtEpochMs: Long? = null,
    val correlationId: String? = null,
    val hostSyncEpoch: String? = null,
    val latestHostCursor: Long? = null,
)

data class InboundSyncStatusSnapshot(
    val syncScopeKey: String = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY,
    val status: String = DatabaseConstants.InboundSyncStatus.IDLE,
    val lastCursor: Long = 0L,
    val lastSnapshotWatermark: Long = 0L,
    val lastInboundSyncEpochMs: Long? = null,
    val fullResyncRequired: Boolean = false,
    val resyncReason: String? = null,
    val consecutiveFailures: Int = 0,
    val nextRetryAtEpochMs: Long? = null,
    val lastErrorCode: String? = null,
    val lastSafeErrorMessage: String? = null,
    val lastAppliedCount: Int = 0,
    val lastSkippedCount: Int = 0,
    val lastDeferredConflictCount: Int = 0,
    val latestHostCursor: Long? = null,
    val hostSyncEpoch: String? = null,
) {
    val statusDisplayLabel: String
        get() = DatabaseConstants.InboundSyncStatus.displayLabel(status)

    val unappliedChangeCount: Long?
        get() = latestHostCursor?.let { (it - lastCursor).coerceAtLeast(0L) }
}

const val DEFAULT_HOST_SYNC_EPOCH = "epoch_initial"

object InboundSyncProtocolCodec {

    private val allowedFamilyKeys = setOf(
        "familyId",
        "headOfFamilyName",
        "address",
        "rt",
        "rw",
        "village",
        "notes",
        "isDeleted",
        "version",
        "updatedAt",
    )

    private val allowedParticipantKeys = setOf(
        "participantId",
        "familyId",
        "participantCode",
        "fullName",
        "normalizedName",
        "gender",
        "birthDate",
        "primaryCategory",
        "address",
        "status",
        "guardianName",
        "guardianRelationship",
        "registrationNote",
        "primaryContact",
        "qrToken",
        "isDeleted",
        "version",
        "updatedAt",
    )

    private val allowedSessionKeys = setOf(
        "sessionId",
        "sessionCode",
        "sessionDate",
        "title",
        "locationName",
        "status",
        "targetCategoryScope",
        "notes",
        "personInChargeUserId",
        "isDeleted",
        "version",
        "updatedAt",
    )

    private val allowedTombstoneKeys = setOf(
        "familyId",
        "participantId",
        "sessionId",
        "status",
        "isDeleted",
        "version",
    )

    /**
     * Filter payload inbound secara ketat (least-privilege allowlist):
     * hanya field non-sensitif sesuai entityType yang diteruskan ke Client.
     * Field sensitif seperti PIN hash, token sesi, NIK, nomor KK, atau payload klinis selalu dibuang.
     */
    fun sanitizeInboundPayload(
        entityType: String,
        rawPayload: JSONObject,
        isTombstone: Boolean,
    ): JSONObject {
        val canonicalType = DatabaseConstants.InboundSyncEntityType.normalize(entityType)
        val allowlist = if (isTombstone) {
            allowedTombstoneKeys
        } else {
            when (canonicalType) {
                DatabaseConstants.InboundSyncEntityType.FAMILY -> allowedFamilyKeys
                DatabaseConstants.InboundSyncEntityType.PARTICIPANT -> allowedParticipantKeys
                DatabaseConstants.InboundSyncEntityType.SESSION -> allowedSessionKeys
                else -> emptySet()
            }
        }
        val clean = JSONObject()
        val keys = rawPayload.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key in allowlist) {
                clean.put(key, rawPayload.get(key))
            }
        }
        return clean
    }

    fun encodeChangeItem(item: InboundSyncChangeItem): JSONObject {
        val sanitized = sanitizeInboundPayload(
            entityType = item.entityType,
            rawPayload = item.payload,
            isTombstone = item.tombstone,
        )
        return JSONObject().apply {
            put("change_id", item.changeId)
            put("sequence", item.sequence)
            put("entity_type", item.entityType)
            put("entity_id", item.entityId)
            put("operation", item.operation)
            put("entity_version", item.entityVersion)
            put("changed_at", item.changedAt)
            put("tombstone", item.tombstone)
            put("payload", sanitized)
        }
    }

    fun decodeChangeItem(obj: JSONObject): InboundSyncChangeItem {
        val entityType = DatabaseConstants.InboundSyncEntityType.normalize(obj.optString("entity_type", ""))
        val tombstone = obj.optBoolean("tombstone", false)
        val rawPayload = obj.optJSONObject("payload") ?: JSONObject()
        return InboundSyncChangeItem(
            changeId = obj.optString("change_id", "").trim(),
            sequence = obj.optLong("sequence", 0L),
            entityType = entityType,
            entityId = obj.optString("entity_id", "").trim(),
            operation = obj.optString("operation", "").trim().uppercase(),
            entityVersion = obj.optLong("entity_version", 1L),
            changedAt = obj.optLong("changed_at", 0L),
            tombstone = tombstone,
            payload = sanitizeInboundPayload(entityType, rawPayload, tombstone),
        )
    }

    fun encodeChangesResponse(response: InboundChangesResponse): JSONObject {
        val arr = JSONArray()
        response.changes.forEach { arr.put(encodeChangeItem(it)) }
        return JSONObject().apply {
            put("current_cursor", response.currentCursor)
            put("next_cursor", response.nextCursor)
            put("has_more", response.hasMore)
            put("requires_full_resync", response.requiresFullResync)
            put("resync_reason", response.resyncReason ?: JSONObject.NULL)
            put("server_timestamp", response.serverTimestamp)
            put("schema_version", response.schemaVersion)
            put("host_sync_epoch", response.hostSyncEpoch)
            put("latest_host_cursor", response.latestHostCursor)
            put("changes", arr)
        }
    }

    fun decodeChangesResponse(json: JSONObject): InboundChangesResponse {
        val arr = json.optJSONArray("changes") ?: JSONArray()
        val items = mutableListOf<InboundSyncChangeItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            items += decodeChangeItem(obj)
        }
        val resyncReason = json.optString("resync_reason", "")
            .trim()
            .takeIf { it.isNotEmpty() && it != "null" }
        val nextCursor = json.optLong("next_cursor", 0L)
        val epoch = json.optString("host_sync_epoch", DEFAULT_HOST_SYNC_EPOCH)
            .trim()
            .takeIf { it.isNotEmpty() && it != "null" } ?: DEFAULT_HOST_SYNC_EPOCH
        val latestCursor = if (json.has("latest_host_cursor") && !json.isNull("latest_host_cursor")) {
            json.optLong("latest_host_cursor", nextCursor)
        } else {
            nextCursor
        }
        return InboundChangesResponse(
            currentCursor = json.optLong("current_cursor", 0L),
            nextCursor = nextCursor,
            hasMore = json.optBoolean("has_more", false),
            requiresFullResync = json.optBoolean("requires_full_resync", false),
            resyncReason = resyncReason,
            serverTimestamp = json.optLong("server_timestamp", System.currentTimeMillis()),
            schemaVersion = json.optInt("schema_version", InboundSyncProtocolConstants.SCHEMA_VERSION),
            hostSyncEpoch = epoch,
            latestHostCursor = latestCursor,
            changes = items,
        )
    }

    fun encodeSnapshotResponse(response: InboundSnapshotResponse): JSONObject {
        val arr = JSONArray()
        response.items.forEach { arr.put(encodeChangeItem(it)) }
        return JSONObject().apply {
            put("snapshot_watermark", response.snapshotWatermark)
            put("offset", response.offset)
            put("next_offset", response.nextOffset)
            put("has_more", response.hasMore)
            put("total_items", response.totalItems)
            put("server_timestamp", response.serverTimestamp)
            put("schema_version", response.schemaVersion)
            put("host_sync_epoch", response.hostSyncEpoch)
            put("items", arr)
        }
    }

    fun decodeSnapshotResponse(json: JSONObject): InboundSnapshotResponse {
        val arr = json.optJSONArray("items") ?: JSONArray()
        val items = mutableListOf<InboundSyncChangeItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            items += decodeChangeItem(obj)
        }
        val epoch = json.optString("host_sync_epoch", DEFAULT_HOST_SYNC_EPOCH)
            .trim()
            .takeIf { it.isNotEmpty() && it != "null" } ?: DEFAULT_HOST_SYNC_EPOCH
        return InboundSnapshotResponse(
            snapshotWatermark = json.optLong("snapshot_watermark", 0L),
            offset = json.optInt("offset", 0),
            nextOffset = json.optInt("next_offset", 0),
            hasMore = json.optBoolean("has_more", false),
            totalItems = json.optInt("total_items", items.size),
            serverTimestamp = json.optLong("server_timestamp", System.currentTimeMillis()),
            schemaVersion = json.optInt("schema_version", InboundSyncProtocolConstants.SCHEMA_VERSION),
            hostSyncEpoch = epoch,
            items = items,
        )
    }
}
