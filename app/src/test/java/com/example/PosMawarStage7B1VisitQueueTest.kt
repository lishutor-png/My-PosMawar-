package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.AuthorizationException
import com.example.core.auth.ClientUserAuthRepository
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.RemoteCallOutcome
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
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
import com.example.core.session.ClientSessionRepository
import com.example.core.session.CreateSessionRequest
import com.example.core.session.PosyanduSessionManager
import com.example.core.visit.ClientVisitQueueRepository
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitQueueManager
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.repository.BackupRestoreRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class PosMawarStage7B1VisitQueueTest {

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var identityStore: HostIdentityStore
    private lateinit var tlsFile: File
    private lateinit var hostVaultFile: File
    private lateinit var sharedHostTlsMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var sharedHostVaultMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var currentTimeMs: AtomicLong
    private lateinit var networkProvider: Stage7B1TestNetworkProvider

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

        hostDbName = "test_stage7b1_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage7b1_tls_${UUID.randomUUID()}.json")
        hostVaultFile = File(context.noBackupFilesDir, "stage7b1_hv_${UUID.randomUUID()}.json")
        tempFilesToClean += tlsFile
        tempFilesToClean += hostVaultFile

        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage7b1_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage7b1_hv_${UUID.randomUUID()}")
        currentTimeMs = AtomicLong(1_780_500_000_000L)

        networkProvider = Stage7B1TestNetworkProvider(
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
    fun `01 register visit via QR POSMAWAR PID succeeds and rejects revoked QR or pairing QR`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi QR")
        val p1 = seedParticipantWithQr("psr_qr_1", "PMW-QR01", "Alya Putri", "BALITA", "3374011122334455")
        val activeQr = p1.second
        val revokedQr = "POSMAWAR:PID:revoked000011112222333344445555"
        dbManager.hostDatabase.identityDao().insertParticipantQr(
            ParticipantQrEntity(
                qrId = "qr_rev_1",
                participantId = p1.first.participantId,
                qrToken = revokedQr,
                isActive = false,
                issuedAt = currentTimeMs.get() - 5000L,
                revokedAt = currentTimeMs.get() - 1000L,
                createdAt = currentTimeMs.get() - 5000L,
                updatedAt = currentTimeMs.get() - 1000L,
            ),
        )

        // QR pairing wajib ditolak
        try {
            stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, "POSMAWAR:PAIR:v1:abc")
            fail("QR pairing tidak boleh mendaftarkan kunjungan")
        } catch (_: IllegalArgumentException) {
        }

        // QR dicabut wajib ditolak
        try {
            stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, revokedQr)
            fail("QR dicabut tidak boleh mendaftarkan kunjungan")
        } catch (_: IllegalArgumentException) {
        }

        // QR aktif berhasil mendaftarkan peserta
        val detail = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, activeQr, notes = "QR scan")
        assertEquals(DatabaseConstants.VisitStatus.REGISTERED, detail.visit.visitStatus)
        assertEquals(DatabaseConstants.VisitStage.REGISTRATION, detail.visit.currentStage)
        assertEquals(1, detail.visit.queueNumber)
        assertEquals(1, detail.stations.count { it.stationType == DatabaseConstants.VisitStage.MEASUREMENT && it.queueStatus == DatabaseConstants.StationQueueStatus.QUEUED })
    }

    @Test
    fun `02 manual lookup by name and code works while never exposing full NIK`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Pencarian")
        val secretNik = "3374099988776655"
        val (participant, _) = seedParticipantWithQr("psr_m1", "PMW-M101", "Budi Santoso", "LANSIA", secretNik)

        val byName = stack.visitMgr.searchParticipantsForRegistration(stack.ketuaToken, session.session.sessionId, "Budi")
        assertEquals(1, byName.size)
        assertEquals("PMW-M101", byName.first().participantCode)
        assertFalse(byName.first().matchedByQr)

        val byCode = stack.visitMgr.searchParticipantsForRegistration(stack.ketuaToken, session.session.sessionId, "PMW-M101")
        assertEquals(1, byCode.size)

        val registered = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, participant.participantId)
        val json = com.example.core.visit.VisitQueueJsonCodec.toVisitDetailJson(registered).toString()
        assertFalse("NIK penuh tidak boleh muncul pada JSON kunjungan/antrean", json.contains(secretNik))
        val lookupJson = com.example.core.visit.VisitQueueJsonCodec.toLookupJson(byName.first()).toString()
        assertFalse("NIK penuh tidak boleh muncul pada hasil pencarian", lookupJson.contains(secretNik))
    }

    @Test
    fun `03 rejects visit registration when session is DRAFT, CLOSED, or CANCELLED`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (p1, _) = seedParticipantWithQr("psr_s3", "PMW-S301", "Citra Lestari", "IBU_HAMIL")

        val draft = stack.sessionMgr.createSession(
            stack.ketuaToken,
            CreateSessionRequest(title = "Draf", sessionDate = "2026-06-01"),
        )
        try {
            stack.visitMgr.registerVisit(stack.ketuaToken, draft.session.sessionId, p1.participantId)
            fail("Sesi DRAFT wajib menolak pendaftaran")
        } catch (ex: VisitConflictException) {
            assertEquals("SESSION_NOT_OPEN", ex.code)
        }

        val toClose = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Akan Ditutup")
        stack.sessionMgr.closeSession(stack.ketuaToken, toClose.session.sessionId, "Selesai")
        try {
            stack.visitMgr.registerVisit(stack.ketuaToken, toClose.session.sessionId, p1.participantId)
            fail("Sesi CLOSED wajib menolak pendaftaran")
        } catch (ex: VisitConflictException) {
            assertEquals("SESSION_NOT_OPEN", ex.code)
        }

        val toCancel = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Akan Batal")
        stack.sessionMgr.cancelSession(stack.ketuaToken, toCancel.session.sessionId, "Hujan lebat")
        try {
            stack.visitMgr.registerVisit(stack.ketuaToken, toCancel.session.sessionId, p1.participantId)
            fail("Sesi CANCELLED wajib menolak pendaftaran")
        } catch (ex: VisitConflictException) {
            assertEquals("SESSION_NOT_OPEN", ex.code)
        }
    }

    @Test
    fun `04 prevents duplicate active visit for same participant in same session`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Duplikat")
        val (p1, qr1) = seedParticipantWithQr("psr_dup", "PMW-DUP1", "Dina Amelia", "BALITA")

        val first = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)
        assertEquals(1, first.visit.queueNumber)

        try {
            stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, qr1)
            fail("Duplikasi kunjungan aktif pada sesi yang sama wajib ditolak")
        } catch (ex: VisitConflictException) {
            assertEquals("DUPLICATE_ACTIVE_VISIT", ex.code)
            assertEquals(first.visit.visitId, ex.blockingId)
        }
    }

    @Test
    fun `05 allows same participant to register across different sessions while preserving prior visit`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (p1, _) = seedParticipantWithQr("psr_multi", "PMW-MLT1", "Eka Pratama", "BALITA")

        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Juni", "2026-06-05")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, p1.participantId)
        stack.sessionMgr.closeSession(stack.ketuaToken, s1.session.sessionId, "Tutup Sesi 1")

        val s2 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Juli", "2026-07-05")
        val v2 = stack.visitMgr.registerVisit(stack.ketuaToken, s2.session.sessionId, p1.participantId)

        assertFalse(v1.visit.visitId == v2.visit.visitId)
        assertEquals(s1.session.sessionId, v1.visit.sessionId)
        assertEquals(s2.session.sessionId, v2.visit.sessionId)
        assertEquals(2, dbManager.hostDatabase.activityDao().getVisitsForParticipant(p1.participantId).size)
    }

    @Test
    fun `06 enforces sequential stage progression and rejects skipping stages`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Urutan")
        val (p1, _) = seedParticipantWithQr("psr_seq", "PMW-SEQ1", "Fajar Nugroho", "BALITA")

        val reg = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)
        val vid = reg.visit.visitId

        // Dilarang klaim EXAMINATION sebelum MEASUREMENT selesai
        try {
            stack.visitMgr.claimVisitStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.EXAMINATION)
            fail("Tidak boleh melompat ke Pemeriksaan sebelum Pengukuran selesai")
        } catch (ex: VisitConflictException) {
            assertEquals("INVALID_STAGE_FOR_CLAIM", ex.code)
        }

        // MEASUREMENT: claim -> start -> complete
        stack.visitMgr.claimVisitStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.MEASUREMENT)
        val mStarted = stack.visitMgr.startStationStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.MEASUREMENT)
        assertEquals(DatabaseConstants.VisitStatus.IN_PROGRESS, mStarted.visit.visitStatus)
        assertEquals(DatabaseConstants.VisitStage.MEASUREMENT, mStarted.visit.currentStage)

        val mDone = stack.visitMgr.completeStationStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.MEASUREMENT)
        assertEquals(DatabaseConstants.VisitStage.EXAMINATION, mDone.visit.currentStage)

        // Dilarang klaim SERVICE sebelum EXAMINATION selesai
        try {
            stack.visitMgr.claimVisitStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.SERVICE)
            fail("Tidak boleh melompat ke Pelayanan sebelum Pemeriksaan selesai")
        } catch (ex: VisitConflictException) {
            assertEquals("INVALID_STAGE_FOR_CLAIM", ex.code)
        }

        // EXAMINATION -> SERVICE -> COMPLETED
        stack.visitMgr.claimVisitStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.EXAMINATION)
        stack.visitMgr.startStationStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.EXAMINATION)
        stack.visitMgr.completeStationStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.EXAMINATION)

        stack.visitMgr.claimVisitStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.SERVICE)
        stack.visitMgr.startStationStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.SERVICE)
        seedMinimalServiceForVisit(vid)
        val allDone = stack.visitMgr.completeStationStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.SERVICE)

        assertEquals(DatabaseConstants.VisitStatus.COMPLETED, allDone.visit.visitStatus)
        assertEquals(DatabaseConstants.VisitStage.COMPLETED, allDone.visit.currentStage)
        assertNotNull(allDone.visit.completedAt)
    }

    @Test
    fun `07 cancel visit requires reason, transitions safely, allows re-register if needed, and blocks cancelling COMPLETED`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Pembatalan")
        val (p1, _) = seedParticipantWithQr("psr_c1", "PMW-C1", "Gita Kirana", "REMAJA")
        val (p2, _) = seedParticipantWithQr("psr_c2", "PMW-C2", "Hadi Wijaya", "LANSIA")

        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)
        try {
            stack.visitMgr.cancelVisit(stack.ketuaToken, v1.visit.visitId, "ab")
            fail("Alasan < 3 karakter wajib ditolak")
        } catch (_: IllegalArgumentException) {
        }

        val cancelled = stack.visitMgr.cancelVisit(stack.ketuaToken, v1.visit.visitId, "Peserta pulang mendadak")
        assertEquals(DatabaseConstants.VisitStatus.CANCELLED, cancelled.visit.visitStatus)
        assertNotNull(cancelled.visit.cancelledAt)
        assertEquals("Peserta pulang mendadak", cancelled.visit.cancellationReason)

        // Setelah CANCELLED, peserta yang sama dapat mendaftar ulang dengan record baru sementara record lama tetap tersimpan
        val reRegistered = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)
        assertEquals(2, reRegistered.visit.queueNumber)
        assertEquals(2, dbManager.hostDatabase.activityDao().getVisitsForParticipant(p1.participantId).size)

        // Selesaikan v2 sampai COMPLETED -> dilarang dibatalkan
        val v2 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p2.participantId)
        completeAllStations(stack.visitMgr, stack.ketuaToken, v2.visit.visitId)
        try {
            stack.visitMgr.cancelVisit(stack.ketuaToken, v2.visit.visitId, "Coba batalkan selesai")
            fail("Kunjungan COMPLETED tidak boleh dibatalkan")
        } catch (ex: VisitConflictException) {
            assertEquals("CANNOT_CANCEL_COMPLETED_VISIT", ex.code)
        }
    }

    @Test
    fun `08 per-station queues maintain independent sequential numbering per session and station`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Antrean Stasiun")
        val (p1, _) = seedParticipantWithQr("psr_st1", "PMW-ST1", "Peserta 1", "BALITA")
        val (p2, _) = seedParticipantWithQr("psr_st2", "PMW-ST2", "Peserta 2", "BALITA")

        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)
        val v2 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p2.participantId)

        // Peserta 2 selesai pengukuran lebih dulu -> harus dapat Pemeriksaan #1 sementara Peserta 1 tetap Pengukuran #1
        stack.visitMgr.claimVisitStage(stack.ketuaToken, v2.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.visitMgr.completeStationStage(stack.ketuaToken, v2.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        stack.visitMgr.claimVisitStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.visitMgr.completeStationStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        val queues = stack.visitMgr.getSessionQueues(stack.ketuaToken, session.session.sessionId)
        assertEquals(2, queues.measurement.completed.size)
        assertEquals(listOf(1, 2), queues.measurement.completed.map { it.queueNumber })
        assertEquals(2, queues.examination.waiting.size)
        assertEquals(v2.visit.visitId, queues.examination.waiting[0].visitId)
        assertEquals(1, queues.examination.waiting[0].queueNumber)
        assertEquals(v1.visit.visitId, queues.examination.waiting[1].visitId)
        assertEquals(2, queues.examination.waiting[1].queueNumber)
    }

    @Test
    fun `09 non-FIFO selection claims queue #3 before #1 and #2 while preserving queue numbers`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Non-FIFO")
        val p1 = seedParticipantWithQr("psr_nf1", "PMW-NF1", "Satu", "BALITA").first
        val p2 = seedParticipantWithQr("psr_nf2", "PMW-NF2", "Dua", "BALITA").first
        val p3 = seedParticipantWithQr("psr_nf3", "PMW-NF3", "Tiga", "BALITA").first

        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)
        val v2 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p2.participantId)
        val v3 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p3.participantId)

        // Klaim antrean #3 langsung tanpa wajib mengambil #1 dulu
        val claimed3 = stack.visitMgr.claimVisitStage(stack.ketuaToken, v3.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        assertEquals(DatabaseConstants.StationQueueStatus.CLAIMED, claimed3.stations.first { it.stationType == DatabaseConstants.VisitStage.MEASUREMENT }.queueStatus)

        val snap = stack.visitMgr.getSessionQueues(stack.ketuaToken, session.session.sessionId)
        assertEquals(listOf(1, 2), snap.measurement.waiting.map { it.queueNumber })
        assertEquals(listOf(v1.visit.visitId, v2.visit.visitId), snap.measurement.waiting.map { it.visitId })
        assertEquals(listOf(3), snap.measurement.inProgress.map { it.queueNumber })
    }

    @Test
    fun `10 claim visit creates active VisitLeaseEntity lock in database`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Lease Record")
        val (p1, _) = seedParticipantWithQr("psr_lr1", "PMW-LR1", "Indah Sari", "BALITA")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)

        val claimed = stack.visitMgr.claimVisitStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        assertNotNull(claimed.visit.activeLease)
        assertTrue(claimed.visit.activeLease!!.isActive)

        val dbLease = dbManager.hostDatabase.activityDao().getActiveLeaseForVisit(v1.visit.visitId)
        assertNotNull(dbLease)
        assertEquals(DatabaseConstants.VisitStage.MEASUREMENT, dbLease!!.stationType)
        assertEquals(v1.visit.visitId, dbLease.activeLeaseKey)
    }

    @Test
    fun `11 concurrent claim race from two cadres allows exactly one winner and returns conflict to second`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenUkur1) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "kader_ukur1", "Kader Ukur 1", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_ukur_1")
        val (_, tokenUkur2) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "kader_ukur2", "Kader Ukur 2", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_ukur_2")
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Balap Klaim")
        val (p1, _) = seedParticipantWithQr("psr_race", "PMW-RC1", "Joko Susilo", "LANSIA")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)

        val outcomes = coroutineScope {
            listOf(tokenUkur1 to "dev_ukur_1", tokenUkur2 to "dev_ukur_2").map { (tok, dev) ->
                async {
                    runCatching {
                        stack.visitMgr.claimVisitStage(
                            actorSessionToken = tok,
                            visitId = v1.visit.visitId,
                            stationType = DatabaseConstants.VisitStage.MEASUREMENT,
                            actorDeviceId = dev,
                        )
                    }
                }
            }.awaitAll()
        }

        assertEquals("Tepat satu kader boleh menang klaim konkuren", 1, outcomes.count { it.isSuccess })
        assertEquals("Kader kedua harus ditolak conflict", 1, outcomes.count { it.isFailure })
        val err = outcomes.first { it.isFailure }.exceptionOrNull()
        assertTrue(err is VisitConflictException)
    }

    @Test
    fun `12 lease renew and release (owner and queues manage override) work properly`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenUkur1) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "ukur_a", "Ukur A", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_a")
        val (_, tokenUkur2) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "ukur_b", "Ukur B", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_b")
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Renew Release")
        val (p1, _) = seedParticipantWithQr("psr_rr1", "PMW-RR1", "Kartika Putri", "IBU_HAMIL")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)

        val claimed = stack.visitMgr.claimVisitStage(tokenUkur1, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_a")
        val originalExpiry = claimed.visit.activeLease!!.expiresAt

        currentTimeMs.addAndGet(30_000L)
        val renewed = stack.visitMgr.renewLease(tokenUkur1, v1.visit.visitId, actorDeviceId = "dev_a")
        assertTrue(renewed.visit.activeLease!!.expiresAt > originalExpiry)

        // Ukur B tidak punya queues.manage -> dilarang melepas klaim Ukur A
        try {
            stack.visitMgr.releaseLease(tokenUkur2, v1.visit.visitId, actorDeviceId = "dev_b")
            fail("Non-pemilik tanpa queues.manage tidak boleh melepas klaim kader lain")
        } catch (ex: AuthorizationException) {
            assertEquals("PERMISSION_DENIED", ex.code)
        }

        // Ketua punya queues.manage -> boleh melepas paksa klaim Ukur A
        val releasedByKetua = stack.visitMgr.releaseLease(stack.ketuaToken, v1.visit.visitId, "Kader pindah tugas")
        assertNull(releasedByKetua.visit.activeLease)

        // Setelah dilepas, Ukur B dapat mengklaim
        val claimedByB = stack.visitMgr.claimVisitStage(tokenUkur2, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_b")
        assertEquals("Ukur B", claimedByB.visit.activeLease!!.userName)
    }

    @Test
    fun `13 expired lease automatically releases lock, returns queue to QUEUED, and logs LEASE_EXPIRED`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenUkur1) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "ukur_exp1", "Ukur 1", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_exp_1")
        val (_, tokenUkur2) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "ukur_exp2", "Ukur 2", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_exp_2")
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Expiry")
        val (p1, _) = seedParticipantWithQr("psr_exp", "PMW-EXP1", "Lina Marlina", "IBU_NIFAS_MENYUSUI")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)

        stack.visitMgr.claimVisitStage(
            actorSessionToken = tokenUkur1,
            visitId = v1.visit.visitId,
            stationType = DatabaseConstants.VisitStage.MEASUREMENT,
            leaseDurationMs = VisitQueueManager.MIN_LEASE_DURATION_MS,
            actorDeviceId = "dev_exp_1",
        )

        // Majukan waktu melampaui batas expiry
        currentTimeMs.addAndGet(VisitQueueManager.MIN_LEASE_DURATION_MS + 5_000L)

        val cleaned = stack.visitMgr.purgeExpiredLeasesNow()
        assertEquals(1, cleaned)

        val detailAfter = stack.visitMgr.getVisitDetail(stack.ketuaToken, v1.visit.visitId)
        assertNull(detailAfter.visit.activeLease)
        val measStation = detailAfter.stations.first { it.stationType == DatabaseConstants.VisitStage.MEASUREMENT }
        assertEquals(DatabaseConstants.StationQueueStatus.QUEUED, measStation.queueStatus)
        assertTrue(detailAfter.events.any { it.eventType == DatabaseConstants.VisitEventType.LEASE_EXPIRED })

        // Sekarang kader lain boleh mengklaim
        val reclaimed = stack.visitMgr.claimVisitStage(tokenUkur2, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_exp_2")
        assertEquals("Ukur 2", reclaimed.visit.activeLease!!.userName)
    }

    @Test
    fun `14 blocks non-owner from starting or completing another cadres claimed stage`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenUkur1) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "u_own", "Pemilik", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_own")
        val (_, tokenUkur2) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "u_intr", "Penyerobot", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_intr")
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Blok Non-Owner")
        val (p1, _) = seedParticipantWithQr("psr_no1", "PMW-NO1", "Mira Susanti", "IBU_HAMIL")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)

        stack.visitMgr.claimVisitStage(tokenUkur1, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_own")

        try {
            stack.visitMgr.startStationStage(tokenUkur2, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_intr")
            fail("Non-pemilik lease tidak boleh memulai tahap")
        } catch (ex: VisitConflictException) {
            assertEquals("VISIT_LOCKED_BY_OTHER", ex.code)
        }

        try {
            stack.visitMgr.completeStationStage(tokenUkur2, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_intr")
            fail("Non-pemilik lease tidak boleh menyelesaikan tahap")
        } catch (ex: VisitConflictException) {
            assertEquals("VISIT_LOCKED_BY_OTHER", ex.code)
        }
    }

    @Test
    fun `15 default-deny RBAC rejects missing permission even if assigned to session and logs unauthorized attempt`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (ukurUser, tokenUkur) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "ukur_rbac", "Kader Ukur", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_rbac")
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi RBAC")
        // Assign ke session_cadres -> tetap TIDAK boleh melewati RBAC visits.register
        stack.sessionMgr.assignCadre(stack.ketuaToken, session.session.sessionId, ukurUser.userId, DatabaseConstants.SessionCadreRole.KADER_PELAKSANA)

        val (p1, _) = seedParticipantWithQr("psr_rbac", "PMW-RB1", "Nadia Putri", "BALITA")

        try {
            stack.visitMgr.registerVisit(tokenUkur, session.session.sessionId, p1.participantId, actorDeviceId = "dev_rbac")
            fail("Kader Pengukuran tanpa visits.register harus ditolak")
        } catch (ex: AuthorizationException) {
            assertEquals("PERMISSION_DENIED", ex.code)
        }

        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)
        try {
            stack.visitMgr.cancelVisit(tokenUkur, v1.visit.visitId, "Coba batal ilegal", actorDeviceId = "dev_rbac")
            fail("Kader Pengukuran tanpa visits.cancel harus ditolak")
        } catch (ex: AuthorizationException) {
            assertEquals("PERMISSION_DENIED", ex.code)
        }

        val deniedLogs = dbManager.hostDatabase.syncSecurityDao().getUserSecurityAuditLogs(20)
            .filter { it.action == DatabaseConstants.AuditAction.UNAUTHORIZED_ACCESS_DENIED }
        assertTrue(deniedLogs.size >= 2)
    }

    @Test
    fun `16 records complete visit_events and audit_logs lifecycle across registration, claim, renew, release, and completion`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Histori Lengkap")
        val (p1, _) = seedParticipantWithQr("psr_hist", "PMW-HS1", "Omar Hakim", "BALITA")

        val reg = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)
        val vid = reg.visit.visitId

        stack.visitMgr.claimVisitStage(stack.ketuaToken, vid, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.visitMgr.renewLease(stack.ketuaToken, vid)
        stack.visitMgr.releaseLease(stack.ketuaToken, vid, "Jeda sebentar")

        completeAllStations(stack.visitMgr, stack.ketuaToken, vid)

        val events = stack.visitMgr.getVisitHistory(stack.ketuaToken, vid)
        val types = events.map { it.eventType }.toSet()
        assertTrue(types.contains(DatabaseConstants.VisitEventType.REGISTERED))
        assertTrue(types.contains(DatabaseConstants.VisitEventType.QUEUED_TO_STATION))
        assertTrue(types.contains(DatabaseConstants.VisitEventType.CLAIMED))
        assertTrue(types.contains(DatabaseConstants.VisitEventType.LEASE_RENEWED))
        assertTrue(types.contains(DatabaseConstants.VisitEventType.LEASE_RELEASED))
        assertTrue(types.contains(DatabaseConstants.VisitEventType.STAGE_STARTED))
        assertTrue(types.contains(DatabaseConstants.VisitEventType.STAGE_COMPLETED))
        assertTrue(types.contains(DatabaseConstants.VisitEventType.MOVED_TO_NEXT_STAGE))
        assertTrue(types.contains(DatabaseConstants.VisitEventType.VISIT_COMPLETED))

        val audits = dbManager.hostDatabase.syncSecurityDao().observeRecentAuditLogs(50).first()
        assertTrue(audits.any { it.action == DatabaseConstants.AuditAction.VISIT_REGISTERED })
        assertTrue(audits.any { it.action == DatabaseConstants.AuditAction.VISIT_COMPLETED })
    }

    @Test
    fun `17 end-to-end Client HTTPS TLS certificate pinning flow handles lookup, register, claim conflict 409, and 401 unauthorized`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val port = findFreePort()
        val (serverMgr, pairingMgr) = buildHostStack(stack.authMgr, stack.sessionMgr, stack.visitMgr)
        val start = serverMgr.start(requestedPort = port)
        assertTrue("Server HTTPS Host harus menyala", start is HostServerStartResult.Started)

        createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "kader_daftar", "Kader Daftar", PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN, "d_unused")
        createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "kader_periksa1", "Kader Periksa 1", PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN, "d_unused2")

        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Client HTTPS")
        val (p1, qr1) = seedParticipantWithQr("psr_cli1", "PMW-CL1", "Putri Cahaya", "BALITA", "3374112233445566")

        // Pair 2 perangkat Client via HTTPS + certificate pinning
        val client1 = buildClientStack(pairingMgr, port, "HP Daftar")
        val client2 = buildClientStack(pairingMgr, port, "HP Periksa")

        // Sebelum login kader, call terproteksi wajib 401
        val unauthAttempt = client1.visitRepo.listVisitsForSession(session.session.sessionId)
        assertTrue(unauthAttempt is RemoteCallOutcome.Error && unauthAttempt.httpStatusCode == 401)

        // Login Client 1 (Kader Pendaftaran) dan Client 2 (Kader Pemeriksaan / Ketua)
        assertTrue(client1.authRepo.login("kader_daftar", "246810") is RemoteCallOutcome.Success)
        assertTrue(client2.authRepo.login("ketua_rw04", "135790") is RemoteCallOutcome.Success)

        // Client 1 mencari peserta via QR melalui HTTPS -> tanpa NIK
        val lookupRes = client1.visitRepo.searchParticipantsForRegistration(session.session.sessionId, qr1)
        assertTrue(lookupRes is RemoteCallOutcome.Success)
        assertEquals(p1.participantId, (lookupRes as RemoteCallOutcome.Success).data.first().participantId)

        // Client 1 mendaftarkan kunjungan via HTTPS
        val regRes = client1.visitRepo.registerVisit(session.session.sessionId, qr1, "Daftar via HP Client")
        assertTrue(regRes is RemoteCallOutcome.Success)
        val visitId = (regRes as RemoteCallOutcome.Success).data.visit.visitId

        // Kader Pendaftaran tidak punya visits.claim -> wajib HTTP 403
        val forbiddenClaim = client1.visitRepo.claimVisitStage(visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        assertTrue(forbiddenClaim is RemoteCallOutcome.Error && forbiddenClaim.httpStatusCode == 403)

        // Client 2 (Ketua) mengklaim & memulai & menyelesaikan MEASUREMENT via HTTPS
        assertTrue(client2.visitRepo.claimVisitStage(visitId, DatabaseConstants.VisitStage.MEASUREMENT) is RemoteCallOutcome.Success)
        // Mencoba klaim ulang yang sudah diklaim -> HTTP 409 Conflict
        val duplicateClaim = client2.visitRepo.claimVisitStage(visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        assertTrue(duplicateClaim is RemoteCallOutcome.Error && duplicateClaim.httpStatusCode == 409)

        assertTrue(client2.visitRepo.startStationStage(visitId, DatabaseConstants.VisitStage.MEASUREMENT) is RemoteCallOutcome.Success)
        val mDone = client2.visitRepo.completeStationStage(visitId, DatabaseConstants.VisitStage.MEASUREMENT, "Selesai ukur via HTTPS")
        assertTrue(mDone is RemoteCallOutcome.Success)
        assertEquals(DatabaseConstants.VisitStage.EXAMINATION, (mDone as RemoteCallOutcome.Success).data.visit.currentStage)

        val qRes = client2.visitRepo.getSessionQueues(session.session.sessionId)
        assertTrue(qRes is RemoteCallOutcome.Success)
        assertEquals(1, (qRes as RemoteCallOutcome.Success).data.examination.waiting.size)
    }

    @Test
    fun `18 closing session preserves unfinished visits without deleting or faking completion`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Tutup Aman")
        val (p1, _) = seedParticipantWithQr("psr_cls1", "PMW-CS1", "Qori Rahman", "BALITA")
        val (p2, _) = seedParticipantWithQr("psr_cls2", "PMW-CS2", "Rina Astuti", "LANSIA")

        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)
        val v2 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p2.participantId)
        completeAllStations(stack.visitMgr, stack.ketuaToken, v1.visit.visitId)

        // v2 masih REGISTERED / menunggu di Pengukuran ketika sesi ditutup
        val closed = stack.sessionMgr.closeSession(stack.ketuaToken, session.session.sessionId, "Tutup pukul 12.00")
        assertEquals(DatabaseConstants.SessionStatus.CLOSED, closed.canonicalStatus)
        val closingSummary = requireNotNull(closed.closingSummary)
        assertEquals(2, closingSummary.totalVisits)
        assertEquals(1, closingSummary.completedVisits)
        assertEquals(1, closingSummary.unfinishedVisits)

        val preservedV2 = stack.visitMgr.getVisitDetail(stack.ketuaToken, v2.visit.visitId)
        assertEquals(DatabaseConstants.VisitStatus.REGISTERED, preservedV2.visit.visitStatus)
        assertNull(preservedV2.visit.completedAt)
    }

    @Test
    fun `19 completes Stage 7B-1 visit workflow without requiring any clinical or measurement rows`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Operasional Non-Klinis")
        val (p1, _) = seedParticipantWithQr("psr_nk", "PMW-NK1", "Sari Wulandari", "IBU_HAMIL")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId)
        val completed = completeAllStations(stack.visitMgr, stack.ketuaToken, v1.visit.visitId)

        assertEquals(DatabaseConstants.VisitStatus.COMPLETED, completed.visit.visitStatus)
        assertTrue(dbManager.hostDatabase.examinationDao().getMeasurementsForVisit(v1.visit.visitId).isEmpty())
        assertTrue(dbManager.hostDatabase.examinationDao().getExaminationsForVisit(v1.visit.visitId).isEmpty())
        assertEquals(1, dbManager.hostDatabase.examinationDao().getServicesWithDetailsForVisit(v1.visit.visitId).size)
    }

    @Test
    fun `20 full backup and restore posmawar v7 preserves all visits, stations, events, and visit_leases`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Backup 7B1")
        val (p1, _) = seedParticipantWithQr("psr_bkp", "PMW-BK1", "Taufik Hidayat", "LANSIA")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, p1.participantId, "Catatan antrean")
        stack.visitMgr.claimVisitStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.visitMgr.startStationStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        val backupRepo = BackupRestoreRepository(
            databaseController = dbManager,
            clock = { currentTimeMs.get() },
        )
        val pwd = "SandiPosMawarV7!".toCharArray()
        val createdBackup = backupRepo.createBackupPackage(
            password = pwd,
            actorUserId = null,
            actorDeviceId = identityStore.getOrCreateHostId(),
        )
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, createdBackup.metadata.schemaVersion)
        assertEquals(BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, createdBackup.metadata.tableCount)

        val targetDbName = "test_stage7b1_restore_${UUID.randomUUID()}.db"
        val targetDbManager = PosMawarDatabaseManager.createIsolatedForTest(context, targetDbName)
        try {
            val targetBackupRepo = BackupRestoreRepository(
                databaseController = targetDbManager,
                clock = { currentTimeMs.get() },
            )
            val verification = targetBackupRepo.verifyBackupPackage(
                fileName = "stage7b1_v7.posmawar",
                rawBytes = createdBackup.bytes,
                password = pwd,
            )
            assertTrue("Backup v7 31 tabel harus lulus verifikasi", verification.isReadyForRestore)

            targetBackupRepo.executeRestore(
                fileName = "stage7b1_v7.posmawar",
                rawBytes = createdBackup.bytes,
                password = pwd,
                verificationReport = verification,
                explicitConfirmed = true,
            )

            val restoredVisit = targetDbManager.hostDatabase.activityDao().getActiveVisitById(v1.visit.visitId)
            assertNotNull(restoredVisit)
            assertEquals(DatabaseConstants.VisitStatus.IN_PROGRESS, restoredVisit!!.visitStatus)
            assertEquals(DatabaseConstants.VisitStage.MEASUREMENT, restoredVisit.currentStage)

            val restoredStations = targetDbManager.hostDatabase.activityDao().getStationsForVisit(v1.visit.visitId)
            assertEquals(2, restoredStations.size)

            val restoredEvents = targetDbManager.hostDatabase.activityDao().getEventsForVisit(v1.visit.visitId)
            assertTrue(restoredEvents.any { it.eventType == DatabaseConstants.VisitEventType.CLAIMED })

            val restoredLease = targetDbManager.hostDatabase.activityDao().getActiveLeaseForVisit(v1.visit.visitId)
            assertNotNull(restoredLease)
            assertTrue(restoredLease!!.isActive)
        } finally {
            runCatching { targetDbManager.closeHostDatabase() }
            runCatching { targetDbManager.clientDatabase.close() }
            context.deleteDatabase(targetDbName)
        }
    }

    // --- Helpers ---

    private data class HostTestStack(
        val authMgr: UserAuthAccountManager,
        val sessionMgr: PosyanduSessionManager,
        val visitMgr: VisitQueueManager,
        val ketuaToken: String,
    )

    private suspend fun setupHostManagers(): HostTestStack {
        val authMgr = UserAuthAccountManager(
            databaseController = dbManager,
            hostDeviceIdProvider = { identityStore.getOrCreateHostId() },
            clock = { currentTimeMs.get() },
        )
        authMgr.bootstrapInitialKetua(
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
        return HostTestStack(authMgr, sessionMgr, visitMgr, login.sessionToken)
    }

    private suspend fun createCadreUserAndToken(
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
        date: String = "2026-06-05",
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
        nik: String? = null,
    ): Pair<ParticipantEntity, String> {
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
            gender = "P",
            birthDate = "2022-01-15",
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
        return participant to qrToken
    }

    private suspend fun completeAllStations(
        visitMgr: VisitQueueManager,
        token: String,
        visitId: String,
    ): com.example.core.visit.VisitDetailBundle {
        listOf(
            DatabaseConstants.VisitStage.MEASUREMENT,
            DatabaseConstants.VisitStage.EXAMINATION,
        ).forEach { st ->
            visitMgr.claimVisitStage(token, visitId, st)
            visitMgr.startStationStage(token, visitId, st)
            visitMgr.completeStationStage(token, visitId, st)
        }
        visitMgr.claimVisitStage(token, visitId, DatabaseConstants.VisitStage.SERVICE)
        visitMgr.startStationStage(token, visitId, DatabaseConstants.VisitStage.SERVICE)
        seedMinimalServiceForVisit(visitId)
        return visitMgr.completeStationStage(token, visitId, DatabaseConstants.VisitStage.SERVICE)
    }

    private suspend fun seedMinimalServiceForVisit(visitId: String) {
        val db = dbManager.hostDatabase
        val existing = db.serviceDao().getActiveServicesForVisit(visitId)
        if (existing.isNotEmpty()) return
        val visit = db.activityDao().getActiveVisitById(visitId) ?: return
        val now = currentTimeMs.get()
        db.serviceDao().insertService(
            ServiceEntity(
                serviceId = "srv_seed_${UUID.randomUUID()}",
                visitId = visit.visitId,
                sessionId = visit.sessionId,
                participantId = visit.participantId,
                categoryAtService = visit.categoryAtVisit,
                serviceType = DatabaseConstants.ServiceCatalogKind.LAYANAN,
                serviceCode = "SEED_LAYANAN",
                serviceName = "Layanan Dasar Posyandu",
                recordingKind = DatabaseConstants.ServiceRecordingKind.SERVICE_GIVEN,
                serviceStatus = DatabaseConstants.ServiceStatus.COMPLETED,
                providedAt = now,
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    private fun buildHostStack(
        userAuthManager: UserAuthAccountManager,
        sessionManager: PosyanduSessionManager,
        visitQueueManager: VisitQueueManager,
    ): Pair<LocalHostServerManager, HostPairingManager> {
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
            sessionManager = sessionManager,
            visitQueueManager = visitQueueManager,
            bindHostOverride = "127.0.0.1",
        )
        serversToClean += serverMgr
        return serverMgr to pairingMgr
    }

    private data class ClientStack(
        val authRepo: ClientUserAuthRepository,
        val visitRepo: ClientVisitQueueRepository,
    )

    private suspend fun buildClientStack(
        pairingMgr: HostPairingManager,
        port: Int,
        deviceLabel: String,
    ): ClientStack {
        val clientDbName = "stage7b1_cli_${UUID.randomUUID()}.db"
        val localClientDb = Room.databaseBuilder(
            context,
            PosMawarClientDatabase::class.java,
            clientDbName,
        ).allowMainThreadQueries().build()
        clientDbsToClean += localClientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage7b1_ck_${UUID.randomUUID()}.json")
        val sesFile = File(context.noBackupFilesDir, "stage7b1_sk_${UUID.randomUUID()}.json")
        tempFilesToClean += credFile
        tempFilesToClean += sesFile

        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("7b1_c_${UUID.randomUUID()}"))
        val sesStore = ClientUserSessionStore(sesFile, AndroidKeyStoreMasterKeyProvider("7b1_s_${UUID.randomUUID()}"))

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
        )
    }

    private fun findFreePort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private class Stage7B1TestNetworkProvider(
        initial: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val state = MutableStateFlow(initial)
        override val networkState: StateFlow<NetworkConnectivityState> = state.asStateFlow()
        override fun refreshNow(): NetworkConnectivityState = state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit
    }
}
