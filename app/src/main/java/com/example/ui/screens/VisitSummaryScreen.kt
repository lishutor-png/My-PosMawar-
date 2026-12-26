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
import androidx.compose.material.icons.outlined.CheckCircleOutline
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import com.example.core.operations.VisitSummaryServiceItem
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.OperationalViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisitSummaryScreen(
    viewModel: OperationalViewModel,
    visitId: String,
    onOpenVisitCompletion: (String) -> Unit,
    onOpenFollowUpDetail: (String) -> Unit,
    onOpenReferralDetail: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(visitId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadVisitSummary(visitId)
    }

    val summary = uiState.visitSummary?.takeIf { it.visit.visitId == visitId }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Ringkasan Kunjungan",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("visit_summary_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadVisitSummary(visitId) },
                        modifier = Modifier.testTag("visit_summary_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan ringkasan",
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
                if (uiState.isLoadingVisitSummary) {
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
                            description = "Silakan masuk untuk membaca ringkasan kunjungan peserta.",
                            actionLabel = "Masuk Akun Kader",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewVisitSummary || !uiState.canViewVisits) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Akses Ringkasan Ditolak",
                            description = "Akun Anda memerlukan izin 'visits.view' dan 'visits.view_summary' untuk melihat ringkasan kunjungan.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (summary == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Memuat Ringkasan Kunjungan",
                            description = "Sedang memuat catatan lengkap kunjungan dari server Host.",
                        )
                    }
                } else {
                    val v = summary.visit
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("visit_summary_identity_card"),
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
                                Text(
                                    text = "${v.categoryLabel} • ${v.sessionCode} • ${v.sessionTitle} (${v.sessionDate})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                SummaryPairRow("Daftar Pukul", formatVisitDateTime(v.registeredAt))
                                SummaryPairRow("Status Penyelesaian", v.completionDecisionLabel ?: v.visitStatusLabel)
                                if (v.completedAt != null) {
                                    SummaryPairRow("Diselesaikan Pukul", formatVisitDateTime(v.completedAt))
                                    SummaryPairRow("Petugas Penyelesai", v.completedByName ?: "-")
                                }
                                if (!v.completionNote.isNullOrBlank()) {
                                    SummaryPairRow("Catatan Penyelesaian", v.completionNote)
                                }
                                if (summary.involvedOfficers.isNotEmpty()) {
                                    SummaryPairRow("Petugas Terlibat", summary.involvedOfficers.joinToString(", "))
                                }
                            }
                        }
                    }

                    item {
                        NonDiagnosticOperationalNoticeCard(notice = summary.nonDiagnosticNotice)
                    }

                    item {
                        OutlinedButtonPlaceholderRow(
                            onOpenCompletion = { onOpenVisitCompletion(visitId) },
                        )
                    }

                    item {
                        Text(
                            text = "Status Tahapan Kunjungan",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    items(v.stages, key = { it.stageCode }) { st ->
                        StageChecklistCard(
                            stage = st,
                            canRecordException = false,
                            isVisitTerminal = true,
                            onRecordExceptionClick = {},
                        )
                    }

                    item {
                        Text(
                            text = "Ringkasan Pengukuran Dasar",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    if (summary.measurementsHiddenByPermission) {
                        item {
                            PermissionScopedPlaceholderCard(
                                text = "Detail pengukuran dasar disembunyikan karena peran akun Anda tidak memiliki izin 'measurements.view'.",
                                testTag = "visit_summary_measurements_restricted",
                            )
                        }
                    } else if (summary.measurements.isEmpty()) {
                        item {
                            SummaryEmptyCard("Belum ada catatan pengukuran dasar pada kunjungan ini.")
                        }
                    } else {
                        items(summary.measurements, key = { it.measurementGroupId }) { m ->
                            SummaryRecordCard(
                                title = m.primarySummaryLine,
                                subtitle = "Diukur: ${formatVisitDateTime(m.measuredAt)} • Petugas: ${m.recordedByName ?: "-"}",
                                note = m.notes,
                                badge = m.recordStatusLabel,
                                testTag = "visit_summary_measurement_${m.measurementGroupId}",
                            )
                        }
                    }

                    item {
                        Text(
                            text = "Ringkasan Pemeriksaan Kesehatan",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    if (summary.examinationsHiddenByPermission) {
                        item {
                            PermissionScopedPlaceholderCard(
                                text = "Detail pemeriksaan kesehatan disembunyikan karena peran akun Anda tidak memiliki izin 'examinations.view'.",
                                testTag = "visit_summary_exams_restricted",
                            )
                        }
                    } else if (summary.examinations.isEmpty()) {
                        item {
                            SummaryEmptyCard("Belum ada catatan pemeriksaan kesehatan pada kunjungan ini.")
                        }
                    } else {
                        items(summary.examinations, key = { it.examinationId }) { e ->
                            val details = buildList {
                                add("Keluhan (${e.complaintStatusLabel}): ${e.complaintText ?: "-"}")
                                e.generalCondition?.let { add("Kondisi umum: $it") }
                                e.clinicalFinding?.let { add("Temuan pemeriksaan: $it") }
                                e.professionalAssessment?.let { add("Penilaian tenaga kesehatan: $it") }
                                if (summary.clinicalFindingsRestricted && e.clinicalFinding == null && e.professionalAssessment == null) {
                                    add("Catatan temuan/penilaian klinis hanya tampil untuk peran berizin khusus.")
                                }
                                if (e.dangerSignsCount > 0) add("Tanda bahaya tercatat: ${e.dangerSignsCount}")
                                e.followUpPlan?.let { add("Rencana tindak lanjut: $it") }
                                add("Rujukan (${e.referralStatusLabel}): ${e.referralDestination ?: "-"}")
                            }.joinToString("\n")
                            SummaryRecordCard(
                                title = "Pemeriksaan ${e.workflowStatusLabel}",
                                subtitle = "Diperiksa: ${formatVisitDateTime(e.examinedAt)} • Petugas: ${e.recordedByName ?: "-"}",
                                note = details,
                                badge = e.workflowStatusLabel,
                                testTag = "visit_summary_exam_${e.examinationId}",
                            )
                        }
                    }

                    item {
                        Text(
                            text = "Pelayanan Diberikan (${summary.servicesProvided.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    if (summary.servicesProvided.isEmpty()) {
                        item { SummaryEmptyCard("Tidak ada layanan yang berstatus Diberikan.") }
                    } else {
                        items(summary.servicesProvided, key = { it.serviceId }) { svc ->
                            SummaryServiceCard(svc = svc, badgeTone = BadgeTone.SUCCESS)
                        }
                    }

                    if (summary.servicesNotProvidedOrDeferred.isNotEmpty()) {
                        item {
                            Text(
                                text = "Pelayanan Ditunda / Tidak Diberikan (${summary.servicesNotProvidedOrDeferred.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        items(summary.servicesNotProvidedOrDeferred, key = { it.serviceId }) { svc ->
                            SummaryServiceCard(svc = svc, badgeTone = BadgeTone.DEMO)
                        }
                    }

                    item {
                        Text(
                            text = "Tindak Lanjut Terhubung (${summary.followUps.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    if (summary.followUps.isEmpty()) {
                        item { SummaryEmptyCard("Tidak ada tindak lanjut dari kunjungan ini.") }
                    } else {
                        items(summary.followUps, key = { it.followUpId }) { fu ->
                            Card(
                                onClick = { if (uiState.canViewFollowUps) onOpenFollowUpDetail(fu.followUpId) },
                                enabled = uiState.canViewFollowUps,
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("visit_summary_followup_${fu.followUpId}"),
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
                                            text = "${fu.categoryName} (${fu.activityTypeLabel})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        PosMawarBadge(text = fu.statusLabel, tone = BadgeTone.PRIMARY)
                                    }
                                    Text(
                                        text = "PJ: ${fu.assignedToName ?: "Belum ditentukan"} • Rencana: ${fu.plannedDate ?: "-"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(text = fu.reason, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Rujukan Terhubung (${summary.referrals.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    if (summary.referrals.isEmpty()) {
                        item { SummaryEmptyCard("Tidak ada rujukan dari kunjungan ini.") }
                    } else {
                        items(summary.referrals, key = { it.referralId }) { ref ->
                            Card(
                                onClick = { if (uiState.canViewReferrals) onOpenReferralDetail(ref.referralId) },
                                enabled = uiState.canViewReferrals,
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("visit_summary_referral_${ref.referralId}"),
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
                                            text = ref.destinationFacility,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        PosMawarBadge(text = ref.statusLabel, tone = BadgeTone.DEMO)
                                    }
                                    Text(
                                        text = "Tanggal: ${ref.referralDate} • Otorisasi: ${ref.approvedByName ?: "-"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(text = ref.referralReason, style = MaterialTheme.typography.bodySmall)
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
private fun OutlinedButtonPlaceholderRow(
    onOpenCompletion: () -> Unit,
) {
    Button(
        onClick = onOpenCompletion,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("visit_summary_open_completion_button"),
    ) {
        Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("Buka Status Checklist & Penyelesaian")
    }
}

@Composable
private fun SummaryServiceCard(
    svc: VisitSummaryServiceItem,
    badgeTone: BadgeTone,
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("visit_summary_service_${svc.serviceId}"),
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
                    text = svc.serviceName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                PosMawarBadge(text = svc.serviceStatusLabel, tone = badgeTone)
            }
            Text(
                text = "${svc.recordingKindLabel} • Petugas: ${svc.providedByName ?: "-"} (${formatVisitTimeShort(svc.providedAt)})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!svc.productSummary.isNullOrBlank()) {
                Text(text = "Produk/Bantuan: ${svc.productSummary}", style = MaterialTheme.typography.bodySmall)
            }
            if (!svc.reasonOrNote.isNullOrBlank()) {
                Text(text = "Catatan/Alasan: ${svc.reasonOrNote}", style = MaterialTheme.typography.bodySmall)
            }
            if (!svc.followUpStatusLabel.isNullOrBlank()) {
                Text(
                    text = "Tindak Lanjut Layanan: ${svc.followUpStatusLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = PosMawarThemeTokens.semantic.primaryText,
                )
            }
        }
    }
}

@Composable
private fun SummaryRecordCard(
    title: String,
    subtitle: String,
    note: String?,
    badge: String,
    testTag: String,
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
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
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                PosMawarBadge(text = badge, tone = BadgeTone.NEUTRAL)
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!note.isNullOrBlank()) {
                Text(text = note, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun PermissionScopedPlaceholderCard(
    text: String,
    testTag: String,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = "Terbatas hak akses",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SummaryEmptyCard(text: String) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@Composable
private fun SummaryPairRow(label: String, value: String) {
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
