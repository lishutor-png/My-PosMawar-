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
import com.example.core.operations.ClientOperationalRepository
import com.example.core.operations.CloseSessionWithReviewRequest
import com.example.core.operations.CompleteVisitRequest
import com.example.core.operations.CorrectClosedSessionRequest
import com.example.core.operations.CorrectCompletedVisitRequest
import com.example.core.operations.OperationalRemoteOutcome
import com.example.core.operations.RecordStageExceptionRequest
import com.example.core.operations.SessionClosingReviewBundle
import com.example.core.operations.SessionOperationalSummaryBundle
import com.example.core.operations.VisitCompletionAndSessionSummaryManager
import com.example.core.operations.VisitCompletionChecklistSummary
import com.example.core.operations.VisitOperationalSummaryBundle
import com.example.core.session.SessionConflictException
import com.example.core.visit.VisitConflictException
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OperationalUiState(
    val currentDeviceMode: DeviceMode = DeviceMode.UNCONFIGURED,
    val activeUserSession: ActiveUserSessionSnapshot? = null,
    // Checklist & Penyelesaian Kunjungan
    val isLoadingChecklist: Boolean = false,
    val checklist: VisitCompletionChecklistSummary? = null,
    val completionDecisionInput: String = DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE,
    val completionNoteInput: String = "",
    val completionIdempotencyKey: String = "",
    // Ringkasan Kunjungan Individu
    val isLoadingVisitSummary: Boolean = false,
    val visitSummary: VisitOperationalSummaryBundle? = null,
    // Rekap Operasional Sesi
    val isLoadingSessionSummary: Boolean = false,
    val sessionSummary: SessionOperationalSummaryBundle? = null,
    // Tinjauan Penutupan Sesi
    val isLoadingClosingReview: Boolean = false,
    val closingReview: SessionClosingReviewBundle? = null,
    val closingNoteInput: String = "",
    val closingIdempotencyKey: String = "",
    // Status umum
    val isSubmitting: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val conflictDialogMessage: String? = null,
) {
    fun hasPermission(permission: PosMawarPermission): Boolean =
        activeUserSession?.hasPermission(permission) == true

    val canViewVisits: Boolean get() = hasPermission(PosMawarPermission.VISITS_VIEW)
    val canCompleteVisit: Boolean get() = hasPermission(PosMawarPermission.VISITS_COMPLETE)
    val canViewVisitSummary: Boolean get() = hasPermission(PosMawarPermission.VISITS_VIEW_SUMMARY)
    val canCorrectCompletedVisit: Boolean get() = hasPermission(PosMawarPermission.VISITS_CORRECT_COMPLETED)
    val canViewSessionOperationalSummary: Boolean
        get() = hasPermission(PosMawarPermission.SESSIONS_VIEW_OPERATIONAL_SUMMARY)
    val canCloseSessionWithReview: Boolean
        get() = hasPermission(PosMawarPermission.SESSIONS_CLOSE) ||
            hasPermission(PosMawarPermission.SESSIONS_CLOSE_REVIEW)
    val canCorrectClosedSession: Boolean
        get() = hasPermission(PosMawarPermission.SESSIONS_CLOSE_REVIEW) &&
            hasPermission(PosMawarPermission.SESSIONS_EDIT)
    val canViewFollowUps: Boolean get() = hasPermission(PosMawarPermission.FOLLOWUPS_VIEW)
    val canViewReferrals: Boolean get() = hasPermission(PosMawarPermission.REFERRALS_VIEW)
}

class OperationalViewModel(
    private val hostOperationalManager: VisitCompletionAndSessionSummaryManager,
    private val clientRepository: ClientOperationalRepository,
    private val localSessionStore: ClientUserSessionStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        OperationalUiState(activeUserSession = localSessionStore.load()),
    )
    val uiState: StateFlow<OperationalUiState> = _uiState.asStateFlow()

    fun syncEnvironment(mode: DeviceMode, userSession: ActiveUserSessionSnapshot?) {
        _uiState.update {
            it.copy(
                currentDeviceMode = mode,
                activeUserSession = userSession,
            )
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

    fun updateCompletionDecision(decision: String) {
        _uiState.update { it.copy(completionDecisionInput = decision) }
    }

    fun updateCompletionNote(note: String) {
        _uiState.update { it.copy(completionNoteInput = note) }
    }

    fun updateClosingNote(note: String) {
        _uiState.update { it.copy(closingNoteInput = note) }
    }

    fun loadVisitCompletionChecklist(visitId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingChecklist = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingChecklist = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.getVisitCompletionChecklist(visitId)) {
                    is OperationalRemoteOutcome.Success -> applyLoadedChecklist(res.data)
                    is OperationalRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingChecklist = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val data = hostOperationalManager.getVisitCompletionChecklist(token, visitId)
                    applyLoadedChecklist(data)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingChecklist = false, errorMessage = ex.message ?: "Gagal memuat checklist penyelesaian.")
                    }
                }
            }
        }
    }

    private fun applyLoadedChecklist(checklist: VisitCompletionChecklistSummary) {
        val suggestedDecision = if (!checklist.completionDecision.isNullOrBlank()) {
            checklist.completionDecision
        } else if (checklist.stages.any { it.stageDisposition == DatabaseConstants.VisitStageDisposition.SKIPPED_WITH_REASON || it.stageDisposition == DatabaseConstants.VisitStageDisposition.NOT_REQUIRED }) {
            DatabaseConstants.VisitCompletionDecision.COMPLETED_WITH_EXCEPTION
        } else {
            DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE
        }
        _uiState.update {
            it.copy(
                isLoadingChecklist = false,
                checklist = checklist,
                completionDecisionInput = suggestedDecision,
                completionNoteInput = checklist.completionNote ?: "",
                completionIdempotencyKey = if (it.completionIdempotencyKey.isBlank() || it.checklist?.visitId != checklist.visitId) {
                    IdGenerator.newPermanentId("idemp_vcomp")
                } else {
                    it.completionIdempotencyKey
                },
            )
        }
    }

    fun recordStageException(
        visitId: String,
        stationCode: String,
        exceptionCode: String,
        reason: String,
        onSuccess: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "Login kader diperlukan.") }
            return
        }
        val req = RecordStageExceptionRequest(
            stationCode = stationCode,
            exceptionCode = exceptionCode,
            reason = reason,
            expectedVersion = state.checklist?.takeIf { it.visitId == visitId }?.visitVersion,
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null, conflictDialogMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.recordStageException(visitId, req)) {
                    is OperationalRemoteOutcome.Success -> {
                        applyLoadedChecklist(res.data)
                        _uiState.update {
                            it.copy(isSubmitting = false, statusMessage = "Pengecualian tahap $stationCode berhasil dicatat.")
                        }
                        onSuccess()
                    }
                    is OperationalRemoteOutcome.Error -> handleRemoteMutationError(res)
                }
            } else {
                try {
                    val updated = hostOperationalManager.recordStageException(token, visitId, req)
                    applyLoadedChecklist(updated)
                    _uiState.update {
                        it.copy(isSubmitting = false, statusMessage = "Pengecualian tahap $stationCode berhasil dicatat.")
                    }
                    onSuccess()
                } catch (ex: Exception) {
                    handleLocalMutationError(ex)
                }
            }
        }
    }

    fun completeVisit(
        visitId: String,
        onSuccess: (VisitCompletionChecklistSummary) -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "Login kader diperlukan.") }
            return
        }
        val key = state.completionIdempotencyKey.ifBlank { IdGenerator.newPermanentId("idemp_vcomp") }
        val req = CompleteVisitRequest(
            completionDecision = state.completionDecisionInput,
            completionNote = state.completionNoteInput.trim().takeIf { it.isNotEmpty() },
            idempotencyKey = key,
            expectedVersion = state.checklist?.takeIf { it.visitId == visitId }?.visitVersion,
        )
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    completionIdempotencyKey = key,
                    errorMessage = null,
                    statusMessage = null,
                    conflictDialogMessage = null,
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.completeVisit(visitId, req)) {
                    is OperationalRemoteOutcome.Success -> {
                        applyLoadedChecklist(res.data)
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                completionIdempotencyKey = "",
                                statusMessage = "Kunjungan peserta berhasil diselesaikan.",
                            )
                        }
                        onSuccess(res.data)
                    }
                    is OperationalRemoteOutcome.Error -> handleRemoteMutationError(res)
                }
            } else {
                try {
                    val completed = hostOperationalManager.completeVisit(token, visitId, req)
                    applyLoadedChecklist(completed)
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            completionIdempotencyKey = "",
                            statusMessage = "Kunjungan peserta berhasil diselesaikan.",
                        )
                    }
                    onSuccess(completed)
                } catch (ex: Exception) {
                    handleLocalMutationError(ex)
                }
            }
        }
    }

    fun correctCompletedVisit(
        visitId: String,
        action: String,
        reason: String,
        completionNote: String?,
        targetStage: String?,
        onSuccess: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "Login kader diperlukan.") }
            return
        }
        val req = CorrectCompletedVisitRequest(
            action = action,
            reason = reason,
            completionNote = completionNote?.trim()?.takeIf { it.isNotEmpty() },
            targetStage = targetStage?.trim()?.takeIf { it.isNotEmpty() },
            expectedVersion = state.checklist?.takeIf { it.visitId == visitId }?.visitVersion,
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null, conflictDialogMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.correctCompletedVisit(visitId, req)) {
                    is OperationalRemoteOutcome.Success -> {
                        applyLoadedChecklist(res.data)
                        _uiState.update {
                            it.copy(isSubmitting = false, statusMessage = "Koreksi resmi kunjungan berhasil dicatat dan diaudit.")
                        }
                        onSuccess()
                    }
                    is OperationalRemoteOutcome.Error -> handleRemoteMutationError(res)
                }
            } else {
                try {
                    val updated = hostOperationalManager.correctCompletedVisit(token, visitId, req)
                    applyLoadedChecklist(updated)
                    _uiState.update {
                        it.copy(isSubmitting = false, statusMessage = "Koreksi resmi kunjungan berhasil dicatat dan diaudit.")
                    }
                    onSuccess()
                } catch (ex: Exception) {
                    handleLocalMutationError(ex)
                }
            }
        }
    }

    fun loadVisitSummary(visitId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingVisitSummary = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingVisitSummary = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.getVisitOperationalSummary(visitId)) {
                    is OperationalRemoteOutcome.Success -> _uiState.update {
                        it.copy(isLoadingVisitSummary = false, visitSummary = res.data)
                    }
                    is OperationalRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingVisitSummary = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val summary = hostOperationalManager.getVisitOperationalSummary(token, visitId)
                    _uiState.update { it.copy(isLoadingVisitSummary = false, visitSummary = summary) }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingVisitSummary = false, errorMessage = ex.message ?: "Gagal memuat ringkasan kunjungan.")
                    }
                }
            }
        }
    }

    fun loadSessionOperationalSummary(sessionId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingSessionSummary = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSessionSummary = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.getSessionOperationalSummary(sessionId)) {
                    is OperationalRemoteOutcome.Success -> _uiState.update {
                        it.copy(isLoadingSessionSummary = false, sessionSummary = res.data)
                    }
                    is OperationalRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingSessionSummary = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val summary = hostOperationalManager.getSessionOperationalSummary(token, sessionId)
                    _uiState.update { it.copy(isLoadingSessionSummary = false, sessionSummary = summary) }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingSessionSummary = false, errorMessage = ex.message ?: "Gagal memuat rekap operasional sesi.")
                    }
                }
            }
        }
    }

    fun loadSessionClosingReview(sessionId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingClosingReview = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingClosingReview = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.getSessionClosingReview(sessionId)) {
                    is OperationalRemoteOutcome.Success -> applyLoadedClosingReview(res.data)
                    is OperationalRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingClosingReview = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val review = hostOperationalManager.getSessionClosingReview(token, sessionId)
                    applyLoadedClosingReview(review)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingClosingReview = false, errorMessage = ex.message ?: "Gagal memuat tinjauan penutupan sesi.")
                    }
                }
            }
        }
    }

    private fun applyLoadedClosingReview(review: SessionClosingReviewBundle) {
        _uiState.update {
            it.copy(
                isLoadingClosingReview = false,
                closingReview = review,
                sessionSummary = review.operationalSummary,
                closingNoteInput = review.operationalSummary.closingNote ?: it.closingNoteInput.takeIf { _ ->
                    it.closingReview?.operationalSummary?.sessionId == review.operationalSummary.sessionId
                }.orEmpty(),
                closingIdempotencyKey = if (it.closingIdempotencyKey.isBlank() ||
                    it.closingReview?.operationalSummary?.sessionId != review.operationalSummary.sessionId
                ) {
                    IdGenerator.newPermanentId("idemp_sclose")
                } else {
                    it.closingIdempotencyKey
                },
            )
        }
    }

    fun closeSessionWithReview(
        sessionId: String,
        onSuccess: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "Login kader diperlukan.") }
            return
        }
        val key = state.closingIdempotencyKey.ifBlank { IdGenerator.newPermanentId("idemp_sclose") }
        val req = CloseSessionWithReviewRequest(
            closingNote = state.closingNoteInput.trim().takeIf { it.isNotEmpty() },
            idempotencyKey = key,
            expectedVersion = state.closingReview?.operationalSummary?.takeIf { it.sessionId == sessionId }?.sessionVersion,
        )
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    closingIdempotencyKey = key,
                    errorMessage = null,
                    statusMessage = null,
                    conflictDialogMessage = null,
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.closeSessionWithReview(sessionId, req)) {
                    is OperationalRemoteOutcome.Success -> {
                        applyLoadedClosingReview(res.data)
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                closingIdempotencyKey = "",
                                statusMessage = "Sesi Posyandu berhasil ditutup secara resmi. Seluruh riwayat kunjungan & tindak lanjut tetap aman.",
                            )
                        }
                        onSuccess()
                    }
                    is OperationalRemoteOutcome.Error -> handleRemoteMutationError(res)
                }
            } else {
                try {
                    val updated = hostOperationalManager.closeSessionWithReview(token, sessionId, req)
                    applyLoadedClosingReview(updated)
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            closingIdempotencyKey = "",
                            statusMessage = "Sesi Posyandu berhasil ditutup secara resmi. Seluruh riwayat kunjungan & tindak lanjut tetap aman.",
                        )
                    }
                    onSuccess()
                } catch (ex: Exception) {
                    handleLocalMutationError(ex)
                }
            }
        }
    }

    fun correctClosedSession(
        sessionId: String,
        reason: String,
        closingNote: String?,
        onSuccess: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "Login kader diperlukan.") }
            return
        }
        val req = CorrectClosedSessionRequest(
            reason = reason,
            closingNote = closingNote?.trim()?.takeIf { it.isNotEmpty() },
            expectedVersion = state.closingReview?.operationalSummary?.takeIf { it.sessionId == sessionId }?.sessionVersion,
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null, conflictDialogMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.correctClosedSession(sessionId, req)) {
                    is OperationalRemoteOutcome.Success -> {
                        applyLoadedClosingReview(res.data)
                        _uiState.update {
                            it.copy(isSubmitting = false, statusMessage = "Koreksi catatan sesi tertutup berhasil disimpan dan diaudit.")
                        }
                        onSuccess()
                    }
                    is OperationalRemoteOutcome.Error -> handleRemoteMutationError(res)
                }
            } else {
                try {
                    val updated = hostOperationalManager.correctClosedSession(token, sessionId, req)
                    applyLoadedClosingReview(updated)
                    _uiState.update {
                        it.copy(isSubmitting = false, statusMessage = "Koreksi catatan sesi tertutup berhasil disimpan dan diaudit.")
                    }
                    onSuccess()
                } catch (ex: Exception) {
                    handleLocalMutationError(ex)
                }
            }
        }
    }

    private fun handleRemoteMutationError(err: OperationalRemoteOutcome.Error) {
        _uiState.update {
            it.copy(
                isSubmitting = false,
                errorMessage = err.message,
                conflictDialogMessage = if (err.httpStatusCode == 409) err.message else null,
            )
        }
    }

    private fun handleLocalMutationError(ex: Exception) {
        val isConflict = ex is VisitConflictException || ex is SessionConflictException
        _uiState.update {
            it.copy(
                isSubmitting = false,
                errorMessage = ex.message ?: "Terjadi kesalahan saat memproses data operasional.",
                conflictDialogMessage = if (isConflict) ex.message else null,
            )
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val appCtx = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val hostManager = LocalHostServerManager.getInstance(appCtx)
                    return OperationalViewModel(
                        hostOperationalManager = hostManager.operationalManager,
                        clientRepository = ClientOperationalRepository(appCtx),
                        localSessionStore = ClientUserSessionStore(appCtx),
                    ) as T
                }
            }
        }
    }
}
