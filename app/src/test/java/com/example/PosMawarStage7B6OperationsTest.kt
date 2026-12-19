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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.AuthorizationException
import com.example.core.auth.ClientUserAuthRepository
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.examination.ExaminationInputPayload
import com.example.core.examination.ExaminationManager
import com.example.core.followup.FollowUpCreatePayload
import com.example.core.followup.FollowUpManager
import com.example.core.followup.ReferralCreatePayload
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.hostserver.LocalNetworkStateProvider
import com.example.core.hostserver.NetworkConnectivityState
import com.example.core.measurement.MeasurementInputPayload
import com.example.core.measurement.MeasurementManager
import com.example.core.model.DeviceMode
import com.example.core.model.ParticipantCategory
import com.example.core.operations.ClientOperationalRepository
import com.example.core.operations.CloseSessionWithReviewRequest
import com.example.core.operations.CompleteVisitRequest
import com.example.core.operations.CorrectClosedSessionRequest
import com.example.core.operations.CorrectCompletedVisitRequest
import com.example.core.operations.OperationalJsonCodec
import com.example.core.operations.OperationalRemoteOutcome
import com.example.core.operations.RecordStageExceptionRequest
import com.example.core.operations.VisitCompletionAndSessionSummaryManager
import com.example.core.pairing.ClientPairingRepository
import com.example.core.pairing.ClientPairingStepOutcome
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.HostPairingVaultStore
import com.example.core.service.ServiceInputPayload
import com.example.core.service.ServiceManager
import com.example.core.session.CreateSessionRequest
import com.example.core.session.PosyanduSessionManager
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitQueueManager
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.data.repository.BackupRestoreRepository
import com.example.ui.screens.SessionClosingReviewScreen
import com.example.ui.screens.SessionOperationalSummaryScreen
import com.example.ui.screens.VisitCompletionScreen
import com.example.ui.screens.VisitSummaryScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.OperationalViewModel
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage7B6OperationsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var identityStore: HostIdentityStore
    private lateinit var networkProvider: Stage7B6TestNetworkProvider

    private val currentTimeMs = AtomicLong(1_765_400_000_000L)
    private val serversToClean = mutableListOf<LocalHostServerManager>()
    private val clientDbsToClean = mutableListOf<Pair<PosMawarClientDatabase, String>>()
    private val tempFilesToClean = mutableListOf<File>()

    private lateinit var tlsFile: File
    private lateinit var hostVaultFile: File
    private val sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("posmawar_test_7b6_tls_${UUID.randomUUID()}")
    private val sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("posmawar_test_7b6_vault_${UUID.randomUUID()}")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("posmawar_host_server_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        val runId = UUID.randomUUID().toString().replace("-", "").take(10)
        hostDbName = "posmawar_7b6_host_$runId.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        networkProvider = Stage7B6TestNetworkProvider(
            NetworkConnectivityState(
                wifiConnected = true,
                hotspotActive = false,
                localIpAddress = "127.0.0.1",
                availableLocalIpv4s = listOf("127.0.0.1"),
                activeInterfaceName = "wlan0",
            ),
        )
        tlsFile = File(context.noBackupFilesDir, "stage7b6_tls_$runId.json")
        hostVaultFile = File(context.noBackupFilesDir, "stage7b6_vault_$runId.json")
        tempFilesToClean += tlsFile
        tempFilesToClean += hostVaultFile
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
        clientDbsToClean.forEach { (db, name) ->
            runCatching { db.close() }
            runCatching { context.deleteDatabase(name) }
        }
        clientDbsToClean.clear()
        runCatching { dbManager.closeHostDatabase() }
        runCatching { dbManager.clientDatabase.close() }
        runCatching { context.deleteDatabase(hostDbName) }
        tempFilesToClean.forEach { it.delete() }
        tempFilesToClean.clear()
    }

    @Test
    fun `penyelesaian kunjungan normal menolak jika ada tahap wajib belum selesai namun mengizinkan dengan pengecualian beralasan`() = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Posyandu Desember", "2026-12-10")
        val p = seedParticipantWithQr("psr_7b6_01", "PM-7B6-01", "Balita Bima", ParticipantCategory.BALITA.name, "2024-03-01", "L")
        val reg = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p.participantId)

        // Baru terdaftar: belum ada measurement/exam/service -> penyelesaian wajib ditolak
        val initialChecklist = stack.opMgr.getVisitCompletionChecklist(stack.ketuaToken, reg.visit.visitId)
        assertFalse(initialChecklist.canCompleteVisit)
        assertEquals(3, initialChecklist.uncompletedRequiredStages.size)

        try {
            stack.opMgr.completeVisit(
                stack.ketuaToken,
                reg.visit.visitId,
                CompleteVisitRequest(
                    completionDecision = DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE,
                    idempotencyKey = "idem_should_fail",
                ),
            )
            fail("Penyelesaian kunjungan dengan tahap belum lengkap wajib ditolak")
        } catch (ex: VisitConflictException) {
            assertEquals("INCOMPLETE_STAGES", ex.code)
        }

        // Lakukan pengukuran saja, lalu tandai EXAMINATION & SERVICE sebagai pengecualian terkendali
        stack.visitMgr.claimVisitStage(stack.ketuaToken, reg.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.measMgr.saveVisitMeasurement(
            stack.ketuaToken,
            reg.visit.visitId,
            MeasurementInputPayload(
                weightInput = "12,0",
                heightOrLengthInput = "88,0",
                heightMethod = DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN,
                headCircumferenceInput = "48,0",
            ),
        )

        // Alasan < 5 karakter wajib ditolak
        try {
            stack.opMgr.recordStageException(
                stack.ketuaToken,
                reg.visit.visitId,
                RecordStageExceptionRequest(
                    stationCode = DatabaseConstants.VisitStage.EXAMINATION,
                    exceptionCode = DatabaseConstants.StageExceptionCode.PARTICIPANT_LEFT,
                    reason = "abc",
                ),
            )
            fail("Alasan pengecualian < 5 karakter wajib ditolak")
        } catch (_: IllegalArgumentException) {
        }

        stack.opMgr.recordStageException(
            stack.ketuaToken,
            reg.visit.visitId,
            RecordStageExceptionRequest(
                stationCode = DatabaseConstants.VisitStage.EXAMINATION,
                exceptionCode = DatabaseConstants.StageExceptionCode.PARTICIPANT_LEFT,
                reason = "Anak rewel dan ibu harus pulang lebih cepat",
            ),
        )
        stack.opMgr.recordStageException(
            stack.ketuaToken,
            reg.visit.visitId,
            RecordStageExceptionRequest(
                stationCode = DatabaseConstants.VisitStage.SERVICE,
                exceptionCode = DatabaseConstants.StageExceptionCode.STAGE_NOT_REQUIRED,
                reason = "Konseling sudah dijadwalkan ulang pada sesi berikutnya",
            ),
        )

        // Pastikan tidak ada baris pemeriksaan atau layanan palsu yang dibuat otomatis
        assertTrue(dbManager.hostDatabase.examinationDao().getExaminationsForVisit(reg.visit.visitId).isEmpty())
        assertTrue(dbManager.hostDatabase.serviceDao().getActiveServicesForVisit(reg.visit.visitId).isEmpty())

        // Sekarang kunjungan boleh diselesaikan dengan keputusan COMPLETED_WITH_EXCEPTION
        val completed = stack.opMgr.completeVisit(
            stack.ketuaToken,
            reg.visit.visitId,
            CompleteVisitRequest(
                completionDecision = DatabaseConstants.VisitCompletionDecision.COMPLETED_WITH_EXCEPTION,
                completionNote = "Diselesaikan dengan pengecualian karena peserta pulang lebih awal",
                idempotencyKey = "idem_exc_complete_01",
            ),
        )
        assertEquals(DatabaseConstants.VisitStatus.COMPLETED, completed.visitStatus)
        assertEquals(DatabaseConstants.VisitStage.COMPLETED, completed.currentStage)
        assertEquals(DatabaseConstants.VisitCompletionDecision.COMPLETED_WITH_EXCEPTION, completed.completionDecision)
        assertNotNull(completed.completedAt)
        assertNull(completed.activeLease)

        // Retry idempotency pada kunjungan yang sama mengembalikan status sukses tanpa duplikasi audit
        val beforeAuditCount = dbManager.hostDatabase.syncSecurityDao().getAuditLogsForRecord("visits", reg.visit.visitId).size
        val replayed = stack.opMgr.completeVisit(
            stack.ketuaToken,
            reg.visit.visitId,
            CompleteVisitRequest(
                completionDecision = DatabaseConstants.VisitCompletionDecision.COMPLETED_WITH_EXCEPTION,
                completionNote = "Diselesaikan dengan pengecualian karena peserta pulang lebih awal",
                idempotencyKey = "idem_exc_complete_01",
            ),
        )
        assertEquals(DatabaseConstants.VisitStatus.COMPLETED, replayed.visitStatus)
        assertEquals(
            beforeAuditCount,
            dbManager.hostDatabase.syncSecurityDao().getAuditLogsForRecord("visits", reg.visit.visitId).size,
        )
    }

    @Test
    fun `lease aktif kader lain memblokir penyelesaian dan tindak lanjut atau rujukan terbuka tidak memblokir penyelesaian`() = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Posyandu Mawar", "2026-12-11")
        val (_, kaderLayananToken) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_layanan_7b6",
            "Kader Layanan Uji",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_layanan_7b6",
        )
        val p = seedParticipantWithQr("psr_7b6_02", "PM-7B6-02", "Ibu Rina", ParticipantCategory.IBU_HAMIL.name, "1996-06-12", "P")
        val reg = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p.participantId)
        advanceVisitWithService(stack, reg.visit.visitId)

        // Buat follow-up OPEN & referral RECOMMENDED (belum selesai)
        val fu = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = p.participantId,
                visitId = reg.visit.visitId,
                sessionId = session.session.sessionId,
                sourceType = DatabaseConstants.FollowUpSourceType.MANUAL,
                categoryCode = "PEMANTAUAN_ULANG_POSYANDU",
                activityType = DatabaseConstants.FollowUpActivityType.POSYANDU_MONITORING,
                reason = "Pemantauan LiLA dan berat badan ibu hamil bulan depan",
                priority = DatabaseConstants.FollowUpPriority.PRIORITAS,
                plannedDate = "2027-01-10",
            ),
        )
        val ref = stack.followUpMgr.createReferral(
            stack.ketuaToken,
            ReferralCreatePayload(
                participantId = p.participantId,
                visitId = reg.visit.visitId,
                sessionId = session.session.sessionId,
                followUpId = fu.followUpId,
                referralReason = "Konsultasi lanjutan kehamilan ke Puskesmas",
                destinationFacility = "Puskesmas Manyaran",
                referralDate = "2026-12-12",
            ),
        )
        assertEquals(DatabaseConstants.FollowUpStatus.SCHEDULED, fu.status)
        assertEquals(DatabaseConstants.FollowUpReferralStatus.RECOMMENDED, ref.status)

        // Kader lain mengklaim meja layanan -> Ketua dari perangkat Host terblokir saat coba selesaikan
        stack.visitMgr.claimVisitStage(
            actorSessionToken = kaderLayananToken,
            visitId = reg.visit.visitId,
            stationType = DatabaseConstants.VisitStage.SERVICE,
            actorDeviceId = "dev_layanan_7b6",
        )
        val checklistForKetua = stack.opMgr.getVisitCompletionChecklist(stack.ketuaToken, reg.visit.visitId)
        assertTrue(checklistForKetua.isLeaseHeldByOther)
        assertFalse(checklistForKetua.canCompleteVisit)

        try {
            stack.opMgr.completeVisit(
                stack.ketuaToken,
                reg.visit.visitId,
                CompleteVisitRequest(completionDecision = DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE),
            )
            fail("Kunjungan dengan lease aktif petugas lain tidak boleh diselesaikan")
        } catch (ex: VisitConflictException) {
            assertEquals("VISIT_LOCKED_BY_OTHER", ex.code)
        }

        // Kader layanan pemegang lease menyelesaikan sendiri -> lease otomatis dilepas & tindak lanjut/rujukan terbuka tidak memblokir!
        val completed = stack.opMgr.completeVisit(
            kaderLayananToken,
            reg.visit.visitId,
            CompleteVisitRequest(
                completionDecision = DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE,
                completionNote = "Seluruh meja selesai dan rujukan sudah tercatat",
                idempotencyKey = "idem_kader_complete_02",
            ),
            actorDeviceId = "dev_layanan_7b6",
        )
        assertEquals(DatabaseConstants.VisitStatus.COMPLETED, completed.visitStatus)
        assertNull("Lease aktif wajib otomatis dilepas setelah selesai", dbManager.hostDatabase.activityDao().getActiveLeaseForVisit(reg.visit.visitId))
        assertEquals(1, completed.openFollowUpsCount)
        assertEquals(1, completed.unfinishedReferralsCount)
    }

    @Test
    fun `kunjungan selesai mengunci input baru pengukuran pemeriksaan layanan dan koreksi resmi wajib izin ketua serta audit`() = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Posyandu Terpadu", "2026-12-12")
        val (_, kaderLayananToken) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_svc_lock",
            "Kader Layanan Kunci",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_svc_lock",
        )
        val p = seedParticipantWithQr("psr_7b6_03", "PM-7B6-03", "Mbah Karto", ParticipantCategory.LANSIA.name, "1958-04-02", "L")
        val reg = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p.participantId)
        advanceVisitWithService(stack, reg.visit.visitId)

        val completed = stack.opMgr.completeVisit(
            stack.ketuaToken,
            reg.visit.visitId,
            CompleteVisitRequest(
                completionDecision = DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE,
                completionNote = "Selesai lengkap",
            ),
        )
        assertEquals(DatabaseConstants.VisitStatus.COMPLETED, completed.visitStatus)

        // Setelah kunjungan selesai, penyimpanan baru pengukuran / pemeriksaan / layanan & pengecualian harus ditolak
        try {
            stack.measMgr.saveVisitMeasurement(
                stack.ketuaToken,
                reg.visit.visitId,
                MeasurementInputPayload(weightInput = "63,0", heightOrLengthInput = "161,0"),
            )
            fail("Pengukuran baru pada kunjungan COMPLETED wajib ditolak")
        } catch (ex: VisitConflictException) {
            assertTrue(ex.code == "VISIT_NOT_ACTIVE" || ex.code == "VISIT_COMPLETED_LOCKED")
        }

        try {
            stack.examMgr.saveVisitExamination(
                stack.ketuaToken,
                reg.visit.visitId,
                ExaminationInputPayload(complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED),
            )
            fail("Pemeriksaan baru pada kunjungan COMPLETED wajib ditolak")
        } catch (ex: VisitConflictException) {
            assertTrue(ex.code == "VISIT_NOT_ACTIVE" || ex.code == "VISIT_COMPLETED_LOCKED")
        }

        val catItem = stack.serviceMgr.getCatalog(stack.ketuaToken, categoryGroup = "LANSIA").first()
        try {
            stack.serviceMgr.saveVisitService(
                stack.ketuaToken,
                reg.visit.visitId,
                ServiceInputPayload(
                    catalogItemId = catItem.catalogItemId,
                    serviceName = catItem.serviceName,
                    recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                ),
            )
            fail("Layanan baru pada kunjungan COMPLETED wajib ditolak")
        } catch (ex: VisitConflictException) {
            assertTrue(ex.code == "VISIT_NOT_ACTIVE" || ex.code == "VISIT_COMPLETED_LOCKED")
        }

        try {
            stack.opMgr.recordStageException(
                stack.ketuaToken,
                reg.visit.visitId,
                RecordStageExceptionRequest(
                    stationCode = DatabaseConstants.VisitStage.SERVICE,
                    exceptionCode = DatabaseConstants.StageExceptionCode.OTHER_CONDITION,
                    reason = "Coba ubah stasiun setelah selesai tanpa izin koreksi",
                ),
            )
            fail("Pengecualian tahap pada kunjungan COMPLETED wajib ditolak")
        } catch (ex: VisitConflictException) {
            assertEquals("VISIT_COMPLETED_LOCKED", ex.code)
        }

        // Kader biasa dilarang melakukan koreksi resmi kunjungan selesai (default-deny)
        try {
            stack.opMgr.correctCompletedVisit(
                kaderLayananToken,
                reg.visit.visitId,
                CorrectCompletedVisitRequest(
                    action = DatabaseConstants.VisitCorrectionAction.FLAG_FOR_CORRECTION,
                    reason = "Coba koreksi tanpa izin ketua",
                ),
                actorDeviceId = "dev_svc_lock",
            )
            fail("Kader biasa tanpa visits.correct_completed wajib ditolak")
        } catch (_: AuthorizationException) {
        }

        // Ketua melakukan koreksi catatan & tandai koreksi resmi dengan snapshot audit BEFORE/AFTER
        val flagged = stack.opMgr.correctCompletedVisit(
            stack.ketuaToken,
            reg.visit.visitId,
            CorrectCompletedVisitRequest(
                action = DatabaseConstants.VisitCorrectionAction.FLAG_FOR_CORRECTION,
                reason = "Perlu verifikasi ulang satuan berat badan",
                targetStage = DatabaseConstants.VisitStage.MEASUREMENT,
                expectedVersion = completed.visitVersion,
            ),
        )
        assertTrue(flagged.requiresCorrection)
        assertEquals(
            DatabaseConstants.VisitStageDisposition.NEEDS_CORRECTION,
            flagged.stages.first { it.stageCode == DatabaseConstants.VisitStage.MEASUREMENT }.stageDisposition,
        )

        val audits = dbManager.hostDatabase.syncSecurityDao().getAuditLogsForRecord("visits", reg.visit.visitId)
        assertTrue(audits.any { it.action == DatabaseConstants.AuditAction.VISIT_CORRECTION_FLAGGED && it.summary.contains("BEFORE=") && it.summary.contains("AFTER=") })

        // Ketua membuka kembali tahap MEASUREMENT untuk koreksi resmi saat sesi OPEN
        val reopened = stack.opMgr.correctCompletedVisit(
            stack.ketuaToken,
            reg.visit.visitId,
            CorrectCompletedVisitRequest(
                action = DatabaseConstants.VisitCorrectionAction.REOPEN_STAGE_FOR_CORRECTION,
                reason = "Buka tahap pengukuran untuk revisi resmi",
                targetStage = DatabaseConstants.VisitStage.MEASUREMENT,
                expectedVersion = flagged.visitVersion,
            ),
        )
        assertEquals(DatabaseConstants.VisitStatus.IN_PROGRESS, reopened.visitStatus)
        assertEquals(DatabaseConstants.VisitStage.MEASUREMENT, reopened.currentStage)
    }

    @Test
    fun `ringkasan kunjungan ter-filter permission dan bebas dari NIK PIN maupun token pada payload JSON`() = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Posyandu Ceria", "2026-12-13")
        val (_, kaderDaftarToken) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_daftar_priv",
            "Kader Pendaftaran Privasi",
            PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
            "dev_daftar_priv",
        )
        val secretNik = "3374998877665544"
        val p = seedParticipantWithQr("psr_7b6_04", "PM-7B6-04", "Bayi Alesha", ParticipantCategory.BAYI.name, "2026-07-10", "P", nik = secretNik)
        val reg = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p.participantId)
        advanceVisitWithService(stack, reg.visit.visitId)

        // Tambahkan layanan "tidak diberikan" & catatan klinis Nakes untuk menguji filter
        stack.visitMgr.claimVisitStage(stack.ketuaToken, reg.visit.visitId, DatabaseConstants.VisitStage.SERVICE)
        val catSupp = stack.serviceMgr.getCatalog(stack.ketuaToken, categoryGroup = "BAYI_BALITA").first { it.requiresAuthorizedClinicalRole }
        stack.serviceMgr.saveVisitService(
            stack.ketuaToken,
            reg.visit.visitId,
            ServiceInputPayload(
                catalogItemId = catSupp.catalogItemId,
                serviceName = catSupp.serviceName,
                recordingKind = DatabaseConstants.ServiceRecordingKind.NOT_PROVIDED,
                notProvidedReason = "Usia bayi belum memenuhi jadwal kapsul vitamin A",
            ),
        )
        stack.opMgr.completeVisit(
            stack.ketuaToken,
            reg.visit.visitId,
            CompleteVisitRequest(completionDecision = DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE),
        )

        // 1. Ketua melihat ringkasan lengkap + temuan klinis
        val ketuaSummary = stack.opMgr.getVisitOperationalSummary(stack.ketuaToken, reg.visit.visitId)
        assertFalse(ketuaSummary.measurementsHiddenByPermission)
        assertFalse(ketuaSummary.examinationsHiddenByPermission)
        assertFalse(ketuaSummary.clinicalFindingsRestricted)
        assertEquals(1, ketuaSummary.measurements.size)
        assertEquals(1, ketuaSummary.examinations.size)
        assertEquals("Observasi rutin kunjungan", ketuaSummary.examinations.first().clinicalFinding)
        assertEquals(1, ketuaSummary.servicesProvided.size)
        assertEquals(1, ketuaSummary.servicesNotProvidedOrDeferred.size)

        val serializedKetua = OperationalJsonCodec.toVisitOperationalSummaryJson(ketuaSummary).toString()
        assertFalse("Payload ringkasan tidak boleh mengandung NIK peserta", serializedKetua.contains(secretNik))
        assertFalse("Payload ringkasan tidak boleh mengandung PIN", serializedKetua.contains("135790"))
        assertFalse("Payload ringkasan tidak boleh mengandung token sesi", serializedKetua.contains(stack.ketuaToken))

        // 2. Kader Pendaftaran tidak punya MEASUREMENTS_VIEW & EXAMINATIONS_VIEW -> tersembunyi oleh permission
        val daftarSummary = stack.opMgr.getVisitOperationalSummary(kaderDaftarToken, reg.visit.visitId, "dev_daftar_priv")
        assertTrue(daftarSummary.measurementsHiddenByPermission)
        assertTrue(daftarSummary.measurements.isEmpty())
        assertTrue(daftarSummary.examinationsHiddenByPermission)
        assertTrue(daftarSummary.examinations.isEmpty())
    }

    @Test
    fun `rekap operasional sesi menghitung peserta unik vs total kunjungan kategori 4 kelompok dan tinjauan tutup sesi tidak menghapus data terbuka`() = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Posyandu Desember RW 04", "2026-12-15")
        val (_, kaderLayananToken) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_svc_close_deny",
            "Kader Layanan",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_svc_close",
        )

        val pBayi = seedParticipantWithQr("psr_7b6_u1", "PM-U1", "Balita Sinta", ParticipantCategory.BALITA.name, "2024-01-12", "P")
        val pHamil = seedParticipantWithQr("psr_7b6_u2", "PM-U2", "Ibu Dewi", ParticipantCategory.IBU_HAMIL.name, "1995-08-20", "P")
        val pNifas = seedParticipantWithQr("psr_7b6_u3", "PM-U3", "Ibu Nisa", ParticipantCategory.IBU_NIFAS_MENYUSUI.name, "1997-02-11", "P")
        val pLansia = seedParticipantWithQr("psr_7b6_u4", "PM-U4", "Bapak Darmo", ParticipantCategory.LANSIA.name, "1955-11-01", "L")

        // Kunjungan 1: Bayi selesai + 1 follow-up OPEN
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, pBayi.participantId)
        advanceVisitWithService(stack, v1.visit.visitId)
        stack.opMgr.completeVisit(stack.ketuaToken, v1.visit.visitId, CompleteVisitRequest(DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE))
        val openFu = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = pBayi.participantId,
                visitId = v1.visit.visitId,
                sessionId = session.session.sessionId,
                sourceType = DatabaseConstants.FollowUpSourceType.MANUAL,
                categoryCode = "KUNJUNGAN_RUMAH",
                activityType = DatabaseConstants.FollowUpActivityType.HOME_VISIT,
                reason = "Kunjungan rumah pemantauan pola makan balita",
                priority = DatabaseConstants.FollowUpPriority.SEGERA,
                plannedDate = "2026-12-20",
            ),
        )

        // Kunjungan 2 (dibatalkan) + Kunjungan 3 (didaftarkan ulang untuk peserta yang sama pHamil -> menguji uniqueParticipantsCount vs totalVisits)
        val v2Cancelled = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, pHamil.participantId)
        stack.visitMgr.cancelVisit(stack.ketuaToken, v2Cancelled.visit.visitId, "Salah pilih jadwal peserta lalu didaftarkan ulang")
        val v3 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, pHamil.participantId)
        advanceVisitWithService(stack, v3.visit.visitId)
        val openRef = stack.followUpMgr.createReferral(
            stack.ketuaToken,
            ReferralCreatePayload(
                participantId = pHamil.participantId,
                visitId = v3.visit.visitId,
                sessionId = session.session.sessionId,
                referralReason = "Evaluasi ANC lanjutan di Puskesmas",
                destinationFacility = "Puskesmas Manyaran",
                referralDate = "2026-12-16",
            ),
        )

        // Kunjungan 4: Nifas selesai + Kunjungan 5: Lansia masih belum selesai
        val v4 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, pNifas.participantId)
        advanceVisitWithService(stack, v4.visit.visitId)
        stack.opMgr.completeVisit(stack.ketuaToken, v4.visit.visitId, CompleteVisitRequest(DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE))
        val v5Unfinished = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, pLansia.participantId)

        val opSum = stack.opMgr.getSessionOperationalSummary(stack.ketuaToken, session.session.sessionId)
        assertEquals(5, opSum.totalVisits)
        assertEquals(4, opSum.uniqueParticipantsCount)
        assertEquals(2, opSum.completedVisits)
        assertEquals(2, opSum.unfinishedVisits) // v3 + v5Unfinished
        assertEquals(1, opSum.cancelledVisits) // v2Cancelled
        assertEquals(1, opSum.categoryBreakdown.first { it.categoryGroup == DatabaseConstants.SessionCategoryScope.BAYI_BALITA }.visitCount)
        assertEquals(1, opSum.categoryBreakdown.first { it.categoryGroup == DatabaseConstants.SessionCategoryScope.IBU_HAMIL }.visitCount)
        assertEquals(1, opSum.categoryBreakdown.first { it.categoryGroup == DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI }.visitCount)
        assertEquals(1, opSum.categoryBreakdown.first { it.categoryGroup == DatabaseConstants.SessionCategoryScope.LANSIA }.visitCount)
        assertEquals(1, opSum.openFollowUpsCount)
        assertEquals(1, opSum.unfinishedReferralsCount)
        assertTrue(opSum.attentionVisits.any { it.visitId == v3.visit.visitId })
        assertTrue(opSum.attentionVisits.any { it.visitId == v5Unfinished.visit.visitId })

        // Kader biasa tidak boleh menutup sesi dengan tinjauan
        try {
            stack.opMgr.closeSessionWithReview(
                kaderLayananToken,
                session.session.sessionId,
                CloseSessionWithReviewRequest(closingNote = "Coba tutup oleh kader"),
                actorDeviceId = "dev_svc_close",
            )
            fail("Kader biasa wajib ditolak saat menutup sesi")
        } catch (_: AuthorizationException) {
        }

        // Ketua menutup sesi secara resmi dengan kunci idempotency
        val closedReview = stack.opMgr.closeSessionWithReview(
            stack.ketuaToken,
            session.session.sessionId,
            CloseSessionWithReviewRequest(
                closingNote = "Kegiatan Posyandu berjalan tertib; 2 kunjungan belum selesai & tindak lanjut tetap dipantau",
                idempotencyKey = "idem_close_ses_01",
            ),
        )
        assertTrue(closedReview.operationalSummary.isClosed)
        assertEquals(DatabaseConstants.SessionStatus.CLOSED, closedReview.operationalSummary.sessionStatus)
        assertNotNull(closedReview.closingSummarySnapshot)
        assertEquals(4, closedReview.closingSummarySnapshot!!.distinctParticipantsPreserved)

        // Retry idempotency pada sesi yang sudah ditutup tetap sukses tanpa error
        val replayClose = stack.opMgr.closeSessionWithReview(
            stack.ketuaToken,
            session.session.sessionId,
            CloseSessionWithReviewRequest(
                closingNote = "Kegiatan Posyandu berjalan tertib; 2 kunjungan belum selesai & tindak lanjut tetap dipantau",
                idempotencyKey = "idem_close_ses_01",
            ),
        )
        assertTrue(replayClose.operationalSummary.isClosed)

        // Verifikasi data historis, kunjungan belum selesai, tindak lanjut terbuka, dan rujukan tetap UTUH
        assertNotNull(dbManager.hostDatabase.activityDao().getActiveVisitById(v3.visit.visitId))
        assertNotNull(dbManager.hostDatabase.activityDao().getActiveVisitById(v5Unfinished.visit.visitId))
        assertEquals(DatabaseConstants.FollowUpStatus.SCHEDULED, dbManager.hostDatabase.followUpDao().getFollowUpById(openFu.followUpId)!!.status)
        assertEquals(DatabaseConstants.FollowUpReferralStatus.RECOMMENDED, dbManager.hostDatabase.followUpDao().getReferralById(openRef.referralId)!!.status)

        // Setelah sesi CLOSED, pendaftaran kunjungan baru ditolak namun koreksi resmi catatan sesi tertutup oleh Ketua diizinkan
        try {
            stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, pBayi.participantId)
            fail("Sesi CLOSED tidak boleh menerima pendaftaran kunjungan baru")
        } catch (_: VisitConflictException) {
        }

        val correctedSession = stack.opMgr.correctClosedSession(
            stack.ketuaToken,
            session.session.sessionId,
            CorrectClosedSessionRequest(
                reason = "Menambahkan nomor berita acara arsip sesi",
                closingNote = "Kegiatan selesai tertib - Berita Acara #BA-12-2026",
                expectedVersion = replayClose.operationalSummary.sessionVersion,
            ),
        )
        assertEquals(1, correctedSession.operationalSummary.correctionCount)
        assertEquals("Kegiatan selesai tertib - Berita Acara #BA-12-2026", correctedSession.operationalSummary.closingNote)
    }

    @Test
    fun `komunikasi HTTPS ter-pinning Host-Client tahap 7B6 dan backup restore posmawar menjaga seluruh data tetap utuh`() = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Posyandu Pinned 7B6", "2026-12-18")
        val p = seedParticipantWithQr("psr_7b6_net", "PM-NET-01", "Balita Zaki", ParticipantCategory.BALITA.name, "2024-06-01", "L")
        val reg = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p.participantId)
        advanceVisitWithService(stack, reg.visit.visitId)

        val (serverMgr, pairingMgr) = buildHostStack(stack)
        val port = findFreePort()
        val started = serverMgr.start(requestedPort = port)
        assertTrue(started is HostServerStartResult.Started || started is HostServerStartResult.AlreadyRunning)

        val cli = buildClientStack(pairingMgr, port, "Tablet Meja Penutup")
        val login = cli.authRepo.login("ketua", "135790")
        assertTrue(login is com.example.core.auth.RemoteCallOutcome.Success)

        val checklistRes = cli.opRepo.getVisitCompletionChecklist(reg.visit.visitId)
        assertTrue(checklistRes is OperationalRemoteOutcome.Success)
        val checklist = (checklistRes as OperationalRemoteOutcome.Success).data
        assertTrue(checklist.canCompleteVisit)

        // Simulasi konflik optimistik versi (VERSION_CONFLICT -> HTTP 409)
        val staleRes = cli.opRepo.completeVisit(
            reg.visit.visitId,
            CompleteVisitRequest(
                completionDecision = DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE,
                expectedVersion = checklist.visitVersion + 99L,
            ),
        )
        assertTrue(staleRes is OperationalRemoteOutcome.Error)
        assertEquals(409, (staleRes as OperationalRemoteOutcome.Error).httpStatusCode)

        // Selesaikan kunjungan melalui jalur Client HTTPS ter-pinning
        val completeRes = cli.opRepo.completeVisit(
            reg.visit.visitId,
            CompleteVisitRequest(
                completionDecision = DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE,
                completionNote = "Selesai via Client HTTPS ter-pinning",
                idempotencyKey = "idem_cli_complete_01",
                expectedVersion = checklist.visitVersion,
            ),
        )
        assertTrue(completeRes is OperationalRemoteOutcome.Success)
        assertEquals(DatabaseConstants.VisitStatus.COMPLETED, (completeRes as OperationalRemoteOutcome.Success).data.visitStatus)

        // Ambil ringkasan kunjungan & rekap operasional sesi via Client
        val visitSumRes = cli.opRepo.getVisitOperationalSummary(reg.visit.visitId)
        assertTrue(visitSumRes is OperationalRemoteOutcome.Success)
        assertEquals("Selesai via Client HTTPS ter-pinning", (visitSumRes as OperationalRemoteOutcome.Success).data.visit.completionNote)

        val sesOpRes = cli.opRepo.getSessionOperationalSummary(session.session.sessionId)
        assertTrue(sesOpRes is OperationalRemoteOutcome.Success)
        assertEquals(1, (sesOpRes as OperationalRemoteOutcome.Success).data.completedVisits)

        // Tutup sesi dengan tinjauan via Client
        val reviewRes = cli.opRepo.getSessionClosingReview(session.session.sessionId)
        assertTrue(reviewRes is OperationalRemoteOutcome.Success)
        val sesVersion = (reviewRes as OperationalRemoteOutcome.Success).data.operationalSummary.sessionVersion

        val closeRes = cli.opRepo.closeSessionWithReview(
            session.session.sessionId,
            CloseSessionWithReviewRequest(
                closingNote = "Ditutup melalui tablet Ketua ter-pinning",
                idempotencyKey = "idem_cli_sclose_01",
                expectedVersion = sesVersion,
            ),
        )
        assertTrue(closeRes is OperationalRemoteOutcome.Success)
        assertTrue((closeRes as OperationalRemoteOutcome.Success).data.operationalSummary.isClosed)

        serverMgr.stop(explicitUserAction = false)

        // Uji Backup & Restore `.posmawar` mempertahankan data v12 (36 tabel)
        val backupRepo = BackupRestoreRepository(dbManager, clock = { currentTimeMs.get() })
        val pwd = "KunciPosmawar7B6!#2026".toCharArray()
        val createdPkg = backupRepo.createBackupPackage(pwd, stack.ketuaUserId, identityStore.getOrCreateHostId())
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, createdPkg.metadata.schemaVersion)
        assertEquals(BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, createdPkg.metadata.tableCount)

        // Restore ke database Host terisolasi baru untuk memverifikasi keutuhan data v12
        val targetDbName = "test_stage7b6_restore_${UUID.randomUUID()}.db"
        val targetDbManager = PosMawarDatabaseManager.createIsolatedForTest(context, targetDbName)
        try {
            val targetRepo = BackupRestoreRepository(targetDbManager, clock = { currentTimeMs.get() })
            val verify = targetRepo.verifyBackupPackage("stage7b6_v12.posmawar", createdPkg.bytes, pwd)
            assertTrue("Backup v12 36 tabel harus siap restore", verify.isReadyForRestore)
            val restoreRes = targetRepo.executeRestore("stage7b6_v12.posmawar", createdPkg.bytes, pwd, verify, explicitConfirmed = true)
            assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, restoreRes.restoredSchemaVersion)
            assertEquals(BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, restoreRes.tableCount)

            val restoredVisit = targetDbManager.hostDatabase.activityDao().getActiveVisitById(reg.visit.visitId)!!
            assertEquals(DatabaseConstants.VisitStatus.COMPLETED, restoredVisit.visitStatus)
            assertEquals("Selesai via Client HTTPS ter-pinning", restoredVisit.completionNote)
            val restoredSession = targetDbManager.hostDatabase.activityDao().getActiveSessionById(session.session.sessionId)!!
            assertEquals(DatabaseConstants.SessionStatus.CLOSED, restoredSession.status)
            assertEquals("Ditutup melalui tablet Ketua ter-pinning", restoredSession.closingNote)
        } finally {
            runCatching { targetDbManager.closeHostDatabase() }
            runCatching { targetDbManager.clientDatabase.close() }
            context.deleteDatabase(targetDbName)
        }
    }

    @Test
    fun `antarmuka compose 4 layar tahap 7B6 merender data operasional non-diagnostik dan menjaga privasi NIK`() = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Posyandu UI 7B6", "2026-12-19")
        val secretNik = "3374001122334455"
        val p = seedParticipantWithQr("psr_7b6_ui", "PM-UI-01", "Ananda Raka", ParticipantCategory.BALITA.name, "2024-02-14", "L", nik = secretNik)
        val reg = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p.participantId)
        advanceVisitWithService(stack, reg.visit.visitId)

        val credFile = File(context.noBackupFilesDir, "ui_7b6_ck_${UUID.randomUUID()}.json")
        val sesFile = File(context.noBackupFilesDir, "ui_7b6_sk_${UUID.randomUUID()}.json")
        tempFilesToClean += credFile
        tempFilesToClean += sesFile
        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("ui_7b6_c_${UUID.randomUUID()}"))
        val sesStore = ClientUserSessionStore(sesFile, AndroidKeyStoreMasterKeyProvider("ui_7b6_s_${UUID.randomUUID()}"))
        val actorSnapshot = ActiveUserSessionSnapshot(
            sessionToken = stack.ketuaToken,
            sessionId = "ses_ui_7b6",
            userId = stack.ketuaUserId,
            username = "ketua",
            fullName = "Ketua Posyandu",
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
        sesStore.save(actorSnapshot)

        val vm = OperationalViewModel(
            hostOperationalManager = stack.opMgr,
            clientRepository = ClientOperationalRepository(credStore, sesStore),
            localSessionStore = sesStore,
        )
        vm.syncEnvironment(DeviceMode.HOST, actorSnapshot)

        var activeScreen by mutableStateOf("COMPLETION")
        composeTestRule.setContent {
            PosMawarTheme {
                when (activeScreen) {
                    "COMPLETION" -> VisitCompletionScreen(
                        viewModel = vm,
                        visitId = reg.visit.visitId,
                        onOpenVisitSummary = { activeScreen = "VISIT_SUMMARY" },
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "VISIT_SUMMARY" -> VisitSummaryScreen(
                        viewModel = vm,
                        visitId = reg.visit.visitId,
                        onOpenVisitCompletion = { activeScreen = "COMPLETION" },
                        onOpenFollowUpDetail = {},
                        onOpenReferralDetail = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "SESSION_OP_SUMMARY" -> SessionOperationalSummaryScreen(
                        viewModel = vm,
                        sessionId = session.session.sessionId,
                        onOpenVisitCompletion = {},
                        onOpenVisitSummary = {},
                        onOpenClosingReview = { activeScreen = "CLOSING_REVIEW" },
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "CLOSING_REVIEW" -> SessionClosingReviewScreen(
                        viewModel = vm,
                        sessionId = session.session.sessionId,
                        onOpenVisitCompletion = {},
                        onOpenVisitSummary = {},
                        onOpenFollowUpDetail = {},
                        onOpenReferralDetail = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                }
            }
        }

        // 1. VisitCompletionScreen
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.checklist?.visitId == reg.visit.visitId
        }
        composeTestRule.onNodeWithTag("visit_completion_header_card").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())
        composeTestRule.onNodeWithTag("visit_completion_list").performScrollToNode(hasTestTag("visit_complete_submit_button"))
        composeTestRule.onNodeWithTag("visit_complete_submit_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.checklist?.visitStatus == DatabaseConstants.VisitStatus.COMPLETED
        }

        // 2. VisitSummaryScreen
        composeTestRule.runOnUiThread { activeScreen = "VISIT_SUMMARY" }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.visitSummary?.visit?.visitId == reg.visit.visitId
        }
        composeTestRule.onNodeWithTag("visit_summary_identity_card").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText("Ananda Raka", substring = true)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 3. SessionOperationalSummaryScreen
        composeTestRule.runOnUiThread { activeScreen = "SESSION_OP_SUMMARY" }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.sessionSummary?.sessionId == session.session.sessionId
        }
        composeTestRule.onNodeWithTag("session_op_summary_header_card").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText("bukan diagnosis medis otomatis", substring = true, ignoreCase = true)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 4. SessionClosingReviewScreen
        composeTestRule.runOnUiThread { activeScreen = "CLOSING_REVIEW" }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.closingReview?.operationalSummary?.sessionId == session.session.sessionId
        }
        composeTestRule.onNodeWithTag("closing_review_header_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("closing_review_list").performScrollToNode(hasTestTag("closing_review_preservation_banner"))
        composeTestRule.onNodeWithTag("closing_review_preservation_banner").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private data class HostTestStack(
        val authMgr: UserAuthAccountManager,
        val sessionMgr: PosyanduSessionManager,
        val visitMgr: VisitQueueManager,
        val measMgr: MeasurementManager,
        val examMgr: ExaminationManager,
        val serviceMgr: ServiceManager,
        val followUpMgr: FollowUpManager,
        val opMgr: VisitCompletionAndSessionSummaryManager,
        val ketuaUserId: String,
        val ketuaToken: String,
    )

    private suspend fun setupHostManagers(): HostTestStack {
        val hostDevId = identityStore.getOrCreateHostId()
        val authMgr = UserAuthAccountManager(
            databaseController = dbManager,
            hostDeviceIdProvider = { hostDevId },
            clock = { currentTimeMs.get() },
        )
        val ketua = authMgr.bootstrapInitialKetua(
            username = "ketua",
            fullName = "Ketua Posyandu",
            pin = "135790",
        )
        val login = authMgr.loginUser(
            username = "ketua",
            pin = "135790",
            deviceId = hostDevId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Success

        val sessionMgr = PosyanduSessionManager(dbManager, authMgr, clock = { currentTimeMs.get() })
        val visitMgr = VisitQueueManager(dbManager, authMgr, clock = { currentTimeMs.get() })
        val measMgr = MeasurementManager(dbManager, authMgr, visitMgr, clock = { currentTimeMs.get() })
        val examMgr = ExaminationManager(dbManager, authMgr, visitMgr, measMgr, clock = { currentTimeMs.get() })
        val serviceMgr = ServiceManager(dbManager, authMgr, visitMgr, measMgr, clock = { currentTimeMs.get() })
        val followUpMgr = FollowUpManager(dbManager, authMgr, clock = { currentTimeMs.get() })
        val opMgr = VisitCompletionAndSessionSummaryManager(
            databaseController = dbManager,
            userAuthManager = authMgr,
            visitQueueManager = visitMgr,
            sessionManager = sessionMgr,
            measurementManager = measMgr,
            examinationManager = examMgr,
            serviceManager = serviceMgr,
            clock = { currentTimeMs.get() },
        )

        return HostTestStack(
            authMgr = authMgr,
            sessionMgr = sessionMgr,
            visitMgr = visitMgr,
            measMgr = measMgr,
            examMgr = examMgr,
            serviceMgr = serviceMgr,
            followUpMgr = followUpMgr,
            opMgr = opMgr,
            ketuaUserId = ketua.user.userId,
            ketuaToken = login.sessionToken,
        )
    }

    private suspend fun advanceVisitWithService(
        stack: HostTestStack,
        visitId: String,
    ) {
        val visit = dbManager.hostDatabase.activityDao().getActiveVisitById(visitId)!!
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.measMgr.saveVisitMeasurement(
            stack.ketuaToken,
            visitId,
            when (visit.categoryAtVisit) {
                "BAYI", "BALITA" -> MeasurementInputPayload(
                    weightInput = "10,2",
                    heightOrLengthInput = "78,0",
                    heightMethod = DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN,
                    headCircumferenceInput = "45,0",
                )
                "IBU_HAMIL" -> MeasurementInputPayload(weightInput = "58,5", lilaInput = "23,0")
                "LANSIA" -> MeasurementInputPayload(weightInput = "62,0", heightOrLengthInput = "160,0", bpSystolicInput = "140", bpDiastolicInput = "90")
                else -> MeasurementInputPayload(weightInput = "54,0")
            },
        )
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visitId, DatabaseConstants.VisitStage.EXAMINATION)
        val exam = stack.examMgr.saveVisitExamination(
            stack.ketuaToken,
            visitId,
            ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.HAS_COMPLAINT,
                complaintText = "Keluhan ringan dicatat kader",
                generalCondition = "Stabil",
                clinicalFinding = "Observasi rutin kunjungan",
                followUpPlan = "Pantau ulang sesi berikutnya",
                workflowStatus = DatabaseConstants.ExaminationWorkflowStatus.EXAMINED,
            ),
        )
        stack.examMgr.completeExaminationStage(stack.ketuaToken, exam.examinationId)

        stack.visitMgr.claimVisitStage(stack.ketuaToken, visitId, DatabaseConstants.VisitStage.SERVICE)
        val targetGroup = when (visit.categoryAtVisit) {
            "BAYI", "BALITA" -> "BAYI_BALITA"
            "IBU_HAMIL" -> "IBU_HAMIL"
            "IBU_NIFAS", "IBU_MENYUSUI", "IBU_NIFAS_MENYUSUI" -> "IBU_NIFAS_MENYUSUI"
            else -> "LANSIA"
        }
        val catItem = stack.serviceMgr.getCatalog(stack.ketuaToken, categoryGroup = targetGroup).first()
        stack.serviceMgr.saveVisitService(
            stack.ketuaToken,
            visitId,
            ServiceInputPayload(
                catalogItemId = catItem.catalogItemId,
                serviceName = catItem.serviceName,
                recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                serviceStatus = DatabaseConstants.ServiceStatus.COMPLETED,
                educationTopic = "Edukasi rutin keluarga",
                notes = "Pelayanan diberikan di meja layanan",
            ),
        )
        stack.visitMgr.releaseLease(
            actorSessionToken = stack.ketuaToken,
            visitId = visitId,
            reason = "Pencatatan meja layanan selesai",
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
        date: String,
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
        birthDate: String,
        gender: String,
        nik: String? = null,
    ): ParticipantEntity {
        val db = dbManager.hostDatabase
        val now = currentTimeMs.get()
        val famId = "fam_$participantId"
        db.identityDao().insertFamilySafe(
            FamilyEntity(
                familyId = famId,
                headOfFamilyName = "KK $fullName",
                address = "Jl. Mawar No. 7B6",
                rt = "02",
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
            address = "Jl. Mawar No. 7B6",
            status = DatabaseConstants.ParticipantStatus.AKTIF,
            createdAt = now,
            updatedAt = now,
        )
        db.identityDao().insertParticipantSafe(participant)
        db.identityDao().insertParticipantQr(
            ParticipantQrEntity(
                qrId = "qr_$participantId",
                participantId = participantId,
                qrToken = "POSMAWAR:PID:${UUID.randomUUID().toString().replace("-", "")}",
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
            serviceManager = stack.serviceMgr,
            followUpManager = stack.followUpMgr,
            operationalManager = stack.opMgr,
        )
        serversToClean += serverMgr
        return serverMgr to pairingMgr
    }

    private data class ClientStack(
        val authRepo: ClientUserAuthRepository,
        val opRepo: ClientOperationalRepository,
    )

    private suspend fun buildClientStack(
        pairingMgr: HostPairingManager,
        port: Int,
        deviceLabel: String,
    ): ClientStack {
        val clientDbName = "stage7b6_cli_${UUID.randomUUID()}.db"
        val localClientDb = Room.databaseBuilder(
            context,
            PosMawarClientDatabase::class.java,
            clientDbName,
        ).allowMainThreadQueries().build()
        clientDbsToClean += localClientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage7b6_ck_${UUID.randomUUID()}.json")
        val sesFile = File(context.noBackupFilesDir, "stage7b6_sk_${UUID.randomUUID()}.json")
        tempFilesToClean += credFile
        tempFilesToClean += sesFile

        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("7b6_c_${UUID.randomUUID()}"))
        val sesStore = ClientUserSessionStore(sesFile, AndroidKeyStoreMasterKeyProvider("7b6_s_${UUID.randomUUID()}"))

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
            opRepo = ClientOperationalRepository(credStore, sesStore),
        )
    }

    private fun findFreePort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private class Stage7B6TestNetworkProvider(
        initial: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val state = MutableStateFlow(initial)
        override val networkState: StateFlow<NetworkConnectivityState> = state.asStateFlow()
        override fun refreshNow(): NetworkConnectivityState = state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit
    }
}
