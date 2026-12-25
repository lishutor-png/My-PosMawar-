package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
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

data class KetuaReportUiState(
    val isLoading: Boolean = false,
    val isExporting: Boolean = false,
    val filter: ReportFilterQuery = ReportFilterQuery(datePreset = ReportDatePreset.BULAN_INI),
    val snapshot: ReportSnapshot? = null,
    val selectedRow: ReportActivityRow? = null,
    val pendingExportFormat: ReportExportFormat? = null,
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

    fun openDetail(row: ReportActivityRow) {
        _uiState.update { it.copy(selectedRow = row) }
    }

    fun dismissDetail() {
        _uiState.update { it.copy(selectedRow = null) }
    }

    fun requestExportPreview(format: ReportExportFormat) {
        _uiState.update { it.copy(pendingExportFormat = format, errorMessage = null, statusMessage = null) }
    }

    fun dismissExportPreview() {
        _uiState.update { it.copy(pendingExportFormat = null) }
    }

    fun suggestedFileName(format: ReportExportFormat): String {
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
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true, pendingExportFormat = null, errorMessage = null) }
            try {
                val bytes = withContext(Dispatchers.Default) {
                    PosMawarReportExporter.export(snapshot, format)
                }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(bytes)
                        stream.flush()
                    } ?: error("Tidak dapat membuka lokasi penyimpanan file.")
                }
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        statusMessage = "Laporan ${format.label} berhasil diekspor (${snapshot.rows.size} baris data).",
                    )
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        errorMessage = ex.message ?: "Gagal mengekspor laporan ${format.label}.",
                    )
                }
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    companion object {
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
