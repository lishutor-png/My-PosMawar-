package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PinHasher
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.model.DeviceMode
import com.example.core.model.ParticipantCategory
import com.example.core.model.PosyanduIdentityData
import com.example.core.reports.PosMawarReportExporter
import com.example.core.reports.PosMawarReportRepository
import com.example.core.reports.ReportDatePreset
import com.example.core.reports.ReportExportFormat
import com.example.core.reports.ReportFilterQuery
import com.example.core.session.ClientSessionRepository
import com.example.core.session.PosyanduSessionManager
import com.example.core.visit.ClientVisitQueueRepository
import com.example.core.visit.VisitQueueManager
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.UserEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.ui.screens.KetuaReportScreen
import com.example.ui.screens.VisitRegistrationScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.KetuaReportViewModel
import com.example.ui.viewmodel.VisitQueueViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarExportAndLayoutAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager

    private val fixedNowMs = 1_765_785_600_000L // 2025-12-15
    private val fixedDateIso: String
        get() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(fixedNowMs))
    private val testIdentity = PosyanduIdentityData(
        namaPosyandu = "Posyandu Mawar Indah",
        namaPengelola = "Ibu Sari",
        kelurahan = "Manyaran",
        kecamatan = "Semarang Barat",
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        hostDbName = "test_export_layout_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
    }

    @After
    fun tearDown() {
        runCatching { dbManager.closeHostDatabase() }
        runCatching { dbManager.clientDatabase.close() }
        runCatching { context.deleteDatabase(hostDbName) }
        runCatching {
            val cacheField = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
            cacheField.isAccessible = true
            (cacheField.get(null) as? MutableMap<*, *>)?.clear()
        }
    }

    private suspend fun seedSampleReportData() {
        val db = dbManager.hostDatabase
        db.managementDao().insertUser(
            UserEntity(
                userId = "u_kader_exp",
                username = "kader_exp",
                fullName = "Siti Rahmawati",
                roleCode = "KADER_PENGUKURAN",
                pinHash = PinHasher.hashPin("135790"),
                createdAt = fixedNowMs,
                updatedAt = fixedNowMs,
            ),
        )
        db.identityDao().insertFamilyRaw(
            FamilyEntity(
                familyId = "fam_exp",
                familyCardNumber = "3374010000000099",
                headOfFamilyName = "Bapak Adi",
                address = "Jl. Melati No. 5",
                createdAt = fixedNowMs,
                updatedAt = fixedNowMs,
            ),
        )
        db.identityDao().insertParticipantRaw(
            ParticipantEntity(
                participantId = "p_exp",
                familyId = "fam_exp",
                participantCode = "PMW-EXP1",
                nikNormalized = "3374011512900099",
                fullName = "Nadia Kusuma Wardhani",
                normalizedName = "nadia kusuma wardhani",
                gender = "P",
                birthDate = "2022-04-12",
                primaryCategory = ParticipantCategory.BALITA.name,
                address = "Jl. Melati No. 5",
                createdAt = fixedNowMs,
                updatedAt = fixedNowMs,
            ),
        )
        db.activityDao().insertSession(
            PosyanduSessionEntity(
                sessionId = "sess_exp",
                sessionCode = "SES-2025-12-A",
                sessionDate = fixedDateIso,
                title = "Sesi Desember Minggu Kedua",
                status = DatabaseConstants.SessionStatus.OPEN,
                openedByUserId = "u_kader_exp",
                createdAt = fixedNowMs,
                updatedAt = fixedNowMs,
            ),
        )
        db.activityDao().insertVisitRaw(
            VisitEntity(
                visitId = "vis_exp",
                sessionId = "sess_exp",
                participantId = "p_exp",
                categoryAtVisit = ParticipantCategory.BALITA.name,
                queueNumber = 1,
                visitStatus = DatabaseConstants.VisitStatus.COMPLETED,
                currentStage = DatabaseConstants.VisitStage.COMPLETED,
                arrivedAt = fixedNowMs,
                registeredByUserId = "u_kader_exp",
                createdByUserId = "u_kader_exp",
                createdAt = fixedNowMs,
                updatedAt = fixedNowMs,
            ),
        )
    }

    @Test
    fun `KetuaReportScreen shows sequential export controls and primary Ekspor Laporan button`() {
        runBlocking { seedSampleReportData() }
        val vm = KetuaReportViewModel(
            dbManager = dbManager,
            clock = { fixedNowMs },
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
        composeRule.waitUntil(5_000L) { vm.uiState.value.snapshot != null && !vm.uiState.value.isLoading }
        composeRule.waitForIdle()

        // Step 1 & 2: filter card
        composeRule.onNodeWithTag("ketua_report_list").performScrollToNode(hasTestTag("report_filter_card"))
        composeRule.onNodeWithText("1. Periode Laporan").assertIsDisplayed()
        composeRule.onNodeWithText("2. Filter Data").assertIsDisplayed()

        // Step 3, 4 & 5: format selection -> summary -> primary action button
        composeRule.onNodeWithTag("ketua_report_list").performScrollToNode(hasTestTag("report_export_card"))
        composeRule.onNodeWithText("3. Pilih Format File").assertIsDisplayed()
        composeRule.onNodeWithTag("report_export_xlsx_button").assertIsDisplayed()
        composeRule.onNodeWithTag("report_export_csv_button").assertIsDisplayed()
        composeRule.onNodeWithTag("report_export_pdf_button").assertIsDisplayed()
        composeRule.onNodeWithTag("report_export_summary_box").assertIsDisplayed()
        composeRule.onNodeWithTag("report_run_export_button").assertIsDisplayed()

        // Switching format updates selected state and button label
        composeRule.onNodeWithTag("report_export_csv_button").performClick()
        assertEquals(ReportExportFormat.CSV, vm.uiState.value.selectedExportFormat)
        composeRule.onNodeWithText("Ekspor Laporan — CSV (.csv)").assertIsDisplayed()

        composeRule.onNodeWithTag("report_export_pdf_button").performClick()
        assertEquals(ReportExportFormat.PDF, vm.uiState.value.selectedExportFormat)
        composeRule.onNodeWithText("Ekspor Laporan — PDF (.pdf)").assertIsDisplayed()

        // Clicking primary button opens confirmation dialog when real rows exist
        composeRule.onNodeWithTag("report_run_export_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("report_confirm_export_button").assertIsDisplayed()
        assertEquals(ReportExportFormat.PDF, vm.uiState.value.pendingExportFormat)
    }

    @Test
    fun `KetuaReportScreen blocks empty export with clear validation message`() {
        val vm = KetuaReportViewModel(
            dbManager = dbManager,
            clock = { fixedNowMs },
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
        val deadline2 = System.currentTimeMillis() + 5_000L
        while (vm.uiState.value.snapshot == null && vm.uiState.value.errorMessage == null && System.currentTimeMillis() < deadline2) {
            composeRule.waitForIdle()
            Thread.sleep(30L)
        }
        assertNull("Unexpected load error: ${vm.uiState.value.errorMessage}", vm.uiState.value.errorMessage)
        assertNotNull("Expected non-null empty snapshot after loading", vm.uiState.value.snapshot)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("ketua_report_list").performScrollToNode(hasTestTag("report_run_export_button"))
        composeRule.onNodeWithTag("report_run_export_button").performClick()
        composeRule.waitForIdle()

        assertNull("Preview dialog must not open for empty data", vm.uiState.value.pendingExportFormat)
        assertNotNull("Validation error message must appear for empty export", vm.uiState.value.errorMessage)
        composeRule.onNodeWithTag("ketua_report_list").performScrollToNode(hasTestTag("report_error_banner"))
        composeRule.onNodeWithTag("report_error_banner").assertIsDisplayed()
    }

    @Test
    fun `All three export formats generate valid non-empty bytes and write to destination`() {
        val snap = runBlocking {
            seedSampleReportData()
            val repo = PosMawarReportRepository(dbManager.hostDatabase, clock = { fixedNowMs })
            repo.loadReport(testIdentity, ReportFilterQuery(datePreset = ReportDatePreset.SEMUA))
        }
        assertTrue("Expected real rows from Host DB", snap.rows.isNotEmpty())

        // 1. XLSX (ZIP signature PK\x03\x04)
        val xlsxBytes = PosMawarReportExporter.export(snap, ReportExportFormat.XLSX)
        assertTrue("XLSX must be non-empty", xlsxBytes.size > 100)
        assertEquals('P'.code.toByte(), xlsxBytes[0])
        assertEquals('K'.code.toByte(), xlsxBytes[1])
        assertTrue(PosMawarReportExporter.suggestedFileName(snap, ReportExportFormat.XLSX).endsWith(".xlsx"))

        // 2. CSV (contains participant name & header)
        val csvBytes = PosMawarReportExporter.export(snap, ReportExportFormat.CSV)
        val csvText = csvBytes.toString(StandardCharsets.UTF_8)
        assertTrue("CSV must be non-empty", csvBytes.isNotEmpty())
        assertTrue("CSV must include participant name", csvText.contains("Nadia Kusuma Wardhani"))
        assertTrue(PosMawarReportExporter.suggestedFileName(snap, ReportExportFormat.CSV).endsWith(".csv"))

        // 3. PDF (%PDF- signature)
        val pdfBytes = PosMawarReportExporter.export(snap, ReportExportFormat.PDF)
        val pdfHeader = String(pdfBytes.copyOfRange(0, minOf(5, pdfBytes.size)), StandardCharsets.US_ASCII)
        assertTrue("PDF must be non-empty", pdfBytes.size > 50)
        assertEquals("%PDF-", pdfHeader)
        assertTrue(PosMawarReportExporter.suggestedFileName(snap, ReportExportFormat.PDF).endsWith(".pdf"))

        // Verify real write + FileProvider share intent via KetuaReportViewModel
        val vm = KetuaReportViewModel(dbManager = dbManager, clock = { fixedNowMs })
        vm.refresh(testIdentity)
        val deadline3a = System.currentTimeMillis() + 5_000L
        while (vm.uiState.value.snapshot == null && vm.uiState.value.errorMessage == null && System.currentTimeMillis() < deadline3a) {
            composeRule.waitForIdle()
            Thread.sleep(30L)
        }
        assertNotNull("Refresh failed: ${vm.uiState.value.errorMessage}", vm.uiState.value.snapshot)

        val targetFile = File(context.cacheDir, "test_export_out.csv")
        val targetUri = Uri.fromFile(targetFile)
        vm.writeExportToUri(context, targetUri, ReportExportFormat.CSV)
        val deadline3b = System.currentTimeMillis() + 5_000L
        while ((vm.uiState.value.isExporting || (vm.uiState.value.lastExportedFileName == null && vm.uiState.value.errorMessage == null)) && System.currentTimeMillis() < deadline3b) {
            composeRule.waitForIdle()
            Thread.sleep(30L)
        }
        assertNull("Export error: ${vm.uiState.value.errorMessage}", vm.uiState.value.errorMessage)
        assertNotNull("Export fileName must be populated", vm.uiState.value.lastExportedFileName)

        assertTrue("Target file must exist and contain bytes", targetFile.exists() && targetFile.length() > 0L)
        assertEquals(ReportExportFormat.CSV, vm.uiState.value.lastExportedFormat)
        assertTrue(vm.uiState.value.lastExportedRowCount > 0)

        val shareIntent = vm.buildShareIntent(context)
        assertNotNull("Share intent must be created after export succeeds", shareIntent)
        assertEquals(Intent.ACTION_SEND, shareIntent!!.action)
        assertEquals(ReportExportFormat.CSV.mimeType, shareIntent.type)
        assertTrue((shareIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        targetFile.delete()
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    fun `VisitRegistrationScreen renders unclipped buttons and preserves full long QR token on narrow width and large font`() {
        val longQrToken = "POSMAWAR:PID:88f4c1d2-77ab-4c99-a011-223344556677-verify2"
        val longParticipantName = "Muhammad Alfarizi Pratama Kusumaningrat"

        val vm = runBlocking {
            val authMgr = UserAuthAccountManager(
                databaseController = dbManager,
                hostDeviceIdProvider = { "host_test_dev" },
                clock = { fixedNowMs },
            )
            authMgr.bootstrapInitialKetua("ketua_vr", "Ketua Posyandu", "135790")
            val login = authMgr.loginUser(
                username = "ketua_vr",
                pin = "135790",
                deviceId = "host_test_dev",
                authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            ) as UserLoginOutcome.Success

            val sessionMgr = PosyanduSessionManager(
                databaseController = dbManager,
                userAuthManager = authMgr,
                clock = { fixedNowMs },
            )
            val visitMgr = VisitQueueManager(
                databaseController = dbManager,
                userAuthManager = authMgr,
                clock = { fixedNowMs },
            )
            val db = dbManager.hostDatabase
            db.identityDao().insertFamilyRaw(
                FamilyEntity(
                    familyId = "fam_vr",
                    familyCardNumber = "3374010000000077",
                    headOfFamilyName = "Keluarga Pratama",
                    address = "Jl. Kenanga 10",
                    createdAt = fixedNowMs,
                    updatedAt = fixedNowMs,
                ),
            )
            db.identityDao().insertParticipantRaw(
                ParticipantEntity(
                    participantId = "p_vr_long",
                    familyId = "fam_vr",
                    participantCode = "PMW-LONG99",
                    nikNormalized = "3374011512900077",
                    fullName = longParticipantName,
                    normalizedName = longParticipantName.lowercase(Locale.ROOT),
                    gender = "L",
                    birthDate = "2023-01-20",
                    primaryCategory = ParticipantCategory.BALITA.name,
                    address = "Jl. Kenanga 10",
                    createdAt = fixedNowMs,
                    updatedAt = fixedNowMs,
                ),
            )
            db.identityDao().insertParticipantQr(
                ParticipantQrEntity(
                    qrId = "qr_vr_long",
                    participantId = "p_vr_long",
                    qrToken = longQrToken,
                    isActive = true,
                    issuedAt = fixedNowMs,
                    createdAt = fixedNowMs,
                    updatedAt = fixedNowMs,
                ),
            )
            db.activityDao().insertSession(
                PosyanduSessionEntity(
                    sessionId = "sess_vr",
                    sessionCode = "SES-2025-12-B",
                    sessionDate = fixedDateIso,
                    title = "Posyandu Mawar Indah — Desember 2025",
                    status = DatabaseConstants.SessionStatus.OPEN,
                    openedByUserId = login.user.userId,
                    createdAt = fixedNowMs,
                    updatedAt = fixedNowMs,
                ),
            )

            val viewModel = VisitQueueViewModel(
                hostVisitQueueManager = visitMgr,
                hostSessionManager = sessionMgr,
                clientVisitQueueRepository = ClientVisitQueueRepository(context),
                clientSessionRepository = ClientSessionRepository(context),
                localSessionStore = ClientUserSessionStore(context),
            )
            viewModel.syncEnvironment(
                mode = DeviceMode.HOST,
                userSession = ActiveUserSessionSnapshot(
                    sessionToken = login.sessionToken,
                    sessionId = login.session.sessionId,
                    userId = login.user.userId,
                    username = login.user.username,
                    fullName = login.user.fullName,
                    nickname = login.user.nickname,
                    phoneNumber = login.user.phoneNumber,
                    roleCode = login.user.roleCode,
                    roleDisplayName = "Ketua Posyandu",
                    hierarchyLevel = login.permissions.hierarchyLevel,
                    effectivePermissions = setOf(
                        PosMawarPermission.VISITS_VIEW.code,
                        PosMawarPermission.VISITS_REGISTER.code,
                        PosMawarPermission.QUEUES_VIEW.code,
                    ),
                    boundDeviceId = "host_test_dev",
                    authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
                    issuedAtEpochMs = fixedNowMs,
                    lastActivityAtEpochMs = fixedNowMs,
                    idleTimeoutMs = 30 * 60 * 1000L,
                    expiresAtEpochMs = fixedNowMs + 8 * 60 * 60 * 1000L,
                    mustChangePassword = false,
                ),
            )
            viewModel.updateLookupQuery(longQrToken)
            viewModel
        }

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f),
            ) {
                PosMawarTheme {
                    Box(modifier = Modifier.width(360.dp)) {
                        VisitRegistrationScreen(
                            viewModel = vm,
                            sessionId = "sess_vr",
                            onOpenVisitDetail = {},
                            onOpenVisitList = {},
                            onOpenQueues = {},
                            onOpenUserLogin = {},
                            onBack = {},
                        )
                    }
                }
            }
        }

        val deadline4 = System.currentTimeMillis() + 5_000L
        while ((vm.uiState.value.selectedSessionId != "sess_vr" || vm.uiState.value.lookupCandidates.isEmpty()) && vm.uiState.value.errorMessage == null && System.currentTimeMillis() < deadline4) {
            composeRule.waitForIdle()
            Thread.sleep(30L)
        }
        assertNull("Unexpected VisitRegistration error: ${vm.uiState.value.errorMessage}", vm.uiState.value.errorMessage)
        assertTrue(
            "Expected session=sess_vr & candidates non-empty, got session=${vm.uiState.value.selectedSessionId}, candidates=${vm.uiState.value.lookupCandidates.size}, loading=${vm.uiState.value.isLoading}, searching=${vm.uiState.value.isSearchingParticipants}",
            vm.uiState.value.selectedSessionId == "sess_vr" && vm.uiState.value.lookupCandidates.isNotEmpty(),
        )
        composeRule.waitForIdle()

        // Full QR token must remain completely intact (not truncated)
        assertEquals(longQrToken, vm.uiState.value.lookupQuery)

        // Key action buttons must be visible and meet minimum 48dp height without clipping
        listOf(
            "reg_open_visit_list_button",
            "reg_open_queues_button",
            "toggle_visit_qr_camera_button",
            "visit_registration_search_button",
            "visit_register_direct_qr_button",
        ).forEach { tag ->
            composeRule.onNodeWithTag("visit_registration_list").performScrollToNode(hasTestTag(tag))
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(
                "Button $tag height should be >= 48.dp, got ${bounds.bottom - bounds.top}",
                (bounds.bottom - bounds.top) >= 48.dp,
            )
        }

        // Scroll to candidate card with long participant name & QR COCOK badge
        composeRule.onNodeWithTag("visit_registration_list")
            .performScrollToNode(hasTestTag("lookup_candidate_card_PMW-LONG99"))
        composeRule.onNodeWithText(longParticipantName).assertIsDisplayed()
        composeRule.onNodeWithText("QR COCOK").assertIsDisplayed()
        composeRule.onNodeWithTag("visit_registration_list")
            .performScrollToNode(hasTestTag("register_participant_button_PMW-LONG99"))
        composeRule.onNodeWithTag("register_participant_button_PMW-LONG99").assertIsDisplayed()
    }
}
