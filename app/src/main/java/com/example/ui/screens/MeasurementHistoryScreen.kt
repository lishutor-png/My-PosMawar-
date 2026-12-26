package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.measurement.MeasurementComparisonSummary
import com.example.core.measurement.MeasurementRecordSummary
import com.example.core.measurement.MeasurementValidationEngine
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.MeasurementHistoryRangePreset
import com.example.ui.viewmodel.MeasurementViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeasurementHistoryScreen(
    viewModel: MeasurementViewModel,
    participantId: String,
    onOpenDetail: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(participantId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadParticipantHistory(participantId)
    }

    val bundle = uiState.historyBundle?.takeIf { it.participantId == participantId }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Riwayat Pengukuran Peserta",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("measurement_history_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadParticipantHistory(participantId) },
                        modifier = Modifier.testTag("measurement_history_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan riwayat pengukuran",
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 820.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isLoadingHistory) {
                    item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
                }

                uiState.errorMessage?.let { err ->
                    item {
                        VisitQueueFeedbackBanner(
                            message = err,
                            isError = true,
                            onDismiss = viewModel::clearMessages,
                        )
                    }
                }

                if (uiState.activeUserSession == null) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Masuk Akun Kader Diperlukan",
                            description = "Silakan masuk untuk melihat riwayat pengukuran peserta lintas sesi.",
                            actionLabel = "Masuk Akun Kader",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewHistory) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Riwayat Ditolak",
                            description = "Akun Anda tidak memiliki izin measurements.view_history.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (bundle == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Memuat Riwayat Pengukuran",
                            description = "Riwayat pengukuran sedang dimuat dari Host Posyandu.",
                        )
                    }
                } else {
                    // 1. Kartu ringkas identitas peserta (tanpa NIK)
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    PosMawarBadge(text = bundle.participantCode, tone = BadgeTone.PRIMARY)
                                    PosMawarBadge(text = bundle.currentCategoryLabel, tone = BadgeTone.ROSE)
                                }
                                Text(
                                    text = bundle.participantName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Tanggal Lahir: ${bundle.birthDate} • Total catatan ditampilkan: ${bundle.records.size}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // 2. Filter rentang tanggal
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MeasurementHistoryRangePreset.entries.forEach { preset ->
                                    FilterChip(
                                        selected = uiState.historyPreset == preset,
                                        onClick = { viewModel.selectHistoryPreset(participantId, preset) },
                                        label = { Text(preset.label) },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("history_preset_${preset.name.lowercase()}"),
                                    )
                                }
                            }

                            if (uiState.historyPreset == MeasurementHistoryRangePreset.KUSTOM) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = uiState.historyFromDateInput,
                                        onValueChange = { viewModel.updateHistoryCustomDates(it, uiState.historyToDateInput) },
                                        label = { Text("Dari (YYYY-MM-DD)") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("history_from_date_input"),
                                    )
                                    OutlinedTextField(
                                        value = uiState.historyToDateInput,
                                        onValueChange = { viewModel.updateHistoryCustomDates(uiState.historyFromDateInput, it) },
                                        label = { Text("Sampai (YYYY-MM-DD)") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("history_to_date_input"),
                                    )
                                }
                                Button(
                                    onClick = { viewModel.loadParticipantHistory(participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("history_apply_custom_filter_button"),
                                ) {
                                    Text("Terapkan Filter Tanggal")
                                }
                            }
                        }
                    }

                    // 3. Perbandingan numerik sederhana (Sebelumnya vs Sekarang, tanpa diagnosis)
                    bundle.comparison?.let { comp ->
                        item {
                            MeasurementComparisonCard(comparison = comp)
                        }
                    }

                    // 4. Daftar kronologis riwayat pengukuran lintas sesi
                    if (bundle.records.isEmpty()) {
                        item {
                            SessionEmptyStateCard(
                                title = "Belum Ada Riwayat Pengukuran",
                                description = "Peserta belum memiliki catatan pengukuran pada rentang tanggal yang dipilih.",
                            )
                        }
                    } else {
                        items(bundle.records, key = { it.measurementGroupId }) { rec ->
                            HistoryMeasurementCard(
                                record = rec,
                                onClick = { onOpenDetail(rec.measurementGroupId) },
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun MeasurementComparisonCard(comparison: MeasurementComparisonSummary) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("measurement_comparison_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Perbandingan Numerik Sebelumnya vs Terbaru",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = PosMawarThemeTokens.semantic.primaryText,
            )
            Text(
                text = "${comparison.previousRecord.sessionDate} -> ${comparison.currentRecord.sessionDate} (hanya selisih angka tanpa klasifikasi klinis)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            comparison.weightDeltaKg?.let { d ->
                DeltaRow(
                    label = "Berat Badan",
                    prev = "${MeasurementValidationEngine.formatIndonesianDecimal(comparison.previousRecord.weightKg)} kg",
                    curr = "${MeasurementValidationEngine.formatIndonesianDecimal(comparison.currentRecord.weightKg)} kg",
                    delta = formatSignedDelta(d, "kg"),
                )
            }
            comparison.heightDeltaCm?.let { d ->
                DeltaRow(
                    label = "Panjang / Tinggi",
                    prev = "${MeasurementValidationEngine.formatIndonesianDecimal(comparison.previousRecord.lengthOrHeightCm)} cm",
                    curr = "${MeasurementValidationEngine.formatIndonesianDecimal(comparison.currentRecord.lengthOrHeightCm)} cm",
                    delta = formatSignedDelta(d, "cm"),
                )
            }
            comparison.headCircDeltaCm?.let { d ->
                DeltaRow(
                    label = "Lingkar Kepala",
                    prev = "${MeasurementValidationEngine.formatIndonesianDecimal(comparison.previousRecord.headCircumferenceCm)} cm",
                    curr = "${MeasurementValidationEngine.formatIndonesianDecimal(comparison.currentRecord.headCircumferenceCm)} cm",
                    delta = formatSignedDelta(d, "cm"),
                )
            }
            comparison.lilaDeltaCm?.let { d ->
                DeltaRow(
                    label = "LiLA",
                    prev = "${MeasurementValidationEngine.formatIndonesianDecimal(comparison.previousRecord.lilaCm)} cm",
                    curr = "${MeasurementValidationEngine.formatIndonesianDecimal(comparison.currentRecord.lilaCm)} cm",
                    delta = formatSignedDelta(d, "cm"),
                )
            }
            comparison.bpSystolicDelta?.let { dSys ->
                val dDia = comparison.bpDiastolicDelta ?: 0.0
                DeltaRow(
                    label = "Tekanan Darah",
                    prev = comparison.previousRecord.bpDisplayText,
                    curr = comparison.currentRecord.bpDisplayText,
                    delta = "${formatSignedDelta(dSys, "", 0)}/${formatSignedDelta(dDia, "mmHg", 0)}",
                )
            }
            comparison.bloodGlucoseDelta?.let { d ->
                DeltaRow(
                    label = "Gula Darah",
                    prev = "${MeasurementValidationEngine.formatIndonesianDecimal(comparison.previousRecord.bloodGlucoseMgDl, 1)} mg/dL",
                    curr = "${MeasurementValidationEngine.formatIndonesianDecimal(comparison.currentRecord.bloodGlucoseMgDl, 1)} mg/dL",
                    delta = formatSignedDelta(d, "mg/dL", 1),
                )
            }
        }
    }
}

@Composable
private fun DeltaRow(label: String, prev: String, curr: String, delta: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(0.32f),
        )
        Text(
            text = "$prev -> $curr",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f),
        )
        Text(
            text = delta,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = PosMawarThemeTokens.semantic.primaryText,
            modifier = Modifier.weight(0.26f),
        )
    }
}

@Composable
private fun HistoryMeasurementCard(
    record: MeasurementRecordSummary,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("measurement_history_card_${record.measurementGroupId}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PosMawarBadge(
                    text = "${record.sessionDate} • ${record.categoryLabel}",
                    tone = BadgeTone.PRIMARY,
                )
                PosMawarBadge(
                    text = record.recordStatusLabel,
                    tone = if (record.recordStatus == DatabaseConstants.MeasurementRecordStatus.CORRECTED) {
                        BadgeTone.DEMO
                    } else {
                        BadgeTone.SUCCESS
                    },
                )
            }
            Text(
                text = "${record.sessionCode} • ${record.sessionTitle}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = record.primarySummaryLine,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Text(
                text = "Petugas: ${record.recordedByName ?: "-"} • ${formatVisitDateTime(record.measuredAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatSignedDelta(delta: Double, unit: String, maxDecimals: Int = 2): String {
    val sign = when {
        delta > 0.0 -> "+"
        delta < 0.0 -> "-"
        else -> ""
    }
    val absStr = MeasurementValidationEngine.formatIndonesianDecimal(kotlin.math.abs(delta), maxDecimals)
    return if (unit.isBlank()) "$sign$absStr" else "$sign$absStr $unit"
}
