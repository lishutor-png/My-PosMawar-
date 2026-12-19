package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.followup.ClientFollowUpRepository
import com.example.core.followup.FollowUpAssignPayload
import com.example.core.followup.FollowUpCancelPayload
import com.example.core.followup.FollowUpCategorySummary
import com.example.core.followup.FollowUpCategoryUpsertPayload
import com.example.core.followup.FollowUpCompletePayload
import com.example.core.followup.FollowUpCreatePayload
import com.example.core.followup.FollowUpDashboardSummary
import com.example.core.followup.FollowUpDetailBundle
import com.example.core.followup.FollowUpEditPayload
import com.example.core.followup.FollowUpFilterQuery
import com.example.core.followup.FollowUpFormContext
import com.example.core.followup.FollowUpManager
import com.example.core.followup.FollowUpRecordSummary
import com.example.core.followup.FollowUpRemoteOutcome
import com.example.core.followup.FollowUpSourcePreview
import com.example.core.followup.FollowUpStatusUpdatePayload
import com.example.core.followup.FollowUpValidationEngine
import com.example.core.followup.FollowUpValidationException
import com.example.core.followup.ParticipantFollowUpBundle
import com.example.core.followup.ReferralApprovePayload
import com.example.core.followup.ReferralCreatePayload
import com.example.core.followup.ReferralFormContext
import com.example.core.followup.ReferralRecordSummary
import com.example.core.followup.ReferralStatusUpdatePayload
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.model.DeviceMode
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FollowUpUiState(
    val currentDeviceMode: DeviceMode = DeviceMode.UNCONFIGURED,
    val activeUserSession: ActiveUserSessionSnapshot? = null,
    // Dashboard
    val isLoadingDashboard: Boolean = false,
    val dashboard: FollowUpDashboardSummary? = null,
    // Daftar & Filter Tindak Lanjut + Rujukan
    val isLoadingList: Boolean = false,
    val followUpList: List<FollowUpRecordSummary> = emptyList(),
    val referralsList: List<ReferralRecordSummary> = emptyList(),
    val categories: List<FollowUpCategorySummary> = emptyList(),
    val filter: FollowUpFilterQuery = FollowUpFilterQuery(),
    // Form Tindak Lanjut
    val isLoadingForm: Boolean = false,
    val formContext: FollowUpFormContext? = null,
    val editingFollowUpId: String? = null,
    val sourceTypeInput: String = DatabaseConstants.FollowUpSourceType.MANUAL,
    val sourceRecordIdInput: String? = null,
    val sourceMeasurementGroupIdInput: String? = null,
    val sourceExaminationIdInput: String? = null,
    val sourceServiceIdInput: String? = null,
    val categoryCodeInput: String = "",
    val activityTypeInput: String = DatabaseConstants.FollowUpActivityType.POSYANDU_MONITORING,
    val reasonInput: String = "",
    val descriptionInput: String = "",
    val priorityInput: String = DatabaseConstants.FollowUpPriority.NORMAL,
    val plannedDateInput: String = "",
    val assignedToUserIdInput: String? = null,
    val notesInput: String = "",
    val editNoteInput: String = "",
    val currentIdempotencyKey: String = "",
    // Detail Tindak Lanjut
    val isLoadingDetail: Boolean = false,
    val detailBundle: FollowUpDetailBundle? = null,
    // Form Rujukan
    val isLoadingReferralForm: Boolean = false,
    val referralFormContext: ReferralFormContext? = null,
    val referralReasonInput: String = "",
    val referralBasisFindingsInput: String = "",
    val referralDestinationInput: String = "",
    val referralDateInput: String = FollowUpValidationEngine.formatDateIso(System.currentTimeMillis()),
    val referralDocumentNumberInput: String = "",
    val referralDocumentNotesInput: String = "",
    val referralIdempotencyKey: String = "",
    // Detail Rujukan
    val isLoadingReferralDetail: Boolean = false,
    val referralDetail: ReferralRecordSummary? = null,
    // Riwayat Peserta
    val isLoadingParticipantBundle: Boolean = false,
    val participantBundle: ParticipantFollowUpBundle? = null,
    val participantHistoryFilter: FollowUpFilterQuery = FollowUpFilterQuery(),
    // Status & Error
    val isSubmitting: Boolean = false,
    val fieldErrors: Map<String, String> = emptyMap(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    fun hasPermission(permission: PosMawarPermission): Boolean =
        activeUserSession?.hasPermission(permission) == true

    val canViewFollowUps: Boolean get() = hasPermission(PosMawarPermission.FOLLOWUPS_VIEW)
    val canCreateFollowUp: Boolean get() = hasPermission(PosMawarPermission.FOLLOWUPS_CREATE)
    val canEditFollowUp: Boolean get() = hasPermission(PosMawarPermission.FOLLOWUPS_EDIT)
    val canAssignFollowUp: Boolean get() = hasPermission(PosMawarPermission.FOLLOWUPS_ASSIGN)
    val canUpdateFollowUpStatus: Boolean get() = hasPermission(PosMawarPermission.FOLLOWUPS_UPDATE_STATUS)
    val canCompleteFollowUp: Boolean get() = hasPermission(PosMawarPermission.FOLLOWUPS_COMPLETE)
    val canCancelFollowUp: Boolean get() = hasPermission(PosMawarPermission.FOLLOWUPS_CANCEL)
    val canViewFollowUpHistory: Boolean get() = hasPermission(PosMawarPermission.FOLLOWUPS_VIEW_HISTORY)
    val canViewReferrals: Boolean get() = hasPermission(PosMawarPermission.REFERRALS_VIEW)
    val canCreateReferral: Boolean get() = hasPermission(PosMawarPermission.REFERRALS_CREATE)
    val canApproveReferral: Boolean get() = hasPermission(PosMawarPermission.REFERRALS_APPROVE)
    val canUpdateReferralStatus: Boolean get() = hasPermission(PosMawarPermission.REFERRALS_UPDATE_STATUS)
}

class FollowUpViewModel(
    private val hostFollowUpManager: FollowUpManager,
    private val clientRepository: ClientFollowUpRepository,
    private val localSessionStore: ClientUserSessionStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        FollowUpUiState(activeUserSession = localSessionStore.load()),
    )
    val uiState: StateFlow<FollowUpUiState> = _uiState.asStateFlow()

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
                fieldErrors = emptyMap(),
            )
        }
    }

    fun loadDashboard() {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingDashboard = false, errorMessage = "Silakan masuk akun kader terlebih dahulu.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingDashboard = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                val dashRes = clientRepository.getDashboard()
                val catRes = clientRepository.getCategories(includeInactive = true)
                when (dashRes) {
                    is FollowUpRemoteOutcome.Success -> _uiState.update {
                        it.copy(
                            isLoadingDashboard = false,
                            dashboard = dashRes.data,
                            categories = (catRes as? FollowUpRemoteOutcome.Success)?.data ?: it.categories,
                        )
                    }
                    is FollowUpRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingDashboard = false, errorMessage = dashRes.message)
                    }
                }
            } else {
                try {
                    val dash = hostFollowUpManager.getDashboardSummary(token)
                    val cats = hostFollowUpManager.getCategories(token, includeInactive = true)
                    _uiState.update {
                        it.copy(
                            isLoadingDashboard = false,
                            dashboard = dash,
                            categories = cats,
                        )
                    }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingDashboard = false, errorMessage = ex.message ?: "Gagal memuat dashboard tindak lanjut.")
                    }
                }
            }
        }
    }

    fun updateListFilter(newFilter: FollowUpFilterQuery) {
        _uiState.update { it.copy(filter = newFilter) }
        loadList(newFilter)
    }

    fun loadList(filterOverride: FollowUpFilterQuery? = null) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingList = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        val activeFilter = filterOverride ?: state.filter
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingList = true, filter = activeFilter, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                val fuRes = clientRepository.listFollowUps(activeFilter)
                val refRes = if (state.canViewReferrals) clientRepository.listReferrals(searchQuery = activeFilter.searchQuery) else null
                val catRes = clientRepository.getCategories(includeInactive = false)
                when (fuRes) {
                    is FollowUpRemoteOutcome.Success -> _uiState.update {
                        it.copy(
                            isLoadingList = false,
                            followUpList = fuRes.data,
                            referralsList = (refRes as? FollowUpRemoteOutcome.Success)?.data ?: it.referralsList,
                            categories = (catRes as? FollowUpRemoteOutcome.Success)?.data ?: it.categories,
                        )
                    }
                    is FollowUpRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingList = false, errorMessage = fuRes.message)
                    }
                }
            } else {
                try {
                    val followUps = hostFollowUpManager.listFollowUps(token, activeFilter)
                    val referrals = if (state.canViewReferrals) {
                        hostFollowUpManager.listReferrals(token, searchQuery = activeFilter.searchQuery)
                    } else {
                        emptyList()
                    }
                    val cats = hostFollowUpManager.getCategories(token, includeInactive = false)
                    _uiState.update {
                        it.copy(
                            isLoadingList = false,
                            followUpList = followUps,
                            referralsList = referrals,
                            categories = cats,
                        )
                    }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingList = false, errorMessage = ex.message ?: "Gagal memuat daftar tindak lanjut.")
                    }
                }
            }
        }
    }

    fun saveCategory(
        categoryId: String?,
        payload: FollowUpCategoryUpsertPayload,
        onSaved: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                val res = if (categoryId.isNullOrBlank()) {
                    clientRepository.createCategory(payload)
                } else {
                    clientRepository.updateCategory(categoryId, payload)
                }
                when (res) {
                    is FollowUpRemoteOutcome.Success -> {
                        _uiState.update { it.copy(isSubmitting = false, statusMessage = "Kategori '${res.data.categoryName}' berhasil disimpan.") }
                        loadDashboard()
                        onSaved()
                    }
                    is FollowUpRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val saved = if (categoryId.isNullOrBlank()) {
                        hostFollowUpManager.createCategory(token, payload)
                    } else {
                        hostFollowUpManager.updateCategory(token, categoryId, payload)
                    }
                    _uiState.update { it.copy(isSubmitting = false, statusMessage = "Kategori '${saved.categoryName}' berhasil disimpan.") }
                    loadDashboard()
                    onSaved()
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun loadFollowUpForm(
        participantId: String?,
        visitId: String?,
        editFollowUpId: String? = null,
        initialSourceType: String? = null,
        initialSourceRecordId: String? = null,
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingForm = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingForm = true,
                    errorMessage = null,
                    statusMessage = null,
                    fieldErrors = emptyMap(),
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.loadFollowUpFormContext(participantId, visitId, editFollowUpId)) {
                    is FollowUpRemoteOutcome.Success -> applyLoadedFollowUpForm(res.data, editFollowUpId, initialSourceType, initialSourceRecordId)
                    is FollowUpRemoteOutcome.Error -> _uiState.update { it.copy(isLoadingForm = false, errorMessage = res.message) }
                }
            } else {
                try {
                    val ctx = hostFollowUpManager.loadFollowUpFormContext(
                        actorSessionToken = token,
                        participantId = participantId,
                        visitId = visitId,
                        editFollowUpId = editFollowUpId,
                    )
                    applyLoadedFollowUpForm(ctx, editFollowUpId, initialSourceType, initialSourceRecordId)
                } catch (ex: Exception) {
                    _uiState.update { it.copy(isLoadingForm = false, errorMessage = ex.message ?: "Gagal memuat formulir tindak lanjut.") }
                }
            }
        }
    }

    private fun applyLoadedFollowUpForm(
        ctx: FollowUpFormContext,
        editFollowUpId: String?,
        initialSourceType: String?,
        initialSourceRecordId: String?,
    ) {
        val existing = ctx.existingFollowUp
        val defaultCat = existing?.categoryCode ?: ctx.categories.firstOrNull()?.categoryCode.orEmpty()
        val matchedCat = ctx.categories.firstOrNull { it.categoryCode == defaultCat }
        val preview = if (existing == null && !initialSourceRecordId.isNullOrBlank()) {
            ctx.sourcePreviews.firstOrNull {
                it.sourceRecordId == initialSourceRecordId ||
                    it.sourceExaminationId == initialSourceRecordId ||
                    it.sourceServiceId == initialSourceRecordId ||
                    it.sourceMeasurementGroupId == initialSourceRecordId
            }
        } else {
            null
        }
        _uiState.update {
            it.copy(
                isLoadingForm = false,
                formContext = ctx,
                categories = ctx.categories,
                editingFollowUpId = existing?.followUpId ?: editFollowUpId,
                sourceTypeInput = existing?.sourceType
                    ?: preview?.sourceType
                    ?: initialSourceType?.takeIf { s -> DatabaseConstants.FollowUpSourceType.isValid(s) }
                    ?: DatabaseConstants.FollowUpSourceType.MANUAL,
                sourceRecordIdInput = existing?.sourceRecordId ?: preview?.sourceRecordId ?: initialSourceRecordId,
                sourceMeasurementGroupIdInput = existing?.sourceMeasurementGroupId ?: preview?.sourceMeasurementGroupId,
                sourceExaminationIdInput = existing?.sourceExaminationId ?: preview?.sourceExaminationId,
                sourceServiceIdInput = existing?.sourceServiceId ?: preview?.sourceServiceId,
                categoryCodeInput = defaultCat,
                activityTypeInput = existing?.activityType ?: matchedCat?.defaultActivityType ?: DatabaseConstants.FollowUpActivityType.POSYANDU_MONITORING,
                reasonInput = existing?.reason.orEmpty(),
                descriptionInput = existing?.description.orEmpty(),
                priorityInput = existing?.priority ?: DatabaseConstants.FollowUpPriority.NORMAL,
                plannedDateInput = existing?.plannedDate.orEmpty(),
                assignedToUserIdInput = existing?.assignedToUserId,
                notesInput = existing?.notes.orEmpty(),
                editNoteInput = "",
                currentIdempotencyKey = IdGenerator.newPermanentId("idem_fu"),
            )
        }
    }

    fun selectSourcePreview(preview: FollowUpSourcePreview?) {
        _uiState.update {
            if (preview == null) {
                it.copy(
                    sourceTypeInput = DatabaseConstants.FollowUpSourceType.MANUAL,
                    sourceRecordIdInput = null,
                    sourceMeasurementGroupIdInput = null,
                    sourceExaminationIdInput = null,
                    sourceServiceIdInput = null,
                )
            } else {
                it.copy(
                    sourceTypeInput = preview.sourceType,
                    sourceRecordIdInput = preview.sourceRecordId,
                    sourceMeasurementGroupIdInput = preview.sourceMeasurementGroupId,
                    sourceExaminationIdInput = preview.sourceExaminationId,
                    sourceServiceIdInput = preview.sourceServiceId,
                )
            }
        }
    }

    fun updateFollowUpFormFields(
        sourceType: String? = null,
        categoryCode: String? = null,
        activityType: String? = null,
        reason: String? = null,
        description: String? = null,
        priority: String? = null,
        plannedDate: String? = null,
        assignedToUserId: String? = _uiState.value.assignedToUserIdInput,
        notes: String? = null,
        editNote: String? = null,
    ) {
        _uiState.update { st ->
            val nextCat = categoryCode ?: st.categoryCodeInput
            val catMatch = if (categoryCode != null) {
                st.categories.firstOrNull { it.categoryCode == categoryCode }
            } else {
                null
            }
            st.copy(
                sourceTypeInput = sourceType ?: st.sourceTypeInput,
                categoryCodeInput = nextCat,
                activityTypeInput = activityType ?: catMatch?.defaultActivityType ?: st.activityTypeInput,
                reasonInput = reason ?: st.reasonInput,
                descriptionInput = description ?: st.descriptionInput,
                priorityInput = priority ?: st.priorityInput,
                plannedDateInput = plannedDate ?: st.plannedDateInput,
                assignedToUserIdInput = assignedToUserId,
                notesInput = notes ?: st.notesInput,
                editNoteInput = editNote ?: st.editNoteInput,
                fieldErrors = emptyMap(),
            )
        }
    }

    fun submitFollowUpForm(onSaved: (FollowUpRecordSummary) -> Unit) {
        val state = _uiState.value
        val ctx = state.formContext ?: return
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null, fieldErrors = emptyMap()) }
            val editId = state.editingFollowUpId
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                val res = if (editId.isNullOrBlank()) {
                    clientRepository.createFollowUp(
                        FollowUpCreatePayload(
                            participantId = ctx.participantId,
                            visitId = ctx.visitId,
                            sessionId = ctx.sessionId,
                            sourceType = state.sourceTypeInput,
                            sourceRecordId = state.sourceRecordIdInput,
                            sourceMeasurementGroupId = state.sourceMeasurementGroupIdInput,
                            sourceExaminationId = state.sourceExaminationIdInput,
                            sourceServiceId = state.sourceServiceIdInput,
                            categoryCode = state.categoryCodeInput,
                            activityType = state.activityTypeInput,
                            reason = state.reasonInput,
                            description = state.descriptionInput.takeIf { it.isNotBlank() },
                            priority = state.priorityInput,
                            plannedDate = state.plannedDateInput.takeIf { it.isNotBlank() },
                            assignedToUserId = state.assignedToUserIdInput?.takeIf { it.isNotBlank() },
                            notes = state.notesInput.takeIf { it.isNotBlank() },
                            idempotencyKey = state.currentIdempotencyKey.takeIf { it.isNotBlank() },
                        ),
                    )
                } else {
                    clientRepository.editFollowUp(
                        editId,
                        FollowUpEditPayload(
                            categoryCode = state.categoryCodeInput,
                            activityType = state.activityTypeInput,
                            reason = state.reasonInput,
                            description = state.descriptionInput.takeIf { it.isNotBlank() },
                            priority = state.priorityInput,
                            plannedDate = state.plannedDateInput.takeIf { it.isNotBlank() },
                            notes = state.notesInput.takeIf { it.isNotBlank() },
                            editNote = state.editNoteInput.takeIf { it.isNotBlank() },
                        ),
                    )
                }
                when (res) {
                    is FollowUpRemoteOutcome.Success -> {
                        _uiState.update { it.copy(isSubmitting = false, statusMessage = "Tindak lanjut berhasil disimpan.") }
                        onSaved(res.data)
                    }
                    is FollowUpRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val saved = if (editId.isNullOrBlank()) {
                        hostFollowUpManager.createFollowUp(
                            actorSessionToken = token,
                            payload = FollowUpCreatePayload(
                                participantId = ctx.participantId,
                                visitId = ctx.visitId,
                                sessionId = ctx.sessionId,
                                sourceType = state.sourceTypeInput,
                                sourceRecordId = state.sourceRecordIdInput,
                                sourceMeasurementGroupId = state.sourceMeasurementGroupIdInput,
                                sourceExaminationId = state.sourceExaminationIdInput,
                                sourceServiceId = state.sourceServiceIdInput,
                                categoryCode = state.categoryCodeInput,
                                activityType = state.activityTypeInput,
                                reason = state.reasonInput,
                                description = state.descriptionInput.takeIf { it.isNotBlank() },
                                priority = state.priorityInput,
                                plannedDate = state.plannedDateInput.takeIf { it.isNotBlank() },
                                assignedToUserId = state.assignedToUserIdInput?.takeIf { it.isNotBlank() },
                                notes = state.notesInput.takeIf { it.isNotBlank() },
                                idempotencyKey = state.currentIdempotencyKey.takeIf { it.isNotBlank() },
                            ),
                        )
                    } else {
                        hostFollowUpManager.editFollowUp(
                            actorSessionToken = token,
                            followUpId = editId,
                            payload = FollowUpEditPayload(
                                categoryCode = state.categoryCodeInput,
                                activityType = state.activityTypeInput,
                                reason = state.reasonInput,
                                description = state.descriptionInput.takeIf { it.isNotBlank() },
                                priority = state.priorityInput,
                                plannedDate = state.plannedDateInput.takeIf { it.isNotBlank() },
                                notes = state.notesInput.takeIf { it.isNotBlank() },
                                editNote = state.editNoteInput.takeIf { it.isNotBlank() },
                            ),
                        )
                    }
                    _uiState.update { it.copy(isSubmitting = false, statusMessage = "Tindak lanjut berhasil disimpan.") }
                    onSaved(saved)
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun loadFollowUpDetail(followUpId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingDetail = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingDetail = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.getFollowUpDetail(followUpId)) {
                    is FollowUpRemoteOutcome.Success -> _uiState.update { it.copy(isLoadingDetail = false, detailBundle = res.data) }
                    is FollowUpRemoteOutcome.Error -> _uiState.update { it.copy(isLoadingDetail = false, errorMessage = res.message) }
                }
            } else {
                try {
                    val bundle = hostFollowUpManager.getFollowUpDetail(token, followUpId)
                    _uiState.update { it.copy(isLoadingDetail = false, detailBundle = bundle) }
                } catch (ex: Exception) {
                    _uiState.update { it.copy(isLoadingDetail = false, errorMessage = ex.message ?: "Gagal memuat detail tindak lanjut.") }
                }
            }
        }
    }

    fun assignFollowUp(
        followUpId: String,
        payload: FollowUpAssignPayload,
        onDone: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.assignFollowUp(followUpId, payload)) {
                    is FollowUpRemoteOutcome.Success -> {
                        _uiState.update { it.copy(isSubmitting = false, statusMessage = "Penanggung jawab tindak lanjut diperbarui.") }
                        loadFollowUpDetail(followUpId)
                        onDone()
                    }
                    is FollowUpRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    hostFollowUpManager.assignFollowUp(token, followUpId, payload)
                    _uiState.update { it.copy(isSubmitting = false, statusMessage = "Penanggung jawab tindak lanjut diperbarui.") }
                    loadFollowUpDetail(followUpId)
                    onDone()
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun updateFollowUpStatus(
        followUpId: String,
        payload: FollowUpStatusUpdatePayload,
        onDone: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.updateFollowUpStatus(followUpId, payload)) {
                    is FollowUpRemoteOutcome.Success -> {
                        _uiState.update { it.copy(isSubmitting = false, statusMessage = "Status tindak lanjut diperbarui ke ${res.data.statusLabel}.") }
                        loadFollowUpDetail(followUpId)
                        onDone()
                    }
                    is FollowUpRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val updated = hostFollowUpManager.updateFollowUpStatus(token, followUpId, payload)
                    _uiState.update { it.copy(isSubmitting = false, statusMessage = "Status tindak lanjut diperbarui ke ${updated.statusLabel}.") }
                    loadFollowUpDetail(followUpId)
                    onDone()
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun completeFollowUp(
        followUpId: String,
        payload: FollowUpCompletePayload,
        onDone: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.completeFollowUp(followUpId, payload)) {
                    is FollowUpRemoteOutcome.Success -> {
                        _uiState.update { it.copy(isSubmitting = false, statusMessage = "Tindak lanjut berhasil diselesaikan.") }
                        loadFollowUpDetail(followUpId)
                        onDone()
                    }
                    is FollowUpRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    hostFollowUpManager.completeFollowUp(token, followUpId, payload)
                    _uiState.update { it.copy(isSubmitting = false, statusMessage = "Tindak lanjut berhasil diselesaikan.") }
                    loadFollowUpDetail(followUpId)
                    onDone()
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun cancelFollowUp(
        followUpId: String,
        reason: String,
        onDone: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.cancelFollowUp(followUpId, reason)) {
                    is FollowUpRemoteOutcome.Success -> {
                        _uiState.update { it.copy(isSubmitting = false, statusMessage = "Tindak lanjut dibatalkan.") }
                        loadFollowUpDetail(followUpId)
                        onDone()
                    }
                    is FollowUpRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    hostFollowUpManager.cancelFollowUp(token, followUpId, FollowUpCancelPayload(reason))
                    _uiState.update { it.copy(isSubmitting = false, statusMessage = "Tindak lanjut dibatalkan.") }
                    loadFollowUpDetail(followUpId)
                    onDone()
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun loadReferralForm(
        participantId: String?,
        followUpId: String? = null,
        visitId: String? = null,
        sourceExaminationId: String? = null,
        sourceServiceId: String? = null,
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingReferralForm = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingReferralForm = true, errorMessage = null, statusMessage = null, fieldErrors = emptyMap()) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.loadReferralFormContext(participantId, followUpId, visitId, sourceExaminationId, sourceServiceId)) {
                    is FollowUpRemoteOutcome.Success -> applyLoadedReferralForm(res.data)
                    is FollowUpRemoteOutcome.Error -> _uiState.update { it.copy(isLoadingReferralForm = false, errorMessage = res.message) }
                }
            } else {
                try {
                    val ctx = hostFollowUpManager.loadReferralFormContext(
                        actorSessionToken = token,
                        participantId = participantId,
                        followUpId = followUpId,
                        visitId = visitId,
                        sourceExaminationId = sourceExaminationId,
                        sourceServiceId = sourceServiceId,
                    )
                    applyLoadedReferralForm(ctx)
                } catch (ex: Exception) {
                    _uiState.update { it.copy(isLoadingReferralForm = false, errorMessage = ex.message ?: "Gagal memuat formulir rujukan.") }
                }
            }
        }
    }

    private fun applyLoadedReferralForm(ctx: ReferralFormContext) {
        _uiState.update {
            it.copy(
                isLoadingReferralForm = false,
                referralFormContext = ctx,
                referralReasonInput = "",
                referralBasisFindingsInput = ctx.defaultBasisFindings.orEmpty(),
                referralDestinationInput = "",
                referralDateInput = FollowUpValidationEngine.formatDateIso(System.currentTimeMillis()),
                referralDocumentNumberInput = "",
                referralDocumentNotesInput = "",
                referralIdempotencyKey = IdGenerator.newPermanentId("idem_ref"),
            )
        }
    }

    fun updateReferralFormFields(
        reason: String? = null,
        basisFindings: String? = null,
        destinationFacility: String? = null,
        referralDate: String? = null,
        documentNumber: String? = null,
        documentNotes: String? = null,
    ) {
        _uiState.update {
            it.copy(
                referralReasonInput = reason ?: it.referralReasonInput,
                referralBasisFindingsInput = basisFindings ?: it.referralBasisFindingsInput,
                referralDestinationInput = destinationFacility ?: it.referralDestinationInput,
                referralDateInput = referralDate ?: it.referralDateInput,
                referralDocumentNumberInput = documentNumber ?: it.referralDocumentNumberInput,
                referralDocumentNotesInput = documentNotes ?: it.referralDocumentNotesInput,
                fieldErrors = emptyMap(),
            )
        }
    }

    fun submitReferralForm(onSaved: (ReferralRecordSummary) -> Unit) {
        val state = _uiState.value
        val ctx = state.referralFormContext ?: return
        val token = state.activeUserSession?.sessionToken ?: return
        val payload = ReferralCreatePayload(
            participantId = ctx.participantId,
            followUpId = ctx.followUpId,
            visitId = ctx.visitId,
            sessionId = ctx.sessionId,
            sourceExaminationId = ctx.sourceExaminationId,
            sourceServiceId = ctx.sourceServiceId,
            referralReason = state.referralReasonInput,
            basisFindings = state.referralBasisFindingsInput.takeIf { it.isNotBlank() },
            destinationFacility = state.referralDestinationInput,
            referralDate = state.referralDateInput,
            documentNumber = state.referralDocumentNumberInput.takeIf { it.isNotBlank() },
            documentNotes = state.referralDocumentNotesInput.takeIf { it.isNotBlank() },
            idempotencyKey = state.referralIdempotencyKey.takeIf { it.isNotBlank() },
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null, fieldErrors = emptyMap()) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.createReferral(payload)) {
                    is FollowUpRemoteOutcome.Success -> {
                        _uiState.update { it.copy(isSubmitting = false, statusMessage = "Data rujukan berhasil dicatat.") }
                        onSaved(res.data)
                    }
                    is FollowUpRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val saved = hostFollowUpManager.createReferral(token, payload)
                    _uiState.update { it.copy(isSubmitting = false, statusMessage = "Data rujukan berhasil dicatat.") }
                    onSaved(saved)
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun loadReferralDetail(referralId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingReferralDetail = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingReferralDetail = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.getReferralDetail(referralId)) {
                    is FollowUpRemoteOutcome.Success -> _uiState.update { it.copy(isLoadingReferralDetail = false, referralDetail = res.data) }
                    is FollowUpRemoteOutcome.Error -> _uiState.update { it.copy(isLoadingReferralDetail = false, errorMessage = res.message) }
                }
            } else {
                try {
                    val detail = hostFollowUpManager.getReferralDetail(token, referralId)
                    _uiState.update { it.copy(isLoadingReferralDetail = false, referralDetail = detail) }
                } catch (ex: Exception) {
                    _uiState.update { it.copy(isLoadingReferralDetail = false, errorMessage = ex.message ?: "Gagal memuat detail rujukan.") }
                }
            }
        }
    }

    fun approveReferral(
        referralId: String,
        payload: ReferralApprovePayload,
        onDone: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.approveReferral(referralId, payload)) {
                    is FollowUpRemoteOutcome.Success -> {
                        _uiState.update { it.copy(isSubmitting = false, referralDetail = res.data, statusMessage = "Rujukan berhasil disahkan dan diterbitkan.") }
                        onDone()
                    }
                    is FollowUpRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val updated = hostFollowUpManager.approveReferral(token, referralId, payload)
                    _uiState.update { it.copy(isSubmitting = false, referralDetail = updated, statusMessage = "Rujukan berhasil disahkan dan diterbitkan.") }
                    onDone()
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun updateReferralStatus(
        referralId: String,
        payload: ReferralStatusUpdatePayload,
        onDone: () -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientRepository.updateReferralStatus(referralId, payload)) {
                    is FollowUpRemoteOutcome.Success -> {
                        _uiState.update { it.copy(isSubmitting = false, referralDetail = res.data, statusMessage = "Status rujukan diperbarui ke ${res.data.statusLabel}.") }
                        onDone()
                    }
                    is FollowUpRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val updated = hostFollowUpManager.updateReferralStatus(token, referralId, payload)
                    _uiState.update { it.copy(isSubmitting = false, referralDetail = updated, statusMessage = "Status rujukan diperbarui ke ${updated.statusLabel}.") }
                    onDone()
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun loadParticipantFollowUpHistory(
        participantId: String,
        filterOverride: FollowUpFilterQuery? = null,
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingParticipantBundle = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        val activeFilter = filterOverride ?: state.participantHistoryFilter
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingParticipantBundle = true, participantHistoryFilter = activeFilter, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                val res = clientRepository.getParticipantFollowUpBundle(participantId, activeFilter)
                val catRes = clientRepository.getCategories(includeInactive = false)
                when (res) {
                    is FollowUpRemoteOutcome.Success -> _uiState.update {
                        it.copy(
                            isLoadingParticipantBundle = false,
                            participantBundle = res.data,
                            categories = (catRes as? FollowUpRemoteOutcome.Success)?.data ?: it.categories,
                        )
                    }
                    is FollowUpRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingParticipantBundle = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val bundle = hostFollowUpManager.getParticipantFollowUpBundle(token, participantId, activeFilter)
                    val cats = hostFollowUpManager.getCategories(token, includeInactive = false)
                    _uiState.update {
                        it.copy(
                            isLoadingParticipantBundle = false,
                            participantBundle = bundle,
                            categories = cats,
                        )
                    }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingParticipantBundle = false, errorMessage = ex.message ?: "Gagal memuat riwayat tindak lanjut peserta.")
                    }
                }
            }
        }
    }

    private fun handleRemoteError(err: FollowUpRemoteOutcome.Error) {
        _uiState.update {
            it.copy(
                isSubmitting = false,
                errorMessage = err.message,
                fieldErrors = err.fieldErrors,
            )
        }
    }

    private fun handleLocalException(ex: Exception) {
        val fieldErrs = if (ex is FollowUpValidationException) ex.fieldErrors else emptyMap()
        _uiState.update {
            it.copy(
                isSubmitting = false,
                errorMessage = ex.message ?: "Terjadi kesalahan saat memproses tindak lanjut.",
                fieldErrors = fieldErrs,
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
                    return FollowUpViewModel(
                        hostFollowUpManager = hostManager.followUpManager,
                        clientRepository = ClientFollowUpRepository(appCtx),
                        localSessionStore = ClientUserSessionStore(appCtx),
                    ) as T
                }
            }
        }
    }
}
