package com.example.core.pairing

import android.util.Base64
import com.example.core.hostserver.HostAuthValidator
import com.example.core.hostserver.LocalHostAuthGuard
import com.example.data.local.common.IdGenerator
import org.json.JSONObject
import java.nio.charset.StandardCharsets

sealed class HostQrParseResult {
    data class Valid(val payload: HostPairingQrPayload) : HostQrParseResult()
    data class Invalid(
        val code: HostQrValidationErrorCode,
        val reason: String,
    ) : HostQrParseResult()
}

enum class HostQrValidationErrorCode {
    EMPTY,
    PARTICIPANT_QR_NOT_HOST,
    INVALID_FORMAT,
    UNSUPPORTED_VERSION,
    INVALID_NETWORK_OR_PORT,
    INVALID_TOKEN_OR_FINGERPRINT,
    EXPIRED,
}

/**
 * Codec terpisah khusus untuk QR Koneksi Host PosMawar (`POSMAWAR:PAIR:v1:...`).
 * Dilarang keras dicampurkan dengan QR Identitas Peserta (`POSMAWAR:PID:...`).
 */
object HostPairingQrCodec {

    const val PREFIX = "POSMAWAR:PAIR:v1:"
    const val KIND_HOST_PAIRING = "HOST_PAIRING"
    const val CURRENT_VERSION = 1

    fun encode(payload: HostPairingQrPayload): String {
        val normFp = HostCertificateManager.normalizeFingerprintHex(payload.certFingerprintSha256)
            ?: throw IllegalArgumentException("Fingerprint sertifikat SHA-256 tidak valid.")
        require(payload.hostUuid.isNotBlank()) { "UUID Host wajib diisi." }
        require(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback(payload.ipAddress)) {
            "Alamat IP Host harus berupa IP jaringan lokal."
        }
        require(payload.port in 1024..65535) { "Port Host tidak valid." }
        require(payload.invitationId.isNotBlank()) { "ID undangan pairing wajib diisi." }
        require(payload.inviteToken.length >= 32) { "Token undangan pairing terlalu pendek." }

        val json = JSONObject().apply {
            put("v", payload.version)
            put("kind", KIND_HOST_PAIRING)
            put("hostUuid", payload.hostUuid)
            put("hostName", payload.hostName)
            put("ip", payload.ipAddress)
            put("port", payload.port)
            put("invitationId", payload.invitationId)
            put("inviteToken", payload.inviteToken)
            put("expiresAt", payload.expiresAtEpochMs)
            put("certFp", normFp)
            if (payload.reusable) {
                put("reusable", true)
            }
        }.toString()

        val encoded = Base64.encodeToString(
            json.toByteArray(StandardCharsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        return "$PREFIX$encoded"
    }

    fun parseAndValidate(
        rawQrText: String,
        nowEpochMs: Long = System.currentTimeMillis(),
        allowExpiredForInspection: Boolean = false,
    ): HostQrParseResult {
        val trimmed = rawQrText.trim()
        if (trimmed.isEmpty()) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.EMPTY,
                "Isi QR koneksi Host masih kosong.",
            )
        }

        if (trimmed.startsWith(IdGenerator.PARTICIPANT_QR_PREFIX, ignoreCase = true)) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.PARTICIPANT_QR_NOT_HOST,
                "QR yang dipindai adalah QR Identitas Peserta (POSMAWAR:PID), bukan QR Koneksi Host PosMawar.",
            )
        }

        if (!trimmed.startsWith(PREFIX)) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.INVALID_FORMAT,
                "Format QR bukan QR Koneksi Host PosMawar yang sah.",
            )
        }

        val bodyB64 = trimmed.removePrefix(PREFIX)
        if (bodyB64.isBlank()) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.INVALID_FORMAT,
                "Payload QR Koneksi Host tidak lengkap.",
            )
        }

        val jsonObj = runCatching {
            val jsonBytes = Base64.decode(bodyB64, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            JSONObject(String(jsonBytes, StandardCharsets.UTF_8))
        }.getOrElse {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.INVALID_FORMAT,
                "Data QR Koneksi Host tidak dapat dibaca atau rusak.",
            )
        }

        val version = jsonObj.optInt("v", -1)
        val kind = jsonObj.optString("kind", "")
        if (version != CURRENT_VERSION || kind != KIND_HOST_PAIRING) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.UNSUPPORTED_VERSION,
                "Versi atau jenis protokol QR Koneksi Host tidak didukung.",
            )
        }

        val hostUuid = jsonObj.optString("hostUuid", "").trim()
        val hostName = jsonObj.optString("hostName", "PosMawar Host").trim()
        val ip = jsonObj.optString("ip", "").trim()
        val port = jsonObj.optInt("port", -1)
        val invitationId = jsonObj.optString("invitationId", "").trim()
        val inviteToken = jsonObj.optString("inviteToken", "").trim()
        val expiresAt = jsonObj.optLong("expiresAt", -1L)
        val rawFp = jsonObj.optString("certFp", "")
        val normFp = HostCertificateManager.normalizeFingerprintHex(rawFp)

        if (hostUuid.isEmpty() || invitationId.isEmpty() || inviteToken.length < 32 || normFp == null || expiresAt <= 0L) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.INVALID_TOKEN_OR_FINGERPRINT,
                "Token undangan, ID Host, atau fingerprint sertifikat TLS dalam QR tidak valid.",
            )
        }

        if (!LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback(ip) || port !in 1024..65535) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.INVALID_NETWORK_OR_PORT,
                "Alamat IP lokal atau port server dalam QR tidak valid.",
            )
        }

        if (!allowExpiredForInspection && nowEpochMs >= expiresAt) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.EXPIRED,
                "QR undangan koneksi Host sudah kedaluwarsa. Buat QR undangan baru pada HP Host.",
            )
        }

        val reusable = jsonObj.optBoolean("reusable", false)

        return HostQrParseResult.Valid(
            HostPairingQrPayload(
                version = version,
                hostUuid = hostUuid,
                hostName = hostName,
                ipAddress = ip,
                port = port,
                invitationId = invitationId,
                inviteToken = inviteToken,
                expiresAtEpochMs = expiresAt,
                certFingerprintSha256 = normFp,
                reusable = reusable,
            ),
        )
    }

    fun isHostPairingQr(rawQrText: String): Boolean = rawQrText.trim().startsWith(PREFIX)
}
