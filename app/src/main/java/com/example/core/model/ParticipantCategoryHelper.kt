package com.example.core.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Input form khusus kehamilan saat kategori IBU_HAMIL dipilih.
 * Disimpan ke tabel `pregnancies` yang sudah ada tanpa menambah tabel duplikat.
 */
data class PregnancyFormInput(
    val pregnancyStatus: String = "AKTIF",
    val isHphtUnknown: Boolean = false,
    val hphtDate: String? = null,
    val manualEstimatedDueDate: String? = null,
    val manualGestationalAgeNote: String? = null,
    val dataSource: String? = null,
    val note: String? = null,
)

data class ParsedPregnancyNotes(
    val dataSource: String = "",
    val gestationalAgeNote: String = "",
    val note: String = "",
)

data class CalculatedAge(
    val years: Int,
    val totalMonths: Int,
    val daysRemainder: Int,
) {
    fun formatIndonesian(): String {
        return when {
            years >= 1 -> "$years tahun" + if (totalMonths % 12 > 0) " ${totalMonths % 12} bulan" else ""
            totalMonths >= 1 -> "$totalMonths bulan"
            else -> "$daysRemainder hari"
        }
    }
}

data class CategorySuggestion(
    val suggestedCategory: ParticipantCategory?,
    val needsExplicitChoice: Boolean,
    val reason: String,
    val allowedCategories: List<ParticipantCategory>,
)

data class GestationalAgeResult(
    val totalDays: Int,
    val weeks: Int,
    val days: Int,
    val isFutureHpht: Boolean = false,
    val isOutOfRange: Boolean = false,
) {
    val displayLabel: String
        get() = when {
            isFutureHpht -> "HPHT tidak boleh di masa depan"
            else -> "$weeks minggu $days hari"
        }
}

/**
 * Helper aman timezone (UTC Calendar) untuk tanggal lahir, saran kategori peserta,
 * serta kalkulasi HPHT -> HPL (+280 hari) dan usia kehamilan (minSdk 24 kompatibel).
 */
object ParticipantCategoryHelper {
    private val utcZone: TimeZone = TimeZone.getTimeZone("UTC")
    private val indonesiaLocale: Locale = Locale("id", "ID")
    private const val MILLIS_PER_DAY = 86_400_000L

    private const val PREFIX_SOURCE = "[SUMBER] "
    private const val PREFIX_UK_NOTE = "[UK_NAKES] "
    private const val PREFIX_NOTE = "[CATATAN] "

    private val indonesianMonths = arrayOf(
        "Januari", "Februari", "Maret", "April", "Mei", "Juni",
        "Juli", "Agustus", "September", "Oktober", "November", "Desember",
    )

    val PREGNANCY_STATUS_OPTIONS = listOf(
        "AKTIF" to "Aktif (Hamil)",
        "MELAHIRKAN" to "Sudah Melahirkan",
        "KEGUGURAN" to "Keguguran",
        "SELESAI" to "Selesai / Pindah",
    )

    fun todayIsoLocal(): String {
        val local = Calendar.getInstance()
        return String.format(
            Locale.ROOT,
            "%04d-%02d-%02d",
            local.get(Calendar.YEAR),
            local.get(Calendar.MONTH) + 1,
            local.get(Calendar.DAY_OF_MONTH),
        )
    }

    /**
     * Parses strict YYYY-MM-DD into a UTC midnight Calendar, returning null if invalid.
     */
    fun parseIsoDateUtc(isoDate: String?): Calendar? {
        val clean = isoDate?.trim() ?: return null
        if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(clean)) return null
        val parts = clean.split("-")
        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null

        val cal = Calendar.getInstance(utcZone).apply {
            isLenient = false
            clear()
            set(year, month - 1, day, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return try {
            // Trigger strict validation (e.g. rejects 2023-02-30)
            cal.timeInMillis
            if (cal.get(Calendar.YEAR) == year &&
                cal.get(Calendar.MONTH) == month - 1 &&
                cal.get(Calendar.DAY_OF_MONTH) == day
            ) {
                cal
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun formatMillisToIsoUtc(millis: Long): String {
        val cal = Calendar.getInstance(utcZone).apply {
            timeInMillis = millis
        }
        return String.format(
            Locale.ROOT,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    fun isoDateToUtcMillis(isoDate: String?): Long? {
        return parseIsoDateUtc(isoDate)?.timeInMillis
    }

    /**
     * Format penyimpanan YYYY-MM-DD menjadi tampilan Indonesia: "17 Agustus 2023".
     */
    fun formatIsoToIndonesianDisplay(isoDate: String?): String {
        val cal = parseIsoDateUtc(isoDate) ?: return if (isoDate.isNullOrBlank()) {
            "Belum diketahui"
        } else {
            isoDate.trim()
        }
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val monthIndex = cal.get(Calendar.MONTH).coerceIn(0, 11)
        val year = cal.get(Calendar.YEAR)
        return "$day ${indonesianMonths[monthIndex]} $year"
    }

    fun isFutureDate(isoDate: String?, referenceDateIso: String = todayIsoLocal()): Boolean {
        val target = parseIsoDateUtc(isoDate) ?: return false
        val reference = parseIsoDateUtc(referenceDateIso) ?: return false
        return target.timeInMillis > reference.timeInMillis
    }

    fun calculateAge(
        birthDateIso: String?,
        referenceDateIso: String = todayIsoLocal(),
    ): CalculatedAge? {
        val birth = parseIsoDateUtc(birthDateIso) ?: return null
        val ref = parseIsoDateUtc(referenceDateIso) ?: return null
        if (birth.timeInMillis > ref.timeInMillis) return null

        var years = ref.get(Calendar.YEAR) - birth.get(Calendar.YEAR)
        var months = ref.get(Calendar.MONTH) - birth.get(Calendar.MONTH)
        var days = ref.get(Calendar.DAY_OF_MONTH) - birth.get(Calendar.DAY_OF_MONTH)

        if (days < 0) {
            months -= 1
            val prevMonth = (ref.clone() as Calendar).apply {
                add(Calendar.MONTH, -1)
            }
            days += prevMonth.getActualMaximum(Calendar.DAY_OF_MONTH)
        }
        if (months < 0) {
            years -= 1
            months += 12
        }
        val totalMonths = (years * 12) + months
        return CalculatedAge(
            years = years.coerceAtLeast(0),
            totalMonths = totalMonths.coerceAtLeast(0),
            daysRemainder = days.coerceAtLeast(0),
        )
    }

    fun allowedCategoriesForGender(gender: String): List<ParticipantCategory> {
        val normalized = gender.trim().uppercase(Locale.ROOT)
        return if (normalized == "L") {
            ParticipantCategory.entries.filter {
                it != ParticipantCategory.IBU_HAMIL && it != ParticipantCategory.IBU_NIFAS_MENYUSUI
            }
        } else {
            ParticipantCategory.entries.toList()
        }
    }

    fun isCategoryAllowedForGender(category: ParticipantCategory, gender: String): Boolean {
        return category in allowedCategoriesForGender(gender)
    }

    /**
     * Memberikan saran kategori berdasarkan tanggal lahir dan jenis kelamin.
     * Tidak pernah otomatis menetapkan IBU_HAMIL atau IBU_NIFAS_MENYUSUI.
     */
    fun suggestCategory(
        birthDateIso: String?,
        gender: String,
        referenceDateIso: String = todayIsoLocal(),
    ): CategorySuggestion {
        val allowed = allowedCategoriesForGender(gender)
        val normalizedGender = gender.trim().uppercase(Locale.ROOT)
        if (birthDateIso.isNullOrBlank()) {
            return CategorySuggestion(
                suggestedCategory = null,
                needsExplicitChoice = true,
                reason = "Tanggal lahir belum diketahui — silakan pilih kategori peserta secara manual.",
                allowedCategories = allowed,
            )
        }
        val age = calculateAge(birthDateIso, referenceDateIso)
            ?: return CategorySuggestion(
                suggestedCategory = null,
                needsExplicitChoice = true,
                reason = "Tanggal lahir tidak valid atau berada di masa depan.",
                allowedCategories = allowed,
            )

        return when {
            age.totalMonths <= 11 -> CategorySuggestion(
                suggestedCategory = ParticipantCategory.BAYI,
                needsExplicitChoice = false,
                reason = "Usia ${age.formatIndonesian()} (0–11 bulan) — saran kategori Bayi.",
                allowedCategories = allowed,
            )
            age.years < 6 -> CategorySuggestion(
                suggestedCategory = ParticipantCategory.BALITA,
                needsExplicitChoice = false,
                reason = "Usia ${age.formatIndonesian()} (1–5 tahun) — saran kategori Balita.",
                allowedCategories = allowed,
            )
            age.years >= 60 -> CategorySuggestion(
                suggestedCategory = ParticipantCategory.LANSIA,
                needsExplicitChoice = false,
                reason = "Usia ${age.formatIndonesian()} (≥60 tahun) — saran kategori Lansia.",
                allowedCategories = allowed,
            )
            normalizedGender == "P" -> CategorySuggestion(
                suggestedCategory = null,
                needsExplicitChoice = true,
                reason = "Usia ${age.formatIndonesian()} (Perempuan) — pilih secara eksplisit apakah Ibu Hamil atau Ibu Nifas & Menyusui.",
                allowedCategories = allowed,
            )
            else -> CategorySuggestion(
                suggestedCategory = null,
                needsExplicitChoice = true,
                reason = "Usia ${age.formatIndonesian()} (Laki-laki) — kategori Ibu Hamil / Nifas tidak berlaku. Pastikan tanggal lahir & kategori sesuai.",
                allowedCategories = allowed,
            )
        }
    }

    /**
     * Menghitung HPL (perkiraan tanggal persalinan) = HPHT + 280 hari menggunakan kalender UTC.
     */
    fun calculateEddFromHpht(hphtIso: String?): String? {
        val hphtCal = parseIsoDateUtc(hphtIso) ?: return null
        val eddCal = (hphtCal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 280)
        }
        return String.format(
            Locale.ROOT,
            "%04d-%02d-%02d",
            eddCal.get(Calendar.YEAR),
            eddCal.get(Calendar.MONTH) + 1,
            eddCal.get(Calendar.DAY_OF_MONTH),
        )
    }

    /**
     * Menghitung usia kehamilan dalam minggu & hari dari HPHT ke tanggal acuan (UTC).
     */
    fun calculateGestationalAge(
        hphtIso: String?,
        referenceDateIso: String = todayIsoLocal(),
    ): GestationalAgeResult? {
        val hphtCal = parseIsoDateUtc(hphtIso) ?: return null
        val refCal = parseIsoDateUtc(referenceDateIso) ?: return null
        val diffDays = ((refCal.timeInMillis - hphtCal.timeInMillis) / MILLIS_PER_DAY).toInt()
        if (diffDays < 0) {
            return GestationalAgeResult(
                totalDays = diffDays,
                weeks = 0,
                days = 0,
                isFutureHpht = true,
                isOutOfRange = true,
            )
        }
        val weeks = diffDays / 7
        val days = diffDays % 7
        return GestationalAgeResult(
            totalDays = diffDays,
            weeks = weeks,
            days = days,
            isFutureHpht = false,
            isOutOfRange = weeks > 44,
        )
    }

    /**
     * Menyimpan metadata sumber data, catatan usia kehamilan nakes, dan catatan kehamilan
     * pada kolom `pregnancies.risk_note` yang sudah ada agar tidak mengubah skema database.
     */
    fun formatPregnancyRiskNote(
        dataSource: String?,
        gestationalAgeNote: String?,
        note: String?,
    ): String? {
        val lines = buildList {
            dataSource?.trim()?.takeIf { it.isNotEmpty() }?.let { add("$PREFIX_SOURCE$it") }
            gestationalAgeNote?.trim()?.takeIf { it.isNotEmpty() }?.let { add("$PREFIX_UK_NOTE$it") }
            note?.trim()?.takeIf { it.isNotEmpty() }?.let { add("$PREFIX_NOTE$it") }
        }
        return lines.joinToString("\n").takeIf { it.isNotEmpty() }
    }

    fun parsePregnancyRiskNote(raw: String?): ParsedPregnancyNotes {
        if (raw.isNullOrBlank()) return ParsedPregnancyNotes()
        var source = ""
        var ukNote = ""
        val generalNotes = mutableListOf<String>()
        raw.lines().forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith(PREFIX_SOURCE) -> source = trimmed.removePrefix(PREFIX_SOURCE).trim()
                trimmed.startsWith(PREFIX_UK_NOTE) -> ukNote = trimmed.removePrefix(PREFIX_UK_NOTE).trim()
                trimmed.startsWith(PREFIX_NOTE) -> generalNotes.add(trimmed.removePrefix(PREFIX_NOTE).trim())
                trimmed.isNotEmpty() -> generalNotes.add(trimmed)
            }
        }
        return ParsedPregnancyNotes(
            dataSource = source,
            gestationalAgeNote = ukNote,
            note = generalNotes.joinToString("\n"),
        )
    }

    fun formatTimestampIndonesian(epochMs: Long): String {
        return SimpleDateFormat("dd MMMM yyyy, HH:mm", indonesiaLocale).format(Date(epochMs))
    }
}
