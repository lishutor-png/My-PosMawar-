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
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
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
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.OperationalViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionOperationalSummaryScreen(
    viewModel: OperationalViewModel,
    sessionId: String,
    onOpenVisitCompletion: (String) -> Unit,
    onOpenVisitSummary: (String) -> Unit,
    onOpenClosingReview: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(sessionId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadSessionOperationalSummary(sessionId)
    }

    val summary = uiState.sessionSummary?.takeIf { it.sessionId == sessionId }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Rekap Operasional Sesi",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("session_op_summary_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadSessionOperationalSummary(sessionId) },
                        modifier = Modifier.testTag("session_op_summary_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan rekap operasional",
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
                if (uiState.isLoadingSessionSummary) {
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
                            title = "Login Kader Diperlukan",
                            description = "Silakan masuk untuk membaca rekap operasional sesi Posyandu.",
                            actionLabel = "Masuk Akun Kader",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewSessionOperationalSummary) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Akses Rekap Sesi Dibatasi",
                            description = "Akun Anda tidak memiliki izin 'sessions.view_operational_summary'.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (summary == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Memuat Rekap Operasional",
                            description = "Sedang menghitung metrik operasional langsung dari transaksi Posyandu.",
                        )
                    }
                } else {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("session_op_summary_header_card"),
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
                                    Text(
                                        text = summary.sessionCode,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = PosMawarThemeTokens.semantic.primaryText,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    PosMawarBadge(
                                        text = summary.sessionStatusLabel,
                                        tone = sessionStatusBadgeTone(summary.sessionStatus),
                                    )
                                }
                                Text(
                                    text = summary.sessionTitle,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "${formatSessionDateDisplay(summary.sessionDate)} • ${summary.locationName} • ${summary.targetCategoryScopeLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "PJ: ${summary.personInChargeName ?: "-"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    item {
                        NonDiagnosticOperationalNoticeCard(notice = summary.nonDiagnosticNotice)
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OperationalMetricTile(
                                label = "Total Kunjungan",
                                value = "${summary.totalVisits}",
                                subtitle = "Peserta unik: ${summary.uniqueParticipantsCount}",
                                tone = BadgeTone.PRIMARY,
                                modifier = Modifier.weight(1f),
                                testTag = "op_metric_total_visits",
                            )
                            OperationalMetricTile(
                                label = "Selesai",
                                value = "${summary.completedVisits}",
                                subtitle = "Belum selesai: ${summary.unfinishedVisits} • Batal: ${summary.cancelledVisits}",
                                tone = BadgeTone.SUCCESS,
                                modifier = Modifier.weight(1f),
                                testTag = "op_metric_completed_visits",
                            )
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OperationalMetricTile(
                                label = "Pengukuran & Periksa",
                                value = "${summary.measurementsCount} / ${summary.examinationsCount}",
                                subtitle = "Pengukuran / Pemeriksaan aktif",
                                tone = BadgeTone.PRIMARY,
                                modifier = Modifier.weight(1f),
                                testTag = "op_metric_meas_exam",
                            )
                            OperationalMetricTile(
                                label = "Pelayanan",
                                value = "${summary.servicesProvidedCount}",
                                subtitle = "Ditunda/Tdk diberi: ${summary.servicesNotProvidedOrDeferredCount}",
                                tone = BadgeTone.DEMO,
                                modifier = Modifier.weight(1f),
                                testTag = "op_metric_services",
                            )
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OperationalMetricTile(
                                label = "Tindak Lanjut",
                                value = "${summary.followUpsCreatedCount}",
                                subtitle = "Masih terbuka: ${summary.openFollowUpsCount}",
                                tone = if (summary.openFollowUpsCount > 0) BadgeTone.DEMO else BadgeTone.NEUTRAL,
                                modifier = Modifier.weight(1f),
                                testTag = "op_metric_followups",
                            )
                            OperationalMetricTile(
                                label = "Rujukan",
                                value = "${summary.referralsCount}",
                                subtitle = "Belum selesai: ${summary.unfinishedReferralsCount}",
                                tone = if (summary.unfinishedReferralsCount > 0) BadgeTone.ERROR else BadgeTone.NEUTRAL,
                                modifier = Modifier.weight(1f),
                                testTag = "op_metric_referrals",
                            )
                        }
                    }

                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("op_category_breakdown_card"),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Sebaran Kunjungan per Kelompok Sasaran",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                summary.categoryBreakdown.forEach { cat ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("op_category_${cat.categoryGroup.lowercase()}"),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = cat.categoryLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        PosMawarBadge(
                                            text = "${cat.visitCount} kunjungan",
                                            tone = BadgeTone.PRIMARY,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (summary.canCloseWithReview || summary.isClosed || summary.canCorrectClosedSession) {
                        item {
                            Button(
                                onClick = { onOpenClosingReview(sessionId) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("op_summary_open_closing_review_button"),
                            ) {
                                Icon(
                                    imageVector = if (summary.isClosed) Icons.Outlined.Lock else Icons.Outlined.EventAvailable,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (summary.isClosed) {
                                        "Buka Tinjauan & Arsip Penutupan Sesi"
                                    } else {
                                        "Tinjau & Tutup Sesi Posyandu"
                                    },
                                )
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Kunjungan Memerlukan Perhatian (${summary.attentionVisits.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    if (summary.attentionVisits.isEmpty()) {
                        item {
                            SessionEmptyStateCard(
                                title = "Tidak Ada Kunjungan Memerlukan Perhatian",
                                description = "Seluruh kunjungan pada sesi ini sudah terselesaikan rapi.",
                            )
                        }
                    } else {
                        items(summary.attentionVisits, key = { it.visitId }) { item ->
                            AttentionVisitRowCard(
                                item = item,
                                onOpenVisitCompletion = onOpenVisitCompletion,
                                onOpenVisitSummary = onOpenVisitSummary,
                                canViewSummary = uiState.canViewVisitSummary,
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}
