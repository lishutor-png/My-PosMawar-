package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.sync.HostChangeJournalRecorder
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.EntityNotFoundException
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.ExaminationEntity
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.ServiceDetailEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.data.local.host.entity.VisitEventEntity
import com.example.data.local.host.entity.VisitStationEntity
import com.example.data.local.host.entity.VisitWithClinicalRecords
import kotlinx.coroutines.flow.Flow

class VisitActivityRepository(
    private val database: PosMawarHostDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val identityDao = database.identityDao()
    private val activityDao = database.activityDao()
    private val examinationDao = database.examinationDao()
    private val syncSecurityDao = database.syncSecurityDao()

    fun observeActiveSessions(): Flow<List<PosyanduSessionEntity>> =
        activityDao.observeActiveSessions()

    fun observeVisitsForParticipant(participantId: String): Flow<List<VisitEntity>> =
        activityDao.observeVisitsForParticipant(participantId)

    fun observeVisitsForSession(sessionId: String): Flow<List<VisitEntity>> =
        activityDao.observeVisitsForSession(sessionId)

    fun observeMeasurementsForParticipant(participantId: String): Flow<List<MeasurementEntity>> =
        examinationDao.observeMeasurementsForParticipant(participantId)

    fun observeExaminationsForParticipant(participantId: String): Flow<List<ExaminationEntity>> =
        examinationDao.observeExaminationsForParticipant(participantId)

    suspend fun openSession(
        sessionCode: String,
        sessionDate: String,
        title: String,
        openedByUserId: String? = null,
    ): PosyanduSessionEntity {
        val now = clock()
        val session = PosyanduSessionEntity(
            sessionId = IdGenerator.newPermanentId("ses"),
            sessionCode = sessionCode.trim(),
            sessionDate = sessionDate.trim(),
            title = title.trim(),
            status = DatabaseConstants.SessionStatus.TERBUKA,
            openedByUserId = openedByUserId,
            openedAt = now,
            createdAt = now,
            updatedAt = now,
            createdByUserId = openedByUserId,
            updatedByUserId = openedByUserId,
            version = 1L,
        )
        database.withTransaction {
            activityDao.insertSession(session)
            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "posyandu_sessions",
                    recordId = session.sessionId,
                    action = DatabaseConstants.AuditAction.CREATE,
                    actorUserId = openedByUserId,
                    summary = "Pembukaan sesi Posyandu '${session.title}' (${session.sessionDate})",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
            HostChangeJournalRecorder.recordSessionChange(
                db = database,
                session = session,
                operation = DatabaseConstants.InboundChangeOperation.INSERT,
                actorUserId = openedByUserId,
                originDeviceId = null,
                changedAt = now,
            )
        }
        return session
    }

    /**
     * Mendaftarkan kunjungan baru yang terhubung permanen melalui [participantId] (bukan nama peserta).
     * Mencegah duplikasi kunjungan aktif untuk peserta yang sama pada sesi Posyandu yang sama.
     */
    suspend fun registerVisit(
        sessionId: String,
        participantId: String,
        recordedByUserId: String? = null,
        recordedDeviceId: String? = null,
    ): VisitEntity {
        val participant = identityDao.getActiveParticipantById(participantId)
            ?: throw EntityNotFoundException("Peserta aktif '$participantId' tidak ditemukan untuk pendaftaran kunjungan.")

        val session = activityDao.getActiveSessionById(sessionId)
            ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")

        val now = clock()
        return database.withTransaction {
            val nextQueue = activityDao.getMaxQueueNumberInSession(session.sessionId) + 1
            val visit = VisitEntity(
                visitId = IdGenerator.newPermanentId("vis"),
                sessionId = session.sessionId,
                participantId = participant.participantId,
                categoryAtVisit = participant.primaryCategory,
                queueNumber = nextQueue,
                visitStatus = DatabaseConstants.VisitStatus.MENUNGGU,
                arrivedAt = now,
                recordedByUserId = recordedByUserId,
                recordedDeviceId = recordedDeviceId,
                createdAt = now,
                updatedAt = now,
                createdByUserId = recordedByUserId,
                updatedByUserId = recordedByUserId,
                version = 1L,
                activeRegistrationKey = "${session.sessionId}:${participant.participantId}",
                participantCode = participant.participantCode,
                currentStage = DatabaseConstants.VisitStage.REGISTRATION,
                registeredAt = now,
                registeredByUserId = recordedByUserId,
                registeredDeviceId = recordedDeviceId,
            )

            activityDao.insertVisitSafe(visit)

            activityDao.insertVisitStation(
                VisitStationEntity(
                    stationId = IdGenerator.newPermanentId("stn"),
                    visitId = visit.visitId,
                    stationCode = "MEJA_1_PENDAFTARAN",
                    stationStatus = "SELESAI",
                    handledByUserId = recordedByUserId,
                    startedAt = now,
                    finishedAt = now,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = recordedByUserId,
                    updatedByUserId = recordedByUserId,
                    version = 1L,
                    sessionId = session.sessionId,
                    stageOrder = 1,
                    queueNumber = nextQueue,
                    queueStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                    queuedAt = now,
                    completedByUserId = recordedByUserId,
                    completedDeviceId = recordedDeviceId,
                ),
            )

            activityDao.insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = "CHECK_IN",
                    eventDetail = "Antrean #$nextQueue terdaftar pada sesi ${session.sessionCode}",
                    actorUserId = recordedByUserId,
                    actorDeviceId = recordedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = session.sessionId,
                ),
            )

            syncSecurityDao.insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "visits",
                    recordId = visit.visitId,
                    action = DatabaseConstants.AuditAction.CREATE,
                    actorUserId = recordedByUserId,
                    actorDeviceId = recordedDeviceId,
                    summary = "Kunjungan peserta '$participantId' pada sesi '${session.sessionCode}'",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )

            visit
        }
    }

    suspend fun recordBasicMeasurement(
        visitId: String,
        measurementType: String,
        valueNumeric: Double?,
        valueText: String? = null,
        unit: String,
        recordedByUserId: String? = null,
    ): MeasurementEntity {
        val visit = activityDao.getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan '$visitId' tidak ditemukan.")

        val now = clock()
        val measurement = MeasurementEntity(
            measurementId = IdGenerator.newPermanentId("msr"),
            visitId = visit.visitId,
            participantId = visit.participantId,
            measurementType = measurementType,
            valueNumeric = valueNumeric,
            valueText = valueText,
            unit = unit,
            recordedAt = now,
            recordedByUserId = recordedByUserId,
            createdAt = now,
            updatedAt = now,
            createdByUserId = recordedByUserId,
            updatedByUserId = recordedByUserId,
            version = 1L,
        )
        examinationDao.insertMeasurement(measurement)
        return measurement
    }

    suspend fun recordBasicExamination(
        visitId: String,
        examCategory: String,
        summaryNote: String?,
        clinicalNote: String? = null,
        examinedByUserId: String? = null,
    ): ExaminationEntity {
        val visit = activityDao.getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan '$visitId' tidak ditemukan.")

        val now = clock()
        val exam = ExaminationEntity(
            examinationId = IdGenerator.newPermanentId("exm"),
            visitId = visit.visitId,
            participantId = visit.participantId,
            examCategory = examCategory,
            summaryNote = summaryNote,
            clinicalNote = clinicalNote,
            examinedAt = now,
            examinedByUserId = examinedByUserId,
            createdAt = now,
            updatedAt = now,
            createdByUserId = examinedByUserId,
            updatedByUserId = examinedByUserId,
            version = 1L,
        )
        examinationDao.insertExamination(exam)
        return exam
    }

    suspend fun recordBasicService(
        visitId: String,
        serviceType: String,
        details: Map<String, Pair<String, String?>> = emptyMap(),
        providedByUserId: String? = null,
    ): ServiceEntity {
        val visit = activityDao.getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan '$visitId' tidak ditemukan.")

        val now = clock()
        val service = ServiceEntity(
            serviceId = IdGenerator.newPermanentId("srv"),
            visitId = visit.visitId,
            participantId = visit.participantId,
            serviceType = serviceType,
            providedAt = now,
            providedByUserId = providedByUserId,
            createdAt = now,
            updatedAt = now,
            createdByUserId = providedByUserId,
            updatedByUserId = providedByUserId,
            version = 1L,
        )
        database.withTransaction {
            examinationDao.insertService(service)
            details.forEach { (key, valueUnit) ->
                examinationDao.insertServiceDetail(
                    ServiceDetailEntity(
                        serviceDetailId = IdGenerator.newPermanentId("svd"),
                        serviceId = service.serviceId,
                        detailKey = key,
                        detailValue = valueUnit.first,
                        unit = valueUnit.second,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = providedByUserId,
                        updatedByUserId = providedByUserId,
                        version = 1L,
                    ),
                )
            }
        }
        return service
    }

    suspend fun getVisitsForParticipant(participantId: String): List<VisitEntity> =
        activityDao.getVisitsForParticipant(participantId)

    suspend fun getVisitWithClinicalRecords(visitId: String): VisitWithClinicalRecords? =
        activityDao.getVisitWithClinicalRecords(visitId)
}
