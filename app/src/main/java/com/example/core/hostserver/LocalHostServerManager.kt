package com.example.core.hostserver

import android.content.Context
import com.example.core.auth.AuthorizationException
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PrefsAuthBootstrapStateStore
import com.example.core.auth.PosMawarRbacEngine
import com.example.core.auth.UserAccountSummary
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.auth.UserSessionValidationOutcome
import com.example.core.pairing.ClientPairingRepository
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.HostPairingVaultStore
import com.example.core.pairing.PairingPollOutcome
import com.example.core.pairing.PairingRequestSubmitOutcome
import com.example.core.pairing.TokenRefreshOutcome
import com.example.core.session.CreateSessionRequest
import com.example.core.session.PosyanduSessionManager
import com.example.core.session.SessionConflictException
import com.example.core.session.SessionDetailSummary
import com.example.core.session.SessionFilterQuery
import com.example.core.session.SessionPeriodFilter
import com.example.core.session.UpdateSessionRequest
import com.example.core.examination.ExaminationManager
import com.example.core.examination.ExaminationValidationException
import com.example.core.measurement.MeasurementManager
import com.example.core.measurement.MeasurementValidationException
import com.example.core.followup.FollowUpManager
import com.example.core.followup.FollowUpValidationException
import com.example.core.operations.VisitCompletionAndSessionSummaryManager
import com.example.core.service.ServiceManager
import com.example.core.service.ServiceValidationException
import com.example.core.sync.HostConflictResolutionService
import com.example.core.sync.HostInboundSyncService
import com.example.core.sync.HostOutboundMutationService
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitQueueManager
import com.example.data.local.HostDatabaseController
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.DuplicateVisitException
import com.example.data.local.common.EntityNotFoundException
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pengelola inti server HTTPS lokal Ktor (Netty TLS) pada perangkat Host PosMawar.
 * Mengatur siklus start/stop/restart, pencegahan double-start, validasi port,
 * identitas sertifikat TLS persisten, pairing QR & otorisasi perangkat Client,
 * serta penanganan batas waktu Foreground Service Android 15+.
 */
class LocalHostServerManager(
    private val databaseController: HostDatabaseController,
    private val identityStore: HostIdentityStore,
    private val networkStateProvider: LocalNetworkStateProvider,
    val certificateManager: HostCertificateManager = HostCertificateManager(databaseController.applicationContext),
    val pairingManager: HostPairingManager = HostPairingManager(
        databaseController = databaseController,
        identityStore = identityStore,
        certificateManager = certificateManager,
        vaultStore = HostPairingVaultStore(databaseController.applicationContext),
    ),
    private val authValidator: HostAuthValidator = pairingManager,
    private val bindHostOverride: String? = null,
    val userAuthManager: UserAuthAccountManager = UserAuthAccountManager(
        databaseController = databaseController,
        hostDeviceIdProvider = { identityStore.getOrCreateHostId() },
    ),
    val sessionManager: PosyanduSessionManager = PosyanduSessionManager(
        databaseController = databaseController,
        userAuthManager = userAuthManager,
    ),
    val visitQueueManager: VisitQueueManager = VisitQueueManager(
        databaseController = databaseController,
        userAuthManager = userAuthManager,
    ),
    val measurementManager: MeasurementManager = MeasurementManager(
        databaseController = databaseController,
        userAuthManager = userAuthManager,
        visitQueueManager = visitQueueManager,
    ),
    val examinationManager: ExaminationManager = ExaminationManager(
        databaseController = databaseController,
        userAuthManager = userAuthManager,
        visitQueueManager = visitQueueManager,
        measurementManager = measurementManager,
    ),
    val serviceManager: ServiceManager = ServiceManager(
        databaseController = databaseController,
        userAuthManager = userAuthManager,
        visitQueueManager = visitQueueManager,
        measurementManager = measurementManager,
    ),
    val followUpManager: FollowUpManager = FollowUpManager(
        databaseController = databaseController,
        userAuthManager = userAuthManager,
    ),
    val operationalManager: VisitCompletionAndSessionSummaryManager = VisitCompletionAndSessionSummaryManager(
        databaseController = databaseController,
        userAuthManager = userAuthManager,
        visitQueueManager = visitQueueManager,
        sessionManager = sessionManager,
        measurementManager = measurementManager,
        examinationManager = examinationManager,
        serviceManager = serviceManager,
    ),
    val outboundMutationService: HostOutboundMutationService = HostOutboundMutationService(
        databaseController = databaseController,
        pairingManager = pairingManager,
        userAuthManager = userAuthManager,
    ),
    val inboundSyncService: HostInboundSyncService = HostInboundSyncService(
        databaseController = databaseController,
        pairingManager = pairingManager,
        userAuthManager = userAuthManager,
    ),
    val conflictResolutionService: HostConflictResolutionService = HostConflictResolutionService(
        databaseController = databaseController,
        userAuthManager = userAuthManager,
        pairingManager = pairingManager,
    ),
) {
    private val serverMutex = Mutex()
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var activeEngine: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>? = null
    private var activeStorePassCopy: CharArray? = null
    @Volatile
    private var selectedDisplayIpOverride: String? = null
    private val activeConnections = AtomicInteger(0)
    private var networkObserverJob: Job? = null

    private val _status = MutableStateFlow(
        HostServerStatusSnapshot(
            state = HostServerState.STOPPED,
            hostId = identityStore.getOrCreateHostId(),
            port = identityStore.getConfiguredPort(),
            certFingerprintSha256 = certificateManager.getCurrentFingerprintOrNull(),
            databaseHealth = inspectDatabaseHealth(),
            networkState = networkStateProvider.networkState.value,
            userExplicitlyStopped = identityStore.wasStoppedExplicitlyByUser(),
        ),
    )
    val status: StateFlow<HostServerStatusSnapshot> = _status.asStateFlow()

    init {
        networkStateProvider.startMonitoring()
        startNetworkObservation()
    }

    fun inspectDatabaseHealth(): DatabaseHealthSnapshot {
        if (databaseController.isHostDatabaseClosed) {
            return DatabaseHealthSnapshot(
                status = DatabaseHealthStatus.ERROR,
                databaseVersion = DatabaseConstants.HOST_DATABASE_VERSION,
                isOpen = false,
                detailMessage = "Database Host sedang ditutup (mis. proses backup/restore atau penutupan koneksi).",
            )
        }
        return runCatching {
            val roomDb = databaseController.hostDatabase
            val sqliteDb = roomDb.openHelper.readableDatabase
            if (!sqliteDb.isOpen) {
                return DatabaseHealthSnapshot(
                    status = DatabaseHealthStatus.ERROR,
                    databaseVersion = DatabaseConstants.HOST_DATABASE_VERSION,
                    isOpen = false,
                    detailMessage = "Koneksi database SQLite Host dalam keadaan tertutup.",
                )
            }
            sqliteDb.query("SELECT 1").use { cursor ->
                if (!cursor.moveToFirst()) {
                    return DatabaseHealthSnapshot(
                        status = DatabaseHealthStatus.ERROR,
                        databaseVersion = sqliteDb.version,
                        isOpen = true,
                        detailMessage = "Database SQLite Host tidak merespons kueri kesehatan.",
                    )
                }
            }
            val dbVersion = sqliteDb.version
            if (dbVersion != DatabaseConstants.HOST_DATABASE_VERSION) {
                DatabaseHealthSnapshot(
                    status = DatabaseHealthStatus.ERROR,
                    databaseVersion = dbVersion,
                    isOpen = true,
                    detailMessage = "Versi database ($dbVersion) tidak sesuai target v${DatabaseConstants.HOST_DATABASE_VERSION}.",
                )
            } else {
                DatabaseHealthSnapshot(
                    status = DatabaseHealthStatus.READY,
                    databaseVersion = dbVersion,
                    isOpen = true,
                    detailMessage = "Database Host v$dbVersion siap.",
                )
            }
        }.getOrElse { error ->
            DatabaseHealthSnapshot(
                status = DatabaseHealthStatus.ERROR,
                databaseVersion = DatabaseConstants.HOST_DATABASE_VERSION,
                isOpen = false,
                detailMessage = "Database Host tidak siap: ${error.message ?: "kesalahan SQLite"}",
            )
        }
    }

    fun selectDisplayIp(ip: String): Boolean {
        val cleanIp = ip.trim()
        if (!LocalHostAuthGuard.isPrivateSiteLocalIpv4(cleanIp)) return false
        val network = networkStateProvider.refreshNow()
        if (cleanIp !in network.availableLocalIpv4s) return false
        selectedDisplayIpOverride = cleanIp
        val current = _status.value
        _status.value = current.copy(
            networkState = network,
            displayIpAddress = cleanIp,
        )
        return true
    }

    private fun resolveEffectiveDisplayIp(
        network: NetworkConnectivityState,
        fallback: String? = null,
    ): String? {
        val explicitBindOverride = bindHostOverride?.trim()?.takeUnless {
            it.isEmpty() || it == "0.0.0.0" || it == "::"
        }
        if (explicitBindOverride != null) return explicitBindOverride
        val userSelected = selectedDisplayIpOverride
        if (userSelected != null && userSelected in network.availableLocalIpv4s) {
            return userSelected
        }
        if (userSelected != null) {
            selectedDisplayIpOverride = null
        }
        return network.localIpAddress ?: fallback?.takeUnless { it == "0.0.0.0" || it == "::" }
    }

    fun refreshDiagnostics() {
        val network = networkStateProvider.refreshNow()
        val dbHealth = inspectDatabaseHealth()
        val current = _status.value
        _status.value = current.copy(
            certFingerprintSha256 = certificateManager.getCurrentFingerprintOrNull() ?: current.certFingerprintSha256,
            databaseHealth = dbHealth,
            networkState = network,
            displayIpAddress = if (current.isRunning) {
                resolveEffectiveDisplayIp(
                    network = network,
                    fallback = current.displayIpAddress ?: current.bindHost,
                )
            } else {
                resolveEffectiveDisplayIp(network = network, fallback = null)
            },
        )
    }

    fun markForegroundServiceState(active: Boolean) {
        _status.value = _status.value.copy(foregroundServiceActive = active)
    }

    fun reportForegroundServiceStartBlocked(reason: String) {
        _status.value = _status.value.copy(
            state = HostServerState.ERROR,
            errorCode = HostServerErrorCode.FGS_START_NOT_ALLOWED,
            errorMessage = reason,
            foregroundServiceActive = false,
        )
    }

    suspend fun handleForegroundServiceTimeout(): HostServerStatusSnapshot {
        return serverMutex.withLock {
            stopInternal(
                explicitUserAction = false,
                errorCode = HostServerErrorCode.FGS_TIMEOUT_REACHED,
                errorMessage = "Batas waktu latar belakang Android 15+ (dataSync 6 jam/24 jam) tercapai. Buka PosMawar di layar depan untuk melanjutkan layanan Host.",
                timeoutReached = true,
            )
        }
    }

    suspend fun start(requestedPort: Int = _status.value.port): HostServerStartResult {
        return serverMutex.withLock {
            startInternal(requestedPort)
        }
    }

    suspend fun stop(explicitUserAction: Boolean = true): HostServerStatusSnapshot {
        return serverMutex.withLock {
            stopInternal(
                explicitUserAction = explicitUserAction,
                errorCode = null,
                errorMessage = null,
            )
        }
    }

    suspend fun restart(requestedPort: Int = _status.value.port): HostServerStartResult {
        return serverMutex.withLock {
            stopInternal(
                explicitUserAction = false,
                errorCode = null,
                errorMessage = null,
            )
            startInternal(requestedPort)
        }
    }

    suspend fun rotateCertificateAndRestartIfRunning(
        reason: String = "Rotasi sertifikat TLS oleh operator Host",
    ): String {
        val wasRunning = _status.value.isRunning
        val port = _status.value.port
        val newFingerprint = pairingManager.rotateHostCertificate(reason)
        _status.value = _status.value.copy(certFingerprintSha256 = newFingerprint)
        if (wasRunning) {
            restart(port)
        }
        return newFingerprint
    }

    fun updatePortPreference(port: Int) {
        if (port in HostServerConstants.MIN_PORT..HostServerConstants.MAX_PORT) {
            identityStore.saveConfiguredPort(port)
            if (!_status.value.isRunning) {
                _status.value = _status.value.copy(port = port, errorMessage = null, errorCode = null)
            }
        }
    }

    fun shutdownObserver() {
        networkObserverJob?.cancel()
        networkStateProvider.stopMonitoring()
    }

    private suspend fun startInternal(requestedPort: Int): HostServerStartResult {
        val current = _status.value
        if (activeEngine != null && current.state == HostServerState.RUNNING) {
            return HostServerStartResult.AlreadyRunning(current)
        }

        val hostId = identityStore.getOrCreateHostId()
        val network = networkStateProvider.refreshNow()
        val dbHealth = inspectDatabaseHealth()

        if (requestedPort !in HostServerConstants.MIN_PORT..HostServerConstants.MAX_PORT) {
            return failStart(
                code = HostServerErrorCode.INVALID_PORT,
                message = "Port server harus berada di rentang ${HostServerConstants.MIN_PORT}–${HostServerConstants.MAX_PORT}.",
                port = requestedPort,
                hostId = hostId,
                network = network,
                dbHealth = dbHealth,
            )
        }

        if (dbHealth.status != DatabaseHealthStatus.READY) {
            return failStart(
                code = HostServerErrorCode.DATABASE_NOT_READY,
                message = dbHealth.detailMessage,
                port = requestedPort,
                hostId = hostId,
                network = network,
                dbHealth = dbHealth,
            )
        }

        val cleanOverride = bindHostOverride?.trim()?.takeIf { it.isNotEmpty() }
        val explicitDisplayOverride = cleanOverride?.takeUnless { it == "0.0.0.0" || it == "::" }
        val targetDisplayIp = explicitDisplayOverride
            ?: network.localIpAddress?.trim()?.takeIf { it.isNotEmpty() }
        val targetBindHost = resolveTargetBindHost(network)
        if (targetBindHost == null || targetDisplayIp == null) {
            val code = if (!network.hasLocalNetwork) {
                HostServerErrorCode.NETWORK_UNAVAILABLE
            } else {
                HostServerErrorCode.NO_LOCAL_IP
            }
            val msg = if (!network.hasLocalNetwork) {
                "Wi-Fi atau Hotspot lokal belum aktif. Aktifkan Wi-Fi atau Hotspot HP terlebih dahulu."
            } else {
                "Perangkat belum memperoleh alamat IP lokal pada jaringan Wi-Fi/Hotspot."
            }
            return failStart(
                code = code,
                message = msg,
                port = requestedPort,
                hostId = hostId,
                network = network,
                dbHealth = dbHealth,
            )
        }

        val tlsMaterial = runCatching {
            certificateManager.getOrCreateTlsIdentity(
                hostUuid = hostId,
                hostIpHint = targetDisplayIp,
            )
        }.getOrElse { ex ->
            return failStart(
                code = HostServerErrorCode.TLS_INIT_FAILED,
                message = "Gagal menyiapkan sertifikat TLS lokal Host: ${ex.message ?: "kesalahan kriptografi"}",
                port = requestedPort,
                hostId = hostId,
                network = network,
                dbHealth = dbHealth,
            )
        }

        identityStore.setStoppedExplicitlyByUser(false)
        identityStore.saveConfiguredPort(requestedPort)

        _status.value = current.copy(
            state = HostServerState.STARTING,
            hostId = hostId,
            bindHost = targetBindHost,
            displayIpAddress = targetDisplayIp,
            port = requestedPort,
            certFingerprintSha256 = tlsMaterial.certFingerprintSha256,
            databaseHealth = dbHealth,
            networkState = network,
            errorCode = null,
            errorMessage = null,
            userExplicitlyStopped = false,
            foregroundServiceTimeoutReached = false,
        )

        val portCheckFailure = withContext(Dispatchers.IO) {
            checkPortAvailability(targetBindHost, requestedPort)
        }
        if (portCheckFailure != null) {
            tlsMaterial.clearPassword()
            return failStart(
                code = HostServerErrorCode.PORT_IN_USE,
                message = "Port $requestedPort gagal digunakan karena sudah dipakai layanan lain.",
                port = requestedPort,
                hostId = hostId,
                network = network,
                dbHealth = dbHealth,
            )
        }

        var candidateEngine: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>? = null
        val storePassCopy = tlsMaterial.storePassword.copyOf()
        return try {
            candidateEngine = buildHttpsKtorServer(
                bindHost = targetBindHost,
                port = requestedPort,
                hostId = hostId,
                tlsMaterial = tlsMaterial,
                storePassForConnector = storePassCopy,
            )
            withContext(Dispatchers.IO) {
                candidateEngine.start(wait = false)
                withTimeout(SERVER_BIND_TIMEOUT_MS) {
                    candidateEngine.engine.resolvedConnectors()
                }
            }
            activeEngine = candidateEngine
            activeStorePassCopy = storePassCopy
            val refreshedNetwork = networkStateProvider.refreshNow()
            val runningSnapshot = HostServerStatusSnapshot(
                state = HostServerState.RUNNING,
                hostId = hostId,
                bindHost = targetBindHost,
                displayIpAddress = explicitDisplayOverride
                    ?: resolveEffectiveDisplayIp(refreshedNetwork, targetDisplayIp),
                port = requestedPort,
                certFingerprintSha256 = tlsMaterial.certFingerprintSha256,
                startedAtEpochMs = System.currentTimeMillis(),
                activeConnections = activeConnections.get(),
                databaseHealth = inspectDatabaseHealth(),
                networkState = refreshedNetwork,
                errorCode = null,
                errorMessage = null,
                userExplicitlyStopped = false,
                foregroundServiceActive = _status.value.foregroundServiceActive,
                foregroundServiceTimeoutReached = false,
            )
            _status.value = runningSnapshot
            identityStore.setServerWantedRunning(true)
            HostServerStartResult.Started(runningSnapshot)
        } catch (t: Throwable) {
            runCatching { candidateEngine?.stop(100, 300) }
            activeEngine = null
            storePassCopy.fill('\u0000')
            activeStorePassCopy = null
            val isPortConflict = hasBindExceptionCause(t)
            val code = if (isPortConflict) {
                HostServerErrorCode.PORT_IN_USE
            } else {
                HostServerErrorCode.START_FAILED
            }
            val msg = if (isPortConflict) {
                "Port $requestedPort sedang digunakan layanan lain dan gagal dibuka."
            } else {
                "Gagal memulai server HTTPS lokal Host: ${t.message ?: "kesalahan internal"}"
            }
            failStart(
                code = code,
                message = msg,
                port = requestedPort,
                hostId = hostId,
                network = network,
                dbHealth = inspectDatabaseHealth(),
            )
        } finally {
            tlsMaterial.clearPassword()
        }
    }

    private suspend fun stopInternal(
        explicitUserAction: Boolean,
        errorCode: HostServerErrorCode?,
        errorMessage: String?,
        timeoutReached: Boolean = false,
    ): HostServerStatusSnapshot {
        val current = _status.value
        val engineToStop = activeEngine
        activeEngine = null
        activeConnections.set(0)

        if (explicitUserAction) {
            identityStore.setStoppedExplicitlyByUser(true)
            identityStore.setServerWantedRunning(false)
        }

        if (engineToStop != null) {
            _status.value = current.copy(state = HostServerState.STOPPING)
            withContext(Dispatchers.IO) {
                runCatching {
                    engineToStop.stop(
                        gracePeriodMillis = 150,
                        timeoutMillis = 600,
                    )
                }
            }
        }
        activeStorePassCopy?.fill('\u0000')
        activeStorePassCopy = null

        val network = networkStateProvider.refreshNow()
        val stoppedSnapshot = HostServerStatusSnapshot(
            state = if (errorCode != null) HostServerState.ERROR else HostServerState.STOPPED,
            hostId = identityStore.getOrCreateHostId(),
            bindHost = null,
            displayIpAddress = network.localIpAddress,
            port = current.port,
            certFingerprintSha256 = certificateManager.getCurrentFingerprintOrNull() ?: current.certFingerprintSha256,
            startedAtEpochMs = null,
            activeConnections = 0,
            databaseHealth = inspectDatabaseHealth(),
            networkState = network,
            errorCode = errorCode,
            errorMessage = errorMessage,
            userExplicitlyStopped = if (explicitUserAction) true else identityStore.wasStoppedExplicitlyByUser(),
            foregroundServiceActive = if (explicitUserAction || timeoutReached) false else current.foregroundServiceActive,
            foregroundServiceTimeoutReached = timeoutReached,
        )
        _status.value = stoppedSnapshot
        return stoppedSnapshot
    }

    private fun failStart(
        code: HostServerErrorCode,
        message: String,
        port: Int,
        hostId: String,
        network: NetworkConnectivityState,
        dbHealth: DatabaseHealthSnapshot,
    ): HostServerStartResult.Failed {
        val failedSnapshot = HostServerStatusSnapshot(
            state = HostServerState.ERROR,
            hostId = hostId,
            bindHost = null,
            displayIpAddress = network.localIpAddress,
            port = port,
            certFingerprintSha256 = certificateManager.getCurrentFingerprintOrNull() ?: _status.value.certFingerprintSha256,
            startedAtEpochMs = null,
            activeConnections = 0,
            databaseHealth = dbHealth,
            networkState = network,
            errorCode = code,
            errorMessage = message,
            userExplicitlyStopped = identityStore.wasStoppedExplicitlyByUser(),
            foregroundServiceActive = _status.value.foregroundServiceActive,
        )
        _status.value = failedSnapshot
        return HostServerStartResult.Failed(
            errorCode = code,
            reason = message,
            snapshot = failedSnapshot,
        )
    }

    private fun resolveTargetBindHost(network: NetworkConnectivityState): String? {
        val overrideHost = bindHostOverride?.trim()?.takeIf { it.isNotEmpty() }
        if (overrideHost != null) {
            return if (LocalHostAuthGuard.isAllowedLocalSocketAddress(overrideHost)) {
                overrideHost
            } else {
                null
            }
        }
        val detectedIp = network.localIpAddress?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!LocalHostAuthGuard.isPrivateSiteLocalIpv4(detectedIp)) return null
        // Dengarkan di semua antarmuka lokal (Wi-Fi + Hotspot) agar perangkat Kader tidak gagal
        // saat HP Ketua memiliki dua antarmuka sekaligus (mis. Wi-Fi & Hotspot aktif bersamaan).
        // Keamanan tetap dijaga ketat oleh LocalHostAuthGuard yang menolak seluruh IP publik.
        return "0.0.0.0"
    }

    private fun buildHttpsKtorServer(
        bindHost: String,
        port: Int,
        hostId: String,
        tlsMaterial: com.example.core.pairing.HostTlsMaterial,
        storePassForConnector: CharArray,
    ): EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration> {
        return embeddedServer(
            factory = Netty,
            configure = {
                // Wajib HTTPS TLS saja; dilarang menambah connector HTTP plaintext untuk pairing/auth
                sslConnector(
                    keyStore = tlsMaterial.keyStore,
                    keyAlias = tlsMaterial.keyAlias,
                    keyStorePassword = { storePassForConnector },
                    privateKeyPassword = { storePassForConnector },
                ) {
                    this.host = bindHost
                    this.port = port
                }
            },
        ) {
            intercept(ApplicationCallPipeline.Monitoring) {
                val count = activeConnections.incrementAndGet()
                _status.value = _status.value.copy(activeConnections = count)
                try {
                    proceed()
                } finally {
                    val remaining = activeConnections.decrementAndGet().coerceAtLeast(0)
                    _status.value = _status.value.copy(activeConnections = remaining)
                }
            }

            LocalHostAuthGuard.installSecurityMiddleware(
                application = this,
                authValidator = authValidator,
                onAuthDenied = { deniedPath, remoteHost, reason ->
                    managerScope.launch {
                        userAuthManager.logUnauthorizedAccessAttempt(
                            actorUserId = null,
                            actorDeviceId = remoteHost,
                            actionTarget = deniedPath,
                            reason = reason,
                        )
                    }
                },
            )

            routing {
                route(HostServerConstants.API_BASE_PATH) {
                    // 1. Endpoint status & diagnostik non-sensitif
                    get("/health") {
                        val dbHealth = inspectDatabaseHealth()
                        val nowMs = System.currentTimeMillis()
                        val isHealthy = dbHealth.status == DatabaseHealthStatus.READY
                        val json = JSONObject().apply {
                            put("status", if (isHealthy) "UP" else "DEGRADED")
                            put("tlsEnabled", true)
                            put("certFingerprintSha256", tlsMaterial.certFingerprintSha256)
                            put("databaseStatus", dbHealth.status.code)
                            put("databaseVersion", dbHealth.databaseVersion)
                            put("apiVersion", HostServerConstants.API_VERSION)
                            put("serverTimeIso", formatIsoUtc(nowMs))
                            put("serverTimeEpochMs", nowMs)
                        }.toString()
                        call.respondText(
                            text = json,
                            contentType = ContentType.Application.Json,
                            status = if (isHealthy) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable,
                        )
                    }

                    get("/host/info") {
                        val snapshot = _status.value
                        val json = JSONObject().apply {
                            put("appName", HostServerConstants.APP_NAME)
                            put("posyanduName", HostServerConstants.POSYANDU_NAME)
                            put("hostId", hostId)
                            put("protocol", HostServerConstants.PROTOCOL_SCHEME)
                            put("certFingerprintSha256", tlsMaterial.certFingerprintSha256)
                            put("apiVersion", HostServerConstants.API_VERSION)
                            put("databaseVersion", DatabaseConstants.HOST_DATABASE_VERSION)
                            put("serviceStatus", snapshot.state.name)
                        }.toString()
                        call.respondText(
                            text = json,
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.OK,
                        )
                    }

                    get("/host/status") {
                        val snapshot = _status.value
                        val nowMs = System.currentTimeMillis()
                        val startedMs = snapshot.startedAtEpochMs
                        val json = JSONObject().apply {
                            put("isRunning", snapshot.isRunning)
                            put("protocol", HostServerConstants.PROTOCOL_SCHEME)
                            put("serverState", snapshot.state.name)
                            put("startedAtEpochMs", startedMs ?: JSONObject.NULL)
                            put("startedAtIso", startedMs?.let(::formatIsoUtc) ?: JSONObject.NULL)
                            put("uptimeSeconds", snapshot.uptimeSeconds(nowMs))
                            put("activeConnections", activeConnections.get())
                        }.toString()
                        call.respondText(
                            text = json,
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.OK,
                        )
                    }

                    // 2. Endpoint pairing sementara via HTTPS
                    post("/pairing/request") {
                        val rawBody = runCatching { call.receiveText() }.getOrDefault("")
                        val bodyJson = runCatching { JSONObject(rawBody) }.getOrNull()
                        if (bodyJson == null) {
                            call.respondText(
                                text = JSONObject().apply {
                                    put("error", "INVALID_JSON")
                                    put("message", "Payload JSON permintaan pairing tidak valid.")
                                }.toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.BadRequest,
                            )
                            return@post
                        }

                        val remoteIp = LocalHostAuthGuard.resolveSocketRemoteIp(call)
                        when (
                            val outcome = pairingManager.submitPairingRequest(
                                invitationId = bodyJson.optString("invitationId", ""),
                                inviteToken = bodyJson.optString("inviteToken", ""),
                                deviceName = bodyJson.optString("deviceName", "Perangkat Client"),
                                deviceModel = bodyJson.optString("deviceModel", "Android"),
                                osVersion = bodyJson.optString("osVersion", "Android"),
                                appVersion = bodyJson.optString("appVersion", "1.0"),
                                remoteIp = remoteIp,
                            )
                        ) {
                            is PairingRequestSubmitOutcome.Created -> {
                                val resp = JSONObject().apply {
                                    put("pairingRequestId", outcome.pairingRequestId)
                                    put("clientDeviceId", outcome.clientDeviceId)
                                    put("pollSecret", outcome.pollSecret)
                                    put("status", outcome.status.name)
                                }.toString()
                                call.respondText(
                                    text = resp,
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.Created,
                                )
                            }

                            is PairingRequestSubmitOutcome.Rejected -> {
                                val resp = JSONObject().apply {
                                    put("error", outcome.errorCode)
                                    put("message", outcome.message)
                                }.toString()
                                call.respondText(
                                    text = resp,
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.fromValue(outcome.httpStatusCode),
                                )
                            }
                        }
                    }

                    get("/pairing/status/{requestId}") {
                        val requestId = call.parameters["requestId"].orEmpty()
                        val pollSecret = call.request.headers[ClientPairingRepository.HEADER_PAIRING_POLL_TOKEN].orEmpty()
                        val remoteIp = LocalHostAuthGuard.resolveSocketRemoteIp(call)

                        when (val outcome = pairingManager.pollPairingStatus(requestId, pollSecret, remoteIp)) {
                            is PairingPollOutcome.Pending -> {
                                call.respondText(
                                    text = JSONObject().apply {
                                        put("clientDeviceId", outcome.clientDeviceId)
                                        put("status", outcome.status.name)
                                    }.toString(),
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.OK,
                                )
                            }

                            is PairingPollOutcome.Rejected -> {
                                call.respondText(
                                    text = JSONObject().apply {
                                        put("clientDeviceId", outcome.clientDeviceId)
                                        put("status", "REJECTED")
                                        put("message", outcome.reason)
                                    }.toString(),
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.OK,
                                )
                            }

                            is PairingPollOutcome.Revoked -> {
                                call.respondText(
                                    text = JSONObject().apply {
                                        put("clientDeviceId", outcome.clientDeviceId)
                                        put("status", "REVOKED")
                                        put("message", outcome.reason)
                                    }.toString(),
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.OK,
                                )
                            }

                            is PairingPollOutcome.ApprovedWithCredentials -> {
                                call.respondText(
                                    text = JSONObject().apply {
                                        put("status", outcome.status.name)
                                        put("clientDeviceId", outcome.clientDeviceId)
                                        put("hostUuid", outcome.hostUuid)
                                        put("hostName", outcome.hostName)
                                        put("accessToken", outcome.accessToken)
                                        put("accessTokenExpiresAtEpochMs", outcome.accessTokenExpiresAtEpochMs)
                                        put("refreshToken", outcome.refreshToken)
                                        put("refreshTokenExpiresAtEpochMs", outcome.refreshTokenExpiresAtEpochMs)
                                    }.toString(),
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.OK,
                                )
                            }

                            is PairingPollOutcome.Failed -> {
                                call.respondText(
                                    text = JSONObject().apply {
                                        put("error", outcome.errorCode)
                                        put("message", outcome.message)
                                    }.toString(),
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.fromValue(outcome.httpStatusCode),
                                )
                            }
                        }
                    }

                    // 3. Endpoint rotasi token perangkat Client
                    post("/auth/refresh") {
                        val rawBody = runCatching { call.receiveText() }.getOrDefault("")
                        val bodyJson = runCatching { JSONObject(rawBody) }.getOrNull()
                        if (bodyJson == null) {
                            call.respondText(
                                text = JSONObject().apply {
                                    put("error", "INVALID_JSON")
                                    put("message", "Payload JSON refresh token tidak valid.")
                                }.toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.BadRequest,
                            )
                            return@post
                        }

                        val remoteIp = LocalHostAuthGuard.resolveSocketRemoteIp(call)
                        when (
                            val outcome = pairingManager.refreshClientTokens(
                                clientDeviceId = bodyJson.optString("clientDeviceId", ""),
                                refreshToken = bodyJson.optString("refreshToken", ""),
                                remoteIp = remoteIp,
                            )
                        ) {
                            is TokenRefreshOutcome.Rotated -> {
                                call.respondText(
                                    text = JSONObject().apply {
                                        put("clientDeviceId", outcome.clientDeviceId)
                                        put("accessToken", outcome.accessToken)
                                        put("accessTokenExpiresAtEpochMs", outcome.accessTokenExpiresAtEpochMs)
                                        put("refreshToken", outcome.refreshToken)
                                        put("refreshTokenExpiresAtEpochMs", outcome.refreshTokenExpiresAtEpochMs)
                                    }.toString(),
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.OK,
                                )
                            }

                            is TokenRefreshOutcome.Failed -> {
                                call.respondText(
                                    text = JSONObject().apply {
                                        put("error", outcome.errorCode)
                                        put("message", outcome.message)
                                    }.toString(),
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.fromValue(outcome.httpStatusCode),
                                )
                            }
                        }
                    }

                    // 4. Endpoint perangkat Client terotentikasi (wajib Bearer access token aktif)
                    get("/client/status") {
                        val authRes = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        )
                        val clientId = (authRes as? HostAuthValidationResult.Allowed)?.clientId.orEmpty()
                        val rec = pairingManager.getClientStatusSnapshot(clientId)
                        val diag = runCatching { inboundSyncService.getSyncDiagnosticsSnapshot() }.getOrNull()
                        call.respondText(
                            text = JSONObject().apply {
                                put("clientDeviceId", clientId)
                                put("deviceName", rec?.deviceName ?: "-")
                                put("deviceModel", rec?.deviceModel ?: "-")
                                put("pairingStatus", rec?.pairingStatus?.name ?: "ACTIVE")
                                put("hostUuid", hostId)
                                put("accessTokenExpiresAtEpochMs", rec?.accessTokenExpiresAtEpochMs ?: 0L)
                                put("serverTimeEpochMs", System.currentTimeMillis())
                                if (diag != null) {
                                    put("latestJournalCursor", diag.first)
                                    put("hostSyncEpoch", diag.second)
                                }
                            }.toString(),
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.OK,
                        )
                    }

                    SyncHostRoutes.install(
                        route = this,
                        authValidator = authValidator,
                        outboundMutationService = outboundMutationService,
                        inboundSyncService = inboundSyncService,
                        conflictResolutionService = conflictResolutionService,
                        respondError = { callRef, status, code, message -> callRef.respondJsonError(status, code, message) },
                    )

                    // 5. Endpoint autentikasi pengguna & RBAC Tahap 6A (wajib device aktif + token perangkat + sesi pengguna + izin granular)
                    post("/user-auth/login") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        )
                        if (deviceAuth !is HostAuthValidationResult.Allowed) {
                            call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat Client belum terautentikasi.")
                            return@post
                        }
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload login pengguna tidak valid.")

                        when (
                            val outcome = userAuthManager.loginUser(
                                username = bodyJson.optString("username", ""),
                                pin = bodyJson.optString("pin", ""),
                                deviceId = deviceAuth.clientId,
                                authChannel = UserAuthAccountManager.AUTH_CHANNEL_CLIENT_HTTPS,
                                clientIp = call.request.origin.remoteHost,
                            )
                        ) {
                            is UserLoginOutcome.Success -> {
                                call.respondText(
                                    text = buildUserSessionResponseJson(outcome).toString(),
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.OK,
                                )
                            }
                            is UserLoginOutcome.Failed -> {
                                call.respondJsonError(
                                    status = HttpStatusCode.fromValue(outcome.httpStatusCode),
                                    code = outcome.errorCode,
                                    message = outcome.message,
                                )
                            }
                        }
                    }

                    post("/user-auth/logout") {
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        userAuthManager.logoutByToken(userToken)
                        call.respondText(
                            text = JSONObject().apply {
                                put("status", "LOGGED_OUT")
                                put("message", "Sesi pengguna diakhiri. Koneksi pairing perangkat Client tetap aktif.")
                            }.toString(),
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.OK,
                        )
                    }

                    get("/user-auth/me") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@get call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        when (val valid = userAuthManager.validateSessionToken(userToken, expectedDeviceId = deviceAuth.clientId, touchActivity = true)) {
                            is UserSessionValidationOutcome.Valid -> {
                                call.respondText(
                                    text = buildUserSessionResponseJson(valid, rawToken = userToken.orEmpty()).toString(),
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.OK,
                                )
                            }
                            is UserSessionValidationOutcome.Invalid -> {
                                call.respondJsonError(
                                    status = HttpStatusCode.fromValue(valid.httpStatusCode),
                                    code = valid.errorCode,
                                    message = valid.message,
                                )
                            }
                        }
                    }

                    post("/user-auth/change-pin") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload ganti PIN tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            userAuthManager.changeOwnPin(
                                sessionToken = userToken.orEmpty(),
                                currentPin = bodyJson.optString("currentPin", ""),
                                newPin = bodyJson.optString("newPin", ""),
                                expectedDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("message", "PIN akun Anda berhasil diperbarui.").toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/user-auth/change-password") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload ganti password tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            userAuthManager.changeOwnPassword(
                                sessionToken = userToken.orEmpty(),
                                currentPassword = bodyJson.optString("currentPassword", ""),
                                newPassword = bodyJson.optString("newPassword", ""),
                                expectedDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("message", "Password akun Anda berhasil diperbarui.").toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/user-auth/change-username") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload ganti username tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            val updated = userAuthManager.changeOwnUsername(
                                sessionToken = userToken.orEmpty(),
                                currentPassword = bodyJson.optString("currentPassword", ""),
                                newUsername = bodyJson.optString("newUsername", ""),
                                expectedDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().apply {
                                    put("message", "Username akun Anda berhasil diperbarui menjadi '@${updated.user.username}'.")
                                    put("username", updated.user.username)
                                }.toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    get("/user-auth/kader-roles") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@get call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        runAuthorizedBlock(call) {
                            val roles = userAuthManager.getAllowedKaderRoleOptionsForDevice(deviceAuth.clientId)
                            val arr = JSONArray().apply {
                                roles.forEach { item ->
                                    put(
                                        JSONObject().apply {
                                            put("moduleKey", item.moduleKey)
                                            put("title", item.title)
                                            put("subtitle", item.subtitle)
                                            put("roleCode", item.roleCode)
                                            put("roleDisplayName", item.roleDisplayName)
                                        },
                                    )
                                }
                            }
                            call.respondText(
                                text = JSONObject().put("roles", arr).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/user-auth/kader-session") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pemilihan peran tidak valid.")
                        when (
                            val outcome = userAuthManager.createKaderDeviceRoleSession(
                                deviceId = deviceAuth.clientId,
                                moduleKey = bodyJson.optString("moduleKey", ""),
                                clientIp = call.request.origin.remoteHost,
                            )
                        ) {
                            is UserLoginOutcome.Success -> {
                                call.respondText(
                                    text = buildUserSessionResponseJson(outcome).toString(),
                                    contentType = ContentType.Application.Json,
                                    status = HttpStatusCode.OK,
                                )
                            }
                            is UserLoginOutcome.Failed -> {
                                call.respondJsonError(
                                    status = HttpStatusCode.fromValue(outcome.httpStatusCode),
                                    code = outcome.errorCode,
                                    message = outcome.message,
                                )
                            }
                        }
                    }

                    get("/users") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@get call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            userAuthManager.requireValidActorWithPermission(userToken, PosMawarPermission.USERS_VIEW, deviceAuth.clientId)
                            val users = userAuthManager.getUsersWithDetails()
                            val arr = JSONArray().apply {
                                users.forEach { put(buildUserSummaryJson(it)) }
                            }
                            call.respondText(
                                text = JSONObject().put("users", arr).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/users") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload buat akun tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            val created = userAuthManager.createUser(
                                actorSessionToken = userToken.orEmpty(),
                                username = bodyJson.optString("username", ""),
                                fullName = bodyJson.optString("fullName", ""),
                                nickname = bodyJson.optString("nickname").takeIf { it.isNotBlank() && it != "null" },
                                phoneNumber = bodyJson.optString("phoneNumber").takeIf { it.isNotBlank() && it != "null" },
                                roleCode = bodyJson.optString("roleCode", ""),
                                initialPin = bodyJson.optString("initialPin", ""),
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("user", buildUserSummaryJson(created)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.Created,
                            )
                        }
                    }

                    post("/users/update") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload ubah akun tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            val updated = userAuthManager.updateUserIdentityAndRole(
                                actorSessionToken = userToken.orEmpty(),
                                targetUserId = bodyJson.optString("userId", ""),
                                fullName = bodyJson.optString("fullName", ""),
                                nickname = bodyJson.optString("nickname").takeIf { it.isNotBlank() && it != "null" },
                                phoneNumber = bodyJson.optString("phoneNumber").takeIf { it.isNotBlank() && it != "null" },
                                newRoleCode = bodyJson.optString("roleCode", ""),
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("user", buildUserSummaryJson(updated)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/users/status") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload status akun tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            val updated = userAuthManager.setUserActiveStatus(
                                actorSessionToken = userToken.orEmpty(),
                                targetUserId = bodyJson.optString("userId", ""),
                                isActive = bodyJson.optBoolean("isActive", true),
                                reason = bodyJson.optString("reason", ""),
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("user", buildUserSummaryJson(updated)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/users/reset-pin") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload reset PIN tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            val updated = userAuthManager.resetUserPinByAuthorizedActor(
                                actorSessionToken = userToken.orEmpty(),
                                targetUserId = bodyJson.optString("userId", ""),
                                newPin = bodyJson.optString("newPin", ""),
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().apply {
                                    put("message", "PIN akun ${updated.user.fullName} berhasil direset.")
                                    put("user", buildUserSummaryJson(updated))
                                }.toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/users/permissions") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload hak akses tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            val updated = userAuthManager.setUserPermissionOverride(
                                actorSessionToken = userToken.orEmpty(),
                                targetUserId = bodyJson.optString("userId", ""),
                                permissionCode = bodyJson.optString("permissionCode", ""),
                                effect = bodyJson.optString("effect").takeIf { it.isNotBlank() && it != "null" },
                                reason = bodyJson.optString("reason").takeIf { it.isNotBlank() && it != "null" },
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("user", buildUserSummaryJson(updated)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    get("/roles") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@get call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            // Wajib memiliki peran berwenang melihat peran atau pengguna (default-deny)
                            val valid = when (val res = userAuthManager.validateSessionToken(userToken, deviceAuth.clientId, touchActivity = true)) {
                                is UserSessionValidationOutcome.Valid -> res
                                is UserSessionValidationOutcome.Invalid -> {
                                    userAuthManager.logUnauthorizedAccessAttempt(null, deviceAuth.clientId, "roles.view", res.message)
                                    throw AuthorizationException(res.errorCode, res.message)
                                }
                            }
                            if (!valid.permissions.hasPermission(PosMawarPermission.ROLES_MANAGE) &&
                                !valid.permissions.hasPermission(PosMawarPermission.USERS_VIEW)
                            ) {
                                userAuthManager.logUnauthorizedAccessAttempt(valid.user.userId, deviceAuth.clientId, "roles.view", "Tidak memiliki izin melihat daftar peran.")
                                throw AuthorizationException("PERMISSION_DENIED", "Akun Anda tidak memiliki izin melihat daftar peran.")
                            }
                            val roles = userAuthManager.getRolesWithPermissions()
                            val arr = JSONArray().apply {
                                roles.forEach { item ->
                                    put(
                                        JSONObject().apply {
                                            put("roleCode", item.role.roleCode)
                                            put("displayName", item.role.displayName)
                                            put("description", item.role.description)
                                            put("isSystemRole", item.role.isSystemRole)
                                            put("hierarchyLevel", item.role.hierarchyLevel)
                                            put("assignedUserCount", item.assignedUserCount)
                                            put("permissionCodes", JSONArray(item.permissionCodes.sorted()))
                                        },
                                    )
                                }
                            }
                            call.respondText(
                                text = JSONObject().put("roles", arr).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/roles") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload buat peran tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        val permsArr = bodyJson.optJSONArray("permissionCodes") ?: JSONArray()
                        val perms = buildSet { for (i in 0 until permsArr.length()) add(permsArr.getString(i)) }
                        runAuthorizedBlock(call) {
                            val created = userAuthManager.createCustomRole(
                                actorSessionToken = userToken.orEmpty(),
                                roleCodeRaw = bodyJson.optString("roleCode", ""),
                                displayName = bodyJson.optString("displayName", ""),
                                description = bodyJson.optString("description", ""),
                                permissionCodes = perms,
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("roleCode", created.role.roleCode).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.Created,
                            )
                        }
                    }

                    post("/roles/permissions") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload ubah hak peran tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        val permsArr = bodyJson.optJSONArray("permissionCodes") ?: JSONArray()
                        val perms = buildSet { for (i in 0 until permsArr.length()) add(permsArr.getString(i)) }
                        runAuthorizedBlock(call) {
                            val updated = userAuthManager.updateRolePermissions(
                                actorSessionToken = userToken.orEmpty(),
                                roleCode = bodyJson.optString("roleCode", ""),
                                permissionCodes = perms,
                                newDisplayName = bodyJson.optString("displayName").takeIf { it.isNotBlank() && it != "null" },
                                newDescription = bodyJson.optString("description").takeIf { it.isNotBlank() && it != "null" },
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("roleCode", updated.role.roleCode).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/roles/delete") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload hapus peran tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            userAuthManager.deleteCustomRole(
                                actorSessionToken = userToken.orEmpty(),
                                roleCode = bodyJson.optString("roleCode", ""),
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("status", "DELETED").toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    get("/audit/users") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@get call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
                        runAuthorizedBlock(call) {
                            userAuthManager.requireValidActorWithPermission(userToken, PosMawarPermission.AUDIT_VIEW, deviceAuth.clientId)
                            val logs = databaseController.hostDatabase.syncSecurityDao().getUserSecurityAuditLogs(limit = 150)
                            val arr = JSONArray().apply {
                                logs.forEach { l ->
                                    put(
                                        JSONObject().apply {
                                            put("auditId", l.auditId)
                                            put("tableName", l.tableName)
                                            put("recordId", l.recordId)
                                            put("action", l.action)
                                            put("actorUserId", l.actorUserId ?: JSONObject.NULL)
                                            put("actorDeviceId", l.actorDeviceId ?: JSONObject.NULL)
                                            put("summary", l.summary)
                                            put("createdAt", l.createdAt)
                                        },
                                    )
                                }
                            }
                            call.respondText(
                                text = JSONObject().put("logs", arr).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    // 6. Endpoint Manajemen Sesi Posyandu Tahap 7A (wajib device aktif + sesi pengguna + izin granular sessions.*)
                    get("/sessions") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@get call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        val qp = call.request.queryParameters
                        val historyOnly = qp["historyOnly"]?.toBooleanStrictOrNull() == true
                        val filter = SessionFilterQuery(
                            search = qp["search"].orEmpty(),
                            statusFilter = qp["status"],
                            periodFilter = SessionPeriodFilter.fromRaw(qp["period"]),
                            assignedToMeOnly = qp["assignedToMe"]?.toBooleanStrictOrNull() == true,
                        )
                        runAuthorizedBlock(call) {
                            val list = if (historyOnly) {
                                sessionManager.listHistorySessions(
                                    actorSessionToken = userToken,
                                    filter = filter,
                                    actorDeviceId = deviceAuth.clientId,
                                )
                            } else {
                                sessionManager.listSessions(
                                    actorSessionToken = userToken,
                                    filter = filter,
                                    actorDeviceId = deviceAuth.clientId,
                                )
                            }
                            val arr = JSONArray().apply {
                                list.forEach { put(buildSessionDetailJson(it)) }
                            }
                            call.respondText(
                                text = JSONObject().put("sessions", arr).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    get("/sessions/active") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@get call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        runAuthorizedBlock(call) {
                            val active = sessionManager.getActiveOpenSession(
                                actorSessionToken = userToken,
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().apply {
                                    put("hasActiveSession", active != null)
                                    put("session", if (active != null) buildSessionDetailJson(active) else JSONObject.NULL)
                                }.toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    get("/sessions/assignable-cadres") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@get call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        runAuthorizedBlock(call) {
                            val users = sessionManager.getAssignableUsers(
                                actorSessionToken = userToken,
                                actorDeviceId = deviceAuth.clientId,
                            )
                            val arr = JSONArray().apply {
                                users.forEach { u ->
                                    put(
                                        JSONObject().apply {
                                            put("userId", u.userId)
                                            put("username", u.username)
                                            put("fullName", u.fullName)
                                            put("roleCode", u.roleCode)
                                            put("roleDisplayName", u.roleDisplayName)
                                        },
                                    )
                                }
                            }
                            call.respondText(
                                text = JSONObject().put("cadres", arr).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    get("/sessions/{sessionId}") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@get call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        val sessionId = call.parameters["sessionId"].orEmpty()
                        runAuthorizedBlock(call) {
                            val detail = sessionManager.getSessionDetail(
                                actorSessionToken = userToken,
                                sessionId = sessionId,
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("session", buildSessionDetailJson(detail)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    get("/sessions/{sessionId}/audit") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@get call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        val sessionId = call.parameters["sessionId"].orEmpty()
                        runAuthorizedBlock(call) {
                            val logs = sessionManager.getSessionAuditLogs(
                                actorSessionToken = userToken,
                                sessionId = sessionId,
                                actorDeviceId = deviceAuth.clientId,
                            )
                            val arr = JSONArray().apply {
                                logs.forEach { l ->
                                    put(
                                        JSONObject().apply {
                                            put("auditId", l.auditId)
                                            put("tableName", l.tableName)
                                            put("recordId", l.recordId)
                                            put("action", l.action)
                                            put("actorUserId", l.actorUserId ?: JSONObject.NULL)
                                            put("actorDeviceId", l.actorDeviceId ?: JSONObject.NULL)
                                            put("summary", l.summary)
                                            put("createdAt", l.createdAt)
                                        },
                                    )
                                }
                            }
                            call.respondText(
                                text = JSONObject().put("logs", arr).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/sessions") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pembuatan sesi tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        val execArr = bodyJson.optJSONArray("executorUserIds")
                        val execIds = if (execArr != null) {
                            buildList<String> {
                                for (i in 0 until execArr.length()) {
                                    execArr.optString(i).takeIf { it.isNotBlank() && it != "null" }?.let(::add)
                                }
                            }
                        } else {
                            emptyList()
                        }
                        runAuthorizedBlock(call) {
                            val created = sessionManager.createSession(
                                actorSessionToken = userToken,
                                request = CreateSessionRequest(
                                    title = bodyJson.optString("title", ""),
                                    sessionCode = bodyJson.optString("sessionCode").takeIf { it.isNotBlank() && it != "null" },
                                    sessionDate = bodyJson.optString("sessionDate", ""),
                                    plannedStartTime = bodyJson.optString("plannedStartTime").takeIf { it.isNotBlank() && it != "null" },
                                    plannedEndTime = bodyJson.optString("plannedEndTime").takeIf { it.isNotBlank() && it != "null" },
                                    locationName = bodyJson.optString("locationName", PosyanduSessionManager.DEFAULT_LOCATION_NAME)
                                        .ifBlank { PosyanduSessionManager.DEFAULT_LOCATION_NAME },
                                    notes = bodyJson.optString("notes").takeIf { it.isNotBlank() && it != "null" },
                                    targetCategoryScope = bodyJson.optString("targetCategoryScope", DatabaseConstants.SessionCategoryScope.SEMUA),
                                    personInChargeUserId = bodyJson.optString("personInChargeUserId").takeIf { it.isNotBlank() && it != "null" },
                                    executorUserIds = execIds,
                                ),
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("session", buildSessionDetailJson(created)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.Created,
                            )
                        }
                    }

                    put("/sessions/{sessionId}") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@put call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@put call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pembaruan sesi tidak valid.")
                        val sessionId = call.parameters["sessionId"].orEmpty()
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        val hasPicField = bodyJson.has("personInChargeUserId")
                        val picId = if (hasPicField && !bodyJson.isNull("personInChargeUserId")) {
                            bodyJson.optString("personInChargeUserId").takeIf { it.isNotBlank() && it != "null" }
                        } else {
                            null
                        }
                        val execIds = if (bodyJson.has("executorUserIds") && !bodyJson.isNull("executorUserIds")) {
                            val execArr = bodyJson.optJSONArray("executorUserIds") ?: JSONArray()
                            buildList<String> {
                                for (i in 0 until execArr.length()) {
                                    execArr.optString(i).takeIf { it.isNotBlank() && it != "null" }?.let(::add)
                                }
                            }
                        } else {
                            null
                        }
                        runAuthorizedBlock(call) {
                            val updated = sessionManager.updateSession(
                                actorSessionToken = userToken,
                                sessionId = sessionId,
                                request = UpdateSessionRequest(
                                    title = bodyJson.optString("title", ""),
                                    sessionDate = bodyJson.optString("sessionDate", ""),
                                    plannedStartTime = bodyJson.optString("plannedStartTime").takeIf { it.isNotBlank() && it != "null" },
                                    plannedEndTime = bodyJson.optString("plannedEndTime").takeIf { it.isNotBlank() && it != "null" },
                                    locationName = bodyJson.optString("locationName", PosyanduSessionManager.DEFAULT_LOCATION_NAME)
                                        .ifBlank { PosyanduSessionManager.DEFAULT_LOCATION_NAME },
                                    notes = bodyJson.optString("notes").takeIf { it.isNotBlank() && it != "null" },
                                    targetCategoryScope = bodyJson.optString("targetCategoryScope", DatabaseConstants.SessionCategoryScope.SEMUA),
                                    personInChargeUserId = picId,
                                    updatePersonInCharge = hasPicField,
                                    executorUserIds = execIds,
                                ),
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("session", buildSessionDetailJson(updated)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/sessions/{sessionId}/open") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val sessionId = call.parameters["sessionId"].orEmpty()
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        runAuthorizedBlock(call) {
                            val opened = sessionManager.openSession(
                                actorSessionToken = userToken,
                                sessionId = sessionId,
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("session", buildSessionDetailJson(opened)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/sessions/{sessionId}/close") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val sessionId = call.parameters["sessionId"].orEmpty()
                        val rawBody = runCatching { call.receiveText() }.getOrDefault("{}")
                        val bodyJson = if (rawBody.isBlank()) JSONObject() else runCatching { JSONObject(rawBody) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload penutupan sesi tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        runAuthorizedBlock(call) {
                            val closed = sessionManager.closeSession(
                                actorSessionToken = userToken,
                                sessionId = sessionId,
                                closingNote = bodyJson.optString("closingNote").takeIf { it.isNotBlank() && it != "null" },
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("session", buildSessionDetailJson(closed)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/sessions/{sessionId}/cancel") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val sessionId = call.parameters["sessionId"].orEmpty()
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pembatalan sesi tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        runAuthorizedBlock(call) {
                            val cancelled = sessionManager.cancelSession(
                                actorSessionToken = userToken,
                                sessionId = sessionId,
                                cancellationReason = bodyJson.optString("cancellationReason", ""),
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("session", buildSessionDetailJson(cancelled)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    post("/sessions/{sessionId}/cadres") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@post call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val sessionId = call.parameters["sessionId"].orEmpty()
                        val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                            ?: return@post call.respondJsonError(HttpStatusCode.BadRequest, "INVALID_JSON", "Payload penugasan kader tidak valid.")
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        runAuthorizedBlock(call) {
                            val updated = sessionManager.assignCadre(
                                actorSessionToken = userToken,
                                sessionId = sessionId,
                                targetUserId = bodyJson.optString("userId", ""),
                                assignmentRole = bodyJson.optString("assignmentRole", DatabaseConstants.SessionCadreRole.KADER_PELAKSANA),
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("session", buildSessionDetailJson(updated)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    delete("/sessions/{sessionId}/cadres/{userId}") {
                        val deviceAuth = authValidator.validate(
                            call.request.headers["Authorization"],
                            call.request.origin.remoteHost,
                        ) as? HostAuthValidationResult.Allowed
                            ?: return@delete call.respondJsonError(HttpStatusCode.Unauthorized, "MISSING_DEVICE_AUTH", "Perangkat belum terautentikasi.")
                        val sessionId = call.parameters["sessionId"].orEmpty()
                        val targetUserId = call.parameters["userId"].orEmpty()
                        val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                        runAuthorizedBlock(call) {
                            val updated = sessionManager.removeCadre(
                                actorSessionToken = userToken,
                                sessionId = sessionId,
                                targetUserId = targetUserId,
                                actorDeviceId = deviceAuth.clientId,
                            )
                            call.respondText(
                                text = JSONObject().put("session", buildSessionDetailJson(updated)).toString(),
                                contentType = ContentType.Application.Json,
                                status = HttpStatusCode.OK,
                            )
                        }
                    }

                    // 6B. Endpoint Kunjungan, Antrean Stasiun & Klaim/Lease Tahap 7B-1
                    VisitQueueHostRoutes.install(
                        route = this,
                        authValidator = authValidator,
                        visitQueueManager = visitQueueManager,
                        runAuthorizedBlock = { callRef, block -> runAuthorizedBlock(callRef) { block() } },
                        respondError = { callRef, status, code, message -> callRef.respondJsonError(status, code, message) },
                    )

                    // 6C. Endpoint Pengukuran Dasar Peserta Posyandu Tahap 7B-2
                    MeasurementHostRoutes.install(
                        route = this,
                        authValidator = authValidator,
                        measurementManager = measurementManager,
                        runAuthorizedBlock = { callRef, block -> runAuthorizedBlock(callRef) { block() } },
                        respondError = { callRef, status, code, message -> callRef.respondJsonError(status, code, message) },
                    )

                    // 6D. Endpoint Pemeriksaan Kesehatan Peserta Posyandu Tahap 7B-3
                    ExaminationHostRoutes.install(
                        route = this,
                        authValidator = authValidator,
                        examinationManager = examinationManager,
                        runAuthorizedBlock = { callRef, block -> runAuthorizedBlock(callRef) { block() } },
                        respondError = { callRef, status, code, message -> callRef.respondJsonError(status, code, message) },
                    )

                    // 6E. Endpoint Meja Layanan Posyandu Tahap 7B-4
                    ServiceHostRoutes.install(
                        route = this,
                        authValidator = authValidator,
                        serviceManager = serviceManager,
                        runAuthorizedBlock = { callRef, block -> runAuthorizedBlock(callRef) { block() } },
                        respondError = { callRef, status, code, message -> callRef.respondJsonError(status, code, message) },
                    )

                    // 6F. Endpoint Tindak Lanjut & Rujukan Peserta Posyandu Tahap 7B-5
                    FollowUpHostRoutes.install(
                        route = this,
                        authValidator = authValidator,
                        followUpManager = followUpManager,
                        runAuthorizedBlock = { callRef, block -> runAuthorizedBlock(callRef) { block() } },
                        respondError = { callRef, status, code, message -> callRef.respondJsonError(status, code, message) },
                    )

                    // 6G. Endpoint Penyelesaian Kunjungan, Ringkasan, Rekap Operasional & Penutupan Sesi Tahap 7B-6
                    OperationalHostRoutes.install(
                        route = this,
                        authValidator = authValidator,
                        operationalManager = operationalManager,
                        runAuthorizedBlock = { callRef, block -> runAuthorizedBlock(callRef) { block() } },
                        respondError = { callRef, status, code, message -> callRef.respondJsonError(status, code, message) },
                    )

                    // 6H. Endpoint Keluarga & Peserta agar pendaftaran dari perangkat Kader tersimpan otoritatif di Host
                    ParticipantHostRoutes.install(
                        route = this,
                        authValidator = authValidator,
                        databaseController = databaseController,
                        userAuthManager = userAuthManager,
                        runAuthorizedBlock = { callRef, block -> runAuthorizedBlock(callRef) { block() } },
                        respondError = { callRef, status, code, message -> callRef.respondJsonError(status, code, message) },
                    )

                    // 7. Endpoint administratif pairing Host (diblokir untuk seluruh perangkat Client oleh LocalHostAuthGuard)
                    get("/admin/ping") {
                        call.respondText(
                            text = JSONObject().put("status", "OK").toString(),
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.OK,
                        )
                    }
                    post("/admin/pairing/approve") {
                        call.respondText(
                            text = JSONObject().put("error", "FORBIDDEN_HOST_ADMIN_ONLY").toString(),
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.Forbidden,
                        )
                    }
                }
            }
        }
    }

    private fun startNetworkObservation() {
        networkObserverJob?.cancel()
        networkObserverJob = managerScope.launch {
            networkStateProvider.networkState.collect { nextNetwork ->
                val current = _status.value
                _status.value = current.copy(
                    networkState = nextNetwork,
                    displayIpAddress = if (current.isRunning) {
                        resolveEffectiveDisplayIp(
                            network = nextNetwork,
                            fallback = current.displayIpAddress ?: current.bindHost,
                        )
                    } else {
                        resolveEffectiveDisplayIp(network = nextNetwork, fallback = null)
                    },
                )

                if (
                    bindHostOverride == null &&
                    current.state == HostServerState.RUNNING &&
                    nextNetwork.localIpAddress == null &&
                    !nextNetwork.hasLocalNetwork
                ) {
                    serverMutex.withLock {
                        if (activeEngine != null && _status.value.state == HostServerState.RUNNING) {
                            stopInternal(
                                explicitUserAction = false,
                                errorCode = HostServerErrorCode.NETWORK_UNAVAILABLE,
                                errorMessage = "Koneksi Wi-Fi/Hotspot terputus. Server Host dihentikan.",
                            )
                        }
                    }
                } else if (
                    bindHostOverride == null &&
                    current.state == HostServerState.RUNNING &&
                    nextNetwork.localIpAddress != null &&
                    current.bindHost != null &&
                    current.bindHost != "0.0.0.0" &&
                    nextNetwork.localIpAddress != current.bindHost
                ) {
                    serverMutex.withLock {
                        if (activeEngine != null &&
                            _status.value.state == HostServerState.RUNNING &&
                            !identityStore.wasStoppedExplicitlyByUser()
                        ) {
                            val targetPort = _status.value.port
                            stopInternal(
                                explicitUserAction = false,
                                errorCode = null,
                                errorMessage = null,
                            )
                            startInternal(targetPort)
                        }
                    }
                }
            }
        }
    }

    private fun checkPortAvailability(host: String, port: Int): Throwable? {
        return runCatching {
            ServerSocket().use { socket ->
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(InetAddress.getByName(host), port), 1)
            }
            null
        }.getOrElse { it }
    }

    private fun hasBindExceptionCause(throwable: Throwable?): Boolean {
        var cursor = throwable
        while (cursor != null) {
            if (cursor is BindException) return true
            if (cursor.message?.contains("Address already in use", ignoreCase = true) == true) {
                return true
            }
            cursor = cursor.cause
        }
        return false
    }

    private fun buildUserSessionResponseJson(outcome: UserLoginOutcome.Success): JSONObject {
        return JSONObject().apply {
            put("sessionToken", outcome.sessionToken)
            put("sessionId", outcome.session.sessionId)
            put("userId", outcome.user.userId)
            put("username", outcome.user.username)
            put("fullName", outcome.user.fullName)
            put("nickname", outcome.user.nickname ?: JSONObject.NULL)
            put("phoneNumber", outcome.user.phoneNumber ?: JSONObject.NULL)
            put("roleCode", outcome.permissions.roleCode)
            put("roleDisplayName", outcome.permissions.roleDisplayName)
            put("hierarchyLevel", outcome.permissions.hierarchyLevel)
            put("effectivePermissions", JSONArray(outcome.permissions.effectivePermissions.sorted()))
            put("boundDeviceId", outcome.session.deviceId)
            put("authChannel", outcome.session.authChannel)
            put("issuedAtEpochMs", outcome.session.issuedAt)
            put("lastActivityAtEpochMs", outcome.session.lastActivityAt)
            put("idleTimeoutMs", outcome.session.idleTimeoutMs)
            put("expiresAtEpochMs", outcome.session.expiresAt)
            put("mustChangePassword", outcome.mustChangePassword)
        }
    }

    private fun buildUserSessionResponseJson(
        valid: UserSessionValidationOutcome.Valid,
        rawToken: String,
    ): JSONObject {
        return JSONObject().apply {
            put("sessionToken", rawToken)
            put("sessionId", valid.session.sessionId)
            put("userId", valid.user.userId)
            put("username", valid.user.username)
            put("fullName", valid.user.fullName)
            put("nickname", valid.user.nickname ?: JSONObject.NULL)
            put("phoneNumber", valid.user.phoneNumber ?: JSONObject.NULL)
            put("roleCode", valid.permissions.roleCode)
            put("roleDisplayName", valid.permissions.roleDisplayName)
            put("hierarchyLevel", valid.permissions.hierarchyLevel)
            put("effectivePermissions", JSONArray(valid.permissions.effectivePermissions.sorted()))
            put("boundDeviceId", valid.session.deviceId)
            put("authChannel", valid.session.authChannel)
            put("issuedAtEpochMs", valid.session.issuedAt)
            put("lastActivityAtEpochMs", valid.session.lastActivityAt)
            put("idleTimeoutMs", valid.session.idleTimeoutMs)
            put("expiresAtEpochMs", valid.session.expiresAt)
            put("mustChangePassword", valid.mustChangePassword)
        }
    }

    private fun buildUserSummaryJson(summary: UserAccountSummary): JSONObject {
        val u = summary.user
        return JSONObject().apply {
            put("userId", u.userId)
            put("username", u.username)
            put("fullName", u.fullName)
            put("nickname", u.nickname ?: JSONObject.NULL)
            put("phoneNumber", u.phoneNumber ?: JSONObject.NULL)
            put("roleCode", u.roleCode)
            put("roleDisplayName", summary.roleDisplayName)
            put("hierarchyLevel", summary.hierarchyLevel)
            put("isActive", u.isActive)
            put("effectivePermissions", JSONArray(summary.effectivePermissions.sorted()))
            put("activeSessionCount", summary.activeSessionCount)
            put("lastActiveAt", u.lastActiveAt ?: JSONObject.NULL)
        }
    }

    private suspend fun io.ktor.server.application.ApplicationCall.respondJsonError(
        status: HttpStatusCode,
        code: String,
        message: String,
    ) {
        respondText(
            text = JSONObject().apply {
                put("error", code)
                put("message", message)
                put("apiVersion", HostServerConstants.API_VERSION)
            }.toString(),
            contentType = ContentType.Application.Json,
            status = status,
        )
    }

    private fun buildSessionDetailJson(summary: SessionDetailSummary): JSONObject {
        val s = summary.session
        val cadresArr = JSONArray().apply {
            summary.assignedCadres.forEach { c ->
                put(
                    JSONObject().apply {
                        put("sessionCadreId", c.sessionCadreId)
                        put("sessionId", c.sessionId)
                        put("userId", c.userId)
                        put("username", c.username)
                        put("fullName", c.fullName)
                        put("roleCode", c.roleCode)
                        put("roleDisplayName", c.roleDisplayName)
                        put("assignmentRole", c.assignmentRole)
                        put("assignedByUserId", c.assignedByUserId ?: JSONObject.NULL)
                        put("assignedAt", c.assignedAt)
                    },
                )
            }
        }
        val closingSummaryObj = summary.closingSummary?.let { cs ->
            JSONObject(cs.toJsonString())
        } ?: JSONObject.NULL

        return JSONObject().apply {
            put("sessionId", s.sessionId)
            put("sessionCode", s.sessionCode)
            put("sessionDate", s.sessionDate)
            put("title", s.title)
            put("locationName", s.locationName)
            put("status", summary.canonicalStatus)
            put("rawStatus", s.status)
            put("targetCategoryScope", s.targetCategoryScope)
            put("targetCategoryScopeLabel", summary.targetCategoryScopeLabel)
            put("plannedStartTime", s.plannedStartTime ?: JSONObject.NULL)
            put("plannedEndTime", s.plannedEndTime ?: JSONObject.NULL)
            put("notes", s.notes ?: JSONObject.NULL)
            put("personInChargeUserId", s.personInChargeUserId ?: JSONObject.NULL)
            put("personInChargeName", summary.personInChargeName ?: JSONObject.NULL)
            put("openedByUserId", s.openedByUserId ?: JSONObject.NULL)
            put("openedByName", summary.openedByName ?: JSONObject.NULL)
            put("openedAt", s.openedAt ?: JSONObject.NULL)
            put("closedAt", s.closedAt ?: JSONObject.NULL)
            put("closedByUserId", s.closedByUserId ?: JSONObject.NULL)
            put("closedByName", summary.closedByName ?: JSONObject.NULL)
            put("closingNote", s.closingNote ?: JSONObject.NULL)
            put("closingSummary", closingSummaryObj)
            put("cancelledAt", s.cancelledAt ?: JSONObject.NULL)
            put("cancelledByUserId", s.cancelledByUserId ?: JSONObject.NULL)
            put("cancelledByName", summary.cancelledByName ?: JSONObject.NULL)
            put("cancellationReason", s.cancellationReason ?: JSONObject.NULL)
            put("createdAt", s.createdAt)
            put("updatedAt", s.updatedAt)
            put("version", s.version)
            put("totalVisitsCount", summary.totalVisitsCount)
            put("unfinishedVisitsCount", summary.unfinishedVisitsCount)
            put("isActorAssigned", summary.isActorAssigned)
            put("actorAssignmentRole", summary.actorAssignmentRole ?: JSONObject.NULL)
            put("assignedCadres", cadresArr)
        }
    }

    private suspend inline fun runAuthorizedBlock(
        call: io.ktor.server.application.ApplicationCall,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (ex: AuthorizationException) {
            val status = when (ex.code) {
                "MISSING_USER_SESSION", "INVALID_USER_SESSION", "USER_SESSION_REVOKED",
                "USER_SESSION_EXPIRED", "USER_SESSION_IDLE_LOCKED", "INVALID_CURRENT_PIN",
                "INVALID_CURRENT_PASSWORD" -> HttpStatusCode.Unauthorized
                else -> HttpStatusCode.Forbidden
            }
            call.respondJsonError(status, ex.code, ex.message)
        } catch (ex: EntityNotFoundException) {
            call.respondJsonError(HttpStatusCode.NotFound, "NOT_FOUND", ex.message ?: "Data tidak ditemukan.")
        } catch (ex: SessionConflictException) {
            call.respondJsonError(HttpStatusCode.Conflict, ex.code, ex.message)
        } catch (ex: VisitConflictException) {
            call.respondJsonError(HttpStatusCode.Conflict, ex.code, ex.message)
        } catch (ex: DuplicateVisitException) {
            call.respondJsonError(HttpStatusCode.Conflict, "DUPLICATE_ACTIVE_VISIT", ex.message ?: "Kunjungan aktif sudah terdaftar.")
        } catch (ex: MeasurementValidationException) {
            val status = if (ex.code == "MEASUREMENT_EXTREME_CONFIRMATION_REQUIRED") {
                HttpStatusCode.Conflict
            } else {
                HttpStatusCode.BadRequest
            }
            val fieldErrJson = JSONObject().apply {
                ex.fieldErrors.forEach { (k, v) -> put(k, v) }
            }
            val warnArr = JSONArray().apply {
                ex.technicalWarnings.forEach { w ->
                    put(
                        JSONObject().apply {
                            put("fieldKey", w.fieldKey)
                            put("message", w.message)
                        },
                    )
                }
            }
            val payload = JSONObject().apply {
                put("error", ex.code)
                put("message", ex.message)
                put("requiresExtremeConfirmation", ex.code == "MEASUREMENT_EXTREME_CONFIRMATION_REQUIRED")
                put("fieldErrors", fieldErrJson)
                put("technicalWarnings", warnArr)
                put("apiVersion", HostServerConstants.API_VERSION)
            }.toString()
            call.respondText(
                text = payload,
                contentType = ContentType.Application.Json,
                status = status,
            )
        } catch (ex: ExaminationValidationException) {
            val fieldErrJson = JSONObject().apply {
                ex.fieldErrors.forEach { (k, v) -> put(k, v) }
            }
            val payload = JSONObject().apply {
                put("error", ex.code)
                put("message", ex.message)
                put("fieldErrors", fieldErrJson)
                put("apiVersion", HostServerConstants.API_VERSION)
            }.toString()
            call.respondText(
                text = payload,
                contentType = ContentType.Application.Json,
                status = HttpStatusCode.BadRequest,
            )
        } catch (ex: ServiceValidationException) {
            val fieldErrJson = JSONObject().apply {
                ex.fieldErrors.forEach { (k, v) -> put(k, v) }
            }
            val payload = JSONObject().apply {
                put("error", ex.code)
                put("message", ex.message)
                put("fieldErrors", fieldErrJson)
                put("apiVersion", HostServerConstants.API_VERSION)
            }.toString()
            call.respondText(
                text = payload,
                contentType = ContentType.Application.Json,
                status = HttpStatusCode.BadRequest,
            )
        } catch (ex: FollowUpValidationException) {
            val fieldErrJson = JSONObject().apply {
                ex.fieldErrors.forEach { (k, v) -> put(k, v) }
            }
            val payload = JSONObject().apply {
                put("error", ex.code)
                put("message", ex.message)
                put("fieldErrors", fieldErrJson)
                put("apiVersion", HostServerConstants.API_VERSION)
            }.toString()
            call.respondText(
                text = payload,
                contentType = ContentType.Application.Json,
                status = HttpStatusCode.BadRequest,
            )
        } catch (ex: IllegalArgumentException) {
            call.respondJsonError(HttpStatusCode.BadRequest, "VALIDATION_ERROR", ex.message ?: "Input tidak valid.")
        } catch (ex: IllegalStateException) {
            call.respondJsonError(HttpStatusCode.Conflict, "INVALID_STATE", ex.message ?: "Operasi tidak valid.")
        }
    }

    private fun formatIsoUtc(epochMs: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return formatter.format(Date(epochMs))
    }

    companion object {
        private const val SERVER_BIND_TIMEOUT_MS = 6000L

        @Volatile
        private var instance: LocalHostServerManager? = null

        fun getInstance(context: Context): LocalHostServerManager {
            val appCtx = context.applicationContext
            com.example.core.pairing.PinnedHttpsClientFactory.configureLocalNetworkContext(appCtx)
            return instance ?: synchronized(this) {
                instance ?: LocalHostServerManager(
                    databaseController = PosMawarDatabaseManager.getInstance(appCtx),
                    identityStore = HostIdentityStore(appCtx),
                    networkStateProvider = AndroidLocalNetworkMonitor(appCtx),
                    certificateManager = HostCertificateManager(appCtx),
                    pairingManager = HostPairingManager.getInstance(appCtx),
                    userAuthManager = UserAuthAccountManager(
                        databaseController = PosMawarDatabaseManager.getInstance(appCtx),
                        hostDeviceIdProvider = { HostIdentityStore(appCtx).getOrCreateHostId() },
                        bootstrapStateStore = PrefsAuthBootstrapStateStore(appCtx),
                    ),
                ).also { instance = it }
            }
        }
    }
}
