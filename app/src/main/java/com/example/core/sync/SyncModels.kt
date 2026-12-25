package com.example.core.sync

import com.example.data.local.common.DatabaseConstants

enum class ClientConnectionState(val code: String, val label: String) {
    ONLINE(DatabaseConstants.ClientConnectionStatus.ONLINE, "Terhubung (Online)"),
    OFFLINE(DatabaseConstants.ClientConnectionStatus.OFFLINE, "Offline"),
    RECONNECTING(DatabaseConstants.ClientConnectionStatus.RECONNECTING, "Menyambung Ulang"),
    AUTH_REQUIRED(DatabaseConstants.ClientConnectionStatus.AUTH_REQUIRED, "Autentikasi Diperlukan"),
    HOST_UNAVAILABLE(DatabaseConstants.ClientConnectionStatus.HOST_UNAVAILABLE, "Host Tidak Terjangkau"),
    CERTIFICATE_ERROR(DatabaseConstants.ClientConnectionStatus.CERTIFICATE_ERROR, "Kesalahan Sertifikat TLS");

    companion object {
        fun fromCode(code: String?): ClientConnectionState {
            return entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) } ?: OFFLINE
        }
    }
}

enum class MutationSyncState(val code: String, val label: String) {
    PENDING(DatabaseConstants.ClientMutationStatus.PENDING, "Menunggu sinkronisasi"),
    SYNCING(DatabaseConstants.ClientMutationStatus.SYNCING, "Sedang dikirim"),
    ACKNOWLEDGED(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, "Berhasil diterima dan disimpan Host"),
    RETRY_WAIT(DatabaseConstants.ClientMutationStatus.RETRY_WAIT, "Gagal dikirim"),
    CONFLICT(DatabaseConstants.ClientMutationStatus.CONFLICT, "Konflik data"),
    REJECTED(DatabaseConstants.ClientMutationStatus.REJECTED, "Ditolak Host"),
    CANCELLED(DatabaseConstants.ClientMutationStatus.CANCELLED, "Belum dikirim");

    companion object {
        fun fromCode(code: String?): MutationSyncState {
            return entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) } ?: PENDING
        }
    }
}

enum class OfflineOperationCategory(val code: String, val label: String) {
    READ_ONLY_CACHE(DatabaseConstants.OfflineOperationPolicy.READ_ONLY_CACHE, "Cache Baca Saja"),
    OFFLINE_QUEUE_ALLOWED(DatabaseConstants.OfflineOperationPolicy.OFFLINE_QUEUE_ALLOWED, "Boleh Antre Offline"),
    ONLINE_ONLY(DatabaseConstants.OfflineOperationPolicy.ONLINE_ONLY, "Wajib Online Host"),
    REQUIRES_AUTHORIZATION(DatabaseConstants.OfflineOperationPolicy.REQUIRES_AUTHORIZATION, "Wajib Otorisasi & Online");

    companion object {
        fun fromCode(code: String?): OfflineOperationCategory {
            return entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) }
                ?: ONLINE_ONLY
        }
    }
}

enum class DeviceAuthCheckStatus(val code: String, val label: String) {
    UNPAIRED("UNPAIRED", "Perangkat Belum Dipairing"),
    VALID("DEVICE_VALID", "Token Perangkat Valid"),
    TOKEN_INVALID_OR_EXPIRED("DEVICE_TOKEN_INVALID", "Token Perangkat Tidak Valid / Kedaluwarsa"),
    REVOKED("DEVICE_REVOKED", "Akses Perangkat Dicabut Host"),
    UNKNOWN("DEVICE_UNKNOWN", "Belum Diverifikasi");

    companion object {
        fun fromCode(code: String?): DeviceAuthCheckStatus {
            return entries.firstOrNull { it.code == code } ?: UNKNOWN
        }
    }
}

enum class UserSessionCheckStatus(val code: String, val label: String) {
    LOGGED_OUT("LOGGED_OUT", "Belum Login Kader"),
    VALID("USER_SESSION_VALID", "Sesi Kader Valid"),
    EXPIRED_OR_INVALID("USER_SESSION_EXPIRED", "Sesi Kader Kedaluwarsa / Tidak Valid"),
    UNKNOWN("USER_SESSION_UNKNOWN", "Belum Diverifikasi");

    companion object {
        fun fromCode(code: String?): UserSessionCheckStatus {
            return entries.firstOrNull { it.code == code } ?: UNKNOWN
        }
    }
}

enum class CertificatePinStatus(val code: String, val label: String) {
    NOT_CONFIGURED("CERT_NOT_CONFIGURED", "Belum Ada Pin Sertifikat"),
    PINNED_OK("PINNED_OK", "Sertifikat TLS Terverifikasi"),
    PIN_MISMATCH("PIN_MISMATCH", "Fingerprint Sertifikat TLS Tidak Cocok"),
    UNVERIFIED("CERT_UNVERIFIED", "Belum Diverifikasi");

    companion object {
        fun fromCode(code: String?): CertificatePinStatus {
            return entries.firstOrNull { it.code == code } ?: UNVERIFIED
        }
    }
}

data class HostConnectivityCheckResult(
    val connectionState: ClientConnectionState,
    val checkedAtEpochMs: Long,
    val wifiOrLanAvailable: Boolean,
    val hostAddressReachable: Boolean,
    val tlsPinValid: Boolean,
    val deviceAuthStatus: DeviceAuthCheckStatus,
    val userSessionStatus: UserSessionCheckStatus,
    val certPinStatus: CertificatePinStatus,
    val hostTimeEpochMs: Long? = null,
    val errorCode: String? = null,
    val safeMessage: String,
    val triggerReason: String = "MANUAL",
    val reportedHostUuid: String? = null,
    val latestHostCursor: Long? = null,
    val hostSyncEpoch: String? = null,
)

data class ClientConnectionSnapshot(
    val connectionState: ClientConnectionState = ClientConnectionState.OFFLINE,
    val isChecking: Boolean = false,
    val lastCheckedAtEpochMs: Long? = null,
    val lastConnectedAtEpochMs: Long? = null,
    val pairedHostDeviceId: String? = null,
    val pairedHostIp: String? = null,
    val pairedHostPort: Int? = null,
    val clientDeviceId: String? = null,
    val deviceAuthStatus: DeviceAuthCheckStatus = DeviceAuthCheckStatus.UNKNOWN,
    val userSessionStatus: UserSessionCheckStatus = UserSessionCheckStatus.UNKNOWN,
    val certPinStatus: CertificatePinStatus = CertificatePinStatus.UNVERIFIED,
    val lastErrorCode: String? = null,
    val safeStatusMessage: String = "Menunggu pemeriksaan koneksi Host.",
)

data class OfflineOperationPolicyEntry(
    val operationType: String,
    val displayTitle: String,
    val category: OfflineOperationCategory,
    val stage8aQueueEnabled: Boolean,
    val requiredPermissionCode: String? = null,
    val policyReason: String,
    val outboundSyncAllowed: Boolean = false,
    val supportedEntityTypes: Set<String> = emptySet(),
    val supportedPayloadVersions: Set<Int> = setOf(1),
    val validationRulesSummary: String = "",
    val idempotencyStrategy: String = "IDEMPOTENCY_KEY_AND_PAYLOAD_HASH",
    val conflictStrategy: String = "HOST_AUTHORITATIVE_VALIDATION",
    val dataLimitsSummary: String = "",
    val expiredSessionPolicy: String = "HALT_AND_REQUIRE_REAUTH",
)

data class SyncEnqueueRequest(
    val entityType: String,
    val entityId: String,
    val operationType: String,
    val baseVersion: Long,
    val payloadJson: String,
    val payloadVersion: Int = 1,
    val customMutationId: String? = null,
    val customIdempotencyKey: String? = null,
    val dependsOnMutationId: String? = null,
    val dependsOnSequenceNumber: Long? = null,
)

sealed class SyncEnqueueOutcome {
    data class Queued(
        val mutationId: String,
        val sequenceNumber: Long,
        val idempotencyKey: String,
        val summary: SanitizedMutationSummary,
    ) : SyncEnqueueOutcome()

    data class BlockedByPolicy(
        val operationType: String,
        val category: OfflineOperationCategory,
        val errorCode: String,
        val message: String,
    ) : SyncEnqueueOutcome()

    data class ValidationFailed(
        val errorCode: String,
        val message: String,
    ) : SyncEnqueueOutcome()
}

data class SanitizedMutationSummary(
    val mutationId: String,
    val clientDeviceId: String,
    val entityType: String,
    val entityReference: String,
    val operationType: String,
    val operationLabel: String,
    val category: OfflineOperationCategory,
    val sequenceNumber: Long,
    val status: MutationSyncState,
    val retryCount: Int,
    val createdAtClient: Long,
    val lastAttemptAt: Long?,
    val nextRetryAt: Long?,
    val lastErrorCode: String?,
    val lastErrorSafeMessage: String?,
    val acknowledgedAtHost: Long?,
    val hostTransactionId: String?,
    val isLockedForCurrentUser: Boolean,
    val isPayloadEncrypted: Boolean,
    val isRetryable: Boolean = status == MutationSyncState.PENDING || status == MutationSyncState.RETRY_WAIT,
)

data class SyncLogSummary(
    val logId: String,
    val mutationId: String?,
    val outcome: String,
    val connectionStatus: String?,
    val errorCode: String?,
    val safeMessage: String,
    val loggedAt: Long,
)

data class MutationDetailSnapshot(
    val summary: SanitizedMutationSummary,
    val baseVersion: Long,
    val payloadVersion: Int,
    val idempotencyKey: String,
    val maskedPayloadPreview: String?,
    val accessLockReason: String?,
    val logs: List<SyncLogSummary>,
)

data class SyncQueueCounts(
    val pendingCount: Int = 0,
    val syncingCount: Int = 0,
    val retryWaitCount: Int = 0,
    val conflictCount: Int = 0,
    val rejectedCount: Int = 0,
    val acknowledgedCount: Int = 0,
    val cancelledCount: Int = 0,
) {
    val waitingCount: Int get() = pendingCount + syncingCount + retryWaitCount
    val failedOrConflictCount: Int get() = rejectedCount + conflictCount
    val totalActiveCount: Int get() = waitingCount + failedOrConflictCount
}

data class SyncStatusSnapshot(
    val connection: ClientConnectionSnapshot = ClientConnectionSnapshot(),
    val counts: SyncQueueCounts = SyncQueueCounts(),
    val inbound: InboundSyncStatusSnapshot = InboundSyncStatusSnapshot(),
    val lastSequenceNumber: Long = 0L,
    val lastSyncEpochMs: Long? = null,
    val activeUserId: String? = null,
    val activeUserDisplayName: String? = null,
    val policies: List<OfflineOperationPolicyEntry> = emptyList(),
    val recentLogs: List<SyncLogSummary> = emptyList(),
    val unappliedHostChangeCount: Long? = null,
    val latestHostCursor: Long? = null,
    val hostSyncEpoch: String? = null,
    val lastCorrelationId: String? = null,
    val safeErrorSummary: String? = null,
)
