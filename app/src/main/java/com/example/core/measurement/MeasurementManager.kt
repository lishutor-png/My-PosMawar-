package com.example.core.measurement

import androidx.room.withTransaction
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.model.ParticipantCategory
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitDetailBundle
import com.example.core.visit.VisitLeaseSummary
import com.example.core.visit.VisitQueueManager
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.EntityNotFoundException
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.data.local.host.entity.VisitEventEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.Locale

data class MeasurementFormContext(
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
    val formGroup: MeasurementFormGroup,
    val ageDisplayText: String?,
    val ageMonthsExact: Double?,
    val pregnancyReference: PregnancyReferenceInfo?,
    val currentStage: String,
    val visitStatus: String,
    val actorUserId: String,
    val actorName: String,
    val activeLease: VisitLeaseSummary?,
    val isLeaseOwnedByActor: Boolean,
    val canCreate: Boolean,
    val canEdit: Boolean,
    val existingRecord: MeasurementRecordSummary?,
    val hostCurrentTimeMs: Long,
)

data class MeasurementRecordSummary(
    val measurementGroupId: String,
    val visitId: String,
    val sessionId: String,
    val sessionCode: String,
    val sessionTitle: String,
    val sessionDate: String,
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val categoryAtMeasurement: String,
    val categoryLabel: String,
    val formGroup: MeasurementFormGroup,
    val measuredAt: Long,
    val recordedAt: Long,
    val recordedByUserId: String?,
    val recordedByName: String?,
    val deviceId: String?,
    val deviceName: String?,
    val notes: String?,
    val recordStatus: String,
    val recordStatusLabel: String,
    val version: Long,
    val correctionReason: String?,
    val correctedAt: Long?,
    val correctedByName: String?,
    val confirmExtremeAcknowledged: Boolean,
    val weightKg: Double?,
    val lengthOrHeightCm: Double?,
    val heightMethod: String?,
    val heightMethodLabel: String?,
    val measurementPosition: String?,
    val measurementPositionLabel: String?,
    val headCircumferenceCm: Double?,
    val ageAtMeasurementMonths: Double?,
    val lilaCm: Double?,
    val bpSystolicMmHg: Double?,
    val bpDiastolicMmHg: Double?,
    val bloodGlucoseMgDl: Double?,
    val bloodGlucoseType: String?,
    val bloodGlucoseTypeLabel: String?,
    val bpDisplayText: String,
    val bloodGlucoseDisplayText: String,
    val primarySummaryLine: String,
    val correctionHistory: List<MeasurementCorrectionEntry> = emptyList(),
)

data class MeasurementCorrectionEntry(
    val correctedAt: Long,
    val correctedByUserId: String?,
    val correctedByName: String,
    val summary: String,
    val previousVersion: Long?,
    val newVersion: Long?,
)

data class MeasurementComparisonSummary(
    val previousRecord: MeasurementRecordSummary,
    val currentRecord: MeasurementRecordSummary,
    val weightDeltaKg: Double?,
    val heightDeltaCm: Double?,
    val headCircDeltaCm: Double?,
    val lilaDeltaCm: Double?,
    val bpSystolicDelta: Double?,
    val bpDiastolicDelta: Double?,
    val bloodGlucoseDelta: Double?,
)

data class ParticipantMeasurementHistoryBundle(
    val participantId: String,
    val participantCode: String,
    val participantName: String,
    val currentCategory: String,
    val currentCategoryLabel: String,
    val gender: String,
    val birthDate: String,
    val records: List<MeasurementRecordSummary>,
    val comparison: MeasurementComparisonSummary?,
)

data class SingleMetricRecordSummary(
    val measurementId: String,
    val visitId: String,
    val sessionCode: String,
    val sessionTitle: String,
    val measuredAtEpochMs: Long,
    val valueNumeric: Double,
    val unit: String,
    val recordedByName: String?,
    val notes: String? = null,
    val statusLabel: String = "Tersimpan",
)

data class ParticipantSingleMeasurementHistories(
    val heightHistory: List<SingleMetricRecordSummary> = emptyList(),
    val weightHistory: List<SingleMetricRecordSummary> = emptyList(),
    val headCircumferenceHistory: List<SingleMetricRecordSummary> = emptyList(),
)

data class SaveMeasurementOutcome(
    val record: MeasurementRecordSummary,
    val visitDetail: VisitDetailBundle,
    val warningsAcknowledged: List<TechnicalPlausibilityWarning>,
)

/**
 * Pengelola domain pengukuran dasar Posyandu (Tahap 7B-2).
 *
 * Seluruh operasi penyimpanan & koreksi berjalan melalui otorisasi Host:
 * - Memvalidasi sesi pengguna & perangkat + permission default-deny (`measurements.*`).
 * - Memvalidasi tahap kunjungan (`MEASUREMENT`) dan kepemilikan lease aktif kader/perangkat.
 * - Menyimpan seluruh metrik kunjungan pada tabel `measurements` tanpa membuat tabel duplikat
 *   serta mempertahankan nilai kosong opsional (BP / Gula Darah) sebagai `TIDAK DILAKUKAN` (bukan 0).
 * - Menyelesaikan tahap `MEASUREMENT` dan meneruskan antrean ke `EXAMINATION` lewat aturan
 *   domain `VisitQueueManager` secara atomik setelah pengukuran valid tersimpan.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MeasurementManager(
    private val databaseController: HostDatabaseController,
    private val userAuthManager: UserAuthAccountManager,
    private val visitQueueManager: VisitQueueManager,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    fun observeVisitMeasurements(visitId: String): Flow<List<MeasurementRecordSummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.examinationDao().observeMeasurementsForVisit(visitId).map { rows ->
                groupRowsToSummaries(db, rows)
            }
        }
    }

    fun observeParticipantMeasurements(participantId: String): Flow<List<MeasurementRecordSummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.examinationDao().observeMeasurementsForParticipant(participantId).map { rows ->
                groupRowsToSummaries(db, rows)
            }
        }
    }

    suspend fun getFormContext(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String? = null,
    ): MeasurementFormContext {
        val actor = userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.MEASUREMENTS_VIEW,
                PosMawarPermission.MEASUREMENTS_CREATE,
                PosMawarPermission.MEASUREMENTS_EDIT,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)
        }

        val visit = db.activityDao().getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
        val session = db.activityDao().getActiveSessionById(visit.sessionId)
            ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")
        val participant = db.identityDao().getParticipantByIdIncludingDeleted(visit.participantId)
            ?: throw EntityNotFoundException("Peserta tidak ditemukan.")

        val category = visit.categoryAtVisit
        val formGroup = MeasurementFormGroup.fromParticipantCategory(category)
        val ageCalc = MeasurementValidationEngine.calculateAgeAtDate(participant.birthDate, now)
        val pregnancyRef = if (formGroup == MeasurementFormGroup.IBU_HAMIL) {
            val activePreg = db.categoryDao().getPregnanciesForParticipant(participant.participantId)
                .firstOrNull { !it.isDeleted && it.pregnancyStatus.uppercase(Locale.ROOT) == "AKTIF" }
                ?: db.categoryDao().getPregnanciesForParticipant(participant.participantId).firstOrNull { !it.isDeleted }
            MeasurementValidationEngine.calculatePregnancyReference(activePreg, now)
        } else {
            null
        }

        val activeLeaseEntity = db.activityDao().getActiveLeaseForVisit(visit.visitId)
        val leaseSummary = if (activeLeaseEntity != null) {
            val userMap = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
            val deviceMap = db.managementDao().getActiveDevices().associateBy { it.deviceId }
            VisitLeaseSummary(
                leaseId = activeLeaseEntity.leaseId,
                visitId = activeLeaseEntity.visitId,
                sessionId = activeLeaseEntity.sessionId,
                stationType = activeLeaseEntity.stationType,
                stationLabel = DatabaseConstants.VisitStage.displayLabel(activeLeaseEntity.stationType),
                userId = activeLeaseEntity.userId,
                userName = userMap[activeLeaseEntity.userId]?.fullName ?: activeLeaseEntity.userId,
                deviceId = activeLeaseEntity.deviceId,
                deviceName = deviceMap[activeLeaseEntity.deviceId]?.deviceName,
                claimedAt = activeLeaseEntity.claimedAt,
                expiresAt = activeLeaseEntity.expiresAt,
                lastRenewedAt = activeLeaseEntity.lastRenewedAt,
                releasedAt = activeLeaseEntity.releasedAt,
                releaseReason = activeLeaseEntity.releaseReason,
                isActive = activeLeaseEntity.isActive,
            )
        } else {
            null
        }

        val isOwner = leaseSummary != null &&
            leaseSummary.stationType == DatabaseConstants.VisitStage.MEASUREMENT &&
            leaseSummary.userId == actor.user.userId &&
            leaseSummary.deviceId == resolvedDeviceId

        val existing = groupRowsToSummaries(
            db,
            db.examinationDao().getMeasurementsForVisit(visit.visitId),
        ).firstOrNull()

        return MeasurementFormContext(
            visitId = visit.visitId,
            sessionId = session.sessionId,
            sessionCode = session.sessionCode,
            sessionTitle = session.title,
            sessionStatus = DatabaseConstants.SessionStatus.normalizeCanonical(session.status),
            participantId = participant.participantId,
            participantCode = participant.participantCode,
            participantName = participant.fullName,
            gender = participant.gender,
            birthDate = participant.birthDate,
            categoryAtVisit = category,
            categoryLabel = categoryDisplayLabel(category),
            formGroup = formGroup,
            ageDisplayText = ageCalc?.displayText,
            ageMonthsExact = ageCalc?.totalMonthsExact,
            pregnancyReference = pregnancyRef,
            currentStage = visit.currentStage,
            visitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus),
            actorUserId = actor.user.userId,
            actorName = actor.user.fullName,
            activeLease = leaseSummary,
            isLeaseOwnedByActor = isOwner,
            canCreate = actor.permissions.hasPermission(PosMawarPermission.MEASUREMENTS_CREATE),
            canEdit = actor.permissions.hasPermission(PosMawarPermission.MEASUREMENTS_EDIT),
            existingRecord = existing,
            hostCurrentTimeMs = now,
        )
    }

    suspend fun getMeasurementsForVisit(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String? = null,
    ): List<MeasurementRecordSummary> {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.MEASUREMENTS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        db.activityDao().getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
        val rows = db.examinationDao().getMeasurementsForVisit(visitId)
        return groupRowsToSummaries(db, rows)
    }

    suspend fun getMeasurementDetail(
        actorSessionToken: String,
        measurementIdOrGroupId: String,
        actorDeviceId: String? = null,
    ): MeasurementRecordSummary {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.MEASUREMENTS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val rows = resolveGroupRowsByIdOrGroup(db, measurementIdOrGroupId)
        return groupRowsToSummaries(db, rows).firstOrNull()
            ?: throw EntityNotFoundException("Data pengukuran tidak ditemukan.")
    }

    suspend fun getParticipantMeasurementHistory(
        actorSessionToken: String,
        participantId: String,
        fromDateIso: String? = null,
        toDateIso: String? = null,
        actorDeviceId: String? = null,
    ): ParticipantMeasurementHistoryBundle {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.MEASUREMENTS_VIEW_HISTORY,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val participant = db.identityDao().getParticipantByIdIncludingDeleted(participantId)
            ?: throw EntityNotFoundException("Peserta tidak ditemukan.")
        val allRows = db.examinationDao().getMeasurementsForParticipant(participantId)
        var summaries = groupRowsToSummaries(db, allRows)
            .sortedByDescending { it.measuredAt }

        val cleanFrom = fromDateIso?.trim()?.takeIf { it.isNotEmpty() }
        val cleanTo = toDateIso?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanFrom != null || cleanTo != null) {
            summaries = summaries.filter { rec ->
                val dateStr = MeasurementValidationEngine.formatDateIso(rec.measuredAt)
                (cleanFrom == null || dateStr >= cleanFrom) &&
                    (cleanTo == null || dateStr <= cleanTo)
            }
        }

        val comparison = if (summaries.size >= 2) {
            val current = summaries[0]
            val previous = summaries[1]
            MeasurementComparisonSummary(
                previousRecord = previous,
                currentRecord = current,
                weightDeltaKg = computeDelta(current.weightKg, previous.weightKg),
                heightDeltaCm = computeDelta(current.lengthOrHeightCm, previous.lengthOrHeightCm),
                headCircDeltaCm = computeDelta(current.headCircumferenceCm, previous.headCircumferenceCm),
                lilaDeltaCm = computeDelta(current.lilaCm, previous.lilaCm),
                bpSystolicDelta = computeDelta(current.bpSystolicMmHg, previous.bpSystolicMmHg),
                bpDiastolicDelta = computeDelta(current.bpDiastolicMmHg, previous.bpDiastolicMmHg),
                bloodGlucoseDelta = computeDelta(current.bloodGlucoseMgDl, previous.bloodGlucoseMgDl),
            )
        } else {
            null
        }

        return ParticipantMeasurementHistoryBundle(
            participantId = participant.participantId,
            participantCode = participant.participantCode,
            participantName = participant.fullName,
            currentCategory = participant.primaryCategory,
            currentCategoryLabel = categoryDisplayLabel(participant.primaryCategory),
            gender = participant.gender,
            birthDate = participant.birthDate,
            records = summaries,
            comparison = comparison,
        )
    }

    /**
     * Menyimpan pengukuran baru pada tahap MEASUREMENT untuk [visitId] dan memajukan tahap ke EXAMINATION
     * melalui aturan domain `VisitQueueManager` secara atomik.
     */
    suspend fun saveVisitMeasurement(
        actorSessionToken: String,
        visitId: String,
        payload: MeasurementInputPayload,
        expectedParticipantId: String? = null,
        expectedSessionId: String? = null,
        actorDeviceId: String? = null,
    ): SaveMeasurementOutcome {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.MEASUREMENTS_CREATE,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        lateinit var savedGroupId: String
        lateinit var acknowledgedWarnings: List<TechnicalPlausibilityWarning>

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)

            val visit = db.activityDao().getActiveVisitById(visitId)
                ?: throw EntityNotFoundException("Kunjungan tidak ditemukan. Pengukuran wajib terhubung ke kunjungan aktif.")
            val canonicalVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            if (canonicalVisitStatus == DatabaseConstants.VisitStatus.COMPLETED ||
                canonicalVisitStatus == DatabaseConstants.VisitStatus.CANCELLED
            ) {
                throw VisitConflictException(
                    code = "VISIT_NOT_ACTIVE",
                    message = "Kunjungan sudah berstatus ${DatabaseConstants.VisitStatus.displayLabel(canonicalVisitStatus)}.",
                )
            }

            if (!expectedParticipantId.isNullOrBlank() && expectedParticipantId.trim() != visit.participantId) {
                throw IllegalArgumentException("Identitas peserta tidak cocok dengan kunjungan target.")
            }
            if (!expectedSessionId.isNullOrBlank() && expectedSessionId.trim() != visit.sessionId) {
                throw IllegalArgumentException("Sesi Posyandu tidak cocok dengan sesi kunjungan.")
            }

            val session = db.activityDao().getActiveSessionById(visit.sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")
            if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                throw VisitConflictException(
                    code = "SESSION_NOT_OPEN",
                    message = "Pengukuran hanya dapat disimpan pada sesi berstatus Terbuka (OPEN).",
                )
            }

            val measurementStation = db.activityDao().getStationForVisitAndCode(
                visit.visitId,
                DatabaseConstants.VisitStage.MEASUREMENT,
            ) ?: throw VisitConflictException(
                code = "INVALID_STAGE_FOR_MEASUREMENT",
                message = "Kunjungan belum memasuki antrean Pengukuran.",
            )
            val isMeasurementStageEligible =
                visit.currentStage == DatabaseConstants.VisitStage.MEASUREMENT ||
                    visit.currentStage == DatabaseConstants.VisitStage.REGISTRATION
            if (!isMeasurementStageEligible ||
                measurementStation.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED ||
                measurementStation.queueStatus == DatabaseConstants.StationQueueStatus.CANCELLED
            ) {
                throw VisitConflictException(
                    code = "INVALID_STAGE_FOR_MEASUREMENT",
                    message = "Pengukuran hanya dapat diisi saat kunjungan berada di tahap Pengukuran (tahap saat ini: ${DatabaseConstants.VisitStage.displayLabel(visit.currentStage)}).",
                )
            }

            val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
            if (activeLease == null || activeLease.stationType != DatabaseConstants.VisitStage.MEASUREMENT) {
                throw VisitConflictException(
                    code = "LEASE_REQUIRED",
                    message = "Klaim kunjungan pada meja Pengukuran terlebih dahulu sebelum menyimpan hasil.",
                )
            }
            if (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId) {
                val holder = db.managementDao().getActiveUserById(activeLease.userId)?.fullName ?: activeLease.userId
                throw VisitConflictException(
                    code = "VISIT_LOCKED_BY_OTHER",
                    message = "Kunjungan sedang diklaim oleh $holder. Hanya pemegang lease aktif yang boleh menyimpan pengukuran.",
                    blockingId = activeLease.leaseId,
                )
            }

            val existingForVisit = db.examinationDao().getMeasurementsForVisit(visit.visitId)
            val alreadyCompletedFull = existingForVisit.isNotEmpty() &&
                measurementStation.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED
            if (alreadyCompletedFull) {
                throw VisitConflictException(
                    code = "MEASUREMENT_ALREADY_EXISTS",
                    message = "Pengukuran untuk kunjungan ini sudah pernah disimpan. Gunakan fitur Koreksi Pengukuran jika ingin mengubah.",
                )
            }

            val participant = db.identityDao().getActiveParticipantById(visit.participantId)
                ?: throw EntityNotFoundException("Peserta pada kunjungan tidak ditemukan atau sudah diarsipkan.")

            val validation = MeasurementValidationEngine.validate(
                categoryCode = visit.categoryAtVisit,
                payload = payload,
            )
            if (validation.fieldErrors.isNotEmpty()) {
                throw MeasurementValidationException(
                    code = "MEASUREMENT_VALIDATION_ERROR",
                    message = validation.firstErrorMessage ?: "Input pengukuran tidak valid.",
                    fieldErrors = validation.fieldErrors,
                    technicalWarnings = validation.technicalWarnings,
                )
            }
            if (validation.requiresExtremeConfirmation) {
                throw MeasurementValidationException(
                    code = "MEASUREMENT_EXTREME_CONFIRMATION_REQUIRED",
                    message = validation.technicalWarnings.firstOrNull()?.message
                        ?: "Terdapat nilai ekstrem di luar rentang teknis umum. Konfirmasi ulang sebelum menyimpan.",
                    technicalWarnings = validation.technicalWarnings,
                )
            }

            val parsed = requireNotNull(validation.parsedValues)
            acknowledgedWarnings = if (parsed.confirmExtremeAcknowledged) validation.technicalWarnings else emptyList()
            savedGroupId = existingForVisit.firstNotNullOfOrNull { it.measurementGroupId?.takeIf(String::isNotBlank) }
                ?: IdGenerator.newPermanentId("mgrp")

            val ageCalc = if (parsed.formGroup == MeasurementFormGroup.BAYI_BALITA) {
                MeasurementValidationEngine.calculateAgeAtDate(participant.birthDate, now)
            } else {
                null
            }

            val entities = buildMeasurementEntities(
                groupId = savedGroupId,
                visit = visit,
                session = session,
                participantCategoryAtVisit = visit.categoryAtVisit,
                parsed = parsed,
                ageMonthsExact = ageCalc?.totalMonthsExact,
                actorUserId = actor.user.userId,
                actorDeviceId = resolvedDeviceId,
                measuredAt = now,
                recordStatus = DatabaseConstants.MeasurementRecordStatus.ACTIVE,
                correctionReason = null,
                correctedAt = null,
                correctedByUserId = null,
                version = 1L,
            )
            if (existingForVisit.isEmpty()) {
                entities.forEach { db.examinationDao().insertMeasurement(it) }
            } else {
                // Jika sebelumnya ada input modular satuan (TB/BB/LK), perbarui metrik yg sama tanpa duplikasi baris
                val existingByType = existingForVisit.associateBy { it.measurementType }
                entities.forEach { candidate ->
                    val existing = existingByType[candidate.measurementType]
                    if (existing != null) {
                        db.examinationDao().updateMeasurement(
                            existing.copy(
                                measurementGroupId = savedGroupId,
                                valueNumeric = candidate.valueNumeric,
                                valueText = candidate.valueText,
                                unit = candidate.unit,
                                notes = candidate.notes ?: existing.notes,
                                updatedAt = now,
                                updatedByUserId = actor.user.userId,
                                confirmExtremeAcknowledged = candidate.confirmExtremeAcknowledged,
                                version = existing.version + 1L,
                            ),
                        )
                    } else {
                        db.examinationDao().insertMeasurement(candidate)
                    }
                }
            }

            val summaryText = buildCompactAuditText(parsed)
            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = DatabaseConstants.VisitEventType.MEASUREMENT_RECORDED,
                    eventDetail = "Pengukuran dasar (${parsed.formGroup.displayLabel}) dicatat oleh ${actor.user.fullName}: $summaryText",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = visit.sessionId,
                    previousStatus = measurementStation.queueStatus,
                    newStatus = DatabaseConstants.StationQueueStatus.COMPLETED,
                    stationType = DatabaseConstants.VisitStage.MEASUREMENT,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "measurements",
                    recordId = savedGroupId,
                    action = DatabaseConstants.AuditAction.MEASUREMENT_CREATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Pengukuran kunjungan #${visit.queueNumber} ($summaryText) disimpan oleh '${actor.user.fullName}'.",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )

            // Setelah pengukuran tersimpan dan tervalidasi, selesaikan tahap MEASUREMENT melalui aturan domain Tahap 7B-1
            visitQueueManager.completeStationStageLocked(
                db = db,
                actor = actor,
                resolvedDeviceId = resolvedDeviceId,
                visitId = visit.visitId,
                cleanStation = DatabaseConstants.VisitStage.MEASUREMENT,
                cleanNotes = parsed.notes,
                now = now,
            )
        }

        val savedRecord = getMeasurementDetail(
            actorSessionToken = actorSessionToken,
            measurementIdOrGroupId = savedGroupId,
            actorDeviceId = resolvedDeviceId,
        )
        val visitDetail = visitQueueManager.getVisitDetail(
            actorSessionToken = actorSessionToken,
            visitId = visitId,
            actorDeviceId = resolvedDeviceId,
        )
        return SaveMeasurementOutcome(
            record = savedRecord,
            visitDetail = visitDetail,
            warningsAcknowledged = acknowledgedWarnings,
        )
    }

    /**
     * Koreksi hasil pengukuran yang sudah tersimpan.
     * Wajib memiliki permission khusus `measurements.edit`, alasan koreksi, serta mencatat audit trail lengkap.
     */
    suspend fun updateMeasurement(
        actorSessionToken: String,
        measurementIdOrGroupId: String,
        payload: MeasurementInputPayload,
        correctionReason: String,
        actorDeviceId: String? = null,
    ): MeasurementRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.MEASUREMENTS_EDIT,
            expectedDeviceId = actorDeviceId,
        )
        val cleanReason = correctionReason.trim()
        require(cleanReason.length >= 3) {
            "Alasan koreksi hasil pengukuran wajib diisi minimal 3 karakter."
        }
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        lateinit var resolvedGroupId: String

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)

            val existingRows = resolveGroupRowsByIdOrGroup(db, measurementIdOrGroupId)
            val firstRow = existingRows.first()
            resolvedGroupId = firstRow.measurementGroupId ?: "mgrp_${firstRow.visitId}"
            val visit = db.activityDao().getActiveVisitById(firstRow.visitId)
                ?: throw EntityNotFoundException("Kunjungan terkait pengukuran tidak ditemukan.")
            val session = db.activityDao().getActiveSessionById(visit.sessionId)
                ?: throw EntityNotFoundException("Sesi terkait pengukuran tidak ditemukan.")
            val participant = db.identityDao().getParticipantByIdIncludingDeleted(firstRow.participantId)
                ?: throw EntityNotFoundException("Peserta terkait pengukuran tidak ditemukan.")

            val canonicalStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            if (canonicalStatus == DatabaseConstants.VisitStatus.CANCELLED) {
                throw VisitConflictException(
                    code = "VISIT_CANCELLED",
                    message = "Pengukuran pada kunjungan yang dibatalkan tidak dapat dikoreksi.",
                )
            }
            if (canonicalStatus == DatabaseConstants.VisitStatus.COMPLETED) {
                throw VisitConflictException(
                    code = "VISIT_COMPLETED_LOCKED",
                    message = "Kunjungan sudah berstatus COMPLETED dan dikunci. Gunakan menu Penyelesaian & Koreksi Kunjungan Selesai dengan izin khusus.",
                )
            }
            if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                throw VisitConflictException(
                    code = "SESSION_CLOSED_LOCKED",
                    message = "Sesi Posyandu sudah ditutup/dibatalkan sehingga pengukuran tidak dapat diubah melalui alur biasa.",
                )
            }

            // Jika masih aktif diklaim di tahap MEASUREMENT oleh kader lain, tolak agar tidak menabrak lease
            val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
            if (activeLease != null &&
                activeLease.stationType == DatabaseConstants.VisitStage.MEASUREMENT &&
                (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId)
            ) {
                val holder = db.managementDao().getActiveUserById(activeLease.userId)?.fullName ?: activeLease.userId
                throw VisitConflictException(
                    code = "VISIT_LOCKED_BY_OTHER",
                    message = "Kunjungan sedang diklaim oleh $holder pada tahap Pengukuran.",
                    blockingId = activeLease.leaseId,
                )
            }

            val historicalCategory = firstRow.categoryAtMeasurement ?: visit.categoryAtVisit
            val validation = MeasurementValidationEngine.validate(
                categoryCode = historicalCategory,
                payload = payload,
            )
            if (validation.fieldErrors.isNotEmpty()) {
                throw MeasurementValidationException(
                    code = "MEASUREMENT_VALIDATION_ERROR",
                    message = validation.firstErrorMessage ?: "Input koreksi pengukuran tidak valid.",
                    fieldErrors = validation.fieldErrors,
                    technicalWarnings = validation.technicalWarnings,
                )
            }
            if (validation.requiresExtremeConfirmation) {
                throw MeasurementValidationException(
                    code = "MEASUREMENT_EXTREME_CONFIRMATION_REQUIRED",
                    message = validation.technicalWarnings.firstOrNull()?.message
                        ?: "Terdapat nilai ekstrem di luar rentang teknis umum. Konfirmasi ulang sebelum menyimpan koreksi.",
                    technicalWarnings = validation.technicalWarnings,
                )
            }

            val parsed = requireNotNull(validation.parsedValues)
            val prevSummary = groupRowsToSummaries(db, existingRows).firstOrNull()?.primarySummaryLine ?: "-"
            val maxPrevVersion = existingRows.maxOfOrNull { it.version } ?: 1L
            val nextVersion = maxPrevVersion + 1L

            val ageMonths = if (parsed.formGroup == MeasurementFormGroup.BAYI_BALITA) {
                val referenceTime = firstRow.measuredAt.takeIf { it > 0L } ?: firstRow.recordedAt
                MeasurementValidationEngine.calculateAgeAtDate(participant.birthDate, referenceTime)?.totalMonthsExact
            } else {
                null
            }

            val desiredRows = buildMeasurementEntities(
                groupId = resolvedGroupId,
                visit = visit,
                session = session,
                participantCategoryAtVisit = historicalCategory,
                parsed = parsed,
                ageMonthsExact = ageMonths,
                actorUserId = actor.user.userId,
                actorDeviceId = resolvedDeviceId,
                measuredAt = firstRow.measuredAt.takeIf { it > 0L } ?: firstRow.recordedAt,
                recordStatus = DatabaseConstants.MeasurementRecordStatus.CORRECTED,
                correctionReason = cleanReason,
                correctedAt = now,
                correctedByUserId = actor.user.userId,
                version = nextVersion,
            ).associateBy { it.measurementType }

            val existingByType = existingRows.associateBy { it.measurementType }

            // 1. Update baris lama atau soft-delete baris opsional yang dikosongkan saat koreksi
            existingByType.forEach { (type, oldRow) ->
                val replacement = desiredRows[type]
                if (replacement != null) {
                    db.examinationDao().updateMeasurement(
                        oldRow.copy(
                            sessionId = visit.sessionId,
                            measurementGroupId = resolvedGroupId,
                            categoryAtMeasurement = historicalCategory,
                            valueNumeric = replacement.valueNumeric,
                            valueText = replacement.valueText,
                            unit = replacement.unit,
                            notes = replacement.notes,
                            recordStatus = DatabaseConstants.MeasurementRecordStatus.CORRECTED,
                            correctionReason = cleanReason,
                            correctedAt = now,
                            correctedByUserId = actor.user.userId,
                            confirmExtremeAcknowledged = parsed.confirmExtremeAcknowledged,
                            updatedAt = now,
                            updatedByUserId = actor.user.userId,
                            version = nextVersion,
                        ),
                    )
                } else {
                    // Contoh: pemeriksaan opsional Lansia dihapus saat koreksi -> jangan jadi 0, soft-delete dengan jejak
                    db.examinationDao().updateMeasurement(
                        oldRow.copy(
                            isDeleted = true,
                            deletedAt = now,
                            deletedByUserId = actor.user.userId,
                            recordStatus = DatabaseConstants.MeasurementRecordStatus.CANCELLED,
                            correctionReason = cleanReason,
                            correctedAt = now,
                            correctedByUserId = actor.user.userId,
                            updatedAt = now,
                            updatedByUserId = actor.user.userId,
                            version = nextVersion,
                        ),
                    )
                }
            }

            // 2. Sisipkan baris metrik baru yang sebelumnya tidak ada (mis. BP atau gula darah baru diisi saat koreksi)
            desiredRows.forEach { (type, newRow) ->
                if (!existingByType.containsKey(type)) {
                    db.examinationDao().insertMeasurement(
                        newRow.copy(
                            recordedAt = firstRow.recordedAt,
                            recordedByUserId = firstRow.recordedByUserId ?: actor.user.userId,
                            createdAt = now,
                            updatedAt = now,
                            createdByUserId = actor.user.userId,
                            updatedByUserId = actor.user.userId,
                            version = nextVersion,
                        ),
                    )
                }
            }

            val nextSummary = buildCompactAuditText(parsed)
            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = DatabaseConstants.VisitEventType.MEASUREMENT_CORRECTED,
                    eventDetail = "Koreksi pengukuran oleh ${actor.user.fullName} ($cleanReason): $nextSummary",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = visit.sessionId,
                    previousStatus = firstRow.recordStatus,
                    newStatus = DatabaseConstants.MeasurementRecordStatus.CORRECTED,
                    stationType = DatabaseConstants.VisitStage.MEASUREMENT,
                ),
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "measurements",
                    recordId = resolvedGroupId,
                    action = DatabaseConstants.AuditAction.MEASUREMENT_CORRECTED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Koreksi pengukuran '$resolvedGroupId' alasan '$cleanReason': [$prevSummary] -> [$nextSummary].",
                    previousVersion = maxPrevVersion,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        return getMeasurementDetail(
            actorSessionToken = actorSessionToken,
            measurementIdOrGroupId = resolvedGroupId,
            actorDeviceId = actorDeviceId,
        )
    }

    /**
     * Menyimpan satu jenis pengukuran mandiri (mis. Tinggi Badan, Berat Badan, atau Lingkar Kepala)
     * ke tabel `measurements` tanpa menimpa maupun menghapus jenis pengukuran lain pada kunjungan yang sama.
     */
    suspend fun saveSingleMeasurement(
        actorSessionToken: String,
        visitId: String,
        measurementType: String,
        valueNumeric: Double,
        unit: String,
        notes: String? = null,
        extraTextMetrics: Map<String, String> = emptyMap(),
        actorDeviceId: String? = null,
    ): SingleMetricRecordSummary {
        val cleanType = measurementType.trim().uppercase(Locale.ROOT)
        val cleanUnit = unit.trim()
        require(cleanType.isNotEmpty() && cleanUnit.isNotEmpty()) {
            "Jenis dan satuan pengukuran wajib diisi."
        }
        require(valueNumeric.isFinite() && valueNumeric > 0.0) {
            "Nilai pengukuran harus berupa angka positif yang valid."
        }

        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.MEASUREMENTS_CREATE,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        val cleanNotes = notes?.trim()?.takeIf { it.isNotEmpty() }

        lateinit var savedId: String
        var savedMeasuredAt = now
        var savedStatusLabel = "Tersimpan"
        lateinit var sessionCode: String
        lateinit var sessionTitle: String

        db.withTransaction {
            val visit = db.activityDao().getActiveVisitById(visitId)
                ?: throw EntityNotFoundException("Kunjungan tidak ditemukan. Pengukuran wajib terhubung ke kunjungan aktif.")
            val canonicalVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            if (canonicalVisitStatus == DatabaseConstants.VisitStatus.CANCELLED) {
                throw VisitConflictException(
                    code = "VISIT_CANCELLED",
                    message = "Pengukuran tidak dapat ditambahkan pada kunjungan yang dibatalkan.",
                )
            }
            val session = db.activityDao().getActiveSessionById(visit.sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")
            if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                throw VisitConflictException(
                    code = "SESSION_NOT_OPEN",
                    message = "Pengukuran hanya dapat disimpan pada sesi berstatus Terbuka (OPEN).",
                )
            }
            sessionCode = session.sessionCode
            sessionTitle = session.title

            val existingForVisit = db.examinationDao().getMeasurementsForVisit(visit.visitId)
            val groupId = existingForVisit.firstNotNullOfOrNull { it.measurementGroupId?.takeIf(String::isNotBlank) }
                ?: IdGenerator.newPermanentId("mgrp")
            val existingSameType = existingForVisit.firstOrNull {
                it.measurementType.equals(cleanType, ignoreCase = true)
            }

            if (existingSameType != null) {
                val nextVersion = existingSameType.version + 1L
                db.examinationDao().updateMeasurement(
                    existingSameType.copy(
                        valueNumeric = valueNumeric,
                        unit = cleanUnit,
                        notes = cleanNotes ?: existingSameType.notes,
                        recordStatus = DatabaseConstants.MeasurementRecordStatus.CORRECTED,
                        correctedAt = now,
                        correctedByUserId = actor.user.userId,
                        updatedAt = now,
                        updatedByUserId = actor.user.userId,
                        version = nextVersion,
                    ),
                )
                savedId = existingSameType.measurementId
                savedMeasuredAt = existingSameType.measuredAt.takeIf { it > 0L } ?: now
                savedStatusLabel = "Diperbarui"
                db.syncSecurityDao().insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "measurements",
                        recordId = savedId,
                        action = DatabaseConstants.AuditAction.MEASUREMENT_CORRECTED,
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        summary = "Pembaruan modular $cleanType=$valueNumeric $cleanUnit pada kunjungan #${visit.queueNumber}.",
                        previousVersion = existingSameType.version,
                        newVersion = nextVersion,
                        createdAt = now,
                    ),
                )
            } else {
                savedId = IdGenerator.newPermanentId("msr")
                savedMeasuredAt = now
                db.examinationDao().insertMeasurement(
                    MeasurementEntity(
                        measurementId = savedId,
                        visitId = visit.visitId,
                        participantId = visit.participantId,
                        measurementType = cleanType,
                        valueNumeric = valueNumeric,
                        valueText = null,
                        unit = cleanUnit,
                        recordedAt = now,
                        recordedByUserId = actor.user.userId,
                        isDeleted = false,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actor.user.userId,
                        updatedByUserId = actor.user.userId,
                        version = 1L,
                        sessionId = session.sessionId,
                        measurementGroupId = groupId,
                        categoryAtMeasurement = visit.categoryAtVisit,
                        deviceId = resolvedDeviceId,
                        measuredAt = now,
                        notes = cleanNotes,
                        recordStatus = DatabaseConstants.MeasurementRecordStatus.ACTIVE,
                    ),
                )
                db.syncSecurityDao().insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "measurements",
                        recordId = savedId,
                        action = DatabaseConstants.AuditAction.MEASUREMENT_CREATED,
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        summary = "Input modular $cleanType=$valueNumeric $cleanUnit pada kunjungan #${visit.queueNumber}.",
                        previousVersion = null,
                        newVersion = 1L,
                        createdAt = now,
                    ),
                )
            }

            // Opsional: simpan metadata teks pendamping (mis. metode ukur TB/PB) tanpa menyentuh metrik lain
            extraTextMetrics.forEach { (metaType, metaValue) ->
                val cleanMetaType = metaType.trim().uppercase(Locale.ROOT)
                val cleanMetaValue = metaValue.trim()
                if (cleanMetaType.isNotEmpty() && cleanMetaValue.isNotEmpty()) {
                    val existingMeta = existingForVisit.firstOrNull {
                        it.measurementType.equals(cleanMetaType, ignoreCase = true)
                    }
                    if (existingMeta != null) {
                        db.examinationDao().updateMeasurement(
                            existingMeta.copy(
                                valueText = cleanMetaValue,
                                updatedAt = now,
                                updatedByUserId = actor.user.userId,
                                version = existingMeta.version + 1L,
                            ),
                        )
                    } else {
                        db.examinationDao().insertMeasurement(
                            MeasurementEntity(
                                measurementId = IdGenerator.newPermanentId("msr"),
                                visitId = visit.visitId,
                                participantId = visit.participantId,
                                measurementType = cleanMetaType,
                                valueNumeric = null,
                                valueText = cleanMetaValue,
                                unit = "kode",
                                recordedAt = now,
                                recordedByUserId = actor.user.userId,
                                isDeleted = false,
                                createdAt = now,
                                updatedAt = now,
                                createdByUserId = actor.user.userId,
                                updatedByUserId = actor.user.userId,
                                version = 1L,
                                sessionId = session.sessionId,
                                measurementGroupId = groupId,
                                categoryAtMeasurement = visit.categoryAtVisit,
                                deviceId = resolvedDeviceId,
                                measuredAt = now,
                                notes = null,
                                recordStatus = DatabaseConstants.MeasurementRecordStatus.ACTIVE,
                            ),
                        )
                    }
                }
            }
        }

        return SingleMetricRecordSummary(
            measurementId = savedId,
            visitId = visitId,
            sessionCode = sessionCode,
            sessionTitle = sessionTitle,
            measuredAtEpochMs = savedMeasuredAt,
            valueNumeric = valueNumeric,
            unit = cleanUnit,
            recordedByName = actor.user.fullName,
            notes = cleanNotes,
            statusLabel = savedStatusLabel,
        )
    }

    /**
     * Mengambil riwayat pengukuran peserta yang sudah dipisah berdasarkan jenisnya:
     * Tinggi Badan (cm), Berat Badan (kg), dan Lingkar Kepala (cm).
     */
    suspend fun getParticipantSingleMeasurementHistories(
        actorSessionToken: String,
        participantId: String,
        actorDeviceId: String? = null,
    ): ParticipantSingleMeasurementHistories {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.MEASUREMENTS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val allRows = db.examinationDao().getMeasurementsForParticipant(participantId)
            .sortedByDescending { it.measuredAt.takeIf { ts -> ts > 0L } ?: it.recordedAt }
        if (allRows.isEmpty()) return ParticipantSingleMeasurementHistories()

        val userMap = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val sessionCache = mutableMapOf<String, PosyanduSessionEntity?>()

        suspend fun toSingleItem(row: MeasurementEntity): SingleMetricRecordSummary? {
            val numeric = row.valueNumeric ?: return null
            val sid = row.sessionId.orEmpty()
            val session = if (sid.isNotEmpty()) {
                sessionCache.getOrPut(sid) { db.activityDao().getActiveSessionById(sid) }
            } else {
                null
            }
            return SingleMetricRecordSummary(
                measurementId = row.measurementId,
                visitId = row.visitId,
                sessionCode = session?.sessionCode ?: "-",
                sessionTitle = session?.title ?: "Sesi Posyandu",
                measuredAtEpochMs = row.measuredAt.takeIf { it > 0L } ?: row.recordedAt,
                valueNumeric = numeric,
                unit = row.unit,
                recordedByName = row.recordedByUserId?.let { userMap[it]?.fullName ?: it },
                notes = row.notes,
                statusLabel = DatabaseConstants.MeasurementRecordStatus.displayLabel(row.recordStatus),
            )
        }

        val height = allRows.filter {
            it.measurementType.equals(DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM, ignoreCase = true) ||
                it.measurementType.equals("HEIGHT", ignoreCase = true) ||
                it.measurementType.equals("TINGGI_BADAN", ignoreCase = true) ||
                it.measurementType.equals("LENGTH", ignoreCase = true) ||
                it.measurementType.equals("PANJANG_BADAN", ignoreCase = true)
        }.mapNotNull { toSingleItem(it) }

        val weight = allRows.filter {
            it.measurementType.equals(DatabaseConstants.MeasurementType.WEIGHT_KG, ignoreCase = true) ||
                it.measurementType.equals("WEIGHT", ignoreCase = true) ||
                it.measurementType.equals("BERAT_BADAN", ignoreCase = true)
        }.mapNotNull { toSingleItem(it) }

        val headCirc = allRows.filter {
            it.measurementType.equals(DatabaseConstants.MeasurementType.HEAD_CIRCUMFERENCE_CM, ignoreCase = true) ||
                it.measurementType.equals("HEAD_CIRCUMFERENCE", ignoreCase = true) ||
                it.measurementType.equals("LINGKAR_KEPALA", ignoreCase = true)
        }.mapNotNull { toSingleItem(it) }

        return ParticipantSingleMeasurementHistories(
            heightHistory = height,
            weightHistory = weight,
            headCircumferenceHistory = headCirc,
        )
    }

    private suspend fun resolveGroupRowsByIdOrGroup(
        db: PosMawarHostDatabase,
        idOrGroup: String,
    ): List<MeasurementEntity> {
        val clean = idOrGroup.trim()
        if (clean.isEmpty()) throw EntityNotFoundException("ID pengukuran tidak valid.")
        val byGroup = db.examinationDao().getMeasurementsByGroupId(clean)
        if (byGroup.isNotEmpty()) return byGroup
        val bySingle = db.examinationDao().getMeasurementById(clean)
        if (bySingle != null) {
            val groupId = bySingle.measurementGroupId
            return if (!groupId.isNullOrBlank()) {
                db.examinationDao().getMeasurementsByGroupId(groupId).ifEmpty { listOf(bySingle) }
            } else {
                db.examinationDao().getMeasurementsForVisit(bySingle.visitId).ifEmpty { listOf(bySingle) }
            }
        }
        val byVisit = db.examinationDao().getMeasurementsForVisit(clean)
        if (byVisit.isNotEmpty()) return byVisit
        throw EntityNotFoundException("Data pengukuran tidak ditemukan.")
    }

    private fun buildMeasurementEntities(
        groupId: String,
        visit: VisitEntity,
        session: PosyanduSessionEntity,
        participantCategoryAtVisit: String,
        parsed: ValidatedMeasurementValues,
        ageMonthsExact: Double?,
        actorUserId: String,
        actorDeviceId: String,
        measuredAt: Long,
        recordStatus: String,
        correctionReason: String?,
        correctedAt: Long?,
        correctedByUserId: String?,
        version: Long,
    ): List<MeasurementEntity> {
        val list = mutableListOf<MeasurementEntity>()
        fun addMetric(type: String, valueNumeric: Double? = null, valueText: String? = null, unit: String) {
            list += MeasurementEntity(
                measurementId = IdGenerator.newPermanentId("msr"),
                visitId = visit.visitId,
                participantId = visit.participantId,
                measurementType = type,
                valueNumeric = valueNumeric,
                valueText = valueText,
                unit = unit,
                recordedAt = measuredAt,
                recordedByUserId = actorUserId,
                isDeleted = false,
                createdAt = measuredAt,
                updatedAt = measuredAt,
                createdByUserId = actorUserId,
                updatedByUserId = actorUserId,
                version = version,
                sessionId = session.sessionId,
                measurementGroupId = groupId,
                categoryAtMeasurement = participantCategoryAtVisit,
                deviceId = actorDeviceId,
                measuredAt = measuredAt,
                notes = parsed.notes,
                recordStatus = recordStatus,
                correctionReason = correctionReason,
                correctedAt = correctedAt,
                correctedByUserId = correctedByUserId,
                confirmExtremeAcknowledged = parsed.confirmExtremeAcknowledged,
            )
        }

        addMetric(DatabaseConstants.MeasurementType.WEIGHT_KG, valueNumeric = parsed.weightKg, unit = "kg")

        when (parsed.formGroup) {
            MeasurementFormGroup.BAYI_BALITA -> {
                parsed.lengthOrHeightCm?.let {
                    addMetric(DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM, valueNumeric = it, unit = "cm")
                }
                parsed.heightMethod?.let {
                    addMetric(DatabaseConstants.MeasurementType.HEIGHT_METHOD, valueText = it, unit = "kode")
                }
                parsed.measurementPosition?.let {
                    addMetric(DatabaseConstants.MeasurementType.MEASUREMENT_POSITION, valueText = it, unit = "kode")
                }
                parsed.headCircumferenceCm?.let {
                    addMetric(DatabaseConstants.MeasurementType.HEAD_CIRCUMFERENCE_CM, valueNumeric = it, unit = "cm")
                }
                ageMonthsExact?.let {
                    addMetric(DatabaseConstants.MeasurementType.AGE_AT_MEASUREMENT_MONTHS, valueNumeric = it, unit = "bulan")
                }
            }
            MeasurementFormGroup.IBU_HAMIL -> {
                parsed.lilaCm?.let {
                    addMetric(DatabaseConstants.MeasurementType.LILA_CM, valueNumeric = it, unit = "cm")
                }
            }
            MeasurementFormGroup.IBU_NIFAS_MENYUSUI -> Unit
            MeasurementFormGroup.LANSIA -> {
                parsed.lengthOrHeightCm?.let {
                    addMetric(DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM, valueNumeric = it, unit = "cm")
                }
                // Hanya simpan tekanan darah jika pasangan sistolik & diastolik benar-benar diisi
                if (parsed.bpSystolicMmHg != null && parsed.bpDiastolicMmHg != null) {
                    addMetric(DatabaseConstants.MeasurementType.BP_SYSTOLIC_MMHG, valueNumeric = parsed.bpSystolicMmHg, unit = "mmHg")
                    addMetric(DatabaseConstants.MeasurementType.BP_DIASTOLIC_MMHG, valueNumeric = parsed.bpDiastolicMmHg, unit = "mmHg")
                }
                // Hanya simpan gula darah jika nilai & jenis pemeriksaan benar-benar diisi
                if (parsed.bloodGlucoseMgDl != null && parsed.bloodGlucoseType != null) {
                    addMetric(DatabaseConstants.MeasurementType.BLOOD_GLUCOSE_MG_DL, valueNumeric = parsed.bloodGlucoseMgDl, unit = "mg/dL")
                    addMetric(DatabaseConstants.MeasurementType.BLOOD_GLUCOSE_TYPE, valueText = parsed.bloodGlucoseType, unit = "kode")
                }
            }
        }
        return list
    }

    internal suspend fun groupRowsToSummaries(
        db: PosMawarHostDatabase,
        rows: List<MeasurementEntity>,
    ): List<MeasurementRecordSummary> {
        if (rows.isEmpty()) return emptyList()
        val userMap = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val deviceMap = db.managementDao().getActiveDevices().associateBy { it.deviceId }

        val grouped = rows.groupBy { row ->
            row.measurementGroupId?.takeIf { it.isNotBlank() } ?: "mgrp_${row.visitId}"
        }

        return grouped.entries.mapNotNull { (groupId, groupRows) ->
            val anchor = groupRows.firstOrNull() ?: return@mapNotNull null
            val visit = db.activityDao().getActiveVisitById(anchor.visitId)
            val resolvedSessionId = anchor.sessionId ?: visit?.sessionId.orEmpty()
            val session = if (resolvedSessionId.isNotEmpty()) {
                db.activityDao().getActiveSessionById(resolvedSessionId)
            } else {
                null
            }
            val participant = db.identityDao().getParticipantByIdIncludingDeleted(anchor.participantId)
            val category = anchor.categoryAtMeasurement
                ?: visit?.categoryAtVisit
                ?: participant?.primaryCategory
                ?: ParticipantCategory.BALITA.name
            val formGroup = MeasurementFormGroup.fromParticipantCategory(category)

            fun numericOf(type: String): Double? =
                groupRows.firstOrNull { it.measurementType == type }?.valueNumeric

            fun textOf(type: String): String? =
                groupRows.firstOrNull { it.measurementType == type }?.valueText

            val weight = numericOf(DatabaseConstants.MeasurementType.WEIGHT_KG)
            val height = numericOf(DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM)
            val heightMethod = textOf(DatabaseConstants.MeasurementType.HEIGHT_METHOD)
            val position = textOf(DatabaseConstants.MeasurementType.MEASUREMENT_POSITION)
            val headCirc = numericOf(DatabaseConstants.MeasurementType.HEAD_CIRCUMFERENCE_CM)
            val ageMonths = numericOf(DatabaseConstants.MeasurementType.AGE_AT_MEASUREMENT_MONTHS)
            val lila = numericOf(DatabaseConstants.MeasurementType.LILA_CM)
            val sys = numericOf(DatabaseConstants.MeasurementType.BP_SYSTOLIC_MMHG)
            val dia = numericOf(DatabaseConstants.MeasurementType.BP_DIASTOLIC_MMHG)
            val glucose = numericOf(DatabaseConstants.MeasurementType.BLOOD_GLUCOSE_MG_DL)
            val glucoseType = textOf(DatabaseConstants.MeasurementType.BLOOD_GLUCOSE_TYPE)

            val bpText = if (sys != null && dia != null) {
                "${MeasurementValidationEngine.formatIndonesianDecimal(sys, 0)}/${MeasurementValidationEngine.formatIndonesianDecimal(dia, 0)} mmHg"
            } else {
                "Tidak dilakukan"
            }
            val glucoseText = if (glucose != null) {
                val typeLabel = DatabaseConstants.BloodGlucoseType.displayLabel(glucoseType)
                if (typeLabel != "-") {
                    "${MeasurementValidationEngine.formatIndonesianDecimal(glucose, 1)} mg/dL — $typeLabel"
                } else {
                    "${MeasurementValidationEngine.formatIndonesianDecimal(glucose, 1)} mg/dL"
                }
            } else {
                "Tidak dilakukan"
            }

            val summaryParts = buildList {
                if (weight != null) add("BB ${MeasurementValidationEngine.formatIndonesianDecimal(weight)} kg")
                if (height != null) {
                    val prefix = if (heightMethod == DatabaseConstants.MeasurementHeightMethod.PANJANG_BADAN) "PB" else "TB"
                    add("$prefix ${MeasurementValidationEngine.formatIndonesianDecimal(height)} cm")
                }
                if (headCirc != null) add("LK ${MeasurementValidationEngine.formatIndonesianDecimal(headCirc)} cm")
                if (lila != null) add("LiLA ${MeasurementValidationEngine.formatIndonesianDecimal(lila)} cm")
                if (formGroup == MeasurementFormGroup.LANSIA) {
                    add("TD: $bpText")
                    add("Gula: $glucoseText")
                }
            }

            val measuredAt = anchor.measuredAt.takeIf { it > 0L } ?: anchor.recordedAt
            val recordedAt = anchor.recordedAt
            val recorderId = anchor.recordedByUserId
            val correctorId = anchor.correctedByUserId
            val devId = anchor.deviceId

            MeasurementRecordSummary(
                measurementGroupId = groupId,
                visitId = anchor.visitId,
                sessionId = resolvedSessionId,
                sessionCode = session?.sessionCode ?: "-",
                sessionTitle = session?.title ?: "Sesi Posyandu",
                sessionDate = session?.sessionDate ?: MeasurementValidationEngine.formatDateIso(measuredAt),
                participantId = anchor.participantId,
                participantCode = participant?.participantCode ?: visit?.participantCode ?: "-",
                participantName = participant?.fullName ?: "Peserta Posyandu",
                categoryAtMeasurement = category,
                categoryLabel = categoryDisplayLabel(category),
                formGroup = formGroup,
                measuredAt = measuredAt,
                recordedAt = recordedAt,
                recordedByUserId = recorderId,
                recordedByName = recorderId?.let { userMap[it]?.fullName ?: it },
                deviceId = devId,
                deviceName = devId?.let { deviceMap[it]?.deviceName ?: it },
                notes = groupRows.firstNotNullOfOrNull { it.notes },
                recordStatus = anchor.recordStatus,
                recordStatusLabel = DatabaseConstants.MeasurementRecordStatus.displayLabel(anchor.recordStatus),
                version = groupRows.maxOfOrNull { it.version } ?: anchor.version,
                correctionReason = groupRows.firstNotNullOfOrNull { it.correctionReason },
                correctedAt = groupRows.firstNotNullOfOrNull { it.correctedAt },
                correctedByName = correctorId?.let { userMap[it]?.fullName ?: it },
                confirmExtremeAcknowledged = groupRows.any { it.confirmExtremeAcknowledged },
                weightKg = weight,
                lengthOrHeightCm = height,
                heightMethod = heightMethod,
                heightMethodLabel = heightMethod?.let { DatabaseConstants.MeasurementHeightMethod.displayLabel(it) },
                measurementPosition = position,
                measurementPositionLabel = position?.let { DatabaseConstants.MeasurementPosition.displayLabel(it) },
                headCircumferenceCm = headCirc,
                ageAtMeasurementMonths = ageMonths,
                lilaCm = lila,
                bpSystolicMmHg = sys,
                bpDiastolicMmHg = dia,
                bloodGlucoseMgDl = glucose,
                bloodGlucoseType = glucoseType,
                bloodGlucoseTypeLabel = glucoseType?.let { DatabaseConstants.BloodGlucoseType.displayLabel(it) },
                bpDisplayText = bpText,
                bloodGlucoseDisplayText = glucoseText,
                primarySummaryLine = summaryParts.joinToString(" • ").ifEmpty { "Pengukuran tercatat" },
                correctionHistory = db.syncSecurityDao()
                    .getAuditLogsForRecord("measurements", groupId)
                    .filter { it.action == DatabaseConstants.AuditAction.MEASUREMENT_CORRECTED }
                    .sortedByDescending { it.createdAt }
                    .map { log ->
                        MeasurementCorrectionEntry(
                            correctedAt = log.createdAt,
                            correctedByUserId = log.actorUserId,
                            correctedByName = log.actorUserId?.let { userMap[it]?.fullName ?: it } ?: "-",
                            summary = log.summary,
                            previousVersion = log.previousVersion,
                            newVersion = log.newVersion,
                        )
                    },
            )
        }.sortedByDescending { it.measuredAt }
    }

    private fun buildCompactAuditText(parsed: ValidatedMeasurementValues): String {
        val parts = mutableListOf<String>()
        parts += "BB=${MeasurementValidationEngine.formatIndonesianDecimal(parsed.weightKg)}kg"
        parsed.lengthOrHeightCm?.let {
            parts += "TB/PB=${MeasurementValidationEngine.formatIndonesianDecimal(it)}cm"
        }
        parsed.headCircumferenceCm?.let {
            parts += "LK=${MeasurementValidationEngine.formatIndonesianDecimal(it)}cm"
        }
        parsed.lilaCm?.let {
            parts += "LiLA=${MeasurementValidationEngine.formatIndonesianDecimal(it)}cm"
        }
        if (parsed.formGroup == MeasurementFormGroup.LANSIA) {
            parts += if (parsed.bpSystolicMmHg != null && parsed.bpDiastolicMmHg != null) {
                "TD=${MeasurementValidationEngine.formatIndonesianDecimal(parsed.bpSystolicMmHg, 0)}/${MeasurementValidationEngine.formatIndonesianDecimal(parsed.bpDiastolicMmHg, 0)}mmHg"
            } else {
                "TD=TidakDilakukan"
            }
            parts += if (parsed.bloodGlucoseMgDl != null && parsed.bloodGlucoseType != null) {
                "GD=${MeasurementValidationEngine.formatIndonesianDecimal(parsed.bloodGlucoseMgDl, 1)}mg/dL(${parsed.bloodGlucoseType})"
            } else {
                "GD=TidakDilakukan"
            }
        }
        return parts.joinToString(", ")
    }

    private fun computeDelta(current: Double?, previous: Double?): Double? {
        if (current == null || previous == null) return null
        return kotlin.math.round((current - previous) * 100.0) / 100.0
    }

    companion object {
        fun categoryDisplayLabel(rawCategory: String?): String {
            val clean = rawCategory?.trim()?.uppercase(Locale.ROOT).orEmpty()
            return ParticipantCategory.entries.firstOrNull { it.name == clean }?.title
                ?: DatabaseConstants.SessionCategoryScope.displayLabel(clean)
        }
    }
}
