package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalHospital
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
import com.example.core.service.ServiceRecordSummary
import com.example.core.visit.VisitDetailBundle
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.ExamPairRow
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.serviceStatusBadgeTone
import com.example.ui.viewmodel.ServiceViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ServiceDetailScreen(
    viewModel: ServiceViewModel,
    serviceId: String,
    onEditService: (visitId: String, serviceId: String) -> Unit,
    onStageCompleted: (ServiceRecordSummary, VisitDetailBundle) -> Unit = { _, _ -> },
    onOpenParticipantHistory: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    canCreateFollowUp: Boolean = false,
    canCreateReferral: Boolean = false,
    canViewFollowUps: Boolean = false,
    onCreateFollowUpFromService: (participantId: String, visitId: String, serviceId: String) -> Unit = { _, _, _ -> },
    onCreateReferralFromService: (participantId: String, visitId: String, serviceId: String) -> Unit = { _, _, _ -> },
    onOpenParticipantFollowUpHistory: (String) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(serviceId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadServiceDetail(serviceId)
    }

    val record = uiState.detailRecord

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Detail Layanan Posyandu",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("service_detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadServiceDetail(serviceId) },
                        modifier = Modifier.testTag("service_detail_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan detail layanan",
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
                    .fillMaxSize()
                    .testTag("service_detail_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isLoadingDetail || uiState.isSubmitting) {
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
                            title = "Masuk Akun Diperlukan",
                            description = "Silakan masuk akun kader untuk melihat detail pelayanan Posyandu.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewService) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = "Akun Anda tidak memiliki izin services.view.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (record == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Catatan Pelayanan Tidak Ditemukan",
                            description = "Data layanan sedang dimuat atau belum tercatat pada kunjungan ini.",
                        )
                    }
                } else {
                    if (uiState.visitServices.size > 1) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Pelayanan Lain pada Kunjungan Ini (${uiState.visitServices.size}):",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    uiState.visitServices.forEach { sibling ->
                                        FilterChip(
                                            selected = sibling.serviceId == record.serviceId,
                                            onClick = { viewModel.loadServiceDetail(sibling.serviceId) },
                                            label = { Text(sibling.serviceName) },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("service_detail_sibling_${sibling.serviceId}"),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item { ServiceDetailMainCard(record = record) }

                    if (!record.productName.isNullOrBlank()) {
                        item { ServiceDetailProductCard(record = record) }
                    }

                    if (!record.followUpReason.isNullOrBlank() ||
                        !record.followUpType.isNullOrBlank() ||
                        !record.followUpNotes.isNullOrBlank() ||
                        (!record.followUpStatus.isNullOrBlank() && record.followUpStatus != DatabaseConstants.ServiceFollowUpStatus.NONE)
                    ) {
                        item { ServiceDetailFollowUpCard(record = record) }
                    }

                    item { ServiceDetailAuditCard(record = record) }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (uiState.canCompleteService && record.completedAt == null) {
                                Button(
                                    onClick = {
                                        viewModel.completeServiceStageForVisit(record.serviceId) { outcome ->
                                            onStageCompleted(outcome.record, outcome.visitDetail)
                                        }
                                    },
                                    enabled = !uiState.isSubmitting,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("service_detail_complete_button"),
                                ) {
                                    Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Selesaikan Tahap Meja Layanan")
                                }
                            }

                            if (uiState.canEditService) {
                                OutlinedButton(
                                    onClick = { onEditService(record.visitId, record.serviceId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("service_detail_edit_button"),
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Koreksi Catatan Layanan")
                                }
                            }

                            if (uiState.canViewServiceHistory) {
                                OutlinedButton(
                                    onClick = { onOpenParticipantHistory(record.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("service_detail_history_button"),
                                ) {
                                    Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Lihat Riwayat Layanan Peserta")
                                }
                            }

                            if (canCreateFollowUp) {
                                OutlinedButton(
                                    onClick = {
                                        onCreateFollowUpFromService(
                                            record.participantId,
                                            record.visitId,
                                            record.serviceId,
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("service_detail_create_followup_button"),
                                ) {
                                    Icon(Icons.Outlined.AssignmentTurnedIn, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Buat Tindak Lanjut dari Layanan")
                                }
                            }

                            if (canCreateReferral) {
                                OutlinedButton(
                                    onClick = {
                                        onCreateReferralFromService(
                                            record.participantId,
                                            record.visitId,
                                            record.serviceId,
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("service_detail_create_referral_button"),
                                ) {
                                    Icon(Icons.Outlined.LocalHospital, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Buat Rujukan dari Layanan")
                                }
                            }

                            if (canViewFollowUps) {
                                OutlinedButton(
                                    onClick = { onOpenParticipantFollowUpHistory(record.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("service_detail_followup_history_button"),
                                ) {
                                    Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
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
private fun ServiceDetailMainCard(record: ServiceRecordSummary) {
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
                    text = record.serviceStatusLabel,
                    tone = serviceStatusBadgeTone(record.serviceStatus),
                )
            }
            Text(
                text = record.serviceName,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "${record.participantName} • Sesi ${record.sessionCode} (${record.sessionDate})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ExamPairRow("Kode Pelayanan", record.serviceCode)
            ExamPairRow("Jenis Pencatatan", record.recordingKindLabel)
            ExamPairRow("Deskripsi", record.serviceDescription ?: "-")
            record.details.forEach { d ->
                val display = if (!d.unit.isNullOrBlank()) "${d.value} ${d.unit}" else d.value
                ExamPairRow(d.key.replace('_', ' '), display)
            }
            record.notProvidedReason?.let { ExamPairRow("Alasan Tidak Diberikan", it) }
            record.deferralReason?.let { ExamPairRow("Alasan Ditunda", it) }
            ExamPairRow("Catatan Pelayanan", record.notes ?: "-")
        }
    }
}

@Composable
private fun ServiceDetailProductCard(record: ServiceRecordSummary) {
    val qtyStr = record.productQuantity?.let { q ->
        if (q % 1.0 == 0.0) q.toInt().toString() else q.toString()
    } ?: "-"
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("service_detail_product_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Bantuan / Produk Diberikan",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            ExamPairRow("Nama Produk", record.productName ?: "-")
            ExamPairRow("Jumlah & Satuan", "$qtyStr ${record.productUnit.orEmpty()}".trim())
            record.productGivenAt?.let { ExamPairRow("Waktu Pemberian", formatVisitDateTime(it)) }
        }
    }
}

@Composable
private fun ServiceDetailFollowUpCard(record: ServiceRecordSummary) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("service_detail_followup_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Rekomendasi Tindak Lanjut",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            ExamPairRow("Status Tindak Lanjut", record.followUpStatusLabel ?: "-")
            ExamPairRow("Jenis Tindak Lanjut", record.followUpType ?: "-")
            ExamPairRow("Alasan", record.followUpReason ?: "-")
            ExamPairRow("Rencana Tanggal", record.followUpPlannedDate ?: "-")
            ExamPairRow("Diarahkan Oleh", record.followUpSuggestedByName ?: "-")
            ExamPairRow("Catatan Tindak Lanjut", record.followUpNotes ?: "-")
        }
    }
}

@Composable
private fun ServiceDetailAuditCard(record: ServiceRecordSummary) {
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
                text = "Jejak Pelayanan & Koreksi Host",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            ExamPairRow("Petugas Pemberi Layanan", record.providedByName ?: "-")
            ExamPairRow("Waktu Pelayanan (Host)", formatVisitDateTime(record.providedAt))
            ExamPairRow("Perangkat", record.deviceName ?: record.deviceId ?: "-")
            ExamPairRow("Status & Versi", "${record.recordStatusLabel} (v${record.version})")
            record.completedAt?.let {
                ExamPairRow("Tahap Pelayanan Selesai", "${record.completedByName ?: "-"} (${formatVisitDateTime(it)})")
            }
            if (record.correctedAt != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                ExamPairRow("Koreksi Terakhir", "${record.correctedByName ?: "-"} (${formatVisitDateTime(record.correctedAt)})")
                ExamPairRow("Alasan Koreksi", record.correctionReason ?: "-")
            }
            if (record.correctionHistory.isNotEmpty()) {
                Text(
                    text = "Riwayat Koreksi (${record.correctionHistory.size}):",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                record.correctionHistory.forEach { entry ->
                    Text(
                        text = "• ${formatVisitDateTime(entry.correctedAt)} — ${entry.correctedByName}: ${entry.reason} (${entry.summary})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
