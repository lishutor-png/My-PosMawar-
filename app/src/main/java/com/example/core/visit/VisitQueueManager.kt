package com.example.core.visit

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.example.core.auth.AuthorizationException
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.model.ParticipantCategory
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.EntityNotFoundException
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.DeviceEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.UserEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.data.local.host.entity.VisitEventEntity
import com.example.data.local.host.entity.VisitLeaseEntity
import com.example.data.local.host.entity.VisitStationEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import java.util.Locale

data class ParticipantRegistrationLookupItem(
    val participantId: String,
    val participantCode: String,
    val fullName: String,
    val category: String,
    val categoryLabel: String,
    val gender: String,
    val birthDate: String,
    val guardianName: String?,
    val status: String,
    val matchedByQr: Boolean,
    val alreadyRegisteredVisitId: String?,
    val alreadyRegisteredQueueNumber: Int?,
    val alreadyRegisteredStatus: String?,
)

data class VisitLeaseSummary(
    val leaseId: String,
    val visitId: String,
    val sessionId: String,
    val stationType: String,
    val stationLabel: String,
    val userId: String,
    val userName: String,
    val deviceId: String,
    val deviceName: String?,
    val claimedAt: Long,
    val expiresAt: Long,
    val lastRenewedAt: Long,
    val releasedAt: Long?,
    val releaseReason: String?,
    val isActive: Boolean,
)

data class StationQueueEntrySummary(
    val stationId: String,
    val visitId: String,
    val sessionId: String,
    val stationType: String,
    val stationLabel: String,
    val stageOrder: Int,
    val queueNumber: Int,
    val visitQueueNumber: Int,
    val queueStatus: String,
    val queueStatusLabel: String,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val categoryAtVisit: String,
    val categoryLabel: String,
    val visitStatus: String,
    val currentStage: String,
    val queuedAt: Long,
    val startedAt: Long?,
    val finishedAt: Long?,
    val handledByUserId: String?,
    val handledByName: String?,
    val completedByUserId: String?,
    val completedByName: String?,
    val notes: String?,
    val activeLease: VisitLeaseSummary?,
)

data class VisitEventSummary(
    val eventId: String,
    val visitId: String,
    val sessionId: String?,
    val eventType: String,
    val eventDetail: String?,
    val previousStatus: String?,
    val newStatus: String?,
    val stationType: String?,
    val actorUserId: String?,
    val actorName: String?,
    val actorDeviceId: String?,
    val occurredAt: Long,
)

data class VisitSummary(
    val visitId: String,
    val sessionId: String,
    val sessionCode: String,
    val sessionTitle: String,
    val sessionStatus: String,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val categoryAtVisit: String,
    val categoryLabel: String,
    val queueNumber: Int,
    val visitStatus: String,
    val visitStatusLabel: String,
    val currentStage: String,
    val currentStageLabel: String,
    val arrivedAt: Long,
    val registeredAt: Long,
    val completedAt: Long?,
    val cancelledAt: Long?,
    val cancellationReason: String?,
    val cancelledByName: String?,
    val registeredByUserId: String?,
    val registeredByName: String?,
    val registeredDeviceId: String?,
    val notes: String?,
    val activeLease: VisitLeaseSummary?,
    val currentStationQueueNumber: Int?,
    val version: Long = 1L,
)

data class VisitDetailBundle(
    val visit: VisitSummary,
    val stations: List<StationQueueEntrySummary>,
    val events: List<VisitEventSummary>,
    val leaseHistory: List<VisitLeaseSummary>,
)

data class StationQueueBucket(
    val stationType: String,
    val stationLabel: String,
    val waiting: List<StationQueueEntrySummary>,
    val inProgress: List<StationQueueEntrySummary>,
    val completed: List<StationQueueEntrySummary>,
)

data class SessionQueuesSnapshot(
    val sessionId: String,
    val sessionCode: String,
    val sessionTitle: String,
    val sessionStatus: String,
    val measurement: StationQueueBucket,
    val examination: StationQueueBucket,
    val service: StationQueueBucket,
    val totalActiveLeases: Int,
) {
    fun bucketFor(stationType: String): StationQueueBucket = when (stationType.trim().uppercase(Locale.ROOT)) {
        DatabaseConstants.VisitStage.EXAMINATION -> examination
        DatabaseConstants.VisitStage.SERVICE -> service
        else -> measurement
    }
}

class VisitConflictException(
    val code: String,
    override val message: String,
    val blockingId: String? = null,
) : IllegalStateException(message)

/**
 * Mesin inti Pendaftaran Kunjungan, Antrean Stasiun, dan Klaim/Lease Atomik (Tahap 7B-1).
 *
 * ATURAN KETAT:
 * - Seluruh operasi mutasi & pembacaan otoritatif wajib melewati evaluasi RBAC granular default-deny.
 * - Tidak ada penilaian/form medis/klinis di sini; hanya mengelola registrasi kunjungan & workflow antrean.
 * - Satu peserta hanya boleh memiliki satu kunjungan aktif per sesi Posyandu (peserta yang sama boleh
 *   mengikuti sesi lain pada tanggal berbeda).
 * - Klaim tahap layanan dikunci secara atomik melalui tabel `visit_leases` dan indeks unik SQLite
 *   `active_lease_key` dengan referensi jam Host otoritatif.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class VisitQueueManager(
    private val databaseController: HostDatabaseController,
    private val userAuthManager: UserAuthAccountManager,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    fun observeVisitsForSession(sessionId: String): Flow<List<VisitSummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            combine(
                db.activityDao().observeVisitsForSession(sessionId),
                db.activityDao().observeStationsForSession(sessionId),
                db.activityDao().observeActiveLeasesForSession(sessionId),
            ) { visits, _, _ ->
                buildVisitSummaries(db, sessionId, visits)
            }
        }
    }

    fun observeSessionQueues(sessionId: String): Flow<SessionQueuesSnapshot?> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            combine(
                db.activityDao().observeVisitsForSession(sessionId),
                db.activityDao().observeStationsForSession(sessionId),
                db.activityDao().observeActiveLeasesForSession(sessionId),
            ) { _, _, _ ->
                buildSessionQueuesSnapshotOrNull(db, sessionId, nowMillis = clock())
            }
        }
    }

    fun observeVisitDetail(visitId: String): Flow<VisitDetailBundle?> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            combine(
                db.activityDao().observeStationsForVisit(visitId),
                db.activityDao().observeEventsForVisit(visitId),
            ) { _, _ ->
                buildVisitDetailOrNull(db, visitId)
            }
        }
    }

    suspend fun searchParticipantsForRegistration(
        actorSessionToken: String,
        sessionId: String,
        rawQuery: String = "",
        actorDeviceId: String? = null,
    ): List<ParticipantRegistrationLookupItem> {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_REGISTER,
            expectedDeviceId = actorDeviceId,
        )

        val db = databaseController.hostDatabase
        val session = db.activityDao().getActiveSessionById(sessionId)
            ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")

        val query = rawQuery.trim()
        val existingVisitsByParticipant = db.activityDao().getVisitsForSession(session.sessionId)
            .filter { !DatabaseConstants.VisitStatus.isCancelledLike(it.visitStatus) }
            .associateBy { it.participantId }

        if (query.startsWith(PREFIX_QR_PAIRING, ignoreCase = true) ||
            query.startsWith("POSMAWAR:NET:", ignoreCase = true)
        ) {
            throw IllegalArgumentException(
                "QR yang dipindai adalah QR koneksi Host, bukan QR identitas peserta (POSMAWAR:PID:...).",
            )
        }

        if (query.startsWith(PREFIX_QR_GENERAL, ignoreCase = true)) {
            if (!query.startsWith(PREFIX_QR_PARTICIPANT, ignoreCase = true)) {
                throw IllegalArgumentException(
                    "Format QR tidak dikenali sebagai QR Identitas PosMawar (harus diawali POSMAWAR:PID:).",
                )
            }
            val qrRecord = db.identityDao().findActiveQrByToken(query)
                ?: throw IllegalArgumentException(
                    "QR identitas peserta tidak aktif, sudah dicabut, atau tidak terdaftar.",
                )
            val participant = db.identityDao().getActiveParticipantById(qrRecord.participantId)
                ?: throw EntityNotFoundException("Data peserta untuk QR ini tidak ditemukan atau sudah diarsipkan.")
            if (participant.status != DatabaseConstants.ParticipantStatus.AKTIF) {
                throw IllegalArgumentException(
                    "Peserta '${participant.fullName}' berstatus ${participant.status} dan tidak dapat didaftarkan.",
                )
            }
            return listOf(
                toLookupItem(
                    participant = participant,
                    matchedByQr = true,
                    existingVisit = existingVisitsByParticipant[participant.participantId],
                ),
            )
        }

        val activeParticipants = db.identityDao().getAllActiveParticipants()
            .filter { !it.isDeleted && it.status == DatabaseConstants.ParticipantStatus.AKTIF }

        val filtered = if (query.isEmpty()) {
            activeParticipants.take(40)
        } else {
            val lower = query.lowercase(Locale.ROOT)
            activeParticipants.filter { p ->
                p.fullName.lowercase(Locale.ROOT).contains(lower) ||
                    p.participantCode.lowercase(Locale.ROOT).contains(lower) ||
                    (p.guardianName?.lowercase(Locale.ROOT)?.contains(lower) == true)
            }.take(40)
        }

        return filtered.map { p ->
            toLookupItem(
                participant = p,
                matchedByQr = false,
                existingVisit = existingVisitsByParticipant[p.participantId],
            )
        }
    }

    suspend fun registerVisit(
        actorSessionToken: String,
        sessionId: String,
        participantIdOrQr: String,
        notes: String? = null,
        actorDeviceId: String? = null,
    ): VisitDetailBundle {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_REGISTER,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val rawTarget = participantIdOrQr.trim()
        require(rawTarget.isNotEmpty()) { "Pilih peserta atau pindai QR identitas terlebih dahulu." }

        if (rawTarget.startsWith(PREFIX_QR_PAIRING, ignoreCase = true) ||
            rawTarget.startsWith("POSMAWAR:NET:", ignoreCase = true)
        ) {
            throw IllegalArgumentException(
                "QR koneksi Host tidak dapat digunakan untuk pendaftaran kunjungan peserta.",
            )
        }

        val participant = if (rawTarget.startsWith(PREFIX_QR_GENERAL, ignoreCase = true)) {
            if (!rawTarget.startsWith(PREFIX_QR_PARTICIPANT, ignoreCase = true)) {
                throw IllegalArgumentException("Format QR identitas harus diawali POSMAWAR:PID:.")
            }
            val qr = db.identityDao().findActiveQrByToken(rawTarget)
                ?: throw IllegalArgumentException("QR identitas peserta tidak aktif atau telah dicabut.")
            db.identityDao().getActiveParticipantById(qr.participantId)
                ?: throw EntityNotFoundException("Peserta untuk QR identitas ini tidak ditemukan.")
        } else {
            db.identityDao().getActiveParticipantById(rawTarget)
                ?: throw EntityNotFoundException("Peserta aktif '$rawTarget' tidak ditemukan.")
        }

        if (participant.isDeleted || participant.status != DatabaseConstants.ParticipantStatus.AKTIF) {
            throw IllegalArgumentException(
                "Peserta '${participant.fullName}' berstatus ${participant.status} sehingga tidak dapat mengikuti sesi.",
            )
        }

        val session = db.activityDao().getActiveSessionById(sessionId)
            ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")
        if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
            val canonical = DatabaseConstants.SessionStatus.normalizeCanonical(session.status)
            throw VisitConflictException(
                code = "SESSION_NOT_OPEN",
                message = "Pendaftaran kunjungan hanya diizinkan pada sesi berstatus Terbuka (OPEN). Sesi ini berstatus ${DatabaseConstants.SessionStatus.displayLabel(canonical)}.",
                blockingId = session.sessionId,
            )
        }

        val cleanNotes = notes?.trim()?.takeIf { it.isNotEmpty() }
        val now = clock()

        val createdVisitId = try {
            db.withTransaction {
                val freshSession = db.activityDao().getActiveSessionById(sessionId)
                    ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")
                if (!DatabaseConstants.SessionStatus.isOpenLike(freshSession.status)) {
                    throw VisitConflictException(
                        code = "SESSION_NOT_OPEN",
                        message = "Sesi Posyandu tidak dalam status Terbuka (OPEN).",
                        blockingId = freshSession.sessionId,
                    )
                }

                val existing = db.activityDao().findActiveVisitInSession(
                    sessionId = freshSession.sessionId,
                    participantId = participant.participantId,
                )
                if (existing != null) {
                    throw VisitConflictException(
                        code = "DUPLICATE_ACTIVE_VISIT",
                        message = "Peserta '${participant.fullName}' sudah terdaftar aktif pada sesi ini (Antrean #${existing.queueNumber}).",
                        blockingId = existing.visitId,
                    )
                }

                val nextVisitQueue = db.activityDao().getMaxQueueNumberInSession(freshSession.sessionId) + 1
                val nextMeasurementQueue = db.activityDao().getMaxStationQueueNumber(
                    sessionId = freshSession.sessionId,
                    stationCode = DatabaseConstants.VisitStage.MEASUREMENT,
                ) + 1

                val visit = VisitEntity(
                    visitId = IdGenerator.newPermanentId("vis"),
                    sessionId = freshSession.sessionId,
                    participantId = participant.participantId,
                    categoryAtVisit = participant.primaryCategory,
                    queueNumber = nextVisitQueue,
                    visitStatus = DatabaseConstants.VisitStatus.REGISTERED,
                    arrivedAt = now,
                    recordedByUserId = actor.user.userId,
                    recordedDeviceId = resolvedDeviceId,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = actor.user.userId,
                    updatedByUserId = actor.user.userId,
                    version = 1L,
                    activeRegistrationKey = "${freshSession.sessionId}:${participant.participantId}",
                    participantCode = participant.participantCode,
                    currentStage = DatabaseConstants.VisitStage.REGISTRATION,
                    registeredAt = now,
                    registeredByUserId = actor.user.userId,
                    registeredDeviceId = resolvedDeviceId,
                    notes = cleanNotes,
                )
                db.activityDao().insertVisitRaw(visit)

                db.activityDao().insertVisitStation(
                    VisitStationEntity(
                        stationId = IdGenerator.newPermanentId("stn"),
                        visitId = visit.visitId,
                        stationCode = DatabaseConstants.VisitStage.REGISTRATION,
                        stationStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                        handledByUserId = actor.user.userId,
                        startedAt = now,
                        finishedAt = now,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actor.user.userId,
                        updatedByUserId = actor.user.userId,
                        version = 1L,
                        sessionId = freshSession.sessionId,
                        stageOrder = DatabaseConstants.VisitStage.stageOrder(DatabaseConstants.VisitStage.REGISTRATION),
                        queueNumber = nextVisitQueue,
                        queueStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                        queuedAt = now,
                        completedByUserId = actor.user.userId,
                        completedDeviceId = resolvedDeviceId,
                        notes = cleanNotes,
                    ),
                )

                db.activityDao().insertVisitStation(
                    VisitStationEntity(
                        stationId = IdGenerator.newPermanentId("stn"),
                        visitId = visit.visitId,
                        stationCode = DatabaseConstants.VisitStage.MEASUREMENT,
                        stationStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                        handledByUserId = null,
                        startedAt = null,
                        finishedAt = null,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actor.user.userId,
                        updatedByUserId = actor.user.userId,
                        version = 1L,
                        sessionId = freshSession.sessionId,
                        stageOrder = DatabaseConstants.VisitStage.stageOrder(DatabaseConstants.VisitStage.MEASUREMENT),
                        queueNumber = nextMeasurementQueue,
                        queueStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                        queuedAt = now,
                        notes = null,
                    ),
                )

                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = visit.visitId,
                        eventType = DatabaseConstants.VisitEventType.REGISTERED,
                        eventDetail = "Peserta '${participant.fullName}' (${participant.participantCode}) didaftarkan ke sesi '${freshSession.sessionCode}' dengan antrean kunjungan #$nextVisitQueue.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = freshSession.sessionId,
                        previousStatus = null,
                        newStatus = DatabaseConstants.VisitStatus.REGISTERED,
                        stationType = DatabaseConstants.VisitStage.REGISTRATION,
                    ),
                )

                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = visit.visitId,
                        eventType = DatabaseConstants.VisitEventType.QUEUED_TO_STATION,
                        eventDetail = "Masuk antrean Meja Pengukuran #$nextMeasurementQueue.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now + 1L,
                        sessionId = freshSession.sessionId,
                        previousStatus = DatabaseConstants.VisitStatus.REGISTERED,
                        newStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                        stationType = DatabaseConstants.VisitStage.MEASUREMENT,
                    ),
                )

                db.syncSecurityDao().insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "visits",
                        recordId = visit.visitId,
                        action = DatabaseConstants.AuditAction.VISIT_REGISTERED,
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        summary = "Pendaftaran kunjungan '${participant.fullName}' (${participant.participantCode}) pada sesi '${freshSession.sessionCode}' antrean #$nextVisitQueue (Pengukuran #$nextMeasurementQueue).",
                        previousVersion = null,
                        newVersion = 1L,
                        createdAt = now,
                    ),
                )

                visit.visitId
            }
        } catch (ex: SQLiteConstraintException) {
            val existing = db.activityDao().findActiveVisitInSession(session.sessionId, participant.participantId)
            throw VisitConflictException(
                code = "DUPLICATE_ACTIVE_VISIT",
                message = "Peserta '${participant.fullName}' sudah memiliki kunjungan aktif pada sesi ini.",
                blockingId = existing?.visitId,
            )
        }

        return buildVisitDetailOrNull(db, createdVisitId)
            ?: throw EntityNotFoundException("Kunjungan yang baru didaftarkan tidak ditemukan.")
    }

    suspend fun cancelVisit(
        actorSessionToken: String,
        visitId: String,
        reason: String,
        actorDeviceId: String? = null,
    ): VisitDetailBundle {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_CANCEL,
            expectedDeviceId = actorDeviceId,
        )
        val cleanReason = reason.trim()
        require(cleanReason.length >= 3) {
            "Alasan pembatalan kunjungan wajib diisi minimal 3 karakter."
        }

        val db = databaseController.hostDatabase
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val now = clock()

        db.withTransaction {
            cleanupExpiredLeasesLocked(db, now)

            val visit = db.activityDao().getActiveVisitById(visitId)
                ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")

            val canonicalStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            if (canonicalStatus == DatabaseConstants.VisitStatus.COMPLETED) {
                throw VisitConflictException(
                    code = "CANNOT_CANCEL_COMPLETED_VISIT",
                    message = "Kunjungan yang sudah selesai (COMPLETED) tidak dapat dibatalkan.",
                    blockingId = visit.visitId,
                )
            }
            if (canonicalStatus == DatabaseConstants.VisitStatus.CANCELLED) {
                throw VisitConflictException(
                    code = "ALREADY_CANCELLED",
                    message = "Kunjungan ini sudah berstatus dibatalkan.",
                    blockingId = visit.visitId,
                )
            }

            val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
            if (activeLease != null && activeLease.userId != actor.user.userId) {
                val holderName = db.managementDao().getActiveUserById(activeLease.userId)?.fullName ?: activeLease.userId
                throw VisitConflictException(
                    code = "VISIT_LOCKED_BY_OTHER",
                    message = "Kunjungan sedang diklaim oleh $holderName pada stasiun ${DatabaseConstants.VisitStage.displayLabel(activeLease.stationType)}. Lepaskan klaim terlebih dahulu sebelum membatalkan.",
                    blockingId = activeLease.leaseId,
                )
            }

            if (activeLease != null) {
                db.activityDao().updateVisitLease(
                    activeLease.copy(
                        isActive = false,
                        activeLeaseKey = null,
                        releasedAt = now,
                        releaseReason = "VISIT_CANCELLED",
                        version = activeLease.version + 1L,
                    ),
                )
            }

            val stations = db.activityDao().getStationsForVisit(visit.visitId)
            stations.filter {
                it.queueStatus == DatabaseConstants.StationQueueStatus.QUEUED ||
                    it.queueStatus == DatabaseConstants.StationQueueStatus.CLAIMED ||
                    it.queueStatus == DatabaseConstants.StationQueueStatus.IN_PROGRESS
            }.forEach { st ->
                db.activityDao().updateVisitStation(
                    st.copy(
                        queueStatus = DatabaseConstants.StationQueueStatus.CANCELLED,
                        stationStatus = DatabaseConstants.VisitStatus.CANCELLED,
                        updatedAt = now,
                        updatedByUserId = actor.user.userId,
                        version = st.version + 1L,
                    ),
                )
            }

            val updatedVisit = visit.copy(
                visitStatus = DatabaseConstants.VisitStatus.CANCELLED,
                activeRegistrationKey = null,
                cancelledAt = now,
                cancelledByUserId = actor.user.userId,
                cancellationReason = cleanReason,
                updatedAt = now,
                updatedByUserId = actor.user.userId,
                version = visit.version + 1L,
            )
            db.activityDao().updateVisitRaw(updatedVisit)

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = DatabaseConstants.VisitEventType.CANCELLED,
                    eventDetail = "Kunjungan dibatalkan oleh ${actor.user.fullName}. Alasan: $cleanReason",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = visit.sessionId,
                    previousStatus = canonicalStatus,
                    newStatus = DatabaseConstants.VisitStatus.CANCELLED,
                    stationType = visit.currentStage,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "visits",
                    recordId = visit.visitId,
                    action = DatabaseConstants.AuditAction.VISIT_CANCELLED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Pembatalan kunjungan #${visit.queueNumber}: $cleanReason",
                    previousVersion = visit.version,
                    newVersion = updatedVisit.version,
                    createdAt = now,
                ),
            )
        }

        return buildVisitDetailOrNull(db, visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
    }

    /**
     * Memperbarui catatan/data pendaftaran kunjungan tersimpan dengan validasi RBAC,
     * alasan koreksi wajib, optimistic locking (expectedVersion), VisitEvent, dan AuditLog.
     */
    suspend fun updateVisitDetails(
        actorSessionToken: String,
        visitId: String,
        notes: String?,
        correctionReason: String,
        expectedVersion: Long? = null,
        actorDeviceId: String? = null,
    ): VisitDetailBundle {
        val db = databaseController.hostDatabase
        val existing = db.activityDao().getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan '$visitId' tidak ditemukan.")

        val canonicalStatus = DatabaseConstants.VisitStatus.normalizeCanonical(existing.visitStatus)
        val requiredPerm = if (canonicalStatus == DatabaseConstants.VisitStatus.COMPLETED) {
            PosMawarPermission.VISITS_CORRECT_COMPLETED
        } else {
            PosMawarPermission.VISITS_REGISTER
        }
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = requiredPerm,
            expectedDeviceId = actorDeviceId,
        )
        require(canonicalStatus != DatabaseConstants.VisitStatus.CANCELLED) {
            "Kunjungan yang sudah dibatalkan tidak dapat diubah."
        }
        val cleanReason = correctionReason.trim()
        require(cleanReason.length >= 3) {
            "Alasan koreksi kunjungan wajib diisi (minimal 3 karakter)."
        }
        val cleanNotes = notes?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val now = clock()

        db.withTransaction {
            val current = db.activityDao().getActiveVisitById(visitId)
                ?: throw EntityNotFoundException("Kunjungan '$visitId' tidak ditemukan.")
            if (expectedVersion != null && current.version != expectedVersion) {
                throw VisitConflictException(
                    code = "VISIT_VERSION_CONFLICT",
                    message = "Data kunjungan telah berubah di Host (versi ${current.version} vs $expectedVersion). Muat ulang sebelum menyimpan perubahan.",
                )
            }
            val currentStatus = DatabaseConstants.VisitStatus.normalizeCanonical(current.visitStatus)
            require(currentStatus != DatabaseConstants.VisitStatus.CANCELLED) {
                "Kunjungan yang sudah dibatalkan tidak dapat diubah."
            }
            val prevNotes = current.notes?.takeIf { it.isNotBlank() } ?: "-"
            val nextNotes = cleanNotes ?: "-"
            val updatedVisit = current.copy(
                notes = cleanNotes,
                updatedAt = now,
                updatedByUserId = actor.user.userId,
                version = current.version + 1L,
            )
            db.activityDao().updateVisitRaw(updatedVisit)

            val summaryDetail = "Koreksi kunjungan #${current.queueNumber} oleh ${actor.user.fullName} " +
                "(alasan: $cleanReason). Catatan: [$prevNotes] -> [$nextNotes]."

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = current.visitId,
                    eventType = DatabaseConstants.VisitEventType.VISIT_CORRECTED,
                    eventDetail = summaryDetail,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = current.sessionId,
                    previousStatus = currentStatus,
                    newStatus = currentStatus,
                    stationType = current.currentStage,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "visits",
                    recordId = current.visitId,
                    action = DatabaseConstants.AuditAction.VISIT_CORRECTED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = summaryDetail,
                    previousVersion = current.version,
                    newVersion = updatedVisit.version,
                    createdAt = now,
                ),
            )
        }

        return buildVisitDetailOrNull(db, visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
    }

    suspend fun claimVisitStage(
        actorSessionToken: String,
        visitId: String,
        stationType: String,
        leaseDurationMs: Long = DEFAULT_LEASE_DURATION_MS,
        actorDeviceId: String? = null,
    ): VisitDetailBundle {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_CLAIM,
            expectedDeviceId = actorDeviceId,
        )
        val cleanStation = stationType.trim().uppercase(Locale.ROOT)
        require(DatabaseConstants.VisitStage.isValidServiceStation(cleanStation)) {
            "Jenis stasiun tidak valid: '$stationType'. Gunakan MEASUREMENT, EXAMINATION, atau SERVICE."
        }
        val effectiveDuration = leaseDurationMs.coerceIn(MIN_LEASE_DURATION_MS, MAX_LEASE_DURATION_MS)
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        try {
            db.withTransaction {
                cleanupExpiredLeasesLocked(db, now)

                val visit = db.activityDao().getActiveVisitById(visitId)
                    ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
                val canonicalVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
                if (canonicalVisitStatus == DatabaseConstants.VisitStatus.COMPLETED ||
                    canonicalVisitStatus == DatabaseConstants.VisitStatus.CANCELLED
                ) {
                    throw VisitConflictException(
                        code = "VISIT_NOT_ACTIVE",
                        message = "Kunjungan berstatus ${DatabaseConstants.VisitStatus.displayLabel(canonicalVisitStatus)} dan tidak dapat diklaim.",
                        blockingId = visit.visitId,
                    )
                }

                val session = db.activityDao().getActiveSessionById(visit.sessionId)
                    ?: throw EntityNotFoundException("Sesi Posyandu untuk kunjungan ini tidak ditemukan.")
                if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                    throw VisitConflictException(
                        code = "SESSION_NOT_OPEN",
                        message = "Klaim antrean hanya dapat dilakukan saat sesi berstatus Terbuka (OPEN).",
                        blockingId = session.sessionId,
                    )
                }

                val station = db.activityDao().getStationForVisitAndCode(visit.visitId, cleanStation)
                    ?: throw VisitConflictException(
                        code = "INVALID_STAGE_FOR_CLAIM",
                        message = "Kunjungan ini belum memasuki antrean ${DatabaseConstants.VisitStage.displayLabel(cleanStation)}. Tahap sebelumnya harus diselesaikan terlebih dahulu.",
                        blockingId = visit.visitId,
                    )
                if (station.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED) {
                    throw VisitConflictException(
                        code = "STAGE_ALREADY_COMPLETED",
                        message = "Tahap ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} pada kunjungan ini sudah selesai.",
                        blockingId = station.stationId,
                    )
                }
                if (station.queueStatus == DatabaseConstants.StationQueueStatus.CANCELLED) {
                    throw VisitConflictException(
                        code = "STAGE_CANCELLED",
                        message = "Tahap ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} sudah dibatalkan.",
                        blockingId = station.stationId,
                    )
                }

                val existingLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
                if (existingLease != null) {
                    val holderName = db.managementDao().getActiveUserById(existingLease.userId)?.fullName
                        ?: existingLease.userId
                    throw VisitConflictException(
                        code = "VISIT_ALREADY_CLAIMED",
                        message = "Kunjungan sedang diklaim oleh $holderName pada stasiun ${DatabaseConstants.VisitStage.displayLabel(existingLease.stationType)}. Tunggu hingga selesai, dilepas, atau masa klaim kedaluwarsa.",
                        blockingId = existingLease.leaseId,
                    )
                }

                val newLease = VisitLeaseEntity(
                    leaseId = IdGenerator.newPermanentId("lse"),
                    visitId = visit.visitId,
                    sessionId = visit.sessionId,
                    stationType = cleanStation,
                    userId = actor.user.userId,
                    deviceId = resolvedDeviceId,
                    activeLeaseKey = visit.visitId,
                    claimedAt = now,
                    expiresAt = now + effectiveDuration,
                    lastRenewedAt = now,
                    isActive = true,
                    version = 1L,
                )
                db.activityDao().insertVisitLease(newLease)

                val prevQueueStatus = station.queueStatus
                db.activityDao().updateVisitStation(
                    station.copy(
                        queueStatus = DatabaseConstants.StationQueueStatus.CLAIMED,
                        stationStatus = DatabaseConstants.StationQueueStatus.CLAIMED,
                        handledByUserId = actor.user.userId,
                        updatedAt = now,
                        updatedByUserId = actor.user.userId,
                        version = station.version + 1L,
                    ),
                )

                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = visit.visitId,
                        eventType = DatabaseConstants.VisitEventType.CLAIMED,
                        eventDetail = "Diklaim oleh ${actor.user.fullName} pada stasiun ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} (antrean #${station.queueNumber}).",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = visit.sessionId,
                        previousStatus = prevQueueStatus,
                        newStatus = DatabaseConstants.StationQueueStatus.CLAIMED,
                        stationType = cleanStation,
                    ),
                )

                db.syncSecurityDao().insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "visit_leases",
                        recordId = newLease.leaseId,
                        action = DatabaseConstants.AuditAction.VISIT_CLAIMED,
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        summary = "Klaim kunjungan #${visit.queueNumber} pada stasiun $cleanStation oleh '${actor.user.fullName}'.",
                        previousVersion = null,
                        newVersion = 1L,
                        createdAt = now,
                    ),
                )
            }
        } catch (_: SQLiteConstraintException) {
            throw VisitConflictException(
                code = "VISIT_ALREADY_CLAIMED",
                message = "Kunjungan baru saja diklaim oleh perangkat lain secara bersamaan.",
            )
        }

        return buildVisitDetailOrNull(db, visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
    }

    suspend fun renewLease(
        actorSessionToken: String,
        visitId: String,
        leaseDurationMs: Long = DEFAULT_LEASE_DURATION_MS,
        actorDeviceId: String? = null,
    ): VisitDetailBundle {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_CLAIM,
            expectedDeviceId = actorDeviceId,
        )
        val effectiveDuration = leaseDurationMs.coerceIn(MIN_LEASE_DURATION_MS, MAX_LEASE_DURATION_MS)
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            cleanupExpiredLeasesLocked(db, now)

            val activeLease = db.activityDao().getActiveLeaseForVisit(visitId)
                ?: throw VisitConflictException(
                    code = "NO_ACTIVE_LEASE",
                    message = "Tidak ada klaim aktif pada kunjungan ini (kemungkinan sudah dilepas atau kedaluwarsa).",
                )

            if (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId) {
                throw VisitConflictException(
                    code = "LEASE_NOT_OWNED",
                    message = "Hanya pemegang klaim aktif saat ini yang dapat memperpanjang waktu klaim.",
                    blockingId = activeLease.leaseId,
                )
            }

            val renewed = activeLease.copy(
                expiresAt = now + effectiveDuration,
                lastRenewedAt = now,
                version = activeLease.version + 1L,
            )
            db.activityDao().updateVisitLease(renewed)

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visitId,
                    eventType = DatabaseConstants.VisitEventType.LEASE_RENEWED,
                    eventDetail = "Masa klaim stasiun ${DatabaseConstants.VisitStage.displayLabel(activeLease.stationType)} diperpanjang oleh ${actor.user.fullName}.",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = activeLease.sessionId,
                    stationType = activeLease.stationType,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "visit_leases",
                    recordId = renewed.leaseId,
                    action = DatabaseConstants.AuditAction.VISIT_LEASE_RENEWED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Perpanjangan klaim kunjungan '${activeLease.visitId}' oleh '${actor.user.fullName}'.",
                    previousVersion = activeLease.version,
                    newVersion = renewed.version,
                    createdAt = now,
                ),
            )
        }

        return buildVisitDetailOrNull(db, visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
    }

    suspend fun releaseLease(
        actorSessionToken: String,
        visitId: String,
        reason: String? = null,
        actorDeviceId: String? = null,
    ): VisitDetailBundle {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_RELEASE_CLAIM,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() } ?: "MANUAL_RELEASE"

        db.withTransaction {
            cleanupExpiredLeasesLocked(db, now)

            val activeLease = db.activityDao().getActiveLeaseForVisit(visitId)
                ?: throw VisitConflictException(
                    code = "NO_ACTIVE_LEASE",
                    message = "Tidak ada klaim aktif yang perlu dilepas pada kunjungan ini.",
                )

            val isExactOwner = activeLease.userId == actor.user.userId && activeLease.deviceId == resolvedDeviceId
            if (!isExactOwner && !actor.permissions.hasPermission(PosMawarPermission.QUEUES_MANAGE)) {
                userAuthManager.logUnauthorizedAccessAttempt(
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    actionTarget = PosMawarPermission.QUEUES_MANAGE.code,
                    reason = "Mencoba melepas klaim milik pengguna lain tanpa izin queues.manage.",
                )
                throw AuthorizationException(
                    "PERMISSION_DENIED",
                    "Klaim ini dimiliki kader atau perangkat lain. Hanya pemilik klaim atau pengelola antrean (queues.manage) yang dapat melepasnya.",
                )
            }

            db.activityDao().updateVisitLease(
                activeLease.copy(
                    isActive = false,
                    activeLeaseKey = null,
                    releasedAt = now,
                    releaseReason = cleanReason,
                    version = activeLease.version + 1L,
                ),
            )

            val station = db.activityDao().getStationForVisitAndCode(visitId, activeLease.stationType)
            val prevStatus = station?.queueStatus
            if (station != null &&
                (station.queueStatus == DatabaseConstants.StationQueueStatus.CLAIMED ||
                    station.queueStatus == DatabaseConstants.StationQueueStatus.IN_PROGRESS)
            ) {
                db.activityDao().updateVisitStation(
                    station.copy(
                        queueStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                        stationStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                        handledByUserId = null,
                        updatedAt = now,
                        updatedByUserId = actor.user.userId,
                        version = station.version + 1L,
                    ),
                )
            }

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visitId,
                    eventType = DatabaseConstants.VisitEventType.LEASE_RELEASED,
                    eventDetail = "Klaim stasiun ${DatabaseConstants.VisitStage.displayLabel(activeLease.stationType)} dilepas oleh ${actor.user.fullName} ($cleanReason).",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = activeLease.sessionId,
                    previousStatus = prevStatus,
                    newStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                    stationType = activeLease.stationType,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "visit_leases",
                    recordId = activeLease.leaseId,
                    action = DatabaseConstants.AuditAction.VISIT_LEASE_RELEASED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Pelepasan klaim kunjungan '$visitId' oleh '${actor.user.fullName}' ($cleanReason).",
                    previousVersion = activeLease.version,
                    newVersion = activeLease.version + 1L,
                    createdAt = now,
                ),
            )
        }

        return buildVisitDetailOrNull(db, visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
    }

    suspend fun startStationStage(
        actorSessionToken: String,
        visitId: String,
        stationType: String,
        actorDeviceId: String? = null,
    ): VisitDetailBundle {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_CLAIM,
            expectedDeviceId = actorDeviceId,
        )
        val cleanStation = stationType.trim().uppercase(Locale.ROOT)
        require(DatabaseConstants.VisitStage.isValidServiceStation(cleanStation)) {
            "Stasiun tidak valid: '$stationType'."
        }
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            cleanupExpiredLeasesLocked(db, now)

            val visit = db.activityDao().getActiveVisitById(visitId)
                ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
            val session = db.activityDao().getActiveSessionById(visit.sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")
            if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                throw VisitConflictException(
                    code = "SESSION_NOT_OPEN",
                    message = "Tahap pelayanan tidak dapat dimulai karena sesi tidak berstatus Terbuka (OPEN).",
                )
            }

            val station = db.activityDao().getStationForVisitAndCode(visit.visitId, cleanStation)
                ?: throw VisitConflictException(
                    code = "INVALID_STAGE_TRANSITION",
                    message = "Kunjungan belum memasuki antrean ${DatabaseConstants.VisitStage.displayLabel(cleanStation)}.",
                )
            if (station.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED ||
                station.queueStatus == DatabaseConstants.StationQueueStatus.CANCELLED
            ) {
                throw VisitConflictException(
                    code = "INVALID_STAGE_STATUS",
                    message = "Tahap ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} sudah berstatus ${station.queueStatus}.",
                )
            }

            val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
            if (activeLease == null || activeLease.stationType != cleanStation) {
                throw VisitConflictException(
                    code = "LEASE_REQUIRED",
                    message = "Klaim kunjungan pada stasiun ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} terlebih dahulu sebelum memulai pelayanan.",
                )
            }
            if (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId) {
                val holder = db.managementDao().getActiveUserById(activeLease.userId)?.fullName ?: activeLease.userId
                throw VisitConflictException(
                    code = "VISIT_LOCKED_BY_OTHER",
                    message = "Kunjungan sedang diklaim oleh $holder. Hanya pemegang klaim aktif yang dapat memulai tahap ini.",
                    blockingId = activeLease.leaseId,
                )
            }

            val prevStationStatus = station.queueStatus
            db.activityDao().updateVisitStation(
                station.copy(
                    queueStatus = DatabaseConstants.StationQueueStatus.IN_PROGRESS,
                    stationStatus = DatabaseConstants.StationQueueStatus.IN_PROGRESS,
                    handledByUserId = actor.user.userId,
                    startedAt = station.startedAt ?: now,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = station.version + 1L,
                ),
            )

            val prevVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            val updatedVisit = visit.copy(
                visitStatus = DatabaseConstants.VisitStatus.IN_PROGRESS,
                currentStage = cleanStation,
                updatedAt = now,
                updatedByUserId = actor.user.userId,
                version = visit.version + 1L,
            )
            db.activityDao().updateVisitRaw(updatedVisit)

            if (prevVisitStatus != DatabaseConstants.VisitStatus.IN_PROGRESS) {
                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = visit.visitId,
                        eventType = DatabaseConstants.VisitEventType.STATUS_TRANSITION,
                        eventDetail = "Status kunjungan berubah dari ${DatabaseConstants.VisitStatus.displayLabel(prevVisitStatus)} menjadi Sedang Dilayani.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = visit.sessionId,
                        previousStatus = prevVisitStatus,
                        newStatus = DatabaseConstants.VisitStatus.IN_PROGRESS,
                        stationType = cleanStation,
                    ),
                )
            }

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = DatabaseConstants.VisitEventType.STAGE_STARTED,
                    eventDetail = "Tahap ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} dimulai oleh ${actor.user.fullName}.",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now + 1L,
                    sessionId = visit.sessionId,
                    previousStatus = prevStationStatus,
                    newStatus = DatabaseConstants.StationQueueStatus.IN_PROGRESS,
                    stationType = cleanStation,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "visit_stations",
                    recordId = station.stationId,
                    action = DatabaseConstants.AuditAction.VISIT_STAGE_STARTED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Tahap $cleanStation untuk kunjungan #${visit.queueNumber} dimulai oleh '${actor.user.fullName}'.",
                    previousVersion = station.version,
                    newVersion = station.version + 1L,
                    createdAt = now,
                ),
            )
        }

        return buildVisitDetailOrNull(db, visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
    }

    suspend fun completeStationStage(
        actorSessionToken: String,
        visitId: String,
        stationType: String,
        notes: String? = null,
        actorDeviceId: String? = null,
    ): VisitDetailBundle {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_CLAIM,
            expectedDeviceId = actorDeviceId,
        )
        val cleanStation = stationType.trim().uppercase(Locale.ROOT)
        require(DatabaseConstants.VisitStage.isValidServiceStation(cleanStation)) {
            "Stasiun tidak valid: '$stationType'."
        }
        val cleanNotes = notes?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            completeStationStageLocked(
                db = db,
                actor = actor,
                resolvedDeviceId = resolvedDeviceId,
                visitId = visitId,
                cleanStation = cleanStation,
                cleanNotes = cleanNotes,
                now = now,
            )
        }

        return buildVisitDetailOrNull(db, visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
    }

    internal suspend fun completeStationStageLocked(
        db: PosMawarHostDatabase,
        actor: com.example.core.auth.UserSessionValidationOutcome.Valid,
        resolvedDeviceId: String,
        visitId: String,
        cleanStation: String,
        cleanNotes: String?,
        now: Long,
    ) {
        cleanupExpiredLeasesLocked(db, now)

        val visit = db.activityDao().getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
        val canonicalVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
        if (canonicalVisitStatus == DatabaseConstants.VisitStatus.COMPLETED ||
            canonicalVisitStatus == DatabaseConstants.VisitStatus.CANCELLED
        ) {
            throw VisitConflictException(
                code = "VISIT_NOT_ACTIVE",
                message = "Kunjungan sudah berstatus ${DatabaseConstants.VisitStatus.displayLabel(canonicalVisitStatus)}.",
            )
        }

        val session = db.activityDao().getActiveSessionById(visit.sessionId)
            ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")
        if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
            throw VisitConflictException(
                code = "SESSION_NOT_OPEN",
                message = "Tahap tidak dapat diselesaikan karena sesi tidak berstatus Terbuka (OPEN).",
            )
        }

        val station = db.activityDao().getStationForVisitAndCode(visit.visitId, cleanStation)
            ?: throw VisitConflictException(
                code = "INVALID_STAGE_TRANSITION",
                message = "Kunjungan belum memasuki tahap ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} (tidak boleh melompati tahap).",
            )
        if (station.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED) {
            throw VisitConflictException(
                code = "STAGE_ALREADY_COMPLETED",
                message = "Tahap ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} sudah selesai.",
            )
        }

        val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
        if (activeLease == null || activeLease.stationType != cleanStation) {
            throw VisitConflictException(
                code = "LEASE_REQUIRED",
                message = "Kunjungan harus diklaim pada stasiun ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} oleh kader yang sedang bertugas sebelum diselesaikan.",
            )
        }
        if (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId) {
            val holder = db.managementDao().getActiveUserById(activeLease.userId)?.fullName ?: activeLease.userId
            throw VisitConflictException(
                code = "VISIT_LOCKED_BY_OTHER",
                message = "Kunjungan sedang diklaim oleh $holder. Kader lain tidak diperbolehkan menyelesaikan tahap ini.",
                blockingId = activeLease.leaseId,
            )
        }

        if (cleanStation == DatabaseConstants.VisitStage.SERVICE) {
            val activeServices = db.serviceDao().getActiveServicesForVisit(visit.visitId)
            val hasValidOutcome = activeServices.any { svc ->
                val canonical = DatabaseConstants.ServiceStatus.normalizeCanonical(svc.serviceStatus)
                if (canonical == DatabaseConstants.ServiceStatus.NOT_PROVIDED) {
                    !svc.notProvidedReason.isNullOrBlank()
                } else {
                    DatabaseConstants.ServiceStatus.isTerminalOutcome(canonical)
                }
            }
            if (!hasValidOutcome) {
                throw VisitConflictException(
                    code = "SERVICE_RECORD_REQUIRED",
                    message = "Catat minimal satu hasil layanan Posyandu (diberikan, tidak diberikan dengan alasan, ditunda, atau tindak lanjut) sebelum menyelesaikan kunjungan.",
                )
            }
        }

        // Selesaikan stasiun saat ini & lepaskan lease secara atomik
        db.activityDao().updateVisitStation(
            station.copy(
                queueStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                stationStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                stageDisposition = DatabaseConstants.VisitStageDisposition.COMPLETED,
                handledByUserId = actor.user.userId,
                startedAt = station.startedAt ?: now,
                finishedAt = now,
                completedByUserId = actor.user.userId,
                completedDeviceId = resolvedDeviceId,
                notes = cleanNotes ?: station.notes,
                updatedAt = now,
                updatedByUserId = actor.user.userId,
                version = station.version + 1L,
            ),
        )

        db.activityDao().updateVisitLease(
            activeLease.copy(
                isActive = false,
                activeLeaseKey = null,
                releasedAt = now,
                releaseReason = "STAGE_COMPLETED",
                version = activeLease.version + 1L,
            ),
        )

        db.activityDao().insertVisitEvent(
            VisitEventEntity(
                eventId = IdGenerator.newPermanentId("evt"),
                visitId = visit.visitId,
                eventType = DatabaseConstants.VisitEventType.STAGE_COMPLETED,
                eventDetail = "Tahap ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} diselesaikan oleh ${actor.user.fullName}.",
                actorUserId = actor.user.userId,
                actorDeviceId = resolvedDeviceId,
                occurredAt = now,
                createdAt = now,
                sessionId = visit.sessionId,
                previousStatus = station.queueStatus,
                newStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                stationType = cleanStation,
            ),
        )

        db.syncSecurityDao().insertAuditLog(
            AuditLogEntity(
                auditId = IdGenerator.newPermanentId("aud"),
                tableName = "visit_stations",
                recordId = station.stationId,
                action = DatabaseConstants.AuditAction.VISIT_STAGE_COMPLETED,
                actorUserId = actor.user.userId,
                actorDeviceId = resolvedDeviceId,
                summary = "Tahap $cleanStation kunjungan #${visit.queueNumber} diselesaikan oleh '${actor.user.fullName}'.",
                previousVersion = station.version,
                newVersion = station.version + 1L,
                createdAt = now,
            ),
        )

        val nextStation = DatabaseConstants.VisitStage.nextServiceStationAfter(cleanStation)
        if (nextStation != null) {
            val existingNext = db.activityDao().getStationForVisitAndCode(visit.visitId, nextStation)
            val nextQueueNum = existingNext?.queueNumber ?: (
                db.activityDao().getMaxStationQueueNumber(visit.sessionId, nextStation) + 1
                )
            if (existingNext == null) {
                db.activityDao().insertVisitStation(
                    VisitStationEntity(
                        stationId = IdGenerator.newPermanentId("stn"),
                        visitId = visit.visitId,
                        stationCode = nextStation,
                        stationStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                        handledByUserId = null,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actor.user.userId,
                        updatedByUserId = actor.user.userId,
                        version = 1L,
                        sessionId = visit.sessionId,
                        stageOrder = DatabaseConstants.VisitStage.stageOrder(nextStation),
                        queueNumber = nextQueueNum,
                        queueStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                        queuedAt = now,
                    ),
                )
            }

            db.activityDao().updateVisitRaw(
                visit.copy(
                    visitStatus = DatabaseConstants.VisitStatus.IN_PROGRESS,
                    currentStage = nextStation,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = visit.version + 1L,
                ),
            )

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = DatabaseConstants.VisitEventType.MOVED_TO_NEXT_STAGE,
                    eventDetail = "Kunjungan berpindah dari ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} ke ${DatabaseConstants.VisitStage.displayLabel(nextStation)}.",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now + 1L,
                    sessionId = visit.sessionId,
                    previousStatus = cleanStation,
                    newStatus = nextStation,
                    stationType = nextStation,
                ),
            )

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = DatabaseConstants.VisitEventType.QUEUED_TO_STATION,
                    eventDetail = "Masuk antrean ${DatabaseConstants.VisitStage.displayLabel(nextStation)} #$nextQueueNum.",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now + 2L,
                    sessionId = visit.sessionId,
                    previousStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                    newStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                    stationType = nextStation,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "visits",
                    recordId = visit.visitId,
                    action = DatabaseConstants.AuditAction.QUEUE_ADVANCED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Kunjungan #${visit.queueNumber} masuk antrean $nextStation #$nextQueueNum.",
                    previousVersion = visit.version,
                    newVersion = visit.version + 1L,
                    createdAt = now,
                ),
            )
        } else {
            db.activityDao().updateVisitRaw(
                visit.copy(
                    visitStatus = DatabaseConstants.VisitStatus.COMPLETED,
                    currentStage = DatabaseConstants.VisitStage.COMPLETED,
                    completedAt = now,
                    completedByUserId = actor.user.userId,
                    completedDeviceId = resolvedDeviceId,
                    completionDecision = DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE,
                    completionNote = cleanNotes ?: visit.completionNote,
                    requiresCorrection = false,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = visit.version + 1L,
                ),
            )

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = DatabaseConstants.VisitEventType.VISIT_COMPLETED,
                    eventDetail = "Seluruh alur pelayanan Posyandu untuk kunjungan #${visit.queueNumber} telah selesai.",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now + 1L,
                    sessionId = visit.sessionId,
                    previousStatus = canonicalVisitStatus,
                    newStatus = DatabaseConstants.VisitStatus.COMPLETED,
                    stationType = DatabaseConstants.VisitStage.COMPLETED,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "visits",
                    recordId = visit.visitId,
                    action = DatabaseConstants.AuditAction.VISIT_COMPLETED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Kunjungan #${visit.queueNumber} selesai seluruh tahap layanan.",
                    previousVersion = visit.version,
                    newVersion = visit.version + 1L,
                    createdAt = now,
                ),
            )
        }
    }

    suspend fun listVisitsForSession(
        actorSessionToken: String,
        sessionId: String,
        search: String = "",
        statusFilter: String? = null,
        stageFilter: String? = null,
        actorDeviceId: String? = null,
    ): List<VisitSummary> {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val session = db.activityDao().getActiveSessionById(sessionId)
            ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")

        val canonicalSessionStatus = DatabaseConstants.SessionStatus.normalizeCanonical(session.status)
        if ((canonicalSessionStatus == DatabaseConstants.SessionStatus.CLOSED ||
                canonicalSessionStatus == DatabaseConstants.SessionStatus.CANCELLED) &&
            !actor.permissions.hasPermission(PosMawarPermission.VISITS_VIEW_HISTORY) &&
            !actor.permissions.hasPermission(PosMawarPermission.SESSIONS_VIEW_HISTORY)
        ) {
            userAuthManager.logUnauthorizedAccessAttempt(
                actorUserId = actor.user.userId,
                actorDeviceId = actorDeviceId ?: actor.session.deviceId,
                actionTarget = PosMawarPermission.VISITS_VIEW_HISTORY.code,
                reason = "Mencoba melihat kunjungan sesi historis tanpa izin visits.view_history.",
            )
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akun Anda tidak memiliki izin melihat riwayat kunjungan pada sesi selesai/dibatalkan.",
            )
        }

        db.withTransaction {
            cleanupExpiredLeasesLocked(db, clock())
        }

        val visits = db.activityDao().getVisitsForSession(sessionId)
        val all = buildVisitSummaries(db, sessionId, visits)

        val cleanSearch = search.trim().lowercase(Locale.ROOT)
        val cleanStatus = statusFilter?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val cleanStage = stageFilter?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

        return all.filter { v ->
            val matchSearch = cleanSearch.isEmpty() ||
                v.participantName.lowercase(Locale.ROOT).contains(cleanSearch) ||
                v.participantCode.lowercase(Locale.ROOT).contains(cleanSearch) ||
                "#${v.queueNumber}".contains(cleanSearch)
            val matchStatus = cleanStatus == null || v.visitStatus == cleanStatus
            val matchStage = cleanStage == null || v.currentStage == cleanStage
            matchSearch && matchStatus && matchStage
        }
    }

    suspend fun getVisitDetail(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String? = null,
    ): VisitDetailBundle {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        db.withTransaction {
            cleanupExpiredLeasesLocked(db, clock())
        }
        return buildVisitDetailOrNull(db, visitId)
            ?: throw EntityNotFoundException("Kunjungan '$visitId' tidak ditemukan.")
    }

    suspend fun getVisitHistory(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String? = null,
    ): List<VisitEventSummary> {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_VIEW_HISTORY,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        db.activityDao().getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan '$visitId' tidak ditemukan.")
        val users = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        return db.activityDao().getEventsForVisit(visitId).map { evt ->
            VisitEventSummary(
                eventId = evt.eventId,
                visitId = evt.visitId,
                sessionId = evt.sessionId,
                eventType = evt.eventType,
                eventDetail = evt.eventDetail,
                previousStatus = evt.previousStatus,
                newStatus = evt.newStatus,
                stationType = evt.stationType,
                actorUserId = evt.actorUserId,
                actorName = evt.actorUserId?.let { users[it]?.fullName },
                actorDeviceId = evt.actorDeviceId,
                occurredAt = evt.occurredAt,
            )
        }
    }

    suspend fun getSessionQueues(
        actorSessionToken: String,
        sessionId: String,
        actorDeviceId: String? = null,
    ): SessionQueuesSnapshot {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.QUEUES_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val now = clock()
        db.withTransaction {
            cleanupExpiredLeasesLocked(db, now)
        }
        return buildSessionQueuesSnapshotOrNull(db, sessionId, nowMillis = now)
            ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")
    }

    /**
     * Membersihkan lease yang melewati `expires_at` dan mengembalikan antrean stasiun ke status `QUEUED`
     * secara transaksional sambil mencatat event `LEASE_EXPIRED`.
     */
    suspend fun purgeExpiredLeasesNow(): Int {
        val db = databaseController.hostDatabase
        val now = clock()
        return db.withTransaction {
            cleanupExpiredLeasesLocked(db, now)
        }
    }

    internal suspend fun cleanupExpiredLeasesLocked(
        db: PosMawarHostDatabase,
        nowMillis: Long,
    ): Int {
        val activityDao = db.activityDao()
        val expired = activityDao.getExpiredActiveLeases(nowMillis)
        if (expired.isEmpty()) return 0

        expired.forEach { lease ->
            activityDao.updateVisitLease(
                lease.copy(
                    isActive = false,
                    activeLeaseKey = null,
                    releasedAt = nowMillis,
                    releaseReason = "EXPIRED_TIMEOUT",
                    version = lease.version + 1L,
                ),
            )
            val station = activityDao.getStationForVisitAndCode(lease.visitId, lease.stationType)
            val prevStatus = station?.queueStatus
            if (station != null &&
                (station.queueStatus == DatabaseConstants.StationQueueStatus.CLAIMED ||
                    station.queueStatus == DatabaseConstants.StationQueueStatus.IN_PROGRESS)
            ) {
                activityDao.updateVisitStation(
                    station.copy(
                        queueStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                        stationStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                        handledByUserId = null,
                        updatedAt = nowMillis,
                        version = station.version + 1L,
                    ),
                )
            }
            activityDao.insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = lease.visitId,
                    eventType = DatabaseConstants.VisitEventType.LEASE_EXPIRED,
                    eventDetail = "Klaim stasiun ${DatabaseConstants.VisitStage.displayLabel(lease.stationType)} otomatis berakhir karena melewati batas waktu.",
                    actorUserId = lease.userId,
                    actorDeviceId = lease.deviceId,
                    occurredAt = nowMillis,
                    createdAt = nowMillis,
                    sessionId = lease.sessionId,
                    previousStatus = prevStatus,
                    newStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                    stationType = lease.stationType,
                ),
            )
        }
        return expired.size
    }

    private suspend fun buildVisitSummaries(
        db: PosMawarHostDatabase,
        sessionId: String,
        visits: List<VisitEntity>,
    ): List<VisitSummary> {
        val session = db.activityDao().getActiveSessionById(sessionId) ?: return emptyList()
        if (visits.isEmpty()) return emptyList()

        val participants = db.identityDao().getAllActiveParticipants().associateBy { it.participantId }
        val users = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val devices = db.managementDao().getActiveDevices().associateBy { it.deviceId }
        val activeLeasesByVisit = db.activityDao().getActiveLeasesForSession(sessionId).associateBy { it.visitId }
        val stationsByVisit = buildMap<String, List<VisitStationEntity>> {
            visits.forEach { put(it.visitId, db.activityDao().getStationsForVisit(it.visitId)) }
        }
        val sessionCanonicalStatus = DatabaseConstants.SessionStatus.normalizeCanonical(session.status)

        return visits.map { visit ->
            val participant = participants[visit.participantId]
                ?: db.identityDao().getParticipantByIdIncludingDeleted(visit.participantId)
            val canonicalVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            val stations = stationsByVisit[visit.visitId].orEmpty()
            val currentStation = stations.firstOrNull { it.stationCode == visit.currentStage }
            val leaseSummary = activeLeasesByVisit[visit.visitId]?.let { toLeaseSummary(it, users, devices) }

            VisitSummary(
                visitId = visit.visitId,
                sessionId = visit.sessionId,
                sessionCode = session.sessionCode,
                sessionTitle = session.title,
                sessionStatus = sessionCanonicalStatus,
                participantId = visit.participantId,
                participantCode = visit.participantCode ?: participant?.participantCode ?: "-",
                participantName = participant?.fullName ?: "Peserta",
                categoryAtVisit = visit.categoryAtVisit,
                categoryLabel = categoryDisplayLabel(visit.categoryAtVisit),
                queueNumber = visit.queueNumber,
                visitStatus = canonicalVisitStatus,
                visitStatusLabel = DatabaseConstants.VisitStatus.displayLabel(canonicalVisitStatus),
                currentStage = visit.currentStage,
                currentStageLabel = DatabaseConstants.VisitStage.displayLabel(visit.currentStage),
                arrivedAt = visit.arrivedAt,
                registeredAt = visit.registeredAt ?: visit.arrivedAt,
                completedAt = visit.completedAt,
                cancelledAt = visit.cancelledAt,
                cancellationReason = visit.cancellationReason,
                cancelledByName = visit.cancelledByUserId?.let { users[it]?.fullName },
                registeredByUserId = visit.registeredByUserId ?: visit.recordedByUserId,
                registeredByName = (visit.registeredByUserId ?: visit.recordedByUserId)?.let { users[it]?.fullName },
                registeredDeviceId = visit.registeredDeviceId ?: visit.recordedDeviceId,
                notes = visit.notes,
                activeLease = leaseSummary,
                currentStationQueueNumber = currentStation?.queueNumber?.takeIf { it > 0 },
                version = visit.version,
            )
        }
    }

    private suspend fun buildVisitDetailOrNull(
        db: PosMawarHostDatabase,
        visitId: String,
    ): VisitDetailBundle? {
        val visit = db.activityDao().getActiveVisitById(visitId) ?: return null
        val summary = buildVisitSummaries(db, visit.sessionId, listOf(visit)).firstOrNull() ?: return null
        val users = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val devices = db.managementDao().getActiveDevices().associateBy { it.deviceId }
        val participant = db.identityDao().getParticipantByIdIncludingDeleted(visit.participantId)
        val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)?.let { toLeaseSummary(it, users, devices) }

        val stationSummaries = db.activityDao().getStationsForVisit(visit.visitId).map { st ->
            StationQueueEntrySummary(
                stationId = st.stationId,
                visitId = visit.visitId,
                sessionId = st.sessionId ?: visit.sessionId,
                stationType = st.stationCode,
                stationLabel = DatabaseConstants.VisitStage.displayLabel(st.stationCode),
                stageOrder = st.stageOrder,
                queueNumber = st.queueNumber,
                visitQueueNumber = visit.queueNumber,
                queueStatus = st.queueStatus,
                queueStatusLabel = DatabaseConstants.StationQueueStatus.displayLabel(st.queueStatus),
                participantId = visit.participantId,
                participantCode = visit.participantCode ?: participant?.participantCode ?: "-",
                participantName = participant?.fullName ?: "Peserta",
                categoryAtVisit = visit.categoryAtVisit,
                categoryLabel = categoryDisplayLabel(visit.categoryAtVisit),
                visitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus),
                currentStage = visit.currentStage,
                queuedAt = st.queuedAt ?: st.createdAt,
                startedAt = st.startedAt,
                finishedAt = st.finishedAt,
                handledByUserId = st.handledByUserId,
                handledByName = st.handledByUserId?.let { users[it]?.fullName },
                completedByUserId = st.completedByUserId,
                completedByName = st.completedByUserId?.let { users[it]?.fullName },
                notes = st.notes,
                activeLease = if (activeLease?.stationType == st.stationCode) activeLease else null,
            )
        }

        val eventSummaries = db.activityDao().getEventsForVisit(visit.visitId).map { evt ->
            VisitEventSummary(
                eventId = evt.eventId,
                visitId = evt.visitId,
                sessionId = evt.sessionId,
                eventType = evt.eventType,
                eventDetail = evt.eventDetail,
                previousStatus = evt.previousStatus,
                newStatus = evt.newStatus,
                stationType = evt.stationType,
                actorUserId = evt.actorUserId,
                actorName = evt.actorUserId?.let { users[it]?.fullName },
                actorDeviceId = evt.actorDeviceId,
                occurredAt = evt.occurredAt,
            )
        }

        val leaseHistory = db.activityDao().getLeasesForVisit(visit.visitId).map {
            toLeaseSummary(it, users, devices)
        }

        return VisitDetailBundle(
            visit = summary,
            stations = stationSummaries,
            events = eventSummaries,
            leaseHistory = leaseHistory,
        )
    }

    private suspend fun buildSessionQueuesSnapshotOrNull(
        db: PosMawarHostDatabase,
        sessionId: String,
        nowMillis: Long,
    ): SessionQueuesSnapshot? {
        val session = db.activityDao().getActiveSessionById(sessionId) ?: return null
        val visitsById = db.activityDao().getVisitsForSession(sessionId).associateBy { it.visitId }
        val participants = db.identityDao().getAllActiveParticipants().associateBy { it.participantId }
        val users = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val devices = db.managementDao().getActiveDevices().associateBy { it.deviceId }
        val activeLeases = db.activityDao().getActiveLeasesForSession(sessionId)
            .filter { it.expiresAt > nowMillis }
            .associateBy { it.visitId }

        suspend fun buildBucket(stationType: String): StationQueueBucket {
            val rows = db.activityDao().getStationsForSessionAndCode(sessionId, stationType)
            val entries = rows.mapNotNull { st ->
                val visit = visitsById[st.visitId] ?: return@mapNotNull null
                if (DatabaseConstants.VisitStatus.isCancelledLike(visit.visitStatus) ||
                    st.queueStatus == DatabaseConstants.StationQueueStatus.CANCELLED
                ) {
                    return@mapNotNull null
                }
                val p = participants[visit.participantId]
                    ?: db.identityDao().getParticipantByIdIncludingDeleted(visit.participantId)
                val lease = activeLeases[visit.visitId]?.takeIf { it.stationType == stationType }
                    ?.let { toLeaseSummary(it, users, devices) }

                StationQueueEntrySummary(
                    stationId = st.stationId,
                    visitId = visit.visitId,
                    sessionId = sessionId,
                    stationType = st.stationCode,
                    stationLabel = DatabaseConstants.VisitStage.displayLabel(st.stationCode),
                    stageOrder = st.stageOrder,
                    queueNumber = st.queueNumber,
                    visitQueueNumber = visit.queueNumber,
                    queueStatus = st.queueStatus,
                    queueStatusLabel = DatabaseConstants.StationQueueStatus.displayLabel(st.queueStatus),
                    participantId = visit.participantId,
                    participantCode = visit.participantCode ?: p?.participantCode ?: "-",
                    participantName = p?.fullName ?: "Peserta",
                    categoryAtVisit = visit.categoryAtVisit,
                    categoryLabel = categoryDisplayLabel(visit.categoryAtVisit),
                    visitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus),
                    currentStage = visit.currentStage,
                    queuedAt = st.queuedAt ?: st.createdAt,
                    startedAt = st.startedAt,
                    finishedAt = st.finishedAt,
                    handledByUserId = st.handledByUserId,
                    handledByName = st.handledByUserId?.let { users[it]?.fullName },
                    completedByUserId = st.completedByUserId,
                    completedByName = st.completedByUserId?.let { users[it]?.fullName },
                    notes = st.notes,
                    activeLease = lease,
                )
            }

            return StationQueueBucket(
                stationType = stationType,
                stationLabel = DatabaseConstants.VisitStage.displayLabel(stationType),
                waiting = entries.filter { it.queueStatus == DatabaseConstants.StationQueueStatus.QUEUED }
                    .sortedBy { it.queueNumber },
                inProgress = entries.filter {
                    it.queueStatus == DatabaseConstants.StationQueueStatus.CLAIMED ||
                        it.queueStatus == DatabaseConstants.StationQueueStatus.IN_PROGRESS
                }.sortedBy { it.queueNumber },
                completed = entries.filter { it.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED }
                    .sortedByDescending { it.finishedAt ?: it.queueNumber.toLong() },
            )
        }

        val canonicalSessionStatus = DatabaseConstants.SessionStatus.normalizeCanonical(session.status)
        return SessionQueuesSnapshot(
            sessionId = session.sessionId,
            sessionCode = session.sessionCode,
            sessionTitle = session.title,
            sessionStatus = canonicalSessionStatus,
            measurement = buildBucket(DatabaseConstants.VisitStage.MEASUREMENT),
            examination = buildBucket(DatabaseConstants.VisitStage.EXAMINATION),
            service = buildBucket(DatabaseConstants.VisitStage.SERVICE),
            totalActiveLeases = activeLeases.size,
        )
    }

    private fun toLookupItem(
        participant: ParticipantEntity,
        matchedByQr: Boolean,
        existingVisit: VisitEntity?,
    ): ParticipantRegistrationLookupItem {
        return ParticipantRegistrationLookupItem(
            participantId = participant.participantId,
            participantCode = participant.participantCode,
            fullName = participant.fullName,
            category = participant.primaryCategory,
            categoryLabel = categoryDisplayLabel(participant.primaryCategory),
            gender = participant.gender,
            birthDate = participant.birthDate,
            guardianName = participant.guardianName,
            status = participant.status,
            matchedByQr = matchedByQr,
            alreadyRegisteredVisitId = existingVisit?.visitId,
            alreadyRegisteredQueueNumber = existingVisit?.queueNumber,
            alreadyRegisteredStatus = existingVisit?.let {
                DatabaseConstants.VisitStatus.normalizeCanonical(it.visitStatus)
            },
        )
    }

    private fun toLeaseSummary(
        lease: VisitLeaseEntity,
        users: Map<String, UserEntity>,
        devices: Map<String, DeviceEntity>,
    ): VisitLeaseSummary {
        return VisitLeaseSummary(
            leaseId = lease.leaseId,
            visitId = lease.visitId,
            sessionId = lease.sessionId,
            stationType = lease.stationType,
            stationLabel = DatabaseConstants.VisitStage.displayLabel(lease.stationType),
            userId = lease.userId,
            userName = users[lease.userId]?.fullName ?: lease.userId,
            deviceId = lease.deviceId,
            deviceName = devices[lease.deviceId]?.deviceName,
            claimedAt = lease.claimedAt,
            expiresAt = lease.expiresAt,
            lastRenewedAt = lease.lastRenewedAt,
            releasedAt = lease.releasedAt,
            releaseReason = lease.releaseReason,
            isActive = lease.isActive,
        )
    }

    private fun categoryDisplayLabel(rawCategory: String): String {
        return ParticipantCategory.entries.firstOrNull { it.name == rawCategory }?.title ?: rawCategory
    }

    companion object {
        const val PREFIX_QR_GENERAL = "POSMAWAR:"
        const val PREFIX_QR_PARTICIPANT = "POSMAWAR:PID:"
        const val PREFIX_QR_PAIRING = "POSMAWAR:PAIR:"
        const val DEFAULT_LEASE_DURATION_MS = 5 * 60 * 1000L
        const val MIN_LEASE_DURATION_MS = 2_000L
        const val MAX_LEASE_DURATION_MS = 30 * 60 * 1000L
    }
}
