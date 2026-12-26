package com.example.ui.components.measurement

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * MODUL PENGUKURAN BERAT BADAN (berdiri sendiri, mengikuti pola `HeightMeasurementModule.kt`).
 * Menyimpan Berat Badan tidak menimpa Tinggi Badan maupun Lingkar Kepala.
 */
object WeightMeasurementSpec {
    const val LABEL = "Berat Badan"
    const val UNIT = "kg"
    const val MIN_VALUE = 0.5
    const val MAX_VALUE = 300.0

    fun validate(rawInput: String): SingleMeasurementValidation {
        if (rawInput.isBlank()) {
            return SingleMeasurementValidation.Invalid("Berat badan wajib diisi.")
        }
        val parsed = parseIndonesianMeasurementDecimal(rawInput)
            ?: return SingleMeasurementValidation.Invalid("Format angka berat badan tidak valid. Contoh: 8,4")
        if (parsed < MIN_VALUE || parsed > MAX_VALUE) {
            return SingleMeasurementValidation.Invalid(
                "Berat badan harus berada di rentang 0,5 - 300 kg.",
            )
        }
        return SingleMeasurementValidation.Valid(parsed)
    }
}

@Composable
fun WeightMeasurementSection(
    state: SingleMeasurementModuleState,
    onInputChange: (String) -> Unit,
    onSaveClick: () -> Unit,
    modifier: Modifier = Modifier,
    saveEnabled: Boolean = true,
    placeholder: String = "Contoh: 8,4",
) {
    SingleMeasurementModuleCard(
        title = WeightMeasurementSpec.LABEL,
        unit = WeightMeasurementSpec.UNIT,
        inputLabel = "Berat Badan (kg)",
        placeholder = placeholder,
        helperRangeText = "Satuan kg • Rentang wajar: 0,5 – 300 kg",
        icon = Icons.Outlined.MonitorWeight,
        state = state,
        onInputChange = onInputChange,
        onSaveClick = onSaveClick,
        inputTestTag = "measurement_input_weight",
        saveButtonTestTag = "measurement_save_weight_button",
        historySectionTestTag = "measurement_history_weight",
        cardTestTag = "measurement_module_weight",
        saveEnabled = saveEnabled,
        saveButtonLabel = "Simpan Berat Badan",
        modifier = modifier,
    )
}
