package com.example.core.sync

import android.content.Context
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.client.entity.ClientSyncLogEntity
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * Repositori antrean mutasi lokal Client dengan perlindungan enkripsi payload,
 * validasi kebijakan offline, idempotency key unik, sequence number monoton per perangkat,
 * serta isolasi kepemilikan antar pengguna saat berganti akun / logout.
 */
interface SyncQueueRepository {
    suspend fun enqueueMutation(request: SyncEnqueueRequest): SyncEnqueueOutcome
    fun observeSanitizedMutations(
        filterState: MutationSyncState? = null,
        currentDeviceIdProvider: () -> String?,
        currentUserSessionProvider: () -> ActiveUserSessionSnapshot?,
    ): Flow<List<SanitizedMutationSummary>>

    fun observeMutationDetail(
        mutationId: String,
        currentDeviceIdProvider: () -> String?,
        currentUserSessionProvider: () -> ActiveUserSessionSnapshot?,
    ): Flow<MutationDetailSnapshot?>

    suspend fun decryptOwnedPayload(mutationId: String): Result<String>
    suspend fun handleUserLogoutPreservingQueue(loggingOutUserId: String?)
    suspend fun cancelSingleMutation(mutationId: String, reason: String): Result<Unit>
}

class DefaultSyncQueueRepository(
    private val mutationStore: MutationStore,
    private val statusManager: MutationStatusManager,
    private val policyRegistry: SyncPolicyRegistry,
    private val payloadProtector: MutationPayloadProtector,
    private val credentialStore: ClientSecureCredentialStore,
    private val userSessionStore: ClientUserSessionStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : SyncQueueRepository {

    constructor(context: Context) : this(
        mutationStore = RoomMutationStore(PosMawarDatabaseManager.getInstance(context).clientDatabase),
        statusManager = DefaultMutationStatusManager(RoomMutationStore(PosMawarDatabaseManager.getInstance(context).clientDatabase)),
        policyRegistry = DefaultSyncPolicyRegistry(),
        payloadProtector = MutationPayloadProtector(),
        credentialStore = ClientSecureCredentialStore(context),
        userSessionStore = ClientUserSessionStore(context),
    )

    override suspend fun enqueueMutation(request: SyncEnqueueRequest): SyncEnqueueOutcome {
        val activeSession = userSessionStore.load()
        val policyEval = policyRegistry.evaluateQueueEligibility(request.operationType, activeSession)
        if (policyEval is PolicyEvaluationResult.Denied) {
            return SyncEnqueueOutcome.BlockedByPolicy(
                operationType = request.operationType,
                category = policyEval.entry.category,
                errorCode = policyEval.errorCode,
                message = policyEval.reason,
            )
        }

        val allowedEntry = (policyEval as PolicyEvaluationResult.Allowed).entry
        val actorUserId = activeSession?.userId?.takeIf { it.isNotBlank() }
            ?: return SyncEnqueueOutcome.ValidationFailed(
                errorCode = "USER_SESSION_REQUIRED",
                message = "Sesi kader terautentikasi diperlukan sebelum menambah antrean lokal.",
            )

        if (request.entityType.isBlank() || request.entityId.isBlank() || request.payloadJson.isBlank()) {
            return SyncEnqueueOutcome.ValidationFailed(
                errorCode = "INVALID_MUTATION_INPUT",
                message = "Jenis entitas, ID entitas, dan isi perubahan wajib diisi.",
            )
        }

        if (SafeSyncLogSanitizer.containsForbiddenAuthToken(request.payloadJson)) {
            return SyncEnqueueOutcome.ValidationFailed(
                errorCode = "TOKEN_IN_PAYLOAD_FORBIDDEN",
                message = "Payload mutasi ditolak: dilarang menyimpan token autentikasi atau PIN di dalam antrean.",
            )
        }

        val rawPayloadBytes = request.payloadJson.toByteArray(Charsets.UTF_8).size
        if (rawPayloadBytes > OutboundSyncBatchConstants.MAX_SINGLE_PAYLOAD_BYTES) {
            return SyncEnqueueOutcome.ValidationFailed(
                errorCode = "PAYLOAD_TOO_LARGE",
                message = "Ukuran payload ($rawPayloadBytes byte) melebihi batas maksimum ${OutboundSyncBatchConstants.MAX_SINGLE_PAYLOAD_BYTES} byte per mutasi.",
            )
        }

        if (allowedEntry.outboundSyncAllowed) {
            when (
                val outboundEval = policyRegistry.evaluateOutboundUploadEligibility(
                    operationType = request.operationType,
                    entityType = request.entityType,
                    payloadVersion = request.payloadVersion,
                )
            ) {
                is PolicyEvaluationResult.Denied -> {
                    return SyncEnqueueOutcome.ValidationFailed(
                        errorCode = outboundEval.errorCode,
                        message = outboundEval.reason,
                    )
                }
                is PolicyEvaluationResult.Allowed -> {
                    val parsedPayload = runCatching { org.json.JSONObject(request.payloadJson) }.getOrElse {
                        return SyncEnqueueOutcome.ValidationFailed(
                            errorCode = "INVALID_JSON_PAYLOAD",
                            message = "Payload mutasi harus berupa objek JSON yang valid.",
                        )
                    }
                    val schemaError = DefaultSyncPolicyRegistry.validatePayloadSchema(
                        operationType = request.operationType,
                        payload = parsedPayload,
                        requireRequiredFields = false,
                    )
                    if (schemaError != null) {
                        return SyncEnqueueOutcome.ValidationFailed(
                            errorCode = "INVALID_PAYLOAD_SCHEMA",
                            message = schemaError,
                        )
                    }
                }
            }
        }

        val payloadForEncryption = runCatching {
            OutboundSyncProtocolCodec.attachDependencyMetadata(
                plainPayloadJson = request.payloadJson,
                dependsOnMutationId = request.dependsOnMutationId,
                dependsOnSequenceNumber = request.dependsOnSequenceNumber,
            )
        }.getOrElse {
            return SyncEnqueueOutcome.ValidationFailed(
                errorCode = "INVALID_JSON_PAYLOAD",
                message = "Payload mutasi harus berupa objek JSON yang valid.",
            )
        }

        val creds = credentialStore.load()
        val deviceId = creds?.clientDeviceId?.takeIf { it.isNotBlank() }
            ?: activeSession.boundDeviceId.takeIf { it.isNotBlank() }
            ?: "unpaired_client_device"

        val now = clock()
        val mutationId = request.customMutationId?.takeIf { it.isNotBlank() }
            ?: IdGenerator.newPermanentId("mut")
        val idempotencyKey = request.customIdempotencyKey?.takeIf { it.isNotBlank() }
            ?: IdGenerator.newPermanentId("idem")

        if (mutationStore.getByIdempotencyKey(idempotencyKey) != null) {
            return SyncEnqueueOutcome.ValidationFailed(
                errorCode = "DUPLICATE_IDEMPOTENCY_KEY",
                message = "Mutasi dengan idempotency key yang sama sudah tercatat di antrean.",
            )
        }

        val encryptedPayload = payloadProtector.encryptPayload(
            plainPayloadJson = payloadForEncryption,
            mutationId = mutationId,
            clientDeviceId = deviceId,
            actorUserId = actorUserId,
        )

        val template = ClientPendingMutationEntity(
            mutationId = mutationId,
            clientDeviceId = deviceId,
            entityType = request.entityType.trim().uppercase(),
            entityId = request.entityId.trim(),
            operationType = request.operationType.trim().uppercase(),
            baseVersion = request.baseVersion,
            payloadJson = encryptedPayload,
            payloadVersion = request.payloadVersion,
            isPayloadEncrypted = true,
            idempotencyKey = idempotencyKey,
            sequenceNumber = 0L,
            actorUserId = actorUserId,
            actorRoleCode = activeSession.roleCode,
            operationPolicy = allowedEntry.category.code,
            status = DatabaseConstants.ClientMutationStatus.PENDING,
            retryCount = 0,
            createdAtClient = now,
            createdAt = now,
            updatedAt = now,
        )

        val saved = mutationStore.insertAtomically(
            template = template,
            initialLogMessage = SafeSyncLogSanitizer.sanitizeMessage(
                "Mutasi lokal #${template.operationType} pada ${template.entityType} ditambahkan ke antrean PENDING.",
            ),
            connectionStatus = DatabaseConstants.ClientConnectionStatus.OFFLINE,
        )

        val summary = toSanitizedSummary(
            entity = saved,
            currentDeviceId = deviceId,
            currentUserSession = activeSession,
        )
        return SyncEnqueueOutcome.Queued(
            mutationId = saved.mutationId,
            sequenceNumber = saved.sequenceNumber,
            idempotencyKey = saved.idempotencyKey,
            summary = summary,
        )
    }

    override fun observeSanitizedMutations(
        filterState: MutationSyncState?,
        currentDeviceIdProvider: () -> String?,
        currentUserSessionProvider: () -> ActiveUserSessionSnapshot?,
    ): Flow<List<SanitizedMutationSummary>> {
        return mutationStore.observeAll().map { rows ->
            val currentDeviceId = currentDeviceIdProvider() ?: credentialStore.load()?.clientDeviceId
            val currentSession = currentUserSessionProvider() ?: userSessionStore.load()
            rows.filter { row ->
                filterState == null || MutationSyncState.fromCode(row.status) == filterState
            }.map { row ->
                toSanitizedSummary(row, currentDeviceId, currentSession)
            }
        }
    }

    override fun observeMutationDetail(
        mutationId: String,
        currentDeviceIdProvider: () -> String?,
        currentUserSessionProvider: () -> ActiveUserSessionSnapshot?,
    ): Flow<MutationDetailSnapshot?> {
        return combine(
            mutationStore.observeById(mutationId),
            mutationStore.observeLogsForMutation(mutationId),
        ) { entity, logEntities ->
            if (entity == null) return@combine null
            val currentDeviceId = currentDeviceIdProvider() ?: credentialStore.load()?.clientDeviceId
            val currentSession = currentUserSessionProvider() ?: userSessionStore.load()
            val summary = toSanitizedSummary(entity, currentDeviceId, currentSession)
            val logs = logEntities.map { it.toSummary() }

            val (maskedPreview, lockReason) = if (summary.isLockedForCurrentUser) {
                null to buildLockReason(entity, currentSession)
            } else {
                val plainResult = payloadProtector.decryptPayload(
                    mutation = entity,
                    currentDeviceId = currentDeviceId,
                    currentActorUserId = currentSession?.userId,
                )
                plainResult.fold(
                    onSuccess = { decryptedJson ->
                        val cleaned = runCatching {
                            OutboundSyncProtocolCodec.extractDependencyAndCleanPayload(decryptedJson).first.toString()
                        }.getOrDefault(decryptedJson)
                        SafeSyncLogSanitizer.buildMaskedPreview(cleaned) to null
                    },
                    onFailure = { null to "Payload terenkripsi tidak dapat dibuka pada konteks perangkat/pengguna saat ini." },
                )
            }

            MutationDetailSnapshot(
                summary = summary,
                baseVersion = entity.baseVersion,
                payloadVersion = entity.payloadVersion,
                idempotencyKey = entity.idempotencyKey,
                maskedPayloadPreview = maskedPreview,
                accessLockReason = lockReason,
                logs = logs,
            )
        }
    }

    override suspend fun decryptOwnedPayload(mutationId: String): Result<String> {
        val entity = mutationStore.getById(mutationId)
            ?: return Result.failure(IllegalArgumentException("Mutasi tidak ditemukan."))
        val creds = credentialStore.load()
        val session = userSessionStore.load()
        return payloadProtector.decryptPayload(
            mutation = entity,
            currentDeviceId = creds?.clientDeviceId,
            currentActorUserId = session?.userId,
        )
    }

    override suspend fun handleUserLogoutPreservingQueue(loggingOutUserId: String?) {
        // Sengaja TIDAK menghapus client_pending_mutations agar perubahan offline kader tidak hilang.
        // Payload tetap terkunci oleh AAD (clientDeviceId + actorUserId).
        val all = mutationStore.getAllAscending()
        val preservedCount = all.count {
            MutationSyncState.fromCode(it.status) != MutationSyncState.ACKNOWLEDGED &&
                MutationSyncState.fromCode(it.status) != MutationSyncState.CANCELLED
        }
        val firstPending = all.firstOrNull()
        if (preservedCount > 0 && firstPending != null) {
            mutationStore.transition(
                updatedMutation = firstPending.copy(updatedAt = clock()),
                logOutcome = "LOGOUT_PRESERVED",
                logMessage = "Logout selesai; $preservedCount antrean mutasi lokal tetap dipertahankan & dikunci oleh identitas pemilik.",
            )
        }
    }

    override suspend fun cancelSingleMutation(mutationId: String, reason: String): Result<Unit> {
        val session = userSessionStore.load()
            ?: return Result.failure(IllegalStateException("Login kader diperlukan untuk membatalkan mutasi."))
        return statusManager.cancelMutation(
            mutationId = mutationId,
            reason = reason,
            actorUserId = session.userId,
        ).map { Unit }
    }

    private fun toSanitizedSummary(
        entity: ClientPendingMutationEntity,
        currentDeviceId: String?,
        currentUserSession: ActiveUserSessionSnapshot?,
    ): SanitizedMutationSummary {
        val policyEntry = policyRegistry.classifyOperation(entity.operationType)
        val canAccess = payloadProtector.canActorAccessMutation(
            mutation = entity,
            currentDeviceId = currentDeviceId,
            currentActorUserId = currentUserSession?.userId,
        )
        return SanitizedMutationSummary(
            mutationId = entity.mutationId,
            clientDeviceId = entity.clientDeviceId,
            entityType = entity.entityType,
            entityReference = maskEntityReference(entity.entityId),
            operationType = entity.operationType,
            operationLabel = policyEntry.displayTitle,
            category = OfflineOperationCategory.fromCode(entity.operationPolicy),
            sequenceNumber = entity.sequenceNumber,
            status = MutationSyncState.fromCode(entity.status),
            retryCount = entity.retryCount,
            createdAtClient = if (entity.createdAtClient > 0L) entity.createdAtClient else entity.createdAt,
            lastAttemptAt = entity.lastAttemptAt,
            nextRetryAt = entity.nextRetryAt,
            lastErrorCode = entity.lastErrorCode,
            lastErrorSafeMessage = entity.lastErrorMessage?.let(SafeSyncLogSanitizer::sanitizeMessage),
            acknowledgedAtHost = entity.acknowledgedAtHost,
            hostTransactionId = entity.hostTransactionId,
            isLockedForCurrentUser = !canAccess,
            isPayloadEncrypted = entity.isPayloadEncrypted,
        )
    }

    private fun maskEntityReference(entityId: String): String {
        val clean = entityId.trim()
        return if (clean.length <= 12) clean else "${clean.take(8)}…${clean.takeLast(4)}"
    }

    private fun buildLockReason(
        entity: ClientPendingMutationEntity,
        session: ActiveUserSessionSnapshot?,
    ): String {
        return when {
            session == null ->
                "Detail payload terkunci. Masuk sebagai kader pemilik mutasi untuk melihat rincian."
            !entity.actorUserId.isNullOrBlank() && entity.actorUserId != session.userId ->
                "Detail payload terkunci karena mutasi ini dibuat oleh akun kader lain di perangkat ini."
            else ->
                "Detail payload terkunci oleh kebijakan isolasi perangkat."
        }
    }
}

fun ClientSyncLogEntity.toSummary(): SyncLogSummary = SyncLogSummary(
    logId = logId,
    mutationId = mutationId,
    outcome = outcome,
    connectionStatus = connectionStatus,
    errorCode = errorCode,
    safeMessage = SafeSyncLogSanitizer.sanitizeMessage(message),
    loggedAt = loggedAt,
)
