package com.example.core.pairing

import android.content.Context
import android.util.Base64
import androidx.room.withTransaction
import com.example.core.backup.BackupCrypto
import com.example.core.hostserver.HostAuthValidationResult
import com.example.core.hostserver.HostAuthValidator
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerConstants
import com.example.data.local.HostDatabaseController
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.DeviceEntity
import com.example.data.local.host.entity.PermissionEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

sealed class PairingRequestSubmitOutcome {
    data class Created(
        val pairingRequestId: String,
        val clientDeviceId: String,
        val pollSecret: String,
        val status: PairingDeviceStatus,
    ) : PairingRequestSubmitOutcome()

    data class Rejected(
        val httpStatusCode: Int,
        val errorCode: String,
        val message: String,
    ) : PairingRequestSubmitOutcome()
}

sealed class PairingPollOutcome {
    data class Pending(val clientDeviceId: String, val status: PairingDeviceStatus) : PairingPollOutcome()
    data class Rejected(val clientDeviceId: String, val reason: String) : PairingPollOutcome()
    data class Revoked(val clientDeviceId: String, val reason: String) : PairingPollOutcome()
    data class ApprovedWithCredentials(
        val clientDeviceId: String,
        val hostUuid: String,
        val hostName: String,
        val accessToken: String,
        val accessTokenExpiresAtEpochMs: Long,
        val refreshToken: String,
        val refreshTokenExpiresAtEpochMs: Long,
        val status: PairingDeviceStatus,
    ) : PairingPollOutcome()

    data class Failed(
        val httpStatusCode: Int,
        val errorCode: String,
        val message: String,
    ) : PairingPollOutcome()
}

sealed class TokenRefreshOutcome {
    data class Rotated(
        val clientDeviceId: String,
        val accessToken: String,
        val accessTokenExpiresAtEpochMs: Long,
        val refreshToken: String,
        val refreshTokenExpiresAtEpochMs: Long,
    ) : TokenRefreshOutcome()

    data class Failed(
        val httpStatusCode: Int,
        val errorCode: String,
        val message: String,
    ) : TokenRefreshOutcome()
}

/**
 * Pengelola inti Pairing QR aman dan registrasi perangkat Client pada HP Host.
 *
 * ATURAN KEAMANAN:
 * - Undangan pairing berumur singkat (~3 menit), sekali pakai, acak >=256-bit, dan hanya
 *   disimpan sebagai hash SHA-256 pada penyimpanan terenkripsi AndroidKeyStore.
 * - Tidak pernah ada auto-approve saat QR dipindai; kader Host wajib menyetujui manual.
 * - Refresh token dan access token tersimpan sebagai hash SHA-256, unik per Client, dapat
 *   dirotasi, dan langsung mati total saat status perangkat dicabut (`REVOKED`).
 * - Percobaan pairing gagal dibatasi rate-limiter per IP dan dicatat ke `audit_logs` tanpa
 *   membocorkan token rahasia.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HostPairingManager(
    private val databaseController: HostDatabaseController,
    private val identityStore: HostIdentityStore,
    private val certificateManager: HostCertificateManager,
    private val vaultStore: HostPairingVaultStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val accessTokenTtlMs: Long = DEFAULT_ACCESS_TOKEN_TTL_MS,
    private val refreshTokenTtlMs: Long = DEFAULT_REFRESH_TOKEN_TTL_MS,
    private val defaultInvitationTtlMs: Long = DEFAULT_INVITATION_TTL_MS,
    private val maxFailedAttemptsPerWindow: Int = DEFAULT_RATE_LIMIT_MAX_ATTEMPTS,
    private val rateLimitWindowMs: Long = DEFAULT_RATE_LIMIT_WINDOW_MS,
) : HostAuthValidator {

    private val mutex = Mutex()
    private val random = SecureRandom()
    private val failedAttemptsByIp = HashMap<String, MutableList<Long>>()

    private val _activeInvitation = MutableStateFlow<PairingInvitationSnapshot?>(null)
    val activeInvitation: StateFlow<PairingInvitationSnapshot?> = _activeInvitation.asStateFlow()

    private val _devicesSnapshot = MutableStateFlow<List<PairedClientDeviceRecord>>(emptyList())
    val devicesSnapshot: StateFlow<List<PairedClientDeviceRecord>> = _devicesSnapshot.asStateFlow()

    init {
        refreshFromVault()
    }

    fun refreshFromVault() {
        val data = vaultStore.read()
        _devicesSnapshot.value = data.devices.sortedByDescending { it.requestedAtEpochMs }
        val active = _activeInvitation.value
        if (active != null && clock() >= active.expiresAtEpochMs) {
            _activeInvitation.value = active.copy(status = PairingInvitationStatus.EXPIRED)
        }
    }

    fun observePairingHistory(): Flow<List<PairingHistoryItem>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.syncSecurityDao().observePairingAuditLogs(limit = 100).map { rows ->
                rows.map { row ->
                    PairingHistoryItem(
                        auditId = row.auditId,
                        action = row.action,
                        deviceId = row.recordId,
                        summary = row.summary,
                        createdAtEpochMs = row.createdAt,
                    )
                }
            }
        }
    }

    suspend fun getPairingHistory(): List<PairingHistoryItem> {
        return databaseController.hostDatabase.syncSecurityDao()
            .getPairingAuditLogs(limit = 100)
            .map { row ->
                PairingHistoryItem(
                    auditId = row.auditId,
                    action = row.action,
                    deviceId = row.recordId,
                    summary = row.summary,
                    createdAtEpochMs = row.createdAt,
                )
            }
    }

    suspend fun activateReusableInvitation(
        hostIp: String,
        port: Int,
        ttlMs: Long = DEFAULT_REUSABLE_INVITATION_TTL_MS,
    ): PairingInvitationSnapshot {
        return generateInvitation(
            hostIp = hostIp,
            port = port,
            ttlMs = ttlMs,
            reusable = true,
            useCompactQr = true,
            auditActionOverride = DatabaseConstants.AuditAction.PAIRING_INVITATION_CREATED,
            auditSummaryOverride = "QR undangan pairing reusable diaktifkan untuk banyak perangkat Kader (berlaku ${(ttlMs.coerceIn(10_000L, MAX_REUSABLE_INVITATION_TTL_MS) / 60_000L).coerceAtLeast(1L)} menit)",
        )
    }

    suspend fun refreshReusableInvitation(
        hostIp: String,
        port: Int,
        ttlMs: Long = DEFAULT_REUSABLE_INVITATION_TTL_MS,
    ): PairingInvitationSnapshot {
        return generateInvitation(
            hostIp = hostIp,
            port = port,
            ttlMs = ttlMs,
            reusable = true,
            useCompactQr = true,
            auditActionOverride = DatabaseConstants.AuditAction.PAIRING_INVITATION_CREATED,
            auditSummaryOverride = "QR pairing reusable diperbarui oleh Host. QR lama dinonaktifkan; perangkat terdaftar tetap aktif.",
        )
    }

    suspend fun reopenRegistration(
        hostIp: String,
        port: Int,
        ttlMs: Long = DEFAULT_REUSABLE_INVITATION_TTL_MS,
    ): PairingInvitationSnapshot {
        return generateInvitation(
            hostIp = hostIp,
            port = port,
            ttlMs = ttlMs,
            reusable = true,
            useCompactQr = true,
            auditActionOverride = DatabaseConstants.AuditAction.PAIRING_REGISTRATION_REOPENED,
            auditSummaryOverride = "Pendaftaran perangkat Kader dibuka kembali dengan QR undangan reusable baru.",
        )
    }

    suspend fun generateInvitation(
        hostIp: String,
        port: Int,
        ttlMs: Long = defaultInvitationTtlMs,
        reusable: Boolean = false,
        useCompactQr: Boolean = false,
        auditActionOverride: String? = null,
        auditSummaryOverride: String? = null,
    ): PairingInvitationSnapshot = mutex.withLock {
        val now = clock()
        val hostUuid = identityStore.getOrCreateHostId()
        val tls = certificateManager.getOrCreateTlsIdentity(hostUuid = hostUuid, hostIpHint = hostIp)
        val fingerprint = tls.certFingerprintSha256
        tls.clearPassword()

        val invitationId = "inv_${UUID.randomUUID()}"
        val inviteToken = generateHighEntropyToken()
        val inviteTokenHash = sha256Hex(inviteToken)
        val maxTtl = if (reusable) MAX_REUSABLE_INVITATION_TTL_MS else MAX_SINGLE_USE_INVITATION_TTL_MS
        val effectiveTtl = ttlMs.coerceIn(10_000L, maxTtl)
        val expiresAt = now + effectiveTtl

        val qrPayloadObj = HostPairingQrPayload(
            version = if (useCompactQr) HostPairingQrCodec.COMPACT_VERSION else HostPairingQrCodec.CURRENT_VERSION,
            hostUuid = hostUuid,
            hostName = HostServerConstants.POSYANDU_NAME,
            ipAddress = hostIp,
            port = port,
            invitationId = invitationId,
            inviteToken = inviteToken,
            expiresAtEpochMs = expiresAt,
            certFingerprintSha256 = fingerprint,
            reusable = reusable,
        )
        val qrPayloadString = if (useCompactQr) {
            HostPairingQrCodec.encodeCompact(qrPayloadObj)
        } else {
            HostPairingQrCodec.encode(qrPayloadObj)
        }

        val currentVault = vaultStore.read()
        val updatedInvitations = currentVault.invitations
            .map { existing ->
                when {
                    existing.status == PairingInvitationStatus.ACTIVE && now >= existing.expiresAtEpochMs ->
                        existing.copy(status = PairingInvitationStatus.EXPIRED)
                    existing.status == PairingInvitationStatus.ACTIVE ->
                        existing.copy(
                            status = PairingInvitationStatus.CANCELLED,
                            cancelledAtEpochMs = now,
                        )
                    else -> existing
                }
            }
            .takeLast(40) + StoredPairingInvitation(
            invitationId = invitationId,
            inviteTokenHashSha256 = inviteTokenHash,
            hostUuid = hostUuid,
            createdAtEpochMs = now,
            expiresAtEpochMs = expiresAt,
            status = PairingInvitationStatus.ACTIVE,
            isReusable = reusable,
            usageCount = 0,
            lastUsedAtEpochMs = null,
        )

        vaultStore.write(currentVault.copy(invitations = updatedInvitations))
        ensureBaselinePermissionsSeeded(now)
        writeAuditLog(
            tableName = "pairing_invitations",
            recordId = invitationId,
            action = auditActionOverride ?: DatabaseConstants.AuditAction.PAIRING_INVITATION_CREATED,
            actorDeviceId = hostUuid,
            summary = auditSummaryOverride ?: if (reusable) {
                "Undangan pairing QR reusable dibuat (berlaku ${(effectiveTtl / 1000L)} detik)"
            } else {
                "Undangan pairing QR baru dibuat (berlaku ${(effectiveTtl / 1000L)} detik)"
            },
            createdAt = now,
        )

        val snapshot = PairingInvitationSnapshot(
            invitationId = invitationId,
            qrPayloadString = qrPayloadString,
            hostUuid = hostUuid,
            hostIp = hostIp,
            port = port,
            certFingerprintSha256 = fingerprint,
            createdAtEpochMs = now,
            expiresAtEpochMs = expiresAt,
            status = PairingInvitationStatus.ACTIVE,
            isReusable = reusable,
            usageCount = 0,
            lastUsedAtEpochMs = null,
        )
        _activeInvitation.value = snapshot
        snapshot
    }

    suspend fun closeRegistration(): Boolean = cancelActiveInvitation(
        auditAction = DatabaseConstants.AuditAction.PAIRING_REGISTRATION_CLOSED,
        auditSummary = "Pendaftaran perangkat Kader ditutup oleh Host. QR lama dinonaktifkan; perangkat terhubung tetap aktif.",
    )

    suspend fun cancelActiveInvitation(
        auditAction: String = DatabaseConstants.AuditAction.PAIRING_INVITATION_CANCELLED,
        auditSummary: String = "Undangan pairing QR aktif dibatalkan oleh kader Host",
    ): Boolean = mutex.withLock {
        val now = clock()
        val currentVault = vaultStore.read()
        var cancelledAny = false
        val updatedInvitations = currentVault.invitations.map { inv ->
            if (inv.status == PairingInvitationStatus.ACTIVE) {
                cancelledAny = true
                inv.copy(
                    status = PairingInvitationStatus.CANCELLED,
                    cancelledAtEpochMs = now,
                )
            } else {
                inv
            }
        }
        if (cancelledAny) {
            vaultStore.write(currentVault.copy(invitations = updatedInvitations))
            val activeId = _activeInvitation.value?.invitationId ?: "active"
            writeAuditLog(
                tableName = "pairing_invitations",
                recordId = activeId,
                action = auditAction,
                actorDeviceId = identityStore.getOrCreateHostId(),
                summary = auditSummary,
                createdAt = now,
            )
        }
        _activeInvitation.value = _activeInvitation.value?.copy(status = PairingInvitationStatus.CANCELLED)
        cancelledAny
    }

    fun expireInvitationIfNeeded() {
        val active = _activeInvitation.value ?: return
        val now = clock()
        if (active.status == PairingInvitationStatus.ACTIVE && now >= active.expiresAtEpochMs) {
            _activeInvitation.value = active.copy(status = PairingInvitationStatus.EXPIRED)
        }
    }

    suspend fun submitPairingRequest(
        invitationId: String,
        inviteToken: String,
        deviceName: String,
        deviceModel: String,
        osVersion: String,
        appVersion: String,
        remoteIp: String,
    ): PairingRequestSubmitOutcome = mutex.withLock {
        val now = clock()
        if (isRateLimited(remoteIp, now)) {
            writeAuditLog(
                tableName = "pairing_auth",
                recordId = remoteIp,
                action = DatabaseConstants.AuditAction.PAIRING_AUTH_FAILED,
                actorDeviceId = null,
                summary = "Rate limit pairing tercapai untuk alamat IP $remoteIp",
                createdAt = now,
            )
            return@withLock PairingRequestSubmitOutcome.Rejected(
                httpStatusCode = 429,
                errorCode = "PAIRING_RATE_LIMITED",
                message = "Terlalu banyak percobaan pairing gagal. Tunggu 1 menit sebelum mencoba lagi.",
            )
        }

        val cleanName = deviceName.trim().ifEmpty { "Perangkat Client" }
        val cleanModel = deviceModel.trim().ifEmpty { "Android" }
        val currentVault = vaultStore.read()
        val cleanInvId = invitationId.trim()
        val presentedTokenHash = sha256Hex(inviteToken.trim())
        val invIdx = if (cleanInvId.isNotEmpty()) {
            currentVault.invitations.indexOfFirst { it.invitationId == cleanInvId }
        } else {
            // Mode QR ringkas V2: cari undangan dari hash SHA-256 token (constant-time)
            currentVault.invitations.indexOfLast { inv ->
                constantTimeHexEquals(presentedTokenHash, inv.inviteTokenHashSha256)
            }
        }
        if (invIdx < 0) {
            recordFailedAttempt(remoteIp, now)
            writeAuditLog(
                tableName = "pairing_auth",
                recordId = invitationId.take(32).ifBlank { "unknown" },
                action = DatabaseConstants.AuditAction.PAIRING_AUTH_FAILED,
                actorDeviceId = null,
                summary = "Permintaan pairing ditolak: undangan tidak ditemukan ($remoteIp)",
                createdAt = now,
            )
            return@withLock PairingRequestSubmitOutcome.Rejected(
                httpStatusCode = 401,
                errorCode = "INVITATION_NOT_FOUND",
                message = "Undangan pairing tidak dikenali atau sudah diganti.",
            )
        }

        val invitation = currentVault.invitations[invIdx]
        if (invitation.status == PairingInvitationStatus.CANCELLED) {
            recordFailedAttempt(remoteIp, now)
            writeAuditLog(
                tableName = "pairing_auth",
                recordId = invitation.invitationId,
                action = DatabaseConstants.AuditAction.PAIRING_AUTH_FAILED,
                actorDeviceId = null,
                summary = "Permintaan pairing ditolak: undangan sudah dibatalkan",
                createdAt = now,
            )
            return@withLock PairingRequestSubmitOutcome.Rejected(
                httpStatusCode = 403,
                errorCode = "INVITATION_CANCELLED",
                message = "Pendaftaran perangkat sedang ditutup atau undangan QR pairing telah dinonaktifkan oleh Host.",
            )
        }

        if (invitation.status == PairingInvitationStatus.CONSUMED) {
            recordFailedAttempt(remoteIp, now)
            writeAuditLog(
                tableName = "pairing_auth",
                recordId = invitation.invitationId,
                action = DatabaseConstants.AuditAction.PAIRING_AUTH_FAILED,
                actorDeviceId = null,
                summary = "Percobaan pemakaian ulang undangan QR single-use ditolak ($remoteIp)",
                createdAt = now,
            )
            return@withLock PairingRequestSubmitOutcome.Rejected(
                httpStatusCode = 409,
                errorCode = "INVITATION_ALREADY_USED",
                message = "Undangan QR pairing bersifat sekali pakai dan sudah digunakan sebelumnya.",
            )
        }

        if (invitation.status == PairingInvitationStatus.EXPIRED || now >= invitation.expiresAtEpochMs) {
            val expiredList = currentVault.invitations.toMutableList()
            expiredList[invIdx] = invitation.copy(status = PairingInvitationStatus.EXPIRED)
            vaultStore.write(currentVault.copy(invitations = expiredList))
            if (_activeInvitation.value?.invitationId == invitation.invitationId) {
                _activeInvitation.value = _activeInvitation.value?.copy(status = PairingInvitationStatus.EXPIRED)
            }
            recordFailedAttempt(remoteIp, now)
            writeAuditLog(
                tableName = "pairing_auth",
                recordId = invitation.invitationId,
                action = DatabaseConstants.AuditAction.PAIRING_AUTH_FAILED,
                actorDeviceId = null,
                summary = "Permintaan pairing ditolak: undangan QR kedaluwarsa ($remoteIp)",
                createdAt = now,
            )
            return@withLock PairingRequestSubmitOutcome.Rejected(
                httpStatusCode = 410,
                errorCode = "INVITATION_EXPIRED",
                message = "Undangan QR pairing sudah kedaluwarsa. Minta Host membuat QR baru.",
            )
        }

        val presentedHash = sha256Hex(inviteToken.trim())
        if (!constantTimeHexEquals(presentedHash, invitation.inviteTokenHashSha256)) {
            recordFailedAttempt(remoteIp, now)
            writeAuditLog(
                tableName = "pairing_auth",
                recordId = invitation.invitationId,
                action = DatabaseConstants.AuditAction.PAIRING_AUTH_FAILED,
                actorDeviceId = null,
                summary = "Token undangan pairing tidak cocok dari IP $remoteIp",
                createdAt = now,
            )
            return@withLock PairingRequestSubmitOutcome.Rejected(
                httpStatusCode = 401,
                errorCode = "INVALID_INVITE_TOKEN",
                message = "Token undangan pairing tidak valid.",
            )
        }

        // Token cocok: tandai undangan terpakai (single-use) dan daftarkan perangkat dengan status PENDING
        val clientDeviceId = UUID.randomUUID().toString()
        val pairingRequestId = UUID.randomUUID().toString()
        val pollSecret = generateHighEntropyToken()
        val pollSecretHash = sha256Hex(pollSecret)
        val certFingerprint = certificateManager.getCurrentFingerprintOrNull()
            ?: certificateManager.getOrCreateTlsIdentity(invitation.hostUuid, remoteIp).let {
                val fp = it.certFingerprintSha256
                it.clearPassword()
                fp
            }

        val updatedInvitations = currentVault.invitations.toMutableList()
        val nextUsageCount = invitation.usageCount + 1
        updatedInvitations[invIdx] = if (invitation.isReusable) {
            // Undangan reusable tetap ACTIVE selama pendaftaran dibuka; hanya hitung pemakaian
            invitation.copy(
                status = PairingInvitationStatus.ACTIVE,
                usageCount = nextUsageCount,
                lastUsedAtEpochMs = now,
                consumedByClientDeviceId = clientDeviceId,
            )
        } else {
            invitation.copy(
                status = PairingInvitationStatus.CONSUMED,
                consumedAtEpochMs = now,
                consumedByClientDeviceId = clientDeviceId,
                usageCount = nextUsageCount,
                lastUsedAtEpochMs = now,
            )
        }

        val newDeviceRecord = PairedClientDeviceRecord(
            clientDeviceId = clientDeviceId,
            pairingRequestId = pairingRequestId,
            deviceName = cleanName,
            deviceModel = cleanModel,
            osVersion = osVersion.trim().ifEmpty { "Android" },
            appVersion = appVersion.trim().ifEmpty { "1.0" },
            pairingStatus = PairingDeviceStatus.PENDING,
            requestedAtEpochMs = now,
            lastActivityEpochMs = now,
            lastKnownIp = remoteIp,
            invitationId = invitation.invitationId,
            pollSecretHashSha256 = pollSecretHash,
            credentialsClaimed = false,
            hostCertFingerprintSha256 = certFingerprint,
        )

        val updatedDevices = currentVault.devices + newDeviceRecord
        vaultStore.write(
            HostPairingVaultData(
                invitations = updatedInvitations,
                devices = updatedDevices,
            ),
        )
        _devicesSnapshot.value = updatedDevices.sortedByDescending { it.requestedAtEpochMs }
        if (_activeInvitation.value?.invitationId == invitation.invitationId) {
            _activeInvitation.value = _activeInvitation.value?.copy(
                status = if (invitation.isReusable) {
                    PairingInvitationStatus.ACTIVE
                } else {
                    PairingInvitationStatus.CONSUMED
                },
                usageCount = nextUsageCount,
                lastUsedAtEpochMs = now,
            )
        }

        upsertHostDeviceEntity(
            clientDeviceId = clientDeviceId,
            displayName = "$cleanName ($cleanModel)",
            remoteIp = remoteIp,
            isTrusted = false,
            now = now,
        )
        val modeNote = if (invitation.isReusable) " (QR reusable #$nextUsageCount)" else ""
        writeAuditLog(
            tableName = "devices",
            recordId = clientDeviceId,
            action = DatabaseConstants.AuditAction.PAIRING_REQUESTED,
            actorDeviceId = clientDeviceId,
            summary = "Permintaan pairing masuk dari '$cleanName ($cleanModel)' [$remoteIp]$modeNote — menunggu persetujuan Host",
            createdAt = now,
        )

        PairingRequestSubmitOutcome.Created(
            pairingRequestId = pairingRequestId,
            clientDeviceId = clientDeviceId,
            pollSecret = pollSecret,
            status = PairingDeviceStatus.PENDING,
        )
    }

    suspend fun approveDeviceRequest(clientDeviceId: String): PairedClientDeviceRecord = mutex.withLock {
        val now = clock()
        val vault = vaultStore.read()
        val idx = vault.devices.indexOfFirst { it.clientDeviceId == clientDeviceId }
        if (idx < 0) {
            throw PairingSecurityException("DEVICE_NOT_FOUND", "Perangkat Client tidak ditemukan.")
        }
        val current = vault.devices[idx]
        if (current.pairingStatus != PairingDeviceStatus.PENDING) {
            throw PairingSecurityException(
                "INVALID_STATE",
                "Hanya perangkat berstatus Menunggu Persetujuan yang dapat disetujui.",
            )
        }

        val accessToken = generateHighEntropyToken()
        val refreshToken = generateHighEntropyToken()
        val accessId = IdGenerator.newPermanentId("atk")
        val refreshId = IdGenerator.newPermanentId("rtk")
        val accessExp = now + accessTokenTtlMs
        val refreshExp = now + refreshTokenTtlMs

        val updatedRecord = current.copy(
            pairingStatus = PairingDeviceStatus.APPROVED,
            approvedAtEpochMs = now,
            lastActivityEpochMs = now,
            accessTokenId = accessId,
            accessTokenHashSha256 = sha256Hex(accessToken),
            accessTokenExpiresAtEpochMs = accessExp,
            refreshTokenId = refreshId,
            refreshTokenHashSha256 = sha256Hex(refreshToken),
            refreshTokenExpiresAtEpochMs = refreshExp,
            pendingAccessTokenPlain = accessToken,
            pendingRefreshTokenPlain = refreshToken,
            credentialsClaimed = false,
        )

        val updatedList = vault.devices.toMutableList().apply { this[idx] = updatedRecord }
        vaultStore.write(vault.copy(devices = updatedList))
        _devicesSnapshot.value = updatedList.sortedByDescending { it.requestedAtEpochMs }

        upsertHostDeviceEntity(
            clientDeviceId = clientDeviceId,
            displayName = "${current.deviceName} (${current.deviceModel})",
            remoteIp = current.lastKnownIp,
            isTrusted = true,
            now = now,
        )
        writeAuditLog(
            tableName = "devices",
            recordId = clientDeviceId,
            action = DatabaseConstants.AuditAction.PAIRING_APPROVED,
            actorDeviceId = identityStore.getOrCreateHostId(),
            summary = "Kader Host menyetujui pairing perangkat '${current.deviceName} (${current.deviceModel})'",
            createdAt = now,
        )
        updatedRecord
    }

    suspend fun rejectDeviceRequest(
        clientDeviceId: String,
        reason: String = "Ditolak oleh operator Host",
    ): PairedClientDeviceRecord = mutex.withLock {
        val now = clock()
        val vault = vaultStore.read()
        val idx = vault.devices.indexOfFirst { it.clientDeviceId == clientDeviceId }
        if (idx < 0) {
            throw PairingSecurityException("DEVICE_NOT_FOUND", "Perangkat Client tidak ditemukan.")
        }
        val current = vault.devices[idx]
        val updatedRecord = current.copy(
            pairingStatus = PairingDeviceStatus.REJECTED,
            revocationReason = reason,
            lastActivityEpochMs = now,
            accessTokenHashSha256 = null,
            refreshTokenHashSha256 = null,
            pendingAccessTokenPlain = null,
            pendingRefreshTokenPlain = null,
        )
        val updatedList = vault.devices.toMutableList().apply { this[idx] = updatedRecord }
        vaultStore.write(vault.copy(devices = updatedList))
        _devicesSnapshot.value = updatedList.sortedByDescending { it.requestedAtEpochMs }

        upsertHostDeviceEntity(
            clientDeviceId = clientDeviceId,
            displayName = "${current.deviceName} (${current.deviceModel})",
            remoteIp = current.lastKnownIp,
            isTrusted = false,
            now = now,
        )
        writeAuditLog(
            tableName = "devices",
            recordId = clientDeviceId,
            action = DatabaseConstants.AuditAction.PAIRING_REJECTED,
            actorDeviceId = identityStore.getOrCreateHostId(),
            summary = "Permintaan pairing '${current.deviceName} (${current.deviceModel})' ditolak: $reason",
            createdAt = now,
        )
        updatedRecord
    }

    suspend fun revokeDeviceAccess(
        clientDeviceId: String,
        reason: String = "Akses perangkat dicabut oleh operator Host",
    ): PairedClientDeviceRecord = mutex.withLock {
        val now = clock()
        val vault = vaultStore.read()
        val idx = vault.devices.indexOfFirst { it.clientDeviceId == clientDeviceId }
        if (idx < 0) {
            throw PairingSecurityException("DEVICE_NOT_FOUND", "Perangkat Client tidak ditemukan.")
        }
        val current = vault.devices[idx]
        val updatedRecord = current.copy(
            pairingStatus = PairingDeviceStatus.REVOKED,
            revokedAtEpochMs = now,
            revocationReason = reason,
            lastActivityEpochMs = now,
            pollSecretHashSha256 = null,
            pendingAccessTokenPlain = null,
            pendingRefreshTokenPlain = null,
            accessTokenHashSha256 = null,
            accessTokenExpiresAtEpochMs = null,
            refreshTokenHashSha256 = null,
            refreshTokenExpiresAtEpochMs = null,
        )
        val updatedList = vault.devices.toMutableList().apply { this[idx] = updatedRecord }
        vaultStore.write(vault.copy(devices = updatedList))
        _devicesSnapshot.value = updatedList.sortedByDescending { it.requestedAtEpochMs }

        val hostDb = databaseController.hostDatabase
        hostDb.withTransaction {
            val existingEntity = hostDb.managementDao().getDeviceById(clientDeviceId)
            if (existingEntity != null) {
                hostDb.managementDao().updateDevice(
                    existingEntity.copy(
                        isTrusted = false,
                        updatedAt = now,
                        version = existingEntity.version + 1L,
                    ),
                )
            }
            hostDb.managementDao().revokeRolesForDevice(
                deviceId = clientDeviceId,
                revokedAt = now,
                updatedAt = now,
            )
            hostDb.managementDao().revokeUserSessionsForDevice(
                deviceId = clientDeviceId,
                revokedAt = now,
                reason = "DEVICE_REVOKED: $reason",
            )
            hostDb.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "devices",
                    recordId = clientDeviceId,
                    action = DatabaseConstants.AuditAction.DEVICE_REVOKED,
                    actorDeviceId = identityStore.getOrCreateHostId(),
                    summary = "Akses perangkat '${current.deviceName} (${current.deviceModel})' dicabut (REVOKED) beserta seluruh sesi penggunanya: $reason",
                    createdAt = now,
                ),
            )
        }
        updatedRecord
    }

    suspend fun pollPairingStatus(
        pairingRequestId: String,
        pollSecret: String,
        remoteIp: String,
    ): PairingPollOutcome = mutex.withLock {
        val now = clock()
        val vault = vaultStore.read()
        val idx = vault.devices.indexOfFirst { it.pairingRequestId == pairingRequestId.trim() }
        if (idx < 0) {
            return@withLock PairingPollOutcome.Failed(
                httpStatusCode = 404,
                errorCode = "PAIRING_REQUEST_NOT_FOUND",
                message = "Permintaan pairing tidak ditemukan.",
            )
        }
        val record = vault.devices[idx]
        val expectedPollHash = record.pollSecretHashSha256
        if (expectedPollHash.isNullOrBlank() ||
            !constantTimeHexEquals(sha256Hex(pollSecret.trim()), expectedPollHash)
        ) {
            writeAuditLog(
                tableName = "pairing_auth",
                recordId = record.clientDeviceId,
                action = DatabaseConstants.AuditAction.PAIRING_AUTH_FAILED,
                actorDeviceId = record.clientDeviceId,
                summary = "Upaya cek status pairing tanpa poll secret valid ditolak ($remoteIp)",
                createdAt = now,
            )
            return@withLock PairingPollOutcome.Failed(
                httpStatusCode = 401,
                errorCode = "INVALID_POLL_SECRET",
                message = "Otorisasi pemantauan pairing tidak valid.",
            )
        }

        return@withLock when (record.pairingStatus) {
            PairingDeviceStatus.PENDING -> {
                val updated = record.copy(lastActivityEpochMs = now, lastKnownIp = remoteIp)
                val updatedList = vault.devices.toMutableList().apply { this[idx] = updated }
                vaultStore.write(vault.copy(devices = updatedList))
                _devicesSnapshot.value = updatedList.sortedByDescending { it.requestedAtEpochMs }
                PairingPollOutcome.Pending(record.clientDeviceId, PairingDeviceStatus.PENDING)
            }

            PairingDeviceStatus.REJECTED -> {
                PairingPollOutcome.Rejected(
                    record.clientDeviceId,
                    record.revocationReason ?: "Permintaan pairing ditolak oleh perangkat Host.",
                )
            }

            PairingDeviceStatus.REVOKED -> {
                PairingPollOutcome.Revoked(
                    record.clientDeviceId,
                    record.revocationReason ?: "Akses perangkat telah dicabut.",
                )
            }

            PairingDeviceStatus.APPROVED, PairingDeviceStatus.ACTIVE -> {
                val accessPlain = record.pendingAccessTokenPlain
                val refreshPlain = record.pendingRefreshTokenPlain
                if (record.credentialsClaimed || accessPlain.isNullOrBlank() || refreshPlain.isNullOrBlank()) {
                    return@withLock PairingPollOutcome.Failed(
                        httpStatusCode = 409,
                        errorCode = "CREDENTIALS_ALREADY_CLAIMED",
                        message = "Kredensial pairing sudah diambil sebelumnya. Gunakan QR baru bila perlu mendaftar ulang.",
                    )
                }

                // Pengambilan satu kali (single-claim): langsung hapus token plaintext sementara dan poll secret dari Host
                val activatedRecord = record.copy(
                    pairingStatus = PairingDeviceStatus.ACTIVE,
                    pairedAtEpochMs = now,
                    lastActivityEpochMs = now,
                    lastKnownIp = remoteIp,
                    credentialsClaimed = true,
                    pendingAccessTokenPlain = null,
                    pendingRefreshTokenPlain = null,
                    pollSecretHashSha256 = null,
                )
                val updatedList = vault.devices.toMutableList().apply { this[idx] = activatedRecord }
                vaultStore.write(vault.copy(devices = updatedList))
                _devicesSnapshot.value = updatedList.sortedByDescending { it.requestedAtEpochMs }

                PairingPollOutcome.ApprovedWithCredentials(
                    clientDeviceId = activatedRecord.clientDeviceId,
                    hostUuid = identityStore.getOrCreateHostId(),
                    hostName = HostServerConstants.POSYANDU_NAME,
                    accessToken = accessPlain,
                    accessTokenExpiresAtEpochMs = activatedRecord.accessTokenExpiresAtEpochMs ?: (now + accessTokenTtlMs),
                    refreshToken = refreshPlain,
                    refreshTokenExpiresAtEpochMs = activatedRecord.refreshTokenExpiresAtEpochMs ?: (now + refreshTokenTtlMs),
                    status = PairingDeviceStatus.ACTIVE,
                )
            }
        }
    }

    suspend fun refreshClientTokens(
        clientDeviceId: String,
        refreshToken: String,
        remoteIp: String,
    ): TokenRefreshOutcome = mutex.withLock {
        val now = clock()
        val vault = vaultStore.read()
        val idx = vault.devices.indexOfFirst { it.clientDeviceId == clientDeviceId.trim() }
        if (idx < 0) {
            return@withLock TokenRefreshOutcome.Failed(
                httpStatusCode = 401,
                errorCode = "UNKNOWN_DEVICE",
                message = "Identitas perangkat Client tidak terdaftar.",
            )
        }
        val current = vault.devices[idx]
        if (current.pairingStatus == PairingDeviceStatus.REVOKED) {
            writeAuditLog(
                tableName = "pairing_auth",
                recordId = current.clientDeviceId,
                action = DatabaseConstants.AuditAction.PAIRING_AUTH_FAILED,
                actorDeviceId = current.clientDeviceId,
                summary = "Perangkat REVOKED ditolak saat mencoba refresh token ($remoteIp)",
                createdAt = now,
            )
            return@withLock TokenRefreshOutcome.Failed(
                httpStatusCode = 403,
                errorCode = "DEVICE_REVOKED",
                message = "Akses perangkat telah dicabut oleh Host. Silakan pairing ulang dengan izin baru.",
            )
        }
        if (current.pairingStatus != PairingDeviceStatus.ACTIVE && current.pairingStatus != PairingDeviceStatus.APPROVED) {
            return@withLock TokenRefreshOutcome.Failed(
                httpStatusCode = 403,
                errorCode = "DEVICE_NOT_ACTIVE",
                message = "Perangkat belum berstatus aktif.",
            )
        }

        val dbDevice = databaseController.hostDatabase.managementDao().getDeviceById(current.clientDeviceId)
        if (dbDevice == null || !dbDevice.isTrusted || dbDevice.isDeleted) {
            return@withLock TokenRefreshOutcome.Failed(
                httpStatusCode = 403,
                errorCode = "DEVICE_UNTRUSTED",
                message = "Perangkat tidak lagi berstatus dipercaya di database Host.",
            )
        }

        val refreshExp = current.refreshTokenExpiresAtEpochMs ?: 0L
        if (now >= refreshExp) {
            return@withLock TokenRefreshOutcome.Failed(
                httpStatusCode = 401,
                errorCode = "REFRESH_TOKEN_EXPIRED",
                message = "Refresh token kedaluwarsa. Lakukan pairing ulang.",
            )
        }

        val storedHash = current.refreshTokenHashSha256.orEmpty()
        val presentedHash = sha256Hex(refreshToken.trim())
        if (storedHash.isEmpty() || !constantTimeHexEquals(presentedHash, storedHash)) {
            writeAuditLog(
                tableName = "pairing_auth",
                recordId = current.clientDeviceId,
                action = DatabaseConstants.AuditAction.PAIRING_AUTH_FAILED,
                actorDeviceId = current.clientDeviceId,
                summary = "Refresh token tidak cocok atau mencoba memakai ulang token lama ($remoteIp)",
                createdAt = now,
            )
            return@withLock TokenRefreshOutcome.Failed(
                httpStatusCode = 401,
                errorCode = "INVALID_REFRESH_TOKEN",
                message = "Refresh token tidak valid atau sudah dirotasi.",
            )
        }

        // Rotasi penuh access token + refresh token (token lama otomatis tidak berlaku)
        val newAccess = generateHighEntropyToken()
        val newRefresh = generateHighEntropyToken()
        val newAccessExp = now + accessTokenTtlMs
        val newRefreshExp = now + refreshTokenTtlMs

        val rotated = current.copy(
            pairingStatus = PairingDeviceStatus.ACTIVE,
            lastActivityEpochMs = now,
            lastKnownIp = remoteIp,
            accessTokenId = IdGenerator.newPermanentId("atk"),
            accessTokenHashSha256 = sha256Hex(newAccess),
            accessTokenExpiresAtEpochMs = newAccessExp,
            refreshTokenId = IdGenerator.newPermanentId("rtk"),
            refreshTokenHashSha256 = sha256Hex(newRefresh),
            refreshTokenExpiresAtEpochMs = newRefreshExp,
        )
        val updatedList = vault.devices.toMutableList().apply { this[idx] = rotated }
        vaultStore.write(vault.copy(devices = updatedList))
        _devicesSnapshot.value = updatedList.sortedByDescending { it.requestedAtEpochMs }

        upsertHostDeviceEntity(
            clientDeviceId = current.clientDeviceId,
            displayName = "${current.deviceName} (${current.deviceModel})",
            remoteIp = remoteIp,
            isTrusted = true,
            now = now,
        )
        writeAuditLog(
            tableName = "pairing_auth",
            recordId = current.clientDeviceId,
            action = DatabaseConstants.AuditAction.TOKEN_REFRESHED,
            actorDeviceId = current.clientDeviceId,
            summary = "Rotasi access & refresh token berhasil untuk perangkat '${current.deviceName}'",
            createdAt = now,
        )

        TokenRefreshOutcome.Rotated(
            clientDeviceId = rotated.clientDeviceId,
            accessToken = newAccess,
            accessTokenExpiresAtEpochMs = newAccessExp,
            refreshToken = newRefresh,
            refreshTokenExpiresAtEpochMs = newRefreshExp,
        )
    }

    override fun validate(authorizationHeader: String?, remoteHost: String): HostAuthValidationResult {
        return runBlocking {
            validateClientBearerToken(authorizationHeader, remoteHost)
        }
    }

    suspend fun validateClientBearerToken(
        authorizationHeader: String?,
        remoteHost: String,
    ): HostAuthValidationResult = mutex.withLock {
        val now = clock()
        val token = extractBearerToken(authorizationHeader)
            ?: return@withLock HostAuthValidationResult.Denied(
                reason = "Header Authorization Bearer token tidak ditemukan.",
                errorCode = "MISSING_BEARER_TOKEN",
                httpStatus = 401,
            )

        val presentedHash = sha256Hex(token)
        val vault = vaultStore.read()
        val idx = vault.devices.indexOfFirst { dev ->
            val stored = dev.accessTokenHashSha256
            stored != null && constantTimeHexEquals(presentedHash, stored)
        }
        if (idx < 0) {
            return@withLock HostAuthValidationResult.Denied(
                reason = "Token akses perangkat tidak valid atau sudah dicabut.",
                errorCode = "INVALID_OR_REVOKED_TOKEN",
                httpStatus = 401,
            )
        }

        val device = vault.devices[idx]
        if (device.pairingStatus == PairingDeviceStatus.REVOKED) {
            return@withLock HostAuthValidationResult.Denied(
                reason = "Akses perangkat telah dicabut oleh perangkat Host.",
                errorCode = "DEVICE_REVOKED",
                httpStatus = 403,
            )
        }
        if (device.pairingStatus != PairingDeviceStatus.ACTIVE) {
            return@withLock HostAuthValidationResult.Denied(
                reason = "Perangkat belum berstatus aktif.",
                errorCode = "DEVICE_NOT_ACTIVE",
                httpStatus = 403,
            )
        }

        val dbDevice = databaseController.hostDatabase.managementDao().getDeviceById(device.clientDeviceId)
        if (dbDevice == null || !dbDevice.isTrusted || dbDevice.isDeleted) {
            return@withLock HostAuthValidationResult.Denied(
                reason = "Status kepercayaan perangkat di database Host sudah dicabut.",
                errorCode = "DEVICE_UNTRUSTED",
                httpStatus = 403,
            )
        }

        val exp = device.accessTokenExpiresAtEpochMs ?: 0L
        if (now >= exp) {
            return@withLock HostAuthValidationResult.Denied(
                reason = "Token akses telah kedaluwarsa. Lakukan refresh token.",
                errorCode = "ACCESS_TOKEN_EXPIRED",
                httpStatus = 401,
            )
        }

        val updated = device.copy(lastActivityEpochMs = now, lastKnownIp = remoteHost)
        val updatedList = vault.devices.toMutableList().apply { this[idx] = updated }
        vaultStore.write(vault.copy(devices = updatedList))
        _devicesSnapshot.value = updatedList.sortedByDescending { it.requestedAtEpochMs }

        HostAuthValidationResult.Allowed(clientId = device.clientDeviceId, role = ROLE_CLIENT)
    }

    suspend fun getRegisteredDevice(clientDeviceId: String): PairedClientDeviceRecord? {
        return vaultStore.read().devices.firstOrNull { it.clientDeviceId == clientDeviceId }
    }

    suspend fun getClientStatusSnapshot(clientDeviceId: String): PairedClientDeviceRecord? {
        return getRegisteredDevice(clientDeviceId)
    }

    suspend fun rotateHostCertificate(reason: String = "Rotasi sertifikat TLS Host"): String = mutex.withLock {
        val now = clock()
        val hostUuid = identityStore.getOrCreateHostId()
        val oldFp = certificateManager.getCurrentFingerprintOrNull()
        val newMat = certificateManager.regenerateTlsIdentity(hostUuid = hostUuid)
        val newFp = newMat.certFingerprintSha256
        newMat.clearPassword()
        _activeInvitation.value = _activeInvitation.value?.copy(status = PairingInvitationStatus.CANCELLED)
        writeAuditLog(
            tableName = "host_certificate",
            recordId = hostUuid,
            action = DatabaseConstants.AuditAction.CERT_ROTATED,
            actorDeviceId = hostUuid,
            summary = "Sertifikat TLS Host diperbarui ($reason). Fingerprint baru: ${newFp.take(12)}… (sebelumnya: ${oldFp?.take(12) ?: "-"})",
            createdAt = now,
        )
        newFp
    }

    private suspend fun ensureBaselinePermissionsSeeded(now: Long) {
        val permissions = listOf(
            PermissionEntity(
                permissionId = "perm_client_status",
                permissionCode = "client:status",
                roleCode = ROLE_CLIENT,
                description = "Memeriksa status perangkat & koneksi terotentikasi ke Host",
                isAllowed = true,
                createdAt = now,
                updatedAt = now,
            ),
            PermissionEntity(
                permissionId = "perm_auth_refresh",
                permissionCode = "auth:refresh",
                roleCode = ROLE_CLIENT,
                description = "Merotasi access dan refresh token perangkat Client",
                isAllowed = true,
                createdAt = now,
                updatedAt = now,
            ),
            PermissionEntity(
                permissionId = "perm_admin_pairing",
                permissionCode = "pairing:manage",
                roleCode = ROLE_HOST_ADMIN,
                description = "Menyetujui, menolak, dan mencabut perangkat Client pada Host",
                isAllowed = true,
                createdAt = now,
                updatedAt = now,
            ),
        )
        runCatching {
            databaseController.hostDatabase.managementDao().insertPermissions(permissions)
        }
    }

    private suspend fun upsertHostDeviceEntity(
        clientDeviceId: String,
        displayName: String,
        remoteIp: String?,
        isTrusted: Boolean,
        now: Long,
    ) {
        val dao = databaseController.hostDatabase.managementDao()
        val existing = dao.getDeviceById(clientDeviceId)
        if (existing == null) {
            dao.insertDevice(
                DeviceEntity(
                    deviceId = clientDeviceId,
                    deviceIdentifier = clientDeviceId,
                    deviceName = displayName,
                    deviceMode = ROLE_CLIENT,
                    assignedUserId = null,
                    lastKnownIp = remoteIp,
                    isTrusted = isTrusted,
                    lastSeenAt = now,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        } else {
            dao.updateDevice(
                existing.copy(
                    deviceName = displayName,
                    lastKnownIp = remoteIp ?: existing.lastKnownIp,
                    isTrusted = isTrusted,
                    lastSeenAt = now,
                    updatedAt = now,
                    version = existing.version + 1L,
                ),
            )
        }
    }

    private suspend fun writeAuditLog(
        tableName: String,
        recordId: String,
        action: String,
        actorDeviceId: String?,
        summary: String,
        createdAt: Long,
    ) {
        runCatching {
            databaseController.hostDatabase.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = tableName,
                    recordId = recordId,
                    action = action,
                    actorUserId = null,
                    actorDeviceId = actorDeviceId,
                    summary = summary,
                    createdAt = createdAt,
                ),
            )
        }
    }

    private fun isRateLimited(remoteIp: String, now: Long): Boolean {
        val list = failedAttemptsByIp[remoteIp] ?: return false
        list.removeAll { now - it > rateLimitWindowMs }
        return list.size >= maxFailedAttemptsPerWindow
    }

    private fun recordFailedAttempt(remoteIp: String, now: Long) {
        val list = failedAttemptsByIp.getOrPut(remoteIp) { mutableListOf() }
        list.removeAll { now - it > rateLimitWindowMs }
        list.add(now)
    }

    private fun generateHighEntropyToken(): String {
        val bytes = ByteArray(32).also { random.nextBytes(it) }
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            .also { bytes.fill(0) }
    }

    private fun extractBearerToken(authorizationHeader: String?): String? {
        val raw = authorizationHeader?.trim() ?: return null
        if (!raw.startsWith("Bearer ", ignoreCase = true)) return null
        return raw.substring(7).trim().takeIf { it.isNotEmpty() }
    }

    private fun sha256Hex(value: String): String {
        return BackupCrypto.sha256Hex(value.toByteArray(StandardCharsets.UTF_8))
    }

    private fun constantTimeHexEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.lowercase().toByteArray(StandardCharsets.US_ASCII),
            b.lowercase().toByteArray(StandardCharsets.US_ASCII),
        )
    }

    companion object {
        const val DEFAULT_INVITATION_TTL_MS = 3 * 60_000L // 3 menit (single-use default)
        const val MAX_SINGLE_USE_INVITATION_TTL_MS = 15 * 60_000L // 15 menit
        const val DEFAULT_REUSABLE_INVITATION_TTL_MS = 60 * 60_000L // 60 menit (reusable default)
        const val MAX_REUSABLE_INVITATION_TTL_MS = 8 * 60 * 60_000L // 8 jam (maks 1 sesi panjang)
        const val DEFAULT_ACCESS_TOKEN_TTL_MS = 15 * 60_000L // 15 menit
        const val DEFAULT_REFRESH_TOKEN_TTL_MS = 30L * 24 * 60 * 60_000L // 30 hari
        const val DEFAULT_RATE_LIMIT_MAX_ATTEMPTS = 5
        const val DEFAULT_RATE_LIMIT_WINDOW_MS = 60_000L

        const val ROLE_CLIENT = "CLIENT"
        const val ROLE_HOST_ADMIN = "HOST_ADMIN"

        @Volatile
        private var instance: HostPairingManager? = null

        fun getInstance(context: Context): HostPairingManager {
            val appCtx = context.applicationContext
            return instance ?: synchronized(this) {
                instance ?: HostPairingManager(
                    databaseController = PosMawarDatabaseManager.getInstance(appCtx),
                    identityStore = HostIdentityStore(appCtx),
                    certificateManager = HostCertificateManager(appCtx),
                    vaultStore = HostPairingVaultStore(appCtx),
                ).also { instance = it }
            }
        }
    }
}
