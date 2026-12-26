package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.core.auth.PosMawarPermission
import com.example.core.session.SessionDetailSummary
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.AuditLogEntity
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.PosyanduSessionViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailScreen(
    viewModel: PosyanduSessionViewModel,
    sessionId: String,
    onEditSession: (String) -> Unit,
    onOpenVisitRegistration: (String) -> Unit = {},
    onOpenVisitList: (String) -> Unit = {},
    onOpenQueues: (String) -> Unit = {},
    onOpenServiceSummary: (String) -> Unit = {},
    onOpenServiceCatalog: () -> Unit = {},
    onOpenFollowUpDashboard: () -> Unit = {},
    onOpenOperationalSummary: (String) -> Unit = {},
    onOpenClosingReview: (String) -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showOpenDialog by remember { mutableStateOf(false) }
    var showCloseDialog by remember { mutableStateOf(false) }
    var showCancelDialog by remember { mutableStateOf(false) }
    var showAssignDialog by remember { mutableStateOf(false) }

    LaunchedEffect(sessionId) {
        viewModel.loadSessionDetail(sessionId)
        if (uiState.hasPermission(PosMawarPermission.SESSIONS_ASSIGN_CADRES) ||
            uiState.hasPermission(PosMawarPermission.SESSIONS_EDIT)
        ) {
            viewModel.loadAssignableCadres()
        }
    }

    val summary = uiState.selectedSessionDetail?.takeIf { it.session.sessionId == sessionId }
        ?: uiState.allSessions.firstOrNull { it.session.sessionId == sessionId }

    if (showOpenDialog && summary != null) {
        OpenSessionConfirmDialog(
            sessionTitle = summary.session.title,
            onConfirm = {
                showOpenDialog = false
                viewModel.openSession(sessionId)
            },
            onDismiss = { showOpenDialog = false },
        )
    }

    if (showCloseDialog && summary != null) {
        CloseSessionDialog(
            summary = summary,
            onConfirm = { closingNote ->
                showCloseDialog = false
                viewModel.closeSession(sessionId, closingNote)
            },
            onDismiss = { showCloseDialog = false },
        )
    }

    if (showCancelDialog && summary != null) {
        CancelSessionDialog(
            sessionTitle = summary.session.title,
            onConfirm = { reason ->
                showCancelDialog = false
                viewModel.cancelSession(sessionId, reason)
            },
            onDismiss = { showCancelDialog = false },
        )
    }

    if (showAssignDialog) {
        AssignCadreDialog(
            cadres = uiState.assignableCadres,
            onConfirm = { uid, role ->
                showAssignDialog = false
                viewModel.assignCadre(sessionId, uid, role)
            },
            onDismiss = { showAssignDialog = false },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Detail Sesi Posyandu",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("session_detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadSessionDetail(sessionId) },
                        modifier = Modifier.testTag("session_detail_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan detail sesi",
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
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (uiState.isLoading) {
                    item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
                }

                uiState.errorMessage?.let { err ->
                    item {
                        SessionFeedbackBanner(
                            message = err,
                            isError = true,
                            onDismiss = viewModel::clearMessages,
                        )
                    }
                }

                uiState.statusMessage?.let { msg ->
                    item {
                        SessionFeedbackBanner(
                            message = msg,
                            isError = false,
                            onDismiss = viewModel::clearMessages,
                        )
                    }
                }

                if (summary == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Memuat atau Sesi Tidak Ditemukan",
                            description = "Data sesi belum tersedia atau Anda tidak memiliki hak akses membacanya.",
                        )
                    }
                } else {
                    item {
                        SessionMetadataCard(summary = summary)
                    }

                    item {
                        SessionLifecycleActionsCard(
                            summary = summary,
                            canOpen = uiState.hasPermission(PosMawarPermission.SESSIONS_OPEN),
                            canClose = uiState.hasPermission(PosMawarPermission.SESSIONS_CLOSE),
                            canEdit = uiState.hasPermission(PosMawarPermission.SESSIONS_EDIT),
                            canCancel = uiState.hasPermission(PosMawarPermission.SESSIONS_CANCEL),
                            onOpenClick = { showOpenDialog = true },
                            onCloseClick = { showCloseDialog = true },
                            onEditClick = { onEditSession(sessionId) },
                            onCancelClick = { showCancelDialog = true },
                        )
                    }

                    if (summary.canonicalStatus == DatabaseConstants.SessionStatus.CLOSED && summary.closingSummary != null) {
                        item {
                            ClosingSummaryCard(summary = summary)
                        }
                    }

                    if (summary.canonicalStatus == DatabaseConstants.SessionStatus.CANCELLED) {
                        item {
                            CancellationNoticeCard(summary = summary)
                        }
                    }

                    item {
                        AssignedCadresCard(
                            summary = summary,
                            canAssignCadres = uiState.hasPermission(PosMawarPermission.SESSIONS_ASSIGN_CADRES),
                            onOpenAssignDialog = {
                                viewModel.loadAssignableCadres()
                                showAssignDialog = true
                            },
                            onRemoveCadre = { targetUserId ->
                                viewModel.removeCadre(sessionId, targetUserId)
                            },
                        )
                    }

                    item {
                        SessionVisitQueueActionsCard(
                            summary = summary,
                            canRegisterVisit = uiState.hasPermission(PosMawarPermission.VISITS_REGISTER),
                            canViewVisits = uiState.hasPermission(PosMawarPermission.VISITS_VIEW),
                            canViewQueues = uiState.hasPermission(PosMawarPermission.QUEUES_VIEW),
                            canViewServiceSummary = uiState.hasPermission(PosMawarPermission.SERVICES_VIEW_HISTORY) ||
                                uiState.hasPermission(PosMawarPermission.SERVICES_VIEW),
                            canManageServiceCatalog = uiState.hasPermission(PosMawarPermission.SERVICES_MANAGE_CATALOG),
                            canViewFollowUps = uiState.hasPermission(PosMawarPermission.FOLLOWUPS_VIEW),
                            canViewOperationalSummary = uiState.hasPermission(PosMawarPermission.SESSIONS_VIEW_OPERATIONAL_SUMMARY),
                            canOpenClosingReview = uiState.hasPermission(PosMawarPermission.SESSIONS_VIEW_OPERATIONAL_SUMMARY) ||
                                uiState.hasPermission(PosMawarPermission.SESSIONS_CLOSE) ||
                                uiState.hasPermission(PosMawarPermission.SESSIONS_CLOSE_REVIEW),
                            onOpenRegistration = { onOpenVisitRegistration(sessionId) },
                            onOpenVisitList = { onOpenVisitList(sessionId) },
                            onOpenQueues = { onOpenQueues(sessionId) },
                            onOpenServiceSummary = { onOpenServiceSummary(sessionId) },
                            onOpenServiceCatalog = onOpenServiceCatalog,
                            onOpenFollowUpDashboard = onOpenFollowUpDashboard,
                            onOpenOperationalSummary = { onOpenOperationalSummary(sessionId) },
                            onOpenClosingReview = { onOpenClosingReview(sessionId) },
                        )
                    }

                    if (uiState.canViewHistory && uiState.selectedSessionAuditLogs.isNotEmpty()) {
                        item {
                            Text(
                                text = "Riwayat Audit Aktivitas Sesi",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        items(uiState.selectedSessionAuditLogs, key = { it.auditId }) { log ->
                            SessionAuditLogCard(log = log)
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun SessionMetadataCard(summary: SessionDetailSummary) {
    val s = summary.session
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = s.sessionCode,
                    style = MaterialTheme.typography.labelLarge,
                    color = PosMawarThemeTokens.semantic.primaryText,
                    fontWeight = FontWeight.Bold,
                )
                PosMawarBadge(
                    text = DatabaseConstants.SessionStatus.displayLabel(summary.canonicalStatus),
                    tone = sessionStatusBadgeTone(summary.canonicalStatus),
                )
            }

            Text(
                text = s.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            DetailRow("Tanggal Kegiatan", formatSessionDateDisplay(s.sessionDate))
            DetailRow("Waktu Rencana", formatTimeWindow(s.plannedStartTime, s.plannedEndTime))
            DetailRow("Lokasi", s.locationName)
            DetailRow("Cakupan Sasaran", summary.targetCategoryScopeLabel)
            DetailRow("Penanggung Jawab", summary.personInChargeName ?: "Belum ditetapkan")
            DetailRow("Total Kunjungan", "${summary.totalVisitsCount} (${summary.unfinishedVisitsCount} belum selesai)")
            if (!s.notes.isNullOrBlank()) {
                DetailRow("Catatan", s.notes)
            }
            if (summary.openedByName != null) {
                DetailRow("Dibuka Oleh", "${summary.openedByName} (${formatSessionTimestamp(s.openedAt)})")
            }
        }
    }
}

@Composable
private fun SessionLifecycleActionsCard(
    summary: SessionDetailSummary,
    canOpen: Boolean,
    canClose: Boolean,
    canEdit: Boolean,
    canCancel: Boolean,
    onOpenClick: () -> Unit,
    onCloseClick: () -> Unit,
    onEditClick: () -> Unit,
    onCancelClick: () -> Unit,
) {
    val st = summary.canonicalStatus
    val isDraft = st == DatabaseConstants.SessionStatus.DRAFT
    val isOpen = st == DatabaseConstants.SessionStatus.OPEN
    val hasAnyLifecycleButton = (isDraft && (canOpen || canEdit || canCancel)) ||
        (isOpen && (canClose || canEdit || canCancel))

    if (!hasAnyLifecycleButton && (isDraft || isOpen)) {
        return
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Kontrol Siklus Kegiatan",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            when (st) {
                DatabaseConstants.SessionStatus.DRAFT -> {
                    if (canOpen) {
                        Button(
                            onClick = onOpenClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("session_open_button"),
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Buka Sesi Posyandu")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (canEdit) {
                            OutlinedButton(
                                onClick = onEditClick,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("session_edit_button"),
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Ubah")
                            }
                        }
                        if (canCancel) {
                            OutlinedButton(
                                onClick = onCancelClick,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("session_cancel_button"),
                            ) {
                                Icon(Icons.Outlined.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Batalkan")
                            }
                        }
                    }
                }

                DatabaseConstants.SessionStatus.OPEN -> {
                    if (canClose) {
                        Button(
                            onClick = onCloseClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("session_close_button"),
                        ) {
                            Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Tutup Sesi Posyandu")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (canEdit) {
                            OutlinedButton(
                                onClick = onEditClick,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("session_edit_button"),
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Ubah")
                            }
                        }
                        if (canCancel) {
                            OutlinedButton(
                                onClick = onCancelClick,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("session_cancel_button"),
                            ) {
                                Icon(Icons.Outlined.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Batalkan")
                            }
                        }
                    }
                }

                DatabaseConstants.SessionStatus.CLOSED -> {
                    Text(
                        text = "Sesi telah selesai dan terkunci sebagai arsip historis. Tidak dapat dibuka ulang atau diubah.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                DatabaseConstants.SessionStatus.CANCELLED -> {
                    Text(
                        text = "Sesi berstatus Dibatalkan. Catatan tetap disimpan permanen demi jejak audit.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun ClosingSummaryCard(summary: SessionDetailSummary) {
    val closing = summary.closingSummary ?: return
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("session_closing_summary_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Ringkasan Penutupan Sesi",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            DetailRow("Ditutup Oleh", "${summary.closedByName ?: "-"} (${formatSessionTimestamp(closing.closedAtEpochMs)})")
            DetailRow("Total Kunjungan", "${closing.totalVisits}")
            DetailRow("Kunjungan Selesai", "${closing.completedVisits}")
            DetailRow("Belum Selesai (Dirangkum Aman)", "${closing.unfinishedVisits}")
            DetailRow("Peserta Unik Terlindungi", "${closing.distinctParticipantsPreserved}")
            if (!closing.closingNote.isNullOrBlank()) {
                DetailRow("Catatan Penutupan", closing.closingNote)
            }
        }
    }
}

@Composable
private fun CancellationNoticeCard(summary: SessionDetailSummary) {
    val s = summary.session
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("session_cancellation_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Informasi Pembatalan Sesi",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error,
            )
            DetailRow("Alasan Pembatalan", s.cancellationReason ?: "-")
            DetailRow("Dibatalkan Oleh", "${summary.cancelledByName ?: "-"} (${formatSessionTimestamp(s.cancelledAt)})")
        }
    }
}

@Composable
private fun AssignedCadresCard(
    summary: SessionDetailSummary,
    canAssignCadres: Boolean,
    onOpenAssignDialog: () -> Unit,
    onRemoveCadre: (String) -> Unit,
) {
    val canMutate = canAssignCadres && (
        summary.canonicalStatus == DatabaseConstants.SessionStatus.DRAFT ||
            summary.canonicalStatus == DatabaseConstants.SessionStatus.OPEN
        )

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("session_cadres_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Kader Ditugaskan (${summary.assignedCadres.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Penugasan melengkapi tugas lapangan tanpa melewati izin RBAC.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (canMutate) {
                    OutlinedButton(
                        onClick = onOpenAssignDialog,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("session_assign_cadre_button"),
                    ) {
                        Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tugaskan")
                    }
                }
            }

            if (summary.assignedCadres.isEmpty()) {
                Text(
                    text = "Belum ada kader yang ditugaskan pada sesi ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                summary.assignedCadres.forEach { cadre ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cadre.fullName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${DatabaseConstants.SessionCadreRole.displayLabel(cadre.assignmentRole)} • ${cadre.roleDisplayName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (canMutate) {
                                IconButton(
                                    onClick = { onRemoveCadre(cadre.userId) },
                                    modifier = Modifier.testTag("session_remove_cadre_${cadre.userId}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Lepas penugasan ${cadre.fullName}",
                                        tint = MaterialTheme.colorScheme.error,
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

@Composable
private fun SessionAuditLogCard(log: AuditLogEntity) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    PosMawarBadge(text = log.action, tone = BadgeTone.NEUTRAL)
                    Text(
                        text = formatSessionTimestamp(log.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = log.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun SessionVisitQueueActionsCard(
    summary: SessionDetailSummary,
    canRegisterVisit: Boolean,
    canViewVisits: Boolean,
    canViewQueues: Boolean,
    canViewServiceSummary: Boolean = false,
    canManageServiceCatalog: Boolean = false,
    canViewFollowUps: Boolean = false,
    canViewOperationalSummary: Boolean = false,
    canOpenClosingReview: Boolean = false,
    onOpenRegistration: () -> Unit,
    onOpenVisitList: () -> Unit,
    onOpenQueues: () -> Unit,
    onOpenServiceSummary: () -> Unit = {},
    onOpenServiceCatalog: () -> Unit = {},
    onOpenFollowUpDashboard: () -> Unit = {},
    onOpenOperationalSummary: () -> Unit = {},
    onOpenClosingReview: () -> Unit = {},
) {
    val isOpen = summary.canonicalStatus == DatabaseConstants.SessionStatus.OPEN
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("session_visit_queue_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Kunjungan & Antrean Pelayanan (Tahap 7B-1)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = if (isOpen) {
                    "Sesi terbuka untuk pendaftaran peserta baru (QR/manual) serta pengelolaan antrean meja Pengukuran, Pemeriksaan, dan Pelayanan."
                } else {
                    "Pendaftaran baru hanya tersedia saat sesi berstatus Berlangsung (OPEN). Anda tetap dapat meninjau riwayat kunjungan yang tercatat."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (isOpen && canRegisterVisit) {
                Button(
                    onClick = onOpenRegistration,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("session_register_visit_button"),
                ) {
                    Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Daftarkan Kunjungan Peserta")
                }
            }

            if (canViewVisits || canViewQueues) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (canViewVisits) {
                        OutlinedButton(
                            onClick = onOpenVisitList,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("session_open_visits_button"),
                        ) {
                            Icon(Icons.Outlined.FormatListNumbered, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Daftar Kunjungan")
                        }
                    }
                    if (canViewQueues) {
                        OutlinedButton(
                            onClick = onOpenQueues,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("session_open_queues_button"),
                        ) {
                            Icon(Icons.Outlined.ConfirmationNumber, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Antrean Meja")
                        }
                    }
                }
            }

            if (canViewServiceSummary || canManageServiceCatalog) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (canViewServiceSummary) {
                        OutlinedButton(
                            onClick = onOpenServiceSummary,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("session_open_service_summary_button"),
                        ) {
                            Icon(Icons.Outlined.Assessment, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Ringkasan Pelayanan")
                        }
                    }
                    if (canManageServiceCatalog) {
                        OutlinedButton(
                            onClick = onOpenServiceCatalog,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("session_open_service_catalog_button"),
                        ) {
                            Icon(Icons.Outlined.Category, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Katalog Pelayanan")
                        }
                    }
                }
            }

            if (canViewFollowUps) {
                OutlinedButton(
                    onClick = onOpenFollowUpDashboard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("session_open_followups_button"),
                ) {
                    Icon(Icons.Outlined.AssignmentTurnedIn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tindak Lanjut & Rujukan")
                }
            }

            if (canViewOperationalSummary || canOpenClosingReview) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (canViewOperationalSummary) {
                        OutlinedButton(
                            onClick = onOpenOperationalSummary,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("session_open_operational_summary_button"),
                        ) {
                            Icon(Icons.Outlined.Assessment, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Rekap Operasional")
                        }
                    }
                    if (canOpenClosingReview && summary.canonicalStatus != DatabaseConstants.SessionStatus.DRAFT &&
                        summary.canonicalStatus != DatabaseConstants.SessionStatus.CANCELLED
                    ) {
                        Button(
                            onClick = onOpenClosingReview,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("session_open_closing_review_button"),
                        ) {
                            Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                if (summary.canonicalStatus == DatabaseConstants.SessionStatus.CLOSED) {
                                    "Tinjauan Arsip"
                                } else {
                                    "Tinjau & Tutup"
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.6f),
        )
    }
}
