package com.example.core.service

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

sealed class ServiceRemoteOutcome<out T> {
    data class Success<T>(val data: T) : ServiceRemoteOutcome<T>()
    data class Error(
        val httpStatusCode: Int,
        val errorCode: String,
        val message: String,
        val fieldErrors: Map<String, String> = emptyMap(),
    ) : ServiceRemoteOutcome<Nothing>()
}

/**
 * Repositori sisi Client untuk Modul Meja Layanan Posyandu (Tahap 7B-4)
 * melalui HTTPS TLS dengan SHA-256 certificate pinning dan autentikasi ganda ke Host.
 */
class ClientServiceRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val sessionStore: ClientUserSessionStore,
) {
    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        sessionStore = ClientUserSessionStore(context),
    )

    suspend fun getCatalog(
        categoryGroup: String? = null,
        includeInactive: Boolean = false,
    ): ServiceRemoteOutcome<List<ServiceCatalogItemSummary>> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Perangkat harus terpairing dan kader harus login.")
        val params = buildList {
            if (!categoryGroup.isNullOrBlank()) add("categoryGroup=${encodeQuery(categoryGroup.trim())}")
            if (includeInactive) add("includeInactive=true")
        }
        val suffix = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        val resp = executeGet(
            deviceCreds,
            "/services/catalog$suffix",
            userSession.sessionToken,
        ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat katalog layanan.")
        }
        val arr = json.optJSONArray("items") ?: JSONArray()
        ServiceRemoteOutcome.Success(
            List(arr.length()) { idx -> ServiceJsonCodec.fromCatalogItemJson(arr.getJSONObject(idx)) },
        )
    }

    suspend fun createCatalogItem(payload: CatalogUpsertPayload): ServiceRemoteOutcome<ServiceCatalogItemSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
            val body = ServiceJsonCodec.toCatalogUpsertJson(payload).toString()
            val resp = executePost(
                deviceCreds,
                "/services/catalog",
                body,
                userSession.sessionToken,
            ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal menambah item katalog layanan.")
            }
            val itemObj = json.optJSONObject("item")
                ?: return@withContext ServiceRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons katalog layanan tidak lengkap.")
            ServiceRemoteOutcome.Success(ServiceJsonCodec.fromCatalogItemJson(itemObj))
        }

    suspend fun updateCatalogItem(
        catalogItemId: String,
        payload: CatalogUpsertPayload,
    ): ServiceRemoteOutcome<ServiceCatalogItemSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val body = ServiceJsonCodec.toCatalogUpsertJson(payload).toString()
        val resp = executePut(
            deviceCreds,
            "/services/catalog/${encodeSegment(catalogItemId)}",
            body,
            userSession.sessionToken,
        ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memperbarui item katalog layanan.")
        }
        val itemObj = json.optJSONObject("item")
            ?: return@withContext ServiceRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons katalog layanan tidak lengkap.")
        ServiceRemoteOutcome.Success(ServiceJsonCodec.fromCatalogItemJson(itemObj))
    }

    suspend fun toggleCatalogItemActive(
        catalogItemId: String,
        isActive: Boolean,
    ): ServiceRemoteOutcome<ServiceCatalogItemSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val body = JSONObject().put("isActive", isActive).toString()
        val resp = executePost(
            deviceCreds,
            "/services/catalog/${encodeSegment(catalogItemId)}/toggle-active",
            body,
            userSession.sessionToken,
        ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal mengubah status aktif item katalog.")
        }
        val itemObj = json.optJSONObject("item")
            ?: return@withContext ServiceRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons katalog layanan tidak lengkap.")
        ServiceRemoteOutcome.Success(ServiceJsonCodec.fromCatalogItemJson(itemObj))
    }

    suspend fun getFormContext(visitId: String): ServiceRemoteOutcome<ServiceFormContext> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/visits/${encodeSegment(visitId)}/services/form-context",
                userSession.sessionToken,
            ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat konteks Meja Layanan.")
            }
            val ctxObj = json.optJSONObject("formContext")
                ?: return@withContext ServiceRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons konteks layanan tidak lengkap.")
            ServiceRemoteOutcome.Success(ServiceJsonCodec.fromFormContextJson(ctxObj))
        }

    suspend fun getServicesForVisit(visitId: String): ServiceRemoteOutcome<List<ServiceRecordSummary>> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/visits/${encodeSegment(visitId)}/services",
                userSession.sessionToken,
            ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat daftar layanan kunjungan.")
            }
            val arr = json.optJSONArray("services") ?: JSONArray()
            ServiceRemoteOutcome.Success(
                List(arr.length()) { idx -> ServiceJsonCodec.fromServiceRecordJson(arr.getJSONObject(idx)) },
            )
        }

    suspend fun getServiceDetail(serviceId: String): ServiceRemoteOutcome<ServiceRecordSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/services/${encodeSegment(serviceId)}",
                userSession.sessionToken,
            ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat detail layanan.")
            }
            val recObj = json.optJSONObject("record")
                ?: return@withContext ServiceRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons detail layanan tidak lengkap.")
            ServiceRemoteOutcome.Success(ServiceJsonCodec.fromServiceRecordJson(recObj))
        }

    suspend fun saveVisitService(
        visitId: String,
        payload: ServiceInputPayload,
        participantId: String? = null,
        sessionId: String? = null,
    ): ServiceRemoteOutcome<ServiceRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val bodyJson = ServiceJsonCodec.toInputPayloadJson(payload).apply {
            if (!participantId.isNullOrBlank()) put("participantId", participantId)
            if (!sessionId.isNullOrBlank()) put("sessionId", sessionId)
        }
        val resp = executePost(
            deviceCreds,
            "/visits/${encodeSegment(visitId)}/services",
            bodyJson.toString(),
            userSession.sessionToken,
        ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menyimpan layanan kunjungan.")
        }
        val recObj = json.optJSONObject("record")
            ?: return@withContext ServiceRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons penyimpanan layanan tidak lengkap.")
        ServiceRemoteOutcome.Success(ServiceJsonCodec.fromServiceRecordJson(recObj))
    }

    suspend fun updateService(
        serviceId: String,
        payload: ServiceInputPayload,
        correctionReason: String,
    ): ServiceRemoteOutcome<ServiceRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val bodyJson = ServiceJsonCodec.toInputPayloadJson(payload).apply {
            put("correctionReason", correctionReason)
        }
        val resp = executePut(
            deviceCreds,
            "/services/${encodeSegment(serviceId)}",
            bodyJson.toString(),
            userSession.sessionToken,
        ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menyimpan koreksi layanan.")
        }
        val recObj = json.optJSONObject("record")
            ?: return@withContext ServiceRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons koreksi layanan tidak lengkap.")
        ServiceRemoteOutcome.Success(ServiceJsonCodec.fromServiceRecordJson(recObj))
    }

    suspend fun completeServiceStage(
        serviceIdOrVisitId: String,
        notes: String? = null,
    ): ServiceRemoteOutcome<SaveServiceOutcome> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & kader diperlukan.")
        val body = JSONObject().put("notes", notes ?: JSONObject.NULL).toString()
        val resp = executePost(
            deviceCreds,
            "/services/${encodeSegment(serviceIdOrVisitId)}/complete",
            body,
            userSession.sessionToken,
        ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menyelesaikan Meja Layanan.")
        }
        ServiceRemoteOutcome.Success(ServiceJsonCodec.fromSaveOutcomeJson(json))
    }

    suspend fun getParticipantServiceHistory(
        participantId: String,
        fromDateIso: String? = null,
        toDateIso: String? = null,
    ): ServiceRemoteOutcome<ParticipantServiceHistoryBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val params = buildList {
            if (!fromDateIso.isNullOrBlank()) add("fromDate=${encodeQuery(fromDateIso.trim())}")
            if (!toDateIso.isNullOrBlank()) add("toDate=${encodeQuery(toDateIso.trim())}")
        }
        val suffix = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        val resp = executeGet(
            deviceCreds,
            "/participants/${encodeSegment(participantId)}/services$suffix",
            userSession.sessionToken,
        ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat riwayat layanan peserta.")
        }
        val histObj = json.optJSONObject("history")
            ?: return@withContext ServiceRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons riwayat layanan tidak lengkap.")
        ServiceRemoteOutcome.Success(ServiceJsonCodec.fromParticipantHistoryJson(histObj))
    }

    suspend fun getSessionServiceSummary(
        sessionId: String,
    ): ServiceRemoteOutcome<SessionServiceSummaryBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext ServiceRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executeGet(
            deviceCreds,
            "/sessions/${encodeSegment(sessionId)}/services/summary",
            userSession.sessionToken,
        ) ?: return@withContext ServiceRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat ringkasan layanan sesi.")
        }
        val sumObj = json.optJSONObject("summary")
            ?: return@withContext ServiceRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons ringkasan layanan tidak lengkap.")
        ServiceRemoteOutcome.Success(ServiceJsonCodec.fromSessionSummaryJson(sumObj))
    }

    private fun mapHttpError(
        statusCode: Int,
        json: JSONObject?,
        fallback: String,
    ): ServiceRemoteOutcome.Error {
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
        return ServiceRemoteOutcome.Error(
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
