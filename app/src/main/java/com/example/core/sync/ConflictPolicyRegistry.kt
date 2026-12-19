package com.example.core.sync

import com.example.core.auth.PosMawarPermission
import com.example.data.local.common.DatabaseConstants

/**
 * Registri kebijakan konflik domain PosMawar (Tahap 8D).
 *
 * Prinsip wajib:
 * - Tidak ada Last Write Wins (LWW) global atau keputusan otomatis berbasis jam perangkat Client.
 * - Identitas keluarga/peserta boleh auto-merge HANYA jika perubahan menyentuh kolom terpisah (disjoint)
 *   dan tidak membelah kelompok kolom terikat (`addressGroup`, `guardianGroup`).
 * - Data historis/klinis (pengukuran, pemeriksaan, layanan), tindak lanjut, rujukan, kunjungan selesai,
 *   dan sesi tertutup TIDAK BOLEH ditimpa otomatis atau diganti diam-diam: wajib koreksi resmi (`CREATE_CORRECTION`)
 *   atau penolakan/tinjauan Ketua Posyandu.
 */
object ConflictPolicyRegistry {

    const val GROUP_ADDRESS = "addressGroup"
    const val GROUP_GUARDIAN = "guardianGroup"

    private val FAMILY_RULE = ConflictDomainRule(
        entityType = DatabaseConstants.InboundSyncEntityType.FAMILY,
        displayLabel = "Data Keluarga",
        allowAutoMergeDisjoint = true,
        allowManualFieldResolution = true,
        allowAcceptClientChange = true,
        requiresCorrectionRecord = false,
        requiredResolvePermission = PosMawarPermission.CONFLICTS_RESOLVE.code,
        lockstepGroups = setOf(GROUP_ADDRESS),
        fieldSpecs = listOf(
            ConflictFieldSpec("address", "Alamat Rumah", fieldGroup = GROUP_ADDRESS, allowAutoMerge = true),
            ConflictFieldSpec("rt", "RT", fieldGroup = GROUP_ADDRESS, allowAutoMerge = true),
            ConflictFieldSpec("rw", "RW", fieldGroup = GROUP_ADDRESS, allowAutoMerge = true),
            ConflictFieldSpec("village", "Kelurahan / Desa", fieldGroup = GROUP_ADDRESS, allowAutoMerge = true),
            ConflictFieldSpec("notes", "Catatan Keluarga", fieldGroup = null, allowAutoMerge = true),
            ConflictFieldSpec("headOfFamilyName", "Kepala Keluarga", fieldGroup = null, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("familyCardNumber", "Nomor KK", fieldGroup = null, isSensitive = true, allowAutoMerge = false, editableOnManualResolution = false),
        ),
        immutableNotice = "Kolom alamat/RT/RW/kelurahan harus diputuskan sebagai satu paket agar wilayah tetap konsisten.",
    )

    private val PARTICIPANT_RULE = ConflictDomainRule(
        entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
        displayLabel = "Identitas Peserta",
        allowAutoMergeDisjoint = true,
        allowManualFieldResolution = true,
        allowAcceptClientChange = true,
        requiresCorrectionRecord = false,
        requiredResolvePermission = PosMawarPermission.CONFLICTS_RESOLVE.code,
        lockstepGroups = setOf(GROUP_GUARDIAN),
        fieldSpecs = listOf(
            ConflictFieldSpec("address", "Alamat Peserta", fieldGroup = null, allowAutoMerge = true),
            ConflictFieldSpec("guardianName", "Nama Wali / Pendamping", fieldGroup = GROUP_GUARDIAN, allowAutoMerge = true),
            ConflictFieldSpec("guardianRelationship", "Hubungan Wali", fieldGroup = GROUP_GUARDIAN, allowAutoMerge = true),
            ConflictFieldSpec("registrationNote", "Catatan Pendaftaran", fieldGroup = null, allowAutoMerge = true),
            ConflictFieldSpec("primaryCategory", "Kategori Sasaran", fieldGroup = null, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("status", "Status Peserta", fieldGroup = null, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("nikNormalized", "NIK Peserta", fieldGroup = null, isSensitive = true, allowAutoMerge = false, editableOnManualResolution = false),
        ),
        immutableNotice = "Nama wali dan hubungan wali dievaluasi berpasangan; NIK dan kategori klinis tidak dapat diubah lewat draf offline.",
    )

    private val CATEGORY_HISTORY_RULE = ConflictDomainRule(
        entityType = "PARTICIPANT_CATEGORY",
        displayLabel = "Riwayat Kategori Peserta",
        allowAutoMergeDisjoint = false,
        allowManualFieldResolution = false,
        allowAcceptClientChange = false,
        requiresCorrectionRecord = true,
        requiredResolvePermission = PosMawarPermission.CONFLICTS_RESOLVE_CLINICAL.code,
        immutableNotice = "Riwayat kategori peserta bersifat kronologis dan tidak boleh ditimpa otomatis.",
    )

    private val MEASUREMENT_RULE = ConflictDomainRule(
        entityType = "MEASUREMENT",
        displayLabel = "Data Pengukuran Klinis",
        allowAutoMergeDisjoint = false,
        allowManualFieldResolution = false,
        allowAcceptClientChange = false,
        requiresCorrectionRecord = true,
        requiredResolvePermission = PosMawarPermission.CONFLICTS_RESOLVE_CLINICAL.code,
        fieldSpecs = listOf(
            ConflictFieldSpec("measurementType", "Jenis Pengukuran", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("valueNumeric", "Nilai Pengukuran", isSensitive = true, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("valueText", "Catatan Nilai", isSensitive = true, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("notes", "Catatan Pengukuran", isSensitive = true, allowAutoMerge = false, editableOnManualResolution = false),
        ),
        immutableNotice = "Data pengukuran historis tidak pernah ditimpa diam-diam. Gunakan Catatan Koreksi Resmi oleh Ketua Posyandu.",
    )

    private val EXAMINATION_RULE = ConflictDomainRule(
        entityType = "EXAMINATION",
        displayLabel = "Data Pemeriksaan Kesehatan",
        allowAutoMergeDisjoint = false,
        allowManualFieldResolution = false,
        allowAcceptClientChange = false,
        requiresCorrectionRecord = true,
        requiredResolvePermission = PosMawarPermission.CONFLICTS_RESOLVE_CLINICAL.code,
        fieldSpecs = listOf(
            ConflictFieldSpec("workflowStatus", "Status Pemeriksaan", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("complaintStatus", "Status Keluhan", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("clinicalFinding", "Temuan Klinis", isSensitive = true, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("professionalAssessment", "Penilaian Nakes", isSensitive = true, allowAutoMerge = false, editableOnManualResolution = false),
        ),
        immutableNotice = "Catatan pemeriksaan dan tanda bahaya tidak dapat digabung otomatis. Hanya Ketua Posyandu yang dapat mengaudit koreksi resmi.",
    )

    private val SERVICE_RULE = ConflictDomainRule(
        entityType = "SERVICE",
        displayLabel = "Data Layanan Posyandu",
        allowAutoMergeDisjoint = false,
        allowManualFieldResolution = false,
        allowAcceptClientChange = false,
        requiresCorrectionRecord = true,
        requiredResolvePermission = PosMawarPermission.CONFLICTS_RESOLVE_CLINICAL.code,
        fieldSpecs = listOf(
            ConflictFieldSpec("serviceStatus", "Status Layanan", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("summaryNote", "Ringkasan Layanan", isSensitive = true, allowAutoMerge = false, editableOnManualResolution = false),
        ),
        immutableNotice = "Layanan/produk kesehatan tidak ditimpa otomatis. Gunakan koreksi resmi atau pertahankan versi Host.",
    )

    private val FOLLOW_UP_RULE = ConflictDomainRule(
        entityType = "FOLLOW_UP",
        displayLabel = "Tindak Lanjut Peserta",
        allowAutoMergeDisjoint = false,
        allowManualFieldResolution = false,
        allowAcceptClientChange = false,
        requiresCorrectionRecord = true,
        requiredResolvePermission = PosMawarPermission.CONFLICTS_RESOLVE_REFERRAL.code,
        fieldSpecs = listOf(
            ConflictFieldSpec("status", "Status Tindak Lanjut", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("priority", "Prioritas", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("completionResult", "Hasil Penyelesaian", isSensitive = true, allowAutoMerge = false, editableOnManualResolution = false),
        ),
        immutableNotice = "Konflik tindak lanjut memerlukan tinjauan Ketua Posyandu dan tidak boleh ditimpa otomatis.",
    )

    private val REFERRAL_RULE = ConflictDomainRule(
        entityType = "REFERRAL",
        displayLabel = "Rujukan Peserta",
        allowAutoMergeDisjoint = false,
        allowManualFieldResolution = false,
        allowAcceptClientChange = false,
        requiresCorrectionRecord = true,
        requiredResolvePermission = PosMawarPermission.CONFLICTS_RESOLVE_REFERRAL.code,
        fieldSpecs = listOf(
            ConflictFieldSpec("status", "Status Rujukan", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("destinationFacility", "Faskes Tujuan", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("referralReason", "Alasan Rujukan", isSensitive = true, allowAutoMerge = false, editableOnManualResolution = false),
        ),
        immutableNotice = "Pengesahan dan status rujukan dikontrol eksklusif oleh Ketua Posyandu.",
    )

    private val VISIT_RULE = ConflictDomainRule(
        entityType = "VISIT",
        displayLabel = "Kunjungan Posyandu",
        allowAutoMergeDisjoint = false,
        allowManualFieldResolution = false,
        allowAcceptClientChange = false,
        requiresCorrectionRecord = true,
        requiredResolvePermission = PosMawarPermission.CONFLICTS_RESOLVE_REFERRAL.code,
        fieldSpecs = listOf(
            ConflictFieldSpec("status", "Status Kunjungan", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("currentStage", "Tahap Kunjungan", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("completionDecision", "Keputusan Penyelesaian", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
        ),
        immutableNotice = "Kunjungan selesai tidak dapat ditimpa; tandai koreksi resmi untuk tinjauan.",
    )

    private val SESSION_RULE = ConflictDomainRule(
        entityType = DatabaseConstants.InboundSyncEntityType.SESSION,
        displayLabel = "Sesi Posyandu",
        allowAutoMergeDisjoint = false,
        allowManualFieldResolution = false,
        allowAcceptClientChange = false,
        requiresCorrectionRecord = true,
        requiredResolvePermission = PosMawarPermission.CONFLICTS_RESOLVE_REFERRAL.code,
        fieldSpecs = listOf(
            ConflictFieldSpec("status", "Status Sesi", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("title", "Judul Sesi", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("notes", "Catatan Sesi", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
        ),
        immutableNotice = "Sesi Posyandu yang sudah ditutup bersifat terkunci dan memerlukan peninjauan Ketua Posyandu.",
    )

    private val NOTE_RULE = ConflictDomainRule(
        entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
        displayLabel = "Catatan Operasional",
        allowAutoMergeDisjoint = false,
        allowManualFieldResolution = false,
        allowAcceptClientChange = false,
        requiresCorrectionRecord = false,
        requiredResolvePermission = PosMawarPermission.CONFLICTS_RESOLVE.code,
        fieldSpecs = listOf(
            ConflictFieldSpec("title", "Judul Catatan", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
            ConflictFieldSpec("note", "Isi Catatan", isSensitive = false, allowAutoMerge = false, editableOnManualResolution = false),
        ),
        immutableNotice = "Catatan operasional yang berbenturan aturan sesi harus ditinjau atau ditolak.",
    )

    fun normalizeEntityType(raw: String?): String = when (raw?.trim()?.uppercase()) {
        DatabaseConstants.InboundSyncEntityType.FAMILY, "FAMILIES" -> DatabaseConstants.InboundSyncEntityType.FAMILY
        DatabaseConstants.InboundSyncEntityType.PARTICIPANT, "PARTICIPANTS" -> DatabaseConstants.InboundSyncEntityType.PARTICIPANT
        DatabaseConstants.InboundSyncEntityType.SESSION, "POSYANDU_SESSIONS", "SESSIONS", "CLOSED_SESSION" -> DatabaseConstants.InboundSyncEntityType.SESSION
        "PARTICIPANT_CATEGORY", "CATEGORY_HISTORY" -> "PARTICIPANT_CATEGORY"
        "MEASUREMENT", "MEASUREMENTS" -> "MEASUREMENT"
        "EXAMINATION", "EXAMINATIONS" -> "EXAMINATION"
        "SERVICE", "SERVICES" -> "SERVICE"
        "FOLLOW_UP", "FOLLOW_UPS" -> "FOLLOW_UP"
        "REFERRAL", "REFERRALS" -> "REFERRAL"
        "VISIT", "VISITS" -> "VISIT"
        DefaultSyncPolicyRegistry.ENTITY_SESSION_NOTE, DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE ->
            DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE
        else -> raw?.trim()?.uppercase().orEmpty()
    }

    fun ruleFor(rawEntityType: String?): ConflictDomainRule {
        return when (normalizeEntityType(rawEntityType)) {
            DatabaseConstants.InboundSyncEntityType.FAMILY -> FAMILY_RULE
            DatabaseConstants.InboundSyncEntityType.PARTICIPANT -> PARTICIPANT_RULE
            "PARTICIPANT_CATEGORY" -> CATEGORY_HISTORY_RULE
            "MEASUREMENT" -> MEASUREMENT_RULE
            "EXAMINATION" -> EXAMINATION_RULE
            "SERVICE" -> SERVICE_RULE
            "FOLLOW_UP" -> FOLLOW_UP_RULE
            "REFERRAL" -> REFERRAL_RULE
            "VISIT" -> VISIT_RULE
            DatabaseConstants.InboundSyncEntityType.SESSION -> SESSION_RULE
            else -> NOTE_RULE
        }
    }

    fun isClinicalEntity(rawEntityType: String?): Boolean = normalizeEntityType(rawEntityType) in setOf(
        "PARTICIPANT_CATEGORY",
        "MEASUREMENT",
        "EXAMINATION",
        "SERVICE",
    )

    fun isReferralOrClosedDomainEntity(rawEntityType: String?): Boolean = normalizeEntityType(rawEntityType) in setOf(
        "FOLLOW_UP",
        "REFERRAL",
        "VISIT",
        DatabaseConstants.InboundSyncEntityType.SESSION,
    )

    fun isHistoricalImmutableEntity(rawEntityType: String?): Boolean =
        isClinicalEntity(rawEntityType) || isReferralOrClosedDomainEntity(rawEntityType)

    fun isStrategyAllowedForConflict(
        entityType: String,
        conflictType: String,
        strategy: String,
        autoMergeEligible: Boolean,
    ): Pair<Boolean, String?> {
        val rule = ruleFor(entityType)
        val normalizedStrategy = strategy.trim().uppercase()
        val normalizedConflictType = conflictType.trim().uppercase()

        if (!DatabaseConstants.ConflictResolutionStrategy.isValid(normalizedStrategy)) {
            return false to "Strategi penyelesaian '$strategy' tidak dikenal."
        }

        if (normalizedStrategy == DatabaseConstants.ConflictResolutionStrategy.DEFER_RESOLUTION ||
            normalizedStrategy == DatabaseConstants.ConflictResolutionStrategy.REJECT_MUTATION ||
            normalizedStrategy == DatabaseConstants.ConflictResolutionStrategy.ACCEPT_HOST_VERSION
        ) {
            return true to null
        }

        if (normalizedConflictType == DatabaseConstants.ConflictType.PERMISSION_CONFLICT) {
            return false to "Konflik izin akses hanya dapat diterima versi Host, ditolak, atau ditunda."
        }

        if (normalizedConflictType == DatabaseConstants.ConflictType.UPDATE_DELETE_CONFLICT ||
            normalizedConflictType == DatabaseConstants.ConflictType.DELETE_UPDATE_CONFLICT
        ) {
            if (normalizedStrategy == DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE ||
                normalizedStrategy == DatabaseConstants.ConflictResolutionStrategy.MANUAL_RESOLUTION
            ) {
                return false to "Konflik penghapusan/arsip tidak boleh digabung otomatis; pilih pertahankan Host, tolak, atau buat koreksi/pulihkan resmi."
            }
        }

        return when (normalizedStrategy) {
            DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE -> {
                if (!rule.allowAutoMergeDisjoint || !autoMergeEligible || isHistoricalImmutableEntity(entityType)) {
                    false to "Domain '${rule.displayLabel}' tidak memenuhi syarat penggabungan otomatis aman."
                } else {
                    true to null
                }
            }
            DatabaseConstants.ConflictResolutionStrategy.MANUAL_RESOLUTION -> {
                if (!rule.allowManualFieldResolution || isHistoricalImmutableEntity(entityType)) {
                    false to "Domain '${rule.displayLabel}' tidak mengizinkan penimpaan nilai per kolom secara langsung; gunakan Catatan Koreksi Resmi."
                } else {
                    true to null
                }
            }
            DatabaseConstants.ConflictResolutionStrategy.ACCEPT_CLIENT_CHANGE -> {
                if (!rule.allowAcceptClientChange ||
                    isHistoricalImmutableEntity(entityType) ||
                    normalizedConflictType == DatabaseConstants.ConflictType.HISTORICAL_DATA_CONFLICT ||
                    normalizedConflictType == DatabaseConstants.ConflictType.DOMAIN_RULE_CONFLICT ||
                    normalizedConflictType == DatabaseConstants.ConflictType.DEPENDENCY_CONFLICT
                ) {
                    false to "Perubahan Client tidak boleh langsung menimpa data historis/klinis atau data yang melanggar aturan domain; gunakan Catatan Koreksi Resmi atau pertahankan Host."
                } else {
                    true to null
                }
            }
            DatabaseConstants.ConflictResolutionStrategy.CREATE_CORRECTION -> {
                if (!rule.requiresCorrectionRecord) {
                    false to "Entitas '${rule.displayLabel}' diselesaikan dengan memilih kolom atau versi, bukan catatan koreksi historis."
                } else {
                    true to null
                }
            }
            else -> false to "Strategi tidak didukung."
        }
    }
}
