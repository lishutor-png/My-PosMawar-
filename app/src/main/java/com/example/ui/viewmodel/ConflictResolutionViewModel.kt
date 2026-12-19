package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.model.DeviceMode
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.sync.ClientConflictReconciliationService
import com.example.core.sync.ConflictDetailDto
import com.example.core.sync.ConflictPolicyRegistry
import com.example.core.sync.ConflictQueryOutcome
import com.example.core.sync.ConflictSummaryDto
import com.example.core.sync.ConflictSyncRepository
import com.example.core.sync.ConflictTransportOutcome
import com.example.core.sync.HostConflictResolutionService
import com.example.core.sync.PinnedHttpsConflictSyncRepository
import com.example.core.sync.ResolveConflictRequest
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientConflictSummaryEntity
import com.example.data.local.common.DatabaseConstants
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class ConflictResolutionViewModel(
    private val hostConflictService: HostConflictResolutionService,
    private val remoteConflictRepository: ConflictSyncRepository,
    private val clientReconciliationService: ClientConflictReconciliationService,
    private val clientDatabase: PosMawarClientDatabase,
) : ViewModel() {

    private val _deviceMode = MutableStateFlow(DeviceMode.UNCONFIGURED)
    val deviceMode: StateFlow<DeviceMode> = _deviceMode.asStateFlow()

    private val _activeSession = MutableStateFlow<ActiveUserSessionSnapshot?>(null)
    val activeSession: StateFlow<ActiveUserSessionSnapshot?> = _activeSession.asStateFlow()

    private val _statusFilter = MutableStateFlow("UNRESOLVED")
    val statusFilter: StateFlow<String> = _statusFilter.asStateFlow()

    private val _typeFilter = MutableStateFlow<String?>(null)
    val typeFilter: StateFlow<String?> = _typeFilter.asStateFlow()

    private val _hostConflicts = MutableStateFlow<List<ConflictSummaryDto>>(emptyList())
    private val _selectedDetail = MutableStateFlow<ConflictDetailDto?>(null)
    val selectedDetail: StateFlow<ConflictDetailDto?> = _selectedDetail.asStateFlow()

    private val _manualChoices = MutableStateFlow<Map<String, String>>(emptyMap())
    val manualChoices: StateFlow<Map<String, String>> = _manualChoices.asStateFlow()

    private val _manualValues = MutableStateFlow<Map<String, String>>(emptyMap())
    val manualValues: StateFlow<Map<String, String>> = _manualValues.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isResolving = MutableStateFlow(false)
    val isResolving: StateFlow<Boolean> = _isResolving.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val rawConflicts: StateFlow<List<ConflictSummaryDto>> = combine(
        _deviceMode,
        _hostConflicts,
        clientDatabase.clientLocalDao().observeConflictSummaries(),
    ) { mode, hostList, clientList ->
        if (mode == DeviceMode.HOST) {
            hostList
        } else {
            clientList.map { it.toSummaryDto() }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val unresolvedCount: StateFlow<Int> = rawConflicts.combine(_deviceMode) { list, _ ->
        list.count { DatabaseConstants.ConflictStatus.isUnresolved(it.conflictStatus) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = 0,
    )

    val conflicts: StateFlow<List<ConflictSummaryDto>> = combine(
        rawConflicts,
        _statusFilter,
        _typeFilter,
    ) { list, stFilter, tpFilter ->
        list.filter { item ->
            val matchStatus = when (stFilter.uppercase()) {
                "UNRESOLVED" -> DatabaseConstants.ConflictStatus.isUnresolved(item.conflictStatus)
                "RESOLVED" -> DatabaseConstants.ConflictStatus.isTerminal(item.conflictStatus)
                else -> true
            }
            val matchType = tpFilter == null || item.conflictType.equals(tpFilter, ignoreCase = true)
            matchStatus && matchType
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    fun syncEnvironment(mode: DeviceMode, session: ActiveUserSessionSnapshot?) {
        val changed = _deviceMode.value != mode || _activeSession.value?.sessionToken != session?.sessionToken
        _deviceMode.value = mode
        _activeSession.value = session
        if (changed) {
            refreshConflicts()
        }
    }

    fun setStatusFilter(filter: String) {
        _statusFilter.value = filter
    }

    fun setTypeFilter(type: String?) {
        _typeFilter.value = type
    }

    fun refreshConflicts() {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            if (_deviceMode.value == DeviceMode.HOST) {
                val token = _activeSession.value?.sessionToken
                when (val outcome = hostConflictService.listConflicts(userSessionToken = token)) {
                    is ConflictQueryOutcome.Success -> {
                        _hostConflicts.value = outcome.data.conflicts
                    }
                    is ConflictQueryOutcome.AuthRejected -> {
                        _hostConflicts.value = emptyList()
                        _errorMessage.value = outcome.safeMessage
                    }
                    is ConflictQueryOutcome.NotFound,
                    is ConflictQueryOutcome.Failed -> {
                        _errorMessage.value = when (outcome) {
                            is ConflictQueryOutcome.NotFound -> outcome.safeMessage
                            is ConflictQueryOutcome.Failed -> outcome.safeMessage
                            else -> "Gagal memuat daftar konflik Host."
                        }
                    }
                }
            } else {
                when (val outcome = clientReconciliationService.syncAndReconcileFromHost()) {
                    is ConflictTransportOutcome.Success -> {
                        // Data sudah tersinkron ke client_conflict_summaries & terobservasi otomatis
                    }
                    is ConflictTransportOutcome.AuthFailure -> {
                        _errorMessage.value = outcome.safeMessage
                    }
                    is ConflictTransportOutcome.CertificateFailure -> {
                        _errorMessage.value = "Kesalahan Sertifikat TLS: ${outcome.safeMessage}"
                    }
                    is ConflictTransportOutcome.Failure -> {
                        _errorMessage.value = "Menampilkan ringkasan lokal. Koneksi Host: ${outcome.safeMessage}"
                    }
                }
            }
            _isLoading.value = false
        }
    }

    fun loadConflictDetail(conflictId: String, markUnderReview: Boolean = false) {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            val effectiveReview = markUnderReview && canReviewConflicts()
            if (_deviceMode.value == DeviceMode.HOST) {
                val token = _activeSession.value?.sessionToken
                when (
                    val outcome = hostConflictService.getConflictDetail(
                        userSessionToken = token,
                        conflictId = conflictId,
                        markUnderReview = effectiveReview,
                    )
                ) {
                    is ConflictQueryOutcome.Success -> {
                        _selectedDetail.value = outcome.data
                        seedDefaultManualChoices(outcome.data)
                    }
                    is ConflictQueryOutcome.AuthRejected -> {
                        _errorMessage.value = outcome.safeMessage
                    }
                    is ConflictQueryOutcome.NotFound -> {
                        _errorMessage.value = outcome.safeMessage
                    }
                    is ConflictQueryOutcome.Failed -> {
                        _errorMessage.value = outcome.safeMessage
                    }
                }
            } else {
                when (
                    val outcome = remoteConflictRepository.fetchConflictDetail(
                        conflictId = conflictId,
                        markUnderReview = effectiveReview,
                    )
                ) {
                    is ConflictTransportOutcome.Success -> {
                        _selectedDetail.value = outcome.data
                        clientReconciliationService.reconcileSingleConflict(outcome.data.summary)
                        seedDefaultManualChoices(outcome.data)
                    }
                    is ConflictTransportOutcome.AuthFailure -> {
                        _errorMessage.value = outcome.safeMessage
                    }
                    is ConflictTransportOutcome.CertificateFailure -> {
                        _errorMessage.value = "Kesalahan Sertifikat TLS: ${outcome.safeMessage}"
                    }
                    is ConflictTransportOutcome.Failure -> {
                        val local = clientDatabase.clientLocalDao().getConflictSummaryById(conflictId)
                        if (local != null) {
                            _selectedDetail.value = ConflictDetailDto(summary = local.toSummaryDto())
                        }
                        _errorMessage.value = outcome.safeMessage
                    }
                }
            }
            _isLoading.value = false
        }
    }

    private fun seedDefaultManualChoices(detail: ConflictDetailDto) {
        val defaultChoices = mutableMapOf<String, String>()
        val defaultValues = mutableMapOf<String, String>()
        detail.fieldDetails.forEach { field ->
            defaultChoices[field.fieldName] = when (field.chosenSource) {
                "CLIENT", "CLIENT_AUTO_MERGE" -> "CLIENT"
                "MANUAL" -> "MANUAL"
                else -> "HOST"
            }
            defaultValues[field.fieldName] = field.resolvedValue ?: field.clientValue ?: field.hostValue ?: ""
        }
        _manualChoices.value = defaultChoices
        _manualValues.value = defaultValues
    }

    fun setManualFieldChoice(fieldName: String, source: String, manualValue: String? = null) {
        _manualChoices.value = _manualChoices.value.toMutableMap().apply {
            put(fieldName, source)
        }
        if (manualValue != null) {
            _manualValues.value = _manualValues.value.toMutableMap().apply {
                put(fieldName, manualValue)
            }
        }
    }

    fun resolveConflict(
        conflictId: String,
        strategy: String,
        resolutionNote: String,
        correctionNote: String? = null,
    ) {
        viewModelScope.launch {
            _isResolving.value = true
            _errorMessage.value = null
            _statusMessage.value = null
            val currentDetail = _selectedDetail.value
            val req = ResolveConflictRequest(
                strategy = strategy,
                expectedHostVersion = currentDetail?.summary?.currentHostVersion,
                resolutionNote = resolutionNote.trim(),
                manualFieldChoices = _manualChoices.value,
                manualFieldValues = _manualValues.value,
                correctionNote = correctionNote?.trim()?.takeIf { it.isNotEmpty() },
            )

            if (_deviceMode.value == DeviceMode.HOST) {
                val token = _activeSession.value?.sessionToken
                when (
                    val outcome = hostConflictService.resolveConflict(
                        userSessionToken = token,
                        conflictId = conflictId,
                        request = req,
                    )
                ) {
                    is ConflictQueryOutcome.Success -> {
                        _statusMessage.value = outcome.data.safeMessage
                        outcome.data.detail?.let { _selectedDetail.value = it }
                        refreshConflicts()
                    }
                    is ConflictQueryOutcome.AuthRejected -> {
                        _errorMessage.value = outcome.safeMessage
                    }
                    is ConflictQueryOutcome.NotFound -> {
                        _errorMessage.value = outcome.safeMessage
                    }
                    is ConflictQueryOutcome.Failed -> {
                        _errorMessage.value = outcome.safeMessage
                    }
                }
            } else {
                when (val outcome = remoteConflictRepository.resolveConflict(conflictId, req)) {
                    is ConflictTransportOutcome.Success -> {
                        _statusMessage.value = outcome.data.safeMessage
                        outcome.data.detail?.let { det ->
                            _selectedDetail.value = det
                            clientReconciliationService.reconcileSingleConflict(det.summary)
                        }
                        refreshConflicts()
                    }
                    is ConflictTransportOutcome.AuthFailure -> {
                        _errorMessage.value = outcome.safeMessage
                    }
                    is ConflictTransportOutcome.CertificateFailure -> {
                        _errorMessage.value = "Kesalahan Sertifikat TLS: ${outcome.safeMessage}"
                    }
                    is ConflictTransportOutcome.Failure -> {
                        _errorMessage.value = outcome.safeMessage
                    }
                }
            }
            _isResolving.value = false
        }
    }

    fun canReviewConflicts(): Boolean =
        _activeSession.value?.hasPermission(PosMawarPermission.CONFLICTS_REVIEW) == true

    fun canResolveStrategy(summary: ConflictSummaryDto, strategy: String): Boolean {
        val session = _activeSession.value ?: return false
        if (DatabaseConstants.ConflictStatus.isTerminal(summary.conflictStatus)) return false
        val hasBasePerm = if (strategy == DatabaseConstants.ConflictResolutionStrategy.DEFER_RESOLUTION) {
            session.hasPermission(PosMawarPermission.CONFLICTS_REVIEW)
        } else {
            session.hasPermission(PosMawarPermission.CONFLICTS_RESOLVE)
        }
        if (!hasBasePerm) return false
        if (strategy == DatabaseConstants.ConflictResolutionStrategy.ACCEPT_CLIENT_CHANGE &&
            !session.hasPermission(PosMawarPermission.CONFLICTS_ACCEPT_CLIENT)
        ) {
            return false
        }
        if (strategy == DatabaseConstants.ConflictResolutionStrategy.CREATE_CORRECTION &&
            !session.hasPermission(PosMawarPermission.CONFLICTS_CREATE_CORRECTION)
        ) {
            return false
        }
        if ((ConflictPolicyRegistry.isClinicalEntity(summary.entityType) ||
                summary.conflictType == DatabaseConstants.ConflictType.HISTORICAL_DATA_CONFLICT) &&
            !session.hasPermission(PosMawarPermission.CONFLICTS_RESOLVE_CLINICAL)
        ) {
            return false
        }
        if (ConflictPolicyRegistry.isReferralOrClosedDomainEntity(summary.entityType) &&
            !session.hasPermission(PosMawarPermission.CONFLICTS_RESOLVE_REFERRAL)
        ) {
            return false
        }
        val (policyAllowed, _) = ConflictPolicyRegistry.isStrategyAllowedForConflict(
            entityType = summary.entityType,
            conflictType = summary.conflictType,
            strategy = strategy,
            autoMergeEligible = summary.autoMergeEligible,
        )
        return policyAllowed
    }

    fun clearMessages() {
        _statusMessage.value = null
        _errorMessage.value = null
    }

    private fun ClientConflictSummaryEntity.toSummaryDto(): ConflictSummaryDto = ConflictSummaryDto(
        conflictId = conflictId,
        mutationId = mutationId,
        entityType = entityType,
        entityId = entityId,
        entityDisplayLabel = entityDisplayLabel,
        operationType = "CLIENT_CACHE",
        conflictType = conflictType,
        conflictStatus = conflictStatus,
        severity = severity,
        clientBaseVersion = clientBaseVersion,
        currentHostVersion = currentHostVersion,
        safeSummary = safeSummary,
        reasonCode = conflictType,
        resolutionStrategy = resolutionStrategy,
        resolutionNote = resolutionNote,
        detectedAt = detectedAt,
        resolvedAt = resolvedAt,
        updatedAt = updatedAt,
    )

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val appCtx = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val hostMgr = LocalHostServerManager.getInstance(appCtx)
                    val clientDb = PosMawarDatabaseManager.getInstance(appCtx).clientDatabase
                    val remoteRepo = PinnedHttpsConflictSyncRepository(
                        credentialStore = ClientSecureCredentialStore(appCtx),
                        userSessionStore = ClientUserSessionStore(appCtx),
                    )
                    val reconciliation = ClientConflictReconciliationService(
                        clientDatabase = clientDb,
                        conflictRepository = remoteRepo,
                    )
                    return ConflictResolutionViewModel(
                        hostConflictService = hostMgr.conflictResolutionService,
                        remoteConflictRepository = remoteRepo,
                        clientReconciliationService = reconciliation,
                        clientDatabase = clientDb,
                    ) as T
                }
            }
        }
    }
}
