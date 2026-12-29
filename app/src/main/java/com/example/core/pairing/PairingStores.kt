package com.example.core.pairing

import android.content.Context
import android.util.Base64
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.backup.LocalMasterKeyProvider
import com.example.core.backup.LocalWrappedKey
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

data class HostPairingVaultData(
    val invitations: List<StoredPairingInvitation> = emptyList(),
    val devices: List<PairedClientDeviceRecord> = emptyList(),
)

/**
 * Penyimpanan terenkripsi AndroidKeyStore AES-256-GCM pada perangkat Host untuk:
 * - Hash token undangan pairing sementara (tidak pernah menyimpan token undangan plaintext)
 * - Status pairing rinci perangkat Client, hash refresh token & access token aktif
 */
class HostPairingVaultStore(
    private val storageFile: File,
    private val masterKeyProvider: LocalMasterKeyProvider = AndroidKeyStoreMasterKeyProvider(
        keyAlias = HOST_VAULT_KEY_ALIAS,
    ),
) {
    constructor(
        context: Context,
        masterKeyProvider: LocalMasterKeyProvider = AndroidKeyStoreMasterKeyProvider(
            keyAlias = HOST_VAULT_KEY_ALIAS,
        ),
    ) : this(
        storageFile = File(context.applicationContext.noBackupFilesDir, DEFAULT_FILE_NAME),
        masterKeyProvider = masterKeyProvider,
    )

    private val lock = Any()

    fun read(): HostPairingVaultData = synchronized(lock) {
        if (!storageFile.exists() || storageFile.length() == 0L) return HostPairingVaultData()
        return runCatching {
            val outer = JSONObject(storageFile.readText(StandardCharsets.UTF_8))
            val wrapped = LocalWrappedKey(
                ivBase64 = outer.getString("ivBase64"),
                wrappedKeyBase64 = outer.getString("wrappedPayloadBase64"),
            )
            val plainBytes = masterKeyProvider.decryptWithLocalMasterKey(wrapped, VAULT_AAD)
            val root = JSONObject(String(plainBytes, StandardCharsets.UTF_8))
            plainBytes.fill(0)
            decodeVaultData(root)
        }.getOrElse { HostPairingVaultData() }
    }

    fun write(data: HostPairingVaultData) = synchronized(lock) {
        val plainBytes = encodeVaultData(data).toString().toByteArray(StandardCharsets.UTF_8)
        val wrapped = masterKeyProvider.encryptWithLocalMasterKey(plainBytes, VAULT_AAD)
        plainBytes.fill(0)

        val outerJson = JSONObject().apply {
            put("version", 1)
            put("ivBase64", wrapped.ivBase64)
            put("wrappedPayloadBase64", wrapped.wrappedKeyBase64)
        }.toString()

        storageFile.parentFile?.mkdirs()
        val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
        tmp.writeText(outerJson, StandardCharsets.UTF_8)
        if (!tmp.renameTo(storageFile)) {
            storageFile.writeText(outerJson, StandardCharsets.UTF_8)
            tmp.delete()
        }
    }

    fun clear() = synchronized(lock) {
        runCatching { if (storageFile.exists()) storageFile.delete() }
    }

    private fun encodeVaultData(data: HostPairingVaultData): JSONObject {
        val invArr = JSONArray()
        data.invitations.forEach { inv ->
            invArr.put(
                JSONObject().apply {
                    put("invitationId", inv.invitationId)
                    put("inviteTokenHashSha256", inv.inviteTokenHashSha256)
                    put("hostUuid", inv.hostUuid)
                    put("createdAtEpochMs", inv.createdAtEpochMs)
                    put("expiresAtEpochMs", inv.expiresAtEpochMs)
                    put("status", inv.status.name)
                    put("consumedAtEpochMs", inv.consumedAtEpochMs ?: JSONObject.NULL)
                    put("consumedByClientDeviceId", inv.consumedByClientDeviceId ?: JSONObject.NULL)
                    put("cancelledAtEpochMs", inv.cancelledAtEpochMs ?: JSONObject.NULL)
                    put("isReusable", inv.isReusable)
                    put("usageCount", inv.usageCount)
                    put("lastUsedAtEpochMs", inv.lastUsedAtEpochMs ?: JSONObject.NULL)
                },
            )
        }

        val devArr = JSONArray()
        data.devices.forEach { d ->
            devArr.put(
                JSONObject().apply {
                    put("clientDeviceId", d.clientDeviceId)
                    put("pairingRequestId", d.pairingRequestId)
                    put("deviceName", d.deviceName)
                    put("deviceModel", d.deviceModel)
                    put("osVersion", d.osVersion)
                    put("appVersion", d.appVersion)
                    put("pairingStatus", d.pairingStatus.name)
                    put("requestedAtEpochMs", d.requestedAtEpochMs)
                    put("approvedAtEpochMs", d.approvedAtEpochMs ?: JSONObject.NULL)
                    put("pairedAtEpochMs", d.pairedAtEpochMs ?: JSONObject.NULL)
                    put("revokedAtEpochMs", d.revokedAtEpochMs ?: JSONObject.NULL)
                    put("revocationReason", d.revocationReason ?: JSONObject.NULL)
                    put("lastActivityEpochMs", d.lastActivityEpochMs)
                    put("lastKnownIp", d.lastKnownIp ?: JSONObject.NULL)
                    put("invitationId", d.invitationId)
                    put("pollSecretHashSha256", d.pollSecretHashSha256 ?: JSONObject.NULL)
                    put("credentialsClaimed", d.credentialsClaimed)
                    put("pendingAccessTokenPlain", d.pendingAccessTokenPlain ?: JSONObject.NULL)
                    put("pendingRefreshTokenPlain", d.pendingRefreshTokenPlain ?: JSONObject.NULL)
                    put("accessTokenId", d.accessTokenId ?: JSONObject.NULL)
                    put("accessTokenHashSha256", d.accessTokenHashSha256 ?: JSONObject.NULL)
                    put("accessTokenExpiresAtEpochMs", d.accessTokenExpiresAtEpochMs ?: JSONObject.NULL)
                    put("refreshTokenId", d.refreshTokenId ?: JSONObject.NULL)
                    put("refreshTokenHashSha256", d.refreshTokenHashSha256 ?: JSONObject.NULL)
                    put("refreshTokenExpiresAtEpochMs", d.refreshTokenExpiresAtEpochMs ?: JSONObject.NULL)
                    put("hostCertFingerprintSha256", d.hostCertFingerprintSha256)
                },
            )
        }

        return JSONObject().apply {
            put("invitations", invArr)
            put("devices", devArr)
        }
    }

    private fun decodeVaultData(root: JSONObject): HostPairingVaultData {
        val invitations = mutableListOf<StoredPairingInvitation>()
        val invArr = root.optJSONArray("invitations") ?: JSONArray()
        for (i in 0 until invArr.length()) {
            val obj = invArr.getJSONObject(i)
            invitations += StoredPairingInvitation(
                invitationId = obj.getString("invitationId"),
                inviteTokenHashSha256 = obj.getString("inviteTokenHashSha256"),
                hostUuid = obj.getString("hostUuid"),
                createdAtEpochMs = obj.getLong("createdAtEpochMs"),
                expiresAtEpochMs = obj.getLong("expiresAtEpochMs"),
                status = PairingInvitationStatus.valueOf(obj.getString("status")),
                consumedAtEpochMs = obj.optNullableLong("consumedAtEpochMs"),
                consumedByClientDeviceId = obj.optNullableString("consumedByClientDeviceId"),
                cancelledAtEpochMs = obj.optNullableLong("cancelledAtEpochMs"),
                isReusable = obj.optBoolean("isReusable", false),
                usageCount = obj.optInt("usageCount", 0),
                lastUsedAtEpochMs = obj.optNullableLong("lastUsedAtEpochMs"),
            )
        }

        val devices = mutableListOf<PairedClientDeviceRecord>()
        val devArr = root.optJSONArray("devices") ?: JSONArray()
        for (i in 0 until devArr.length()) {
            val obj = devArr.getJSONObject(i)
            devices += PairedClientDeviceRecord(
                clientDeviceId = obj.getString("clientDeviceId"),
                pairingRequestId = obj.getString("pairingRequestId"),
                deviceName = obj.getString("deviceName"),
                deviceModel = obj.getString("deviceModel"),
                osVersion = obj.getString("osVersion"),
                appVersion = obj.getString("appVersion"),
                pairingStatus = PairingDeviceStatus.valueOf(obj.getString("pairingStatus")),
                requestedAtEpochMs = obj.getLong("requestedAtEpochMs"),
                approvedAtEpochMs = obj.optNullableLong("approvedAtEpochMs"),
                pairedAtEpochMs = obj.optNullableLong("pairedAtEpochMs"),
                revokedAtEpochMs = obj.optNullableLong("revokedAtEpochMs"),
                revocationReason = obj.optNullableString("revocationReason"),
                lastActivityEpochMs = obj.getLong("lastActivityEpochMs"),
                lastKnownIp = obj.optNullableString("lastKnownIp"),
                invitationId = obj.getString("invitationId"),
                pollSecretHashSha256 = obj.optNullableString("pollSecretHashSha256"),
                credentialsClaimed = obj.optBoolean("credentialsClaimed", false),
                pendingAccessTokenPlain = obj.optNullableString("pendingAccessTokenPlain"),
                pendingRefreshTokenPlain = obj.optNullableString("pendingRefreshTokenPlain"),
                accessTokenId = obj.optNullableString("accessTokenId"),
                accessTokenHashSha256 = obj.optNullableString("accessTokenHashSha256"),
                accessTokenExpiresAtEpochMs = obj.optNullableLong("accessTokenExpiresAtEpochMs"),
                refreshTokenId = obj.optNullableString("refreshTokenId"),
                refreshTokenHashSha256 = obj.optNullableString("refreshTokenHashSha256"),
                refreshTokenExpiresAtEpochMs = obj.optNullableLong("refreshTokenExpiresAtEpochMs"),
                hostCertFingerprintSha256 = obj.getString("hostCertFingerprintSha256"),
            )
        }

        return HostPairingVaultData(invitations = invitations, devices = devices)
    }

    companion object {
        private const val HOST_VAULT_KEY_ALIAS = "posmawar_host_pairing_vault_key_v1"
        private const val DEFAULT_FILE_NAME = "posmawar_host_pairing_vault_v1.json"
        private val VAULT_AAD = "POSMAWAR_HOST_PAIRING_VAULT_V1".toByteArray(StandardCharsets.UTF_8)
    }
}

/**
 * Penyimpanan kredensial Client terenkripsi AndroidKeyStore AES-256-GCM.
 * Menyimpan `clientDeviceId`, access token, refresh token, dan pin fingerprint sertifikat Host.
 */
class ClientSecureCredentialStore(
    private val storageFile: File,
    private val masterKeyProvider: LocalMasterKeyProvider = AndroidKeyStoreMasterKeyProvider(
        keyAlias = CLIENT_VAULT_KEY_ALIAS,
    ),
) {
    constructor(
        context: Context,
        masterKeyProvider: LocalMasterKeyProvider = AndroidKeyStoreMasterKeyProvider(
            keyAlias = CLIENT_VAULT_KEY_ALIAS,
        ),
    ) : this(
        storageFile = File(context.applicationContext.noBackupFilesDir, DEFAULT_FILE_NAME),
        masterKeyProvider = masterKeyProvider,
    )

    private val lock = Any()

    fun save(record: ClientCredentialRecord) = synchronized(lock) {
        val plain = JSONObject().apply {
            put("clientDeviceId", record.clientDeviceId)
            put("hostUuid", record.hostUuid)
            put("hostName", record.hostName)
            put("hostIp", record.hostIp)
            put("hostPort", record.hostPort)
            put("pinnedCertFingerprintSha256", record.pinnedCertFingerprintSha256)
            put("accessToken", record.accessToken)
            put("accessTokenExpiresAtEpochMs", record.accessTokenExpiresAtEpochMs)
            put("refreshToken", record.refreshToken)
            put("refreshTokenExpiresAtEpochMs", record.refreshTokenExpiresAtEpochMs)
            put("pairingStatus", record.pairingStatus.name)
            put("pairedAtEpochMs", record.pairedAtEpochMs)
            put("lastVerifiedAtEpochMs", record.lastVerifiedAtEpochMs)
        }.toString().toByteArray(StandardCharsets.UTF_8)

        val wrapped = masterKeyProvider.encryptWithLocalMasterKey(plain, CLIENT_AAD)
        plain.fill(0)

        val outerJson = JSONObject().apply {
            put("version", 1)
            put("ivBase64", wrapped.ivBase64)
            put("wrappedPayloadBase64", wrapped.wrappedKeyBase64)
        }.toString()

        storageFile.parentFile?.mkdirs()
        val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
        tmp.writeText(outerJson, StandardCharsets.UTF_8)
        if (!tmp.renameTo(storageFile)) {
            storageFile.writeText(outerJson, StandardCharsets.UTF_8)
            tmp.delete()
        }
    }

    fun load(): ClientCredentialRecord? = synchronized(lock) {
        if (!storageFile.exists() || storageFile.length() == 0L) return null
        return runCatching {
            val outer = JSONObject(storageFile.readText(StandardCharsets.UTF_8))
            val wrapped = LocalWrappedKey(
                ivBase64 = outer.getString("ivBase64"),
                wrappedKeyBase64 = outer.getString("wrappedPayloadBase64"),
            )
            val plain = masterKeyProvider.decryptWithLocalMasterKey(wrapped, CLIENT_AAD)
            val obj = JSONObject(String(plain, StandardCharsets.UTF_8))
            plain.fill(0)
            ClientCredentialRecord(
                clientDeviceId = obj.getString("clientDeviceId"),
                hostUuid = obj.getString("hostUuid"),
                hostName = obj.getString("hostName"),
                hostIp = obj.getString("hostIp"),
                hostPort = obj.getInt("hostPort"),
                pinnedCertFingerprintSha256 = obj.getString("pinnedCertFingerprintSha256"),
                accessToken = obj.getString("accessToken"),
                accessTokenExpiresAtEpochMs = obj.getLong("accessTokenExpiresAtEpochMs"),
                refreshToken = obj.getString("refreshToken"),
                refreshTokenExpiresAtEpochMs = obj.getLong("refreshTokenExpiresAtEpochMs"),
                pairingStatus = PairingDeviceStatus.valueOf(obj.getString("pairingStatus")),
                pairedAtEpochMs = obj.getLong("pairedAtEpochMs"),
                lastVerifiedAtEpochMs = obj.getLong("lastVerifiedAtEpochMs"),
            )
        }.getOrNull()
    }

    fun clear() = synchronized(lock) {
        runCatching { if (storageFile.exists()) storageFile.delete() }
    }

    companion object {
        private const val CLIENT_VAULT_KEY_ALIAS = "posmawar_client_credential_key_v1"
        private const val DEFAULT_FILE_NAME = "posmawar_client_credentials_v1.json"
        private val CLIENT_AAD = "POSMAWAR_CLIENT_CRED_V1".toByteArray(StandardCharsets.UTF_8)
    }
}

private fun JSONObject.optNullableLong(key: String): Long? {
    return if (!has(key) || isNull(key)) null else optLong(key)
}

private fun JSONObject.optNullableString(key: String): String? {
    return if (!has(key) || isNull(key)) null else optString(key)
}
