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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AlertDialog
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
import com.example.core.followup.ReferralApprovePayload
import com.example.core.followup.ReferralStatusUpdatePayload
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.ExamPairRow
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.referralStatusBadgeTone
import com.example.ui.viewmodel.FollowUpViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReferralDetailScreen(
    viewModel: FollowUpViewModel,
    referralId: String,
    onOpenFollowUpDetail: (String) -> Unit,
    onOpenParticipantHistory: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showApproveDialog by remember { mutableStateOf(false) }
    var showStatusDialog by remember { mutableStateOf(false) }

    LaunchedEffect(referralId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadReferralDetail(referralId)
    }

    val record = uiState.referralDetail

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Detail Rujukan Peserta",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("referral_detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadReferralDetail(referralId) },
                        modifier = Modifier.testTag("referral_detail_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan detail rujukan",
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
                    .testTag("referral_detail_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isLoadingReferralDetail || uiState.isSubmitting) {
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
                            description = "Silakan masuk akun kader untuk melihat detail rujukan peserta.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewReferrals) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = "Akun Anda tidak memiliki izin referrals.view.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (record == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Data Rujukan Tidak Ditemukan",
                            description = "Data rujukan sedang dimuat atau tidak tersedia.",
                        )
                    }
                } else {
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
                                    PosMawarBadge(record.statusLabel, referralStatusBadgeTone(record.status))
                                }
                                PosMawarBadge(record.participantCategoryLabel, BadgeTone.PRIMARY)
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                ExamPairRow("Fasilitas Tujuan", record.destinationFacility)
                                ExamPairRow("Tanggal Rujukan", record.referralDate)
                                ExamPairRow("Alasan Rujukan", record.referralReason)
                                record.basisFindings?.let { ExamPairRow("Temuan Dasar", it) }
                                ExamPairRow("Petugas Pengusul", record.recommendingOfficerName ?: "-")
                                record.documentNumber?.let { ExamPairRow("Nomor Surat", it) }
                                record.documentNotes?.let { ExamPairRow("Catatan Dokumen", it) }

                                if (record.approvedAt != null) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                    ExamPairRow("Disahkan Oleh", record.approvedByName ?: "-")
                                    ExamPairRow("Waktu Pengesahan", formatVisitDateTime(record.approvedAt))
                                    record.approvalNote?.let { ExamPairRow("Catatan Pengesahan", it) }
                                }
                                if (!record.resultNotes.isNullOrBlank()) {
                                    ExamPairRow("Hasil Pelaksanaan", record.resultNotes)
                                }
                                if (record.status == DatabaseConstants.FollowUpReferralStatus.CANCELLED) {
                                    ExamPairRow("Alasan Pembatalan", record.cancellationReason ?: "-")
                                }
                            }
                        }
                    }

                    val isTerminal = DatabaseConstants.FollowUpReferralStatus.isTerminal(record.status)
                    if (!isTerminal &&
                        record.status == DatabaseConstants.FollowUpReferralStatus.RECOMMENDED &&
                        uiState.canApproveReferral
                    ) {
                        item {
                            Button(
                                onClick = { showApproveDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("referral_detail_approve_button"),
                            ) {
                                Icon(Icons.Outlined.Verified, contentDescription = null)
                                Text("  Sahkan & Terbitkan Rujukan")
                            }
                        }
                    }

                    if (!isTerminal && uiState.canUpdateReferralStatus) {
                        item {
                            OutlinedButton(
                                onClick = { showStatusDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("referral_detail_update_status_button"),
                            ) {
                                Icon(Icons.Outlined.SyncAlt, contentDescription = null)
                                Text("  Perbarui Status Rujukan")
                            }
                        }
                    }

                    if (!record.followUpId.isNullOrBlank()) {
                        item {
                            OutlinedButton(
                                onClick = { onOpenFollowUpDetail(record.followUpId) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("referral_detail_open_followup_button"),
                            ) {
                                Text("Lihat Tindak Lanjut Terkait")
                            }
                        }
                    }

                    item {
                        OutlinedButton(
                            onClick = { onOpenParticipantHistory(record.participantId) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("referral_detail_participant_history_button"),
                        ) {
                            Text("Lihat Riwayat Tindak Lanjut Peserta")
                        }
                    }
                }
            }
        }
    }

    if (showApproveDialog && record != null) {
        ApproveReferralDialog(
            initialDocNumber = record.documentNumber.orEmpty(),
            initialDocNotes = record.documentNotes.orEmpty(),
            onConfirm = { payload ->
                viewModel.approveReferral(record.referralId, payload) { showApproveDialog = false }
            },
            onDismiss = { showApproveDialog = false },
        )
    }

    if (showStatusDialog && record != null) {
        UpdateReferralStatusDialog(
            canApprove = uiState.canApproveReferral,
            alreadyApproved = record.approvedAt != null,
            currentStatus = record.status,
            onConfirm = { payload ->
                viewModel.updateReferralStatus(record.referralId, payload) { showStatusDialog = false }
            },
            onDismiss = { showStatusDialog = false },
        )
    }
}

@Composable
private fun ApproveReferralDialog(
    initialDocNumber: String,
    initialDocNotes: String,
    onConfirm: (ReferralApprovePayload) -> Unit,
    onDismiss: () -> Unit,
) {
    var approvalNote by remember { mutableStateOf("") }
    var docNumber by remember { mutableStateOf(initialDocNumber) }
    var docNotes by remember { mutableStateOf(initialDocNotes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sahkan & Terbitkan Rujukan") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = docNumber,
                    onValueChange = { docNumber = it },
                    label = { Text("Nomor Surat Rujukan (Opsional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = approvalNote,
                    onValueChange = { approvalNote = it },
                    label = { Text("Catatan Pengesahan (Opsional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = docNotes,
                    onValueChange = { docNotes = it },
                    label = { Text("Catatan Dokumen (Opsional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        ReferralApprovePayload(
                            approvalNote = approvalNote.takeIf { it.isNotBlank() },
                            documentNumber = docNumber.takeIf { it.isNotBlank() },
                            documentNotes = docNotes.takeIf { it.isNotBlank() },
                        ),
                    )
                },
                modifier = Modifier.testTag("referral_approve_confirm_button"),
            ) { Text("Sahkan Rujukan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateReferralStatusDialog(
    canApprove: Boolean,
    alreadyApproved: Boolean,
    currentStatus: String,
    onConfirm: (ReferralStatusUpdatePayload) -> Unit,
    onDismiss: () -> Unit,
) {
    val allowedStatuses = buildList {
        if (canApprove || alreadyApproved) add(DatabaseConstants.FollowUpReferralStatus.ISSUED)
        add(DatabaseConstants.FollowUpReferralStatus.IN_PROGRESS)
        add(DatabaseConstants.FollowUpReferralStatus.COMPLETED)
        add(DatabaseConstants.FollowUpReferralStatus.NOT_ATTENDED)
        add(DatabaseConstants.FollowUpReferralStatus.CANCELLED)
    }
    var selectedStatus by remember {
        mutableStateOf(
            if (currentStatus in allowedStatuses) currentStatus else allowedStatuses.first(),
        )
    }
    var resultNotes by remember { mutableStateOf("") }
    var cancellationReason by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Perbarui Status Rujukan") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    allowedStatuses.forEach { st ->
                        FilterChip(
                            selected = selectedStatus == st,
                            onClick = { selectedStatus = st },
                            label = { Text(DatabaseConstants.FollowUpReferralStatus.displayLabel(st)) },
                        )
                    }
                }
                if (selectedStatus == DatabaseConstants.FollowUpReferralStatus.CANCELLED) {
                    OutlinedTextField(
                        value = cancellationReason,
                        onValueChange = { cancellationReason = it },
                        label = { Text("Alasan Pembatalan *") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    OutlinedTextField(
                        value = resultNotes,
                        onValueChange = { resultNotes = it },
                        label = { Text("Catatan Hasil / Perkembangan Rujukan") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        ReferralStatusUpdatePayload(
                            newStatus = selectedStatus,
                            resultNotes = resultNotes.takeIf { it.isNotBlank() },
                            cancellationReason = cancellationReason.takeIf { it.isNotBlank() },
                        ),
                    )
                },
                modifier = Modifier.testTag("referral_status_confirm_button"),
            ) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}
