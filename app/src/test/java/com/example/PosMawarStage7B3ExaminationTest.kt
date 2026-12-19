package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.AuthorizationException
import com.example.core.auth.ClientUserAuthRepository
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.RemoteCallOutcome
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.examination.BayiBalitaExamDetails
import com.example.core.examination.CategorySpecificExamDetails
import com.example.core.examination.ClientExaminationRepository
import com.example.core.examination.DangerSignCatalogEntry
import com.example.core.examination.DangerSignRegistry
import com.example.core.examination.ExaminationFormGroup
import com.example.core.examination.ExaminationInputPayload
import com.example.core.examination.ExaminationJsonCodec
import com.example.core.examination.ExaminationManager
import com.example.core.examination.ExaminationRemoteOutcome
import com.example.core.examination.IbuHamilExamDetails
import com.example.core.examination.IbuNifasExamDetails
import com.example.core.examination.LansiaExamDetails
import com.example.core.examination.SelectedDangerSignInput
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.hostserver.LocalNetworkStateProvider
import com.example.core.hostserver.NetworkConnectivityState
import com.example.core.measurement.ClientMeasurementRepository
import com.example.core.measurement.MeasurementInputPayload
import com.example.core.measurement.MeasurementManager
import com.example.core.model.DeviceMode
import com.example.core.pairing.ClientPairingRepository
import com.example.core.pairing.ClientPairingStepOutcome
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.HostPairingVaultStore
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.core.session.CreateSessionRequest
import com.example.core.session.PosyanduSessionManager
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitQueueManager
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.HostDatabaseMigrations
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.data.local.host.entity.PregnancyEntity
import com.example.data.repository.BackupRestoreRepository
import com.example.ui.screens.ExaminationDetailScreen
import com.example.ui.screens.ExaminationFormScreen
import com.example.ui.screens.ExaminationHistoryScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.ExaminationViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage7B3ExaminationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var identityStore: HostIdentityStore
    private lateinit var tlsFile: File
    private lateinit var hostVaultFile: File
    private lateinit var sharedHostTlsMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var sharedHostVaultMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var currentTimeMs: AtomicLong
    private lateinit var networkProvider: Stage7B3TestNetworkProvider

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

        hostDbName = "test_stage7b3_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage7b3_tls_${UUID.randomUUID()}.json")
        hostVaultFile = File(context.noBackupFilesDir, "stage7b3_hv_${UUID.randomUUID()}.json")
        tempFilesToClean += tlsFile
        tempFilesToClean += hostVaultFile

        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage7b3_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage7b3_hv_${UUID.randomUUID()}")
        currentTimeMs = AtomicLong(1_781_488_800_000L)

        networkProvider = Stage7B3TestNetworkProvider(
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
    fun `01 records Bayi Balita examination by Kader with read-only 7B2 measurement and advances to SERVICE`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenUkur) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_ukur_1",
            "Kader Ukur",
            PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
            "dev_ukur_1",
        )
        val (_, tokenPeriksa) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_periksa_1",
            "Kader Pemeriksaan",
            PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN,
            "dev_periksa_1",
        )
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Pemeriksaan Anak")
        val baby = seedParticipantWithQr("psr_exam_bb1", "PMW-EX01", "Alya Balita", "BALITA", "2024-06-15", "P")

        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, baby.participantId)
        stack.visitMgr.claimVisitStage(tokenUkur, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_ukur_1")
        stack.measMgr.saveVisitMeasurement(
            tokenUkur,
            visit.visit.visitId,
            MeasurementInputPayload(
                weightInput = "11,2",
                heightOrLengthInput = "83,0",
                heightMethod = DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN,
                headCircumferenceInput = "48,0",
            ),
            actorDeviceId = "dev_ukur_1",
        )

        stack.visitMgr.claimVisitStage(tokenPeriksa, visit.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION, actorDeviceId = "dev_periksa_1")
        val ctx = stack.examMgr.getFormContext(tokenPeriksa, visit.visit.visitId, actorDeviceId = "dev_periksa_1")
        assertEquals(ExaminationFormGroup.BAYI_BALITA, ctx.formGroup)
        assertNotNull("Hasil pengukuran 7B-2 harus tampil read-only", ctx.measurementReference)
        assertEquals(11.2, ctx.measurementReference!!.weightKg!!, 0.01)
        assertTrue(ctx.canRecordObservation)
        assertFalse(ctx.canRecordClinicalFinding)
        assertFalse(ctx.canRecordProfessionalAssessment)
        assertFalse(ctx.canRecordFollowUp)

        val saved = stack.examMgr.saveVisitExamination(
            actorSessionToken = tokenPeriksa,
            visitId = visit.visit.visitId,
            payload = ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.HAS_COMPLAINT,
                complaintText = "Batuk ringan sejak 2 hari",
                generalCondition = "Tampak aktif dan responsif",
                visibleObservationNote = "Anak mau minum saat ditawari orang tua",
                kaderAdminNote = "Dihimbau konsultasi bila batuk memberat",
                categorySpecific = CategorySpecificExamDetails(
                    bayiBalita = BayiBalitaExamDetails(
                        appetiteStatus = "Cukup baik",
                        activityStatus = "Aktif",
                        developmentObservation = "Berjalan lancar",
                    ),
                ),
                workflowStatus = DatabaseConstants.ExaminationWorkflowStatus.NEEDS_ATTENTION,
                needsAttentionFlag = true,
            ),
            actorDeviceId = "dev_periksa_1",
        )
        assertEquals(DatabaseConstants.ExaminationWorkflowStatus.NEEDS_ATTENTION, saved.workflowStatus)
        assertEquals(DatabaseConstants.ComplaintStatus.HAS_COMPLAINT, saved.complaintStatus)
        assertEquals("Batuk ringan sejak 2 hari", saved.complaintText)
        assertNull(saved.clinicalFinding)
        assertNull(saved.professionalAssessment)
        assertEquals(11.2, dbManager.hostDatabase.examinationDao().getMeasurementsForVisit(visit.visit.visitId).first { it.measurementType == "WEIGHT_KG" }.valueNumeric!!, 0.01)

        val completed = stack.examMgr.completeExaminationStage(
            actorSessionToken = tokenPeriksa,
            examinationId = saved.examinationId,
            completionNotes = "Lanjut edukasi di Meja Layanan",
            actorDeviceId = "dev_periksa_1",
        )
        assertEquals(DatabaseConstants.VisitStage.SERVICE, completed.visitDetail.visit.currentStage)
        val serviceStation = completed.visitDetail.stations.first { it.stationType == DatabaseConstants.VisitStage.SERVICE }
        assertEquals(DatabaseConstants.StationQueueStatus.QUEUED, serviceStation.queueStatus)
    }

    @Test
    fun `02 enforces strict RBAC denial for Kader attempting clinical finding, assessment, follow-up, or referral even if assigned to session_cadres`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (kaderUser, tokenPeriksa) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_periksa_2",
            "Kader Pemeriksaan 2",
            PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN,
            "dev_periksa_2",
        )
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Uji RBAC")
        // Penugasan session_cadres sebagai PENANGGUNG_JAWAB TIDAK boleh memberikan izin klinis!
        stack.sessionMgr.assignCadre(
            actorSessionToken = stack.ketuaToken,
            sessionId = session.session.sessionId,
            targetUserId = kaderUser.userId,
            assignmentRole = DatabaseConstants.SessionCadreRole.PENANGGUNG_JAWAB,
        )

        val ibu = seedParticipantWithQr("psr_exam_bumil1", "PMW-EX02", "Ibu Rina Hamil", "IBU_HAMIL", "1995-04-12", "P")
        dbManager.hostDatabase.categoryDao().insertPregnancy(
            PregnancyEntity(
                pregnancyId = "preg_ex_1",
                participantId = ibu.participantId,
                pregnancyOrder = 2,
                hphtDate = "2026-01-15",
                estimatedDueDate = "2026-10-22",
                pregnancyStatus = "AKTIF",
                createdAt = currentTimeMs.get(),
                updatedAt = currentTimeMs.get(),
            ),
        )
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, ibu.participantId)
        advanceVisitFromMeasurementToExamination(stack, visit.visit.visitId, "56,0")
        stack.visitMgr.claimVisitStage(tokenPeriksa, visit.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION, actorDeviceId = "dev_periksa_2")

        // 1) Kader mencoba mengisi clinicalFinding -> WAJIB DITOLAK & tercatat audit
        try {
            stack.examMgr.saveVisitExamination(
                tokenPeriksa,
                visit.visit.visitId,
                ExaminationInputPayload(
                    complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED,
                    clinicalFinding = "Konjungtiva anemis ringan",
                ),
                actorDeviceId = "dev_periksa_2",
            )
            fail("Kader biasa wajib ditolak mengisi temuan klinis Tenaga Kesehatan")
        } catch (expected: AuthorizationException) {
            assertTrue(expected.code.isNotBlank())
        }

        // 2) Kader mencoba mengisi professionalAssessment -> WAJIB DITOLAK
        try {
            stack.examMgr.saveVisitExamination(
                tokenPeriksa,
                visit.visit.visitId,
                ExaminationInputPayload(
                    complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED,
                    professionalAssessment = "Perlu evaluasi bidan segera",
                ),
                actorDeviceId = "dev_periksa_2",
            )
            fail("Kader biasa wajib ditolak mengisi penilaian profesional")
        } catch (expected: AuthorizationException) {
            assertTrue(expected.code.isNotBlank())
        }

        // 3) Kader mencoba mengisi followUpPlan -> WAJIB DITOLAK
        try {
            stack.examMgr.saveVisitExamination(
                tokenPeriksa,
                visit.visit.visitId,
                ExaminationInputPayload(
                    complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED,
                    followUpPlan = "Kontrol ulang 1 minggu",
                ),
                actorDeviceId = "dev_periksa_2",
            )
            fail("Kader biasa wajib ditolak mengisi saran tindak lanjut")
        } catch (expected: AuthorizationException) {
            assertTrue(expected.code.isNotBlank())
        }

        // Simpan pengamatan kader yang sah
        val kaderSaved = stack.examMgr.saveVisitExamination(
            tokenPeriksa,
            visit.visit.visitId,
            ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED,
                generalCondition = "Tampak baik",
                categorySpecific = CategorySpecificExamDetails(
                    ibuHamil = IbuHamilExamDetails(
                        fetalMovementNote = "Gerakan janin dirasakan aktif",
                    ),
                ),
            ),
            actorDeviceId = "dev_periksa_2",
        )

        // 4) Kader mencoba melakukan rujukan -> WAJIB DITOLAK
        try {
            stack.examMgr.referExamination(
                tokenPeriksa,
                kaderSaved.examinationId,
                referralReason = "Mencoba merujuk tanpa wewenang",
                referralDestination = "Puskesmas Manyaran",
                actorDeviceId = "dev_periksa_2",
            )
            fail("Kader biasa tidak boleh merujuk peserta")
        } catch (expected: AuthorizationException) {
            assertTrue(expected.code.isNotBlank())
        }

        // Audit unauthorized attempt harus tercatat
        val deniedLogs = dbManager.hostDatabase.syncSecurityDao().getAuditLogsForUser(kaderUser.userId)
            .filter { it.action == DatabaseConstants.AuditAction.UNAUTHORIZED_ACCESS_DENIED }
        assertTrue("Upaya akses klinis tidak sah harus tercatat di audit_logs", deniedLogs.isNotEmpty())
    }

    @Test
    fun `03 authorizes Tenaga Kesehatan custom role to record clinical findings, verified danger signs, follow up, and referral`(): Unit = runBlocking {
        val stack = setupHostManagers()
        stack.authMgr.createCustomRole(
            actorSessionToken = stack.ketuaToken,
            roleCodeRaw = "TENAGA_KESEHATAN",
            displayName = "Tenaga Kesehatan Posyandu",
            description = "Bidan / Perawat berizin klinis",
            permissionCodes = setOf(
                PosMawarPermission.SESSIONS_VIEW.code,
                PosMawarPermission.VISITS_VIEW.code,
                PosMawarPermission.VISITS_CLAIM.code,
                PosMawarPermission.VISITS_RELEASE_CLAIM.code,
                PosMawarPermission.QUEUES_VIEW.code,
                PosMawarPermission.MEASUREMENTS_VIEW.code,
                PosMawarPermission.EXAMINATIONS_VIEW.code,
                PosMawarPermission.EXAMINATIONS_CREATE.code,
                PosMawarPermission.EXAMINATIONS_EDIT.code,
                PosMawarPermission.EXAMINATIONS_VIEW_HISTORY.code,
                PosMawarPermission.EXAMINATIONS_RECORD_OBSERVATION.code,
                PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING.code,
                PosMawarPermission.EXAMINATIONS_RECORD_PROFESSIONAL_ASSESSMENT.code,
                PosMawarPermission.EXAMINATIONS_RECORD_FOLLOW_UP.code,
            ),
        )
        val (_, tokenNakes) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "bidan_lina",
            "Bidan Lina",
            "TENAGA_KESEHATAN",
            "dev_bidan_1",
        )
        val (_, tokenPeriksa) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_periksa_3",
            "Kader Pemeriksaan 3",
            PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN,
            "dev_periksa_3",
        )

        // Konfigurasi tanda bahaya terverifikasi resmi
        stack.examMgr.configureDangerSignGuidelines(
            actorSessionToken = tokenNakes,
            entries = listOf(
                DangerSignCatalogEntry(
                    code = "BUMIL_PENDARAHAN",
                    formGroup = ExaminationFormGroup.IBU_HAMIL,
                    label = "Perdarahan dari jalan lahir",
                    description = "Segera evaluasi petugas kesehatan / rujuk ke faskes",
                    sourceName = "Buku KIA Kemenkes RI",
                    guidelineVersion = "Edisi 2024",
                    effectiveDate = "2024-01-01",
                    isVerifiedOfficialSource = true,
                ),
            ),
            actorDeviceId = "dev_bidan_1",
        )

        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Bidan")
        val bumil = seedParticipantWithQr("psr_exam_bumil2", "PMW-EX03", "Ibu Sari", "IBU_HAMIL", "1993-08-10", "P")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, bumil.participantId)
        advanceVisitFromMeasurementToExamination(stack, visit.visit.visitId, "57,5")

        // Kader mencatat keluhan lalu melepas klaim agar Bidan mengambil alih
        stack.visitMgr.claimVisitStage(tokenPeriksa, visit.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION, actorDeviceId = "dev_periksa_3")
        stack.examMgr.saveVisitExamination(
            tokenPeriksa,
            visit.visit.visitId,
            ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.HAS_COMPLAINT,
                complaintText = "Keluar bercak darah sejak pagi",
                generalCondition = "Tampak cemas",
            ),
            actorDeviceId = "dev_periksa_3",
        )
        stack.visitMgr.releaseLease(tokenPeriksa, visit.visit.visitId, reason = "Serah terima ke Bidan", actorDeviceId = "dev_periksa_3")

        // Bidan mengklaim dan melengkapi temuan klinis + verifikasi tanda bahaya + tindak lanjut + rujukan
        stack.visitMgr.claimVisitStage(tokenNakes, visit.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION, actorDeviceId = "dev_bidan_1")
        val clinicalSaved = stack.examMgr.saveVisitExamination(
            tokenNakes,
            visit.visit.visitId,
            ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.HAS_COMPLAINT,
                complaintText = "Keluar bercak darah sejak pagi",
                clinicalFinding = "Terlihat flek pada pembalut, tanda vital perlu evaluasi lanjutan di faskes",
                professionalAssessment = "Memerlukan evaluasi obstetri segera di Puskesmas PONED",
                followUpStatus = "Rujuk Segera",
                followUpPlan = "Koordinasi rujukan dengan keluarga & buku KIA",
                selectedDangerSigns = listOf(SelectedDangerSignInput("BUMIL_PENDARAHAN", "TENAGA_KESEHATAN")),
                needsAttentionFlag = true,
                workflowStatus = DatabaseConstants.ExaminationWorkflowStatus.NEEDS_FOLLOW_UP,
            ),
            actorDeviceId = "dev_bidan_1",
        )
        // Pengamatan kader tetap terjaga saat dilengkapi Tenaga Kesehatan
        assertEquals("Tampak cemas", clinicalSaved.generalCondition)
        assertEquals("Bidan Lina", clinicalSaved.assessedByName)
        assertEquals(1, clinicalSaved.dangerSigns.size)
        assertEquals("TENAGA_KESEHATAN", clinicalSaved.dangerSigns.first().recordedByRoleType)
        assertEquals("Buku KIA Kemenkes RI", clinicalSaved.guidelineSourceName)

        val referred = stack.examMgr.referExamination(
            actorSessionToken = tokenNakes,
            examinationId = clinicalSaved.examinationId,
            referralReason = "Perdarahan pada kehamilan membutuhkan evaluasi dokter/bidan di faskes",
            referralDestination = "Puskesmas PONED Manyaran",
            actorDeviceId = "dev_bidan_1",
        )
        assertEquals(DatabaseConstants.ExaminationWorkflowStatus.REFERRED, referred.record.workflowStatus)
        assertEquals(DatabaseConstants.ReferralStatus.REFERRED, referred.record.referralStatus)
        assertEquals("Puskesmas PONED Manyaran", referred.record.referralDestination)
        assertEquals(DatabaseConstants.VisitStage.SERVICE, referred.visitDetail.visit.currentStage)
    }

    @Test
    fun `04 supports Ibu Nifas Menyusui and Lansia with non-null Absent Measurement display and zero measurement overwrite`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Nifas & Lansia")

        val nifas = seedParticipantWithQr("psr_exam_nifas", "PMW-EX04", "Ibu Dewi Nifas", "IBU_NIFAS_MENYUSUI", "1996-02-11", "P")
        val vNifas = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, nifas.participantId)
        advanceVisitFromMeasurementToExamination(stack, vNifas.visit.visitId, "54,0")
        stack.visitMgr.claimVisitStage(stack.ketuaToken, vNifas.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION)
        val resNifas = stack.examMgr.saveVisitExamination(
            stack.ketuaToken,
            vNifas.visit.visitId,
            ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED,
                generalCondition = "Kondisi ibu baik",
                categorySpecific = CategorySpecificExamDetails(
                    ibuNifas = IbuNifasExamDetails(
                        postpartumRecoveryStatus = "Pemulihan berjalan baik",
                        breastfeedingStatus = "ASI lancar",
                    ),
                ),
            ),
        )
        assertEquals("Pemulihan berjalan baik", resNifas.categorySpecific.ibuNifas?.postpartumRecoveryStatus)

        // Lansia: pengukuran hanya BB & TB, tanpa tekanan darah & gula darah -> tampilan read-only = "Tidak dilakukan"
        val lansia = seedParticipantWithQr("psr_exam_lansia", "PMW-EX05", "Pak Slamet", "LANSIA", "1952-07-04", "L")
        val vLansia = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, lansia.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, vLansia.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.measMgr.saveVisitMeasurement(
            stack.ketuaToken,
            vLansia.visit.visitId,
            MeasurementInputPayload(weightInput = "62,0", heightOrLengthInput = "165,0"),
        )
        stack.visitMgr.claimVisitStage(stack.ketuaToken, vLansia.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION)
        val ctxLansia = stack.examMgr.getFormContext(stack.ketuaToken, vLansia.visit.visitId)
        assertEquals("Tidak dilakukan", ctxLansia.measurementReference?.bpDisplayText)
        assertEquals("Tidak dilakukan", ctxLansia.measurementReference?.bloodGlucoseDisplayText)

        val resLansia = stack.examMgr.saveVisitExamination(
            stack.ketuaToken,
            vLansia.visit.visitId,
            ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.HAS_COMPLAINT,
                complaintText = "Pegal pada lutut saat pagi hari",
                categorySpecific = CategorySpecificExamDetails(
                    lansia = LansiaExamDetails(
                        dailyActivityStatus = "Mandiri di rumah",
                        mobilityObservation = "Berjalan perlahan tanpa alat bantu",
                    ),
                ),
            ),
        )
        assertEquals("Mandiri di rumah", resLansia.categorySpecific.lansia?.dailyActivityStatus)
        assertEquals("Tidak dilakukan", resLansia.measurementReference?.bpDisplayText)
    }

    @Test
    fun `05 danger sign registry starts empty and rejects unverified or incomplete guideline metadata`(): Unit = runBlocking {
        val stack = setupHostManagers()
        assertTrue(stack.examMgr.dangerSignRegistry.getAllVerifiedEntries().isEmpty())
        assertEquals(DangerSignRegistry.EMPTY_REGISTRY_NOTICE, stack.examMgr.dangerSignRegistry.getStatusNotice())

        // Menolak tanda bahaya tidak terverifikasi resmi
        try {
            stack.examMgr.configureDangerSignGuidelines(
                stack.ketuaToken,
                listOf(
                    DangerSignCatalogEntry(
                        code = "AI_GUESS_SIGN",
                        formGroup = ExaminationFormGroup.BAYI_BALITA,
                        label = "Tanda rekaan tanpa sumber",
                        description = "-",
                        sourceName = "Sumber tidak jelas",
                        guidelineVersion = "1.0",
                        effectiveDate = "2026-01-01",
                        isVerifiedOfficialSource = false,
                    ),
                ),
            )
            fail("Entri tanda bahaya yang tidak terverifikasi resmi wajib ditolak")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message?.contains("ditolak", ignoreCase = true) == true)
        }

        // Menolak pemilihan kode tanda bahaya yang belum dikonfigurasi
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Registry")
        val baby = seedParticipantWithQr("psr_exam_reg", "PMW-EX06", "Bayi Tegar", "BAYI", "2026-01-01", "L")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, baby.participantId)
        advanceVisitFromMeasurementToExamination(stack, visit.visit.visitId, "6,4")
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION)
        try {
            stack.examMgr.saveVisitExamination(
                stack.ketuaToken,
                visit.visit.visitId,
                ExaminationInputPayload(
                    complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED,
                    selectedDangerSigns = listOf(SelectedDangerSignInput("UNCONFIGURED_SIGN")),
                ),
            )
            fail("Kode tanda bahaya di luar katalog resmi terverifikasi wajib ditolak")
        } catch (expected: Exception) {
            assertTrue(expected.message?.contains("terverifikasi", ignoreCase = true) == true)
        }
    }

    @Test
    fun `06 enforces visit queue stage, lease lock ownership, correction audit trail, and multi-visit history separation`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenUkur) = createUserWithRoleAndToken(stack.authMgr, stack.ketuaToken, "k_ukur_6", "Ukur 6", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_u6")
        val (_, tokenPeriksaA) = createUserWithRoleAndToken(stack.authMgr, stack.ketuaToken, "k_periksa_6a", "Periksa A", PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN, "dev_p6a")
        val (_, tokenPeriksaB) = createUserWithRoleAndToken(stack.authMgr, stack.ketuaToken, "k_periksa_6b", "Periksa B", PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN, "dev_p6b")

        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Juni 1", "2026-06-10")
        val lansia = seedParticipantWithQr("psr_exam_hist", "PMW-EX07", "Bu Marni", "LANSIA", "1958-09-09", "P")

        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, lansia.participantId)
        // Masih di tahap MEASUREMENT -> tidak boleh isi pemeriksaan
        stack.visitMgr.claimVisitStage(tokenUkur, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_u6")
        try {
            stack.examMgr.saveVisitExamination(
                tokenPeriksaA,
                v1.visit.visitId,
                ExaminationInputPayload(complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED),
                actorDeviceId = "dev_p6a",
            )
            fail("Tidak boleh mengisi pemeriksaan saat masih di tahap MEASUREMENT")
        } catch (expected: VisitConflictException) {
            assertEquals("INVALID_STAGE_FOR_EXAMINATION", expected.code)
        }

        // Selesaikan MEASUREMENT -> masuk EXAMINATION
        stack.measMgr.saveVisitMeasurement(tokenUkur, v1.visit.visitId, MeasurementInputPayload(weightInput = "55,0", heightOrLengthInput = "155,0"), actorDeviceId = "dev_u6")

        // Kader A mengklaim -> Kader B ditolak menulis
        stack.visitMgr.claimVisitStage(tokenPeriksaA, v1.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION, actorDeviceId = "dev_p6a")
        try {
            stack.examMgr.saveVisitExamination(
                tokenPeriksaB,
                v1.visit.visitId,
                ExaminationInputPayload(complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED),
                actorDeviceId = "dev_p6b",
            )
            fail("Kader lain tidak boleh menyimpan pemeriksaan pada kunjungan yang diklaim Kader A")
        } catch (expected: VisitConflictException) {
            assertEquals("VISIT_LOCKED_BY_OTHER", expected.code)
        }

        // Kader A menyimpan dan Ketua mengoreksi dengan alasan koreksi
        val savedV1 = stack.examMgr.saveVisitExamination(
            tokenPeriksaA,
            v1.visit.visitId,
            ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED,
                generalCondition = "Stabil",
            ),
            actorDeviceId = "dev_p6a",
        )
        stack.examMgr.completeExaminationStage(tokenPeriksaA, savedV1.examinationId, actorDeviceId = "dev_p6a")

        val correctedV1 = stack.examMgr.updateExamination(
            actorSessionToken = stack.ketuaToken,
            examinationId = savedV1.examinationId,
            payload = ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.HAS_COMPLAINT,
                complaintText = "Pusing ringan setelah antre",
                generalCondition = "Perlu duduk istirahat",
            ),
            correctionReason = "Peserta baru menyampaikan keluhan pusing saat dikonfirmasi",
        )
        assertEquals(DatabaseConstants.ExaminationRecordStatus.CORRECTED, correctedV1.recordStatus)
        assertEquals(2L, correctedV1.version)
        assertEquals(1, correctedV1.correctionHistory.size)

        // Kunjungan ke-2 pada sesi berbeda (10 hari kemudian -> login ulang untuk sesi hari baru) tidak menimpa kunjungan ke-1
        stack.sessionMgr.closeSession(stack.ketuaToken, s1.session.sessionId)
        currentTimeMs.addAndGet(864_000_000L)
        val freshKetuaToken = (stack.authMgr.loginUser("ketua_rw04", "135790", identityStore.getOrCreateHostId(), UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL) as UserLoginOutcome.Success).sessionToken
        val freshTokenPeriksaA = (stack.authMgr.loginUser("k_periksa_6a", "246810", "dev_p6a", UserAuthAccountManager.AUTH_CHANNEL_CLIENT_HTTPS) as UserLoginOutcome.Success).sessionToken
        val freshTokenPeriksaB = (stack.authMgr.loginUser("k_periksa_6b", "246810", "dev_p6b", UserAuthAccountManager.AUTH_CHANNEL_CLIENT_HTTPS) as UserLoginOutcome.Success).sessionToken
        val freshStack = stack.copy(ketuaToken = freshKetuaToken)

        val s2 = createOpenSession(freshStack.sessionMgr, freshKetuaToken, "Sesi Juni 2", "2026-06-20")
        val v2 = freshStack.visitMgr.registerVisit(freshKetuaToken, s2.session.sessionId, lansia.participantId)
        advanceVisitFromMeasurementToExamination(freshStack, v2.visit.visitId, "55,2")
        freshStack.visitMgr.claimVisitStage(freshTokenPeriksaB, v2.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION, actorDeviceId = "dev_p6b")
        freshStack.examMgr.saveVisitExamination(
            freshTokenPeriksaB,
            v2.visit.visitId,
            ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED,
                generalCondition = "Bugar tanpa keluhan",
            ),
            actorDeviceId = "dev_p6b",
        )

        val history = freshStack.examMgr.getParticipantExaminationHistory(freshTokenPeriksaA, lansia.participantId, actorDeviceId = "dev_p6a")
        assertEquals(2, history.records.size)
        assertEquals("Bugar tanpa keluhan", history.records[0].generalCondition)
        assertEquals("Pusing ringan setelah antre", history.records[1].complaintText)
    }

    @Test
    fun `07 works end-to-end over pinned HTTPS Client with double auth and prevents NIK leakage and auto-diagnosis`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (nakesRole) = listOf(
            stack.authMgr.createCustomRole(
                stack.ketuaToken,
                "TENAGA_KESEHATAN",
                "Tenaga Kesehatan",
                "Petugas kesehatan klinis",
                PosMawarPermission.entries.map { it.code }.toSet() - PosMawarPermission.BACKUP_RESTORE.code - PosMawarPermission.ROLES_MANAGE.code,
            ),
        )
        assertNotNull(nakesRole)
        createUserWithRoleAndToken(stack.authMgr, stack.ketuaToken, "bidan_net", "Bidan Net", "TENAGA_KESEHATAN", "dev_ignored")
        val secretNik = "3374010101897777"
        val bumil = seedParticipantWithQr("psr_exam_net", "PMW-NET1", "Ibu Neti", "IBU_HAMIL", "1994-03-04", "P", nik = secretNik)
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi HTTPS 7B-3")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, bumil.participantId)
        advanceVisitFromMeasurementToExamination(stack, visit.visit.visitId, "59,0")

        val port = findFreePort()
        val (serverMgr, pairingMgr) = buildHostStack(stack)
        val startResult = serverMgr.start(requestedPort = port)
        assertTrue(startResult is HostServerStartResult.Started)

        val client = buildClientStack(pairingMgr, port, "HP Bidan Net")
        val loginRes = client.authRepo.login("bidan_net", "246810")
        assertTrue(loginRes is RemoteCallOutcome.Success)

        val claimed = client.visitRepo.claimVisitStage(visit.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION)
        assertTrue(claimed is RemoteCallOutcome.Success)

        val ctxOutcome = client.examRepo.getFormContext(visit.visit.visitId)
        assertTrue(ctxOutcome is ExaminationRemoteOutcome.Success)
        val ctx = (ctxOutcome as ExaminationRemoteOutcome.Success).data
        assertFalse(ExaminationJsonCodec.toFormContextJson(ctx).toString().contains(secretNik))

        val savedOutcome = client.examRepo.saveVisitExamination(
            visitId = visit.visit.visitId,
            payload = ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.HAS_COMPLAINT,
                complaintText = "Pusing sejak kemarin",
                clinicalFinding = "Tampak pucat ringan",
                professionalAssessment = "Perlu evaluasi pemeriksaan laboratorium dasar di Puskesmas",
                followUpStatus = "Rujuk",
                followUpPlan = "Pemeriksaan lanjutan oleh tenaga kesehatan di Puskesmas",
                workflowStatus = DatabaseConstants.ExaminationWorkflowStatus.NEEDS_FOLLOW_UP,
            ),
            participantId = ctx.participantId,
            sessionId = ctx.sessionId,
        )
        assertTrue(savedOutcome is ExaminationRemoteOutcome.Success)
        val rec = (savedOutcome as ExaminationRemoteOutcome.Success).data
        val jsonStr = ExaminationJsonCodec.toRecordSummaryJson(rec).toString()
        assertFalse("NIK tidak boleh bocor ke JSON pemeriksaan Client", jsonStr.contains(secretNik))
        assertFalse("Tidak boleh mengandung klasifikasi status gizi / diagnosis otomatis", jsonStr.contains("z_score", ignoreCase = true))

        val referredOutcome = client.examRepo.referExamination(
            examinationId = rec.examinationId,
            referralReason = "Evaluasi lanjutan ke Puskesmas",
            referralDestination = "Puskesmas Induk",
        )
        assertTrue(referredOutcome is ExaminationRemoteOutcome.Success)
        val referredData = (referredOutcome as ExaminationRemoteOutcome.Success).data
        assertEquals(DatabaseConstants.ReferralStatus.REFERRED, referredData.record.referralStatus)
        assertEquals(DatabaseConstants.VisitStage.SERVICE, referredData.visitDetail.visit.currentStage)
    }

    @Test
    fun `08 renders Examination Form, Detail, and History screens without NIK leakage`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val secretNik = "3374019999000011"
        val lansia = seedParticipantWithQr("psr_exam_ui", "PMW-UI73", "Mbah Kromo", "LANSIA", "1949-01-12", "L", nik = secretNik)
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi UI 7B-3")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, lansia.participantId)
        advanceVisitFromMeasurementToExamination(stack, visit.visit.visitId, "58,5")
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION)
        val saved = stack.examMgr.saveVisitExamination(
            stack.ketuaToken,
            visit.visit.visitId,
            ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.HAS_COMPLAINT,
                complaintText = "Sering kesemutan",
                generalCondition = "Cukup baik",
                clinicalFinding = "Mobilitas stabil",
                followUpPlan = "Anjurkan kontrol rutin bulan depan",
                workflowStatus = DatabaseConstants.ExaminationWorkflowStatus.NEEDS_ATTENTION,
                needsAttentionFlag = true,
            ),
        )

        val credStore = ClientSecureCredentialStore(
            File(context.noBackupFilesDir, "ui_7b3_ck_${UUID.randomUUID()}.json").also { tempFilesToClean += it },
            AndroidKeyStoreMasterKeyProvider("ui_7b3_ck_${UUID.randomUUID()}"),
        )
        val sessionStore = ClientUserSessionStore(
            File(context.noBackupFilesDir, "ui_7b3_sk_${UUID.randomUUID()}.json").also { tempFilesToClean += it },
            AndroidKeyStoreMasterKeyProvider("ui_7b3_sk_${UUID.randomUUID()}"),
        )
        val sessionSnapshot = ActiveUserSessionSnapshot(
            sessionToken = stack.ketuaToken,
            sessionId = "ses_ui_7b3",
            userId = stack.ketuaUserId,
            username = "ketua_rw04",
            fullName = "Ibu Ketua RW 04",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KETUA_POSYANDU,
            roleDisplayName = "Ketua Posyandu",
            hierarchyLevel = 100,
            effectivePermissions = PosMawarPermission.entries.map { it.code }.toSet(),
            boundDeviceId = identityStore.getOrCreateHostId(),
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            issuedAtEpochMs = currentTimeMs.get(),
            lastActivityAtEpochMs = currentTimeMs.get(),
            idleTimeoutMs = 1_800_000L,
            expiresAtEpochMs = currentTimeMs.get() + 86_400_000L,
        )
        sessionStore.save(sessionSnapshot)
        val vm = ExaminationViewModel(
            hostExaminationManager = stack.examMgr,
            clientExaminationRepository = ClientExaminationRepository(credStore, sessionStore),
            localSessionStore = sessionStore,
            clock = { currentTimeMs.get() },
        )
        vm.syncEnvironment(DeviceMode.HOST, sessionSnapshot)

        var activeScreen by mutableStateOf("FORM")
        composeTestRule.setContent {
            PosMawarTheme {
                when (activeScreen) {
                    "FORM" -> ExaminationFormScreen(
                        viewModel = vm,
                        visitId = visit.visit.visitId,
                        editExaminationId = null,
                        onSaved = {},
                        onStageCompleted = { _, _ -> },
                        onOpenParticipantHistory = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "DETAIL" -> ExaminationDetailScreen(
                        viewModel = vm,
                        examinationId = saved.examinationId,
                        onEditExamination = { _, _ -> },
                        onOpenParticipantHistory = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "HISTORY" -> ExaminationHistoryScreen(
                        viewModel = vm,
                        participantId = lansia.participantId,
                        onOpenDetail = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                }
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.formContext != null && !vm.uiState.value.isLoadingForm
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Mbah Kromo").assertIsDisplayed()
        composeTestRule.onNodeWithTag("examination_readonly_measurement_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("examination_form_list")
            .performScrollToNode(hasTestTag("examination_danger_sign_section"))
        composeTestRule.onNodeWithTag("examination_danger_sign_section").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        composeTestRule.runOnUiThread {
            vm.loadExaminationDetail(saved.examinationId)
            activeScreen = "DETAIL"
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.detailRecord != null && !vm.uiState.value.isLoadingDetail
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Sering kesemutan", substring = true).assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        composeTestRule.runOnUiThread {
            vm.loadParticipantHistory(lansia.participantId)
            activeScreen = "HISTORY"
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.historyBundle != null && !vm.uiState.value.isLoadingHistory
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Mbah Kromo").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `09 backup restore posmawar v9 preserves examinations, clinical findings, danger signs, and supports v8 upgrade path`(): Unit = runBlocking {
        val stack = setupHostManagers()
        stack.examMgr.configureDangerSignGuidelines(
            stack.ketuaToken,
            listOf(
                DangerSignCatalogEntry(
                    code = "BALITA_DEMAM_TINGGI",
                    formGroup = ExaminationFormGroup.BAYI_BALITA,
                    label = "Demam tinggi disertai kejang",
                    description = "Segera evaluasi petugas kesehatan",
                    sourceName = "MTBS Kemenkes RI",
                    guidelineVersion = "2024.1",
                    effectiveDate = "2024-02-01",
                    isVerifiedOfficialSource = true,
                ),
            ),
        )
        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Backup 7B3")
        val baby = seedParticipantWithQr("psr_bkp_7b3", "PMW-B73", "Anak Bima", "BALITA", "2023-05-05", "L")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, baby.participantId)
        advanceVisitFromMeasurementToExamination(stack, v1.visit.visitId, "12,5")
        stack.visitMgr.claimVisitStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.EXAMINATION)
        val saved = stack.examMgr.saveVisitExamination(
            stack.ketuaToken,
            v1.visit.visitId,
            ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.HAS_COMPLAINT,
                complaintText = "Demam sejak malam",
                generalCondition = "Tampak lesu",
                clinicalFinding = "Suhu teraba hangat",
                professionalAssessment = "Perlu evaluasi segera di Puskesmas",
                followUpStatus = "Dirujuk",
                followUpPlan = "Rujuk ke faskes dengan pengawasan orang tua",
                selectedDangerSigns = listOf(SelectedDangerSignInput("BALITA_DEMAM_TINGGI", "TENAGA_KESEHATAN")),
                needsAttentionFlag = true,
                workflowStatus = DatabaseConstants.ExaminationWorkflowStatus.NEEDS_FOLLOW_UP,
            ),
        )
        stack.examMgr.referExamination(
            stack.ketuaToken,
            saved.examinationId,
            referralReason = "Demam dengan tanda bahaya MTBS",
            referralDestination = "Puskesmas Manyaran",
        )

        val backupRepo = BackupRestoreRepository(dbManager, clock = { currentTimeMs.get() })
        val pwd = "SandiPosMawarV9!".toCharArray()
        val created = backupRepo.createBackupPackage(pwd, stack.ketuaUserId, identityStore.getOrCreateHostId())
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, created.metadata.schemaVersion)
        assertEquals(BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, created.metadata.tableCount)

        val targetDbName = "test_stage7b3_restore_${UUID.randomUUID()}.db"
        val targetDbManager = PosMawarDatabaseManager.createIsolatedForTest(context, targetDbName)
        try {
            val targetRepo = BackupRestoreRepository(targetDbManager, clock = { currentTimeMs.get() })
            val verify = targetRepo.verifyBackupPackage("stage7b3_v9.posmawar", created.bytes, pwd)
            assertTrue("Backup v9 harus siap restore", verify.isReadyForRestore)
            targetRepo.executeRestore("stage7b3_v9.posmawar", created.bytes, pwd, verify, explicitConfirmed = true)

            val restoredExam = targetDbManager.hostDatabase.examinationDao().getExaminationById(saved.examinationId)
            assertNotNull(restoredExam)
            assertEquals("Demam sejak malam", restoredExam!!.complaintText)
            assertEquals("Puskesmas Manyaran", restoredExam.referralDestination)
            assertEquals(DatabaseConstants.ExaminationWorkflowStatus.REFERRED, restoredExam.workflowStatus)
            assertEquals("MTBS Kemenkes RI", restoredExam.guidelineSourceName)
        } finally {
            runCatching { targetDbManager.closeHostDatabase() }
            runCatching { targetDbManager.clientDatabase.close() }
            context.deleteDatabase(targetDbName)
        }

        assertTrue(HostDatabaseMigrations.isMigrationPathSupported(8, 9))
    }

    // --- Helpers ---

    private data class HostTestStack(
        val authMgr: UserAuthAccountManager,
        val sessionMgr: PosyanduSessionManager,
        val visitMgr: VisitQueueManager,
        val measMgr: MeasurementManager,
        val examMgr: ExaminationManager,
        val ketuaUserId: String,
        val ketuaToken: String,
    )

    private suspend fun setupHostManagers(): HostTestStack {
        val authMgr = UserAuthAccountManager(
            databaseController = dbManager,
            hostDeviceIdProvider = { identityStore.getOrCreateHostId() },
            clock = { currentTimeMs.get() },
        )
        val ketua = authMgr.bootstrapInitialKetua(
            username = "ketua_rw04",
            fullName = "Ibu Ketua RW 04",
            pin = "135790",
        )
        val login = authMgr.loginUser(
            username = "ketua_rw04",
            pin = "135790",
            deviceId = identityStore.getOrCreateHostId(),
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Success

        val sessionMgr = PosyanduSessionManager(
            databaseController = dbManager,
            userAuthManager = authMgr,
            clock = { currentTimeMs.get() },
        )
        val visitMgr = VisitQueueManager(
            databaseController = dbManager,
            userAuthManager = authMgr,
            clock = { currentTimeMs.get() },
        )
        val measMgr = MeasurementManager(
            databaseController = dbManager,
            userAuthManager = authMgr,
            visitQueueManager = visitMgr,
            clock = { currentTimeMs.get() },
        )
        val examMgr = ExaminationManager(
            databaseController = dbManager,
            userAuthManager = authMgr,
            visitQueueManager = visitMgr,
            measurementManager = measMgr,
            clock = { currentTimeMs.get() },
        )
        return HostTestStack(authMgr, sessionMgr, visitMgr, measMgr, examMgr, ketua.user.userId, login.sessionToken)
    }

    private suspend fun advanceVisitFromMeasurementToExamination(
        stack: HostTestStack,
        visitId: String,
        weightInput: String,
    ) {
        val visitEntity = dbManager.hostDatabase.activityDao().getActiveVisitById(visitId)
        val isChild = visitEntity?.categoryAtVisit == "BAYI" || visitEntity?.categoryAtVisit == "BALITA"
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.measMgr.saveVisitMeasurement(
            stack.ketuaToken,
            visitId,
            if (isChild) {
                MeasurementInputPayload(
                    weightInput = weightInput,
                    heightOrLengthInput = "76,0",
                    heightMethod = DatabaseConstants.MeasurementHeightMethod.PANJANG_BADAN,
                    headCircumferenceInput = "45,0",
                )
            } else {
                MeasurementInputPayload(
                    weightInput = weightInput,
                    heightOrLengthInput = "155,0",
                    lilaInput = "24,5",
                )
            },
        )
    }

    private suspend fun createUserWithRoleAndToken(
        authMgr: UserAuthAccountManager,
        ketuaToken: String,
        username: String,
        fullName: String,
        roleCode: String,
        deviceId: String,
    ): Pair<com.example.data.local.host.entity.UserEntity, String> {
        val summary = authMgr.createUser(
            actorSessionToken = ketuaToken,
            username = username,
            fullName = fullName,
            nickname = null,
            roleCode = roleCode,
            initialPin = "246810",
            phoneNumber = null,
        )
        val dao = dbManager.hostDatabase.managementDao()
        if (dao.getDeviceById(deviceId) == null) {
            val now = currentTimeMs.get()
            dao.insertDevice(
                com.example.data.local.host.entity.DeviceEntity(
                    deviceId = deviceId,
                    deviceIdentifier = "id_$deviceId",
                    deviceName = "Perangkat Uji $deviceId",
                    deviceMode = "CLIENT",
                    isTrusted = true,
                    isDeleted = false,
                    createdAt = now,
                    updatedAt = now,
                    version = 1L,
                ),
            )
        }
        val login = authMgr.loginUser(
            username = username,
            pin = "246810",
            deviceId = deviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_CLIENT_HTTPS,
        ) as UserLoginOutcome.Success
        return summary.user to login.sessionToken
    }

    private suspend fun createOpenSession(
        sessionMgr: PosyanduSessionManager,
        ketuaToken: String,
        title: String,
        date: String = "2026-06-15",
    ): com.example.core.session.SessionDetailSummary {
        val created = sessionMgr.createSession(
            actorSessionToken = ketuaToken,
            request = CreateSessionRequest(title = title, sessionDate = date),
        )
        return sessionMgr.openSession(ketuaToken, created.session.sessionId)
    }

    private suspend fun seedParticipantWithQr(
        participantId: String,
        participantCode: String,
        fullName: String,
        category: String,
        birthDate: String = "2022-01-15",
        gender: String = "P",
        nik: String? = null,
    ): ParticipantEntity {
        val db = dbManager.hostDatabase
        val now = currentTimeMs.get()
        val famId = "fam_$participantId"
        db.identityDao().insertFamilySafe(
            FamilyEntity(
                familyId = famId,
                headOfFamilyName = "KK $fullName",
                address = "Jl. Mawar No. 4",
                rt = "01",
                rw = "RW 04",
                village = "Kelurahan Manyaran",
                createdAt = now,
                updatedAt = now,
            ),
        )
        val participant = ParticipantEntity(
            participantId = participantId,
            familyId = famId,
            participantCode = participantCode,
            nikNormalized = nik,
            fullName = fullName,
            normalizedName = fullName.lowercase(),
            gender = gender,
            birthDate = birthDate,
            primaryCategory = category,
            address = "Jl. Mawar No. 4",
            status = DatabaseConstants.ParticipantStatus.AKTIF,
            createdAt = now,
            updatedAt = now,
        )
        db.identityDao().insertParticipantSafe(participant)
        val qrToken = "POSMAWAR:PID:${UUID.randomUUID().toString().replace("-", "")}"
        db.identityDao().insertParticipantQr(
            ParticipantQrEntity(
                qrId = "qr_$participantId",
                participantId = participantId,
                qrToken = qrToken,
                isActive = true,
                issuedAt = now,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return participant
    }

    private fun buildHostStack(stack: HostTestStack): Pair<LocalHostServerManager, HostPairingManager> {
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
            bindHostOverride = "127.0.0.1",
            userAuthManager = stack.authMgr,
            sessionManager = stack.sessionMgr,
            visitQueueManager = stack.visitMgr,
            measurementManager = stack.measMgr,
            examinationManager = stack.examMgr,
        )
        serversToClean += serverMgr
        return serverMgr to pairingMgr
    }

    private data class ClientStack(
        val authRepo: ClientUserAuthRepository,
        val visitRepo: com.example.core.visit.ClientVisitQueueRepository,
        val examRepo: ClientExaminationRepository,
    )

    private suspend fun buildClientStack(
        pairingMgr: HostPairingManager,
        port: Int,
        deviceLabel: String,
    ): ClientStack {
        val clientDbName = "stage7b3_cli_${UUID.randomUUID()}.db"
        val localClientDb = Room.databaseBuilder(
            context,
            PosMawarClientDatabase::class.java,
            clientDbName,
        ).allowMainThreadQueries().build()
        clientDbsToClean += localClientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage7b3_ck_${UUID.randomUUID()}.json")
        val sesFile = File(context.noBackupFilesDir, "stage7b3_sk_${UUID.randomUUID()}.json")
        tempFilesToClean += credFile
        tempFilesToClean += sesFile

        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("7b3_c_${UUID.randomUUID()}"))
        val sesStore = ClientUserSessionStore(sesFile, AndroidKeyStoreMasterKeyProvider("7b3_s_${UUID.randomUUID()}"))

        val pairingRepo = ClientPairingRepository(
            clientDatabase = localClientDb,
            credentialStore = credStore,
            clock = { currentTimeMs.get() },
            deviceNameProvider = { deviceLabel },
        )
        val inv = pairingMgr.generateInvitation("127.0.0.1", port)
        val waiting = pairingRepo.startPairingFromQrText(inv.qrPayloadString, deviceLabel) as ClientPairingStepOutcome.WaitingHostApproval
        pairingMgr.approveDeviceRequest(waiting.clientDeviceId)
        val paired = pairingRepo.pollOnce(waiting)
        assertTrue(paired is ClientPairingStepOutcome.Paired)

        return ClientStack(
            authRepo = ClientUserAuthRepository(credStore, sesStore),
            visitRepo = com.example.core.visit.ClientVisitQueueRepository(credStore, sesStore),
            examRepo = ClientExaminationRepository(credStore, sesStore),
        )
    }

    private fun findFreePort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private class Stage7B3TestNetworkProvider(
        initial: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val state = MutableStateFlow(initial)
        override val networkState: StateFlow<NetworkConnectivityState> = state.asStateFlow()
        override fun refreshNow(): NetworkConnectivityState = state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit
    }
}
