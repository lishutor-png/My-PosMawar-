package com.example.core.examination

import com.example.core.auth.AuthorizationException
import com.example.core.auth.EffectivePermissionSnapshot
import com.example.core.auth.PosMawarPermission
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.ExaminationEntity
import java.util.Locale

data class ValidatedExaminationSections(
    val formGroup: ExaminationFormGroup,
    val complaintStatus: String,
    val complaintText: String?,
    val generalCondition: String?,
    val visibleObservationNote: String?,
    val kaderAdminNote: String?,
    val summaryNote: String?,
    val categorySpecific: CategorySpecificExamDetails,
    val clinicalFinding: String?,
    val professionalAssessment: String?,
    val followUpStatus: String?,
    val followUpPlan: String?,
    val needsAttentionFlag: Boolean,
    val workflowStatus: String,
    val recordedDangerSigns: List<RecordedDangerSign>,
    val referralStatus: String,
    val referralReason: String?,
    val referralDestination: String?,
    val hasKaderSectionChange: Boolean,
    val hasClinicalFindingChange: Boolean,
    val hasProfessionalAssessmentChange: Boolean,
    val hasFollowUpChange: Boolean,
    val hasClinicianDangerSignVerification: Boolean,
)

/**
 * Validator aturan domain Pemeriksaan Kesehatan (Tahap 7B-3).
 *
 * ATURAN MUTLAK:
 * - Memisahkan secara tegas wewenang Kader Posyandu (keluhan, pengamatan, catatan administratif)
 *   dan Tenaga Kesehatan berizin khusus (temuan klinis, konfirmasi tanda bahaya, penilaian profesional,
 *   saran tindak lanjut, serta rujukan).
 * - Tidak pernah menghitung atau menghasilkan diagnosis otomatis, klasifikasi status gizi, maupun resep/dosis obat.
 * - Tanda bahaya hanya boleh disimpan apabila terdaftar di [DangerSignRegistry] resmi terverifikasi.
 */
object ExaminationValidationEngine {

    const val FIELD_COMPLAINT_STATUS = "complaintStatus"
    const val FIELD_COMPLAINT_TEXT = "complaintText"
    const val FIELD_WORKFLOW_STATUS = "workflowStatus"
    const val FIELD_DANGER_SIGNS = "dangerSigns"
    const val FIELD_REFERRAL_REASON = "referralReason"
    const val FIELD_REFERRAL_DESTINATION = "referralDestination"

    fun checkAndValidate(
        categoryCode: String,
        payload: ExaminationInputPayload,
        actorPermissions: EffectivePermissionSnapshot,
        actorUserId: String,
        actorName: String,
        existingEntity: ExaminationEntity?,
        existingCategorySpecific: CategorySpecificExamDetails?,
        existingDangerSigns: List<RecordedDangerSign>,
        dangerSignRegistry: DangerSignRegistry,
        nowMs: Long,
    ): ValidatedExaminationSections {
        val formGroup = ExaminationFormGroup.fromParticipantCategory(categoryCode)
        val errors = linkedMapOf<String, String>()

        val cleanComplaintStatus = payload.complaintStatus.trim().uppercase(Locale.ROOT)
        if (!DatabaseConstants.ComplaintStatus.isValid(cleanComplaintStatus)) {
            errors[FIELD_COMPLAINT_STATUS] = "Status keluhan tidak valid."
        }
        val cleanComplaintText = cleanText(payload.complaintText)
        if (cleanComplaintStatus == DatabaseConstants.ComplaintStatus.HAS_COMPLAINT && cleanComplaintText == null) {
            errors[FIELD_COMPLAINT_TEXT] = "Jelaskan keluhan peserta bila memilih status 'Ada Keluhan'."
        }

        val cleanGeneralCondition = cleanText(payload.generalCondition)
        val cleanVisibleObs = cleanText(payload.visibleObservationNote)
        val cleanKaderAdmin = cleanText(payload.kaderAdminNote)
        val cleanSummary = cleanText(payload.summaryNote)
        val sanitizedCategorySpecific = sanitizeCategorySpecific(formGroup, payload.categorySpecific)

        val cleanClinicalFinding = cleanText(payload.clinicalFinding)
        val cleanAssessment = cleanText(payload.professionalAssessment)
        val cleanFollowUpStatus = cleanText(payload.followUpStatus)
        val cleanFollowUpPlan = cleanText(payload.followUpPlan)

        val cleanReferralReason = cleanText(payload.referralReason)
        val cleanReferralDestination = cleanText(payload.referralDestination)
        val requestedWorkflow = payload.workflowStatus?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        if (requestedWorkflow != null && !DatabaseConstants.ExaminationWorkflowStatus.isValid(requestedWorkflow)) {
            errors[FIELD_WORKFLOW_STATUS] = "Status pemeriksaan tidak valid."
        }

        val isReferralRequested = payload.referralRequested ||
            requestedWorkflow == DatabaseConstants.ExaminationWorkflowStatus.REFERRED
        if (isReferralRequested) {
            if (cleanReferralReason == null || cleanReferralReason.length < 3) {
                errors[FIELD_REFERRAL_REASON] = "Alasan rujukan wajib diisi minimal 3 karakter."
            }
            if (cleanReferralDestination == null || cleanReferralDestination.length < 3) {
                errors[FIELD_REFERRAL_DESTINATION] = "Tujuan rujukan (mis. Puskesmas/RS) wajib diisi minimal 3 karakter."
            }
        }

        val hasCanClinical = actorPermissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING)
        val hasCanAssessment = actorPermissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_PROFESSIONAL_ASSESSMENT)
        val hasCanFollowUp = actorPermissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_FOLLOW_UP)
        val hasCanObservation = actorPermissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_OBSERVATION)

        // Deteksi bagian mana yang diisi atau diubah oleh aktor
        val prevComplaintStatus = existingEntity?.complaintStatus ?: DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED
        val hasKaderSectionChange = if (existingEntity == null) {
            cleanComplaintStatus != DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED ||
                cleanComplaintText != null ||
                cleanGeneralCondition != null ||
                cleanVisibleObs != null ||
                cleanKaderAdmin != null ||
                cleanSummary != null ||
                hasAnyCategoryDetail(sanitizedCategorySpecific)
        } else if (!hasCanObservation) {
            (cleanComplaintStatus != DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED && cleanComplaintStatus != prevComplaintStatus) ||
                (cleanComplaintText != null && cleanComplaintText != cleanText(existingEntity.complaintText)) ||
                (cleanGeneralCondition != null && cleanGeneralCondition != cleanText(existingEntity.generalCondition)) ||
                (cleanVisibleObs != null && cleanVisibleObs != cleanText(existingEntity.visibleObservationNote)) ||
                (cleanKaderAdmin != null && cleanKaderAdmin != cleanText(existingEntity.kaderAdminNote)) ||
                (cleanSummary != null && cleanSummary != cleanText(existingEntity.summaryNote)) ||
                (hasAnyCategoryDetail(sanitizedCategorySpecific) && sanitizedCategorySpecific != (existingCategorySpecific ?: CategorySpecificExamDetails()))
        } else {
            cleanComplaintStatus != prevComplaintStatus ||
                cleanComplaintText != cleanText(existingEntity.complaintText) ||
                cleanGeneralCondition != cleanText(existingEntity.generalCondition) ||
                cleanVisibleObs != cleanText(existingEntity.visibleObservationNote) ||
                cleanKaderAdmin != cleanText(existingEntity.kaderAdminNote) ||
                cleanSummary != cleanText(existingEntity.summaryNote) ||
                sanitizedCategorySpecific != (existingCategorySpecific ?: CategorySpecificExamDetails())
        }

        val hasClinicalFindingChange = cleanClinicalFinding != cleanText(existingEntity?.clinicalFinding)
        val hasProfessionalAssessmentChange = cleanAssessment != cleanText(existingEntity?.professionalAssessment)
        val hasFollowUpChange = cleanFollowUpStatus != cleanText(existingEntity?.followUpStatus) ||
            cleanFollowUpPlan != cleanText(existingEntity?.followUpPlan) ||
            (isReferralRequested && existingEntity?.referralStatus != DatabaseConstants.ReferralStatus.REFERRED) ||
            cleanReferralReason != cleanText(existingEntity?.referralReason) ||
            cleanReferralDestination != cleanText(existingEntity?.referralDestination)

        // Validasi tanda bahaya terhadap registri pedoman resmi terverifikasi
        var hasClinicianVerificationRequest = false
        val resolvedDangerSigns = mutableListOf<RecordedDangerSign>()
        val seenCodes = HashSet<String>()
        for (item in payload.selectedDangerSigns) {
            val cleanCode = item.code.trim().uppercase(Locale.ROOT)
            if (cleanCode.isEmpty() || !seenCodes.add(cleanCode)) continue
            val catalogEntry = dangerSignRegistry.findVerifiedByCode(cleanCode, formGroup)
            if (catalogEntry == null || !catalogEntry.isVerifiedOfficialSource) {
                errors[FIELD_DANGER_SIGNS] =
                    "Tanda bahaya '$cleanCode' belum terdaftar dalam pedoman resmi terverifikasi untuk ${formGroup.displayLabel}."
                continue
            }
            val existingForCode = existingDangerSigns.firstOrNull { it.code.equals(cleanCode, ignoreCase = true) }
            val requestedRole = item.recordedByRoleType?.trim()?.uppercase(Locale.ROOT)
            if (requestedRole == ROLE_TYPE_TENAGA_KESEHATAN && !hasCanClinical) {
                throw AuthorizationException(
                    "PERMISSION_DENIED",
                    "Akses ditolak: Kader tidak berwenang memverifikasi tanda bahaya sebagai Tenaga Kesehatan.",
                )
            }
            val roleType = when {
                requestedRole == ROLE_TYPE_TENAGA_KESEHATAN -> {
                    hasClinicianVerificationRequest = true
                    ROLE_TYPE_TENAGA_KESEHATAN
                }
                existingForCode != null && !hasCanClinical -> existingForCode.recordedByRoleType
                hasCanClinical && requestedRole != ROLE_TYPE_KADER -> {
                    if (existingForCode?.recordedByRoleType != ROLE_TYPE_TENAGA_KESEHATAN) {
                        hasClinicianVerificationRequest = true
                    }
                    ROLE_TYPE_TENAGA_KESEHATAN
                }
                else -> ROLE_TYPE_KADER
            }
            if (existingForCode == null && roleType == ROLE_TYPE_KADER && !hasCanObservation) {
                throw AuthorizationException(
                    "PERMISSION_DENIED",
                    "Akses ditolak: akun Anda tidak memiliki izin mencatat tanda peringatan pengamatan kader.",
                )
            }
            resolvedDangerSigns += if (existingForCode != null && existingForCode.recordedByRoleType == roleType) {
                existingForCode
            } else {
                RecordedDangerSign(
                    code = catalogEntry.code,
                    label = catalogEntry.label,
                    formGroup = catalogEntry.formGroup,
                    sourceName = catalogEntry.sourceName,
                    guidelineVersion = catalogEntry.guidelineVersion,
                    effectiveDate = catalogEntry.effectiveDate,
                    verifiedOfficialSource = catalogEntry.isVerifiedOfficialSource,
                    recordedByUserId = actorUserId,
                    recordedByName = actorName,
                    recordedByRoleType = roleType,
                    recordedAt = nowMs,
                )
            }
        }

        // Penegakan ketat pemisahan wewenang Kader vs Tenaga Kesehatan
        if (hasKaderSectionChange && !hasCanObservation) {
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akses ditolak: akun Anda tidak memiliki izin '${PosMawarPermission.EXAMINATIONS_RECORD_OBSERVATION.label}'.",
            )
        }
        if (hasClinicalFindingChange && !hasCanClinical) {
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akses ditolak: pengisian temuan pemeriksaan klinis hanya untuk pengguna berizin Tenaga Kesehatan ('${PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING.code}').",
            )
        }
        if (hasProfessionalAssessmentChange && !hasCanAssessment) {
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akses ditolak: pengisian penilaian profesional hanya untuk pengguna berizin Tenaga Kesehatan ('${PosMawarPermission.EXAMINATIONS_RECORD_PROFESSIONAL_ASSESSMENT.code}').",
            )
        }
        if (hasFollowUpChange && !hasCanFollowUp) {
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akses ditolak: penetapan saran tindak lanjut dan rujukan hanya untuk pengguna berizin Tenaga Kesehatan ('${PosMawarPermission.EXAMINATIONS_RECORD_FOLLOW_UP.code}').",
            )
        }
        if (hasClinicianVerificationRequest && !hasCanClinical) {
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akses ditolak: verifikasi klinis tanda bahaya memerlukan izin '${PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING.code}'.",
            )
        }

        if (errors.isNotEmpty()) {
            throw ExaminationValidationException(
                code = "EXAMINATION_VALIDATION_ERROR",
                message = errors.values.first(),
                fieldErrors = errors,
            )
        }

        val hasAnyAttentionSignal = payload.needsAttentionFlag ||
            resolvedDangerSigns.isNotEmpty() ||
            cleanComplaintStatus == DatabaseConstants.ComplaintStatus.HAS_COMPLAINT ||
            cleanComplaintStatus == DatabaseConstants.ComplaintStatus.NEEDS_FURTHER_EXAM

        val finalWorkflowStatus = when {
            isReferralRequested -> DatabaseConstants.ExaminationWorkflowStatus.REFERRED
            requestedWorkflow != null -> requestedWorkflow
            cleanFollowUpPlan != null || cleanFollowUpStatus != null ->
                DatabaseConstants.ExaminationWorkflowStatus.NEEDS_FOLLOW_UP
            payload.needsAttentionFlag || resolvedDangerSigns.isNotEmpty() ||
                cleanComplaintStatus == DatabaseConstants.ComplaintStatus.NEEDS_FURTHER_EXAM ->
                DatabaseConstants.ExaminationWorkflowStatus.NEEDS_ATTENTION
            cleanComplaintStatus != DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED ||
                cleanGeneralCondition != null ||
                cleanVisibleObs != null ||
                cleanClinicalFinding != null ||
                cleanAssessment != null ->
                DatabaseConstants.ExaminationWorkflowStatus.EXAMINED
            else -> DatabaseConstants.ExaminationWorkflowStatus.NOT_EXAMINED
        }

        return ValidatedExaminationSections(
            formGroup = formGroup,
            complaintStatus = cleanComplaintStatus,
            complaintText = cleanComplaintText,
            generalCondition = cleanGeneralCondition,
            visibleObservationNote = cleanVisibleObs,
            kaderAdminNote = cleanKaderAdmin,
            summaryNote = cleanSummary,
            categorySpecific = sanitizedCategorySpecific,
            clinicalFinding = cleanClinicalFinding,
            professionalAssessment = cleanAssessment,
            followUpStatus = cleanFollowUpStatus,
            followUpPlan = cleanFollowUpPlan,
            needsAttentionFlag = hasAnyAttentionSignal,
            workflowStatus = finalWorkflowStatus,
            recordedDangerSigns = resolvedDangerSigns,
            referralStatus = if (isReferralRequested) {
                DatabaseConstants.ReferralStatus.REFERRED
            } else {
                existingEntity?.referralStatus ?: DatabaseConstants.ReferralStatus.NONE
            },
            referralReason = cleanReferralReason ?: cleanText(existingEntity?.referralReason),
            referralDestination = cleanReferralDestination ?: cleanText(existingEntity?.referralDestination),
            hasKaderSectionChange = hasKaderSectionChange,
            hasClinicalFindingChange = hasClinicalFindingChange,
            hasProfessionalAssessmentChange = hasProfessionalAssessmentChange,
            hasFollowUpChange = hasFollowUpChange,
            hasClinicianDangerSignVerification = hasClinicianVerificationRequest,
        )
    }

    private fun sanitizeCategorySpecific(
        formGroup: ExaminationFormGroup,
        raw: CategorySpecificExamDetails,
    ): CategorySpecificExamDetails {
        return when (formGroup) {
            ExaminationFormGroup.BAYI_BALITA -> CategorySpecificExamDetails(
                bayiBalita = raw.bayiBalita?.let {
                    BayiBalitaExamDetails(
                        appetiteStatus = cleanText(it.appetiteStatus),
                        activityStatus = cleanText(it.activityStatus),
                        developmentObservation = cleanText(it.developmentObservation),
                        additionalObservation = cleanText(it.additionalObservation),
                    )
                },
            )
            ExaminationFormGroup.IBU_HAMIL -> CategorySpecificExamDetails(
                ibuHamil = raw.ibuHamil?.let {
                    IbuHamilExamDetails(
                        pregnancyComplaintSummary = cleanText(it.pregnancyComplaintSummary),
                        fetalMovementNote = cleanText(it.fetalMovementNote),
                        maternalPregnancyNote = cleanText(it.maternalPregnancyNote),
                        nutritionSupportNote = cleanText(it.nutritionSupportNote),
                    )
                },
            )
            ExaminationFormGroup.IBU_NIFAS_MENYUSUI -> CategorySpecificExamDetails(
                ibuNifas = raw.ibuNifas?.let {
                    IbuNifasExamDetails(
                        postpartumRecoveryStatus = cleanText(it.postpartumRecoveryStatus),
                        breastfeedingStatus = cleanText(it.breastfeedingStatus),
                        postpartumComplaint = cleanText(it.postpartumComplaint),
                        lactationObservation = cleanText(it.lactationObservation),
                    )
                },
            )
            ExaminationFormGroup.LANSIA -> CategorySpecificExamDetails(
                lansia = raw.lansia?.let {
                    LansiaExamDetails(
                        dailyActivityStatus = cleanText(it.dailyActivityStatus),
                        mobilityObservation = cleanText(it.mobilityObservation),
                        chronicComplaintNote = cleanText(it.chronicComplaintNote),
                        elderlySupportNote = cleanText(it.elderlySupportNote),
                    )
                },
            )
        }
    }

    private fun hasAnyCategoryDetail(details: CategorySpecificExamDetails): Boolean {
        val b = details.bayiBalita
        if (b != null && listOf(b.appetiteStatus, b.activityStatus, b.developmentObservation, b.additionalObservation).any { it != null }) {
            return true
        }
        val h = details.ibuHamil
        if (h != null && listOf(h.pregnancyComplaintSummary, h.fetalMovementNote, h.maternalPregnancyNote, h.nutritionSupportNote).any { it != null }) {
            return true
        }
        val n = details.ibuNifas
        if (n != null && listOf(n.postpartumRecoveryStatus, n.breastfeedingStatus, n.postpartumComplaint, n.lactationObservation).any { it != null }) {
            return true
        }
        val l = details.lansia
        if (l != null && listOf(l.dailyActivityStatus, l.mobilityObservation, l.chronicComplaintNote, l.elderlySupportNote).any { it != null }) {
            return true
        }
        return false
    }

    fun cleanText(raw: String?): String? {
        return raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    const val ROLE_TYPE_KADER = "KADER"
    const val ROLE_TYPE_TENAGA_KESEHATAN = "TENAGA_KESEHATAN"
}
