package com.example.core.examination

import androidx.room.withTransaction
import com.example.core.auth.AuthorizationException
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.measurement.MeasurementManager
import com.example.core.measurement.MeasurementRecordSummary
import com.example.core.measurement.MeasurementValidationEngine
import com.example.core.model.ParticipantCategory
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitLeaseSummary
import com.example.core.visit.VisitQueueManager
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.EntityNotFoundException
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.ExaminationEntity
import com.example.data.local.host.entity.VisitEventEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Pengelola domain Pemeriksaan Kesehatan Peserta Posyandu (Tahap 7B-3).
 *
 * Seluruh penyimpanan, koreksi, verifikasi klinis, penyelesaian tahap, dan rujukan berjalan di Host:
 * - Memvalidasi sesi perangkat + sesi pengguna + izin granular (`examinations.*`) default-deny.
 * - Memastikan perubahan/pengisian pemeriksaan hanya pada kunjungan aktif di tahap `EXAMINATION`
 *   dengan klaim/lease aktif milik kader/petugas & perangkat terkait (kecuali koreksi berizin `examinations.edit`).
 * - Mengaitkan catatan pengukuran Tahap 7B-2 (`measurements`) secara READ-ONLY tanpa menimpa/duplikasi.
 * - Tidak pernah menghitung atau membuat diagnosis otomatis atau saran dosis obat.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ExaminationManager(
    private val databaseController: HostDatabaseController,
    private val userAuthManager: UserAuthAccountManager,
    private val visitQueueManager: VisitQueueManager,
    private val measurementManager: MeasurementManager,
    val dangerSignRegistry: DangerSignRegistry = DangerSignRegistry(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    fun observeVisitExaminations(visitId: String): Flow<List<ExaminationRecordSummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.examinationDao().observeExaminationsForVisit(visitId).map { rows ->
                rows.map { toRecordSummary(db, it) }
            }
        }
    }

    fun observeParticipantExaminations(participantId: String): Flow<List<ExaminationRecordSummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.examinationDao().observeExaminationsForParticipant(participantId).map { rows ->
                rows.map { toRecordSummary(db, it) }
            }
        }
    }

    suspend fun getDangerSignCatalog(
        actorSessionToken: String,
        formGroup: ExaminationFormGroup? = null,
        actorDeviceId: String? = null,
    ): Pair<List<DangerSignCatalogEntry>, String> {
        userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.EXAMINATIONS_VIEW,
                PosMawarPermission.EXAMINATIONS_CREATE,
                PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING,
                PosMawarPermission.ROLES_MANAGE,
            ),
            expectedDeviceId = actorDeviceId,
        )
        return dangerSignRegistry.getAllVerifiedEntries(formGroup) to dangerSignRegistry.getStatusNotice()
    }

    suspend fun configureDangerSignGuidelines(
        actorSessionToken: String,
        entries: List<DangerSignCatalogEntry>,
        actorDeviceId: String? = null,
    ): List<DangerSignCatalogEntry> {
        val actor = userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.ROLES_MANAGE,
                PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val configured = dangerSignRegistry.configureVerifiedEntries(entries)
        val now = clock()
        databaseController.hostDatabase.syncSecurityDao().insertAuditLog(
            AuditLogEntity(
                auditId = IdGenerator.newPermanentId("aud"),
                tableName = "danger_sign_registry",
                recordId = "verified_catalog",
                action = DatabaseConstants.AuditAction.DANGER_SIGN_CONFIG_UPDATED,
                actorUserId = actor.user.userId,
                actorDeviceId = resolvedDeviceId,
                summary = "Pedoman tanda bahaya resmi diperbarui (${configured.size} entri) oleh '${actor.user.fullName}'.",
                createdAt = now,
            ),
        )
        return configured
    }

    suspend fun getFormContext(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String? = null,
    ): ExaminationFormContext {
        val actor = userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.EXAMINATIONS_VIEW,
                PosMawarPermission.EXAMINATIONS_CREATE,
                PosMawarPermission.EXAMINATIONS_EDIT,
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
        val formGroup = ExaminationFormGroup.fromParticipantCategory(category)
        val ageCalc = MeasurementValidationEngine.calculateAgeAtDate(participant.birthDate, now)

        val pregnancyRef = if (formGroup == ExaminationFormGroup.IBU_HAMIL) {
            val activePreg = db.categoryDao().getPregnanciesForParticipant(participant.participantId)
                .firstOrNull { !it.isDeleted && it.pregnancyStatus.uppercase(Locale.ROOT) == "AKTIF" }
                ?: db.categoryDao().getPregnanciesForParticipant(participant.participantId).firstOrNull { !it.isDeleted }
            MeasurementValidationEngine.calculatePregnancyReference(activePreg, now)
        } else {
            null
        }

        val childRef = if (formGroup == ExaminationFormGroup.BAYI_BALITA) {
            db.categoryDao().getActiveChildProfile(participant.participantId)?.let { child ->
                val motherName = child.motherParticipantId?.let { mid ->
                    db.identityDao().getParticipantByIdIncludingDeleted(mid)?.fullName
                }
                ChildExamReference(
                    birthOrder = child.birthOrder,
                    birthWeightKg = child.birthWeightGrams?.let { it / 1000.0 },
                    birthLengthCm = child.birthLengthCm,
                    deliveryType = child.ageGroup,
                    motherName = motherName,
                )
            }
        } else {
            null
        }

        val motherRef = if (formGroup == ExaminationFormGroup.IBU_NIFAS_MENYUSUI || formGroup == ExaminationFormGroup.IBU_HAMIL) {
            db.categoryDao().getActiveMotherProfile(participant.participantId)?.let { mother ->
                MotherExamReference(
                    lastDeliveryDate = mother.deliveryDate,
                    breastfeedingStatus = mother.breastfeedingStatus,
                    notes = mother.notes,
                )
            }
        } else {
            null
        }

        val elderlyRef = if (formGroup == ExaminationFormGroup.LANSIA) {
            db.categoryDao().getActiveElderlyProfile(participant.participantId)?.let { elderly ->
                ElderlyExamReference(
                    mobilityStatus = elderly.independenceStatus,
                    livingArrangement = elderly.caregiverContactName,
                    medicalNotes = elderly.chronicRiskSummary,
                )
            }
        } else {
            null
        }

        // Ambil ringkasan pengukuran Tahap 7B-2 secara READ-ONLY
        val measurementRef = loadReadOnlyMeasurementForVisit(
            actorSessionToken = actorSessionToken,
            visitId = visit.visitId,
            actorDeviceId = resolvedDeviceId,
        )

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
            leaseSummary.stationType == DatabaseConstants.VisitStage.EXAMINATION &&
            leaseSummary.userId == actor.user.userId &&
            leaseSummary.deviceId == resolvedDeviceId

        val existingEntity = db.examinationDao().getLatestExaminationForVisit(visit.visitId)
        val existingSummary = existingEntity?.let { toRecordSummary(db, it, measurementRef) }

        return ExaminationFormContext(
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
            categoryLabel = MeasurementManager.categoryDisplayLabel(category),
            formGroup = formGroup,
            ageDisplayText = ageCalc?.displayText,
            pregnancyReference = pregnancyRef,
            childReference = childRef,
            motherReference = motherRef,
            elderlyReference = elderlyRef,
            measurementReference = measurementRef,
            currentStage = visit.currentStage,
            visitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus),
            actorUserId = actor.user.userId,
            actorName = actor.user.fullName,
            actorRoleCode = actor.permissions.roleCode,
            activeLease = leaseSummary,
            isLeaseOwnedByActor = isOwner,
            canView = actor.permissions.hasPermission(PosMawarPermission.EXAMINATIONS_VIEW),
            canCreate = actor.permissions.hasPermission(PosMawarPermission.EXAMINATIONS_CREATE),
            canEdit = actor.permissions.hasPermission(PosMawarPermission.EXAMINATIONS_EDIT),
            canRecordObservation = actor.permissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_OBSERVATION),
            canRecordClinicalFinding = actor.permissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING),
            canRecordProfessionalAssessment = actor.permissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_PROFESSIONAL_ASSESSMENT),
            canRecordFollowUp = actor.permissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_FOLLOW_UP),
            verifiedDangerSignCatalog = dangerSignRegistry.getAllVerifiedEntries(formGroup),
            dangerSignRegistryNotice = dangerSignRegistry.getStatusNotice(),
            existingRecord = existingSummary,
            hostCurrentTimeMs = now,
        )
    }

    suspend fun getExaminationsForVisit(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String? = null,
    ): List<ExaminationRecordSummary> {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.EXAMINATIONS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        db.activityDao().getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
        val rows = db.examinationDao().getExaminationsForVisit(visitId)
        val measurementRef = loadReadOnlyMeasurementForVisit(actorSessionToken, visitId, actorDeviceId)
        return rows.map { toRecordSummary(db, it, measurementRef) }
    }

    suspend fun getExaminationDetail(
        actorSessionToken: String,
        examinationIdOrVisitId: String,
        actorDeviceId: String? = null,
    ): ExaminationRecordSummary {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.EXAMINATIONS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val entity = resolveEntityByIdOrVisit(db, examinationIdOrVisitId)
        val measurementRef = loadReadOnlyMeasurementForVisit(actorSessionToken, entity.visitId, actorDeviceId)
        return toRecordSummary(db, entity, measurementRef)
    }

    suspend fun getParticipantExaminationHistory(
        actorSessionToken: String,
        participantId: String,
        fromDateIso: String? = null,
        toDateIso: String? = null,
        actorDeviceId: String? = null,
    ): ParticipantExaminationHistoryBundle {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.EXAMINATIONS_VIEW_HISTORY,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val participant = db.identityDao().getParticipantByIdIncludingDeleted(participantId)
            ?: throw EntityNotFoundException("Peserta tidak ditemukan.")
        val rows = db.examinationDao().getExaminationsForParticipant(participantId)
        var summaries = rows.map { entity ->
            val measurementRef = loadReadOnlyMeasurementForVisit(actorSessionToken, entity.visitId, actorDeviceId)
            toRecordSummary(db, entity, measurementRef)
        }.sortedByDescending { it.examinedAt }

        val cleanFrom = fromDateIso?.trim()?.takeIf { it.isNotEmpty() }
        val cleanTo = toDateIso?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanFrom != null || cleanTo != null) {
            summaries = summaries.filter { rec ->
                val dateStr = MeasurementValidationEngine.formatDateIso(rec.examinedAt)
                (cleanFrom == null || dateStr >= cleanFrom) &&
                    (cleanTo == null || dateStr <= cleanTo)
            }
        }

        return ParticipantExaminationHistoryBundle(
            participantId = participant.participantId,
            participantCode = participant.participantCode,
            participantName = participant.fullName,
            currentCategory = participant.primaryCategory,
            currentCategoryLabel = MeasurementManager.categoryDisplayLabel(participant.primaryCategory),
            gender = participant.gender,
            birthDate = participant.birthDate,
            records = summaries,
        )
    }

    /**
     * Menyimpan atau memperbarui catatan pemeriksaan kunjungan saat berada pada tahap `EXAMINATION`.
     * Tidak secara otomatis menyelesaikan tahap `EXAMINATION` maupun tahap `SERVICE`;
     * penyelesaian tahap dilakukan secara eksplisit via [completeExaminationStage] atau [referExamination].
     */
    suspend fun saveVisitExamination(
        actorSessionToken: String,
        visitId: String,
        payload: ExaminationInputPayload,
        expectedParticipantId: String? = null,
        expectedSessionId: String? = null,
        actorDeviceId: String? = null,
    ): ExaminationRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.EXAMINATIONS_CREATE,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var savedExamId: String

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)

            val visit = db.activityDao().getActiveVisitById(visitId)
                ?: throw EntityNotFoundException("Kunjungan tidak ditemukan. Pemeriksaan wajib terhubung ke kunjungan aktif.")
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
                    message = "Pemeriksaan hanya dapat disimpan pada sesi berstatus Terbuka (OPEN).",
                )
            }

            val examStation = db.activityDao().getStationForVisitAndCode(
                visit.visitId,
                DatabaseConstants.VisitStage.EXAMINATION,
            )
            if (examStation == null ||
                visit.currentStage != DatabaseConstants.VisitStage.EXAMINATION ||
                examStation.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED ||
                examStation.queueStatus == DatabaseConstants.StationQueueStatus.CANCELLED
            ) {
                throw VisitConflictException(
                    code = "INVALID_STAGE_FOR_EXAMINATION",
                    message = "Pemeriksaan hanya dapat diisi saat kunjungan berada di tahap Pemeriksaan (tahap saat ini: ${DatabaseConstants.VisitStage.displayLabel(visit.currentStage)}).",
                )
            }

            val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
            if (activeLease == null || activeLease.stationType != DatabaseConstants.VisitStage.EXAMINATION) {
                throw VisitConflictException(
                    code = "LEASE_REQUIRED",
                    message = "Klaim kunjungan pada meja Pemeriksaan terlebih dahulu sebelum mencatat hasil pemeriksaan.",
                )
            }
            if (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId) {
                val holder = db.managementDao().getActiveUserById(activeLease.userId)?.fullName ?: activeLease.userId
                throw VisitConflictException(
                    code = "VISIT_LOCKED_BY_OTHER",
                    message = "Kunjungan sedang diklaim oleh $holder. Hanya pemegang klaim aktif yang dapat menyimpan pemeriksaan.",
                    blockingId = activeLease.leaseId,
                )
            }

            db.identityDao().getActiveParticipantById(visit.participantId)
                ?: throw EntityNotFoundException("Peserta pada kunjungan tidak ditemukan atau sudah diarsipkan.")

            val existing = db.examinationDao().getLatestExaminationForVisit(visit.visitId)
            val existingCategorySpecific = existing?.categorySpecificJson?.let { raw ->
                runCatching { ExaminationJsonCodec.fromCategorySpecificJson(JSONObject(raw)) }.getOrNull()
            }
            val existingDangerSigns = existing?.dangerSignsJson?.let { raw ->
                runCatching { ExaminationJsonCodec.fromRecordedDangerSignsJsonArray(JSONArray(raw)) }.getOrNull()
            }.orEmpty()

            val validated = try {
                ExaminationValidationEngine.checkAndValidate(
                    categoryCode = visit.categoryAtVisit,
                    payload = payload,
                    actorPermissions = actor.permissions,
                    actorUserId = actor.user.userId,
                    actorName = actor.user.fullName,
                    existingEntity = existing,
                    existingCategorySpecific = existingCategorySpecific,
                    existingDangerSigns = existingDangerSigns,
                    dangerSignRegistry = dangerSignRegistry,
                    nowMs = now,
                )
            } catch (ex: AuthorizationException) {
                userAuthManager.logUnauthorizedAccessAttempt(
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    actionTarget = "examinations.clinical_authority",
                    reason = ex.message,
                )
                throw ex
            }

            // Cari groupId pengukuran 7B-2 sebagai referensi read-only
            val measGroupRef = db.examinationDao().getMeasurementsForVisit(visit.visitId)
                .firstNotNullOfOrNull { it.measurementGroupId }

            val firstDanger = validated.recordedDangerSigns.firstOrNull()
            val dangerJson = if (validated.recordedDangerSigns.isEmpty()) {
                null
            } else {
                ExaminationJsonCodec.toRecordedDangerSignsJsonArray(validated.recordedDangerSigns).toString()
            }
            val catJson = ExaminationJsonCodec.toCategorySpecificJson(validated.categorySpecific).toString()

            if (existing == null) {
                savedExamId = IdGenerator.newPermanentId("exm")
                val hasAssessmentOrFinding = validated.hasClinicalFindingChange ||
                    validated.hasProfessionalAssessmentChange ||
                    validated.hasClinicianDangerSignVerification
                val newEntity = ExaminationEntity(
                    examinationId = savedExamId,
                    visitId = visit.visitId,
                    participantId = visit.participantId,
                    examCategory = validated.formGroup.name,
                    summaryNote = validated.summaryNote,
                    clinicalNote = validated.clinicalFinding ?: validated.professionalAssessment,
                    examinedAt = now,
                    examinedByUserId = actor.user.userId,
                    isDeleted = false,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = actor.user.userId,
                    updatedByUserId = actor.user.userId,
                    version = 1L,
                    sessionId = visit.sessionId,
                    categoryAtExamination = visit.categoryAtVisit,
                    deviceId = resolvedDeviceId,
                    recordedAt = now,
                    recordedByUserId = actor.user.userId,
                    workflowStatus = validated.workflowStatus,
                    recordStatus = DatabaseConstants.ExaminationRecordStatus.ACTIVE,
                    complaintStatus = validated.complaintStatus,
                    complaintText = validated.complaintText,
                    generalCondition = validated.generalCondition,
                    visibleObservationNote = validated.visibleObservationNote,
                    kaderAdminNote = validated.kaderAdminNote,
                    categorySpecificJson = catJson,
                    clinicalFinding = validated.clinicalFinding,
                    professionalAssessment = validated.professionalAssessment,
                    assessedAt = if (hasAssessmentOrFinding) now else null,
                    assessedByUserId = if (hasAssessmentOrFinding) actor.user.userId else null,
                    followUpStatus = validated.followUpStatus,
                    followUpPlan = validated.followUpPlan,
                    needsAttentionFlag = validated.needsAttentionFlag,
                    dangerSignsJson = dangerJson,
                    guidelineSourceName = firstDanger?.sourceName,
                    guidelineVersion = firstDanger?.guidelineVersion,
                    guidelineEffectiveDate = firstDanger?.effectiveDate,
                    referralStatus = validated.referralStatus,
                    referralReason = validated.referralReason,
                    referralDestination = validated.referralDestination,
                    referredByUserId = if (validated.referralStatus == DatabaseConstants.ReferralStatus.REFERRED) actor.user.userId else null,
                    referredAt = if (validated.referralStatus == DatabaseConstants.ReferralStatus.REFERRED) now else null,
                    measurementGroupIdRef = measGroupRef,
                )
                db.examinationDao().insertExamination(newEntity)

                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = visit.visitId,
                        eventType = DatabaseConstants.VisitEventType.EXAMINATION_RECORDED,
                        eventDetail = "Catatan pemeriksaan (${validated.formGroup.displayLabel}) disimpan oleh ${actor.user.fullName} — status: ${DatabaseConstants.ExaminationWorkflowStatus.displayLabel(validated.workflowStatus)}.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = visit.sessionId,
                        previousStatus = examStation.queueStatus,
                        newStatus = examStation.queueStatus,
                        stationType = DatabaseConstants.VisitStage.EXAMINATION,
                    ),
                )
                db.syncSecurityDao().insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "examinations",
                        recordId = savedExamId,
                        action = DatabaseConstants.AuditAction.EXAMINATION_CREATED,
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        summary = "Pemeriksaan kunjungan #${visit.queueNumber} (${validated.workflowStatus}) dicatat oleh '${actor.user.fullName}'.",
                        previousVersion = null,
                        newVersion = 1L,
                        createdAt = now,
                    ),
                )
            } else {
                savedExamId = existing.examinationId
                val nextVersion = existing.version + 1L
                val hasAssessmentOrFinding = validated.hasClinicalFindingChange ||
                    validated.hasProfessionalAssessmentChange ||
                    validated.hasClinicianDangerSignVerification
                val resolvedComplaintStatus = if (
                    validated.complaintStatus == DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED &&
                    !existing.complaintStatus.isNullOrBlank() &&
                    existing.complaintStatus != DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED
                ) {
                    existing.complaintStatus
                } else {
                    validated.complaintStatus
                }
                val hasNewCatDetail = validated.categorySpecific.bayiBalita != null ||
                    validated.categorySpecific.ibuHamil != null ||
                    validated.categorySpecific.ibuNifas != null ||
                    validated.categorySpecific.lansia != null
                val updated = existing.copy(
                    sessionId = visit.sessionId,
                    categoryAtExamination = existing.categoryAtExamination ?: visit.categoryAtVisit,
                    summaryNote = validated.summaryNote ?: existing.summaryNote,
                    clinicalNote = validated.clinicalFinding ?: validated.professionalAssessment ?: existing.clinicalNote,
                    examinedAt = now,
                    examinedByUserId = actor.user.userId,
                    complaintStatus = resolvedComplaintStatus,
                    complaintText = validated.complaintText ?: existing.complaintText,
                    generalCondition = validated.generalCondition ?: existing.generalCondition,
                    visibleObservationNote = validated.visibleObservationNote ?: existing.visibleObservationNote,
                    kaderAdminNote = validated.kaderAdminNote ?: existing.kaderAdminNote,
                    categorySpecificJson = if (hasNewCatDetail) catJson else existing.categorySpecificJson,
                    clinicalFinding = if (validated.hasClinicalFindingChange) validated.clinicalFinding else existing.clinicalFinding,
                    professionalAssessment = if (validated.hasProfessionalAssessmentChange) validated.professionalAssessment else existing.professionalAssessment,
                    assessedAt = if (hasAssessmentOrFinding) now else existing.assessedAt,
                    assessedByUserId = if (hasAssessmentOrFinding) actor.user.userId else existing.assessedByUserId,
                    followUpStatus = if (validated.hasFollowUpChange) validated.followUpStatus else existing.followUpStatus,
                    followUpPlan = if (validated.hasFollowUpChange) validated.followUpPlan else existing.followUpPlan,
                    needsAttentionFlag = validated.needsAttentionFlag || existing.needsAttentionFlag,
                    workflowStatus = validated.workflowStatus,
                    dangerSignsJson = dangerJson ?: existing.dangerSignsJson,
                    guidelineSourceName = firstDanger?.sourceName ?: existing.guidelineSourceName,
                    guidelineVersion = firstDanger?.guidelineVersion ?: existing.guidelineVersion,
                    guidelineEffectiveDate = firstDanger?.effectiveDate ?: existing.guidelineEffectiveDate,
                    referralStatus = validated.referralStatus,
                    referralReason = validated.referralReason ?: existing.referralReason,
                    referralDestination = validated.referralDestination ?: existing.referralDestination,
                    referredByUserId = if (validated.referralStatus == DatabaseConstants.ReferralStatus.REFERRED) {
                        existing.referredByUserId ?: actor.user.userId
                    } else {
                        existing.referredByUserId
                    },
                    referredAt = if (validated.referralStatus == DatabaseConstants.ReferralStatus.REFERRED) {
                        existing.referredAt ?: now
                    } else {
                        existing.referredAt
                    },
                    measurementGroupIdRef = existing.measurementGroupIdRef ?: measGroupRef,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                )
                db.examinationDao().updateExamination(updated)

                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = visit.visitId,
                        eventType = DatabaseConstants.VisitEventType.EXAMINATION_RECORDED,
                        eventDetail = "Catatan pemeriksaan kunjungan diperbarui oleh ${actor.user.fullName} — status: ${DatabaseConstants.ExaminationWorkflowStatus.displayLabel(validated.workflowStatus)}.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = visit.sessionId,
                        previousStatus = existing.workflowStatus,
                        newStatus = validated.workflowStatus,
                        stationType = DatabaseConstants.VisitStage.EXAMINATION,
                    ),
                )
                db.syncSecurityDao().insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "examinations",
                        recordId = savedExamId,
                        action = DatabaseConstants.AuditAction.UPDATE,
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        summary = "Pemeriksaan kunjungan #${visit.queueNumber} (${validated.workflowStatus}) dilengkapi oleh '${actor.user.fullName}'.",
                        previousVersion = existing.version,
                        newVersion = nextVersion,
                        createdAt = now,
                    ),
                )
            }
        }

        return getExaminationDetail(
            actorSessionToken = actorSessionToken,
            examinationIdOrVisitId = savedExamId,
            actorDeviceId = actorDeviceId,
        )
    }

    /**
     * Koreksi data pemeriksaan yang telah tersimpan. Wajib memiliki izin `examinations.edit`,
     * alasan koreksi minimal 3 karakter, serta mencatat jejak histori perubahan secara permanen.
     */
    suspend fun updateExamination(
        actorSessionToken: String,
        examinationId: String,
        payload: ExaminationInputPayload,
        correctionReason: String,
        actorDeviceId: String? = null,
    ): ExaminationRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.EXAMINATIONS_EDIT,
            expectedDeviceId = actorDeviceId,
        )
        val cleanReason = correctionReason.trim()
        require(cleanReason.length >= 3) {
            "Alasan koreksi hasil pemeriksaan wajib diisi minimal 3 karakter."
        }
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedId: String

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)

            val existing = resolveEntityByIdOrVisit(db, examinationId)
            resolvedId = existing.examinationId
            val visit = db.activityDao().getActiveVisitById(existing.visitId)
                ?: throw EntityNotFoundException("Kunjungan terkait pemeriksaan tidak ditemukan.")
            val session = db.activityDao().getActiveSessionById(visit.sessionId)
                ?: throw EntityNotFoundException("Sesi terkait pemeriksaan tidak ditemukan.")
            val canonicalVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            if (canonicalVisitStatus == DatabaseConstants.VisitStatus.CANCELLED) {
                throw VisitConflictException(
                    code = "VISIT_CANCELLED",
                    message = "Pemeriksaan pada kunjungan yang dibatalkan tidak dapat dikoreksi.",
                )
            }
            if (canonicalVisitStatus == DatabaseConstants.VisitStatus.COMPLETED) {
                throw VisitConflictException(
                    code = "VISIT_COMPLETED_LOCKED",
                    message = "Kunjungan sudah berstatus COMPLETED dan dikunci. Gunakan koreksi kunjungan selesai dengan izin khusus.",
                )
            }
            if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                throw VisitConflictException(
                    code = "SESSION_CLOSED_LOCKED",
                    message = "Sesi Posyandu sudah ditutup sehingga pemeriksaan terkunci.",
                )
            }

            val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
            if (activeLease != null &&
                activeLease.stationType == DatabaseConstants.VisitStage.EXAMINATION &&
                (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId)
            ) {
                val holder = db.managementDao().getActiveUserById(activeLease.userId)?.fullName ?: activeLease.userId
                throw VisitConflictException(
                    code = "VISIT_LOCKED_BY_OTHER",
                    message = "Kunjungan sedang diklaim oleh $holder pada tahap Pemeriksaan.",
                    blockingId = activeLease.leaseId,
                )
            }

            val existingCategorySpecific = existing.categorySpecificJson?.let { raw ->
                runCatching { ExaminationJsonCodec.fromCategorySpecificJson(JSONObject(raw)) }.getOrNull()
            }
            val existingDangerSigns = existing.dangerSignsJson?.let { raw ->
                runCatching { ExaminationJsonCodec.fromRecordedDangerSignsJsonArray(JSONArray(raw)) }.getOrNull()
            }.orEmpty()
            val historicalCategory = existing.categoryAtExamination ?: visit.categoryAtVisit

            val validated = try {
                ExaminationValidationEngine.checkAndValidate(
                    categoryCode = historicalCategory,
                    payload = payload,
                    actorPermissions = actor.permissions,
                    actorUserId = actor.user.userId,
                    actorName = actor.user.fullName,
                    existingEntity = existing,
                    existingCategorySpecific = existingCategorySpecific,
                    existingDangerSigns = existingDangerSigns,
                    dangerSignRegistry = dangerSignRegistry,
                    nowMs = now,
                )
            } catch (ex: AuthorizationException) {
                userAuthManager.logUnauthorizedAccessAttempt(
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    actionTarget = "examinations.edit.clinical_authority",
                    reason = ex.message,
                )
                throw ex
            }

            val prevHistory = existing.correctionHistoryJson?.let { raw ->
                runCatching { ExaminationJsonCodec.fromCorrectionHistoryJsonArray(JSONArray(raw)) }.getOrNull()
            }.orEmpty()
            val nextHistory = prevHistory + CorrectionHistoryEntry(
                correctedAt = now,
                correctedByUserId = actor.user.userId,
                correctedByName = actor.user.fullName,
                deviceId = resolvedDeviceId,
                reason = cleanReason,
                summary = "Status ${existing.workflowStatus} -> ${validated.workflowStatus}",
            )

            val firstDanger = validated.recordedDangerSigns.firstOrNull()
            val dangerJson = if (validated.recordedDangerSigns.isEmpty()) {
                null
            } else {
                ExaminationJsonCodec.toRecordedDangerSignsJsonArray(validated.recordedDangerSigns).toString()
            }
            val nextVersion = existing.version + 1L
            val hasAssessmentOrFinding = validated.hasClinicalFindingChange ||
                validated.hasProfessionalAssessmentChange ||
                validated.hasClinicianDangerSignVerification

            db.examinationDao().updateExamination(
                existing.copy(
                    sessionId = visit.sessionId,
                    categoryAtExamination = historicalCategory,
                    summaryNote = validated.summaryNote,
                    clinicalNote = validated.clinicalFinding ?: validated.professionalAssessment ?: existing.clinicalNote,
                    workflowStatus = validated.workflowStatus,
                    recordStatus = DatabaseConstants.ExaminationRecordStatus.CORRECTED,
                    complaintStatus = validated.complaintStatus,
                    complaintText = validated.complaintText,
                    generalCondition = validated.generalCondition,
                    visibleObservationNote = validated.visibleObservationNote,
                    kaderAdminNote = validated.kaderAdminNote,
                    categorySpecificJson = ExaminationJsonCodec.toCategorySpecificJson(validated.categorySpecific).toString(),
                    clinicalFinding = if (validated.hasClinicalFindingChange) validated.clinicalFinding else existing.clinicalFinding,
                    professionalAssessment = if (validated.hasProfessionalAssessmentChange) validated.professionalAssessment else existing.professionalAssessment,
                    assessedAt = if (hasAssessmentOrFinding) now else existing.assessedAt,
                    assessedByUserId = if (hasAssessmentOrFinding) actor.user.userId else existing.assessedByUserId,
                    followUpStatus = if (validated.hasFollowUpChange) validated.followUpStatus else existing.followUpStatus,
                    followUpPlan = if (validated.hasFollowUpChange) validated.followUpPlan else existing.followUpPlan,
                    needsAttentionFlag = validated.needsAttentionFlag,
                    dangerSignsJson = dangerJson,
                    guidelineSourceName = firstDanger?.sourceName ?: existing.guidelineSourceName,
                    guidelineVersion = firstDanger?.guidelineVersion ?: existing.guidelineVersion,
                    guidelineEffectiveDate = firstDanger?.effectiveDate ?: existing.guidelineEffectiveDate,
                    referralStatus = validated.referralStatus,
                    referralReason = validated.referralReason,
                    referralDestination = validated.referralDestination,
                    referredByUserId = if (validated.referralStatus == DatabaseConstants.ReferralStatus.REFERRED) {
                        existing.referredByUserId ?: actor.user.userId
                    } else {
                        existing.referredByUserId
                    },
                    referredAt = if (validated.referralStatus == DatabaseConstants.ReferralStatus.REFERRED) {
                        existing.referredAt ?: now
                    } else {
                        existing.referredAt
                    },
                    correctionReason = cleanReason,
                    correctedAt = now,
                    correctedByUserId = actor.user.userId,
                    correctionHistoryJson = ExaminationJsonCodec.toCorrectionHistoryJsonArray(nextHistory).toString(),
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = DatabaseConstants.VisitEventType.EXAMINATION_CORRECTED,
                    eventDetail = "Koreksi pemeriksaan oleh ${actor.user.fullName} ($cleanReason).",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = visit.sessionId,
                    previousStatus = existing.workflowStatus,
                    newStatus = validated.workflowStatus,
                    stationType = DatabaseConstants.VisitStage.EXAMINATION,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "examinations",
                    recordId = resolvedId,
                    action = DatabaseConstants.AuditAction.EXAMINATION_CORRECTED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Koreksi pemeriksaan '$resolvedId' alasan '$cleanReason' oleh '${actor.user.fullName}'.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        return getExaminationDetail(
            actorSessionToken = actorSessionToken,
            examinationIdOrVisitId = resolvedId,
            actorDeviceId = actorDeviceId,
        )
    }

    /**
     * Menyelesaikan tahap `EXAMINATION` secara eksplisit oleh pemegang lease aktif
     * dan memajukan kunjungan ke tahap `SERVICE` (tanpa otomatis menyelesaikan `SERVICE`).
     */
    suspend fun completeExaminationStage(
        actorSessionToken: String,
        examinationId: String,
        completionNotes: String? = null,
        actorDeviceId: String? = null,
    ): SaveExaminationOutcome {
        val actor = userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.EXAMINATIONS_CREATE,
                PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING,
                PosMawarPermission.EXAMINATIONS_RECORD_FOLLOW_UP,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedVisitId: String
        lateinit var resolvedExamId: String

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)

            val exam = resolveEntityByIdOrVisit(db, examinationId)
            resolvedExamId = exam.examinationId
            resolvedVisitId = exam.visitId

            val finalWorkflow = if (exam.workflowStatus == DatabaseConstants.ExaminationWorkflowStatus.NOT_EXAMINED) {
                if (exam.needsAttentionFlag) {
                    DatabaseConstants.ExaminationWorkflowStatus.NEEDS_ATTENTION
                } else {
                    DatabaseConstants.ExaminationWorkflowStatus.EXAMINED
                }
            } else {
                exam.workflowStatus
            }

            if (finalWorkflow != exam.workflowStatus) {
                db.examinationDao().updateExamination(
                    exam.copy(
                        workflowStatus = finalWorkflow,
                        updatedAt = now,
                        updatedByUserId = actor.user.userId,
                        version = exam.version + 1L,
                    ),
                )
            }

            visitQueueManager.completeStationStageLocked(
                db = db,
                actor = actor,
                resolvedDeviceId = resolvedDeviceId,
                visitId = exam.visitId,
                cleanStation = DatabaseConstants.VisitStage.EXAMINATION,
                cleanNotes = completionNotes?.trim()?.takeIf { it.isNotEmpty() } ?: exam.summaryNote,
                now = now,
            )

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = exam.visitId,
                    eventType = DatabaseConstants.VisitEventType.EXAMINATION_COMPLETED,
                    eventDetail = "Pemeriksaan diselesaikan (${DatabaseConstants.ExaminationWorkflowStatus.displayLabel(finalWorkflow)}) oleh ${actor.user.fullName}.",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = exam.sessionId,
                    previousStatus = exam.workflowStatus,
                    newStatus = finalWorkflow,
                    stationType = DatabaseConstants.VisitStage.EXAMINATION,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "examinations",
                    recordId = exam.examinationId,
                    action = DatabaseConstants.AuditAction.EXAMINATION_COMPLETED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Pemeriksaan '${exam.examinationId}' diselesaikan dengan status $finalWorkflow.",
                    previousVersion = exam.version,
                    newVersion = exam.version + 1L,
                    createdAt = now,
                ),
            )
        }

        val record = getExaminationDetail(actorSessionToken, resolvedExamId, actorDeviceId)
        val visitDetail = visitQueueManager.getVisitDetail(actorSessionToken, resolvedVisitId, actorDeviceId)
        return SaveExaminationOutcome(record = record, visitDetail = visitDetail)
    }

    /**
     * Menandai rujukan peserta oleh Tenaga Kesehatan berizin `examinations.record_follow_up`
     * dan menyelesaikan stasiun `EXAMINATION` (jika masih aktif di tahap pemeriksaan).
     */
    suspend fun referExamination(
        actorSessionToken: String,
        examinationId: String,
        referralReason: String,
        referralDestination: String,
        actorDeviceId: String? = null,
    ): SaveExaminationOutcome {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.EXAMINATIONS_RECORD_FOLLOW_UP,
            expectedDeviceId = actorDeviceId,
        )
        val cleanReason = referralReason.trim()
        val cleanDest = referralDestination.trim()
        require(cleanReason.length >= 3) { "Alasan rujukan wajib diisi minimal 3 karakter." }
        require(cleanDest.length >= 3) { "Tujuan rujukan wajib diisi minimal 3 karakter." }

        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedVisitId: String
        lateinit var resolvedExamId: String

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)

            val exam = resolveEntityByIdOrVisit(db, examinationId)
            resolvedExamId = exam.examinationId
            resolvedVisitId = exam.visitId

            val visit = db.activityDao().getActiveVisitById(exam.visitId)
                ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
            val canonicalVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            if (canonicalVisitStatus == DatabaseConstants.VisitStatus.COMPLETED ||
                canonicalVisitStatus == DatabaseConstants.VisitStatus.CANCELLED
            ) {
                throw VisitConflictException(
                    code = "VISIT_COMPLETED_LOCKED",
                    message = "Kunjungan sudah berstatus ${DatabaseConstants.VisitStatus.displayLabel(canonicalVisitStatus)} dan terkunci.",
                )
            }
            val session = db.activityDao().getActiveSessionById(visit.sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")
            if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                throw VisitConflictException(
                    code = "SESSION_NOT_OPEN",
                    message = "Rujukan hanya dapat dicatat pada sesi berstatus Terbuka (OPEN).",
                )
            }

            val examStation = db.activityDao().getStationForVisitAndCode(
                visit.visitId,
                DatabaseConstants.VisitStage.EXAMINATION,
            )
            val isStationOpen = examStation != null &&
                visit.currentStage == DatabaseConstants.VisitStage.EXAMINATION &&
                examStation.queueStatus != DatabaseConstants.StationQueueStatus.COMPLETED &&
                examStation.queueStatus != DatabaseConstants.StationQueueStatus.CANCELLED

            db.examinationDao().updateExamination(
                exam.copy(
                    workflowStatus = DatabaseConstants.ExaminationWorkflowStatus.REFERRED,
                    referralStatus = DatabaseConstants.ReferralStatus.REFERRED,
                    referralReason = cleanReason,
                    referralDestination = cleanDest,
                    referredByUserId = actor.user.userId,
                    referredAt = now,
                    needsAttentionFlag = true,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = exam.version + 1L,
                ),
            )

            if (isStationOpen) {
                visitQueueManager.completeStationStageLocked(
                    db = db,
                    actor = actor,
                    resolvedDeviceId = resolvedDeviceId,
                    visitId = exam.visitId,
                    cleanStation = DatabaseConstants.VisitStage.EXAMINATION,
                    cleanNotes = "Dirujuk ke $cleanDest: $cleanReason",
                    now = now,
                )
            }

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = exam.visitId,
                    eventType = DatabaseConstants.VisitEventType.EXAMINATION_REFERRED,
                    eventDetail = "Peserta dirujuk ke $cleanDest oleh ${actor.user.fullName} ($cleanReason).",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = exam.sessionId,
                    previousStatus = exam.workflowStatus,
                    newStatus = DatabaseConstants.ExaminationWorkflowStatus.REFERRED,
                    stationType = DatabaseConstants.VisitStage.EXAMINATION,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "examinations",
                    recordId = exam.examinationId,
                    action = DatabaseConstants.AuditAction.EXAMINATION_REFERRED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Rujukan ke '$cleanDest' untuk pemeriksaan '${exam.examinationId}' oleh '${actor.user.fullName}'.",
                    previousVersion = exam.version,
                    newVersion = exam.version + 1L,
                    createdAt = now,
                ),
            )
        }

        val record = getExaminationDetail(actorSessionToken, resolvedExamId, actorDeviceId)
        val visitDetail = visitQueueManager.getVisitDetail(actorSessionToken, resolvedVisitId, actorDeviceId)
        return SaveExaminationOutcome(record = record, visitDetail = visitDetail)
    }

    private suspend fun loadReadOnlyMeasurementForVisit(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String?,
    ): MeasurementRecordSummary? {
        return runCatching {
            measurementManager.getMeasurementsForVisit(
                actorSessionToken = actorSessionToken,
                visitId = visitId,
                actorDeviceId = actorDeviceId,
            ).firstOrNull()
        }.getOrNull()
    }

    private suspend fun resolveEntityByIdOrVisit(
        db: PosMawarHostDatabase,
        examinationIdOrVisitId: String,
    ): ExaminationEntity {
        val clean = examinationIdOrVisitId.trim()
        if (clean.isEmpty()) throw EntityNotFoundException("ID pemeriksaan tidak valid.")
        db.examinationDao().getExaminationById(clean)?.let { return it }
        db.examinationDao().getLatestExaminationForVisit(clean)?.let { return it }
        throw EntityNotFoundException("Catatan pemeriksaan kesehatan tidak ditemukan.")
    }

    internal suspend fun toRecordSummary(
        db: PosMawarHostDatabase,
        entity: ExaminationEntity,
        preloadedMeasurement: MeasurementRecordSummary? = null,
    ): ExaminationRecordSummary {
        val userMap = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val deviceMap = db.managementDao().getActiveDevices().associateBy { it.deviceId }
        val visit = db.activityDao().getActiveVisitById(entity.visitId)
        val resolvedSessionId = entity.sessionId ?: visit?.sessionId.orEmpty()
        val session = if (resolvedSessionId.isNotEmpty()) {
            db.activityDao().getActiveSessionById(resolvedSessionId)
        } else {
            null
        }
        val participant = db.identityDao().getParticipantByIdIncludingDeleted(entity.participantId)
        val category = entity.categoryAtExamination
            ?: visit?.categoryAtVisit
            ?: participant?.primaryCategory
            ?: ParticipantCategory.BALITA.name
        val formGroup = ExaminationFormGroup.fromParticipantCategory(category)

        val categorySpecific = entity.categorySpecificJson?.let { raw ->
            runCatching { ExaminationJsonCodec.fromCategorySpecificJson(JSONObject(raw)) }.getOrNull()
        } ?: CategorySpecificExamDetails()

        val dangerSigns = entity.dangerSignsJson?.let { raw ->
            runCatching { ExaminationJsonCodec.fromRecordedDangerSignsJsonArray(JSONArray(raw)) }.getOrNull()
        }.orEmpty()

        val correctionHistory = entity.correctionHistoryJson?.let { raw ->
            runCatching { ExaminationJsonCodec.fromCorrectionHistoryJsonArray(JSONArray(raw)) }.getOrNull()
        }.orEmpty()

        val recorderId = entity.recordedByUserId ?: entity.examinedByUserId
        val assessorId = entity.assessedByUserId
        val referrerId = entity.referredByUserId
        val correctorId = entity.correctedByUserId
        val devId = entity.deviceId

        val complaintStatus = entity.complaintStatus ?: DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED
        val workflowStatus = entity.workflowStatus
        val referralStatus = entity.referralStatus

        val summaryParts = buildList {
            add(DatabaseConstants.ExaminationWorkflowStatus.displayLabel(workflowStatus))
            add(DatabaseConstants.ComplaintStatus.displayLabel(complaintStatus))
            if (dangerSigns.isNotEmpty()) add("${dangerSigns.size} tanda bahaya")
            if (referralStatus == DatabaseConstants.ReferralStatus.REFERRED && !entity.referralDestination.isNullOrBlank()) {
                add("Rujuk: ${entity.referralDestination}")
            }
        }

        return ExaminationRecordSummary(
            examinationId = entity.examinationId,
            visitId = entity.visitId,
            sessionId = resolvedSessionId,
            sessionCode = session?.sessionCode ?: "-",
            sessionTitle = session?.title ?: "Sesi Posyandu",
            sessionDate = session?.sessionDate ?: MeasurementValidationEngine.formatDateIso(entity.examinedAt),
            participantId = entity.participantId,
            participantCode = participant?.participantCode ?: visit?.participantCode ?: "-",
            participantName = participant?.fullName ?: "Peserta Posyandu",
            categoryAtExamination = category,
            categoryLabel = MeasurementManager.categoryDisplayLabel(category),
            formGroup = formGroup,
            examinedAt = entity.examinedAt,
            recordedAt = entity.recordedAt.takeIf { it > 0L } ?: entity.examinedAt,
            recordedByUserId = recorderId,
            recordedByName = recorderId?.let { userMap[it]?.fullName ?: it },
            deviceId = devId,
            deviceName = devId?.let { deviceMap[it]?.deviceName ?: it },
            workflowStatus = workflowStatus,
            workflowStatusLabel = DatabaseConstants.ExaminationWorkflowStatus.displayLabel(workflowStatus),
            recordStatus = entity.recordStatus,
            recordStatusLabel = DatabaseConstants.ExaminationRecordStatus.displayLabel(entity.recordStatus),
            version = entity.version,
            complaintStatus = complaintStatus,
            complaintStatusLabel = DatabaseConstants.ComplaintStatus.displayLabel(complaintStatus),
            complaintText = entity.complaintText,
            generalCondition = entity.generalCondition,
            visibleObservationNote = entity.visibleObservationNote,
            kaderAdminNote = entity.kaderAdminNote,
            summaryNote = entity.summaryNote,
            categorySpecific = categorySpecific,
            clinicalFinding = entity.clinicalFinding,
            professionalAssessment = entity.professionalAssessment,
            assessedAt = entity.assessedAt,
            assessedByUserId = assessorId,
            assessedByName = assessorId?.let { userMap[it]?.fullName ?: it },
            followUpStatus = entity.followUpStatus,
            followUpPlan = entity.followUpPlan,
            needsAttentionFlag = entity.needsAttentionFlag,
            dangerSigns = dangerSigns,
            guidelineSourceName = entity.guidelineSourceName,
            guidelineVersion = entity.guidelineVersion,
            guidelineEffectiveDate = entity.guidelineEffectiveDate,
            referralStatus = referralStatus,
            referralStatusLabel = DatabaseConstants.ReferralStatus.displayLabel(referralStatus),
            referralReason = entity.referralReason,
            referralDestination = entity.referralDestination,
            referredByUserId = referrerId,
            referredByName = referrerId?.let { userMap[it]?.fullName ?: it },
            referredAt = entity.referredAt,
            measurementGroupIdRef = entity.measurementGroupIdRef,
            measurementReference = preloadedMeasurement,
            correctionReason = entity.correctionReason,
            correctedAt = entity.correctedAt,
            correctedByName = correctorId?.let { userMap[it]?.fullName ?: it },
            correctionHistory = correctionHistory,
            primarySummaryLine = summaryParts.joinToString(" • "),
        )
    }
}
