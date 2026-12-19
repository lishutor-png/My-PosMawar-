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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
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
import com.example.core.examination.ExaminationInputPayload
import com.example.core.examination.ExaminationManager
import com.example.core.followup.ClientFollowUpRepository
import com.example.core.followup.FollowUpAssignPayload
import com.example.core.followup.FollowUpCancelPayload
import com.example.core.followup.FollowUpCategoryUpsertPayload
import com.example.core.followup.FollowUpCompletePayload
import com.example.core.followup.FollowUpCreatePayload
import com.example.core.followup.FollowUpFilterQuery
import com.example.core.followup.FollowUpJsonCodec
import com.example.core.followup.FollowUpManager
import com.example.core.followup.FollowUpRemoteOutcome
import com.example.core.followup.FollowUpStatusUpdatePayload
import com.example.core.followup.FollowUpValidationException
import com.example.core.followup.ReferralApprovePayload
import com.example.core.followup.ReferralCreatePayload
import com.example.core.followup.ReferralStatusUpdatePayload
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.hostserver.LocalNetworkStateProvider
import com.example.core.hostserver.NetworkConnectivityState
import com.example.core.measurement.MeasurementInputPayload
import com.example.core.measurement.MeasurementManager
import com.example.core.model.DeviceMode
import com.example.core.model.ParticipantCategory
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
import com.example.core.visit.ClientVisitQueueRepository
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitQueueManager
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.HostDatabaseMigrations
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.data.repository.BackupRestoreRepository
import com.example.ui.screens.FollowUpDashboardScreen
import com.example.ui.screens.FollowUpDetailScreen
import com.example.ui.screens.FollowUpFormScreen
import com.example.ui.screens.FollowUpHistoryScreen
import com.example.ui.screens.FollowUpListScreen
import com.example.ui.screens.ParticipantDetailScreen
import com.example.ui.screens.ReferralDetailScreen
import com.example.ui.screens.ReferralFormScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.FollowUpViewModel
import com.example.ui.viewmodel.ParticipantProfileBundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage7B5FollowUpTest {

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
    private lateinit var networkProvider: Stage7B5TestNetworkProvider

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

        hostDbName = "test_stage7b5_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage7b5_tls_${UUID.randomUUID()}.json")
        hostVaultFile = File(context.noBackupFilesDir, "stage7b5_hv_${UUID.randomUUID()}.json")
        tempFilesToClean += tlsFile
        tempFilesToClean += hostVaultFile

        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage7b5_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage7b5_hv_${UUID.randomUUID()}")
        // 2026-06-20T09:00:00 WIB (1_781_920_800_000L)
        currentTimeMs = AtomicLong(1_781_920_800_000L)

        networkProvider = Stage7B5TestNetworkProvider(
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
    fun `01 pre-seeds 8 follow-up categories and enforces followups edit RBAC`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenLayanan) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_layanan_fu_cat",
            "Kader Layanan TL",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_fu_cat_1",
        )

        val seeded = stack.followUpMgr.getCategories(stack.ketuaToken, includeInactive = true)
        assertEquals("Database v11 baru harus terisi 8 kategori awal tindak lanjut", 8, seeded.size)
        assertTrue(seeded.any { it.categoryCode == "PEMANTAUAN_ULANG_POSYANDU" })
        assertTrue(seeded.any { it.categoryCode == "KUNJUNGAN_RUMAH" })
        assertTrue(seeded.any { it.categoryCode == "RUJUKAN_PUSKESMAS" })

        // Kader Layanan tanpa followups.edit tidak boleh menambah atau mengubah kategori
        try {
            stack.followUpMgr.createCategory(
                actorSessionToken = tokenLayanan,
                payload = FollowUpCategoryUpsertPayload(
                    categoryCode = "TL_DITOLAK",
                    categoryName = "Kategori Tanpa Izin",
                    description = "Seharusnya ditolak RBAC",
                ),
                actorDeviceId = "dev_fu_cat_1",
            )
            fail("Pengguna tanpa izin followups.edit harus ditolak membuat kategori")
        } catch (_: AuthorizationException) {
        }

        // Ketua Posyandu dapat menambah, memperbarui, dan menonaktifkan kategori
        val created = stack.followUpMgr.createCategory(
            actorSessionToken = stack.ketuaToken,
            payload = FollowUpCategoryUpsertPayload(
                categoryCode = "EDUKASI_KELUARGA_KHUSUS",
                categoryName = "Edukasi Keluarga Terjadwal",
                description = "Pendampingan administratif jadwal posyandu keluarga",
                defaultActivityType = DatabaseConstants.FollowUpActivityType.COUNSELING,
                sortOrder = 90,
            ),
        )
        assertEquals("EDUKASI_KELUARGA_KHUSUS", created.categoryCode)
        assertTrue(created.isActive)

        val updated = stack.followUpMgr.updateCategory(
            actorSessionToken = stack.ketuaToken,
            categoryId = created.categoryId,
            payload = FollowUpCategoryUpsertPayload(
                categoryCode = "EDUKASI_KELUARGA_KHUSUS",
                categoryName = "Edukasi Keluarga RW 04",
                description = "Diperbarui oleh Ketua",
                defaultActivityType = DatabaseConstants.FollowUpActivityType.HOME_VISIT,
                sortOrder = 95,
                isActive = false,
            ),
        )
        assertEquals("Edukasi Keluarga RW 04", updated.categoryName)
        assertFalse(updated.isActive)

        val activeOnly = stack.followUpMgr.getCategories(stack.ketuaToken, includeInactive = false)
        assertFalse(activeOnly.any { it.categoryId == created.categoryId })
    }

    @Test
    fun `02 creates follow-ups from measurement examination service and manual across 4 participant groups without mutating history`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Posyandu Mawar Juni 2026", "2026-06-20")

        val pBayi = seedParticipantWithQr("p_fu_bayi", "PMR-FU-01", "Ananda Raka", ParticipantCategory.BALITA.name, "2024-03-10", "L")
        val pHamil = seedParticipantWithQr("p_fu_hamil", "PMR-FU-02", "Ibu Sari Dewi", ParticipantCategory.IBU_HAMIL.name, "1996-05-12", "P")
        val pNifas = seedParticipantWithQr("p_fu_nifas", "PMR-FU-03", "Ibu Wati", ParticipantCategory.IBU_NIFAS_MENYUSUI.name, "1994-08-22", "P")
        val pLansia = seedParticipantWithQr("p_fu_lansia", "PMR-FU-04", "Bapak Hendra", ParticipantCategory.LANSIA.name, "1958-01-05", "L")

        val vBayi = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, pBayi.participantId).visit.visitId
        val vHamil = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, pHamil.participantId).visit.visitId
        val vNifas = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, pNifas.participantId).visit.visitId
        val vLansia = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, pLansia.participantId).visit.visitId

        val refsBayi = advanceVisitWithService(stack, vBayi)
        val refsHamil = advanceVisitWithService(stack, vHamil)
        val refsNifas = advanceVisitWithService(stack, vNifas)
        val refsLansia = advanceVisitWithService(stack, vLansia)

        val fuFromMeas = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = pBayi.participantId,
                visitId = vBayi,
                sessionId = session.session.sessionId,
                sourceType = DatabaseConstants.FollowUpSourceType.MEASUREMENT,
                sourceRecordId = refsBayi.measurementGroupId,
                sourceMeasurementGroupId = refsBayi.measurementGroupId,
                categoryCode = "PEMANTAUAN_ULANG_POSYANDU",
                activityType = DatabaseConstants.FollowUpActivityType.POSYANDU_MONITORING,
                reason = "Pemantauan ulang berat badan bulan depan",
                priority = DatabaseConstants.FollowUpPriority.PRIORITAS,
                plannedDate = "2026-07-15",
            ),
        )
        assertEquals(DatabaseConstants.FollowUpSourceType.MEASUREMENT, fuFromMeas.sourceType)
        assertEquals(refsBayi.measurementGroupId, fuFromMeas.sourceMeasurementGroupId)

        val fuFromExam = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = pHamil.participantId,
                visitId = vHamil,
                sessionId = session.session.sessionId,
                sourceType = DatabaseConstants.FollowUpSourceType.EXAMINATION,
                sourceRecordId = refsHamil.examinationId,
                sourceExaminationId = refsHamil.examinationId,
                categoryCode = "PEMERIKSAAN_ULANG_NAKES",
                activityType = DatabaseConstants.FollowUpActivityType.NAKES_RECHECK,
                reason = "Kontrol pemeriksaan rutin oleh bidan/tenaga kesehatan",
                priority = DatabaseConstants.FollowUpPriority.SEGERA,
                plannedDate = "2026-06-25",
            ),
        )
        assertEquals(DatabaseConstants.FollowUpSourceType.EXAMINATION, fuFromExam.sourceType)
        assertEquals(refsHamil.examinationId, fuFromExam.sourceExaminationId)

        val fuFromService = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = pNifas.participantId,
                visitId = vNifas,
                sessionId = session.session.sessionId,
                sourceType = DatabaseConstants.FollowUpSourceType.SERVICE,
                sourceRecordId = refsNifas.serviceId,
                sourceServiceId = refsNifas.serviceId,
                categoryCode = "KONSELING_LANJUTAN",
                activityType = DatabaseConstants.FollowUpActivityType.COUNSELING,
                reason = "Konseling lanjutan dukungan menyusui di rumah",
                priority = DatabaseConstants.FollowUpPriority.NORMAL,
            ),
        )
        assertEquals(DatabaseConstants.FollowUpSourceType.SERVICE, fuFromService.sourceType)
        assertEquals(refsNifas.serviceId, fuFromService.sourceServiceId)

        val fuManual = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = pLansia.participantId,
                visitId = vLansia,
                sessionId = session.session.sessionId,
                sourceType = DatabaseConstants.FollowUpSourceType.MANUAL,
                categoryCode = "KUNJUNGAN_RUMAH",
                activityType = DatabaseConstants.FollowUpActivityType.HOME_VISIT,
                reason = "Jadwalkan kunjungan rumah karena keluarga meminta pengingat",
                priority = DatabaseConstants.FollowUpPriority.NORMAL,
                plannedDate = "2026-06-28",
            ),
        )
        assertEquals(DatabaseConstants.FollowUpSourceType.MANUAL, fuManual.sourceType)

        // Pastikan data pengukuran, pemeriksaan, dan layanan sumber TIDAK berubah/tertimpa
        val measAfter = dbManager.hostDatabase.examinationDao().getMeasurementsByGroupId(refsBayi.measurementGroupId)
        assertTrue(measAfter.all { it.version == refsBayi.measurementVersion })
        val examAfter = dbManager.hostDatabase.examinationDao().getExaminationById(refsHamil.examinationId)!!
        assertEquals(refsHamil.examinationVersion, examAfter.version)
        val svcAfter = dbManager.hostDatabase.serviceDao().getServiceById(refsNifas.serviceId)!!
        assertEquals(refsNifas.serviceVersion, svcAfter.version)
    }

    @Test
    fun `03 validates status lifecycle terminal locks planned_date and HOME_VISIT without GPS`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (kaderPemeriksaan, tokenPemeriksaan) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_pemeriksaan_7b5",
            "Kader Rani",
            PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN,
            "dev_fu_life_1",
        )
        val (kaderLayanan, tokenLayanan) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_layanan_7b5",
            "Kader Diah",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_fu_life_2",
        )
        val p = seedParticipantWithQr("p_fu_life", "PMR-FU-05", "Ibu Rina", ParticipantCategory.IBU_HAMIL.name, "1995-02-02", "P")

        // Validasi tanggal rencana lebih awal dari tanggal dibuat harus gagal
        try {
            stack.followUpMgr.createFollowUp(
                stack.ketuaToken,
                FollowUpCreatePayload(
                    participantId = p.participantId,
                    sourceType = DatabaseConstants.FollowUpSourceType.MANUAL,
                    categoryCode = "KUNJUNGAN_RUMAH",
                    reason = "Uji tanggal rencana tidak valid",
                    plannedDate = "2026-06-10", // < 2026-06-20
                ),
            )
            fail("planned_date sebelum created_date harus ditolak")
        } catch (ex: FollowUpValidationException) {
            assertEquals("PLANNED_DATE_BEFORE_CREATED_DATE", ex.code)
        }

        // Kader Pemeriksaan tidak memiliki followups.assign -> ditolak saat langsung menugaskan penanggung jawab
        try {
            stack.followUpMgr.createFollowUp(
                tokenPemeriksaan,
                FollowUpCreatePayload(
                    participantId = p.participantId,
                    sourceType = DatabaseConstants.FollowUpSourceType.MANUAL,
                    categoryCode = "KUNJUNGAN_RUMAH",
                    reason = "Uji penugasan tanpa izin",
                    assignedToUserId = kaderPemeriksaan.userId,
                ),
                actorDeviceId = "dev_fu_life_1",
            )
            fail("Tanpa izin followups.assign harus ditolak saat langsung menugaskan kader")
        } catch (_: AuthorizationException) {
        }

        // Buat tindak lanjut terbuka -> tugaskan sebagai Ketua -> status otomatis SCHEDULED
        val created = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = p.participantId,
                sourceType = DatabaseConstants.FollowUpSourceType.CONTROL_REQUEST,
                categoryCode = "KUNJUNGAN_RUMAH",
                activityType = DatabaseConstants.FollowUpActivityType.HOME_VISIT,
                reason = "Permintaan kontrol kunjungan rumah keluarga",
            ),
        )
        assertEquals(DatabaseConstants.FollowUpStatus.OPEN, created.status)

        val assigned = stack.followUpMgr.assignFollowUp(
            stack.ketuaToken,
            created.followUpId,
            FollowUpAssignPayload(
                assignedToUserId = kaderLayanan.userId,
                plannedDate = "2026-06-24",
                activityType = DatabaseConstants.FollowUpActivityType.HOME_VISIT,
                notes = "Kunjungi pagi hari sebelum jam 10",
            ),
        )
        assertEquals(DatabaseConstants.FollowUpStatus.SCHEDULED, assigned.status)
        assertEquals(kaderLayanan.userId, assigned.assignedToUserId)

        // Pelaksanaan kunjungan rumah tanpa GPS otomatis -> IN_PROGRESS -> UNREACHABLE -> DECLINED
        val inProg = stack.followUpMgr.updateFollowUpStatus(
            tokenLayanan,
            created.followUpId,
            FollowUpStatusUpdatePayload(
                newStatus = DatabaseConstants.FollowUpStatus.IN_PROGRESS,
                executionStatus = "IN_VISIT",
                executionNotes = "Kader berangkat menuju rumah peserta",
            ),
            actorDeviceId = "dev_fu_life_2",
        )
        assertEquals(DatabaseConstants.FollowUpStatus.IN_PROGRESS, inProg.status)
        assertEquals("IN_VISIT", inProg.executionStatus)

        val unreachable = stack.followUpMgr.updateFollowUpStatus(
            tokenLayanan,
            created.followUpId,
            FollowUpStatusUpdatePayload(
                newStatus = DatabaseConstants.FollowUpStatus.UNREACHABLE,
                executionStatus = "NOT_AT_HOME",
                executionNotes = "Rumah terkunci, akan dihubungi ulang besok",
            ),
            actorDeviceId = "dev_fu_life_2",
        )
        assertEquals(DatabaseConstants.FollowUpStatus.UNREACHABLE, unreachable.status)

        // Buat tindak lanjut baru untuk menguji status DECLINED (terminal)
        val fuDeclined = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = p.participantId,
                sourceType = DatabaseConstants.FollowUpSourceType.MANUAL,
                categoryCode = "KONSELING_LANJUTAN",
                reason = "Jadwal konseling keluarga terpisah",
            ),
        )
        val declined = stack.followUpMgr.updateFollowUpStatus(
            tokenLayanan,
            fuDeclined.followUpId,
            FollowUpStatusUpdatePayload(
                newStatus = DatabaseConstants.FollowUpStatus.DECLINED,
                declinedReason = "Keluarga meminta tidak dilakukan kunjungan lanjutan",
            ),
            actorDeviceId = "dev_fu_life_2",
        )
        assertEquals(DatabaseConstants.FollowUpStatus.DECLINED, declined.status)

        // Catat penyelesaian tindak lanjut pertama -> COMPLETED
        val completed = stack.followUpMgr.completeFollowUp(
            tokenLayanan,
            created.followUpId,
            FollowUpCompletePayload(
                completionResult = "Peserta telah bertemu kader dan bersedia hadir pada sesi Posyandu bulan Juli",
            ),
            actorDeviceId = "dev_fu_life_2",
        )
        assertEquals(DatabaseConstants.FollowUpStatus.COMPLETED, completed.status)
        assertNotNull(completed.completedAt)

        // Terminal lock: setelah COMPLETED tidak boleh diubah status atau dibatalkan lagi
        try {
            stack.followUpMgr.cancelFollowUp(
                stack.ketuaToken,
                created.followUpId,
                FollowUpCancelPayload("Tidak boleh dibatalkan setelah selesai"),
            )
            fail("Tindak lanjut berstatus COMPLETED tidak boleh dibatalkan")
        } catch (ex: FollowUpValidationException) {
            assertEquals("FOLLOW_UP_TERMINAL_LOCKED", ex.code)
        }

        // Pembatalan wajib menyertakan alasan minimal 3 karakter
        val fu2 = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = p.participantId,
                sourceType = DatabaseConstants.FollowUpSourceType.MANUAL,
                categoryCode = "TINDAK_LANJUT_ADMINISTRATIF",
                reason = "Perbarui domisili KK",
            ),
        )
        try {
            stack.followUpMgr.cancelFollowUp(stack.ketuaToken, fu2.followUpId, FollowUpCancelPayload("ab"))
            fail("Pembatalan dengan alasan kurang dari 3 karakter harus ditolak")
        } catch (ex: FollowUpValidationException) {
            assertEquals("CANCELLATION_REASON_REQUIRED", ex.code)
        }
        val cancelled = stack.followUpMgr.cancelFollowUp(stack.ketuaToken, fu2.followUpId, FollowUpCancelPayload("Peserta sudah mengurus berkas di kelurahan"))
        assertEquals(DatabaseConstants.FollowUpStatus.CANCELLED, cancelled.status)

        // Riwayat follow_up_history lengkap & tidak ada fungsi hapus paksa pada FollowUpEntity
        val detail = stack.followUpMgr.getFollowUpDetail(stack.ketuaToken, created.followUpId)
        assertTrue(detail.history.any { it.actionType == DatabaseConstants.FollowUpHistoryAction.CREATED })
        assertTrue(detail.history.any { it.actionType == DatabaseConstants.FollowUpHistoryAction.ASSIGNED })
        assertTrue(detail.history.any { it.actionType == DatabaseConstants.FollowUpHistoryAction.HOME_VISIT_RECORDED })
        assertTrue(detail.history.any { it.actionType == DatabaseConstants.FollowUpHistoryAction.COMPLETED })

        // Pastikan skema entity FollowUp tidak memiliki field GPS/koordinat
        val entityFields = com.example.data.local.host.entity.FollowUpEntity::class.java.declaredFields.map { it.name.lowercase() }
        assertFalse(entityFields.any { it == "latitude" || it == "longitude" || it.contains("gps") || it.contains("coord") || it.contains("location") })
    }

    @Test
    fun `04 computes administrative warnings non-clinically and prevents duplicate active follow-ups plus idempotency`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val p = seedParticipantWithQr("p_fu_warn", "PMR-FU-06", "Balita Vino", ParticipantCategory.BALITA.name, "2024-06-01", "L")
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Peringatan", "2026-06-20")
        val visitId = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p.participantId).visit.visitId
        val refs = advanceVisitWithService(stack, visitId)

        // Buat pada 2026-06-20 dengan target rencana 2026-06-21, prioritas SEGERA, belum ada penanggung jawab
        val idemKey = "idem_fu_${UUID.randomUUID()}"
        val fu1 = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = p.participantId,
                visitId = visitId,
                sessionId = session.session.sessionId,
                sourceType = DatabaseConstants.FollowUpSourceType.EXAMINATION,
                sourceRecordId = refs.examinationId,
                sourceExaminationId = refs.examinationId,
                categoryCode = "PEMERIKSAAN_ULANG_NAKES",
                reason = "Jadwal pemeriksaan ulang tenaga kesehatan",
                priority = DatabaseConstants.FollowUpPriority.SEGERA,
                plannedDate = "2026-06-21",
                idempotencyKey = idemKey,
            ),
        )

        // Duplikat idempotency mengembalikan record yang sama tanpa error
        val fuIdemAgain = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = p.participantId,
                visitId = visitId,
                sessionId = session.session.sessionId,
                sourceType = DatabaseConstants.FollowUpSourceType.EXAMINATION,
                sourceRecordId = refs.examinationId,
                sourceExaminationId = refs.examinationId,
                categoryCode = "PEMERIKSAAN_ULANG_NAKES",
                reason = "Jadwal pemeriksaan ulang tenaga kesehatan",
                priority = DatabaseConstants.FollowUpPriority.SEGERA,
                plannedDate = "2026-06-21",
                idempotencyKey = idemKey,
            ),
        )
        assertEquals(fu1.followUpId, fuIdemAgain.followUpId)

        // Duplikat sumber & kategori aktif dengan idempotency key baru harus ditolak
        try {
            stack.followUpMgr.createFollowUp(
                stack.ketuaToken,
                FollowUpCreatePayload(
                    participantId = p.participantId,
                    visitId = visitId,
                    sessionId = session.session.sessionId,
                    sourceType = DatabaseConstants.FollowUpSourceType.EXAMINATION,
                    sourceRecordId = refs.examinationId,
                    sourceExaminationId = refs.examinationId,
                    categoryCode = "PEMERIKSAAN_ULANG_NAKES",
                    reason = "Coba gandakan tindak lanjut sumber yang sama",
                ),
            )
            fail("Tindak lanjut aktif untuk sumber dan kategori yang sama harus dicegah")
        } catch (ex: VisitConflictException) {
            assertEquals("DUPLICATE_ACTIVE_FOLLOW_UP", ex.code)
        }

        // Majukan jam Host +4 hari (menjadi 2026-06-24) -> melewati batas 2026-06-21 => isOverdue = true
        currentTimeMs.addAndGet(4L * 24L * 60L * 60L * 1000L)
        val refreshedLogin = stack.authMgr.loginUser(
            username = "ketua",
            pin = "135790",
            deviceId = identityStore.getOrCreateHostId(),
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Success
        val dash = stack.followUpMgr.getDashboardSummary(refreshedLogin.sessionToken)
        assertEquals(1, dash.overdueCount)
        assertEquals(1, dash.urgentCount)
        assertEquals(1, dash.unassignedCount)
        val flagged = dash.overdueItems.first()
        assertTrue(flagged.warnings.isOverdue)
        assertTrue(flagged.warnings.isUnassigned)
        assertTrue(flagged.warnings.isUnfinished)
        assertTrue(flagged.warnings.isUrgentPriority)
        assertTrue(
            "Peringatan harus bersifat administratif non-diagnostik",
            flagged.warnings.administrativeNotices.all { msg ->
                !msg.contains("diagnosa", ignoreCase = true) && !msg.contains("obat", ignoreCase = true)
            },
        )
    }

    @Test
    fun `05 enforces referrals approve strictly for KETUA_POSYANDU and handles referral lifecycle`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenPemeriksaan) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "pemeriksaan_rujukan_7b5",
            "Bidan Rina",
            PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN,
            "dev_ref_periksa",
        )
        val (_, tokenLayanan) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "layanan_rujukan_7b5",
            "Kader Layanan Rujukan",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_ref_layanan",
        )
        val (_, tokenAdmin) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "admin_rujukan_7b5",
            "Admin Sistem",
            PosMawarRoleCatalog.ROLE_ADMIN,
            "dev_ref_admin",
        )

        val p = seedParticipantWithQr("p_fu_ref", "PMR-FU-07", "Ibu Ratna", ParticipantCategory.IBU_HAMIL.name, "1993-04-12", "P")

        // Fasilitas tujuan rujukan wajib diisi manual (tidak otomatis)
        try {
            stack.followUpMgr.createReferral(
                tokenPemeriksaan,
                ReferralCreatePayload(
                    participantId = p.participantId,
                    referralReason = "Perlu konsultasi lanjutan",
                    destinationFacility = "",
                    referralDate = "2026-06-22",
                ),
                actorDeviceId = "dev_ref_periksa",
            )
            fail("Fasilitas tujuan kosong harus ditolak")
        } catch (ex: FollowUpValidationException) {
            assertEquals("INVALID_REFERRAL_INPUT", ex.code)
            assertTrue(ex.fieldErrors.containsKey("destinationFacility"))
        }

        val fu = stack.followUpMgr.createFollowUp(
            tokenPemeriksaan,
            FollowUpCreatePayload(
                participantId = p.participantId,
                sourceType = DatabaseConstants.FollowUpSourceType.HEALTH_WORKER_RECOMMENDATION,
                categoryCode = "RUJUKAN_PUSKESMAS",
                activityType = DatabaseConstants.FollowUpActivityType.REFERRAL,
                reason = "Rujukan terencana ke Puskesmas Manyaran",
            ),
            actorDeviceId = "dev_ref_periksa",
        )

        val referral = stack.followUpMgr.createReferral(
            tokenPemeriksaan,
            ReferralCreatePayload(
                participantId = p.participantId,
                followUpId = fu.followUpId,
                referralReason = "Evaluasi lanjutan tenaga medis fasilitas tingkat pertama",
                basisFindings = "Catatan pemeriksaan membutuhkan evaluasi lanjutan di Puskesmas",
                destinationFacility = "Puskesmas Manyaran",
                referralDate = "2026-06-22",
                documentNumber = "SR-2026-007",
                idempotencyKey = "idem_ref_007",
            ),
            actorDeviceId = "dev_ref_periksa",
        )
        assertEquals(DatabaseConstants.FollowUpReferralStatus.RECOMMENDED, referral.status)
        assertEquals("Puskesmas Manyaran", referral.destinationFacility)

        // Baik Kader Pemeriksaan maupun Admin TIDAK memiliki referrals.approve secara default
        try {
            stack.followUpMgr.approveReferral(
                tokenPemeriksaan,
                referral.referralId,
                ReferralApprovePayload(approvalNote = "Coba sahkan sendiri"),
                actorDeviceId = "dev_ref_periksa",
            )
            fail("Pengguna tanpa referrals.approve tidak boleh mengesahkan rujukan")
        } catch (_: AuthorizationException) {
        }

        try {
            stack.followUpMgr.approveReferral(
                tokenAdmin,
                referral.referralId,
                ReferralApprovePayload(approvalNote = "Coba sahkan oleh admin"),
                actorDeviceId = "dev_ref_admin",
            )
            fail("Admin tanpa referrals.approve tidak boleh mengesahkan rujukan")
        } catch (_: AuthorizationException) {
        }

        // Hanya Ketua Posyandu (yang memiliki referrals.approve) yang dapat mengesahkan rujukan
        val approved = stack.followUpMgr.approveReferral(
            stack.ketuaToken,
            referral.referralId,
            ReferralApprovePayload(
                approvalNote = "Disetujui Ketua Posyandu Mawar Indah",
                documentNumber = "SR-2026-007-A",
            ),
        )
        assertEquals(DatabaseConstants.FollowUpReferralStatus.ISSUED, approved.status)
        assertEquals(stack.ketuaUserId, approved.approvedByUserId)
        assertEquals("SR-2026-007-A", approved.documentNumber)

        val completed = stack.followUpMgr.updateReferralStatus(
            tokenLayanan,
            referral.referralId,
            ReferralStatusUpdatePayload(
                newStatus = DatabaseConstants.FollowUpReferralStatus.COMPLETED,
                resultNotes = "Peserta telah mendatangi Puskesmas Manyaran sesuai jadwal",
            ),
            actorDeviceId = "dev_ref_layanan",
        )
        assertEquals(DatabaseConstants.FollowUpReferralStatus.COMPLETED, completed.status)
        assertNotNull(completed.completedAt)
    }

    @Test
    fun `06 executes pinned HTTPS client roundtrip for follow-ups referrals and categories with zero NIK or token leaks`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (serverMgr, pairingMgr) = buildHostStack(stack)
        val port = findFreePort()
        val startResult = serverMgr.start(requestedPort = port)
        assertTrue(startResult is HostServerStartResult.Started || startResult is HostServerStartResult.AlreadyRunning)

        stack.authMgr.createUser(
            actorSessionToken = stack.ketuaToken,
            username = "kader_client_tl",
            fullName = "Kader Sinta",
            nickname = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            initialPin = "246810",
            phoneNumber = null,
        )
        val clientStack = buildClientStack(pairingMgr, port, "Client Tablet TL")
        val clientLogin = clientStack.authRepo.login("kader_client_tl", "246810") as RemoteCallOutcome.Success<ActiveUserSessionSnapshot>

        val secretNik = "3374123456789012"
        val participant = seedParticipantWithQr("p_fu_https", "PMR-FU-08", "Ibu Lestari", ParticipantCategory.IBU_NIFAS_MENYUSUI.name, "1992-11-11", "P", nik = secretNik)

        // Buat tindak lanjut dari Client via pinned HTTPS
        val createdRes = clientStack.followUpRepo.createFollowUp(
            FollowUpCreatePayload(
                participantId = participant.participantId,
                sourceType = DatabaseConstants.FollowUpSourceType.MANUAL,
                categoryCode = "KONSELING_LANJUTAN",
                reason = "Konseling lanjutan melalui perangkat Client",
                priority = DatabaseConstants.FollowUpPriority.PRIORITAS,
                plannedDate = "2026-06-29",
                idempotencyKey = "idem_cli_fu_1",
            ),
        )
        assertTrue("Client harus berhasil membuat tindak lanjut", createdRes is FollowUpRemoteOutcome.Success)
        val created = (createdRes as FollowUpRemoteOutcome.Success).data
        assertEquals("KONSELING_LANJUTAN", created.categoryCode)

        // Buat rujukan dari Client via pinned HTTPS
        val refRes = clientStack.followUpRepo.createReferral(
            ReferralCreatePayload(
                participantId = participant.participantId,
                followUpId = created.followUpId,
                referralReason = "Perlu konsultasi lebih lanjut",
                destinationFacility = "RSUD Kota Semarang",
                referralDate = "2026-06-25",
                idempotencyKey = "idem_cli_ref_1",
            ),
        )
        assertTrue("Client harus berhasil membuat rujukan", refRes is FollowUpRemoteOutcome.Success)
        val createdRef = (refRes as FollowUpRemoteOutcome.Success).data

        // Client (Kader Layanan) ditolak oleh server Host ketika mencoba approve rujukan
        val forbiddenApprove = clientStack.followUpRepo.approveReferral(
            createdRef.referralId,
            ReferralApprovePayload(approvalNote = "Ditolak RBAC Host"),
        )
        assertTrue(forbiddenApprove is FollowUpRemoteOutcome.Error)
        assertEquals(403, (forbiddenApprove as FollowUpRemoteOutcome.Error).httpStatusCode)

        // Ketua mengesahkan di Host -> Client mengambil ulang detail rujukan via HTTPS
        stack.followUpMgr.approveReferral(stack.ketuaToken, createdRef.referralId, ReferralApprovePayload("Sah dari Host"))
        val refDetailRes = clientStack.followUpRepo.getReferralDetail(createdRef.referralId)
        assertTrue(refDetailRes is FollowUpRemoteOutcome.Success)
        assertEquals(DatabaseConstants.FollowUpReferralStatus.ISSUED, (refDetailRes as FollowUpRemoteOutcome.Success).data.status)

        // Ambil dashboard & bundle peserta dari Client -> pastikan tidak ada kebocoran NIK atau token
        val dashRes = clientStack.followUpRepo.getDashboard()
        assertTrue(dashRes is FollowUpRemoteOutcome.Success)
        val bundleRes = clientStack.followUpRepo.getParticipantFollowUpBundle(participant.participantId)
        assertTrue(bundleRes is FollowUpRemoteOutcome.Success)
        val bundle = (bundleRes as FollowUpRemoteOutcome.Success).data
        assertEquals(1, bundle.followUps.size)
        assertEquals(1, bundle.referrals.size)

        val serializedBundle = FollowUpJsonCodec.toParticipantFollowUpBundleJson(bundle).toString()
        val serializedDash = FollowUpJsonCodec.toDashboardJson((dashRes as FollowUpRemoteOutcome.Success).data).toString()
        assertFalse("JSON tindak lanjut tidak boleh membocorkan NIK", serializedBundle.contains(secretNik))
        assertFalse("JSON dashboard tidak boleh membocorkan NIK", serializedDash.contains(secretNik))
        assertFalse("JSON tidak boleh membocorkan token sesi", serializedBundle.contains(clientLogin.data.sessionToken))
    }

    @Test
    fun `07 backs up and restores follow-ups categories history and referrals in encrypted posmawar v11`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val p = seedParticipantWithQr("p_fu_bak", "PMR-FU-09", "Balita Dito", ParticipantCategory.BAYI.name, "2026-01-12", "L")
        val fu = stack.followUpMgr.createFollowUp(
            stack.ketuaToken,
            FollowUpCreatePayload(
                participantId = p.participantId,
                sourceType = DatabaseConstants.FollowUpSourceType.MANUAL,
                categoryCode = "PEMANTAUAN_ULANG_POSYANDU",
                reason = "Pemantauan pertumbuhan bulan depan",
                plannedDate = "2026-07-10",
            ),
        )
        val ref = stack.followUpMgr.createReferral(
            stack.ketuaToken,
            ReferralCreatePayload(
                participantId = p.participantId,
                followUpId = fu.followUpId,
                referralReason = "Rujukan pemeriksaan tumbuh kembang",
                destinationFacility = "Puskesmas Bulu Lor",
                referralDate = "2026-06-28",
            ),
        )
        stack.followUpMgr.approveReferral(stack.ketuaToken, ref.referralId, ReferralApprovePayload("Sah sebelum backup"))

        val backupRepo = BackupRestoreRepository(dbManager, clock = { currentTimeMs.get() })
        val pwd = "SandiPosMawarV11!".toCharArray()
        val created = backupRepo.createBackupPackage(pwd, stack.ketuaUserId, identityStore.getOrCreateHostId())
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, created.metadata.schemaVersion)
        assertEquals(BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, created.metadata.tableCount)

        val targetDbName = "test_stage7b5_restore_${UUID.randomUUID()}.db"
        val targetDbManager = PosMawarDatabaseManager.createIsolatedForTest(context, targetDbName)
        try {
            val targetRepo = BackupRestoreRepository(targetDbManager, clock = { currentTimeMs.get() })
            val verify = targetRepo.verifyBackupPackage("stage7b5_v11.posmawar", created.bytes, pwd)
            assertTrue("Backup v11 36 tabel harus siap restore", verify.isReadyForRestore)
            targetRepo.executeRestore("stage7b5_v11.posmawar", created.bytes, pwd, verify, explicitConfirmed = true)

            val restoredCats = targetDbManager.hostDatabase.followUpDao().getAllCategories()
            assertEquals(8, restoredCats.size)

            val restoredFu = targetDbManager.hostDatabase.followUpDao().getFollowUpById(fu.followUpId)
            assertNotNull(restoredFu)
            assertEquals(DatabaseConstants.FollowUpStatus.SCHEDULED, restoredFu!!.status)

            val restoredRef = targetDbManager.hostDatabase.followUpDao().getReferralById(ref.referralId)
            assertNotNull(restoredRef)
            assertEquals(DatabaseConstants.FollowUpReferralStatus.ISSUED, restoredRef!!.status)

            val restoredHistory = targetDbManager.hostDatabase.followUpDao().getHistoryForFollowUp(fu.followUpId)
            assertTrue(restoredHistory.size >= 2)
        } finally {
            runCatching { targetDbManager.closeHostDatabase() }
            runCatching { targetDbManager.clientDatabase.close() }
            context.deleteDatabase(targetDbName)
        }
        assertTrue(HostDatabaseMigrations.isMigrationPathSupported(10, 11))
    }

    @Test
    fun `08 compose UI renders all 7 stage 7B5 screens and ParticipantDetail integration without leaking NIK`() {
        val stack = runBlocking { setupHostManagers() }
        val secretNik = "3374999988887777"
        val p = runBlocking {
            seedParticipantWithQr("p_fu_ui", "PMR-FU-10", "Ananda Keisha", ParticipantCategory.BALITA.name, "2024-02-14", "P", nik = secretNik)
        }
        val fu = runBlocking {
            stack.followUpMgr.createFollowUp(
                stack.ketuaToken,
                FollowUpCreatePayload(
                    participantId = p.participantId,
                    sourceType = DatabaseConstants.FollowUpSourceType.MANUAL,
                    categoryCode = "PEMANTAUAN_ULANG_POSYANDU",
                    reason = "Jadwal pantau berat badan sesi berikutnya",
                    priority = DatabaseConstants.FollowUpPriority.PRIORITAS,
                    plannedDate = "2026-07-05",
                ),
            )
        }
        val ref = runBlocking {
            stack.followUpMgr.createReferral(
                stack.ketuaToken,
                ReferralCreatePayload(
                    participantId = p.participantId,
                    followUpId = fu.followUpId,
                    referralReason = "Konsultasi lanjutan di Puskesmas",
                    destinationFacility = "Puskesmas Padangsari",
                    referralDate = "2026-06-26",
                ),
            )
        }

        val sesFile = File(context.noBackupFilesDir, "stage7b5_ui_ses_${UUID.randomUUID()}.json")
        val credFile = File(context.noBackupFilesDir, "stage7b5_ui_cred_${UUID.randomUUID()}.json")
        tempFilesToClean += sesFile
        tempFilesToClean += credFile
        val sesStore = ClientUserSessionStore(sesFile, AndroidKeyStoreMasterKeyProvider("ui_s_${UUID.randomUUID()}"))
        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("ui_c_${UUID.randomUUID()}"))
        val snapshot = ActiveUserSessionSnapshot(
            sessionToken = stack.ketuaToken,
            sessionId = "ses_ui_7b5",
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
        sesStore.save(snapshot)

        val vm = FollowUpViewModel(
            hostFollowUpManager = stack.followUpMgr,
            clientRepository = ClientFollowUpRepository(credStore, sesStore),
            localSessionStore = sesStore,
        ).apply {
            syncEnvironment(DeviceMode.HOST, snapshot)
        }

        var activeScreen by androidx.compose.runtime.mutableStateOf("DASHBOARD")
        val fuEntities = runBlocking { dbManager.hostDatabase.followUpDao().getFollowUpsForParticipant(p.participantId) }
        val refEntities = runBlocking { dbManager.hostDatabase.followUpDao().getReferralsForParticipant(p.participantId) }
        val fam = runBlocking { p.familyId?.let { dbManager.hostDatabase.identityDao().getActiveFamilyById(it) } }

        composeTestRule.setContent {
            PosMawarTheme {
                when (activeScreen) {
                    "DASHBOARD" -> FollowUpDashboardScreen(
                        viewModel = vm,
                        onOpenList = {},
                        onOpenFollowUpDetail = {},
                        onOpenReferralDetail = {},
                        onOpenParticipantDirectory = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "LIST" -> FollowUpListScreen(
                        viewModel = vm,
                        initialFilter = FollowUpFilterQuery(),
                        onOpenFollowUpDetail = {},
                        onOpenReferralDetail = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "FU_DETAIL" -> FollowUpDetailScreen(
                        viewModel = vm,
                        followUpId = fu.followUpId,
                        onEditFollowUp = { _, _ -> },
                        onCreateReferral = { _, _, _ -> },
                        onOpenReferralDetail = {},
                        onOpenParticipantHistory = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "REF_DETAIL" -> ReferralDetailScreen(
                        viewModel = vm,
                        referralId = ref.referralId,
                        onOpenFollowUpDetail = {},
                        onOpenParticipantHistory = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "FU_FORM" -> FollowUpFormScreen(
                        viewModel = vm,
                        participantId = p.participantId,
                        visitId = null,
                        editFollowUpId = null,
                        sourceType = DatabaseConstants.FollowUpSourceType.MANUAL,
                        sourceRecordId = null,
                        onSaved = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "REF_FORM" -> ReferralFormScreen(
                        viewModel = vm,
                        participantId = p.participantId,
                        followUpId = fu.followUpId,
                        visitId = null,
                        sourceExaminationId = null,
                        sourceServiceId = null,
                        onSaved = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "HISTORY" -> FollowUpHistoryScreen(
                        viewModel = vm,
                        participantId = p.participantId,
                        onCreateFollowUp = {},
                        onCreateReferral = {},
                        onOpenFollowUpDetail = {},
                        onOpenReferralDetail = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "PARTICIPANT" -> ParticipantDetailScreen(
                        bundle = ParticipantProfileBundle(
                            participant = p,
                            family = fam,
                            contacts = emptyList(),
                            qrCodes = emptyList(),
                            categoryHistory = emptyList(),
                            visits = emptyList(),
                            measurements = emptyList(),
                            examinations = emptyList(),
                            recentAuditLogs = emptyList(),
                            followUps = fuEntities,
                            referrals = refEntities,
                        ),
                        onBack = {},
                        onEditParticipant = {},
                        onOpenFamilyDetail = {},
                        onChangeCategory = { _, _, _ -> },
                        onIssueOrReplaceQr = {},
                        onRevokeQr = {},
                        onArchiveParticipant = { _, _ -> },
                        onRestoreParticipant = {},
                        onCreateFollowUp = {},
                        onCreateReferral = {},
                        onOpenFollowUpHistory = {},
                    )
                }
            }
        }

        // 1. FollowUpDashboardScreen
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.dashboard != null
        }
        composeTestRule.onNodeWithText("Tindak Lanjut & Rujukan").assertIsDisplayed()
        composeTestRule.onNodeWithTag("followup_dashboard_open_list_button").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 2. FollowUpListScreen
        composeTestRule.runOnUiThread { activeScreen = "LIST" }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.followUpList.isNotEmpty()
        }
        composeTestRule.onNodeWithTag("followup_tab_referrals").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Puskesmas Padangsari", substring = true).assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 3. FollowUpDetailScreen
        composeTestRule.runOnUiThread { activeScreen = "FU_DETAIL" }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.detailBundle?.record?.followUpId == fu.followUpId
        }
        composeTestRule.onNodeWithText("Ananda Keisha", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("followup_detail_list").performScrollToNode(hasTestTag("followup_detail_assign_button"))
        composeTestRule.onNodeWithTag("followup_detail_assign_button").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 4. ReferralDetailScreen (Ketua melihat tombol Pengesahan Rujukan)
        composeTestRule.runOnUiThread { activeScreen = "REF_DETAIL" }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.referralDetail?.referralId == ref.referralId
        }
        composeTestRule.onNodeWithTag("referral_detail_list").performScrollToNode(hasTestTag("referral_detail_approve_button"))
        composeTestRule.onNodeWithTag("referral_detail_approve_button").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 5. FollowUpFormScreen
        composeTestRule.runOnUiThread { activeScreen = "FU_FORM" }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.formContext?.participantId == p.participantId
        }
        composeTestRule.onNodeWithTag("followup_form_list").performScrollToNode(hasTestTag("followup_form_submit_button"))
        composeTestRule.onNodeWithTag("followup_form_submit_button").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 6. ReferralFormScreen
        composeTestRule.runOnUiThread { activeScreen = "REF_FORM" }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.referralFormContext?.participantId == p.participantId
        }
        composeTestRule.onNodeWithTag("referral_form_list").performScrollToNode(hasTestTag("referral_form_destination_input"))
        composeTestRule.onNodeWithTag("referral_form_destination_input").performTextInput("RSUD K.R.M.T. Wongsonegoro")
        composeTestRule.onNodeWithTag("referral_form_list").performScrollToNode(hasTestTag("referral_form_submit_button"))
        composeTestRule.onNodeWithTag("referral_form_submit_button").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 7. FollowUpHistoryScreen
        composeTestRule.runOnUiThread { activeScreen = "HISTORY" }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.participantBundle?.participantId == p.participantId
        }
        assertTrue(composeTestRule.onAllNodes(hasText("Ananda Keisha", substring = true)).fetchSemanticsNodes().isNotEmpty())
        composeTestRule.onNodeWithTag("followup_history_create_button").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 8. ParticipantDetailScreen integrasi Tindak Lanjut & Rujukan
        composeTestRule.runOnUiThread { activeScreen = "PARTICIPANT" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("participant_detail_list")
            .performScrollToNode(hasText("Tindak Lanjut & Rujukan"))
        composeTestRule.onNodeWithText("Tindak Lanjut & Rujukan").assertIsDisplayed()
        composeTestRule.onNodeWithTag("participant_followup_item_${fu.followUpId}")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("participant_referral_item_${ref.referralId}")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("participant_open_followup_history_button")
            .performScrollTo()
            .assertIsDisplayed()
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
        val ketuaUserId: String,
        val ketuaToken: String,
    )

    private data class VisitRecordRefs(
        val measurementGroupId: String,
        val measurementVersion: Long,
        val examinationId: String,
        val examinationVersion: Long,
        val serviceId: String,
        val serviceVersion: Long,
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

        return HostTestStack(
            authMgr = authMgr,
            sessionMgr = sessionMgr,
            visitMgr = visitMgr,
            measMgr = measMgr,
            examMgr = examMgr,
            serviceMgr = serviceMgr,
            followUpMgr = followUpMgr,
            ketuaUserId = ketua.user.userId,
            ketuaToken = login.sessionToken,
        )
    }

    private suspend fun advanceVisitWithService(
        stack: HostTestStack,
        visitId: String,
    ): VisitRecordRefs {
        val visit = dbManager.hostDatabase.activityDao().getActiveVisitById(visitId)!!
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        val measResult = stack.measMgr.saveVisitMeasurement(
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
            "IBU_NIFAS_MENYUSUI" -> "IBU_NIFAS_MENYUSUI"
            else -> "LANSIA"
        }
        val catItem = stack.serviceMgr.getCatalog(stack.ketuaToken, categoryGroup = targetGroup).first()
        val svc = stack.serviceMgr.saveVisitService(
            stack.ketuaToken,
            visitId,
            ServiceInputPayload(
                catalogItemId = catItem.catalogItemId,
                serviceName = catItem.serviceName,
                recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                educationTopic = "Edukasi rutin keluarga",
                notes = "Pelayanan diberikan di meja layanan",
            ),
        )
        val measGroupId = measResult.record.measurementGroupId
        val measRows = dbManager.hostDatabase.examinationDao().getMeasurementsByGroupId(measGroupId)
        val examEntity = dbManager.hostDatabase.examinationDao().getExaminationById(exam.examinationId)!!
        val svcEntity = dbManager.hostDatabase.serviceDao().getServiceById(svc.serviceId)!!
        return VisitRecordRefs(
            measurementGroupId = measGroupId,
            measurementVersion = measRows.first().version,
            examinationId = exam.examinationId,
            examinationVersion = examEntity.version,
            serviceId = svc.serviceId,
            serviceVersion = svcEntity.version,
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
                address = "Jl. Mawar No. 7B5",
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
            address = "Jl. Mawar No. 7B5",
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
        )
        serversToClean += serverMgr
        return serverMgr to pairingMgr
    }

    private data class ClientStack(
        val authRepo: ClientUserAuthRepository,
        val visitRepo: ClientVisitQueueRepository,
        val followUpRepo: ClientFollowUpRepository,
    )

    private suspend fun buildClientStack(
        pairingMgr: HostPairingManager,
        port: Int,
        deviceLabel: String,
    ): ClientStack {
        val clientDbName = "stage7b5_cli_${UUID.randomUUID()}.db"
        val localClientDb = Room.databaseBuilder(
            context,
            PosMawarClientDatabase::class.java,
            clientDbName,
        ).allowMainThreadQueries().build()
        clientDbsToClean += localClientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage7b5_ck_${UUID.randomUUID()}.json")
        val sesFile = File(context.noBackupFilesDir, "stage7b5_sk_${UUID.randomUUID()}.json")
        tempFilesToClean += credFile
        tempFilesToClean += sesFile

        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("7b5_c_${UUID.randomUUID()}"))
        val sesStore = ClientUserSessionStore(sesFile, AndroidKeyStoreMasterKeyProvider("7b5_s_${UUID.randomUUID()}"))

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
            visitRepo = ClientVisitQueueRepository(credStore, sesStore),
            followUpRepo = ClientFollowUpRepository(credStore, sesStore),
        )
    }

    private fun findFreePort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private class Stage7B5TestNetworkProvider(
        initial: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val state = MutableStateFlow(initial)
        override val networkState: StateFlow<NetworkConnectivityState> = state.asStateFlow()
        override fun refreshNow(): NetworkConnectivityState = state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit
    }
}
