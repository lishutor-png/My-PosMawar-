package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.pairing.PairedClientDeviceRecord
import com.example.core.pairing.PairingDeviceStatus
import com.example.core.pairing.PairingInvitationSnapshot
import com.example.core.pairing.PairingInvitationStatus
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarCard
import com.example.ui.components.PosMawarHeaderBar
import com.example.ui.components.PosMawarQrCodeView
import com.example.ui.components.PosMawarStatusNotice
import com.example.ui.theme.PosMawarDarkText
import com.example.ui.theme.PosMawarMutedText
import com.example.ui.theme.PosMawarPrimaryBlue
import com.example.ui.theme.PosMawarThemeTokens
import com.example.ui.theme.PosMawarWhite
import com.example.ui.viewmodel.PairingUiState
import com.example.ui.viewmodel.PairingViewModel
import java.util.Locale

/**
 * Halaman Hubungkan Perangkat Kader (area Ketua Posyandu).
 * - Mendukung Reusable QR Pairing: satu QR dapat dipindai berulang kali oleh banyak
 *   perangkat Kader selama pendaftaran masih dibuka.
 * - Setiap perangkat tetap memperoleh identitas dan kredensial autentikasi unik setelah
 *   disetujui Host (tidak ada token akses bersama).
 * - QR tidak menghilang hanya karena satu perangkat sudah memindai.
 * - Ketua dapat menutup pendaftaran, membuka kembali pendaftaran, atau memperbarui QR
 *   kapan saja tanpa memutus perangkat yang sudah terhubung.
 */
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

    HostPairingQrContent(
        uiState = uiState,
        onGenerateInvitation = viewModel::activateReusableInvitation,
        onCancelInvitation = viewModel::closeRegistration,
        onRefreshInvitation = viewModel::refreshReusableInvitation,
        onReopenRegistration = viewModel::reopenRegistration,
        onSelectHostIp = viewModel::selectQrHostIp,
        onDismissMessages = viewModel::clearHostMessages,
        onOpenHostServer = onOpenHostServer,
        onOpenDeviceRequests = onOpenDeviceRequests,
        onOpenConnectedDevices = onOpenConnectedDevices,
        onBack = onBack,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HostPairingQrContent(
    uiState: PairingUiState,
    onGenerateInvitation: () -> Unit,
    onCancelInvitation: () -> Unit,
    onDismissMessages: () -> Unit,
    onOpenHostServer: () -> Unit,
    onOpenDeviceRequests: () -> Unit,
    onOpenConnectedDevices: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRefreshInvitation: () -> Unit = onGenerateInvitation,
    onReopenRegistration: () -> Unit = onGenerateInvitation,
    onSelectHostIp: (String) -> Unit = {},
) {
    var showFullscreenQr by remember { mutableStateOf(false) }

    val semantic = PosMawarThemeTokens.semantic
    val isHostRunning = uiState.serverStatus.isRunning
    val invitation = uiState.activeInvitation
    val remaining = uiState.invitationRemainingSeconds
    val isExpired = invitation != null && (
        invitation.status == PairingInvitationStatus.EXPIRED ||
            (invitation.status == PairingInvitationStatus.ACTIVE && remaining <= 0L)
        )
    val isClosed = invitation != null && invitation.status == PairingInvitationStatus.CANCELLED
    val activeInvitation = if (
        isHostRunning &&
        invitation != null &&
        invitation.status == PairingInvitationStatus.ACTIVE &&
        remaining > 0L
    ) {
        invitation
    } else {
        null
    }
    val currentHostIp = uiState.serverStatus.displayIpAddress
    val hasIpMismatch = activeInvitation != null &&
        !currentHostIp.isNullOrBlank() &&
        activeInvitation.hostIp != currentHostIp

    val activeConnectedDevices = remember(uiState.connectedDevices) {
        uiState.connectedDevices.filter {
            it.pairingStatus == PairingDeviceStatus.ACTIVE ||
                it.pairingStatus == PairingDeviceStatus.APPROVED
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("host_pairing_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PosMawarHeaderBar(
                title = "Hubungkan Perangkat Kader",
                onBack = onBack,
                backTestTag = "host_pairing_back_button",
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
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
                    .testTag("host_pairing_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Keterangan singkat & badge status Host + status pendaftaran + jumlah perangkat
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Pindai QR ini menggunakan perangkat Kader.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PosMawarBadge(
                                text = if (isHostRunning) "Host Aktif" else "Host Tidak Aktif",
                                tone = if (isHostRunning) BadgeTone.SUCCESS else BadgeTone.ERROR,
                                modifier = Modifier.testTag("host_pairing_status_badge"),
                            )
                            PosMawarBadge(
                                text = when {
                                    activeInvitation != null -> "Pendaftaran Terbuka"
                                    isExpired -> "QR Kedaluwarsa"
                                    else -> "Pendaftaran Ditutup"
                                },
                                tone = when {
                                    activeInvitation != null -> BadgeTone.SUCCESS
                                    isExpired -> BadgeTone.WARNING
                                    else -> BadgeTone.NEUTRAL
                                },
                                modifier = Modifier.testTag("host_pairing_registration_badge"),
                            )
                            PosMawarBadge(
                                text = "Perangkat terhubung: ${uiState.activeClientCount}",
                                tone = BadgeTone.PRIMARY,
                                modifier = Modifier.testTag("host_pairing_connected_count"),
                            )
                        }
                    }
                }

                // Pesan umpan balik singkat
                uiState.hostFeedbackMessage?.let { feedback ->
                    item {
                        PosMawarStatusNotice(
                            title = "Status Diperbarui",
                            message = feedback,
                            icon = Icons.Outlined.CheckCircle,
                            tone = BadgeTone.SUCCESS,
                            action = {
                                TextButton(
                                    onClick = onDismissMessages,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Tutup", color = semantic.onSuccessContainer)
                                }
                            },
                        )
                    }
                }

                uiState.hostErrorMessage?.let { err ->
                    item {
                        PosMawarStatusNotice(
                            title = "Perlu Perhatian",
                            message = err,
                            icon = Icons.Outlined.ErrorOutline,
                            tone = BadgeTone.ERROR,
                            action = {
                                TextButton(
                                    onClick = onDismissMessages,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Tutup", color = semantic.onErrorContainer)
                                }
                            },
                        )
                    }
                }

                // Area utama: QR Code Reusable / Status Host Tidak Aktif / Kedaluwarsa / Ditutup
                item {
                    when {
                        !isHostRunning -> {
                            PosMawarStatusNotice(
                                title = "Host Tidak Aktif",
                                message = "QR pairing tidak dapat digunakan saat Host berhenti. Aktifkan Server Host terlebih dahulu.",
                                icon = Icons.Outlined.Dns,
                                tone = BadgeTone.ERROR,
                                modifier = Modifier.testTag("host_pairing_inactive_notice"),
                                action = {
                                    Button(
                                        onClick = onOpenHostServer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("host_pairing_open_server_button"),
                                    ) {
                                        Text("Buka Server Host")
                                    }
                                },
                            )
                        }

                        activeInvitation != null -> {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (hasIpMismatch) {
                                    PosMawarStatusNotice(
                                        title = "Alamat IP Host Berubah",
                                        message = "QR ini masih memakai IP lama (${activeInvitation.hostIp}), sedangkan Host sekarang berada di $currentHostIp. Perbarui QR agar Kader dapat langsung terhubung.",
                                        icon = Icons.Outlined.ErrorOutline,
                                        tone = BadgeTone.WARNING,
                                        modifier = Modifier.testTag("host_pairing_ip_mismatch_notice"),
                                        action = {
                                            Button(
                                                onClick = onRefreshInvitation,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("host_pairing_ip_mismatch_refresh_button"),
                                            ) {
                                                Text("Perbarui QR ke IP Baru")
                                            }
                                        },
                                    )
                                }
                                // QR Code bersih hitam-putih pada bidang putih dengan quiet zone lega
                                PosMawarQrCodeView(
                                    payload = activeInvitation.qrPayloadString,
                                    contentDescription = "QR koneksi untuk perangkat Kader. Ketuk untuk memperbesar.",
                                    size = 236.dp,
                                    quietZone = 10.dp,
                                    showBorder = true,
                                    onClick = { showFullscreenQr = true },
                                    modifier = Modifier.testTag("host_pairing_qr_view"),
                                )

                                // Masa berlaku QR ditampilkan ringkas
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Berlaku selama",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = formatCountdown(remaining),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = if (remaining <= 60L) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            semantic.primaryText
                                        },
                                        modifier = Modifier.testTag("host_pairing_countdown_text"),
                                    )
                                }

                                // Petunjuk memperbesar QR yang mudah diketuk (target sentuh min 48dp)
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clickable(
                                            role = Role.Button,
                                            onClick = { showFullscreenQr = true },
                                        )
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("host_pairing_tap_to_enlarge_hint"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ZoomIn,
                                        contentDescription = null,
                                        tint = semantic.primaryText,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "Ketuk QR Code untuk memperbesar",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = semantic.primaryText,
                                    )
                                }

                                if (activeInvitation.usageCount > 0) {
                                    PosMawarBadge(
                                        text = "Dipindai ${activeInvitation.usageCount} perangkat",
                                        tone = BadgeTone.PRIMARY,
                                        modifier = Modifier.testTag("host_pairing_usage_badge"),
                                    )
                                }

                                val networkState = uiState.serverStatus.networkState
                                val availableIps = networkState.availableLocalIpv4s
                                Text(
                                    text = "Alamat QR: ${activeInvitation.hostIp}:${activeInvitation.port}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = PosMawarDarkText,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.testTag("host_pairing_qr_address_text"),
                                )
                                if (availableIps.size > 1) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("host_pairing_ip_selector"),
                                    ) {
                                        Text(
                                            text = "Pilih jaringan yang dipakai HP Kader:",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = PosMawarMutedText,
                                            textAlign = TextAlign.Center,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            availableIps.forEach { ip ->
                                                val isSelected = ip == activeInvitation.hostIp
                                                val label = when (ip) {
                                                    networkState.hotspotIpAddress -> "Hotspot • $ip"
                                                    networkState.wifiIpAddress -> "Wi-Fi • $ip"
                                                    else -> ip
                                                }
                                                if (isSelected) {
                                                    Button(
                                                        onClick = { onSelectHostIp(ip) },
                                                        modifier = Modifier
                                                            .heightIn(min = 48.dp)
                                                            .testTag("host_pairing_ip_chip_$ip"),
                                                    ) {
                                                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                } else {
                                                    OutlinedButton(
                                                        onClick = { onSelectHostIp(ip) },
                                                        modifier = Modifier
                                                            .heightIn(min = 48.dp)
                                                            .testTag("host_pairing_ip_chip_$ip"),
                                                    ) {
                                                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = if (activeInvitation.isReusable) {
                                        "QR dapat dipindai berulang kali oleh banyak Kader. Setiap perangkat tetap mendapat kredensial unik setelah disetujui Host."
                                    } else {
                                        "QR undangan aktif. Pindai dari perangkat Kader lalu setujui pada menu Permintaan."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                )
                            }
                        }

                        isExpired -> {
                            PosMawarStatusNotice(
                                title = "QR Code Sudah Kedaluwarsa",
                                message = "QR lama tidak dapat digunakan lagi. Aktifkan QR baru agar perangkat Kader berikutnya dapat terhubung.",
                                icon = Icons.Outlined.Lock,
                                tone = BadgeTone.WARNING,
                                modifier = Modifier.testTag("host_pairing_expired_notice"),
                                action = {
                                    Button(
                                        onClick = onGenerateInvitation,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("host_pairing_generate_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Aktifkan QR Kader")
                                    }
                                },
                            )
                        }

                        isClosed -> {
                            PosMawarCard(modifier = Modifier.testTag("host_pairing_closed_card")) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(36.dp),
                                    )
                                    Text(
                                        text = "Pendaftaran Perangkat Ditutup",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        text = "QR lama tidak dapat digunakan untuk pairing baru. Perangkat Kader yang sudah terhubung tetap aktif dan aman.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                    Button(
                                        onClick = onReopenRegistration,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("host_pairing_reopen_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.LockOpen,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Buka Kembali Pendaftaran")
                                    }
                                }
                            }
                        }

                        else -> {
                            PosMawarCard {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.QrCode2,
                                        contentDescription = null,
                                        tint = semantic.primaryText,
                                        modifier = Modifier.size(40.dp),
                                    )
                                    Text(
                                        text = when (invitation?.status) {
                                            PairingInvitationStatus.CONSUMED ->
                                                "QR sekali pakai sebelumnya telah digunakan."
                                            else ->
                                                "Pendaftaran perangkat belum dibuka."
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        text = "Aktifkan satu QR Kader yang dapat digunakan berulang kali oleh banyak perangkat selama pendaftaran dibuka.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                    Button(
                                        onClick = onGenerateInvitation,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("host_pairing_generate_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.QrCode2,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Aktifkan QR Kader")
                                    }
                                }
                            }
                        }
                    }
                }

                // Tombol pengelolaan saat pendaftaran terbuka
                if (activeInvitation != null) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onCancelInvitation,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = semantic.onErrorContainer,
                                ),
                                border = BorderStroke(1.dp, semantic.onErrorContainer.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("host_pairing_cancel_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Tutup Pendaftaran")
                            }
                            OutlinedButton(
                                onClick = onRefreshInvitation,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = semantic.primaryText,
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("host_pairing_generate_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Perbarui QR")
                            }
                            Text(
                                text = "Perbarui QR jika QR lama diduga tersebar. Perangkat yang sudah terhubung tidak terpengaruh.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // Akses ringkas persetujuan & daftar perangkat terhubung
                item {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onOpenDeviceRequests,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = semantic.primaryText,
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("host_pairing_open_requests_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PendingActions,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Permintaan (${uiState.pendingRequests.size})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenConnectedDevices,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = semantic.primaryText,
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("host_pairing_open_connected_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Devices,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Kelola (${uiState.activeClientCount})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Ringkasan daftar perangkat yang sudah terdaftar langsung pada layar Ketua
                item {
                    RegisteredDevicesInlineCard(
                        devices = activeConnectedDevices,
                        onOpenManage = onOpenConnectedDevices,
                    )
                }

                // Tombol tutup/kembali eksplisit
                item {
                    TextButton(
                        onClick = onBack,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = semantic.primaryText,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("host_pairing_close_button"),
                    ) {
                        Text(
                            text = "Kembali",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }

    if (showFullscreenQr) {
        HostPairingQrFullscreenDialog(
            isHostRunning = isHostRunning,
            invitation = invitation,
            remainingSeconds = remaining,
            onDismiss = { showFullscreenQr = false },
            onGenerateNew = {
                showFullscreenQr = false
                onGenerateInvitation()
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RegisteredDevicesInlineCard(
    devices: List<PairedClientDeviceRecord>,
    onOpenManage: () -> Unit,
) {
    PosMawarCard(modifier = Modifier.testTag("host_pairing_connected_devices_section")) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Perangkat Kader Terdaftar (${devices.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (devices.isNotEmpty()) {
                    Text(
                        text = "Kelola / Cabut",
                        style = MaterialTheme.typography.labelMedium,
                        color = PosMawarThemeTokens.semantic.primaryText,
                        modifier = Modifier
                            .clickable(onClick = onOpenManage)
                            .padding(vertical = 2.dp),
                    )
                }
            }

            if (devices.isEmpty()) {
                Text(
                    text = "Belum ada perangkat Kader yang terhubung.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                devices.take(5).forEachIndexed { idx, device ->
                    if (idx > 0) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Smartphone,
                            contentDescription = null,
                            tint = PosMawarThemeTokens.semantic.primaryText,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = device.deviceName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${device.deviceModel} • ID ${device.clientDeviceId.take(8)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        PosMawarBadge(
                            text = if (device.pairingStatus == PairingDeviceStatus.ACTIVE) "Aktif" else "Disetujui",
                            tone = if (device.pairingStatus == PairingDeviceStatus.ACTIVE) {
                                BadgeTone.SUCCESS
                            } else {
                                BadgeTone.PRIMARY
                            },
                        )
                    }
                }
                if (devices.size > 5) {
                    TextButton(
                        onClick = onOpenManage,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Lihat Semua (${devices.size} perangkat)")
                    }
                }
            }
        }
    }
}

/**
 * Dialog fullscreen untuk memperbesar QR Code koneksi Host agar mudah dipindai kamera Kader.
 * - Ukuran QR adaptif 280–320 dp (menyesuaikan layar kecil).
 * - Latar putih bersih & modul hitam tajam yang dirender langsung dari payload asli.
 * - Tidak pernah membuat token baru atau mengubah masa berlaku saat dibuka.
 * - Meningkatkan kecerahan layar sementara tanpa permission tambahan lalu memulihkannya saat ditutup.
 */
@Composable
fun HostPairingQrFullscreenDialog(
    isHostRunning: Boolean,
    invitation: PairingInvitationSnapshot?,
    remainingSeconds: Long,
    onDismiss: () -> Unit,
    onGenerateNew: () -> Unit,
) {
    val context = LocalContext.current

    DisposableEffect(context) {
        val activity = context.findActivity()
        val window = activity?.window
        val previousBrightness = window?.attributes?.screenBrightness
        if (window != null) {
            val attrs = window.attributes
            attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
            window.attributes = attrs
        }
        onDispose {
            if (window != null && previousBrightness != null) {
                val attrs = window.attributes
                attrs.screenBrightness = previousBrightness
                window.attributes = attrs
            }
        }
    }

    val usableInvitation = if (
        isHostRunning &&
        invitation != null &&
        invitation.status == PairingInvitationStatus.ACTIVE &&
        remainingSeconds > 0L
    ) {
        invitation
    } else {
        null
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        // Selalu berlatar putih murni dengan teks gelap #263746 agar kontras pemindaian optimal
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(PosMawarWhite)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("host_pairing_fullscreen_dialog"),
        ) {
            val qrSize = min(maxWidth - 40.dp, maxHeight - 250.dp).coerceIn(220.dp, 320.dp)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Header fullscreen minimal dengan tombol tutup yang selalu terlihat
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Hubungkan Perangkat Kader",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = PosMawarDarkText,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("host_pairing_fullscreen_close_icon"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Tutup tampilan QR penuh",
                            tint = PosMawarDarkText,
                        )
                    }
                }

                // Area konten yang dapat digulir pada layar sangat pendek tanpa menyembunyikan tombol Tutup
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    when {
                        usableInvitation != null -> {
                            Text(
                                text = "Pindai QR ini menggunakan perangkat Kader.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = PosMawarMutedText,
                                textAlign = TextAlign.Center,
                            )
                            PosMawarQrCodeView(
                                payload = usableInvitation.qrPayloadString,
                                contentDescription = "QR koneksi untuk perangkat Kader diperbesar",
                                size = qrSize,
                                quietZone = 14.dp,
                                showBorder = false,
                                modifier = Modifier.testTag("host_pairing_fullscreen_qr_view"),
                            )
                            Text(
                                text = "Berlaku ${formatCountdown(remainingSeconds)}",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                                fontWeight = FontWeight.Bold,
                                color = PosMawarDarkText,
                            )
                        }

                        !isHostRunning -> {
                            Icon(
                                imageVector = Icons.Outlined.Dns,
                                contentDescription = null,
                                tint = PosMawarDarkText,
                                modifier = Modifier.size(48.dp),
                            )
                            Text(
                                text = "Host Tidak Aktif",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = PosMawarDarkText,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "QR Code tidak dapat digunakan karena Server Host telah berhenti.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = PosMawarMutedText,
                                textAlign = TextAlign.Center,
                            )
                        }

                        else -> {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = PosMawarDarkText,
                                modifier = Modifier.size(48.dp),
                            )
                            Text(
                                text = if (invitation?.status == PairingInvitationStatus.CANCELLED) {
                                    "Pendaftaran Ditutup"
                                } else {
                                    "QR Code Sudah Kedaluwarsa"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = PosMawarDarkText,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "Tutup tampilan ini lalu aktifkan QR baru untuk perangkat Kader.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = PosMawarMutedText,
                                textAlign = TextAlign.Center,
                            )
                            Button(
                                onClick = onGenerateNew,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PosMawarPrimaryBlue,
                                    contentColor = PosMawarWhite,
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .testTag("host_pairing_fullscreen_generate_button"),
                            ) {
                                Text("Aktifkan QR Kader")
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Tombol tutup utama kontras tinggi dan selalu terlihat
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PosMawarDarkText,
                        contentColor = PosMawarWhite,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("host_pairing_fullscreen_close_button"),
                ) {
                    Text(
                        text = "Tutup",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private fun formatCountdown(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val mins = safe / 60L
    val secs = safe % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
