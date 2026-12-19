package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.client.ClientDatabaseMigrations
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.SafeMigration
import com.example.data.local.host.HostDatabaseMigrations
import com.example.data.local.host.PosMawarHostDatabase
import kotlinx.coroutines.flow.first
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
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarDatabaseMigrationTest {

    private lateinit var context: Context
    private lateinit var dbFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbFile = context.getDatabasePath("posmawar_migration_test.db")
        if (dbFile.exists()) {
            dbFile.delete()
        }
        dbFile.parentFile?.mkdirs()
    }

    @After
    fun tearDown() {
        if (dbFile.exists()) {
            dbFile.delete()
        }
    }

    @Test
    fun `migrasi v1 ke v2 mempertahankan data peserta relasi kunjungan dan pemeriksaan lama`() = runTest {
        createAndSeedVersion1Database(dbFile.name)

        // Buka database v1 menggunakan Room v2 + HostDatabaseMigrations.ALL_MIGRATIONS (tanpa destructive migration)
        val migratedDb = PosMawarHostDatabase.build(context, dbFile.name)
        try {
            val participant = migratedDb.identityDao().getActiveParticipantById("psr_v1_001")
            assertNotNull("Data peserta lama harus tetap ada setelah migrasi", participant)
            assertEquals("Siti Nurhaliza", participant!!.fullName)
            assertEquals("fam_v1_001", participant.familyId)

            val family = migratedDb.identityDao().getFamilyWithParticipants("fam_v1_001")
            assertNotNull("Relasi keluarga harus tetap utuh", family)
            assertEquals(1, family!!.participants.size)

            val visits = migratedDb.activityDao().getVisitsForParticipant("psr_v1_001")
            assertEquals("Relasi kunjungan peserta tidak boleh rusak", 1, visits.size)
            assertEquals("vis_v1_001", visits.first().visitId)

            val measurements = migratedDb.examinationDao().getMeasurementsForVisit("vis_v1_001")
            assertEquals("Data pengukuran lama harus tetap ada", 1, measurements.size)
            assertEquals(58.5, measurements.first().valueNumeric!!, 0.01)

            val examinations = migratedDb.examinationDao().getExaminationsForVisit("vis_v1_001")
            assertEquals("Data pemeriksaan lama harus tetap ada", 1, examinations.size)
            assertEquals("Pemeriksaan kehamilan trimester 2", examinations.first().summaryNote)

            val services = migratedDb.examinationDao().getServicesWithDetailsForVisit("vis_v1_001")
            assertEquals("Data layanan lama harus tetap ada", 1, services.size)
            assertEquals(1, services.first().details.size)

            val categoryHistory = migratedDb.identityDao().getCategoryHistory("psr_v1_001")
            assertEquals("Riwayat kategori awal harus ter-backfill pada migrasi v3", 1, categoryHistory.size)
            assertEquals("IBU_HAMIL", categoryHistory.first().categoryCode)

            val v1v2Logs = migratedDb.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v1_to_v2")
            assertEquals(1, v1v2Logs.size)
            val v2v3Logs = migratedDb.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v2_to_v3")
            assertEquals(1, v2v3Logs.size)
            val v3v4Logs = migratedDb.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v3_to_v4")
            assertEquals(1, v3v4Logs.size)
            assertEquals(null, participant.guardianRelationship)
        } finally {
            migratedDb.close()
        }
    }

    @Test
    fun `migrasi v2 ke v3 dan v4 menambahkan guardian_name guardian_relationship dan data_transfer_history tanpa merusak data lama`() = runTest {
        createAndSeedVersion1Database(dbFile.name)
        // Upgrade terlebih dahulu dari v1 ke v2 secara manual memakai MIGRATION_1_2
        val v2Helper = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        HostDatabaseMigrations.MIGRATION_1_2.migrate(db)
                    }
                },
            )
            .build()
            .let { FrameworkSQLiteOpenHelperFactory().create(it) }
        v2Helper.writableDatabase.close()
        v2Helper.close()

        // Upgrade ke v3 secara manual
        val v3Helper = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        HostDatabaseMigrations.MIGRATION_2_3.migrate(db)
                    }
                },
            )
            .build()
            .let { FrameworkSQLiteOpenHelperFactory().create(it) }
        v3Helper.writableDatabase.close()
        v3Helper.close()

        // Sekarang buka sebagai Room v4 -> menjalankan MIGRATION_3_4
        val v4Db = PosMawarHostDatabase.build(context, dbFile.name)
        try {
            val participant = v4Db.identityDao().getActiveParticipantById("psr_v1_001")
            assertNotNull(participant)
            assertEquals(null, participant!!.guardianName)
            assertEquals(null, participant.guardianRelationship)

            val history = v4Db.identityDao().getCategoryHistory("psr_v1_001")
            assertEquals(1, history.size)
            assertTrue(history.first().isActive)

            val visits = v4Db.activityDao().getVisitsForParticipant("psr_v1_001")
            assertEquals(1, visits.size)

            assertTrue(v4Db.syncSecurityDao().getTransferHistoryByType("IMPORT").isEmpty())
            val v3v4Logs = v4Db.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v3_to_v4")
            assertEquals(1, v3v4Logs.size)
            val v4v5Logs = v4Db.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v4_to_v5")
            assertEquals(1, v4v5Logs.size)
        } finally {
            v4Db.close()
        }
    }

    @Test
    fun `migrasi v4 ke v5 membuat roles user_permissions user_sessions seed 6 peran dan mempertahankan user lama`() = runTest {
        createAndSeedVersion1Database(dbFile.name)
        // Jalankan migrasi berurutan hingga v4 secara manual
        listOf(
            2 to HostDatabaseMigrations.MIGRATION_1_2,
            3 to HostDatabaseMigrations.MIGRATION_2_3,
            4 to HostDatabaseMigrations.MIGRATION_3_4,
        ).forEach { (targetVer, migration) ->
            val helper = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(targetVer) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            migration.migrate(db)
                        }
                    },
                )
                .build()
                .let { FrameworkSQLiteOpenHelperFactory().create(it) }
            helper.writableDatabase.close()
            helper.close()
        }

        // Buka sebagai Room v5 -> mengeksekusi MIGRATION_4_5 secara atomik
        val v5Db = PosMawarHostDatabase.build(context, dbFile.name)
        try {
            val legacyUser = v5Db.managementDao().getActiveUserByUsername("kader1")
            assertNotNull("Akun v1..v4 harus tetap ada setelah migrasi v5", legacyUser)
            assertEquals("Kader Mawar", legacyUser!!.fullName)
            assertEquals("KADER", legacyUser.roleCode)
            assertEquals(0, legacyUser.failedLoginAttempts)

            val seededRoles = v5Db.managementDao().getAllActiveRoles()
            assertEquals(6, seededRoles.size)
            assertTrue(seededRoles.any { it.roleCode == "KETUA_POSYANDU" && it.isSystemRole })
            assertTrue(seededRoles.any { it.roleCode == "KADER_LAYANAN" && it.isSystemRole })

            val ketuaPerms = v5Db.managementDao().getAllowedPermissionsForRole("KETUA_POSYANDU")
                .map { it.permissionCode }
                .toSet()
            assertTrue(ketuaPerms.contains("roles.manage"))
            assertTrue(ketuaPerms.contains("backup.restore"))

            val logs = v5Db.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v4_to_v5")
            assertEquals(1, logs.size)
        } finally {
            v5Db.close()
        }
    }

    @Test
    fun `migrasi v5 ke v6 menambah kolom sesi membuat session_cadres menormalisasi status lama dan seed izin sesi`() = runTest {
        createAndSeedVersion1Database(dbFile.name)
        listOf(
            2 to HostDatabaseMigrations.MIGRATION_1_2,
            3 to HostDatabaseMigrations.MIGRATION_2_3,
            4 to HostDatabaseMigrations.MIGRATION_3_4,
            5 to HostDatabaseMigrations.MIGRATION_4_5,
        ).forEach { (targetVer, migration) ->
            val helper = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(targetVer) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            migration.migrate(db)
                        }
                    },
                )
                .build()
                .let { FrameworkSQLiteOpenHelperFactory().create(it) }
            // Pada v5 tambahkan juga satu sesi berstatus legacy TERBUKA untuk memastikan normalisasi v5->v6
            if (targetVer == 5) {
                helper.writableDatabase.execSQL(
                    """
                    INSERT INTO `posyandu_sessions` (
                        session_id, session_code, session_date, title, location_name,
                        status, opened_by_user_id, is_deleted, deleted_at, deleted_by_user_id,
                        created_at, updated_at, created_by_user_id, updated_by_user_id, version
                    ) VALUES (
                        'ses_v5_legacy_open', 'SES-V5-OPEN', '2026-12-01', 'Sesi Lama Terbuka', 'Posyandu Mawar',
                        'TERBUKA', 'usr_v1_001', 0, NULL, NULL, 1700000000000, 1700000000000, 'usr_v1_001', 'usr_v1_001', 1
                    )
                    """.trimIndent(),
                )
            }
            helper.writableDatabase.close()
            helper.close()
        }

        // Buka sebagai Room v6 -> menjalankan MIGRATION_5_6
        val v6Db = PosMawarHostDatabase.build(context, dbFile.name)
        try {
            val closedLegacy = v6Db.activityDao().getActiveSessionById("ses_v1_001")
            assertNotNull(closedLegacy)
            assertEquals("CLOSED", closedLegacy!!.status)
            assertEquals("SEMUA", closedLegacy.targetCategoryScope)

            val openLegacy = v6Db.activityDao().getActiveSessionById("ses_v5_legacy_open")
            assertNotNull(openLegacy)
            assertEquals("OPEN", openLegacy!!.status)

            val visits = v6Db.activityDao().getVisitsForParticipant("psr_v1_001")
            assertEquals(1, visits.size)

            val adminPerms = v6Db.managementDao().getAllowedPermissionsForRole("ADMIN")
                .map { it.permissionCode }
                .toSet()
            assertTrue(adminPerms.contains("sessions.create"))
            assertTrue(adminPerms.contains("sessions.open"))
            assertTrue(adminPerms.contains("sessions.close"))
            assertTrue(adminPerms.contains("sessions.cancel"))
            assertTrue(adminPerms.contains("sessions.assign_cadres"))
            assertTrue(adminPerms.contains("sessions.view_history"))

            val kaderPerms = v6Db.managementDao().getAllowedPermissionsForRole("KADER_LAYANAN")
                .map { it.permissionCode }
                .toSet()
            assertTrue(kaderPerms.contains("sessions.view"))
            assertTrue(kaderPerms.contains("sessions.view_history"))
            assertFalse(kaderPerms.contains("sessions.open"))

            val logs = v6Db.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v5_to_v6")
            assertEquals(1, logs.size)
        } finally {
            v6Db.close()
        }
    }

    @Test
    fun `migrasi v6 ke v7 menambah kolom kunjungan membuat visit_leases dan seed izin kunjungan antrean`() = runTest {
        createAndSeedVersion1Database(dbFile.name)
        listOf(
            2 to HostDatabaseMigrations.MIGRATION_1_2,
            3 to HostDatabaseMigrations.MIGRATION_2_3,
            4 to HostDatabaseMigrations.MIGRATION_3_4,
            5 to HostDatabaseMigrations.MIGRATION_4_5,
            6 to HostDatabaseMigrations.MIGRATION_5_6,
        ).forEach { (targetVer, migration) ->
            val helper = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(targetVer) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            migration.migrate(db)
                        }
                    },
                )
                .build()
                .let { FrameworkSQLiteOpenHelperFactory().create(it) }
            if (targetVer == 6) {
                // Tambah sesi terbuka + kunjungan MENUNGGU versi v6 untuk uji backfill v6 -> v7
                helper.writableDatabase.execSQL(
                    """
                    INSERT INTO `posyandu_sessions` (
                        session_id, session_code, session_date, title, location_name,
                        status, opened_by_user_id, is_deleted, deleted_at, deleted_by_user_id,
                        created_at, updated_at, created_by_user_id, updated_by_user_id, version,
                        planned_start_time, planned_end_time, target_category_scope, notes,
                        person_in_charge_user_id, opened_at, closed_at, closed_by_user_id,
                        closing_note, closing_summary_json, cancelled_at, cancelled_by_user_id,
                        cancellation_reason
                    ) VALUES (
                        'ses_v6_open', 'SES-V6-OPEN', '2026-12-10', 'Sesi v6 Aktif', 'Balai RW 04',
                        'OPEN', 'usr_v1_001', 0, NULL, NULL, 1700000000000, 1700000000000, 'usr_v1_001', 'usr_v1_001', 1,
                        '08:00', '11:00', 'SEMUA', NULL, 'usr_v1_001', 1700000000000, NULL, NULL,
                        NULL, NULL, NULL, NULL, NULL
                    )
                    """.trimIndent(),
                )
                helper.writableDatabase.execSQL(
                    """
                    INSERT INTO `visits` (
                        visit_id, session_id, participant_id, category_at_visit, queue_number,
                        visit_status, arrived_at, completed_at, recorded_by_user_id, recorded_device_id,
                        is_deleted, deleted_at, deleted_by_user_id, created_at, updated_at,
                        created_by_user_id, updated_by_user_id, version
                    ) VALUES (
                        'vis_v6_waiting', 'ses_v6_open', 'psr_v1_001', 'IBU_HAMIL', 1,
                        'MENUNGGU', 1700000010000, NULL, 'usr_v1_001', NULL,
                        0, NULL, NULL, 1700000010000, 1700000010000, 'usr_v1_001', 'usr_v1_001', 1
                    )
                    """.trimIndent(),
                )
            }
            helper.writableDatabase.close()
            helper.close()
        }

        // Buka sebagai Room v7 -> mengeksekusi MIGRATION_6_7
        val v7Db = PosMawarHostDatabase.build(context, dbFile.name)
        try {
            val legacyCompleted = v7Db.activityDao().getActiveVisitById("vis_v1_001")
            assertNotNull("Kunjungan v1..v6 harus tetap utuh", legacyCompleted)
            assertEquals("COMPLETED", legacyCompleted!!.visitStatus)
            assertEquals("COMPLETED", legacyCompleted.currentStage)
            assertEquals("PM-V1-001", legacyCompleted.participantCode)

            val legacyWaiting = v7Db.activityDao().getActiveVisitById("vis_v6_waiting")
            assertNotNull(legacyWaiting)
            assertEquals("REGISTERED", legacyWaiting!!.visitStatus)
            assertEquals("ses_v6_open:psr_v1_001", legacyWaiting.activeRegistrationKey)
            assertEquals("PM-V1-001", legacyWaiting.participantCode)

            // Tabel baru visit_leases tersedia & queryable
            assertTrue(v7Db.activityDao().getActiveLeasesForSession("ses_v6_open").isEmpty())

            // Seed izin 7B-1 untuk peran sistem
            val pendaftaranPerms = v7Db.managementDao().getAllowedPermissionsForRole("KADER_PENDAFTARAN")
                .map { it.permissionCode }.toSet()
            assertTrue(pendaftaranPerms.contains("visits.register"))
            assertTrue(pendaftaranPerms.contains("visits.cancel"))
            assertTrue(pendaftaranPerms.contains("queues.view"))

            val ukurPerms = v7Db.managementDao().getAllowedPermissionsForRole("KADER_PENGUKURAN")
                .map { it.permissionCode }.toSet()
            assertTrue(ukurPerms.contains("visits.claim"))
            assertTrue(ukurPerms.contains("visits.release_claim"))
            assertTrue(ukurPerms.contains("queues.view"))
            assertFalse(ukurPerms.contains("visits.register"))
            assertFalse(ukurPerms.contains("queues.manage"))

            val ketuaPerms = v7Db.managementDao().getAllowedPermissionsForRole("KETUA_POSYANDU")
                .map { it.permissionCode }.toSet()
            assertTrue(ketuaPerms.contains("queues.manage"))

            val logs = v7Db.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v6_to_v7")
            assertEquals(1, logs.size)
        } finally {
            v7Db.close()
        }
    }

    @Test
    fun `migrasi v7 ke v8 memperluas measurements mempertahankan data lama dan seed izin pengukuran`() = runTest {
        createAndSeedVersion1Database(dbFile.name)
        listOf(
            2 to HostDatabaseMigrations.MIGRATION_1_2,
            3 to HostDatabaseMigrations.MIGRATION_2_3,
            4 to HostDatabaseMigrations.MIGRATION_3_4,
            5 to HostDatabaseMigrations.MIGRATION_4_5,
            6 to HostDatabaseMigrations.MIGRATION_5_6,
            7 to HostDatabaseMigrations.MIGRATION_6_7,
        ).forEach { (targetVer, migration) ->
            val helper = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(targetVer) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            migration.migrate(db)
                        }
                    },
                )
                .build()
                .let { FrameworkSQLiteOpenHelperFactory().create(it) }
            helper.writableDatabase.close()
            helper.close()
        }

        // Buka sebagai Room v8 -> mengeksekusi MIGRATION_7_8 secara atomik
        val v8Db = PosMawarHostDatabase.build(context, dbFile.name)
        try {
            val legacyMeasurements = v8Db.examinationDao().getMeasurementsForVisit("vis_v1_001")
            assertEquals("Data pengukuran v1..v7 harus tetap utuh setelah migrasi v8", 1, legacyMeasurements.size)
            val m = legacyMeasurements.first()
            assertEquals(58.5, m.valueNumeric!!, 0.01)
            assertEquals("ses_v1_001", m.sessionId)
            assertEquals("mgrp_vis_v1_001", m.measurementGroupId)
            assertEquals("IBU_HAMIL", m.categoryAtMeasurement)
            assertEquals("ACTIVE", m.recordStatus)
            assertTrue(m.measuredAt > 0L)
            assertFalse(m.confirmExtremeAcknowledged)

            val ukurPerms = v8Db.managementDao().getAllowedPermissionsForRole("KADER_PENGUKURAN")
                .map { it.permissionCode }.toSet()
            assertTrue(ukurPerms.contains("measurements.view"))
            assertTrue(ukurPerms.contains("measurements.create"))
            assertTrue(ukurPerms.contains("measurements.view_history"))
            assertFalse("Kader pengukuran tidak otomatis boleh koreksi setelah selesai tanpa izin edit", ukurPerms.contains("measurements.edit"))

            val periksaPerms = v8Db.managementDao().getAllowedPermissionsForRole("KADER_PEMERIKSAAN")
                .map { it.permissionCode }.toSet()
            assertTrue(periksaPerms.contains("measurements.view"))
            assertTrue(periksaPerms.contains("measurements.view_history"))
            assertFalse(periksaPerms.contains("measurements.create"))

            val daftarPerms = v8Db.managementDao().getAllowedPermissionsForRole("KADER_PENDAFTARAN")
                .map { it.permissionCode }.toSet()
            assertFalse(daftarPerms.contains("measurements.create"))
            assertFalse(daftarPerms.contains("measurements.edit"))

            val ketuaPerms = v8Db.managementDao().getAllowedPermissionsForRole("KETUA_POSYANDU")
                .map { it.permissionCode }.toSet()
            assertTrue(ketuaPerms.contains("measurements.view"))
            assertTrue(ketuaPerms.contains("measurements.create"))
            assertTrue(ketuaPerms.contains("measurements.edit"))
            assertTrue(ketuaPerms.contains("measurements.view_history"))

            val logs = v8Db.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v7_to_v8")
            assertEquals(1, logs.size)
        } finally {
            v8Db.close()
        }
    }

    @Test
    fun `migrasi v8 ke v9 memperluas examinations mempertahankan data lama dan memisahkan izin kader vs tenaga kesehatan`() = runTest {
        createAndSeedVersion1Database(dbFile.name)
        listOf(
            2 to HostDatabaseMigrations.MIGRATION_1_2,
            3 to HostDatabaseMigrations.MIGRATION_2_3,
            4 to HostDatabaseMigrations.MIGRATION_3_4,
            5 to HostDatabaseMigrations.MIGRATION_4_5,
            6 to HostDatabaseMigrations.MIGRATION_5_6,
            7 to HostDatabaseMigrations.MIGRATION_6_7,
            8 to HostDatabaseMigrations.MIGRATION_7_8,
        ).forEach { (targetVer, migration) ->
            val helper = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(targetVer) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            migration.migrate(db)
                        }
                    },
                )
                .build()
                .let { FrameworkSQLiteOpenHelperFactory().create(it) }
            helper.writableDatabase.close()
            helper.close()
        }

        // Buka sebagai Room v9 -> mengeksekusi MIGRATION_8_9 secara atomik
        val v9Db = PosMawarHostDatabase.build(context, dbFile.name)
        try {
            val legacyExam = v9Db.examinationDao().getExaminationById("exm_v1_001")
            assertNotNull("Data pemeriksaan v1..v8 harus tetap utuh setelah migrasi v9", legacyExam)
            assertEquals("vis_v1_001", legacyExam!!.visitId)
            assertEquals("Pemeriksaan kehamilan trimester 2", legacyExam.summaryNote)
            assertEquals("EXAMINED", legacyExam.workflowStatus)
            assertEquals("ACTIVE", legacyExam.recordStatus)
            assertEquals("NONE", legacyExam.referralStatus)

            val legacyMeasurements = v9Db.examinationDao().getMeasurementsForVisit("vis_v1_001")
            assertEquals(1, legacyMeasurements.size)

            val periksaPerms = v9Db.managementDao().getAllowedPermissionsForRole("KADER_PEMERIKSAAN")
                .map { it.permissionCode }.toSet()
            assertTrue(periksaPerms.contains("examinations.view"))
            assertTrue(periksaPerms.contains("examinations.create"))
            assertTrue(periksaPerms.contains("examinations.view_history"))
            assertTrue(periksaPerms.contains("examinations.record_observation"))
            assertFalse("Kader biasa tidak otomatis mendapat izin temuan klinis Nakes", periksaPerms.contains("examinations.record_clinical_finding"))
            assertFalse("Kader biasa tidak otomatis mendapat izin penilaian profesional Nakes", periksaPerms.contains("examinations.record_professional_assessment"))
            assertFalse("Kader biasa tidak otomatis mendapat izin tindak lanjut/rujukan Nakes", periksaPerms.contains("examinations.record_follow_up"))
            assertFalse("Kader pemeriksaan tidak otomatis boleh koreksi setelah selesai", periksaPerms.contains("examinations.edit"))

            val adminPerms = v9Db.managementDao().getAllowedPermissionsForRole("ADMIN")
                .map { it.permissionCode }.toSet()
            assertTrue(adminPerms.contains("examinations.record_observation"))
            assertFalse(adminPerms.contains("examinations.record_clinical_finding"))
            assertFalse(adminPerms.contains("examinations.record_professional_assessment"))
            assertFalse(adminPerms.contains("examinations.record_follow_up"))

            val ketuaPerms = v9Db.managementDao().getAllowedPermissionsForRole("KETUA_POSYANDU")
                .map { it.permissionCode }.toSet()
            assertTrue(ketuaPerms.contains("examinations.record_clinical_finding"))
            assertTrue(ketuaPerms.contains("examinations.record_professional_assessment"))
            assertTrue(ketuaPerms.contains("examinations.record_follow_up"))

            val logs = v9Db.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v8_to_v9")
            assertEquals(1, logs.size)
        } finally {
            v9Db.close()
        }
    }

    @Test
    fun `migrasi v9 ke v10 memperluas services membuat service_catalog seed 22 katalog dan izin meja layanan`() = runTest {
        createAndSeedVersion1Database(dbFile.name)
        listOf(
            2 to HostDatabaseMigrations.MIGRATION_1_2,
            3 to HostDatabaseMigrations.MIGRATION_2_3,
            4 to HostDatabaseMigrations.MIGRATION_3_4,
            5 to HostDatabaseMigrations.MIGRATION_4_5,
            6 to HostDatabaseMigrations.MIGRATION_5_6,
            7 to HostDatabaseMigrations.MIGRATION_6_7,
            8 to HostDatabaseMigrations.MIGRATION_7_8,
            9 to HostDatabaseMigrations.MIGRATION_8_9,
        ).forEach { (targetVer, migration) ->
            val helper = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(targetVer) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            migration.migrate(db)
                        }
                    },
                )
                .build()
                .let { FrameworkSQLiteOpenHelperFactory().create(it) }
            helper.writableDatabase.close()
            helper.close()
        }

        // Buka sebagai Room v10 -> mengeksekusi MIGRATION_9_10 secara atomik
        val v10Db = PosMawarHostDatabase.build(context, dbFile.name)
        try {
            val legacyServices = v10Db.serviceDao().getServicesWithDetailsForVisit("vis_v1_001")
            assertEquals("Data layanan v1..v9 harus tetap utuh setelah migrasi v10", 1, legacyServices.size)
            val svc = legacyServices.first().service
            assertEquals("srv_v1_001", svc.serviceId)
            assertEquals("COMPLETED", svc.serviceStatus)
            assertEquals("SERVICE_GIVEN", svc.recordingKind)
            assertEquals("ACTIVE", svc.recordStatus)
            assertEquals("ses_v1_001", svc.sessionId)
            assertEquals("IBU_HAMIL", svc.categoryAtService)
            assertEquals(1, legacyServices.first().details.size)

            val catalog = v10Db.serviceDao().getAllCatalogItems()
            assertEquals("MIGRATION_9_10 wajib mengisi 22 item katalog layanan awal Posyandu", 22, catalog.size)
            assertTrue(catalog.any { it.serviceCode == "BB_VITAMIN_SUPLEMEN" && it.requiresAuthorizedClinicalRole })
            assertTrue(catalog.any { it.serviceCode == "IH_PEMBERIAN_SUPLEMEN" && it.requiresAuthorizedClinicalRole })

            val layananPerms = v10Db.managementDao().getAllowedPermissionsForRole("KADER_LAYANAN")
                .map { it.permissionCode }.toSet()
            assertTrue(layananPerms.contains("services.view"))
            assertTrue(layananPerms.contains("services.create"))
            assertTrue(layananPerms.contains("services.complete"))
            assertTrue(layananPerms.contains("services.view_history"))
            assertTrue(layananPerms.contains("services.record_product"))
            assertTrue(layananPerms.contains("services.record_follow_up"))
            assertFalse("Kader layanan tidak otomatis mendapat izin kelola katalog", layananPerms.contains("services.manage_catalog"))

            val adminPerms = v10Db.managementDao().getAllowedPermissionsForRole("ADMIN")
                .map { it.permissionCode }.toSet()
            assertTrue(adminPerms.contains("services.manage_catalog"))
            assertTrue(adminPerms.contains("services.view_history"))

            val ketuaPerms = v10Db.managementDao().getAllowedPermissionsForRole("KETUA_POSYANDU")
                .map { it.permissionCode }.toSet()
            assertTrue(ketuaPerms.contains("services.manage_catalog"))
            assertTrue(ketuaPerms.contains("services.complete"))

            val logs = v10Db.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v9_to_v10")
            assertEquals(1, logs.size)
        } finally {
            v10Db.close()
        }
    }

    @Test
    fun `migrasi v10 ke v11 membuat tabel tindak lanjut rujukan seed 8 kategori dan izin tahap 7B5 tanpa merusak data lama`() = runTest {
        createAndSeedVersion1Database(dbFile.name)
        listOf(
            2 to HostDatabaseMigrations.MIGRATION_1_2,
            3 to HostDatabaseMigrations.MIGRATION_2_3,
            4 to HostDatabaseMigrations.MIGRATION_3_4,
            5 to HostDatabaseMigrations.MIGRATION_4_5,
            6 to HostDatabaseMigrations.MIGRATION_5_6,
            7 to HostDatabaseMigrations.MIGRATION_6_7,
            8 to HostDatabaseMigrations.MIGRATION_7_8,
            9 to HostDatabaseMigrations.MIGRATION_8_9,
            10 to HostDatabaseMigrations.MIGRATION_9_10,
        ).forEach { (targetVer, migration) ->
            val helper = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(targetVer) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            migration.migrate(db)
                        }
                    },
                )
                .build()
                .let { FrameworkSQLiteOpenHelperFactory().create(it) }
            helper.writableDatabase.close()
            helper.close()
        }

        // Buka sebagai Room v11 -> mengeksekusi MIGRATION_10_11 secara atomik
        val v11Db = PosMawarHostDatabase.build(context, dbFile.name)
        try {
            val participant = v11Db.identityDao().getActiveParticipantById("psr_v1_001")
            assertNotNull("Data peserta lama harus utuh setelah migrasi v11", participant)

            val legacyMeasurements = v11Db.examinationDao().getMeasurementsForVisit("vis_v1_001")
            assertEquals(1, legacyMeasurements.size)
            val legacyExams = v11Db.examinationDao().getExaminationsForVisit("vis_v1_001")
            assertEquals(1, legacyExams.size)
            val legacyServices = v11Db.serviceDao().getServicesWithDetailsForVisit("vis_v1_001")
            assertEquals(1, legacyServices.size)
            assertEquals(22, v11Db.serviceDao().getAllCatalogItems().size)

            val categories = v11Db.followUpDao().getAllCategories()
            assertEquals("MIGRATION_10_11 wajib mengisi 8 kategori tindak lanjut awal", 8, categories.size)
            assertTrue(categories.any { it.categoryCode == "KUNJUNGAN_RUMAH" && it.defaultActivityType == "HOME_VISIT" })
            assertTrue(categories.any { it.categoryCode == "RUJUKAN_PUSKESMAS" && it.defaultActivityType == "REFERRAL" })

            assertTrue(v11Db.followUpDao().getAllFollowUps().isEmpty())
            assertTrue(v11Db.followUpDao().getAllReferrals().isEmpty())

            val pelayananPerms = v11Db.managementDao().getAllowedPermissionsForRole("KADER_LAYANAN")
                .map { it.permissionCode }.toSet()
            assertTrue(pelayananPerms.contains("followups.view"))
            assertTrue(pelayananPerms.contains("followups.create"))
            assertTrue(pelayananPerms.contains("followups.update_status"))
            assertTrue(pelayananPerms.contains("referrals.create"))
            assertFalse("Kader layanan tidak otomatis boleh mengesahkan rujukan", pelayananPerms.contains("referrals.approve"))

            val adminPerms = v11Db.managementDao().getAllowedPermissionsForRole("ADMIN")
                .map { it.permissionCode }.toSet()
            assertTrue(adminPerms.contains("followups.edit"))
            assertTrue(adminPerms.contains("followups.assign"))
            assertFalse("Admin tidak otomatis boleh mengesahkan rujukan", adminPerms.contains("referrals.approve"))

            val ketuaPerms = v11Db.managementDao().getAllowedPermissionsForRole("KETUA_POSYANDU")
                .map { it.permissionCode }.toSet()
            assertTrue(ketuaPerms.contains("followups.cancel"))
            assertTrue(ketuaPerms.contains("referrals.approve"))
            assertTrue(ketuaPerms.contains("referrals.update_status"))

            val logs = v11Db.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v10_to_v11")
            assertEquals(1, logs.size)
        } finally {
            v11Db.close()
        }
    }

    @Test
    fun `migrasi v11 ke v12 memperluas kolom operasional tahap 7B6 tanpa merusak data lama dan menyemai izin default deny`() = runTest {
        createAndSeedVersion1Database(dbFile.name)
        listOf(
            2 to HostDatabaseMigrations.MIGRATION_1_2,
            3 to HostDatabaseMigrations.MIGRATION_2_3,
            4 to HostDatabaseMigrations.MIGRATION_3_4,
            5 to HostDatabaseMigrations.MIGRATION_4_5,
            6 to HostDatabaseMigrations.MIGRATION_5_6,
            7 to HostDatabaseMigrations.MIGRATION_6_7,
            8 to HostDatabaseMigrations.MIGRATION_7_8,
            9 to HostDatabaseMigrations.MIGRATION_8_9,
            10 to HostDatabaseMigrations.MIGRATION_9_10,
            11 to HostDatabaseMigrations.MIGRATION_10_11,
        ).forEach { (targetVer, migration) ->
            val helper = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(targetVer) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            migration.migrate(db)
                        }
                    },
                )
                .build()
                .let { FrameworkSQLiteOpenHelperFactory().create(it) }
            val writable = helper.writableDatabase
            if (targetVer == 11) {
                // Sisipkan 1 stasiun lama untuk memverifikasi backfill stage_disposition pada v11->v12
                val now = 1_700_000_000_500L
                writable.execSQL(
                    """
                    INSERT OR IGNORE INTO `visit_stations` (
                        station_id, visit_id, station_code, station_status, handled_by_user_id,
                        started_at, finished_at, is_deleted, deleted_at, deleted_by_user_id,
                        created_at, updated_at, created_by_user_id, updated_by_user_id, version,
                        session_id, stage_order, queue_number, queue_status, queued_at
                    ) VALUES (
                        'stn_v11_001', 'vis_v1_001', 'MEASUREMENT', 'COMPLETED', 'usr_v1_001',
                        $now, $now, 0, NULL, NULL,
                        $now, $now, 'usr_v1_001', 'usr_v1_001', 1,
                        'ses_v1_001', 2, 1, 'COMPLETED', $now
                    )
                    """.trimIndent(),
                )
            }
            writable.close()
            helper.close()
        }

        // Buka sebagai Room versi terkini -> mengeksekusi MIGRATION_11_12 dan MIGRATION_12_13 secara atomik
        val v12Db = PosMawarHostDatabase.build(context, dbFile.name)
        try {
            assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, v12Db.openHelper.readableDatabase.version)
            val participant = v12Db.identityDao().getActiveParticipantById("psr_v1_001")
            assertNotNull("Data peserta lama harus tetap utuh setelah migrasi", participant)

            val legacyVisit = v12Db.activityDao().getActiveVisitById("vis_v1_001")
            assertNotNull(legacyVisit)
            assertEquals(
                "Kunjungan berstatus SELESAI lama harus ter-backfill ke NORMAL_COMPLETE",
                DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE,
                legacyVisit!!.completionDecision,
            )
            assertFalse(legacyVisit.requiresCorrection)

            val legacyStation = v12Db.activityDao().getStationForVisitAndCode("vis_v1_001", "MEASUREMENT")
            assertNotNull(legacyStation)
            assertEquals(
                "Stasiun COMPLETED lama harus ter-backfill stageDisposition = COMPLETED",
                DatabaseConstants.VisitStageDisposition.COMPLETED,
                legacyStation!!.stageDisposition,
            )

            // Pastikan jumlah tabel Host sesuai versi aktif terkini (40 tabel pada v14)
            var tableCount = 0
            v12Db.openHelper.readableDatabase.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name != 'room_master_table' AND name != 'android_metadata'",
            ).use { c ->
                if (c.moveToFirst()) tableCount = c.getInt(0)
            }
            assertEquals(com.example.data.repository.BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, tableCount)

            val kaderPendaftaran = v12Db.managementDao().getAllowedPermissionsForRole("KADER_PENDAFTARAN")
                .map { it.permissionCode }.toSet()
            assertTrue(kaderPendaftaran.contains("visits.view_summary"))
            assertTrue(kaderPendaftaran.contains("sessions.view_operational_summary"))
            assertFalse("Kader pendaftaran tidak boleh mengoreksi kunjungan selesai", kaderPendaftaran.contains("visits.correct_completed"))
            assertFalse("Kader pendaftaran tidak boleh menutup sesi dengan tinjauan", kaderPendaftaran.contains("sessions.close_review"))

            val kaderLayanan = v12Db.managementDao().getAllowedPermissionsForRole("KADER_LAYANAN")
                .map { it.permissionCode }.toSet()
            assertTrue(kaderLayanan.contains("visits.complete"))
            assertTrue(kaderLayanan.contains("visits.view_summary"))
            assertFalse("Kader layanan tidak otomatis boleh koreksi kunjungan selesai", kaderLayanan.contains("visits.correct_completed"))
            assertFalse("Kader layanan tidak otomatis boleh tinjauan tutup sesi", kaderLayanan.contains("sessions.close_review"))

            val adminPerms = v12Db.managementDao().getAllowedPermissionsForRole("ADMIN")
                .map { it.permissionCode }.toSet()
            assertTrue(adminPerms.contains("visits.complete"))
            assertTrue(adminPerms.contains("sessions.view_operational_summary"))
            assertTrue(adminPerms.contains("sessions.close_review"))
            assertFalse("Admin tidak otomatis mendapat izin eksklusif ketua visits.correct_completed", adminPerms.contains("visits.correct_completed"))

            val ketuaPerms = v12Db.managementDao().getAllowedPermissionsForRole("KETUA_POSYANDU")
                .map { it.permissionCode }.toSet()
            assertTrue(ketuaPerms.contains("visits.complete"))
            assertTrue(ketuaPerms.contains("visits.view_summary"))
            assertTrue(ketuaPerms.contains("visits.correct_completed"))
            assertTrue(ketuaPerms.contains("sessions.view_operational_summary"))
            assertTrue(ketuaPerms.contains("sessions.close_review"))

            val logs = v12Db.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v11_to_v12")
            assertEquals(1, logs.size)
        } finally {
            v12Db.close()
        }
    }

    @Test
    fun `migrasi gagal melakukan rollback penuh sehingga database tidak setengah berubah`() {
        createAndSeedVersion1Database(dbFile.name)

        val failingMigration = object : SafeMigration(1, 2) {
            override fun executeMigration(db: SupportSQLiteDatabase) {
                // Langkah 1: ubah skema & sisipkan baris sementara
                db.execSQL("ALTER TABLE `participants` ADD COLUMN `registration_note` TEXT DEFAULT NULL")
                db.execSQL(
                    """
                    INSERT INTO `families` (
                        family_id, family_card_number, head_of_family_name, address, rt, rw, village,
                        notes, is_deleted, deleted_at, deleted_by_user_id, created_at, updated_at,
                        created_by_user_id, updated_by_user_id, version
                    ) VALUES (
                        'fam_uncommitted', NULL, 'Tidak Tersimpan', 'Jl. Uji', NULL, 'RW 04', 'Manyaran',
                        NULL, 0, NULL, NULL, 1000, 1000, NULL, NULL, 1
                    )
                    """.trimIndent(),
                )
                // Langkah 2: simulasi kegagalan di tengah migrasi
                throw IllegalStateException("Simulasi kegagalan migrasi di tengah transaksi")
            }
        }

        val failedDb = Room.databaseBuilder(context, PosMawarHostDatabase::class.java, dbFile.name)
            .allowMainThreadQueries()
            .addMigrations(
                failingMigration,
                HostDatabaseMigrations.MIGRATION_2_3,
                HostDatabaseMigrations.MIGRATION_3_4,
                HostDatabaseMigrations.MIGRATION_4_5,
                HostDatabaseMigrations.MIGRATION_5_6,
                HostDatabaseMigrations.MIGRATION_6_7,
                HostDatabaseMigrations.MIGRATION_7_8,
                HostDatabaseMigrations.MIGRATION_8_9,
                HostDatabaseMigrations.MIGRATION_9_10,
                HostDatabaseMigrations.MIGRATION_10_11,
                HostDatabaseMigrations.MIGRATION_11_12,
                HostDatabaseMigrations.MIGRATION_12_13,
                HostDatabaseMigrations.MIGRATION_13_14,
            )
            .build()

        try {
            failedDb.openHelper.writableDatabase
            fail("Migrasi gagal seharusnya melempar exception dan tidak menuntaskan upgrade")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message?.contains("Simulasi kegagalan") == true)
        } finally {
            failedDb.close()
        }

        // Verifikasi langsung via SQLite v1: versi tetap 1, kolom baru tidak ada, baris sementara di-rollback, data lama utuh
        val checkHelper = createV1OpenHelper(dbFile.name, version = 1)
        try {
            val rawDb = checkHelper.readableDatabase
            assertEquals(1, rawDb.version)

            var hasRegistrationNote = false
            rawDb.query("PRAGMA table_info(`participants`)").use { cursor ->
                val nameCol = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameCol) == "registration_note") {
                        hasRegistrationNote = true
                    }
                }
            }
            assertFalse("Kolom migrasi gagal tidak boleh tertinggal sebagian", hasRegistrationNote)

            rawDb.query("SELECT COUNT(*) FROM families WHERE family_id = 'fam_uncommitted'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
            rawDb.query("SELECT full_name FROM participants WHERE participant_id = 'psr_v1_001'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Siti Nurhaliza", c.getString(0))
            }
        } finally {
            checkHelper.close()
        }
    }

    @Test
    fun `tidak ada destructive migration ketika migration path tidak tersedia`() {
        createAndSeedVersion1Database(dbFile.name)

        // Buka sebagai v2 TANPA menambahkan Migration dan TANPA fallbackToDestructiveMigration()
        val dbWithoutMigration = Room.databaseBuilder(context, PosMawarHostDatabase::class.java, dbFile.name)
            .allowMainThreadQueries()
            .build()

        try {
            dbWithoutMigration.openHelper.writableDatabase
            fail("Tanpa fallbackToDestructiveMigration(), membuka versi baru tanpa Migration harus ditolak")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message?.contains("migration", ignoreCase = true) == true)
        } finally {
            dbWithoutMigration.close()
        }

        // Pastikan data v1 pada file SQLite tetap utuh dan tidak dihapus
        val verifyHelper = createV1OpenHelper(dbFile.name, version = 1)
        try {
            verifyHelper.readableDatabase.query("SELECT COUNT(*) FROM participants").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
        } finally {
            verifyHelper.close()
        }
    }

    @Test
    fun `migrasi Host v12 ke v13 non destruktif membuat host_change_journal dan backfill entitas tanpa data sensitif`() = runTest {
        createAndSeedVersion1Database(dbFile.name)
        listOf(
            2 to HostDatabaseMigrations.MIGRATION_1_2,
            3 to HostDatabaseMigrations.MIGRATION_2_3,
            4 to HostDatabaseMigrations.MIGRATION_3_4,
            5 to HostDatabaseMigrations.MIGRATION_4_5,
            6 to HostDatabaseMigrations.MIGRATION_5_6,
            7 to HostDatabaseMigrations.MIGRATION_6_7,
            8 to HostDatabaseMigrations.MIGRATION_7_8,
            9 to HostDatabaseMigrations.MIGRATION_8_9,
            10 to HostDatabaseMigrations.MIGRATION_9_10,
            11 to HostDatabaseMigrations.MIGRATION_10_11,
            12 to HostDatabaseMigrations.MIGRATION_11_12,
        ).forEach { (targetVer, migration) ->
            val helper = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(targetVer) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                            migration.migrate(db)
                        }
                    },
                )
                .build()
                .let { FrameworkSQLiteOpenHelperFactory().create(it) }
            val writable = helper.writableDatabase
            if (targetVer == 12) {
                val now = 1_700_000_000_900L
                writable.execSQL(
                    """
                    INSERT OR IGNORE INTO `participant_contacts` (
                        contact_id, participant_id, contact_type, contact_value, is_primary,
                        is_deleted, deleted_at, deleted_by_user_id, created_at, updated_at,
                        created_by_user_id, updated_by_user_id, version
                    ) VALUES (
                        'cnt_v12_001', 'psr_v1_001', 'WHATSAPP', '081234567890', 1,
                        0, NULL, NULL, $now, $now, 'usr_v1_001', 'usr_v1_001', 1
                    )
                    """.trimIndent(),
                )
                writable.execSQL(
                    """
                    INSERT OR IGNORE INTO `participant_qr` (
                        qr_id, participant_id, qr_token, is_active, issued_at,
                        revoked_at, is_deleted, deleted_at, deleted_by_user_id,
                        created_at, updated_at, created_by_user_id, updated_by_user_id, version
                    ) VALUES (
                        'qr_v12_001', 'psr_v1_001', 'POSMAWAR:QR:PSR_V1_001', 1, $now,
                        NULL, 0, NULL, NULL, $now, $now, 'usr_v1_001', 'usr_v1_001', 1
                    )
                    """.trimIndent(),
                )
            }
            writable.close()
            helper.close()
        }

        val v13Db = PosMawarHostDatabase.build(context, dbFile.name)
        try {
            assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, v13Db.openHelper.readableDatabase.version)

            var tableCount = 0
            v13Db.openHelper.readableDatabase.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name != 'room_master_table' AND name != 'android_metadata'",
            ).use { c ->
                if (c.moveToFirst()) tableCount = c.getInt(0)
            }
            assertEquals(com.example.data.repository.BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, tableCount)

            val journalEntries = v13Db.syncSecurityDao().getHostChangesAfterCursor(0L, 50)
            assertTrue("MIGRATION_12_13 wajib mengisi backfill jurnal perubahan", journalEntries.size >= 3)

            val famJournal = journalEntries.firstOrNull {
                it.entityType == DatabaseConstants.InboundSyncEntityType.FAMILY && it.entityId == "fam_v1_001"
            }
            assertNotNull(famJournal)
            assertFalse("Nomor KK tidak boleh dibackfill ke jurnal", famJournal!!.payloadJson.orEmpty().contains("3374010101019999"))
            assertFalse(famJournal.payloadJson.orEmpty().contains("familyCardNumber"))

            val psrJournal = journalEntries.firstOrNull {
                it.entityType == DatabaseConstants.InboundSyncEntityType.PARTICIPANT && it.entityId == "psr_v1_001"
            }
            assertNotNull(psrJournal)
            val psrPayload = psrJournal!!.payloadJson.orEmpty()
            assertFalse("NIK peserta tidak boleh dibackfill ke jurnal", psrPayload.contains("3374015505940001"))
            assertFalse(psrPayload.contains("nikNormalized"))
            assertTrue(psrPayload.contains("081234567890"))
            assertTrue(psrPayload.contains("POSMAWAR:QR:PSR_V1_001"))

            val sesJournal = journalEntries.firstOrNull {
                it.entityType == DatabaseConstants.InboundSyncEntityType.SESSION && it.entityId == "ses_v1_001"
            }
            assertNotNull(sesJournal)
            assertTrue(sesJournal!!.payloadJson.orEmpty().contains("Posyandu November"))

            val migLogs = v13Db.syncSecurityDao().getAuditLogsForRecord("schema_migration", "host_v12_to_v13")
            assertEquals(1, migLogs.size)
        } finally {
            v13Db.close()
        }
    }

    @Test
    fun `migrasi Client v2 ke v3 non destruktif menjaga mutasi tertunda dan menambah state inbound`() = runTest {
        val clientDbName = "test_client_mig_v2_v3_${UUID.randomUUID()}.db"
        val clientDbFile = context.getDatabasePath(clientDbName)
        clientDbFile.parentFile?.mkdirs()

        // Bangun skema Client v1 terlebih dahulu
        val v1Helper = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(clientDbName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_cached_families` (`family_id` TEXT NOT NULL, `head_of_family_name` TEXT NOT NULL, `address` TEXT NOT NULL, `rw` TEXT NOT NULL, `version` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `synced_at` INTEGER NOT NULL, PRIMARY KEY(`family_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_families_head_of_family_name` ON `client_cached_families` (`head_of_family_name`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_families_is_deleted` ON `client_cached_families` (`is_deleted`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_cached_participants` (`participant_id` TEXT NOT NULL, `family_id` TEXT, `participant_code` TEXT NOT NULL, `full_name` TEXT NOT NULL, `normalized_name` TEXT NOT NULL, `birth_date` TEXT NOT NULL, `primary_category` TEXT NOT NULL, `address` TEXT NOT NULL, `primary_contact` TEXT, `qr_token` TEXT, `version` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `synced_at` INTEGER NOT NULL, PRIMARY KEY(`participant_id`))")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_client_cached_participants_participant_code` ON `client_cached_participants` (`participant_code`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_participants_family_id` ON `client_cached_participants` (`family_id`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_participants_primary_category_is_deleted` ON `client_cached_participants` (`primary_category`, `is_deleted`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_participants_normalized_name` ON `client_cached_participants` (`normalized_name`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_cached_sessions` (`session_id` TEXT NOT NULL, `session_code` TEXT NOT NULL, `session_date` TEXT NOT NULL, `title` TEXT NOT NULL, `status` TEXT NOT NULL, `version` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `synced_at` INTEGER NOT NULL, PRIMARY KEY(`session_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_sessions_session_date` ON `client_cached_sessions` (`session_date`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_sessions_is_deleted` ON `client_cached_sessions` (`is_deleted`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_pending_mutations` (`mutation_id` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `entity_id` TEXT NOT NULL, `operation_type` TEXT NOT NULL, `base_version` INTEGER NOT NULL, `payload_json` TEXT NOT NULL, `idempotency_key` TEXT NOT NULL, `actor_user_id` TEXT, `status` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`mutation_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_pending_mutations_status` ON `client_pending_mutations` (`status`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_pending_mutations_entity_type_entity_id` ON `client_pending_mutations` (`entity_type`, `entity_id`)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_client_pending_mutations_idempotency_key` ON `client_pending_mutations` (`idempotency_key`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_sync_logs` (`log_id` TEXT NOT NULL, `mutation_id` TEXT, `outcome` TEXT NOT NULL, `message` TEXT NOT NULL, `logged_at` INTEGER NOT NULL, PRIMARY KEY(`log_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_sync_logs_logged_at` ON `client_sync_logs` (`logged_at`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_device_state` (`state_id` TEXT NOT NULL, `paired_host_device_id` TEXT, `paired_host_ip` TEXT, `paired_host_port` INTEGER, `last_sync_epoch_ms` INTEGER, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`state_id`))")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            )
            .build()
            .let { FrameworkSQLiteOpenHelperFactory().create(it) }
        v1Helper.writableDatabase.use { db ->
            db.execSQL(
                "INSERT INTO `client_device_state` VALUES ('singleton_client_state', 'host_v2', '127.0.0.1', 8443, 1700000000000, 1700000000000)",
            )
            db.execSQL(
                "INSERT INTO `client_cached_families` VALUES ('fam_v2', 'Pak Budi', 'Jl. Mawar 2', 'RW 04', 2, 0, 1700000000000)",
            )
            db.execSQL(
                "INSERT INTO `client_cached_participants` VALUES ('psr_v2', 'fam_v2', 'PM-V2', 'Ayu Lestari', 'ayu lestari', '2022-02-02', 'BALITA', 'Jl. Mawar 2', '0811111111', 'POSMAWAR:QR:V2', 2, 0, 1700000000000)",
            )
            db.execSQL(
                "INSERT INTO `client_cached_sessions` VALUES ('ses_v2', 'SES-V2', '2026-12-01', 'Sesi Lama V2', 'OPEN', 1, 0, 1700000000000)",
            )
            db.execSQL(
                "INSERT INTO `client_pending_mutations` VALUES ('mut_v2_keep', 'PARTICIPANT', 'psr_v2', 'OFFLINE_PARTICIPANT_DRAFT', 2, '{\"address\":\"Jl. Baru\"}', 'idem_v2_keep', 'usr_v2', 'PENDING', 0, 1700000005000, 1700000005000)",
            )
            db.execSQL(
                "INSERT INTO `client_sync_logs` VALUES ('log_v2_keep', 'mut_v2_keep', 'PENDING', 'Antrean sebelum migrasi v3', 1700000005000)",
            )
        }
        v1Helper.close()

        // Naikkan ke Client v2 menggunakan MIGRATION_1_2
        val v2Helper = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(clientDbName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ClientDatabaseMigrations.MIGRATION_1_2.migrate(db)
                    }
                },
            )
            .build()
            .let { FrameworkSQLiteOpenHelperFactory().create(it) }
        v2Helper.writableDatabase.close()
        v2Helper.close()

        // Buka via PosMawarClientDatabase.build() -> mengeksekusi MIGRATION_2_3 dan MIGRATION_3_4
        val v3Db = PosMawarClientDatabase.build(context, clientDbName)
        try {
            assertEquals(DatabaseConstants.CLIENT_DATABASE_VERSION, v3Db.openHelper.readableDatabase.version)
            val dao = v3Db.clientLocalDao()

            val fam = dao.getCachedFamilyById("fam_v2")
            assertNotNull(fam)
            assertEquals("Kelurahan Manyaran", fam!!.village)
            assertEquals(0L, fam.lastChangeSequence)
            assertFalse(fam.hasPendingConflict)

            val part = dao.getCachedParticipantById("psr_v2")
            assertNotNull(part)
            assertEquals("Ayu Lestari", part!!.fullName)
            assertEquals(DatabaseConstants.ParticipantStatus.AKTIF, part.status)

            val sess = dao.getCachedSessionById("ses_v2")
            assertNotNull(sess)
            assertEquals(DatabaseConstants.SessionCategoryScope.SEMUA, sess!!.targetCategoryScope)

            val pending = dao.getMutationById("mut_v2_keep")
            assertNotNull("Mutasi tertunda v2 wajib utuh setelah migrasi ke v3", pending)
            assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, pending!!.status)

            val logs = dao.observeLogsForMutation("mut_v2_keep").first()
            assertEquals(1, logs.size)

            val inboundStates = dao.observeAllInboundSyncStates().first()
            assertTrue(inboundStates.isEmpty())
        } finally {
            v3Db.close()
            context.deleteDatabase(clientDbName)
        }
    }

    private fun createV1OpenHelper(name: String, version: Int): SupportSQLiteOpenHelper {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(version) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        createVersion1Schema(db)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            )
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config)
    }

    private fun createAndSeedVersion1Database(name: String) {
        val helper = createV1OpenHelper(name, version = 1)
        try {
            val db = helper.writableDatabase
            db.execSQL("PRAGMA foreign_keys = ON")
            val now = 1_700_000_000_000L

            db.execSQL(
                """
                INSERT INTO `users` VALUES (
                    'usr_v1_001', 'kader1', 'Kader Mawar', 'KADER', NULL, 1,
                    0, NULL, NULL, $now, $now, NULL, NULL, 1
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `families` VALUES (
                    'fam_v1_001', '3374010101019999', 'Ahmad Fauzi', 'Jl. Mawar No. 1', '01', 'RW 04', 'Kelurahan Manyaran',
                    NULL, 0, NULL, NULL, $now, $now, 'usr_v1_001', 'usr_v1_001', 1
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `participants` VALUES (
                    'psr_v1_001', 'fam_v1_001', 'PM-V1-001', '3374015505940001',
                    'Siti Nurhaliza', 'siti nurhaliza', 'P', '1994-05-15', 'IBU_HAMIL',
                    'Jl. Mawar No. 1', 'AKTIF', 0, NULL, NULL, $now, $now, 'usr_v1_001', 'usr_v1_001', 1
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `posyandu_sessions` VALUES (
                    'ses_v1_001', '2026-11-RW04', '2026-11-10', 'Posyandu November', 'Posyandu Mawar Indah RW 04',
                    'SELESAI', 'usr_v1_001', 0, NULL, NULL, $now, $now, 'usr_v1_001', 'usr_v1_001', 1
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `visits` VALUES (
                    'vis_v1_001', 'ses_v1_001', 'psr_v1_001', 'IBU_HAMIL', 1, 'SELESAI',
                    $now, $now, 'usr_v1_001', NULL, 0, NULL, NULL, $now, $now, 'usr_v1_001', 'usr_v1_001', 1
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `measurements` VALUES (
                    'msr_v1_001', 'vis_v1_001', 'psr_v1_001', 'WEIGHT_KG', 58.5, NULL, 'kg',
                    $now, 'usr_v1_001', 0, NULL, NULL, $now, $now, 'usr_v1_001', 'usr_v1_001', 1
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `examinations` VALUES (
                    'exm_v1_001', 'vis_v1_001', 'psr_v1_001', 'KEHAMILAN', 'Pemeriksaan kehamilan trimester 2',
                    $now, 'usr_v1_001', 0, NULL, NULL, $now, $now, 'usr_v1_001', 'usr_v1_001', 1
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `services` VALUES (
                    'srv_v1_001', 'vis_v1_001', 'psr_v1_001', 'SUPLEMEN_FE', 'DIBERIKAN',
                    $now, 'usr_v1_001', 0, NULL, NULL, $now, $now, 'usr_v1_001', 'usr_v1_001', 1
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `service_details` VALUES (
                    'svd_v1_001', 'srv_v1_001', 'jumlah_tablet', '30', 'tablet',
                    0, NULL, NULL, $now, $now, 'usr_v1_001', 'usr_v1_001', 1
                )
                """.trimIndent(),
            )
        } finally {
            helper.close()
        }
    }

    private fun createVersion1Schema(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `families` (
                `family_id` TEXT NOT NULL,
                `family_card_number` TEXT,
                `head_of_family_name` TEXT NOT NULL,
                `address` TEXT NOT NULL,
                `rt` TEXT,
                `rw` TEXT NOT NULL,
                `village` TEXT NOT NULL,
                `notes` TEXT,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`family_id`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_families_family_card_number` ON `families` (`family_card_number`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_families_head_of_family_name` ON `families` (`head_of_family_name`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_families_is_deleted` ON `families` (`is_deleted`)")

        // v1 participants: TANPA registration_note (ditambahkan pada MIGRATION_1_2)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `participants` (
                `participant_id` TEXT NOT NULL,
                `family_id` TEXT,
                `participant_code` TEXT NOT NULL,
                `nik_normalized` TEXT,
                `full_name` TEXT NOT NULL,
                `normalized_name` TEXT NOT NULL,
                `gender` TEXT NOT NULL,
                `birth_date` TEXT NOT NULL,
                `primary_category` TEXT NOT NULL,
                `address` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`participant_id`),
                FOREIGN KEY(`family_id`) REFERENCES `families`(`family_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_participants_participant_code` ON `participants` (`participant_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participants_family_id` ON `participants` (`family_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participants_nik_normalized` ON `participants` (`nik_normalized`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participants_normalized_name_birth_date` ON `participants` (`normalized_name`, `birth_date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participants_primary_category_is_deleted` ON `participants` (`primary_category`, `is_deleted`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participants_is_deleted` ON `participants` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `participant_contacts` (
                `contact_id` TEXT NOT NULL,
                `participant_id` TEXT NOT NULL,
                `contact_type` TEXT NOT NULL,
                `contact_value` TEXT NOT NULL,
                `contact_label` TEXT,
                `is_primary` INTEGER NOT NULL,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`contact_id`),
                FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_contacts_participant_id` ON `participant_contacts` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_contacts_participant_id_is_primary` ON `participant_contacts` (`participant_id`, `is_primary`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_contacts_is_deleted` ON `participant_contacts` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `participant_qr` (
                `qr_id` TEXT NOT NULL,
                `participant_id` TEXT NOT NULL,
                `qr_token` TEXT NOT NULL,
                `is_active` INTEGER NOT NULL,
                `issued_at` INTEGER NOT NULL,
                `revoked_at` INTEGER,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`qr_id`),
                FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_qr_participant_id` ON `participant_qr` (`participant_id`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_participant_qr_qr_token` ON `participant_qr` (`qr_token`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_qr_is_deleted` ON `participant_qr` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `pregnancies` (
                `pregnancy_id` TEXT NOT NULL,
                `participant_id` TEXT NOT NULL,
                `pregnancy_order` INTEGER NOT NULL,
                `hpht_date` TEXT,
                `estimated_due_date` TEXT,
                `pregnancy_status` TEXT NOT NULL,
                `risk_note` TEXT,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`pregnancy_id`),
                FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pregnancies_participant_id` ON `pregnancies` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pregnancies_is_deleted` ON `pregnancies` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `mothers` (
                `mother_id` TEXT NOT NULL,
                `participant_id` TEXT NOT NULL,
                `maternal_phase` TEXT NOT NULL,
                `delivery_date` TEXT,
                `breastfeeding_status` TEXT,
                `notes` TEXT,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`mother_id`),
                FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_mothers_participant_id` ON `mothers` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_mothers_is_deleted` ON `mothers` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `children` (
                `child_id` TEXT NOT NULL,
                `participant_id` TEXT NOT NULL,
                `mother_participant_id` TEXT,
                `age_group` TEXT NOT NULL,
                `birth_weight_grams` INTEGER,
                `birth_length_cm` REAL,
                `birth_order` INTEGER,
                `notes` TEXT,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`child_id`),
                FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`mother_participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_children_participant_id` ON `children` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_children_mother_participant_id` ON `children` (`mother_participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_children_is_deleted` ON `children` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `elderly` (
                `elderly_id` TEXT NOT NULL,
                `participant_id` TEXT NOT NULL,
                `independence_status` TEXT NOT NULL,
                `chronic_risk_summary` TEXT,
                `caregiver_contact_name` TEXT,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`elderly_id`),
                FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_elderly_participant_id` ON `elderly` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_elderly_is_deleted` ON `elderly` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `users` (
                `user_id` TEXT NOT NULL,
                `username` TEXT NOT NULL,
                `full_name` TEXT NOT NULL,
                `role_code` TEXT NOT NULL,
                `pin_hash` TEXT,
                `is_active` INTEGER NOT NULL,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`user_id`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_users_username` ON `users` (`username`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_users_role_code` ON `users` (`role_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_users_is_deleted` ON `users` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `devices` (
                `device_id` TEXT NOT NULL,
                `device_identifier` TEXT NOT NULL,
                `device_name` TEXT NOT NULL,
                `device_mode` TEXT NOT NULL,
                `assigned_user_id` TEXT,
                `last_known_ip` TEXT,
                `is_trusted` INTEGER NOT NULL,
                `last_seen_at` INTEGER,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`device_id`),
                FOREIGN KEY(`assigned_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_devices_device_identifier` ON `devices` (`device_identifier`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_devices_assigned_user_id` ON `devices` (`assigned_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_devices_is_deleted` ON `devices` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `device_roles` (
                `device_role_id` TEXT NOT NULL,
                `device_id` TEXT NOT NULL,
                `user_id` TEXT NOT NULL,
                `role_code` TEXT NOT NULL,
                `granted_at` INTEGER NOT NULL,
                `revoked_at` INTEGER,
                `is_active` INTEGER NOT NULL,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`device_role_id`),
                FOREIGN KEY(`device_id`) REFERENCES `devices`(`device_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_device_roles_device_id` ON `device_roles` (`device_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_device_roles_user_id` ON `device_roles` (`user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_device_roles_device_id_user_id_role_code` ON `device_roles` (`device_id`, `user_id`, `role_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_device_roles_is_deleted` ON `device_roles` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `permissions` (
                `permission_id` TEXT NOT NULL,
                `permission_code` TEXT NOT NULL,
                `role_code` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                `is_allowed` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`permission_id`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_permissions_role_code_permission_code` ON `permissions` (`role_code`, `permission_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_permissions_permission_code` ON `permissions` (`permission_code`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `posyandu_sessions` (
                `session_id` TEXT NOT NULL,
                `session_code` TEXT NOT NULL,
                `session_date` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `location_name` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `opened_by_user_id` TEXT,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`session_id`),
                FOREIGN KEY(`opened_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_posyandu_sessions_session_code` ON `posyandu_sessions` (`session_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_posyandu_sessions_session_date` ON `posyandu_sessions` (`session_date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_posyandu_sessions_opened_by_user_id` ON `posyandu_sessions` (`opened_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_posyandu_sessions_is_deleted` ON `posyandu_sessions` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `visits` (
                `visit_id` TEXT NOT NULL,
                `session_id` TEXT NOT NULL,
                `participant_id` TEXT NOT NULL,
                `category_at_visit` TEXT NOT NULL,
                `queue_number` INTEGER NOT NULL,
                `visit_status` TEXT NOT NULL,
                `arrived_at` INTEGER NOT NULL,
                `completed_at` INTEGER,
                `recorded_by_user_id` TEXT,
                `recorded_device_id` TEXT,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`visit_id`),
                FOREIGN KEY(`session_id`) REFERENCES `posyandu_sessions`(`session_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`recorded_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`recorded_device_id`) REFERENCES `devices`(`device_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_session_id` ON `visits` (`session_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_participant_id` ON `visits` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_session_id_participant_id` ON `visits` (`session_id`, `participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_session_id_queue_number` ON `visits` (`session_id`, `queue_number`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_recorded_by_user_id` ON `visits` (`recorded_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_recorded_device_id` ON `visits` (`recorded_device_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_is_deleted` ON `visits` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `visit_stations` (
                `station_id` TEXT NOT NULL,
                `visit_id` TEXT NOT NULL,
                `station_code` TEXT NOT NULL,
                `station_status` TEXT NOT NULL,
                `handled_by_user_id` TEXT,
                `started_at` INTEGER,
                `finished_at` INTEGER,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`station_id`),
                FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`handled_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_stations_visit_id` ON `visit_stations` (`visit_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_stations_handled_by_user_id` ON `visit_stations` (`handled_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_stations_visit_id_station_code` ON `visit_stations` (`visit_id`, `station_code`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_stations_is_deleted` ON `visit_stations` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `visit_events` (
                `event_id` TEXT NOT NULL,
                `visit_id` TEXT NOT NULL,
                `event_type` TEXT NOT NULL,
                `event_detail` TEXT,
                `actor_user_id` TEXT,
                `actor_device_id` TEXT,
                `occurred_at` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`event_id`),
                FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`actor_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`actor_device_id`) REFERENCES `devices`(`device_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_events_visit_id` ON `visit_events` (`visit_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_events_actor_user_id` ON `visit_events` (`actor_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_events_actor_device_id` ON `visit_events` (`actor_device_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_events_occurred_at` ON `visit_events` (`occurred_at`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `measurements` (
                `measurement_id` TEXT NOT NULL,
                `visit_id` TEXT NOT NULL,
                `participant_id` TEXT NOT NULL,
                `measurement_type` TEXT NOT NULL,
                `value_numeric` REAL,
                `value_text` TEXT,
                `unit` TEXT NOT NULL,
                `recorded_at` INTEGER NOT NULL,
                `recorded_by_user_id` TEXT,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`measurement_id`),
                FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`recorded_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_visit_id` ON `measurements` (`visit_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_participant_id` ON `measurements` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_recorded_by_user_id` ON `measurements` (`recorded_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_is_deleted` ON `measurements` (`is_deleted`)")

        // v1 examinations: TANPA clinical_note (ditambahkan pada MIGRATION_1_2)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `examinations` (
                `examination_id` TEXT NOT NULL,
                `visit_id` TEXT NOT NULL,
                `participant_id` TEXT NOT NULL,
                `exam_category` TEXT NOT NULL,
                `summary_note` TEXT,
                `examined_at` INTEGER NOT NULL,
                `examined_by_user_id` TEXT,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`examination_id`),
                FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`examined_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_visit_id` ON `examinations` (`visit_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_participant_id` ON `examinations` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_examined_by_user_id` ON `examinations` (`examined_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_is_deleted` ON `examinations` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `services` (
                `service_id` TEXT NOT NULL,
                `visit_id` TEXT NOT NULL,
                `participant_id` TEXT NOT NULL,
                `service_type` TEXT NOT NULL,
                `service_status` TEXT NOT NULL,
                `provided_at` INTEGER NOT NULL,
                `provided_by_user_id` TEXT,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`service_id`),
                FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                FOREIGN KEY(`provided_by_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_visit_id` ON `services` (`visit_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_participant_id` ON `services` (`participant_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_provided_by_user_id` ON `services` (`provided_by_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_is_deleted` ON `services` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `service_details` (
                `service_detail_id` TEXT NOT NULL,
                `service_id` TEXT NOT NULL,
                `detail_key` TEXT NOT NULL,
                `detail_value` TEXT NOT NULL,
                `unit` TEXT,
                `is_deleted` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `deleted_by_user_id` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `created_by_user_id` TEXT,
                `updated_by_user_id` TEXT,
                `version` INTEGER NOT NULL,
                PRIMARY KEY(`service_detail_id`),
                FOREIGN KEY(`service_id`) REFERENCES `services`(`service_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_details_service_id` ON `service_details` (`service_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_details_service_id_detail_key` ON `service_details` (`service_id`, `detail_key`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_details_is_deleted` ON `service_details` (`is_deleted`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `sync_queue` (
                `queue_id` TEXT NOT NULL,
                `target_device_id` TEXT,
                `entity_type` TEXT NOT NULL,
                `entity_id` TEXT NOT NULL,
                `operation_type` TEXT NOT NULL,
                `payload_json` TEXT NOT NULL,
                `entity_version` INTEGER NOT NULL,
                `idempotency_key` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `retry_count` INTEGER NOT NULL,
                `last_error` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                PRIMARY KEY(`queue_id`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_queue_status` ON `sync_queue` (`status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_queue_entity_type_entity_id` ON `sync_queue` (`entity_type`, `entity_id`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sync_queue_idempotency_key` ON `sync_queue` (`idempotency_key`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `sync_logs` (
                `sync_log_id` TEXT NOT NULL,
                `queue_id` TEXT,
                `device_id` TEXT,
                `direction` TEXT NOT NULL,
                `outcome` TEXT NOT NULL,
                `message` TEXT NOT NULL,
                `logged_at` INTEGER NOT NULL,
                PRIMARY KEY(`sync_log_id`),
                FOREIGN KEY(`queue_id`) REFERENCES `sync_queue`(`queue_id`) ON UPDATE CASCADE ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_logs_queue_id` ON `sync_logs` (`queue_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_logs_device_id` ON `sync_logs` (`device_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_logs_logged_at` ON `sync_logs` (`logged_at`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `audit_logs` (
                `audit_id` TEXT NOT NULL,
                `table_name` TEXT NOT NULL,
                `record_id` TEXT NOT NULL,
                `action` TEXT NOT NULL,
                `actor_user_id` TEXT,
                `actor_device_id` TEXT,
                `summary` TEXT NOT NULL,
                `previous_version` INTEGER,
                `new_version` INTEGER,
                `created_at` INTEGER NOT NULL,
                PRIMARY KEY(`audit_id`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_table_name_record_id` ON `audit_logs` (`table_name`, `record_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_actor_user_id` ON `audit_logs` (`actor_user_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_created_at` ON `audit_logs` (`created_at`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `idempotency_keys` (
                `idempotency_key` TEXT NOT NULL,
                `operation_type` TEXT NOT NULL,
                `entity_type` TEXT NOT NULL,
                `entity_id` TEXT NOT NULL,
                `source_device_id` TEXT,
                `response_hash` TEXT,
                `created_at` INTEGER NOT NULL,
                `expires_at` INTEGER,
                PRIMARY KEY(`idempotency_key`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_idempotency_keys_entity_type_entity_id` ON `idempotency_keys` (`entity_type`, `entity_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_idempotency_keys_created_at` ON `idempotency_keys` (`created_at`)")
    }
}
