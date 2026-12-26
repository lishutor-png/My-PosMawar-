package com.example.ui.components.measurement

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * MODUL PENGUKURAN LINGKAR KEPALA (berdiri sendiri, mengikuti pola `HeightMeasurementModule.kt`).
 * Menyimpan Lingkar Kepala tidak menimpa Tinggi Badan maupun Berat Badan.
 */
object HeadCircumferenceMeasurementSpec {
    const val LABEL = "Lingkar Kepala"
    const val UNIT = "cm"
    const val MIN_VALUE = 20.0
    const val MAX_VALUE = 80.0

    fun validate(rawInput: String): SingleMeasurementValidation {
        if (rawInput.isBlank()) {
            return SingleMeasurementValidation.Invalid("Lingkar kepala wajib diisi.")
        }
        val parsed = parseIndonesianMeasurementDecimal(rawInput)
            ?: return SingleMeasurementValidation.Invalid("Format angka lingkar kepala tidak valid. Contoh: 44,2")
        if (parsed < MIN_VALUE || parsed > MAX_VALUE) {
            return SingleMeasurementValidation.Invalid(
                "Lingkar kepala harus berada di rentang 20 - 80 cm.",
            )
        }
        return SingleMeasurementValidation.Valid(parsed)
    }
}

@Composable
fun HeadCircumferenceMeasurementSection(
    state: SingleMeasurementModuleState,
    onInputChange: (String) -> Unit,
    onSaveClick: () -> Unit,
    modifier: Modifier = Modifier,
    saveEnabled: Boolean = true,
) {
    SingleMeasurementModuleCard(
        title = HeadCircumferenceMeasurementSpec.LABEL,
        unit = HeadCircumferenceMeasurementSpec.UNIT,
        inputLabel = "Lingkar Kepala (cm)",
        placeholder = "Contoh: 44,2",
        helperRangeText = "Satuan cm • Rentang wajar: 20 – 80 cm",
        icon = Icons.Outlined.HealthAndSafety,
        state = state,
        onInputChange = onInputChange,
        onSaveClick = onSaveClick,
        inputTestTag = "measurement_input_head_circ",
        saveButtonTestTag = "measurement_save_head_circ_button",
        historySectionTestTag = "measurement_history_head_circ",
        cardTestTag = "measurement_module_head_circ",
        saveEnabled = saveEnabled,
        saveButtonLabel = "Simpan Lingkar Kepala",
        modifier = modifier,
    )
}
