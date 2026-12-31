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
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.sync.SyncStatusSnapshot
import com.example.core.visit.StationQueueEntrySummary
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SyncStatusCompactPill
import com.example.ui.viewmodel.VisitQueueViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QueueScreen(
    viewModel: VisitQueueViewModel,
    sessionId: String?,
    onOpenRegistration: (String) -> Unit,
    onOpenVisitList: (String) -> Unit,
    onOpenVisitDetail: (String) -> Unit,
    onOpenSessions: () -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialStage: String? = null,
    canCreateMeasurement: Boolean = false,
    canViewMeasurement: Boolean = false,
    onOpenMeasurementForm: (String) -> Unit = {},
    onOpenVisitMeasurement: (String) -> Unit = {},
    canCreateExamination: Boolean = false,
    canViewExamination: Boolean = false,
    canEditExamination: Boolean = false,
    onOpenExaminationForm: (String) -> Unit = {},
    onOpenVisitExamination: (String) -> Unit = {},
    onEditExamination: (String) -> Unit = onOpenExaminationForm,
    canCreateService: Boolean = false,
    canViewService: Boolean = false,
    canViewServiceHistory: Boolean = false,
    canManageServiceCatalog: Boolean = false,
    onOpenServiceForm: (String) -> Unit = {},
    onOpenVisitService: (String) -> Unit = {},
    onOpenServiceSummary: (String) -> Unit = {},
    onOpenServiceCatalog: () -> Unit = {},
    syncStatus: SyncStatusSnapshot? = null,
    onOpenSyncStatus: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val effectiveSessionId = sessionId?.takeIf { it.isNotBlank() } ?: uiState.selectedSessionId

    var claimTargetEntry by remember { mutableStateOf<StationQueueEntrySummary?>(null) }
    var completeTargetEntry by remember { mutableStateOf<StationQueueEntrySummary?>(null) }

    LaunchedEffect(initialStage) {
        val validStage = initialStage?.trim()?.uppercase()?.takeIf {
            it == DatabaseConstants.VisitStage.MEASUREMENT ||
                it == DatabaseConstants.VisitStage.EXAMINATION ||
                it == DatabaseConstants.VisitStage.SERVICE
        }
        if (validStage != null) {
            viewModel.selectStationTab(validStage)
        }
    }

    LaunchedEffect(effectiveSessionId, uiState.activeUserSession?.sessionToken) {
        if (!effectiveSessionId.isNullOrBlank()) {
            viewModel.loadSessionContext(effectiveSessionId)
        }
    }

    uiState.conflictDialogMessage?.let { msg ->
        VisitConflictAlertDialog(
            message = msg,
            onDismiss = viewModel::clearMessages,
        )
    }

    claimTargetEntry?.let { entry ->
        ClaimConfirmationDialog(
            entry = entry,
            onConfirm = {
                claimTargetEntry = null
                viewModel.claimVisitStage(entry.visitId, entry.stationType)
            },
            onDismiss = { claimTargetEntry = null },
        )
    }

    completeTargetEntry?.let { entry ->
        CompleteStageNotesDialog(
            participantName = entry.participantName,
            stationLabel = entry.stationLabel,
            onConfirm = { notes ->
                completeTargetEntry = null
                viewModel.completeStationStage(entry.visitId, entry.stationType, notes)
            },
            onDismiss = { completeTargetEntry = null },
        )
    }

    val stationTabs = listOf(
        DatabaseConstants.VisitStage.MEASUREMENT to "Pengukuran",
        DatabaseConstants.VisitStage.EXAMINATION to "Pemeriksaan",
        DatabaseConstants.VisitStage.SERVICE to "Layanan",
    )
    val selectedTabIndex = stationTabs.indexOfFirst { it.first == uiState.selectedStationTab }.coerceAtLeast(0)
    val snapshot = uiState.queuesSnapshot
    val activeBucket = snapshot?.bucketFor(uiState.selectedStationTab)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Antrean Layanan",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("queue_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    if (syncStatus != null) {
                        SyncStatusCompactPill(
                            syncStatus = syncStatus,
                            onClick = onOpenSyncStatus,
                            modifier = Modifier.padding(end = 4.dp),
                        )
                    }
                    if (!effectiveSessionId.isNullOrBlank()) {
                        IconButton(
                            onClick = { viewModel.refreshSessionData() },
                            modifier = Modifier.testTag("queue_refresh_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Segarkan antrean",
                            )
                        }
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
            Column(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxSize(),
            ) {
                if (!effectiveSessionId.isNullOrBlank() && uiState.activeUserSession != null && uiState.canViewQueues) {
                    val tabActiveColor = PosMawarThemeTokens.semantic.primaryText
                    val tabInactiveColor = MaterialTheme.colorScheme.onSurfaceVariant
                    PrimaryTabRow(
                        selectedTabIndex = selectedTabIndex,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = tabActiveColor,
                    ) {
                        stationTabs.forEach { (stationCode, label) ->
                            val b = snapshot?.bucketFor(stationCode)
                            val activeCount = (b?.waiting?.size ?: 0) + (b?.inProgress?.size ?: 0)
                            Tab(
                                selected = uiState.selectedStationTab == stationCode,
                                onClick = { viewModel.selectStationTab(stationCode) },
                                selectedContentColor = tabActiveColor,
                                unselectedContentColor = tabInactiveColor,
                                text = {
                                    Text(
                                        text = "$label ($activeCount)",
                                        style = MaterialTheme.typography.labelMedium,
                                        textAlign = TextAlign.Center,
                                        softWrap = true,
                                        maxLines = 2,
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("queue_tab_${stationCode.lowercase()}"),
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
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
                                description = "Silakan masuk dengan akun kader Anda untuk melihat dan mengklaim antrean pelayanan.",
                                actionLabel = "Masuk Akun Kader",
                                onActionClick = onOpenUserLogin,
                            )
                        }
                    } else if (!uiState.canViewQueues) {
                        item {
                            SessionAccessRequiredCard(
                                title = "Hak Akses Antrean Tidak Tersedia",
                                description = "Akun Anda tidak memiliki izin queues.view untuk melihat antrean stasiun pelayanan.",
                                actionLabel = null,
                                onActionClick = null,
                            )
                        }
                    } else if (effectiveSessionId.isNullOrBlank()) {
                        item {
                            SessionAccessRequiredCard(
                                title = "Belum Ada Sesi Terbuka (OPEN)",
                                description = "Buka daftar Sesi Posyandu untuk memilih sesi kegiatan atau membuka sesi baru terlebih dahulu.",
                                actionLabel = "Buka Sesi Posyandu",
                                onActionClick = onOpenSessions,
                            )
                        }
                    } else {
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = snapshot?.sessionCode ?: uiState.selectedSessionCode,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = PosMawarThemeTokens.semantic.primaryText,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        PosMawarBadge(
                                            text = "Klaim Aktif: ${snapshot?.totalActiveLeases ?: 0}",
                                            tone = BadgeTone.PRIMARY,
                                        )
                                        PosMawarBadge(
                                            text = DatabaseConstants.SessionStatus.displayLabel(
                                                snapshot?.sessionStatus ?: uiState.selectedSessionStatus,
                                            ),
                                            tone = sessionStatusBadgeTone(
                                                snapshot?.sessionStatus ?: uiState.selectedSessionStatus,
                                            ),
                                        )
                                    }
                                    Text(
                                        text = snapshot?.sessionTitle ?: uiState.selectedSessionTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if ((uiState.canRegisterVisit && uiState.isSessionOpen) || uiState.canViewVisits) {
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (uiState.canRegisterVisit && uiState.isSessionOpen) {
                                                Button(
                                                    onClick = { onOpenRegistration(effectiveSessionId) },
                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                                    modifier = Modifier
                                                        .heightIn(min = 48.dp)
                                                        .testTag("queue_register_visit_button"),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.PersonAdd,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = "Daftar Baru",
                                                        textAlign = TextAlign.Center,
                                                        softWrap = true,
                                                        maxLines = 2,
                                                    )
                                                }
                                            }
                                            if (uiState.canViewVisits) {
                                                OutlinedButton(
                                                    onClick = { onOpenVisitList(effectiveSessionId) },
                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                                    modifier = Modifier
                                                        .heightIn(min = 48.dp)
                                                        .testTag("queue_open_visit_list_button"),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.EventAvailable,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = "Semua Kunjungan",
                                                        textAlign = TextAlign.Center,
                                                        softWrap = true,
                                                        maxLines = 2,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (canViewServiceHistory || canManageServiceCatalog) {
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (canViewServiceHistory) {
                                                OutlinedButton(
                                                    onClick = { onOpenServiceSummary(effectiveSessionId) },
                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                                    modifier = Modifier
                                                        .heightIn(min = 48.dp)
                                                        .testTag("queue_open_service_summary_button"),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Assessment,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = "Ringkasan Layanan",
                                                        textAlign = TextAlign.Center,
                                                        softWrap = true,
                                                        maxLines = 2,
                                                    )
                                                }
                                            }
                                            if (canManageServiceCatalog) {
                                                OutlinedButton(
                                                    onClick = onOpenServiceCatalog,
                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                                    modifier = Modifier
                                                        .heightIn(min = 48.dp)
                                                        .testTag("queue_open_service_catalog_button"),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Category,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = "Katalog Layanan",
                                                        textAlign = TextAlign.Center,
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

                        if (activeBucket != null) {
                            item {
                                Text(
                                    text = "Sedang Diklaim / Diproses (${activeBucket.inProgress.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = PosMawarThemeTokens.semantic.primaryText,
                                )
                            }

                            if (activeBucket.inProgress.isEmpty()) {
                                item {
                                    Text(
                                        text = "Belum ada peserta yang sedang diproses di ${activeBucket.stationLabel}.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                items(activeBucket.inProgress, key = { it.stationId }) { entry ->
                                    StationQueueItemCard(
                                        entry = entry,
                                        isOwnedByActor = uiState.isLeaseOwnedByActor(entry.activeLease),
                                        isSessionOpen = uiState.isSessionOpen,
                                        isMutating = uiState.isMutating,
                                        canClaim = uiState.canClaimVisit,
                                        canRelease = uiState.canReleaseClaim,
                                        canForceRelease = uiState.canForceReleaseQueue,
                                        onClaimClick = { claimTargetEntry = entry },
                                        onStartClick = {
                                            viewModel.startStationStage(entry.visitId, entry.stationType)
                                        },
                                        onRenewClick = { viewModel.renewLease(entry.visitId) },
                                        onReleaseClick = { viewModel.releaseLease(entry.visitId) },
                                        onCompleteClick = { completeTargetEntry = entry },
                                        onOpenDetail = { onOpenVisitDetail(entry.visitId) },
                                        canCreateMeasurement = canCreateMeasurement,
                                        canViewMeasurement = canViewMeasurement,
                                        onOpenMeasurementForm = { onOpenMeasurementForm(entry.visitId) },
                                        onOpenMeasurementResult = { onOpenVisitMeasurement(entry.visitId) },
                                        canCreateExamination = canCreateExamination,
                                        canViewExamination = canViewExamination,
                                        canEditExamination = canEditExamination,
                                        onOpenExaminationForm = { onOpenExaminationForm(entry.visitId) },
                                        onOpenExaminationResult = { onOpenVisitExamination(entry.visitId) },
                                        onEditExamination = { onEditExamination(entry.visitId) },
                                        canCreateService = canCreateService,
                                        canViewService = canViewService,
                                        onOpenServiceForm = { onOpenServiceForm(entry.visitId) },
                                        onOpenServiceResult = { onOpenVisitService(entry.visitId) },
                                    )
                                }
                            }

                            item {
                                Text(
                                    text = "Antrean Menunggu (${activeBucket.waiting.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            if (activeBucket.waiting.isEmpty()) {
                                item {
                                    SessionEmptyStateCard(
                                        title = "Antrean ${activeBucket.stationLabel} Kosong",
                                        description = "Peserta akan muncul di sini setelah tahap sebelumnya diselesaikan. Nomor urut tetap terjaga dan tidak diacak.",
                                    )
                                }
                            } else {
                                items(activeBucket.waiting, key = { it.stationId }) { entry ->
                                    StationQueueItemCard(
                                        entry = entry,
                                        isOwnedByActor = false,
                                        isSessionOpen = uiState.isSessionOpen,
                                        isMutating = uiState.isMutating,
                                        canClaim = uiState.canClaimVisit,
                                        canRelease = uiState.canReleaseClaim,
                                        canForceRelease = uiState.canForceReleaseQueue,
                                        onClaimClick = { claimTargetEntry = entry },
                                        onStartClick = {},
                                        onRenewClick = {},
                                        onReleaseClick = {},
                                        onCompleteClick = {},
                                        onOpenDetail = { onOpenVisitDetail(entry.visitId) },
                                    )
                                }
                            }

                            if (activeBucket.completed.isNotEmpty()) {
                                item {
                                    Text(
                                        text = "Selesai di ${activeBucket.stationLabel} (${activeBucket.completed.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                items(activeBucket.completed, key = { it.stationId }) { entry ->
                                    StationQueueItemCard(
                                        entry = entry,
                                        isOwnedByActor = false,
                                        isSessionOpen = uiState.isSessionOpen,
                                        isMutating = uiState.isMutating,
                                        canClaim = false,
                                        canRelease = false,
                                        canForceRelease = false,
                                        onClaimClick = {},
                                        onStartClick = {},
                                        onRenewClick = {},
                                        onReleaseClick = {},
                                        onCompleteClick = {},
                                        onOpenDetail = { onOpenVisitDetail(entry.visitId) },
                                        canCreateMeasurement = false,
                                        canViewMeasurement = canViewMeasurement,
                                        onOpenMeasurementForm = {},
                                        onOpenMeasurementResult = { onOpenVisitMeasurement(entry.visitId) },
                                        canCreateExamination = false,
                                        canViewExamination = canViewExamination,
                                        canEditExamination = canEditExamination,
                                        onOpenExaminationForm = {},
                                        onOpenExaminationResult = { onOpenVisitExamination(entry.visitId) },
                                        onEditExamination = { onEditExamination(entry.visitId) },
                                        canCreateService = false,
                                        canViewService = canViewService,
                                        onOpenServiceForm = {},
                                        onOpenServiceResult = { onOpenVisitService(entry.visitId) },
                                    )
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StationQueueItemCard(
    entry: StationQueueEntrySummary,
    isOwnedByActor: Boolean,
    isSessionOpen: Boolean,
    isMutating: Boolean,
    canClaim: Boolean,
    canRelease: Boolean,
    canForceRelease: Boolean,
    onClaimClick: () -> Unit,
    onStartClick: () -> Unit,
    onRenewClick: () -> Unit,
    onReleaseClick: () -> Unit,
    onCompleteClick: () -> Unit,
    onOpenDetail: () -> Unit,
    canCreateMeasurement: Boolean = false,
    canViewMeasurement: Boolean = false,
    onOpenMeasurementForm: () -> Unit = {},
    onOpenMeasurementResult: () -> Unit = {},
    canCreateExamination: Boolean = false,
    canViewExamination: Boolean = false,
    canEditExamination: Boolean = false,
    onOpenExaminationForm: () -> Unit = {},
    onOpenExaminationResult: () -> Unit = {},
    onEditExamination: () -> Unit = onOpenExaminationForm,
    canCreateService: Boolean = false,
    canViewService: Boolean = false,
    onOpenServiceForm: () -> Unit = {},
    onOpenServiceResult: () -> Unit = {},
) {
    Card(
        onClick = onOpenDetail,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (isOwnedByActor) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("queue_entry_card_${entry.stationId}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PosMawarBadge(
                    text = "#${entry.queueNumber} ${entry.stationLabel}",
                    tone = BadgeTone.PRIMARY,
                )
                Text(
                    text = entry.participantCode,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PosMawarBadge(
                    text = entry.queueStatusLabel,
                    tone = stationStatusBadgeTone(entry.queueStatus),
                )
            }

            Text(
                text = entry.participantName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            Text(
                text = "${entry.categoryLabel} • No. Kunjungan #${entry.visitQueueNumber} • Masuk ${formatVisitTimeShort(entry.queuedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            entry.activeLease?.let { lease ->
                ActiveLeaseBadgeRow(
                    lease = lease,
                    isOwnedByCurrentUser = isOwnedByActor,
                )
            }

            if (entry.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED && entry.finishedAt != null) {
                Text(
                    text = "Diselesaikan oleh ${entry.completedByName ?: entry.handledByName ?: "-"} pukul ${formatVisitTimeShort(entry.finishedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (entry.queueStatus == DatabaseConstants.StationQueueStatus.QUEUED &&
                isSessionOpen &&
                canClaim &&
                entry.activeLease == null
            ) {
                Button(
                    onClick = onClaimClick,
                    enabled = !isMutating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("queue_claim_button_${entry.visitId}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Klaim ke Meja Ini")
                }
            }

            if (entry.activeLease != null && isSessionOpen) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isOwnedByActor && canClaim) {
                        if (entry.queueStatus == DatabaseConstants.StationQueueStatus.CLAIMED) {
                            Button(
                                onClick = onStartClick,
                                enabled = !isMutating,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("queue_start_stage_button_${entry.visitId}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Mulai",
                                    textAlign = TextAlign.Center,
                                    softWrap = true,
                                    maxLines = 2,
                                )
                            }
                        } else {
                            Button(
                                onClick = onCompleteClick,
                                enabled = !isMutating,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("queue_complete_stage_button_${entry.visitId}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircleOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Selesai Tahap",
                                    textAlign = TextAlign.Center,
                                    softWrap = true,
                                    maxLines = 2,
                                )
                            }
                        }
                    }

                    val showRenew = isOwnedByActor && canClaim
                    val showRelease = (isOwnedByActor && canRelease) || canForceRelease
                    if (showRenew || showRelease) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (showRenew) {
                                OutlinedButton(
                                    onClick = onRenewClick,
                                    enabled = !isMutating,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("queue_renew_lease_button_${entry.visitId}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Timer,
                                        contentDescription = "Perpanjang waktu klaim",
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Perpanjang",
                                        textAlign = TextAlign.Center,
                                        softWrap = true,
                                        maxLines = 2,
                                    )
                                }
                            }
                            if (showRelease) {
                                OutlinedButton(
                                    onClick = onReleaseClick,
                                    enabled = !isMutating,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("queue_release_lease_button_${entry.visitId}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.LockOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (!isOwnedByActor && canForceRelease) "Lepas Paksa" else "Lepas",
                                        textAlign = TextAlign.Center,
                                        softWrap = true,
                                        maxLines = 2,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (entry.stationType == DatabaseConstants.VisitStage.MEASUREMENT &&
                isSessionOpen &&
                isOwnedByActor &&
                entry.activeLease != null &&
                canCreateMeasurement
            ) {
                Button(
                    onClick = onOpenMeasurementForm,
                    enabled = !isMutating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("queue_open_measurement_form_button_${entry.visitId}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MonitorWeight,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Isi Pengukuran Dasar")
                }
            }

            if (entry.stationType == DatabaseConstants.VisitStage.MEASUREMENT &&
                entry.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED &&
                canViewMeasurement
            ) {
                OutlinedButton(
                    onClick = onOpenMeasurementResult,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("queue_view_measurement_button_${entry.visitId}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Lihat Hasil Pengukuran")
                }
            }

            if (entry.stationType == DatabaseConstants.VisitStage.EXAMINATION) {
                val examCompleted = entry.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED
                val canFillExamNow = isSessionOpen && isOwnedByActor && entry.activeLease != null && canCreateExamination && !examCompleted
                if (canFillExamNow) {
                    Button(
                        onClick = onOpenExaminationForm,
                        enabled = !isMutating,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("queue_open_examination_form_button_${entry.visitId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MedicalServices,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Isi Pemeriksaan",
                            textAlign = TextAlign.Center,
                            softWrap = true,
                            maxLines = 2,
                        )
                    }
                }
                if (examCompleted && canViewExamination) {
                    OutlinedButton(
                        onClick = onOpenExaminationResult,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("queue_view_examination_button_${entry.visitId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Lihat Pemeriksaan",
                            textAlign = TextAlign.Center,
                            softWrap = true,
                            maxLines = 2,
                        )
                    }
                }
                if (examCompleted && canEditExamination) {
                    OutlinedButton(
                        onClick = onEditExamination,
                        enabled = !isMutating,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("queue_edit_examination_button_${entry.visitId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Edit Pemeriksaan",
                            textAlign = TextAlign.Center,
                            softWrap = true,
                            maxLines = 2,
                        )
                    }
                }
                val blockedReason = when {
                    canFillExamNow || examCompleted -> null
                    !isSessionOpen -> "Sesi Posyandu sedang tidak terbuka sehingga pemeriksaan tidak dapat diisi."
                    !canCreateExamination -> "Akun ini belum memiliki izin mengisi pemeriksaan (examinations.create)."
                    entry.activeLease == null || !isOwnedByActor -> "Klaim kunjungan ke meja Pemeriksaan untuk membuka formulir pemeriksaan."
                    else -> null
                }
                if (blockedReason != null) {
                    Text(
                        text = blockedReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("queue_examination_blocked_reason_${entry.visitId}"),
                    )
                }
            }

            if (entry.stationType == DatabaseConstants.VisitStage.SERVICE &&
                isSessionOpen &&
                isOwnedByActor &&
                entry.activeLease != null &&
                canCreateService
            ) {
                Button(
                    onClick = onOpenServiceForm,
                    enabled = !isMutating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("queue_open_service_form_button_${entry.visitId}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VolunteerActivism,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Isi Layanan Posyandu")
                }
            }

            if (entry.stationType == DatabaseConstants.VisitStage.SERVICE &&
                entry.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED &&
                canViewService
            ) {
                OutlinedButton(
                    onClick = onOpenServiceResult,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("queue_view_service_button_${entry.visitId}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Lihat Layanan Kunjungan")
                }
            }
        }
    }
}
