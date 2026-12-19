package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.model.DeviceMode
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.sync.ClientChangeApplier
import com.example.core.sync.ConnectionMonitor
import com.example.core.sync.DefaultConnectionMonitor
import com.example.core.sync.DefaultInboundSyncResultRepository
import com.example.core.sync.DefaultMutationStatusManager
import com.example.core.sync.DefaultSyncPolicyRegistry
import com.example.core.sync.DefaultSyncQueueRepository
import com.example.core.sync.DefaultSyncResultRepository
import com.example.core.sync.DefaultSyncScheduler
import com.example.core.sync.DefaultSyncStatusRepository
import com.example.core.sync.InboundBatchSummary
import com.example.core.sync.InboundSyncResultRepository
import com.example.core.sync.InboundSyncService
import com.example.core.sync.MutationBatchBuilder
import com.example.core.sync.MutationDetailSnapshot
import com.example.core.sync.MutationPayloadProtector
import com.example.core.sync.MutationResponseHandler
import com.example.core.sync.MutationSyncState
import com.example.core.sync.OutboundBatchUploadSummary
import com.example.core.sync.OutboundSyncService
import com.example.core.sync.PinnedHttpsHostConnectivityChecker
import com.example.core.sync.PinnedHttpsInboundSyncRepository
import com.example.core.sync.PinnedHttpsMutationUploadRepository
import com.example.core.sync.RoomMutationStore
import com.example.core.sync.SanitizedMutationSummary
import com.example.core.sync.SyncQueueRepository
import com.example.core.sync.SyncResultRepository
import com.example.core.sync.SyncScheduler
import com.example.core.sync.SyncSchedulerRunSummary
import com.example.core.sync.SyncStatusRepository
import com.example.core.sync.SyncStatusSnapshot
import com.example.core.hostserver.AndroidLocalNetworkMonitor
import com.example.data.local.PosMawarDatabaseManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class SyncStatusViewModel(
    private val connectionMonitor: ConnectionMonitor,
    private val syncQueueRepository: SyncQueueRepository,
    private val syncStatusRepository: SyncStatusRepository,
    private val syncScheduler: SyncScheduler,
    private val credentialStore: ClientSecureCredentialStore,
    private val userSessionStore: ClientUserSessionStore,
    private val outboundSyncService: OutboundSyncService? = null,
    private val syncResultRepository: SyncResultRepository = DefaultSyncResultRepository(),
    private val inboundSyncService: InboundSyncService? = null,
    private val inboundSyncResultRepository: InboundSyncResultRepository = DefaultInboundSyncResultRepository(),
    private val syncCoordinator: com.example.core.sync.PosMawarSyncCoordinator? = null,
) : ViewModel() {

    private val _deviceMode = MutableStateFlow(DeviceMode.UNCONFIGURED)
    val deviceMode: StateFlow<DeviceMode> = _deviceMode.asStateFlow()

    private val _activeSession = MutableStateFlow<ActiveUserSessionSnapshot?>(userSessionStore.load())
    private val _selectedFilter = MutableStateFlow<MutationSyncState?>(null)
    val selectedFilter: StateFlow<MutationSyncState?> = _selectedFilter.asStateFlow()

    private val _isActionBusy = MutableStateFlow(false)
    val isActionBusy: StateFlow<Boolean> = _isActionBusy.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _lastSchedulerSummary = MutableStateFlow<SyncSchedulerRunSummary?>(null)
    val lastSchedulerSummary: StateFlow<SyncSchedulerRunSummary?> = _lastSchedulerSummary.asStateFlow()

    val lastUploadSummary: StateFlow<OutboundBatchUploadSummary?> = syncResultRepository.lastUploadSummary
    val lastInboundSummary: StateFlow<InboundBatchSummary?> = inboundSyncResultRepository.lastInboundSummary

    val syncStatus: StateFlow<SyncStatusSnapshot> = _activeSession.flatMapLatest { session ->
        syncStatusRepository.observeSyncStatus { session }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SyncStatusSnapshot(),
    )

    val mutations: StateFlow<List<SanitizedMutationSummary>> = combine(
        _selectedFilter,
        _activeSession,
    ) { filter, session ->
        filter to session
    }.flatMapLatest { (filter, session) ->
        syncQueueRepository.observeSanitizedMutations(
            filterState = filter,
            currentDeviceIdProvider = { credentialStore.load()?.clientDeviceId },
            currentUserSessionProvider = { session },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    init {
        viewModelScope.launch {
            connectionMonitor.refreshFromStorage()
            if (syncCoordinator != null) {
                syncCoordinator.recoverOnResumeIfNeeded("APP_OPEN")
            } else {
                connectionMonitor.onAppOpened()
            }
        }
    }

    fun syncEnvironment(mode: DeviceMode, activeSession: ActiveUserSessionSnapshot?) {
        val modeChanged = _deviceMode.value != mode
        val sessionChanged = _activeSession.value?.userId != activeSession?.userId ||
            _activeSession.value?.sessionToken != activeSession?.sessionToken
        _deviceMode.value = mode
        _activeSession.value = activeSession
        if (modeChanged || sessionChanged) {
            viewModelScope.launch {
                if (syncCoordinator != null && mode == DeviceMode.CLIENT && activeSession != null) {
                    syncCoordinator.recoverOnResumeIfNeeded(if (modeChanged) "MODE_CHANGE" else "SESSION_CHANGE")
                } else {
                    connectionMonitor.checkNow(if (modeChanged) "MODE_CHANGE" else "SESSION_CHANGE")
                }
            }
        }
    }

    fun onAppOpened() {
        viewModelScope.launch {
            if (syncCoordinator != null) {
                syncCoordinator.recoverOnResumeIfNeeded("APP_OPEN")
            } else {
                connectionMonitor.onAppOpened()
            }
        }
    }

    fun onAppResumed() {
        viewModelScope.launch {
            if (syncCoordinator != null) {
                syncCoordinator.recoverOnResumeIfNeeded("APP_RESUME")
            } else {
                connectionMonitor.onAppResumed()
            }
        }
    }

    fun startPeriodicMonitoring() {
        connectionMonitor.startPeriodicChecks(viewModelScope)
    }

    fun stopPeriodicMonitoring() {
        connectionMonitor.stopPeriodicChecks()
    }

    fun checkConnectivityNow(triggerReason: String = "MANUAL") {
        viewModelScope.launch {
            _isActionBusy.value = true
            _errorMessage.value = null
            runCatching {
                connectionMonitor.checkNow(triggerReason)
            }.onSuccess { result ->
                _statusMessage.value = result.safeMessage
            }.onFailure { ex ->
                _errorMessage.value = ex.message ?: "Gagal memeriksa koneksi Host."
            }
            _isActionBusy.value = false
        }
    }

    fun syncNow(triggerReason: String = "MANUAL_SYNC_NOW") {
        viewModelScope.launch {
            _isActionBusy.value = true
            _errorMessage.value = null
            if (syncCoordinator != null) {
                runCatching {
                    syncCoordinator.runFullSyncCycle(triggerReason)
                }.onSuccess { cycle ->
                    cycle.outboundSummary?.let { summary ->
                        _lastSchedulerSummary.value = SyncSchedulerRunSummary(
                            evaluatedCount = summary.evaluatedCount,
                            acknowledgedCount = summary.totalSyncedCount,
                            scheduledRetryCount = summary.retryableCount,
                            conflictCount = summary.conflictCount,
                            rejectedCount = summary.rejectedCount,
                            haltedDueToConnectionState = summary.haltedDueToConnectionState,
                            safeMessage = summary.safeMessage,
                        )
                    } ?: cycle.schedulerSummary?.let { _lastSchedulerSummary.value = it }

                    if (cycle.haltedState != null && (cycle.outboundSummary?.totalSyncedCount ?: 0) == 0) {
                        _errorMessage.value = cycle.safeMessage
                    } else {
                        _statusMessage.value = cycle.safeMessage
                    }
                }.onFailure { ex ->
                    _errorMessage.value = ex.message ?: "Gagal menjalankan siklus sinkronisasi."
                }
                _isActionBusy.value = false
                return@launch
            }

            var outboundHaltedFatal = false
            var outMsg: String? = null

            if (outboundSyncService != null) {
                runCatching {
                    outboundSyncService.uploadPendingMutations(triggerReason)
                }.onSuccess { summary ->
                    _lastSchedulerSummary.value = SyncSchedulerRunSummary(
                        evaluatedCount = summary.evaluatedCount,
                        acknowledgedCount = summary.totalSyncedCount,
                        scheduledRetryCount = summary.retryableCount,
                        conflictCount = summary.conflictCount,
                        rejectedCount = summary.rejectedCount,
                        haltedDueToConnectionState = summary.haltedDueToConnectionState,
                        safeMessage = summary.safeMessage,
                    )
                    outMsg = summary.safeMessage
                    val haltedState = summary.haltedDueToConnectionState
                    if (haltedState == com.example.core.sync.ClientConnectionState.CERTIFICATE_ERROR ||
                        haltedState == com.example.core.sync.ClientConnectionState.AUTH_REQUIRED ||
                        haltedState == com.example.core.sync.ClientConnectionState.OFFLINE ||
                        haltedState == com.example.core.sync.ClientConnectionState.HOST_UNAVAILABLE
                    ) {
                        outboundHaltedFatal = true
                        if (summary.totalSyncedCount == 0) {
                            _errorMessage.value = summary.safeMessage
                        } else {
                            _statusMessage.value = summary.safeMessage
                        }
                    } else {
                        _statusMessage.value = summary.safeMessage
                    }
                }.onFailure { ex ->
                    outboundHaltedFatal = true
                    _errorMessage.value = ex.message ?: "Gagal mengirim antrean mutasi ke Host."
                }
            } else {
                runCatching {
                    syncScheduler.runScheduledCycle(triggerReason)
                }.onSuccess { summary ->
                    _lastSchedulerSummary.value = summary
                    outMsg = summary.safeMessage
                    _statusMessage.value = summary.safeMessage
                }.onFailure { ex ->
                    outboundHaltedFatal = true
                    _errorMessage.value = ex.message ?: "Gagal mengevaluasi antrean sinkronisasi."
                }
            }

            if (inboundSyncService != null && !outboundHaltedFatal) {
                runCatching {
                    inboundSyncService.syncInbound(triggerReason)
                }.onSuccess { inSummary ->
                    if (inSummary.haltedDueToConnectionState != null) {
                        _errorMessage.value = inSummary.safeMessage
                    } else {
                        _statusMessage.value = if (outMsg != null) {
                            "$outMsg ${inSummary.safeMessage}"
                        } else {
                            inSummary.safeMessage
                        }
                    }
                }.onFailure { ex ->
                    _errorMessage.value = ex.message ?: "Gagal menarik pembaruan data dari Host."
                }
            }
            _isActionBusy.value = false
        }
    }

    fun syncInboundOnly(triggerReason: String = "MANUAL_INBOUND") {
        viewModelScope.launch {
            val service = inboundSyncService ?: run {
                _errorMessage.value = "Layanan sinkronisasi inbound belum dikonfigurasi."
                return@launch
            }
            _isActionBusy.value = true
            _errorMessage.value = null
            runCatching {
                service.syncInbound(triggerReason = triggerReason)
            }.onSuccess { summary ->
                if (summary.haltedDueToConnectionState != null) {
                    _errorMessage.value = summary.safeMessage
                } else {
                    _statusMessage.value = summary.safeMessage
                }
            }.onFailure { ex ->
                _errorMessage.value = ex.message ?: "Gagal menarik pembaruan data dari Host."
            }
            _isActionBusy.value = false
        }
    }

    fun triggerFullResync(triggerReason: String = "MANUAL_FULL_RESYNC") {
        viewModelScope.launch {
            val service = inboundSyncService ?: run {
                _errorMessage.value = "Layanan sinkronisasi inbound belum dikonfigurasi."
                return@launch
            }
            _isActionBusy.value = true
            _errorMessage.value = null
            runCatching {
                service.triggerFullResync(triggerReason = triggerReason)
            }.onSuccess { summary ->
                if (summary.haltedDueToConnectionState != null) {
                    _errorMessage.value = summary.safeMessage
                } else {
                    _statusMessage.value = summary.safeMessage
                }
            }.onFailure { ex ->
                _errorMessage.value = ex.message ?: "Gagal menjalankan resync penuh dari Host."
            }
            _isActionBusy.value = false
        }
    }

    fun retrySingleMutation(mutationId: String) {
        viewModelScope.launch {
            _isActionBusy.value = true
            _errorMessage.value = null
            if (outboundSyncService != null) {
                val res = outboundSyncService.retrySingleMutation(mutationId)
                res.onSuccess { summary ->
                    _statusMessage.value = summary.safeMessage
                }.onFailure { ex ->
                    _errorMessage.value = ex.message ?: "Gagal mencoba ulang pengiriman mutasi."
                }
            } else {
                runCatching {
                    syncScheduler.runScheduledCycle("SINGLE_RETRY")
                }.onSuccess { summary ->
                    _lastSchedulerSummary.value = summary
                    _statusMessage.value = summary.safeMessage
                }.onFailure { ex ->
                    _errorMessage.value = ex.message ?: "Gagal mencoba ulang pengiriman mutasi."
                }
            }
            _isActionBusy.value = false
        }
    }

    fun runSchedulerCycle() {
        syncNow("MANUAL_SCHEDULER")
    }

    fun setFilter(state: MutationSyncState?) {
        _selectedFilter.value = state
    }

    fun observeMutationDetail(mutationId: String): Flow<MutationDetailSnapshot?> {
        return _activeSession.flatMapLatest { session ->
            syncQueueRepository.observeMutationDetail(
                mutationId = mutationId,
                currentDeviceIdProvider = { credentialStore.load()?.clientDeviceId },
                currentUserSessionProvider = { session },
            )
        }
    }

    fun cancelSingleMutation(mutationId: String, reason: String) {
        viewModelScope.launch {
            _isActionBusy.value = true
            _errorMessage.value = null
            val res = syncQueueRepository.cancelSingleMutation(mutationId, reason)
            res.onSuccess {
                _statusMessage.value = "Mutasi dibatalkan secara terkontrol dengan catatan audit."
            }.onFailure { ex ->
                _errorMessage.value = ex.message ?: "Mutasi tidak dapat dibatalkan."
            }
            _isActionBusy.value = false
        }
    }

    fun clearMessages() {
        _statusMessage.value = null
        _errorMessage.value = null
    }

    override fun onCleared() {
        connectionMonitor.stopPeriodicChecks()
        super.onCleared()
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val appCtx = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val clientDb = PosMawarDatabaseManager.getInstance(appCtx).clientDatabase
                    val credStore = ClientSecureCredentialStore(appCtx)
                    val sessionStore = ClientUserSessionStore(appCtx)
                    val syncMetadataStore = com.example.core.sync.ClientSyncMetadataStore(appCtx)
                    val checker = PinnedHttpsHostConnectivityChecker(
                        networkStateProvider = AndroidLocalNetworkMonitor(appCtx),
                        credentialStore = credStore,
                        userSessionStore = sessionStore,
                    )
                    val monitor = DefaultConnectionMonitor(
                        connectivityChecker = checker,
                        clientDatabase = clientDb,
                        credentialStore = credStore,
                        syncMetadataStore = syncMetadataStore,
                    )
                    val store = RoomMutationStore(clientDb)
                    val statusMgr = DefaultMutationStatusManager(store)
                    val protector = MutationPayloadProtector()
                    val policy = DefaultSyncPolicyRegistry()
                    val queueRepo = DefaultSyncQueueRepository(
                        mutationStore = store,
                        statusManager = statusMgr,
                        policyRegistry = policy,
                        payloadProtector = protector,
                        credentialStore = credStore,
                        userSessionStore = sessionStore,
                    )
                    val resultRepo = DefaultSyncResultRepository()
                    val outboundService = OutboundSyncService(
                        connectionMonitor = monitor,
                        mutationStore = store,
                        statusManager = statusMgr,
                        batchBuilder = MutationBatchBuilder(
                            policyRegistry = policy,
                            payloadProtector = protector,
                        ),
                        uploadRepository = PinnedHttpsMutationUploadRepository(
                            credentialStore = credStore,
                            userSessionStore = sessionStore,
                        ),
                        responseHandler = MutationResponseHandler(
                            mutationStore = store,
                            statusManager = statusMgr,
                            clientDatabase = clientDb,
                        ),
                        credentialStore = credStore,
                        userSessionStore = sessionStore,
                        resultRepository = resultRepo,
                        syncMetadataStore = syncMetadataStore,
                    )
                    val scheduler = DefaultSyncScheduler(
                        connectionMonitor = monitor,
                        mutationStore = store,
                        statusManager = statusMgr,
                        payloadProtector = protector,
                        credentialStore = credStore,
                        userSessionStore = sessionStore,
                        outboundSyncService = outboundService,
                    )
                    val inboundResultRepo = DefaultInboundSyncResultRepository()
                    val inboundService = InboundSyncService(
                        connectionMonitor = monitor,
                        inboundRepository = PinnedHttpsInboundSyncRepository(
                            credentialStore = credStore,
                            userSessionStore = sessionStore,
                        ),
                        changeApplier = ClientChangeApplier(clientDb),
                        clientDatabase = clientDb,
                        credentialStore = credStore,
                        userSessionStore = sessionStore,
                        resultRepository = inboundResultRepo,
                        syncMetadataStore = syncMetadataStore,
                    )
                    val statusRepo = DefaultSyncStatusRepository(
                        connectionMonitor = monitor,
                        mutationStore = store,
                        clientDatabase = clientDb,
                        policyRegistry = policy,
                        userSessionStore = sessionStore,
                        syncMetadataStore = syncMetadataStore,
                    )
                    val coordinator = com.example.core.sync.PosMawarSyncCoordinator(
                        connectionMonitor = monitor,
                        clientDatabase = clientDb,
                        outboundSyncService = outboundService,
                        inboundSyncService = inboundService,
                        syncScheduler = scheduler,
                        syncMetadataStore = syncMetadataStore,
                    )
                    return SyncStatusViewModel(
                        connectionMonitor = monitor,
                        syncQueueRepository = queueRepo,
                        syncStatusRepository = statusRepo,
                        syncScheduler = scheduler,
                        credentialStore = credStore,
                        userSessionStore = sessionStore,
                        outboundSyncService = outboundService,
                        syncResultRepository = resultRepo,
                        inboundSyncService = inboundService,
                        inboundSyncResultRepository = inboundResultRepo,
                        syncCoordinator = coordinator,
                    ) as T
                }
            }
        }
    }
}
