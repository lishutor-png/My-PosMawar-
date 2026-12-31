package com.example.ui.viewmodel

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.model.PosyanduIdentityData
import com.example.core.reports.PosMawarReportExporter
import com.example.core.reports.PosMawarReportRepository
import com.example.core.reports.ReportActivityRow
import com.example.core.reports.ReportActivityType
import com.example.core.reports.ReportDatePreset
import com.example.core.reports.ReportExportFormat
import com.example.core.reports.ReportFilterQuery
import com.example.core.reports.ReportSnapshot
import com.example.data.local.PosMawarDatabaseManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class KetuaReportUiState(
    val isLoading: Boolean = false,
    val isExporting: Boolean = false,
    val filter: ReportFilterQuery = ReportFilterQuery(datePreset = ReportDatePreset.BULAN_INI),
    val snapshot: ReportSnapshot? = null,
    val selectedRow: ReportActivityRow? = null,
    val selectedExportFormat: ReportExportFormat = ReportExportFormat.XLSX,
    val pendingExportFormat: ReportExportFormat? = null,
    val lastExportedFileName: String? = null,
    val lastExportedLocationLabel: String? = null,
    val lastExportedUri: Uri? = null,
    val lastExportedShareFilePath: String? = null,
    val lastExportedFormat: ReportExportFormat? = null,
    val lastExportedRowCount: Int = 0,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

class KetuaReportViewModel(
    private val dbManager: PosMawarDatabaseManager,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(KetuaReportUiState())
    val uiState: StateFlow<KetuaReportUiState> = _uiState.asStateFlow()

    private var currentIdentity: PosyanduIdentityData = PosyanduIdentityData()

    fun refresh(identity: PosyanduIdentityData = currentIdentity) {
        currentIdentity = identity
        val activeFilter = _uiState.value.filter
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val repo = PosMawarReportRepository(
                    database = dbManager.hostDatabase,
                    clock = clock,
                )
                val snap = repo.loadReport(identity, activeFilter)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        snapshot = snap,
                        errorMessage = null,
                    )
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = ex.message ?: "Gagal memuat laporan dari database Host.",
                    )
                }
            }
        }
    }

    fun selectDatePreset(preset: ReportDatePreset) {
        _uiState.update { it.copy(filter = it.filter.copy(datePreset = preset)) }
        if (preset != ReportDatePreset.RENTANG_KUSTOM) {
            refresh()
        }
    }

    fun updateCustomDateRange(fromIso: String, toIso: String) {
        _uiState.update {
            it.copy(
                filter = it.filter.copy(
                    datePreset = ReportDatePreset.RENTANG_KUSTOM,
                    fromDateIso = fromIso,
                    toDateIso = toIso,
                ),
            )
        }
    }

    fun selectSession(sessionId: String?) {
        _uiState.update { it.copy(filter = it.filter.copy(sessionId = sessionId)) }
        refresh()
    }

    fun selectActivityType(activityType: ReportActivityType) {
        _uiState.update { it.copy(filter = it.filter.copy(activityType = activityType)) }
        refresh()
    }

    fun selectKader(kaderUserId: String?) {
        _uiState.update { it.copy(filter = it.filter.copy(kaderUserId = kaderUserId)) }
        refresh()
    }

    fun selectParticipantCategory(categoryCode: String?) {
        _uiState.update { it.copy(filter = it.filter.copy(participantCategory = categoryCode)) }
        refresh()
    }

    fun selectRecapYear(year: Int?) {
        _uiState.update { it.copy(filter = it.filter.copy(recapYear = year)) }
        refresh()
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(filter = it.filter.copy(searchQuery = query)) }
        refresh()
    }

    fun resetFilters() {
        _uiState.update {
            it.copy(filter = ReportFilterQuery(datePreset = ReportDatePreset.SEMUA))
        }
        refresh()
    }

    fun selectExportFormat(format: ReportExportFormat) {
        _uiState.update {
            it.copy(
                selectedExportFormat = format,
                errorMessage = null,
            )
        }
    }

    fun openDetail(row: ReportActivityRow) {
        _uiState.update { it.copy(selectedRow = row) }
    }

    fun dismissDetail() {
        _uiState.update { it.copy(selectedRow = null) }
    }

    fun requestExportPreview(format: ReportExportFormat = _uiState.value.selectedExportFormat) {
        val snap = _uiState.value.snapshot
        if (snap == null) {
            _uiState.update {
                it.copy(
                    selectedExportFormat = format,
                    pendingExportFormat = null,
                    statusMessage = null,
                    errorMessage = "Data laporan belum selesai dimuat. Tekan muat ulang lalu coba lagi.",
                )
            }
            return
        }
        if (snap.rows.isEmpty()) {
            _uiState.update {
                it.copy(
                    selectedExportFormat = format,
                    pendingExportFormat = null,
                    statusMessage = null,
                    errorMessage = "Tidak ada data kegiatan untuk diekspor pada filter ini. Ubah periode/filter atau tekan Reset Filter (Semua Data).",
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                selectedExportFormat = format,
                pendingExportFormat = format,
                errorMessage = null,
                statusMessage = null,
            )
        }
    }

    fun dismissExportPreview() {
        _uiState.update { it.copy(pendingExportFormat = null) }
    }

    fun suggestedFileName(format: ReportExportFormat = _uiState.value.selectedExportFormat): String {
        val snap = _uiState.value.snapshot ?: return "laporan_posmawar.${format.extension}"
        return PosMawarReportExporter.suggestedFileName(snap, format)
    }

    fun writeExportToUri(
        context: Context,
        uri: Uri,
        format: ReportExportFormat,
    ) {
        val snapshot = _uiState.value.snapshot ?: run {
            _uiState.update { it.copy(errorMessage = "Data laporan belum tersedia untuk diekspor.") }
            return
        }
        if (snapshot.rows.isEmpty()) {
            _uiState.update {
                it.copy(
                    errorMessage = "Tidak ada data untuk diekspor pada filter aktif. File kosong tidak dibuat.",
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExporting = true,
                    pendingExportFormat = null,
                    errorMessage = null,
                    statusMessage = null,
                )
            }
            try {
                val bytes = withContext(Dispatchers.Default) {
                    PosMawarReportExporter.export(snapshot, format)
                }
                if (bytes.isEmpty()) {
                    error("File ekspor ${format.label} yang dihasilkan kosong.")
                }
                val (displayName, locationLabel, shareFilePath) = withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(bytes)
                        stream.flush()
                    } ?: error("Tidak dapat membuka lokasi penyimpanan file yang dipilih.")

                    val resolvedName = resolveDisplayName(context, uri)
                        ?: suggestedFileName(format)
                    val safeFileName = sanitizeFileName(resolvedName, format.extension)
                    val cacheDir = File(context.cacheDir, REPORT_SHARE_DIR).apply {
                        mkdirs()
                        listFiles()?.forEach { old ->
                            if (old.isFile && old.name != safeFileName) old.delete()
                        }
                    }
                    val shareFile = File(cacheDir, safeFileName)
                    shareFile.writeBytes(bytes)

                    Triple(
                        resolvedName,
                        resolveLocationLabel(uri),
                        shareFile.absolutePath,
                    )
                }
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        selectedExportFormat = format,
                        lastExportedFileName = displayName,
                        lastExportedLocationLabel = locationLabel,
                        lastExportedUri = uri,
                        lastExportedShareFilePath = shareFilePath,
                        lastExportedFormat = format,
                        lastExportedRowCount = snapshot.rows.size,
                        statusMessage = "Laporan ${format.label} berhasil disimpan (${snapshot.rows.size} baris data).",
                    )
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        lastExportedFileName = null,
                        lastExportedLocationLabel = null,
                        lastExportedUri = null,
                        lastExportedShareFilePath = null,
                        lastExportedFormat = null,
                        lastExportedRowCount = 0,
                        errorMessage = ex.message ?: "Gagal mengekspor laporan ${format.label}.",
                    )
                }
            }
        }
    }

    fun buildShareIntent(context: Context): Intent? {
        val state = _uiState.value
        val format = state.lastExportedFormat ?: return null
        val sharePath = state.lastExportedShareFilePath
        val shareUri: Uri? = if (!sharePath.isNullOrBlank()) {
            val file = File(sharePath)
            if (file.exists() && file.length() > 0L) {
                runCatching {
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file,
                    )
                }.getOrNull()
            } else {
                null
            }
        } else {
            null
        } ?: state.lastExportedUri

        if (shareUri == null) return null

        val fileName = state.lastExportedFileName ?: "laporan_posmawar.${format.extension}"
        return Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, shareUri)
            putExtra(Intent.EXTRA_SUBJECT, "Laporan PosMawar (${format.label})")
            putExtra(Intent.EXTRA_TEXT, "File laporan PosMawar: $fileName (${state.lastExportedRowCount} baris data).")
            clipData = ClipData.newUri(context.contentResolver, fileName, shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun recordShareError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        runCatching {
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
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    private fun resolveLocationLabel(uri: Uri): String {
        val authority = uri.authority.orEmpty()
        return when {
            authority.contains("downloads", ignoreCase = true) -> "Folder Download"
            authority.contains("externalstorage", ignoreCase = true) -> "Penyimpanan Perangkat"
            authority.contains("docs", ignoreCase = true) -> "Google Drive"
            else -> "Lokasi pilihan Anda"
        }
    }

    private fun sanitizeFileName(raw: String, fallbackExt: String): String {
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return when {
            cleaned.isBlank() -> "laporan_posmawar.$fallbackExt"
            cleaned.endsWith(".$fallbackExt", ignoreCase = true) -> cleaned
            else -> "$cleaned.$fallbackExt"
        }
    }

    companion object {
        const val REPORT_SHARE_DIR = "report_exports"

        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return KetuaReportViewModel(
                        dbManager = PosMawarDatabaseManager.getInstance(context.applicationContext),
                    ) as T
                }
            }
    }
}
