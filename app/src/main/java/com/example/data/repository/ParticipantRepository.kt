package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.model.ParticipantCategory
import com.example.core.model.ParticipantCategoryHelper
import com.example.core.model.PregnancyFormInput
import com.example.core.sync.HostChangeJournalRecorder
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.EntityNotFoundException
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.CategoryCountRow
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.FamilyWithParticipants
import com.example.data.local.host.entity.ParticipantCategoryHistoryEntity
import com.example.data.local.host.entity.ParticipantContactEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantFullDetails
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.data.local.host.entity.PregnancyEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale

sealed interface QrLookupResult {
    data class Found(val participant: ParticipantEntity, val qr: ParticipantQrEntity) : QrLookupResult
    data object NotParticipantIdentityQr : QrLookupResult
    data object HostConnectionQrDetected : QrLookupResult
    data object NotFoundOrRevoked : QrLookupResult
}

class ParticipantRepository(
    private val database: PosMawarHostDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val identityDao = database.identityDao()
    private val syncSecurityDao = database.syncSecurityDao()

    fun observeActiveParticipants(): Flow<List<ParticipantEntity>> =
        identityDao.observeActiveParticipants()

    fun observeArchivedParticipants(): Flow<List<ParticipantEntity>> =
        identityDao.observeArchivedParticipants()

    fun observeAllParticipantsIncludingArchived(): Flow<List<ParticipantEntity>> =
        identityDao.observeAllParticipantsIncludingArchived()

    fun observeActiveFamilies(): Flow<List<FamilyEntity>> =
        identityDao.observeActiveFamilies()

    fun observeFamilyWithParticipants(familyId: String): Flow<FamilyWithParticipants?> =
        identityDao.observeFamilyWithParticipants(familyId)

    fun searchActiveParticipants(query: String): Flow<List<ParticipantEntity>> =
        identityDao.searchActiveParticipants(query)

    fun observeCategoryCountsMap(): Flow<Map<ParticipantCategory, Int>> {
        return identityDao.observeActiveCategoryCounts().map { rows: List<CategoryCountRow> ->
            val byName = rows.associate { it.category to it.total }
            ParticipantCategory.entries.associateWith { category -> byName[category.name] ?: 0 }
        }
    }

    fun observeContactsForParticipant(participantId: String): Flow<List<ParticipantContactEntity>> =
        identityDao.observeContactsForParticipant(participantId)

    fun observeQrCodesForParticipant(participantId: String): Flow<List<ParticipantQrEntity>> =
        identityDao.observeQrCodesForParticipant(participantId)

    fun observeCategoryHistory(participantId: String): Flow<List<ParticipantCategoryHistoryEntity>> =
        identityDao.observeCategoryHistory(participantId)

    suspend fun generateNextParticipantCode(): String {
        var seq = identityDao.countAllParticipants() + 1
        while (true) {
            val candidate = String.format(Locale.ROOT, "PM-%04d", seq)
            if (identityDao.findParticipantByCode(candidate) == null) {
                return candidate
            }
            seq++
        }
    }

    suspend fun createFamily(
        headOfFamilyName: String,
        address: String,
        familyCardNumber: String? = null,
        rt: String? = null,
        rw: String = "RW 04",
        village: String = "Kelurahan Manyaran",
        notes: String? = null,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ): FamilyEntity {
        val now = clock()
        val family = FamilyEntity(
            familyId = IdGenerator.newPermanentId("fam"),
            familyCardNumber = familyCardNumber?.trim()?.takeIf { it.isNotEmpty() },
            headOfFamilyName = headOfFamilyName.trim(),
            address = address.trim(),
            rt = rt?.trim()?.takeIf { it.isNotEmpty() },
            rw = rw.trim().ifEmpty { "RW 04" },
            village = village.trim().ifEmpty { "Kelurahan Manyaran" },
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            createdAt = now,
            updatedAt = now,
            createdByUserId = actorUserId,
            updatedByUserId = actorUserId,
            version = 1L,
        )
        database.withTransaction {
            identityDao.insertFamilySafe(family)
            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "families",
                    recordId = family.familyId,
                    action = DatabaseConstants.AuditAction.CREATE,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = "Pendaftaran keluarga '${family.headOfFamilyName}'",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
            HostChangeJournalRecorder.recordFamilyChange(
                db = database,
                family = family,
                operation = DatabaseConstants.InboundChangeOperation.INSERT,
                actorUserId = actorUserId,
                originDeviceId = actorDeviceId,
                changedAt = now,
            )
        }
        return family
    }

    suspend fun updateFamily(
        familyId: String,
        headOfFamilyName: String,
        address: String,
        familyCardNumber: String? = null,
        rt: String? = null,
        rw: String = "RW 04",
        village: String = "Kelurahan Manyaran",
        notes: String? = null,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ): FamilyEntity {
        val current = identityDao.getActiveFamilyById(familyId)
            ?: throw EntityNotFoundException("Keluarga aktif dengan ID '$familyId' tidak ditemukan.")

        val now = clock()
        val updated = current.copy(
            familyCardNumber = familyCardNumber?.trim()?.takeIf { it.isNotEmpty() },
            headOfFamilyName = headOfFamilyName.trim(),
            address = address.trim(),
            rt = rt?.trim()?.takeIf { it.isNotEmpty() },
            rw = rw.trim().ifEmpty { current.rw },
            village = village.trim().ifEmpty { current.village },
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            updatedAt = now,
            updatedByUserId = actorUserId,
            version = current.version + 1L,
        )

        database.withTransaction {
            identityDao.updateFamilySafe(updated)
            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "families",
                    recordId = updated.familyId,
                    action = DatabaseConstants.AuditAction.UPDATE,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = "Pembaruan keluarga '${updated.headOfFamilyName}' (v${current.version} -> v${updated.version})",
                    previousVersion = current.version,
                    newVersion = updated.version,
                    createdAt = now,
                ),
            )
            HostChangeJournalRecorder.recordFamilyChange(
                db = database,
                family = updated,
                operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                actorUserId = actorUserId,
                originDeviceId = actorDeviceId,
                changedAt = now,
            )
        }
        return updated
    }

    suspend fun registerParticipant(
        fullName: String,
        gender: String,
        birthDate: String,
        category: ParticipantCategory,
        address: String,
        participantCode: String? = null,
        familyId: String? = null,
        nik: String? = null,
        primaryPhone: String? = null,
        guardianName: String? = null,
        guardianRelationship: String? = null,
        registrationNote: String? = null,
        issueQrCode: Boolean = true,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ): ParticipantEntity {
        val now = clock()
        val permanentParticipantId = IdGenerator.newPermanentId("psr")
        val resolvedCode = participantCode?.trim()?.takeIf { it.isNotEmpty() }
            ?: generateNextParticipantCode()
        val trimmedName = fullName.trim()

        val participant = ParticipantEntity(
            participantId = permanentParticipantId,
            familyId = familyId?.takeIf { it.isNotBlank() },
            participantCode = resolvedCode,
            nikNormalized = IdGenerator.normalizeNik(nik),
            fullName = trimmedName,
            normalizedName = IdGenerator.normalizeText(trimmedName),
            gender = gender.trim().uppercase(),
            birthDate = birthDate.trim(),
            primaryCategory = category.name,
            address = address.trim(),
            status = DatabaseConstants.ParticipantStatus.AKTIF,
            guardianName = guardianName?.trim()?.takeIf { it.isNotEmpty() },
            guardianRelationship = guardianRelationship?.trim()?.takeIf { it.isNotEmpty() },
            registrationNote = registrationNote?.trim()?.takeIf { it.isNotEmpty() },
            createdAt = now,
            updatedAt = now,
            createdByUserId = actorUserId,
            updatedByUserId = actorUserId,
            version = 1L,
        )

        database.withTransaction {
            identityDao.insertParticipantSafe(participant)

            identityDao.insertCategoryHistory(
                ParticipantCategoryHistoryEntity(
                    historyId = IdGenerator.newPermanentId("cat"),
                    participantId = permanentParticipantId,
                    categoryCode = category.name,
                    effectiveFrom = now,
                    effectiveUntil = null,
                    changeReason = "Pendaftaran awal peserta",
                    isActive = true,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = actorUserId,
                    updatedByUserId = actorUserId,
                    version = 1L,
                ),
            )

            val cleanPhone = primaryPhone?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanPhone != null) {
                identityDao.insertContact(
                    ParticipantContactEntity(
                        contactId = IdGenerator.newPermanentId("cnt"),
                        participantId = permanentParticipantId,
                        contactType = "TELEPON",
                        contactValue = IdGenerator.normalizePhone(cleanPhone),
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

            if (issueQrCode) {
                identityDao.insertParticipantQr(
                    ParticipantQrEntity(
                        qrId = IdGenerator.newPermanentId("qr"),
                        participantId = permanentParticipantId,
                        qrToken = IdGenerator.newParticipantQrToken(),
                        isActive = true,
                        issuedAt = now,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actorUserId,
                        updatedByUserId = actorUserId,
                        version = 1L,
                    ),
                )
            }

            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "participants",
                    recordId = permanentParticipantId,
                    action = DatabaseConstants.AuditAction.CREATE,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = "Registrasi peserta '${participant.fullName}' (${category.title})",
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
            )
        }
        return participant
    }

    /**
     * Memperbarui biodata & kategori peserta tanpa pernah mengubah [participantId] maupun [ParticipantEntity.participantCode].
     * Jika kategori berubah, riwayat kategori sebelumnya ditutup dan entri riwayat baru dicatat dalam transaksi yang sama.
     */
    suspend fun updateParticipantProfile(
        participantId: String,
        newFullName: String? = null,
        newBirthDate: String? = null,
        newGender: String? = null,
        newFamilyId: String? = null,
        updateFamilyAssignment: Boolean = false,
        newAddress: String? = null,
        newNik: String? = null,
        clearNik: Boolean = false,
        newCategory: ParticipantCategory? = null,
        categoryChangeReason: String? = null,
        newStatus: String? = null,
        newGuardianName: String? = null,
        clearGuardianName: Boolean = false,
        newGuardianRelationship: String? = null,
        clearGuardianRelationship: Boolean = false,
        newRegistrationNote: String? = null,
        clearRegistrationNote: Boolean = false,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ): ParticipantEntity {
        val current = identityDao.getActiveParticipantById(participantId)
            ?: throw EntityNotFoundException("Peserta aktif dengan ID '$participantId' tidak ditemukan.")

        val now = clock()
        val resolvedName = newFullName?.trim() ?: current.fullName
        val resolvedCategory = newCategory?.name ?: current.primaryCategory
        val categoryChanged = resolvedCategory != current.primaryCategory

        val updated = current.copy(
            familyId = if (updateFamilyAssignment) newFamilyId?.takeIf { it.isNotBlank() } else current.familyId,
            fullName = resolvedName,
            normalizedName = IdGenerator.normalizeText(resolvedName),
            birthDate = newBirthDate?.trim() ?: current.birthDate,
            gender = newGender?.trim()?.uppercase() ?: current.gender,
            address = newAddress?.trim() ?: current.address,
            nikNormalized = when {
                clearNik -> null
                newNik != null -> IdGenerator.normalizeNik(newNik)
                else -> current.nikNormalized
            },
            primaryCategory = resolvedCategory,
            status = newStatus ?: current.status,
            guardianName = when {
                clearGuardianName -> null
                newGuardianName != null -> newGuardianName.trim().takeIf { it.isNotEmpty() }
                else -> current.guardianName
            },
            guardianRelationship = when {
                clearGuardianRelationship -> null
                newGuardianRelationship != null -> newGuardianRelationship.trim().takeIf { it.isNotEmpty() }
                else -> current.guardianRelationship
            },
            registrationNote = when {
                clearRegistrationNote -> null
                newRegistrationNote != null -> newRegistrationNote.trim().takeIf { it.isNotEmpty() }
                else -> current.registrationNote
            },
            updatedAt = now,
            updatedByUserId = actorUserId,
            version = current.version + 1L,
        )

        database.withTransaction {
            identityDao.updateParticipantSafe(updated)

            if (categoryChanged) {
                identityDao.closeActiveCategoryHistory(
                    participantId = participantId,
                    effectiveUntil = now,
                    updatedAt = now,
                    updatedByUserId = actorUserId,
                )
                identityDao.insertCategoryHistory(
                    ParticipantCategoryHistoryEntity(
                        historyId = IdGenerator.newPermanentId("cat"),
                        participantId = participantId,
                        categoryCode = resolvedCategory,
                        effectiveFrom = now,
                        effectiveUntil = null,
                        changeReason = categoryChangeReason?.trim()?.takeIf { it.isNotEmpty() }
                            ?: "Perubahan kategori dari ${current.primaryCategory} ke $resolvedCategory",
                        isActive = true,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actorUserId,
                        updatedByUserId = actorUserId,
                        version = 1L,
                    ),
                )
            }

            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "participants",
                    recordId = updated.participantId,
                    action = DatabaseConstants.AuditAction.UPDATE,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = if (categoryChanged) {
                        "Pembaruan profil & kategori peserta '${updated.fullName}' (${current.primaryCategory} -> $resolvedCategory, v${current.version} -> v${updated.version})"
                    } else {
                        "Pembaruan profil peserta '${updated.fullName}' (v${current.version} -> v${updated.version})"
                    },
                    previousVersion = current.version,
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
        }
        return updated
    }

    suspend fun changeParticipantCategory(
        participantId: String,
        newCategory: ParticipantCategory,
        reason: String? = null,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ): ParticipantEntity {
        return updateParticipantProfile(
            participantId = participantId,
            newCategory = newCategory,
            categoryChangeReason = reason,
            actorUserId = actorUserId,
            actorDeviceId = actorDeviceId,
        )
    }

    suspend fun upsertPrimaryContact(
        participantId: String,
        newContactValue: String,
        contactType: String = "TELEPON",
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ): ParticipantContactEntity {
        val existingParticipant = identityDao.getActiveParticipantById(participantId)
            ?: throw EntityNotFoundException("Peserta aktif '$participantId' tidak ditemukan.")

        val now = clock()
        val normalizedPhone = IdGenerator.normalizePhone(newContactValue)
        val contacts = identityDao.getActiveContactsForParticipant(existingParticipant.participantId)
        val currentPrimary = contacts.firstOrNull { it.isPrimary }

        return database.withTransaction {
            val result = if (currentPrimary != null) {
                val updated = currentPrimary.copy(
                    contactType = contactType,
                    contactValue = normalizedPhone,
                    updatedAt = now,
                    updatedByUserId = actorUserId,
                    version = currentPrimary.version + 1L,
                )
                identityDao.updateContact(updated)
                updated
            } else {
                val created = ParticipantContactEntity(
                    contactId = IdGenerator.newPermanentId("cnt"),
                    participantId = participantId,
                    contactType = contactType,
                    contactValue = normalizedPhone,
                    contactLabel = "Utama",
                    isPrimary = true,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = actorUserId,
                    updatedByUserId = actorUserId,
                    version = 1L,
                )
                identityDao.insertContact(created)
                created
            }

            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "participant_contacts",
                    recordId = result.contactId,
                    action = if (currentPrimary == null) DatabaseConstants.AuditAction.CREATE else DatabaseConstants.AuditAction.UPDATE,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = "Pembaruan kontak peserta '$participantId'",
                    previousVersion = currentPrimary?.version,
                    newVersion = result.version,
                    createdAt = now,
                ),
            )
            if (result.isPrimary) {
                HostChangeJournalRecorder.recordParticipantChange(
                    db = database,
                    participant = existingParticipant,
                    operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                    actorUserId = actorUserId,
                    originDeviceId = actorDeviceId,
                    changedAt = now,
                    primaryContactOverride = result.contactValue,
                )
            }
            result
        }
    }

    suspend fun issueOrReplaceParticipantQr(
        participantId: String,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
        reason: String = "Penerbitan / penggantian QR identitas peserta",
    ): ParticipantQrEntity {
        identityDao.getActiveParticipantById(participantId)
            ?: throw EntityNotFoundException("Peserta aktif '$participantId' tidak ditemukan untuk pembuatan QR.")

        val now = clock()
        val newQr = ParticipantQrEntity(
            qrId = IdGenerator.newPermanentId("qr"),
            participantId = participantId,
            qrToken = IdGenerator.newParticipantQrToken(),
            isActive = true,
            issuedAt = now,
            createdAt = now,
            updatedAt = now,
            createdByUserId = actorUserId,
            updatedByUserId = actorUserId,
            version = 1L,
        )

        database.withTransaction {
            val revokedCount = identityDao.revokeActiveQrCodesForParticipant(
                participantId = participantId,
                revokedAt = now,
                updatedAt = now,
                updatedByUserId = actorUserId,
            )
            identityDao.insertParticipantQr(newQr)
            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "participant_qr",
                    recordId = newQr.qrId,
                    action = if (revokedCount > 0) DatabaseConstants.AuditAction.UPDATE else DatabaseConstants.AuditAction.CREATE,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = "$reason (nonaktifkan $revokedCount QR lama)",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
            val participantForQr = identityDao.getActiveParticipantById(participantId)
            if (participantForQr != null) {
                HostChangeJournalRecorder.recordParticipantChange(
                    db = database,
                    participant = participantForQr,
                    operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                    actorUserId = actorUserId,
                    originDeviceId = actorDeviceId,
                    changedAt = now,
                    qrTokenOverride = newQr.qrToken,
                )
            }
        }
        return newQr
    }

    suspend fun revokeParticipantQr(
        participantId: String,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
        reason: String = "QR identitas dicabut karena hilang/rusak",
    ): Int {
        identityDao.getActiveParticipantById(participantId)
            ?: throw EntityNotFoundException("Peserta aktif '$participantId' tidak ditemukan.")

        val now = clock()
        return database.withTransaction {
            val revokedCount = identityDao.revokeActiveQrCodesForParticipant(
                participantId = participantId,
                revokedAt = now,
                updatedAt = now,
                updatedByUserId = actorUserId,
            )
            if (revokedCount > 0) {
                syncSecurityDao.insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "participant_qr",
                        recordId = participantId,
                        action = DatabaseConstants.AuditAction.UPDATE,
                        actorUserId = actorUserId,
                        actorDeviceId = actorDeviceId,
                        summary = "$reason ($revokedCount token dicabut)",
                        previousVersion = null,
                        newVersion = null,
                        createdAt = now,
                    ),
                )
                val participantForRevoke = identityDao.getActiveParticipantById(participantId)
                if (participantForRevoke != null) {
                    HostChangeJournalRecorder.recordParticipantChange(
                        db = database,
                        participant = participantForRevoke,
                        operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                        actorUserId = actorUserId,
                        originDeviceId = actorDeviceId,
                        changedAt = now,
                        qrTokenOverride = "",
                    )
                }
            }
            revokedCount
        }
    }

    suspend fun findParticipantByQrPayload(rawPayload: String): QrLookupResult {
        val token = rawPayload.trim()
        if (token.startsWith("POSMAWAR:NET:") || token.startsWith("POSMAWAR:HOST:")) {
            return QrLookupResult.HostConnectionQrDetected
        }
        if (!token.startsWith(IdGenerator.PARTICIPANT_QR_PREFIX)) {
            return QrLookupResult.NotParticipantIdentityQr
        }
        val qr = identityDao.findActiveQrByToken(token) ?: return QrLookupResult.NotFoundOrRevoked
        val participant = identityDao.getActiveParticipantById(qr.participantId)
            ?: return QrLookupResult.NotFoundOrRevoked
        return QrLookupResult.Found(participant = participant, qr = qr)
    }

    suspend fun softDeleteParticipant(
        participantId: String,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
        reason: String = "Diarsipkan oleh petugas",
    ): Boolean {
        val current = identityDao.getActiveParticipantById(participantId) ?: return false
        val now = clock()
        return database.withTransaction {
            val affected = identityDao.softDeleteParticipant(
                participantId = participantId,
                deletedAt = now,
                deletedByUserId = actorUserId,
                updatedAt = now,
            )
            if (affected > 0) {
                syncSecurityDao.insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "participants",
                        recordId = participantId,
                        action = DatabaseConstants.AuditAction.SOFT_DELETE,
                        actorUserId = actorUserId,
                        actorDeviceId = actorDeviceId,
                        summary = "Soft delete peserta '${current.fullName}': $reason",
                        previousVersion = current.version,
                        newVersion = current.version + 1L,
                        createdAt = now,
                    ),
                )
                val archivedParticipant = identityDao.getParticipantByIdIncludingDeleted(participantId) ?: current.copy(
                    isDeleted = true,
                    status = DatabaseConstants.ParticipantStatus.ARSIP,
                    deletedAt = now,
                    deletedByUserId = actorUserId,
                    updatedAt = now,
                    updatedByUserId = actorUserId,
                    version = current.version + 1L,
                )
                HostChangeJournalRecorder.recordParticipantChange(
                    db = database,
                    participant = archivedParticipant,
                    operation = DatabaseConstants.InboundChangeOperation.ARCHIVE,
                    actorUserId = actorUserId,
                    originDeviceId = actorDeviceId,
                    changedAt = now,
                )
            }
            affected > 0
        }
    }

    suspend fun restoreParticipant(
        participantId: String,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ): Boolean {
        val current = identityDao.getParticipantByIdIncludingDeleted(participantId) ?: return false
        if (!current.isDeleted) return false
        val now = clock()
        return database.withTransaction {
            val affected = identityDao.restoreParticipant(
                participantId = participantId,
                updatedAt = now,
                restoredByUserId = actorUserId,
            )
            if (affected > 0) {
                syncSecurityDao.insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "participants",
                        recordId = participantId,
                        action = DatabaseConstants.AuditAction.RESTORE,
                        actorUserId = actorUserId,
                        actorDeviceId = actorDeviceId,
                        summary = "Pemulihan peserta '${current.fullName}' dari arsip soft-delete",
                        previousVersion = current.version,
                        newVersion = current.version + 1L,
                        createdAt = now,
                    ),
                )
                val restoredParticipant = identityDao.getParticipantByIdIncludingDeleted(participantId) ?: current.copy(
                    isDeleted = false,
                    status = DatabaseConstants.ParticipantStatus.AKTIF,
                    deletedAt = null,
                    deletedByUserId = null,
                    updatedAt = now,
                    updatedByUserId = actorUserId,
                    version = current.version + 1L,
                )
                HostChangeJournalRecorder.recordParticipantChange(
                    db = database,
                    participant = restoredParticipant,
                    operation = DatabaseConstants.InboundChangeOperation.RESTORE,
                    actorUserId = actorUserId,
                    originDeviceId = actorDeviceId,
                    changedAt = now,
                )
            }
            affected > 0
        }
    }

    suspend fun getActiveParticipant(participantId: String): ParticipantEntity? =
        identityDao.getActiveParticipantById(participantId)

    suspend fun getParticipantIncludingDeleted(participantId: String): ParticipantEntity? =
        identityDao.getParticipantByIdIncludingDeleted(participantId)

    suspend fun getParticipantFullDetails(participantId: String): ParticipantFullDetails? =
        identityDao.getParticipantFullDetails(participantId)

    suspend fun getFamilyWithParticipants(familyId: String): FamilyWithParticipants? =
        identityDao.getFamilyWithParticipants(familyId)

    suspend fun getActiveFamilyById(familyId: String): FamilyEntity? =
        identityDao.getActiveFamilyById(familyId)

    suspend fun getCategoryHistory(participantId: String): List<ParticipantCategoryHistoryEntity> =
        identityDao.getCategoryHistory(participantId)

    fun observeActivePregnancy(participantId: String): Flow<PregnancyEntity?> {
        return database.categoryDao().observePregnanciesForParticipant(participantId).map { list ->
            list.firstOrNull { !it.isDeleted }
        }
    }

    suspend fun getActivePregnancy(participantId: String): PregnancyEntity? {
        return database.categoryDao().getPregnanciesForParticipant(participantId).firstOrNull { !it.isDeleted }
    }

    /**
     * Menyimpan atau memperbarui catatan kehamilan peserta pada tabel `pregnancies` yang sudah ada
     * tanpa mengubah skema database atau membuat tabel duplikat.
     */
    suspend fun upsertActivePregnancy(
        participantId: String,
        input: PregnancyFormInput,
        actorUserId: String? = null,
        actorDeviceId: String? = null,
    ): PregnancyEntity {
        val categoryDao = database.categoryDao()
        val now = clock()
        val cleanHpht = if (input.isHphtUnknown) {
            null
        } else {
            input.hphtDate?.trim()?.takeIf { it.isNotEmpty() }
        }
        val resolvedEdd = if (cleanHpht != null) {
            ParticipantCategoryHelper.calculateEddFromHpht(cleanHpht)
                ?: input.manualEstimatedDueDate?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            input.manualEstimatedDueDate?.trim()?.takeIf { it.isNotEmpty() }
        }
        val resolvedStatus = input.pregnancyStatus.trim().ifBlank { "AKTIF" }.uppercase(Locale.ROOT)
        val formattedNote = ParticipantCategoryHelper.formatPregnancyRiskNote(
            dataSource = input.dataSource,
            gestationalAgeNote = if (input.isHphtUnknown) input.manualGestationalAgeNote else null,
            note = input.note,
        )

        return database.withTransaction {
            val existing = categoryDao.getPregnanciesForParticipant(participantId).firstOrNull { !it.isDeleted }
            val result = if (existing == null) {
                val created = PregnancyEntity(
                    pregnancyId = IdGenerator.newPermanentId("prg"),
                    participantId = participantId,
                    pregnancyOrder = 1,
                    hphtDate = cleanHpht,
                    estimatedDueDate = resolvedEdd,
                    pregnancyStatus = resolvedStatus,
                    riskNote = formattedNote,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = actorUserId,
                    updatedByUserId = actorUserId,
                    version = 1L,
                )
                categoryDao.insertPregnancy(created)
                created
            } else {
                val updated = existing.copy(
                    hphtDate = cleanHpht,
                    estimatedDueDate = resolvedEdd,
                    pregnancyStatus = resolvedStatus,
                    riskNote = formattedNote,
                    updatedAt = now,
                    updatedByUserId = actorUserId,
                    version = existing.version + 1L,
                )
                categoryDao.updatePregnancy(updated)
                updated
            }

            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "pregnancies",
                    recordId = result.pregnancyId,
                    action = if (existing == null) DatabaseConstants.AuditAction.CREATE else DatabaseConstants.AuditAction.UPDATE,
                    actorUserId = actorUserId,
                    actorDeviceId = actorDeviceId,
                    summary = if (existing == null) {
                        "Pencatatan data kehamilan peserta '$participantId' (status: $resolvedStatus)"
                    } else {
                        "Pembaruan data kehamilan peserta '$participantId' (v${existing.version} -> v${result.version})"
                    },
                    previousVersion = existing?.version,
                    newVersion = result.version,
                    createdAt = now,
                ),
            )
            result
        }
    }
}
