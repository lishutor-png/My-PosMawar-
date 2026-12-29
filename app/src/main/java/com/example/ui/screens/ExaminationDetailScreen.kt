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
import androidx.compose.material.icons.outlined.LocalHospital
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
import com.example.core.examination.ExaminationFormGroup
import com.example.core.examination.ExaminationRecordSummary
import com.example.ui.components.BadgeTone
import com.example.ui.components.ExamPairRow
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.ReadOnlyMeasurementReferenceCard
import com.example.ui.components.examinationWorkflowBadgeTone
import com.example.ui.viewmodel.ExaminationViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExaminationDetailScreen(
    viewModel: ExaminationViewModel,
    examinationId: String,
    onEditExamination: (visitId: String, examinationId: String) -> Unit,
    onOpenParticipantHistory: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    canCreateFollowUp: Boolean = false,
    canCreateReferral: Boolean = false,
    canViewFollowUps: Boolean = false,
    onCreateFollowUpFromExam: (participantId: String, visitId: String, examinationId: String) -> Unit = { _, _, _ -> },
    onCreateReferralFromExam: (participantId: String, visitId: String, examinationId: String) -> Unit = { _, _, _ -> },
    onOpenParticipantFollowUpHistory: (String) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(examinationId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadExaminationDetail(examinationId)
    }

    val record = uiState.detailRecord

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Detail Pemeriksaan",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("examination_detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadExaminationDetail(examinationId) },
                        modifier = Modifier.testTag("examination_detail_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan detail pemeriksaan",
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
                            title = "Masuk Akun Diperlukan",
                            description = "Silakan masuk untuk melihat detail catatan pemeriksaan kesehatan.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewExamination) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = "Akun Anda tidak memiliki izin examinations.view.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (record == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Catatan Pemeriksaan Tidak Ditemukan",
                            description = "Data pemeriksaan sedang dimuat atau belum tercatat pada kunjungan ini.",
                        )
                    }
                } else {
                    item {
                        ExaminationDetailMainCard(record = record)
                    }

                    item {
                        ReadOnlyMeasurementReferenceCard(measurement = record.measurementReference)
                    }

                    item {
                        ExaminationDetailClinicalCard(record = record)
                    }

                    item {
                        ExaminationDetailAuditCard(record = record)
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (uiState.canEditExamination) {
                                Button(
                                    onClick = { onEditExamination(record.visitId, record.examinationId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("examination_detail_edit_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Koreksi Pemeriksaan")
                                }
                            }
                            if (uiState.canViewHistory) {
                                OutlinedButton(
                                    onClick = { onOpenParticipantHistory(record.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("examination_detail_history_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.History,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Lihat Riwayat Pemeriksaan Peserta")
                                }
                            }
                            if (canCreateFollowUp) {
                                OutlinedButton(
                                    onClick = {
                                        onCreateFollowUpFromExam(
                                            record.participantId,
                                            record.visitId,
                                            record.examinationId,
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("examination_detail_create_followup_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AssignmentTurnedIn,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Buat Tindak Lanjut dari Pemeriksaan")
                                }
                            }
                            if (canCreateReferral) {
                                OutlinedButton(
                                    onClick = {
                                        onCreateReferralFromExam(
                                            record.participantId,
                                            record.visitId,
                                            record.examinationId,
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("examination_detail_create_referral_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.LocalHospital,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Buat Rujukan dari Pemeriksaan")
                                }
                            }
                            if (canViewFollowUps) {
                                OutlinedButton(
                                    onClick = { onOpenParticipantFollowUpHistory(record.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("examination_detail_followup_history_button"),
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
private fun ExaminationDetailMainCard(record: ExaminationRecordSummary) {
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
                    text = record.workflowStatusLabel,
                    tone = examinationWorkflowBadgeTone(record.workflowStatus),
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

            ExamPairRow("Status Keluhan", record.complaintStatusLabel)
            ExamPairRow("Keluhan", record.complaintText ?: "-")
            ExamPairRow("Kondisi Umum", record.generalCondition ?: "-")
            ExamPairRow("Pengamatan Kader", record.visibleObservationNote ?: "-")

            when (record.formGroup) {
                ExaminationFormGroup.BAYI_BALITA -> {
                    record.categorySpecific.bayiBalita?.let { d ->
                        d.appetiteStatus?.let { ExamPairRow("Nafsu Makan/Menyusu", it) }
                        d.activityStatus?.let { ExamPairRow("Keaktifan", it) }
                        d.developmentObservation?.let { ExamPairRow("Tumbuh Kembang", it) }
                        d.additionalObservation?.let { ExamPairRow("Catatan Anak", it) }
                    }
                }
                ExaminationFormGroup.IBU_HAMIL -> {
                    record.categorySpecific.ibuHamil?.let { d ->
                        d.pregnancyComplaintSummary?.let { ExamPairRow("Keluhan Kehamilan", it) }
                        d.fetalMovementNote?.let { ExamPairRow("Gerakan Janin", it) }
                        d.maternalPregnancyNote?.let { ExamPairRow("Kondisi Ibu Hamil", it) }
                        d.nutritionSupportNote?.let { ExamPairRow("Dukungan Gizi", it) }
                    }
                }
                ExaminationFormGroup.IBU_NIFAS_MENYUSUI -> {
                    record.categorySpecific.ibuNifas?.let { d ->
                        d.postpartumRecoveryStatus?.let { ExamPairRow("Pemulihan Nifas", it) }
                        d.breastfeedingStatus?.let { ExamPairRow("Menyusui/ASI", it) }
                        d.postpartumComplaint?.let { ExamPairRow("Keluhan Nifas", it) }
                        d.lactationObservation?.let { ExamPairRow("Pengamatan Laktasi", it) }
                    }
                }
                ExaminationFormGroup.LANSIA -> {
                    record.categorySpecific.lansia?.let { d ->
                        d.dailyActivityStatus?.let { ExamPairRow("Aktivitas Harian", it) }
                        d.mobilityObservation?.let { ExamPairRow("Mobilitas", it) }
                        d.chronicComplaintNote?.let { ExamPairRow("Keluhan Rutin", it) }
                        d.elderlySupportNote?.let { ExamPairRow("Pendampingan", it) }
                    }
                }
            }

            ExamPairRow("Catatan Kader", record.kaderAdminNote ?: "-")
            ExamPairRow("Ringkasan", record.summaryNote ?: "-")
        }
    }
}

@Composable
private fun ExaminationDetailClinicalCard(record: ExaminationRecordSummary) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Temuan, Tanda Perhatian & Tindak Lanjut",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            ExamPairRow(
                "Perlu Perhatian",
                if (record.needsAttentionFlag) "Ya (Perlu perhatian petugas)" else "Tidak",
            )
            if (record.dangerSigns.isEmpty()) {
                ExamPairRow("Tanda Bahaya Terverifikasi", "Tidak ada yang dicatat")
            } else {
                record.dangerSigns.forEach { ds ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "• ${ds.label} [${ds.recordedByRoleType}]",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${ds.sourceName} (${ds.guidelineVersion}, ${ds.effectiveDate}) • oleh ${ds.recordedByName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ExamPairRow("Temuan Klinis", record.clinicalFinding ?: "-")
            ExamPairRow("Penilaian Tenaga Kesehatan", record.professionalAssessment ?: "-")
            ExamPairRow("Status Tindak Lanjut", record.followUpStatus ?: "-")
            ExamPairRow("Saran Tindak Lanjut", record.followUpPlan ?: "-")
            ExamPairRow("Status Rujukan", record.referralStatusLabel)
            if (record.referralStatus == "REFERRED") {
                ExamPairRow("Tujuan Rujukan", record.referralDestination ?: "-")
                ExamPairRow("Alasan Rujukan", record.referralReason ?: "-")
                ExamPairRow("Dirujuk Oleh", record.referredByName ?: "-")
            }
        }
    }
}

@Composable
private fun ExaminationDetailAuditCard(record: ExaminationRecordSummary) {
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
                text = "Jejak Pencatatan & Koreksi Host",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            ExamPairRow("Dicatat Oleh", record.recordedByName ?: "-")
            ExamPairRow("Dinilai Oleh (Nakes)", record.assessedByName ?: "-")
            ExamPairRow("Waktu Periksa (Host)", formatVisitDateTime(record.examinedAt))
            ExamPairRow("Perangkat", record.deviceName ?: record.deviceId ?: "-")
            ExamPairRow("Status & Versi", "${record.recordStatusLabel} (v${record.version})")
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
