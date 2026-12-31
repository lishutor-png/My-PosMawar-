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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.example.core.visit.StationQueueEntrySummary
import com.example.core.visit.VisitEventSummary
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.VisitQueueViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VisitDetailScreen(
    viewModel: VisitQueueViewModel,
    visitId: String,
    onOpenQueues: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    canCreateMeasurement: Boolean = false,
    canViewMeasurement: Boolean = false,
    canViewMeasurementHistory: Boolean = false,
    onOpenMeasurementForm: (String) -> Unit = {},
    onOpenMeasurementResult: (String) -> Unit = {},
    onOpenParticipantMeasurementHistory: (String) -> Unit = {},
    canCreateExamination: Boolean = false,
    canViewExamination: Boolean = false,
    canEditExamination: Boolean = false,
    canViewExaminationHistory: Boolean = false,
    onOpenExaminationForm: (String) -> Unit = {},
    onOpenExaminationResult: (String) -> Unit = {},
    onEditExamination: (String) -> Unit = onOpenExaminationForm,
    onOpenParticipantExaminationHistory: (String) -> Unit = {},
    canCreateService: Boolean = false,
    canViewService: Boolean = false,
    canViewServiceHistory: Boolean = false,
    onOpenServiceForm: (String) -> Unit = {},
    onOpenServiceResult: (String) -> Unit = {},
    onOpenParticipantServiceHistory: (String) -> Unit = {},
    canCreateFollowUp: Boolean = false,
    canViewFollowUps: Boolean = false,
    canCreateReferral: Boolean = false,
    onCreateFollowUp: (participantId: String, visitId: String) -> Unit = { _, _ -> },
    onCreateReferral: (participantId: String, visitId: String) -> Unit = { _, _ -> },
    onOpenParticipantFollowUpHistory: (String) -> Unit = {},
    canCompleteVisit: Boolean = false,
    canViewVisitSummary: Boolean = false,
    onOpenVisitCompletion: (String) -> Unit = {},
    onOpenVisitSummary: (String) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showCancelDialog by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showCompleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(visitId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadVisitDetail(visitId)
    }

    val bundle = uiState.selectedVisitDetail?.takeIf { it.visit.visitId == visitId }

    uiState.conflictDialogMessage?.let { msg ->
        VisitConflictAlertDialog(
            message = msg,
            onDismiss = viewModel::clearMessages,
        )
    }

    if (showCancelDialog && bundle != null) {
        CancelVisitDialog(
            participantName = bundle.visit.participantName,
            queueNumber = bundle.visit.queueNumber,
            onConfirm = { reason ->
                showCancelDialog = false
                viewModel.cancelVisit(visitId, reason)
            },
            onDismiss = { showCancelDialog = false },
        )
    }

    if (showEditDialog && bundle != null) {
        EditVisitDialog(
            participantName = bundle.visit.participantName,
            queueNumber = bundle.visit.queueNumber,
            initialNotes = bundle.visit.notes.orEmpty(),
            onConfirm = { newNotes, reason ->
                showEditDialog = false
                viewModel.updateVisitDetails(
                    visitId = visitId,
                    notes = newNotes,
                    correctionReason = reason,
                    expectedVersion = bundle.visit.version,
                )
            },
            onDismiss = { showEditDialog = false },
        )
    }

    if (showCompleteDialog && bundle != null) {
        val lease = bundle.visit.activeLease
        if (lease != null) {
            CompleteStageNotesDialog(
                participantName = bundle.visit.participantName,
                stationLabel = lease.stationLabel,
                onConfirm = { notes ->
                    showCompleteDialog = false
                    viewModel.completeStationStage(visitId, lease.stationType, notes)
                },
                onDismiss = { showCompleteDialog = false },
            )
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Detail Kunjungan",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("visit_detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadVisitDetail(visitId) },
                        modifier = Modifier.testTag("visit_detail_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan detail kunjungan",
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
                if (uiState.isLoading || uiState.isMutating) {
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
                            description = "Silakan masuk untuk melihat detail dan alur tahapan kunjungan peserta.",
                            actionLabel = "Masuk Akun Kader",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewVisits) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = "Akun Anda tidak memiliki izin visits.view.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (bundle == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Memuat Detail Kunjungan",
                            description = "Data kunjungan sedang dimuat dari Host atau tidak ditemukan.",
                        )
                    }
                } else {
                    val v = bundle.visit
                    val lease = v.activeLease
                    val leaseOwnedByActor = uiState.isLeaseOwnedByActor(lease)
                    val isSessionOpen = DatabaseConstants.SessionStatus.isOpenLike(v.sessionStatus)
                    val isCompleted = v.visitStatus == DatabaseConstants.VisitStatus.COMPLETED
                    val isCancelled = v.visitStatus == DatabaseConstants.VisitStatus.CANCELLED
                    val canEditThisVisit = !isCancelled && if (isCompleted) {
                        uiState.canCorrectCompletedVisit
                    } else {
                        uiState.canRegisterVisit
                    }
                    val canCancelThisVisit = uiState.canCancelVisit && !isCompleted && !isCancelled

                    item {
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
                                        text = "Antrean #${v.queueNumber} • ${v.participantCode}",
                                        tone = BadgeTone.PRIMARY,
                                    )
                                    PosMawarBadge(
                                        text = v.visitStatusLabel,
                                        tone = visitStatusBadgeTone(v.visitStatus),
                                    )
                                }
                                Text(
                                    text = v.participantName,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                VisitDetailRow("Kategori Saat Kunjungan", v.categoryLabel)
                                VisitDetailRow("Sesi Posyandu", "${v.sessionCode} • ${v.sessionTitle}")
                                VisitDetailRow(
                                    "Status Sesi",
                                    DatabaseConstants.SessionStatus.displayLabel(v.sessionStatus),
                                )
                                VisitDetailRow("Waktu Daftar", formatVisitDateTime(v.registeredAt))
                                VisitDetailRow("Didaftarkan Oleh", v.registeredByName ?: "-")
                                if (!v.notes.isNullOrBlank()) {
                                    VisitDetailRow("Catatan Daftar", v.notes)
                                }
                                if (v.completedAt != null) {
                                    VisitDetailRow("Selesai Pukul", formatVisitDateTime(v.completedAt))
                                }
                                if (v.visitStatus == DatabaseConstants.VisitStatus.CANCELLED) {
                                    VisitDetailRow("Alasan Pembatalan", v.cancellationReason ?: "-")
                                    VisitDetailRow("Dibatalkan Oleh", v.cancelledByName ?: "-")
                                }
                                if (canEditThisVisit) {
                                    OutlinedButton(
                                        onClick = { showEditDialog = true },
                                        enabled = !uiState.isMutating,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_edit_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Edit,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Ubah Catatan Kunjungan")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        VisitStageProgressStepper(
                            currentStage = v.currentStage,
                            visitStatus = v.visitStatus,
                        )
                    }

                    if (lease != null) {
                        item {
                            val currentStationEntry = bundle.stations.firstOrNull {
                                it.stationType == lease.stationType
                            }
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    ActiveLeaseBadgeRow(
                                        lease = lease,
                                        isOwnedByCurrentUser = leaseOwnedByActor,
                                    )
                                    if (isSessionOpen) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (leaseOwnedByActor && uiState.canClaimVisit) {
                                                if (currentStationEntry?.queueStatus == DatabaseConstants.StationQueueStatus.CLAIMED) {
                                                    Button(
                                                        onClick = {
                                                            viewModel.startStationStage(visitId, lease.stationType)
                                                        },
                                                        enabled = !uiState.isMutating,
                                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(min = 48.dp)
                                                            .testTag("visit_detail_start_stage_button"),
                                                    ) {
                                                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text(
                                                            text = "Mulai Tahap",
                                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                            softWrap = true,
                                                            maxLines = 2,
                                                        )
                                                    }
                                                } else {
                                                    Button(
                                                        onClick = { showCompleteDialog = true },
                                                        enabled = !uiState.isMutating,
                                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(min = 48.dp)
                                                            .testTag("visit_detail_complete_stage_button"),
                                                    ) {
                                                        Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text(
                                                            text = "Selesai Tahap",
                                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                            softWrap = true,
                                                            maxLines = 2,
                                                        )
                                                    }
                                                }
                                            }
                                            val showRenewBtn = leaseOwnedByActor && uiState.canClaimVisit
                                            val showReleaseBtn = (leaseOwnedByActor && uiState.canReleaseClaim) || uiState.canForceReleaseQueue
                                            if (showRenewBtn || showReleaseBtn) {
                                                FlowRow(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    if (showRenewBtn) {
                                                        OutlinedButton(
                                                            onClick = { viewModel.renewLease(visitId) },
                                                            enabled = !uiState.isMutating,
                                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                                            modifier = Modifier
                                                                .heightIn(min = 48.dp)
                                                                .testTag("visit_detail_renew_lease_button"),
                                                        ) {
                                                            Icon(Icons.Outlined.Timer, contentDescription = "Perpanjang waktu klaim", modifier = Modifier.size(18.dp))
                                                            Spacer(modifier = Modifier.width(6.dp))
                                                            Text(
                                                                text = "Perpanjang",
                                                                softWrap = true,
                                                                maxLines = 2,
                                                            )
                                                        }
                                                    }
                                                    if (showReleaseBtn) {
                                                        OutlinedButton(
                                                            onClick = { viewModel.releaseLease(visitId) },
                                                            enabled = !uiState.isMutating,
                                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                                            modifier = Modifier
                                                                .heightIn(min = 48.dp)
                                                                .testTag("visit_detail_release_lease_button"),
                                                        ) {
                                                            Icon(Icons.Outlined.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                                            Spacer(modifier = Modifier.width(6.dp))
                                                            Text(
                                                                text = if (!leaseOwnedByActor && uiState.canForceReleaseQueue) "Lepas Paksa" else "Lepas",
                                                                softWrap = true,
                                                                maxLines = 2,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (uiState.canViewQueues) {
                                OutlinedButton(
                                    onClick = { onOpenQueues(v.sessionId) },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("visit_detail_open_queues_button"),
                                ) {
                                    Text(
                                        text = "Buka Antrean Meja",
                                        softWrap = true,
                                        maxLines = 2,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    )
                                }
                            }
                            if (canCancelThisVisit) {
                                OutlinedButton(
                                    onClick = { showCancelDialog = true },
                                    enabled = !uiState.isMutating,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error,
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("visit_detail_cancel_button"),
                                ) {
                                    Icon(Icons.Outlined.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Batalkan",
                                        softWrap = true,
                                        maxLines = 2,
                                    )
                                }
                            }
                        }
                    }

                    val measurementStation = bundle.stations.firstOrNull {
                        it.stationType == DatabaseConstants.VisitStage.MEASUREMENT
                    }
                    val measurementCompleted = measurementStation?.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED
                    val canFillMeasurementHere = isSessionOpen &&
                        v.currentStage == DatabaseConstants.VisitStage.MEASUREMENT &&
                        leaseOwnedByActor &&
                        canCreateMeasurement &&
                        !measurementCompleted

                    if (canFillMeasurementHere || (measurementCompleted && canViewMeasurement) || canViewMeasurementHistory) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (canFillMeasurementHere) {
                                    Button(
                                        onClick = { onOpenMeasurementForm(v.visitId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_fill_measurement_button"),
                                    ) {
                                        Icon(Icons.Outlined.MonitorWeight, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Isi Formulir Pengukuran Dasar")
                                    }
                                }
                                if (measurementCompleted && canViewMeasurement) {
                                    OutlinedButton(
                                        onClick = { onOpenMeasurementResult(v.visitId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_view_measurement_button"),
                                    ) {
                                        Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Lihat Hasil Pengukuran Kunjungan")
                                    }
                                }
                                if (canViewMeasurementHistory) {
                                    OutlinedButton(
                                        onClick = { onOpenParticipantMeasurementHistory(v.participantId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_participant_measurement_history_button"),
                                    ) {
                                        Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Riwayat Pengukuran Peserta")
                                    }
                                }
                            }
                        }
                    }

                    val examStation = bundle.stations.firstOrNull {
                        it.stationType == DatabaseConstants.VisitStage.EXAMINATION
                    }
                    val examCompleted = examStation?.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED
                    val canFillExaminationHere = isSessionOpen &&
                        v.currentStage == DatabaseConstants.VisitStage.EXAMINATION &&
                        leaseOwnedByActor &&
                        canCreateExamination &&
                        !examCompleted
                    val examBlockingReason = when {
                        canFillExaminationHere -> null
                        examCompleted && !canViewExamination -> "Pemeriksaan sudah selesai dan akun tidak memiliki izin melihat hasil pemeriksaan."
                        examCompleted -> null
                        !canCreateExamination && v.currentStage == DatabaseConstants.VisitStage.EXAMINATION ->
                            "Akun Anda tidak memiliki izin membuat data pemeriksaan (examinations.create)."
                        !isSessionOpen && v.currentStage == DatabaseConstants.VisitStage.EXAMINATION ->
                            "Sesi Posyandu sedang tidak terbuka sehingga pemeriksaan tidak dapat diisi."
                        v.currentStage == DatabaseConstants.VisitStage.EXAMINATION && !leaseOwnedByActor ->
                            "Klaim kunjungan ke meja Pemeriksaan terlebih dahulu sebelum mengisi formulir pemeriksaan."
                        else -> null
                    }

                    if (canFillExaminationHere || (examCompleted && canViewExamination) || (examCompleted && canEditExamination) || canViewExaminationHistory || examBlockingReason != null) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (canFillExaminationHere) {
                                    Button(
                                        onClick = { onOpenExaminationForm(v.visitId) },
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_fill_examination_button"),
                                    ) {
                                        Icon(Icons.Outlined.MedicalServices, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Isi Pemeriksaan",
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            softWrap = true,
                                            maxLines = 2,
                                        )
                                    }
                                }
                                if (examCompleted && canViewExamination) {
                                    OutlinedButton(
                                        onClick = { onOpenExaminationResult(v.visitId) },
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_view_examination_button"),
                                    ) {
                                        Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Lihat Pemeriksaan",
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            softWrap = true,
                                            maxLines = 2,
                                        )
                                    }
                                }
                                if (examCompleted && canEditExamination) {
                                    OutlinedButton(
                                        onClick = { onEditExamination(v.visitId) },
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_edit_examination_button"),
                                    ) {
                                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Edit Pemeriksaan",
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            softWrap = true,
                                            maxLines = 2,
                                        )
                                    }
                                }
                                if (canViewExaminationHistory) {
                                    OutlinedButton(
                                        onClick = { onOpenParticipantExaminationHistory(v.participantId) },
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_participant_examination_history_button"),
                                    ) {
                                        Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Riwayat Pemeriksaan Peserta",
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            softWrap = true,
                                            maxLines = 2,
                                        )
                                    }
                                }
                                if (examBlockingReason != null) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("visit_detail_examination_blocked_reason"),
                                    ) {
                                        Text(
                                            text = examBlockingReason,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(12.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val serviceStation = bundle.stations.firstOrNull {
                        it.stationType == DatabaseConstants.VisitStage.SERVICE
                    }
                    val serviceCompleted = serviceStation?.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED
                    val canFillServiceHere = isSessionOpen &&
                        v.currentStage == DatabaseConstants.VisitStage.SERVICE &&
                        leaseOwnedByActor &&
                        canCreateService &&
                        !serviceCompleted

                    if (canFillServiceHere || (serviceCompleted && canViewService) || canViewServiceHistory) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (canFillServiceHere) {
                                    Button(
                                        onClick = { onOpenServiceForm(v.visitId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_fill_service_button"),
                                    ) {
                                        Icon(Icons.Outlined.VolunteerActivism, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Isi Formulir Meja Layanan")
                                    }
                                }
                                if (serviceCompleted && canViewService) {
                                    OutlinedButton(
                                        onClick = { onOpenServiceResult(v.visitId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_view_service_button"),
                                    ) {
                                        Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Lihat Layanan Kunjungan")
                                    }
                                }
                                if (canViewServiceHistory) {
                                    OutlinedButton(
                                        onClick = { onOpenParticipantServiceHistory(v.participantId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_participant_service_history_button"),
                                    ) {
                                        Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Riwayat Layanan Peserta")
                                    }
                                }
                            }
                        }
                    }

                    if (canCreateFollowUp || canCreateReferral || canViewFollowUps) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (canCreateFollowUp) {
                                    Button(
                                        onClick = { onCreateFollowUp(v.participantId, v.visitId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_create_followup_button"),
                                    ) {
                                        Icon(Icons.Outlined.AssignmentTurnedIn, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Buat Tindak Lanjut dari Kunjungan")
                                    }
                                }
                                if (canCreateReferral) {
                                    OutlinedButton(
                                        onClick = { onCreateReferral(v.participantId, v.visitId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_create_referral_button"),
                                    ) {
                                        Icon(Icons.Outlined.LocalHospital, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Buat Rujukan dari Kunjungan")
                                    }
                                }
                                if (canViewFollowUps) {
                                    OutlinedButton(
                                        onClick = { onOpenParticipantFollowUpHistory(v.participantId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_followup_history_button"),
                                    ) {
                                        Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Riwayat Tindak Lanjut & Rujukan")
                                    }
                                }
                            }
                        }
                    }

                    if (canCompleteVisit || canViewVisitSummary || uiState.canViewVisits) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (canCompleteVisit || uiState.canViewVisits) {
                                    Button(
                                        onClick = { onOpenVisitCompletion(v.visitId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_open_completion_button"),
                                    ) {
                                        Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            if (v.visitStatus == DatabaseConstants.VisitStatus.COMPLETED) {
                                                "Status Penyelesaian & Koreksi"
                                            } else {
                                                "Checklist & Selesaikan Kunjungan"
                                            },
                                        )
                                    }
                                }
                                if (canViewVisitSummary) {
                                    OutlinedButton(
                                        onClick = { onOpenVisitSummary(v.visitId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_detail_open_summary_button"),
                                    ) {
                                        Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Ringkasan Kunjungan Peserta")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Status Tiap Stasiun (${bundle.stations.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    items(bundle.stations, key = { it.stationId }) { st ->
                        StationProgressCard(station = st)
                    }

                    if (uiState.canViewHistory) {
                        item {
                            Text(
                                text = "Riwayat Kejadian Kunjungan (${bundle.events.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        items(bundle.events, key = { it.eventId }) { evt ->
                            VisitEventTimelineCard(event = evt)
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun StationProgressCard(station: StationQueueEntrySummary) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${station.stationLabel} (#${station.queueNumber})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                PosMawarBadge(
                    text = station.queueStatusLabel,
                    tone = stationStatusBadgeTone(station.queueStatus),
                )
            }
            if (!station.handledByName.isNullOrBlank()) {
                Text(
                    text = "Petugas: ${station.handledByName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (station.startedAt != null || station.finishedAt != null) {
                Text(
                    text = "Mulai: ${formatVisitTimeShort(station.startedAt)} • Selesai: ${formatVisitTimeShort(station.finishedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!station.notes.isNullOrBlank()) {
                Text(
                    text = "Catatan: ${station.notes}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun VisitEventTimelineCard(event: VisitEventSummary) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    PosMawarBadge(text = event.eventType, tone = BadgeTone.NEUTRAL)
                    Text(
                        text = formatVisitDateTime(event.occurredAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = event.eventDetail ?: "-",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!event.actorName.isNullOrBlank()) {
                    Text(
                        text = "Oleh: ${event.actorName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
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

@Composable
private fun EditVisitDialog(
    participantName: String,
    queueNumber: Int,
    initialNotes: String,
    onConfirm: (notes: String?, correctionReason: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var notesText by remember(initialNotes) { mutableStateOf(initialNotes) }
    var reasonText by remember { mutableStateOf("") }
    var reasonError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Ubah Catatan Kunjungan #$queueNumber",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Peserta: $participantName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = notesText,
                    onValueChange = { notesText = it },
                    label = { Text("Catatan Kunjungan") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("visit_edit_notes_input"),
                )
                OutlinedTextField(
                    value = reasonText,
                    onValueChange = {
                        reasonText = it
                        if (reasonError != null) reasonError = null
                    },
                    label = { Text("Alasan Perubahan (wajib)") },
                    isError = reasonError != null,
                    supportingText = reasonError?.let { msg -> { Text(msg) } },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("visit_edit_reason_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanReason = reasonText.trim()
                    if (cleanReason.length < 3) {
                        reasonError = "Alasan perubahan minimal 3 karakter."
                    } else {
                        onConfirm(notesText.trim().takeIf { it.isNotEmpty() }, cleanReason)
                    }
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("visit_edit_confirm_button"),
            ) {
                Text("Simpan Perubahan")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Batal")
            }
        },
    )
}
