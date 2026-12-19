package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.datatransfer.DataFileFormat
import com.example.core.datatransfer.DuplicateCandidate
import com.example.core.datatransfer.DuplicateResolution
import com.example.core.datatransfer.ExportColumn
import com.example.core.datatransfer.PosMawarTemplateBuilder
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.DataManagementTab
import com.example.ui.viewmodel.DataManagementViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataManagementScreen(
    viewModel: DataManagementViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val importPreview by viewModel.importPreview.collectAsStateWithLifecycle()
    val duplicateDecisions by viewModel.duplicateDecisions.collectAsStateWithLifecycle()
    val confirmedUpdateRows by viewModel.confirmedUpdateRows.collectAsStateWithLifecycle()
    val importResult by viewModel.importResult.collectAsStateWithLifecycle()
    val exportScope by viewModel.exportScope.collectAsStateWithLifecycle()
    val exportFormat by viewModel.exportFormat.collectAsStateWithLifecycle()
    val exportCategory by viewModel.exportCategory.collectAsStateWithLifecycle()
    val exportFamilyId by viewModel.exportFamilyId.collectAsStateWithLifecycle()
    val selectedExportColumns by viewModel.selectedExportColumns.collectAsStateWithLifecycle()
    val lastExportSummary by viewModel.lastExportSavedSummary.collectAsStateWithLifecycle()
    val families by viewModel.activeFamilies.collectAsStateWithLifecycle()
    val importHistory by viewModel.importHistory.collectAsStateWithLifecycle()
    val exportHistory by viewModel.exportHistory.collectAsStateWithLifecycle()
    val backupRestoreHistory by viewModel.backupRestoreHistory.collectAsStateWithLifecycle()
    val liveHostSummary by viewModel.liveHostSummary.collectAsStateWithLifecycle()
    val latestBackup by viewModel.latestSuccessfulBackup.collectAsStateWithLifecycle()
    val inspectedHeader by viewModel.inspectedBackupHeader.collectAsStateWithLifecycle()
    val verificationReport by viewModel.verificationReport.collectAsStateWithLifecycle()
    val lastRestoreResult by viewModel.lastRestoreResult.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()

    var reviewingDuplicate by remember { mutableStateOf<DuplicateCandidate?>(null) }
    var pendingPrivacyWarningColumns by remember { mutableStateOf<List<ExportColumn>?>(null) }
    var showCreateBackupPasswordDialog by remember { mutableStateOf(false) }
    var pendingRestorePasswordConfirmation by remember { mutableStateOf<String?>(null) }

    val templateXlsxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(DataFileFormat.XLSX.mimeType),
    ) { uri ->
        if (uri != null) {
            writeBytesToSafUri(
                context = context,
                uri = uri,
                bytes = viewModel.buildTemplateBytes(DataFileFormat.XLSX),
                onSuccess = { name -> viewModel.recordTemplateSaved(DataFileFormat.XLSX, name) },
                onError = viewModel::reportUiError,
            )
        }
    }

    val templateCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(DataFileFormat.CSV.mimeType),
    ) { uri ->
        if (uri != null) {
            writeBytesToSafUri(
                context = context,
                uri = uri,
                bytes = viewModel.buildTemplateBytes(DataFileFormat.CSV),
                onSuccess = { name -> viewModel.recordTemplateSaved(DataFileFormat.CSV, name) },
                onError = viewModel::reportUiError,
            )
        }
    }

    val importPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            readBytesFromSafUri(
                context = context,
                uri = uri,
                onSuccess = { fileName, bytes ->
                    viewModel.loadImportPreview(fileName = fileName, bytes = bytes)
                },
                onError = viewModel::reportUiError,
            )
        }
    }

    val exportXlsxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(DataFileFormat.XLSX.mimeType),
    ) { uri ->
        val pending = viewModel.pendingExportFile.value
        if (uri != null && pending != null) {
            writeBytesToSafUri(
                context = context,
                uri = uri,
                bytes = pending.bytes,
                onSuccess = { name -> viewModel.commitExportWritten(name) },
                onError = { msg ->
                    viewModel.clearPendingExport()
                    viewModel.reportUiError(msg)
                },
            )
        } else {
            viewModel.clearPendingExport()
        }
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(DataFileFormat.CSV.mimeType),
    ) { uri ->
        val pending = viewModel.pendingExportFile.value
        if (uri != null && pending != null) {
            writeBytesToSafUri(
                context = context,
                uri = uri,
                bytes = pending.bytes,
                onSuccess = { name -> viewModel.commitExportWritten(name) },
                onError = { msg ->
                    viewModel.clearPendingExport()
                    viewModel.reportUiError(msg)
                },
            )
        } else {
            viewModel.clearPendingExport()
        }
    }

    val backupCreateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val pending = viewModel.pendingBackupPackage.value
        if (uri != null && pending != null) {
            writeBytesToSafUri(
                context = context,
                uri = uri,
                bytes = pending.bytes,
                onSuccess = { savedName -> viewModel.commitBackupWritten(savedName) },
                onError = { msg -> viewModel.cancelPendingBackup(msg) },
            )
        } else {
            viewModel.cancelPendingBackup()
        }
    }

    val backupPickLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            readBytesFromSafUri(
                context = context,
                uri = uri,
                onSuccess = { fileName, bytes ->
                    viewModel.inspectPickedBackupFile(fileName = fileName, bytes = bytes)
                },
                onError = viewModel::reportUiError,
            )
        }
    }

    val launchExportSafFlow: () -> Unit = {
        viewModel.prepareExportForSaf { prepared ->
            if (prepared.format == DataFileFormat.XLSX) {
                exportXlsxLauncher.launch(prepared.defaultFileName)
            } else {
                exportCsvLauncher.launch(prepared.defaultFileName)
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Manajemen Data",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "Import/Export Excel/CSV • Backup/Restore Terenkripsi",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("data_management_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.cd_back_button),
                        )
                    }
                },
                actions = {
                    PosMawarBadge(
                        text = "SAF AMAN",
                        tone = BadgeTone.PRIMARY,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 860.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DataManagementTab.entries.forEach { tab ->
                            FilterChip(
                                selected = selectedTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                label = { Text(tab.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                                modifier = Modifier.testTag("data_tab_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }

                if (errorMessage != null || statusMessage != null) {
                    item {
                        val isErr = errorMessage != null
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (isErr) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isErr) {
                                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = errorMessage ?: statusMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isErr) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::clearMessages) {
                                    Text("Tutup")
                                }
                            }
                        }
                    }
                }

                when (selectedTab) {
                    DataManagementTab.TEMPLATE -> {
                        item {
                            TemplateSectionContent(
                                onDownloadTemplate = { format ->
                                    val defaultName = PosMawarTemplateBuilder.defaultTemplateFileName(format)
                                    if (format == DataFileFormat.XLSX) {
                                        templateXlsxLauncher.launch(defaultName)
                                    } else {
                                        templateCsvLauncher.launch(defaultName)
                                    }
                                },
                            )
                        }
                    }

                    DataManagementTab.IMPORT -> {
                        item {
                            ImportSectionContent(
                                isBusy = isBusy,
                                preview = importPreview,
                                duplicateDecisions = duplicateDecisions,
                                confirmedUpdateRows = confirmedUpdateRows,
                                lastResult = importResult,
                                onPickFile = {
                                    importPickerLauncher.launch(
                                        arrayOf(
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            "text/csv",
                                            "text/comma-separated-values",
                                            "application/csv",
                                            "application/octet-stream",
                                        ),
                                    )
                                },
                                onSkipDuplicate = { rowNum ->
                                    viewModel.setDuplicateDecision(rowNum, DuplicateResolution.SKIP)
                                },
                                onReviewDuplicate = { candidate ->
                                    reviewingDuplicate = candidate
                                },
                                onSkipAllPendingDuplicates = viewModel::skipAllPendingDuplicates,
                                onCancelImport = viewModel::cancelImportPreview,
                                onSaveImport = viewModel::executeImport,
                            )
                        }
                    }

                    DataManagementTab.EXPORT -> {
                        item {
                            ExportSectionContent(
                                selectedScope = exportScope,
                                selectedFormat = exportFormat,
                                selectedCategory = exportCategory,
                                selectedFamilyId = exportFamilyId,
                                families = families,
                                selectedColumns = selectedExportColumns,
                                lastExportSummary = lastExportSummary,
                                isBusy = isBusy,
                                onSelectScope = viewModel::selectExportScope,
                                onSelectFormat = viewModel::selectExportFormat,
                                onSelectCategory = viewModel::selectExportCategory,
                                onSelectFamily = viewModel::selectExportFamily,
                                onToggleColumn = viewModel::toggleExportColumn,
                                onRequestExport = {
                                    val sensitiveSelected = ExportColumn.availableFor(exportScope)
                                        .filter { it in selectedExportColumns && it.isSensitive }
                                    if (sensitiveSelected.isNotEmpty()) {
                                        pendingPrivacyWarningColumns = sensitiveSelected
                                    } else {
                                        launchExportSafFlow()
                                    }
                                },
                            )
                        }
                    }

                    DataManagementTab.BACKUP_RESTORE -> {
                        item {
                            BackupRestoreSectionContent(
                                isBusy = isBusy,
                                liveSummary = liveHostSummary,
                                latestBackup = latestBackup,
                                inspectedHeader = inspectedHeader,
                                verificationReport = verificationReport,
                                lastRestoreResult = lastRestoreResult,
                                onStartCreateBackup = { showCreateBackupPasswordDialog = true },
                                onPickBackupFileToVerifyOrRestore = {
                                    backupPickLauncher.launch(arrayOf("*/*"))
                                },
                                onVerifyWithPassword = viewModel::verifyInspectedBackup,
                                onRequestConfirmRestore = { pwd ->
                                    pendingRestorePasswordConfirmation = pwd
                                },
                                onCancelInspection = viewModel::clearBackupInspection,
                            )
                        }
                    }

                    DataManagementTab.IMPORT_HISTORY -> {
                        if (importHistory.isEmpty()) {
                            item {
                                EmptyDirectoryCard(
                                    icon = Icons.Outlined.History,
                                    title = "Belum Ada Riwayat Import",
                                    description = "Setiap aktivitas import file Excel/CSV beserta rincian hasil dan kesalahannya akan tercatat di sini.",
                                )
                            }
                        } else {
                            items(importHistory, key = { it.transferId }) { item ->
                                TransferHistoryCard(item = item)
                            }
                        }
                    }

                    DataManagementTab.EXPORT_HISTORY -> {
                        if (exportHistory.isEmpty()) {
                            item {
                                EmptyDirectoryCard(
                                    icon = Icons.Outlined.History,
                                    title = "Belum Ada Riwayat Export",
                                    description = "Setiap ekspor data keluarga dan peserta ke Excel/CSV akan tercatat lengkap beserta kolom yang diekspor.",
                                )
                            }
                        } else {
                            items(exportHistory, key = { it.transferId }) { item ->
                                TransferHistoryCard(item = item)
                            }
                        }
                    }

                    DataManagementTab.BACKUP_HISTORY -> {
                        if (backupRestoreHistory.isEmpty()) {
                            item {
                                EmptyDirectoryCard(
                                    icon = Icons.Outlined.History,
                                    title = "Belum Ada Riwayat Backup & Restore",
                                    description = "Setiap pembuatan file `.posmawar` dan pemulihan database beserta versi skema serta checksum akan tercatat di sini.",
                                )
                            }
                        } else {
                            items(backupRestoreHistory, key = { it.transferId }) { item ->
                                TransferHistoryCard(item = item)
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    reviewingDuplicate?.let { candidate ->
        DuplicateReviewDialog(
            candidate = candidate,
            onDismiss = { reviewingDuplicate = null },
            onSkip = {
                viewModel.setDuplicateDecision(candidate.rowNumber, DuplicateResolution.SKIP)
                reviewingDuplicate = null
            },
            onConfirmUpdate = {
                viewModel.setDuplicateDecision(
                    rowNumber = candidate.rowNumber,
                    resolution = DuplicateResolution.UPDATE_EXISTING,
                    explicitConfirmed = true,
                )
                reviewingDuplicate = null
            },
        )
    }

    pendingPrivacyWarningColumns?.let { sensitiveCols ->
        PrivacyExportWarningDialog(
            sensitiveColumns = sensitiveCols,
            onDismiss = { pendingPrivacyWarningColumns = null },
            onProceedExport = {
                pendingPrivacyWarningColumns = null
                launchExportSafFlow()
            },
        )
    }

    if (showCreateBackupPasswordDialog) {
        CreateBackupPasswordDialog(
            onDismiss = { showCreateBackupPasswordDialog = false },
            onConfirmCreate = { pwd ->
                showCreateBackupPasswordDialog = false
                viewModel.prepareBackupForSaf(pwd) { prepared ->
                    backupCreateLauncher.launch(prepared.defaultFileName)
                }
            },
        )
    }

    val verifiedReport = verificationReport
    val restorePwd = pendingRestorePasswordConfirmation
    if (verifiedReport != null && restorePwd != null) {
        ConfirmRestoreDialog(
            report = verifiedReport,
            onDismiss = { pendingRestorePasswordConfirmation = null },
            onConfirmRestore = {
                pendingRestorePasswordConfirmation = null
                viewModel.executeVerifiedRestore(
                    password = restorePwd,
                    explicitConfirmed = true,
                )
            },
        )
    }
}

private fun writeBytesToSafUri(
    context: Context,
    uri: Uri,
    bytes: ByteArray,
    onSuccess: (String) -> Unit,
    onError: (String) -> Unit,
) {
    runCatching {
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(bytes)
            stream.flush()
        } ?: error("Tidak dapat membuka lokasi penyimpanan yang dipilih.")
        resolveSafDisplayName(context, uri)
    }.onSuccess { fileName ->
        onSuccess(fileName)
    }.onFailure { err ->
        onError(err.message ?: "Gagal menulis file ke penyimpanan perangkat.")
    }
}

private fun readBytesFromSafUri(
    context: Context,
    uri: Uri,
    onSuccess: (String, ByteArray) -> Unit,
    onError: (String) -> Unit,
) {
    runCatching {
        val fileName = resolveSafDisplayName(context, uri)
        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.readBytes()
        } ?: error("Tidak dapat membaca file yang dipilih.")
        fileName to bytes
    }.onSuccess { (fileName, bytes) ->
        onSuccess(fileName, bytes)
    }.onFailure { err ->
        onError(err.message ?: "Gagal membaca file dari pemilih dokumen.")
    }
}

private fun resolveSafDisplayName(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "dokumen_posmawar"
}
