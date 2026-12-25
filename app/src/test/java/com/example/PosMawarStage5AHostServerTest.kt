package com.example

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.example.core.hostserver.AndroidLocalNetworkMonitor
import com.example.core.hostserver.DatabaseHealthStatus
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerErrorCode
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.HostServerState
import com.example.core.hostserver.LocalHostAuthGuard
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.hostserver.LocalInterfaceAddress
import com.example.core.hostserver.LocalNetworkStateProvider
import com.example.core.hostserver.NetworkConnectivityState
import com.example.core.hostserver.NetworkInterfaceScanner
import com.example.core.model.ParticipantCategory
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.HostPairingVaultStore
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage5AHostServerTest {

    private lateinit var context: Context
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var identityStore: HostIdentityStore
    private lateinit var certificateManager: HostCertificateManager
    private lateinit var vaultStore: HostPairingVaultStore
    private lateinit var tempFiles: MutableList<File>
    private lateinit var fakeNetworkProvider: MutableTestNetworkStateProvider
    private val managersToClean = mutableListOf<LocalHostServerManager>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("posmawar_host_server_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        tempFiles = mutableListOf()
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = "test_stage5a_${UUID.randomUUID()}.db",
        )
        identityStore = HostIdentityStore(context)
        val certFile = File(context.noBackupFilesDir, "test_tls_5a_${UUID.randomUUID()}.json").also { tempFiles += it }
        val vaultFile = File(context.noBackupFilesDir, "test_vault_5a_${UUID.randomUUID()}.json").also { tempFiles += it }
        certificateManager = HostCertificateManager(storageFile = certFile)
        vaultStore = HostPairingVaultStore(storageFile = vaultFile)
        fakeNetworkProvider = MutableTestNetworkStateProvider(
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
            runCatching { context.deleteDatabase(dbManager.databaseName) }
            tempFiles.forEach { runCatching { it.delete() } }
        }
    }

    private fun createManager(
        networkProvider: LocalNetworkStateProvider = fakeNetworkProvider,
        bindHostOverride: String? = "127.0.0.1",
    ): LocalHostServerManager {
        val pairingMgr = HostPairingManager(
            databaseController = dbManager,
            identityStore = identityStore,
            certificateManager = certificateManager,
            vaultStore = vaultStore,
        )
        return LocalHostServerManager(
            databaseController = dbManager,
            identityStore = identityStore,
            networkStateProvider = networkProvider,
            certificateManager = certificateManager,
            pairingManager = pairingMgr,
            authValidator = pairingMgr,
            bindHostOverride = bindHostOverride,
        ).also { managersToClean += it }
    }

    private fun findAvailablePort(): Int {
        return ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
    }

    @Test
    fun `server starts and stops cleanly and releases bound port`() {
        runBlocking {
            val manager = createManager()
            val port = findAvailablePort()

            val startResult = manager.start(port)
            assertTrue(startResult is HostServerStartResult.Started)
            assertEquals(HostServerState.RUNNING, manager.status.value.state)
            assertEquals("https://127.0.0.1:$port", manager.status.value.baseUrl())
            assertFalse(manager.status.value.certFingerprintSha256.isNullOrBlank())

            val stoppedSnapshot = manager.stop(explicitUserAction = true)
            assertEquals(HostServerState.STOPPED, stoppedSnapshot.state)
            assertTrue(stoppedSnapshot.userExplicitlyStopped)
            assertNull(stoppedSnapshot.baseUrl())

            // Port harus benar-benar dilepas sehingga bisa dipakai kembali tanpa error Address already in use
            ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).use { socket ->
                assertTrue(socket.isBound)
            }
        }
    }

    @Test
    fun `double start is prevented cleanly without spawning duplicate server`() {
        runBlocking {
            val manager = createManager()
            val port = findAvailablePort()

            val first = manager.start(port)
            assertTrue(first is HostServerStartResult.Started)
            val startedAt = manager.status.value.startedAtEpochMs

            val second = manager.start(port + 1)
            assertTrue(second is HostServerStartResult.AlreadyRunning)
            assertEquals(port, manager.status.value.port)
            assertEquals(startedAt, manager.status.value.startedAtEpochMs)
        }
    }

    @Test
    fun `health info and status endpoints return valid non-sensitive diagnostics via HTTPS TLS pinning and reject HTTP`() {
        runBlocking {
            val manager = createManager()
            val port = findAvailablePort()
            assertTrue(manager.start(port) is HostServerStartResult.Started)
            val fingerprint = manager.status.value.certFingerprintSha256!!
            val pinnedClient = PinnedHttpsClientFactory.buildPinnedClient(fingerprint)

            val healthRes = PinnedHttpsClientFactory.executeGet(pinnedClient, "https://127.0.0.1:$port/api/v1/health")
            assertEquals(200, healthRes.statusCode)
            val healthJson = JSONObject(healthRes.body)
            assertEquals("UP", healthJson.getString("status"))
            assertTrue(healthJson.getBoolean("tlsEnabled"))
            assertEquals("READY", healthJson.getString("databaseStatus"))
            assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, healthJson.getInt("databaseVersion"))
            assertEquals("v1", healthJson.getString("apiVersion"))
            assertTrue(healthJson.getString("serverTimeIso").endsWith("Z"))
            assertTrue(healthJson.getLong("serverTimeEpochMs") > 0L)

            val infoRes = PinnedHttpsClientFactory.executeGet(pinnedClient, "https://127.0.0.1:$port/api/v1/host/info")
            assertEquals(200, infoRes.statusCode)
            val infoJson = JSONObject(infoRes.body)
            assertEquals("PosMawar", infoJson.getString("appName"))
            assertEquals("Posyandu Mawar Indah RW 04 Kelurahan Manyaran", infoJson.getString("posyanduName"))
            assertEquals("https", infoJson.getString("protocol"))
            assertTrue(UUID.fromString(infoJson.getString("hostId")).toString().isNotEmpty())
            assertEquals("v1", infoJson.getString("apiVersion"))
            assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, infoJson.getInt("databaseVersion"))
            assertEquals("RUNNING", infoJson.getString("serviceStatus"))

            val statusRes = PinnedHttpsClientFactory.executeGet(pinnedClient, "https://127.0.0.1:$port/api/v1/host/status")
            assertEquals(200, statusRes.statusCode)
            val statusJson = JSONObject(statusRes.body)
            assertTrue(statusJson.getBoolean("isRunning"))
            assertEquals("https", statusJson.getString("protocol"))
            assertEquals("RUNNING", statusJson.getString("serverState"))
            assertTrue(statusJson.getLong("startedAtEpochMs") > 0L)
            assertTrue(statusJson.getLong("uptimeSeconds") >= 0L)
            assertTrue(statusJson.getInt("activeConnections") >= 1)

            // Plaintext HTTP pada port HTTPS harus gagal / tidak dilayani
            val plainHttpFailed = runCatching {
                HttpClient(CIO).use { plainClient ->
                    plainClient.get("http://127.0.0.1:$port/api/v1/health")
                }
            }.isFailure
            assertTrue(plainHttpFailed)
        }
    }

    @Test
    fun `database readiness is accurately detected when open vs closed`() {
        runBlocking {
            val manager = createManager()
            assertEquals(DatabaseHealthStatus.READY, manager.inspectDatabaseHealth().status)

            dbManager.closeHostDatabase()
            val closedHealth = manager.inspectDatabaseHealth()
            assertEquals(DatabaseHealthStatus.ERROR, closedHealth.status)

            val port = findAvailablePort()
            val startWhileClosed = manager.start(port)
            assertTrue(startWhileClosed is HostServerStartResult.Failed)
            assertEquals(
                HostServerErrorCode.DATABASE_NOT_READY,
                (startWhileClosed as HostServerStartResult.Failed).errorCode,
            )

            dbManager.reopenHostDatabase()
            assertEquals(DatabaseHealthStatus.READY, manager.inspectDatabaseHealth().status)
        }
    }

    @Test
    fun `port conflict fails safely without starting a duplicate or hidden server`() {
        runBlocking {
            val manager = createManager()
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { occupyingSocket ->
                val occupiedPort = occupyingSocket.localPort
                val result = manager.start(occupiedPort)
                assertTrue(result is HostServerStartResult.Failed)
                val failed = result as HostServerStartResult.Failed
                assertEquals(HostServerErrorCode.PORT_IN_USE, failed.errorCode)
                assertEquals(HostServerState.ERROR, manager.status.value.state)
                assertFalse(manager.status.value.isRunning)
            }
        }
    }

    @Test
    fun `api does not expose participant family nik or medical records and blocks protected routes`() {
        runBlocking {
            val now = System.currentTimeMillis()
            val hostDb = dbManager.hostDatabase
            val secretFamilyId = "fam-stage5a-secret"
            val secretParticipantName = "Siti Rahasia Warga"
            val secretNik = "3374019901010001"
            hostDb.identityDao().insertFamilyRaw(
                FamilyEntity(
                    familyId = secretFamilyId,
                    familyCardNumber = "3374011234560001",
                    headOfFamilyName = "Budi Rahasia",
                    address = "Jl. Mawar No. 99",
                    rt = "04",
                    rw = "04",
                    village = "Manyaran",
                    createdAt = now,
                    updatedAt = now,
                ),
            )
            hostDb.identityDao().insertParticipantRaw(
                ParticipantEntity(
                    participantId = "part-stage5a-secret",
                    participantCode = "PM-99999",
                    familyId = secretFamilyId,
                    fullName = secretParticipantName,
                    normalizedName = "siti rahasia warga",
                    nikNormalized = secretNik,
                    birthDate = "1995-05-05",
                    gender = "PEREMPUAN",
                    primaryCategory = ParticipantCategory.IBU_HAMIL.name,
                    address = "Jl. Mawar No. 99",
                    guardianName = null,
                    guardianRelationship = null,
                    registrationNote = "Catatan sensitif tidak boleh bocor",
                    status = DatabaseConstants.ParticipantStatus.AKTIF,
                    createdAt = now,
                    updatedAt = now,
                ),
            )

            val manager = createManager()
            val port = findAvailablePort()
            assertTrue(manager.start(port) is HostServerStartResult.Started)
            val pinnedClient = PinnedHttpsClientFactory.buildPinnedClient(manager.status.value.certFingerprintSha256!!)

            val missingRoutes = listOf(
                "/api/v1/measurements",
            )
            for (route in missingRoutes) {
                val res = PinnedHttpsClientFactory.executeGet(pinnedClient, "https://127.0.0.1:$port$route")
                assertEquals(404, res.statusCode)
            }

            val protectedRoutes = listOf(
                "/api/v1/admin/ping",
                "/api/v1/sync/status",
                "/api/v1/client/status",
                "/api/v1/participants",
                "/api/v1/families",
            )
            for (route in protectedRoutes) {
                val res = PinnedHttpsClientFactory.executeGet(pinnedClient, "https://127.0.0.1:$port$route")
                assertEquals(401, res.statusCode)
                assertFalse(res.body.contains(secretParticipantName))
                assertFalse(res.body.contains(secretNik))
            }

            val diagnosticPayloads = listOf(
                PinnedHttpsClientFactory.executeGet(pinnedClient, "https://127.0.0.1:$port/api/v1/health").body,
                PinnedHttpsClientFactory.executeGet(pinnedClient, "https://127.0.0.1:$port/api/v1/host/info").body,
                PinnedHttpsClientFactory.executeGet(pinnedClient, "https://127.0.0.1:$port/api/v1/host/status").body,
            )
            diagnosticPayloads.forEach { body ->
                assertFalse(body.contains(secretParticipantName))
                assertFalse(body.contains(secretNik))
                assertFalse(body.contains("Budi Rahasia"))
            }
        }
    }

    @Test
    fun `foreground service starts with https notification handles timeout and stops cleanly`() {
        runBlocking {
            val manager = createManager()
            HostServerForegroundService.testServerManagerProvider = { manager }
            val port = findAvailablePort()

            val startIntent = Intent(context, HostServerForegroundService::class.java).apply {
                action = HostServerForegroundService.ACTION_START_HOST_SERVER
                putExtra(HostServerForegroundService.EXTRA_PORT, port)
            }
            val controller = Robolectric.buildService(HostServerForegroundService::class.java, startIntent)
            val service = controller.create().startCommand(0, 0).get()

            waitUntil { manager.status.value.isRunning }

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            val shadowNm = Shadows.shadowOf(nm)
            waitUntil {
                val n = shadowNm.getNotification(HostServerForegroundService.NOTIFICATION_ID)
                n?.extras?.getCharSequence(NotificationCompat.EXTRA_TEXT)?.toString()?.contains("https://") == true
            }
            val notification: Notification = shadowNm.getNotification(HostServerForegroundService.NOTIFICATION_ID)
                ?: Shadows.shadowOf(service).lastForegroundNotification
            assertNotNull(notification)
            val title = notification.extras.getCharSequence(NotificationCompat.EXTRA_TITLE)?.toString().orEmpty()
            val text = notification.extras.getCharSequence(NotificationCompat.EXTRA_TEXT)?.toString().orEmpty()
            assertTrue(title.contains("Host PosMawar"))
            assertTrue(text.contains("https://"))
            assertTrue(text.contains("$port"))
            assertTrue(notification.actions.any { it.title?.toString()?.contains("Hentikan") == true })

            // Audit Android 15+ dataSync timeout handler
            service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            waitUntil { manager.status.value.foregroundServiceTimeoutReached }
            assertFalse(manager.status.value.isRunning)
            assertEquals(HostServerErrorCode.FGS_TIMEOUT_REACHED, manager.status.value.errorCode)
        }
    }

    @Test
    fun `server remains running when Activity is destroyed and does not auto restart after explicit stop`() {
        runBlocking {
            val manager = createManager()
            HostServerForegroundService.testServerManagerProvider = { manager }
            val port = findAvailablePort()

            val serviceIntent = Intent(context, HostServerForegroundService::class.java).apply {
                action = HostServerForegroundService.ACTION_START_HOST_SERVER
                putExtra(HostServerForegroundService.EXTRA_PORT, port)
            }
            val serviceController = Robolectric.buildService(HostServerForegroundService::class.java, serviceIntent)
            val service = serviceController.create().startCommand(0, 0).get()
            waitUntil { manager.status.value.isRunning }
            val pinnedClient = PinnedHttpsClientFactory.buildPinnedClient(manager.status.value.certFingerprintSha256!!)

            // Simulasikan siklus hidup Activity dibuka lalu ditutup sepenuhnya
            val activityController = Robolectric.buildActivity(MainActivity::class.java).setup()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            activityController.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertTrue(manager.status.value.isRunning)
            val res = PinnedHttpsClientFactory.executeGet(pinnedClient, "https://127.0.0.1:$port/api/v1/health")
            assertEquals(200, res.statusCode)

            // User menghentikan server secara eksplisit
            val stopIntent = Intent(context, HostServerForegroundService::class.java).apply {
                action = HostServerForegroundService.ACTION_STOP_HOST_SERVER
            }
            service.onStartCommand(stopIntent, 0, 2)
            waitUntil { manager.status.value.state == HostServerState.STOPPED }

            // Simulasikan jaringan pulih dan OS mengirim restart command tanpa aksi user
            fakeNetworkProvider.emit(
                NetworkConnectivityState(
                    wifiConnected = false,
                    localIpAddress = null,
                ),
            )
            delay(80)
            fakeNetworkProvider.emit(
                NetworkConnectivityState(
                    wifiConnected = true,
                    localIpAddress = "127.0.0.1",
                ),
            )
            service.onStartCommand(null, 0, 3)
            delay(120)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertFalse(manager.status.value.isRunning)
            assertEquals(HostServerState.STOPPED, manager.status.value.state)
            assertTrue(manager.status.value.userExplicitlyStopped)
        }
    }

    @Test
    fun `network monitor never fabricates IP when offline and filters non-local public networks`() {
        runBlocking {
            val emptyScanner = NetworkInterfaceScanner {
                listOf(
                    LocalInterfaceAddress("rmnet_data0", "36.80.12.44", isUp = true, isLoopback = false, isSiteLocal = false),
                    LocalInterfaceAddress("lo", "127.0.0.1", isUp = true, isLoopback = true, isSiteLocal = false),
                )
            }
            val offlineMonitor = AndroidLocalNetworkMonitor(context, interfaceScanner = emptyScanner)
            val offlineState = offlineMonitor.refreshNow()
            assertNull(offlineState.localIpAddress)
            assertFalse(offlineState.isReadyForLocalHost)

            val noIpManager = createManager(
                networkProvider = offlineMonitor,
                bindHostOverride = null,
            )
            val failedNoIp = noIpManager.start(findAvailablePort())
            assertTrue(failedNoIp is HostServerStartResult.Failed)
            assertEquals(
                HostServerErrorCode.NO_LOCAL_IP,
                (failedNoIp as HostServerStartResult.Failed).errorCode,
            )

            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            Shadows.shadowOf(cm).clearAllNetworks()
            val disconnectedState = offlineMonitor.refreshNow()
            assertFalse(disconnectedState.hasLocalNetwork)
            assertNull(disconnectedState.localIpAddress)

            val failedOffline = noIpManager.start(findAvailablePort())
            assertTrue(failedOffline is HostServerStartResult.Failed)
            assertEquals(
                HostServerErrorCode.NETWORK_UNAVAILABLE,
                (failedOffline as HostServerStartResult.Failed).errorCode,
            )

            val hotspotScanner = NetworkInterfaceScanner {
                listOf(
                    LocalInterfaceAddress("rmnet_data0", "36.80.12.44", isUp = true, isLoopback = false, isSiteLocal = false),
                    LocalInterfaceAddress("ap0", "192.168.43.1", isUp = true, isLoopback = false, isSiteLocal = true),
                )
            }
            val hotspotMonitor = AndroidLocalNetworkMonitor(context, interfaceScanner = hotspotScanner)
            val hotspotState = hotspotMonitor.refreshNow()
            assertTrue(hotspotState.hotspotActive)
            assertEquals("192.168.43.1", hotspotState.localIpAddress)

            assertTrue(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("192.168.43.1"))
            assertTrue(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("10.0.2.15"))
            assertTrue(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("172.16.5.2"))
            assertTrue(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("127.0.0.1"))
            assertFalse(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("8.8.8.8"))
            assertFalse(LocalHostAuthGuard.isAllowedLocalIpv4OrLoopback("36.80.12.44"))
        }
    }

    private suspend fun waitUntil(
        timeoutMs: Long = 5000L,
        predicate: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            delay(40L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }

    private class MutableTestNetworkStateProvider(
        initialState: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val _state = MutableStateFlow(initialState)
        override val networkState: StateFlow<NetworkConnectivityState> = _state.asStateFlow()

        override fun refreshNow(): NetworkConnectivityState = _state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit

        fun emit(state: NetworkConnectivityState) {
            _state.value = state
        }
    }
}
