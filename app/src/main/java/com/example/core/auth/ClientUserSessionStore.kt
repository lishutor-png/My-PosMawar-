package com.example.core.auth

import android.content.Context
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.backup.LocalMasterKeyProvider
import com.example.core.backup.LocalWrappedKey
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Sesi pengguna/kader aktif yang tersimpan lokal secara terenkripsi AES-256-GCM.
 * Dipisahkan total dari kredensial pairing perangkat (`ClientSecureCredentialStore`),
 * sehingga logout pengguna tidak pernah memutus pairing perangkat Client dengan Host.
 */
data class ActiveUserSessionSnapshot(
    val sessionToken: String,
    val sessionId: String,
    val userId: String,
    val username: String,
    val fullName: String,
    val nickname: String?,
    val phoneNumber: String?,
    val roleCode: String,
    val roleDisplayName: String,
    val hierarchyLevel: Int,
    val effectivePermissions: Set<String>,
    val boundDeviceId: String,
    val authChannel: String,
    val issuedAtEpochMs: Long,
    val lastActivityAtEpochMs: Long,
    val idleTimeoutMs: Long,
    val expiresAtEpochMs: Long,
    val mustChangePassword: Boolean = false,
) {
    val displayLabel: String
        get() = nickname?.takeIf { it.isNotBlank() } ?: fullName

    fun hasPermission(permission: PosMawarPermission): Boolean {
        return effectivePermissions.contains(permission.code)
    }

    fun hasPermission(code: String): Boolean {
        return effectivePermissions.contains(code)
    }
}

class ClientUserSessionStore(
    private val storageFile: File,
    private val masterKeyProvider: LocalMasterKeyProvider = AndroidKeyStoreMasterKeyProvider(
        keyAlias = USER_SESSION_KEY_ALIAS,
    ),
) {
    constructor(
        context: Context,
        masterKeyProvider: LocalMasterKeyProvider = AndroidKeyStoreMasterKeyProvider(
            keyAlias = USER_SESSION_KEY_ALIAS,
        ),
    ) : this(
        storageFile = File(context.applicationContext.noBackupFilesDir, DEFAULT_FILE_NAME),
        masterKeyProvider = masterKeyProvider,
    )

    private val lock = Any()

    fun save(session: ActiveUserSessionSnapshot) = synchronized(lock) {
        val permArr = JSONArray().apply {
            session.effectivePermissions.sorted().forEach { put(it) }
        }
        val plain = JSONObject().apply {
            put("sessionToken", session.sessionToken)
            put("sessionId", session.sessionId)
            put("userId", session.userId)
            put("username", session.username)
            put("fullName", session.fullName)
            put("nickname", session.nickname ?: JSONObject.NULL)
            put("phoneNumber", session.phoneNumber ?: JSONObject.NULL)
            put("roleCode", session.roleCode)
            put("roleDisplayName", session.roleDisplayName)
            put("hierarchyLevel", session.hierarchyLevel)
            put("effectivePermissions", permArr)
            put("boundDeviceId", session.boundDeviceId)
            put("authChannel", session.authChannel)
            put("issuedAtEpochMs", session.issuedAtEpochMs)
            put("lastActivityAtEpochMs", session.lastActivityAtEpochMs)
            put("idleTimeoutMs", session.idleTimeoutMs)
            put("expiresAtEpochMs", session.expiresAtEpochMs)
            put("mustChangePassword", session.mustChangePassword)
        }.toString().toByteArray(StandardCharsets.UTF_8)

        val wrapped = masterKeyProvider.encryptWithLocalMasterKey(plain, SESSION_AAD)
        plain.fill(0)

        val outer = JSONObject().apply {
            put("version", 1)
            put("ivBase64", wrapped.ivBase64)
            put("wrappedPayloadBase64", wrapped.wrappedKeyBase64)
        }.toString()

        storageFile.parentFile?.mkdirs()
        val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
        tmp.writeText(outer, StandardCharsets.UTF_8)
        if (!tmp.renameTo(storageFile)) {
            storageFile.writeText(outer, StandardCharsets.UTF_8)
            tmp.delete()
        }
    }

    fun load(): ActiveUserSessionSnapshot? = synchronized(lock) {
        if (!storageFile.exists() || storageFile.length() == 0L) return null
        return runCatching {
            val outer = JSONObject(storageFile.readText(StandardCharsets.UTF_8))
            val wrapped = LocalWrappedKey(
                ivBase64 = outer.getString("ivBase64"),
                wrappedKeyBase64 = outer.getString("wrappedPayloadBase64"),
            )
            val plain = masterKeyProvider.decryptWithLocalMasterKey(wrapped, SESSION_AAD)
            val obj = JSONObject(String(plain, StandardCharsets.UTF_8))
            plain.fill(0)

            val permsArr = obj.optJSONArray("effectivePermissions") ?: JSONArray()
            val perms = buildSet {
                for (i in 0 until permsArr.length()) {
                    add(permsArr.getString(i))
                }
            }

            ActiveUserSessionSnapshot(
                sessionToken = obj.getString("sessionToken"),
                sessionId = obj.getString("sessionId"),
                userId = obj.getString("userId"),
                username = obj.getString("username"),
                fullName = obj.getString("fullName"),
                nickname = obj.optNullableString("nickname"),
                phoneNumber = obj.optNullableString("phoneNumber"),
                roleCode = obj.getString("roleCode"),
                roleDisplayName = obj.getString("roleDisplayName"),
                hierarchyLevel = obj.optInt("hierarchyLevel", 40),
                effectivePermissions = perms,
                boundDeviceId = obj.getString("boundDeviceId"),
                authChannel = obj.getString("authChannel"),
                issuedAtEpochMs = obj.getLong("issuedAtEpochMs"),
                lastActivityAtEpochMs = obj.getLong("lastActivityAtEpochMs"),
                idleTimeoutMs = obj.getLong("idleTimeoutMs"),
                expiresAtEpochMs = obj.getLong("expiresAtEpochMs"),
                mustChangePassword = obj.optBoolean("mustChangePassword", false),
            )
        }.getOrNull()
    }

    fun clear() = synchronized(lock) {
        runCatching { if (storageFile.exists()) storageFile.delete() }
    }

    companion object {
        private const val USER_SESSION_KEY_ALIAS = "posmawar_user_session_key_v1"
        private const val DEFAULT_FILE_NAME = "posmawar_active_user_session_v1.json"
        private val SESSION_AAD = "POSMAWAR_ACTIVE_USER_SESSION_V1".toByteArray(StandardCharsets.UTF_8)

        private fun JSONObject.optNullableString(key: String): String? {
            return if (!has(key) || isNull(key)) null else optString(key)
        }
    }
}
