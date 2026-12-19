package com.example.data.local.client

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.SafeMigration

/**
 * Registri migrasi eksplisit untuk PosMawarClientDatabase.
 * Tidak mengizinkan destructive migration pada cache maupun antrean mutasi offline Client.
 */
object ClientDatabaseMigrations {
    fun createTemplateMigration(
        startVersion: Int,
        endVersion: Int,
        block: (SupportSQLiteDatabase) -> Unit,
    ): SafeMigration = object : SafeMigration(startVersion, endVersion) {
        override fun executeMigration(db: SupportSQLiteDatabase) {
            block(db)
        }
    }

    val MIGRATION_1_2: Migration = createTemplateMigration(1, 2) { db ->
        // 1. Perluas tabel client_pending_mutations secara non-destruktif
        if (!hasColumn(db, "client_pending_mutations", "client_device_id")) {
            db.execSQL("ALTER TABLE `client_pending_mutations` ADD COLUMN `client_device_id` TEXT NOT NULL DEFAULT ''")
        }
        if (!hasColumn(db, "client_pending_mutations", "payload_version")) {
            db.execSQL("ALTER TABLE `client_pending_mutations` ADD COLUMN `payload_version` INTEGER NOT NULL DEFAULT 1")
        }
        if (!hasColumn(db, "client_pending_mutations", "is_payload_encrypted")) {
            db.execSQL("ALTER TABLE `client_pending_mutations` ADD COLUMN `is_payload_encrypted` INTEGER NOT NULL DEFAULT 0")
        }
        if (!hasColumn(db, "client_pending_mutations", "sequence_number")) {
            db.execSQL("ALTER TABLE `client_pending_mutations` ADD COLUMN `sequence_number` INTEGER NOT NULL DEFAULT 0")
        }
        addNullableColumnIfMissing(db, "client_pending_mutations", "actor_role_code", "TEXT")
        if (!hasColumn(db, "client_pending_mutations", "operation_policy")) {
            db.execSQL(
                "ALTER TABLE `client_pending_mutations` ADD COLUMN `operation_policy` TEXT NOT NULL DEFAULT '${DatabaseConstants.OfflineOperationPolicy.OFFLINE_QUEUE_ALLOWED}'",
            )
        }
        if (!hasColumn(db, "client_pending_mutations", "created_at_client")) {
            db.execSQL("ALTER TABLE `client_pending_mutations` ADD COLUMN `created_at_client` INTEGER NOT NULL DEFAULT 0")
        }
        addNullableColumnIfMissing(db, "client_pending_mutations", "last_attempt_at", "INTEGER")
        addNullableColumnIfMissing(db, "client_pending_mutations", "next_retry_at", "INTEGER")
        addNullableColumnIfMissing(db, "client_pending_mutations", "last_error_code", "TEXT")
        addNullableColumnIfMissing(db, "client_pending_mutations", "last_error_message", "TEXT")
        addNullableColumnIfMissing(db, "client_pending_mutations", "acknowledged_at_host", "INTEGER")
        addNullableColumnIfMissing(db, "client_pending_mutations", "host_transaction_id", "TEXT")

        // Backfill data lama dari v1 agar unik, konsisten, dan tidak melanggar indeks baru
        db.execSQL(
            """
            UPDATE `client_pending_mutations`
            SET `created_at_client` = `created_at`
            WHERE `created_at_client` = 0
            """.trimIndent(),
        )
        db.execSQL(
            """
            UPDATE `client_pending_mutations`
            SET `client_device_id` = COALESCE(
                (SELECT `paired_host_device_id` FROM `client_device_state` WHERE `state_id` = 'singleton_client_state'),
                'legacy_client'
            )
            WHERE `client_device_id` = ''
            """.trimIndent(),
        )
        db.execSQL(
            """
            UPDATE `client_pending_mutations`
            SET `sequence_number` = `rowid`
            WHERE `sequence_number` = 0
            """.trimIndent(),
        )

        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_client_pending_mutations_client_device_id_sequence_number` ON `client_pending_mutations` (`client_device_id`, `sequence_number`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_client_pending_mutations_actor_user_id_status` ON `client_pending_mutations` (`actor_user_id`, `status`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_client_pending_mutations_next_retry_at` ON `client_pending_mutations` (`next_retry_at`)",
        )

        // 2. Perluas tabel client_sync_logs
        addNullableColumnIfMissing(db, "client_sync_logs", "client_device_id", "TEXT")
        addNullableColumnIfMissing(db, "client_sync_logs", "actor_user_id", "TEXT")
        addNullableColumnIfMissing(db, "client_sync_logs", "connection_status", "TEXT")
        addNullableColumnIfMissing(db, "client_sync_logs", "error_code", "TEXT")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_client_sync_logs_mutation_id` ON `client_sync_logs` (`mutation_id`)",
        )

        // 3. Perluas tabel client_device_state
        addNullableColumnIfMissing(db, "client_device_state", "client_device_id", "TEXT")
        if (!hasColumn(db, "client_device_state", "last_sequence_number")) {
            db.execSQL("ALTER TABLE `client_device_state` ADD COLUMN `last_sequence_number` INTEGER NOT NULL DEFAULT 0")
        }
        if (!hasColumn(db, "client_device_state", "connection_status")) {
            db.execSQL(
                "ALTER TABLE `client_device_state` ADD COLUMN `connection_status` TEXT NOT NULL DEFAULT '${DatabaseConstants.ClientConnectionStatus.OFFLINE}'",
            )
        }
        addNullableColumnIfMissing(db, "client_device_state", "last_connected_at", "INTEGER")
        addNullableColumnIfMissing(db, "client_device_state", "last_checked_at", "INTEGER")
        addNullableColumnIfMissing(db, "client_device_state", "last_auth_status", "TEXT")
        addNullableColumnIfMissing(db, "client_device_state", "last_cert_status", "TEXT")
        addNullableColumnIfMissing(db, "client_device_state", "last_error_code", "TEXT")
        addNullableColumnIfMissing(db, "client_device_state", "last_error_message", "TEXT")

        db.execSQL(
            """
            UPDATE `client_device_state`
            SET `last_sequence_number` = COALESCE((SELECT MAX(`sequence_number`) FROM `client_pending_mutations`), 0)
            WHERE `state_id` = 'singleton_client_state'
            """.trimIndent(),
        )
    }

    val MIGRATION_2_3: Migration = createTemplateMigration(2, 3) { db ->
        // 1. Perluas cache keluarga untuk field lengkap Stage 8C
        addNullableColumnIfMissing(db, "client_cached_families", "rt", "TEXT")
        if (!hasColumn(db, "client_cached_families", "village")) {
            db.execSQL(
                "ALTER TABLE `client_cached_families` ADD COLUMN `village` TEXT NOT NULL DEFAULT 'Kelurahan Manyaran'",
            )
        }
        addNullableColumnIfMissing(db, "client_cached_families", "notes", "TEXT")
        if (!hasColumn(db, "client_cached_families", "last_change_sequence")) {
            db.execSQL("ALTER TABLE `client_cached_families` ADD COLUMN `last_change_sequence` INTEGER NOT NULL DEFAULT 0")
        }
        if (!hasColumn(db, "client_cached_families", "has_pending_conflict")) {
            db.execSQL("ALTER TABLE `client_cached_families` ADD COLUMN `has_pending_conflict` INTEGER NOT NULL DEFAULT 0")
        }

        // 2. Perluas cache peserta (tanpa field sensitif seperti NIK)
        if (!hasColumn(db, "client_cached_participants", "gender")) {
            db.execSQL("ALTER TABLE `client_cached_participants` ADD COLUMN `gender` TEXT NOT NULL DEFAULT ''")
        }
        if (!hasColumn(db, "client_cached_participants", "status")) {
            db.execSQL(
                "ALTER TABLE `client_cached_participants` ADD COLUMN `status` TEXT NOT NULL DEFAULT '${DatabaseConstants.ParticipantStatus.AKTIF}'",
            )
        }
        addNullableColumnIfMissing(db, "client_cached_participants", "guardian_name", "TEXT")
        addNullableColumnIfMissing(db, "client_cached_participants", "guardian_relationship", "TEXT")
        addNullableColumnIfMissing(db, "client_cached_participants", "registration_note", "TEXT")
        if (!hasColumn(db, "client_cached_participants", "last_change_sequence")) {
            db.execSQL("ALTER TABLE `client_cached_participants` ADD COLUMN `last_change_sequence` INTEGER NOT NULL DEFAULT 0")
        }
        if (!hasColumn(db, "client_cached_participants", "has_pending_conflict")) {
            db.execSQL("ALTER TABLE `client_cached_participants` ADD COLUMN `has_pending_conflict` INTEGER NOT NULL DEFAULT 0")
        }

        // 3. Perluas cache sesi Posyandu
        if (!hasColumn(db, "client_cached_sessions", "location_name")) {
            db.execSQL("ALTER TABLE `client_cached_sessions` ADD COLUMN `location_name` TEXT NOT NULL DEFAULT ''")
        }
        if (!hasColumn(db, "client_cached_sessions", "target_category_scope")) {
            db.execSQL(
                "ALTER TABLE `client_cached_sessions` ADD COLUMN `target_category_scope` TEXT NOT NULL DEFAULT '${DatabaseConstants.SessionCategoryScope.SEMUA}'",
            )
        }
        addNullableColumnIfMissing(db, "client_cached_sessions", "notes", "TEXT")
        addNullableColumnIfMissing(db, "client_cached_sessions", "person_in_charge_user_id", "TEXT")
        if (!hasColumn(db, "client_cached_sessions", "last_change_sequence")) {
            db.execSQL("ALTER TABLE `client_cached_sessions` ADD COLUMN `last_change_sequence` INTEGER NOT NULL DEFAULT 0")
        }
        if (!hasColumn(db, "client_cached_sessions", "has_pending_conflict")) {
            db.execSQL("ALTER TABLE `client_cached_sessions` ADD COLUMN `has_pending_conflict` INTEGER NOT NULL DEFAULT 0")
        }

        // 4. Buat tabel status & cursor sinkronisasi inbound per scope
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `client_inbound_sync_state` (
                `sync_scope_key` TEXT NOT NULL PRIMARY KEY,
                `last_cursor` INTEGER NOT NULL,
                `last_snapshot_watermark` INTEGER NOT NULL,
                `last_inbound_sync_epoch_ms` INTEGER,
                `inbound_status` TEXT NOT NULL,
                `full_resync_required` INTEGER NOT NULL,
                `resync_reason` TEXT,
                `consecutive_failures` INTEGER NOT NULL,
                `next_retry_at_epoch_ms` INTEGER,
                `last_error_code` TEXT,
                `last_safe_error_message` TEXT,
                `last_applied_count` INTEGER NOT NULL,
                `last_skipped_count` INTEGER NOT NULL,
                `last_deferred_conflict_count` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    val MIGRATION_3_4: Migration = createTemplateMigration(3, 4) { db ->
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `client_conflict_summaries` (
                `conflict_id` TEXT NOT NULL PRIMARY KEY,
                `mutation_id` TEXT,
                `entity_type` TEXT NOT NULL,
                `entity_id` TEXT NOT NULL,
                `entity_display_label` TEXT,
                `conflict_type` TEXT NOT NULL,
                `conflict_status` TEXT NOT NULL,
                `severity` TEXT NOT NULL,
                `client_base_version` INTEGER NOT NULL,
                `current_host_version` INTEGER NOT NULL,
                `safe_summary` TEXT NOT NULL,
                `resolution_strategy` TEXT,
                `resolution_note` TEXT,
                `detected_at` INTEGER NOT NULL,
                `resolved_at` INTEGER,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_client_conflict_summaries_conflict_status_updated_at` ON `client_conflict_summaries` (`conflict_status`, `updated_at`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_client_conflict_summaries_entity_type_entity_id` ON `client_conflict_summaries` (`entity_type`, `entity_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_client_conflict_summaries_mutation_id` ON `client_conflict_summaries` (`mutation_id`)",
        )
    }

    private fun hasColumn(db: SupportSQLiteDatabase, tableName: String, columnName: String): Boolean {
        db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0 && cursor.getString(nameIdx) == columnName) {
                    return true
                }
            }
        }
        return false
    }

    private fun addNullableColumnIfMissing(
        db: SupportSQLiteDatabase,
        tableName: String,
        columnName: String,
        sqlType: String,
    ) {
        if (!hasColumn(db, tableName, columnName)) {
            db.execSQL("ALTER TABLE `$tableName` ADD COLUMN `$columnName` $sqlType")
        }
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
    )
}
