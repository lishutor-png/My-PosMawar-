package com.example

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.backup.BackupRestoreException
import com.example.core.backup.BackupVerificationStatus
import com.example.core.backup.LocalMasterKeyProvider
import com.example.core.backup.LocalWrappedKey
import com.example.core.backup.PosMawarBackupCodec
import com.example.core.backup.SchemaCompatibility
import com.example.core.model.ParticipantCategory
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.ChildEntity
import com.example.data.local.host.entity.DataTransferHistoryEntity
import com.example.data.local.host.entity.DeviceEntity
import com.example.data.local.host.entity.DeviceRoleEntity
import com.example.data.local.host.entity.ElderlyEntity
import com.example.data.local.host.entity.ExaminationEntity
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.IdempotencyKeyEntity
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.MotherEntity
import com.example.data.local.host.entity.ParticipantCategoryHistoryEntity
import com.example.data.local.host.entity.ParticipantContactEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.data.local.host.entity.PermissionEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.PregnancyEntity
import com.example.data.local.host.entity.ServiceDetailEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.local.host.entity.SyncLogEntity
import com.example.data.local.host.entity.SyncQueueEntity
import com.example.data.local.host.entity.UserEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.data.local.host.entity.VisitEventEntity
import com.example.data.local.host.entity.VisitStationEntity
import com.example.data.repository.BackupRestoreRepository
import com.example.data.repository.ClientCacheRepository
import com.example.data.repository.ParticipantRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage4BBackupRestoreTest {

    private lateinit var context: Context
    private val createdManagers = mutableListOf<PosMawarDatabaseManager>()
    private val tempDbNames = mutableListOf<String>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cleanupSafetyDir()
    }

    @After
    fun tearDown() {
        createdManagers.forEach { mgr ->
            runCatching { mgr.closeHostDatabase() }
            runCatching { mgr.clientDatabase.close() }
            runCatching { context.deleteDatabase(mgr.databaseName) }
        }
        tempDbNames.forEach { name ->
            runCatching { context.deleteDatabase(name) }
        }
        cleanupSafetyDir()
    }

    private fun cleanupSafetyDir() {
        File(context.noBackupFilesDir, "posmawar_safety_backups").deleteRecursively()
        File(context.cacheDir, "posmawar_backup_tmp").deleteRecursively()
    }

    private fun newManager(name: String): PosMawarDatabaseManager {
        context.deleteDatabase(name)
        return PosMawarDatabaseManager.createIsolatedForTest(context, name).also {
            createdManagers.add(it)
        }
    }

    @Test
    fun `backup database kosong menghasilkan file posmawar valid dan terverifikasi`() = runTest {
        val manager = newManager("stage4b_empty_host.db")
        val repo = BackupRestoreRepository(manager, AndroidKeyStoreMasterKeyProvider("test_alias_empty"))

        val created = repo.createBackupPackage("SandiPosyandu2026".toCharArray())

        assertTrue(created.defaultFileName.startsWith("posmawar_backup_"))
        assertTrue(created.defaultFileName.endsWith(".posmawar"))
        assertTrue(created.verifiedBeforeReturn)
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, created.metadata.schemaVersion)
        assertEquals(com.example.data.repository.BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, created.metadata.tableCount)
        assertEquals(0, created.metadata.familyCount)
        assertEquals(0, created.metadata.participantCount)
        assertEquals(0, created.metadata.visitCount)
        assertEquals("AES-256-GCM", created.metadata.encryptionAlgorithm)
        assertEquals("PBKDF2WithHmacSHA256", created.metadata.kdfAlgorithm)

        val report = repo.verifyBackupPackage(
            fileName = created.defaultFileName,
            rawBytes = created.bytes,
            password = "SandiPosyandu2026".toCharArray(),
        )
        assertTrue(report.isReadyForRestore)
        assertEquals(BackupVerificationStatus.VERIFIED, report.status)
        assertEquals(com.example.data.repository.BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, report.actualTableCount)
    }

    @Test
    fun `backup penuh mengenkripsi seluruh 26 tabel host tanpa membocorkan nik nama maupun data client`() = runTest {
        val manager = newManager("stage4b_full_host.db")
        seedAll26HostTables(manager)
        // Tambahkan data cache pada database Client untuk memastikan DB Client tidak ikut dicadangkan
        val clientRepo = ClientCacheRepository(manager.clientDatabase)
        clientRepo.cacheHostSnapshots(
            families = emptyList(),
            participants = listOf(
                com.example.data.local.client.entity.ClientCachedParticipantEntity(
                    participantId = "psr_client_only",
                    familyId = null,
                    participantCode = "CL-ONLY-999",
                    fullName = "RahasiaClientOnlyTidakBolehDiHostBackup",
                    normalizedName = "rahasiaclientonlytidakbolehdiHostbackup",
                    birthDate = "2022-05-01",
                    primaryCategory = "BALITA",
                    address = "Cache Client",
                    version = 1L,
                    syncedAt = 1_700_000_000_000L,
                ),
            ),
            sessions = emptyList(),
        )

        val repo = BackupRestoreRepository(manager)
        val created = repo.createBackupPackage("MawarIndah#2026".toCharArray())

        // Pastikan nama file bebas dari PII (NIK, nama, info kesehatan)
        assertFalse(created.defaultFileName.contains("Siti", ignoreCase = true))
        assertFalse(created.defaultFileName.contains("337401"))

        // Pastikan seluruh isi payload terenkripsi AES-256-GCM (tidak ada string PII/klinis plaintext)
        val rawText = String(created.bytes, StandardCharsets.ISO_8859_1)
        assertFalse("Nama peserta tidak boleh muncul plaintext dalam file .posmawar", rawText.contains("Siti Rahmawati"))
        assertFalse("NIK peserta tidak boleh muncul plaintext dalam file .posmawar", rawText.contains("3374015001900007"))
        assertFalse("Catatan medis tidak boleh muncul plaintext dalam file .posmawar", rawText.contains("Tekanan darah normal trimester 2"))
        assertFalse("Kata sandi tidak boleh tersimpan plaintext", rawText.contains("MawarIndah#2026"))
        assertFalse("Database Client tidak boleh masuk backup Host", rawText.contains("RahasiaClientOnlyTidakBolehDiHostBackup"))

        assertEquals(1, created.metadata.familyCount)
        assertEquals(1, created.metadata.participantCount)
        assertEquals(1, created.metadata.visitCount)
        assertEquals(com.example.data.repository.BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, created.metadata.tableCount)
    }

    @Test
    fun `verifikasi backup menolak kata sandi salah file korup tamper metadata dan file non posmawar`() = runTest {
        val manager = newManager("stage4b_security_checks.db")
        seedAll26HostTables(manager)
        val repo = BackupRestoreRepository(manager)

        val validBackup = repo.createBackupPackage("KunciKuat99!".toCharArray())

        // 1. Kata sandi salah harus ditolak
        try {
            repo.verifyBackupPackage(
                fileName = validBackup.defaultFileName,
                rawBytes = validBackup.bytes,
                password = "KataSandiSalah".toCharArray(),
            )
            fail("Kata sandi salah seharusnya ditolak")
        } catch (ex: BackupRestoreException) {
            assertEquals(BackupVerificationStatus.WRONG_PASSWORD_OR_TAMPERED, ex.status)
        }

        // 2. Payload rusak / dimodifikasi 1 byte harus ditolak
        val corruptedPayload = validBackup.bytes.copyOf().apply {
            this[size - 12] = (this[size - 12].toInt() xor 0xFF).toByte()
        }
        try {
            repo.verifyBackupPackage(
                fileName = validBackup.defaultFileName,
                rawBytes = corruptedPayload,
                password = "KunciKuat99!".toCharArray(),
            )
            fail("File backup yang korup pada payload seharusnya ditolak")
        } catch (ex: BackupRestoreException) {
            assertEquals(BackupVerificationStatus.WRONG_PASSWORD_OR_TAMPERED, ex.status)
        }

        // 3. Modifikasi metadata plaintext (AAD protection) harus ditolak saat dekripsi
        val originalString = String(validBackup.bytes, StandardCharsets.UTF_8)
        val tamperedMetadataBytes = if (originalString.contains("\"participantCount\":1")) {
            val idx = findAsciiSubsequence(validBackup.bytes, "\"participantCount\":1".toByteArray())
            validBackup.bytes.copyOf().apply {
                // Ubah angka 1 menjadi 9 tanpa mengubah panjang byte agar JSON tetap valid
                this[idx + "\"participantCount\":".length] = '9'.code.toByte()
            }
        } else {
            fail("Metadata participantCount tidak ditemukan")
            return@runTest
        }
        try {
            repo.verifyBackupPackage(
                fileName = validBackup.defaultFileName,
                rawBytes = tamperedMetadataBytes,
                password = "KunciKuat99!".toCharArray(),
            )
            fail("Metadata yang dimodifikasi harus gagal autentikasi AAD AES-GCM")
        } catch (ex: BackupRestoreException) {
            assertEquals(BackupVerificationStatus.WRONG_PASSWORD_OR_TAMPERED, ex.status)
        }

        // 4. File terpotong harus ditolak
        val truncated = validBackup.bytes.copyOfRange(0, validBackup.bytes.size - 10)
        try {
            repo.verifyBackupPackage(
                fileName = validBackup.defaultFileName,
                rawBytes = truncated,
                password = "KunciKuat99!".toCharArray(),
            )
            fail("File backup terpotong seharusnya ditolak")
        } catch (ex: BackupRestoreException) {
            assertEquals(BackupVerificationStatus.CORRUPTED_CHECKSUM, ex.status)
        }

        // 5. File bukan format .posmawar (misalnya CSV biasa) harus ditolak
        val fakeFile = "Nama Peserta,Alamat\nBudi,Jl. Mawar".toByteArray()
        try {
            repo.inspectBackupHeader("bukan_backup.csv", fakeFile)
            fail("File non-posmawar harus ditolak")
        } catch (ex: BackupRestoreException) {
            assertEquals(BackupVerificationStatus.INVALID_FORMAT, ex.status)
        }
    }

    @Test
    fun `restore lintas perangkat berhasil memulihkan seluruh 26 tabel tanpa bergantung keystore perangkat asal dan db tetap bisa ditulis`() = runTest {
        // Perangkat A membuat backup
        val deviceAManager = newManager("stage4b_device_a.db")
        seedAll26HostTables(deviceAManager)
        val repoA = BackupRestoreRepository(
            databaseController = deviceAManager,
            localMasterKeyProvider = IsolatedDeviceKeyProvider("DEVICE_A_ONLY"),
        )
        val backupFromA = repoA.createBackupPackage("PindahHostBaru2026".toCharArray())

        // Perangkat B memiliki data sementara yang berbeda & penyedia kunci perangkat yang berbeda
        val deviceBManager = newManager("stage4b_device_b.db")
        ParticipantRepository(deviceBManager.hostDatabase).registerParticipant(
            fullName = "Peserta Sementara Device B",
            gender = "L",
            birthDate = "2024-01-01",
            category = ParticipantCategory.BALITA,
            address = "Jl. Melati",
        )

        val repoB = BackupRestoreRepository(
            databaseController = deviceBManager,
            localMasterKeyProvider = IsolatedDeviceKeyProvider("DEVICE_B_DIFFERENT"),
        )
        val verification = repoB.verifyBackupPackage(
            fileName = backupFromA.defaultFileName,
            rawBytes = backupFromA.bytes,
            password = "PindahHostBaru2026".toCharArray(),
        )
        assertTrue(verification.isReadyForRestore)

        // Tanpa konfirmasi eksplisit wajib ditolak
        try {
            repoB.executeRestore(
                fileName = backupFromA.defaultFileName,
                rawBytes = backupFromA.bytes,
                password = "PindahHostBaru2026".toCharArray(),
                verificationReport = verification,
                explicitConfirmed = false,
            )
            fail("Restore tanpa konfirmasi eksplisit harus ditolak")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message?.contains("konfirmasi eksplisit", ignoreCase = true) == true)
        }

        // Eksekusi restore di perangkat B
        val restoreResult = repoB.executeRestore(
            fileName = backupFromA.defaultFileName,
            rawBytes = backupFromA.bytes,
            password = "PindahHostBaru2026".toCharArray(),
            verificationReport = verification,
            explicitConfirmed = true,
        )

        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, restoreResult.sourceSchemaVersion)
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, restoreResult.restoredSchemaVersion)
        assertEquals(1, restoreResult.familyCount)
        assertEquals(1, restoreResult.participantCount)
        assertEquals(1, restoreResult.visitCount)

        // Verifikasi seluruh data & relasi dari perangkat A utuh di perangkat B
        val restoredDb = deviceBManager.hostDatabase
        val participant = restoredDb.identityDao().getActiveParticipantById("psr_4b_001")
        assertNotNull("ID permanen peserta harus utuh pasca restore", participant)
        assertEquals("Siti Rahmawati", participant!!.fullName)
        assertEquals("fam_4b_001", participant.familyId)

        val qrCodes = restoredDb.identityDao().getQrCodesForParticipant("psr_4b_001")
        assertEquals(1, qrCodes.size)
        assertEquals("POSMAWAR:PID:aabbccddeeff001122334455", qrCodes.first().qrToken)

        val visits = restoredDb.activityDao().getVisitsForParticipant("psr_4b_001")
        assertEquals(1, visits.size)

        val exams = restoredDb.examinationDao().getExaminationsForVisit("vis_4b_001")
        assertEquals(1, exams.size)
        assertEquals("Tekanan darah normal trimester 2", exams.first().summaryNote)

        val services = restoredDb.examinationDao().getServicesWithDetailsForVisit("vis_4b_001")
        assertEquals(1, services.size)
        assertEquals(1, services.first().details.size)

        val restoreHistory = repoB.getBackupRestoreHistory()
        assertTrue(restoreHistory.any { it.transferType == "RESTORE" && it.status == "BERHASIL" })

        // Pastikan database hasil restore tetap aktif dan dapat ditulis data baru
        val newlyAdded = ParticipantRepository(deviceBManager.hostDatabase).registerParticipant(
            fullName = "Peserta Baru Setelah Restore",
            gender = "P",
            birthDate = "2025-02-14",
            category = ParticipantCategory.BAYI,
            address = "Jl. Mawar Indah RW 04",
        )
        assertNotNull(deviceBManager.hostDatabase.identityDao().getActiveParticipantById(newlyAdded.participantId))
    }

    @Test
    fun `restore dari backup database versi v1 menjalankan migrasi aman ke v4 tanpa merusak data lama`() = runTest {
        // Buat database versi 1 secara manual, lalu kemas menjadi file `.posmawar` v1
        val v1DbName = "stage4b_legacy_v1_source.db"
        tempDbNames.add(v1DbName)
        context.deleteDatabase(v1DbName)
        val v1Bytes = createVersion1SqliteSnapshotBytes(v1DbName)

        val legacyV1Package = PosMawarBackupCodec.encodePasswordProtectedBackup(
            snapshotBytes = v1Bytes,
            schemaVersion = 1,
            familyCount = 1,
            participantCount = 1,
            visitCount = 1,
            tableCount = 24,
            createdAtEpochMillis = 1_700_000_000_000L,
            password = "LegacyV1Password".toCharArray(),
        )

        val liveManager = newManager("stage4b_target_v4_from_v1.db")
        val repo = BackupRestoreRepository(liveManager)

        val header = repo.inspectBackupHeader("posmawar_v1_lama.posmawar", legacyV1Package.bytes)
        assertEquals(SchemaCompatibility.UPGRADABLE_OLDER_VERSION, header.schemaCompatibility)

        val verification = repo.verifyBackupPackage(
            fileName = "posmawar_v1_lama.posmawar",
            rawBytes = legacyV1Package.bytes,
            password = "LegacyV1Password".toCharArray(),
        )
        assertTrue(verification.isReadyForRestore)
        assertEquals(SchemaCompatibility.UPGRADABLE_OLDER_VERSION, verification.schemaCompatibility)
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, verification.targetSchemaVersion)

        val restoreResult = repo.executeRestore(
            fileName = "posmawar_v1_lama.posmawar",
            rawBytes = legacyV1Package.bytes,
            password = "LegacyV1Password".toCharArray(),
            verificationReport = verification,
            explicitConfirmed = true,
        )

        assertEquals(1, restoreResult.sourceSchemaVersion)
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, restoreResult.restoredSchemaVersion)
        assertEquals(com.example.data.repository.BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, restoreResult.tableCount)

        val migratedParticipant = liveManager.hostDatabase.identityDao().getActiveParticipantById("psr_v1_legacy")
        assertNotNull(migratedParticipant)
        assertEquals("Ibu Sari V1", migratedParticipant!!.fullName)
        assertEquals(1, liveManager.hostDatabase.identityDao().getCategoryHistory("psr_v1_legacy").size)
        assertEquals(1, liveManager.hostDatabase.examinationDao().getExaminationsForVisit("vis_v1_legacy").size)

        val restoreHistory = repo.getBackupRestoreHistory().first { it.transferType == "RESTORE" }
        assertEquals(1, restoreHistory.skippedRows) // Skema asal v1
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, restoreHistory.updatedRows) // Skema hasil restore v5
    }

    @Test
    fun `restore versi database masa depan yang tidak kompatibel ditolak tanpa mengubah database aktif`() = runTest {
        val manager = newManager("stage4b_incompatible_version.db")
        seedAll26HostTables(manager)
        val repo = BackupRestoreRepository(manager)

        val created = repo.createBackupPackage("SandiUji99".toCharArray())
        // Kemas ulang snapshot dengan schemaVersion masa depan (v99)
        val env = PosMawarBackupCodec.inspectHeader(created.bytes)
        val rawSnapshot = PosMawarBackupCodec.decryptSnapshot(env, "SandiUji99".toCharArray())
        val futureBackup = PosMawarBackupCodec.encodePasswordProtectedBackup(
            snapshotBytes = rawSnapshot,
            schemaVersion = 99,
            familyCount = 1,
            participantCount = 1,
            visitCount = 1,
            tableCount = com.example.data.repository.BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT,
            createdAtEpochMillis = 1_750_000_000_000L,
            password = "SandiUji99".toCharArray(),
        )

        val header = repo.inspectBackupHeader("future_v99.posmawar", futureBackup.bytes)
        assertEquals(SchemaCompatibility.UNSUPPORTED_NEWER_VERSION, header.schemaCompatibility)

        try {
            repo.verifyBackupPackage("future_v99.posmawar", futureBackup.bytes, "SandiUji99".toCharArray())
            fail("Versi database masa depan v99 seharusnya ditolak")
        } catch (ex: BackupRestoreException) {
            assertEquals(BackupVerificationStatus.INCOMPATIBLE_SCHEMA, ex.status)
        }

        // Database aktif tidak tersentuh
        assertNotNull(manager.hostDatabase.identityDao().getActiveParticipantById("psr_4b_001"))
    }

    @Test
    fun `kegagalan di tengah proses restore mengembalikan database otomatis ke backup pengaman tanpa kehilangan data lama`() = runTest {
        // Buat backup valid berisi "Peserta Dari Backup"
        val sourceManager = newManager("stage4b_rollback_source.db")
        ParticipantRepository(sourceManager.hostDatabase).registerParticipant(
            fullName = "Peserta Dari Backup",
            gender = "P",
            birthDate = "1995-03-12",
            category = ParticipantCategory.IBU_HAMIL,
            address = "Jl. Mawar Backup",
        )
        val sourceRepo = BackupRestoreRepository(sourceManager)
        val validBackup = sourceRepo.createBackupPackage("RollbackTest2026".toCharArray())

        // Siapkan perangkat target dengan data asli penting
        val targetManager = newManager("stage4b_rollback_target.db")
        val original = ParticipantRepository(targetManager.hostDatabase).registerParticipant(
            fullName = "Warga Asli Tidak Boleh Hilang",
            gender = "L",
            birthDate = "2023-09-09",
            category = ParticipantCategory.BALITA,
            address = "Jl. Manyaran Asli No. 1",
        )
        val targetRepo = BackupRestoreRepository(targetManager)
        val report = targetRepo.verifyBackupPackage(
            fileName = validBackup.defaultFileName,
            rawBytes = validBackup.bytes,
            password = "RollbackTest2026".toCharArray(),
        )
        assertTrue(report.isReadyForRestore)

        // Simulasikan kegagalan tepat setelah swap file DB dilakukan
        try {
            targetRepo.executeRestore(
                fileName = validBackup.defaultFileName,
                rawBytes = validBackup.bytes,
                password = "RollbackTest2026".toCharArray(),
                verificationReport = report,
                explicitConfirmed = true,
                duringSwapFailureHookForTest = {
                    throw IOException("Simulasi gangguan I/O saat memulihkan database")
                },
            )
            fail("Simulasi kegagalan restore seharusnya melempar BackupRestoreException")
        } catch (ex: BackupRestoreException) {
            assertEquals(BackupVerificationStatus.INTEGRITY_FAILED, ex.status)
            assertTrue(ex.message.contains("otomatis dikembalikan", ignoreCase = true))
        }

        // Pastikan data asli pulih 100% dan tidak tertimpa data backup yang gagal
        val activeAfterRollback = targetManager.hostDatabase.identityDao().getAllActiveParticipants()
        assertEquals(1, activeAfterRollback.size)
        assertEquals(original.participantId, activeAfterRollback.first().participantId)
        assertEquals("Warga Asli Tidak Boleh Hilang", activeAfterRollback.first().fullName)

        // Pastikan file safety backup pra-restore tetap ada karena restore gagal diverifikasi
        val safetyDir = File(context.noBackupFilesDir, "posmawar_safety_backups")
        assertTrue(safetyDir.exists() && (safetyDir.listFiles()?.isNotEmpty() == true))
    }

    private suspend fun seedAll26HostTables(manager: PosMawarDatabaseManager) {
        val db = manager.hostDatabase
        val now = 1_710_000_000_000L

        db.managementDao().insertUser(
            UserEntity(
                userId = "usr_4b_001",
                username = "ketua_rw04",
                fullName = "Ketua Posyandu Mawar",
                roleCode = "KETUA_POSYANDU",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.managementDao().insertDevice(
            DeviceEntity(
                deviceId = "dev_4b_001",
                deviceIdentifier = "ANDROID-HOST-01",
                deviceName = "Tablet PosMawar Host",
                deviceMode = "HOST",
                assignedUserId = "usr_4b_001",
                isTrusted = true,
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.managementDao().insertDeviceRole(
            DeviceRoleEntity(
                deviceRoleId = "drl_4b_001",
                deviceId = "dev_4b_001",
                userId = "usr_4b_001",
                roleCode = "KETUA_POSYANDU",
                grantedAt = now,
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.managementDao().insertPermissions(
            listOf(
                PermissionEntity(
                    permissionId = "prm_4b_001",
                    permissionCode = "BACKUP_RESTORE",
                    roleCode = "KETUA_POSYANDU",
                    description = "Akses penuh backup & restore database",
                    createdAt = now,
                    updatedAt = now,
                ),
            ),
        )
        db.identityDao().insertFamilySafe(
            FamilyEntity(
                familyId = "fam_4b_001",
                familyCardNumber = "3374010203040001",
                headOfFamilyName = "Hendra Wijaya",
                address = "Jl. Mawar Indah No. 7",
                rt = "02",
                rw = "RW 04",
                village = "Kelurahan Manyaran",
                createdAt = now,
                updatedAt = now,
                createdByUserId = "usr_4b_001",
                updatedByUserId = "usr_4b_001",
            ),
        )
        db.identityDao().insertParticipantSafe(
            ParticipantEntity(
                participantId = "psr_4b_001",
                familyId = "fam_4b_001",
                participantCode = "PM-0001",
                nikNormalized = "3374015001900007",
                fullName = "Siti Rahmawati",
                normalizedName = "siti rahmawati",
                gender = "P",
                birthDate = "1992-08-14",
                primaryCategory = ParticipantCategory.IBU_HAMIL.name,
                address = "Jl. Mawar Indah No. 7",
                status = DatabaseConstants.ParticipantStatus.AKTIF,
                guardianName = "Hendra Wijaya",
                guardianRelationship = "Suami",
                registrationNote = "Kehamilan anak kedua",
                createdAt = now,
                updatedAt = now,
                createdByUserId = "usr_4b_001",
                updatedByUserId = "usr_4b_001",
            ),
        )
        db.identityDao().insertContact(
            ParticipantContactEntity(
                contactId = "cnt_4b_001",
                participantId = "psr_4b_001",
                contactType = "TELEPON",
                contactValue = "081234567890",
                isPrimary = true,
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.identityDao().insertParticipantQr(
            ParticipantQrEntity(
                qrId = "qr_4b_001",
                participantId = "psr_4b_001",
                qrToken = "POSMAWAR:PID:aabbccddeeff001122334455",
                isActive = true,
                issuedAt = now,
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.identityDao().insertCategoryHistory(
            ParticipantCategoryHistoryEntity(
                historyId = "cat_4b_001",
                participantId = "psr_4b_001",
                categoryCode = ParticipantCategory.IBU_HAMIL.name,
                effectiveFrom = now,
                changeReason = "Registrasi awal",
                isActive = true,
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.categoryDao().insertPregnancy(
            PregnancyEntity(
                pregnancyId = "prg_4b_001",
                participantId = "psr_4b_001",
                pregnancyOrder = 2,
                hphtDate = "2026-01-10",
                estimatedDueDate = "2026-10-17",
                pregnancyStatus = "AKTIF",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.categoryDao().insertMother(
            MotherEntity(
                motherId = "mth_4b_001",
                participantId = "psr_4b_001",
                maternalPhase = "HAMIL",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.categoryDao().insertChild(
            ChildEntity(
                childId = "chd_4b_001",
                participantId = "psr_4b_001",
                ageGroup = "BALITA",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.categoryDao().insertElderly(
            ElderlyEntity(
                elderlyId = "eld_4b_001",
                participantId = "psr_4b_001",
                independenceStatus = "MANDIRI",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.activityDao().insertSession(
            PosyanduSessionEntity(
                sessionId = "ses_4b_001",
                sessionCode = "2026-12-RW04",
                sessionDate = "2026-12-08",
                title = "Posyandu Desember",
                locationName = "Posyandu Mawar Indah RW 04",
                status = DatabaseConstants.SessionStatus.TERBUKA,
                openedByUserId = "usr_4b_001",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.activityDao().insertVisitSafe(
            VisitEntity(
                visitId = "vis_4b_001",
                sessionId = "ses_4b_001",
                participantId = "psr_4b_001",
                categoryAtVisit = ParticipantCategory.IBU_HAMIL.name,
                queueNumber = 1,
                visitStatus = DatabaseConstants.VisitStatus.SELESAI,
                arrivedAt = now,
                completedAt = now + 600_000L,
                recordedByUserId = "usr_4b_001",
                recordedDeviceId = "dev_4b_001",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.activityDao().insertVisitStation(
            VisitStationEntity(
                stationId = "stn_4b_001",
                visitId = "vis_4b_001",
                stationCode = "MEJA_2_PENGUKURAN",
                stationStatus = "SELESAI",
                handledByUserId = "usr_4b_001",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.activityDao().insertVisitEvent(
            VisitEventEntity(
                eventId = "evt_4b_001",
                visitId = "vis_4b_001",
                eventType = "CHECKIN",
                eventDetail = "Peserta datang tepat waktu",
                actorUserId = "usr_4b_001",
                actorDeviceId = "dev_4b_001",
                occurredAt = now,
                createdAt = now,
            ),
        )
        db.examinationDao().insertMeasurement(
            MeasurementEntity(
                measurementId = "msr_4b_001",
                visitId = "vis_4b_001",
                participantId = "psr_4b_001",
                measurementType = "WEIGHT_KG",
                valueNumeric = 61.2,
                unit = "kg",
                recordedAt = now,
                recordedByUserId = "usr_4b_001",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.examinationDao().insertExamination(
            ExaminationEntity(
                examinationId = "exm_4b_001",
                visitId = "vis_4b_001",
                participantId = "psr_4b_001",
                examCategory = "ANC",
                summaryNote = "Tekanan darah normal trimester 2",
                clinicalNote = "Disarankan lanjut Fe rutin",
                examinedAt = now,
                examinedByUserId = "usr_4b_001",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.examinationDao().insertService(
            ServiceEntity(
                serviceId = "srv_4b_001",
                visitId = "vis_4b_001",
                participantId = "psr_4b_001",
                serviceType = "TABLET_TAMBAH_DARAH",
                serviceStatus = "DIBERIKAN",
                providedAt = now,
                providedByUserId = "usr_4b_001",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.examinationDao().insertServiceDetail(
            ServiceDetailEntity(
                serviceDetailId = "svd_4b_001",
                serviceId = "srv_4b_001",
                detailKey = "dosis",
                detailValue = "30",
                unit = "tablet",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.syncSecurityDao().insertSyncQueue(
            SyncQueueEntity(
                queueId = "que_4b_001",
                targetDeviceId = "dev_4b_001",
                entityType = "VISIT",
                entityId = "vis_4b_001",
                operationType = "UPSERT",
                payloadJson = "{}",
                entityVersion = 1L,
                idempotencyKey = "idem_key_4b_001",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.syncSecurityDao().insertSyncLog(
            SyncLogEntity(
                syncLogId = "slg_4b_001",
                queueId = "que_4b_001",
                deviceId = "dev_4b_001",
                direction = "LOCAL",
                outcome = "SUCCESS",
                message = "Catatan sinkronisasi lokal",
                loggedAt = now,
            ),
        )
        db.syncSecurityDao().insertIdempotencyKey(
            IdempotencyKeyEntity(
                idempotencyKey = "idem_key_4b_001",
                operationType = "UPSERT",
                entityType = "VISIT",
                entityId = "vis_4b_001",
                sourceDeviceId = "dev_4b_001",
                createdAt = now,
            ),
        )
        db.syncSecurityDao().insertAuditLog(
            AuditLogEntity(
                auditId = "aud_4b_001",
                tableName = "participants",
                recordId = "psr_4b_001",
                action = DatabaseConstants.AuditAction.CREATE,
                actorUserId = "usr_4b_001",
                summary = "Seed seluruh 26 tabel untuk pengujian backup",
                createdAt = now,
            ),
        )
        db.syncSecurityDao().insertDataTransferHistory(
            DataTransferHistoryEntity(
                transferId = "imp_4b_001",
                transferType = "IMPORT",
                fileFormat = "XLSX",
                fileName = "seed.xlsx",
                totalRows = 1,
                validRows = 1,
                invalidRows = 0,
                duplicateRows = 0,
                savedRows = 1,
                skippedRows = 0,
                updatedRows = 0,
                status = "BERHASIL",
                createdAt = now,
            ),
        )
    }

    private fun createVersion1SqliteSnapshotBytes(dbName: String): ByteArray {
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createV1SchemaSql(db)
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    },
                )
                .build(),
        )
        return try {
            val db = helper.writableDatabase
            val now = 1_700_000_000_000L
            db.execSQL("INSERT INTO users VALUES ('usr_v1_leg', 'kader_v1', 'Kader Lama', 'KADER', NULL, 1, 0, NULL, NULL, $now, $now, NULL, NULL, 1)")
            db.execSQL("INSERT INTO families VALUES ('fam_v1_leg', '3374010101018888', 'Bapak Budi V1', 'Jl. Lama No. 2', '01', 'RW 04', 'Manyaran', NULL, 0, NULL, NULL, $now, $now, 'usr_v1_leg', 'usr_v1_leg', 1)")
            db.execSQL("INSERT INTO participants VALUES ('psr_v1_legacy', 'fam_v1_leg', 'PM-V1-88', '3374015505948888', 'Ibu Sari V1', 'ibu sari v1', 'P', '1991-04-04', 'IBU_HAMIL', 'Jl. Lama No. 2', 'AKTIF', 0, NULL, NULL, $now, $now, 'usr_v1_leg', 'usr_v1_leg', 1)")
            db.execSQL("INSERT INTO posyandu_sessions VALUES ('ses_v1_leg', '2025-11-RW04', '2025-11-10', 'Posyandu Lama', 'Posyandu Mawar Indah', 'SELESAI', 'usr_v1_leg', 0, NULL, NULL, $now, $now, 'usr_v1_leg', 'usr_v1_leg', 1)")
            db.execSQL("INSERT INTO visits VALUES ('vis_v1_legacy', 'ses_v1_leg', 'psr_v1_legacy', 'IBU_HAMIL', 1, 'SELESAI', $now, $now, 'usr_v1_leg', NULL, 0, NULL, NULL, $now, $now, 'usr_v1_leg', 'usr_v1_leg', 1)")
            db.execSQL("INSERT INTO examinations VALUES ('exm_v1_leg', 'vis_v1_legacy', 'psr_v1_legacy', 'KEHAMILAN', 'Riwayat V1 tetap utuh', $now, 'usr_v1_leg', 0, NULL, NULL, $now, $now, 'usr_v1_leg', 'usr_v1_leg', 1)")
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
            helper.close()
            dbFile.readBytes()
        } finally {
            helper.close()
        }
    }

    private fun createV1SchemaSql(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `families` (`family_id` TEXT NOT NULL, `family_card_number` TEXT, `head_of_family_name` TEXT NOT NULL, `address` TEXT NOT NULL, `rt` TEXT, `rw` TEXT NOT NULL, `village` TEXT NOT NULL, `notes` TEXT, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`family_id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_families_family_card_number` ON `families` (`family_card_number`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_families_head_of_family_name` ON `families` (`head_of_family_name`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_families_is_deleted` ON `families` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `participants` (`participant_id` TEXT NOT NULL, `family_id` TEXT, `participant_code` TEXT NOT NULL, `nik_normalized` TEXT, `full_name` TEXT NOT NULL, `normalized_name` TEXT NOT NULL, `gender` TEXT NOT NULL, `birth_date` TEXT NOT NULL, `primary_category` TEXT NOT NULL, `address` TEXT NOT NULL, `status` TEXT NOT NULL, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`participant_id`), FOREIGN KEY(`family_id`) REFERENCES `families`(`family_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_participants_participant_code` ON `participants` (`participant_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participants_family_id` ON `participants` (`family_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participants_nik_normalized` ON `participants` (`nik_normalized`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participants_normalized_name_birth_date` ON `participants` (`normalized_name`, `birth_date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participants_primary_category_is_deleted` ON `participants` (`primary_category`, `is_deleted`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participants_is_deleted` ON `participants` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `participant_contacts` (`contact_id` TEXT NOT NULL, `participant_id` TEXT NOT NULL, `contact_type` TEXT NOT NULL, `contact_value` TEXT NOT NULL, `contact_label` TEXT, `is_primary` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`contact_id`), FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_contacts_participant_id` ON `participant_contacts` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_contacts_participant_id_is_primary` ON `participant_contacts` (`participant_id`, `is_primary`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_contacts_is_deleted` ON `participant_contacts` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `participant_qr` (`qr_id` TEXT NOT NULL, `participant_id` TEXT NOT NULL, `qr_token` TEXT NOT NULL, `is_active` INTEGER NOT NULL, `issued_at` INTEGER NOT NULL, `revoked_at` INTEGER, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`qr_id`), FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_qr_participant_id` ON `participant_qr` (`participant_id`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_participant_qr_qr_token` ON `participant_qr` (`qr_token`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_qr_is_deleted` ON `participant_qr` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `pregnancies` (`pregnancy_id` TEXT NOT NULL, `participant_id` TEXT NOT NULL, `pregnancy_order` INTEGER NOT NULL, `hpht_date` TEXT, `estimated_due_date` TEXT, `pregnancy_status` TEXT NOT NULL, `risk_note` TEXT, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`pregnancy_id`), FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pregnancies_participant_id` ON `pregnancies` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pregnancies_is_deleted` ON `pregnancies` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `mothers` (`mother_id` TEXT NOT NULL, `participant_id` TEXT NOT NULL, `maternal_phase` TEXT NOT NULL, `delivery_date` TEXT, `breastfeeding_status` TEXT, `notes` TEXT, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`mother_id`), FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_mothers_participant_id` ON `mothers` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_mothers_is_deleted` ON `mothers` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `children` (`child_id` TEXT NOT NULL, `participant_id` TEXT NOT NULL, `mother_participant_id` TEXT, `age_group` TEXT NOT NULL, `birth_weight_grams` INTEGER, `birth_length_cm` REAL, `birth_order` INTEGER, `notes` TEXT, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`child_id`), FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`mother_participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_children_participant_id` ON `children` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_children_mother_participant_id` ON `children` (`mother_participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_children_is_deleted` ON `children` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `elderly` (`elderly_id` TEXT NOT NULL, `participant_id` TEXT NOT NULL, `independence_status` TEXT NOT NULL, `chronic_risk_summary` TEXT, `caregiver_contact_name` TEXT, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`elderly_id`), FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_elderly_participant_id` ON `elderly` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_elderly_is_deleted` ON `elderly` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `users` (`user_id` TEXT NOT NULL, `username` TEXT NOT NULL, `full_name` TEXT NOT NULL, `role_code` TEXT NOT NULL, `pin_hash` TEXT, `is_active` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`user_id`))")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_users_username` ON `users` (`username`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_users_role_code` ON `users` (`role_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_users_is_deleted` ON `users` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `devices` (`device_id` TEXT NOT NULL, `device_identifier` TEXT NOT NULL, `device_name` TEXT NOT NULL, `device_mode` TEXT NOT NULL, `assigned_user_id` TEXT, `last_known_ip` TEXT, `is_trusted` INTEGER NOT NULL, `last_seen_at` INTEGER, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`device_id`), FOREIGN KEY(`assigned_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_devices_device_identifier` ON `devices` (`device_identifier`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_devices_assigned_user_id` ON `devices` (`assigned_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_devices_is_deleted` ON `devices` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `device_roles` (`device_role_id` TEXT NOT NULL, `device_id` TEXT NOT NULL, `user_id` TEXT NOT NULL, `role_code` TEXT NOT NULL, `granted_at` INTEGER NOT NULL, `revoked_at` INTEGER, `is_active` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`device_role_id`), FOREIGN KEY(`device_id`) REFERENCES `devices`(`device_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_device_roles_device_id` ON `device_roles` (`device_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_device_roles_user_id` ON `device_roles` (`user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_device_roles_device_id_user_id_role_code` ON `device_roles` (`device_id`, `user_id`, `role_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_device_roles_is_deleted` ON `device_roles` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `permissions` (`permission_id` TEXT NOT NULL, `permission_code` TEXT NOT NULL, `role_code` TEXT NOT NULL, `description` TEXT NOT NULL, `is_allowed` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`permission_id`))")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_permissions_role_code_permission_code` ON `permissions` (`role_code`, `permission_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_permissions_permission_code` ON `permissions` (`permission_code`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `posyandu_sessions` (`session_id` TEXT NOT NULL, `session_code` TEXT NOT NULL, `session_date` TEXT NOT NULL, `title` TEXT NOT NULL, `location_name` TEXT NOT NULL, `status` TEXT NOT NULL, `opened_by_user_id` TEXT, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`session_id`), FOREIGN KEY(`opened_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_posyandu_sessions_session_code` ON `posyandu_sessions` (`session_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_posyandu_sessions_session_date` ON `posyandu_sessions` (`session_date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_posyandu_sessions_opened_by_user_id` ON `posyandu_sessions` (`opened_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_posyandu_sessions_is_deleted` ON `posyandu_sessions` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `visits` (`visit_id` TEXT NOT NULL, `session_id` TEXT NOT NULL, `participant_id` TEXT NOT NULL, `category_at_visit` TEXT NOT NULL, `queue_number` INTEGER NOT NULL, `visit_status` TEXT NOT NULL, `arrived_at` INTEGER NOT NULL, `completed_at` INTEGER, `recorded_by_user_id` TEXT, `recorded_device_id` TEXT, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`visit_id`), FOREIGN KEY(`session_id`) REFERENCES `posyandu_sessions`(`session_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`recorded_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`recorded_device_id`) REFERENCES `devices`(`device_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_session_id` ON `visits` (`session_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_participant_id` ON `visits` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_session_id_participant_id` ON `visits` (`session_id`, `participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_session_id_queue_number` ON `visits` (`session_id`, `queue_number`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_recorded_by_user_id` ON `visits` (`recorded_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_recorded_device_id` ON `visits` (`recorded_device_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_is_deleted` ON `visits` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `visit_stations` (`station_id` TEXT NOT NULL, `visit_id` TEXT NOT NULL, `station_code` TEXT NOT NULL, `station_status` TEXT NOT NULL, `handled_by_user_id` TEXT, `started_at` INTEGER, `finished_at` INTEGER, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`station_id`), FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`handled_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_stations_visit_id` ON `visit_stations` (`visit_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_stations_handled_by_user_id` ON `visit_stations` (`handled_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_stations_visit_id_station_code` ON `visit_stations` (`visit_id`, `station_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_stations_is_deleted` ON `visit_stations` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `visit_events` (`event_id` TEXT NOT NULL, `visit_id` TEXT NOT NULL, `event_type` TEXT NOT NULL, `event_detail` TEXT, `actor_user_id` TEXT, `actor_device_id` TEXT, `occurred_at` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `version` INTEGER NOT NULL, PRIMARY KEY(`event_id`), FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`actor_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`actor_device_id`) REFERENCES `devices`(`device_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_events_visit_id` ON `visit_events` (`visit_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_events_actor_user_id` ON `visit_events` (`actor_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_events_actor_device_id` ON `visit_events` (`actor_device_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_events_occurred_at` ON `visit_events` (`occurred_at`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `measurements` (`measurement_id` TEXT NOT NULL, `visit_id` TEXT NOT NULL, `participant_id` TEXT NOT NULL, `measurement_type` TEXT NOT NULL, `value_numeric` REAL, `value_text` TEXT, `unit` TEXT NOT NULL, `recorded_at` INTEGER NOT NULL, `recorded_by_user_id` TEXT, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`measurement_id`), FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`recorded_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_visit_id` ON `measurements` (`visit_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_participant_id` ON `measurements` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_recorded_by_user_id` ON `measurements` (`recorded_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_is_deleted` ON `measurements` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `examinations` (`examination_id` TEXT NOT NULL, `visit_id` TEXT NOT NULL, `participant_id` TEXT NOT NULL, `exam_category` TEXT NOT NULL, `summary_note` TEXT, `examined_at` INTEGER NOT NULL, `examined_by_user_id` TEXT, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`examination_id`), FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`examined_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_visit_id` ON `examinations` (`visit_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_participant_id` ON `examinations` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_examined_by_user_id` ON `examinations` (`examined_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_is_deleted` ON `examinations` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `services` (`service_id` TEXT NOT NULL, `visit_id` TEXT NOT NULL, `participant_id` TEXT NOT NULL, `service_type` TEXT NOT NULL, `service_status` TEXT NOT NULL, `provided_at` INTEGER NOT NULL, `provided_by_user_id` TEXT, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`service_id`), FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT, FOREIGN KEY(`provided_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_visit_id` ON `services` (`visit_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_participant_id` ON `services` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_provided_by_user_id` ON `services` (`provided_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_is_deleted` ON `services` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `service_details` (`service_detail_id` TEXT NOT NULL, `service_id` TEXT NOT NULL, `detail_key` TEXT NOT NULL, `detail_value` TEXT NOT NULL, `unit` TEXT, `is_deleted` INTEGER NOT NULL, `deleted_at` INTEGER, `deleted_by_user_id` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `created_by_user_id` TEXT, `updated_by_user_id` TEXT, `version` INTEGER NOT NULL, PRIMARY KEY(`service_detail_id`), FOREIGN KEY(`service_id`) REFERENCES `services`(`service_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_details_service_id` ON `service_details` (`service_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_details_service_id_detail_key` ON `service_details` (`service_id`, `detail_key`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_details_is_deleted` ON `service_details` (`is_deleted`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `sync_queue` (`queue_id` TEXT NOT NULL, `target_device_id` TEXT, `entity_type` TEXT NOT NULL, `entity_id` TEXT NOT NULL, `operation_type` TEXT NOT NULL, `payload_json` TEXT NOT NULL, `entity_version` INTEGER NOT NULL, `idempotency_key` TEXT NOT NULL, `status` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, `last_error` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`queue_id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_queue_status` ON `sync_queue` (`status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_queue_entity_type_entity_id` ON `sync_queue` (`entity_type`, `entity_id`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sync_queue_idempotency_key` ON `sync_queue` (`idempotency_key`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `sync_logs` (`sync_log_id` TEXT NOT NULL, `queue_id` TEXT, `device_id` TEXT, `direction` TEXT NOT NULL, `outcome` TEXT NOT NULL, `message` TEXT NOT NULL, `logged_at` INTEGER NOT NULL, PRIMARY KEY(`sync_log_id`), FOREIGN KEY(`queue_id`) REFERENCES `sync_queue`(`queue_id`) ON UPDATE CASCADE ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_logs_queue_id` ON `sync_logs` (`queue_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_logs_device_id` ON `sync_logs` (`device_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_logs_logged_at` ON `sync_logs` (`logged_at`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `audit_logs` (`audit_id` TEXT NOT NULL, `table_name` TEXT NOT NULL, `record_id` TEXT NOT NULL, `action` TEXT NOT NULL, `actor_user_id` TEXT, `actor_device_id` TEXT, `summary` TEXT NOT NULL, `previous_version` INTEGER, `new_version` INTEGER, `created_at` INTEGER NOT NULL, PRIMARY KEY(`audit_id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_table_name_record_id` ON `audit_logs` (`table_name`, `record_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_actor_user_id` ON `audit_logs` (`actor_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_created_at` ON `audit_logs` (`created_at`)")

        db.execSQL("CREATE TABLE IF NOT EXISTS `idempotency_keys` (`idempotency_key` TEXT NOT NULL, `operation_type` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `entity_id` TEXT NOT NULL, `source_device_id` TEXT, `response_hash` TEXT, `created_at` INTEGER NOT NULL, `expires_at` INTEGER, PRIMARY KEY(`idempotency_key`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_idempotency_keys_entity_type_entity_id` ON `idempotency_keys` (`entity_type`, `entity_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_idempotency_keys_created_at` ON `idempotency_keys` (`created_at`)")
    }

    private fun findAsciiSubsequence(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    /**
     * Mensimulasikan penyedia kunci Android Keystore perangkat terisolasi agar uji lintas-perangkat
     * membuktikan file `.posmawar` dari Perangkat A dapat dipulihkan pada Perangkat B tanpa berbagi keystore.
     */
    private class IsolatedDeviceKeyProvider(alias: String) : LocalMasterKeyProvider {
        private val delegate = AndroidKeyStoreMasterKeyProvider(alias)
        override fun encryptWithLocalMasterKey(plainDek: ByteArray, aad: ByteArray): LocalWrappedKey =
            delegate.encryptWithLocalMasterKey(plainDek, aad)
        override fun decryptWithLocalMasterKey(wrapped: LocalWrappedKey, aad: ByteArray): ByteArray =
            delegate.decryptWithLocalMasterKey(wrapped, aad)
    }
}
