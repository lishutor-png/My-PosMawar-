package com.example.core.followup

import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.FollowUpCategoryEntity
import com.example.data.local.host.entity.FollowUpEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ValidatedFollowUpCategory(
    val categoryCode: String,
    val categoryName: String,
    val description: String,
    val defaultActivityType: String,
    val sortOrder: Int,
    val isActive: Boolean,
)

data class ValidatedFollowUpCreate(
    val sourceType: String,
    val categoryCode: String,
    val activityType: String,
    val reason: String,
    val description: String?,
    val priority: String,
    val createdDate: String,
    val plannedDate: String?,
    val initialStatus: String,
    val notes: String?,
)

data class ValidatedFollowUpEdit(
    val categoryCode: String,
    val activityType: String,
    val reason: String,
    val description: String?,
    val priority: String,
    val plannedDate: String?,
    val notes: String?,
    val editNote: String?,
)

data class ValidatedReferralCreate(
    val referralReason: String,
    val basisFindings: String?,
    val destinationFacility: String,
    val referralDate: String,
    val documentNumber: String?,
    val documentNotes: String?,
)

object FollowUpValidationEngine {

    private val ISO_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private const val MIN_VALID_YEAR = 2020
    private const val MAX_VALID_YEAR = 2100

    fun formatDateIso(epochMillis: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }
        return fmt.format(Date(epochMillis))
    }

    fun isValidCalendarDate(dateStr: String): Boolean {
        val clean = dateStr.trim()
        if (!ISO_DATE_REGEX.matches(clean)) return false
        val parts = clean.split("-")
        val year = parts[0].toIntOrNull() ?: return false
        if (year !in MIN_VALID_YEAR..MAX_VALID_YEAR) return false
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
        }
        return runCatching {
            val parsed = sdf.parse(clean) ?: return@runCatching false
            sdf.format(parsed) == clean
        }.getOrDefault(false)
    }

    fun validatePlannedDate(
        rawPlannedDate: String?,
        referenceCreatedDate: String,
    ): String? {
        val clean = rawPlannedDate?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!isValidCalendarDate(clean)) {
            throw FollowUpValidationException(
                code = "INVALID_PLANNED_DATE",
                message = "Rencana tanggal tindak lanjut harus berformat YYYY-MM-DD yang valid.",
                fieldErrors = mapOf("plannedDate" to "Gunakan tanggal kalender YYYY-MM-DD yang valid (tahun $MIN_VALID_YEAR–$MAX_VALID_YEAR)."),
            )
        }
        if (clean < referenceCreatedDate) {
            throw FollowUpValidationException(
                code = "PLANNED_DATE_BEFORE_CREATED_DATE",
                message = "Rencana tanggal tindak lanjut ($clean) tidak boleh sebelum tanggal dibuat ($referenceCreatedDate).",
                fieldErrors = mapOf("plannedDate" to "Tanggal rencana tidak boleh lebih awal dari $referenceCreatedDate."),
            )
        }
        val maxFutureDate = addYearsIso(referenceCreatedDate, 2)
        if (clean > maxFutureDate) {
            throw FollowUpValidationException(
                code = "PLANNED_DATE_TOO_FAR",
                message = "Rencana tanggal tindak lanjut ($clean) terlalu jauh ke depan (maksimal 2 tahun).",
                fieldErrors = mapOf("plannedDate" to "Tanggal rencana maksimal sampai $maxFutureDate."),
            )
        }
        return clean
    }

    fun validateReferralDate(rawDate: String): String {
        val clean = rawDate.trim()
        if (!isValidCalendarDate(clean)) {
            throw FollowUpValidationException(
                code = "INVALID_REFERRAL_DATE",
                message = "Tanggal rujukan wajib berformat YYYY-MM-DD yang valid.",
                fieldErrors = mapOf("referralDate" to "Tanggal rujukan tidak valid (gunakan YYYY-MM-DD)."),
            )
        }
        return clean
    }

    fun validateCategoryPayload(payload: FollowUpCategoryUpsertPayload): ValidatedFollowUpCategory {
        val errors = linkedMapOf<String, String>()
        val cleanCode = payload.categoryCode.trim()
            .uppercase(Locale.ROOT)
            .replace(Regex("[^A-Z0-9_]+"), "_")
            .trim('_')
        if (cleanCode.length < 3) {
            errors["categoryCode"] = "Kode kategori minimal 3 karakter."
        }
        val cleanName = payload.categoryName.trim()
        if (cleanName.length < 3) {
            errors["categoryName"] = "Nama kategori tindak lanjut minimal 3 karakter."
        }
        val cleanDesc = payload.description.trim()
        if (cleanDesc.length < 3) {
            errors["description"] = "Deskripsi kategori minimal 3 karakter."
        }
        val cleanActivity = payload.defaultActivityType.trim().uppercase(Locale.ROOT)
        if (!DatabaseConstants.FollowUpActivityType.isValid(cleanActivity)) {
            errors["defaultActivityType"] = "Jenis aktivitas bawaan kategori tidak valid."
        }
        if (errors.isNotEmpty()) {
            throw FollowUpValidationException(
                code = "INVALID_FOLLOW_UP_CATEGORY",
                message = errors.values.first(),
                fieldErrors = errors,
            )
        }
        return ValidatedFollowUpCategory(
            categoryCode = cleanCode,
            categoryName = cleanName,
            description = cleanDesc,
            defaultActivityType = cleanActivity,
            sortOrder = payload.sortOrder.coerceIn(1, 9999),
            isActive = payload.isActive,
        )
    }

    fun validateCreateFollowUp(
        payload: FollowUpCreatePayload,
        category: FollowUpCategoryEntity?,
        createdDate: String,
    ): ValidatedFollowUpCreate {
        val errors = linkedMapOf<String, String>()
        val sourceType = payload.sourceType.trim().uppercase(Locale.ROOT)
        if (!DatabaseConstants.FollowUpSourceType.isValid(sourceType)) {
            errors["sourceType"] = "Sumber tindak lanjut tidak valid."
        }
        if (category == null || !category.isActive) {
            errors["categoryCode"] = "Kategori tindak lanjut tidak ditemukan atau tidak aktif."
        }
        val cleanReason = payload.reason.trim()
        if (cleanReason.length < 3) {
            errors["reason"] = "Alasan tindak lanjut wajib diisi (minimal 3 karakter)."
        }
        val cleanPriority = payload.priority.trim().uppercase(Locale.ROOT)
        if (!DatabaseConstants.FollowUpPriority.isValid(cleanPriority)) {
            errors["priority"] = "Prioritas harus NORMAL, PRIORITAS, atau SEGERA."
        }
        val resolvedActivity = payload.activityType?.trim()?.uppercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }
            ?: category?.defaultActivityType
            ?: DatabaseConstants.FollowUpActivityType.OTHER
        if (!DatabaseConstants.FollowUpActivityType.isValid(resolvedActivity)) {
            errors["activityType"] = "Jenis kegiatan tindak lanjut tidak valid."
        }
        if (errors.isNotEmpty()) {
            throw FollowUpValidationException(
                code = "INVALID_FOLLOW_UP_INPUT",
                message = errors.values.first(),
                fieldErrors = errors,
            )
        }
        val validatedPlanned = validatePlannedDate(payload.plannedDate, createdDate)
        val initialStatus = if (validatedPlanned != null) {
            DatabaseConstants.FollowUpStatus.SCHEDULED
        } else {
            DatabaseConstants.FollowUpStatus.OPEN
        }
        return ValidatedFollowUpCreate(
            sourceType = sourceType,
            categoryCode = category!!.categoryCode,
            activityType = resolvedActivity,
            reason = cleanReason,
            description = payload.description?.trim()?.takeIf { it.isNotEmpty() },
            priority = cleanPriority,
            createdDate = createdDate,
            plannedDate = validatedPlanned,
            initialStatus = initialStatus,
            notes = payload.notes?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    fun validateEditFollowUp(
        existing: FollowUpEntity,
        payload: FollowUpEditPayload,
        category: FollowUpCategoryEntity?,
    ): ValidatedFollowUpEdit {
        if (DatabaseConstants.FollowUpStatus.isTerminal(existing.status)) {
            throw FollowUpValidationException(
                code = "FOLLOW_UP_TERMINAL_LOCKED",
                message = "Tindak lanjut berstatus '${DatabaseConstants.FollowUpStatus.displayLabel(existing.status)}' sudah selesai/ditutup dan tidak dapat diubah.",
            )
        }
        val errors = linkedMapOf<String, String>()
        if (category == null || !category.isActive) {
            errors["categoryCode"] = "Kategori tindak lanjut tidak ditemukan atau tidak aktif."
        }
        val cleanReason = payload.reason.trim()
        if (cleanReason.length < 3) {
            errors["reason"] = "Alasan tindak lanjut wajib diisi (minimal 3 karakter)."
        }
        val cleanPriority = payload.priority.trim().uppercase(Locale.ROOT)
        if (!DatabaseConstants.FollowUpPriority.isValid(cleanPriority)) {
            errors["priority"] = "Prioritas harus NORMAL, PRIORITAS, atau SEGERA."
        }
        val resolvedActivity = payload.activityType?.trim()?.uppercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }
            ?: category?.defaultActivityType
            ?: existing.activityType
        if (!DatabaseConstants.FollowUpActivityType.isValid(resolvedActivity)) {
            errors["activityType"] = "Jenis kegiatan tindak lanjut tidak valid."
        }
        if (errors.isNotEmpty()) {
            throw FollowUpValidationException(
                code = "INVALID_FOLLOW_UP_EDIT",
                message = errors.values.first(),
                fieldErrors = errors,
            )
        }
        val validatedPlanned = validatePlannedDate(payload.plannedDate, existing.createdDate)
        return ValidatedFollowUpEdit(
            categoryCode = category!!.categoryCode,
            activityType = resolvedActivity,
            reason = cleanReason,
            description = payload.description?.trim()?.takeIf { it.isNotEmpty() },
            priority = cleanPriority,
            plannedDate = validatedPlanned,
            notes = payload.notes?.trim()?.takeIf { it.isNotEmpty() },
            editNote = payload.editNote?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    fun validateStatusTransition(
        currentStatus: String,
        targetStatus: String,
    ) {
        val from = currentStatus.trim().uppercase(Locale.ROOT)
        val to = targetStatus.trim().uppercase(Locale.ROOT)
        if (!DatabaseConstants.FollowUpStatus.isValid(to)) {
            throw FollowUpValidationException(
                code = "INVALID_FOLLOW_UP_STATUS",
                message = "Status tindak lanjut '$targetStatus' tidak dikenali.",
                fieldErrors = mapOf("newStatus" to "Status tindak lanjut tidak valid."),
            )
        }
        if (DatabaseConstants.FollowUpStatus.isTerminal(from)) {
            throw FollowUpValidationException(
                code = "FOLLOW_UP_TERMINAL_LOCKED",
                message = "Tindak lanjut sudah berada pada status akhir '${DatabaseConstants.FollowUpStatus.displayLabel(from)}' dan tidak dapat diubah lagi.",
            )
        }
    }

    fun validateCreateReferral(payload: ReferralCreatePayload): ValidatedReferralCreate {
        val errors = linkedMapOf<String, String>()
        val cleanReason = payload.referralReason.trim()
        if (cleanReason.length < 3) {
            errors["referralReason"] = "Alasan rujukan wajib diisi (minimal 3 karakter)."
        }
        val cleanDestination = payload.destinationFacility.trim()
        if (cleanDestination.length < 2) {
            errors["destinationFacility"] = "Fasilitas kesehatan tujuan wajib diisi secara manual oleh petugas."
        }
        if (errors.isNotEmpty()) {
            throw FollowUpValidationException(
                code = "INVALID_REFERRAL_INPUT",
                message = errors.values.first(),
                fieldErrors = errors,
            )
        }
        val cleanDate = validateReferralDate(payload.referralDate)
        return ValidatedReferralCreate(
            referralReason = cleanReason,
            basisFindings = payload.basisFindings?.trim()?.takeIf { it.isNotEmpty() },
            destinationFacility = cleanDestination,
            referralDate = cleanDate,
            documentNumber = payload.documentNumber?.trim()?.takeIf { it.isNotEmpty() },
            documentNotes = payload.documentNotes?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    fun computeAdministrativeWarnings(
        entity: FollowUpEntity,
        referenceDateIso: String,
    ): FollowUpWarningFlags {
        val activePending = DatabaseConstants.FollowUpStatus.isActivePending(entity.status)
        val isOverdue = activePending &&
            !entity.plannedDate.isNullOrBlank() &&
            entity.plannedDate < referenceDateIso
        val isUnassigned = activePending && entity.assignedToUserId.isNullOrBlank()
        val isUnfinished = activePending
        val isUrgentPriority = activePending && entity.priority == DatabaseConstants.FollowUpPriority.SEGERA

        val notices = buildList {
            if (isOverdue) {
                add("Peringatan Administratif: Rencana tanggal (${entity.plannedDate}) telah terlewati.")
            }
            if (isUrgentPriority) {
                add("Peringatan Administratif: Ditandai prioritas SEGERA oleh petugas berwenang.")
            }
            if (isUnassigned) {
                add("Peringatan Administratif: Belum ada kader/petugas penanggung jawab.")
            }
            if (entity.status == DatabaseConstants.FollowUpStatus.UNREACHABLE) {
                add("Peringatan Administratif: Peserta sempat tidak dapat dihubungi dan perlu penjadwalan ulang.")
            } else if (isUnfinished) {
                add("Peringatan Administratif: Tindak lanjut masih aktif dan belum selesai.")
            }
        }
        return FollowUpWarningFlags(
            isOverdue = isOverdue,
            isUnassigned = isUnassigned,
            isUnfinished = isUnfinished,
            isUrgentPriority = isUrgentPriority,
            administrativeNotices = notices,
        )
    }

    private fun addYearsIso(dateIso: String, years: Int): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
        }
        val date = sdf.parse(dateIso) ?: return dateIso
        val cal = Calendar.getInstance(Locale.US).apply {
            time = date
            add(Calendar.YEAR, years)
        }
        return sdf.format(cal.time)
    }
}
