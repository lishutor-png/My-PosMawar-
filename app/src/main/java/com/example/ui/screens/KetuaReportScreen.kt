package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
                title = { Text("Konfirmasi Ekspor ${fmt.label}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Pastikan ringkasan berikut sesuai sebelum memilih lokasi penyimpanan file:",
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
                                    text = "Format: ${fmt.label}",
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
                            .heightIn(min = 48.dp)
                            .testTag("report_confirm_export_button"),
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pilih Lokasi & Simpan", maxLines = 2)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = viewModel::dismissExportPreview,
                        modifier = Modifier.heightIn(min = 48.dp),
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
                    .imePadding()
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
                                        .heightIn(min = 48.dp),
                                ) {
                                    Text("Masuk Ketua Posyandu", maxLines = 2)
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
                    val exportedName = uiState.lastExportedFileName
                    val exportedLoc = uiState.lastExportedLocationLabel
                    val exportedFmt = uiState.lastExportedFormat
                    val detailText = buildString {
                        append(msg)
                        if (!exportedName.isNullOrBlank()) {
                            append("\nFile: $exportedName")
                        }
                        if (!exportedLoc.isNullOrBlank()) {
                            append("\nLokasi: $exportedLoc")
                        }
                    }
                    item {
                        PosMawarStatusNotice(
                            title = "Ekspor ${exportedFmt?.label.orEmpty()} Berhasil".trim(),
                            message = detailText,
                            icon = Icons.Outlined.CheckCircle,
                            tone = BadgeTone.SUCCESS,
                            modifier = Modifier.testTag("report_status_banner"),
                            action = if (exportedFmt != null) {
                                {
                                    OutlinedButton(
                                        onClick = {
                                            val shareIntent = viewModel.buildShareIntent(context)
                                            if (shareIntent == null) {
                                                viewModel.recordShareError("File hasil ekspor belum tersedia untuk dibagikan.")
                                            } else {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent.createChooser(
                                                            shareIntent,
                                                            "Bagikan Laporan ${exportedFmt.label}",
                                                        ),
                                                    )
                                                }.onFailure { err ->
                                                    viewModel.recordShareError(
                                                        err.message ?: "Tidak ditemukan aplikasi untuk membagikan file.",
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("report_share_export_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Share,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Bagikan File", maxLines = 1)
                                    }
                                }
                            } else {
                                null
                            },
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
                val rows = snap?.rows.orEmpty()
                val uniqueCount = snap?.summary?.uniqueParticipantsServed ?: 0
                val selectedFormat = uiState.selectedExportFormat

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

                // Alur berurutan: 1. Periode -> 2. Filter Data -> 3. Format File -> 4. Ringkasan -> 5. Tombol Ekspor Laporan
                item {
                    PosMawarGroupTitle("Filter & Ekspor Laporan")
                }
                item {
                    PosMawarCard(modifier = Modifier.testTag("report_filter_card")) {
                        // 1. Pilihan periode laporan
                        Text(
                            text = "1. Periode Laporan",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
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
                                    label = { Text(preset.label, maxLines = 1) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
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
                                    .heightIn(min = 48.dp)
                                    .testTag("report_apply_custom_date_button"),
                            ) {
                                Text("Terapkan Rentang Tanggal", maxLines = 2, textAlign = TextAlign.Center)
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                        // 2. Filter data yang akan diekspor
                        Text(
                            text = "2. Filter Data",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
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
                                    label = { Text(act.label, maxLines = 1) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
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

                        ReportFilterDropdown(
                            label = "Kategori Peserta",
                            selectedId = uiState.filter.participantCategory,
                            allLabel = "Semua Kategori",
                            options = snap?.categoryOptions.orEmpty(),
                            onSelect = viewModel::selectParticipantCategory,
                            testTag = "report_category_dropdown",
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
                                .heightIn(min = 48.dp)
                                .testTag("report_reset_filter_button"),
                        ) {
                            Text("Reset Filter (Semua Data)")
                        }
                    }
                }

                // 3. Pilihan Format File -> 4. Ringkasan Data -> 5. Tombol Utama Ekspor Laporan
                if (canExportReports) {
                    item {
                        PosMawarCard(modifier = Modifier.testTag("report_export_card")) {
                            Text(
                                text = "3. Pilih Format File",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ReportFormatOptionCard(
                                    label = "Excel (.xlsx)",
                                    icon = Icons.Outlined.TableChart,
                                    selected = selectedFormat == ReportExportFormat.XLSX,
                                    enabled = !uiState.isExporting,
                                    onClick = { viewModel.selectExportFormat(ReportExportFormat.XLSX) },
                                    testTag = "report_export_xlsx_button",
                                )
                                ReportFormatOptionCard(
                                    label = "CSV (.csv)",
                                    icon = Icons.Outlined.Description,
                                    selected = selectedFormat == ReportExportFormat.CSV,
                                    enabled = !uiState.isExporting,
                                    onClick = { viewModel.selectExportFormat(ReportExportFormat.CSV) },
                                    testTag = "report_export_csv_button",
                                )
                                ReportFormatOptionCard(
                                    label = "PDF (.pdf)",
                                    icon = Icons.Outlined.PictureAsPdf,
                                    selected = selectedFormat == ReportExportFormat.PDF,
                                    enabled = !uiState.isExporting,
                                    onClick = { viewModel.selectExportFormat(ReportExportFormat.PDF) },
                                    testTag = "report_export_pdf_button",
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                            // 4. Ringkasan jumlah data yang akan diekspor
                            Text(
                                text = "4. Ringkasan Ekspor",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            val semantic = PosMawarThemeTokens.semantic
                            val hasRows = rows.isNotEmpty()
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (hasRows) semantic.primaryContainer else semantic.warningContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("report_export_summary_box"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = if (hasRows) {
                                            "${rows.size} baris data ($uniqueCount peserta unik) siap diekspor"
                                        } else {
                                            "Tidak ada data yang cocok dengan filter saat ini (0 baris)"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (hasRows) semantic.primaryText else semantic.onWarningContainer,
                                    )
                                    Text(
                                        text = "Format: ${selectedFormat.label} • Periode: ${snap?.periodLabel ?: "-"} • Jenis: ${uiState.filter.activityType.label}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (selectedFormat == ReportExportFormat.XLSX && snap != null) {
                                        Text(
                                            text = "Sheet Excel (4 lembar): PENGUKURAN (${snap.measurementExportRows.size}) • PELAYANAN (${snap.serviceExportRows.size}) • KUNJUNGAN (${snap.visitExportRows.size}) • Rekap Kunjungan (${snap.visitRecap?.totalActualVisits ?: 0} aktual)",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.testTag("report_xlsx_sheet_breakdown"),
                                        )
                                    }
                                }
                            }

                            // 5. Tombol utama Ekspor Laporan
                            Button(
                                onClick = { viewModel.requestExportPreview(selectedFormat) },
                                enabled = snap != null && !uiState.isExporting && !uiState.isLoading,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .testTag("report_run_export_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (uiState.isExporting) {
                                        "Menyimpan Laporan..."
                                    } else {
                                        "Ekspor Laporan — ${selectedFormat.label}"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 2,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }

                    snap?.visitRecap?.let { recap ->
                        item {
                            PosMawarCard(modifier = Modifier.testTag("report_visit_recap_card")) {
                                Text(
                                    text = "Pratinjau Rekap Kunjungan (Excel)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (recap.availableYears.isNotEmpty()) {
                                    Text(
                                        text = "Tahun Rekap Tahunan:",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        recap.availableYears.forEach { yr ->
                                            FilterChip(
                                                selected = recap.selectedYear == yr,
                                                onClick = { viewModel.selectRecapYear(yr) },
                                                label = { Text(yr.toString(), maxLines = 1) },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("report_recap_year_chip_$yr"),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "Rekap ${recap.selectedYear}: ${recap.annualSummary.totalVisits} kunjungan aktual (${recap.annualSummary.uniqueParticipants} peserta unik) • Teramai: ${recap.annualSummary.busiestMonthLabel} (${recap.annualSummary.busiestMonthVisits}) • Bulan ini vs lalu: ${recap.currentMonthComparisonText}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("report_recap_preview_summary"),
                                )
                                Text(
                                    text = "Dikecualikan: ${recap.excludedCancelledCount} batal • ${recap.excludedRegistrationOnlyCount} pendaftaran belum berjalan • Gender tidak diketahui: ${recap.unknownGenderVisits} • Tanpa kategori: ${recap.unclassifiedCategoryVisits}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // Riwayat Aktivitas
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
private fun ReportFormatOptionCard(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val semantic = PosMawarThemeTokens.semantic
    val bgColor = if (selected) semantic.primaryContainer else MaterialTheme.colorScheme.surface
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val contentColor = if (selected) semantic.primaryText else MaterialTheme.colorScheme.onSurface

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        contentColor = contentColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (selected) Icons.Outlined.CheckCircle else icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
            )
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
            Spacer(modifier = Modifier.width(8.dp))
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
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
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
                textAlign = TextAlign.Center,
                softWrap = true,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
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
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = "${row.dateIso} • ${row.kaderDisplayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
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
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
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
