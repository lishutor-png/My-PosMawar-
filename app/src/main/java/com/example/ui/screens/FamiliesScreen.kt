package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.host.entity.FamilyEntity
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarHeaderBar
import com.example.ui.components.SectionHeaderRow
import com.example.ui.theme.PosMawarThemeTokens

@Composable
fun FamiliesScreen(
    families: List<FamilyEntity>,
    searchQuery: String,
    errorMessage: String?,
    onSearchChange: (String) -> Unit,
    onClearError: () -> Unit,
    onSaveFamily: (
        editingFamilyId: String?,
        headOfFamilyName: String,
        address: String,
        familyCardNumber: String?,
        rt: String?,
        rw: String,
        village: String,
    ) -> Unit,
    onOpenFamilyDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    var showAddDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (onBack != null) {
                PosMawarHeaderBar(
                    title = "Data Keluarga",
                    onBack = onBack,
                    backTestTag = "families_back_button",
                )
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    onClearError()
                    showAddDialog = true
                },
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text("Tambah Keluarga") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("add_family_fab"),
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
                    .imePadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = "Data Keluarga RW 04",
                        subtitle = "Daftar kepala keluarga & relasi anggota Posyandu Mawar Indah",
                        badgeText = "${families.size} KK",
                        badgeTone = BadgeTone.PRIMARY,
                    )
                }

                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchChange,
                        placeholder = { Text("Cari nama kepala keluarga, No. KK, atau alamat") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("family_search_input"),
                    )
                }

                if (errorMessage != null) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onClearError) {
                                    Text("Tutup")
                                }
                            }
                        }
                    }
                }

                if (families.isEmpty()) {
                    item {
                        EmptyDirectoryCard(
                            icon = Icons.Outlined.FamilyRestroom,
                            title = "Belum Ada Data Keluarga",
                            description = "Tambahkan kartu keluarga untuk mengelompokkan ibu, bayi, balita, maupun lansia dalam satu rumah tangga.",
                        )
                    }
                } else {
                    items(families, key = { it.familyId }) { family ->
                        FamilyListCard(
                            family = family,
                            onClick = { onOpenFamilyDetail(family.familyId) },
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        FamilyFormDialog(
            initialFamily = null,
            onDismiss = { showAddDialog = false },
            onConfirm = { head, addr, kk, rt, rw, village ->
                onSaveFamily(null, head, addr, kk, rt, rw, village)
                showAddDialog = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FamilyListCard(
    family: FamilyEntity,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("family_card_${family.familyId}"),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.HomeWork,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = family.headOfFamilyName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    PosMawarBadge(
                        text = buildString {
                            if (!family.rt.isNullOrBlank()) append("RT ${family.rt} • ")
                            append(family.rw)
                        },
                        tone = BadgeTone.ROSE,
                    )
                }
                if (!family.familyCardNumber.isNullOrBlank()) {
                    Text(
                        text = "No. KK: ${family.familyCardNumber}",
                        style = MaterialTheme.typography.labelMedium,
                        color = PosMawarThemeTokens.semantic.primaryText,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${family.address}, ${family.village}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun FamilyFormDialog(
    initialFamily: FamilyEntity?,
    onDismiss: () -> Unit,
    onConfirm: (
        headOfFamilyName: String,
        address: String,
        familyCardNumber: String?,
        rt: String?,
        rw: String,
        village: String,
    ) -> Unit,
) {
    var headOfFamilyName by remember(initialFamily) { mutableStateOf(initialFamily?.headOfFamilyName.orEmpty()) }
    var familyCardNumber by remember(initialFamily) { mutableStateOf(initialFamily?.familyCardNumber.orEmpty()) }
    var address by remember(initialFamily) { mutableStateOf(initialFamily?.address.orEmpty()) }
    var rt by remember(initialFamily) { mutableStateOf(initialFamily?.rt.orEmpty()) }
    var rw by remember(initialFamily) { mutableStateOf(initialFamily?.rw ?: "RW 04") }
    var village by remember(initialFamily) { mutableStateOf(initialFamily?.village ?: "Kelurahan Manyaran") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialFamily == null) "Tambah Data Keluarga" else "Edit Data Keluarga",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = headOfFamilyName,
                    onValueChange = { headOfFamilyName = it },
                    label = { Text("Nama Kepala Keluarga *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("family_head_input"),
                )
                OutlinedTextField(
                    value = familyCardNumber,
                    onValueChange = { familyCardNumber = it },
                    label = { Text("Nomor KK (Opsional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("family_kk_input"),
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Alamat *") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("family_address_input"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = rt,
                        onValueChange = { rt = it },
                        label = { Text("RT") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = rw,
                        onValueChange = { rw = it },
                        label = { Text("RW") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = village,
                    onValueChange = { village = it },
                    label = { Text("Kelurahan") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        headOfFamilyName,
                        address,
                        familyCardNumber.takeIf { it.isNotBlank() },
                        rt.takeIf { it.isNotBlank() },
                        rw,
                        village,
                    )
                },
                enabled = headOfFamilyName.isNotBlank() && address.isNotBlank(),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("family_save_button"),
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Batal")
            }
        },
    )
}

@Composable
fun EmptyDirectoryCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
