package com.example.ui.components.measurement

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Kontrak dasar bersama untuk komponen pengukuran modular mandiri PosMawar.
 *
 * Setiap jenis pengukuran baru (misalnya LiLA, Lingkar Perut, Suhu Tubuh)
 * cukup membuat file baru dengan menyalin pola [HeightMeasurementModule.kt].
 */
data class SingleMeasurementHistoryItem(
    val measurementId: String,
    val visitId: String,
    val sessionCode: String,
    val sessionTitle: String,
    val measuredAtEpochMs: Long,
    val valueNumeric: Double,
    val unit: String,
    val recordedByName: String?,
    val notes: String? = null,
    val statusLabel: String = "Tersimpan",
)

data class SingleMeasurementModuleState(
    val input: String = "",
    val notes: String = "",
    val errorText: String? = null,
    val successText: String? = null,
    val isSaving: Boolean = false,
    val history: List<SingleMeasurementHistoryItem> = emptyList(),
)

sealed class SingleMeasurementValidation {
    data class Valid(val value: Double) : SingleMeasurementValidation()
    data class Invalid(val message: String) : SingleMeasurementValidation()
}

/**
 * Parser desimal lokal Indonesia yang mendukung koma (`,`) dan titik (`.`) tanpa merusak angka kosong.
 */
fun parseIndonesianMeasurementDecimal(raw: String): Double? {
    val clean = raw.trim().replace(" ", "")
    if (clean.isEmpty()) return null
    val normalized = clean.replace(',', '.')
    if (normalized.count { it == '.' } > 1) return null
    return normalized.toDoubleOrNull()
}

fun formatSingleMeasurementValue(value: Double, unit: String): String {
    val formatted = if (value % 1.0 == 0.0) {
        value.toLong().toString()
    } else {
        String.format(Locale.forLanguageTag("id-ID"), "%.1f", value)
    }
    return "$formatted $unit"
}

private fun formatHistoryDate(epochMs: Long): String {
    if (epochMs <= 0L) return "-"
    return SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.forLanguageTag("id-ID"))
        .format(Date(epochMs))
}

/**
 * Kartu UI mandiri yang dapat digunakan ulang untuk setiap modul pengukuran.
 * Menyediakan kolom input angka + satuan, validasi, tombol simpan khusus metrik ini,
 * serta daftar riwayat terpisah milik metrik ini saja.
 */
@Composable
fun SingleMeasurementModuleCard(
    title: String,
    unit: String,
    inputLabel: String,
    placeholder: String,
    helperRangeText: String,
    icon: ImageVector,
    state: SingleMeasurementModuleState,
    onInputChange: (String) -> Unit,
    onSaveClick: () -> Unit,
    inputTestTag: String,
    saveButtonTestTag: String,
    historySectionTestTag: String,
    cardTestTag: String,
    modifier: Modifier = Modifier,
    saveEnabled: Boolean = true,
    saveButtonLabel: String = "Simpan $title",
    extraContent: @Composable (() -> Unit)? = null,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag(cardTestTag),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                PosMawarBadge(text = unit, tone = BadgeTone.PRIMARY)
            }

            OutlinedTextField(
                value = state.input,
                onValueChange = onInputChange,
                label = { Text(inputLabel) },
                placeholder = { Text(placeholder) },
                suffix = {
                    Text(
                        text = unit,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                singleLine = true,
                isError = state.errorText != null,
                supportingText = {
                    Text(
                        text = state.errorText ?: helperRangeText,
                        color = if (state.errorText != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                trailingIcon = if (state.input.isNotEmpty()) {
                    {
                        IconButton(onClick = { onInputChange("") }) {
                            Icon(
                                imageVector = Icons.Outlined.Clear,
                                contentDescription = "Bersihkan $title",
                            )
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(inputTestTag),
            )

            extraContent?.invoke()

            state.successText?.let { msg ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircleOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            Button(
                onClick = onSaveClick,
                enabled = saveEnabled && !state.isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(saveButtonTestTag),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Save,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (state.isSaving) "Menyimpan..." else saveButtonLabel,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(historySectionTestTag),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Riwayat $title (${state.history.size})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (state.history.isEmpty()) {
                    Text(
                        text = "Belum ada riwayat $title tersimpan untuk peserta ini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    state.history.take(5).forEach { entry ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = formatSingleMeasurementValue(entry.valueNumeric, entry.unit),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "${formatHistoryDate(entry.measuredAtEpochMs)} • ${entry.sessionCode}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (!entry.recordedByName.isNullOrBlank()) {
                                        Text(
                                            text = "Petugas: ${entry.recordedByName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                PosMawarBadge(
                                    text = entry.statusLabel,
                                    tone = BadgeTone.SUCCESS,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
