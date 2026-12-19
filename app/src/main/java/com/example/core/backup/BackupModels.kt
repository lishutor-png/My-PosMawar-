package com.example.core.backup

import com.example.data.local.common.DatabaseConstants

enum class BackupVerificationStatus(val label: String) {
    VERIFIED("Terverifikasi Aman"),
    INVALID_FORMAT("Format File Tidak Dikenali"),
    CORRUPTED_CHECKSUM("File Rusak / Checksum Tidak Cocok"),
    WRONG_PASSWORD_OR_TAMPERED("Kata Sandi Salah atau Data Terubah"),
    INCOMPATIBLE_SCHEMA("Versi Database Tidak Kompatibel"),
    INTEGRITY_FAILED("Pemeriksaan Integritas SQLite Gagal"),
}

enum class SchemaCompatibility(val label: String) {
    EXACT_MATCH("Sesuai (Versi Sama)"),
    UPGRADABLE_OLDER_VERSION("Versi Lebih Lama (Dapat Dimigrasi Aman)"),
    UNSUPPORTED_NEWER_VERSION("Versi Lebih Baru (Perlu Pembaruan Aplikasi)"),
    UNSUPPORTED_LEGACY_OR_GAP("Jalur Migrasi Tidak Tersedia"),
}

object BackupKeyWrappingMode {
    const val PASSWORD_PBKDF2_AES256GCM = "PASSWORD_PBKDF2_AES256GCM"
    const val ANDROID_KEYSTORE_LOCAL = "ANDROID_KEYSTORE_LOCAL"
}

data class BackupMetadata(
    val appName: String = "PosMawar",
    val institutionName: String = "Posyandu Mawar Indah",
    val rw: String = "RW 04",
    val kelurahan: String = "Kelurahan Manyaran",
    val backupFormatVersion: Int = DatabaseConstants.BACKUP_FORMAT_VERSION,
    val schemaVersion: Int,
    val createdAtEpochMillis: Long,
    val createdAtIso: String,
    val familyCount: Int,
    val participantCount: Int,
    val visitCount: Int,
    val tableCount: Int,
    val snapshotSizeBytes: Long,
    val compressedSizeBytes: Long,
    val encryptedPayloadSizeBytes: Long,
    val payloadSha256: String,
    val encryptionAlgorithm: String = "AES-256-GCM",
    val kdfAlgorithm: String = "PBKDF2WithHmacSHA256",
    val kdfIterations: Int = 120_000,
    val keyWrappingMode: String,
    val saltBase64: String? = null,
    val dekWrapIvBase64: String? = null,
    val wrappedDekBase64: String? = null,
    val payloadIvBase64: String,
    val extraMetadata: Map<String, String> = emptyMap(),
)

data class BackupHostSummary(
    val familyCount: Int,
    val participantCount: Int,
    val visitCount: Int,
    val tableCount: Int,
    val schemaVersion: Int,
    val databaseSizeBytes: Long,
)

data class BackupCreationResult(
    val defaultFileName: String,
    val bytes: ByteArray,
    val metadata: BackupMetadata,
    val totalFileSizeBytes: Long,
    val verifiedBeforeReturn: Boolean,
)

data class BackupFileHeaderInfo(
    val fileName: String,
    val metadata: BackupMetadata,
    val totalFileSizeBytes: Long,
    val requiresPassword: Boolean,
    val schemaCompatibility: SchemaCompatibility,
    val compatibilityMessage: String,
)

data class BackupVerificationReport(
    val fileName: String,
    val metadata: BackupMetadata,
    val totalFileSizeBytes: Long,
    val status: BackupVerificationStatus,
    val isChecksumVerified: Boolean,
    val isDecryptionVerified: Boolean,
    val isIntegrityVerified: Boolean,
    val schemaCompatibility: SchemaCompatibility,
    val targetSchemaVersion: Int,
    val actualFamilyCount: Int,
    val actualParticipantCount: Int,
    val actualVisitCount: Int,
    val actualTableCount: Int,
    val message: String,
) {
    val isReadyForRestore: Boolean
        get() = status == BackupVerificationStatus.VERIFIED &&
            isChecksumVerified &&
            isDecryptionVerified &&
            isIntegrityVerified &&
            (schemaCompatibility == SchemaCompatibility.EXACT_MATCH ||
                schemaCompatibility == SchemaCompatibility.UPGRADABLE_OLDER_VERSION)
}

data class RestoreResult(
    val fileName: String,
    val sourceSchemaVersion: Int,
    val restoredSchemaVersion: Int,
    val familyCount: Int,
    val participantCount: Int,
    val visitCount: Int,
    val tableCount: Int,
    val safetyBackupPath: String?,
    val completedAtEpochMillis: Long,
    val message: String,
)

class BackupRestoreException(
    val status: BackupVerificationStatus,
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
