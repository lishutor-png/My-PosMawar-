package com.example.data.local.common

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Kerangka dasar migrasi aman PosMawar.
 *
 * Room/SQLite mengeksekusi [Migration.migrate] di dalam transaksi eksklusif.
 * Jika terjadi kegagalan pada langkah mana pun, seluruh perubahan DDL/DML akan di-rollback
 * secara atomik sehingga database tidak pernah berada dalam kondisi setengah bermigrasi.
 */
abstract class SafeMigration(
    startVersion: Int,
    endVersion: Int,
) : Migration(startVersion, endVersion) {

    final override fun migrate(db: SupportSQLiteDatabase) {
        onValidatePreconditions(db)
        executeMigration(db)
        verifyForeignKeysIntegrity(db)
        onValidatePostconditions(db)
    }

    protected open fun onValidatePreconditions(db: SupportSQLiteDatabase) = Unit

    protected abstract fun executeMigration(db: SupportSQLiteDatabase)

    protected open fun onValidatePostconditions(db: SupportSQLiteDatabase) = Unit

    private fun verifyForeignKeysIntegrity(db: SupportSQLiteDatabase) {
        db.query("PRAGMA foreign_key_check").use { cursor ->
            if (cursor.moveToFirst()) {
                val table = cursor.getString(0)
                val rowId = cursor.getLong(1)
                val parent = cursor.getString(2)
                throw MigrationVerificationException(
                    "Pelanggaran foreign key pasca-migrasi $startVersion->$endVersion pada tabel '$table' (rowid=$rowId, parent='$parent').",
                )
            }
        }
    }

    protected fun hasColumn(db: SupportSQLiteDatabase, tableName: String, columnName: String): Boolean {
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

    protected fun addNullableColumnIfMissing(
        db: SupportSQLiteDatabase,
        tableName: String,
        columnName: String,
        sqlType: String,
    ) {
        if (!hasColumn(db, tableName, columnName)) {
            db.execSQL("ALTER TABLE `$tableName` ADD COLUMN `$columnName` $sqlType")
        }
    }
}
