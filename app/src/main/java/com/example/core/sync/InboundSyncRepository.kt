package com.example.core.sync

import android.content.Context
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.UserAuthAccountManager
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.TlsPinningException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

sealed class InboundChangesTransportOutcome {
    data class Success(val response: InboundChangesResponse) : InboundChangesTransportOutcome()
    data class AuthFailure(val errorCode: String, val safeMessage: String) : InboundChangesTransportOutcome()
    data class CertificateFailure(val errorCode: String, val safeMessage: String) : InboundChangesTransportOutcome()
    data class TransientFailure(val errorCode: String, val safeMessage: String) : InboundChangesTransportOutcome()
    data class ProtocolError(val errorCode: String, val safeMessage: String) : InboundChangesTransportOutcome()
}

sealed class InboundSnapshotTransportOutcome {
    data class Success(val response: InboundSnapshotResponse) : InboundSnapshotTransportOutcome()
    data class AuthFailure(val errorCode: String, val safeMessage: String) : InboundSnapshotTransportOutcome()
    data class CertificateFailure(val errorCode: String, val safeMessage: String) : InboundSnapshotTransportOutcome()
    data class TransientFailure(val errorCode: String, val safeMessage: String) : InboundSnapshotTransportOutcome()
    data class ProtocolError(val errorCode: String, val safeMessage: String) : InboundSnapshotTransportOutcome()
}

interface InboundSyncRepository {
    suspend fun fetchChanges(
        cursor: Long,
        limit: Int = InboundSyncProtocolConstants.DEFAULT_DELTA_LIMIT,
        scopes: Set<String> = emptySet(),
        expectedHostEpoch: String? = null,
    ): InboundChangesTransportOutcome

    suspend fun fetchSnapshot(
        offset: Int = 0,
        limit: Int = InboundSyncProtocolConstants.DEFAULT_SNAPSHOT_LIMIT,
        scopes: Set<String> = emptySet(),
        watermark: Long? = null,
    ): InboundSnapshotTransportOutcome
}

/**
 * Repositori sinkronisasi inbound Host -> Client melalui HTTPS ter-pinning SHA-256.
 * Tidak pernah fallback ke HTTP plaintext dan selalu menyertakan token perangkat + sesi kader.
 */
class PinnedHttpsInboundSyncRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val userSessionStore: ClientUserSessionStore,
    private val transport: PinnedSyncHttpTransport = DefaultPinnedSyncHttpTransport(),
) : InboundSyncRepository {

    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        userSessionStore = ClientUserSessionStore(context),
    )

    override suspend fun fetchChanges(
        cursor: Long,
        limit: Int,
        scopes: Set<String>,
        expectedHostEpoch: String?,
    ): InboundChangesTransportOutcome = withContext(Dispatchers.IO) {
        val creds = credentialStore.load()
            ?: return@withContext InboundChangesTransportOutcome.AuthFailure(
                errorCode = "DEVICE_UNPAIRED",
                safeMessage = "Perangkat Client belum terpairing dengan Host.",
            )
        val session = userSessionStore.load()
            ?: return@withContext InboundChangesTransportOutcome.AuthFailure(
                errorCode = "MISSING_USER_SESSION",
                safeMessage = "Sesi login kader aktif diperlukan untuk menarik data dari Host.",
            )
        if (creds.pinnedCertFingerprintSha256.isBlank()) {
            return@withContext InboundChangesTransportOutcome.CertificateFailure(
                errorCode = "TLS_PIN_NOT_CONFIGURED",
                safeMessage = "Pin sertifikat TLS Host tidak tersedia.",
            )
        }

        val scopeQuery = if (scopes.isEmpty()) "" else "&scope=${scopes.joinToString(",")}"
        val epochQuery = expectedHostEpoch?.trim()?.takeIf { it.isNotEmpty() }?.let {
            "&hostEpoch=${java.net.URLEncoder.encode(it, "UTF-8")}"
        }.orEmpty()
        val url = "https://${creds.hostIp}:${creds.hostPort}/api/v1/sync/changes?cursor=$cursor&limit=$limit$scopeQuery$epochQuery"
        val headers = mapOf(
            "Authorization" to "Bearer ${creds.accessToken}",
            UserAuthAccountManager.HEADER_USER_SESSION_TOKEN to session.sessionToken,
        )

        try {
            val httpResp = transport.getJson(
                pinnedFingerprintSha256 = creds.pinnedCertFingerprintSha256,
                url = url,
                headers = headers,
            )
            return@withContext when (httpResp.statusCode) {
                in 200..299 -> {
                    val parsed = runCatching {
                        InboundSyncProtocolCodec.decodeChangesResponse(JSONObject(httpResp.body))
                    }.getOrElse {
                        return@withContext InboundChangesTransportOutcome.TransientFailure(
                            errorCode = "INVALID_INBOUND_CHANGES_RESPONSE",
                            safeMessage = "Respons perubahan inbound Host tidak dapat dibaca.",
                        )
                    }
                    InboundChangesTransportOutcome.Success(parsed)
                }
                401, 403 -> {
                    val (errCode, errMsg) = extractSafeError(httpResp.body, "AUTH_REQUIRED", "Sesi atau izin pengguna ditolak Host.")
                    InboundChangesTransportOutcome.AuthFailure(errCode, errMsg)
                }
                400 -> {
                    val (errCode, errMsg) = extractSafeError(httpResp.body, "INVALID_SYNC_REQUEST", "Permintaan perubahan inbound tidak valid.")
                    InboundChangesTransportOutcome.ProtocolError(errCode, errMsg)
                }
                else -> {
                    val (errCode, errMsg) = extractSafeError(httpResp.body, "HTTP_${httpResp.statusCode}", "Host mengembalikan status HTTP ${httpResp.statusCode}.")
                    InboundChangesTransportOutcome.TransientFailure(errCode, errMsg)
                }
            }
        } catch (tlsEx: TlsPinningException) {
            InboundChangesTransportOutcome.CertificateFailure(
                errorCode = "TLS_PIN_MISMATCH",
                safeMessage = SafeSyncLogSanitizer.sanitizeMessage(tlsEx.message),
            )
        } catch (ioEx: IOException) {
            InboundChangesTransportOutcome.TransientFailure(
                errorCode = "HOST_NETWORK_IO_ERROR",
                safeMessage = SafeSyncLogSanitizer.sanitizeMessage(
                    "Koneksi ke Host terputus saat menarik perubahan inbound: ${ioEx.message ?: "kesalahan jaringan"}",
                ),
            )
        } catch (ex: Throwable) {
            InboundChangesTransportOutcome.TransientFailure(
                errorCode = "UNEXPECTED_INBOUND_ERROR",
                safeMessage = SafeSyncLogSanitizer.sanitizeMessage(
                    "Gagal menarik perubahan inbound (${ex::class.java.simpleName}).",
                ),
            )
        }
    }

    override suspend fun fetchSnapshot(
        offset: Int,
        limit: Int,
        scopes: Set<String>,
        watermark: Long?,
    ): InboundSnapshotTransportOutcome = withContext(Dispatchers.IO) {
        val creds = credentialStore.load()
            ?: return@withContext InboundSnapshotTransportOutcome.AuthFailure(
                errorCode = "DEVICE_UNPAIRED",
                safeMessage = "Perangkat Client belum terpairing dengan Host.",
            )
        val session = userSessionStore.load()
            ?: return@withContext InboundSnapshotTransportOutcome.AuthFailure(
                errorCode = "MISSING_USER_SESSION",
                safeMessage = "Sesi login kader aktif diperlukan untuk mengambil snapshot Host.",
            )
        if (creds.pinnedCertFingerprintSha256.isBlank()) {
            return@withContext InboundSnapshotTransportOutcome.CertificateFailure(
                errorCode = "TLS_PIN_NOT_CONFIGURED",
                safeMessage = "Pin sertifikat TLS Host tidak tersedia.",
            )
        }

        val scopeQuery = if (scopes.isEmpty()) "" else "&scope=${scopes.joinToString(",")}"
        val watermarkQuery = if (watermark != null) "&watermark=$watermark" else ""
        val url = "https://${creds.hostIp}:${creds.hostPort}/api/v1/sync/snapshot?offset=$offset&limit=$limit$scopeQuery$watermarkQuery"
        val headers = mapOf(
            "Authorization" to "Bearer ${creds.accessToken}",
            UserAuthAccountManager.HEADER_USER_SESSION_TOKEN to session.sessionToken,
        )

        try {
            val httpResp = transport.getJson(
                pinnedFingerprintSha256 = creds.pinnedCertFingerprintSha256,
                url = url,
                headers = headers,
            )
            return@withContext when (httpResp.statusCode) {
                in 200..299 -> {
                    val parsed = runCatching {
                        InboundSyncProtocolCodec.decodeSnapshotResponse(JSONObject(httpResp.body))
                    }.getOrElse {
                        return@withContext InboundSnapshotTransportOutcome.TransientFailure(
                            errorCode = "INVALID_INBOUND_SNAPSHOT_RESPONSE",
                            safeMessage = "Respons snapshot Host tidak dapat dibaca.",
                        )
                    }
                    InboundSnapshotTransportOutcome.Success(parsed)
                }
                401, 403 -> {
                    val (errCode, errMsg) = extractSafeError(httpResp.body, "AUTH_REQUIRED", "Sesi atau izin pengguna ditolak Host.")
                    InboundSnapshotTransportOutcome.AuthFailure(errCode, errMsg)
                }
                400 -> {
                    val (errCode, errMsg) = extractSafeError(httpResp.body, "INVALID_SNAPSHOT_REQUEST", "Permintaan snapshot inbound tidak valid.")
                    InboundSnapshotTransportOutcome.ProtocolError(errCode, errMsg)
                }
                else -> {
                    val (errCode, errMsg) = extractSafeError(httpResp.body, "HTTP_${httpResp.statusCode}", "Host mengembalikan status HTTP ${httpResp.statusCode}.")
                    InboundSnapshotTransportOutcome.TransientFailure(errCode, errMsg)
                }
            }
        } catch (tlsEx: TlsPinningException) {
            InboundSnapshotTransportOutcome.CertificateFailure(
                errorCode = "TLS_PIN_MISMATCH",
                safeMessage = SafeSyncLogSanitizer.sanitizeMessage(tlsEx.message),
            )
        } catch (ioEx: IOException) {
            InboundSnapshotTransportOutcome.TransientFailure(
                errorCode = "HOST_NETWORK_IO_ERROR",
                safeMessage = SafeSyncLogSanitizer.sanitizeMessage(
                    "Koneksi ke Host terputus saat mengambil snapshot: ${ioEx.message ?: "kesalahan jaringan"}",
                ),
            )
        } catch (ex: Throwable) {
            InboundSnapshotTransportOutcome.TransientFailure(
                errorCode = "UNEXPECTED_SNAPSHOT_ERROR",
                safeMessage = SafeSyncLogSanitizer.sanitizeMessage(
                    "Gagal mengambil snapshot inbound (${ex::class.java.simpleName}).",
                ),
            )
        }
    }

    private fun extractSafeError(body: String, fallbackCode: String, fallbackMsg: String): Pair<String, String> {
        val json = runCatching { JSONObject(body) }.getOrNull()
        val code = json?.optString("error", "")?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: fallbackCode
        val rawMsg = json?.optString("message", "")?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: fallbackMsg
        return code to SafeSyncLogSanitizer.sanitizeMessage(rawMsg)
    }
}
