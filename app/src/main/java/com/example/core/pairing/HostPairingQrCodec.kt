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
    const val PREFIX_COMPACT_V2 = "POSMAWAR:PAIR:V2:"
    const val KIND_HOST_PAIRING = "HOST_PAIRING"
    const val CURRENT_VERSION = 1
    const val COMPACT_VERSION = 2

    private const val COMPACT_PAYLOAD_BYTES = 75 // 1 flags + 4 IPv4 + 2 port + 4 expSec + 32 certFp + 32 token
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /**
     * Format QR ringkas (V2) menggunakan binary packing + Base32 Alphanumeric (tanpa JSON/hostName).
     * Total panjang 137 karakter Alphanumeric -> QR Version 6-M (41x41 modul, kotak >2x lebih besar
     * dibandingkan v1 ~89x89 modul), sambil mempertahankan pin TLS SHA-256 256-bit penuh & token 256-bit penuh.
     */
    fun encodeCompact(payload: HostPairingQrPayload): String {
        val normFp = HostCertificateManager.normalizeFingerprintHex(payload.certFingerprintSha256)
            ?: throw IllegalArgumentException("Fingerprint sertifikat SHA-256 tidak valid.")
        val ipBytes = parseIpv4Bytes(payload.ipAddress) ?: return encode(payload)
        val tokenBytes = runCatching {
            Base64.decode(payload.inviteToken, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        }.getOrNull()
        if (tokenBytes == null || tokenBytes.size != 32) return encode(payload)
        if (payload.port !in 1024..65535) throw IllegalArgumentException("Port Host tidak valid.")
        if (!LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback(payload.ipAddress)) {
            throw IllegalArgumentException("Alamat IP Host harus berupa IP jaringan lokal.")
        }

        val expSec = (payload.expiresAtEpochMs / 1000L).coerceIn(1L, 0xFFFFFFFFL)
        val fpBytes = hexToBytes(normFp)
        val out = ByteArray(COMPACT_PAYLOAD_BYTES)
        var pos = 0
        out[pos++] = if (payload.reusable) 0x01 else 0x00
        System.arraycopy(ipBytes, 0, out, pos, 4)
        pos += 4
        out[pos++] = ((payload.port ushr 8) and 0xFF).toByte()
        out[pos++] = (payload.port and 0xFF).toByte()
        out[pos++] = ((expSec ushr 24) and 0xFFL).toByte()
        out[pos++] = ((expSec ushr 16) and 0xFFL).toByte()
        out[pos++] = ((expSec ushr 8) and 0xFFL).toByte()
        out[pos++] = (expSec and 0xFFL).toByte()
        System.arraycopy(fpBytes, 0, out, pos, 32)
        pos += 32
        System.arraycopy(tokenBytes, 0, out, pos, 32)
        tokenBytes.fill(0)

        return "$PREFIX_COMPACT_V2${base32Encode(out)}"
    }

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

        if (trimmed.startsWith(PREFIX_COMPACT_V2, ignoreCase = true)) {
            return parseCompactV2(
                body = trimmed.substring(PREFIX_COMPACT_V2.length).trim().uppercase(),
                nowEpochMs = nowEpochMs,
                allowExpiredForInspection = allowExpiredForInspection,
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

    private fun parseCompactV2(
        body: String,
        nowEpochMs: Long,
        allowExpiredForInspection: Boolean,
    ): HostQrParseResult {
        val bytes = base32Decode(body)
        if (bytes == null || bytes.size != COMPACT_PAYLOAD_BYTES) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.INVALID_FORMAT,
                "Data QR Koneksi Host ringkas tidak dapat dibaca atau rusak.",
            )
        }

        val flags = bytes[0].toInt() and 0xFF
        val reusable = (flags and 0x01) != 0
        val ip = "${bytes[1].toInt() and 0xFF}.${bytes[2].toInt() and 0xFF}.${bytes[3].toInt() and 0xFF}.${bytes[4].toInt() and 0xFF}"
        val port = ((bytes[5].toInt() and 0xFF) shl 8) or (bytes[6].toInt() and 0xFF)
        val expSec = ((bytes[7].toLong() and 0xFFL) shl 24) or
            ((bytes[8].toLong() and 0xFFL) shl 16) or
            ((bytes[9].toLong() and 0xFFL) shl 8) or
            (bytes[10].toLong() and 0xFFL)
        // Gunakan akhir detik agar konsisten terhadap pembulatan detik saat encode
        val expiresAtMs = (expSec * 1000L) + 999L

        val fpBytes = bytes.copyOfRange(11, 43)
        val certFpHex = bytesToUpperHex(fpBytes)
        val tokenBytes = bytes.copyOfRange(43, 75)
        val inviteToken = Base64.encodeToString(
            tokenBytes,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        tokenBytes.fill(0)

        if (!LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback(ip) || port !in 1024..65535) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.INVALID_NETWORK_OR_PORT,
                "Alamat IP lokal atau port server dalam QR tidak valid.",
            )
        }

        if (expSec <= 0L || inviteToken.length < 32) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.INVALID_TOKEN_OR_FINGERPRINT,
                "Token undangan atau fingerprint sertifikat TLS dalam QR tidak valid.",
            )
        }

        if (!allowExpiredForInspection && nowEpochMs >= expiresAtMs) {
            return HostQrParseResult.Invalid(
                HostQrValidationErrorCode.EXPIRED,
                "QR undangan koneksi Host sudah kedaluwarsa. Buat QR undangan baru pada HP Host.",
            )
        }

        return HostQrParseResult.Valid(
            HostPairingQrPayload(
                version = COMPACT_VERSION,
                hostUuid = "",
                hostName = "PosMawar Host",
                ipAddress = ip,
                port = port,
                invitationId = "",
                inviteToken = inviteToken,
                expiresAtEpochMs = expiresAtMs,
                certFingerprintSha256 = certFpHex,
                reusable = reusable,
            ),
        )
    }

    fun isHostPairingQr(rawQrText: String): Boolean {
        val trimmed = rawQrText.trim()
        return trimmed.startsWith(PREFIX) || trimmed.startsWith(PREFIX_COMPACT_V2, ignoreCase = true)
    }

    private fun parseIpv4Bytes(ip: String): ByteArray? {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val v = parts[i].toIntOrNull() ?: return null
            if (v !in 0..255) return null
            bytes[i] = v.toByte()
        }
        return bytes
    }

    private fun hexToBytes(hex: String): ByteArray {
        val len = hex.length / 2
        return ByteArray(len) { idx ->
            hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }
    }

    private fun bytesToUpperHex(bytes: ByteArray): String {
        val hexChars = "0123456789ABCDEF"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(hexChars[v ushr 4])
            sb.append(hexChars[v and 0x0F])
        }
        return sb.toString()
    }

    private fun base32Encode(data: ByteArray): String {
        val sb = StringBuilder((data.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (b in data) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                val index = (buffer ushr (bitsLeft - 5)) and 0x1F
                sb.append(BASE32_ALPHABET[index])
                bitsLeft -= 5
            }
        }
        if (bitsLeft > 0) {
            val index = (buffer shl (5 - bitsLeft)) and 0x1F
            sb.append(BASE32_ALPHABET[index])
        }
        return sb.toString()
    }

    private fun base32Decode(encoded: String): ByteArray? {
        if (encoded.isEmpty()) return null
        val out = ByteArray((encoded.length * 5) / 8)
        var outPos = 0
        var buffer = 0
        var bitsLeft = 0
        for (ch in encoded) {
            val valIdx = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in '2'..'7' -> (ch - '2') + 26
                else -> return null
            }
            buffer = (buffer shl 5) or valIdx
            bitsLeft += 5
            if (bitsLeft >= 8) {
                if (outPos >= out.size) return null
                out[outPos++] = ((buffer ushr (bitsLeft - 8)) and 0xFF).toByte()
                bitsLeft -= 8
            }
        }
        return if (outPos == out.size) out else out.copyOf(outPos)
    }
}
