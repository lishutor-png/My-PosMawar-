package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.measurement.ClientMeasurementRepository
import com.example.core.measurement.MeasurementFormContext
import com.example.core.measurement.MeasurementFormGroup
import com.example.core.measurement.MeasurementInputPayload
import com.example.core.measurement.MeasurementManager
import com.example.core.measurement.MeasurementRecordSummary
import com.example.core.measurement.MeasurementRemoteOutcome
import com.example.core.measurement.MeasurementValidationEngine
import com.example.core.measurement.MeasurementValidationException
import com.example.core.measurement.ParticipantMeasurementHistoryBundle
import com.example.core.measurement.SingleMetricRecordSummary
import com.example.core.measurement.TechnicalPlausibilityWarning
import com.example.core.model.DeviceMode
import com.example.core.visit.VisitDetailBundle
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.measurement.HeadCircumferenceMeasurementSpec
import com.example.ui.components.measurement.HeightMeasurementSpec
import com.example.ui.components.measurement.SingleMeasurementHistoryItem
import com.example.ui.components.measurement.SingleMeasurementValidation
import com.example.ui.components.measurement.WeightMeasurementSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MeasurementHistoryRangePreset(val label: String) {
    SEMUA("Semua Tanggal"),
    HARI_INI("Hari Ini"),
    TIGA_PULUH_HARI("30 Hari Terakhir"),
    KUSTOM("Rentang Tanggal"),
}

data class MeasurementUiState(
    val currentDeviceMode: DeviceMode = DeviceMode.UNCONFIGURED,
    val activeUserSession: ActiveUserSessionSnapshot? = null,
    val isLoadingForm: Boolean = false,
    val isSubmitting: Boolean = false,
    val formContext: MeasurementFormContext? = null,
    val editingMeasurementGroupId: String? = null,
    // Input fields (menggunakan string agar desimal koma ',' & titik '.' dan nilai kosong terjaga persis)
    val weightInput: String = "",
    val heightOrLengthInput: String = "",
    val headCircumferenceInput: String = "",
    val heightMethod: String? = null,
    val measurementPosition: String? = null,
    val lilaInput: String = "",
    val optionalBpEnabled: Boolean = false,
    val bpSystolicInput: String = "",
    val bpDiastolicInput: String = "",
    val optionalGlucoseEnabled: Boolean = false,
    val bloodGlucoseInput: String = "",
    val bloodGlucoseType: String? = null,
    val notesInput: String = "",
    val correctionReasonInput: String = "",
    val fieldErrors: Map<String, String> = emptyMap(),
    val pendingExtremeWarnings: List<TechnicalPlausibilityWarning> = emptyList(),
    val showExtremeConfirmDialog: Boolean = false,
    // Detail & History
    val isLoadingDetail: Boolean = false,
    val detailRecord: MeasurementRecordSummary? = null,
    val isLoadingHistory: Boolean = false,
    val historyBundle: ParticipantMeasurementHistoryBundle? = null,
    val historyPreset: MeasurementHistoryRangePreset = MeasurementHistoryRangePreset.SEMUA,
    val historyFromDateInput: String = "",
    val historyToDateInput: String = "",
    // Riwayat & status simpan terpisah per jenis pengukuran modular
    val heightHistory: List<SingleMeasurementHistoryItem> = emptyList(),
    val weightHistory: List<SingleMeasurementHistoryItem> = emptyList(),
    val headCircHistory: List<SingleMeasurementHistoryItem> = emptyList(),
    val savingMetricType: String? = null,
    val metricSuccessMessages: Map<String, String> = emptyMap(),
    // Feedback
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    fun hasPermission(permission: PosMawarPermission): Boolean {
        return activeUserSession?.hasPermission(permission) == true
    }

    val canCreateMeasurement: Boolean
        get() = hasPermission(PosMawarPermission.MEASUREMENTS_CREATE)

    val canEditMeasurement: Boolean
        get() = hasPermission(PosMawarPermission.MEASUREMENTS_EDIT)

    val canViewMeasurement: Boolean
        get() = hasPermission(PosMawarPermission.MEASUREMENTS_VIEW)

    val canViewHistory: Boolean
        get() = hasPermission(PosMawarPermission.MEASUREMENTS_VIEW_HISTORY)
}

class MeasurementViewModel(
    private val hostMeasurementManager: MeasurementManager,
    private val clientMeasurementRepository: ClientMeasurementRepository,
    private val localSessionStore: ClientUserSessionStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        MeasurementUiState(
            activeUserSession = localSessionStore.load(),
        ),
    )
    val uiState: StateFlow<MeasurementUiState> = _uiState.asStateFlow()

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

    fun dismissExtremeDialog() {
        _uiState.update {
            it.copy(
                showExtremeConfirmDialog = false,
                pendingExtremeWarnings = emptyList(),
            )
        }
    }

    fun loadForm(visitId: String, measurementIdToEdit: String? = null) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken
        if (token.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    isLoadingForm = false,
                    formContext = null,
                    errorMessage = "Silakan masuk akun kader terlebih dahulu untuk membuka formulir pengukuran.",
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
                    pendingExtremeWarnings = emptyList(),
                    showExtremeConfirmDialog = false,
                )
            }

            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientMeasurementRepository.getFormContext(visitId)) {
                    is MeasurementRemoteOutcome.Success -> applyLoadedFormContext(res.data, measurementIdToEdit)
                    is MeasurementRemoteOutcome.Error -> _uiState.update {
                        it.copy(
                            isLoadingForm = false,
                            errorMessage = res.message,
                        )
                    }
                }
            } else {
                try {
                    val ctx = hostMeasurementManager.getFormContext(
                        actorSessionToken = token,
                        visitId = visitId,
                    )
                    applyLoadedFormContext(ctx, measurementIdToEdit)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoadingForm = false,
                            errorMessage = ex.message ?: "Gagal memuat konteks formulir pengukuran.",
                        )
                    }
                }
            }
        }
    }

    private fun applyLoadedFormContext(
        ctx: MeasurementFormContext,
        measurementIdToEdit: String?,
    ) {
        val existing = ctx.existingRecord
        val isEditing = existing != null && !measurementIdToEdit.isNullOrBlank()
        if (isEditing && existing != null) {
            val hasBp = existing.bpSystolicMmHg != null && existing.bpDiastolicMmHg != null
            val hasGlucose = existing.bloodGlucoseMgDl != null && !existing.bloodGlucoseType.isNullOrBlank()
            _uiState.update {
                it.copy(
                    isLoadingForm = false,
                    formContext = ctx,
                    editingMeasurementGroupId = existing.measurementGroupId,
                    weightInput = MeasurementValidationEngine.formatInputEditableDecimal(existing.weightKg),
                    heightOrLengthInput = MeasurementValidationEngine.formatInputEditableDecimal(existing.lengthOrHeightCm),
                    headCircumferenceInput = MeasurementValidationEngine.formatInputEditableDecimal(existing.headCircumferenceCm),
                    heightMethod = existing.heightMethod ?: defaultHeightMethodFor(ctx),
                    measurementPosition = existing.measurementPosition,
                    lilaInput = MeasurementValidationEngine.formatInputEditableDecimal(existing.lilaCm),
                    optionalBpEnabled = hasBp,
                    bpSystolicInput = if (hasBp) MeasurementValidationEngine.formatInputEditableDecimal(existing.bpSystolicMmHg) else "",
                    bpDiastolicInput = if (hasBp) MeasurementValidationEngine.formatInputEditableDecimal(existing.bpDiastolicMmHg) else "",
                    optionalGlucoseEnabled = hasGlucose,
                    bloodGlucoseInput = if (hasGlucose) MeasurementValidationEngine.formatInputEditableDecimal(existing.bloodGlucoseMgDl) else "",
                    bloodGlucoseType = if (hasGlucose) existing.bloodGlucoseType else null,
                    notesInput = existing.notes.orEmpty(),
                    correctionReasonInput = "",
                    fieldErrors = emptyMap(),
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isLoadingForm = false,
                    formContext = ctx,
                    editingMeasurementGroupId = null,
                    weightInput = "",
                    heightOrLengthInput = "",
                    headCircumferenceInput = "",
                    heightMethod = defaultHeightMethodFor(ctx),
                    measurementPosition = null,
                    lilaInput = "",
                    optionalBpEnabled = false,
                    bpSystolicInput = "",
                    bpDiastolicInput = "",
                    optionalGlucoseEnabled = false,
                    bloodGlucoseInput = "",
                    bloodGlucoseType = null,
                    notesInput = "",
                    correctionReasonInput = "",
                    fieldErrors = emptyMap(),
                )
            }
        }
        loadSingleMeasurementHistories(ctx.participantId)
    }

    private fun defaultHeightMethodFor(ctx: MeasurementFormContext): String? {
        return when (ctx.formGroup) {
            MeasurementFormGroup.BAYI_BALITA -> {
                val months = ctx.ageMonthsExact
                if (months != null && months >= 24.0) {
                    DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN
                } else {
                    DatabaseConstants.MeasurementHeightMethod.PANJANG_BADAN
                }
            }
            MeasurementFormGroup.LANSIA -> DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN
            else -> null
        }
    }

    fun updateWeightInput(value: String) {
        _uiState.update {
            it.copy(
                weightInput = value,
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_WEIGHT,
                metricSuccessMessages = it.metricSuccessMessages - DatabaseConstants.MeasurementType.WEIGHT_KG,
            )
        }
    }

    fun updateHeightOrLengthInput(value: String) {
        _uiState.update {
            it.copy(
                heightOrLengthInput = value,
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_HEIGHT,
                metricSuccessMessages = it.metricSuccessMessages - DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM,
            )
        }
    }

    fun updateHeadCircumferenceInput(value: String) {
        _uiState.update {
            it.copy(
                headCircumferenceInput = value,
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_HEAD_CIRC,
                metricSuccessMessages = it.metricSuccessMessages - DatabaseConstants.MeasurementType.HEAD_CIRCUMFERENCE_CM,
            )
        }
    }

    fun loadSingleMeasurementHistories(participantId: String) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: return
        viewModelScope.launch {
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                val res = clientMeasurementRepository.getParticipantMeasurementHistory(participantId)
                if (res is MeasurementRemoteOutcome.Success) {
                    val records = res.data.records
                    _uiState.update {
                        it.copy(
                            heightHistory = records.mapNotNull { rec ->
                                rec.lengthOrHeightCm?.let { v ->
                                    SingleMeasurementHistoryItem(
                                        measurementId = "${rec.measurementGroupId}_h",
                                        visitId = rec.visitId,
                                        sessionCode = rec.sessionCode,
                                        sessionTitle = rec.sessionTitle,
                                        measuredAtEpochMs = rec.measuredAt,
                                        valueNumeric = v,
                                        unit = "cm",
                                        recordedByName = rec.recordedByName,
                                        notes = rec.notes,
                                        statusLabel = rec.recordStatusLabel,
                                    )
                                }
                            },
                            weightHistory = records.mapNotNull { rec ->
                                rec.weightKg?.let { v ->
                                    SingleMeasurementHistoryItem(
                                        measurementId = "${rec.measurementGroupId}_w",
                                        visitId = rec.visitId,
                                        sessionCode = rec.sessionCode,
                                        sessionTitle = rec.sessionTitle,
                                        measuredAtEpochMs = rec.measuredAt,
                                        valueNumeric = v,
                                        unit = "kg",
                                        recordedByName = rec.recordedByName,
                                        notes = rec.notes,
                                        statusLabel = rec.recordStatusLabel,
                                    )
                                }
                            },
                            headCircHistory = records.mapNotNull { rec ->
                                rec.headCircumferenceCm?.let { v ->
                                    SingleMeasurementHistoryItem(
                                        measurementId = "${rec.measurementGroupId}_hc",
                                        visitId = rec.visitId,
                                        sessionCode = rec.sessionCode,
                                        sessionTitle = rec.sessionTitle,
                                        measuredAtEpochMs = rec.measuredAt,
                                        valueNumeric = v,
                                        unit = "cm",
                                        recordedByName = rec.recordedByName,
                                        notes = rec.notes,
                                        statusLabel = rec.recordStatusLabel,
                                    )
                                }
                            },
                        )
                    }
                }
            } else {
                runCatching {
                    hostMeasurementManager.getParticipantSingleMeasurementHistories(token, participantId)
                }.onSuccess { bundle ->
                    _uiState.update {
                        it.copy(
                            heightHistory = bundle.heightHistory.map { item -> item.toUiHistoryItem() },
                            weightHistory = bundle.weightHistory.map { item -> item.toUiHistoryItem() },
                            headCircHistory = bundle.headCircumferenceHistory.map { item -> item.toUiHistoryItem() },
                        )
                    }
                }
            }
        }
    }

    fun saveHeightMeasurement() {
        val state = _uiState.value
        val ctx = state.formContext ?: return
        val validation = HeightMeasurementSpec.validate(state.heightOrLengthInput)
        if (validation is SingleMeasurementValidation.Invalid) {
            _uiState.update {
                it.copy(
                    fieldErrors = it.fieldErrors + (MeasurementValidationEngine.FIELD_HEIGHT to validation.message),
                    metricSuccessMessages = it.metricSuccessMessages - DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM,
                )
            }
            return
        }
        val numeric = (validation as SingleMeasurementValidation.Valid).value
        val extraText = buildMap {
            state.heightMethod?.takeIf { it.isNotBlank() }?.let {
                put(DatabaseConstants.MeasurementType.HEIGHT_METHOD, it)
            }
            state.measurementPosition?.takeIf { it.isNotBlank() }?.let {
                put(DatabaseConstants.MeasurementType.MEASUREMENT_POSITION, it)
            }
        }
        saveSingleMetricInternal(
            visitId = ctx.visitId,
            participantId = ctx.participantId,
            measurementType = DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM,
            fieldKey = MeasurementValidationEngine.FIELD_HEIGHT,
            label = HeightMeasurementSpec.LABEL,
            value = numeric,
            unit = HeightMeasurementSpec.UNIT,
            extraTextMetrics = extraText,
        )
    }

    fun saveWeightMeasurement() {
        val state = _uiState.value
        val ctx = state.formContext ?: return
        val validation = WeightMeasurementSpec.validate(state.weightInput)
        if (validation is SingleMeasurementValidation.Invalid) {
            _uiState.update {
                it.copy(
                    fieldErrors = it.fieldErrors + (MeasurementValidationEngine.FIELD_WEIGHT to validation.message),
                    metricSuccessMessages = it.metricSuccessMessages - DatabaseConstants.MeasurementType.WEIGHT_KG,
                )
            }
            return
        }
        val numeric = (validation as SingleMeasurementValidation.Valid).value
        saveSingleMetricInternal(
            visitId = ctx.visitId,
            participantId = ctx.participantId,
            measurementType = DatabaseConstants.MeasurementType.WEIGHT_KG,
            fieldKey = MeasurementValidationEngine.FIELD_WEIGHT,
            label = WeightMeasurementSpec.LABEL,
            value = numeric,
            unit = WeightMeasurementSpec.UNIT,
        )
    }

    fun saveHeadCircumferenceMeasurement() {
        val state = _uiState.value
        val ctx = state.formContext ?: return
        val validation = HeadCircumferenceMeasurementSpec.validate(state.headCircumferenceInput)
        if (validation is SingleMeasurementValidation.Invalid) {
            _uiState.update {
                it.copy(
                    fieldErrors = it.fieldErrors + (MeasurementValidationEngine.FIELD_HEAD_CIRC to validation.message),
                    metricSuccessMessages = it.metricSuccessMessages - DatabaseConstants.MeasurementType.HEAD_CIRCUMFERENCE_CM,
                )
            }
            return
        }
        val numeric = (validation as SingleMeasurementValidation.Valid).value
        saveSingleMetricInternal(
            visitId = ctx.visitId,
            participantId = ctx.participantId,
            measurementType = DatabaseConstants.MeasurementType.HEAD_CIRCUMFERENCE_CM,
            fieldKey = MeasurementValidationEngine.FIELD_HEAD_CIRC,
            label = HeadCircumferenceMeasurementSpec.LABEL,
            value = numeric,
            unit = HeadCircumferenceMeasurementSpec.UNIT,
        )
    }

    private fun saveSingleMetricInternal(
        visitId: String,
        participantId: String,
        measurementType: String,
        fieldKey: String,
        label: String,
        value: Double,
        unit: String,
        extraTextMetrics: Map<String, String> = emptyMap(),
    ) {
        val state = _uiState.value
        val token = state.activeUserSession?.sessionToken ?: run {
            _uiState.update { it.copy(errorMessage = "Sesi login kader diperlukan.") }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    savingMetricType = measurementType,
                    errorMessage = null,
                    fieldErrors = it.fieldErrors - fieldKey,
                    metricSuccessMessages = it.metricSuccessMessages - measurementType,
                )
            }

            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                val existingId = state.editingMeasurementGroupId ?: state.formContext?.existingRecord?.measurementGroupId
                val existing = state.formContext?.existingRecord
                if (existingId != null && existing != null) {
                    val mergedPayload = buildInputPayload(state, confirmExtremeValues = false).copy(
                        weightInput = if (measurementType == DatabaseConstants.MeasurementType.WEIGHT_KG) {
                            state.weightInput
                        } else {
                            MeasurementValidationEngine.formatInputEditableDecimal(existing.weightKg)
                        },
                        heightOrLengthInput = if (measurementType == DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM) {
                            state.heightOrLengthInput
                        } else {
                            MeasurementValidationEngine.formatInputEditableDecimal(existing.lengthOrHeightCm)
                        },
                        headCircumferenceInput = if (measurementType == DatabaseConstants.MeasurementType.HEAD_CIRCUMFERENCE_CM) {
                            state.headCircumferenceInput
                        } else {
                            MeasurementValidationEngine.formatInputEditableDecimal(existing.headCircumferenceCm)
                        },
                    )
                    val reason = state.correctionReasonInput.trim().ifBlank { "Pembaruan modular $label" }
                    when (val res = clientMeasurementRepository.updateMeasurement(existingId, mergedPayload, reason)) {
                        is MeasurementRemoteOutcome.Success -> {
                            _uiState.update {
                                it.copy(
                                    savingMetricType = null,
                                    formContext = it.formContext?.copy(existingRecord = res.data),
                                    metricSuccessMessages = it.metricSuccessMessages + (measurementType to "$label berhasil diperbarui di Host."),
                                )
                            }
                            loadSingleMeasurementHistories(participantId)
                        }
                        is MeasurementRemoteOutcome.Error -> _uiState.update {
                            it.copy(
                                savingMetricType = null,
                                fieldErrors = it.fieldErrors + (fieldKey to res.message),
                                errorMessage = res.message,
                            )
                        }
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            savingMetricType = null,
                            errorMessage = "Untuk perangkat Client, lengkapi data wajib kunjungan lalu ketuk 'Simpan & Lanjut ke Pemeriksaan' agar tersinkron ke Host.",
                        )
                    }
                }
            } else {
                try {
                    val saved = hostMeasurementManager.saveSingleMeasurement(
                        actorSessionToken = token,
                        visitId = visitId,
                        measurementType = measurementType,
                        valueNumeric = value,
                        unit = unit,
                        notes = state.notesInput.takeIf { it.isNotBlank() },
                        extraTextMetrics = extraTextMetrics,
                    )
                    _uiState.update {
                        it.copy(
                            savingMetricType = null,
                            metricSuccessMessages = it.metricSuccessMessages + (
                                measurementType to "$label (${saved.valueNumeric} ${saved.unit}) berhasil disimpan."
                                ),
                        )
                    }
                    loadSingleMeasurementHistories(participantId)
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            savingMetricType = null,
                            fieldErrors = it.fieldErrors + (fieldKey to (ex.message ?: "Gagal menyimpan $label.")),
                            errorMessage = ex.message ?: "Gagal menyimpan $label.",
                        )
                    }
                }
            }
        }
    }

    private fun SingleMetricRecordSummary.toUiHistoryItem(): SingleMeasurementHistoryItem =
        SingleMeasurementHistoryItem(
            measurementId = measurementId,
            visitId = visitId,
            sessionCode = sessionCode,
            sessionTitle = sessionTitle,
            measuredAtEpochMs = measuredAtEpochMs,
            valueNumeric = valueNumeric,
            unit = unit,
            recordedByName = recordedByName,
            notes = notes,
            statusLabel = statusLabel,
        )

    fun selectHeightMethod(method: String) {
        _uiState.update {
            it.copy(
                heightMethod = method,
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_HEIGHT_METHOD,
            )
        }
    }

    fun toggleMeasurementPosition(position: String) {
        _uiState.update {
            val next = if (it.measurementPosition == position) null else position
            it.copy(
                measurementPosition = next,
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_POSITION,
            )
        }
    }

    fun updateLilaInput(value: String) {
        _uiState.update {
            it.copy(
                lilaInput = value,
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_LILA,
            )
        }
    }

    fun setOptionalBpEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(
                optionalBpEnabled = enabled,
                bpSystolicInput = if (enabled) it.bpSystolicInput else "",
                bpDiastolicInput = if (enabled) it.bpDiastolicInput else "",
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_BP_SYSTOLIC - MeasurementValidationEngine.FIELD_BP_DIASTOLIC,
            )
        }
    }

    fun updateBpSystolicInput(value: String) {
        _uiState.update {
            it.copy(
                bpSystolicInput = value,
                optionalBpEnabled = it.optionalBpEnabled || value.isNotBlank(),
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_BP_SYSTOLIC,
            )
        }
    }

    fun updateBpDiastolicInput(value: String) {
        _uiState.update {
            it.copy(
                bpDiastolicInput = value,
                optionalBpEnabled = it.optionalBpEnabled || value.isNotBlank(),
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_BP_DIASTOLIC,
            )
        }
    }

    fun setOptionalGlucoseEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(
                optionalGlucoseEnabled = enabled,
                bloodGlucoseInput = if (enabled) it.bloodGlucoseInput else "",
                bloodGlucoseType = if (enabled) it.bloodGlucoseType else null,
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_BLOOD_GLUCOSE - MeasurementValidationEngine.FIELD_BLOOD_GLUCOSE_TYPE,
            )
        }
    }

    fun updateBloodGlucoseInput(value: String) {
        _uiState.update {
            it.copy(
                bloodGlucoseInput = value,
                optionalGlucoseEnabled = it.optionalGlucoseEnabled || value.isNotBlank(),
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_BLOOD_GLUCOSE,
            )
        }
    }

    fun selectBloodGlucoseType(type: String?) {
        _uiState.update {
            val next = if (it.bloodGlucoseType == type) null else type
            it.copy(
                bloodGlucoseType = next,
                optionalGlucoseEnabled = it.optionalGlucoseEnabled || next != null,
                fieldErrors = it.fieldErrors - MeasurementValidationEngine.FIELD_BLOOD_GLUCOSE_TYPE,
            )
        }
    }

    fun updateNotesInput(value: String) {
        _uiState.update { it.copy(notesInput = value) }
    }

    fun updateCorrectionReasonInput(value: String) {
        _uiState.update {
            it.copy(
                correctionReasonInput = value,
                fieldErrors = it.fieldErrors - "correction_reason",
            )
        }
    }

    fun submitMeasurement(
        confirmExtremeValues: Boolean = false,
        onSaved: (MeasurementRecordSummary, VisitDetailBundle?) -> Unit,
    ) {
        val state = _uiState.value
        val ctx = state.formContext ?: return
        val token = state.activeUserSession?.sessionToken ?: run {
            _uiState.update { it.copy(errorMessage = "Sesi login kader diperlukan.") }
            return
        }

        val payload = buildInputPayload(state, confirmExtremeValues)
        val localValidation = MeasurementValidationEngine.validate(
            categoryCode = ctx.categoryAtVisit,
            payload = payload,
        )

        val extraErrors = linkedMapOf<String, String>()
        extraErrors.putAll(localValidation.fieldErrors)
        val editingId = state.editingMeasurementGroupId
        if (editingId != null && state.correctionReasonInput.trim().length < 3) {
            extraErrors["correction_reason"] = "Alasan koreksi wajib diisi minimal 3 karakter."
        }

        if (extraErrors.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    fieldErrors = extraErrors,
                    errorMessage = extraErrors.values.firstOrNull() ?: "Periksa kembali isian formulir.",
                    showExtremeConfirmDialog = false,
                    pendingExtremeWarnings = emptyList(),
                )
            }
            return
        }

        if (localValidation.requiresExtremeConfirmation) {
            _uiState.update {
                it.copy(
                    fieldErrors = emptyMap(),
                    errorMessage = null,
                    pendingExtremeWarnings = localValidation.technicalWarnings,
                    showExtremeConfirmDialog = true,
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    errorMessage = null,
                    statusMessage = null,
                    fieldErrors = emptyMap(),
                    showExtremeConfirmDialog = false,
                    pendingExtremeWarnings = emptyList(),
                )
            }

            if (editingId != null) {
                val reason = state.correctionReasonInput.trim()
                if (state.currentDeviceMode == DeviceMode.CLIENT) {
                    when (val res = clientMeasurementRepository.updateMeasurement(editingId, payload, reason)) {
                        is MeasurementRemoteOutcome.Success -> {
                            _uiState.update {
                                it.copy(
                                    isSubmitting = false,
                                    detailRecord = res.data,
                                    statusMessage = "Koreksi pengukuran berhasil disimpan ke Host.",
                                )
                            }
                            onSaved(res.data, null)
                        }
                        is MeasurementRemoteOutcome.Error -> handleRemoteSubmitError(res)
                    }
                } else {
                    try {
                        val updated = hostMeasurementManager.updateMeasurement(
                            actorSessionToken = token,
                            measurementIdOrGroupId = editingId,
                            payload = payload,
                            correctionReason = reason,
                        )
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                detailRecord = updated,
                                statusMessage = "Koreksi pengukuran berhasil disimpan.",
                            )
                        }
                        onSaved(updated, null)
                    } catch (ex: Exception) {
                        handleLocalSubmitException(ex)
                    }
                }
            } else {
                if (state.currentDeviceMode == DeviceMode.CLIENT) {
                    when (
                        val res = clientMeasurementRepository.saveVisitMeasurement(
                            visitId = ctx.visitId,
                            payload = payload,
                            participantId = ctx.participantId,
                            sessionId = ctx.sessionId,
                        )
                    ) {
                        is MeasurementRemoteOutcome.Success -> {
                            _uiState.update {
                                it.copy(
                                    isSubmitting = false,
                                    detailRecord = res.data.record,
                                    statusMessage = "Pengukuran disimpan. Kunjungan berpindah ke tahap Pemeriksaan.",
                                )
                            }
                            onSaved(res.data.record, res.data.visitDetail)
                        }
                        is MeasurementRemoteOutcome.Error -> handleRemoteSubmitError(res)
                    }
                } else {
                    try {
                        val outcome = hostMeasurementManager.saveVisitMeasurement(
                            actorSessionToken = token,
                            visitId = ctx.visitId,
                            payload = payload,
                            expectedParticipantId = ctx.participantId,
                            expectedSessionId = ctx.sessionId,
                        )
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                detailRecord = outcome.record,
                                statusMessage = "Pengukuran disimpan. Kunjungan berpindah ke tahap Pemeriksaan.",
                            )
                        }
                        onSaved(outcome.record, outcome.visitDetail)
                    } catch (ex: Exception) {
                        handleLocalSubmitException(ex)
                    }
                }
            }
        }
    }

    private fun buildInputPayload(
        state: MeasurementUiState,
        confirmExtremeValues: Boolean,
    ): MeasurementInputPayload {
        val bpSys = if (state.optionalBpEnabled) state.bpSystolicInput else ""
        val bpDia = if (state.optionalBpEnabled) state.bpDiastolicInput else ""
        val glucVal = if (state.optionalGlucoseEnabled) state.bloodGlucoseInput else ""
        val glucType = if (state.optionalGlucoseEnabled) state.bloodGlucoseType else null
        return MeasurementInputPayload(
            weightInput = state.weightInput,
            heightOrLengthInput = state.heightOrLengthInput,
            headCircumferenceInput = state.headCircumferenceInput,
            heightMethod = state.heightMethod,
            measurementPosition = state.measurementPosition,
            lilaInput = state.lilaInput,
            bpSystolicInput = bpSys,
            bpDiastolicInput = bpDia,
            bloodGlucoseInput = glucVal,
            bloodGlucoseType = glucType,
            notes = state.notesInput,
            confirmExtremeValues = confirmExtremeValues,
        )
    }

    private fun handleRemoteSubmitError(err: MeasurementRemoteOutcome.Error) {
        if (err.requiresExtremeConfirmation) {
            _uiState.update {
                it.copy(
                    isSubmitting = false,
                    fieldErrors = err.fieldErrors,
                    pendingExtremeWarnings = err.technicalWarnings,
                    showExtremeConfirmDialog = true,
                    errorMessage = null,
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isSubmitting = false,
                    fieldErrors = err.fieldErrors,
                    errorMessage = err.message,
                )
            }
        }
    }

    private fun handleLocalSubmitException(ex: Exception) {
        if (ex is MeasurementValidationException && ex.code == "MEASUREMENT_EXTREME_CONFIRMATION_REQUIRED") {
            _uiState.update {
                it.copy(
                    isSubmitting = false,
                    fieldErrors = ex.fieldErrors,
                    pendingExtremeWarnings = ex.technicalWarnings,
                    showExtremeConfirmDialog = true,
                    errorMessage = null,
                )
            }
        } else if (ex is MeasurementValidationException) {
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
                    errorMessage = ex.message ?: "Gagal menyimpan data pengukuran.",
                )
            }
        }
    }

    fun loadMeasurementDetail(measurementIdOrGroupId: String) {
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
                when (val res = clientMeasurementRepository.getMeasurementDetail(measurementIdOrGroupId)) {
                    is MeasurementRemoteOutcome.Success -> _uiState.update {
                        it.copy(isLoadingDetail = false, detailRecord = res.data)
                    }
                    is MeasurementRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingDetail = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val rec = hostMeasurementManager.getMeasurementDetail(token, measurementIdOrGroupId)
                    _uiState.update { it.copy(isLoadingDetail = false, detailRecord = rec) }
                } catch (ex: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoadingDetail = false,
                            errorMessage = ex.message ?: "Gagal memuat detail pengukuran.",
                        )
                    }
                }
            }
        }
    }

    fun selectHistoryPreset(participantId: String, preset: MeasurementHistoryRangePreset) {
        val now = clock()
        val (fromIso, toIso) = when (preset) {
            MeasurementHistoryRangePreset.SEMUA -> "" to ""
            MeasurementHistoryRangePreset.HARI_INI -> {
                val today = MeasurementValidationEngine.formatDateIso(now)
                today to today
            }
            MeasurementHistoryRangePreset.TIGA_PULUH_HARI -> {
                val from = MeasurementValidationEngine.formatDateIso(now - 30L * 86_400_000L)
                val to = MeasurementValidationEngine.formatDateIso(now)
                from to to
            }
            MeasurementHistoryRangePreset.KUSTOM -> {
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
        if (preset != MeasurementHistoryRangePreset.KUSTOM) {
            loadParticipantHistory(participantId, fromIso, toIso)
        }
    }

    fun updateHistoryCustomDates(fromIso: String, toIso: String) {
        _uiState.update {
            it.copy(
                historyPreset = MeasurementHistoryRangePreset.KUSTOM,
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
                    errorMessage = "Silakan masuk akun kader terlebih dahulu untuk melihat riwayat pengukuran.",
                )
            }
            return
        }
        val cleanFrom = fromDateIso?.trim()?.takeIf { it.isNotEmpty() }
        val cleanTo = toDateIso?.trim()?.takeIf { it.isNotEmpty() }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingHistory = true, errorMessage = null) }
            if (state.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientMeasurementRepository.getParticipantMeasurementHistory(participantId, cleanFrom, cleanTo)) {
                    is MeasurementRemoteOutcome.Success -> _uiState.update {
                        it.copy(isLoadingHistory = false, historyBundle = res.data)
                    }
                    is MeasurementRemoteOutcome.Error -> _uiState.update {
                        it.copy(isLoadingHistory = false, errorMessage = res.message)
                    }
                }
            } else {
                try {
                    val bundle = hostMeasurementManager.getParticipantMeasurementHistory(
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
                            errorMessage = ex.message ?: "Gagal memuat riwayat pengukuran peserta.",
                        )
                    }
                }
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
                    return MeasurementViewModel(
                        hostMeasurementManager = hostManager.measurementManager,
                        clientMeasurementRepository = ClientMeasurementRepository(appCtx),
                        localSessionStore = ClientUserSessionStore(appCtx),
                    ) as T
                }
            }
    }
}
