package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.operations.SessionAttentionVisitItem
import com.example.core.operations.StageChecklistItem
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import java.util.Locale

@Composable
fun stageDispositionMeta(disposition: String): Pair<ImageVector, BadgeTone> =
    when (disposition.trim().uppercase(Locale.ROOT)) {
        DatabaseConstants.VisitStageDisposition.COMPLETED ->
            Icons.Outlined.CheckCircle to BadgeTone.SUCCESS
        DatabaseConstants.VisitStageDisposition.IN_PROGRESS ->
            Icons.Outlined.HourglassBottom to BadgeTone.DEMO
        DatabaseConstants.VisitStageDisposition.SKIPPED_WITH_REASON ->
            Icons.Outlined.SkipNext to BadgeTone.DEMO
        DatabaseConstants.VisitStageDisposition.NOT_REQUIRED ->
            Icons.Outlined.DoNotDisturbOn to BadgeTone.NEUTRAL
        DatabaseConstants.VisitStageDisposition.NEEDS_CORRECTION ->
            Icons.Outlined.EditNote to BadgeTone.ERROR
        DatabaseConstants.VisitStageDisposition.CANCELLED ->
            Icons.Outlined.ErrorOutline to BadgeTone.ERROR
        else ->
            Icons.Outlined.HourglassBottom to BadgeTone.PRIMARY
    }

@Composable
fun DualCodedStageStatusChip(
    disposition: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val (icon, tone) = stageDispositionMeta(disposition)
    val contentTint = when (tone) {
        BadgeTone.SUCCESS -> MaterialTheme.colorScheme.primary
        BadgeTone.ERROR -> MaterialTheme.colorScheme.error
        BadgeTone.DEMO -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentTint,
            modifier = Modifier.size(16.dp),
        )
        PosMawarBadge(text = label, tone = tone)
    }
}

@Composable
fun NonDiagnosticOperationalNoticeCard(
    notice: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("operational_non_diagnostic_notice"),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = "Informasi Non-Diagnostik",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = notice,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
fun OperationalMetricTile(
    label: String,
    value: String,
    tone: BadgeTone = BadgeTone.PRIMARY,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = when (tone) {
            BadgeTone.SUCCESS -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            BadgeTone.ERROR -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
            BadgeTone.DEMO -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
            else -> MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = if (testTag != null) modifier.testTag(testTag) else modifier,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun AttentionVisitRowCard(
    item: SessionAttentionVisitItem,
    onOpenVisitCompletion: (String) -> Unit,
    onOpenVisitSummary: (String) -> Unit,
    canViewSummary: Boolean,
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("attention_visit_card_${item.visitId}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "#${item.queueNumber} • ${item.participantName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                PosMawarBadge(
                    text = item.visitStatusLabel,
                    tone = visitStatusBadgeTone(item.visitStatus),
                )
            }
            Text(
                text = "${item.participantCode} • ${item.categoryLabel} • Tahap: ${item.currentStageLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = "Alasan perhatian",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = item.attentionReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onOpenVisitCompletion(item.visitId) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("attention_open_completion_${item.visitId}"),
                ) {
                    Text("Tinjau Kunjungan")
                }
                if (canViewSummary) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = { onOpenVisitSummary(item.visitId) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("attention_open_summary_${item.visitId}"),
                    ) {
                        Text("Ringkasan")
                    }
                }
            }
        }
    }
}

@Composable
fun StageChecklistCard(
    stage: StageChecklistItem,
    canRecordException: Boolean,
    isVisitTerminal: Boolean,
    onRecordExceptionClick: (StageChecklistItem) -> Unit,
) {
    val isServiceStation = DatabaseConstants.VisitStage.isValidServiceStation(stage.stageCode)
    val canMutateStage = canRecordException && isServiceStation && !isVisitTerminal
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stage_checklist_card_${stage.stageCode}"),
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
                Text(
                    text = "${stage.stageOrder}. ${stage.stageLabel}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                DualCodedStageStatusChip(
                    disposition = stage.stageDisposition,
                    label = stage.stageDispositionLabel,
                )
            }

            Text(
                text = stage.transactionSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val officerText = stage.completedByName ?: stage.handledByName ?: stage.exceptionByName
            if (!officerText.isNullOrBlank()) {
                Text(
                    text = "Petugas: $officerText • Mulai: ${formatVisitTimeShort(stage.startedAt)} • Selesai: ${formatVisitTimeShort(stage.finishedAt ?: stage.exceptionAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!stage.exceptionCodeLabel.isNullOrBlank() || !stage.exceptionReason.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (!stage.exceptionCodeLabel.isNullOrBlank()) {
                            Text(
                                text = "Jenis Pengecualian: ${stage.exceptionCodeLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (!stage.exceptionReason.isNullOrBlank()) {
                            Text(
                                text = "Alasan: ${stage.exceptionReason}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            if (canMutateStage && !stage.isSatisfiedForCompletion) {
                Spacer(modifier = Modifier.height(2.dp))
                androidx.compose.material3.OutlinedButton(
                    onClick = { onRecordExceptionClick(stage) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("stage_exception_button_${stage.stageCode}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SkipNext,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Catat Pengecualian / Tidak Diperlukan")
                }
            }
        }
    }
}
