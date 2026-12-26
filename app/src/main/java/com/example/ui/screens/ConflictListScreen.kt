package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.sync.ConflictSummaryDto
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.formatSyncTimestamp
import com.example.ui.viewmodel.ConflictResolutionViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConflictListScreen(
    viewModel: ConflictResolutionViewModel,
    onOpenConflictDetail: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val conflicts by viewModel.conflicts.collectAsStateWithLifecycle()
    val unresolvedCount by viewModel.unresolvedCount.collectAsStateWithLifecycle()
    val statusFilter by viewModel.statusFilter.collectAsStateWithLifecycle()
    val typeFilter by viewModel.typeFilter.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val errorMsg by viewModel.errorMessage.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshConflicts()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Pusat Konflik Sinkronisasi", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("conflict_list_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.refreshConflicts() },
                        modifier = Modifier.testTag("conflict_list_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Muat Ulang Konflik",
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
                    .testTag("conflict_list_column"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isLoading) {
                    item {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = if (unresolvedCount > 0) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = if (unresolvedCount > 0) Icons.Outlined.WarningAmber else Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (unresolvedCount > 0) {
                                        "$unresolvedCount konflik perlu ditinjau"
                                    } else {
                                        "Tidak ada konflik aktif"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Konflik muncul saat data yang sama diubah di perangkat berbeda atau menyentuh aturan sesi/klinis. Tidak ada data yang tertimpa otomatis tanpa aturan.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            PosMawarBadge(
                                text = "$unresolvedCount aktif",
                                tone = if (unresolvedCount > 0) BadgeTone.DEMO else BadgeTone.SUCCESS,
                                modifier = Modifier.testTag("conflict_list_unresolved_badge"),
                            )
                        }
                    }
                }

                errorMsg?.let { err ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = statusFilter == "UNRESOLVED",
                            onClick = { viewModel.setStatusFilter("UNRESOLVED") },
                            label = { Text("Perlu Tindak Lanjut") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("conflict_filter_unresolved"),
                        )
                        FilterChip(
                            selected = statusFilter == "RESOLVED",
                            onClick = { viewModel.setStatusFilter("RESOLVED") },
                            label = { Text("Selesai") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("conflict_filter_resolved"),
                        )
                        FilterChip(
                            selected = statusFilter == "ALL",
                            onClick = { viewModel.setStatusFilter("ALL") },
                            label = { Text("Semua") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("conflict_filter_all"),
                        )
                    }
                }

                item {
                    val types = listOf(null) + DatabaseConstants.ConflictType.ALL_TYPES
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(types) { t ->
                            FilterChip(
                                selected = typeFilter == t,
                                onClick = { viewModel.setTypeFilter(t) },
                                label = {
                                    Text(
                                        text = t?.let { DatabaseConstants.ConflictType.displayLabel(it) } ?: "Semua Jenis",
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                }

                if (conflicts.isEmpty() && !isLoading) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Belum ada catatan konflik pada filter ini.",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Seluruh perubahan offline yang aman akan diteruskan ke Host sesuai antrean.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(conflicts, key = { it.conflictId }) { item ->
                        ConflictSummaryCard(
                            item = item,
                            onClick = { onOpenConflictDetail(item.conflictId) },
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun ConflictSummaryCard(
    item: ConflictSummaryDto,
    onClick: () -> Unit,
) {
    val statusTone = when (item.conflictStatus) {
        DatabaseConstants.ConflictStatus.RESOLVED,
        DatabaseConstants.ConflictStatus.AUTO_MERGED -> BadgeTone.SUCCESS
        DatabaseConstants.ConflictStatus.REJECTED -> BadgeTone.ERROR
        DatabaseConstants.ConflictStatus.DEFERRED,
        DatabaseConstants.ConflictStatus.UNDER_REVIEW -> BadgeTone.PRIMARY
        else -> BadgeTone.DEMO
    }
    val severityTone = when (item.severity) {
        DatabaseConstants.ConflictSeverity.CRITICAL,
        DatabaseConstants.ConflictSeverity.HIGH -> BadgeTone.ERROR
        DatabaseConstants.ConflictSeverity.MEDIUM -> BadgeTone.DEMO
        else -> BadgeTone.PRIMARY
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("conflict_card_${item.conflictId}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.entityDisplayLabel?.takeIf { it.isNotBlank() } ?: "${item.entityType} • ${item.entityId}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                PosMawarBadge(
                    text = DatabaseConstants.ConflictStatus.displayLabel(item.conflictStatus),
                    tone = statusTone,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PosMawarBadge(
                    text = DatabaseConstants.ConflictType.displayLabel(item.conflictType),
                    tone = severityTone,
                )
                Text(
                    text = "Client v${item.clientBaseVersion} vs Host v${item.currentHostVersion}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = item.safeSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = item.resolutionStrategy?.let {
                        "Keputusan: ${DatabaseConstants.ConflictResolutionStrategy.displayLabel(it)}"
                    } ?: "Ketuk untuk tinjau & pilih penyelesaian",
                    style = MaterialTheme.typography.labelSmall,
                    color = PosMawarThemeTokens.semantic.primaryText,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatSyncTimestamp(item.detectedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
