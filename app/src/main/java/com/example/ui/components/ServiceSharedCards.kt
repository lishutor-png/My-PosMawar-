package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.VolunteerActivism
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
import com.example.core.service.ServiceExaminationReferenceSummary
import com.example.core.service.ServiceRecordSummary
import com.example.data.local.common.DatabaseConstants
import com.example.ui.screens.formatVisitDateTime
import com.example.ui.theme.PosMawarThemeTokens

fun serviceStatusBadgeTone(serviceStatus: String): BadgeTone {
    return when (DatabaseConstants.ServiceStatus.normalizeCanonical(serviceStatus)) {
        DatabaseConstants.ServiceStatus.COMPLETED -> BadgeTone.SUCCESS
        DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP -> BadgeTone.ERROR
        DatabaseConstants.ServiceStatus.NOT_PROVIDED,
        DatabaseConstants.ServiceStatus.DEFERRED,
        -> BadgeTone.DEMO
        else -> BadgeTone.NEUTRAL
    }
}

@Composable
fun ReadOnlyExaminationReferenceCard(
    examination: ServiceExaminationReferenceSummary?,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("service_readonly_examination_card"),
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
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MedicalServices,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Hasil Pemeriksaan Kesehatan (Tahap 7B-3)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                PosMawarBadge(text = "READ-ONLY", tone = BadgeTone.PRIMARY)
            }

            if (examination == null) {
                Text(
                    text = "Belum ada catatan pemeriksaan kesehatan yang diselesaikan pada kunjungan ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PosMawarBadge(
                        text = examination.workflowStatusLabel,
                        tone = examinationWorkflowBadgeTone(examination.workflowStatus),
                    )
                    if (examination.needsAttentionFlag) {
                        PosMawarBadge(text = "PERLU PERHATIAN", tone = BadgeTone.ERROR)
                    }
                }
                ExamPairRow("Keluhan", "${examination.complaintStatusLabel}${examination.complaintText?.let { " • $it" } ?: ""}")
                examination.summaryNote?.takeIf { it.isNotBlank() }?.let {
                    ExamPairRow("Ringkasan Pemeriksaan", it)
                }
                examination.clinicalFinding?.takeIf { it.isNotBlank() }?.let {
                    ExamPairRow("Temuan Klinis Nakes", it)
                }
                if (!examination.followUpStatus.isNullOrBlank() || !examination.followUpPlan.isNullOrBlank()) {
                    ExamPairRow(
                        "Arahan Tindak Lanjut",
                        listOfNotNull(examination.followUpStatus, examination.followUpPlan).joinToString(" — "),
                    )
                }
                if (examination.referralStatus == DatabaseConstants.ReferralStatus.REFERRED) {
                    ExamPairRow("Status Rujukan", "Dirujuk ke ${examination.referralDestination ?: "Faskes"}")
                }
                if (examination.dangerSignLabels.isNotEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Tanda Bahaya Tercatat: ${examination.dangerSignLabels.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                ExamPairRow("Waktu Periksa", formatVisitDateTime(examination.examinedAt))
            }
        }
    }
}

@Composable
fun ServiceRecordOverviewCard(
    record: ServiceRecordSummary,
    onClick: (() -> Unit)? = null,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val cardModifier = modifier
        .fillMaxWidth()
        .testTag(testTag)
    val content: @Composable () -> Unit = {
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
                        imageVector = Icons.Outlined.VolunteerActivism,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = record.serviceName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                PosMawarBadge(
                    text = record.serviceStatusLabel,
                    tone = serviceStatusBadgeTone(record.serviceStatus),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PosMawarBadge(text = record.recordingKindLabel, tone = BadgeTone.PRIMARY)
                PosMawarBadge(text = record.categoryLabel, tone = BadgeTone.NEUTRAL)
                if (record.recordStatus == DatabaseConstants.ServiceRecordStatus.CORRECTED) {
                    PosMawarBadge(text = "DIKOREKSI v${record.version}", tone = BadgeTone.DEMO)
                }
            }

            Text(
                text = "${record.sessionCode} • ${record.sessionDate} • ${record.participantName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = record.primarySummaryLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (!record.productName.isNullOrBlank()) {
                val qtyStr = record.productQuantity?.let { q ->
                    if (q % 1.0 == 0.0) q.toInt().toString() else q.toString()
                } ?: "-"
                ExamPairRow(
                    "Bantuan / Produk",
                    "${record.productName} ($qtyStr ${record.productUnit.orEmpty()})".trim(),
                )
            }
            if (!record.notProvidedReason.isNullOrBlank()) {
                ExamPairRow("Alasan Tidak Diberikan", record.notProvidedReason)
            }
            if (!record.deferralReason.isNullOrBlank()) {
                ExamPairRow("Alasan Ditunda", record.deferralReason)
            }
            if (!record.followUpReason.isNullOrBlank() || !record.followUpType.isNullOrBlank()) {
                ExamPairRow(
                    "Tindak Lanjut",
                    listOfNotNull(record.followUpType, record.followUpReason, record.followUpPlannedDate)
                        .joinToString(" • "),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Text(
                text = "Petugas: ${record.providedByName ?: "-"} • ${formatVisitDateTime(record.providedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (onClick != null) {
        Card(
            onClick = onClick,
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
            modifier = cardModifier,
        ) { content() }
    } else {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
            modifier = cardModifier,
        ) { content() }
    }
}

@Composable
fun ServiceMetricSummaryTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = PosMawarThemeTokens.semantic.primaryText,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
