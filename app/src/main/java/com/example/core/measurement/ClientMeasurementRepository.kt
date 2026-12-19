package com.example.core.measurement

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

sealed class MeasurementRemoteOutcome<out T> {
    data class Success<T>(val data: T) : MeasurementRemoteOutcome<T>()
    data class Error(
        val httpStatusCode: Int,
        val errorCode: String,
        val message: String,
        val fieldErrors: Map<String, String> = emptyMap(),
        val technicalWarnings: List<TechnicalPlausibilityWarning> = emptyList(),
        val requiresExtremeConfirmation: Boolean = false,
    ) : MeasurementRemoteOutcome<Nothing>()
}

/**
 * Repositori sisi Client untuk Formulir Pengukuran Dasar, Detail Pengukuran, Koreksi,
 * dan Riwayat Pengukuran Peserta melalui HTTPS TLS dengan certificate pinning ke Host (Tahap 7B-2).
 */
class ClientMeasurementRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val sessionStore: ClientUserSessionStore,
) {
    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        sessionStore = ClientUserSessionStore(context),
    )

    suspend fun getFormContext(visitId: String): MeasurementRemoteOutcome<MeasurementFormContext> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext MeasurementRemoteOutcome.Error(401, "AUTH_REQUIRED", "Perangkat harus terpairing dan kader harus login.")
            val resp = executeGet(
                deviceCreds,
                "/visits/${encodeSegment(visitId)}/measurements/form-context",
                userSession.sessionToken,
            ) ?: return@withContext MeasurementRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat konteks formulir pengukuran.")
            }
            val ctxObj = json.optJSONObject("formContext")
                ?: return@withContext MeasurementRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons konteks formulir tidak lengkap.")
            MeasurementRemoteOutcome.Success(MeasurementJsonCodec.fromFormContextJson(ctxObj))
        }

    suspend fun getMeasurementsForVisit(visitId: String): MeasurementRemoteOutcome<List<MeasurementRecordSummary>> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext MeasurementRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/visits/${encodeSegment(visitId)}/measurements",
                userSession.sessionToken,
            ) ?: return@withContext MeasurementRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat data pengukuran kunjungan.")
            }
            val arr = json.optJSONArray("measurements") ?: JSONArray()
            MeasurementRemoteOutcome.Success(
                List(arr.length()) { idx -> MeasurementJsonCodec.fromRecordSummaryJson(arr.getJSONObject(idx)) },
            )
        }

    suspend fun getMeasurementDetail(measurementIdOrGroupId: String): MeasurementRemoteOutcome<MeasurementRecordSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext MeasurementRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/measurements/${encodeSegment(measurementIdOrGroupId)}",
                userSession.sessionToken,
            ) ?: return@withContext MeasurementRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat detail pengukuran.")
            }
            val recObj = json.optJSONObject("record")
                ?: return@withContext MeasurementRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons detail pengukuran tidak lengkap.")
            MeasurementRemoteOutcome.Success(MeasurementJsonCodec.fromRecordSummaryJson(recObj))
        }

    suspend fun getParticipantMeasurementHistory(
        participantId: String,
        fromDateIso: String? = null,
        toDateIso: String? = null,
    ): MeasurementRemoteOutcome<ParticipantMeasurementHistoryBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext MeasurementRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val params = buildList {
            if (!fromDateIso.isNullOrBlank()) add("fromDate=${encodeQuery(fromDateIso.trim())}")
            if (!toDateIso.isNullOrBlank()) add("toDate=${encodeQuery(toDateIso.trim())}")
        }
        val querySuffix = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        val resp = executeGet(
            deviceCreds,
            "/participants/${encodeSegment(participantId)}/measurements$querySuffix",
            userSession.sessionToken,
        ) ?: return@withContext MeasurementRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat riwayat pengukuran peserta.")
        }
        val histObj = json.optJSONObject("history")
            ?: return@withContext MeasurementRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons riwayat pengukuran tidak lengkap.")
        MeasurementRemoteOutcome.Success(MeasurementJsonCodec.fromHistoryBundleJson(histObj))
    }

    suspend fun saveVisitMeasurement(
        visitId: String,
        payload: MeasurementInputPayload,
        participantId: String? = null,
        sessionId: String? = null,
    ): MeasurementRemoteOutcome<SaveMeasurementOutcome> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext MeasurementRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val body = MeasurementJsonCodec.toInputPayloadJson(
            payload = payload,
            participantId = participantId,
            sessionId = sessionId,
        ).toString()
        val resp = executePost(
            deviceCreds,
            "/visits/${encodeSegment(visitId)}/measurements",
            body,
            userSession.sessionToken,
        ) ?: return@withContext MeasurementRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menyimpan pengukuran di Host.")
        }
        MeasurementRemoteOutcome.Success(MeasurementJsonCodec.fromSaveOutcomeJson(json))
    }

    suspend fun updateMeasurement(
        measurementIdOrGroupId: String,
        payload: MeasurementInputPayload,
        correctionReason: String,
    ): MeasurementRemoteOutcome<MeasurementRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext MeasurementRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val body = MeasurementJsonCodec.toInputPayloadJson(
            payload = payload,
            correctionReason = correctionReason,
        ).toString()
        val resp = executePut(
            deviceCreds,
            "/measurements/${encodeSegment(measurementIdOrGroupId)}",
            body,
            userSession.sessionToken,
        ) ?: return@withContext MeasurementRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menyimpan koreksi pengukuran di Host.")
        }
        val recObj = json.optJSONObject("record")
            ?: return@withContext MeasurementRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons koreksi pengukuran tidak lengkap.")
        MeasurementRemoteOutcome.Success(MeasurementJsonCodec.fromRecordSummaryJson(recObj))
    }

    private fun mapHttpError(
        statusCode: Int,
        json: JSONObject?,
        fallback: String,
    ): MeasurementRemoteOutcome.Error {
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
        val warnings = buildList {
            val arr = json?.optJSONArray("technicalWarnings")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    add(
                        TechnicalPlausibilityWarning(
                            fieldKey = item.optString("fieldKey", ""),
                            message = item.optString("message", ""),
                        ),
                    )
                }
            }
        }
        return MeasurementRemoteOutcome.Error(
            httpStatusCode = statusCode,
            errorCode = json?.optString("error", "ERROR") ?: "ERROR",
            message = json?.optString("message", fallback) ?: fallback,
            fieldErrors = fieldErrs,
            technicalWarnings = warnings,
            requiresExtremeConfirmation = json?.optBoolean("requiresExtremeConfirmation", false) == true,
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
