package com.example.core.auth

import androidx.room.withTransaction
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.DeviceEntity
import com.example.data.local.host.entity.PermissionEntity
import com.example.data.local.host.entity.RoleEntity
import com.example.data.local.host.entity.UserEntity
import com.example.data.local.host.entity.UserPermissionEntity
import com.example.data.local.host.entity.UserSessionEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class UserAccountSummary(
    val user: UserEntity,
    val roleDisplayName: String,
    val hierarchyLevel: Int,
    val effectivePermissions: Set<String>,
    val activeSessionCount: Int,
    val userOverrides: List<UserPermissionEntity>,
)

data class RoleWithPermissionsSummary(
    val role: RoleEntity,
    val permissionCodes: Set<String>,
    val assignedUserCount: Int,
)

sealed class UserLoginOutcome {
    data class Success(
        val sessionToken: String,
        val session: UserSessionEntity,
        val user: UserEntity,
        val permissions: EffectivePermissionSnapshot,
        val mustChangePassword: Boolean = false,
    ) : UserLoginOutcome()

    data class Failed(
        val httpStatusCode: Int,
        val errorCode: String,
        val message: String,
        val lockedUntilEpochMs: Long? = null,
    ) : UserLoginOutcome()
}

sealed class UserSessionValidationOutcome {
    data class Valid(
        val session: UserSessionEntity,
        val user: UserEntity,
        val permissions: EffectivePermissionSnapshot,
        val mustChangePassword: Boolean = false,
    ) : UserSessionValidationOutcome()

    data class Invalid(
        val httpStatusCode: Int,
        val errorCode: String,
        val message: String,
    ) : UserSessionValidationOutcome()
}

/**
 * Pengelola inti akun pengguna/kader, peran (RBAC), hak akses granular, dan sesi login (Tahap 6A).
 *
 * ATURAN KEAMANAN:
 * - Memisahkan identitas perangkat (`device_id`) dengan identitas akun kader (`user_id`).
 * - Tidak pernah menggunakan NIK sebagai username maupun kredensial login.
 * - Tidak pernah menyimpan atau mencatat PIN plaintext.
 * - Mengevaluasi permission secara langsung dari database Host (default-deny).
 * - Mencabut sesi pengguna seketika saat akun dinonaktifkan, PIN direset, atau perangkat dicabut.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class UserAuthAccountManager(
    private val databaseController: HostDatabaseController,
    private val hostDeviceIdProvider: () -> String,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxFailedAttempts: Int = DEFAULT_MAX_FAILED_ATTEMPTS,
    private val lockoutDurationMs: Long = DEFAULT_LOCKOUT_DURATION_MS,
    private val defaultIdleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    private val defaultSessionTtlMs: Long = DEFAULT_SESSION_TTL_MS,
    private val bootstrapStateStore: AuthBootstrapStateStore = InMemoryAuthBootstrapStateStore(),
) {
    private val loginThrottleMutex = Mutex()
    private val failedAttemptsByIp = HashMap<String, MutableList<Long>>()

    fun observeUsersWithDetails(): Flow<List<UserAccountSummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.managementDao().observeActiveUsers().map { users ->
                val roles = db.managementDao().getAllActiveRoles().associateBy { it.roleCode }
                val activeSessions = users.associate { u ->
                    u.userId to db.managementDao().getActiveUserSessionsForUser(u.userId).size
                }
                users.map { user ->
                    val role = roles[user.roleCode]
                    val rolePerms = db.managementDao().getAllPermissionsForRole(user.roleCode)
                    val overrides = db.managementDao().getActiveUserPermissionOverrides(user.userId)
                    val snapshot = PosMawarRbacEngine.resolveEffectivePermissions(
                        user = user,
                        role = role,
                        rolePermissionRows = rolePerms,
                        userOverrides = overrides,
                    )
                    UserAccountSummary(
                        user = user,
                        roleDisplayName = snapshot.roleDisplayName,
                        hierarchyLevel = snapshot.hierarchyLevel,
                        effectivePermissions = snapshot.effectivePermissions,
                        activeSessionCount = activeSessions[user.userId] ?: 0,
                        userOverrides = overrides,
                    )
                }
            }
        }
    }

    fun observeRolesWithPermissions(): Flow<List<RoleWithPermissionsSummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.managementDao().observeAllRoles().map { roles ->
                roles.map { role ->
                    val perms = db.managementDao().getAllowedPermissionsForRole(role.roleCode)
                        .map { it.permissionCode }
                        .toSet()
                    val count = db.managementDao().countUsersByRoleCode(role.roleCode)
                    RoleWithPermissionsSummary(
                        role = role,
                        permissionCodes = perms,
                        assignedUserCount = count,
                    )
                }
            }
        }
    }

    fun observeUserSecurityAuditLogs(limit: Int = 150): Flow<List<AuditLogEntity>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.syncSecurityDao().observeUserSecurityAuditLogs(limit)
        }
    }

    fun observeAuditLogsForUser(userId: String, limit: Int = 100): Flow<List<AuditLogEntity>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.syncSecurityDao().observeAuditLogsForUser(userId, limit)
        }
    }

    suspend fun getUsersWithDetails(): List<UserAccountSummary> {
        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val users = dao.getAllNonDeletedUsers()
        val roles = dao.getAllActiveRoles().associateBy { it.roleCode }
        return users.map { user ->
            val role = roles[user.roleCode]
            val rolePerms = dao.getAllPermissionsForRole(user.roleCode)
            val overrides = dao.getActiveUserPermissionOverrides(user.userId)
            val snapshot = PosMawarRbacEngine.resolveEffectivePermissions(
                user = user,
                role = role,
                rolePermissionRows = rolePerms,
                userOverrides = overrides,
            )
            val activeSessions = dao.getActiveUserSessionsForUser(user.userId).size
            UserAccountSummary(
                user = user,
                roleDisplayName = snapshot.roleDisplayName,
                hierarchyLevel = snapshot.hierarchyLevel,
                effectivePermissions = snapshot.effectivePermissions,
                activeSessionCount = activeSessions,
                userOverrides = overrides,
            )
        }
    }

    suspend fun getRolesWithPermissions(): List<RoleWithPermissionsSummary> {
        val dao = databaseController.hostDatabase.managementDao()
        return dao.getAllActiveRoles().map { role ->
            val perms = dao.getAllowedPermissionsForRole(role.roleCode)
                .map { it.permissionCode }
                .toSet()
            val count = dao.countUsersByRoleCode(role.roleCode)
            RoleWithPermissionsSummary(
                role = role,
                permissionCodes = perms,
                assignedUserCount = count,
            )
        }
    }

    suspend fun needsInitialKetuaSetup(): Boolean {
        return databaseController.hostDatabase.managementDao()
            .countCredentialedActiveUsersByRoleCode(PosMawarRoleCatalog.ROLE_KETUA_POSYANDU) == 0
    }

    fun isMustChangePassword(userId: String): Boolean {
        return bootstrapStateStore.mustChangePassword(userId)
    }

    /**
     * Inisialisasi akun admin bootstrap satu kali saja pada penggunaan pertama Host.
     * - Tidak pernah membuat ulang akun bila bootstrap sudah pernah selesai atau Ketua aktif sudah ada.
     * - Tidak menyimpan password plaintext permanen: hanya menghitung hash PBKDF2 saat seeding awal.
     * - Mewajibkan penggantian password segera setelah login pertama.
     */
    suspend fun ensureInitialAdminBootstrapIfNeeded(): Boolean {
        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        if (bootstrapStateStore.isBootstrapSeeded()) return false
        if (dao.countCredentialedActiveUsersByRoleCode(PosMawarRoleCatalog.ROLE_KETUA_POSYANDU) > 0) {
            bootstrapStateStore.markBootstrapSeeded()
            return false
        }

        val initialUsername = BOOTSTRAP_INITIAL_USERNAME
        val initialSecret = BOOTSTRAP_INITIAL_USERNAME
        val initialHash = PinHasher.hashPassword(initialSecret, allowInitialBootstrap = true)
        val now = clock()
        val hostDeviceId = hostDeviceIdProvider()

        val createdUserId = db.withTransaction {
            ensureHostDeviceRecord(db, hostDeviceId, now)
            if (dao.countCredentialedActiveUsersByRoleCode(PosMawarRoleCatalog.ROLE_KETUA_POSYANDU) > 0) {
                return@withTransaction null
            }
            if (dao.getActiveUserByUsername(initialUsername) != null) {
                return@withTransaction null
            }
            val user = UserEntity(
                userId = IdGenerator.newPermanentId("usr"),
                username = initialUsername,
                fullName = "Ketua Posyandu (Admin Awal)",
                roleCode = PosMawarRoleCatalog.ROLE_KETUA_POSYANDU,
                pinHash = initialHash,
                isActive = true,
                isDeleted = false,
                createdAt = now,
                updatedAt = now,
                createdByUserId = null,
                updatedByUserId = null,
                version = 1L,
                nickname = "Admin",
                phoneNumber = null,
                lastActiveAt = null,
                failedLoginAttempts = 0,
                lockedUntilAt = null,
                pinUpdatedAt = now,
            )
            dao.insertUser(user)
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "users",
                    recordId = user.userId,
                    action = DatabaseConstants.AuditAction.CREATE,
                    actorUserId = user.userId,
                    actorDeviceId = hostDeviceId,
                    summary = "Akun bootstrap awal '${user.username}' dibuat; username dan password dapat diubah kapan saja melalui Pengaturan Akun.",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
            user.userId
        }

        bootstrapStateStore.markBootstrapSeeded()
        if (createdUserId != null) {
            bootstrapStateStore.setMustChangePassword(createdUserId, false)
            return true
        }
        return false
    }

    /**
     * Membuat akun Ketua Posyandu pertama secara eksplisit saat Host belum memiliki akun Ketua ber-PIN.
     * Tidak menggunakan kredensial/PIN hardcoded bawaan.
     */
    suspend fun bootstrapInitialKetua(
        username: String,
        fullName: String,
        pin: String,
        nickname: String? = null,
        phoneNumber: String? = null,
    ): UserAccountSummary {
        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        if (dao.countCredentialedActiveUsersByRoleCode(PosMawarRoleCatalog.ROLE_KETUA_POSYANDU) > 0) {
            throw AuthorizationException(
                "BOOTSTRAP_ALREADY_COMPLETED",
                "Akun Ketua Posyandu sudah tersedia. Masuk dengan akun Ketua untuk mengelola pengguna lainnya.",
            )
        }

        val cleanUsername = normalizeAndValidateUsername(username)
        val cleanFullName = validateFullName(fullName)
        val pinHash = PinHasher.hashPin(pin)
        val now = clock()
        val hostDeviceId = hostDeviceIdProvider()

        return db.withTransaction {
            ensureHostDeviceRecord(db, hostDeviceId, now)
            val existingByUsername = dao.getActiveUserByUsername(cleanUsername)
            if (existingByUsername != null) {
                throw IllegalArgumentException("Username '$cleanUsername' sudah digunakan.")
            }

            val user = UserEntity(
                userId = IdGenerator.newPermanentId("usr"),
                username = cleanUsername,
                fullName = cleanFullName,
                roleCode = PosMawarRoleCatalog.ROLE_KETUA_POSYANDU,
                pinHash = pinHash,
                isActive = true,
                isDeleted = false,
                createdAt = now,
                updatedAt = now,
                createdByUserId = null,
                updatedByUserId = null,
                version = 1L,
                nickname = nickname?.trim()?.takeIf { it.isNotEmpty() },
                phoneNumber = phoneNumber?.trim()?.takeIf { it.isNotEmpty() },
                lastActiveAt = null,
                failedLoginAttempts = 0,
                lockedUntilAt = null,
                pinUpdatedAt = now,
            )
            dao.insertUser(user)
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "users",
                    recordId = user.userId,
                    action = DatabaseConstants.AuditAction.CREATE,
                    actorUserId = user.userId,
                    actorDeviceId = hostDeviceId,
                    summary = "Registrasi Ketua Posyandu awal '${user.fullName}' (${user.username})",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
            buildSummaryForUser(user).also {
                bootstrapStateStore.markBootstrapSeeded()
            }
        }
    }

    suspend fun loginUser(
        username: String,
        pin: String,
        deviceId: String,
        authChannel: String,
        clientIp: String? = null,
        idleTimeoutMs: Long = defaultIdleTimeoutMs,
    ): UserLoginOutcome {
        val cleanUsername = username.trim().lowercase()
        val now = clock()
        val db = databaseController.hostDatabase
        val dao = db.managementDao()

        if (cleanUsername.isEmpty() || pin.isEmpty()) {
            return UserLoginOutcome.Failed(
                httpStatusCode = 400,
                errorCode = "MISSING_CREDENTIALS",
                message = "Username dan PIN wajib diisi.",
            )
        }

        val ipKey = clientIp?.trim()?.takeIf { it.isNotEmpty() } ?: "local"
        val isIpRateLimited = loginThrottleMutex.withLock {
            val entries = failedAttemptsByIp[ipKey] ?: mutableListOf()
            entries.removeAll { now - it > lockoutDurationMs }
            entries.size >= maxFailedAttempts * 2
        }
        if (isIpRateLimited) {
            recordAuthAudit(
                tableName = "user_sessions",
                recordId = ipKey,
                action = DatabaseConstants.AuditAction.USER_LOGIN_FAILED,
                actorUserId = null,
                actorDeviceId = deviceId,
                summary = "Login ditolak sementara karena terlalu banyak kegagalan dari alamat $ipKey.",
                createdAt = now,
            )
            return UserLoginOutcome.Failed(
                httpStatusCode = 429,
                errorCode = "LOGIN_RATE_LIMITED",
                message = "Terlalu banyak percobaan login gagal. Tunggu sebentar sebelum mencoba lagi.",
                lockedUntilEpochMs = now + lockoutDurationMs,
            )
        }

        val user = dao.getActiveUserByUsername(cleanUsername)
        if (user == null) {
            recordFailedIpAttempt(ipKey, now)
            recordAuthAudit(
                tableName = "user_sessions",
                recordId = cleanUsername.take(40),
                action = DatabaseConstants.AuditAction.USER_LOGIN_FAILED,
                actorUserId = null,
                actorDeviceId = deviceId,
                summary = "Login gagal untuk username tidak terdaftar '$cleanUsername' pada perangkat $deviceId.",
                createdAt = now,
            )
            return UserLoginOutcome.Failed(
                httpStatusCode = 401,
                errorCode = "INVALID_CREDENTIALS",
                message = "Username atau PIN tidak cocok.",
            )
        }

        if (!user.isActive || user.isDeleted) {
            recordAuthAudit(
                tableName = "user_sessions",
                recordId = user.userId,
                action = DatabaseConstants.AuditAction.USER_LOGIN_FAILED,
                actorUserId = user.userId,
                actorDeviceId = deviceId,
                summary = "Upaya login akun nonaktif '${user.fullName}' pada perangkat $deviceId ditolak.",
                createdAt = now,
            )
            return UserLoginOutcome.Failed(
                httpStatusCode = 403,
                errorCode = "ACCOUNT_DISABLED",
                message = "Akun pengguna sedang dinonaktifkan. Hubungi Ketua Posyandu atau Admin.",
            )
        }

        val lockedUntil = user.lockedUntilAt
        if (lockedUntil != null && now < lockedUntil) {
            val remainingSec = ((lockedUntil - now) / 1000L).coerceAtLeast(1L)
            recordAuthAudit(
                tableName = "user_sessions",
                recordId = user.userId,
                action = DatabaseConstants.AuditAction.USER_LOGIN_FAILED,
                actorUserId = user.userId,
                actorDeviceId = deviceId,
                summary = "Login '${user.username}' ditolak karena masa jeda kunci sementara ($remainingSec detik).",
                createdAt = now,
            )
            return UserLoginOutcome.Failed(
                httpStatusCode = 429,
                errorCode = "ACCOUNT_LOCKED",
                message = "Akun dikunci sementara setelah beberapa kali salah PIN. Coba lagi dalam $remainingSec detik.",
                lockedUntilEpochMs = lockedUntil,
            )
        }

        val storedHash = user.pinHash
        if (storedHash.isNullOrBlank()) {
            recordAuthAudit(
                tableName = "user_sessions",
                recordId = user.userId,
                action = DatabaseConstants.AuditAction.USER_LOGIN_FAILED,
                actorUserId = user.userId,
                actorDeviceId = deviceId,
                summary = "Akun '${user.username}' belum memiliki PIN aktif sehingga tidak dapat masuk.",
                createdAt = now,
            )
            return UserLoginOutcome.Failed(
                httpStatusCode = 403,
                errorCode = "PIN_NOT_CONFIGURED",
                message = "PIN akun belum disiapkan. Minta Ketua Posyandu atau Admin menyetel PIN terlebih dahulu.",
            )
        }

        if (!PinHasher.verifyCredential(pin, storedHash)) {
            recordFailedIpAttempt(ipKey, now)
            val prevAttempts = if (lockedUntil != null && now >= lockedUntil) 0 else user.failedLoginAttempts
            val nextAttempts = prevAttempts + 1
            val nextLockedUntil = if (nextAttempts >= maxFailedAttempts) {
                now + lockoutDurationMs
            } else {
                null
            }
            dao.updateUserLoginThrottle(
                userId = user.userId,
                failedAttempts = nextAttempts,
                lockedUntilAt = nextLockedUntil,
                updatedAt = now,
            )
            recordAuthAudit(
                tableName = "user_sessions",
                recordId = user.userId,
                action = DatabaseConstants.AuditAction.USER_LOGIN_FAILED,
                actorUserId = user.userId,
                actorDeviceId = deviceId,
                summary = if (nextLockedUntil != null) {
                    "PIN salah ke-$nextAttempts untuk '${user.username}'; akun dikunci sementara (${lockoutDurationMs / 1000L} detik)."
                } else {
                    "PIN salah ($nextAttempts/$maxFailedAttempts) untuk '${user.username}' pada perangkat $deviceId."
                },
                createdAt = now,
            )
            val errMsg = if (nextLockedUntil != null) {
                "Terlalu banyak salah PIN. Akun dikunci sementara selama ${lockoutDurationMs / 1000L} detik."
            } else {
                "Username atau PIN tidak cocok (percobaan $nextAttempts dari $maxFailedAttempts)."
            }
            return UserLoginOutcome.Failed(
                httpStatusCode = if (nextLockedUntil != null) 429 else 401,
                errorCode = if (nextLockedUntil != null) "ACCOUNT_LOCKED" else "INVALID_CREDENTIALS",
                message = errMsg,
                lockedUntilEpochMs = nextLockedUntil,
            )
        }

        // Validasi perangkat target sebelum menerbitkan sesi
        if (authChannel == AUTH_CHANNEL_HOST_LOCAL) {
            ensureHostDeviceRecord(db, deviceId, now)
        } else {
            val clientDevice = dao.getDeviceById(deviceId)
            if (clientDevice == null || clientDevice.isDeleted || !clientDevice.isTrusted) {
                return UserLoginOutcome.Failed(
                    httpStatusCode = 403,
                    errorCode = "DEVICE_REVOKED_OR_UNTRUSTED",
                    message = "Perangkat tidak berstatus aktif/dipercaya di Host.",
                )
            }
        }

        val rawToken = PinHasher.generateOpaqueSessionToken()
        val tokenHash = PinHasher.hashSessionToken(rawToken)
        val sessionId = IdGenerator.newPermanentId("ses")
        val sanitizedIdleMs = idleTimeoutMs.coerceIn(MIN_IDLE_TIMEOUT_MS, MAX_IDLE_TIMEOUT_MS)
        val session = UserSessionEntity(
            sessionId = sessionId,
            userId = user.userId,
            deviceId = deviceId,
            sessionTokenHash = tokenHash,
            authChannel = authChannel,
            clientIp = clientIp,
            issuedAt = now,
            lastActivityAt = now,
            idleTimeoutMs = sanitizedIdleMs,
            expiresAt = now + defaultSessionTtlMs,
            isActive = true,
        )

        var refreshedUser = user
        db.withTransaction {
            dao.markUserLoginSuccess(user.userId, lastActiveAt = now, updatedAt = now)
            dao.insertUserSession(session)
            refreshedUser = dao.getActiveUserById(user.userId) ?: user.copy(
                failedLoginAttempts = 0,
                lockedUntilAt = null,
                lastActiveAt = now,
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "user_sessions",
                    recordId = session.sessionId,
                    action = DatabaseConstants.AuditAction.USER_LOGIN_SUCCESS,
                    actorUserId = user.userId,
                    actorDeviceId = deviceId,
                    summary = "Pengguna '${user.fullName}' (${user.roleCode}) berhasil login melalui $authChannel.",
                    createdAt = now,
                ),
            )
        }

        val snapshot = resolvePermissionsForUser(refreshedUser)
        val mustChange = bootstrapStateStore.mustChangePassword(refreshedUser.userId)
        return UserLoginOutcome.Success(
            sessionToken = rawToken,
            session = session,
            user = refreshedUser,
            permissions = snapshot,
            mustChangePassword = mustChange,
        )
    }

    /**
     * Daftar modul kerja Kader yang diizinkan oleh Host untuk perangkat terpercaya tertentu.
     * Tidak pernah menyertakan peran Ketua Posyandu atau Admin.
     */
    suspend fun getAllowedKaderRoleOptionsForDevice(deviceId: String): List<AllowedKaderRoleOption> {
        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val device = dao.getDeviceById(deviceId)
        if (device == null || device.isDeleted || !device.isTrusted) {
            throw AuthorizationException(
                "DEVICE_REVOKED_OR_UNTRUSTED",
                "Perangkat ini tidak lagi aktif atau dipercaya oleh Host.",
            )
        }

        val activeDeviceRoles = dao.getRolesForDevice(deviceId)
            .filter { it.isActive && !it.isDeleted && it.revokedAt == null }
        val allowedRoles = if (activeDeviceRoles.isNotEmpty()) {
            activeDeviceRoles.mapNotNull { dr ->
                val role = dao.getRoleByCode(dr.roleCode)
                if (role != null && role.isActive && !role.isDeleted &&
                    role.roleCode != PosMawarRoleCatalog.ROLE_KETUA_POSYANDU &&
                    role.roleCode != PosMawarRoleCatalog.ROLE_ADMIN
                ) {
                    role
                } else {
                    null
                }
            }.distinctBy { it.roleCode }
        } else {
            dao.getAllActiveRoles().filter { role ->
                role.roleCode != PosMawarRoleCatalog.ROLE_KETUA_POSYANDU &&
                    role.roleCode != PosMawarRoleCatalog.ROLE_ADMIN &&
                    role.hierarchyLevel <= PosMawarRoleCatalog.HIERARCHY_KADER
            }
        }

        val rolePermPairs = allowedRoles.map { role ->
            val perms = dao.getAllowedPermissionsForRole(role.roleCode)
                .map { it.permissionCode }
                .toSet()
            role to perms
        }

        return KaderWorkModule.entries.mapNotNull { module ->
            val preferred = rolePermPairs.firstOrNull { (role, perms) ->
                role.roleCode == module.defaultRoleCode && module.isAllowedBy(perms)
            } ?: rolePermPairs.firstOrNull { (_, perms) ->
                module.isAllowedBy(perms)
            }
            preferred?.let { (role, _) ->
                AllowedKaderRoleOption(
                    moduleKey = module.moduleKey,
                    title = module.title,
                    subtitle = module.subtitle,
                    roleCode = role.roleCode,
                    roleDisplayName = role.displayName,
                )
            }
        }
    }

    /**
     * Membuka sesi kader terikat perangkat (trusted device) untuk satu modul peran yang diizinkan Host.
     * Tetap menghasilkan token sesi opaque ter-hash SHA-256 di tabel user_sessions, terikat device_id,
     * tercatat di audit log, dan tunduk pada pencabutan perangkat & perubahan izin dinamis di Host.
     */
    suspend fun createKaderDeviceRoleSession(
        deviceId: String,
        moduleKey: String,
        clientIp: String? = null,
        idleTimeoutMs: Long = defaultIdleTimeoutMs,
    ): UserLoginOutcome {
        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val now = clock()

        val device = dao.getDeviceById(deviceId)
        if (device == null || device.isDeleted || !device.isTrusted) {
            return UserLoginOutcome.Failed(
                httpStatusCode = 403,
                errorCode = "DEVICE_REVOKED_OR_UNTRUSTED",
                message = "Perangkat tidak dipercaya atau aksesnya telah dicabut oleh Host.",
            )
        }

        val module = KaderWorkModule.fromKey(moduleKey)
            ?: return UserLoginOutcome.Failed(
                httpStatusCode = 400,
                errorCode = "UNKNOWN_KADER_MODULE",
                message = "Peran tugas kader '$moduleKey' tidak dikenali.",
            )

        val allowedOptions = runCatching { getAllowedKaderRoleOptionsForDevice(deviceId) }
            .getOrElse {
                return UserLoginOutcome.Failed(
                    httpStatusCode = 403,
                    errorCode = "DEVICE_REVOKED_OR_UNTRUSTED",
                    message = it.message ?: "Perangkat tidak memiliki izin kader aktif.",
                )
            }

        val matched = allowedOptions.firstOrNull { it.moduleKey == module.moduleKey }
            ?: run {
                logUnauthorizedAccessAttempt(
                    actorUserId = null,
                    actorDeviceId = deviceId,
                    actionTarget = "kader_module:${module.moduleKey}",
                    reason = "Perangkat mencoba membuka peran '${module.title}' tanpa izin dari Host.",
                )
                return UserLoginOutcome.Failed(
                    httpStatusCode = 403,
                    errorCode = "PERMISSION_DENIED",
                    message = "Peran '${module.title}' tidak diizinkan untuk perangkat ini oleh Host.",
                )
            }

        val deviceTag = PinHasher.hashSessionToken(deviceId).take(6)
        val roleTag = matched.roleCode.lowercase().replace("kader_", "").take(10)
        val scopedUsername = "kader_${roleTag}_$deviceTag"

        val rawToken = PinHasher.generateOpaqueSessionToken()
        val tokenHash = PinHasher.hashSessionToken(rawToken)
        val sessionId = IdGenerator.newPermanentId("ses")
        val sanitizedIdleMs = idleTimeoutMs.coerceIn(MIN_IDLE_TIMEOUT_MS, MAX_IDLE_TIMEOUT_MS)

        var sessionUser: UserEntity? = null
        val session = db.withTransaction {
            val existing = dao.getActiveUserByUsername(scopedUsername)
            val principal = if (existing != null) {
                if (!existing.isActive || existing.isDeleted) {
                    return@withTransaction null
                }
                val updated = if (existing.roleCode != matched.roleCode) {
                    existing.copy(
                        roleCode = matched.roleCode,
                        updatedAt = now,
                        version = existing.version + 1L,
                    ).also { dao.updateUser(it) }
                } else {
                    existing
                }
                updated
            } else {
                val created = UserEntity(
                    userId = IdGenerator.newPermanentId("usr"),
                    username = scopedUsername,
                    fullName = "${matched.title} (${device.deviceName})",
                    roleCode = matched.roleCode,
                    pinHash = null, // Tidak dapat digunakan untuk login password/PIN manual
                    isActive = true,
                    isDeleted = false,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = null,
                    updatedByUserId = null,
                    version = 1L,
                    nickname = matched.title,
                    phoneNumber = null,
                    lastActiveAt = now,
                    failedLoginAttempts = 0,
                    lockedUntilAt = null,
                    pinUpdatedAt = null,
                )
                dao.insertUser(created)
                created
            }

            sessionUser = principal
            val newSession = UserSessionEntity(
                sessionId = sessionId,
                userId = principal.userId,
                deviceId = deviceId,
                sessionTokenHash = tokenHash,
                authChannel = AUTH_CHANNEL_CLIENT_HTTPS,
                clientIp = clientIp,
                issuedAt = now,
                lastActivityAt = now,
                idleTimeoutMs = sanitizedIdleMs,
                expiresAt = now + defaultSessionTtlMs,
                isActive = true,
            )
            dao.updateUserLastActiveAt(principal.userId, now)
            dao.insertUserSession(newSession)
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "user_sessions",
                    recordId = newSession.sessionId,
                    action = DatabaseConstants.AuditAction.USER_LOGIN_SUCCESS,
                    actorUserId = principal.userId,
                    actorDeviceId = deviceId,
                    summary = "Sesi kader '${matched.title}' (${matched.roleCode}) dibuka oleh perangkat terpercaya '${device.deviceName}'.",
                    createdAt = now,
                ),
            )
            newSession
        } ?: return UserLoginOutcome.Failed(
            httpStatusCode = 403,
            errorCode = "ACCOUNT_DISABLED",
            message = "Akses kader untuk perangkat ini sedang dinonaktifkan di Host.",
        )

        val resolvedUser = sessionUser ?: return UserLoginOutcome.Failed(
            httpStatusCode = 500,
            errorCode = "SESSION_INIT_FAILED",
            message = "Gagal menyiapkan sesi kader.",
        )
        val snapshot = resolvePermissionsForUser(resolvedUser)
        return UserLoginOutcome.Success(
            sessionToken = rawToken,
            session = session,
            user = resolvedUser,
            permissions = snapshot,
            mustChangePassword = false,
        )
    }

    suspend fun validateSessionToken(
        rawSessionToken: String?,
        expectedDeviceId: String? = null,
        touchActivity: Boolean = true,
    ): UserSessionValidationOutcome {
        val token = rawSessionToken?.trim()?.takeIf { it.isNotEmpty() }
            ?: return UserSessionValidationOutcome.Invalid(
                httpStatusCode = 401,
                errorCode = "MISSING_USER_SESSION",
                message = "Sesi login pengguna tidak ditemukan. Silakan masuk dengan username & PIN terlebih dahulu.",
            )

        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val now = clock()
        val session = dao.getUserSessionByTokenHash(PinHasher.hashSessionToken(token))
            ?: return UserSessionValidationOutcome.Invalid(
                httpStatusCode = 401,
                errorCode = "INVALID_USER_SESSION",
                message = "Token sesi pengguna tidak valid atau telah kedaluwarsa.",
            )

        if (!session.isActive || session.revokedAt != null) {
            return UserSessionValidationOutcome.Invalid(
                httpStatusCode = 401,
                errorCode = "USER_SESSION_REVOKED",
                message = "Sesi pengguna telah diakhiri (${session.revokeReason ?: "LOGOUT"}).",
            )
        }

        if (expectedDeviceId != null && session.deviceId != expectedDeviceId) {
            logUnauthorizedAccessAttempt(
                actorUserId = session.userId,
                actorDeviceId = expectedDeviceId,
                actionTarget = "session_device_binding",
                reason = "Token sesi milik perangkat lain ditolak pada perangkat $expectedDeviceId.",
            )
            return UserSessionValidationOutcome.Invalid(
                httpStatusCode = 403,
                errorCode = "SESSION_DEVICE_MISMATCH",
                message = "Sesi pengguna tidak terikat ke perangkat ini.",
            )
        }

        val device = dao.getDeviceById(session.deviceId)
        if (device == null || device.isDeleted || !device.isTrusted) {
            dao.revokeUserSessionById(session.sessionId, now, "DEVICE_REVOKED_OR_UNTRUSTED")
            return UserSessionValidationOutcome.Invalid(
                httpStatusCode = 403,
                errorCode = "DEVICE_REVOKED",
                message = "Perangkat telah dicabut sehingga sesi pengguna otomatis berakhir.",
            )
        }

        if (now >= session.expiresAt) {
            dao.revokeUserSessionById(session.sessionId, now, "SESSION_EXPIRED")
            return UserSessionValidationOutcome.Invalid(
                httpStatusCode = 401,
                errorCode = "USER_SESSION_EXPIRED",
                message = "Masa berlaku sesi login telah habis. Silakan login kembali.",
            )
        }

        if (now - session.lastActivityAt > session.idleTimeoutMs) {
            dao.revokeUserSessionById(session.sessionId, now, "SESSION_IDLE_LOCKED")
            return UserSessionValidationOutcome.Invalid(
                httpStatusCode = 401,
                errorCode = "USER_SESSION_IDLE_LOCKED",
                message = "Sesi dikunci otomatis karena tidak aktif. Masukkan PIN untuk masuk kembali.",
            )
        }

        val user = dao.getActiveUserById(session.userId)
        if (user == null || user.isDeleted || !user.isActive) {
            dao.revokeAllUserSessionsForUser(session.userId, now, "USER_DEACTIVATED")
            return UserSessionValidationOutcome.Invalid(
                httpStatusCode = 403,
                errorCode = "ACCOUNT_DISABLED",
                message = "Akun pengguna telah dinonaktifkan. Akses sesi segera dihentikan.",
            )
        }

        var currentSession = session
        if (touchActivity) {
            dao.touchUserSessionActivity(session.sessionId, now)
            dao.updateUserLastActiveAt(user.userId, now)
            currentSession = session.copy(lastActivityAt = now)
        }

        val permissions = resolvePermissionsForUser(user)
        val mustChange = bootstrapStateStore.mustChangePassword(user.userId)
        return UserSessionValidationOutcome.Valid(
            session = currentSession,
            user = user,
            permissions = permissions,
            mustChangePassword = mustChange,
        )
    }

    suspend fun logoutByToken(rawSessionToken: String?): Boolean {
        val token = rawSessionToken?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val session = dao.getUserSessionByTokenHash(PinHasher.hashSessionToken(token)) ?: return false
        if (!session.isActive) return false

        val now = clock()
        db.withTransaction {
            dao.revokeUserSessionById(session.sessionId, now, "LOGOUT")
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "user_sessions",
                    recordId = session.sessionId,
                    action = DatabaseConstants.AuditAction.USER_LOGOUT,
                    actorUserId = session.userId,
                    actorDeviceId = session.deviceId,
                    summary = "Pengguna logout dari perangkat ${session.deviceId} (pairing perangkat tetap dipertahankan).",
                    createdAt = now,
                ),
            )
        }
        return true
    }

    suspend fun createUser(
        actorSessionToken: String,
        username: String,
        fullName: String,
        nickname: String?,
        phoneNumber: String?,
        roleCode: String,
        initialPin: String,
        actorDeviceId: String? = null,
    ): UserAccountSummary {
        val actor = requireValidActorWithPermission(actorSessionToken, PosMawarPermission.USERS_MANAGE, actorDeviceId)
        val db = databaseController.hostDatabase
        val dao = db.managementDao()

        val targetRole = dao.getRoleByCode(roleCode.trim())
            ?: throw IllegalArgumentException("Peran '$roleCode' tidak ditemukan atau nonaktif.")
        if (!targetRole.isActive) {
            throw IllegalArgumentException("Peran '${targetRole.displayName}' sedang nonaktif.")
        }

        PosMawarRbacEngine.assertCanManageTargetUser(
            actorSnapshot = actor.permissions,
            targetCurrentRole = null,
            targetNewRole = targetRole,
        )

        val cleanUsername = normalizeAndValidateUsername(username)
        val cleanFullName = validateFullName(fullName)
        val pinHash = PinHasher.hashPin(initialPin)
        val now = clock()

        return db.withTransaction {
            if (dao.getActiveUserByUsername(cleanUsername) != null) {
                throw IllegalArgumentException("Username '$cleanUsername' sudah digunakan oleh akun lain.")
            }
            val newUser = UserEntity(
                userId = IdGenerator.newPermanentId("usr"),
                username = cleanUsername,
                fullName = cleanFullName,
                roleCode = targetRole.roleCode,
                pinHash = pinHash,
                isActive = true,
                isDeleted = false,
                createdAt = now,
                updatedAt = now,
                createdByUserId = actor.user.userId,
                updatedByUserId = actor.user.userId,
                version = 1L,
                nickname = nickname?.trim()?.takeIf { it.isNotEmpty() },
                phoneNumber = phoneNumber?.trim()?.takeIf { it.isNotEmpty() },
                failedLoginAttempts = 0,
                lockedUntilAt = null,
                pinUpdatedAt = now,
            )
            dao.insertUser(newUser)
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "users",
                    recordId = newUser.userId,
                    action = DatabaseConstants.AuditAction.CREATE,
                    actorUserId = actor.user.userId,
                    actorDeviceId = actor.session.deviceId,
                    summary = "Akun baru '${newUser.fullName}' (${newUser.username}) dibuat dengan peran ${targetRole.displayName}.",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
            buildSummaryForUser(newUser)
        }
    }

    suspend fun updateUserIdentityAndRole(
        actorSessionToken: String,
        targetUserId: String,
        fullName: String,
        nickname: String?,
        phoneNumber: String?,
        newRoleCode: String,
        actorDeviceId: String? = null,
    ): UserAccountSummary {
        val actor = requireValidActorWithPermission(actorSessionToken, PosMawarPermission.USERS_MANAGE, actorDeviceId)
        val db = databaseController.hostDatabase
        val dao = db.managementDao()

        val targetUser = dao.getActiveUserById(targetUserId)
            ?: throw IllegalArgumentException("Akun pengguna tidak ditemukan.")
        val currentRole = dao.getRoleByCode(targetUser.roleCode)
        val targetNewRole = dao.getRoleByCode(newRoleCode.trim())
            ?: throw IllegalArgumentException("Peran tujuan '$newRoleCode' tidak ditemukan.")
        if (!targetNewRole.isActive) {
            throw IllegalArgumentException("Peran '${targetNewRole.displayName}' sedang nonaktif.")
        }

        PosMawarRbacEngine.assertCanManageTargetUser(
            actorSnapshot = actor.permissions,
            targetCurrentRole = currentRole,
            targetNewRole = targetNewRole,
        )

        // Cegah penurunan jabatan Ketua Posyandu aktif terakhir
        if (targetUser.roleCode == PosMawarRoleCatalog.ROLE_KETUA_POSYANDU &&
            targetNewRole.roleCode != PosMawarRoleCatalog.ROLE_KETUA_POSYANDU &&
            targetUser.isActive
        ) {
            val activeKetuaCount = dao.countActiveUsersByRoleCode(PosMawarRoleCatalog.ROLE_KETUA_POSYANDU)
            if (activeKetuaCount <= 1) {
                throw AuthorizationException(
                    "LAST_KETUA_PROTECTED",
                    "Tidak dapat mengubah peran Ketua Posyandu aktif terakhir agar administrasi Posyandu tetap berjalan.",
                )
            }
        }

        val cleanFullName = validateFullName(fullName)
        val now = clock()
        val roleChanged = targetUser.roleCode != targetNewRole.roleCode

        val updated = targetUser.copy(
            fullName = cleanFullName,
            nickname = nickname?.trim()?.takeIf { it.isNotEmpty() },
            phoneNumber = phoneNumber?.trim()?.takeIf { it.isNotEmpty() },
            roleCode = targetNewRole.roleCode,
            updatedAt = now,
            updatedByUserId = actor.user.userId,
            version = targetUser.version + 1L,
        )

        return db.withTransaction {
            dao.updateUser(updated)
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "users",
                    recordId = updated.userId,
                    action = if (roleChanged) DatabaseConstants.AuditAction.USER_ROLE_CHANGED else DatabaseConstants.AuditAction.UPDATE,
                    actorUserId = actor.user.userId,
                    actorDeviceId = actor.session.deviceId,
                    summary = if (roleChanged) {
                        "Peran '${updated.fullName}' diubah dari ${targetUser.roleCode} ke ${targetNewRole.displayName} (${targetNewRole.roleCode})."
                    } else {
                        "Profil akun '${updated.fullName}' (${updated.username}) diperbarui."
                    },
                    previousVersion = targetUser.version,
                    newVersion = updated.version,
                    createdAt = now,
                ),
            )
            buildSummaryForUser(updated)
        }
    }

    suspend fun setUserActiveStatus(
        actorSessionToken: String,
        targetUserId: String,
        isActive: Boolean,
        reason: String = "",
        actorDeviceId: String? = null,
    ): UserAccountSummary {
        val actor = requireValidActorWithPermission(actorSessionToken, PosMawarPermission.USERS_MANAGE, actorDeviceId)
        val db = databaseController.hostDatabase
        val dao = db.managementDao()

        val targetUser = dao.getActiveUserById(targetUserId)
            ?: throw IllegalArgumentException("Akun pengguna tidak ditemukan.")
        val targetRole = dao.getRoleByCode(targetUser.roleCode)
            ?: RoleEntity(
                roleCode = targetUser.roleCode,
                displayName = PosMawarRbacEngine.fallbackRoleDisplayName(targetUser.roleCode),
                description = "",
                isSystemRole = false,
                hierarchyLevel = PosMawarRbacEngine.fallbackRoleHierarchy(targetUser.roleCode),
                createdAt = targetUser.createdAt,
                updatedAt = targetUser.updatedAt,
            )

        PosMawarRbacEngine.assertCanManageTargetUser(
            actorSnapshot = actor.permissions,
            targetCurrentRole = targetRole,
            targetNewRole = targetRole,
        )

        if (!isActive && targetUser.userId == actor.user.userId) {
            throw AuthorizationException(
                "CANNOT_DEACTIVATE_SELF",
                "Anda tidak dapat menonaktifkan akun Anda sendiri yang sedang masuk.",
            )
        }

        if (!isActive && targetUser.roleCode == PosMawarRoleCatalog.ROLE_KETUA_POSYANDU && targetUser.isActive) {
            val activeKetuaCount = dao.countActiveUsersByRoleCode(PosMawarRoleCatalog.ROLE_KETUA_POSYANDU)
            if (activeKetuaCount <= 1) {
                throw AuthorizationException(
                    "LAST_KETUA_PROTECTED",
                    "Ketua Posyandu aktif terakhir tidak dapat dinonaktifkan.",
                )
            }
        }

        val now = clock()
        val updated = targetUser.copy(
            isActive = isActive,
            failedLoginAttempts = if (isActive) 0 else targetUser.failedLoginAttempts,
            lockedUntilAt = if (isActive) null else targetUser.lockedUntilAt,
            updatedAt = now,
            updatedByUserId = actor.user.userId,
            version = targetUser.version + 1L,
        )

        return db.withTransaction {
            dao.updateUser(updated)
            if (!isActive) {
                dao.revokeAllUserSessionsForUser(
                    userId = updated.userId,
                    revokedAt = now,
                    reason = "ACCOUNT_DEACTIVATED",
                )
            }
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "users",
                    recordId = updated.userId,
                    action = if (isActive) DatabaseConstants.AuditAction.USER_ACTIVATED else DatabaseConstants.AuditAction.USER_DEACTIVATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = actor.session.deviceId,
                    summary = if (isActive) {
                        "Akun '${updated.fullName}' diaktifkan kembali."
                    } else {
                        val suffix = reason.trim().takeIf { it.isNotEmpty() }?.let { ": $it" }.orEmpty()
                        "Akun '${updated.fullName}' dinonaktifkan dan seluruh sesi login aktif dicabut$suffix."
                    },
                    previousVersion = targetUser.version,
                    newVersion = updated.version,
                    createdAt = now,
                ),
            )
            buildSummaryForUser(updated)
        }
    }

    suspend fun resetUserPinByAuthorizedActor(
        actorSessionToken: String,
        targetUserId: String,
        newPin: String,
        actorDeviceId: String? = null,
    ): UserAccountSummary {
        val actor = requireValidActorWithPermission(actorSessionToken, PosMawarPermission.USERS_MANAGE, actorDeviceId)
        val db = databaseController.hostDatabase
        val dao = db.managementDao()

        val targetUser = dao.getActiveUserById(targetUserId)
            ?: throw IllegalArgumentException("Akun pengguna tidak ditemukan.")
        val targetRole = dao.getRoleByCode(targetUser.roleCode)
            ?: RoleEntity(
                roleCode = targetUser.roleCode,
                displayName = PosMawarRbacEngine.fallbackRoleDisplayName(targetUser.roleCode),
                description = "",
                isSystemRole = false,
                hierarchyLevel = PosMawarRbacEngine.fallbackRoleHierarchy(targetUser.roleCode),
                createdAt = targetUser.createdAt,
                updatedAt = targetUser.updatedAt,
            )

        PosMawarRbacEngine.assertCanManageTargetUser(
            actorSnapshot = actor.permissions,
            targetCurrentRole = targetRole,
            targetNewRole = targetRole,
        )

        val newPinHash = PinHasher.hashPin(newPin)
        val now = clock()
        val updated = targetUser.copy(
            pinHash = newPinHash,
            failedLoginAttempts = 0,
            lockedUntilAt = null,
            pinUpdatedAt = now,
            updatedAt = now,
            updatedByUserId = actor.user.userId,
            version = targetUser.version + 1L,
        )

        return db.withTransaction {
            dao.updateUser(updated)
            dao.revokeAllUserSessionsForUser(
                userId = updated.userId,
                revokedAt = now,
                reason = "PIN_RESET_BY_ADMIN",
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "users",
                    recordId = updated.userId,
                    action = DatabaseConstants.AuditAction.USER_PIN_RESET,
                    actorUserId = actor.user.userId,
                    actorDeviceId = actor.session.deviceId,
                    summary = "PIN akun '${updated.fullName}' direset oleh ${actor.user.fullName}; sesi lama dicabut.",
                    previousVersion = targetUser.version,
                    newVersion = updated.version,
                    createdAt = now,
                ),
            )
            buildSummaryForUser(updated)
        }
    }

    suspend fun changeOwnPin(
        sessionToken: String,
        currentPin: String,
        newPin: String,
        expectedDeviceId: String? = null,
    ): UserAccountSummary {
        val validated = when (val res = validateSessionToken(sessionToken, expectedDeviceId, touchActivity = true)) {
            is UserSessionValidationOutcome.Valid -> res
            is UserSessionValidationOutcome.Invalid -> throw AuthorizationException(res.errorCode, res.message)
        }
        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val user = validated.user

        if (!PinHasher.verifyPin(currentPin, user.pinHash)) {
            throw AuthorizationException("INVALID_CURRENT_PIN", "PIN lama tidak cocok.")
        }
        if (currentPin == newPin) {
            throw IllegalArgumentException("PIN baru harus berbeda dari PIN lama.")
        }

        val newPinHash = PinHasher.hashPin(newPin)
        val now = clock()
        val updated = user.copy(
            pinHash = newPinHash,
            failedLoginAttempts = 0,
            lockedUntilAt = null,
            pinUpdatedAt = now,
            updatedAt = now,
            updatedByUserId = user.userId,
            version = user.version + 1L,
        )

        return db.withTransaction {
            dao.updateUser(updated)
            // Cabut sesi di perangkat lain jika ada, sambil mempertahankan sesi aktif yang sedang mengubah PIN
            val otherSessions = dao.getActiveUserSessionsForUser(user.userId)
                .filter { it.sessionId != validated.session.sessionId }
            otherSessions.forEach { other ->
                dao.revokeUserSessionById(other.sessionId, now, "PIN_CHANGED_ON_OTHER_SESSION")
            }
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "users",
                    recordId = user.userId,
                    action = DatabaseConstants.AuditAction.USER_PIN_CHANGED,
                    actorUserId = user.userId,
                    actorDeviceId = validated.session.deviceId,
                    summary = "Pengguna '${user.fullName}' mengubah PIN akun sendiri.",
                    previousVersion = user.version,
                    newVersion = updated.version,
                    createdAt = now,
                ),
            )
            buildSummaryForUser(updated)
        }
    }

    /**
     * Mengganti password akun sendiri (digunakan untuk kewajiban ganti password login pertama
     * maupun penggantian password berkala Ketua Posyandu). Mendukung huruf, angka, dan simbol.
     */
    suspend fun changeOwnPassword(
        sessionToken: String,
        currentPassword: String,
        newPassword: String,
        expectedDeviceId: String? = null,
    ): UserAccountSummary {
        val validated = when (val res = validateSessionToken(sessionToken, expectedDeviceId, touchActivity = true)) {
            is UserSessionValidationOutcome.Valid -> res
            is UserSessionValidationOutcome.Invalid -> throw AuthorizationException(res.errorCode, res.message)
        }
        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val user = validated.user

        if (!PinHasher.verifyCredential(currentPassword, user.pinHash)) {
            throw AuthorizationException("INVALID_CURRENT_PASSWORD", "Password saat ini tidak cocok.")
        }
        if (currentPassword == newPassword) {
            throw IllegalArgumentException("Password baru harus berbeda dari password saat ini.")
        }
        val formatError = PinHasher.validatePasswordFormat(newPassword, allowInitialBootstrap = false)
        if (formatError != null) {
            throw IllegalArgumentException(formatError)
        }
        if (newPassword.equals(BOOTSTRAP_INITIAL_USERNAME, ignoreCase = true)) {
            throw IllegalArgumentException("Password baru tidak boleh sama dengan password awal bawaan.")
        }

        val newHash = PinHasher.hashPassword(newPassword, allowInitialBootstrap = false)
        val now = clock()
        val updated = user.copy(
            pinHash = newHash,
            failedLoginAttempts = 0,
            lockedUntilAt = null,
            pinUpdatedAt = now,
            updatedAt = now,
            updatedByUserId = user.userId,
            version = user.version + 1L,
        )

        return db.withTransaction {
            dao.updateUser(updated)
            val otherSessions = dao.getActiveUserSessionsForUser(user.userId)
                .filter { it.sessionId != validated.session.sessionId }
            otherSessions.forEach { other ->
                dao.revokeUserSessionById(other.sessionId, now, "PASSWORD_CHANGED_ON_OTHER_SESSION")
            }
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "users",
                    recordId = user.userId,
                    action = DatabaseConstants.AuditAction.USER_PIN_CHANGED,
                    actorUserId = user.userId,
                    actorDeviceId = validated.session.deviceId,
                    summary = "Pengguna '${user.fullName}' memperbarui password akun sendiri.",
                    previousVersion = user.version,
                    newVersion = updated.version,
                    createdAt = now,
                ),
            )
            buildSummaryForUser(updated).also {
                bootstrapStateStore.setMustChangePassword(user.userId, false)
            }
        }
    }

    /**
     * Mengganti username akun sendiri (Ketua Posyandu) setelah verifikasi password saat ini.
     * Menjaga sesi aktif tetap aman dan mencatat jejak audit tanpa pernah menyimpan password.
     */
    suspend fun changeOwnUsername(
        sessionToken: String,
        currentPassword: String,
        newUsername: String,
        expectedDeviceId: String? = null,
    ): UserAccountSummary {
        val validated = when (val res = validateSessionToken(sessionToken, expectedDeviceId, touchActivity = true)) {
            is UserSessionValidationOutcome.Valid -> res
            is UserSessionValidationOutcome.Invalid -> throw AuthorizationException(res.errorCode, res.message)
        }
        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val user = validated.user

        if (currentPassword.isEmpty() || !PinHasher.verifyCredential(currentPassword, user.pinHash)) {
            throw AuthorizationException("INVALID_CURRENT_PASSWORD", "Password saat ini tidak cocok.")
        }
        val normalizedUsername = normalizeAndValidateUsername(newUsername)
        if (normalizedUsername.equals(user.username, ignoreCase = true)) {
            throw IllegalArgumentException("Username baru harus berbeda dari username saat ini.")
        }
        val now = clock()
        return db.withTransaction {
            val conflict = dao.getActiveUserByUsername(normalizedUsername)
            if (conflict != null && conflict.userId != user.userId) {
                throw IllegalArgumentException("Username '$normalizedUsername' sudah digunakan akun lain.")
            }
            val updated = user.copy(
                username = normalizedUsername,
                updatedAt = now,
                updatedByUserId = user.userId,
                version = user.version + 1L,
            )
            dao.updateUser(updated)
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "users",
                    recordId = user.userId,
                    action = DatabaseConstants.AuditAction.UPDATE,
                    actorUserId = user.userId,
                    actorDeviceId = validated.session.deviceId,
                    summary = "Pengguna '${user.fullName}' mengubah username akun dari '${user.username}' menjadi '$normalizedUsername'.",
                    previousVersion = user.version,
                    newVersion = updated.version,
                    createdAt = now,
                ),
            )
            buildSummaryForUser(updated)
        }
    }

    suspend fun updateOwnProfile(
        sessionToken: String,
        fullName: String,
        nickname: String?,
        phoneNumber: String?,
        expectedDeviceId: String? = null,
    ): UserAccountSummary {
        val validated = when (val res = validateSessionToken(sessionToken, expectedDeviceId, touchActivity = true)) {
            is UserSessionValidationOutcome.Valid -> res
            is UserSessionValidationOutcome.Invalid -> throw AuthorizationException(res.errorCode, res.message)
        }
        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val user = validated.user
        val now = clock()
        val updated = user.copy(
            fullName = validateFullName(fullName),
            nickname = nickname?.trim()?.takeIf { it.isNotEmpty() },
            phoneNumber = phoneNumber?.trim()?.takeIf { it.isNotEmpty() },
            updatedAt = now,
            updatedByUserId = user.userId,
            version = user.version + 1L,
        )
        return db.withTransaction {
            dao.updateUser(updated)
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "users",
                    recordId = user.userId,
                    action = DatabaseConstants.AuditAction.UPDATE,
                    actorUserId = user.userId,
                    actorDeviceId = validated.session.deviceId,
                    summary = "Pengguna '${updated.fullName}' memperbarui profil nama tampilan & kontak.",
                    previousVersion = user.version,
                    newVersion = updated.version,
                    createdAt = now,
                ),
            )
            buildSummaryForUser(updated)
        }
    }

    suspend fun revokeSpecificUserSession(
        actorSessionToken: String,
        targetSessionId: String,
        reason: String = "Sesi dihentikan oleh pengelola",
        actorDeviceId: String? = null,
    ) {
        val actor = requireValidActorWithPermission(actorSessionToken, PosMawarPermission.USERS_MANAGE, actorDeviceId)
        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val targetSession = dao.getUserSessionById(targetSessionId)
            ?: throw IllegalArgumentException("Sesi pengguna tidak ditemukan.")
        val targetUser = dao.getActiveUserById(targetSession.userId)
        val targetRole = targetUser?.let { dao.getRoleByCode(it.roleCode) }
        if (targetUser != null && targetRole != null) {
            PosMawarRbacEngine.assertCanManageTargetUser(
                actorSnapshot = actor.permissions,
                targetCurrentRole = targetRole,
                targetNewRole = targetRole,
            )
        }

        val now = clock()
        db.withTransaction {
            dao.revokeUserSessionById(targetSessionId, now, reason)
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "user_sessions",
                    recordId = targetSessionId,
                    action = DatabaseConstants.AuditAction.USER_SESSION_REVOKED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = actor.session.deviceId,
                    summary = "Sesi milik '${targetUser?.fullName ?: targetSession.userId}' dihentikan ($reason).",
                    createdAt = now,
                ),
            )
        }
    }

    // --- MANAJEMEN PERAN & PERMISSION ---

    suspend fun createCustomRole(
        actorSessionToken: String,
        roleCodeRaw: String,
        displayName: String,
        description: String,
        permissionCodes: Set<String>,
        actorDeviceId: String? = null,
    ): RoleWithPermissionsSummary {
        val actor = requireValidActorWithPermission(actorSessionToken, PosMawarPermission.ROLES_MANAGE, actorDeviceId)
        PosMawarRbacEngine.assertCanManageRolesAndPermissions(actor.permissions)
        PosMawarRbacEngine.assertCanGrantPermissionCodes(actor.permissions, permissionCodes)

        val cleanCode = roleCodeRaw.trim().uppercase().replace(Regex("[^A-Z0-9_]"), "_")
        require(cleanCode.length in 3..40) { "Kode peran minimal 3 karakter huruf/angka/underscore." }
        val cleanDisplay = displayName.trim()
        require(cleanDisplay.length >= 2) { "Nama peran wajib diisi." }

        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val now = clock()

        return db.withTransaction {
            if (dao.getRoleByCode(cleanCode) != null) {
                throw IllegalArgumentException("Kode peran '$cleanCode' sudah terdaftar.")
            }
            val role = RoleEntity(
                roleCode = cleanCode,
                displayName = cleanDisplay,
                description = description.trim().ifEmpty { "Peran khusus PosMawar" },
                isSystemRole = false,
                hierarchyLevel = PosMawarRoleCatalog.HIERARCHY_KADER,
                isActive = true,
                isDeleted = false,
                createdAt = now,
                updatedAt = now,
                version = 1L,
            )
            dao.insertRole(role)
            val perms = permissionCodes.mapNotNull { code ->
                val meta = PosMawarPermission.fromCode(code) ?: return@mapNotNull null
                PermissionEntity(
                    permissionId = IdGenerator.newPermanentId("prm"),
                    permissionCode = meta.code,
                    roleCode = role.roleCode,
                    description = meta.label,
                    isAllowed = true,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = actor.user.userId,
                    updatedByUserId = actor.user.userId,
                )
            }
            if (perms.isNotEmpty()) {
                dao.insertPermissions(perms)
            }
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "roles",
                    recordId = role.roleCode,
                    action = DatabaseConstants.AuditAction.ROLE_CREATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = actor.session.deviceId,
                    summary = "Peran khusus baru '${role.displayName}' (${role.roleCode}) dibuat dengan ${perms.size} hak akses.",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
            RoleWithPermissionsSummary(
                role = role,
                permissionCodes = perms.map { it.permissionCode }.toSet(),
                assignedUserCount = 0,
            )
        }
    }

    suspend fun updateRolePermissions(
        actorSessionToken: String,
        roleCode: String,
        permissionCodes: Set<String>,
        newDisplayName: String? = null,
        newDescription: String? = null,
        actorDeviceId: String? = null,
    ): RoleWithPermissionsSummary {
        val actor = requireValidActorWithPermission(actorSessionToken, PosMawarPermission.ROLES_MANAGE, actorDeviceId)
        PosMawarRbacEngine.assertCanManageRolesAndPermissions(actor.permissions)
        PosMawarRbacEngine.assertCanGrantPermissionCodes(actor.permissions, permissionCodes)

        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val role = dao.getRoleByCode(roleCode.trim())
            ?: throw IllegalArgumentException("Peran '$roleCode' tidak ditemukan.")

        if (role.roleCode == PosMawarRoleCatalog.ROLE_KETUA_POSYANDU &&
            (!permissionCodes.contains(PosMawarPermission.ROLES_MANAGE.code) ||
                !permissionCodes.contains(PosMawarPermission.USERS_MANAGE.code))
        ) {
            throw AuthorizationException(
                "KETUA_CORE_PERMS_REQUIRED",
                "Peran Ketua Posyandu wajib tetap memegang izin users.manage dan roles.manage.",
            )
        }

        val now = clock()
        val updatedRole = role.copy(
            displayName = newDisplayName?.trim()?.takeIf { it.length >= 2 } ?: role.displayName,
            description = newDescription?.trim()?.takeIf { it.isNotEmpty() } ?: role.description,
            updatedAt = now,
            version = role.version + 1L,
        )

        return db.withTransaction {
            dao.updateRole(updatedRole)
            dao.deleteAllPermissionsForRole(updatedRole.roleCode)
            val newPerms = permissionCodes.mapNotNull { code ->
                val meta = PosMawarPermission.fromCode(code) ?: return@mapNotNull null
                PermissionEntity(
                    permissionId = IdGenerator.newPermanentId("prm"),
                    permissionCode = meta.code,
                    roleCode = updatedRole.roleCode,
                    description = meta.label,
                    isAllowed = true,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = actor.user.userId,
                    updatedByUserId = actor.user.userId,
                    version = 1L,
                )
            }
            if (newPerms.isNotEmpty()) {
                dao.insertPermissions(newPerms)
            }
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "permissions",
                    recordId = updatedRole.roleCode,
                    action = DatabaseConstants.AuditAction.ROLE_UPDATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = actor.session.deviceId,
                    summary = "Pemetaan hak akses peran '${updatedRole.displayName}' diperbarui (${newPerms.size} izin aktif).",
                    previousVersion = role.version,
                    newVersion = updatedRole.version,
                    createdAt = now,
                ),
            )
            RoleWithPermissionsSummary(
                role = updatedRole,
                permissionCodes = newPerms.map { it.permissionCode }.toSet(),
                assignedUserCount = dao.countUsersByRoleCode(updatedRole.roleCode),
            )
        }
    }

    suspend fun deleteCustomRole(
        actorSessionToken: String,
        roleCode: String,
        actorDeviceId: String? = null,
    ) {
        val actor = requireValidActorWithPermission(actorSessionToken, PosMawarPermission.ROLES_MANAGE, actorDeviceId)
        PosMawarRbacEngine.assertCanManageRolesAndPermissions(actor.permissions)

        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val role = dao.getRoleByCode(roleCode.trim())
            ?: throw IllegalArgumentException("Peran '$roleCode' tidak ditemukan.")

        if (role.isSystemRole) {
            throw AuthorizationException(
                "CANNOT_DELETE_SYSTEM_ROLE",
                "Peran sistem bawaan '${role.displayName}' tidak boleh dihapus.",
            )
        }

        val inUseCount = dao.countUsersByRoleCode(role.roleCode)
        if (inUseCount > 0) {
            throw AuthorizationException(
                "ROLE_IN_USE",
                "Peran '${role.displayName}' tidak dapat dihapus karena masih digunakan oleh $inUseCount akun pengguna.",
            )
        }

        val now = clock()
        val deletedRole = role.copy(
            isActive = false,
            isDeleted = true,
            updatedAt = now,
            version = role.version + 1L,
        )
        db.withTransaction {
            dao.updateRole(deletedRole)
            dao.deleteAllPermissionsForRole(role.roleCode)
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "roles",
                    recordId = role.roleCode,
                    action = DatabaseConstants.AuditAction.ROLE_DELETED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = actor.session.deviceId,
                    summary = "Peran khusus '${role.displayName}' (${role.roleCode}) dihapus karena sudah tidak dipakai.",
                    previousVersion = role.version,
                    newVersion = deletedRole.version,
                    createdAt = now,
                ),
            )
        }
    }

    /**
     * Mengatur permission khusus per-pengguna (`ALLOW`, `DENY`, atau `null` untuk hapus override dan kembali ke bawaan peran).
     */
    suspend fun setUserPermissionOverride(
        actorSessionToken: String,
        targetUserId: String,
        permissionCode: String,
        effect: String?,
        reason: String? = null,
        actorDeviceId: String? = null,
    ): UserAccountSummary {
        val actor = requireValidActorWithPermission(actorSessionToken, PosMawarPermission.ROLES_MANAGE, actorDeviceId)
        PosMawarRbacEngine.assertCanManageRolesAndPermissions(actor.permissions)

        val meta = PosMawarPermission.fromCode(permissionCode)
            ?: throw AuthorizationException("UNKNOWN_PERMISSION", "Kode hak akses '$permissionCode' tidak dikenali.")

        if (effect == PosMawarRbacEngine.EFFECT_ALLOW) {
            PosMawarRbacEngine.assertCanGrantPermissionCodes(actor.permissions, setOf(meta.code))
        } else if (effect != null && effect != PosMawarRbacEngine.EFFECT_DENY) {
            throw IllegalArgumentException("Efek override harus ALLOW, DENY, atau null.")
        }

        val db = databaseController.hostDatabase
        val dao = db.managementDao()
        val targetUser = dao.getActiveUserById(targetUserId)
            ?: throw IllegalArgumentException("Akun pengguna tidak ditemukan.")
        val targetRole = dao.getRoleByCode(targetUser.roleCode)
        if (targetUser.roleCode == PosMawarRoleCatalog.ROLE_KETUA_POSYANDU &&
            effect == PosMawarRbacEngine.EFFECT_DENY &&
            (meta == PosMawarPermission.ROLES_MANAGE || meta == PosMawarPermission.USERS_MANAGE)
        ) {
            throw AuthorizationException(
                "KETUA_CORE_PERMS_REQUIRED",
                "Hak pengelolaan utama pada akun Ketua Posyandu tidak boleh dicabut.",
            )
        }

        if (actor.permissions.roleCode != PosMawarRoleCatalog.ROLE_KETUA_POSYANDU &&
            (targetRole?.hierarchyLevel ?: 0) >= actor.permissions.hierarchyLevel
        ) {
            throw AuthorizationException(
                "PRIVILEGE_ESCALATION_BLOCKED",
                "Tidak berwenang mengubah izin akun setara atau lebih tinggi.",
            )
        }

        val now = clock()
        return db.withTransaction {
            if (effect == null) {
                dao.deleteUserPermissionOverride(targetUser.userId, meta.code)
            } else {
                dao.upsertUserPermission(
                    UserPermissionEntity(
                        userPermissionId = IdGenerator.newPermanentId("upr"),
                        userId = targetUser.userId,
                        permissionCode = meta.code,
                        effect = effect,
                        reason = reason?.trim()?.takeIf { it.isNotEmpty() },
                        grantedByUserId = actor.user.userId,
                        isActive = true,
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            }
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "user_permissions",
                    recordId = "${targetUser.userId}:${meta.code}",
                    action = DatabaseConstants.AuditAction.PERMISSION_CHANGED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = actor.session.deviceId,
                    summary = if (effect == null) {
                        "Hak akses khusus '${meta.code}' milik '${targetUser.fullName}' dikembalikan ke standar peran."
                    } else {
                        "Hak akses khusus '${meta.code}' milik '${targetUser.fullName}' disetel ke $effect."
                    },
                    createdAt = now,
                ),
            )
            buildSummaryForUser(targetUser)
        }
    }

    suspend fun requireValidActorWithPermission(
        sessionToken: String?,
        requiredPermission: PosMawarPermission,
        expectedDeviceId: String? = null,
    ): UserSessionValidationOutcome.Valid {
        val validated = when (val res = validateSessionToken(sessionToken, expectedDeviceId, touchActivity = true)) {
            is UserSessionValidationOutcome.Valid -> res
            is UserSessionValidationOutcome.Invalid -> {
                logUnauthorizedAccessAttempt(
                    actorUserId = null,
                    actorDeviceId = expectedDeviceId,
                    actionTarget = requiredPermission.code,
                    reason = res.message,
                )
                throw AuthorizationException(res.errorCode, res.message)
            }
        }
        if (!validated.permissions.hasPermission(requiredPermission)) {
            logUnauthorizedAccessAttempt(
                actorUserId = validated.user.userId,
                actorDeviceId = expectedDeviceId ?: validated.session.deviceId,
                actionTarget = requiredPermission.code,
                reason = "Pengguna '${validated.user.fullName}' (${validated.user.roleCode}) tidak memiliki izin '${requiredPermission.code}'.",
            )
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akses ditolak: akun Anda (${validated.permissions.roleDisplayName}) tidak memiliki izin '${requiredPermission.label}'.",
            )
        }
        return validated
    }

    suspend fun requireValidActorWithAnyPermission(
        sessionToken: String?,
        requiredPermissions: Collection<PosMawarPermission>,
        expectedDeviceId: String? = null,
    ): UserSessionValidationOutcome.Valid {
        require(requiredPermissions.isNotEmpty()) { "Daftar permission tidak boleh kosong." }
        val validated = when (val res = validateSessionToken(sessionToken, expectedDeviceId, touchActivity = true)) {
            is UserSessionValidationOutcome.Valid -> res
            is UserSessionValidationOutcome.Invalid -> {
                logUnauthorizedAccessAttempt(
                    actorUserId = null,
                    actorDeviceId = expectedDeviceId,
                    actionTarget = requiredPermissions.joinToString(",") { it.code },
                    reason = res.message,
                )
                throw AuthorizationException(res.errorCode, res.message)
            }
        }
        if (requiredPermissions.none { validated.permissions.hasPermission(it) }) {
            val codes = requiredPermissions.joinToString(", ") { it.code }
            logUnauthorizedAccessAttempt(
                actorUserId = validated.user.userId,
                actorDeviceId = expectedDeviceId ?: validated.session.deviceId,
                actionTarget = codes,
                reason = "Pengguna '${validated.user.fullName}' (${validated.user.roleCode}) tidak memiliki salah satu izin: $codes.",
            )
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akses ditolak: akun Anda (${validated.permissions.roleDisplayName}) tidak memiliki hak akses yang diperlukan.",
            )
        }
        return validated
    }

    suspend fun requireValidActorWithAllPermissions(
        sessionToken: String?,
        requiredPermissions: Collection<PosMawarPermission>,
        expectedDeviceId: String? = null,
    ): UserSessionValidationOutcome.Valid {
        require(requiredPermissions.isNotEmpty()) { "Daftar permission tidak boleh kosong." }
        val validated = when (val res = validateSessionToken(sessionToken, expectedDeviceId, touchActivity = true)) {
            is UserSessionValidationOutcome.Valid -> res
            is UserSessionValidationOutcome.Invalid -> {
                logUnauthorizedAccessAttempt(
                    actorUserId = null,
                    actorDeviceId = expectedDeviceId,
                    actionTarget = requiredPermissions.joinToString(",") { it.code },
                    reason = res.message,
                )
                throw AuthorizationException(res.errorCode, res.message)
            }
        }
        val missing = requiredPermissions.filterNot { validated.permissions.hasPermission(it) }
        if (missing.isNotEmpty()) {
            val missingCodes = missing.joinToString(", ") { it.code }
            logUnauthorizedAccessAttempt(
                actorUserId = validated.user.userId,
                actorDeviceId = expectedDeviceId ?: validated.session.deviceId,
                actionTarget = missingCodes,
                reason = "Pengguna '${validated.user.fullName}' (${validated.user.roleCode}) kekurangan izin wajib: $missingCodes.",
            )
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akses ditolak: akun Anda (${validated.permissions.roleDisplayName}) tidak memiliki seluruh izin yang diperlukan (${missing.joinToString(", ") { it.label }}).",
            )
        }
        return validated
    }

    suspend fun resolvePermissionsForUser(user: UserEntity): EffectivePermissionSnapshot {
        val dao = databaseController.hostDatabase.managementDao()
        val role = dao.getRoleByCode(user.roleCode)
        val rolePerms = dao.getAllPermissionsForRole(user.roleCode)
        val overrides = dao.getActiveUserPermissionOverrides(user.userId)
        return PosMawarRbacEngine.resolveEffectivePermissions(
            user = user,
            role = role,
            rolePermissionRows = rolePerms,
            userOverrides = overrides,
        )
    }

    suspend fun logUnauthorizedAccessAttempt(
        actorUserId: String?,
        actorDeviceId: String?,
        actionTarget: String,
        reason: String,
    ) {
        recordAuthAudit(
            tableName = "auth_access_control",
            recordId = actionTarget,
            action = DatabaseConstants.AuditAction.UNAUTHORIZED_ACCESS_DENIED,
            actorUserId = actorUserId,
            actorDeviceId = actorDeviceId,
            summary = "Akses tidak sah ditolak [$actionTarget]: $reason",
            createdAt = clock(),
        )
    }

    private suspend fun buildSummaryForUser(user: UserEntity): UserAccountSummary {
        val dao = databaseController.hostDatabase.managementDao()
        val role = dao.getRoleByCode(user.roleCode)
        val rolePerms = dao.getAllPermissionsForRole(user.roleCode)
        val overrides = dao.getActiveUserPermissionOverrides(user.userId)
        val snapshot = PosMawarRbacEngine.resolveEffectivePermissions(
            user = user,
            role = role,
            rolePermissionRows = rolePerms,
            userOverrides = overrides,
        )
        val activeSessions = dao.getActiveUserSessionsForUser(user.userId).size
        return UserAccountSummary(
            user = user,
            roleDisplayName = snapshot.roleDisplayName,
            hierarchyLevel = snapshot.hierarchyLevel,
            effectivePermissions = snapshot.effectivePermissions,
            activeSessionCount = activeSessions,
            userOverrides = overrides,
        )
    }

    private suspend fun ensureHostDeviceRecord(
        db: com.example.data.local.host.PosMawarHostDatabase,
        hostDeviceId: String,
        now: Long,
    ) {
        val dao = db.managementDao()
        if (dao.getDeviceById(hostDeviceId) == null) {
            dao.insertDevice(
                DeviceEntity(
                    deviceId = hostDeviceId,
                    deviceIdentifier = hostDeviceId,
                    deviceName = "Perangkat Host PosMawar",
                    deviceMode = "HOST",
                    assignedUserId = null,
                    lastKnownIp = "127.0.0.1",
                    isTrusted = true,
                    lastSeenAt = now,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }
    }

    private suspend fun recordFailedIpAttempt(ipKey: String, now: Long) {
        loginThrottleMutex.withLock {
            val list = failedAttemptsByIp.getOrPut(ipKey) { mutableListOf() }
            list.removeAll { now - it > lockoutDurationMs }
            list.add(now)
        }
    }

    private suspend fun recordAuthAudit(
        tableName: String,
        recordId: String,
        action: String,
        actorUserId: String?,
        actorDeviceId: String?,
        summary: String,
        createdAt: Long,
    ) {
        runCatching {
            databaseController.hostDatabase.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = tableName,
                    recordId = recordId,
                    action = action,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = summary,
                    createdAt = createdAt,
                ),
            )
        }
    }

    private fun normalizeAndValidateUsername(raw: String): String {
        val clean = raw.trim().lowercase()
        require(clean.length in 3..32) {
            "Username wajib 3–32 karakter (contoh: kader_sari atau ketua_rw04)."
        }
        require(clean.all { it.isLetterOrDigit() || it == '_' || it == '.' || it == '-' }) {
            "Username hanya boleh berisi huruf, angka, titik, garis bawah, atau tanda hubung."
        }
        // Tolak format 16 digit agar NIK tidak pernah dijadikan username/kredensial
        require(!(clean.length == 16 && clean.all { it.isDigit() })) {
            "NIK tidak diperbolehkan menjadi username atau kredensial login. Gunakan nama panggilan/kode kader."
        }
        return clean
    }

    private fun validateFullName(raw: String): String {
        val clean = raw.trim()
        require(clean.length >= 2) { "Nama lengkap pengguna minimal 2 karakter." }
        return clean
    }

    companion object {
        const val HEADER_USER_SESSION_TOKEN = "X-User-Session-Token"
        const val AUTH_CHANNEL_HOST_LOCAL = "HOST_LOCAL"
        const val AUTH_CHANNEL_CLIENT_HTTPS = "CLIENT_HTTPS"

        const val DEFAULT_MAX_FAILED_ATTEMPTS = 5
        const val DEFAULT_LOCKOUT_DURATION_MS = 60_000L
        const val DEFAULT_IDLE_TIMEOUT_MS = 15 * 60_000L
        const val MIN_IDLE_TIMEOUT_MS = 30_000L
        const val MAX_IDLE_TIMEOUT_MS = 8 * 60 * 60_000L
        const val DEFAULT_SESSION_TTL_MS = 12 * 60 * 60_000L
        const val BOOTSTRAP_INITIAL_USERNAME = "admin"
    }
}
