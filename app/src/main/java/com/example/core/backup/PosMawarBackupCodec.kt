package com.example.core.backup

import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Enkoder/dekoder format file `.posmawar` (versi kontainer v1, dapat dikembangkan pada versi berikutnya).
 *
 * Tata letak file biner `.posmawar`:
 * [16 byte Magic Header: "POSMAWAR_BKP_V1\n"]
 * [4 byte Big-Endian Int: panjang JSON metadata]
 * [N byte JSON metadata UTF-8]
 * [M byte payload GZIP(SQLite DB) terenkripsi AES-256-GCM dengan AAD metadata kanonik]
 */
object PosMawarBackupCodec {
    private val MAGIC_BYTES = "POSMAWAR_BKP_V1\n".toByteArray(StandardCharsets.US_ASCII)
    private const val MAX_METADATA_JSON_BYTES = 1_048_576 // 1 MiB guard

    fun buildSafeBackupFileName(createdAtEpochMillis: Long): String {
        val formatter = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT)
        return "posmawar_backup_${formatter.format(Date(createdAtEpochMillis))}.posmawar"
    }

    fun formatIsoTimestamp(epochMillis: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return formatter.format(Date(epochMillis))
    }

    fun encodePasswordProtectedBackup(
        snapshotBytes: ByteArray,
        schemaVersion: Int,
        familyCount: Int,
        participantCount: Int,
        visitCount: Int,
        tableCount: Int,
        createdAtEpochMillis: Long,
        password: CharArray,
        extraMetadata: Map<String, String> = emptyMap(),
    ): EncodedBackupPackage {
        val passwordCopy = password.copyOf()
        val salt = BackupCrypto.generateRandomBytes(BackupCrypto.PBKDF2_SALT_LENGTH_BYTES)
        val dekWrapIv = BackupCrypto.generateRandomBytes(BackupCrypto.GCM_IV_LENGTH_BYTES)
        val payloadIv = BackupCrypto.generateRandomBytes(BackupCrypto.GCM_IV_LENGTH_BYTES)
        val dek = BackupCrypto.generateRandomBytes(BackupCrypto.AES_KEY_SIZE_BYTES)
        var kek: ByteArray? = null

        return try {
            val payloadSha256 = BackupCrypto.sha256Hex(snapshotBytes)
            val compressedSnapshot = gzipCompress(snapshotBytes)
            val encryptedPayloadSize = compressedSnapshot.size.toLong() + BackupCrypto.GCM_TAG_LENGTH_BYTES

            val draftMeta = BackupMetadata(
                schemaVersion = schemaVersion,
                createdAtEpochMillis = createdAtEpochMillis,
                createdAtIso = formatIsoTimestamp(createdAtEpochMillis),
                familyCount = familyCount,
                participantCount = participantCount,
                visitCount = visitCount,
                tableCount = tableCount,
                snapshotSizeBytes = snapshotBytes.size.toLong(),
                compressedSizeBytes = compressedSnapshot.size.toLong(),
                encryptedPayloadSizeBytes = encryptedPayloadSize,
                payloadSha256 = payloadSha256,
                keyWrappingMode = BackupKeyWrappingMode.PASSWORD_PBKDF2_AES256GCM,
                saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
                dekWrapIvBase64 = Base64.encodeToString(dekWrapIv, Base64.NO_WRAP),
                wrappedDekBase64 = "",
                payloadIvBase64 = Base64.encodeToString(payloadIv, Base64.NO_WRAP),
                extraMetadata = extraMetadata,
            )
            val aadBytes = buildCanonicalAadBytes(draftMeta)

            kek = BackupCrypto.deriveAes256KeyFromPassword(
                password = passwordCopy,
                salt = salt,
                iterations = draftMeta.kdfIterations,
            )
            val wrappedDek = BackupCrypto.encryptAes256Gcm(
                keyBytes = kek,
                iv = dekWrapIv,
                plaintext = dek,
                aad = aadBytes,
            )
            val finalMeta = draftMeta.copy(
                wrappedDekBase64 = Base64.encodeToString(wrappedDek, Base64.NO_WRAP),
            )
            val encryptedPayload = BackupCrypto.encryptAes256Gcm(
                keyBytes = dek,
                iv = payloadIv,
                plaintext = compressedSnapshot,
                aad = aadBytes,
            )
            val fullBytes = assembleContainer(finalMeta, encryptedPayload)
            EncodedBackupPackage(
                bytes = fullBytes,
                metadata = finalMeta,
            )
        } finally {
            BackupCrypto.wipeChars(passwordCopy)
            BackupCrypto.wipeBytes(dek, kek, salt)
        }
    }

    fun encodeLocalKeystoreSafetyBackup(
        snapshotBytes: ByteArray,
        schemaVersion: Int,
        familyCount: Int,
        participantCount: Int,
        visitCount: Int,
        tableCount: Int,
        createdAtEpochMillis: Long,
        localKeyProvider: LocalMasterKeyProvider,
    ): EncodedBackupPackage {
        val payloadIv = BackupCrypto.generateRandomBytes(BackupCrypto.GCM_IV_LENGTH_BYTES)
        val dek = BackupCrypto.generateRandomBytes(BackupCrypto.AES_KEY_SIZE_BYTES)
        return try {
            val payloadSha256 = BackupCrypto.sha256Hex(snapshotBytes)
            val compressedSnapshot = gzipCompress(snapshotBytes)
            val encryptedPayloadSize = compressedSnapshot.size.toLong() + BackupCrypto.GCM_TAG_LENGTH_BYTES

            val draftMeta = BackupMetadata(
                schemaVersion = schemaVersion,
                createdAtEpochMillis = createdAtEpochMillis,
                createdAtIso = formatIsoTimestamp(createdAtEpochMillis),
                familyCount = familyCount,
                participantCount = participantCount,
                visitCount = visitCount,
                tableCount = tableCount,
                snapshotSizeBytes = snapshotBytes.size.toLong(),
                compressedSizeBytes = compressedSnapshot.size.toLong(),
                encryptedPayloadSizeBytes = encryptedPayloadSize,
                payloadSha256 = payloadSha256,
                keyWrappingMode = BackupKeyWrappingMode.ANDROID_KEYSTORE_LOCAL,
                payloadIvBase64 = Base64.encodeToString(payloadIv, Base64.NO_WRAP),
            )
            val aadBytes = buildCanonicalAadBytes(draftMeta)
            val wrapped = localKeyProvider.encryptWithLocalMasterKey(dek, aadBytes)
            val finalMeta = draftMeta.copy(
                dekWrapIvBase64 = wrapped.ivBase64,
                wrappedDekBase64 = wrapped.wrappedKeyBase64,
            )
            val encryptedPayload = BackupCrypto.encryptAes256Gcm(
                keyBytes = dek,
                iv = payloadIv,
                plaintext = compressedSnapshot,
                aad = aadBytes,
            )
            val fullBytes = assembleContainer(finalMeta, encryptedPayload)
            EncodedBackupPackage(
                bytes = fullBytes,
                metadata = finalMeta,
            )
        } finally {
            BackupCrypto.wipeBytes(dek)
        }
    }

    fun inspectHeader(rawBytes: ByteArray): DecodedBackupEnvelope {
        if (rawBytes.size < MAGIC_BYTES.size + 4) {
            throw BackupRestoreException(
                BackupVerificationStatus.INVALID_FORMAT,
                "File tidak dikenali sebagai format backup PosMawar (.posmawar).",
            )
        }
        val magicSlice = rawBytes.copyOfRange(0, MAGIC_BYTES.size)
        if (!magicSlice.contentEquals(MAGIC_BYTES)) {
            throw BackupRestoreException(
                BackupVerificationStatus.INVALID_FORMAT,
                "Header file bukan berkas backup resmi PosMawar (.posmawar).",
            )
        }

        val metaLen = ByteBuffer.wrap(rawBytes, MAGIC_BYTES.size, 4).int
        if (metaLen <= 0 || metaLen > MAX_METADATA_JSON_BYTES ||
            rawBytes.size < MAGIC_BYTES.size + 4 + metaLen
        ) {
            throw BackupRestoreException(
                BackupVerificationStatus.INVALID_FORMAT,
                "Struktur metadata backup tidak valid atau file terpotong.",
            )
        }

        val metaJsonText = String(
            rawBytes,
            MAGIC_BYTES.size + 4,
            metaLen,
            StandardCharsets.UTF_8,
        )
        val metadata = runCatching { parseMetadataJson(metaJsonText) }.getOrElse { ex ->
            throw BackupRestoreException(
                BackupVerificationStatus.INVALID_FORMAT,
                "Metadata JSON pada file backup tidak dapat dibaca: ${ex.message}",
                ex,
            )
        }

        if (metadata.backupFormatVersion < 1 || metadata.backupFormatVersion > 10) {
            throw BackupRestoreException(
                BackupVerificationStatus.INVALID_FORMAT,
                "Versi format kontainer backup (${metadata.backupFormatVersion}) tidak didukung.",
            )
        }

        val payloadOffset = MAGIC_BYTES.size + 4 + metaLen
        val encryptedPayload = rawBytes.copyOfRange(payloadOffset, rawBytes.size)
        if (encryptedPayload.size.toLong() != metadata.encryptedPayloadSizeBytes) {
            throw BackupRestoreException(
                BackupVerificationStatus.CORRUPTED_CHECKSUM,
                "Ukuran payload backup tidak cocok (${encryptedPayload.size} vs ${metadata.encryptedPayloadSizeBytes} byte). File mungkin rusak atau terpotong.",
            )
        }

        return DecodedBackupEnvelope(
            metadata = metadata,
            encryptedPayload = encryptedPayload,
            totalFileSizeBytes = rawBytes.size.toLong(),
        )
    }

    fun decryptSnapshot(
        envelope: DecodedBackupEnvelope,
        password: CharArray? = null,
        localKeyProvider: LocalMasterKeyProvider? = null,
    ): ByteArray {
        val metadata = envelope.metadata
        val aadBytes = buildCanonicalAadBytes(metadata)
        val payloadIv = runCatching { Base64.decode(metadata.payloadIvBase64, Base64.DEFAULT) }
            .getOrElse {
                throw BackupRestoreException(
                    BackupVerificationStatus.INVALID_FORMAT,
                    "IV enkripsi payload tidak valid.",
                    it,
                )
            }

        var dek: ByteArray? = null
        var kek: ByteArray? = null
        val passwordCopy = password?.copyOf()

        try {
            dek = when (metadata.keyWrappingMode) {
                BackupKeyWrappingMode.PASSWORD_PBKDF2_AES256GCM -> {
                    if (passwordCopy == null || passwordCopy.isEmpty()) {
                        throw BackupRestoreException(
                            BackupVerificationStatus.WRONG_PASSWORD_OR_TAMPERED,
                            "Masukkan kata sandi backup untuk membuka file terenkripsi.",
                        )
                    }
                    val salt = Base64.decode(metadata.saltBase64.orEmpty(), Base64.DEFAULT)
                    val wrapIv = Base64.decode(metadata.dekWrapIvBase64.orEmpty(), Base64.DEFAULT)
                    val wrappedDek = Base64.decode(metadata.wrappedDekBase64.orEmpty(), Base64.DEFAULT)
                    kek = BackupCrypto.deriveAes256KeyFromPassword(
                        password = passwordCopy,
                        salt = salt,
                        iterations = metadata.kdfIterations,
                    )
                    try {
                        BackupCrypto.decryptAes256Gcm(
                            keyBytes = kek,
                            iv = wrapIv,
                            ciphertext = wrappedDek,
                            aad = aadBytes,
                        )
                    } catch (ex: Exception) {
                        throw BackupRestoreException(
                            BackupVerificationStatus.WRONG_PASSWORD_OR_TAMPERED,
                            "Kata sandi backup salah atau metadata backup telah dimodifikasi.",
                            ex,
                        )
                    }
                }
                BackupKeyWrappingMode.ANDROID_KEYSTORE_LOCAL -> {
                    val provider = localKeyProvider ?: throw BackupRestoreException(
                        BackupVerificationStatus.WRONG_PASSWORD_OR_TAMPERED,
                        "Penyedia kunci Android Keystore perangkat tidak tersedia.",
                    )
                    val wrapIv = metadata.dekWrapIvBase64.orEmpty()
                    val wrappedDek = metadata.wrappedDekBase64.orEmpty()
                    try {
                        provider.decryptWithLocalMasterKey(
                            wrapped = LocalWrappedKey(ivBase64 = wrapIv, wrappedKeyBase64 = wrappedDek),
                            aad = aadBytes,
                        )
                    } catch (ex: Exception) {
                        throw BackupRestoreException(
                            BackupVerificationStatus.WRONG_PASSWORD_OR_TAMPERED,
                            "Gagal membuka kunci backup lokal perangkat: ${ex.message}",
                            ex,
                        )
                    }
                }
                else -> throw BackupRestoreException(
                    BackupVerificationStatus.INVALID_FORMAT,
                    "Metode pengamanan kunci '${metadata.keyWrappingMode}' tidak dikenali.",
                )
            }

            val compressedBytes = try {
                BackupCrypto.decryptAes256Gcm(
                    keyBytes = dek,
                    iv = payloadIv,
                    ciphertext = envelope.encryptedPayload,
                    aad = aadBytes,
                )
            } catch (ex: Exception) {
                throw BackupRestoreException(
                    BackupVerificationStatus.WRONG_PASSWORD_OR_TAMPERED,
                    "Verifikasi integritas enkripsi AES-256-GCM gagal. Data backup rusak atau telah diubah.",
                    ex,
                )
            }

            val snapshotBytes = try {
                gzipDecompress(compressedBytes)
            } catch (ex: Exception) {
                throw BackupRestoreException(
                    BackupVerificationStatus.CORRUPTED_CHECKSUM,
                    "Gagal mengekstrak data SQLite dari file backup yang terkompresi.",
                    ex,
                )
            }

            if (snapshotBytes.size.toLong() != metadata.snapshotSizeBytes) {
                throw BackupRestoreException(
                    BackupVerificationStatus.CORRUPTED_CHECKSUM,
                    "Ukuran snapshot database hasil dekripsi tidak cocok dengan metadata.",
                )
            }

            if (!BackupCrypto.verifySha256ConstantTime(snapshotBytes, metadata.payloadSha256)) {
                throw BackupRestoreException(
                    BackupVerificationStatus.CORRUPTED_CHECKSUM,
                    "Checksum SHA-256 database tidak cocok. File backup mungkin korup.",
                )
            }

            return snapshotBytes
        } finally {
            BackupCrypto.wipeChars(passwordCopy)
            BackupCrypto.wipeBytes(dek, kek)
        }
    }

    private fun assembleContainer(metadata: BackupMetadata, encryptedPayload: ByteArray): ByteArray {
        val metaJsonBytes = buildMetadataJson(metadata).toString().toByteArray(StandardCharsets.UTF_8)
        val out = ByteArrayOutputStream(
            MAGIC_BYTES.size + 4 + metaJsonBytes.size + encryptedPayload.size,
        )
        out.write(MAGIC_BYTES)
        out.write(ByteBuffer.allocate(4).putInt(metaJsonBytes.size).array())
        out.write(metaJsonBytes)
        out.write(encryptedPayload)
        return out.toByteArray()
    }

    private fun buildCanonicalAadBytes(metadata: BackupMetadata): ByteArray {
        val canonical = buildString {
            append(metadata.appName).append('|')
            append(metadata.institutionName).append('|')
            append(metadata.rw).append('|')
            append(metadata.kelurahan).append('|')
            append(metadata.backupFormatVersion).append('|')
            append(metadata.schemaVersion).append('|')
            append(metadata.createdAtEpochMillis).append('|')
            append(metadata.familyCount).append('|')
            append(metadata.participantCount).append('|')
            append(metadata.visitCount).append('|')
            append(metadata.tableCount).append('|')
            append(metadata.snapshotSizeBytes).append('|')
            append(metadata.compressedSizeBytes).append('|')
            append(metadata.encryptedPayloadSizeBytes).append('|')
            append(metadata.payloadSha256).append('|')
            append(metadata.encryptionAlgorithm).append('|')
            append(metadata.kdfAlgorithm).append('|')
            append(metadata.kdfIterations).append('|')
            append(metadata.keyWrappingMode)
        }
        return canonical.toByteArray(StandardCharsets.UTF_8)
    }

    private fun buildMetadataJson(metadata: BackupMetadata): JSONObject {
        return JSONObject().apply {
            put("appName", metadata.appName)
            put("institutionName", metadata.institutionName)
            put("rw", metadata.rw)
            put("kelurahan", metadata.kelurahan)
            put("backupFormatVersion", metadata.backupFormatVersion)
            put("schemaVersion", metadata.schemaVersion)
            put("createdAtEpochMillis", metadata.createdAtEpochMillis)
            put("createdAtIso", metadata.createdAtIso)
            put("familyCount", metadata.familyCount)
            put("participantCount", metadata.participantCount)
            put("visitCount", metadata.visitCount)
            put("tableCount", metadata.tableCount)
            put("snapshotSizeBytes", metadata.snapshotSizeBytes)
            put("compressedSizeBytes", metadata.compressedSizeBytes)
            put("encryptedPayloadSizeBytes", metadata.encryptedPayloadSizeBytes)
            put("payloadSha256", metadata.payloadSha256)
            put("encryptionAlgorithm", metadata.encryptionAlgorithm)
            put("kdfAlgorithm", metadata.kdfAlgorithm)
            put("kdfIterations", metadata.kdfIterations)
            put("keyWrappingMode", metadata.keyWrappingMode)
            put("saltBase64", metadata.saltBase64 ?: JSONObject.NULL)
            put("dekWrapIvBase64", metadata.dekWrapIvBase64 ?: JSONObject.NULL)
            put("wrappedDekBase64", metadata.wrappedDekBase64 ?: JSONObject.NULL)
            put("payloadIvBase64", metadata.payloadIvBase64)
            if (metadata.extraMetadata.isNotEmpty()) {
                put("extraMetadata", JSONObject(metadata.extraMetadata))
            }
        }
    }

    private fun parseMetadataJson(rawJson: String): BackupMetadata {
        val obj = JSONObject(rawJson)
        val extraObj = obj.optJSONObject("extraMetadata")
        val extraMap = buildMap {
            if (extraObj != null) {
                val keys = extraObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    put(k, extraObj.optString(k, ""))
                }
            }
        }
        fun optNullableString(key: String): String? {
            if (!obj.has(key) || obj.isNull(key)) return null
            return obj.optString(key, "").takeIf { it.isNotEmpty() }
        }
        return BackupMetadata(
            appName = obj.getString("appName"),
            institutionName = obj.getString("institutionName"),
            rw = obj.getString("rw"),
            kelurahan = obj.getString("kelurahan"),
            backupFormatVersion = obj.getInt("backupFormatVersion"),
            schemaVersion = obj.getInt("schemaVersion"),
            createdAtEpochMillis = obj.getLong("createdAtEpochMillis"),
            createdAtIso = obj.getString("createdAtIso"),
            familyCount = obj.getInt("familyCount"),
            participantCount = obj.getInt("participantCount"),
            visitCount = obj.getInt("visitCount"),
            tableCount = obj.getInt("tableCount"),
            snapshotSizeBytes = obj.getLong("snapshotSizeBytes"),
            compressedSizeBytes = obj.getLong("compressedSizeBytes"),
            encryptedPayloadSizeBytes = obj.getLong("encryptedPayloadSizeBytes"),
            payloadSha256 = obj.getString("payloadSha256"),
            encryptionAlgorithm = obj.getString("encryptionAlgorithm"),
            kdfAlgorithm = obj.getString("kdfAlgorithm"),
            kdfIterations = obj.getInt("kdfIterations"),
            keyWrappingMode = obj.getString("keyWrappingMode"),
            saltBase64 = optNullableString("saltBase64"),
            dekWrapIvBase64 = optNullableString("dekWrapIvBase64"),
            wrappedDekBase64 = optNullableString("wrappedDekBase64"),
            payloadIvBase64 = obj.getString("payloadIvBase64"),
            extraMetadata = extraMap,
        )
    }

    private fun gzipCompress(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gzip ->
            gzip.write(input)
        }
        return out.toByteArray()
    }

    private fun gzipDecompress(compressed: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gzip ->
            gzip.copyTo(out)
        }
        return out.toByteArray()
    }
}

data class EncodedBackupPackage(
    val bytes: ByteArray,
    val metadata: BackupMetadata,
)

data class DecodedBackupEnvelope(
    val metadata: BackupMetadata,
    val encryptedPayload: ByteArray,
    val totalFileSizeBytes: Long,
)
