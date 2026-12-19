package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.examination.BayiBalitaExamDetails
import com.example.core.examination.CategorySpecificExamDetails
import com.example.core.examination.ClientExaminationRepository
import com.example.core.examination.ExaminationFormContext
import com.example.core.examination.ExaminationFormGroup
import com.example.core.examination.ExaminationInputPayload
import com.example.core.examination.ExaminationManager
import com.example.core.examination.ExaminationRecordSummary
import com.example.core.examination.ExaminationRemoteOutcome
import com.example.core.examination.ExaminationValidationEngine
import com.example.core.examination.ExaminationValidationException
import com.example.core.examination.IbuHamilExamDetails
import com.example.core.examination.IbuNifasExamDetails
import com.example.core.examination.LansiaExamDetails
import com.example.core.examination.ParticipantExaminationHistoryBundle
import com.example.core.examination.SelectedDangerSignInput
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.measurement.MeasurementValidationEngine
import com.example.core.model.DeviceMode
import com.example.core.visit.VisitDetailBundle
import com.example.data.local.common.DatabaseConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ExaminationHistoryRangePreset(val label: String) {
    SEMUA("Semua Tanggal"),
    HARI_INI("Hari Ini"),
    TIGA_PULUH_HARI("30 Hari Terakhir"),
    KUSTOM("Rentang Tanggal"),
}

data class ExaminationUiState(
    val currentDeviceMode: DeviceMode = DeviceMode.UNCONFIGURED,
    val activeUserSession: ActiveUserSessionSnapshot? = null,
    val isLoadingForm: Boolean = false,
    val isSubmitting: Boolean = false,
    val formContext: ExaminationFormContext? = null,
    val editingExaminationId: String? = null,
    // Bagian Kader Posyandu (keluhan, kondisi umum, pengamatan, catatan non-klinis)
    val complaintStatus: String = DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED,
    val complaintText: String = "",
    val generalCondition: String = "",
    val visibleObservationNote: String = "",
    val kaderAdminNote: String = "",
    val summaryNote: String = "",
    // Khusus Bayi & Balita
    val bayiAppetiteStatus: String = "",
    val bayiActivityStatus: String = "",
    val bayiDevelopmentObservation: String = "",
    val bayiAdditionalObservation: String = "",
    // Khusus Ibu Hamil
    val hamilComplaintSummary: String = "",
    val hamilFetalMovementNote: String = "",
    val hamilMaternalNote: String = "",
    val hamilNutritionNote: String = "",
    // Khusus Ibu Nifas / Menyusui
    val nifasRecoveryStatus: String = "",
    val nifasBreastfeedingStatus: String = "",
    val nifasComplaint: String = "",
    val nifasLactationObservation: String = "",
    // Khusus Lansia
    val lansiaDailyActivityStatus: String = "",
    val lansiaMobilityObservation: String = "",
    val lansiaChronicComplaintNote: String = "",
    val lansiaSupportNote: String = "",
    // Tanda bahaya terverifikasi & flag perhatian
    val selectedDangerSigns: List<SelectedDangerSignInput> = emptyList(),
    val needsAttentionFlag: Boolean = false,
    val workflowStatus: String = DatabaseConstants.ExaminationWorkflowStatus.EXAMINED,
    // Bagian Tenaga Kesehatan Berizin
    val clinicalFinding: String = "",
    val professionalAssessment: String = "",
    val followUpStatus: String = "",
    val followUpPlan: String = "",
    // Koreksi & Rujukan
    val correctionReasonInput: String = "",
    val showReferralDialog: Boolean = false,
    val referralReasonInput: String = "",
    val referralDestinationInput: String = "",
    val fieldErrors: Map<String, String> = emptyMap(),
    // Detail & Riwayat
    val isLoadingDetail: Boolean = false,
    val detailRecord: ExaminationRecordSummary? = null,
    val isLoadingHistory: Boolean = false,
    val historyBundle: ParticipantExaminationHistoryBundle? = null,
    val historyPreset: ExaminationHistoryRangePreset = ExaminationHistoryRangePreset.SEMUA,
    val historyFromDateInput: String = "",
    val historyToDateInput: String = "",
    // Feedback
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    fun hasPermission(permission: PosMawarPermission): Boolean {
        return activeUserSession?.hasPermission(permission) == true
    }

    val canViewExamination: Boolean
        get() = hasPermission(PosMawarPermission.EXAMINATIONS_VIEW)

    val canCreateExamination: Boolean
        get() = hasPermission(PosMawarPermission.EXAMINATIONS_CREATE)

    val canEditExamination: Boolean
        get() = hasPermission(PosMawarPermission.EXAMINATIONS_EDIT)

    val canViewHistory: Boolean
        get() = hasPermission(PosMawarPermission.EXAMINATIONS_VIEW_HISTORY)

    val canRecordObservation: Boolean
        get() = hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_OBSERVATION)

    val canRecordClinicalFinding: Boolean
        get() = hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING)

    val canRecordProfessionalAssessment: Boolean
        get() = hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_PROFESSIONAL_ASSESSMENT)

    val canRecordFollowUp: Boolean
        get() = hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_FOLLOW_UP)
}

class ExaminationViewModel(
    private val hostExaminationManager: ExaminationManager,
    private val clientExaminationRepository: ClientExaminationRepository,
    private val localSessionStore: ClientUserSessionStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ExaminationUiState(
            activeUserSession = localSessionStore.load(),
        ),
    )
    val uiState: StateFlow<ExaminationUiState> = _uiState.asStateFlow()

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
            )
        }
    }

    fun loadForm(visitId: String, examinationIdToEdit: String? = null) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    isLoadingForm = false,
                    formContext = null,
                    errorMessage = "Silakan masuk akun kader terlebih dahulu untuk membuka formulir pemeriksaan kesehatan.",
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
                    showReferralDialog = false,
                )
            }

            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientExaminationRepository.getFormContext(visitId)) {
                    is ExaminationRemoteOutcome.Success -> applyLoadedFormContext(res.data, examinationIdToEdit)
                    is ExaminationRemoteOutcome.Error -> _uiState.update {
                        it.copy(
                            isLoadingForm = false,
                            errorMessage = res.message,
                        )
                    }
                }
            } else {
                try {
                    val ctx = hostExaminationManager.getFormContext(
                        actorSessionToken = token,
                        visitId = visitId,
                    )
                    applyLoadedFormContext(ctx, examinationIdToEdit)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoadingForm = false,
                            errorMessage = ex.message ?: "Gagal memuat konteks formulir pemeriksaan.",
                        )
                    }
                }
            }
        }
    }

    private fun applyLoadedFormContext(
        ctx: ExaminationFormContext,
        examinationIdToEdit: String?,
    ) {
        val existing = ctx.existingRecord
        val isCorrectionMode = existing != null && !examinationIdToEdit.isNullOrBlank()
        val editingId = if (isCorrectionMode) existing?.examinationId else null

        if (existing != null) {
            val cat = existing.categorySpecific
            _uiState.update {
                it.copy(
                    isLoadingForm = false,
                    formContext = ctx,
                    editingExaminationId = editingId,
                    complaintStatus = existing.complaintStatus,
                    complaintText = existing.complaintText.orEmpty(),
                    generalCondition = existing.generalCondition.orEmpty(),
                    visibleObservationNote = existing.visibleObservationNote.orEmpty(),
                    kaderAdminNote = existing.kaderAdminNote.orEmpty(),
                    summaryNote = existing.summaryNote.orEmpty(),
                    bayiAppetiteStatus = cat.bayiBalita?.appetiteStatus.orEmpty(),
                    bayiActivityStatus = cat.bayiBalita?.activityStatus.orEmpty(),
                    bayiDevelopmentObservation = cat.bayiBalita?.developmentObservation.orEmpty(),
                    bayiAdditionalObservation = cat.bayiBalita?.additionalObservation.orEmpty(),
                    hamilComplaintSummary = cat.ibuHamil?.pregnancyComplaintSummary.orEmpty(),
                    hamilFetalMovementNote = cat.ibuHamil?.fetalMovementNote.orEmpty(),
                    hamilMaternalNote = cat.ibuHamil?.maternalPregnancyNote.orEmpty(),
                    hamilNutritionNote = cat.ibuHamil?.nutritionSupportNote.orEmpty(),
                    nifasRecoveryStatus = cat.ibuNifas?.postpartumRecoveryStatus.orEmpty(),
                    nifasBreastfeedingStatus = cat.ibuNifas?.breastfeedingStatus.orEmpty(),
                    nifasComplaint = cat.ibuNifas?.postpartumComplaint.orEmpty(),
                    nifasLactationObservation = cat.ibuNifas?.lactationObservation.orEmpty(),
                    lansiaDailyActivityStatus = cat.lansia?.dailyActivityStatus.orEmpty(),
                    lansiaMobilityObservation = cat.lansia?.mobilityObservation.orEmpty(),
                    lansiaChronicComplaintNote = cat.lansia?.chronicComplaintNote.orEmpty(),
                    lansiaSupportNote = cat.lansia?.elderlySupportNote.orEmpty(),
                    selectedDangerSigns = existing.dangerSigns.map { ds ->
                        SelectedDangerSignInput(code = ds.code, recordedByRoleType = ds.recordedByRoleType)
                    },
                    needsAttentionFlag = existing.needsAttentionFlag,
                    workflowStatus = existing.workflowStatus,
                    clinicalFinding = existing.clinicalFinding.orEmpty(),
                    professionalAssessment = existing.professionalAssessment.orEmpty(),
                    followUpStatus = existing.followUpStatus.orEmpty(),
                    followUpPlan = existing.followUpPlan.orEmpty(),
                    correctionReasonInput = "",
                    referralReasonInput = existing.referralReason.orEmpty(),
                    referralDestinationInput = existing.referralDestination.orEmpty(),
                    fieldErrors = emptyMap(),
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isLoadingForm = false,
                    formContext = ctx,
                    editingExaminationId = null,
                    complaintStatus = DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED,
                    complaintText = "",
                    generalCondition = "",
                    visibleObservationNote = "",
                    kaderAdminNote = "",
                    summaryNote = "",
                    bayiAppetiteStatus = "",
                    bayiActivityStatus = "",
                    bayiDevelopmentObservation = "",
                    bayiAdditionalObservation = "",
                    hamilComplaintSummary = "",
                    hamilFetalMovementNote = "",
                    hamilMaternalNote = "",
                    hamilNutritionNote = "",
                    nifasRecoveryStatus = "",
                    nifasBreastfeedingStatus = "",
                    nifasComplaint = "",
                    nifasLactationObservation = "",
                    lansiaDailyActivityStatus = "",
                    lansiaMobilityObservation = "",
                    lansiaChronicComplaintNote = "",
                    lansiaSupportNote = "",
                    selectedDangerSigns = emptyList(),
                    needsAttentionFlag = false,
                    workflowStatus = DatabaseConstants.ExaminationWorkflowStatus.EXAMINED,
                    clinicalFinding = "",
                    professionalAssessment = "",
                    followUpStatus = "",
                    followUpPlan = "",
                    correctionReasonInput = "",
                    referralReasonInput = "",
                    referralDestinationInput = "",
                    fieldErrors = emptyMap(),
                )
            }
        }
    }

    fun selectComplaintStatus(status: String) {
        _uiState.update {
            it.copy(
                complaintStatus = status,
                fieldErrors = it.fieldErrors - ExaminationValidationEngine.FIELD_COMPLAINT_STATUS - ExaminationValidationEngine.FIELD_COMPLAINT_TEXT,
            )
        }
    }

    fun updateComplaintText(value: String) {
        _uiState.update {
            it.copy(
                complaintText = value,
                fieldErrors = it.fieldErrors - ExaminationValidationEngine.FIELD_COMPLAINT_TEXT,
            )
        }
    }

    fun updateGeneralCondition(value: String) {
        _uiState.update { it.copy(generalCondition = value) }
    }

    fun updateVisibleObservationNote(value: String) {
        _uiState.update { it.copy(visibleObservationNote = value) }
    }

    fun updateKaderAdminNote(value: String) {
        _uiState.update { it.copy(kaderAdminNote = value) }
    }

    fun updateSummaryNote(value: String) {
        _uiState.update { it.copy(summaryNote = value) }
    }

    fun updateBayiAppetiteStatus(value: String) {
        _uiState.update { it.copy(bayiAppetiteStatus = value) }
    }

    fun updateBayiActivityStatus(value: String) {
        _uiState.update { it.copy(bayiActivityStatus = value) }
    }

    fun updateBayiDevelopmentObservation(value: String) {
        _uiState.update { it.copy(bayiDevelopmentObservation = value) }
    }

    fun updateBayiAdditionalObservation(value: String) {
        _uiState.update { it.copy(bayiAdditionalObservation = value) }
    }

    fun updateHamilComplaintSummary(value: String) {
        _uiState.update { it.copy(hamilComplaintSummary = value) }
    }

    fun updateHamilFetalMovementNote(value: String) {
        _uiState.update { it.copy(hamilFetalMovementNote = value) }
    }

    fun updateHamilMaternalNote(value: String) {
        _uiState.update { it.copy(hamilMaternalNote = value) }
    }

    fun updateHamilNutritionNote(value: String) {
        _uiState.update { it.copy(hamilNutritionNote = value) }
    }

    fun updateNifasRecoveryStatus(value: String) {
        _uiState.update { it.copy(nifasRecoveryStatus = value) }
    }

    fun updateNifasBreastfeedingStatus(value: String) {
        _uiState.update { it.copy(nifasBreastfeedingStatus = value) }
    }

    fun updateNifasComplaint(value: String) {
        _uiState.update { it.copy(nifasComplaint = value) }
    }

    fun updateNifasLactationObservation(value: String) {
        _uiState.update { it.copy(nifasLactationObservation = value) }
    }

    fun updateLansiaDailyActivityStatus(value: String) {
        _uiState.update { it.copy(lansiaDailyActivityStatus = value) }
    }

    fun updateLansiaMobilityObservation(value: String) {
        _uiState.update { it.copy(lansiaMobilityObservation = value) }
    }

    fun updateLansiaChronicComplaintNote(value: String) {
        _uiState.update { it.copy(lansiaChronicComplaintNote = value) }
    }

    fun updateLansiaSupportNote(value: String) {
        _uiState.update { it.copy(lansiaSupportNote = value) }
    }

    fun toggleDangerSign(code: String) {
        _uiState.update { state ->
            val exists = state.selectedDangerSigns.any { it.code.equals(code, ignoreCase = true) }
            val updatedList = if (exists) {
                state.selectedDangerSigns.filterNot { it.code.equals(code, ignoreCase = true) }
            } else {
                val roleType = if (state.canRecordClinicalFinding || state.canRecordProfessionalAssessment) {
                    "TENAGA_KESEHATAN"
                } else {
                    "KADER"
                }
                state.selectedDangerSigns + SelectedDangerSignInput(code = code, recordedByRoleType = roleType)
            }
            val attention = state.needsAttentionFlag || updatedList.isNotEmpty()
            val nextWorkflow = if (updatedList.isNotEmpty() &&
                state.workflowStatus == DatabaseConstants.ExaminationWorkflowStatus.EXAMINED
            ) {
                DatabaseConstants.ExaminationWorkflowStatus.NEEDS_ATTENTION
            } else {
                state.workflowStatus
            }
            state.copy(
                selectedDangerSigns = updatedList,
                needsAttentionFlag = attention,
                workflowStatus = nextWorkflow,
                fieldErrors = state.fieldErrors - ExaminationValidationEngine.FIELD_DANGER_SIGNS,
            )
        }
    }

    fun setNeedsAttentionFlag(flag: Boolean) {
        _uiState.update { state ->
            val nextWorkflow = if (flag && state.workflowStatus == DatabaseConstants.ExaminationWorkflowStatus.EXAMINED) {
                DatabaseConstants.ExaminationWorkflowStatus.NEEDS_ATTENTION
            } else {
                state.workflowStatus
            }
            state.copy(
                needsAttentionFlag = flag,
                workflowStatus = nextWorkflow,
            )
        }
    }

    fun selectWorkflowStatus(status: String) {
        _uiState.update {
            it.copy(
                workflowStatus = status,
                fieldErrors = it.fieldErrors - ExaminationValidationEngine.FIELD_WORKFLOW_STATUS,
            )
        }
    }

    fun updateClinicalFinding(value: String) {
        _uiState.update { it.copy(clinicalFinding = value) }
    }

    fun updateProfessionalAssessment(value: String) {
        _uiState.update { it.copy(professionalAssessment = value) }
    }

    fun updateFollowUpStatus(value: String) {
        _uiState.update { it.copy(followUpStatus = value) }
    }

    fun updateFollowUpPlan(value: String) {
        _uiState.update { it.copy(followUpPlan = value) }
    }

    fun updateCorrectionReasonInput(value: String) {
        _uiState.update {
            it.copy(
                correctionReasonInput = value,
                fieldErrors = it.fieldErrors - "correction_reason",
            )
        }
    }

    fun openReferralDialog() {
        _uiState.update {
            it.copy(
                showReferralDialog = true,
                fieldErrors = it.fieldErrors - ExaminationValidationEngine.FIELD_REFERRAL_REASON - ExaminationValidationEngine.FIELD_REFERRAL_DESTINATION,
            )
        }
    }

    fun dismissReferralDialog() {
        _uiState.update { it.copy(showReferralDialog = false) }
    }

    fun updateReferralReasonInput(value: String) {
        _uiState.update {
            it.copy(
                referralReasonInput = value,
                fieldErrors = it.fieldErrors - ExaminationValidationEngine.FIELD_REFERRAL_REASON,
            )
        }
    }

    fun updateReferralDestinationInput(value: String) {
        _uiState.update {
            it.copy(
                referralDestinationInput = value,
                fieldErrors = it.fieldErrors - ExaminationValidationEngine.FIELD_REFERRAL_DESTINATION,
            )
        }
    }

    fun saveExamination(
        onSaved: (ExaminationRecordSummary) -> Unit = {},
    ) {
        val state = _uiState.value
        val ctx = state.formContext ?: return
        val token = state.activeUserSession?.sessionToken ?: run {
            _uiState.update { it.copy(errorMessage = "Sesi login kader diperlukan.") }
            return
        }

        val fieldErrs = linkedMapOf<String, String>()
        if (state.complaintStatus == DatabaseConstants.ComplaintStatus.HAS_COMPLAINT && state.complaintText.isBlank()) {
            fieldErrs[ExaminationValidationEngine.FIELD_COMPLAINT_TEXT] = "Jelaskan keluhan peserta bila memilih status 'Ada Keluhan'."
        }
        val editingId = state.editingExaminationId
        if (editingId != null && state.correctionReasonInput.trim().length < 3) {
            fieldErrs["correction_reason"] = "Alasan koreksi wajib diisi minimal 3 karakter."
        }
        if (fieldErrs.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    fieldErrors = fieldErrs,
                    errorMessage = fieldErrs.values.firstOrNull(),
                )
            }
            return
        }

        val payload = buildPayload(state, ctx)

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    errorMessage = null,
                    statusMessage = null,
                    fieldErrors = emptyMap(),
                )
            }
            if (editingId != null) {
                val reason = state.correctionReasonInput.trim()
                if (state.currentDeviceMode == DeviceMode.CLIENT) {
                    when (val res = clientExaminationRepository.updateExamination(editingId, payload, reason)) {
                        is ExaminationRemoteOutcome.Success -> {
                            _uiState.update {
                                it.copy(
                                    isSubmitting = false,
                                    detailRecord = res.data,
                                    formContext = ctx.copy(existingRecord = res.data),
                                    statusMessage = "Koreksi pemeriksaan berhasil disimpan ke Host.",
                                )
                            }
                            onSaved(res.data)
                        }
                        is ExaminationRemoteOutcome.Error -> handleRemoteError(res)
                    }
                } else {
                    try {
                        val updated = hostExaminationManager.updateExamination(
                            actorSessionToken = token,
                            examinationId = editingId,
                            payload = payload,
                            correctionReason = reason,
                        )
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                detailRecord = updated,
                                formContext = ctx.copy(existingRecord = updated),
                                statusMessage = "Koreksi pemeriksaan berhasil disimpan.",
                            )
                        }
                        onSaved(updated)
                    } catch (ex: Exception) {
                        handleLocalException(ex)
                    }
                }
            } else {
                if (state.currentDeviceMode == DeviceMode.CLIENT) {
                    when (
                        val res = clientExaminationRepository.saveVisitExamination(
                            visitId = ctx.visitId,
                            payload = payload,
                            participantId = ctx.participantId,
                            sessionId = ctx.sessionId,
                        )
                    ) {
                        is ExaminationRemoteOutcome.Success -> {
                            _uiState.update {
                                it.copy(
                                    isSubmitting = false,
                                    detailRecord = res.data,
                                    formContext = ctx.copy(existingRecord = res.data),
                                    statusMessage = "Catatan pemeriksaan disimpan. Gunakan 'Selesai Tahap Pemeriksaan' bila siap lanjut ke Pelayanan.",
                                )
                            }
                            onSaved(res.data)
                        }
                        is ExaminationRemoteOutcome.Error -> handleRemoteError(res)
                    }
                } else {
                    try {
                        val saved = hostExaminationManager.saveVisitExamination(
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
                                formContext = ctx.copy(existingRecord = saved),
                                statusMessage = "Catatan pemeriksaan disimpan. Gunakan 'Selesai Tahap Pemeriksaan' bila siap lanjut ke Pelayanan.",
                            )
                        }
                        onSaved(saved)
                    } catch (ex: Exception) {
                        handleLocalException(ex)
                    }
                }
            }
        }
    }

    fun completeExaminationStage(
        onCompleted: (ExaminationRecordSummary, VisitDetailBundle) -> Unit,
    ) {
        val state = _uiState.value
        val ctx = state.formContext ?: return
        val existing = ctx.existingRecord ?: run {
            _uiState.update { it.copy(errorMessage = "Simpan catatan pemeriksaan terlebih dahulu sebelum menyelesaikan tahap.") }
            return
        }
        val token = state.activeUserSession?.sessionToken ?: run {
            _uiState.update { it.copy(errorMessage = "Sesi login kader diperlukan.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (
                    val res = clientExaminationRepository.completeExaminationStage(
                        examinationId = existing.examinationId,
                        notes = state.summaryNote.trim().takeIf { it.isNotEmpty() },
                    )
                ) {
                    is ExaminationRemoteOutcome.Success -> {
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                detailRecord = res.data.record,
                                statusMessage = "Tahap Pemeriksaan selesai. Kunjungan berpindah ke tahap Pelayanan.",
                            )
                        }
                        onCompleted(res.data.record, res.data.visitDetail)
                    }
                    is ExaminationRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val outcome = hostExaminationManager.completeExaminationStage(
                        actorSessionToken = token,
                        examinationId = existing.examinationId,
                        completionNotes = state.summaryNote.trim().takeIf { it.isNotEmpty() },
                    )
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            detailRecord = outcome.record,
                            statusMessage = "Tahap Pemeriksaan selesai. Kunjungan berpindah ke tahap Pelayanan.",
                        )
                    }
                    onCompleted(outcome.record, outcome.visitDetail)
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun submitReferral(
        onReferred: (ExaminationRecordSummary, VisitDetailBundle) -> Unit,
    ) {
        val state = _uiState.value
        val ctx = state.formContext ?: return
        val existing = ctx.existingRecord ?: run {
            _uiState.update {
                it.copy(
                    showReferralDialog = false,
                    errorMessage = "Simpan catatan pemeriksaan terlebih dahulu sebelum membuat rujukan.",
                )
            }
            return
        }
        val token = state.activeUserSession?.sessionToken ?: return
        val reason = state.referralReasonInput.trim()
        val dest = state.referralDestinationInput.trim()
        val errs = linkedMapOf<String, String>()
        if (dest.length < 3) errs[ExaminationValidationEngine.FIELD_REFERRAL_DESTINATION] = "Tujuan rujukan wajib diisi minimal 3 karakter."
        if (reason.length < 3) errs[ExaminationValidationEngine.FIELD_REFERRAL_REASON] = "Alasan rujukan wajib diisi minimal 3 karakter."
        if (errs.isNotEmpty()) {
            _uiState.update { it.copy(fieldErrors = errs) }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    showReferralDialog = false,
                    errorMessage = null,
                    statusMessage = null,
                )
            }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientExaminationRepository.referExamination(existing.examinationId, reason, dest)) {
                    is ExaminationRemoteOutcome.Success -> {
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                detailRecord = res.data.record,
                                statusMessage = "Rujukan peserta ke $dest berhasil dicatat.",
                            )
                        }
                        onReferred(res.data.record, res.data.visitDetail)
                    }
                    is ExaminationRemoteOutcome.Error -> handleRemoteError(res)
                }
            } else {
                try {
                    val outcome = hostExaminationManager.referExamination(
                        actorSessionToken = token,
                        examinationId = existing.examinationId,
                        referralReason = reason,
                        referralDestination = dest,
                    )
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            detailRecord = outcome.record,
                            statusMessage = "Rujukan peserta ke $dest berhasil dicatat.",
                        )
                    }
                    onReferred(outcome.record, outcome.visitDetail)
                } catch (ex: Exception) {
                    handleLocalException(ex)
                }
            }
        }
    }

    fun loadExaminationDetail(examinationIdOrVisitId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    isLoadingDetail = false,
                    detailRecord = null,
                    errorMessage = "Silakan masuk akun kader terlebih dahulu.",
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingDetail = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientExaminationRepository.getExaminationDetail(examinationIdOrVisitId)) {
                    is ExaminationRemoteOutcome.Success -> _uiState.update {
                        it.copy(isLoadingDetail = false, detailRecord = res.data)
                    }
                    is ExaminationRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingDetail = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val rec = hostExaminationManager.getExaminationDetail(token, examinationIdOrVisitId)
                    _uiState.update { it.copy(isLoadingDetail = false, detailRecord = rec) }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoadingDetail = false,
                            errorMessage = ex.message ?: "Gagal memuat detail pemeriksaan.",
                        )
                    }
                }
            }
        }
    }

    fun selectHistoryPreset(participantId: String, preset: ExaminationHistoryRangePreset) {
        val now = clock()
        val (fromIso, toIso) = when (preset) {
            ExaminationHistoryRangePreset.SEMUA -> "" to ""
            ExaminationHistoryRangePreset.HARI_INI -> {
                val today = MeasurementValidationEngine.formatDateIso(now)
                today to today
            }
            ExaminationHistoryRangePreset.TIGA_PULUH_HARI -> {
                val from = MeasurementValidationEngine.formatDateIso(now - 30L * 86_400_000L)
                val to = MeasurementValidationEngine.formatDateIso(now)
                from to to
            }
            ExaminationHistoryRangePreset.KUSTOM -> {
                _uiState.value.historyFromDateInput to _uiState.value.historyToDateInput
            }
        }
        _uiState.update {
            it.copy(
                historyPreset = preset,
                historyFromDateInput = fromIso,
                historyToDateInput = toIso,
            )
        }
        if (preset != ExaminationHistoryRangePreset.KUSTOM) {
            loadParticipantHistory(participantId, fromIso, toIso)
        }
    }

    fun updateHistoryCustomDates(fromIso: String, toIso: String) {
        _uiState.update {
            it.copy(
                historyPreset = ExaminationHistoryRangePreset.KUSTOM,
                historyFromDateInput = fromIso,
                historyToDateInput = toIso,
            )
        }
    }

    fun loadParticipantHistory(
        participantId: String,
        fromDateIso: String? = _uiState.value.historyFromDateInput.takeIf { it.isNotBlank() },
        toDateIso: String? = _uiState.value.historyToDateInput.takeIf { it.isNotBlank() },
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    isLoadingHistory = false,
                    historyBundle = null,
                    errorMessage = "Silakan masuk akun kader terlebih dahulu untuk melihat riwayat pemeriksaan.",
                )
            }
            return
        }
        val cleanFrom = fromDateIso?.trim()?.takeIf { it.isNotEmpty() }
        val cleanTo = toDateIso?.trim()?.takeIf { it.isNotEmpty() }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingHistory = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientExaminationRepository.getParticipantExaminationHistory(participantId, cleanFrom, cleanTo)) {
                    is ExaminationRemoteOutcome.Success -> _uiState.update {
                        it.copy(isLoadingHistory = false, historyBundle = res.data)
                    }
                    is ExaminationRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingHistory = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val bundle = hostExaminationManager.getParticipantExaminationHistory(
                        actorSessionToken = token,
                        participantId = participantId,
                        fromDateIso = cleanFrom,
                        toDateIso = cleanTo,
                    )
                    _uiState.update { it.copy(isLoadingHistory = false, historyBundle = bundle) }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoadingHistory = false,
                            errorMessage = ex.message ?: "Gagal memuat riwayat pemeriksaan peserta.",
                        )
                    }
                }
            }
        }
    }

    private fun buildPayload(
        state: ExaminationUiState,
        ctx: ExaminationFormContext,
    ): ExaminationInputPayload {
        val catSpecific = when (ctx.formGroup) {
            ExaminationFormGroup.BAYI_BALITA -> CategorySpecificExamDetails(
                bayiBalita = BayiBalitaExamDetails(
                    appetiteStatus = state.bayiAppetiteStatus,
                    activityStatus = state.bayiActivityStatus,
                    developmentObservation = state.bayiDevelopmentObservation,
                    additionalObservation = state.bayiAdditionalObservation,
                ),
            )
            ExaminationFormGroup.IBU_HAMIL -> CategorySpecificExamDetails(
                ibuHamil = IbuHamilExamDetails(
                    pregnancyComplaintSummary = state.hamilComplaintSummary,
                    fetalMovementNote = state.hamilFetalMovementNote,
                    maternalPregnancyNote = state.hamilMaternalNote,
                    nutritionSupportNote = state.hamilNutritionNote,
                ),
            )
            ExaminationFormGroup.IBU_NIFAS_MENYUSUI -> CategorySpecificExamDetails(
                ibuNifas = IbuNifasExamDetails(
                    postpartumRecoveryStatus = state.nifasRecoveryStatus,
                    breastfeedingStatus = state.nifasBreastfeedingStatus,
                    postpartumComplaint = state.nifasComplaint,
                    lactationObservation = state.nifasLactationObservation,
                ),
            )
            ExaminationFormGroup.LANSIA -> CategorySpecificExamDetails(
                lansia = LansiaExamDetails(
                    dailyActivityStatus = state.lansiaDailyActivityStatus,
                    mobilityObservation = state.lansiaMobilityObservation,
                    chronicComplaintNote = state.lansiaChronicComplaintNote,
                    elderlySupportNote = state.lansiaSupportNote,
                ),
            )
        }

        // Pastikan aktor tanpa izin klinis tidak mengirim mutasi field klinis jika hanya memuat data sebelumnya
        val clinicalFindingToSend = if (ctx.canRecordClinicalFinding) state.clinicalFinding else ctx.existingRecord?.clinicalFinding
        val assessmentToSend = if (ctx.canRecordProfessionalAssessment) state.professionalAssessment else ctx.existingRecord?.professionalAssessment
        val followUpStatusToSend = if (ctx.canRecordFollowUp) state.followUpStatus else ctx.existingRecord?.followUpStatus
        val followUpPlanToSend = if (ctx.canRecordFollowUp) state.followUpPlan else ctx.existingRecord?.followUpPlan

        return ExaminationInputPayload(
            complaintStatus = state.complaintStatus,
            complaintText = state.complaintText,
            generalCondition = state.generalCondition,
            visibleObservationNote = state.visibleObservationNote,
            kaderAdminNote = state.kaderAdminNote,
            summaryNote = state.summaryNote,
            categorySpecific = catSpecific,
            clinicalFinding = clinicalFindingToSend,
            professionalAssessment = assessmentToSend,
            followUpStatus = followUpStatusToSend,
            followUpPlan = followUpPlanToSend,
            needsAttentionFlag = state.needsAttentionFlag,
            workflowStatus = state.workflowStatus,
            selectedDangerSigns = state.selectedDangerSigns,
            referralRequested = false,
            referralReason = null,
            referralDestination = null,
        )
    }

    private fun handleRemoteError(err: ExaminationRemoteOutcome.Error) {
        _uiState.update {
            it.copy(
                isSubmitting = false,
                fieldErrors = err.fieldErrors,
                errorMessage = err.message,
            )
        }
    }

    private fun handleLocalException(ex: Exception) {
        if (ex is ExaminationValidationException) {
            _uiState.update {
                it.copy(
                    isSubmitting = false,
                    fieldErrors = ex.fieldErrors,
                    errorMessage = ex.message,
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isSubmitting = false,
                    errorMessage = ex.message ?: "Gagal menyimpan catatan pemeriksaan.",
                )
            }
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appCtx = context.applicationContext
                    val hostManager = LocalHostServerManager.getInstance(appCtx)
                    return ExaminationViewModel(
                        hostExaminationManager = hostManager.examinationManager,
                        clientExaminationRepository = ClientExaminationRepository(appCtx),
                        localSessionStore = ClientUserSessionStore(appCtx),
                    ) as T
                }
            }
    }
}
