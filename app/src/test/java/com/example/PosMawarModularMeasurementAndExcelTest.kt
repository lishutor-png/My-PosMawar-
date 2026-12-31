package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.AllowedKaderRoleOption
import com.example.core.auth.KaderWorkModule
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.measurement.MeasurementManager
import com.example.core.model.ParticipantCategory
import com.example.core.model.PosyanduIdentityData
import com.example.core.pairing.ClientPairingUiSnapshot
import com.example.core.reports.PosMawarReportExporter
import com.example.core.reports.PosMawarReportRepository
import com.example.core.reports.ReportDatePreset
import com.example.core.reports.ReportExportFormat
import com.example.core.reports.ReportFilterQuery
import com.example.core.sync.ClientConnectionSnapshot
import com.example.core.sync.ClientConnectionState
import com.example.core.sync.SyncQueueCounts
import com.example.core.sync.SyncStatusSnapshot
import com.example.core.visit.VisitQueueManager
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.ui.components.measurement.HeadCircumferenceMeasurementSpec
import com.example.ui.components.measurement.HeightMeasurementSpec
import com.example.ui.components.measurement.SingleMeasurementValidation
import com.example.ui.components.measurement.WeightMeasurementSpec
import com.example.ui.screens.KaderHubScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.UserAuthUiState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarModularMeasurementAndExcelTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var authManager: UserAuthAccountManager
    private lateinit var visitQueueManager: VisitQueueManager
    private lateinit var measurementManager: MeasurementManager

    private val nowMs = 1_765_785_600_000L
    private val hostDeviceId = "dev_host_mod_test"
    private val testIdentity = PosyanduIdentityData(
        namaPosyandu = "Posyandu Mawar Melati",
        namaPengelola = "Ibu Dewi",
        kelurahan = "Kelurahan Mawar",
        kecamatan = "Semarang Barat",
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        hostDbName = "test_modular_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        authManager = UserAuthAccountManager(
            databaseController = dbManager,
            hostDeviceIdProvider = { hostDeviceId },
            clock = { nowMs },
        )
        visitQueueManager = VisitQueueManager(dbManager, authManager, clock = { nowMs })
        measurementManager = MeasurementManager(dbManager, authManager, visitQueueManager, clock = { nowMs })
    }

    @After
    fun tearDown() {
        runCatching { dbManager.closeHostDatabase() }
        runCatching { dbManager.clientDatabase.close() }
        runCatching { context.deleteDatabase(hostDbName) }
    }

    private suspend fun seedKetuaSessionAndVisit(): Triple<String, String, String> {
        val db = dbManager.hostDatabase
        val pin = "123456"
        val ketuaUser = authManager.bootstrapInitialKetua(
            username = "ketua_mod",
            fullName = "Ibu Ketua Uji",
            pin = pin,
        )
        val login = authManager.loginUser(
            username = "ketua_mod",
            pin = pin,
            deviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Success
        val token = login.sessionToken

        val family = FamilyEntity(
            familyId = "fam_mod_1",
            familyCardNumber = "3374010000000099",
            headOfFamilyName = "Pak Budi",
            address = "Jl. Mawar No. 1",
            createdAt = nowMs,
            updatedAt = nowMs,
        )
        db.identityDao().insertFamilyRaw(family)
        val participant = ParticipantEntity(
            participantId = "psr_mod_1",
            familyId = family.familyId,
            participantCode = "PMW-MOD-01",
            fullName = "Bintang Kecil",
            normalizedName = "bintang kecil",
            primaryCategory = ParticipantCategory.BALITA.name,
            gender = "L",
            birthDate = "2024-06-15",
            address = "Jl. Mawar No. 1",
            createdAt = nowMs,
            updatedAt = nowMs,
        )
        db.identityDao().insertParticipantRaw(participant)
        val session = PosyanduSessionEntity(
            sessionId = "ses_mod_1",
            sessionCode = "SES-MOD-01",
            title = "Posyandu Desember",
            sessionDate = "2025-12-15",
            status = DatabaseConstants.SessionStatus.OPEN,
            createdAt = nowMs,
            updatedAt = nowMs,
            openedByUserId = ketuaUser.user.userId,
        )
        db.activityDao().insertSession(session)
        val visit = VisitEntity(
            visitId = "vis_mod_1",
            sessionId = session.sessionId,
            participantId = participant.participantId,
            categoryAtVisit = ParticipantCategory.BALITA.name,
            queueNumber = 1,
            visitStatus = DatabaseConstants.VisitStatus.IN_PROGRESS,
            currentStage = DatabaseConstants.VisitStage.MEASUREMENT,
            arrivedAt = nowMs,
            registeredByUserId = ketuaUser.user.userId,
            notes = "Kunjungan rutin bulanan",
            createdAt = nowMs,
            updatedAt = nowMs,
            createdByUserId = ketuaUser.user.userId,
        )
        db.activityDao().insertVisitRaw(visit)
        return Triple(token, participant.participantId, visit.visitId)
    }

    @Test
    fun `standalone measurement validators accept Indonesian comma decimals and reject invalid ranges`() {
        val validH = HeightMeasurementSpec.validate("75,5")
        assertTrue(validH is SingleMeasurementValidation.Valid)
        assertEquals(75.5, (validH as SingleMeasurementValidation.Valid).value, 0.001)
        assertTrue(HeightMeasurementSpec.validate("12") is SingleMeasurementValidation.Invalid)
        assertTrue(HeightMeasurementSpec.validate("300") is SingleMeasurementValidation.Invalid)
        assertTrue(HeightMeasurementSpec.validate("") is SingleMeasurementValidation.Invalid)

        val validW = WeightMeasurementSpec.validate("9,8")
        assertTrue(validW is SingleMeasurementValidation.Valid)
        assertEquals(9.8, (validW as SingleMeasurementValidation.Valid).value, 0.001)
        assertTrue(WeightMeasurementSpec.validate("0.1") is SingleMeasurementValidation.Invalid)
        assertTrue(WeightMeasurementSpec.validate("400") is SingleMeasurementValidation.Invalid)

        val validHc = HeadCircumferenceMeasurementSpec.validate("46.2")
        assertTrue(validHc is SingleMeasurementValidation.Valid)
        assertEquals(46.2, (validHc as SingleMeasurementValidation.Valid).value, 0.001)
        assertTrue(HeadCircumferenceMeasurementSpec.validate("10") is SingleMeasurementValidation.Invalid)
        assertTrue(HeadCircumferenceMeasurementSpec.validate("99") is SingleMeasurementValidation.Invalid)
    }

    @Test
    fun `saveSingleMeasurement saves Height Weight and HeadCircumference independently without overwriting`() = runBlocking {
        val (token, participantId, visitId) = seedKetuaSessionAndVisit()

        measurementManager.saveSingleMeasurement(
            actorSessionToken = token,
            visitId = visitId,
            measurementType = DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM,
            valueNumeric = 75.5,
            unit = "cm",
            notes = "Pengukuran TB berdiri",
        )
        measurementManager.saveSingleMeasurement(
            actorSessionToken = token,
            visitId = visitId,
            measurementType = DatabaseConstants.MeasurementType.WEIGHT_KG,
            valueNumeric = 9.8,
            unit = "kg",
        )
        measurementManager.saveSingleMeasurement(
            actorSessionToken = token,
            visitId = visitId,
            measurementType = DatabaseConstants.MeasurementType.HEAD_CIRCUMFERENCE_CM,
            valueNumeric = 46.2,
            unit = "cm",
        )

        // Update only height — weight and head circumference MUST stay untouched!
        measurementManager.saveSingleMeasurement(
            actorSessionToken = token,
            visitId = visitId,
            measurementType = DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM,
            valueNumeric = 76.0,
            unit = "cm",
        )

        val histories = measurementManager.getParticipantSingleMeasurementHistories(token, participantId)
        assertEquals(1, histories.heightHistory.size)
        assertEquals(76.0, histories.heightHistory.first().valueNumeric, 0.001)
        assertEquals(1, histories.weightHistory.size)
        assertEquals(9.8, histories.weightHistory.first().valueNumeric, 0.001)
        assertEquals(1, histories.headCircumferenceHistory.size)
        assertEquals(46.2, histories.headCircumferenceHistory.first().valueNumeric, 0.001)

        // Confirm DB version unchanged (Host DB v14)
        assertEquals(14, DatabaseConstants.HOST_DATABASE_VERSION)
    }

    @Test
    fun `XLSX export creates 4 separate unmixed worksheets PENGUKURAN PELAYANAN KUNJUNGAN Rekap Kunjungan with blank missing cells`() = runBlocking {
        val (token, participantId, visitId) = seedKetuaSessionAndVisit()
        val user = dbManager.hostDatabase.managementDao().getAllNonDeletedUsers().first()
        // Save ONLY height & weight — leave head circumference & LiLA missing (must be blank "")
        measurementManager.saveSingleMeasurement(
            actorSessionToken = token,
            visitId = visitId,
            measurementType = DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM,
            valueNumeric = 75.5,
            unit = "cm",
        )
        measurementManager.saveSingleMeasurement(
            actorSessionToken = token,
            visitId = visitId,
            measurementType = DatabaseConstants.MeasurementType.WEIGHT_KG,
            valueNumeric = 9.8,
            unit = "kg",
        )
        dbManager.hostDatabase.examinationDao().insertService(
            ServiceEntity(
                serviceId = "svc_mod_1",
                visitId = visitId,
                participantId = participantId,
                sessionId = "ses_mod_1",
                serviceType = "VITAMIN",
                serviceName = "Vitamin A Biru",
                serviceStatus = "PROVIDED",
                providedAt = nowMs,
                providedByUserId = user.userId,
                notes = "Dosis 1 kapsul",
                createdAt = nowMs,
                updatedAt = nowMs,
                createdByUserId = user.userId,
            ),
        )

        val repo = PosMawarReportRepository(dbManager.hostDatabase, clock = { nowMs })
        val snapshot = repo.loadReport(testIdentity, ReportFilterQuery(datePreset = ReportDatePreset.SEMUA))

        assertEquals(1, snapshot.measurementExportRows.size)
        assertEquals("75.5", snapshot.measurementExportRows.first().heightCm)
        assertEquals("9.8", snapshot.measurementExportRows.first().weightKg)
        assertEquals("", snapshot.measurementExportRows.first().headCircumferenceCm)
        assertEquals("", snapshot.measurementExportRows.first().lilaCm)
        assertEquals(1, snapshot.serviceExportRows.size)
        assertEquals(1, snapshot.visitExportRows.size)

        val xlsxBytes = PosMawarReportExporter.export(snapshot, ReportExportFormat.XLSX)
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(xlsxBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entries[entry.name] = zis.readBytes().toString(StandardCharsets.UTF_8)
                zis.closeEntry()
            }
        }
        val workbookXml = entries["xl/workbook.xml"].orEmpty()
        assertTrue(workbookXml.contains("name=\"PENGUKURAN\""))
        assertTrue(workbookXml.contains("name=\"PELAYANAN\""))
        assertTrue(workbookXml.contains("name=\"KUNJUNGAN\""))
        assertTrue(workbookXml.contains("name=\"Rekap Kunjungan\""))
        val sheetCount = Regex("<sheet ").findAll(workbookXml).count()
        assertEquals(4, sheetCount)

        val sheet1 = entries["xl/worksheets/sheet1.xml"].orEmpty()
        val sheet2 = entries["xl/worksheets/sheet2.xml"].orEmpty()
        val sheet3 = entries["xl/worksheets/sheet3.xml"].orEmpty()
        val sheet4 = entries["xl/worksheets/sheet4.xml"].orEmpty()

        // PENGUKURAN has height & weight, NOT service name
        assertTrue(sheet1.contains("75.5"))
        assertTrue(sheet1.contains("9.8"))
        assertFalse(sheet1.contains("Vitamin A Biru"))

        // PELAYANAN has service name, NOT height measurement
        assertTrue(sheet2.contains("Vitamin A Biru"))
        assertFalse(sheet2.contains("75.5"))

        // KUNJUNGAN has queue #1 & visit notes, NOT service name
        assertTrue(sheet3.contains("#1"))
        assertTrue(sheet3.contains("Kunjungan rutin bulanan"))
        assertFalse(sheet3.contains("Vitamin A Biru"))

        // Rekap Kunjungan has recap summary header
        assertTrue(sheet4.contains("Rekap Kunjungan Posyandu"))
    }

    @Test
    fun `KaderHubScreen renders 4 distinct tabs Pengukuran Pemeriksaan Layanan Kunjungan and switches content cleanly`() {
        val allRoles = listOf(
            AllowedKaderRoleOption("PENGUKURAN", "Pengukuran", "Ukur BB/TB/LK", "KADER_PENGUKURAN", "Kader Pengukuran"),
            AllowedKaderRoleOption("PEMERIKSAAN", "Pemeriksaan", "Keluhan & pengamatan", "KADER_PEMERIKSAAN", "Kader Pemeriksaan"),
            AllowedKaderRoleOption("PELAYANAN", "Layanan", "Layanan Posyandu", "KADER_LAYANAN", "Kader Layanan"),
            AllowedKaderRoleOption("PENDAFTARAN", "Pendaftaran", "Pendaftaran kunjungan", "KADER_PENDAFTARAN", "Kader Pendaftaran"),
        )
        val session = ActiveUserSessionSnapshot(
            sessionToken = "tok_test",
            sessionId = "sid_test",
            userId = "u_kader",
            username = "kader1",
            fullName = "Kader Siti",
            nickname = "Siti",
            phoneNumber = null,
            roleCode = "KADER",
            roleDisplayName = "Kader",
            hierarchyLevel = 2,
            effectivePermissions = setOf(
                PosMawarPermission.MEASUREMENTS_CREATE.code,
                PosMawarPermission.EXAMINATIONS_CREATE.code,
                PosMawarPermission.SERVICES_VIEW.code,
                PosMawarPermission.VISITS_REGISTER.code,
                PosMawarPermission.PARTICIPANTS_VIEW.code,
            ),
            boundDeviceId = "dev_1",
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            issuedAtEpochMs = nowMs,
            lastActivityAtEpochMs = nowMs,
            idleTimeoutMs = 1_800_000L,
            expiresAtEpochMs = nowMs + 3_600_000L,
        )
        composeRule.setContent {
            PosMawarTheme {
                KaderHubScreen(
                    identityData = testIdentity,
                    pairingState = ClientPairingUiSnapshot(isPaired = true, hostName = "Host Posyandu"),
                    authState = UserAuthUiState(activeSession = session, allowedKaderRoles = allRoles),
                    syncStatus = SyncStatusSnapshot(
                        connection = ClientConnectionSnapshot(connectionState = ClientConnectionState.ONLINE),
                        counts = SyncQueueCounts(),
                    ),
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
                )
            }
        }
        composeRule.onNodeWithTag("kader_tab_pengukuran").assertIsDisplayed()
        composeRule.onNodeWithTag("kader_tab_pemeriksaan").assertIsDisplayed()
        composeRule.onNodeWithTag("kader_tab_pelayanan").assertIsDisplayed()
        composeRule.onNodeWithTag("kader_tab_kunjungan").assertIsDisplayed()

        // Default tab: Pengukuran
        composeRule.onNodeWithTag("kader_hub_list").performScrollToNode(hasTestTag("kader_role_card_pengukuran"))
        composeRule.onNodeWithTag("kader_role_card_pengukuran").assertIsDisplayed()

        // Switch to Pemeriksaan
        composeRule.onNodeWithTag("kader_tab_pemeriksaan").performClick()
        composeRule.onNodeWithTag("kader_hub_list").performScrollToNode(hasTestTag("kader_role_card_pemeriksaan"))
        composeRule.onNodeWithTag("kader_role_card_pemeriksaan").assertIsDisplayed()
        assertTrue(composeRule.onAllNodes(hasTestTag("kader_role_card_pengukuran")).fetchSemanticsNodes().isEmpty())

        // Switch to Layanan
        composeRule.onNodeWithTag("kader_tab_pelayanan").performClick()
        composeRule.onNodeWithTag("kader_hub_list").performScrollToNode(hasTestTag("kader_role_card_pelayanan"))
        composeRule.onNodeWithTag("kader_role_card_pelayanan").assertIsDisplayed()
        assertTrue(composeRule.onAllNodes(hasTestTag("kader_role_card_pemeriksaan")).fetchSemanticsNodes().isEmpty())

        // Switch to Kunjungan
        composeRule.onNodeWithTag("kader_tab_kunjungan").performClick()
        composeRule.onNodeWithTag("kader_hub_list").performScrollToNode(hasTestTag("kader_role_card_pendaftaran"))
        composeRule.onNodeWithTag("kader_role_card_pendaftaran").assertIsDisplayed()
        assertTrue(composeRule.onAllNodes(hasTestTag("kader_role_card_pelayanan")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `naming consistency uses Layanan in KaderWorkModule`() {
        assertEquals("Layanan", KaderWorkModule.PELAYANAN.title)
        assertTrue(KaderWorkModule.PELAYANAN.subtitle.contains("layanan"))
        assertFalse(KaderWorkModule.PELAYANAN.subtitle.contains("pelayanan"))
    }
}
