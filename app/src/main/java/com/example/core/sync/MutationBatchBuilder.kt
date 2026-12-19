package com.example.core.sync

import com.example.data.local.client.entity.ClientPendingMutationEntity
import com.example.data.local.common.IdGenerator
import org.json.JSONObject

sealed class BatchBuildCandidate {
    data class ValidWireItem(
        val entity: ClientPendingMutationEntity,
        val wireItem: OutboundMutationWireItem,
        val estimatedWireBytes: Int,
    ) : BatchBuildCandidate()

    data class LocallyRejectedItem(
        val entity: ClientPendingMutationEntity,
        val errorCode: String,
        val safeMessage: String,
    ) : BatchBuildCandidate()
}

data class BuiltOutboundBatchResult(
    val request: OutboundMutationBatchRequest?,
    val includedEntities: List<ClientPendingMutationEntity>,
    val locallyRejected: List<BatchBuildCandidate.LocallyRejectedItem>,
    val skippedLockedCount: Int,
    val totalBatchBytes: Int,
)

/**
 * Menyusun batch pengiriman mutasi outbound dengan batas jumlah item & ukuran byte maksimum,
 * verifikasi kepemilikan AAD (perangkat & pengguna aktif), serta validasi allowlist & skema lokal.
 */
class MutationBatchBuilder(
    private val policyRegistry: SyncPolicyRegistry = DefaultSyncPolicyRegistry(),
    private val payloadProtector: MutationPayloadProtector = MutationPayloadProtector(),
    private val maxBatchMutations: Int = OutboundSyncBatchConstants.MAX_BATCH_MUTATIONS,
    private val maxBatchBytes: Int = OutboundSyncBatchConstants.MAX_BATCH_BYTES,
    private val maxRetryCount: Int = DefaultSyncScheduler.DEFAULT_MAX_RETRY_COUNT,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    fun buildNextBatch(
        dueMutations: List<ClientPendingMutationEntity>,
        allMutationsAscending: List<ClientPendingMutationEntity>,
        activeDeviceId: String?,
        activeActorUserId: String?,
    ): BuiltOutboundBatchResult {
        val cleanDeviceId = activeDeviceId?.trim().orEmpty()
        val cleanUserId = activeActorUserId?.trim().orEmpty()
        if (cleanDeviceId.isEmpty() || cleanUserId.isEmpty()) {
            return BuiltOutboundBatchResult(
                request = null,
                includedEntities = emptyList(),
                locallyRejected = emptyList(),
                skippedLockedCount = dueMutations.size,
                totalBatchBytes = 0,
            )
        }

        val unackedPriorByEntity = allMutationsAscending
            .filter {
                val st = MutationSyncState.fromCode(it.status)
                st != MutationSyncState.ACKNOWLEDGED &&
                    st != MutationSyncState.CANCELLED &&
                    it.clientDeviceId == cleanDeviceId
            }
            .groupBy { "${it.entityType.trim().uppercase()}:${it.entityId.trim()}" }

        val selectedWireItems = mutableListOf<OutboundMutationWireItem>()
        val includedEntities = mutableListOf<ClientPendingMutationEntity>()
        val locallyRejected = mutableListOf<BatchBuildCandidate.LocallyRejectedItem>()
        var skippedLocked = 0
        var accumulatedBytes = 256 // Overhead metadata JSON batch

        val orderedDue = dueMutations.sortedWith(compareBy<ClientPendingMutationEntity> { it.sequenceNumber }.thenBy { it.createdAt })

        for (item in orderedDue) {
            val state = MutationSyncState.fromCode(item.status)
            if (state != MutationSyncState.PENDING && state != MutationSyncState.RETRY_WAIT) {
                continue
            }
            if (item.retryCount >= maxRetryCount) {
                locallyRejected += BatchBuildCandidate.LocallyRejectedItem(
                    entity = item,
                    errorCode = "MAX_RETRY_EXCEEDED",
                    safeMessage = "Batas maksimum percobaan ($maxRetryCount kali) tercapai. Mutasi ditahan untuk tinjauan.",
                )
                continue
            }

            // Isolasi perangkat & kader pemilik mutasi
            if (item.clientDeviceId != cleanDeviceId || item.actorUserId != cleanUserId) {
                skippedLocked++
                continue
            }

            val policyEval = policyRegistry.evaluateOutboundUploadEligibility(
                operationType = item.operationType,
                entityType = item.entityType,
                payloadVersion = item.payloadVersion,
            )
            if (policyEval is PolicyEvaluationResult.Denied) {
                locallyRejected += BatchBuildCandidate.LocallyRejectedItem(
                    entity = item,
                    errorCode = policyEval.errorCode,
                    safeMessage = policyEval.reason,
                )
                continue
            }

            val decryptedResult = payloadProtector.decryptPayload(
                mutation = item,
                currentDeviceId = cleanDeviceId,
                currentActorUserId = cleanUserId,
            )
            if (decryptedResult.isFailure) {
                skippedLocked++
                continue
            }

            val (cleanPayload, explicitDepMutId, explicitDepSeq) = runCatching {
                OutboundSyncProtocolCodec.extractDependencyAndCleanPayload(decryptedResult.getOrThrow())
            }.getOrElse {
                locallyRejected += BatchBuildCandidate.LocallyRejectedItem(
                    entity = item,
                    errorCode = "INVALID_JSON_PAYLOAD",
                    safeMessage = "Payload mutasi lokal rusak dan tidak dapat diparsing sebagai JSON.",
                )
                continue
            }

            val schemaError = DefaultSyncPolicyRegistry.validatePayloadSchema(item.operationType, cleanPayload)
            if (schemaError != null) {
                locallyRejected += BatchBuildCandidate.LocallyRejectedItem(
                    entity = item,
                    errorCode = "INVALID_PAYLOAD_SCHEMA",
                    safeMessage = schemaError,
                )
                continue
            }

            // Tautkan dependensi otomatis bila ada mutasi belum diakui sebelumnya pada entitas yang sama
            val entityKey = "${item.entityType.trim().uppercase()}:${item.entityId.trim()}"
            val priorSameEntity = unackedPriorByEntity[entityKey]
                ?.lastOrNull { it.sequenceNumber < item.sequenceNumber && it.mutationId != item.mutationId }
            val resolvedDepMutId = explicitDepMutId ?: priorSameEntity?.mutationId
            val resolvedDepSeq = explicitDepSeq ?: priorSameEntity?.sequenceNumber

            val wireItem = OutboundMutationWireItem(
                mutationId = item.mutationId,
                idempotencyKey = item.idempotencyKey,
                sequenceNumber = item.sequenceNumber,
                entityType = item.entityType.trim().uppercase(),
                entityId = item.entityId.trim(),
                operationType = item.operationType.trim().uppercase(),
                baseVersion = item.baseVersion,
                payloadVersion = item.payloadVersion,
                payload = cleanPayload,
                actorUserId = cleanUserId,
                createdAtClient = if (item.createdAtClient > 0L) item.createdAtClient else item.createdAt,
                dependsOnMutationId = resolvedDepMutId,
                dependsOnSequenceNumber = resolvedDepSeq,
            )

            val itemBytes = estimateWireItemBytes(wireItem)
            if (itemBytes > maxBatchBytes) {
                locallyRejected += BatchBuildCandidate.LocallyRejectedItem(
                    entity = item,
                    errorCode = "BATCH_ITEM_TOO_LARGE",
                    safeMessage = "Ukuran mutasi ($itemBytes byte) melebihi batas maksimum pengiriman ($maxBatchBytes byte).",
                )
                continue
            }

            if (selectedWireItems.size >= maxBatchMutations ||
                (selectedWireItems.isNotEmpty() && accumulatedBytes + itemBytes > maxBatchBytes)
            ) {
                break
            }

            selectedWireItems += wireItem
            includedEntities += item
            accumulatedBytes += itemBytes
        }

        val request = if (selectedWireItems.isEmpty()) {
            null
        } else {
            OutboundMutationBatchRequest(
                batchId = IdGenerator.newPermanentId("batch"),
                clientDeviceId = cleanDeviceId,
                mutations = selectedWireItems,
                sentAtClient = clock(),
            )
        }

        return BuiltOutboundBatchResult(
            request = request,
            includedEntities = includedEntities,
            locallyRejected = locallyRejected,
            skippedLockedCount = skippedLocked,
            totalBatchBytes = if (request == null) 0 else accumulatedBytes,
        )
    }

    private fun estimateWireItemBytes(item: OutboundMutationWireItem): Int {
        val wrapper = OutboundSyncProtocolCodec.encodeBatchRequest(
            OutboundMutationBatchRequest(
                batchId = "est",
                clientDeviceId = "dev",
                mutations = listOf(item),
                sentAtClient = item.createdAtClient,
            ),
        )
        return wrapper.toString().toByteArray(Charsets.UTF_8).size
    }
}
