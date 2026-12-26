package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.datatransfer.DuplicateCandidate
import com.example.core.datatransfer.ExportColumn
import com.example.data.local.host.entity.DataTransferHistoryEntity
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.ui.theme.PosMawarThemeTokens

@Composable
fun DuplicateReviewDialog(
    candidate: DuplicateCandidate,
    onDismiss: () -> Unit,
    onSkip: () -> Unit,
    onConfirmUpdate: () -> Unit,
) {
    var explicitConfirmed by remember(candidate.rowNumber) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
            )
        },
        title = {
            Text(text = "Tinjau Duplikasi Baris ${candidate.rowNumber}")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "${candidate.reason.label}: ${candidate.similarityNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }

                Text(
                    text = "Data Terdaftar Saat Ini (ID: ${candidate.existingParticipant.participantCode})",
                    style = MaterialTheme.typography.labelLarge,
                    color = PosMawarThemeTokens.semantic.primaryText,
                )
                CompareFieldRow("Nama", candidate.existingParticipant.fullName, candidate.incoming.fullName)
                CompareFieldRow("Tanggal Lahir", candidate.existingParticipant.birthDate, candidate.incoming.birthDate)
                CompareFieldRow(
                    "NIK",
                    candidate.existingParticipant.nikNormalized ?: "-",
                    candidate.incoming.nikNormalized ?: "-",
                )
                CompareFieldRow(
                    "Keluarga",
                    candidate.existingFamily?.headOfFamilyName ?: "-",
                    candidate.incoming.headOfFamilyName,
                )
                CompareFieldRow(
                    "Alamat",
                    candidate.existingParticipant.address,
                    candidate.incoming.address,
                )
                CompareFieldRow(
                    "Kategori",
                    candidate.existingParticipant.primaryCategory,
                    candidate.incoming.category.title,
                )

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Jika diperbarui, ID permanen (${candidate.existingParticipant.participantId}), Kode Peserta (${candidate.existingParticipant.participantCode}), serta seluruh riwayat kunjungan & pemeriksaan tidak akan diubah.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { explicitConfirmed = !explicitConfirmed }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = explicitConfirmed,
                        onCheckedChange = { explicitConfirmed = it },
                        modifier = Modifier.testTag("confirm_duplicate_update_checkbox"),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Saya sudah memeriksa perbandingan di atas dan setuju memperbarui data peserta lama ini.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmUpdate,
                enabled = explicitConfirmed,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_duplicate_update_button"),
            ) {
                Text("Perbarui Data Lama")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = onSkip,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Lewati")
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Tutup")
                }
            }
        },
    )
}

@Composable
private fun CompareFieldRow(
    label: String,
    existingValue: String,
    incomingValue: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Lama: $existingValue",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = "Baru: $incomingValue",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = PosMawarThemeTokens.semantic.primaryText,
        )
        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
fun PrivacyExportWarningDialog(
    sensitiveColumns: List<ExportColumn>,
    onDismiss: () -> Unit,
    onProceedExport: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.PrivacyTip,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
            )
        },
        title = { Text("Peringatan Perlindungan Data Pribadi") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Anda memilih mengekspor kolom data pribadi warga RW 04 berikut:",
                    style = MaterialTheme.typography.bodySmall,
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = sensitiveColumns.joinToString(", ") { it.header },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Text(
                    text = "Pastikan berkas hasil ekspor disimpan di lokasi aman dan hanya dibagikan kepada pihak Posyandu yang berwenang. Data pemeriksaan medis tidak disertakan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onProceedExport,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_privacy_export_button"),
            ) {
                Text("Saya Mengerti & Lanjutkan")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Batal")
            }
        },
    )
}

@Composable
fun TransferHistoryCard(
    item: DataTransferHistoryEntity,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(item.transferId) { mutableStateOf(false) }
    val statusTone = when (item.status) {
        "BERHASIL" -> BadgeTone.SUCCESS
        "SEBAGIAN" -> BadgeTone.DEMO
        "DIBATALKAN" -> BadgeTone.NEUTRAL
        else -> BadgeTone.ROSE
    }
    val hasExtra = !item.errorDetails.isNullOrBlank() || !item.exportedColumns.isNullOrBlank()

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${item.fileFormat} • ${formatHistoryTimestamp(item.createdAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PosMawarBadge(text = item.status, tone = statusTone)
            }

            when (item.transferType) {
                "IMPORT" -> {
                    Text(
                        text = "Baris: ${item.totalRows} • Valid: ${item.validRows} • Bermasalah: ${item.invalidRows} • Duplikat: ${item.duplicateRows} • Tersimpan: ${item.savedRows}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                "BACKUP", "RESTORE" -> {
                    Text(
                        text = item.filterSummary ?: item.transferType,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                else -> {
                    Text(
                        text = "${item.filterSummary ?: "Export"} • ${item.totalRows} baris",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            if (hasExtra) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = !expanded }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = when (item.transferType) {
                            "IMPORT" -> if (expanded) "Sembunyikan rincian" else "Lihat rincian kesalahan / catatan"
                            "BACKUP", "RESTORE" -> if (expanded) "Sembunyikan rincian teknis" else "Lihat rincian verifikasi & versi DB"
                            else -> if (expanded) "Sembunyikan daftar kolom" else "Lihat kolom yang diekspor"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = PosMawarThemeTokens.semantic.primaryText,
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }

                if (expanded) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val detailContent = when (item.transferType) {
                            "BACKUP", "RESTORE" -> buildString {
                                if (!item.exportedColumns.isNullOrBlank()) {
                                    append(item.exportedColumns)
                                }
                                if (!item.errorDetails.isNullOrBlank()) {
                                    if (isNotEmpty()) append("\n")
                                    append(item.errorDetails)
                                }
                            }
                            else -> item.errorDetails ?: "Kolom: ${item.exportedColumns.orEmpty()}"
                        }
                        Text(
                            text = detailContent,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun formatHistoryTimestamp(epochMillis: Long): String {
    val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID"))
    return fmt.format(Date(epochMillis))
}
