package com.example.core.sync

import android.content.Context
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.UserAuthAccountManager
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.PinnedHttpResponse
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.core.pairing.TlsPinningException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

interface PinnedSyncHttpTransport {
    fun postJson(
        pinnedFingerprintSha256: String,
        url: String,
        jsonBody: String,
        headers: Map<String, String>,
    ): PinnedHttpResponse

    fun getJson(
        pinnedFingerprintSha256: String,
        url: String,
        headers: Map<String, String>,
    ): PinnedHttpResponse
}

class DefaultPinnedSyncHttpTransport : PinnedSyncHttpTransport {
    override fun postJson(
        pinnedFingerprintSha256: String,
        url: String,
        jsonBody: String,
        headers: Map<String, String>,
    ): PinnedHttpResponse {
        val client = PinnedHttpsClientFactory.buildPinnedClient(pinnedFingerprintSha256)
        return PinnedHttpsClientFactory.executePostJson(client, url, jsonBody, headers)
    }

    override fun getJson(
        pinnedFingerprintSha256: String,
        url: String,
        headers: Map<String, String>,
    ): PinnedHttpResponse {
        val client = PinnedHttpsClientFactory.buildPinnedClient(pinnedFingerprintSha256)
        return PinnedHttpsClientFactory.executeGet(client, url, headers)
    }
}

sealed class UploadBatchTransportOutcome {
    data class Success(val response: OutboundBatchResponse) : UploadBatchTransportOutcome()
    data class AuthFailure(val errorCode: String, val safeMessage: String) : UploadBatchTransportOutcome()
    data class CertificateFailure(val errorCode: String, val safeMessage: String) : UploadBatchTransportOutcome()
    data class TransientFailure(val errorCode: String, val safeMessage: String) : UploadBatchTransportOutcome()
    data class BatchProtocolError(val errorCode: String, val safeMessage: String) : UploadBatchTransportOutcome()
}

sealed class MutationStatusLookupTransportOutcome {
    data class Success(val response: HostMutationLookupResponse) : MutationStatusLookupTransportOutcome()
    data class AuthFailure(val errorCode: String, val safeMessage: String) : MutationStatusLookupTransportOutcome()
    data class CertificateFailure(val errorCode: String, val safeMessage: String) : MutationStatusLookupTransportOutcome()
    data class TransientFailure(val errorCode: String, val safeMessage: String) : MutationStatusLookupTransportOutcome()
}

interface MutationUploadRepository {
    suspend fun uploadBatch(request: OutboundMutationBatchRequest): UploadBatchTransportOutcome
    suspend fun fetchMutationStatus(mutationId: String): MutationStatusLookupTransportOutcome
}

/**
 * Repositori upload mutasi Client -> Host melalui HTTPS ter-pinning SHA-256.
 * Tidak pernah turun ke HTTP plaintext dan hanya meneruskan header autentikasi ganda resmi.
 */
class PinnedHttpsMutationUploadRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val userSessionStore: ClientUserSessionStore,
    private val transport: PinnedSyncHttpTransport = DefaultPinnedSyncHttpTransport(),
) : MutationUploadRepository {

    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        userSessionStore = ClientUserSessionStore(context),
    )

    override suspend fun uploadBatch(request: OutboundMutationBatchRequest): UploadBatchTransportOutcome =
        withContext(Dispatchers.IO) {
            val creds = credentialStore.load()
                ?: return@withContext UploadBatchTransportOutcome.AuthFailure(
                    errorCode = "DEVICE_UNPAIRED",
                    safeMessage = "Perangkat Client belum terpairing dengan Host.",
                )
            val session = userSessionStore.load()
                ?: return@withContext UploadBatchTransportOutcome.AuthFailure(
                    errorCode = "MISSING_USER_SESSION",
                    safeMessage = "Sesi login kader aktif diperlukan untuk sinkronisasi.",
                )
            if (creds.pinnedCertFingerprintSha256.isBlank()) {
                return@withContext UploadBatchTransportOutcome.CertificateFailure(
                    errorCode = "TLS_PIN_NOT_CONFIGURED",
                    safeMessage = "Pin sertifikat TLS Host tidak tersedia.",
                )
            }

            val url = "https://${creds.hostIp}:${creds.hostPort}/api/v1/sync/mutations/batch"
            val bodyJson = OutboundSyncProtocolCodec.encodeBatchRequest(request).toString()
            val headers = mapOf(
                "Authorization" to "Bearer ${creds.accessToken}",
                UserAuthAccountManager.HEADER_USER_SESSION_TOKEN to session.sessionToken,
            )

            try {
                val httpResp = transport.postJson(
                    pinnedFingerprintSha256 = creds.pinnedCertFingerprintSha256,
                    url = url,
                    jsonBody = bodyJson,
                    headers = headers,
                )
                return@withContext when (httpResp.statusCode) {
                    in 200..299 -> {
                        val parsed = runCatching {
                            OutboundSyncProtocolCodec.decodeBatchResponse(JSONObject(httpResp.body))
                        }.getOrElse {
                            return@withContext UploadBatchTransportOutcome.TransientFailure(
                                errorCode = "INVALID_HOST_SYNC_RESPONSE",
                                safeMessage = "Respons batch dari Host tidak dapat dibaca.",
                            )
                        }
                        UploadBatchTransportOutcome.Success(parsed)
                    }
                    401, 403 -> {
                        val (errCode, errMsg) = extractSafeError(httpResp.body, "AUTH_REQUIRED", "Sesi atau akses perangkat ditolak Host.")
                        UploadBatchTransportOutcome.AuthFailure(errCode, errMsg)
                    }
                    400 -> {
                        val (errCode, errMsg) = extractSafeError(httpResp.body, "INVALID_BATCH_SCHEMA", "Permintaan batch ditolak Host.")
                        UploadBatchTransportOutcome.BatchProtocolError(errCode, errMsg)
                    }
                    else -> {
                        val (errCode, errMsg) = extractSafeError(httpResp.body, "HTTP_${httpResp.statusCode}", "Host mengembalikan status HTTP ${httpResp.statusCode}.")
                        UploadBatchTransportOutcome.TransientFailure(errCode, errMsg)
                    }
                }
            } catch (tlsEx: TlsPinningException) {
                UploadBatchTransportOutcome.CertificateFailure(
                    errorCode = "TLS_PIN_MISMATCH",
                    safeMessage = SafeSyncLogSanitizer.sanitizeMessage(
                        tlsEx.message,
                    ),
                )
            } catch (ioEx: IOException) {
                UploadBatchTransportOutcome.TransientFailure(
                    errorCode = "HOST_NETWORK_IO_ERROR",
                    safeMessage = SafeSyncLogSanitizer.sanitizeMessage(
                        "Koneksi ke Host terputus saat mengunggah mutasi: ${ioEx.message ?: "kesalahan jaringan"}",
                    ),
                )
            } catch (ex: Throwable) {
                UploadBatchTransportOutcome.TransientFailure(
                    errorCode = "UNEXPECTED_UPLOAD_ERROR",
                    safeMessage = SafeSyncLogSanitizer.sanitizeMessage(
                        "Gagal mengirim mutasi ke Host (${ex::class.java.simpleName}).",
                    ),
                )
            }
        }

    override suspend fun fetchMutationStatus(mutationId: String): MutationStatusLookupTransportOutcome =
        withContext(Dispatchers.IO) {
            val creds = credentialStore.load()
                ?: return@withContext MutationStatusLookupTransportOutcome.AuthFailure(
                    errorCode = "DEVICE_UNPAIRED",
                    safeMessage = "Perangkat Client belum terpairing.",
                )
            val session = userSessionStore.load()
                ?: return@withContext MutationStatusLookupTransportOutcome.AuthFailure(
                    errorCode = "MISSING_USER_SESSION",
                    safeMessage = "Sesi kader diperlukan.",
                )
            val url = "https://${creds.hostIp}:${creds.hostPort}/api/v1/sync/mutations/status/${mutationId.trim()}"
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
                            OutboundSyncProtocolCodec.decodeLookupResponse(JSONObject(httpResp.body))
                        }.getOrElse {
                            return@withContext MutationStatusLookupTransportOutcome.TransientFailure(
                                errorCode = "INVALID_LOOKUP_RESPONSE",
                                safeMessage = "Respons status mutasi Host tidak valid.",
                            )
                        }
                        MutationStatusLookupTransportOutcome.Success(parsed)
                    }
                    401, 403 -> {
                        val (errCode, errMsg) = extractSafeError(httpResp.body, "AUTH_REQUIRED", "Autentikasi dibutuhkan untuk memeriksa status mutasi.")
                        MutationStatusLookupTransportOutcome.AuthFailure(errCode, errMsg)
                    }
                    else -> {
                        val (errCode, errMsg) = extractSafeError(httpResp.body, "HTTP_${httpResp.statusCode}", "Host gagal menjawab status mutasi.")
                        MutationStatusLookupTransportOutcome.TransientFailure(errCode, errMsg)
                    }
                }
            } catch (tlsEx: TlsPinningException) {
                MutationStatusLookupTransportOutcome.CertificateFailure(
                    errorCode = "TLS_PIN_MISMATCH",
                    safeMessage = SafeSyncLogSanitizer.sanitizeMessage(tlsEx.message),
                )
            } catch (ioEx: IOException) {
                MutationStatusLookupTransportOutcome.TransientFailure(
                    errorCode = "HOST_NETWORK_IO_ERROR",
                    safeMessage = SafeSyncLogSanitizer.sanitizeMessage("Koneksi terputus saat memeriksa status mutasi."),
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
