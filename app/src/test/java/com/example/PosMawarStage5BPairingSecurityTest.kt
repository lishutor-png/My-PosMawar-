package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerErrorCode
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
import com.example.core.pairing.HostPairingQrCodec
import com.example.core.pairing.HostPairingQrPayload
import com.example.core.pairing.HostPairingVaultStore
import com.example.core.pairing.HostQrParseResult
import com.example.core.pairing.HostQrValidationErrorCode
import com.example.core.pairing.PairingDeviceStatus
import com.example.core.pairing.PairingInvitationStatus
import com.example.core.pairing.PairingSecurityException
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.core.pairing.TlsPinningException
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.service.HostServerForegroundService
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import kotlinx.coroutines.delay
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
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
class PosMawarStage5BPairingSecurityTest {

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var clientDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var clientDb: PosMawarClientDatabase
    private lateinit var identityStore: HostIdentityStore
    private lateinit var tlsFile: File
    private lateinit var hostVaultFile: File
    private lateinit var clientCredFile: File
    private lateinit var sharedHostTlsMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var sharedHostVaultMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var sharedClientMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var currentTimeMs: AtomicLong
    private lateinit var networkProvider: StaticTestNetworkProvider

    private val managersToClean = mutableListOf<LocalHostServerManager>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("posmawar_host_server_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        hostDbName = "test_stage5b_host_${UUID.randomUUID()}.db"
        clientDbName = "test_stage5b_client_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        clientDb = Room.databaseBuilder(
            context,
            PosMawarClientDatabase::class.java,
            clientDbName,
        ).allowMainThreadQueries().build()

        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage5b_tls_${UUID.randomUUID()}.json")
        hostVaultFile = File(context.noBackupFilesDir, "stage5b_host_vault_${UUID.randomUUID()}.json")
        clientCredFile = File(context.noBackupFilesDir, "stage5b_client_cred_${UUID.randomUUID()}.json")

        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("test_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("test_hv_${UUID.randomUUID()}")
        sharedClientMasterKey = AndroidKeyStoreMasterKeyProvider("test_cli_${UUID.randomUUID()}")
        currentTimeMs = AtomicLong(1_760_000_000_000L)

        networkProvider = StaticTestNetworkProvider(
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
            HostServerForegroundService.testServerManagerProvider = null
            managersToClean.forEach { manager ->
                runCatching { manager.stop(explicitUserAction = false) }
                runCatching { manager.shutdownObserver() }
            }
            managersToClean.clear()
            runCatching { dbManager.closeHostDatabase() }
            runCatching { dbManager.clientDatabase.close() }
            runCatching { clientDb.close() }
            runCatching { context.deleteDatabase(hostDbName) }
            runCatching { context.deleteDatabase(clientDbName) }
            listOf(tlsFile, hostVaultFile, clientCredFile).forEach { runCatching { it.delete() } }
        }
    }

    private fun buildHostStack(
        accessTtlMs: Long = 15 * 60_000L,
        refreshTtlMs: Long = 30L * 24 * 60 * 60_000L,
    ): Pair<LocalHostServerManager, HostPairingManager> {
        val certMgr = HostCertificateManager(
            storageFile = tlsFile,
            masterKeyProvider = sharedHostTlsMasterKey,
            clock = { currentTimeMs.get() },
        )
        val vaultStore = HostPairingVaultStore(
            storageFile = hostVaultFile,
            masterKeyProvider = sharedHostVaultMasterKey,
        )
        val pairingMgr = HostPairingManager(
            databaseController = dbManager,
            identityStore = identityStore,
            certificateManager = certMgr,
            vaultStore = vaultStore,
            clock = { currentTimeMs.get() },
            accessTokenTtlMs = accessTtlMs,
            refreshTokenTtlMs = refreshTtlMs,
        )
        val serverMgr = LocalHostServerManager(
            databaseController = dbManager,
            identityStore = identityStore,
            networkStateProvider = networkProvider,
            certificateManager = certMgr,
            pairingManager = pairingMgr,
            authValidator = pairingMgr,
            bindHostOverride = "127.0.0.1",
        ).also { managersToClean += it }
        return serverMgr to pairingMgr
    }

    private fun buildClientRepo(
        credFile: File = clientCredFile,
        keyProvider: AndroidKeyStoreMasterKeyProvider = sharedClientMasterKey,
        localDb: PosMawarClientDatabase = clientDb,
        deviceLabel: String = "Samsung Kader A",
        modelLabel: String = "SM-A546E",
    ): ClientPairingRepository {
        return ClientPairingRepository(
            clientDatabase = localDb,
            credentialStore = ClientSecureCredentialStore(credFile, keyProvider),
            clock = { currentTimeMs.get() },
            deviceNameProvider = { deviceLabel },
            deviceModelProvider = { modelLabel },
            osVersionProvider = { "Android 15" },
        )
    }

    private fun findPort(): Int {
        return ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
    }

    @Test
    fun `1 host pairing QR codec encode decode round trip succeeds`() {
        val payload = HostPairingQrPayload(
            hostUuid = "host-uuid-1234",
            hostName = "Posyandu Mawar Indah",
            ipAddress = "192.168.43.1",
            port = 8787,
            invitationId = "inv-abc",
            inviteToken = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890abcd",
            expiresAtEpochMs = currentTimeMs.get() + 180_000L,
            certFingerprintSha256 = "A1".repeat(32),
        )
        val encoded = HostPairingQrCodec.encode(payload)
        assertTrue(encoded.startsWith(HostPairingQrCodec.PREFIX))
        val parsed = HostPairingQrCodec.parseAndValidate(encoded, nowEpochMs = currentTimeMs.get())
        assertTrue(parsed is HostQrParseResult.Valid)
        val decoded = (parsed as HostQrParseResult.Valid).payload
        assertEquals(payload.hostUuid, decoded.hostUuid)
        assertEquals(payload.ipAddress, decoded.ipAddress)
        assertEquals(payload.port, decoded.port)
        assertEquals(payload.invitationId, decoded.invitationId)
        assertEquals(payload.inviteToken, decoded.inviteToken)
        assertEquals(payload.certFingerprintSha256, decoded.certFingerprintSha256)
    }

    @Test
    fun `2 participant QR POSMAWAR PID is strictly rejected as wrong QR type`() {
        val participantQr = IdGenerator.newParticipantQrToken()
        assertTrue(participantQr.startsWith(IdGenerator.PARTICIPANT_QR_PREFIX))

        val parsed = HostPairingQrCodec.parseAndValidate(participantQr)
        assertTrue(parsed is HostQrParseResult.Invalid)
        assertEquals(
            HostQrValidationErrorCode.PARTICIPANT_QR_NOT_HOST,
            (parsed as HostQrParseResult.Invalid).code,
        )
    }

    @Test
    fun `3 expired host pairing QR is rejected by codec and host server`(): Unit = runBlocking {
        val (serverMgr, pairingMgr) = buildHostStack()
        val port = findPort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val invitation = pairingMgr.generateInvitation("127.0.0.1", port, ttlMs = 15_000L)
        currentTimeMs.addAndGet(30_000L)

        // Ditolak langsung oleh codec Client
        val parsed = HostPairingQrCodec.parseAndValidate(invitation.qrPayloadString, nowEpochMs = currentTimeMs.get())
        assertTrue(parsed is HostQrParseResult.Invalid)
        assertEquals(HostQrValidationErrorCode.EXPIRED, (parsed as HostQrParseResult.Invalid).code)

        // Ditolak juga oleh endpoint Host /pairing/request dengan 410
        val decoded = (HostPairingQrCodec.parseAndValidate(
            invitation.qrPayloadString,
            nowEpochMs = currentTimeMs.get() - 25_000L,
        ) as HostQrParseResult.Valid).payload
        val clientRepo = buildClientRepo()
        val submitOutcome = clientRepo.submitRequestToHost(decoded)
        assertTrue(submitOutcome is ClientPairingStepOutcome.Failed)
        assertEquals("INVITATION_EXPIRED", (submitOutcome as ClientPairingStepOutcome.Failed).code)
    }

    @Test
    fun `4 single use QR invitation cannot be reused for a second pairing request`(): Unit = runBlocking {
        val (serverMgr, pairingMgr) = buildHostStack()
        val port = findPort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val invitation = pairingMgr.generateInvitation("127.0.0.1", port)
        val clientA = buildClientRepo()
        val firstOutcome = clientA.startPairingFromQrText(invitation.qrPayloadString)
        assertTrue(firstOutcome is ClientPairingStepOutcome.WaitingHostApproval)

        val secondFile = File(context.noBackupFilesDir, "cli2_${UUID.randomUUID()}.json")
        val clientB = buildClientRepo(
            credFile = secondFile,
            keyProvider = AndroidKeyStoreMasterKeyProvider("k2_${UUID.randomUUID()}"),
            deviceLabel = "HP Kader B",
        )
        val secondOutcome = clientB.startPairingFromQrText(invitation.qrPayloadString)
        assertTrue(secondOutcome is ClientPairingStepOutcome.Failed)
        assertEquals("INVITATION_ALREADY_USED", (secondOutcome as ClientPairingStepOutcome.Failed).code)
        secondFile.delete()
    }

    @Test
    fun `5 wrong invite token is rejected rate limited after 5 failures and audit logs do not leak secrets`(): Unit = runBlocking {
        val (serverMgr, pairingMgr) = buildHostStack()
        val port = findPort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val invitation = pairingMgr.generateInvitation("127.0.0.1", port)
        val parsed = (HostPairingQrCodec.parseAndValidate(
            invitation.qrPayloadString,
            nowEpochMs = currentTimeMs.get(),
        ) as HostQrParseResult.Valid).payload
        val forgedSecret = "WRONG_TOKEN_ATTACKER_SECRET_12345678901234"
        val forgedPayload = parsed.copy(inviteToken = forgedSecret)

        val clientRepo = buildClientRepo()
        repeat(5) {
            val res = clientRepo.submitRequestToHost(forgedPayload)
            assertTrue(res is ClientPairingStepOutcome.Failed)
            assertEquals("INVALID_INVITE_TOKEN", (res as ClientPairingStepOutcome.Failed).code)
        }

        // Percobaan ke-6 dalam window 60 detik harus dibatasi rate limiter (429)
        val sixth = clientRepo.submitRequestToHost(forgedPayload)
        assertTrue(sixth is ClientPairingStepOutcome.Failed)
        assertEquals("PAIRING_RATE_LIMITED", (sixth as ClientPairingStepOutcome.Failed).code)

        // Pastikan file vault Host tidak menyimpan token undangan plaintext & audit_logs tidak membocorkan token
        val rawVault = hostVaultFile.readText()
        assertFalse(rawVault.contains(parsed.inviteToken))
        val audits = dbManager.hostDatabase.syncSecurityDao().getPairingAuditLogs(100)
        assertTrue(audits.any { it.action == DatabaseConstants.AuditAction.PAIRING_AUTH_FAILED })
        audits.forEach { row ->
            assertFalse(row.summary.contains(parsed.inviteToken))
            assertFalse(row.summary.contains(forgedSecret))
        }
    }

    @Test
    fun `6 wrong TLS certificate fingerprint is rejected by pinned HTTPS client`(): Unit = runBlocking {
        val (serverMgr, pairingMgr) = buildHostStack()
        val port = findPort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val invitation = pairingMgr.generateInvitation("127.0.0.1", port)
        val valid = (HostPairingQrCodec.parseAndValidate(
            invitation.qrPayloadString,
            nowEpochMs = currentTimeMs.get(),
        ) as HostQrParseResult.Valid).payload
        val wrongPinPayload = valid.copy(certFingerprintSha256 = "F".repeat(64))

        val clientRepo = buildClientRepo()
        val outcome = clientRepo.submitRequestToHost(wrongPinPayload)
        assertTrue(outcome is ClientPairingStepOutcome.Failed)
        assertEquals("TLS_PIN_MISMATCH", (outcome as ClientPairingStepOutcome.Failed).code)

        // Uji langsung factory pinning melempar TlsPinningException
        val badClient = PinnedHttpsClientFactory.buildPinnedClient("0".repeat(64))
        var threwPinError = false
        try {
            PinnedHttpsClientFactory.executeGet(badClient, "https://127.0.0.1:$port/api/v1/health")
        } catch (_: TlsPinningException) {
            threwPinError = true
        }
        assertTrue(threwPinError)
    }

    @Test
    fun `7 and 8 full HTTPS TLS pairing succeeds and plaintext HTTP is rejected`(): Unit = runBlocking {
        val (serverMgr, pairingMgr) = buildHostStack()
        val port = findPort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        // Plaintext HTTP wajib ditolak oleh PinnedHttpsClientFactory dan oleh Netty TLS socket
        val pinnedClient = PinnedHttpsClientFactory.buildPinnedClient(serverMgr.status.value.certFingerprintSha256!!)
        var httpBlockedByClientFactory = false
        try {
            PinnedHttpsClientFactory.executeGet(pinnedClient, "http://127.0.0.1:$port/api/v1/health")
        } catch (_: TlsPinningException) {
            httpBlockedByClientFactory = true
        }
        assertTrue(httpBlockedByClientFactory)
        assertTrue(
            runCatching {
                HttpClient(CIO).use { it.get("http://127.0.0.1:$port/api/v1/health") }
            }.isFailure,
        )

        // Full HTTPS pairing flow
        val invitation = pairingMgr.generateInvitation("127.0.0.1", port)
        val clientRepo = buildClientRepo()
        val waiting = clientRepo.startPairingFromQrText(invitation.qrPayloadString)
            as ClientPairingStepOutcome.WaitingHostApproval

        // Sebelum Host approve: status masih PENDING dan tidak ada auto-approve
        val stillPending = clientRepo.pollOnce(waiting)
        assertTrue(stillPending is ClientPairingStepOutcome.WaitingHostApproval)

        // Host approve secara manual
        pairingMgr.approveDeviceRequest(waiting.clientDeviceId)
        val paired = clientRepo.pollOnce(waiting) as ClientPairingStepOutcome.Paired
        assertEquals(PairingDeviceStatus.ACTIVE, paired.credentials.pairingStatus)
        assertTrue(paired.credentials.accessToken.length >= 32)
        assertTrue(paired.credentials.refreshToken.length >= 32)
    }

    @Test
    fun `9 and 10 host reject denies pairing without issuing any token`(): Unit = runBlocking {
        val (serverMgr, pairingMgr) = buildHostStack()
        val port = findPort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val invitation = pairingMgr.generateInvitation("127.0.0.1", port)
        val clientRepo = buildClientRepo()
        val waiting = clientRepo.startPairingFromQrText(invitation.qrPayloadString)
            as ClientPairingStepOutcome.WaitingHostApproval

        pairingMgr.rejectDeviceRequest(waiting.clientDeviceId, "Perangkat tidak dikenal")
        val pollRes = clientRepo.pollOnce(waiting)
        assertTrue(pollRes is ClientPairingStepOutcome.Rejected)
        assertNull(ClientSecureCredentialStore(clientCredFile, sharedClientMasterKey).load())

        val devRecord = pairingMgr.getRegisteredDevice(waiting.clientDeviceId)!!
        assertEquals(PairingDeviceStatus.REJECTED, devRecord.pairingStatus)
        assertNull(devRecord.accessTokenHashSha256)
        assertNull(devRecord.refreshTokenHashSha256)
        assertNull(devRecord.pendingAccessTokenPlain)
    }

    @Test
    fun `11 and 12 multiple clients get unique credentials and admin endpoints forbid client tokens`(): Unit = runBlocking {
        val (serverMgr, pairingMgr) = buildHostStack()
        val port = findPort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val client1Repo = buildClientRepo(deviceLabel = "Kader Meja 1")
        val inv1 = pairingMgr.generateInvitation("127.0.0.1", port)
        val w1 = client1Repo.startPairingFromQrText(inv1.qrPayloadString) as ClientPairingStepOutcome.WaitingHostApproval
        pairingMgr.approveDeviceRequest(w1.clientDeviceId)
        val creds1 = (client1Repo.pollOnce(w1) as ClientPairingStepOutcome.Paired).credentials

        val cred2File = File(context.noBackupFilesDir, "cli_multi_${UUID.randomUUID()}.json")
        val client2Repo = buildClientRepo(
            credFile = cred2File,
            keyProvider = AndroidKeyStoreMasterKeyProvider("k_multi_${UUID.randomUUID()}"),
            deviceLabel = "Kader Meja 2",
        )
        val inv2 = pairingMgr.generateInvitation("127.0.0.1", port)
        val w2 = client2Repo.startPairingFromQrText(inv2.qrPayloadString) as ClientPairingStepOutcome.WaitingHostApproval
        pairingMgr.approveDeviceRequest(w2.clientDeviceId)
        val creds2 = (client2Repo.pollOnce(w2) as ClientPairingStepOutcome.Paired).credentials

        assertNotEquals(creds1.clientDeviceId, creds2.clientDeviceId)
        assertNotEquals(creds1.accessToken, creds2.accessToken)
        assertNotEquals(creds1.refreshToken, creds2.refreshToken)

        // Client DB menyimpan host pairing state
        val clientState = clientDb.clientLocalDao().getClientDeviceState()
        assertNotNull(clientState)
        assertEquals(creds1.hostUuid, clientState!!.pairedHostDeviceId)
        assertEquals("127.0.0.1", clientState.pairedHostIp)
        assertEquals(port, clientState.pairedHostPort)

        // Endpoint admin wajib memblokir token Client dengan 403 Forbidden
        val pinned = PinnedHttpsClientFactory.buildPinnedClient(creds1.pinnedCertFingerprintSha256)
        val adminPing = PinnedHttpsClientFactory.executeGet(
            pinned,
            "https://127.0.0.1:$port/api/v1/admin/ping",
            headers = mapOf("Authorization" to "Bearer ${creds1.accessToken}"),
        )
        assertEquals(403, adminPing.statusCode)
        val adminApprove = PinnedHttpsClientFactory.executePostJson(
            pinned,
            "https://127.0.0.1:$port/api/v1/admin/pairing/approve",
            "{}",
            headers = mapOf("Authorization" to "Bearer ${creds1.accessToken}"),
        )
        assertEquals(403, adminApprove.statusCode)

        // Sedangkan /client/status berhasil 200
        assertTrue(client1Repo.verifyConnectionStatus().isSuccess)
        cred2File.delete()
    }

    @Test
    fun `13 and 14 expired access token is rejected and refresh rotates tokens invalidating old refresh`(): Unit = runBlocking {
        val (serverMgr, pairingMgr) = buildHostStack(accessTtlMs = 5_000L)
        val port = findPort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val inv = pairingMgr.generateInvitation("127.0.0.1", port)
        val clientRepo = buildClientRepo()
        val waiting = clientRepo.startPairingFromQrText(inv.qrPayloadString) as ClientPairingStepOutcome.WaitingHostApproval
        pairingMgr.approveDeviceRequest(waiting.clientDeviceId)
        val initialCreds = (clientRepo.pollOnce(waiting) as ClientPairingStepOutcome.Paired).credentials

        // Majukan waktu melewati masa berlaku access token (5 detik)
        currentTimeMs.addAndGet(10_000L)
        val verifyExpired = clientRepo.verifyConnectionStatus()
        assertTrue(verifyExpired.isFailure)
        val ex = verifyExpired.exceptionOrNull() as PairingSecurityException
        assertEquals("ACCESS_TOKEN_EXPIRED", ex.code)

        // Refresh berhasil dan merotasi access + refresh token
        val rotatedRes = clientRepo.refreshAccessToken()
        assertTrue(rotatedRes.isSuccess)
        val rotatedCreds = rotatedRes.getOrThrow()
        assertNotEquals(initialCreds.accessToken, rotatedCreds.accessToken)
        assertNotEquals(initialCreds.refreshToken, rotatedCreds.refreshToken)

        // Sekarang /client/status berhasil dengan token baru
        assertTrue(clientRepo.verifyConnectionStatus().isSuccess)

        // Memakai ulang refresh token LAMA wajib ditolak (401 INVALID_REFRESH_TOKEN)
        val pinned = PinnedHttpsClientFactory.buildPinnedClient(rotatedCreds.pinnedCertFingerprintSha256)
        val replayBody = JSONObject().apply {
            put("clientDeviceId", initialCreds.clientDeviceId)
            put("refreshToken", initialCreds.refreshToken)
        }.toString()
        val replayResp = PinnedHttpsClientFactory.executePostJson(
            pinned,
            "https://127.0.0.1:$port/api/v1/auth/refresh",
            replayBody,
        )
        assertEquals(401, replayResp.statusCode)
        assertEquals("INVALID_REFRESH_TOKEN", JSONObject(replayResp.body).getString("error"))
    }

    @Test
    fun `15 device revocation immediately invalidates active access and refresh tokens`(): Unit = runBlocking {
        val (serverMgr, pairingMgr) = buildHostStack()
        val port = findPort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val inv = pairingMgr.generateInvitation("127.0.0.1", port)
        val clientRepo = buildClientRepo()
        val waiting = clientRepo.startPairingFromQrText(inv.qrPayloadString) as ClientPairingStepOutcome.WaitingHostApproval
        pairingMgr.approveDeviceRequest(waiting.clientDeviceId)
        val creds = (clientRepo.pollOnce(waiting) as ClientPairingStepOutcome.Paired).credentials
        assertTrue(clientRepo.verifyConnectionStatus().isSuccess)

        // Host mencabut akses Client
        val revoked = pairingMgr.revokeDeviceAccess(creds.clientDeviceId, "HP kader hilang")
        assertEquals(PairingDeviceStatus.REVOKED, revoked.pairingStatus)
        val dbDevice = dbManager.hostDatabase.managementDao().getDeviceById(creds.clientDeviceId)!!
        assertFalse(dbDevice.isTrusted)

        // Access token yang sebelumnya valid wajib langsung ditolak
        val statusAfterRevoke = clientRepo.verifyConnectionStatus()
        assertTrue(statusAfterRevoke.isFailure)

        // Refresh token juga wajib langsung ditolak (403 DEVICE_REVOKED)
        val refreshAfterRevoke = clientRepo.refreshAccessToken()
        assertTrue(refreshAfterRevoke.isFailure)
        assertEquals(
            "DEVICE_REVOKED",
            (refreshAfterRevoke.exceptionOrNull() as PairingSecurityException).code,
        )
    }

    @Test
    fun `16 and 17 host and client retain pairing identity and persistent TLS cert across restart`(): Unit = runBlocking {
        val (server1, pairing1) = buildHostStack()
        val port1 = findPort()
        assertTrue(server1.start(port1) is HostServerStartResult.Started)
        val originalFingerprint = server1.status.value.certFingerprintSha256!!

        val inv = pairing1.generateInvitation("127.0.0.1", port1)
        val client1 = buildClientRepo()
        val waiting = client1.startPairingFromQrText(inv.qrPayloadString) as ClientPairingStepOutcome.WaitingHostApproval
        pairing1.approveDeviceRequest(waiting.clientDeviceId)
        val creds = (client1.pollOnce(waiting) as ClientPairingStepOutcome.Paired).credentials

        // Matikan Host server pertama (simulasi tutup aplikasi / restart layanan)
        server1.stop(explicitUserAction = false)
        server1.shutdownObserver()

        // Bangun ulang instance Host & Client dari storage persisten yang sama
        val (server2, pairing2) = buildHostStack()
        val port2 = findPort()
        assertTrue(server2.start(port2) is HostServerStartResult.Started)
        assertEquals(originalFingerprint, server2.status.value.certFingerprintSha256)
        assertEquals(
            PairingDeviceStatus.ACTIVE,
            pairing2.getRegisteredDevice(creds.clientDeviceId)?.pairingStatus,
        )

        val client2 = buildClientRepo()
        val reloadedSnap = client2.reloadFromStorage()
        assertTrue(reloadedSnap.isPaired)
        assertEquals(creds.clientDeviceId, reloadedSnap.clientDeviceId)
        assertEquals(originalFingerprint, reloadedSnap.pinnedCertFingerprintSha256)

        // Karena Host menggunakan port baru pada simulasi ini, uji langsung via pinned client + token lama
        val pinned = PinnedHttpsClientFactory.buildPinnedClient(originalFingerprint)
        val statusResp = PinnedHttpsClientFactory.executeGet(
            pinned,
            "https://127.0.0.1:$port2/api/v1/client/status",
            headers = mapOf("Authorization" to "Bearer ${creds.accessToken}"),
        )
        assertEquals(200, statusResp.statusCode)
        assertEquals(creds.clientDeviceId, JSONObject(statusResp.body).getString("clientDeviceId"))
    }

    @Test
    fun `18 host DB v4 26 tables and existing participant family visit service records stay intact`(): Unit = runBlocking {
        val now = currentTimeMs.get()
        val hostDb = dbManager.hostDatabase
        hostDb.identityDao().insertFamilyRaw(
            FamilyEntity(
                familyId = "fam-intact-5b",
                familyCardNumber = "3374010000005555",
                headOfFamilyName = "Hendra Utuh",
                address = "Jl. Mawar No. 4",
                rt = "04",
                rw = "04",
                village = "Manyaran",
                createdAt = now,
                updatedAt = now,
            ),
        )
        hostDb.identityDao().insertParticipantRaw(
            ParticipantEntity(
                participantId = "part-intact-5b",
                participantCode = "PM-05555",
                familyId = "fam-intact-5b",
                fullName = "Dewi Utuh",
                normalizedName = "dewi utuh",
                nikNormalized = "3374011111115555",
                birthDate = "1994-03-15",
                gender = "PEREMPUAN",
                primaryCategory = ParticipantCategory.IBU_HAMIL.name,
                address = "Jl. Mawar No. 4",
                guardianName = null,
                guardianRelationship = null,
                registrationNote = "Aktif",
                status = DatabaseConstants.ParticipantStatus.AKTIF,
                createdAt = now,
                updatedAt = now,
            ),
        )
        hostDb.activityDao().insertSession(
            PosyanduSessionEntity(
                sessionId = "ses-5b",
                sessionCode = "SES-2026-12",
                sessionDate = "2026-12-10",
                title = "Posyandu Desember",
                locationName = "RW 04 Manyaran",
                status = DatabaseConstants.SessionStatus.TERBUKA,
                openedByUserId = null,
                createdAt = now,
                updatedAt = now,
            ),
        )
        hostDb.activityDao().insertVisitRaw(
            VisitEntity(
                visitId = "vis-5b",
                sessionId = "ses-5b",
                participantId = "part-intact-5b",
                categoryAtVisit = ParticipantCategory.IBU_HAMIL.name,
                queueNumber = 1,
                visitStatus = DatabaseConstants.VisitStatus.SELESAI,
                arrivedAt = now,
                completedAt = now,
                recordedDeviceId = null,
                createdAt = now,
                updatedAt = now,
            ),
        )
        hostDb.examinationDao().insertService(
            ServiceEntity(
                serviceId = "srv-5b",
                visitId = "vis-5b",
                participantId = "part-intact-5b",
                serviceType = "TIMBANG_DAN_KONSELING",
                providedAt = now,
                createdAt = now,
                updatedAt = now,
            ),
        )

        val (serverMgr, pairingMgr) = buildHostStack()
        val port = findPort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)
        val inv = pairingMgr.generateInvitation("127.0.0.1", port)
        val clientRepo = buildClientRepo()
        val w = clientRepo.startPairingFromQrText(inv.qrPayloadString) as ClientPairingStepOutcome.WaitingHostApproval
        pairingMgr.approveDeviceRequest(w.clientDeviceId)
        clientRepo.pollOnce(w)
        pairingMgr.revokeDeviceAccess(w.clientDeviceId)

        // Pastikan versi DB Host sesuai skema aktif dan jumlah tabel utuh (29 tabel)
        val sqlite = hostDb.openHelper.readableDatabase
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, sqlite.version)
        val tables = mutableListOf<String>()
        sqlite.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name != 'room_master_table' AND name != 'android_metadata'").use { cursor ->
            while (cursor.moveToNext()) tables += cursor.getString(0)
        }
        assertEquals(com.example.data.repository.BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, tables.size)

        // Data peserta, keluarga, kunjungan & layanan tetap utuh
        assertEquals("Dewi Utuh", hostDb.identityDao().getActiveParticipantById("part-intact-5b")?.fullName)
        assertEquals(1, hostDb.activityDao().getVisitsForParticipant("part-intact-5b").size)
        assertEquals(1, hostDb.examinationDao().getServicesWithDetailsForVisit("vis-5b").size)
    }

    @Test
    fun `19 and 20 controlled TLS certificate rotation and dataSync FGS timeout work safely`(): Unit = runBlocking {
        val (serverMgr, _) = buildHostStack()
        HostServerForegroundService.testServerManagerProvider = { serverMgr }
        val port = findPort()

        val startIntent = Intent(context, HostServerForegroundService::class.java).apply {
            action = HostServerForegroundService.ACTION_START_HOST_SERVER
            putExtra(HostServerForegroundService.EXTRA_PORT, port)
        }
        val service = Robolectric.buildService(HostServerForegroundService::class.java, startIntent)
            .create().startCommand(0, 0).get()

        val deadline = System.currentTimeMillis() + 5000L
        while (!serverMgr.status.value.isRunning && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(40L)
        }
        assertTrue(serverMgr.status.value.isRunning)
        val oldFp = serverMgr.status.value.certFingerprintSha256!!

        // Rotasi sertifikat secara terkontrol
        val newFp = serverMgr.rotateCertificateAndRestartIfRunning("Rotasi uji berkala")
        assertNotEquals(oldFp, newFp)
        assertTrue(serverMgr.status.value.isRunning)
        assertEquals(newFp, serverMgr.status.value.certFingerprintSha256)

        // Pin lama ditolak, pin baru diterima
        var oldPinFailed = false
        try {
            PinnedHttpsClientFactory.executeGet(
                PinnedHttpsClientFactory.buildPinnedClient(oldFp),
                "https://127.0.0.1:$port/api/v1/health",
            )
        } catch (_: TlsPinningException) {
            oldPinFailed = true
        }
        assertTrue(oldPinFailed)
        assertEquals(
            200,
            PinnedHttpsClientFactory.executeGet(
                PinnedHttpsClientFactory.buildPinnedClient(newFp),
                "https://127.0.0.1:$port/api/v1/health",
            ).statusCode,
        )

        // Simulasikan Android 15+ dataSync timeout -> menghentikan Netty bersih
        service.onTimeout(99, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val timeoutDeadline = System.currentTimeMillis() + 5000L
        while (!serverMgr.status.value.foregroundServiceTimeoutReached && System.currentTimeMillis() < timeoutDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(40L)
        }
        assertTrue(serverMgr.status.value.foregroundServiceTimeoutReached)
        assertFalse(serverMgr.status.value.isRunning)
        assertEquals(HostServerErrorCode.FGS_TIMEOUT_REACHED, serverMgr.status.value.errorCode)
    }

    private class StaticTestNetworkProvider(
        initialState: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val _state = MutableStateFlow(initialState)
        override val networkState: StateFlow<NetworkConnectivityState> = _state.asStateFlow()
        override fun refreshNow(): NetworkConnectivityState = _state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit
    }
}
