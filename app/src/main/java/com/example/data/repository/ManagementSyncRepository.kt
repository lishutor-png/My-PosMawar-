package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.model.UserRole
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.DeviceEntity
import com.example.data.local.host.entity.DeviceRoleEntity
import com.example.data.local.host.entity.IdempotencyKeyEntity
import com.example.data.local.host.entity.PermissionEntity
import com.example.data.local.host.entity.SyncQueueEntity
import com.example.data.local.host.entity.UserEntity
import kotlinx.coroutines.flow.Flow

class ManagementSyncRepository(
    private val database: PosMawarHostDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val managementDao = database.managementDao()
    private val syncSecurityDao = database.syncSecurityDao()

    fun observeActiveUsers(): Flow<List<UserEntity>> = managementDao.observeActiveUsers()

    fun observeActiveDevices(): Flow<List<DeviceEntity>> = managementDao.observeActiveDevices()

    fun observeRecentAuditLogs(limit: Int = 50): Flow<List<AuditLogEntity>> =
        syncSecurityDao.observeRecentAuditLogs(limit)

    fun observePendingSyncQueue(): Flow<List<SyncQueueEntity>> =
        syncSecurityDao.observePendingSyncQueue()

    suspend fun registerUser(
        username: String,
        fullName: String,
        role: UserRole,
        actorUserId: String? = null,
    ): UserEntity {
        val now = clock()
        val user = UserEntity(
            userId = IdGenerator.newPermanentId("usr"),
            username = username.trim().lowercase(),
            fullName = fullName.trim(),
            roleCode = role.name,
            createdAt = now,
            updatedAt = now,
            createdByUserId = actorUserId,
            updatedByUserId = actorUserId,
            version = 1L,
        )
        database.withTransaction {
            managementDao.insertUser(user)
            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "users",
                    recordId = user.userId,
                    action = DatabaseConstants.AuditAction.CREATE,
                    actorUserId = actorUserId,
                    summary = "Penambahan pengguna '${user.fullName}' (${role.title})",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
        }
        return user
    }

    suspend fun registerDeviceWithRole(
        deviceIdentifier: String,
        deviceName: String,
        deviceMode: String,
        userId: String,
        role: UserRole,
        actorUserId: String? = null,
    ): Pair<DeviceEntity, DeviceRoleEntity> {
        val now = clock()
        val device = DeviceEntity(
            deviceId = IdGenerator.newPermanentId("dev"),
            deviceIdentifier = deviceIdentifier.trim(),
            deviceName = deviceName.trim(),
            deviceMode = deviceMode,
            assignedUserId = userId,
            isTrusted = true,
            lastSeenAt = now,
            createdAt = now,
            updatedAt = now,
            createdByUserId = actorUserId,
            updatedByUserId = actorUserId,
            version = 1L,
        )
        val deviceRole = DeviceRoleEntity(
            deviceRoleId = IdGenerator.newPermanentId("dvr"),
            deviceId = device.deviceId,
            userId = userId,
            roleCode = role.name,
            grantedAt = now,
            createdAt = now,
            updatedAt = now,
            createdByUserId = actorUserId,
            updatedByUserId = actorUserId,
            version = 1L,
        )
        database.withTransaction {
            managementDao.insertDevice(device)
            managementDao.insertDeviceRole(deviceRole)
        }
        return device to deviceRole
    }

    suspend fun seedDefaultPermissionsIfNeeded() {
        val now = clock()
        val defaults = listOf(
            PermissionEntity(IdGenerator.newPermanentId("prm"), "PARTICIPANT_WRITE", UserRole.KETUA_POSYANDU.name, "Kelola data induk peserta", true, now, now),
            PermissionEntity(IdGenerator.newPermanentId("prm"), "EXPORT_REPORT", UserRole.KETUA_POSYANDU.name, "Ekspor laporan Excel/CSV", true, now, now),
            PermissionEntity(IdGenerator.newPermanentId("prm"), "DB_BACKUP", UserRole.KETUA_POSYANDU.name, "Backup & restore database", true, now, now),
            PermissionEntity(IdGenerator.newPermanentId("prm"), "PARTICIPANT_WRITE", UserRole.ADMIN.name, "Kelola data induk peserta", true, now, now),
            PermissionEntity(IdGenerator.newPermanentId("prm"), "EXPORT_REPORT", UserRole.ADMIN.name, "Ekspor laporan Excel/CSV", true, now, now),
            PermissionEntity(IdGenerator.newPermanentId("prm"), "VISIT_RECORD", UserRole.KADER.name, "Catat kunjungan & pelayanan", true, now, now),
        )
        managementDao.insertPermissions(defaults)
    }

    suspend fun claimIdempotencyKey(
        key: String,
        operationType: String,
        entityType: String,
        entityId: String,
        sourceDeviceId: String? = null,
    ): Boolean {
        val now = clock()
        val rowId = syncSecurityDao.insertIdempotencyKey(
            IdempotencyKeyEntity(
                idempotencyKey = key,
                operationType = operationType,
                entityType = entityType,
                entityId = entityId,
                sourceDeviceId = sourceDeviceId,
                createdAt = now,
            ),
        )
        return rowId != -1L
    }

    suspend fun getAuditLogsForRecord(tableName: String, recordId: String): List<AuditLogEntity> =
        syncSecurityDao.getAuditLogsForRecord(tableName, recordId)
}
