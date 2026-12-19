package com.example.core.operations

import android.content.Context
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.UserAuthAccountManager
import com.example.core.hostserver.HostServerConstants
import com.example.core.pairing.ClientCredentialRecord
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.PinnedHttpResponse
import com.example.core.pairing.PinnedHttpsClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder

sealed class OperationalRemoteOutcome<out T> {
    data class Success<T>(val data: T) : OperationalRemoteOutcome<T>()
    data class Error(
        val httpStatusCode: Int,
        val errorCode: String,
        val message: String,
    ) : OperationalRemoteOutcome<Nothing>()
}

/**
 * Repositori sisi Client untuk Tahap 7B-6 melalui HTTPS TLS ter-pinning
 * dan autentikasi ganda perangkat + pengguna ke Host.
 * Perubahan status tetap dikirim langsung ke Host (tanpa antrean mutasi offline Client).
 */
class ClientOperationalRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val sessionStore: ClientUserSessionStore,
) {
    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        sessionStore = ClientUserSessionStore(context),
    )

    suspend fun getVisitCompletionChecklist(visitId: String): OperationalRemoteOutcome<VisitCompletionChecklistSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext OperationalRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat dan kader diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/visits/${encodeSegment(visitId)}/completion-checklist",
                userSession.sessionToken,
            ) ?: return@withContext OperationalRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat checklist penyelesaian kunjungan.")
            }
            val obj = json.optJSONObject("checklist")
                ?: return@withContext OperationalRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons checklist tidak lengkap.")
            OperationalRemoteOutcome.Success(OperationalJsonCodec.fromChecklistJson(obj))
        }

    suspend fun recordStageException(
        visitId: String,
        request: RecordStageExceptionRequest,
    ): OperationalRemoteOutcome<VisitCompletionChecklistSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext OperationalRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePost(
            deviceCreds,
            "/visits/${encodeSegment(visitId)}/stage-exception",
            OperationalJsonCodec.toRecordStageExceptionJson(request).toString(),
            userSession.sessionToken,
        ) ?: return@withContext OperationalRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal mencatat alasan pengecualian tahap.")
        }
        val obj = json.optJSONObject("checklist")
            ?: return@withContext OperationalRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons checklist tidak lengkap.")
        OperationalRemoteOutcome.Success(OperationalJsonCodec.fromChecklistJson(obj))
    }

    suspend fun completeVisit(
        visitId: String,
        request: CompleteVisitRequest,
    ): OperationalRemoteOutcome<VisitCompletionChecklistSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext OperationalRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePost(
            deviceCreds,
            "/visits/${encodeSegment(visitId)}/complete",
            OperationalJsonCodec.toCompleteVisitJson(request).toString(),
            userSession.sessionToken,
        ) ?: return@withContext OperationalRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menyelesaikan kunjungan.")
        }
        val obj = json.optJSONObject("checklist")
            ?: return@withContext OperationalRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons penyelesaian tidak lengkap.")
        OperationalRemoteOutcome.Success(OperationalJsonCodec.fromChecklistJson(obj))
    }

    suspend fun correctCompletedVisit(
        visitId: String,
        request: CorrectCompletedVisitRequest,
    ): OperationalRemoteOutcome<VisitCompletionChecklistSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext OperationalRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePost(
            deviceCreds,
            "/visits/${encodeSegment(visitId)}/correct",
            OperationalJsonCodec.toCorrectCompletedVisitJson(request).toString(),
            userSession.sessionToken,
        ) ?: return@withContext OperationalRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memproses koreksi kunjungan.")
        }
        val obj = json.optJSONObject("checklist")
            ?: return@withContext OperationalRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons koreksi tidak lengkap.")
        OperationalRemoteOutcome.Success(OperationalJsonCodec.fromChecklistJson(obj))
    }

    suspend fun getVisitOperationalSummary(visitId: String): OperationalRemoteOutcome<VisitOperationalSummaryBundle> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext OperationalRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/visits/${encodeSegment(visitId)}/summary",
                userSession.sessionToken,
            ) ?: return@withContext OperationalRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat ringkasan kunjungan.")
            }
            val obj = json.optJSONObject("summary")
                ?: return@withContext OperationalRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons ringkasan tidak lengkap.")
            OperationalRemoteOutcome.Success(OperationalJsonCodec.fromVisitOperationalSummaryJson(obj))
        }

    suspend fun getSessionOperationalSummary(sessionId: String): OperationalRemoteOutcome<SessionOperationalSummaryBundle> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext OperationalRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/sessions/${encodeSegment(sessionId)}/operational-summary",
                userSession.sessionToken,
            ) ?: return@withContext OperationalRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat rekap operasional sesi.")
            }
            val obj = json.optJSONObject("summary")
                ?: return@withContext OperationalRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons rekap sesi tidak lengkap.")
            OperationalRemoteOutcome.Success(OperationalJsonCodec.fromSessionOperationalSummaryJson(obj))
        }

    suspend fun getSessionClosingReview(sessionId: String): OperationalRemoteOutcome<SessionClosingReviewBundle> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext OperationalRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/sessions/${encodeSegment(sessionId)}/closing-review",
                userSession.sessionToken,
            ) ?: return@withContext OperationalRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat tinjauan penutupan sesi.")
            }
            val obj = json.optJSONObject("review")
                ?: return@withContext OperationalRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons tinjauan penutupan tidak lengkap.")
            OperationalRemoteOutcome.Success(OperationalJsonCodec.fromSessionClosingReviewJson(obj))
        }

    suspend fun closeSessionWithReview(
        sessionId: String,
        request: CloseSessionWithReviewRequest,
    ): OperationalRemoteOutcome<SessionClosingReviewBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext OperationalRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePost(
            deviceCreds,
            "/sessions/${encodeSegment(sessionId)}/close-with-review",
            OperationalJsonCodec.toCloseSessionWithReviewJson(request).toString(),
            userSession.sessionToken,
        ) ?: return@withContext OperationalRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menutup sesi Posyandu.")
        }
        val obj = json.optJSONObject("review")
            ?: return@withContext OperationalRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons penutupan sesi tidak lengkap.")
        OperationalRemoteOutcome.Success(OperationalJsonCodec.fromSessionClosingReviewJson(obj))
    }

    suspend fun correctClosedSession(
        sessionId: String,
        request: CorrectClosedSessionRequest,
    ): OperationalRemoteOutcome<SessionClosingReviewBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext OperationalRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePost(
            deviceCreds,
            "/sessions/${encodeSegment(sessionId)}/correct-closed",
            OperationalJsonCodec.toCorrectClosedSessionJson(request).toString(),
            userSession.sessionToken,
        ) ?: return@withContext OperationalRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memperbarui catatan sesi tertutup.")
        }
        val obj = json.optJSONObject("review")
            ?: return@withContext OperationalRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons koreksi sesi tidak lengkap.")
        OperationalRemoteOutcome.Success(OperationalJsonCodec.fromSessionClosingReviewJson(obj))
    }

    private fun mapHttpError(
        statusCode: Int,
        json: JSONObject?,
        fallback: String,
    ): OperationalRemoteOutcome.Error = OperationalRemoteOutcome.Error(
        httpStatusCode = statusCode,
        errorCode = json?.optString("error", "ERROR") ?: "ERROR",
        message = json?.optString("message", fallback) ?: fallback,
    )

    private fun requireBothCredentials(): Pair<ClientCredentialRecord, ActiveUserSessionSnapshot>? {
        val deviceCreds = credentialStore.load() ?: return null
        val userSession = sessionStore.load() ?: return null
        return deviceCreds to userSession
    }

    private fun executeGet(
        deviceCreds: ClientCredentialRecord,
        path: String,
        userToken: String,
    ): PinnedHttpResponse? {
        val url = "https://${deviceCreds.hostIp}:${deviceCreds.hostPort}${HostServerConstants.API_BASE_PATH}$path"
        val headers = mapOf(
            "Authorization" to "Bearer ${deviceCreds.accessToken}",
            UserAuthAccountManager.HEADER_USER_SESSION_TOKEN to userToken,
        )
        return runCatching {
            val client = PinnedHttpsClientFactory.buildPinnedClient(deviceCreds.pinnedCertFingerprintSha256)
            PinnedHttpsClientFactory.executeGet(client, url, headers)
        }.getOrNull()
    }

    private fun executePost(
        deviceCreds: ClientCredentialRecord,
        path: String,
        jsonBody: String,
        userToken: String,
    ): PinnedHttpResponse? {
        val url = "https://${deviceCreds.hostIp}:${deviceCreds.hostPort}${HostServerConstants.API_BASE_PATH}$path"
        val headers = mapOf(
            "Authorization" to "Bearer ${deviceCreds.accessToken}",
            UserAuthAccountManager.HEADER_USER_SESSION_TOKEN to userToken,
        )
        return runCatching {
            val client = PinnedHttpsClientFactory.buildPinnedClient(deviceCreds.pinnedCertFingerprintSha256)
            PinnedHttpsClientFactory.executePostJson(client, url, jsonBody, headers)
        }.getOrNull()
    }

    private fun encodeSegment(raw: String): String = URLEncoder.encode(raw, "UTF-8")
}
