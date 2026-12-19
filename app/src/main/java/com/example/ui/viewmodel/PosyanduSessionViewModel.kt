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
import com.example.core.session.AssignableCadreUser
import com.example.core.session.ClientSessionRepository
import com.example.core.session.CreateSessionRequest
import com.example.core.session.PosyanduSessionManager
import com.example.core.session.SessionDetailSummary
import com.example.core.session.SessionFilterQuery
import com.example.core.session.SessionPeriodFilter
import com.example.core.session.UpdateSessionRequest
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.AuditLogEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PosyanduSessionUiState(
    val currentDeviceMode: DeviceMode = DeviceMode.UNCONFIGURED,
    val activeUserSession: ActiveUserSessionSnapshot? = null,
    val isLoading: Boolean = false,
    val allSessions: List<SessionDetailSummary> = emptyList(),
    val activeOpenSession: SessionDetailSummary? = null,
    val selectedSessionDetail: SessionDetailSummary? = null,
    val selectedSessionAuditLogs: List<AuditLogEntity> = emptyList(),
    val assignableCadres: List<AssignableCadreUser> = emptyList(),
    val searchQuery: String = "",
    val statusFilter: String? = null,
    val periodFilter: SessionPeriodFilter = SessionPeriodFilter.SEMUA,
    val assignedToMeOnly: Boolean = false,
    val historySearchQuery: String = "",
    val historyStatusFilter: String? = null,
    val historyPeriodFilter: SessionPeriodFilter = SessionPeriodFilter.SEMUA,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    fun hasPermission(permission: PosMawarPermission): Boolean {
        return activeUserSession?.hasPermission(permission) == true
    }

    val canViewSessions: Boolean
        get() = hasPermission(PosMawarPermission.SESSIONS_VIEW)

    val canViewHistory: Boolean
        get() = hasPermission(PosMawarPermission.SESSIONS_VIEW_HISTORY)

    val filteredSessions: List<SessionDetailSummary>
        get() {
            val q = searchQuery.trim()
            val now = System.currentTimeMillis()
            return allSessions.filter { item ->
                val matchQ = q.isEmpty() ||
                    item.session.title.contains(q, ignoreCase = true) ||
                    item.session.sessionCode.contains(q, ignoreCase = true) ||
                    item.session.sessionDate.contains(q, ignoreCase = true) ||
                    item.session.locationName.contains(q, ignoreCase = true)
                val matchStatus = statusFilter == null || item.canonicalStatus == statusFilter
                val matchAssigned = !assignedToMeOnly || item.isActorAssigned
                val matchPeriod = PosyanduSessionManager.matchesPeriodFilter(
                    item.session.sessionDate,
                    periodFilter,
                    now,
                )
                matchQ && matchStatus && matchAssigned && matchPeriod
            }
        }

    val filteredHistorySessions: List<SessionDetailSummary>
        get() {
            val q = historySearchQuery.trim()
            val now = System.currentTimeMillis()
            return allSessions.filter { item ->
                val isHistorical = item.canonicalStatus == DatabaseConstants.SessionStatus.CLOSED ||
                    item.canonicalStatus == DatabaseConstants.SessionStatus.CANCELLED
                if (!isHistorical) return@filter false
                val matchQ = q.isEmpty() ||
                    item.session.title.contains(q, ignoreCase = true) ||
                    item.session.sessionCode.contains(q, ignoreCase = true) ||
                    item.session.sessionDate.contains(q, ignoreCase = true)
                val matchStatus = historyStatusFilter == null || item.canonicalStatus == historyStatusFilter
                val matchPeriod = PosyanduSessionManager.matchesPeriodFilter(
                    item.session.sessionDate,
                    historyPeriodFilter,
                    now,
                )
                matchQ && matchStatus && matchPeriod
            }
        }
}

class PosyanduSessionViewModel(
    private val hostSessionManager: PosyanduSessionManager,
    private val clientSessionRepository: ClientSessionRepository,
    private val localSessionStore: ClientUserSessionStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PosyanduSessionUiState(
            activeUserSession = localSessionStore.load(),
        ),
    )
    val uiState: StateFlow<PosyanduSessionUiState> = _uiState.asStateFlow()

    private var hostSessionsObserverJob: Job? = null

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
            reloadAll()
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    fun updateSearchQuery(value: String) {
        _uiState.update { it.copy(searchQuery = value) }
    }

    fun updateStatusFilter(status: String?) {
        _uiState.update { it.copy(statusFilter = status) }
    }

    fun updatePeriodFilter(period: SessionPeriodFilter) {
        _uiState.update { it.copy(periodFilter = period) }
    }

    fun toggleAssignedToMeOnly() {
        _uiState.update { it.copy(assignedToMeOnly = !it.assignedToMeOnly) }
    }

    fun updateHistorySearchQuery(value: String) {
        _uiState.update { it.copy(historySearchQuery = value) }
    }

    fun updateHistoryStatusFilter(status: String?) {
        _uiState.update { it.copy(historyStatusFilter = status) }
    }

    fun updateHistoryPeriodFilter(period: SessionPeriodFilter) {
        _uiState.update { it.copy(historyPeriodFilter = period) }
    }

    fun reloadAll() {
        val state = _uiState.value
        val session = state.activeUserSession
        if (session == null) {
            stopHostObserver()
            _uiState.update {
                it.copy(
                    allSessions = emptyList(),
                    activeOpenSession = null,
                    selectedSessionDetail = null,
                    selectedSessionAuditLogs = emptyList(),
                    assignableCadres = emptyList(),
                )
            }
            return
        }

        if (state.currentDeviceMode == DeviceMode.CLIENT) {
            stopHostObserver()
            refreshClientSessions()
        } else {
            startHostObserver(session.userId)
            refreshHostSessionsNow()
        }
    }

    fun loadAssignableCadres() {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientSessionRepository.fetchAssignableCadres()) {
                    is RemoteCallOutcome.Success -> _uiState.update { it.copy(assignableCadres = res.data) }
                    is RemoteCallOutcome.Error -> Unit
                }
            } else {
                runCatching {
                    hostSessionManager.getAssignableUsers(token)
                }.onSuccess { list ->
                    _uiState.update { it.copy(assignableCadres = list) }
                }
            }
        }
    }

    fun loadSessionDetail(sessionId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val detailRes = clientSessionRepository.fetchSessionDetail(sessionId)) {
                    is RemoteCallOutcome.Success -> {
                        _uiState.update {
                            it.copy(isLoading = false, selectedSessionDetail = detailRes.data)
                        }
                        if (state.canViewHistory) {
                            when (val logRes = clientSessionRepository.fetchSessionAuditLogs(sessionId)) {
                                is RemoteCallOutcome.Success -> {
                                    _uiState.update { it.copy(selectedSessionAuditLogs = logRes.data) }
                                }
                                is RemoteCallOutcome.Error -> {
                                    _uiState.update { it.copy(selectedSessionAuditLogs = emptyList()) }
                                }
                            }
                        } else {
                            _uiState.update { it.copy(selectedSessionAuditLogs = emptyList()) }
                        }
                    }

                    is RemoteCallOutcome.Error -> {
                        _uiState.update {
                            it.copy(isLoading = false, errorMessage = detailRes.message)
                        }
                    }
                }
            } else {
                try {
                    val detail = hostSessionManager.getSessionDetail(token, sessionId)
                    val logs = if (state.canViewHistory) {
                        runCatching { hostSessionManager.getSessionAuditLogs(token, sessionId) }
                            .getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            selectedSessionDetail = detail,
                            selectedSessionAuditLogs = logs,
                        )
                    }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = ex.message ?: "Gagal memuat detail sesi.",
                        )
                    }
                }
            }
        }
    }

    fun createSession(
        request: CreateSessionRequest,
        onCreated: (SessionDetailSummary) -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "Silakan masuk dengan akun kader terlebih dahulu.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientSessionRepository.createSession(request)) {
                    is RemoteCallOutcome.Success -> {
                        refreshClientSessions()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                selectedSessionDetail = res.data,
                                statusMessage = "Draf sesi '${res.data.session.title}' berhasil dibuat di Host.",
                            )
                        }
                        onCreated(res.data)
                    }

                    is RemoteCallOutcome.Error -> {
                        _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                    }
                }
            } else {
                try {
                    val created = hostSessionManager.createSession(token, request)
                    refreshHostSessionsNow()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            selectedSessionDetail = created,
                            statusMessage = "Draf sesi '${created.session.title}' berhasil dibuat.",
                        )
                    }
                    onCreated(created)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal membuat sesi baru.")
                    }
                }
            }
        }
    }

    fun updateSession(
        sessionId: String,
        request: UpdateSessionRequest,
        onUpdated: (SessionDetailSummary) -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "Sesi login kader tidak ditemukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientSessionRepository.updateSession(sessionId, request)) {
                    is RemoteCallOutcome.Success -> {
                        refreshClientSessions()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                selectedSessionDetail = res.data,
                                statusMessage = "Perubahan sesi '${res.data.session.title}' disimpan di Host.",
                            )
                        }
                        onUpdated(res.data)
                    }

                    is RemoteCallOutcome.Error -> {
                        _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                    }
                }
            } else {
                try {
                    val updated = hostSessionManager.updateSession(token, sessionId, request)
                    refreshHostSessionsNow()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            selectedSessionDetail = updated,
                            statusMessage = "Informasi sesi '${updated.session.title}' berhasil diperbarui.",
                        )
                    }
                    onUpdated(updated)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal memperbarui sesi.")
                    }
                }
            }
        }
    }

    fun openSession(sessionId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientSessionRepository.openSession(sessionId)) {
                    is RemoteCallOutcome.Success -> {
                        refreshClientSessions()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                selectedSessionDetail = res.data,
                                statusMessage = "Sesi '${res.data.session.title}' sekarang Berlangsung (Terbuka).",
                            )
                        }
                        loadSessionDetail(sessionId)
                    }

                    is RemoteCallOutcome.Error -> {
                        _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                    }
                }
            } else {
                try {
                    val opened = hostSessionManager.openSession(token, sessionId)
                    refreshHostSessionsNow()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            selectedSessionDetail = opened,
                            statusMessage = "Sesi '${opened.session.title}' sekarang Berlangsung (Terbuka).",
                        )
                    }
                    loadSessionDetail(sessionId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal membuka sesi.")
                    }
                }
            }
        }
    }

    fun closeSession(sessionId: String, closingNote: String?) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientSessionRepository.closeSession(sessionId, closingNote)) {
                    is RemoteCallOutcome.Success -> {
                        refreshClientSessions()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                selectedSessionDetail = res.data,
                                statusMessage = "Sesi '${res.data.session.title}' telah ditutup dengan aman.",
                            )
                        }
                        loadSessionDetail(sessionId)
                    }

                    is RemoteCallOutcome.Error -> {
                        _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                    }
                }
            } else {
                try {
                    val closed = hostSessionManager.closeSession(token, sessionId, closingNote)
                    refreshHostSessionsNow()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            selectedSessionDetail = closed,
                            statusMessage = "Sesi '${closed.session.title}' telah ditutup dan tercatat di riwayat.",
                        )
                    }
                    loadSessionDetail(sessionId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal menutup sesi.")
                    }
                }
            }
        }
    }

    fun cancelSession(sessionId: String, cancellationReason: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientSessionRepository.cancelSession(sessionId, cancellationReason)) {
                    is RemoteCallOutcome.Success -> {
                        refreshClientSessions()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                selectedSessionDetail = res.data,
                                statusMessage = "Sesi '${res.data.session.title}' dibatalkan tanpa menghapus data historis.",
                            )
                        }
                        loadSessionDetail(sessionId)
                    }

                    is RemoteCallOutcome.Error -> {
                        _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                    }
                }
            } else {
                try {
                    val cancelled = hostSessionManager.cancelSession(token, sessionId, cancellationReason)
                    refreshHostSessionsNow()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            selectedSessionDetail = cancelled,
                            statusMessage = "Sesi '${cancelled.session.title}' telah dibatalkan.",
                        )
                    }
                    loadSessionDetail(sessionId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal membatalkan sesi.")
                    }
                }
            }
        }
    }

    fun assignCadre(
        sessionId: String,
        targetUserId: String,
        assignmentRole: String,
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientSessionRepository.assignCadre(sessionId, targetUserId, assignmentRole)) {
                    is RemoteCallOutcome.Success -> {
                        refreshClientSessions()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                selectedSessionDetail = res.data,
                                statusMessage = "Penugasan kader berhasil diperbarui.",
                            )
                        }
                        loadSessionDetail(sessionId)
                    }

                    is RemoteCallOutcome.Error -> {
                        _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                    }
                }
            } else {
                try {
                    val updated = hostSessionManager.assignCadre(token, sessionId, targetUserId, assignmentRole)
                    refreshHostSessionsNow()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            selectedSessionDetail = updated,
                            statusMessage = "Penugasan kader pada sesi berhasil disimpan.",
                        )
                    }
                    loadSessionDetail(sessionId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal menugaskan kader.")
                    }
                }
            }
        }
    }

    fun removeCadre(sessionId: String, targetUserId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientSessionRepository.removeCadre(sessionId, targetUserId)) {
                    is RemoteCallOutcome.Success -> {
                        refreshClientSessions()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                selectedSessionDetail = res.data,
                                statusMessage = "Penugasan kader telah dilepas dari sesi.",
                            )
                        }
                        loadSessionDetail(sessionId)
                    }

                    is RemoteCallOutcome.Error -> {
                        _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                    }
                }
            } else {
                try {
                    val updated = hostSessionManager.removeCadre(token, sessionId, targetUserId)
                    refreshHostSessionsNow()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            selectedSessionDetail = updated,
                            statusMessage = "Penugasan kader telah dilepas dari sesi.",
                        )
                    }
                    loadSessionDetail(sessionId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal menghapus penugasan kader.")
                    }
                }
            }
        }
    }

    private fun refreshHostSessionsNow() {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        if (!state.canViewSessions) return
        viewModelScope.launch {
            try {
                val list = hostSessionManager.listSessions(token, SessionFilterQuery())
                val active = list.firstOrNull { it.canonicalStatus == DatabaseConstants.SessionStatus.OPEN }
                _uiState.update {
                    it.copy(
                        allSessions = list,
                        activeOpenSession = active,
                    )
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun refreshClientSessions() {
        val state = _uiState.value
        if (!state.canViewSessions) {
            _uiState.update { it.copy(allSessions = emptyList(), activeOpenSession = null) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = clientSessionRepository.fetchSessions(SessionFilterQuery(), historyOnly = false)) {
                is RemoteCallOutcome.Success -> {
                    val active = res.data.firstOrNull { it.canonicalStatus == DatabaseConstants.SessionStatus.OPEN }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            allSessions = res.data,
                            activeOpenSession = active,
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
        }
    }

    private fun startHostObserver(currentUserId: String) {
        hostSessionsObserverJob?.cancel()
        hostSessionsObserverJob = viewModelScope.launch {
            hostSessionManager.observeSessions(currentUserId)
                .catch { }
                .collect { sessions ->
                    if (_uiState.value.canViewSessions) {
                        val active = sessions.firstOrNull {
                            it.canonicalStatus == DatabaseConstants.SessionStatus.OPEN
                        }
                        _uiState.update {
                            it.copy(
                                allSessions = sessions,
                                activeOpenSession = active,
                            )
                        }
                    } else {
                        _uiState.update { it.copy(allSessions = emptyList(), activeOpenSession = null) }
                    }
                }
        }
    }

    private fun stopHostObserver() {
        hostSessionsObserverJob?.cancel()
        hostSessionsObserverJob = null
    }

    override fun onCleared() {
        stopHostObserver()
        super.onCleared()
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appCtx = context.applicationContext
                    val hostManager = LocalHostServerManager.getInstance(appCtx)
                    return PosyanduSessionViewModel(
                        hostSessionManager = hostManager.sessionManager,
                        clientSessionRepository = ClientSessionRepository(appCtx),
                        localSessionStore = ClientUserSessionStore(appCtx),
                    ) as T
                }
            }
    }
}
