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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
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
import androidx.compose.material3.Surface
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
import com.example.core.operations.StageChecklistItem
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.OperationalViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisitCompletionScreen(
    viewModel: OperationalViewModel,
    visitId: String,
    onOpenVisitSummary: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var exceptionTargetStage by remember { mutableStateOf<StageChecklistItem?>(null) }
    var showCorrectionDialog by remember { mutableStateOf(false) }

    LaunchedEffect(visitId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadVisitCompletionChecklist(visitId)
    }

    val checklist = uiState.checklist?.takeIf { it.visitId == visitId }

    uiState.conflictDialogMessage?.let { conflictMsg ->
        VisitConflictAlertDialog(
            message = conflictMsg,
            onDismiss = {
                viewModel.clearMessages()
                viewModel.loadVisitCompletionChecklist(visitId)
            },
        )
    }

    exceptionTargetStage?.let { target ->
        StageExceptionDialog(
            stage = target,
            onConfirm = { code, reason ->
                exceptionTargetStage = null
                viewModel.recordStageException(
                    visitId = visitId,
                    stationCode = target.stageCode,
                    exceptionCode = code,
                    reason = reason,
                )
            },
            onDismiss = { exceptionTargetStage = null },
        )
    }

    if (showCorrectionDialog && checklist != null) {
        CorrectCompletedVisitDialog(
            currentNote = checklist.completionNote.orEmpty(),
            requiresCorrection = checklist.requiresCorrection,
            isSessionOpen = DatabaseConstants.SessionStatus.isOpenLike(checklist.sessionStatus),
            onConfirm = { action, reason, note, stage ->
                showCorrectionDialog = false
                viewModel.correctCompletedVisit(
                    visitId = visitId,
                    action = action,
                    reason = reason,
                    completionNote = note,
                    targetStage = stage,
                )
            },
            onDismiss = { showCorrectionDialog = false },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Penyelesaian Kunjungan",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("visit_completion_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadVisitCompletionChecklist(visitId) },
                        modifier = Modifier.testTag("visit_completion_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan checklist",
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
                    .testTag("visit_completion_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isLoadingChecklist || uiState.isSubmitting) {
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
                            title = "Login Kader Diperlukan",
                            description = "Silakan masuk akun kader terlebih dahulu untuk meninjau checklist dan menyelesaikan kunjungan.",
                            actionLabel = "Masuk Akun Kader",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewVisits && !uiState.canCompleteVisit) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Akses Penyelesaian Dibatasi",
                            description = "Akun Anda belum memiliki izin melihat atau menyelesaikan kunjungan.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (checklist == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Memuat Checklist Kunjungan",
                            description = "Sedang memuat kelengkapan tahapan kunjungan dari server Host.",
                        )
                    }
                } else {
                    val isCompleted = DatabaseConstants.VisitStatus.normalizeCanonical(checklist.visitStatus) ==
                        DatabaseConstants.VisitStatus.COMPLETED
                    val isCancelled = DatabaseConstants.VisitStatus.normalizeCanonical(checklist.visitStatus) ==
                        DatabaseConstants.VisitStatus.CANCELLED
                    val isTerminal = isCompleted || isCancelled

                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("visit_completion_header_card"),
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
                                    PosMawarBadge(
                                        text = "Antrean #${checklist.queueNumber} • ${checklist.participantCode}",
                                        tone = BadgeTone.PRIMARY,
                                    )
                                    PosMawarBadge(
                                        text = checklist.visitStatusLabel,
                                        tone = visitStatusBadgeTone(checklist.visitStatus),
                                    )
                                }
                                Text(
                                    text = checklist.participantName,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "${checklist.categoryLabel} • ${checklist.sessionCode} (${checklist.sessionDate})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "Tindak Lanjut Terbuka: ${checklist.openFollowUpsCount} • Rujukan Belum Selesai: ${checklist.unfinishedReferralsCount}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PosMawarThemeTokens.semantic.primaryText,
                                )
                                if (checklist.requiresCorrection) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "Ditandai Memerlukan Koreksi: ${checklist.lastCorrectionReason ?: "-"}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(10.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (checklist.openFollowUpsCount > 0 || checklist.unfinishedReferralsCount > 0) {
                        item {
                            NonDiagnosticOperationalNoticeCard(
                                notice = "Kunjungan ini memiliki ${checklist.openFollowUpsCount} tindak lanjut terbuka dan ${checklist.unfinishedReferralsCount} rujukan belum selesai. Sesuai aturan PosMawar, keduanya tetap dipantau lintas waktu dan TIDAK menghalangi penyelesaian kunjungan hari ini.",
                            )
                        }
                    }

                    item {
                        Text(
                            text = "Checklist Tahapan Kunjungan (${checklist.stages.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    items(checklist.stages, key = { it.stageCode }) { stage ->
                        StageChecklistCard(
                            stage = stage,
                            canRecordException = checklist.canUserRecordException,
                            isVisitTerminal = isTerminal,
                            onRecordExceptionClick = { target -> exceptionTargetStage = target },
                        )
                    }

                    if (checklist.isLeaseHeldByOther && !checklist.leaseBlockingMessage.isNullOrBlank()) {
                        item {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("visit_completion_lease_block_banner"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.WarningAmber,
                                        contentDescription = "Sedang diklaim petugas lain",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                    Text(
                                        text = checklist.leaseBlockingMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }

                    if (!isTerminal) {
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("visit_completion_decision_card"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "Keputusan Penyelesaian Kunjungan",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )

                                    if (!checklist.completionBlockReason.isNullOrBlank()) {
                                        Text(
                                            text = "Belum siap diselesaikan: ${checklist.completionBlockReason}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.testTag("visit_completion_block_reason"),
                                        )
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        DatabaseConstants.VisitCompletionDecision.ALL_DECISIONS.forEach { decisionCode ->
                                            FilterChip(
                                                selected = uiState.completionDecisionInput == decisionCode,
                                                onClick = { viewModel.updateCompletionDecision(decisionCode) },
                                                label = {
                                                    Text(DatabaseConstants.VisitCompletionDecision.displayLabel(decisionCode))
                                                },
                                                modifier = Modifier.testTag("decision_chip_${decisionCode.lowercase()}"),
                                            )
                                        }
                                    }

                                    OutlinedTextField(
                                        value = uiState.completionNoteInput,
                                        onValueChange = viewModel::updateCompletionNote,
                                        label = { Text("Catatan penyelesaian (opsional kecuali kondisi khusus)") },
                                        minLines = 2,
                                        maxLines = 4,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("visit_completion_note_input"),
                                    )

                                    if (checklist.canUserComplete) {
                                        Button(
                                            onClick = { viewModel.completeVisit(visitId) },
                                            enabled = checklist.canCompleteVisit && !uiState.isSubmitting,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("visit_complete_submit_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.CheckCircleOutline,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Selesaikan Kunjungan")
                                        }
                                    }
                                }
                            }
                        }
                    } else if (isCompleted) {
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("visit_completed_record_card"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Kunjungan Selesai & Terkunci",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                    VisitDetailRow("Keputusan", checklist.completionDecisionLabel ?: "Selesai")
                                    VisitDetailRow("Diselesaikan Oleh", checklist.completedByName ?: "-")
                                    VisitDetailRow("Waktu Selesai", formatVisitDateTime(checklist.completedAt))
                                    VisitDetailRow("Catatan", checklist.completionNote ?: "-")
                                    if (checklist.lastCorrectedAt != null) {
                                        VisitDetailRow(
                                            "Koreksi Terakhir",
                                            "${checklist.lastCorrectedByName ?: "-"} (${formatVisitDateTime(checklist.lastCorrectedAt)})",
                                        )
                                        VisitDetailRow("Alasan Koreksi", checklist.lastCorrectionReason ?: "-")
                                    }

                                    if (uiState.canViewVisitSummary) {
                                        Button(
                                            onClick = { onOpenVisitSummary(visitId) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("visit_completion_open_summary_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Description,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Lihat Ringkasan Kunjungan")
                                        }
                                    }

                                    if (checklist.canUserCorrect) {
                                        OutlinedButton(
                                            onClick = { showCorrectionDialog = true },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("visit_completion_correct_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.EditNote,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Koreksi Resmi Kunjungan Selesai")
                                        }
                                    }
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

@Composable
private fun StageExceptionDialog(
    stage: StageChecklistItem,
    onConfirm: (exceptionCode: String, reason: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedCode by remember {
        mutableStateOf(DatabaseConstants.StageExceptionCode.PARTICIPANT_REFUSED)
    }
    var reasonInput by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Pengecualian Tahap ${stage.stageLabel}",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Pilih alasan resmi mengapa tahap ini tidak diperlukan atau dilewati. Data catatan medis tidak akan dipalsukan.",
                    style = MaterialTheme.typography.bodySmall,
                )
                DatabaseConstants.StageExceptionCode.ALL_CODES.forEach { code ->
                    FilterChip(
                        selected = selectedCode == code,
                        onClick = { selectedCode = code },
                        label = { Text(DatabaseConstants.StageExceptionCode.displayLabel(code)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("exception_code_${code.lowercase()}"),
                    )
                }
                OutlinedTextField(
                    value = reasonInput,
                    onValueChange = {
                        reasonInput = it
                        localError = null
                    },
                    label = { Text("Alasan tercatat (minimal 5 karakter)") },
                    minLines = 2,
                    maxLines = 4,
                    isError = localError != null,
                    supportingText = localError?.let { msg -> { Text(msg) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exception_reason_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (reasonInput.trim().length < 5) {
                        localError = "Alasan wajib diisi minimal 5 karakter."
                    } else {
                        onConfirm(selectedCode, reasonInput.trim())
                    }
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("exception_confirm_button"),
            ) {
                Text("Simpan Alasan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Batal")
            }
        },
    )
}

@Composable
private fun CorrectCompletedVisitDialog(
    currentNote: String,
    requiresCorrection: Boolean,
    isSessionOpen: Boolean,
    onConfirm: (action: String, reason: String, note: String?, targetStage: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val availableActions = buildList {
        add(DatabaseConstants.VisitCorrectionAction.FLAG_FOR_CORRECTION)
        if (requiresCorrection) add(DatabaseConstants.VisitCorrectionAction.RESOLVE_CORRECTION_FLAG)
        add(DatabaseConstants.VisitCorrectionAction.UPDATE_COMPLETION_NOTE)
        if (isSessionOpen) add(DatabaseConstants.VisitCorrectionAction.REOPEN_STAGE_FOR_CORRECTION)
    }
    var selectedAction by remember { mutableStateOf(availableActions.first()) }
    var selectedStage by remember { mutableStateOf(DatabaseConstants.VisitStage.SERVICE) }
    var reasonInput by remember { mutableStateOf("") }
    var noteInput by remember { mutableStateOf(currentNote) }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Koreksi Resmi Kunjungan Selesai",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Koreksi ini tercatat permanen pada jejak audit before/after.",
                    style = MaterialTheme.typography.bodySmall,
                )
                availableActions.forEach { act ->
                    FilterChip(
                        selected = selectedAction == act,
                        onClick = { selectedAction = act },
                        label = { Text(DatabaseConstants.VisitCorrectionAction.displayLabel(act)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("correct_visit_action_${act.lowercase()}"),
                    )
                }
                if (selectedAction == DatabaseConstants.VisitCorrectionAction.REOPEN_STAGE_FOR_CORRECTION ||
                    selectedAction == DatabaseConstants.VisitCorrectionAction.FLAG_FOR_CORRECTION
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            DatabaseConstants.VisitStage.MEASUREMENT,
                            DatabaseConstants.VisitStage.EXAMINATION,
                            DatabaseConstants.VisitStage.SERVICE,
                        ).forEach { stage ->
                            FilterChip(
                                selected = selectedStage == stage,
                                onClick = { selectedStage = stage },
                                label = { Text(DatabaseConstants.VisitStage.displayLabel(stage)) },
                            )
                        }
                    }
                }
                if (selectedAction == DatabaseConstants.VisitCorrectionAction.UPDATE_COMPLETION_NOTE ||
                    selectedAction == DatabaseConstants.VisitCorrectionAction.RESOLVE_CORRECTION_FLAG
                ) {
                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        label = { Text("Catatan penyelesaian baru") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("correct_visit_note_input"),
                    )
                }
                OutlinedTextField(
                    value = reasonInput,
                    onValueChange = {
                        reasonInput = it
                        localError = null
                    },
                    label = { Text("Alasan koreksi wajib (minimal 5 karakter)") },
                    isError = localError != null,
                    supportingText = localError?.let { msg -> { Text(msg) } },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("correct_visit_reason_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (reasonInput.trim().length < 5) {
                        localError = "Alasan koreksi wajib minimal 5 karakter."
                    } else if (selectedAction == DatabaseConstants.VisitCorrectionAction.UPDATE_COMPLETION_NOTE && noteInput.isBlank()) {
                        localError = "Catatan penyelesaian baru wajib diisi."
                    } else {
                        onConfirm(
                            selectedAction,
                            reasonInput.trim(),
                            noteInput.trim().takeIf { it.isNotEmpty() },
                            if (selectedAction == DatabaseConstants.VisitCorrectionAction.REOPEN_STAGE_FOR_CORRECTION ||
                                selectedAction == DatabaseConstants.VisitCorrectionAction.FLAG_FOR_CORRECTION
                            ) selectedStage else null,
                        )
                    }
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("correct_visit_confirm_button"),
            ) {
                Text("Simpan Koreksi")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Batal")
            }
        },
    )
}

@Composable
private fun VisitDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.58f),
        )
    }
}
