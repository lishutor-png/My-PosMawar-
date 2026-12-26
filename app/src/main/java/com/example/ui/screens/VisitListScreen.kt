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
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.visit.VisitSummary
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.VisitQueueViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisitListScreen(
    viewModel: VisitQueueViewModel,
    sessionId: String,
    onOpenRegistration: (String) -> Unit,
    onOpenQueues: (String) -> Unit,
    onOpenVisitDetail: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    canViewOperationalSummary: Boolean = false,
    onOpenOperationalSummary: (String) -> Unit = {},
) {
    val uiState = viewModel.uiState.collectAsStateWithLifecycle().value

    LaunchedEffect(sessionId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadSessionContext(sessionId)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Daftar Kunjungan Sesi",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("visit_list_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.refreshSessionData() },
                        modifier = Modifier.testTag("visit_list_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan daftar kunjungan",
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
                if (uiState.isLoading) {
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
                            description = "Silakan masuk untuk melihat daftar kunjungan pada sesi Posyandu ini.",
                            actionLabel = "Masuk Akun Kader",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewVisits) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Melihat Kunjungan Ditolak",
                            description = "Akun Anda tidak memiliki izin visits.view untuk mengakses daftar kunjungan sesi.",
                            actionLabel = null,
                            onActionClick = null,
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
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = uiState.selectedSessionCode.ifBlank { sessionId },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = PosMawarThemeTokens.semantic.primaryText,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    PosMawarBadge(
                                        text = DatabaseConstants.SessionStatus.displayLabel(uiState.selectedSessionStatus),
                                        tone = sessionStatusBadgeTone(uiState.selectedSessionStatus),
                                    )
                                }
                                Text(
                                    text = uiState.selectedSessionTitle.ifBlank { "Sesi Posyandu" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Total kunjungan tercatat: ${uiState.visits.size}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (uiState.canRegisterVisit && uiState.isSessionOpen) {
                                        Button(
                                            onClick = { onOpenRegistration(sessionId) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("visit_list_register_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.PersonAdd,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Daftarkan")
                                        }
                                    }
                                    if (uiState.canViewQueues) {
                                        OutlinedButton(
                                            onClick = { onOpenQueues(sessionId) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("visit_list_open_queues_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.ConfirmationNumber,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Antrean Meja")
                                        }
                                    }
                                }
                                if (canViewOperationalSummary) {
                                    OutlinedButton(
                                        onClick = { onOpenOperationalSummary(sessionId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("visit_list_open_operational_summary_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Assessment,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Rekap Operasional Sesi")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.visitSearchQuery,
                            onValueChange = viewModel::updateVisitSearchQuery,
                            label = { Text("Cari nama, kode peserta, atau #antrean") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("visit_list_search_input"),
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val statuses = listOf<Pair<String?, String>>(
                                null to "Semua Status",
                                DatabaseConstants.VisitStatus.REGISTERED to "Terdaftar",
                                DatabaseConstants.VisitStatus.IN_PROGRESS to "Dilayani",
                                DatabaseConstants.VisitStatus.COMPLETED to "Selesai",
                                DatabaseConstants.VisitStatus.CANCELLED to "Batal",
                            )
                            statuses.forEach { (code, label) ->
                                FilterChip(
                                    selected = uiState.visitStatusFilter == code,
                                    onClick = { viewModel.updateVisitStatusFilter(code) },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("visit_filter_status_${code ?: "all"}"),
                                )
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val stages = listOf<Pair<String?, String>>(
                                null to "Semua Tahap",
                                DatabaseConstants.VisitStage.REGISTRATION to "Pendaftaran",
                                DatabaseConstants.VisitStage.MEASUREMENT to "Pengukuran",
                                DatabaseConstants.VisitStage.EXAMINATION to "Pemeriksaan",
                                DatabaseConstants.VisitStage.SERVICE to "Pelayanan",
                                DatabaseConstants.VisitStage.COMPLETED to "Selesai",
                            )
                            stages.forEach { (code, label) ->
                                FilterChip(
                                    selected = uiState.visitStageFilter == code,
                                    onClick = { viewModel.updateVisitStageFilter(code) },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("visit_filter_stage_${code ?: "all"}"),
                                )
                            }
                        }
                    }

                    val filtered = uiState.filteredVisits
                    if (filtered.isEmpty()) {
                        item {
                            SessionEmptyStateCard(
                                title = "Belum Ada Kunjungan",
                                description = "Belum ada peserta yang terdaftar atau cocok dengan filter pencarian pada sesi ini.",
                            )
                        }
                    } else {
                        items(filtered, key = { it.visitId }) { visit ->
                            VisitListItemCard(
                                visit = visit,
                                isOwnedByCurrentUser = uiState.isLeaseOwnedByActor(visit.activeLease),
                                onClick = { onOpenVisitDetail(visit.visitId) },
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
private fun VisitListItemCard(
    visit: VisitSummary,
    isOwnedByCurrentUser: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("visit_card_${visit.visitId}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PosMawarBadge(text = "Antrean #${visit.queueNumber}", tone = BadgeTone.PRIMARY)
                    Text(
                        text = visit.participantCode,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PosMawarBadge(
                    text = visit.visitStatusLabel,
                    tone = visitStatusBadgeTone(visit.visitStatus),
                )
            }

            Text(
                text = visit.participantName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${visit.categoryLabel} • ${visit.currentStageLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Daftar ${formatVisitTimeShort(visit.registeredAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            visit.activeLease?.let { lease ->
                ActiveLeaseBadgeRow(
                    lease = lease,
                    isOwnedByCurrentUser = isOwnedByCurrentUser,
                )
            }
        }
    }
}
