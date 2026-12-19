package com.example.core.sync

import androidx.room.withTransaction
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserSessionValidationOutcome
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.PairingDeviceStatus
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.IdempotencyKeyEntity
import com.example.data.local.host.entity.SyncLogEntity
import com.example.data.local.host.entity.SyncQueueEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

sealed class BatchHostOutcome {
    data class Processed(val response: OutboundBatchResponse) : BatchHostOutcome()
    data class AuthRejected(
        val httpStatusCode: Int,
        val errorCode: String,
        val safeMessage: String,
    ) : BatchHostOutcome()

    data class BadRequest(
        val errorCode: String,
        val safeMessage: String,
    ) : BatchHostOutcome()
}

sealed class MutationLookupOutcome {
    data class Found(val response: HostMutationLookupResponse) : MutationLookupOutcome()
    data class AuthRejected(
        val httpStatusCode: Int,
        val errorCode: String,
        val safeMessage: String,
    ) : MutationLookupOutcome()
}

internal sealed class IdempotencyCheckResult {
    data object NewMutation : IdempotencyCheckResult()
    data class AlreadyApplied(
        val hostTransactionId: String,
        val acknowledgedAtHost: Long,
    ) : IdempotencyCheckResult()

    data class PayloadConflict(
        val errorCode: String,
        val safeMessage: String,
    ) : IdempotencyCheckResult()
}

private class HostDomainRejectedException(
    val errorCode: String,
    override val message: String,
) : RuntimeException(message)

private class HostDomainConflictException(
    val errorCode: String,
    override val message: String,
) : RuntimeException(message)

private sealed class DomainMutationApplyOutcome {
    data object Applied : DomainMutationApplyOutcome()
    data class AutoMerged(val info: OutboundConflictEvaluation.AutoMergedAndApplied) : DomainMutationApplyOutcome()
    data class ConflictDetected(val info: OutboundConflictEvaluation.ConflictDetected) : DomainMutationApplyOutcome()
}

/**
 * Pengelola pengecekan idempotency di sisi Host menggunakan tabel `idempotency_keys` dan `sync_queue`.
 */
class MutationIdempotencyHandler(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    internal suspend fun inspect(
        db: PosMawarHostDatabase,
        deviceId: String,
        item: OutboundMutationWireItem,
        payloadSha256: String,
    ): IdempotencyCheckResult {
        val dao = db.syncSecurityDao()
        val now = clock()
        val existingIdem = dao.findIdempotencyKey(item.idempotencyKey)
        if (existingIdem != null && (existingIdem.expiresAt == null || existingIdem.expiresAt > now)) {
            if (!existingIdem.sourceDeviceId.isNullOrBlank() && existingIdem.sourceDeviceId != deviceId) {
                return IdempotencyCheckResult.PayloadConflict(
                    errorCode = "IDEMPOTENCY_KEY_CONFLICT",
                    safeMessage = "Idempotency key sudah terdaftar untuk perangkat Client lain.",
                )
            }
            val meta = runCatching { JSONObject(existingIdem.responseHash ?: "{}") }.getOrNull()
            val storedSha = meta?.optString("payloadSha256", "")?.takeIf { it.isNotEmpty() }
            if (storedSha != null && storedSha != payloadSha256) {
                return IdempotencyCheckResult.PayloadConflict(
                    errorCode = "IDEMPOTENCY_PAYLOAD_MISMATCH",
                    safeMessage = "Idempotency key sudah digunakan dengan isi payload berbeda.",
                )
            }
            val existingTrx = meta?.optString("hostTransactionId", "")?.takeIf { it.isNotEmpty() }
                ?: "trx_${item.mutationId}"
            val ackAt = meta?.optLong("acknowledgedAtHost", 0L)?.takeIf { it > 0L } ?: existingIdem.createdAt
            return IdempotencyCheckResult.AlreadyApplied(
                hostTransactionId = existingTrx,
                acknowledgedAtHost = ackAt,
            )
        }

        val queueId = inboundQueueId(deviceId, item.mutationId)
        val existingQueue = dao.findSyncQueueById(queueId)
        if (existingQueue != null && existingQueue.status == DatabaseConstants.SyncStatus.SYNCED) {
            val wrapper = runCatching { JSONObject(existingQueue.payloadJson) }.getOrNull()
            val storedSha = wrapper?.optString("__sha256", "")?.takeIf { it.isNotEmpty() }
            if (storedSha != null && storedSha != payloadSha256) {
                return IdempotencyCheckResult.PayloadConflict(
                    errorCode = "MUTATION_ID_PAYLOAD_MISMATCH",
                    safeMessage = "Mutation ID sudah pernah diterapkan dengan payload berbeda.",
                )
            }
            val trxId = wrapper?.optString("__trxId", "")?.takeIf { it.isNotEmpty() }
                ?: "trx_${item.mutationId}"
            return IdempotencyCheckResult.AlreadyApplied(
                hostTransactionId = trxId,
                acknowledgedAtHost = existingQueue.updatedAt,
            )
        }

        return IdempotencyCheckResult.NewMutation
    }

    fun encodeResponseHash(
        payloadSha256: String,
        hostTransactionId: String,
        acknowledgedAtHost: Long,
        actorUserId: String,
    ): String = JSONObject().apply {
        put("payloadSha256", payloadSha256)
        put("hostTransactionId", hostTransactionId)
        put("acknowledgedAtHost", acknowledgedAtHost)
        put("actorUserId", actorUserId)
    }.toString()

    companion object {
        fun inboundQueueId(deviceId: String, mutationId: String): String =
            "mut_${deviceId.trim()}_${mutationId.trim()}"
    }
}

/**
 * Pemroses utama mutasi outbound dari Client di sisi Host:
 * - Memvalidasi autentikasi ganda (perangkat aktif & sesi kader live).
 * - Mengevaluasi allowlist, skema payload, ukuran, dan RBAC live dari database Host.
 * - Mengunci atribusi aktor (`actor_user_id` tidak boleh dipalsukan oleh Client).
 * - Menegakkan urutan sequence_number & dependensi antar mutasi.
 * - Menjamin idempotency kuat dan transaksi atomik Room (`withTransaction`) agar tidak ada data setengah jadi.
 */
class HostOutboundMutationService(
    private val databaseController: HostDatabaseController,
    private val pairingManager: HostPairingManager,
    private val userAuthManager: UserAuthAccountManager,
    private val policyRegistry: SyncPolicyRegistry = DefaultSyncPolicyRegistry(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idempotencyHandler: MutationIdempotencyHandler = MutationIdempotencyHandler(clock),
    private val conflictDetector: HostConflictDetector = HostConflictDetector(clock),
    @Volatile var beforeCommitHookForTesting: ((OutboundMutationWireItem) -> Unit)? = null,
) {
    private val batchMutex = Mutex()

    suspend fun processBatch(
        authenticatedDeviceId: String,
        userSessionToken: String?,
        request: OutboundMutationBatchRequest,
        rawRequestBytes: Int = 0,
    ): BatchHostOutcome {
        if (request.batchId.isBlank()) {
            return BatchHostOutcome.BadRequest(
                errorCode = "MISSING_BATCH_ID",
                safeMessage = "batch_id wajib diisi.",
            )
        }
        if (request.mutations.isEmpty()) {
            return BatchHostOutcome.BadRequest(
                errorCode = "EMPTY_MUTATION_BATCH",
                safeMessage = "Daftar mutasi dalam batch tidak boleh kosong.",
            )
        }
        if (request.mutations.size > OutboundSyncBatchConstants.MAX_BATCH_MUTATIONS ||
            rawRequestBytes > OutboundSyncBatchConstants.MAX_BATCH_BYTES * 2
        ) {
            return BatchHostOutcome.BadRequest(
                errorCode = "BATCH_LIMIT_EXCEEDED",
                safeMessage = "Ukuran batch melebihi batas maksimum (${OutboundSyncBatchConstants.MAX_BATCH_MUTATIONS} mutasi).",
            )
        }

        val deviceRec = pairingManager.getClientStatusSnapshot(authenticatedDeviceId)
        if (deviceRec == null || deviceRec.pairingStatus != PairingDeviceStatus.ACTIVE) {
            return BatchHostOutcome.AuthRejected(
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
                    actionTarget = "POST /api/v1/sync/mutations/batch",
                    reason = "${res.errorCode}: ${res.message}",
                )
                return BatchHostOutcome.AuthRejected(
                    httpStatusCode = res.httpStatusCode,
                    errorCode = res.errorCode,
                    safeMessage = SafeSyncLogSanitizer.sanitizeMessage(res.message),
                )
            }
        }

        return batchMutex.withLock {
            val db = databaseController.hostDatabase
            val syncDao = db.syncSecurityDao()
            val syncedSequences = syncDao.getInboundSyncedSequencesForDevice(authenticatedDeviceId).toMutableSet()
            val syncedQueueIds = syncDao.getInboundSyncedQueueIdsForDevice(authenticatedDeviceId).toMutableSet()

            val resultByMutationId = linkedMapOf<String, OutboundMutationResultItem>()
            // Urutkan berdasarkan sequence_number agar mutasi berurutan dalam batch sama memproses prasyarat lebih dulu
            val ordered = request.mutations.sortedWith(compareBy<OutboundMutationWireItem> { it.sequenceNumber }.thenBy { it.createdAtClient })

            for (item in ordered) {
                val itemOutcome = processSingleMutation(
                    db = db,
                    batchId = request.batchId,
                    requestDeviceId = request.clientDeviceId,
                    authenticatedDeviceId = authenticatedDeviceId,
                    validSession = validSession,
                    item = item,
                    syncedSequences = syncedSequences,
                    syncedQueueIds = syncedQueueIds,
                )
                resultByMutationId[item.mutationId] = itemOutcome
                if (itemOutcome.status == HostMutationResponseStatus.ACCEPTED ||
                    itemOutcome.status == HostMutationResponseStatus.ALREADY_APPLIED
                ) {
                    if (item.sequenceNumber > 0L) {
                        syncedSequences += item.sequenceNumber
                    }
                    if (item.mutationId.isNotBlank()) {
                        syncedQueueIds += MutationIdempotencyHandler.inboundQueueId(authenticatedDeviceId, item.mutationId)
                    }
                }
            }

            // Kembalikan dalam urutan item batch asli agar mudah dikorelasikan oleh Client
            val orderedResults = request.mutations.map { reqItem ->
                resultByMutationId[reqItem.mutationId] ?: OutboundMutationResultItem(
                    batchId = request.batchId,
                    mutationId = reqItem.mutationId,
                    status = HostMutationResponseStatus.REJECTED,
                    errorCode = "MISSING_RESULT",
                    safeErrorMessage = "Hasil pemrosesan tidak tersedia.",
                )
            }

            BatchHostOutcome.Processed(
                OutboundBatchResponse(
                    batchId = request.batchId,
                    processedAtHost = clock(),
                    results = orderedResults,
                ),
            )
        }
    }

    suspend fun lookupMutationStatus(
        authenticatedDeviceId: String,
        userSessionToken: String?,
        mutationId: String,
    ): MutationLookupOutcome {
        val deviceRec = pairingManager.getClientStatusSnapshot(authenticatedDeviceId)
        if (deviceRec == null || deviceRec.pairingStatus != PairingDeviceStatus.ACTIVE) {
            return MutationLookupOutcome.AuthRejected(
                httpStatusCode = 403,
                errorCode = "DEVICE_NOT_ACTIVE",
                safeMessage = "Perangkat Client tidak aktif atau telah dicabut.",
            )
        }
        when (
            val res = userAuthManager.validateSessionToken(
                rawSessionToken = userSessionToken,
                expectedDeviceId = authenticatedDeviceId,
                touchActivity = true,
            )
        ) {
            is UserSessionValidationOutcome.Valid -> Unit
            is UserSessionValidationOutcome.Invalid -> {
                return MutationLookupOutcome.AuthRejected(
                    httpStatusCode = res.httpStatusCode,
                    errorCode = res.errorCode,
                    safeMessage = SafeSyncLogSanitizer.sanitizeMessage(res.message),
                )
            }
        }

        val cleanMutationId = mutationId.trim()
        if (cleanMutationId.isEmpty()) {
            return MutationLookupOutcome.Found(
                HostMutationLookupResponse(
                    found = false,
                    mutationId = "",
                    errorCode = "INVALID_MUTATION_ID",
                    safeErrorMessage = "mutation_id tidak valid.",
                ),
            )
        }

        val db = databaseController.hostDatabase
        val queueRow = db.syncSecurityDao().findSyncQueueById(
            MutationIdempotencyHandler.inboundQueueId(authenticatedDeviceId, cleanMutationId),
        )
        val latestConflict = db.conflictDao().findLatestConflictByMutationId(cleanMutationId)

        if (queueRow == null) {
            if (latestConflict != null) {
                val mappedStatus = when {
                    latestConflict.conflictStatus == DatabaseConstants.ConflictStatus.RESOLVED ||
                        latestConflict.conflictStatus == DatabaseConstants.ConflictStatus.AUTO_MERGED ->
                        HostMutationResponseStatus.ALREADY_APPLIED
                    latestConflict.conflictStatus == DatabaseConstants.ConflictStatus.REJECTED ->
                        HostMutationResponseStatus.REJECTED
                    else -> HostMutationResponseStatus.CONFLICT
                }
                return MutationLookupOutcome.Found(
                    HostMutationLookupResponse(
                        found = true,
                        mutationId = cleanMutationId,
                        status = mappedStatus,
                        hostTransactionId = if (mappedStatus == HostMutationResponseStatus.ALREADY_APPLIED) {
                            "cfl_res_${latestConflict.conflictId}"
                        } else {
                            null
                        },
                        acknowledgedAtHost = if (mappedStatus == HostMutationResponseStatus.ALREADY_APPLIED) {
                            latestConflict.resolvedAt ?: latestConflict.updatedAt
                        } else {
                            null
                        },
                        errorCode = latestConflict.resolutionStrategy ?: latestConflict.reasonCode,
                        safeErrorMessage = latestConflict.resolutionNote ?: latestConflict.safeSummary,
                        conflictId = latestConflict.conflictId,
                        conflictType = latestConflict.conflictType,
                        conflictStatus = latestConflict.conflictStatus,
                        currentHostVersion = latestConflict.currentHostVersion,
                    ),
                )
            }
            return MutationLookupOutcome.Found(
                HostMutationLookupResponse(
                    found = false,
                    mutationId = cleanMutationId,
                ),
            )
        }
        val wrapper = runCatching { JSONObject(queueRow.payloadJson) }.getOrNull()
        val trxId = wrapper?.optString("__trxId", "")?.takeIf { it.isNotEmpty() } ?: "trx_$cleanMutationId"
        val status = when (queueRow.status) {
            DatabaseConstants.SyncStatus.SYNCED -> HostMutationResponseStatus.ALREADY_APPLIED
            DatabaseConstants.SyncStatus.FAILED -> HostMutationResponseStatus.REJECTED
            else -> HostMutationResponseStatus.RETRYABLE
        }
        return MutationLookupOutcome.Found(
            HostMutationLookupResponse(
                found = true,
                mutationId = cleanMutationId,
                status = status,
                hostTransactionId = if (status == HostMutationResponseStatus.ALREADY_APPLIED) trxId else null,
                acknowledgedAtHost = if (status == HostMutationResponseStatus.ALREADY_APPLIED) queueRow.updatedAt else null,
                errorCode = queueRow.lastError,
                conflictId = latestConflict?.conflictId,
                conflictType = latestConflict?.conflictType,
                conflictStatus = latestConflict?.conflictStatus,
                currentHostVersion = latestConflict?.currentHostVersion,
            ),
        )
    }

    private suspend fun processSingleMutation(
        db: PosMawarHostDatabase,
        batchId: String,
        requestDeviceId: String,
        authenticatedDeviceId: String,
        validSession: UserSessionValidationOutcome.Valid,
        item: OutboundMutationWireItem,
        syncedSequences: Set<Long>,
        syncedQueueIds: Set<String>,
    ): OutboundMutationResultItem {
        val now = clock()
        val dao = db.syncSecurityDao()

        if (item.mutationId.isBlank() || item.idempotencyKey.isBlank() ||
            item.sequenceNumber <= 0L || item.baseVersion < 0L ||
            item.entityType.isBlank() || item.entityId.isBlank()
        ) {
            return rejectAndLog(
                db = db,
                batchId = batchId,
                deviceId = authenticatedDeviceId,
                userId = validSession.user.userId,
                item = item,
                errorCode = "INVALID_MUTATION_METADATA",
                safeMessage = "Metadata mutasi tidak lengkap atau tidak valid.",
                now = now,
            )
        }

        if (requestDeviceId != authenticatedDeviceId) {
            return rejectAndLog(
                db = db,
                batchId = batchId,
                deviceId = authenticatedDeviceId,
                userId = validSession.user.userId,
                item = item,
                errorCode = "DEVICE_ID_MISMATCH",
                safeMessage = "Identitas perangkat pengirim tidak cocok dengan sertifikat & token perangkat terautentikasi.",
                now = now,
            )
        }

        if (item.actorUserId != validSession.user.userId) {
            return rejectAndLog(
                db = db,
                batchId = batchId,
                deviceId = authenticatedDeviceId,
                userId = validSession.user.userId,
                item = item,
                errorCode = "ACTOR_USER_MISMATCH",
                safeMessage = "Atribusi aktor mutasi ditolak: actor_user_id tidak sesuai dengan sesi pengguna aktif di Host.",
                now = now,
            )
        }

        val allowlistEval = policyRegistry.evaluateOutboundUploadEligibility(
            operationType = item.operationType,
            entityType = item.entityType,
            payloadVersion = item.payloadVersion,
        )
        if (allowlistEval is PolicyEvaluationResult.Denied) {
            return rejectAndLog(
                db = db,
                batchId = batchId,
                deviceId = authenticatedDeviceId,
                userId = validSession.user.userId,
                item = item,
                errorCode = allowlistEval.errorCode,
                safeMessage = allowlistEval.reason,
                now = now,
            )
        }

        val policyEntry = (allowlistEval as PolicyEvaluationResult.Allowed).entry
        val schemaErr = DefaultSyncPolicyRegistry.validatePayloadSchema(item.operationType, item.payload)
        if (schemaErr != null) {
            return rejectAndLog(
                db = db,
                batchId = batchId,
                deviceId = authenticatedDeviceId,
                userId = validSession.user.userId,
                item = item,
                errorCode = "INVALID_PAYLOAD_SCHEMA",
                safeMessage = schemaErr,
                now = now,
            )
        }

        val requiredPerm = policyEntry.requiredPermissionCode
        if (requiredPerm != null && !validSession.permissions.hasPermission(requiredPerm)) {
            userAuthManager.logUnauthorizedAccessAttempt(
                actorUserId = validSession.user.userId,
                actorDeviceId = authenticatedDeviceId,
                actionTarget = "SYNC_INBOUND:${item.operationType}",
                reason = "Permission '$requiredPerm' ditolak oleh RBAC Host.",
            )
            conflictDetector.recordDomainConflict(
                db = db,
                entityType = item.entityType,
                entityId = item.entityId,
                entityDisplayLabel = null,
                operationType = item.operationType,
                conflictType = DatabaseConstants.ConflictType.PERMISSION_CONFLICT,
                clientBaseVersion = item.baseVersion,
                currentHostVersion = 0L,
                safeSummary = "Akses mutasi '${policyEntry.displayTitle}' ditolak karena akun tidak memiliki izin Host ($requiredPerm).",
                reasonCode = "PERMISSION_DENIED",
                mutationId = item.mutationId,
                idempotencyKey = item.idempotencyKey,
                sourceDeviceId = authenticatedDeviceId,
                sourceUserId = validSession.user.userId,
                sourceRoleCode = validSession.permissions.roleCode,
                initialStatus = DatabaseConstants.ConflictStatus.REJECTED,
                severity = DatabaseConstants.ConflictSeverity.HIGH,
            )
            return rejectAndLog(
                db = db,
                batchId = batchId,
                deviceId = authenticatedDeviceId,
                userId = validSession.user.userId,
                item = item,
                errorCode = "PERMISSION_DENIED",
                safeMessage = "Akun tidak memiliki hak akses Host untuk operasi '${policyEntry.displayTitle}'.",
                now = now,
            )
        }

        val payloadSha256 = OutboundSyncProtocolCodec.computeMutationFingerprintSha256(item)

        // Idempotency harus dicek SEBELUM cek sequence gap & optimistic version agar retry aman
        when (val idem = idempotencyHandler.inspect(db, authenticatedDeviceId, item, payloadSha256)) {
            is IdempotencyCheckResult.AlreadyApplied -> {
                val queueId = MutationIdempotencyHandler.inboundQueueId(authenticatedDeviceId, item.mutationId)
                val queueExists = dao.findSyncQueueById(queueId) != null
                dao.insertSyncLog(
                    SyncLogEntity(
                        syncLogId = IdGenerator.newPermanentId("slog"),
                        queueId = if (queueExists) queueId else null,
                        deviceId = authenticatedDeviceId,
                        direction = "INBOUND_FROM_CLIENT",
                        outcome = HostMutationResponseStatus.ALREADY_APPLIED.code,
                        message = SafeSyncLogSanitizer.sanitizeMessage(
                            "Mutasi #${item.sequenceNumber} (${item.operationType}) terdeteksi duplikat idempoten; mengembalikan transaksi ${idem.hostTransactionId}.",
                        ),
                        loggedAt = now,
                    ),
                )
                return OutboundMutationResultItem(
                    batchId = batchId,
                    mutationId = item.mutationId,
                    status = HostMutationResponseStatus.ALREADY_APPLIED,
                    hostTransactionId = idem.hostTransactionId,
                    acknowledgedAtHost = idem.acknowledgedAtHost,
                )
            }
            is IdempotencyCheckResult.PayloadConflict -> {
                return rejectAndLog(
                    db = db,
                    batchId = batchId,
                    deviceId = authenticatedDeviceId,
                    userId = validSession.user.userId,
                    item = item,
                    errorCode = idem.errorCode,
                    safeMessage = idem.safeMessage,
                    now = now,
                )
            }
            is IdempotencyCheckResult.NewMutation -> Unit
        }

        // Cek dependensi eksplisit & sequence_number gap
        val depMutId = item.dependsOnMutationId?.trim()?.takeIf { it.isNotEmpty() }
        if (depMutId != null) {
            val depQueueId = MutationIdempotencyHandler.inboundQueueId(authenticatedDeviceId, depMutId)
            if (depQueueId !in syncedQueueIds) {
                return retryableAndLog(
                    db = db,
                    batchId = batchId,
                    deviceId = authenticatedDeviceId,
                    item = item,
                    errorCode = "DEPENDENCY_NOT_READY",
                    safeMessage = "Mutasi prasyarat belum selesai diterapkan di Host.",
                    retryAfterMs = OutboundSyncBatchConstants.DEFAULT_SEQUENCE_GAP_RETRY_AFTER_MS,
                    now = now,
                )
            }
        }
        val depSeq = item.dependsOnSequenceNumber
        if (depSeq != null && depSeq > 0L && depSeq !in syncedSequences) {
            return retryableAndLog(
                db = db,
                batchId = batchId,
                deviceId = authenticatedDeviceId,
                item = item,
                errorCode = "DEPENDENCY_NOT_READY",
                safeMessage = "Sequence prasyarat #$depSeq belum selesai diterapkan di Host.",
                retryAfterMs = OutboundSyncBatchConstants.DEFAULT_SEQUENCE_GAP_RETRY_AFTER_MS,
                now = now,
            )
        }

        val hasSequenceGap = (1L until item.sequenceNumber).any { it !in syncedSequences }
        val requireSequentialByOp = item.payload.optBoolean("requireSequential", false)
        if (hasSequenceGap && requireSequentialByOp) {
            return retryableAndLog(
                db = db,
                batchId = batchId,
                deviceId = authenticatedDeviceId,
                item = item,
                errorCode = "SEQUENCE_GAP_DETECTED",
                safeMessage = "Urutan mutasi #${item.sequenceNumber} ditahan sementara karena mutasi sebelumnya belum diterima Host.",
                retryAfterMs = OutboundSyncBatchConstants.DEFAULT_SEQUENCE_GAP_RETRY_AFTER_MS,
                now = now,
            )
        }

        // Eksekusi mutasi domain secara atomik pada Room Host
        return try {
            val hostTrxId = IdGenerator.newPermanentId("htrx")
            val appliedAt = clock()

            val domainOutcome = db.withTransaction {
                // Double-check idempotency di dalam transaksi untuk keamanan konkurensi
                val txIdem = idempotencyHandler.inspect(db, authenticatedDeviceId, item, payloadSha256)
                if (txIdem is IdempotencyCheckResult.AlreadyApplied) {
                    throw AlreadyAppliedShortcut(txIdem.hostTransactionId, txIdem.acknowledgedAtHost)
                } else if (txIdem is IdempotencyCheckResult.PayloadConflict) {
                    throw HostDomainRejectedException(txIdem.errorCode, txIdem.safeMessage)
                }

                val outcome = applyDomainMutationInTransaction(
                    db = db,
                    authenticatedDeviceId = authenticatedDeviceId,
                    actorUserId = validSession.user.userId,
                    actorRoleCode = validSession.permissions.roleCode,
                    canAutoMerge = validSession.permissions.hasPermission(PosMawarPermission.CONFLICTS_RESOLVE.code),
                    item = item,
                    hostTransactionId = hostTrxId,
                    now = appliedAt,
                )

                if (outcome is DomainMutationApplyOutcome.ConflictDetected) {
                    val cleanMsg = SafeSyncLogSanitizer.sanitizeMessage(outcome.info.safeMessage)
                    db.syncSecurityDao().insertAuditLog(
                        AuditLogEntity(
                            auditId = IdGenerator.newPermanentId("aud"),
                            tableName = "sync_inbound",
                            recordId = item.mutationId,
                            action = DatabaseConstants.AuditAction.SYNC_MUTATION_CONFLICT,
                            actorUserId = validSession.user.userId,
                            actorDeviceId = authenticatedDeviceId,
                            summary = "Konflik [${outcome.info.conflictId}/${outcome.info.conflictType}] pada mutasi #${item.sequenceNumber} (${item.operationType}): $cleanMsg",
                            previousVersion = item.baseVersion,
                            newVersion = outcome.info.currentHostVersion,
                            createdAt = appliedAt,
                        ),
                    )
                    return@withTransaction outcome
                }

                // Hook uji atomisitas transaksi sebelum commit
                beforeCommitHookForTesting?.invoke(item)

                val queueId = MutationIdempotencyHandler.inboundQueueId(authenticatedDeviceId, item.mutationId)
                val envelopeJson = JSONObject().apply {
                    put("__sha256", payloadSha256)
                    put("__trxId", hostTrxId)
                    put("__actorUserId", validSession.user.userId)
                    put("payload", item.payload)
                }.toString()

                db.syncSecurityDao().insertSyncQueue(
                    SyncQueueEntity(
                        queueId = queueId,
                        targetDeviceId = authenticatedDeviceId,
                        entityType = item.entityType.trim().uppercase(),
                        entityId = item.entityId.trim(),
                        operationType = "INBOUND:${item.operationType.trim().uppercase()}",
                        payloadJson = envelopeJson,
                        entityVersion = item.sequenceNumber,
                        idempotencyKey = item.idempotencyKey,
                        status = DatabaseConstants.SyncStatus.SYNCED,
                        retryCount = 0,
                        lastError = null,
                        createdAt = item.createdAtClient.takeIf { it > 0L } ?: appliedAt,
                        updatedAt = appliedAt,
                    ),
                )

                db.syncSecurityDao().insertIdempotencyKey(
                    IdempotencyKeyEntity(
                        idempotencyKey = item.idempotencyKey,
                        operationType = item.operationType.trim().uppercase(),
                        entityType = item.entityType.trim().uppercase(),
                        entityId = item.entityId.trim(),
                        sourceDeviceId = authenticatedDeviceId,
                        responseHash = idempotencyHandler.encodeResponseHash(
                            payloadSha256 = payloadSha256,
                            hostTransactionId = hostTrxId,
                            acknowledgedAtHost = appliedAt,
                            actorUserId = validSession.user.userId,
                        ),
                        createdAt = appliedAt,
                        expiresAt = appliedAt + OutboundSyncBatchConstants.DEFAULT_IDEMPOTENCY_TTL_MS,
                    ),
                )

                val outOfOrderNote = if (hasSequenceGap) " [OUT_OF_ORDER_INDEPENDENT]" else ""
                val autoMergeNote = if (outcome is DomainMutationApplyOutcome.AutoMerged) {
                    " [AUTO_MERGE:${outcome.info.conflictId}]"
                } else {
                    ""
                }
                db.syncSecurityDao().insertSyncLog(
                    SyncLogEntity(
                        syncLogId = IdGenerator.newPermanentId("slog"),
                        queueId = queueId,
                        deviceId = authenticatedDeviceId,
                        direction = "INBOUND_FROM_CLIENT",
                        outcome = HostMutationResponseStatus.ACCEPTED.code,
                        message = SafeSyncLogSanitizer.sanitizeMessage(
                            "Mutasi #${item.sequenceNumber} (${item.operationType}) diterima Host (trx=$hostTrxId)$outOfOrderNote$autoMergeNote.",
                        ),
                        loggedAt = appliedAt,
                    ),
                )

                db.syncSecurityDao().insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "sync_inbound",
                        recordId = item.mutationId,
                        action = DatabaseConstants.AuditAction.SYNC_MUTATION_ACCEPTED,
                        actorUserId = validSession.user.userId,
                        actorDeviceId = authenticatedDeviceId,
                        summary = SafeSyncLogSanitizer.sanitizeMessage(
                            "Mutasi outbound Client #${item.sequenceNumber} (${item.operationType}) diterapkan pada ${item.entityType} trx=$hostTrxId$autoMergeNote.",
                        ),
                        previousVersion = item.baseVersion,
                        newVersion = item.sequenceNumber,
                        createdAt = appliedAt,
                    ),
                )
                outcome
            }

            when (domainOutcome) {
                is DomainMutationApplyOutcome.ConflictDetected -> OutboundMutationResultItem(
                    batchId = batchId,
                    mutationId = item.mutationId,
                    status = HostMutationResponseStatus.CONFLICT,
                    errorCode = domainOutcome.info.reasonCode,
                    safeErrorMessage = SafeSyncLogSanitizer.sanitizeMessage(domainOutcome.info.safeMessage),
                    conflictId = domainOutcome.info.conflictId,
                    conflictType = domainOutcome.info.conflictType,
                    conflictStatus = domainOutcome.info.conflictStatus,
                    currentHostVersion = domainOutcome.info.currentHostVersion,
                )

                is DomainMutationApplyOutcome.AutoMerged -> OutboundMutationResultItem(
                    batchId = batchId,
                    mutationId = item.mutationId,
                    status = HostMutationResponseStatus.ACCEPTED,
                    hostTransactionId = hostTrxId,
                    acknowledgedAtHost = appliedAt,
                    conflictId = domainOutcome.info.conflictId,
                    conflictType = DatabaseConstants.ConflictType.FIELD_CONFLICT,
                    conflictStatus = DatabaseConstants.ConflictStatus.AUTO_MERGED,
                    resolutionStrategy = DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE,
                    currentHostVersion = domainOutcome.info.newHostVersion,
                    autoMerged = true,
                )

                DomainMutationApplyOutcome.Applied -> OutboundMutationResultItem(
                    batchId = batchId,
                    mutationId = item.mutationId,
                    status = HostMutationResponseStatus.ACCEPTED,
                    hostTransactionId = hostTrxId,
                    acknowledgedAtHost = appliedAt,
                )
            }
        } catch (shortcut: AlreadyAppliedShortcut) {
            OutboundMutationResultItem(
                batchId = batchId,
                mutationId = item.mutationId,
                status = HostMutationResponseStatus.ALREADY_APPLIED,
                hostTransactionId = shortcut.hostTransactionId,
                acknowledgedAtHost = shortcut.acknowledgedAtHost,
            )
        } catch (conflict: HostDomainConflictException) {
            conflictAndLog(
                db = db,
                batchId = batchId,
                deviceId = authenticatedDeviceId,
                userId = validSession.user.userId,
                item = item,
                errorCode = conflict.errorCode,
                safeMessage = conflict.message,
                now = now,
            )
        } catch (rejected: HostDomainRejectedException) {
            rejectAndLog(
                db = db,
                batchId = batchId,
                deviceId = authenticatedDeviceId,
                userId = validSession.user.userId,
                item = item,
                errorCode = rejected.errorCode,
                safeMessage = rejected.message,
                now = now,
            )
        } catch (ex: Throwable) {
            retryableAndLog(
                db = db,
                batchId = batchId,
                deviceId = authenticatedDeviceId,
                item = item,
                errorCode = "HOST_TRANSACTION_ERROR",
                safeMessage = "Host gagal menyimpan mutasi secara atomik (${ex::class.java.simpleName}); perubahan dibatalkan utuh.",
                retryAfterMs = OutboundSyncBatchConstants.DEFAULT_TRANSIENT_RETRY_AFTER_MS,
                now = now,
            )
        }
    }

    private suspend fun applyDomainMutationInTransaction(
        db: PosMawarHostDatabase,
        authenticatedDeviceId: String,
        actorUserId: String,
        actorRoleCode: String?,
        canAutoMerge: Boolean,
        item: OutboundMutationWireItem,
        hostTransactionId: String,
        now: Long,
    ): DomainMutationApplyOutcome {
        return when (item.operationType.trim().uppercase()) {
            DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE -> {
                val sessionId = item.payload.optString("sessionId", "").trim().takeIf { it.isNotEmpty() && it != "null" }
                if (sessionId != null) {
                    val session = db.activityDao().getActiveSessionById(sessionId)
                    if (session == null) {
                        val conflict = conflictDetector.recordDomainConflict(
                            db = db,
                            entityType = DatabaseConstants.InboundSyncEntityType.SESSION,
                            entityId = sessionId,
                            entityDisplayLabel = "Sesi $sessionId",
                            operationType = item.operationType,
                            conflictType = DatabaseConstants.ConflictType.DEPENDENCY_CONFLICT,
                            clientBaseVersion = item.baseVersion,
                            currentHostVersion = 0L,
                            safeSummary = "Sesi Posyandu rujukan ($sessionId) tidak ditemukan atau telah dihapus di Host.",
                            reasonCode = "INVALID_SESSION_REFERENCE",
                            mutationId = item.mutationId,
                            idempotencyKey = item.idempotencyKey,
                            sourceDeviceId = authenticatedDeviceId,
                            sourceUserId = actorUserId,
                            sourceRoleCode = actorRoleCode,
                        )
                        return DomainMutationApplyOutcome.ConflictDetected(
                            OutboundConflictEvaluation.ConflictDetected(
                                conflictId = conflict.conflictId,
                                conflictType = conflict.conflictType,
                                conflictStatus = conflict.conflictStatus,
                                currentHostVersion = conflict.currentHostVersion,
                                reasonCode = conflict.reasonCode,
                                safeMessage = conflict.safeSummary,
                            ),
                        )
                    }
                    if (DatabaseConstants.SessionStatus.isCancelledLike(session.status)) {
                        val conflict = conflictDetector.recordDomainConflict(
                            db = db,
                            entityType = DatabaseConstants.InboundSyncEntityType.SESSION,
                            entityId = session.sessionId,
                            entityDisplayLabel = session.title,
                            operationType = item.operationType,
                            conflictType = DatabaseConstants.ConflictType.DOMAIN_RULE_CONFLICT,
                            clientBaseVersion = item.baseVersion,
                            currentHostVersion = session.version,
                            safeSummary = "Sesi '${session.title}' telah dibatalkan di Host; draf catatan tidak dapat diterapkan otomatis.",
                            reasonCode = "SESSION_CANCELLED",
                            mutationId = item.mutationId,
                            idempotencyKey = item.idempotencyKey,
                            sourceDeviceId = authenticatedDeviceId,
                            sourceUserId = actorUserId,
                            sourceRoleCode = actorRoleCode,
                        )
                        return DomainMutationApplyOutcome.ConflictDetected(
                            OutboundConflictEvaluation.ConflictDetected(
                                conflictId = conflict.conflictId,
                                conflictType = conflict.conflictType,
                                conflictStatus = conflict.conflictStatus,
                                currentHostVersion = conflict.currentHostVersion,
                                reasonCode = conflict.reasonCode,
                                safeMessage = conflict.safeSummary,
                            ),
                        )
                    }
                    if (DatabaseConstants.SessionStatus.isClosedLike(session.status)) {
                        val conflict = conflictDetector.recordDomainConflict(
                            db = db,
                            entityType = DatabaseConstants.InboundSyncEntityType.SESSION,
                            entityId = session.sessionId,
                            entityDisplayLabel = session.title,
                            operationType = item.operationType,
                            conflictType = DatabaseConstants.ConflictType.HISTORICAL_DATA_CONFLICT,
                            clientBaseVersion = item.baseVersion,
                            currentHostVersion = session.version,
                            safeSummary = "Sesi '${session.title}' sudah ditutup (data historis); perubahan wajib melalui peninjauan Ketua Posyandu.",
                            reasonCode = "SESSION_ALREADY_CLOSED",
                            mutationId = item.mutationId,
                            idempotencyKey = item.idempotencyKey,
                            sourceDeviceId = authenticatedDeviceId,
                            sourceUserId = actorUserId,
                            sourceRoleCode = actorRoleCode,
                        )
                        return DomainMutationApplyOutcome.ConflictDetected(
                            OutboundConflictEvaluation.ConflictDetected(
                                conflictId = conflict.conflictId,
                                conflictType = conflict.conflictType,
                                conflictStatus = conflict.conflictStatus,
                                currentHostVersion = conflict.currentHostVersion,
                                reasonCode = conflict.reasonCode,
                                safeMessage = conflict.safeSummary,
                            ),
                        )
                    }
                }
                val title = item.payload.optString("title", "").trim().ifBlank { "Catatan Operasional" }
                val note = item.payload.optString("note", "").trim()
                db.syncSecurityDao().insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "operational_notes",
                        recordId = item.entityId.trim(),
                        action = DatabaseConstants.AuditAction.SYNC_OFFLINE_DRAFT_NOTE_APPLIED,
                        actorUserId = actorUserId,
                        actorDeviceId = authenticatedDeviceId,
                        summary = SafeSyncLogSanitizer.sanitizeMessage(
                            "[$title] $note (trx=$hostTransactionId${sessionId?.let { ", session=$it" } ?: ""})",
                        ),
                        createdAt = now,
                    ),
                )
                DomainMutationApplyOutcome.Applied
            }

            DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT -> {
                val existing = db.identityDao().getParticipantByIdIncludingDeleted(item.entityId.trim())
                when (
                    val eval = conflictDetector.evaluateParticipantDraftInTransaction(
                        db = db,
                        existing = existing,
                        item = item,
                        authenticatedDeviceId = authenticatedDeviceId,
                        actorUserId = actorUserId,
                        actorRoleCode = actorRoleCode,
                        canAutoMerge = canAutoMerge,
                        now = now,
                    )
                ) {
                    is OutboundConflictEvaluation.EntityNeverExisted -> throw HostDomainRejectedException(
                        errorCode = eval.reasonCode,
                        message = eval.safeMessage,
                    )
                    is OutboundConflictEvaluation.ConflictDetected -> DomainMutationApplyOutcome.ConflictDetected(eval)
                    is OutboundConflictEvaluation.AutoMergedAndApplied -> DomainMutationApplyOutcome.AutoMerged(eval)
                    OutboundConflictEvaluation.ProceedNormalUpdate -> {
                        val current = existing!!
                        val newAddress = if (item.payload.has("address") && !item.payload.isNull("address")) {
                            item.payload.optString("address", "").trim().ifBlank { current.address }
                        } else {
                            current.address
                        }
                        val newGuardianName = if (item.payload.has("guardianName") && !item.payload.isNull("guardianName")) {
                            item.payload.optString("guardianName", "").trim().ifBlank { current.guardianName }
                        } else {
                            current.guardianName
                        }
                        val newGuardianRel = if (item.payload.has("guardianRelationship") && !item.payload.isNull("guardianRelationship")) {
                            item.payload.optString("guardianRelationship", "").trim().ifBlank { current.guardianRelationship }
                        } else {
                            current.guardianRelationship
                        }
                        val newRegNote = if (item.payload.has("registrationNote") && !item.payload.isNull("registrationNote")) {
                            item.payload.optString("registrationNote", "").trim().ifBlank { current.registrationNote }
                        } else {
                            current.registrationNote
                        }

                        val updated = current.copy(
                            address = newAddress,
                            guardianName = newGuardianName,
                            guardianRelationship = newGuardianRel,
                            registrationNote = newRegNote,
                            updatedAt = now,
                            updatedByUserId = actorUserId,
                            version = current.version + 1L,
                        )
                        db.identityDao().updateParticipantSafe(updated)
                        db.syncSecurityDao().insertAuditLog(
                            AuditLogEntity(
                                auditId = IdGenerator.newPermanentId("aud"),
                                tableName = "participants",
                                recordId = current.participantId,
                                action = DatabaseConstants.AuditAction.SYNC_PARTICIPANT_DRAFT_APPLIED,
                                actorUserId = actorUserId,
                                actorDeviceId = authenticatedDeviceId,
                                summary = SafeSyncLogSanitizer.sanitizeMessage(
                                    "Pembaruan draf non-klinis peserta (${current.participantCode}) diterapkan dari Client (trx=$hostTransactionId).",
                                ),
                                previousVersion = current.version,
                                newVersion = updated.version,
                                createdAt = now,
                            ),
                        )
                        HostChangeJournalRecorder.recordParticipantChange(
                            db = db,
                            participant = updated,
                            operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                            actorUserId = actorUserId,
                            originDeviceId = authenticatedDeviceId,
                            changedAt = now,
                        )
                        DomainMutationApplyOutcome.Applied
                    }
                }
            }

            DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT -> {
                val existing = db.identityDao().getFamilyByIdIncludingDeleted(item.entityId.trim())
                when (
                    val eval = conflictDetector.evaluateFamilyDraftInTransaction(
                        db = db,
                        existing = existing,
                        item = item,
                        authenticatedDeviceId = authenticatedDeviceId,
                        actorUserId = actorUserId,
                        actorRoleCode = actorRoleCode,
                        canAutoMerge = canAutoMerge,
                        now = now,
                    )
                ) {
                    is OutboundConflictEvaluation.EntityNeverExisted -> throw HostDomainRejectedException(
                        errorCode = eval.reasonCode,
                        message = eval.safeMessage,
                    )
                    is OutboundConflictEvaluation.ConflictDetected -> DomainMutationApplyOutcome.ConflictDetected(eval)
                    is OutboundConflictEvaluation.AutoMergedAndApplied -> DomainMutationApplyOutcome.AutoMerged(eval)
                    OutboundConflictEvaluation.ProceedNormalUpdate -> {
                        val current = existing!!
                        val newAddress = if (item.payload.has("address") && !item.payload.isNull("address")) {
                            item.payload.optString("address", "").trim().ifBlank { current.address }
                        } else {
                            current.address
                        }
                        val newRt = if (item.payload.has("rt") && !item.payload.isNull("rt")) {
                            item.payload.optString("rt", "").trim().ifBlank { current.rt }
                        } else {
                            current.rt
                        }
                        val newRw = if (item.payload.has("rw") && !item.payload.isNull("rw")) {
                            item.payload.optString("rw", "").trim().ifBlank { current.rw }
                        } else {
                            current.rw
                        }
                        val newVillage = if (item.payload.has("village") && !item.payload.isNull("village")) {
                            item.payload.optString("village", "").trim().ifBlank { current.village }
                        } else {
                            current.village
                        }
                        val newNotes = if (item.payload.has("notes") && !item.payload.isNull("notes")) {
                            item.payload.optString("notes", "").trim().ifBlank { current.notes }
                        } else {
                            current.notes
                        }

                        val updated = current.copy(
                            address = newAddress,
                            rt = newRt,
                            rw = newRw,
                            village = newVillage,
                            notes = newNotes,
                            updatedAt = now,
                            updatedByUserId = actorUserId,
                            version = current.version + 1L,
                        )
                        db.identityDao().updateFamilySafe(updated)
                        db.syncSecurityDao().insertAuditLog(
                            AuditLogEntity(
                                auditId = IdGenerator.newPermanentId("aud"),
                                tableName = "families",
                                recordId = current.familyId,
                                action = DatabaseConstants.AuditAction.SYNC_FAMILY_DRAFT_APPLIED,
                                actorUserId = actorUserId,
                                actorDeviceId = authenticatedDeviceId,
                                summary = SafeSyncLogSanitizer.sanitizeMessage(
                                    "Pembaruan draf kontak/alamat keluarga '${current.headOfFamilyName}' diterapkan dari Client (trx=$hostTransactionId).",
                                ),
                                previousVersion = current.version,
                                newVersion = updated.version,
                                createdAt = now,
                            ),
                        )
                        HostChangeJournalRecorder.recordFamilyChange(
                            db = db,
                            family = updated,
                            operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                            actorUserId = actorUserId,
                            originDeviceId = authenticatedDeviceId,
                            changedAt = now,
                        )
                        DomainMutationApplyOutcome.Applied
                    }
                }
            }

            else -> {
                throw HostDomainRejectedException(
                    errorCode = "OPERATION_NOT_ALLOWLISTED",
                    message = "Operasi '${item.operationType}' tidak terdaftar dalam allowlist sinkronisasi.",
                )
            }
        }
    }

    private suspend fun rejectAndLog(
        db: PosMawarHostDatabase,
        batchId: String,
        deviceId: String,
        userId: String,
        item: OutboundMutationWireItem,
        errorCode: String,
        safeMessage: String,
        now: Long,
    ): OutboundMutationResultItem {
        val cleanMsg = SafeSyncLogSanitizer.sanitizeMessage(safeMessage)
        db.syncSecurityDao().insertSyncLog(
            SyncLogEntity(
                syncLogId = IdGenerator.newPermanentId("slog"),
                queueId = null,
                deviceId = deviceId,
                direction = "INBOUND_FROM_CLIENT",
                outcome = HostMutationResponseStatus.REJECTED.code,
                message = "$errorCode: $cleanMsg",
                loggedAt = now,
            ),
        )
        db.syncSecurityDao().insertAuditLog(
            AuditLogEntity(
                auditId = IdGenerator.newPermanentId("aud"),
                tableName = "sync_inbound",
                recordId = item.mutationId.ifBlank { batchId },
                action = DatabaseConstants.AuditAction.SYNC_MUTATION_REJECTED,
                actorUserId = userId,
                actorDeviceId = deviceId,
                summary = "Mutasi #${item.sequenceNumber} (${item.operationType}) ditolak [$errorCode]: $cleanMsg",
                createdAt = now,
            ),
        )
        return OutboundMutationResultItem(
            batchId = batchId,
            mutationId = item.mutationId,
            status = HostMutationResponseStatus.REJECTED,
            errorCode = errorCode,
            safeErrorMessage = cleanMsg,
        )
    }

    private suspend fun conflictAndLog(
        db: PosMawarHostDatabase,
        batchId: String,
        deviceId: String,
        userId: String,
        item: OutboundMutationWireItem,
        errorCode: String,
        safeMessage: String,
        now: Long,
    ): OutboundMutationResultItem {
        val cleanMsg = SafeSyncLogSanitizer.sanitizeMessage(safeMessage)
        db.syncSecurityDao().insertSyncLog(
            SyncLogEntity(
                syncLogId = IdGenerator.newPermanentId("slog"),
                queueId = null,
                deviceId = deviceId,
                direction = "INBOUND_FROM_CLIENT",
                outcome = HostMutationResponseStatus.CONFLICT.code,
                message = "$errorCode: $cleanMsg",
                loggedAt = now,
            ),
        )
        db.syncSecurityDao().insertAuditLog(
            AuditLogEntity(
                auditId = IdGenerator.newPermanentId("aud"),
                tableName = "sync_inbound",
                recordId = item.mutationId,
                action = DatabaseConstants.AuditAction.SYNC_MUTATION_CONFLICT,
                actorUserId = userId,
                actorDeviceId = deviceId,
                summary = "Konflik versi pada mutasi #${item.sequenceNumber} (${item.operationType}) [$errorCode]: $cleanMsg",
                previousVersion = item.baseVersion,
                createdAt = now,
            ),
        )
        return OutboundMutationResultItem(
            batchId = batchId,
            mutationId = item.mutationId,
            status = HostMutationResponseStatus.CONFLICT,
            errorCode = errorCode,
            safeErrorMessage = cleanMsg,
        )
    }

    private suspend fun retryableAndLog(
        db: PosMawarHostDatabase,
        batchId: String,
        deviceId: String,
        item: OutboundMutationWireItem,
        errorCode: String,
        safeMessage: String,
        retryAfterMs: Long,
        now: Long,
    ): OutboundMutationResultItem {
        val cleanMsg = SafeSyncLogSanitizer.sanitizeMessage(safeMessage)
        db.syncSecurityDao().insertSyncLog(
            SyncLogEntity(
                syncLogId = IdGenerator.newPermanentId("slog"),
                queueId = null,
                deviceId = deviceId,
                direction = "INBOUND_FROM_CLIENT",
                outcome = HostMutationResponseStatus.RETRYABLE.code,
                message = "$errorCode: $cleanMsg",
                loggedAt = now,
            ),
        )
        return OutboundMutationResultItem(
            batchId = batchId,
            mutationId = item.mutationId,
            status = HostMutationResponseStatus.RETRYABLE,
            errorCode = errorCode,
            safeErrorMessage = cleanMsg,
            retryAfterMs = retryAfterMs,
        )
    }

    private class AlreadyAppliedShortcut(
        val hostTransactionId: String,
        val acknowledgedAtHost: Long,
    ) : RuntimeException()
}
