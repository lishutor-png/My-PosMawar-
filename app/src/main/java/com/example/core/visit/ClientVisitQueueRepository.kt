package com.example.core.visit

import android.content.Context
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.RemoteCallOutcome
import com.example.core.auth.UserAuthAccountManager
import com.example.core.hostserver.HostServerConstants
import com.example.core.pairing.ClientCredentialRecord
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.PinnedHttpResponse
import com.example.core.pairing.PinnedHttpsClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Repositori sisi Client untuk Pendaftaran Kunjungan, Antrean Stasiun, dan Klaim/Lease Atomik
 * via HTTPS TLS dengan certificate pinning ke Host (Tahap 7B-1).
 */
class ClientVisitQueueRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val sessionStore: ClientUserSessionStore,
) {
    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        sessionStore = ClientUserSessionStore(context),
    )

    suspend fun searchParticipantsForRegistration(
        sessionId: String,
        query: String,
    ): RemoteCallOutcome<List<ParticipantRegistrationLookupItem>> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Perangkat harus terpairing dan kader harus login.")
        val qs = "?sessionId=${encodeQuery(sessionId)}&query=${encodeQuery(query)}"
        val resp = executeGet(deviceCreds, "/visits/participants/lookup$qs", userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal mencari peserta pendaftaran.")
        }
        val arr = json.optJSONArray("participants") ?: JSONArray()
        RemoteCallOutcome.Success(
            List(arr.length()) { idx -> VisitQueueJsonCodec.fromLookupJson(arr.getJSONObject(idx)) },
        )
    }

    suspend fun registerVisit(
        sessionId: String,
        participantIdOrQr: String,
        notes: String? = null,
    ): RemoteCallOutcome<VisitDetailBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val body = JSONObject().apply {
            put("sessionId", sessionId)
            put("participantIdOrQr", participantIdOrQr)
            put("notes", notes ?: JSONObject.NULL)
        }.toString()
        val resp = executePost(deviceCreds, "/visits/register", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        parseVisitDetailResponse(resp, "Gagal mendaftarkan kunjungan peserta di Host.")
    }

    suspend fun listVisitsForSession(
        sessionId: String,
        search: String = "",
        statusFilter: String? = null,
        stageFilter: String? = null,
    ): RemoteCallOutcome<List<VisitSummary>> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val params = buildList {
            if (search.isNotBlank()) add("search=${encodeQuery(search.trim())}")
            if (!statusFilter.isNullOrBlank()) add("status=${encodeQuery(statusFilter.trim())}")
            if (!stageFilter.isNullOrBlank()) add("stage=${encodeQuery(stageFilter.trim())}")
        }
        val querySuffix = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        val resp = executeGet(
            deviceCreds,
            "/sessions/${encodeSegment(sessionId)}/visits$querySuffix",
            userSession.sessionToken,
        ) ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat daftar kunjungan sesi.")
        }
        val arr = json.optJSONArray("visits") ?: JSONArray()
        RemoteCallOutcome.Success(
            List(arr.length()) { idx -> VisitQueueJsonCodec.fromVisitSummaryJson(arr.getJSONObject(idx)) },
        )
    }

    suspend fun getVisitDetail(visitId: String): RemoteCallOutcome<VisitDetailBundle> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(deviceCreds, "/visits/${encodeSegment(visitId)}", userSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            parseVisitDetailResponse(resp, "Gagal memuat detail kunjungan.")
        }

    suspend fun getVisitHistory(visitId: String): RemoteCallOutcome<List<VisitEventSummary>> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(deviceCreds, "/visits/${encodeSegment(visitId)}/history", userSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat riwayat kunjungan.")
            }
            val arr = json.optJSONArray("events") ?: JSONArray()
            RemoteCallOutcome.Success(
                List(arr.length()) { idx -> VisitQueueJsonCodec.fromEventJson(arr.getJSONObject(idx)) },
            )
        }

    suspend fun cancelVisit(
        visitId: String,
        reason: String,
    ): RemoteCallOutcome<VisitDetailBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().put("reason", reason).toString()
        val resp = executePost(deviceCreds, "/visits/${encodeSegment(visitId)}/cancel", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseVisitDetailResponse(resp, "Gagal membatalkan kunjungan.")
    }

    suspend fun updateVisitDetails(
        visitId: String,
        notes: String?,
        correctionReason: String,
        expectedVersion: Long? = null,
    ): RemoteCallOutcome<VisitDetailBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().apply {
            put("notes", notes ?: JSONObject.NULL)
            put("correctionReason", correctionReason)
            if (expectedVersion != null) put("expectedVersion", expectedVersion)
        }.toString()
        val resp = executePut(deviceCreds, "/visits/${encodeSegment(visitId)}", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseVisitDetailResponse(resp, "Gagal memperbarui data kunjungan.")
    }

    suspend fun getSessionQueues(sessionId: String): RemoteCallOutcome<SessionQueuesSnapshot> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/sessions/${encodeSegment(sessionId)}/queues",
                userSession.sessionToken,
            ) ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat antrean pelayanan.")
            }
            val qObj = json.optJSONObject("queues")
                ?: return@withContext RemoteCallOutcome.Error(500, "INVALID_RESPONSE", "Respons antrean dari Host tidak lengkap.")
            RemoteCallOutcome.Success(VisitQueueJsonCodec.fromSessionQueuesJson(qObj))
        }

    suspend fun claimVisitStage(
        visitId: String,
        stationType: String,
        leaseDurationMs: Long = VisitQueueManager.DEFAULT_LEASE_DURATION_MS,
    ): RemoteCallOutcome<VisitDetailBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().apply {
            put("stationType", stationType)
            put("leaseDurationMs", leaseDurationMs)
        }.toString()
        val resp = executePost(deviceCreds, "/visits/${encodeSegment(visitId)}/claim", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseVisitDetailResponse(resp, "Gagal mengklaim kunjungan pada antrean.")
    }

    suspend fun renewLease(
        visitId: String,
        leaseDurationMs: Long = VisitQueueManager.DEFAULT_LEASE_DURATION_MS,
    ): RemoteCallOutcome<VisitDetailBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().put("leaseDurationMs", leaseDurationMs).toString()
        val resp = executePost(deviceCreds, "/visits/${encodeSegment(visitId)}/renew-lease", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseVisitDetailResponse(resp, "Gagal memperpanjang masa klaim kunjungan.")
    }

    suspend fun releaseLease(
        visitId: String,
        reason: String? = null,
    ): RemoteCallOutcome<VisitDetailBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().put("reason", reason ?: JSONObject.NULL).toString()
        val resp = executePost(deviceCreds, "/visits/${encodeSegment(visitId)}/release-claim", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseVisitDetailResponse(resp, "Gagal melepaskan klaim kunjungan.")
    }

    suspend fun startStationStage(
        visitId: String,
        stationType: String,
    ): RemoteCallOutcome<VisitDetailBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().put("stationType", stationType).toString()
        val resp = executePost(deviceCreds, "/visits/${encodeSegment(visitId)}/start-stage", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseVisitDetailResponse(resp, "Gagal memulai tahap pelayanan.")
    }

    suspend fun completeStationStage(
        visitId: String,
        stationType: String,
        notes: String? = null,
    ): RemoteCallOutcome<VisitDetailBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().apply {
            put("stationType", stationType)
            put("notes", notes ?: JSONObject.NULL)
        }.toString()
        val resp = executePost(deviceCreds, "/visits/${encodeSegment(visitId)}/complete-stage", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseVisitDetailResponse(resp, "Gagal menyelesaikan tahap pelayanan.")
    }

    private fun parseVisitDetailResponse(
        resp: PinnedHttpResponse,
        fallbackErrorMessage: String,
    ): RemoteCallOutcome<VisitDetailBundle> {
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return mapHttpError(resp.statusCode, json, fallbackErrorMessage)
        }
        val obj = json.optJSONObject("visitDetail")
            ?: return RemoteCallOutcome.Error(500, "INVALID_RESPONSE", "Respons detail kunjungan dari Host tidak lengkap.")
        return RemoteCallOutcome.Success(VisitQueueJsonCodec.fromVisitDetailJson(obj))
    }

    private fun mapHttpError(
        statusCode: Int,
        json: JSONObject?,
        fallback: String,
    ): RemoteCallOutcome.Error {
        return RemoteCallOutcome.Error(
            httpStatusCode = statusCode,
            errorCode = json?.optString("error", "ERROR") ?: "ERROR",
            message = json?.optString("message", fallback) ?: fallback,
        )
    }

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

    private fun executePut(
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
            PinnedHttpsClientFactory.executePutJson(client, url, jsonBody, headers)
        }.getOrNull()
    }

    private fun encodeSegment(raw: String): String = URLEncoder.encode(raw, "UTF-8")
    private fun encodeQuery(raw: String): String = URLEncoder.encode(raw, "UTF-8")
}
