package com.example.core.reports

enum class ReportDatePreset(val label: String) {
    HARI_INI("Hari Ini"),
    MINGGU_INI("Minggu Ini"),
    BULAN_INI("Bulan Ini"),
    SEMUA("Semua"),
    RENTANG_KUSTOM("Rentang Tanggal"),
}

enum class ReportActivityType(val label: String) {
    SEMUA("Semua Kegiatan"),
    KUNJUNGAN("Kunjungan"),
    PENGUKURAN("Pengukuran"),
    PEMERIKSAAN("Pemeriksaan"),
    PELAYANAN("Pelayanan"),
    TINDAK_LANJUT("Tindak Lanjut"),
    RUJUKAN("Rujukan"),
}

enum class ReportExportFormat(val label: String, val extension: String, val mimeType: String) {
    XLSX(
        label = "Excel (.xlsx)",
        extension = "xlsx",
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    ),
    CSV(
        label = "CSV (.csv)",
        extension = "csv",
        mimeType = "text/csv",
    ),
    PDF(
        label = "PDF (.pdf)",
        extension = "pdf",
        mimeType = "application/pdf",
    ),
}

data class ReportFilterQuery(
    val datePreset: ReportDatePreset = ReportDatePreset.BULAN_INI,
    val fromDateIso: String = "",
    val toDateIso: String = "",
    val sessionId: String? = null,
    val activityType: ReportActivityType = ReportActivityType.SEMUA,
    val kaderUserId: String? = null,
    val participantCategory: String? = null,
    val recapYear: Int? = null,
    val searchQuery: String = "",
)

data class ReportFilterOption(
    val id: String,
    val label: String,
)

data class VisitRecapCategoryGenderRow(
    val categoryCode: String,
    val categoryLabel: String,
    val maleVisits: Int,
    val femaleVisits: Int,
    val unknownGenderVisits: Int,
    val uniqueParticipants: Int,
) {
    val totalVisits: Int
        get() = maleVisits + femaleVisits + unknownGenderVisits
}

data class VisitRecapMonthRow(
    val yearMonth: String,
    val monthLabel: String,
    val totalVisits: Int,
    val uniqueParticipants: Int,
    val bayiVisits: Int,
    val balitaVisits: Int,
    val ibuHamilVisits: Int,
    val ibuMenyusuiVisits: Int,
    val lansiaVisits: Int,
    val unclassifiedVisits: Int,
    val maleVisits: Int,
    val femaleVisits: Int,
    val unknownGenderVisits: Int,
    val deltaFromPrevious: Int? = null,
    val comparisonText: String = "Belum ada pembanding",
)

data class VisitRecapAnnualSummary(
    val year: Int,
    val totalVisits: Int,
    val uniqueParticipants: Int,
    val totalActivities: Int,
    val monthlyBreakdown: List<VisitRecapMonthRow>,
    val categoryGenderBreakdown: List<VisitRecapCategoryGenderRow>,
    val bayiVisits: Int,
    val balitaVisits: Int,
    val ibuHamilVisits: Int,
    val ibuMenyusuiVisits: Int,
    val lansiaVisits: Int,
    val unclassifiedVisits: Int,
    val maleVisits: Int,
    val femaleVisits: Int,
    val unknownGenderVisits: Int,
    val busiestMonthLabel: String,
    val busiestMonthVisits: Int,
    val quietestMonthLabel: String,
    val quietestMonthVisits: Int,
)

data class VisitRecapSnapshot(
    val selectedYear: Int,
    val availableYears: List<Int>,
    val totalActualVisits: Int,
    val totalUniqueParticipants: Int,
    val totalLinkedActivities: Int,
    val excludedCancelledCount: Int,
    val excludedRegistrationOnlyCount: Int,
    val unknownGenderVisits: Int,
    val unclassifiedCategoryVisits: Int,
    val monthlyRows: List<VisitRecapMonthRow>,
    val categoryGenderRows: List<VisitRecapCategoryGenderRow>,
    val currentMonthRow: VisitRecapMonthRow?,
    val previousMonthRow: VisitRecapMonthRow?,
    val currentMonthComparisonText: String,
    val annualSummary: VisitRecapAnnualSummary,
)

data class ReportSummaryMetrics(
    val uniqueParticipantsServed: Int = 0,
    val totalVisits: Int = 0,
    val totalMeasurements: Int = 0,
    val totalExaminations: Int = 0,
    val totalServices: Int = 0,
    val totalFollowUps: Int = 0,
    val totalReferrals: Int = 0,
    val incompleteRecords: Int = 0,
) {
    val totalActivityRecords: Int
        get() = totalVisits + totalMeasurements + totalExaminations +
            totalServices + totalFollowUps + totalReferrals
}

data class ReportActivityRow(
    val recordId: String,
    val activityType: ReportActivityType,
    val occurredAtEpochMs: Long,
    val dateIso: String,
    val sessionId: String?,
    val sessionLabel: String,
    val participantId: String,
    val participantName: String,
    val participantCode: String,
    val participantCategoryLabel: String,
    val kaderUserId: String?,
    val kaderDisplayName: String,
    val statusLabel: String,
    val isIncomplete: Boolean,
    val summaryLine: String,
    val detailFields: List<Pair<String, String>>,
)

data class MeasurementExportRow(
    val measurementDate: String,
    val sessionLabel: String,
    val participantCode: String,
    val participantName: String,
    val participantCategoryLabel: String,
    val heightCm: String,
    val weightKg: String,
    val headCircumferenceCm: String,
    val lilaCm: String,
    val bloodPressure: String,
    val bloodGlucose: String,
    val otherMeasurements: String,
    val kaderDisplayName: String,
    val statusLabel: String,
    val notes: String,
)

data class ServiceExportRow(
    val serviceDate: String,
    val sessionLabel: String,
    val participantCode: String,
    val participantName: String,
    val participantCategoryLabel: String,
    val serviceType: String,
    val serviceDetail: String,
    val kaderDisplayName: String,
    val statusLabel: String,
    val notes: String,
)

data class VisitExportRow(
    val visitDate: String,
    val sessionLabel: String,
    val participantCode: String,
    val participantName: String,
    val participantCategoryLabel: String,
    val visitType: String,
    val queueNumber: String,
    val resultOrNotes: String,
    val kaderDisplayName: String,
    val statusLabel: String,
    val extraNotes: String,
)

data class ReportSnapshot(
    val posyanduName: String,
    val posyanduAddress: String,
    val periodLabel: String,
    val generatedAtEpochMs: Long,
    val filter: ReportFilterQuery,
    val summary: ReportSummaryMetrics,
    val rows: List<ReportActivityRow>,
    val sessionOptions: List<ReportFilterOption>,
    val kaderOptions: List<ReportFilterOption>,
    val categoryOptions: List<ReportFilterOption> = emptyList(),
    val measurementExportRows: List<MeasurementExportRow> = emptyList(),
    val serviceExportRows: List<ServiceExportRow> = emptyList(),
    val visitExportRows: List<VisitExportRow> = emptyList(),
    val visitRecap: VisitRecapSnapshot? = null,
)
