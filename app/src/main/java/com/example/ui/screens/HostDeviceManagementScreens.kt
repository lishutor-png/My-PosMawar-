package com.example.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.Smartphone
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.pairing.PairedClientDeviceRecord
import com.example.core.pairing.PairingDeviceStatus
import com.example.core.pairing.PairingHistoryItem
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SectionHeaderRow
import com.example.ui.viewmodel.PairingViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.ui.theme.PosMawarThemeTokens

private enum class PendingDecisionType { APPROVE, REJECT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostDeviceRequestsScreen(
    viewModel: PairingViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var pendingConfirm by remember { mutableStateOf<Pair<PairedClientDeviceRecord, PendingDecisionType>?>(null) }

    pendingConfirm?.let { (device, decision) ->
        val isApprove = decision == PendingDecisionType.APPROVE
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            title = {
                Text(if (isApprove) "Setujui Perangkat Client?" else "Tolak Permintaan Client?")
            },
            text = {
                Text(
                    if (isApprove) {
                        "Perangkat '${device.deviceName} (${device.deviceModel})' akan diberi kredensial akses lokal Host PosMawar. Pastikan ini benar-benar HP kader Posyandu Mawar Indah."
                    } else {
                        "Permintaan dari '${device.deviceName} (${device.deviceModel})' akan ditolak dan tidak menerima token akses."
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isApprove) {
                            viewModel.approveDeviceRequest(device.clientDeviceId)
                        } else {
                            viewModel.rejectDeviceRequest(device.clientDeviceId)
                        }
                        pendingConfirm = null
                    },
                    colors = if (isApprove) {
                        ButtonDefaults.buttonColors()
                    } else {
                        ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(if (isApprove) "Ya, Setujui" else "Ya, Tolak")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingConfirm = null },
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
                        text = "Permintaan Perangkat",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("device_requests_back_button"),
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
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = "Antrean Persetujuan Manual Host",
                        subtitle = "Tidak ada persetujuan otomatis — kader Host harus memeriksa dan menyetujui tiap perangkat Client.",
                        badgeText = "${uiState.pendingRequests.size} MENUNGGU",
                        badgeTone = if (uiState.pendingRequests.isEmpty()) BadgeTone.NEUTRAL else BadgeTone.PRIMARY,
                    )
                }

                uiState.hostFeedbackMessage?.let { msg ->
                    item {
                        HostFeedbackBanner(message = msg, isError = false, onClear = viewModel::clearHostMessages)
                    }
                }
                uiState.hostErrorMessage?.let { msg ->
                    item {
                        HostFeedbackBanner(message = msg, isError = true, onClear = viewModel::clearHostMessages)
                    }
                }

                if (uiState.pendingRequests.isEmpty()) {
                    item {
                        EmptyDevicesCard(
                            icon = Icons.Outlined.PendingActions,
                            title = "Belum Ada Permintaan Pairing Baru",
                            description = "Ketika perangkat Client memindai QR undangan Host, permintaannya akan tampil di sini dalam status Menunggu Persetujuan.",
                        )
                    }
                } else {
                    items(uiState.pendingRequests, key = { it.clientDeviceId }) { device ->
                        PendingDeviceRequestCard(
                            device = device,
                            onApprove = { pendingConfirm = device to PendingDecisionType.APPROVE },
                            onReject = { pendingConfirm = device to PendingDecisionType.REJECT },
                        )
                    }
                }

                if (uiState.recentRejectedRequests.isNotEmpty()) {
                    item {
                        Text(
                            text = "Permintaan Ditolak",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    items(uiState.recentRejectedRequests, key = { "rej_${it.clientDeviceId}" }) { rejected ->
                        DeviceSummaryReadOnlyCard(device = rejected)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostConnectedDevicesScreen(
    viewModel: PairingViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var revokeTarget by remember { mutableStateOf<PairedClientDeviceRecord?>(null) }

    revokeTarget?.let { device ->
        AlertDialog(
            onDismissRequest = { revokeTarget = null },
            title = { Text("Cabut Akses Perangkat Client?") },
            text = {
                Text(
                    "Seluruh access token & refresh token milik '${device.deviceName} (${device.deviceModel})' akan langsung dinonaktifkan. Data peserta, keluarga, dan catatan layanan pada Host tetap utuh dan tidak dihapus.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.revokeConnectedDevice(device.clientDeviceId)
                        revokeTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Ya, Cabut Akses")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { revokeTarget = null },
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
                        text = "Perangkat Terhubung",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("connected_devices_back_button"),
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
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = "Daftar Perangkat Client Terdaftar",
                        subtitle = "Pencabutan akses langsung mematikan token perangkat tanpa menghapus data peserta atau layanan.",
                        badgeText = "${uiState.activeClientCount} AKTIF",
                        badgeTone = if (uiState.activeClientCount > 0) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                    )
                }

                uiState.hostFeedbackMessage?.let { msg ->
                    item {
                        HostFeedbackBanner(message = msg, isError = false, onClear = viewModel::clearHostMessages)
                    }
                }
                uiState.hostErrorMessage?.let { msg ->
                    item {
                        HostFeedbackBanner(message = msg, isError = true, onClear = viewModel::clearHostMessages)
                    }
                }

                if (uiState.connectedDevices.isEmpty()) {
                    item {
                        EmptyDevicesCard(
                            icon = Icons.Outlined.Devices,
                            title = "Belum Ada Perangkat Client Terhubung",
                            description = "Buat QR Undangan Pairing pada Host, pindai dari perangkat Client, lalu setujui permintaan perangkat secara manual.",
                        )
                    }
                } else {
                    items(uiState.connectedDevices, key = { it.clientDeviceId }) { device ->
                        ConnectedDeviceCard(
                            device = device,
                            onRevoke = { revokeTarget = device },
                        )
                    }
                }

                if (uiState.pairingHistory.isNotEmpty()) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Riwayat Audit Pairing & Keamanan",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    items(uiState.pairingHistory.take(25), key = { it.auditId }) { item ->
                        PairingAuditRowCard(item = item)
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingDeviceRequestCard(
    device: PairedClientDeviceRecord,
    onApprove: () -> Unit,
    onReject: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pending_device_card_${device.clientDeviceId}"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Smartphone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = device.deviceName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${device.deviceModel} • Android ${device.osVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                PosMawarBadge(
                    text = device.pairingStatus.label,
                    tone = BadgeTone.PRIMARY,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            DeviceDetailLine("ID Perangkat", device.clientDeviceId)
            DeviceDetailLine("IP Lokal", device.lastKnownIp ?: "-")
            DeviceDetailLine("Versi Aplikasi", device.appVersion)
            DeviceDetailLine("Waktu Permintaan", formatEpochTime(device.requestedAtEpochMs))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onApprove,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("approve_device_button_${device.clientDeviceId}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Setujui")
                }

                OutlinedButton(
                    onClick = onReject,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("reject_device_button_${device.clientDeviceId}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tolak")
                }
            }
        }
    }
}

@Composable
private fun ConnectedDeviceCard(
    device: PairedClientDeviceRecord,
    onRevoke: () -> Unit,
) {
    val isRevoked = device.pairingStatus == PairingDeviceStatus.REVOKED
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (isRevoked) {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("connected_device_card_${device.clientDeviceId}"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.deviceName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${device.deviceModel} • Android ${device.osVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PosMawarBadge(
                    text = device.pairingStatus.label,
                    tone = when (device.pairingStatus) {
                        PairingDeviceStatus.ACTIVE -> BadgeTone.SUCCESS
                        PairingDeviceStatus.APPROVED -> BadgeTone.PRIMARY
                        PairingDeviceStatus.REVOKED, PairingDeviceStatus.REJECTED -> BadgeTone.ERROR
                        PairingDeviceStatus.PENDING -> BadgeTone.DEMO
                    },
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            DeviceDetailLine("ID Perangkat", device.clientDeviceId)
            DeviceDetailLine("IP Terakhir", device.lastKnownIp ?: "-")
            DeviceDetailLine(
                "Tanggal Pairing",
                formatEpochTime(device.pairedAtEpochMs ?: device.approvedAtEpochMs ?: device.requestedAtEpochMs),
            )
            DeviceDetailLine("Aktivitas Terakhir", formatEpochTime(device.lastActivityEpochMs))
            device.revokedAtEpochMs?.let { revokedAt ->
                DeviceDetailLine("Dicabut Pada", formatEpochTime(revokedAt))
            }

            if (!isRevoked) {
                OutlinedButton(
                    onClick = onRevoke,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("revoke_device_button_${device.clientDeviceId}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Block,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Cabut Akses Perangkat Ini")
                }
            }
        }
    }
}

@Composable
private fun DeviceSummaryReadOnlyCard(device: PairedClientDeviceRecord) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${device.deviceName} (${device.deviceModel})",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "${device.clientDeviceId} • ${formatEpochTime(device.lastActivityEpochMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PosMawarBadge(text = device.pairingStatus.label, tone = BadgeTone.ERROR)
        }
    }
}

@Composable
private fun PairingAuditRowCard(item: PairingHistoryItem) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.action,
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                    color = PosMawarThemeTokens.semantic.primaryText,
                )
                Text(
                    text = formatEpochTime(item.createdAtEpochMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = item.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            item.deviceId?.let { did ->
                Text(
                    text = "Device ID: $did",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EmptyDevicesCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HostFeedbackBanner(
    message: String,
    isError: Boolean,
    onClear: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onClear,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Tutup")
            }
        }
    }
}

@Composable
private fun DeviceDetailLine(label: String, value: String) {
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

private fun formatEpochTime(epochMs: Long): String {
    val formatter = SimpleDateFormat("dd MMM yyyy HH:mm:ss", Locale.forLanguageTag("id-ID"))
    return formatter.format(Date(epochMs))
}
