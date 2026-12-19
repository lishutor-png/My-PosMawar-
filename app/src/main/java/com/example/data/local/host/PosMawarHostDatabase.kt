package com.example.data.local.host

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.dao.ActivityDao
import com.example.data.local.host.dao.CategoryDao
import com.example.data.local.host.dao.ConflictDao
import com.example.data.local.host.dao.ExaminationDao
import com.example.data.local.host.dao.FollowUpDao
import com.example.data.local.host.dao.IdentityDao
import com.example.data.local.host.dao.ManagementDao
import com.example.data.local.host.dao.ServiceDao
import com.example.data.local.host.dao.SyncSecurityDao
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.ChildEntity
import com.example.data.local.host.entity.ConflictFieldDetailEntity
import com.example.data.local.host.entity.ConflictRecordEntity
import com.example.data.local.host.entity.ConflictResolutionHistoryEntity
import com.example.data.local.host.entity.DataTransferHistoryEntity
import com.example.data.local.host.entity.DeviceEntity
import com.example.data.local.host.entity.DeviceRoleEntity
import com.example.data.local.host.entity.ElderlyEntity
import com.example.data.local.host.entity.ExaminationEntity
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.FollowUpCategoryEntity
import com.example.data.local.host.entity.FollowUpEntity
import com.example.data.local.host.entity.FollowUpHistoryEntity
import com.example.data.local.host.entity.HostChangeJournalEntity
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
import com.example.data.local.host.entity.ReferralEntity
import com.example.data.local.host.entity.RoleEntity
import com.example.data.local.host.entity.ServiceCatalogEntity
import com.example.data.local.host.entity.ServiceDetailEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.local.host.entity.SessionCadreEntity
import com.example.data.local.host.entity.SyncLogEntity
import com.example.data.local.host.entity.SyncQueueEntity
import com.example.data.local.host.entity.UserEntity
import com.example.data.local.host.entity.UserPermissionEntity
import com.example.data.local.host.entity.UserSessionEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.data.local.host.entity.VisitEventEntity
import com.example.data.local.host.entity.VisitLeaseEntity
import com.example.data.local.host.entity.VisitStationEntity

@Database(
    entities = [
        // IDENTITAS
        FamilyEntity::class,
        ParticipantEntity::class,
        ParticipantContactEntity::class,
        ParticipantQrEntity::class,
        ParticipantCategoryHistoryEntity::class,
        // KATEGORI PESERTA
        PregnancyEntity::class,
        MotherEntity::class,
        ChildEntity::class,
        ElderlyEntity::class,
        // PENGELOLA
        UserEntity::class,
        DeviceEntity::class,
        DeviceRoleEntity::class,
        PermissionEntity::class,
        RoleEntity::class,
        UserPermissionEntity::class,
        UserSessionEntity::class,
        // KEGIATAN
        PosyanduSessionEntity::class,
        SessionCadreEntity::class,
        VisitEntity::class,
        VisitStationEntity::class,
        VisitEventEntity::class,
        VisitLeaseEntity::class,
        // PEMERIKSAAN
        MeasurementEntity::class,
        ExaminationEntity::class,
        ServiceEntity::class,
        ServiceDetailEntity::class,
        ServiceCatalogEntity::class,
        // TINDAK LANJUT & RUJUKAN
        FollowUpCategoryEntity::class,
        FollowUpEntity::class,
        FollowUpHistoryEntity::class,
        ReferralEntity::class,
        // SINKRONISASI DAN KEAMANAN
        SyncQueueEntity::class,
        SyncLogEntity::class,
        AuditLogEntity::class,
        IdempotencyKeyEntity::class,
        DataTransferHistoryEntity::class,
        HostChangeJournalEntity::class,
        ConflictRecordEntity::class,
        ConflictFieldDetailEntity::class,
        ConflictResolutionHistoryEntity::class,
    ],
    version = DatabaseConstants.HOST_DATABASE_VERSION,
    exportSchema = true,
)
abstract class PosMawarHostDatabase : RoomDatabase() {
    abstract fun identityDao(): IdentityDao
    abstract fun categoryDao(): CategoryDao
    abstract fun managementDao(): ManagementDao
    abstract fun activityDao(): ActivityDao
    abstract fun examinationDao(): ExaminationDao
    abstract fun serviceDao(): ServiceDao
    abstract fun followUpDao(): FollowUpDao
    abstract fun syncSecurityDao(): SyncSecurityDao
    abstract fun conflictDao(): ConflictDao

    companion object {
        fun build(
            context: Context,
            databaseName: String = DatabaseConstants.HOST_DATABASE_NAME,
        ): PosMawarHostDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                PosMawarHostDatabase::class.java,
                databaseName,
            )
                .addMigrations(*HostDatabaseMigrations.ALL_MIGRATIONS)
                .addCallback(
                    object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            HostDatabaseMigrations.seedInitialRolesAndPermissions(db)
                            HostDatabaseMigrations.seedInitialServiceCatalog(db)
                            HostDatabaseMigrations.seedInitialFollowUpCategories(db)
                        }

                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            db.execSQL("PRAGMA foreign_keys = ON")
                        }
                    },
                )
                .build()
        }
    }
}
