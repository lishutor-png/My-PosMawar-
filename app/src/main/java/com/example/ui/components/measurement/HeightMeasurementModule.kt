package com.example.ui.components.measurement

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * MODUL PENGUKURAN TINGGI BADAN (POLA DASAR / TEMPLATE REFERENSI)
 *
 * File ini menjadi contoh standar (template) untuk membuat modul pengukuran baru.
 * Untuk menambah jenis pengukuran lain di masa depan:
 * 1. Salin file ini menjadi `<Nama>MeasurementModule.kt`.
 * 2. Sesuaikan konstanta `UNIT`, `MIN_VALUE`, `MAX_VALUE`, dan pesan validasi.
 * 3. Sambungkan state, fungsi simpan tunggal, dan riwayat terpisah di `MeasurementViewModel`.
 *
 * Modul ini berdiri sendiri: menyimpan Tinggi Badan tidak akan menimpa Berat Badan
 * maupun Lingkar Kepala pada tabel `measurements`.
 */
object HeightMeasurementSpec {
    const val LABEL = "Tinggi Badan"
    const val UNIT = "cm"
    const val MIN_VALUE = 30.0
    const val MAX_VALUE = 250.0

    fun validate(rawInput: String): SingleMeasurementValidation {
        if (rawInput.isBlank()) {
            return SingleMeasurementValidation.Invalid("Tinggi badan wajib diisi.")
        }
        val parsed = parseIndonesianMeasurementDecimal(rawInput)
            ?: return SingleMeasurementValidation.Invalid("Format angka tinggi badan tidak valid. Contoh: 72,5")
        if (parsed < MIN_VALUE || parsed > MAX_VALUE) {
            return SingleMeasurementValidation.Invalid(
                "Tinggi badan harus berada di rentang 30 - 250 cm.",
            )
        }
        return SingleMeasurementValidation.Valid(parsed)
    }
}

@Composable
fun HeightMeasurementSection(
    state: SingleMeasurementModuleState,
    onInputChange: (String) -> Unit,
    onSaveClick: () -> Unit,
    modifier: Modifier = Modifier,
    saveEnabled: Boolean = true,
    label: String = "Panjang / Tinggi Badan (cm)",
    extraContent: @Composable (() -> Unit)? = null,
) {
    SingleMeasurementModuleCard(
        title = HeightMeasurementSpec.LABEL,
        unit = HeightMeasurementSpec.UNIT,
        inputLabel = label,
        placeholder = "Contoh: 72,5",
        helperRangeText = "Satuan cm • Rentang wajar: 30 – 250 cm",
        icon = Icons.Outlined.Straighten,
        state = state,
        onInputChange = onInputChange,
        onSaveClick = onSaveClick,
        inputTestTag = "measurement_input_height",
        saveButtonTestTag = "measurement_save_height_button",
        historySectionTestTag = "measurement_history_height",
        cardTestTag = "measurement_module_height",
        saveEnabled = saveEnabled,
        saveButtonLabel = "Simpan Tinggi Badan",
        extraContent = extraContent,
        modifier = modifier,
    )
}
