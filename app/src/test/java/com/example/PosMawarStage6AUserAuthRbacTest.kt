package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.AuthorizationException
import com.example.core.auth.ClientUserAuthRepository
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PinHasher
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRbacEngine
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.RemoteCallOutcome
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.auth.UserSessionValidationOutcome
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.hostserver.LocalNetworkStateProvider
import com.example.core.hostserver.NetworkConnectivityState
import com.example.core.pairing.ClientPairingRepository
import com.example.core.pairing.ClientPairingStepOutcome
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.HostPairingVaultStore
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.repository.BackupRestoreRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage6AUserAuthRbacTest {

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var identityStore: HostIdentityStore
    private lateinit var tlsFile: File
    private lateinit var hostVaultFile: File
    private lateinit var sharedHostTlsMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var sharedHostVaultMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var currentTimeMs: AtomicLong
    private lateinit var networkProvider: Stage6ATestNetworkProvider

    private val serversToClean = mutableListOf<LocalHostServerManager>()
    private val clientDbsToClean = mutableListOf<Pair<PosMawarClientDatabase, String>>()
    private val tempFilesToClean = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("posmawar_host_server_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        hostDbName = "test_stage6a_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage6a_tls_${UUID.randomUUID()}.json")
        hostVaultFile = File(context.noBackupFilesDir, "stage6a_hv_${UUID.randomUUID()}.json")
        tempFilesToClean += tlsFile
        tempFilesToClean += hostVaultFile

        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage6a_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage6a_hv_${UUID.randomUUID()}")
        currentTimeMs = AtomicLong(1_770_000_000_000L)

        networkProvider = Stage6ATestNetworkProvider(
            NetworkConnectivityState(
                wifiConnected = true,
                hotspotActive = false,
                localIpAddress = "127.0.0.1",
                availableLocalIpv4s = listOf("127.0.0.1"),
                activeInterfaceName = "wlan0",
            ),
        )
    }

    @After
    fun tearDown() {
        runBlocking {
            serversToClean.forEach { manager ->
                runCatching { manager.stop(explicitUserAction = false) }
                runCatching { manager.shutdownObserver() }
            }
        }
        serversToClean.clear()
        clientDbsToClean.forEach { (cdb, dbName) ->
            runCatching { cdb.close() }
            runCatching { context.deleteDatabase(dbName) }
        }
        clientDbsToClean.clear()
        runCatching { dbManager.closeHostDatabase() }
        runCatching { dbManager.clientDatabase.close() }
        runCatching { context.deleteDatabase(hostDbName) }
        tempFilesToClean.forEach { it.delete() }
        tempFilesToClean.clear()
    }

    @Test
    fun `01 host initial Ketua Posyandu setup and 6 system roles seeded cleanly`(): Unit = runBlocking {
        val manager = buildUserAuthManager()
        assertTrue("Host baru harus membutuhkan setup Ketua awal", manager.needsInitialKetuaSetup())

        val roles = manager.getRolesWithPermissions()
        assertEquals(6, roles.size)
        val roleCodes = roles.map { it.role.roleCode }.toSet()
        assertEquals(
            setOf(
                PosMawarRoleCatalog.ROLE_KETUA_POSYANDU,
                PosMawarRoleCatalog.ROLE_ADMIN,
                PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
                PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
                PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN,
                PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            ),
            roleCodes,
        )

        val ketua = manager.bootstrapInitialKetua(
            username = "ketua_rw04",
            fullName = "Ibu Ketua Mawar",
            pin = "739152",
            nickname = "Bu Ketua",
            phoneNumber = "081234567890",
        )
        assertFalse(manager.needsInitialKetuaSetup())
        assertEquals(PosMawarRoleCatalog.ROLE_KETUA_POSYANDU, ketua.user.roleCode)
        assertTrue(ketua.effectivePermissions.contains(PosMawarPermission.ROLES_MANAGE.code))
        assertTrue(ketua.effectivePermissions.contains(PosMawarPermission.BACKUP_RESTORE.code))

        // Pemanggilan bootstrap kedua wajib ditolak
        try {
            manager.bootstrapInitialKetua("ketua_palsu", "Palsu", "123456")
            fail("Bootstrap kedua harus ditolak")
        } catch (expected: AuthorizationException) {
            assertEquals("BOOTSTRAP_ALREADY_COMPLETED", expected.code)
        }
    }

    @Test
    fun `02 salted PBKDF2 PIN hashing produces distinct hashes and stores zero plaintext PIN`(): Unit = runBlocking {
        val manager = buildUserAuthManager()
        val samePin = "648291"
        val ketua = manager.bootstrapInitialKetua("ketua_rw04", "Ketua Mawar", samePin)
        val ketuaLogin = manager.loginUser("ketua_rw04", samePin, identityStore.getOrCreateHostId(), UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL)
            as UserLoginOutcome.Success

        val kader = manager.createUser(
            actorSessionToken = ketuaLogin.sessionToken,
            username = "kader_a",
            fullName = "Kader A",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
            initialPin = samePin,
        )

        val hash1 = ketua.user.pinHash!!
        val hash2 = kader.user.pinHash!!
        assertTrue(hash1.startsWith("pbkdf2_sha256\$120000\$"))
        assertTrue(hash2.startsWith("pbkdf2_sha256\$120000\$"))
        assertNotEquals("Dua akun dengan PIN sama harus memiliki salt & hash berbeda", hash1, hash2)
        assertFalse(hash1.contains(samePin))
        assertFalse(hash2.contains(samePin))
        assertTrue(PinHasher.verifyPin(samePin, hash1))
        assertFalse(PinHasher.verifyPin("111111", hash1))

        val logs = dbManager.hostDatabase.syncSecurityDao().getUserSecurityAuditLogs(100)
        assertTrue(logs.none { it.summary.contains(samePin) })
    }

    @Test
    fun `03 rate limit locks account after 5 failed PIN attempts and resets after unlock`(): Unit = runBlocking {
        val manager = buildUserAuthManager()
        manager.bootstrapInitialKetua("ketua_rw04", "Ketua Mawar", "654321")

        repeat(4) { attempt ->
            val failed = manager.loginUser(
                username = "ketua_rw04",
                pin = "00000$attempt",
                deviceId = identityStore.getOrCreateHostId(),
                authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            ) as UserLoginOutcome.Failed
            assertEquals("INVALID_CREDENTIALS", failed.errorCode)
            assertEquals(401, failed.httpStatusCode)
        }

        val fifth = manager.loginUser(
            username = "ketua_rw04",
            pin = "000009",
            deviceId = identityStore.getOrCreateHostId(),
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Failed
        assertEquals("ACCOUNT_LOCKED", fifth.errorCode)
        assertEquals(429, fifth.httpStatusCode)
        assertNotNull(fifth.lockedUntilEpochMs)

        // PIN benar sekalipun tetap tertolak selama masa jeda kunci sementara
        val blockedEvenValid = manager.loginUser(
            username = "ketua_rw04",
            pin = "654321",
            deviceId = identityStore.getOrCreateHostId(),
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Failed
        assertEquals("ACCOUNT_LOCKED", blockedEvenValid.errorCode)

        // Majukan waktu melewati masa kunci
        currentTimeMs.addAndGet(UserAuthAccountManager.DEFAULT_LOCKOUT_DURATION_MS + 1_000L)
        val successAfterCooldown = manager.loginUser(
            username = "ketua_rw04",
            pin = "654321",
            deviceId = identityStore.getOrCreateHostId(),
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        )
        assertTrue(successAfterCooldown is UserLoginOutcome.Success)
    }

    @Test
    fun `04 and 05 NIK never accepted as username or credential and Client HTTPS login binds session to device`(): Unit = runBlocking {
        val manager = buildUserAuthManager()
        val ketua = manager.bootstrapInitialKetua("ketua_rw04", "Ketua Mawar", "246810")
        val ketuaLogin = manager.loginUser("ketua_rw04", "246810", identityStore.getOrCreateHostId(), UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL)
            as UserLoginOutcome.Success

        // NIK 16 digit sebagai username ditolak
        try {
            manager.createUser(
                actorSessionToken = ketuaLogin.sessionToken,
                username = "3374015505940001",
                fullName = "Salah Username NIK",
                nickname = null,
                phoneNumber = null,
                roleCode = PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
                initialPin = "123456",
            )
            fail("NIK 16 digit tidak boleh diterima sebagai username")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message?.contains("NIK", ignoreCase = true) == true)
        }

        // Buat kader valid & jalankan Host HTTPS + Client pairing
        manager.createUser(
            actorSessionToken = ketuaLogin.sessionToken,
            username = "kader_timbang",
            fullName = "Siti Kader Timbang",
            nickname = "Siti",
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
            initialPin = "192837",
        )

        val (serverMgr, pairingMgr) = buildHostStack(manager)
        val port = findFreePort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val (clientRepo, clientAuthRepo) = buildClientPair(serverMgr, pairingMgr, port, "HP Meja Timbang")
        val loginOutcome = clientAuthRepo.login("kader_timbang", "192837") as RemoteCallOutcome.Success
        assertEquals("kader_timbang", loginOutcome.data.username)
        assertEquals(PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, loginOutcome.data.roleCode)
        assertTrue(loginOutcome.data.effectivePermissions.contains(PosMawarPermission.SERVICES_CREATE.code))
        assertFalse(loginOutcome.data.effectivePermissions.contains(PosMawarPermission.USERS_MANAGE.code))

        val pairedClientId = clientRepo.reloadFromStorage().clientDeviceId!!
        assertEquals(pairedClientId, loginOutcome.data.boundDeviceId)
        val sessions = dbManager.hostDatabase.managementDao().getActiveUserSessionsForDevice(pairedClientId)
        assertEquals(1, sessions.size)
        assertNotEquals("Raw token tidak boleh tersimpan plaintext di DB", loginOutcome.data.sessionToken, sessions.first().sessionTokenHash)
    }

    @Test
    fun `06 default-deny RBAC rejects unauthorized Kader HTTP call with 403 and logs audit denial`(): Unit = runBlocking {
        val manager = buildUserAuthManager()
        manager.bootstrapInitialKetua("ketua_rw04", "Ketua Mawar", "246810")
        val ketuaLogin = manager.loginUser("ketua_rw04", "246810", identityStore.getOrCreateHostId(), UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL)
            as UserLoginOutcome.Success
        manager.createUser(
            actorSessionToken = ketuaLogin.sessionToken,
            username = "kader_ukur",
            fullName = "Kader Ukur",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
            initialPin = "567890",
        )

        val (serverMgr, pairingMgr) = buildHostStack(manager)
        val port = findFreePort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val (_, clientAuthRepo) = buildClientPair(serverMgr, pairingMgr, port, "HP Pengukuran")
        assertTrue(clientAuthRepo.login("kader_ukur", "567890") is RemoteCallOutcome.Success)

        // KADER_PENGUKURAN tidak punya users.view, roles.manage, maupun audit.view -> HTTP 403
        val usersRes = clientAuthRepo.fetchUsers() as RemoteCallOutcome.Error
        assertEquals(403, usersRes.httpStatusCode)
        assertEquals("PERMISSION_DENIED", usersRes.errorCode)

        val rolesRes = clientAuthRepo.fetchRoles() as RemoteCallOutcome.Error
        assertEquals(403, rolesRes.httpStatusCode)

        val auditRes = clientAuthRepo.fetchUserAuditLogs() as RemoteCallOutcome.Error
        assertEquals(403, auditRes.httpStatusCode)

        val deniedLogs = dbManager.hostDatabase.syncSecurityDao().getUserSecurityAuditLogs(50)
            .filter { it.action == DatabaseConstants.AuditAction.UNAUTHORIZED_ACCESS_DENIED }
        assertTrue("Upaya akses tidak sah harus tercatat di audit_logs", deniedLogs.size >= 3)
    }

    @Test
    fun `07 and 08 user overrides DENY beats ALLOW and Admin cannot escalate or touch Ketua`(): Unit = runBlocking {
        val manager = buildUserAuthManager()
        val ketua = manager.bootstrapInitialKetua("ketua_rw04", "Ketua Mawar", "112233")
        val ketuaLogin = manager.loginUser("ketua_rw04", "112233", identityStore.getOrCreateHostId(), UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL)
            as UserLoginOutcome.Success

        val admin = manager.createUser(
            actorSessionToken = ketuaLogin.sessionToken,
            username = "admin_rw04",
            fullName = "Admin Posyandu",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_ADMIN,
            initialPin = "223344",
        )
        val kader = manager.createUser(
            actorSessionToken = ketuaLogin.sessionToken,
            username = "kader_layanan",
            fullName = "Kader Layanan",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            initialPin = "334455",
        )

        // Override ALLOW untuk Kader Layanan agar bisa export, dan override DENY untuk mencabut services.create bawaan
        manager.setUserPermissionOverride(
            actorSessionToken = ketuaLogin.sessionToken,
            targetUserId = kader.user.userId,
            permissionCode = PosMawarPermission.DATA_EXPORT.code,
            effect = PosMawarRbacEngine.EFFECT_ALLOW,
        )
        val updatedKader = manager.setUserPermissionOverride(
            actorSessionToken = ketuaLogin.sessionToken,
            targetUserId = kader.user.userId,
            permissionCode = PosMawarPermission.SERVICES_CREATE.code,
            effect = PosMawarRbacEngine.EFFECT_DENY,
        )
        assertTrue(updatedKader.effectivePermissions.contains(PosMawarPermission.DATA_EXPORT.code))
        assertFalse(updatedKader.effectivePermissions.contains(PosMawarPermission.SERVICES_CREATE.code))

        // Login sebagai Admin -> wajib diblokir jika mencoba ubah Ketua, buat Admin/Ketua, atau beri roles.manage/backup.restore
        val adminLogin = manager.loginUser("admin_rw04", "223344", identityStore.getOrCreateHostId(), UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL)
            as UserLoginOutcome.Success

        try {
            manager.resetUserPinByAuthorizedActor(adminLogin.sessionToken, ketua.user.userId, "999999")
            fail("Admin tidak boleh mereset PIN Ketua Posyandu")
        } catch (expected: AuthorizationException) {
            assertEquals("PRIVILEGE_ESCALATION_BLOCKED", expected.code)
        }

        try {
            manager.setUserActiveStatus(adminLogin.sessionToken, ketua.user.userId, false)
            fail("Admin tidak boleh menonaktifkan Ketua Posyandu")
        } catch (expected: AuthorizationException) {
            assertEquals("PRIVILEGE_ESCALATION_BLOCKED", expected.code)
        }

        try {
            manager.createUser(
                actorSessionToken = adminLogin.sessionToken,
                username = "admin_ilegal",
                fullName = "Admin Ilegal",
                nickname = null,
                phoneNumber = null,
                roleCode = PosMawarRoleCatalog.ROLE_ADMIN,
                initialPin = "556677",
            )
            fail("Admin tidak boleh membuat akun setara Admin")
        } catch (expected: AuthorizationException) {
            assertEquals("PRIVILEGE_ESCALATION_BLOCKED", expected.code)
        }

        try {
            manager.createCustomRole(
                actorSessionToken = adminLogin.sessionToken,
                roleCodeRaw = "PERAN_SUPER",
                displayName = "Super",
                description = "",
                permissionCodes = setOf(PosMawarPermission.BACKUP_RESTORE.code),
            )
            fail("Admin tidak memiliki roles.manage sehingga tidak boleh membuat peran")
        } catch (expected: AuthorizationException) {
            assertEquals("PERMISSION_DENIED", expected.code)
        }
    }

    @Test
    fun `09 and 10 permission updates apply immediately without re-login and role deletion rules enforced`(): Unit = runBlocking {
        val manager = buildUserAuthManager()
        manager.bootstrapInitialKetua("ketua_rw04", "Ketua Mawar", "112233")
        val ketuaLogin = manager.loginUser("ketua_rw04", "112233", identityStore.getOrCreateHostId(), UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL)
            as UserLoginOutcome.Success

        val customRole = manager.createCustomRole(
            actorSessionToken = ketuaLogin.sessionToken,
            roleCodeRaw = "KADER_GIZI",
            displayName = "Kader Gizi Khusus",
            description = "Fokus pendataan dan audit ringan",
            permissionCodes = setOf(
                PosMawarPermission.PARTICIPANTS_VIEW.code,
                PosMawarPermission.USERS_VIEW.code,
            ),
        )
        val userGizi = manager.createUser(
            actorSessionToken = ketuaLogin.sessionToken,
            username = "ibu_gizi",
            fullName = "Ibu Gizi",
            nickname = null,
            phoneNumber = null,
            roleCode = customRole.role.roleCode,
            initialPin = "778899",
        )

        val (serverMgr, pairingMgr) = buildHostStack(manager)
        val port = findFreePort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)
        val (_, clientAuthRepo) = buildClientPair(serverMgr, pairingMgr, port, "HP Meja Gizi")

        assertTrue(clientAuthRepo.login("ibu_gizi", "778899") is RemoteCallOutcome.Success)
        // Awalnya boleh /users karena role punya USERS_VIEW
        assertTrue(clientAuthRepo.fetchUsers() is RemoteCallOutcome.Success)

        // Ketua mencabut USERS_VIEW dari peran KADER_GIZI di Host -> langsung berdampak pada call Client berikutnya tanpa re-login!
        manager.updateRolePermissions(
            actorSessionToken = ketuaLogin.sessionToken,
            roleCode = "KADER_GIZI",
            permissionCodes = setOf(PosMawarPermission.PARTICIPANTS_VIEW.code),
        )
        val immediatelyDenied = clientAuthRepo.fetchUsers() as RemoteCallOutcome.Error
        assertEquals(403, immediatelyDenied.httpStatusCode)

        val refreshedMe = clientAuthRepo.refreshSessionFromHost() as RemoteCallOutcome.Success
        assertFalse(refreshedMe.data.effectivePermissions.contains(PosMawarPermission.USERS_VIEW.code))

        // Peran sistem & peran yang masih dipakai tidak boleh dihapus
        try {
            manager.deleteCustomRole(ketuaLogin.sessionToken, PosMawarRoleCatalog.ROLE_ADMIN)
            fail("Peran sistem tidak boleh dihapus")
        } catch (expected: AuthorizationException) {
            assertEquals("CANNOT_DELETE_SYSTEM_ROLE", expected.code)
        }
        try {
            manager.deleteCustomRole(ketuaLogin.sessionToken, "KADER_GIZI")
            fail("Peran yang masih dipakai akun tidak boleh dihapus")
        } catch (expected: AuthorizationException) {
            assertEquals("ROLE_IN_USE", expected.code)
        }

        // Pindahkan akun ke peran lain lalu hapus peran khusus yang sudah kosong
        manager.updateUserIdentityAndRole(
            actorSessionToken = ketuaLogin.sessionToken,
            targetUserId = userGizi.user.userId,
            fullName = userGizi.user.fullName,
            nickname = null,
            phoneNumber = null,
            newRoleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
        )
        manager.deleteCustomRole(ketuaLogin.sessionToken, "KADER_GIZI")
        assertFalse(manager.getRolesWithPermissions().any { it.role.roleCode == "KADER_GIZI" })
    }

    @Test
    fun `11 and 12 multi-user logout switch preserves pairing and stolen token fails device binding`(): Unit = runBlocking {
        val manager = buildUserAuthManager()
        manager.bootstrapInitialKetua("ketua_rw04", "Ketua Mawar", "112233")
        val ketuaLogin = manager.loginUser("ketua_rw04", "112233", identityStore.getOrCreateHostId(), UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL)
            as UserLoginOutcome.Success

        manager.createUser(
            actorSessionToken = ketuaLogin.sessionToken,
            username = "kader_satu",
            fullName = "Kader Satu",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
            initialPin = "102030",
        )
        manager.createUser(
            actorSessionToken = ketuaLogin.sessionToken,
            username = "kader_dua",
            fullName = "Kader Dua",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN,
            initialPin = "405060",
        )

        val (serverMgr, pairingMgr) = buildHostStack(manager)
        val port = findFreePort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val (clientRepoA, clientAuthA, sessionStoreA) = buildClientTrio(serverMgr, pairingMgr, port, "Tablet Meja 1")
        val (clientRepoB, clientAuthB, sessionStoreB) = buildClientTrio(serverMgr, pairingMgr, port, "Tablet Meja 2")

        // User 1 login di Tablet A -> logout -> pairing Tablet A tetap aktif -> User 2 login di Tablet A
        val login1 = clientAuthA.login("kader_satu", "102030") as RemoteCallOutcome.Success
        assertEquals(PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN, login1.data.roleCode)
        assertTrue(clientAuthA.logout())
        assertNull(sessionStoreA.load())
        assertTrue("Pairing perangkat tidak boleh hilang saat user logout", clientRepoA.reloadFromStorage().isPaired)

        val login2 = clientAuthA.login("kader_dua", "405060") as RemoteCallOutcome.Success
        assertEquals("kader_dua", login2.data.username)
        assertEquals(PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN, login2.data.roleCode)

        // Simulasikan replay token sesi milik Tablet A dari perangkat Tablet B yang sudah ter-pair
        sessionStoreB.save(login2.data)
        val spoofRes = clientAuthB.refreshSessionFromHost() as RemoteCallOutcome.Error
        assertEquals(403, spoofRes.httpStatusCode)
        assertEquals("SESSION_DEVICE_MISMATCH", spoofRes.errorCode)
        assertTrue(clientRepoB.reloadFromStorage().isPaired)
    }

    @Test
    fun `13 14 15 and 16 account deactivation, device revocation, PIN reset, and idle lock invalidate sessions`(): Unit = runBlocking {
        val manager = buildUserAuthManager()
        manager.bootstrapInitialKetua("ketua_rw04", "Ketua Mawar", "112233")
        val ketuaLogin = manager.loginUser("ketua_rw04", "112233", identityStore.getOrCreateHostId(), UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL)
            as UserLoginOutcome.Success

        val kaderA = manager.createUser(
            actorSessionToken = ketuaLogin.sessionToken,
            username = "kader_a_rev",
            fullName = "Kader Revoke",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            initialPin = "111222",
        )
        val kaderB = manager.createUser(
            actorSessionToken = ketuaLogin.sessionToken,
            username = "kader_b_idle",
            fullName = "Kader Idle",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            initialPin = "333444",
        )

        val (serverMgr, pairingMgr) = buildHostStack(manager)
        val port = findFreePort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val (clientRepo1, clientAuth1) = buildClientPair(serverMgr, pairingMgr, port, "HP Kader 1")
        val (clientRepo2, clientAuth2) = buildClientPair(serverMgr, pairingMgr, port, "HP Kader 2")

        assertTrue(clientAuth1.login("kader_a_rev", "111222") is RemoteCallOutcome.Success)
        assertTrue(clientAuth2.login("kader_b_idle", "333444") is RemoteCallOutcome.Success)

        // 13. Nonaktifkan akun kader_a_rev -> sesi HTTPS langsung ditolak
        manager.setUserActiveStatus(ketuaLogin.sessionToken, kaderA.user.userId, false, "Berhenti bertugas")
        val afterDisable = clientAuth1.refreshSessionFromHost() as RemoteCallOutcome.Error
        assertTrue(afterDisable.httpStatusCode == 401 || afterDisable.httpStatusCode == 403)

        // Aktifkan kembali -> login lagi -> reset PIN -> sesi lama langsung hangus & PIN lama gagal
        manager.setUserActiveStatus(ketuaLogin.sessionToken, kaderA.user.userId, true)
        assertTrue(clientAuth1.login("kader_a_rev", "111222") is RemoteCallOutcome.Success)
        manager.resetUserPinByAuthorizedActor(ketuaLogin.sessionToken, kaderA.user.userId, "888999")
        val afterPinReset = clientAuth1.refreshSessionFromHost() as RemoteCallOutcome.Error
        assertEquals(401, afterPinReset.httpStatusCode)
        assertTrue(clientAuth1.login("kader_a_rev", "111222") is RemoteCallOutcome.Error)
        val reLogin1 = clientAuth1.login("kader_a_rev", "888999") as RemoteCallOutcome.Success

        // 14. Cabut akses perangkat HP Kader 1 -> sesi user pada perangkat tersebut ikut dicabut seketika
        val clientId1 = clientRepo1.reloadFromStorage().clientDeviceId!!
        pairingMgr.revokeDeviceAccess(clientId1)
        assertTrue(dbManager.hostDatabase.managementDao().getActiveUserSessionsForDevice(clientId1).isEmpty())
        val directSessionCheck = manager.validateSessionToken(reLogin1.data.sessionToken, clientId1, touchActivity = false)
        assertTrue(directSessionCheck is UserSessionValidationOutcome.Invalid && directSessionCheck.errorCode == "USER_SESSION_REVOKED")
        val afterDeviceRevoke = clientAuth1.refreshSessionFromHost() as RemoteCallOutcome.Error
        assertTrue(afterDeviceRevoke.httpStatusCode == 401 || afterDeviceRevoke.httpStatusCode == 403)

        // 16. Idle lock pada HP Kader 2 setelah waktu melebihi idleTimeoutMs
        // (Sekalipun token perangkat diperbarui via refresh token, sesi user yang idle wajib tetap terkunci!)
        val clientId2 = clientRepo2.reloadFromStorage().clientDeviceId!!
        assertFalse(dbManager.hostDatabase.managementDao().getActiveUserSessionsForDevice(clientId2).isEmpty())
        currentTimeMs.addAndGet(UserAuthAccountManager.DEFAULT_IDLE_TIMEOUT_MS + 5_000L)
        assertTrue(clientRepo2.refreshAccessToken().isSuccess)
        val idleRes = clientAuth2.refreshSessionFromHost() as RemoteCallOutcome.Error
        assertEquals(401, idleRes.httpStatusCode)
        assertEquals("USER_SESSION_IDLE_LOCKED", idleRes.errorCode)
    }

    @Test
    fun `17 and 18 backup restore preserves v5 users roles overrides sessions and audit logs without secrets`(): Unit = runBlocking {
        val manager = buildUserAuthManager()
        manager.bootstrapInitialKetua("ketua_rw04", "Ketua Backup", "551199")
        val ketuaLogin = manager.loginUser("ketua_rw04", "551199", identityStore.getOrCreateHostId(), UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL)
            as UserLoginOutcome.Success
        val customRole = manager.createCustomRole(
            actorSessionToken = ketuaLogin.sessionToken,
            roleCodeRaw = "KADER_ARIP",
            displayName = "Kader Arsip",
            description = "Kelola arsip",
            permissionCodes = setOf(PosMawarPermission.PARTICIPANTS_VIEW.code, PosMawarPermission.PARTICIPANTS_ARCHIVE.code),
        )
        val kader = manager.createUser(
            actorSessionToken = ketuaLogin.sessionToken,
            username = "kader_arsip",
            fullName = "Ibu Arsip",
            nickname = "Arsip",
            phoneNumber = "0899887766",
            roleCode = customRole.role.roleCode,
            initialPin = "607080",
        )
        manager.setUserPermissionOverride(
            actorSessionToken = ketuaLogin.sessionToken,
            targetUserId = kader.user.userId,
            permissionCode = PosMawarPermission.FAMILIES_VIEW.code,
            effect = PosMawarRbacEngine.EFFECT_ALLOW,
        )
        val kaderLogin = manager.loginUser("kader_arsip", "607080", identityStore.getOrCreateHostId(), UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL)
            as UserLoginOutcome.Success

        // Backup penuh .posmawar
        val backupRepo = BackupRestoreRepository(dbManager)
        val pkg = backupRepo.createBackupPackage("SandiCadangan6A!".toCharArray())
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, pkg.metadata.schemaVersion)
        assertEquals(BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, pkg.metadata.tableCount)

        // Pastikan PIN & session token tidak pernah bocor dalam plaintext backup envelope atau audit log
        val rawText = String(pkg.bytes, Charsets.ISO_8859_1)
        assertFalse(rawText.contains("551199"))
        assertFalse(rawText.contains("607080"))
        assertFalse(rawText.contains(kaderLogin.sessionToken))

        // Restore ke DB Host terpisah pada perangkat baru
        val targetDbName = "test_stage6a_restore_${UUID.randomUUID()}.db"
        val targetManager = PosMawarDatabaseManager.createIsolatedForTest(context, targetDbName)
        try {
            val targetBackupRepo = BackupRestoreRepository(targetManager)
            val verification = targetBackupRepo.verifyBackupPackage(pkg.defaultFileName, pkg.bytes, "SandiCadangan6A!".toCharArray())
            assertTrue(verification.isReadyForRestore)
            targetBackupRepo.executeRestore(pkg.defaultFileName, pkg.bytes, "SandiCadangan6A!".toCharArray(), verification, explicitConfirmed = true)

            val restoredAuthManager = UserAuthAccountManager(targetManager, { identityStore.getOrCreateHostId() }, { currentTimeMs.get() })
            assertFalse(restoredAuthManager.needsInitialKetuaSetup())
            val restoredUsers = restoredAuthManager.getUsersWithDetails()
            val restoredArsip = restoredUsers.first { it.user.username == "kader_arsip" }
            assertTrue(restoredArsip.effectivePermissions.contains(PosMawarPermission.PARTICIPANTS_ARCHIVE.code))
            assertTrue(restoredArsip.effectivePermissions.contains(PosMawarPermission.FAMILIES_VIEW.code))

            val restoredSessionCheck = restoredAuthManager.validateSessionToken(kaderLogin.sessionToken)
            assertTrue("Sesi kader hasil restore tetap terbaca valid melalui hash token", restoredSessionCheck is UserSessionValidationOutcome.Valid)

            val restoredAuditLogs = targetManager.hostDatabase.syncSecurityDao().getUserSecurityAuditLogs(100)
            assertTrue(restoredAuditLogs.any { it.action == DatabaseConstants.AuditAction.ROLE_CREATED })
            assertTrue(restoredAuditLogs.any { it.action == DatabaseConstants.AuditAction.PERMISSION_CHANGED })
            assertTrue(restoredAuditLogs.any { it.action == DatabaseConstants.AuditAction.USER_LOGIN_SUCCESS })
            assertTrue(restoredAuditLogs.none { it.summary.contains("607080") || it.summary.contains("551199") })
        } finally {
            runCatching { targetManager.closeHostDatabase() }
            runCatching { targetManager.clientDatabase.close() }
            context.deleteDatabase(targetDbName)
        }
    }

    // --- Test Helpers ---

    private fun buildUserAuthManager(): UserAuthAccountManager {
        return UserAuthAccountManager(
            databaseController = dbManager,
            hostDeviceIdProvider = { identityStore.getOrCreateHostId() },
            clock = { currentTimeMs.get() },
        )
    }

    private fun buildHostStack(userAuthManager: UserAuthAccountManager): Pair<LocalHostServerManager, HostPairingManager> {
        val certMgr = HostCertificateManager(
            storageFile = tlsFile,
            masterKeyProvider = sharedHostTlsMasterKey,
            clock = { currentTimeMs.get() },
        )
        val vault = HostPairingVaultStore(
            storageFile = hostVaultFile,
            masterKeyProvider = sharedHostVaultMasterKey,
        )
        val pairingMgr = HostPairingManager(
            databaseController = dbManager,
            identityStore = identityStore,
            certificateManager = certMgr,
            vaultStore = vault,
            clock = { currentTimeMs.get() },
        )
        val serverMgr = LocalHostServerManager(
            databaseController = dbManager,
            identityStore = identityStore,
            networkStateProvider = networkProvider,
            certificateManager = certMgr,
            pairingManager = pairingMgr,
            authValidator = pairingMgr,
            userAuthManager = userAuthManager,
            bindHostOverride = "127.0.0.1",
        )
        serversToClean += serverMgr
        return serverMgr to pairingMgr
    }

    private suspend fun buildClientPair(
        serverMgr: LocalHostServerManager,
        pairingMgr: HostPairingManager,
        port: Int,
        deviceLabel: String,
    ): Pair<ClientPairingRepository, ClientUserAuthRepository> {
        val (pairingRepo, authRepo, _) = buildClientTrio(serverMgr, pairingMgr, port, deviceLabel)
        return pairingRepo to authRepo
    }

    private suspend fun buildClientTrio(
        serverMgr: LocalHostServerManager,
        pairingMgr: HostPairingManager,
        port: Int,
        deviceLabel: String,
    ): Triple<ClientPairingRepository, ClientUserAuthRepository, ClientUserSessionStore> {
        val clientDbName = "stage6a_cli_db_${UUID.randomUUID()}.db"
        val localClientDb = Room.databaseBuilder(
            context,
            PosMawarClientDatabase::class.java,
            clientDbName,
        ).allowMainThreadQueries().build()
        clientDbsToClean += localClientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage6a_cli_cred_${UUID.randomUUID()}.json")
        val sessionFile = File(context.noBackupFilesDir, "stage6a_cli_ses_${UUID.randomUUID()}.json")
        tempFilesToClean += credFile
        tempFilesToClean += sessionFile

        val credMasterKey = AndroidKeyStoreMasterKeyProvider("stage6a_ck_${UUID.randomUUID()}")
        val sesMasterKey = AndroidKeyStoreMasterKeyProvider("stage6a_sk_${UUID.randomUUID()}")

        val credStore = ClientSecureCredentialStore(credFile, credMasterKey)
        val sessionStore = ClientUserSessionStore(sessionFile, sesMasterKey)

        val pairingRepo = ClientPairingRepository(
            clientDatabase = localClientDb,
            credentialStore = credStore,
            clock = { currentTimeMs.get() },
            deviceNameProvider = { deviceLabel },
        )
        val authRepo = ClientUserAuthRepository(credStore, sessionStore)

        val inv = pairingMgr.generateInvitation("127.0.0.1", port)
        val waiting = pairingRepo.startPairingFromQrText(
            rawQrText = inv.qrPayloadString,
            customDeviceName = deviceLabel,
        ) as ClientPairingStepOutcome.WaitingHostApproval

        pairingMgr.approveDeviceRequest(waiting.clientDeviceId)
        val outcome = pairingRepo.pollOnce(waiting)
        assertTrue("Pairing Client '$deviceLabel' harus disetujui", outcome is ClientPairingStepOutcome.Paired)
        return Triple(pairingRepo, authRepo, sessionStore)
    }

    private fun findFreePort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private class Stage6ATestNetworkProvider(
        initial: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val state = MutableStateFlow(initial)
        override val networkState: StateFlow<NetworkConnectivityState> = state.asStateFlow()
        override fun refreshNow(): NetworkConnectivityState = state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit
    }
}
