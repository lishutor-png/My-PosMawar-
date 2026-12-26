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
import com.example.core.service.CatalogUpsertPayload
import com.example.core.service.ClientServiceRepository
import com.example.core.service.ParticipantServiceHistoryBundle
import com.example.core.service.SaveServiceOutcome
import com.example.core.service.ServiceCatalogItemSummary
import com.example.core.service.ServiceFormContext
import com.example.core.service.ServiceInputPayload
import com.example.core.service.ServiceManager
import com.example.core.service.ServiceRecordSummary
import com.example.core.service.ServiceRemoteOutcome
import com.example.core.service.ServiceValidationException
import com.example.core.service.SessionServiceSummaryBundle
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ServiceUiState(
    val currentDeviceMode: DeviceMode = DeviceMode.UNCONFIGURED,
    val activeUserSession: ActiveUserSessionSnapshot? = null,
    val isLoadingForm: Boolean = false,
    val isSubmitting: Boolean = false,
    val formContext: ServiceFormContext? = null,
    val editingServiceId: String? = null,
    val selectedCatalogItemId: String? = null,
    val serviceCodeInput: String = "",
    val serviceNameInput: String = "",
    val serviceDescriptionInput: String = "",
    val recordingKind: String = DatabaseConstants.ServiceRecordingKind.SERVICE_GIVEN,
    val serviceStatus: String = DatabaseConstants.ServiceStatus.COMPLETED,
    val notesInput: String = "",
    val notProvidedReasonInput: String = "",
    val deferralReasonInput: String = "",
    val educationTopicInput: String = "",
    val productNameInput: String = "",
    val productQuantityInput: String = "",
    val productUnitInput: String = "",
    val followUpReasonInput: String = "",
    val followUpTypeInput: String = "",
    val followUpPlannedDateInput: String = "",
    val followUpStatusInput: String = DatabaseConstants.ServiceFollowUpStatus.RECOMMENDED,
    val followUpNotesInput: String = "",
    val correctionReasonInput: String = "",
    val currentIdempotencyKey: String = "",
    val fieldErrors: Map<String, String> = emptyMap(),
    // Detail
    val isLoadingDetail: Boolean = false,
    val detailRecord: ServiceRecordSummary? = null,
    val visitServices: List<ServiceRecordSummary> = emptyList(),
    // Riwayat Peserta
    val isLoadingHistory: Boolean = false,
    val historyBundle: ParticipantServiceHistoryBundle? = null,
    val historyFromDateInput: String = "",
    val historyToDateInput: String = "",
    // Katalog Layanan
    val isLoadingCatalog: Boolean = false,
    val catalogItems: List<ServiceCatalogItemSummary> = emptyList(),
    val catalogFilterCategory: String = DatabaseConstants.SessionCategoryScope.SEMUA,
    // Ringkasan Sesi
    val isLoadingSummary: Boolean = false,
    val sessionSummary: SessionServiceSummaryBundle? = null,
    // Pesan Feedback
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    fun hasPermission(permission: PosMawarPermission): Boolean {
        return activeUserSession?.hasPermission(permission) == true
    }

    val canViewService: Boolean
        get() = hasPermission(PosMawarPermission.SERVICES_VIEW)

    val canCreateService: Boolean
        get() = hasPermission(PosMawarPermission.SERVICES_CREATE)

    val canEditService: Boolean
        get() = hasPermission(PosMawarPermission.SERVICES_EDIT)

    val canCompleteService: Boolean
        get() = hasPermission(PosMawarPermission.SERVICES_COMPLETE)

    val canManageCatalog: Boolean
        get() = hasPermission(PosMawarPermission.SERVICES_MANAGE_CATALOG)

    val canViewServiceHistory: Boolean
        get() = hasPermission(PosMawarPermission.SERVICES_VIEW_HISTORY)

    val canRecordProduct: Boolean
        get() = hasPermission(PosMawarPermission.SERVICES_RECORD_PRODUCT)

    val canRecordFollowUp: Boolean
        get() = hasPermission(PosMawarPermission.SERVICES_RECORD_FOLLOW_UP)

    val hasClinicalProductAuthority: Boolean
        get() = hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING) ||
            hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_FOLLOW_UP) ||
            hasPermission(PosMawarPermission.ROLES_MANAGE)
}

class ServiceViewModel(
    private val hostServiceManager: ServiceManager,
    private val clientServiceRepository: ClientServiceRepository,
    private val localSessionStore: ClientUserSessionStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ServiceUiState(activeUserSession = localSessionStore.load()),
    )
    val uiState: StateFlow<ServiceUiState> = _uiState.asStateFlow()

    fun syncEnvironment(
        mode: DeviceMode,
        userSession: ActiveUserSessionSnapshot?,
    ) {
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

    fun loadForm(visitId: String, editServiceId: String? = null) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    isLoadingForm = false,
                    formContext = null,
                    errorMessage = "Silakan masuk akun kader terlebih dahulu untuk membuka Meja Pelayanan.",
                )
            }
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
                when (val res = clientServiceRepository.getFormContext(visitId)) {
                    is ServiceRemoteOutcome.Success -> applyLoadedFormContext(res.data, editServiceId)
                    is ServiceRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingForm = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val ctx = hostServiceManager.getFormContext(
                        actorSessionToken = token,
                        visitId = visitId,
                    )
                    applyLoadedFormContext(ctx, editServiceId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoadingForm = false,
                            errorMessage = ex.message ?: "Gagal memuat konteks Meja Pelayanan.",
                        )
                    }
                }
            }
        }
    }

    private fun applyLoadedFormContext(
        ctx: ServiceFormContext,
        editServiceId: String?,
    ) {
        val editTarget = editServiceId?.takeIf { it.isNotBlank() }?.let { targetId ->
            ctx.existingServices.firstOrNull { it.serviceId == targetId }
        }
        if (editTarget != null) {
            _uiState.update {
                it.copy(
                    isLoadingForm = false,
                    formContext = ctx,
                    editingServiceId = editTarget.serviceId,
                    selectedCatalogItemId = editTarget.catalogItemId,
                    serviceCodeInput = editTarget.serviceCode,
                    serviceNameInput = editTarget.serviceName,
                    serviceDescriptionInput = editTarget.serviceDescription.orEmpty(),
                    recordingKind = editTarget.recordingKind,
                    serviceStatus = editTarget.serviceStatus,
                    notesInput = editTarget.notes.orEmpty(),
                    notProvidedReasonInput = editTarget.notProvidedReason.orEmpty(),
                    deferralReasonInput = editTarget.deferralReason.orEmpty(),
                    educationTopicInput = editTarget.details.firstOrNull { d -> d.key == "education_topic" }?.value.orEmpty(),
                    productNameInput = editTarget.productName.orEmpty(),
                    productQuantityInput = editTarget.productQuantity?.let { q ->
                        if (q % 1.0 == 0.0) q.toInt().toString() else q.toString()
                    }.orEmpty(),
                    productUnitInput = editTarget.productUnit.orEmpty(),
                    followUpReasonInput = editTarget.followUpReason.orEmpty(),
                    followUpTypeInput = editTarget.followUpType.orEmpty(),
                    followUpPlannedDateInput = editTarget.followUpPlannedDate.orEmpty(),
                    followUpStatusInput = editTarget.followUpStatus ?: DatabaseConstants.ServiceFollowUpStatus.RECOMMENDED,
                    followUpNotesInput = editTarget.followUpNotes.orEmpty(),
                    correctionReasonInput = "",
                    currentIdempotencyKey = "",
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isLoadingForm = false,
                    formContext = ctx,
                    editingServiceId = null,
                    selectedCatalogItemId = null,
                    serviceCodeInput = "",
                    serviceNameInput = "",
                    serviceDescriptionInput = "",
                    recordingKind = DatabaseConstants.ServiceRecordingKind.SERVICE_GIVEN,
                    serviceStatus = DatabaseConstants.ServiceStatus.COMPLETED,
                    notesInput = "",
                    notProvidedReasonInput = "",
                    deferralReasonInput = "",
                    educationTopicInput = "",
                    productNameInput = "",
                    productQuantityInput = "",
                    productUnitInput = "",
                    followUpReasonInput = "",
                    followUpTypeInput = "",
                    followUpPlannedDateInput = "",
                    followUpStatusInput = DatabaseConstants.ServiceFollowUpStatus.RECOMMENDED,
                    followUpNotesInput = "",
                    correctionReasonInput = "",
                    currentIdempotencyKey = IdGenerator.newPermanentId("idem"),
                )
            }
        }
    }

    fun selectCatalogItem(item: ServiceCatalogItemSummary) {
        val mappedKind = when (item.serviceKind) {
            DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING -> DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING
            DatabaseConstants.ServiceCatalogKind.BANTUAN_PRODUK -> DatabaseConstants.ServiceRecordingKind.PRODUCT_AID
            DatabaseConstants.ServiceCatalogKind.TINDAK_LANJUT -> DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED
            else -> DatabaseConstants.ServiceRecordingKind.SERVICE_GIVEN
        }
        val mappedStatus = when (mappedKind) {
            DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED -> DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP
            else -> DatabaseConstants.ServiceStatus.COMPLETED
        }
        _uiState.update {
            it.copy(
                selectedCatalogItemId = item.catalogItemId,
                serviceCodeInput = item.serviceCode,
                serviceNameInput = item.serviceName,
                serviceDescriptionInput = item.description,
                recordingKind = mappedKind,
                serviceStatus = mappedStatus,
                productNameInput = if (mappedKind == DatabaseConstants.ServiceRecordingKind.PRODUCT_AID) item.serviceName else it.productNameInput,
                productUnitInput = if (mappedKind == DatabaseConstants.ServiceRecordingKind.PRODUCT_AID) item.defaultUnit.orEmpty() else it.productUnitInput,
                followUpTypeInput = if (mappedKind == DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED) item.serviceName else it.followUpTypeInput,
                currentIdempotencyKey = if (it.editingServiceId == null) IdGenerator.newPermanentId("idem") else it.currentIdempotencyKey,
                fieldErrors = emptyMap(),
            )
        }
    }

    fun updateServiceName(value: String) {
        _uiState.update { it.copy(serviceNameInput = value, selectedCatalogItemId = null) }
    }

    fun updateServiceDescription(value: String) {
        _uiState.update { it.copy(serviceDescriptionInput = value) }
    }

    fun updateRecordingKind(kind: String) {
        val nextStatus = when (kind) {
            DatabaseConstants.ServiceRecordingKind.NOT_PROVIDED -> DatabaseConstants.ServiceStatus.NOT_PROVIDED
            DatabaseConstants.ServiceRecordingKind.DEFERRED -> DatabaseConstants.ServiceStatus.DEFERRED
            DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED -> DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP
            else -> DatabaseConstants.ServiceStatus.COMPLETED
        }
        _uiState.update {
            it.copy(
                recordingKind = kind,
                serviceStatus = nextStatus,
                fieldErrors = emptyMap(),
            )
        }
    }

    fun updateServiceStatus(status: String) {
        _uiState.update { it.copy(serviceStatus = status, fieldErrors = emptyMap()) }
    }

    fun updateNotes(value: String) {
        _uiState.update { it.copy(notesInput = value) }
    }

    fun updateNotProvidedReason(value: String) {
        _uiState.update { it.copy(notProvidedReasonInput = value) }
    }

    fun updateDeferralReason(value: String) {
        _uiState.update { it.copy(deferralReasonInput = value) }
    }

    fun updateEducationTopic(value: String) {
        _uiState.update { it.copy(educationTopicInput = value) }
    }

    fun updateProductName(value: String) {
        _uiState.update { it.copy(productNameInput = value) }
    }

    fun updateProductQuantity(value: String) {
        _uiState.update { it.copy(productQuantityInput = value) }
    }

    fun updateProductUnit(value: String) {
        _uiState.update { it.copy(productUnitInput = value) }
    }

    fun updateFollowUpReason(value: String) {
        _uiState.update { it.copy(followUpReasonInput = value) }
    }

    fun updateFollowUpType(value: String) {
        _uiState.update { it.copy(followUpTypeInput = value) }
    }

    fun updateFollowUpPlannedDate(value: String) {
        _uiState.update { it.copy(followUpPlannedDateInput = value) }
    }

    fun updateFollowUpStatus(value: String) {
        _uiState.update { it.copy(followUpStatusInput = value) }
    }

    fun updateFollowUpNotes(value: String) {
        _uiState.update { it.copy(followUpNotesInput = value) }
    }

    fun updateCorrectionReason(value: String) {
        _uiState.update { it.copy(correctionReasonInput = value) }
    }

    fun saveService(onSaved: (ServiceRecordSummary) -> Unit = {}) {
        val state = _uiState.value
        val ctx = state.formContext ?: return
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "Sesi kader diperlukan untuk menyimpan layanan.") }
            return
        }

        val payload = buildPayloadFromState(state)
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null, fieldErrors = emptyMap()) }

            if (state.editingServiceId != null) {
                val reason = state.correctionReasonInput.trim()
                if (reason.length < 3) {
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            fieldErrors = mapOf("correctionReason" to "Alasan koreksi minimal 3 karakter."),
                            errorMessage = "Alasan koreksi wajib diisi minimal 3 karakter.",
                        )
                    }
                    return@launch
                }
                if (state.currentDeviceMode == DeviceMode.CLIENT) {
                    when (val res = clientServiceRepository.updateService(state.editingServiceId, payload, reason)) {
                        is ServiceRemoteOutcome.Success -> {
                            _uiState.update {
                                it.copy(
                                    isSubmitting = false,
                                    detailRecord = res.data,
                                    statusMessage = "Koreksi layanan berhasil disimpan.",
                                )
                            }
                            loadForm(ctx.visitId, null)
                            onSaved(res.data)
                        }
                        is ServiceRemoteOutcome.Error -> handleRemoteError(res)
                    }
                } else {
                    try {
                        val updated = hostServiceManager.updateService(
                            actorSessionToken = token,
                            serviceId = state.editingServiceId,
                            payload = payload,
                            correctionReason = reason,
                        )
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                detailRecord = updated,
                                statusMessage = "Koreksi layanan berhasil disimpan.",
                            )
                        }
                        loadForm(ctx.visitId, null)
                        onSaved(updated)
                    } catch (ex: Exception) {
                        handleLocalException(ex)
                    }
                }
            } else {
                if (state.currentDeviceMode == DeviceMode.CLIENT) {
                    when (
                        val res = clientServiceRepository.saveVisitService(
                            visitId = ctx.visitId,
                            payload = payload,
                            participantId = ctx.participantId,
                            sessionId = ctx.sessionId,
                        )
                    ) {
                        is ServiceRemoteOutcome.Success -> {
                            _uiState.update {
                                it.copy(
                                    isSubmitting = false,
                                    detailRecord = res.data,
                                    statusMessage = "Pelayanan '${res.data.serviceName}' berhasil dicatat.",
                                )
                            }
                            loadForm(ctx.visitId, null)
                            onSaved(res.data)
                        }
                        is ServiceRemoteOutcome.Error -> handleRemoteError(res)
                    }
                } else {
                    try {
                        val saved = hostServiceManager.saveVisitService(
                            actorSessionToken = token,
                            visitId = ctx.visitId,
                            payload = payload,
                            expectedParticipantId = ctx.participantId,
                            expectedSessionId = ctx.sessionId,
                        )
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                detailRecord = saved,
                                statusMessage = "Pelayanan '${saved.serviceName}' berhasil dicatat.",
                            )
                        }
                        loadForm(ctx.visitId, null)
                        onSaved(saved)
                    } catch (ex: Exception) {
                        handleLocalException(ex)
                    }
                }
            }
        }
    }

    fun completeServiceStageForVisit(
        serviceIdOrVisitId: String,
        notes: String? = null,
        onCompleted: (SaveServiceOutcome) -> Unit = {},
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "Sesi kader diperlukan untuk menyelesaikan Meja Pelayanan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientServiceRepository.completeServiceStage(serviceIdOrVisitId, notes)) {
                    is ServiceRemoteOutcome.Success -> {
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                detailRecord = res.data.record,
                                statusMessage = "Tahap Meja Pelayanan selesai. Kunjungan peserta kini berstatus Selesai.",
                            )
                        }
                        onCompleted(res.data)
                    }
                    is ServiceRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val outcome = hostServiceManager.completeServiceStage(
                        actorSessionToken = token,
                        serviceIdOrVisitId = serviceIdOrVisitId,
                        completionNotes = notes,
                    )
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            detailRecord = outcome.record,
                            statusMessage = "Tahap Meja Pelayanan selesai. Kunjungan peserta kini berstatus Selesai.",
                        )
                    }
                    onCompleted(outcome)
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun loadServiceDetail(serviceId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update {
                it.copy(isLoadingDetail = false, errorMessage = "Login kader diperlukan untuk membaca detail layanan.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingDetail = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientServiceRepository.getServiceDetail(serviceId)) {
                    is ServiceRemoteOutcome.Success -> {
                        val siblings = when (val listRes = clientServiceRepository.getServicesForVisit(res.data.visitId)) {
                            is ServiceRemoteOutcome.Success -> listRes.data
                            is ServiceRemoteOutcome.Error -> listOf(res.data)
                        }
                        _uiState.update {
                            it.copy(
                                isLoadingDetail = false,
                                detailRecord = res.data,
                                visitServices = siblings,
                            )
                        }
                    }
                    is ServiceRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingDetail = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val rec = hostServiceManager.getServiceDetail(
                        actorSessionToken = token,
                        serviceId = serviceId,
                    )
                    val siblings = runCatching {
                        hostServiceManager.getServicesForVisit(token, rec.visitId)
                    }.getOrDefault(listOf(rec))
                    _uiState.update {
                        it.copy(
                            isLoadingDetail = false,
                            detailRecord = rec,
                            visitServices = siblings,
                        )
                    }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingDetail = false, errorMessage = ex.message ?: "Gagal memuat detail layanan.")
                    }
                }
            }
        }
    }

    fun loadVisitFirstServiceDetail(visitId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update {
                it.copy(isLoadingDetail = false, errorMessage = "Login kader diperlukan.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingDetail = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientServiceRepository.getServicesForVisit(visitId)) {
                    is ServiceRemoteOutcome.Success -> _uiState.update {
                        it.copy(
                            isLoadingDetail = false,
                            detailRecord = res.data.lastOrNull(),
                            visitServices = res.data,
                        )
                    }
                    is ServiceRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingDetail = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val list = hostServiceManager.getServicesForVisit(token, visitId)
                    _uiState.update {
                        it.copy(
                            isLoadingDetail = false,
                            detailRecord = list.lastOrNull(),
                            visitServices = list,
                        )
                    }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingDetail = false, errorMessage = ex.message ?: "Gagal memuat layanan kunjungan.")
                    }
                }
            }
        }
    }

    fun loadParticipantHistory(participantId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingHistory = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingHistory = true, errorMessage = null) }
            val from = _uiState.value.historyFromDateInput.trim().takeIf { it.isNotEmpty() }
            val to = _uiState.value.historyToDateInput.trim().takeIf { it.isNotEmpty() }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientServiceRepository.getParticipantServiceHistory(participantId, from, to)) {
                    is ServiceRemoteOutcome.Success -> _uiState.update {
                        it.copy(isLoadingHistory = false, historyBundle = res.data)
                    }
                    is ServiceRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingHistory = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val bundle = hostServiceManager.getParticipantServiceHistory(token, participantId, from, to)
                    _uiState.update { it.copy(isLoadingHistory = false, historyBundle = bundle) }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingHistory = false, errorMessage = ex.message ?: "Gagal memuat riwayat layanan peserta.")
                    }
                }
            }
        }
    }

    fun updateHistoryDateFilters(fromDate: String, toDate: String, participantId: String?) {
        _uiState.update { it.copy(historyFromDateInput = fromDate, historyToDateInput = toDate) }
        if (!participantId.isNullOrBlank()) {
            loadParticipantHistory(participantId)
        }
    }

    fun loadCatalog(categoryGroup: String? = null) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingCatalog = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        val groupToLoad = categoryGroup ?: state.catalogFilterCategory
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingCatalog = true, errorMessage = null, catalogFilterCategory = groupToLoad) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientServiceRepository.getCatalog(groupToLoad, includeInactive = true)) {
                    is ServiceRemoteOutcome.Success -> _uiState.update {
                        it.copy(isLoadingCatalog = false, catalogItems = res.data)
                    }
                    is ServiceRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingCatalog = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val items = hostServiceManager.getCatalog(
                        actorSessionToken = token,
                        categoryGroup = groupToLoad,
                        includeInactive = true,
                    )
                    _uiState.update { it.copy(isLoadingCatalog = false, catalogItems = items) }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingCatalog = false, errorMessage = ex.message ?: "Gagal memuat katalog layanan.")
                    }
                }
            }
        }
    }

    fun createCatalogItem(payload: CatalogUpsertPayload, onSuccess: () -> Unit = {}) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientServiceRepository.createCatalogItem(payload)) {
                    is ServiceRemoteOutcome.Success -> {
                        _uiState.update {
                            it.copy(isSubmitting = false, statusMessage = "Item katalog '${res.data.serviceName}' ditambahkan.")
                        }
                        loadCatalog(state.catalogFilterCategory)
                        onSuccess()
                    }
                    is ServiceRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val created = hostServiceManager.createCatalogItem(token, payload)
                    _uiState.update {
                        it.copy(isSubmitting = false, statusMessage = "Item katalog '${created.serviceName}' ditambahkan.")
                    }
                    loadCatalog(state.catalogFilterCategory)
                    onSuccess()
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun updateCatalogItem(catalogItemId: String, payload: CatalogUpsertPayload, onSuccess: () -> Unit = {}) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientServiceRepository.updateCatalogItem(catalogItemId, payload)) {
                    is ServiceRemoteOutcome.Success -> {
                        _uiState.update {
                            it.copy(isSubmitting = false, statusMessage = "Item katalog '${res.data.serviceName}' diperbarui.")
                        }
                        loadCatalog(state.catalogFilterCategory)
                        onSuccess()
                    }
                    is ServiceRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val updated = hostServiceManager.updateCatalogItem(token, catalogItemId, payload)
                    _uiState.update {
                        it.copy(isSubmitting = false, statusMessage = "Item katalog '${updated.serviceName}' diperbarui.")
                    }
                    loadCatalog(state.catalogFilterCategory)
                    onSuccess()
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun toggleCatalogItemActive(catalogItemId: String, isActive: Boolean) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientServiceRepository.toggleCatalogItemActive(catalogItemId, isActive)) {
                    is ServiceRemoteOutcome.Success -> {
                        _uiState.update {
                            it.copy(isSubmitting = false, statusMessage = "Status katalog '${res.data.serviceName}' diperbarui.")
                        }
                        loadCatalog(state.catalogFilterCategory)
                    }
                    is ServiceRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val updated = hostServiceManager.toggleCatalogItemActive(token, catalogItemId, isActive)
                    _uiState.update {
                        it.copy(isSubmitting = false, statusMessage = "Status katalog '${updated.serviceName}' diperbarui.")
                    }
                    loadCatalog(state.catalogFilterCategory)
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun loadSessionSummary(sessionId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update { it.copy(isLoadingSummary = false, errorMessage = "Login kader diperlukan.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSummary = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientServiceRepository.getSessionServiceSummary(sessionId)) {
                    is ServiceRemoteOutcome.Success -> _uiState.update {
                        it.copy(isLoadingSummary = false, sessionSummary = res.data)
                    }
                    is ServiceRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingSummary = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val sum = hostServiceManager.getSessionServiceSummary(token, sessionId)
                    _uiState.update { it.copy(isLoadingSummary = false, sessionSummary = sum) }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(isLoadingSummary = false, errorMessage = ex.message ?: "Gagal memuat ringkasan layanan sesi.")
                    }
                }
            }
        }
    }

    private fun buildPayloadFromState(state: ServiceUiState): ServiceInputPayload {
        val qty = state.productQuantityInput.trim().replace(',', '.').toDoubleOrNull()
        val hasFollowUp = state.recordingKind == DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED ||
            state.followUpReasonInput.isNotBlank() ||
            state.followUpTypeInput.isNotBlank() ||
            state.followUpNotesInput.isNotBlank()
        return ServiceInputPayload(
            catalogItemId = state.selectedCatalogItemId,
            serviceCode = state.serviceCodeInput.trim().takeIf { it.isNotEmpty() },
            serviceName = state.serviceNameInput.trim(),
            serviceDescription = state.serviceDescriptionInput.trim().takeIf { it.isNotEmpty() },
            recordingKind = state.recordingKind,
            serviceStatus = state.serviceStatus,
            notes = state.notesInput.trim().takeIf { it.isNotEmpty() },
            notProvidedReason = state.notProvidedReasonInput.trim().takeIf { it.isNotEmpty() },
            deferralReason = state.deferralReasonInput.trim().takeIf { it.isNotEmpty() },
            educationTopic = state.educationTopicInput.trim().takeIf { it.isNotEmpty() },
            productName = state.productNameInput.trim().takeIf { it.isNotEmpty() },
            productQuantity = qty,
            productUnit = state.productUnitInput.trim().takeIf { it.isNotEmpty() },
            followUpReason = state.followUpReasonInput.trim().takeIf { it.isNotEmpty() },
            followUpType = state.followUpTypeInput.trim().takeIf { it.isNotEmpty() },
            followUpPlannedDate = state.followUpPlannedDateInput.trim().takeIf { it.isNotEmpty() },
            followUpStatus = if (hasFollowUp) state.followUpStatusInput else null,
            followUpNotes = state.followUpNotesInput.trim().takeIf { it.isNotEmpty() },
            idempotencyKey = if (state.editingServiceId == null) state.currentIdempotencyKey.takeIf { it.isNotBlank() } else null,
        )
    }

    private fun handleRemoteError(err: ServiceRemoteOutcome.Error) {
        _uiState.update {
            it.copy(
                isSubmitting = false,
                errorMessage = err.message,
                fieldErrors = err.fieldErrors,
            )
        }
    }

    private fun handleLocalException(ex: Exception) {
        val fieldErrs = if (ex is ServiceValidationException) ex.fieldErrors else emptyMap()
        _uiState.update {
            it.copy(
                isSubmitting = false,
                errorMessage = ex.message ?: "Terjadi kesalahan saat memproses layanan.",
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
                    return ServiceViewModel(
                        hostServiceManager = hostManager.serviceManager,
                        clientServiceRepository = ClientServiceRepository(appCtx),
                        localSessionStore = ClientUserSessionStore(appCtx),
                    ) as T
                }
            }
        }
    }
}
