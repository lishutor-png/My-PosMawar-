package com.example.core.pairing

enum class PairingDeviceStatus(val label: String) {
    PENDING("Menunggu Persetujuan"),
    APPROVED("Disetujui (Menunggu Aktivasi)"),
    REJECTED("Ditolak"),
    ACTIVE("Terhubung & Aktif"),
    REVOKED("Akses Dicabut"),
}

enum class PairingInvitationStatus(val label: String) {
    ACTIVE("Aktif"),
    CONSUMED("Sudah Digunakan"),
    EXPIRED("Kedaluwarsa"),
    CANCELLED("Dibatalkan"),
}

data class HostPairingQrPayload(
    val version: Int = 1,
    val hostUuid: String,
    val hostName: String,
    val ipAddress: String,
    val port: Int,
    val invitationId: String,
    val inviteToken: String,
    val expiresAtEpochMs: Long,
    val certFingerprintSha256: String,
    val reusable: Boolean = false,
)

data class PairingInvitationSnapshot(
    val invitationId: String,
    val qrPayloadString: String,
    val hostUuid: String,
    val hostIp: String,
    val port: Int,
    val certFingerprintSha256: String,
    val createdAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val status: PairingInvitationStatus,
    val isReusable: Boolean = false,
    val usageCount: Int = 0,
    val lastUsedAtEpochMs: Long? = null,
) {
    fun remainingSeconds(nowEpochMs: Long = System.currentTimeMillis()): Long {
        if (status != PairingInvitationStatus.ACTIVE) return 0L
        return ((expiresAtEpochMs - nowEpochMs).coerceAtLeast(0L)) / 1000L
    }

    fun isUsable(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        return status == PairingInvitationStatus.ACTIVE && nowEpochMs < expiresAtEpochMs
    }
}

data class StoredPairingInvitation(
    val invitationId: String,
    val inviteTokenHashSha256: String,
    val hostUuid: String,
    val createdAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val status: PairingInvitationStatus,
    val consumedAtEpochMs: Long? = null,
    val consumedByClientDeviceId: String? = null,
    val cancelledAtEpochMs: Long? = null,
    val isReusable: Boolean = false,
    val usageCount: Int = 0,
    val lastUsedAtEpochMs: Long? = null,
)

data class PairedClientDeviceRecord(
    val clientDeviceId: String,
    val pairingRequestId: String,
    val deviceName: String,
    val deviceModel: String,
    val osVersion: String,
    val appVersion: String,
    val pairingStatus: PairingDeviceStatus,
    val requestedAtEpochMs: Long,
    val approvedAtEpochMs: Long? = null,
    val pairedAtEpochMs: Long? = null,
    val revokedAtEpochMs: Long? = null,
    val revocationReason: String? = null,
    val lastActivityEpochMs: Long,
    val lastKnownIp: String? = null,
    val invitationId: String,
    val pollSecretHashSha256: String? = null,
    val credentialsClaimed: Boolean = false,
    val pendingAccessTokenPlain: String? = null,
    val pendingRefreshTokenPlain: String? = null,
    val accessTokenId: String? = null,
    val accessTokenHashSha256: String? = null,
    val accessTokenExpiresAtEpochMs: Long? = null,
    val refreshTokenId: String? = null,
    val refreshTokenHashSha256: String? = null,
    val refreshTokenExpiresAtEpochMs: Long? = null,
    val hostCertFingerprintSha256: String,
)

data class PairingHistoryItem(
    val auditId: String,
    val action: String,
    val deviceId: String?,
    val summary: String,
    val createdAtEpochMs: Long,
)

data class ClientCredentialRecord(
    val clientDeviceId: String,
    val hostUuid: String,
    val hostName: String,
    val hostIp: String,
    val hostPort: Int,
    val pinnedCertFingerprintSha256: String,
    val accessToken: String,
    val accessTokenExpiresAtEpochMs: Long,
    val refreshToken: String,
    val refreshTokenExpiresAtEpochMs: Long,
    val pairingStatus: PairingDeviceStatus,
    val pairedAtEpochMs: Long,
    val lastVerifiedAtEpochMs: Long,
)

data class ClientPairingUiSnapshot(
    val isPaired: Boolean = false,
    val pairingStatus: PairingDeviceStatus? = null,
    val clientDeviceId: String? = null,
    val hostUuid: String? = null,
    val hostName: String? = null,
    val hostIp: String? = null,
    val hostPort: Int? = null,
    val pinnedCertFingerprintSha256: String? = null,
    val accessTokenExpiresAtEpochMs: Long? = null,
    val refreshTokenExpiresAtEpochMs: Long? = null,
    val lastVerifiedAtEpochMs: Long? = null,
    val isWaitingApproval: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

class PairingSecurityException(
    val code: String,
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
