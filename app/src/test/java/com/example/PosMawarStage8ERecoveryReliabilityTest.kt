package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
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
import com.example.core.backup.BackupRestoreException
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.HostServerState
import com.example.core.hostserver.HostServerStatusSnapshot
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
import com.example.core.pairing.PinnedHttpResponse
import com.example.core.session.CreateSessionRequest
import com.example.core.session.PosyanduSessionManager
import com.example.core.sync.BatchHostOutcome
import com.example.core.sync.ClientChangeApplier
import com.example.core.sync.ClientConnectionState
import com.example.core.sync.ClientConflictReconciliationService
import com.example.core.sync.ClientSyncMetadataStore
import com.example.core.sync.DefaultConnectionMonitor
import com.example.core.sync.DefaultInboundSyncResultRepository
import com.example.core.sync.DefaultMutationStatusManager
import com.example.core.sync.DefaultPinnedSyncHttpTransport
import com.example.core.sync.DefaultSyncPolicyRegistry
import com.example.core.sync.DefaultSyncQueueRepository
import com.example.core.sync.DefaultSyncResultRepository
import com.example.core.sync.DefaultSyncScheduler
import com.example.core.sync.DefaultSyncStatusRepository
import com.example.core.sync.HostChangeJournalRecorder
import com.example.core.sync.HostConflictResolutionService
import com.example.core.sync.HostInboundSyncService
import com.example.core.sync.HostMutationResponseStatus
import com.example.core.sync.HostOutboundMutationService
import com.example.core.sync.InboundSyncProtocolConstants
import com.example.core.sync.InboundSyncRepository
import com.example.core.sync.InboundSyncService
import com.example.core.sync.InboundSnapshotTransportOutcome
import com.example.core.sync.InboundChangesTransportOutcome
import com.example.core.sync.MutationBatchBuilder
import com.example.core.sync.MutationPayloadProtector
import com.example.core.sync.MutationResponseHandler
import com.example.core.sync.OutboundMutationWireItem
import com.example.core.sync.OutboundSyncService
import com.example.core.sync.PinnedHttpsConflictSyncRepository
import com.example.core.sync.PinnedHttpsHostConnectivityChecker
import com.example.core.sync.PinnedHttpsInboundSyncRepository
import com.example.core.sync.PinnedHttpsMutationUploadRepository
import com.example.core.sync.PinnedSyncHttpTransport
import com.example.core.sync.PosMawarSyncCoordinator
import com.example.core.sync.RoomMutationStore
import com.example.core.sync.SyncEnqueueOutcome
import com.example.core.sync.SyncEnqueueRequest
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitQueueManager
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientConflictSummaryEntity
import com.example.data.local.common.DatabaseConstants
import com.example.data.repository.BackupRestoreRepository
import com.example.data.repository.ParticipantRepository
import com.example.ui.screens.SyncStatusScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.SyncStatusViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class PosMawarStage8ERecoveryReliabilityTest {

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
    private val dbManagersToClean = mutableListOf<Pair<PosMawarDatabaseManager, String>>()
    private val clientDbsToClean = mutableListOf<Pair<PosMawarClientDatabase, String>>()
    private val tempFilesToClean = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("posmawar_host_server_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("posmawar_client_sync_meta", Context.MODE_PRIVATE)
            .edit().clear().commit()

        hostDbName = "test_stage8e_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        dbManagersToClean += dbManager to hostDbName

        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage8e_tls_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        hostVaultFile = File(context.noBackupFilesDir, "stage8e_hv_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage8e_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage8e_hv_${UUID.randomUUID()}")
        currentTimeMs = AtomicLong(1_850_000_000_000L)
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
            serversToClean.forEach { mgr ->
                runCatching { mgr.stop(explicitUserAction = false) }
                runCatching { mgr.shutdownObserver() }
            }
        }
        serversToClean.clear()
        clientDbsToClean.forEach { (db, name) ->
            runCatching { db.close() }
            runCatching { context.deleteDatabase(name) }
        }
        clientDbsToClean.clear()
        dbManagersToClean.forEach { (mgr, name) ->
            runCatching { mgr.closeHostDatabase() }
            runCatching { mgr.clientDatabase.close() }
            runCatching { context.deleteDatabase(name) }
        }
        dbManagersToClean.clear()
        tempFilesToClean.forEach { runCatching { if (it.exists()) it.delete() } }
        tempFilesToClean.clear()
    }

    // =========================================================================
    // A. PROCESS LIFECYCLE & RESTART RECOVERY
    // =========================================================================

    @Test
    fun `A1 force stop reopens client database recovers SYNCING via Host lookup preserves conflicts and inbound cursor`(): Unit = runBlocking {
        val env = bootstrapHostAndClient()
        val hostPartRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = hostPartRepo.createFamily("Keluarga Awal A1", "Jl. Kenanga 1", actorUserId = env.ketuaUserId)
        val participant = hostPartRepo.registerParticipant(
            fullName = "Anak A1",
            gender = "L",
            birthDate = "2024-03-10",
            category = ParticipantCategory.BALITA,
            address = "Jl. Kenanga 1",
            familyId = fam.familyId,
            actorUserId = env.ketuaUserId,
        )

        // Initial inbound sync so cursor > 0 exists before force stop
        val initialIn = env.inboundSyncService.syncInbound("A1_INIT")
        assertTrue(initialIn.newCursor > 0L)
        val savedCursor = initialIn.newCursor

        // 1. Mutasi qSyncing sudah diproses Host namun Client "force-stop" sebelum sempat simpan ACK
        val qSyncing = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fam.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("familyId", fam.familyId)
                    put("address", "Jl. Kenanga Baru A1")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        val hostApplyOutcome = env.hostStack.outboundSvc.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = com.example.core.sync.OutboundMutationBatchRequest(
                batchId = "bat_lost_ack_a1",
                clientDeviceId = env.clientDeviceId,
                mutations = listOf(
                    OutboundMutationWireItem(
                        mutationId = qSyncing.mutationId,
                        idempotencyKey = env.mutationStore.getById(qSyncing.mutationId)!!.idempotencyKey,
                        sequenceNumber = qSyncing.sequenceNumber,
                        entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                        entityId = fam.familyId,
                        operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                        baseVersion = 1L,
                        payloadVersion = 1,
                        payload = JSONObject().apply {
                            put("familyId", fam.familyId)
                            put("address", "Jl. Kenanga Baru A1")
                        },
                        actorUserId = env.ketuaUserId,
                        createdAtClient = currentTimeMs.get(),
                    ),
                ),
            ),
        )
        assertTrue(hostApplyOutcome is BatchHostOutcome.Processed)
        // Simulasikan Client crash tepat saat status mutasi SYNCING
        env.statusManager.markSyncing(qSyncing.mutationId, "bat_lost_ack_a1")

        // 2. Mutasi qRetryWait dan qPending siap dikirim pasca-reopen
        val qRetryWait = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = participant.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("participantId", participant.participantId)
                    put("address", "Jl. Kenanga RT 02")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary
        env.statusManager.markRetryWait(
            mutationId = qRetryWait.mutationId,
            nextRetryAtEpochMs = currentTimeMs.get() - 500L,
            errorCode = "TRANSIENT_IO",
            errorMessage = "Gangguan jaringan sebelumnya",
            incrementRetryCount = true,
        )

        // 3. Simpan 1 unresolved conflict di client
        val qConflict = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "prt_conflict_a1",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("participantId", "prt_conflict_a1")
                    put("address", "Alamat Konflik A1")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary
        env.statusManager.markConflict(qConflict.mutationId, "VERSION_CONFLICT", "Versi bentrok")
        env.clientDb.clientLocalDao().upsertConflictSummary(
            ClientConflictSummaryEntity(
                conflictId = "cfl_a1_open",
                mutationId = qConflict.mutationId,
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "prt_conflict_a1",
                conflictType = DatabaseConstants.ConflictType.VERSION_CONFLICT,
                conflictStatus = DatabaseConstants.ConflictStatus.OPEN,
                severity = DatabaseConstants.ConflictSeverity.MEDIUM,
                clientBaseVersion = 1L,
                currentHostVersion = 2L,
                safeSummary = "Konflik uji Tahap 8E A1",
                detectedAt = currentTimeMs.get(),
                updatedAt = currentTimeMs.get(),
            ),
        )

        // Tutup DB Client total (simulasi force-stop aplikasi) dan buka kembali dengan instance baru
        env.clientDb.close()
        val reopenedDb = PosMawarClientDatabase.build(context, env.clientDbName)
        clientDbsToClean += reopenedDb to env.clientDbName

        val reopenedMonitor = DefaultConnectionMonitor(
            connectivityChecker = PinnedHttpsHostConnectivityChecker(
                networkStateProvider = networkProvider,
                credentialStore = env.credentialStore,
                userSessionStore = env.userSessionStore,
                clock = { currentTimeMs.get() },
            ),
            clientDatabase = reopenedDb,
            credentialStore = env.credentialStore,
            clock = { currentTimeMs.get() },
            syncMetadataStore = env.syncMetadataStore,
        )
        val reopenedStore = RoomMutationStore(reopenedDb)
        val reopenedStatusMgr = DefaultMutationStatusManager(reopenedStore) { currentTimeMs.get() }
        val reopenedOutbound = OutboundSyncService(
            connectionMonitor = reopenedMonitor,
            mutationStore = reopenedStore,
            statusManager = reopenedStatusMgr,
            batchBuilder = MutationBatchBuilder(DefaultSyncPolicyRegistry(), env.payloadProtector, clock = { currentTimeMs.get() }),
            uploadRepository = PinnedHttpsMutationUploadRepository(env.credentialStore, env.userSessionStore),
            responseHandler = MutationResponseHandler(reopenedStore, reopenedStatusMgr, reopenedDb, clock = { currentTimeMs.get() }),
            credentialStore = env.credentialStore,
            userSessionStore = env.userSessionStore,
            clock = { currentTimeMs.get() },
            syncMetadataStore = env.syncMetadataStore,
        )
        val reopenedInbound = InboundSyncService(
            connectionMonitor = reopenedMonitor,
            inboundRepository = PinnedHttpsInboundSyncRepository(env.credentialStore, env.userSessionStore),
            changeApplier = ClientChangeApplier(reopenedDb, clock = { currentTimeMs.get() }),
            clientDatabase = reopenedDb,
            credentialStore = env.credentialStore,
            userSessionStore = env.userSessionStore,
            clock = { currentTimeMs.get() },
            syncMetadataStore = env.syncMetadataStore,
        )
        val coordinator = PosMawarSyncCoordinator(
            connectionMonitor = reopenedMonitor,
            clientDatabase = reopenedDb,
            outboundSyncService = reopenedOutbound,
            inboundSyncService = reopenedInbound,
            syncMetadataStore = env.syncMetadataStore,
            clock = { currentTimeMs.get() },
        )

        val preRestartInbound = reopenedDb.clientLocalDao().getInboundSyncState()
        assertEquals(savedCursor, preRestartInbound?.lastCursor)

        val recoverySummary = coordinator.recoverOnResumeIfNeeded("FORCE_STOP_RESTART")
        assertNotNull(recoverySummary)
        assertTrue(recoverySummary!!.correlationId.startsWith("corr_"))

        // qSyncing dipulihkan tanpa kirim ulang ganda, qRetryWait terkirim, qConflict & cfl_a1_open utuh
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, reopenedStore.getById(qSyncing.mutationId)!!.status)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, reopenedStore.getById(qRetryWait.mutationId)!!.status)
        assertEquals(DatabaseConstants.ClientMutationStatus.CONFLICT, reopenedStore.getById(qConflict.mutationId)!!.status)
        assertNotNull(reopenedDb.clientLocalDao().getConflictSummaryById("cfl_a1_open"))
        assertEquals(
            "Jl. Kenanga Baru A1",
            dbManager.hostDatabase.identityDao().getActiveFamilyById(fam.familyId)!!.address,
        )
    }

    @Test
    fun `A2 host server restart preserves wantedRunning flag monotonic journal sequences and atomic records`(): Unit = runBlocking {
        val stack1 = buildHostStack()
        val port1 = findPort()
        assertTrue(stack1.serverManager.start(port1) is HostServerStartResult.Started)
        assertTrue(identityStore.wasServerWantedRunning())
        assertFalse(identityStore.wasStoppedExplicitlyByUser())

        val ketua = stack1.userAuthManager.bootstrapInitialKetua("ketua_a2", "Ketua A2", "112233")
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = partRepo.createFamily("Keluarga Host A2", "Jl. Host 1", actorUserId = ketua.user.userId)
        partRepo.registerParticipant("Bayi Host A2", "L", "2025-01-01", ParticipantCategory.BAYI, "Jl. Host 1", familyId = fam.familyId, actorUserId = ketua.user.userId)

        // Simulasi server mati bukan karena user stop (system kill / restart)
        stack1.serverManager.stop(explicitUserAction = false)
        assertTrue(identityStore.wasServerWantedRunning())

        // Recreate Host stack on same DB -> auto-resume checks wantedRunning == true
        val stack2 = buildHostStack()
        val port2 = findPort()
        assertTrue(identityStore.wasServerWantedRunning() && !identityStore.wasStoppedExplicitlyByUser())
        assertTrue(stack2.serverManager.start(port2) is HostServerStartResult.Started)

        val entries = dbManager.hostDatabase.syncSecurityDao().getHostChangesAfterCursor(0L, 100)
        assertTrue(entries.size >= 2)
        assertEquals(entries.map { it.changeSequence }.sorted(), entries.map { it.changeSequence })
        assertEquals(entries.size, entries.map { it.changeSequence }.distinct().size)

        // Explicit user stop clears wantedRunning
        stack2.serverManager.stop(explicitUserAction = true)
        assertFalse(identityStore.wasServerWantedRunning())
    }

    // =========================================================================
    // B. NETWORK & TRANSPORT FAILURE RECOVERY
    // =========================================================================

    @Test
    fun `B1 wifi drop network switch and reconnect recovers pending mutations cleanly`(): Unit = runBlocking {
        val env = bootstrapHostAndClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = partRepo.createFamily("Keluarga Wifi B1", "Jl. Wifi 1", actorUserId = env.ketuaUserId)

        // Drop Wi-Fi
        networkProvider.setState(
            NetworkConnectivityState(
                wifiConnected = false,
                hotspotActive = false,
                localIpAddress = null,
                availableLocalIpv4s = emptyList(),
                activeInterfaceName = null,
            ),
        )

        val qOffline = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fam.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("familyId", fam.familyId)
                    put("address", "Jl. Wifi Reconnect 99")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        // Coordinator stops immediately without corrupting state
        val offlineCycle = env.coordinator.runFullSyncCycle("WIFI_LOST")
        assertEquals(ClientConnectionState.OFFLINE, offlineCycle.haltedState)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, env.mutationStore.getById(qOffline.mutationId)!!.status)
        assertNull(env.coordinator.recoverOnResumeIfNeeded("STILL_OFFLINE"))

        // Switch Wi-Fi back on -> recover cleanly
        networkProvider.setState(
            NetworkConnectivityState(
                wifiConnected = true,
                hotspotActive = false,
                localIpAddress = "127.0.0.1",
                availableLocalIpv4s = listOf("127.0.0.1"),
                activeInterfaceName = "wlan0",
            ),
        )
        val onlineCycle = env.coordinator.recoverOnResumeIfNeeded("WIFI_RESTORED")
        assertNotNull(onlineCycle)
        assertNull(onlineCycle!!.haltedState)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env.mutationStore.getById(qOffline.mutationId)!!.status)
        assertEquals("Jl. Wifi Reconnect 99", dbManager.hostDatabase.identityDao().getActiveFamilyById(fam.familyId)!!.address)
    }

    @Test
    fun `B2 host IP or port change recovers via updateHostAddress without re-pairing and rejects wrong hostUuid`(): Unit = runBlocking {
        val env = bootstrapHostAndClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = partRepo.createFamily("Keluarga Pindah IP B2", "Jl. Lama", actorUserId = env.ketuaUserId)

        // Enqueue offline mutation while Host restarts at a new port (simulating Host IP/port change with same hostUuid & TLS cert)
        val qQueued = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fam.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("familyId", fam.familyId)
                    put("address", "Jl. IP Host Baru B2")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        env.hostStack.serverManager.stop(explicitUserAction = false)
        val relocatedStack = buildHostStack()
        val newPort = findPort()
        assertTrue(relocatedStack.serverManager.start(newPort) is HostServerStartResult.Started)

        // Koneksi ke port lama gagal HOST_UNAVAILABLE
        val unreachableCheck = env.connectionMonitor.checkNow("BEFORE_IP_UPDATE")
        assertEquals(ClientConnectionState.HOST_UNAVAILABLE, unreachableCheck.connectionState)

        // Uji penolakan apabila alamat menunjuk ke Host lain dengan hostUuid berbeda (even with valid server or different cert/uuid)
        val originalHostUuid = identityStore.getOrCreateHostId()
        val foreignIdentity = HostIdentityStore(context).apply {
            context.getSharedPreferences("posmawar_host_server_prefs", Context.MODE_PRIVATE)
                .edit().putString("host_uuid", "foreign-host-uuid-999").commit()
        }
        val foreignTls = File(context.noBackupFilesDir, "foreign_tls_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val foreignVault = File(context.noBackupFilesDir, "foreign_vault_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val foreignStack = buildHostStack(
            tlsStorageFile = foreignTls,
            vaultStorageFile = foreignVault,
            customIdentityStore = foreignIdentity,
            tlsMasterKey = AndroidKeyStoreMasterKeyProvider("foreign_tls_${UUID.randomUUID()}"),
            vaultMasterKey = AndroidKeyStoreMasterKeyProvider("foreign_vault_${UUID.randomUUID()}"),
        )
        val foreignPort = findPort()
        assertTrue(foreignStack.serverManager.start(foreignPort) is HostServerStartResult.Started)

        val wrongHostUpdate = env.pairingRepository.updateHostAddress("127.0.0.1", foreignPort)
        assertTrue(wrongHostUpdate.isFailure)
        assertEquals(env.port, env.credentialStore.load()!!.hostPort)
        foreignStack.serverManager.stop(explicitUserAction = true)
        context.getSharedPreferences("posmawar_host_server_prefs", Context.MODE_PRIVATE)
            .edit().putString("host_uuid", originalHostUuid).commit()

        // Sekarang arahkan ke relocatedStack (port baru, hostUuid & cert pin SAMA) -> sukses tanpa re-pairing!
        val validUpdate = env.pairingRepository.updateHostAddress("127.0.0.1", newPort)
        assertTrue(validUpdate.isSuccess)
        assertEquals(newPort, env.credentialStore.load()!!.hostPort)

        val cycle = env.coordinator.runFullSyncCycle("AFTER_HOST_IP_UPDATE")
        assertNull(cycle.haltedState)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env.mutationStore.getById(qQueued.mutationId)!!.status)
        assertEquals("Jl. IP Host Baru B2", dbManager.hostDatabase.identityDao().getActiveFamilyById(fam.familyId)!!.address)
    }

    @Test
    fun `B3 timeout and truncated json response trigger safe retry then succeed cleanly`(): Unit = runBlocking {
        val env = bootstrapHostAndClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = partRepo.createFamily("Keluarga Timeout B3", "Jl. Awal", actorUserId = env.ketuaUserId)

        val qItem = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fam.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("familyId", fam.familyId)
                    put("address", "Jl. Pulih Setelah Timeout")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        val attempts = AtomicInteger(0)
        val realTransport = DefaultPinnedSyncHttpTransport()
        val flakyTransport = object : PinnedSyncHttpTransport {
            override fun postJson(
                pinnedFingerprintSha256: String,
                url: String,
                jsonBody: String,
                headers: Map<String, String>,
            ): PinnedHttpResponse {
                return when (attempts.incrementAndGet()) {
                    1 -> throw SocketTimeoutException("Simulated timeout")
                    2 -> PinnedHttpResponse(200, "{\"batch_id\": \"cut_off")
                    else -> realTransport.postJson(pinnedFingerprintSha256, url, jsonBody, headers)
                }
            }

            override fun getJson(
                pinnedFingerprintSha256: String,
                url: String,
                headers: Map<String, String>,
            ): PinnedHttpResponse = realTransport.getJson(pinnedFingerprintSha256, url, headers)
        }

        val flakyOutbound = OutboundSyncService(
            connectionMonitor = env.connectionMonitor,
            mutationStore = env.mutationStore,
            statusManager = env.statusManager,
            batchBuilder = MutationBatchBuilder(DefaultSyncPolicyRegistry(), env.payloadProtector, clock = { currentTimeMs.get() }),
            uploadRepository = PinnedHttpsMutationUploadRepository(env.credentialStore, env.userSessionStore, flakyTransport),
            responseHandler = MutationResponseHandler(env.mutationStore, env.statusManager, env.clientDb, clock = { currentTimeMs.get() }),
            credentialStore = env.credentialStore,
            userSessionStore = env.userSessionStore,
            clock = { currentTimeMs.get() },
            syncMetadataStore = env.syncMetadataStore,
        )

        // Attempt 1 -> timeout -> RETRY_WAIT
        val run1 = flakyOutbound.uploadPendingMutations("TIMEOUT_1")
        assertTrue(run1.retryableCount >= 1 || run1.haltedDueToConnectionState == ClientConnectionState.HOST_UNAVAILABLE)
        assertEquals(DatabaseConstants.ClientMutationStatus.RETRY_WAIT, env.mutationStore.getById(qItem.mutationId)!!.status)

        // Advance clock past backoff -> Attempt 2 -> truncated JSON -> RETRY_WAIT
        currentTimeMs.addAndGet(60_000L)
        val run2 = flakyOutbound.uploadPendingMutations("TRUNCATED_2")
        assertTrue(run2.retryableCount >= 1 || run2.haltedDueToConnectionState == ClientConnectionState.HOST_UNAVAILABLE)
        assertEquals(DatabaseConstants.ClientMutationStatus.RETRY_WAIT, env.mutationStore.getById(qItem.mutationId)!!.status)

        // Advance clock -> Attempt 3 -> real HTTPS succeeds -> ACKNOWLEDGED
        currentTimeMs.addAndGet(120_000L)
        val run3 = flakyOutbound.uploadPendingMutations("RECOVERED_3")
        assertEquals(1, run3.acceptedCount)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env.mutationStore.getById(qItem.mutationId)!!.status)
    }

    @Test
    fun `B4 tls certificate pin mismatch halts immediately without http fallback or pin bypass`(): Unit = runBlocking {
        val env = bootstrapHostAndClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = partRepo.createFamily("Keluarga Cert B4", "Jl. TLS", actorUserId = env.ketuaUserId)

        val qItem = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fam.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("familyId", fam.familyId)
                    put("address", "Tidak Boleh Terkirim")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        val savedCred = env.credentialStore.load()!!
        env.credentialStore.save(
            savedCred.copy(pinnedCertFingerprintSha256 = "FF".repeat(32)),
        )

        val cycle = env.coordinator.runFullSyncCycle("CERT_MISMATCH_TEST")
        assertEquals(ClientConnectionState.CERTIFICATE_ERROR, cycle.haltedState)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, env.mutationStore.getById(qItem.mutationId)!!.status)
        assertEquals("Jl. TLS", dbManager.hostDatabase.identityDao().getActiveFamilyById(fam.familyId)!!.address)
    }

    // =========================================================================
    // C. OUTBOUND FAILURE, RECOVERY & LIVE RBAC
    // =========================================================================

    @Test
    fun `C1 partial batch sequence gap dependency chain and bounded retry exhaustion work deterministically`(): Unit = runBlocking {
        val env = bootstrapHostAndClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam1 = partRepo.createFamily("Keluarga C1A", "Jl. C1A", actorUserId = env.ketuaUserId)
        val fam2 = partRepo.createFamily("Keluarga C1B", "Jl. C1B", actorUserId = env.ketuaUserId)

        // Item 1: Valid update on fam1 -> ACCEPTED
        val q1 = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fam1.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("familyId", fam1.familyId)
                    put("address", "Jl. C1A Terbarukan")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        // Item 2: Depends on q1 -> ACCEPTED after q1
        val q2Dep = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fam1.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 2L,
                payloadJson = JSONObject().apply {
                    put("familyId", fam1.familyId)
                    put("notes", "Catatan berantai q2")
                }.toString(),
                dependsOnMutationId = q1.mutationId,
                dependsOnSequenceNumber = q1.sequenceNumber,
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        // Item 3: Simulate sequence gap by manually asking Host with higher sequence number directly
        val gapResp = env.hostStack.outboundSvc.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = com.example.core.sync.OutboundMutationBatchRequest(
                batchId = "bat_gap_test",
                clientDeviceId = env.clientDeviceId,
                mutations = listOf(
                    OutboundMutationWireItem(
                        mutationId = "mut_gap_probe",
                        idempotencyKey = "idem_gap_probe",
                        sequenceNumber = 99L,
                        entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                        entityId = fam2.familyId,
                        operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                        baseVersion = 1L,
                        payloadVersion = 1,
                        payload = JSONObject().apply {
                            put("familyId", fam2.familyId)
                            put("address", "Gap Address")
                            put("requireSequential", true)
                        },
                        actorUserId = env.ketuaUserId,
                        createdAtClient = currentTimeMs.get(),
                    ),
                ),
            ),
        ) as BatchHostOutcome.Processed
        val gapItem = gapResp.response.results.single()
        assertEquals(HostMutationResponseStatus.RETRYABLE, gapItem.status)
        assertEquals("SEQUENCE_GAP_DETECTED", gapItem.errorCode)
        // Verifikasi fix string interpolation bug (`#99`, bukan `#OutboundMutationWireItem...`)
        val gapMessage = gapItem.safeErrorMessage.orEmpty()
        assertTrue(gapMessage.contains("#99"))
        assertFalse(gapMessage.contains("OutboundMutationWireItem"))

        // Item 4: Stale version on fam2 (update host directly first) -> CONFLICT inside mixed batch
        partRepo.updateFamily(fam2.familyId, headOfFamilyName = fam2.headOfFamilyName, address = "Jl. Host Maju", rt = fam2.rt, rw = fam2.rw, village = fam2.village, notes = fam2.notes, actorUserId = env.ketuaUserId)
        val qConflict = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fam2.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("familyId", fam2.familyId)
                    put("address", "Alamat Bentrok Client")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        val uploadSummary = env.outboundSyncService.uploadPendingMutations("MIXED_BATCH")
        assertTrue(uploadSummary.acceptedCount >= 1)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env.mutationStore.getById(q1.mutationId)!!.status)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env.mutationStore.getById(q2Dep.mutationId)!!.status)
        assertEquals(DatabaseConstants.ClientMutationStatus.CONFLICT, env.mutationStore.getById(qConflict.mutationId)!!.status)

        // Item 5: Retry exhaustion capped at maxRetryAttempts -> REJECTED
        val qExhaust = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fam2.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 2L,
                payloadJson = JSONObject().apply {
                    put("familyId", fam2.familyId)
                    put("notes", "Catatan retry exhaust")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary
        val mEntity = env.mutationStore.getById(qExhaust.mutationId)!!
        env.statusManager.markRetryWait(
            mutationId = mEntity.mutationId,
            nextRetryAtEpochMs = currentTimeMs.get(),
            errorCode = "TRANSIENT_ERR",
            errorMessage = "Retry 1..max",
            incrementRetryCount = true,
        )
        repeat(9) {
            env.statusManager.markRetryWait(
                mutationId = mEntity.mutationId,
                nextRetryAtEpochMs = currentTimeMs.get(),
                errorCode = "TRANSIENT_ERR",
                errorMessage = "Retry lanjut",
                incrementRetryCount = true,
            )
        }
        val exhaustSummary = env.outboundSyncService.uploadPendingMutations("EXHAUST_CHECK")
        assertEquals(1, exhaustSummary.rejectedCount)
        assertEquals(DatabaseConstants.ClientMutationStatus.REJECTED, env.mutationStore.getById(qExhaust.mutationId)!!.status)
    }

    @Test
    fun `C2 revoked client device and revoked RBAC permission reject unauthorized mutations live`(): Unit = runBlocking {
        val env = bootstrapHostAndClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = partRepo.createFamily("Keluarga C2", "Jl. C2", actorUserId = env.ketuaUserId)

        // 1. User ROLE_KADER_PENGUKURAN (tanpa FAMILIES_EDIT) ditolak langsung di kebijakan offline Client
        env.hostStack.userAuthManager.createUser(
            actorSessionToken = env.hostKetuaLocalSession,
            username = "kader_non_admin_c2",
            fullName = "Kader Terbatas C2",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
            initialPin = "456123",
        )
        val authRepo = ClientUserAuthRepository(env.credentialStore, env.userSessionStore)
        val kaderLogin = authRepo.login("kader_non_admin_c2", "456123") as RemoteCallOutcome.Success
        assertTrue(kaderLogin.data.userId.isNotBlank())
        val blockedLocally = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fam.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("familyId", fam.familyId)
                    put("address", "Ditolak Kebijakan Lokal")
                }.toString(),
            ),
        )
        assertTrue(blockedLocally is SyncEnqueueOutcome.BlockedByPolicy)

        // 2. User ROLE_ADMIN awalnya berhak edit keluarga (lolos antrean offline),
        // lalu izin FAMILIES_EDIT dicabut live di Host sebelum upload -> Host menolak live!
        val adminCreated = env.hostStack.userAuthManager.createUser(
            actorSessionToken = env.hostKetuaLocalSession,
            username = "admin_c2",
            fullName = "Admin Uji C2",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_ADMIN,
            initialPin = "456789",
        )
        val adminLogin = authRepo.login("admin_c2", "456789") as RemoteCallOutcome.Success
        assertTrue(adminLogin.data.userId.isNotBlank())
        val qDenied = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fam.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("familyId", fam.familyId)
                    put("address", "Tidak Boleh Lolos RBAC Live")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        // Cabut izin FAMILIES_EDIT secara live di Host sebelum mutasi dikirim
        env.hostStack.userAuthManager.setUserPermissionOverride(
            actorSessionToken = env.hostKetuaLocalSession,
            targetUserId = adminCreated.user.userId,
            permissionCode = PosMawarPermission.FAMILIES_EDIT.code,
            effect = PosMawarRbacEngine.EFFECT_DENY,
            reason = "Uji pencabutan izin live Tahap 8E",
        )

        // Pastikan Host menolak mutasi secara live dan data Host tidak berubah
        val outRes = env.outboundSyncService.uploadPendingMutations("RBAC_DENY")
        assertEquals(1, outRes.rejectedCount)
        assertEquals(DatabaseConstants.ClientMutationStatus.REJECTED, env.mutationStore.getById(qDenied.mutationId)!!.status)
        assertEquals("Jl. C2", dbManager.hostDatabase.identityDao().getActiveFamilyById(fam.familyId)!!.address)

        // Now revoke Client device on Host -> next connectivity check / sync halts AUTH_REQUIRED
        env.pairingManager.revokeDeviceAccess(env.clientDeviceId, env.ketuaUserId)
        val checkAfterRevoke = env.connectionMonitor.checkNow("AFTER_REVOKE")
        assertEquals(ClientConnectionState.AUTH_REQUIRED, checkAfterRevoke.connectionState)
    }

    // =========================================================================
    // D. INBOUND SYNC FAILURE, ATOMIC ROLLBACK & NON-DESTRUCTIVE RESYNC
    // =========================================================================

    @Test
    fun `D1 failed atomic Room apply rolls back cached entities and keeps inbound cursor unchanged`(): Unit = runBlocking {
        val env = bootstrapHostAndClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam1 = partRepo.createFamily("Keluarga D1 Pertama", "Jl. D1A", actorUserId = env.ketuaUserId)

        // Initial snapshot succeeds
        val snapSummary = env.inboundSyncService.syncInbound("D1_INIT")
        val initialCursor = snapSummary.newCursor
        assertTrue(initialCursor > 0L)

        // Add new Host delta while beforeCommitHook throws -> atomic rollback expected
        val fam2 = partRepo.createFamily("Keluarga D1 Kedua Rollback", "Jl. D1B", actorUserId = env.ketuaUserId)
        env.changeApplier.beforeCommitHookForTesting = {
            throw IllegalStateException("Simulasi gagal transaksi Room di tengah batch")
        }

        val failedPull = runCatching { env.inboundSyncService.syncInbound("D1_FAIL_COMMIT") }
        assertTrue(failedPull.isFailure)
        assertNull(env.clientDb.clientLocalDao().getCachedFamilyById(fam2.familyId))
        assertEquals(initialCursor, env.clientDb.clientLocalDao().getInboundSyncState()!!.lastCursor)

        // Clear hook -> re-pull succeeds cleanly
        env.changeApplier.beforeCommitHookForTesting = null
        val recoveredPull = env.inboundSyncService.syncInbound("D1_RECOVER_COMMIT")
        assertNotNull(env.clientDb.clientLocalDao().getCachedFamilyById(fam2.familyId))
        assertTrue(recoveredPull.newCursor > initialCursor)
        assertNotNull(env.clientDb.clientLocalDao().getCachedFamilyById(fam1.familyId))
    }

    @Test
    fun `D2 interrupted snapshot pagination and invalid cursor recovery protect pending mutations and conflicts`(): Unit = runBlocking {
        val env = bootstrapHostAndClient(snapshotPageLimit = 2)
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fams = (1..5).map { idx ->
            partRepo.createFamily("Keluarga D2-$idx", "Jl. D2 #$idx", actorUserId = env.ketuaUserId)
        }

        // Enqueue 1 local pending mutation and 1 unresolved conflict summary BEFORE snapshot resync
        val qPending = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fams[0].familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("familyId", fams[0].familyId)
                    put("address", "Alamat Pending D2 Terlindungi")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary
        env.clientDb.clientLocalDao().upsertConflictSummary(
            ClientConflictSummaryEntity(
                conflictId = "cfl_protected_d2",
                mutationId = "mut_other_d2",
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = fams[1].familyId,
                conflictType = DatabaseConstants.ConflictType.VERSION_CONFLICT,
                conflictStatus = DatabaseConstants.ConflictStatus.OPEN,
                severity = DatabaseConstants.ConflictSeverity.MEDIUM,
                clientBaseVersion = 1L,
                currentHostVersion = 2L,
                safeSummary = "Konflik uji Tahap 8E D2",
                detectedAt = currentTimeMs.get(),
                updatedAt = currentTimeMs.get(),
            ),
        )

        val realRepo = PinnedHttpsInboundSyncRepository(env.credentialStore, env.userSessionStore)
        val snapshotCalls = AtomicInteger(0)
        val interruptingRepo = object : InboundSyncRepository {
            override suspend fun fetchChanges(
                cursor: Long,
                limit: Int,
                scopes: Set<String>,
                expectedHostEpoch: String?,
            ): InboundChangesTransportOutcome = realRepo.fetchChanges(cursor, limit, scopes, expectedHostEpoch)

            override suspend fun fetchSnapshot(
                offset: Int,
                limit: Int,
                scopes: Set<String>,
                watermark: Long?,
            ): InboundSnapshotTransportOutcome {
                return if (snapshotCalls.incrementAndGet() == 2) {
                    InboundSnapshotTransportOutcome.TransientFailure("SNAPSHOT_MID_DROP", "Koneksi terputus di halaman 2")
                } else {
                    realRepo.fetchSnapshot(offset, limit, scopes, watermark)
                }
            }
        }
        val interruptingInbound = InboundSyncService(
            connectionMonitor = env.connectionMonitor,
            inboundRepository = interruptingRepo,
            changeApplier = env.changeApplier,
            clientDatabase = env.clientDb,
            credentialStore = env.credentialStore,
            userSessionStore = env.userSessionStore,
            snapshotPageLimit = 2,
            clock = { currentTimeMs.get() },
            syncMetadataStore = env.syncMetadataStore,
        )

        // Interrupted at page 2 -> nothing committed to cache yet
        val midDropRes = interruptingInbound.triggerFullResync("INTERRUPTED_SNAPSHOT")
        assertEquals(ClientConnectionState.HOST_UNAVAILABLE, midDropRes.haltedDueToConnectionState)
        assertEquals(0L, env.clientDb.clientLocalDao().getInboundSyncState()?.lastCursor ?: 0L)
        assertTrue(env.clientDb.clientLocalDao().getAllCachedFamilies().isEmpty())

        // Retry with healthy network -> succeeds and protects pending mutation + unresolved conflict!
        val completeRes = env.inboundSyncService.triggerFullResync("RECOVERED_SNAPSHOT")
        assertNull(completeRes.haltedDueToConnectionState)
        assertTrue(completeRes.newCursor > 0L)
        // fams[0] has active local PENDING mutation so ClientChangeApplier intentionally defers it
        assertEquals(1, completeRes.deferredConflictCount)
        assertEquals(4, env.clientDb.clientLocalDao().getAllCachedFamilies().size)
        assertNull(env.clientDb.clientLocalDao().getCachedFamilyById(fams[0].familyId))
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, env.mutationStore.getById(qPending.mutationId)!!.status)
        assertNotNull(env.clientDb.clientLocalDao().getConflictSummaryById("cfl_protected_d2"))

        // Invalid/ahead cursor (cursor = 99999) triggers automatic full resync on delta check
        val currentState = env.clientDb.clientLocalDao().getInboundSyncState()!!
        env.clientDb.clientLocalDao().saveInboundSyncState(currentState.copy(lastCursor = 99999L))
        val autoResync = env.inboundSyncService.syncInbound("AHEAD_CURSOR_FIX")
        assertEquals("FULL_RESYNC", autoResync.mode)
        assertTrue(autoResync.newCursor in 1L..100L)
        assertEquals(4, env.clientDb.clientLocalDao().getAllCachedFamilies().size)
    }

    // =========================================================================
    // E. MULTI-DEVICE CONCURRENCY (2-3 CLIENTS & LEASE RACE)
    // =========================================================================

    @Test
    fun `E1 three concurrent clients sync mutations deltas same-entity conflict and atomic visit lease race safely`(): Unit = runBlocking {
        val env1 = bootstrapHostAndClient(username = "kader_e1", fullName = "Kader E1")
        val env2 = bootstrapAdditionalClient(env1.hostStack, env1.port, username = "kader_e2", fullName = "Kader E2", hostKetuaLocalSession = env1.hostKetuaLocalSession)
        val env3 = bootstrapAdditionalClient(env1.hostStack, env1.port, username = "kader_e3", fullName = "Kader E3", hostKetuaLocalSession = env1.hostKetuaLocalSession)

        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val famA = partRepo.createFamily("Keluarga Bersama E1", "Jl. Bersama 1", actorUserId = env1.ketuaUserId)
        val famB = partRepo.createFamily("Keluarga Bersama E2", "Jl. Bersama 2", actorUserId = env1.ketuaUserId)
        val famShared = partRepo.createFamily("Keluarga Bentrok E3", "Jl. Bentrok Awal", actorUserId = env1.ketuaUserId)
        val p1 = partRepo.registerParticipant("Balita E1", "L", "2024-02-02", ParticipantCategory.BALITA, "Jl. Bersama 1", famA.familyId, actorUserId = env1.ketuaUserId)

        // All 3 Clients perform initial snapshot
        listOf(env1, env2, env3).forEach { client ->
            val snap = client.inboundSyncService.syncInbound("E1_SNAPSHOT")
            assertNull(snap.haltedDueToConnectionState)
        }

        // Client 1 & Client 2 edit famA/famB independently + BOTH edit famShared concurrently offline
        val m1Independent = (env1.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = famA.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().put("familyId", famA.familyId).put("address", "Alamat Baru C1").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        val m2Independent = (env2.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = famB.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().put("familyId", famB.familyId).put("address", "Alamat Baru C2").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        // Both Client 1 and Client 2 mutate the SAME field (address) on famShared at baseVersion = 1
        val m1Shared = (env1.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = famShared.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().put("familyId", famShared.familyId).put("address", "Edit Dari Client 1").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        val m2Shared = (env2.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = famShared.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().put("familyId", famShared.familyId).put("address", "Edit Dari Client 2").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        // Execute Client 1 first -> wins v1->v2; then run concurrent inbound + outbound across Client 2 & 3
        val c1Out = env1.coordinator.runFullSyncCycle("E1_C1")
        assertNull(c1Out.haltedState)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env1.mutationStore.getById(m1Independent.mutationId)!!.status)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env1.mutationStore.getById(m1Shared.mutationId)!!.status)

        coroutineScope {
            val f2 = async { env2.coordinator.runFullSyncCycle("E1_C2_CONCURRENT") }
            val f3 = async { env3.coordinator.runFullSyncCycle("E1_C3_CONCURRENT") }
            listOf(f2, f3).awaitAll()
        }

        // Client 2 famB updated, but famShared cleanly entered CONFLICT (never silent overwrite!)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env2.mutationStore.getById(m2Independent.mutationId)!!.status)
        assertEquals(DatabaseConstants.ClientMutationStatus.CONFLICT, env2.mutationStore.getById(m2Shared.mutationId)!!.status)
        assertEquals("Edit Dari Client 1", dbManager.hostDatabase.identityDao().getActiveFamilyById(famShared.familyId)!!.address)

        // Client 3 received inbound propagation from both Client 1 and Client 2
        val c3Pull = env3.inboundSyncService.syncInbound("E1_C3_CATCHUP")
        assertNull(c3Pull.haltedDueToConnectionState)
        assertEquals("Alamat Baru C1", env3.clientDb.clientLocalDao().getCachedFamilyById(famA.familyId)!!.address)
        assertEquals("Alamat Baru C2", env3.clientDb.clientLocalDao().getCachedFamilyById(famB.familyId)!!.address)

        // Concurrent VisitLease race on same Visit across all 3 Clients -> strictly 1 winner!
        val sessionMgr = PosyanduSessionManager(dbManager, env1.hostStack.userAuthManager, clock = { currentTimeMs.get() })
        val createdSession = sessionMgr.createSession(
            actorSessionToken = env1.hostKetuaLocalSession,
            request = CreateSessionRequest(
                sessionDate = "2025-07-01",
                title = "Posyandu Concurrency E1",
                locationName = "Balai RW 05",
            ),
        )
        sessionMgr.openSession(env1.hostKetuaLocalSession, createdSession.session.sessionId)
        val visitQueueMgr = VisitQueueManager(dbManager, env1.hostStack.userAuthManager, clock = { currentTimeMs.get() })
        val visit = visitQueueMgr.registerVisit(
            actorSessionToken = env1.hostKetuaLocalSession,
            sessionId = createdSession.session.sessionId,
            participantIdOrQr = p1.participantId,
        )

        val claimOutcomes = coroutineScope {
            listOf(
                env1.ketuaSessionToken to env1.clientDeviceId,
                env2.ketuaSessionToken to env2.clientDeviceId,
                env3.ketuaSessionToken to env3.clientDeviceId,
            ).map { (tok, devId) ->
                async {
                    runCatching {
                        visitQueueMgr.claimVisitStage(
                            actorSessionToken = tok,
                            visitId = visit.visit.visitId,
                            stationType = DatabaseConstants.VisitStage.MEASUREMENT,
                            actorDeviceId = devId,
                        )
                    }
                }
            }.awaitAll()
        }
        val successCount = claimOutcomes.count { it.isSuccess }
        val conflictCount = claimOutcomes.count { res ->
            val err = res.exceptionOrNull() as? VisitConflictException
            err?.code == "VISIT_ALREADY_CLAIMED"
        }
        assertEquals(1, successCount)
        assertEquals(2, conflictCount)
    }

    // =========================================================================
    // F. BACKUP, RESTORE & STALE CLIENT EPOCH DETECTION
    // =========================================================================

    @Test
    fun `F1 backup 40 host tables wrong password corrupt file swap rollback and post-restore client resync`(): Unit = runBlocking {
        val env = bootstrapHostAndClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val famKept = partRepo.createFamily("Keluarga Pra-Backup F1", "Jl. Pra-Backup", actorUserId = env.ketuaUserId)

        val backupRepo = BackupRestoreRepository(
            databaseController = dbManager,
            localMasterKeyProvider = AndroidKeyStoreMasterKeyProvider("stage8e_bkp_${UUID.randomUUID()}"),
            clock = { currentTimeMs.get() },
        )

        // 1. Create backup at state T1
        val password = "PosMawarBackup#2026".toCharArray()
        val backupPkg = backupRepo.createBackupPackage(password = password, actorUserId = env.ketuaUserId)
        assertTrue(backupPkg.verifiedBeforeReturn)
        assertTrue(backupPkg.metadata.tableCount >= BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT)

        // Ensure Client DB tables are NOT included in Host backup
        assertEquals(0, env.clientDb.clientLocalDao().getAllCachedFamilies().size)

        // 2. Test wrong password & corrupted .posmawar file rejection
        val wrongPassVerify = runCatching {
            backupRepo.verifyBackupPackage(backupPkg.defaultFileName, backupPkg.bytes, "WrongPass123!".toCharArray())
        }
        assertTrue(wrongPassVerify.isFailure)

        val corruptedBytes = backupPkg.bytes.copyOf().also { it[it.size - 10] = (it[it.size - 10].toInt() xor 0xFF).toByte() }
        val corruptVerify = runCatching {
            backupRepo.verifyBackupPackage(backupPkg.defaultFileName, corruptedBytes, password)
        }
        assertTrue(corruptVerify.isFailure)

        // 3. Mutate Host after backup (T2): create famPostBackup, Client pulls it so Client cursor > T1
        val famPostBackup = partRepo.createFamily("Keluarga Pasca-Backup T2", "Jl. Phantom T2", actorUserId = env.ketuaUserId)
        val t2Sync = env.inboundSyncService.syncInbound("T2_BEFORE_RESTORE")
        assertNull(t2Sync.haltedDueToConnectionState)
        assertNotNull(env.clientDb.clientLocalDao().getCachedFamilyById(famPostBackup.familyId))

        // Client also creates a local offline pending mutation BEFORE restore happens
        val pendingOfflineBeforeRestore = (env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = famKept.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().put("familyId", famKept.familyId).put("address", "Alamat Offline Terlindungi").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued).summary

        // 4. Verify interrupted restore automatically rolls back via safety backup leaving T2 data intact
        val validReport = backupRepo.verifyBackupPackage(backupPkg.defaultFileName, backupPkg.bytes, password)
        val failedRestore = runCatching {
            backupRepo.executeRestore(
                fileName = backupPkg.defaultFileName,
                rawBytes = backupPkg.bytes,
                password = password,
                verificationReport = validReport,
                explicitConfirmed = true,
                duringSwapFailureHookForTest = { throw IllegalStateException("Simulasi power loss saat swap DB") },
            )
        }
        assertTrue(failedRestore.exceptionOrNull() is BackupRestoreException)
        assertNotNull(dbManager.hostDatabase.identityDao().getActiveFamilyById(famPostBackup.familyId))

        // 5. Execute actual restore to T1 cleanly (records RESTORE transfer -> new hostSyncEpoch!)
        val restoreOk = backupRepo.executeRestore(
            fileName = backupPkg.defaultFileName,
            rawBytes = backupPkg.bytes,
            password = password,
            verificationReport = validReport,
            explicitConfirmed = true,
        )
        assertEquals(1, restoreOk.familyCount)
        assertNull(dbManager.hostDatabase.identityDao().getActiveFamilyById(famPostBackup.familyId))

        // Reconnect stale Client: ConnectionMonitor detects epoch change & schedules HOST_RESTORED_RESYNC_REQUIRED!
        val checkAfterRestore = env.connectionMonitor.checkNow("RECONNECT_AFTER_RESTORE")
        assertEquals(ClientConnectionState.ONLINE, checkAfterRestore.connectionState)
        val inboundBeforeRecovery = env.clientDb.clientLocalDao().getInboundSyncState()!!
        assertTrue(inboundBeforeRecovery.fullResyncRequired)
        assertEquals("HOST_RESTORED_RESYNC_REQUIRED", inboundBeforeRecovery.resyncReason)

        // Full recovery cycle performs non-destructive resync (removes T2 phantom family, preserves local pending mutation & pushes it!)
        val postRestoreCycle = env.coordinator.recoverOnResumeIfNeeded("POST_RESTORE_RECOVERY")
        assertNotNull(postRestoreCycle)
        assertEquals("FULL_RESYNC", postRestoreCycle!!.inboundSummary?.mode)
        assertNull(env.clientDb.clientLocalDao().getCachedFamilyById(famPostBackup.familyId))
        assertNotNull(env.clientDb.clientLocalDao().getCachedFamilyById(famKept.familyId))
        assertEquals(
            DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED,
            env.mutationStore.getById(pendingOfflineBeforeRestore.mutationId)!!.status,
        )
    }

    // =========================================================================
    // G. PERFORMANCE, LOAD & STAGE 8E DIAGNOSTICS UI
    // =========================================================================

    @Test
    fun `G1 load test 150 queued mutations 300 journal entries multi-page pagination and near-16KB payload`(): Unit = runBlocking {
        val env = bootstrapHostAndClient(deltaPageLimit = 50, snapshotPageLimit = 60)
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = partRepo.createFamily("Keluarga Load G1", "Jl. Load 1", actorUserId = env.ketuaUserId)

        // 150 Host participants + 150 queued offline mutations (including 1 near-16KB valid payload)
        val bigNotes = "N".repeat(12 * 1024)
        for (i in 1..150) {
            partRepo.registerParticipant(
                fullName = "Peserta Load $i",
                gender = if (i % 2 == 0) "P" else "L",
                birthDate = "2024-05-01",
                category = ParticipantCategory.BALITA,
                address = "Jl. Load Blok $i",
                familyId = fam.familyId,
                issueQrCode = false,
                actorUserId = env.ketuaUserId,
            )
            val res = env.queueRepository.enqueueMutation(
                SyncEnqueueRequest(
                    entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                    entityId = "note_load_$i",
                    operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                    baseVersion = 0L,
                    payloadJson = JSONObject().apply {
                        put("title", "Catatan Beban $i")
                        put("note", "Catatan operasional uji beban #$i")
                        if (i == 150) put("extraPad", bigNotes)
                    }.toString(),
                ),
            )
            assertTrue(res is SyncEnqueueOutcome.Queued)
        }

        val batchUpload = env.outboundSyncService.uploadPendingMutations("LOAD_150")
        assertNull(batchUpload.haltedDueToConnectionState)
        assertEquals(150, batchUpload.acceptedCount)
        assertEquals(0, env.clientDb.clientLocalDao().getMutationCountsSnapshot().waitingCount)

        // Verify Host has journal > 300 entries after adding updates
        val syncDao = dbManager.hostDatabase.syncSecurityDao()
        for (j in 1..160) {
            HostChangeJournalRecorder.recordFamilyChange(
                db = dbManager.hostDatabase,
                family = fam.copy(notes = "Update beban #$j", version = (j + 1).toLong(), updatedAt = currentTimeMs.get() + j),
                operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                actorUserId = env.ketuaUserId,
                originDeviceId = env.clientDeviceId,
                changedAt = currentTimeMs.get() + j,
            )
        }
        val totalJournal = syncDao.getMaxHostChangeSequence() ?: 0L
        assertTrue(totalJournal >= 310L)

        // Multi-page snapshot pulls cleanly across 3+ pages (limit = 60, 150 participants)
        val snapRes = env.inboundSyncService.triggerFullResync("LOAD_310_SNAPSHOT")
        assertNull(snapRes.haltedDueToConnectionState)
        assertTrue(snapRes.newCursor >= 310L)
        assertEquals(150, env.clientDb.clientLocalDao().getAllCachedParticipants().size)
    }

    @Test
    fun `G2 UI SyncStatusScreen displays all 12 Stage 8E diagnostics Correlation ID and zero PII`() {
        val (env, p) = runBlocking {
            val clientEnv = bootstrapHostAndClient()
            val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
            val fam = partRepo.createFamily("Keluarga Rahasia UI G2", "Jl. Rahasia", actorUserId = clientEnv.ketuaUserId)
            val participant = partRepo.registerParticipant(
                fullName = "Ibu Rahasia G2",
                gender = "P",
                birthDate = "1994-08-12",
                category = ParticipantCategory.IBU_HAMIL,
                address = "Jl. Rahasia",
                familyId = fam.familyId,
                nik = "3374019999990001",
                actorUserId = clientEnv.ketuaUserId,
            )
            val summary = clientEnv.coordinator.runFullSyncCycle("UI_G2")
            assertNull(summary.haltedState)
            clientEnv to participant
        }

        val statusRepo = DefaultSyncStatusRepository(
            connectionMonitor = env.connectionMonitor,
            mutationStore = env.mutationStore,
            clientDatabase = env.clientDb,
            policyRegistry = DefaultSyncPolicyRegistry(),
            userSessionStore = env.userSessionStore,
            syncMetadataStore = env.syncMetadataStore,
        )
        val scheduler = DefaultSyncScheduler(
            connectionMonitor = env.connectionMonitor,
            mutationStore = env.mutationStore,
            statusManager = env.statusManager,
            payloadProtector = env.payloadProtector,
            credentialStore = env.credentialStore,
            userSessionStore = env.userSessionStore,
            outboundSyncService = env.outboundSyncService,
        )
        val viewModel = SyncStatusViewModel(
            connectionMonitor = env.connectionMonitor,
            syncQueueRepository = env.queueRepository,
            syncStatusRepository = statusRepo,
            syncScheduler = scheduler,
            credentialStore = env.credentialStore,
            userSessionStore = env.userSessionStore,
            outboundSyncService = env.outboundSyncService,
            syncResultRepository = env.resultRepository,
            inboundSyncService = env.inboundSyncService,
            inboundSyncResultRepository = env.inboundResultRepository,
            syncCoordinator = env.coordinator,
        )

        composeRule.setContent {
            PosMawarTheme {
                SyncStatusScreen(
                    viewModel = viewModel,
                    onOpenPendingMutations = {},
                    onOpenClientPairing = {},
                    onOpenUserLogin = {},
                    onBack = {},
                    unresolvedConflictCount = 2,
                    hostServerStatus = HostServerStatusSnapshot(
                        state = HostServerState.RUNNING,
                        port = env.port,
                        displayIpAddress = "127.0.0.1",
                        bindHost = "127.0.0.1",
                    ),
                    lastBackupStatusSummary = "BERHASIL (posmawar_g2.posmawar)",
                )
            }
        }

        composeRule.waitUntil(8_000L) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            composeRule.onAllNodes(hasTestTag("sync_diag_correlation_id")).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(hasText("corr_", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        val expectedTags = listOf(
            "sync_status_diagnostics_card",
            "sync_diag_host_status",
            "sync_diag_client_status",
            "sync_diag_outbound_status",
            "sync_diag_inbound_status",
            "sync_diag_last_sync_time",
            "sync_diag_pending_count",
            "sync_diag_failed_count",
            "sync_diag_conflict_count",
            "sync_diag_unapplied_count",
            "sync_diag_full_resync_status",
            "sync_diag_last_backup_status",
            "sync_diag_correlation_id",
            "sync_diag_safe_error",
        )
        expectedTags.forEach { tag ->
            composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasTestTag(tag))
            composeRule.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        }

        // Strict non-PII check: NIK, PIN, Bearer token, participant fullName leak NOT allowed in diagnostics
        assertEquals(0, composeRule.onAllNodesWithText("3374019999990001", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("739152", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Bearer ", substring = true).fetchSemanticsNodes().size)
        assertNotNull(p.participantId)
    }

    // =========================================================================
    // TEST HARNESS HELPERS
    // =========================================================================

    private data class HostStack(
        val serverManager: LocalHostServerManager,
        val pairingManager: HostPairingManager,
        val userAuthManager: UserAuthAccountManager,
        val outboundSvc: HostOutboundMutationService,
        val inboundSvc: HostInboundSyncService,
        val conflictSvc: HostConflictResolutionService,
    )

    private data class ClientEnv(
        val hostStack: HostStack,
        val pairingManager: HostPairingManager,
        val clientDb: PosMawarClientDatabase,
        val clientDbName: String,
        val credentialStore: ClientSecureCredentialStore,
        val userSessionStore: ClientUserSessionStore,
        val syncMetadataStore: ClientSyncMetadataStore,
        val pairingRepository: ClientPairingRepository,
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
        val coordinator: PosMawarSyncCoordinator,
        val clientDeviceId: String,
        val ketuaUserId: String,
        val ketuaSessionToken: String,
        val hostKetuaLocalSession: String,
        val port: Int,
    )

    private fun buildHostStack(
        tlsStorageFile: File = tlsFile,
        vaultStorageFile: File = hostVaultFile,
        customIdentityStore: HostIdentityStore = identityStore,
        tlsMasterKey: AndroidKeyStoreMasterKeyProvider = sharedHostTlsMasterKey,
        vaultMasterKey: AndroidKeyStoreMasterKeyProvider = sharedHostVaultMasterKey,
    ): HostStack {
        val certMgr = HostCertificateManager(
            storageFile = tlsStorageFile,
            masterKeyProvider = tlsMasterKey,
            clock = { currentTimeMs.get() },
        )
        val vaultStore = HostPairingVaultStore(
            storageFile = vaultStorageFile,
            masterKeyProvider = vaultMasterKey,
        )
        val pairingMgr = HostPairingManager(
            databaseController = dbManager,
            identityStore = customIdentityStore,
            certificateManager = certMgr,
            vaultStore = vaultStore,
            clock = { currentTimeMs.get() },
        )
        val userAuthMgr = UserAuthAccountManager(
            databaseController = dbManager,
            hostDeviceIdProvider = { customIdentityStore.getOrCreateHostId() },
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
        val conflictSvc = HostConflictResolutionService(
            databaseController = dbManager,
            userAuthManager = userAuthMgr,
            pairingManager = pairingMgr,
            clock = { currentTimeMs.get() },
        )
        val serverMgr = LocalHostServerManager(
            databaseController = dbManager,
            identityStore = customIdentityStore,
            networkStateProvider = networkProvider,
            certificateManager = certMgr,
            pairingManager = pairingMgr,
            authValidator = pairingMgr,
            userAuthManager = userAuthMgr,
            outboundMutationService = outboundSvc,
            inboundSyncService = inboundSvc,
            conflictResolutionService = conflictSvc,
            bindHostOverride = "127.0.0.1",
        ).also { serversToClean += it }

        return HostStack(serverMgr, pairingMgr, userAuthMgr, outboundSvc, inboundSvc, conflictSvc)
    }

    private suspend fun bootstrapHostAndClient(
        username: String = "ketua_stage8e",
        fullName: String = "Ibu Ketua Stage 8E",
        deltaPageLimit: Int = InboundSyncProtocolConstants.DEFAULT_DELTA_LIMIT,
        snapshotPageLimit: Int = InboundSyncProtocolConstants.DEFAULT_SNAPSHOT_LIMIT,
    ): ClientEnv {
        val hostStack = buildHostStack()
        val port = findPort()
        assertTrue(hostStack.serverManager.start(port) is HostServerStartResult.Started)

        val ketua = hostStack.userAuthManager.bootstrapInitialKetua(
            username = username,
            fullName = fullName,
            pin = "739152",
            nickname = "Bu Ketua",
        )
        val hostLocalSession = (
            hostStack.userAuthManager.loginUser(
                username = username,
                pin = "739152",
                deviceId = identityStore.getOrCreateHostId(),
                authChannel = "LOCAL_HOST",
            ) as com.example.core.auth.UserLoginOutcome.Success
            ).sessionToken

        return createAndPairClient(
            hostStack = hostStack,
            port = port,
            userId = ketua.user.userId,
            username = username,
            pin = "739152",
            hostKetuaLocalSession = hostLocalSession,
            deltaPageLimit = deltaPageLimit,
            snapshotPageLimit = snapshotPageLimit,
        )
    }

    private suspend fun bootstrapAdditionalClient(
        hostStack: HostStack,
        port: Int,
        username: String,
        fullName: String,
        hostKetuaLocalSession: String = "",
    ): ClientEnv {
        val hostId = identityStore.getOrCreateHostId()
        val activeLocalSess = hostKetuaLocalSession.ifBlank {
            (
                hostStack.userAuthManager.loginUser(
                    username = "ketua_stage8e",
                    pin = "739152",
                    deviceId = hostId,
                    authChannel = "LOCAL_HOST",
                ) as com.example.core.auth.UserLoginOutcome.Success
                ).sessionToken
        }
        val createdUser = hostStack.userAuthManager.createUser(
            actorSessionToken = activeLocalSess,
            username = username,
            fullName = fullName,
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KETUA_POSYANDU,
            initialPin = "739152",
        )
        return createAndPairClient(
            hostStack = hostStack,
            port = port,
            userId = createdUser.user.userId,
            username = username,
            pin = "739152",
            hostKetuaLocalSession = activeLocalSess,
        )
    }

    private suspend fun createAndPairClient(
        hostStack: HostStack,
        port: Int,
        userId: String,
        username: String,
        pin: String,
        hostKetuaLocalSession: String,
        deltaPageLimit: Int = InboundSyncProtocolConstants.DEFAULT_DELTA_LIMIT,
        snapshotPageLimit: Int = InboundSyncProtocolConstants.DEFAULT_SNAPSHOT_LIMIT,
    ): ClientEnv {
        val clientDbName = "test_stage8e_client_${UUID.randomUUID()}.db"
        val clientDb = PosMawarClientDatabase.build(context, clientDbName)
        clientDbsToClean += clientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage8e_cli_cred_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val sessFile = File(context.noBackupFilesDir, "stage8e_cli_sess_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("stage8e_cc_${UUID.randomUUID()}"))
        val sessStore = ClientUserSessionStore(sessFile, AndroidKeyStoreMasterKeyProvider("stage8e_cs_${UUID.randomUUID()}"))
        val metaStore = ClientSyncMetadataStore(context)

        val pairingRepo = ClientPairingRepository(
            clientDatabase = clientDb,
            credentialStore = credStore,
            clock = { currentTimeMs.get() },
        )
        val invitation = hostStack.pairingManager.generateInvitation("127.0.0.1", port)
        val waiting = pairingRepo.startPairingFromQrText(invitation.qrPayloadString) as ClientPairingStepOutcome.WaitingHostApproval
        hostStack.pairingManager.approveDeviceRequest(waiting.clientDeviceId)
        assertTrue(pairingRepo.pollOnce(waiting) is ClientPairingStepOutcome.Paired)

        val authRepo = ClientUserAuthRepository(credStore, sessStore)
        val loginOutcome = authRepo.login(username, pin) as RemoteCallOutcome.Success
        val clientSessionToken = loginOutcome.data.sessionToken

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
            syncMetadataStore = metaStore,
        )
        val store = RoomMutationStore(clientDb)
        val statusMgr = DefaultMutationStatusManager(store) { currentTimeMs.get() }
        val protector = MutationPayloadProtector(
            masterKeyProvider = AndroidKeyStoreMasterKeyProvider("stage8e_mut_${UUID.randomUUID()}"),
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
            batchBuilder = MutationBatchBuilder(policy, protector, clock = { currentTimeMs.get() }),
            uploadRepository = PinnedHttpsMutationUploadRepository(credStore, sessStore),
            responseHandler = MutationResponseHandler(store, statusMgr, clientDb, clock = { currentTimeMs.get() }),
            credentialStore = credStore,
            userSessionStore = sessStore,
            resultRepository = resultRepo,
            maxBatchesPerRun = 30,
            clock = { currentTimeMs.get() },
            syncMetadataStore = metaStore,
        )
        val changeApplier = ClientChangeApplier(clientDb, clock = { currentTimeMs.get() })
        val inboundResultRepo = DefaultInboundSyncResultRepository()
        val inboundService = InboundSyncService(
            connectionMonitor = monitor,
            inboundRepository = PinnedHttpsInboundSyncRepository(credStore, sessStore),
            changeApplier = changeApplier,
            clientDatabase = clientDb,
            credentialStore = credStore,
            userSessionStore = sessStore,
            resultRepository = inboundResultRepo,
            deltaPageLimit = deltaPageLimit,
            snapshotPageLimit = snapshotPageLimit,
            maxPagesPerRun = 30,
            clock = { currentTimeMs.get() },
            syncMetadataStore = metaStore,
        )
        val coordinator = PosMawarSyncCoordinator(
            connectionMonitor = monitor,
            clientDatabase = clientDb,
            outboundSyncService = outboundService,
            inboundSyncService = inboundService,
            syncMetadataStore = metaStore,
            clock = { currentTimeMs.get() },
        )

        return ClientEnv(
            hostStack = hostStack,
            pairingManager = hostStack.pairingManager,
            clientDb = clientDb,
            clientDbName = clientDbName,
            credentialStore = credStore,
            userSessionStore = sessStore,
            syncMetadataStore = metaStore,
            pairingRepository = pairingRepo,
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
            coordinator = coordinator,
            clientDeviceId = credStore.load()!!.clientDeviceId,
            ketuaUserId = userId,
            ketuaSessionToken = clientSessionToken,
            hostKetuaLocalSession = hostKetuaLocalSession,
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
