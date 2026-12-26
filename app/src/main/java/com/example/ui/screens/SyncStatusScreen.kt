package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.hostserver.HostServerStatusSnapshot
import com.example.core.sync.ClientConnectionState
import com.example.core.sync.OfflineOperationCategory
import com.example.core.sync.SafeSyncLogSanitizer
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SectionHeaderRow
import com.example.ui.components.connectionBadgeTone
import com.example.ui.components.connectionStateIcon
import com.example.ui.components.formatSyncTimestamp
import com.example.ui.viewmodel.SyncStatusViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SyncStatusScreen(
    viewModel: SyncStatusViewModel,
    onOpenPendingMutations: () -> Unit,
    onOpenClientPairing: () -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    onOpenConflictCenter: () -> Unit = {},
    unresolvedConflictCount: Int = 0,
    hostServerStatus: HostServerStatusSnapshot? = null,
    lastBackupStatusSummary: String? = null,
    modifier: Modifier = Modifier,
) {
    val status by viewModel.syncStatus.collectAsStateWithLifecycle()
    val isBusy by viewModel.isActionBusy.collectAsStateWithLifecycle()
    val infoMsg by viewModel.statusMessage.collectAsStateWithLifecycle()
    val errMsg by viewModel.errorMessage.collectAsStateWithLifecycle()
    val schedulerSummary by viewModel.lastSchedulerSummary.collectAsStateWithLifecycle()
    val lastUploadSummary by viewModel.lastUploadSummary.collectAsStateWithLifecycle()
    val lastInboundSummary by viewModel.lastInboundSummary.collectAsStateWithLifecycle()

    val conn = status.connection
    val counts = status.counts
    val inbound = status.inbound
    val certErrorActive = conn.connectionState == ClientConnectionState.CERTIFICATE_ERROR

    val openConflictsTotal = maxOf(unresolvedConflictCount, counts.conflictCount)
    val latestSyncTimestamp = listOfNotNull(status.lastSyncEpochMs, inbound.lastInboundSyncEpochMs).maxOrNull()
    val activeCorrelationId = status.lastCorrelationId
        ?: lastUploadSummary?.correlationId
        ?: lastInboundSummary?.correlationId
        ?: "-"
    val diagHostLabel = when {
        hostServerStatus?.isRunning == true ->
            "AKTIF (${hostServerStatus.displayIpAddress ?: hostServerStatus.bindHost}:${hostServerStatus.port})"
        conn.pairedHostIp != null ->
            "Terhubung ke ${conn.pairedHostIp}:${conn.pairedHostPort ?: 8443} (${conn.connectionState.label})"
        else -> "Nonaktif / Belum Dipairing"
    }
    val diagClientLabel = "${conn.connectionState.label} (${conn.deviceAuthStatus.label})"
    val diagOutboundLabel = when {
        certErrorActive -> "Terhenti (Kesalahan TLS)"
        conn.connectionState == ClientConnectionState.AUTH_REQUIRED -> "Ditahan (Autentikasi)"
        counts.syncingCount > 0 -> "Sedang Mengirim (${counts.syncingCount})"
        counts.retryWaitCount > 0 -> "Menunggu Retry (${counts.retryWaitCount})"
        counts.pendingCount > 0 -> "Menunggu Kirim (${counts.pendingCount})"
        else -> "Siap (${counts.acknowledgedCount} diakui)"
    }
    val diagInboundLabel = "${inbound.statusDisplayLabel} (Cursor #${inbound.lastCursor})"
    val diagUnappliedLabel = status.unappliedHostChangeCount?.let { lag ->
        "$lag perubahan (Host #${status.latestHostCursor ?: inbound.lastCursor})"
    } ?: "Belum diketahui (periksa koneksi Host)"
    val diagFullResyncLabel = if (inbound.fullResyncRequired) {
        "Diperlukan (${inbound.resyncReason ?: "RESYNC"})"
    } else {
        "Normal (Watermark #${inbound.lastSnapshotWatermark})"
    }
    val diagBackupLabel = lastBackupStatusSummary?.takeIf { it.isNotBlank() }
        ?: "Belum ada catatan backup di perangkat ini"
    val diagSafeError = status.safeErrorSummary
        ?.takeIf { it.isNotBlank() }
        ?.let { SafeSyncLogSanitizer.sanitizeMessage(it) }
        ?: "Tidak ada error aktif"

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Status Sinkronisasi", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("sync_status_back_button"),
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
                    .widthIn(max = 820.dp)
                    .fillMaxSize()
                    .testTag("sync_status_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = "Sinkronisasi & Diagnostik PosMawar",
                        subtitle = "Tahap 8E • Pemulihan multi-perangkat HTTPS ter-pinning & audit non-PII",
                        badgeText = conn.connectionState.label,
                        badgeTone = connectionBadgeTone(conn.connectionState),
                    )
                }

                errMsg?.let { msg ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = SafeSyncLogSanitizer.sanitizeMessage(msg),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                infoMsg?.let { msg ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = SafeSyncLogSanitizer.sanitizeMessage(msg),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sync_status_diagnostics_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Ringkasan Diagnostik & Pemulihan",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(end = 8.dp),
                                )
                                PosMawarBadge(
                                    text = if (diagSafeError == "Tidak ada error aktif") "SEHAT" else "PERLU PERHATIAN",
                                    tone = if (diagSafeError == "Tidak ada error aktif") BadgeTone.SUCCESS else BadgeTone.DEMO,
                                )
                            }
                            HorizontalDivider()
                            StatusDetailLine("1. Status Host", diagHostLabel, "sync_diag_host_status")
                            StatusDetailLine("2. Status Client", diagClientLabel, "sync_diag_client_status")
                            StatusDetailLine("3. Status Outbound Sync", diagOutboundLabel, "sync_diag_outbound_status")
                            StatusDetailLine("4. Status Inbound Sync", diagInboundLabel, "sync_diag_inbound_status")
                            StatusDetailLine("5. Sinkronisasi Terakhir", formatSyncTimestamp(latestSyncTimestamp), "sync_diag_last_sync_time")
                            StatusDetailLine(
                                "6. Jumlah Pending Mutation",
                                "${counts.waitingCount} menunggu (${counts.pendingCount} pending, ${counts.syncingCount} syncing, ${counts.retryWaitCount} retry)",
                                "sync_diag_pending_count",
                            )
                            StatusDetailLine(
                                "7. Jumlah Mutation Gagal",
                                "${counts.rejectedCount} ditolak (${counts.conflictCount} konflik)",
                                "sync_diag_failed_count",
                            )
                            StatusDetailLine("8. Jumlah Konflik Terbuka", "$openConflictsTotal konflik", "sync_diag_conflict_count")
                            StatusDetailLine("9. Perubahan Belum Diterapkan", diagUnappliedLabel, "sync_diag_unapplied_count")
                            StatusDetailLine("10. Status Full Resync", diagFullResyncLabel, "sync_diag_full_resync_status")
                            StatusDetailLine("11. Status Backup Terakhir", diagBackupLabel, "sync_diag_last_backup_status")
                            StatusDetailLine("12a. Correlation ID", activeCorrelationId, "sync_diag_correlation_id")
                            StatusDetailLine("12b. Ringkasan Error Aman", diagSafeError, "sync_diag_safe_error")
                        }
                    }
                }

                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(end = 8.dp),
                                ) {
                                    Icon(
                                        imageVector = connectionStateIcon(conn.connectionState),
                                        contentDescription = conn.connectionState.label,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "Kesehatan Koneksi Host",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                PosMawarBadge(
                                    text = conn.connectionState.code,
                                    tone = connectionBadgeTone(conn.connectionState),
                                    modifier = Modifier.testTag("sync_screen_connection_badge"),
                                )
                            }

                            Text(
                                text = conn.safeStatusMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )

                            HorizontalDivider()

                            StatusDetailLine("Alamat Host", conn.pairedHostIp?.let { "$it:${conn.pairedHostPort ?: 8443}" } ?: "Belum dipairing")
                            StatusDetailLine("ID Perangkat Client", conn.clientDeviceId?.take(14) ?: "Belum ada")
                            StatusDetailLine("Pin Sertifikat TLS", conn.certPinStatus.label)
                            StatusDetailLine("Autentikasi Perangkat", conn.deviceAuthStatus.label)
                            StatusDetailLine("Sesi Kader Aktif", status.activeUserDisplayName ?: conn.userSessionStatus.label)
                            StatusDetailLine("Terakhir Diperiksa", formatSyncTimestamp(conn.lastCheckedAtEpochMs))
                            StatusDetailLine("Terakhir Terhubung Online", formatSyncTimestamp(conn.lastConnectedAtEpochMs))
                            StatusDetailLine("Sinkronisasi Terakhir", formatSyncTimestamp(status.lastSyncEpochMs))

                            if (certErrorActive) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("sync_screen_cert_error_banner"),
                                ) {
                                    Text(
                                        text = "Kesalahan Sertifikat TLS: sinkronisasi & retry otomatis dihentikan. Pairing ulang Host untuk memulihkan kepercayaan sertifikat.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            Button(
                                onClick = { viewModel.syncNow("MANUAL_SYNC_NOW") },
                                enabled = !isBusy && !certErrorActive,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("sync_status_sync_now_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CloudUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Sinkronkan Sekarang")
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.checkConnectivityNow("MANUAL") },
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("sync_status_check_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Cek Koneksi")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.runSchedulerCycle() },
                                    enabled = !isBusy && !certErrorActive,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("sync_status_run_cycle_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Sync,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Evaluasi Retry")
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onOpenClientPairing,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("sync_status_open_pairing_button"),
                                ) {
                                    Text("Pairing Host")
                                }
                                OutlinedButton(
                                    onClick = onOpenUserLogin,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("sync_status_open_login_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Lock,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Akun Kader")
                                }
                            }
                        }
                    }
                }

                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Ringkasan Antrean Mutasi Lokal",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            StatusDetailLine("Menunggu Kirim (PENDING)", "${counts.pendingCount}")
                            StatusDetailLine("Sedang Dikirim (SYNCING)", "${counts.syncingCount}")
                            StatusDetailLine("Menunggu Coba Ulang (RETRY_WAIT)", "${counts.retryWaitCount}")
                            StatusDetailLine("Konflik Versi (CONFLICT)", "${counts.conflictCount}")
                            StatusDetailLine("Ditolak Host (REJECTED)", "${counts.rejectedCount}")
                            StatusDetailLine("Diakui Host (ACKNOWLEDGED)", "${counts.acknowledgedCount}")
                            StatusDetailLine("Dibatalkan (CANCELLED)", "${counts.cancelledCount}")
                            StatusDetailLine("Sequence Number Terakhir", "#${status.lastSequenceNumber}")

                            lastUploadSummary?.let { up ->
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("sync_status_last_upload_card"),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "Hasil Pengiriman Terakhir",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = up.safeMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        Text(
                                            text = "Diterima: ${up.acceptedCount} • Idempoten: ${up.alreadyAppliedCount} • Coba ulang: ${up.retryableCount} • Konflik: ${up.conflictCount} • Ditolak: ${up.rejectedCount}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            } ?: schedulerSummary?.let { sum ->
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = sum.safeMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            Button(
                                onClick = onOpenPendingMutations,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("sync_status_open_queue_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Buka Daftar Antrean Mutasi (${counts.totalActiveCount} aktif)")
                            }
                        }
                    }
                }

                item {
                    val inboundBadgeTone = when (inbound.status) {
                        DatabaseConstants.InboundSyncStatus.UP_TO_DATE -> BadgeTone.SUCCESS
                        DatabaseConstants.InboundSyncStatus.SYNCING -> BadgeTone.PRIMARY
                        DatabaseConstants.InboundSyncStatus.FULL_RESYNC_REQUIRED -> BadgeTone.DEMO
                        DatabaseConstants.InboundSyncStatus.IDLE -> BadgeTone.PRIMARY
                        else -> BadgeTone.ERROR
                    }
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sync_status_inbound_card"),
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
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CloudDownload,
                                        contentDescription = "Sinkronisasi Inbound Host ke Client",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "Sinkronisasi Inbound Host ke Client (Tahap 8C)",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                PosMawarBadge(
                                    text = inbound.status,
                                    tone = inboundBadgeTone,
                                    modifier = Modifier.testTag("sync_status_inbound_badge"),
                                )
                            }

                            Text(
                                text = inbound.lastSafeErrorMessage?.takeIf { it.isNotBlank() }
                                    ?: "Status: ${inbound.statusDisplayLabel}. Host tetap menjadi sumber data otoritatif.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            HorizontalDivider()

                            StatusDetailLine(
                                label = "Cursor Jurnal Terakhir",
                                value = "#${inbound.lastCursor}",
                                valueTag = "sync_status_inbound_cursor_text",
                            )
                            StatusDetailLine(
                                label = "Watermark Snapshot",
                                value = "#${inbound.lastSnapshotWatermark}",
                                valueTag = "sync_status_inbound_watermark_text",
                            )
                            StatusDetailLine(
                                label = "Tarik Data Terakhir",
                                value = formatSyncTimestamp(inbound.lastInboundSyncEpochMs),
                                valueTag = "sync_status_inbound_last_sync_text",
                            )
                            StatusDetailLine(
                                label = "Batch Terakhir (Terap/Lewat/Tunda)",
                                value = "${inbound.lastAppliedCount} / ${inbound.lastSkippedCount} / ${inbound.lastDeferredConflictCount}",
                            )

                            lastInboundSummary?.let { inSum ->
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("sync_status_last_inbound_card"),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "Hasil Tarik Inbound Terakhir (${inSum.mode})",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = inSum.safeMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = { viewModel.syncInboundOnly("MANUAL_INBOUND_BUTTON") },
                                    enabled = !isBusy && !certErrorActive,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("sync_status_inbound_pull_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CloudDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Tarik Perubahan")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.triggerFullResync("MANUAL_RESYNC_BUTTON") },
                                    enabled = !isBusy && !certErrorActive,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("sync_status_full_resync_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Resync Penuh")
                                }
                            }
                        }
                    }
                }

                item {
                    val activeConflictBannerCount = maxOf(unresolvedConflictCount, counts.conflictCount)
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            1.dp,
                            if (activeConflictBannerCount > 0) {
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.75f)
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sync_status_conflicts_card"),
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
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.WarningAmber,
                                        contentDescription = "Pusat Konflik Sinkronisasi",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "Pusat Konflik Sinkronisasi (Tahap 8D)",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                PosMawarBadge(
                                    text = "$activeConflictBannerCount aktif",
                                    tone = if (activeConflictBannerCount > 0) BadgeTone.DEMO else BadgeTone.SUCCESS,
                                    modifier = Modifier.testTag("sync_status_conflicts_badge"),
                                )
                            }
                            Text(
                                text = "Tinjau benturan versi, bandingkan isi Host vs Client per kolom, dan simpan keputusan resmi beserta jejak audit.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = onOpenConflictCenter,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("sync_status_open_conflicts_button"),
                            ) {
                                Text("Buka Pusat Konflik ($activeConflictBannerCount)")
                            }
                        }
                    }
                }

                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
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
                                    imageVector = Icons.Outlined.Security,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Klasifikasi & Allowlist Operasi Offline (Tahap 8B)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Text(
                                text = "Hanya operasi allowlist non-klinis resmi yang boleh dikirim ke Host; keputusan klinis & keamanan tetap ONLINE_ONLY.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                items(status.policies, key = { it.operationType }) { policy ->
                    val badgeTone = when (policy.category) {
                        OfflineOperationCategory.OFFLINE_QUEUE_ALLOWED -> BadgeTone.SUCCESS
                        OfflineOperationCategory.READ_ONLY_CACHE -> BadgeTone.PRIMARY
                        OfflineOperationCategory.REQUIRES_AUTHORIZATION -> BadgeTone.DEMO
                        OfflineOperationCategory.ONLINE_ONLY -> BadgeTone.ERROR
                    }
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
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
                                    text = policy.displayTitle,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                PosMawarBadge(
                                    text = if (policy.outboundSyncAllowed) "ALLOWLIST_8B" else policy.category.code,
                                    tone = badgeTone,
                                )
                            }
                            Text(
                                text = policy.policyReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (status.recentLogs.isNotEmpty()) {
                    item {
                        Text(
                            text = "Riwayat Teknis Terbaru (Aman & Terlindungi)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    items(status.recentLogs.take(15), key = { it.logId }) { log ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = log.outcome,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = formatSyncTimestamp(log.loggedAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = log.safeMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun StatusDetailLine(
    label: String,
    value: String,
    valueTag: String? = null,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val stackVertically = maxWidth < 380.dp || value.length > 26 || label.length > 24
        if (stackVertically) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    softWrap = true,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    softWrap = true,
                    modifier = if (valueTag != null) Modifier.testTag(valueTag) else Modifier,
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    softWrap = true,
                    modifier = Modifier.weight(0.45f),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End,
                    softWrap = true,
                    modifier = Modifier
                        .weight(0.55f)
                        .then(if (valueTag != null) Modifier.testTag(valueTag) else Modifier),
                )
            }
        }
    }
}
