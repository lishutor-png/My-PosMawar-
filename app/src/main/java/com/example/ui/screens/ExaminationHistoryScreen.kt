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
import com.example.core.examination.ExaminationRecordSummary
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.examinationWorkflowBadgeTone
import com.example.ui.viewmodel.ExaminationHistoryRangePreset
import com.example.ui.viewmodel.ExaminationViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExaminationHistoryScreen(
    viewModel: ExaminationViewModel,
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
                        text = "Riwayat Pemeriksaan Peserta",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("examination_history_back_button"),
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
                        modifier = Modifier.testTag("examination_history_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan riwayat pemeriksaan",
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
                            title = "Masuk Akun Diperlukan",
                            description = "Silakan masuk untuk melihat riwayat pemeriksaan peserta lintas sesi.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewHistory) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Riwayat Ditolak",
                            description = "Akun Anda tidak memiliki izin examinations.view_history.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (bundle == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Riwayat Pemeriksaan Tidak Tersedia",
                            description = "Sedang memuat riwayat pemeriksaan peserta dari Host.",
                        )
                    }
                } else {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                PosMawarBadge(
                                    text = "${bundle.participantCode} • ${bundle.currentCategoryLabel}",
                                    tone = BadgeTone.PRIMARY,
                                )
                                Text(
                                    text = bundle.participantName,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Tanggal lahir: ${bundle.birthDate} • Total riwayat: ${bundle.records.size} kunjungan",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Filter Rentang Tanggal",
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ExaminationHistoryRangePreset.entries.forEach { preset ->
                                    FilterChip(
                                        selected = uiState.historyPreset == preset,
                                        onClick = { viewModel.selectHistoryPreset(participantId, preset) },
                                        label = { Text(preset.label) },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("exam_history_filter_${preset.name.lowercase()}"),
                                    )
                                }
                            }
                            if (uiState.historyPreset == ExaminationHistoryRangePreset.KUSTOM) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = uiState.historyFromDateInput,
                                        onValueChange = { viewModel.updateHistoryCustomDates(it, uiState.historyToDateInput) },
                                        label = { Text("Dari (YYYY-MM-DD)") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = uiState.historyToDateInput,
                                        onValueChange = { viewModel.updateHistoryCustomDates(uiState.historyFromDateInput, it) },
                                        label = { Text("Sampai (YYYY-MM-DD)") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Button(
                                    onClick = { viewModel.loadParticipantHistory(participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("exam_history_apply_custom_filter_button"),
                                ) {
                                    Text("Terapkan Filter Tanggal")
                                }
                            }
                        }
                    }

                    if (bundle.records.isEmpty()) {
                        item {
                            SessionEmptyStateCard(
                                title = "Belum Ada Riwayat Pemeriksaan",
                                description = "Peserta belum memiliki catatan pemeriksaan pada rentang tanggal yang dipilih.",
                            )
                        }
                    } else {
                        items(bundle.records, key = { it.examinationId }) { rec ->
                            HistoryExaminationCard(
                                record = rec,
                                onClick = { onOpenDetail(rec.examinationId) },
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
private fun HistoryExaminationCard(
    record: ExaminationRecordSummary,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("examination_history_card_${record.examinationId}"),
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
                    text = record.workflowStatusLabel,
                    tone = examinationWorkflowBadgeTone(record.workflowStatus),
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
            if (!record.complaintText.isNullOrBlank()) {
                Text(
                    text = "Keluhan: ${record.complaintText}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Text(
                text = "Petugas: ${record.recordedByName ?: "-"} • ${formatVisitDateTime(record.examinedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
