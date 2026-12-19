package com.example.core.backup

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class LocalWrappedKey(
    val ivBase64: String,
    val wrappedKeyBase64: String,
)

/**
 * Penyedia kunci master lokal berbasis Android Keystore untuk membungkus kunci backup
 * otomatis internal di perangkat. Backup portabel (.posmawar) lintas perangkat tetap memakai
 * derivasi kunci berbasis kata sandi pengguna agar dapat dipulihkan di perangkat baru.
 */
interface LocalMasterKeyProvider {
    fun encryptWithLocalMasterKey(plainDek: ByteArray, aad: ByteArray): LocalWrappedKey
    fun decryptWithLocalMasterKey(wrapped: LocalWrappedKey, aad: ByteArray): ByteArray
}

class AndroidKeyStoreMasterKeyProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : LocalMasterKeyProvider {

    @Volatile
    private var processEphemeralTestKey: SecretKey? = null

    private fun resolveMasterKey(): SecretKey {
        if (isAndroidKeyStoreAvailable()) {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(keyAlias, null) as? SecretKey
            if (existing != null) return existing

            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE,
            )
            val spec = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            return keyGenerator.generateKey()
        }

        // Khusus lingkungan JVM unit-test (ketika AndroidKeyStore provider tidak terdaftar di Robolectric):
        // gunakan kunci AES-256 acak sementara di memori proses (tidak pernah hardcoded).
        return processEphemeralTestKey ?: synchronized(this) {
            processEphemeralTestKey ?: KeyGenerator.getInstance("AES").apply {
                init(256, SecureRandom())
            }.generateKey().also { processEphemeralTestKey = it }
        }
    }

    override fun encryptWithLocalMasterKey(plainDek: ByteArray, aad: ByteArray): LocalWrappedKey {
        val masterKey = resolveMasterKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey)
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        val ciphertext = cipher.doFinal(plainDek)
        val iv = cipher.iv
        return LocalWrappedKey(
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
            wrappedKeyBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
        )
    }

    override fun decryptWithLocalMasterKey(wrapped: LocalWrappedKey, aad: ByteArray): ByteArray {
        val masterKey = resolveMasterKey()
        val iv = Base64.decode(wrapped.ivBase64, Base64.DEFAULT)
        val ciphertext = Base64.decode(wrapped.wrappedKeyBase64, Base64.DEFAULT)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(ciphertext)
    }

    private fun isAndroidKeyStoreAvailable(): Boolean {
        return runCatching {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            true
        }.getOrDefault(false)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "posmawar_auto_backup_master_key_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
    }
}

object BackupCrypto {
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val GCM_TAG_LENGTH_BITS = 128
    const val GCM_TAG_LENGTH_BYTES = 16
    const val AES_KEY_SIZE_BYTES = 32
    const val GCM_IV_LENGTH_BYTES = 12
    const val PBKDF2_SALT_LENGTH_BYTES = 16
    const val DEFAULT_PBKDF2_ITERATIONS = 120_000

    private val secureRandom = SecureRandom()

    fun generateRandomBytes(length: Int): ByteArray {
        return ByteArray(length).also { secureRandom.nextBytes(it) }
    }

    fun deriveAes256KeyFromPassword(
        password: CharArray,
        salt: ByteArray,
        iterations: Int = DEFAULT_PBKDF2_ITERATIONS,
    ): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, AES_KEY_SIZE_BYTES * 8)
        return try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun encryptAes256Gcm(
        keyBytes: ByteArray,
        iv: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        require(keyBytes.size == AES_KEY_SIZE_BYTES) { "Kunci AES-256 harus 32 byte." }
        require(iv.size == GCM_IV_LENGTH_BYTES) { "IV AES-GCM harus 12 byte." }
        val keySpec = SecretKeySpec(keyBytes, "AES")
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(plaintext)
    }

    fun decryptAes256Gcm(
        keyBytes: ByteArray,
        iv: ByteArray,
        ciphertext: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        require(keyBytes.size == AES_KEY_SIZE_BYTES) { "Kunci AES-256 harus 32 byte." }
        require(iv.size == GCM_IV_LENGTH_BYTES) { "IV AES-GCM harus 12 byte." }
        val keySpec = SecretKeySpec(keyBytes, "AES")
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(ciphertext)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifySha256ConstantTime(bytes: ByteArray, expectedHex: String): Boolean {
        val actualDigest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val expectedBytes = hexToBytesOrNull(expectedHex) ?: return false
        return MessageDigest.isEqual(actualDigest, expectedBytes)
    }

    fun wipeBytes(vararg arrays: ByteArray?) {
        arrays.forEach { it?.fill(0) }
    }

    fun wipeChars(chars: CharArray?) {
        chars?.fill('\u0000')
    }

    private fun hexToBytesOrNull(hex: String): ByteArray? {
        val clean = hex.trim()
        if (clean.length % 2 != 0 || clean.isEmpty()) return null
        return runCatching {
            ByteArray(clean.length / 2) { idx ->
                clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }
}
