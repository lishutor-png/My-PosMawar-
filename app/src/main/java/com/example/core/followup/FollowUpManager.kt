package com.example.core.followup

import androidx.room.withTransaction
import com.example.core.auth.AuthorizationException
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.model.ParticipantCategory
import com.example.core.visit.VisitConflictException
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.EntityNotFoundException
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.FollowUpCategoryEntity
import com.example.data.local.host.entity.FollowUpEntity
import com.example.data.local.host.entity.FollowUpHistoryEntity
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.ReferralEntity
import com.example.data.local.host.entity.UserEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.data.local.host.entity.VisitEventEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.Locale

/**
 * Pengelola domain Modul Tindak Lanjut dan Rujukan Peserta Posyandu (Tahap 7B-5).
 *
 * Seluruh validasi tanggal, hak akses RBAC default-deny, pencegahan duplikasi,
 * riwayat perubahan (audit & history), pengesahan rujukan (`referrals.approve`),
 * dan penyimpanan utama dijalankan secara atomik pada database Host.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FollowUpManager(
    private val databaseController: HostDatabaseController,
    private val userAuthManager: UserAuthAccountManager,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    fun observeCategories(): Flow<List<FollowUpCategorySummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.followUpDao().observeAllCategories().map { rows ->
                rows.map(::toCategorySummary)
            }
        }
    }

    suspend fun getCategories(
        actorSessionToken: String,
        includeInactive: Boolean = false,
        actorDeviceId: String? = null,
    ): List<FollowUpCategorySummary> {
        userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.FOLLOWUPS_VIEW,
                PosMawarPermission.FOLLOWUPS_CREATE,
                PosMawarPermission.FOLLOWUPS_EDIT,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val rows = databaseController.hostDatabase.followUpDao().getAllCategories()
        return rows
            .filter { includeInactive || it.isActive }
            .map(::toCategorySummary)
    }

    suspend fun createCategory(
        actorSessionToken: String,
        payload: FollowUpCategoryUpsertPayload,
        actorDeviceId: String? = null,
    ): FollowUpCategorySummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_EDIT,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val validated = FollowUpValidationEngine.validateCategoryPayload(payload)
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var createdId: String

        db.withTransaction {
            val dup = db.followUpDao().getCategoryByCode(validated.categoryCode)
            if (dup != null) {
                throw VisitConflictException(
                    code = "DUPLICATE_FOLLOW_UP_CATEGORY_CODE",
                    message = "Kode kategori tindak lanjut '${validated.categoryCode}' sudah terdaftar.",
                    blockingId = dup.categoryId,
                )
            }
            createdId = IdGenerator.newPermanentId("fucat")
            db.followUpDao().insertCategory(
                FollowUpCategoryEntity(
                    categoryId = createdId,
                    categoryCode = validated.categoryCode,
                    categoryName = validated.categoryName,
                    description = validated.description,
                    defaultActivityType = validated.defaultActivityType,
                    sortOrder = validated.sortOrder,
                    isActive = validated.isActive,
                    isDeleted = false,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = actor.user.userId,
                    updatedByUserId = actor.user.userId,
                    version = 1L,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "follow_up_categories",
                    recordId = createdId,
                    action = DatabaseConstants.AuditAction.FOLLOW_UP_CATEGORY_CREATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Kategori tindak lanjut '${validated.categoryName}' (${validated.categoryCode}) dibuat oleh '${actor.user.fullName}'.",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
        }

        val entity = db.followUpDao().getCategoryById(createdId)
            ?: throw EntityNotFoundException("Kategori tindak lanjut tidak ditemukan setelah disimpan.")
        return toCategorySummary(entity)
    }

    suspend fun updateCategory(
        actorSessionToken: String,
        categoryId: String,
        payload: FollowUpCategoryUpsertPayload,
        actorDeviceId: String? = null,
    ): FollowUpCategorySummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_EDIT,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val validated = FollowUpValidationEngine.validateCategoryPayload(payload)
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            val existing = db.followUpDao().getCategoryById(categoryId.trim())
                ?: throw EntityNotFoundException("Kategori tindak lanjut tidak ditemukan.")
            val dup = db.followUpDao().getCategoryByCode(validated.categoryCode)
            if (dup != null && dup.categoryId != existing.categoryId) {
                throw VisitConflictException(
                    code = "DUPLICATE_FOLLOW_UP_CATEGORY_CODE",
                    message = "Kode kategori tindak lanjut '${validated.categoryCode}' sudah digunakan kategori lain.",
                    blockingId = dup.categoryId,
                )
            }
            val nextVersion = existing.version + 1L
            db.followUpDao().updateCategory(
                existing.copy(
                    categoryCode = validated.categoryCode,
                    categoryName = validated.categoryName,
                    description = validated.description,
                    defaultActivityType = validated.defaultActivityType,
                    sortOrder = validated.sortOrder,
                    isActive = validated.isActive,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "follow_up_categories",
                    recordId = existing.categoryId,
                    action = DatabaseConstants.AuditAction.FOLLOW_UP_CATEGORY_UPDATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Kategori tindak lanjut '${validated.categoryName}' diperbarui (aktif=${validated.isActive}) oleh '${actor.user.fullName}'.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        val updated = db.followUpDao().getCategoryById(categoryId.trim())
            ?: throw EntityNotFoundException("Kategori tindak lanjut tidak ditemukan.")
        return toCategorySummary(updated)
    }

    suspend fun loadFollowUpFormContext(
        actorSessionToken: String,
        participantId: String? = null,
        visitId: String? = null,
        editFollowUpId: String? = null,
        actorDeviceId: String? = null,
    ): FollowUpFormContext {
        userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.FOLLOWUPS_VIEW,
                PosMawarPermission.FOLLOWUPS_CREATE,
                PosMawarPermission.FOLLOWUPS_EDIT,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val now = clock()
        val refDate = FollowUpValidationEngine.formatDateIso(now)

        val existingEntity = editFollowUpId?.trim()?.takeIf { it.isNotEmpty() }?.let { fid ->
            db.followUpDao().getFollowUpById(fid)
                ?: throw EntityNotFoundException("Tindak lanjut yang akan diubah tidak ditemukan.")
        }

        val resolvedVisitId = visitId?.trim()?.takeIf { it.isNotEmpty() } ?: existingEntity?.visitId
        val visit = resolvedVisitId?.let { vid ->
            db.activityDao().getActiveVisitById(vid)
                ?: throw EntityNotFoundException("Kunjungan asal tidak ditemukan.")
        }
        val resolvedParticipantId = participantId?.trim()?.takeIf { it.isNotEmpty() }
            ?: existingEntity?.participantId
            ?: visit?.participantId
            ?: throw FollowUpValidationException(
                code = "MISSING_PARTICIPANT_ID",
                message = "Peserta target wajib dipilih untuk membuka formulir tindak lanjut.",
            )

        val participant = db.identityDao().getParticipantByIdIncludingDeleted(resolvedParticipantId)
            ?: throw EntityNotFoundException("Peserta tidak ditemukan.")
        if (visit != null && visit.participantId != participant.participantId) {
            throw FollowUpValidationException(
                code = "PARTICIPANT_VISIT_MISMATCH",
                message = "Kunjungan tidak cocok dengan peserta target.",
            )
        }

        val resolvedSessionId = existingEntity?.sessionId ?: visit?.sessionId
        val session = resolvedSessionId?.let { db.activityDao().getActiveSessionById(it) }

        val categories = db.followUpDao().getActiveCategories().map(::toCategorySummary)
        val assignableOfficers = loadAssignableOfficers(db)
        val sourcePreviews = loadReadOnlySourcePreviews(
            db = db,
            participantId = participant.participantId,
            visitId = visit?.visitId,
        )
        val existingSummary = existingEntity?.let { buildFollowUpSummary(db, it, refDate) }

        return FollowUpFormContext(
            participantId = participant.participantId,
            participantCode = participant.participantCode,
            participantName = participant.fullName,
            participantCategory = visit?.categoryAtVisit ?: participant.primaryCategory,
            participantCategoryLabel = FollowUpLabelHelper.participantCategoryLabel(
                visit?.categoryAtVisit ?: participant.primaryCategory,
            ),
            visitId = visit?.visitId,
            sessionId = session?.sessionId,
            sessionCode = session?.sessionCode,
            sessionTitle = session?.title,
            sessionDate = session?.sessionDate,
            categories = categories,
            assignableOfficers = assignableOfficers,
            sourcePreviews = sourcePreviews,
            existingFollowUp = existingSummary,
        )
    }

    suspend fun loadReferralFormContext(
        actorSessionToken: String,
        participantId: String? = null,
        followUpId: String? = null,
        visitId: String? = null,
        sourceExaminationId: String? = null,
        sourceServiceId: String? = null,
        actorDeviceId: String? = null,
    ): ReferralFormContext {
        userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.REFERRALS_VIEW,
                PosMawarPermission.REFERRALS_CREATE,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase

        val followUp = followUpId?.trim()?.takeIf { it.isNotEmpty() }?.let { fid ->
            db.followUpDao().getFollowUpById(fid)
                ?: throw EntityNotFoundException("Tindak lanjut sumber rujukan tidak ditemukan.")
        }
        val exam = sourceExaminationId?.trim()?.takeIf { it.isNotEmpty() }?.let { eid ->
            db.examinationDao().getExaminationById(eid)
                ?: throw EntityNotFoundException("Catatan pemeriksaan sumber tidak ditemukan.")
        }
        val service = sourceServiceId?.trim()?.takeIf { it.isNotEmpty() }?.let { sid ->
            db.serviceDao().getServiceById(sid)
                ?: throw EntityNotFoundException("Catatan layanan sumber tidak ditemukan.")
        }

        val resolvedVisitId = visitId?.trim()?.takeIf { it.isNotEmpty() }
            ?: followUp?.visitId
            ?: exam?.visitId
            ?: service?.visitId
        val visit = resolvedVisitId?.let { vid ->
            db.activityDao().getActiveVisitById(vid)
                ?: throw EntityNotFoundException("Kunjungan sumber tidak ditemukan.")
        }

        val resolvedParticipantId = participantId?.trim()?.takeIf { it.isNotEmpty() }
            ?: followUp?.participantId
            ?: exam?.participantId
            ?: service?.participantId
            ?: visit?.participantId
            ?: throw FollowUpValidationException(
                code = "MISSING_PARTICIPANT_ID",
                message = "Peserta wajib dipilih untuk formulir rujukan.",
            )

        val participant = db.identityDao().getParticipantByIdIncludingDeleted(resolvedParticipantId)
            ?: throw EntityNotFoundException("Peserta tidak ditemukan.")

        val resolvedSessionId = followUp?.sessionId ?: exam?.sessionId ?: service?.sessionId ?: visit?.sessionId
        val session = resolvedSessionId?.let { db.activityDao().getActiveSessionById(it) }

        val defaultBasis = buildList {
            if (exam != null) {
                val snippet = listOfNotNull(
                    exam.complaintText?.takeIf { it.isNotBlank() }?.let { "Keluhan: $it" },
                    exam.clinicalFinding?.takeIf { it.isNotBlank() }?.let { "Temuan: $it" },
                    exam.summaryNote?.takeIf { it.isNotBlank() }?.let { "Catatan: $it" },
                ).joinToString(" | ")
                if (snippet.isNotBlank()) add(snippet)
            }
            if (service != null) {
                val svcText = listOfNotNull(
                    service.serviceName ?: service.serviceType,
                    service.followUpReason?.takeIf { it.isNotBlank() }?.let { "Alasan: $it" },
                    service.notes?.takeIf { it.isNotBlank() },
                ).joinToString(" | ")
                if (svcText.isNotBlank()) add("Layanan: $svcText")
            }
            if (followUp != null) {
                add("Tindak lanjut: ${followUp.reason}")
            }
        }.joinToString("\n").takeIf { it.isNotBlank() }

        return ReferralFormContext(
            participantId = participant.participantId,
            participantCode = participant.participantCode,
            participantName = participant.fullName,
            participantCategory = visit?.categoryAtVisit ?: participant.primaryCategory,
            participantCategoryLabel = FollowUpLabelHelper.participantCategoryLabel(
                visit?.categoryAtVisit ?: participant.primaryCategory,
            ),
            visitId = visit?.visitId,
            sessionId = session?.sessionId,
            sessionCode = session?.sessionCode,
            sessionTitle = session?.title,
            sessionDate = session?.sessionDate,
            followUpId = followUp?.followUpId,
            sourceExaminationId = exam?.examinationId ?: followUp?.sourceExaminationId,
            sourceServiceId = service?.serviceId ?: followUp?.sourceServiceId,
            defaultBasisFindings = defaultBasis,
        )
    }

    suspend fun createFollowUp(
        actorSessionToken: String,
        payload: FollowUpCreatePayload,
        actorDeviceId: String? = null,
    ): FollowUpRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_CREATE,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val cleanAssigneeId = payload.assignedToUserId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanAssigneeId != null && !actor.permissions.hasPermission(PosMawarPermission.FOLLOWUPS_ASSIGN)) {
            userAuthManager.logUnauthorizedAccessAttempt(
                actorUserId = actor.user.userId,
                actorDeviceId = resolvedDeviceId,
                actionTarget = PosMawarPermission.FOLLOWUPS_ASSIGN.code,
                reason = "Petugas '${actor.user.fullName}' tidak memiliki izin menugaskan penanggung jawab tindak lanjut.",
            )
            throw AuthorizationException(
                code = "MISSING_PERMISSION",
                message = "Anda tidak memiliki izin '${PosMawarPermission.FOLLOWUPS_ASSIGN.code}' untuk menetapkan penanggung jawab.",
            )
        }

        val db = databaseController.hostDatabase
        val now = clock()
        val createdDate = FollowUpValidationEngine.formatDateIso(now)
        val cleanIdempotency = payload.idempotencyKey?.trim()?.takeIf { it.isNotEmpty() }
        lateinit var savedFollowUpId: String

        db.withTransaction {
            if (cleanIdempotency != null) {
                val existingByIdem = db.followUpDao().getFollowUpByIdempotencyKey(cleanIdempotency)
                if (existingByIdem != null) {
                    if (existingByIdem.participantId != payload.participantId.trim()) {
                        throw VisitConflictException(
                            code = "IDEMPOTENCY_CONFLICT",
                            message = "Kunci idempotency tindak lanjut sudah digunakan untuk peserta lain.",
                            blockingId = existingByIdem.followUpId,
                        )
                    }
                    savedFollowUpId = existingByIdem.followUpId
                    return@withTransaction
                }
            }

            val participant = db.identityDao().getActiveParticipantById(payload.participantId.trim())
                ?: throw EntityNotFoundException("Peserta aktif tidak ditemukan.")

            val cleanVisitId = payload.visitId?.trim()?.takeIf { it.isNotEmpty() }
            val visit = cleanVisitId?.let { vid ->
                db.activityDao().getActiveVisitById(vid)
                    ?: throw EntityNotFoundException("Kunjungan asal tidak ditemukan.")
            }
            if (visit != null && visit.participantId != participant.participantId) {
                throw FollowUpValidationException(
                    code = "PARTICIPANT_VISIT_MISMATCH",
                    message = "Kunjungan asal tidak cocok dengan peserta target.",
                )
            }

            val cleanSessionId = payload.sessionId?.trim()?.takeIf { it.isNotEmpty() } ?: visit?.sessionId
            val session = cleanSessionId?.let { sid ->
                db.activityDao().getActiveSessionById(sid)
                    ?: throw EntityNotFoundException("Sesi Posyandu asal tidak ditemukan.")
            }
            if (visit != null && session != null && visit.sessionId != session.sessionId) {
                throw FollowUpValidationException(
                    code = "SESSION_VISIT_MISMATCH",
                    message = "Sesi Posyandu tidak cocok dengan kunjungan asal.",
                )
            }

            val cleanMeasGroupId = payload.sourceMeasurementGroupId?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanMeasGroupId != null) {
                val rows = db.examinationDao().getMeasurementsByGroupId(cleanMeasGroupId)
                val first = rows.firstOrNull()
                    ?: throw EntityNotFoundException("Grup pengukuran sumber tidak ditemukan.")
                if (first.participantId != participant.participantId) {
                    throw FollowUpValidationException(
                        code = "SOURCE_PARTICIPANT_MISMATCH",
                        message = "Data pengukuran sumber bukan milik peserta target.",
                    )
                }
            }

            val cleanExamId = payload.sourceExaminationId?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanExamId != null) {
                val exam = db.examinationDao().getExaminationById(cleanExamId)
                    ?: throw EntityNotFoundException("Pemeriksaan sumber tidak ditemukan.")
                if (exam.participantId != participant.participantId) {
                    throw FollowUpValidationException(
                        code = "SOURCE_PARTICIPANT_MISMATCH",
                        message = "Data pemeriksaan sumber bukan milik peserta target.",
                    )
                }
            }

            val cleanServiceId = payload.sourceServiceId?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanServiceId != null) {
                val svc = db.serviceDao().getServiceById(cleanServiceId)
                    ?: throw EntityNotFoundException("Layanan sumber tidak ditemukan.")
                if (svc.participantId != participant.participantId) {
                    throw FollowUpValidationException(
                        code = "SOURCE_PARTICIPANT_MISMATCH",
                        message = "Data layanan sumber bukan milik peserta target.",
                    )
                }
            }

            val category = db.followUpDao().getCategoryByCode(payload.categoryCode.trim())
                ?: db.followUpDao().getCategoryById(payload.categoryCode.trim())
            val validated = FollowUpValidationEngine.validateCreateFollowUp(
                payload = payload,
                category = category,
                createdDate = createdDate,
            )

            val assigneeUser = cleanAssigneeId?.let { uid ->
                db.managementDao().getActiveUserById(uid)
                    ?: throw EntityNotFoundException("Kader/petugas penanggung jawab tidak ditemukan atau tidak aktif.")
            }

            val resolvedSourceRecordId = payload.sourceRecordId?.trim()?.takeIf { it.isNotEmpty() }
                ?: cleanExamId
                ?: cleanServiceId
                ?: cleanMeasGroupId

            val activeSourceKey = if (resolvedSourceRecordId != null) {
                "${participant.participantId}:${validated.sourceType}:$resolvedSourceRecordId:${validated.categoryCode}"
            } else {
                null
            }

            if (activeSourceKey != null) {
                val dupSource = db.followUpDao().getFollowUpByActiveSourceKey(activeSourceKey)
                if (dupSource != null) {
                    throw VisitConflictException(
                        code = "DUPLICATE_ACTIVE_FOLLOW_UP",
                        message = "Tindak lanjut aktif untuk sumber dan kategori '${category!!.categoryName}' sudah ada.",
                        blockingId = dupSource.followUpId,
                    )
                }
            } else {
                val existingForParticipant = db.followUpDao().getFollowUpsForParticipant(participant.participantId)
                val manualDup = existingForParticipant.firstOrNull { row ->
                    DatabaseConstants.FollowUpStatus.isActivePending(row.status) &&
                        row.categoryCode == validated.categoryCode &&
                        row.reason.trim().equals(validated.reason, ignoreCase = true)
                }
                if (manualDup != null) {
                    throw VisitConflictException(
                        code = "DUPLICATE_ACTIVE_FOLLOW_UP",
                        message = "Tindak lanjut aktif dengan kategori dan alasan yang sama sudah ada untuk peserta ini.",
                        blockingId = manualDup.followUpId,
                    )
                }
            }

            savedFollowUpId = IdGenerator.newPermanentId("fu")
            val resolvedCategory = category!!
            val participantCategory = visit?.categoryAtVisit ?: participant.primaryCategory

            db.followUpDao().insertFollowUp(
                FollowUpEntity(
                    followUpId = savedFollowUpId,
                    participantId = participant.participantId,
                    visitId = visit?.visitId,
                    sessionId = session?.sessionId,
                    sourceType = validated.sourceType,
                    sourceRecordId = resolvedSourceRecordId,
                    sourceMeasurementGroupId = cleanMeasGroupId,
                    sourceExaminationId = cleanExamId,
                    sourceServiceId = cleanServiceId,
                    participantCategory = participantCategory,
                    categoryId = resolvedCategory.categoryId,
                    categoryCode = resolvedCategory.categoryCode,
                    categoryName = resolvedCategory.categoryName,
                    activityType = validated.activityType,
                    reason = validated.reason,
                    description = validated.description,
                    priority = validated.priority,
                    createdDate = validated.createdDate,
                    plannedDate = validated.plannedDate,
                    assignedToUserId = assigneeUser?.userId,
                    assignedByUserId = if (assigneeUser != null) actor.user.userId else null,
                    assignedAt = if (assigneeUser != null) now else null,
                    status = validated.initialStatus,
                    notes = validated.notes,
                    activeSourceKey = activeSourceKey,
                    idempotencyKey = cleanIdempotency,
                    recordedDeviceId = resolvedDeviceId,
                    isDeleted = false,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = actor.user.userId,
                    updatedByUserId = actor.user.userId,
                    version = 1L,
                ),
            )

            db.followUpDao().insertHistoryEntry(
                FollowUpHistoryEntity(
                    historyId = IdGenerator.newPermanentId("fuh"),
                    followUpId = savedFollowUpId,
                    participantId = participant.participantId,
                    actionType = DatabaseConstants.FollowUpHistoryAction.CREATED,
                    fromStatus = null,
                    toStatus = validated.initialStatus,
                    summary = "Tindak lanjut '${resolvedCategory.categoryName}' (${DatabaseConstants.FollowUpPriority.displayLabel(validated.priority)}) dibuat oleh '${actor.user.fullName}'.",
                    detailNote = validated.reason,
                    actorUserId = actor.user.userId,
                    actorNameSnapshot = actor.user.fullName,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                ),
            )

            if (assigneeUser != null) {
                db.followUpDao().insertHistoryEntry(
                    FollowUpHistoryEntity(
                        historyId = IdGenerator.newPermanentId("fuh"),
                        followUpId = savedFollowUpId,
                        participantId = participant.participantId,
                        actionType = DatabaseConstants.FollowUpHistoryAction.ASSIGNED,
                        fromStatus = validated.initialStatus,
                        toStatus = validated.initialStatus,
                        summary = "Ditugaskan kepada '${assigneeUser.fullName}' oleh '${actor.user.fullName}'.",
                        detailNote = validated.plannedDate?.let { "Rencana tanggal: $it" },
                        actorUserId = actor.user.userId,
                        actorNameSnapshot = actor.user.fullName,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now + 1L,
                    ),
                )
            }

            if (visit != null) {
                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = visit.visitId,
                        eventType = DatabaseConstants.VisitEventType.FOLLOW_UP_CREATED,
                        eventDetail = "Tindak lanjut '${resolvedCategory.categoryName}' dibuat oleh ${actor.user.fullName}.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = visit.sessionId,
                        previousStatus = null,
                        newStatus = validated.initialStatus,
                        stationType = visit.currentStage,
                    ),
                )
            }

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "follow_ups",
                    recordId = savedFollowUpId,
                    action = DatabaseConstants.AuditAction.FOLLOW_UP_CREATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Tindak lanjut '${resolvedCategory.categoryName}' untuk peserta '${participant.fullName}' dibuat oleh '${actor.user.fullName}'.",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
        }

        return getFollowUpDetail(actorSessionToken, savedFollowUpId, actorDeviceId).record
    }

    suspend fun editFollowUp(
        actorSessionToken: String,
        followUpId: String,
        payload: FollowUpEditPayload,
        actorDeviceId: String? = null,
    ): FollowUpRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_EDIT,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedId: String

        db.withTransaction {
            val existing = db.followUpDao().getFollowUpById(followUpId.trim())
                ?: throw EntityNotFoundException("Tindak lanjut tidak ditemukan.")
            resolvedId = existing.followUpId

            val category = db.followUpDao().getCategoryByCode(payload.categoryCode.trim())
                ?: db.followUpDao().getCategoryById(payload.categoryCode.trim())
            val validated = FollowUpValidationEngine.validateEditFollowUp(
                existing = existing,
                payload = payload,
                category = category,
            )

            val resolvedCategory = category!!
            val nextStatus = if (existing.status == DatabaseConstants.FollowUpStatus.OPEN && validated.plannedDate != null) {
                DatabaseConstants.FollowUpStatus.SCHEDULED
            } else {
                existing.status
            }
            val nextActiveSourceKey = if (existing.sourceRecordId != null && !DatabaseConstants.FollowUpStatus.isTerminal(nextStatus)) {
                "${existing.participantId}:${existing.sourceType}:${existing.sourceRecordId}:${resolvedCategory.categoryCode}"
            } else {
                null
            }
            if (nextActiveSourceKey != null && nextActiveSourceKey != existing.activeSourceKey) {
                val dupSource = db.followUpDao().getFollowUpByActiveSourceKey(nextActiveSourceKey)
                if (dupSource != null && dupSource.followUpId != existing.followUpId) {
                    throw VisitConflictException(
                        code = "DUPLICATE_ACTIVE_FOLLOW_UP",
                        message = "Sudah ada tindak lanjut aktif lain untuk sumber dan kategori '${resolvedCategory.categoryName}'.",
                        blockingId = dupSource.followUpId,
                    )
                }
            }

            val nextVersion = existing.version + 1L
            db.followUpDao().updateFollowUp(
                existing.copy(
                    categoryId = resolvedCategory.categoryId,
                    categoryCode = resolvedCategory.categoryCode,
                    categoryName = resolvedCategory.categoryName,
                    activityType = validated.activityType,
                    reason = validated.reason,
                    description = validated.description,
                    priority = validated.priority,
                    plannedDate = validated.plannedDate,
                    status = nextStatus,
                    notes = validated.notes,
                    activeSourceKey = nextActiveSourceKey,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )

            db.followUpDao().insertHistoryEntry(
                FollowUpHistoryEntity(
                    historyId = IdGenerator.newPermanentId("fuh"),
                    followUpId = existing.followUpId,
                    participantId = existing.participantId,
                    actionType = DatabaseConstants.FollowUpHistoryAction.EDITED,
                    fromStatus = existing.status,
                    toStatus = nextStatus,
                    summary = "Rincian tindak lanjut diperbarui (${resolvedCategory.categoryName}) oleh '${actor.user.fullName}'.",
                    detailNote = validated.editNote ?: validated.reason,
                    actorUserId = actor.user.userId,
                    actorNameSnapshot = actor.user.fullName,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                ),
            )

            if (existing.priority != validated.priority) {
                db.followUpDao().insertHistoryEntry(
                    FollowUpHistoryEntity(
                        historyId = IdGenerator.newPermanentId("fuh"),
                        followUpId = existing.followUpId,
                        participantId = existing.participantId,
                        actionType = DatabaseConstants.FollowUpHistoryAction.PRIORITY_CHANGED,
                        fromStatus = existing.status,
                        toStatus = nextStatus,
                        summary = "Prioritas diubah dari ${DatabaseConstants.FollowUpPriority.displayLabel(existing.priority)} menjadi ${DatabaseConstants.FollowUpPriority.displayLabel(validated.priority)}.",
                        detailNote = validated.editNote,
                        actorUserId = actor.user.userId,
                        actorNameSnapshot = actor.user.fullName,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now + 1L,
                    ),
                )
            }

            if (!existing.visitId.isNullOrBlank()) {
                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = existing.visitId,
                        eventType = DatabaseConstants.VisitEventType.FOLLOW_UP_UPDATED,
                        eventDetail = "Tindak lanjut '${resolvedCategory.categoryName}' diperbarui oleh ${actor.user.fullName}.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = existing.sessionId,
                        previousStatus = existing.status,
                        newStatus = nextStatus,
                        stationType = null,
                    ),
                )
            }

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "follow_ups",
                    recordId = existing.followUpId,
                    action = DatabaseConstants.AuditAction.FOLLOW_UP_UPDATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Tindak lanjut '${resolvedCategory.categoryName}' diperbarui oleh '${actor.user.fullName}'.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        return getFollowUpDetail(actorSessionToken, resolvedId, actorDeviceId).record
    }

    suspend fun assignFollowUp(
        actorSessionToken: String,
        followUpId: String,
        payload: FollowUpAssignPayload,
        actorDeviceId: String? = null,
    ): FollowUpRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_ASSIGN,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedId: String

        db.withTransaction {
            val existing = db.followUpDao().getFollowUpById(followUpId.trim())
                ?: throw EntityNotFoundException("Tindak lanjut tidak ditemukan.")
            if (DatabaseConstants.FollowUpStatus.isTerminal(existing.status)) {
                throw FollowUpValidationException(
                    code = "FOLLOW_UP_TERMINAL_LOCKED",
                    message = "Tindak lanjut sudah berstatus akhir '${DatabaseConstants.FollowUpStatus.displayLabel(existing.status)}' dan tidak dapat ditugaskan lagi.",
                )
            }
            resolvedId = existing.followUpId

            val cleanAssigneeId = payload.assignedToUserId?.trim()?.takeIf { it.isNotEmpty() }
            val assignee = cleanAssigneeId?.let { uid ->
                db.managementDao().getActiveUserById(uid)
                    ?: throw EntityNotFoundException("Kader/petugas penanggung jawab tidak ditemukan atau tidak aktif.")
            }
            val validatedPlanned = if (payload.plannedDate != null) {
                FollowUpValidationEngine.validatePlannedDate(payload.plannedDate, existing.createdDate)
            } else {
                existing.plannedDate
            }
            val resolvedActivity = payload.activityType?.trim()?.uppercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() }
                ?: existing.activityType
            if (!DatabaseConstants.FollowUpActivityType.isValid(resolvedActivity)) {
                throw FollowUpValidationException(
                    code = "INVALID_ACTIVITY_TYPE",
                    message = "Jenis aktivitas tindak lanjut tidak valid.",
                    fieldErrors = mapOf("activityType" to "Pilih jenis aktivitas tindak lanjut yang valid."),
                )
            }

            val nextStatus = if (existing.status == DatabaseConstants.FollowUpStatus.OPEN &&
                validatedPlanned != null &&
                assignee != null
            ) {
                DatabaseConstants.FollowUpStatus.SCHEDULED
            } else {
                existing.status
            }
            val nextNotes = payload.notes?.trim()?.takeIf { it.isNotEmpty() } ?: existing.notes
            val nextVersion = existing.version + 1L

            db.followUpDao().updateFollowUp(
                existing.copy(
                    assignedToUserId = assignee?.userId,
                    assignedByUserId = if (assignee != null) actor.user.userId else existing.assignedByUserId,
                    assignedAt = if (assignee != null) now else existing.assignedAt,
                    plannedDate = validatedPlanned,
                    activityType = resolvedActivity,
                    status = nextStatus,
                    notes = nextNotes,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )

            val summaryText = if (assignee != null) {
                "Penanggung jawab ditetapkan kepada '${assignee.fullName}' (${DatabaseConstants.FollowUpActivityType.displayLabel(resolvedActivity)})."
            } else {
                "Penugasan kader penanggung jawab dilepas oleh '${actor.user.fullName}'."
            }

            db.followUpDao().insertHistoryEntry(
                FollowUpHistoryEntity(
                    historyId = IdGenerator.newPermanentId("fuh"),
                    followUpId = existing.followUpId,
                    participantId = existing.participantId,
                    actionType = DatabaseConstants.FollowUpHistoryAction.ASSIGNED,
                    fromStatus = existing.status,
                    toStatus = nextStatus,
                    summary = summaryText,
                    detailNote = validatedPlanned?.let { "Rencana tanggal: $it" } ?: payload.notes?.trim(),
                    actorUserId = actor.user.userId,
                    actorNameSnapshot = actor.user.fullName,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                ),
            )

            if (!existing.visitId.isNullOrBlank()) {
                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = existing.visitId,
                        eventType = DatabaseConstants.VisitEventType.FOLLOW_UP_ASSIGNED,
                        eventDetail = summaryText,
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = existing.sessionId,
                        previousStatus = existing.status,
                        newStatus = nextStatus,
                        stationType = null,
                    ),
                )
            }

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "follow_ups",
                    recordId = existing.followUpId,
                    action = DatabaseConstants.AuditAction.FOLLOW_UP_ASSIGNED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = summaryText,
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        return getFollowUpDetail(actorSessionToken, resolvedId, actorDeviceId).record
    }

    suspend fun updateFollowUpStatus(
        actorSessionToken: String,
        followUpId: String,
        payload: FollowUpStatusUpdatePayload,
        actorDeviceId: String? = null,
    ): FollowUpRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_UPDATE_STATUS,
            expectedDeviceId = actorDeviceId,
        )
        val targetStatus = payload.newStatus.trim().uppercase(Locale.ROOT)
        if (targetStatus == DatabaseConstants.FollowUpStatus.COMPLETED &&
            !actor.permissions.hasPermission(PosMawarPermission.FOLLOWUPS_COMPLETE)
        ) {
            userAuthManager.logUnauthorizedAccessAttempt(
                actorUserId = actor.user.userId,
                actorDeviceId = actorDeviceId ?: actor.session.deviceId,
                actionTarget = PosMawarPermission.FOLLOWUPS_COMPLETE.code,
                reason = "Petugas '${actor.user.fullName}' tidak memiliki izin menyelesaikan tindak lanjut.",
            )
            throw AuthorizationException(
                code = "MISSING_PERMISSION",
                message = "Diperlukan hak akses '${PosMawarPermission.FOLLOWUPS_COMPLETE.code}' untuk menyelesaikan tindak lanjut.",
            )
        }
        if (targetStatus == DatabaseConstants.FollowUpStatus.CANCELLED &&
            !actor.permissions.hasPermission(PosMawarPermission.FOLLOWUPS_CANCEL)
        ) {
            userAuthManager.logUnauthorizedAccessAttempt(
                actorUserId = actor.user.userId,
                actorDeviceId = actorDeviceId ?: actor.session.deviceId,
                actionTarget = PosMawarPermission.FOLLOWUPS_CANCEL.code,
                reason = "Petugas '${actor.user.fullName}' tidak memiliki izin membatalkan tindak lanjut.",
            )
            throw AuthorizationException(
                code = "MISSING_PERMISSION",
                message = "Diperlukan hak akses '${PosMawarPermission.FOLLOWUPS_CANCEL.code}' untuk membatalkan tindak lanjut.",
            )
        }

        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedId: String

        db.withTransaction {
            val existing = db.followUpDao().getFollowUpById(followUpId.trim())
                ?: throw EntityNotFoundException("Tindak lanjut tidak ditemukan.")
            resolvedId = existing.followUpId

            FollowUpValidationEngine.validateStatusTransition(existing.status, targetStatus)

            val cleanNotes = payload.notes?.trim()?.takeIf { it.isNotEmpty() }
            val cleanDeclined = payload.declinedReason?.trim()?.takeIf { it.isNotEmpty() }
            val cleanExecStatus = payload.executionStatus?.trim()?.takeIf { it.isNotEmpty() }
            val cleanExecNotes = payload.executionNotes?.trim()?.takeIf { it.isNotEmpty() }

            if (targetStatus == DatabaseConstants.FollowUpStatus.CANCELLED) {
                val cancelReason = cleanNotes ?: ""
                if (cancelReason.length < 3) {
                    throw FollowUpValidationException(
                        code = "CANCELLATION_REASON_REQUIRED",
                        message = "Alasan pembatalan tindak lanjut wajib diisi minimal 3 karakter.",
                        fieldErrors = mapOf("notes" to "Alasan pembatalan wajib diisi minimal 3 karakter."),
                    )
                }
            }
            if (targetStatus == DatabaseConstants.FollowUpStatus.COMPLETED) {
                val resultText = cleanExecNotes ?: cleanNotes ?: ""
                if (resultText.length < 3) {
                    throw FollowUpValidationException(
                        code = "COMPLETION_RESULT_REQUIRED",
                        message = "Hasil penyelesaian tindak lanjut wajib diisi minimal 3 karakter.",
                        fieldErrors = mapOf("notes" to "Hasil penyelesaian wajib diisi."),
                    )
                }
            }

            val isTerminal = DatabaseConstants.FollowUpStatus.isTerminal(targetStatus)
            val hasExecUpdate = cleanExecStatus != null || cleanExecNotes != null || payload.executedAtMs != null
            val resolvedExecAt = if (hasExecUpdate) (payload.executedAtMs ?: now) else existing.executedAt
            val resolvedExecUser = if (hasExecUpdate) actor.user.userId else existing.executedByUserId
            val nextVersion = existing.version + 1L

            db.followUpDao().updateFollowUp(
                existing.copy(
                    status = targetStatus,
                    notes = cleanNotes ?: existing.notes,
                    executionStatus = cleanExecStatus ?: existing.executionStatus,
                    executedAt = resolvedExecAt,
                    executedByUserId = resolvedExecUser,
                    executionNotes = cleanExecNotes ?: existing.executionNotes,
                    declinedReason = if (targetStatus == DatabaseConstants.FollowUpStatus.DECLINED) {
                        cleanDeclined ?: existing.declinedReason
                    } else {
                        existing.declinedReason
                    },
                    cancellationReason = if (targetStatus == DatabaseConstants.FollowUpStatus.CANCELLED) {
                        cleanNotes
                    } else {
                        existing.cancellationReason
                    },
                    cancelledAt = if (targetStatus == DatabaseConstants.FollowUpStatus.CANCELLED) now else existing.cancelledAt,
                    cancelledByUserId = if (targetStatus == DatabaseConstants.FollowUpStatus.CANCELLED) actor.user.userId else existing.cancelledByUserId,
                    completedAt = if (targetStatus == DatabaseConstants.FollowUpStatus.COMPLETED) (payload.executedAtMs ?: now) else existing.completedAt,
                    completedByUserId = if (targetStatus == DatabaseConstants.FollowUpStatus.COMPLETED) actor.user.userId else existing.completedByUserId,
                    completionResult = if (targetStatus == DatabaseConstants.FollowUpStatus.COMPLETED) (cleanExecNotes ?: cleanNotes) else existing.completionResult,
                    activeSourceKey = if (isTerminal) null else existing.activeSourceKey,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )

            val historyAction = when (targetStatus) {
                DatabaseConstants.FollowUpStatus.COMPLETED -> DatabaseConstants.FollowUpHistoryAction.COMPLETED
                DatabaseConstants.FollowUpStatus.CANCELLED -> DatabaseConstants.FollowUpHistoryAction.CANCELLED
                else -> DatabaseConstants.FollowUpHistoryAction.STATUS_CHANGED
            }

            db.followUpDao().insertHistoryEntry(
                FollowUpHistoryEntity(
                    historyId = IdGenerator.newPermanentId("fuh"),
                    followUpId = existing.followUpId,
                    participantId = existing.participantId,
                    actionType = historyAction,
                    fromStatus = existing.status,
                    toStatus = targetStatus,
                    summary = "Status tindak lanjut diubah dari ${DatabaseConstants.FollowUpStatus.displayLabel(existing.status)} menjadi ${DatabaseConstants.FollowUpStatus.displayLabel(targetStatus)} oleh '${actor.user.fullName}'.",
                    detailNote = cleanExecNotes ?: cleanNotes ?: cleanDeclined,
                    actorUserId = actor.user.userId,
                    actorNameSnapshot = actor.user.fullName,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                ),
            )

            if (hasExecUpdate && existing.activityType == DatabaseConstants.FollowUpActivityType.HOME_VISIT) {
                db.followUpDao().insertHistoryEntry(
                    FollowUpHistoryEntity(
                        historyId = IdGenerator.newPermanentId("fuh"),
                        followUpId = existing.followUpId,
                        participantId = existing.participantId,
                        actionType = DatabaseConstants.FollowUpHistoryAction.HOME_VISIT_RECORDED,
                        fromStatus = existing.status,
                        toStatus = targetStatus,
                        summary = "Pelaksanaan kunjungan rumah dicatat (${cleanExecStatus ?: targetStatus}) oleh '${actor.user.fullName}'.",
                        detailNote = cleanExecNotes ?: cleanNotes,
                        actorUserId = actor.user.userId,
                        actorNameSnapshot = actor.user.fullName,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now + 1L,
                    ),
                )
            }

            if (!existing.visitId.isNullOrBlank()) {
                val visitEvt = when (targetStatus) {
                    DatabaseConstants.FollowUpStatus.COMPLETED -> DatabaseConstants.VisitEventType.FOLLOW_UP_COMPLETED
                    DatabaseConstants.FollowUpStatus.CANCELLED -> DatabaseConstants.VisitEventType.FOLLOW_UP_CANCELLED
                    else -> DatabaseConstants.VisitEventType.FOLLOW_UP_STATUS_CHANGED
                }
                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = existing.visitId,
                        eventType = visitEvt,
                        eventDetail = "Status tindak lanjut '${existing.categoryName}': ${DatabaseConstants.FollowUpStatus.displayLabel(targetStatus)}.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = existing.sessionId,
                        previousStatus = existing.status,
                        newStatus = targetStatus,
                        stationType = null,
                    ),
                )
            }

            val auditAction = when {
                hasExecUpdate && existing.activityType == DatabaseConstants.FollowUpActivityType.HOME_VISIT ->
                    DatabaseConstants.AuditAction.FOLLOW_UP_HOME_VISIT_RECORDED
                targetStatus == DatabaseConstants.FollowUpStatus.COMPLETED ->
                    DatabaseConstants.AuditAction.FOLLOW_UP_COMPLETED
                targetStatus == DatabaseConstants.FollowUpStatus.CANCELLED ->
                    DatabaseConstants.AuditAction.FOLLOW_UP_CANCELLED
                else -> DatabaseConstants.AuditAction.FOLLOW_UP_STATUS_CHANGED
            }
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "follow_ups",
                    recordId = existing.followUpId,
                    action = auditAction,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Status tindak lanjut '${existing.categoryName}' -> ${DatabaseConstants.FollowUpStatus.displayLabel(targetStatus)} oleh '${actor.user.fullName}'.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        return getFollowUpDetail(actorSessionToken, resolvedId, actorDeviceId).record
    }

    suspend fun completeFollowUp(
        actorSessionToken: String,
        followUpId: String,
        payload: FollowUpCompletePayload,
        actorDeviceId: String? = null,
    ): FollowUpRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_COMPLETE,
            expectedDeviceId = actorDeviceId,
        )
        val cleanResult = payload.completionResult.trim()
        if (cleanResult.length < 3) {
            throw FollowUpValidationException(
                code = "COMPLETION_RESULT_REQUIRED",
                message = "Hasil penyelesaian tindak lanjut wajib diisi minimal 3 karakter.",
                fieldErrors = mapOf("completionResult" to "Hasil penyelesaian wajib diisi minimal 3 karakter."),
            )
        }
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedId: String

        db.withTransaction {
            val existing = db.followUpDao().getFollowUpById(followUpId.trim())
                ?: throw EntityNotFoundException("Tindak lanjut tidak ditemukan.")
            resolvedId = existing.followUpId
            FollowUpValidationEngine.validateStatusTransition(
                existing.status,
                DatabaseConstants.FollowUpStatus.COMPLETED,
            )

            val actualAt = payload.executedAtMs ?: now
            val nextNotes = payload.notes?.trim()?.takeIf { it.isNotEmpty() } ?: existing.notes
            val nextVersion = existing.version + 1L

            db.followUpDao().updateFollowUp(
                existing.copy(
                    status = DatabaseConstants.FollowUpStatus.COMPLETED,
                    notes = nextNotes,
                    executionStatus = if (existing.activityType == DatabaseConstants.FollowUpActivityType.HOME_VISIT) {
                        "EXECUTED"
                    } else {
                        existing.executionStatus
                    },
                    executedAt = existing.executedAt ?: actualAt,
                    executedByUserId = existing.executedByUserId ?: actor.user.userId,
                    executionNotes = existing.executionNotes ?: cleanResult,
                    completedAt = actualAt,
                    completedByUserId = actor.user.userId,
                    completionResult = cleanResult,
                    activeSourceKey = null,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )

            db.followUpDao().insertHistoryEntry(
                FollowUpHistoryEntity(
                    historyId = IdGenerator.newPermanentId("fuh"),
                    followUpId = existing.followUpId,
                    participantId = existing.participantId,
                    actionType = DatabaseConstants.FollowUpHistoryAction.COMPLETED,
                    fromStatus = existing.status,
                    toStatus = DatabaseConstants.FollowUpStatus.COMPLETED,
                    summary = "Tindak lanjut diselesaikan oleh '${actor.user.fullName}'.",
                    detailNote = cleanResult,
                    actorUserId = actor.user.userId,
                    actorNameSnapshot = actor.user.fullName,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                ),
            )

            if (!existing.visitId.isNullOrBlank()) {
                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = existing.visitId,
                        eventType = DatabaseConstants.VisitEventType.FOLLOW_UP_COMPLETED,
                        eventDetail = "Tindak lanjut '${existing.categoryName}' selesai oleh ${actor.user.fullName}.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = existing.sessionId,
                        previousStatus = existing.status,
                        newStatus = DatabaseConstants.FollowUpStatus.COMPLETED,
                        stationType = null,
                    ),
                )
            }

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "follow_ups",
                    recordId = existing.followUpId,
                    action = DatabaseConstants.AuditAction.FOLLOW_UP_COMPLETED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Tindak lanjut '${existing.categoryName}' diselesaikan oleh '${actor.user.fullName}': $cleanResult",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        return getFollowUpDetail(actorSessionToken, resolvedId, actorDeviceId).record
    }

    suspend fun cancelFollowUp(
        actorSessionToken: String,
        followUpId: String,
        payload: FollowUpCancelPayload,
        actorDeviceId: String? = null,
    ): FollowUpRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_CANCEL,
            expectedDeviceId = actorDeviceId,
        )
        val cleanReason = payload.cancellationReason.trim()
        if (cleanReason.length < 3) {
            throw FollowUpValidationException(
                code = "CANCELLATION_REASON_REQUIRED",
                message = "Alasan pembatalan tindak lanjut wajib diisi minimal 3 karakter.",
                fieldErrors = mapOf("cancellationReason" to "Alasan pembatalan wajib diisi minimal 3 karakter."),
            )
        }
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedId: String

        db.withTransaction {
            val existing = db.followUpDao().getFollowUpById(followUpId.trim())
                ?: throw EntityNotFoundException("Tindak lanjut tidak ditemukan.")
            resolvedId = existing.followUpId
            FollowUpValidationEngine.validateStatusTransition(
                existing.status,
                DatabaseConstants.FollowUpStatus.CANCELLED,
            )

            val nextVersion = existing.version + 1L
            db.followUpDao().updateFollowUp(
                existing.copy(
                    status = DatabaseConstants.FollowUpStatus.CANCELLED,
                    cancellationReason = cleanReason,
                    cancelledAt = now,
                    cancelledByUserId = actor.user.userId,
                    activeSourceKey = null,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )

            db.followUpDao().insertHistoryEntry(
                FollowUpHistoryEntity(
                    historyId = IdGenerator.newPermanentId("fuh"),
                    followUpId = existing.followUpId,
                    participantId = existing.participantId,
                    actionType = DatabaseConstants.FollowUpHistoryAction.CANCELLED,
                    fromStatus = existing.status,
                    toStatus = DatabaseConstants.FollowUpStatus.CANCELLED,
                    summary = "Tindak lanjut dibatalkan oleh '${actor.user.fullName}'.",
                    detailNote = cleanReason,
                    actorUserId = actor.user.userId,
                    actorNameSnapshot = actor.user.fullName,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                ),
            )

            if (!existing.visitId.isNullOrBlank()) {
                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = existing.visitId,
                        eventType = DatabaseConstants.VisitEventType.FOLLOW_UP_CANCELLED,
                        eventDetail = "Tindak lanjut '${existing.categoryName}' dibatalkan oleh ${actor.user.fullName}: $cleanReason",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = existing.sessionId,
                        previousStatus = existing.status,
                        newStatus = DatabaseConstants.FollowUpStatus.CANCELLED,
                        stationType = null,
                    ),
                )
            }

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "follow_ups",
                    recordId = existing.followUpId,
                    action = DatabaseConstants.AuditAction.FOLLOW_UP_CANCELLED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Tindak lanjut '${existing.categoryName}' dibatalkan oleh '${actor.user.fullName}': $cleanReason",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        return getFollowUpDetail(actorSessionToken, resolvedId, actorDeviceId).record
    }

    suspend fun createReferral(
        actorSessionToken: String,
        payload: ReferralCreatePayload,
        actorDeviceId: String? = null,
    ): ReferralRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.REFERRALS_CREATE,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val validated = FollowUpValidationEngine.validateCreateReferral(payload)
        val db = databaseController.hostDatabase
        val now = clock()
        val cleanIdempotency = payload.idempotencyKey?.trim()?.takeIf { it.isNotEmpty() }
        lateinit var savedReferralId: String

        db.withTransaction {
            if (cleanIdempotency != null) {
                val existingByIdem = db.followUpDao().getReferralByIdempotencyKey(cleanIdempotency)
                if (existingByIdem != null) {
                    if (existingByIdem.participantId != payload.participantId.trim()) {
                        throw VisitConflictException(
                            code = "IDEMPOTENCY_CONFLICT",
                            message = "Kunci idempotency rujukan sudah digunakan untuk peserta lain.",
                            blockingId = existingByIdem.referralId,
                        )
                    }
                    savedReferralId = existingByIdem.referralId
                    return@withTransaction
                }
            }

            val participant = db.identityDao().getActiveParticipantById(payload.participantId.trim())
                ?: throw EntityNotFoundException("Peserta aktif tidak ditemukan.")

            val cleanFollowUpId = payload.followUpId?.trim()?.takeIf { it.isNotEmpty() }
            val followUp = cleanFollowUpId?.let { fid ->
                db.followUpDao().getFollowUpById(fid)
                    ?: throw EntityNotFoundException("Tindak lanjut terkait rujukan tidak ditemukan.")
            }
            if (followUp != null && followUp.participantId != participant.participantId) {
                throw FollowUpValidationException(
                    code = "PARTICIPANT_FOLLOW_UP_MISMATCH",
                    message = "Tindak lanjut terkait bukan milik peserta target.",
                )
            }

            val cleanVisitId = payload.visitId?.trim()?.takeIf { it.isNotEmpty() } ?: followUp?.visitId
            val visit = cleanVisitId?.let { vid ->
                db.activityDao().getActiveVisitById(vid)
                    ?: throw EntityNotFoundException("Kunjungan terkait rujukan tidak ditemukan.")
            }
            if (visit != null && visit.participantId != participant.participantId) {
                throw FollowUpValidationException(
                    code = "PARTICIPANT_VISIT_MISMATCH",
                    message = "Kunjungan terkait rujukan bukan milik peserta target.",
                )
            }

            val cleanSessionId = payload.sessionId?.trim()?.takeIf { it.isNotEmpty() }
                ?: visit?.sessionId
                ?: followUp?.sessionId
            val session = cleanSessionId?.let { sid ->
                db.activityDao().getActiveSessionById(sid)
                    ?: throw EntityNotFoundException("Sesi Posyandu terkait rujukan tidak ditemukan.")
            }

            val cleanExamId = payload.sourceExaminationId?.trim()?.takeIf { it.isNotEmpty() }
                ?: followUp?.sourceExaminationId
            if (cleanExamId != null) {
                val exam = db.examinationDao().getExaminationById(cleanExamId)
                    ?: throw EntityNotFoundException("Pemeriksaan sumber rujukan tidak ditemukan.")
                if (exam.participantId != participant.participantId) {
                    throw FollowUpValidationException(
                        code = "SOURCE_PARTICIPANT_MISMATCH",
                        message = "Data pemeriksaan sumber rujukan bukan milik peserta target.",
                    )
                }
            }

            val cleanServiceId = payload.sourceServiceId?.trim()?.takeIf { it.isNotEmpty() }
                ?: followUp?.sourceServiceId
            if (cleanServiceId != null) {
                val svc = db.serviceDao().getServiceById(cleanServiceId)
                    ?: throw EntityNotFoundException("Layanan sumber rujukan tidak ditemukan.")
                if (svc.participantId != participant.participantId) {
                    throw FollowUpValidationException(
                        code = "SOURCE_PARTICIPANT_MISMATCH",
                        message = "Data layanan sumber rujukan bukan milik peserta target.",
                    )
                }
            }

            savedReferralId = IdGenerator.newPermanentId("ref")
            val participantCategory = visit?.categoryAtVisit
                ?: followUp?.participantCategory
                ?: participant.primaryCategory

            db.followUpDao().insertReferral(
                ReferralEntity(
                    referralId = savedReferralId,
                    followUpId = followUp?.followUpId,
                    participantId = participant.participantId,
                    visitId = visit?.visitId,
                    sessionId = session?.sessionId,
                    sourceExaminationId = cleanExamId,
                    sourceServiceId = cleanServiceId,
                    participantCategory = participantCategory,
                    referralReason = validated.referralReason,
                    basisFindings = validated.basisFindings,
                    recommendingOfficerUserId = actor.user.userId,
                    recommendingOfficerName = actor.user.fullName,
                    destinationFacility = validated.destinationFacility,
                    referralDate = validated.referralDate,
                    documentNumber = validated.documentNumber,
                    documentNotes = validated.documentNotes,
                    status = DatabaseConstants.FollowUpReferralStatus.RECOMMENDED,
                    idempotencyKey = cleanIdempotency,
                    recordedDeviceId = resolvedDeviceId,
                    isDeleted = false,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = actor.user.userId,
                    updatedByUserId = actor.user.userId,
                    version = 1L,
                ),
            )

            if (followUp != null) {
                db.followUpDao().insertHistoryEntry(
                    FollowUpHistoryEntity(
                        historyId = IdGenerator.newPermanentId("fuh"),
                        followUpId = followUp.followUpId,
                        participantId = participant.participantId,
                        actionType = DatabaseConstants.FollowUpHistoryAction.REFERRAL_LINKED,
                        fromStatus = followUp.status,
                        toStatus = followUp.status,
                        summary = "Rujukan ke '${validated.destinationFacility}' (${validated.referralDate}) dicatat oleh '${actor.user.fullName}'.",
                        detailNote = validated.referralReason,
                        actorUserId = actor.user.userId,
                        actorNameSnapshot = actor.user.fullName,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                    ),
                )
            }

            if (visit != null) {
                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = visit.visitId,
                        eventType = DatabaseConstants.VisitEventType.REFERRAL_CREATED,
                        eventDetail = "Rujukan ke '${validated.destinationFacility}' dicatat oleh ${actor.user.fullName}.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = visit.sessionId,
                        previousStatus = null,
                        newStatus = DatabaseConstants.FollowUpReferralStatus.RECOMMENDED,
                        stationType = visit.currentStage,
                    ),
                )
            }

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "referrals",
                    recordId = savedReferralId,
                    action = DatabaseConstants.AuditAction.REFERRAL_CREATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Usulan rujukan peserta '${participant.fullName}' ke '${validated.destinationFacility}' dibuat oleh '${actor.user.fullName}'.",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
        }

        return getReferralDetail(actorSessionToken, savedReferralId, actorDeviceId)
    }

    suspend fun approveReferral(
        actorSessionToken: String,
        referralId: String,
        payload: ReferralApprovePayload,
        actorDeviceId: String? = null,
    ): ReferralRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.REFERRALS_APPROVE,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedId: String

        db.withTransaction {
            val existing = db.followUpDao().getReferralById(referralId.trim())
                ?: throw EntityNotFoundException("Data rujukan tidak ditemukan.")
            resolvedId = existing.referralId

            if (existing.status != DatabaseConstants.FollowUpReferralStatus.RECOMMENDED) {
                throw FollowUpValidationException(
                    code = "REFERRAL_ALREADY_PROCESSED",
                    message = "Rujukan berstatus '${DatabaseConstants.FollowUpReferralStatus.displayLabel(existing.status)}' tidak berada pada status Direkomendasikan.",
                )
            }

            val nextVersion = existing.version + 1L
            val cleanDocNumber = payload.documentNumber?.trim()?.takeIf { it.isNotEmpty() } ?: existing.documentNumber
            val cleanDocNotes = payload.documentNotes?.trim()?.takeIf { it.isNotEmpty() } ?: existing.documentNotes
            val cleanApprovalNote = payload.approvalNote?.trim()?.takeIf { it.isNotEmpty() }

            db.followUpDao().updateReferral(
                existing.copy(
                    status = DatabaseConstants.FollowUpReferralStatus.ISSUED,
                    approvedByUserId = actor.user.userId,
                    approvedByName = actor.user.fullName,
                    approvedAt = now,
                    approvalNote = cleanApprovalNote,
                    documentNumber = cleanDocNumber,
                    documentNotes = cleanDocNotes,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )

            if (!existing.followUpId.isNullOrBlank()) {
                val followUp = db.followUpDao().getFollowUpById(existing.followUpId)
                if (followUp != null) {
                    db.followUpDao().insertHistoryEntry(
                        FollowUpHistoryEntity(
                            historyId = IdGenerator.newPermanentId("fuh"),
                            followUpId = followUp.followUpId,
                            participantId = followUp.participantId,
                            actionType = DatabaseConstants.FollowUpHistoryAction.STATUS_CHANGED,
                            fromStatus = followUp.status,
                            toStatus = followUp.status,
                            summary = "Rujukan ke '${existing.destinationFacility}' disahkan/diterbitkan oleh '${actor.user.fullName}'.",
                            detailNote = cleanApprovalNote ?: cleanDocNumber,
                            actorUserId = actor.user.userId,
                            actorNameSnapshot = actor.user.fullName,
                            actorDeviceId = resolvedDeviceId,
                            occurredAt = now,
                        ),
                    )
                }
            }

            if (!existing.visitId.isNullOrBlank()) {
                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = existing.visitId,
                        eventType = DatabaseConstants.VisitEventType.REFERRAL_APPROVED,
                        eventDetail = "Rujukan ke '${existing.destinationFacility}' disahkan oleh ${actor.user.fullName}.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = existing.sessionId,
                        previousStatus = existing.status,
                        newStatus = DatabaseConstants.FollowUpReferralStatus.ISSUED,
                        stationType = null,
                    ),
                )
            }

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "referrals",
                    recordId = existing.referralId,
                    action = DatabaseConstants.AuditAction.REFERRAL_APPROVED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Rujukan ke '${existing.destinationFacility}' disahkan oleh '${actor.user.fullName}'.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        return getReferralDetail(actorSessionToken, resolvedId, actorDeviceId)
    }

    suspend fun updateReferralStatus(
        actorSessionToken: String,
        referralId: String,
        payload: ReferralStatusUpdatePayload,
        actorDeviceId: String? = null,
    ): ReferralRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.REFERRALS_UPDATE_STATUS,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val targetStatus = payload.newStatus.trim().uppercase(Locale.ROOT)
        if (!DatabaseConstants.FollowUpReferralStatus.isValid(targetStatus)) {
            throw FollowUpValidationException(
                code = "INVALID_REFERRAL_STATUS",
                message = "Status rujukan '${payload.newStatus}' tidak valid.",
                fieldErrors = mapOf("newStatus" to "Status rujukan tidak valid."),
            )
        }

        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedId: String

        db.withTransaction {
            val existing = db.followUpDao().getReferralById(referralId.trim())
                ?: throw EntityNotFoundException("Data rujukan tidak ditemukan.")
            resolvedId = existing.referralId

            if (DatabaseConstants.FollowUpReferralStatus.isTerminal(existing.status)) {
                throw FollowUpValidationException(
                    code = "REFERRAL_TERMINAL_LOCKED",
                    message = "Rujukan sudah berstatus akhir '${DatabaseConstants.FollowUpReferralStatus.displayLabel(existing.status)}' dan tidak dapat diubah lagi.",
                )
            }

            if (targetStatus == DatabaseConstants.FollowUpReferralStatus.ISSUED &&
                existing.approvedAt == null &&
                !actor.permissions.hasPermission(PosMawarPermission.REFERRALS_APPROVE)
            ) {
                userAuthManager.logUnauthorizedAccessAttempt(
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    actionTarget = PosMawarPermission.REFERRALS_APPROVE.code,
                    reason = "Petugas '${actor.user.fullName}' mencoba menerbitkan rujukan tanpa izin referrals.approve.",
                )
                throw AuthorizationException(
                    code = "MISSING_PERMISSION",
                    message = "Diperlukan hak akses '${PosMawarPermission.REFERRALS_APPROVE.code}' untuk mengesahkan dan menerbitkan rujukan.",
                )
            }

            val cleanCancelReason = payload.cancellationReason?.trim()?.takeIf { it.isNotEmpty() }
            if (targetStatus == DatabaseConstants.FollowUpReferralStatus.CANCELLED &&
                (cleanCancelReason == null || cleanCancelReason.length < 3)
            ) {
                throw FollowUpValidationException(
                    code = "CANCELLATION_REASON_REQUIRED",
                    message = "Alasan pembatalan rujukan wajib diisi minimal 3 karakter.",
                    fieldErrors = mapOf("cancellationReason" to "Alasan pembatalan wajib diisi minimal 3 karakter."),
                )
            }

            val cleanResultNotes = payload.resultNotes?.trim()?.takeIf { it.isNotEmpty() } ?: existing.resultNotes
            val cleanDocNumber = payload.documentNumber?.trim()?.takeIf { it.isNotEmpty() } ?: existing.documentNumber
            val cleanDocNotes = payload.documentNotes?.trim()?.takeIf { it.isNotEmpty() } ?: existing.documentNotes
            val nextVersion = existing.version + 1L

            db.followUpDao().updateReferral(
                existing.copy(
                    status = targetStatus,
                    approvedByUserId = if (targetStatus == DatabaseConstants.FollowUpReferralStatus.ISSUED && existing.approvedAt == null) {
                        actor.user.userId
                    } else {
                        existing.approvedByUserId
                    },
                    approvedByName = if (targetStatus == DatabaseConstants.FollowUpReferralStatus.ISSUED && existing.approvedAt == null) {
                        actor.user.fullName
                    } else {
                        existing.approvedByName
                    },
                    approvedAt = if (targetStatus == DatabaseConstants.FollowUpReferralStatus.ISSUED && existing.approvedAt == null) {
                        now
                    } else {
                        existing.approvedAt
                    },
                    resultNotes = cleanResultNotes,
                    documentNumber = cleanDocNumber,
                    documentNotes = cleanDocNotes,
                    completedAt = if (targetStatus == DatabaseConstants.FollowUpReferralStatus.COMPLETED) now else existing.completedAt,
                    completedByUserId = if (targetStatus == DatabaseConstants.FollowUpReferralStatus.COMPLETED) actor.user.userId else existing.completedByUserId,
                    cancellationReason = if (targetStatus == DatabaseConstants.FollowUpReferralStatus.CANCELLED) cleanCancelReason else existing.cancellationReason,
                    cancelledAt = if (targetStatus == DatabaseConstants.FollowUpReferralStatus.CANCELLED) now else existing.cancelledAt,
                    cancelledByUserId = if (targetStatus == DatabaseConstants.FollowUpReferralStatus.CANCELLED) actor.user.userId else existing.cancelledByUserId,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )

            if (!existing.visitId.isNullOrBlank()) {
                db.activityDao().insertVisitEvent(
                    VisitEventEntity(
                        eventId = IdGenerator.newPermanentId("evt"),
                        visitId = existing.visitId,
                        eventType = DatabaseConstants.VisitEventType.REFERRAL_STATUS_CHANGED,
                        eventDetail = "Status rujukan ke '${existing.destinationFacility}' diubah menjadi ${DatabaseConstants.FollowUpReferralStatus.displayLabel(targetStatus)}.",
                        actorUserId = actor.user.userId,
                        actorDeviceId = resolvedDeviceId,
                        occurredAt = now,
                        createdAt = now,
                        sessionId = existing.sessionId,
                        previousStatus = existing.status,
                        newStatus = targetStatus,
                        stationType = null,
                    ),
                )
            }

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "referrals",
                    recordId = existing.referralId,
                    action = DatabaseConstants.AuditAction.REFERRAL_STATUS_CHANGED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Status rujukan ke '${existing.destinationFacility}' -> ${DatabaseConstants.FollowUpReferralStatus.displayLabel(targetStatus)} oleh '${actor.user.fullName}'.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        return getReferralDetail(actorSessionToken, resolvedId, actorDeviceId)
    }

    suspend fun getDashboardSummary(
        actorSessionToken: String,
        actorDeviceId: String? = null,
    ): FollowUpDashboardSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val refDate = FollowUpValidationEngine.formatDateIso(clock())
        val lookaheadDate = addDaysIso(refDate, 7)

        val allFollowUps = db.followUpDao().getAllFollowUps()
        val lookup = buildLookupCache(db)
        val summaries = allFollowUps.map { toFollowUpRecordSummary(it, lookup, refDate) }

        val openList = summaries.filter { it.status == DatabaseConstants.FollowUpStatus.OPEN }
        val scheduledList = summaries.filter { it.status == DatabaseConstants.FollowUpStatus.SCHEDULED }
        val inProgressList = summaries.filter { it.status == DatabaseConstants.FollowUpStatus.IN_PROGRESS }
        val unreachableList = summaries.filter { it.status == DatabaseConstants.FollowUpStatus.UNREACHABLE }
        val overdueList = summaries.filter { it.warnings.isOverdue }
        val urgentList = summaries.filter { it.warnings.isUrgentPriority }
        val unassignedList = summaries.filter { it.warnings.isUnassigned }
        val completedCount = summaries.count { it.status == DatabaseConstants.FollowUpStatus.COMPLETED }
        val upcomingList = summaries
            .filter {
                DatabaseConstants.FollowUpStatus.isActivePending(it.status) &&
                    !it.plannedDate.isNullOrBlank() &&
                    it.plannedDate >= refDate &&
                    it.plannedDate <= lookaheadDate
            }
            .sortedBy { it.plannedDate }

        val unfinishedReferrals = if (actor.permissions.hasPermission(PosMawarPermission.REFERRALS_VIEW)) {
            db.followUpDao().getAllReferrals()
                .filter { !DatabaseConstants.FollowUpReferralStatus.isTerminal(it.status) }
                .map { toReferralRecordSummary(it, lookup) }
        } else {
            emptyList()
        }

        return FollowUpDashboardSummary(
            referenceDate = refDate,
            openCount = openList.size,
            scheduledCount = scheduledList.size,
            inProgressCount = inProgressList.size,
            unreachableCount = unreachableList.size,
            overdueCount = overdueList.size,
            urgentCount = urgentList.size,
            unassignedCount = unassignedList.size,
            completedCount = completedCount,
            unfinishedReferralsCount = unfinishedReferrals.size,
            urgentItems = urgentList.take(15).map(::toOverviewItem),
            overdueItems = overdueList.take(15).map(::toOverviewItem),
            upcomingItems = upcomingList.take(15).map(::toOverviewItem),
            openItems = openList.take(15).map(::toOverviewItem),
            unfinishedReferrals = unfinishedReferrals.take(15),
        )
    }

    suspend fun listFollowUps(
        actorSessionToken: String,
        filter: FollowUpFilterQuery = FollowUpFilterQuery(),
        actorDeviceId: String? = null,
    ): List<FollowUpRecordSummary> {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val refDate = FollowUpValidationEngine.formatDateIso(clock())
        val lookup = buildLookupCache(db)
        val all = db.followUpDao().getAllFollowUps().map { toFollowUpRecordSummary(it, lookup, refDate) }
        return applyFollowUpFilter(all, filter)
    }

    suspend fun getFollowUpDetail(
        actorSessionToken: String,
        followUpId: String,
        actorDeviceId: String? = null,
    ): FollowUpDetailBundle {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val refDate = FollowUpValidationEngine.formatDateIso(clock())
        val entity = db.followUpDao().getFollowUpById(followUpId.trim())
            ?: throw EntityNotFoundException("Tindak lanjut tidak ditemukan.")
        val lookup = buildLookupCache(db)
        val record = toFollowUpRecordSummary(entity, lookup, refDate)

        val history = if (actor.permissions.hasPermission(PosMawarPermission.FOLLOWUPS_VIEW_HISTORY)) {
            db.followUpDao().getHistoryForFollowUp(entity.followUpId).map { toHistoryEntry(it, lookup) }
        } else {
            emptyList()
        }

        val linkedReferrals = if (actor.permissions.hasPermission(PosMawarPermission.REFERRALS_VIEW)) {
            db.followUpDao().getReferralsForFollowUp(entity.followUpId).map { toReferralRecordSummary(it, lookup) }
        } else {
            emptyList()
        }

        return FollowUpDetailBundle(
            record = record,
            history = history,
            linkedReferrals = linkedReferrals,
            assignableOfficers = loadAssignableOfficers(db),
        )
    }

    suspend fun listReferrals(
        actorSessionToken: String,
        status: String? = null,
        participantId: String? = null,
        searchQuery: String = "",
        actorDeviceId: String? = null,
    ): List<ReferralRecordSummary> {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.REFERRALS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val lookup = buildLookupCache(db)
        val raw = if (!participantId.isNullOrBlank()) {
            db.followUpDao().getReferralsForParticipant(participantId.trim())
        } else {
            db.followUpDao().getAllReferrals()
        }
        val cleanStatus = status?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val cleanSearch = searchQuery.trim().lowercase(Locale.ROOT)
        return raw
            .map { toReferralRecordSummary(it, lookup) }
            .filter { cleanStatus == null || it.status == cleanStatus }
            .filter {
                cleanSearch.isEmpty() ||
                    it.participantName.lowercase(Locale.ROOT).contains(cleanSearch) ||
                    it.participantCode.lowercase(Locale.ROOT).contains(cleanSearch) ||
                    it.destinationFacility.lowercase(Locale.ROOT).contains(cleanSearch) ||
                    it.referralReason.lowercase(Locale.ROOT).contains(cleanSearch)
            }
    }

    suspend fun getReferralDetail(
        actorSessionToken: String,
        referralId: String,
        actorDeviceId: String? = null,
    ): ReferralRecordSummary {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.REFERRALS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val entity = db.followUpDao().getReferralById(referralId.trim())
            ?: throw EntityNotFoundException("Data rujukan tidak ditemukan.")
        val lookup = buildLookupCache(db)
        return toReferralRecordSummary(entity, lookup)
    }

    suspend fun getParticipantFollowUpBundle(
        actorSessionToken: String,
        participantId: String,
        filter: FollowUpFilterQuery = FollowUpFilterQuery(),
        actorDeviceId: String? = null,
    ): ParticipantFollowUpBundle {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.FOLLOWUPS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val participant = db.identityDao().getParticipantByIdIncludingDeleted(participantId.trim())
            ?: throw EntityNotFoundException("Peserta tidak ditemukan.")
        val refDate = FollowUpValidationEngine.formatDateIso(clock())
        val lookup = buildLookupCache(db)

        val allFollowUps = db.followUpDao().getFollowUpsForParticipant(participant.participantId)
            .map { toFollowUpRecordSummary(it, lookup, refDate) }
        val filteredFollowUps = applyFollowUpFilter(allFollowUps, filter)

        val referrals = if (actor.permissions.hasPermission(PosMawarPermission.REFERRALS_VIEW)) {
            db.followUpDao().getReferralsForParticipant(participant.participantId)
                .map { toReferralRecordSummary(it, lookup) }
        } else {
            emptyList()
        }

        val history = if (actor.permissions.hasPermission(PosMawarPermission.FOLLOWUPS_VIEW_HISTORY)) {
            db.followUpDao().getHistoryForParticipant(participant.participantId)
                .map { toHistoryEntry(it, lookup) }
        } else {
            emptyList()
        }

        return ParticipantFollowUpBundle(
            participantId = participant.participantId,
            participantCode = participant.participantCode,
            participantName = participant.fullName,
            participantCategory = participant.primaryCategory,
            participantCategoryLabel = FollowUpLabelHelper.participantCategoryLabel(participant.primaryCategory),
            followUps = filteredFollowUps,
            referrals = referrals,
            history = history,
            activeCount = allFollowUps.count { DatabaseConstants.FollowUpStatus.isActivePending(it.status) },
            overdueCount = allFollowUps.count { it.warnings.isOverdue },
        )
    }

    private fun applyFollowUpFilter(
        items: List<FollowUpRecordSummary>,
        filter: FollowUpFilterQuery,
    ): List<FollowUpRecordSummary> {
        val cleanSearch = filter.searchQuery.trim().lowercase(Locale.ROOT)
        val cleanStatus = filter.status?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val cleanPriority = filter.priority?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val cleanCat = filter.categoryCode?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val cleanAssignee = filter.assignedToUserId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanFrom = filter.fromDate?.trim()?.takeIf { it.isNotEmpty() }
        val cleanTo = filter.toDate?.trim()?.takeIf { it.isNotEmpty() }

        return items.filter { item ->
            val matchSearch = cleanSearch.isEmpty() ||
                item.participantName.lowercase(Locale.ROOT).contains(cleanSearch) ||
                item.participantCode.lowercase(Locale.ROOT).contains(cleanSearch) ||
                item.reason.lowercase(Locale.ROOT).contains(cleanSearch) ||
                item.categoryName.lowercase(Locale.ROOT).contains(cleanSearch) ||
                (item.assignedToName?.lowercase(Locale.ROOT)?.contains(cleanSearch) == true)
            val matchStatus = cleanStatus == null || item.status == cleanStatus
            val matchPriority = cleanPriority == null || item.priority == cleanPriority
            val matchCategory = cleanCat == null || item.categoryCode == cleanCat
            val matchAssignee = cleanAssignee == null || item.assignedToUserId == cleanAssignee
            val dateToCheck = item.plannedDate ?: item.createdDate
            val matchFrom = cleanFrom == null || dateToCheck >= cleanFrom
            val matchTo = cleanTo == null || dateToCheck <= cleanTo
            val matchOverdue = !filter.onlyOverdue || item.warnings.isOverdue
            val matchUnassigned = !filter.onlyUnassigned || item.warnings.isUnassigned

            matchSearch && matchStatus && matchPriority && matchCategory &&
                matchAssignee && matchFrom && matchTo && matchOverdue && matchUnassigned
        }
    }

    private suspend fun loadAssignableOfficers(db: PosMawarHostDatabase): List<FollowUpAssignableOfficer> {
        val roles = db.managementDao().getAllActiveRoles().associateBy { it.roleCode }
        return db.managementDao().getAllNonDeletedUsers()
            .filter { it.isActive }
            .sortedBy { it.fullName }
            .map { user ->
                FollowUpAssignableOfficer(
                    userId = user.userId,
                    fullName = user.fullName,
                    roleCode = user.roleCode,
                    roleDisplayName = roles[user.roleCode]?.displayName ?: user.roleCode,
                )
            }
    }

    private suspend fun loadReadOnlySourcePreviews(
        db: PosMawarHostDatabase,
        participantId: String,
        visitId: String?,
    ): List<FollowUpSourcePreview> {
        val previews = mutableListOf<FollowUpSourcePreview>()

        val measRows = if (visitId != null) {
            db.examinationDao().getMeasurementsForVisit(visitId)
        } else {
            db.examinationDao().getMeasurementsForParticipant(participantId).take(12)
        }
        measRows.groupBy { it.measurementGroupId ?: it.visitId }.entries.take(3).forEach { (grpId, rows) ->
            val summary = summarizeMeasurementsReadOnly(rows)
            val first = rows.first()
            previews += FollowUpSourcePreview(
                sourceType = DatabaseConstants.FollowUpSourceType.MEASUREMENT,
                sourceTypeLabel = DatabaseConstants.FollowUpSourceType.displayLabel(DatabaseConstants.FollowUpSourceType.MEASUREMENT),
                sourceRecordId = first.measurementGroupId ?: first.measurementId,
                visitId = first.visitId,
                sessionId = first.sessionId,
                sourceMeasurementGroupId = grpId,
                sourceExaminationId = null,
                sourceServiceId = null,
                summaryText = summary,
            )
        }

        val exams = if (visitId != null) {
            db.examinationDao().getExaminationsForVisit(visitId)
        } else {
            db.examinationDao().getExaminationsForParticipant(participantId).take(3)
        }
        exams.filter { it.recordStatus != DatabaseConstants.ExaminationRecordStatus.CANCELLED }.forEach { exam ->
            val parts = listOfNotNull(
                exam.complaintText?.takeIf { it.isNotBlank() }?.let { "Keluhan: $it" },
                exam.clinicalFinding?.takeIf { it.isNotBlank() }?.let { "Temuan: $it" },
                exam.followUpPlan?.takeIf { it.isNotBlank() }?.let { "Saran: $it" },
                exam.summaryNote?.takeIf { it.isNotBlank() }?.let { "Ringkasan: $it" },
            )
            previews += FollowUpSourcePreview(
                sourceType = DatabaseConstants.FollowUpSourceType.EXAMINATION,
                sourceTypeLabel = DatabaseConstants.FollowUpSourceType.displayLabel(DatabaseConstants.FollowUpSourceType.EXAMINATION),
                sourceRecordId = exam.examinationId,
                visitId = exam.visitId,
                sessionId = exam.sessionId,
                sourceMeasurementGroupId = null,
                sourceExaminationId = exam.examinationId,
                sourceServiceId = null,
                summaryText = if (parts.isNotEmpty()) parts.joinToString(" • ") else "Pemeriksaan (${DatabaseConstants.ExaminationWorkflowStatus.displayLabel(exam.workflowStatus)})",
            )
        }

        val services = if (visitId != null) {
            db.serviceDao().getServicesWithDetailsForVisit(visitId)
        } else {
            db.serviceDao().getServicesWithDetailsForParticipant(participantId).take(4)
        }
        services.forEach { svcWithDetails ->
            val svc = svcWithDetails.service
            val parts = listOfNotNull(
                svc.serviceName ?: svc.serviceType,
                DatabaseConstants.ServiceStatus.displayLabel(svc.serviceStatus),
                svc.followUpReason?.takeIf { it.isNotBlank() }?.let { "TL: $it" },
                svc.notes?.takeIf { it.isNotBlank() },
            )
            previews += FollowUpSourcePreview(
                sourceType = DatabaseConstants.FollowUpSourceType.SERVICE,
                sourceTypeLabel = DatabaseConstants.FollowUpSourceType.displayLabel(DatabaseConstants.FollowUpSourceType.SERVICE),
                sourceRecordId = svc.serviceId,
                visitId = svc.visitId,
                sessionId = svc.sessionId,
                sourceMeasurementGroupId = null,
                sourceExaminationId = null,
                sourceServiceId = svc.serviceId,
                summaryText = parts.joinToString(" • "),
            )
        }

        return previews
    }

    private fun summarizeMeasurementsReadOnly(rows: List<MeasurementEntity>): String {
        val parts = rows.mapNotNull { row ->
            val key = row.measurementType.uppercase(Locale.ROOT)
            val valText = row.valueText?.takeIf { it.isNotBlank() }
                ?: row.valueNumeric?.let { n -> if (n % 1.0 == 0.0) n.toInt().toString() else n.toString() }
            if (valText.isNullOrBlank()) null else "$key: $valText ${row.unit}".trim()
        }
        return if (parts.isNotEmpty()) parts.joinToString(" • ") else "Hasil pengukuran kunjungan"
    }

    private fun toOverviewItem(item: FollowUpRecordSummary): FollowUpOverviewItem {
        return FollowUpOverviewItem(
            followUpId = item.followUpId,
            participantId = item.participantId,
            participantCode = item.participantCode,
            participantName = item.participantName,
            participantCategoryLabel = item.participantCategoryLabel,
            categoryName = item.categoryName,
            activityTypeLabel = item.activityTypeLabel,
            priority = item.priority,
            priorityLabel = item.priorityLabel,
            status = item.status,
            statusLabel = item.statusLabel,
            plannedDate = item.plannedDate,
            assignedToName = item.assignedToName,
            warnings = item.warnings,
        )
    }

    private fun toCategorySummary(entity: FollowUpCategoryEntity): FollowUpCategorySummary {
        return FollowUpCategorySummary(
            categoryId = entity.categoryId,
            categoryCode = entity.categoryCode,
            categoryName = entity.categoryName,
            description = entity.description,
            defaultActivityType = entity.defaultActivityType,
            defaultActivityTypeLabel = DatabaseConstants.FollowUpActivityType.displayLabel(entity.defaultActivityType),
            sortOrder = entity.sortOrder,
            isActive = entity.isActive,
            version = entity.version,
        )
    }

    private data class LookupCache(
        val users: Map<String, UserEntity>,
        val participants: Map<String, ParticipantEntity>,
        val sessions: Map<String, PosyanduSessionEntity>,
        val deviceNames: Map<String, String>,
        val referralsByFollowUp: Map<String, Int>,
    )

    private suspend fun buildLookupCache(db: PosMawarHostDatabase): LookupCache {
        val users = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val participants = db.identityDao().getAllParticipantsIncludingDeleted().associateBy { it.participantId }
        val sessions = db.activityDao().getAllNonDeletedSessions().associateBy { it.sessionId }
        val devices = db.managementDao().getActiveDevices().associate { it.deviceId to it.deviceName }
        val referralCounts = db.followUpDao().getAllReferrals()
            .filter { !it.followUpId.isNullOrBlank() }
            .groupingBy { it.followUpId!! }
            .eachCount()
        return LookupCache(
            users = users,
            participants = participants,
            sessions = sessions,
            deviceNames = devices,
            referralsByFollowUp = referralCounts,
        )
    }

    private suspend fun buildFollowUpSummary(
        db: PosMawarHostDatabase,
        entity: FollowUpEntity,
        refDate: String,
    ): FollowUpRecordSummary {
        val lookup = buildLookupCache(db)
        return toFollowUpRecordSummary(entity, lookup, refDate)
    }

    private fun toFollowUpRecordSummary(
        entity: FollowUpEntity,
        lookup: LookupCache,
        refDate: String,
    ): FollowUpRecordSummary {
        val participant = lookup.participants[entity.participantId]
        val session = entity.sessionId?.let { lookup.sessions[it] }
        val warnings = FollowUpValidationEngine.computeAdministrativeWarnings(entity, refDate)
        return FollowUpRecordSummary(
            followUpId = entity.followUpId,
            participantId = entity.participantId,
            participantCode = participant?.participantCode ?: "-",
            participantName = participant?.fullName ?: "Peserta Posyandu",
            participantCategory = entity.participantCategory,
            participantCategoryLabel = FollowUpLabelHelper.participantCategoryLabel(entity.participantCategory),
            visitId = entity.visitId,
            sessionId = entity.sessionId,
            sessionCode = session?.sessionCode,
            sessionTitle = session?.title,
            sessionDate = session?.sessionDate,
            sourceType = entity.sourceType,
            sourceTypeLabel = DatabaseConstants.FollowUpSourceType.displayLabel(entity.sourceType),
            sourceRecordId = entity.sourceRecordId,
            sourceMeasurementGroupId = entity.sourceMeasurementGroupId,
            sourceExaminationId = entity.sourceExaminationId,
            sourceServiceId = entity.sourceServiceId,
            sourceSummaryText = null,
            categoryId = entity.categoryId,
            categoryCode = entity.categoryCode,
            categoryName = entity.categoryName,
            activityType = entity.activityType,
            activityTypeLabel = DatabaseConstants.FollowUpActivityType.displayLabel(entity.activityType),
            reason = entity.reason,
            description = entity.description,
            priority = entity.priority,
            priorityLabel = DatabaseConstants.FollowUpPriority.displayLabel(entity.priority),
            createdDate = entity.createdDate,
            plannedDate = entity.plannedDate,
            assignedToUserId = entity.assignedToUserId,
            assignedToName = entity.assignedToUserId?.let { lookup.users[it]?.fullName ?: it },
            assignedByUserId = entity.assignedByUserId,
            assignedAt = entity.assignedAt,
            status = entity.status,
            statusLabel = DatabaseConstants.FollowUpStatus.displayLabel(entity.status),
            notes = entity.notes,
            executionStatus = entity.executionStatus,
            executedAt = entity.executedAt,
            executedByUserId = entity.executedByUserId,
            executedByName = entity.executedByUserId?.let { lookup.users[it]?.fullName ?: it },
            executionNotes = entity.executionNotes,
            declinedReason = entity.declinedReason,
            cancellationReason = entity.cancellationReason,
            cancelledAt = entity.cancelledAt,
            cancelledByUserId = entity.cancelledByUserId,
            cancelledByName = entity.cancelledByUserId?.let { lookup.users[it]?.fullName ?: it },
            completedAt = entity.completedAt,
            completedByUserId = entity.completedByUserId,
            completedByName = entity.completedByUserId?.let { lookup.users[it]?.fullName ?: it },
            completionResult = entity.completionResult,
            warnings = warnings,
            linkedReferralsCount = lookup.referralsByFollowUp[entity.followUpId] ?: 0,
            recordedDeviceId = entity.recordedDeviceId,
            deviceName = entity.recordedDeviceId?.let { lookup.deviceNames[it] ?: it },
            createdByUserId = entity.createdByUserId,
            createdByName = entity.createdByUserId?.let { lookup.users[it]?.fullName ?: it },
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
            version = entity.version,
        )
    }

    private fun toReferralRecordSummary(
        entity: ReferralEntity,
        lookup: LookupCache,
    ): ReferralRecordSummary {
        val participant = lookup.participants[entity.participantId]
        val session = entity.sessionId?.let { lookup.sessions[it] }
        return ReferralRecordSummary(
            referralId = entity.referralId,
            followUpId = entity.followUpId,
            participantId = entity.participantId,
            participantCode = participant?.participantCode ?: "-",
            participantName = participant?.fullName ?: "Peserta Posyandu",
            participantCategory = entity.participantCategory,
            participantCategoryLabel = FollowUpLabelHelper.participantCategoryLabel(entity.participantCategory),
            visitId = entity.visitId,
            sessionId = entity.sessionId,
            sessionCode = session?.sessionCode,
            sessionTitle = session?.title,
            sessionDate = session?.sessionDate,
            sourceExaminationId = entity.sourceExaminationId,
            sourceServiceId = entity.sourceServiceId,
            referralReason = entity.referralReason,
            basisFindings = entity.basisFindings,
            recommendingOfficerUserId = entity.recommendingOfficerUserId,
            recommendingOfficerName = entity.recommendingOfficerName
                ?: entity.recommendingOfficerUserId?.let { lookup.users[it]?.fullName ?: it },
            destinationFacility = entity.destinationFacility,
            referralDate = entity.referralDate,
            documentNumber = entity.documentNumber,
            documentNotes = entity.documentNotes,
            status = entity.status,
            statusLabel = DatabaseConstants.FollowUpReferralStatus.displayLabel(entity.status),
            approvedByUserId = entity.approvedByUserId,
            approvedByName = entity.approvedByName
                ?: entity.approvedByUserId?.let { lookup.users[it]?.fullName ?: it },
            approvedAt = entity.approvedAt,
            approvalNote = entity.approvalNote,
            resultNotes = entity.resultNotes,
            completedAt = entity.completedAt,
            completedByUserId = entity.completedByUserId,
            completedByName = entity.completedByUserId?.let { lookup.users[it]?.fullName ?: it },
            cancellationReason = entity.cancellationReason,
            cancelledAt = entity.cancelledAt,
            cancelledByUserId = entity.cancelledByUserId,
            cancelledByName = entity.cancelledByUserId?.let { lookup.users[it]?.fullName ?: it },
            recordedDeviceId = entity.recordedDeviceId,
            deviceName = entity.recordedDeviceId?.let { lookup.deviceNames[it] ?: it },
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
            version = entity.version,
        )
    }

    private fun toHistoryEntry(
        entity: FollowUpHistoryEntity,
        lookup: LookupCache,
    ): FollowUpHistoryEntry {
        return FollowUpHistoryEntry(
            historyId = entity.historyId,
            followUpId = entity.followUpId,
            participantId = entity.participantId,
            actionType = entity.actionType,
            fromStatus = entity.fromStatus,
            toStatus = entity.toStatus,
            summary = entity.summary,
            detailNote = entity.detailNote,
            actorUserId = entity.actorUserId,
            actorName = entity.actorNameSnapshot ?: entity.actorUserId?.let { lookup.users[it]?.fullName ?: it },
            actorDeviceId = entity.actorDeviceId,
            occurredAt = entity.occurredAt,
        )
    }

    private fun addDaysIso(dateIso: String, days: Int): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
        val date = sdf.parse(dateIso) ?: return dateIso
        val cal = java.util.Calendar.getInstance(Locale.US).apply {
            time = date
            add(java.util.Calendar.DAY_OF_MONTH, days)
        }
        return sdf.format(cal.time)
    }
}
