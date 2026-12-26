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
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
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
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.OperationalViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionClosingReviewScreen(
    viewModel: OperationalViewModel,
    sessionId: String,
    onOpenVisitCompletion: (String) -> Unit,
    onOpenVisitSummary: (String) -> Unit,
    onOpenFollowUpDetail: (String) -> Unit,
    onOpenReferralDetail: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showConfirmCloseDialog by remember { mutableStateOf(false) }
    var showCorrectClosedDialog by remember { mutableStateOf(false) }

    LaunchedEffect(sessionId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadSessionClosingReview(sessionId)
    }

    val review = uiState.closingReview?.takeIf { it.operationalSummary.sessionId == sessionId }

    uiState.conflictDialogMessage?.let { msg ->
        VisitConflictAlertDialog(
            message = msg,
            onDismiss = {
                viewModel.clearMessages()
                viewModel.loadSessionClosingReview(sessionId)
            },
        )
    }

    if (showConfirmCloseDialog && review != null) {
        val op = review.operationalSummary
        AlertDialog(
            onDismissRequest = { showConfirmCloseDialog = false },
            title = {
                Text(
                    text = "Konfirmasi Penutupan Sesi",
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Sesi '${op.sessionTitle}' akan ditutup permanen dan terkunci sebagai arsip historis.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "• Kunjungan selesai: ${op.completedVisits} / ${op.totalVisits}\n• Belum selesai: ${op.unfinishedVisits}\n• Tindak lanjut terbuka: ${op.openFollowUpsCount} & Rujukan belum selesai: ${op.unfinishedReferralsCount} (tetap tersimpan aman).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmCloseDialog = false
                        viewModel.closeSessionWithReview(sessionId)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("closing_review_confirm_close_button"),
                ) {
                    Text("Tutup Sesi Sekarang")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmCloseDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Batal")
                }
            },
        )
    }

    if (showCorrectClosedDialog && review != null) {
        CorrectClosedSessionDialog(
            initialClosingNote = review.operationalSummary.closingNote.orEmpty(),
            onConfirm = { reason, closingNote ->
                showCorrectClosedDialog = false
                viewModel.correctClosedSession(sessionId, reason, closingNote)
            },
            onDismiss = { showCorrectClosedDialog = false },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Tinjauan Penutupan Sesi",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("session_closing_review_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadSessionClosingReview(sessionId) },
                        modifier = Modifier.testTag("session_closing_review_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan tinjauan penutupan",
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
                    .testTag("closing_review_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isLoadingClosingReview || uiState.isSubmitting) {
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
                            description = "Silakan masuk untuk meninjau kesiapan penutupan sesi Posyandu.",
                            actionLabel = "Masuk Akun Kader",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewSessionOperationalSummary && !uiState.canCloseSessionWithReview) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Akses Tinjauan Penutupan Ditolak",
                            description = "Akun Anda memerlukan izin 'sessions.view_operational_summary' dan/atau 'sessions.close_review'.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (review == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Memuat Tinjauan Penutupan",
                            description = "Sedang mengumpulkan status kunjungan, tindak lanjut, dan rujukan sesi.",
                        )
                    }
                } else {
                    val op = review.operationalSummary
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("closing_review_header_card"),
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
                                        text = op.sessionCode,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = PosMawarThemeTokens.semantic.primaryText,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    PosMawarBadge(
                                        text = op.sessionStatusLabel,
                                        tone = sessionStatusBadgeTone(op.sessionStatus),
                                    )
                                }
                                Text(
                                    text = op.sessionTitle,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "${formatSessionDateDisplay(op.sessionDate)} • ${op.locationName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                ClosingDetailRow("Total Kunjungan", "${op.totalVisits} (${op.uniqueParticipantsCount} peserta unik)")
                                ClosingDetailRow("Selesai / Belum / Batal", "${op.completedVisits} / ${op.unfinishedVisits} / ${op.cancelledVisits}")
                                ClosingDetailRow("Tindak Lanjut Terbuka", "${op.openFollowUpsCount} dari ${op.followUpsCreatedCount}")
                                ClosingDetailRow("Rujukan Belum Selesai", "${op.unfinishedReferralsCount} dari ${op.referralsCount}")
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("closing_review_preservation_banner"),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = "Jaminan Perlindungan Riwayat",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = op.preservationGuaranteeNote,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = review.auditNotice,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    if (!op.isClosed) {
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("closing_review_action_card"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "Tutup Sesi Posyandu",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    OutlinedTextField(
                                        value = uiState.closingNoteInput,
                                        onValueChange = viewModel::updateClosingNote,
                                        label = { Text("Catatan penutupan resmi sesi (opsional)") },
                                        minLines = 2,
                                        maxLines = 4,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("closing_review_note_input"),
                                    )
                                    if (op.canCloseWithReview) {
                                        Button(
                                            onClick = { showConfirmCloseDialog = true },
                                            enabled = !uiState.isSubmitting,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("closing_review_submit_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.CheckCircleOutline,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Tutup Sesi dengan Tinjauan")
                                        }
                                    } else {
                                        Text(
                                            text = "Penutupan sesi hanya dapat dilakukan oleh peran yang memiliki izin 'sessions.close' atau 'sessions.close_review' saat sesi berstatus Berlangsung (OPEN).",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("closing_review_closed_card"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Lock,
                                            contentDescription = "Sesi Tertutup",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = "Sesi Tertutup & Terkunci Sebagai Arsip",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                    ClosingDetailRow("Ditutup Oleh", op.closedByName ?: "-")
                                    ClosingDetailRow("Waktu Penutupan", formatSessionTimestamp(op.closedAt))
                                    ClosingDetailRow("Catatan Penutupan", op.closingNote ?: "-")
                                    if (op.lastCorrectedAt != null) {
                                        ClosingDetailRow(
                                            "Koreksi Resmi (${op.correctionCount}x)",
                                            "${op.lastCorrectedByName ?: "-"} (${formatSessionTimestamp(op.lastCorrectedAt)})",
                                        )
                                        ClosingDetailRow("Alasan Koreksi", op.lastCorrectionReason ?: "-")
                                    }
                                    if (op.canCorrectClosedSession) {
                                        OutlinedButton(
                                            onClick = { showCorrectClosedDialog = true },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("closing_review_correct_closed_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.EditNote,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Koreksi Catatan Sesi Tertutup")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Kunjungan Belum Selesai (${review.unfinishedVisitItems.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    if (review.unfinishedVisitItems.isEmpty()) {
                        item {
                            SessionEmptyStateCard(
                                title = "Tidak Ada Kunjungan Belum Selesai",
                                description = "Semua kunjungan pada sesi ini telah selesai atau dibatalkan.",
                            )
                        }
                    } else {
                        items(review.unfinishedVisitItems, key = { it.visitId }) { item ->
                            AttentionVisitRowCard(
                                item = item,
                                onOpenVisitCompletion = onOpenVisitCompletion,
                                onOpenVisitSummary = onOpenVisitSummary,
                                canViewSummary = uiState.canViewVisitSummary,
                            )
                        }
                    }

                    if (review.openFollowUpsPreview.isNotEmpty()) {
                        item {
                            Text(
                                text = "Tindak Lanjut Terbuka (${review.openFollowUpsPreview.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        items(review.openFollowUpsPreview, key = { it.followUpId }) { fu ->
                            Card(
                                onClick = { if (uiState.canViewFollowUps) onOpenFollowUpDetail(fu.followUpId) },
                                enabled = uiState.canViewFollowUps,
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                                    ) {
                                        Text(
                                            text = "${fu.participantName} • ${fu.categoryName}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        PosMawarBadge(text = fu.statusLabel, tone = BadgeTone.PRIMARY)
                                    }
                                    Text(text = fu.reason, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }

                    if (review.unfinishedReferralsPreview.isNotEmpty()) {
                        item {
                            Text(
                                text = "Rujukan Belum Selesai (${review.unfinishedReferralsPreview.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        items(review.unfinishedReferralsPreview, key = { it.referralId }) { ref ->
                            Card(
                                onClick = { if (uiState.canViewReferrals) onOpenReferralDetail(ref.referralId) },
                                enabled = uiState.canViewReferrals,
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                                    ) {
                                        Text(
                                            text = "${ref.participantName} → ${ref.destinationFacility}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        PosMawarBadge(text = ref.statusLabel, tone = BadgeTone.DEMO)
                                    }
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
private fun CorrectClosedSessionDialog(
    initialClosingNote: String,
    onConfirm: (reason: String, closingNote: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var reason by remember { mutableStateOf("") }
    var closingNote by remember { mutableStateOf(initialClosingNote) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Koreksi Catatan Sesi Tertutup",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Koreksi catatan sesi tertutup mencatat snapshot before/after pada audit log tanpa membuka kembali sesi.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = closingNote,
                    onValueChange = { closingNote = it },
                    label = { Text("Catatan penutupan diperbarui") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("correct_closed_note_input"),
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = {
                        reason = it
                        errorMsg = null
                    },
                    label = { Text("Alasan koreksi wajib (minimal 5 karakter)") },
                    isError = errorMsg != null,
                    supportingText = errorMsg?.let { m -> { Text(m) } },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("correct_closed_reason_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (reason.trim().length < 5) {
                        errorMsg = "Alasan koreksi wajib minimal 5 karakter."
                    } else {
                        onConfirm(reason.trim(), closingNote.trim().takeIf { it.isNotEmpty() })
                    }
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("correct_closed_confirm_button"),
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
private fun ClosingDetailRow(label: String, value: String) {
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
