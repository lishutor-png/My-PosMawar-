package com.example.core.model

enum class MenuId(val routeArg: String) {
    PESERTA("peserta"),
    PELAYANAN("pelayanan"),
    ANTREAN("antrean"),
    LAPORAN("laporan"),
    MANAJEMEN_DATA("manajemen_data"),
    PENGATURAN("pengaturan"),
    ;

    companion object {
        fun fromRouteArg(arg: String?): MenuId {
            return entries.firstOrNull { it.routeArg == arg } ?: PESERTA
        }
    }
}

data class DashboardMenuItem(
    val id: MenuId,
    val title: String,
    val shortDescription: String,
    val statusBadge: String,
    val plannedStage: String,
    val plannedFeatures: List<String>,
    val dataSafetyNotes: List<String>,
    val nativeRequirements: List<String>,
)
