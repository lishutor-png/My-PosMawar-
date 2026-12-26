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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.model.ParticipantCategory
import com.example.data.local.host.entity.FamilyWithParticipants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SectionHeaderRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamilyDetailScreen(
    familyDetail: FamilyWithParticipants?,
    onBack: () -> Unit,
    onUpdateFamily: (
        familyId: String,
        headOfFamilyName: String,
        address: String,
        familyCardNumber: String?,
        rt: String?,
        rw: String,
        village: String,
    ) -> Unit,
    onAddMember: (familyId: String) -> Unit,
    onOpenParticipant: (participantId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showEditDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = familyDetail?.family?.headOfFamilyName ?: "Detail Keluarga",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("family_detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.cd_back_button),
                        )
                    }
                },
                actions = {
                    if (familyDetail != null) {
                        IconButton(
                            onClick = { showEditDialog = true },
                            modifier = Modifier.testTag("edit_family_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = "Edit Keluarga",
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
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
            if (familyDetail == null) {
                EmptyDirectoryCard(
                    icon = Icons.Outlined.HomeWork,
                    title = "Keluarga Tidak Ditemukan",
                    description = "Data keluarga tidak tersedia atau telah diarsipkan.",
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                val family = familyDetail.family
                val members = familyDetail.participants

                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 780.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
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
                                        text = family.headOfFamilyName,
                                        style = MaterialTheme.typography.headlineSmall,
                                    )
                                    PosMawarBadge(
                                        text = "ID: ${family.familyId.take(10)}",
                                        tone = BadgeTone.NEUTRAL,
                                    )
                                }
                                InfoPairRow("Nomor KK", family.familyCardNumber ?: "Tidak dicantumkan")
                                InfoPairRow("Alamat", family.address)
                                InfoPairRow(
                                    "RT / RW",
                                    "${family.rt?.takeIf { it.isNotBlank() } ?: "-"} / ${family.rw}",
                                )
                                InfoPairRow("Kelurahan", family.village)
                            }
                        }
                    }

                    item {
                        Button(
                            onClick = { onAddMember(family.familyId) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("add_family_member_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PersonAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Tambah Anggota Keluarga")
                        }
                    }

                    item {
                        SectionHeaderRow(
                            title = "Anggota Keluarga",
                            subtitle = "Terhubung permanen melalui family_id",
                            badgeText = "${members.size} PESERTA",
                            badgeTone = BadgeTone.PRIMARY,
                        )
                    }

                    if (members.isEmpty()) {
                        item {
                            EmptyDirectoryCard(
                                icon = Icons.Outlined.Groups,
                                title = "Belum Ada Anggota Terdaftar",
                                description = "Ketuk 'Tambah Anggota Keluarga' untuk mendaftarkan peserta pada keluarga ini.",
                            )
                        }
                    } else {
                        items(members, key = { it.participantId }) { member ->
                            val category = ParticipantCategory.entries.firstOrNull {
                                it.name == member.primaryCategory
                            }
                            Card(
                                onClick = { onOpenParticipant(member.participantId) },
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("family_member_card_${member.participantId}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = member.fullName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "${member.participantCode} • Lahir ${member.birthDate}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    PosMawarBadge(
                                        text = category?.shortLabel ?: member.primaryCategory,
                                        tone = BadgeTone.ROSE,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog && familyDetail != null) {
        FamilyFormDialog(
            initialFamily = familyDetail.family,
            onDismiss = { showEditDialog = false },
            onConfirm = { head, addr, kk, rt, rw, village ->
                onUpdateFamily(familyDetail.family.familyId, head, addr, kk, rt, rw, village)
                showEditDialog = false
            },
        )
    }
}

@Composable
fun InfoPairRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.38f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.62f),
        )
    }
}
