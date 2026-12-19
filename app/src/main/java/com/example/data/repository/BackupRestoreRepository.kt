package com.example.data.repository

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.backup.BackupCreationResult
import com.example.core.backup.BackupCrypto
import com.example.core.backup.BackupFileHeaderInfo
import com.example.core.backup.BackupHostSummary
import com.example.core.backup.BackupKeyWrappingMode
import com.example.core.backup.BackupMetadata
import com.example.core.backup.BackupRestoreException
import com.example.core.backup.BackupVerificationReport
import com.example.core.backup.BackupVerificationStatus
import com.example.core.backup.LocalMasterKeyProvider
import com.example.core.backup.PosMawarBackupCodec
import com.example.core.backup.RestoreResult
import com.example.core.backup.SchemaCompatibility
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.HostDatabaseMigrations
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.DataTransferHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import java.io.File
import java.util.UUID

/**
 * Repositori Backup & Restore penuh database Host PosMawar (`.posmawar`).
 *
 * ATURAN KEAMANAN & INTEGRITAS:
 * 1. Hanya mencadangkan database Host (`posmawar_host.db`, seluruh 37 tabel). Database Client tidak disertakan.
 * 2. Snapshot SQLite diambil secara konsisten (`wal_checkpoint` + `VACUUM INTO`) dan diverifikasi integritasnya.
 * 3. Seluruh payload terenkripsi AES-256-GCM + checksum SHA-256 + derivasi kata sandi PBKDF2WithHmacSHA256
 *    agar portabel lintas perangkat tanpa bergantung AndroidKeyStore perangkat asal.
 * 4. Backup otomatis pre-restore lokal dibungkus kunci Android Keystore sebelum database ditimpa.
 * 5. Proses restore wajib melewati inspeksi, verifikasi, kompatibilitas skema, konfirmasi eksplisit,
 *    staging + migrasi tanpa `fallbackToDestructiveMigration`, serta rollback otomatis apabila gagal.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BackupRestoreRepository(
    private val databaseController: HostDatabaseController,
    private val localMasterKeyProvider: LocalMasterKeyProvider = AndroidKeyStoreMasterKeyProvider(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val appContext: Context
        get() = databaseController.applicationContext

    fun observeBackupRestoreHistory(): Flow<List<DataTransferHistoryEntity>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.syncSecurityDao().observeTransferHistoryByTypes(listOf("BACKUP", "RESTORE"))
        }
    }

    suspend fun getBackupRestoreHistory(): List<DataTransferHistoryEntity> {
        return databaseController.hostDatabase.syncSecurityDao()
            .getTransferHistoryByTypes(listOf("BACKUP", "RESTORE"))
    }

    suspend fun getLatestBackupHistory(): DataTransferHistoryEntity? {
        return databaseController.hostDatabase.syncSecurityDao()
            .getTransferHistoryByTypes(listOf("BACKUP"))
            .firstOrNull { it.status == "BERHASIL" }
    }

    suspend fun getLiveHostSummary(): BackupHostSummary {
        return databaseController.withExclusiveLock {
            val db = databaseController.hostDatabase
            val writableDb = db.openHelper.writableDatabase
            readLiveMetrics(writableDb, databaseController.hostDatabaseFile())
        }
    }

    /**
     * Membuat paket backup `.posmawar` penuh terenkripsi AES-256-GCM dan langsung memverifikasi
     * integritas kontainer + round-trip dekripsi + checksum sebelum dikembalikan ke pemanggil.
     */
    suspend fun createBackupPackage(
        password: CharArray,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ): BackupCreationResult {
        val passwordCopy = password.copyOf()
        val now = clock()
        val tempDir = File(appContext.cacheDir, "posmawar_backup_tmp").apply { mkdirs() }
        val tempSnapshotFile = File(tempDir, "snapshot_${UUID.randomUUID()}.db")

        return try {
            if (String(passwordCopy).trim().length < MIN_PASSWORD_LENGTH) {
                throw IllegalArgumentException(
                    "Kata sandi backup minimal $MIN_PASSWORD_LENGTH karakter untuk melindungi data warga.",
                )
            }

            val (snapshotBytes, snapshotSummary) = databaseController.withExclusiveLock {
                val db = databaseController.hostDatabase
                val writableDb = db.openHelper.writableDatabase
                captureConsistentSnapshot(
                    writableDb = writableDb,
                    sourceDbFile = databaseController.hostDatabaseFile(),
                    targetSnapshotFile = tempSnapshotFile,
                )
                val summary = verifySqliteFileIntegrity(
                    dbFile = tempSnapshotFile,
                    expectedMinTables = REQUIRED_HOST_TABLE_COUNT,
                )
                tempSnapshotFile.readBytes() to summary
            }

            val encoded = PosMawarBackupCodec.encodePasswordProtectedBackup(
                snapshotBytes = snapshotBytes,
                schemaVersion = snapshotSummary.schemaVersion,
                familyCount = snapshotSummary.familyCount,
                participantCount = snapshotSummary.participantCount,
                visitCount = snapshotSummary.visitCount,
                tableCount = snapshotSummary.tableCount,
                createdAtEpochMillis = now,
                password = passwordCopy,
                extraMetadata = buildMap {
                    actorDeviceId?.let { put("createdByDeviceId", it) }
                    actorUserId?.let { put("createdByUserId", it) }
                },
            )

            // Verifikasi mandiri file `.posmawar` yang baru dibuat sebelum dinyatakan siap disimpan
            val inspected = PosMawarBackupCodec.inspectHeader(encoded.bytes)
            val verifiedDecrypted = PosMawarBackupCodec.decryptSnapshot(
                envelope = inspected,
                password = passwordCopy,
            )
            if (!BackupCrypto.verifySha256ConstantTime(verifiedDecrypted, encoded.metadata.payloadSha256) ||
                verifiedDecrypted.size != snapshotBytes.size
            ) {
                throw BackupRestoreException(
                    BackupVerificationStatus.CORRUPTED_CHECKSUM,
                    "Verifikasi ulang file backup gagal sebelum disimpan.",
                )
            }

            BackupCreationResult(
                defaultFileName = PosMawarBackupCodec.buildSafeBackupFileName(now),
                bytes = encoded.bytes,
                metadata = encoded.metadata,
                totalFileSizeBytes = encoded.bytes.size.toLong(),
                verifiedBeforeReturn = true,
            )
        } finally {
            BackupCrypto.wipeChars(passwordCopy)
            deleteSqliteAndSidecars(tempSnapshotFile)
        }
    }

    suspend fun recordCompletedBackup(
        savedFileName: String,
        result: BackupCreationResult,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ) {
        val db = databaseController.hostDatabase
        val now = clock()
        val transferId = IdGenerator.newPermanentId("bkp")
        val meta = result.metadata
        val summaryLine = "Versi DB v${meta.schemaVersion} • ${meta.familyCount} keluarga • " +
            "${meta.participantCount} peserta • ${meta.visitCount} kunjungan • ${formatByteSize(result.totalFileSizeBytes)}"
        val detailNote = "Checksum SHA-256: ${meta.payloadSha256}\n" +
            "Enkripsi: ${meta.encryptionAlgorithm} (${meta.kdfAlgorithm}, ${meta.kdfIterations} iterasi)\n" +
            "Tabel dicadangkan: ${meta.tableCount} tabel Host"

        db.withTransaction {
            db.syncSecurityDao().insertDataTransferHistory(
                DataTransferHistoryEntity(
                    transferId = transferId,
                    transferType = "BACKUP",
                    fileFormat = "POSMAWAR",
                    fileName = savedFileName,
                    totalRows = meta.participantCount,
                    validRows = meta.familyCount,
                    invalidRows = 0,
                    duplicateRows = meta.visitCount,
                    savedRows = meta.tableCount,
                    skippedRows = meta.schemaVersion,
                    updatedRows = meta.backupFormatVersion,
                    filterSummary = summaryLine,
                    exportedColumns = detailNote,
                    errorDetails = "Ukuran file: ${result.totalFileSizeBytes} byte | Verifikasi: TERVERIFIKASI",
                    status = "BERHASIL",
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    createdAt = now,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "database_backup",
                    recordId = transferId,
                    action = DatabaseConstants.AuditAction.BACKUP,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = "Backup penuh database Host v${meta.schemaVersion} disimpan sebagai '$savedFileName'",
                    previousVersion = null,
                    newVersion = meta.schemaVersion.toLong(),
                    createdAt = now,
                ),
            )
        }
    }

    suspend fun recordFailedBackup(
        fileName: String,
        errorMessage: String,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ) {
        val db = databaseController.hostDatabase
        val now = clock()
        val transferId = IdGenerator.newPermanentId("bkp")
        runCatching {
            db.withTransaction {
                db.syncSecurityDao().insertDataTransferHistory(
                    DataTransferHistoryEntity(
                        transferId = transferId,
                        transferType = "BACKUP",
                        fileFormat = "POSMAWAR",
                        fileName = fileName,
                        totalRows = 0,
                        validRows = 0,
                        invalidRows = 0,
                        duplicateRows = 0,
                        savedRows = 0,
                        skippedRows = 0,
                        updatedRows = DatabaseConstants.BACKUP_FORMAT_VERSION,
                        filterSummary = "Backup dibatalkan atau gagal ditulis",
                        errorDetails = errorMessage,
                        status = "GAGAL",
                        actorUserId = actorUserId,
                        actorDeviceId = actorDeviceId,
                        createdAt = now,
                    ),
                )
                db.syncSecurityDao().insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "database_backup",
                        recordId = transferId,
                        action = DatabaseConstants.AuditAction.BACKUP,
                        actorUserId = actorUserId,
                        actorDeviceId = actorDeviceId,
                        summary = "Backup '$fileName' gagal: $errorMessage",
                        createdAt = now,
                    ),
                )
            }
        }
    }

    /**
     * Memeriksa header dan metadata file `.posmawar` tanpa membuka kunci payload terlebih dahulu.
     */
    fun inspectBackupHeader(
        fileName: String,
        rawBytes: ByteArray,
    ): BackupFileHeaderInfo {
        val envelope = PosMawarBackupCodec.inspectHeader(rawBytes)
        val schemaVersion = envelope.metadata.schemaVersion
        val (compat, compatMessage) = evaluateSchemaCompatibility(schemaVersion)
        return BackupFileHeaderInfo(
            fileName = fileName,
            metadata = envelope.metadata,
            totalFileSizeBytes = envelope.totalFileSizeBytes,
            requiresPassword = envelope.metadata.keyWrappingMode == BackupKeyWrappingMode.PASSWORD_PBKDF2_AES256GCM,
            schemaCompatibility = compat,
            compatibilityMessage = compatMessage,
        )
    }

    /**
     * Memverifikasi file backup secara menyeluruh:
     * 1. Format & metadata kontainer `.posmawar`.
     * 2. Kompatibilitas versi skema terhadap versi Host saat ini ([DatabaseConstants.HOST_DATABASE_VERSION]).
     * 3. Dekripsi AES-256-GCM + AAD menggunakan kata sandi backup (portabel lintas perangkat).
     * 4. Checksum SHA-256 & konsistensi jumlah tabel/data pada snapshot SQLite sementara.
     * 5. Simulasi dry-run migrasi pada staging copy apabila versi backup lebih lama dari versi aplikasi saat ini.
     */
    suspend fun verifyBackupPackage(
        fileName: String,
        rawBytes: ByteArray,
        password: CharArray,
    ): BackupVerificationReport {
        val passwordCopy = password.copyOf()
        val stagingDbName = "posmawar_verify_${UUID.randomUUID()}.db"
        val stagingDbFile = appContext.getDatabasePath(stagingDbName)

        return try {
            val envelope = PosMawarBackupCodec.inspectHeader(rawBytes)
            val meta = envelope.metadata
            val (compat, compatMessage) = evaluateSchemaCompatibility(meta.schemaVersion)

            if (compat == SchemaCompatibility.UNSUPPORTED_NEWER_VERSION ||
                compat == SchemaCompatibility.UNSUPPORTED_LEGACY_OR_GAP
            ) {
                throw BackupRestoreException(
                    BackupVerificationStatus.INCOMPATIBLE_SCHEMA,
                    compatMessage,
                )
            }

            val decryptedSnapshot = PosMawarBackupCodec.decryptSnapshot(
                envelope = envelope,
                password = passwordCopy,
            )

            stagingDbFile.parentFile?.mkdirs()
            stagingDbFile.writeBytes(decryptedSnapshot)

            val rawCheck = verifySqliteFileIntegrity(
                dbFile = stagingDbFile,
                expectedMinTables = meta.tableCount.coerceAtMost(REQUIRED_HOST_TABLE_COUNT),
            )
            if (rawCheck.schemaVersion != meta.schemaVersion) {
                throw BackupRestoreException(
                    BackupVerificationStatus.CORRUPTED_CHECKSUM,
                    "Versi skema internal SQLite (v${rawCheck.schemaVersion}) tidak cocok dengan metadata (v${meta.schemaVersion}).",
                )
            }
            if (rawCheck.familyCount != meta.familyCount ||
                rawCheck.participantCount != meta.participantCount ||
                rawCheck.visitCount != meta.visitCount
            ) {
                throw BackupRestoreException(
                    BackupVerificationStatus.CORRUPTED_CHECKSUM,
                    "Jumlah baris di SQLite tidak cocok dengan metadata backup.",
                )
            }

            // Dry-run buka melalui Room (menjalankan migrasi v1/v2/v3 -> v4 di salinan sementara jika lebih lama)
            var postMigrationSummary = rawCheck
            val stagingRoomDb = PosMawarHostDatabase.build(appContext, stagingDbName)
            try {
                val writable = stagingRoomDb.openHelper.writableDatabase
                verifyForeignKeysAndIntegrity(writable)
                postMigrationSummary = readLiveMetrics(writable, stagingDbFile)
            } finally {
                stagingRoomDb.close()
            }

            val note = if (compat == SchemaCompatibility.UPGRADABLE_OLDER_VERSION) {
                "Terverifikasi aman. Database v${meta.schemaVersion} siap dimigrasi otomatis ke v${DatabaseConstants.HOST_DATABASE_VERSION} tanpa menghapus data lama."
            } else {
                "Terverifikasi aman. Enkripsi AES-256-GCM, checksum SHA-256, dan integritas seluruh ${postMigrationSummary.tableCount} tabel valid."
            }

            BackupVerificationReport(
                fileName = fileName,
                metadata = meta,
                totalFileSizeBytes = rawBytes.size.toLong(),
                status = BackupVerificationStatus.VERIFIED,
                isChecksumVerified = true,
                isDecryptionVerified = true,
                isIntegrityVerified = true,
                schemaCompatibility = compat,
                targetSchemaVersion = DatabaseConstants.HOST_DATABASE_VERSION,
                actualFamilyCount = postMigrationSummary.familyCount,
                actualParticipantCount = postMigrationSummary.participantCount,
                actualVisitCount = postMigrationSummary.visitCount,
                actualTableCount = postMigrationSummary.tableCount,
                message = note,
            )
        } finally {
            BackupCrypto.wipeChars(passwordCopy)
            deleteDatabaseViaContextAndFiles(stagingDbName, stagingDbFile)
        }
    }

    /**
     * Menjalankan pemulihan database penuh secara atomik dan aman:
     * 1. Wajib memiliki laporan verifikasi valid dan konfirmasi eksplisit pengguna.
     * 2. Membuka salinan staging dan mengeksekusi migrasi resmi jika berasal dari versi lama.
     * 3. Membuat backup otomatis terenkripsi Android Keystore atas database saat ini sebelum ditimpa.
     * 4. Menutup DB Host -> menukar file DB -> membuka ulang DB -> memeriksa integritas & jumlah data.
     * 5. Jika langkah mana pun gagal, otomatis mengembalikan database ke backup pra-restore tanpa kehilangan data lama.
     */
    suspend fun executeRestore(
        fileName: String,
        rawBytes: ByteArray,
        password: CharArray,
        verificationReport: BackupVerificationReport,
        explicitConfirmed: Boolean,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
        beforeSwapCommitHookForTest: (() -> Unit)? = null,
        duringSwapFailureHookForTest: (() -> Unit)? = null,
    ): RestoreResult {
        if (!explicitConfirmed) {
            throw IllegalStateException(
                "Restore dibatalkan karena belum ada konfirmasi eksplisit dari pengguna.",
            )
        }
        if (!verificationReport.isReadyForRestore) {
            throw BackupRestoreException(
                verificationReport.status,
                verificationReport.message,
            )
        }

        val passwordCopy = password.copyOf()
        val stagingDbName = "posmawar_restore_staging_${UUID.randomUUID()}.db"
        val stagingDbFile = appContext.getDatabasePath(stagingDbName)
        var safetyBackupFile: File? = null
        var restoreSucceededAndVerified = false

        return try {
            val envelope = PosMawarBackupCodec.inspectHeader(rawBytes)
            val sourceSchemaVersion = envelope.metadata.schemaVersion
            val (compat, compatMsg) = evaluateSchemaCompatibility(sourceSchemaVersion)
            if (compat == SchemaCompatibility.UNSUPPORTED_NEWER_VERSION ||
                compat == SchemaCompatibility.UNSUPPORTED_LEGACY_OR_GAP
            ) {
                throw BackupRestoreException(BackupVerificationStatus.INCOMPATIBLE_SCHEMA, compatMsg)
            }

            // 1. Dekripsi & cek SHA-256 ke staging file
            val decryptedSnapshot = PosMawarBackupCodec.decryptSnapshot(
                envelope = envelope,
                password = passwordCopy,
            )
            stagingDbFile.parentFile?.mkdirs()
            stagingDbFile.writeBytes(decryptedSnapshot)

            // 2. Jalankan migrasi resmi pada staging DB & cek foreign key + integrity sebelum menyentuh DB utama
            val stagedSummary: BackupHostSummary
            val stagingRoom = PosMawarHostDatabase.build(appContext, stagingDbName)
            try {
                val writable = stagingRoom.openHelper.writableDatabase
                verifyForeignKeysAndIntegrity(writable)
                stagedSummary = readLiveMetrics(writable, stagingDbFile)
                runCatching {
                    writable.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
                }
            } finally {
                stagingRoom.close()
            }

            if (stagedSummary.tableCount < REQUIRED_HOST_TABLE_COUNT) {
                throw BackupRestoreException(
                    BackupVerificationStatus.INTEGRITY_FAILED,
                    "Jumlah tabel pada hasil staging (${stagedSummary.tableCount}) tidak lengkap.",
                )
            }

            val stagedSingleFileBytes = stagingDbFile.readBytes()

            // 3. Eksekusi swap atomik dalam lock eksklusif + automatic pre-restore safety backup & rollback
            val completedAt = clock()
            val safetyPath = databaseController.withExclusiveLock {
                // Buat backup otomatis database live saat ini SEBELUM menimpa apa pun
                safetyBackupFile = createAutomaticPreRestoreSafetyBackup(completedAt)

                try {
                    beforeSwapCommitHookForTest?.invoke()

                    // Tutup seluruh koneksi Room ke posmawar_host.db
                    databaseController.closeHostDatabase()

                    val targetDbFile = databaseController.hostDatabaseFile()
                    targetDbFile.parentFile?.mkdirs()

                    // Bersihkan file WAL/SHM lama lalu tulis file DB ter-staging secara atomik
                    deleteSidecarsOnly(targetDbFile)
                    val tempWriteTarget = File(targetDbFile.parentFile, "${targetDbFile.name}.incoming")
                    tempWriteTarget.writeBytes(stagedSingleFileBytes)
                    if (targetDbFile.exists()) {
                        targetDbFile.delete()
                    }
                    if (!tempWriteTarget.renameTo(targetDbFile)) {
                        targetDbFile.writeBytes(stagedSingleFileBytes)
                        tempWriteTarget.delete()
                    }
                    deleteSidecarsOnly(targetDbFile)

                    duringSwapFailureHookForTest?.invoke()

                    // Buka ulang database Host dan verifikasi skema Room + integritas SQLite + jumlah data
                    val reopened = databaseController.reopenHostDatabase()
                    val writableReopened = reopened.openHelper.writableDatabase
                    verifyForeignKeysAndIntegrity(writableReopened)
                    val liveAfter = readLiveMetrics(writableReopened, targetDbFile)

                    if (liveAfter.familyCount != stagedSummary.familyCount ||
                        liveAfter.participantCount != stagedSummary.participantCount ||
                        liveAfter.visitCount != stagedSummary.visitCount
                    ) {
                        throw BackupRestoreException(
                            BackupVerificationStatus.INTEGRITY_FAILED,
                            "Verifikasi jumlah data pasca-restore gagal.",
                        )
                    }

                    // Tandai aman sebelum mencatat riwayat ke database yang baru dipulihkan
                    restoreSucceededAndVerified = true

                    recordCompletedRestore(
                        db = reopened,
                        fileName = fileName,
                        sourceSchemaVersion = sourceSchemaVersion,
                        restoredSchemaVersion = liveAfter.schemaVersion,
                        fileSizeBytes = rawBytes.size.toLong(),
                        checksumSha256 = envelope.metadata.payloadSha256,
                        familyCount = liveAfter.familyCount,
                        participantCount = liveAfter.participantCount,
                        visitCount = liveAfter.visitCount,
                        tableCount = liveAfter.tableCount,
                        safetyBackupName = safetyBackupFile?.name,
                        actorUserId = actorUserId,
                        actorDeviceId = actorDeviceId,
                        completedAt = completedAt,
                    )
                    safetyBackupFile?.absolutePath
                } catch (swapError: Throwable) {
                    // Rollback otomatis ke safety backup sebelum restore!
                    val rollbackOutcome = runCatching {
                        val safeFile = safetyBackupFile
                            ?: error("Backup otomatis pra-restore tidak ditemukan.")
                        rollbackFromAutomaticSafetyBackup(safeFile)
                    }
                    val reason = swapError.message ?: "kesalahan saat menukar file database"
                    if (rollbackOutcome.isSuccess) {
                        throw BackupRestoreException(
                            BackupVerificationStatus.INTEGRITY_FAILED,
                            "Restore gagal ($reason). Database otomatis dikembalikan utuh ke kondisi sebelum restore.",
                            swapError,
                        )
                    } else {
                        throw BackupRestoreException(
                            BackupVerificationStatus.INTEGRITY_FAILED,
                            "Restore gagal ($reason) dan rollback mengalami kendala: ${rollbackOutcome.exceptionOrNull()?.message}",
                            swapError,
                        )
                    }
                }
            }

            // Hanya bersihkan safety backup lama jika restore & verifikasi benar-benar berhasil
            if (restoreSucceededAndVerified) {
                pruneOlderSafetyBackups(keepCount = 3)
            }

            RestoreResult(
                fileName = fileName,
                sourceSchemaVersion = sourceSchemaVersion,
                restoredSchemaVersion = stagedSummary.schemaVersion,
                familyCount = stagedSummary.familyCount,
                participantCount = stagedSummary.participantCount,
                visitCount = stagedSummary.visitCount,
                tableCount = stagedSummary.tableCount,
                safetyBackupPath = safetyPath,
                completedAtEpochMillis = completedAt,
                message = buildRestoreSuccessMessage(
                    fileName = fileName,
                    sourceVersion = sourceSchemaVersion,
                    restoredVersion = stagedSummary.schemaVersion,
                    summary = stagedSummary,
                ),
            )
        } finally {
            BackupCrypto.wipeChars(passwordCopy)
            deleteDatabaseViaContextAndFiles(stagingDbName, stagingDbFile)
        }
    }

    private fun createAutomaticPreRestoreSafetyBackup(timestamp: Long): File {
        val safetyDir = File(appContext.noBackupFilesDir, SAFETY_BACKUP_DIR_NAME).apply { mkdirs() }
        val safetySnapshotTmp = File(appContext.cacheDir, "safety_snap_${UUID.randomUUID()}.db")
        return try {
            val db = databaseController.hostDatabase
            val writableDb = db.openHelper.writableDatabase
            captureConsistentSnapshot(
                writableDb = writableDb,
                sourceDbFile = databaseController.hostDatabaseFile(),
                targetSnapshotFile = safetySnapshotTmp,
            )
            val summary = verifySqliteFileIntegrity(safetySnapshotTmp, expectedMinTables = 1)
            val snapshotBytes = safetySnapshotTmp.readBytes()
            val encoded = PosMawarBackupCodec.encodeLocalKeystoreSafetyBackup(
                snapshotBytes = snapshotBytes,
                schemaVersion = summary.schemaVersion,
                familyCount = summary.familyCount,
                participantCount = summary.participantCount,
                visitCount = summary.visitCount,
                tableCount = summary.tableCount,
                createdAtEpochMillis = timestamp,
                localKeyProvider = localMasterKeyProvider,
            )
            val outFile = File(safetyDir, "auto_pre_restore_${timestamp}_${UUID.randomUUID().toString().take(6)}.posmawar")
            outFile.writeBytes(encoded.bytes)
            outFile
        } finally {
            deleteSqliteAndSidecars(safetySnapshotTmp)
        }
    }

    private fun rollbackFromAutomaticSafetyBackup(safetyBackupFile: File) {
        val rawSafetyBytes = safetyBackupFile.readBytes()
        val envelope = PosMawarBackupCodec.inspectHeader(rawSafetyBytes)
        val preRestoreBytes = PosMawarBackupCodec.decryptSnapshot(
            envelope = envelope,
            localKeyProvider = localMasterKeyProvider,
        )

        databaseController.closeHostDatabase()
        val targetDbFile = databaseController.hostDatabaseFile()
        targetDbFile.parentFile?.mkdirs()
        deleteSidecarsOnly(targetDbFile)
        targetDbFile.writeBytes(preRestoreBytes)
        deleteSidecarsOnly(targetDbFile)

        val reopened = databaseController.reopenHostDatabase()
        val writable = reopened.openHelper.writableDatabase
        verifyForeignKeysAndIntegrity(writable)
    }

    private suspend fun recordCompletedRestore(
        db: PosMawarHostDatabase,
        fileName: String,
        sourceSchemaVersion: Int,
        restoredSchemaVersion: Int,
        fileSizeBytes: Long,
        checksumSha256: String,
        familyCount: Int,
        participantCount: Int,
        visitCount: Int,
        tableCount: Int,
        safetyBackupName: String?,
        actorUserId: String?,
        actorDeviceId: String?,
        completedAt: Long,
    ) {
        val transferId = IdGenerator.newPermanentId("rst")
        val versionNote = if (sourceSchemaVersion == restoredSchemaVersion) {
            "Skema asal v$sourceSchemaVersion -> dipulihkan v$restoredSchemaVersion"
        } else {
            "Skema asal v$sourceSchemaVersion -> dimigrasi aman ke v$restoredSchemaVersion"
        }
        val summaryLine = "$versionNote • $familyCount keluarga • $participantCount peserta • $visitCount kunjungan"
        val details = buildString {
            appendLine("Checksum SHA-256: $checksumSha256")
            appendLine("Ukuran file: ${formatByteSize(fileSizeBytes)} ($fileSizeBytes byte)")
            appendLine("Versi skema asal: v$sourceSchemaVersion")
            appendLine("Versi skema hasil restore: v$restoredSchemaVersion")
            appendLine("Tabel dipulihkan: $tableCount tabel Host")
            if (!safetyBackupName.isNullOrBlank()) {
                append("Backup pengaman otomatis pra-restore: $safetyBackupName")
            }
        }

        db.withTransaction {
            db.syncSecurityDao().insertDataTransferHistory(
                DataTransferHistoryEntity(
                    transferId = transferId,
                    transferType = "RESTORE",
                    fileFormat = "POSMAWAR",
                    fileName = fileName,
                    totalRows = participantCount,
                    validRows = familyCount,
                    invalidRows = 0,
                    duplicateRows = visitCount,
                    savedRows = tableCount,
                    skippedRows = sourceSchemaVersion,
                    updatedRows = restoredSchemaVersion,
                    filterSummary = summaryLine,
                    exportedColumns = details,
                    errorDetails = "Verifikasi: TERVERIFIKASI",
                    status = "BERHASIL",
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    createdAt = completedAt,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "database_restore",
                    recordId = transferId,
                    action = DatabaseConstants.AuditAction.RESTORE,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = "Restore penuh '$fileName' ($versionNote, $participantCount peserta, $visitCount kunjungan)",
                    previousVersion = sourceSchemaVersion.toLong(),
                    newVersion = restoredSchemaVersion.toLong(),
                    createdAt = completedAt,
                ),
            )
        }
    }

    private fun captureConsistentSnapshot(
        writableDb: SupportSQLiteDatabase,
        sourceDbFile: File,
        targetSnapshotFile: File,
    ) {
        targetSnapshotFile.parentFile?.mkdirs()
        deleteSqliteAndSidecars(targetSnapshotFile)

        runCatching {
            writableDb.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
        }

        var vacuumSucceeded = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            val escapedPath = targetSnapshotFile.absolutePath.replace("'", "''")
            val vacuumResult = runCatching {
                writableDb.execSQL("VACUUM INTO '$escapedPath'")
            }
            if (vacuumResult.isSuccess && targetSnapshotFile.exists() && targetSnapshotFile.length() > 0L) {
                vacuumSucceeded = true
            }
        }

        if (!vacuumSucceeded) {
            runCatching {
                writableDb.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
            }
            require(sourceDbFile.exists() && sourceDbFile.length() > 0L) {
                "File database Host utama tidak ditemukan untuk dicadangkan."
            }
            sourceDbFile.copyTo(targetSnapshotFile, overwrite = true)
        }
    }

    private fun verifySqliteFileIntegrity(
        dbFile: File,
        expectedMinTables: Int,
    ): BackupHostSummary {
        if (!dbFile.exists() || dbFile.length() < 100L) {
            throw BackupRestoreException(
                BackupVerificationStatus.INVALID_FORMAT,
                "Snapshot database SQLite kosong atau tidak valid.",
            )
        }
        val rawDb = runCatching {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        }.getOrElse { ex ->
            throw BackupRestoreException(
                BackupVerificationStatus.INTEGRITY_FAILED,
                "File tidak dapat dibuka sebagai database SQLite yang valid: ${ex.message}",
                ex,
            )
        }

        return try {
            rawDb.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                val result = if (cursor.moveToFirst()) cursor.getString(0) else ""
                if (!result.equals("ok", ignoreCase = true)) {
                    throw BackupRestoreException(
                        BackupVerificationStatus.INTEGRITY_FAILED,
                        "SQLite integrity_check gagal: $result",
                    )
                }
            }
            rawDb.rawQuery("PRAGMA foreign_key_check", null).use { cursor ->
                if (cursor.moveToFirst()) {
                    val tbl = cursor.getString(0)
                    val parent = cursor.getString(2)
                    throw BackupRestoreException(
                        BackupVerificationStatus.INTEGRITY_FAILED,
                        "Ditemukan pelanggaran relasi foreign key pada tabel '$tbl' -> '$parent'.",
                    )
                }
            }

            val tableCount = countUserTables(rawDb)
            if (tableCount < expectedMinTables) {
                throw BackupRestoreException(
                    BackupVerificationStatus.INTEGRITY_FAILED,
                    "Struktur tabel backup tidak lengkap ($tableCount dari minimal $expectedMinTables tabel).",
                )
            }

            val familiesCount = safeCountTableRows(rawDb, "families")
            val participantsCount = safeCountTableRows(rawDb, "participants")
            val visitsCount = safeCountTableRows(rawDb, "visits")

            BackupHostSummary(
                familyCount = familiesCount,
                participantCount = participantsCount,
                visitCount = visitsCount,
                tableCount = tableCount,
                schemaVersion = rawDb.version,
                databaseSizeBytes = dbFile.length(),
            )
        } finally {
            rawDb.close()
        }
    }

    private fun verifyForeignKeysAndIntegrity(db: SupportSQLiteDatabase) {
        db.query("PRAGMA integrity_check").use { cursor ->
            val result = if (cursor.moveToFirst()) cursor.getString(0) else ""
            if (!result.equals("ok", ignoreCase = true)) {
                throw BackupRestoreException(
                    BackupVerificationStatus.INTEGRITY_FAILED,
                    "Pemeriksaan integritas database pasca-proses gagal: $result",
                )
            }
        }
        db.query("PRAGMA foreign_key_check").use { cursor ->
            if (cursor.moveToFirst()) {
                val tbl = cursor.getString(0)
                val parent = cursor.getString(2)
                throw BackupRestoreException(
                    BackupVerificationStatus.INTEGRITY_FAILED,
                    "Pelanggaran relasi foreign key pada '$tbl' -> '$parent'.",
                )
            }
        }
    }

    private fun readLiveMetrics(db: SupportSQLiteDatabase, dbFile: File): BackupHostSummary {
        val tableCount = countUserTables(db)
        return BackupHostSummary(
            familyCount = safeCountTableRows(db, "families"),
            participantCount = safeCountTableRows(db, "participants"),
            visitCount = safeCountTableRows(db, "visits"),
            tableCount = tableCount,
            schemaVersion = db.version,
            databaseSizeBytes = if (dbFile.exists()) dbFile.length() else 0L,
        )
    }

    private fun countUserTables(rawDb: SQLiteDatabase): Int {
        rawDb.rawQuery(USER_TABLES_COUNT_SQL, null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    private fun countUserTables(db: SupportSQLiteDatabase): Int {
        db.query(USER_TABLES_COUNT_SQL).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    private fun safeCountTableRows(rawDb: SQLiteDatabase, tableName: String): Int {
        return runCatching {
            rawDb.rawQuery("SELECT COUNT(*) FROM `$tableName`", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
        }.getOrDefault(0)
    }

    private fun safeCountTableRows(db: SupportSQLiteDatabase, tableName: String): Int {
        return runCatching {
            db.query("SELECT COUNT(*) FROM `$tableName`").use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
        }.getOrDefault(0)
    }

    private fun evaluateSchemaCompatibility(backupVersion: Int): Pair<SchemaCompatibility, String> {
        val currentVersion = DatabaseConstants.HOST_DATABASE_VERSION
        return when {
            backupVersion == currentVersion -> {
                SchemaCompatibility.EXACT_MATCH to
                    "Versi skema backup (v$backupVersion) sama persis dengan aplikasi saat ini (v$currentVersion)."
            }
            backupVersion > currentVersion -> {
                SchemaCompatibility.UNSUPPORTED_NEWER_VERSION to
                    "Versi database backup (v$backupVersion) lebih baru dari aplikasi saat ini (v$currentVersion). Pemulihan ditolak agar data tidak rusak; perbarui aplikasi terlebih dahulu."
            }
            HostDatabaseMigrations.isMigrationPathSupported(backupVersion, currentVersion) -> {
                SchemaCompatibility.UPGRADABLE_OLDER_VERSION to
                    "Versi database backup (v$backupVersion) lebih lama dari versi aplikasi (v$currentVersion) dan akan dimigrasi otomatis secara aman tanpa menghapus data lama."
            }
            else -> {
                SchemaCompatibility.UNSUPPORTED_LEGACY_OR_GAP to
                    "Jalur migrasi aman dari database v$backupVersion ke v$currentVersion tidak tersedia."
            }
        }
    }

    private fun buildRestoreSuccessMessage(
        fileName: String,
        sourceVersion: Int,
        restoredVersion: Int,
        summary: BackupHostSummary,
    ): String {
        val migNote = if (sourceVersion == restoredVersion) {
            "Versi DB v$restoredVersion"
        } else {
            "Dimigrasi aman v$sourceVersion -> v$restoredVersion"
        }
        return "Database berhasil dipulihkan dari '$fileName' ($migNote): " +
            "${summary.familyCount} keluarga, ${summary.participantCount} peserta, ${summary.visitCount} kunjungan."
    }

    private fun pruneOlderSafetyBackups(keepCount: Int) {
        val safetyDir = File(appContext.noBackupFilesDir, SAFETY_BACKUP_DIR_NAME)
        if (!safetyDir.exists()) return
        val files = safetyDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(keepCount).forEach { it.delete() }
    }

    private fun deleteDatabaseViaContextAndFiles(dbName: String, dbFile: File) {
        runCatching { appContext.deleteDatabase(dbName) }
        deleteSqliteAndSidecars(dbFile)
    }

    private fun deleteSqliteAndSidecars(dbFile: File) {
        deleteSidecarsOnly(dbFile)
        runCatching { if (dbFile.exists()) dbFile.delete() }
    }

    private fun deleteSidecarsOnly(dbFile: File) {
        listOf("-wal", "-shm", "-journal").forEach { suffix ->
            val sidecar = File("${dbFile.absolutePath}$suffix")
            runCatching { if (sidecar.exists()) sidecar.delete() }
        }
    }

    companion object {
        const val MIN_PASSWORD_LENGTH = 6
        const val REQUIRED_HOST_TABLE_COUNT = 40
        private const val SAFETY_BACKUP_DIR_NAME = "posmawar_safety_backups"
        private const val USER_TABLES_COUNT_SQL =
            "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata', 'room_master_table')"

        fun formatByteSize(bytes: Long): String {
            return when {
                bytes < 1024L -> "$bytes B"
                bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
                else -> "${"%.2f".format(bytes / (1024.0 * 1024.0))} MB"
            }
        }
    }
}
