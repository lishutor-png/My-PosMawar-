package com.example.core.session

import android.content.Context
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.RemoteCallOutcome
import com.example.core.auth.UserAuthAccountManager
import com.example.core.hostserver.HostServerConstants
import com.example.core.pairing.ClientCredentialRecord
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.core.pairing.PinnedHttpResponse
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Repositori sisi Client untuk mengakses & mengelola Sesi Kegiatan Posyandu via HTTPS ter-pinning.
 * Wajib menyertakan kredensial ganda:
 * - `Authorization: Bearer <deviceAccessToken>`
 * - `X-User-Session-Token: <userSessionToken>`
 * Seluruh mutasi tetap dieksekusi & divalidasi secara otoritatif di Host.
 */
class ClientSessionRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val sessionStore: ClientUserSessionStore,
) {
    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        sessionStore = ClientUserSessionStore(context),
    )

    suspend fun fetchSessions(
        filter: SessionFilterQuery = SessionFilterQuery(),
        historyOnly: Boolean = false,
    ): RemoteCallOutcome<List<SessionDetailSummary>> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(
                401,
                "AUTH_REQUIRED",
                "Perangkat harus dipairing dan akun kader harus login terlebih dahulu.",
            )

        val params = buildList {
            if (filter.search.isNotBlank()) {
                add("search=${URLEncoder.encode(filter.search.trim(), "UTF-8")}")
            }
            if (!filter.statusFilter.isNullOrBlank()) {
                add("status=${URLEncoder.encode(filter.statusFilter.trim(), "UTF-8")}")
            }
            if (filter.periodFilter != SessionPeriodFilter.SEMUA) {
                add("period=${filter.periodFilter.name}")
            }
            if (filter.assignedToMeOnly) {
                add("assignedToMe=true")
            }
            if (historyOnly) {
                add("historyOnly=true")
            }
        }
        val querySuffix = if (params.isEmpty()) "" else "?${params.joinToString("&")}"

        val resp = executeGet(deviceCreds, "/sessions$querySuffix", userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")

        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat daftar sesi dari Host.")
        }

        val arr = json.optJSONArray("sessions") ?: JSONArray()
        val list = buildList {
            for (i in 0 until arr.length()) {
                add(parseSessionSummary(arr.getJSONObject(i)))
            }
        }
        RemoteCallOutcome.Success(list)
    }

    suspend fun fetchActiveOpenSession(): RemoteCallOutcome<SessionDetailSummary?> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(
                401,
                "AUTH_REQUIRED",
                "Login perangkat & kader diperlukan.",
            )
        val resp = executeGet(deviceCreds, "/sessions/active", userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memeriksa sesi berlangsung dari Host.")
        }
        val sessionObj = json.optJSONObject("session")
        RemoteCallOutcome.Success(sessionObj?.let(::parseSessionSummary))
    }

    suspend fun fetchSessionDetail(sessionId: String): RemoteCallOutcome<SessionDetailSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(deviceCreds, "/sessions/${encodeSegment(sessionId)}", userSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat detail sesi.")
            }
            val obj = json.optJSONObject("session")
                ?: return@withContext RemoteCallOutcome.Error(500, "INVALID_RESPONSE", "Respons detail sesi tidak lengkap.")
            RemoteCallOutcome.Success(parseSessionSummary(obj))
        }

    suspend fun fetchSessionAuditLogs(sessionId: String): RemoteCallOutcome<List<AuditLogEntity>> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(deviceCreds, "/sessions/${encodeSegment(sessionId)}/audit", userSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat riwayat audit sesi.")
            }
            val arr = json.optJSONArray("logs") ?: JSONArray()
            val logs = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        AuditLogEntity(
                            auditId = o.getString("auditId"),
                            tableName = o.getString("tableName"),
                            recordId = o.getString("recordId"),
                            action = o.getString("action"),
                            actorUserId = o.optNullableString("actorUserId"),
                            actorDeviceId = o.optNullableString("actorDeviceId"),
                            summary = o.getString("summary"),
                            createdAt = o.getLong("createdAt"),
                        ),
                    )
                }
            }
            RemoteCallOutcome.Success(logs)
        }

    suspend fun fetchAssignableCadres(): RemoteCallOutcome<List<AssignableCadreUser>> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(deviceCreds, "/sessions/assignable-cadres", userSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat daftar kader.")
            }
            val arr = json.optJSONArray("cadres") ?: JSONArray()
            val users = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        AssignableCadreUser(
                            userId = o.getString("userId"),
                            username = o.getString("username"),
                            fullName = o.getString("fullName"),
                            roleCode = o.getString("roleCode"),
                            roleDisplayName = o.optString("roleDisplayName", o.getString("roleCode")),
                        ),
                    )
                }
            }
            RemoteCallOutcome.Success(users)
        }

    suspend fun createSession(request: CreateSessionRequest): RemoteCallOutcome<SessionDetailSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val body = JSONObject().apply {
                put("title", request.title)
                put("sessionCode", request.sessionCode ?: JSONObject.NULL)
                put("sessionDate", request.sessionDate)
                put("plannedStartTime", request.plannedStartTime ?: JSONObject.NULL)
                put("plannedEndTime", request.plannedEndTime ?: JSONObject.NULL)
                put("locationName", request.locationName)
                put("notes", request.notes ?: JSONObject.NULL)
                put("targetCategoryScope", request.targetCategoryScope)
                put("personInChargeUserId", request.personInChargeUserId ?: JSONObject.NULL)
                put("executorUserIds", JSONArray(request.executorUserIds))
            }.toString()
            val resp = executePost(deviceCreds, "/sessions", body, userSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            parseSingleSessionResponse(resp, "Gagal membuat sesi baru di Host.")
        }

    suspend fun updateSession(
        sessionId: String,
        request: UpdateSessionRequest,
    ): RemoteCallOutcome<SessionDetailSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().apply {
            put("title", request.title)
            put("sessionDate", request.sessionDate)
            put("plannedStartTime", request.plannedStartTime ?: JSONObject.NULL)
            put("plannedEndTime", request.plannedEndTime ?: JSONObject.NULL)
            put("locationName", request.locationName)
            put("notes", request.notes ?: JSONObject.NULL)
            put("targetCategoryScope", request.targetCategoryScope)
            if (request.updatePersonInCharge) {
                put("personInChargeUserId", request.personInChargeUserId ?: JSONObject.NULL)
            }
            if (request.executorUserIds != null) {
                put("executorUserIds", JSONArray(request.executorUserIds))
            }
        }.toString()
        val resp = executePut(deviceCreds, "/sessions/${encodeSegment(sessionId)}", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseSingleSessionResponse(resp, "Gagal memperbarui data sesi.")
    }

    suspend fun openSession(sessionId: String): RemoteCallOutcome<SessionDetailSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executePost(
                deviceCreds = deviceCreds,
                path = "/sessions/${encodeSegment(sessionId)}/open",
                jsonBody = "{}",
                userToken = userSession.sessionToken,
            ) ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            parseSingleSessionResponse(resp, "Gagal membuka sesi Posyandu.")
        }

    suspend fun closeSession(
        sessionId: String,
        closingNote: String? = null,
    ): RemoteCallOutcome<SessionDetailSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().apply {
            put("closingNote", closingNote ?: JSONObject.NULL)
        }.toString()
        val resp = executePost(
            deviceCreds = deviceCreds,
            path = "/sessions/${encodeSegment(sessionId)}/close",
            jsonBody = body,
            userToken = userSession.sessionToken,
        ) ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseSingleSessionResponse(resp, "Gagal menutup sesi Posyandu.")
    }

    suspend fun cancelSession(
        sessionId: String,
        cancellationReason: String,
    ): RemoteCallOutcome<SessionDetailSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().apply {
            put("cancellationReason", cancellationReason)
        }.toString()
        val resp = executePost(
            deviceCreds = deviceCreds,
            path = "/sessions/${encodeSegment(sessionId)}/cancel",
            jsonBody = body,
            userToken = userSession.sessionToken,
        ) ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseSingleSessionResponse(resp, "Gagal membatalkan sesi Posyandu.")
    }

    suspend fun assignCadre(
        sessionId: String,
        userId: String,
        assignmentRole: String,
    ): RemoteCallOutcome<SessionDetailSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().apply {
            put("userId", userId)
            put("assignmentRole", assignmentRole)
        }.toString()
        val resp = executePost(
            deviceCreds = deviceCreds,
            path = "/sessions/${encodeSegment(sessionId)}/cadres",
            jsonBody = body,
            userToken = userSession.sessionToken,
        ) ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseSingleSessionResponse(resp, "Gagal menugaskan kader ke sesi.")
    }

    suspend fun removeCadre(
        sessionId: String,
        userId: String,
    ): RemoteCallOutcome<SessionDetailSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executeDelete(
            deviceCreds = deviceCreds,
            path = "/sessions/${encodeSegment(sessionId)}/cadres/${encodeSegment(userId)}",
            userToken = userSession.sessionToken,
        ) ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        parseSingleSessionResponse(resp, "Gagal menghapus penugasan kader.")
    }

    private fun parseSingleSessionResponse(
        resp: PinnedHttpResponse,
        fallbackErrorMessage: String,
    ): RemoteCallOutcome<SessionDetailSummary> {
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return mapHttpError(resp.statusCode, json, fallbackErrorMessage)
        }
        val obj = json.optJSONObject("session")
            ?: return RemoteCallOutcome.Error(500, "INVALID_RESPONSE", "Respons sesi dari Host tidak lengkap.")
        return RemoteCallOutcome.Success(parseSessionSummary(obj))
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

    private fun parseSessionSummary(obj: JSONObject): SessionDetailSummary {
        val status = obj.optString("status", DatabaseConstants.SessionStatus.DRAFT)
        val scope = obj.optString("targetCategoryScope", DatabaseConstants.SessionCategoryScope.SEMUA)
        val closingObj = obj.optJSONObject("closingSummary")
        val closingSummary = closingObj?.let { cs ->
            SessionClosingSummary.fromJsonOrNull(cs.toString())
        }

        val entity = PosyanduSessionEntity(
            sessionId = obj.getString("sessionId"),
            sessionCode = obj.getString("sessionCode"),
            sessionDate = obj.getString("sessionDate"),
            title = obj.getString("title"),
            locationName = obj.optString("locationName", PosyanduSessionManager.DEFAULT_LOCATION_NAME),
            status = obj.optString("rawStatus", status),
            openedByUserId = obj.optNullableString("openedByUserId"),
            createdAt = obj.optLong("createdAt", 0L),
            updatedAt = obj.optLong("updatedAt", 0L),
            version = obj.optLong("version", 1L),
            plannedStartTime = obj.optNullableString("plannedStartTime"),
            plannedEndTime = obj.optNullableString("plannedEndTime"),
            notes = obj.optNullableString("notes"),
            targetCategoryScope = scope,
            personInChargeUserId = obj.optNullableString("personInChargeUserId"),
            openedAt = if (obj.isNull("openedAt")) null else obj.optLong("openedAt"),
            closedAt = if (obj.isNull("closedAt")) null else obj.optLong("closedAt"),
            closedByUserId = obj.optNullableString("closedByUserId"),
            closingNote = obj.optNullableString("closingNote"),
            closingSummaryJson = closingSummary?.toJsonString(),
            cancelledAt = if (obj.isNull("cancelledAt")) null else obj.optLong("cancelledAt"),
            cancelledByUserId = obj.optNullableString("cancelledByUserId"),
            cancellationReason = obj.optNullableString("cancellationReason"),
        )

        val cadresArr = obj.optJSONArray("assignedCadres") ?: JSONArray()
        val cadres = buildList {
            for (i in 0 until cadresArr.length()) {
                val c = cadresArr.getJSONObject(i)
                add(
                    SessionCadreAssignmentDetail(
                        sessionCadreId = c.optString("sessionCadreId"),
                        sessionId = c.optString("sessionId", entity.sessionId),
                        userId = c.getString("userId"),
                        username = c.optString("username"),
                        fullName = c.optString("fullName"),
                        roleCode = c.optString("roleCode"),
                        roleDisplayName = c.optString("roleDisplayName"),
                        assignmentRole = c.optString("assignmentRole"),
                        assignedByUserId = c.optNullableString("assignedByUserId"),
                        assignedAt = c.optLong("assignedAt", 0L),
                    ),
                )
            }
        }

        return SessionDetailSummary(
            session = entity,
            canonicalStatus = DatabaseConstants.SessionStatus.normalizeCanonical(status),
            targetCategoryScopeLabel = obj.optString(
                "targetCategoryScopeLabel",
                DatabaseConstants.SessionCategoryScope.displayLabel(scope),
            ),
            personInChargeName = obj.optNullableString("personInChargeName"),
            openedByName = obj.optNullableString("openedByName"),
            closedByName = obj.optNullableString("closedByName"),
            cancelledByName = obj.optNullableString("cancelledByName"),
            assignedCadres = cadres,
            totalVisitsCount = obj.optInt("totalVisitsCount", 0),
            unfinishedVisitsCount = obj.optInt("unfinishedVisitsCount", 0),
            closingSummary = closingSummary,
            isActorAssigned = obj.optBoolean("isActorAssigned", false),
            actorAssignmentRole = obj.optNullableString("actorAssignmentRole"),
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

    private fun executeDelete(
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
            PinnedHttpsClientFactory.executeDelete(client, url, headers)
        }.getOrNull()
    }

    private fun encodeSegment(raw: String): String = URLEncoder.encode(raw, "UTF-8")

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }
}
