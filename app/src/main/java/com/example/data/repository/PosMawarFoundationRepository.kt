package com.example.data.repository

import com.example.core.model.DashboardMenuItem
import com.example.core.model.DataProtectionPrinciple
import com.example.core.model.MenuId
import com.example.core.model.ParticipantCategory
import com.example.core.model.ParticipantSummaryItem
import com.example.core.model.PosyanduProfile
import com.example.core.model.UserRole

/**
 * Kontrak data fondasi Tahap 1.
 * Pada tahap berikutnya akan dihubungkan ke SQLite/Room (Host) dan cache/antrean lokal (Client).
 */
interface PosMawarFoundationRepository {
    fun getPosyanduProfile(): PosyanduProfile
    fun getDemoParticipantSummaries(): List<ParticipantSummaryItem>
    fun getDashboardMenus(): List<DashboardMenuItem>
    fun getMenuDetail(menuId: MenuId): DashboardMenuItem
}

/**
 * Implementasi demonstrasi Tahap 1.
 * Seluruh angka ringkasan bersifat DEMO untuk memvalidasi tata letak UI tanpa data kesehatan sungguhan.
 */
class DemoPosMawarFoundationRepository : PosMawarFoundationRepository {

    private val profile = PosyanduProfile(
        appName = "PosMawar",
        institutionName = "Posyandu Mawar Indah",
        regionName = "RW 04, Kelurahan Manyaran",
        operationalNote = "Melayani warga RW 04 Kelurahan Manyaran secara bersama-sama oleh Ketua Posyandu, Admin, dan Kader melalui jaringan Wi-Fi lokal.",
        networkPrinciple = "Dirancang bekerja tanpa ketergantungan internet menggunakan 1 HP Host (server lokal + SQLite utama) dan beberapa HP Client melalui pemindaian QR Wi-Fi lokal.",
        targetGroups = ParticipantCategory.entries,
        userRoles = UserRole.entries,
        protectionPrinciples = listOf(
            DataProtectionPrinciple(1, "Data Tetap Tersimpan Saat Update", "Pembaruan versi aplikasi tidak menghapus catatan peserta maupun riwayat pelayanan."),
            DataProtectionPrinciple(2, "Database Tidak Dihapus Saat Upgrade", "Konfigurasi database melarang reset atau penghapusan otomatis ketika struktur berubah."),
            DataProtectionPrinciple(3, "Migrasi Versi Terstruktur", "Setiap perubahan skema tabel memakai migrasi versi eksplisit dan teruji."),
            DataProtectionPrinciple(4, "Mempertahankan Data Lama", "Seluruh catatan historis tetap utuh dan terbaca setelah proses migrasi."),
            DataProtectionPrinciple(5, "Backup & Restore Database", "Disediakan cadangan database terenkripsi/aman dan pemulihan saat ganti perangkat Host."),
            DataProtectionPrinciple(6, "Impor & Ekspor Excel / CSV", "Mendukung pertukaran data peserta dan rekap laporan dalam format Excel & CSV."),
            DataProtectionPrinciple(7, "Tanpa Hapus Permanen Data Penting", "Penghapusan memakai arsip/soft-delete agar data penting tidak hilang akibat salah sentuh."),
            DataProtectionPrinciple(8, "Riwayat Perubahan & Identitas Kader", "Setiap perubahan mencatat waktu dan identitas pengguna yang melakukan pengubahan."),
            DataProtectionPrinciple(9, "Hak Akses Berbasis Peran", "Pembatasan kewenangan jelas antara Ketua Posyandu, Admin, dan Kader."),
            DataProtectionPrinciple(10, "Perlindungan Data Pribadi & Kesehatan", "Data warga RW 04 diproses di jaringan lokal Posyandu dengan perlindungan privasi ketat."),
        ),
    )

    private val demoSummaries = listOf(
        ParticipantSummaryItem(ParticipantCategory.IBU_HAMIL, demoCount = 0),
        ParticipantSummaryItem(ParticipantCategory.IBU_NIFAS_MENYUSUI, demoCount = 0),
        ParticipantSummaryItem(ParticipantCategory.BAYI, demoCount = 0),
        ParticipantSummaryItem(ParticipantCategory.BALITA, demoCount = 0),
        ParticipantSummaryItem(ParticipantCategory.LANSIA, demoCount = 0),
    )

    private val menus = listOf(
        DashboardMenuItem(
            id = MenuId.PESERTA,
            title = "Peserta",
            shortDescription = "Data induk, keluarga & QR identitas",
            statusBadge = "AKTIF • TAHAP 3",
            plannedStage = "Tahap 3 — Manajemen Peserta, Keluarga & QR Identitas",
            plannedFeatures = listOf(
                "Pendaftaran & pencarian peserta (Ibu Hamil, Nifas/Menyusui, Bayi, Balita, Lansia).",
                "Pengelompokan status aktif, pindah wilayah, atau arsip (soft-delete).",
                "Riwayat perubahan biodata peserta beserta identitas kader pengubah.",
            ),
            dataSafetyNotes = listOf(
                "Tidak menggunakan penghapusan permanen untuk data peserta.",
                "Skema tabel SQLite dirancang dengan migrasi versi aman sejak awal.",
            ),
            nativeRequirements = listOf(
                "Android SQLite / Room Database pada perangkat Host dengan skema migrasi eksplisit.",
                "Cache lokal pada perangkat Client agar pencarian tetap cepat saat Wi-Fi padat.",
            ),
        ),
        DashboardMenuItem(
            id = MenuId.PELAYANAN,
            title = "Pelayanan",
            shortDescription = "Pencatatan pemeriksaan & kunjungan",
            statusBadge = "BELUM TERSEDIA",
            plannedStage = "Tahap 3 — Modul Pencatatan Pelayanan",
            plannedFeatures = listOf(
                "Formulir pelayanan sesuai 5 kelompok sasaran Posyandu Mawar Indah.",
                "Validasi input angka medis dan penyimpanan catatan kunjungan lokal.",
                "Pengiriman hasil pencatatan dari HP Kader (Client) ke HP Host via Wi-Fi lokal.",
            ),
            dataSafetyNotes = listOf(
                "Setiap pencatatan menyimpan timestamp dan ID kader/admin yang bertugas.",
                "Antrean sinkronisasi lokal mencegah kehilangan data bila koneksi Wi-Fi terputus.",
            ),
            nativeRequirements = listOf(
                "REST API lokal (Ktor/HTTP Server) pada Android Foreground Service di perangkat Host.",
                "Antrean sinkronisasi aman (WorkManager / queue SQLite) di perangkat Client.",
            ),
        ),
        DashboardMenuItem(
            id = MenuId.ANTREAN,
            title = "Antrean",
            shortDescription = "Alur meja pendaftaran hingga konseling",
            statusBadge = "BELUM TERSEDIA",
            plannedStage = "Tahap 3 — Antrean Meja Pelayanan Lokal",
            plannedFeatures = listOf(
                "Nomor antrean harian per sesi Posyandu Mawar Indah RW 04.",
                "Pemantauan status peserta antar meja (Pendaftaran, Pengukuran, Pencatatan, Penyuluhan).",
                "Pembaruan status langsung antar HP kader dalam satu jaringan Wi-Fi lokal.",
            ),
            dataSafetyNotes = listOf(
                "Status antrean terpisah dari data induk peserta agar riwayat kesehatan tetap bersih.",
            ),
            nativeRequirements = listOf(
                "Sinkronisasi status berkala atau event lokal melalui server REST di perangkat Host.",
            ),
        ),
        DashboardMenuItem(
            id = MenuId.LAPORAN,
            title = "Laporan",
            shortDescription = "Rekap bulanan RW 04 & ekspor",
            statusBadge = "BELUM TERSEDIA",
            plannedStage = "Tahap 4 — Rekapitulasi & Ekspor Dokumen",
            plannedFeatures = listOf(
                "Ringkasan kehadiran bulanan per kategori sasaran Posyandu Mawar Indah.",
                "Ekspor laporan ke format Excel (.xlsx) dan CSV untuk pelaporan kelurahan.",
                "Ringkasan siap cetak atau bagikan secara lokal.",
            ),
            dataSafetyNotes = listOf(
                "Ekspor hanya dapat dilakukan oleh peran berwenang (Ketua Posyandu / Admin).",
            ),
            nativeRequirements = listOf(
                "Penyimpanan berkas menggunakan Android Storage Access Framework (SAF) tanpa izin penyimpanan luas.",
            ),
        ),
        DashboardMenuItem(
            id = MenuId.MANAJEMEN_DATA,
            title = "Manajemen Data",
            shortDescription = "Import/Export Excel/CSV & Backup .posmawar",
            statusBadge = "AKTIF • TAHAP 4B",
            plannedStage = "Tahap 4A (Import/Export Excel & CSV) • Tahap 4B (Backup & Restore Terenkripsi)",
            plannedFeatures = listOf(
                "Template resmi, import dengan validasi & deteksi duplikasi, serta export Excel (.xlsx) & CSV (AKTIF).",
                "Backup penuh database Host terenkripsi AES-256-GCM (.posmawar), verifikasi integritas, & restore lintas perangkat (AKTIF).",
                "Riwayat import, export, backup, restore, serta log audit perubahan data (AKTIF).",
            ),
            dataSafetyNotes = listOf(
                "Import berjalan dalam transaksi database dengan validasi duplikasi dan konfirmasi eksplisit.",
                "Backup .posmawar dienkripsi AES-256-GCM + SHA-256, dilindungi kata sandi, dan membuat backup pengaman otomatis sebelum restore.",
                "Export Excel/CSV menyertakan peringatan data pribadi dan tidak mengekspor data pemeriksaan medis.",
            ),
            nativeRequirements = listOf(
                "Pemilih & penyimpan berkas via Android Storage Access Framework (SAF) serta Android Keystore untuk pengamanan lokal.",
            ),
        ),
        DashboardMenuItem(
            id = MenuId.PENGATURAN,
            title = "Pengaturan",
            shortDescription = "Server HTTPS Host, QR pairing & perangkat",
            statusBadge = "AKTIF • TAHAP 5B",
            plannedStage = "Tahap 5A (Server Lokal Host) • Tahap 5B (HTTPS TLS & Pairing QR AKTIF)",
            plannedFeatures = listOf(
                "Server HTTPS TLS Ktor Netty + Android Foreground Service (dataSync) pada HP Host (AKTIF).",
                "QR Undangan Pairing sekali pakai, persetujuan manual Host, & pencabutan akses instan (AKTIF).",
                "Autentikasi token terenkripsi & Certificate Pinning SHA-256 pada Client (AKTIF).",
            ),
            dataSafetyNotes = listOf(
                "Tahap 5B mewajibkan HTTPS TLS dengan Certificate Pinning tanpa fallback HTTP.",
                "Pencabutan akses perangkat tidak menghapus data peserta, keluarga, maupun catatan layanan.",
            ),
            nativeRequirements = listOf(
                "Ktor Netty HTTPS Server pada Android Foreground Service (dataSync) + OkHttp Certificate Pinning.",
                "AndroidKeyStore AES-256-GCM untuk sertifikat TLS Host serta token Client.",
            ),
        ),
    )

    override fun getPosyanduProfile(): PosyanduProfile = profile

    override fun getDemoParticipantSummaries(): List<ParticipantSummaryItem> = demoSummaries

    override fun getDashboardMenus(): List<DashboardMenuItem> = menus

    override fun getMenuDetail(menuId: MenuId): DashboardMenuItem {
        return menus.firstOrNull { it.id == menuId } ?: menus.first()
    }
}
