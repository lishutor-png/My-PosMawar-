package com.example.core.model

/**
 * Peran pengguna PosMawar untuk fondasi hak akses berbasis peran (Role-Based Access Control).
 */
enum class UserRole(
    val title: String,
    val badge: String,
    val accessSummary: String,
) {
    KETUA_POSYANDU(
        title = "Ketua Posyandu",
        badge = "Akses Penuh",
        accessSummary = "Pengawasan laporan bulanan, verifikasi data, manajemen peran kader, dan backup database.",
    ),
    ADMIN(
        title = "Admin Data",
        badge = "Kelola Master & Ekspor",
        accessSummary = "Pengelolaan daftar peserta, impor/ekspor Excel & CSV, serta audit riwayat perubahan data.",
    ),
    KADER(
        title = "Kader Pelayanan",
        badge = "Input Pelayanan",
        accessSummary = "Pencatatan antrean, penimbangan, dan kunjungan pelayanan 5 kelompok sasaran Posyandu.",
    ),
}

/**
 * Lima kelompok sasaran utama pelayanan Posyandu Mawar Indah.
 */
enum class ParticipantCategory(
    val title: String,
    val shortLabel: String,
    val description: String,
) {
    IBU_HAMIL(
        title = "Ibu Hamil",
        shortLabel = "Ibu Hamil",
        description = "Pemantauan kehamilan, berat badan, LILA, dan jadwal kontrol berkala.",
    ),
    IBU_NIFAS_MENYUSUI(
        title = "Ibu Nifas & Menyusui",
        shortLabel = "Nifas / Menyusui",
        description = "Pendampingan masa nifas, ASI eksklusif, vitamin, dan kesehatan ibu.",
    ),
    BAYI(
        title = "Bayi (0–11 Bulan)",
        shortLabel = "Bayi",
        description = "Pemantauan pertumbuhan awal, ASI, dan riwayat imunisasi dasar.",
    ),
    BALITA(
        title = "Balita (1–5 Tahun)",
        shortLabel = "Balita",
        description = "Penimbangan rutin, pengukuran tinggi badan, PMT, dan deteksi tumbuh kembang.",
    ),
    LANSIA(
        title = "Lansia",
        shortLabel = "Lansia",
        description = "Pemeriksaan tekanan darah, berat badan, dan pemantauan kesehatan usia lanjut.",
    ),
}

data class ParticipantSummaryItem(
    val category: ParticipantCategory,
    val demoCount: Int,
)

data class DataProtectionPrinciple(
    val number: Int,
    val title: String,
    val explanation: String,
)

data class PosyanduProfile(
    val appName: String,
    val institutionName: String,
    val regionName: String,
    val operationalNote: String,
    val networkPrinciple: String,
    val targetGroups: List<ParticipantCategory>,
    val userRoles: List<UserRole>,
    val protectionPrinciples: List<DataProtectionPrinciple>,
)
