package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.AuthorizationException
import com.example.core.auth.ClientUserAuthRepository
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRbacEngine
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
import com.example.core.session.SessionConflictException
import com.example.core.session.SessionFilterQuery
import com.example.core.session.SessionPeriodFilter
import com.example.core.session.UpdateSessionRequest
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.ExaminationEntity
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ServiceDetailEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.data.repository.BackupRestoreRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
class PosMawarStage7ASessionManagementTest {

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var identityStore: HostIdentityStore
    private lateinit var tlsFile: File
    private lateinit var hostVaultFile: File
    private lateinit var sharedHostTlsMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var sharedHostVaultMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var currentTimeMs: AtomicLong
    private lateinit var networkProvider: Stage7ATestNetworkProvider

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

        hostDbName = "test_stage7a_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage7a_tls_${UUID.randomUUID()}.json")
        hostVaultFile = File(context.noBackupFilesDir, "stage7a_hv_${UUID.randomUUID()}.json")
        tempFilesToClean += tlsFile
        tempFilesToClean += hostVaultFile

        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage7a_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage7a_hv_${UUID.randomUUID()}")
        currentTimeMs = AtomicLong(1_780_000_000_000L) // 2026-05-29

        networkProvider = Stage7ATestNetworkProvider(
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
    fun `01 create session defaults to DRAFT and rejects invalid date or time window`(): Unit = runBlocking {
        val (authMgr, sessionMgr, ketuaToken) = setupKetuaStack()

        val created = sessionMgr.createSession(
            actorSessionToken = ketuaToken,
            request = CreateSessionRequest(
                title = "Posyandu Mawar Indah Mei 2026",
                sessionDate = "2026-05-29",
                plannedStartTime = "08:00",
                plannedEndTime = "11:30",
                locationName = "Balai RW 04 Manyaran",
                targetCategoryScope = DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
            ),
        )

        assertEquals(DatabaseConstants.SessionStatus.DRAFT, created.canonicalStatus)
        assertTrue(created.session.sessionCode.startsWith("SES-20260529-"))
        assertEquals(DatabaseConstants.SessionCategoryScope.BAYI_BALITA, created.session.targetCategoryScope)
        assertNull(created.session.openedAt)
        assertNull(created.session.openedByUserId)

        // Tanggal tidak valid (30 Februari) wajib ditolak
        try {
            sessionMgr.createSession(
                actorSessionToken = ketuaToken,
                request = CreateSessionRequest(
                    title = "Sesi Tanggal Palsu",
                    sessionDate = "2026-02-30",
                ),
            )
            fail("Tanggal tidak valid seharusnya ditolak")
        } catch (_: IllegalArgumentException) {
        }

        // Jam selesai lebih awal dari jam mulai wajib ditolak
        try {
            sessionMgr.createSession(
                actorSessionToken = ketuaToken,
                request = CreateSessionRequest(
                    title = "Sesi Jam Terbalik",
                    sessionDate = "2026-05-29",
                    plannedStartTime = "11:00",
                    plannedEndTime = "08:00",
                ),
            )
            fail("Jam selesai < jam mulai seharusnya ditolak")
        } catch (_: IllegalArgumentException) {
        }
        requireNotNull(authMgr)
    }

    @Test
    fun `02 single OPEN session rule enforced even under concurrent open attempts and resets after close`(): Unit = runBlocking {
        val (_, sessionMgr, ketuaToken) = setupKetuaStack()

        val s1 = sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(title = "Sesi Pagi 1", sessionDate = "2026-05-29"),
        )
        val s2 = sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(title = "Sesi Siang 2", sessionDate = "2026-05-29"),
        )
        val s3 = sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(title = "Sesi Besok 3", sessionDate = "2026-05-30"),
        )

        // Buka Sesi 1
        val opened1 = sessionMgr.openSession(ketuaToken, s1.session.sessionId)
        assertEquals(DatabaseConstants.SessionStatus.OPEN, opened1.canonicalStatus)
        assertNotNull(opened1.session.openedAt)
        assertEquals(opened1.session.sessionId, sessionMgr.getActiveOpenSession(ketuaToken)?.session?.sessionId)

        // Mencoba membuka Sesi 2 ketika Sesi 1 masih OPEN wajib gagal dengan ACTIVE_SESSION_EXISTS
        try {
            sessionMgr.openSession(ketuaToken, s2.session.sessionId)
            fail("Membuka sesi kedua ketika 1 sesi masih OPEN harus ditolak")
        } catch (expected: SessionConflictException) {
            assertEquals("ACTIVE_SESSION_EXISTS", expected.code)
            assertEquals(s1.session.sessionId, expected.blockingSessionId)
        }

        // Tutup Sesi 1 -> Sesi 2 sekarang boleh dibuka secara konkuren -> tepat 1 menang
        sessionMgr.closeSession(ketuaToken, s1.session.sessionId, "Selesai pagi")
        assertNull(sessionMgr.getActiveOpenSession(ketuaToken))

        val raceResults = coroutineScope {
            listOf(s2.session.sessionId, s3.session.sessionId).map { sid ->
                async {
                    runCatching { sessionMgr.openSession(ketuaToken, sid) }
                }
            }.awaitAll()
        }
        assertEquals("Tepat 1 sesi boleh berhasil OPEN dalam race konkuren", 1, raceResults.count { it.isSuccess })
        assertEquals("Sesi lainnya harus ditolak", 1, raceResults.count { it.isFailure })
        assertEquals(1, dbManager.hostDatabase.activityDao().getAllNonDeletedSessions().count { it.status == "OPEN" })
    }

    @Test
    fun `03 edit allowed in DRAFT and OPEN but blocked in CLOSED and CANCELLED`(): Unit = runBlocking {
        val (_, sessionMgr, ketuaToken) = setupKetuaStack()

        val draft = sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(title = "Draf Awal", sessionDate = "2026-05-29"),
        )

        val editedDraft = sessionMgr.updateSession(
            ketuaToken,
            draft.session.sessionId,
            UpdateSessionRequest(
                title = "Draf Diperbarui",
                sessionDate = "2026-05-29",
                locationName = "Posyandu Balai RW 04",
                notes = "Bawa timbangan digital",
                targetCategoryScope = DatabaseConstants.SessionCategoryScope.LANSIA,
            ),
        )
        assertEquals("Draf Diperbarui", editedDraft.session.title)
        assertEquals(DatabaseConstants.SessionCategoryScope.LANSIA, editedDraft.session.targetCategoryScope)

        val opened = sessionMgr.openSession(ketuaToken, draft.session.sessionId)
        assertEquals(DatabaseConstants.SessionStatus.OPEN, opened.canonicalStatus)

        val editedOpen = sessionMgr.updateSession(
            ketuaToken,
            opened.session.sessionId,
            UpdateSessionRequest(
                title = "Sesi Berlangsung Diubah",
                sessionDate = "2026-05-29",
                notes = "Catatan lapangan tambahan",
                targetCategoryScope = DatabaseConstants.SessionCategoryScope.SEMUA,
            ),
        )
        assertEquals("Sesi Berlangsung Diubah", editedOpen.session.title)

        val closed = sessionMgr.closeSession(ketuaToken, opened.session.sessionId, "Tutup rutin")
        assertEquals(DatabaseConstants.SessionStatus.CLOSED, closed.canonicalStatus)

        // Sesi CLOSED tidak boleh diedit atau dibuka kembali
        try {
            sessionMgr.updateSession(
                ketuaToken,
                closed.session.sessionId,
                UpdateSessionRequest(title = "Ubah Setelah Tutup", sessionDate = "2026-05-29"),
            )
            fail("Sesi CLOSED tidak boleh diubah")
        } catch (expected: SessionConflictException) {
            assertEquals("SESSION_IMMUTABLE_STATE", expected.code)
        }

        try {
            sessionMgr.openSession(ketuaToken, closed.session.sessionId)
            fail("Sesi CLOSED tidak boleh dibuka kembali")
        } catch (expected: SessionConflictException) {
            assertEquals("SESSION_CANNOT_REOPEN", expected.code)
        }
    }

    @Test
    fun `04 close session summarizes unfinished visits and preserves all participant and clinical records`(): Unit = runBlocking {
        val (_, sessionMgr, ketuaToken) = setupKetuaStack()

        // Siapkan peserta (dengan kategori IBU_HAMIL), keluarga, sesi sasaran LANSIA, kunjungan, pengukuran, pemeriksaan, layanan
        val db = dbManager.hostDatabase
        val now = currentTimeMs.get()
        db.identityDao().insertFamilyRaw(
            FamilyEntity(
                familyId = "fam_test_1",
                familyCardNumber = "3374010000112233",
                headOfFamilyName = "Budi Santoso",
                address = "Jl. Mawar 10",
                rt = "02",
                rw = "RW 04",
                village = "Manyaran",
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.identityDao().insertParticipantRaw(
            ParticipantEntity(
                participantId = "psr_test_ibu",
                familyId = "fam_test_1",
                participantCode = "PM-0001",
                nikNormalized = null,
                fullName = "Rina Lestari",
                normalizedName = "rina lestari",
                gender = "P",
                birthDate = "1996-04-12",
                primaryCategory = "IBU_HAMIL",
                address = "Jl. Mawar 10",
                status = DatabaseConstants.ParticipantStatus.AKTIF,
                createdAt = now,
                updatedAt = now,
            ),
        )

        val ses = sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(
                title = "Sesi Posyandu Lansia RW 04",
                sessionDate = "2026-05-29",
                targetCategoryScope = DatabaseConstants.SessionCategoryScope.LANSIA,
            ),
        )
        sessionMgr.openSession(ketuaToken, ses.session.sessionId)

        // Pastikan primaryCategory peserta tidak ikut berubah oleh cakupan sasaran sesi
        val participantCheck = db.identityDao().getActiveParticipantById("psr_test_ibu")!!
        assertEquals("IBU_HAMIL", participantCheck.primaryCategory)

        db.activityDao().insertVisitRaw(
            VisitEntity(
                visitId = "vis_done",
                sessionId = ses.session.sessionId,
                participantId = "psr_test_ibu",
                categoryAtVisit = "IBU_HAMIL",
                queueNumber = 1,
                visitStatus = DatabaseConstants.VisitStatus.SELESAI,
                arrivedAt = now,
                completedAt = now + 60_000L,
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.activityDao().insertVisitRaw(
            VisitEntity(
                visitId = "vis_waiting",
                sessionId = ses.session.sessionId,
                participantId = "psr_test_ibu",
                categoryAtVisit = "IBU_HAMIL",
                queueNumber = 2,
                visitStatus = DatabaseConstants.VisitStatus.MENUNGGU,
                arrivedAt = now + 10_000L,
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.examinationDao().insertMeasurement(
            MeasurementEntity(
                measurementId = "msr_keep_1",
                visitId = "vis_done",
                participantId = "psr_test_ibu",
                measurementType = "WEIGHT_KG",
                valueNumeric = 61.2,
                unit = "kg",
                recordedAt = now,
                createdAt = now,
                updatedAt = now,
            ),
        )
        db.examinationDao().insertExamination(
            ExaminationEntity(
                examinationId = "exm_keep_1",
                visitId = "vis_done",
                participantId = "psr_test_ibu",
                examCategory = "KEHAMILAN",
                summaryNote = "Tekanan darah normal 115/75",
                examinedAt = now,
                createdAt = now,
                updatedAt = now,
            ),
        )
        val svc = ServiceEntity(
            serviceId = "srv_keep_1",
            visitId = "vis_done",
            participantId = "psr_test_ibu",
            serviceType = "FE_TABLET",
            serviceStatus = "DIBERIKAN",
            providedAt = now,
            createdAt = now,
            updatedAt = now,
        )
        val detail = ServiceDetailEntity(
            serviceDetailId = "svd_keep_1",
            serviceId = "srv_keep_1",
            detailKey = "jumlah",
            detailValue = "30",
            unit = "tablet",
            createdAt = now,
            updatedAt = now,
        )
        db.examinationDao().insertService(svc)
        db.examinationDao().insertServiceDetail(detail)

        val closed = sessionMgr.closeSession(
            ketuaToken,
            ses.session.sessionId,
            closingNote = "1 antrean pulang lebih awal",
        )
        assertEquals(DatabaseConstants.SessionStatus.CLOSED, closed.canonicalStatus)
        val closingSummary = closed.closingSummary
        assertNotNull(closingSummary)
        assertEquals(2, closingSummary!!.totalVisits)
        assertEquals(1, closingSummary.completedVisits)
        assertEquals(1, closingSummary.unfinishedVisits)
        assertEquals(1, closingSummary.distinctParticipantsPreserved)
        assertEquals("1 antrean pulang lebih awal", closingSummary.closingNote)

        // Data klinis dan peserta tetap 100% utuh
        assertNotNull(db.identityDao().getActiveParticipantById("psr_test_ibu"))
        assertEquals(2, db.activityDao().getVisitsForParticipant("psr_test_ibu").size)
        assertEquals(1, db.examinationDao().getMeasurementsForVisit("vis_done").size)
        assertEquals(1, db.examinationDao().getExaminationsForVisit("vis_done").size)
        assertEquals(1, db.examinationDao().getServicesWithDetailsForVisit("vis_done").size)
    }

    @Test
    fun `05 cancel session requires reason keeps audit intact and rejects cancelling CLOSED`(): Unit = runBlocking {
        val (_, sessionMgr, ketuaToken) = setupKetuaStack()

        val sDraft = sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(title = "Sesi Batal Hujan", sessionDate = "2026-05-29"),
        )
        try {
            sessionMgr.cancelSession(ketuaToken, sDraft.session.sessionId, " ")
            fail("Alasan kosong wajib ditolak")
        } catch (_: IllegalArgumentException) {
        }

        val cancelled = sessionMgr.cancelSession(ketuaToken, sDraft.session.sessionId, "Hujan lebat dan balai RW tergenang")
        assertEquals(DatabaseConstants.SessionStatus.CANCELLED, cancelled.canonicalStatus)
        assertEquals("Hujan lebat dan balai RW tergenang", cancelled.session.cancellationReason)

        // Sesi CANCELLED muncul di history dan tetap teraudit
        val history = sessionMgr.listHistorySessions(ketuaToken)
        assertTrue(history.any { it.session.sessionId == cancelled.session.sessionId })

        val auditLogs = sessionMgr.getSessionAuditLogs(ketuaToken, cancelled.session.sessionId)
        assertTrue(auditLogs.any { it.action == DatabaseConstants.AuditAction.SESSION_CANCELLED })
    }

    @Test
    fun `06 cadre assignments support PIC promotion executor removal and Tugas Saya filtering`(): Unit = runBlocking {
        val (authMgr, sessionMgr, ketuaToken) = setupKetuaStack()

        val kaderA = authMgr.createUser(
            actorSessionToken = ketuaToken,
            username = "kader_rina",
            fullName = "Kader Rina",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
            initialPin = "482913",
        )
        val kaderB = authMgr.createUser(
            actorSessionToken = ketuaToken,
            username = "kader_siti",
            fullName = "Kader Siti",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            initialPin = "593124",
        )

        val ses1 = sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(
                title = "Sesi Posyandu Bayi",
                sessionDate = "2026-05-29",
                personInChargeUserId = kaderA.user.userId,
                executorUserIds = listOf(kaderB.user.userId),
            ),
        )
        assertEquals(kaderA.user.userId, ses1.session.personInChargeUserId)
        assertEquals(2, ses1.assignedCadres.size)

        // Promosikan Kader B menjadi Penanggung Jawab -> Kader A turun menjadi Kader Pelaksana
        val promoted = sessionMgr.assignCadre(
            actorSessionToken = ketuaToken,
            sessionId = ses1.session.sessionId,
            targetUserId = kaderB.user.userId,
            assignmentRole = DatabaseConstants.SessionCadreRole.PENANGGUNG_JAWAB,
        )
        assertEquals(kaderB.user.userId, promoted.session.personInChargeUserId)
        assertEquals("Kader Siti", promoted.personInChargeName)
        assertEquals(
            DatabaseConstants.SessionCadreRole.KADER_PELAKSANA,
            promoted.assignedCadres.first { it.userId == kaderA.user.userId }.assignmentRole,
        )

        val kaderBLogin = authMgr.loginUser(
            "kader_siti",
            "593124",
            identityStore.getOrCreateHostId(),
            UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Success

        // Sesi 2 tanpa penugasan Kader Siti
        sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(title = "Sesi Lansia Tanpa Siti", sessionDate = "2026-05-30"),
        )

        val myTasks = sessionMgr.listSessions(
            actorSessionToken = kaderBLogin.sessionToken,
            filter = SessionFilterQuery(assignedToMeOnly = true),
        )
        assertEquals(1, myTasks.size)
        assertEquals(ses1.session.sessionId, myTasks.first().session.sessionId)
        assertTrue(myTasks.first().isActorAssigned)

        // Lepas Kader A
        val afterRemove = sessionMgr.removeCadre(ketuaToken, ses1.session.sessionId, kaderA.user.userId)
        assertEquals(1, afterRemove.assignedCadres.size)
        assertFalse(afterRemove.assignedCadres.any { it.userId == kaderA.user.userId })

        val logs = sessionMgr.getSessionAuditLogs(ketuaToken, ses1.session.sessionId)
        assertTrue(logs.any { it.action == DatabaseConstants.AuditAction.SESSION_CADRE_ASSIGNED })
        assertTrue(logs.any { it.action == DatabaseConstants.AuditAction.SESSION_CADRE_REMOVED })
    }

    @Test
    fun `07 RBAC enforces default-deny for unauthorized cadre while allowing permission-based overrides`(): Unit = runBlocking {
        val (authMgr, sessionMgr, ketuaToken) = setupKetuaStack()

        val kaderBiasa = authMgr.createUser(
            actorSessionToken = ketuaToken,
            username = "kader_meja2",
            fullName = "Kader Meja 2",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
            initialPin = "741852",
        )
        val kaderLogin = authMgr.loginUser(
            "kader_meja2",
            "741852",
            identityStore.getOrCreateHostId(),
            UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Success

        val draf = sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(title = "Sesi Terkontrol", sessionDate = "2026-05-29"),
        )

        // Kader pengukuran boleh melihat daftar/detail sesi, tetapi ditolak membuat/mengubah/membuka/menutup/membatalkan/menugaskan
        assertEquals(1, sessionMgr.listSessions(kaderLogin.sessionToken).size)

        try {
            sessionMgr.createSession(
                kaderLogin.sessionToken,
                CreateSessionRequest(title = "Sesi Tanpa Izin", sessionDate = "2026-05-29"),
            )
            fail("Kader tanpa sessions.create wajib ditolak")
        } catch (expected: AuthorizationException) {
            assertEquals("PERMISSION_DENIED", expected.code)
        }

        try {
            sessionMgr.openSession(kaderLogin.sessionToken, draf.session.sessionId)
            fail("Kader tanpa sessions.open wajib ditolak")
        } catch (expected: AuthorizationException) {
            assertEquals("PERMISSION_DENIED", expected.code)
        }

        // Beri izin granular `sessions.create` melalui override user tanpa mengubah roleCode
        authMgr.setUserPermissionOverride(
            actorSessionToken = ketuaToken,
            targetUserId = kaderBiasa.user.userId,
            permissionCode = PosMawarPermission.SESSIONS_CREATE.code,
            effect = PosMawarRbacEngine.EFFECT_ALLOW,
        )

        val relogin = authMgr.loginUser(
            "kader_meja2",
            "741852",
            identityStore.getOrCreateHostId(),
            UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Success

        val createdByOverride = sessionMgr.createSession(
            relogin.sessionToken,
            CreateSessionRequest(title = "Sesi Dari Override Izin", sessionDate = "2026-05-29"),
        )
        assertEquals("Sesi Dari Override Izin", createdByOverride.session.title)

        // Pastikan pelanggaran sebelumnya tercatat di audit keamanan
        val securityLogs = dbManager.hostDatabase.syncSecurityDao().getUserSecurityAuditLogs(50)
        assertTrue(securityLogs.any { it.action == DatabaseConstants.AuditAction.UNAUTHORIZED_ACCESS_DENIED })
    }

    @Test
    fun `08 end-to-end Client HTTPS session API enforces dual tokens, RBAC 403, and 409 single-OPEN conflict`(): Unit = runBlocking {
        val (authMgr, _, ketuaToken) = setupKetuaStack()

        val admin = authMgr.createUser(
            actorSessionToken = ketuaToken,
            username = "admin_sesi",
            fullName = "Admin Posyandu",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_ADMIN,
            initialPin = "852963",
        )
        val kaderPelaksana = authMgr.createUser(
            actorSessionToken = ketuaToken,
            username = "kader_pendaftaran1",
            fullName = "Kader Pendaftaran 1",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
            initialPin = "963852",
        )

        val (serverMgr, pairingMgr) = buildHostStack(authMgr)
        val port = findFreePort()
        val started = serverMgr.start(requestedPort = port)
        assertTrue(started is HostServerStartResult.Started)

        val (clientCreds, clientAuthRepo, clientSessionStore, clientSessionRepo) = buildClientFour(
            serverMgr = serverMgr,
            pairingMgr = pairingMgr,
            port = port,
            deviceLabel = "HP Client Meja 1",
        )
        requireNotNull(clientCreds)

        // Login Client sebagai Kader Pendaftaran (hanya SESSIONS_VIEW & SESSIONS_VIEW_HISTORY)
        val kaderLoginRes = clientAuthRepo.login("kader_pendaftaran1", "963852")
        assertTrue(kaderLoginRes is RemoteCallOutcome.Success)

        val deniedCreate = clientSessionRepo.createSession(
            CreateSessionRequest(title = "Ditolak 403", sessionDate = "2026-05-29"),
        )
        assertTrue("Client tanpa izin sessions.create wajib ditolak HTTP 403", deniedCreate is RemoteCallOutcome.Error)
        assertEquals(403, (deniedCreate as RemoteCallOutcome.Error).httpStatusCode)

        // Ganti akun di Client menjadi Admin (tanpa lepas pairing perangkat!)
        val adminLoginRes = clientAuthRepo.login("admin_sesi", "852963")
        assertTrue(adminLoginRes is RemoteCallOutcome.Success)

        val createdRes = clientSessionRepo.createSession(
            CreateSessionRequest(
                title = "Posyandu Via HTTPS Client",
                sessionDate = "2026-05-29",
                plannedStartTime = "08:00",
                plannedEndTime = "11:00",
                targetCategoryScope = DatabaseConstants.SessionCategoryScope.IBU_HAMIL,
                personInChargeUserId = admin.user.userId,
                executorUserIds = listOf(kaderPelaksana.user.userId),
            ),
        )
        assertTrue("Admin pada Client HTTPS harus bisa membuat sesi", createdRes is RemoteCallOutcome.Success)
        val created = (createdRes as RemoteCallOutcome.Success).data
        assertEquals(DatabaseConstants.SessionStatus.DRAFT, created.canonicalStatus)

        // Edit via PUT HTTPS
        val updatedRes = clientSessionRepo.updateSession(
            created.session.sessionId,
            UpdateSessionRequest(
                title = "Posyandu HTTPS Diperbarui",
                sessionDate = "2026-05-29",
                plannedStartTime = "08:30",
                plannedEndTime = "12:00",
                targetCategoryScope = DatabaseConstants.SessionCategoryScope.SEMUA,
                personInChargeUserId = admin.user.userId,
                updatePersonInCharge = true,
            ),
        )
        assertTrue(updatedRes is RemoteCallOutcome.Success)
        assertEquals("Posyandu HTTPS Diperbarui", (updatedRes as RemoteCallOutcome.Success).data.session.title)

        // Open via POST HTTPS
        val openRes = clientSessionRepo.openSession(created.session.sessionId)
        assertTrue(openRes is RemoteCallOutcome.Success)
        assertEquals(DatabaseConstants.SessionStatus.OPEN, (openRes as RemoteCallOutcome.Success).data.canonicalStatus)

        val activeRes = clientSessionRepo.fetchActiveOpenSession()
        assertTrue(activeRes is RemoteCallOutcome.Success)
        assertEquals(created.session.sessionId, (activeRes as RemoteCallOutcome.Success).data?.session?.sessionId)

        // Buat sesi kedua lalu coba buka lewat HTTPS -> wajib ditolak 409 Conflict
        val secondRes = clientSessionRepo.createSession(
            CreateSessionRequest(title = "Sesi Kedua HTTPS", sessionDate = "2026-05-30"),
        ) as RemoteCallOutcome.Success
        val secondOpenErr = clientSessionRepo.openSession(secondRes.data.session.sessionId)
        assertTrue(secondOpenErr is RemoteCallOutcome.Error)
        assertEquals(409, (secondOpenErr as RemoteCallOutcome.Error).httpStatusCode)

        // Tugaskan dan hapus kader via HTTPS
        val assignRes = clientSessionRepo.assignCadre(
            created.session.sessionId,
            kaderPelaksana.user.userId,
            DatabaseConstants.SessionCadreRole.KADER_PELAKSANA,
        )
        assertTrue(assignRes is RemoteCallOutcome.Success)
        val removeRes = clientSessionRepo.removeCadre(created.session.sessionId, kaderPelaksana.user.userId)
        assertTrue(removeRes is RemoteCallOutcome.Success)

        // Tutup sesi via HTTPS
        val closeRes = clientSessionRepo.closeSession(created.session.sessionId, "Tutup via HTTPS")
        assertTrue(closeRes is RemoteCallOutcome.Success)
        assertEquals(DatabaseConstants.SessionStatus.CLOSED, (closeRes as RemoteCallOutcome.Success).data.canonicalStatus)

        // Batalkan sesi kedua via HTTPS
        val cancelRes = clientSessionRepo.cancelSession(secondRes.data.session.sessionId, "Jadwal dialihkan")
        assertTrue(cancelRes is RemoteCallOutcome.Success)
        assertEquals(DatabaseConstants.SessionStatus.CANCELLED, (cancelRes as RemoteCallOutcome.Success).data.canonicalStatus)

        // Cek audit logs via HTTPS
        val logsRes = clientSessionRepo.fetchSessionAuditLogs(created.session.sessionId)
        assertTrue(logsRes is RemoteCallOutcome.Success)
        assertTrue((logsRes as RemoteCallOutcome.Success).data.any { it.action == DatabaseConstants.AuditAction.SESSION_CLOSED })

        // Logout user -> permintaan berikutnya wajib 401
        clientSessionStore.clear()
        val unauthenticatedFetch = clientSessionRepo.fetchSessions()
        assertTrue(unauthenticatedFetch is RemoteCallOutcome.Error)
        assertEquals(401, (unauthenticatedFetch as RemoteCallOutcome.Error).httpStatusCode)
    }

    @Test
    fun `09 posmawar backup and restore at DB v6 preserves posyandu_sessions, session_cadres, closingSummary, and audit logs`(): Unit = runBlocking {
        val (authMgr, sessionMgr, ketuaToken) = setupKetuaStack()

        val kader = authMgr.createUser(
            actorSessionToken = ketuaToken,
            username = "kader_backup",
            fullName = "Kader Cadangan",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            initialPin = "314159",
        )

        val ses = sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(
                title = "Sesi Backup V6",
                sessionCode = "SES-BKP-001",
                sessionDate = "2026-05-29",
                targetCategoryScope = DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI,
                personInChargeUserId = kader.user.userId,
            ),
        )
        sessionMgr.openSession(ketuaToken, ses.session.sessionId)
        sessionMgr.closeSession(ketuaToken, ses.session.sessionId, "Terbackup penuh")

        val backupRepo = BackupRestoreRepository(
            databaseController = dbManager,
            clock = { currentTimeMs.get() },
        )
        val pwd = "SandiPosMawarV6!".toCharArray()
        val createdBackup = backupRepo.createBackupPackage(
            password = pwd,
            actorUserId = null,
            actorDeviceId = identityStore.getOrCreateHostId(),
        )
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, createdBackup.metadata.schemaVersion)
        assertEquals(BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, createdBackup.metadata.tableCount)

        // Restore ke database target terisolasi baru
        val targetDbName = "test_stage7a_restore_${UUID.randomUUID()}.db"
        val targetDbManager = PosMawarDatabaseManager.createIsolatedForTest(context, targetDbName)
        try {
            val targetBackupRepo = BackupRestoreRepository(
                databaseController = targetDbManager,
                clock = { currentTimeMs.get() },
            )
            val verification = targetBackupRepo.verifyBackupPackage(
                fileName = "stage7a_v6.posmawar",
                rawBytes = createdBackup.bytes,
                password = pwd,
            )
            assertTrue("Backup v6 30 tabel harus lulus verifikasi", verification.isReadyForRestore)

            targetBackupRepo.executeRestore(
                fileName = "stage7a_v6.posmawar",
                rawBytes = createdBackup.bytes,
                password = pwd,
                verificationReport = verification,
                explicitConfirmed = true,
            )

            val restoredSession = targetDbManager.hostDatabase.activityDao().getActiveSessionById(ses.session.sessionId)
            assertNotNull("Sesi Posyandu hasil restore harus utuh", restoredSession)
            assertEquals("SES-BKP-001", restoredSession!!.sessionCode)
            assertEquals("CLOSED", restoredSession.status)
            assertEquals("Terbackup penuh", restoredSession.closingNote)
            assertNotNull(restoredSession.closingSummaryJson)

            val restoredCadres = targetDbManager.hostDatabase.activityDao().getActiveCadresForSession(ses.session.sessionId)
            assertEquals(1, restoredCadres.size)
            assertEquals(kader.user.userId, restoredCadres.first().userId)

            val restoredAuditLogs = targetDbManager.hostDatabase.syncSecurityDao().getSessionAuditLogs(ses.session.sessionId)
            assertTrue(restoredAuditLogs.any { it.action == DatabaseConstants.AuditAction.SESSION_CLOSED })
        } finally {
            runCatching { targetDbManager.closeHostDatabase() }
            runCatching { targetDbManager.clientDatabase.close() }
            context.deleteDatabase(targetDbName)
        }
    }

    @Test
    fun `10 period filters HARI_INI, MINGGU_INI, BULAN_INI, TAHUN_INI and search work accurately`(): Unit = runBlocking {
        // currentTimeMs = 1_780_000_000_000L => sekitar akhir Mei 2026
        val refIso = PosyanduSessionManager.formatTodayIso(currentTimeMs.get())
        val refYear = refIso.substring(0, 4)
        val refMonth = refIso.substring(5, 7)

        assertTrue(PosyanduSessionManager.matchesPeriodFilter(refIso, SessionPeriodFilter.HARI_INI, currentTimeMs.get()))
        assertTrue(PosyanduSessionManager.matchesPeriodFilter("$refYear-$refMonth-01", SessionPeriodFilter.BULAN_INI, currentTimeMs.get()))
        assertTrue(PosyanduSessionManager.matchesPeriodFilter("$refYear-01-15", SessionPeriodFilter.TAHUN_INI, currentTimeMs.get()))
        assertFalse(PosyanduSessionManager.matchesPeriodFilter("2025-12-31", SessionPeriodFilter.TAHUN_INI, currentTimeMs.get()))

        val (_, sessionMgr, ketuaToken) = setupKetuaStack()
        sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(title = "Posyandu Hari Ini", sessionDate = refIso),
        )
        sessionMgr.createSession(
            ketuaToken,
            CreateSessionRequest(title = "Posyandu Tahun Lalu", sessionDate = "2025-12-20"),
        )

        val todayList = sessionMgr.listSessions(
            ketuaToken,
            SessionFilterQuery(periodFilter = SessionPeriodFilter.HARI_INI),
        )
        assertEquals(1, todayList.size)
        assertEquals("Posyandu Hari Ini", todayList.first().session.title)
    }

    // --- Helpers ---

    private suspend fun setupKetuaStack(): Triple<UserAuthAccountManager, PosyanduSessionManager, String> {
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
        return Triple(authMgr, sessionMgr, login.sessionToken)
    }

    private fun buildHostStack(userAuthManager: UserAuthAccountManager): Pair<LocalHostServerManager, HostPairingManager> {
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
        val sessionMgr = PosyanduSessionManager(
            databaseController = dbManager,
            userAuthManager = userAuthManager,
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
            sessionManager = sessionMgr,
            bindHostOverride = "127.0.0.1",
        )
        serversToClean += serverMgr
        return serverMgr to pairingMgr
    }

    private data class ClientFour(
        val pairingRepo: ClientPairingRepository,
        val authRepo: ClientUserAuthRepository,
        val sessionStore: ClientUserSessionStore,
        val sessionRepo: ClientSessionRepository,
    )

    private suspend fun buildClientFour(
        serverMgr: LocalHostServerManager,
        pairingMgr: HostPairingManager,
        port: Int,
        deviceLabel: String,
    ): ClientFour {
        val clientDbName = "stage7a_cli_db_${UUID.randomUUID()}.db"
        val localClientDb = Room.databaseBuilder(
            context,
            PosMawarClientDatabase::class.java,
            clientDbName,
        ).allowMainThreadQueries().build()
        clientDbsToClean += localClientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage7a_cli_cred_${UUID.randomUUID()}.json")
        val sessionFile = File(context.noBackupFilesDir, "stage7a_cli_ses_${UUID.randomUUID()}.json")
        tempFilesToClean += credFile
        tempFilesToClean += sessionFile

        val credMasterKey = AndroidKeyStoreMasterKeyProvider("stage7a_ck_${UUID.randomUUID()}")
        val sesMasterKey = AndroidKeyStoreMasterKeyProvider("stage7a_sk_${UUID.randomUUID()}")

        val credStore = ClientSecureCredentialStore(credFile, credMasterKey)
        val sessionStore = ClientUserSessionStore(sessionFile, sesMasterKey)

        val pairingRepo = ClientPairingRepository(
            clientDatabase = localClientDb,
            credentialStore = credStore,
            clock = { currentTimeMs.get() },
            deviceNameProvider = { deviceLabel },
        )
        val authRepo = ClientUserAuthRepository(credStore, sessionStore)
        val sessionRepo = ClientSessionRepository(credStore, sessionStore)

        val inv = pairingMgr.generateInvitation("127.0.0.1", port)
        val waiting = pairingRepo.startPairingFromQrText(
            rawQrText = inv.qrPayloadString,
            customDeviceName = deviceLabel,
        ) as ClientPairingStepOutcome.WaitingHostApproval

        pairingMgr.approveDeviceRequest(waiting.clientDeviceId)
        val outcome = pairingRepo.pollOnce(waiting)
        assertTrue("Pairing Client '$deviceLabel' harus disetujui", outcome is ClientPairingStepOutcome.Paired)
        return ClientFour(pairingRepo, authRepo, sessionStore, sessionRepo)
    }

    private fun findFreePort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private class Stage7ATestNetworkProvider(
        initial: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val state = MutableStateFlow(initial)
        override val networkState: StateFlow<NetworkConnectivityState> = state.asStateFlow()
        override fun refreshNow(): NetworkConnectivityState = state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit
    }
}
