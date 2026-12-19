package com.example.core.sync

import androidx.room.withTransaction
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.dao.ClientLocalDao
import com.example.data.local.client.entity.ClientCachedFamilyEntity
import com.example.data.local.client.entity.ClientCachedParticipantEntity
import com.example.data.local.client.entity.ClientCachedSessionEntity
import com.example.data.local.client.entity.ClientInboundSyncStateEntity
import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.client.entity.ClientSyncLogEntity
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import org.json.JSONObject

data class ApplyInboundBatchResult(
    val appliedCount: Int,
    val skippedCount: Int,
    val deferredConflictCount: Int,
    val tombstoneCount: Int,
    val previousCursor: Long,
    val newCursor: Long,
)

/**
 * Mesin penerapan perubahan inbound Host -> Client secara atomik di database Client (Tahap 8C).
 *
 * Aturan keutuhan data:
 * - Seluruh satu batch delta atau satu siklus snapshot penuh berjalan dalam SATU transaksi Room (`withTransaction`).
 * - `last_cursor` dan `last_inbound_sync_epoch_ms` HANYA dimutakhirkan di akhir transaksi yang sukses.
 * - Jika terjadi kegagalan di tengah batch, seluruh perubahan cache dan cursor di-rollback otomatis.
 * - Perlindungan mutasi tertunda (`client_pending_mutations` berstatus PENDING/SYNCING/RETRY_WAIT/CONFLICT/REJECTED):
 *   tidak pernah ditimpa, tidak pernah dihapus, dan tidak pernah otomatis ditandai `ACKNOWLEDGED`.
 */
class ClientChangeApplier(
    private val clientDatabase: PosMawarClientDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
    @Volatile var beforeCommitHookForTesting: (() -> Unit)? = null,
) {
    private val dao: ClientLocalDao = clientDatabase.clientLocalDao()

    suspend fun applyDeltaBatch(
        syncScopeKey: String,
        response: InboundChangesResponse,
        clientDeviceId: String? = null,
        actorUserId: String? = null,
    ): ApplyInboundBatchResult {
        val now = clock()
        return clientDatabase.withTransaction {
            val currentState = dao.getInboundSyncState(syncScopeKey)
            val prevCursor = currentState?.lastCursor ?: 0L
            val activeMutations = dao.getAllActiveUnacknowledgedMutations()
            val protectedByEntity = groupActiveMutationsByEntity(activeMutations)

            // Urutkan agar dependensi keluarga terpasang sebelum peserta bila urutan sequence sama/dekat,
            // namun tetap memproses perubahan per sequence secara deterministik.
            val orderedChanges = response.changes.sortedWith(
                compareBy<InboundSyncChangeItem> { it.sequence }.thenBy { entityOrderRank(it.entityType) },
            )

            var applied = 0
            var skipped = 0
            var deferred = 0
            var tombstones = 0

            for (item in orderedChanges) {
                val canonicalType = DatabaseConstants.InboundSyncEntityType.normalize(item.entityType)
                val key = canonicalType to item.entityId
                val pendingList = protectedByEntity[key].orEmpty()

                if (pendingList.isNotEmpty()) {
                    markCachedConflictIfPresent(canonicalType, item.entityId)
                    dao.insertClientSyncLog(
                        ClientSyncLogEntity(
                            logId = IdGenerator.newPermanentId("cslog"),
                            mutationId = pendingList.first().mutationId,
                            clientDeviceId = clientDeviceId,
                            actorUserId = actorUserId,
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                            errorCode = "PENDING_MUTATION_PROTECTED",
                            outcome = DatabaseConstants.AuditAction.SYNC_INBOUND_CONFLICT_DEFERRED,
                            message = SafeSyncLogSanitizer.sanitizeMessage(
                                "Perubahan inbound $canonicalType/${item.entityId} (seq=${item.sequence}, v${item.entityVersion}) ditangguhkan karena masih ada ${pendingList.size} mutasi lokal tertunda.",
                            ),
                            loggedAt = now,
                        ),
                    )
                    deferred++
                    continue
                }

                when (applySingleItem(item = item, now = now, allowSameVersionOverwrite = false)) {
                    ItemApplyOutcome.APPLIED -> {
                        applied++
                        if (item.tombstone ||
                            item.operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE ||
                            item.operation == DatabaseConstants.InboundChangeOperation.ARCHIVE
                        ) {
                            tombstones++
                        }
                    }
                    ItemApplyOutcome.SKIPPED_STALE_OR_DUP -> skipped++
                }
            }

            beforeCommitHookForTesting?.invoke()

            val nextCursor = maxOf(prevCursor, response.nextCursor)
            val updatedState = (currentState ?: ClientInboundSyncStateEntity(
                syncScopeKey = syncScopeKey,
                updatedAt = now,
            )).copy(
                lastCursor = nextCursor,
                lastInboundSyncEpochMs = now,
                inboundStatus = if (response.hasMore) {
                    DatabaseConstants.InboundSyncStatus.SYNCING
                } else {
                    DatabaseConstants.InboundSyncStatus.UP_TO_DATE
                },
                fullResyncRequired = false,
                resyncReason = null,
                consecutiveFailures = 0,
                nextRetryAtEpochMs = null,
                lastErrorCode = null,
                lastSafeErrorMessage = null,
                lastAppliedCount = applied,
                lastSkippedCount = skipped,
                lastDeferredConflictCount = deferred,
                updatedAt = now,
            )
            dao.saveInboundSyncState(updatedState)
            dao.updateLastSyncEpochMs(syncEpochMs = now, updatedAt = now)

            if (applied > 0 || deferred > 0) {
                dao.insertClientSyncLog(
                    ClientSyncLogEntity(
                        logId = IdGenerator.newPermanentId("cslog"),
                        clientDeviceId = clientDeviceId,
                        actorUserId = actorUserId,
                        connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                        outcome = DatabaseConstants.AuditAction.SYNC_INBOUND_APPLIED,
                        message = SafeSyncLogSanitizer.sanitizeMessage(
                            "Delta inbound diterapkan: $applied item (dilewati=$skipped, ditangguhkan=$deferred), cursor=$nextCursor.",
                        ),
                        loggedAt = now,
                    ),
                )
            }

            ApplyInboundBatchResult(
                appliedCount = applied,
                skippedCount = skipped,
                deferredConflictCount = deferred,
                tombstoneCount = tombstones,
                previousCursor = prevCursor,
                newCursor = nextCursor,
            )
        }
    }

    suspend fun applyFullSnapshot(
        syncScopeKey: String,
        snapshotWatermark: Long,
        items: List<InboundSyncChangeItem>,
        modeLabel: String = "FULL_RESYNC",
        clientDeviceId: String? = null,
        actorUserId: String? = null,
    ): ApplyInboundBatchResult {
        val now = clock()
        return clientDatabase.withTransaction {
            val currentState = dao.getInboundSyncState(syncScopeKey)
            val prevCursor = currentState?.lastCursor ?: 0L
            val activeMutations = dao.getAllActiveUnacknowledgedMutations()
            val protectedByEntity = groupActiveMutationsByEntity(activeMutations)

            val protectedFamilyIds = protectedByEntity.keys
                .filter { it.first == DatabaseConstants.InboundSyncEntityType.FAMILY }
                .map { it.second }
                .toMutableSet()
            val protectedParticipantIds = protectedByEntity.keys
                .filter { it.first == DatabaseConstants.InboundSyncEntityType.PARTICIPANT }
                .map { it.second }
                .toSet()
            val protectedSessionIds = protectedByEntity.keys
                .filter { it.first == DatabaseConstants.InboundSyncEntityType.SESSION }
                .map { it.second }
                .toSet()

            // Pertahankan referensi keluarga milik peserta yang masih punya pending mutation
            dao.getAllCachedParticipants()
                .filter { it.participantId in protectedParticipantIds }
                .mapNotNull { it.familyId }
                .forEach { protectedFamilyIds += it }

            val incomingFamilyIds = items
                .filter { DatabaseConstants.InboundSyncEntityType.normalize(it.entityType) == DatabaseConstants.InboundSyncEntityType.FAMILY }
                .map { it.entityId }
                .toSet()
            val incomingParticipantIds = items
                .filter { DatabaseConstants.InboundSyncEntityType.normalize(it.entityType) == DatabaseConstants.InboundSyncEntityType.PARTICIPANT }
                .map { it.entityId }
                .toSet()
            val incomingSessionIds = items
                .filter { DatabaseConstants.InboundSyncEntityType.normalize(it.entityType) == DatabaseConstants.InboundSyncEntityType.SESSION }
                .map { it.entityId }
                .toSet()

            // Hapus entri cache lama yang sudah tidak ada di snapshot (kecuali yang terproteksi pending mutation)
            dao.getAllCachedSessions().forEach { cached ->
                if (cached.sessionId !in incomingSessionIds && cached.sessionId !in protectedSessionIds) {
                    dao.deleteCachedSessionById(cached.sessionId)
                }
            }
            dao.getAllCachedParticipants().forEach { cached ->
                if (cached.participantId !in incomingParticipantIds && cached.participantId !in protectedParticipantIds) {
                    dao.deleteCachedParticipantById(cached.participantId)
                }
            }
            dao.getAllCachedFamilies().forEach { cached ->
                if (cached.familyId !in incomingFamilyIds && cached.familyId !in protectedFamilyIds) {
                    dao.deleteCachedFamilyById(cached.familyId)
                }
            }

            // Terapkan snapshot dengan urutan FK aman: FAMILY -> PARTICIPANT -> SESSION
            val orderedItems = items.sortedBy { entityOrderRank(it.entityType) }
            var applied = 0
            var skipped = 0
            var deferred = 0
            var tombstones = 0

            for (item in orderedItems) {
                val canonicalType = DatabaseConstants.InboundSyncEntityType.normalize(item.entityType)
                val pendingList = protectedByEntity[canonicalType to item.entityId].orEmpty()
                if (pendingList.isNotEmpty()) {
                    markCachedConflictIfPresent(canonicalType, item.entityId)
                    dao.insertClientSyncLog(
                        ClientSyncLogEntity(
                            logId = IdGenerator.newPermanentId("cslog"),
                            mutationId = pendingList.first().mutationId,
                            clientDeviceId = clientDeviceId,
                            actorUserId = actorUserId,
                            connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                            errorCode = "PENDING_MUTATION_PROTECTED",
                            outcome = DatabaseConstants.AuditAction.SYNC_INBOUND_CONFLICT_DEFERRED,
                            message = SafeSyncLogSanitizer.sanitizeMessage(
                                "Resync $canonicalType/${item.entityId} menangguhkan penimpaan karena mutasi lokal tertunda tetap dilindungi.",
                            ),
                            loggedAt = now,
                        ),
                    )
                    deferred++
                    continue
                }

                when (applySingleItem(item = item, now = now, allowSameVersionOverwrite = true)) {
                    ItemApplyOutcome.APPLIED -> {
                        applied++
                        if (item.tombstone) tombstones++
                    }
                    ItemApplyOutcome.SKIPPED_STALE_OR_DUP -> skipped++
                }
            }

            beforeCommitHookForTesting?.invoke()

            val updatedState = (currentState ?: ClientInboundSyncStateEntity(
                syncScopeKey = syncScopeKey,
                updatedAt = now,
            )).copy(
                lastCursor = snapshotWatermark,
                lastSnapshotWatermark = snapshotWatermark,
                lastInboundSyncEpochMs = now,
                inboundStatus = DatabaseConstants.InboundSyncStatus.UP_TO_DATE,
                fullResyncRequired = false,
                resyncReason = null,
                consecutiveFailures = 0,
                nextRetryAtEpochMs = null,
                lastErrorCode = null,
                lastSafeErrorMessage = null,
                lastAppliedCount = applied,
                lastSkippedCount = skipped,
                lastDeferredConflictCount = deferred,
                updatedAt = now,
            )
            dao.saveInboundSyncState(updatedState)
            dao.updateLastSyncEpochMs(syncEpochMs = now, updatedAt = now)

            dao.insertClientSyncLog(
                ClientSyncLogEntity(
                    logId = IdGenerator.newPermanentId("cslog"),
                    clientDeviceId = clientDeviceId,
                    actorUserId = actorUserId,
                    connectionStatus = DatabaseConstants.ClientConnectionStatus.ONLINE,
                    outcome = DatabaseConstants.AuditAction.SYNC_INBOUND_FULL_RESYNC,
                    message = SafeSyncLogSanitizer.sanitizeMessage(
                        "$modeLabel selesai (watermark=$snapshotWatermark): $applied diterapkan, $deferred ditangguhkan demi mutasi lokal.",
                    ),
                    loggedAt = now,
                ),
            )

            ApplyInboundBatchResult(
                appliedCount = applied,
                skippedCount = skipped,
                deferredConflictCount = deferred,
                tombstoneCount = tombstones,
                previousCursor = prevCursor,
                newCursor = snapshotWatermark,
            )
        }
    }

    private enum class ItemApplyOutcome {
        APPLIED,
        SKIPPED_STALE_OR_DUP,
    }

    private suspend fun applySingleItem(
        item: InboundSyncChangeItem,
        now: Long,
        allowSameVersionOverwrite: Boolean,
    ): ItemApplyOutcome {
        val canonicalType = DatabaseConstants.InboundSyncEntityType.normalize(item.entityType)
        val payload = item.payload
        val isTomb = item.tombstone ||
            item.operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE ||
            item.operation == DatabaseConstants.InboundChangeOperation.ARCHIVE

        return when (canonicalType) {
            DatabaseConstants.InboundSyncEntityType.FAMILY -> {
                val existing = dao.getCachedFamilyById(item.entityId)
                if (!shouldApply(
                        existingVersion = existing?.version,
                        existingSequence = existing?.lastChangeSequence ?: 0L,
                        existingDeleted = existing?.isDeleted ?: false,
                        incoming = item,
                        incomingDeleted = isTomb,
                        allowSameVersionOverwrite = allowSameVersionOverwrite,
                    )
                ) {
                    return ItemApplyOutcome.SKIPPED_STALE_OR_DUP
                }

                if (item.operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE && existing == null) {
                    return ItemApplyOutcome.APPLIED
                }

                val entity = if (item.operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE && existing != null) {
                    existing.copy(
                        isDeleted = true,
                        version = maxOf(existing.version, item.entityVersion),
                        syncedAt = now,
                        lastChangeSequence = maxOf(existing.lastChangeSequence, item.sequence),
                        hasPendingConflict = false,
                    )
                } else {
                    ClientCachedFamilyEntity(
                        familyId = item.entityId,
                        headOfFamilyName = payload.optString("headOfFamilyName", existing?.headOfFamilyName ?: "Keluarga"),
                        address = payload.optString("address", existing?.address ?: "-"),
                        rw = payload.optString("rw", existing?.rw ?: "RW 04"),
                        version = item.entityVersion,
                        isDeleted = isTomb || payload.optBoolean("isDeleted", false),
                        syncedAt = now,
                        rt = payload.optNullableString("rt") ?: existing?.rt,
                        village = payload.optString("village", existing?.village ?: "Kelurahan Manyaran"),
                        notes = if (payload.has("notes")) payload.optNullableString("notes") else existing?.notes,
                        lastChangeSequence = maxOf(existing?.lastChangeSequence ?: 0L, item.sequence),
                        hasPendingConflict = false,
                    )
                }
                dao.upsertCachedFamilies(listOf(entity))
                ItemApplyOutcome.APPLIED
            }

            DatabaseConstants.InboundSyncEntityType.PARTICIPANT -> {
                val existing = dao.getCachedParticipantById(item.entityId)
                if (!shouldApply(
                        existingVersion = existing?.version,
                        existingSequence = existing?.lastChangeSequence ?: 0L,
                        existingDeleted = existing?.isDeleted ?: false,
                        incoming = item,
                        incomingDeleted = isTomb,
                        allowSameVersionOverwrite = allowSameVersionOverwrite,
                    )
                ) {
                    return ItemApplyOutcome.SKIPPED_STALE_OR_DUP
                }

                if (item.operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE && existing == null) {
                    return ItemApplyOutcome.APPLIED
                }

                val entity = if (item.operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE && existing != null) {
                    existing.copy(
                        isDeleted = true,
                        status = DatabaseConstants.ParticipantStatus.ARSIP,
                        qrToken = null,
                        version = maxOf(existing.version, item.entityVersion),
                        syncedAt = now,
                        lastChangeSequence = maxOf(existing.lastChangeSequence, item.sequence),
                        hasPendingConflict = false,
                    )
                } else {
                    val isDeletedResolved = isTomb || payload.optBoolean("isDeleted", false)
                    val fullName = payload.optString("fullName", existing?.fullName ?: "Peserta Posyandu")
                    val normalizedName = payload.optString(
                        "normalizedName",
                        existing?.normalizedName ?: IdGenerator.normalizeText(fullName),
                    )
                    ClientCachedParticipantEntity(
                        participantId = item.entityId,
                        familyId = if (payload.has("familyId")) payload.optNullableString("familyId") else existing?.familyId,
                        participantCode = payload.optString("participantCode", existing?.participantCode ?: item.entityId),
                        fullName = fullName,
                        normalizedName = normalizedName,
                        birthDate = payload.optString("birthDate", existing?.birthDate ?: "2000-01-01"),
                        primaryCategory = payload.optString("primaryCategory", existing?.primaryCategory ?: "BALITA"),
                        address = payload.optString("address", existing?.address ?: "-"),
                        primaryContact = if (payload.has("primaryContact")) payload.optNullableString("primaryContact") else existing?.primaryContact,
                        qrToken = if (isDeletedResolved) null else if (payload.has("qrToken")) payload.optNullableString("qrToken") else existing?.qrToken,
                        version = item.entityVersion,
                        isDeleted = isDeletedResolved,
                        syncedAt = now,
                        gender = payload.optString("gender", existing?.gender ?: ""),
                        status = when {
                            payload.has("status") && !payload.isNull("status") -> payload.optString("status", DatabaseConstants.ParticipantStatus.AKTIF)
                            isDeletedResolved -> DatabaseConstants.ParticipantStatus.ARSIP
                            else -> existing?.status ?: DatabaseConstants.ParticipantStatus.AKTIF
                        },
                        guardianName = if (payload.has("guardianName")) payload.optNullableString("guardianName") else existing?.guardianName,
                        guardianRelationship = if (payload.has("guardianRelationship")) payload.optNullableString("guardianRelationship") else existing?.guardianRelationship,
                        registrationNote = if (payload.has("registrationNote")) payload.optNullableString("registrationNote") else existing?.registrationNote,
                        lastChangeSequence = maxOf(existing?.lastChangeSequence ?: 0L, item.sequence),
                        hasPendingConflict = false,
                    )
                }
                dao.upsertCachedParticipants(listOf(entity))
                ItemApplyOutcome.APPLIED
            }

            DatabaseConstants.InboundSyncEntityType.SESSION -> {
                val existing = dao.getCachedSessionById(item.entityId)
                if (!shouldApply(
                        existingVersion = existing?.version,
                        existingSequence = existing?.lastChangeSequence ?: 0L,
                        existingDeleted = existing?.isDeleted ?: false,
                        incoming = item,
                        incomingDeleted = isTomb,
                        allowSameVersionOverwrite = allowSameVersionOverwrite,
                    )
                ) {
                    return ItemApplyOutcome.SKIPPED_STALE_OR_DUP
                }

                if (item.operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE && existing == null) {
                    return ItemApplyOutcome.APPLIED
                }

                val entity = if (item.operation == DatabaseConstants.InboundChangeOperation.TOMBSTONE && existing != null) {
                    existing.copy(
                        isDeleted = true,
                        version = maxOf(existing.version, item.entityVersion),
                        syncedAt = now,
                        lastChangeSequence = maxOf(existing.lastChangeSequence, item.sequence),
                        hasPendingConflict = false,
                    )
                } else {
                    ClientCachedSessionEntity(
                        sessionId = item.entityId,
                        sessionCode = payload.optString("sessionCode", existing?.sessionCode ?: item.entityId),
                        sessionDate = payload.optString("sessionDate", existing?.sessionDate ?: ""),
                        title = payload.optString("title", existing?.title ?: "Sesi Posyandu"),
                        status = payload.optString("status", existing?.status ?: DatabaseConstants.SessionStatus.DRAFT),
                        version = item.entityVersion,
                        isDeleted = isTomb || payload.optBoolean("isDeleted", false),
                        syncedAt = now,
                        locationName = payload.optString("locationName", existing?.locationName ?: ""),
                        targetCategoryScope = payload.optString(
                            "targetCategoryScope",
                            existing?.targetCategoryScope ?: DatabaseConstants.SessionCategoryScope.SEMUA,
                        ),
                        notes = if (payload.has("notes")) payload.optNullableString("notes") else existing?.notes,
                        personInChargeUserId = if (payload.has("personInChargeUserId")) payload.optNullableString("personInChargeUserId") else existing?.personInChargeUserId,
                        lastChangeSequence = maxOf(existing?.lastChangeSequence ?: 0L, item.sequence),
                        hasPendingConflict = false,
                    )
                }
                dao.upsertCachedSessions(listOf(entity))
                ItemApplyOutcome.APPLIED
            }

            else -> ItemApplyOutcome.SKIPPED_STALE_OR_DUP
        }
    }

    private fun shouldApply(
        existingVersion: Long?,
        existingSequence: Long,
        existingDeleted: Boolean,
        incoming: InboundSyncChangeItem,
        incomingDeleted: Boolean,
        allowSameVersionOverwrite: Boolean,
    ): Boolean {
        if (existingVersion == null) return true
        if (allowSameVersionOverwrite) {
            return incoming.entityVersion >= existingVersion
        }
        if (incoming.sequence > 0L && existingSequence >= incoming.sequence) {
            return false
        }
        if (existingVersion > incoming.entityVersion) {
            return false
        }
        if (incoming.sequence == 0L && existingVersion == incoming.entityVersion && existingDeleted == incomingDeleted) {
            return false
        }
        return true
    }

    private suspend fun markCachedConflictIfPresent(canonicalEntityType: String, entityId: String) {
        when (canonicalEntityType) {
            DatabaseConstants.InboundSyncEntityType.FAMILY -> {
                dao.getCachedFamilyById(entityId)?.let { fam ->
                    if (!fam.hasPendingConflict) {
                        dao.upsertCachedFamilies(listOf(fam.copy(hasPendingConflict = true)))
                    }
                }
            }
            DatabaseConstants.InboundSyncEntityType.PARTICIPANT -> {
                dao.getCachedParticipantById(entityId)?.let { part ->
                    if (!part.hasPendingConflict) {
                        dao.upsertCachedParticipants(listOf(part.copy(hasPendingConflict = true)))
                    }
                }
            }
            DatabaseConstants.InboundSyncEntityType.SESSION -> {
                dao.getCachedSessionById(entityId)?.let { sess ->
                    if (!sess.hasPendingConflict) {
                        dao.upsertCachedSessions(listOf(sess.copy(hasPendingConflict = true)))
                    }
                }
            }
        }
    }

    private fun groupActiveMutationsByEntity(
        activeMutations: List<ClientPendingMutationEntity>,
    ): Map<Pair<String, String>, List<ClientPendingMutationEntity>> {
        if (activeMutations.isEmpty()) return emptyMap()
        return activeMutations.groupBy { mut ->
            DatabaseConstants.InboundSyncEntityType.normalize(mut.entityType) to mut.entityId.trim()
        }
    }

    private fun entityOrderRank(rawEntityType: String): Int = when (DatabaseConstants.InboundSyncEntityType.normalize(rawEntityType)) {
        DatabaseConstants.InboundSyncEntityType.FAMILY -> 0
        DatabaseConstants.InboundSyncEntityType.PARTICIPANT -> 1
        DatabaseConstants.InboundSyncEntityType.SESSION -> 2
        else -> 3
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val raw = optString(key, "").trim()
        return raw.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }
}
