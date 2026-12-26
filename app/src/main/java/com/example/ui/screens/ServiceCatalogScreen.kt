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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.core.service.CatalogUpsertPayload
import com.example.core.service.ServiceCatalogItemSummary
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.ServiceViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceCatalogScreen(
    viewModel: ServiceViewModel,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showUpsertDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<ServiceCatalogItemSummary?>(null) }

    LaunchedEffect(uiState.activeUserSession?.sessionToken) {
        viewModel.loadCatalog()
    }

    if (showUpsertDialog) {
        CatalogItemUpsertDialog(
            existing = editingItem,
            onConfirm = { payload ->
                val target = editingItem
                if (target == null) {
                    viewModel.createCatalogItem(payload) { showUpsertDialog = false }
                } else {
                    viewModel.updateCatalogItem(target.catalogItemId, payload) {
                        showUpsertDialog = false
                        editingItem = null
                    }
                }
            },
            onDismiss = {
                showUpsertDialog = false
                editingItem = null
            },
        )
    }

    val filterOptions = listOf(
        DatabaseConstants.SessionCategoryScope.SEMUA,
        DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
        DatabaseConstants.SessionCategoryScope.IBU_HAMIL,
        DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI,
        DatabaseConstants.SessionCategoryScope.LANSIA,
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Katalog Pelayanan Posyandu",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("service_catalog_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadCatalog() },
                        modifier = Modifier.testTag("service_catalog_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan katalog layanan",
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        floatingActionButton = {
            if (uiState.activeUserSession != null && uiState.canManageCatalog) {
                FloatingActionButton(
                    onClick = {
                        editingItem = null
                        showUpsertDialog = true
                    },
                    modifier = Modifier.testTag("service_catalog_add_fab"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Tambah Item Katalog Layanan")
                }
            }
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
                    .testTag("service_catalog_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isLoadingCatalog || uiState.isSubmitting) {
                    item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
                }

                uiState.errorMessage?.let { err ->
                    item {
                        VisitQueueFeedbackBanner(
                            message = err,
                            isError = true,
                            onDismiss = viewModel::clearMessages,
                        )
                    }
                }

                uiState.statusMessage?.let { msg ->
                    item {
                        VisitQueueFeedbackBanner(
                            message = msg,
                            isError = false,
                            onDismiss = viewModel::clearMessages,
                        )
                    }
                }

                if (uiState.activeUserSession == null) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Masuk Akun Diperlukan",
                            description = "Silakan masuk untuk melihat katalog layanan Posyandu.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewService && !uiState.canManageCatalog) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = "Akun Anda tidak memiliki izin melihat atau mengelola katalog layanan.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else {
                    if (!uiState.canManageCatalog) {
                        item {
                            SessionEmptyStateCard(
                                title = "Mode Baca-Saja",
                                description = "Pengelolaan katalog layanan hanya tersedia untuk Ketua atau Admin dengan izin services.manage_catalog.",
                            )
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            filterOptions.forEach { cat ->
                                FilterChip(
                                    selected = uiState.catalogFilterCategory == cat,
                                    onClick = { viewModel.loadCatalog(cat) },
                                    label = { Text(DatabaseConstants.SessionCategoryScope.displayLabel(cat)) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("catalog_filter_${cat.lowercase()}"),
                                )
                            }
                        }
                    }

                    if (uiState.catalogItems.isEmpty() && !uiState.isLoadingCatalog) {
                        item {
                            SessionEmptyStateCard(
                                title = "Belum Ada Item Katalog",
                                description = "Belum ada layanan terdaftar pada kategori filter ini.",
                            )
                        }
                    } else {
                        items(uiState.catalogItems, key = { it.catalogItemId }) { item ->
                            CatalogItemRowCard(
                                item = item,
                                canManage = uiState.canManageCatalog,
                                onEdit = {
                                    editingItem = item
                                    showUpsertDialog = true
                                },
                                onToggleActive = { next ->
                                    viewModel.toggleCatalogItemActive(item.catalogItemId, next)
                                },
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(72.dp)) }
            }
        }
    }
}

@Composable
private fun CatalogItemRowCard(
    item: ServiceCatalogItemSummary,
    canManage: Boolean,
    onEdit: () -> Unit,
    onToggleActive: (Boolean) -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("catalog_item_card_${item.serviceCode.lowercase()}"),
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    PosMawarBadge(text = item.categoryGroupLabel, tone = BadgeTone.PRIMARY)
                    PosMawarBadge(text = item.serviceKindLabel, tone = BadgeTone.NEUTRAL)
                }
                PosMawarBadge(
                    text = if (item.isActive) "AKTIF" else "NONAKTIF",
                    tone = if (item.isActive) BadgeTone.SUCCESS else BadgeTone.DEMO,
                )
            }
            Text(
                text = "${item.serviceName} (${item.serviceCode})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = item.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (item.requiresAuthorizedClinicalRole || !item.defaultUnit.isNullOrBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (item.requiresAuthorizedClinicalRole) {
                        PosMawarBadge(text = "WAJIB PETUGAS BERWENANG", tone = BadgeTone.ERROR)
                    }
                    item.defaultUnit?.let {
                        PosMawarBadge(text = "Satuan: $it", tone = BadgeTone.NEUTRAL)
                    }
                }
            }
            if (canManage) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = item.isActive,
                            onCheckedChange = onToggleActive,
                            modifier = Modifier.testTag("catalog_toggle_${item.serviceCode.lowercase()}"),
                        )
                        Text(
                            text = if (item.isActive) "Aktif dipilih di form" else "Dinonaktifkan",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("catalog_edit_${item.serviceCode.lowercase()}"),
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Ubah item katalog ${item.serviceName}")
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogItemUpsertDialog(
    existing: ServiceCatalogItemSummary?,
    onConfirm: (CatalogUpsertPayload) -> Unit,
    onDismiss: () -> Unit,
) {
    var code by remember(existing) { mutableStateOf(existing?.serviceCode.orEmpty()) }
    var name by remember(existing) { mutableStateOf(existing?.serviceName.orEmpty()) }
    var categoryGroup by remember(existing) {
        mutableStateOf(existing?.categoryGroup ?: DatabaseConstants.SessionCategoryScope.BAYI_BALITA)
    }
    var serviceKind by remember(existing) {
        mutableStateOf(existing?.serviceKind ?: DatabaseConstants.ServiceCatalogKind.LAYANAN)
    }
    var description by remember(existing) { mutableStateOf(existing?.description.orEmpty()) }
    var defaultUnit by remember(existing) { mutableStateOf(existing?.defaultUnit.orEmpty()) }
    var requiresClinical by remember(existing) { mutableStateOf(existing?.requiresAuthorizedClinicalRole ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (existing == null) "Tambah Pelayanan Katalog" else "Ubah Pelayanan Katalog")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("Kode Pelayanan *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("catalog_dialog_code_input"),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama Pelayanan *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("catalog_dialog_name_input"),
                )
                Text("Kelompok Kategori", style = MaterialTheme.typography.labelSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        DatabaseConstants.SessionCategoryScope.BAYI_BALITA,
                        DatabaseConstants.SessionCategoryScope.IBU_HAMIL,
                        DatabaseConstants.SessionCategoryScope.IBU_NIFAS_MENYUSUI,
                        DatabaseConstants.SessionCategoryScope.LANSIA,
                        DatabaseConstants.SessionCategoryScope.SEMUA,
                    ).forEach { cat ->
                        FilterChip(
                            selected = categoryGroup == cat,
                            onClick = { categoryGroup = cat },
                            label = { Text(DatabaseConstants.SessionCategoryScope.displayLabel(cat)) },
                        )
                    }
                }
                Text("Jenis Layanan", style = MaterialTheme.typography.labelSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DatabaseConstants.ServiceCatalogKind.ALL_KINDS.forEach { kind ->
                        FilterChip(
                            selected = serviceKind == kind,
                            onClick = { serviceKind = kind },
                            label = { Text(DatabaseConstants.ServiceCatalogKind.displayLabel(kind)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Deskripsi *") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("catalog_dialog_description_input"),
                )
                OutlinedTextField(
                    value = defaultUnit,
                    onValueChange = { defaultUnit = it },
                    label = { Text("Satuan Default (opsional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = requiresClinical,
                        onCheckedChange = { requiresClinical = it },
                    )
                    Text(
                        text = "Wajib petugas berwenang (vitamin/suplemen)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        CatalogUpsertPayload(
                            serviceCode = code,
                            serviceName = name,
                            categoryGroup = categoryGroup,
                            serviceKind = serviceKind,
                            description = description,
                            defaultUnit = defaultUnit.takeIf { it.isNotBlank() },
                            requiresAuthorizedClinicalRole = requiresClinical,
                            sortOrder = existing?.sortOrder ?: 100,
                            isActive = existing?.isActive ?: true,
                        ),
                    )
                },
                modifier = Modifier.testTag("catalog_dialog_save_button"),
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
    )
}
