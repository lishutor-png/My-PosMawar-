package com.example.core.sync

import androidx.room.withTransaction
import com.example.core.auth.EffectivePermissionSnapshot
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserSessionValidationOutcome
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.PairingDeviceStatus
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.PosMawarHostDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

sealed class InboundChangesHostOutcome {
    data class Success(val response: InboundChangesResponse) : InboundChangesHostOutcome()
    data class AuthRejected(
        val httpStatusCode: Int,
        val errorCode: String,
        val safeMessage: String,
    ) : InboundChangesHostOutcome()

    data class BadRequest(
        val errorCode: String,
        val safeMessage: String,
    ) : InboundChangesHostOutcome()
}

sealed class InboundSnapshotHostOutcome {
    data class Success(val response: InboundSnapshotResponse) : InboundSnapshotHostOutcome()
    data class AuthRejected(
        val httpStatusCode: Int,
        val errorCode: String,
        val safeMessage: String,
    ) : InboundSnapshotHostOutcome()

    data class BadRequest(
        val errorCode: String,
        val safeMessage: String,
    ) : InboundSnapshotHostOutcome()
}

/**
 * Layanan otoritatif Host untuk menyajikan perubahan delta (`GET /api/v1/sync/changes`)
 * dan snapshot penuh ter-paginasi (`GET /api/v1/sync/snapshot`) ke perangkat Client (Tahap 8C).
 *
 * Prinsip keamanan & konsistensi:
 * - Autentikasi ganda wajib: perangkat Client aktif + token sesi pengguna live di Host.
 * - Evaluasi izin granular RBAC live di Host; role/permission dari Client selalu diabaikan.
 * - Payload difilter least-privilege (tanpa NIK, nomor KK, PIN hash, token, atau data klinis sensitif).
 * - Snapshot membaca watermark sequence dan entitas di dalam satu transaksi Room yang konsisten.
 */
class HostInboundSyncService(
    private val databaseController: HostDatabaseController,
    private val pairingManager: HostPairingManager,
    private val userAuthManager: UserAuthAccountManager,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val readMutex = Mutex()

    suspend fun getSyncDiagnosticsSnapshot(): Pair<Long, String> {
        val db = databaseController.hostDatabase
        val syncDao = db.syncSecurityDao()
        val maxSeq = runCatching { syncDao.getMaxHostChangeSequence() ?: 0L }.getOrDefault(0L)
        val epoch = runCatching { resolveHostSyncEpoch(syncDao) }.getOrDefault(DEFAULT_HOST_SYNC_EPOCH)
        return maxSeq to epoch
    }

    private suspend fun resolveHostSyncEpoch(
        syncDao: com.example.data.local.host.dao.SyncSecurityDao,
    ): String {
        val latestRestore = syncDao.getTransferHistoryByType("RESTORE")
            .firstOrNull { it.status == "BERHASIL" }
        return if (latestRestore != null) {
            "epoch_${latestRestore.transferId}"
        } else {
            DEFAULT_HOST_SYNC_EPOCH
        }
    }

    suspend fun fetchChanges(
        authenticatedDeviceId: String,
        userSessionToken: String?,
        cursor: Long,
        limit: Int = InboundSyncProtocolConstants.DEFAULT_DELTA_LIMIT,
        requestedScopes: Set<String> = emptySet(),
        expectedHostEpoch: String? = null,
    ): InboundChangesHostOutcome {
        val deviceRec = pairingManager.getClientStatusSnapshot(authenticatedDeviceId)
        if (deviceRec == null || deviceRec.pairingStatus != PairingDeviceStatus.ACTIVE) {
            return InboundChangesHostOutcome.AuthRejected(
                httpStatusCode = 403,
                errorCode = "DEVICE_NOT_ACTIVE",
                safeMessage = "Perangkat Client tidak aktif atau akses telah dicabut oleh Host.",
            )
        }

        val validSession = when (
            val res = userAuthManager.validateSessionToken(
                rawSessionToken = userSessionToken,
                expectedDeviceId = authenticatedDeviceId,
                touchActivity = true,
            )
        ) {
            is UserSessionValidationOutcome.Valid -> res
            is UserSessionValidationOutcome.Invalid -> {
                userAuthManager.logUnauthorizedAccessAttempt(
                    actorUserId = null,
                    actorDeviceId = authenticatedDeviceId,
                    actionTarget = "GET /api/v1/sync/changes",
                    reason = "${res.errorCode}: ${res.message}",
                )
                return InboundChangesHostOutcome.AuthRejected(
                    httpStatusCode = res.httpStatusCode,
                    errorCode = res.errorCode,
                    safeMessage = SafeSyncLogSanitizer.sanitizeMessage(res.message),
                )
            }
        }

        val scopeResolution = resolveAllowedEntityTypes(
            permissions = validSession.permissions,
            requestedScopes = requestedScopes,
        )
        if (scopeResolution.errorCode != null) {
            userAuthManager.logUnauthorizedAccessAttempt(
                actorUserId = validSession.user.userId,
                actorDeviceId = authenticatedDeviceId,
                actionTarget = "GET /api/v1/sync/changes",
                reason = "${scopeResolution.errorCode}: ${scopeResolution.safeMessage}",
            )
            return if (scopeResolution.isBadRequest) {
                InboundChangesHostOutcome.BadRequest(
                    errorCode = scopeResolution.errorCode,
                    safeMessage = scopeResolution.safeMessage,
                )
            } else {
                InboundChangesHostOutcome.AuthRejected(
                    httpStatusCode = 403,
                    errorCode = scopeResolution.errorCode,
                    safeMessage = scopeResolution.safeMessage,
                )
            }
        }

        val boundedLimit = limit.coerceIn(1, InboundSyncProtocolConstants.MAX_DELTA_LIMIT)
        val canViewSessionHistory = validSession.permissions.hasPermission(PosMawarPermission.SESSIONS_VIEW_HISTORY)

        return readMutex.withLock {
            val db = databaseController.hostDatabase
            val now = clock()
            val response = db.withTransaction {
                val syncDao = db.syncSecurityDao()
                val maxSeq = syncDao.getMaxHostChangeSequence() ?: 0L
                val minSeq = syncDao.getMinHostChangeSequence()
                val totalEntries = syncDao.countHostChangeJournalEntries()
                val currentEpoch = resolveHostSyncEpoch(syncDao)

                val cleanExpectedEpoch = expectedHostEpoch?.trim()?.takeIf { it.isNotEmpty() }
                if (cleanExpectedEpoch != null && cleanExpectedEpoch != currentEpoch) {
                    return@withTransaction InboundChangesResponse(
                        currentCursor = cursor,
                        nextCursor = maxSeq,
                        hasMore = false,
                        requiresFullResync = true,
                        resyncReason = "HOST_RESTORED_RESYNC_REQUIRED",
                        serverTimestamp = now,
                        hostSyncEpoch = currentEpoch,
                        latestHostCursor = maxSeq,
                        changes = emptyList(),
                    )
                }

                if (cursor < 0L) {
                    return@withTransaction InboundChangesResponse(
                        currentCursor = cursor,
                        nextCursor = maxSeq,
                        hasMore = false,
                        requiresFullResync = true,
                        resyncReason = "INVALID_CURSOR",
                        serverTimestamp = now,
                        hostSyncEpoch = currentEpoch,
                        latestHostCursor = maxSeq,
                        changes = emptyList(),
                    )
                }

                if (cursor > maxSeq) {
                    return@withTransaction InboundChangesResponse(
                        currentCursor = cursor,
                        nextCursor = maxSeq,
                        hasMore = false,
                        requiresFullResync = true,
                        resyncReason = "CURSOR_AHEAD_OF_HOST",
                        serverTimestamp = now,
                        hostSyncEpoch = currentEpoch,
                        latestHostCursor = maxSeq,
                        changes = emptyList(),
                    )
                }

                if (totalEntries > 0 && minSeq != null && cursor < (minSeq - 1L)) {
                    return@withTransaction InboundChangesResponse(
                        currentCursor = cursor,
                        nextCursor = maxSeq,
                        hasMore = false,
                        requiresFullResync = true,
                        resyncReason = "CURSOR_EXPIRED",
                        serverTimestamp = now,
                        hostSyncEpoch = currentEpoch,
                        latestHostCursor = maxSeq,
                        changes = emptyList(),
                    )
                }

                val rawRows = syncDao.getHostChangesAfterCursor(
                    afterCursor = cursor,
                    limit = boundedLimit + 1,
                )
                val hasMore = rawRows.size > boundedLimit
                val pageRows = rawRows.take(boundedLimit)
                val nextCursor = pageRows.lastOrNull()?.changeSequence ?: cursor

                val filteredItems = pageRows.mapNotNull { row ->
                    val canonicalType = DatabaseConstants.InboundSyncEntityType.normalize(row.entityType)
                    if (canonicalType !in scopeResolution.allowedTypes) {
                        return@mapNotNull null
                    }
                    val parsedPayload = runCatching { JSONObject(row.payloadJson) }.getOrElse { JSONObject() }
                    if (canonicalType == DatabaseConstants.InboundSyncEntityType.SESSION && !canViewSessionHistory && !row.tombstone) {
                        val canonicalStatus = DatabaseConstants.SessionStatus.normalizeCanonical(
                            parsedPayload.optString("status", ""),
                        )
                        if (canonicalStatus == DatabaseConstants.SessionStatus.CLOSED ||
                            canonicalStatus == DatabaseConstants.SessionStatus.CANCELLED
                        ) {
                            return@mapNotNull null
                        }
                    }
                    val sanitized = InboundSyncProtocolCodec.sanitizeInboundPayload(
                        entityType = canonicalType,
                        rawPayload = parsedPayload,
                        isTombstone = row.tombstone,
                    )
                    InboundSyncChangeItem(
                        changeId = row.changeId,
                        sequence = row.changeSequence,
                        entityType = canonicalType,
                        entityId = row.entityId,
                        operation = row.operation,
                        entityVersion = row.entityVersion,
                        changedAt = row.changedAt,
                        tombstone = row.tombstone,
                        payload = sanitized,
                    )
                }

                InboundChangesResponse(
                    currentCursor = cursor,
                    nextCursor = nextCursor,
                    hasMore = hasMore,
                    requiresFullResync = false,
                    resyncReason = null,
                    serverTimestamp = now,
                    hostSyncEpoch = currentEpoch,
                    latestHostCursor = maxSeq,
                    changes = filteredItems,
                )
            }
            InboundChangesHostOutcome.Success(response)
        }
    }

    suspend fun fetchSnapshot(
        authenticatedDeviceId: String,
        userSessionToken: String?,
        offset: Int = 0,
        limit: Int = InboundSyncProtocolConstants.DEFAULT_SNAPSHOT_LIMIT,
        requestedScopes: Set<String> = emptySet(),
        requestedWatermark: Long? = null,
    ): InboundSnapshotHostOutcome {
        if (offset < 0) {
            return InboundSnapshotHostOutcome.BadRequest(
                errorCode = "INVALID_OFFSET",
                safeMessage = "Parameter offset snapshot tidak boleh bernilai negatif.",
            )
        }
        if (requestedWatermark != null && requestedWatermark < 0L) {
            return InboundSnapshotHostOutcome.BadRequest(
                errorCode = "INVALID_WATERMARK",
                safeMessage = "Parameter watermark snapshot tidak valid.",
            )
        }

        val deviceRec = pairingManager.getClientStatusSnapshot(authenticatedDeviceId)
        if (deviceRec == null || deviceRec.pairingStatus != PairingDeviceStatus.ACTIVE) {
            return InboundSnapshotHostOutcome.AuthRejected(
                httpStatusCode = 403,
                errorCode = "DEVICE_NOT_ACTIVE",
                safeMessage = "Perangkat Client tidak aktif atau akses telah dicabut oleh Host.",
            )
        }

        val validSession = when (
            val res = userAuthManager.validateSessionToken(
                rawSessionToken = userSessionToken,
                expectedDeviceId = authenticatedDeviceId,
                touchActivity = true,
            )
        ) {
            is UserSessionValidationOutcome.Valid -> res
            is UserSessionValidationOutcome.Invalid -> {
                userAuthManager.logUnauthorizedAccessAttempt(
                    actorUserId = null,
                    actorDeviceId = authenticatedDeviceId,
                    actionTarget = "GET /api/v1/sync/snapshot",
                    reason = "${res.errorCode}: ${res.message}",
                )
                return InboundSnapshotHostOutcome.AuthRejected(
                    httpStatusCode = res.httpStatusCode,
                    errorCode = res.errorCode,
                    safeMessage = SafeSyncLogSanitizer.sanitizeMessage(res.message),
                )
            }
        }

        val scopeResolution = resolveAllowedEntityTypes(
            permissions = validSession.permissions,
            requestedScopes = requestedScopes,
        )
        if (scopeResolution.errorCode != null) {
            userAuthManager.logUnauthorizedAccessAttempt(
                actorUserId = validSession.user.userId,
                actorDeviceId = authenticatedDeviceId,
                actionTarget = "GET /api/v1/sync/snapshot",
                reason = "${scopeResolution.errorCode}: ${scopeResolution.safeMessage}",
            )
            return if (scopeResolution.isBadRequest) {
                InboundSnapshotHostOutcome.BadRequest(
                    errorCode = scopeResolution.errorCode,
                    safeMessage = scopeResolution.safeMessage,
                )
            } else {
                InboundSnapshotHostOutcome.AuthRejected(
                    httpStatusCode = 403,
                    errorCode = scopeResolution.errorCode,
                    safeMessage = scopeResolution.safeMessage,
                )
            }
        }

        val boundedLimit = limit.coerceIn(1, InboundSyncProtocolConstants.MAX_SNAPSHOT_LIMIT)
        val canViewSessionHistory = validSession.permissions.hasPermission(PosMawarPermission.SESSIONS_VIEW_HISTORY)

        return readMutex.withLock {
            val db = databaseController.hostDatabase
            val now = clock()
            val response = db.withTransaction {
                val syncDao = db.syncSecurityDao()
                val hostWatermark = syncDao.getMaxHostChangeSequence() ?: 0L
                val currentEpoch = resolveHostSyncEpoch(syncDao)
                val allItems = collectConsistentSnapshotItems(
                    db = db,
                    allowedTypes = scopeResolution.allowedTypes,
                    canViewSessionHistory = canViewSessionHistory,
                    watermark = hostWatermark,
                )
                val totalItems = allItems.size
                val safeOffset = offset.coerceAtMost(totalItems)
                val endIndex = (safeOffset + boundedLimit).coerceAtMost(totalItems)
                val pageItems = if (safeOffset < endIndex) allItems.subList(safeOffset, endIndex) else emptyList()
                val hasMore = endIndex < totalItems

                InboundSnapshotResponse(
                    snapshotWatermark = hostWatermark,
                    offset = safeOffset,
                    nextOffset = endIndex,
                    hasMore = hasMore,
                    totalItems = totalItems,
                    serverTimestamp = now,
                    hostSyncEpoch = currentEpoch,
                    items = pageItems,
                )
            }
            InboundSnapshotHostOutcome.Success(response)
        }
    }

    private suspend fun collectConsistentSnapshotItems(
        db: PosMawarHostDatabase,
        allowedTypes: List<String>,
        canViewSessionHistory: Boolean,
        watermark: Long,
    ): List<InboundSyncChangeItem> {
        val items = mutableListOf<InboundSyncChangeItem>()

        // Urutan FK aman: FAMILY -> PARTICIPANT -> SESSION
        if (DatabaseConstants.InboundSyncEntityType.FAMILY in allowedTypes) {
            val families = db.identityDao().getAllFamiliesIncludingDeleted()
            families.forEach { fam ->
                val isTomb = fam.isDeleted
                val op = if (isTomb) DatabaseConstants.InboundChangeOperation.ARCHIVE else DatabaseConstants.InboundChangeOperation.INSERT
                items += InboundSyncChangeItem(
                    changeId = "snap_fam_${fam.familyId}",
                    sequence = watermark,
                    entityType = DatabaseConstants.InboundSyncEntityType.FAMILY,
                    entityId = fam.familyId,
                    operation = op,
                    entityVersion = fam.version,
                    changedAt = fam.updatedAt,
                    tombstone = isTomb,
                    payload = InboundSyncProtocolCodec.sanitizeInboundPayload(
                        entityType = DatabaseConstants.InboundSyncEntityType.FAMILY,
                        rawPayload = HostChangeJournalRecorder.buildSanitizedFamilyPayload(fam),
                        isTombstone = isTomb,
                    ),
                )
            }
        }

        if (DatabaseConstants.InboundSyncEntityType.PARTICIPANT in allowedTypes) {
            val participants = db.identityDao().getAllParticipantsIncludingDeleted()
            val primaryContactMap = db.identityDao().getAllActiveContacts()
                .filter { it.isPrimary }
                .associateBy({ it.participantId }, { it.contactValue })
            val activeQrMap = db.identityDao().getAllActiveQrCodes()
                .associateBy({ it.participantId }, { it.qrToken })

            participants.forEach { part ->
                val isTomb = part.isDeleted
                val op = if (isTomb) DatabaseConstants.InboundChangeOperation.ARCHIVE else DatabaseConstants.InboundChangeOperation.INSERT
                val rawPayload = HostChangeJournalRecorder.buildSanitizedParticipantPayload(
                    participant = part,
                    primaryContact = primaryContactMap[part.participantId],
                    activeQrToken = activeQrMap[part.participantId],
                )
                items += InboundSyncChangeItem(
                    changeId = "snap_psr_${part.participantId}",
                    sequence = watermark,
                    entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                    entityId = part.participantId,
                    operation = op,
                    entityVersion = part.version,
                    changedAt = part.updatedAt,
                    tombstone = isTomb,
                    payload = InboundSyncProtocolCodec.sanitizeInboundPayload(
                        entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                        rawPayload = rawPayload,
                        isTombstone = isTomb,
                    ),
                )
            }
        }

        if (DatabaseConstants.InboundSyncEntityType.SESSION in allowedTypes) {
            val sessions = db.activityDao().getAllSessionsIncludingDeleted()
            sessions.forEach { session ->
                val canonicalStatus = DatabaseConstants.SessionStatus.normalizeCanonical(session.status)
                if (!canViewSessionHistory &&
                    !session.isDeleted &&
                    (canonicalStatus == DatabaseConstants.SessionStatus.CLOSED ||
                        canonicalStatus == DatabaseConstants.SessionStatus.CANCELLED)
                ) {
                    return@forEach
                }
                val isTomb = session.isDeleted
                val op = if (isTomb) DatabaseConstants.InboundChangeOperation.TOMBSTONE else DatabaseConstants.InboundChangeOperation.INSERT
                items += InboundSyncChangeItem(
                    changeId = "snap_ses_${session.sessionId}",
                    sequence = watermark,
                    entityType = DatabaseConstants.InboundSyncEntityType.SESSION,
                    entityId = session.sessionId,
                    operation = op,
                    entityVersion = session.version,
                    changedAt = session.updatedAt,
                    tombstone = isTomb,
                    payload = InboundSyncProtocolCodec.sanitizeInboundPayload(
                        entityType = DatabaseConstants.InboundSyncEntityType.SESSION,
                        rawPayload = HostChangeJournalRecorder.buildSanitizedSessionPayload(session),
                        isTombstone = isTomb,
                    ),
                )
            }
        }

        return items
    }

    private data class ScopeResolution(
        val allowedTypes: List<String>,
        val errorCode: String? = null,
        val safeMessage: String = "",
        val isBadRequest: Boolean = false,
    )

    private fun resolveAllowedEntityTypes(
        permissions: EffectivePermissionSnapshot,
        requestedScopes: Set<String>,
    ): ScopeResolution {
        val permittedByUser = buildList {
            if (permissions.hasPermission(PosMawarPermission.FAMILIES_VIEW)) {
                add(DatabaseConstants.InboundSyncEntityType.FAMILY)
            }
            if (permissions.hasPermission(PosMawarPermission.PARTICIPANTS_VIEW)) {
                add(DatabaseConstants.InboundSyncEntityType.PARTICIPANT)
            }
            if (permissions.hasPermission(PosMawarPermission.SESSIONS_VIEW)) {
                add(DatabaseConstants.InboundSyncEntityType.SESSION)
            }
        }

        if (requestedScopes.isEmpty()) {
            if (permittedByUser.isEmpty()) {
                return ScopeResolution(
                    allowedTypes = emptyList(),
                    errorCode = "FORBIDDEN_PERMISSION",
                    safeMessage = "Akun pengguna tidak memiliki izin membaca data sinkronisasi inbound.",
                )
            }
            return ScopeResolution(allowedTypes = permittedByUser)
        }

        val normalizedRequested = requestedScopes
            .map { DatabaseConstants.InboundSyncEntityType.normalize(it) }
            .filter { it.isNotBlank() }
            .distinct()

        val unsupported = normalizedRequested.filter { it !in DatabaseConstants.InboundSyncEntityType.ALL_TYPES }
        if (unsupported.isNotEmpty()) {
            return ScopeResolution(
                allowedTypes = emptyList(),
                errorCode = "INVALID_SYNC_SCOPE",
                safeMessage = "Cakupan entitas sinkronisasi tidak dikenal: ${unsupported.joinToString(", ")}.",
                isBadRequest = true,
            )
        }

        val denied = normalizedRequested.filter { it !in permittedByUser }
        if (denied.isNotEmpty()) {
            return ScopeResolution(
                allowedTypes = emptyList(),
                errorCode = "FORBIDDEN_PERMISSION",
                safeMessage = "Akses ditolak untuk entitas: ${denied.joinToString(", ")}.",
            )
        }

        return ScopeResolution(allowedTypes = normalizedRequested)
    }
}
