package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.backup.BackupCreationResult
import com.example.core.backup.BackupFileHeaderInfo
import com.example.core.backup.BackupHostSummary
import com.example.core.backup.BackupVerificationReport
import com.example.core.backup.RestoreResult
import com.example.core.datatransfer.DataFileFormat
import com.example.core.datatransfer.DuplicateResolution
import com.example.core.datatransfer.ExportColumn
import com.example.core.datatransfer.ExportPreparedFile
import com.example.core.datatransfer.ExportRequest
import com.example.core.datatransfer.ExportScope
import com.example.core.datatransfer.ImportExecutionResult
import com.example.core.datatransfer.ImportPreviewResult
import com.example.core.datatransfer.PosMawarTemplateBuilder
import com.example.core.model.ParticipantCategory
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.DataTransferHistoryEntity
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.repository.BackupRestoreRepository
import com.example.data.repository.DataImportExportRepository
import com.example.data.repository.ParticipantRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class DataManagementTab(val label: String) {
    TEMPLATE("Template"),
    IMPORT("Import"),
    EXPORT("Export"),
    BACKUP_RESTORE("Backup & Restore"),
    IMPORT_HISTORY("Riwayat Import"),
    EXPORT_HISTORY("Riwayat Export"),
    BACKUP_HISTORY("Riwayat Backup/Restore"),
}

@OptIn(ExperimentalCoroutinesApi::class)
class DataManagementViewModel(
    private val dataTransferRepository: DataImportExportRepository,
    participantRepository: ParticipantRepository,
    private val backupRestoreRepository: BackupRestoreRepository? = null,
    private val hostDatabaseFlow: StateFlow<PosMawarHostDatabase>? = null,
) : ViewModel() {

    private fun currentDataTransferRepo(): DataImportExportRepository {
        return hostDatabaseFlow?.value?.let(::DataImportExportRepository) ?: dataTransferRepository
    }

    val activeFamilies: StateFlow<List<FamilyEntity>> = (
        hostDatabaseFlow?.flatMapLatest { db -> ParticipantRepository(db).observeActiveFamilies() }
            ?: participantRepository.observeActiveFamilies()
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val importHistory: StateFlow<List<DataTransferHistoryEntity>> = (
        hostDatabaseFlow?.flatMapLatest { db -> DataImportExportRepository(db).observeImportHistory() }
            ?: dataTransferRepository.observeImportHistory()
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val exportHistory: StateFlow<List<DataTransferHistoryEntity>> = (
        hostDatabaseFlow?.flatMapLatest { db -> DataImportExportRepository(db).observeExportHistory() }
            ?: dataTransferRepository.observeExportHistory()
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val backupRestoreHistory: StateFlow<List<DataTransferHistoryEntity>> = (
        backupRestoreRepository?.observeBackupRestoreHistory()
            ?: MutableStateFlow(emptyList())
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val latestSuccessfulBackup: StateFlow<DataTransferHistoryEntity?> = backupRestoreHistory
        .map { list -> list.firstOrNull { it.transferType == "BACKUP" && it.status == "BERHASIL" } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _selectedTab = MutableStateFlow(DataManagementTab.TEMPLATE)
    val selectedTab: StateFlow<DataManagementTab> = _selectedTab.asStateFlow()

    private val _importPreview = MutableStateFlow<ImportPreviewResult?>(null)
    val importPreview: StateFlow<ImportPreviewResult?> = _importPreview.asStateFlow()

    private val _duplicateDecisions = MutableStateFlow<Map<Int, DuplicateResolution>>(emptyMap())
    val duplicateDecisions: StateFlow<Map<Int, DuplicateResolution>> = _duplicateDecisions.asStateFlow()

    private val _confirmedUpdateRows = MutableStateFlow<Set<Int>>(emptySet())
    val confirmedUpdateRows: StateFlow<Set<Int>> = _confirmedUpdateRows.asStateFlow()

    private val _importResult = MutableStateFlow<ImportExecutionResult?>(null)
    val importResult: StateFlow<ImportExecutionResult?> = _importResult.asStateFlow()

    private val _exportScope = MutableStateFlow(ExportScope.ALL_PARTICIPANTS)
    val exportScope: StateFlow<ExportScope> = _exportScope.asStateFlow()

    private val _exportFormat = MutableStateFlow(DataFileFormat.XLSX)
    val exportFormat: StateFlow<DataFileFormat> = _exportFormat.asStateFlow()

    private val _exportCategory = MutableStateFlow(ParticipantCategory.IBU_HAMIL)
    val exportCategory: StateFlow<ParticipantCategory> = _exportCategory.asStateFlow()

    private val _exportFamilyId = MutableStateFlow<String?>(null)
    val exportFamilyId: StateFlow<String?> = _exportFamilyId.asStateFlow()

    private val _selectedExportColumns = MutableStateFlow(
        ExportColumn.availableFor(ExportScope.ALL_PARTICIPANTS)
            .filter { it.defaultSelected }
            .toSet(),
    )
    val selectedExportColumns: StateFlow<Set<ExportColumn>> = _selectedExportColumns.asStateFlow()

    private val _pendingExportFile = MutableStateFlow<ExportPreparedFile?>(null)
    val pendingExportFile: StateFlow<ExportPreparedFile?> = _pendingExportFile.asStateFlow()

    private val _lastExportSavedSummary = MutableStateFlow<String?>(null)
    val lastExportSavedSummary: StateFlow<String?> = _lastExportSavedSummary.asStateFlow()

    // Stage 4B State
    private val _liveHostSummary = MutableStateFlow<BackupHostSummary?>(null)
    val liveHostSummary: StateFlow<BackupHostSummary?> = _liveHostSummary.asStateFlow()

    private val _pendingBackupPackage = MutableStateFlow<BackupCreationResult?>(null)
    val pendingBackupPackage: StateFlow<BackupCreationResult?> = _pendingBackupPackage.asStateFlow()

    private val _inspectedBackupHeader = MutableStateFlow<BackupFileHeaderInfo?>(null)
    val inspectedBackupHeader: StateFlow<BackupFileHeaderInfo?> = _inspectedBackupHeader.asStateFlow()

    private val _verificationReport = MutableStateFlow<BackupVerificationReport?>(null)
    val verificationReport: StateFlow<BackupVerificationReport?> = _verificationReport.asStateFlow()

    private val _lastRestoreResult = MutableStateFlow<RestoreResult?>(null)
    val lastRestoreResult: StateFlow<RestoreResult?> = _lastRestoreResult.asStateFlow()

    private var inspectedBackupRawBytes: ByteArray? = null

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    init {
        refreshHostDatabaseSummary()
    }

    fun selectTab(tab: DataManagementTab) {
        _selectedTab.value = tab
        if (tab == DataManagementTab.BACKUP_RESTORE) {
            refreshHostDatabaseSummary()
        }
    }

    fun clearMessages() {
        _statusMessage.value = null
        _errorMessage.value = null
    }

    fun refreshHostDatabaseSummary() {
        val repo = backupRestoreRepository ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { repo.getLiveHostSummary() }
            }.onSuccess { summary ->
                _liveHostSummary.value = summary
            }
        }
    }

    fun buildTemplateBytes(format: DataFileFormat): ByteArray {
        return PosMawarTemplateBuilder.buildOfficialTemplateBytes(format)
    }

    fun recordTemplateSaved(format: DataFileFormat, fileName: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                currentDataTransferRepo().recordTemplateDownload(format = format, fileName = fileName)
            }
            _errorMessage.value = null
            _statusMessage.value = "Template resmi ${format.label} berhasil disimpan sebagai '$fileName'."
        }
    }

    fun loadImportPreview(fileName: String, bytes: ByteArray) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _statusMessage.value = null
            _importResult.value = null
            try {
                val preview = withContext(Dispatchers.IO) {
                    currentDataTransferRepo().parseAndValidateImport(fileName = fileName, rawBytes = bytes)
                }
                _importPreview.value = preview
                _duplicateDecisions.value = preview.duplicateCandidates.associate {
                    it.rowNumber to DuplicateResolution.PENDING_REVIEW
                }
                _confirmedUpdateRows.value = emptySet()
                _selectedTab.value = DataManagementTab.IMPORT
            } catch (ex: Exception) {
                _errorMessage.value = ex.message ?: "Gagal membaca file import."
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun setDuplicateDecision(
        rowNumber: Int,
        resolution: DuplicateResolution,
        explicitConfirmed: Boolean = false,
    ) {
        _duplicateDecisions.value = _duplicateDecisions.value.toMutableMap().apply {
            put(rowNumber, resolution)
        }
        val nextConfirmed = _confirmedUpdateRows.value.toMutableSet()
        if (resolution == DuplicateResolution.UPDATE_EXISTING && explicitConfirmed) {
            nextConfirmed.add(rowNumber)
        } else {
            nextConfirmed.remove(rowNumber)
        }
        _confirmedUpdateRows.value = nextConfirmed
    }

    fun skipAllPendingDuplicates() {
        val preview = _importPreview.value ?: return
        val next = _duplicateDecisions.value.toMutableMap()
        val nextConfirmed = _confirmedUpdateRows.value.toMutableSet()
        preview.duplicateCandidates.forEach { candidate ->
            if (next[candidate.rowNumber] == DuplicateResolution.PENDING_REVIEW) {
                next[candidate.rowNumber] = DuplicateResolution.SKIP
                nextConfirmed.remove(candidate.rowNumber)
            }
        }
        _duplicateDecisions.value = next
        _confirmedUpdateRows.value = nextConfirmed
    }

    fun cancelImportPreview() {
        val current = _importPreview.value ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                currentDataTransferRepo().recordCancelledImport(current)
            }
            _importPreview.value = null
            _duplicateDecisions.value = emptyMap()
            _confirmedUpdateRows.value = emptySet()
            _statusMessage.value = "Proses import '${current.fileName}' dibatalkan. Database tidak diubah."
        }
    }

    fun executeImport() {
        val current = _importPreview.value ?: return
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            try {
                val result = withContext(Dispatchers.IO) {
                    currentDataTransferRepo().executeImport(
                        preview = current,
                        duplicateDecisions = _duplicateDecisions.value,
                        confirmedUpdateRows = _confirmedUpdateRows.value,
                    )
                }
                _importResult.value = result
                _importPreview.value = null
                _duplicateDecisions.value = emptyMap()
                _confirmedUpdateRows.value = emptySet()
                _statusMessage.value =
                    "Import '${result.fileName}' selesai: ${result.totalPersistedCount} data disimpan (${result.savedNewCount} baru, ${result.updatedCount} diperbarui)."
                refreshHostDatabaseSummary()
            } catch (ex: Exception) {
                _errorMessage.value = ex.message ?: "Import gagal. Seluruh perubahan dibatalkan (rollback)."
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun selectExportScope(scope: ExportScope) {
        _exportScope.value = scope
        _selectedExportColumns.value = ExportColumn.availableFor(scope)
            .filter { it.defaultSelected }
            .toSet()
        if (scope == ExportScope.BY_FAMILY && _exportFamilyId.value == null) {
            _exportFamilyId.value = activeFamilies.value.firstOrNull()?.familyId
        }
    }

    fun toggleExportColumn(column: ExportColumn) {
        val current = _selectedExportColumns.value.toMutableSet()
        if (column in current) {
            if (current.size > 1) {
                current.remove(column)
            }
        } else {
            current.add(column)
        }
        _selectedExportColumns.value = current
    }

    fun selectExportFormat(format: DataFileFormat) {
        _exportFormat.value = format
    }

    fun selectExportCategory(category: ParticipantCategory) {
        _exportCategory.value = category
    }

    fun selectExportFamily(familyId: String?) {
        _exportFamilyId.value = familyId
    }

    fun prepareExportForSaf(onPrepared: (ExportPreparedFile) -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            try {
                val scope = _exportScope.value
                val available = ExportColumn.availableFor(scope)
                val orderedSelection = available.filter { it in _selectedExportColumns.value }
                    .ifEmpty { available.filter { it.defaultSelected } }
                val request = ExportRequest(
                    scope = scope,
                    format = _exportFormat.value,
                    selectedColumns = orderedSelection,
                    categoryFilter = _exportCategory.value,
                    familyIdFilter = _exportFamilyId.value ?: activeFamilies.value.firstOrNull()?.familyId,
                )
                val prepared = withContext(Dispatchers.IO) {
                    currentDataTransferRepo().prepareExport(request)
                }
                _pendingExportFile.value = prepared
                onPrepared(prepared)
            } catch (ex: Exception) {
                _errorMessage.value = ex.message ?: "Gagal menyiapkan file export."
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun commitExportWritten(savedFileName: String) {
        val prepared = _pendingExportFile.value ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                currentDataTransferRepo().recordCompletedExport(
                    prepared = prepared,
                    savedFileName = savedFileName,
                )
            }
            _pendingExportFile.value = null
            _lastExportSavedSummary.value =
                "Export '${savedFileName}' (${prepared.format.label}) berhasil: ${prepared.rowCount} baris (${prepared.filterSummary})."
            _statusMessage.value = _lastExportSavedSummary.value
        }
    }

    fun clearPendingExport() {
        _pendingExportFile.value = null
    }

    // --- Stage 4B: Full Backup & Restore Actions ---

    fun prepareBackupForSaf(
        password: String,
        onPrepared: (BackupCreationResult) -> Unit,
    ) {
        val repo = backupRestoreRepository ?: return
        val passwordChars = password.toCharArray()
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _statusMessage.value = null
            try {
                val created = withContext(Dispatchers.IO) {
                    repo.createBackupPackage(password = passwordChars)
                }
                _pendingBackupPackage.value = created
                onPrepared(created)
            } catch (ex: Exception) {
                _errorMessage.value = ex.message ?: "Gagal menyiapkan backup terenkripsi."
            } finally {
                passwordChars.fill('\u0000')
                _isBusy.value = false
            }
        }
    }

    fun commitBackupWritten(savedFileName: String) {
        val pending = _pendingBackupPackage.value ?: return
        val repo = backupRestoreRepository ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.recordCompletedBackup(savedFileName = savedFileName, result = pending)
            }
            _pendingBackupPackage.value = null
            _errorMessage.value = null
            _statusMessage.value =
                "Backup penuh '$savedFileName' berhasil disimpan & diverifikasi (${pending.metadata.familyCount} keluarga, ${pending.metadata.participantCount} peserta, ${pending.metadata.visitCount} kunjungan)."
            refreshHostDatabaseSummary()
        }
    }

    fun cancelPendingBackup(errorMsg: String? = null) {
        val pending = _pendingBackupPackage.value
        _pendingBackupPackage.value = null
        if (!errorMsg.isNullOrBlank() && pending != null) {
            val repo = backupRestoreRepository
            viewModelScope.launch {
                if (repo != null) {
                    withContext(Dispatchers.IO) {
                        repo.recordFailedBackup(pending.defaultFileName, errorMsg)
                    }
                }
                _errorMessage.value = errorMsg
            }
        } else if (!errorMsg.isNullOrBlank()) {
            _errorMessage.value = errorMsg
        }
    }

    fun inspectPickedBackupFile(fileName: String, bytes: ByteArray) {
        val repo = backupRestoreRepository ?: return
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _statusMessage.value = null
            _verificationReport.value = null
            _lastRestoreResult.value = null
            try {
                val header = withContext(Dispatchers.IO) {
                    repo.inspectBackupHeader(fileName = fileName, rawBytes = bytes)
                }
                inspectedBackupRawBytes = bytes
                _inspectedBackupHeader.value = header
                _selectedTab.value = DataManagementTab.BACKUP_RESTORE
            } catch (ex: Exception) {
                inspectedBackupRawBytes = null
                _inspectedBackupHeader.value = null
                _errorMessage.value = ex.message ?: "File yang dipilih bukan backup PosMawar (.posmawar) yang valid."
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun verifyInspectedBackup(password: String) {
        val repo = backupRestoreRepository ?: return
        val header = _inspectedBackupHeader.value ?: return
        val rawBytes = inspectedBackupRawBytes ?: return
        val passwordChars = password.toCharArray()
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _statusMessage.value = null
            try {
                val report = withContext(Dispatchers.IO) {
                    repo.verifyBackupPackage(
                        fileName = header.fileName,
                        rawBytes = rawBytes,
                        password = passwordChars,
                    )
                }
                _verificationReport.value = report
                _statusMessage.value = report.message
            } catch (ex: Exception) {
                _verificationReport.value = null
                _errorMessage.value = ex.message ?: "Verifikasi backup gagal."
            } finally {
                passwordChars.fill('\u0000')
                _isBusy.value = false
            }
        }
    }

    fun executeVerifiedRestore(
        password: String,
        explicitConfirmed: Boolean,
    ) {
        val repo = backupRestoreRepository ?: return
        val report = _verificationReport.value ?: return
        val rawBytes = inspectedBackupRawBytes ?: return
        val passwordChars = password.toCharArray()
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            try {
                val result = withContext(Dispatchers.IO) {
                    repo.executeRestore(
                        fileName = report.fileName,
                        rawBytes = rawBytes,
                        password = passwordChars,
                        verificationReport = report,
                        explicitConfirmed = explicitConfirmed,
                    )
                }
                _lastRestoreResult.value = result
                _inspectedBackupHeader.value = null
                _verificationReport.value = null
                inspectedBackupRawBytes = null
                _statusMessage.value = result.message
                refreshHostDatabaseSummary()
            } catch (ex: Exception) {
                _errorMessage.value = ex.message ?: "Proses restore gagal dan database tetap utuh."
            } finally {
                passwordChars.fill('\u0000')
                _isBusy.value = false
            }
        }
    }

    fun clearBackupInspection() {
        _inspectedBackupHeader.value = null
        _verificationReport.value = null
        inspectedBackupRawBytes = null
    }

    fun reportUiError(message: String) {
        _errorMessage.value = message
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val dbManager = PosMawarDatabaseManager.getInstance(context)
            val db = dbManager.hostDatabase
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return DataManagementViewModel(
                        dataTransferRepository = DataImportExportRepository(db),
                        participantRepository = ParticipantRepository(db),
                        backupRestoreRepository = BackupRestoreRepository(dbManager),
                        hostDatabaseFlow = dbManager.hostDatabaseFlow,
                    ) as T
                }
            }
        }
    }
}
