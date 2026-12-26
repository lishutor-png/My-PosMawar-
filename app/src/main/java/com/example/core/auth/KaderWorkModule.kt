package com.example.core.auth

/**
 * Lima peran/modul kerja utama Kader Posyandu (Revisi Tahap 9A).
 * Setiap modul dipetakan ketat ke permission nyata pada database Host (default-deny).
 */
enum class KaderWorkModule(
    val moduleKey: String,
    val title: String,
    val subtitle: String,
    val defaultRoleCode: String,
    val requiredAnyPermissions: Set<PosMawarPermission>,
) {
    PENDAFTARAN(
        moduleKey = "PENDAFTARAN",
        title = "Pendaftaran",
        subtitle = "Daftarkan peserta ke sesi aktif, pindai QR, dan cek data keluarga.",
        defaultRoleCode = PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
        requiredAnyPermissions = setOf(
            PosMawarPermission.VISITS_REGISTER,
            PosMawarPermission.PARTICIPANTS_CREATE,
            PosMawarPermission.FAMILIES_CREATE,
        ),
    ),
    PENGUKURAN(
        moduleKey = "PENGUKURAN",
        title = "Pengukuran",
        subtitle = "Catat berat, tinggi/panjang badan, LiLA, dan pengukuran dasar.",
        defaultRoleCode = PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
        requiredAnyPermissions = setOf(
            PosMawarPermission.MEASUREMENTS_CREATE,
            PosMawarPermission.MEASUREMENTS_VIEW,
        ),
    ),
    PEMERIKSAAN(
        moduleKey = "PEMERIKSAAN",
        title = "Pemeriksaan",
        subtitle = "Catat keluhan, pengamatan kader, dan pemeriksaan kunjungan.",
        defaultRoleCode = PosMawarRoleCatalog.ROLE_KADER_PEMERIKSAAN,
        requiredAnyPermissions = setOf(
            PosMawarPermission.EXAMINATIONS_CREATE,
            PosMawarPermission.EXAMINATIONS_VIEW,
        ),
    ),
    PELAYANAN(
        moduleKey = "PELAYANAN",
        title = "Pelayanan",
        subtitle = "Catat pelayanan Posyandu, edukasi, produk/PMT, dan penyelesaian.",
        defaultRoleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
        requiredAnyPermissions = setOf(
            PosMawarPermission.SERVICES_CREATE,
            PosMawarPermission.SERVICES_COMPLETE,
        ),
    ),
    TINDAK_LANJUT(
        moduleKey = "TINDAK_LANJUT",
        title = "Tindak Lanjut",
        subtitle = "Pantau kunjungan rumah, jadwal ulang, dan status rujukan peserta.",
        defaultRoleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
        requiredAnyPermissions = setOf(
            PosMawarPermission.FOLLOWUPS_VIEW,
            PosMawarPermission.REFERRALS_VIEW,
        ),
    );

    fun isAllowedBy(permissionCodes: Set<String>): Boolean {
        return requiredAnyPermissions.any { permissionCodes.contains(it.code) }
    }

    companion object {
        fun fromKey(raw: String?): KaderWorkModule? {
            val clean = raw?.trim()?.uppercase() ?: return null
            return entries.firstOrNull { it.moduleKey == clean }
        }
    }
}

data class AllowedKaderRoleOption(
    val moduleKey: String,
    val title: String,
    val subtitle: String,
    val roleCode: String,
    val roleDisplayName: String,
)
