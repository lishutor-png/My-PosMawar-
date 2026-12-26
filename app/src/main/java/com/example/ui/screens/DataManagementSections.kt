package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.datatransfer.DataFileFormat
import com.example.core.datatransfer.DuplicateCandidate
import com.example.core.datatransfer.DuplicateResolution
import com.example.core.datatransfer.ExportColumn
import com.example.core.datatransfer.ExportScope
import com.example.core.datatransfer.ImportExecutionResult
import com.example.core.datatransfer.ImportPreviewResult
import com.example.core.datatransfer.OfficialTemplateSpec
import com.example.core.model.ParticipantCategory
import com.example.data.local.host.entity.FamilyEntity
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.theme.PosMawarThemeTokens

@Composable
fun TemplateSectionContent(
    onDownloadTemplate: (DataFileFormat) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.TableChart,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Template Resmi PosMawar (14 Kolom)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = "Gunakan template resmi Excel (.xlsx) atau CSV (.csv) untuk menyiapkan data keluarga dan peserta sebelum diimpor. Template sudah dilengkapi petunjuk pengisian dan 3 baris contoh fiktif (bukan data warga nyata).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { onDownloadTemplate(DataFileFormat.XLSX) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("download_template_xlsx_button"),
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Template Excel")
                    }
                    OutlinedButton(
                        onClick = { onDownloadTemplate(DataFileFormat.CSV) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("download_template_csv_button"),
                    ) {
                        Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Template CSV")
                    }
                }
            }
        }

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
                Text(
                    text = "Petunjuk Pengisian Kolom",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                OfficialTemplateSpec.INSTRUCTION_ROWS.forEach { row ->
                    val col = row[0]
                    val req = row[1]
                    val rule = row[2]
                    val example = row[3]
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = col,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                PosMawarBadge(
                                    text = req.uppercase(),
                                    tone = if (req == "Wajib") BadgeTone.ROSE else BadgeTone.NEUTRAL,
                                )
                            }
                            Text(text = rule, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = "Contoh fiktif: $example",
                                style = MaterialTheme.typography.labelSmall,
                                color = PosMawarThemeTokens.semantic.primaryText,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ImportSectionContent(
    isBusy: Boolean,
    preview: ImportPreviewResult?,
    duplicateDecisions: Map<Int, DuplicateResolution>,
    confirmedUpdateRows: Set<Int>,
    lastResult: ImportExecutionResult?,
    onPickFile: () -> Unit,
    onSkipDuplicate: (Int) -> Unit,
    onReviewDuplicate: (DuplicateCandidate) -> Unit,
    onSkipAllPendingDuplicates: () -> Unit,
    onCancelImport: () -> Unit,
    onSaveImport: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Import Data Keluarga & Peserta",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Pilih berkas Excel (.xlsx) atau CSV (.csv) melalui pemilih dokumen Android (SAF). Aplikasi akan memeriksa struktur, memvalidasi setiap baris, dan mendeteksi duplikasi sebelum data disimpan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onPickFile,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("pick_import_file_button"),
                ) {
                    Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pilih File Excel (.xlsx) atau CSV")
                }
                if (isBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        if (preview != null) {
            ImportPreviewCard(
                preview = preview,
                duplicateDecisions = duplicateDecisions,
                confirmedUpdateRows = confirmedUpdateRows,
                isBusy = isBusy,
                onSkipDuplicate = onSkipDuplicate,
                onReviewDuplicate = onReviewDuplicate,
                onSkipAllPendingDuplicates = onSkipAllPendingDuplicates,
                onCancelImport = onCancelImport,
                onSaveImport = onSaveImport,
            )
        }

        if (lastResult != null) {
            ImportResultCard(result = lastResult)
        }
    }
}

@Composable
private fun ImportPreviewCard(
    preview: ImportPreviewResult,
    duplicateDecisions: Map<Int, DuplicateResolution>,
    confirmedUpdateRows: Set<Int>,
    isBusy: Boolean,
    onSkipDuplicate: (Int) -> Unit,
    onReviewDuplicate: (DuplicateCandidate) -> Unit,
    onSkipAllPendingDuplicates: () -> Unit,
    onCancelImport: () -> Unit,
    onSaveImport: () -> Unit,
) {
    val pendingDuplicatesCount = preview.duplicateCandidates.count { candidate ->
        val d = duplicateDecisions[candidate.rowNumber] ?: DuplicateResolution.PENDING_REVIEW
        d == DuplicateResolution.PENDING_REVIEW ||
            (d == DuplicateResolution.UPDATE_EXISTING && candidate.rowNumber !in confirmedUpdateRows)
    }
    val readyToWriteCount = preview.validNewRows.size + preview.duplicateCandidates.count { candidate ->
        (duplicateDecisions[candidate.rowNumber] == DuplicateResolution.UPDATE_EXISTING) &&
            candidate.rowNumber in confirmedUpdateRows
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Pratinjau: ${preview.fileName}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Format ${preview.format.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PosMawarBadge(
                    text = if (preview.structureValid) "STRUKTUR VALID" else "STRUKTUR GAGAL",
                    tone = if (preview.structureValid) BadgeTone.SUCCESS else BadgeTone.ROSE,
                )
            }

            if (!preview.structureValid) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = preview.structureError ?: "Struktur file tidak valid.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                OutlinedButton(
                    onClick = onCancelImport,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("Tutup Pratinjau")
                }
                return@Column
            }

            SummaryMetricRow(
                totalRows = preview.totalRows,
                validRows = preview.validRowCount,
                invalidRows = preview.invalidRowCount,
                duplicateRows = preview.duplicateCount,
                savedRows = null,
            )

            if (preview.rowErrors.isNotEmpty()) {
                Text(
                    text = "Rincian Kesalahan per Baris (${preview.rowErrors.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error,
                )
                preview.rowErrors.forEach { err ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Baris ${err.rowNumber} — ${err.participantLabel}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            err.messages.forEach { msg ->
                                Text(text = "• $msg", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            if (preview.duplicateCandidates.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Deteksi Duplikasi (${preview.duplicateCandidates.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (pendingDuplicatesCount > 0) {
                        TextButton(onClick = onSkipAllPendingDuplicates) {
                            Text("Lewati Semua")
                        }
                    }
                }

                preview.duplicateCandidates.forEach { candidate ->
                    val currentDecision = duplicateDecisions[candidate.rowNumber] ?: DuplicateResolution.PENDING_REVIEW
                    val isConfirmed = candidate.rowNumber in confirmedUpdateRows
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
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
                                    text = "Baris ${candidate.rowNumber}: ${candidate.incoming.fullName}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                val badgeTone = when {
                                    currentDecision == DuplicateResolution.SKIP -> BadgeTone.NEUTRAL
                                    currentDecision == DuplicateResolution.UPDATE_EXISTING && isConfirmed -> BadgeTone.SUCCESS
                                    else -> BadgeTone.DEMO
                                }
                                PosMawarBadge(text = currentDecision.label, tone = badgeTone)
                            }
                            Text(
                                text = candidate.similarityNote,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { onSkipDuplicate(candidate.rowNumber) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("skip_duplicate_${candidate.rowNumber}"),
                                ) {
                                    Text("Lewati")
                                }
                                Button(
                                    onClick = { onReviewDuplicate(candidate) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("review_duplicate_${candidate.rowNumber}"),
                                ) {
                                    Text("Tinjau / Perbarui")
                                }
                            }
                        }
                    }
                }
            }

            if (preview.validNewRows.isNotEmpty()) {
                Text(
                    text = "Data Baru Siap Disimpan (${preview.validNewRows.size} peserta)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                preview.validNewRows.take(5).forEach { row ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "Baris ${row.rowNumber}: ${row.fullName} (${row.category.title})",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "KK/Keluarga: ${row.headOfFamilyName} • Lahir: ${row.birthDate}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (preview.validNewRows.size > 5) {
                    Text(
                        text = "...dan ${preview.validNewRows.size - 5} baris valid lainnya.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (pendingDuplicatesCount > 0) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Masih ada $pendingDuplicatesCount duplikat yang belum diputuskan (Lewati atau Tinjau & Konfirmasi Pembaruan).",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onCancelImport,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("cancel_import_button"),
                ) {
                    Text("Batalkan")
                }
                Button(
                    onClick = onSaveImport,
                    enabled = !isBusy && pendingDuplicatesCount == 0 && (readyToWriteCount > 0 || preview.duplicateCandidates.isNotEmpty()),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("confirm_save_import_button"),
                ) {
                    Text("Simpan ($readyToWriteCount Data)")
                }
            }
        }
    }
}

@Composable
private fun ImportResultCard(result: ImportExecutionResult) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        imageVector = if (result.status == "BERHASIL") Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Laporan Hasil Import",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                PosMawarBadge(
                    text = result.status,
                    tone = if (result.status == "BERHASIL") BadgeTone.SUCCESS else BadgeTone.DEMO,
                )
            }
            Text(
                text = "File: ${result.fileName} (${result.format.label})",
                style = MaterialTheme.typography.bodySmall,
            )
            SummaryMetricRow(
                totalRows = result.totalRows,
                validRows = result.validRowsCount,
                invalidRows = result.invalidRowsCount,
                duplicateRows = result.duplicateRowsCount,
                savedRows = result.totalPersistedCount,
            )
            Text(
                text = "Rincian: ${result.savedNewCount} peserta baru disimpan, ${result.updatedCount} diperbarui atas konfirmasi, ${result.skippedCount} duplikat dilewati.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (result.rowErrors.isNotEmpty()) {
                Text(
                    text = "Rincian Kesalahan per Baris:",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error,
                )
                result.rowErrors.forEach { err ->
                    Text(
                        text = "• Baris ${err.rowNumber} (${err.participantLabel}): ${err.messages.joinToString("; ")}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryMetricRow(
    totalRows: Int,
    validRows: Int,
    invalidRows: Int,
    duplicateRows: Int,
    savedRows: Int?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MetricPill("Baris", totalRows.toString())
        MetricPill("Valid", validRows.toString())
        MetricPill("Bermasalah", invalidRows.toString())
        MetricPill("Duplikat", duplicateRows.toString())
        if (savedRows != null) {
            MetricPill("Tersimpan", savedRows.toString())
        }
    }
}

@Composable
private fun MetricPill(label: String, value: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExportSectionContent(
    selectedScope: ExportScope,
    selectedFormat: DataFileFormat,
    selectedCategory: ParticipantCategory,
    selectedFamilyId: String?,
    families: List<FamilyEntity>,
    selectedColumns: Set<ExportColumn>,
    lastExportSummary: String?,
    isBusy: Boolean,
    onSelectScope: (ExportScope) -> Unit,
    onSelectFormat: (DataFileFormat) -> Unit,
    onSelectCategory: (ParticipantCategory) -> Unit,
    onSelectFamily: (String?) -> Unit,
    onToggleColumn: (ExportColumn) -> Unit,
    onRequestExport: () -> Unit,
) {
    var familyMenuExpanded by remember { mutableStateOf(false) }
    val availableColumns = remember(selectedScope) { ExportColumn.availableFor(selectedScope) }
    val selectedFamily = families.firstOrNull { it.familyId == selectedFamilyId } ?: families.firstOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Export Data Keluarga & Peserta",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                Text(text = "1. Jenis Data yang Diekspor", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ExportScope.entries.forEach { scope ->
                        FilterChip(
                            selected = selectedScope == scope,
                            onClick = { onSelectScope(scope) },
                            label = { Text(scope.label) },
                            modifier = Modifier.testTag("export_scope_${scope.name.lowercase()}"),
                        )
                    }
                }
                Text(
                    text = selectedScope.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (selectedScope == ExportScope.BY_CATEGORY) {
                    Text(text = "Pilih Kategori Sasaran", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ParticipantCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { onSelectCategory(cat) },
                                label = { Text(cat.title) },
                            )
                        }
                    }
                }

                if (selectedScope == ExportScope.BY_FAMILY) {
                    ExposedDropdownMenuBox(
                        expanded = familyMenuExpanded,
                        onExpandedChange = { familyMenuExpanded = !familyMenuExpanded },
                    ) {
                        OutlinedTextField(
                            value = selectedFamily?.let { "${it.headOfFamilyName} (${it.address})" }
                                ?: "Belum ada data keluarga aktif",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Pilih Keluarga") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = familyMenuExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth(),
                        )
                        ExposedDropdownMenu(
                            expanded = familyMenuExpanded,
                            onDismissRequest = { familyMenuExpanded = false },
                        ) {
                            families.forEach { fam ->
                                DropdownMenuItem(
                                    text = { Text("${fam.headOfFamilyName} — ${fam.address}") },
                                    onClick = {
                                        onSelectFamily(fam.familyId)
                                        familyMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }

                Text(text = "2. Format Dokumen", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DataFileFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = selectedFormat == fmt,
                            onClick = { onSelectFormat(fmt) },
                            label = { Text(fmt.label) },
                            modifier = Modifier.testTag("export_format_${fmt.name.lowercase()}"),
                        )
                    }
                }

                Text(text = "3. Pilih Kolom yang Diekspor", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    availableColumns.forEach { col ->
                        val isSelected = col in selectedColumns
                        FilterChip(
                            selected = isSelected,
                            onClick = { onToggleColumn(col) },
                            leadingIcon = if (col.isSensitive) {
                                {
                                    Icon(
                                        imageVector = Icons.Outlined.Lock,
                                        contentDescription = "Data pribadi",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            label = {
                                Text(if (col.isSensitive) "${col.header} (Pribadi)" else col.header)
                            },
                            modifier = Modifier.testTag("export_col_${col.name.lowercase()}"),
                        )
                    }
                }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Ekspor peserta umum tidak menyertakan data pemeriksaan kesehatan maupun catatan klinis.",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }

                Button(
                    onClick = onRequestExport,
                    enabled = !isBusy && (selectedScope != ExportScope.BY_FAMILY || selectedFamily != null),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("export_start_button"),
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Simpan File Export (${selectedFormat.label})",
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                    )
                }

                if (lastExportSummary != null) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = lastExportSummary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }
    }
}
