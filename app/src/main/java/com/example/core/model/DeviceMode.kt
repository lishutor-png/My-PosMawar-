package com.example.core.model

/**
 * Peran perangkat dalam jaringan lokal Wi-Fi PosMawar (tanpa internet).
 * Pada Tahap 1, pemilihan mode bersifat rancangan awal / simulasi DEMO.
 */
enum class DeviceMode(
    val title: String,
    val shortBadge: String,
    val subtitle: String,
    val technicalSummary: String,
) {
    UNCONFIGURED(
        title = "Belum Dipilih",
        shortBadge = "BELUM DIATUR",
        subtitle = "Pilih peran perangkat sebagai Host atau Client pada halaman Mode Perangkat.",
        technicalSummary = "Mode perangkat belum dikonfigurasi. Tidak ada server atau koneksi lokal yang berjalan.",
    ),
    HOST(
        title = "Mode Host (Pusat Lokal)",
        shortBadge = "HOST • DEMO",
        subtitle = "Menyimpan database utama SQLite & menjalankan server REST lokal via Wi-Fi / Hotspot.",
        technicalSummary = "Rancangan native: SQLite + migrasi versi aman, Foreground Service agar server lokal tetap aktif, dan QR koneksi untuk perangkat kader.",
    ),
    CLIENT(
        title = "Mode Client (Perangkat Kader)",
        shortBadge = "CLIENT • DEMO",
        subtitle = "Terhubung ke HP Host melalui pemindaian QR koneksi Wi-Fi lokal.",
        technicalSummary = "Rancangan native: Cache lokal & antrean sinkronisasi saat sinyal Wi-Fi lokal terputus sementara.",
    ),
}

/**
 * Status koneksi perangkat yang ditampilkan di Dashboard Tahap 1.
 * Seluruh status aktif pada tahap ini ditandai sebagai DEMO karena server lokal & QR belum dibangun.
 */
enum class ConnectionStatus(
    val label: String,
    val detail: String,
    val isDemoSimulated: Boolean,
) {
    STANDBY_LOCAL(
        label = "Offline Lokal • Siap Diatur (DEMO)",
        detail = "Belum terhubung ke jaringan Posyandu. Pilih Mode Host atau Client untuk simulasi tampilan.",
        isDemoSimulated = true,
    ),
    HOST_DEMO_READY(
        label = "Simulasi Host Siaga Wi-Fi Lokal (DEMO)",
        detail = "Tahap 1 hanya menampilkan kerangka status. Server lokal & QR koneksi akan dibangun di tahap lanjutan.",
        isDemoSimulated = true,
    ),
    CLIENT_DEMO_READY(
        label = "Simulasi Client Menunggu QR Host (DEMO)",
        detail = "Tahap 1 hanya menampilkan kerangka status. Pemindaian QR & sinkronisasi lokal belum aktif.",
        isDemoSimulated = true,
    ),
}
