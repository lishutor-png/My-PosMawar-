package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.sync.ClientConnectionState
import com.example.core.sync.MutationSyncState
import com.example.core.sync.SanitizedMutationSummary
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SectionHeaderRow
import com.example.ui.components.formatSyncTimestamp
import com.example.ui.viewmodel.SyncStatusViewModel
import com.example.ui.theme.PosMawarThemeTokens

fun mutationStatusTone(state: MutationSyncState): BadgeTone = when (state) {
    MutationSyncState.PENDING -> BadgeTone.PRIMARY
    MutationSyncState.SYNCING -> BadgeTone.PRIMARY
    MutationSyncState.RETRY_WAIT -> BadgeTone.DEMO
    MutationSyncState.ACKNOWLEDGED -> BadgeTone.SUCCESS
    MutationSyncState.CONFLICT -> BadgeTone.ERROR
    MutationSyncState.REJECTED -> BadgeTone.ERROR
    MutationSyncState.CANCELLED -> BadgeTone.NEUTRAL
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingMutationListScreen(
    viewModel: SyncStatusViewModel,
    onOpenMutationDetail: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mutations by viewModel.mutations.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()
    val isBusy by viewModel.isActionBusy.collectAsStateWithLifecycle()
    val statusMsg by viewModel.statusMessage.collectAsStateWithLifecycle()
    val errorMsg by viewModel.errorMessage.collectAsStateWithLifecycle()

    val connState = syncStatus.connection.connectionState
    val certErrorActive = connState == ClientConnectionState.CERTIFICATE_ERROR

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Antrean Mutasi Lokal", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("pending_mutations_back_button"),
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
                    .testTag("pending_mutations_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = "Daftar Antrean Mutasi Client",
                        subtitle = "Payload terenkripsi per perangkat & akun; tidak ada hapus massal untuk menjaga integritas data",
                        badgeText = "${mutations.size} item",
                        badgeTone = BadgeTone.PRIMARY,
                    )
                }

                if (certErrorActive) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pending_mutations_cert_error_banner"),
                        ) {
                            Text(
                                text = "Pengiriman & coba ulang dihentikan karena kesalahan pin sertifikat TLS Host. Periksa pairing Host terlebih dahulu.",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                } else if (connState == ClientConnectionState.AUTH_REQUIRED) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pending_mutations_auth_warning_banner"),
                        ) {
                            Text(
                                text = "Login kader aktif diperlukan untuk mengirim antrean ke Host.",
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                errorMsg?.let { msg ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = msg,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                statusMsg?.let { msg ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = msg,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedFilter == null,
                            onClick = { viewModel.setFilter(null) },
                            label = { Text("Semua (${syncStatus.counts.totalActiveCount + syncStatus.counts.acknowledgedCount + syncStatus.counts.cancelledCount})") },
                            modifier = Modifier.testTag("filter_mutation_all"),
                        )
                        MutationSyncState.entries.forEach { st ->
                            FilterChip(
                                selected = selectedFilter == st,
                                onClick = { viewModel.setFilter(st) },
                                label = { Text(st.label) },
                                modifier = Modifier.testTag("filter_mutation_${st.code.lowercase()}"),
                            )
                        }
                    }
                }

                if (mutations.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pending_mutations_empty_state"),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Belum ada antrean mutasi pada filter ini",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Perubahan yang ditunda atau gagal sinkronisasi akan tampil di sini tanpa menampilkan data sensitif mentah.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(mutations, key = { it.mutationId }) { item ->
                        SanitizedMutationCard(
                            item = item,
                            allowRetry = item.isRetryable && !item.isLockedForCurrentUser && !certErrorActive && !isBusy,
                            showRetryButton = item.isRetryable && !item.isLockedForCurrentUser && !certErrorActive,
                            onOpenDetail = { onOpenMutationDetail(item.mutationId) },
                            onRetry = { viewModel.retrySingleMutation(item.mutationId) },
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun SanitizedMutationCard(
    item: SanitizedMutationSummary,
    allowRetry: Boolean,
    showRetryButton: Boolean,
    onOpenDetail: () -> Unit,
    onRetry: () -> Unit,
) {
    Card(
        onClick = onOpenDetail,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mutation_item_${item.mutationId}"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "#${item.sequenceNumber} • ${item.operationLabel}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                PosMawarBadge(
                    text = item.status.label,
                    tone = mutationStatusTone(item.status),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PosMawarBadge(text = "${item.entityType} • ${item.entityReference}", tone = BadgeTone.NEUTRAL)
                if (item.isLockedForCurrentUser) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = "Terkunci oleh akun pemilik",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.tertiary,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Terkunci akun pemilik",
                            style = MaterialTheme.typography.labelSmall,
                            color = PosMawarThemeTokens.semantic.primaryText,
                        )
                    }
                }
            }

            Text(
                text = "Dibuat: ${formatSyncTimestamp(item.createdAtClient)} • Percobaan: ${item.retryCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            item.lastAttemptAt?.let { attemptAt ->
                Text(
                    text = "Percobaan terakhir: ${formatSyncTimestamp(attemptAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item.hostTransactionId?.let { trxId ->
                Text(
                    text = "Hasil Host: Diakui (${trxId.take(18)}) • ${formatSyncTimestamp(item.acknowledgedAtHost)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = PosMawarThemeTokens.semantic.primaryText,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            item.lastErrorSafeMessage?.let { safeErr ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (item.status == MutationSyncState.CONFLICT || item.status == MutationSyncState.REJECTED) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = safeErr,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.status == MutationSyncState.CONFLICT || item.status == MutationSyncState.REJECTED) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onOpenDetail,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("mutation_detail_button_${item.mutationId}"),
                ) {
                    Text("Lihat Detail")
                }
                if (showRetryButton) {
                    OutlinedButton(
                        onClick = onRetry,
                        enabled = allowRetry,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("mutation_retry_button_${item.mutationId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Coba Kembali")
                    }
                }
            }
        }
    }
}
