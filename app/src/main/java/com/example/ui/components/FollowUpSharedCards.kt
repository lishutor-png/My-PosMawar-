package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.followup.FollowUpHistoryEntry
import com.example.core.followup.FollowUpOverviewItem
import com.example.core.followup.FollowUpRecordSummary
import com.example.core.followup.FollowUpWarningFlags
import com.example.core.followup.ReferralRecordSummary
import com.example.data.local.common.DatabaseConstants
import com.example.ui.screens.formatVisitDateTime

fun followUpStatusBadgeTone(status: String): BadgeTone {
    return when (status.trim().uppercase()) {
        DatabaseConstants.FollowUpStatus.COMPLETED -> BadgeTone.SUCCESS
        DatabaseConstants.FollowUpStatus.IN_PROGRESS,
        DatabaseConstants.FollowUpStatus.SCHEDULED,
        -> BadgeTone.PRIMARY
        DatabaseConstants.FollowUpStatus.UNREACHABLE -> BadgeTone.DEMO
        DatabaseConstants.FollowUpStatus.DECLINED,
        DatabaseConstants.FollowUpStatus.CANCELLED,
        -> BadgeTone.NEUTRAL
        else -> BadgeTone.ROSE
    }
}

fun followUpPriorityBadgeTone(priority: String): BadgeTone {
    return when (priority.trim().uppercase()) {
        DatabaseConstants.FollowUpPriority.SEGERA -> BadgeTone.ERROR
        DatabaseConstants.FollowUpPriority.PRIORITAS -> BadgeTone.DEMO
        else -> BadgeTone.NEUTRAL
    }
}

fun referralStatusBadgeTone(status: String): BadgeTone {
    return when (status.trim().uppercase()) {
        DatabaseConstants.FollowUpReferralStatus.COMPLETED -> BadgeTone.SUCCESS
        DatabaseConstants.FollowUpReferralStatus.ISSUED,
        DatabaseConstants.FollowUpReferralStatus.IN_PROGRESS,
        -> BadgeTone.PRIMARY
        DatabaseConstants.FollowUpReferralStatus.NOT_ATTENDED -> BadgeTone.DEMO
        DatabaseConstants.FollowUpReferralStatus.CANCELLED -> BadgeTone.NEUTRAL
        else -> BadgeTone.ROSE
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FollowUpAdminWarningsCard(
    warnings: FollowUpWarningFlags,
    modifier: Modifier = Modifier,
) {
    if (!warnings.hasAnyWarning && warnings.administrativeNotices.isEmpty()) return
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("followup_admin_warnings_card"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.NotificationsActive,
                    contentDescription = "Peringatan administratif",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Peringatan Administratif (Non-Klinis)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (warnings.isOverdue) PosMawarBadge("Lewat Tanggal", BadgeTone.ERROR)
                if (warnings.isUrgentPriority) PosMawarBadge("Prioritas Segera", BadgeTone.ERROR)
                if (warnings.isUnassigned) PosMawarBadge("Belum Ditugaskan", BadgeTone.DEMO)
                if (warnings.isUnfinished) PosMawarBadge("Belum Selesai", BadgeTone.NEUTRAL)
            }
            warnings.administrativeNotices.forEach { line ->
                Text(
                    text = "• $line",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FollowUpSummaryCard(
    record: FollowUpRecordSummary,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (record.warnings.isOverdue || record.warnings.isUrgentPriority) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AssignmentTurnedIn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "${record.participantName} (${record.participantCode})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                PosMawarBadge(
                    text = record.statusLabel,
                    tone = followUpStatusBadgeTone(record.status),
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PosMawarBadge(record.priorityLabel, followUpPriorityBadgeTone(record.priority))
                PosMawarBadge(record.categoryName, BadgeTone.PRIMARY)
                if (record.warnings.isOverdue) PosMawarBadge("Terlambat", BadgeTone.ERROR)
                if (record.warnings.isUnassigned) PosMawarBadge("Tanpa PJ", BadgeTone.DEMO)
            }
            Text(
                text = record.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            ExamPairRow("Sumber", record.sourceTypeLabel)
            ExamPairRow("Jenis & Rencana", "${record.activityTypeLabel} • ${record.plannedDate ?: "Belum dijadwalkan"}")
            ExamPairRow("Penanggung Jawab", record.assignedToName ?: "Belum ditetapkan")
            if (record.linkedReferralsCount > 0) {
                ExamPairRow("Rujukan Terhubung", "${record.linkedReferralsCount} rujukan")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FollowUpOverviewItemCard(
    item: FollowUpOverviewItem,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = modifier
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
                    text = "${item.participantName} (${item.participantCode})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                PosMawarBadge(item.statusLabel, followUpStatusBadgeTone(item.status))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PosMawarBadge(item.priorityLabel, followUpPriorityBadgeTone(item.priority))
                PosMawarBadge(item.categoryName, BadgeTone.PRIMARY)
                if (item.warnings.isOverdue) PosMawarBadge("Lewat Tanggal", BadgeTone.ERROR)
                if (item.warnings.isUnassigned) PosMawarBadge("Tanpa PJ", BadgeTone.DEMO)
            }
            Text(
                text = "${item.activityTypeLabel} • Rencana: ${item.plannedDate ?: "-"} • PJ: ${item.assignedToName ?: "Belum ditetapkan"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ReferralSummaryCard(
    record: ReferralRecordSummary,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocalHospital,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "${record.participantName} -> ${record.destinationFacility}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                PosMawarBadge(record.statusLabel, referralStatusBadgeTone(record.status))
            }
            ExamPairRow("Tanggal Rujukan", record.referralDate)
            ExamPairRow("Alasan", record.referralReason)
            ExamPairRow("Pengusul", record.recommendingOfficerName ?: "-")
            if (!record.approvedByName.isNullOrBlank()) {
                ExamPairRow("Disahkan Oleh", record.approvedByName)
            }
        }
    }
}

@Composable
fun FollowUpHistoryCard(
    history: List<FollowUpHistoryEntry>,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("followup_history_timeline_card"),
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
                    imageVector = Icons.Outlined.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Riwayat Perubahan Tindak Lanjut",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (history.isEmpty()) {
                Text(
                    text = "Belum ada riwayat perubahan atau hak akses lihat riwayat (followups.view_history) tidak tersedia.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                history.forEachIndexed { index, entry ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = entry.summary,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            PosMawarBadge(entry.actionType, BadgeTone.NEUTRAL)
                        }
                        if (!entry.detailNote.isNullOrBlank()) {
                            Text(
                                text = "Catatan: ${entry.detailNote}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "${entry.actorName ?: "-"} • ${formatVisitDateTime(entry.occurredAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
