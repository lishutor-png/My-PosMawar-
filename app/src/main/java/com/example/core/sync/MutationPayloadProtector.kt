package com.example.core.sync

import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.backup.LocalMasterKeyProvider
import com.example.core.backup.LocalWrappedKey
import com.example.data.local.client.entity.ClientPendingMutationEntity
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets

/**
 * Pensteril log teknis agar data sensitif (NIK, token autentikasi, PIN, serta data klinis)
 * tidak pernah bocor ke `client_sync_logs`, pesan error UI, atau logcat.
 */
object SafeSyncLogSanitizer {

    private val FORBIDDEN_TOKEN_KEYS = setOf(
        "accesstoken",
        "access_token",
        "refreshtoken",
        "refresh_token",
        "sessiontoken",
        "session_token",
        "usertoken",
        "user_token",
        "authtoken",
        "auth_token",
        "authorization",
        "bearer",
        "pin",
        "pinhash",
        "pin_hash",
        "password",
        "secret",
        "pollsecret",
        "poll_secret",
    )

    private val SENSITIVE_DISPLAY_KEYS = FORBIDDEN_TOKEN_KEYS + setOf(
        "nik",
        "familycardnumber",
        "family_card_number",
        "kk",
        "phone",
        "phonenumber",
        "phone_number",
        "keluhan",
        "complaint",
        "diagnosis",
        "clinicalnote",
        "clinical_note",
        "examinationnote",
        "weightkg",
        "heightcm",
        "bloodglucose",
        "bpsystolic",
        "bpdiastolic",
        "lilacm",
        "valuenumeric",
        "value_numeric",
        "valuetext",
        "value_text",
        "clinicalfinding",
        "clinical_finding",
        "professionalassessment",
        "professional_assessment",
        "summarynote",
        "summary_note",
        "completionresult",
        "completion_result",
        "referralreason",
        "referral_reason",
        "niknormalized",
        "nik_normalized",
    )

    private val DIGIT_16_REGEX = Regex("\\b\\d{16}\\b")
    private val BEARER_REGEX = Regex("(?i)bearer\\s+[a-z0-9._\\-]{8,}")
    private val KEY_VALUE_SECRET_REGEX = Regex("(?i)(token|pin|password|nik|secret)\\s*[:=]\\s*[^\\s,;\"'}]+")

    fun sanitizeMessage(raw: String?): String {
        if (raw.isNullOrBlank()) return "-"
        var clean = raw.trim()
        clean = DIGIT_16_REGEX.replace(clean, "[NIK_TERLINDUNG]")
        clean = BEARER_REGEX.replace(clean, "Bearer [TOKEN_TERLINDUNG]")
        clean = KEY_VALUE_SECRET_REGEX.replace(clean) { match ->
            val key = match.groupValues.getOrNull(1).orEmpty()
            "$key=[TERLINDUNG]"
        }
        return clean.take(280)
    }

    fun containsForbiddenAuthToken(payloadJson: String): Boolean {
        val parsed = runCatching { JSONObject(payloadJson) }.getOrNull()
        if (parsed != null) {
            return scanJsonForForbiddenKeys(parsed)
        }
        val lower = payloadJson.lowercase()
        return FORBIDDEN_TOKEN_KEYS.any { key ->
            lower.contains("\"$key\"")
        }
    }

    private fun scanJsonForForbiddenKeys(obj: JSONObject): Boolean {
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k.trim().lowercase() in FORBIDDEN_TOKEN_KEYS) {
                return true
            }
            when (val v = obj.opt(k)) {
                is JSONObject -> if (scanJsonForForbiddenKeys(v)) return true
                is JSONArray -> {
                    for (i in 0 until v.length()) {
                        val item = v.opt(i)
                        if (item is JSONObject && scanJsonForForbiddenKeys(item)) return true
                    }
                }
            }
        }
        return false
    }

    fun buildMaskedPreview(rawJson: String): String {
        val parsed = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return sanitizeMessage(rawJson)
        val masked = maskJsonObject(parsed)
        return masked.toString(2)
    }

    private fun maskJsonObject(obj: JSONObject): JSONObject {
        val out = JSONObject()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val normalized = k.trim().lowercase()
            val value = obj.opt(k)
            when {
                normalized in SENSITIVE_DISPLAY_KEYS -> out.put(k, "[TERLINDUNG]")
                value is JSONObject -> out.put(k, maskJsonObject(value))
                value is JSONArray -> {
                    val arr = JSONArray()
                    for (i in 0 until value.length()) {
                        val item = value.opt(i)
                        arr.put(
                            when (item) {
                                is JSONObject -> maskJsonObject(item)
                                is String -> sanitizeMessage(item)
                                else -> item
                            },
                        )
                    }
                    out.put(k, arr)
                }
                value is String -> out.put(k, sanitizeMessage(value))
                else -> out.put(k, value)
            }
        }
        return out
    }
}

/**
 * Melindungi payload mutasi lokal menggunakan AES-256-GCM (AndroidKeyStore / LocalMasterKeyProvider)
 * yang terikat ke `(clientDeviceId, actorUserId, mutationId)` sehingga pengguna lain atau
 * salinan file database tidak dapat membuka isi payload kader sebelumnya.
 */
class MutationPayloadProtector(
    private val masterKeyProvider: LocalMasterKeyProvider = AndroidKeyStoreMasterKeyProvider(
        keyAlias = MUTATION_KEY_ALIAS,
    ),
) {

    fun encryptPayload(
        plainPayloadJson: String,
        mutationId: String,
        clientDeviceId: String,
        actorUserId: String,
    ): String {
        require(!SafeSyncLogSanitizer.containsForbiddenAuthToken(plainPayloadJson)) {
            "Payload mutasi dilarang menyimpan token autentikasi atau PIN."
        }
        val plainBytes = plainPayloadJson.toByteArray(StandardCharsets.UTF_8)
        val aad = buildAad(mutationId, clientDeviceId, actorUserId)
        val wrapped = masterKeyProvider.encryptWithLocalMasterKey(plainBytes, aad)
        plainBytes.fill(0)
        return JSONObject().apply {
            put("encVersion", 1)
            put("alg", "AES-256-GCM")
            put("ivBase64", wrapped.ivBase64)
            put("cipherBase64", wrapped.wrappedKeyBase64)
        }.toString()
    }

    fun decryptPayload(
        mutation: ClientPendingMutationEntity,
        currentDeviceId: String?,
        currentActorUserId: String?,
    ): Result<String> {
        if (!canActorAccessMutation(mutation, currentDeviceId, currentActorUserId)) {
            return Result.failure(
                SecurityException("Payload terkunci untuk akun/perangkat pemilik mutasi."),
            )
        }
        if (!mutation.isPayloadEncrypted) {
            return Result.success(mutation.payloadJson)
        }
        return runCatching {
            val outer = JSONObject(mutation.payloadJson)
            val wrapped = LocalWrappedKey(
                ivBase64 = outer.getString("ivBase64"),
                wrappedKeyBase64 = outer.getString("cipherBase64"),
            )
            val aad = buildAad(
                mutationId = mutation.mutationId,
                clientDeviceId = mutation.clientDeviceId,
                actorUserId = mutation.actorUserId.orEmpty(),
            )
            val plainBytes = masterKeyProvider.decryptWithLocalMasterKey(wrapped, aad)
            val text = String(plainBytes, StandardCharsets.UTF_8)
            plainBytes.fill(0)
            text
        }
    }

    fun canActorAccessMutation(
        mutation: ClientPendingMutationEntity,
        currentDeviceId: String?,
        currentActorUserId: String?,
    ): Boolean {
        val ownerUserId = mutation.actorUserId?.takeIf { it.isNotBlank() }
        if (ownerUserId != null) {
            if (currentActorUserId.isNullOrBlank() || currentActorUserId != ownerUserId) {
                return false
            }
        }
        val ownerDeviceId = mutation.clientDeviceId.takeIf { it.isNotBlank() }
        if (ownerDeviceId != null && currentDeviceId != null && currentDeviceId.isNotBlank()) {
            if (currentDeviceId != ownerDeviceId) {
                return false
            }
        }
        return true
    }

    private fun buildAad(
        mutationId: String,
        clientDeviceId: String,
        actorUserId: String,
    ): ByteArray {
        return "POSMAWAR_MUTATION_V1|$clientDeviceId|$actorUserId|$mutationId"
            .toByteArray(StandardCharsets.UTF_8)
    }

    companion object {
        private const val MUTATION_KEY_ALIAS = "posmawar_client_mutation_payload_v1"
    }
}
