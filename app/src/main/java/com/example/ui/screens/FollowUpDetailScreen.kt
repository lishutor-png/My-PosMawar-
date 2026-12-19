package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AssignmentInd
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.followup.FollowUpAssignPayload
import com.example.core.followup.FollowUpAssignableOfficer
import com.example.core.followup.FollowUpCompletePayload
import com.example.core.followup.FollowUpStatusUpdatePayload
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.ExamPairRow
import com.example.ui.components.FollowUpAdminWarningsCard
import com.example.ui.components.FollowUpHistoryCard
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.ReferralSummaryCard
import com.example.ui.components.followUpPriorityBadgeTone
import com.example.ui.components.followUpStatusBadgeTone
import com.example.ui.viewmodel.FollowUpViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FollowUpDetailScreen(
    viewModel: FollowUpViewModel,
    followUpId: String,
    onEditFollowUp: (participantId: String, followUpId: String) -> Unit,
    onCreateReferral: (participantId: String, followUpId: String, visitId: String?) -> Unit,
    onOpenReferralDetail: (String) -> Unit,
    onOpenParticipantHistory: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showAssignDialog by remember { mutableStateOf(false) }
    var showStatusDialog by remember { mutableStateOf(false) }
    var showCompleteDialog by remember { mutableStateOf(false) }
    var showCancelDialog by remember { mutableStateOf(false) }

    LaunchedEffect(followUpId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadFollowUpDetail(followUpId)
    }

    val bundle = uiState.detailBundle
    val record = bundle?.record

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Detail Tindak Lanjut",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("followup_detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadFollowUpDetail(followUpId) },
                        modifier = Modifier.testTag("followup_detail_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan detail tindak lanjut",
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
                    .testTag("followup_detail_list"),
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
                            description = "Silakan masuk akun kader untuk melihat detail tindak lanjut.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewFollowUps) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = "Akun Anda tidak memiliki izin followups.view.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (record == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Tindak Lanjut Tidak Ditemukan",
                            description = "Data sedang dimuat atau tidak tersedia.",
                        )
                    }
                } else {
                    if (record.warnings.hasAnyWarning) {
                        item { FollowUpAdminWarningsCard(warnings = record.warnings) }
                    }

                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${record.participantName} (${record.participantCode})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    PosMawarBadge(record.statusLabel, followUpStatusBadgeTone(record.status))
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    PosMawarBadge(record.priorityLabel, followUpPriorityBadgeTone(record.priority))
                                    PosMawarBadge(record.categoryName, BadgeTone.PRIMARY)
                                    PosMawarBadge(record.participantCategoryLabel, BadgeTone.NEUTRAL)
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                ExamPairRow("Sumber", record.sourceTypeLabel)
                                if (record.sessionTitle != null) {
                                    ExamPairRow("Sesi Asal", "${record.sessionTitle} (${record.sessionDate ?: "-"})")
                                }
                                ExamPairRow("Jenis Aktivitas", record.activityTypeLabel)
                                ExamPairRow("Alasan", record.reason)
                                record.description?.let { ExamPairRow("Deskripsi", it) }
                                ExamPairRow("Tanggal Dibuat", record.createdDate)
                                ExamPairRow("Rencana Tanggal", record.plannedDate ?: "Belum dijadwalkan")
                                ExamPairRow("Penanggung Jawab", record.assignedToName ?: "Belum ditetapkan")
                                record.notes?.let { ExamPairRow("Catatan", it) }

                                if (!record.executionStatus.isNullOrBlank() || !record.executionNotes.isNullOrBlank()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                    Text(
                                        text = "Pelaksanaan / Kunjungan Rumah (Tanpa Pelacakan GPS)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    record.executionStatus?.let { ExamPairRow("Status Pelaksanaan", it) }
                                    record.executedByName?.let { ExamPairRow("Pelaksana", it) }
                                    record.executedAt?.let { ExamPairRow("Waktu Pelaksanaan", formatVisitDateTime(it)) }
                                    record.executionNotes?.let { ExamPairRow("Catatan Pelaksanaan", it) }
                                }

                                if (record.status == DatabaseConstants.FollowUpStatus.COMPLETED) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                    ExamPairRow("Tanggal Selesai", record.completedAt?.let(::formatVisitDateTime) ?: "-")
                                    ExamPairRow("Diselesaikan Oleh", record.completedByName ?: "-")
                                    ExamPairRow("Hasil Penyelesaian", record.completionResult ?: "-")
                                }
                                if (record.status == DatabaseConstants.FollowUpStatus.DECLINED && !record.declinedReason.isNullOrBlank()) {
                                    ExamPairRow("Alasan Penolakan", record.declinedReason)
                                }
                                if (record.status == DatabaseConstants.FollowUpStatus.CANCELLED) {
                                    ExamPairRow("Alasan Pembatalan", record.cancellationReason ?: "-")
                                    ExamPairRow("Dibatalkan Oleh", record.cancelledByName ?: "-")
                                }
                            }
                        }
                    }

                    val isTerminal = DatabaseConstants.FollowUpStatus.isTerminal(record.status)
                    if (!isTerminal) {
                        if (uiState.canAssignFollowUp) {
                            item {
                                Button(
                                    onClick = { showAssignDialog = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("followup_detail_assign_button"),
                                ) {
                                    Icon(Icons.Outlined.AssignmentInd, contentDescription = null)
                                    Text("  Tugaskan Kader / Rencana Kunjungan Rumah")
                                }
                            }
                        }
                        if (uiState.canUpdateFollowUpStatus) {
                            item {
                                OutlinedButton(
                                    onClick = { showStatusDialog = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("followup_detail_update_status_button"),
                                ) {
                                    Icon(Icons.Outlined.SyncAlt, contentDescription = null)
                                    Text("  Perbarui Progres / Pelaksanaan")
                                }
                            }
                        }
                        if (uiState.canCompleteFollowUp) {
                            item {
                                Button(
                                    onClick = { showCompleteDialog = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("followup_detail_complete_button"),
                                ) {
                                    Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null)
                                    Text("  Selesaikan Tindak Lanjut")
                                }
                            }
                        }
                        if (uiState.canEditFollowUp) {
                            item {
                                OutlinedButton(
                                    onClick = { onEditFollowUp(record.participantId, record.followUpId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("followup_detail_edit_button"),
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = null)
                                    Text("  Ubah Rincian / Prioritas")
                                }
                            }
                        }
                        if (uiState.canCreateReferral) {
                            item {
                                OutlinedButton(
                                    onClick = { onCreateReferral(record.participantId, record.followUpId, record.visitId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("followup_detail_create_referral_button"),
                                ) {
                                    Icon(Icons.Outlined.LocalHospital, contentDescription = null)
                                    Text("  Buat Rujukan Terhubung")
                                }
                            }
                        }
                        if (uiState.canCancelFollowUp) {
                            item {
                                OutlinedButton(
                                    onClick = { showCancelDialog = true },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("followup_detail_cancel_button"),
                                ) {
                                    Icon(Icons.Outlined.Cancel, contentDescription = null)
                                    Text("  Batalkan Tindak Lanjut")
                                }
                            }
                        }
                    }

                    item {
                        OutlinedButton(
                            onClick = { onOpenParticipantHistory(record.participantId) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("followup_detail_participant_history_button"),
                        ) {
                            Text("Lihat Semua Riwayat Tindak Lanjut Peserta")
                        }
                    }

                    if (bundle.linkedReferrals.isNotEmpty()) {
                        item {
                            Text(
                                text = "Rujukan Terhubung (${bundle.linkedReferrals.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        items(bundle.linkedReferrals, key = { it.referralId }) { ref ->
                            ReferralSummaryCard(
                                record = ref,
                                onClick = { onOpenReferralDetail(ref.referralId) },
                                testTag = "followup_detail_referral_${ref.referralId}",
                            )
                        }
                    }

                    item {
                        FollowUpHistoryCard(history = bundle.history)
                    }
                }
            }
        }
    }

    if (showAssignDialog && record != null && bundle != null) {
        AssignFollowUpDialog(
            officers = bundle.assignableOfficers,
            initialUserId = record.assignedToUserId,
            initialPlannedDate = record.plannedDate.orEmpty(),
            initialActivityType = record.activityType,
            onConfirm = { payload ->
                viewModel.assignFollowUp(record.followUpId, payload) { showAssignDialog = false }
            },
            onDismiss = { showAssignDialog = false },
        )
    }

    if (showStatusDialog && record != null) {
        UpdateFollowUpStatusDialog(
            currentStatus = record.status,
            isHomeVisit = record.activityType == DatabaseConstants.FollowUpActivityType.HOME_VISIT,
            onConfirm = { payload ->
                viewModel.updateFollowUpStatus(record.followUpId, payload) { showStatusDialog = false }
            },
            onDismiss = { showStatusDialog = false },
        )
    }

    if (showCompleteDialog && record != null) {
        CompleteFollowUpDialog(
            onConfirm = { result, notes ->
                viewModel.completeFollowUp(
                    record.followUpId,
                    FollowUpCompletePayload(completionResult = result, notes = notes),
                ) { showCompleteDialog = false }
            },
            onDismiss = { showCompleteDialog = false },
        )
    }

    if (showCancelDialog && record != null) {
        CancelFollowUpDialog(
            onConfirm = { reason ->
                viewModel.cancelFollowUp(record.followUpId, reason) { showCancelDialog = false }
            },
            onDismiss = { showCancelDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssignFollowUpDialog(
    officers: List<FollowUpAssignableOfficer>,
    initialUserId: String?,
    initialPlannedDate: String,
    initialActivityType: String,
    onConfirm: (FollowUpAssignPayload) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedOfficerId by remember { mutableStateOf(initialUserId) }
    var plannedDate by remember { mutableStateOf(initialPlannedDate) }
    var activityType by remember { mutableStateOf(initialActivityType) }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tugaskan Tindak Lanjut") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pilih Kader Penanggung Jawab:", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    officers.forEach { off ->
                        FilterChip(
                            selected = selectedOfficerId == off.userId,
                            onClick = { selectedOfficerId = off.userId },
                            label = { Text(off.fullName) },
                        )
                    }
                }
                Text("Jenis Aktivitas:", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        DatabaseConstants.FollowUpActivityType.HOME_VISIT,
                        DatabaseConstants.FollowUpActivityType.POSYANDU_MONITORING,
                        DatabaseConstants.FollowUpActivityType.COUNSELING,
                        DatabaseConstants.FollowUpActivityType.NAKES_RECHECK,
                    ).forEach { act ->
                        FilterChip(
                            selected = activityType == act,
                            onClick = { activityType = act },
                            label = { Text(DatabaseConstants.FollowUpActivityType.displayLabel(act)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = plannedDate,
                    onValueChange = { plannedDate = it },
                    label = { Text("Rencana Tanggal (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Catatan Penugasan") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        FollowUpAssignPayload(
                            assignedToUserId = selectedOfficerId,
                            plannedDate = plannedDate.takeIf { it.isNotBlank() },
                            activityType = activityType,
                            notes = notes.takeIf { it.isNotBlank() },
                        ),
                    )
                },
                modifier = Modifier.testTag("followup_assign_confirm_button"),
            ) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateFollowUpStatusDialog(
    currentStatus: String,
    isHomeVisit: Boolean,
    onConfirm: (FollowUpStatusUpdatePayload) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedStatus by remember { mutableStateOf(currentStatus) }
    var executionStatus by remember { mutableStateOf(if (isHomeVisit) "DIKUNJUNGI" else "") }
    var executionNotes by remember { mutableStateOf("") }
    var declinedReason by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    val selectableStatuses = listOf(
        DatabaseConstants.FollowUpStatus.SCHEDULED,
        DatabaseConstants.FollowUpStatus.IN_PROGRESS,
        DatabaseConstants.FollowUpStatus.UNREACHABLE,
        DatabaseConstants.FollowUpStatus.DECLINED,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Perbarui Status Tindak Lanjut") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    selectableStatuses.forEach { st ->
                        FilterChip(
                            selected = selectedStatus == st,
                            onClick = { selectedStatus = st },
                            label = { Text(DatabaseConstants.FollowUpStatus.displayLabel(st)) },
                        )
                    }
                }
                if (isHomeVisit) {
                    OutlinedTextField(
                        value = executionStatus,
                        onValueChange = { executionStatus = it },
                        label = { Text("Status Pelaksanaan Kunjungan Rumah") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = executionNotes,
                        onValueChange = { executionNotes = it },
                        label = { Text("Catatan Kunjungan Rumah") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (selectedStatus == DatabaseConstants.FollowUpStatus.DECLINED) {
                    OutlinedTextField(
                        value = declinedReason,
                        onValueChange = { declinedReason = it },
                        label = { Text("Alasan Penolakan (Opsional)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Catatan Progres") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        FollowUpStatusUpdatePayload(
                            newStatus = selectedStatus,
                            notes = notes.takeIf { it.isNotBlank() },
                            declinedReason = declinedReason.takeIf { it.isNotBlank() },
                            executionStatus = executionStatus.takeIf { it.isNotBlank() },
                            executionNotes = executionNotes.takeIf { it.isNotBlank() },
                        ),
                    )
                },
                modifier = Modifier.testTag("followup_status_confirm_button"),
            ) { Text("Perbarui") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@Composable
private fun CompleteFollowUpDialog(
    onConfirm: (String, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var resultText by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Selesaikan Tindak Lanjut") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = resultText,
                    onValueChange = { resultText = it },
                    label = { Text("Hasil Penyelesaian *") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("followup_complete_result_input"),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Catatan Tambahan (Opsional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(resultText, notes.takeIf { it.isNotBlank() }) },
                modifier = Modifier.testTag("followup_complete_confirm_button"),
            ) { Text("Tandai Selesai") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@Composable
private fun CancelFollowUpDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var reason by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Batalkan Tindak Lanjut") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Pembatalan tidak menghapus riwayat tindak lanjut. Alasan pembatalan wajib diisi.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Alasan Pembatalan *") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("followup_cancel_reason_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(reason) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("followup_cancel_confirm_button"),
            ) { Text("Batalkan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
    )
}
