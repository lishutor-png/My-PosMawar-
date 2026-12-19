package com.example.core.sync

import android.content.Context
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserSessionStore
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

/**
 * Agregat status sinkronisasi lokal untuk UI dan observasi lintas layar.
 */
interface SyncStatusRepository {
    fun observeSyncStatus(activeSessionProvider: () -> ActiveUserSessionSnapshot?): Flow<SyncStatusSnapshot>
}

class DefaultSyncStatusRepository(
    private val connectionMonitor: ConnectionMonitor,
    private val mutationStore: MutationStore,
    private val clientDatabase: PosMawarClientDatabase,
    private val policyRegistry: SyncPolicyRegistry,
    private val userSessionStore: ClientUserSessionStore,
    private val syncMetadataStore: ClientSyncMetadataStore? = null,
) : SyncStatusRepository {

    constructor(
        context: Context,
        connectionMonitor: ConnectionMonitor,
    ) : this(
        connectionMonitor = connectionMonitor,
        mutationStore = RoomMutationStore(PosMawarDatabaseManager.getInstance(context).clientDatabase),
        clientDatabase = PosMawarDatabaseManager.getInstance(context).clientDatabase,
        policyRegistry = DefaultSyncPolicyRegistry(),
        userSessionStore = ClientUserSessionStore(context),
        syncMetadataStore = ClientSyncMetadataStore(context),
    )

    override fun observeSyncStatus(
        activeSessionProvider: () -> ActiveUserSessionSnapshot?,
    ): Flow<SyncStatusSnapshot> {
        val dao = clientDatabase.clientLocalDao()
        val metadataFlow = syncMetadataStore?.snapshot ?: flowOf(ClientSyncMetadataSnapshot())
        val baseFlow = combine(
            connectionMonitor.connectionSnapshot,
            mutationStore.observeCounts(),
            dao.observeClientDeviceState(),
            mutationStore.observeRecentLogs(30),
            dao.observeAllInboundSyncStates(),
        ) { connSnap, countsRow, deviceState, logEntities, inboundStates ->
            val session = activeSessionProvider() ?: userSessionStore.load()
            val mergedConn = if (deviceState != null && connSnap.lastCheckedAtEpochMs == null && deviceState.lastCheckedAt != null) {
                connSnap.copy(
                    connectionState = ClientConnectionState.fromCode(deviceState.connectionStatus),
                    lastCheckedAtEpochMs = deviceState.lastCheckedAt,
                    lastConnectedAtEpochMs = deviceState.lastConnectedAt,
                    pairedHostDeviceId = deviceState.pairedHostDeviceId,
                    pairedHostIp = deviceState.pairedHostIp,
                    pairedHostPort = deviceState.pairedHostPort,
                    clientDeviceId = deviceState.clientDeviceId,
                    lastErrorCode = deviceState.lastErrorCode,
                    safeStatusMessage = deviceState.lastErrorMessage ?: connSnap.safeStatusMessage,
                )
            } else {
                connSnap
            }

            val inboundEntity = inboundStates.firstOrNull {
                it.syncScopeKey == InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY
            } ?: inboundStates.firstOrNull()

            val inboundSnapshot = if (inboundEntity != null) {
                InboundSyncStatusSnapshot(
                    syncScopeKey = inboundEntity.syncScopeKey,
                    status = inboundEntity.inboundStatus,
                    lastCursor = inboundEntity.lastCursor,
                    lastSnapshotWatermark = inboundEntity.lastSnapshotWatermark,
                    lastInboundSyncEpochMs = inboundEntity.lastInboundSyncEpochMs,
                    fullResyncRequired = inboundEntity.fullResyncRequired,
                    resyncReason = inboundEntity.resyncReason,
                    consecutiveFailures = inboundEntity.consecutiveFailures,
                    nextRetryAtEpochMs = inboundEntity.nextRetryAtEpochMs,
                    lastErrorCode = inboundEntity.lastErrorCode,
                    lastSafeErrorMessage = inboundEntity.lastSafeErrorMessage,
                    lastAppliedCount = inboundEntity.lastAppliedCount,
                    lastSkippedCount = inboundEntity.lastSkippedCount,
                    lastDeferredConflictCount = inboundEntity.lastDeferredConflictCount,
                )
            } else {
                InboundSyncStatusSnapshot()
            }

            SyncStatusSnapshot(
                connection = mergedConn,
                counts = SyncQueueCounts(
                    pendingCount = countsRow.pendingCount,
                    syncingCount = countsRow.syncingCount,
                    retryWaitCount = countsRow.retryWaitCount,
                    conflictCount = countsRow.conflictCount,
                    rejectedCount = countsRow.rejectedCount,
                    acknowledgedCount = countsRow.acknowledgedCount,
                    cancelledCount = countsRow.cancelledCount,
                ),
                inbound = inboundSnapshot,
                lastSequenceNumber = deviceState?.lastSequenceNumber ?: 0L,
                lastSyncEpochMs = deviceState?.lastSyncEpochMs,
                activeUserId = session?.userId,
                activeUserDisplayName = session?.displayLabel,
                policies = policyRegistry.getAllPolicies(),
                recentLogs = logEntities.map { it.toSummary() },
            )
        }

        return combine(baseFlow, metadataFlow) { snap, meta ->
            val scopeKey = snap.inbound.syncScopeKey
            val latestCursor = meta.latestHostCursorFor(scopeKey)
            val hostEpoch = meta.hostSyncEpochFor(scopeKey)
            val lag = latestCursor?.let { (it - snap.inbound.lastCursor).coerceAtLeast(0L) }
            val safeErr = when {
                snap.connection.connectionState == ClientConnectionState.CERTIFICATE_ERROR ||
                    snap.connection.connectionState == ClientConnectionState.AUTH_REQUIRED ||
                    snap.connection.connectionState == ClientConnectionState.HOST_UNAVAILABLE ->
                    SafeSyncLogSanitizer.sanitizeMessage(snap.connection.safeStatusMessage)
                !snap.inbound.lastSafeErrorMessage.isNullOrBlank() ->
                    SafeSyncLogSanitizer.sanitizeMessage(snap.inbound.lastSafeErrorMessage)
                !meta.lastSafeErrorSummary.isNullOrBlank() ->
                    SafeSyncLogSanitizer.sanitizeMessage(meta.lastSafeErrorSummary)
                else -> null
            }
            snap.copy(
                inbound = snap.inbound.copy(
                    latestHostCursor = latestCursor,
                    hostSyncEpoch = hostEpoch,
                ),
                unappliedHostChangeCount = lag,
                latestHostCursor = latestCursor,
                hostSyncEpoch = hostEpoch,
                lastCorrelationId = meta.lastCorrelationId,
                safeErrorSummary = safeErr,
            )
        }
    }
}
