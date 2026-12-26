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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.example.ui.components.BadgeTone
import com.example.ui.components.ExamPairRow
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.ServiceMetricSummaryTile
import com.example.ui.components.ServiceRecordOverviewCard
import com.example.ui.viewmodel.ServiceViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceSummaryScreen(
    viewModel: ServiceViewModel,
    sessionId: String,
    onOpenServiceDetail: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(sessionId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadSessionSummary(sessionId)
    }

    val summary = uiState.sessionSummary?.takeIf { it.sessionId == sessionId }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Ringkasan Pelayanan Sesi",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("service_summary_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadSessionSummary(sessionId) },
                        modifier = Modifier.testTag("service_summary_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan ringkasan layanan sesi",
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
                    .testTag("service_summary_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isLoadingSummary) {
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

                if (uiState.activeUserSession == null) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Masuk Akun Diperlukan",
                            description = "Silakan masuk untuk melihat ringkasan Meja Pelayanan sesi ini.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewServiceHistory && !uiState.canViewService) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = "Akun Anda tidak memiliki izin services.view_history.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (summary == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Ringkasan Sesi Tidak Tersedia",
                            description = "Sedang memuat ringkasan Meja Pelayanan dari Host.",
                        )
                    }
                } else {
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
                                PosMawarBadge(
                                    text = "${summary.sessionCode} • ${summary.sessionDate}",
                                    tone = BadgeTone.PRIMARY,
                                )
                                Text(
                                    text = summary.sessionTitle,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ServiceMetricSummaryTile(
                                        label = "Total Layanan",
                                        value = summary.totalServiceRecords.toString(),
                                        modifier = Modifier.weight(1f),
                                    )
                                    ServiceMetricSummaryTile(
                                        label = "Peserta Dilayani",
                                        value = summary.uniqueParticipantsServed.toString(),
                                        modifier = Modifier.weight(1f),
                                    )
                                    ServiceMetricSummaryTile(
                                        label = "Kunjungan Selesai",
                                        value = summary.completedVisitsCount.toString(),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ServiceMetricSummaryTile(
                                        label = "Edukasi",
                                        value = summary.educationCounselingCount.toString(),
                                        modifier = Modifier.weight(1f),
                                    )
                                    ServiceMetricSummaryTile(
                                        label = "Bantuan/Produk",
                                        value = summary.productAidCount.toString(),
                                        modifier = Modifier.weight(1f),
                                    )
                                    ServiceMetricSummaryTile(
                                        label = "Tindak Lanjut",
                                        value = summary.followUpCount.toString(),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    item {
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
                                    text = "Rincian per Kelompok Sasaran & Status",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                summary.byCategory.forEach { cat ->
                                    ExamPairRow(cat.categoryLabel, "${cat.total} layanan")
                                }
                                if (summary.byCategory.isNotEmpty() && summary.byStatus.isNotEmpty()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                                }
                                summary.byStatus.forEach { st ->
                                    ExamPairRow(st.statusLabel, "${st.total} layanan")
                                }
                                ExamPairRow("Tidak Diberikan", "${summary.notProvidedCount} layanan")
                                ExamPairRow("Ditunda", "${summary.deferredCount} layanan")
                            }
                        }
                    }

                    if (summary.records.isEmpty()) {
                        item {
                            SessionEmptyStateCard(
                                title = "Belum Ada Pelayanan Tercatat",
                                description = "Belum ada catatan Meja Pelayanan pada sesi kegiatan ini.",
                            )
                        }
                    } else {
                        item {
                            Text(
                                text = "Daftar Pelayanan Tercatat (${summary.records.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        items(summary.records, key = { it.serviceId }) { rec ->
                            ServiceRecordOverviewCard(
                                record = rec,
                                onClick = { onOpenServiceDetail(rec.serviceId) },
                                testTag = "service_summary_record_${rec.serviceId}",
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}
