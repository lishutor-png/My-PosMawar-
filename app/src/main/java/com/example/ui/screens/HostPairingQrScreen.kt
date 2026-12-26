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
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
 * - Tampilan awal minimalis & dominan putih:
 *   judul "Hubungkan Perangkat Kader", keterangan singkat
 *   "Pindai QR ini menggunakan perangkat Kader.", QR Code hitam-putih
 *   berkontras tinggi di tengah bidang putih, status Host & masa berlaku QR ringkas.
 * - Tanpa informasi teknis yang tidak diperlukan kader pada layar QR.
 * - Dialog fullscreen merender ulang payload aktif yang sama pada resolusi layar penuh
 *   (ukuran 280–320 dp menyesuaikan layar), tanpa membuat token baru, dan menjaga
 *   kecerahan layar sementara hingga dialog ditutup.
 * - Format QR pairing tetap POSMAWAR:PAIR:v1: dengan token sekali pakai & TLS pinning.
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
        onGenerateInvitation = viewModel::generateHostInvitation,
        onCancelInvitation = viewModel::cancelHostInvitation,
        onDismissMessages = viewModel::clearHostMessages,
        onOpenHostServer = onOpenHostServer,
        onOpenDeviceRequests = onOpenDeviceRequests,
        onOpenConnectedDevices = onOpenConnectedDevices,
        onBack = onBack,
        modifier = modifier,
    )
}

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
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Keterangan singkat & status Host ringkas
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Pindai QR ini menggunakan perangkat Kader.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        PosMawarBadge(
                            text = if (isHostRunning) "Host Aktif" else "Host Tidak Aktif",
                            tone = if (isHostRunning) BadgeTone.SUCCESS else BadgeTone.ERROR,
                            modifier = Modifier.testTag("host_pairing_status_badge"),
                        )
                    }
                }

                // Pesan umpan balik singkat
                uiState.hostFeedbackMessage?.let { feedback ->
                    item {
                        PosMawarStatusNotice(
                            title = "Berhasil",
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

                // Area utama: QR Code terpusat di bidang putih / Status Host Tidak Aktif / Kedaluwarsa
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
                                // QR Code bersih hitam-putih pada bidang putih dengan quiet zone lega
                                PosMawarQrCodeView(
                                    payload = activeInvitation.qrPayloadString,
                                    contentDescription = "QR koneksi untuk perangkat Kader. Ketuk untuk memperbesar.",
                                    size = 228.dp,
                                    quietZone = 16.dp,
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
                                        color = if (remaining <= 30L) {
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
                                        .clickable(
                                            role = Role.Button,
                                            onClick = { showFullscreenQr = true },
                                        )
                                        .padding(horizontal = 16.dp, vertical = 14.dp)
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
                            }
                        }

                        isExpired -> {
                            PosMawarStatusNotice(
                                title = "QR Code Sudah Kedaluwarsa",
                                message = "QR lama tidak dapat digunakan lagi. Buat QR baru agar perangkat Kader dapat terhubung.",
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
                                        Text("Buat QR Baru")
                                    }
                                },
                            )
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
                                        imageVector = Icons.Outlined.Lock,
                                        contentDescription = null,
                                        tint = semantic.primaryText,
                                        modifier = Modifier.size(36.dp),
                                    )
                                    Text(
                                        text = when (invitation?.status) {
                                            PairingInvitationStatus.CONSUMED ->
                                                "QR sebelumnya telah digunakan."
                                            PairingInvitationStatus.CANCELLED ->
                                                "QR sebelumnya telah dibatalkan."
                                            else ->
                                                "Belum ada QR aktif."
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        text = "Buat QR baru untuk menghubungkan perangkat Kader (berlaku sementara dan sekali pakai).",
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
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Buat QR Baru")
                                    }
                                }
                            }
                        }
                    }
                }

                // Tombol pengelolaan QR aktif
                if (activeInvitation != null) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onGenerateInvitation,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = semantic.primaryText,
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("host_pairing_generate_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Buat Ulang")
                            }
                            OutlinedButton(
                                onClick = onCancelInvitation,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = semantic.onErrorContainer,
                                ),
                                border = BorderStroke(1.dp, semantic.onErrorContainer.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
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
                            Text("Permintaan (${uiState.pendingRequests.size})")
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
                            Text("Terhubung (${uiState.activeClientCount})")
                        }
                    }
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
                                quietZone = 20.dp,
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
                                text = "QR Code Sudah Kedaluwarsa",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = PosMawarDarkText,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "Tutup tampilan ini lalu buat QR baru untuk perangkat Kader.",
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
                                Text("Buat QR Baru")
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
