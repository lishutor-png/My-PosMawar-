package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.hostserver.DatabaseHealthStatus
import com.example.core.hostserver.HostServerConstants
import com.example.core.hostserver.HostServerErrorCode
import com.example.core.hostserver.HostServerState
import com.example.core.hostserver.HostServerStatusSnapshot
import com.example.core.model.DeviceMode
import com.example.core.pairing.HostCertificateManager
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SectionHeaderRow
import com.example.ui.viewmodel.HostSelfTestState
import com.example.ui.viewmodel.HostServerViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostServerScreen(
    viewModel: HostServerViewModel,
    selectedDeviceMode: DeviceMode,
    pendingPairingCount: Int = 0,
    activeConnectedCount: Int = 0,
    activeUserSession: ActiveUserSessionSnapshot? = null,
    userCount: Int = 0,
    activeOpenSessionTitle: String? = null,
    onSelectHostMode: () -> Unit,
    onOpenHostPairingQr: () -> Unit = {},
    onOpenDeviceRequests: () -> Unit = {},
    onOpenConnectedDevices: () -> Unit = {},
    onOpenUserLogin: () -> Unit = {},
    onOpenUserManagement: () -> Unit = {},
    onOpenRoleManagement: () -> Unit = {},
    onOpenUserAuditHistory: () -> Unit = {},
    onOpenSessions: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val status = uiState.serverStatus
    var pendingNotificationAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showRotateCertDialog by remember { mutableStateOf(false) }

    if (showRotateCertDialog) {
        AlertDialog(
            onDismissRequest = { showRotateCertDialog = false },
            title = { Text("Rotasi Sertifikat TLS Host?") },
            text = {
                Text(
                    "Sertifikat HTTPS lokal dan pin SHA-256 akan diperbarui secara terkontrol. Perangkat Client yang sebelumnya sudah pairing perlu memindai QR undangan baru agar pin sertifikat cocok.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.rotateTlsCertificate()
                        showRotateCertDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Ya, Rotasi Sertifikat")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showRotateCertDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Batal")
                }
            },
        )
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        // Tetap jalankan Foreground Service baik izin notifikasi diberikan maupun ditolak agar server tetap berfungsi
        pendingNotificationAction?.invoke()
        pendingNotificationAction = null
    }

    val launchWithNotificationPermissionCheck: (() -> Unit) -> Unit = { action ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                action()
            } else {
                pendingNotificationAction = action
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            action()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Server Lokal Host",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("host_server_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.refreshDiagnostics() },
                        modifier = Modifier.testTag("host_server_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan status jaringan dan database",
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 780.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = "Server HTTPS Lokal & Pairing Host",
                        subtitle = "Tahap 5B • Ktor Netty TLS + Certificate Pinning + Foreground Service (dataSync)",
                        badgeText = status.state.label.uppercase(Locale.getDefault()),
                        badgeTone = serverStateBadgeTone(status.state),
                    )
                }

                uiState.certRotationMessage?.let { certMsg ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = certMsg,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = viewModel::clearCertRotationMessage,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Tutup")
                                }
                            }
                        }
                    }
                }

                if (selectedDeviceMode != DeviceMode.HOST) {
                    item {
                        HostModeWarningBanner(
                            selectedDeviceMode = selectedDeviceMode,
                            onActivateHostMode = onSelectHostMode,
                        )
                    }
                }

                item {
                    DiagnosticAlertsSection(status = status)
                }

                item {
                    HostServerStatusCard(
                        status = status,
                        selectedDeviceMode = selectedDeviceMode,
                        uptimeSeconds = uiState.uptimeSeconds,
                    )
                }

                item {
                    HostPairingManagementCard(
                        isServerRunning = status.isRunning,
                        pendingPairingCount = pendingPairingCount,
                        activeConnectedCount = activeConnectedCount,
                        onOpenHostPairingQr = onOpenHostPairingQr,
                        onOpenDeviceRequests = onOpenDeviceRequests,
                        onOpenConnectedDevices = onOpenConnectedDevices,
                        onRequestRotateCert = { showRotateCertDialog = true },
                    )
                }

                item {
                    HostUserAccessManagementCard(
                        activeUserSession = activeUserSession,
                        userCount = userCount,
                        activeOpenSessionTitle = activeOpenSessionTitle,
                        onOpenUserLogin = onOpenUserLogin,
                        onOpenUserManagement = onOpenUserManagement,
                        onOpenRoleManagement = onOpenRoleManagement,
                        onOpenUserAuditHistory = onOpenUserAuditHistory,
                        onOpenSessions = onOpenSessions,
                    )
                }

                item {
                    HostServerControlsCard(
                        status = status,
                        portInput = uiState.portInput,
                        portValidationError = uiState.portValidationError,
                        onPortChange = viewModel::updatePortInput,
                        onStartClick = {
                            launchWithNotificationPermissionCheck {
                                viewModel.startServer(context)
                            }
                        },
                        onStopClick = { viewModel.stopServer(context) },
                        onRestartClick = {
                            launchWithNotificationPermissionCheck {
                                viewModel.restartServer(context)
                            }
                        },
                    )
                }

                item {
                    EndpointSelfTestCard(
                        isRunning = status.isRunning,
                        baseUrl = status.baseUrl(),
                        selfTest = uiState.selfTest,
                        onRunSelfTest = viewModel::runLocalSelfTest,
                    )
                }

                item {
                    Stage5BSecurityBoundaryCard()
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun HostModeWarningBanner(
    selectedDeviceMode: DeviceMode,
    onActivateHostMode: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Perangkat saat ini berstatus: ${selectedDeviceMode.title}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Text(
                text = "Untuk menjadikan HP ini sebagai pusat jaringan Posyandu Mawar Indah, tetapkan mode perangkat ke Mode Host.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            OutlinedButton(
                onClick = onActivateHostMode,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("host_server_activate_mode_button"),
            ) {
                Text("Tetapkan Sebagai Perangkat Host")
            }
        }
    }
}

@Composable
private fun DiagnosticAlertsSection(status: HostServerStatusSnapshot) {
    val alerts = buildList {
        if (!status.networkState.hasLocalNetwork && status.networkState.localIpAddress == null) {
            add(
                DiagnosticAlertItem(
                    title = "Wi-Fi atau Hotspot Belum Aktif",
                    message = "Aktifkan Wi-Fi router Posyandu atau Hotspot seluler pada perangkat Host agar Client dapat terhubung di jaringan lokal.",
                    isCritical = true,
                ),
            )
        } else if (status.networkState.localIpAddress == null) {
            add(
                DiagnosticAlertItem(
                    title = "IP Lokal Belum Diperoleh",
                    message = "Perangkat terdeteksi terhubung, namun sistem Android belum memperoleh alamat IPv4 jaringan lokal.",
                    isCritical = true,
                ),
            )
        }

        if (status.databaseHealth.status != DatabaseHealthStatus.READY) {
            add(
                DiagnosticAlertItem(
                    title = "Database Host Belum Siap",
                    message = status.databaseHealth.detailMessage,
                    isCritical = true,
                ),
            )
        }

        if (status.foregroundServiceTimeoutReached || status.errorCode == HostServerErrorCode.FGS_TIMEOUT_REACHED) {
            add(
                DiagnosticAlertItem(
                    title = "Batas Waktu Foreground Service Android 15+ Tercapai",
                    message = status.errorMessage ?: HostServerConstants.DATA_SYNC_FGS_POLICY_NOTE,
                    isCritical = true,
                ),
            )
        } else if (status.errorCode == HostServerErrorCode.FGS_START_NOT_ALLOWED) {
            add(
                DiagnosticAlertItem(
                    title = "Layanan Latar Depan Dibatasi Sistem",
                    message = status.errorMessage ?: "Android menolak memulai Foreground Service dari latar belakang. Buka aplikasi lalu tekan Mulai Server.",
                    isCritical = true,
                ),
            )
        } else if (status.errorCode == HostServerErrorCode.PORT_IN_USE && !status.errorMessage.isNullOrBlank()) {
            add(
                DiagnosticAlertItem(
                    title = "Port Server Gagal Digunakan",
                    message = status.errorMessage,
                    isCritical = true,
                ),
            )
        } else if (status.state == HostServerState.ERROR && !status.errorMessage.isNullOrBlank()) {
            add(
                DiagnosticAlertItem(
                    title = "Gangguan Server Lokal",
                    message = status.errorMessage,
                    isCritical = true,
                ),
            )
        } else if (status.state == HostServerState.STOPPED) {
            add(
                DiagnosticAlertItem(
                    title = "Server Belum Berjalan",
                    message = if (status.userExplicitlyStopped) {
                        "Server telah dihentikan oleh pengguna dan tidak akan menyala otomatis sampai Anda menekan Mulai Server."
                    } else {
                        "Tekan tombol Mulai Server untuk mengaktifkan REST API HTTPS lokal pada Foreground Service."
                    },
                    isCritical = false,
                ),
            )
        }
    }

    if (alerts.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            alerts.forEach { alert ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (alert.isCritical) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (alert.isCritical) {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = if (alert.isCritical) {
                                Icons.Outlined.ErrorOutline
                            } else {
                                Icons.Outlined.Dns
                            },
                            contentDescription = null,
                            tint = if (alert.isCritical) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = alert.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (alert.isCritical) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Text(
                                text = alert.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HostServerStatusCard(
    status: HostServerStatusSnapshot,
    selectedDeviceMode: DeviceMode,
    uptimeSeconds: Long,
) {
    val ipDisplay = status.displayIpAddress ?: status.networkState.localIpAddress ?: "Belum tersedia"
    val baseUrl = status.baseUrl() ?: "Belum aktif"

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (status.networkState.isReadyForLocalHost) {
                            Icons.Outlined.Wifi
                        } else {
                            Icons.Outlined.WifiOff
                        },
                        contentDescription = null,
                        tint = if (status.isRunning) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = "Diagnostik Server Host",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                PosMawarBadge(
                    text = status.state.label,
                    tone = serverStateBadgeTone(status.state),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            StatusMetricRow(
                label = "Status Peran Host",
                value = if (selectedDeviceMode == DeviceMode.HOST) {
                    "Aktif sebagai Perangkat Host"
                } else {
                    selectedDeviceMode.title
                },
            )
            StatusMetricRow(
                label = "Status Server Lokal",
                value = status.state.label,
            )
            StatusMetricRow(
                label = "Jaringan Lokal",
                value = status.networkState.statusSummary,
            )
            StatusMetricRow(
                label = "IP Lokal Perangkat",
                value = ipDisplay,
                monospace = true,
            )
            StatusMetricRow(
                label = "Port Server",
                value = "${status.port}",
                monospace = true,
            )
            StatusMetricRow(
                label = "URL Dasar API",
                value = baseUrl,
                monospace = true,
            )
            StatusMetricRow(
                label = "Waktu Aktif (Uptime)",
                value = if (status.isRunning) formatDuration(uptimeSeconds) else "00j 00m 00d",
                monospace = true,
            )
            StatusMetricRow(
                label = "Koneksi Aktif Saat Ini",
                value = "${status.activeConnections}",
            )
            StatusMetricRow(
                label = "ID Host (UUID Acak)",
                value = status.hostId.ifBlank { "-" },
                monospace = true,
            )
            StatusMetricRow(
                label = "Protokol & Engine",
                value = "HTTPS Only (Ktor Netty TLS)",
            )
            StatusMetricRow(
                label = "Pin Sertifikat SHA-256",
                value = status.certFingerprintSha256?.let {
                    HostCertificateManager.formatFingerprintForDisplay(it).take(35) + "…"
                } ?: "Belum dibuat",
                monospace = true,
            )
            StatusMetricRow(
                label = "Foreground Service",
                value = HostServerConstants.DATA_SYNC_FGS_POLICY_NOTE,
            )

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (status.databaseHealth.status == DatabaseHealthStatus.READY) {
                            Icons.Outlined.Storage
                        } else {
                            Icons.Outlined.ErrorOutline
                        },
                        contentDescription = null,
                        tint = if (status.databaseHealth.status == DatabaseHealthStatus.READY) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Database Host (SQLite v${status.databaseHealth.databaseVersion})",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = "${status.databaseHealth.status.label} • ${status.databaseHealth.detailMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HostServerControlsCard(
    status: HostServerStatusSnapshot,
    portInput: String,
    portValidationError: String?,
    onPortChange: (String) -> Unit,
    onStartClick: () -> Unit,
    onStopClick: () -> Unit,
    onRestartClick: () -> Unit,
) {
    val isBusy = status.state == HostServerState.STARTING || status.state == HostServerState.STOPPING

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Pengaturan & Kontrol Layanan",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            OutlinedTextField(
                value = portInput,
                onValueChange = onPortChange,
                enabled = !status.isRunning && !isBusy,
                label = { Text("Port Server Lokal (1024–65535)") },
                supportingText = {
                    Text(
                        text = portValidationError
                            ?: if (status.isRunning) {
                                "Hentikan atau gunakan Restart Server untuk mengganti port."
                            } else {
                                "Port standar PosMawar: 8787"
                            },
                    )
                },
                isError = portValidationError != null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("host_server_port_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onStartClick,
                    enabled = !status.isRunning && !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("host_server_start_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Mulai")
                }

                OutlinedButton(
                    onClick = onStopClick,
                    enabled = status.isRunning || status.foregroundServiceActive,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("host_server_stop_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Stop,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Hentikan")
                }
            }

            OutlinedButton(
                onClick = onRestartClick,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("host_server_restart_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Restart Server Lokal")
            }
        }
    }
}

@Composable
private fun EndpointSelfTestCard(
    isRunning: Boolean,
    baseUrl: String?,
    selfTest: HostSelfTestState,
    onRunSelfTest: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.NetworkCheck,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Uji Koneksi Endpoint Lokal",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            Text(
                text = "Memeriksa endpoint /api/v1/health, /api/v1/host/info, dan /api/v1/host/status secara langsung melalui HTTPS TLS Certificate Pinning.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                onClick = onRunSelfTest,
                enabled = isRunning && !selfTest.isTesting && baseUrl != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("host_server_selftest_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (selfTest.isTesting) "Menguji Koneksi HTTPS…" else "Uji Endpoint Server HTTPS Sekarang")
            }

            if (!selfTest.summary.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (selfTest.succeeded == true) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = selfTest.summary,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        listOfNotNull(
                            selfTest.healthPayload?.let { "GET /api/v1/health → $it" },
                            selfTest.infoPayload?.let { "GET /api/v1/host/info → $it" },
                            selfTest.statusPayload?.let { "GET /api/v1/host/status → $it" },
                        ).forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HostPairingManagementCard(
    isServerRunning: Boolean,
    pendingPairingCount: Int,
    activeConnectedCount: Int,
    onOpenHostPairingQr: () -> Unit,
    onOpenDeviceRequests: () -> Unit,
    onOpenConnectedDevices: () -> Unit,
    onRequestRotateCert: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Pairing QR & Perangkat Client (Tahap 5B)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Kelola QR undangan sekali pakai, persetujuan manual perangkat kader, pencabutan akses instan, dan rotasi sertifikat TLS Host.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = onOpenHostPairingQr,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("host_server_open_pairing_qr_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.QrCode2,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isServerRunning) "Tampilkan QR Pairing Host" else "Buka Panel QR Pairing Host")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenDeviceRequests,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("host_server_open_requests_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PendingActions,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Permintaan ($pendingPairingCount)")
                }

                OutlinedButton(
                    onClick = onOpenConnectedDevices,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("host_server_open_connected_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Devices,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Terhubung ($activeConnectedCount)")
                }
            }

            OutlinedButton(
                onClick = onRequestRotateCert,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("host_server_rotate_cert_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.VpnKey,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Rotasi Sertifikat TLS Host")
            }
        }
    }
}

@Composable
private fun HostUserAccessManagementCard(
    activeUserSession: ActiveUserSessionSnapshot?,
    userCount: Int,
    activeOpenSessionTitle: String?,
    onOpenUserLogin: () -> Unit,
    onOpenUserManagement: () -> Unit,
    onOpenRoleManagement: () -> Unit,
    onOpenUserAuditHistory: () -> Unit,
    onOpenSessions: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AdminPanelSettings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Pengguna, Kader, Peran & RBAC (Tahap 6A)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = if (activeUserSession != null) {
                    "Akun aktif: ${activeUserSession.fullName} (${activeUserSession.roleDisplayName}) • $userCount akun kader terdaftar di Host."
                } else {
                    "Identitas perangkat terpisah dari akun kader. Masuk sebagai Ketua Posyandu/Admin untuk mengelola akun, peran, dan hak akses ($userCount akun)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = onOpenUserManagement,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("host_server_open_users_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Person,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Kelola Akun Pengguna & Kader ($userCount)")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenRoleManagement,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("host_server_open_roles_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Peran & Izin")
                }

                OutlinedButton(
                    onClick = onOpenUserAuditHistory,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("host_server_open_audit_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Audit Akun")
                }
            }

            OutlinedButton(
                onClick = onOpenUserLogin,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("host_server_user_login_button"),
            ) {
                Text(if (activeUserSession != null) "Ganti Akun / Profil Aktif" else "Masuk / Atur Akun Ketua")
            }

            OutlinedButton(
                onClick = onOpenSessions,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("host_server_open_sessions_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.EventAvailable,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (!activeOpenSessionTitle.isNullOrBlank()) {
                        "Kelola Sesi Posyandu (Aktif: $activeOpenSessionTitle)"
                    } else {
                        "Kelola Sesi Posyandu (Tahap 7A)"
                    },
                )
            }
        }
    }
}

@Composable
private fun Stage5BSecurityBoundaryCard() {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Outlined.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Batasan Keamanan Tahap 5B, 6A & 7A",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "• Seluruh endpoint memakai HTTPS TLS Netty dengan Certificate Pinning SHA-256 tanpa fallback HTTP.\n• Kredensial pairing perangkat terpisah tegas dari sesi login pengguna (PIN PBKDF2-SHA256 + RBAC default-deny).\n• Tahap 7A membuka endpoint pengelolaan sesi Posyandu terotorisasi RBAC; antrean kunjungan, NIK, dan formulir medis belum dibuka pada tahap ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusMetricRow(
    label: String,
    value: String,
    monospace: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.46f),
        )
        Text(
            text = value,
            style = if (monospace) {
                MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
            } else {
                MaterialTheme.typography.bodyMedium
            },
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.54f),
        )
    }
}

private data class DiagnosticAlertItem(
    val title: String,
    val message: String,
    val isCritical: Boolean,
)

private fun serverStateBadgeTone(state: HostServerState): BadgeTone {
    return when (state) {
        HostServerState.RUNNING -> BadgeTone.SUCCESS
        HostServerState.STARTING -> BadgeTone.PRIMARY
        HostServerState.STOPPING -> BadgeTone.DEMO
        HostServerState.ERROR -> BadgeTone.ERROR
        HostServerState.STOPPED -> BadgeTone.NEUTRAL
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02dj %02dm %02dd", hours, minutes, seconds)
}
