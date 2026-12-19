package com.example.data.local.host.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.host.entity.DeviceEntity
import com.example.data.local.host.entity.DeviceRoleEntity
import com.example.data.local.host.entity.PermissionEntity
import com.example.data.local.host.entity.UserEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ManagementDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertUser(user: UserEntity)

    @Update
    suspend fun updateUser(user: UserEntity)

    @Query("SELECT * FROM users WHERE user_id = :userId AND is_deleted = 0 LIMIT 1")
    suspend fun getActiveUserById(userId: String): UserEntity?

    @Query("SELECT * FROM users WHERE username = :username AND is_deleted = 0 LIMIT 1")
    suspend fun getActiveUserByUsername(username: String): UserEntity?

    @Query("SELECT * FROM users WHERE is_deleted = 0 ORDER BY full_name ASC")
    suspend fun getAllNonDeletedUsers(): List<UserEntity>

    @Query("SELECT * FROM users WHERE is_deleted = 0 ORDER BY full_name ASC")
    fun observeActiveUsers(): Flow<List<UserEntity>>

    @Query("SELECT COUNT(*) FROM users WHERE role_code = :roleCode AND is_deleted = 0")
    suspend fun countUsersByRoleCode(roleCode: String): Int

    @Query("SELECT COUNT(*) FROM users WHERE role_code = :roleCode AND is_active = 1 AND is_deleted = 0")
    suspend fun countActiveUsersByRoleCode(roleCode: String): Int

    @Query("SELECT COUNT(*) FROM users WHERE role_code = :roleCode AND is_active = 1 AND is_deleted = 0 AND pin_hash IS NOT NULL")
    suspend fun countCredentialedActiveUsersByRoleCode(roleCode: String): Int

    @Query(
        """
        UPDATE users
        SET failed_login_attempts = :failedAttempts, locked_until_at = :lockedUntilAt, updated_at = :updatedAt
        WHERE user_id = :userId AND is_deleted = 0
        """,
    )
    suspend fun updateUserLoginThrottle(
        userId: String,
        failedAttempts: Int,
        lockedUntilAt: Long?,
        updatedAt: Long,
    )

    @Query(
        """
        UPDATE users
        SET failed_login_attempts = 0, locked_until_at = NULL, last_active_at = :lastActiveAt, updated_at = :updatedAt
        WHERE user_id = :userId AND is_deleted = 0
        """,
    )
    suspend fun markUserLoginSuccess(
        userId: String,
        lastActiveAt: Long,
        updatedAt: Long,
    )

    @Query(
        """
        UPDATE users
        SET last_active_at = :lastActiveAt
        WHERE user_id = :userId AND is_deleted = 0
        """,
    )
    suspend fun updateUserLastActiveAt(userId: String, lastActiveAt: Long)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDevice(device: DeviceEntity)

    @Update
    suspend fun updateDevice(device: DeviceEntity)

    @Query("SELECT * FROM devices WHERE device_identifier = :deviceIdentifier AND is_deleted = 0 LIMIT 1")
    suspend fun getDeviceByIdentifier(deviceIdentifier: String): DeviceEntity?

    @Query("SELECT * FROM devices WHERE device_id = :deviceId AND is_deleted = 0 LIMIT 1")
    suspend fun getDeviceById(deviceId: String): DeviceEntity?

    @Query("SELECT * FROM devices WHERE is_deleted = 0 ORDER BY created_at DESC")
    suspend fun getActiveDevices(): List<DeviceEntity>

    @Query("SELECT * FROM devices WHERE is_deleted = 0 ORDER BY created_at DESC")
    fun observeActiveDevices(): Flow<List<DeviceEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDeviceRole(deviceRole: DeviceRoleEntity)

    @Query("SELECT * FROM device_roles WHERE device_id = :deviceId AND is_deleted = 0")
    suspend fun getRolesForDevice(deviceId: String): List<DeviceRoleEntity>

    @Query(
        """
        UPDATE device_roles
        SET is_active = 0, revoked_at = :revokedAt, updated_at = :updatedAt
        WHERE device_id = :deviceId AND is_active = 1 AND is_deleted = 0
        """,
    )
    suspend fun revokeRolesForDevice(deviceId: String, revokedAt: Long, updatedAt: Long)

    @Query("SELECT * FROM device_roles WHERE device_id = :deviceId AND is_active = 1 AND is_deleted = 0")
    fun observeRolesForDevice(deviceId: String): Flow<List<DeviceRoleEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPermissions(permissions: List<PermissionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPermissions(permissions: List<PermissionEntity>)

    @Query("SELECT * FROM permissions WHERE role_code = :roleCode AND is_allowed = 1")
    suspend fun getAllowedPermissionsForRole(roleCode: String): List<PermissionEntity>

    @Query("SELECT * FROM permissions WHERE role_code = :roleCode ORDER BY permission_code ASC")
    suspend fun getAllPermissionsForRole(roleCode: String): List<PermissionEntity>

    @Query("SELECT * FROM permissions ORDER BY role_code ASC, permission_code ASC")
    fun observeAllRolePermissions(): Flow<List<PermissionEntity>>

    @Query("DELETE FROM permissions WHERE role_code = :roleCode AND permission_code = :permissionCode")
    suspend fun deletePermissionForRole(roleCode: String, permissionCode: String)

    @Query("DELETE FROM permissions WHERE role_code = :roleCode")
    suspend fun deleteAllPermissionsForRole(roleCode: String)

    // --- ROLES (Tahap 6A) ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRolesIgnore(roles: List<com.example.data.local.host.entity.RoleEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRole(role: com.example.data.local.host.entity.RoleEntity)

    @Update
    suspend fun updateRole(role: com.example.data.local.host.entity.RoleEntity)

    @Query("SELECT * FROM roles WHERE role_code = :roleCode AND is_deleted = 0 LIMIT 1")
    suspend fun getRoleByCode(roleCode: String): com.example.data.local.host.entity.RoleEntity?

    @Query("SELECT * FROM roles WHERE is_deleted = 0 ORDER BY hierarchy_level DESC, display_name ASC")
    suspend fun getAllActiveRoles(): List<com.example.data.local.host.entity.RoleEntity>

    @Query("SELECT * FROM roles WHERE is_deleted = 0 ORDER BY hierarchy_level DESC, display_name ASC")
    fun observeAllRoles(): Flow<List<com.example.data.local.host.entity.RoleEntity>>

    // --- USER PERMISSIONS OVERRIDE (Tahap 6A) ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUserPermission(override: com.example.data.local.host.entity.UserPermissionEntity)

    @Query("SELECT * FROM user_permissions WHERE user_id = :userId AND is_active = 1 ORDER BY permission_code ASC")
    suspend fun getActiveUserPermissionOverrides(userId: String): List<com.example.data.local.host.entity.UserPermissionEntity>

    @Query("SELECT * FROM user_permissions WHERE user_id = :userId AND is_active = 1 ORDER BY permission_code ASC")
    fun observeActiveUserPermissionOverrides(userId: String): Flow<List<com.example.data.local.host.entity.UserPermissionEntity>>

    @Query("DELETE FROM user_permissions WHERE user_id = :userId AND permission_code = :permissionCode")
    suspend fun deleteUserPermissionOverride(userId: String, permissionCode: String)

    @Query("DELETE FROM user_permissions WHERE user_id = :userId")
    suspend fun deleteAllUserPermissionOverrides(userId: String)

    // --- USER SESSIONS (Tahap 6A) ---
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertUserSession(session: com.example.data.local.host.entity.UserSessionEntity)

    @Query("SELECT * FROM user_sessions WHERE session_token_hash = :tokenHash LIMIT 1")
    suspend fun getUserSessionByTokenHash(tokenHash: String): com.example.data.local.host.entity.UserSessionEntity?

    @Query("SELECT * FROM user_sessions WHERE session_id = :sessionId LIMIT 1")
    suspend fun getUserSessionById(sessionId: String): com.example.data.local.host.entity.UserSessionEntity?

    @Query("SELECT * FROM user_sessions WHERE user_id = :userId AND is_active = 1 ORDER BY last_activity_at DESC")
    suspend fun getActiveUserSessionsForUser(userId: String): List<com.example.data.local.host.entity.UserSessionEntity>

    @Query("SELECT * FROM user_sessions WHERE device_id = :deviceId AND is_active = 1 ORDER BY last_activity_at DESC")
    suspend fun getActiveUserSessionsForDevice(deviceId: String): List<com.example.data.local.host.entity.UserSessionEntity>

    @Query("SELECT * FROM user_sessions WHERE is_active = 1 ORDER BY last_activity_at DESC")
    fun observeAllActiveUserSessions(): Flow<List<com.example.data.local.host.entity.UserSessionEntity>>

    @Query("UPDATE user_sessions SET last_activity_at = :lastActivityAt WHERE session_id = :sessionId AND is_active = 1")
    suspend fun touchUserSessionActivity(sessionId: String, lastActivityAt: Long)

    @Query(
        """
        UPDATE user_sessions
        SET is_active = 0, revoked_at = :revokedAt, revoke_reason = :reason
        WHERE session_id = :sessionId AND is_active = 1
        """,
    )
    suspend fun revokeUserSessionById(sessionId: String, revokedAt: Long, reason: String)

    @Query(
        """
        UPDATE user_sessions
        SET is_active = 0, revoked_at = :revokedAt, revoke_reason = :reason
        WHERE user_id = :userId AND is_active = 1
        """,
    )
    suspend fun revokeAllUserSessionsForUser(userId: String, revokedAt: Long, reason: String)

    @Query(
        """
        UPDATE user_sessions
        SET is_active = 0, revoked_at = :revokedAt, revoke_reason = :reason
        WHERE device_id = :deviceId AND is_active = 1
        """,
    )
    suspend fun revokeUserSessionsForDevice(deviceId: String, revokedAt: Long, reason: String)
}
