package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SignalWifiBad
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.DeviceMode
import com.example.core.sync.ClientConnectionState
import com.example.core.sync.SyncStatusSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun connectionBadgeTone(state: ClientConnectionState): BadgeTone = when (state) {
    ClientConnectionState.ONLINE -> BadgeTone.SUCCESS
    ClientConnectionState.OFFLINE -> BadgeTone.NEUTRAL
    ClientConnectionState.RECONNECTING -> BadgeTone.PRIMARY
    ClientConnectionState.AUTH_REQUIRED -> BadgeTone.DEMO
    ClientConnectionState.HOST_UNAVAILABLE -> BadgeTone.DEMO
    ClientConnectionState.CERTIFICATE_ERROR -> BadgeTone.ERROR
}

fun connectionStateIcon(state: ClientConnectionState): ImageVector = when (state) {
    ClientConnectionState.ONLINE -> Icons.Outlined.CloudDone
    ClientConnectionState.OFFLINE -> Icons.Outlined.CloudOff
    ClientConnectionState.RECONNECTING -> Icons.Outlined.CloudSync
    ClientConnectionState.AUTH_REQUIRED -> Icons.Outlined.LockClock
    ClientConnectionState.HOST_UNAVAILABLE -> Icons.Outlined.SignalWifiBad
    ClientConnectionState.CERTIFICATE_ERROR -> Icons.Outlined.GppBad
}

fun formatSyncTimestamp(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0L) return "Belum ada"
    return SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale("id", "ID")).format(Date(epochMs))
}

@Composable
fun SyncStatusCompactPill(
    syncStatus: SyncStatusSnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = syncStatus.connection.connectionState
    val waiting = syncStatus.counts.waitingCount
    val failed = syncStatus.counts.failedOrConflictCount
    val label = buildString {
        append(state.code)
        if (waiting > 0) append(" • $waiting antre")
        if (failed > 0) append(" • $failed masalah")
    }
    PosMawarBadge(
        text = label,
        tone = connectionBadgeTone(state),
        modifier = modifier
            .defaultMinSize(minHeight = 32.dp)
            .clickable(onClick = onClick)
            .testTag("sync_compact_pill"),
    )
}

@Composable
fun SyncStatusBannerCard(
    syncStatus: SyncStatusSnapshot,
    deviceMode: DeviceMode,
    onCheckConnection: () -> Unit,
    onOpenSyncStatus: () -> Unit,
    onOpenPendingMutations: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val conn = syncStatus.connection
    val state = conn.connectionState
    val tone = connectionBadgeTone(state)
    val borderColor = when (state) {
        ClientConnectionState.CERTIFICATE_ERROR -> MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
        ClientConnectionState.AUTH_REQUIRED,
        ClientConnectionState.HOST_UNAVAILABLE -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
        ClientConnectionState.ONLINE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("sync_status_banner_card"),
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
                        imageVector = connectionStateIcon(state),
                        contentDescription = state.label,
                        tint = when (state) {
                            ClientConnectionState.CERTIFICATE_ERROR -> MaterialTheme.colorScheme.error
                            ClientConnectionState.ONLINE -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(24.dp),
                    )
                    Column {
                        Text(
                            text = "Status Koneksi & Antrean Offline",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (deviceMode == DeviceMode.HOST) {
                                "Mode Host aktif • Antrean lokal Client tetap dipantau"
                            } else {
                                conn.safeStatusMessage
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                PosMawarBadge(
                    text = state.label,
                    tone = tone,
                    modifier = Modifier.testTag("sync_banner_state_badge"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricChip(
                    label = "Menunggu",
                    value = syncStatus.counts.waitingCount.toString(),
                    modifier = Modifier.weight(1f),
                )
                MetricChip(
                    label = "Gagal/Konflik",
                    value = syncStatus.counts.failedOrConflictCount.toString(),
                    modifier = Modifier.weight(1f),
                )
                MetricChip(
                    label = "Diakui Host",
                    value = syncStatus.counts.acknowledgedCount.toString(),
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                text = "Terakhir terhubung: ${formatSyncTimestamp(conn.lastConnectedAtEpochMs)} • Auth: ${conn.deviceAuthStatus.label} / ${conn.userSessionStatus.label}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("sync_banner_meta_text"),
            )

            if (state == ClientConnectionState.CERTIFICATE_ERROR) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sync_banner_cert_error"),
                ) {
                    Text(
                        text = "Peringatan Keamanan TLS: ${conn.certPinStatus.label}. Sinkronisasi dihentikan & tidak pernah turun ke HTTP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            } else if (state == ClientConnectionState.AUTH_REQUIRED) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sync_banner_auth_warning"),
                ) {
                    Text(
                        text = "Autentikasi Diperlukan: ${conn.lastErrorCode ?: "LOGIN / PAIRING"}. Pastikan perangkat terpairing dan kader login aktif.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCheckConnection,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("sync_banner_check_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cek Koneksi", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenSyncStatus,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("sync_banner_open_status_button"),
                ) {
                    Text("Status Sync", maxLines = 1)
                }
                TextButton(
                    onClick = onOpenPendingMutations,
                    colors = ButtonDefaults.textButtonColors(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("sync_banner_open_queue_button"),
                ) {
                    Text("Antrean (${syncStatus.counts.totalActiveCount})", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun MetricChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
