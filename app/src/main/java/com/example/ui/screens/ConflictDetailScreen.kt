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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.sync.ConflictFieldDetailDto
import com.example.core.sync.ConflictPolicyRegistry
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.formatSyncTimestamp
import com.example.ui.viewmodel.ConflictResolutionViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConflictDetailScreen(
    viewModel: ConflictResolutionViewModel,
    conflictId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val detail by viewModel.selectedDetail.collectAsStateWithLifecycle()
    val manualChoices by viewModel.manualChoices.collectAsStateWithLifecycle()
    val manualValues by viewModel.manualValues.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val isResolving by viewModel.isResolving.collectAsStateWithLifecycle()
    val statusMsg by viewModel.statusMessage.collectAsStateWithLifecycle()
    val errorMsg by viewModel.errorMessage.collectAsStateWithLifecycle()

    var resolutionNote by remember(conflictId) { mutableStateOf("") }
    var correctionNote by remember(conflictId) { mutableStateOf("") }

    LaunchedEffect(conflictId) {
        viewModel.clearMessages()
        viewModel.loadConflictDetail(conflictId, markUnderReview = true)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Detail Konflik Data", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("conflict_detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadConflictDetail(conflictId, markUnderReview = false) },
                        modifier = Modifier.testTag("conflict_detail_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Muat Ulang Detail Konflik",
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
                    .testTag("conflict_detail_column"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (isLoading || isResolving) {
                    item {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                statusMsg?.let { msg ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("conflict_detail_status_banner"),
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("conflict_detail_error_banner"),
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                val current = detail
                if (current == null) {
                    if (!isLoading) {
                        item {
                            Text(
                                text = "Detail konflik tidak tersedia.",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    return@LazyColumn
                }

                val summary = current.summary
                val domainRule = ConflictPolicyRegistry.ruleFor(summary.entityType)
                val isClinicalOrLocked = ConflictPolicyRegistry.isClinicalEntity(summary.entityType) ||
                    ConflictPolicyRegistry.isReferralOrClosedDomainEntity(summary.entityType) ||
                    summary.conflictType == DatabaseConstants.ConflictType.HISTORICAL_DATA_CONFLICT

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
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = summary.entityDisplayLabel?.takeIf { it.isNotBlank() } ?: summary.entityId,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                PosMawarBadge(
                                    text = DatabaseConstants.ConflictStatus.displayLabel(summary.conflictStatus),
                                    tone = if (DatabaseConstants.ConflictStatus.isTerminal(summary.conflictStatus)) {
                                        BadgeTone.SUCCESS
                                    } else {
                                        BadgeTone.DEMO
                                    },
                                    modifier = Modifier.testTag("conflict_detail_status_badge"),
                                )
                            }

                            Text(
                                text = "${DatabaseConstants.ConflictType.displayLabel(summary.conflictType)} • ${domainRule.displayLabel}",
                                style = MaterialTheme.typography.labelMedium,
                                color = PosMawarThemeTokens.semantic.primaryText,
                            )
                            Text(
                                text = summary.safeSummary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            HorizontalDivider()
                            DetailRow("Versi Kiriman Client", "v${summary.clientBaseVersion}")
                            DetailRow("Versi Resmi Host", "v${summary.currentHostVersion}")
                            DetailRow("Terdeteksi", formatSyncTimestamp(summary.detectedAt))
                            summary.correctionEntityId?.let { corId ->
                                DetailRow("ID Catatan Koreksi Resmi", corId)
                            }

                            if (isClinicalOrLocked) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Security,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                        Text(
                                            text = domainRule.immutableNotice.ifBlank {
                                                "Data klinis, rujukan, atau riwayat sesi tertutup tidak boleh ditimpa langsung. Hanya Ketua Posyandu yang berwenang membuat catatan koreksi resmi atau mempertahankan versi Host."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (current.fieldDetails.isNotEmpty()) {
                    item {
                        Text(
                            text = "Perbandingan Kolom Data",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    items(current.fieldDetails, key = { it.fieldDetailId }) { field ->
                        val canEditField = !DatabaseConstants.ConflictStatus.isTerminal(summary.conflictStatus) &&
                            viewModel.canResolveStrategy(summary, DatabaseConstants.ConflictResolutionStrategy.MANUAL_RESOLUTION)
                        FieldComparisonCard(
                            field = field,
                            canSelectChoice = canEditField,
                            selectedSource = manualChoices[field.fieldName] ?: "HOST",
                            manualValue = manualValues[field.fieldName] ?: "",
                            onSelectSource = { src, manualVal ->
                                viewModel.setManualFieldChoice(field.fieldName, src, manualVal)
                            },
                        )
                    }
                }

                if (!DatabaseConstants.ConflictStatus.isTerminal(summary.conflictStatus)) {
                    item {
                        val candidateStrategies = listOf(
                            DatabaseConstants.ConflictResolutionStrategy.ACCEPT_HOST_VERSION,
                            DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE,
                            DatabaseConstants.ConflictResolutionStrategy.ACCEPT_CLIENT_CHANGE,
                            DatabaseConstants.ConflictResolutionStrategy.MANUAL_RESOLUTION,
                            DatabaseConstants.ConflictResolutionStrategy.CREATE_CORRECTION,
                            DatabaseConstants.ConflictResolutionStrategy.DEFER_RESOLUTION,
                            DatabaseConstants.ConflictResolutionStrategy.REJECT_MUTATION,
                        )
                        val allowedStrategies = candidateStrategies.filter {
                            viewModel.canResolveStrategy(summary, it)
                        }

                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("conflict_actions_card"),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Pilih Keputusan Penyelesaian",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )

                                if (allowedStrategies.isEmpty()) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Outlined.Lock, contentDescription = null)
                                            Text(
                                                text = "Peran aktif saat ini hanya memiliki izin melihat konflik. Hubungi Ketua Posyandu atau Admin untuk menindaklanjuti.",
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                } else {
                                    OutlinedTextField(
                                        value = resolutionNote,
                                        onValueChange = { resolutionNote = it },
                                        label = { Text("Catatan keputusan (audit trail)") },
                                        placeholder = { Text("Contoh: Verifikasi alamat terbaru dengan peserta") },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("conflict_resolution_note_input"),
                                    )

                                    if (DatabaseConstants.ConflictResolutionStrategy.CREATE_CORRECTION in allowedStrategies) {
                                        OutlinedTextField(
                                            value = correctionNote,
                                            onValueChange = { correctionNote = it },
                                            label = { Text("Alasan catatan koreksi resmi") },
                                            placeholder = { Text("Wajib jelas untuk audit klinis/riwayat") },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("conflict_correction_note_input"),
                                        )
                                    }

                                    allowedStrategies.forEach { strategy ->
                                        val isDestructiveOrReject = strategy == DatabaseConstants.ConflictResolutionStrategy.REJECT_MUTATION
                                        val isPrimary = strategy == DatabaseConstants.ConflictResolutionStrategy.ACCEPT_HOST_VERSION ||
                                            strategy == DatabaseConstants.ConflictResolutionStrategy.CREATE_CORRECTION ||
                                            strategy == DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE

                                        if (isPrimary) {
                                            Button(
                                                onClick = {
                                                    viewModel.resolveConflict(
                                                        conflictId = summary.conflictId,
                                                        strategy = strategy,
                                                        resolutionNote = resolutionNote,
                                                        correctionNote = correctionNote,
                                                    )
                                                },
                                                enabled = !isResolving,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("resolve_btn_$strategy"),
                                            ) {
                                                Text(DatabaseConstants.ConflictResolutionStrategy.displayLabel(strategy))
                                            }
                                        } else {
                                            OutlinedButton(
                                                onClick = {
                                                    viewModel.resolveConflict(
                                                        conflictId = summary.conflictId,
                                                        strategy = strategy,
                                                        resolutionNote = resolutionNote,
                                                        correctionNote = correctionNote,
                                                    )
                                                },
                                                enabled = !isResolving,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("resolve_btn_$strategy"),
                                            ) {
                                                Text(
                                                    text = DatabaseConstants.ConflictResolutionStrategy.displayLabel(strategy),
                                                    color = if (isDestructiveOrReject) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (current.history.isNotEmpty()) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("conflict_history_card"),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Outlined.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "Riwayat Penanganan Konflik",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                current.history.forEach { entry ->
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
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
                                                    text = "${entry.action} -> ${DatabaseConstants.ConflictStatus.displayLabel(entry.newStatus)}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                Text(
                                                    text = formatSyncTimestamp(entry.createdAt),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Text(
                                                text = entry.note,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                }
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
private fun FieldComparisonCard(
    field: ConflictFieldDetailDto,
    canSelectChoice: Boolean,
    selectedSource: String,
    manualValue: String,
    onSelectSource: (String, String?) -> Unit,
) {
    val fieldTone = when (field.fieldStatus) {
        DatabaseConstants.ConflictFieldStatus.CONFLICTING -> BadgeTone.ERROR
        DatabaseConstants.ConflictFieldStatus.AUTO_MERGED,
        DatabaseConstants.ConflictFieldStatus.CHOSEN_HOST,
        DatabaseConstants.ConflictFieldStatus.CHOSEN_CLIENT,
        DatabaseConstants.ConflictFieldStatus.MANUAL_VALUE -> BadgeTone.SUCCESS
        else -> BadgeTone.PRIMARY
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("conflict_field_card_${field.fieldName}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = field.fieldLabel + (field.fieldGroup?.let { " (Kelompok: $it)" } ?: ""),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                PosMawarBadge(text = field.fieldStatus, tone = fieldTone)
            }

            DetailRow("Nilai Awal (Base)", field.baseValue ?: "-")
            DetailRow("Data Resmi Host", field.hostValue ?: "-")
            DetailRow("Kiriman Client", field.clientValue ?: "-")
            field.resolvedValue?.let { res ->
                DetailRow("Hasil Keputusan", res)
            }

            if (canSelectChoice && !field.isSensitive) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedSource == "HOST",
                        onClick = { onSelectSource("HOST", null) },
                        label = { Text("Host") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("field_choice_${field.fieldName}_HOST"),
                    )
                    FilterChip(
                        selected = selectedSource == "CLIENT",
                        onClick = { onSelectSource("CLIENT", null) },
                        label = { Text("Client") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("field_choice_${field.fieldName}_CLIENT"),
                    )
                    FilterChip(
                        selected = selectedSource == "MANUAL",
                        onClick = { onSelectSource("MANUAL", manualValue) },
                        label = { Text("Manual") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("field_choice_${field.fieldName}_MANUAL"),
                    )
                }
                if (selectedSource == "MANUAL") {
                    OutlinedTextField(
                        value = manualValue,
                        onValueChange = { onSelectSource("MANUAL", it) },
                        label = { Text("Nilai baru untuk ${field.fieldLabel}") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("field_manual_input_${field.fieldName}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
