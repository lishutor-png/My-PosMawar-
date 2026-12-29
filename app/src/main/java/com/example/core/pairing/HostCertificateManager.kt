package com.example.core.pairing

import android.content.Context
import android.util.Base64
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.backup.BackupCrypto
import com.example.core.backup.LocalMasterKeyProvider
import com.example.core.backup.LocalWrappedKey
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate

data class HostTlsMaterial(
    val keyStore: KeyStore,
    val keyAlias: String,
    val storePassword: CharArray,
    val certificate: X509Certificate,
    val certFingerprintSha256: String,
    val createdAtEpochMs: Long,
) {
    fun clearPassword() {
        storePassword.fill('\u0000')
    }
}

/**
 * Pengelola identitas sertifikat TLS lokal perangkat Host PosMawar.
 * - Identitas PKCS#12 disimpan terenkripsi AES-256-GCM dengan kunci master AndroidKeyStore
 *   pada `noBackupFilesDir`, sehingga sertifikat & fingerprint tetap persisten saat restart.
 * - Mendukung regenerasi terkontrol apabila diperlukan pemulihan/rotasi sertifikat.
 */
class HostCertificateManager(
    private val storageFile: File,
    private val masterKeyProvider: LocalMasterKeyProvider = AndroidKeyStoreMasterKeyProvider(
        keyAlias = HOST_TLS_MASTER_KEY_ALIAS,
    ),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    constructor(
        context: Context,
        masterKeyProvider: LocalMasterKeyProvider = AndroidKeyStoreMasterKeyProvider(
            keyAlias = HOST_TLS_MASTER_KEY_ALIAS,
        ),
        clock: () -> Long = { System.currentTimeMillis() },
    ) : this(
        storageFile = File(context.applicationContext.noBackupFilesDir, DEFAULT_FILE_NAME),
        masterKeyProvider = masterKeyProvider,
        clock = clock,
    )

    private val lock = Any()
    private val random = SecureRandom()

    fun getOrCreateTlsIdentity(
        hostUuid: String,
        hostIpHint: String? = null,
    ): HostTlsMaterial = synchronized(lock) {
        loadPersistedIdentityOrNull()?.let { return it }
        return generateAndPersistIdentity(hostUuid = hostUuid, hostIpHint = hostIpHint)
    }

    fun getCurrentFingerprintOrNull(): String? = synchronized(lock) {
        loadPersistedIdentityOrNull()?.let { material ->
            val fp = material.certFingerprintSha256
            material.clearPassword()
            fp
        }
    }

    fun regenerateTlsIdentity(
        hostUuid: String,
        hostIpHint: String? = null,
    ): HostTlsMaterial = synchronized(lock) {
        generateAndPersistIdentity(hostUuid = hostUuid, hostIpHint = hostIpHint)
    }

    private fun loadPersistedIdentityOrNull(): HostTlsMaterial? {
        if (!storageFile.exists() || storageFile.length() == 0L) return null
        return runCatching {
            val json = JSONObject(storageFile.readText(StandardCharsets.UTF_8))
            val keyAlias = json.getString("keyAlias")
            val createdAt = json.getLong("createdAtEpochMs")
            val wrapped = LocalWrappedKey(
                ivBase64 = json.getString("ivBase64"),
                wrappedKeyBase64 = json.getString("wrappedPayloadBase64"),
            )
            val decryptedBytes = masterKeyProvider.decryptWithLocalMasterKey(wrapped, TLS_VAULT_AAD)
            val innerJson = JSONObject(String(decryptedBytes, StandardCharsets.UTF_8))
            decryptedBytes.fill(0)

            val storePassChars = innerJson.getString("storePassword").toCharArray()
            val p12Bytes = Base64.decode(innerJson.getString("pkcs12Base64"), Base64.DEFAULT)

            val ks = KeyStore.getInstance("PKCS12").apply {
                load(ByteArrayInputStream(p12Bytes), storePassChars)
            }
            p12Bytes.fill(0)

            val cert = ks.getCertificate(keyAlias) as? X509Certificate
                ?: error("Sertifikat TLS Host tidak ditemukan dalam KeyStore.")
            try {
                cert.checkValidity()
            } catch (_: java.security.cert.CertificateExpiredException) {
                // Sertifikat memang sudah kedaluwarsa: izinkan regenerasi terkontrol.
                storePassChars.fill('\u0000')
                return@runCatching null
            } catch (_: java.security.cert.CertificateNotYetValidException) {
                // Jangan mengganti sertifikat & fingerprint saat jam perangkat Host melompat mundur sementara;
                // pertahankan identitas TLS agar QR/pairing Client yang ada tetap cocok.
            }
            val fingerprint = computeCertFingerprintSha256(cert)
            HostTlsMaterial(
                keyStore = ks,
                keyAlias = keyAlias,
                storePassword = storePassChars,
                certificate = cert,
                certFingerprintSha256 = fingerprint,
                createdAtEpochMs = createdAt,
            )
        }.getOrNull()
    }

    private fun generateAndPersistIdentity(
        hostUuid: String,
        hostIpHint: String?,
    ): HostTlsMaterial {
        val now = clock()
        val keyAlias = HOST_KEY_ALIAS
        val randomPassBytes = ByteArray(24).also { random.nextBytes(it) }
        val storePassString = Base64.encodeToString(randomPassBytes, Base64.NO_WRAP)
        randomPassBytes.fill(0)
        val storePassChars = storePassString.toCharArray()

        val shortHost = hostUuid.replace("-", "").take(12).ifBlank { "local" }
        val generated = X509SelfSignedCertBuilder.generatePkcs12Identity(
            commonName = "PosMawar-Host-$shortHost",
            organization = "Posyandu Mawar Indah RW 04 Manyaran",
            hostIpSan = hostIpHint,
            keyAlias = keyAlias,
            storePassword = storePassChars,
        )

        val p12Out = ByteArrayOutputStream()
        generated.keyStore.store(p12Out, storePassChars)
        val p12Bytes = p12Out.toByteArray()

        val innerPayload = JSONObject().apply {
            put("storePassword", storePassString)
            put("pkcs12Base64", Base64.encodeToString(p12Bytes, Base64.NO_WRAP))
        }.toString().toByteArray(StandardCharsets.UTF_8)
        p12Bytes.fill(0)

        val wrapped = masterKeyProvider.encryptWithLocalMasterKey(innerPayload, TLS_VAULT_AAD)
        innerPayload.fill(0)

        val outerJson = JSONObject().apply {
            put("version", 1)
            put("hostUuid", hostUuid)
            put("keyAlias", keyAlias)
            put("createdAtEpochMs", now)
            put("certFingerprintSha256", computeCertFingerprintSha256(generated.certificate))
            put("ivBase64", wrapped.ivBase64)
            put("wrappedPayloadBase64", wrapped.wrappedKeyBase64)
        }.toString()

        storageFile.parentFile?.mkdirs()
        val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
        tempFile.writeText(outerJson, StandardCharsets.UTF_8)
        if (!tempFile.renameTo(storageFile)) {
            storageFile.writeText(outerJson, StandardCharsets.UTF_8)
            tempFile.delete()
        }

        val fingerprint = computeCertFingerprintSha256(generated.certificate)
        return HostTlsMaterial(
            keyStore = generated.keyStore,
            keyAlias = keyAlias,
            storePassword = storePassChars,
            certificate = generated.certificate,
            certFingerprintSha256 = fingerprint,
            createdAtEpochMs = now,
        )
    }

    companion object {
        private const val HOST_TLS_MASTER_KEY_ALIAS = "posmawar_host_tls_master_key_v1"
        private const val HOST_KEY_ALIAS = "posmawar_host_tls_leaf"
        private const val DEFAULT_FILE_NAME = "posmawar_host_tls_identity_v1.json"
        private val TLS_VAULT_AAD = "POSMAWAR_HOST_TLS_V1".toByteArray(StandardCharsets.UTF_8)

        fun computeCertFingerprintSha256(cert: X509Certificate): String {
            return BackupCrypto.sha256Hex(cert.encoded).uppercase()
        }

        fun normalizeFingerprintHex(raw: String): String? {
            val cleaned = raw.trim().replace(":", "").replace(" ", "").uppercase()
            if (cleaned.length != 64) return null
            if (!cleaned.all { it in '0'..'9' || it in 'A'..'F' }) return null
            return cleaned
        }

        fun formatFingerprintForDisplay(raw: String): String {
            val norm = normalizeFingerprintHex(raw) ?: return raw
            return norm.chunked(2).joinToString(":")
        }

        fun fingerprintsMatchConstantTime(cert: X509Certificate, expectedHex: String): Boolean {
            val normalizedExpected = normalizeFingerprintHex(expectedHex) ?: return false
            val actualDigest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            val expectedBytes = ByteArray(32) { idx ->
                normalizedExpected.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
            return MessageDigest.isEqual(actualDigest, expectedBytes)
        }
    }
}
