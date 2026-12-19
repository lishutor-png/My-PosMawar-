package com.example

import android.content.Context
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ClientUserAuthRepository
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRbacEngine
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.RemoteCallOutcome
import com.example.core.auth.UserAuthAccountManager
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.hostserver.LocalNetworkStateProvider
import com.example.core.hostserver.NetworkConnectivityState
import com.example.core.model.ParticipantCategory
import com.example.core.pairing.ClientPairingRepository
import com.example.core.pairing.ClientPairingStepOutcome
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.HostPairingVaultStore
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.core.session.CreateSessionRequest
import com.example.core.session.PosyanduSessionManager
import com.example.core.sync.ClientChangeApplier
import com.example.core.sync.ClientConnectionState
import com.example.core.sync.DefaultConnectionMonitor
import com.example.core.sync.DefaultInboundSyncResultRepository
import com.example.core.sync.DefaultMutationStatusManager
import com.example.core.sync.DefaultSyncPolicyRegistry
import com.example.core.sync.DefaultSyncQueueRepository
import com.example.core.sync.DefaultSyncResultRepository
import com.example.core.sync.DefaultSyncScheduler
import com.example.core.sync.DefaultSyncStatusRepository
import com.example.core.sync.HostChangeJournalRecorder
import com.example.core.sync.HostInboundSyncService
import com.example.core.sync.HostOutboundMutationService
import com.example.core.sync.InboundChangesHostOutcome
import com.example.core.sync.InboundChangesResponse
import com.example.core.sync.InboundSnapshotHostOutcome
import com.example.core.sync.InboundSyncChangeItem
import com.example.core.sync.InboundSyncProtocolConstants
import com.example.core.sync.InboundSyncService
import com.example.core.sync.MutationBatchBuilder
import com.example.core.sync.MutationPayloadProtector
import com.example.core.sync.MutationResponseHandler
import com.example.core.sync.OutboundSyncService
import com.example.core.sync.PinnedHttpsHostConnectivityChecker
import com.example.core.sync.PinnedHttpsInboundSyncRepository
import com.example.core.sync.PinnedHttpsMutationUploadRepository
import com.example.core.sync.RoomMutationStore
import com.example.core.sync.SyncEnqueueOutcome
import com.example.core.sync.SyncEnqueueRequest
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientInboundSyncStateEntity
import com.example.data.local.common.DatabaseConstants
import com.example.data.repository.BackupRestoreRepository
import com.example.data.repository.ParticipantRepository
import com.example.ui.screens.SyncStatusScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.SyncStatusViewModel
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class PosMawarStage8CInboundSyncTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var identityStore: HostIdentityStore
    private lateinit var tlsFile: File
    private lateinit var hostVaultFile: File
    private lateinit var sharedHostTlsMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var sharedHostVaultMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var currentTimeMs: AtomicLong
    private lateinit var networkProvider: MutableTestNetworkProvider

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

        hostDbName = "test_stage8c_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage8c_tls_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        hostVaultFile = File(context.noBackupFilesDir, "stage8c_hv_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage8c_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage8c_hv_${UUID.randomUUID()}")
        currentTimeMs = AtomicLong(1_800_000_000_000L)

        networkProvider = MutableTestNetworkProvider(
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
        tempFilesToClean.forEach { runCatching { it.delete() } }
        tempFilesToClean.clear()
    }

    // -----------------------------------------------------------------------------------------
    // 1. INITIAL SNAPSHOT PAGINATION & CURSOR INITIALIZATION
    // -----------------------------------------------------------------------------------------

    @Test
    fun `01 initial sync mengunduh snapshot terpaginasi dengan watermark konsisten tanpa membocorkan field sensitif`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient(snapshotPageLimit = 2, deltaPageLimit = 2)
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val sessionMgr = PosyanduSessionManager(dbManager, env.userAuthManager, clock = { currentTimeMs.get() })

        val fam = partRepo.createFamily(
            headOfFamilyName = "Bapak Santoso",
            address = "Jl. Melati No. 5",
            familyCardNumber = "3374010101017777",
            rt = "02",
            rw = "RW 04",
            village = "Kelurahan Manyaran",
            notes = "Keluarga aktif",
            actorUserId = env.ketuaUserId,
        )
        val p1 = partRepo.registerParticipant(
            fullName = "Adik Raka",
            gender = "L",
            birthDate = "2023-08-12",
            category = ParticipantCategory.BALITA,
            address = "Jl. Melati No. 5",
            familyId = fam.familyId,
            nik = "3374011208230001",
            primaryPhone = "081299990001",
            guardianName = "Ibu Rina",
            guardianRelationship = "IBU",
            issueQrCode = true,
            actorUserId = env.ketuaUserId,
        )
        val p2 = partRepo.registerParticipant(
            fullName = "Ibu Dewi",
            gender = "P",
            birthDate = "1995-03-20",
            category = ParticipantCategory.IBU_HAMIL,
            address = "Jl. Melati No. 5",
            familyId = fam.familyId,
            nik = "3374016003950002",
            issueQrCode = true,
            actorUserId = env.ketuaUserId,
        )
        val ses = sessionMgr.createSession(
            actorSessionToken = env.ketuaSessionToken,
            request = CreateSessionRequest(
                title = "Posyandu Awal Bulan",
                sessionDate = "2026-12-16",
                locationName = "Balai RW 04",
            ),
        )

        val summary = env.inboundSyncService.syncInbound("INITIAL_TEST")
        assertEquals("INITIAL_SNAPSHOT", summary.mode)
        assertNull(summary.haltedDueToConnectionState)
        assertTrue(summary.appliedCount >= 4)
        assertTrue(summary.newCursor > 0L)

        val dao = env.clientDb.clientLocalDao()
        val state = dao.getInboundSyncState(InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY)!!
        assertEquals(DatabaseConstants.InboundSyncStatus.UP_TO_DATE, state.inboundStatus)
        assertEquals(summary.newCursor, state.lastCursor)
        assertEquals(summary.newCursor, state.lastSnapshotWatermark)
        assertFalse(state.fullResyncRequired)

        val cachedFam = dao.getCachedFamilyById(fam.familyId)!!
        assertEquals("Bapak Santoso", cachedFam.headOfFamilyName)
        assertEquals("02", cachedFam.rt)

        val cachedP1 = dao.getCachedParticipantById(p1.participantId)!!
        assertEquals("Adik Raka", cachedP1.fullName)
        assertEquals("081299990001", cachedP1.primaryContact)
        assertNotNull(cachedP1.qrToken)

        assertNotNull(dao.getCachedParticipantById(p2.participantId))
        val cachedSes = dao.getCachedSessionById(ses.session.sessionId)!!
        assertEquals("Posyandu Awal Bulan", cachedSes.title)
        assertEquals("Balai RW 04", cachedSes.locationName)

        // Pastikan payload snapshot dari Host juga bebas NIK, no KK, PIN, dan token
        val snapDirect = env.serverManager.inboundSyncService.fetchSnapshot(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            offset = 0,
            limit = 50,
        ) as InboundSnapshotHostOutcome.Success
        val snapDump = snapDirect.response.items.joinToString("\n") { it.payload.toString() }
        assertFalse("NIK tidak boleh bocor ke snapshot Client", snapDump.contains("3374011208230001"))
        assertFalse("NIK tidak boleh bocor ke snapshot Client", snapDump.contains("3374016003950002"))
        assertFalse("Nomor KK tidak boleh bocor ke snapshot Client", snapDump.contains("3374010101017777"))
        assertFalse(snapDump.contains("pinHash"))
    }

    // -----------------------------------------------------------------------------------------
    // 2. END-TO-END TWO-WAY SYNC + INCREMENTAL DELTA (INSERT/UPDATE/ARCHIVE/RESTORE/STATUS/TOMBSTONE)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `02 delta incremental menyinkronkan INSERT UPDATE kontak QR ARCHIVE RESTORE STATUS_CHANGE dan TOMBSTONE`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val sessionMgr = PosyanduSessionManager(dbManager, env.userAuthManager, clock = { currentTimeMs.get() })

        // Initial sync saat kosong -> cursor 0
        val initSummary = env.inboundSyncService.syncInbound("INIT_EMPTY")
        assertEquals(0L, initSummary.newCursor)

        // Mutasi bertahap di Host
        val fam = partRepo.createFamily(
            headOfFamilyName = "Bapak Hendra",
            address = "Jl. Kenanga 10",
            actorUserId = env.ketuaUserId,
        )
        partRepo.updateFamily(
            familyId = fam.familyId,
            headOfFamilyName = "Bapak Hendra Wijaya",
            address = "Jl. Kenanga 12",
            notes = "Sudah pindah blok",
            actorUserId = env.ketuaUserId,
        )
        val p = partRepo.registerParticipant(
            fullName = "Nadia Putri",
            gender = "P",
            birthDate = "2024-01-10",
            category = ParticipantCategory.BAYI,
            address = "Jl. Kenanga 12",
            familyId = fam.familyId,
            primaryPhone = "081200001111",
            actorUserId = env.ketuaUserId,
        )
        partRepo.upsertPrimaryContact(
            participantId = p.participantId,
            newContactValue = "081200009999",
            actorUserId = env.ketuaUserId,
        )
        val newQr = partRepo.issueOrReplaceParticipantQr(
            participantId = p.participantId,
            actorUserId = env.ketuaUserId,
        )
        val ses = sessionMgr.createSession(
            actorSessionToken = env.ketuaSessionToken,
            request = CreateSessionRequest(
                title = "Posyandu Kenanga",
                sessionDate = "2026-12-17",
            ),
        )
        sessionMgr.openSession(env.ketuaSessionToken, ses.session.sessionId)

        // Karena cursor masih 0, syncInbound pertama menjalankan snapshot; tambahkan delta setelahnya
        val firstPull = env.inboundSyncService.syncInbound("PULL_1")
        assertTrue(firstPull.newCursor > 0L)

        // Sekarang lakukan ARCHIVE -> RESTORE dan perubahan profil (delta tail)
        partRepo.softDeleteParticipant(p.participantId, actorUserId = env.ketuaUserId, reason = "Uji arsip")
        val afterArchivePull = env.inboundSyncService.syncInbound("PULL_ARCHIVE")
        assertEquals("DELTA", afterArchivePull.mode)
        val cachedArchived = env.clientDb.clientLocalDao().getCachedParticipantById(p.participantId)!!
        assertTrue(cachedArchived.isDeleted)
        assertEquals(DatabaseConstants.ParticipantStatus.ARSIP, cachedArchived.status)
        assertNull("QR pada peserta terarsip wajib dibersihkan di Client", cachedArchived.qrToken)

        partRepo.restoreParticipant(p.participantId, actorUserId = env.ketuaUserId)
        sessionMgr.closeSession(env.ketuaSessionToken, ses.session.sessionId, closingNote = "Selesai lancar")

        // Uji Tombstone eksplisit pada jurnal sesi lain
        val sesDraft = sessionMgr.createSession(
            actorSessionToken = env.ketuaSessionToken,
            request = CreateSessionRequest(title = "Sesi Batal", sessionDate = "2026-12-18"),
        )
        val afterPull2 = env.inboundSyncService.syncInbound("PULL_RESTORE_AND_CLOSE")
        assertEquals("DELTA", afterPull2.mode)

        val restoredPart = env.clientDb.clientLocalDao().getCachedParticipantById(p.participantId)!!
        assertFalse(restoredPart.isDeleted)
        assertEquals(DatabaseConstants.ParticipantStatus.AKTIF, restoredPart.status)
        assertEquals("081200009999", restoredPart.primaryContact)
        assertEquals(newQr.qrToken, restoredPart.qrToken)

        val closedSes = env.clientDb.clientLocalDao().getCachedSessionById(ses.session.sessionId)!!
        assertEquals(DatabaseConstants.SessionStatus.CLOSED, closedSes.status)

        // Kirim Tombstone eksplisit dari Host untuk sesDraft
        HostChangeJournalRecorder.recordSessionChange(
            db = dbManager.hostDatabase,
            session = sesDraft.session.copy(isDeleted = true, version = sesDraft.session.version + 1L),
            operation = DatabaseConstants.InboundChangeOperation.TOMBSTONE,
            actorUserId = env.ketuaUserId,
            originDeviceId = null,
            changedAt = currentTimeMs.incrementAndGet(),
        )
        val tombPull = env.inboundSyncService.syncInbound("PULL_TOMBSTONE")
        assertTrue(tombPull.tombstoneCount >= 1)
        assertTrue(env.clientDb.clientLocalDao().getCachedSessionById(sesDraft.session.sessionId)!!.isDeleted)

        // Uji Two-Way Sync (Outbound participant draft -> Host update + Journal -> Inbound ke Client kedua)
        val qDraft = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = p.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = restoredPart.version,
                payloadJson = """{"address":"Jl. Kenanga Blok C7","registrationNote":"Update dari Client 1"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        val outboundRes = env.outboundSyncService.uploadPendingMutations("TWO_WAY_OUT")
        assertEquals(1, outboundRes.acceptedCount)

        val inboundAfterOutbound = env.inboundSyncService.syncInbound("TWO_WAY_IN")
        assertTrue(inboundAfterOutbound.appliedCount >= 1)
        val syncedPart = env.clientDb.clientLocalDao().getCachedParticipantById(p.participantId)!!
        assertEquals("Jl. Kenanga Blok C7", syncedPart.address)
        assertEquals("Update dari Client 1", syncedPart.registrationNote)
    }

    // -----------------------------------------------------------------------------------------
    // 3. IDEMPOTENCY REPLAY & STALE LOWER-VERSION SKIPPING
    // -----------------------------------------------------------------------------------------

    @Test
    fun `03 replay delta idempoten dan item berversi lebih usang dari cache lokal dilewati aman`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })

        val fam = partRepo.createFamily("Bapak Joko", "Jl. Anggrek 1", actorUserId = env.ketuaUserId)
        partRepo.updateFamily(fam.familyId, "Bapak Joko v2", "Jl. Anggrek 2", actorUserId = env.ketuaUserId)
        val p = partRepo.registerParticipant(
            fullName = "Budi Santoso",
            gender = "L",
            birthDate = "2023-01-01",
            category = ParticipantCategory.BALITA,
            address = "Jl. Anggrek 2",
            familyId = fam.familyId,
            actorUserId = env.ketuaUserId,
        )
        partRepo.updateParticipantProfile(p.participantId, newFullName = "Budi Santoso v2", actorUserId = env.ketuaUserId)
        partRepo.updateParticipantProfile(p.participantId, newFullName = "Budi Santoso v3", actorUserId = env.ketuaUserId)

        val initSummary = env.inboundSyncService.syncInbound("INIT_IDEMP")
        assertEquals("Budi Santoso v3", env.clientDb.clientLocalDao().getCachedParticipantById(p.participantId)!!.fullName)
        assertEquals(3L, env.clientDb.clientLocalDao().getCachedParticipantById(p.participantId)!!.version)

        // Simulasikan replay batch berversi lebih rendah (v1) dan sequence yang sudah pernah diterapkan
        val staleResp = InboundChangesResponse(
            currentCursor = initSummary.newCursor,
            nextCursor = initSummary.newCursor + 1L,
            hasMore = false,
            requiresFullResync = false,
            serverTimestamp = currentTimeMs.get(),
            changes = listOf(
                InboundSyncChangeItem(
                    changeId = "chg_stale_1",
                    sequence = 1L, // sequence lebih kecil dari lastChangeSequence
                    entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                    entityId = p.participantId,
                    operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                    entityVersion = 1L,
                    changedAt = currentTimeMs.get(),
                    tombstone = false,
                    payload = JSONObject("""{"participantId":"${p.participantId}","fullName":"Nama Usang V1","birthDate":"2023-01-01","primaryCategory":"BALITA","address":"Lama"}"""),
                ),
                InboundSyncChangeItem(
                    changeId = "chg_stale_higher_seq_lower_ver",
                    sequence = initSummary.newCursor + 1L,
                    entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                    entityId = p.participantId,
                    operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                    entityVersion = 2L, // masih < v3 di cache Client
                    changedAt = currentTimeMs.get(),
                    tombstone = false,
                    payload = JSONObject("""{"participantId":"${p.participantId}","fullName":"Nama Usang V2","birthDate":"2023-01-01","primaryCategory":"BALITA","address":"Lama"}"""),
                ),
            ),
        )
        val applyRes = env.changeApplier.applyDeltaBatch(
            syncScopeKey = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY,
            response = staleResp,
            clientDeviceId = env.clientDeviceId,
            actorUserId = env.ketuaUserId,
        )
        assertEquals(0, applyRes.appliedCount)
        assertEquals(2, applyRes.skippedCount)
        val currentCached = env.clientDb.clientLocalDao().getCachedParticipantById(p.participantId)!!
        assertEquals("Budi Santoso v3", currentCached.fullName)
        assertEquals(3L, currentCached.version)
    }

    // -----------------------------------------------------------------------------------------
    // 4. TRANSACTIONAL ROLLBACK ON MID-BATCH FAILURE
    // -----------------------------------------------------------------------------------------

    @Test
    fun `04 kegagalan di tengah batch inbound melakukan rollback penuh sehingga cursor dan cache tidak setengah berubah`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })

        val fam1 = partRepo.createFamily("Keluarga Stabil", "Jl. Stabil 1", actorUserId = env.ketuaUserId)
        val snapInit = env.inboundSyncService.syncInbound("INIT_BEFORE_FAIL")
        val cursorBefore = snapInit.newCursor

        // Tambah data baru di Host agar ada delta menunggu
        val fam2 = partRepo.createFamily("Keluarga Harus Rollback", "Jl. Gagal 99", actorUserId = env.ketuaUserId)
        val part2 = partRepo.registerParticipant(
            fullName = "Peserta Harus Rollback",
            gender = "P",
            birthDate = "2024-02-02",
            category = ParticipantCategory.BAYI,
            address = "Jl. Gagal 99",
            familyId = fam2.familyId,
            actorUserId = env.ketuaUserId,
        )

        env.changeApplier.beforeCommitHookForTesting = {
            throw IllegalStateException("Simulasi kegagalan disk di tengah applyDeltaBatch")
        }

        val failedRun = runCatching { env.inboundSyncService.syncInbound("MID_FAIL") }
        assertTrue(failedRun.isFailure)

        // Pastikan cursor TIDAK maju dan entitas setengah jadi tidak tersimpan
        val stateAfterFail = env.clientDb.clientLocalDao().getInboundSyncState(InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY)!!
        assertEquals(cursorBefore, stateAfterFail.lastCursor)
        assertNull(env.clientDb.clientLocalDao().getCachedFamilyById(fam2.familyId))
        assertNull(env.clientDb.clientLocalDao().getCachedParticipantById(part2.participantId))
        assertNotNull(env.clientDb.clientLocalDao().getCachedFamilyById(fam1.familyId))

        // Matikan hook & tarik ulang -> berhasil penuh
        env.changeApplier.beforeCommitHookForTesting = null
        val recovered = env.inboundSyncService.syncInbound("RECOVER_AFTER_FAIL")
        assertTrue(recovered.appliedCount >= 2)
        assertTrue(recovered.newCursor > cursorBefore)
        assertNotNull(env.clientDb.clientLocalDao().getCachedFamilyById(fam2.familyId))
        assertNotNull(env.clientDb.clientLocalDao().getCachedParticipantById(part2.participantId))
    }

    // -----------------------------------------------------------------------------------------
    // 5. PENDING MUTATION PROTECTION (DELTA & FULL RESYNC)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `05 mutasi tertunda PENDING dan CONFLICT dilindungi dari penimpaan atau penghapusan saat delta maupun full resync`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })

        val fam = partRepo.createFamily("Keluarga Pending", "Jl. Lama 1", actorUserId = env.ketuaUserId)
        val pPending = partRepo.registerParticipant(
            fullName = "Peserta Pending Lokal",
            gender = "L",
            birthDate = "2023-04-04",
            category = ParticipantCategory.BALITA,
            address = "Jl. Alamat Lokal Awal",
            familyId = fam.familyId,
            actorUserId = env.ketuaUserId,
        )
        val pConflict = partRepo.registerParticipant(
            fullName = "Peserta Konflik Lokal",
            gender = "P",
            birthDate = "2023-05-05",
            category = ParticipantCategory.BALITA,
            address = "Jl. Konflik Awal",
            familyId = fam.familyId,
            actorUserId = env.ketuaUserId,
        )
        val pNormal = partRepo.registerParticipant(
            fullName = "Peserta Normal",
            gender = "L",
            birthDate = "2023-06-06",
            category = ParticipantCategory.BALITA,
            address = "Jl. Normal Awal",
            familyId = fam.familyId,
            actorUserId = env.ketuaUserId,
        )

        env.inboundSyncService.syncInbound("INIT_PROTECT")

        // Enqueue 1 mutasi PENDING pada pPending dan 1 mutasi CONFLICT pada pConflict
        val mutPending = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = pPending.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Alamat Draft Offline PENDING"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        val mutConflict = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = pConflict.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Alamat Draft CONFLICT"}""",
            ),
        ) as SyncEnqueueOutcome.Queued
        env.statusManager.markSyncing(mutConflict.mutationId)
        env.statusManager.markConflict(mutConflict.mutationId, "VERSION_CONFLICT", "Bentrok versi sebelum resync")

        // Host mengubah ketiganya secara bersamaan (termasuk mengarsipkan pPending!)
        partRepo.softDeleteParticipant(pPending.participantId, actorUserId = env.ketuaUserId, reason = "Arsip di Host")
        partRepo.updateParticipantProfile(pConflict.participantId, newAddress = "Jl. Host Terbaru", actorUserId = env.ketuaUserId)
        partRepo.updateParticipantProfile(pNormal.participantId, newAddress = "Jl. Normal Baru Dari Host", actorUserId = env.ketuaUserId)

        // A. Delta sync: pPending & pConflict DITANGGUHKAN, pNormal DITERAPKAN
        val deltaSummary = env.inboundSyncService.syncInbound("PROTECT_DELTA")
        assertEquals(2, deltaSummary.deferredConflictCount)
        assertEquals(1, deltaSummary.appliedCount)

        val dao = env.clientDb.clientLocalDao()
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, env.mutationStore.getById(mutPending.mutationId)!!.status)
        assertEquals(DatabaseConstants.ClientMutationStatus.CONFLICT, env.mutationStore.getById(mutConflict.mutationId)!!.status)

        val cachedPending = dao.getCachedParticipantById(pPending.participantId)!!
        assertFalse("Peserta dengan PENDING lokal tidak boleh ditimpa tombstone Host", cachedPending.isDeleted)
        assertEquals("Jl. Alamat Lokal Awal", cachedPending.address)
        assertTrue(cachedPending.hasPendingConflict)

        val cachedConflict = dao.getCachedParticipantById(pConflict.participantId)!!
        assertEquals("Jl. Konflik Awal", cachedConflict.address)
        assertTrue(cachedConflict.hasPendingConflict)

        assertEquals("Jl. Normal Baru Dari Host", dao.getCachedParticipantById(pNormal.participantId)!!.address)

        // B. Full resync manual: mutasi lokal PENDING & CONFLICT TETAP terlindungi
        val resyncSummary = env.inboundSyncService.triggerFullResync("PROTECT_RESYNC")
        assertEquals("FULL_RESYNC", resyncSummary.mode)
        assertEquals(2, resyncSummary.deferredConflictCount)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, env.mutationStore.getById(mutPending.mutationId)!!.status)
        assertEquals(DatabaseConstants.ClientMutationStatus.CONFLICT, env.mutationStore.getById(mutConflict.mutationId)!!.status)
        assertNotNull(dao.getCachedParticipantById(pPending.participantId))
        assertEquals("Jl. Alamat Lokal Awal", dao.getCachedParticipantById(pPending.participantId)!!.address)

        val logs = dao.getRecentSyncLogs(30)
        assertTrue(logs.any { it.outcome == DatabaseConstants.AuditAction.SYNC_INBOUND_CONFLICT_DEFERRED })
    }

    // -----------------------------------------------------------------------------------------
    // 6. INVALID / AHEAD / EXPIRED CURSOR TRIGGERS AUTOMATIC FULL RESYNC
    // -----------------------------------------------------------------------------------------

    @Test
    fun `06 cursor invalid ahead atau kadaluarsa memicu full resync otomatis tanpa menghilangkan mutasi tertunda`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })

        val fam = partRepo.createFamily("Keluarga Cursor", "Jl. Cursor 1", actorUserId = env.ketuaUserId)
        val p = partRepo.registerParticipant(
            fullName = "Peserta Cursor",
            gender = "P",
            birthDate = "2023-07-07",
            category = ParticipantCategory.BALITA,
            address = "Jl. Cursor 1",
            familyId = fam.familyId,
            actorUserId = env.ketuaUserId,
        )
        partRepo.updateParticipantProfile(p.participantId, newAddress = "Jl. Cursor 2", actorUserId = env.ketuaUserId)
        partRepo.updateParticipantProfile(p.participantId, newAddress = "Jl. Cursor 3", actorUserId = env.ketuaUserId)

        // Direct checks on Host endpoint logic for cursor < 0, cursor > max, cursor compacted
        val negOutcome = env.serverManager.inboundSyncService.fetchChanges(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            cursor = -5L,
        ) as InboundChangesHostOutcome.Success
        assertTrue(negOutcome.response.requiresFullResync)
        assertEquals("INVALID_CURSOR", negOutcome.response.resyncReason)

        val aheadOutcome = env.serverManager.inboundSyncService.fetchChanges(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            cursor = 99999L,
        ) as InboundChangesHostOutcome.Success
        assertTrue(aheadOutcome.response.requiresFullResync)
        assertEquals("CURSOR_AHEAD_OF_HOST", aheadOutcome.response.resyncReason)

        // Pangkas entri jurnal lama di Host agar cursor=1 menjadi kedaluwarsa (CURSOR_EXPIRED)
        val maxSeq = dbManager.hostDatabase.syncSecurityDao().getMaxHostChangeSequence()!!
        dbManager.hostDatabase.syncSecurityDao().pruneJournalUpToSequence(maxSeq - 1L)

        // Simpan state Client seolah cursor masih #1 (tertinggal di bawah minSeq-1)
        env.clientDb.clientLocalDao().saveInboundSyncState(
            ClientInboundSyncStateEntity(
                syncScopeKey = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY,
                lastCursor = 1L,
                lastSnapshotWatermark = 1L,
                inboundStatus = DatabaseConstants.InboundSyncStatus.UP_TO_DATE,
                updatedAt = currentTimeMs.get(),
            ),
        )

        // Simpan 1 mutasi lokal yang harus tetap aman
        val pendingMut = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_keep_resync",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Jangan hilang saat auto full resync"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // syncInbound melihat CURSOR_EXPIRED dari Host dan otomatis melakukan FULL_RESYNC
        val summary = env.inboundSyncService.syncInbound("AUTO_RESYNC")
        assertEquals("FULL_RESYNC", summary.mode)
        assertEquals(maxSeq, summary.newCursor)

        val cachedP = env.clientDb.clientLocalDao().getCachedParticipantById(p.participantId)!!
        assertEquals("Jl. Cursor 3", cachedP.address)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, env.mutationStore.getById(pendingMut.mutationId)!!.status)
    }

    // -----------------------------------------------------------------------------------------
    // 7. LIVE HOST RBAC & LEAST-PRIVILEGE PAYLOAD FILTERING
    // -----------------------------------------------------------------------------------------

    @Test
    fun `07 RBAC live Host membatasi scope entitas dan menyembunyikan riwayat sesi tertutup tanpa izin`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val sessionMgr = PosyanduSessionManager(dbManager, env.userAuthManager, clock = { currentTimeMs.get() })

        val fam = partRepo.createFamily("Keluarga RBAC", "Jl. RBAC 1", actorUserId = env.ketuaUserId)
        val openSes = sessionMgr.createSession(
            actorSessionToken = env.ketuaSessionToken,
            request = CreateSessionRequest(title = "Sesi Aktif RBAC", sessionDate = "2026-12-19"),
        )
        sessionMgr.openSession(env.ketuaSessionToken, openSes.session.sessionId)
        val closedSes = sessionMgr.createSession(
            actorSessionToken = env.ketuaSessionToken,
            request = CreateSessionRequest(title = "Sesi Tertutup Historis", sessionDate = "2026-12-10"),
        )
        // Tutup sesi kedua (sementara buka -> tutup dulu; tutup openSes terlebih dahulu karena maks 1 OPEN)
        sessionMgr.closeSession(env.ketuaSessionToken, openSes.session.sessionId)
        sessionMgr.openSession(env.ketuaSessionToken, closedSes.session.sessionId)
        sessionMgr.closeSession(env.ketuaSessionToken, closedSes.session.sessionId)

        // Buat akun Kader Layanan lalu cabut SESSIONS_VIEW_HISTORY dan FAMILIES_VIEW
        val kader = env.userAuthManager.createUser(
            actorSessionToken = env.ketuaSessionToken,
            username = "kader_rbac_8c",
            fullName = "Kader Uji 8C",
            nickname = "Kader 8C",
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            initialPin = "519482",
        )
        env.userAuthManager.setUserPermissionOverride(
            actorSessionToken = env.ketuaSessionToken,
            targetUserId = kader.user.userId,
            permissionCode = PosMawarPermission.SESSIONS_VIEW_HISTORY.code,
            effect = PosMawarRbacEngine.EFFECT_DENY,
            reason = "Uji sembunyikan riwayat sesi",
        )
        env.userAuthManager.setUserPermissionOverride(
            actorSessionToken = env.ketuaSessionToken,
            targetUserId = kader.user.userId,
            permissionCode = PosMawarPermission.FAMILIES_VIEW.code,
            effect = PosMawarRbacEngine.EFFECT_DENY,
            reason = "Uji tolak akses keluarga",
        )

        val clientAuth = ClientUserAuthRepository(env.credentialStore, env.userSessionStore)
        val kaderSession = (clientAuth.login("kader_rbac_8c", "519482") as RemoteCallOutcome.Success).data

        // Minta scope FAMILY secara eksplisit -> 403 AuthRejected
        val forbiddenFamilyRes = env.serverManager.inboundSyncService.fetchChanges(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = kaderSession.sessionToken,
            cursor = 0L,
            requestedScopes = setOf(DatabaseConstants.InboundSyncEntityType.FAMILY),
        )
        assertTrue(forbiddenFamilyRes is InboundChangesHostOutcome.AuthRejected)
        assertEquals(403, (forbiddenFamilyRes as InboundChangesHostOutcome.AuthRejected).httpStatusCode)

        // Minta snapshot default (tanpa FAMILIES_VIEW & tanpa SESSIONS_VIEW_HISTORY):
        // family dan sesi CLOSED harus disaring oleh Host
        val filteredSnap = env.serverManager.inboundSyncService.fetchSnapshot(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = kaderSession.sessionToken,
            offset = 0,
            limit = 50,
        ) as InboundSnapshotHostOutcome.Success
        val snapIds = filteredSnap.response.items.map { it.entityId }.toSet()
        assertFalse(fam.familyId in snapIds)
        assertFalse(openSes.session.sessionId in snapIds)
        assertFalse(closedSes.session.sessionId in snapIds)

        // Cabut semua izin baca inbound -> 403 FORBIDDEN_PERMISSION
        env.userAuthManager.setUserPermissionOverride(
            actorSessionToken = env.ketuaSessionToken,
            targetUserId = kader.user.userId,
            permissionCode = PosMawarPermission.PARTICIPANTS_VIEW.code,
            effect = PosMawarRbacEngine.EFFECT_DENY,
            reason = "Cabut lihat peserta",
        )
        env.userAuthManager.setUserPermissionOverride(
            actorSessionToken = env.ketuaSessionToken,
            targetUserId = kader.user.userId,
            permissionCode = PosMawarPermission.SESSIONS_VIEW.code,
            effect = PosMawarRbacEngine.EFFECT_DENY,
            reason = "Cabut lihat sesi",
        )
        val deniedSnap = env.serverManager.inboundSyncService.fetchSnapshot(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = kaderSession.sessionToken,
        )
        assertTrue(deniedSnap is InboundSnapshotHostOutcome.AuthRejected)
        assertEquals("FORBIDDEN_PERMISSION", (deniedSnap as InboundSnapshotHostOutcome.AuthRejected).errorCode)
    }

    // -----------------------------------------------------------------------------------------
    // 8. REVOKED DEVICE / EXPIRED SESSION HALTS SYNC WITH AUTH_REQUIRED
    // -----------------------------------------------------------------------------------------

    @Test
    fun `08 token perangkat dicabut atau sesi pengguna habis menghentikan sinkronisasi dengan AUTH_REQUIRED tanpa merusak cursor`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        partRepo.createFamily("Keluarga Auth", "Jl. Auth 1", actorUserId = env.ketuaUserId)

        val initSummary = env.inboundSyncService.syncInbound("INIT_AUTH")
        val cursorBefore = initSummary.newCursor
        assertTrue(cursorBefore > 0L)

        // A. Sesi kadaluarsa
        val originalSession = env.userSessionStore.load()!!
        env.userSessionStore.save(originalSession.copy(expiresAtEpochMs = currentTimeMs.get() - 5_000L))
        val expiredHalted = env.inboundSyncService.syncInbound("EXPIRED_SESSION")
        assertEquals(ClientConnectionState.AUTH_REQUIRED, expiredHalted.haltedDueToConnectionState)
        assertEquals(cursorBefore, env.clientDb.clientLocalDao().getInboundSyncState(InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY)!!.lastCursor)

        // B. Pulihkan sesi tetapi cabut perangkat Client di Host
        env.userSessionStore.save(originalSession)
        env.pairingManager.revokeDeviceAccess(env.clientDeviceId)
        val revokedHalted = env.inboundSyncService.syncInbound("REVOKED_DEVICE")
        assertEquals(ClientConnectionState.AUTH_REQUIRED, revokedHalted.haltedDueToConnectionState)
        assertEquals(cursorBefore, env.clientDb.clientLocalDao().getInboundSyncState(InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY)!!.lastCursor)
    }

    // -----------------------------------------------------------------------------------------
    // 9. TLS PIN MISMATCH & NO HTTP PLAINTEXT FALLBACK
    // -----------------------------------------------------------------------------------------

    @Test
    fun `09 mismatch pin sertifikat TLS menghentikan inbound sync dengan CERTIFICATE_ERROR dan menolak HTTP plaintext`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        partRepo.createFamily("Keluarga TLS", "Jl. TLS 1", actorUserId = env.ketuaUserId)

        val initSummary = env.inboundSyncService.syncInbound("INIT_TLS")
        val cursorBefore = initSummary.newCursor

        // Rotasi sertifikat Host sehingga pin Client tidak lagi cocok
        env.serverManager.stop(explicitUserAction = false)
        tlsFile.delete()
        val newPort = findPort()
        val rotatedHost = buildHostStack(tlsFile, hostVaultFile)
        assertTrue(rotatedHost.serverManager.start(newPort) is HostServerStartResult.Started)
        env.credentialStore.save(env.credentialStore.load()!!.copy(hostPort = newPort))

        val certHalted = env.inboundSyncService.syncInbound("CERT_MISMATCH")
        assertEquals(ClientConnectionState.CERTIFICATE_ERROR, certHalted.haltedDueToConnectionState)
        assertEquals(
            DatabaseConstants.InboundSyncStatus.CERTIFICATE_ERROR,
            env.clientDb.clientLocalDao().getInboundSyncState(InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY)!!.inboundStatus,
        )
        assertEquals(cursorBefore, env.clientDb.clientLocalDao().getInboundSyncState(InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY)!!.lastCursor)

        // Pastikan PinnedHttpsClientFactory & Ktor HTTP menolak fallback HTTP plaintext
        val plaintextRejected = runCatching {
            val client = PinnedHttpsClientFactory.buildPinnedClient(env.credentialStore.load()!!.pinnedCertFingerprintSha256)
            PinnedHttpsClientFactory.executeGet(
                client = client,
                url = "http://127.0.0.1:$newPort/api/v1/sync/changes?cursor=0",
                headers = emptyMap(),
            )
        }.isFailure
        assertTrue(plaintextRejected)

        val cioHttp = HttpClient(CIO)
        try {
            val rawHttpFailed = runCatching {
                cioHttp.get("http://127.0.0.1:$newPort/api/v1/sync/snapshot?offset=0")
            }.isFailure
            assertTrue(rawHttpFailed)
        } finally {
            cioHttp.close()
        }
    }

    // -----------------------------------------------------------------------------------------
    // 10. CONCURRENCY MUTEX & BACKOFF + JITTER SCHEDULING
    // -----------------------------------------------------------------------------------------

    @Test
    fun `10 sinkronisasi inbound konkuren diserialisasi aman dan kegagalan sementara menjadwalkan backoff plus jitter`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        (1..5).forEach { idx ->
            partRepo.createFamily("Keluarga Konkuren $idx", "Jl. Konkuren $idx", actorUserId = env.ketuaUserId)
        }

        // Luncurkan 4 pemanggilan syncInbound bersamaan -> single-flight Mutex menjaga konsistensi
        val results = (1..4).map { idx ->
            async { env.inboundSyncService.syncInbound("CONCURRENT_$idx") }
        }.awaitAll()

        assertTrue(results.all { it.haltedDueToConnectionState == null })
        assertEquals(5, env.clientDb.clientLocalDao().getAllCachedFamilies().size)

        // Simulasikan gangguan jaringan offline -> memicu status OFFLINE + jadwal nextRetryAt dengan backoff + jitter
        networkProvider.setState(
            NetworkConnectivityState(
                wifiConnected = false,
                hotspotActive = false,
                localIpAddress = null,
                availableLocalIpv4s = emptyList(),
                activeInterfaceName = null,
            ),
        )
        val offlineSummary = env.inboundSyncService.syncInbound("OFFLINE_BACKOFF")
        assertEquals(ClientConnectionState.OFFLINE, offlineSummary.haltedDueToConnectionState)

        val stateAfterOffline = env.clientDb.clientLocalDao().getInboundSyncState(InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY)!!
        assertEquals(1, stateAfterOffline.consecutiveFailures)
        assertNotNull(stateAfterOffline.nextRetryAtEpochMs)
        assertTrue(stateAfterOffline.nextRetryAtEpochMs!! > currentTimeMs.get())

        val d0 = env.inboundSyncService.computeBackoffDelayMs(0, jitterSample = 0.0)
        val d0MaxJitter = env.inboundSyncService.computeBackoffDelayMs(0, jitterSample = 1.0)
        val d1 = env.inboundSyncService.computeBackoffDelayMs(1, jitterSample = 0.0)
        assertTrue(d0MaxJitter >= d0)
        assertTrue(d1 >= d0)

        // Saat respectBackoff=true sebelum jendela retry berakhir, panggilan dilewati
        val skippedBackoff = env.inboundSyncService.syncInbound("RETRY_TOO_SOON", respectBackoff = true)
        assertNotNull(skippedBackoff.haltedDueToConnectionState)
    }

    // -----------------------------------------------------------------------------------------
    // 11. BACKUP & RESTORE .POSMAWAR v13 (37 TABEL INCLUDING HOST_CHANGE_JOURNAL)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `11 backup dan restore posmawar mendukung Host v13 dengan 37 tabel termasuk host_change_journal`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = partRepo.createFamily("Keluarga Backup 8C", "Jl. Arsip 8C", actorUserId = env.ketuaUserId)
        partRepo.registerParticipant(
            fullName = "Peserta Backup 8C",
            gender = "L",
            birthDate = "2024-03-15",
            category = ParticipantCategory.BAYI,
            address = "Jl. Arsip 8C",
            familyId = fam.familyId,
            actorUserId = env.ketuaUserId,
        )

        val originalMaxSeq = dbManager.hostDatabase.syncSecurityDao().getMaxHostChangeSequence() ?: 0L
        assertTrue(originalMaxSeq >= 2L)

        val backupRepo = BackupRestoreRepository(dbManager, clock = { currentTimeMs.get() })
        val pwd = "SandiBackupStage8C!".toCharArray()
        val created = backupRepo.createBackupPackage(pwd, env.ketuaUserId, identityStore.getOrCreateHostId())
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, created.metadata.schemaVersion)
        assertEquals(BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, created.metadata.tableCount)

        val restoreDbName = "test_stage8c_restore_${UUID.randomUUID()}.db"
        val targetManager = PosMawarDatabaseManager.createIsolatedForTest(context, restoreDbName)
        try {
            val targetRepo = BackupRestoreRepository(targetManager, clock = { currentTimeMs.get() })
            val verification = targetRepo.verifyBackupPackage("stage8c_v14.posmawar", created.bytes, pwd)
            assertTrue("Backup v14 wajib valid untuk restore", verification.isReadyForRestore)
            val restored = targetRepo.executeRestore("stage8c_v14.posmawar", created.bytes, pwd, verification, explicitConfirmed = true)
            assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, restored.restoredSchemaVersion)
            assertEquals(BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, restored.tableCount)

            val restoredMaxSeq = targetManager.hostDatabase.syncSecurityDao().getMaxHostChangeSequence() ?: 0L
            assertEquals(originalMaxSeq, restoredMaxSeq)
            val restoredJournal = targetManager.hostDatabase.syncSecurityDao().getHostChangesAfterCursor(0L, 50)
            assertTrue(restoredJournal.any { it.entityId == fam.familyId })
        } finally {
            runCatching { targetManager.closeHostDatabase() }
            runCatching { targetManager.clientDatabase.close() }
            runCatching { context.deleteDatabase(restoreDbName) }
        }
    }

    // -----------------------------------------------------------------------------------------
    // 12. COMPOSE UI TEST (STAGE 8C INBOUND CARD, PULL BUTTON, FULL RESYNC BUTTON)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `12 UI SyncStatusScreen menampilkan kartu inbound cursor tombol Tarik Perubahan dan Resync Penuh`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = partRepo.createFamily("Keluarga UI 8C", "Jl. UI 8C", actorUserId = env.ketuaUserId)
        val p = partRepo.registerParticipant(
            fullName = "Peserta UI 8C",
            gender = "P",
            birthDate = "2024-06-01",
            category = ParticipantCategory.BAYI,
            address = "Jl. UI 8C",
            familyId = fam.familyId,
            actorUserId = env.ketuaUserId,
        )

        val viewModel = SyncStatusViewModel(
            connectionMonitor = env.connectionMonitor,
            syncQueueRepository = env.queueRepository,
            syncStatusRepository = DefaultSyncStatusRepository(
                connectionMonitor = env.connectionMonitor,
                mutationStore = env.mutationStore,
                clientDatabase = env.clientDb,
                policyRegistry = DefaultSyncPolicyRegistry(),
                userSessionStore = env.userSessionStore,
            ),
            syncScheduler = DefaultSyncScheduler(
                connectionMonitor = env.connectionMonitor,
                mutationStore = env.mutationStore,
                statusManager = env.statusManager,
                payloadProtector = env.payloadProtector,
                credentialStore = env.credentialStore,
                userSessionStore = env.userSessionStore,
                outboundSyncService = env.outboundSyncService,
            ),
            credentialStore = env.credentialStore,
            userSessionStore = env.userSessionStore,
            outboundSyncService = env.outboundSyncService,
            syncResultRepository = env.resultRepository,
            inboundSyncService = env.inboundSyncService,
            inboundSyncResultRepository = env.inboundResultRepository,
        )

        composeRule.setContent {
            PosMawarTheme {
                SyncStatusScreen(
                    viewModel = viewModel,
                    onOpenPendingMutations = {},
                    onOpenClientPairing = {},
                    onOpenUserLogin = {},
                    onBack = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasTestTag("sync_status_inbound_card"))
        composeRule.onNodeWithTag("sync_status_inbound_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sync_status_inbound_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_status_inbound_cursor_text").assertIsDisplayed()

        // Klik tombol Tarik Perubahan -> menarik data initial snapshot dan menampilkan hasil inbound card
        composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasTestTag("sync_status_inbound_pull_button"))
        composeRule.onNodeWithTag("sync_status_inbound_pull_button").performScrollTo().assertHasClickAction().performClick()

        composeRule.waitUntil(8_000L) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            env.inboundResultRepository.lastInboundSummary.value != null
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasTestTag("sync_status_last_inbound_card"))
        composeRule.onNodeWithTag("sync_status_last_inbound_card").performScrollTo().assertIsDisplayed()
        assertNotNull(env.clientDb.clientLocalDao().getCachedParticipantById(p.participantId))

        // Klik tombol Resync Penuh -> berjalan mulus dan memperbarui ringkasan
        composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasTestTag("sync_status_full_resync_button"))
        composeRule.onNodeWithTag("sync_status_full_resync_button").performScrollTo().assertHasClickAction().performClick()

        composeRule.waitUntil(8_000L) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            env.inboundResultRepository.lastInboundSummary.value?.mode == "FULL_RESYNC"
        }
        assertEquals("FULL_RESYNC", env.inboundResultRepository.lastInboundSummary.value?.mode)
    }

    // -----------------------------------------------------------------------------------------
    // HELPERS
    // -----------------------------------------------------------------------------------------

    private data class Stage8CTestEnv(
        val serverManager: LocalHostServerManager,
        val pairingManager: HostPairingManager,
        val userAuthManager: UserAuthAccountManager,
        val clientDb: PosMawarClientDatabase,
        val clientDbName: String,
        val credentialStore: ClientSecureCredentialStore,
        val userSessionStore: ClientUserSessionStore,
        val payloadProtector: MutationPayloadProtector,
        val mutationStore: RoomMutationStore,
        val statusManager: DefaultMutationStatusManager,
        val connectionMonitor: DefaultConnectionMonitor,
        val queueRepository: DefaultSyncQueueRepository,
        val resultRepository: DefaultSyncResultRepository,
        val outboundSyncService: OutboundSyncService,
        val changeApplier: ClientChangeApplier,
        val inboundResultRepository: DefaultInboundSyncResultRepository,
        val inboundSyncService: InboundSyncService,
        val clientDeviceId: String,
        val ketuaUserId: String,
        val ketuaSessionToken: String,
        val port: Int,
    )

    private data class HostStack(
        val serverManager: LocalHostServerManager,
        val pairingManager: HostPairingManager,
        val userAuthManager: UserAuthAccountManager,
    )

    private fun buildHostStack(
        tlsStorageFile: File = tlsFile,
        vaultStorageFile: File = hostVaultFile,
    ): HostStack {
        val certMgr = HostCertificateManager(
            storageFile = tlsStorageFile,
            masterKeyProvider = sharedHostTlsMasterKey,
            clock = { currentTimeMs.get() },
        )
        val vaultStore = HostPairingVaultStore(
            storageFile = vaultStorageFile,
            masterKeyProvider = sharedHostVaultMasterKey,
        )
        val pairingMgr = HostPairingManager(
            databaseController = dbManager,
            identityStore = identityStore,
            certificateManager = certMgr,
            vaultStore = vaultStore,
            clock = { currentTimeMs.get() },
        )
        val userAuthMgr = UserAuthAccountManager(
            databaseController = dbManager,
            hostDeviceIdProvider = { identityStore.getOrCreateHostId() },
            clock = { currentTimeMs.get() },
        )
        val outboundSvc = HostOutboundMutationService(
            databaseController = dbManager,
            pairingManager = pairingMgr,
            userAuthManager = userAuthMgr,
            clock = { currentTimeMs.get() },
        )
        val inboundSvc = HostInboundSyncService(
            databaseController = dbManager,
            pairingManager = pairingMgr,
            userAuthManager = userAuthMgr,
            clock = { currentTimeMs.get() },
        )
        val serverMgr = LocalHostServerManager(
            databaseController = dbManager,
            identityStore = identityStore,
            networkStateProvider = networkProvider,
            certificateManager = certMgr,
            pairingManager = pairingMgr,
            authValidator = pairingMgr,
            userAuthManager = userAuthMgr,
            outboundMutationService = outboundSvc,
            inboundSyncService = inboundSvc,
            bindHostOverride = "127.0.0.1",
        ).also { serversToClean += it }

        return HostStack(serverMgr, pairingMgr, userAuthMgr)
    }

    private suspend fun bootstrapPairedAndLoggedInClient(
        deltaPageLimit: Int = InboundSyncProtocolConstants.DEFAULT_DELTA_LIMIT,
        snapshotPageLimit: Int = InboundSyncProtocolConstants.DEFAULT_SNAPSHOT_LIMIT,
    ): Stage8CTestEnv {
        val hostStack = buildHostStack()
        val port = findPort()
        assertTrue(hostStack.serverManager.start(port) is HostServerStartResult.Started)

        val ketua = hostStack.userAuthManager.bootstrapInitialKetua(
            username = "ketua_stage8c",
            fullName = "Ibu Ketua Stage 8C",
            pin = "739152",
            nickname = "Bu Ketua",
        )

        val clientDbName = "test_stage8c_client_${UUID.randomUUID()}.db"
        val clientDb = PosMawarClientDatabase.build(context, clientDbName)
        clientDbsToClean += clientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage8c_cli_cred_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val sessFile = File(context.noBackupFilesDir, "stage8c_cli_sess_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("stage8c_cc_${UUID.randomUUID()}"))
        val sessStore = ClientUserSessionStore(sessFile, AndroidKeyStoreMasterKeyProvider("stage8c_cs_${UUID.randomUUID()}"))

        val pairingRepo = ClientPairingRepository(
            clientDatabase = clientDb,
            credentialStore = credStore,
            clock = { currentTimeMs.get() },
        )
        val invitation = hostStack.pairingManager.generateInvitation("127.0.0.1", port)
        val startPairing = pairingRepo.startPairingFromQrText(invitation.qrPayloadString)
        assertTrue(startPairing is ClientPairingStepOutcome.WaitingHostApproval)
        val waiting = startPairing as ClientPairingStepOutcome.WaitingHostApproval

        hostStack.pairingManager.approveDeviceRequest(
            clientDeviceId = waiting.clientDeviceId,
        )
        val approved = pairingRepo.pollOnce(waiting)
        assertTrue(approved is ClientPairingStepOutcome.Paired)

        val clientAuthRepo = ClientUserAuthRepository(
            credentialStore = credStore,
            sessionStore = sessStore,
        )
        val loginOutcome = clientAuthRepo.login(
            username = "ketua_stage8c",
            pin = "739152",
        )
        assertTrue(loginOutcome is RemoteCallOutcome.Success)
        val ketuaSessionToken = (loginOutcome as RemoteCallOutcome.Success).data.sessionToken

        val checker = PinnedHttpsHostConnectivityChecker(
            networkStateProvider = networkProvider,
            credentialStore = credStore,
            userSessionStore = sessStore,
            clock = { currentTimeMs.get() },
        )
        val monitor = DefaultConnectionMonitor(
            connectivityChecker = checker,
            clientDatabase = clientDb,
            credentialStore = credStore,
            clock = { currentTimeMs.get() },
        )
        val store = RoomMutationStore(clientDb)
        val statusMgr = DefaultMutationStatusManager(store) { currentTimeMs.get() }
        val protector = MutationPayloadProtector(
            masterKeyProvider = AndroidKeyStoreMasterKeyProvider("stage8c_mut_${UUID.randomUUID()}"),
        )
        val policy = DefaultSyncPolicyRegistry()
        val queueRepo = DefaultSyncQueueRepository(
            mutationStore = store,
            statusManager = statusMgr,
            policyRegistry = policy,
            payloadProtector = protector,
            credentialStore = credStore,
            userSessionStore = sessStore,
            clock = { currentTimeMs.get() },
        )
        val resultRepo = DefaultSyncResultRepository()
        val outboundService = OutboundSyncService(
            connectionMonitor = monitor,
            mutationStore = store,
            statusManager = statusMgr,
            batchBuilder = MutationBatchBuilder(
                policyRegistry = policy,
                payloadProtector = protector,
                clock = { currentTimeMs.get() },
            ),
            uploadRepository = PinnedHttpsMutationUploadRepository(
                credentialStore = credStore,
                userSessionStore = sessStore,
            ),
            responseHandler = MutationResponseHandler(
                mutationStore = store,
                statusManager = statusMgr,
                clientDatabase = clientDb,
                clock = { currentTimeMs.get() },
            ),
            credentialStore = credStore,
            userSessionStore = sessStore,
            resultRepository = resultRepo,
            clock = { currentTimeMs.get() },
        )

        val changeApplier = ClientChangeApplier(
            clientDatabase = clientDb,
            clock = { currentTimeMs.get() },
        )
        val inboundResultRepo = DefaultInboundSyncResultRepository()
        val inboundService = InboundSyncService(
            connectionMonitor = monitor,
            inboundRepository = PinnedHttpsInboundSyncRepository(
                credentialStore = credStore,
                userSessionStore = sessStore,
            ),
            changeApplier = changeApplier,
            clientDatabase = clientDb,
            credentialStore = credStore,
            userSessionStore = sessStore,
            resultRepository = inboundResultRepo,
            deltaPageLimit = deltaPageLimit,
            snapshotPageLimit = snapshotPageLimit,
            clock = { currentTimeMs.get() },
        )

        return Stage8CTestEnv(
            serverManager = hostStack.serverManager,
            pairingManager = hostStack.pairingManager,
            userAuthManager = hostStack.userAuthManager,
            clientDb = clientDb,
            clientDbName = clientDbName,
            credentialStore = credStore,
            userSessionStore = sessStore,
            payloadProtector = protector,
            mutationStore = store,
            statusManager = statusMgr,
            connectionMonitor = monitor,
            queueRepository = queueRepo,
            resultRepository = resultRepo,
            outboundSyncService = outboundService,
            changeApplier = changeApplier,
            inboundResultRepository = inboundResultRepo,
            inboundSyncService = inboundService,
            clientDeviceId = credStore.load()!!.clientDeviceId,
            ketuaUserId = ketua.user.userId,
            ketuaSessionToken = ketuaSessionToken,
            port = port,
        )
    }

    private fun findPort(): Int {
        return ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
    }

    private class MutableTestNetworkProvider(
        initialState: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val _state = MutableStateFlow(initialState)
        override val networkState: StateFlow<NetworkConnectivityState> = _state.asStateFlow()

        override fun refreshNow(): NetworkConnectivityState = _state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit

        fun setState(next: NetworkConnectivityState) {
            _state.value = next
        }
    }
}
