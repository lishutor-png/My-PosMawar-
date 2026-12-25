package com.example.core.participant

import android.content.Context
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.RemoteCallOutcome
import com.example.core.auth.UserAuthAccountManager
import com.example.core.hostserver.HostServerConstants
import com.example.core.model.ParticipantCategory
import com.example.core.pairing.ClientCredentialRecord
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.PinnedHttpResponse
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Repositori sisi Client untuk mendaftarkan keluarga & peserta langsung ke Host HTTPS ter-pinning.
 * Seluruh data tersimpan otoritatif di database Host sehingga langsung terlihat Ketua Posyandu.
 */
class ClientParticipantRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val sessionStore: ClientUserSessionStore,
) {
    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        sessionStore = ClientUserSessionStore(context),
    )

    suspend fun createFamily(
        headOfFamilyName: String,
        address: String,
        familyCardNumber: String?,
        rt: String?,
        rw: String,
        village: String,
    ): RemoteCallOutcome<FamilyEntity> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(
                401,
                "AUTH_REQUIRED",
                "Perangkat harus terpairing dan peran kader aktif diperlukan.",
            )
        val body = JSONObject().apply {
            put("headOfFamilyName", headOfFamilyName.trim())
            put("address", address.trim())
            put("familyCardNumber", familyCardNumber?.trim().orEmpty().ifEmpty { JSONObject.NULL })
            put("rt", rt?.trim().orEmpty().ifEmpty { JSONObject.NULL })
            put("rw", rw.trim().ifEmpty { "RW 04" })
            put("village", village.trim().ifEmpty { "Kelurahan Manyaran" })
        }.toString()
        val resp = executePost(deviceCreds, "/families", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host belum terjangkau di jaringan lokal.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext RemoteCallOutcome.Error(
                resp.statusCode,
                json?.optString("error", "FAMILY_CREATE_FAILED") ?: "FAMILY_CREATE_FAILED",
                json?.optString("message", "Gagal menyimpan keluarga ke Host.") ?: "Gagal menyimpan keluarga ke Host.",
            )
        }
        val obj = json.optJSONObject("family")
            ?: return@withContext RemoteCallOutcome.Error(500, "INVALID_RESPONSE", "Respons Host tidak lengkap.")
        RemoteCallOutcome.Success(parseFamily(obj))
    }

    suspend fun registerParticipant(
        fullName: String,
        gender: String,
        birthDate: String,
        category: ParticipantCategory,
        address: String,
        familyId: String?,
        nik: String?,
        primaryPhone: String?,
        guardianName: String?,
        guardianRelationship: String?,
        registrationNote: String?,
    ): RemoteCallOutcome<ParticipantEntity> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(
                401,
                "AUTH_REQUIRED",
                "Perangkat harus terpairing dan peran kader aktif diperlukan.",
            )
        val body = JSONObject().apply {
            put("fullName", fullName.trim())
            put("gender", gender)
            put("birthDate", birthDate)
            put("category", category.name)
            put("address", address.trim())
            put("familyId", familyId?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("nik", nik?.trim()?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("primaryPhone", primaryPhone?.trim()?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("guardianName", guardianName?.trim()?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("guardianRelationship", guardianRelationship?.trim()?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("registrationNote", registrationNote?.trim()?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
        }.toString()
        val resp = executePost(deviceCreds, "/participants", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host belum terjangkau di jaringan lokal.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext RemoteCallOutcome.Error(
                resp.statusCode,
                json?.optString("error", "PARTICIPANT_CREATE_FAILED") ?: "PARTICIPANT_CREATE_FAILED",
                json?.optString("message", "Gagal menyimpan peserta ke Host.") ?: "Gagal menyimpan peserta ke Host.",
            )
        }
        val obj = json.optJSONObject("participant")
            ?: return@withContext RemoteCallOutcome.Error(500, "INVALID_RESPONSE", "Respons Host tidak lengkap.")
        RemoteCallOutcome.Success(parseParticipant(obj))
    }

    private fun parseFamily(obj: JSONObject): FamilyEntity = FamilyEntity(
        familyId = obj.getString("familyId"),
        familyCardNumber = obj.optString("familyCardNumber").takeIf { it.isNotBlank() && it != "null" },
        headOfFamilyName = obj.optString("headOfFamilyName", ""),
        address = obj.optString("address", ""),
        rt = obj.optString("rt").takeIf { it.isNotBlank() && it != "null" },
        rw = obj.optString("rw", "RW 04"),
        village = obj.optString("village", "Kelurahan Manyaran"),
        notes = obj.optString("notes").takeIf { it.isNotBlank() && it != "null" },
        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
        version = obj.optLong("version", 1L),
    )

    private fun parseParticipant(obj: JSONObject): ParticipantEntity = ParticipantEntity(
        participantId = obj.getString("participantId"),
        participantCode = obj.optString("participantCode", ""),
        familyId = obj.optString("familyId").takeIf { it.isNotBlank() && it != "null" },
        fullName = obj.optString("fullName", ""),
        normalizedName = obj.optString("normalizedName", obj.optString("fullName", "").lowercase()),
        gender = obj.optString("gender", "L"),
        birthDate = obj.optString("birthDate", ""),
        primaryCategory = obj.optString("primaryCategory", ParticipantCategory.BALITA.name),
        address = obj.optString("address", ""),
        guardianName = obj.optString("guardianName").takeIf { it.isNotBlank() && it != "null" },
        guardianRelationship = obj.optString("guardianRelationship").takeIf { it.isNotBlank() && it != "null" },
        status = obj.optString("status", "ACTIVE"),
        registrationNote = obj.optString("registrationNote").takeIf { it.isNotBlank() && it != "null" },
        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
        version = obj.optLong("version", 1L),
    )

    private fun requireBothCredentials(): Pair<ClientCredentialRecord, ActiveUserSessionSnapshot>? {
        val deviceCreds = credentialStore.load() ?: return null
        val userSession = sessionStore.load() ?: return null
        return deviceCreds to userSession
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
}
