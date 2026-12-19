package com.example.core.sync

import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.ConflictFieldDetailEntity
import com.example.data.local.host.entity.ConflictRecordEntity
import com.example.data.local.host.entity.ConflictResolutionHistoryEntity
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.SyncLogEntity
import org.json.JSONObject

sealed class OutboundConflictEvaluation {
    data object ProceedNormalUpdate : OutboundConflictEvaluation()

    data class AutoMergedAndApplied(
        val conflictId: String,
        val newHostVersion: Long,
        val safeSummary: String,
    ) : OutboundConflictEvaluation()

    data class ConflictDetected(
        val conflictId: String,
        val conflictType: String,
        val conflictStatus: String,
        val currentHostVersion: Long,
        val reasonCode: String,
        val safeMessage: String,
    ) : OutboundConflictEvaluation()

    data class EntityNeverExisted(
        val reasonCode: String,
        val safeMessage: String,
    ) : OutboundConflictEvaluation()
}

/**
 * Mesin deteksi konflik berbasis aturan domain & analisis kolom di sisi Host (Tahap 8D).
 * Dipanggil di dalam transaksi Host (`withTransaction`) sehingga status konflik, detail kolom,
 * audit log, serta auto-merge aman selalu konsisten secara atomik.
 */
class HostConflictDetector(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    suspend fun evaluateParticipantDraftInTransaction(
        db: PosMawarHostDatabase,
        existing: ParticipantEntity?,
        item: OutboundMutationWireItem,
        authenticatedDeviceId: String,
        actorUserId: String,
        actorRoleCode: String?,
        canAutoMerge: Boolean,
        now: Long,
    ): OutboundConflictEvaluation {
        val entityId = item.entityId.trim()
        if (existing == null) {
            return OutboundConflictEvaluation.EntityNeverExisted(
                reasonCode = "ENTITY_NOT_FOUND",
                safeMessage = "Data peserta tidak ditemukan di Host.",
            )
        }

        val label = "${existing.participantCode} • ${existing.fullName}"

        // 1. Cek DELETE / ARCHIVE vs UPDATE
        if (existing.isDeleted) {
            val conflict = recordOrReuseConflictInTransaction(
                db = db,
                dedupKey = buildMutationDedupKey(item.mutationId, existing.version),
                mutationId = item.mutationId,
                idempotencyKey = item.idempotencyKey,
                entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                entityId = existing.participantId,
                entityDisplayLabel = label,
                operationType = item.operationType,
                conflictType = DatabaseConstants.ConflictType.UPDATE_DELETE_CONFLICT,
                severity = DatabaseConstants.ConflictSeverity.HIGH,
                clientBaseVersion = item.baseVersion,
                currentHostVersion = existing.version,
                sourceDeviceId = authenticatedDeviceId,
                sourceUserId = actorUserId,
                sourceRoleCode = actorRoleCode,
                safeSummary = "Peserta ($label) sudah diarsipkan di Host (v${existing.version}), sementara Client mengubah data dari v${item.baseVersion}.",
                reasonCode = DatabaseConstants.ConflictType.UPDATE_DELETE_CONFLICT,
                baseSnapshot = null,
                hostSnapshot = HostChangeJournalRecorder.buildSanitizedParticipantPayload(existing),
                clientSnapshot = sanitizeIncomingPayload(item.payload),
                mergedSnapshot = null,
                autoMergeEligible = false,
                fieldDetails = emptyList(),
                actorUserId = actorUserId,
                actorDeviceId = authenticatedDeviceId,
                now = now,
            )
            return OutboundConflictEvaluation.ConflictDetected(
                conflictId = conflict.conflictId,
                conflictType = conflict.conflictType,
                conflictStatus = conflict.conflictStatus,
                currentHostVersion = conflict.currentHostVersion,
                reasonCode = conflict.reasonCode,
                safeMessage = conflict.safeSummary,
            )
        }

        // 2. Cek DEPENDENCY_CONFLICT bila peserta terikat ke keluarga yang sudah diarsipkan / tidak valid
        val targetFamilyId = item.payload.optNullable("familyId") ?: existing.familyId
        if (!targetFamilyId.isNullOrBlank()) {
            val fam = db.identityDao().getFamilyByIdIncludingDeleted(targetFamilyId)
            if (fam == null || fam.isDeleted) {
                val conflict = recordOrReuseConflictInTransaction(
                    db = db,
                    dedupKey = buildMutationDedupKey(item.mutationId, existing.version),
                    mutationId = item.mutationId,
                    idempotencyKey = item.idempotencyKey,
                    entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                    entityId = existing.participantId,
                    entityDisplayLabel = label,
                    operationType = item.operationType,
                    conflictType = DatabaseConstants.ConflictType.DEPENDENCY_CONFLICT,
                    severity = DatabaseConstants.ConflictSeverity.HIGH,
                    clientBaseVersion = item.baseVersion,
                    currentHostVersion = existing.version,
                    sourceDeviceId = authenticatedDeviceId,
                    sourceUserId = actorUserId,
                    sourceRoleCode = actorRoleCode,
                    safeSummary = "Data keluarga rujukan ($targetFamilyId) tidak tersedia atau telah diarsipkan di Host.",
                    reasonCode = DatabaseConstants.ConflictType.DEPENDENCY_CONFLICT,
                    baseSnapshot = null,
                    hostSnapshot = HostChangeJournalRecorder.buildSanitizedParticipantPayload(existing),
                    clientSnapshot = sanitizeIncomingPayload(item.payload),
                    mergedSnapshot = null,
                    autoMergeEligible = false,
                    fieldDetails = emptyList(),
                    actorUserId = actorUserId,
                    actorDeviceId = authenticatedDeviceId,
                    now = now,
                )
                return OutboundConflictEvaluation.ConflictDetected(
                    conflictId = conflict.conflictId,
                    conflictType = conflict.conflictType,
                    conflictStatus = conflict.conflictStatus,
                    currentHostVersion = conflict.currentHostVersion,
                    reasonCode = conflict.reasonCode,
                    safeMessage = conflict.safeSummary,
                )
            }
        }

        // 3. Jika base_version cocok dengan versi Host saat ini, lanjutkan pembaruan normal
        if (existing.version == item.baseVersion) {
            return OutboundConflictEvaluation.ProceedNormalUpdate
        }

        // 4. Optimistic lock tidak cocok -> analisis field-level diff menggunakan base snapshot
        val hostSnapshot = HostChangeJournalRecorder.buildSanitizedParticipantPayload(existing)
        val clientSnapshot = sanitizeIncomingPayload(item.payload)
        val baseSnapshot = resolveBaseSnapshot(
            db = db,
            entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
            entityId = existing.participantId,
            baseVersion = item.baseVersion,
            clientPayload = item.payload,
        )

        val rule = ConflictPolicyRegistry.ruleFor(DatabaseConstants.InboundSyncEntityType.PARTICIPANT)
        val editableKeys = listOf("address", "guardianName", "guardianRelationship", "registrationNote")
        val analysis = analyzeFieldDiffs(
            conflictIdPlaceholder = "",
            rule = rule,
            candidateFieldNames = editableKeys,
            baseSnapshot = baseSnapshot,
            hostSnapshot = hostSnapshot,
            clientSnapshot = clientSnapshot,
        )

        // Jika auto-merge aman diizinkan dan tidak ada konflik kolom maupun lockstep group
        if (baseSnapshot != null &&
            analysis.hasAnyClientDelta &&
            !analysis.hasAnyConflictingField &&
            !analysis.hasGroupCollision &&
            canAutoMerge
        ) {
            val merged = buildMergedParticipantEntity(existing, analysis.mergedValues, actorUserId, now)
            db.identityDao().updateParticipantSafe(merged)
            HostChangeJournalRecorder.recordParticipantChange(
                db = db,
                participant = merged,
                operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                actorUserId = actorUserId,
                originDeviceId = authenticatedDeviceId,
                changedAt = now,
            )

            val conflictId = IdGenerator.newPermanentId("cfl")
            val mergedJson = HostChangeJournalRecorder.buildSanitizedParticipantPayload(merged)
            val finalDetails = analysis.fieldDetails.map { detail ->
                val resolvedStatus = when (detail.fieldStatus) {
                    DatabaseConstants.ConflictFieldStatus.CLIENT_ONLY -> DatabaseConstants.ConflictFieldStatus.AUTO_MERGED
                    else -> detail.fieldStatus
                }
                detail.copy(
                    conflictId = conflictId,
                    fieldStatus = resolvedStatus,
                    resolvedValue = analysis.mergedValues[detail.fieldName] ?: detail.hostValue,
                    chosenSource = when (detail.fieldStatus) {
                        DatabaseConstants.ConflictFieldStatus.CLIENT_ONLY -> "CLIENT_AUTO_MERGE"
                        DatabaseConstants.ConflictFieldStatus.HOST_ONLY -> "HOST"
                        else -> "SAME"
                    },
                )
            }
            val safeMsg = "Perubahan terpisah pada peserta $label berhasil digabung otomatis secara aman (v${existing.version} -> v${merged.version})."
            val record = ConflictRecordEntity(
                conflictId = conflictId,
                dedupKey = buildMutationDedupKey(item.mutationId, existing.version),
                mutationId = item.mutationId,
                idempotencyKey = item.idempotencyKey,
                entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                entityId = existing.participantId,
                entityDisplayLabel = label,
                operationType = item.operationType,
                conflictType = DatabaseConstants.ConflictType.FIELD_CONFLICT,
                conflictStatus = DatabaseConstants.ConflictStatus.AUTO_MERGED,
                severity = DatabaseConstants.ConflictSeverity.INFO,
                clientBaseVersion = item.baseVersion,
                currentHostVersion = existing.version,
                sourceDeviceId = authenticatedDeviceId,
                sourceUserId = actorUserId,
                sourceRoleCode = actorRoleCode,
                safeSummary = safeMsg,
                reasonCode = "AUTO_MERGE_SAFE_APPLIED",
                baseSnapshotJson = baseSnapshot.toString(),
                hostSnapshotJson = hostSnapshot.toString(),
                clientSnapshotJson = clientSnapshot.toString(),
                mergedSnapshotJson = mergedJson.toString(),
                autoMergeEligible = true,
                resolutionStrategy = DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE,
                resolutionNote = "Penggabungan otomatis pada kolom non-konflik ($label).",
                detectedAt = now,
                resolvedByUserId = actorUserId,
                resolvedAt = now,
                updatedAt = now,
            )
            db.conflictDao().insertConflictWithDetailsAndHistory(
                record = record,
                fieldDetails = finalDetails,
                historyEntry = ConflictResolutionHistoryEntity(
                    historyId = IdGenerator.newPermanentId("chist"),
                    conflictId = conflictId,
                    action = DatabaseConstants.AuditAction.CONFLICT_AUTO_MERGED,
                    previousStatus = DatabaseConstants.ConflictStatus.OPEN,
                    newStatus = DatabaseConstants.ConflictStatus.AUTO_MERGED,
                    strategy = DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE,
                    actorUserId = actorUserId,
                    actorDeviceId = authenticatedDeviceId,
                    note = safeMsg,
                    createdAt = now,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "conflict_records",
                    recordId = conflictId,
                    action = DatabaseConstants.AuditAction.CONFLICT_AUTO_MERGED,
                    actorUserId = actorUserId,
                    actorDeviceId = authenticatedDeviceId,
                    summary = safeMsg,
                    previousVersion = existing.version,
                    newVersion = merged.version,
                    createdAt = now,
                ),
            )
            return OutboundConflictEvaluation.AutoMergedAndApplied(
                conflictId = conflictId,
                newHostVersion = merged.version,
                safeSummary = safeMsg,
            )
        }

        // Tidak dapat auto-merge -> catat sebagai FIELD_CONFLICT (bila base snapshot tersedia) atau VERSION_CONFLICT (fallback aman)
        val detectedType = if (baseSnapshot == null) {
            DatabaseConstants.ConflictType.VERSION_CONFLICT
        } else {
            DatabaseConstants.ConflictType.FIELD_CONFLICT
        }
        val reasonCode = if (detectedType == DatabaseConstants.ConflictType.VERSION_CONFLICT) {
            DatabaseConstants.ConflictType.VERSION_CONFLICT
        } else {
            DatabaseConstants.ConflictType.FIELD_CONFLICT
        }
        val summary = if (detectedType == DatabaseConstants.ConflictType.VERSION_CONFLICT) {
            "Konflik versi peserta ($label): versi Host v${existing.version}, Client mengirim berbasis v${item.baseVersion} tanpa snapshot pembanding lengkap."
        } else {
            "Konflik kolom pada peserta ($label): Host v${existing.version} dan draf Client v${item.baseVersion} mengubah kolom yang sama atau satu kelompok terikat."
        }

        val conflict = recordOrReuseConflictInTransaction(
            db = db,
            dedupKey = buildMutationDedupKey(item.mutationId, existing.version),
            mutationId = item.mutationId,
            idempotencyKey = item.idempotencyKey,
            entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
            entityId = existing.participantId,
            entityDisplayLabel = label,
            operationType = item.operationType,
            conflictType = detectedType,
            severity = DatabaseConstants.ConflictSeverity.MEDIUM,
            clientBaseVersion = item.baseVersion,
            currentHostVersion = existing.version,
            sourceDeviceId = authenticatedDeviceId,
            sourceUserId = actorUserId,
            sourceRoleCode = actorRoleCode,
            safeSummary = summary,
            reasonCode = reasonCode,
            baseSnapshot = baseSnapshot,
            hostSnapshot = hostSnapshot,
            clientSnapshot = clientSnapshot,
            mergedSnapshot = null,
            autoMergeEligible = false,
            fieldDetails = analysis.fieldDetails,
            actorUserId = actorUserId,
            actorDeviceId = authenticatedDeviceId,
            now = now,
        )
        return OutboundConflictEvaluation.ConflictDetected(
            conflictId = conflict.conflictId,
            conflictType = conflict.conflictType,
            conflictStatus = conflict.conflictStatus,
            currentHostVersion = conflict.currentHostVersion,
            reasonCode = conflict.reasonCode,
            safeMessage = conflict.safeSummary,
        )
    }

    suspend fun evaluateFamilyDraftInTransaction(
        db: PosMawarHostDatabase,
        existing: FamilyEntity?,
        item: OutboundMutationWireItem,
        authenticatedDeviceId: String,
        actorUserId: String,
        actorRoleCode: String?,
        canAutoMerge: Boolean,
        now: Long,
    ): OutboundConflictEvaluation {
        if (existing == null) {
            return OutboundConflictEvaluation.EntityNeverExisted(
                reasonCode = "ENTITY_NOT_FOUND",
                safeMessage = "Data keluarga tidak ditemukan di Host.",
            )
        }

        val label = "Keluarga ${existing.headOfFamilyName} (${existing.rw})"

        if (existing.isDeleted) {
            val conflict = recordOrReuseConflictInTransaction(
                db = db,
                dedupKey = buildMutationDedupKey(item.mutationId, existing.version),
                mutationId = item.mutationId,
                idempotencyKey = item.idempotencyKey,
                entityType = DatabaseConstants.InboundSyncEntityType.FAMILY,
                entityId = existing.familyId,
                entityDisplayLabel = label,
                operationType = item.operationType,
                conflictType = DatabaseConstants.ConflictType.UPDATE_DELETE_CONFLICT,
                severity = DatabaseConstants.ConflictSeverity.HIGH,
                clientBaseVersion = item.baseVersion,
                currentHostVersion = existing.version,
                sourceDeviceId = authenticatedDeviceId,
                sourceUserId = actorUserId,
                sourceRoleCode = actorRoleCode,
                safeSummary = "Data $label sudah diarsipkan di Host (v${existing.version}), sementara Client mengirim pembaruan dari v${item.baseVersion}.",
                reasonCode = DatabaseConstants.ConflictType.UPDATE_DELETE_CONFLICT,
                baseSnapshot = null,
                hostSnapshot = HostChangeJournalRecorder.buildSanitizedFamilyPayload(existing),
                clientSnapshot = sanitizeIncomingPayload(item.payload),
                mergedSnapshot = null,
                autoMergeEligible = false,
                fieldDetails = emptyList(),
                actorUserId = actorUserId,
                actorDeviceId = authenticatedDeviceId,
                now = now,
            )
            return OutboundConflictEvaluation.ConflictDetected(
                conflictId = conflict.conflictId,
                conflictType = conflict.conflictType,
                conflictStatus = conflict.conflictStatus,
                currentHostVersion = conflict.currentHostVersion,
                reasonCode = conflict.reasonCode,
                safeMessage = conflict.safeSummary,
            )
        }

        if (existing.version == item.baseVersion) {
            return OutboundConflictEvaluation.ProceedNormalUpdate
        }

        val hostSnapshot = HostChangeJournalRecorder.buildSanitizedFamilyPayload(existing)
        val clientSnapshot = sanitizeIncomingPayload(item.payload)
        val baseSnapshot = resolveBaseSnapshot(
            db = db,
            entityType = DatabaseConstants.InboundSyncEntityType.FAMILY,
            entityId = existing.familyId,
            baseVersion = item.baseVersion,
            clientPayload = item.payload,
        )

        val rule = ConflictPolicyRegistry.ruleFor(DatabaseConstants.InboundSyncEntityType.FAMILY)
        val editableKeys = listOf("address", "rt", "rw", "village", "notes")
        val analysis = analyzeFieldDiffs(
            conflictIdPlaceholder = "",
            rule = rule,
            candidateFieldNames = editableKeys,
            baseSnapshot = baseSnapshot,
            hostSnapshot = hostSnapshot,
            clientSnapshot = clientSnapshot,
        )

        if (baseSnapshot != null &&
            analysis.hasAnyClientDelta &&
            !analysis.hasAnyConflictingField &&
            !analysis.hasGroupCollision &&
            canAutoMerge
        ) {
            val merged = buildMergedFamilyEntity(existing, analysis.mergedValues, actorUserId, now)
            db.identityDao().updateFamilySafe(merged)
            HostChangeJournalRecorder.recordFamilyChange(
                db = db,
                family = merged,
                operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                actorUserId = actorUserId,
                originDeviceId = authenticatedDeviceId,
                changedAt = now,
            )
            val conflictId = IdGenerator.newPermanentId("cfl")
            val mergedJson = HostChangeJournalRecorder.buildSanitizedFamilyPayload(merged)
            val finalDetails = analysis.fieldDetails.map { detail ->
                val resolvedStatus = when (detail.fieldStatus) {
                    DatabaseConstants.ConflictFieldStatus.CLIENT_ONLY -> DatabaseConstants.ConflictFieldStatus.AUTO_MERGED
                    else -> detail.fieldStatus
                }
                detail.copy(
                    conflictId = conflictId,
                    fieldStatus = resolvedStatus,
                    resolvedValue = analysis.mergedValues[detail.fieldName] ?: detail.hostValue,
                    chosenSource = when (detail.fieldStatus) {
                        DatabaseConstants.ConflictFieldStatus.CLIENT_ONLY -> "CLIENT_AUTO_MERGE"
                        DatabaseConstants.ConflictFieldStatus.HOST_ONLY -> "HOST"
                        else -> "SAME"
                    },
                )
            }
            val safeMsg = "Perubahan terpisah pada $label berhasil digabung otomatis secara aman (v${existing.version} -> v${merged.version})."
            val record = ConflictRecordEntity(
                conflictId = conflictId,
                dedupKey = buildMutationDedupKey(item.mutationId, existing.version),
                mutationId = item.mutationId,
                idempotencyKey = item.idempotencyKey,
                entityType = DatabaseConstants.InboundSyncEntityType.FAMILY,
                entityId = existing.familyId,
                entityDisplayLabel = label,
                operationType = item.operationType,
                conflictType = DatabaseConstants.ConflictType.FIELD_CONFLICT,
                conflictStatus = DatabaseConstants.ConflictStatus.AUTO_MERGED,
                severity = DatabaseConstants.ConflictSeverity.INFO,
                clientBaseVersion = item.baseVersion,
                currentHostVersion = existing.version,
                sourceDeviceId = authenticatedDeviceId,
                sourceUserId = actorUserId,
                sourceRoleCode = actorRoleCode,
                safeSummary = safeMsg,
                reasonCode = "AUTO_MERGE_SAFE_APPLIED",
                baseSnapshotJson = baseSnapshot.toString(),
                hostSnapshotJson = hostSnapshot.toString(),
                clientSnapshotJson = clientSnapshot.toString(),
                mergedSnapshotJson = mergedJson.toString(),
                autoMergeEligible = true,
                resolutionStrategy = DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE,
                resolutionNote = "Penggabungan otomatis pada kolom non-konflik ($label).",
                detectedAt = now,
                resolvedByUserId = actorUserId,
                resolvedAt = now,
                updatedAt = now,
            )
            db.conflictDao().insertConflictWithDetailsAndHistory(
                record = record,
                fieldDetails = finalDetails,
                historyEntry = ConflictResolutionHistoryEntity(
                    historyId = IdGenerator.newPermanentId("chist"),
                    conflictId = conflictId,
                    action = DatabaseConstants.AuditAction.CONFLICT_AUTO_MERGED,
                    previousStatus = DatabaseConstants.ConflictStatus.OPEN,
                    newStatus = DatabaseConstants.ConflictStatus.AUTO_MERGED,
                    strategy = DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE,
                    actorUserId = actorUserId,
                    actorDeviceId = authenticatedDeviceId,
                    note = safeMsg,
                    createdAt = now,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "conflict_records",
                    recordId = conflictId,
                    action = DatabaseConstants.AuditAction.CONFLICT_AUTO_MERGED,
                    actorUserId = actorUserId,
                    actorDeviceId = authenticatedDeviceId,
                    summary = safeMsg,
                    previousVersion = existing.version,
                    newVersion = merged.version,
                    createdAt = now,
                ),
            )
            return OutboundConflictEvaluation.AutoMergedAndApplied(
                conflictId = conflictId,
                newHostVersion = merged.version,
                safeSummary = safeMsg,
            )
        }

        val detectedType = if (baseSnapshot == null) {
            DatabaseConstants.ConflictType.VERSION_CONFLICT
        } else {
            DatabaseConstants.ConflictType.FIELD_CONFLICT
        }
        val summary = if (detectedType == DatabaseConstants.ConflictType.VERSION_CONFLICT) {
            "Konflik versi $label: versi Host v${existing.version}, Client mengirim berbasis v${item.baseVersion}."
        } else {
            "Konflik kolom pada $label: Host v${existing.version} dan Client v${item.baseVersion} mengubah kolom yang sama atau kelompok alamat terikat."
        }
        val conflict = recordOrReuseConflictInTransaction(
            db = db,
            dedupKey = buildMutationDedupKey(item.mutationId, existing.version),
            mutationId = item.mutationId,
            idempotencyKey = item.idempotencyKey,
            entityType = DatabaseConstants.InboundSyncEntityType.FAMILY,
            entityId = existing.familyId,
            entityDisplayLabel = label,
            operationType = item.operationType,
            conflictType = detectedType,
            severity = DatabaseConstants.ConflictSeverity.MEDIUM,
            clientBaseVersion = item.baseVersion,
            currentHostVersion = existing.version,
            sourceDeviceId = authenticatedDeviceId,
            sourceUserId = actorUserId,
            sourceRoleCode = actorRoleCode,
            safeSummary = summary,
            reasonCode = detectedType,
            baseSnapshot = baseSnapshot,
            hostSnapshot = hostSnapshot,
            clientSnapshot = clientSnapshot,
            mergedSnapshot = null,
            autoMergeEligible = false,
            fieldDetails = analysis.fieldDetails,
            actorUserId = actorUserId,
            actorDeviceId = authenticatedDeviceId,
            now = now,
        )
        return OutboundConflictEvaluation.ConflictDetected(
            conflictId = conflict.conflictId,
            conflictType = conflict.conflictType,
            conflictStatus = conflict.conflictStatus,
            currentHostVersion = conflict.currentHostVersion,
            reasonCode = conflict.reasonCode,
            safeMessage = conflict.safeSummary,
        )
    }

    /**
     * Pencatat umum untuk 8 jenis konflik domain (misalnya HISTORICAL_DATA_CONFLICT,
     * DOMAIN_RULE_CONFLICT, PERMISSION_CONFLICT, DELETE_UPDATE_CONFLICT, UPDATE_DELETE_CONFLICT,
     * DEPENDENCY_CONFLICT) baik dari mutasi sync maupun benturan status operasional Host.
     */
    suspend fun recordDomainConflict(
        db: PosMawarHostDatabase,
        entityType: String,
        entityId: String,
        entityDisplayLabel: String?,
        operationType: String,
        conflictType: String,
        clientBaseVersion: Long,
        currentHostVersion: Long,
        safeSummary: String,
        reasonCode: String,
        mutationId: String? = null,
        idempotencyKey: String? = null,
        sourceDeviceId: String? = null,
        sourceUserId: String? = null,
        sourceRoleCode: String? = null,
        baseSnapshot: JSONObject? = null,
        hostSnapshot: JSONObject? = null,
        clientSnapshot: JSONObject? = null,
        initialStatus: String = DatabaseConstants.ConflictStatus.OPEN,
        severity: String = defaultSeverityForConflictType(entityType, conflictType),
    ): ConflictRecordEntity {
        val now = clock()
        val canonicalType = ConflictPolicyRegistry.normalizeEntityType(entityType)
        val dedup = if (!mutationId.isNullOrBlank()) {
            buildMutationDedupKey(mutationId, currentHostVersion)
        } else {
            "DOM:$canonicalType:$entityId:$clientBaseVersion:$currentHostVersion:$conflictType"
        }
        val rule = ConflictPolicyRegistry.ruleFor(canonicalType)
        val candidateNames = when {
            rule.fieldSpecs.isNotEmpty() -> rule.fieldSpecs.map { it.fieldName }
            else -> buildSet {
                hostSnapshot?.keys()?.forEach { add(it) }
                clientSnapshot?.keys()?.forEach { add(it) }
            }.toList()
        }
        val analysis = if (candidateNames.isNotEmpty() && (hostSnapshot != null || clientSnapshot != null)) {
            analyzeFieldDiffs(
                conflictIdPlaceholder = "",
                rule = rule,
                candidateFieldNames = candidateNames,
                baseSnapshot = baseSnapshot,
                hostSnapshot = hostSnapshot,
                clientSnapshot = clientSnapshot,
            )
        } else {
            FieldAnalysisResult(emptyList(), emptyMap(), false, false, false)
        }

        return recordOrReuseConflictInTransaction(
            db = db,
            dedupKey = dedup,
            mutationId = mutationId,
            idempotencyKey = idempotencyKey,
            entityType = canonicalType,
            entityId = entityId,
            entityDisplayLabel = entityDisplayLabel,
            operationType = operationType,
            conflictType = conflictType,
            severity = severity,
            clientBaseVersion = clientBaseVersion,
            currentHostVersion = currentHostVersion,
            sourceDeviceId = sourceDeviceId,
            sourceUserId = sourceUserId,
            sourceRoleCode = sourceRoleCode,
            safeSummary = safeSummary,
            reasonCode = reasonCode,
            baseSnapshot = baseSnapshot,
            hostSnapshot = hostSnapshot,
            clientSnapshot = clientSnapshot,
            mergedSnapshot = null,
            autoMergeEligible = false,
            fieldDetails = analysis.fieldDetails,
            initialStatus = initialStatus,
            actorUserId = sourceUserId,
            actorDeviceId = sourceDeviceId,
            now = now,
        )
    }

    private suspend fun recordOrReuseConflictInTransaction(
        db: PosMawarHostDatabase,
        dedupKey: String,
        mutationId: String?,
        idempotencyKey: String?,
        entityType: String,
        entityId: String,
        entityDisplayLabel: String?,
        operationType: String,
        conflictType: String,
        severity: String,
        clientBaseVersion: Long,
        currentHostVersion: Long,
        sourceDeviceId: String?,
        sourceUserId: String?,
        sourceRoleCode: String?,
        safeSummary: String,
        reasonCode: String,
        baseSnapshot: JSONObject?,
        hostSnapshot: JSONObject?,
        clientSnapshot: JSONObject?,
        mergedSnapshot: JSONObject?,
        autoMergeEligible: Boolean,
        fieldDetails: List<ConflictFieldDetailEntity>,
        initialStatus: String = DatabaseConstants.ConflictStatus.OPEN,
        actorUserId: String?,
        actorDeviceId: String?,
        now: Long,
    ): ConflictRecordEntity {
        val conflictDao = db.conflictDao()
        val existing = conflictDao.findConflictByDedupKey(dedupKey)
        if (existing != null) {
            return existing
        }

        val conflictId = IdGenerator.newPermanentId("cfl")
        val cleanSummary = SafeSyncLogSanitizer.sanitizeMessage(safeSummary)
        val cleanLabel = entityDisplayLabel?.let { SafeSyncLogSanitizer.sanitizeMessage(it) }
        val record = ConflictRecordEntity(
            conflictId = conflictId,
            dedupKey = dedupKey,
            mutationId = mutationId,
            idempotencyKey = idempotencyKey,
            entityType = entityType,
            entityId = entityId,
            entityDisplayLabel = cleanLabel,
            operationType = operationType,
            conflictType = conflictType,
            conflictStatus = initialStatus,
            severity = severity,
            clientBaseVersion = clientBaseVersion,
            currentHostVersion = currentHostVersion,
            sourceDeviceId = sourceDeviceId,
            sourceUserId = sourceUserId,
            sourceRoleCode = sourceRoleCode,
            safeSummary = cleanSummary,
            reasonCode = reasonCode,
            baseSnapshotJson = baseSnapshot?.let { SafeSyncLogSanitizer.buildMaskedPreview(it.toString()) },
            hostSnapshotJson = hostSnapshot?.let { SafeSyncLogSanitizer.buildMaskedPreview(it.toString()) },
            clientSnapshotJson = clientSnapshot?.let { SafeSyncLogSanitizer.buildMaskedPreview(it.toString()) },
            mergedSnapshotJson = mergedSnapshot?.let { SafeSyncLogSanitizer.buildMaskedPreview(it.toString()) },
            autoMergeEligible = autoMergeEligible,
            detectedAt = now,
            updatedAt = now,
        )
        val normalizedDetails = fieldDetails.map { it.copy(conflictId = conflictId) }
        val history = ConflictResolutionHistoryEntity(
            historyId = IdGenerator.newPermanentId("chist"),
            conflictId = conflictId,
            action = DatabaseConstants.AuditAction.CONFLICT_DETECTED,
            previousStatus = null,
            newStatus = initialStatus,
            strategy = null,
            actorUserId = actorUserId,
            actorDeviceId = actorDeviceId,
            note = cleanSummary,
            createdAt = now,
        )
        conflictDao.insertConflictWithDetailsAndHistory(record, normalizedDetails, history)

        db.syncSecurityDao().insertSyncLog(
            SyncLogEntity(
                syncLogId = IdGenerator.newPermanentId("slog"),
                queueId = null,
                deviceId = sourceDeviceId,
                direction = "CONFLICT_DETECTION",
                outcome = conflictType,
                message = "[$conflictId] $cleanSummary",
                loggedAt = now,
            ),
        )
        db.syncSecurityDao().insertAuditLog(
            AuditLogEntity(
                auditId = IdGenerator.newPermanentId("aud"),
                tableName = "conflict_records",
                recordId = conflictId,
                action = DatabaseConstants.AuditAction.CONFLICT_DETECTED,
                actorUserId = actorUserId,
                actorDeviceId = actorDeviceId,
                summary = "Deteksi $conflictType pada $entityType/$entityId: $cleanSummary",
                previousVersion = clientBaseVersion,
                newVersion = currentHostVersion,
                createdAt = now,
            ),
        )
        return record
    }

    private suspend fun resolveBaseSnapshot(
        db: PosMawarHostDatabase,
        entityType: String,
        entityId: String,
        baseVersion: Long,
        clientPayload: JSONObject,
    ): JSONObject? {
        if (baseVersion > 0L) {
            val journalEntry = db.syncSecurityDao().getJournalEntryForEntityVersion(
                entityType = entityType,
                entityId = entityId,
                entityVersion = baseVersion,
            )
            if (journalEntry != null && !journalEntry.payloadJson.isNullOrBlank()) {
                val parsed = runCatching { JSONObject(journalEntry.payloadJson) }.getOrNull()
                if (parsed != null) return parsed
            }
        }
        val embeddedBase = clientPayload.optJSONObject("_baseFields")
        if (embeddedBase != null && embeddedBase.length() > 0) {
            return sanitizeIncomingPayload(embeddedBase)
        }
        return null
    }

    private data class FieldAnalysisResult(
        val fieldDetails: List<ConflictFieldDetailEntity>,
        val mergedValues: Map<String, String?>,
        val hasAnyClientDelta: Boolean,
        val hasAnyConflictingField: Boolean,
        val hasGroupCollision: Boolean,
    )

    private fun analyzeFieldDiffs(
        conflictIdPlaceholder: String,
        rule: ConflictDomainRule,
        candidateFieldNames: List<String>,
        baseSnapshot: JSONObject?,
        hostSnapshot: JSONObject?,
        clientSnapshot: JSONObject?,
    ): FieldAnalysisResult {
        val specByName = rule.fieldSpecs.associateBy { it.fieldName }
        val details = mutableListOf<ConflictFieldDetailEntity>()
        val mergedValues = mutableMapOf<String, String?>()
        var hasClientDelta = false
        var hasDirectConflict = false

        val touchedGroupsByHost = mutableSetOf<String>()
        val touchedGroupsByClient = mutableSetOf<String>()

        for (fieldName in candidateFieldNames) {
            val spec = specByName[fieldName] ?: ConflictFieldSpec(
                fieldName = fieldName,
                fieldLabel = fieldName,
                fieldGroup = null,
                isSensitive = isFieldSensitive(fieldName),
                allowAutoMerge = false,
            )
            val baseVal = baseSnapshot.readStringOrNull(fieldName)
            val hostVal = hostSnapshot.readStringOrNull(fieldName)
            val clientProvided = clientSnapshot != null && clientSnapshot.has(fieldName)
            val clientVal = if (clientProvided) clientSnapshot.readStringOrNull(fieldName) else baseVal

            if (!clientProvided && baseSnapshot == null) continue

            val status: String
            val hostChanged = baseSnapshot != null && hostVal != baseVal
            val clientChanged = when {
                !clientProvided -> false
                baseSnapshot != null -> clientVal != baseVal
                else -> clientVal != hostVal
            }

            if (hostChanged && spec.fieldGroup != null) {
                touchedGroupsByHost += spec.fieldGroup
            }
            if (clientChanged && spec.fieldGroup != null) {
                touchedGroupsByClient += spec.fieldGroup
            }

            if (clientChanged) {
                hasClientDelta = true
            }

            status = when {
                baseSnapshot == null -> {
                    if (clientProvided && clientVal != hostVal) {
                        hasDirectConflict = true
                        DatabaseConstants.ConflictFieldStatus.CONFLICTING
                    } else {
                        DatabaseConstants.ConflictFieldStatus.SAME
                    }
                }
                !hostChanged && !clientChanged -> DatabaseConstants.ConflictFieldStatus.SAME
                hostChanged && clientChanged -> {
                    if (hostVal == clientVal) {
                        DatabaseConstants.ConflictFieldStatus.SAME
                    } else {
                        hasDirectConflict = true
                        DatabaseConstants.ConflictFieldStatus.CONFLICTING
                    }
                }
                hostChanged -> DatabaseConstants.ConflictFieldStatus.HOST_ONLY
                else -> {
                    if (!spec.allowAutoMerge) {
                        hasDirectConflict = true
                        DatabaseConstants.ConflictFieldStatus.CONFLICTING
                    } else {
                        DatabaseConstants.ConflictFieldStatus.CLIENT_ONLY
                    }
                }
            }

            if (status == DatabaseConstants.ConflictFieldStatus.CLIENT_ONLY) {
                mergedValues[fieldName] = clientVal
            } else {
                mergedValues[fieldName] = hostVal
            }

            if (status != DatabaseConstants.ConflictFieldStatus.SAME || clientProvided || hostChanged) {
                details += ConflictFieldDetailEntity(
                    fieldDetailId = IdGenerator.newPermanentId("cfld"),
                    conflictId = conflictIdPlaceholder,
                    fieldName = fieldName,
                    fieldLabel = spec.fieldLabel,
                    fieldGroup = spec.fieldGroup,
                    isSensitive = spec.isSensitive,
                    baseValue = if (spec.isSensitive) "[TERLINDUNG]" else baseVal?.let { SafeSyncLogSanitizer.sanitizeMessage(it) },
                    hostValue = if (spec.isSensitive) "[TERLINDUNG]" else hostVal?.let { SafeSyncLogSanitizer.sanitizeMessage(it) },
                    clientValue = if (spec.isSensitive) "[TERLINDUNG]" else (if (clientProvided) clientVal else hostVal)?.let { SafeSyncLogSanitizer.sanitizeMessage(it) },
                    resolvedValue = null,
                    fieldStatus = status,
                    chosenSource = null,
                )
            }
        }

        // Proteksi kelompok kolom terikat (lockstep group): jika Host & Client menyentuh field berbeda dalam 1 kelompok sama -> eskalasi jadi CONFLICTING
        val collidedGroups = (touchedGroupsByHost intersect touchedGroupsByClient) intersect rule.lockstepGroups
        val hasGroupCollision = collidedGroups.isNotEmpty()
        val finalDetails = if (!hasGroupCollision) {
            details
        } else {
            details.map { item ->
                if (item.fieldGroup != null && item.fieldGroup in collidedGroups &&
                    (item.fieldStatus == DatabaseConstants.ConflictFieldStatus.CLIENT_ONLY || item.fieldStatus == DatabaseConstants.ConflictFieldStatus.HOST_ONLY)
                ) {
                    item.copy(fieldStatus = DatabaseConstants.ConflictFieldStatus.CONFLICTING)
                } else {
                    item
                }
            }
        }

        return FieldAnalysisResult(
            fieldDetails = finalDetails,
            mergedValues = mergedValues,
            hasAnyClientDelta = hasClientDelta,
            hasAnyConflictingField = hasDirectConflict,
            hasGroupCollision = hasGroupCollision,
        )
    }

    private fun buildMergedParticipantEntity(
        existing: ParticipantEntity,
        merged: Map<String, String?>,
        actorUserId: String,
        now: Long,
    ): ParticipantEntity {
        val address = merged["address"]?.takeIf { it.isNotBlank() } ?: existing.address
        val guardianName = if (merged.containsKey("guardianName")) {
            merged["guardianName"]?.takeIf { it.isNotBlank() }
        } else {
            existing.guardianName
        }
        val guardianRel = if (merged.containsKey("guardianRelationship")) {
            merged["guardianRelationship"]?.takeIf { it.isNotBlank() }
        } else {
            existing.guardianRelationship
        }
        val regNote = if (merged.containsKey("registrationNote")) {
            merged["registrationNote"]?.takeIf { it.isNotBlank() }
        } else {
            existing.registrationNote
        }
        return existing.copy(
            address = address,
            guardianName = guardianName,
            guardianRelationship = guardianRel,
            registrationNote = regNote,
            updatedAt = now,
            updatedByUserId = actorUserId,
            version = existing.version + 1L,
        )
    }

    private fun buildMergedFamilyEntity(
        existing: FamilyEntity,
        merged: Map<String, String?>,
        actorUserId: String,
        now: Long,
    ): FamilyEntity {
        val address = merged["address"]?.takeIf { it.isNotBlank() } ?: existing.address
        val rt = if (merged.containsKey("rt")) merged["rt"]?.takeIf { it.isNotBlank() } else existing.rt
        val rw = merged["rw"]?.takeIf { it.isNotBlank() } ?: existing.rw
        val village = merged["village"]?.takeIf { it.isNotBlank() } ?: existing.village
        val notes = if (merged.containsKey("notes")) merged["notes"]?.takeIf { it.isNotBlank() } else existing.notes
        return existing.copy(
            address = address,
            rt = rt,
            rw = rw,
            village = village,
            notes = notes,
            updatedAt = now,
            updatedByUserId = actorUserId,
            version = existing.version + 1L,
        )
    }

    private fun sanitizeIncomingPayload(payload: JSONObject): JSONObject {
        val out = JSONObject()
        val keys = payload.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k.startsWith("_")) continue
            val v = payload.opt(k)
            if (isFieldSensitive(k)) {
                out.put(k, "[TERLINDUNG]")
            } else if (v is String) {
                out.put(k, SafeSyncLogSanitizer.sanitizeMessage(v))
            } else {
                out.put(k, v)
            }
        }
        return out
    }

    private fun isFieldSensitive(fieldName: String): Boolean {
        val lower = fieldName.trim().lowercase()
        return lower in setOf(
            "nik", "niknormalized", "nik_normalized",
            "familycardnumber", "family_card_number", "kk",
            "pin", "pinhash", "password", "token", "accesstoken", "sessiontoken",
            "clinicalfinding", "professionalassessment", "valuenumeric", "valuetext",
            "referralreason", "completionresult",
        )
    }

    private fun JSONObject?.readStringOrNull(key: String): String? {
        if (this == null || !has(key) || isNull(key)) return null
        val v = opt(key) ?: return null
        val text = v.toString().trim()
        return text.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun JSONObject.optNullable(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = optString(key, "").trim()
        return v.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    companion object {
        fun buildMutationDedupKey(mutationId: String, currentHostVersion: Long): String =
            "MUT:${mutationId.trim()}:$currentHostVersion"

        fun defaultSeverityForConflictType(entityType: String, conflictType: String): String {
            return when {
                ConflictPolicyRegistry.isClinicalEntity(entityType) ||
                    conflictType == DatabaseConstants.ConflictType.HISTORICAL_DATA_CONFLICT ->
                    DatabaseConstants.ConflictSeverity.CRITICAL
                ConflictPolicyRegistry.isReferralOrClosedDomainEntity(entityType) ||
                    conflictType == DatabaseConstants.ConflictType.UPDATE_DELETE_CONFLICT ||
                    conflictType == DatabaseConstants.ConflictType.DELETE_UPDATE_CONFLICT ||
                    conflictType == DatabaseConstants.ConflictType.PERMISSION_CONFLICT ||
                    conflictType == DatabaseConstants.ConflictType.DOMAIN_RULE_CONFLICT ->
                    DatabaseConstants.ConflictSeverity.HIGH
                else -> DatabaseConstants.ConflictSeverity.MEDIUM
            }
        }
    }
}
