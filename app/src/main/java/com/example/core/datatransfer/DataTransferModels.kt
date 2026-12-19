package com.example.core.datatransfer

import com.example.core.model.ParticipantCategory
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity

enum class DuplicateReason(val label: String) {
    SAME_NIK("NIK sama dengan peserta terdaftar"),
    SAME_NAME_AND_BIRTHDATE("Nama dan tanggal lahir sama"),
    SIMILAR_FAMILY_AND_IDENTITY("Kemiripan keluarga dan identitas peserta"),
}

enum class DuplicateResolution(val label: String) {
    PENDING_REVIEW("Perlu Tinjauan"),
    SKIP("Lewati Duplikat"),
    UPDATE_EXISTING("Perbarui Data Lama"),
}

data class ValidatedImportRecord(
    val rowNumber: Int,
    val familyCardNumber: String?,
    val headOfFamilyName: String,
    val address: String,
    val rt: String?,
    val rw: String,
    val fullName: String,
    val normalizedName: String,
    val nikNormalized: String?,
    val birthDate: String,
    val gender: String,
    val phoneNumber: String?,
    val guardianName: String?,
    val guardianRelationship: String?,
    val category: ParticipantCategory,
    val registrationNote: String?,
    val matchedFamilyId: String?,
)

data class DuplicateCandidate(
    val rowNumber: Int,
    val incoming: ValidatedImportRecord,
    val existingParticipant: ParticipantEntity,
    val existingFamily: FamilyEntity?,
    val existingPhone: String?,
    val reason: DuplicateReason,
    val similarityNote: String,
    val resolution: DuplicateResolution = DuplicateResolution.PENDING_REVIEW,
    val explicitUpdateConfirmed: Boolean = false,
)

data class ImportRowError(
    val rowNumber: Int,
    val participantLabel: String,
    val messages: List<String>,
)

data class ImportPreviewResult(
    val fileName: String,
    val format: DataFileFormat,
    val structureValid: Boolean,
    val structureError: String? = null,
    val totalRows: Int = 0,
    val validNewRows: List<ValidatedImportRecord> = emptyList(),
    val duplicateCandidates: List<DuplicateCandidate> = emptyList(),
    val rowErrors: List<ImportRowError> = emptyList(),
    val parsedAt: Long = System.currentTimeMillis(),
) {
    val validRowCount: Int
        get() = validNewRows.size + duplicateCandidates.size

    val invalidRowCount: Int
        get() = rowErrors.size

    val duplicateCount: Int
        get() = duplicateCandidates.size
}

data class ImportExecutionResult(
    val fileName: String,
    val format: DataFileFormat,
    val status: String,
    val totalRows: Int,
    val validRowsCount: Int,
    val invalidRowsCount: Int,
    val duplicateRowsCount: Int,
    val savedNewCount: Int,
    val updatedCount: Int,
    val skippedCount: Int,
    val rowErrors: List<ImportRowError>,
    val errorMessage: String? = null,
) {
    val totalPersistedCount: Int
        get() = savedNewCount + updatedCount
}

enum class ExportScope(val label: String, val description: String) {
    FAMILIES(
        label = "Data Keluarga",
        description = "Mengekspor daftar kepala keluarga, alamat, RT/RW, dan ringkasan jumlah anggota.",
    ),
    ALL_PARTICIPANTS(
        label = "Semua Peserta Aktif",
        description = "Mengekspor seluruh peserta aktif beserta tautan keluarga (tanpa data pemeriksaan medis).",
    ),
    BY_CATEGORY(
        label = "Peserta per Kategori",
        description = "Mengekspor peserta aktif berdasarkan kelompok sasaran yang dipilih.",
    ),
    BY_FAMILY(
        label = "Peserta per Keluarga",
        description = "Mengekspor anggota peserta aktif dari satu keluarga terpilih.",
    ),
}

enum class ExportColumn(
    val header: String,
    val isSensitive: Boolean,
    val forFamilies: Boolean,
    val forParticipants: Boolean,
    val defaultSelected: Boolean = true,
) {
    PARTICIPANT_CODE("Kode peserta", isSensitive = false, forFamilies = false, forParticipants = true),
    NO_KK(OfficialTemplateSpec.COL_NO_KK, isSensitive = true, forFamilies = true, forParticipants = true, defaultSelected = false),
    KEPALA_KELUARGA(OfficialTemplateSpec.COL_KEPALA_KELUARGA, isSensitive = false, forFamilies = true, forParticipants = true),
    ALAMAT(OfficialTemplateSpec.COL_ALAMAT, isSensitive = true, forFamilies = true, forParticipants = true),
    RT(OfficialTemplateSpec.COL_RT, isSensitive = false, forFamilies = true, forParticipants = true),
    RW(OfficialTemplateSpec.COL_RW, isSensitive = false, forFamilies = true, forParticipants = true),
    KELURAHAN("Kelurahan", isSensitive = false, forFamilies = true, forParticipants = false),
    JUMLAH_ANGGOTA("Jumlah anggota aktif", isSensitive = false, forFamilies = true, forParticipants = false),
    NAMA_PESERTA(OfficialTemplateSpec.COL_NAMA_PESERTA, isSensitive = false, forFamilies = false, forParticipants = true),
    NIK(OfficialTemplateSpec.COL_NIK, isSensitive = true, forFamilies = false, forParticipants = true, defaultSelected = false),
    TANGGAL_LAHIR(OfficialTemplateSpec.COL_TANGGAL_LAHIR, isSensitive = false, forFamilies = false, forParticipants = true),
    JENIS_KELAMIN(OfficialTemplateSpec.COL_JENIS_KELAMIN, isSensitive = false, forFamilies = false, forParticipants = true),
    TELEPON(OfficialTemplateSpec.COL_TELEPON, isSensitive = true, forFamilies = false, forParticipants = true, defaultSelected = false),
    NAMA_WALI(OfficialTemplateSpec.COL_NAMA_WALI, isSensitive = false, forFamilies = false, forParticipants = true),
    HUBUNGAN_WALI(OfficialTemplateSpec.COL_HUBUNGAN_WALI, isSensitive = false, forFamilies = false, forParticipants = true),
    KATEGORI(OfficialTemplateSpec.COL_KATEGORI, isSensitive = false, forFamilies = false, forParticipants = true),
    STATUS("Status peserta", isSensitive = false, forFamilies = false, forParticipants = true),
    CATATAN(OfficialTemplateSpec.COL_CATATAN, isSensitive = false, forFamilies = true, forParticipants = true);

    companion object {
        fun availableFor(scope: ExportScope): List<ExportColumn> {
            return entries.filter { col ->
                if (scope == ExportScope.FAMILIES) col.forFamilies else col.forParticipants
            }
        }
    }
}

data class ExportRequest(
    val scope: ExportScope,
    val format: DataFileFormat,
    val selectedColumns: List<ExportColumn>,
    val categoryFilter: ParticipantCategory? = null,
    val familyIdFilter: String? = null,
)

data class ExportPreparedFile(
    val bytes: ByteArray,
    val defaultFileName: String,
    val format: DataFileFormat,
    val scope: ExportScope,
    val filterSummary: String,
    val rowCount: Int,
    val selectedColumns: List<ExportColumn>,
) {
    val sensitiveColumns: List<ExportColumn>
        get() = selectedColumns.filter { it.isSensitive }
}
