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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.hostserver.HostServerStatusSnapshot
import com.example.core.model.DeviceMode
import com.example.core.pairing.ClientPairingUiSnapshot
import com.example.core.pairing.PairingDeviceStatus
import com.example.core.sync.SyncStatusSnapshot
import com.example.ui.components.BadgeTone
import com.example.ui.components.DemoNoticeBanner
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SectionHeaderRow
import com.example.ui.components.SyncStatusBannerCard

@Composable
fun ModeSelectionScreen(
    selectedMode: DeviceMode,
    onSelectMode: (DeviceMode) -> Unit,
    hostServerStatus: HostServerStatusSnapshot? = null,
    clientPairingState: ClientPairingUiSnapshot? = null,
    onOpenHostServer: () -> Unit = {},
    onOpenClientPairing: () -> Unit = {},
    syncStatus: SyncStatusSnapshot? = null,
    onCheckSyncConnection: () -> Unit = {},
    onOpenSyncStatus: () -> Unit = {},
    onOpenPendingMutations: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SectionHeaderRow(
                    title = "Pemilihan Mode Perangkat",
                    subtitle = "Arsitektur Host & Client PosMawar di jaringan Wi-Fi lokal",
                    badgeText = "PAIRING AMAN",
                    badgeTone = BadgeTone.SUCCESS,
                )
            }

            item {
                DemoNoticeBanner(
                    title = "HTTPS Lokal & Pairing QR Client Aktif",
                    message = "Server HTTPS TLS lokal Host dan pairing QR Client dengan persetujuan manual serta token terenkripsi aktif untuk mendukung sinkronisasi dua arah.",
                    tone = BadgeTone.PRIMARY,
                )
            }

            item {
                ModeOptionCard(
                    mode = DeviceMode.HOST,
                    isSelected = selectedMode == DeviceMode.HOST,
                    icon = Icons.Outlined.Dns,
                    highlights = listOf(
                        "Menyimpan database SQLite utama Posyandu Mawar Indah.",
                        "Menjalankan REST API lokal via Android Foreground Service.",
                        "Menampilkan QR koneksi untuk dipindai perangkat Client.",
                        "Mendukung Hotspot HP maupun Router Wi-Fi tanpa internet.",
                    ),
                    useRoseTheme = false,
                    onSelect = { onSelectMode(DeviceMode.HOST) },
                    testTag = "mode_card_host",
                )
            }

            item {
                ModeOptionCard(
                    mode = DeviceMode.CLIENT,
                    isSelected = selectedMode == DeviceMode.CLIENT,
                    icon = Icons.Outlined.QrCodeScanner,
                    highlights = listOf(
                        "Terhubung ke HP Host melalui pemindaian QR koneksi lokal.",
                        "Memiliki cache lokal agar data tetap tampil cepat di tangan kader.",
                        "Menyimpan antrean sinkronisasi saat sinyal Wi-Fi lokal sempat putus.",
                        "Cocok untuk beberapa HP kader yang melayani bersamaan.",
                    ),
                    useRoseTheme = true,
                    onSelect = { onSelectMode(DeviceMode.CLIENT) },
                    testTag = "mode_card_client",
                )
            }

            item {
                HostServerShortcutCard(
                    selectedMode = selectedMode,
                    hostServerStatus = hostServerStatus,
                    onOpenHostServer = onOpenHostServer,
                )
            }

            item {
                ClientPairingShortcutCard(
                    selectedMode = selectedMode,
                    clientPairingState = clientPairingState,
                    onOpenClientPairing = onOpenClientPairing,
                )
            }

            if (syncStatus != null) {
                item {
                    SyncStatusBannerCard(
                        syncStatus = syncStatus,
                        deviceMode = selectedMode,
                        onCheckConnection = onCheckSyncConnection,
                        onOpenSyncStatus = onOpenSyncStatus,
                        onOpenPendingMutations = onOpenPendingMutations,
                    )
                }
            }

            item {
                NetworkArchitectureNoteCard()
            }

            if (selectedMode != DeviceMode.UNCONFIGURED) {
                item {
                    OutlinedButton(
                        onClick = { onSelectMode(DeviceMode.UNCONFIGURED) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("mode_reset_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Text("Reset Pilihan Mode (Belum Dipilih)")
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeOptionCard(
    mode: DeviceMode,
    isSelected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    highlights: List<String>,
    useRoseTheme: Boolean,
    onSelect: () -> Unit,
    testTag: String,
) {
    val activeColor = if (useRoseTheme) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.primary
    }
    val containerTint = if (isSelected) {
        if (useRoseTheme) {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        }
    } else {
        MaterialTheme.colorScheme.surface
    }

    Card(
        onClick = onSelect,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = containerTint),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) activeColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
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
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (useRoseTheme) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        modifier = Modifier.size(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = mode.title,
                                tint = activeColor,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = mode.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        PosMawarBadge(
                            text = mode.shortBadge,
                            tone = if (useRoseTheme) BadgeTone.ROSE else BadgeTone.PRIMARY,
                        )
                    }
                }

                Icon(
                    imageVector = if (isSelected) {
                        Icons.Outlined.CheckCircle
                    } else {
                        Icons.Outlined.RadioButtonUnchecked
                    },
                    contentDescription = if (isSelected) "Terpilih" else "Pilih mode",
                    tint = if (isSelected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp),
                )
            }

            Text(
                text = mode.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                highlights.forEach { bullet ->
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyMedium,
                            color = activeColor,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(
                            text = bullet,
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
private fun HostServerShortcutCard(
    selectedMode: DeviceMode,
    hostServerStatus: HostServerStatusSnapshot?,
    onOpenHostServer: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Kontrol Server Lokal Host",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                PosMawarBadge(
                    text = hostServerStatus?.state?.label ?: "Siap Diatur",
                    tone = if (hostServerStatus?.isRunning == true) BadgeTone.SUCCESS else BadgeTone.PRIMARY,
                )
            }
            val detail = when {
                hostServerStatus?.isRunning == true ->
                    "Server aktif di ${hostServerStatus.baseUrl() ?: "jaringan lokal"} (Port ${hostServerStatus.port})."
                selectedMode == DeviceMode.HOST ->
                    "Mode Host telah dipilih. Buka panel Server Lokal Host untuk mulai menjalankan server Wi-Fi lokal."
                else ->
                    "Buka panel Server Lokal Host untuk memeriksa kesiapan jaringan Wi-Fi/Hotspot, IP lokal, dan menjalankan layanan Host."
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onOpenHostServer,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("mode_open_host_server_button"),
            ) {
                Text("Buka Pengelola Server Host")
            }
        }
    }
}

@Composable
private fun ClientPairingShortcutCard(
    selectedMode: DeviceMode,
    clientPairingState: ClientPairingUiSnapshot?,
    onOpenClientPairing: () -> Unit,
) {
    val statusBadgeText = when (clientPairingState?.pairingStatus) {
        PairingDeviceStatus.ACTIVE -> "Terhubung"
        PairingDeviceStatus.PENDING -> "Menunggu Host"
        PairingDeviceStatus.REVOKED -> "Dicabut"
        else -> "Belum Pairing"
    }
    val badgeTone = when (clientPairingState?.pairingStatus) {
        PairingDeviceStatus.ACTIVE -> BadgeTone.SUCCESS
        PairingDeviceStatus.PENDING -> BadgeTone.PRIMARY
        PairingDeviceStatus.REVOKED -> BadgeTone.ERROR
        else -> BadgeTone.NEUTRAL
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Pairing & Koneksi Perangkat Client",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                PosMawarBadge(text = statusBadgeText, tone = badgeTone)
            }
            val detail = when {
                clientPairingState?.isPaired == true && clientPairingState.hostIp != null ->
                    "Terhubung ke ${clientPairingState.hostName ?: "Host PosMawar"} (https://${clientPairingState.hostIp}:${clientPairingState.hostPort})."
                selectedMode == DeviceMode.CLIENT ->
                    "Mode Client aktif. Pindai QR Pairing Host untuk memperoleh izin akses HTTPS lokal."
                else ->
                    "Jika perangkat ini bertindak sebagai HP Kader (Client), buka layar Pairing QR untuk terhubung ke HP Host."
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onOpenClientPairing,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("mode_open_client_pairing_button"),
            ) {
                Text("Buka Pairing QR Client")
            }
        }
    }
}

@Composable
private fun NetworkArchitectureNoteCard() {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Outlined.Router,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Dukungan Hotspot HP & Router Wi-Fi Lokal",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Seluruh perangkat tetap dapat berkomunikasi tanpa kuota internet selama terhubung pada Hotspot HP Host atau satu jaringan Router Wi-Fi Posyandu Mawar Indah.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
