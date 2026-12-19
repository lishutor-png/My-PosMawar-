package com.example.core.datatransfer

enum class DataFileFormat(
    val extension: String,
    val mimeType: String,
    val label: String,
) {
    XLSX(
        extension = "xlsx",
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        label = "Excel (.xlsx)",
    ),
    CSV(
        extension = "csv",
        mimeType = "text/csv",
        label = "CSV (.csv)",
    ),
}

data class SpreadsheetRow(
    val rowNumber: Int,
    val cells: List<String>,
)

data class SpreadsheetSheet(
    val name: String,
    val headers: List<String>,
    val rows: List<List<String>>,
)

data class ParsedSpreadsheet(
    val format: DataFileFormat,
    val sheetName: String,
    val headerRowNumber: Int,
    val headers: List<String>,
    val rows: List<SpreadsheetRow>,
)

object OfficialTemplateSpec {
    const val COL_NO_KK = "Nomor KK"
    const val COL_KEPALA_KELUARGA = "Nama kepala keluarga"
    const val COL_ALAMAT = "Alamat"
    const val COL_RT = "RT"
    const val COL_RW = "RW"
    const val COL_NAMA_PESERTA = "Nama peserta"
    const val COL_NIK = "NIK"
    const val COL_TANGGAL_LAHIR = "Tanggal lahir"
    const val COL_JENIS_KELAMIN = "Jenis kelamin"
    const val COL_TELEPON = "Nomor telepon"
    const val COL_NAMA_WALI = "Nama wali"
    const val COL_HUBUNGAN_WALI = "Hubungan dengan wali"
    const val COL_KATEGORI = "Kategori peserta"
    const val COL_CATATAN = "Catatan pendaftaran"

    val OFFICIAL_HEADERS: List<String> = listOf(
        COL_NO_KK,
        COL_KEPALA_KELUARGA,
        COL_ALAMAT,
        COL_RT,
        COL_RW,
        COL_NAMA_PESERTA,
        COL_NIK,
        COL_TANGGAL_LAHIR,
        COL_JENIS_KELAMIN,
        COL_TELEPON,
        COL_NAMA_WALI,
        COL_HUBUNGAN_WALI,
        COL_KATEGORI,
        COL_CATATAN,
    )

    val INSTRUCTION_HEADERS: List<String> = listOf(
        "Nama Kolom",
        "Wajib / Opsional",
        "Format & Aturan Pengisian",
        "Contoh Fiktif",
    )

    val INSTRUCTION_ROWS: List<List<String>> = listOf(
        listOf(COL_NO_KK, "Opsional", "Jika diisi harus tepat 16 digit angka tanpa huruf. Anggota satu keluarga memakai Nomor KK sama.", "3374990000000001"),
        listOf(COL_KEPALA_KELUARGA, "Wajib", "Nama lengkap kepala keluarga sesuai kartu keluarga.", "Contoh Keluarga Lestari"),
        listOf(COL_ALAMAT, "Wajib", "Alamat tempat tinggal di wilayah Posyandu Mawar Indah RW 04.", "Jl. Contoh Melati No. 99"),
        listOf(COL_RT, "Opsional", "Nomor RT (contoh: 01, 02, 03).", "01"),
        listOf(COL_RW, "Opsional", "Nomor RW (bawaan RW 04 Kelurahan Manyaran jika dikosongkan).", "RW 04"),
        listOf(COL_NAMA_PESERTA, "Wajib", "Nama lengkap peserta Posyandu.", "Rina Contoh"),
        listOf(COL_NIK, "Opsional", "Tidak wajib (misal bayi baru lahir). Jika diisi harus tepat 16 digit angka.", "3374991505950001"),
        listOf(COL_TANGGAL_LAHIR, "Wajib", "Format YYYY-MM-DD (disarankan) atau DD/MM/YYYY, tanggal kalender valid & tidak di masa depan.", "1995-05-15"),
        listOf(COL_JENIS_KELAMIN, "Wajib", "Pilih: P, Perempuan, L, atau Laki-laki.", "Perempuan"),
        listOf(COL_TELEPON, "Opsional", "Nomor telepon/WhatsApp aktif (8-15 digit, contoh 081200000001).", "081200000001"),
        listOf(COL_NAMA_WALI, "Opsional", "Nama pendamping/wali (dianjurkan untuk Bayi, Balita, atau Lansia).", "Rina Contoh"),
        listOf(COL_HUBUNGAN_WALI, "Opsional", "Hubungan wali dengan peserta (contoh: Ibu Kandung, Ayah, Anak, Keluarga).", "Ibu Kandung"),
        listOf(COL_KATEGORI, "Wajib", "Pilihan resmi: Ibu Hamil, Ibu Nifas dan Menyusui, Bayi, Balita, Lansia.", "Ibu Hamil"),
        listOf(COL_CATATAN, "Opsional", "Catatan pendaftaran tambahan non-medis bila diperlukan.", "Data contoh fiktif template"),
    )

    val FICTIONAL_EXAMPLE_ROWS: List<List<String>> = listOf(
        listOf(
            "3374990000000001",
            "Contoh Keluarga Lestari",
            "Jl. Contoh Melati No. 99",
            "01",
            "RW 04",
            "Rina Contoh",
            "3374991505950001",
            "1995-05-15",
            "Perempuan",
            "081200000001",
            "",
            "",
            "Ibu Hamil",
            "Contoh fiktif ibu hamil (hapus sebelum unggah data asli)",
        ),
        listOf(
            "3374990000000001",
            "Contoh Keluarga Lestari",
            "Jl. Contoh Melati No. 99",
            "01",
            "RW 04",
            "Bima Contoh",
            "",
            "2025-11-10",
            "Laki-laki",
            "081200000001",
            "Rina Contoh",
            "Ibu Kandung",
            "Bayi",
            "Contoh fiktif bayi tanpa NIK dengan wali ibu",
        ),
        listOf(
            "3374990000000002",
            "Contoh Keluarga Sentosa",
            "Jl. Contoh Kenanga No. 88",
            "02",
            "RW 04",
            "Karso Contoh",
            "3374990101580002",
            "1958-01-01",
            "Laki-laki",
            "081300000002",
            "Dian Contoh",
            "Anak Kandung",
            "Lansia",
            "Contoh fiktif peserta lansia dengan pendamping keluarga",
        ),
    )

    val CSV_COMMENT_INSTRUCTIONS: List<String> = listOf(
        "# TEMPLATE RESMI POSMAWAR - POSYANDU MAWAR INDAH (RW 04 KELURAHAN MANYARAN)",
        "# PETUNJUK PENGISIAN:",
        "# 1. Kolom wajib: Nama kepala keluarga, Alamat, Nama peserta, Tanggal lahir, Jenis kelamin, Kategori peserta.",
        "# 2. NIK dan Nomor KK bersifat opsional; jika diisi harus tepat 16 digit angka.",
        "# 3. Format Tanggal lahir: YYYY-MM-DD (contoh 2024-05-10) atau DD/MM/YYYY (contoh 10/05/2024).",
        "# 4. Pilihan Jenis kelamin: Perempuan / P / Laki-laki / L.",
        "# 5. Pilihan Kategori peserta: Ibu Hamil | Ibu Nifas dan Menyusui | Bayi | Balita | Lansia.",
        "# 6. Baris di bawah header adalah DATA CONTOH FIKTIF (bukan warga nyata). Hapus atau ganti sebelum import.",
    )
}
