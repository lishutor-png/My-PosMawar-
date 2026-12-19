package com.example.core.sync

import android.content.Context
import androidx.room.withTransaction
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.UserAuthAccountManager
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.TlsPinningException
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientConflictSummaryEntity
import com.example.data.local.client.entity.ClientSyncLogEntity
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

sealed class ConflictTransportOutcome<out T> {
    data class Success<T>(val data: T) : ConflictTransportOutcome<T>()
    data class AuthFailure(val errorCode: String, val safeMessage: String) : ConflictTransportOutcome<Nothing>()
    data class CertificateFailure(val errorCode: String, val safeMessage: String) : ConflictTransportOutcome<Nothing>()
    data class Failure(val errorCode: String, val safeMessage: String) : ConflictTransportOutcome<Nothing>()
}

interface ConflictSyncRepository {
    suspend fun fetchConflicts(
        statusFilter: String? = null,
        conflictTypeFilter: String? = null,
    ): ConflictTransportOutcome<ConflictListResponse>

    suspend fun fetchConflictDetail(
        conflictId: String,
        markUnderReview: Boolean = false,
    ): ConflictTransportOutcome<ConflictDetailDto>

    suspend fun resolveConflict(
        conflictId: String,
        request: ResolveConflictRequest,
    ): ConflictTransportOutcome<ResolveConflictResult>
}

class PinnedHttpsConflictSyncRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val userSessionStore: ClientUserSessionStore,
    private val transport: PinnedSyncHttpTransport = DefaultPinnedSyncHttpTransport(),
) : ConflictSyncRepository {

    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        userSessionStore = ClientUserSessionStore(context),
    )

    override suspend fun fetchConflicts(
        statusFilter: String?,
        conflictTypeFilter: String?,
    ): ConflictTransportOutcome<ConflictListResponse> = withContext(Dispatchers.IO) {
        val creds = credentialStore.load()
            ?: return@withContext ConflictTransportOutcome.AuthFailure("DEVICE_UNPAIRED", "Perangkat belum terpairing dengan Host.")
        val session = userSessionStore.load()
            ?: return@withContext ConflictTransportOutcome.AuthFailure("MISSING_USER_SESSION", "Sesi login kader diperlukan.")
        if (creds.pinnedCertFingerprintSha256.isBlank()) {
            return@withContext ConflictTransportOutcome.CertificateFailure("TLS_PIN_NOT_CONFIGURED", "Pin sertifikat TLS Host tidak tersedia.")
        }

        val queryParts = mutableListOf<String>()
        if (!statusFilter.isNullOrBlank()) queryParts += "status=${statusFilter.trim()}"
        if (!conflictTypeFilter.isNullOrBlank()) queryParts += "type=${conflictTypeFilter.trim()}"
        val qs = if (queryParts.isEmpty()) "" else "?${queryParts.joinToString("&")}"
        val url = "https://${creds.hostIp}:${creds.hostPort}/api/v1/sync/conflicts$qs"

        executeGet(creds.pinnedCertFingerprintSha256, url, creds.accessToken, session.sessionToken) { json ->
            ConflictProtocolCodec.decodeListResponse(json)
        }
    }

    override suspend fun fetchConflictDetail(
        conflictId: String,
        markUnderReview: Boolean,
    ): ConflictTransportOutcome<ConflictDetailDto> = withContext(Dispatchers.IO) {
        val creds = credentialStore.load()
            ?: return@withContext ConflictTransportOutcome.AuthFailure("DEVICE_UNPAIRED", "Perangkat belum terpairing dengan Host.")
        val session = userSessionStore.load()
            ?: return@withContext ConflictTransportOutcome.AuthFailure("MISSING_USER_SESSION", "Sesi login kader diperlukan.")
        if (creds.pinnedCertFingerprintSha256.isBlank()) {
            return@withContext ConflictTransportOutcome.CertificateFailure("TLS_PIN_NOT_CONFIGURED", "Pin sertifikat TLS Host tidak tersedia.")
        }

        val url = "https://${creds.hostIp}:${creds.hostPort}/api/v1/sync/conflicts/${conflictId.trim()}?review=$markUnderReview"
        executeGet(creds.pinnedCertFingerprintSha256, url, creds.accessToken, session.sessionToken) { json ->
            ConflictProtocolCodec.decodeDetail(json)
        }
    }

    override suspend fun resolveConflict(
        conflictId: String,
        request: ResolveConflictRequest,
    ): ConflictTransportOutcome<ResolveConflictResult> = withContext(Dispatchers.IO) {
        val creds = credentialStore.load()
            ?: return@withContext ConflictTransportOutcome.AuthFailure("DEVICE_UNPAIRED", "Perangkat belum terpairing dengan Host.")
        val session = userSessionStore.load()
            ?: return@withContext ConflictTransportOutcome.AuthFailure("MISSING_USER_SESSION", "Sesi login kader diperlukan.")
        if (creds.pinnedCertFingerprintSha256.isBlank()) {
            return@withContext ConflictTransportOutcome.CertificateFailure("TLS_PIN_NOT_CONFIGURED", "Pin sertifikat TLS Host tidak tersedia.")
        }

        val url = "https://${creds.hostIp}:${creds.hostPort}/api/v1/sync/conflicts/${conflictId.trim()}/resolve"
        val headers = mapOf(
            "Authorization" to "Bearer ${creds.accessToken}",
            UserAuthAccountManager.HEADER_USER_SESSION_TOKEN to session.sessionToken,
        )
        val body = ConflictProtocolCodec.encodeResolveRequest(request).toString()
        try {
            val resp = transport.postJson(
                pinnedFingerprintSha256 = creds.pinnedCertFingerprintSha256,
                url = url,
                headers = headers,
                jsonBody = body,
            )
            when (resp.statusCode) {
                in 200..299 -> {
                    val decoded = ConflictProtocolCodec.decodeResolveResult(JSONObject(resp.body))
                    ConflictTransportOutcome.Success(decoded)
                }
                401, 403 -> {
                    val (code, msg) = extractError(resp.body, "PERMISSION_DENIED", "Tidak memiliki izin menyelesaikan konflik.")
                    ConflictTransportOutcome.AuthFailure(code, msg)
                }
                else -> {
                    val (code, msg) = extractError(resp.body, "HTTP_${resp.statusCode}", "Gagal menyelesaikan konflik.")
                    ConflictTransportOutcome.Failure(code, msg)
                }
            }
        } catch (tls: TlsPinningException) {
            ConflictTransportOutcome.CertificateFailure("TLS_PIN_MISMATCH", SafeSyncLogSanitizer.sanitizeMessage(tls.message))
        } catch (io: IOException) {
            ConflictTransportOutcome.Failure("HOST_NETWORK_IO_ERROR", SafeSyncLogSanitizer.sanitizeMessage(io.message))
        } catch (ex: Throwable) {
            ConflictTransportOutcome.Failure("CONFLICT_RESOLVE_ERROR", SafeSyncLogSanitizer.sanitizeMessage(ex.message))
        }
    }

    private suspend fun <T> executeGet(
        pin: String,
        url: String,
        accessToken: String,
        sessionToken: String,
        parser: (JSONObject) -> T,
    ): ConflictTransportOutcome<T> {
        val headers = mapOf(
            "Authorization" to "Bearer $accessToken",
            UserAuthAccountManager.HEADER_USER_SESSION_TOKEN to sessionToken,
        )
        return try {
            val resp = transport.getJson(
                pinnedFingerprintSha256 = pin,
                url = url,
                headers = headers,
            )
            when (resp.statusCode) {
                in 200..299 -> ConflictTransportOutcome.Success(parser(JSONObject(resp.body)))
                401, 403 -> {
                    val (code, msg) = extractError(resp.body, "AUTH_REQUIRED", "Autentikasi atau izin ditolak Host.")
                    ConflictTransportOutcome.AuthFailure(code, msg)
                }
                else -> {
                    val (code, msg) = extractError(resp.body, "HTTP_${resp.statusCode}", "Gagal mengambil data konflik.")
                    ConflictTransportOutcome.Failure(code, msg)
                }
            }
        } catch (tls: TlsPinningException) {
            ConflictTransportOutcome.CertificateFailure("TLS_PIN_MISMATCH", SafeSyncLogSanitizer.sanitizeMessage(tls.message))
        } catch (io: IOException) {
            ConflictTransportOutcome.Failure("HOST_NETWORK_IO_ERROR", SafeSyncLogSanitizer.sanitizeMessage(io.message))
        } catch (ex: Throwable) {
            ConflictTransportOutcome.Failure("CONFLICT_FETCH_ERROR", SafeSyncLogSanitizer.sanitizeMessage(ex.message))
        }
    }

    private fun extractError(body: String, defaultCode: String, defaultMsg: String): Pair<String, String> {
        val obj = runCatching { JSONObject(body) }.getOrNull()
        val code = obj?.optString("error", defaultCode)?.takeIf { it.isNotBlank() } ?: defaultCode
        val msg = obj?.optString("message", defaultMsg)?.takeIf { it.isNotBlank() } ?: defaultMsg
        return code to SafeSyncLogSanitizer.sanitizeMessage(msg)
    }
}

/**
 * Menyelaraskan status `client_conflict_summaries`, `client_pending_mutations`, dan penanda
 * `has_pending_conflict` di cache lokal Client berdasarkan keputusan resmi Host (Tahap 8D).
 */
class ClientConflictReconciliationService(
    private val clientDatabase: PosMawarClientDatabase,
    private val conflictRepository: ConflictSyncRepository,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    constructor(context: Context) : this(
        clientDatabase = PosMawarDatabaseManager.getInstance(context).clientDatabase,
        conflictRepository = PinnedHttpsConflictSyncRepository(context),
    )

    suspend fun syncAndReconcileFromHost(): ConflictTransportOutcome<ConflictListResponse> {
        return when (val outcome = conflictRepository.fetchConflicts()) {
            is ConflictTransportOutcome.Success -> {
                reconcileSummariesIntoClientDb(outcome.data.conflicts)
                outcome
            }
            else -> outcome
        }
    }

    suspend fun reconcileSingleConflict(summary: ConflictSummaryDto) {
        reconcileSummariesIntoClientDb(listOf(summary))
    }

    suspend fun reconcileSummariesIntoClientDb(conflicts: List<ConflictSummaryDto>) {
        if (conflicts.isEmpty()) return
        val now = clock()
        val dao = clientDatabase.clientLocalDao()
        clientDatabase.withTransaction {
            val entities = conflicts.map { item ->
                ClientConflictSummaryEntity(
                    conflictId = item.conflictId,
                    mutationId = item.mutationId,
                    entityType = item.entityType,
                    entityId = item.entityId,
                    entityDisplayLabel = item.entityDisplayLabel,
                    conflictType = item.conflictType,
                    conflictStatus = item.conflictStatus,
                    severity = item.severity,
                    clientBaseVersion = item.clientBaseVersion,
                    currentHostVersion = item.currentHostVersion,
                    safeSummary = SafeSyncLogSanitizer.sanitizeMessage(item.safeSummary),
                    resolutionStrategy = item.resolutionStrategy,
                    resolutionNote = item.resolutionNote,
                    detectedAt = item.detectedAt,
                    resolvedAt = item.resolvedAt,
                    updatedAt = item.updatedAt,
                )
            }
            dao.upsertConflictSummaries(entities)

            for (item in conflicts) {
                val mutId = item.mutationId ?: continue
                val mutation = dao.getMutationById(mutId) ?: continue
                val currentStatus = MutationSyncState.fromCode(mutation.status)
                if (DatabaseConstants.ConflictStatus.isTerminal(item.conflictStatus)) {
                    if (item.conflictStatus == DatabaseConstants.ConflictStatus.REJECTED) {
                        if (currentStatus != MutationSyncState.REJECTED) {
                            dao.transitionMutationAndLog(
                                updatedMutation = mutation.copy(
                                    status = DatabaseConstants.ClientMutationStatus.REJECTED,
                                    lastErrorCode = item.resolutionStrategy ?: "CONFLICT_REJECTED",
                                    lastErrorMessage = SafeSyncLogSanitizer.sanitizeMessage(
                                        item.resolutionNote ?: "Konflik diselesaikan dengan menolak mutasi offline.",
                                    ),
                                    updatedAt = now,
                                ),
                                logOutcome = DatabaseConstants.ClientMutationStatus.REJECTED,
                                logMessage = "Konflik [${item.conflictId}] diselesaikan di Host (REJECT_MUTATION).",
                                errorCode = "CONFLICT_REJECTED",
                            )
                        }
                    } else {
                        if (currentStatus != MutationSyncState.ACKNOWLEDGED) {
                            dao.transitionMutationAndLog(
                                updatedMutation = mutation.copy(
                                    status = DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED,
                                    acknowledgedAtHost = item.resolvedAt ?: now,
                                    hostTransactionId = "cfl_res_${item.conflictId}",
                                    lastErrorCode = null,
                                    lastErrorMessage = SafeSyncLogSanitizer.sanitizeMessage(
                                        item.resolutionNote ?: "Konflik diselesaikan di Host (${item.resolutionStrategy}).",
                                    ),
                                    updatedAt = now,
                                ),
                                logOutcome = DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED,
                                logMessage = "Konflik [${item.conflictId}] diselesaikan di Host (${item.resolutionStrategy}).",
                            )
                        }
                    }
                    // Bersihkan bendera has_pending_conflict bila tidak ada lagi mutasi aktif/konflik untuk entitas tsb
                    val canonicalType = DatabaseConstants.InboundSyncEntityType.normalize(item.entityType)
                    val remaining = dao.getActivePendingMutationsForEntity(
                        entityId = item.entityId,
                        entityTypeAliases = listOf(canonicalType, item.entityType),
                    )
                    if (remaining.isEmpty()) {
                        when (canonicalType) {
                            DatabaseConstants.InboundSyncEntityType.FAMILY -> dao.setFamilyPendingConflict(item.entityId, false)
                            DatabaseConstants.InboundSyncEntityType.PARTICIPANT -> dao.setParticipantPendingConflict(item.entityId, false)
                            DatabaseConstants.InboundSyncEntityType.SESSION -> dao.setSessionPendingConflict(item.entityId, false)
                        }
                    }
                } else {
                    dao.insertClientSyncLog(
                        ClientSyncLogEntity(
                            logId = IdGenerator.newPermanentId("cslog"),
                            mutationId = mutId,
                            clientDeviceId = mutation.clientDeviceId,
                            actorUserId = mutation.actorUserId,
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                            errorCode = item.conflictType,
                            outcome = DatabaseConstants.ClientMutationStatus.CONFLICT,
                            message = SafeSyncLogSanitizer.sanitizeMessage(item.safeSummary),
                            loggedAt = now,
                        ),
                    )
                }
            }
        }
    }
}
