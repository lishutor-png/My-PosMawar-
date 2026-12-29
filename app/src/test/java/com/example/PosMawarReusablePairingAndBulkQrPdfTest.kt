package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.test.core.app.ApplicationProvider
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.hostserver.AndroidLocalNetworkMonitor
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.HostServerState
import com.example.core.hostserver.HostServerStatusSnapshot
import com.example.core.hostserver.LocalHostAuthGuard
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.hostserver.LocalInterfaceAddress
import com.example.core.hostserver.LocalNetworkStateProvider
import com.example.core.hostserver.NetworkConnectivityState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.example.core.model.DeviceMode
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
import com.example.core.pairing.PairedClientDeviceRecord
import com.example.core.pairing.PairingDeviceStatus
import com.example.core.pairing.PairingInvitationSnapshot
import com.example.core.pairing.PairingInvitationStatus
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.core.qr.BulkParticipantQrPdfGenerator
import com.example.core.qr.BulkQrCardItem
import com.example.core.qr.BulkQrFilterMode
import com.example.core.qr.BulkQrLayoutPreset
import com.example.core.qr.BulkQrPageOrientation
import com.example.core.qr.BulkQrParticipantFilterHelper
import com.example.core.qr.BulkQrPdfConfig
import com.example.core.qr.BulkQrPdfLayoutCalculator
import com.example.core.qr.ParticipantQrCardExporter
import com.example.core.qr.PosMawarQrCodec
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.ui.screens.BulkParticipantQrExportContent
import com.example.ui.screens.HostPairingQrContent
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.PairingUiState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarReusablePairingAndBulkQrPdfTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var hostVaultFile: File
    private lateinit var currentTimeMs: AtomicLong
    private var activeServerManager: LocalHostServerManager? = null
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbManager = PosMawarDatabaseManager.getInstance(context)
        currentTimeMs = AtomicLong(1_770_000_000_000L)
        hostVaultFile = File(context.noBackupFilesDir, "test_reusable_host_${UUID.randomUUID()}.json")
        tempFiles.add(hostVaultFile)
    }

    @After
    fun tearDown() {
        runBlocking {
            activeServerManager?.stop(explicitUserAction = false)
            activeServerManager?.shutdownObserver()
        }
        activeServerManager = null
        tempFiles.forEach { runCatching { it.delete() } }
        tempFiles.clear()
    }

    private fun findFreePort(): Int = ServerSocket(0).use { it.localPort }

    private fun buildHostStack(bindHostOverride: String = "127.0.0.1"): Pair<LocalHostServerManager, HostPairingManager> {
        val identityStore = HostIdentityStore(context)
        val tlsFile = File(context.noBackupFilesDir, "test_reusable_tls_${UUID.randomUUID()}.p12")
        tempFiles.add(tlsFile)
        val certMgr = HostCertificateManager(
            storageFile = tlsFile,
            masterKeyProvider = AndroidKeyStoreMasterKeyProvider("reusable_tls_${UUID.randomUUID()}"),
            clock = { currentTimeMs.get() },
        )
        val vaultStore = HostPairingVaultStore(
            storageFile = hostVaultFile,
            masterKeyProvider = AndroidKeyStoreMasterKeyProvider("reusable_vault_${UUID.randomUUID()}"),
        )
        val pairingMgr = HostPairingManager(
            databaseController = dbManager,
            identityStore = identityStore,
            certificateManager = certMgr,
            vaultStore = vaultStore,
            clock = { currentTimeMs.get() },
        )
        val networkProvider = object : LocalNetworkStateProvider {
            private val _state = MutableStateFlow(
                NetworkConnectivityState(
                    wifiConnected = true,
                    hotspotActive = false,
                    localIpAddress = "127.0.0.1",
                    availableLocalIpv4s = listOf("127.0.0.1"),
                    activeInterfaceName = "wlan0",
                ),
            )
            override val networkState: StateFlow<NetworkConnectivityState> = _state.asStateFlow()
            override fun refreshNow(): NetworkConnectivityState = _state.value
            override fun startMonitoring() = Unit
            override fun stopMonitoring() = Unit
        }
        val serverMgr = LocalHostServerManager(
            databaseController = dbManager,
            identityStore = identityStore,
            networkStateProvider = networkProvider,
            certificateManager = certMgr,
            pairingManager = pairingMgr,
            authValidator = pairingMgr,
            bindHostOverride = bindHostOverride,
        )
        activeServerManager = serverMgr
        return serverMgr to pairingMgr
    }

    private fun buildClientRepo(label: String): ClientPairingRepository {
        val credFile = File(context.noBackupFilesDir, "cli_reusable_${UUID.randomUUID()}.json")
        tempFiles.add(credFile)
        return ClientPairingRepository(
            clientDatabase = dbManager.clientDatabase,
            credentialStore = ClientSecureCredentialStore(
                storageFile = credFile,
                masterKeyProvider = AndroidKeyStoreMasterKeyProvider("reusable_cli_${UUID.randomUUID()}"),
            ),
            clock = { currentTimeMs.get() },
            deviceNameProvider = { label },
            deviceModelProvider = { "Model-$label" },
            osVersionProvider = { "Android 15" },
        )
    }

    // -------------------------------------------------------------------------
    // PART 1: Reusable QR Pairing Tests
    // -------------------------------------------------------------------------

    @Test
    fun `reusable pairing QR codec preserves v1 format and rejects participant QR`() {
        val now = currentTimeMs.get()
        val payload = HostPairingQrPayload(
            version = HostPairingQrCodec.CURRENT_VERSION,
            hostUuid = "host-1",
            hostName = "Posyandu Mawar",
            ipAddress = "192.168.43.1",
            port = 8443,
            invitationId = "inv-reuse-1",
            inviteToken = "tok_abcdef0123456789abcdef0123456789abcdef",
            expiresAtEpochMs = now + 3_600_000L,
            certFingerprintSha256 = "cd".repeat(32),
            reusable = true,
        )
        val encoded = HostPairingQrCodec.encode(payload)
        assertTrue(encoded.startsWith(HostPairingQrCodec.PREFIX))

        val parsed = HostPairingQrCodec.parseAndValidate(encoded, nowEpochMs = now)
        assertTrue(parsed is HostQrParseResult.Valid)
        assertTrue((parsed as HostQrParseResult.Valid).payload.reusable)

        val participantQr = IdGenerator.newParticipantQrToken()
        val rejected = HostPairingQrCodec.parseAndValidate(participantQr, nowEpochMs = now)
        assertTrue(rejected is HostQrParseResult.Invalid)
        assertEquals(HostQrValidationErrorCode.PARTICIPANT_QR_NOT_HOST, (rejected as HostQrParseResult.Invalid).code)
    }

    @Test
    fun `compact V2 pairing QR stays under 140 alphanumeric chars, dramatically reduces QR matrix size, and round-trips`() {
        val now = currentTimeMs.get()
        val rawToken = ByteArray(32) { (it * 7 + 3).toByte() }
        val inviteToken = android.util.Base64.encodeToString(
            rawToken,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
        )
        val payload = HostPairingQrPayload(
            version = HostPairingQrCodec.CURRENT_VERSION,
            hostUuid = "11111111-2222-3333-4444-555555555555",
            hostName = "Posyandu Mawar Indah RW 05 Kelurahan Sukamaju",
            ipAddress = "192.168.43.1",
            port = 8443,
            invitationId = "inv-uuid-12345678-aaaa-bbbb-cccc",
            inviteToken = inviteToken,
            expiresAtEpochMs = now + 3_600_000L,
            certFingerprintSha256 = "ab".repeat(32),
            reusable = true,
        )

        val legacyV1 = HostPairingQrCodec.encode(payload)
        val compactV2 = HostPairingQrCodec.encodeCompact(payload)

        assertTrue(compactV2.startsWith(HostPairingQrCodec.PREFIX_COMPACT_V2))
        assertTrue("Compact V2 length should be <= 140, got ${compactV2.length}", compactV2.length <= 140)
        assertTrue("Compact V2 must be pure QR Alphanumeric", compactV2.all { it in 'A'..'Z' || it in '0'..'9' || it == ':' })

        val v1Matrix = PosMawarQrCodec.encodeQrMatrix(legacyV1, size = 0)
        val v2Matrix = PosMawarQrCodec.encodeQrMatrix(compactV2, size = 0)
        assertTrue("V2 matrix (${v2Matrix.width}) should be <= 45x45 including margin", v2Matrix.width <= 45 && v2Matrix.height <= 45)
        assertTrue("V2 matrix (${v2Matrix.width}) should be much smaller than V1 (${v1Matrix.width})", v2Matrix.width + 20 <= v1Matrix.width)

        val v2Rendered = PosMawarQrCodec.encodeQrMatrix(compactV2, size = 256)
        val decodedQr = PosMawarQrCodec.decodeFromBitMatrix(v2Rendered)
        assertEquals(compactV2, decodedQr)

        val parsed = HostPairingQrCodec.parseAndValidate(decodedQr!!, nowEpochMs = now)
        assertTrue(parsed is HostQrParseResult.Valid)
        val parsedPayload = (parsed as HostQrParseResult.Valid).payload
        assertEquals("192.168.43.1", parsedPayload.ipAddress)
        assertEquals(8443, parsedPayload.port)
        assertEquals("AB".repeat(32), parsedPayload.certFingerprintSha256)
        assertEquals(inviteToken, parsedPayload.inviteToken)
        assertTrue(parsedPayload.reusable)
    }

    @Test
    fun `LocalHostAuthGuard allows IPv4-mapped IPv6 LAN addresses and wildcard local sockets while blocking public IPs`() {
        assertTrue(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("::ffff:192.168.43.12"))
        assertTrue(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("[::ffff:10.0.0.5]"))
        assertTrue(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("192.168.1.25%wlan0"))
        assertTrue(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("/192.168.0.12"))
        assertTrue(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("::ffff:c0a8:000c"))
        assertTrue(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("0:0:0:0:0:ffff:c0a8:c"))
        assertEquals("192.168.0.12", LocalHostAuthGuard.normalizeHost("::ffff:c0a8:000c"))
        assertFalse(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("::ffff:8.8.8.8"))
        assertFalse(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("::ffff:0808:0808"))
        assertFalse(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("8.8.8.8"))
        assertFalse(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("0.0.0.0"))

        assertTrue(LocalHostAuthGuard.isAllowedLocalSocketAddress("0.0.0.0"))
        assertTrue(LocalHostAuthGuard.isAllowedLocalSocketAddress("::"))
        assertTrue(LocalHostAuthGuard.isAllowedLocalSocketAddress("::ffff:192.168.43.1"))
        assertFalse(LocalHostAuthGuard.isAllowedLocalSocketAddress("1.1.1.1"))
        // Reverse-DNS hostname strings must never bypass IP validation directly
        assertFalse(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("nama-hp-host"))
        assertFalse(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("redmi-note-12.local"))
    }

    @Test
    fun `AndroidLocalNetworkMonitor prioritizes hotspot IP over router Wi-Fi and ignores p2p or dummy interfaces`() {
        val scanner = {
            listOf(
                LocalInterfaceAddress("dummy0", "192.168.250.1", isUp = true, isLoopback = false, isSiteLocal = true),
                LocalInterfaceAddress("p2p0", "192.168.49.1", isUp = true, isLoopback = false, isSiteLocal = true),
                LocalInterfaceAddress("wlan0", "192.168.0.179", isUp = true, isLoopback = false, isSiteLocal = true),
                LocalInterfaceAddress("swlan0", "192.168.137.1", isUp = true, isLoopback = false, isSiteLocal = true),
            )
        }
        val monitor = AndroidLocalNetworkMonitor(context, interfaceScanner = scanner)
        val state = monitor.refreshNow()

        assertTrue("Expected hotspotActive=true when swlan0 is up", state.hotspotActive)
        assertEquals("192.168.137.1", state.hotspotIpAddress)
        assertEquals("192.168.0.179", state.wifiIpAddress)
        assertEquals("192.168.137.1", state.localIpAddress)
        assertEquals(listOf("192.168.137.1", "192.168.0.179"), state.availableLocalIpv4s)
        assertTrue(state.statusSummary.contains("Hotspot"))
    }

    @Test
    fun `user reported live V2 QR payload parses cleanly with expected LAN IP, port, reusable flag, and cert pin`() {
        val sampleLiveQr = "POSMAWAR:PAIR:V2:AHAKQAFTEJJWWM43PWJESVNJD2CEZ43I4MAD7O6H5MDRBX3OTS6VA635B3KERVSKHWQ35V3U23UBCHISISIW3P6JEOUKSNLPOE2IDQOZLJBXZI5ZPNKETTZ3"
        val parsed = HostPairingQrCodec.parseAndValidate(sampleLiveQr, nowEpochMs = 1_798_541_000_000L)
        assertTrue("Expected valid V2 QR parse, got $parsed", parsed is HostQrParseResult.Valid)
        val payload = (parsed as HostQrParseResult.Valid).payload
        assertEquals("192.168.0.179", payload.ipAddress)
        assertEquals(8787, payload.port)
        assertTrue(payload.reusable)
        assertEquals(64, payload.certFingerprintSha256.length)
        assertEquals(43, payload.inviteToken.length)
    }

    @Test
    fun `Ktor HTTPS server bound to 0_0_0_0 displays real IP, passes 3-step diagnostics, and completes V2 pairing`(): Unit = runBlocking {
        val (serverMgr, pairingMgr) = buildHostStack(bindHostOverride = "0.0.0.0")
        val port = findFreePort()
        val startRes = serverMgr.start(port)
        assertTrue("Expected server start success on 0.0.0.0, got $startRes", startRes is HostServerStartResult.Started)
        val snapshot = (startRes as HostServerStartResult.Started).snapshot
        assertEquals("0.0.0.0", snapshot.bindHost)
        assertEquals("127.0.0.1", snapshot.displayIpAddress)

        val inv = pairingMgr.activateReusableInvitation("127.0.0.1", port)
        assertTrue(inv.qrPayloadString.startsWith(HostPairingQrCodec.PREFIX_COMPACT_V2))

        val client = buildClientRepo("HP Kader Wildcard Test")
        val diagOk = client.diagnoseClientPairingTarget(inv.qrPayloadString)
        assertTrue("Diagnostics should pass on 0.0.0.0 HTTPS server: ${diagOk.detailMessage}", diagOk.ok)
        assertTrue(diagOk.stepTcpOk)
        assertTrue(diagOk.stepTlsHealthOk)

        val outcome = client.startPairingFromQrText(inv.qrPayloadString)
        assertTrue("Expected WaitingHostApproval, got $outcome", outcome is ClientPairingStepOutcome.WaitingHostApproval)
        val waiting = outcome as ClientPairingStepOutcome.WaitingHostApproval
        pairingMgr.approveDeviceRequest(waiting.clientDeviceId)
        val paired = client.pollOnce(waiting)
        assertTrue("Expected Paired outcome, got $paired", paired is ClientPairingStepOutcome.Paired)

        // Diagnostic against a closed port reports stepTcpOk=false clearly in Indonesian
        val closedPort = findFreePort()
        val unreachableQr = HostPairingQrCodec.encodeCompact(
            (HostPairingQrCodec.parseAndValidate(inv.qrPayloadString, currentTimeMs.get()) as HostQrParseResult.Valid)
                .payload.copy(port = closedPort),
        )
        val diagFail = client.diagnoseClientPairingTarget(unreachableQr)
        assertFalse(diagFail.ok)
        assertFalse(diagFail.stepTcpOk)
        assertTrue(diagFail.detailMessage.contains("GAGAL"))
    }

    @Test
    fun `reusable QR connects 3 kader devices with unique credentials, close blocks new scans, revoke isolates single device`(): Unit = runBlocking {
        val (serverMgr, pairingMgr) = buildHostStack()
        val port = findFreePort()
        assertTrue(serverMgr.start(port) is HostServerStartResult.Started)

        val inv = pairingMgr.activateReusableInvitation("127.0.0.1", port)
        assertTrue(inv.isReusable)
        assertTrue("Expected compact V2 pairing QR, got ${inv.qrPayloadString.take(24)}", inv.qrPayloadString.startsWith(HostPairingQrCodec.PREFIX_COMPACT_V2))
        assertEquals(PairingInvitationStatus.ACTIVE, inv.status)

        val client1 = buildClientRepo("HP Kader 1")
        val client2 = buildClientRepo("HP Kader 2")
        val client3 = buildClientRepo("HP Kader 3")

        // Device 1 scans reusable QR -> QR stays ACTIVE
        val w1 = client1.startPairingFromQrText(inv.qrPayloadString) as ClientPairingStepOutcome.WaitingHostApproval
        assertEquals(PairingInvitationStatus.ACTIVE, pairingMgr.activeInvitation.value?.status)
        assertEquals(1, pairingMgr.activeInvitation.value?.usageCount)
        pairingMgr.approveDeviceRequest(w1.clientDeviceId)
        val c1 = (client1.pollOnce(w1) as ClientPairingStepOutcome.Paired).credentials

        // Device 2 scans the SAME reusable QR -> QR STILL ACTIVE
        val w2 = client2.startPairingFromQrText(inv.qrPayloadString) as ClientPairingStepOutcome.WaitingHostApproval
        assertEquals(PairingInvitationStatus.ACTIVE, pairingMgr.activeInvitation.value?.status)
        assertEquals(2, pairingMgr.activeInvitation.value?.usageCount)
        pairingMgr.approveDeviceRequest(w2.clientDeviceId)
        val c2 = (client2.pollOnce(w2) as ClientPairingStepOutcome.Paired).credentials

        // Device 3 scans the SAME reusable QR -> QR STILL ACTIVE
        val w3 = client3.startPairingFromQrText(inv.qrPayloadString) as ClientPairingStepOutcome.WaitingHostApproval
        assertEquals(PairingInvitationStatus.ACTIVE, pairingMgr.activeInvitation.value?.status)
        assertEquals(3, pairingMgr.activeInvitation.value?.usageCount)
        pairingMgr.approveDeviceRequest(w3.clientDeviceId)
        val c3 = (client3.pollOnce(w3) as ClientPairingStepOutcome.Paired).credentials

        // Every device has completely unique ID, accessToken, and refreshToken
        assertEquals(3, setOf(c1.clientDeviceId, c2.clientDeviceId, c3.clientDeviceId).size)
        assertEquals(3, setOf(c1.accessToken, c2.accessToken, c3.accessToken).size)
        assertEquals(3, setOf(c1.refreshToken, c2.refreshToken, c3.refreshToken).size)

        // All 3 appear on Host registered device list
        assertEquals(3, pairingMgr.devicesSnapshot.value.count { it.pairingStatus == PairingDeviceStatus.ACTIVE })

        // Plaintext inviteToken is NEVER persisted in vault or audit logs
        val parsedPayload = (HostPairingQrCodec.parseAndValidate(inv.qrPayloadString, currentTimeMs.get()) as HostQrParseResult.Valid).payload
        assertFalse(hostVaultFile.readText().contains(parsedPayload.inviteToken))
        val auditLogs = dbManager.hostDatabase.syncSecurityDao().getPairingAuditLogs(100)
        assertTrue(auditLogs.none { it.summary.contains(parsedPayload.inviteToken) })

        // Close registration -> old QR rejected for new device 4, existing 1-3 remain ACTIVE
        assertTrue(pairingMgr.closeRegistration())
        val client4 = buildClientRepo("HP Kader 4")
        val blocked = client4.startPairingFromQrText(inv.qrPayloadString)
        assertTrue(blocked is ClientPairingStepOutcome.Failed)
        assertEquals("INVITATION_CANCELLED", (blocked as ClientPairingStepOutcome.Failed).code)

        val pinned = PinnedHttpsClientFactory.buildPinnedClient(c1.pinnedCertFingerprintSha256)
        assertEquals(
            200,
            PinnedHttpsClientFactory.executeGet(
                pinned,
                "https://127.0.0.1:$port/api/v1/client/status",
                headers = mapOf("Authorization" to "Bearer ${c1.accessToken}"),
            ).statusCode,
        )

        // Reopen registration -> creates fresh QR token (old closed QR remains rejected!)
        val reopenedInv = pairingMgr.reopenRegistration("127.0.0.1", port)
        assertNotEquals(inv.invitationId, reopenedInv.invitationId)
        assertEquals(PairingInvitationStatus.ACTIVE, reopenedInv.status)
        val stillBlockedOld = client4.startPairingFromQrText(inv.qrPayloadString)
        assertTrue(stillBlockedOld is ClientPairingStepOutcome.Failed)

        val w4 = client4.startPairingFromQrText(reopenedInv.qrPayloadString)
        assertTrue(w4 is ClientPairingStepOutcome.WaitingHostApproval)

        // Revoking device 2 isolates ONLY device 2; devices 1 and 3 stay connected
        pairingMgr.revokeDeviceAccess(c2.clientDeviceId, "HP kader 2 hilang")
        val revokedStatus = PinnedHttpsClientFactory.executeGet(
            pinned,
            "https://127.0.0.1:$port/api/v1/client/status",
            headers = mapOf("Authorization" to "Bearer ${c2.accessToken}"),
        ).statusCode
        assertTrue("Expected 401 or 403 for revoked device, got $revokedStatus", revokedStatus == 401 || revokedStatus == 403)
        assertEquals(
            200,
            PinnedHttpsClientFactory.executeGet(
                pinned,
                "https://127.0.0.1:$port/api/v1/client/status",
                headers = mapOf("Authorization" to "Bearer ${c1.accessToken}"),
            ).statusCode,
        )
        assertEquals(
            200,
            PinnedHttpsClientFactory.executeGet(
                pinned,
                "https://127.0.0.1:$port/api/v1/client/status",
                headers = mapOf("Authorization" to "Bearer ${c3.accessToken}"),
            ).statusCode,
        )
    }

    @Test
    fun `HostPairingQrContent displays reusable status, connected count, and close reopen controls`() {
        val now = System.currentTimeMillis()
        val payload = HostPairingQrPayload(
            hostUuid = "host-ui-1",
            hostName = "Posyandu Mawar",
            ipAddress = "192.168.43.1",
            port = 8443,
            invitationId = "inv-ui-1",
            inviteToken = "tok_0123456789abcdef0123456789abcdef01",
            expiresAtEpochMs = now + 3_600_000L,
            certFingerprintSha256 = "ef".repeat(32),
            reusable = true,
        )
        val activeInv = PairingInvitationSnapshot(
            invitationId = payload.invitationId,
            qrPayloadString = HostPairingQrCodec.encode(payload),
            hostUuid = payload.hostUuid,
            hostIp = payload.ipAddress,
            port = payload.port,
            certFingerprintSha256 = payload.certFingerprintSha256,
            createdAtEpochMs = now,
            expiresAtEpochMs = payload.expiresAtEpochMs,
            status = PairingInvitationStatus.ACTIVE,
            isReusable = true,
            usageCount = 2,
        )
        val dev1 = PairedClientDeviceRecord(
            clientDeviceId = "dev-alpha-1111",
            pairingRequestId = "req-1",
            deviceName = "HP Kader Melati",
            deviceModel = "Pixel 8",
            osVersion = "Android 15",
            appVersion = "1.0",
            pairingStatus = PairingDeviceStatus.ACTIVE,
            requestedAtEpochMs = now,
            lastActivityEpochMs = now,
            invitationId = payload.invitationId,
            hostCertFingerprintSha256 = payload.certFingerprintSha256,
        )
        var closeCalls = 0
        var refreshCalls = 0

        composeRule.setContent {
            PosMawarTheme {
                HostPairingQrContent(
                    uiState = PairingUiState(
                        serverStatus = HostServerStatusSnapshot(
                            state = HostServerState.RUNNING,
                            displayIpAddress = "192.168.43.1",
                            port = 8443,
                        ),
                        activeInvitation = activeInv,
                        invitationRemainingSeconds = 1800L,
                        connectedDevices = listOf(dev1),
                    ),
                    onGenerateInvitation = {},
                    onCancelInvitation = { closeCalls++ },
                    onRefreshInvitation = { refreshCalls++ },
                    onDismissMessages = {},
                    onOpenHostServer = {},
                    onOpenDeviceRequests = {},
                    onOpenConnectedDevices = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pendaftaran Terbuka").assertIsDisplayed()
        composeRule.onNodeWithText("Perangkat terhubung: 1").assertIsDisplayed()
        composeRule.onNodeWithTag("host_pairing_list").performScrollToNode(hasTestTag("host_pairing_usage_badge"))
        composeRule.onNodeWithText("Dipindai 2 perangkat").assertIsDisplayed()

        composeRule.onNodeWithTag("host_pairing_list").performScrollToNode(hasTestTag("host_pairing_cancel_button"))
        composeRule.onNodeWithTag("host_pairing_cancel_button").performClick()
        assertEquals(1, closeCalls)

        composeRule.onNodeWithTag("host_pairing_list").performScrollToNode(hasTestTag("host_pairing_generate_button"))
        composeRule.onNodeWithTag("host_pairing_generate_button").performClick()
        assertEquals(1, refreshCalls)

        composeRule.onNodeWithTag("host_pairing_list").performScrollToNode(hasTestTag("host_pairing_connected_devices_section"))
        composeRule.onNodeWithText("HP Kader Melati").assertIsDisplayed()
    }

    @Test
    fun `HostPairingQrContent shows Hotspot and Wi-Fi IP selector chips when multiple local IPs exist`() {
        val now = System.currentTimeMillis()
        val payload = HostPairingQrPayload(
            hostUuid = "host-dual-1",
            hostName = "Posyandu Mawar",
            ipAddress = "192.168.43.1",
            port = 8787,
            invitationId = "inv-dual-1",
            inviteToken = "tok_0123456789abcdef0123456789abcdef01",
            expiresAtEpochMs = now + 3_600_000L,
            certFingerprintSha256 = "ef".repeat(32),
            reusable = true,
        )
        val activeInv = PairingInvitationSnapshot(
            invitationId = payload.invitationId,
            qrPayloadString = HostPairingQrCodec.encodeCompact(payload),
            hostUuid = payload.hostUuid,
            hostIp = payload.ipAddress,
            port = payload.port,
            certFingerprintSha256 = payload.certFingerprintSha256,
            createdAtEpochMs = now,
            expiresAtEpochMs = payload.expiresAtEpochMs,
            status = PairingInvitationStatus.ACTIVE,
            isReusable = true,
            usageCount = 0,
        )
        var selectedIp: String? = null

        composeRule.setContent {
            PosMawarTheme {
                HostPairingQrContent(
                    uiState = PairingUiState(
                        serverStatus = HostServerStatusSnapshot(
                            state = HostServerState.RUNNING,
                            displayIpAddress = "192.168.43.1",
                            port = 8787,
                            networkState = NetworkConnectivityState(
                                wifiConnected = true,
                                hotspotActive = true,
                                localIpAddress = "192.168.43.1",
                                availableLocalIpv4s = listOf("192.168.43.1", "192.168.0.179"),
                                hotspotIpAddress = "192.168.43.1",
                                wifiIpAddress = "192.168.0.179",
                            ),
                        ),
                        activeInvitation = activeInv,
                        invitationRemainingSeconds = 1800L,
                    ),
                    onGenerateInvitation = {},
                    onCancelInvitation = {},
                    onSelectHostIp = { selectedIp = it },
                    onDismissMessages = {},
                    onOpenHostServer = {},
                    onOpenDeviceRequests = {},
                    onOpenConnectedDevices = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host_pairing_list").performScrollToNode(hasTestTag("host_pairing_ip_selector"))
        composeRule.onNodeWithText("Alamat QR: 192.168.43.1:8787").assertIsDisplayed()
        composeRule.onNodeWithTag("host_pairing_ip_chip_192.168.0.179").performClick()
        assertEquals("192.168.0.179", selectedIp)
    }

    // -------------------------------------------------------------------------
    // PART 2: Bulk Participant QR PDF A4 Tests
    // -------------------------------------------------------------------------

    private fun sampleFamily(id: String, rt: String, rw: String) = FamilyEntity(
        familyId = id,
        headOfFamilyName = "KK $id",
        address = "Jl. Mawar RT $rt RW $rw",
        rt = rt,
        rw = rw,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun sampleParticipant(
        id: String,
        code: String,
        name: String,
        cat: ParticipantCategory,
        familyId: String,
        isDeleted: Boolean = false,
    ) = ParticipantEntity(
        participantId = id,
        participantCode = code,
        fullName = name,
        normalizedName = name.lowercase(),
        birthDate = "2020-01-01",
        gender = if (cat == ParticipantCategory.IBU_HAMIL || cat == ParticipantCategory.IBU_NIFAS_MENYUSUI) "P" else "L",
        primaryCategory = cat.name,
        familyId = familyId,
        address = "Jl. Mawar",
        isDeleted = isDeleted,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun sampleQr(pid: String, token: String = IdGenerator.newParticipantQrToken()) = ParticipantQrEntity(
        qrId = "qr_$pid",
        participantId = pid,
        qrToken = token,
        isActive = true,
        issuedAt = 1L,
        createdAt = 1L,
        updatedAt = 1L,
    )

    @Test
    fun `bulk QR filter helper deduplicates, sorts alphabetically, filters categories RT manual, and flags missing QR`() {
        val fam01 = sampleFamily("f1", "01", "05")
        val fam02 = sampleFamily("f2", "02", "05")
        val p1 = sampleParticipant("p1", "PM-0001", "Zainab", ParticipantCategory.IBU_HAMIL, "f1")
        val p2 = sampleParticipant("p2", "PM-0002", "Andi", ParticipantCategory.BALITA, "f2")
        val p3 = sampleParticipant("p3", "PM-0003", "Budi", ParticipantCategory.BAYI, "f1")
        val p4 = sampleParticipant("p4", "PM-0004", "Citra", ParticipantCategory.LANSIA, "f2")
        val p5Archived = sampleParticipant("p5", "PM-0005", "Dina Arsip", ParticipantCategory.IBU_NIFAS_MENYUSUI, "f1", isDeleted = true)

        val qrMap = mapOf(
            "p1" to sampleQr("p1"),
            "p2" to sampleQr("p2"),
            // p3 intentionally missing QR
            "p4" to sampleQr("p4"),
            "p5" to sampleQr("p5"),
        )

        val allActive = BulkQrParticipantFilterHelper.resolveSelection(
            activeParticipants = listOf(p1, p2, p2, p3, p4), // duplicate p2 should be removed
            archivedParticipants = listOf(p5Archived),
            families = listOf(fam01, fam02),
            activeQrByParticipantId = qrMap,
            filterMode = BulkQrFilterMode.ALL_ACTIVE,
            includeArchived = false,
            selectedRts = emptySet(),
            manualParticipantIds = emptySet(),
        )
        assertEquals(listOf("Andi", "Budi", "Citra", "Zainab"), allActive.selectedParticipants.map { it.fullName })
        assertEquals(3, allActive.printableCards.size)
        assertEquals(listOf("p3"), allActive.missingQrParticipantIds)

        val withArchived = BulkQrParticipantFilterHelper.resolveSelection(
            activeParticipants = listOf(p1, p2, p3, p4),
            archivedParticipants = listOf(p5Archived),
            families = listOf(fam01, fam02),
            activeQrByParticipantId = qrMap,
            filterMode = BulkQrFilterMode.ALL_ACTIVE,
            includeArchived = true,
            selectedRts = emptySet(),
            manualParticipantIds = emptySet(),
        )
        assertEquals(5, withArchived.selectedParticipants.size)

        val balita = BulkQrParticipantFilterHelper.resolveSelection(
            activeParticipants = listOf(p1, p2, p3, p4),
            archivedParticipants = emptyList(),
            families = listOf(fam01, fam02),
            activeQrByParticipantId = qrMap,
            filterMode = BulkQrFilterMode.BALITA,
            includeArchived = false,
            selectedRts = emptySet(),
            manualParticipantIds = emptySet(),
        )
        assertEquals(listOf("Andi", "Budi"), balita.selectedParticipants.map { it.fullName })

        val byRt = BulkQrParticipantFilterHelper.resolveSelection(
            activeParticipants = listOf(p1, p2, p3, p4),
            archivedParticipants = emptyList(),
            families = listOf(fam01, fam02),
            activeQrByParticipantId = qrMap,
            filterMode = BulkQrFilterMode.BY_RT,
            includeArchived = false,
            selectedRts = setOf("RT 02"),
            manualParticipantIds = emptySet(),
        )
        assertEquals(listOf("Andi", "Citra"), byRt.selectedParticipants.map { it.fullName })

        val manual = BulkQrParticipantFilterHelper.resolveSelection(
            activeParticipants = listOf(p1, p2, p3, p4),
            archivedParticipants = emptyList(),
            families = listOf(fam01, fam02),
            activeQrByParticipantId = qrMap,
            filterMode = BulkQrFilterMode.MANUAL,
            includeArchived = false,
            selectedRts = emptySet(),
            manualParticipantIds = setOf("p4", "p1"),
        )
        assertEquals(listOf("Citra", "Zainab"), manual.selectedParticipants.map { it.fullName })
    }

    @Test
    fun `A4 layout calculator enforces bounds, page counts, landscape orientation, and warns when QR too small`() {
        val m2x3 = BulkQrPdfLayoutCalculator.calculate(
            BulkQrPdfConfig(preset = BulkQrLayoutPreset.GRID_2X3, orientation = BulkQrPageOrientation.PORTRAIT),
            itemCount = 50,
        )
        assertEquals(595, m2x3.pageWidthPt)
        assertEquals(842, m2x3.pageHeightPt)
        assertEquals(9, m2x3.pageCount)
        assertFalse(m2x3.isQrTooSmallForScanning)

        val m3x4 = BulkQrPdfLayoutCalculator.calculate(
            BulkQrPdfConfig(preset = BulkQrLayoutPreset.GRID_3X4),
            itemCount = 50,
        )
        assertEquals(5, m3x4.pageCount)

        val m4x5 = BulkQrPdfLayoutCalculator.calculate(
            BulkQrPdfConfig(preset = BulkQrLayoutPreset.GRID_4X5),
            itemCount = 50,
        )
        assertEquals(3, m4x5.pageCount)

        // Manual dense grid triggers scannability warning (< 25mm)
        val denseManual = BulkQrPdfLayoutCalculator.calculate(
            BulkQrPdfConfig(preset = BulkQrLayoutPreset.MANUAL, columns = 5, rows = 7),
            itemCount = 35,
        )
        assertTrue(denseManual.isQrTooSmallForScanning)
        assertNotNull(denseManual.scannabilityWarning)

        // Every card rect stays within A4 physical bounds
        for (slot in 0 until m4x5.cardsPerPage) {
            val r = m4x5.cardRectPt(slot)
            assertTrue(r.left >= 0f && r.top >= 0f)
            assertTrue(r.right <= m4x5.pageWidthPt + 0.5f)
            assertTrue(r.bottom <= m4x5.pageHeightPt + 0.5f)
        }
    }

    @Test
    fun `bulk PDF generator produces valid multi-page A4 vector PDF with scannable participant QR payloads`() {
        val cards = (1..25).map { idx ->
            val token = IdGenerator.newParticipantQrToken()
            assertTrue(ParticipantQrCardExporter.isValidParticipantQrPayload(token))
            // Round-trip QR encode/decode check
            val matrix = PosMawarQrCodec.encodeQrMatrix(token, size = 256)
            assertEquals(token, PosMawarQrCodec.decodeFromBitMatrix(matrix))

            BulkQrCardItem(
                participantId = "pid_$idx",
                participantCode = "PM-${idx.toString().padStart(4, '0')}",
                fullName = "Peserta Ke $idx",
                categoryLabel = "Balita",
                rtRwLabel = "RT 0${(idx % 5) + 1} / RW 05",
                qrPayload = token,
            )
        }

        val (pdfBytes, result) = BulkParticipantQrPdfGenerator.generateToByteArray(
            items = cards,
            config = BulkQrPdfConfig(
                orientation = BulkQrPageOrientation.PORTRAIT,
                preset = BulkQrLayoutPreset.GRID_3X4,
            ),
            posyanduName = "Posyandu Mawar Indah",
        )

        assertEquals(25, result.cardCount)
        assertEquals(3, result.pageCount) // 25 items @ 12/page = 3 pages (12, 12, 1)
        val pdfText = String(pdfBytes, Charsets.ISO_8859_1)
        assertTrue(pdfText.startsWith("%PDF-1.4"))
        assertTrue(pdfText.contains("%%EOF"))
        if (result.usedFallbackRenderer) {
            assertTrue(pdfText.contains("/MediaBox [0 0 595 842]"))
            assertTrue(pdfText.contains("/Count 3"))
            assertTrue(pdfText.contains("Peserta Ke 1"))
            assertTrue(pdfText.contains("Peserta Ke 25"))
            assertTrue(pdfText.contains("RT 02 / RW 05"))
        }

        // Verify landscape file output
        val outFile = File(context.cacheDir, "test_landscape_${UUID.randomUUID()}.pdf")
        tempFiles.add(outFile)
        val landRes = BulkParticipantQrPdfGenerator.generateToFile(
            outputFile = outFile,
            items = cards.take(8),
            config = BulkQrPdfConfig(
                orientation = BulkQrPageOrientation.LANDSCAPE,
                preset = BulkQrLayoutPreset.GRID_2X3,
            ),
            posyanduName = "Posyandu Mawar Indah",
        )
        assertTrue(outFile.exists() && outFile.length() > 500L)
        assertEquals(2, landRes.pageCount)
        if (landRes.usedFallbackRenderer) {
            val landText = String(outFile.readBytes(), Charsets.ISO_8859_1)
            assertTrue(landText.contains("/MediaBox [0 0 842 595]"))
        }
    }

    @Test
    fun `BulkParticipantQrExportContent renders summary, filters, layout presets, preview, and triggers Buat PDF`() {
        val fam = sampleFamily("f1", "01", "05")
        val p1 = sampleParticipant("p1", "PM-0001", "Aisyah", ParticipantCategory.BALITA, "f1")
        val p2 = sampleParticipant("p2", "PM-0002", "Budi", ParticipantCategory.LANSIA, "f1")
        val qr1 = sampleQr("p1")
        var generatedCards = 0

        composeRule.setContent {
            PosMawarTheme {
                BulkParticipantQrExportContent(
                    activeParticipants = listOf(p1, p2),
                    archivedParticipants = emptyList(),
                    families = listOf(fam),
                    activeQrByParticipantId = mapOf("p1" to qr1),
                    deviceMode = DeviceMode.HOST,
                    posyanduName = "Posyandu Mawar Indah",
                    isBusyIssuingQr = false,
                    isGeneratingPdf = false,
                    generationProgressText = null,
                    generatedResult = null,
                    generatedFileName = "QR_Peserta_PosMawar_2026-12-29.pdf",
                    feedbackMessage = null,
                    errorMessage = null,
                    onIssueMissingQrs = {},
                    onGeneratePdf = { cards, _ -> generatedCards = cards.size },
                    onSavePdf = {},
                    onSharePdf = {},
                    onPrintPdf = {},
                    onDismissFeedback = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Cetak Semua QR Peserta").assertIsDisplayed()
        composeRule.onNodeWithTag("bulk_qr_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("bulk_qr_missing_notice").assertIsDisplayed()

        composeRule.onNodeWithTag("bulk_qr_export_list")
            .performScrollToNode(hasTestTag("bulk_qr_a4_preview_canvas"))
        composeRule.onNodeWithTag("bulk_qr_a4_preview_canvas").assertIsDisplayed()

        composeRule.onNodeWithTag("bulk_qr_export_list")
            .performScrollToNode(hasTestTag("bulk_qr_generate_pdf_button"))
        composeRule.onNodeWithTag("bulk_qr_generate_pdf_button").performClick()
        assertEquals(1, generatedCards)
    }
}
