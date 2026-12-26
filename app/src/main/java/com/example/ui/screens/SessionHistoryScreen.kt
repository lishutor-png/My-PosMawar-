package com.example.ui.screens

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
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.session.SessionPeriodFilter
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.SectionHeaderRow
import com.example.ui.viewmodel.PosyanduSessionViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionHistoryScreen(
    viewModel: PosyanduSessionViewModel,
    onOpenSessionDetail: (String) -> Unit,
    onOpenOperationalSummary: (String) -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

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
                        text = "Riwayat Sesi Posyandu",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("session_history_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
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
                item {
                    SectionHeaderRow(
                        title = "Arsip Kegiatan Selesai & Dibatalkan",
                        subtitle = "Bersifat baca-saja untuk dokumentasi & audit Posyandu",
                        badgeText = "${uiState.filteredHistorySessions.size} ARSIP",
                        badgeTone = BadgeTone.NEUTRAL,
                    )
                }

                if (uiState.isLoading) {
                    item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
                }

                if (!uiState.canViewHistory) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Akses Riwayat Dibatasi",
                            description = "Akun Anda tidak memiliki izin 'sessions.view_history' untuk membuka arsip riwayat sesi Posyandu.",
                            actionLabel = "Kembali",
                            onActionClick = onBack,
                        )
                    }
                } else {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = uiState.historySearchQuery,
                                onValueChange = viewModel::updateHistorySearchQuery,
                                label = { Text("Cari riwayat sesi (judul, kode, tanggal)") },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (uiState.historySearchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.updateHistorySearchQuery("") }) {
                                            Icon(Icons.Outlined.Clear, contentDescription = "Bersihkan pencarian")
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("history_search_input"),
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    null to "Semua Arsip",
                                    DatabaseConstants.SessionStatus.CLOSED to "Selesai (Ditutup)",
                                    DatabaseConstants.SessionStatus.CANCELLED to "Dibatalkan",
                                ).forEach { (statusCode, label) ->
                                    FilterChip(
                                        selected = uiState.historyStatusFilter == statusCode,
                                        onClick = { viewModel.updateHistoryStatusFilter(statusCode) },
                                        label = { Text(label) },
                                        modifier = Modifier.testTag(
                                            "history_status_chip_${(statusCode ?: "all").lowercase()}",
                                        ),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SessionPeriodFilter.entries.forEach { period ->
                                    FilterChip(
                                        selected = uiState.historyPeriodFilter == period,
                                        onClick = { viewModel.updateHistoryPeriodFilter(period) },
                                        label = { Text(period.label) },
                                        modifier = Modifier.testTag("history_period_chip_${period.name.lowercase()}"),
                                    )
                                }
                            }
                        }
                    }

                    val historyList = uiState.filteredHistorySessions
                    if (historyList.isEmpty()) {
                        item {
                            SessionEmptyStateCard(
                                title = "Belum Ada Riwayat Sesi",
                                description = "Sesi yang telah ditutup (CLOSED) atau dibatalkan (CANCELLED) akan tampil di sini.",
                            )
                        }
                    } else {
                        val canViewOpSummary = uiState.hasPermission(
                            com.example.core.auth.PosMawarPermission.SESSIONS_VIEW_OPERATIONAL_SUMMARY,
                        )
                        items(historyList, key = { it.session.sessionId }) { item ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                SessionSummaryListCard(
                                    summary = item,
                                    onClick = { onOpenSessionDetail(item.session.sessionId) },
                                    testTag = "history_session_card_${item.session.sessionId}",
                                )
                                if (canViewOpSummary && item.canonicalStatus == DatabaseConstants.SessionStatus.CLOSED) {
                                    OutlinedButton(
                                        onClick = { onOpenOperationalSummary(item.session.sessionId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("history_op_summary_button_${item.session.sessionId}"),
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
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}
