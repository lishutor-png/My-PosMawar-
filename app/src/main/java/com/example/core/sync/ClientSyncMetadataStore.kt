package com.example.core.sync

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ClientSyncMetadataSnapshot(
    val hostSyncEpochByScope: Map<String, String> = emptyMap(),
    val latestHostCursorByScope: Map<String, Long> = emptyMap(),
    val lastCorrelationId: String? = null,
    val lastSafeErrorSummary: String? = null,
    val lastSafeErrorAtEpochMs: Long? = null,
) {
    fun hostSyncEpochFor(scopeKey: String = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY): String? =
        hostSyncEpochByScope[scopeKey]

    fun latestHostCursorFor(scopeKey: String = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY): Long? =
        latestHostCursorByScope[scopeKey]
}

/**
 * Penyimpan metadata teknis sinkronisasi non-PII (epoch restore Host, cursor terbaru Host,
 * Correlation ID siklus sinkronisasi, dan ringkasan error aman) secara persisten di perangkat Client.
 */
class ClientSyncMetadataStore(
    context: Context,
) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    private val _snapshot = MutableStateFlow(readSnapshot())
    val snapshot: StateFlow<ClientSyncMetadataSnapshot> = _snapshot.asStateFlow()

    @Synchronized
    fun getHostSyncEpoch(scopeKey: String = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY): String? {
        return prefs.getString("$KEY_EPOCH_PREFIX$scopeKey", null)?.trim()?.takeIf { it.isNotEmpty() }
    }

    @Synchronized
    fun saveHostSyncEpoch(
        scopeKey: String = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY,
        hostSyncEpoch: String?,
    ) {
        val clean = hostSyncEpoch?.trim()?.takeIf { it.isNotEmpty() } ?: return
        prefs.edit().putString("$KEY_EPOCH_PREFIX$scopeKey", clean).apply()
        _snapshot.value = readSnapshot()
    }

    @Synchronized
    fun getLatestHostCursor(scopeKey: String = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY): Long? {
        val key = "$KEY_HOST_CURSOR_PREFIX$scopeKey"
        if (!prefs.contains(key)) return null
        val v = prefs.getLong(key, -1L)
        return v.takeIf { it >= 0L }
    }

    @Synchronized
    fun saveLatestHostCursor(
        scopeKey: String = InboundSyncProtocolConstants.DEFAULT_SCOPE_KEY,
        latestHostCursor: Long?,
    ) {
        if (latestHostCursor == null || latestHostCursor < 0L) return
        prefs.edit().putLong("$KEY_HOST_CURSOR_PREFIX$scopeKey", latestHostCursor).apply()
        _snapshot.value = readSnapshot()
    }

    @Synchronized
    fun recordCycleDiagnostics(
        correlationId: String?,
        safeErrorSummary: String? = null,
        errorTimestampEpochMs: Long? = null,
    ) {
        val editor = prefs.edit()
        correlationId?.trim()?.takeIf { it.isNotEmpty() }?.let {
            editor.putString(KEY_LAST_CORRELATION_ID, it)
        }
        if (safeErrorSummary != null) {
            val sanitized = SafeSyncLogSanitizer.sanitizeMessage(safeErrorSummary)
            if (sanitized.isBlank()) {
                editor.remove(KEY_LAST_SAFE_ERROR)
                editor.remove(KEY_LAST_SAFE_ERROR_AT)
            } else {
                editor.putString(KEY_LAST_SAFE_ERROR, sanitized)
                editor.putLong(KEY_LAST_SAFE_ERROR_AT, errorTimestampEpochMs ?: System.currentTimeMillis())
            }
        }
        editor.apply()
        _snapshot.value = readSnapshot()
    }

    @Synchronized
    fun clearSafeError() {
        prefs.edit()
            .remove(KEY_LAST_SAFE_ERROR)
            .remove(KEY_LAST_SAFE_ERROR_AT)
            .apply()
        _snapshot.value = readSnapshot()
    }

    @Synchronized
    fun clearAll() {
        prefs.edit().clear().apply()
        _snapshot.value = ClientSyncMetadataSnapshot()
    }

    private fun readSnapshot(): ClientSyncMetadataSnapshot {
        val all = prefs.all
        val epochs = mutableMapOf<String, String>()
        val cursors = mutableMapOf<String, Long>()
        for ((k, v) in all) {
            if (k.startsWith(KEY_EPOCH_PREFIX) && v is String && v.isNotBlank()) {
                epochs[k.removePrefix(KEY_EPOCH_PREFIX)] = v
            } else if (k.startsWith(KEY_HOST_CURSOR_PREFIX) && v is Long && v >= 0L) {
                cursors[k.removePrefix(KEY_HOST_CURSOR_PREFIX)] = v
            }
        }
        return ClientSyncMetadataSnapshot(
            hostSyncEpochByScope = epochs,
            latestHostCursorByScope = cursors,
            lastCorrelationId = prefs.getString(KEY_LAST_CORRELATION_ID, null),
            lastSafeErrorSummary = prefs.getString(KEY_LAST_SAFE_ERROR, null),
            lastSafeErrorAtEpochMs = if (prefs.contains(KEY_LAST_SAFE_ERROR_AT)) {
                prefs.getLong(KEY_LAST_SAFE_ERROR_AT, 0L).takeIf { it > 0L }
            } else {
                null
            },
        )
    }

    private companion object {
        const val PREFS_NAME = "posmawar_client_sync_meta"
        const val KEY_EPOCH_PREFIX = "host_epoch_"
        const val KEY_HOST_CURSOR_PREFIX = "host_cursor_"
        const val KEY_LAST_CORRELATION_ID = "last_correlation_id"
        const val KEY_LAST_SAFE_ERROR = "last_safe_error"
        const val KEY_LAST_SAFE_ERROR_AT = "last_safe_error_at"
    }
}
