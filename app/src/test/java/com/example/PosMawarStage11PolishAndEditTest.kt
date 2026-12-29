package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.AllowedKaderRoleOption
import com.example.core.auth.KaderWorkModule
import com.example.core.auth.AuthorizationException
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.measurement.MeasurementInputPayload
import com.example.core.measurement.MeasurementJsonCodec
import com.example.core.measurement.MeasurementManager
import com.example.core.model.ParticipantCategory
import com.example.core.model.PosyanduIdentityData
import com.example.core.pairing.ClientPairingUiSnapshot
import com.example.core.sync.ClientConnectionSnapshot
import com.example.core.sync.ClientConnectionState
import com.example.core.sync.SyncQueueCounts
import com.example.core.sync.SyncStatusSnapshot
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitQueueManager
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.ui.navigation.PosMawarRoutes
import com.example.ui.screens.KaderHubScreen
import com.example.ui.screens.KaderHubTab
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.UserAuthUiState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage11PolishAndEditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var authManager: UserAuthAccountManager
    private lateinit var visitQueueManager: VisitQueueManager
    private lateinit var measurementManager: MeasurementManager

    private val nowMs = 1_765_872_000_000L
    private val hostDeviceId = "dev_host_stage11"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        hostDbName = "test_stage11_${UUID.randomUUID()}.db"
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

    @Test
    fun `session status labels are simplified without altering canonical codes`() {
        assertEquals("Belum Dimulai", DatabaseConstants.SessionStatus.displayLabel(DatabaseConstants.SessionStatus.DRAFT))
        assertEquals("Berlangsung", DatabaseConstants.SessionStatus.displayLabel(DatabaseConstants.SessionStatus.OPEN))
        assertEquals("Selesai", DatabaseConstants.SessionStatus.displayLabel(DatabaseConstants.SessionStatus.CLOSED))
        assertEquals("Dibatalkan", DatabaseConstants.SessionStatus.displayLabel(DatabaseConstants.SessionStatus.CANCELLED))
    }

    @Test
    fun `queueRoute encodes optional stage parameter for direct Pemeriksaan navigation`() {
        assertEquals(
            "queue?sessionId=ses_01&stage=EXAMINATION",
            PosMawarRoutes.queueRoute(sessionId = "ses_01", stage = DatabaseConstants.VisitStage.EXAMINATION),
        )
        assertEquals(
            "queue?stage=MEASUREMENT",
            PosMawarRoutes.queueRoute(stage = DatabaseConstants.VisitStage.MEASUREMENT),
        )
        assertEquals("queue?sessionId=ses_01", PosMawarRoutes.queueRoute(sessionId = "ses_01"))
    }

    @Test
    fun `KaderHubScreen exposes Pemeriksaan tab and enforces RBAC on narrow width with large font scale`() {
        var openedModule: String? = null
        val examOnlyRoles = listOf(
            AllowedKaderRoleOption(
                moduleKey = KaderWorkModule.PEMERIKSAAN.moduleKey,
                title = KaderWorkModule.PEMERIKSAAN.title,
                subtitle = KaderWorkModule.PEMERIKSAAN.subtitle,
                roleCode = PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN,
                roleDisplayName = "Kader Pemeriksaan",
            ),
        )
        val session = ActiveUserSessionSnapshot(
            sessionToken = "tok_exam",
            sessionId = "sid_exam",
            userId = "usr_exam",
            username = "kader_periksa",
            fullName = "Kader Ani",
            nickname = "Ani",
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN,
            roleDisplayName = "Kader Pemeriksaan",
            hierarchyLevel = PosMawarRoleCatalog.HIERARCHY_KADER,
            effectivePermissions = setOf(
                PosMawarPermission.EXAMINATIONS_VIEW.code,
                PosMawarPermission.EXAMINATIONS_CREATE.code,
            ),
            boundDeviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            issuedAtEpochMs = nowMs,
            lastActivityAtEpochMs = nowMs,
            idleTimeoutMs = 1_800_000L,
            expiresAtEpochMs = nowMs + 3_600_000L,
        )

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.3f),
            ) {
                PosMawarTheme {
                    Box(modifier = Modifier.width(360.dp)) {
                        KaderHubScreen(
                            identityData = PosyanduIdentityData(namaPosyandu = "Posyandu Mawar Melati RW 04"),
                            pairingState = ClientPairingUiSnapshot(isPaired = true, hostName = "Host Mawar"),
                            authState = UserAuthUiState(activeSession = session, allowedKaderRoles = examOnlyRoles),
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
                            onSelectRoleModule = { openedModule = it },
                        )
                    }
                }
            }
        }

        // Default tab lands automatically on Pemeriksaan when only Pemeriksaan is allowed
        composeRule.onNodeWithTag("kader_section_title_pemeriksaan").assertIsDisplayed()
        composeRule.onNodeWithTag("kader_hub_list")
            .performScrollToNode(hasTestTag("kader_quick_open_examination_queue"))
        composeRule.onNodeWithTag("kader_quick_open_examination_queue").performClick()
        assertEquals(KaderWorkModule.PEMERIKSAAN.moduleKey, openedModule)

        // Switching to Pengukuran shows RBAC locked notice
        composeRule.onNodeWithTag("kader_tab_pengukuran").performClick()
        composeRule.onNodeWithTag("kader_empty_roles_notice").assertIsDisplayed()
    }

    @Test
    fun `updateVisitDetails enforces RBAC version locking and writes audit trail without duplicating visits`() = runBlocking {
        val (ketuaToken, _) = bootstrapKetuaAndSeedSession()
        val daftarToken = createUserAndLogin(ketuaToken, "kader_reg11", "Kader Daftar", PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN, "246810")
        val ukurToken = createUserAndLogin(ketuaToken, "kader_ukur11", "Kader Ukur", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "135791")

        val registered = visitQueueManager.registerVisit(
            actorSessionToken = daftarToken,
            sessionId = "ses_11",
            participantIdOrQr = "prt_11",
            notes = "Datang pagi bersama ibu",
        )
        val visitId = registered.visit.visitId
        val initialVersion = registered.visit.version

        // Unauthorized Kader Pengukuran cannot edit visit registration details
        try {
            visitQueueManager.updateVisitDetails(
                actorSessionToken = ukurToken,
                visitId = visitId,
                notes = "Catatan ilegal",
                correctionReason = "Coba ubah",
                expectedVersion = initialVersion,
            )
            fail("Pengguna tanpa visits.register tidak boleh mengubah kunjungan")
        } catch (_: AuthorizationException) {
            // Expected
        }

        // Kader Pendaftaran updates visit notes cleanly
        val updated = visitQueueManager.updateVisitDetails(
            actorSessionToken = daftarToken,
            visitId = visitId,
            notes = "Datang pagi bersama ayah",
            correctionReason = "Salah catat pendamping",
            expectedVersion = initialVersion,
        )
        assertEquals("Datang pagi bersama ayah", updated.visit.notes)
        assertEquals(initialVersion + 1L, updated.visit.version)

        // Stale expectedVersion triggers VisitConflictException
        try {
            visitQueueManager.updateVisitDetails(
                actorSessionToken = daftarToken,
                visitId = visitId,
                notes = "Konflik versi",
                correctionReason = "Ubah ulang versi lama",
                expectedVersion = initialVersion,
            )
            fail("Versi lama wajib memicu VisitConflictException")
        } catch (_: VisitConflictException) {
            // Expected
        }

        // No duplicate visit row created
        val allVisits = visitQueueManager.listVisitsForSession(daftarToken, "ses_11")
        assertEquals(1, allVisits.size)

        // AuditLog and VisitEvent recorded
        val auditLogs = dbManager.hostDatabase.syncSecurityDao()
            .getAuditLogsForRecord("visits", visitId)
            .filter { it.action == DatabaseConstants.AuditAction.VISIT_CORRECTED }
        assertEquals(1, auditLogs.size)
        assertTrue(auditLogs.first().summary.contains("Salah catat pendamping"))
        assertTrue(auditLogs.first().summary.contains("Datang pagi bersama ibu"))
        assertTrue(auditLogs.first().summary.contains("Datang pagi bersama ayah"))

        val events = visitQueueManager.getVisitHistory(daftarToken, visitId)
        assertTrue(events.any { it.eventType == DatabaseConstants.VisitEventType.VISIT_CORRECTED })
    }

    @Test
    fun `measurement correction hydrates correctionHistory from audit logs and round-trips JSON codec`() = runBlocking {
        val (ketuaToken, _) = bootstrapKetuaAndSeedSession()

        val visit = visitQueueManager.registerVisit(
            actorSessionToken = ketuaToken,
            sessionId = "ses_11",
            participantIdOrQr = "prt_11",
            notes = "Ukur awal",
        )
        visitQueueManager.claimVisitStage(ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        visitQueueManager.startStationStage(ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        val saved = measurementManager.saveVisitMeasurement(
            actorSessionToken = ketuaToken,
            visitId = visit.visit.visitId,
            payload = MeasurementInputPayload(
                weightInput = "10.5",
                heightOrLengthInput = "78.0",
                headCircumferenceInput = "46.0",
                heightMethod = DatabaseConstants.MeasurementHeightMethod.PANJANG_BADAN,
                notes = "Input pertama",
            ),
        )
        val groupId = saved.record.measurementGroupId

        val corrected = measurementManager.updateMeasurement(
            actorSessionToken = ketuaToken,
            measurementIdOrGroupId = groupId,
            payload = MeasurementInputPayload(
                weightInput = "10.8",
                heightOrLengthInput = "78.5",
                headCircumferenceInput = "46.0",
                heightMethod = DatabaseConstants.MeasurementHeightMethod.PANJANG_BADAN,
                notes = "Koreksi timbangan",
            ),
            correctionReason = "Salah baca angka timbangan",
        )

        assertEquals(10.8, corrected.weightKg!!, 0.001)
        assertEquals(1, corrected.correctionHistory.size)
        assertTrue(corrected.correctionHistory.first().summary.contains("Salah baca angka timbangan"))

        // Round-trip through JSON codec preserves correctionHistory
        val json = MeasurementJsonCodec.toRecordSummaryJson(corrected)
        val decoded = MeasurementJsonCodec.fromRecordSummaryJson(json)
        assertEquals(1, decoded.correctionHistory.size)
        assertEquals(corrected.correctionHistory.first().summary, decoded.correctionHistory.first().summary)

        // Ensure no duplicate measurement group created
        val visitMeasurements = measurementManager.getMeasurementsForVisit(ketuaToken, visit.visit.visitId)
        assertEquals(1, visitMeasurements.size)
    }

    private suspend fun bootstrapKetuaAndSeedSession(): Pair<String, String> {
        val ketuaUser = authManager.bootstrapInitialKetua(
            username = "ketua11",
            fullName = "Ketua Posyandu",
            pin = "123456",
        )
        val login = authManager.loginUser(
            username = "ketua11",
            pin = "123456",
            deviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Success

        val db = dbManager.hostDatabase
        db.identityDao().insertFamilyRaw(
            FamilyEntity(
                familyId = "fam_11",
                familyCardNumber = "3374010000000011",
                headOfFamilyName = "Keluarga Budi",
                address = "Jl. Mawar 11",
                createdAt = nowMs,
                updatedAt = nowMs,
                createdByUserId = ketuaUser.user.userId,
                updatedByUserId = ketuaUser.user.userId,
            ),
        )
        db.identityDao().insertParticipantRaw(
            ParticipantEntity(
                participantId = "prt_11",
                participantCode = "PM-11",
                familyId = "fam_11",
                fullName = "Balita Mawar 11",
                normalizedName = "balita mawar 11",
                gender = "P",
                birthDate = "2024-06-01",
                address = "Jl. Mawar 11",
                primaryCategory = ParticipantCategory.BALITA.name,
                createdAt = nowMs,
                updatedAt = nowMs,
                createdByUserId = ketuaUser.user.userId,
                updatedByUserId = ketuaUser.user.userId,
            ),
        )
        db.activityDao().insertSession(
            PosyanduSessionEntity(
                sessionId = "ses_11",
                sessionCode = "SES-11",
                title = "Sesi Posyandu Uji Stage 11",
                sessionDate = "2026-12-28",
                status = DatabaseConstants.SessionStatus.OPEN,
                openedAt = nowMs,
                openedByUserId = ketuaUser.user.userId,
                createdAt = nowMs,
                updatedAt = nowMs,
                createdByUserId = ketuaUser.user.userId,
                updatedByUserId = ketuaUser.user.userId,
            ),
        )
        return login.sessionToken to ketuaUser.user.userId
    }

    private suspend fun createUserAndLogin(
        ketuaToken: String,
        username: String,
        fullName: String,
        roleCode: String,
        pin: String,
    ): String {
        authManager.createUser(
            actorSessionToken = ketuaToken,
            username = username,
            fullName = fullName,
            nickname = null,
            phoneNumber = null,
            roleCode = roleCode,
            initialPin = pin,
        )
        val login = authManager.loginUser(
            username = username,
            pin = pin,
            deviceId = hostDeviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Success
        return login.sessionToken
    }
}
