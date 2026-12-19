package com.example.data.local.client

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.local.client.dao.ClientLocalDao
import com.example.data.local.client.entity.ClientCachedFamilyEntity
import com.example.data.local.client.entity.ClientCachedParticipantEntity
import com.example.data.local.client.entity.ClientCachedSessionEntity
import com.example.data.local.client.entity.ClientConflictSummaryEntity
import com.example.data.local.client.entity.ClientDeviceStateEntity
import com.example.data.local.client.entity.ClientInboundSyncStateEntity
import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.client.entity.ClientSyncLogEntity
import com.example.data.local.common.DatabaseConstants

@Database(
    entities = [
        ClientCachedFamilyEntity::class,
        ClientCachedParticipantEntity::class,
        ClientCachedSessionEntity::class,
        ClientPendingMutationEntity::class,
        ClientSyncLogEntity::class,
        ClientDeviceStateEntity::class,
        ClientInboundSyncStateEntity::class,
        ClientConflictSummaryEntity::class,
    ],
    version = DatabaseConstants.CLIENT_DATABASE_VERSION,
    exportSchema = true,
)
abstract class PosMawarClientDatabase : RoomDatabase() {
    abstract fun clientLocalDao(): ClientLocalDao

    companion object {
        fun build(
            context: Context,
            databaseName: String = DatabaseConstants.CLIENT_DATABASE_NAME,
        ): PosMawarClientDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                PosMawarClientDatabase::class.java,
                databaseName,
            )
                .addMigrations(*ClientDatabaseMigrations.ALL_MIGRATIONS)
                .build()
        }
    }
}
