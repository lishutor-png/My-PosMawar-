package com.example.data.local.client.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.local.common.DatabaseConstants

/**
 * Cache read-only daftar keluarga yang disinkronkan dari HP Host pada perangkat Client.
 */
@Entity(
    tableName = "client_cached_families",
    indices = [
        Index(value = ["head_of_family_name"]),
        Index(value = ["is_deleted"]),
    ],
)
data class ClientCachedFamilyEntity(
    @PrimaryKey
    @ColumnInfo(name = "family_id")
    val familyId: String,
    @ColumnInfo(name = "head_of_family_name")
    val headOfFamilyName: String,
    @ColumnInfo(name = "address")
    val address: String,
    @ColumnInfo(name = "rw")
    val rw: String,
    @ColumnInfo(name = "version")
    val version: Long,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "synced_at")
    val syncedAt: Long,
    @ColumnInfo(name = "rt")
    val rt: String? = null,
    @ColumnInfo(name = "village")
    val village: String = "Kelurahan Manyaran",
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "last_change_sequence")
    val lastChangeSequence: Long = 0L,
    @ColumnInfo(name = "has_pending_conflict")
    val hasPendingConflict: Boolean = false,
)

/**
 * Cache peserta lokal di HP Client (menggunakan permanent participantId yang sama dengan Host).
 */
@Entity(
    tableName = "client_cached_participants",
    indices = [
        Index(value = ["participant_code"], unique = true),
        Index(value = ["family_id"]),
        Index(value = ["primary_category", "is_deleted"]),
        Index(value = ["normalized_name"]),
    ],
)
data class ClientCachedParticipantEntity(
    @PrimaryKey
    @ColumnInfo(name = "participant_id")
    val participantId: String,
    @ColumnInfo(name = "family_id")
    val familyId: String? = null,
    @ColumnInfo(name = "participant_code")
    val participantCode: String,
    @ColumnInfo(name = "full_name")
    val fullName: String,
    @ColumnInfo(name = "normalized_name")
    val normalizedName: String,
    @ColumnInfo(name = "birth_date")
    val birthDate: String,
    @ColumnInfo(name = "primary_category")
    val primaryCategory: String,
    @ColumnInfo(name = "address")
    val address: String,
    @ColumnInfo(name = "primary_contact")
    val primaryContact: String? = null,
    @ColumnInfo(name = "qr_token")
    val qrToken: String? = null,
    @ColumnInfo(name = "version")
    val version: Long,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "synced_at")
    val syncedAt: Long,
    @ColumnInfo(name = "gender")
    val gender: String = "",
    @ColumnInfo(name = "status")
    val status: String = DatabaseConstants.ParticipantStatus.AKTIF,
    @ColumnInfo(name = "guardian_name")
    val guardianName: String? = null,
    @ColumnInfo(name = "guardian_relationship")
    val guardianRelationship: String? = null,
    @ColumnInfo(name = "registration_note")
    val registrationNote: String? = null,
    @ColumnInfo(name = "last_change_sequence")
    val lastChangeSequence: Long = 0L,
    @ColumnInfo(name = "has_pending_conflict")
    val hasPendingConflict: Boolean = false,
)

/**
 * Cache sesi Posyandu aktif di perangkat Client.
 */
@Entity(
    tableName = "client_cached_sessions",
    indices = [
        Index(value = ["session_date"]),
        Index(value = ["is_deleted"]),
    ],
)
data class ClientCachedSessionEntity(
    @PrimaryKey
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "session_code")
    val sessionCode: String,
    @ColumnInfo(name = "session_date")
    val sessionDate: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "version")
    val version: Long,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "synced_at")
    val syncedAt: Long,
    @ColumnInfo(name = "location_name")
    val locationName: String = "",
    @ColumnInfo(name = "target_category_scope")
    val targetCategoryScope: String = DatabaseConstants.SessionCategoryScope.SEMUA,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "person_in_charge_user_id")
    val personInChargeUserId: String? = null,
    @ColumnInfo(name = "last_change_sequence")
    val lastChangeSequence: Long = 0L,
    @ColumnInfo(name = "has_pending_conflict")
    val hasPendingConflict: Boolean = false,
)

/**
 * Antrean mutasi offline di HP Client sebelum dikirim ke server Host (Tahap 8A+).
 */
@Entity(
    tableName = "client_pending_mutations",
    indices = [
        Index(value = ["status"]),
        Index(value = ["entity_type", "entity_id"]),
        Index(value = ["idempotency_key"], unique = true),
        Index(value = ["client_device_id", "sequence_number"], unique = true),
        Index(value = ["actor_user_id", "status"]),
        Index(value = ["next_retry_at"]),
    ],
)
data class ClientPendingMutationEntity(
    @PrimaryKey
    @ColumnInfo(name = "mutation_id")
    val mutationId: String,
    @ColumnInfo(name = "client_device_id")
    val clientDeviceId: String = "",
    @ColumnInfo(name = "entity_type")
    val entityType: String,
    @ColumnInfo(name = "entity_id")
    val entityId: String,
    @ColumnInfo(name = "operation_type")
    val operationType: String,
    @ColumnInfo(name = "base_version")
    val baseVersion: Long,
    @ColumnInfo(name = "payload_json")
    val payloadJson: String,
    @ColumnInfo(name = "payload_version")
    val payloadVersion: Int = 1,
    @ColumnInfo(name = "is_payload_encrypted")
    val isPayloadEncrypted: Boolean = false,
    @ColumnInfo(name = "idempotency_key")
    val idempotencyKey: String,
    @ColumnInfo(name = "sequence_number")
    val sequenceNumber: Long = 0L,
    @ColumnInfo(name = "actor_user_id")
    val actorUserId: String? = null,
    @ColumnInfo(name = "actor_role_code")
    val actorRoleCode: String? = null,
    @ColumnInfo(name = "operation_policy")
    val operationPolicy: String = DatabaseConstants.OfflineOperationPolicy.OFFLINE_QUEUE_ALLOWED,
    @ColumnInfo(name = "status")
    val status: String = DatabaseConstants.ClientMutationStatus.PENDING,
    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0,
    @ColumnInfo(name = "created_at_client")
    val createdAtClient: Long = 0L,
    @ColumnInfo(name = "last_attempt_at")
    val lastAttemptAt: Long? = null,
    @ColumnInfo(name = "next_retry_at")
    val nextRetryAt: Long? = null,
    @ColumnInfo(name = "last_error_code")
    val lastErrorCode: String? = null,
    @ColumnInfo(name = "last_error_message")
    val lastErrorMessage: String? = null,
    @ColumnInfo(name = "acknowledged_at_host")
    val acknowledgedAtHost: Long? = null,
    @ColumnInfo(name = "host_transaction_id")
    val hostTransactionId: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

/**
 * Log sinkronisasi lokal perangkat Client.
 */
@Entity(
    tableName = "client_sync_logs",
    indices = [
        Index(value = ["logged_at"]),
        Index(value = ["mutation_id"]),
    ],
)
data class ClientSyncLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "log_id")
    val logId: String,
    @ColumnInfo(name = "mutation_id")
    val mutationId: String? = null,
    @ColumnInfo(name = "client_device_id")
    val clientDeviceId: String? = null,
    @ColumnInfo(name = "actor_user_id")
    val actorUserId: String? = null,
    @ColumnInfo(name = "connection_status")
    val connectionStatus: String? = null,
    @ColumnInfo(name = "error_code")
    val errorCode: String? = null,
    @ColumnInfo(name = "outcome")
    val outcome: String,
    @ColumnInfo(name = "message")
    val message: String,
    @ColumnInfo(name = "logged_at")
    val loggedAt: Long,
)

/**
 * Konfigurasi koneksi & status pairing lokal perangkat Client terhadap Host.
 */
@Entity(tableName = "client_device_state")
data class ClientDeviceStateEntity(
    @PrimaryKey
    @ColumnInfo(name = "state_id")
    val stateId: String = "singleton_client_state",
    @ColumnInfo(name = "client_device_id")
    val clientDeviceId: String? = null,
    @ColumnInfo(name = "paired_host_device_id")
    val pairedHostDeviceId: String? = null,
    @ColumnInfo(name = "paired_host_ip")
    val pairedHostIp: String? = null,
    @ColumnInfo(name = "paired_host_port")
    val pairedHostPort: Int? = null,
    @ColumnInfo(name = "last_sequence_number")
    val lastSequenceNumber: Long = 0L,
    @ColumnInfo(name = "connection_status")
    val connectionStatus: String = DatabaseConstants.ClientConnectionStatus.OFFLINE,
    @ColumnInfo(name = "last_connected_at")
    val lastConnectedAt: Long? = null,
    @ColumnInfo(name = "last_checked_at")
    val lastCheckedAt: Long? = null,
    @ColumnInfo(name = "last_auth_status")
    val lastAuthStatus: String? = null,
    @ColumnInfo(name = "last_cert_status")
    val lastCertStatus: String? = null,
    @ColumnInfo(name = "last_error_code")
    val lastErrorCode: String? = null,
    @ColumnInfo(name = "last_error_message")
    val lastErrorMessage: String? = null,
    @ColumnInfo(name = "last_sync_epoch_ms")
    val lastSyncEpochMs: Long? = null,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

/**
 * Status cursor & progres sinkronisasi inbound Host -> Client per scope sinkronisasi (Tahap 8C).
 */
@Entity(tableName = "client_inbound_sync_state")
data class ClientInboundSyncStateEntity(
    @PrimaryKey
    @ColumnInfo(name = "sync_scope_key")
    val syncScopeKey: String = "DEFAULT",
    @ColumnInfo(name = "last_cursor")
    val lastCursor: Long = 0L,
    @ColumnInfo(name = "last_snapshot_watermark")
    val lastSnapshotWatermark: Long = 0L,
    @ColumnInfo(name = "last_inbound_sync_epoch_ms")
    val lastInboundSyncEpochMs: Long? = null,
    @ColumnInfo(name = "inbound_status")
    val inboundStatus: String = DatabaseConstants.InboundSyncStatus.IDLE,
    @ColumnInfo(name = "full_resync_required")
    val fullResyncRequired: Boolean = false,
    @ColumnInfo(name = "resync_reason")
    val resyncReason: String? = null,
    @ColumnInfo(name = "consecutive_failures")
    val consecutiveFailures: Int = 0,
    @ColumnInfo(name = "next_retry_at_epoch_ms")
    val nextRetryAtEpochMs: Long? = null,
    @ColumnInfo(name = "last_error_code")
    val lastErrorCode: String? = null,
    @ColumnInfo(name = "last_safe_error_message")
    val lastSafeErrorMessage: String? = null,
    @ColumnInfo(name = "last_applied_count")
    val lastAppliedCount: Int = 0,
    @ColumnInfo(name = "last_skipped_count")
    val lastSkippedCount: Int = 0,
    @ColumnInfo(name = "last_deferred_conflict_count")
    val lastDeferredConflictCount: Int = 0,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

/**
 * Ringkasan status konflik sinkronisasi yang disinkronkan/diterima Client dari Host (Tahap 8D).
 * Hanya menyimpan metadata aman tanpa PII sensitif (NIK/KK/PIN/token/temuan klinis).
 */
@Entity(
    tableName = "client_conflict_summaries",
    indices = [
        Index(value = ["conflict_status", "updated_at"]),
        Index(value = ["entity_type", "entity_id"]),
        Index(value = ["mutation_id"]),
    ],
)
data class ClientConflictSummaryEntity(
    @PrimaryKey
    @ColumnInfo(name = "conflict_id")
    val conflictId: String,
    @ColumnInfo(name = "mutation_id")
    val mutationId: String? = null,
    @ColumnInfo(name = "entity_type")
    val entityType: String,
    @ColumnInfo(name = "entity_id")
    val entityId: String,
    @ColumnInfo(name = "entity_display_label")
    val entityDisplayLabel: String? = null,
    @ColumnInfo(name = "conflict_type")
    val conflictType: String,
    @ColumnInfo(name = "conflict_status")
    val conflictStatus: String,
    @ColumnInfo(name = "severity")
    val severity: String,
    @ColumnInfo(name = "client_base_version")
    val clientBaseVersion: Long,
    @ColumnInfo(name = "current_host_version")
    val currentHostVersion: Long,
    @ColumnInfo(name = "safe_summary")
    val safeSummary: String,
    @ColumnInfo(name = "resolution_strategy")
    val resolutionStrategy: String? = null,
    @ColumnInfo(name = "resolution_note")
    val resolutionNote: String? = null,
    @ColumnInfo(name = "detected_at")
    val detectedAt: Long,
    @ColumnInfo(name = "resolved_at")
    val resolvedAt: Long? = null,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

