package com.example.core.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Utilitas kriptografi untuk PIN akun pengguna/kader dan token sesi login (Tahap 6A).
 *
 * ATURAN KEAMANAN:
 * 1. PIN tidak pernah disimpan atau dicatat dalam bentuk plaintext.
 * 2. Menggunakan PBKDF2WithHmacSHA256 dengan salt acak per-akun (16 byte) & 120.000 iterasi.
 * 3. Perbandingan hash & token dilakukan constant-time (`MessageDigest.isEqual`).
 */
object PinHasher {
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PREFIX = "pbkdf2_sha256"
    private const val ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val KEY_LENGTH_BITS = 256
    private const val SESSION_TOKEN_BYTES = 32
    const val MIN_PIN_LENGTH = 6
    const val MAX_PIN_LENGTH = 12

    private val secureRandom = SecureRandom()

    fun validatePinFormat(pin: String): String? {
        if (pin.length < MIN_PIN_LENGTH || pin.length > MAX_PIN_LENGTH) {
            return "PIN wajib terdiri dari $MIN_PIN_LENGTH hingga $MAX_PIN_LENGTH digit angka."
        }
        if (!pin.all { it.isDigit() }) {
            return "PIN hanya boleh berisi angka 0-9 tanpa spasi atau huruf."
        }
        return null
    }

    fun hashPin(pin: String): String {
        val validationError = validatePinFormat(pin)
        require(validationError == null) { validationError ?: "Format PIN tidak valid." }

        val chars = pin.toCharArray()
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)

        return try {
            val derived = deriveKey(chars, salt, ITERATIONS)
            val saltB64 = Base64.getEncoder().encodeToString(salt)
            val hashB64 = Base64.getEncoder().encodeToString(derived)
            "$PREFIX$$ITERATIONS$$saltB64$$hashB64"
        } finally {
            chars.fill('\u0000')
        }
    }

    fun verifyPin(pin: String, storedHash: String?): Boolean {
        if (storedHash.isNullOrBlank() || pin.isEmpty()) return false
        val parts = storedHash.split('$')
        if (parts.size != 4 || parts[0] != PREFIX) return false

        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations < 10_000) return false

        val salt = runCatching { Base64.getDecoder().decode(parts[2]) }.getOrNull() ?: return false
        val expectedHash = runCatching { Base64.getDecoder().decode(parts[3]) }.getOrNull() ?: return false
        if (salt.isEmpty() || expectedHash.isEmpty()) return false

        val chars = pin.toCharArray()
        return try {
            val actualHash = deriveKey(chars, salt, iterations)
            MessageDigest.isEqual(actualHash, expectedHash)
        } finally {
            chars.fill('\u0000')
        }
    }

    fun generateOpaqueSessionToken(): String {
        val bytes = ByteArray(SESSION_TOKEN_BYTES)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun hashSessionToken(rawToken: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(rawToken.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun deriveKey(
        pinChars: CharArray,
        salt: ByteArray,
        iterations: Int,
    ): ByteArray {
        val spec = PBEKeySpec(pinChars, salt, iterations, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
