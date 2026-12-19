package com.example.core.sync

import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.HostChangeJournalEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import org.json.JSONObject

/**
 * Pencatat jurnal perubahan transaksional Host (Tahap 8C).
 * Seluruh pemanggilan harus dilakukan di dalam transaksi Room yang sama dengan mutasi domain
 * agar urutan sequence monotonic konsisten dan bebas partial-write.
 *
 * ATURAN KEAMANAN:
 * - Tidak pernah menyimpan PIN hash, token sesi, token pairing, nomor KK, NIK lengkap, atau payload klinis sensitif.
 */
object HostChangeJournalRecorder {

    fun buildSanitizedFamilyPayload(family: FamilyEntity): JSONObject {
        return JSONObject().apply {
            put("familyId", family.familyId)
            put("headOfFamilyName", family.headOfFamilyName)
            put("address", family.address)
            put("rt", family.rt ?: JSONObject.NULL)
            put("rw", family.rw)
            put("village", family.village)
            put("notes", family.notes ?: JSONObject.NULL)
            put("isDeleted", family.isDeleted)
            put("version", family.version)
            put("updatedAt", family.updatedAt)
        }
    }

    fun buildSanitizedParticipantPayload(
        participant: ParticipantEntity,
        primaryContact: String? = null,
        activeQrToken: String? = null,
    ): JSONObject {
        return JSONObject().apply {
            put("participantId", participant.participantId)
            put("familyId", participant.familyId ?: JSONObject.NULL)
            put("participantCode", participant.participantCode)
            put("fullName", participant.fullName)
            put("normalizedName", participant.normalizedName)
            put("gender", participant.gender)
            put("birthDate", participant.birthDate)
            put("primaryCategory", participant.primaryCategory)
            put("address", participant.address)
            put("status", participant.status)
            put("guardianName", participant.guardianName ?: JSONObject.NULL)
            put("guardianRelationship", participant.guardianRelationship ?: JSONObject.NULL)
            put("registrationNote", participant.registrationNote ?: JSONObject.NULL)
            put("primaryContact", primaryContact?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("qrToken", activeQrToken?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("isDeleted", participant.isDeleted)
            put("version", participant.version)
            put("updatedAt", participant.updatedAt)
        }
    }

    fun buildSanitizedSessionPayload(session: PosyanduSessionEntity): JSONObject {
        return JSONObject().apply {
            put("sessionId", session.sessionId)
            put("sessionCode", session.sessionCode)
            put("sessionDate", session.sessionDate)
            put("title", session.title)
            put("locationName", session.locationName)
            put("status", DatabaseConstants.SessionStatus.normalizeCanonical(session.status))
            put("targetCategoryScope", session.targetCategoryScope)
            put("notes", session.notes ?: JSONObject.NULL)
            put("personInChargeUserId", session.personInChargeUserId ?: JSONObject.NULL)
            put("isDeleted", session.isDeleted)
            put("version", session.version)
            put("updatedAt", session.updatedAt)
        }
    }

    suspend fun recordFamilyChange(
        db: PosMawarHostDatabase,
        family: FamilyEntity,
        operation: String,
        actorUserId: String?,
        originDeviceId: String?,
        changedAt: Long = family.updatedAt,
    ): Long {
        val isTombstone = family.isDeleted ||
            operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE ||
            operation == DatabaseConstants.InboundChangeOperation.ARCHIVE
        val payload = if (operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE) {
            JSONObject().apply {
                put("familyId", family.familyId)
                put("isDeleted", true)
                put("version", family.version)
            }.toString()
        } else {
            buildSanitizedFamilyPayload(family).toString()
        }
        return db.syncSecurityDao().insertHostChangeJournal(
            HostChangeJournalEntity(
                changeId = IdGenerator.newPermanentId("chg"),
                entityType = DatabaseConstants.InboundSyncEntityType.FAMILY,
                entityId = family.familyId,
                operation = operation,
                entityVersion = family.version,
                payloadJson = payload,
                tombstone = isTombstone,
                actorUserId = actorUserId,
                originDeviceId = originDeviceId,
                changedAt = changedAt,
            ),
        )
    }

    suspend fun recordParticipantChange(
        db: PosMawarHostDatabase,
        participant: ParticipantEntity,
        operation: String,
        actorUserId: String?,
        originDeviceId: String?,
        changedAt: Long = participant.updatedAt,
        primaryContactOverride: String? = null,
        qrTokenOverride: String? = null,
    ): Long {
        val isTombstone = participant.isDeleted ||
            operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE ||
            operation == DatabaseConstants.InboundChangeOperation.ARCHIVE

        val payload = if (operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE) {
            JSONObject().apply {
                put("participantId", participant.participantId)
                put("isDeleted", true)
                put("version", participant.version)
            }.toString()
        } else {
            val contact = primaryContactOverride ?: db.identityDao()
                .getActiveContactsForParticipant(participant.participantId)
                .firstOrNull { it.isPrimary }
                ?.contactValue
            val qr = qrTokenOverride ?: db.identityDao()
                .getQrCodesForParticipant(participant.participantId)
                .firstOrNull { it.isActive && !it.isDeleted }
                ?.qrToken
            buildSanitizedParticipantPayload(
                participant = participant,
                primaryContact = contact,
                activeQrToken = qr,
            ).toString()
        }

        return db.syncSecurityDao().insertHostChangeJournal(
            HostChangeJournalEntity(
                changeId = IdGenerator.newPermanentId("chg"),
                entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                entityId = participant.participantId,
                operation = operation,
                entityVersion = participant.version,
                payloadJson = payload,
                tombstone = isTombstone,
                actorUserId = actorUserId,
                originDeviceId = originDeviceId,
                changedAt = changedAt,
            ),
        )
    }

    suspend fun recordSessionChange(
        db: PosMawarHostDatabase,
        session: PosyanduSessionEntity,
        operation: String,
        actorUserId: String?,
        originDeviceId: String?,
        changedAt: Long = session.updatedAt,
    ): Long {
        val isTombstone = session.isDeleted ||
            operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE
        val payload = if (operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE) {
            JSONObject().apply {
                put("sessionId", session.sessionId)
                put("isDeleted", true)
                put("version", session.version)
            }.toString()
        } else {
            buildSanitizedSessionPayload(session).toString()
        }
        return db.syncSecurityDao().insertHostChangeJournal(
            HostChangeJournalEntity(
                changeId = IdGenerator.newPermanentId("chg"),
                entityType = DatabaseConstants.InboundSyncEntityType.SESSION,
                entityId = session.sessionId,
                operation = operation,
                entityVersion = session.version,
                payloadJson = payload,
                tombstone = isTombstone,
                actorUserId = actorUserId,
                originDeviceId = originDeviceId,
                changedAt = changedAt,
            ),
        )
    }
}
