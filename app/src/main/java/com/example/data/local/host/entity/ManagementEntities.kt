package com.example.data.local.host.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "users",
    indices = [
        Index(value = ["username"], unique = true),
        Index(value = ["role_code"]),
        Index(value = ["is_deleted"]),
    ],
)
data class UserEntity(
    @PrimaryKey
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "username")
    val username: String,
    @ColumnInfo(name = "full_name")
    val fullName: String,
    @ColumnInfo(name = "role_code")
    val roleCode: String,
    @ColumnInfo(name = "pin_hash")
    val pinHash: String? = null,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
    @ColumnInfo(name = "deleted_by_user_id")
    val deletedByUserId: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "created_by_user_id")
    val createdByUserId: String? = null,
    @ColumnInfo(name = "updated_by_user_id")
    val updatedByUserId: String? = null,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
    @ColumnInfo(name = "nickname")
    val nickname: String? = null,
    @ColumnInfo(name = "phone_number")
    val phoneNumber: String? = null,
    @ColumnInfo(name = "last_active_at")
    val lastActiveAt: Long? = null,
    @ColumnInfo(name = "failed_login_attempts", defaultValue = "0")
    val failedLoginAttempts: Int = 0,
    @ColumnInfo(name = "locked_until_at")
    val lockedUntilAt: Long? = null,
    @ColumnInfo(name = "pin_updated_at")
    val pinUpdatedAt: Long? = null,
)

@Entity(
    tableName = "devices",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["user_id"],
            childColumns = ["assigned_user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["device_identifier"], unique = true),
        Index(value = ["assigned_user_id"]),
        Index(value = ["is_deleted"]),
    ],
)
data class DeviceEntity(
    @PrimaryKey
    @ColumnInfo(name = "device_id")
    val deviceId: String,
    @ColumnInfo(name = "device_identifier")
    val deviceIdentifier: String,
    @ColumnInfo(name = "device_name")
    val deviceName: String,
    @ColumnInfo(name = "device_mode")
    val deviceMode: String,
    @ColumnInfo(name = "assigned_user_id")
    val assignedUserId: String? = null,
    @ColumnInfo(name = "last_known_ip")
    val lastKnownIp: String? = null,
    @ColumnInfo(name = "is_trusted")
    val isTrusted: Boolean = false,
    @ColumnInfo(name = "last_seen_at")
    val lastSeenAt: Long? = null,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
    @ColumnInfo(name = "deleted_by_user_id")
    val deletedByUserId: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "created_by_user_id")
    val createdByUserId: String? = null,
    @ColumnInfo(name = "updated_by_user_id")
    val updatedByUserId: String? = null,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)

@Entity(
    tableName = "device_roles",
    foreignKeys = [
        ForeignKey(
            entity = DeviceEntity::class,
            parentColumns = ["device_id"],
            childColumns = ["device_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["user_id"],
            childColumns = ["user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["device_id"]),
        Index(value = ["user_id"]),
        Index(value = ["device_id", "user_id", "role_code"]),
        Index(value = ["is_deleted"]),
    ],
)
data class DeviceRoleEntity(
    @PrimaryKey
    @ColumnInfo(name = "device_role_id")
    val deviceRoleId: String,
    @ColumnInfo(name = "device_id")
    val deviceId: String,
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "role_code")
    val roleCode: String,
    @ColumnInfo(name = "granted_at")
    val grantedAt: Long,
    @ColumnInfo(name = "revoked_at")
    val revokedAt: Long? = null,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
    @ColumnInfo(name = "deleted_by_user_id")
    val deletedByUserId: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "created_by_user_id")
    val createdByUserId: String? = null,
    @ColumnInfo(name = "updated_by_user_id")
    val updatedByUserId: String? = null,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)

@Entity(
    tableName = "permissions",
    indices = [
        Index(value = ["role_code", "permission_code"], unique = true),
        Index(value = ["permission_code"]),
    ],
)
data class PermissionEntity(
    @PrimaryKey
    @ColumnInfo(name = "permission_id")
    val permissionId: String,
    @ColumnInfo(name = "permission_code")
    val permissionCode: String,
    @ColumnInfo(name = "role_code")
    val roleCode: String,
    @ColumnInfo(name = "description")
    val description: String,
    @ColumnInfo(name = "is_allowed")
    val isAllowed: Boolean = true,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "created_by_user_id")
    val createdByUserId: String? = null,
    @ColumnInfo(name = "updated_by_user_id")
    val updatedByUserId: String? = null,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)

@Entity(
    tableName = "roles",
    indices = [
        Index(value = ["is_deleted"]),
        Index(value = ["hierarchy_level"]),
    ],
)
data class RoleEntity(
    @PrimaryKey
    @ColumnInfo(name = "role_code")
    val roleCode: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "description")
    val description: String,
    @ColumnInfo(name = "is_system_role")
    val isSystemRole: Boolean = false,
    @ColumnInfo(name = "hierarchy_level")
    val hierarchyLevel: Int = 40,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)

@Entity(
    tableName = "user_permissions",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["user_id"],
            childColumns = ["user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["user_id", "permission_code"], unique = true),
        Index(value = ["user_id"]),
        Index(value = ["permission_code"]),
    ],
)
data class UserPermissionEntity(
    @PrimaryKey
    @ColumnInfo(name = "user_permission_id")
    val userPermissionId: String,
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "permission_code")
    val permissionCode: String,
    @ColumnInfo(name = "effect")
    val effect: String, // "ALLOW" atau "DENY"
    @ColumnInfo(name = "reason")
    val reason: String? = null,
    @ColumnInfo(name = "granted_by_user_id")
    val grantedByUserId: String? = null,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "version")
    val version: Long = 1L,
)

@Entity(
    tableName = "user_sessions",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["user_id"],
            childColumns = ["user_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = DeviceEntity::class,
            parentColumns = ["device_id"],
            childColumns = ["device_id"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["session_token_hash"], unique = true),
        Index(value = ["user_id"]),
        Index(value = ["device_id"]),
        Index(value = ["user_id", "is_active"]),
        Index(value = ["device_id", "is_active"]),
    ],
)
data class UserSessionEntity(
    @PrimaryKey
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "device_id")
    val deviceId: String,
    @ColumnInfo(name = "session_token_hash")
    val sessionTokenHash: String,
    @ColumnInfo(name = "auth_channel")
    val authChannel: String,
    @ColumnInfo(name = "client_ip")
    val clientIp: String? = null,
    @ColumnInfo(name = "issued_at")
    val issuedAt: Long,
    @ColumnInfo(name = "last_activity_at")
    val lastActivityAt: Long,
    @ColumnInfo(name = "idle_timeout_ms")
    val idleTimeoutMs: Long,
    @ColumnInfo(name = "expires_at")
    val expiresAt: Long,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "revoked_at")
    val revokedAt: Long? = null,
    @ColumnInfo(name = "revoke_reason")
    val revokeReason: String? = null,
)

