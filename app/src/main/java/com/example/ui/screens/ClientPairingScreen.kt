package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.pairing.ClientPairingUiSnapshot
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.PairingDeviceStatus
import com.example.core.qr.PosMawarQrCodec
import com.example.core.sync.SyncStatusSnapshot
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SectionHeaderRow
import com.example.ui.components.SyncStatusBannerCard
import com.example.ui.viewmodel.PairingViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientPairingScreen(
    viewModel: PairingViewModel,
    activeUserSession: ActiveUserSessionSnapshot? = null,
    onOpenUserLogin: () -> Unit = {},
    onOpenUserProfile: () -> Unit = {},
    onOpenSessions: () -> Unit = {},
    onOpenQueues: () -> Unit = {},
    syncStatus: SyncStatusSnapshot? = null,
    onCheckSyncConnection: () -> Unit = {},
    onOpenSyncStatus: () -> Unit = {},
    onOpenPendingMutations: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val clientSnap = uiState.clientPairingState

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    var manualQrInput by remember { mutableStateOf("") }
    var customDeviceName by remember { mutableStateOf("") }
    var lastScannedQr by remember { mutableStateOf<String?>(null) }
    var lastScanAtMs by remember { mutableLongStateOf(0L) }
    var showClearDialog by remember { mutableStateOf(false) }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Hapus Kredensial Pairing Lokal?") },
            text = {
                Text("Perangkat Client ini tidak lagi menyimpan token Host dan perlu memindai QR undangan baru untuk terhubung kembali.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearClientPairing()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Ya, Hapus")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Batal")
                }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Pairing Perangkat Client",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("client_pairing_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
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
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = "Hubungkan HP Kader ke Host Lokal",
                        subtitle = "Tahap 5B • HTTPS TLS Certificate Pinning wajib untuk seluruh pertukaran token",
                        badgeText = clientStatusBadgeText(clientSnap),
                        badgeTone = clientStatusBadgeTone(clientSnap),
                    )
                }

                clientSnap.errorMessage?.let { err ->
                    item {
                        ClientFeedbackSurface(message = err, isError = true)
                    }
                }

                clientSnap.statusMessage?.let { info ->
                    item {
                        ClientFeedbackSurface(message = info, isError = false)
                    }
                }

                item {
                    ClientPairingStatusCard(
                        snapshot = clientSnap,
                        isBusy = uiState.isClientBusy,
                        onVerifyConnection = viewModel::verifyClientConnection,
                        onRefreshToken = viewModel::refreshClientToken,
                        onRequestClear = { showClearDialog = true },
                    )
                }

                if (syncStatus != null) {
                    item {
                        SyncStatusBannerCard(
                            syncStatus = syncStatus,
                            deviceMode = com.example.core.model.DeviceMode.CLIENT,
                            onCheckConnection = onCheckSyncConnection,
                            onOpenSyncStatus = onOpenSyncStatus,
                            onOpenPendingMutations = onOpenPendingMutations,
                        )
                    }
                }

                if (clientSnap.isPaired) {
                    item {
                        ClientHostAddressUpdateCard(
                            currentIp = clientSnap.hostIp.orEmpty(),
                            currentPort = clientSnap.hostPort ?: 8443,
                            isBusy = uiState.isClientBusy,
                            onSaveAddress = { ip, port ->
                                viewModel.updatePairedHostAddress(newHostIp = ip, newHostPort = port)
                            },
                        )
                    }
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Person,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "Sesi Akun Kader di Perangkat Ini",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    text = if (activeUserSession != null) {
                                        "Masuk sebagai: ${activeUserSession.fullName} (${activeUserSession.roleDisplayName}). Sesi pengguna terpisah dari pairing perangkat sehingga kader dapat berganti akun tanpa melepas pairing."
                                    } else {
                                        "Perangkat sudah terhubung ke Host, namun belum ada kader yang masuk. Masuk dengan username & PIN agar hak akses sesuai peran akun."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(
                                    onClick = if (activeUserSession != null) onOpenUserProfile else onOpenUserLogin,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("client_pairing_user_auth_button"),
                                ) {
                                    Text(
                                        if (activeUserSession != null) "Profil / Ganti Akun Kader" else "Masuk Akun Kader (HTTPS)",
                                    )
                                }
                                if (activeUserSession != null) {
                                    OutlinedButton(
                                        onClick = onOpenSessions,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("client_pairing_open_sessions_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.EventAvailable,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Lihat Sesi Posyandu (HTTPS)")
                                    }
                                    OutlinedButton(
                                        onClick = onOpenQueues,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("client_pairing_open_queues_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ConfirmationNumber,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Buka Antrean Kunjungan (HTTPS)")
                                    }
                                }
                            }
                        }
                    }
                }

                if (clientSnap.isWaitingApproval) {
                    item {
                        WaitingApprovalCard(
                            onCancelWaiting = viewModel::cancelClientWaiting,
                        )
                    }
                }

                item {
                    ClientQrScannerCard(
                        hasCameraPermission = hasCameraPermission,
                        inlineErrorMessage = clientSnap.errorMessage,
                        inlineStatusMessage = if (uiState.isClientBusy) {
                            "Menghubungi Host HTTPS…"
                        } else {
                            clientSnap.statusMessage
                        },
                        onRequestCameraPermission = {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        onQrDecoded = { decoded ->
                            val nowMs = System.currentTimeMillis()
                            val isSameWithinCooldown = decoded == lastScannedQr && (nowMs - lastScanAtMs) < 2500L
                            if (!uiState.isClientBusy && !clientSnap.isWaitingApproval && !isSameWithinCooldown) {
                                lastScannedQr = decoded
                                lastScanAtMs = nowMs
                                manualQrInput = decoded
                                viewModel.submitClientPairingQr(
                                    rawQrText = decoded,
                                    customDeviceName = customDeviceName.ifBlank { null },
                                )
                            }
                        },
                    )
                }

                item {
                    ManualPairingCard(
                        deviceName = customDeviceName,
                        onDeviceNameChange = { customDeviceName = it },
                        qrInput = manualQrInput,
                        onQrInputChange = { manualQrInput = it },
                        isBusy = uiState.isClientBusy,
                        isDiagnosing = uiState.isDiagnosingClientHost,
                        inlineErrorMessage = clientSnap.errorMessage,
                        inlineStatusMessage = clientSnap.statusMessage,
                        diagnosticMessage = uiState.clientDiagnosticMessage,
                        diagnosticIsError = uiState.clientDiagnosticIsError,
                        onSubmit = {
                            lastScannedQr = manualQrInput
                            lastScanAtMs = System.currentTimeMillis()
                            viewModel.submitClientPairingQr(
                                rawQrText = manualQrInput,
                                customDeviceName = customDeviceName.ifBlank { null },
                            )
                        },
                        onDiagnose = {
                            viewModel.diagnoseClientHost(manualQrInput)
                        },
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun ClientPairingStatusCard(
    snapshot: ClientPairingUiSnapshot,
    isBusy: Boolean,
    onVerifyConnection: () -> Unit,
    onRefreshToken: () -> Unit,
    onRequestClear: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (snapshot.isPaired) {
                            Icons.Outlined.VerifiedUser
                        } else {
                            Icons.Outlined.Lock
                        },
                        contentDescription = null,
                        tint = if (snapshot.isPaired) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = "Status Kredensial Client",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                PosMawarBadge(
                    text = clientStatusBadgeText(snapshot),
                    tone = clientStatusBadgeTone(snapshot),
                )
            }

            if (snapshot.isPaired) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ClientMetricRow("ID Client", snapshot.clientDeviceId ?: "-")
                ClientMetricRow("Host PosMawar", snapshot.hostName ?: "-")
                ClientMetricRow("Host UUID", snapshot.hostUuid ?: "-")
                ClientMetricRow(
                    "Alamat HTTPS Host",
                    if (snapshot.hostIp != null && snapshot.hostPort != null) {
                        "https://${snapshot.hostIp}:${snapshot.hostPort}"
                    } else {
                        "-"
                    },
                )
                snapshot.pinnedCertFingerprintSha256?.let { fp ->
                    ClientMetricRow(
                        "Pin SHA-256 TLS",
                        HostCertificateManager.formatFingerprintForDisplay(fp).take(35) + "…",
                    )
                }
                snapshot.accessTokenExpiresAtEpochMs?.let { exp ->
                    ClientMetricRow("Access Token Hingga", formatClientTime(exp))
                }
                snapshot.lastVerifiedAtEpochMs?.let { verified ->
                    ClientMetricRow("Verifikasi Terakhir", formatClientTime(verified))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onVerifyConnection,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("client_verify_status_button"),
                    ) {
                        Text("Cek Status Host")
                    }
                    OutlinedButton(
                        onClick = onRefreshToken,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("client_refresh_token_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Autorenew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Rotasi Token")
                    }
                }

                OutlinedButton(
                    onClick = onRequestClear,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("client_clear_pairing_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Putuskan & Hapus Kredensial Lokal")
                }
            } else {
                Text(
                    text = "Perangkat ini belum dipasangkan dengan Host PosMawar. Pindai QR Undangan Host (POSMAWAR:PAIR:V2 / v1) atau tempel payload undangan di bawah.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ClientHostAddressUpdateCard(
    currentIp: String,
    currentPort: Int,
    isBusy: Boolean,
    onSaveAddress: (String, Int?) -> Unit,
) {
    var ipInput by remember(currentIp) { mutableStateOf(currentIp) }
    var portInput by remember(currentPort) { mutableStateOf(currentPort.toString()) }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("client_update_host_address_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Perbarui Alamat IP Host (Tanpa Pairing Ulang)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Jika IP Wi-Fi/hotspot Host berubah, perbarui IP di sini. Token pairing, pin TLS SHA-256, dan antrean mutasi offline tetap dipertahankan.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = ipInput,
                    onValueChange = { ipInput = it },
                    label = { Text("IP Host Baru") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1.7f)
                        .testTag("client_update_host_ip_input"),
                )
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text("Port") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("client_update_host_port_input"),
                )
            }
            Button(
                onClick = { onSaveAddress(ipInput, portInput.toIntOrNull()) },
                enabled = ipInput.isNotBlank() && !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("client_update_host_ip_button"),
            ) {
                Text("Verifikasi & Simpan Alamat Host")
            }
        }
    }
}

@Composable
private fun WaitingApprovalCard(
    onCancelWaiting: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 3.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Menunggu Persetujuan Manual Host",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Permintaan telah diterima Host melalui HTTPS. Minta pengelola Host membuka Permintaan Perangkat lalu tekan Setujui.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedButton(
                onClick = onCancelWaiting,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("client_cancel_waiting_button"),
            ) {
                Text("Hentikan Pemantauan")
            }
        }
    }
}

@Composable
private fun ClientQrScannerCard(
    hasCameraPermission: Boolean,
    inlineErrorMessage: String? = null,
    inlineStatusMessage: String? = null,
    onRequestCameraPermission: () -> Unit,
    onQrDecoded: (String) -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.QrCodeScanner,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Pindai QR Koneksi Host",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (hasCameraPermission) {
                ClientPairingCameraBox(onQrDetected = onQrDecoded)
                Text(
                    text = "Arahkan kamera ke layar QR Pairing Host. QR Identitas Peserta (POSMAWAR:PID:...) akan ditolak otomatis demi keamanan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp),
                        )
                        Text(
                            text = "Izinkan akses kamera untuk memindai QR undangan langsung dari perangkat Host.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = onRequestCameraPermission,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("client_grant_camera_button"),
                        ) {
                            Text("Izinkan Akses Kamera")
                        }
                    }
                }
            }

            if (!inlineErrorMessage.isNullOrBlank()) {
                ClientFeedbackSurface(message = inlineErrorMessage, isError = true)
            } else if (!inlineStatusMessage.isNullOrBlank()) {
                ClientFeedbackSurface(message = inlineStatusMessage, isError = false)
            }
        }
    }
}

@Composable
private fun ManualPairingCard(
    deviceName: String,
    onDeviceNameChange: (String) -> Unit,
    qrInput: String,
    onQrInputChange: (String) -> Unit,
    isBusy: Boolean,
    isDiagnosing: Boolean = false,
    inlineErrorMessage: String? = null,
    inlineStatusMessage: String? = null,
    diagnosticMessage: String? = null,
    diagnosticIsError: Boolean = false,
    onSubmit: () -> Unit,
    onDiagnose: () -> Unit = {},
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Input / Verifikasi QR Koneksi Manual",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = deviceName,
                onValueChange = onDeviceNameChange,
                label = { Text("Label Perangkat Kader (Opsional)") },
                placeholder = { Text("Misal: Meja Timbang 1") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("client_device_name_input"),
            )
            OutlinedTextField(
                value = qrInput,
                onValueChange = onQrInputChange,
                label = { Text("Payload QR Host (POSMAWAR:PAIR:V2 / v1)") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("client_manual_qr_input"),
            )
            Button(
                onClick = onSubmit,
                enabled = qrInput.isNotBlank() && !isBusy && !isDiagnosing,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("client_submit_qr_button"),
            ) {
                Text(if (isBusy) "Menghubungi Host HTTPS…" else "Kirim Permintaan Pairing (HTTPS)")
            }
            OutlinedButton(
                onClick = onDiagnose,
                enabled = qrInput.isNotBlank() && !isBusy && !isDiagnosing,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("client_diagnose_host_button"),
            ) {
                Text(if (isDiagnosing) "Menguji Koneksi…" else "Uji Koneksi ke Host")
            }
            if (!inlineErrorMessage.isNullOrBlank()) {
                ClientFeedbackSurface(message = inlineErrorMessage, isError = true)
            } else if (!inlineStatusMessage.isNullOrBlank()) {
                ClientFeedbackSurface(message = inlineStatusMessage, isError = false)
            }
            if (!diagnosticMessage.isNullOrBlank()) {
                ClientFeedbackSurface(message = diagnosticMessage, isError = diagnosticIsError)
            }
        }
    }
}

@Composable
private fun ClientFeedbackSurface(
    message: String,
    isError: Boolean,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        },
        border = BorderStroke(
            1.dp,
            if (isError) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun ClientMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.58f),
        )
    }
}

@Composable
private fun ClientPairingCameraBox(
    onQrDetected: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnQrDetected by rememberUpdatedState(onQrDetected)
    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose { analyzerExecutor.shutdown() }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
            .clip(MaterialTheme.shapes.medium),
    ) {
        AndroidView(
            factory = { viewContext ->
                val previewView = PreviewView(viewContext).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                }
                val cameraProviderFuture = ProcessCameraProvider.getInstance(viewContext)
                cameraProviderFuture.addListener(
                    {
                        val cameraProvider = runCatching { cameraProviderFuture.get() }.getOrNull()
                            ?: return@addListener
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val resolutionSelector = ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(1280, 720),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                ),
                            )
                            .build()
                        val analysis = ImageAnalysis.Builder()
                            .setResolutionSelector(resolutionSelector)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                            .build()
                            .also { imageAnalysis ->
                                imageAnalysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                                    try {
                                        val yPlane = imageProxy.planes.firstOrNull()
                                        if (yPlane != null) {
                                            val buffer = yPlane.buffer
                                            val bytes = ByteArray(buffer.remaining())
                                            buffer.get(bytes)
                                            val decoded = PosMawarQrCodec.decodeFromYPlane(
                                                yBytes = bytes,
                                                rowStride = yPlane.rowStride,
                                                width = imageProxy.width,
                                                height = imageProxy.height,
                                            )
                                            if (!decoded.isNullOrBlank()) {
                                                ContextCompat.getMainExecutor(context).execute {
                                                    currentOnQrDetected(decoded)
                                                }
                                            }
                                        }
                                    } finally {
                                        imageProxy.close()
                                    }
                                }
                            }
                        runCatching {
                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis,
                            )
                        }
                    },
                    ContextCompat.getMainExecutor(viewContext),
                )
                previewView
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private fun clientStatusBadgeText(snapshot: ClientPairingUiSnapshot): String {
    return when (snapshot.pairingStatus) {
        PairingDeviceStatus.ACTIVE -> "TERHUBUNG"
        PairingDeviceStatus.PENDING -> "MENUNGGU HOST"
        PairingDeviceStatus.REVOKED -> "AKSES DICABUT"
        PairingDeviceStatus.REJECTED -> "DITOLAK"
        else -> if (snapshot.isWaitingApproval) "MENUNGGU HOST" else "BELUM PAIRING"
    }
}

private fun clientStatusBadgeTone(snapshot: ClientPairingUiSnapshot): BadgeTone {
    return when (snapshot.pairingStatus) {
        PairingDeviceStatus.ACTIVE -> BadgeTone.SUCCESS
        PairingDeviceStatus.PENDING -> BadgeTone.PRIMARY
        PairingDeviceStatus.REVOKED, PairingDeviceStatus.REJECTED -> BadgeTone.ERROR
        else -> if (snapshot.isWaitingApproval) BadgeTone.PRIMARY else BadgeTone.NEUTRAL
    }
}

private fun formatClientTime(epochMs: Long): String {
    val formatter = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.forLanguageTag("id-ID"))
    return formatter.format(Date(epochMs))
}
