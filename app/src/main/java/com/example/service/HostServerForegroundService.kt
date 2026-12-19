package com.example.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerConstants
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.HostServerState
import com.example.core.hostserver.HostServerStatusSnapshot
import com.example.core.hostserver.LocalHostServerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Android Foreground Service (`dataSync`) yang menjaga server HTTPS lokal Host PosMawar
 * tetap aktif di jaringan Wi-Fi / Hotspot lokal meskipun Activity ditutup atau berpindah aplikasi.
 *
 * AUDIT ANDROID 15+ (targetSdk 36):
 * - Tipe `dataSync` dipilih sesuai fungsi sah sinkronisasi/transfer data lokal Posyandu.
 * - Android 15+ membatasi `dataSync` maksimal 6 jam akumulatif per 24 jam saat aplikasi di latar belakang
 *   (timer otomatis di-reset saat kader membuka aplikasi ke latar depan).
 * - Ketika batas tercapai, `onTimeout(startId, fgsType)` langsung menghentikan Ktor Netty secara aman,
 *   menampilkan status informatif, dan memanggil `stopSelf(startId)` agar tidak memicu crash sistem.
 */
class HostServerForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var statusObserverJob: Job? = null
    private var serverCommandJob: Job? = null

    private val serverManager: LocalHostServerManager by lazy {
        testServerManagerProvider?.invoke(applicationContext)
            ?: LocalHostServerManager.getInstance(applicationContext)
    }

    private val identityStore: HostIdentityStore by lazy {
        HostIdentityStore(applicationContext)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()

        when (intent?.action) {
            ACTION_STOP_HOST_SERVER -> {
                promoteToForeground(serverManager.status.value)
                serverCommandJob?.cancel()
                serverCommandJob = serviceScope.launch {
                    serverManager.stop(explicitUserAction = true)
                    serverManager.markForegroundServiceState(false)
                    stopForegroundCompat()
                    stopSelf(startId)
                }
                return START_NOT_STICKY
            }

            ACTION_RESTART_HOST_SERVER -> {
                val port = intent.getIntExtra(EXTRA_PORT, identityStore.getConfiguredPort())
                promoteToForeground(serverManager.status.value.copy(state = HostServerState.STARTING, port = port))
                serverManager.markForegroundServiceState(true)
                observeServerStatusForNotification()
                serverCommandJob?.cancel()
                serverCommandJob = serviceScope.launch {
                    val result = serverManager.restart(port)
                    if (result is HostServerStartResult.Failed) {
                        serverManager.markForegroundServiceState(false)
                        stopForegroundCompat()
                        stopSelf(startId)
                    }
                }
                return START_NOT_STICKY
            }

            ACTION_START_HOST_SERVER -> {
                val port = intent.getIntExtra(EXTRA_PORT, identityStore.getConfiguredPort())
                promoteToForeground(serverManager.status.value.copy(state = HostServerState.STARTING, port = port))
                serverManager.markForegroundServiceState(true)
                observeServerStatusForNotification()
                serverCommandJob?.cancel()
                serverCommandJob = serviceScope.launch {
                    val result = serverManager.start(port)
                    if (result is HostServerStartResult.Failed) {
                        serverManager.markForegroundServiceState(false)
                        stopForegroundCompat()
                        stopSelf(startId)
                    }
                }
                return START_NOT_STICKY
            }

            else -> {
                // Jangan pernah menyalakan ulang server secara diam-diam jika sebelumnya dihentikan user
                if (identityStore.wasStoppedExplicitlyByUser() || !serverManager.status.value.isRunning) {
                    promoteToForeground(serverManager.status.value)
                    serverManager.markForegroundServiceState(false)
                    stopForegroundCompat()
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                promoteToForeground(serverManager.status.value)
                serverManager.markForegroundServiceState(true)
                observeServerStatusForNotification()
                return START_NOT_STICKY
            }
        }
    }

    /**
     * Wajib pada Android 15+ (`targetSdk >= 35`) untuk Foreground Service tipe `dataSync`.
     * Menghentikan server lokal secara tertib dan memanggil `stopSelf(startId)` dalam batas waktu sistem.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        statusObserverJob?.cancel()
        serverCommandJob?.cancel()
        runCatching {
            runBlocking {
                serverManager.handleForegroundServiceTimeout()
            }
        }
        serverManager.markForegroundServiceState(false)
        postTimeoutInformationalNotification()
        stopForegroundCompat()
        stopSelf(startId)
    }

    override fun onDestroy() {
        statusObserverJob?.cancel()
        serverCommandJob?.cancel()
        serverManager.markForegroundServiceState(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeServerStatusForNotification() {
        statusObserverJob?.cancel()
        statusObserverJob = serviceScope.launch {
            serverManager.status.collect { snapshot ->
                updateNotification(snapshot)
            }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Server Lokal Host PosMawar",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Menampilkan status aktif server HTTPS Wi-Fi lokal pada perangkat Host PosMawar."
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun promoteToForeground(snapshot: HostServerStatusSnapshot) {
        val notification = buildNotification(snapshot)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(snapshot: HostServerStatusSnapshot) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(snapshot))
    }

    private fun postTimeoutInformationalNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_posmawar_fg)
            .setContentTitle("Server Host Dihentikan Sementara (Batas 6 Jam Android)")
            .setContentText("Buka kembali PosMawar di layar depan untuk melanjutkan layanan Host.")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openPending)
            .build()
        nm.notify(TIMEOUT_NOTIFICATION_ID, notification)
    }

    private fun buildNotification(snapshot: HostServerStatusSnapshot): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopServiceIntent = Intent(this, HostServerForegroundService::class.java).apply {
            action = ACTION_STOP_HOST_SERVER
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQUEST_STOP_SERVICE,
            stopServiceIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val ipLabel = snapshot.displayIpAddress ?: snapshot.networkState.localIpAddress
        val title = when (snapshot.state) {
            HostServerState.RUNNING -> "Server HTTPS Host PosMawar Aktif"
            HostServerState.STARTING -> "Memulai Server HTTPS Host…"
            HostServerState.STOPPING -> "Menghentikan Server Host…"
            HostServerState.ERROR -> "Server Host Bermasalah"
            HostServerState.STOPPED -> "Server Host Berhenti"
        }
        val contentText = when (snapshot.state) {
            HostServerState.RUNNING ->
                if (ipLabel != null) {
                    "Alamat aman TLS: https://$ipLabel:${snapshot.port}"
                } else {
                    "Berjalan dengan TLS di port ${snapshot.port}"
                }
            HostServerState.STARTING -> "Menyiapkan port ${snapshot.port}, sertifikat TLS, & SQLite…"
            HostServerState.ERROR -> snapshot.errorMessage ?: "Server lokal gagal berjalan"
            HostServerState.STOPPING -> "Menutup koneksi HTTPS lokal secara aman…"
            HostServerState.STOPPED -> "Server lokal tidak berjalan"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_posmawar_fg)
            .setContentTitle(title)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setOngoing(snapshot.state == HostServerState.RUNNING || snapshot.state == HostServerState.STARTING)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppPendingIntent)
            .addAction(
                0,
                "Hentikan Server",
                stopPendingIntent,
            )
            .build()
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    companion object {
        const val CHANNEL_ID = "posmawar_host_server_channel"
        const val NOTIFICATION_ID = 5101
        const val TIMEOUT_NOTIFICATION_ID = 5104

        const val ACTION_START_HOST_SERVER = "com.example.action.START_HOST_SERVER"
        const val ACTION_STOP_HOST_SERVER = "com.example.action.STOP_HOST_SERVER"
        const val ACTION_RESTART_HOST_SERVER = "com.example.action.RESTART_HOST_SERVER"
        const val EXTRA_PORT = "extra_port"

        private const val REQUEST_OPEN_APP = 5102
        private const val REQUEST_STOP_SERVICE = 5103

        @Volatile
        var testServerManagerProvider: ((Context) -> LocalHostServerManager)? = null

        fun startServer(context: Context, port: Int = HostServerConstants.DEFAULT_PORT) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, HostServerForegroundService::class.java).apply {
                action = ACTION_START_HOST_SERVER
                putExtra(EXTRA_PORT, port)
            }
            startForegroundSafe(appContext, intent)
        }

        fun restartServer(context: Context, port: Int = HostServerConstants.DEFAULT_PORT) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, HostServerForegroundService::class.java).apply {
                action = ACTION_RESTART_HOST_SERVER
                putExtra(EXTRA_PORT, port)
            }
            startForegroundSafe(appContext, intent)
        }

        fun stopServer(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, HostServerForegroundService::class.java).apply {
                action = ACTION_STOP_HOST_SERVER
            }
            runCatching {
                appContext.startService(intent)
            }.onFailure {
                val mgr = testServerManagerProvider?.invoke(appContext)
                    ?: LocalHostServerManager.getInstance(appContext)
                mgr.markForegroundServiceState(false)
            }
        }

        private fun startForegroundSafe(appContext: Context, intent: Intent) {
            try {
                ContextCompat.startForegroundService(appContext, intent)
            } catch (ex: Exception) {
                val mgr = testServerManagerProvider?.invoke(appContext)
                    ?: LocalHostServerManager.getInstance(appContext)
                val isNotAllowed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    ex is ForegroundServiceStartNotAllowedException
                mgr.reportForegroundServiceStartBlocked(
                    if (isNotAllowed) {
                        "Sistem Android membatasi mulai ulang layanan latar belakang (kuota dataSync 6 jam atau app di latar belakang). Buka PosMawar di layar depan lalu tekan Mulai Server."
                    } else {
                        "Gagal menjalankan Foreground Service Host: ${ex.message ?: "kesalahan sistem"}"
                    },
                )
            }
        }
    }
}
