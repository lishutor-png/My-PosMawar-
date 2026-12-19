package com.example

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import com.example.core.pairing.ClientPairingRepository
import com.example.core.pairing.ClientPairingStepOutcome
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.HostPairingVaultStore
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.core.sync.BatchHostOutcome
import com.example.core.sync.ClientConnectionState
import com.example.core.sync.DefaultConnectionMonitor
import com.example.core.sync.DefaultMutationStatusManager
import com.example.core.sync.DefaultSyncPolicyRegistry
import com.example.core.sync.DefaultSyncQueueRepository
import com.example.core.sync.DefaultSyncResultRepository
import com.example.core.sync.DefaultSyncScheduler
import com.example.core.sync.DefaultSyncStatusRepository
import com.example.core.sync.HostMutationResponseStatus
import com.example.core.sync.HostOutboundMutationService
import com.example.core.sync.MutationBatchBuilder
import com.example.core.sync.MutationPayloadProtector
import com.example.core.sync.MutationResponseHandler
import com.example.core.sync.OutboundBatchResponse
import com.example.core.sync.OutboundMutationBatchRequest
import com.example.core.sync.OutboundMutationWireItem
import com.example.core.sync.OutboundSyncBatchConstants
import com.example.core.sync.OutboundSyncProtocolCodec
import com.example.core.sync.OutboundSyncService
import com.example.core.sync.PinnedHttpsHostConnectivityChecker
import com.example.core.sync.PinnedHttpsMutationUploadRepository
import com.example.core.sync.RoomMutationStore
import com.example.core.sync.SafeSyncLogSanitizer
import com.example.core.sync.SyncEnqueueOutcome
import com.example.core.sync.SyncEnqueueRequest
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.ui.screens.MutationDetailScreen
import com.example.ui.screens.PendingMutationListScreen
import com.example.ui.screens.SyncStatusScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.SyncStatusViewModel
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class PosMawarStage8BOutboundSyncTest {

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

        hostDbName = "test_stage8b_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage8b_tls_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        hostVaultFile = File(context.noBackupFilesDir, "stage8b_hv_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage8b_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage8b_hv_${UUID.randomUUID()}")
        currentTimeMs = AtomicLong(1_790_000_000_000L)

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
    // 1. END-TO-END ALLOWLISTED CLIENT -> HOST SYNC VIA PINNED HTTPS
    // -----------------------------------------------------------------------------------------

    @Test
    fun `01 sinkronisasi end to end mutasi allowlist melalui HTTPS pinned berhasil ACKNOWLEDGE dan persisten di Host`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        seedParticipantAndFamilyOnHost(env)

        val qNote = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_ops_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"title":"Persiapan Meja Layanan","note":"Stok PMT dan timbangan bayi lengkap"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        val qParticipant = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "psr_sync_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Jl. Mawar Baru No. 88","guardianName":"Ibu Siti Aminah","registrationNote":"Alamat diperbarui saat kunjungan lapangan"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        val qFamily = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = "fam_sync_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Jl. Melati RT 03","rt":"003","rw":"RW 04","notes":"Rumah dekat balai RW"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        val summary = env.outboundSyncService.uploadPendingMutations("E2E_TEST")
        assertNull(summary.haltedDueToConnectionState)
        assertEquals(3, summary.evaluatedCount)
        assertEquals(3, summary.acceptedCount)
        assertEquals(0, summary.rejectedCount)
        assertEquals(0, summary.conflictCount)
        assertEquals(0, summary.retryableCount)

        // Verifikasi status Client berubah ke ACKNOWLEDGED dengan hostTransactionId & lastSyncEpochMs
        listOf(qNote, qParticipant, qFamily).forEach { q ->
            val row = env.mutationStore.getById(q.mutationId)!!
            assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, row.status)
            assertNotNull(row.hostTransactionId)
            assertNotNull(row.acknowledgedAtHost)
        }
        val devState = env.clientDb.clientLocalDao().getClientDeviceState()!!
        assertNotNull(devState.lastSyncEpochMs)

        // Verifikasi perubahan benar-benar tersimpan atomik di Host DB
        val updatedParticipant = dbManager.hostDatabase.identityDao().getActiveParticipantById("psr_sync_001")!!
        assertEquals("Jl. Mawar Baru No. 88", updatedParticipant.address)
        assertEquals("Ibu Siti Aminah", updatedParticipant.guardianName)
        assertEquals(2L, updatedParticipant.version)
        assertEquals(env.ketuaUserId, updatedParticipant.updatedByUserId)

        val updatedFamily = dbManager.hostDatabase.identityDao().getActiveFamilyById("fam_sync_001")!!
        assertEquals("Jl. Melati RT 03", updatedFamily.address)
        assertEquals("003", updatedFamily.rt)
        assertEquals(2L, updatedFamily.version)

        // Verifikasi catatan idempotency_keys, sync_queue, & audit_logs Host
        val hostSyncDao = dbManager.hostDatabase.syncSecurityDao()
        assertNotNull(hostSyncDao.findIdempotencyKey(qParticipant.idempotencyKey))
        val hostQueueRow = hostSyncDao.findSyncQueueById("mut_${env.clientDeviceId}_${qParticipant.mutationId}")!!
        assertEquals(DatabaseConstants.SyncStatus.SYNCED, hostQueueRow.status)
        assertEquals("INBOUND:${DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT}", hostQueueRow.operationType)
        val audits = hostSyncDao.getAuditLogsForRecord("participants", "psr_sync_001")
        assertTrue(audits.any { it.action == DatabaseConstants.AuditAction.SYNC_PARTICIPANT_DRAFT_APPLIED })
    }

    // -----------------------------------------------------------------------------------------
    // 2. ALLOWLIST & PAYLOAD TAMPERING ENFORCEMENT (CLIENT + HOST)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `02 allowlist menolak operasi klinis online only uji lokal dan manipulasi field sensitif baik di Client maupun Host`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        seedParticipantAndFamilyOnHost(env)

        // A. Client menolak enqueue NIK/kategori/KK & operasi terlarang
        val clinicalBlocked = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "MEASUREMENT",
                entityId = "msr_1",
                operationType = DefaultSyncPolicyRegistry.OP_CLINICAL_MEASUREMENT_SUBMIT,
                baseVersion = 1L,
                payloadJson = """{"weightKg":11.2}""",
            ),
        )
        assertTrue(clinicalBlocked is SyncEnqueueOutcome.BlockedByPolicy)

        val nikTamperEnqueue = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "psr_sync_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Jl. Baru","nik":"3374010101010001"}""",
            ),
        )
        assertTrue(nikTamperEnqueue is SyncEnqueueOutcome.ValidationFailed)

        // B. Host juga tetap default-deny meski ada Client nakal yang mengirim langsung via API batch
        val rogueItems = listOf(
            buildDirectWireItem(
                actorUserId = env.ketuaUserId,
                seq = 1L,
                entityType = "VISIT",
                entityId = "vis_1",
                op = DefaultSyncPolicyRegistry.OP_SESSION_CLOSE,
                payload = JSONObject("""{"note":"tutup paksa"}"""),
            ),
            buildDirectWireItem(
                actorUserId = env.ketuaUserId,
                seq = 2L,
                entityType = "TEST",
                entityId = "tst_1",
                op = "FOUNDATION_TEST_MUTATION",
                payload = JSONObject("""{"note":"uji lokal tidak boleh naik ke host"}"""),
            ),
            buildDirectWireItem(
                actorUserId = env.ketuaUserId,
                seq = 3L,
                entityType = "UNKNOWN_OP_ENTITY",
                entityId = "unk_1",
                op = "DROP_ALL_RECORDS",
                payload = JSONObject("""{"note":"serangan"}"""),
            ),
            buildDirectWireItem(
                actorUserId = env.ketuaUserId,
                seq = 4L,
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "psr_sync_001",
                op = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                payload = JSONObject("""{"address":"Jl. Valid","primaryCategory":"LANSIA"}"""),
            ),
            buildDirectWireItem(
                actorUserId = env.ketuaUserId,
                seq = 5L,
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = "fam_sync_001",
                op = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                payload = JSONObject("""{"address":"Jl. Valid","familyCardNumber":"3374999999990001"}"""),
            ),
        )

        val outcome = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = OutboundMutationBatchRequest(
                batchId = "batch_rogue_1",
                clientDeviceId = env.clientDeviceId,
                mutations = rogueItems,
            ),
        ) as BatchHostOutcome.Processed

        assertEquals(5, outcome.response.results.size)
        assertTrue(outcome.response.results.all { it.status == HostMutationResponseStatus.REJECTED })

        // Data peserta & keluarga di Host tetap utuh v1
        assertEquals(1L, dbManager.hostDatabase.identityDao().getActiveParticipantById("psr_sync_001")!!.version)
        assertEquals(1L, dbManager.hostDatabase.identityDao().getActiveFamilyById("fam_sync_001")!!.version)
    }

    // -----------------------------------------------------------------------------------------
    // 3. STRONG IDEMPOTENCY (REPLAY -> ALREADY_APPLIED, PAYLOAD MISMATCH -> REJECTED)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `03 idempotency kuat mengembalikan ALREADY_APPLIED saat replay identik dan REJECTED jika isi payload berbeda`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        seedParticipantAndFamilyOnHost(env)

        val sharedIdemKey = "idem_strong_001"
        val firstItem = OutboundMutationWireItem(
            mutationId = "mut_idem_1",
            idempotencyKey = sharedIdemKey,
            sequenceNumber = 1L,
            entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
            entityId = "psr_sync_001",
            operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
            baseVersion = 1L,
            payloadVersion = 1,
            payload = JSONObject("""{"address":"Jl. Idempoten 10","guardianName":"Bapak Budi"}"""),
            actorUserId = env.ketuaUserId,
            createdAtClient = currentTimeMs.get(),
        )

        val firstRes = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = OutboundMutationBatchRequest("b_idem_1", env.clientDeviceId, listOf(firstItem)),
        ) as BatchHostOutcome.Processed
        assertEquals(HostMutationResponseStatus.ACCEPTED, firstRes.response.results.single().status)
        val originalTrxId = firstRes.response.results.single().hostTransactionId!!

        // Replay dengan urutan key JSON berbeda namun kanonis identik -> ALREADY_APPLIED (tidak menaikkan versi lagi ke v3!)
        val replayCanonical = firstItem.copy(
            payload = JSONObject("""{"guardianName":"Bapak Budi","address":"Jl. Idempoten 10"}"""),
        )
        val replayRes = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = OutboundMutationBatchRequest("b_idem_2", env.clientDeviceId, listOf(replayCanonical)),
        ) as BatchHostOutcome.Processed
        val replayItem = replayRes.response.results.single()
        assertEquals(HostMutationResponseStatus.ALREADY_APPLIED, replayItem.status)
        assertEquals(originalTrxId, replayItem.hostTransactionId)
        assertEquals(2L, dbManager.hostDatabase.identityDao().getActiveParticipantById("psr_sync_001")!!.version)

        // Reuse idempotency_key yang sama tetapi payload berbeda -> REJECTED(IDEMPOTENCY_PAYLOAD_MISMATCH)
        val alteredPayload = firstItem.copy(
            mutationId = "mut_idem_tamper",
            sequenceNumber = 2L,
            payload = JSONObject("""{"address":"Jl. Berbeda 99","guardianName":"Bapak Budi"}"""),
        )
        val mismatchRes = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = OutboundMutationBatchRequest("b_idem_3", env.clientDeviceId, listOf(alteredPayload)),
        ) as BatchHostOutcome.Processed
        assertEquals(HostMutationResponseStatus.REJECTED, mismatchRes.response.results.single().status)
        assertEquals("IDEMPOTENCY_PAYLOAD_MISMATCH", mismatchRes.response.results.single().errorCode)
        assertEquals("Jl. Idempoten 10", dbManager.hostDatabase.identityDao().getActiveParticipantById("psr_sync_001")!!.address)
    }

    // -----------------------------------------------------------------------------------------
    // 4. OPTIMISTIC CONCURRENCY CONFLICT & PRESERVATION
    // -----------------------------------------------------------------------------------------

    @Test
    fun `04 konflik base_version usang menghasilkan status CONFLICT dan mutasi tetap dipertahankan untuk audit`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        seedParticipantAndFamilyOnHost(env)

        // Simulasikan Client masih mencatat baseVersion=1 saat Host sudah memperbarui peserta ke version=2
        val hostPart = dbManager.hostDatabase.identityDao().getActiveParticipantById("psr_sync_001")!!
        dbManager.hostDatabase.identityDao().updateParticipantSafe(
            hostPart.copy(address = "Jl. Resmi Terbaru v2", version = 2L, updatedAt = currentTimeMs.get() + 100L),
        )

        val queued = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "psr_sync_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Jl. Draf Lama Client"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        val summary = env.outboundSyncService.uploadPendingMutations("CONFLICT_TEST")
        assertEquals(1, summary.conflictCount)
        assertEquals(0, summary.acceptedCount)

        val clientRow = env.mutationStore.getById(queued.mutationId)!!
        assertEquals(DatabaseConstants.ClientMutationStatus.CONFLICT, clientRow.status)
        assertEquals("VERSION_CONFLICT", clientRow.lastErrorCode)

        // Host tidak tertimpa dan mencatat audit konflik
        val afterHost = dbManager.hostDatabase.identityDao().getActiveParticipantById("psr_sync_001")!!
        assertEquals("Jl. Resmi Terbaru v2", afterHost.address)
        assertEquals(2L, afterHost.version)

        val conflictAudits = dbManager.hostDatabase.syncSecurityDao().getAuditLogsForRecord("sync_inbound", queued.mutationId)
        assertTrue(conflictAudits.any { it.action == DatabaseConstants.AuditAction.SYNC_MUTATION_CONFLICT })
    }

    // -----------------------------------------------------------------------------------------
    // 5. MIXED BATCH (VALID + CONFLICT + INVALID) ATOMIC PER ITEM
    // -----------------------------------------------------------------------------------------

    @Test
    fun `05 batch campuran memproses item sah menjadi ACKNOWLEDGED dan mengisolasi item konflik atau ditolak tanpa merusak batch`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        seedParticipantAndFamilyOnHost(env)

        // Item 1: Draf catatan operasional sah
        val qValidNote = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_mixed_ok",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Draf catatan campuran valid"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Item 2: Pembaruan peserta dengan baseVersion usang (Host sudah v2) -> CONFLICT
        val hostPart = dbManager.hostDatabase.identityDao().getActiveParticipantById("psr_sync_001")!!
        dbManager.hostDatabase.identityDao().updateParticipantSafe(hostPart.copy(version = 2L))
        val qConflictPart = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "psr_sync_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Alamat bentrok"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Item 3: Pembaruan keluarga dengan entityId fiktif -> REJECTED(ENTITY_NOT_FOUND)
        val qMissingFamily = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_FAMILY,
                entityId = "fam_tidak_ada",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Alamat tidak ada"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        val summary = env.outboundSyncService.uploadPendingMutations("MIXED_BATCH")
        assertEquals(3, summary.evaluatedCount)
        assertEquals(1, summary.acceptedCount)
        assertEquals(1, summary.conflictCount)
        assertEquals(1, summary.rejectedCount)

        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env.mutationStore.getById(qValidNote.mutationId)!!.status)
        assertEquals(DatabaseConstants.ClientMutationStatus.CONFLICT, env.mutationStore.getById(qConflictPart.mutationId)!!.status)
        assertEquals(DatabaseConstants.ClientMutationStatus.REJECTED, env.mutationStore.getById(qMissingFamily.mutationId)!!.status)
        assertEquals("ENTITY_NOT_FOUND", env.mutationStore.getById(qMissingFamily.mutationId)!!.lastErrorCode)
    }

    // -----------------------------------------------------------------------------------------
    // 6. SEQUENCE GAP, DEPENDENCY ORDERING & OUT-OF-ORDER INDEPENDENT NOTES
    // -----------------------------------------------------------------------------------------

    @Test
    fun `06 urutan sequence dependensi dan gap ditahan RETRYABLE lalu sukses setelah prasyarat selesai sedangkan catatan independen boleh mendahului`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        seedParticipantAndFamilyOnHost(env)

        // A. Kirim catatan seq #2 terlebih dahulu tanpa #1 -> Host menerima karena note independen
        val indepNote = buildDirectWireItem(
            actorUserId = env.ketuaUserId,
            seq = 2L,
            entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
            entityId = "note_indep_seq2",
            op = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
            payload = JSONObject("""{"note":"Catatan independen tanpa dependensi"}"""),
        )
        val resIndep = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = OutboundMutationBatchRequest("b_seq_1", env.clientDeviceId, listOf(indepNote)),
        ) as BatchHostOutcome.Processed
        assertEquals(HostMutationResponseStatus.ACCEPTED, resIndep.response.results.single().status)
        val hostLogs = dbManager.hostDatabase.syncSecurityDao().observeRecentSyncLogs(20).first()
        assertTrue(hostLogs.any { it.message.contains("OUT_OF_ORDER_INDEPENDENT") })

        // B. Kirim mutasi peserta seq #5 yang bergantung pada seq #4 -> ditahan RETRYABLE
        val dependentDraft = OutboundMutationWireItem(
            mutationId = "mut_dep_5",
            idempotencyKey = "idem_dep_5",
            sequenceNumber = 5L,
            entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
            entityId = "psr_sync_001",
            operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
            baseVersion = 2L,
            payloadVersion = 1,
            payload = JSONObject("""{"address":"Alamat Tahap 2"}"""),
            actorUserId = env.ketuaUserId,
            createdAtClient = currentTimeMs.get(),
            dependsOnMutationId = "mut_dep_4",
            dependsOnSequenceNumber = 4L,
        )
        val resDepEarly = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = OutboundMutationBatchRequest("b_seq_2", env.clientDeviceId, listOf(dependentDraft)),
        ) as BatchHostOutcome.Processed
        assertEquals(HostMutationResponseStatus.RETRYABLE, resDepEarly.response.results.single().status)
        assertEquals("DEPENDENCY_NOT_READY", resDepEarly.response.results.single().errorCode)
        assertNotNull(resDepEarly.response.results.single().retryAfterMs)

        // C. Kirim seq #1, #3, dan #4 terlebih dahulu (seq #1 & #3 catatan, seq #4 peserta v1->v2)
        val prereqItems = listOf(
            buildDirectWireItem(env.ketuaUserId, 1L, DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE, "n1", DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE, JSONObject("""{"note":"isi gap 1"}""")),
            buildDirectWireItem(env.ketuaUserId, 3L, DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE, "n3", DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE, JSONObject("""{"note":"isi gap 3"}""")),
            OutboundMutationWireItem(
                mutationId = "mut_dep_4",
                idempotencyKey = "idem_dep_4",
                sequenceNumber = 4L,
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "psr_sync_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadVersion = 1,
                payload = JSONObject("""{"address":"Alamat Tahap 1"}"""),
                actorUserId = env.ketuaUserId,
                createdAtClient = currentTimeMs.get(),
            ),
        )
        val resPrereq = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = OutboundMutationBatchRequest("b_seq_3", env.clientDeviceId, prereqItems),
        ) as BatchHostOutcome.Processed
        assertTrue(resPrereq.response.results.all { it.status == HostMutationResponseStatus.ACCEPTED })

        // D. Sekarang seq #5 dikirim ulang -> ACCEPTED dan versi peserta naik ke v3
        val resDepNow = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = OutboundMutationBatchRequest("b_seq_4", env.clientDeviceId, listOf(dependentDraft)),
        ) as BatchHostOutcome.Processed
        assertEquals(HostMutationResponseStatus.ACCEPTED, resDepNow.response.results.single().status)
        val finalPart = dbManager.hostDatabase.identityDao().getActiveParticipantById("psr_sync_001")!!
        assertEquals("Alamat Tahap 2", finalPart.address)
        assertEquals(3L, finalPart.version)
    }

    // -----------------------------------------------------------------------------------------
    // 7. TRANSACTIONAL ROLLBACK ATOMICITY ON MID-TRANSACTION FAILURE
    // -----------------------------------------------------------------------------------------

    @Test
    fun `07 kegagalan di tengah transaksi Host membatalkan mutasi gagal secara atomik tanpa data setengah jadi`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        seedParticipantAndFamilyOnHost(env)

        val q1 = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_tx_1",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Item transaksi pertama sukses"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        val q2 = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "psr_sync_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Alamat yang harus di-rollback"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        val shouldFail = AtomicBoolean(true)
        env.serverManager.outboundMutationService.beforeCommitHookForTesting = { item ->
            if (shouldFail.get() && item.mutationId == q2.mutationId) {
                throw IllegalStateException("Simulasi kegagalan disk sebelum commit")
            }
        }

        val summary1 = env.outboundSyncService.uploadPendingMutations("ROLLBACK_TEST")
        assertEquals(1, summary1.acceptedCount)
        assertEquals(1, summary1.retryableCount)

        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env.mutationStore.getById(q1.mutationId)!!.status)
        val q2AfterFail = env.mutationStore.getById(q2.mutationId)!!
        assertEquals(DatabaseConstants.ClientMutationStatus.RETRY_WAIT, q2AfterFail.status)
        assertEquals("HOST_TRANSACTION_ERROR", q2AfterFail.lastErrorCode)

        // Pastikan Host tidak menyimpan perubahan setengah jadi dari q2
        val partAfterRollback = dbManager.hostDatabase.identityDao().getActiveParticipantById("psr_sync_001")!!
        assertEquals(1L, partAfterRollback.version)
        assertNotEquals("Alamat yang harus di-rollback", partAfterRollback.address)
        assertNull(dbManager.hostDatabase.syncSecurityDao().findIdempotencyKey(q2.idempotencyKey))
        assertNull(dbManager.hostDatabase.syncSecurityDao().findSyncQueueById("mut_${env.clientDeviceId}_${q2.mutationId}"))

        // Matikan hook, majukan waktu melewati retry_after, lalu kirim ulang -> berhasil penuh
        shouldFail.set(false)
        currentTimeMs.addAndGet(10_000L)
        val summary2 = env.outboundSyncService.uploadPendingMutations("ROLLBACK_RECOVERY")
        assertEquals(1, summary2.acceptedCount)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env.mutationStore.getById(q2.mutationId)!!.status)
        assertEquals(2L, dbManager.hostDatabase.identityDao().getActiveParticipantById("psr_sync_001")!!.version)
    }

    // -----------------------------------------------------------------------------------------
    // 8. CRASH / INTERRUPTED SYNC RECOVERY FOR SYNCING MUTATIONS
    // -----------------------------------------------------------------------------------------

    @Test
    fun `08 pemulihan mutasi SYNCING yang terputus memverifikasi status ke Host sehingga tidak terjadi duplikasi`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        seedParticipantAndFamilyOnHost(env)

        // Mutasi A sudah sempat diterapkan Host sebelum aplikasi Client crash saat status SYNCING
        val qAppliedBeforeCrash = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_crash_applied",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Sudah masuk Host sebelum crash"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Mutasi B belum pernah mencapai Host saat Client crash di status SYNCING
        val qNeverReachedHost = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "psr_sync_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Jl. Pulih Dari Crash"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Simulasikan qAppliedBeforeCrash sudah diterima Host langsung
        val preApply = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = OutboundMutationBatchRequest(
                batchId = "batch_pre_crash",
                clientDeviceId = env.clientDeviceId,
                mutations = listOf(
                    OutboundMutationWireItem(
                        mutationId = qAppliedBeforeCrash.mutationId,
                        idempotencyKey = qAppliedBeforeCrash.idempotencyKey,
                        sequenceNumber = qAppliedBeforeCrash.sequenceNumber,
                        entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                        entityId = "note_crash_applied",
                        operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                        baseVersion = 1L,
                        payloadVersion = 1,
                        payload = JSONObject("""{"note":"Sudah masuk Host sebelum crash"}"""),
                        actorUserId = env.ketuaUserId,
                        createdAtClient = currentTimeMs.get(),
                    ),
                ),
            ),
        ) as BatchHostOutcome.Processed
        assertEquals(HostMutationResponseStatus.ACCEPTED, preApply.response.results.single().status)

        // Tandai kedua mutasi di Client sebagai SYNCING (simulasi crash setelah markSyncing)
        env.statusManager.markSyncing(qAppliedBeforeCrash.mutationId)
        env.statusManager.markSyncing(qNeverReachedHost.mutationId)

        // Jalankan uploadPendingMutations -> otomatis memulihkan keduanya
        val summary = env.outboundSyncService.uploadPendingMutations("CRASH_RECOVERY")
        assertEquals(1, summary.alreadyAppliedCount) // qAppliedBeforeCrash dipulihkan via lookup status
        assertEquals(1, summary.acceptedCount) // qNeverReachedHost dikembalikan ke RETRY_WAIT lalu langsung dikirim

        val rowA = env.mutationStore.getById(qAppliedBeforeCrash.mutationId)!!
        val rowB = env.mutationStore.getById(qNeverReachedHost.mutationId)!!
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, rowA.status)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, rowB.status)
        assertEquals("Jl. Pulih Dari Crash", dbManager.hostDatabase.identityDao().getActiveParticipantById("psr_sync_001")!!.address)
    }

    // -----------------------------------------------------------------------------------------
    // 9. AUTHENTICATION, IMPERSONATION & LIVE HOST RBAC REJECTION
    // -----------------------------------------------------------------------------------------

    @Test
    fun `09 autentikasi ganda anti impersonasi dan RBAC live Host memblokir akses ilegal tanpa menghapus antrean`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        seedParticipantAndFamilyOnHost(env)

        // Buat akun Kader Pendaftaran (memiliki PARTICIPANTS_EDIT secara default, akan diuji pencabutan live)
        val kaderCreated = env.userAuthManager.createUser(
            actorSessionToken = env.ketuaSessionToken,
            username = "kader_sync_rbac",
            fullName = "Kader Sinkronisasi",
            nickname = "Kader Sync",
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
            initialPin = "519283",
        )
        val clientAuth = ClientUserAuthRepository(env.credentialStore, env.userSessionStore)
        val kaderLogin = clientAuth.login("kader_sync_rbac", "519283") as RemoteCallOutcome.Success
        val kaderSession = kaderLogin.data

        val qDraft = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "psr_sync_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Alamat Kader Sync"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // A. Sesi user berakhir -> Client berhenti dengan AUTH_REQUIRED tanpa menaikkan retryCount
        env.userSessionStore.save(kaderSession.copy(expiresAtEpochMs = currentTimeMs.get() - 5_000L))
        val expiredSummary = env.outboundSyncService.uploadPendingMutations("EXPIRED_SESSION")
        assertEquals(ClientConnectionState.AUTH_REQUIRED, expiredSummary.haltedDueToConnectionState)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, env.mutationStore.getById(qDraft.mutationId)!!.status)
        assertEquals(0, env.mutationStore.getById(qDraft.mutationId)!!.retryCount)

        // Pulihkan sesi namun cabut izin PARTICIPANTS_EDIT secara live di Host -> Host menolak PERMISSION_DENIED
        env.userSessionStore.save(kaderSession)
        env.userAuthManager.setUserPermissionOverride(
            actorSessionToken = env.ketuaSessionToken,
            targetUserId = kaderCreated.user.userId,
            permissionCode = PosMawarPermission.PARTICIPANTS_EDIT.code,
            effect = PosMawarRbacEngine.EFFECT_DENY,
            reason = "Cabut izin edit peserta sebelum sinkronisasi",
        )
        val rbacSummary = env.outboundSyncService.uploadPendingMutations("RBAC_DENY")
        assertEquals(1, rbacSummary.rejectedCount)
        val afterRbac = env.mutationStore.getById(qDraft.mutationId)!!
        assertEquals(DatabaseConstants.ClientMutationStatus.REJECTED, afterRbac.status)
        assertEquals("PERMISSION_DENIED", afterRbac.lastErrorCode)

        val secAudits = dbManager.hostDatabase.syncSecurityDao().getUserSecurityAuditLogs(50)
        assertTrue(secAudits.any { it.action == DatabaseConstants.AuditAction.UNAUTHORIZED_ACCESS_DENIED })

        // B. Uji anti-impersonasi actor_user_id & client_device_id langsung di Host
        val forgedActor = buildDirectWireItem(
            actorUserId = env.ketuaUserId, // berpura-pura menjadi Ketua padahal memakai sesi Kader
            seq = 10L,
            entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
            entityId = "note_forge",
            op = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
            payload = JSONObject("""{"note":"impersonasi aktor"}"""),
        )
        val forgedActorRes = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = kaderSession.sessionToken,
            request = OutboundMutationBatchRequest("b_forge_actor", env.clientDeviceId, listOf(forgedActor)),
        ) as BatchHostOutcome.Processed
        assertEquals("ACTOR_USER_MISMATCH", forgedActorRes.response.results.single().errorCode)

        val forgedDevRes = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = kaderSession.sessionToken,
            request = OutboundMutationBatchRequest("b_forge_dev", "device_palsu_999", listOf(forgedActor.copy(actorUserId = kaderSession.userId))),
        ) as BatchHostOutcome.Processed
        assertEquals("DEVICE_ID_MISMATCH", forgedDevRes.response.results.single().errorCode)

        // C. Perangkat Client dicabut (revoked) di Host -> AuthRejected (HTTP 403 / AUTH_REQUIRED)
        env.pairingManager.revokeDeviceAccess(env.clientDeviceId)
        val revokedOutcome = env.serverManager.outboundMutationService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = kaderSession.sessionToken,
            request = OutboundMutationBatchRequest("b_revoked", env.clientDeviceId, listOf(forgedActor.copy(actorUserId = kaderSession.userId))),
        )
        assertTrue(revokedOutcome is BatchHostOutcome.AuthRejected)
        assertEquals("DEVICE_NOT_ACTIVE", (revokedOutcome as BatchHostOutcome.AuthRejected).errorCode)
    }

    // -----------------------------------------------------------------------------------------
    // 10. TLS CERTIFICATE PIN MISMATCH & NO HTTP PLAINTEXT FALLBACK
    // -----------------------------------------------------------------------------------------

    @Test
    fun `10 mismatch pin sertifikat TLS menghentikan upload dan retry serta menolak HTTP plaintext`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val queued = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_cert_err",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Tidak boleh dikirim saat sertifikat mismatch"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Putar sertifikat TLS Host secara paksa sehingga tidak cocok pin Client
        env.serverManager.stop(explicitUserAction = false)
        tlsFile.delete()
        val newPort = findPort()
        val rotatedHost = buildHostStack(tlsFile, hostVaultFile)
        assertTrue(rotatedHost.serverManager.start(newPort) is HostServerStartResult.Started)
        env.credentialStore.save(env.credentialStore.load()!!.copy(hostPort = newPort))

        val uploadHalted = env.outboundSyncService.uploadPendingMutations("CERT_MISMATCH")
        assertEquals(ClientConnectionState.CERTIFICATE_ERROR, uploadHalted.haltedDueToConnectionState)
        assertEquals(0, uploadHalted.acceptedCount)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, env.mutationStore.getById(queued.mutationId)!!.status)

        // Selective retry juga wajib menolak keras saat CERTIFICATE_ERROR
        val singleRetry = env.outboundSyncService.retrySingleMutation(queued.mutationId)
        assertTrue(singleRetry.isFailure)
        assertTrue(singleRetry.exceptionOrNull() is SecurityException)

        // Pastikan tidak ada fallback HTTP plaintext via PinnedHttpsClientFactory
        val plaintextRejected = runCatching {
            val client = PinnedHttpsClientFactory.buildPinnedClient(env.credentialStore.load()!!.pinnedCertFingerprintSha256)
            PinnedHttpsClientFactory.executePostJson(
                client = client,
                url = "http://127.0.0.1:$newPort/api/v1/sync/mutations/batch",
                jsonBody = "{}",
                headers = emptyMap(),
            )
        }.isFailure
        assertTrue("PinnedHttpsClientFactory wajib menolak URL HTTP plaintext", plaintextRejected)

        val cioHttp = HttpClient(CIO)
        try {
            val rawHttpFailed = runCatching {
                cioHttp.post("http://127.0.0.1:$newPort/api/v1/sync/mutations/batch") { setBody("{}") }
            }.isFailure
            assertTrue(rawHttpFailed)
        } finally {
            cioHttp.close()
        }
    }

    // -----------------------------------------------------------------------------------------
    // 11. SELECTIVE RETRY RULES & OWNERSHIP ISOLATION
    // -----------------------------------------------------------------------------------------

    @Test
    fun `11 selective retry hanya diizinkan pada PENDING atau RETRY_WAIT milik akun aktif`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        seedParticipantAndFamilyOnHost(env)

        val qRetryable = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_sel_retry",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Siap retry selektif"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Paksa status ke RETRY_WAIT terlebih dulu
        env.statusManager.markSyncing(qRetryable.mutationId)
        env.statusManager.markRetryWait(
            mutationId = qRetryable.mutationId,
            nextRetryAtEpochMs = currentTimeMs.get() + 60_000L,
            errorCode = "TEMP_ERR",
            errorMessage = "Gangguan sementara",
        )

        // Buat Kader B dan pastikan Kader B tidak dapat me-retry mutasi milik Ketua
        env.userAuthManager.createUser(
            actorSessionToken = env.ketuaSessionToken,
            username = "kader_other_retry",
            fullName = "Kader Lain Retry",
            nickname = "Kader R",
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            initialPin = "648291",
        )
        val ketuaSession = env.userSessionStore.load()!!
        val clientAuth = ClientUserAuthRepository(env.credentialStore, env.userSessionStore)
        assertTrue(clientAuth.login("kader_other_retry", "648291") is RemoteCallOutcome.Success)

        val retryByOther = env.outboundSyncService.retrySingleMutation(qRetryable.mutationId)
        assertTrue(retryByOther.isFailure)
        assertTrue(retryByOther.exceptionOrNull() is SecurityException)

        // Kembalikan sesi Ketua -> retry selektif sukses menjadi ACKNOWLEDGED
        env.userSessionStore.save(ketuaSession)
        val retryByOwner = env.outboundSyncService.retrySingleMutation(qRetryable.mutationId)
        assertTrue(retryByOwner.isSuccess)
        assertEquals(1, retryByOwner.getOrThrow().acceptedCount)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env.mutationStore.getById(qRetryable.mutationId)!!.status)

        // Retry ulang pada mutasi yang sudah ACKNOWLEDGED wajib ditolak
        val retryAfterAck = env.outboundSyncService.retrySingleMutation(qRetryable.mutationId)
        assertTrue(retryAfterAck.isFailure)
    }

    // -----------------------------------------------------------------------------------------
    // 12. BOUNDED BATCH SPLITTING (> MAX_BATCH_MUTATIONS)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `12 batch berukuran terbatas memecah 13 mutasi secara bertahap tanpa melewatkan satu pun`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val totalNotes = OutboundSyncBatchConstants.MAX_BATCH_MUTATIONS + 3
        val queuedIds = (1..totalNotes).map { idx ->
            (env.queueRepository.enqueueMutation(
                SyncEnqueueRequest(
                    entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                    entityId = "note_bounded_$idx",
                    operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                    baseVersion = 1L,
                    payloadJson = """{"note":"Catatan bounded #$idx"}""",
                ),
            ) as SyncEnqueueOutcome.Queued).mutationId
        }

        val summary = env.outboundSyncService.uploadPendingMutations("BOUNDED_TEST")
        assertEquals(totalNotes, summary.evaluatedCount)
        assertEquals(totalNotes, summary.acceptedCount)
        assertTrue(queuedIds.all { env.mutationStore.getById(it)!!.status == DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED })
    }

    // -----------------------------------------------------------------------------------------
    // 13. COMPOSE UI TESTS (SYNC STATUS, PENDING LIST, MUTATION DETAIL)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `13 UI Stage 8B menampilkan tombol Sinkronkan Sekarang Hasil Pengiriman dan aturan Coba Kembali dengan benar`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        seedParticipantAndFamilyOnHost(env)

        // 1. Mutasi retryable milik user aktif (RETRY_WAIT)
        val qRetryable = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_ui_retry",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Mutasi UI siap kirim"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // 2. Mutasi CONFLICT milik user aktif (tombol Coba Kembali TIDAK boleh muncul)
        val qConflict = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_PARTICIPANT,
                entityId = "psr_sync_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = """{"address":"Konflik UI"}""",
            ),
        ) as SyncEnqueueOutcome.Queued
        env.statusManager.markSyncing(qConflict.mutationId)
        env.statusManager.markConflict(qConflict.mutationId, "VERSION_CONFLICT", "Versi Host lebih baru")

        // 3. Mutasi milik kader lain (tombol Coba Kembali TIDAK boleh muncul)
        env.clientDb.clientLocalDao().enqueueMutationAtomically(
            mutationTemplate = ClientPendingMutationEntity(
                mutationId = "mut_ui_locked_other",
                clientDeviceId = env.clientDeviceId,
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_other_ui",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"encVersion":1,"ivBase64":"a","cipherBase64":"b"}""",
                isPayloadEncrypted = true,
                idempotencyKey = "idem_ui_locked_other",
                sequenceNumber = 0L,
                actorUserId = "usr_kader_lain_ui",
                status = DatabaseConstants.ClientMutationStatus.PENDING,
                createdAtClient = currentTimeMs.get(),
                createdAt = currentTimeMs.get(),
                updatedAt = currentTimeMs.get(),
            ),
            initialLogMessage = "Milik kader lain",
            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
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
        )

        val screen = mutableStateOf("SYNC_STATUS")
        composeRule.setContent {
            PosMawarTheme {
                when (screen.value) {
                    "SYNC_STATUS" -> SyncStatusScreen(
                        viewModel = viewModel,
                        onOpenPendingMutations = {},
                        onOpenClientPairing = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "PENDING_LIST" -> PendingMutationListScreen(
                        viewModel = viewModel,
                        onOpenMutationDetail = {},
                        onBack = {},
                    )
                    "DETAIL_RETRY" -> MutationDetailScreen(
                        viewModel = viewModel,
                        mutationId = qRetryable.mutationId,
                        onBack = {},
                    )
                    "DETAIL_CONFLICT" -> MutationDetailScreen(
                        viewModel = viewModel,
                        mutationId = qConflict.mutationId,
                        onBack = {},
                    )
                }
            }
        }

        // A. SyncStatusScreen: cek tombol Sinkronkan Sekarang, lalu jalankan sinkronisasi & cek kartu hasil
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasTestTag("sync_status_sync_now_button"))
        composeRule.onNodeWithTag("sync_status_sync_now_button").performScrollTo().assertIsDisplayed().assertHasClickAction()

        // Verifikasi terlebih dulu PENDING_LIST menampilkan Coba Kembali pada qRetryable namun TIDAK pada qConflict & locked
        composeRule.runOnUiThread { screen.value = "PENDING_LIST" }
        composeRule.waitUntil(3_000L) {
            composeRule.onAllNodes(hasTestTag("mutation_item_${qRetryable.mutationId}")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("pending_mutations_list").performScrollToNode(hasTestTag("mutation_retry_button_${qRetryable.mutationId}"))
        composeRule.onNodeWithTag("mutation_retry_button_${qRetryable.mutationId}").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("mutation_retry_button_${qConflict.mutationId}")).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodes(hasTestTag("mutation_retry_button_mut_ui_locked_other")).fetchSemanticsNodes().size)

        // B. DetailScreen: qRetryable menampilkan mutation_detail_retry_button, qConflict tidak
        composeRule.runOnUiThread { screen.value = "DETAIL_RETRY" }
        composeRule.waitUntil(3_000L) {
            composeRule.onAllNodes(hasTestTag("mutation_detail_list")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mutation_detail_list").performScrollToNode(hasTestTag("mutation_detail_retry_button"))
        composeRule.onNodeWithTag("mutation_detail_retry_button").performScrollTo().assertIsDisplayed()

        composeRule.runOnUiThread { screen.value = "DETAIL_CONFLICT" }
        composeRule.waitUntil(3_000L) {
            composeRule.onAllNodes(hasTestTag("mutation_detail_list")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, composeRule.onAllNodes(hasTestTag("mutation_detail_retry_button")).fetchSemanticsNodes().size)

        // C. Klik Sinkronkan Sekarang di SyncStatusScreen -> qRetryable terkirim & kartu Hasil Pengiriman Terakhir tampil
        composeRule.runOnUiThread { screen.value = "SYNC_STATUS" }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasTestTag("sync_status_sync_now_button"))
        composeRule.onNodeWithTag("sync_status_sync_now_button").performScrollTo().performClick()

        composeRule.waitUntil(8_000L) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            env.resultRepository.lastUploadSummary.value != null
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasTestTag("sync_status_last_upload_card"))
        composeRule.onNodeWithTag("sync_status_last_upload_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasText("Sinkronisasi Terakhir", substring = true))
        assertTrue(composeRule.onAllNodesWithText("Sinkronisasi Terakhir", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, env.mutationStore.getById(qRetryable.mutationId)!!.status)
    }

    // -----------------------------------------------------------------------------------------
    // HELPERS
    // -----------------------------------------------------------------------------------------

    private data class Stage8BTestEnv(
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
        val serverMgr = LocalHostServerManager(
            databaseController = dbManager,
            identityStore = identityStore,
            networkStateProvider = networkProvider,
            certificateManager = certMgr,
            pairingManager = pairingMgr,
            authValidator = pairingMgr,
            userAuthManager = userAuthMgr,
            outboundMutationService = outboundSvc,
            bindHostOverride = "127.0.0.1",
        ).also { serversToClean += it }

        return HostStack(serverMgr, pairingMgr, userAuthMgr)
    }

    private suspend fun bootstrapPairedAndLoggedInClient(): Stage8BTestEnv {
        val hostStack = buildHostStack()
        val port = findPort()
        assertTrue(hostStack.serverManager.start(port) is HostServerStartResult.Started)

        val ketua = hostStack.userAuthManager.bootstrapInitialKetua(
            username = "ketua_stage8b",
            fullName = "Ibu Ketua Stage 8B",
            pin = "739152",
            nickname = "Bu Ketua",
        )

        val clientDbName = "test_stage8b_client_${UUID.randomUUID()}.db"
        val clientDb = PosMawarClientDatabase.build(context, clientDbName)
        clientDbsToClean += clientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage8b_cli_cred_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val sessFile = File(context.noBackupFilesDir, "stage8b_cli_sess_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("stage8b_cc_${UUID.randomUUID()}"))
        val sessStore = ClientUserSessionStore(sessFile, AndroidKeyStoreMasterKeyProvider("stage8b_cs_${UUID.randomUUID()}"))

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
            username = "ketua_stage8b",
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
            masterKeyProvider = AndroidKeyStoreMasterKeyProvider("stage8b_mut_${UUID.randomUUID()}"),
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

        return Stage8BTestEnv(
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
            clientDeviceId = credStore.load()!!.clientDeviceId,
            ketuaUserId = ketua.user.userId,
            ketuaSessionToken = ketuaSessionToken,
            port = port,
        )
    }

    private suspend fun seedParticipantAndFamilyOnHost(env: Stage8BTestEnv) {
        val now = currentTimeMs.get()
        val identityDao = dbManager.hostDatabase.identityDao()
        identityDao.insertFamilySafe(
            FamilyEntity(
                familyId = "fam_sync_001",
                familyCardNumber = "3374010101018888",
                headOfFamilyName = "Bapak Ahmad",
                address = "Jl. Lama RW 04",
                rt = "001",
                rw = "RW 04",
                village = "Kelurahan Manyaran",
                notes = "Catatan awal",
                createdAt = now,
                updatedAt = now,
                createdByUserId = env.ketuaUserId,
                updatedByUserId = env.ketuaUserId,
                version = 1L,
            ),
        )
        identityDao.insertParticipantSafe(
            ParticipantEntity(
                participantId = "psr_sync_001",
                familyId = "fam_sync_001",
                participantCode = "PM-8B-001",
                nikNormalized = "3374011005230001",
                fullName = "Ananda Rizky",
                normalizedName = "ananda rizky",
                gender = "L",
                birthDate = "2023-05-10",
                primaryCategory = DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
                address = "Jl. Lama RW 04",
                guardianName = "Ibu Awal",
                guardianRelationship = "IBU",
                registrationNote = "Awal",
                createdAt = now,
                updatedAt = now,
                createdByUserId = env.ketuaUserId,
                updatedByUserId = env.ketuaUserId,
                version = 1L,
            ),
        )
    }

    private fun buildDirectWireItem(
        actorUserId: String,
        seq: Long,
        entityType: String,
        entityId: String,
        op: String,
        payload: JSONObject,
    ): OutboundMutationWireItem = OutboundMutationWireItem(
        mutationId = "mut_direct_${UUID.randomUUID()}",
        idempotencyKey = "idem_direct_${UUID.randomUUID()}",
        sequenceNumber = seq,
        entityType = entityType,
        entityId = entityId,
        operationType = op,
        baseVersion = 1L,
        payloadVersion = 1,
        payload = payload,
        actorUserId = actorUserId,
        createdAtClient = currentTimeMs.get(),
    )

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
