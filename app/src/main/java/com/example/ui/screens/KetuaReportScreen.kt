package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.model.PosyanduIdentityData
import com.example.core.reports.ReportActivityRow
import com.example.core.reports.ReportActivityType
import com.example.core.reports.ReportDatePreset
import com.example.core.reports.ReportExportFormat
import com.example.core.reports.ReportFilterOption
import com.example.core.reports.ReportSummaryMetrics
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarCard
import com.example.ui.components.PosMawarGroupTitle
import com.example.ui.components.PosMawarHeaderBar
import com.example.ui.components.PosMawarStatusNotice
import com.example.ui.theme.PosMawarThemeTokens
import com.example.ui.viewmodel.KetuaReportViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KetuaReportScreen(
    viewModel: KetuaReportViewModel,
    identityData: PosyanduIdentityData,
    canViewReports: Boolean,
    canExportReports: Boolean,
    onOpenLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val xlsxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ReportExportFormat.XLSX.mimeType),
    ) { uri ->
        if (uri != null) {
            viewModel.writeExportToUri(context, uri, ReportExportFormat.XLSX)
        }
    }
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ReportExportFormat.CSV.mimeType),
    ) { uri ->
        if (uri != null) {
            viewModel.writeExportToUri(context, uri, ReportExportFormat.CSV)
        }
    }
    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ReportExportFormat.PDF.mimeType),
    ) { uri ->
        if (uri != null) {
            viewModel.writeExportToUri(context, uri, ReportExportFormat.PDF)
        }
    }

    LaunchedEffect(canViewReports, identityData) {
        if (canViewReports) {
            viewModel.refresh(identityData)
        }
    }

    // Dialog detail aktivitas sesuai jenis kegiatan
    uiState.selectedRow?.let { row ->
        ReportActivityDetailDialog(
            row = row,
            onDismiss = viewModel::dismissDetail,
        )
    }

    // Dialog pratinjau sebelum ekspor
    uiState.pendingExportFormat?.let { fmt ->
        val snap = uiState.snapshot
        if (snap != null) {
            AlertDialog(
                onDismissRequest = viewModel::dismissExportPreview,
                title = { Text("Pratinjau Ekspor ${fmt.label}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Pastikan filter laporan sudah sesuai sebelum menyimpan file:",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = snap.posyanduName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = "Periode: ${snap.periodLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = "Jenis: ${snap.filter.activityType.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = "Peserta unik: ${snap.summary.uniqueParticipantsServed} • Total baris: ${snap.rows.size}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Text(
                            text = "File tidak menyertakan hash PIN, token sesi, atau data sensitif yang tidak diperlukan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val fileName = viewModel.suggestedFileName(fmt)
                            viewModel.dismissExportPreview()
                            when (fmt) {
                                ReportExportFormat.XLSX -> xlsxLauncher.launch(fileName)
                                ReportExportFormat.CSV -> csvLauncher.launch(fileName)
                                ReportExportFormat.PDF -> pdfLauncher.launch(fileName)
                            }
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("report_confirm_export_button"),
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Simpan File")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = viewModel::dismissExportPreview,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text("Batal")
                    }
                },
            )
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("ketua_report_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PosMawarHeaderBar(
                title = "Laporan & Ekspor",
                subtitle = identityData.namaPosyandu,
                onBack = onBack,
                backTestTag = "ketua_report_back_button",
                actions = {
                    if (canViewReports) {
                        IconButton(
                            onClick = { viewModel.refresh(identityData) },
                            modifier = Modifier.testTag("ketua_report_refresh_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Muat ulang laporan",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                },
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
                    .testTag("ketua_report_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!canViewReports) {
                    item {
                        PosMawarStatusNotice(
                            title = "Akses Laporan Terbatas",
                            message = "Silakan masuk dengan akun Ketua Posyandu atau petugas berizin laporan untuk melihat dan mengekspor hasil kegiatan Kader dari Host.",
                            icon = Icons.Outlined.Lock,
                            tone = BadgeTone.WARNING,
                            action = {
                                Button(
                                    onClick = onOpenLogin,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp),
                                ) {
                                    Text("Masuk Ketua Posyandu")
                                }
                            },
                        )
                    }
                    return@LazyColumn
                }

                if (uiState.isLoading || uiState.isExporting) {
                    item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
                }

                uiState.statusMessage?.let { msg ->
                    item {
                        PosMawarStatusNotice(
                            title = "Berhasil",
                            message = msg,
                            icon = Icons.Outlined.Download,
                            tone = BadgeTone.SUCCESS,
                            modifier = Modifier.testTag("report_status_banner"),
                        )
                    }
                }

                uiState.errorMessage?.let { err ->
                    item {
                        PosMawarStatusNotice(
                            title = "Perhatian",
                            message = err,
                            icon = Icons.Outlined.FilterList,
                            tone = BadgeTone.ERROR,
                            modifier = Modifier.testTag("report_error_banner"),
                        )
                    }
                }

                val snap = uiState.snapshot

                // Ringkasan Nyata dari Host DB
                item {
                    PosMawarGroupTitle("Ringkasan Hasil Kegiatan (Host)")
                }
                item {
                    ReportSummaryGrid(
                        summary = snap?.summary ?: ReportSummaryMetrics(),
                        periodLabel = snap?.periodLabel ?: "Memuat...",
                    )
                }

                // Panel Ekspor Excel / CSV / PDF
                if (canExportReports) {
                    item {
                        PosMawarCard(modifier = Modifier.testTag("report_export_card")) {
                            Text(
                                text = "Ekspor Laporan",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Ekspor mengikuti filter aktif (${snap?.rows?.size ?: 0} baris dari database Host).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = { viewModel.requestExportPreview(ReportExportFormat.XLSX) },
                                    enabled = snap != null && !uiState.isExporting,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("report_export_xlsx_button"),
                                ) {
                                    Icon(Icons.Outlined.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Excel", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { viewModel.requestExportPreview(ReportExportFormat.CSV) },
                                    enabled = snap != null && !uiState.isExporting,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("report_export_csv_button"),
                                ) {
                                    Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("CSV", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { viewModel.requestExportPreview(ReportExportFormat.PDF) },
                                    enabled = snap != null && !uiState.isExporting,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("report_export_pdf_button"),
                                ) {
                                    Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("PDF", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                // Filter Tanggal, Sesi, Kader & Jenis Kegiatan
                item {
                    PosMawarGroupTitle("Filter Laporan")
                }
                item {
                    PosMawarCard(modifier = Modifier.testTag("report_filter_card")) {
                        Text(
                            text = "Periode Tanggal",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ReportDatePreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = uiState.filter.datePreset == preset,
                                    onClick = { viewModel.selectDatePreset(preset) },
                                    label = { Text(preset.label) },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("report_date_chip_${preset.name.lowercase()}"),
                                )
                            }
                        }

                        if (uiState.filter.datePreset == ReportDatePreset.RENTANG_KUSTOM) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = uiState.filter.fromDateIso,
                                    onValueChange = { viewModel.updateCustomDateRange(it, uiState.filter.toDateIso) },
                                    label = { Text("Dari (YYYY-MM-DD)") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("report_custom_from_input"),
                                )
                                OutlinedTextField(
                                    value = uiState.filter.toDateIso,
                                    onValueChange = { viewModel.updateCustomDateRange(uiState.filter.fromDateIso, it) },
                                    label = { Text("Sampai (YYYY-MM-DD)") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("report_custom_to_input"),
                                )
                            }
                            Button(
                                onClick = { viewModel.refresh(identityData) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("report_apply_custom_date_button"),
                            ) {
                                Text("Terapkan Rentang Tanggal")
                            }
                        }

                        Text(
                            text = "Jenis Kegiatan",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ReportActivityType.entries.forEach { act ->
                                FilterChip(
                                    selected = uiState.filter.activityType == act,
                                    onClick = { viewModel.selectActivityType(act) },
                                    label = { Text(act.label) },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("report_type_chip_${act.name.lowercase()}"),
                                )
                            }
                        }

                        ReportFilterDropdown(
                            label = "Sesi Posyandu",
                            selectedId = uiState.filter.sessionId,
                            allLabel = "Semua Sesi",
                            options = snap?.sessionOptions.orEmpty(),
                            onSelect = viewModel::selectSession,
                            testTag = "report_session_dropdown",
                        )

                        ReportFilterDropdown(
                            label = "Kader / Petugas",
                            selectedId = uiState.filter.kaderUserId,
                            allLabel = "Semua Kader",
                            options = snap?.kaderOptions.orEmpty(),
                            onSelect = viewModel::selectKader,
                            testTag = "report_kader_dropdown",
                        )

                        OutlinedTextField(
                            value = uiState.filter.searchQuery,
                            onValueChange = viewModel::updateSearchQuery,
                            label = { Text("Cari nama peserta, kode, atau hasil") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("report_search_input"),
                        )

                        TextButton(
                            onClick = viewModel::resetFilters,
                            modifier = Modifier
                                .align(Alignment.End)
                                .height(48.dp)
                                .testTag("report_reset_filter_button"),
                        ) {
                            Text("Reset Filter (Semua Data)")
                        }
                    }
                }

                // Riwayat Aktivitas
                val rows = snap?.rows.orEmpty()
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PosMawarGroupTitle("Riwayat Kegiatan")
                        PosMawarBadge(text = "${rows.size} data", tone = BadgeTone.PRIMARY)
                    }
                }

                if (rows.isEmpty() && !uiState.isLoading) {
                    item {
                        PosMawarStatusNotice(
                            title = "Belum Ada Data Kegiatan",
                            message = "Belum ada catatan kegiatan Kader yang sesuai filter ini di database Host. Gunakan tombol Reset Filter untuk melihat seluruh periode.",
                            icon = Icons.Outlined.Description,
                            tone = BadgeTone.NEUTRAL,
                            modifier = Modifier.testTag("report_empty_notice"),
                        )
                    }
                } else {
                    items(rows, key = { "${it.activityType.name}:${it.recordId}" }) { row ->
                        ReportActivityCard(
                            row = row,
                            onClick = { viewModel.openDetail(row) },
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun ReportSummaryGrid(
    summary: ReportSummaryMetrics,
    periodLabel: String,
) {
    PosMawarCard(modifier = Modifier.testTag("report_summary_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = periodLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            PosMawarBadge(
                text = "${summary.uniqueParticipantsServed} peserta unik",
                tone = BadgeTone.PRIMARY,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReportStatCell("Kunjungan", summary.totalVisits, Modifier.weight(1f))
            ReportStatCell("Pengukuran", summary.totalMeasurements, Modifier.weight(1f))
            ReportStatCell("Pemeriksaan", summary.totalExaminations, Modifier.weight(1f))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReportStatCell("Pelayanan", summary.totalServices, Modifier.weight(1f))
            ReportStatCell("Tindak Lanjut", summary.totalFollowUps, Modifier.weight(1f))
            ReportStatCell("Rujukan", summary.totalReferrals, Modifier.weight(1f))
        }
        if (summary.incompleteRecords > 0) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = PosMawarThemeTokens.semantic.warningContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${summary.incompleteRecords} catatan masih dalam proses / belum lengkap.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PosMawarThemeTokens.semantic.onWarningContainer,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ReportStatCell(
    label: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ReportActivityCard(
    row: ReportActivityRow,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("report_row_${row.activityType.name.lowercase()}_${row.recordId}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PosMawarBadge(
                    text = row.activityType.label,
                    tone = when (row.activityType) {
                        ReportActivityType.PENGUKURAN -> BadgeTone.PRIMARY
                        ReportActivityType.PEMERIKSAAN -> BadgeTone.SUCCESS
                        ReportActivityType.RUJUKAN -> BadgeTone.ERROR
                        ReportActivityType.TINDAK_LANJUT -> BadgeTone.WARNING
                        else -> BadgeTone.NEUTRAL
                    },
                )
                PosMawarBadge(
                    text = row.statusLabel,
                    tone = if (row.isIncomplete) BadgeTone.WARNING else BadgeTone.SUCCESS,
                )
            }
            Text(
                text = row.participantName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = row.summaryLine,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${row.dateIso} • ${row.kaderDisplayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = row.participantCategoryLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = PosMawarThemeTokens.semantic.primaryText,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun ReportActivityDetailDialog(
    row: ReportActivityRow,
    onDismiss: () -> Unit,
) {
    val timeText = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.forLanguageTag("id-ID"))
        .format(Date(row.occurredAtEpochMs))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Detail ${row.activityType.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${row.participantName} (${row.participantCode.ifBlank { "-" }})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${row.participantCategoryLabel} • $timeText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Sesi: ${row.sessionLabel}\nPetugas: ${row.kaderDisplayName}\nStatus: ${row.statusLabel}",
                    style = MaterialTheme.typography.bodySmall,
                )
                HorizontalDivider()
                row.detailFields.forEach { (label, value) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(0.45f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(0.55f),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text("Tutup")
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReportFilterDropdown(
    label: String,
    selectedId: String?,
    allLabel: String,
    options: List<ReportFilterOption>,
    onSelect: (String?) -> Unit,
    testTag: String,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.id == selectedId }?.label ?: allLabel

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .testTag(testTag),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text(allLabel) },
                onClick = {
                    expanded = false
                    onSelect(null)
                },
            )
            options.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt.label) },
                    onClick = {
                        expanded = false
                        onSelect(opt.id)
                    },
                )
            }
        }
    }
}
