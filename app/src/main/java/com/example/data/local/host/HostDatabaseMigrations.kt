package com.example.data.local.host

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.common.SafeMigration
import org.json.JSONObject

/**
 * Registri migrasi eksplisit untuk PosMawarHostDatabase.
 *
 * ATURAN WAJIB:
 * 1. Setiap kenaikan versi database WAJIB memiliki objek Migration(oldVersion, newVersion) di sini.
 * 2. DILARANG menggunakan fallbackToDestructiveMigration() atau menghapus tabel lama saat upgrade.
 * 3. Gunakan SafeMigration agar seluruh perubahan berjalan dalam transaksi atomik dan diverifikasi
 *    dengan PRAGMA foreign_key_check.
 */
object HostDatabaseMigrations {

    /**
     * Migrasi v1 -> v2:
     * Menambahkan kolom catatan pendaftaran pada tabel `participants` dan catatan klinis ringkas
     * pada tabel `examinations` secara aditif tanpa menyentuh data peserta maupun riwayat lama.
     */
    val MIGRATION_1_2: SafeMigration = object : SafeMigration(1, 2) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            addNullableColumnIfMissing(
                db = db,
                tableName = "participants",
                columnName = "registration_note",
                sqlType = "TEXT DEFAULT NULL",
            )
            addNullableColumnIfMissing(
                db = db,
                tableName = "examinations",
                columnName = "clinical_note",
                sqlType = "TEXT DEFAULT NULL",
            )

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 1, 2, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v1_to_v2",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v1 -> v2 (kolom registration_note & clinical_note)",
                    now,
                ),
            )
        }
    }

    /**
     * Migrasi v2 -> v3:
     * Menambahkan kolom opsional `guardian_name` pada tabel `participants` serta tabel
     * `participant_category_history` untuk mencatat perjalanan kategori peserta sepanjang waktu.
     */
    val MIGRATION_2_3: SafeMigration = object : SafeMigration(2, 3) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            addNullableColumnIfMissing(
                db = db,
                tableName = "participants",
                columnName = "guardian_name",
                sqlType = "TEXT DEFAULT NULL",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `participant_category_history` (
                    `history_id` TEXT NOT NULL,
                    `participant_id` TEXT NOT NULL,
                    `category_code` TEXT NOT NULL,
                    `effective_from` INTEGER NOT NULL,
                    `effective_until` INTEGER,
                    `change_reason` TEXT,
                    `is_active` INTEGER NOT NULL,
                    `is_deleted` INTEGER NOT NULL,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `created_by_user_id` TEXT,
                    `updated_by_user_id` TEXT,
                    `version` INTEGER NOT NULL,
                    PRIMARY KEY(`history_id`),
                    FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_category_history_participant_id` ON `participant_category_history` (`participant_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_category_history_participant_id_is_active` ON `participant_category_history` (`participant_id`, `is_active`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_participant_category_history_is_deleted` ON `participant_category_history` (`is_deleted`)")

            // Backfill riwayat kategori awal untuk peserta v1/v2 yang sudah tersimpan sebelumnya
            db.execSQL(
                """
                INSERT INTO `participant_category_history` (
                    history_id, participant_id, category_code, effective_from, effective_until,
                    change_reason, is_active, is_deleted, created_at, updated_at,
                    created_by_user_id, updated_by_user_id, version
                )
                SELECT
                    'cat_init_' || participant_id,
                    participant_id,
                    primary_category,
                    created_at,
                    NULL,
                    'Migrasi riwayat awal dari Tahap 2',
                    CASE WHEN is_deleted = 0 THEN 1 ELSE 0 END,
                    is_deleted,
                    created_at,
                    updated_at,
                    created_by_user_id,
                    updated_by_user_id,
                    1
                FROM `participants`
                WHERE NOT EXISTS (
                    SELECT 1 FROM `participant_category_history` h
                    WHERE h.participant_id = participants.participant_id
                )
                """.trimIndent(),
            )

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 2, 3, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v2_to_v3",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v2 -> v3 (guardian_name & participant_category_history)",
                    now,
                ),
            )
        }
    }

    /**
     * Migrasi v3 -> v4:
     * Menambahkan kolom opsional `guardian_relationship` pada `participants` serta tabel
     * `data_transfer_history` untuk mencatat riwayat import & export Excel/CSV secara permanen.
     */
    val MIGRATION_3_4: SafeMigration = object : SafeMigration(3, 4) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            addNullableColumnIfMissing(
                db = db,
                tableName = "participants",
                columnName = "guardian_relationship",
                sqlType = "TEXT DEFAULT NULL",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `data_transfer_history` (
                    `transfer_id` TEXT NOT NULL,
                    `transfer_type` TEXT NOT NULL,
                    `file_format` TEXT NOT NULL,
                    `file_name` TEXT NOT NULL,
                    `total_rows` INTEGER NOT NULL,
                    `valid_rows` INTEGER NOT NULL,
                    `invalid_rows` INTEGER NOT NULL,
                    `duplicate_rows` INTEGER NOT NULL,
                    `saved_rows` INTEGER NOT NULL,
                    `skipped_rows` INTEGER NOT NULL,
                    `updated_rows` INTEGER NOT NULL,
                    `filter_summary` TEXT,
                    `exported_columns` TEXT,
                    `error_details` TEXT,
                    `status` TEXT NOT NULL,
                    `actor_user_id` TEXT,
                    `actor_device_id` TEXT,
                    `created_at` INTEGER NOT NULL,
                    PRIMARY KEY(`transfer_id`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_data_transfer_history_transfer_type_created_at` ON `data_transfer_history` (`transfer_type`, `created_at`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_data_transfer_history_created_at` ON `data_transfer_history` (`created_at`)")

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 3, 4, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v3_to_v4",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v3 -> v4 (guardian_relationship & data_transfer_history)",
                    now,
                ),
            )
        }
    }

    /**
     * Migrasi v4 -> v5 (Tahap 6A):
     * - Menambahkan atribut akun kader (`nickname`, `phone_number`, `last_active_at`,
     *   `failed_login_attempts`, `locked_until_at`, `pin_updated_at`) ke tabel `users`
     *   tanpa menghapus atau mengubah data akun/perangkat yang sudah ada.
     * - Menambahkan tabel `roles`, `user_permissions`, dan `user_sessions`.
     * - Melakukan seeding 6 peran resmi PosMawar dan permission bawaan secara idempoten.
     */
    val MIGRATION_4_5: SafeMigration = object : SafeMigration(4, 5) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            addNullableColumnIfMissing(
                db = db,
                tableName = "users",
                columnName = "nickname",
                sqlType = "TEXT DEFAULT NULL",
            )
            addNullableColumnIfMissing(
                db = db,
                tableName = "users",
                columnName = "phone_number",
                sqlType = "TEXT DEFAULT NULL",
            )
            addNullableColumnIfMissing(
                db = db,
                tableName = "users",
                columnName = "last_active_at",
                sqlType = "INTEGER DEFAULT NULL",
            )
            if (!hasColumn(db, "users", "failed_login_attempts")) {
                db.execSQL("ALTER TABLE `users` ADD COLUMN `failed_login_attempts` INTEGER NOT NULL DEFAULT 0")
            }
            addNullableColumnIfMissing(
                db = db,
                tableName = "users",
                columnName = "locked_until_at",
                sqlType = "INTEGER DEFAULT NULL",
            )
            addNullableColumnIfMissing(
                db = db,
                tableName = "users",
                columnName = "pin_updated_at",
                sqlType = "INTEGER DEFAULT NULL",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `roles` (
                    `role_code` TEXT NOT NULL,
                    `display_name` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `is_system_role` INTEGER NOT NULL,
                    `hierarchy_level` INTEGER NOT NULL,
                    `is_active` INTEGER NOT NULL,
                    `is_deleted` INTEGER NOT NULL,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `version` INTEGER NOT NULL,
                    PRIMARY KEY(`role_code`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_roles_is_deleted` ON `roles` (`is_deleted`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_roles_hierarchy_level` ON `roles` (`hierarchy_level`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `user_permissions` (
                    `user_permission_id` TEXT NOT NULL,
                    `user_id` TEXT NOT NULL,
                    `permission_code` TEXT NOT NULL,
                    `effect` TEXT NOT NULL,
                    `reason` TEXT,
                    `granted_by_user_id` TEXT,
                    `is_active` INTEGER NOT NULL,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `version` INTEGER NOT NULL,
                    PRIMARY KEY(`user_permission_id`),
                    FOREIGN KEY(`user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_user_permissions_user_id_permission_code` ON `user_permissions` (`user_id`, `permission_code`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_permissions_user_id` ON `user_permissions` (`user_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_permissions_permission_code` ON `user_permissions` (`permission_code`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `user_sessions` (
                    `session_id` TEXT NOT NULL,
                    `user_id` TEXT NOT NULL,
                    `device_id` TEXT NOT NULL,
                    `session_token_hash` TEXT NOT NULL,
                    `auth_channel` TEXT NOT NULL,
                    `client_ip` TEXT,
                    `issued_at` INTEGER NOT NULL,
                    `last_activity_at` INTEGER NOT NULL,
                    `idle_timeout_ms` INTEGER NOT NULL,
                    `expires_at` INTEGER NOT NULL,
                    `is_active` INTEGER NOT NULL,
                    `revoked_at` INTEGER,
                    `revoke_reason` TEXT,
                    PRIMARY KEY(`session_id`),
                    FOREIGN KEY(`user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`device_id`) REFERENCES `devices`(`device_id`) ON UPDATE CASCADE ON DELETE RESTRICT
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_user_sessions_session_token_hash` ON `user_sessions` (`session_token_hash`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_sessions_user_id` ON `user_sessions` (`user_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_sessions_device_id` ON `user_sessions` (`device_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_sessions_user_id_is_active` ON `user_sessions` (`user_id`, `is_active`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_sessions_device_id_is_active` ON `user_sessions` (`device_id`, `is_active`)")

            seedInitialRolesAndPermissions(db)

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 4, 5, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v4_to_v5",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v4 -> v5 (manajemen user, roles, user_permissions, dan user_sessions)",
                    now,
                ),
            )
        }
    }

    fun seedInitialRolesAndPermissions(
        db: SupportSQLiteDatabase,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        com.example.core.auth.PosMawarRoleCatalog.INITIAL_ROLES.forEach { role ->
            db.execSQL(
                """
                INSERT OR IGNORE INTO `roles` (
                    role_code, display_name, description, is_system_role,
                    hierarchy_level, is_active, is_deleted, created_at, updated_at, version
                ) VALUES (?, ?, ?, ?, ?, 1, 0, ?, ?, 1)
                """.trimIndent(),
                arrayOf<Any?>(
                    role.roleCode,
                    role.displayName,
                    role.description,
                    if (role.isSystemRole) 1 else 0,
                    role.hierarchyLevel,
                    nowMillis,
                    nowMillis,
                ),
            )
            role.defaultPermissions.forEach { perm ->
                val permId = "prm_seed_${role.roleCode.lowercase()}_${perm.code.replace('.', '_')}"
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `permissions` (
                        permission_id, permission_code, role_code, description,
                        is_allowed, created_at, updated_at, created_by_user_id, updated_by_user_id, version
                    ) VALUES (?, ?, ?, ?, 1, ?, ?, NULL, NULL, 1)
                    """.trimIndent(),
                    arrayOf<Any?>(
                        permId,
                        perm.code,
                        role.roleCode,
                        perm.label,
                        nowMillis,
                        nowMillis,
                    ),
                )
            }
        }
    }

    /**
     * Kerangka acuan untuk migrasi versi berikutnya (contoh v5 -> v6).
     * Didaftarkan ke [ALL_MIGRATIONS] saat [DatabaseConstants.HOST_DATABASE_VERSION] dinaikkan.
     */
    fun createTemplateMigration(
        startVersion: Int,
        endVersion: Int,
        block: (SupportSQLiteDatabase) -> Unit,
    ): SafeMigration = object : SafeMigration(startVersion, endVersion) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            block(db)
        }
    }

    /**
     * Migrasi v5 -> v6 (Tahap 7A):
     * - Memperluas tabel `posyandu_sessions` secara aditif (planned_start_time, planned_end_time,
     *   notes, target_category_scope, person_in_charge_user_id, opened_at, closed_at,
     *   closed_by_user_id, closing_note, closing_summary_json, cancelled_at,
     *   cancelled_by_user_id, cancellation_reason).
     * - Menormalkan status warisan (`TERBUKA` -> `OPEN`, `SELESAI` -> `CLOSED`, `ARSIP` -> `CANCELLED`)
     *   serta mengisi `opened_at`/`closed_at` tanpa menghapus atau mengubah kunjungan/peserta lama.
     * - Menambahkan tabel `session_cadres` (tabel ke-30) untuk penugasan Penanggung Jawab & Kader Pelaksana.
     * - Mengisi izin granular `sessions.*` secara idempoten ke seluruh peran bawaan.
     */
    val MIGRATION_5_6: SafeMigration = object : SafeMigration(5, 6) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            addNullableColumnIfMissing(db, "posyandu_sessions", "planned_start_time", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "planned_end_time", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "notes", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "posyandu_sessions", "target_category_scope")) {
                db.execSQL("ALTER TABLE `posyandu_sessions` ADD COLUMN `target_category_scope` TEXT NOT NULL DEFAULT 'SEMUA'")
            }
            addNullableColumnIfMissing(db, "posyandu_sessions", "person_in_charge_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "opened_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "closed_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "closed_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "closing_note", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "closing_summary_json", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "cancelled_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "cancelled_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "cancellation_reason", "TEXT DEFAULT NULL")

            db.execSQL("CREATE INDEX IF NOT EXISTS `index_posyandu_sessions_person_in_charge_user_id` ON `posyandu_sessions` (`person_in_charge_user_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_posyandu_sessions_status_is_deleted` ON `posyandu_sessions` (`status`, `is_deleted`)")

            // Normalisasi status sesi warisan v1..v5 secara aman
            db.execSQL(
                """
                UPDATE `posyandu_sessions`
                SET `status` = 'OPEN',
                    `opened_at` = COALESCE(`opened_at`, `created_at`)
                WHERE `status` = 'TERBUKA'
                """.trimIndent(),
            )
            db.execSQL(
                """
                UPDATE `posyandu_sessions`
                SET `status` = 'CLOSED',
                    `opened_at` = COALESCE(`opened_at`, `created_at`),
                    `closed_at` = COALESCE(`closed_at`, `updated_at`)
                WHERE `status` = 'SELESAI'
                """.trimIndent(),
            )
            db.execSQL(
                """
                UPDATE `posyandu_sessions`
                SET `status` = 'CANCELLED',
                    `cancelled_at` = COALESCE(`cancelled_at`, `updated_at`)
                WHERE `status` = 'ARSIP'
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `session_cadres` (
                    `session_cadre_id` TEXT NOT NULL,
                    `session_id` TEXT NOT NULL,
                    `user_id` TEXT NOT NULL,
                    `assignment_role` TEXT NOT NULL,
                    `assigned_by_user_id` TEXT,
                    `is_active` INTEGER NOT NULL,
                    `assigned_at` INTEGER NOT NULL,
                    `removed_at` INTEGER,
                    `removed_by_user_id` TEXT,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `version` INTEGER NOT NULL,
                    PRIMARY KEY(`session_cadre_id`),
                    FOREIGN KEY(`session_id`) REFERENCES `posyandu_sessions`(`session_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_session_cadres_session_id_user_id` ON `session_cadres` (`session_id`, `user_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_cadres_session_id` ON `session_cadres` (`session_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_cadres_user_id` ON `session_cadres` (`user_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_cadres_session_id_is_active` ON `session_cadres` (`session_id`, `is_active`)")

            seedInitialRolesAndPermissions(db)

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 5, 6, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v5_to_v6",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v5 -> v6 (manajemen sesi Posyandu & penugasan kader session_cadres)",
                    now,
                ),
            )
        }
    }

    /**
     * Migrasi v6 -> v7 (Tahap 7B-1):
     * - Memperluas `visits` dengan kolom pendaftaran kanonis, stage, pembatalan, dan
     *   kunci keunikan aktif `active_registration_key` agar satu peserta hanya bisa memiliki satu
     *   kunjungan aktif per sesi tanpa menghalangi histori batal atau sesi berbeda.
     * - Memperluas `visit_stations` dengan kolom antrean stasiun per sesi (`session_id`, `stage_order`,
     *   `queue_number`, `queue_status`, `queued_at`, `completed_by_user_id`, `completed_device_id`, `notes`).
     * - Memperluas `visit_events` dengan konteks transisi (`session_id`, `previous_status`,
     *   `new_status`, `station_type`).
     * - Menambahkan tabel `visit_leases` (tabel ke-31) untuk mekanisme klaim/lease atomik agar
     *   dua kader tidak dapat memproses kunjungan yang sama secara bersamaan.
     * - Mengisi izin granular `visits.*` dan `queues.*` ke peran bawaan secara idempoten.
     */
    val MIGRATION_6_7: SafeMigration = object : SafeMigration(6, 7) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            // 1. Perluas tabel visits secara aditif
            addNullableColumnIfMissing(db, "visits", "active_registration_key", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "participant_code", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "visits", "current_stage")) {
                db.execSQL("ALTER TABLE `visits` ADD COLUMN `current_stage` TEXT NOT NULL DEFAULT 'REGISTRATION'")
            }
            addNullableColumnIfMissing(db, "visits", "registered_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "registered_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "registered_device_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "notes", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "cancelled_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "cancelled_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "cancellation_reason", "TEXT DEFAULT NULL")

            // Backfill aman untuk data kunjungan v1..v6 yang sudah ada tanpa merusak nilai lama
            db.execSQL(
                """
                UPDATE `visits`
                SET `visit_status` = CASE UPPER(`visit_status`)
                        WHEN 'SELESAI' THEN 'COMPLETED'
                        WHEN 'MENUNGGU' THEN 'REGISTERED'
                        WHEN 'BERJALAN' THEN 'IN_PROGRESS'
                        WHEN 'BATAL' THEN 'CANCELLED'
                        ELSE UPPER(`visit_status`)
                    END,
                    `registered_at` = COALESCE(`registered_at`, `arrived_at`, `created_at`),
                    `registered_by_user_id` = COALESCE(`registered_by_user_id`, `recorded_by_user_id`),
                    `registered_device_id` = COALESCE(`registered_device_id`, `recorded_device_id`),
                    `participant_code` = COALESCE(
                        `participant_code`,
                        (SELECT p.`participant_code` FROM `participants` p WHERE p.`participant_id` = `visits`.`participant_id` LIMIT 1)
                    ),
                    `current_stage` = CASE
                        WHEN UPPER(`visit_status`) IN ('COMPLETED', 'SELESAI') THEN 'COMPLETED'
                        ELSE 'REGISTRATION'
                    END,
                    `active_registration_key` = CASE
                        WHEN `is_deleted` = 0 AND UPPER(`visit_status`) NOT IN ('CANCELLED', 'BATAL')
                            THEN `session_id` || ':' || `participant_id`
                        ELSE NULL
                    END
                WHERE `registered_at` IS NULL
                   OR `participant_code` IS NULL
                   OR `active_registration_key` IS NULL
                   OR UPPER(`visit_status`) IN ('SELESAI', 'MENUNGGU', 'BERJALAN', 'BATAL')
                """.trimIndent(),
            )

            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_visits_active_registration_key` ON `visits` (`active_registration_key`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_session_id_visit_status` ON `visits` (`session_id`, `visit_status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visits_session_id_current_stage` ON `visits` (`session_id`, `current_stage`)")

            // 2. Perluas tabel visit_stations secara aditif
            addNullableColumnIfMissing(db, "visit_stations", "session_id", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "visit_stations", "stage_order")) {
                db.execSQL("ALTER TABLE `visit_stations` ADD COLUMN `stage_order` INTEGER NOT NULL DEFAULT 0")
            }
            if (!hasColumn(db, "visit_stations", "queue_number")) {
                db.execSQL("ALTER TABLE `visit_stations` ADD COLUMN `queue_number` INTEGER NOT NULL DEFAULT 0")
            }
            if (!hasColumn(db, "visit_stations", "queue_status")) {
                db.execSQL("ALTER TABLE `visit_stations` ADD COLUMN `queue_status` TEXT NOT NULL DEFAULT 'QUEUED'")
            }
            addNullableColumnIfMissing(db, "visit_stations", "queued_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "visit_stations", "completed_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visit_stations", "completed_device_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visit_stations", "notes", "TEXT DEFAULT NULL")

            db.execSQL(
                """
                UPDATE `visit_stations`
                SET `session_id` = COALESCE(
                        `session_id`,
                        (SELECT v.`session_id` FROM `visits` v WHERE v.`visit_id` = `visit_stations`.`visit_id` LIMIT 1)
                    ),
                    `queued_at` = COALESCE(`queued_at`, `created_at`),
                    `queue_status` = CASE
                        WHEN UPPER(`station_status`) IN ('SELESAI', 'COMPLETED') THEN 'COMPLETED'
                        WHEN UPPER(`station_status`) IN ('BERJALAN', 'IN_PROGRESS') THEN 'IN_PROGRESS'
                        WHEN UPPER(`station_status`) = 'CLAIMED' THEN 'CLAIMED'
                        WHEN UPPER(`station_status`) IN ('BATAL', 'CANCELLED') THEN 'CANCELLED'
                        ELSE 'QUEUED'
                    END
                WHERE `session_id` IS NULL OR `queued_at` IS NULL
                """.trimIndent(),
            )

            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_stations_session_id_station_code_queue_status` ON `visit_stations` (`session_id`, `station_code`, `queue_status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_stations_session_id_station_code_queue_number` ON `visit_stations` (`session_id`, `station_code`, `queue_number`)")

            // 3. Perluas tabel visit_events secara aditif
            addNullableColumnIfMissing(db, "visit_events", "session_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visit_events", "previous_status", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visit_events", "new_status", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visit_events", "station_type", "TEXT DEFAULT NULL")
            db.execSQL(
                """
                UPDATE `visit_events`
                SET `session_id` = COALESCE(
                    `session_id`,
                    (SELECT v.`session_id` FROM `visits` v WHERE v.`visit_id` = `visit_events`.`visit_id` LIMIT 1)
                )
                WHERE `session_id` IS NULL
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_events_session_id` ON `visit_events` (`session_id`)")

            // 4. Buat tabel baru visit_leases (tabel ke-31 Host)
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `visit_leases` (
                    `lease_id` TEXT NOT NULL,
                    `visit_id` TEXT NOT NULL,
                    `session_id` TEXT NOT NULL,
                    `station_type` TEXT NOT NULL,
                    `user_id` TEXT NOT NULL,
                    `device_id` TEXT NOT NULL,
                    `active_lease_key` TEXT,
                    `claimed_at` INTEGER NOT NULL,
                    `expires_at` INTEGER NOT NULL,
                    `last_renewed_at` INTEGER NOT NULL,
                    `released_at` INTEGER,
                    `release_reason` TEXT,
                    `is_active` INTEGER NOT NULL,
                    `version` INTEGER NOT NULL,
                    PRIMARY KEY(`lease_id`),
                    FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`session_id`) REFERENCES `posyandu_sessions`(`session_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`device_id`) REFERENCES `devices`(`device_id`) ON UPDATE CASCADE ON DELETE RESTRICT
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_visit_leases_active_lease_key` ON `visit_leases` (`active_lease_key`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_leases_visit_id` ON `visit_leases` (`visit_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_leases_session_id` ON `visit_leases` (`session_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_leases_user_id` ON `visit_leases` (`user_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_leases_device_id` ON `visit_leases` (`device_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_leases_station_type` ON `visit_leases` (`station_type`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_leases_expires_at` ON `visit_leases` (`expires_at`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_visit_leases_is_active` ON `visit_leases` (`is_active`)")

            seedInitialRolesAndPermissions(db)

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 6, 7, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v6_to_v7",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v6 -> v7 (pendaftaran kunjungan, antrean stasiun, dan visit_leases)",
                    now,
                ),
            )
        }
    }

    /**
     * Migrasi v7 -> v8 (Tahap 7B-2):
     * - Memperluas tabel `measurements` yang sudah ada secara aditif (tanpa membuat tabel duplikat)
     *   dengan `session_id`, `measurement_group_id`, `category_at_measurement`, `device_id`,
     *   `measured_at`, `notes`, `record_status`, `correction_reason`, `corrected_at`,
     *   `corrected_by_user_id`, dan `confirm_extreme_acknowledged`.
     * - Mengisi backfill aman untuk seluruh rekaman pengukuran lama v1..v7 dari relasi `visits`
     *   dan `participants` tanpa mengubah nilai pengukuran historis.
     * - Menambahkan indeks pencarian per sesi, grup, perangkat, waktu, dan status.
     * - Mengisi permission baru `measurements.*` ke peran bawaan secara idempoten.
     */
    val MIGRATION_7_8: SafeMigration = object : SafeMigration(7, 8) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            addNullableColumnIfMissing(db, "measurements", "session_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "measurements", "measurement_group_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "measurements", "category_at_measurement", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "measurements", "device_id", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "measurements", "measured_at")) {
                db.execSQL("ALTER TABLE `measurements` ADD COLUMN `measured_at` INTEGER NOT NULL DEFAULT 0")
            }
            addNullableColumnIfMissing(db, "measurements", "notes", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "measurements", "record_status")) {
                db.execSQL("ALTER TABLE `measurements` ADD COLUMN `record_status` TEXT NOT NULL DEFAULT 'ACTIVE'")
            }
            addNullableColumnIfMissing(db, "measurements", "correction_reason", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "measurements", "corrected_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "measurements", "corrected_by_user_id", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "measurements", "confirm_extreme_acknowledged")) {
                db.execSQL("ALTER TABLE `measurements` ADD COLUMN `confirm_extreme_acknowledged` INTEGER NOT NULL DEFAULT 0")
            }

            db.execSQL(
                """
                UPDATE `measurements`
                SET `session_id` = COALESCE(
                        `session_id`,
                        (SELECT v.`session_id` FROM `visits` v WHERE v.`visit_id` = `measurements`.`visit_id` LIMIT 1)
                    ),
                    `measurement_group_id` = COALESCE(`measurement_group_id`, 'mgrp_' || `visit_id`),
                    `category_at_measurement` = COALESCE(
                        `category_at_measurement`,
                        (SELECT v.`category_at_visit` FROM `visits` v WHERE v.`visit_id` = `measurements`.`visit_id` LIMIT 1),
                        (SELECT p.`primary_category` FROM `participants` p WHERE p.`participant_id` = `measurements`.`participant_id` LIMIT 1)
                    ),
                    `device_id` = COALESCE(
                        `device_id`,
                        (SELECT v.`recorded_device_id` FROM `visits` v WHERE v.`visit_id` = `measurements`.`visit_id` LIMIT 1)
                    ),
                    `measured_at` = CASE
                        WHEN `measured_at` = 0 THEN `recorded_at`
                        ELSE `measured_at`
                    END
                WHERE `session_id` IS NULL
                   OR `measurement_group_id` IS NULL
                   OR `category_at_measurement` IS NULL
                   OR `measured_at` = 0
                """.trimIndent(),
            )

            db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_session_id` ON `measurements` (`session_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_measurement_group_id` ON `measurements` (`measurement_group_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_device_id` ON `measurements` (`device_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_measured_at` ON `measurements` (`measured_at`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_measurements_record_status` ON `measurements` (`record_status`)")

            seedInitialRolesAndPermissions(db)

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 7, 8, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v7_to_v8",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v7 -> v8 (perluasan tabel measurements & izin pengukuran dasar Tahap 7B-2)",
                    now,
                ),
            )
        }
    }

    /**
     * Migrasi v8 -> v9 (Tahap 7B-3):
     * - Memperluas tabel `examinations` yang sudah ada secara aditif (tetap 31 tabel tanpa tabel duplikat)
     *   untuk keluhan, kondisi umum, temuan pemeriksaan klinis, penilaian profesional nakes,
     *   tanda bahaya bersumber pedoman resmi, rencana tindak lanjut, rujukan, referensi pengukuran 7B-2,
     *   serta jejak koreksi tanpa menimpa riwayat kunjungan terdahulu.
     * - Mengisi backfill aman untuk rekaman `examinations` v1..v8 dari relasi `visits` dan `participants`.
     * - Menambahkan indeks pencarian per sesi, status alur kerja, status rekaman, dan waktu pemeriksaan.
     * - Melakukan seeding permission granular `examinations.*` ke peran bawaan (kader pemeriksaan tidak
     *   otomatis mendapat kewenangan temuan klinis/penilaian profesional/rujukan).
     */
    val MIGRATION_8_9: SafeMigration = object : SafeMigration(8, 9) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            addNullableColumnIfMissing(db, "examinations", "session_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "category_at_examination", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "device_id", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "examinations", "recorded_at")) {
                db.execSQL("ALTER TABLE `examinations` ADD COLUMN `recorded_at` INTEGER NOT NULL DEFAULT 0")
            }
            addNullableColumnIfMissing(db, "examinations", "recorded_by_user_id", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "examinations", "workflow_status")) {
                db.execSQL("ALTER TABLE `examinations` ADD COLUMN `workflow_status` TEXT NOT NULL DEFAULT 'NOT_EXAMINED'")
            }
            if (!hasColumn(db, "examinations", "record_status")) {
                db.execSQL("ALTER TABLE `examinations` ADD COLUMN `record_status` TEXT NOT NULL DEFAULT 'ACTIVE'")
            }
            addNullableColumnIfMissing(db, "examinations", "complaint_status", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "complaint_text", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "general_condition", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "visible_observation_note", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "kader_admin_note", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "category_specific_json", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "clinical_finding", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "professional_assessment", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "assessed_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "assessed_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "follow_up_status", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "follow_up_plan", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "examinations", "needs_attention_flag")) {
                db.execSQL("ALTER TABLE `examinations` ADD COLUMN `needs_attention_flag` INTEGER NOT NULL DEFAULT 0")
            }
            addNullableColumnIfMissing(db, "examinations", "danger_signs_json", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "guideline_source_name", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "guideline_version", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "guideline_effective_date", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "examinations", "referral_status")) {
                db.execSQL("ALTER TABLE `examinations` ADD COLUMN `referral_status` TEXT NOT NULL DEFAULT 'NONE'")
            }
            addNullableColumnIfMissing(db, "examinations", "referral_reason", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "referral_destination", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "referred_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "referred_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "measurement_group_id_ref", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "correction_reason", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "corrected_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "corrected_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "examinations", "correction_history_json", "TEXT DEFAULT NULL")

            db.execSQL(
                """
                UPDATE `examinations`
                SET `session_id` = COALESCE(
                        `session_id`,
                        (SELECT v.`session_id` FROM `visits` v WHERE v.`visit_id` = `examinations`.`visit_id` LIMIT 1)
                    ),
                    `category_at_examination` = COALESCE(
                        `category_at_examination`,
                        (SELECT v.`category_at_visit` FROM `visits` v WHERE v.`visit_id` = `examinations`.`visit_id` LIMIT 1),
                        (SELECT p.`primary_category` FROM `participants` p WHERE p.`participant_id` = `examinations`.`participant_id` LIMIT 1)
                    ),
                    `recorded_at` = CASE
                        WHEN `recorded_at` = 0 THEN `examined_at`
                        ELSE `recorded_at`
                    END,
                    `recorded_by_user_id` = COALESCE(`recorded_by_user_id`, `examined_by_user_id`),
                    `clinical_finding` = COALESCE(`clinical_finding`, `clinical_note`),
                    `workflow_status` = CASE
                        WHEN (`summary_note` IS NOT NULL OR `clinical_note` IS NOT NULL)
                            AND `workflow_status` = 'NOT_EXAMINED'
                            THEN 'EXAMINED'
                        ELSE `workflow_status`
                    END
                WHERE `session_id` IS NULL
                   OR `category_at_examination` IS NULL
                   OR `recorded_at` = 0
                   OR `recorded_by_user_id` IS NULL
                   OR (`workflow_status` = 'NOT_EXAMINED' AND (`summary_note` IS NOT NULL OR `clinical_note` IS NOT NULL))
                """.trimIndent(),
            )

            db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_session_id` ON `examinations` (`session_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_workflow_status` ON `examinations` (`workflow_status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_record_status` ON `examinations` (`record_status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_examinations_examined_at` ON `examinations` (`examined_at`)")

            seedInitialRolesAndPermissions(db)

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 8, 9, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v8_to_v9",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v8 -> v9 (perluasan tabel examinations & izin pemeriksaan kesehatan Tahap 7B-3)",
                    now,
                ),
            )
        }
    }

    private data class SeedCatalogEntry(
        val catalogItemId: String,
        val serviceCode: String,
        val serviceName: String,
        val categoryGroup: String,
        val serviceKind: String,
        val description: String,
        val defaultUnit: String?,
        val requiresAuthorizedClinicalRole: Boolean,
        val sortOrder: Int,
    )

    private val INITIAL_SERVICE_CATALOG: List<SeedCatalogEntry> = listOf(
        // 1. Bayi & Balita
        SeedCatalogEntry(
            catalogItemId = "svc_cat_bb_edukasi_gizi",
            serviceCode = "BB_EDUKASI_GIZI_POLA_MAKAN",
            serviceName = "Edukasi Gizi dan Pola Makan",
            categoryGroup = DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Edukasi ASI eksklusif, MP-ASI bergizi seimbang sesuai usia, dan pola makan anak.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 10,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_bb_konseling_tumbuh",
            serviceCode = "BB_KONSELING_TUMBUH_KEMBANG",
            serviceName = "Konseling Tumbuh Kembang",
            categoryGroup = DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Konseling pemantauan berat badan, tinggi/panjang badan, dan stimulasi perkembangan balita.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 20,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_bb_edukasi_kebersihan",
            serviceCode = "BB_EDUKASI_KESEHATAN_KEBERSIHAN",
            serviceName = "Edukasi Kesehatan dan Kebersihan",
            categoryGroup = DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Edukasi cuci tangan pakai sabun, sanitasi makanan/air, dan kebersihan anak.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 30,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_bb_pmt",
            serviceCode = "BB_PMT_PENYULUHAN",
            serviceName = "Pemberian Makanan Tambahan (PMT)",
            categoryGroup = DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
            serviceKind = DatabaseConstants.ServiceCatalogKind.BANTUAN_PRODUK,
            description = "Pemberian makanan tambahan penyuluhan atau pemulihan apabila tersedia di sesi Posyandu.",
            defaultUnit = "porsi",
            requiresAuthorizedClinicalRole = false,
            sortOrder = 40,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_bb_vitamin_suplemen",
            serviceCode = "BB_VITAMIN_SUPLEMEN",
            serviceName = "Pemberian Vitamin / Suplemen Anak",
            categoryGroup = DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
            serviceKind = DatabaseConstants.ServiceCatalogKind.BANTUAN_PRODUK,
            description = "Pemberian vitamin atau suplemen sesuai program apabila dilakukan oleh petugas berwenang.",
            defaultUnit = "kapsul",
            requiresAuthorizedClinicalRole = true,
            sortOrder = 50,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_bb_rujukan",
            serviceCode = "BB_TINDAK_LANJUT_RUJUKAN",
            serviceName = "Rujukan atau Tindak Lanjut Bayi & Balita",
            categoryGroup = DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
            serviceKind = DatabaseConstants.ServiceCatalogKind.TINDAK_LANJUT,
            description = "Pengarahan tindak lanjut atau kunjungan lanjutan ke Puskesmas/fasilitas kesehatan.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 60,
        ),
        // 2. Ibu Hamil
        SeedCatalogEntry(
            catalogItemId = "svc_cat_ih_edukasi_kehamilan",
            serviceCode = "IH_EDUKASI_KEHAMILAN",
            serviceName = "Edukasi Kehamilan",
            categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_HAMIL,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Edukasi perawatan kehamilan, aktivitas aman, dan jadwal pemeriksaan kehamilan rutin.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 10,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_ih_konseling_gizi",
            serviceCode = "IH_KONSELING_GIZI",
            serviceName = "Konseling Gizi Ibu Hamil",
            categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_HAMIL,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Konseling gizi seimbang, pemenuhan protein, zat besi, dan hidrasi selama kehamilan.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 20,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_ih_edukasi_bahaya",
            serviceCode = "IH_EDUKASI_TANDA_BAHAYA",
            serviceName = "Edukasi Tanda Bahaya Kehamilan",
            categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_HAMIL,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Edukasi pengenalan tanda bahaya kehamilan dan langkah segera ke fasilitas kesehatan.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 30,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_ih_persiapan_persalinan",
            serviceCode = "IH_EDUKASI_PERSIAPAN_PERSALINAN",
            serviceName = "Edukasi Persiapan Persalinan",
            categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_HAMIL,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Edukasi rencana persalinan aman di fasilitas kesehatan (P4K), pendamping, dan perlengkapan.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 40,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_ih_suplemen",
            serviceCode = "IH_PEMBERIAN_SUPLEMEN",
            serviceName = "Pemberian Suplemen Ibu Hamil",
            categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_HAMIL,
            serviceKind = DatabaseConstants.ServiceCatalogKind.BANTUAN_PRODUK,
            description = "Pemberian suplemen program sesuai ketentuan apabila dicatat oleh petugas berwenang.",
            defaultUnit = "paket",
            requiresAuthorizedClinicalRole = true,
            sortOrder = 50,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_ih_rujukan",
            serviceCode = "IH_TINDAK_LANJUT_RUJUKAN",
            serviceName = "Tindak Lanjut atau Rujukan Ibu Hamil",
            categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_HAMIL,
            serviceKind = DatabaseConstants.ServiceCatalogKind.TINDAK_LANJUT,
            description = "Arahan tindak lanjut atau rujukan kehamilan ke bidan/Puskesmas.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 60,
        ),
        // 3. Ibu Nifas / Menyusui
        SeedCatalogEntry(
            catalogItemId = "svc_cat_in_konseling_asi",
            serviceCode = "IN_KONSELING_ASI_MENYUSUI",
            serviceName = "Konseling ASI dan Menyusui",
            categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Konseling teknik menyusui, perlekatan yang nyaman, dan kecukupan ASI.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 10,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_in_edukasi_gizi_nifas",
            serviceCode = "IN_EDUKASI_GIZI_NIFAS",
            serviceName = "Edukasi Gizi Ibu Nifas",
            categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Edukasi asupan gizi seimbang dan cairan untuk pemulihan masa nifas serta menyusui.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 20,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_in_edukasi_perawatan",
            serviceCode = "IN_EDUKASI_PERAWATAN_PASCA_PERSALINAN",
            serviceName = "Edukasi Perawatan Pasca Persalinan",
            categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Edukasi kebersihan nifas, istirahat cukup, dan pengenalan tanda bahaya masa nifas.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 30,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_in_dukungan_program",
            serviceCode = "IN_DUKUNGAN_PROGRAM_BANTUAN",
            serviceName = "Dukungan Program / Bantuan Ibu Nifas",
            categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI,
            serviceKind = DatabaseConstants.ServiceCatalogKind.BANTUAN_PRODUK,
            description = "Pencatatan dukungan program atau bantuan yang tersedia bagi ibu nifas/menyusui.",
            defaultUnit = "paket",
            requiresAuthorizedClinicalRole = false,
            sortOrder = 40,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_in_tindak_lanjut",
            serviceCode = "IN_TINDAK_LANJUT_RUJUKAN",
            serviceName = "Tindak Lanjut Ibu Nifas / Menyusui",
            categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI,
            serviceKind = DatabaseConstants.ServiceCatalogKind.TINDAK_LANJUT,
            description = "Arahan tindak lanjut nifas/menyusui ke petugas kesehatan atau Puskesmas.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 50,
        ),
        // 4. Lansia
        SeedCatalogEntry(
            catalogItemId = "svc_cat_ln_edukasi_gaya_hidup",
            serviceCode = "LN_EDUKASI_GAYA_HIDUP_SEHAT",
            serviceName = "Edukasi Gaya Hidup Sehat",
            categoryGroup = DatabaseConstants.SessionCategoryScope.LANSIA,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Edukasi pola tidur sehat, kebersihan diri, dan pengelolaan stres pada lansia.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 10,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_ln_edukasi_gizi_aktivitas",
            serviceCode = "LN_EDUKASI_GIZI_AKTIVITAS_FISIK",
            serviceName = "Edukasi Gizi dan Aktivitas Fisik",
            categoryGroup = DatabaseConstants.SessionCategoryScope.LANSIA,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Edukasi diet seimbang rendah garam/gula dan aktivitas fisik ringan sesuai kemampuan.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 20,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_ln_konseling_rutin",
            serviceCode = "LN_KONSELING_PEMANTAUAN_RUTIN",
            serviceName = "Konseling Pemantauan Kesehatan Rutin",
            categoryGroup = DatabaseConstants.SessionCategoryScope.LANSIA,
            serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
            description = "Konseling keteraturan kunjungan Posyandu dan pemantauan kondisi berkala di faskes.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 30,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_ln_dukungan_program",
            serviceCode = "LN_DUKUNGAN_PROGRAM_LANSIA",
            serviceName = "Pemberian Makanan Tambahan / Dukungan Lansia",
            categoryGroup = DatabaseConstants.SessionCategoryScope.LANSIA,
            serviceKind = DatabaseConstants.ServiceCatalogKind.BANTUAN_PRODUK,
            description = "Pencatatan PMT atau dukungan program lansia apabila tersedia pada sesi.",
            defaultUnit = "porsi",
            requiresAuthorizedClinicalRole = false,
            sortOrder = 40,
        ),
        SeedCatalogEntry(
            catalogItemId = "svc_cat_ln_rujukan",
            serviceCode = "LN_RUJUKAN_TINDAK_LANJUT",
            serviceName = "Rujukan atau Tindak Lanjut Lansia",
            categoryGroup = DatabaseConstants.SessionCategoryScope.LANSIA,
            serviceKind = DatabaseConstants.ServiceCatalogKind.TINDAK_LANJUT,
            description = "Pengarahan tindak lanjut atau rujukan lansia ke fasilitas kesehatan.",
            defaultUnit = null,
            requiresAuthorizedClinicalRole = false,
            sortOrder = 50,
        ),
    )

    fun seedInitialServiceCatalog(
        db: SupportSQLiteDatabase,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        INITIAL_SERVICE_CATALOG.forEach { entry ->
            db.execSQL(
                """
                INSERT OR IGNORE INTO `service_catalog` (
                    catalog_item_id, service_code, service_name, category_group,
                    service_kind, description, default_unit,
                    requires_authorized_clinical_role, sort_order,
                    is_active, is_deleted, deleted_at, deleted_by_user_id,
                    created_at, updated_at, created_by_user_id, updated_by_user_id, version
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 0, NULL, NULL, ?, ?, NULL, NULL, 1)
                """.trimIndent(),
                arrayOf<Any?>(
                    entry.catalogItemId,
                    entry.serviceCode,
                    entry.serviceName,
                    entry.categoryGroup,
                    entry.serviceKind,
                    entry.description,
                    entry.defaultUnit,
                    if (entry.requiresAuthorizedClinicalRole) 1 else 0,
                    entry.sortOrder,
                    nowMillis,
                    nowMillis,
                ),
            )
        }
    }

    /**
     * Migrasi v9 -> v10 (Tahap 7B-4):
     * - Menambahkan tabel `service_catalog` (tabel ke-32 Host) untuk katalog layanan Posyandu
     *   yang dapat dikonfigurasi per kelompok sasaran.
     * - Memperluas tabel `services` yang sudah ada secara aditif (tanpa tabel duplikat)
     *   untuk mencatat jenis layanan, edukasi/konseling, bantuan/produk, petugas, waktu,
     *   catatan, rekomendasi tindak lanjut, riwayat koreksi, idempotency_key, dan status layanan kanonis.
     * - Melakukan backfill aman pada baris `services` lama (`DIBERIKAN`/`SELESAI` -> `COMPLETED`)
     *   serta seeding katalog layanan awal dan permission granular `services.*`.
     */
    val MIGRATION_9_10: SafeMigration = object : SafeMigration(9, 10) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `service_catalog` (
                    `catalog_item_id` TEXT NOT NULL,
                    `service_code` TEXT NOT NULL,
                    `service_name` TEXT NOT NULL,
                    `category_group` TEXT NOT NULL,
                    `service_kind` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `default_unit` TEXT,
                    `requires_authorized_clinical_role` INTEGER NOT NULL DEFAULT 0,
                    `sort_order` INTEGER NOT NULL DEFAULT 100,
                    `is_active` INTEGER NOT NULL DEFAULT 1,
                    `is_deleted` INTEGER NOT NULL DEFAULT 0,
                    `deleted_at` INTEGER,
                    `deleted_by_user_id` TEXT,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `created_by_user_id` TEXT,
                    `updated_by_user_id` TEXT,
                    `version` INTEGER NOT NULL DEFAULT 1,
                    PRIMARY KEY(`catalog_item_id`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_service_catalog_service_code` ON `service_catalog` (`service_code`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_catalog_category_group` ON `service_catalog` (`category_group`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_catalog_service_kind` ON `service_catalog` (`service_kind`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_catalog_is_active` ON `service_catalog` (`is_active`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_service_catalog_is_deleted` ON `service_catalog` (`is_deleted`)")

            addNullableColumnIfMissing(db, "services", "session_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "category_at_service", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "device_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "catalog_item_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "service_code", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "service_name", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "service_description", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "services", "recording_kind")) {
                db.execSQL("ALTER TABLE `services` ADD COLUMN `recording_kind` TEXT NOT NULL DEFAULT 'SERVICE_GIVEN'")
            }
            addNullableColumnIfMissing(db, "services", "provider_name_snapshot", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "notes", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "not_provided_reason", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "deferral_reason", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "product_name", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "product_quantity", "REAL DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "product_unit", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "product_given_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "follow_up_reason", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "follow_up_type", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "follow_up_suggested_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "follow_up_suggested_by_name", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "follow_up_planned_date", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "follow_up_status", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "follow_up_notes", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "completed_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "completed_by_user_id", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "services", "record_status")) {
                db.execSQL("ALTER TABLE `services` ADD COLUMN `record_status` TEXT NOT NULL DEFAULT 'ACTIVE'")
            }
            addNullableColumnIfMissing(db, "services", "correction_reason", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "corrected_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "corrected_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "correction_history_json", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "services", "idempotency_key", "TEXT DEFAULT NULL")

            db.execSQL(
                """
                UPDATE `services`
                SET `session_id` = COALESCE(
                        `session_id`,
                        (SELECT v.`session_id` FROM `visits` v WHERE v.`visit_id` = `services`.`visit_id` LIMIT 1)
                    ),
                    `category_at_service` = COALESCE(
                        `category_at_service`,
                        (SELECT v.`category_at_visit` FROM `visits` v WHERE v.`visit_id` = `services`.`visit_id` LIMIT 1),
                        (SELECT p.`primary_category` FROM `participants` p WHERE p.`participant_id` = `services`.`participant_id` LIMIT 1)
                    ),
                    `service_code` = COALESCE(`service_code`, `service_type`),
                    `service_name` = COALESCE(`service_name`, `service_type`),
                    `service_status` = CASE
                        WHEN UPPER(`service_status`) IN ('DIBERIKAN', 'SELESAI', 'COMPLETED') THEN 'COMPLETED'
                        ELSE `service_status`
                    END,
                    `completed_at` = CASE
                        WHEN UPPER(`service_status`) IN ('DIBERIKAN', 'SELESAI', 'COMPLETED')
                            THEN COALESCE(`completed_at`, `provided_at`)
                        ELSE `completed_at`
                    END,
                    `completed_by_user_id` = CASE
                        WHEN UPPER(`service_status`) IN ('DIBERIKAN', 'SELESAI', 'COMPLETED')
                            THEN COALESCE(`completed_by_user_id`, `provided_by_user_id`)
                        ELSE `completed_by_user_id`
                    END
                WHERE `session_id` IS NULL
                   OR `category_at_service` IS NULL
                   OR `service_code` IS NULL
                   OR `service_name` IS NULL
                   OR UPPER(`service_status`) IN ('DIBERIKAN', 'SELESAI')
                """.trimIndent(),
            )

            db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_session_id` ON `services` (`session_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_catalog_item_id` ON `services` (`catalog_item_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_service_status` ON `services` (`service_status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_recording_kind` ON `services` (`recording_kind`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_record_status` ON `services` (`record_status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_services_provided_at` ON `services` (`provided_at`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_services_idempotency_key` ON `services` (`idempotency_key`)")

            seedInitialRolesAndPermissions(db)
            seedInitialServiceCatalog(db)

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 9, 10, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v9_to_v10",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v9 -> v10 (katalog service_catalog & perluasan tabel services Tahap 7B-4)",
                    now,
                ),
            )
        }
    }

    private data class SeedFollowUpCategoryEntry(
        val categoryId: String,
        val categoryCode: String,
        val categoryName: String,
        val description: String,
        val defaultActivityType: String,
        val sortOrder: Int,
    )

    private val INITIAL_FOLLOW_UP_CATEGORIES = listOf(
        SeedFollowUpCategoryEntry(
            categoryId = "fup_cat_pemantauan_ulang",
            categoryCode = "PEMANTAUAN_ULANG_POSYANDU",
            categoryName = "Pemantauan ulang di Posyandu",
            description = "Pemantauan lanjutan peserta pada kegiatan Posyandu berikutnya.",
            defaultActivityType = DatabaseConstants.FollowUpActivityType.POSYANDU_MONITORING,
            sortOrder = 10,
        ),
        SeedFollowUpCategoryEntry(
            categoryId = "fup_cat_pemeriksaan_nakes",
            categoryCode = "PEMERIKSAAN_ULANG_NAKES",
            categoryName = "Pemeriksaan ulang oleh tenaga kesehatan",
            description = "Evaluasi ulang oleh bidan, perawat, atau dokter sesuai jadwal.",
            defaultActivityType = DatabaseConstants.FollowUpActivityType.NAKES_RECHECK,
            sortOrder = 20,
        ),
        SeedFollowUpCategoryEntry(
            categoryId = "fup_cat_konseling_lanjutan",
            categoryCode = "KONSELING_LANJUTAN",
            categoryName = "Konseling lanjutan",
            description = "Edukasi dan konseling lanjutan gizi, pengasuhan, kehamilan, menyusui, atau lansia.",
            defaultActivityType = DatabaseConstants.FollowUpActivityType.COUNSELING,
            sortOrder = 30,
        ),
        SeedFollowUpCategoryEntry(
            categoryId = "fup_cat_kunjungan_rumah",
            categoryCode = "KUNJUNGAN_RUMAH",
            categoryName = "Kunjungan rumah",
            description = "Kunjungan kader atau petugas ke rumah peserta tanpa pelacakan GPS otomatis.",
            defaultActivityType = DatabaseConstants.FollowUpActivityType.HOME_VISIT,
            sortOrder = 40,
        ),
        SeedFollowUpCategoryEntry(
            categoryId = "fup_cat_rujukan_puskesmas",
            categoryCode = "RUJUKAN_PUSKESMAS",
            categoryName = "Rujukan ke Puskesmas",
            description = "Tindak lanjut rujukan peserta ke Puskesmas wilayah kerja.",
            defaultActivityType = DatabaseConstants.FollowUpActivityType.REFERRAL,
            sortOrder = 50,
        ),
        SeedFollowUpCategoryEntry(
            categoryId = "fup_cat_rujukan_faskes_lain",
            categoryCode = "RUJUKAN_FASKES_LAIN",
            categoryName = "Rujukan ke fasilitas kesehatan lain",
            description = "Tindak lanjut rujukan peserta ke rumah sakit, klinik, atau faskes lain yang dipilih petugas.",
            defaultActivityType = DatabaseConstants.FollowUpActivityType.REFERRAL,
            sortOrder = 60,
        ),
        SeedFollowUpCategoryEntry(
            categoryId = "fup_cat_administratif",
            categoryCode = "TINDAK_LANJUT_ADMINISTRATIF",
            categoryName = "Tindak lanjut administratif",
            description = "Kelengkapan data kependudukan, buku KIA, atau administrasi kepesertaan.",
            defaultActivityType = DatabaseConstants.FollowUpActivityType.ADMINISTRATIVE,
            sortOrder = 70,
        ),
        SeedFollowUpCategoryEntry(
            categoryId = "fup_cat_lainnya",
            categoryCode = "LAINNYA",
            categoryName = "Lainnya",
            description = "Jenis tindak lanjut lain sesuai kebutuhan operasional Posyandu.",
            defaultActivityType = DatabaseConstants.FollowUpActivityType.OTHER,
            sortOrder = 80,
        ),
    )

    fun seedInitialFollowUpCategories(
        db: SupportSQLiteDatabase,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        INITIAL_FOLLOW_UP_CATEGORIES.forEach { entry ->
            db.execSQL(
                """
                INSERT OR IGNORE INTO `follow_up_categories` (
                    category_id, category_code, category_name, description,
                    default_activity_type, sort_order, is_active, is_deleted,
                    deleted_at, deleted_by_user_id, created_at, updated_at,
                    created_by_user_id, updated_by_user_id, version
                ) VALUES (?, ?, ?, ?, ?, ?, 1, 0, NULL, NULL, ?, ?, NULL, NULL, 1)
                """.trimIndent(),
                arrayOf<Any?>(
                    entry.categoryId,
                    entry.categoryCode,
                    entry.categoryName,
                    entry.description,
                    entry.defaultActivityType,
                    entry.sortOrder,
                    nowMillis,
                    nowMillis,
                ),
            )
        }
    }

    /**
     * Migrasi v10 -> v11 (Tahap 7B-5):
     * - Menambahkan 4 tabel terstruktur untuk Modul Tindak Lanjut dan Rujukan Peserta
     *   (`follow_up_categories`, `follow_ups`, `follow_up_history`, `referrals`) sehingga total tabel Host menjadi 36.
     * - Menjaga seluruh data pengukuran, pemeriksaan, layanan, kunjungan, sesi, dan peserta tetap utuh.
     * - Mengisi kategori tindak lanjut awal serta 12 permission granular `followups.*` dan `referrals.*`.
     */
    val MIGRATION_10_11: SafeMigration = object : SafeMigration(10, 11) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `follow_up_categories` (
                    `category_id` TEXT NOT NULL,
                    `category_code` TEXT NOT NULL,
                    `category_name` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `default_activity_type` TEXT NOT NULL,
                    `sort_order` INTEGER NOT NULL DEFAULT 100,
                    `is_active` INTEGER NOT NULL DEFAULT 1,
                    `is_deleted` INTEGER NOT NULL DEFAULT 0,
                    `deleted_at` INTEGER,
                    `deleted_by_user_id` TEXT,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `created_by_user_id` TEXT,
                    `updated_by_user_id` TEXT,
                    `version` INTEGER NOT NULL DEFAULT 1,
                    PRIMARY KEY(`category_id`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_follow_up_categories_category_code` ON `follow_up_categories` (`category_code`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_up_categories_is_active` ON `follow_up_categories` (`is_active`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_up_categories_is_deleted` ON `follow_up_categories` (`is_deleted`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `follow_ups` (
                    `follow_up_id` TEXT NOT NULL,
                    `participant_id` TEXT NOT NULL,
                    `visit_id` TEXT,
                    `session_id` TEXT,
                    `source_type` TEXT NOT NULL,
                    `source_record_id` TEXT,
                    `source_measurement_group_id` TEXT,
                    `source_examination_id` TEXT,
                    `source_service_id` TEXT,
                    `participant_category` TEXT NOT NULL,
                    `category_id` TEXT,
                    `category_code` TEXT NOT NULL,
                    `category_name` TEXT NOT NULL,
                    `activity_type` TEXT NOT NULL,
                    `reason` TEXT NOT NULL,
                    `description` TEXT,
                    `priority` TEXT NOT NULL,
                    `created_date` TEXT NOT NULL,
                    `planned_date` TEXT,
                    `assigned_to_user_id` TEXT,
                    `assigned_by_user_id` TEXT,
                    `assigned_at` INTEGER,
                    `status` TEXT NOT NULL,
                    `notes` TEXT,
                    `execution_status` TEXT,
                    `executed_at` INTEGER,
                    `executed_by_user_id` TEXT,
                    `execution_notes` TEXT,
                    `declined_reason` TEXT,
                    `cancellation_reason` TEXT,
                    `cancelled_at` INTEGER,
                    `cancelled_by_user_id` TEXT,
                    `completed_at` INTEGER,
                    `completed_by_user_id` TEXT,
                    `completion_result` TEXT,
                    `active_source_key` TEXT,
                    `idempotency_key` TEXT,
                    `recorded_device_id` TEXT,
                    `is_deleted` INTEGER NOT NULL DEFAULT 0,
                    `deleted_at` INTEGER,
                    `deleted_by_user_id` TEXT,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `created_by_user_id` TEXT,
                    `updated_by_user_id` TEXT,
                    `version` INTEGER NOT NULL DEFAULT 1,
                    PRIMARY KEY(`follow_up_id`),
                    FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`session_id`) REFERENCES `posyandu_sessions`(`session_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`category_id`) REFERENCES `follow_up_categories`(`category_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`assigned_to_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_participant_id` ON `follow_ups` (`participant_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_visit_id` ON `follow_ups` (`visit_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_session_id` ON `follow_ups` (`session_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_category_id` ON `follow_ups` (`category_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_category_code` ON `follow_ups` (`category_code`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_source_type` ON `follow_ups` (`source_type`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_source_record_id` ON `follow_ups` (`source_record_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_status` ON `follow_ups` (`status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_priority` ON `follow_ups` (`priority`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_planned_date` ON `follow_ups` (`planned_date`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_assigned_to_user_id` ON `follow_ups` (`assigned_to_user_id`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_follow_ups_active_source_key` ON `follow_ups` (`active_source_key`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_follow_ups_idempotency_key` ON `follow_ups` (`idempotency_key`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_ups_is_deleted` ON `follow_ups` (`is_deleted`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `follow_up_history` (
                    `history_id` TEXT NOT NULL,
                    `follow_up_id` TEXT NOT NULL,
                    `participant_id` TEXT NOT NULL,
                    `action_type` TEXT NOT NULL,
                    `from_status` TEXT,
                    `to_status` TEXT,
                    `summary` TEXT NOT NULL,
                    `detail_note` TEXT,
                    `actor_user_id` TEXT,
                    `actor_name_snapshot` TEXT,
                    `actor_device_id` TEXT,
                    `occurred_at` INTEGER NOT NULL,
                    PRIMARY KEY(`history_id`),
                    FOREIGN KEY(`follow_up_id`) REFERENCES `follow_ups`(`follow_up_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_up_history_follow_up_id` ON `follow_up_history` (`follow_up_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_up_history_participant_id` ON `follow_up_history` (`participant_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_follow_up_history_occurred_at` ON `follow_up_history` (`occurred_at`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `referrals` (
                    `referral_id` TEXT NOT NULL,
                    `follow_up_id` TEXT,
                    `participant_id` TEXT NOT NULL,
                    `visit_id` TEXT,
                    `session_id` TEXT,
                    `source_examination_id` TEXT,
                    `source_service_id` TEXT,
                    `participant_category` TEXT NOT NULL,
                    `referral_reason` TEXT NOT NULL,
                    `basis_findings` TEXT,
                    `recommending_officer_user_id` TEXT,
                    `recommending_officer_name` TEXT,
                    `destination_facility` TEXT NOT NULL,
                    `referral_date` TEXT NOT NULL,
                    `document_number` TEXT,
                    `document_notes` TEXT,
                    `status` TEXT NOT NULL,
                    `approved_by_user_id` TEXT,
                    `approved_by_name` TEXT,
                    `approved_at` INTEGER,
                    `approval_note` TEXT,
                    `result_notes` TEXT,
                    `completed_at` INTEGER,
                    `completed_by_user_id` TEXT,
                    `cancellation_reason` TEXT,
                    `cancelled_at` INTEGER,
                    `cancelled_by_user_id` TEXT,
                    `idempotency_key` TEXT,
                    `recorded_device_id` TEXT,
                    `is_deleted` INTEGER NOT NULL DEFAULT 0,
                    `deleted_at` INTEGER,
                    `deleted_by_user_id` TEXT,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `created_by_user_id` TEXT,
                    `updated_by_user_id` TEXT,
                    `version` INTEGER NOT NULL DEFAULT 1,
                    PRIMARY KEY(`referral_id`),
                    FOREIGN KEY(`follow_up_id`) REFERENCES `follow_ups`(`follow_up_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`participant_id`) REFERENCES `participants`(`participant_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`visit_id`) REFERENCES `visits`(`visit_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`session_id`) REFERENCES `posyandu_sessions`(`session_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
                    FOREIGN KEY(`recommending_officer_user_id`) REFERENCES `users`(`user_id`) ON UPDATE CASCADE ON DELETE RESTRICT
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_referrals_follow_up_id` ON `referrals` (`follow_up_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_referrals_participant_id` ON `referrals` (`participant_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_referrals_visit_id` ON `referrals` (`visit_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_referrals_session_id` ON `referrals` (`session_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_referrals_recommending_officer_user_id` ON `referrals` (`recommending_officer_user_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_referrals_status` ON `referrals` (`status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_referrals_referral_date` ON `referrals` (`referral_date`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_referrals_idempotency_key` ON `referrals` (`idempotency_key`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_referrals_is_deleted` ON `referrals` (`is_deleted`)")

            seedInitialRolesAndPermissions(db)
            seedInitialFollowUpCategories(db)

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 10, 11, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v10_to_v11",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v10 -> v11 (modul tindak lanjut & rujukan Tahap 7B-5: 36 tabel)",
                    now,
                ),
            )
        }
    }

    /**
     * Migrasi v11 -> v12 (Tahap 7B-6):
     * - Memperluas secara aditif tabel `visits`, `visit_stations`, dan `posyandu_sessions` tanpa menambah
     *   tabel ringkasan redundan (tetap 36 tabel Host).
     * - Menambahkan dukungan keputusan penyelesaian kunjungan, disposisi/pengecualian tahap beralasan,
     *   kunci idempotensi penyelesaian & penutupan sesi, serta penanda/alasan koreksi pasca-selesai/tutup.
     * - Mengisi `stage_disposition` awal untuk stasiun kunjungan yang sudah selesai atau dibatalkan,
     *   serta menyemai 5 izin granular Tahap 7B-6 tanpa memberikannya otomatis ke peran kader biasa.
     */
    val MIGRATION_11_12: SafeMigration = object : SafeMigration(11, 12) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            addNullableColumnIfMissing(db, "posyandu_sessions", "closing_review_idempotency_key", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "last_corrected_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "last_corrected_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "posyandu_sessions", "last_correction_reason", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "posyandu_sessions", "correction_count")) {
                db.execSQL("ALTER TABLE `posyandu_sessions` ADD COLUMN `correction_count` INTEGER NOT NULL DEFAULT 0")
            }
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_posyandu_sessions_closing_review_idempotency_key` ON `posyandu_sessions` (`closing_review_idempotency_key`)",
            )

            addNullableColumnIfMissing(db, "visits", "completed_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "completed_device_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "completion_decision", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "completion_note", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "completion_idempotency_key", "TEXT DEFAULT NULL")
            if (!hasColumn(db, "visits", "requires_correction")) {
                db.execSQL("ALTER TABLE `visits` ADD COLUMN `requires_correction` INTEGER NOT NULL DEFAULT 0")
            }
            addNullableColumnIfMissing(db, "visits", "last_corrected_at", "INTEGER DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "last_corrected_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visits", "last_correction_reason", "TEXT DEFAULT NULL")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_visits_completion_idempotency_key` ON `visits` (`completion_idempotency_key`)",
            )

            addNullableColumnIfMissing(db, "visit_stations", "stage_disposition", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visit_stations", "exception_code", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visit_stations", "exception_reason", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visit_stations", "exception_by_user_id", "TEXT DEFAULT NULL")
            addNullableColumnIfMissing(db, "visit_stations", "exception_at", "INTEGER DEFAULT NULL")

            // Backfill aman untuk kunjungan & stasiun historis sebelum v12 tanpa mengubah nilai klinis
            db.execSQL(
                """
                UPDATE `visits`
                SET `completion_decision` = '${DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE}'
                WHERE `is_deleted` = 0
                  AND `visit_status` IN ('${DatabaseConstants.VisitStatus.COMPLETED}', '${DatabaseConstants.VisitStatus.SELESAI}')
                  AND `completion_decision` IS NULL
                """.trimIndent(),
            )
            db.execSQL(
                """
                UPDATE `visit_stations`
                SET `stage_disposition` = CASE
                    WHEN `queue_status` IN ('${DatabaseConstants.StationQueueStatus.COMPLETED}', '${DatabaseConstants.VisitStatus.SELESAI}') THEN '${DatabaseConstants.VisitStageDisposition.COMPLETED}'
                    WHEN `queue_status` IN ('${DatabaseConstants.StationQueueStatus.CANCELLED}', '${DatabaseConstants.VisitStatus.BATAL}') THEN '${DatabaseConstants.VisitStageDisposition.CANCELLED}'
                    WHEN `queue_status` IN ('${DatabaseConstants.StationQueueStatus.IN_PROGRESS}', '${DatabaseConstants.VisitStatus.BERJALAN}') THEN '${DatabaseConstants.VisitStageDisposition.IN_PROGRESS}'
                    ELSE '${DatabaseConstants.VisitStageDisposition.PENDING}'
                END
                WHERE `stage_disposition` IS NULL
                """.trimIndent(),
            )

            seedInitialRolesAndPermissions(db)

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 11, 12, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v11_to_v12",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v11 -> v12 (penyelesaian kunjungan, rekap operasional & pratinjau tutup sesi Tahap 7B-6: 36 tabel)",
                    now,
                ),
            )
        }
    }

    /**
     * Migrasi v12 -> v13 (Tahap 8C):
     * - Menambahkan tabel `host_change_journal` dengan `change_sequence` autoincrement monotonik
     *   untuk sinkronisasi perubahan Host -> Client secara incremental & konsisten.
     * - Melakukan backfill baseline aman untuk keluarga, peserta, dan sesi eksisting tanpa
     *   menyimpan NIK, nomor KK, PIN, atau token rahasia di dalam payload jurnal.
     */
    val MIGRATION_12_13: SafeMigration = object : SafeMigration(12, 13) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `host_change_journal` (
                    `change_sequence` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `change_id` TEXT NOT NULL,
                    `entity_type` TEXT NOT NULL,
                    `entity_id` TEXT NOT NULL,
                    `operation` TEXT NOT NULL,
                    `entity_version` INTEGER NOT NULL,
                    `payload_json` TEXT,
                    `tombstone` INTEGER NOT NULL,
                    `actor_user_id` TEXT,
                    `origin_device_id` TEXT,
                    `changed_at` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_host_change_journal_change_id` ON `host_change_journal` (`change_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_host_change_journal_entity_type_entity_id` ON `host_change_journal` (`entity_type`, `entity_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_host_change_journal_changed_at` ON `host_change_journal` (`changed_at`)",
            )

            // Backfill keluarga eksisting tanpa nomor KK
            db.query(
                "SELECT family_id, head_of_family_name, address, rt, rw, village, notes, is_deleted, updated_at, updated_by_user_id, version FROM families",
            ).use { c ->
                while (c.moveToNext()) {
                    val famId = c.getString(0)
                    val isDel = c.getInt(7) != 0
                    val updatedAt = c.getLong(8)
                    val actorId = if (c.isNull(9)) null else c.getString(9)
                    val ver = c.getLong(10)
                    val payload = JSONObject().apply {
                        put("familyId", famId)
                        put("headOfFamilyName", c.getString(1))
                        put("address", c.getString(2))
                        put("rt", if (c.isNull(3)) JSONObject.NULL else c.getString(3))
                        put("rw", c.getString(4))
                        put("village", c.getString(5))
                        put("notes", if (c.isNull(6)) JSONObject.NULL else c.getString(6))
                        put("isDeleted", isDel)
                        put("version", ver)
                        put("updatedAt", updatedAt)
                    }.toString()
                    db.execSQL(
                        """
                        INSERT INTO `host_change_journal` (
                            change_id, entity_type, entity_id, operation, entity_version,
                            payload_json, tombstone, actor_user_id, origin_device_id, changed_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)
                        """.trimIndent(),
                        arrayOf<Any?>(
                            IdGenerator.newPermanentId("chg"),
                            DatabaseConstants.InboundSyncEntityType.FAMILY,
                            famId,
                            if (isDel) DatabaseConstants.InboundChangeOperation.ARCHIVE else DatabaseConstants.InboundChangeOperation.INSERT,
                            ver,
                            payload,
                            if (isDel) 1 else 0,
                            actorId,
                            updatedAt,
                        ),
                    )
                }
            }

            // Kumpulkan kontak utama & QR aktif untuk backfill peserta tanpa pernah menyertakan NIK
            val primaryContacts = mutableMapOf<String, String>()
            db.query(
                "SELECT participant_id, contact_value FROM participant_contacts WHERE is_deleted = 0 AND is_primary = 1 ORDER BY created_at ASC",
            ).use { c ->
                while (c.moveToNext()) {
                    val pid = c.getString(0)
                    val valStr = c.getString(1)
                    if (!primaryContacts.containsKey(pid) && !valStr.isNullOrBlank()) {
                        primaryContacts[pid] = valStr
                    }
                }
            }
            val activeQrTokens = mutableMapOf<String, String>()
            db.query(
                "SELECT participant_id, qr_token FROM participant_qr WHERE is_deleted = 0 AND is_active = 1 ORDER BY issued_at DESC",
            ).use { c ->
                while (c.moveToNext()) {
                    val pid = c.getString(0)
                    val tok = c.getString(1)
                    if (!activeQrTokens.containsKey(pid) && !tok.isNullOrBlank()) {
                        activeQrTokens[pid] = tok
                    }
                }
            }

            db.query(
                """
                SELECT participant_id, family_id, participant_code, full_name, normalized_name,
                       gender, birth_date, primary_category, address, status,
                       guardian_name, guardian_relationship, registration_note,
                       is_deleted, updated_at, updated_by_user_id, version
                FROM participants
                """.trimIndent(),
            ).use { c ->
                while (c.moveToNext()) {
                    val pid = c.getString(0)
                    val isDel = c.getInt(13) != 0
                    val updatedAt = c.getLong(14)
                    val actorId = if (c.isNull(15)) null else c.getString(15)
                    val ver = c.getLong(16)
                    val payload = JSONObject().apply {
                        put("participantId", pid)
                        put("familyId", if (c.isNull(1)) JSONObject.NULL else c.getString(1))
                        put("participantCode", c.getString(2))
                        put("fullName", c.getString(3))
                        put("normalizedName", c.getString(4))
                        put("gender", c.getString(5))
                        put("birthDate", c.getString(6))
                        put("primaryCategory", c.getString(7))
                        put("address", c.getString(8))
                        put("status", c.getString(9))
                        put("guardianName", if (c.isNull(10)) JSONObject.NULL else c.getString(10))
                        put("guardianRelationship", if (c.isNull(11)) JSONObject.NULL else c.getString(11))
                        put("registrationNote", if (c.isNull(12)) JSONObject.NULL else c.getString(12))
                        put("primaryContact", primaryContacts[pid] ?: JSONObject.NULL)
                        put("qrToken", activeQrTokens[pid] ?: JSONObject.NULL)
                        put("isDeleted", isDel)
                        put("version", ver)
                        put("updatedAt", updatedAt)
                    }.toString()
                    db.execSQL(
                        """
                        INSERT INTO `host_change_journal` (
                            change_id, entity_type, entity_id, operation, entity_version,
                            payload_json, tombstone, actor_user_id, origin_device_id, changed_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)
                        """.trimIndent(),
                        arrayOf<Any?>(
                            IdGenerator.newPermanentId("chg"),
                            DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                            pid,
                            if (isDel) DatabaseConstants.InboundChangeOperation.ARCHIVE else DatabaseConstants.InboundChangeOperation.INSERT,
                            ver,
                            payload,
                            if (isDel) 1 else 0,
                            actorId,
                            updatedAt,
                        ),
                    )
                }
            }

            // Backfill sesi Posyandu eksisting
            db.query(
                """
                SELECT session_id, session_code, session_date, title, location_name, status,
                       target_category_scope, notes, person_in_charge_user_id,
                       is_deleted, updated_at, updated_by_user_id, version
                FROM posyandu_sessions
                """.trimIndent(),
            ).use { c ->
                while (c.moveToNext()) {
                    val sid = c.getString(0)
                    val isDel = c.getInt(9) != 0
                    val updatedAt = c.getLong(10)
                    val actorId = if (c.isNull(11)) null else c.getString(11)
                    val ver = c.getLong(12)
                    val payload = JSONObject().apply {
                        put("sessionId", sid)
                        put("sessionCode", c.getString(1))
                        put("sessionDate", c.getString(2))
                        put("title", c.getString(3))
                        put("locationName", c.getString(4))
                        put("status", DatabaseConstants.SessionStatus.normalizeCanonical(c.getString(5)))
                        put("targetCategoryScope", c.getString(6))
                        put("notes", if (c.isNull(7)) JSONObject.NULL else c.getString(7))
                        put("personInChargeUserId", if (c.isNull(8)) JSONObject.NULL else c.getString(8))
                        put("isDeleted", isDel)
                        put("version", ver)
                        put("updatedAt", updatedAt)
                    }.toString()
                    db.execSQL(
                        """
                        INSERT INTO `host_change_journal` (
                            change_id, entity_type, entity_id, operation, entity_version,
                            payload_json, tombstone, actor_user_id, origin_device_id, changed_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)
                        """.trimIndent(),
                        arrayOf<Any?>(
                            IdGenerator.newPermanentId("chg"),
                            DatabaseConstants.InboundSyncEntityType.SESSION,
                            sid,
                            if (isDel) DatabaseConstants.InboundChangeOperation.TOMBSTONE else DatabaseConstants.InboundChangeOperation.INSERT,
                            ver,
                            payload,
                            if (isDel) 1 else 0,
                            actorId,
                            updatedAt,
                        ),
                    )
                }
            }

            val now = System.currentTimeMillis()
            val auditId = IdGenerator.newPermanentId("mig")
            db.execSQL(
                """
                INSERT INTO audit_logs (
                    audit_id, table_name, record_id, action,
                    actor_user_id, actor_device_id, summary,
                    previous_version, new_version, created_at
                ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 12, 13, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    auditId,
                    "schema_migration",
                    "host_v12_to_v13",
                    DatabaseConstants.AuditAction.MIGRATION,
                    "Migrasi aman skema Host v12 -> v13 (jurnal perubahan sinkronisasi inbound Tahap 8C: 37 tabel)",
                    now,
                ),
            )
        }
    }

    val MIGRATION_13_14: Migration = createTemplateMigration(13, 14) { db ->
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `conflict_records` (
                `conflict_id` TEXT NOT NULL PRIMARY KEY,
                `dedup_key` TEXT NOT NULL,
                `mutation_id` TEXT,
                `idempotency_key` TEXT,
                `entity_type` TEXT NOT NULL,
                `entity_id` TEXT NOT NULL,
                `entity_display_label` TEXT,
                `operation_type` TEXT NOT NULL,
                `conflict_type` TEXT NOT NULL,
                `conflict_status` TEXT NOT NULL,
                `severity` TEXT NOT NULL,
                `client_base_version` INTEGER NOT NULL,
                `current_host_version` INTEGER NOT NULL,
                `source_device_id` TEXT,
                `source_user_id` TEXT,
                `source_role_code` TEXT,
                `safe_summary` TEXT NOT NULL,
                `reason_code` TEXT NOT NULL,
                `base_snapshot_json` TEXT,
                `host_snapshot_json` TEXT,
                `client_snapshot_json` TEXT,
                `merged_snapshot_json` TEXT,
                `auto_merge_eligible` INTEGER NOT NULL,
                `resolution_strategy` TEXT,
                `resolution_note` TEXT,
                `correction_entity_id` TEXT,
                `detected_at` INTEGER NOT NULL,
                `reviewed_by_user_id` TEXT,
                `reviewed_at` INTEGER,
                `resolved_by_user_id` TEXT,
                `resolved_at` INTEGER,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_conflict_records_dedup_key` ON `conflict_records` (`dedup_key`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_conflict_records_conflict_status_detected_at` ON `conflict_records` (`conflict_status`, `detected_at`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_conflict_records_entity_type_entity_id` ON `conflict_records` (`entity_type`, `entity_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_conflict_records_mutation_id` ON `conflict_records` (`mutation_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_conflict_records_conflict_type` ON `conflict_records` (`conflict_type`)",
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `conflict_field_details` (
                `field_detail_id` TEXT NOT NULL PRIMARY KEY,
                `conflict_id` TEXT NOT NULL,
                `field_name` TEXT NOT NULL,
                `field_label` TEXT NOT NULL,
                `field_group` TEXT,
                `is_sensitive` INTEGER NOT NULL,
                `base_value` TEXT,
                `host_value` TEXT,
                `client_value` TEXT,
                `resolved_value` TEXT,
                `field_status` TEXT NOT NULL,
                `chosen_source` TEXT,
                FOREIGN KEY(`conflict_id`) REFERENCES `conflict_records`(`conflict_id`) ON UPDATE CASCADE ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_conflict_field_details_conflict_id` ON `conflict_field_details` (`conflict_id`)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_conflict_field_details_conflict_id_field_name` ON `conflict_field_details` (`conflict_id`, `field_name`)",
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `conflict_resolution_history` (
                `history_id` TEXT NOT NULL PRIMARY KEY,
                `conflict_id` TEXT NOT NULL,
                `action` TEXT NOT NULL,
                `previous_status` TEXT,
                `new_status` TEXT NOT NULL,
                `strategy` TEXT,
                `actor_user_id` TEXT,
                `actor_device_id` TEXT,
                `note` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                FOREIGN KEY(`conflict_id`) REFERENCES `conflict_records`(`conflict_id`) ON UPDATE CASCADE ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_conflict_resolution_history_conflict_id_created_at` ON `conflict_resolution_history` (`conflict_id`, `created_at`)",
        )

        // Seed permission & pemetaan peran baru Tahap 8D secara idempoten (default-deny)
        seedInitialRolesAndPermissions(db)

        val now = System.currentTimeMillis()
        val auditId = IdGenerator.newPermanentId("mig")
        db.execSQL(
            """
            INSERT INTO audit_logs (
                audit_id, table_name, record_id, action,
                actor_user_id, actor_device_id, summary,
                previous_version, new_version, created_at
            ) VALUES (?, ?, ?, ?, NULL, NULL, ?, 13, 14, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                auditId,
                "schema_migration",
                "host_v13_to_v14",
                DatabaseConstants.AuditAction.MIGRATION,
                "Migrasi aman skema Host v13 -> v14 (modul deteksi, penyelesaian, & audit konflik Tahap 8D: 40 tabel)",
                now,
            ),
        )
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13,
        MIGRATION_13_14,
    )

    /**
     * Memeriksa apakah terdapat jalur migrasi resmi yang lengkap dan berurutan
     * dari [fromVersion] ke [toVersion] tanpa melompati versi atau destructive fallback.
     */
    fun isMigrationPathSupported(fromVersion: Int, toVersion: Int): Boolean {
        if (fromVersion < 1 || toVersion < 1 || fromVersion > toVersion) return false
        if (fromVersion == toVersion) return true

        val byStart = ALL_MIGRATIONS.groupBy { it.startVersion }
        val visited = mutableSetOf<Int>()
        val queue = ArrayDeque<Int>()
        queue.add(fromVersion)
        visited.add(fromVersion)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (current == toVersion) return true
            val nextNodes = byStart[current].orEmpty()
            for (mig in nextNodes) {
                if (mig.endVersion <= toVersion && visited.add(mig.endVersion)) {
                    queue.add(mig.endVersion)
                }
            }
        }
        return false
    }
}
