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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AssignmentInd
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.auth.PosMawarPermission
import com.example.core.model.DeviceMode
import com.example.core.session.SessionDetailSummary
import com.example.core.session.SessionPeriodFilter
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.DemoNoticeBanner
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SectionHeaderRow
import com.example.ui.viewmodel.PosyanduSessionViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionListScreen(
    viewModel: PosyanduSessionViewModel,
    onCreateSession: () -> Unit,
    onOpenSessionDetail: (String) -> Unit,
    onOpenSessionHistory: () -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val canCreate = uiState.hasPermission(PosMawarPermission.SESSIONS_CREATE)
    val canViewHistory = uiState.canViewHistory

    LaunchedEffect(Unit) {
        viewModel.reloadAll()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Sesi Posyandu",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("session_list_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    if (canViewHistory) {
                        IconButton(
                            onClick = onOpenSessionHistory,
                            modifier = Modifier.testTag("session_list_history_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription = "Riwayat Sesi Posyandu",
                            )
                        }
                    }
                    IconButton(
                        onClick = { viewModel.reloadAll() },
                        modifier = Modifier.testTag("session_list_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Muat ulang sesi",
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        floatingActionButton = {
            if (uiState.activeUserSession != null && uiState.canViewSessions && canCreate) {
                ExtendedFloatingActionButton(
                    onClick = {
                        viewModel.clearMessages()
                        onCreateSession()
                    },
                    icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                    text = { Text("Buat Sesi") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("session_list_add_fab"),
                )
            }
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
                item {
                    SectionHeaderRow(
                        title = "Kegiatan Posyandu Mawar Indah",
                        subtitle = if (uiState.currentDeviceMode == DeviceMode.CLIENT) {
                            "Mode Client HTTPS • Sinkron langsung dengan Host"
                        } else {
                            "Tahap 7A • Otoritatif Host & Riwayat Sesi"
                        },
                        badgeText = uiState.currentDeviceMode.shortBadge,
                        badgeTone = if (uiState.currentDeviceMode == DeviceMode.CLIENT) {
                            BadgeTone.ROSE
                        } else {
                            BadgeTone.PRIMARY
                        },
                    )
                }

                if (uiState.isLoading) {
                    item {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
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

                val session = uiState.activeUserSession
                if (session == null) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Masuk Akun Kader Terlebih Dahulu",
                            description = "Untuk melihat atau mengelola jadwal kegiatan Posyandu, Anda wajib masuk menggunakan akun kader aktif.",
                            actionLabel = "Masuk Akun Kader",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewSessions) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Akses Melihat Sesi Dibatasi",
                            description = "Akun '${session.fullName}' (${session.roleDisplayName}) tidak memiliki izin 'sessions.view'. Hubungi Ketua Posyandu bila memerlukan akses.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else {
                    item {
                        ActiveOpenSessionHighlightCard(
                            activeSession = uiState.activeOpenSession,
                            onOpenDetail = onOpenSessionDetail,
                        )
                    }

                    item {
                        SessionFilterSection(
                            searchQuery = uiState.searchQuery,
                            statusFilter = uiState.statusFilter,
                            periodFilter = uiState.periodFilter,
                            assignedToMeOnly = uiState.assignedToMeOnly,
                            onSearchChange = viewModel::updateSearchQuery,
                            onStatusChange = viewModel::updateStatusFilter,
                            onPeriodChange = viewModel::updatePeriodFilter,
                            onToggleAssignedOnly = viewModel::toggleAssignedToMeOnly,
                        )
                    }

                    if (!canCreate) {
                        item {
                            DemoNoticeBanner(
                                title = "Mode Baca / Pelaksana Tugas Sesi",
                                message = "Akun Anda memiliki hak baca sesi & tugas kader tanpa hak mengubah siklus sesi (buat/buka/tutup/batalkan).",
                            )
                        }
                    }

                    val items = uiState.filteredSessions
                    if (items.isEmpty()) {
                        item {
                            SessionEmptyStateCard(
                                title = "Belum Ada Sesi Sesuai Filter",
                                description = if (canCreate) {
                                    "Tekan tombol '+ Buat Sesi' di kanan bawah untuk menjadwalkan kegiatan Posyandu baru."
                                } else {
                                    "Tidak ada sesi Posyandu yang cocok dengan kata kunci atau filter periode saat ini."
                                },
                            )
                        }
                    } else {
                        items(items, key = { it.session.sessionId }) { item ->
                            SessionSummaryListCard(
                                summary = item,
                                onClick = { onOpenSessionDetail(item.session.sessionId) },
                                testTag = "session_card_${item.session.sessionId}",
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(72.dp))
                }
            }
        }
    }
}

@Composable
private fun ActiveOpenSessionHighlightCard(
    activeSession: SessionDetailSummary?,
    onOpenDetail: (String) -> Unit,
) {
    if (activeSession != null) {
        val s = activeSession.session
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f),
            ),
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("active_open_session_card"),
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.EventAvailable,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Sesi Sedang Berlangsung",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = PosMawarThemeTokens.semantic.primaryText,
                        )
                    }
                    PosMawarBadge(text = "OPEN", tone = BadgeTone.SUCCESS)
                }

                Text(
                    text = s.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${s.sessionCode} • ${formatSessionDateDisplay(s.sessionDate)} (${formatTimeWindow(s.plannedStartTime, s.plannedEndTime)})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Sasaran: ${activeSession.targetCategoryScopeLabel} • PJ: ${activeSession.personInChargeName ?: "Belum ditetapkan"} • ${activeSession.assignedCadres.size} kader",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Button(
                    onClick = { onOpenDetail(s.sessionId) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("active_open_session_detail_button"),
                ) {
                    Text("Lihat Detail Sesi Aktif")
                }
            }
        }
    } else {
        DemoNoticeBanner(
            title = "Belum Ada Sesi Terbuka (OPEN)",
            message = "Maksimal hanya 1 sesi yang dapat dibuka pada satu waktu. Buka sesi berstatus Draf saat kegiatan Posyandu dimulai.",
        )
    }
}

@Composable
private fun SessionFilterSection(
    searchQuery: String,
    statusFilter: String?,
    periodFilter: SessionPeriodFilter,
    assignedToMeOnly: Boolean,
    onSearchChange: (String) -> Unit,
    onStatusChange: (String?) -> Unit,
    onPeriodChange: (SessionPeriodFilter) -> Unit,
    onToggleAssignedOnly: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            label = { Text("Cari judul, kode sesi, tanggal, atau lokasi") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Outlined.Clear, contentDescription = "Bersihkan pencarian")
                    }
                }
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("session_search_input"),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = assignedToMeOnly,
                onClick = onToggleAssignedOnly,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.AssignmentInd,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = { Text("Tugas Saya") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ),
                modifier = Modifier.testTag("session_filter_assigned_chip"),
            )

            SessionPeriodFilter.entries.forEach { period ->
                FilterChip(
                    selected = periodFilter == period,
                    onClick = { onPeriodChange(period) },
                    label = { Text(period.label) },
                    modifier = Modifier.testTag("session_period_chip_${period.name.lowercase()}"),
                )
            }
        }

        val statusOptions: List<Pair<String?, String>> = listOf(
            null to "Semua Status",
            DatabaseConstants.SessionStatus.OPEN to "Berlangsung",
            DatabaseConstants.SessionStatus.DRAFT to "Belum Dimulai",
            DatabaseConstants.SessionStatus.CLOSED to "Selesai",
            DatabaseConstants.SessionStatus.CANCELLED to "Dibatalkan",
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            statusOptions.forEach { (code, label) ->
                FilterChip(
                    selected = statusFilter == code,
                    onClick = { onStatusChange(code) },
                    label = { Text(label) },
                    modifier = Modifier.testTag(
                        "session_status_chip_${(code ?: "all").lowercase()}",
                    ),
                )
            }
        }
    }
}
