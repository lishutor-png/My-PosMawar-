package com.example.core.auth

import android.content.Context
import com.example.core.hostserver.HostServerConstants
import com.example.core.pairing.ClientCredentialRecord
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.core.pairing.PinnedHttpResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class RemoteUserSummary(
    val userId: String,
    val username: String,
    val fullName: String,
    val nickname: String?,
    val phoneNumber: String?,
    val roleCode: String,
    val roleDisplayName: String,
    val hierarchyLevel: Int,
    val isActive: Boolean,
    val effectivePermissions: Set<String>,
    val activeSessionCount: Int,
    val lastActiveAt: Long?,
)

data class RemoteRoleSummary(
    val roleCode: String,
    val displayName: String,
    val description: String,
    val isSystemRole: Boolean,
    val hierarchyLevel: Int,
    val permissionCodes: Set<String>,
    val assignedUserCount: Int,
)

data class RemoteUserAuditLogItem(
    val auditId: String,
    val tableName: String,
    val recordId: String,
    val action: String,
    val actorUserId: String?,
    val actorDeviceId: String?,
    val summary: String,
    val createdAt: Long,
)

sealed class RemoteCallOutcome<out T> {
    data class Success<T>(val data: T) : RemoteCallOutcome<T>()
    data class Error(
        val httpStatusCode: Int,
        val errorCode: String,
        val message: String,
    ) : RemoteCallOutcome<Nothing>()
}

/**
 * Repositori sisi Client untuk login pengguna/kader, sinkronisasi hak akses terbaru dari Host,
 * dan akses endpoint manajemen pengguna/peran/audit melalui HTTPS ter-pinning dengan header ganda:
 * - `Authorization: Bearer <deviceAccessToken>` (autentikasi perangkat Client)
 * - `X-User-Session-Token: <userSessionToken>` (autentikasi pengguna/kader aktif)
 */
class ClientUserAuthRepository(
    private val credentialStore: ClientSecureCredentialStore,
    private val sessionStore: ClientUserSessionStore,
) {
    constructor(context: Context) : this(
        credentialStore = ClientSecureCredentialStore(context),
        sessionStore = ClientUserSessionStore(context),
    )

    fun loadStoredSession(): ActiveUserSessionSnapshot? = sessionStore.load()

    fun hasDevicePairing(): Boolean = credentialStore.load() != null

    suspend fun login(username: String, pin: String): RemoteCallOutcome<ActiveUserSessionSnapshot> =
        withContext(Dispatchers.IO) {
            val deviceCreds = credentialStore.load()
                ?: return@withContext RemoteCallOutcome.Error(
                    httpStatusCode = 401,
                    errorCode = "DEVICE_NOT_PAIRED",
                    message = "Perangkat Client belum dipairing dengan Host. Hubungkan ke Host terlebih dahulu.",
                )

            val body = JSONObject().apply {
                put("username", username.trim().lowercase())
                put("pin", pin)
            }.toString()

            val resp = executePost(deviceCreds, "/user-auth/login", body, userToken = null)
                ?: return@withContext RemoteCallOutcome.Error(
                    httpStatusCode = 0,
                    errorCode = "NETWORK_ERROR",
                    message = "Gagal menghubungi server HTTPS Host untuk login.",
                )

            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext RemoteCallOutcome.Error(
                    httpStatusCode = resp.statusCode,
                    errorCode = json?.optString("error", "LOGIN_FAILED") ?: "LOGIN_FAILED",
                    message = json?.optString("message", "Login gagal (${resp.statusCode}).") ?: "Login gagal.",
                )
            }

            val snapshot = parseSessionSnapshot(json, fallbackToken = json.getString("sessionToken"))
            sessionStore.save(snapshot)
            RemoteCallOutcome.Success(snapshot)
        }

    suspend fun refreshSessionFromHost(): RemoteCallOutcome<ActiveUserSessionSnapshot> =
        withContext(Dispatchers.IO) {
            val deviceCreds = credentialStore.load()
                ?: return@withContext RemoteCallOutcome.Error(
                    401,
                    "DEVICE_NOT_PAIRED",
                    "Perangkat belum dipairing.",
                )
            val currentSession = sessionStore.load()
                ?: return@withContext RemoteCallOutcome.Error(
                    401,
                    "MISSING_USER_SESSION",
                    "Belum ada pengguna yang login di perangkat ini.",
                )

            val resp = executeGet(deviceCreds, "/user-auth/me", userToken = currentSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(
                    0,
                    "NETWORK_ERROR",
                    "Host tidak terjangkau di jaringan lokal.",
                )

            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                val errCode = json?.optString("error", "SESSION_INVALID") ?: "SESSION_INVALID"
                val errMsg = json?.optString("message", "Sesi login tidak lagi valid.") ?: "Sesi login berakhir."
                if (resp.statusCode == 401 || resp.statusCode == 403) {
                    sessionStore.clear()
                }
                return@withContext RemoteCallOutcome.Error(resp.statusCode, errCode, errMsg)
            }

            val updated = parseSessionSnapshot(json, fallbackToken = currentSession.sessionToken)
            sessionStore.save(updated)
            RemoteCallOutcome.Success(updated)
        }

    suspend fun logout(): Boolean = withContext(Dispatchers.IO) {
        val deviceCreds = credentialStore.load()
        val currentSession = sessionStore.load()
        if (deviceCreds != null && currentSession != null) {
            runCatching {
                executePost(
                    deviceCreds = deviceCreds,
                    path = "/user-auth/logout",
                    jsonBody = "{}",
                    userToken = currentSession.sessionToken,
                )
            }
        }
        // Hanya membersihkan sesi pengguna; kredensial pairing perangkat tetap terjaga!
        sessionStore.clear()
        true
    }

    suspend fun changeOwnPin(currentPin: String, newPin: String): RemoteCallOutcome<String> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & pengguna diperlukan.")
            val body = JSONObject().apply {
                put("currentPin", currentPin)
                put("newPin", newPin)
            }.toString()
            val resp = executePost(deviceCreds, "/user-auth/change-pin", body, userSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi Host.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext RemoteCallOutcome.Error(
                    resp.statusCode,
                    json?.optString("error", "CHANGE_PIN_FAILED") ?: "CHANGE_PIN_FAILED",
                    json?.optString("message", "Gagal mengganti PIN.") ?: "Gagal mengganti PIN.",
                )
            }
            RemoteCallOutcome.Success(json.optString("message", "PIN berhasil diperbarui."))
        }

    suspend fun changeOwnPassword(
        currentPassword: String,
        newPassword: String,
    ): RemoteCallOutcome<String> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & pengguna diperlukan.")
        val body = JSONObject().apply {
            put("currentPassword", currentPassword)
            put("newPassword", newPassword)
        }.toString()
        val resp = executePost(deviceCreds, "/user-auth/change-password", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext RemoteCallOutcome.Error(
                resp.statusCode,
                json?.optString("error", "CHANGE_PASSWORD_FAILED") ?: "CHANGE_PASSWORD_FAILED",
                json?.optString("message", "Gagal memperbarui password.") ?: "Gagal memperbarui password.",
            )
        }
        RemoteCallOutcome.Success(json.optString("message", "Password berhasil diperbarui."))
    }

    suspend fun changeOwnUsername(
        currentPassword: String,
        newUsername: String,
    ): RemoteCallOutcome<String> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login perangkat & pengguna diperlukan.")
        val body = JSONObject().apply {
            put("currentPassword", currentPassword)
            put("newUsername", newUsername)
        }.toString()
        val resp = executePost(deviceCreds, "/user-auth/change-username", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Gagal menghubungi Host.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext RemoteCallOutcome.Error(
                resp.statusCode,
                json?.optString("error", "CHANGE_USERNAME_FAILED") ?: "CHANGE_USERNAME_FAILED",
                json?.optString("message", "Gagal memperbarui username.") ?: "Gagal memperbarui username.",
            )
        }
        val updatedUsername = json.optString("username", newUsername.trim().lowercase())
        val updatedSession = userSession.copy(username = updatedUsername)
        sessionStore.save(updatedSession)
        RemoteCallOutcome.Success(updatedUsername)
    }

    suspend fun fetchAllowedKaderRoles(): RemoteCallOutcome<List<AllowedKaderRoleOption>> =
        withContext(Dispatchers.IO) {
            val deviceCreds = credentialStore.load()
                ?: return@withContext RemoteCallOutcome.Error(
                    httpStatusCode = 401,
                    errorCode = "DEVICE_NOT_PAIRED",
                    message = "Perangkat Client belum terhubung (pairing) ke Host.",
                )
            val resp = executeGet(deviceCreds, "/user-auth/kader-roles", userToken = null)
                ?: return@withContext RemoteCallOutcome.Error(
                    httpStatusCode = 0,
                    errorCode = "NETWORK_ERROR",
                    message = "Host belum terjangkau di jaringan lokal. Pastikan HP Host aktif.",
                )
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                if (resp.statusCode == 401 || resp.statusCode == 403) {
                    sessionStore.clear()
                }
                return@withContext RemoteCallOutcome.Error(
                    httpStatusCode = resp.statusCode,
                    errorCode = json?.optString("error", "KADER_ROLES_DENIED") ?: "KADER_ROLES_DENIED",
                    message = json?.optString("message", "Perangkat tidak memiliki akses peran kader di Host.")
                        ?: "Perangkat tidak memiliki akses peran kader.",
                )
            }
            val arr = json.optJSONArray("roles") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        AllowedKaderRoleOption(
                            moduleKey = obj.optString("moduleKey"),
                            title = obj.optString("title"),
                            subtitle = obj.optString("subtitle"),
                            roleCode = obj.optString("roleCode"),
                            roleDisplayName = obj.optString("roleDisplayName"),
                        ),
                    )
                }
            }
            RemoteCallOutcome.Success(list)
        }

    suspend fun openKaderRoleSession(moduleKey: String): RemoteCallOutcome<ActiveUserSessionSnapshot> =
        withContext(Dispatchers.IO) {
            val deviceCreds = credentialStore.load()
                ?: return@withContext RemoteCallOutcome.Error(
                    httpStatusCode = 401,
                    errorCode = "DEVICE_NOT_PAIRED",
                    message = "Perangkat Client belum dipairing dengan Host.",
                )
            val body = JSONObject().apply {
                put("moduleKey", moduleKey.trim().uppercase())
            }.toString()
            val resp = executePost(deviceCreds, "/user-auth/kader-session", body, userToken = null)
                ?: return@withContext RemoteCallOutcome.Error(
                    httpStatusCode = 0,
                    errorCode = "NETWORK_ERROR",
                    message = "Gagal menghubungi Host untuk membuka peran bertugas.",
                )
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext RemoteCallOutcome.Error(
                    httpStatusCode = resp.statusCode,
                    errorCode = json?.optString("error", "KADER_SESSION_DENIED") ?: "KADER_SESSION_DENIED",
                    message = json?.optString("message", "Peran ini tidak diizinkan oleh Host.")
                        ?: "Peran ini tidak diizinkan oleh Host.",
                )
            }
            val snapshot = parseSessionSnapshot(json, fallbackToken = json.getString("sessionToken"))
            sessionStore.save(snapshot)
            RemoteCallOutcome.Success(snapshot)
        }

    suspend fun fetchUsers(): RemoteCallOutcome<List<RemoteUserSummary>> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(deviceCreds, "/users", userSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext RemoteCallOutcome.Error(
                    resp.statusCode,
                    json?.optString("error", "PERMISSION_DENIED") ?: "ERROR",
                    json?.optString("message", "Gagal memuat daftar pengguna.") ?: "Gagal memuat pengguna.",
                )
            }
            val arr = json.optJSONArray("users") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    val permsArr = item.optJSONArray("effectivePermissions") ?: JSONArray()
                    val perms = buildSet {
                        for (p in 0 until permsArr.length()) add(permsArr.getString(p))
                    }
                    add(
                        RemoteUserSummary(
                            userId = item.getString("userId"),
                            username = item.getString("username"),
                            fullName = item.getString("fullName"),
                            nickname = item.optNullableString("nickname"),
                            phoneNumber = item.optNullableString("phoneNumber"),
                            roleCode = item.getString("roleCode"),
                            roleDisplayName = item.getString("roleDisplayName"),
                            hierarchyLevel = item.optInt("hierarchyLevel", 40),
                            isActive = item.optBoolean("isActive", true),
                            effectivePermissions = perms,
                            activeSessionCount = item.optInt("activeSessionCount", 0),
                            lastActiveAt = if (item.isNull("lastActiveAt")) null else item.optLong("lastActiveAt"),
                        ),
                    )
                }
            }
            RemoteCallOutcome.Success(list)
        }

    suspend fun createUser(
        username: String,
        fullName: String,
        nickname: String?,
        phoneNumber: String?,
        roleCode: String,
        initialPin: String,
    ): RemoteCallOutcome<RemoteUserSummary> = withContext(Dispatchers.IO) {
        val (deviceCreds, userSession) = requireBothCredentials()
            ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
        val body = JSONObject().apply {
            put("username", username)
            put("fullName", fullName)
            put("nickname", nickname ?: JSONObject.NULL)
            put("phoneNumber", phoneNumber ?: JSONObject.NULL)
            put("roleCode", roleCode)
            put("initialPin", initialPin)
        }.toString()
        val resp = executePost(deviceCreds, "/users", body, userSession.sessionToken)
            ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
        val json = runCatching { JSONObject(resp.body) }.getOrNull()
        if (resp.statusCode !in 200..299 || json == null) {
            return@withContext RemoteCallOutcome.Error(
                resp.statusCode,
                json?.optString("error", "ERROR") ?: "ERROR",
                json?.optString("message", "Gagal membuat akun pengguna.") ?: "Gagal membuat akun.",
            )
        }
        val item = json.getJSONObject("user")
        val permsArr = item.optJSONArray("effectivePermissions") ?: JSONArray()
        val perms = buildSet { for (p in 0 until permsArr.length()) add(permsArr.getString(p)) }
        RemoteCallOutcome.Success(
            RemoteUserSummary(
                userId = item.getString("userId"),
                username = item.getString("username"),
                fullName = item.getString("fullName"),
                nickname = item.optNullableString("nickname"),
                phoneNumber = item.optNullableString("phoneNumber"),
                roleCode = item.getString("roleCode"),
                roleDisplayName = item.getString("roleDisplayName"),
                hierarchyLevel = item.optInt("hierarchyLevel", 40),
                isActive = item.optBoolean("isActive", true),
                effectivePermissions = perms,
                activeSessionCount = item.optInt("activeSessionCount", 0),
                lastActiveAt = if (item.isNull("lastActiveAt")) null else item.optLong("lastActiveAt"),
            ),
        )
    }

    suspend fun resetUserPin(targetUserId: String, newPin: String): RemoteCallOutcome<String> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val body = JSONObject().apply {
                put("userId", targetUserId)
                put("newPin", newPin)
            }.toString()
            val resp = executePost(deviceCreds, "/users/reset-pin", body, userSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext RemoteCallOutcome.Error(
                    resp.statusCode,
                    json?.optString("error", "ERROR") ?: "ERROR",
                    json?.optString("message", "Gagal mereset PIN.") ?: "Gagal mereset PIN.",
                )
            }
            RemoteCallOutcome.Success(json.optString("message", "PIN berhasil direset."))
        }

    suspend fun fetchRoles(): RemoteCallOutcome<List<RemoteRoleSummary>> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(deviceCreds, "/roles", userSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext RemoteCallOutcome.Error(
                    resp.statusCode,
                    json?.optString("error", "ERROR") ?: "ERROR",
                    json?.optString("message", "Gagal memuat daftar peran.") ?: "Gagal memuat peran.",
                )
            }
            val arr = json.optJSONArray("roles") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val r = arr.getJSONObject(i)
                    val pArr = r.optJSONArray("permissionCodes") ?: JSONArray()
                    val perms = buildSet { for (p in 0 until pArr.length()) add(pArr.getString(p)) }
                    add(
                        RemoteRoleSummary(
                            roleCode = r.getString("roleCode"),
                            displayName = r.getString("displayName"),
                            description = r.optString("description", ""),
                            isSystemRole = r.optBoolean("isSystemRole", false),
                            hierarchyLevel = r.optInt("hierarchyLevel", 40),
                            permissionCodes = perms,
                            assignedUserCount = r.optInt("assignedUserCount", 0),
                        ),
                    )
                }
            }
            RemoteCallOutcome.Success(list)
        }

    suspend fun fetchUserAuditLogs(): RemoteCallOutcome<List<RemoteUserAuditLogItem>> =
        withContext(Dispatchers.IO) {
            val (deviceCreds, userSession) = requireBothCredentials()
                ?: return@withContext RemoteCallOutcome.Error(401, "AUTH_REQUIRED", "Login diperlukan.")
            val resp = executeGet(deviceCreds, "/audit/users", userSession.sessionToken)
                ?: return@withContext RemoteCallOutcome.Error(0, "NETWORK_ERROR", "Host tidak terjangkau.")
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode !in 200..299 || json == null) {
                return@withContext RemoteCallOutcome.Error(
                    resp.statusCode,
                    json?.optString("error", "ERROR") ?: "ERROR",
                    json?.optString("message", "Gagal memuat riwayat audit.") ?: "Gagal memuat audit.",
                )
            }
            val arr = json.optJSONArray("logs") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val l = arr.getJSONObject(i)
                    add(
                        RemoteUserAuditLogItem(
                            auditId = l.getString("auditId"),
                            tableName = l.getString("tableName"),
                            recordId = l.getString("recordId"),
                            action = l.getString("action"),
                            actorUserId = l.optNullableString("actorUserId"),
                            actorDeviceId = l.optNullableString("actorDeviceId"),
                            summary = l.getString("summary"),
                            createdAt = l.getLong("createdAt"),
                        ),
                    )
                }
            }
            RemoteCallOutcome.Success(list)
        }

    private fun requireBothCredentials(): Pair<ClientCredentialRecord, ActiveUserSessionSnapshot>? {
        val creds = credentialStore.load() ?: return null
        val session = sessionStore.load() ?: return null
        return creds to session
    }

    private fun executeGet(
        deviceCreds: ClientCredentialRecord,
        path: String,
        userToken: String?,
    ): PinnedHttpResponse? {
        return runCatching {
            val client = PinnedHttpsClientFactory.buildPinnedClient(deviceCreds.pinnedCertFingerprintSha256)
            val headers = buildMap {
                put("Authorization", "Bearer ${deviceCreds.accessToken}")
                if (!userToken.isNullOrBlank()) {
                    put(UserAuthAccountManager.HEADER_USER_SESSION_TOKEN, userToken)
                }
            }
            PinnedHttpsClientFactory.executeGet(
                client = client,
                url = "${HostServerConstants.PROTOCOL_SCHEME}://${deviceCreds.hostIp}:${deviceCreds.hostPort}${HostServerConstants.API_BASE_PATH}$path",
                headers = headers,
            )
        }.getOrNull()
    }

    private fun executePost(
        deviceCreds: ClientCredentialRecord,
        path: String,
        jsonBody: String,
        userToken: String?,
    ): PinnedHttpResponse? {
        return runCatching {
            val client = PinnedHttpsClientFactory.buildPinnedClient(deviceCreds.pinnedCertFingerprintSha256)
            val headers = buildMap {
                put("Authorization", "Bearer ${deviceCreds.accessToken}")
                if (!userToken.isNullOrBlank()) {
                    put(UserAuthAccountManager.HEADER_USER_SESSION_TOKEN, userToken)
                }
            }
            PinnedHttpsClientFactory.executePostJson(
                client = client,
                url = "${HostServerConstants.PROTOCOL_SCHEME}://${deviceCreds.hostIp}:${deviceCreds.hostPort}${HostServerConstants.API_BASE_PATH}$path",
                jsonBody = jsonBody,
                headers = headers,
            )
        }.getOrNull()
    }

    private fun parseSessionSnapshot(json: JSONObject, fallbackToken: String): ActiveUserSessionSnapshot {
        val permsArr = json.optJSONArray("effectivePermissions") ?: JSONArray()
        val perms = buildSet {
            for (i in 0 until permsArr.length()) {
                add(permsArr.getString(i))
            }
        }
        return ActiveUserSessionSnapshot(
            sessionToken = json.optString("sessionToken").ifBlank { fallbackToken },
            sessionId = json.getString("sessionId"),
            userId = json.getString("userId"),
            username = json.getString("username"),
            fullName = json.getString("fullName"),
            nickname = json.optNullableString("nickname"),
            phoneNumber = json.optNullableString("phoneNumber"),
            roleCode = json.getString("roleCode"),
            roleDisplayName = json.getString("roleDisplayName"),
            hierarchyLevel = json.optInt("hierarchyLevel", 40),
            effectivePermissions = perms,
            boundDeviceId = json.getString("boundDeviceId"),
            authChannel = json.optString("authChannel", UserAuthAccountManager.AUTH_CHANNEL_CLIENT_HTTPS),
            issuedAtEpochMs = json.getLong("issuedAtEpochMs"),
            lastActivityAtEpochMs = json.getLong("lastActivityAtEpochMs"),
            idleTimeoutMs = json.getLong("idleTimeoutMs"),
            expiresAtEpochMs = json.getLong("expiresAtEpochMs"),
            mustChangePassword = json.optBoolean("mustChangePassword", false),
        )
    }

    companion object {
        private fun JSONObject.optNullableString(key: String): String? {
            return if (!has(key) || isNull(key)) null else optString(key)
        }
    }
}
