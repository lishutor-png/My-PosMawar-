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
    private const val PREFIX_PASSWORD = "pbkdf2_sha256_pw"
    private const val ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val KEY_LENGTH_BITS = 256
    private const val SESSION_TOKEN_BYTES = 32
    const val MIN_PIN_LENGTH = 6
    const val MAX_PIN_LENGTH = 12
    const val MIN_PASSWORD_LENGTH = 6
    const val MAX_PASSWORD_LENGTH = 64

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

    /**
     * Validasi format password Ketua Posyandu (mendukung huruf, angka, dan simbol).
     * `allowInitialBootstrap = true` hanya dipakai saat membuat akun bootstrap pertama kali.
     */
    fun validatePasswordFormat(
        password: String,
        allowInitialBootstrap: Boolean = false,
    ): String? {
        if (password.isBlank()) {
            return "Password wajib diisi."
        }
        val minLen = if (allowInitialBootstrap) 5 else MIN_PASSWORD_LENGTH
        if (password.length < minLen || password.length > MAX_PASSWORD_LENGTH) {
            return "Password wajib terdiri dari $minLen hingga $MAX_PASSWORD_LENGTH karakter."
        }
        if (password.trim() != password) {
            return "Password tidak boleh diawali atau diakhiri spasi."
        }
        return null
    }

    fun hashPin(pin: String): String {
        val validationError = validatePinFormat(pin)
        require(validationError == null) { validationError ?: "Format PIN tidak valid." }
        return hashSecretWithPrefix(pin, PREFIX)
    }

    fun hashPassword(
        password: String,
        allowInitialBootstrap: Boolean = false,
    ): String {
        val validationError = validatePasswordFormat(password, allowInitialBootstrap = allowInitialBootstrap)
        require(validationError == null) { validationError ?: "Format password tidak valid." }
        return hashSecretWithPrefix(password, PREFIX_PASSWORD)
    }

    private fun hashSecretWithPrefix(secret: String, prefix: String): String {
        val chars = secret.toCharArray()
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)

        return try {
            val derived = deriveKey(chars, salt, ITERATIONS)
            val saltB64 = Base64.getEncoder().encodeToString(salt)
            val hashB64 = Base64.getEncoder().encodeToString(derived)
            "$prefix$$ITERATIONS$$saltB64$$hashB64"
        } finally {
            chars.fill('\u0000')
        }
    }

    fun verifyPin(pin: String, storedHash: String?): Boolean {
        return verifySecretWithPrefixes(pin, storedHash, setOf(PREFIX))
    }

    /**
     * Memverifikasi password maupun PIN lama menggunakan perbandingan constant-time.
     */
    fun verifyCredential(secret: String, storedHash: String?): Boolean {
        return verifySecretWithPrefixes(secret, storedHash, setOf(PREFIX, PREFIX_PASSWORD))
    }

    private fun verifySecretWithPrefixes(
        secret: String,
        storedHash: String?,
        allowedPrefixes: Set<String>,
    ): Boolean {
        if (storedHash.isNullOrBlank() || secret.isEmpty()) return false
        val parts = storedHash.split('$')
        if (parts.size != 4 || parts[0] !in allowedPrefixes) return false

        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations < 10_000) return false

        val salt = runCatching { Base64.getDecoder().decode(parts[2]) }.getOrNull() ?: return false
        val expectedHash = runCatching { Base64.getDecoder().decode(parts[3]) }.getOrNull() ?: return false
        if (salt.isEmpty() || expectedHash.isEmpty()) return false

        val chars = secret.toCharArray()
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
