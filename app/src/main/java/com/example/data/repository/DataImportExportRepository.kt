package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.datatransfer.CsvCodec
import com.example.core.datatransfer.DataFileFormat
import com.example.core.datatransfer.DuplicateCandidate
import com.example.core.datatransfer.DuplicateReason
import com.example.core.datatransfer.DuplicateResolution
import com.example.core.datatransfer.ExportColumn
import com.example.core.datatransfer.ExportPreparedFile
import com.example.core.datatransfer.ExportRequest
import com.example.core.datatransfer.ExportScope
import com.example.core.datatransfer.ImportExecutionResult
import com.example.core.datatransfer.ImportPreviewResult
import com.example.core.datatransfer.ImportRowError
import com.example.core.datatransfer.OfficialTemplateSpec
import com.example.core.datatransfer.SpreadsheetSheet
import com.example.core.datatransfer.ValidatedImportRecord
import com.example.core.datatransfer.XlsxCodec
import com.example.core.model.ParticipantCategory
import com.example.core.sync.HostChangeJournalRecorder
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.DataTransferHistoryEntity
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantCategoryHistoryEntity
import com.example.data.local.host.entity.ParticipantContactEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import kotlinx.coroutines.flow.Flow
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.min

class DataImportExportRepository(
    private val database: PosMawarHostDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val identityDao = database.identityDao()
    private val syncSecurityDao = database.syncSecurityDao()

    fun observeImportHistory(): Flow<List<DataTransferHistoryEntity>> =
        syncSecurityDao.observeTransferHistoryByType("IMPORT")

    fun observeExportHistory(): Flow<List<DataTransferHistoryEntity>> =
        syncSecurityDao.observeTransferHistoryByType("EXPORT")

    suspend fun getImportHistory(): List<DataTransferHistoryEntity> =
        syncSecurityDao.getTransferHistoryByType("IMPORT")

    suspend fun getExportHistory(): List<DataTransferHistoryEntity> =
        syncSecurityDao.getTransferHistoryByType("EXPORT")

    suspend fun recordTemplateDownload(
        format: DataFileFormat,
        fileName: String,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ) {
        val now = clock()
        syncSecurityDao.insertAuditLog(
            AuditLogEntity(
                auditId = IdGenerator.newPermanentId("aud"),
                tableName = "data_templates",
                recordId = format.name,
                action = DatabaseConstants.AuditAction.TEMPLATE_DOWNLOAD,
                actorUserId = actorUserId,
                actorDeviceId = actorDeviceId,
                summary = "Unduh template resmi ${format.label}: '$fileName'",
                createdAt = now,
            ),
        )
    }

    suspend fun parseAndValidateImport(
        fileName: String,
        rawBytes: ByteArray,
        forcedFormat: DataFileFormat? = null,
    ): ImportPreviewResult {
        val format = forcedFormat ?: detectFormat(fileName, rawBytes)
            ?: return ImportPreviewResult(
                fileName = fileName,
                format = DataFileFormat.CSV,
                structureValid = false,
                structureError = "Format file tidak didukung. Gunakan berkas Excel (.xlsx) atau CSV (.csv).",
                parsedAt = clock(),
            )

        val parsed = try {
            when (format) {
                DataFileFormat.XLSX -> XlsxCodec.parseXlsx(rawBytes)
                DataFileFormat.CSV -> CsvCodec.parseCsv(rawBytes)
            }
        } catch (ex: Exception) {
            return ImportPreviewResult(
                fileName = fileName,
                format = format,
                structureValid = false,
                structureError = ex.message ?: "Gagal membaca struktur file ${format.label}.",
                parsedAt = clock(),
            )
        }

        val headerIndexMap = mapOfficialHeaderIndices(parsed.headers)
        val missingHeaders = REQUIRED_HEADER_KEYS.filter { key -> !headerIndexMap.containsKey(key) }
        if (missingHeaders.isNotEmpty()) {
            return ImportPreviewResult(
                fileName = fileName,
                format = format,
                structureValid = false,
                structureError = "Struktur kolom tidak sesuai template PosMawar. Kolom wajib tidak ditemukan: ${missingHeaders.joinToString(", ")}.",
                parsedAt = clock(),
            )
        }

        val existingFamilies = identityDao.getAllActiveFamilies()
        val existingParticipants = identityDao.getAllActiveParticipants()
        val existingContacts = identityDao.getAllActiveContacts()

        val familyById = existingFamilies.associateBy { it.familyId }
        val familyByKk = existingFamilies
            .filter { !it.familyCardNumber.isNullOrBlank() }
            .associateBy { it.familyCardNumber!!.trim() }
        val primaryPhoneByParticipantId = existingContacts
            .groupBy { it.participantId }
            .mapValues { (_, list) ->
                (list.firstOrNull { it.isPrimary } ?: list.firstOrNull())?.contactValue
            }

        val validNewRows = mutableListOf<ValidatedImportRecord>()
        val duplicateCandidates = mutableListOf<DuplicateCandidate>()
        val rowErrors = mutableListOf<ImportRowError>()

        // Pelacakan duplikasi internal di dalam file import yang sama
        val batchKkToHeadName = mutableMapOf<String, String>()
        val batchSeenNiks = mutableMapOf<String, Int>()
        val batchSeenIdentities = mutableMapOf<String, Int>()

        fun cell(cells: List<String>, colName: String): String {
            val idx = headerIndexMap[colName] ?: return ""
            return cells.getOrElse(idx) { "" }.trim()
        }

        for (row in parsed.rows) {
            val rowNum = row.rowNumber
            val errors = mutableListOf<String>()

            val rawKk = cell(row.cells, OfficialTemplateSpec.COL_NO_KK)
            val headOfFamily = cell(row.cells, OfficialTemplateSpec.COL_KEPALA_KELUARGA)
            val address = cell(row.cells, OfficialTemplateSpec.COL_ALAMAT)
            val rt = cell(row.cells, OfficialTemplateSpec.COL_RT).takeIf { it.isNotEmpty() }
            val rw = cell(row.cells, OfficialTemplateSpec.COL_RW).ifEmpty { "RW 04" }
            val fullName = cell(row.cells, OfficialTemplateSpec.COL_NAMA_PESERTA)
            val rawNik = cell(row.cells, OfficialTemplateSpec.COL_NIK)
            val rawBirthDate = cell(row.cells, OfficialTemplateSpec.COL_TANGGAL_LAHIR)
            val rawGender = cell(row.cells, OfficialTemplateSpec.COL_JENIS_KELAMIN)
            val rawPhone = cell(row.cells, OfficialTemplateSpec.COL_TELEPON)
            val guardianName = cell(row.cells, OfficialTemplateSpec.COL_NAMA_WALI).takeIf { it.isNotEmpty() }
            val guardianRelationship = cell(row.cells, OfficialTemplateSpec.COL_HUBUNGAN_WALI).takeIf { it.isNotEmpty() }
            val rawCategory = cell(row.cells, OfficialTemplateSpec.COL_KATEGORI)
            val registrationNote = cell(row.cells, OfficialTemplateSpec.COL_CATATAN).takeIf { it.isNotEmpty() }

            if (headOfFamily.isBlank()) errors.add("Nama kepala keluarga wajib diisi.")
            if (address.isBlank()) errors.add("Alamat wajib diisi.")
            if (fullName.isBlank()) errors.add("Nama peserta wajib diisi.")
            if (rawBirthDate.isBlank()) errors.add("Tanggal lahir wajib diisi.")
            if (rawGender.isBlank()) errors.add("Jenis kelamin wajib diisi.")
            if (rawCategory.isBlank()) errors.add("Kategori peserta wajib diisi.")

            val normalizedKk: String? = if (rawKk.isNotEmpty()) {
                val cleanedKk = rawKk.replace(Regex("[\\s-]"), "")
                if (!cleanedKk.matches(Regex("^\\d{16}$"))) {
                    errors.add("Format Nomor KK harus 16 digit angka (terbaca: '$rawKk').")
                    null
                } else {
                    cleanedKk
                }
            } else {
                null
            }

            val normalizedNik: String? = if (rawNik.isNotEmpty()) {
                val cleanedNik = rawNik.replace(Regex("[\\s-]"), "")
                if (!cleanedNik.matches(Regex("^\\d{16}$"))) {
                    errors.add("Format NIK harus 16 digit angka (terbaca: '$rawNik').")
                    null
                } else {
                    cleanedNik
                }
            } else {
                null
            }

            val parsedBirthDate = if (rawBirthDate.isNotBlank()) {
                parseAndValidateBirthDate(rawBirthDate).also { validDate ->
                    if (validDate == null) {
                        errors.add("Format tanggal lahir tidak valid: '$rawBirthDate' (gunakan YYYY-MM-DD atau DD/MM/YYYY).")
                    }
                }
            } else {
                null
            }

            val parsedGender = if (rawGender.isNotBlank()) {
                parseGender(rawGender).also { g ->
                    if (g == null) {
                        errors.add("Jenis kelamin tidak dikenali: '$rawGender' (pilih Perempuan/P atau Laki-laki/L).")
                    }
                }
            } else {
                null
            }

            val parsedCategory = if (rawCategory.isNotBlank()) {
                parseCategory(rawCategory).also { cat ->
                    if (cat == null) {
                        errors.add("Kategori peserta tidak tersedia: '$rawCategory'.")
                    }
                }
            } else {
                null
            }

            val normalizedPhone: String? = if (rawPhone.isNotEmpty()) {
                val phone = IdGenerator.normalizePhone(rawPhone)
                val digitsOnly = phone.replace(Regex("[^0-9]"), "")
                if (digitsOnly.length !in 8..15) {
                    errors.add("Nomor telepon tidak valid (8-15 digit): '$rawPhone'.")
                    null
                } else {
                    phone
                }
            } else {
                null
            }

            // Validasi relasi keluarga & konflik Nomor KK duplikat
            var matchedFamily: FamilyEntity? = null
            if (normalizedKk != null && headOfFamily.isNotBlank()) {
                val normHead = IdGenerator.normalizeText(headOfFamily)
                val dbFamily = familyByKk[normalizedKk]
                if (dbFamily != null) {
                    if (IdGenerator.normalizeText(dbFamily.headOfFamilyName) != normHead) {
                        errors.add(
                            "Nomor KK '$normalizedKk' sudah terdaftar atas kepala keluarga '${dbFamily.headOfFamilyName}' (berbeda dengan '$headOfFamily').",
                        )
                    } else {
                        matchedFamily = dbFamily
                    }
                }
                val batchHead = batchKkToHeadName[normalizedKk]
                if (batchHead != null && batchHead != normHead) {
                    errors.add(
                        "Nomor KK '$normalizedKk' pada baris ini bentrok dengan kepala keluarga lain dalam file import.",
                    )
                }
            } else if (headOfFamily.isNotBlank() && address.isNotBlank()) {
                val normHead = IdGenerator.normalizeText(headOfFamily)
                val normAddr = IdGenerator.normalizeText(address)
                matchedFamily = existingFamilies.firstOrNull { fam ->
                    IdGenerator.normalizeText(fam.headOfFamilyName) == normHead &&
                        IdGenerator.normalizeText(fam.address) == normAddr
                }
            }

            // Cek duplikasi internal NIK dalam file yang sama
            if (normalizedNik != null) {
                val previousRow = batchSeenNiks[normalizedNik]
                if (previousRow != null) {
                    errors.add("NIK '$normalizedNik' duplikat di dalam file (sudah muncul pada baris $previousRow).")
                }
            }

            // Cek duplikasi internal identitas dalam file yang sama
            if (fullName.isNotBlank() && parsedBirthDate != null && headOfFamily.isNotBlank()) {
                val identityKey = buildString {
                    append(IdGenerator.normalizeText(fullName))
                    append("|")
                    append(parsedBirthDate)
                    append("|")
                    append(normalizedKk ?: IdGenerator.normalizeText(headOfFamily))
                }
                val previousRow = batchSeenIdentities[identityKey]
                if (previousRow != null) {
                    errors.add("Peserta '${fullName}' ($parsedBirthDate) duplikat dengan baris $previousRow pada file yang sama.")
                } else if (errors.isEmpty()) {
                    batchSeenIdentities[identityKey] = rowNum
                }
            }

            if (errors.isNotEmpty()) {
                rowErrors.add(
                    ImportRowError(
                        rowNumber = rowNum,
                        participantLabel = fullName.ifBlank { headOfFamily.ifBlank { "Baris $rowNum" } },
                        messages = errors,
                    ),
                )
                continue
            }

            if (normalizedKk != null) {
                batchKkToHeadName.putIfAbsent(normalizedKk, IdGenerator.normalizeText(headOfFamily))
            }
            if (normalizedNik != null) {
                batchSeenNiks[normalizedNik] = rowNum
            }

            val record = ValidatedImportRecord(
                rowNumber = rowNum,
                familyCardNumber = normalizedKk,
                headOfFamilyName = headOfFamily,
                address = address,
                rt = rt,
                rw = rw,
                fullName = fullName,
                normalizedName = IdGenerator.normalizeText(fullName),
                nikNormalized = normalizedNik,
                birthDate = parsedBirthDate!!,
                gender = parsedGender!!,
                phoneNumber = normalizedPhone,
                guardianName = guardianName,
                guardianRelationship = guardianRelationship,
                category = parsedCategory!!,
                registrationNote = registrationNote,
                matchedFamilyId = matchedFamily?.familyId,
            )

            val duplicateMatch = detectDuplicateAgainstExisting(
                incoming = record,
                existingParticipants = existingParticipants,
                familyById = familyById,
                primaryPhoneByParticipantId = primaryPhoneByParticipantId,
            )

            if (duplicateMatch != null) {
                duplicateCandidates.add(duplicateMatch)
            } else {
                validNewRows.add(record)
            }
        }

        return ImportPreviewResult(
            fileName = fileName,
            format = format,
            structureValid = true,
            totalRows = parsed.rows.size,
            validNewRows = validNewRows,
            duplicateCandidates = duplicateCandidates,
            rowErrors = rowErrors,
            parsedAt = clock(),
        )
    }

    suspend fun recordCancelledImport(
        preview: ImportPreviewResult,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ) {
        val now = clock()
        val transferId = IdGenerator.newPermanentId("imp")
        val errorText = formatRowErrorsForStorage(preview.rowErrors)
        database.withTransaction {
            syncSecurityDao.insertDataTransferHistory(
                DataTransferHistoryEntity(
                    transferId = transferId,
                    transferType = "IMPORT",
                    fileFormat = preview.format.name,
                    fileName = preview.fileName,
                    totalRows = preview.totalRows,
                    validRows = preview.validRowCount,
                    invalidRows = preview.invalidRowCount,
                    duplicateRows = preview.duplicateCount,
                    savedRows = 0,
                    skippedRows = preview.validRowCount,
                    updatedRows = 0,
                    filterSummary = "Import dibatalkan sebelum penyimpanan",
                    errorDetails = errorText,
                    status = "DIBATALKAN",
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    createdAt = now,
                ),
            )
            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "data_transfer_history",
                    recordId = transferId,
                    action = DatabaseConstants.AuditAction.IMPORT,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = "Import '${preview.fileName}' dibatalkan oleh pengguna sebelum disimpan",
                    createdAt = now,
                ),
            )
        }
    }

    suspend fun executeImport(
        preview: ImportPreviewResult,
        duplicateDecisions: Map<Int, DuplicateResolution>,
        confirmedUpdateRows: Set<Int>,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
        beforeCommitHookForTest: (() -> Unit)? = null,
    ): ImportExecutionResult {
        require(preview.structureValid) {
            preview.structureError ?: "Struktur file tidak valid."
        }

        for (candidate in preview.duplicateCandidates) {
            val choice = duplicateDecisions[candidate.rowNumber] ?: candidate.resolution
            if (choice == DuplicateResolution.PENDING_REVIEW) {
                throw IllegalStateException(
                    "Baris ${candidate.rowNumber} (${candidate.incoming.fullName}) terdeteksi duplikat dan harus dipilih tindakannya terlebih dahulu.",
                )
            }
            if (choice == DuplicateResolution.UPDATE_EXISTING && candidate.rowNumber !in confirmedUpdateRows) {
                throw IllegalStateException(
                    "Pembaruan data duplikat pada baris ${candidate.rowNumber} (${candidate.incoming.fullName}) wajib dikonfirmasi secara eksplisit.",
                )
            }
        }

        val now = clock()
        var savedNewCount = 0
        var updatedCount = 0
        var skippedCount = 0
        val transferId = IdGenerator.newPermanentId("imp")

        return try {
            database.withTransaction {
                val createdOrResolvedFamilies = mutableMapOf<String, FamilyEntity>()
                val batchFamiliesByKk = mutableMapOf<String, FamilyEntity>()
                val batchFamiliesByHeadAddress = mutableMapOf<String, FamilyEntity>()

                var nextCodeNumber = identityDao.countAllParticipants() + 1

                suspend fun nextAvailableParticipantCode(): String {
                    while (true) {
                        val code = String.format(Locale.ROOT, "PM-%04d", nextCodeNumber)
                        if (identityDao.findParticipantByCode(code) == null) {
                            nextCodeNumber++
                            return code
                        }
                        nextCodeNumber++
                    }
                }

                suspend fun resolveOrCreateFamily(record: ValidatedImportRecord): FamilyEntity {
                    record.matchedFamilyId?.let { existingId ->
                        createdOrResolvedFamilies[existingId]?.let { return it }
                        identityDao.getActiveFamilyById(existingId)?.let { fam ->
                            createdOrResolvedFamilies[existingId] = fam
                            return fam
                        }
                    }

                    record.familyCardNumber?.let { kk ->
                        batchFamiliesByKk[kk]?.let { return it }
                        identityDao.findActiveFamilyByCardNumber(kk)?.let { existingByKk ->
                            batchFamiliesByKk[kk] = existingByKk
                            return existingByKk
                        }
                    }

                    val headAddrKey = "${IdGenerator.normalizeText(record.headOfFamilyName)}|${IdGenerator.normalizeText(record.address)}"
                    batchFamiliesByHeadAddress[headAddrKey]?.let { return it }

                    val newFamily = FamilyEntity(
                        familyId = IdGenerator.newPermanentId("fam"),
                        familyCardNumber = record.familyCardNumber,
                        headOfFamilyName = record.headOfFamilyName.trim(),
                        address = record.address.trim(),
                        rt = record.rt,
                        rw = record.rw,
                        village = "Kelurahan Manyaran",
                        notes = "Ditambahkan via import ${preview.format.label}",
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actorUserId,
                        updatedByUserId = actorUserId,
                        version = 1L,
                    )
                    identityDao.insertFamilySafe(newFamily)
                    syncSecurityDao.insertAuditLog(
                        AuditLogEntity(
                            auditId = IdGenerator.newPermanentId("aud"),
                            tableName = "families",
                            recordId = newFamily.familyId,
                            action = DatabaseConstants.AuditAction.IMPORT,
                            actorUserId = actorUserId,
                            actorDeviceId = actorDeviceId,
                            summary = "Import keluarga '${newFamily.headOfFamilyName}' dari '${preview.fileName}'",
                            previousVersion = null,
                            newVersion = 1L,
                            createdAt = now,
                        ),
                    )
                    HostChangeJournalRecorder.recordFamilyChange(
                        db = database,
                        family = newFamily,
                        operation = DatabaseConstants.InboundChangeOperation.INSERT,
                        actorUserId = actorUserId,
                        originDeviceId = actorDeviceId,
                        changedAt = now,
                    )
                    createdOrResolvedFamilies[newFamily.familyId] = newFamily
                    record.familyCardNumber?.let { batchFamiliesByKk[it] = newFamily }
                    batchFamiliesByHeadAddress[headAddrKey] = newFamily
                    return newFamily
                }

                // 1. Simpan peserta baru yang valid
                for (record in preview.validNewRows) {
                    val family = resolveOrCreateFamily(record)
                    val participantId = IdGenerator.newPermanentId("psr")
                    val code = nextAvailableParticipantCode()

                    val participant = ParticipantEntity(
                        participantId = participantId,
                        familyId = family.familyId,
                        participantCode = code,
                        nikNormalized = record.nikNormalized,
                        fullName = record.fullName,
                        normalizedName = record.normalizedName,
                        gender = record.gender,
                        birthDate = record.birthDate,
                        primaryCategory = record.category.name,
                        address = record.address,
                        status = DatabaseConstants.ParticipantStatus.AKTIF,
                        guardianName = record.guardianName,
                        guardianRelationship = record.guardianRelationship,
                        registrationNote = record.registrationNote,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actorUserId,
                        updatedByUserId = actorUserId,
                        version = 1L,
                    )
                    identityDao.insertParticipantSafe(participant)

                    identityDao.insertCategoryHistory(
                        ParticipantCategoryHistoryEntity(
                            historyId = IdGenerator.newPermanentId("cat"),
                            participantId = participantId,
                            categoryCode = record.category.name,
                            effectiveFrom = now,
                            effectiveUntil = null,
                            changeReason = "Import data (${preview.fileName})",
                            isActive = true,
                            createdAt = now,
                            updatedAt = now,
                            createdByUserId = actorUserId,
                            updatedByUserId = actorUserId,
                            version = 1L,
                        ),
                    )

                    if (!record.phoneNumber.isNullOrBlank()) {
                        identityDao.insertContact(
                            ParticipantContactEntity(
                                contactId = IdGenerator.newPermanentId("cnt"),
                                participantId = participantId,
                                contactType = "TELEPON",
                                contactValue = record.phoneNumber,
                                contactLabel = "Utama",
                                isPrimary = true,
                                createdAt = now,
                                updatedAt = now,
                                createdByUserId = actorUserId,
                                updatedByUserId = actorUserId,
                                version = 1L,
                            ),
                        )
                    }

                    val issuedQrToken = IdGenerator.newParticipantQrToken()
                    identityDao.insertParticipantQr(
                        ParticipantQrEntity(
                            qrId = IdGenerator.newPermanentId("qr"),
                            participantId = participantId,
                            qrToken = issuedQrToken,
                            isActive = true,
                            issuedAt = now,
                            createdAt = now,
                            updatedAt = now,
                            createdByUserId = actorUserId,
                            updatedByUserId = actorUserId,
                            version = 1L,
                        ),
                    )

                    syncSecurityDao.insertAuditLog(
                        AuditLogEntity(
                            auditId = IdGenerator.newPermanentId("aud"),
                            tableName = "participants",
                            recordId = participantId,
                            action = DatabaseConstants.AuditAction.IMPORT,
                            actorUserId = actorUserId,
                            actorDeviceId = actorDeviceId,
                            summary = "Import peserta baru '${participant.fullName}' (${participant.participantCode})",
                            previousVersion = null,
                            newVersion = 1L,
                            createdAt = now,
                        ),
                    )
                    HostChangeJournalRecorder.recordParticipantChange(
                        db = database,
                        participant = participant,
                        operation = DatabaseConstants.InboundChangeOperation.INSERT,
                        actorUserId = actorUserId,
                        originDeviceId = actorDeviceId,
                        changedAt = now,
                        primaryContactOverride = record.phoneNumber?.takeIf { it.isNotBlank() },
                        qrTokenOverride = issuedQrToken,
                    )
                    savedNewCount++
                }

                // 2. Proses kandidat duplikat sesuai keputusan pengguna
                for (candidate in preview.duplicateCandidates) {
                    val decision = duplicateDecisions[candidate.rowNumber] ?: candidate.resolution
                    if (decision == DuplicateResolution.SKIP) {
                        skippedCount++
                        continue
                    }

                    // UPDATE_EXISTING dengan konfirmasi eksplisit -> JANGAN ubah participant_id atau participant_code!
                    val existing = identityDao.getActiveParticipantById(candidate.existingParticipant.participantId)
                        ?: throw IllegalStateException("Peserta lama '${candidate.existingParticipant.participantId}' tidak lagi aktif.")

                    val incoming = candidate.incoming
                    val family = resolveOrCreateFamily(incoming)
                    val categoryChanged = existing.primaryCategory != incoming.category.name

                    val updated = existing.copy(
                        // participantId & participantCode TETAP TIDAK BERUBAH
                        familyId = family.familyId,
                        nikNormalized = incoming.nikNormalized ?: existing.nikNormalized,
                        fullName = incoming.fullName,
                        normalizedName = incoming.normalizedName,
                        gender = incoming.gender,
                        birthDate = incoming.birthDate,
                        primaryCategory = incoming.category.name,
                        address = incoming.address,
                        guardianName = incoming.guardianName ?: existing.guardianName,
                        guardianRelationship = incoming.guardianRelationship ?: existing.guardianRelationship,
                        registrationNote = incoming.registrationNote ?: existing.registrationNote,
                        updatedAt = now,
                        updatedByUserId = actorUserId,
                        version = existing.version + 1L,
                    )
                    identityDao.updateParticipantSafe(updated)

                    if (categoryChanged) {
                        identityDao.closeActiveCategoryHistory(
                            participantId = existing.participantId,
                            effectiveUntil = now,
                            updatedAt = now,
                            updatedByUserId = actorUserId,
                        )
                        identityDao.insertCategoryHistory(
                            ParticipantCategoryHistoryEntity(
                                historyId = IdGenerator.newPermanentId("cat"),
                                participantId = existing.participantId,
                                categoryCode = incoming.category.name,
                                effectiveFrom = now,
                                effectiveUntil = null,
                                changeReason = "Pembaruan kategori via konfirmasi import (${preview.fileName})",
                                isActive = true,
                                createdAt = now,
                                updatedAt = now,
                                createdByUserId = actorUserId,
                                updatedByUserId = actorUserId,
                                version = 1L,
                            ),
                        )
                    }

                    if (!incoming.phoneNumber.isNullOrBlank()) {
                        val contacts = identityDao.getActiveContactsForParticipant(existing.participantId)
                        val primaryContact = contacts.firstOrNull { it.isPrimary }
                        if (primaryContact != null) {
                            identityDao.updateContact(
                                primaryContact.copy(
                                    contactValue = incoming.phoneNumber,
                                    updatedAt = now,
                                    updatedByUserId = actorUserId,
                                    version = primaryContact.version + 1L,
                                ),
                            )
                        } else {
                            identityDao.insertContact(
                                ParticipantContactEntity(
                                    contactId = IdGenerator.newPermanentId("cnt"),
                                    participantId = existing.participantId,
                                    contactType = "TELEPON",
                                    contactValue = incoming.phoneNumber,
                                    contactLabel = "Utama",
                                    isPrimary = true,
                                    createdAt = now,
                                    updatedAt = now,
                                    createdByUserId = actorUserId,
                                    updatedByUserId = actorUserId,
                                    version = 1L,
                                ),
                            )
                        }
                    }

                    syncSecurityDao.insertAuditLog(
                        AuditLogEntity(
                            auditId = IdGenerator.newPermanentId("aud"),
                            tableName = "participants",
                            recordId = existing.participantId,
                            action = DatabaseConstants.AuditAction.IMPORT,
                            actorUserId = actorUserId,
                            actorDeviceId = actorDeviceId,
                            summary = "Pembaruan peserta '${existing.fullName}' (${existing.participantCode}) via konfirmasi eksplisit import '${preview.fileName}'",
                            previousVersion = existing.version,
                            newVersion = updated.version,
                            createdAt = now,
                        ),
                    )
                    HostChangeJournalRecorder.recordParticipantChange(
                        db = database,
                        participant = updated,
                        operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                        actorUserId = actorUserId,
                        originDeviceId = actorDeviceId,
                        changedAt = now,
                    )
                    updatedCount++
                }

                // Hook opsional untuk pengujian rollback transaksi apabila terjadi kegagalan di tengah proses
                beforeCommitHookForTest?.invoke()

                val status = when {
                    preview.invalidRowCount > 0 || skippedCount > 0 -> "SEBAGIAN"
                    else -> "BERHASIL"
                }

                syncSecurityDao.insertDataTransferHistory(
                    DataTransferHistoryEntity(
                        transferId = transferId,
                        transferType = "IMPORT",
                        fileFormat = preview.format.name,
                        fileName = preview.fileName,
                        totalRows = preview.totalRows,
                        validRows = preview.validRowCount,
                        invalidRows = preview.invalidRowCount,
                        duplicateRows = preview.duplicateCount,
                        savedRows = savedNewCount + updatedCount,
                        skippedRows = skippedCount,
                        updatedRows = updatedCount,
                        filterSummary = "Baru: $savedNewCount, Diperbarui: $updatedCount, Dilewati: $skippedCount",
                        errorDetails = formatRowErrorsForStorage(preview.rowErrors),
                        status = status,
                        actorUserId = actorUserId,
                        actorDeviceId = actorDeviceId,
                        createdAt = now,
                    ),
                )

                syncSecurityDao.insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "data_transfer_history",
                        recordId = transferId,
                        action = DatabaseConstants.AuditAction.IMPORT,
                        actorUserId = actorUserId,
                        actorDeviceId = actorDeviceId,
                        summary = "Selesai import '${preview.fileName}': ${savedNewCount} baru, ${updatedCount} diperbarui, ${skippedCount} dilewati, ${preview.invalidRowCount} bermasalah",
                        createdAt = now,
                    ),
                )

                ImportExecutionResult(
                    fileName = preview.fileName,
                    format = preview.format,
                    status = status,
                    totalRows = preview.totalRows,
                    validRowsCount = preview.validRowCount,
                    invalidRowsCount = preview.invalidRowCount,
                    duplicateRowsCount = preview.duplicateCount,
                    savedNewCount = savedNewCount,
                    updatedCount = updatedCount,
                    skippedCount = skippedCount,
                    rowErrors = preview.rowErrors,
                )
            }
        } catch (ex: Throwable) {
            // Transaksi di atas telah di-rollback sepenuhnya oleh Room. Catat riwayat gagal secara terpisah.
            val errSummary = ex.message ?: "Gagal menyimpan transaksi import"
            val combinedErrors = buildString {
                append("Kesalahan Transaksi: ").append(errSummary)
                formatRowErrorsForStorage(preview.rowErrors)?.let {
                    append("\n").append(it)
                }
            }
            runCatching {
                syncSecurityDao.insertDataTransferHistory(
                    DataTransferHistoryEntity(
                        transferId = transferId,
                        transferType = "IMPORT",
                        fileFormat = preview.format.name,
                        fileName = preview.fileName,
                        totalRows = preview.totalRows,
                        validRows = preview.validRowCount,
                        invalidRows = preview.invalidRowCount,
                        duplicateRows = preview.duplicateCount,
                        savedRows = 0,
                        skippedRows = 0,
                        updatedRows = 0,
                        filterSummary = "Transaksi dibatalkan (rollback penuh)",
                        errorDetails = combinedErrors,
                        status = "GAGAL",
                        actorUserId = actorUserId,
                        actorDeviceId = actorDeviceId,
                        createdAt = now,
                    ),
                )
                syncSecurityDao.insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "data_transfer_history",
                        recordId = transferId,
                        action = DatabaseConstants.AuditAction.IMPORT,
                        actorUserId = actorUserId,
                        actorDeviceId = actorDeviceId,
                        summary = "Gagal import '${preview.fileName}' (rollback penuh): $errSummary",
                        createdAt = now,
                    ),
                )
            }
            throw ex
        }
    }

    /**
     * Menyiapkan file ekspor Excel (.xlsx) atau CSV (.csv) untuk data keluarga / peserta.
     * KEAMANAN: Tidak pernah mengambil atau mengekspor data pemeriksaan kesehatan maupun pengukuran klinis.
     */
    suspend fun prepareExport(request: ExportRequest): ExportPreparedFile {
        val availableColumns = ExportColumn.availableFor(request.scope)
        val columns = request.selectedColumns.filter { it in availableColumns }
            .ifEmpty { availableColumns.filter { it.defaultSelected } }

        val families = identityDao.getAllActiveFamilies()
        val familyById = families.associateBy { it.familyId }
        val activeParticipants = identityDao.getAllActiveParticipants()
        val contactsByParticipantId = identityDao.getAllActiveContacts()
            .groupBy { it.participantId }
            .mapValues { (_, list) ->
                (list.firstOrNull { it.isPrimary } ?: list.firstOrNull())?.contactValue.orEmpty()
            }

        val headers = columns.map { it.header }
        val sheetName: String
        val filterSummary: String
        val rows: List<List<String>>
        val defaultFilePrefix: String

        if (request.scope == ExportScope.FAMILIES) {
            sheetName = "Data Keluarga"
            filterSummary = "Semua Keluarga Aktif"
            defaultFilePrefix = "posmawar_keluarga"
            val memberCounts = activeParticipants
                .filter { it.familyId != null }
                .groupingBy { it.familyId!! }
                .eachCount()

            rows = families.map { fam ->
                columns.map { col ->
                    when (col) {
                        ExportColumn.NO_KK -> fam.familyCardNumber.orEmpty()
                        ExportColumn.KEPALA_KELUARGA -> fam.headOfFamilyName
                        ExportColumn.ALAMAT -> fam.address
                        ExportColumn.RT -> fam.rt.orEmpty()
                        ExportColumn.RW -> fam.rw
                        ExportColumn.KELURAHAN -> fam.village
                        ExportColumn.JUMLAH_ANGGOTA -> (memberCounts[fam.familyId] ?: 0).toString()
                        ExportColumn.CATATAN -> fam.notes.orEmpty()
                        else -> ""
                    }
                }
            }
        } else {
            val filteredParticipants = when (request.scope) {
                ExportScope.ALL_PARTICIPANTS -> activeParticipants
                ExportScope.BY_CATEGORY -> {
                    val cat = request.categoryFilter
                        ?: throw IllegalArgumentException("Pilih kategori peserta untuk ekspor berdasarkan kategori.")
                    activeParticipants.filter { it.primaryCategory == cat.name }
                }
                ExportScope.BY_FAMILY -> {
                    val fid = request.familyIdFilter
                        ?: throw IllegalArgumentException("Pilih keluarga untuk ekspor berdasarkan keluarga.")
                    activeParticipants.filter { it.familyId == fid }
                }
                ExportScope.FAMILIES -> emptyList()
            }

            filterSummary = when (request.scope) {
                ExportScope.ALL_PARTICIPANTS -> "Semua Peserta Aktif"
                ExportScope.BY_CATEGORY -> "Kategori: ${request.categoryFilter?.title ?: "-"}"
                ExportScope.BY_FAMILY -> "Keluarga: ${familyById[request.familyIdFilter]?.headOfFamilyName ?: "-"}"
                ExportScope.FAMILIES -> "Semua Keluarga"
            }
            sheetName = "Data Peserta"
            defaultFilePrefix = when (request.scope) {
                ExportScope.ALL_PARTICIPANTS -> "posmawar_semua_peserta"
                ExportScope.BY_CATEGORY -> "posmawar_peserta_${request.categoryFilter?.name?.lowercase(Locale.ROOT) ?: "kategori"}"
                ExportScope.BY_FAMILY -> "posmawar_peserta_keluarga"
                ExportScope.FAMILIES -> "posmawar_keluarga"
            }

            rows = filteredParticipants.map { p ->
                val fam = p.familyId?.let { familyById[it] }
                val phone = contactsByParticipantId[p.participantId].orEmpty()
                val categoryLabel = ParticipantCategory.entries
                    .firstOrNull { it.name == p.primaryCategory }?.title
                    ?: p.primaryCategory
                val genderLabel = if (p.gender == "L") "Laki-laki" else "Perempuan"

                columns.map { col ->
                    when (col) {
                        ExportColumn.PARTICIPANT_CODE -> p.participantCode
                        ExportColumn.NO_KK -> fam?.familyCardNumber.orEmpty()
                        ExportColumn.KEPALA_KELUARGA -> fam?.headOfFamilyName.orEmpty()
                        ExportColumn.ALAMAT -> p.address
                        ExportColumn.RT -> fam?.rt.orEmpty()
                        ExportColumn.RW -> fam?.rw ?: "RW 04"
                        ExportColumn.NAMA_PESERTA -> p.fullName
                        ExportColumn.NIK -> p.nikNormalized.orEmpty()
                        ExportColumn.TANGGAL_LAHIR -> p.birthDate
                        ExportColumn.JENIS_KELAMIN -> genderLabel
                        ExportColumn.TELEPON -> phone
                        ExportColumn.NAMA_WALI -> p.guardianName.orEmpty()
                        ExportColumn.HUBUNGAN_WALI -> p.guardianRelationship.orEmpty()
                        ExportColumn.KATEGORI -> categoryLabel
                        ExportColumn.STATUS -> p.status
                        ExportColumn.CATATAN -> p.registrationNote.orEmpty()
                        else -> ""
                    }
                }
            }
        }

        val bytes = when (request.format) {
            DataFileFormat.XLSX -> XlsxCodec.writeXlsx(
                sheets = listOf(
                    SpreadsheetSheet(
                        name = sheetName,
                        headers = headers,
                        rows = rows,
                    ),
                ),
            )
            DataFileFormat.CSV -> CsvCodec.writeCsv(
                headers = headers,
                rows = rows,
            )
        }

        val timestampTag = SimpleDateFormat("yyyyMMdd_HHmm", Locale.ROOT).format(Date(clock()))
        val fileName = "${defaultFilePrefix}_$timestampTag.${request.format.extension}"

        return ExportPreparedFile(
            bytes = bytes,
            defaultFileName = fileName,
            format = request.format,
            scope = request.scope,
            filterSummary = filterSummary,
            rowCount = rows.size,
            selectedColumns = columns,
        )
    }

    suspend fun recordCompletedExport(
        prepared: ExportPreparedFile,
        savedFileName: String,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ) {
        val now = clock()
        val transferId = IdGenerator.newPermanentId("exp")
        val colSummary = prepared.selectedColumns.joinToString(", ") { it.header }

        database.withTransaction {
            syncSecurityDao.insertDataTransferHistory(
                DataTransferHistoryEntity(
                    transferId = transferId,
                    transferType = "EXPORT",
                    fileFormat = prepared.format.name,
                    fileName = savedFileName,
                    totalRows = prepared.rowCount,
                    validRows = prepared.rowCount,
                    invalidRows = 0,
                    duplicateRows = 0,
                    savedRows = prepared.rowCount,
                    skippedRows = 0,
                    updatedRows = 0,
                    filterSummary = "${prepared.scope.label} (${prepared.filterSummary})",
                    exportedColumns = colSummary,
                    errorDetails = null,
                    status = "BERHASIL",
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    createdAt = now,
                ),
            )
            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "data_transfer_history",
                    recordId = transferId,
                    action = DatabaseConstants.AuditAction.EXPORT,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = "Export ${prepared.format.label} '${savedFileName}': ${prepared.rowCount} baris (${prepared.filterSummary})",
                    createdAt = now,
                ),
            )
        }
    }

    private fun detectDuplicateAgainstExisting(
        incoming: ValidatedImportRecord,
        existingParticipants: List<ParticipantEntity>,
        familyById: Map<String, FamilyEntity>,
        primaryPhoneByParticipantId: Map<String, String?>,
    ): DuplicateCandidate? {
        // 1. Cek NIK yang sama
        if (!incoming.nikNormalized.isNullOrBlank()) {
            val matchByNik = existingParticipants.firstOrNull {
                !it.nikNormalized.isNullOrBlank() && it.nikNormalized == incoming.nikNormalized
            }
            if (matchByNik != null) {
                return DuplicateCandidate(
                    rowNumber = incoming.rowNumber,
                    incoming = incoming,
                    existingParticipant = matchByNik,
                    existingFamily = matchByNik.familyId?.let { familyById[it] },
                    existingPhone = primaryPhoneByParticipantId[matchByNik.participantId],
                    reason = DuplicateReason.SAME_NIK,
                    similarityNote = "NIK ${incoming.nikNormalized} sudah terdaftar atas nama '${matchByNik.fullName}' (${matchByNik.participantCode}).",
                )
            }
        }

        // 2. Cek nama dinormalisasi & tanggal lahir yang sama
        val matchByExactNameBirth = existingParticipants.firstOrNull {
            it.normalizedName == incoming.normalizedName && it.birthDate == incoming.birthDate
        }
        if (matchByExactNameBirth != null) {
            return DuplicateCandidate(
                rowNumber = incoming.rowNumber,
                incoming = incoming,
                existingParticipant = matchByExactNameBirth,
                existingFamily = matchByExactNameBirth.familyId?.let { familyById[it] },
                existingPhone = primaryPhoneByParticipantId[matchByExactNameBirth.participantId],
                reason = DuplicateReason.SAME_NAME_AND_BIRTHDATE,
                similarityNote = "Nama '${matchByExactNameBirth.fullName}' dan tanggal lahir ${incoming.birthDate} sudah ada di sistem (${matchByExactNameBirth.participantCode}).",
            )
        }

        // 3. Cek kemiripan keluarga dan identitas peserta
        val incomingHeadNorm = IdGenerator.normalizeText(incoming.headOfFamilyName)
        val similarMatch = existingParticipants.firstOrNull { existing ->
            val existingFam = existing.familyId?.let { familyById[it] }
            val sameFamilyByLink = incoming.matchedFamilyId != null && existing.familyId == incoming.matchedFamilyId
            val sameFamilyByKk = incoming.familyCardNumber != null &&
                existingFam?.familyCardNumber == incoming.familyCardNumber
            val sameFamilyByHead = existingFam != null && (
                IdGenerator.normalizeText(existingFam.headOfFamilyName) == incomingHeadNorm ||
                    (
                        IdGenerator.normalizeText(existingFam.address) == IdGenerator.normalizeText(incoming.address) &&
                            isSimilarName(IdGenerator.normalizeText(existingFam.headOfFamilyName), incomingHeadNorm)
                        )
                )
            val sameAddressFallback = existingFam == null &&
                IdGenerator.normalizeText(existing.address) == IdGenerator.normalizeText(incoming.address)
            val sameFamily = sameFamilyByLink || sameFamilyByKk || sameFamilyByHead || sameAddressFallback

            if (!sameFamily) {
                false
            } else {
                val similarName = isSimilarName(incoming.normalizedName, existing.normalizedName)
                val sameBirthDate = incoming.birthDate == existing.birthDate
                val sameBirthYearAndGender =
                    incoming.birthDate.take(4) == existing.birthDate.take(4) &&
                        incoming.gender == existing.gender
                (sameBirthDate && similarName) || (similarName && sameBirthYearAndGender)
            }
        }

        if (similarMatch != null) {
            val fam = similarMatch.familyId?.let { familyById[it] }
            return DuplicateCandidate(
                rowNumber = incoming.rowNumber,
                incoming = incoming,
                existingParticipant = similarMatch,
                existingFamily = fam,
                existingPhone = primaryPhoneByParticipantId[similarMatch.participantId],
                reason = DuplicateReason.SIMILAR_FAMILY_AND_IDENTITY,
                similarityNote = "Kemiripan identitas dengan '${similarMatch.fullName}' (${similarMatch.birthDate}) pada keluarga '${fam?.headOfFamilyName ?: "-"}'.",
            )
        }

        return null
    }

    private fun isSimilarName(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length >= 4 && b.contains(a)) return true
        if (b.length >= 4 && a.contains(b)) return true

        val firstTokenA = a.substringBefore(' ')
        val firstTokenB = b.substringBefore(' ')
        if (firstTokenA == firstTokenB && firstTokenA.length >= 3) {
            return true
        }
        return levenshteinDistance(a, b) <= 2
    }

    private fun levenshteinDistance(s: String, t: String): Int {
        if (s == t) return 0
        if (s.isEmpty()) return t.length
        if (t.isEmpty()) return s.length
        var prev = IntArray(t.length + 1) { it }
        var curr = IntArray(t.length + 1)
        for (i in s.indices) {
            curr[0] = i + 1
            for (j in t.indices) {
                val cost = if (s[i] == t[j]) 0 else 1
                curr[j + 1] = min(min(curr[j] + 1, prev[j + 1] + 1), prev[j] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[t.length]
    }

    private fun detectFormat(fileName: String, bytes: ByteArray): DataFileFormat? {
        val isZipHeader = bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()
        if (isZipHeader || fileName.lowercase(Locale.ROOT).endsWith(".xlsx")) {
            return DataFileFormat.XLSX
        }
        if (fileName.lowercase(Locale.ROOT).endsWith(".csv")) {
            return DataFileFormat.CSV
        }
        return null
    }

    private fun mapOfficialHeaderIndices(headers: List<String>): Map<String, Int> {
        val map = mutableMapOf<String, Int>()
        headers.forEachIndexed { idx, rawHeader ->
            val norm = normalizeHeaderName(rawHeader)
            val canonical = when (norm) {
                "nomor kk", "no kk", "no. kk" -> OfficialTemplateSpec.COL_NO_KK
                "nama kepala keluarga", "kepala keluarga" -> OfficialTemplateSpec.COL_KEPALA_KELUARGA
                "alamat" -> OfficialTemplateSpec.COL_ALAMAT
                "rt" -> OfficialTemplateSpec.COL_RT
                "rw" -> OfficialTemplateSpec.COL_RW
                "nama peserta", "nama lengkap" -> OfficialTemplateSpec.COL_NAMA_PESERTA
                "nik", "nik opsional" -> OfficialTemplateSpec.COL_NIK
                "tanggal lahir", "tgl lahir" -> OfficialTemplateSpec.COL_TANGGAL_LAHIR
                "jenis kelamin", "kelamin" -> OfficialTemplateSpec.COL_JENIS_KELAMIN
                "nomor telepon", "no telepon", "telepon", "no hp", "nomor kontak" -> OfficialTemplateSpec.COL_TELEPON
                "nama wali", "wali" -> OfficialTemplateSpec.COL_NAMA_WALI
                "hubungan dengan wali", "hubungan wali" -> OfficialTemplateSpec.COL_HUBUNGAN_WALI
                "kategori peserta", "kategori" -> OfficialTemplateSpec.COL_KATEGORI
                "catatan pendaftaran", "catatan" -> OfficialTemplateSpec.COL_CATATAN
                else -> null
            }
            if (canonical != null && !map.containsKey(canonical)) {
                map[canonical] = idx
            }
        }
        return map
    }

    private fun normalizeHeaderName(header: String): String {
        return header
            .lowercase(Locale.ROOT)
            .replace(Regex("[()*/]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun parseAndValidateBirthDate(raw: String): String? {
        val trimmed = raw.trim()
        val formats = listOf("yyyy-MM-dd", "dd/MM/yyyy", "dd-MM-yyyy", "yyyy/MM/dd")
        for (pattern in formats) {
            val sdf = SimpleDateFormat(pattern, Locale.ROOT).apply {
                isLenient = false
            }
            val pos = ParsePosition(0)
            val parsed = sdf.parse(trimmed, pos)
            if (parsed != null && pos.index == trimmed.length) {
                val cal = Calendar.getInstance().apply { time = parsed }
                val year = cal.get(Calendar.YEAR)
                val today = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 23)
                    set(Calendar.MINUTE, 59)
                    set(Calendar.SECOND, 59)
                    set(Calendar.MILLISECOND, 999)
                }
                if (year < 1900 || cal.after(today)) {
                    return null
                }
                return SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(parsed)
            }
        }
        return null
    }

    private fun parseGender(raw: String): String? {
        return when (IdGenerator.normalizeText(raw)) {
            "p", "perempuan", "wanita", "pr", "f" -> "P"
            "l", "laki-laki", "laki laki", "pria", "lk", "m" -> "L"
            else -> null
        }
    }

    private fun parseCategory(raw: String): ParticipantCategory? {
        return when (IdGenerator.normalizeText(raw).replace("_", " ")) {
            "ibu hamil", "hamil" -> ParticipantCategory.IBU_HAMIL
            "ibu nifas dan menyusui", "ibu nifas", "ibu menyusui", "nifas dan menyusui", "nifas" ->
                ParticipantCategory.IBU_NIFAS_MENYUSUI
            "bayi" -> ParticipantCategory.BAYI
            "balita" -> ParticipantCategory.BALITA
            "lansia", "lanjut usia" -> ParticipantCategory.LANSIA
            else -> null
        }
    }

    private fun formatRowErrorsForStorage(errors: List<ImportRowError>): String? {
        if (errors.isEmpty()) return null
        return errors.joinToString("\n") { err ->
            "Baris ${err.rowNumber} (${err.participantLabel}): ${err.messages.joinToString("; ")}"
        }
    }

    companion object {
        private val REQUIRED_HEADER_KEYS = listOf(
            OfficialTemplateSpec.COL_KEPALA_KELUARGA,
            OfficialTemplateSpec.COL_ALAMAT,
            OfficialTemplateSpec.COL_NAMA_PESERTA,
            OfficialTemplateSpec.COL_TANGGAL_LAHIR,
            OfficialTemplateSpec.COL_JENIS_KELAMIN,
            OfficialTemplateSpec.COL_KATEGORI,
        )
    }
}
