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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.PairingInvitationSnapshot
import com.example.core.pairing.PairingInvitationStatus
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarQrCodeView
import com.example.ui.components.SectionHeaderRow
import com.example.ui.viewmodel.PairingUiState
import com.example.ui.viewmodel.PairingViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostPairingQrScreen(
    viewModel: PairingViewModel,
    onOpenHostServer: () -> Unit,
    onOpenDeviceRequests: () -> Unit,
    onOpenConnectedDevices: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "QR Pairing Host",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("host_pairing_back_button"),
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
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = "Undangan Pairing Perangkat Kader",
                        subtitle = "Tahap 5B • HTTPS TLS lokal dengan token undangan sekali pakai",
                        badgeText = if (uiState.serverStatus.isRunning) "HTTPS AKTIF" else "OFFLINE",
                        badgeTone = if (uiState.serverStatus.isRunning) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                    )
                }

                uiState.hostFeedbackMessage?.let { feedback ->
                    item {
                        PairingNoticeSurface(
                            message = feedback,
                            isError = false,
                            onDismiss = viewModel::clearHostMessages,
                        )
                    }
                }

                uiState.hostErrorMessage?.let { err ->
                    item {
                        PairingNoticeSurface(
                            message = err,
                            isError = true,
                            onDismiss = viewModel::clearHostMessages,
                        )
                    }
                }

                if (!uiState.serverStatus.isRunning) {
                    item {
                        ServerRequiredWarningCard(onOpenHostServer = onOpenHostServer)
                    }
                }

                item {
                    InvitationQrCard(
                        uiState = uiState,
                        onGenerateInvitation = viewModel::generateHostInvitation,
                        onCancelInvitation = viewModel::cancelHostInvitation,
                    )
                }

                item {
                    HostPairingShortcutsCard(
                        pendingCount = uiState.pendingRequests.size,
                        activeDeviceCount = uiState.activeClientCount,
                        onOpenDeviceRequests = onOpenDeviceRequests,
                        onOpenConnectedDevices = onOpenConnectedDevices,
                    )
                }

                item {
                    PairingSeparationInfoCard()
                }

                item {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun ServerRequiredWarningCard(
    onOpenHostServer: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Dns,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
                Text(
                    text = "Server HTTPS Host Belum Berjalan",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Text(
                text = "Nyalakan Server Lokal Host (HTTPS TLS) terlebih dahulu agar perangkat Client dapat mengirim permintaan pairing lewat jaringan Wi-Fi/Hotspot lokal.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            OutlinedButton(
                onClick = onOpenHostServer,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("host_pairing_open_server_button"),
            ) {
                Text("Buka Pengelola Server Host")
            }
        }
    }
}

@Composable
private fun InvitationQrCard(
    uiState: PairingUiState,
    onGenerateInvitation: () -> Unit,
    onCancelInvitation: () -> Unit,
) {
    val invitation = uiState.activeInvitation
    val remaining = uiState.invitationRemainingSeconds
    val isActiveUsable = invitation != null &&
        invitation.status == PairingInvitationStatus.ACTIVE &&
        remaining > 0L

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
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
                        imageVector = Icons.Outlined.QrCode2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "QR Koneksi Host (POSMAWAR:PAIR)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                PosMawarBadge(
                    text = invitation?.status?.label ?: "Belum Dibuat",
                    tone = when (invitation?.status) {
                        PairingInvitationStatus.ACTIVE -> if (remaining > 30L) BadgeTone.SUCCESS else BadgeTone.ERROR
                        PairingInvitationStatus.CONSUMED -> BadgeTone.PRIMARY
                        PairingInvitationStatus.EXPIRED, PairingInvitationStatus.CANCELLED -> BadgeTone.ERROR
                        null -> BadgeTone.NEUTRAL
                    },
                )
            }

            if (isActiveUsable && invitation != null) {
                PosMawarQrCodeView(
                    payload = invitation.qrPayloadString,
                    contentDescription = "Kode QR Koneksi Host PosMawar untuk pairing perangkat Client",
                    size = 240.dp,
                    modifier = Modifier.testTag("host_pairing_qr_view"),
                )

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (remaining <= 30L) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Sisa Masa Berlaku QR",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = formatCountdown(remaining),
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                            fontWeight = FontWeight.Bold,
                            color = if (remaining <= 30L) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.testTag("host_pairing_countdown_text"),
                        )
                    }
                }

                InvitationMetadataBox(invitation = invitation)
            } else {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            text = when (invitation?.status) {
                                PairingInvitationStatus.CONSUMED ->
                                    "Undangan sebelumnya telah digunakan (sekali pakai). Buat QR undangan baru untuk perangkat berikutnya."
                                PairingInvitationStatus.EXPIRED ->
                                    "QR undangan sebelumnya sudah kedaluwarsa. Tekan Buat QR Undangan Baru untuk mengundang Client."
                                PairingInvitationStatus.CANCELLED ->
                                    "QR undangan aktif telah dibatalkan. Buat QR baru jika ingin melakukan pairing."
                                else ->
                                    "Belum ada QR undangan aktif. Tekan tombol di bawah untuk membuat QR undangan sementara (berlaku 3 menit)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onGenerateInvitation,
                    enabled = uiState.serverStatus.isRunning,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("host_pairing_generate_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isActiveUsable) "Buat Ulang QR" else "Buat QR Undangan Baru")
                }

                if (isActiveUsable) {
                    OutlinedButton(
                        onClick = onCancelInvitation,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier
                            .weight(0.9f)
                            .height(48.dp)
                            .testTag("host_pairing_cancel_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Cancel,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Batalkan QR")
                    }
                }
            }
        }
    }
}

@Composable
private fun InvitationMetadataBox(invitation: PairingInvitationSnapshot) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MetadataRow("URL HTTPS Lokal", "https://${invitation.hostIp}:${invitation.port}")
            MetadataRow("Host UUID", invitation.hostUuid)
            MetadataRow("ID Undangan", invitation.invitationId)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            Text(
                text = "SHA-256 Pin Sertifikat TLS",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = HostCertificateManager.formatFingerprintForDisplay(invitation.certFingerprintSha256),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun HostPairingShortcutsCard(
    pendingCount: Int,
    activeDeviceCount: Int,
    onOpenDeviceRequests: () -> Unit,
    onOpenConnectedDevices: () -> Unit,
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
                text = "Pengelolaan Persetujuan & Perangkat Client",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            OutlinedButton(
                onClick = onOpenDeviceRequests,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("host_pairing_open_requests_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.PendingActions,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Permintaan Perangkat ($pendingCount Menunggu)")
            }
            OutlinedButton(
                onClick = onOpenConnectedDevices,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("host_pairing_open_connected_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Devices,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Perangkat Terhubung ($activeDeviceCount Aktif)")
            }
        }
    }
}

@Composable
private fun PairingSeparationInfoCard() {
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
                imageVector = Icons.Outlined.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Pemisahan QR & Keamanan Pairing",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "• QR Koneksi Host memakai prefix POSMAWAR:PAIR:v1: dan terpisah sepenuhnya dari QR Identitas Peserta (POSMAWAR:PID:).\n• QR undangan hanya berlaku 3 menit, sekali pakai, dan tidak memuat NIK atau data peserta.\n• Client baru hanya memperoleh akses setelah Host menekan Setujui secara manual.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PairingNoticeSurface(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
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
                MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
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
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp),
            ) {
                Text("Tutup")
            }
        }
    }
}

@Composable
private fun MetadataRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.6f),
            textAlign = TextAlign.End,
        )
    }
}

private fun formatCountdown(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val mins = safe / 60L
    val secs = safe % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
