package com.example.core.measurement

import com.example.core.model.ParticipantCategory
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.PregnancyEntity
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class MeasurementFormGroup {
    BAYI_BALITA,
    IBU_HAMIL,
    IBU_NIFAS_MENYUSUI,
    LANSIA,
    ;

    val displayLabel: String
        get() = when (this) {
            BAYI_BALITA -> "Bayi & Balita"
            IBU_HAMIL -> "Ibu Hamil"
            IBU_NIFAS_MENYUSUI -> "Ibu Nifas / Menyusui"
            LANSIA -> "Lansia"
        }

    companion object {
        fun fromParticipantCategory(categoryCode: String?): MeasurementFormGroup {
            return when (categoryCode?.trim()?.uppercase(Locale.ROOT)) {
                ParticipantCategory.BAYI.name,
                ParticipantCategory.BALITA.name,
                "BAYI_BALITA",
                -> BAYI_BALITA
                ParticipantCategory.IBU_HAMIL.name -> IBU_HAMIL
                ParticipantCategory.IBU_NIFAS_MENYUSUI.name -> IBU_NIFAS_MENYUSUI
                ParticipantCategory.LANSIA.name -> LANSIA
                else -> BAYI_BALITA
            }
        }
    }
}

sealed class DecimalParseResult {
    data object Blank : DecimalParseResult()
    data object InvalidFormat : DecimalParseResult()
    data class Parsed(val value: Double) : DecimalParseResult()
}

data class AgeCalculationResult(
    val years: Int,
    val remainingMonths: Int,
    val remainingDays: Int,
    val totalMonthsExact: Double,
    val displayText: String,
)

data class PregnancyReferenceInfo(
    val pregnancyOrder: Int,
    val hphtDate: String?,
    val estimatedDueDate: String?,
    val estimatedWeeksText: String?,
    val pregnancyStatus: String,
    val riskNote: String?,
)

data class TechnicalPlausibilityWarning(
    val fieldKey: String,
    val message: String,
)

data class MeasurementInputPayload(
    val weightInput: String = "",
    val heightOrLengthInput: String = "",
    val headCircumferenceInput: String = "",
    val heightMethod: String? = null,
    val measurementPosition: String? = null,
    val lilaInput: String = "",
    val bpSystolicInput: String = "",
    val bpDiastolicInput: String = "",
    val bloodGlucoseInput: String = "",
    val bloodGlucoseType: String? = null,
    val notes: String? = null,
    val confirmExtremeValues: Boolean = false,
)

data class ValidatedMeasurementValues(
    val formGroup: MeasurementFormGroup,
    val weightKg: Double,
    val lengthOrHeightCm: Double? = null,
    val heightMethod: String? = null,
    val measurementPosition: String? = null,
    val headCircumferenceCm: Double? = null,
    val lilaCm: Double? = null,
    val bpSystolicMmHg: Double? = null,
    val bpDiastolicMmHg: Double? = null,
    val bloodGlucoseMgDl: Double? = null,
    val bloodGlucoseType: String? = null,
    val notes: String? = null,
    val confirmExtremeAcknowledged: Boolean = false,
)

data class MeasurementValidationResult(
    val isValid: Boolean,
    val fieldErrors: Map<String, String> = emptyMap(),
    val technicalWarnings: List<TechnicalPlausibilityWarning> = emptyList(),
    val requiresExtremeConfirmation: Boolean = false,
    val parsedValues: ValidatedMeasurementValues? = null,
) {
    val firstErrorMessage: String?
        get() = fieldErrors.values.firstOrNull()
}

class MeasurementValidationException(
    val code: String,
    override val message: String,
    val fieldErrors: Map<String, String> = emptyMap(),
    val technicalWarnings: List<TechnicalPlausibilityWarning> = emptyList(),
) : IllegalArgumentException(message)

/**
 * Validator pengukuran teknis murni (Tahap 7B-2).
 *
 * ATURAN MUTLAK:
 * - Mendukung format desimal Indonesia (koma `,`) maupun titik (`.`), tanpa mengubah data kosong menjadi 0.
 * - Tidak pernah menyimpulkan diagnosis klinis (tidak ada stunting/wasting/underweight/hipertensi/diabetes).
 * - Peringatan rentang kewajaran teknis hanya meminta konfirmasi kader atas potensi salah ketik alat,
 *   bukan diagnosis medis.
 */
object MeasurementValidationEngine {
    private val DECIMAL_REGEX = Regex("^-?[0-9]+([.,][0-9]+)?$")
    private val INDONESIAN_LOCALE = Locale("id", "ID")

    const val FIELD_WEIGHT = "weight"
    const val FIELD_HEIGHT = "height"
    const val FIELD_HEIGHT_METHOD = "height_method"
    const val FIELD_POSITION = "measurement_position"
    const val FIELD_HEAD_CIRC = "head_circumference"
    const val FIELD_LILA = "lila"
    const val FIELD_BP_SYSTOLIC = "bp_systolic"
    const val FIELD_BP_DIASTOLIC = "bp_diastolic"
    const val FIELD_BLOOD_GLUCOSE = "blood_glucose"
    const val FIELD_BLOOD_GLUCOSE_TYPE = "blood_glucose_type"

    fun parseLocalizedDecimal(raw: String?): DecimalParseResult {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return DecimalParseResult.Blank
        val compact = cleaned.replace(" ", "")
        if (!DECIMAL_REGEX.matches(compact)) {
            return DecimalParseResult.InvalidFormat
        }
        val normalized = compact.replace(',', '.')
        val parsed = normalized.toDoubleOrNull()
        if (parsed == null || parsed.isNaN() || parsed.isInfinite()) {
            return DecimalParseResult.InvalidFormat
        }
        return DecimalParseResult.Parsed(parsed)
    }

    fun formatIndonesianDecimal(value: Double?, maxDecimals: Int = 2): String {
        if (value == null) return "-"
        val symbols = DecimalFormatSymbols(INDONESIAN_LOCALE).apply {
            decimalSeparator = ','
            groupingSeparator = '.'
        }
        val pattern = buildString {
            append("#,##0")
            if (maxDecimals > 0) {
                append('.')
                repeat(maxDecimals) { append('#') }
            }
        }
        return DecimalFormat(pattern, symbols).format(value)
    }

    fun formatInputEditableDecimal(value: Double?): String {
        if (value == null) return ""
        val symbols = DecimalFormatSymbols(INDONESIAN_LOCALE).apply {
            decimalSeparator = ','
        }
        return DecimalFormat("0.##", symbols).format(value)
    }

    fun calculateAgeAtDate(birthDateIso: String?, measuredAtEpochMs: Long): AgeCalculationResult? {
        val cleanBirth = birthDateIso?.trim().orEmpty()
        if (cleanBirth.isEmpty()) return null
        val birthDate = parseIsoDate(cleanBirth) ?: return null

        val birthCal = Calendar.getInstance().apply {
            time = birthDate
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val targetCal = Calendar.getInstance().apply {
            timeInMillis = measuredAtEpochMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (targetCal.before(birthCal)) return null

        var years = targetCal.get(Calendar.YEAR) - birthCal.get(Calendar.YEAR)
        var months = targetCal.get(Calendar.MONTH) - birthCal.get(Calendar.MONTH)
        var days = targetCal.get(Calendar.DAY_OF_MONTH) - birthCal.get(Calendar.DAY_OF_MONTH)

        if (days < 0) {
            months -= 1
            val prevMonthCal = (targetCal.clone() as Calendar).apply {
                add(Calendar.MONTH, -1)
            }
            days += prevMonthCal.getActualMaximum(Calendar.DAY_OF_MONTH)
        }
        if (months < 0) {
            years -= 1
            months += 12
        }

        val totalMonths = (years * 12) + months + (days / 30.4375)
        val totalMonthsRounded = kotlin.math.round(totalMonths * 10.0) / 10.0
        val wholeMonths = years * 12 + months

        val displayText = when {
            years >= 5 -> "$years tahun $months bulan"
            wholeMonths > 0 && days > 0 -> "$wholeMonths bulan $days hari"
            wholeMonths > 0 -> "$wholeMonths bulan"
            else -> "$days hari"
        }

        return AgeCalculationResult(
            years = years,
            remainingMonths = months,
            remainingDays = days,
            totalMonthsExact = totalMonthsRounded,
            displayText = displayText,
        )
    }

    fun calculatePregnancyReference(
        pregnancy: PregnancyEntity?,
        measuredAtEpochMs: Long,
    ): PregnancyReferenceInfo? {
        if (pregnancy == null) return null
        val hphtDate = pregnancy.hphtDate?.trim()?.takeIf { it.isNotEmpty() }
        val weeksText = if (hphtDate != null) {
            val hpht = parseIsoDate(hphtDate)
            if (hpht != null && measuredAtEpochMs >= hpht.time) {
                val diffDays = ((measuredAtEpochMs - hpht.time) / 86_400_000L).toInt()
                val weeks = diffDays / 7
                val remDays = diffDays % 7
                if (weeks in 0..45) {
                    if (remDays > 0) "$weeks minggu $remDays hari" else "$weeks minggu"
                } else {
                    null
                }
            } else {
                null
            }
        } else {
            null
        }
        return PregnancyReferenceInfo(
            pregnancyOrder = pregnancy.pregnancyOrder,
            hphtDate = hphtDate,
            estimatedDueDate = pregnancy.estimatedDueDate?.trim()?.takeIf { it.isNotEmpty() },
            estimatedWeeksText = weeksText,
            pregnancyStatus = pregnancy.pregnancyStatus,
            riskNote = pregnancy.riskNote?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    fun validate(
        categoryCode: String,
        payload: MeasurementInputPayload,
    ): MeasurementValidationResult {
        val group = MeasurementFormGroup.fromParticipantCategory(categoryCode)
        val errors = linkedMapOf<String, String>()
        val warnings = mutableListOf<TechnicalPlausibilityWarning>()

        // 1. Berat badan (wajib pada semua 4 kelompok sasaran)
        val weight = validateRequiredPositiveDecimal(
            raw = payload.weightInput,
            fieldKey = FIELD_WEIGHT,
            label = "Berat badan",
            errors = errors,
        )

        var lengthOrHeight: Double? = null
        var heightMethod: String? = null
        var position: String? = null
        var headCirc: Double? = null
        var lila: Double? = null
        var bpSystolic: Double? = null
        var bpDiastolic: Double? = null
        var bloodGlucose: Double? = null
        var bloodGlucoseType: String? = null

        when (group) {
            MeasurementFormGroup.BAYI_BALITA -> {
                lengthOrHeight = validateRequiredPositiveDecimal(
                    raw = payload.heightOrLengthInput,
                    fieldKey = FIELD_HEIGHT,
                    label = "Panjang / tinggi badan",
                    errors = errors,
                )
                headCirc = validateRequiredPositiveDecimal(
                    raw = payload.headCircumferenceInput,
                    fieldKey = FIELD_HEAD_CIRC,
                    label = "Lingkar kepala",
                    errors = errors,
                )
                val cleanMethod = payload.heightMethod?.trim()?.uppercase(Locale.ROOT).orEmpty()
                if (!DatabaseConstants.MeasurementHeightMethod.isValid(cleanMethod)) {
                    errors[FIELD_HEIGHT_METHOD] = "Pilih jenis pengukuran tinggi (Panjang Badan atau Tinggi Badan)."
                } else {
                    heightMethod = cleanMethod
                }
                val cleanPos = payload.measurementPosition?.trim()?.uppercase(Locale.ROOT)
                if (!cleanPos.isNullOrEmpty()) {
                    if (!DatabaseConstants.MeasurementPosition.isValid(cleanPos)) {
                        errors[FIELD_POSITION] = "Pilihan posisi pengukuran tidak valid."
                    } else {
                        position = cleanPos
                    }
                }

                // Rentang kewajaran teknis alat timbang/ukur bayi & balita (bukan diagnosis gizi)
                if (weight != null && (weight < 1.0 || weight > 45.0)) {
                    warnings += TechnicalPlausibilityWarning(
                        fieldKey = FIELD_WEIGHT,
                        message = "Berat badan ${formatIndonesianDecimal(weight)} kg di luar rentang teknis umum timbangan bayi/balita (1–45 kg). Periksa kembali dan konfirmasi jika benar.",
                    )
                }
                if (lengthOrHeight != null && (lengthOrHeight < 35.0 || lengthOrHeight > 140.0)) {
                    warnings += TechnicalPlausibilityWarning(
                        fieldKey = FIELD_HEIGHT,
                        message = "Panjang/tinggi ${formatIndonesianDecimal(lengthOrHeight)} cm di luar rentang teknis umum anak (35–140 cm). Periksa kembali dan konfirmasi jika benar.",
                    )
                }
                if (headCirc != null && (headCirc < 25.0 || headCirc > 65.0)) {
                    warnings += TechnicalPlausibilityWarning(
                        fieldKey = FIELD_HEAD_CIRC,
                        message = "Lingkar kepala ${formatIndonesianDecimal(headCirc)} cm di luar rentang teknis pita ukur (25–65 cm). Periksa kembali dan konfirmasi jika benar.",
                    )
                }
            }

            MeasurementFormGroup.IBU_HAMIL -> {
                lila = validateRequiredPositiveDecimal(
                    raw = payload.lilaInput,
                    fieldKey = FIELD_LILA,
                    label = "Lingkar lengan atas (LiLA)",
                    errors = errors,
                )

                if (weight != null && (weight < 30.0 || weight > 160.0)) {
                    warnings += TechnicalPlausibilityWarning(
                        fieldKey = FIELD_WEIGHT,
                        message = "Berat badan ${formatIndonesianDecimal(weight)} kg di luar rentang teknis umum dewasa (30–160 kg). Periksa kembali dan konfirmasi jika benar.",
                    )
                }
                if (lila != null && (lila < 14.0 || lila > 50.0)) {
                    warnings += TechnicalPlausibilityWarning(
                        fieldKey = FIELD_LILA,
                        message = "LiLA ${formatIndonesianDecimal(lila)} cm di luar rentang teknis pita LiLA (14–50 cm). Periksa kembali dan konfirmasi jika benar.",
                    )
                }
            }

            MeasurementFormGroup.IBU_NIFAS_MENYUSUI -> {
                if (weight != null && (weight < 30.0 || weight > 160.0)) {
                    warnings += TechnicalPlausibilityWarning(
                        fieldKey = FIELD_WEIGHT,
                        message = "Berat badan ${formatIndonesianDecimal(weight)} kg di luar rentang teknis umum dewasa (30–160 kg). Periksa kembali dan konfirmasi jika benar.",
                    )
                }
            }

            MeasurementFormGroup.LANSIA -> {
                lengthOrHeight = validateRequiredPositiveDecimal(
                    raw = payload.heightOrLengthInput,
                    fieldKey = FIELD_HEIGHT,
                    label = "Tinggi badan",
                    errors = errors,
                )
                heightMethod = DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN

                if (weight != null && (weight < 25.0 || weight > 180.0)) {
                    warnings += TechnicalPlausibilityWarning(
                        fieldKey = FIELD_WEIGHT,
                        message = "Berat badan ${formatIndonesianDecimal(weight)} kg di luar rentang teknis umum dewasa (25–180 kg). Periksa kembali dan konfirmasi jika benar.",
                    )
                }
                if (lengthOrHeight != null && (lengthOrHeight < 100.0 || lengthOrHeight > 220.0)) {
                    warnings += TechnicalPlausibilityWarning(
                        fieldKey = FIELD_HEIGHT,
                        message = "Tinggi badan ${formatIndonesianDecimal(lengthOrHeight)} cm di luar rentang teknis alat ukur tinggi dewasa (100–220 cm). Periksa kembali dan konfirmasi jika benar.",
                    )
                }

                // Pemeriksaan tambahan OPSIONAL 1: Tekanan darah (sistolik & diastolik wajib berpasangan jika diisi)
                val sysParse = parseLocalizedDecimal(payload.bpSystolicInput)
                val diaParse = parseLocalizedDecimal(payload.bpDiastolicInput)
                val sysFilled = sysParse !is DecimalParseResult.Blank
                val diaFilled = diaParse !is DecimalParseResult.Blank

                if (sysFilled != diaFilled) {
                    if (!sysFilled) {
                        errors[FIELD_BP_SYSTOLIC] = "Sistolik wajib diisi jika diastolik diisi (atau kosongkan keduanya bila tidak dilakukan)."
                    }
                    if (!diaFilled) {
                        errors[FIELD_BP_DIASTOLIC] = "Diastolik wajib diisi jika sistolik diisi (atau kosongkan keduanya bila tidak dilakukan)."
                    }
                } else if (sysFilled && diaFilled) {
                    val sysVal = validateOptionalPositiveDecimal(sysParse, FIELD_BP_SYSTOLIC, "Tekanan darah sistolik", errors)
                    val diaVal = validateOptionalPositiveDecimal(diaParse, FIELD_BP_DIASTOLIC, "Tekanan darah diastolik", errors)
                    bpSystolic = sysVal
                    bpDiastolic = diaVal
                    if (sysVal != null && diaVal != null) {
                        if (sysVal < 40.0 || sysVal > 300.0) {
                            warnings += TechnicalPlausibilityWarning(
                                fieldKey = FIELD_BP_SYSTOLIC,
                                message = "Angka sistolik ${formatIndonesianDecimal(sysVal, 0)} mmHg di luar rentang teknis alat tensi (40–300 mmHg). Periksa dan konfirmasi jika memang terbaca demikian.",
                            )
                        }
                        if (diaVal < 20.0 || diaVal > 200.0) {
                            warnings += TechnicalPlausibilityWarning(
                                fieldKey = FIELD_BP_DIASTOLIC,
                                message = "Angka diastolik ${formatIndonesianDecimal(diaVal, 0)} mmHg di luar rentang teknis alat tensi (20–200 mmHg). Periksa dan konfirmasi jika memang terbaca demikian.",
                            )
                        }
                        if (sysVal <= diaVal) {
                            warnings += TechnicalPlausibilityWarning(
                                fieldKey = FIELD_BP_SYSTOLIC,
                                message = "Nilai sistolik (${formatIndonesianDecimal(sysVal, 0)}) tidak lebih tinggi daripada diastolik (${formatIndonesianDecimal(diaVal, 0)}). Pastikan angka tidak tertukar.",
                            )
                        }
                    }
                }

                // Pemeriksaan tambahan OPSIONAL 2: Gula darah (nilai & jenis wajib berpasangan jika diisi)
                val glucoseParse = parseLocalizedDecimal(payload.bloodGlucoseInput)
                val glucoseFilled = glucoseParse !is DecimalParseResult.Blank
                val cleanGlucoseType = payload.bloodGlucoseType?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

                when {
                    glucoseFilled && cleanGlucoseType == null -> {
                        errors[FIELD_BLOOD_GLUCOSE_TYPE] = "Pilih jenis pemeriksaan gula darah (Puasa, Sewaktu, atau 2 Jam Setelah Makan)."
                    }
                    !glucoseFilled && cleanGlucoseType != null -> {
                        errors[FIELD_BLOOD_GLUCOSE] = "Isi nilai gula darah atau hapus pilihan jenis pemeriksaan jika tidak dilakukan."
                    }
                    glucoseFilled && cleanGlucoseType != null -> {
                        if (!DatabaseConstants.BloodGlucoseType.isValid(cleanGlucoseType)) {
                            errors[FIELD_BLOOD_GLUCOSE_TYPE] = "Jenis pemeriksaan gula darah tidak valid."
                        } else {
                            bloodGlucoseType = cleanGlucoseType
                        }
                        val gVal = validateOptionalPositiveDecimal(
                            parseResult = glucoseParse,
                            fieldKey = FIELD_BLOOD_GLUCOSE,
                            label = "Nilai gula darah",
                            errors = errors,
                        )
                        bloodGlucose = gVal
                        if (gVal != null && (gVal < 15.0 || gVal > 800.0)) {
                            warnings += TechnicalPlausibilityWarning(
                                fieldKey = FIELD_BLOOD_GLUCOSE,
                                message = "Angka gula darah ${formatIndonesianDecimal(gVal, 1)} mg/dL di luar rentang teknis pembacaan alat glukometer (15–800 mg/dL). Konfirmasi ulang jika angka memang benar.",
                            )
                        }
                    }
                }
            }
        }

        if (errors.isNotEmpty()) {
            return MeasurementValidationResult(
                isValid = false,
                fieldErrors = errors,
                technicalWarnings = warnings,
                requiresExtremeConfirmation = false,
                parsedValues = null,
            )
        }

        val cleanNotes = payload.notes?.trim()?.takeIf { it.isNotEmpty() }
        val parsed = ValidatedMeasurementValues(
            formGroup = group,
            weightKg = weight ?: 0.0,
            lengthOrHeightCm = lengthOrHeight,
            heightMethod = heightMethod,
            measurementPosition = position,
            headCircumferenceCm = headCirc,
            lilaCm = lila,
            bpSystolicMmHg = bpSystolic,
            bpDiastolicMmHg = bpDiastolic,
            bloodGlucoseMgDl = bloodGlucose,
            bloodGlucoseType = bloodGlucoseType,
            notes = cleanNotes,
            confirmExtremeAcknowledged = warnings.isNotEmpty() && payload.confirmExtremeValues,
        )

        val needsConfirm = warnings.isNotEmpty() && !payload.confirmExtremeValues
        return MeasurementValidationResult(
            isValid = !needsConfirm,
            fieldErrors = emptyMap(),
            technicalWarnings = warnings,
            requiresExtremeConfirmation = needsConfirm,
            parsedValues = parsed,
        )
    }

    private fun validateRequiredPositiveDecimal(
        raw: String?,
        fieldKey: String,
        label: String,
        errors: MutableMap<String, String>,
    ): Double? {
        return when (val res = parseLocalizedDecimal(raw)) {
            DecimalParseResult.Blank -> {
                errors[fieldKey] = "$label wajib diisi."
                null
            }
            DecimalParseResult.InvalidFormat -> {
                errors[fieldKey] = "Format angka $label tidak valid. Gunakan angka seperti 12,5 atau 12.5."
                null
            }
            is DecimalParseResult.Parsed -> {
                if (res.value <= 0.0) {
                    errors[fieldKey] = "$label harus lebih besar dari 0 dan tidak boleh negatif."
                    null
                } else {
                    roundTo2Decimals(res.value)
                }
            }
        }
    }

    private fun validateOptionalPositiveDecimal(
        parseResult: DecimalParseResult,
        fieldKey: String,
        label: String,
        errors: MutableMap<String, String>,
    ): Double? {
        return when (parseResult) {
            DecimalParseResult.Blank -> null
            DecimalParseResult.InvalidFormat -> {
                errors[fieldKey] = "Format angka $label tidak valid."
                null
            }
            is DecimalParseResult.Parsed -> {
                if (parseResult.value <= 0.0) {
                    errors[fieldKey] = "$label harus lebih besar dari 0 (kosongkan jika tidak dilakukan)."
                    null
                } else {
                    roundTo2Decimals(parseResult.value)
                }
            }
        }
    }

    private fun roundTo2Decimals(value: Double): Double =
        kotlin.math.round(value * 100.0) / 100.0

    private fun parseIsoDate(raw: String): Date? {
        val clean = raw.trim().take(10)
        if (!Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$").matches(clean)) return null
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                isLenient = false
            }.parse(clean)
        }.getOrNull()
    }

    fun formatDateIso(epochMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epochMs))
    }

    fun isWithinToday(epochMs: Long, nowMs: Long): Boolean =
        formatDateIso(epochMs) == formatDateIso(nowMs)

    fun isSameOrAfterDays(epochMs: Long, nowMs: Long, daysBack: Int): Boolean {
        val cutoff = nowMs - (daysBack.toLong() * 86_400_000L)
        return abs(nowMs - epochMs) >= 0L && epochMs >= cutoff
    }
}
