package com.example

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.AllowedKaderRoleOption
import com.example.core.auth.PinHasher
import com.example.core.auth.PosMawarPermission
import com.example.core.datatransfer.XlsxCodec
import com.example.core.hostserver.LocalHostAuthGuard
import com.example.core.model.ParticipantCategory
import com.example.core.model.PosyanduIdentityData
import com.example.core.pairing.ClientPairingUiSnapshot
import com.example.core.reports.PosMawarReportExporter
import com.example.core.reports.PosMawarReportRepository
import com.example.core.reports.ReportActivityType
import com.example.core.reports.ReportDatePreset
import com.example.core.reports.ReportExportFormat
import com.example.core.reports.ReportFilterQuery
import com.example.core.hostserver.HostServerConstants
import com.example.core.sync.ClientConnectionSnapshot
import com.example.core.sync.ClientConnectionState
import com.example.core.sync.MutationSyncState
import com.example.core.sync.SyncQueueCounts
import com.example.core.sync.SyncStatusSnapshot
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.ExaminationEntity
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.FollowUpEntity
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.ReferralEntity
import com.example.data.local.host.entity.ServiceDetailEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.local.host.entity.UserEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.ui.screens.KaderHubScreen
import com.example.ui.screens.KetuaHubScreen
import com.example.ui.screens.KetuaReportScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.theme.PosMawarTypography
import com.example.ui.theme.PosMawarWhite
import com.example.ui.viewmodel.KetuaReportViewModel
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
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage10AuditReportExportTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager

    private val fixedNowMs = 1_765_785_600_000L // 2025-12-15 08:00 UTC approx
    private val fixedDateIso: String
        get() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(fixedNowMs))
    private val secretPinHash = PinHasher.hashPin("987654")
    private val testNik = "3374011512900001"
    private val testIdentity = PosyanduIdentityData(
        namaPosyandu = "Posyandu Mawar Indah",
        namaPengelola = "Ibu Sari",
        kelurahan = "Kelurahan Manyaran",
        kecamatan = "Semarang Barat",
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        hostDbName = "test_stage10_host_${UUID.randomUUID()}.db"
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
    }

    private suspend fun seedSampleActivityData() {
        val db = dbManager.hostDatabase
        val userKader1 = UserEntity(
            userId = "u_kader_1",
            username = "kader_rani",
            fullName = "Rani Wijaya",
            roleCode = "KADER_PENGUKURAN",
            pinHash = secretPinHash,
            createdAt = fixedNowMs,
            updatedAt = fixedNowMs,
        )
        val userKader2 = UserEntity(
            userId = "u_kader_2",
            username = "kader_budi",
            fullName = "Budi Santoso",
            roleCode = "KADER_PELAYANAN",
            pinHash = secretPinHash,
            createdAt = fixedNowMs,
            updatedAt = fixedNowMs,
        )
        db.managementDao().insertUser(userKader1)
        db.managementDao().insertUser(userKader2)

        val family = FamilyEntity(
            familyId = "fam_1",
            familyCardNumber = "3374010000000001",
            headOfFamilyName = "Hendra Pratama",
            address = "Jl. Mawar No. 12",
            createdAt = fixedNowMs,
            updatedAt = fixedNowMs,
        )
        db.identityDao().insertFamilyRaw(family)

        val participant = ParticipantEntity(
            participantId = "p_1",
            familyId = "fam_1",
            participantCode = "PMW-0001",
            nikNormalized = testNik,
            fullName = "Ayu Lestari",
            normalizedName = "ayu lestari",
            gender = "P",
            birthDate = "2023-06-10",
            primaryCategory = ParticipantCategory.BALITA.name,
            address = "Jl. Mawar No. 12",
            createdAt = fixedNowMs,
            updatedAt = fixedNowMs,
        )
        db.identityDao().insertParticipantRaw(participant)

        val session = PosyanduSessionEntity(
            sessionId = "sess_1",
            sessionCode = "SES-2025-12",
            sessionDate = fixedDateIso,
            title = "Posyandu Rutin Desember",
            status = DatabaseConstants.SessionStatus.OPEN,
            openedByUserId = "u_kader_1",
            createdAt = fixedNowMs,
            updatedAt = fixedNowMs,
        )
        db.activityDao().insertSession(session)

        val visit = VisitEntity(
            visitId = "vis_1",
            sessionId = "sess_1",
            participantId = "p_1",
            categoryAtVisit = ParticipantCategory.BALITA.name,
            queueNumber = 1,
            visitStatus = DatabaseConstants.VisitStatus.COMPLETED,
            currentStage = DatabaseConstants.VisitStage.COMPLETED,
            arrivedAt = fixedNowMs,
            registeredByUserId = "u_kader_1",
            createdByUserId = "u_kader_1",
            createdAt = fixedNowMs,
            updatedAt = fixedNowMs,
        )
        db.activityDao().insertVisitRaw(visit)

        // Two measurement rows sharing one measurementGroupId -> must appear as 1 grouped PENGUKURAN row
        db.examinationDao().insertMeasurement(
            MeasurementEntity(
                measurementId = "m_1",
                visitId = "vis_1",
                participantId = "p_1",
                sessionId = "sess_1",
                measurementGroupId = "mgrp_1",
                measurementType = "WEIGHT",
                valueNumeric = 11.4,
                unit = "kg",
                recordedAt = fixedNowMs,
                measuredAt = fixedNowMs,
                recordedByUserId = "u_kader_1",
                createdByUserId = "u_kader_1",
                createdAt = fixedNowMs,
                updatedAt = fixedNowMs,
            ),
        )
        db.examinationDao().insertMeasurement(
            MeasurementEntity(
                measurementId = "m_2",
                visitId = "vis_1",
                participantId = "p_1",
                sessionId = "sess_1",
                measurementGroupId = "mgrp_1",
                measurementType = "HEIGHT",
                valueNumeric = 86.2,
                unit = "cm",
                recordedAt = fixedNowMs + 1000L,
                measuredAt = fixedNowMs + 1000L,
                recordedByUserId = "u_kader_1",
                createdByUserId = "u_kader_1",
                createdAt = fixedNowMs,
                updatedAt = fixedNowMs,
            ),
        )

        db.examinationDao().insertExamination(
            ExaminationEntity(
                examinationId = "ex_1",
                visitId = "vis_1",
                participantId = "p_1",
                sessionId = "sess_1",
                examCategory = ParticipantCategory.BALITA.name,
                complaintText = "Tidak ada keluhan",
                visibleObservationNote = "Tampak aktif dan ceria",
                workflowStatus = "EXAMINED",
                recordStatus = "ACTIVE",
                examinedAt = fixedNowMs + 2000L,
                examinedByUserId = "u_kader_2",
                createdByUserId = "u_kader_2",
                createdAt = fixedNowMs,
                updatedAt = fixedNowMs,
            ),
        )

        db.serviceDao().insertService(
            ServiceEntity(
                serviceId = "svc_1",
                visitId = "vis_1",
                participantId = "p_1",
                sessionId = "sess_1",
                serviceType = "VITAMIN",
                serviceName = "Vitamin A Biru",
                serviceStatus = "COMPLETED",
                providedAt = fixedNowMs + 3000L,
                providedByUserId = "u_kader_2",
                createdByUserId = "u_kader_2",
                createdAt = fixedNowMs,
                updatedAt = fixedNowMs,
            ),
        )
        db.serviceDao().insertServiceDetail(
            ServiceDetailEntity(
                serviceDetailId = "svcd_1",
                serviceId = "svc_1",
                detailKey = "dosis",
                detailValue = "100000",
                unit = "IU",
                createdAt = fixedNowMs,
                updatedAt = fixedNowMs,
            ),
        )

        db.followUpDao().insertFollowUp(
            FollowUpEntity(
                followUpId = "fu_1",
                participantId = "p_1",
                visitId = "vis_1",
                sessionId = "sess_1",
                sourceType = "MANUAL",
                participantCategory = ParticipantCategory.BALITA.name,
                categoryCode = "KUNJUNGAN_RUMAH",
                categoryName = "Kunjungan Rumah",
                activityType = "HOME_VISIT",
                reason = "Pemantauan berat badan rutin",
                priority = "SEDANG",
                createdDate = fixedDateIso,
                plannedDate = fixedDateIso,
                assignedToUserId = "u_kader_1",
                status = "OPEN",
                createdByUserId = "u_kader_1",
                createdAt = fixedNowMs + 4000L,
                updatedAt = fixedNowMs + 4000L,
            ),
        )

        db.followUpDao().insertReferral(
            ReferralEntity(
                referralId = "ref_1",
                followUpId = "fu_1",
                participantId = "p_1",
                visitId = "vis_1",
                sessionId = "sess_1",
                participantCategory = ParticipantCategory.BALITA.name,
                referralReason = "Evaluasi tumbuh kembang lanjutan",
                destinationFacility = "Puskesmas Manyaran",
                referralDate = fixedDateIso,
                recommendingOfficerUserId = "u_kader_2",
                recommendingOfficerName = "Budi Santoso",
                status = "SENT",
                createdByUserId = "u_kader_2",
                createdAt = fixedNowMs + 5000L,
                updatedAt = fixedNowMs + 5000L,
            ),
        )
    }

    @Test
    fun `PosMawarReportRepository aggregates Host DB records without duplicates and supports all filters`() = runBlocking {
        seedSampleActivityData()
        val repo = PosMawarReportRepository(
            database = dbManager.hostDatabase,
            clock = { fixedNowMs },
        )

        val fullSnapshot = repo.loadReport(
            identity = testIdentity,
            filter = ReportFilterQuery(datePreset = ReportDatePreset.SEMUA),
        )

        assertEquals("Posyandu Mawar Indah", fullSnapshot.posyanduName)
        assertEquals(1, fullSnapshot.summary.uniqueParticipantsServed)
        assertEquals(1, fullSnapshot.summary.totalVisits)
        assertEquals(1, fullSnapshot.summary.totalMeasurements)
        assertEquals(1, fullSnapshot.summary.totalExaminations)
        assertEquals(1, fullSnapshot.summary.totalServices)
        assertEquals(1, fullSnapshot.summary.totalFollowUps)
        assertEquals(1, fullSnapshot.summary.totalReferrals)
        assertEquals(6, fullSnapshot.rows.size)

        val measurementRow = fullSnapshot.rows.first { it.activityType == ReportActivityType.PENGUKURAN }
        assertTrue(measurementRow.detailFields.any { it.first == "Berat Badan" && it.second.contains("11.4 kg") })
        assertTrue(measurementRow.detailFields.any { it.first == "Tinggi Badan" && it.second.contains("86.2 cm") })

        // Filter by activity type
        val examOnly = repo.loadReport(
            identity = testIdentity,
            filter = ReportFilterQuery(
                datePreset = ReportDatePreset.SEMUA,
                activityType = ReportActivityType.PEMERIKSAAN,
            ),
        )
        assertEquals(1, examOnly.rows.size)
        assertEquals(ReportActivityType.PEMERIKSAAN, examOnly.rows.first().activityType)

        // Filter by kader
        val kader1Only = repo.loadReport(
            identity = testIdentity,
            filter = ReportFilterQuery(
                datePreset = ReportDatePreset.SEMUA,
                kaderUserId = "u_kader_1",
            ),
        )
        assertTrue(kader1Only.rows.isNotEmpty())
        assertTrue(kader1Only.rows.all { it.kaderUserId == "u_kader_1" })

        // Filter by search query
        val searchHit = repo.loadReport(
            identity = testIdentity,
            filter = ReportFilterQuery(
                datePreset = ReportDatePreset.SEMUA,
                searchQuery = "Vitamin A",
            ),
        )
        assertEquals(1, searchHit.rows.size)
        assertEquals(ReportActivityType.PELAYANAN, searchHit.rows.first().activityType)

        // Custom date range outside data returns empty rows
        val emptyRange = repo.loadReport(
            identity = testIdentity,
            filter = ReportFilterQuery(
                datePreset = ReportDatePreset.RENTANG_KUSTOM,
                fromDateIso = "2020-01-01",
                toDateIso = "2020-01-31",
            ),
        )
        assertTrue(emptyRange.rows.isEmpty())
    }

    @Test
    fun `PosMawarReportExporter exports valid XLSX, CSV, and PDF without sensitive credentials`() = runBlocking {
        seedSampleActivityData()
        val repo = PosMawarReportRepository(
            database = dbManager.hostDatabase,
            clock = { fixedNowMs },
        )
        val snapshot = repo.loadReport(
            identity = testIdentity,
            filter = ReportFilterQuery(datePreset = ReportDatePreset.SEMUA),
        )

        // 1. XLSX (verify valid ZIP archive, workbook sheets, content, and absence of sensitive fields)
        val xlsxBytes = PosMawarReportExporter.export(snapshot, ReportExportFormat.XLSX)
        assertTrue(xlsxBytes.isNotEmpty())
        val zipEntries = mutableMapOf<String, String>()
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(xlsxBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                zipEntries[entry.name] = zis.readBytes().toString(StandardCharsets.UTF_8)
                zis.closeEntry()
            }
        }
        val workbookXml = zipEntries["xl/workbook.xml"].orEmpty()
        assertTrue(workbookXml.contains("name=\"PENGUKURAN\""))
        assertTrue(workbookXml.contains("name=\"PELAYANAN\""))
        assertTrue(workbookXml.contains("name=\"KUNJUNGAN\""))
        assertFalse(workbookXml.contains("name=\"Ringkasan\""))
        assertFalse(workbookXml.contains("name=\"Riwayat Kegiatan\""))
        val sheet1Xml = zipEntries["xl/worksheets/sheet1.xml"].orEmpty()
        val sheet2Xml = zipEntries["xl/worksheets/sheet2.xml"].orEmpty()
        val sheet3Xml = zipEntries["xl/worksheets/sheet3.xml"].orEmpty()
        assertTrue(sheet1Xml.contains("Tinggi Badan (cm)"))
        assertTrue(sheet1Xml.contains("Berat Badan (kg)"))
        assertTrue(sheet1Xml.contains("Lingkar Kepala (cm)"))
        assertTrue(sheet2Xml.contains("Jenis Pelayanan"))
        assertTrue(sheet2Xml.contains("Vitamin A Biru"))
        assertFalse(sheet1Xml.contains("Vitamin A Biru"))
        assertTrue(sheet3Xml.contains("No. Antrean"))
        assertTrue(sheet3Xml.contains("Ayu Lestari"))
        val allXlsxXml = zipEntries.values.joinToString("\n")
        assertTrue(allXlsxXml.contains("Ayu Lestari"))
        assertTrue(allXlsxXml.contains("Vitamin A Biru"))
        assertFalse(allXlsxXml.contains(secretPinHash))
        assertFalse(allXlsxXml.contains(testNik))
        // Also ensure XlsxCodec parses first sheet without throwing
        val parsed = XlsxCodec.parseXlsx(xlsxBytes)
        assertTrue(parsed.headers.contains("Tinggi Badan (cm)"))

        // 2. CSV
        val csvBytes = PosMawarReportExporter.export(snapshot, ReportExportFormat.CSV)
        val csvText = csvBytes.toString(StandardCharsets.UTF_8)
        assertTrue(csvText.contains("Posyandu Mawar Indah"))
        assertTrue(csvText.contains("Ayu Lestari"))
        assertTrue(csvText.contains("Vitamin A Biru"))
        assertFalse(csvText.contains(secretPinHash))
        assertFalse(csvText.contains(testNik))

        // 3. PDF
        val pdfBytes = PosMawarReportExporter.export(snapshot, ReportExportFormat.PDF)
        assertTrue(pdfBytes.size > 100)
        val pdfHeader = pdfBytes.copyOfRange(0, 5).toString(StandardCharsets.US_ASCII)
        assertEquals("%PDF-", pdfHeader)
    }

    @Test
    fun `LocalHostAuthGuard protects clinical, operational, and participant routes`() {
        val base = HostServerConstants.API_BASE_PATH
        assertTrue(LocalHostAuthGuard.isClientAuthenticatedPath("$base/services"))
        assertTrue(LocalHostAuthGuard.isClientAuthenticatedPath("$base/followups"))
        assertTrue(LocalHostAuthGuard.isClientAuthenticatedPath("$base/referrals"))
        assertTrue(LocalHostAuthGuard.isClientAuthenticatedPath("$base/participants"))
        assertTrue(LocalHostAuthGuard.isClientAuthenticatedPath("$base/families"))
        assertTrue(LocalHostAuthGuard.isClientAuthenticatedPath("$base/participants/p_1/measurements"))
        assertTrue(LocalHostAuthGuard.isClientAuthenticatedPath("$base/participants/p_1/examinations"))
        assertTrue(LocalHostAuthGuard.isClientAuthenticatedPath("$base/participants/p_1/services"))
        assertTrue(LocalHostAuthGuard.isClientAuthenticatedPath("$base/participants/p_1/followups"))
    }

    @Test
    fun `MutationSyncState exposes clear 6-state Indonesian delivery labels`() {
        assertEquals("Belum dikirim", MutationSyncState.CANCELLED.label)
        assertEquals("Menunggu sinkronisasi", MutationSyncState.PENDING.label)
        assertEquals("Sedang dikirim", MutationSyncState.SYNCING.label)
        assertEquals("Berhasil diterima dan disimpan Host", MutationSyncState.ACKNOWLEDGED.label)
        assertEquals("Gagal dikirim", MutationSyncState.RETRY_WAIT.label)
        assertEquals("Ditolak Host", MutationSyncState.REJECTED.label)
    }

    @Test
    fun `PosMawarTheme defaults to bright white background and proportional typography`() {
        var bg = androidx.compose.ui.graphics.Color.Unspecified
        var surface = androidx.compose.ui.graphics.Color.Unspecified
        composeRule.setContent {
            PosMawarTheme {
                bg = MaterialTheme.colorScheme.background
                surface = MaterialTheme.colorScheme.surface
                Text("PosMawar Light Mode")
            }
        }
        composeRule.waitForIdle()
        assertEquals(PosMawarWhite, bg)
        assertEquals(PosMawarWhite, surface)
        assertTrue(PosMawarTypography.labelSmall.fontSize.value >= 12f)
        assertTrue(PosMawarTypography.bodyMedium.fontSize.value >= 14f)
        assertTrue(PosMawarTypography.titleLarge.fontSize.value >= 18f)
        assertTrue(PosMawarTypography.headlineMedium.fontSize.value >= 22f)
    }

    @Test
    fun `KetuaHubScreen organizes menus into 3 groups and exposes Laporan dan Ekspor`() {
        val ketuaSession = ActiveUserSessionSnapshot(
            sessionToken = "tok_test",
            sessionId = "sid_test",
            userId = "u_ketua",
            username = "ketua",
            fullName = "Ibu Sari",
            nickname = "Sari",
            phoneNumber = null,
            roleCode = "KETUA_POSYANDU",
            roleDisplayName = "Ketua Posyandu",
            hierarchyLevel = 1,
            effectivePermissions = PosMawarPermission.entries.map { it.code }.toSet(),
            boundDeviceId = "dev_host",
            authChannel = "LOCAL_HOST",
            issuedAtEpochMs = fixedNowMs,
            lastActivityAtEpochMs = fixedNowMs,
            idleTimeoutMs = 900_000L,
            expiresAtEpochMs = fixedNowMs + 3_600_000L,
            mustChangePassword = false,
        )
        composeRule.setContent {
            PosMawarTheme {
                KetuaHubScreen(
                    identityData = testIdentity,
                    authState = UserAuthUiState(activeSession = ketuaSession),
                    hostServerStatus = null,
                    syncStatus = SyncStatusSnapshot(),
                    totalParticipants = 12,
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
                    onOpenReports = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Data Posyandu").assertIsDisplayed()
        composeRule.onNodeWithTag("ketua_hub_list").performScrollToNode(hasTestTag("ketua_menu_reports"))
        composeRule.onNodeWithTag("ketua_menu_reports").assertIsDisplayed()
        composeRule.onNodeWithText("Kegiatan").assertIsDisplayed()
        composeRule.onNodeWithTag("ketua_hub_list").performScrollToNode(hasTestTag("ketua_menu_users"))
        composeRule.onNodeWithText("Pengelolaan").assertIsDisplayed()
    }

    @Test
    fun `KaderHubScreen displays concise sync summary card when paired`() {
        val syncSnapshot = SyncStatusSnapshot(
            connection = ClientConnectionSnapshot(
                connectionState = ClientConnectionState.ONLINE,
                safeStatusMessage = "Terhubung ke Host",
            ),
            counts = SyncQueueCounts(pendingCount = 2),
        )
        composeRule.setContent {
            PosMawarTheme {
                KaderHubScreen(
                    identityData = testIdentity,
                    pairingState = ClientPairingUiSnapshot(
                        isPaired = true,
                        hostName = "Host Posyandu Mawar",
                        hostIp = "192.168.1.10",
                    ),
                    authState = UserAuthUiState(
                        allowedKaderRoles = listOf(
                            AllowedKaderRoleOption(
                                moduleKey = "PENGUKURAN",
                                title = "Pengukuran",
                                subtitle = "Catat berat & tinggi badan.",
                                roleCode = "KADER_PENGUKURAN",
                                roleDisplayName = "Kader Pengukuran",
                            ),
                        ),
                    ),
                    syncStatus = syncSnapshot,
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
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("kader_sync_summary_card").assertIsDisplayed()
        composeRule.onNodeWithText("2 menunggu sinkronisasi").assertIsDisplayed()
    }

    @Test
    fun `KetuaReportScreen renders real Host DB metrics and export buttons`() {
        runBlocking { seedSampleActivityData() }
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
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.snapshot != null && !vm.uiState.value.isLoading
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ketua_report_list").performScrollToNode(hasTestTag("report_summary_card"))
        composeRule.onNodeWithTag("report_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("ketua_report_list").performScrollToNode(hasTestTag("report_export_xlsx_button"))
        composeRule.onNodeWithTag("report_export_xlsx_button").assertIsDisplayed()
        composeRule.onNodeWithTag("report_export_csv_button").assertIsDisplayed()
        composeRule.onNodeWithTag("report_export_pdf_button").assertIsDisplayed()
    }
}
