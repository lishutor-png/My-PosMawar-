package com.example.core.sync

import com.example.core.auth.ClientUserSessionStore
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.common.DatabaseConstants
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * Gerbang pengiriman mutasi ke Host.
 * Pada Tahap 8A default-nya adalah [Stage8ADeferredDispatchGateway] yang menolak pengiriman bisnis penuh
 * hingga kontrak sinkronisasi dua arah diaktifkan pada Tahap 8B+.
 */
interface MutationDispatchGateway {
    suspend fun dispatchMutation(
        mutation: ClientPendingMutationEntity,
        decryptedPayloadJson: String,
    ): MutationDispatchResult
}

sealed class MutationDispatchResult {
    data class Acknowledged(
        val hostTransactionId: String,
        val acknowledgedAtHostEpochMs: Long,
    ) : MutationDispatchResult()

    data class TransientFailure(
        val errorCode: String,
        val message: String,
    ) : MutationDispatchResult()

    data class AuthFailure(
        val errorCode: String,
        val message: String,
    ) : MutationDispatchResult()

    data class CertificateFailure(
        val errorCode: String,
        val message: String,
    ) : MutationDispatchResult()

    data class Conflict(
        val errorCode: String,
        val message: String,
    ) : MutationDispatchResult()

    data class Rejected(
        val errorCode: String,
        val message: String,
    ) : MutationDispatchResult()

    data class DeferredStage8A(
        val reason: String,
    ) : MutationDispatchResult()
}

class Stage8ADeferredDispatchGateway : MutationDispatchGateway {
    override suspend fun dispatchMutation(
        mutation: ClientPendingMutationEntity,
        decryptedPayloadJson: String,
    ): MutationDispatchResult {
        return MutationDispatchResult.DeferredStage8A(
            reason = "Tahap 8A hanya menyiapkan antrean lokal & pemulihan koneksi; sinkronisasi pengiriman bisnis dibuka pada Tahap 8B+.",
        )
    }
}

data class SyncSchedulerRunSummary(
    val evaluatedCount: Int = 0,
    val acknowledgedCount: Int = 0,
    val scheduledRetryCount: Int = 0,
    val conflictCount: Int = 0,
    val rejectedCount: Int = 0,
    val deferredCount: Int = 0,
    val haltedDueToConnectionState: ClientConnectionState? = null,
    val safeMessage: String = "",
)

/**
 * Penjadwal retry dengan exponential backoff + jitter serta batas percobaan maksimum.
 * Berhenti otomatis bila status koneksi `AUTH_REQUIRED`, `CERTIFICATE_ERROR`, `OFFLINE`, atau `HOST_UNAVAILABLE`.
 * Tidak pernah mengirim ulang mutasi yang sudah `ACKNOWLEDGED`.
 */
interface SyncScheduler {
    val maxRetryCount: Int
    fun computeBackoffDelayMs(retryAttemptIndex: Int, jitterSample: Double? = null): Long
    suspend fun runScheduledCycle(triggerReason: String = "SCHEDULER"): SyncSchedulerRunSummary
}

class DefaultSyncScheduler(
    private val connectionMonitor: ConnectionMonitor,
    private val mutationStore: MutationStore,
    private val statusManager: MutationStatusManager,
    private val payloadProtector: MutationPayloadProtector,
    private val credentialStore: ClientSecureCredentialStore,
    private val userSessionStore: ClientUserSessionStore,
    private val dispatchGateway: MutationDispatchGateway = Stage8ADeferredDispatchGateway(),
    override val maxRetryCount: Int = DEFAULT_MAX_RETRY_COUNT,
    private val baseBackoffMs: Long = DEFAULT_BASE_BACKOFF_MS,
    private val maxBackoffMs: Long = DEFAULT_MAX_BACKOFF_MS,
    private val jitterRatio: Double = DEFAULT_JITTER_RATIO,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val jitterRandom: () -> Double = { Random.nextDouble() },
    private val outboundSyncService: OutboundSyncService? = null,
) : SyncScheduler {

    private val cycleMutex = Mutex()

    override fun computeBackoffDelayMs(retryAttemptIndex: Int, jitterSample: Double?): Long {
        val exp = retryAttemptIndex.coerceIn(0, 12)
        val raw = (baseBackoffMs.toDouble() * 2.0.pow(exp.toDouble())).toLong()
        val capped = min(raw, maxBackoffMs)
        val clampedSample = (jitterSample ?: jitterRandom()).coerceIn(0.0, 1.0)
        val jitterRange = (capped.toDouble() * jitterRatio).toLong().coerceAtLeast(0L)
        val jitterOffset = (clampedSample * jitterRange.toDouble()).toLong()
        return (capped + jitterOffset).coerceAtLeast(baseBackoffMs)
    }

    override suspend fun runScheduledCycle(triggerReason: String): SyncSchedulerRunSummary = cycleMutex.withLock {
        if (outboundSyncService != null) {
            val outSummary = outboundSyncService.uploadPendingMutations(triggerReason)
            return@withLock SyncSchedulerRunSummary(
                evaluatedCount = outSummary.evaluatedCount,
                acknowledgedCount = outSummary.totalSyncedCount,
                scheduledRetryCount = outSummary.retryableCount,
                conflictCount = outSummary.conflictCount,
                rejectedCount = outSummary.rejectedCount,
                deferredCount = 0,
                haltedDueToConnectionState = outSummary.haltedDueToConnectionState,
                safeMessage = outSummary.safeMessage,
            )
        }

        val check = connectionMonitor.checkNow("SYNC_CYCLE_$triggerReason")
        if (check.connectionState != ClientConnectionState.ONLINE) {
            return@withLock SyncSchedulerRunSummary(
                haltedDueToConnectionState = check.connectionState,
                safeMessage = "Pengiriman antrean ditahan: ${check.safeMessage}",
            )
        }

        val now = clock()
        val due = mutationStore.getDueRetryable(now)
        if (due.isEmpty()) {
            return@withLock SyncSchedulerRunSummary(
                safeMessage = "Host online; tidak ada mutasi siap kirim saat ini.",
            )
        }

        val activeDeviceId = credentialStore.load()?.clientDeviceId
        val activeSession = userSessionStore.load()

        var evaluated = 0
        var acknowledged = 0
        var scheduledRetry = 0
        var conflicts = 0
        var rejected = 0
        var deferred = 0

        for (item in due) {
            val state = MutationSyncState.fromCode(item.status)
            // Pengaman ganda: mutasi ACKNOWLEDGED atau terminal tidak pernah dikirim ulang
            if (state == MutationSyncState.ACKNOWLEDGED || state == MutationSyncState.CANCELLED ||
                state == MutationSyncState.CONFLICT || state == MutationSyncState.REJECTED
            ) {
                continue
            }

            if (item.retryCount >= maxRetryCount) {
                statusManager.markRejected(
                    mutationId = item.mutationId,
                    errorCode = "MAX_RETRY_EXCEEDED",
                    errorMessage = "Batas maksimum percobaan ($maxRetryCount kali) tercapai. Mutasi ditahan untuk tinjauan.",
                    connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                )
                rejected++
                evaluated++
                continue
            }

            // Pastikan mutasi milik pengguna aktif yang sedang login
            val decrypted = payloadProtector.decryptPayload(
                mutation = item,
                currentDeviceId = activeDeviceId,
                currentActorUserId = activeSession?.userId,
            )
            if (decrypted.isFailure) {
                deferred++
                evaluated++
                continue
            }

            evaluated++
            val syncingResult = statusManager.markSyncing(
                mutationId = item.mutationId,
                connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
            )
            if (syncingResult.isFailure) {
                continue
            }

            when (val res = dispatchGateway.dispatchMutation(syncingResult.getOrThrow(), decrypted.getOrThrow())) {
                is MutationDispatchResult.Acknowledged -> {
                    statusManager.markAcknowledged(
                        mutationId = item.mutationId,
                        hostTransactionId = res.hostTransactionId,
                        acknowledgedAtHostEpochMs = res.acknowledgedAtHostEpochMs,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                    )
                    acknowledged++
                }

                is MutationDispatchResult.TransientFailure -> {
                    val nextAttemptNumber = item.retryCount + 1
                    if (nextAttemptNumber >= maxRetryCount) {
                        statusManager.markRejected(
                            mutationId = item.mutationId,
                            errorCode = "MAX_RETRY_EXCEEDED",
                            errorMessage = "Gagal setelah $nextAttemptNumber percobaan (${res.errorCode}): ${res.message}",
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.HOST_UNAVAILABLE,
                        )
                        rejected++
                    } else {
                        val delayMs = computeBackoffDelayMs(item.retryCount)
                        statusManager.markRetryWait(
                            mutationId = item.mutationId,
                            nextRetryAtEpochMs = clock() + delayMs,
                            errorCode = res.errorCode,
                            errorMessage = res.message,
                            incrementRetryCount = true,
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.HOST_UNAVAILABLE,
                        )
                        scheduledRetry++
                    }
                }

                is MutationDispatchResult.AuthFailure -> {
                    statusManager.markRetryWait(
                        mutationId = item.mutationId,
                        nextRetryAtEpochMs = clock() + computeBackoffDelayMs(item.retryCount),
                        errorCode = res.errorCode,
                        errorMessage = res.message,
                        incrementRetryCount = false,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.AUTH_REQUIRED,
                    )
                    connectionMonitor.onPostRequestFailure(res.errorCode)
                    return@withLock SyncSchedulerRunSummary(
                        evaluatedCount = evaluated,
                        acknowledgedCount = acknowledged,
                        scheduledRetryCount = scheduledRetry + 1,
                        conflictCount = conflicts,
                        rejectedCount = rejected,
                        deferredCount = deferred,
                        haltedDueToConnectionState = ClientConnectionState.AUTH_REQUIRED,
                        safeMessage = "Retry dihentikan: autentikasi diperlukan (${res.errorCode}).",
                    )
                }

                is MutationDispatchResult.CertificateFailure -> {
                    statusManager.markRetryWait(
                        mutationId = item.mutationId,
                        nextRetryAtEpochMs = clock() + computeBackoffDelayMs(item.retryCount),
                        errorCode = res.errorCode,
                        errorMessage = res.message,
                        incrementRetryCount = false,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.CERTIFICATE_ERROR,
                    )
                    connectionMonitor.onPostRequestFailure(res.errorCode)
                    return@withLock SyncSchedulerRunSummary(
                        evaluatedCount = evaluated,
                        acknowledgedCount = acknowledged,
                        scheduledRetryCount = scheduledRetry + 1,
                        conflictCount = conflicts,
                        rejectedCount = rejected,
                        deferredCount = deferred,
                        haltedDueToConnectionState = ClientConnectionState.CERTIFICATE_ERROR,
                        safeMessage = "Retry dihentikan: kesalahan verifikasi sertifikat TLS (${res.errorCode}).",
                    )
                }

                is MutationDispatchResult.Conflict -> {
                    statusManager.markConflict(
                        mutationId = item.mutationId,
                        errorCode = res.errorCode,
                        errorMessage = res.message,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                    )
                    conflicts++
                }

                is MutationDispatchResult.Rejected -> {
                    statusManager.markRejected(
                        mutationId = item.mutationId,
                        errorCode = res.errorCode,
                        errorMessage = res.message,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                    )
                    rejected++
                }

                is MutationDispatchResult.DeferredStage8A -> {
                    // Kembalikan ke PENDING tanpa menaikkan retryCount karena pengiriman bisnis dibuka di Tahap 8B+
                    val nowDeferred = clock()
                    val current = mutationStore.getById(item.mutationId) ?: item
                    mutationStore.transition(
                        updatedMutation = current.copy(
                            status = DatabaseConstants.ClientMutationStatus.PENDING,
                            lastErrorCode = "STAGE_8A_DEFERRED",
                            lastErrorMessage = SafeSyncLogSanitizer.sanitizeMessage(res.reason),
                            updatedAt = nowDeferred,
                        ),
                        logOutcome = "DEFERRED_STAGE_8A",
                        logMessage = res.reason,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                        errorCode = "STAGE_8A_DEFERRED",
                    )
                    deferred++
                }
            }
        }

        SyncSchedulerRunSummary(
            evaluatedCount = evaluated,
            acknowledgedCount = acknowledged,
            scheduledRetryCount = scheduledRetry,
            conflictCount = conflicts,
            rejectedCount = rejected,
            deferredCount = deferred,
            safeMessage = "Siklus sinkronisasi selesai: $evaluated mutasi dievaluasi ($acknowledged diakui, $scheduledRetry dijadwalkan ulang).",
        )
    }

    companion object {
        const val DEFAULT_MAX_RETRY_COUNT = 5
        const val DEFAULT_BASE_BACKOFF_MS = 2_000L
        const val DEFAULT_MAX_BACKOFF_MS = 120_000L
        const val DEFAULT_JITTER_RATIO = 0.25
    }
}
