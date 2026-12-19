package com.example.data.local.host.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.local.common.DatabaseConstants

@Entity(
    tableName = "sync_queue",
    indices = [
        Index(value = ["status"]),
        Index(value = ["entity_type", "entity_id"]),
        Index(value = ["idempotency_key"], unique = true),
    ],
)
data class SyncQueueEntity(
    @PrimaryKey
    @ColumnInfo(name = "queue_id")
    val queueId: String,
    @ColumnInfo(name = "target_device_id")
    val targetDeviceId: String? = null,
    @ColumnInfo(name = "entity_type")
    val entityType: String,
    @ColumnInfo(name = "entity_id")
    val entityId: String,
    @ColumnInfo(name = "operation_type")
    val operationType: String,
    @ColumnInfo(name = "payload_json")
    val payloadJson: String,
    @ColumnInfo(name = "entity_version")
    val entityVersion: Long,
    @ColumnInfo(name = "idempotency_key")
    val idempotencyKey: String,
    @ColumnInfo(name = "status")
    val status: String = DatabaseConstants.SyncStatus.PENDING,
    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0,
    @ColumnInfo(name = "last_error")
    val lastError: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Entity(
    tableName = "sync_logs",
    foreignKeys = [
        ForeignKey(
            entity = SyncQueueEntity::class,
            parentColumns = ["queue_id"],
            childColumns = ["queue_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["queue_id"]),
        Index(value = ["device_id"]),
        Index(value = ["logged_at"]),
    ],
)
data class SyncLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "sync_log_id")
    val syncLogId: String,
    @ColumnInfo(name = "queue_id")
    val queueId: String? = null,
    @ColumnInfo(name = "device_id")
    val deviceId: String? = null,
    @ColumnInfo(name = "direction")
    val direction: String,
    @ColumnInfo(name = "outcome")
    val outcome: String,
    @ColumnInfo(name = "message")
    val message: String,
    @ColumnInfo(name = "logged_at")
    val loggedAt: Long,
)

@Entity(
    tableName = "audit_logs",
    indices = [
        Index(value = ["table_name", "record_id"]),
        Index(value = ["actor_user_id"]),
        Index(value = ["created_at"]),
    ],
)
data class AuditLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "audit_id")
    val auditId: String,
    @ColumnInfo(name = "table_name")
    val tableName: String,
    @ColumnInfo(name = "record_id")
    val recordId: String,
    @ColumnInfo(name = "action")
    val action: String,
    @ColumnInfo(name = "actor_user_id")
    val actorUserId: String? = null,
    @ColumnInfo(name = "actor_device_id")
    val actorDeviceId: String? = null,
    @ColumnInfo(name = "summary")
    val summary: String,
    @ColumnInfo(name = "previous_version")
    val previousVersion: Long? = null,
    @ColumnInfo(name = "new_version")
    val newVersion: Long? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)

@Entity(
    tableName = "idempotency_keys",
    indices = [
        Index(value = ["entity_type", "entity_id"]),
        Index(value = ["created_at"]),
    ],
)
data class IdempotencyKeyEntity(
    @PrimaryKey
    @ColumnInfo(name = "idempotency_key")
    val idempotencyKey: String,
    @ColumnInfo(name = "operation_type")
    val operationType: String,
    @ColumnInfo(name = "entity_type")
    val entityType: String,
    @ColumnInfo(name = "entity_id")
    val entityId: String,
    @ColumnInfo(name = "source_device_id")
    val sourceDeviceId: String? = null,
    @ColumnInfo(name = "response_hash")
    val responseHash: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "expires_at")
    val expiresAt: Long? = null,
)

@Entity(
    tableName = "data_transfer_history",
    indices = [
        Index(value = ["transfer_type", "created_at"]),
        Index(value = ["created_at"]),
    ],
)
data class DataTransferHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "transfer_id")
    val transferId: String,
    @ColumnInfo(name = "transfer_type")
    val transferType: String,
    @ColumnInfo(name = "file_format")
    val fileFormat: String,
    @ColumnInfo(name = "file_name")
    val fileName: String,
    @ColumnInfo(name = "total_rows")
    val totalRows: Int,
    @ColumnInfo(name = "valid_rows")
    val validRows: Int,
    @ColumnInfo(name = "invalid_rows")
    val invalidRows: Int,
    @ColumnInfo(name = "duplicate_rows")
    val duplicateRows: Int,
    @ColumnInfo(name = "saved_rows")
    val savedRows: Int,
    @ColumnInfo(name = "skipped_rows")
    val skippedRows: Int,
    @ColumnInfo(name = "updated_rows")
    val updatedRows: Int,
    @ColumnInfo(name = "filter_summary")
    val filterSummary: String? = null,
    @ColumnInfo(name = "exported_columns")
    val exportedColumns: String? = null,
    @ColumnInfo(name = "error_details")
    val errorDetails: String? = null,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "actor_user_id")
    val actorUserId: String? = null,
    @ColumnInfo(name = "actor_device_id")
    val actorDeviceId: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)

/**
 * Jurnal perubahan transaksional Host (Tahap 8C) untuk sinkronisasi inbound Host -> Client.
 * Sequence monotonic bertindak sebagai cursor sinkronisasi dan hanya menyimpan payload non-sensitif.
 */
@Entity(
    tableName = "host_change_journal",
    indices = [
        Index(value = ["change_id"], unique = true),
        Index(value = ["entity_type", "entity_id"]),
        Index(value = ["changed_at"]),
    ],
)
data class HostChangeJournalEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "change_sequence")
    val changeSequence: Long = 0L,
    @ColumnInfo(name = "change_id")
    val changeId: String,
    @ColumnInfo(name = "entity_type")
    val entityType: String,
    @ColumnInfo(name = "entity_id")
    val entityId: String,
    @ColumnInfo(name = "operation")
    val operation: String,
    @ColumnInfo(name = "entity_version")
    val entityVersion: Long,
    @ColumnInfo(name = "payload_json")
    val payloadJson: String? = null,
    @ColumnInfo(name = "tombstone")
    val tombstone: Boolean = false,
    @ColumnInfo(name = "actor_user_id")
    val actorUserId: String? = null,
    @ColumnInfo(name = "origin_device_id")
    val originDeviceId: String? = null,
    @ColumnInfo(name = "changed_at")
    val changedAt: Long,
)

/**
 * Catatan konflik sinkronisasi terdeteksi di Host (Tahap 8D).
 * Hanya menyimpan ringkasan & snapshot yang sudah disanitasi tanpa NIK/KK/PIN/token/temuan klinis sensitif.
 */
@Entity(
    tableName = "conflict_records",
    indices = [
        Index(value = ["dedup_key"], unique = true),
        Index(value = ["conflict_status", "detected_at"]),
        Index(value = ["entity_type", "entity_id"]),
        Index(value = ["mutation_id"]),
        Index(value = ["conflict_type"]),
    ],
)
data class ConflictRecordEntity(
    @PrimaryKey
    @ColumnInfo(name = "conflict_id")
    val conflictId: String,
    @ColumnInfo(name = "dedup_key")
    val dedupKey: String,
    @ColumnInfo(name = "mutation_id")
    val mutationId: String? = null,
    @ColumnInfo(name = "idempotency_key")
    val idempotencyKey: String? = null,
    @ColumnInfo(name = "entity_type")
    val entityType: String,
    @ColumnInfo(name = "entity_id")
    val entityId: String,
    @ColumnInfo(name = "entity_display_label")
    val entityDisplayLabel: String? = null,
    @ColumnInfo(name = "operation_type")
    val operationType: String,
    @ColumnInfo(name = "conflict_type")
    val conflictType: String,
    @ColumnInfo(name = "conflict_status")
    val conflictStatus: String = DatabaseConstants.ConflictStatus.OPEN,
    @ColumnInfo(name = "severity")
    val severity: String = DatabaseConstants.ConflictSeverity.MEDIUM,
    @ColumnInfo(name = "client_base_version")
    val clientBaseVersion: Long,
    @ColumnInfo(name = "current_host_version")
    val currentHostVersion: Long,
    @ColumnInfo(name = "source_device_id")
    val sourceDeviceId: String? = null,
    @ColumnInfo(name = "source_user_id")
    val sourceUserId: String? = null,
    @ColumnInfo(name = "source_role_code")
    val sourceRoleCode: String? = null,
    @ColumnInfo(name = "safe_summary")
    val safeSummary: String,
    @ColumnInfo(name = "reason_code")
    val reasonCode: String,
    @ColumnInfo(name = "base_snapshot_json")
    val baseSnapshotJson: String? = null,
    @ColumnInfo(name = "host_snapshot_json")
    val hostSnapshotJson: String? = null,
    @ColumnInfo(name = "client_snapshot_json")
    val clientSnapshotJson: String? = null,
    @ColumnInfo(name = "merged_snapshot_json")
    val mergedSnapshotJson: String? = null,
    @ColumnInfo(name = "auto_merge_eligible")
    val autoMergeEligible: Boolean = false,
    @ColumnInfo(name = "resolution_strategy")
    val resolutionStrategy: String? = null,
    @ColumnInfo(name = "resolution_note")
    val resolutionNote: String? = null,
    @ColumnInfo(name = "correction_entity_id")
    val correctionEntityId: String? = null,
    @ColumnInfo(name = "detected_at")
    val detectedAt: Long,
    @ColumnInfo(name = "reviewed_by_user_id")
    val reviewedByUserId: String? = null,
    @ColumnInfo(name = "reviewed_at")
    val reviewedAt: Long? = null,
    @ColumnInfo(name = "resolved_by_user_id")
    val resolvedByUserId: String? = null,
    @ColumnInfo(name = "resolved_at")
    val resolvedAt: Long? = null,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

/**
 * Detail konflik per kolom (field-level diff) antara base version, Host, dan Client.
 */
@Entity(
    tableName = "conflict_field_details",
    foreignKeys = [
        ForeignKey(
            entity = ConflictRecordEntity::class,
            parentColumns = ["conflict_id"],
            childColumns = ["conflict_id"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["conflict_id"]),
        Index(value = ["conflict_id", "field_name"], unique = true),
    ],
)
data class ConflictFieldDetailEntity(
    @PrimaryKey
    @ColumnInfo(name = "field_detail_id")
    val fieldDetailId: String,
    @ColumnInfo(name = "conflict_id")
    val conflictId: String,
    @ColumnInfo(name = "field_name")
    val fieldName: String,
    @ColumnInfo(name = "field_label")
    val fieldLabel: String,
    @ColumnInfo(name = "field_group")
    val fieldGroup: String? = null,
    @ColumnInfo(name = "is_sensitive")
    val isSensitive: Boolean = false,
    @ColumnInfo(name = "base_value")
    val baseValue: String? = null,
    @ColumnInfo(name = "host_value")
    val hostValue: String? = null,
    @ColumnInfo(name = "client_value")
    val clientValue: String? = null,
    @ColumnInfo(name = "resolved_value")
    val resolvedValue: String? = null,
    @ColumnInfo(name = "field_status")
    val fieldStatus: String,
    @ColumnInfo(name = "chosen_source")
    val chosenSource: String? = null,
)

/**
 * Riwayat audit keputusan dan perubahan status penyelesaian konflik.
 */
@Entity(
    tableName = "conflict_resolution_history",
    foreignKeys = [
        ForeignKey(
            entity = ConflictRecordEntity::class,
            parentColumns = ["conflict_id"],
            childColumns = ["conflict_id"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["conflict_id", "created_at"]),
    ],
)
data class ConflictResolutionHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "history_id")
    val historyId: String,
    @ColumnInfo(name = "conflict_id")
    val conflictId: String,
    @ColumnInfo(name = "action")
    val action: String,
    @ColumnInfo(name = "previous_status")
    val previousStatus: String? = null,
    @ColumnInfo(name = "new_status")
    val newStatus: String,
    @ColumnInfo(name = "strategy")
    val strategy: String? = null,
    @ColumnInfo(name = "actor_user_id")
    val actorUserId: String? = null,
    @ColumnInfo(name = "actor_device_id")
    val actorDeviceId: String? = null,
    @ColumnInfo(name = "note")
    val note: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)



