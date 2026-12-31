package com.example

import android.content.Context
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.AuthorizationException
import com.example.core.auth.ClientUserAuthRepository
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.InMemoryAuthBootstrapStateStore
import com.example.core.auth.PinHasher
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.auth.UserSessionValidationOutcome
import com.example.core.model.ParticipantCategory
import com.example.core.model.PosyanduIdentityData
import com.example.core.reports.PosMawarReportExporter
import com.example.core.reports.PosMawarReportRepository
import com.example.core.reports.ReportDatePreset
import com.example.core.reports.ReportExportFormat
import com.example.core.reports.ReportFilterQuery
import com.example.core.sync.SyncStatusSnapshot
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.ExaminationEntity
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.local.host.entity.UserEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.ui.screens.KetuaAccountSettingsScreen
import com.example.ui.screens.KetuaHubScreen
import com.example.ui.screens.KetuaReportScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.KetuaReportViewModel
import com.example.ui.viewmodel.UserAuthUiState
import com.example.ui.viewmodel.UserAuthViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage9BAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var authManager: UserAuthAccountManager
    private lateinit var bootstrapStore: InMemoryAuthBootstrapStateStore

    private val hostDeviceId = "DEV-HOST-STAGE9B"
    private val testIdentity = PosyanduIdentityData(
        namaPosyandu = "Posyandu Mawar Melati",
        namaPengelola = "Ibu Ketua",
        kelurahan = "Manyaran",
        kecamatan = "Semarang Barat",
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        hostDbName = "test_stage9b_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        bootstrapStore = InMemoryAuthBootstrapStateStore()
        authManager = UserAuthAccountManager(
            databaseController = dbManager,
            hostDeviceIdProvider = { hostDeviceId },
            clock = { epochOf(2026, 12, 20) },
            maxFailedAttempts = 5,
            lockoutDurationMs = 60_000L,
            bootstrapStateStore = bootstrapStore,
        )
    }

    @After
    fun tearDown() {
        runCatching { dbManager.closeHostDatabase() }
        runCatching { dbManager.clientDatabase.close() }
        runCatching { context.deleteDatabase(hostDbName) }
    }

    private fun epochOf(year: Int, monthOneBased: Int, day: Int): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta")).apply {
            clear()
            set(year, monthOneBased - 1, day, 9, 0, 0)
        }.timeInMillis
    }

    // -------------------------------------------------------------------------
    // 1. Ketua Account Settings (no forced change, username + password update)
    // -------------------------------------------------------------------------

    @Test
    fun `Ketua login skips forced password change and supports username and password change without logging secrets`() = runBlocking {
        assertTrue(authManager.ensureInitialAdminBootstrapIfNeeded())

        val login = authManager.loginUser(
            username = "admin",
            pin = "admin",
            deviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            clientIp = "127.0.0.1",
        ) as UserLoginOutcome.Success
        assertFalse(login.mustChangePassword)

        // Seed another user to test duplicate username rejection
        val now = epochOf(2026, 12, 20)
        dbManager.hostDatabase.managementDao().insertUser(
            UserEntity(
                userId = "usr-kader-dup",
                username = "kader1",
                fullName = "Kader Satu",
                roleCode = PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
                pinHash = PinHasher.hashPassword("Kader#2026"),
                isActive = true,
                createdAt = now,
                updatedAt = now,
            ),
        )

        // Wrong current password rejected for username change
        try {
            authManager.changeOwnUsername(
                sessionToken = login.sessionToken,
                currentPassword = "salahpassword",
                newUsername = "ketua_baru",
                expectedDeviceId = hostDeviceId,
            )
            fail("Username change should reject wrong current password.")
        } catch (ex: AuthorizationException) {
            assertTrue(ex.message.orEmpty().contains("Password saat ini", ignoreCase = true))
        }

        // Duplicate username rejected
        try {
            authManager.changeOwnUsername(
                sessionToken = login.sessionToken,
                currentPassword = "admin",
                newUsername = "kader1",
                expectedDeviceId = hostDeviceId,
            )
            fail("Username change should reject duplicate username.")
        } catch (ex: IllegalArgumentException) {
            assertTrue(ex.message.orEmpty().contains("digunakan", ignoreCase = true))
        }

        // Valid username change succeeds and keeps current session valid
        val renamed = authManager.changeOwnUsername(
            sessionToken = login.sessionToken,
            currentPassword = "admin",
            newUsername = "ketua_mawar",
            expectedDeviceId = hostDeviceId,
        )
        assertEquals("ketua_mawar", renamed.user.username)
        val validationAfterRename = authManager.validateSessionToken(login.sessionToken, hostDeviceId)
        assertTrue(validationAfterRename is UserSessionValidationOutcome.Valid)
        assertEquals("ketua_mawar", (validationAfterRename as UserSessionValidationOutcome.Valid).user.username)

        // Valid password change succeeds and keeps current session valid
        val newPassword = "KetuaBaru#2026!"
        authManager.changeOwnPassword(
            sessionToken = login.sessionToken,
            currentPassword = "admin",
            newPassword = newPassword,
            expectedDeviceId = hostDeviceId,
        )
        val validationAfterPw = authManager.validateSessionToken(login.sessionToken, hostDeviceId)
        assertTrue(validationAfterPw is UserSessionValidationOutcome.Valid)

        // New credentials work
        val relogin = authManager.loginUser(
            username = "ketua_mawar",
            pin = newPassword,
            deviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            clientIp = "127.0.0.1",
        )
        assertTrue(relogin is UserLoginOutcome.Success)

        // Audit logs must record both changes without leaking plaintext password
        val audits = dbManager.hostDatabase.syncSecurityDao().getUserSecurityAuditLogs(limit = 50)
        assertTrue(audits.any { it.summary.contains("username", ignoreCase = true) })
        assertTrue(audits.any { it.summary.contains("password", ignoreCase = true) })
        audits.forEach { entry ->
            assertFalse("Audit summary leaked password!", entry.summary.contains(newPassword))
        }
    }

    @Test
    fun `KetuaAccountSettingsScreen displays current username and renders username and password forms on 360dp width`() {
        runBlocking {
            assertTrue(authManager.ensureInitialAdminBootstrapIfNeeded())
            dbManager.hostDatabase.openHelper.writableDatabase
        }
        val sessionStore = ClientUserSessionStore(context)
        val authVm = UserAuthViewModel(
            hostUserManager = authManager,
            clientAuthRepository = ClientUserAuthRepository(context),
            localSessionStore = sessionStore,
            hostDeviceIdProvider = { hostDeviceId },
            clock = { epochOf(2026, 12, 20) },
        )
        authVm.login(username = "admin", pin = "admin")

        composeRule.setContent {
            PosMawarTheme {
                KetuaAccountSettingsScreen(
                    viewModel = authVm,
                    onOpenLogin = {},
                    onBack = {},
                    modifier = Modifier.width(360.dp),
                )
            }
        }

        val deadline = System.currentTimeMillis() + 5_000L
        while (authVm.uiState.value.activeSession?.username != "admin" && System.currentTimeMillis() < deadline) {
            composeRule.waitForIdle()
            Thread.sleep(30L)
        }
        assertEquals("admin", authVm.uiState.value.activeSession?.username)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_settings_current_username").assertIsDisplayed()
        composeRule.onNodeWithTag("account_settings_list")
            .performScrollToNode(hasTestTag("account_settings_save_username_button"))
        composeRule.onNodeWithTag("account_settings_new_username_input").performTextInput("ketua_baru")
        composeRule.onNodeWithTag("account_settings_username_current_pw_input").performTextInput("admin")
        composeRule.onNodeWithTag("account_settings_save_username_button").assertIsDisplayed()

        composeRule.onNodeWithTag("account_settings_list")
            .performScrollToNode(hasTestTag("account_settings_save_password_button"))
        composeRule.onNodeWithTag("account_settings_current_pw_input").performTextInput("admin")
        composeRule.onNodeWithTag("account_settings_new_pw_input").performTextInput("MawarBaru#26")
        composeRule.onNodeWithTag("account_settings_confirm_pw_input").performTextInput("TidakSama#26")
        composeRule.onNodeWithTag("account_settings_save_password_button").assertIsDisplayed()
        sessionStore.clear()
    }

    @Test
    fun `KetuaHubScreen stays unlocked when legacy mustChangePassword is true and displays Pengaturan Akun`() {
        var openedAccountSettings = false
        val session = ActiveUserSessionSnapshot(
            sessionToken = "tok-legacy",
            sessionId = "ses-legacy",
            userId = "usr-admin",
            username = "admin",
            fullName = "Admin PosMawar",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KETUA_POSYANDU,
            roleDisplayName = "Ketua Posyandu",
            hierarchyLevel = PosMawarRoleCatalog.HIERARCHY_KETUA,
            effectivePermissions = PosMawarPermission.entries.map { it.code }.toSet(),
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
                    identityData = testIdentity,
                    authState = UserAuthUiState(activeSession = session, isIdleLocked = false),
                    hostServerStatus = null,
                    syncStatus = SyncStatusSnapshot(),
                    totalParticipants = 2,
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
                    onOpenAccountSettings = { openedAccountSettings = true },
                )
            }
        }

        composeRule.onNodeWithTag("ketua_active_account_card").assertIsDisplayed()
        composeRule.onNodeWithTag("ketua_open_account_settings_button").performClick()
        assertTrue(openedAccountSettings)
    }

    // -------------------------------------------------------------------------
    // 2. RBAC preservation for Kader Pemeriksaan
    // -------------------------------------------------------------------------

    @Test
    fun `Kader Pemeriksaan keeps RBAC default-deny without auto-granting EXAMINATIONS_EDIT`() {
        val role = PosMawarRoleCatalog.INITIAL_ROLES
            .first { it.roleCode == PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN }
        assertTrue(role.defaultPermissions.contains(PosMawarPermission.EXAMINATIONS_VIEW))
        assertTrue(role.defaultPermissions.contains(PosMawarPermission.EXAMINATIONS_CREATE))
        assertFalse(
            "EXAMINATIONS_EDIT must not be auto-granted to all Kader Pemeriksaan.",
            role.defaultPermissions.contains(PosMawarPermission.EXAMINATIONS_EDIT),
        )
    }

    // -------------------------------------------------------------------------
    // 3. Report expansion + Rekap Kunjungan worksheet accuracy & exports
    // -------------------------------------------------------------------------

    @Test
    fun `Report repository and XLSX exporter compute accurate Rekap Kunjungan rules across months categories and genders`() = runBlocking {
        val db = dbManager.hostDatabase
        val now = epochOf(2026, 12, 20)
        val kaderId = "usr-kader-9b"
        db.managementDao().insertUser(
            UserEntity(
                userId = kaderId,
                username = "kader9b",
                fullName = "Kader Sari",
                roleCode = PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
                pinHash = PinHasher.hashPassword("Kader#2026"),
                isActive = true,
                createdAt = now,
                updatedAt = now,
            ),
        )

        db.identityDao().insertFamilyRaw(
            FamilyEntity(
                familyId = "fam-9b",
                headOfFamilyName = "Budi Santoso",
                address = "Jl. Mawar No. 9",
                createdAt = now,
                updatedAt = now,
            ),
        )

        // 3 participants covering Balita (L), Ibu Hamil (P), Unknown Gender + Unclassified Category
        val pBalita = ParticipantEntity(
            participantId = "p-balita",
            familyId = "fam-9b",
            participantCode = "PM-BAL-1",
            fullName = "Rafi Pratama",
            normalizedName = "rafi pratama",
            gender = "L",
            birthDate = "2023-05-10",
            primaryCategory = ParticipantCategory.BALITA.name,
            address = "Jl. Mawar No. 9",
            createdAt = now,
            updatedAt = now,
        )
        val pBumil = ParticipantEntity(
            participantId = "p-bumil",
            familyId = "fam-9b",
            participantCode = "PM-IBU-1",
            fullName = "Siti Rahma",
            normalizedName = "siti rahma",
            gender = "P",
            birthDate = "1996-03-14",
            primaryCategory = ParticipantCategory.IBU_HAMIL.name,
            address = "Jl. Mawar No. 9",
            createdAt = now,
            updatedAt = now,
        )
        val pUnknown = ParticipantEntity(
            participantId = "p-unk",
            familyId = "fam-9b",
            participantCode = "PM-UNK-1",
            fullName = "Warga Tanpa Kategori",
            normalizedName = "warga tanpa kategori",
            gender = "",
            birthDate = "1990-01-01",
            primaryCategory = "KATEGORI_LAMA",
            address = "Jl. Mawar No. 9",
            createdAt = now,
            updatedAt = now,
        )
        db.identityDao().insertParticipantRaw(pBalita)
        db.identityDao().insertParticipantRaw(pBumil)
        db.identityDao().insertParticipantRaw(pUnknown)

        val sessNov = PosyanduSessionEntity(
            sessionId = "sess-nov-26",
            sessionCode = "SES-2026-11",
            title = "Posyandu November 2026",
            sessionDate = "2026-11-15",
            status = DatabaseConstants.SessionStatus.CLOSED,
            createdAt = epochOf(2026, 11, 15),
            updatedAt = epochOf(2026, 11, 15),
        )
        val sessDec = PosyanduSessionEntity(
            sessionId = "sess-dec-26",
            sessionCode = "SES-2026-12",
            title = "Posyandu Desember 2026",
            sessionDate = "2026-12-15",
            status = DatabaseConstants.SessionStatus.OPEN,
            createdAt = epochOf(2026, 12, 15),
            updatedAt = epochOf(2026, 12, 15),
        )
        db.activityDao().insertSession(sessNov)
        db.activityDao().insertSession(sessDec)

        // Visit 1 (Nov): Balita (L) completed
        db.activityDao().insertVisitRaw(
            VisitEntity(
                visitId = "v-nov-1",
                sessionId = sessNov.sessionId,
                participantId = pBalita.participantId,
                categoryAtVisit = ParticipantCategory.BALITA.name,
                queueNumber = 1,
                visitStatus = DatabaseConstants.VisitStatus.COMPLETED,
                currentStage = DatabaseConstants.VisitStage.COMPLETED,
                arrivedAt = epochOf(2026, 11, 15),
                completedAt = epochOf(2026, 11, 15) + 300_000L,
                registeredByUserId = kaderId,
                createdAt = epochOf(2026, 11, 15),
                updatedAt = epochOf(2026, 11, 15),
            ),
        )

        // Visit 2 (Dec): Same Balita (L) with 3 activities -> STILL 1 visit, 1 unique participant across year!
        val decTs = epochOf(2026, 12, 15)
        db.activityDao().insertVisitRaw(
            VisitEntity(
                visitId = "v-dec-1",
                sessionId = sessDec.sessionId,
                participantId = pBalita.participantId,
                categoryAtVisit = ParticipantCategory.BALITA.name,
                queueNumber = 1,
                visitStatus = DatabaseConstants.VisitStatus.COMPLETED,
                currentStage = DatabaseConstants.VisitStage.COMPLETED,
                arrivedAt = decTs,
                completedAt = decTs + 600_000L,
                registeredByUserId = kaderId,
                createdAt = decTs,
                updatedAt = decTs,
            ),
        )
        db.examinationDao().insertMeasurement(
            MeasurementEntity(
                measurementId = "m-dec-1",
                measurementGroupId = "mg-dec-1",
                visitId = "v-dec-1",
                sessionId = sessDec.sessionId,
                participantId = pBalita.participantId,
                measurementType = DatabaseConstants.MeasurementType.WEIGHT_KG,
                valueNumeric = 11.4,
                unit = "kg",
                measuredAt = decTs,
                recordedAt = decTs,
                recordedByUserId = kaderId,
                createdAt = decTs,
                updatedAt = decTs,
            ),
        )
        db.examinationDao().insertExamination(
            ExaminationEntity(
                examinationId = "e-dec-1",
                visitId = "v-dec-1",
                sessionId = sessDec.sessionId,
                participantId = pBalita.participantId,
                examCategory = ParticipantCategory.BALITA.name,
                complaintText = "Sehat",
                examinedAt = decTs,
                examinedByUserId = kaderId,
                createdAt = decTs,
                updatedAt = decTs,
            ),
        )
        db.serviceDao().insertService(
            ServiceEntity(
                serviceId = "s-dec-1",
                visitId = "v-dec-1",
                sessionId = sessDec.sessionId,
                participantId = pBalita.participantId,
                serviceType = "VITAMIN_A",
                serviceName = "Vitamin A",
                serviceStatus = "COMPLETED",
                providedAt = decTs,
                providedByUserId = kaderId,
                createdAt = decTs,
                updatedAt = decTs,
            ),
        )

        // Visit 3 (Dec): Unclassified category + unknown gender (IN_PROGRESS -> actual visit)
        db.activityDao().insertVisitRaw(
            VisitEntity(
                visitId = "v-dec-2",
                sessionId = sessDec.sessionId,
                participantId = pUnknown.participantId,
                categoryAtVisit = "KATEGORI_LAMA",
                queueNumber = 2,
                visitStatus = DatabaseConstants.VisitStatus.IN_PROGRESS,
                currentStage = DatabaseConstants.VisitStage.MEASUREMENT,
                arrivedAt = decTs,
                registeredByUserId = kaderId,
                createdAt = decTs,
                updatedAt = decTs,
            ),
        )

        // Visit 4 (Dec): Cancelled -> MUST be excluded from actual visits
        db.activityDao().insertVisitRaw(
            VisitEntity(
                visitId = "v-dec-cancel",
                sessionId = sessDec.sessionId,
                participantId = pBumil.participantId,
                categoryAtVisit = ParticipantCategory.IBU_HAMIL.name,
                queueNumber = 3,
                visitStatus = DatabaseConstants.VisitStatus.CANCELLED,
                currentStage = DatabaseConstants.VisitStage.REGISTRATION,
                arrivedAt = decTs,
                registeredByUserId = kaderId,
                createdAt = decTs,
                updatedAt = decTs,
            ),
        )

        // Visit 5 (Dec): Registration-only unstarted with 0 activities -> MUST be excluded
        db.activityDao().insertVisitRaw(
            VisitEntity(
                visitId = "v-dec-regonly",
                sessionId = sessDec.sessionId,
                participantId = pBumil.participantId,
                categoryAtVisit = ParticipantCategory.IBU_HAMIL.name,
                queueNumber = 4,
                visitStatus = DatabaseConstants.VisitStatus.REGISTERED,
                currentStage = DatabaseConstants.VisitStage.REGISTRATION,
                arrivedAt = decTs,
                registeredByUserId = kaderId,
                createdAt = decTs,
                updatedAt = decTs,
            ),
        )

        val repo = PosMawarReportRepository(database = db, clock = { now })
        val full = repo.loadReport(
            identity = testIdentity,
            filter = ReportFilterQuery(datePreset = ReportDatePreset.SEMUA, recapYear = 2026),
        )
        val recap = full.visitRecap
        assertNotNull(recap)
        recap!!

        // Total actual visits = 3 (v-nov-1, v-dec-1, v-dec-2); unique participants = 2 (p-balita, p-unk)
        assertEquals(3, recap.totalActualVisits)
        assertEquals(2, recap.totalUniqueParticipants)
        assertEquals(3, recap.totalLinkedActivities) // 1 meas + 1 exam + 1 service on v-dec-1
        assertEquals(1, recap.excludedCancelledCount)
        assertEquals(1, recap.excludedRegistrationOnlyCount)
        assertEquals(1, recap.unknownGenderVisits)
        assertEquals(1, recap.unclassifiedCategoryVisits)

        // Current vs previous month comparison: Dec (2) vs Nov (1) = +1 (+100%)
        assertEquals(1, recap.previousMonthRow?.totalVisits)
        assertEquals(2, recap.currentMonthRow?.totalVisits)
        assertTrue(recap.currentMonthComparisonText.contains("+1"))

        // Annual breakdown has 12 months
        assertEquals(12, recap.annualSummary.monthlyBreakdown.size)
        assertEquals(2026, recap.annualSummary.year)
        assertEquals("Desember 2026", recap.annualSummary.busiestMonthLabel)
        assertEquals(2, recap.annualSummary.busiestMonthVisits)
        assertEquals("November 2026", recap.annualSummary.quietestMonthLabel)
        assertEquals(1, recap.annualSummary.quietestMonthVisits)

        // Category filter works cleanly
        val balitaOnly = repo.loadReport(
            identity = testIdentity,
            filter = ReportFilterQuery(
                datePreset = ReportDatePreset.SEMUA,
                participantCategory = ParticipantCategory.BALITA.name,
            ),
        )
        assertEquals(2, balitaOnly.visitRecap?.totalActualVisits)
        assertEquals(1, balitaOnly.visitRecap?.totalUniqueParticipants)

        // Export XLSX and confirm all 4 worksheets + content
        val xlsxBytes = PosMawarReportExporter.export(full, ReportExportFormat.XLSX)
        val zipEntries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(xlsxBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                zipEntries[entry.name] = String(zis.readBytes(), StandardCharsets.UTF_8)
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val workbook = zipEntries["xl/workbook.xml"].orEmpty()
        assertTrue(workbook.contains("name=\"PENGUKURAN\""))
        assertTrue(workbook.contains("name=\"PELAYANAN\""))
        assertTrue(workbook.contains("name=\"KUNJUNGAN\""))
        assertTrue(workbook.contains("name=\"Rekap Kunjungan\""))

        val recapSheetXml = zipEntries["xl/worksheets/sheet4.xml"].orEmpty()
        assertTrue(recapSheetXml.contains("Rekap Kunjungan Posyandu"))
        assertTrue(recapSheetXml.contains("Posyandu Mawar Melati"))
        assertTrue(recapSheetXml.contains("Tidak Diketahui"))
        assertTrue(recapSheetXml.contains("Tidak Terklasifikasi"))
        assertTrue(recapSheetXml.contains("Desember 2026"))
        assertTrue(recapSheetXml.contains("GRAND TOTAL TAHUN 2026"))

        // CSV & PDF non-empty and carry category filter metadata
        val csvText = String(PosMawarReportExporter.export(balitaOnly, ReportExportFormat.CSV), StandardCharsets.UTF_8)
        assertTrue(csvText.contains("Kategori Peserta:"))
        val pdfBytes = PosMawarReportExporter.export(full, ReportExportFormat.PDF)
        assertTrue(pdfBytes.size > 100)
        assertTrue(String(pdfBytes.copyOfRange(0, 5), StandardCharsets.US_ASCII).startsWith("%PDF-"))
    }

    @Test
    fun `KetuaReportScreen displays category filter, 4-sheet Excel breakdown, and Ekspor Laporan button`() {
        val vm = KetuaReportViewModel(
            dbManager = dbManager,
            clock = { epochOf(2026, 12, 20) },
        )
        composeRule.setContent {
            PosMawarTheme {
                KetuaReportScreen(
                    viewModel = vm,
                    identityData = testIdentity,
                    canViewReports = true,
                    canExportReports = true,
                    onOpenLogin = {},
                    onBack = {},
                )
            }
        }
        runBlocking {
            dbManager.hostDatabase.openHelper.writableDatabase
        }
        val deadline = System.currentTimeMillis() + 5_000L
        while (vm.uiState.value.snapshot == null && vm.uiState.value.errorMessage == null && System.currentTimeMillis() < deadline) {
            composeRule.waitForIdle()
            Thread.sleep(30L)
        }
        assertNotNull("Expected non-null snapshot: ${vm.uiState.value.errorMessage}", vm.uiState.value.snapshot)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ketua_report_list")
            .performScrollToNode(hasTestTag("report_filter_card"))
        composeRule.onNodeWithTag("report_category_dropdown").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("ketua_report_list")
            .performScrollToNode(hasTestTag("report_export_card"))
        composeRule.onNodeWithTag("report_xlsx_sheet_breakdown").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("report_run_export_button").performScrollTo().assertIsDisplayed()
    }
}
