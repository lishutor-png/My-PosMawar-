package com.example.data.repository

import com.example.core.model.ParticipantCategory
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientCachedFamilyEntity
import com.example.data.local.client.entity.ClientCachedParticipantEntity
import com.example.data.local.client.entity.ClientCachedSessionEntity
import com.example.data.local.client.entity.ClientDeviceStateEntity
import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.IdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ClientCacheRepository(
    private val clientDatabase: PosMawarClientDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao = clientDatabase.clientLocalDao()

    fun observeCachedParticipants(): Flow<List<ClientCachedParticipantEntity>> =
        dao.observeCachedParticipants()

    fun observeCachedCategoryCountsMap(): Flow<Map<ParticipantCategory, Int>> {
        return dao.observeCachedCategoryCounts().map { rows ->
            val byName = rows.associate { it.category to it.total }
            ParticipantCategory.entries.associateWith { category -> byName[category.name] ?: 0 }
        }
    }

    fun observePendingMutationCount(): Flow<Int> = dao.observePendingMutationCount()

    fun observeClientDeviceState(): Flow<ClientDeviceStateEntity?> = dao.observeClientDeviceState()

    suspend fun findCachedParticipantByQrToken(qrToken: String): ClientCachedParticipantEntity? =
        dao.findCachedParticipantByQrToken(qrToken)

    suspend fun cacheHostSnapshots(
        families: List<ClientCachedFamilyEntity>,
        participants: List<ClientCachedParticipantEntity>,
        sessions: List<ClientCachedSessionEntity>,
    ) {
        if (families.isNotEmpty()) dao.upsertCachedFamilies(families)
        if (participants.isNotEmpty()) dao.upsertCachedParticipants(participants)
        if (sessions.isNotEmpty()) dao.upsertCachedSessions(sessions)
    }

    suspend fun enqueueOfflineMutation(
        entityType: String,
        entityId: String,
        operationType: String,
        baseVersion: Long,
        payloadJson: String,
        actorUserId: String? = null,
    ): ClientPendingMutationEntity {
        val now = clock()
        val template = ClientPendingMutationEntity(
            mutationId = IdGenerator.newPermanentId("mut"),
            entityType = entityType,
            entityId = entityId,
            operationType = operationType,
            baseVersion = baseVersion,
            payloadJson = payloadJson,
            idempotencyKey = IdGenerator.newPermanentId("idem"),
            actorUserId = actorUserId,
            status = DatabaseConstants.ClientMutationStatus.PENDING,
            createdAtClient = now,
            createdAt = now,
            updatedAt = now,
        )
        return dao.enqueueMutationAtomically(
            mutationTemplate = template,
            initialLogMessage = "Mutasi $operationType untuk $entityType dicatat ke antrean lokal.",
            connectionStatus = DatabaseConstants.ClientConnectionStatus.OFFLINE,
        )
    }

    suspend fun saveClientPairingState(
        pairedHostDeviceId: String?,
        pairedHostIp: String?,
        pairedHostPort: Int?,
    ) {
        val existing = dao.getClientDeviceState()
        val now = clock()
        dao.saveClientDeviceState(
            (existing ?: ClientDeviceStateEntity(updatedAt = now)).copy(
                pairedHostDeviceId = pairedHostDeviceId,
                pairedHostIp = pairedHostIp,
                pairedHostPort = pairedHostPort,
                lastSyncEpochMs = null,
                updatedAt = now,
            ),
        )
    }
}
