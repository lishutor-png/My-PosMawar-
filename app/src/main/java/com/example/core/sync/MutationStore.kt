package com.example.core.sync

import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.dao.ClientMutationCountsRow
import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.client.entity.ClientSyncLogEntity
import com.example.data.local.common.DatabaseConstants
import kotlinx.coroutines.flow.Flow

/**
 * Kontrak penyimpanan lokal antrean mutasi di Room Client.
 */
interface MutationStore {
    suspend fun insertAtomically(
        template: ClientPendingMutationEntity,
        initialLogMessage: String,
        connectionStatus: String,
    ): ClientPendingMutationEntity

    suspend fun getById(mutationId: String): ClientPendingMutationEntity?
    suspend fun getByIdempotencyKey(idempotencyKey: String): ClientPendingMutationEntity?
    suspend fun getAllAscending(): List<ClientPendingMutationEntity>
    suspend fun getDueRetryable(nowEpochMs: Long): List<ClientPendingMutationEntity>
    suspend fun transition(
        updatedMutation: ClientPendingMutationEntity,
        logOutcome: String,
        logMessage: String,
        connectionStatus: String? = null,
        errorCode: String? = null,
    )

    fun observeAll(): Flow<List<ClientPendingMutationEntity>>
    fun observeById(mutationId: String): Flow<ClientPendingMutationEntity?>
    fun observeCounts(): Flow<ClientMutationCountsRow>
    fun observeLogsForMutation(mutationId: String): Flow<List<ClientSyncLogEntity>>
    fun observeRecentLogs(limit: Int = 50): Flow<List<ClientSyncLogEntity>>
}

class RoomMutationStore(
    clientDatabase: PosMawarClientDatabase,
) : MutationStore {
    private val dao = clientDatabase.clientLocalDao()

    override suspend fun insertAtomically(
        template: ClientPendingMutationEntity,
        initialLogMessage: String,
        connectionStatus: String,
    ): ClientPendingMutationEntity = dao.enqueueMutationAtomically(
        mutationTemplate = template,
        initialLogMessage = initialLogMessage,
        connectionStatus = connectionStatus,
    )

    override suspend fun getById(mutationId: String): ClientPendingMutationEntity? =
        dao.getMutationById(mutationId)

    override suspend fun getByIdempotencyKey(idempotencyKey: String): ClientPendingMutationEntity? =
        dao.getMutationByIdempotencyKey(idempotencyKey)

    override suspend fun getAllAscending(): List<ClientPendingMutationEntity> =
        dao.getAllMutationsAscending()

    override suspend fun getDueRetryable(nowEpochMs: Long): List<ClientPendingMutationEntity> =
        dao.getDueRetryableMutations(nowEpochMs)

    override suspend fun transition(
        updatedMutation: ClientPendingMutationEntity,
        logOutcome: String,
        logMessage: String,
        connectionStatus: String?,
        errorCode: String?,
    ) {
        dao.transitionMutationAndLog(
            updatedMutation = updatedMutation,
            logOutcome = logOutcome,
            logMessage = SafeSyncLogSanitizer.sanitizeMessage(logMessage),
            connectionStatus = connectionStatus,
            errorCode = errorCode,
        )
    }

    override fun observeAll(): Flow<List<ClientPendingMutationEntity>> = dao.observeAllMutations()

    override fun observeById(mutationId: String): Flow<ClientPendingMutationEntity?> =
        dao.observeMutationById(mutationId)

    override fun observeCounts(): Flow<ClientMutationCountsRow> = dao.observeMutationCounts()

    override fun observeLogsForMutation(mutationId: String): Flow<List<ClientSyncLogEntity>> =
        dao.observeLogsForMutation(mutationId)

    override fun observeRecentLogs(limit: Int): Flow<List<ClientSyncLogEntity>> =
        dao.observeRecentSyncLogs(limit)
}

/**
 * Mesin status mutasi eksplisit yang menjaga seluruh aturan transisi status:
 * - ACKNOWLEDGED hanya sah jika Host mengembalikan `hostTransactionId` & `acknowledgedAtHost`.
 * - Mutasi ACKNOWLEDGED bersifat final dan TIDAK pernah bisa dikirim ulang atau diubah kembali ke PENDING.
 * - Mutasi REJECTED dan CONFLICT tidak pernah dihapus diam-diam.
 */
interface MutationStatusManager {
    suspend fun markSyncing(
        mutationId: String,
        connectionStatus: String = DatabaseConstants.ClientConnectionStatus.ONLINE,
    ): Result<ClientPendingMutationEntity>

    suspend fun markAcknowledged(
        mutationId: String,
        hostTransactionId: String,
        acknowledgedAtHostEpochMs: Long,
        connectionStatus: String = DatabaseConstants.ClientConnectionStatus.ONLINE,
    ): Result<ClientPendingMutationEntity>

    suspend fun markRetryWait(
        mutationId: String,
        nextRetryAtEpochMs: Long,
        errorCode: String,
        errorMessage: String,
        incrementRetryCount: Boolean = true,
        connectionStatus: String? = null,
    ): Result<ClientPendingMutationEntity>

    suspend fun markConflict(
        mutationId: String,
        errorCode: String,
        errorMessage: String,
        connectionStatus: String? = DatabaseConstants.ClientConnectionStatus.ONLINE,
    ): Result<ClientPendingMutationEntity>

    suspend fun markRejected(
        mutationId: String,
        errorCode: String,
        errorMessage: String,
        connectionStatus: String? = null,
    ): Result<ClientPendingMutationEntity>

    suspend fun cancelMutation(
        mutationId: String,
        reason: String,
        actorUserId: String,
    ): Result<ClientPendingMutationEntity>
}

class DefaultMutationStatusManager(
    private val mutationStore: MutationStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : MutationStatusManager {

    override suspend fun markSyncing(
        mutationId: String,
        connectionStatus: String,
    ): Result<ClientPendingMutationEntity> {
        val current = mutationStore.getById(mutationId)
            ?: return Result.failure(IllegalArgumentException("Mutasi tidak ditemukan."))
        val state = MutationSyncState.fromCode(current.status)
        if (state == MutationSyncState.ACKNOWLEDGED) {
            return Result.failure(IllegalStateException("Mutasi sudah ACKNOWLEDGED dan tidak boleh dikirim ulang."))
        }
        if (state == MutationSyncState.CANCELLED || state == MutationSyncState.CONFLICT || state == MutationSyncState.REJECTED) {
            return Result.failure(IllegalStateException("Mutasi berstatus ${state.code} tidak dapat dikirim ulang secara otomatis."))
        }
        val now = clock()
        val updated = current.copy(
            status = DatabaseConstants.ClientMutationStatus.SYNCING,
            lastAttemptAt = now,
            nextRetryAt = null,
            updatedAt = now,
        )
        mutationStore.transition(
            updatedMutation = updated,
            logOutcome = DatabaseConstants.ClientMutationStatus.SYNCING,
            logMessage = "Memulai pengiriman mutasi #${current.sequenceNumber} (${current.operationType}) ke Host.",
            connectionStatus = connectionStatus,
        )
        return Result.success(updated)
    }

    override suspend fun markAcknowledged(
        mutationId: String,
        hostTransactionId: String,
        acknowledgedAtHostEpochMs: Long,
        connectionStatus: String,
    ): Result<ClientPendingMutationEntity> {
        if (hostTransactionId.isBlank() || acknowledgedAtHostEpochMs <= 0L) {
            return Result.failure(
                IllegalArgumentException("ACKNOWLEDGED ditolak: konfirmasi resmi Host (hostTransactionId & timestamp) wajib ada."),
            )
        }
        val current = mutationStore.getById(mutationId)
            ?: return Result.failure(IllegalArgumentException("Mutasi tidak ditemukan."))
        val currentState = MutationSyncState.fromCode(current.status)
        if (currentState == MutationSyncState.ACKNOWLEDGED) {
            return Result.success(current)
        }
        if (currentState != MutationSyncState.SYNCING) {
            return Result.failure(
                IllegalStateException("ACKNOWLEDGED hanya sah setelah pengiriman SYNCING dan konfirmasi Host (status saat ini: ${current.status})."),
            )
        }
        val now = clock()
        val updated = current.copy(
            status = DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED,
            acknowledgedAtHost = acknowledgedAtHostEpochMs,
            hostTransactionId = hostTransactionId.trim(),
            nextRetryAt = null,
            lastErrorCode = null,
            lastErrorMessage = null,
            updatedAt = now,
        )
        mutationStore.transition(
            updatedMutation = updated,
            logOutcome = DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED,
            logMessage = "Mutasi #${current.sequenceNumber} diakui Host (trx=${hostTransactionId.take(18)}).",
            connectionStatus = connectionStatus,
        )
        return Result.success(updated)
    }

    override suspend fun markRetryWait(
        mutationId: String,
        nextRetryAtEpochMs: Long,
        errorCode: String,
        errorMessage: String,
        incrementRetryCount: Boolean,
        connectionStatus: String?,
    ): Result<ClientPendingMutationEntity> {
        val current = mutationStore.getById(mutationId)
            ?: return Result.failure(IllegalArgumentException("Mutasi tidak ditemukan."))
        val state = MutationSyncState.fromCode(current.status)
        if (state == MutationSyncState.ACKNOWLEDGED || state == MutationSyncState.CANCELLED) {
            return Result.failure(IllegalStateException("Mutasi terminal (${state.code}) tidak dapat dijadwalkan ulang."))
        }
        val now = clock()
        val safeMsg = SafeSyncLogSanitizer.sanitizeMessage(errorMessage)
        val nextRetry = if (incrementRetryCount) current.retryCount + 1 else current.retryCount
        val updated = current.copy(
            status = DatabaseConstants.ClientMutationStatus.RETRY_WAIT,
            retryCount = nextRetry,
            lastAttemptAt = current.lastAttemptAt ?: now,
            nextRetryAt = nextRetryAtEpochMs,
            lastErrorCode = errorCode.trim(),
            lastErrorMessage = safeMsg,
            updatedAt = now,
        )
        mutationStore.transition(
            updatedMutation = updated,
            logOutcome = DatabaseConstants.ClientMutationStatus.RETRY_WAIT,
            logMessage = "Menunggu coba ulang (#$nextRetry) untuk mutasi #${current.sequenceNumber}: $safeMsg",
            connectionStatus = connectionStatus,
            errorCode = errorCode,
        )
        return Result.success(updated)
    }

    override suspend fun markConflict(
        mutationId: String,
        errorCode: String,
        errorMessage: String,
        connectionStatus: String?,
    ): Result<ClientPendingMutationEntity> {
        val current = mutationStore.getById(mutationId)
            ?: return Result.failure(IllegalArgumentException("Mutasi tidak ditemukan."))
        if (MutationSyncState.fromCode(current.status) == MutationSyncState.ACKNOWLEDGED) {
            return Result.failure(IllegalStateException("Mutasi ACKNOWLEDGED tidak boleh diubah ke CONFLICT."))
        }
        val now = clock()
        val safeMsg = SafeSyncLogSanitizer.sanitizeMessage(errorMessage)
        val updated = current.copy(
            status = DatabaseConstants.ClientMutationStatus.CONFLICT,
            lastAttemptAt = now,
            nextRetryAt = null,
            lastErrorCode = errorCode.trim(),
            lastErrorMessage = safeMsg,
            updatedAt = now,
        )
        mutationStore.transition(
            updatedMutation = updated,
            logOutcome = DatabaseConstants.ClientMutationStatus.CONFLICT,
            logMessage = "Konflik versi terdeteksi pada mutasi #${current.sequenceNumber} dan dipertahankan di antrean: $safeMsg",
            connectionStatus = connectionStatus,
            errorCode = errorCode,
        )
        return Result.success(updated)
    }

    override suspend fun markRejected(
        mutationId: String,
        errorCode: String,
        errorMessage: String,
        connectionStatus: String?,
    ): Result<ClientPendingMutationEntity> {
        val current = mutationStore.getById(mutationId)
            ?: return Result.failure(IllegalArgumentException("Mutasi tidak ditemukan."))
        if (MutationSyncState.fromCode(current.status) == MutationSyncState.ACKNOWLEDGED) {
            return Result.failure(IllegalStateException("Mutasi ACKNOWLEDGED tidak boleh diubah ke REJECTED."))
        }
        val now = clock()
        val safeMsg = SafeSyncLogSanitizer.sanitizeMessage(errorMessage)
        val updated = current.copy(
            status = DatabaseConstants.ClientMutationStatus.REJECTED,
            lastAttemptAt = now,
            nextRetryAt = null,
            lastErrorCode = errorCode.trim(),
            lastErrorMessage = safeMsg,
            updatedAt = now,
        )
        mutationStore.transition(
            updatedMutation = updated,
            logOutcome = DatabaseConstants.ClientMutationStatus.REJECTED,
            logMessage = "Mutasi #${current.sequenceNumber} ditolak dan disimpan untuk audit/tinjauan: $safeMsg",
            connectionStatus = connectionStatus,
            errorCode = errorCode,
        )
        return Result.success(updated)
    }

    override suspend fun cancelMutation(
        mutationId: String,
        reason: String,
        actorUserId: String,
    ): Result<ClientPendingMutationEntity> {
        val current = mutationStore.getById(mutationId)
            ?: return Result.failure(IllegalArgumentException("Mutasi tidak ditemukan."))
        val state = MutationSyncState.fromCode(current.status)
        if (state == MutationSyncState.ACKNOWLEDGED) {
            return Result.failure(IllegalStateException("Mutasi yang sudah diakui Host tidak dapat dibatalkan."))
        }
        if (current.actorUserId != null && current.actorUserId != actorUserId) {
            return Result.failure(SecurityException("Hanya pemilik mutasi yang dapat membatalkan draf miliknya."))
        }
        val now = clock()
        val safeReason = SafeSyncLogSanitizer.sanitizeMessage(reason)
        val updated = current.copy(
            status = DatabaseConstants.ClientMutationStatus.CANCELLED,
            nextRetryAt = null,
            lastErrorCode = "CANCELLED_BY_USER",
            lastErrorMessage = safeReason,
            updatedAt = now,
        )
        mutationStore.transition(
            updatedMutation = updated,
            logOutcome = DatabaseConstants.ClientMutationStatus.CANCELLED,
            logMessage = "Mutasi #${current.sequenceNumber} dibatalkan secara terkontrol: $safeReason",
            errorCode = "CANCELLED_BY_USER",
        )
        return Result.success(updated)
    }
}
