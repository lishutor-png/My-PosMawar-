package com.example.core.examination

import com.example.core.measurement.MeasurementRecordSummary
import com.example.core.measurement.PregnancyReferenceInfo
import com.example.core.model.ParticipantCategory
import com.example.core.visit.VisitDetailBundle
import com.example.core.visit.VisitLeaseSummary
import com.example.data.local.common.DatabaseConstants
import java.util.Locale

enum class ExaminationFormGroup {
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
        fun fromParticipantCategory(categoryCode: String?): ExaminationFormGroup {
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

data class BayiBalitaExamDetails(
    val appetiteStatus: String? = null,
    val activityStatus: String? = null,
    val developmentObservation: String? = null,
    val additionalObservation: String? = null,
)

data class IbuHamilExamDetails(
    val pregnancyComplaintSummary: String? = null,
    val fetalMovementNote: String? = null,
    val maternalPregnancyNote: String? = null,
    val nutritionSupportNote: String? = null,
)

data class IbuNifasExamDetails(
    val postpartumRecoveryStatus: String? = null,
    val breastfeedingStatus: String? = null,
    val postpartumComplaint: String? = null,
    val lactationObservation: String? = null,
)

data class LansiaExamDetails(
    val dailyActivityStatus: String? = null,
    val mobilityObservation: String? = null,
    val chronicComplaintNote: String? = null,
    val elderlySupportNote: String? = null,
)

data class CategorySpecificExamDetails(
    val bayiBalita: BayiBalitaExamDetails? = null,
    val ibuHamil: IbuHamilExamDetails? = null,
    val ibuNifas: IbuNifasExamDetails? = null,
    val lansia: LansiaExamDetails? = null,
)

data class ChildExamReference(
    val birthOrder: Int?,
    val birthWeightKg: Double?,
    val birthLengthCm: Double?,
    val deliveryType: String?,
    val motherName: String?,
)

data class MotherExamReference(
    val lastDeliveryDate: String?,
    val breastfeedingStatus: String?,
    val notes: String?,
)

data class ElderlyExamReference(
    val mobilityStatus: String?,
    val livingArrangement: String?,
    val medicalNotes: String?,
)

/**
 * Entri katalog tanda bahaya yang HANYA sah bila membawa metadata pedoman resmi terverifikasi
 * (sumber resmi Kemenkes RI / WHO, versi pedoman, dan tanggal berlaku).
 */
data class DangerSignCatalogEntry(
    val code: String,
    val formGroup: ExaminationFormGroup,
    val label: String,
    val description: String,
    val sourceName: String,
    val guidelineVersion: String,
    val effectiveDate: String,
    val isVerifiedOfficialSource: Boolean,
)

data class SelectedDangerSignInput(
    val code: String,
    val recordedByRoleType: String? = null,
)

data class RecordedDangerSign(
    val code: String,
    val label: String,
    val formGroup: ExaminationFormGroup,
    val sourceName: String,
    val guidelineVersion: String,
    val effectiveDate: String,
    val verifiedOfficialSource: Boolean,
    val recordedByUserId: String,
    val recordedByName: String,
    val recordedByRoleType: String,
    val recordedAt: Long,
)

data class CorrectionHistoryEntry(
    val correctedAt: Long,
    val correctedByUserId: String,
    val correctedByName: String,
    val deviceId: String?,
    val reason: String,
    val summary: String,
)

data class ExaminationInputPayload(
    val complaintStatus: String = DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED,
    val complaintText: String? = null,
    val generalCondition: String? = null,
    val visibleObservationNote: String? = null,
    val kaderAdminNote: String? = null,
    val summaryNote: String? = null,
    val categorySpecific: CategorySpecificExamDetails = CategorySpecificExamDetails(),
    val clinicalFinding: String? = null,
    val professionalAssessment: String? = null,
    val followUpStatus: String? = null,
    val followUpPlan: String? = null,
    val needsAttentionFlag: Boolean = false,
    val workflowStatus: String? = null,
    val selectedDangerSigns: List<SelectedDangerSignInput> = emptyList(),
    val referralRequested: Boolean = false,
    val referralReason: String? = null,
    val referralDestination: String? = null,
)

data class ExaminationFormContext(
    val visitId: String,
    val sessionId: String,
    val sessionCode: String,
    val sessionTitle: String,
    val sessionStatus: String,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val gender: String,
    val birthDate: String,
    val categoryAtVisit: String,
    val categoryLabel: String,
    val formGroup: ExaminationFormGroup,
    val ageDisplayText: String?,
    val pregnancyReference: PregnancyReferenceInfo?,
    val childReference: ChildExamReference?,
    val motherReference: MotherExamReference?,
    val elderlyReference: ElderlyExamReference?,
    val measurementReference: MeasurementRecordSummary?,
    val currentStage: String,
    val visitStatus: String,
    val actorUserId: String,
    val actorName: String,
    val actorRoleCode: String,
    val activeLease: VisitLeaseSummary?,
    val isLeaseOwnedByActor: Boolean,
    val canView: Boolean,
    val canCreate: Boolean,
    val canEdit: Boolean,
    val canRecordObservation: Boolean,
    val canRecordClinicalFinding: Boolean,
    val canRecordProfessionalAssessment: Boolean,
    val canRecordFollowUp: Boolean,
    val verifiedDangerSignCatalog: List<DangerSignCatalogEntry>,
    val dangerSignRegistryNotice: String,
    val existingRecord: ExaminationRecordSummary?,
    val hostCurrentTimeMs: Long,
)

data class ExaminationRecordSummary(
    val examinationId: String,
    val visitId: String,
    val sessionId: String,
    val sessionCode: String,
    val sessionTitle: String,
    val sessionDate: String,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val categoryAtExamination: String,
    val categoryLabel: String,
    val formGroup: ExaminationFormGroup,
    val examinedAt: Long,
    val recordedAt: Long,
    val recordedByUserId: String?,
    val recordedByName: String?,
    val deviceId: String?,
    val deviceName: String?,
    val workflowStatus: String,
    val workflowStatusLabel: String,
    val recordStatus: String,
    val recordStatusLabel: String,
    val version: Long,
    val complaintStatus: String,
    val complaintStatusLabel: String,
    val complaintText: String?,
    val generalCondition: String?,
    val visibleObservationNote: String?,
    val kaderAdminNote: String?,
    val summaryNote: String?,
    val categorySpecific: CategorySpecificExamDetails,
    val clinicalFinding: String?,
    val professionalAssessment: String?,
    val assessedAt: Long?,
    val assessedByUserId: String?,
    val assessedByName: String?,
    val followUpStatus: String?,
    val followUpPlan: String?,
    val needsAttentionFlag: Boolean,
    val dangerSigns: List<RecordedDangerSign>,
    val guidelineSourceName: String?,
    val guidelineVersion: String?,
    val guidelineEffectiveDate: String?,
    val referralStatus: String,
    val referralStatusLabel: String,
    val referralReason: String?,
    val referralDestination: String?,
    val referredByUserId: String?,
    val referredByName: String?,
    val referredAt: Long?,
    val measurementGroupIdRef: String?,
    val measurementReference: MeasurementRecordSummary?,
    val correctionReason: String?,
    val correctedAt: Long?,
    val correctedByName: String?,
    val correctionHistory: List<CorrectionHistoryEntry>,
    val primarySummaryLine: String,
)

data class ParticipantExaminationHistoryBundle(
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val currentCategory: String,
    val currentCategoryLabel: String,
    val gender: String,
    val birthDate: String,
    val records: List<ExaminationRecordSummary>,
)

data class SaveExaminationOutcome(
    val record: ExaminationRecordSummary,
    val visitDetail: VisitDetailBundle,
)

class ExaminationValidationException(
    val code: String,
    override val message: String,
    val fieldErrors: Map<String, String> = emptyMap(),
) : IllegalArgumentException(message)

/**
 * Registri pedoman tanda bahaya terverifikasi yang dapat dikonfigurasi pada Host.
 * Menolak entri yang tidak terverifikasi resmi atau tidak mencantumkan sumber, versi, dan tanggal berlaku.
 */
class DangerSignRegistry {
    private val lock = Any()
    private var entries: List<DangerSignCatalogEntry> = emptyList()

    fun getAllVerifiedEntries(formGroup: ExaminationFormGroup? = null): List<DangerSignCatalogEntry> = synchronized(lock) {
        if (formGroup == null) {
            entries.toList()
        } else {
            entries.filter { it.formGroup == formGroup }
        }
    }

    fun findVerifiedByCode(code: String, formGroup: ExaminationFormGroup? = null): DangerSignCatalogEntry? = synchronized(lock) {
        val clean = code.trim().uppercase(Locale.ROOT)
        entries.firstOrNull {
            it.code.equals(clean, ignoreCase = true) &&
                (formGroup == null || it.formGroup == formGroup)
        }
    }

    fun getStatusNotice(): String = synchronized(lock) {
        if (entries.isEmpty()) {
            EMPTY_REGISTRY_NOTICE
        } else {
            val first = entries.first()
            "Menggunakan daftar tanda bahaya resmi terverifikasi: ${first.sourceName} (${first.guidelineVersion}, berlaku ${first.effectiveDate})."
        }
    }

    fun configureVerifiedEntries(newEntries: List<DangerSignCatalogEntry>): List<DangerSignCatalogEntry> = synchronized(lock) {
        val seen = HashSet<String>()
        val validated = newEntries.map { entry ->
            val cleanCode = entry.code.trim().uppercase(Locale.ROOT)
            require(cleanCode.isNotEmpty()) { "Kode tanda bahaya wajib diisi." }
            require(entry.isVerifiedOfficialSource) {
                "Tanda bahaya '$cleanCode' ditolak: belum ditandai sebagai pedoman resmi terverifikasi."
            }
            val cleanLabel = entry.label.trim()
            val cleanDesc = entry.description.trim()
            val cleanSource = entry.sourceName.trim()
            val cleanVersion = entry.guidelineVersion.trim()
            val cleanDate = entry.effectiveDate.trim()
            require(cleanLabel.isNotEmpty()) { "Label tanda bahaya '$cleanCode' wajib diisi." }
            require(cleanSource.isNotEmpty() && cleanVersion.isNotEmpty() && cleanDate.isNotEmpty()) {
                "Sumber resmi, versi pedoman, dan tanggal berlaku wajib diisi untuk '$cleanCode'."
            }
            val key = "${entry.formGroup.name}::$cleanCode"
            require(seen.add(key)) { "Kode tanda bahaya duplikat '$cleanCode' pada kelompok ${entry.formGroup.displayLabel}." }
            entry.copy(
                code = cleanCode,
                label = cleanLabel,
                description = cleanDesc.ifEmpty { cleanLabel },
                sourceName = cleanSource,
                guidelineVersion = cleanVersion,
                effectiveDate = cleanDate,
                isVerifiedOfficialSource = true,
            )
        }
        entries = validated
        validated
    }

    fun clearForTesting() = synchronized(lock) {
        entries = emptyList()
    }

    companion object {
        const val EMPTY_REGISTRY_NOTICE =
            "Daftar tanda bahaya resmi Kemenkes RI / WHO belum dikonfigurasi pada Host ini. " +
                "Konfigurasikan pedoman resmi terverifikasi sebelum mencatat tanda bahaya terstandar."
    }
}
