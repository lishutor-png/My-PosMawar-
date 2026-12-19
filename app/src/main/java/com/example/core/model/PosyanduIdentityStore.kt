package com.example.core.model

import android.content.Context
import android.content.SharedPreferences

/**
 * Data identitas Posyandu yang dapat diperbarui dari Area Ketua Posyandu tanpa mengubah skema database.
 */
data class PosyanduIdentityData(
    val namaPosyandu: String = "Posyandu Mawar Indah",
    val alamat: String = "Lingkungan RW 04",
    val rt: String = "01–06",
    val rw: String = "RW 04",
    val kelurahan: String = "Kelurahan Manyaran",
    val kecamatan: String = "Kecamatan Semarang Barat",
    val namaPengelola: String = "Ketua Posyandu Mawar Indah",
    val kontakPengelola: String = "",
    val catatanOperasional: String = "Melayani 5 kelompok sasaran: Ibu Hamil, Ibu Nifas & Menyusui, Bayi, Balita, dan Lansia.",
) {
    val regionSummary: String
        get() = listOfNotNull(
            rw.trim().takeIf { it.isNotEmpty() },
            kelurahan.trim().takeIf { it.isNotEmpty() },
        ).joinToString(", ").ifEmpty { "Wilayah Posyandu" }

    val fullAddressSummary: String
        get() = buildList {
            if (alamat.isNotBlank()) add(alamat.trim())
            val rtRw = buildList {
                if (rt.isNotBlank()) add("RT ${rt.trim()}")
                if (rw.isNotBlank()) add(if (rw.trim().startsWith("RW", ignoreCase = true)) rw.trim() else "RW ${rw.trim()}")
            }.joinToString(" / ")
            if (rtRw.isNotBlank()) add(rtRw)
            if (kelurahan.isNotBlank()) add(kelurahan.trim())
            if (kecamatan.isNotBlank()) add(kecamatan.trim())
        }.joinToString(", ")
}

/**
 * Penyimpanan lokal preferensi identitas Posyandu agar perubahan dari UI Ketua tetap persisten.
 * Tidak menyimpan data peserta atau rahasia keamanan.
 */
class PosyanduIdentityStore(
    private val prefs: SharedPreferences,
) {
    fun load(): PosyanduIdentityData {
        val defaults = PosyanduIdentityData()
        return PosyanduIdentityData(
            namaPosyandu = prefs.getString(KEY_NAME, defaults.namaPosyandu).orEmpty().ifBlank { defaults.namaPosyandu },
            alamat = prefs.getString(KEY_ADDRESS, defaults.alamat).orEmpty(),
            rt = prefs.getString(KEY_RT, defaults.rt).orEmpty(),
            rw = prefs.getString(KEY_RW, defaults.rw).orEmpty(),
            kelurahan = prefs.getString(KEY_VILLAGE, defaults.kelurahan).orEmpty(),
            kecamatan = prefs.getString(KEY_DISTRICT, defaults.kecamatan).orEmpty(),
            namaPengelola = prefs.getString(KEY_MANAGER_NAME, defaults.namaPengelola).orEmpty(),
            kontakPengelola = prefs.getString(KEY_MANAGER_CONTACT, defaults.kontakPengelola).orEmpty(),
            catatanOperasional = prefs.getString(KEY_OPERATIONAL_NOTE, defaults.catatanOperasional).orEmpty(),
        )
    }

    fun save(data: PosyanduIdentityData): PosyanduIdentityData {
        val normalized = data.copy(
            namaPosyandu = data.namaPosyandu.trim().ifBlank { PosyanduIdentityData().namaPosyandu },
            alamat = data.alamat.trim(),
            rt = data.rt.trim(),
            rw = data.rw.trim(),
            kelurahan = data.kelurahan.trim(),
            kecamatan = data.kecamatan.trim(),
            namaPengelola = data.namaPengelola.trim(),
            kontakPengelola = data.kontakPengelola.trim(),
            catatanOperasional = data.catatanOperasional.trim(),
        )
        prefs.edit()
            .putString(KEY_NAME, normalized.namaPosyandu)
            .putString(KEY_ADDRESS, normalized.alamat)
            .putString(KEY_RT, normalized.rt)
            .putString(KEY_RW, normalized.rw)
            .putString(KEY_VILLAGE, normalized.kelurahan)
            .putString(KEY_DISTRICT, normalized.kecamatan)
            .putString(KEY_MANAGER_NAME, normalized.namaPengelola)
            .putString(KEY_MANAGER_CONTACT, normalized.kontakPengelola)
            .putString(KEY_OPERATIONAL_NOTE, normalized.catatanOperasional)
            .apply()
        return normalized
    }

    companion object {
        const val PREFS_NAME = "posmawar_posyandu_identity"
        private const val KEY_NAME = "nama_posyandu"
        private const val KEY_ADDRESS = "alamat"
        private const val KEY_RT = "rt"
        private const val KEY_RW = "rw"
        private const val KEY_VILLAGE = "kelurahan"
        private const val KEY_DISTRICT = "kecamatan"
        private const val KEY_MANAGER_NAME = "nama_pengelola"
        private const val KEY_MANAGER_CONTACT = "kontak_pengelola"
        private const val KEY_OPERATIONAL_NOTE = "catatan_operasional"

        fun fromContext(context: Context): PosyanduIdentityStore {
            return PosyanduIdentityStore(
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
            )
        }
    }
}
