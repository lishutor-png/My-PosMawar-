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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.Elderly
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.PregnantWoman
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.DeviceMode
import com.example.core.model.ParticipantCategory
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.ui.components.BadgeTone
import com.example.ui.components.DemoNoticeBanner
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarHeaderBar
import com.example.ui.components.SectionHeaderRow

@Composable
fun ParticipantsScreen(
    participants: List<ParticipantEntity>,
    families: List<FamilyEntity>,
    searchQuery: String,
    selectedCategory: ParticipantCategory?,
    showArchived: Boolean,
    deviceMode: DeviceMode,
    onSearchChange: (String) -> Unit,
    onSelectCategory: (ParticipantCategory?) -> Unit,
    onToggleArchived: (Boolean) -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenFamilies: () -> Unit,
    onAddParticipant: () -> Unit,
    onOpenParticipantDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onOpenBulkQrExport: (() -> Unit)? = null,
) {
    val familyMap = families.associateBy { it.familyId }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (onBack != null) {
                PosMawarHeaderBar(
                    title = if (showArchived) "Arsip Peserta" else "Data Peserta",
                    onBack = onBack,
                    backTestTag = "participants_back_button",
                )
            }
        },
        floatingActionButton = {
            if (!showArchived) {
                ExtendedFloatingActionButton(
                    onClick = onAddParticipant,
                    icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                    text = { Text("Tambah Peserta") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("add_participant_fab"),
                )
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
                    .widthIn(max = 840.dp)
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = if (showArchived) "Arsip Peserta" else "Daftar Peserta Posyandu",
                        subtitle = "Identitas permanen berbasis ID internal SQLite",
                        badgeText = "${participants.size} DATA",
                        badgeTone = if (showArchived) BadgeTone.DEMO else BadgeTone.PRIMARY,
                    )
                }

                if (deviceMode == DeviceMode.CLIENT) {
                    item {
                        DemoNoticeBanner(
                            title = "Mode Client • Data Lokal & Sinkronisasi",
                            message = "Daftar peserta menampilkan data lokal perangkat. Perubahan akan disinkronkan ke Host saat koneksi HTTPS lokal tersedia.",
                            tone = BadgeTone.PRIMARY,
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onOpenQrScanner,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("participants_scan_qr_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pindai QR")
                        }
                        OutlinedButton(
                            onClick = onOpenFamilies,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("participants_families_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FamilyRestroom,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Keluarga (${families.size})")
                        }
                    }
                }

                if (onOpenBulkQrExport != null) {
                    item {
                        OutlinedButton(
                            onClick = onOpenBulkQrExport,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("participants_bulk_print_qr_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Print,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Cetak Semua QR Peserta",
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchChange,
                        placeholder = { Text("Cari nama atau kode peserta (cth. PM-0001)") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("participant_search_input"),
                    )
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedCategory == null && !showArchived,
                            onClick = {
                                onToggleArchived(false)
                                onSelectCategory(null)
                            },
                            label = { Text("Semua Aktif") },
                            modifier = Modifier.testTag("filter_all_active"),
                        )
                        ParticipantCategory.entries.forEach { category ->
                            FilterChip(
                                selected = selectedCategory == category,
                                onClick = {
                                    onSelectCategory(if (selectedCategory == category) null else category)
                                },
                                label = { Text(category.shortLabel) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                                modifier = Modifier.testTag("filter_cat_${category.name.lowercase()}"),
                            )
                        }
                        FilterChip(
                            selected = showArchived,
                            onClick = { onToggleArchived(!showArchived) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Archive,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text("Arsip") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            ),
                            modifier = Modifier.testTag("filter_archived_chip"),
                        )
                    }
                }

                if (participants.isEmpty()) {
                    item {
                        EmptyDirectoryCard(
                            icon = if (showArchived) Icons.Outlined.Archive else Icons.Outlined.Groups,
                            title = if (showArchived) "Arsip Peserta Kosong" else "Belum Ada Peserta Sesuai Filter",
                            description = if (showArchived) {
                                "Peserta yang diarsipkan (soft delete) akan muncul di sini dan dapat dipulihkan kapan saja."
                            } else {
                                "Tambahkan peserta baru menggunakan tombol Tambah Peserta atau ubah kata kunci pencarian."
                            },
                        )
                    }
                } else {
                    items(participants, key = { it.participantId }) { participant ->
                        ParticipantListCard(
                            participant = participant,
                            familyHeadName = participant.familyId?.let { familyMap[it]?.headOfFamilyName },
                            onClick = { onOpenParticipantDetail(participant.participantId) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParticipantListCard(
    participant: ParticipantEntity,
    familyHeadName: String?,
    onClick: () -> Unit,
) {
    val category = ParticipantCategory.entries.firstOrNull { it.name == participant.primaryCategory }
    val isRose = category == ParticipantCategory.IBU_HAMIL ||
        category == ParticipantCategory.IBU_NIFAS_MENYUSUI
    val icon = when (category) {
        ParticipantCategory.IBU_HAMIL -> Icons.Outlined.PregnantWoman
        ParticipantCategory.IBU_NIFAS_MENYUSUI -> Icons.Outlined.FavoriteBorder
        ParticipantCategory.BAYI, ParticipantCategory.BALITA -> Icons.Outlined.ChildCare
        ParticipantCategory.LANSIA -> Icons.Outlined.Elderly
        null -> Icons.Outlined.Groups
    }

    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("participant_card_${participant.participantId}"),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = if (isRose) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = category?.title ?: participant.primaryCategory,
                        tint = if (isRose) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = participant.fullName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    PosMawarBadge(
                        text = category?.shortLabel ?: participant.primaryCategory,
                        tone = if (isRose) BadgeTone.ROSE else BadgeTone.PRIMARY,
                    )
                }
                Text(
                    text = "${participant.participantCode} • Lahir ${participant.birthDate} • ${if (participant.gender == "L") "Laki-laki" else "Perempuan"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (familyHeadName != null) "KK: $familyHeadName" else participant.address,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (participant.isDeleted) {
                        PosMawarBadge(text = "ARSIP", tone = BadgeTone.DEMO)
                    }
                }
            }
        }
    }
}
