package com.example.core.auth

import com.example.data.local.host.entity.PermissionEntity
import com.example.data.local.host.entity.RoleEntity
import com.example.data.local.host.entity.UserEntity
import com.example.data.local.host.entity.UserPermissionEntity

/**
 * Hasil evaluasi hak akses efektif suatu akun pengguna pada satu waktu.
 * Menggunakan prinsip default-deny: izin yang tidak tercantum di [effectivePermissions]
 * otomatis ditolak.
 */
data class EffectivePermissionSnapshot(
    val userId: String,
    val roleCode: String,
    val roleDisplayName: String,
    val hierarchyLevel: Int,
    val rolePermissions: Set<String>,
    val allowOverrides: Set<String>,
    val denyOverrides: Set<String>,
    val effectivePermissions: Set<String>,
) {
    fun hasPermission(permissionCode: String): Boolean {
        return effectivePermissions.contains(permissionCode)
    }

    fun hasPermission(permission: PosMawarPermission): Boolean {
        return effectivePermissions.contains(permission.code)
    }
}

class AuthorizationException(
    val code: String,
    override val message: String,
) : SecurityException(message)

/**
 * Mesin evaluasi RBAC + per-user overrides + anti-eskalasi hak akses (Tahap 6A).
 */
object PosMawarRbacEngine {

    const val EFFECT_ALLOW = "ALLOW"
    const val EFFECT_DENY = "DENY"

    private val validPermissionCodes: Set<String> = PosMawarPermission.entries.map { it.code }.toSet()

    fun resolveEffectivePermissions(
        user: UserEntity,
        role: RoleEntity?,
        rolePermissionRows: List<PermissionEntity>,
        userOverrides: List<UserPermissionEntity>,
    ): EffectivePermissionSnapshot {
        // Default-deny: jika akun nonaktif / terhapus atau perannya nonaktif / terhapus, kosongkan seluruh izin
        if (!user.isActive || user.isDeleted) {
            return EffectivePermissionSnapshot(
                userId = user.userId,
                roleCode = user.roleCode,
                roleDisplayName = role?.displayName ?: fallbackRoleDisplayName(user.roleCode),
                hierarchyLevel = role?.hierarchyLevel ?: fallbackRoleHierarchy(user.roleCode),
                rolePermissions = emptySet(),
                allowOverrides = emptySet(),
                denyOverrides = emptySet(),
                effectivePermissions = emptySet(),
            )
        }
        if (role != null && (!role.isActive || role.isDeleted)) {
            return EffectivePermissionSnapshot(
                userId = user.userId,
                roleCode = user.roleCode,
                roleDisplayName = role.displayName,
                hierarchyLevel = role.hierarchyLevel,
                rolePermissions = emptySet(),
                allowOverrides = emptySet(),
                denyOverrides = emptySet(),
                effectivePermissions = emptySet(),
            )
        }

        val roleGranted = if (rolePermissionRows.isNotEmpty()) {
            rolePermissionRows
                .filter { it.isAllowed && validPermissionCodes.contains(it.permissionCode) }
                .map { it.permissionCode }
                .toSet()
        } else if (role == null && user.roleCode == "KADER") {
            // Kompatibilitas aman untuk akun warisan Tahap 2/3 dengan role_code 'KADER'
            setOf(
                PosMawarPermission.PARTICIPANTS_VIEW.code,
                PosMawarPermission.FAMILIES_VIEW.code,
                PosMawarPermission.SESSIONS_VIEW.code,
                PosMawarPermission.SESSIONS_VIEW_HISTORY.code,
            )
        } else {
            emptySet()
        }

        val activeOverrides = userOverrides.filter {
            it.isActive && validPermissionCodes.contains(it.permissionCode)
        }
        val allowOverrides = activeOverrides
            .filter { it.effect == EFFECT_ALLOW }
            .map { it.permissionCode }
            .toSet()
        val denyOverrides = activeOverrides
            .filter { it.effect == EFFECT_DENY }
            .map { it.permissionCode }
            .toSet()

        // DENY selalu mengalahkan izin bawaan peran maupun ALLOW agar pembatasan khusus aman.
        val effective = (roleGranted + allowOverrides) - denyOverrides

        return EffectivePermissionSnapshot(
            userId = user.userId,
            roleCode = user.roleCode,
            roleDisplayName = role?.displayName ?: fallbackRoleDisplayName(user.roleCode),
            hierarchyLevel = role?.hierarchyLevel ?: fallbackRoleHierarchy(user.roleCode),
            rolePermissions = roleGranted,
            allowOverrides = allowOverrides,
            denyOverrides = denyOverrides,
            effectivePermissions = effective,
        )
    }

    /**
     * Validasi agar aktor tidak pernah bisa melakukan eskalasi wewenang atau mengambil alih peran yang lebih tinggi:
     * - Admin (hierarchy < KETUA) tidak bisa membuat/mengubah/menonaktifkan/mereset PIN Ketua atau sesama Admin.
     * - Aktor tidak bisa menetapkan peran dengan hierarchy >= miliknya kecuali dirinya Ketua Posyandu.
     */
    fun assertCanManageTargetUser(
        actorSnapshot: EffectivePermissionSnapshot,
        targetCurrentRole: RoleEntity?,
        targetNewRole: RoleEntity,
    ) {
        if (!actorSnapshot.hasPermission(PosMawarPermission.USERS_MANAGE)) {
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akun Anda tidak memiliki izin mengelola pengguna (users.manage).",
            )
        }
        if (actorSnapshot.roleCode == PosMawarRoleCatalog.ROLE_KETUA_POSYANDU) {
            return
        }

        val currentLevel = targetCurrentRole?.hierarchyLevel ?: 0
        if (targetCurrentRole?.roleCode == PosMawarRoleCatalog.ROLE_KETUA_POSYANDU ||
            currentLevel >= actorSnapshot.hierarchyLevel
        ) {
            throw AuthorizationException(
                "PRIVILEGE_ESCALATION_BLOCKED",
                "Anda tidak berwenang mengubah atau mereset akun dengan peran setara atau lebih tinggi (${targetCurrentRole?.displayName ?: "Ketua"}).",
            )
        }

        if (targetNewRole.roleCode == PosMawarRoleCatalog.ROLE_KETUA_POSYANDU ||
            targetNewRole.hierarchyLevel >= actorSnapshot.hierarchyLevel
        ) {
            throw AuthorizationException(
                "PRIVILEGE_ESCALATION_BLOCKED",
                "Anda tidak berwenang memberikan peran '${targetNewRole.displayName}' yang setara atau lebih tinggi dari peran Anda.",
            )
        }
    }

    /**
     * Validasi pengelolaan definisi peran & pemetaan permission:
     * Hanya pemilik izin `roles.manage` (secara bawaan Ketua Posyandu) yang boleh mengatur peran & izin,
     * serta tetap dicegah memberikan hak melebihi yang dimiliki atau menghapus peran sistem/terpakai.
     */
    fun assertCanManageRolesAndPermissions(actorSnapshot: EffectivePermissionSnapshot) {
        if (!actorSnapshot.hasPermission(PosMawarPermission.ROLES_MANAGE)) {
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Hanya peran berwenang (roles.manage) yang dapat mengelola peran dan hak akses.",
            )
        }
    }

    fun assertCanGrantPermissionCodes(
        actorSnapshot: EffectivePermissionSnapshot,
        requestedAllowCodes: Set<String>,
    ) {
        val unknown = requestedAllowCodes - validPermissionCodes
        if (unknown.isNotEmpty()) {
            throw AuthorizationException(
                "UNKNOWN_PERMISSION",
                "Kode hak akses tidak dikenali: ${unknown.joinToString()}",
            )
        }
        if (actorSnapshot.roleCode == PosMawarRoleCatalog.ROLE_KETUA_POSYANDU) {
            return
        }
        val missingFromActor = requestedAllowCodes - actorSnapshot.effectivePermissions
        if (missingFromActor.isNotEmpty()) {
            throw AuthorizationException(
                "PRIVILEGE_ESCALATION_BLOCKED",
                "Tidak boleh memberikan hak akses yang tidak dimiliki aktor: ${missingFromActor.joinToString()}",
            )
        }
        val ketuaExclusiveAttempt = requestedAllowCodes.filter { code ->
            PosMawarPermission.fromCode(code)?.isKetuaExclusiveByDefault == true
        }
        if (ketuaExclusiveAttempt.isNotEmpty()) {
            throw AuthorizationException(
                "PRIVILEGE_ESCALATION_BLOCKED",
                "Hak akses eksklusif Ketua (${ketuaExclusiveAttempt.joinToString()}) tidak dapat diberikan oleh peran lain.",
            )
        }
    }

    fun fallbackRoleDisplayName(roleCode: String): String {
        return PosMawarRoleCatalog.templateFor(roleCode)?.displayName
            ?: if (roleCode == "KADER") "Kader Posyandu (Warisan)" else roleCode
    }

    fun fallbackRoleHierarchy(roleCode: String): Int {
        return PosMawarRoleCatalog.templateFor(roleCode)?.hierarchyLevel
            ?: when (roleCode) {
                PosMawarRoleCatalog.ROLE_KETUA_POSYANDU -> PosMawarRoleCatalog.HIERARCHY_KETUA
                PosMawarRoleCatalog.ROLE_ADMIN -> PosMawarRoleCatalog.HIERARCHY_ADMIN
                else -> PosMawarRoleCatalog.HIERARCHY_KADER
            }
    }
}
