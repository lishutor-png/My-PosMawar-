package com.example.core.operations

import androidx.room.withTransaction
import com.example.core.auth.AuthorizationException
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserSessionValidationOutcome
import com.example.core.examination.ExaminationManager
import com.example.core.measurement.MeasurementManager
import com.example.core.model.ParticipantCategory
import com.example.core.service.ServiceManager
import com.example.core.session.PosyanduSessionManager
import com.example.core.session.SessionClosingSummary
import com.example.core.session.SessionConflictException
import com.example.core.sync.HostChangeJournalRecorder
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitLeaseSummary
import com.example.core.visit.VisitQueueManager
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.EntityNotFoundException
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.IdempotencyKeyEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.data.local.host.entity.VisitEventEntity
import com.example.data.local.host.entity.VisitStationEntity
import org.json.JSONObject
import java.util.Locale

/**
 * Mesin otoritatif Host untuk Tahap 7B-6:
 * - Checklist tahapan & pengecualian terkendali kunjungan (tidak diperlukan / dilewati dengan alasan)
 * - Validasi & penyelesaian kunjungan yang transaksional, atomik, dan idempoten
 * - Penguncian kunjungan selesai + koreksi resmi berizin (`visits.correct_completed`) dengan jejak audit before/after
 * - Ringkasan Kunjungan Individu ter-filter permission & tanpa NIK/PIN/token
 * - Rekap Operasional Sesi dihitung langsung dari tabel transaksi otoritatif
 * - Tinjauan & Penutupan Sesi terintegrasi (idempoten, non-destruktif terhadap tindak lanjut/rujukan/riwayat)
 *   serta koreksi resmi catatan sesi tertutup (`sessions.close_review` + `sessions.edit`)
 */
class VisitCompletionAndSessionSummaryManager(
    private val databaseController: HostDatabaseController,
    private val userAuthManager: UserAuthAccountManager,
    private val visitQueueManager: VisitQueueManager,
    private val sessionManager: PosyanduSessionManager,
    private val measurementManager: MeasurementManager,
    private val examinationManager: ExaminationManager,
    private val serviceManager: ServiceManager,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun getVisitCompletionChecklist(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String? = null,
    ): VisitCompletionChecklistSummary {
        val actor = userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.VISITS_VIEW,
                PosMawarPermission.VISITS_COMPLETE,
                PosMawarPermission.VISITS_VIEW_SUMMARY,
                PosMawarPermission.VISITS_CORRECT_COMPLETED,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val now = clock()
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)
        }
        return buildChecklistSummary(db, visitId, actor, resolvedDeviceId)
    }

    suspend fun recordStageException(
        actorSessionToken: String,
        visitId: String,
        request: RecordStageExceptionRequest,
        actorDeviceId: String? = null,
    ): VisitCompletionChecklistSummary {
        val actor = userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.VISITS_COMPLETE,
                PosMawarPermission.VISITS_CLAIM,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val cleanStation = request.stationCode.trim().uppercase(Locale.ROOT)
        require(DatabaseConstants.VisitStage.isValidServiceStation(cleanStation)) {
            "Stasiun pengecualian tidak valid: '${request.stationCode}'. Pilih MEASUREMENT, EXAMINATION, atau SERVICE."
        }
        val cleanExceptionCode = request.exceptionCode.trim().uppercase(Locale.ROOT)
        require(DatabaseConstants.StageExceptionCode.isValid(cleanExceptionCode)) {
            "Kode alasan pengecualian tidak valid: '${request.exceptionCode}'."
        }
        val cleanReason = request.reason.trim()
        require(cleanReason.length >= MIN_REASON_LENGTH) {
            "Alasan pengecualian wajib diisi minimal $MIN_REASON_LENGTH karakter."
        }

        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)

            val visit = db.activityDao().getActiveVisitById(visitId.trim())
                ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")

            val expectedVer = request.expectedVersion
            if (expectedVer != null && visit.version != expectedVer) {
                throw VisitConflictException(
                    code = "VERSION_CONFLICT",
                    message = "Data kunjungan telah diperbarui oleh petugas lain (versi saat ini v${visit.version}). Muat ulang sebelum menyimpan pengecualian.",
                    blockingId = visit.visitId,
                )
            }

            val canonicalVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            if (canonicalVisitStatus == DatabaseConstants.VisitStatus.COMPLETED) {
                throw VisitConflictException(
                    code = "VISIT_COMPLETED_LOCKED",
                    message = "Kunjungan sudah selesai dan terkunci. Gunakan alur koreksi resmi berizin jika diperlukan.",
                    blockingId = visit.visitId,
                )
            }
            if (canonicalVisitStatus == DatabaseConstants.VisitStatus.CANCELLED) {
                throw VisitConflictException(
                    code = "VISIT_CANCELLED_LOCKED",
                    message = "Kunjungan sudah dibatalkan dan tidak dapat diubah.",
                    blockingId = visit.visitId,
                )
            }

            val session = db.activityDao().getActiveSessionById(visit.sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")
            if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                throw VisitConflictException(
                    code = "SESSION_NOT_OPEN",
                    message = "Sesi Posyandu sudah tidak berstatus Terbuka (OPEN).",
                    blockingId = session.sessionId,
                )
            }

            val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
            if (activeLease != null &&
                (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId)
            ) {
                val holderName = db.managementDao().getActiveUserById(activeLease.userId)?.fullName ?: activeLease.userId
                throw VisitConflictException(
                    code = "VISIT_LOCKED_BY_OTHER",
                    message = "Kunjungan sedang diklaim oleh $holderName pada ${DatabaseConstants.VisitStage.displayLabel(activeLease.stationType)}. Lepaskan klaim terlebih dahulu.",
                    blockingId = activeLease.leaseId,
                )
            }

            val targetDisposition = DatabaseConstants.StageExceptionCode.defaultDispositionForCode(cleanExceptionCode)
            val existingStation = db.activityDao().getStationForVisitAndCode(visit.visitId, cleanStation)
            val prevStatus = existingStation?.queueStatus

            if (existingStation != null && existingStation.stageDisposition == DatabaseConstants.VisitStageDisposition.COMPLETED) {
                throw VisitConflictException(
                    code = "STAGE_ALREADY_COMPLETED",
                    message = "Tahap ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} sudah diselesaikan dan memiliki catatan layanan.",
                    blockingId = existingStation.stationId,
                )
            }

            val stationRecordId: String
            val prevStationVersion: Long?
            val nextStationVersion: Long
            if (existingStation == null) {
                val newStationId = IdGenerator.newPermanentId("stn")
                val nextQNum = db.activityDao().getMaxStationQueueNumber(visit.sessionId, cleanStation) + 1
                db.activityDao().insertVisitStation(
                    VisitStationEntity(
                        stationId = newStationId,
                        visitId = visit.visitId,
                        stationCode = cleanStation,
                        stationStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                        handledByUserId = actor.user.userId,
                        startedAt = now,
                        finishedAt = now,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actor.user.userId,
                        updatedByUserId = actor.user.userId,
                        version = 1L,
                        sessionId = visit.sessionId,
                        stageOrder = DatabaseConstants.VisitStage.stageOrder(cleanStation),
                        queueNumber = nextQNum,
                        queueStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                        queuedAt = now,
                        completedByUserId = actor.user.userId,
                        completedDeviceId = resolvedDeviceId,
                        notes = cleanReason,
                        stageDisposition = targetDisposition,
                        exceptionCode = cleanExceptionCode,
                        exceptionReason = cleanReason,
                        exceptionByUserId = actor.user.userId,
                        exceptionAt = now,
                    ),
                )
                stationRecordId = newStationId
                prevStationVersion = null
                nextStationVersion = 1L
            } else {
                nextStationVersion = existingStation.version + 1L
                db.activityDao().updateVisitStation(
                    existingStation.copy(
                        stationStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                        queueStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                        handledByUserId = existingStation.handledByUserId ?: actor.user.userId,
                        startedAt = existingStation.startedAt ?: now,
                        finishedAt = now,
                        completedByUserId = actor.user.userId,
                        completedDeviceId = resolvedDeviceId,
                        notes = cleanReason,
                        stageDisposition = targetDisposition,
                        exceptionCode = cleanExceptionCode,
                        exceptionReason = cleanReason,
                        exceptionByUserId = actor.user.userId,
                        exceptionAt = now,
                        updatedAt = now,
                        updatedByUserId = actor.user.userId,
                        version = nextStationVersion,
                    ),
                )
                stationRecordId = existingStation.stationId
                prevStationVersion = existingStation.version
            }

            // Lepaskan lease milik aktor pada stasiun ini jika aktif agar tidak menggantung
            if (activeLease != null && activeLease.stationType == cleanStation) {
                db.activityDao().updateVisitLease(
                    activeLease.copy(
                        isActive = false,
                        activeLeaseKey = null,
                        releasedAt = now,
                        releaseReason = "STAGE_EXEMPTED:$cleanExceptionCode",
                        version = activeLease.version + 1L,
                    ),
                )
            }

            // Jika tahap saat ini sama atau kunjungan masih REGISTERED, siapkan antrean tahap berikutnya bila ada
            val nextStationCode = DatabaseConstants.VisitStage.nextServiceStationAfter(cleanStation)
            var nextVisitStage = visit.currentStage
            if (nextStationCode != null &&
                (visit.currentStage == cleanStation || visit.currentStage == DatabaseConstants.VisitStage.REGISTRATION)
            ) {
                val existingNext = db.activityDao().getStationForVisitAndCode(visit.visitId, nextStationCode)
                if (existingNext == null) {
                    val nextQueueNum = db.activityDao().getMaxStationQueueNumber(visit.sessionId, nextStationCode) + 1
                    db.activityDao().insertVisitStation(
                        VisitStationEntity(
                            stationId = IdGenerator.newPermanentId("stn"),
                            visitId = visit.visitId,
                            stationCode = nextStationCode,
                            stationStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                            handledByUserId = null,
                            createdAt = now,
                            updatedAt = now,
                            createdByUserId = actor.user.userId,
                            updatedByUserId = actor.user.userId,
                            version = 1L,
                            sessionId = visit.sessionId,
                            stageOrder = DatabaseConstants.VisitStage.stageOrder(nextStationCode),
                            queueNumber = nextQueueNum,
                            queueStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                            queuedAt = now,
                        ),
                    )
                }
                nextVisitStage = nextStationCode
            }

            val nextVisitStatus = if (canonicalVisitStatus == DatabaseConstants.VisitStatus.REGISTERED) {
                DatabaseConstants.VisitStatus.IN_PROGRESS
            } else {
                canonicalVisitStatus
            }
            db.activityDao().updateVisitRaw(
                visit.copy(
                    visitStatus = nextVisitStatus,
                    currentStage = nextVisitStage,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = visit.version + 1L,
                ),
            )

            val dispLabel = DatabaseConstants.VisitStageDisposition.displayLabel(targetDisposition)
            val excLabel = DatabaseConstants.StageExceptionCode.displayLabel(cleanExceptionCode)
            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = DatabaseConstants.VisitEventType.VISIT_STAGE_EXEMPTED,
                    eventDetail = "Tahap ${DatabaseConstants.VisitStage.displayLabel(cleanStation)} ditandai '$dispLabel' ($excLabel) oleh ${actor.user.fullName}. Alasan: $cleanReason",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = visit.sessionId,
                    previousStatus = prevStatus ?: DatabaseConstants.StationQueueStatus.QUEUED,
                    newStatus = targetDisposition,
                    stationType = cleanStation,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "visit_stations",
                    recordId = stationRecordId,
                    action = DatabaseConstants.AuditAction.VISIT_STAGE_EXEMPTED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Pengecualian tahap $cleanStation ($targetDisposition / $cleanExceptionCode) untuk kunjungan '${visit.visitId}' oleh '${actor.user.fullName}'. Alasan: $cleanReason",
                    previousVersion = prevStationVersion,
                    newVersion = nextStationVersion,
                    createdAt = now,
                ),
            )
        }

        return buildChecklistSummary(db, visitId.trim(), actor, resolvedDeviceId)
    }

    suspend fun completeVisit(
        actorSessionToken: String,
        visitId: String,
        request: CompleteVisitRequest,
        actorDeviceId: String? = null,
    ): VisitCompletionChecklistSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_COMPLETE,
            expectedDeviceId = actorDeviceId,
        )
        val cleanDecision = request.completionDecision.trim().uppercase(Locale.ROOT)
        require(DatabaseConstants.VisitCompletionDecision.isValid(cleanDecision)) {
            "Keputusan penyelesaian kunjungan tidak valid: '${request.completionDecision}'."
        }
        val cleanNote = request.completionNote?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanDecision != DatabaseConstants.VisitCompletionDecision.NORMAL_COMPLETE &&
            (cleanNote == null || cleanNote.length < MIN_REASON_LENGTH)
        ) {
            throw IllegalArgumentException(
                "Catatan/alasan wajib diisi minimal $MIN_REASON_LENGTH karakter untuk penyelesaian dengan pengecualian.",
            )
        }

        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val cleanIdempotency = request.idempotencyKey?.trim()?.takeIf { it.isNotEmpty() }
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)

            if (cleanIdempotency != null) {
                val idemRow = db.syncSecurityDao().findIdempotencyKey(cleanIdempotency)
                val existingByIdem = db.activityDao().getVisitByCompletionIdempotencyKey(cleanIdempotency)
                if (idemRow != null || existingByIdem != null) {
                    val targetId = existingByIdem?.visitId ?: idemRow?.entityId
                    if (targetId != null && targetId != visitId.trim()) {
                        throw VisitConflictException(
                            code = "IDEMPOTENCY_CONFLICT",
                            message = "Kunci idempotency penyelesaian sudah dipakai untuk kunjungan lain.",
                            blockingId = targetId,
                        )
                    }
                    // Retry idempoten pada kunjungan yang sama -> return aman tanpa mutasi ganda
                    return@withTransaction
                }
            }

            val visit = db.activityDao().getActiveVisitById(visitId.trim())
                ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")

            val expectedVer = request.expectedVersion
            if (expectedVer != null && visit.version != expectedVer) {
                throw VisitConflictException(
                    code = "VERSION_CONFLICT",
                    message = "Kunjungan telah diperbarui oleh petugas lain (versi v${visit.version}). Muat ulang sebelum menyelesaikan.",
                    blockingId = visit.visitId,
                )
            }

            val canonicalStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            if (canonicalStatus == DatabaseConstants.VisitStatus.COMPLETED) {
                // Jika pengirim memakai kunci idempotency yang sama dengan yang tersimpan -> aman
                if (cleanIdempotency != null && visit.completionIdempotencyKey == cleanIdempotency) {
                    return@withTransaction
                }
                throw VisitConflictException(
                    code = "VISIT_ALREADY_COMPLETED",
                    message = "Kunjungan ini sudah selesai sebelumnya dan terkunci.",
                    blockingId = visit.visitId,
                )
            }
            if (canonicalStatus == DatabaseConstants.VisitStatus.CANCELLED) {
                throw VisitConflictException(
                    code = "VISIT_CANCELLED",
                    message = "Kunjungan yang sudah dibatalkan tidak dapat diselesaikan.",
                    blockingId = visit.visitId,
                )
            }

            val session = db.activityDao().getActiveSessionById(visit.sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")
            if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                throw VisitConflictException(
                    code = "SESSION_NOT_OPEN",
                    message = "Penyelesaian kunjungan hanya diizinkan saat sesi berstatus Terbuka (OPEN).",
                    blockingId = session.sessionId,
                )
            }

            val participant = db.identityDao().getActiveParticipantById(visit.participantId)
                ?: throw EntityNotFoundException("Peserta tidak aktif atau telah diarsipkan.")
            if (participant.isDeleted || participant.status != DatabaseConstants.ParticipantStatus.AKTIF) {
                throw VisitConflictException(
                    code = "PARTICIPANT_NOT_ACTIVE",
                    message = "Peserta '${participant.fullName}' tidak lagi berstatus AKTIF.",
                    blockingId = participant.participantId,
                )
            }

            val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
            if (activeLease != null &&
                (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId)
            ) {
                val holderName = db.managementDao().getActiveUserById(activeLease.userId)?.fullName ?: activeLease.userId
                throw VisitConflictException(
                    code = "VISIT_LOCKED_BY_OTHER",
                    message = "Kunjungan sedang diklaim oleh $holderName pada ${DatabaseConstants.VisitStage.displayLabel(activeLease.stationType)}. Penyelesaian ditolak sampai klaim dilepas.",
                    blockingId = activeLease.leaseId,
                )
            }

            // Validasi kelengkapan tiap tahap wajib (MEASUREMENT, EXAMINATION, SERVICE)
            val stations = db.activityDao().getStationsForVisit(visit.visitId)
            val measurements = db.examinationDao().getMeasurementsForVisit(visit.visitId)
                .filter { it.recordStatus != DatabaseConstants.MeasurementRecordStatus.CANCELLED }
            val exams = db.examinationDao().getExaminationsForVisit(visit.visitId)
                .filter { it.recordStatus != DatabaseConstants.ExaminationRecordStatus.CANCELLED }
            val services = db.serviceDao().getActiveServicesForVisit(visit.visitId)

            val missingStages = mutableListOf<String>()
            for (stage in REQUIRED_SERVICE_STAGES) {
                val st = stations.firstOrNull { it.stationCode == stage }
                val hasRecord = when (stage) {
                    DatabaseConstants.VisitStage.MEASUREMENT -> measurements.isNotEmpty()
                    DatabaseConstants.VisitStage.EXAMINATION -> exams.isNotEmpty()
                    DatabaseConstants.VisitStage.SERVICE -> services.any { svc ->
                        val c = DatabaseConstants.ServiceStatus.normalizeCanonical(svc.serviceStatus)
                        DatabaseConstants.ServiceStatus.isTerminalOutcome(c)
                    }
                    else -> true
                }
                val disp = resolveEffectiveDisposition(st, hasRecord)
                if (!DatabaseConstants.VisitStageDisposition.isSatisfiedForCompletion(disp)) {
                    missingStages += DatabaseConstants.VisitStage.displayLabel(stage)
                }
            }

            if (missingStages.isNotEmpty()) {
                throw VisitConflictException(
                    code = "INCOMPLETE_STAGES",
                    message = "Kunjungan belum dapat diselesaikan karena tahap berikut belum selesai atau belum diberi pengecualian beralasan: ${missingStages.joinToString(", ")}.",
                    blockingId = visit.visitId,
                )
            }

            // Lepaskan lease aktif milik aktor sendiri jika ada
            if (activeLease != null) {
                db.activityDao().updateVisitLease(
                    activeLease.copy(
                        isActive = false,
                        activeLeaseKey = null,
                        releasedAt = now,
                        releaseReason = "VISIT_COMPLETED_FINALIZED",
                        version = activeLease.version + 1L,
                    ),
                )
            }

            val nextVersion = visit.version + 1L
            val updatedVisit = visit.copy(
                visitStatus = DatabaseConstants.VisitStatus.COMPLETED,
                currentStage = DatabaseConstants.VisitStage.COMPLETED,
                completedAt = now,
                completedByUserId = actor.user.userId,
                completedDeviceId = resolvedDeviceId,
                completionDecision = cleanDecision,
                completionNote = cleanNote ?: visit.completionNote,
                completionIdempotencyKey = cleanIdempotency,
                requiresCorrection = false,
                updatedAt = now,
                updatedByUserId = actor.user.userId,
                version = nextVersion,
            )
            db.activityDao().updateVisitRaw(updatedVisit)

            if (cleanIdempotency != null) {
                db.syncSecurityDao().insertIdempotencyKey(
                    IdempotencyKeyEntity(
                        idempotencyKey = cleanIdempotency,
                        operationType = "VISIT_COMPLETE",
                        entityType = "visits",
                        entityId = visit.visitId,
                        sourceDeviceId = resolvedDeviceId,
                        createdAt = now,
                    ),
                )
            }

            val decisionLabel = DatabaseConstants.VisitCompletionDecision.displayLabel(cleanDecision)
            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = DatabaseConstants.VisitEventType.VISIT_COMPLETED_WITH_REVIEW,
                    eventDetail = "Kunjungan #${visit.queueNumber} diselesaikan ($decisionLabel) oleh ${actor.user.fullName}.${cleanNote?.let { " Catatan: $it" }.orEmpty()}",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = visit.sessionId,
                    previousStatus = canonicalStatus,
                    newStatus = DatabaseConstants.VisitStatus.COMPLETED,
                    stationType = DatabaseConstants.VisitStage.COMPLETED,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "visits",
                    recordId = visit.visitId,
                    action = DatabaseConstants.AuditAction.VISIT_COMPLETED_WITH_REVIEW,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Penyelesaian kunjungan #${visit.queueNumber} ($decisionLabel) oleh '${actor.user.fullName}'.${cleanNote?.let { " Catatan: $it" }.orEmpty()}",
                    previousVersion = visit.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        return buildChecklistSummary(db, visitId.trim(), actor, resolvedDeviceId)
    }

    suspend fun correctCompletedVisit(
        actorSessionToken: String,
        visitId: String,
        request: CorrectCompletedVisitRequest,
        actorDeviceId: String? = null,
    ): VisitCompletionChecklistSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.VISITS_CORRECT_COMPLETED,
            expectedDeviceId = actorDeviceId,
        )
        val cleanAction = request.action.trim().uppercase(Locale.ROOT)
        require(DatabaseConstants.VisitCorrectionAction.isValid(cleanAction)) {
            "Jenis koreksi kunjungan tidak valid: '${request.action}'."
        }
        val cleanReason = request.reason.trim()
        require(cleanReason.length >= MIN_REASON_LENGTH) {
            "Alasan koreksi kunjungan selesai wajib diisi minimal $MIN_REASON_LENGTH karakter."
        }
        val cleanNote = request.completionNote?.trim()?.takeIf { it.isNotEmpty() }
        val cleanStage = request.targetStage?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        if (cleanAction == DatabaseConstants.VisitCorrectionAction.REOPEN_STAGE_FOR_CORRECTION) {
            require(cleanStage != null && DatabaseConstants.VisitStage.isValidServiceStation(cleanStage)) {
                "Pilih tahap tujuan (MEASUREMENT, EXAMINATION, atau SERVICE) yang akan dibuka untuk koreksi resmi."
            }
        }

        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            val visit = db.activityDao().getActiveVisitById(visitId.trim())
                ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")

            val expectedVer = request.expectedVersion
            if (expectedVer != null && visit.version != expectedVer) {
                throw VisitConflictException(
                    code = "VERSION_CONFLICT",
                    message = "Kunjungan telah diperbarui oleh petugas lain (versi v${visit.version}). Muat ulang terlebih dahulu.",
                    blockingId = visit.visitId,
                )
            }

            val canonicalStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            if (canonicalStatus != DatabaseConstants.VisitStatus.COMPLETED) {
                throw VisitConflictException(
                    code = "VISIT_NOT_COMPLETED",
                    message = "Koreksi kunjungan selesai hanya berlaku untuk kunjungan berstatus Selesai (COMPLETED).",
                    blockingId = visit.visitId,
                )
            }

            val beforeSnapshot = JSONObject().apply {
                put("visitStatus", canonicalStatus)
                put("currentStage", visit.currentStage)
                put("completionNote", visit.completionNote ?: JSONObject.NULL)
                put("requiresCorrection", visit.requiresCorrection)
            }.toString()

            var nextVisit = visit.copy(
                lastCorrectedAt = now,
                lastCorrectedByUserId = actor.user.userId,
                lastCorrectionReason = cleanReason,
                updatedAt = now,
                updatedByUserId = actor.user.userId,
                version = visit.version + 1L,
            )

            when (cleanAction) {
                DatabaseConstants.VisitCorrectionAction.FLAG_FOR_CORRECTION -> {
                    nextVisit = nextVisit.copy(requiresCorrection = true)
                    if (cleanStage != null && DatabaseConstants.VisitStage.isValidServiceStation(cleanStage)) {
                        val st = db.activityDao().getStationForVisitAndCode(visit.visitId, cleanStage)
                        if (st != null) {
                            db.activityDao().updateVisitStation(
                                st.copy(
                                    stageDisposition = DatabaseConstants.VisitStageDisposition.NEEDS_CORRECTION,
                                    notes = cleanReason,
                                    updatedAt = now,
                                    updatedByUserId = actor.user.userId,
                                    version = st.version + 1L,
                                ),
                            )
                        }
                    }
                }
                DatabaseConstants.VisitCorrectionAction.RESOLVE_CORRECTION_FLAG -> {
                    nextVisit = nextVisit.copy(
                        requiresCorrection = false,
                        completionNote = cleanNote ?: nextVisit.completionNote,
                    )
                    val stations = db.activityDao().getStationsForVisit(visit.visitId)
                    stations.filter {
                        it.stageDisposition == DatabaseConstants.VisitStageDisposition.NEEDS_CORRECTION
                    }.forEach { st ->
                        val restoredDisp = if (st.exceptionCode != null) {
                            DatabaseConstants.StageExceptionCode.defaultDispositionForCode(st.exceptionCode)
                        } else {
                            DatabaseConstants.VisitStageDisposition.COMPLETED
                        }
                        db.activityDao().updateVisitStation(
                            st.copy(
                                stageDisposition = restoredDisp,
                                updatedAt = now,
                                updatedByUserId = actor.user.userId,
                                version = st.version + 1L,
                            ),
                        )
                    }
                }
                DatabaseConstants.VisitCorrectionAction.UPDATE_COMPLETION_NOTE -> {
                    require(!cleanNote.isNullOrBlank()) {
                        "Catatan penyelesaian baru wajib diisi saat melakukan koreksi catatan."
                    }
                    nextVisit = nextVisit.copy(completionNote = cleanNote)
                }
                DatabaseConstants.VisitCorrectionAction.REOPEN_STAGE_FOR_CORRECTION -> {
                    val session = db.activityDao().getActiveSessionById(visit.sessionId)
                    if (session == null || !DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                        throw VisitConflictException(
                            code = "SESSION_CLOSED_LOCKED",
                            message = "Tahap tidak dapat dibuka kembali karena sesi Posyandu sudah ditutup atau tidak aktif. Gunakan penandaan koreksi catatan.",
                            blockingId = visit.sessionId,
                        )
                    }
                    val targetCode = cleanStage!!
                    val st = db.activityDao().getStationForVisitAndCode(visit.visitId, targetCode)
                    if (st != null) {
                        db.activityDao().updateVisitStation(
                            st.copy(
                                queueStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                                stationStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                                stageDisposition = DatabaseConstants.VisitStageDisposition.NEEDS_CORRECTION,
                                finishedAt = null,
                                notes = "Dibuka untuk koreksi: $cleanReason",
                                updatedAt = now,
                                updatedByUserId = actor.user.userId,
                                version = st.version + 1L,
                            ),
                        )
                    } else {
                        val nextQ = db.activityDao().getMaxStationQueueNumber(visit.sessionId, targetCode) + 1
                        db.activityDao().insertVisitStation(
                            VisitStationEntity(
                                stationId = IdGenerator.newPermanentId("stn"),
                                visitId = visit.visitId,
                                stationCode = targetCode,
                                stationStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                                createdAt = now,
                                updatedAt = now,
                                createdByUserId = actor.user.userId,
                                updatedByUserId = actor.user.userId,
                                version = 1L,
                                sessionId = visit.sessionId,
                                stageOrder = DatabaseConstants.VisitStage.stageOrder(targetCode),
                                queueNumber = nextQ,
                                queueStatus = DatabaseConstants.StationQueueStatus.QUEUED,
                                queuedAt = now,
                                stageDisposition = DatabaseConstants.VisitStageDisposition.NEEDS_CORRECTION,
                                notes = "Dibuka untuk koreksi: $cleanReason",
                            ),
                        )
                    }
                    nextVisit = nextVisit.copy(
                        visitStatus = DatabaseConstants.VisitStatus.IN_PROGRESS,
                        currentStage = targetCode,
                        requiresCorrection = true,
                        completionIdempotencyKey = null,
                    )
                }
            }

            db.activityDao().updateVisitRaw(nextVisit)

            val afterSnapshot = JSONObject().apply {
                put("visitStatus", nextVisit.visitStatus)
                put("currentStage", nextVisit.currentStage)
                put("completionNote", nextVisit.completionNote ?: JSONObject.NULL)
                put("requiresCorrection", nextVisit.requiresCorrection)
            }.toString()

            val evtType = if (cleanAction == DatabaseConstants.VisitCorrectionAction.FLAG_FOR_CORRECTION) {
                DatabaseConstants.VisitEventType.VISIT_CORRECTION_FLAGGED
            } else {
                DatabaseConstants.VisitEventType.VISIT_CORRECTED
            }
            val auditAction = if (cleanAction == DatabaseConstants.VisitCorrectionAction.FLAG_FOR_CORRECTION) {
                DatabaseConstants.AuditAction.VISIT_CORRECTION_FLAGGED
            } else {
                DatabaseConstants.AuditAction.VISIT_CORRECTED
            }

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = evtType,
                    eventDetail = "${DatabaseConstants.VisitCorrectionAction.displayLabel(cleanAction)} oleh ${actor.user.fullName}. Alasan: $cleanReason",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = visit.sessionId,
                    previousStatus = canonicalStatus,
                    newStatus = nextVisit.visitStatus,
                    stationType = cleanStage ?: nextVisit.currentStage,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "visits",
                    recordId = visit.visitId,
                    action = auditAction,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Koreksi resmi ($cleanAction) kunjungan #${visit.queueNumber} oleh '${actor.user.fullName}'. Alasan: $cleanReason | BEFORE=$beforeSnapshot | AFTER=$afterSnapshot",
                    previousVersion = visit.version,
                    newVersion = nextVisit.version,
                    createdAt = now,
                ),
            )
        }

        return buildChecklistSummary(db, visitId.trim(), actor, resolvedDeviceId)
    }

    suspend fun getVisitOperationalSummary(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String? = null,
    ): VisitOperationalSummaryBundle {
        val actor = userAuthManager.requireValidActorWithAllPermissions(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.VISITS_VIEW,
                PosMawarPermission.VISITS_VIEW_SUMMARY,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val checklist = buildChecklistSummary(db, visitId.trim(), actor, resolvedDeviceId)

        val canViewMeasurements = actor.permissions.hasPermission(PosMawarPermission.MEASUREMENTS_VIEW)
        val canViewExams = actor.permissions.hasPermission(PosMawarPermission.EXAMINATIONS_VIEW)
        val canViewClinicalDetails =
            actor.permissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING) ||
                actor.permissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_PROFESSIONAL_ASSESSMENT)
        val canViewServices = actor.permissions.hasPermission(PosMawarPermission.SERVICES_VIEW)
        val canViewFollowUps = actor.permissions.hasPermission(PosMawarPermission.FOLLOWUPS_VIEW)
        val canViewReferrals = actor.permissions.hasPermission(PosMawarPermission.REFERRALS_VIEW)

        val measurementItems = if (canViewMeasurements) {
            val rows = db.examinationDao().getMeasurementsForVisit(visitId.trim())
            measurementManager.groupRowsToSummaries(db, rows).map { m ->
                VisitSummaryMeasurementItem(
                    measurementGroupId = m.measurementGroupId,
                    measuredAt = m.measuredAt,
                    recordedByName = m.recordedByName,
                    primarySummaryLine = m.primarySummaryLine,
                    notes = m.notes,
                    recordStatusLabel = m.recordStatusLabel,
                )
            }
        } else {
            emptyList()
        }

        val examEntities = db.examinationDao().getExaminationsForVisit(visitId.trim())
            .filter { it.recordStatus != DatabaseConstants.ExaminationRecordStatus.CANCELLED }
        val examinationItems = if (canViewExams) {
            examEntities.map { e ->
                val sum = examinationManager.toRecordSummary(db, e)
                VisitSummaryExaminationItem(
                    examinationId = sum.examinationId,
                    examinedAt = sum.examinedAt,
                    recordedByName = sum.recordedByName,
                    workflowStatus = sum.workflowStatus,
                    workflowStatusLabel = sum.workflowStatusLabel,
                    complaintStatusLabel = sum.complaintStatusLabel,
                    complaintText = sum.complaintText,
                    generalCondition = sum.generalCondition,
                    clinicalFinding = if (canViewClinicalDetails) sum.clinicalFinding else null,
                    professionalAssessment = if (canViewClinicalDetails) sum.professionalAssessment else null,
                    followUpPlan = sum.followUpPlan,
                    dangerSignsCount = sum.dangerSigns.size,
                    referralStatusLabel = sum.referralStatusLabel,
                    referralDestination = sum.referralDestination,
                )
            }
        } else {
            emptyList()
        }

        val serviceWithDetails = if (canViewServices) {
            db.serviceDao().getServicesWithDetailsForVisit(visitId.trim())
        } else {
            emptyList()
        }
        val serviceItems = serviceWithDetails.map { swd ->
            val s = serviceManager.toRecordSummary(db, swd)
            val prod = s.productName?.let { p ->
                val qty = s.productQuantity?.let { q -> if (q % 1.0 == 0.0) q.toInt().toString() else q.toString() }.orEmpty()
                "$p ${qty} ${s.productUnit.orEmpty()}".trim()
            }
            val reasonOrNote = s.notProvidedReason?.takeIf { it.isNotBlank() }
                ?: s.deferralReason?.takeIf { it.isNotBlank() }
                ?: s.followUpReason?.takeIf { it.isNotBlank() }
                ?: s.notes?.takeIf { it.isNotBlank() }
            VisitSummaryServiceItem(
                serviceId = s.serviceId,
                serviceName = s.serviceName,
                recordingKindLabel = s.recordingKindLabel,
                serviceStatus = s.serviceStatus,
                serviceStatusLabel = s.serviceStatusLabel,
                providedByName = s.providedByName,
                providedAt = s.providedAt,
                productSummary = prod,
                reasonOrNote = reasonOrNote,
                followUpStatusLabel = s.followUpStatusLabel?.takeIf {
                    s.followUpStatus != DatabaseConstants.ServiceFollowUpStatus.NONE
                },
            )
        }
        val servicesProvided = serviceItems.filter {
            it.serviceStatus == DatabaseConstants.ServiceStatus.COMPLETED ||
                it.serviceStatus == DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP
        }
        val servicesNotProvidedOrDeferred = serviceItems.filter {
            it.serviceStatus != DatabaseConstants.ServiceStatus.COMPLETED &&
                it.serviceStatus != DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP
        }

        val userMap = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val followUps = if (canViewFollowUps) {
            db.followUpDao().getFollowUpsForVisit(visitId.trim()).map { f ->
                VisitSummaryFollowUpItem(
                    followUpId = f.followUpId,
                    participantId = f.participantId,
                    participantName = checklist.participantName,
                    categoryName = f.categoryName,
                    activityTypeLabel = DatabaseConstants.FollowUpActivityType.displayLabel(f.activityType),
                    priorityLabel = DatabaseConstants.FollowUpPriority.displayLabel(f.priority),
                    status = f.status,
                    statusLabel = DatabaseConstants.FollowUpStatus.displayLabel(f.status),
                    plannedDate = f.plannedDate,
                    assignedToName = f.assignedToUserId?.let { userMap[it]?.fullName ?: it },
                    reason = f.reason,
                )
            }
        } else {
            emptyList()
        }

        val referrals = if (canViewReferrals) {
            db.followUpDao().getReferralsForVisit(visitId.trim()).map { r ->
                VisitSummaryReferralItem(
                    referralId = r.referralId,
                    participantId = r.participantId,
                    participantName = checklist.participantName,
                    destinationFacility = r.destinationFacility,
                    referralDate = r.referralDate,
                    status = r.status,
                    statusLabel = DatabaseConstants.FollowUpReferralStatus.displayLabel(r.status),
                    referralReason = r.referralReason,
                    approvedByName = r.approvedByName ?: r.approvedByUserId?.let { userMap[it]?.fullName ?: it },
                )
            }
        } else {
            emptyList()
        }

        val officers = buildList {
            checklist.stages.forEach { st ->
                st.completedByName?.let { add("${st.stageLabel}: $it") }
                    ?: st.handledByName?.let { add("${st.stageLabel}: $it") }
                st.exceptionByName?.let { add("Pengecualian ${st.stageLabel}: $it") }
            }
            checklist.completedByName?.let { add("Penyelesaian Kunjungan: $it") }
            checklist.lastCorrectedByName?.let { add("Koreksi Resmi: $it") }
        }.distinct()

        return VisitOperationalSummaryBundle(
            visit = checklist,
            measurements = measurementItems,
            measurementsHiddenByPermission = !canViewMeasurements,
            examinations = examinationItems,
            examinationsHiddenByPermission = !canViewExams,
            clinicalFindingsRestricted = canViewExams && !canViewClinicalDetails,
            servicesProvided = servicesProvided,
            servicesNotProvidedOrDeferred = servicesNotProvidedOrDeferred,
            followUps = followUps,
            referrals = referrals,
            involvedOfficers = officers,
            nonDiagnosticNotice = NON_DIAGNOSTIC_NOTICE,
        )
    }

    suspend fun getSessionOperationalSummary(
        actorSessionToken: String,
        sessionId: String,
        actorDeviceId: String? = null,
    ): SessionOperationalSummaryBundle {
        val actor = userAuthManager.requireValidActorWithAllPermissions(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.SESSIONS_VIEW,
                PosMawarPermission.SESSIONS_VIEW_OPERATIONAL_SUMMARY,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        return buildSessionOperationalSummary(db, sessionId.trim(), actor)
    }

    suspend fun getSessionClosingReview(
        actorSessionToken: String,
        sessionId: String,
        actorDeviceId: String? = null,
    ): SessionClosingReviewBundle {
        val actor = userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.SESSIONS_CLOSE_REVIEW,
                PosMawarPermission.SESSIONS_CLOSE,
                PosMawarPermission.SESSIONS_VIEW_OPERATIONAL_SUMMARY,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val summary = buildSessionOperationalSummary(db, sessionId.trim(), actor)
        val session = db.activityDao().getActiveSessionById(sessionId.trim())!!
        val userMap = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val participants = db.identityDao().getAllParticipantsIncludingDeleted().associateBy { it.participantId }

        val openFollowUps = db.followUpDao().getFollowUpsForSession(sessionId.trim())
            .filter { DatabaseConstants.FollowUpStatus.isActivePending(it.status) }
            .map { f ->
                VisitSummaryFollowUpItem(
                    followUpId = f.followUpId,
                    participantId = f.participantId,
                    participantName = participants[f.participantId]?.fullName ?: "Peserta Posyandu",
                    categoryName = f.categoryName,
                    activityTypeLabel = DatabaseConstants.FollowUpActivityType.displayLabel(f.activityType),
                    priorityLabel = DatabaseConstants.FollowUpPriority.displayLabel(f.priority),
                    status = f.status,
                    statusLabel = DatabaseConstants.FollowUpStatus.displayLabel(f.status),
                    plannedDate = f.plannedDate,
                    assignedToName = f.assignedToUserId?.let { userMap[it]?.fullName ?: it },
                    reason = f.reason,
                )
            }

        val unfinishedReferrals = db.followUpDao().getAllReferrals()
            .filter { it.sessionId == sessionId.trim() && !DatabaseConstants.FollowUpReferralStatus.isTerminal(it.status) }
            .map { r ->
                VisitSummaryReferralItem(
                    referralId = r.referralId,
                    participantId = r.participantId,
                    participantName = participants[r.participantId]?.fullName ?: "Peserta Posyandu",
                    destinationFacility = r.destinationFacility,
                    referralDate = r.referralDate,
                    status = r.status,
                    statusLabel = DatabaseConstants.FollowUpReferralStatus.displayLabel(r.status),
                    referralReason = r.referralReason,
                    approvedByName = r.approvedByName ?: r.approvedByUserId?.let { userMap[it]?.fullName ?: it },
                )
            }

        return SessionClosingReviewBundle(
            operationalSummary = summary,
            closingSummarySnapshot = SessionClosingSummary.fromJsonOrNull(session.closingSummaryJson),
            unfinishedVisitItems = summary.attentionVisits.filter {
                DatabaseConstants.VisitStatus.isActiveLike(it.visitStatus)
            },
            openFollowUpsPreview = openFollowUps,
            unfinishedReferralsPreview = unfinishedReferrals,
            auditNotice = PRESERVATION_GUARANTEE_NOTICE,
        )
    }

    suspend fun closeSessionWithReview(
        actorSessionToken: String,
        sessionId: String,
        request: CloseSessionWithReviewRequest,
        actorDeviceId: String? = null,
    ): SessionClosingReviewBundle {
        val actor = userAuthManager.requireValidActorWithAllPermissions(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.SESSIONS_CLOSE,
                PosMawarPermission.SESSIONS_CLOSE_REVIEW,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val cleanIdem = request.idempotencyKey?.trim()?.takeIf { it.isNotEmpty() }
        val cleanNote = request.closingNote?.trim()?.takeIf { it.isNotEmpty() }
        val now = clock()

        var shouldCloseViaSessionManager = false
        db.withTransaction {
            if (cleanIdem != null) {
                val idem = db.syncSecurityDao().findIdempotencyKey(cleanIdem)
                val existingByIdem = db.activityDao().getSessionByClosingReviewIdempotencyKey(cleanIdem)
                if (idem != null || existingByIdem != null) {
                    val targetSid = existingByIdem?.sessionId ?: idem?.entityId
                    if (targetSid != null && targetSid != sessionId.trim()) {
                        throw SessionConflictException(
                            code = "IDEMPOTENCY_CONFLICT",
                            message = "Kunci idempotency penutupan sesi sudah digunakan pada sesi lain.",
                            blockingSessionId = targetSid,
                        )
                    }
                    // Retry idempoten pada sesi yang sama
                    return@withTransaction
                }
            }

            val existing = db.activityDao().getActiveSessionById(sessionId.trim())
                ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")

            val expectedVer = request.expectedVersion
            if (expectedVer != null && existing.version != expectedVer) {
                throw SessionConflictException(
                    code = "VERSION_CONFLICT",
                    message = "Data sesi telah berubah (versi v${existing.version}). Muat ulang sebelum menutup sesi.",
                    blockingSessionId = existing.sessionId,
                )
            }

            val canonical = DatabaseConstants.SessionStatus.normalizeCanonical(existing.status)
            if (canonical == DatabaseConstants.SessionStatus.CLOSED &&
                cleanIdem != null &&
                existing.closingReviewIdempotencyKey == cleanIdem
            ) {
                return@withTransaction
            }
            if (canonical != DatabaseConstants.SessionStatus.OPEN) {
                throw SessionConflictException(
                    code = "SESSION_NOT_OPEN",
                    message = "Hanya sesi berstatus Berlangsung (OPEN) yang dapat ditutup.",
                    blockingSessionId = existing.sessionId,
                )
            }
            shouldCloseViaSessionManager = true
        }

        if (shouldCloseViaSessionManager) {
            sessionManager.closeSession(
                actorSessionToken = actorSessionToken,
                sessionId = sessionId.trim(),
                closingNote = cleanNote,
                actorDeviceId = resolvedDeviceId,
            )

            db.withTransaction {
                val closedSession = db.activityDao().getActiveSessionById(sessionId.trim())
                if (closedSession != null) {
                    if (cleanIdem != null) {
                        val reviewUpdateNow = clock()
                        val updatedClosed = closedSession.copy(
                            closingReviewIdempotencyKey = cleanIdem,
                            updatedAt = reviewUpdateNow,
                            updatedByUserId = actor.user.userId,
                            version = closedSession.version + 1L,
                        )
                        db.activityDao().updateSession(updatedClosed)
                        db.syncSecurityDao().insertIdempotencyKey(
                            IdempotencyKeyEntity(
                                idempotencyKey = cleanIdem,
                                operationType = "SESSION_CLOSE_WITH_REVIEW",
                                entityType = "posyandu_sessions",
                                entityId = closedSession.sessionId,
                                sourceDeviceId = resolvedDeviceId,
                                createdAt = reviewUpdateNow,
                            ),
                        )
                        HostChangeJournalRecorder.recordSessionChange(
                            db = db,
                            session = updatedClosed,
                            operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                            actorUserId = actor.user.userId,
                            originDeviceId = resolvedDeviceId,
                            changedAt = reviewUpdateNow,
                        )
                    }
                    db.syncSecurityDao().insertAuditLog(
                        AuditLogEntity(
                            auditId = IdGenerator.newPermanentId("aud"),
                            tableName = "posyandu_sessions",
                            recordId = closedSession.sessionId,
                            action = DatabaseConstants.AuditAction.SESSION_CLOSING_REVIEWED,
                            actorUserId = actor.user.userId,
                            actorDeviceId = resolvedDeviceId,
                            summary = "Tinjauan penutupan sesi '${closedSession.title}' (${closedSession.sessionCode}) disahkan oleh '${actor.user.fullName}'.",
                            previousVersion = closedSession.version,
                            newVersion = if (cleanIdem != null) closedSession.version + 1L else closedSession.version,
                            createdAt = clock(),
                        ),
                    )
                }
            }
        }

        return getSessionClosingReview(actorSessionToken, sessionId.trim(), actorDeviceId)
    }

    suspend fun correctClosedSession(
        actorSessionToken: String,
        sessionId: String,
        request: CorrectClosedSessionRequest,
        actorDeviceId: String? = null,
    ): SessionClosingReviewBundle {
        val actor = userAuthManager.requireValidActorWithAllPermissions(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.SESSIONS_CLOSE_REVIEW,
                PosMawarPermission.SESSIONS_EDIT,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val cleanReason = request.reason.trim()
        require(cleanReason.length >= MIN_REASON_LENGTH) {
            "Alasan koreksi sesi tertutup wajib diisi minimal $MIN_REASON_LENGTH karakter."
        }
        val cleanNote = request.closingNote?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            val existing = db.activityDao().getActiveSessionById(sessionId.trim())
                ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")

            val expectedVer = request.expectedVersion
            if (expectedVer != null && existing.version != expectedVer) {
                throw SessionConflictException(
                    code = "VERSION_CONFLICT",
                    message = "Sesi telah diperbarui oleh petugas lain (versi v${existing.version}).",
                    blockingSessionId = existing.sessionId,
                )
            }

            val canonical = DatabaseConstants.SessionStatus.normalizeCanonical(existing.status)
            if (canonical != DatabaseConstants.SessionStatus.CLOSED) {
                throw SessionConflictException(
                    code = "SESSION_NOT_CLOSED",
                    message = "Koreksi resmi pascapenutupan hanya berlaku pada sesi berstatus Selesai (CLOSED).",
                    blockingSessionId = existing.sessionId,
                )
            }

            // Hitung ulang rekap transaksi otoritatif terkini dan simpan bersama catatan penutupan yang dikoreksi
            val currentSummary = buildSessionOperationalSummary(db, existing.sessionId, actor)
            val refreshedClosingSummary = SessionClosingSummary(
                totalVisits = currentSummary.totalVisits,
                completedVisits = currentSummary.completedVisits,
                unfinishedVisits = currentSummary.unfinishedVisits,
                distinctParticipantsPreserved = currentSummary.uniqueParticipantsCount,
                closedAtEpochMs = existing.closedAt ?: now,
                closingNote = cleanNote ?: existing.closingNote,
                cancelledVisits = currentSummary.cancelledVisits,
                bayiBalitaCount = currentSummary.categoryBreakdown.firstOrNull { it.categoryGroup == DatabaseConstants.SessionCategoryScope.BAYI_BALITA }?.visitCount ?: 0,
                ibuHamilCount = currentSummary.categoryBreakdown.firstOrNull { it.categoryGroup == DatabaseConstants.SessionCategoryScope.IBU_HAMIL }?.visitCount ?: 0,
                ibuNifasMenyusuiCount = currentSummary.categoryBreakdown.firstOrNull { it.categoryGroup == DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI }?.visitCount ?: 0,
                lansiaCount = currentSummary.categoryBreakdown.firstOrNull { it.categoryGroup == DatabaseConstants.SessionCategoryScope.LANSIA }?.visitCount ?: 0,
                measurementsCount = currentSummary.measurementsCount,
                examinationsCount = currentSummary.examinationsCount,
                servicesProvidedCount = currentSummary.servicesProvidedCount,
                servicesNotProvidedOrDeferredCount = currentSummary.servicesNotProvidedOrDeferredCount,
                openFollowUpsCount = currentSummary.openFollowUpsCount,
                unfinishedReferralsCount = currentSummary.unfinishedReferralsCount,
                visitsNeedingAttentionCount = currentSummary.visitsNeedingAttentionCount,
            )

            val beforeJson = JSONObject().apply {
                put("closingNote", existing.closingNote ?: JSONObject.NULL)
                put("correctionCount", existing.correctionCount)
            }.toString()
            val afterJson = JSONObject().apply {
                put("closingNote", refreshedClosingSummary.closingNote ?: JSONObject.NULL)
                put("correctionCount", existing.correctionCount + 1)
            }.toString()

            val nextVersion = existing.version + 1L
            val correctedSession = existing.copy(
                closingNote = refreshedClosingSummary.closingNote,
                closingSummaryJson = refreshedClosingSummary.toJsonString(),
                lastCorrectedAt = now,
                lastCorrectedByUserId = actor.user.userId,
                lastCorrectionReason = cleanReason,
                correctionCount = existing.correctionCount + 1,
                updatedAt = now,
                updatedByUserId = actor.user.userId,
                version = nextVersion,
            )
            db.activityDao().updateSession(correctedSession)

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "posyandu_sessions",
                    recordId = existing.sessionId,
                    action = DatabaseConstants.AuditAction.SESSION_CLOSED_CORRECTED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Koreksi resmi sesi tertutup '${existing.title}' (${existing.sessionCode}) oleh '${actor.user.fullName}'. Alasan: $cleanReason | BEFORE=$beforeJson | AFTER=$afterJson",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
            HostChangeJournalRecorder.recordSessionChange(
                db = db,
                session = correctedSession,
                operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                actorUserId = actor.user.userId,
                originDeviceId = resolvedDeviceId,
                changedAt = now,
            )
        }

        return getSessionClosingReview(actorSessionToken, sessionId.trim(), actorDeviceId)
    }

    private suspend fun buildChecklistSummary(
        db: PosMawarHostDatabase,
        visitId: String,
        actor: UserSessionValidationOutcome.Valid,
        resolvedDeviceId: String,
    ): VisitCompletionChecklistSummary {
        val visit = db.activityDao().getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan '$visitId' tidak ditemukan.")
        val session = db.activityDao().getActiveSessionById(visit.sessionId)
            ?: throw EntityNotFoundException("Sesi Posyandu untuk kunjungan ini tidak ditemukan.")
        val participant = db.identityDao().getParticipantByIdIncludingDeleted(visit.participantId)
        val users = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val devices = db.managementDao().getActiveDevices().associateBy { it.deviceId }

        val stations = db.activityDao().getStationsForVisit(visit.visitId)
        val activeLeaseEntity = db.activityDao().getActiveLeaseForVisit(visit.visitId)
        val activeLease = activeLeaseEntity?.let { lease ->
            VisitLeaseSummary(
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

        val measurements = db.examinationDao().getMeasurementsForVisit(visit.visitId)
            .filter { it.recordStatus != DatabaseConstants.MeasurementRecordStatus.CANCELLED }
        val exams = db.examinationDao().getExaminationsForVisit(visit.visitId)
            .filter { it.recordStatus != DatabaseConstants.ExaminationRecordStatus.CANCELLED }
        val services = db.serviceDao().getActiveServicesForVisit(visit.visitId)
        val followUps = db.followUpDao().getFollowUpsForVisit(visit.visitId)
        val referrals = db.followUpDao().getReferralsForVisit(visit.visitId)

        val stageCodes = listOf(
            DatabaseConstants.VisitStage.REGISTRATION,
            DatabaseConstants.VisitStage.MEASUREMENT,
            DatabaseConstants.VisitStage.EXAMINATION,
            DatabaseConstants.VisitStage.SERVICE,
        )

        val stageItems = stageCodes.map { code ->
            val st = stations.firstOrNull { it.stationCode == code }
            val hasRecord = when (code) {
                DatabaseConstants.VisitStage.REGISTRATION -> true
                DatabaseConstants.VisitStage.MEASUREMENT -> measurements.isNotEmpty()
                DatabaseConstants.VisitStage.EXAMINATION -> exams.isNotEmpty()
                DatabaseConstants.VisitStage.SERVICE -> services.any {
                    DatabaseConstants.ServiceStatus.isTerminalOutcome(
                        DatabaseConstants.ServiceStatus.normalizeCanonical(it.serviceStatus),
                    )
                }
                else -> false
            }
            val disposition = resolveEffectiveDisposition(st, hasRecord)
            val txSummary = when (code) {
                DatabaseConstants.VisitStage.REGISTRATION -> "Terdaftar antrean #${visit.queueNumber}"
                DatabaseConstants.VisitStage.MEASUREMENT -> if (measurements.isNotEmpty()) {
                    "Pengukuran tercatat (${measurements.map { it.measurementGroupId ?: visit.visitId }.distinct().size} catatan)"
                } else {
                    "Belum ada pengukuran"
                }
                DatabaseConstants.VisitStage.EXAMINATION -> if (exams.isNotEmpty()) {
                    val last = exams.last()
                    DatabaseConstants.ExaminationWorkflowStatus.displayLabel(last.workflowStatus)
                } else {
                    "Belum ada pemeriksaan"
                }
                DatabaseConstants.VisitStage.SERVICE -> if (services.isNotEmpty()) {
                    "${services.size} catatan meja layanan"
                } else {
                    "Belum ada layanan"
                }
                else -> "-"
            }

            StageChecklistItem(
                stageCode = code,
                stageLabel = DatabaseConstants.VisitStage.displayLabel(code),
                stageOrder = DatabaseConstants.VisitStage.stageOrder(code),
                queueStatus = st?.queueStatus ?: DatabaseConstants.StationQueueStatus.QUEUED,
                stageDisposition = disposition,
                stageDispositionLabel = DatabaseConstants.VisitStageDisposition.displayLabel(disposition),
                exceptionCode = st?.exceptionCode,
                exceptionCodeLabel = st?.exceptionCode?.let { DatabaseConstants.StageExceptionCode.displayLabel(it) },
                exceptionReason = st?.exceptionReason,
                exceptionByUserId = st?.exceptionByUserId,
                exceptionByName = st?.exceptionByUserId?.let { users[it]?.fullName ?: it },
                exceptionAt = st?.exceptionAt,
                handledByUserId = st?.handledByUserId,
                handledByName = st?.handledByUserId?.let { users[it]?.fullName ?: it },
                completedByUserId = st?.completedByUserId,
                completedByName = st?.completedByUserId?.let { users[it]?.fullName ?: it },
                startedAt = st?.startedAt,
                finishedAt = st?.finishedAt,
                notes = st?.notes,
                hasTransactionRecord = hasRecord,
                transactionSummary = txSummary,
                activeLease = if (activeLease?.stationType == code) activeLease else null,
                isSatisfiedForCompletion = DatabaseConstants.VisitStageDisposition.isSatisfiedForCompletion(disposition),
            )
        }

        val canonicalVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
        val canonicalSessionStatus = DatabaseConstants.SessionStatus.normalizeCanonical(session.status)
        val isLeaseHeldByOther = activeLease != null &&
            (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId)
        val leaseBlockMsg = if (isLeaseHeldByOther && activeLease != null) {
            "Sedang diklaim oleh ${activeLease.userName} pada ${activeLease.stationLabel}."
        } else {
            null
        }
        val uncompletedRequiredStages = stageItems
            .filter { it.stageCode in REQUIRED_SERVICE_STAGES && !it.isSatisfiedForCompletion }
            .map { it.stageLabel }

        val blockReason = when {
            canonicalVisitStatus == DatabaseConstants.VisitStatus.COMPLETED -> "Kunjungan ini sudah selesai."
            canonicalVisitStatus == DatabaseConstants.VisitStatus.CANCELLED -> "Kunjungan sudah dibatalkan."
            canonicalSessionStatus != DatabaseConstants.SessionStatus.OPEN -> "Sesi Posyandu tidak berstatus Terbuka (OPEN)."
            isLeaseHeldByOther -> leaseBlockMsg
            uncompletedRequiredStages.isNotEmpty() ->
                "Tahap belum lengkap: ${uncompletedRequiredStages.joinToString(", ")}. Selesaikan tahap atau tandai pengecualian dengan alasan."
            else -> null
        }

        return VisitCompletionChecklistSummary(
            visitId = visit.visitId,
            visitVersion = visit.version,
            sessionId = session.sessionId,
            sessionCode = session.sessionCode,
            sessionTitle = session.title,
            sessionDate = session.sessionDate,
            sessionStatus = canonicalSessionStatus,
            participantId = visit.participantId,
            participantCode = visit.participantCode ?: participant?.participantCode ?: "-",
            participantName = participant?.fullName ?: "Peserta Posyandu",
            categoryAtVisit = visit.categoryAtVisit,
            categoryLabel = MeasurementManager.categoryDisplayLabel(visit.categoryAtVisit),
            queueNumber = visit.queueNumber,
            visitStatus = canonicalVisitStatus,
            visitStatusLabel = DatabaseConstants.VisitStatus.displayLabel(canonicalVisitStatus),
            currentStage = visit.currentStage,
            currentStageLabel = DatabaseConstants.VisitStage.displayLabel(visit.currentStage),
            arrivedAt = visit.arrivedAt,
            registeredAt = visit.registeredAt ?: visit.arrivedAt,
            completedAt = visit.completedAt,
            completedByUserId = visit.completedByUserId,
            completedByName = visit.completedByUserId?.let { users[it]?.fullName ?: it },
            completedDeviceId = visit.completedDeviceId,
            completionDecision = visit.completionDecision,
            completionDecisionLabel = visit.completionDecision?.let {
                DatabaseConstants.VisitCompletionDecision.displayLabel(it)
            },
            completionNote = visit.completionNote,
            requiresCorrection = visit.requiresCorrection,
            lastCorrectedAt = visit.lastCorrectedAt,
            lastCorrectedByUserId = visit.lastCorrectedByUserId,
            lastCorrectedByName = visit.lastCorrectedByUserId?.let { users[it]?.fullName ?: it },
            lastCorrectionReason = visit.lastCorrectionReason,
            stages = stageItems,
            activeLease = activeLease,
            isLeaseHeldByOther = isLeaseHeldByOther,
            leaseBlockingMessage = leaseBlockMsg,
            openFollowUpsCount = followUps.count { DatabaseConstants.FollowUpStatus.isActivePending(it.status) },
            unfinishedReferralsCount = referrals.count { !DatabaseConstants.FollowUpReferralStatus.isTerminal(it.status) },
            uncompletedRequiredStages = uncompletedRequiredStages,
            canCompleteVisit = blockReason == null && actor.permissions.hasPermission(PosMawarPermission.VISITS_COMPLETE),
            completionBlockReason = blockReason,
            canUserComplete = actor.permissions.hasPermission(PosMawarPermission.VISITS_COMPLETE),
            canUserCorrect = actor.permissions.hasPermission(PosMawarPermission.VISITS_CORRECT_COMPLETED),
            canUserRecordException = actor.permissions.hasPermission(PosMawarPermission.VISITS_COMPLETE) ||
                actor.permissions.hasPermission(PosMawarPermission.VISITS_CLAIM),
        )
    }

    private suspend fun buildSessionOperationalSummary(
        db: PosMawarHostDatabase,
        sessionId: String,
        actor: UserSessionValidationOutcome.Valid,
    ): SessionOperationalSummaryBundle {
        val session = db.activityDao().getActiveSessionById(sessionId)
            ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")
        val users = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val participants = db.identityDao().getAllParticipantsIncludingDeleted().associateBy { it.participantId }

        val canonicalSessionStatus = DatabaseConstants.SessionStatus.normalizeCanonical(session.status)
        val visits = db.activityDao().getVisitsForSession(sessionId)
        val totalVisits = visits.size
        val uniqueParticipantsCount = visits.map { it.participantId }.distinct().size
        val completedVisits = visits.count { DatabaseConstants.VisitStatus.isCompletedLike(it.visitStatus) }
        val unfinishedVisits = visits.count { DatabaseConstants.VisitStatus.isActiveLike(it.visitStatus) }
        val cancelledVisits = visits.count { DatabaseConstants.VisitStatus.isCancelledLike(it.visitStatus) }

        val nonCancelledVisits = visits.filterNot { DatabaseConstants.VisitStatus.isCancelledLike(it.visitStatus) }
        val bayiBalitaCount = nonCancelledVisits.count {
            it.categoryAtVisit == ParticipantCategory.BAYI.name || it.categoryAtVisit == ParticipantCategory.BALITA.name
        }
        val ibuHamilCount = nonCancelledVisits.count { it.categoryAtVisit == ParticipantCategory.IBU_HAMIL.name }
        val ibuNifasCount = nonCancelledVisits.count {
            it.categoryAtVisit == ParticipantCategory.IBU_NIFAS_MENYUSUI.name ||
                it.categoryAtVisit == "IBU_NIFAS" ||
                it.categoryAtVisit == "IBU_MENYUSUI"
        }
        val lansiaCount = nonCancelledVisits.count { it.categoryAtVisit == ParticipantCategory.LANSIA.name }

        val categoryBreakdown = listOf(
            SessionCategoryOperationalCount(
                categoryGroup = DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
                categoryLabel = DatabaseConstants.SessionCategoryScope.displayLabel(DatabaseConstants.SessionCategoryScope.BAYI_BALITA),
                visitCount = bayiBalitaCount,
            ),
            SessionCategoryOperationalCount(
                categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_HAMIL,
                categoryLabel = DatabaseConstants.SessionCategoryScope.displayLabel(DatabaseConstants.SessionCategoryScope.IBU_HAMIL),
                visitCount = ibuHamilCount,
            ),
            SessionCategoryOperationalCount(
                categoryGroup = DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI,
                categoryLabel = DatabaseConstants.SessionCategoryScope.displayLabel(DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI),
                visitCount = ibuNifasCount,
            ),
            SessionCategoryOperationalCount(
                categoryGroup = DatabaseConstants.SessionCategoryScope.LANSIA,
                categoryLabel = DatabaseConstants.SessionCategoryScope.displayLabel(DatabaseConstants.SessionCategoryScope.LANSIA),
                visitCount = lansiaCount,
            ),
        )

        var measurementsCount = 0
        nonCancelledVisits.forEach { v ->
            val rows = db.examinationDao().getMeasurementsForVisit(v.visitId)
                .filter { it.recordStatus != DatabaseConstants.MeasurementRecordStatus.CANCELLED }
            if (rows.isNotEmpty()) {
                measurementsCount += rows.map { it.measurementGroupId ?: v.visitId }.distinct().size
            }
        }
        val examinationsCount = db.examinationDao().getExaminationsForSession(sessionId)
            .count { it.recordStatus != DatabaseConstants.ExaminationRecordStatus.CANCELLED }

        val services = db.serviceDao().getServicesWithDetailsForSession(sessionId).map { it.service }
        val servicesProvidedCount = services.count { svc ->
            val st = DatabaseConstants.ServiceStatus.normalizeCanonical(svc.serviceStatus)
            st == DatabaseConstants.ServiceStatus.COMPLETED || st == DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP
        }
        val servicesNotProvidedOrDeferredCount = services.count { svc ->
            val st = DatabaseConstants.ServiceStatus.normalizeCanonical(svc.serviceStatus)
            st == DatabaseConstants.ServiceStatus.NOT_PROVIDED || st == DatabaseConstants.ServiceStatus.DEFERRED
        }

        val followUps = db.followUpDao().getFollowUpsForSession(sessionId)
        val openFollowUpsCount = followUps.count { DatabaseConstants.FollowUpStatus.isActivePending(it.status) }
        val followUpsByVisit = followUps.groupBy { it.visitId }

        val referrals = db.followUpDao().getAllReferrals().filter { it.sessionId == sessionId }
        val unfinishedReferralsCount = referrals.count { !DatabaseConstants.FollowUpReferralStatus.isTerminal(it.status) }
        val referralsByVisit = referrals.groupBy { it.visitId }

        val stationsByVisit = db.activityDao().getStationsForSession(sessionId).groupBy { it.visitId }

        val attentionVisits = visits.mapNotNull { v ->
            val vStatus = DatabaseConstants.VisitStatus.normalizeCanonical(v.visitStatus)
            val vStations = stationsByVisit[v.visitId].orEmpty()
            val hasSkipped = vStations.any {
                it.stageDisposition == DatabaseConstants.VisitStageDisposition.SKIPPED_WITH_REASON ||
                    it.stageDisposition == DatabaseConstants.VisitStageDisposition.NEEDS_CORRECTION
            }
            val openFuCount = followUpsByVisit[v.visitId]?.count {
                DatabaseConstants.FollowUpStatus.isActivePending(it.status)
            } ?: 0
            val openRefCount = referralsByVisit[v.visitId]?.count {
                !DatabaseConstants.FollowUpReferralStatus.isTerminal(it.status)
            } ?: 0
            val isUnfinished = DatabaseConstants.VisitStatus.isActiveLike(vStatus)

            if (!isUnfinished && !v.requiresCorrection && !hasSkipped && openFuCount == 0 && openRefCount == 0) {
                return@mapNotNull null
            }

            val reasons = buildList {
                if (v.requiresCorrection) add("Ditandai memerlukan koreksi")
                if (isUnfinished) add("Kunjungan belum selesai (${DatabaseConstants.VisitStage.displayLabel(v.currentStage)})")
                if (hasSkipped) add("Memiliki tahap dilewati/pengecualian")
                if (openFuCount > 0) add("$openFuCount tindak lanjut terbuka")
                if (openRefCount > 0) add("$openRefCount rujukan belum selesai")
            }

            val p = participants[v.participantId]
            SessionAttentionVisitItem(
                visitId = v.visitId,
                queueNumber = v.queueNumber,
                participantId = v.participantId,
                participantCode = v.participantCode ?: p?.participantCode ?: "-",
                participantName = p?.fullName ?: "Peserta Posyandu",
                categoryLabel = MeasurementManager.categoryDisplayLabel(v.categoryAtVisit),
                visitStatus = vStatus,
                visitStatusLabel = DatabaseConstants.VisitStatus.displayLabel(vStatus),
                currentStage = v.currentStage,
                currentStageLabel = DatabaseConstants.VisitStage.displayLabel(v.currentStage),
                attentionReason = reasons.joinToString(" • "),
                requiresCorrection = v.requiresCorrection,
                openFollowUpsCount = openFuCount,
                unfinishedReferralsCount = openRefCount,
            )
        }

        val visitsNeedingAttentionCount = visits.count {
            DatabaseConstants.VisitStatus.isActiveLike(it.visitStatus) || it.requiresCorrection
        }

        return SessionOperationalSummaryBundle(
            sessionId = session.sessionId,
            sessionVersion = session.version,
            sessionCode = session.sessionCode,
            sessionTitle = session.title,
            sessionDate = session.sessionDate,
            locationName = session.locationName,
            sessionStatus = canonicalSessionStatus,
            sessionStatusLabel = DatabaseConstants.SessionStatus.displayLabel(canonicalSessionStatus),
            targetCategoryScope = session.targetCategoryScope,
            targetCategoryScopeLabel = DatabaseConstants.SessionCategoryScope.displayLabel(session.targetCategoryScope),
            personInChargeName = session.personInChargeUserId?.let { users[it]?.fullName ?: it },
            openedByName = session.openedByUserId?.let { users[it]?.fullName ?: it },
            openedAt = session.openedAt,
            closedByName = session.closedByUserId?.let { users[it]?.fullName ?: it },
            closedAt = session.closedAt,
            closingNote = session.closingNote,
            lastCorrectedAt = session.lastCorrectedAt,
            lastCorrectedByName = session.lastCorrectedByUserId?.let { users[it]?.fullName ?: it },
            lastCorrectionReason = session.lastCorrectionReason,
            correctionCount = session.correctionCount,
            totalVisits = totalVisits,
            uniqueParticipantsCount = uniqueParticipantsCount,
            completedVisits = completedVisits,
            unfinishedVisits = unfinishedVisits,
            cancelledVisits = cancelledVisits,
            categoryBreakdown = categoryBreakdown,
            measurementsCount = measurementsCount,
            examinationsCount = examinationsCount,
            servicesProvidedCount = servicesProvidedCount,
            servicesNotProvidedOrDeferredCount = servicesNotProvidedOrDeferredCount,
            followUpsCreatedCount = followUps.size,
            openFollowUpsCount = openFollowUpsCount,
            referralsCount = referrals.size,
            unfinishedReferralsCount = unfinishedReferralsCount,
            visitsNeedingAttentionCount = visitsNeedingAttentionCount,
            attentionVisits = attentionVisits,
            isClosed = canonicalSessionStatus == DatabaseConstants.SessionStatus.CLOSED,
            canCloseWithReview = canonicalSessionStatus == DatabaseConstants.SessionStatus.OPEN &&
                actor.permissions.hasPermission(PosMawarPermission.SESSIONS_CLOSE) &&
                actor.permissions.hasPermission(PosMawarPermission.SESSIONS_CLOSE_REVIEW),
            canCorrectClosedSession = canonicalSessionStatus == DatabaseConstants.SessionStatus.CLOSED &&
                actor.permissions.hasPermission(PosMawarPermission.SESSIONS_CLOSE_REVIEW) &&
                actor.permissions.hasPermission(PosMawarPermission.SESSIONS_EDIT),
            preservationGuaranteeNote = PRESERVATION_GUARANTEE_NOTICE,
            nonDiagnosticNotice = NON_DIAGNOSTIC_NOTICE,
        )
    }

    private fun resolveEffectiveDisposition(
        station: VisitStationEntity?,
        hasTransactionRecord: Boolean,
    ): String {
        val explicit = station?.stageDisposition?.trim()?.uppercase(Locale.ROOT)
        if (!explicit.isNullOrBlank() &&
            explicit != DatabaseConstants.VisitStageDisposition.IN_PROGRESS &&
            explicit != DatabaseConstants.VisitStageDisposition.PENDING
        ) {
            return explicit
        }
        return when (station?.queueStatus) {
            DatabaseConstants.StationQueueStatus.COMPLETED -> DatabaseConstants.VisitStageDisposition.COMPLETED
            DatabaseConstants.StationQueueStatus.CANCELLED -> DatabaseConstants.VisitStageDisposition.CANCELLED
            else -> when {
                hasTransactionRecord -> DatabaseConstants.VisitStageDisposition.COMPLETED
                station?.queueStatus == DatabaseConstants.StationQueueStatus.CLAIMED ||
                    station?.queueStatus == DatabaseConstants.StationQueueStatus.IN_PROGRESS ->
                    DatabaseConstants.VisitStageDisposition.IN_PROGRESS
                else -> explicit ?: DatabaseConstants.VisitStageDisposition.PENDING
            }
        }
    }

    companion object {
        const val MIN_REASON_LENGTH = 5

        val REQUIRED_SERVICE_STAGES = listOf(
            DatabaseConstants.VisitStage.MEASUREMENT,
            DatabaseConstants.VisitStage.EXAMINATION,
            DatabaseConstants.VisitStage.SERVICE,
        )

        const val NON_DIAGNOSTIC_NOTICE =
            "Ringkasan ini merupakan rekap operasional pencatatan kegiatan Posyandu dan bukan diagnosis medis otomatis maupun laporan statistik klinis."

        const val PRESERVATION_GUARANTEE_NOTICE =
            "Penutupan sesi hanya mengarsipkan jadwal kegiatan: data peserta, riwayat kunjungan, pengukuran, pemeriksaan, layanan, tindak lanjut terbuka, dan rujukan tetap tersimpan utuh dan dapat dilanjutkan."
    }
}
