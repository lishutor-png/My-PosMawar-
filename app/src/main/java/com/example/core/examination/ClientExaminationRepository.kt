package com.example.core.examination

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
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

sealed class ExaminationRemoteOutcome<out T> {
    data class Success<T>(val data: T) : ExaminationRemoteOutcome<T>()
    data class Error(
        val httpStatusCode: Int,
        val errorCode: String,
        val message: String,
        val fieldErrors: Map<String, String> = emptyMap(),
    ) : ExaminationRemoteOutcome<Nothing>()
}

/**
 * Repositori sisi Client untuk Pemeriksaan Kesehatan Peserta Posyandu (Tahap 7B-3)
 * melalui HTTPS TLS dengan SHA-256 certificate pinning dan autentikasi ganda ke Host.
 */
class ClientExaminationRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val sessionStore: ClientUserSessionStore,
) {
    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        sessionStore = ClientUserSessionStore(context),
    )

    suspend fun getFormContext(visitId: String): ExaminationRemoteOutcome<ExaminationFormContext> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext ExaminationRemoteOutcome.Error(401, "AUTH_REQUIRED", "Perangkat harus terpairing dan kader harus login.")
            val resp = executeGet(
                deviceCreds,
                "/visits/${encodeSegment(visitId)}/examinations/form-context",
                userSession.sessionToken,
            ) ?: return@withContext ExaminationRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat konteks formulir pemeriksaan.")
            }
            val ctxObj = json.optJSONObject("formContext")
                ?: return@withContext ExaminationRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons konteks formulir tidak lengkap.")
            ExaminationRemoteOutcome.Success(ExaminationJsonCodec.fromFormContextJson(ctxObj))
        }

    suspend fun getExaminationsForVisit(visitId: String): ExaminationRemoteOutcome<List<ExaminationRecordSummary>> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext ExaminationRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/visits/${encodeSegment(visitId)}/examinations",
                userSession.sessionToken,
            ) ?: return@withContext ExaminationRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat pemeriksaan kunjungan.")
            }
            val arr = json.optJSONArray("examinations") ?: JSONArray()
            ExaminationRemoteOutcome.Success(
                List(arr.length()) { idx -> ExaminationJsonCodec.fromRecordSummaryJson(arr.getJSONObject(idx)) },
            )
        }

    suspend fun getExaminationDetail(examinationIdOrVisitId: String): ExaminationRemoteOutcome<ExaminationRecordSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext ExaminationRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/examinations/${encodeSegment(examinationIdOrVisitId)}",
                userSession.sessionToken,
            ) ?: return@withContext ExaminationRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat detail pemeriksaan.")
            }
            val recObj = json.optJSONObject("record")
                ?: return@withContext ExaminationRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons detail pemeriksaan tidak lengkap.")
            ExaminationRemoteOutcome.Success(ExaminationJsonCodec.fromRecordSummaryJson(recObj))
        }

    suspend fun getParticipantExaminationHistory(
        participantId: String,
        fromDateIso: String? = null,
        toDateIso: String? = null,
    ): ExaminationRemoteOutcome<ParticipantExaminationHistoryBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ExaminationRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val params = buildList {
            if (!fromDateIso.isNullOrBlank()) add("fromDate=${encodeQuery(fromDateIso.trim())}")
            if (!toDateIso.isNullOrBlank()) add("toDate=${encodeQuery(toDateIso.trim())}")
        }
        val querySuffix = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        val resp = executeGet(
            deviceCreds,
            "/participants/${encodeSegment(participantId)}/examinations$querySuffix",
            userSession.sessionToken,
        ) ?: return@withContext ExaminationRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat riwayat pemeriksaan peserta.")
        }
        val histObj = json.optJSONObject("history")
            ?: return@withContext ExaminationRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons riwayat pemeriksaan tidak lengkap.")
        ExaminationRemoteOutcome.Success(ExaminationJsonCodec.fromHistoryBundleJson(histObj))
    }

    suspend fun saveVisitExamination(
        visitId: String,
        payload: ExaminationInputPayload,
        participantId: String? = null,
        sessionId: String? = null,
    ): ExaminationRemoteOutcome<ExaminationRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ExaminationRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val body = ExaminationJsonCodec.toInputPayloadJson(
            payload = payload,
            participantId = participantId,
            sessionId = sessionId,
        ).toString()
        val resp = executePost(
            deviceCreds,
            "/visits/${encodeSegment(visitId)}/examinations",
            body,
            userSession.sessionToken,
        ) ?: return@withContext ExaminationRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menyimpan pemeriksaan di Host.")
        }
        val recObj = json.optJSONObject("record")
            ?: return@withContext ExaminationRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons penyimpanan pemeriksaan tidak lengkap.")
        ExaminationRemoteOutcome.Success(ExaminationJsonCodec.fromRecordSummaryJson(recObj))
    }

    suspend fun updateExamination(
        examinationId: String,
        payload: ExaminationInputPayload,
        correctionReason: String,
    ): ExaminationRemoteOutcome<ExaminationRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ExaminationRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val body = ExaminationJsonCodec.toInputPayloadJson(
            payload = payload,
            correctionReason = correctionReason,
        ).toString()
        val resp = executePut(
            deviceCreds,
            "/examinations/${encodeSegment(examinationId)}",
            body,
            userSession.sessionToken,
        ) ?: return@withContext ExaminationRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menyimpan koreksi pemeriksaan di Host.")
        }
        val recObj = json.optJSONObject("record")
            ?: return@withContext ExaminationRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons koreksi pemeriksaan tidak lengkap.")
        ExaminationRemoteOutcome.Success(ExaminationJsonCodec.fromRecordSummaryJson(recObj))
    }

    suspend fun completeExaminationStage(
        examinationId: String,
        notes: String? = null,
    ): ExaminationRemoteOutcome<SaveExaminationOutcome> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ExaminationRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val body = JSONObject().put("notes", notes ?: JSONObject.NULL).toString()
        val resp = executePost(
            deviceCreds,
            "/examinations/${encodeSegment(examinationId)}/complete",
            body,
            userSession.sessionToken,
        ) ?: return@withContext ExaminationRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menyelesaikan tahap pemeriksaan di Host.")
        }
        ExaminationRemoteOutcome.Success(ExaminationJsonCodec.fromSaveOutcomeJson(json))
    }

    suspend fun referExamination(
        examinationId: String,
        referralReason: String,
        referralDestination: String,
    ): ExaminationRemoteOutcome<SaveExaminationOutcome> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ExaminationRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val body = JSONObject()
            .put("referralReason", referralReason)
            .put("referralDestination", referralDestination)
            .toString()
        val resp = executePost(
            deviceCreds,
            "/examinations/${encodeSegment(examinationId)}/refer",
            body,
            userSession.sessionToken,
        ) ?: return@withContext ExaminationRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menyimpan rujukan pemeriksaan di Host.")
        }
        ExaminationRemoteOutcome.Success(ExaminationJsonCodec.fromSaveOutcomeJson(json))
    }

    suspend fun configureDangerSignCatalog(
        entries: List<DangerSignCatalogEntry>,
    ): ExaminationRemoteOutcome<Pair<List<DangerSignCatalogEntry>, String>> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ExaminationRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().put(
            "entries",
            JSONArray().apply { entries.forEach { put(ExaminationJsonCodec.toCatalogEntryJson(it)) } },
        ).toString()
        val resp = executePost(
            deviceCreds,
            "/examinations/danger-signs/catalog",
            body,
            userSession.sessionToken,
        ) ?: return@withContext ExaminationRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal mengonfigurasi pedoman tanda bahaya.")
        }
        val arr = json.optJSONArray("entries") ?: JSONArray()
        val list = List(arr.length()) { idx -> ExaminationJsonCodec.fromCatalogEntryJson(arr.getJSONObject(idx)) }
        ExaminationRemoteOutcome.Success(list to json.optString("notice", ""))
    }

    private fun mapHttpError(
        statusCode: Int,
        json: JSONObject?,
        fallback: String,
    ): ExaminationRemoteOutcome.Error {
        val fieldErrs = buildMap {
            val obj = json?.optJSONObject("fieldErrors")
            if (obj != null) {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k, "")
                    if (v.isNotBlank()) put(k, v)
                }
            }
        }
        return ExaminationRemoteOutcome.Error(
            httpStatusCode = statusCode,
            errorCode = json?.optString("error", "ERROR") ?: "ERROR",
            message = json?.optString("message", fallback) ?: fallback,
            fieldErrors = fieldErrs,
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
