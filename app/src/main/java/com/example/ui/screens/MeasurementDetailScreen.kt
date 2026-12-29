package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import com.example.core.measurement.MeasurementFormGroup
import com.example.core.measurement.MeasurementRecordSummary
import com.example.core.measurement.MeasurementValidationEngine
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.MeasurementViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MeasurementDetailScreen(
    viewModel: MeasurementViewModel,
    measurementId: String,
    onEditMeasurement: (visitId: String, measurementGroupId: String) -> Unit,
    onOpenParticipantHistory: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    canCreateFollowUp: Boolean = false,
    canViewFollowUps: Boolean = false,
    onCreateFollowUpFromMeasurement: (participantId: String, visitId: String, measurementGroupId: String) -> Unit = { _, _, _ -> },
    onOpenParticipantFollowUpHistory: (String) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(measurementId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadMeasurementDetail(measurementId)
    }

    val record = uiState.detailRecord

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Detail Pengukuran",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("measurement_detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadMeasurementDetail(measurementId) },
                        modifier = Modifier.testTag("measurement_detail_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan detail pengukuran",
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
                if (uiState.isLoadingDetail) {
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

                uiState.statusMessage?.let { msg ->
                    item {
                        VisitQueueFeedbackBanner(
                            message = msg,
                            isError = false,
                            onDismiss = viewModel::clearMessages,
                        )
                    }
                }

                if (uiState.activeUserSession == null) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Masuk Akun Kader Diperlukan",
                            description = "Silakan masuk untuk melihat detail hasil pengukuran peserta.",
                            actionLabel = "Masuk Akun Kader",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewMeasurement) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = "Akun Anda tidak memiliki izin measurements.view.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (record == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Data Pengukuran Tidak Ditemukan",
                            description = "Hasil pengukuran sedang dimuat atau tidak tersedia.",
                        )
                    }
                } else {
                    item {
                        MeasurementDetailMainCard(record = record)
                    }

                    item {
                        MeasurementDetailAuditCard(record = record)
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (uiState.canEditMeasurement) {
                                Button(
                                    onClick = { onEditMeasurement(record.visitId, record.measurementGroupId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("measurement_detail_edit_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Koreksi Pengukuran")
                                }
                            }
                            if (uiState.canViewHistory) {
                                OutlinedButton(
                                    onClick = { onOpenParticipantHistory(record.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("measurement_detail_history_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.History,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Lihat Riwayat Pengukuran Peserta")
                                }
                            }
                            if (canCreateFollowUp) {
                                OutlinedButton(
                                    onClick = {
                                        onCreateFollowUpFromMeasurement(
                                            record.participantId,
                                            record.visitId,
                                            record.measurementGroupId,
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("measurement_detail_create_followup_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AssignmentTurnedIn,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Buat Tindak Lanjut dari Pengukuran")
                                }
                            }
                            if (canViewFollowUps) {
                                OutlinedButton(
                                    onClick = { onOpenParticipantFollowUpHistory(record.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("measurement_detail_followup_history_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.History,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Riwayat Tindak Lanjut Peserta")
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MeasurementDetailMainCard(record: MeasurementRecordSummary) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PosMawarBadge(
                    text = "${record.participantCode} • ${record.categoryLabel}",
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
                text = record.participantName,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Sesi ${record.sessionCode} • ${record.sessionTitle} (${record.sessionDate})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            MeasurementDetailRow(
                "Berat Badan",
                record.weightKg?.let { "${MeasurementValidationEngine.formatIndonesianDecimal(it)} kg" } ?: "-",
            )

            when (record.formGroup) {
                MeasurementFormGroup.BAYI_BALITA -> {
                    MeasurementDetailRow(
                        record.heightMethodLabel ?: "Panjang / Tinggi Badan",
                        record.lengthOrHeightCm?.let { "${MeasurementValidationEngine.formatIndonesianDecimal(it)} cm" } ?: "-",
                    )
                    MeasurementDetailRow(
                        "Posisi Ukur",
                        record.measurementPositionLabel ?: "Tidak dicatat",
                    )
                    MeasurementDetailRow(
                        "Lingkar Kepala",
                        record.headCircumferenceCm?.let { "${MeasurementValidationEngine.formatIndonesianDecimal(it)} cm" } ?: "-",
                    )
                    MeasurementDetailRow(
                        "Usia Saat Ukur",
                        record.ageAtMeasurementMonths?.let {
                            "${MeasurementValidationEngine.formatIndonesianDecimal(it, 1)} bulan"
                        } ?: "-",
                    )
                }

                MeasurementFormGroup.IBU_HAMIL -> {
                    MeasurementDetailRow(
                        "Lingkar Lengan Atas (LiLA)",
                        record.lilaCm?.let { "${MeasurementValidationEngine.formatIndonesianDecimal(it)} cm" } ?: "-",
                    )
                }

                MeasurementFormGroup.IBU_NIFAS_MENYUSUI -> Unit

                MeasurementFormGroup.LANSIA -> {
                    MeasurementDetailRow(
                        "Tinggi Badan",
                        record.lengthOrHeightCm?.let { "${MeasurementValidationEngine.formatIndonesianDecimal(it)} cm" } ?: "-",
                    )
                    MeasurementDetailRow("Tekanan Darah", record.bpDisplayText)
                    MeasurementDetailRow("Gula Darah", record.bloodGlucoseDisplayText)
                }
            }

            MeasurementDetailRow("Catatan Pengukuran", record.notes ?: "-")
        }
    }
}

@Composable
private fun MeasurementDetailAuditCard(record: MeasurementRecordSummary) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Jejak Pencatatan Host",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            MeasurementDetailRow("Petugas Pengukur", record.recordedByName ?: "-")
            MeasurementDetailRow("Waktu Pengukuran (Host)", formatVisitDateTime(record.measuredAt))
            MeasurementDetailRow("Perangkat Pengirim", record.deviceName ?: record.deviceId ?: "-")
            MeasurementDetailRow("Versi Rekaman", "v${record.version}")
            if (record.confirmExtremeAcknowledged) {
                MeasurementDetailRow("Konfirmasi Nilai Ekstrem", "Dikonfirmasi kader saat input")
            }
            if (record.correctedAt != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                MeasurementDetailRow("Dikoreksi Oleh", record.correctedByName ?: "-")
                MeasurementDetailRow("Waktu Koreksi", formatVisitDateTime(record.correctedAt))
                MeasurementDetailRow("Alasan Koreksi", record.correctionReason ?: "-")
            }
            if (record.correctionHistory.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                Text(
                    text = "Riwayat Koreksi (${record.correctionHistory.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("measurement_detail_correction_history_title"),
                )
                record.correctionHistory.forEach { entry ->
                    val verLabel = if (entry.previousVersion != null && entry.newVersion != null) {
                        " [v${entry.previousVersion} → v${entry.newVersion}]"
                    } else {
                        ""
                    }
                    Text(
                        text = "• ${formatVisitDateTime(entry.correctedAt)} — ${entry.correctedByName}$verLabel: ${entry.summary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun MeasurementDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.55f),
        )
    }
}
