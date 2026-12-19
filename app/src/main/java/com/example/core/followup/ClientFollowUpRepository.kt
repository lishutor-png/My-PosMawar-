package com.example.core.followup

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

sealed class FollowUpRemoteOutcome<out T> {
    data class Success<T>(val data: T) : FollowUpRemoteOutcome<T>()
    data class Error(
        val httpStatusCode: Int,
        val errorCode: String,
        val message: String,
        val fieldErrors: Map<String, String> = emptyMap(),
    ) : FollowUpRemoteOutcome<Nothing>()
}

/**
 * Repositori sisi Client untuk Modul Tindak Lanjut & Rujukan Peserta Posyandu (Tahap 7B-5)
 * melalui HTTPS TLS dengan SHA-256 certificate pinning dan autentikasi ganda ke Host.
 */
class ClientFollowUpRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val sessionStore: ClientUserSessionStore,
) {
    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        sessionStore = ClientUserSessionStore(context),
    )

    suspend fun getDashboard(): FollowUpRemoteOutcome<FollowUpDashboardSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat dan kader diperlukan.")
            val resp = executeGet(deviceCreds, "/followups/dashboard", userSession.sessionToken)
                ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi server HTTPS Host.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat ringkasan tindak lanjut.")
            }
            val dashObj = json.optJSONObject("dashboard")
                ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons dashboard tidak lengkap.")
            FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromDashboardJson(dashObj))
        }

    suspend fun getCategories(includeInactive: Boolean = false): FollowUpRemoteOutcome<List<FollowUpCategorySummary>> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val suffix = if (includeInactive) "?includeInactive=true" else ""
            val resp = executeGet(deviceCreds, "/followups/categories$suffix", userSession.sessionToken)
                ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat kategori tindak lanjut.")
            }
            val arr = json.optJSONArray("categories") ?: JSONArray()
            FollowUpRemoteOutcome.Success(
                List(arr.length()) { FollowUpJsonCodec.fromCategoryJson(arr.getJSONObject(it)) },
            )
        }

    suspend fun createCategory(payload: FollowUpCategoryUpsertPayload): FollowUpRemoteOutcome<FollowUpCategorySummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executePost(
                deviceCreds,
                "/followups/categories",
                FollowUpJsonCodec.toCategoryUpsertJson(payload).toString(),
                userSession.sessionToken,
            ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal menambah kategori tindak lanjut.")
            }
            val obj = json.optJSONObject("category")
                ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons kategori tidak lengkap.")
            FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromCategoryJson(obj))
        }

    suspend fun updateCategory(
        categoryId: String,
        payload: FollowUpCategoryUpsertPayload,
    ): FollowUpRemoteOutcome<FollowUpCategorySummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePut(
            deviceCreds,
            "/followups/categories/${encodeSegment(categoryId)}",
            FollowUpJsonCodec.toCategoryUpsertJson(payload).toString(),
            userSession.sessionToken,
        ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memperbarui kategori tindak lanjut.")
        }
        val obj = json.optJSONObject("category")
            ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons kategori tidak lengkap.")
        FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromCategoryJson(obj))
    }

    suspend fun loadFollowUpFormContext(
        participantId: String? = null,
        visitId: String? = null,
        editFollowUpId: String? = null,
    ): FollowUpRemoteOutcome<FollowUpFormContext> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val params = buildList {
            if (!participantId.isNullOrBlank()) add("participantId=${encodeQuery(participantId.trim())}")
            if (!visitId.isNullOrBlank()) add("visitId=${encodeQuery(visitId.trim())}")
            if (!editFollowUpId.isNullOrBlank()) add("editFollowUpId=${encodeQuery(editFollowUpId.trim())}")
        }
        val suffix = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        val resp = executeGet(deviceCreds, "/followups/form-context$suffix", userSession.sessionToken)
            ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat konteks formulir tindak lanjut.")
        }
        val obj = json.optJSONObject("formContext")
            ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons formContext tidak lengkap.")
        FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromFollowUpFormContextJson(obj))
    }

    suspend fun listFollowUps(filter: FollowUpFilterQuery = FollowUpFilterQuery()): FollowUpRemoteOutcome<List<FollowUpRecordSummary>> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val suffix = buildFilterQuerySuffix(filter)
            val resp = executeGet(deviceCreds, "/followups$suffix", userSession.sessionToken)
                ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat daftar tindak lanjut.")
            }
            val arr = json.optJSONArray("followUps") ?: JSONArray()
            FollowUpRemoteOutcome.Success(
                List(arr.length()) { FollowUpJsonCodec.fromFollowUpRecordJson(arr.getJSONObject(it)) },
            )
        }

    suspend fun createFollowUp(payload: FollowUpCreatePayload): FollowUpRemoteOutcome<FollowUpRecordSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executePost(
                deviceCreds,
                "/followups",
                FollowUpJsonCodec.toCreatePayloadJson(payload).toString(),
                userSession.sessionToken,
            ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal menyimpan tindak lanjut.")
            }
            val obj = json.optJSONObject("record")
                ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons tindak lanjut tidak lengkap.")
            FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromFollowUpRecordJson(obj))
        }

    suspend fun getFollowUpDetail(followUpId: String): FollowUpRemoteOutcome<FollowUpDetailBundle> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(
                deviceCreds,
                "/followups/${encodeSegment(followUpId)}",
                userSession.sessionToken,
            ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat detail tindak lanjut.")
            }
            val obj = json.optJSONObject("detail")
                ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons detail tindak lanjut tidak lengkap.")
            FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromFollowUpDetailBundleJson(obj))
        }

    suspend fun editFollowUp(
        followUpId: String,
        payload: FollowUpEditPayload,
    ): FollowUpRemoteOutcome<FollowUpRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePut(
            deviceCreds,
            "/followups/${encodeSegment(followUpId)}",
            FollowUpJsonCodec.toEditPayloadJson(payload).toString(),
            userSession.sessionToken,
        ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memperbarui tindak lanjut.")
        }
        val obj = json.optJSONObject("record")
            ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons tidak lengkap.")
        FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromFollowUpRecordJson(obj))
    }

    suspend fun assignFollowUp(
        followUpId: String,
        payload: FollowUpAssignPayload,
    ): FollowUpRemoteOutcome<FollowUpRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePost(
            deviceCreds,
            "/followups/${encodeSegment(followUpId)}/assign",
            FollowUpJsonCodec.toAssignPayloadJson(payload).toString(),
            userSession.sessionToken,
        ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menugaskan tindak lanjut.")
        }
        val obj = json.optJSONObject("record")
            ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons tidak lengkap.")
        FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromFollowUpRecordJson(obj))
    }

    suspend fun updateFollowUpStatus(
        followUpId: String,
        payload: FollowUpStatusUpdatePayload,
    ): FollowUpRemoteOutcome<FollowUpRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePost(
            deviceCreds,
            "/followups/${encodeSegment(followUpId)}/status",
            FollowUpJsonCodec.toStatusUpdatePayloadJson(payload).toString(),
            userSession.sessionToken,
        ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memperbarui status tindak lanjut.")
        }
        val obj = json.optJSONObject("record")
            ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons tidak lengkap.")
        FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromFollowUpRecordJson(obj))
    }

    suspend fun completeFollowUp(
        followUpId: String,
        payload: FollowUpCompletePayload,
    ): FollowUpRemoteOutcome<FollowUpRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePost(
            deviceCreds,
            "/followups/${encodeSegment(followUpId)}/complete",
            FollowUpJsonCodec.toCompletePayloadJson(payload).toString(),
            userSession.sessionToken,
        ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal menyelesaikan tindak lanjut.")
        }
        val obj = json.optJSONObject("record")
            ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons tidak lengkap.")
        FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromFollowUpRecordJson(obj))
    }

    suspend fun cancelFollowUp(
        followUpId: String,
        cancellationReason: String,
    ): FollowUpRemoteOutcome<FollowUpRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePost(
            deviceCreds,
            "/followups/${encodeSegment(followUpId)}/cancel",
            JSONObject().put("cancellationReason", cancellationReason).toString(),
            userSession.sessionToken,
        ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal membatalkan tindak lanjut.")
        }
        val obj = json.optJSONObject("record")
            ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons tidak lengkap.")
        FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromFollowUpRecordJson(obj))
    }

    suspend fun getParticipantFollowUpBundle(
        participantId: String,
        filter: FollowUpFilterQuery = FollowUpFilterQuery(),
    ): FollowUpRemoteOutcome<ParticipantFollowUpBundle> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val suffix = buildFilterQuerySuffix(filter)
        val resp = executeGet(
            deviceCreds,
            "/participants/${encodeSegment(participantId)}/followups$suffix",
            userSession.sessionToken,
        ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat riwayat tindak lanjut peserta.")
        }
        val obj = json.optJSONObject("bundle")
            ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons riwayat tindak lanjut tidak lengkap.")
        FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromParticipantFollowUpBundleJson(obj))
    }

    suspend fun loadReferralFormContext(
        participantId: String? = null,
        followUpId: String? = null,
        visitId: String? = null,
        sourceExaminationId: String? = null,
        sourceServiceId: String? = null,
    ): FollowUpRemoteOutcome<ReferralFormContext> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val params = buildList {
            if (!participantId.isNullOrBlank()) add("participantId=${encodeQuery(participantId.trim())}")
            if (!followUpId.isNullOrBlank()) add("followUpId=${encodeQuery(followUpId.trim())}")
            if (!visitId.isNullOrBlank()) add("visitId=${encodeQuery(visitId.trim())}")
            if (!sourceExaminationId.isNullOrBlank()) add("sourceExaminationId=${encodeQuery(sourceExaminationId.trim())}")
            if (!sourceServiceId.isNullOrBlank()) add("sourceServiceId=${encodeQuery(sourceServiceId.trim())}")
        }
        val suffix = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        val resp = executeGet(deviceCreds, "/referrals/form-context$suffix", userSession.sessionToken)
            ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat konteks formulir rujukan.")
        }
        val obj = json.optJSONObject("formContext")
            ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons formContext tidak lengkap.")
        FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromReferralFormContextJson(obj))
    }

    suspend fun listReferrals(
        status: String? = null,
        participantId: String? = null,
        searchQuery: String = "",
    ): FollowUpRemoteOutcome<List<ReferralRecordSummary>> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val params = buildList {
            if (!status.isNullOrBlank()) add("status=${encodeQuery(status.trim())}")
            if (!participantId.isNullOrBlank()) add("participantId=${encodeQuery(participantId.trim())}")
            if (searchQuery.isNotBlank()) add("search=${encodeQuery(searchQuery.trim())}")
        }
        val suffix = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        val resp = executeGet(deviceCreds, "/referrals$suffix", userSession.sessionToken)
            ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat daftar rujukan.")
        }
        val arr = json.optJSONArray("referrals") ?: JSONArray()
        FollowUpRemoteOutcome.Success(
            List(arr.length()) { FollowUpJsonCodec.fromReferralRecordJson(arr.getJSONObject(it)) },
        )
    }

    suspend fun createReferral(payload: ReferralCreatePayload): FollowUpRemoteOutcome<ReferralRecordSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executePost(
                deviceCreds,
                "/referrals",
                FollowUpJsonCodec.toReferralCreatePayloadJson(payload).toString(),
                userSession.sessionToken,
            ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal mencatat rujukan peserta.")
            }
            val obj = json.optJSONObject("record")
                ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons rujukan tidak lengkap.")
            FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromReferralRecordJson(obj))
        }

    suspend fun getReferralDetail(referralId: String): FollowUpRemoteOutcome<ReferralRecordSummary> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(deviceCreds, "/referrals/${encodeSegment(referralId)}", userSession.sessionToken)
                ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext mapHttpError(resp.statusCode, json, "Gagal memuat detail rujukan.")
            }
            val obj = json.optJSONObject("record")
                ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons rujukan tidak lengkap.")
            FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromReferralRecordJson(obj))
        }

    suspend fun approveReferral(
        referralId: String,
        payload: ReferralApprovePayload,
    ): FollowUpRemoteOutcome<ReferralRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePost(
            deviceCreds,
            "/referrals/${encodeSegment(referralId)}/approve",
            FollowUpJsonCodec.toReferralApprovePayloadJson(payload).toString(),
            userSession.sessionToken,
        ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal mengesahkan rujukan.")
        }
        val obj = json.optJSONObject("record")
            ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons pengesahan rujukan tidak lengkap.")
        FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromReferralRecordJson(obj))
    }

    suspend fun updateReferralStatus(
        referralId: String,
        payload: ReferralStatusUpdatePayload,
    ): FollowUpRemoteOutcome<ReferralRecordSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext FollowUpRemoteOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val resp = executePost(
            deviceCreds,
            "/referrals/${encodeSegment(referralId)}/status",
            FollowUpJsonCodec.toReferralStatusUpdatePayloadJson(payload).toString(),
            userSession.sessionToken,
        ) ?: return@withContext FollowUpRemoteOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext mapHttpError(resp.statusCode, json, "Gagal memperbarui status rujukan.")
        }
        val obj = json.optJSONObject("record")
            ?: return@withContext FollowUpRemoteOutcome.Error(500, "INVALID_RESPONSE", "Respons rujukan tidak lengkap.")
        FollowUpRemoteOutcome.Success(FollowUpJsonCodec.fromReferralRecordJson(obj))
    }

    private fun buildFilterQuerySuffix(filter: FollowUpFilterQuery): String {
        val params = buildList {
            if (filter.searchQuery.isNotBlank()) add("search=${encodeQuery(filter.searchQuery.trim())}")
            if (!filter.status.isNullOrBlank()) add("status=${encodeQuery(filter.status.trim())}")
            if (!filter.priority.isNullOrBlank()) add("priority=${encodeQuery(filter.priority.trim())}")
            if (!filter.categoryCode.isNullOrBlank()) add("categoryCode=${encodeQuery(filter.categoryCode.trim())}")
            if (!filter.assignedToUserId.isNullOrBlank()) add("assignedToUserId=${encodeQuery(filter.assignedToUserId.trim())}")
            if (!filter.fromDate.isNullOrBlank()) add("fromDate=${encodeQuery(filter.fromDate.trim())}")
            if (!filter.toDate.isNullOrBlank()) add("toDate=${encodeQuery(filter.toDate.trim())}")
            if (filter.onlyOverdue) add("onlyOverdue=true")
            if (filter.onlyUnassigned) add("onlyUnassigned=true")
        }
        return if (params.isEmpty()) "" else "?${params.joinToString("&")}"
    }

    private fun mapHttpError(
        statusCode: Int,
        json: JSONObject?,
        fallback: String,
    ): FollowUpRemoteOutcome.Error {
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
        return FollowUpRemoteOutcome.Error(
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
