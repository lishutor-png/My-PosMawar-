package com.example

import android.content.Context
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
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
import com.example.core.model.DeviceMode
import com.example.core.pairing.ClientPairingRepository
import com.example.core.pairing.ClientPairingStepOutcome
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.HostPairingVaultStore
import com.example.core.sync.CertificatePinStatus
import com.example.core.sync.ClientConnectionSnapshot
import com.example.core.sync.ClientConnectionState
import com.example.core.sync.DefaultConnectionMonitor
import com.example.core.sync.DefaultMutationStatusManager
import com.example.core.sync.DefaultSyncPolicyRegistry
import com.example.core.sync.DefaultSyncQueueRepository
import com.example.core.sync.DefaultSyncScheduler
import com.example.core.sync.DefaultSyncStatusRepository
import com.example.core.sync.DeviceAuthCheckStatus
import com.example.core.sync.MutationDispatchGateway
import com.example.core.sync.MutationDispatchResult
import com.example.core.sync.MutationPayloadProtector
import com.example.core.sync.MutationSyncState
import com.example.core.sync.OfflineOperationCategory
import com.example.core.sync.PinnedHttpsHostConnectivityChecker
import com.example.core.sync.RoomMutationStore
import com.example.core.sync.SafeSyncLogSanitizer
import com.example.core.sync.SyncEnqueueOutcome
import com.example.core.sync.SyncEnqueueRequest
import com.example.core.sync.UserSessionCheckStatus
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.SyncStatusBannerCard
import com.example.ui.screens.MutationDetailScreen
import com.example.ui.screens.PendingMutationListScreen
import com.example.ui.screens.SyncStatusScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.SyncStatusViewModel
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class PosMawarStage8ASyncFoundationTest {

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

        hostDbName = "test_stage8a_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage8a_tls_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        hostVaultFile = File(context.noBackupFilesDir, "stage8a_hv_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage8a_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage8a_hv_${UUID.randomUUID()}")
        currentTimeMs = AtomicLong(1_785_000_000_000L)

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
    // 1–6. DETEKSI STATUS KONEKSI CLIENT (ONLINE, OFFLINE, HOST_UNAVAILABLE, CERT_ERROR, AUTH_REQUIRED)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `01 host online cert valid device token valid dan user session valid menghasilkan status ONLINE`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val res = env.connectionMonitor.checkNow("TEST_ONLINE")

        assertEquals(ClientConnectionState.ONLINE, res.connectionState)
        assertTrue(res.wifiOrLanAvailable)
        assertTrue(res.hostAddressReachable)
        assertTrue(res.tlsPinValid)
        assertEquals(DeviceAuthCheckStatus.VALID, res.deviceAuthStatus)
        assertEquals(UserSessionCheckStatus.VALID, res.userSessionStatus)
        assertEquals(CertificatePinStatus.PINNED_OK, res.certPinStatus)
        assertNotNull(res.hostTimeEpochMs)

        val persistedState = env.clientDb.clientLocalDao().getClientDeviceState()
        assertNotNull(persistedState)
        assertEquals(DatabaseConstants.ClientConnectionStatus.ONLINE, persistedState!!.connectionStatus)
        assertEquals(res.checkedAtEpochMs, persistedState.lastConnectedAt)
    }

    @Test
    fun `02 wifi tidak aktif dan jaringan lokal mati menghasilkan status OFFLINE`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        networkProvider.setState(
            NetworkConnectivityState(
                wifiConnected = false,
                hotspotActive = false,
                localIpAddress = null,
                availableLocalIpv4s = emptyList(),
                activeInterfaceName = null,
            ),
        )

        val res = env.connectionMonitor.checkNow("TEST_OFFLINE")
        assertEquals(ClientConnectionState.OFFLINE, res.connectionState)
        assertFalse(res.wifiOrLanAvailable)
        assertFalse(res.hostAddressReachable)
        assertEquals("NETWORK_OFFLINE", res.errorCode)
    }

    @Test
    fun `03 wifi aktif tetapi host tidak dapat dijangkau menghasilkan HOST_UNAVAILABLE dan tidak pernah dianggap ONLINE`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        // Matikan Host sementara Wi-Fi tetap aktif
        env.serverManager.stop(explicitUserAction = true)
        networkProvider.setState(
            NetworkConnectivityState(
                wifiConnected = true,
                hotspotActive = false,
                localIpAddress = "127.0.0.1",
                availableLocalIpv4s = listOf("127.0.0.1"),
                activeInterfaceName = "wlan0",
            ),
        )

        val res = env.connectionMonitor.checkNow("TEST_HOST_DOWN")
        assertEquals(ClientConnectionState.HOST_UNAVAILABLE, res.connectionState)
        assertNotEquals(ClientConnectionState.ONLINE, res.connectionState)
        assertTrue(res.wifiOrLanAvailable)
        assertFalse(res.hostAddressReachable)
        assertEquals("HOST_UNREACHABLE", res.errorCode)
    }

    @Test
    fun `04 sertifikat TLS host mismatch menghasilkan CERTIFICATE_ERROR tanpa fallback HTTP`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()

        // Putar/ganti sertifikat TLS Host secara paksa sehingga tidak cocok dengan pin Client
        env.serverManager.stop(explicitUserAction = false)
        tlsFile.delete()
        val port = findPort()
        val rotatedStack = buildHostStack(
            tlsStorageFile = tlsFile,
            vaultStorageFile = hostVaultFile,
        )
        assertTrue(rotatedStack.serverManager.start(port) is HostServerStartResult.Started)
        // Arahkan hostPort credential ke port server baru sambil mempertahankan fingerprint pin lama
        val oldCreds = env.credentialStore.load()!!
        env.credentialStore.save(oldCreds.copy(hostPort = port))

        val res = env.connectionMonitor.checkNow("TEST_CERT_MISMATCH")
        assertEquals(ClientConnectionState.CERTIFICATE_ERROR, res.connectionState)
        assertEquals(CertificatePinStatus.PIN_MISMATCH, res.certPinStatus)
        assertFalse(res.tlsPinValid)
        assertEquals("TLS_CERTIFICATE_PIN_MISMATCH", res.errorCode)

        // Pastikan tidak ada fallback HTTP plaintext ke endpoint Host
        val plaintextHttp = HttpClient(CIO)
        try {
            val failedPlaintext = runCatching {
                plaintextHttp.get("http://127.0.0.1:$port/api/v1/health")
            }.isFailure
            assertTrue("Koneksi HTTP biasa ke Host TLS tidak boleh fallback berhasil", failedPlaintext)
        } finally {
            plaintextHttp.close()
        }
    }

    @Test
    fun `05 device token tidak valid atau dicabut host menghasilkan AUTH_REQUIRED`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val creds = env.credentialStore.load()!!

        // A. Token perangkat tidak valid -> AUTH_REQUIRED (TOKEN_INVALID_OR_EXPIRED)
        env.credentialStore.save(creds.copy(accessToken = "spoofed_invalid_token_123456"))
        val badTokenRes = env.connectionMonitor.checkNow("TEST_BAD_DEVICE_TOKEN")
        assertEquals(ClientConnectionState.AUTH_REQUIRED, badTokenRes.connectionState)
        assertEquals(DeviceAuthCheckStatus.TOKEN_INVALID_OR_EXPIRED, badTokenRes.deviceAuthStatus)
        assertTrue(badTokenRes.tlsPinValid)

        // B. Perangkat dicabut (revoke) oleh Host -> AUTH_REQUIRED
        env.credentialStore.save(creds)
        env.pairingManager.revokeDeviceAccess(clientDeviceId = creds.clientDeviceId)
        val revokedRes = env.connectionMonitor.checkNow("TEST_DEVICE_REVOKED")
        assertEquals(ClientConnectionState.AUTH_REQUIRED, revokedRes.connectionState)
        assertTrue(
            revokedRes.deviceAuthStatus == DeviceAuthCheckStatus.REVOKED ||
                revokedRes.deviceAuthStatus == DeviceAuthCheckStatus.TOKEN_INVALID_OR_EXPIRED,
        )
        assertTrue(revokedRes.tlsPinValid)
    }

    @Test
    fun `06 user session token kedaluwarsa atau dicabut menghasilkan AUTH_REQUIRED`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        // Skenario A: sesi lokal kedaluwarsa
        val activeSession = env.userSessionStore.load()!!
        env.userSessionStore.save(activeSession.copy(expiresAtEpochMs = currentTimeMs.get() - 10_000L))

        val expiredRes = env.connectionMonitor.checkNow("TEST_USER_EXPIRED")
        assertEquals(ClientConnectionState.AUTH_REQUIRED, expiredRes.connectionState)
        assertEquals(UserSessionCheckStatus.EXPIRED_OR_INVALID, expiredRes.userSessionStatus)
        assertEquals("USER_SESSION_EXPIRED", expiredRes.errorCode)

        // Skenario B: token sesi masih dianggap aktif di Client tetapi dicabut / tidak dikenal Host
        env.userSessionStore.save(
            activeSession.copy(
                sessionToken = "invalid_or_revoked_session_token_999",
                expiresAtEpochMs = currentTimeMs.get() + 3600_000L,
            ),
        )
        val serverRejectedRes = env.connectionMonitor.checkNow("TEST_USER_SERVER_REJECTED")
        assertEquals(ClientConnectionState.AUTH_REQUIRED, serverRejectedRes.connectionState)
        assertEquals(UserSessionCheckStatus.EXPIRED_OR_INVALID, serverRejectedRes.userSessionStatus)
    }

    // -----------------------------------------------------------------------------------------
    // 7–11. ATOMIC QUEUE STORAGE, UNIQUENESS, SEQUENCE NUMBER, FORCE-CLOSE & REBOOT PERSISTENCE
    // -----------------------------------------------------------------------------------------

    @Test
    fun `07 penyimpanan mutasi offline ke antrean lokal bersifat atomik pada tabel mutasi log dan state perangkat`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val outcome = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_atomic_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"title":"Catatan Persiapan Meja","note":"Timbangan siap dipakai"}""",
            ),
        )
        assertTrue(outcome is SyncEnqueueOutcome.Queued)
        val queued = outcome as SyncEnqueueOutcome.Queued

        val dao = env.clientDb.clientLocalDao()
        val savedRow = dao.getMutationById(queued.mutationId)
        assertNotNull(savedRow)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, savedRow!!.status)
        assertTrue(savedRow.isPayloadEncrypted)
        assertNotEquals("""{"title":"Catatan Persiapan Meja","note":"Timbangan siap dipakai"}""", savedRow.payloadJson)

        val logs = dao.observeLogsForMutation(queued.mutationId).first()
        assertEquals(1, logs.size)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, logs.first().outcome)

        val deviceState = dao.getClientDeviceState()
        assertNotNull(deviceState)
        assertEquals(queued.sequenceNumber, deviceState!!.lastSequenceNumber)
    }

    @Test
    fun `08 mutasi memiliki mutation_id dan idempotency_key unik dan menolak duplikasi idempotency_key`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val first = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_001",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Draf pertama"}""",
                customIdempotencyKey = "idem_fixed_duplicate_key_1",
            ),
        )
        assertTrue(first is SyncEnqueueOutcome.Queued)

        val secondAuto = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_002",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Draf kedua"}""",
            ),
        )
        assertTrue(secondAuto is SyncEnqueueOutcome.Queued)
        assertNotEquals((first as SyncEnqueueOutcome.Queued).mutationId, (secondAuto as SyncEnqueueOutcome.Queued).mutationId)
        assertNotEquals(first.idempotencyKey, secondAuto.idempotencyKey)

        // Duplikasi idempotency_key wajib ditolak
        val duplicate = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_003",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Percobaan duplikat"}""",
                customIdempotencyKey = "idem_fixed_duplicate_key_1",
            ),
        )
        assertTrue(duplicate is SyncEnqueueOutcome.ValidationFailed)
        assertEquals("DUPLICATE_IDEMPOTENCY_KEY", (duplicate as SyncEnqueueOutcome.ValidationFailed).errorCode)
    }

    @Test
    fun `09 sequence_number naik secara monoton per perangkat`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val seqs = (1..4).map { idx ->
            val out = env.queueRepository.enqueueMutation(
                SyncEnqueueRequest(
                    entityType = "OPERATIONAL_NOTE",
                    entityId = "note_seq_$idx",
                    operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                    baseVersion = 1L,
                    payloadJson = """{"idx":$idx}""",
                ),
            ) as SyncEnqueueOutcome.Queued
            out.sequenceNumber
        }
        assertEquals(listOf(1L, 2L, 3L, 4L), seqs)
        assertEquals(4L, env.clientDb.clientLocalDao().getClientDeviceState()!!.lastSequenceNumber)
    }

    @Test
    fun `10 antrean mutasi tetap tersimpan jika aplikasi ditutup paksa`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val q1 = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_force_close",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Sebelum force close"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Simulasi aplikasi mati mendadak dengan menutup Room DB
        env.clientDb.close()
        val reopenedDb = PosMawarClientDatabase.build(context, env.clientDbName)
        clientDbsToClean += reopenedDb to env.clientDbName

        val restored = reopenedDb.clientLocalDao().getMutationById(q1.mutationId)
        assertNotNull(restored)
        assertEquals(q1.sequenceNumber, restored!!.sequenceNumber)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, restored.status)
    }

    @Test
    fun `11 antrean mutasi dan sequence number tetap bertahan dan berlanjut setelah simulasi reboot perangkat`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val q1 = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_pre_reboot",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Sebelum reboot"}""",
            ),
        ) as SyncEnqueueOutcome.Queued
        assertEquals(1L, q1.sequenceNumber)

        // Simulasi reboot: tutup DB & hancurkan seluruh objek in-memory, lalu bangun ulang seluruh stack dari disk
        env.clientDb.close()
        val rebootedDb = PosMawarClientDatabase.build(context, env.clientDbName)
        clientDbsToClean += rebootedDb to env.clientDbName

        val newStore = RoomMutationStore(rebootedDb)
        val newStatusMgr = DefaultMutationStatusManager(newStore) { currentTimeMs.get() }
        val newQueueRepo = DefaultSyncQueueRepository(
            mutationStore = newStore,
            statusManager = newStatusMgr,
            policyRegistry = DefaultSyncPolicyRegistry(),
            payloadProtector = env.payloadProtector,
            credentialStore = env.credentialStore,
            userSessionStore = env.userSessionStore,
            clock = { currentTimeMs.get() },
        )

        val afterRebootRows = newStore.getAllAscending()
        assertEquals(1, afterRebootRows.size)
        assertEquals(q1.mutationId, afterRebootRows.first().mutationId)

        val q2 = newQueueRepo.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_post_reboot",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Setelah reboot"}""",
            ),
        ) as SyncEnqueueOutcome.Queued
        assertEquals("Sequence number harus berlanjut dari 1 ke 2 setelah reboot", 2L, q2.sequenceNumber)
    }

    // -----------------------------------------------------------------------------------------
    // 12–18. STATE MACHINE, ACKNOWLEDGMENT GUARD, RETAINED CONFLICT/REJECTED, BACKOFF, ANTI-RESEND
    // -----------------------------------------------------------------------------------------

    @Test
    fun `12 13 14 mutasi mulai PENDING lalu SYNCING dan tidak boleh ACKNOWLEDGED tanpa konfirmasi Host`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val queued = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_state_flow",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Uji alur status"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Awalnya wajib PENDING
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, env.mutationStore.getById(queued.mutationId)!!.status)

        // Tidak boleh langsung ACKNOWLEDGED saat masih PENDING
        val prematureAck = env.statusManager.markAcknowledged(
            mutationId = queued.mutationId,
            hostTransactionId = "trx_premature_1",
            acknowledgedAtHostEpochMs = currentTimeMs.get(),
        )
        assertTrue(prematureAck.isFailure)

        // Transisi ke SYNCING
        val syncing = env.statusManager.markSyncing(queued.mutationId)
        assertTrue(syncing.isSuccess)
        assertEquals(DatabaseConstants.ClientMutationStatus.SYNCING, syncing.getOrThrow().status)

        // Konfirmasi Host tanpa transactionId valid wajib ditolak
        val emptyAck = env.statusManager.markAcknowledged(
            mutationId = queued.mutationId,
            hostTransactionId = "   ",
            acknowledgedAtHostEpochMs = currentTimeMs.get(),
        )
        assertTrue(emptyAck.isFailure)
        assertEquals(DatabaseConstants.ClientMutationStatus.SYNCING, env.mutationStore.getById(queued.mutationId)!!.status)

        // Konfirmasi Host sah dengan hostTransactionId & timestamp memindahkan status ke ACKNOWLEDGED
        val validAck = env.statusManager.markAcknowledged(
            mutationId = queued.mutationId,
            hostTransactionId = "host_trx_8a_001",
            acknowledgedAtHostEpochMs = currentTimeMs.get(),
        )
        assertTrue(validAck.isSuccess)
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, validAck.getOrThrow().status)
        assertEquals("host_trx_8a_001", validAck.getOrThrow().hostTransactionId)
    }

    @Test
    fun `15 16 mutasi REJECTED dan CONFLICT tetap dipertahankan di database dan tidak dihapus diam-diam`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val qRejected = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_rej",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Akan ditolak"}""",
            ),
        ) as SyncEnqueueOutcome.Queued
        val qConflict = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_conf",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Akan konflik"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        env.statusManager.markRejected(
            mutationId = qRejected.mutationId,
            errorCode = "VALIDATION_FAILED",
            errorMessage = "Format draf ditolak Host",
        )
        env.statusManager.markConflict(
            mutationId = qConflict.mutationId,
            errorCode = "VERSION_CONFLICT",
            errorMessage = "Versi data Host sudah lebih baru",
        )

        val rejEntity = env.mutationStore.getById(qRejected.mutationId)
        val confEntity = env.mutationStore.getById(qConflict.mutationId)
        assertNotNull("Mutasi REJECTED tidak boleh dihapus", rejEntity)
        assertNotNull("Mutasi CONFLICT tidak boleh dihapus", confEntity)
        assertEquals(DatabaseConstants.ClientMutationStatus.REJECTED, rejEntity!!.status)
        assertEquals("VALIDATION_FAILED", rejEntity.lastErrorCode)
        assertEquals(DatabaseConstants.ClientMutationStatus.CONFLICT, confEntity!!.status)
        assertEquals("VERSION_CONFLICT", confEntity.lastErrorCode)
    }

    @Test
    fun `17 exponential backoff jitter batas retry maksimum serta berhenti saat AUTH_REQUIRED atau CERTIFICATE_ERROR`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val gatewayCalls = AtomicInteger(0)
        val scriptedResult = mutableListOf<MutationDispatchResult>(
            MutationDispatchResult.TransientFailure("TIMEOUT", "Koneksi terputus sementara"),
            MutationDispatchResult.TransientFailure("TIMEOUT", "Host masih sibuk"),
            MutationDispatchResult.TransientFailure("TIMEOUT", "Gagal batas max 3"),
        )
        val testGateway = object : MutationDispatchGateway {
            override suspend fun dispatchMutation(
                mutation: ClientPendingMutationEntity,
                decryptedPayloadJson: String,
            ): MutationDispatchResult {
                gatewayCalls.incrementAndGet()
                return scriptedResult.removeFirst()
            }
        }
        val scheduler = DefaultSyncScheduler(
            connectionMonitor = env.connectionMonitor,
            mutationStore = env.mutationStore,
            statusManager = env.statusManager,
            payloadProtector = env.payloadProtector,
            credentialStore = env.credentialStore,
            userSessionStore = env.userSessionStore,
            dispatchGateway = testGateway,
            maxRetryCount = 3,
            baseBackoffMs = 2_000L,
            maxBackoffMs = 16_000L,
            jitterRatio = 0.25,
            clock = { currentTimeMs.get() },
            jitterRandom = { 0.5 },
        )

        // Verifikasi rumus backoff eksponensial + jitter
        assertEquals(2_250L, scheduler.computeBackoffDelayMs(0, jitterSample = 0.5))
        assertEquals(4_500L, scheduler.computeBackoffDelayMs(1, jitterSample = 0.5))
        assertEquals(9_000L, scheduler.computeBackoffDelayMs(2, jitterSample = 0.5))
        assertEquals(18_000L, scheduler.computeBackoffDelayMs(3, jitterSample = 0.5)) // 16000 + 0.5 * 4000

        val q = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_retry",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Uji backoff"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Percobaan 1 -> RETRY_WAIT (retryCount=1)
        val r1 = scheduler.runScheduledCycle("R1")
        assertEquals(1, r1.scheduledRetryCount)
        assertEquals(DatabaseConstants.ClientMutationStatus.RETRY_WAIT, env.mutationStore.getById(q.mutationId)!!.status)
        assertEquals(1, env.mutationStore.getById(q.mutationId)!!.retryCount)

        // Sebelum waktunya nextRetryAt, scheduler tidak mengirim ulang
        val earlyCheck = scheduler.runScheduledCycle("EARLY")
        assertEquals(0, earlyCheck.evaluatedCount)

        // Majukan waktu hingga lewat nextRetryAt -> Percobaan 2 -> RETRY_WAIT (retryCount=2)
        currentTimeMs.addAndGet(5_000L)
        val r2 = scheduler.runScheduledCycle("R2")
        assertEquals(1, r2.scheduledRetryCount)
        assertEquals(2, env.mutationStore.getById(q.mutationId)!!.retryCount)

        // Majukan waktu hingga lewat nextRetryAt -> Percobaan 3 mencapai maxRetryCount(3) -> REJECTED(MAX_RETRY_EXCEEDED)
        currentTimeMs.addAndGet(10_000L)
        val r3 = scheduler.runScheduledCycle("R3")
        assertEquals(1, r3.rejectedCount)
        val finalRow = env.mutationStore.getById(q.mutationId)!!
        assertEquals(DatabaseConstants.ClientMutationStatus.REJECTED, finalRow.status)
        assertEquals("MAX_RETRY_EXCEEDED", finalRow.lastErrorCode)
        assertEquals(3, gatewayCalls.get())

        // Uji penghentian saat AUTH_REQUIRED & CERTIFICATE_ERROR: antrean baru TIDAK dipanggil ke gateway
        val qAuthWait = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_halt_auth",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Ditahan saat auth/cert error"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Putus sesi user -> AUTH_REQUIRED
        val prevSession = env.userSessionStore.load()!!
        env.userSessionStore.clear()
        val authHalted = scheduler.runScheduledCycle("AUTH_HALT")
        assertEquals(ClientConnectionState.AUTH_REQUIRED, authHalted.haltedDueToConnectionState)
        assertEquals(0, authHalted.evaluatedCount)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, env.mutationStore.getById(qAuthWait.mutationId)!!.status)

        // Pulihkan sesi user tetapi putar sertifikat Host -> CERTIFICATE_ERROR
        env.userSessionStore.save(prevSession)
        env.serverManager.stop(explicitUserAction = false)
        tlsFile.delete()
        val newPort = findPort()
        val rotated = buildHostStack(tlsFile, hostVaultFile)
        assertTrue(rotated.serverManager.start(newPort) is HostServerStartResult.Started)
        env.credentialStore.save(env.credentialStore.load()!!.copy(hostPort = newPort))

        val certHalted = scheduler.runScheduledCycle("CERT_HALT")
        assertEquals(ClientConnectionState.CERTIFICATE_ERROR, certHalted.haltedDueToConnectionState)
        assertEquals(0, certHalted.evaluatedCount)
        assertEquals(3, gatewayCalls.get())
    }

    @Test
    fun `18 mutasi yang sudah ACKNOWLEDGED tidak akan dikirim ulang`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val dispatchCount = AtomicInteger(0)
        val ackGateway = object : MutationDispatchGateway {
            override suspend fun dispatchMutation(
                mutation: ClientPendingMutationEntity,
                decryptedPayloadJson: String,
            ): MutationDispatchResult {
                dispatchCount.incrementAndGet()
                return MutationDispatchResult.Acknowledged(
                    hostTransactionId = "trx_once_${mutation.sequenceNumber}",
                    acknowledgedAtHostEpochMs = currentTimeMs.get(),
                )
            }
        }
        val scheduler = DefaultSyncScheduler(
            connectionMonitor = env.connectionMonitor,
            mutationStore = env.mutationStore,
            statusManager = env.statusManager,
            payloadProtector = env.payloadProtector,
            credentialStore = env.credentialStore,
            userSessionStore = env.userSessionStore,
            dispatchGateway = ackGateway,
            clock = { currentTimeMs.get() },
        )

        val q = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_once",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"Sekali saja"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        val run1 = scheduler.runScheduledCycle("FIRST_ACK")
        assertEquals(1, run1.acknowledgedCount)
        assertEquals(1, dispatchCount.get())

        // Jalankan siklus ulang + coba markSyncing langsung: wajib ditolak dan tidak mengirim ulang
        val run2 = scheduler.runScheduledCycle("SECOND_SHOULD_SKIP")
        assertEquals(0, run2.evaluatedCount)
        assertEquals(1, dispatchCount.get())
        assertTrue(env.statusManager.markSyncing(q.mutationId).isFailure)
    }

    // -----------------------------------------------------------------------------------------
    // 19–22. LOGOUT ISOLATION, POLICY BLOCKING, SANITIZATION, CLIENT MIGRATION v1 -> v2
    // -----------------------------------------------------------------------------------------

    @Test
    fun `19 logout normal mempertahankan antrean dan mengisolasi payload terenkripsi antar pengguna berbeda`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val kaderASession = env.userSessionStore.load()!!

        // Buat user kedua (Kader B) di Host
        env.userAuthManager.createUser(
            actorSessionToken = env.ketuaSessionToken,
            username = "kader_b",
            fullName = "Kader B Layanan",
            nickname = "Kader B",
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            initialPin = "648291",
        )
        val creds = env.credentialStore.load()!!
        val clientUserAuthRepo = ClientUserAuthRepository(
            credentialStore = env.credentialStore,
            sessionStore = env.userSessionStore,
        )

        // Kader A mencatat draf offline sensitif
        val queuedA = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_kader_a",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"owner":"Kader A","catatan":"Persiapan imunisasi"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Kader A logout normal: antrean TIDAK dihapus
        env.queueRepository.handleUserLogoutPreservingQueue(kaderASession.userId)
        env.userSessionStore.clear()
        val preservedRow = env.mutationStore.getById(queuedA.mutationId)
        assertNotNull("Logout normal tidak boleh menghapus antrean mutasi lokal", preservedRow)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, preservedRow!!.status)

        // Login sebagai Kader B di perangkat yang sama
        val loginB = clientUserAuthRepo.login(
            username = "kader_b",
            pin = "648291",
        )
        assertTrue(loginB is RemoteCallOutcome.Success)

        // Kader B melihat ringkasan bahwa ada 1 item terkunci namun TIDAK BISA mendekripsi payload milik Kader A
        val listForB = env.queueRepository.observeSanitizedMutations(
            currentDeviceIdProvider = { creds.clientDeviceId },
            currentUserSessionProvider = { env.userSessionStore.load() },
        ).first()
        assertEquals(1, listForB.size)
        assertTrue(listForB.first().isLockedForCurrentUser)

        val decryptByB = env.queueRepository.decryptOwnedPayload(queuedA.mutationId)
        assertTrue("Pengguna lain di perangkat sama tidak boleh mendekripsi payload Kader A", decryptByB.isFailure)
        assertTrue(decryptByB.exceptionOrNull() is SecurityException)

        val detailForB = env.queueRepository.observeMutationDetail(
            mutationId = queuedA.mutationId,
            currentDeviceIdProvider = { creds.clientDeviceId },
            currentUserSessionProvider = { env.userSessionStore.load() },
        ).first()!!
        assertNull(detailForB.maskedPayloadPreview)
        assertNotNull(detailForB.accessLockReason)

        // Jika Kader A login kembali, Kader A dapat membuka kembali payload miliknya
        env.userSessionStore.save(kaderASession)
        val decryptByA = env.queueRepository.decryptOwnedPayload(queuedA.mutationId)
        assertTrue(decryptByA.isSuccess)
        assertTrue(decryptByA.getOrThrow().contains("Persiapan imunisasi"))
    }

    @Test
    fun `20 kebijakan operasi offline memblokir seluruh operasi ONLINE_ONLY bisnis sensitif dan token di payload`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val forbiddenOps = listOf(
            DefaultSyncPolicyRegistry.OP_USER_ACCOUNT_MANAGE,
            DefaultSyncPolicyRegistry.OP_DEVICE_PAIRING_OR_REVOKE,
            DefaultSyncPolicyRegistry.OP_USER_PIN_CHANGE_OR_RESET,
            DefaultSyncPolicyRegistry.OP_SESSION_CLOSE,
            DefaultSyncPolicyRegistry.OP_VISIT_COMPLETE,
            DefaultSyncPolicyRegistry.OP_REFERRAL_APPROVE,
            DefaultSyncPolicyRegistry.OP_OFFICIAL_HISTORICAL_CORRECTION,
            DefaultSyncPolicyRegistry.OP_HOST_DIRECT_AUTHORIZATION,
            DefaultSyncPolicyRegistry.OP_CLINICAL_MEASUREMENT_SUBMIT,
            DefaultSyncPolicyRegistry.OP_CLINICAL_EXAMINATION_SUBMIT,
            DefaultSyncPolicyRegistry.OP_CLINICAL_SERVICE_SUBMIT,
            DefaultSyncPolicyRegistry.OP_CACHE_PARTICIPANTS_READ,
        )

        forbiddenOps.forEach { op ->
            val result = env.queueRepository.enqueueMutation(
                SyncEnqueueRequest(
                    entityType = "TEST_ENTITY",
                    entityId = "id_$op",
                    operationType = op,
                    baseVersion = 1L,
                    payloadJson = """{"info":"tidak boleh masuk antrean"}""",
                ),
            )
            assertTrue("Operasi $op wajib ditolak untuk antrean offline Tahap 8A", result is SyncEnqueueOutcome.BlockedByPolicy)
        }

        // Payload yang menyelundupkan token/PIN wajib ditolak
        val tokenLeakAttempt = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_leak",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"note":"coba simpan token","sessionToken":"secret_tok_abc123"}""",
            ),
        )
        assertTrue(tokenLeakAttempt is SyncEnqueueOutcome.ValidationFailed)
        assertEquals("TOKEN_IN_PAYLOAD_FORBIDDEN", (tokenLeakAttempt as SyncEnqueueOutcome.ValidationFailed).errorCode)
        assertTrue(env.mutationStore.getAllAscending().isEmpty())
    }

    @Test
    fun `21 sanitasi log menjamin NIK token autentikasi PIN dan field klinis tidak pernah muncul di log atau ringkasan`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val sensitiveNik = "3374011205980004"
        val sensitiveBearer = "Bearer tok_super_rahasia_999888777"
        val sensitivePin = "918273"

        val queued = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "note_sanitize",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"nik":"$sensitiveNik","keluhan":"Demam tinggi","note":"Catatan $sensitiveNik dengan $sensitiveBearer pin=$sensitivePin"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        env.statusManager.markRetryWait(
            mutationId = queued.mutationId,
            nextRetryAtEpochMs = currentTimeMs.get() + 5_000L,
            errorCode = "ERR_SENSITIVE_CHECK",
            errorMessage = "Gagal untuk NIK $sensitiveNik memakai $sensitiveBearer pin=$sensitivePin",
        )

        val logs = env.clientDb.clientLocalDao().getRecentSyncLogs(50)
        assertTrue(logs.isNotEmpty())
        logs.forEach { log ->
            assertFalse("NIK tidak boleh bocor ke client_sync_logs", log.message.contains(sensitiveNik))
            assertFalse("Token Bearer tidak boleh bocor ke client_sync_logs", log.message.contains("tok_super_rahasia_999888777"))
            assertFalse("PIN tidak boleh bocor ke client_sync_logs", log.message.contains(sensitivePin))
        }

        val summary = env.queueRepository.observeSanitizedMutations(
            currentDeviceIdProvider = { env.credentialStore.load()?.clientDeviceId },
            currentUserSessionProvider = { env.userSessionStore.load() },
        ).first().single()
        assertFalse(summary.lastErrorSafeMessage.orEmpty().contains(sensitiveNik))
        assertFalse(summary.lastErrorSafeMessage.orEmpty().contains("tok_super_rahasia_999888777"))

        val detail = env.queueRepository.observeMutationDetail(
            mutationId = queued.mutationId,
            currentDeviceIdProvider = { env.credentialStore.load()?.clientDeviceId },
            currentUserSessionProvider = { env.userSessionStore.load() },
        ).first()!!
        val preview = detail.maskedPayloadPreview.orEmpty()
        assertTrue(preview.contains("[TERLINDUNG]"))
        assertFalse(preview.contains(sensitiveNik))
        assertFalse(preview.contains("Demam tinggi"))
        assertFalse(preview.contains("tok_super_rahasia_999888777"))
    }

    @Test
    fun `22 migrasi non destruktif database Client v1 ke v2 mempertahankan data lama dan backfill sequence number`(): Unit = runBlocking {
        val migDbName = "test_client_mig_v1_v2_${UUID.randomUUID()}.db"
        val dbFile = context.getDatabasePath(migDbName)
        dbFile.parentFile?.mkdirs()

        // Bangun skema Client v1 persis sesuai 1.json lalu isi data v1
        val v1Helper = createClientV1OpenHelper(migDbName)
        v1Helper.writableDatabase.use { db ->
            db.execSQL(
                """
                INSERT INTO `client_device_state` (
                    state_id, paired_host_device_id, paired_host_ip, paired_host_port, last_sync_epoch_ms, updated_at
                ) VALUES (
                    'singleton_client_state', 'host_v1_001', '192.168.43.1', 8443, 1700000000000, 1700000000000
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `client_cached_participants` (
                    participant_id, family_id, participant_code, full_name, normalized_name,
                    birth_date, primary_category, address, primary_contact, qr_token,
                    version, is_deleted, synced_at
                ) VALUES (
                    'psr_c1', NULL, 'PM-C1', 'Balita Cache V1', 'balita cache v1',
                    '2024-01-10', 'BAYI_BALITA', 'Jl. Melati 1', NULL, 'POSMAWAR:PID:1',
                    1, 0, 1700000000000
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `client_pending_mutations` (
                    mutation_id, entity_type, entity_id, operation_type, base_version,
                    payload_json, idempotency_key, actor_user_id, status, retry_count,
                    created_at, updated_at
                ) VALUES (
                    'mut_v1_legacy', 'OPERATIONAL_NOTE', 'note_v1', 'OFFLINE_DRAFT_NOTE', 1,
                    '{"note":"legacy v1"}', 'idem_v1_legacy', 'usr_v1', 'PENDING', 0,
                    1700000001000, 1700000001000
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `client_sync_logs` (
                    log_id, mutation_id, outcome, message, logged_at
                ) VALUES (
                    'log_v1_legacy', 'mut_v1_legacy', 'PENDING', 'Log v1 lama', 1700000001000
                )
                """.trimIndent(),
            )
        }
        v1Helper.close()

        // Buka dengan PosMawarClientDatabase.build() (v3 + MIGRATION_1_2 + MIGRATION_2_3)
        val v2Db = PosMawarClientDatabase.build(context, migDbName)
        clientDbsToClean += v2Db to migDbName

        assertEquals(DatabaseConstants.CLIENT_DATABASE_VERSION, v2Db.openHelper.readableDatabase.version)
        val cached = v2Db.clientLocalDao().observeCachedParticipants().first()
        assertEquals(1, cached.size)
        assertEquals("Balita Cache V1", cached.first().fullName)

        val legacyMut = v2Db.clientLocalDao().getMutationById("mut_v1_legacy")
        assertNotNull("Mutasi v1 wajib bertahan setelah migrasi v1->v2", legacyMut)
        assertEquals(1L, legacyMut!!.sequenceNumber)
        assertEquals(1700000001000L, legacyMut.createdAtClient)
        assertEquals("host_v1_001", legacyMut.clientDeviceId)
        assertEquals(DatabaseConstants.ClientMutationStatus.PENDING, legacyMut.status)

        val state = v2Db.clientLocalDao().getClientDeviceState()
        assertNotNull(state)
        assertEquals(1L, state!!.lastSequenceNumber)
        assertEquals(DatabaseConstants.ClientConnectionStatus.OFFLINE, state.connectionStatus)

        val logs = v2Db.clientLocalDao().observeLogsForMutation("mut_v1_legacy").first()
        assertEquals(1, logs.size)
        assertEquals("Log v1 lama", logs.first().message)

        // Pastikan DB Host tetap berjalan non-destruktif pada skema terbaru
        assertEquals(14, DatabaseConstants.HOST_DATABASE_VERSION)
    }

    // -----------------------------------------------------------------------------------------
    // 23. PENGUJIAN UI COMPOSE (BANNER, SYNC STATUS SCREEN, PENDING LIST, MUTATION DETAIL)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `23 UI status sinkronisasi daftar antrean dan detail mutasi menampilkan status dan isolasi dengan benar`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()

        // Enqueue 1 mutasi milik Ketua, dan 1 mutasi milik Kader lain untuk menguji isolasi tampilan
        env.userAuthManager.createUser(
            actorSessionToken = env.ketuaSessionToken,
            username = "kader_ui_other",
            fullName = "Kader Lain UI",
            nickname = "Kader UI",
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            initialPin = "551234",
        )
        val qOwner = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = "OPERATIONAL_NOTE",
                entityId = "ui_note_owner",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"nik":"3374019999990001","note":"Draf untuk UI"}""",
            ),
        ) as SyncEnqueueOutcome.Queued

        // Tambahkan 1 baris milik kader lain secara langsung untuk menguji badge terkunci
        env.clientDb.clientLocalDao().enqueueMutationAtomically(
            mutationTemplate = ClientPendingMutationEntity(
                mutationId = "mut_other_owner_ui",
                clientDeviceId = env.credentialStore.load()!!.clientDeviceId,
                entityType = "OPERATIONAL_NOTE",
                entityId = "ui_note_other",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = """{"encVersion":1,"ivBase64":"x","cipherBase64":"y"}""",
                isPayloadEncrypted = true,
                idempotencyKey = "idem_other_ui_1",
                sequenceNumber = 0L,
                actorUserId = "usr_other_999",
                status = DatabaseConstants.ClientMutationStatus.CONFLICT,
                lastErrorCode = "VERSION_CONFLICT",
                lastErrorMessage = "Konflik versi Host",
                createdAtClient = currentTimeMs.get(),
                createdAt = currentTimeMs.get(),
                updatedAt = currentTimeMs.get(),
            ),
            initialLogMessage = "Mutasi kader lain berstatus konflik",
            connectionStatus = DatabaseConstants.ClientConnectionStatus.OFFLINE,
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
            ),
            credentialStore = env.credentialStore,
            userSessionStore = env.userSessionStore,
        )
        viewModel.checkConnectivityNow("UI_TEST")

        val activeUiScreen = androidx.compose.runtime.mutableStateOf("BANNER_CERT")

        composeRule.setContent {
            PosMawarTheme {
                when (activeUiScreen.value) {
                    "BANNER_CERT" -> SyncStatusBannerCard(
                        syncStatus = com.example.core.sync.SyncStatusSnapshot(
                            connection = ClientConnectionSnapshot(
                                connectionState = ClientConnectionState.CERTIFICATE_ERROR,
                                certPinStatus = CertificatePinStatus.PIN_MISMATCH,
                                deviceAuthStatus = DeviceAuthCheckStatus.VALID,
                                userSessionStatus = UserSessionCheckStatus.VALID,
                                lastConnectedAtEpochMs = currentTimeMs.get(),
                                safeStatusMessage = "Pin TLS tidak cocok",
                            ),
                            counts = com.example.core.sync.SyncQueueCounts(pendingCount = 2, conflictCount = 1),
                        ),
                        deviceMode = DeviceMode.CLIENT,
                        onCheckConnection = {},
                        onOpenSyncStatus = {},
                        onOpenPendingMutations = {},
                    )

                    "BANNER_AUTH" -> SyncStatusBannerCard(
                        syncStatus = com.example.core.sync.SyncStatusSnapshot(
                            connection = ClientConnectionSnapshot(
                                connectionState = ClientConnectionState.AUTH_REQUIRED,
                                certPinStatus = CertificatePinStatus.PINNED_OK,
                                deviceAuthStatus = DeviceAuthCheckStatus.VALID,
                                userSessionStatus = UserSessionCheckStatus.EXPIRED_OR_INVALID,
                                lastErrorCode = "USER_SESSION_EXPIRED",
                                safeStatusMessage = "Sesi kader berakhir",
                            ),
                            counts = com.example.core.sync.SyncQueueCounts(pendingCount = 1),
                        ),
                        deviceMode = DeviceMode.CLIENT,
                        onCheckConnection = {},
                        onOpenSyncStatus = {},
                        onOpenPendingMutations = {},
                    )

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

                    "DETAIL_OWNER" -> MutationDetailScreen(
                        viewModel = viewModel,
                        mutationId = qOwner.mutationId,
                        onBack = {},
                    )

                    "DETAIL_OTHER" -> MutationDetailScreen(
                        viewModel = viewModel,
                        mutationId = "mut_other_owner_ui",
                        onBack = {},
                    )
                }
            }
        }

        // A1. Uji SyncStatusBannerCard untuk CERTIFICATE_ERROR
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sync_banner_state_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_banner_cert_error").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_banner_meta_text").assertIsDisplayed()

        // A2. Uji SyncStatusBannerCard untuk AUTH_REQUIRED
        composeRule.runOnUiThread { activeUiScreen.value = "BANNER_AUTH" }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sync_banner_auth_warning").assertIsDisplayed()

        // B. Uji SyncStatusScreen menampilkan status koneksi, hitungan antrean, dan klasifikasi kebijakan
        composeRule.runOnUiThread { activeUiScreen.value = "SYNC_STATUS" }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasTestTag("sync_screen_connection_badge"))
        composeRule.onNodeWithTag("sync_screen_connection_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasTestTag("sync_status_check_button"))
        composeRule.onNodeWithTag("sync_status_check_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sync_status_list").performScrollToNode(hasTestTag("sync_status_open_queue_button"))
        composeRule.onNodeWithTag("sync_status_open_queue_button").performScrollTo().assertIsDisplayed()

        // C. Uji PendingMutationListScreen: tidak ada hapus massal, tidak ada NIK mentah, ada item terkunci
        composeRule.runOnUiThread { activeUiScreen.value = "PENDING_LIST" }
        composeRule.waitUntil(3_000L) {
            composeRule.onAllNodes(hasTestTag("mutation_item_mut_other_owner_ui")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("pending_mutations_list").performScrollToNode(hasTestTag("mutation_item_mut_other_owner_ui"))
        composeRule.onNodeWithTag("mutation_item_mut_other_owner_ui").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Terkunci akun pemilik").assertIsDisplayed()
        composeRule.onNodeWithTag("pending_mutations_list").performScrollToNode(hasTestTag("mutation_item_${qOwner.mutationId}"))
        composeRule.onNodeWithTag("mutation_item_${qOwner.mutationId}").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Hapus Semua", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("3374019999990001", substring = true).fetchSemanticsNodes().size)

        // D. Uji MutationDetailScreen untuk mutasi milik sendiri (masked preview)
        composeRule.runOnUiThread { activeUiScreen.value = "DETAIL_OWNER" }
        composeRule.waitUntil(3_000L) {
            composeRule.onAllNodes(hasTestTag("mutation_detail_list")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mutation_detail_list").performScrollToNode(hasTestTag("mutation_detail_payload_preview"))
        composeRule.onNodeWithTag("mutation_detail_payload_preview", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("3374019999990001", substring = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("mutation_detail_list").performScrollToNode(hasTestTag("mutation_detail_cancel_button"))
        composeRule.onNodeWithTag("mutation_detail_cancel_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mutation_detail_cancel_button").assertHasClickAction()

        // E. Detail mutasi kader lain harus menampilkan banner terkunci & menyembunyikan tombol batalkan
        composeRule.runOnUiThread { activeUiScreen.value = "DETAIL_OTHER" }
        composeRule.waitUntil(3_000L) {
            composeRule.onAllNodes(hasTestTag("mutation_detail_list")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mutation_detail_list").performScrollToNode(hasTestTag("mutation_detail_locked_banner"))
        composeRule.onNodeWithTag("mutation_detail_locked_banner").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("mutation_detail_cancel_button")).fetchSemanticsNodes().size)

        // F. Pembatalan terkendali mutasi milik sendiri memperbarui status layar detail menjadi Dibatalkan (CANCELLED)
        composeRule.runOnUiThread { activeUiScreen.value = "DETAIL_OWNER" }
        composeRule.waitUntil(3_000L) {
            composeRule.onAllNodes(hasTestTag("mutation_detail_list")).fetchSemanticsNodes().isNotEmpty()
        }
        viewModel.cancelSingleMutation(qOwner.mutationId, "Dibatalkan saat uji UI terkendali")
        composeRule.waitUntil(3_000L) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            composeRule.onAllNodes(hasText("Dibatalkan", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, composeRule.onAllNodes(hasTestTag("mutation_detail_cancel_button")).fetchSemanticsNodes().size)
    }

    // -----------------------------------------------------------------------------------------
    // HELPERS
    // -----------------------------------------------------------------------------------------

    private data class Stage8ATestEnv(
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
        val serverMgr = LocalHostServerManager(
            databaseController = dbManager,
            identityStore = identityStore,
            networkStateProvider = networkProvider,
            certificateManager = certMgr,
            pairingManager = pairingMgr,
            authValidator = pairingMgr,
            userAuthManager = userAuthMgr,
            bindHostOverride = "127.0.0.1",
        ).also { serversToClean += it }

        return HostStack(serverMgr, pairingMgr, userAuthMgr)
    }

    private suspend fun bootstrapPairedAndLoggedInClient(): Stage8ATestEnv {
        val hostStack = buildHostStack()
        val port = findPort()
        assertTrue(hostStack.serverManager.start(port) is HostServerStartResult.Started)

        val ketua = hostStack.userAuthManager.bootstrapInitialKetua(
            username = "ketua_stage8a",
            fullName = "Ibu Ketua Stage 8A",
            pin = "739152",
            nickname = "Bu Ketua",
        )

        val clientDbName = "test_stage8a_client_${UUID.randomUUID()}.db"
        val clientDb = PosMawarClientDatabase.build(context, clientDbName)
        clientDbsToClean += clientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage8a_cli_cred_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val sessFile = File(context.noBackupFilesDir, "stage8a_cli_sess_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("stage8a_cc_${UUID.randomUUID()}"))
        val sessStore = ClientUserSessionStore(sessFile, AndroidKeyStoreMasterKeyProvider("stage8a_cs_${UUID.randomUUID()}"))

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
            username = "ketua_stage8a",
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
            masterKeyProvider = AndroidKeyStoreMasterKeyProvider("stage8a_mut_${UUID.randomUUID()}"),
        )
        val queueRepo = DefaultSyncQueueRepository(
            mutationStore = store,
            statusManager = statusMgr,
            policyRegistry = DefaultSyncPolicyRegistry(),
            payloadProtector = protector,
            credentialStore = credStore,
            userSessionStore = sessStore,
            clock = { currentTimeMs.get() },
        )

        return Stage8ATestEnv(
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
            ketuaUserId = ketua.user.userId,
            ketuaSessionToken = ketuaSessionToken,
            port = port,
        )
    }

    private fun createClientV1OpenHelper(dbName: String): SupportSQLiteOpenHelper {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_cached_families` (`family_id` TEXT NOT NULL, `head_of_family_name` TEXT NOT NULL, `address` TEXT NOT NULL, `rw` TEXT NOT NULL, `version` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `synced_at` INTEGER NOT NULL, PRIMARY KEY(`family_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_families_head_of_family_name` ON `client_cached_families` (`head_of_family_name`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_families_is_deleted` ON `client_cached_families` (`is_deleted`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_cached_participants` (`participant_id` TEXT NOT NULL, `family_id` TEXT, `participant_code` TEXT NOT NULL, `full_name` TEXT NOT NULL, `normalized_name` TEXT NOT NULL, `birth_date` TEXT NOT NULL, `primary_category` TEXT NOT NULL, `address` TEXT NOT NULL, `primary_contact` TEXT, `qr_token` TEXT, `version` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `synced_at` INTEGER NOT NULL, PRIMARY KEY(`participant_id`))")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_client_cached_participants_participant_code` ON `client_cached_participants` (`participant_code`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_participants_family_id` ON `client_cached_participants` (`family_id`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_participants_primary_category_is_deleted` ON `client_cached_participants` (`primary_category`, `is_deleted`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_participants_normalized_name` ON `client_cached_participants` (`normalized_name`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_cached_sessions` (`session_id` TEXT NOT NULL, `session_code` TEXT NOT NULL, `session_date` TEXT NOT NULL, `title` TEXT NOT NULL, `status` TEXT NOT NULL, `version` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `synced_at` INTEGER NOT NULL, PRIMARY KEY(`session_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_sessions_session_date` ON `client_cached_sessions` (`session_date`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_sessions_is_deleted` ON `client_cached_sessions` (`is_deleted`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_pending_mutations` (`mutation_id` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `entity_id` TEXT NOT NULL, `operation_type` TEXT NOT NULL, `base_version` INTEGER NOT NULL, `payload_json` TEXT NOT NULL, `idempotency_key` TEXT NOT NULL, `actor_user_id` TEXT, `status` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`mutation_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_pending_mutations_status` ON `client_pending_mutations` (`status`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_pending_mutations_entity_type_entity_id` ON `client_pending_mutations` (`entity_type`, `entity_id`)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_client_pending_mutations_idempotency_key` ON `client_pending_mutations` (`idempotency_key`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_sync_logs` (`log_id` TEXT NOT NULL, `mutation_id` TEXT, `outcome` TEXT NOT NULL, `message` TEXT NOT NULL, `logged_at` INTEGER NOT NULL, PRIMARY KEY(`log_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_sync_logs_logged_at` ON `client_sync_logs` (`logged_at`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_device_state` (`state_id` TEXT NOT NULL, `paired_host_device_id` TEXT, `paired_host_ip` TEXT, `paired_host_port` INTEGER, `last_sync_epoch_ms` INTEGER, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`state_id`))")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            )
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config)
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
