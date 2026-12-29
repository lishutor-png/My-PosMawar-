package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.RemoteCallOutcome
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.model.DeviceMode
import com.example.core.session.ClientSessionRepository
import com.example.core.session.PosyanduSessionManager
import com.example.core.visit.ClientVisitQueueRepository
import com.example.core.visit.ParticipantRegistrationLookupItem
import com.example.core.visit.SessionQueuesSnapshot
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitDetailBundle
import com.example.core.visit.VisitLeaseSummary
import com.example.core.visit.VisitQueueManager
import com.example.core.visit.VisitSummary
import com.example.data.local.common.DatabaseConstants
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VisitQueueUiState(
    val currentDeviceMode: DeviceMode = DeviceMode.UNCONFIGURED,
    val activeUserSession: ActiveUserSessionSnapshot? = null,
    val isLoading: Boolean = false,
    val isMutating: Boolean = false,
    val isSearchingParticipants: Boolean = false,
    val selectedSessionId: String? = null,
    val selectedSessionCode: String = "",
    val selectedSessionTitle: String = "",
    val selectedSessionStatus: String = "",
    val visits: List<VisitSummary> = emptyList(),
    val visitSearchQuery: String = "",
    val visitStatusFilter: String? = null,
    val visitStageFilter: String? = null,
    val queuesSnapshot: SessionQueuesSnapshot? = null,
    val selectedStationTab: String = DatabaseConstants.VisitStage.MEASUREMENT,
    val selectedVisitDetail: VisitDetailBundle? = null,
    val lookupQuery: String = "",
    val lookupCandidates: List<ParticipantRegistrationLookupItem> = emptyList(),
    val registrationNotes: String = "",
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val conflictDialogMessage: String? = null,
) {
    fun hasPermission(permission: PosMawarPermission): Boolean {
        return activeUserSession?.hasPermission(permission) == true
    }

    val canViewVisits: Boolean
        get() = hasPermission(PosMawarPermission.VISITS_VIEW)

    val canRegisterVisit: Boolean
        get() = hasPermission(PosMawarPermission.VISITS_REGISTER)

    val canCancelVisit: Boolean
        get() = hasPermission(PosMawarPermission.VISITS_CANCEL)

    val canCorrectCompletedVisit: Boolean
        get() = hasPermission(PosMawarPermission.VISITS_CORRECT_COMPLETED)

    val canClaimVisit: Boolean
        get() = hasPermission(PosMawarPermission.VISITS_CLAIM)

    val canReleaseClaim: Boolean
        get() = hasPermission(PosMawarPermission.VISITS_RELEASE_CLAIM)

    val canForceReleaseQueue: Boolean
        get() = hasPermission(PosMawarPermission.QUEUES_MANAGE)

    val canViewQueues: Boolean
        get() = hasPermission(PosMawarPermission.QUEUES_VIEW)

    val canViewHistory: Boolean
        get() = hasPermission(PosMawarPermission.VISITS_VIEW_HISTORY)

    val isSessionOpen: Boolean
        get() = DatabaseConstants.SessionStatus.isOpenLike(selectedSessionStatus)

    val filteredVisits: List<VisitSummary>
        get() {
            val q = visitSearchQuery.trim()
            return visits.filter { v ->
                val matchQ = q.isEmpty() ||
                    v.participantName.contains(q, ignoreCase = true) ||
                    v.participantCode.contains(q, ignoreCase = true) ||
                    "#${v.queueNumber}".contains(q, ignoreCase = true)
                val matchStatus = visitStatusFilter == null || v.visitStatus == visitStatusFilter
                val matchStage = visitStageFilter == null || v.currentStage == visitStageFilter
                matchQ && matchStatus && matchStage
            }
        }

    fun isLeaseOwnedByActor(lease: VisitLeaseSummary?): Boolean {
        if (lease == null || !lease.isActive) return false
        val session = activeUserSession ?: return false
        return lease.userId == session.userId
    }
}

class VisitQueueViewModel(
    private val hostVisitQueueManager: VisitQueueManager,
    private val hostSessionManager: PosyanduSessionManager,
    private val clientVisitQueueRepository: ClientVisitQueueRepository,
    private val clientSessionRepository: ClientSessionRepository,
    private val localSessionStore: ClientUserSessionStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        VisitQueueUiState(
            activeUserSession = localSessionStore.load(),
        ),
    )
    val uiState: StateFlow<VisitQueueUiState> = _uiState.asStateFlow()

    private var visitsObserverJob: Job? = null
    private var queuesObserverJob: Job? = null
    private var detailObserverJob: Job? = null

    fun syncEnvironment(
        mode: DeviceMode,
        userSession: ActiveUserSessionSnapshot?,
    ) {
        val current = _uiState.value
        val changed = current.currentDeviceMode != mode ||
            current.activeUserSession?.userId != userSession?.userId ||
            current.activeUserSession?.sessionToken != userSession?.sessionToken ||
            current.activeUserSession?.effectivePermissions != userSession?.effectivePermissions

        _uiState.update {
            it.copy(
                currentDeviceMode = mode,
                activeUserSession = userSession,
            )
        }

        if (changed) {
            if (userSession == null) {
                stopAllObservers()
                _uiState.update {
                    it.copy(
                        visits = emptyList(),
                        queuesSnapshot = null,
                        selectedVisitDetail = null,
                        lookupCandidates = emptyList(),
                    )
                }
            } else {
                val sid = current.selectedSessionId
                if (!sid.isNullOrBlank()) {
                    loadSessionContext(sid)
                }
            }
        }
    }

    fun clearMessages() {
        _uiState.update {
            it.copy(
                statusMessage = null,
                errorMessage = null,
                conflictDialogMessage = null,
            )
        }
    }

    fun selectStationTab(stationType: String) {
        _uiState.update { it.copy(selectedStationTab = stationType) }
    }

    fun updateVisitSearchQuery(query: String) {
        _uiState.update { it.copy(visitSearchQuery = query) }
    }

    fun updateVisitStatusFilter(status: String?) {
        _uiState.update { it.copy(visitStatusFilter = status) }
    }

    fun updateVisitStageFilter(stage: String?) {
        _uiState.update { it.copy(visitStageFilter = stage) }
    }

    fun updateLookupQuery(query: String) {
        _uiState.update { it.copy(lookupQuery = query) }
    }

    fun updateRegistrationNotes(notes: String) {
        _uiState.update { it.copy(registrationNotes = notes) }
    }

    fun loadSessionContext(sessionId: String) {
        val state = _uiState.value
        if (sessionId.isBlank()) return
        val token = state.activeUserSession?.sessionToken
        _uiState.update {
            it.copy(
                selectedSessionId = sessionId,
                errorMessage = null,
            )
        }
        if (token.isNullOrBlank()) {
            stopSessionObservers()
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                stopSessionObservers()
                when (val sRes = clientSessionRepository.fetchSessionDetail(sessionId)) {
                    is RemoteCallOutcome.Success -> {
                        val s = sRes.data
                        _uiState.update {
                            it.copy(
                                selectedSessionCode = s.session.sessionCode,
                                selectedSessionTitle = s.session.title,
                                selectedSessionStatus = s.canonicalStatus,
                            )
                        }
                    }

                    is RemoteCallOutcome.Error -> Unit
                }
                refreshClientVisitsAndQueues(sessionId)
            } else {
                try {
                    val detail = hostSessionManager.getSessionDetail(token, sessionId)
                    _uiState.update {
                        it.copy(
                            selectedSessionCode = detail.session.sessionCode,
                            selectedSessionTitle = detail.session.title,
                            selectedSessionStatus = detail.canonicalStatus,
                        )
                    }
                } catch (_: Exception) {
                }
                startHostSessionObservers(sessionId)
                refreshHostVisitsAndQueues(sessionId)
            }
        }
    }

    fun refreshSessionData() {
        val state = _uiState.value
        val sessionId = state.selectedSessionId ?: return
        if (state.activeUserSession == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                refreshClientVisitsAndQueues(sessionId)
            } else {
                refreshHostVisitsAndQueues(sessionId)
            }
        }
    }

    fun searchParticipantsForRegistration(
        sessionId: String,
        query: String,
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: run {
            _uiState.update { it.copy(errorMessage = "Silakan masuk akun kader terlebih dahulu.") }
            return
        }
        _uiState.update { it.copy(lookupQuery = query) }
        viewModelScope.launch {
            _uiState.update { it.copy(isSearchingParticipants = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientVisitQueueRepository.searchParticipantsForRegistration(sessionId, query)) {
                    is RemoteCallOutcome.Success -> {
                        _uiState.update {
                            it.copy(
                                isSearchingParticipants = false,
                                lookupCandidates = res.data,
                            )
                        }
                    }

                    is RemoteCallOutcome.Error -> {
                        _uiState.update {
                            it.copy(
                                isSearchingParticipants = false,
                                errorMessage = res.message,
                            )
                        }
                    }
                }
            } else {
                try {
                    val list = hostVisitQueueManager.searchParticipantsForRegistration(
                        actorSessionToken = token,
                        sessionId = sessionId,
                        rawQuery = query,
                    )
                    _uiState.update {
                        it.copy(
                            isSearchingParticipants = false,
                            lookupCandidates = list,
                        )
                    }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            isSearchingParticipants = false,
                            errorMessage = ex.message ?: "Gagal mencari peserta.",
                        )
                    }
                }
            }
        }
    }

    fun registerVisit(
        sessionId: String,
        participantIdOrQr: String,
        notes: String? = null,
        onRegistered: (VisitDetailBundle) -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: run {
            _uiState.update { it.copy(errorMessage = "Sesi login kader diperlukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutating = true,
                    errorMessage = null,
                    statusMessage = null,
                    conflictDialogMessage = null,
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientVisitQueueRepository.registerVisit(sessionId, participantIdOrQr, notes)) {
                    is RemoteCallOutcome.Success -> {
                        val registered = res.data
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                selectedVisitDetail = registered,
                                registrationNotes = "",
                                statusMessage = "Kunjungan '${registered.visit.participantName}' terdaftar (Antrean #${registered.visit.queueNumber}).",
                            )
                        }
                        refreshClientVisitsAndQueues(sessionId)
                        onRegistered(registered)
                    }

                    is RemoteCallOutcome.Error -> {
                        handleMutationError(res.httpStatusCode, res.message, sessionId)
                    }
                }
            } else {
                try {
                    val registered = hostVisitQueueManager.registerVisit(
                        actorSessionToken = token,
                        sessionId = sessionId,
                        participantIdOrQr = participantIdOrQr,
                        notes = notes,
                    )
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            selectedVisitDetail = registered,
                            registrationNotes = "",
                            statusMessage = "Kunjungan '${registered.visit.participantName}' terdaftar (Antrean #${registered.visit.queueNumber}).",
                        )
                    }
                    refreshHostVisitsAndQueues(sessionId)
                    onRegistered(registered)
                } catch (ex: VisitConflictException) {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            conflictDialogMessage = ex.message,
                        )
                    }
                    refreshHostVisitsAndQueues(sessionId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = ex.message ?: "Gagal mendaftarkan kunjungan.",
                        )
                    }
                }
            }
        }
    }

    fun loadVisitDetail(visitId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                detailObserverJob?.cancel()
                when (val res = clientVisitQueueRepository.getVisitDetail(visitId)) {
                    is RemoteCallOutcome.Success -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                selectedVisitDetail = res.data,
                            )
                        }
                    }

                    is RemoteCallOutcome.Error -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = res.message,
                            )
                        }
                    }
                }
            } else {
                startHostVisitDetailObserver(visitId)
                try {
                    val bundle = hostVisitQueueManager.getVisitDetail(token, visitId)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            selectedVisitDetail = bundle,
                        )
                    }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = ex.message ?: "Gagal memuat detail kunjungan.",
                        )
                    }
                }
            }
        }
    }

    fun claimVisitStage(
        visitId: String,
        stationType: String,
        onClaimed: (VisitDetailBundle) -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutating = true,
                    errorMessage = null,
                    statusMessage = null,
                    conflictDialogMessage = null,
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientVisitQueueRepository.claimVisitStage(visitId, stationType)) {
                    is RemoteCallOutcome.Success -> {
                        val updated = res.data
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                selectedVisitDetail = updated,
                                statusMessage = "Kunjungan '${updated.visit.participantName}' berhasil diklaim pada stasiun ${DatabaseConstants.VisitStage.displayLabel(stationType)}.",
                            )
                        }
                        refreshClientVisitsAndQueues(updated.visit.sessionId)
                        onClaimed(updated)
                    }

                    is RemoteCallOutcome.Error -> {
                        handleMutationError(res.httpStatusCode, res.message, state.selectedSessionId, visitId)
                    }
                }
            } else {
                try {
                    val updated = hostVisitQueueManager.claimVisitStage(
                        actorSessionToken = token,
                        visitId = visitId,
                        stationType = stationType,
                    )
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            selectedVisitDetail = updated,
                            statusMessage = "Kunjungan '${updated.visit.participantName}' berhasil diklaim pada stasiun ${DatabaseConstants.VisitStage.displayLabel(stationType)}.",
                        )
                    }
                    refreshHostVisitsAndQueues(updated.visit.sessionId)
                    onClaimed(updated)
                } catch (ex: VisitConflictException) {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            conflictDialogMessage = ex.message,
                        )
                    }
                    state.selectedSessionId?.let { refreshHostVisitsAndQueues(it) }
                    reloadHostDetailQuietly(visitId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = ex.message ?: "Gagal mengklaim kunjungan.",
                        )
                    }
                }
            }
        }
    }

    fun renewLease(visitId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutating = true,
                    errorMessage = null,
                    statusMessage = null,
                    conflictDialogMessage = null,
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientVisitQueueRepository.renewLease(visitId)) {
                    is RemoteCallOutcome.Success -> {
                        val updated = res.data
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                selectedVisitDetail = updated,
                                statusMessage = "Masa klaim diperpanjang.",
                            )
                        }
                        refreshClientVisitsAndQueues(updated.visit.sessionId)
                    }

                    is RemoteCallOutcome.Error -> {
                        handleMutationError(res.httpStatusCode, res.message, state.selectedSessionId, visitId)
                    }
                }
            } else {
                try {
                    val updated = hostVisitQueueManager.renewLease(
                        actorSessionToken = token,
                        visitId = visitId,
                    )
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            selectedVisitDetail = updated,
                            statusMessage = "Masa klaim diperpanjang.",
                        )
                    }
                    refreshHostVisitsAndQueues(updated.visit.sessionId)
                } catch (ex: VisitConflictException) {
                    _uiState.update { it.copy(isMutating = false, conflictDialogMessage = ex.message) }
                    state.selectedSessionId?.let { refreshHostVisitsAndQueues(it) }
                    reloadHostDetailQuietly(visitId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isMutating = false, errorMessage = ex.message ?: "Gagal memperpanjang masa klaim.")
                    }
                }
            }
        }
    }

    fun releaseLease(
        visitId: String,
        reason: String? = null,
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutating = true,
                    errorMessage = null,
                    statusMessage = null,
                    conflictDialogMessage = null,
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientVisitQueueRepository.releaseLease(visitId, reason)) {
                    is RemoteCallOutcome.Success -> {
                        val updated = res.data
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                selectedVisitDetail = updated,
                                statusMessage = "Klaim kunjungan dilepaskan. Antrean kembali menunggu.",
                            )
                        }
                        refreshClientVisitsAndQueues(updated.visit.sessionId)
                    }

                    is RemoteCallOutcome.Error -> {
                        handleMutationError(res.httpStatusCode, res.message, state.selectedSessionId, visitId)
                    }
                }
            } else {
                try {
                    val updated = hostVisitQueueManager.releaseLease(
                        actorSessionToken = token,
                        visitId = visitId,
                        reason = reason,
                    )
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            selectedVisitDetail = updated,
                            statusMessage = "Klaim kunjungan dilepaskan. Antrean kembali menunggu.",
                        )
                    }
                    refreshHostVisitsAndQueues(updated.visit.sessionId)
                } catch (ex: VisitConflictException) {
                    _uiState.update { it.copy(isMutating = false, conflictDialogMessage = ex.message) }
                    state.selectedSessionId?.let { refreshHostVisitsAndQueues(it) }
                    reloadHostDetailQuietly(visitId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isMutating = false, errorMessage = ex.message ?: "Gagal melepas klaim kunjungan.")
                    }
                }
            }
        }
    }

    fun startStationStage(
        visitId: String,
        stationType: String,
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutating = true,
                    errorMessage = null,
                    statusMessage = null,
                    conflictDialogMessage = null,
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientVisitQueueRepository.startStationStage(visitId, stationType)) {
                    is RemoteCallOutcome.Success -> {
                        val updated = res.data
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                selectedVisitDetail = updated,
                                statusMessage = "Tahap ${DatabaseConstants.VisitStage.displayLabel(stationType)} dimulai.",
                            )
                        }
                        refreshClientVisitsAndQueues(updated.visit.sessionId)
                    }

                    is RemoteCallOutcome.Error -> {
                        handleMutationError(res.httpStatusCode, res.message, state.selectedSessionId, visitId)
                    }
                }
            } else {
                try {
                    val updated = hostVisitQueueManager.startStationStage(
                        actorSessionToken = token,
                        visitId = visitId,
                        stationType = stationType,
                    )
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            selectedVisitDetail = updated,
                            statusMessage = "Tahap ${DatabaseConstants.VisitStage.displayLabel(stationType)} dimulai.",
                        )
                    }
                    refreshHostVisitsAndQueues(updated.visit.sessionId)
                } catch (ex: VisitConflictException) {
                    _uiState.update { it.copy(isMutating = false, conflictDialogMessage = ex.message) }
                    state.selectedSessionId?.let { refreshHostVisitsAndQueues(it) }
                    reloadHostDetailQuietly(visitId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isMutating = false, errorMessage = ex.message ?: "Gagal memulai tahap.")
                    }
                }
            }
        }
    }

    fun completeStationStage(
        visitId: String,
        stationType: String,
        notes: String? = null,
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutating = true,
                    errorMessage = null,
                    statusMessage = null,
                    conflictDialogMessage = null,
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientVisitQueueRepository.completeStationStage(visitId, stationType, notes)) {
                    is RemoteCallOutcome.Success -> {
                        val updated = res.data
                        val nextLabel = DatabaseConstants.VisitStage.displayLabel(updated.visit.currentStage)
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                selectedVisitDetail = updated,
                                statusMessage = if (updated.visit.visitStatus == DatabaseConstants.VisitStatus.COMPLETED) {
                                    "Kunjungan '${updated.visit.participantName}' selesai seluruh alur pelayanan."
                                } else {
                                    "Tahap selesai. Kunjungan berpindah ke $nextLabel."
                                },
                            )
                        }
                        refreshClientVisitsAndQueues(updated.visit.sessionId)
                    }

                    is RemoteCallOutcome.Error -> {
                        handleMutationError(res.httpStatusCode, res.message, state.selectedSessionId, visitId)
                    }
                }
            } else {
                try {
                    val updated = hostVisitQueueManager.completeStationStage(
                        actorSessionToken = token,
                        visitId = visitId,
                        stationType = stationType,
                        notes = notes,
                    )
                    val nextLabel = DatabaseConstants.VisitStage.displayLabel(updated.visit.currentStage)
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            selectedVisitDetail = updated,
                            statusMessage = if (updated.visit.visitStatus == DatabaseConstants.VisitStatus.COMPLETED) {
                                "Kunjungan '${updated.visit.participantName}' selesai seluruh alur pelayanan."
                            } else {
                                "Tahap selesai. Kunjungan berpindah ke $nextLabel."
                            },
                        )
                    }
                    refreshHostVisitsAndQueues(updated.visit.sessionId)
                } catch (ex: VisitConflictException) {
                    _uiState.update { it.copy(isMutating = false, conflictDialogMessage = ex.message) }
                    state.selectedSessionId?.let { refreshHostVisitsAndQueues(it) }
                    reloadHostDetailQuietly(visitId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isMutating = false, errorMessage = ex.message ?: "Gagal menyelesaikan tahap.")
                    }
                }
            }
        }
    }

    fun cancelVisit(
        visitId: String,
        reason: String,
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutating = true,
                    errorMessage = null,
                    statusMessage = null,
                    conflictDialogMessage = null,
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientVisitQueueRepository.cancelVisit(visitId, reason)) {
                    is RemoteCallOutcome.Success -> {
                        val updated = res.data
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                selectedVisitDetail = updated,
                                statusMessage = "Kunjungan '${updated.visit.participantName}' dibatalkan tanpa menghapus histori.",
                            )
                        }
                        refreshClientVisitsAndQueues(updated.visit.sessionId)
                    }

                    is RemoteCallOutcome.Error -> {
                        handleMutationError(res.httpStatusCode, res.message, state.selectedSessionId, visitId)
                    }
                }
            } else {
                try {
                    val updated = hostVisitQueueManager.cancelVisit(
                        actorSessionToken = token,
                        visitId = visitId,
                        reason = reason,
                    )
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            selectedVisitDetail = updated,
                            statusMessage = "Kunjungan '${updated.visit.participantName}' dibatalkan.",
                        )
                    }
                    refreshHostVisitsAndQueues(updated.visit.sessionId)
                } catch (ex: VisitConflictException) {
                    _uiState.update { it.copy(isMutating = false, conflictDialogMessage = ex.message) }
                    state.selectedSessionId?.let { refreshHostVisitsAndQueues(it) }
                    reloadHostDetailQuietly(visitId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isMutating = false, errorMessage = ex.message ?: "Gagal membatalkan kunjungan.")
                    }
                }
            }
        }
    }

    fun updateVisitDetails(
        visitId: String,
        notes: String?,
        correctionReason: String,
        expectedVersion: Long? = null,
        onSuccess: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMutating = true,
                    errorMessage = null,
                    statusMessage = null,
                    conflictDialogMessage = null,
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (
                    val res = clientVisitQueueRepository.updateVisitDetails(
                        visitId = visitId,
                        notes = notes,
                        correctionReason = correctionReason,
                        expectedVersion = expectedVersion,
                    )
                ) {
                    is RemoteCallOutcome.Success -> {
                        val updated = res.data
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                selectedVisitDetail = updated,
                                statusMessage = "Perubahan data kunjungan '${updated.visit.participantName}' tersimpan di Host.",
                            )
                        }
                        refreshClientVisitsAndQueues(updated.visit.sessionId)
                        onSuccess()
                    }

                    is RemoteCallOutcome.Error -> {
                        handleMutationError(res.httpStatusCode, res.message, state.selectedSessionId, visitId)
                    }
                }
            } else {
                try {
                    val updated = hostVisitQueueManager.updateVisitDetails(
                        actorSessionToken = token,
                        visitId = visitId,
                        notes = notes,
                        correctionReason = correctionReason,
                        expectedVersion = expectedVersion,
                    )
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            selectedVisitDetail = updated,
                            statusMessage = "Perubahan data kunjungan '${updated.visit.participantName}' berhasil disimpan.",
                        )
                    }
                    refreshHostVisitsAndQueues(updated.visit.sessionId)
                    onSuccess()
                } catch (ex: VisitConflictException) {
                    _uiState.update { it.copy(isMutating = false, conflictDialogMessage = ex.message) }
                    state.selectedSessionId?.let { refreshHostVisitsAndQueues(it) }
                    reloadHostDetailQuietly(visitId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isMutating = false, errorMessage = ex.message ?: "Gagal memperbarui data kunjungan.")
                    }
                }
            }
        }
    }

    private suspend fun handleMutationError(
        statusCode: Int,
        message: String,
        sessionId: String?,
        visitId: String? = null,
    ) {
        if (statusCode == 409) {
            _uiState.update {
                it.copy(
                    isMutating = false,
                    conflictDialogMessage = message,
                )
            }
            if (!sessionId.isNullOrBlank()) {
                refreshClientVisitsAndQueues(sessionId)
            }
            if (!visitId.isNullOrBlank()) {
                when (val d = clientVisitQueueRepository.getVisitDetail(visitId)) {
                    is RemoteCallOutcome.Success -> _uiState.update { it.copy(selectedVisitDetail = d.data) }
                    is RemoteCallOutcome.Error -> Unit
                }
            }
        } else {
            _uiState.update {
                it.copy(
                    isMutating = false,
                    errorMessage = message,
                )
            }
        }
    }

    private suspend fun refreshHostVisitsAndQueues(sessionId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        try {
            val visits = if (state.canViewVisits) {
                hostVisitQueueManager.listVisitsForSession(token, sessionId)
            } else {
                emptyList()
            }
            val queues = if (state.canViewQueues) {
                hostVisitQueueManager.getSessionQueues(token, sessionId)
            } else {
                null
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    visits = visits,
                    queuesSnapshot = queues,
                    selectedSessionCode = queues?.sessionCode ?: it.selectedSessionCode,
                    selectedSessionTitle = queues?.sessionTitle ?: it.selectedSessionTitle,
                    selectedSessionStatus = queues?.sessionStatus ?: it.selectedSessionStatus,
                )
            }
        } catch (ex: Exception) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = ex.message ?: "Gagal memuat data kunjungan/antrean.",
                )
            }
        }
    }

    private suspend fun refreshClientVisitsAndQueues(sessionId: String) {
        val state = _uiState.value
        var firstError: String? = null
        val visits = if (state.canViewVisits) {
            when (val res = clientVisitQueueRepository.listVisitsForSession(sessionId)) {
                is RemoteCallOutcome.Success -> res.data
                is RemoteCallOutcome.Error -> {
                    firstError = res.message
                    state.visits
                }
            }
        } else {
            emptyList()
        }
        val queues = if (state.canViewQueues) {
            when (val res = clientVisitQueueRepository.getSessionQueues(sessionId)) {
                is RemoteCallOutcome.Success -> res.data
                is RemoteCallOutcome.Error -> {
                    if (firstError == null) firstError = res.message
                    state.queuesSnapshot
                }
            }
        } else {
            null
        }
        _uiState.update {
            it.copy(
                isLoading = false,
                visits = visits,
                queuesSnapshot = queues,
                selectedSessionCode = queues?.sessionCode ?: it.selectedSessionCode,
                selectedSessionTitle = queues?.sessionTitle ?: it.selectedSessionTitle,
                selectedSessionStatus = queues?.sessionStatus ?: it.selectedSessionStatus,
                errorMessage = firstError,
            )
        }
    }

    private suspend fun reloadHostDetailQuietly(visitId: String) {
        val token = _uiState.value.activeUserSession?.sessionToken ?: return
        runCatching { hostVisitQueueManager.getVisitDetail(token, visitId) }
            .onSuccess { bundle -> _uiState.update { it.copy(selectedVisitDetail = bundle) } }
    }

    private fun startHostSessionObservers(sessionId: String) {
        visitsObserverJob?.cancel()
        queuesObserverJob?.cancel()
        if (_uiState.value.canViewVisits) {
            visitsObserverJob = viewModelScope.launch {
                hostVisitQueueManager.observeVisitsForSession(sessionId)
                    .catch { }
                    .collect { list ->
                        if (_uiState.value.selectedSessionId == sessionId) {
                            _uiState.update { it.copy(visits = list) }
                        }
                    }
            }
        }
        if (_uiState.value.canViewQueues) {
            queuesObserverJob = viewModelScope.launch {
                hostVisitQueueManager.observeSessionQueues(sessionId)
                    .catch { }
                    .collect { snap ->
                        if (snap != null && _uiState.value.selectedSessionId == sessionId) {
                            _uiState.update {
                                it.copy(
                                    queuesSnapshot = snap,
                                    selectedSessionCode = snap.sessionCode,
                                    selectedSessionTitle = snap.sessionTitle,
                                    selectedSessionStatus = snap.sessionStatus,
                                )
                            }
                        }
                    }
            }
        }
    }

    private fun startHostVisitDetailObserver(visitId: String) {
        detailObserverJob?.cancel()
        detailObserverJob = viewModelScope.launch {
            hostVisitQueueManager.observeVisitDetail(visitId)
                .catch { }
                .collect { detail ->
                    if (detail != null) {
                        _uiState.update { it.copy(selectedVisitDetail = detail) }
                    }
                }
        }
    }

    private fun stopSessionObservers() {
        visitsObserverJob?.cancel()
        queuesObserverJob?.cancel()
        visitsObserverJob = null
        queuesObserverJob = null
    }

    private fun stopAllObservers() {
        stopSessionObservers()
        detailObserverJob?.cancel()
        detailObserverJob = null
    }

    override fun onCleared() {
        stopAllObservers()
        super.onCleared()
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appCtx = context.applicationContext
                    val hostManager = LocalHostServerManager.getInstance(appCtx)
                    return VisitQueueViewModel(
                        hostVisitQueueManager = hostManager.visitQueueManager,
                        hostSessionManager = hostManager.sessionManager,
                        clientVisitQueueRepository = ClientVisitQueueRepository(appCtx),
                        clientSessionRepository = ClientSessionRepository(appCtx),
                        localSessionStore = ClientUserSessionStore(appCtx),
                    ) as T
                }
            }
    }
}
