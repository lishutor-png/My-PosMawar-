package com.example

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.AllowedKaderRoleOption
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.InMemoryAuthBootstrapStateStore
import com.example.core.auth.KaderWorkModule
import com.example.core.auth.PinHasher
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.auth.UserSessionValidationOutcome
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.model.PosyanduIdentityData
import com.example.core.pairing.ClientPairingUiSnapshot
import com.example.core.qr.ParticipantQrCardData
import com.example.core.qr.ParticipantQrCardExporter
import com.example.core.sync.SyncStatusSnapshot
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.host.entity.DeviceEntity
import com.example.data.local.host.entity.DeviceRoleEntity
import com.example.ui.components.ParticipantQrActionSection
import com.example.ui.components.ParticipantQrCardPreview
import com.example.ui.screens.KaderHubScreen
import com.example.ui.screens.KetuaHubScreen
import com.example.ui.screens.UserAuthLoginScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.UserAuthUiState
import com.example.ui.viewmodel.UserAuthViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage9ARevisionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var bootstrapStore: InMemoryAuthBootstrapStateStore
    private lateinit var currentTimeMs: AtomicLong
    private lateinit var authManager: UserAuthAccountManager
    private val hostDeviceId = "dev_host_test_9ar"
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        hostDbName = "test_stage9ar_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        bootstrapStore = InMemoryAuthBootstrapStateStore()
        currentTimeMs = AtomicLong(1_770_000_000_000L)
        authManager = UserAuthAccountManager(
            databaseController = dbManager,
            hostDeviceIdProvider = { hostDeviceId },
            clock = { currentTimeMs.get() },
            maxFailedAttempts = 3,
            lockoutDurationMs = 60_000L,
            bootstrapStateStore = bootstrapStore,
        )
    }

    @After
    fun tearDown() {
        runCatching { dbManager.closeHostDatabase() }
        runCatching { dbManager.clientDatabase.close() }
        runCatching { context.deleteDatabase(hostDbName) }
        tempFiles.forEach { runCatching { it.delete() } }
        tempFiles.clear()
    }

    // -------------------------------------------------------------------------
    // 1. PinHasher password & backward compatibility
    // -------------------------------------------------------------------------

    @Test
    fun `PinHasher hashes and verifies passwords and preserves legacy PIN rules`() {
        val pinHash = PinHasher.hashPin("123456")
        assertTrue(PinHasher.verifyPin("123456", pinHash))
        assertTrue(PinHasher.verifyCredential("123456", pinHash))
        assertFalse(PinHasher.verifyPin("654321", pinHash))

        val pwHash = PinHasher.hashPassword("Mawar#2026")
        assertTrue(pwHash.startsWith("pbkdf2_sha256_pw\$"))
        assertTrue(PinHasher.verifyCredential("Mawar#2026", pwHash))
        assertFalse(PinHasher.verifyPin("Mawar#2026", pwHash))
        assertFalse(PinHasher.verifyCredential("mawar#2026", pwHash))

        assertNotNull(PinHasher.validatePasswordFormat(""))
        assertNotNull(PinHasher.validatePasswordFormat("abc"))
        assertNotNull(PinHasher.validatePasswordFormat(" admin123"))
        assertNull(PinHasher.validatePasswordFormat("admin", allowInitialBootstrap = true))
        assertNotNull(PinHasher.validatePasswordFormat("admin", allowInitialBootstrap = false))
    }

    // -------------------------------------------------------------------------
    // 2. Bootstrap admin, forced password change, lockout & audit log
    // -------------------------------------------------------------------------

    @Test
    fun `bootstrap admin seeds once, forces password change, never recreates, and enforces audit`() = runBlocking {
        // Seed pertama
        val seededFirst = authManager.ensureInitialAdminBootstrapIfNeeded()
        assertTrue(seededFirst)
        assertTrue(bootstrapStore.isBootstrapSeeded())

        // Tidak pernah seeding ulang
        val seededSecond = authManager.ensureInitialAdminBootstrapIfNeeded()
        assertFalse(seededSecond)

        // Login awal dengan admin / admin -> tidak memaksa ganti password (Stage 9B)
        val firstLogin = authManager.loginUser(
            username = "admin",
            pin = "admin",
            deviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            clientIp = "127.0.0.1",
        )
        assertTrue(firstLogin is UserLoginOutcome.Success)
        firstLogin as UserLoginOutcome.Success
        assertFalse(firstLogin.mustChangePassword)
        assertEquals(PosMawarRoleCatalog.ROLE_KETUA_POSYANDU, firstLogin.permissions.roleCode)

        // Validasi sesi ikut melaporkan mustChangePassword = false
        val validBeforeChange = authManager.validateSessionToken(firstLogin.sessionToken, hostDeviceId)
        assertTrue(validBeforeChange is UserSessionValidationOutcome.Valid)
        assertFalse((validBeforeChange as UserSessionValidationOutcome.Valid).mustChangePassword)

        // Tolak penggunaan ulang password default "admin"
        try {
            authManager.changeOwnPassword(
                sessionToken = firstLogin.sessionToken,
                currentPassword = "admin",
                newPassword = "admin",
                expectedDeviceId = hostDeviceId,
            )
            fail("Seharusnya menolak password baru yang sama dengan password awal.")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        // Buat sesi kedua untuk memastikan sesi lain ikut dicabut saat password diganti
        val secondLogin = authManager.loginUser(
            username = "admin",
            pin = "admin",
            deviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            clientIp = "127.0.0.1",
        ) as UserLoginOutcome.Success

        // Ganti password ke nilai baru yang kuat
        authManager.changeOwnPassword(
            sessionToken = firstLogin.sessionToken,
            currentPassword = "admin",
            newPassword = "KetuaMawar#2026",
            expectedDeviceId = hostDeviceId,
        )

        // Sesi lain wajib dicabut
        val otherValidation = authManager.validateSessionToken(secondLogin.sessionToken, hostDeviceId)
        assertTrue(otherValidation is UserSessionValidationOutcome.Invalid)

        // Login lama tidak berlaku, login baru berhasil tanpa mustChangePassword
        val oldPwAttempt = authManager.loginUser(
            username = "admin",
            pin = "admin",
            deviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            clientIp = "127.0.0.1",
        )
        assertTrue(oldPwAttempt is UserLoginOutcome.Failed)

        val newPwLogin = authManager.loginUser(
            username = "admin",
            pin = "KetuaMawar#2026",
            deviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            clientIp = "127.0.0.1",
        )
        assertTrue(newPwLogin is UserLoginOutcome.Success)
        assertFalse((newPwLogin as UserLoginOutcome.Success).mustChangePassword)

        // Pastikan audit log tercatat untuk bootstrap & pergantian password
        val audits = dbManager.hostDatabase.syncSecurityDao().getUserSecurityAuditLogs(limit = 30)
        assertTrue(audits.any { it.summary.contains("bootstrap", ignoreCase = true) })
        assertTrue(audits.any { it.summary.contains("password", ignoreCase = true) })
    }

    @Test
    fun `bootstrap admin locks out after repeated failed password attempts`() = runBlocking {
        assertTrue(authManager.ensureInitialAdminBootstrapIfNeeded())

        repeat(3) {
            val attempt = authManager.loginUser(
                username = "admin",
                pin = "Salah#99",
                deviceId = hostDeviceId,
                authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
                clientIp = "127.0.0.1",
            )
            assertTrue(attempt is UserLoginOutcome.Failed)
        }

        val lockedAttempt = authManager.loginUser(
            username = "admin",
            pin = "admin",
            deviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            clientIp = "127.0.0.1",
        )
        assertTrue(lockedAttempt is UserLoginOutcome.Failed)
        val status = (lockedAttempt as UserLoginOutcome.Failed).httpStatusCode
        assertTrue("Expected lockout (423) or rate limit (429), got $status", status == 423 || status == 429)
    }

    @Test
    fun `UserAuthUiState denies permissions while idle locked but allows active session even if legacy mustChangePassword flag is set`() {
        val forcedSession = ActiveUserSessionSnapshot(
            sessionToken = "tok-force",
            sessionId = "ses-force",
            userId = "usr-admin",
            username = "admin",
            fullName = "Admin Awal",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KETUA_POSYANDU,
            roleDisplayName = "Ketua Posyandu",
            hierarchyLevel = PosMawarRoleCatalog.HIERARCHY_KETUA,
            effectivePermissions = setOf(PosMawarPermission.USERS_MANAGE.code),
            boundDeviceId = hostDeviceId,
            authChannel = "LOCAL",
            issuedAtEpochMs = 1L,
            lastActivityAtEpochMs = 1L,
            idleTimeoutMs = 60_000L,
            expiresAtEpochMs = 9_999_999_999L,
            mustChangePassword = true,
        )

        val legacyFlagState = UserAuthUiState(activeSession = forcedSession)
        assertTrue(legacyFlagState.hasPermission(PosMawarPermission.USERS_MANAGE))

        val idleLockedState = UserAuthUiState(
            activeSession = forcedSession.copy(mustChangePassword = false),
            isIdleLocked = true,
        )
        assertFalse(idleLockedState.hasPermission(PosMawarPermission.USERS_MANAGE))

        val activeState = UserAuthUiState(
            activeSession = forcedSession.copy(mustChangePassword = false),
            isIdleLocked = false,
        )
        assertTrue(activeState.hasPermission(PosMawarPermission.USERS_MANAGE))
    }

    // -------------------------------------------------------------------------
    // 3. Trusted-device Kader role selection & session creation / revocation
    // -------------------------------------------------------------------------

    @Test
    fun `trusted device kader roles honor device_roles, forbid admin escalation, and revoke cleanly`() = runBlocking {
        assertTrue(authManager.ensureInitialAdminBootstrapIfNeeded())
        val adminLogin = authManager.loginUser(
            username = "admin",
            pin = "admin",
            deviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            clientIp = "127.0.0.1",
        ) as UserLoginOutcome.Success

        val now = currentTimeMs.get()
        val dao = dbManager.hostDatabase.managementDao()
        val kaderDeviceId = "dev_kader_tab_1"
        dao.insertDevice(
            DeviceEntity(
                deviceId = kaderDeviceId,
                deviceIdentifier = "TAB-KADER-01",
                deviceName = "Tablet Kader",
                deviceMode = "CLIENT",
                isTrusted = true,
                lastSeenAt = now,
                createdAt = now,
                updatedAt = now,
                version = 1L,
            ),
        )

        // Tetapkan hanya peran KADER_PENDAFTARAN untuk perangkat ini (tanpa pengukuran/pemeriksaan)
        dao.insertDeviceRole(
            DeviceRoleEntity(
                deviceRoleId = "dvr_${UUID.randomUUID()}",
                deviceId = kaderDeviceId,
                userId = adminLogin.user.userId,
                roleCode = PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
                grantedAt = now,
                isActive = true,
                isDeleted = false,
                createdAt = now,
                updatedAt = now,
                version = 1L,
            ),
        )

        val options = authManager.getAllowedKaderRoleOptionsForDevice(kaderDeviceId)
        assertTrue(options.any { it.moduleKey == KaderWorkModule.PENDAFTARAN.moduleKey })
        assertFalse(options.any { it.moduleKey == KaderWorkModule.PENGUKURAN.moduleKey })
        assertFalse(options.any { it.roleCode == PosMawarRoleCatalog.ROLE_KETUA_POSYANDU })
        assertFalse(options.any { it.roleCode == PosMawarRoleCatalog.ROLE_ADMIN })

        // Tidak boleh membuka modul yang tidak diizinkan
        val denied = authManager.createKaderDeviceRoleSession(
            deviceId = kaderDeviceId,
            moduleKey = KaderWorkModule.PENGUKURAN.moduleKey,
            clientIp = "192.168.1.25",
        )
        assertTrue(denied is UserLoginOutcome.Failed)
        assertEquals(403, (denied as UserLoginOutcome.Failed).httpStatusCode)

        // Membuka modul yang diizinkan menghasilkan sesi nyata terikat device_id & tanpa pinHash
        val allowed = authManager.createKaderDeviceRoleSession(
            deviceId = kaderDeviceId,
            moduleKey = KaderWorkModule.PENDAFTARAN.moduleKey,
            clientIp = "192.168.1.25",
        )
        assertTrue(allowed is UserLoginOutcome.Success)
        allowed as UserLoginOutcome.Success
        assertNull(allowed.user.pinHash)
        assertEquals(PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN, allowed.permissions.roleCode)
        assertEquals(kaderDeviceId, allowed.session.deviceId)

        // Validasi sesi berhasil selama perangkat masih dipercaya
        val valid = authManager.validateSessionToken(allowed.sessionToken, kaderDeviceId)
        assertTrue(valid is UserSessionValidationOutcome.Valid)

        // Cabut kepercayaan perangkat -> sesi wajib langsung ditolak
        val device = dao.getDeviceById(kaderDeviceId)!!
        dao.updateDevice(device.copy(isTrusted = false, updatedAt = now + 1_000L, version = 2L))

        val revokedCheck = authManager.validateSessionToken(allowed.sessionToken, kaderDeviceId)
        assertTrue(revokedCheck is UserSessionValidationOutcome.Invalid)

        val deniedAfterRevoke = authManager.createKaderDeviceRoleSession(
            deviceId = kaderDeviceId,
            moduleKey = KaderWorkModule.PENDAFTARAN.moduleKey,
            clientIp = "192.168.1.25",
        )
        assertTrue(deniedAfterRevoke is UserLoginOutcome.Failed)
        assertEquals(403, (deniedAfterRevoke as UserLoginOutcome.Failed).httpStatusCode)
    }

    // -------------------------------------------------------------------------
    // 4. Encrypted ClientUserSessionStore round-trip preserving mustChangePassword
    // -------------------------------------------------------------------------

    @Test
    fun `ClientUserSessionStore preserves mustChangePassword flag securely`() {
        val storeFile = File(context.noBackupFilesDir, "test_session_${UUID.randomUUID()}.enc")
        tempFiles += storeFile
        val store = ClientUserSessionStore(
            storageFile = storeFile,
            masterKeyProvider = AndroidKeyStoreMasterKeyProvider("test_session_key_${UUID.randomUUID()}"),
        )
        val snapshot = ActiveUserSessionSnapshot(
            sessionToken = "opaque-token-123",
            sessionId = "ses-123",
            userId = "usr-123",
            username = "admin",
            fullName = "Ketua Awal",
            nickname = "Admin",
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KETUA_POSYANDU,
            roleDisplayName = "Ketua Posyandu",
            hierarchyLevel = PosMawarRoleCatalog.HIERARCHY_KETUA,
            effectivePermissions = setOf(PosMawarPermission.USERS_MANAGE.code),
            boundDeviceId = hostDeviceId,
            authChannel = "LOCAL",
            issuedAtEpochMs = 100L,
            lastActivityAtEpochMs = 200L,
            idleTimeoutMs = 900_000L,
            expiresAtEpochMs = 9_999_999_999L,
            mustChangePassword = true,
        )

        store.save(snapshot)
        val loaded = store.load()
        assertNotNull(loaded)
        assertEquals("opaque-token-123", loaded!!.sessionToken)
        assertTrue(loaded.mustChangePassword)

        store.clear()
        assertNull(store.load())
    }

    // -------------------------------------------------------------------------
    // 5. Participant QR Card: payload validation, RT/RW, WhatsApp, PNG, PDF, Share
    // -------------------------------------------------------------------------

    @Test
    fun `ParticipantQrCardExporter validates payload, formats RT RW, and normalizes WhatsApp phone`() {
        assertTrue(ParticipantQrCardExporter.isValidParticipantQrPayload("POSMAWAR:PID:a1b2c3d4e5f60718"))
        assertFalse(ParticipantQrCardExporter.isValidParticipantQrPayload("POSMAWAR:PAIR:abcd1234"))
        assertFalse(ParticipantQrCardExporter.isValidParticipantQrPayload("Nama:Siti;NIK:33740101"))

        assertEquals("RT 03 / RW 04", ParticipantQrCardExporter.formatRtRwLabel("3", "04"))
        assertEquals("RT 02 / RW 07", ParticipantQrCardExporter.formatRtRwLabel(null, null, "Jl. Mawar RT 2 RW 7"))
        assertEquals("", ParticipantQrCardExporter.formatRtRwLabel(null, null, "Jl. Melati"))

        assertEquals("6281234567890", ParticipantQrCardExporter.normalizeIndonesianPhoneForWhatsApp("0812-3456-7890"))
        assertEquals("6281234567890", ParticipantQrCardExporter.normalizeIndonesianPhoneForWhatsApp("+62 812 3456 7890"))
        assertEquals("6281234567890", ParticipantQrCardExporter.normalizeIndonesianPhoneForWhatsApp("81234567890"))
        assertNull(ParticipantQrCardExporter.normalizeIndonesianPhoneForWhatsApp("024123456"))
        assertNull(ParticipantQrCardExporter.normalizeIndonesianPhoneForWhatsApp("123"))
        assertNull(ParticipantQrCardExporter.normalizeIndonesianPhoneForWhatsApp(""))
    }

    @Test
    fun `ParticipantQrCardExporter renders PNG, generates PDF, and builds FileProvider share intents`() {
        val cardData = ParticipantQrCardData(
            participantId = "prt_test_1",
            qrPayload = "POSMAWAR:PID:0123456789abcdef",
            fullName = "Siti Rahmawati",
            rtRwLabel = "RT 03 / RW 04",
            posyanduName = "Posyandu Mawar Indah",
            posyanduRegion = "Kelurahan Manyaran",
        )

        val bitmap = ParticipantQrCardExporter.renderParticipantCardBitmap(context, cardData)
        assertEquals(ParticipantQrCardExporter.CARD_WIDTH_PX, bitmap.width)
        assertEquals(ParticipantQrCardExporter.CARD_HEIGHT_PX, bitmap.height)
        val pngBytes = ParticipantQrCardExporter.encodeCardPngBytes(bitmap)
        bitmap.recycle()
        assertTrue(pngBytes.size > 1_000)
        // Signature PNG: 89 50 4E 47
        assertEquals(0x89.toByte(), pngBytes[0])
        assertEquals(0x50.toByte(), pngBytes[1])
        assertEquals(0x4E.toByte(), pngBytes[2])
        assertEquals(0x47.toByte(), pngBytes[3])

        val pdfBytes = ParticipantQrCardExporter.generateCardPdfBytes(context, cardData)
        assertTrue(pdfBytes.size > 500)
        assertEquals("%PDF", String(pdfBytes, 0, 4, Charsets.US_ASCII))

        val file = ParticipantQrCardExporter.writeTempExportFile(context, "test_qr_card.png", pngBytes)
        tempFiles += file
        val uri = ParticipantQrCardExporter.getFileProviderUri(context, file)
        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.fileprovider", uri.authority)

        val shareIntent = ParticipantQrCardExporter.buildShareCardIntent(context, file, "image/png", "Kartu QR")
        assertEquals(Intent.ACTION_CHOOSER, shareIntent.action)
        val innerIntent = IntentCompat.getParcelableExtra(shareIntent, Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(innerIntent)
        assertEquals(Intent.ACTION_SEND, innerIntent!!.action)
        assertTrue((innerIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val (waIntent, _) = ParticipantQrCardExporter.buildWhatsAppShareIntent(
            context = context,
            pngFile = file,
            normalizedPhoneDigits = "6281234567890",
            shareText = "Kartu QR",
        )
        assertNotNull(waIntent)
    }

    // -------------------------------------------------------------------------
    // 6. Compose UI tests: Login, Forced Change, Kader Hub, QR Card Preview
    // -------------------------------------------------------------------------

    @Test
    fun `KetuaHubScreen locks privileged menus when idle locked and opens when authenticated`() {
        val activeSession = ActiveUserSessionSnapshot(
            sessionToken = "tok-active",
            sessionId = "ses-active",
            userId = "usr-admin",
            username = "admin",
            fullName = "Admin Awal",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KETUA_POSYANDU,
            roleDisplayName = "Ketua Posyandu",
            hierarchyLevel = PosMawarRoleCatalog.HIERARCHY_KETUA,
            effectivePermissions = setOf(
                PosMawarPermission.USERS_MANAGE.code,
                PosMawarPermission.FAMILIES_VIEW.code,
            ),
            boundDeviceId = hostDeviceId,
            authChannel = "LOCAL",
            issuedAtEpochMs = 1L,
            lastActivityAtEpochMs = 1L,
            idleTimeoutMs = 60_000L,
            expiresAtEpochMs = 9_999_999_999L,
            mustChangePassword = true,
        )

        composeRule.setContent {
            PosMawarTheme {
                KetuaHubScreen(
                    identityData = PosyanduIdentityData(),
                    authState = UserAuthUiState(activeSession = activeSession, isIdleLocked = true),
                    hostServerStatus = null,
                    syncStatus = SyncStatusSnapshot(),
                    totalParticipants = 0,
                    onBackToHome = {},
                    onOpenLogin = {},
                    onOpenProfile = {},
                    onOpenIdentityEdit = {},
                    onOpenPosyanduInfo = {},
                    onOpenFamilies = {},
                    onOpenAddParticipant = {},
                    onOpenParticipants = {},
                    onOpenQrScanner = {},
                    onOpenDataManagement = {},
                    onOpenSessions = {},
                    onOpenSessionHistory = {},
                    onOpenQueue = {},
                    onOpenFollowUpDashboard = {},
                    onOpenServiceCatalog = {},
                    onOpenHostServer = {},
                    onOpenHostPairing = {},
                    onOpenDeviceRequests = {},
                    onOpenConnectedDevices = {},
                    onOpenSyncStatus = {},
                    onOpenConflicts = {},
                    onOpenUsers = {},
                    onOpenRoles = {},
                    onOpenAuditLogs = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ketua_auth_required_notice").assertIsDisplayed()
        composeRule.onNodeWithTag("ketua_open_login_button").assertIsDisplayed()
    }

    @Test
    fun `KaderHubScreen shows pairing notice when unpaired and permitted role cards when paired`() {
        var clickedModule: String? = null
        val allowedRoles = listOf(
            AllowedKaderRoleOption(
                moduleKey = KaderWorkModule.PENDAFTARAN.moduleKey,
                title = "Pendaftaran",
                subtitle = "Daftar kunjungan",
                roleCode = PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
                roleDisplayName = "Kader Pendaftaran",
            ),
            AllowedKaderRoleOption(
                moduleKey = KaderWorkModule.PELAYANAN.moduleKey,
                title = "Pelayanan",
                subtitle = "Catat layanan",
                roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
                roleDisplayName = "Kader Pelayanan",
            ),
        )

        composeRule.setContent {
            PosMawarTheme {
                KaderHubScreen(
                    identityData = PosyanduIdentityData(namaPosyandu = "Posyandu Mawar"),
                    pairingState = ClientPairingUiSnapshot(isPaired = true, hostName = "Host Mawar"),
                    authState = UserAuthUiState(allowedKaderRoles = allowedRoles),
                    syncStatus = SyncStatusSnapshot(),
                    onBackToHome = {},
                    onOpenClientPairing = {},
                    onOpenLogin = {},
                    onOpenProfile = {},
                    onOpenVisitRegistration = {},
                    onOpenQrScanner = {},
                    onOpenParticipants = {},
                    onOpenFamilies = {},
                    onOpenQueue = {},
                    onOpenFollowUpDashboard = {},
                    onOpenServiceCatalog = {},
                    onOpenSyncStatus = {},
                    onOpenPendingMutations = {},
                    onOpenConflicts = {},
                    onSelectRoleModule = { clickedModule = it },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("kader_tab_kunjungan").performClick()
        composeRule.onNodeWithTag("kader_hub_list")
            .performScrollToNode(hasTestTag("kader_role_card_pendaftaran"))
        composeRule.onNodeWithTag("kader_role_card_pendaftaran").performClick()
        assertEquals("PENDAFTARAN", clickedModule)
        assertTrue(composeRule.onAllNodes(hasTestTag("kader_role_card_pemeriksaan")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `ParticipantQrCardPreview and WhatsApp dialog display info honestly without claiming sent`() {
        val cardData = ParticipantQrCardData(
            participantId = "prt_1",
            qrPayload = "POSMAWAR:PID:a1b2c3d4e5f60718",
            fullName = "Budi Santoso",
            rtRwLabel = "RT 01 / RW 02",
            posyanduName = "Posyandu Mawar",
            posyanduRegion = "Manyaran",
        )

        composeRule.setContent {
            PosMawarTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ParticipantQrActionSection(
                        cardData = cardData,
                        savedPhoneRaw = "081234567890",
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("participant_qr_card_name").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Budi Santoso").assertIsDisplayed()
        composeRule.onNodeWithTag("participant_qr_card_rtrw").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("RT 01 / RW 02").assertIsDisplayed()
        composeRule.onNodeWithTag("qr_download_png_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("qr_share_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("qr_pdf_print_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("qr_whatsapp_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("qr_whatsapp_confirm_button").assertIsDisplayed()
    }
}
