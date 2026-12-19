package com.example.data.local

import android.content.Context
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.PosMawarHostDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Kontrak pengelolaan siklus hidup database Host untuk operasi baca, snapshot konsisten,
 * serta penggantian file SQLite secara atomik pada proses restore.
 */
interface HostDatabaseController {
    val applicationContext: Context
    val databaseName: String
    val hostDatabase: PosMawarHostDatabase
    val hostDatabaseFlow: StateFlow<PosMawarHostDatabase>
    val isHostDatabaseClosed: Boolean
        get() = false

    suspend fun <T> withExclusiveLock(block: suspend () -> T): T
    fun closeHostDatabase()
    fun reopenHostDatabase(): PosMawarHostDatabase
    fun hostDatabaseFile(): File = applicationContext.getDatabasePath(databaseName)
}

/**
 * Pengelola singleton database PosMawar yang memisahkan:
 * 1. Database utama perangkat Host ([PosMawarHostDatabase] -> `posmawar_host.db`)
 * 2. Database cache & antrean lokal perangkat Client ([PosMawarClientDatabase] -> `posmawar_client.db`)
 */
class PosMawarDatabaseManager private constructor(
    context: Context,
    override val databaseName: String = DatabaseConstants.HOST_DATABASE_NAME,
    clientDatabaseName: String = DatabaseConstants.CLIENT_DATABASE_NAME,
) : HostDatabaseController {

    override val applicationContext: Context = context.applicationContext

    private val lock = Mutex()
    private val dbLifecycleMonitor = Any()

    @Volatile
    private var _isHostDatabaseClosed: Boolean = false
    override val isHostDatabaseClosed: Boolean
        get() = _isHostDatabaseClosed

    private val _hostDatabaseFlow: MutableStateFlow<PosMawarHostDatabase> by lazy {
        MutableStateFlow(PosMawarHostDatabase.build(applicationContext, databaseName))
    }

    override val hostDatabaseFlow: StateFlow<PosMawarHostDatabase>
        get() = _hostDatabaseFlow.asStateFlow()

    override val hostDatabase: PosMawarHostDatabase
        get() = _hostDatabaseFlow.value

    val clientDatabase: PosMawarClientDatabase by lazy {
        PosMawarClientDatabase.build(applicationContext, clientDatabaseName)
    }

    override suspend fun <T> withExclusiveLock(block: suspend () -> T): T {
        return lock.withLock { block() }
    }

    override fun closeHostDatabase() {
        synchronized(dbLifecycleMonitor) {
            _isHostDatabaseClosed = true
            val current = _hostDatabaseFlow.value
            if (current.isOpen) {
                runCatching {
                    current.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
                }
            }
            current.close()
        }
    }

    override fun reopenHostDatabase(): PosMawarHostDatabase {
        return synchronized(dbLifecycleMonitor) {
            val current = _hostDatabaseFlow.value
            if (current.isOpen) {
                current.close()
            }
            val fresh = PosMawarHostDatabase.build(applicationContext, databaseName)
            _isHostDatabaseClosed = false
            _hostDatabaseFlow.value = fresh
            fresh
        }
    }

    companion object {
        @Volatile
        private var instance: PosMawarDatabaseManager? = null

        fun getInstance(context: Context): PosMawarDatabaseManager {
            return instance ?: synchronized(this) {
                instance ?: PosMawarDatabaseManager(context).also { instance = it }
            }
        }

        /**
         * Membuat pengelola database terisolasi khusus keperluan pengujian unit / simulasi lintas perangkat.
         */
        fun createIsolatedForTest(
            context: Context,
            hostDatabaseName: String,
            clientDatabaseName: String = "test_client_${hostDatabaseName}",
        ): PosMawarDatabaseManager {
            return PosMawarDatabaseManager(
                context = context,
                databaseName = hostDatabaseName,
                clientDatabaseName = clientDatabaseName,
            )
        }
    }
}
