package com.example.core.sync

import androidx.room.withTransaction
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserSessionValidationOutcome
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.PairingDeviceStatus
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.ConflictFieldDetailEntity
import com.example.data.local.host.entity.ConflictRecordEntity
import com.example.data.local.host.entity.ConflictResolutionHistoryEntity
import com.example.data.local.host.entity.ExaminationEntity
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.FollowUpHistoryEntity
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ServiceEntity
import org.json.JSONObject

sealed class ConflictQueryOutcome<out T> {
    data class Success<T>(val data: T) : ConflictQueryOutcome<T>()
    data class AuthRejected(
        val httpStatusCode: Int,
        val errorCode: String,
        val safeMessage: String,
    ) : ConflictQueryOutcome<Nothing>()

    data class NotFound(
        val errorCode: String,
        val safeMessage: String,
    ) : ConflictQueryOutcome<Nothing>()

    data class Failed(
        val errorCode: String,
        val safeMessage: String,
    ) : ConflictQueryOutcome<Nothing>()
}

private class ConflictResolveAbortException(
    val errorCode: String,
    override val message: String,
    val httpStatusCode: Int = 409,
) : RuntimeException(message)

/**
 * Layanan penyelesaian konflik sinkronisasi yang berjalan di sisi Host (Tahap 8D).
 *
 * Seluruh penyelesaian berjalan di dalam transaksi Room (`withTransaction`), memeriksa RBAC live
 * dari database Host, memverifikasi `currentEntityVersion == conflict.currentHostVersion`,
 * mencegah overwrite data historis/klinis tanpa catatan koreksi resmi, dan menulis audit trail lengkap.
 */
class HostConflictResolutionService(
    private val databaseController: HostDatabaseController,
    private val userAuthManager: UserAuthAccountManager,
    private val pairingManager: HostPairingManager? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    suspend fun listConflicts(
        userSessionToken: String?,
        authenticatedDeviceId: String? = null,
        statusFilter: String? = null,
        conflictTypeFilter: String? = null,
    ): ConflictQueryOutcome<ConflictListResponse> {
        val session = validateAccess(
            userSessionToken = userSessionToken,
            authenticatedDeviceId = authenticatedDeviceId,
            requiredPermission = PosMawarPermission.CONFLICTS_VIEW.code,
            actionTarget = "CONFLICTS_LIST",
        )
        if (session is ConflictQueryOutcome.AuthRejected) return session
        val valid = (session as ConflictQueryOutcome.Success).data

        val db = databaseController.hostDatabase
        val all = db.conflictDao().getAllConflicts(limit = 300)
        val normalizedStatus = statusFilter?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != "ALL" }
        val normalizedType = conflictTypeFilter?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != "ALL" }
        val filtered = all.filter { row ->
            (normalizedStatus == null || row.conflictStatus.equals(normalizedStatus, ignoreCase = true)) &&
                (normalizedType == null || row.conflictType.equals(normalizedType, ignoreCase = true))
        }
        val unresolvedCount = all.count { DatabaseConstants.ConflictStatus.isUnresolved(it.conflictStatus) }
        return ConflictQueryOutcome.Success(
            ConflictListResponse(
                conflicts = filtered.map { it.toSummaryDto() },
                unresolvedCount = unresolvedCount,
                generatedAtHost = clock(),
            ),
        )
    }

    suspend fun getConflictDetail(
        userSessionToken: String?,
        conflictId: String,
        authenticatedDeviceId: String? = null,
        markUnderReview: Boolean = false,
    ): ConflictQueryOutcome<ConflictDetailDto> {
        val perm = if (markUnderReview) PosMawarPermission.CONFLICTS_REVIEW.code else PosMawarPermission.CONFLICTS_VIEW.code
        val session = validateAccess(
            userSessionToken = userSessionToken,
            authenticatedDeviceId = authenticatedDeviceId,
            requiredPermission = perm,
            actionTarget = "CONFLICT_DETAIL:$conflictId",
        )
        if (session is ConflictQueryOutcome.AuthRejected) return session
        val valid = (session as ConflictQueryOutcome.Success).data

        val db = databaseController.hostDatabase
        val conflictDao = db.conflictDao()
        val now = clock()

        val record = db.withTransaction {
            val existing = conflictDao.getConflictById(conflictId)
                ?: return@withTransaction null
            if (markUnderReview && existing.conflictStatus == DatabaseConstants.ConflictStatus.OPEN) {
                val reviewed = existing.copy(
                    conflictStatus = DatabaseConstants.ConflictStatus.UNDER_REVIEW,
                    reviewedByUserId = valid.user.userId,
                    reviewedAt = now,
                    updatedAt = now,
                )
                conflictDao.updateConflictRecord(reviewed)
                conflictDao.insertResolutionHistory(
                    ConflictResolutionHistoryEntity(
                        historyId = IdGenerator.newPermanentId("chist"),
                        conflictId = existing.conflictId,
                        action = "REVIEW_STARTED",
                        previousStatus = DatabaseConstants.ConflictStatus.OPEN,
                        newStatus = DatabaseConstants.ConflictStatus.UNDER_REVIEW,
                        strategy = null,
                        actorUserId = valid.user.userId,
                        actorDeviceId = authenticatedDeviceId,
                        note = "Peninjauan konflik dimulai oleh ${valid.user.fullName}.",
                        createdAt = now,
                    ),
                )
                reviewed
            } else {
                existing
            }
        } ?: return ConflictQueryOutcome.NotFound(
            errorCode = "CONFLICT_NOT_FOUND",
            safeMessage = "Catatan konflik '$conflictId' tidak ditemukan.",
        )

        val details = conflictDao.getFieldDetailsForConflict(conflictId).map { it.toDto() }
        val history = conflictDao.getHistoryForConflict(conflictId).map { it.toDto() }
        return ConflictQueryOutcome.Success(
            ConflictDetailDto(
                summary = record.toSummaryDto(),
                baseSnapshotJson = record.baseSnapshotJson,
                hostSnapshotJson = record.hostSnapshotJson,
                clientSnapshotJson = record.clientSnapshotJson,
                mergedSnapshotJson = record.mergedSnapshotJson,
                fieldDetails = details,
                history = history,
            ),
        )
    }

    suspend fun resolveConflict(
        userSessionToken: String?,
        conflictId: String,
        request: ResolveConflictRequest,
        authenticatedDeviceId: String? = null,
    ): ConflictQueryOutcome<ResolveConflictResult> {
        val strategy = request.strategy.trim().uppercase()
        if (!DatabaseConstants.ConflictResolutionStrategy.isValid(strategy)) {
            return ConflictQueryOutcome.Failed(
                errorCode = "INVALID_RESOLUTION_STRATEGY",
                safeMessage = "Strategi penyelesaian '${request.strategy}' tidak valid.",
            )
        }

        val initialPerm = if (strategy == DatabaseConstants.ConflictResolutionStrategy.DEFER_RESOLUTION) {
            PosMawarPermission.CONFLICTS_REVIEW.code
        } else {
            PosMawarPermission.CONFLICTS_RESOLVE.code
        }
        val sessionOutcome = validateAccess(
            userSessionToken = userSessionToken,
            authenticatedDeviceId = authenticatedDeviceId,
            requiredPermission = initialPerm,
            actionTarget = "CONFLICT_RESOLVE:$conflictId:$strategy",
        )
        if (sessionOutcome is ConflictQueryOutcome.AuthRejected) return sessionOutcome
        val validSession = (sessionOutcome as ConflictQueryOutcome.Success).data

        val db = databaseController.hostDatabase
        val conflictDao = db.conflictDao()
        val now = clock()

        return try {
            db.withTransaction<ConflictQueryOutcome<ResolveConflictResult>> {
                val conflict = conflictDao.getConflictById(conflictId)
                    ?: throw ConflictResolveAbortException(
                        errorCode = "CONFLICT_NOT_FOUND",
                        message = "Data konflik tidak ditemukan.",
                        httpStatusCode = 404,
                    )

                if (DatabaseConstants.ConflictStatus.isTerminal(conflict.conflictStatus)) {
                    throw ConflictResolveAbortException(
                        errorCode = "CONFLICT_ALREADY_RESOLVED",
                        message = "Konflik sudah berstatus akhir (${conflict.conflictStatus}) dan tidak dapat diubah ulang.",
                        httpStatusCode = 409,
                    )
                }

                // Cek RBAC domain khusus (klinis / rujukan / accept_client / create_correction)
                enforceDomainAndStrategyPermissions(
                    validSession = validSession,
                    conflict = conflict,
                    strategy = strategy,
                    actorDeviceId = authenticatedDeviceId,
                )

                // Cek kebijakan domain (non-LWW, larangan overwrite historis/klinis)
                val (policyAllowed, policyReason) = ConflictPolicyRegistry.isStrategyAllowedForConflict(
                    entityType = conflict.entityType,
                    conflictType = conflict.conflictType,
                    strategy = strategy,
                    autoMergeEligible = conflict.autoMergeEligible,
                )
                if (!policyAllowed) {
                    throw ConflictResolveAbortException(
                        errorCode = "RESOLUTION_POLICY_BLOCKED",
                        message = policyReason ?: "Strategi tidak diizinkan oleh aturan domain.",
                        httpStatusCode = 422,
                    )
                }

                if (request.expectedHostVersion != null && request.expectedHostVersion != conflict.currentHostVersion) {
                    throw ConflictResolveAbortException(
                        errorCode = "HOST_VERSION_MISMATCH",
                        message = "Versi Host pada layar (${request.expectedHostVersion}) sudah tertinggal dari versi konflik (${conflict.currentHostVersion}). Muat ulang detail konflik.",
                        httpStatusCode = 409,
                    )
                }

                val liveVersion = readLiveEntityVersion(db, conflict.entityType, conflict.entityId)
                if (liveVersion != null &&
                    liveVersion != conflict.currentHostVersion &&
                    strategy != DatabaseConstants.ConflictResolutionStrategy.DEFER_RESOLUTION &&
                    strategy != DatabaseConstants.ConflictResolutionStrategy.REJECT_MUTATION
                ) {
                    val refreshed = conflict.copy(
                        currentHostVersion = liveVersion,
                        conflictStatus = DatabaseConstants.ConflictStatus.UNDER_REVIEW,
                        updatedAt = now,
                    )
                    conflictDao.updateConflictRecord(refreshed)
                    conflictDao.insertResolutionHistory(
                        ConflictResolutionHistoryEntity(
                            historyId = IdGenerator.newPermanentId("chist"),
                            conflictId = conflict.conflictId,
                            action = "CONCURRENT_HOST_CHANGE_DETECTED",
                            previousStatus = conflict.conflictStatus,
                            newStatus = DatabaseConstants.ConflictStatus.UNDER_REVIEW,
                            strategy = null,
                            actorUserId = validSession.user.userId,
                            actorDeviceId = authenticatedDeviceId,
                            note = "Data di Host telah berubah dari v${conflict.currentHostVersion} ke v$liveVersion sebelum resolusi selesai; tinjauan ulang diwajibkan.",
                            createdAt = now,
                        ),
                    )
                    return@withTransaction ConflictQueryOutcome.Failed(
                        errorCode = "CONCURRENT_HOST_MODIFICATION",
                        safeMessage = "Data resmi di Host berubah lagi menjadi v$liveVersion saat konflik sedang ditinjau. Silakan tinjau ulang sebelum menyimpan keputusan.",
                    )
                }

                val existingFields = conflictDao.getFieldDetailsForConflict(conflictId)
                val cleanNote = SafeSyncLogSanitizer.sanitizeMessage(
                    request.resolutionNote.ifBlank {
                        DatabaseConstants.ConflictResolutionStrategy.displayLabel(strategy)
                    },
                )

                var nextStatus = DatabaseConstants.ConflictStatus.RESOLVED
                var newHostVersion: Long? = liveVersion ?: conflict.currentHostVersion
                var correctionId: String? = null
                var auditAction = DatabaseConstants.AuditAction.CONFLICT_RESOLVED
                var updatedFields: List<ConflictFieldDetailEntity> = existingFields
                var mergedSnapshotOut: String? = conflict.mergedSnapshotJson

                when (strategy) {
                    DatabaseConstants.ConflictResolutionStrategy.DEFER_RESOLUTION -> {
                        nextStatus = DatabaseConstants.ConflictStatus.DEFERRED
                        auditAction = DatabaseConstants.AuditAction.CONFLICT_DEFERRED
                    }

                    DatabaseConstants.ConflictResolutionStrategy.REJECT_MUTATION -> {
                        nextStatus = DatabaseConstants.ConflictStatus.REJECTED
                        auditAction = DatabaseConstants.AuditAction.CONFLICT_REJECTED
                    }

                    DatabaseConstants.ConflictResolutionStrategy.ACCEPT_HOST_VERSION -> {
                        nextStatus = DatabaseConstants.ConflictStatus.RESOLVED
                        auditAction = DatabaseConstants.AuditAction.CONFLICT_RESOLVED
                        updatedFields = existingFields.map { f ->
                            f.copy(
                                resolvedValue = f.hostValue,
                                fieldStatus = DatabaseConstants.ConflictFieldStatus.CHOSEN_HOST,
                                chosenSource = "HOST",
                            )
                        }
                    }

                    DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE -> {
                        nextStatus = DatabaseConstants.ConflictStatus.AUTO_MERGED
                        auditAction = DatabaseConstants.AuditAction.CONFLICT_AUTO_MERGED
                        val values = existingFields.associate { f ->
                            val picked = if (f.fieldStatus == DatabaseConstants.ConflictFieldStatus.CLIENT_ONLY) f.clientValue else f.hostValue
                            f.fieldName to picked
                        }
                        val (ver, snap) = applyNonHistoricalEntityValues(
                            db = db,
                            entityType = conflict.entityType,
                            entityId = conflict.entityId,
                            valuesByField = values,
                            actorUserId = validSession.user.userId,
                            actorDeviceId = authenticatedDeviceId,
                            now = now,
                        )
                        newHostVersion = ver
                        mergedSnapshotOut = snap
                        updatedFields = existingFields.map { f ->
                            val isClientOnly = f.fieldStatus == DatabaseConstants.ConflictFieldStatus.CLIENT_ONLY
                            f.copy(
                                resolvedValue = if (isClientOnly) f.clientValue else f.hostValue,
                                fieldStatus = if (isClientOnly) DatabaseConstants.ConflictFieldStatus.AUTO_MERGED else DatabaseConstants.ConflictFieldStatus.CHOSEN_HOST,
                                chosenSource = if (isClientOnly) "CLIENT_AUTO_MERGE" else "HOST",
                            )
                        }
                    }

                    DatabaseConstants.ConflictResolutionStrategy.ACCEPT_CLIENT_CHANGE -> {
                        val values = mutableMapOf<String, String?>()
                        existingFields.forEach { f ->
                            if (f.clientValue != null && !f.isSensitive) {
                                values[f.fieldName] = f.clientValue
                            }
                        }
                        if (values.isEmpty() && !conflict.clientSnapshotJson.isNullOrBlank()) {
                            val clientObj = runCatching { JSONObject(conflict.clientSnapshotJson) }.getOrNull()
                            clientObj?.keys()?.forEach { k ->
                                if (!clientObj.isNull(k)) {
                                    values[k] = clientObj.optString(k, "").trim()
                                }
                            }
                        }
                        val (ver, snap) = applyNonHistoricalEntityValues(
                            db = db,
                            entityType = conflict.entityType,
                            entityId = conflict.entityId,
                            valuesByField = values,
                            actorUserId = validSession.user.userId,
                            actorDeviceId = authenticatedDeviceId,
                            now = now,
                        )
                        newHostVersion = ver
                        mergedSnapshotOut = snap
                        updatedFields = existingFields.map { f ->
                            val hasClientVal = values.containsKey(f.fieldName)
                            f.copy(
                                resolvedValue = if (hasClientVal) values[f.fieldName] else f.hostValue,
                                fieldStatus = if (hasClientVal) DatabaseConstants.ConflictFieldStatus.CHOSEN_CLIENT else DatabaseConstants.ConflictFieldStatus.CHOSEN_HOST,
                                chosenSource = if (hasClientVal) "CLIENT" else "HOST",
                            )
                        }
                    }

                    DatabaseConstants.ConflictResolutionStrategy.MANUAL_RESOLUTION -> {
                        val rule = ConflictPolicyRegistry.ruleFor(conflict.entityType)
                        val editableSet = rule.fieldSpecs.filter { it.editableOnManualResolution }.map { it.fieldName }.toSet()
                        val resolvedMap = mutableMapOf<String, String?>()
                        val newFieldEntities = mutableListOf<ConflictFieldDetailEntity>()

                        for (field in existingFields) {
                            val choice = request.manualFieldChoices[field.fieldName]?.trim()?.uppercase()
                            val manualVal = request.manualFieldValues[field.fieldName]
                            when {
                                field.fieldName !in editableSet || field.isSensitive -> {
                                    if (choice == "CLIENT" || choice == "MANUAL" || request.manualFieldValues.containsKey(field.fieldName)) {
                                        throw ConflictResolveAbortException(
                                            errorCode = "PROTECTED_FIELD_UNEDITABLE",
                                            message = "Kolom '${field.fieldLabel}' bersifat sensitif/terkunci dan tidak boleh diubah lewat resolusi konflik.",
                                            httpStatusCode = 422,
                                        )
                                    }
                                    newFieldEntities += field.copy(
                                        resolvedValue = field.hostValue,
                                        fieldStatus = DatabaseConstants.ConflictFieldStatus.CHOSEN_HOST,
                                        chosenSource = "HOST",
                                    )
                                }
                                choice == "MANUAL" -> {
                                    val cleanManual = SafeSyncLogSanitizer.sanitizeMessage(manualVal)
                                    resolvedMap[field.fieldName] = cleanManual
                                    newFieldEntities += field.copy(
                                        resolvedValue = cleanManual,
                                        fieldStatus = DatabaseConstants.ConflictFieldStatus.MANUAL_VALUE,
                                        chosenSource = "MANUAL",
                                    )
                                }
                                choice == "CLIENT" -> {
                                    resolvedMap[field.fieldName] = field.clientValue
                                    newFieldEntities += field.copy(
                                        resolvedValue = field.clientValue,
                                        fieldStatus = DatabaseConstants.ConflictFieldStatus.CHOSEN_CLIENT,
                                        chosenSource = "CLIENT",
                                    )
                                }
                                else -> {
                                    resolvedMap[field.fieldName] = field.hostValue
                                    newFieldEntities += field.copy(
                                        resolvedValue = field.hostValue,
                                        fieldStatus = DatabaseConstants.ConflictFieldStatus.CHOSEN_HOST,
                                        chosenSource = "HOST",
                                    )
                                }
                            }
                        }

                        // Pastikan lockstep group tidak memilih kombinasi HOST & CLIENT yang terbelah dalam satu grup
                        for (groupName in rule.lockstepGroups) {
                            val groupFields = newFieldEntities.filter { it.fieldGroup == groupName }
                            val sources = groupFields.mapNotNull { it.chosenSource }.toSet()
                            if ("HOST" in sources && "CLIENT" in sources) {
                                throw ConflictResolveAbortException(
                                    errorCode = "LOCKSTEP_GROUP_SPLIT_FORBIDDEN",
                                    message = "Kolom dalam kelompok '$groupName' (mis. alamat/RT/RW atau nama/hubungan wali) harus dipilih dari sumber yang konsisten (semua Host atau semua Client).",
                                    httpStatusCode = 422,
                                )
                            }
                        }

                        val (ver, snap) = applyNonHistoricalEntityValues(
                            db = db,
                            entityType = conflict.entityType,
                            entityId = conflict.entityId,
                            valuesByField = resolvedMap,
                            actorUserId = validSession.user.userId,
                            actorDeviceId = authenticatedDeviceId,
                            now = now,
                        )
                        newHostVersion = ver
                        mergedSnapshotOut = snap
                        updatedFields = newFieldEntities
                    }

                    DatabaseConstants.ConflictResolutionStrategy.CREATE_CORRECTION -> {
                        val correctionReason = SafeSyncLogSanitizer.sanitizeMessage(
                            request.correctionNote?.takeIf { it.isNotBlank() } ?: cleanNote,
                        )
                        val created = createOfficialCorrectionRecord(
                            db = db,
                            conflict = conflict,
                            correctionReason = correctionReason,
                            actorUserId = validSession.user.userId,
                            actorDeviceId = authenticatedDeviceId,
                            now = now,
                        )
                        correctionId = created.first
                        newHostVersion = created.second
                        auditAction = DatabaseConstants.AuditAction.CONFLICT_CORRECTION_CREATED
                        updatedFields = existingFields.map { f ->
                            f.copy(
                                resolvedValue = f.hostValue,
                                fieldStatus = DatabaseConstants.ConflictFieldStatus.CHOSEN_HOST,
                                chosenSource = "HOST_ORIGINAL_WITH_CORRECTION",
                            )
                        }
                    }
                }

                if (updatedFields.isNotEmpty()) {
                    conflictDao.updateFieldDetails(updatedFields)
                }

                val resolvedRecord = conflict.copy(
                    conflictStatus = nextStatus,
                    resolutionStrategy = strategy,
                    resolutionNote = cleanNote,
                    correctionEntityId = correctionId ?: conflict.correctionEntityId,
                    mergedSnapshotJson = mergedSnapshotOut,
                    resolvedByUserId = if (DatabaseConstants.ConflictStatus.isTerminal(nextStatus)) validSession.user.userId else conflict.resolvedByUserId,
                    resolvedAt = if (DatabaseConstants.ConflictStatus.isTerminal(nextStatus)) now else conflict.resolvedAt,
                    reviewedByUserId = conflict.reviewedByUserId ?: validSession.user.userId,
                    reviewedAt = conflict.reviewedAt ?: now,
                    updatedAt = now,
                )
                conflictDao.updateConflictRecord(resolvedRecord)

                val historyNote = if (correctionId != null) {
                    "$cleanNote (Catatan koreksi: $correctionId)"
                } else {
                    cleanNote
                }
                conflictDao.insertResolutionHistory(
                    ConflictResolutionHistoryEntity(
                        historyId = IdGenerator.newPermanentId("chist"),
                        conflictId = conflict.conflictId,
                        action = auditAction,
                        previousStatus = conflict.conflictStatus,
                        newStatus = nextStatus,
                        strategy = strategy,
                        actorUserId = validSession.user.userId,
                        actorDeviceId = authenticatedDeviceId,
                        note = historyNote,
                        createdAt = now,
                    ),
                )
                db.syncSecurityDao().insertAuditLog(
                    AuditLogEntity(
                        auditId = IdGenerator.newPermanentId("aud"),
                        tableName = "conflict_records",
                        recordId = conflict.conflictId,
                        action = auditAction,
                        actorUserId = validSession.user.userId,
                        actorDeviceId = authenticatedDeviceId,
                        summary = "Resolusi konflik ${conflict.entityType}/${conflict.entityId} [$strategy -> $nextStatus]: $historyNote",
                        previousVersion = conflict.currentHostVersion,
                        newVersion = newHostVersion,
                        createdAt = now,
                    ),
                )

                val fullHistory = conflictDao.getHistoryForConflict(conflict.conflictId).map { it.toDto() }
                ConflictQueryOutcome.Success(
                    ResolveConflictResult(
                        success = true,
                        conflictId = resolvedRecord.conflictId,
                        conflictStatus = resolvedRecord.conflictStatus,
                        resolutionStrategy = strategy,
                        newHostVersion = newHostVersion,
                        correctionEntityId = correctionId,
                        safeMessage = "Konflik berhasil ditindaklanjuti (${DatabaseConstants.ConflictResolutionStrategy.displayLabel(strategy)}).",
                        detail = ConflictDetailDto(
                            summary = resolvedRecord.toSummaryDto(),
                            baseSnapshotJson = resolvedRecord.baseSnapshotJson,
                            hostSnapshotJson = resolvedRecord.hostSnapshotJson,
                            clientSnapshotJson = resolvedRecord.clientSnapshotJson,
                            mergedSnapshotJson = resolvedRecord.mergedSnapshotJson,
                            fieldDetails = updatedFields.map { it.toDto() },
                            history = fullHistory,
                        ),
                    ),
                )
            }
        } catch (abort: ConflictResolveAbortException) {
            if (abort.httpStatusCode == 403) {
                ConflictQueryOutcome.AuthRejected(403, abort.errorCode, abort.message)
            } else {
                ConflictQueryOutcome.Failed(abort.errorCode, abort.message)
            }
        } catch (ex: Throwable) {
            ConflictQueryOutcome.Failed(
                errorCode = "CONFLICT_RESOLUTION_ERROR",
                safeMessage = SafeSyncLogSanitizer.sanitizeMessage(
                    ex.message ?: "Gagal menyelesaikan konflik secara atomik.",
                ),
            )
        }
    }

    private suspend fun enforceDomainAndStrategyPermissions(
        validSession: UserSessionValidationOutcome.Valid,
        conflict: ConflictRecordEntity,
        strategy: String,
        actorDeviceId: String?,
    ) {
        val perms = validSession.permissions
        val requiredList = mutableListOf<String>()

        if (strategy != DatabaseConstants.ConflictResolutionStrategy.DEFER_RESOLUTION) {
            requiredList += PosMawarPermission.CONFLICTS_RESOLVE.code
        }
        if (strategy == DatabaseConstants.ConflictResolutionStrategy.ACCEPT_CLIENT_CHANGE) {
            requiredList += PosMawarPermission.CONFLICTS_ACCEPT_CLIENT.code
        }
        if (strategy == DatabaseConstants.ConflictResolutionStrategy.CREATE_CORRECTION) {
            requiredList += PosMawarPermission.CONFLICTS_CREATE_CORRECTION.code
        }
        if (ConflictPolicyRegistry.isClinicalEntity(conflict.entityType) ||
            conflict.conflictType == DatabaseConstants.ConflictType.HISTORICAL_DATA_CONFLICT
        ) {
            requiredList += PosMawarPermission.CONFLICTS_RESOLVE_CLINICAL.code
        }
        if (ConflictPolicyRegistry.isReferralOrClosedDomainEntity(conflict.entityType)) {
            requiredList += PosMawarPermission.CONFLICTS_RESOLVE_REFERRAL.code
        }

        for (permCode in requiredList.distinct()) {
            if (!perms.hasPermission(permCode)) {
                userAuthManager.logUnauthorizedAccessAttempt(
                    actorUserId = validSession.user.userId,
                    actorDeviceId = actorDeviceId,
                    actionTarget = "CONFLICT_RESOLVE:${conflict.entityType}:$strategy",
                    reason = "Izin '$permCode' diperlukan untuk menyelesaikan konflik domain ${conflict.entityType}.",
                )
                throw ConflictResolveAbortException(
                    errorCode = "PERMISSION_DENIED",
                    message = "Akun (${validSession.permissions.roleDisplayName}) tidak memiliki izin '$permCode' untuk menyelesaikan konflik ini.",
                    httpStatusCode = 403,
                )
            }
        }
    }

    private suspend fun readLiveEntityVersion(
        db: PosMawarHostDatabase,
        entityType: String,
        entityId: String,
    ): Long? {
        return when (ConflictPolicyRegistry.normalizeEntityType(entityType)) {
            DatabaseConstants.InboundSyncEntityType.FAMILY ->
                db.identityDao().getFamilyByIdIncludingDeleted(entityId)?.version
            DatabaseConstants.InboundSyncEntityType.PARTICIPANT ->
                db.identityDao().getParticipantByIdIncludingDeleted(entityId)?.version
            DatabaseConstants.InboundSyncEntityType.SESSION ->
                db.activityDao().getActiveSessionById(entityId)?.version
            "VISIT" ->
                db.activityDao().getActiveVisitById(entityId)?.version
            "MEASUREMENT" ->
                db.examinationDao().getMeasurementById(entityId)?.version
            "EXAMINATION" ->
                db.examinationDao().getExaminationById(entityId)?.version
            "SERVICE" ->
                db.serviceDao().getServiceById(entityId)?.version
            "FOLLOW_UP" ->
                db.followUpDao().getFollowUpById(entityId)?.version
            "REFERRAL" ->
                db.followUpDao().getReferralById(entityId)?.version
            else -> null
        }
    }

    private suspend fun applyNonHistoricalEntityValues(
        db: PosMawarHostDatabase,
        entityType: String,
        entityId: String,
        valuesByField: Map<String, String?>,
        actorUserId: String,
        actorDeviceId: String?,
        now: Long,
    ): Pair<Long, String?> {
        return when (ConflictPolicyRegistry.normalizeEntityType(entityType)) {
            DatabaseConstants.InboundSyncEntityType.PARTICIPANT -> {
                val existing = db.identityDao().getParticipantByIdIncludingDeleted(entityId)
                    ?: throw ConflictResolveAbortException("ENTITY_NOT_FOUND", "Data peserta tidak ditemukan.", 404)
                if (existing.isDeleted) {
                    throw ConflictResolveAbortException("ENTITY_ARCHIVED", "Peserta berstatus diarsipkan sehingga tidak dapat ditimpa langsung.", 409)
                }
                val updated = existing.copy(
                    address = valuesByField["address"]?.takeIf { it.isNotBlank() } ?: existing.address,
                    guardianName = if (valuesByField.containsKey("guardianName")) valuesByField["guardianName"]?.takeIf { it.isNotBlank() } else existing.guardianName,
                    guardianRelationship = if (valuesByField.containsKey("guardianRelationship")) valuesByField["guardianRelationship"]?.takeIf { it.isNotBlank() } else existing.guardianRelationship,
                    registrationNote = if (valuesByField.containsKey("registrationNote")) valuesByField["registrationNote"]?.takeIf { it.isNotBlank() } else existing.registrationNote,
                    updatedAt = now,
                    updatedByUserId = actorUserId,
                    version = existing.version + 1L,
                )
                db.identityDao().updateParticipantSafe(updated)
                HostChangeJournalRecorder.recordParticipantChange(
                    db = db,
                    participant = updated,
                    operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                    actorUserId = actorUserId,
                    originDeviceId = actorDeviceId,
                    changedAt = now,
                )
                updated.version to HostChangeJournalRecorder.buildSanitizedParticipantPayload(updated).toString()
            }

            DatabaseConstants.InboundSyncEntityType.FAMILY -> {
                val existing = db.identityDao().getFamilyByIdIncludingDeleted(entityId)
                    ?: throw ConflictResolveAbortException("ENTITY_NOT_FOUND", "Data keluarga tidak ditemukan.", 404)
                if (existing.isDeleted) {
                    throw ConflictResolveAbortException("ENTITY_ARCHIVED", "Keluarga berstatus diarsipkan sehingga tidak dapat ditimpa langsung.", 409)
                }
                val updated = existing.copy(
                    address = valuesByField["address"]?.takeIf { it.isNotBlank() } ?: existing.address,
                    rt = if (valuesByField.containsKey("rt")) valuesByField["rt"]?.takeIf { it.isNotBlank() } else existing.rt,
                    rw = valuesByField["rw"]?.takeIf { it.isNotBlank() } ?: existing.rw,
                    village = valuesByField["village"]?.takeIf { it.isNotBlank() } ?: existing.village,
                    notes = if (valuesByField.containsKey("notes")) valuesByField["notes"]?.takeIf { it.isNotBlank() } else existing.notes,
                    updatedAt = now,
                    updatedByUserId = actorUserId,
                    version = existing.version + 1L,
                )
                db.identityDao().updateFamilySafe(updated)
                HostChangeJournalRecorder.recordFamilyChange(
                    db = db,
                    family = updated,
                    operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                    actorUserId = actorUserId,
                    originDeviceId = actorDeviceId,
                    changedAt = now,
                )
                updated.version to HostChangeJournalRecorder.buildSanitizedFamilyPayload(updated).toString()
            }

            else -> {
                throw ConflictResolveAbortException(
                    errorCode = "DIRECT_OVERWRITE_FORBIDDEN",
                    message = "Entitas $entityType tidak mendukung penulisan langsung lewat strategi ini.",
                    httpStatusCode = 422,
                )
            }
        }
    }

    private suspend fun createOfficialCorrectionRecord(
        db: PosMawarHostDatabase,
        conflict: ConflictRecordEntity,
        correctionReason: String,
        actorUserId: String,
        actorDeviceId: String?,
        now: Long,
    ): Pair<String, Long> {
        val canonical = ConflictPolicyRegistry.normalizeEntityType(conflict.entityType)
        return when (canonical) {
            "MEASUREMENT" -> {
                val original = db.examinationDao().getMeasurementById(conflict.entityId)
                if (original != null) {
                    val markedOriginal = original.copy(
                        recordStatus = DatabaseConstants.MeasurementRecordStatus.CORRECTED,
                        correctionReason = correctionReason,
                        correctedAt = now,
                        correctedByUserId = actorUserId,
                        updatedAt = now,
                        updatedByUserId = actorUserId,
                        version = original.version + 1L,
                    )
                    db.examinationDao().updateMeasurement(markedOriginal)

                    val newMeasurementId = IdGenerator.newPermanentId("meas_cor")
                    val clientObj = runCatching { JSONObject(conflict.clientSnapshotJson ?: "{}") }.getOrNull()
                    val newNotes = listOfNotNull(
                        original.notes?.takeIf { it.isNotBlank() },
                        "[Koreksi Konflik ${conflict.conflictId}] $correctionReason",
                    ).joinToString(" | ")
                    val replacement = MeasurementEntity(
                        measurementId = newMeasurementId,
                        visitId = original.visitId,
                        participantId = original.participantId,
                        measurementType = original.measurementType,
                        valueNumeric = original.valueNumeric,
                        valueText = original.valueText,
                        unit = original.unit,
                        recordedAt = now,
                        recordedByUserId = actorUserId,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actorUserId,
                        updatedByUserId = actorUserId,
                        version = 1L,
                        sessionId = original.sessionId,
                        measurementGroupId = original.measurementGroupId,
                        categoryAtMeasurement = original.categoryAtMeasurement,
                        deviceId = actorDeviceId,
                        measuredAt = original.measuredAt,
                        notes = newNotes,
                        recordStatus = DatabaseConstants.MeasurementRecordStatus.ACTIVE,
                        correctionReason = "Koreksi resmi dari ${original.measurementId}: $correctionReason",
                        correctedAt = now,
                        correctedByUserId = actorUserId,
                    )
                    db.examinationDao().insertMeasurement(replacement)
                    newMeasurementId to markedOriginal.version
                } else {
                    val corId = IdGenerator.newPermanentId("cor_meas")
                    corId to (conflict.currentHostVersion + 1L)
                }
            }

            "EXAMINATION" -> {
                val original = db.examinationDao().getExaminationById(conflict.entityId)
                if (original != null) {
                    val markedOriginal = original.copy(
                        recordStatus = DatabaseConstants.ExaminationRecordStatus.CORRECTED,
                        correctionReason = correctionReason,
                        correctedAt = now,
                        correctedByUserId = actorUserId,
                        updatedAt = now,
                        updatedByUserId = actorUserId,
                        version = original.version + 1L,
                    )
                    db.examinationDao().updateExamination(markedOriginal)

                    val newExamId = IdGenerator.newPermanentId("exam_cor")
                    val replacement = ExaminationEntity(
                        examinationId = newExamId,
                        visitId = original.visitId,
                        participantId = original.participantId,
                        examCategory = original.examCategory,
                        summaryNote = "[Koreksi Konflik] $correctionReason",
                        clinicalNote = original.clinicalNote,
                        examinedAt = now,
                        examinedByUserId = actorUserId,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actorUserId,
                        updatedByUserId = actorUserId,
                        version = 1L,
                        sessionId = original.sessionId,
                        categoryAtExamination = original.categoryAtExamination,
                        deviceId = actorDeviceId,
                        recordedAt = now,
                        recordedByUserId = actorUserId,
                        workflowStatus = original.workflowStatus,
                        recordStatus = DatabaseConstants.ExaminationRecordStatus.ACTIVE,
                        complaintStatus = original.complaintStatus,
                        complaintText = original.complaintText,
                        generalCondition = original.generalCondition,
                        visibleObservationNote = original.visibleObservationNote,
                        kaderAdminNote = original.kaderAdminNote,
                        categorySpecificJson = original.categorySpecificJson,
                        clinicalFinding = original.clinicalFinding,
                        professionalAssessment = original.professionalAssessment,
                        assessedAt = original.assessedAt,
                        assessedByUserId = original.assessedByUserId,
                        followUpStatus = original.followUpStatus,
                        followUpPlan = original.followUpPlan,
                        needsAttentionFlag = original.needsAttentionFlag,
                        dangerSignsJson = original.dangerSignsJson,
                        guidelineSourceName = original.guidelineSourceName,
                        guidelineVersion = original.guidelineVersion,
                        guidelineEffectiveDate = original.guidelineEffectiveDate,
                        referralStatus = original.referralStatus,
                        referralReason = original.referralReason,
                        referralDestination = original.referralDestination,
                        referredByUserId = original.referredByUserId,
                        referredAt = original.referredAt,
                        measurementGroupIdRef = original.measurementGroupIdRef,
                        correctionReason = "Koreksi resmi dari ${original.examinationId}: $correctionReason",
                        correctedAt = now,
                        correctedByUserId = actorUserId,
                    )
                    db.examinationDao().insertExamination(replacement)
                    newExamId to markedOriginal.version
                } else {
                    IdGenerator.newPermanentId("cor_exam") to (conflict.currentHostVersion + 1L)
                }
            }

            "SERVICE" -> {
                val original = db.serviceDao().getServiceById(conflict.entityId)
                if (original != null) {
                    val markedOriginal = original.copy(
                        recordStatus = DatabaseConstants.ServiceRecordStatus.CORRECTED,
                        correctionReason = correctionReason,
                        correctedAt = now,
                        correctedByUserId = actorUserId,
                        updatedAt = now,
                        updatedByUserId = actorUserId,
                        version = original.version + 1L,
                    )
                    db.serviceDao().updateService(markedOriginal)

                    val newServiceId = IdGenerator.newPermanentId("srv_cor")
                    val replacement = ServiceEntity(
                        serviceId = newServiceId,
                        visitId = original.visitId,
                        participantId = original.participantId,
                        serviceType = original.serviceType,
                        serviceStatus = original.serviceStatus,
                        providedAt = now,
                        providedByUserId = actorUserId,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actorUserId,
                        updatedByUserId = actorUserId,
                        version = 1L,
                        sessionId = original.sessionId,
                        categoryAtService = original.categoryAtService,
                        deviceId = actorDeviceId,
                        catalogItemId = original.catalogItemId,
                        serviceCode = original.serviceCode,
                        serviceName = original.serviceName,
                        serviceDescription = original.serviceDescription,
                        recordingKind = original.recordingKind,
                        providerNameSnapshot = original.providerNameSnapshot,
                        notes = "[Koreksi Konflik] $correctionReason",
                        recordStatus = DatabaseConstants.ServiceRecordStatus.ACTIVE,
                        correctionReason = "Koreksi resmi dari ${original.serviceId}: $correctionReason",
                        correctedAt = now,
                        correctedByUserId = actorUserId,
                    )
                    db.serviceDao().insertService(replacement)
                    newServiceId to markedOriginal.version
                } else {
                    IdGenerator.newPermanentId("cor_srv") to (conflict.currentHostVersion + 1L)
                }
            }

            "VISIT" -> {
                val visit = db.activityDao().getActiveVisitById(conflict.entityId)
                if (visit != null) {
                    val updated = visit.copy(
                        requiresCorrection = true,
                        lastCorrectedAt = now,
                        lastCorrectedByUserId = actorUserId,
                        lastCorrectionReason = correctionReason,
                        updatedAt = now,
                        updatedByUserId = actorUserId,
                        version = visit.version + 1L,
                    )
                    db.activityDao().updateVisitRaw(updated)
                    IdGenerator.newPermanentId("cor_vis") to updated.version
                } else {
                    IdGenerator.newPermanentId("cor_vis") to (conflict.currentHostVersion + 1L)
                }
            }

            "FOLLOW_UP" -> {
                val fu = db.followUpDao().getFollowUpById(conflict.entityId)
                val corId = IdGenerator.newPermanentId("cor_fu")
                if (fu != null) {
                    db.followUpDao().insertHistoryEntry(
                        FollowUpHistoryEntity(
                            historyId = IdGenerator.newPermanentId("fhist"),
                            followUpId = fu.followUpId,
                            participantId = fu.participantId,
                            actionType = DatabaseConstants.FollowUpHistoryAction.EDITED,
                            fromStatus = fu.status,
                            toStatus = fu.status,
                            summary = "Catatan Koreksi Konflik ($corId): $correctionReason",
                            detailNote = correctionReason,
                            actorUserId = actorUserId,
                            actorDeviceId = actorDeviceId,
                            occurredAt = now,
                        ),
                    )
                }
                corId to (fu?.version ?: conflict.currentHostVersion)
            }

            else -> {
                IdGenerator.newPermanentId("cor") to conflict.currentHostVersion
            }
        }
    }

    private suspend fun validateAccess(
        userSessionToken: String?,
        authenticatedDeviceId: String?,
        requiredPermission: String,
        actionTarget: String,
    ): ConflictQueryOutcome<UserSessionValidationOutcome.Valid> {
        if (!authenticatedDeviceId.isNullOrBlank() && pairingManager != null) {
            val device = pairingManager.getClientStatusSnapshot(authenticatedDeviceId)
            if (device == null || device.pairingStatus != PairingDeviceStatus.ACTIVE) {
                return ConflictQueryOutcome.AuthRejected(
                    httpStatusCode = 403,
                    errorCode = "DEVICE_NOT_ACTIVE",
                    safeMessage = "Perangkat Client tidak aktif atau telah dicabut oleh Host.",
                )
            }
        }
        val sessionRes = userAuthManager.validateSessionToken(
            rawSessionToken = userSessionToken,
            expectedDeviceId = authenticatedDeviceId,
            touchActivity = true,
        )
        if (sessionRes is UserSessionValidationOutcome.Invalid) {
            userAuthManager.logUnauthorizedAccessAttempt(
                actorUserId = null,
                actorDeviceId = authenticatedDeviceId,
                actionTarget = actionTarget,
                reason = "${sessionRes.errorCode}: ${sessionRes.message}",
            )
            return ConflictQueryOutcome.AuthRejected(
                httpStatusCode = sessionRes.httpStatusCode,
                errorCode = sessionRes.errorCode,
                safeMessage = SafeSyncLogSanitizer.sanitizeMessage(sessionRes.message),
            )
        }
        val valid = sessionRes as UserSessionValidationOutcome.Valid
        if (!valid.permissions.hasPermission(requiredPermission)) {
            userAuthManager.logUnauthorizedAccessAttempt(
                actorUserId = valid.user.userId,
                actorDeviceId = authenticatedDeviceId,
                actionTarget = actionTarget,
                reason = "Izin '$requiredPermission' diperlukan.",
            )
            return ConflictQueryOutcome.AuthRejected(
                httpStatusCode = 403,
                errorCode = "PERMISSION_DENIED",
                safeMessage = "Akun (${valid.permissions.roleDisplayName}) tidak memiliki izin '$requiredPermission'.",
            )
        }
        return ConflictQueryOutcome.Success(valid)
    }
}
