package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import com.example.core.followup.FollowUpFilterQuery
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.FollowUpHistoryCard
import com.example.ui.components.FollowUpSummaryCard
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.ReferralSummaryCard
import com.example.ui.viewmodel.FollowUpViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowUpHistoryScreen(
    viewModel: FollowUpViewModel,
    participantId: String,
    onCreateFollowUp: (String) -> Unit,
    onCreateReferral: (String) -> Unit,
    onOpenFollowUpDetail: (String) -> Unit,
    onOpenReferralDetail: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(participantId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadParticipantFollowUpHistory(participantId, FollowUpFilterQuery())
    }

    val bundle = uiState.participantBundle

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Riwayat Tindak Lanjut Peserta",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("followup_history_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadParticipantFollowUpHistory(participantId) },
                        modifier = Modifier.testTag("followup_history_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan riwayat tindak lanjut",
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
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
                    .testTag("followup_history_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isLoadingParticipantBundle) {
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

                if (uiState.activeUserSession == null) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Masuk Akun Diperlukan",
                            description = "Silakan masuk akun kader untuk melihat riwayat tindak lanjut peserta.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewFollowUps) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = "Akun Anda tidak memiliki izin followups.view.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (bundle != null) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "${bundle.participantName} (${bundle.participantCode})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    PosMawarBadge(bundle.participantCategoryLabel, BadgeTone.PRIMARY)
                                    PosMawarBadge("Aktif: ${bundle.activeCount}", BadgeTone.ROSE)
                                    if (bundle.overdueCount > 0) {
                                        PosMawarBadge("Terlambat: ${bundle.overdueCount}", BadgeTone.ERROR)
                                    }
                                }
                            }
                        }
                    }

                    if (uiState.canCreateFollowUp) {
                        item {
                            Button(
                                onClick = { onCreateFollowUp(bundle.participantId) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("followup_history_create_button"),
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null)
                                Text("  Catat Tindak Lanjut Baru")
                            }
                        }
                    }

                    if (uiState.canCreateReferral) {
                        item {
                            OutlinedButton(
                                onClick = { onCreateReferral(bundle.participantId) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("followup_history_create_referral_button"),
                            ) {
                                Icon(Icons.Outlined.LocalHospital, contentDescription = null)
                                Text("  Catat Rujukan Baru")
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
                                selected = uiState.participantHistoryFilter.status == null &&
                                    uiState.participantHistoryFilter.categoryCode == null,
                                onClick = {
                                    viewModel.loadParticipantFollowUpHistory(participantId, FollowUpFilterQuery())
                                },
                                label = { Text("Semua") },
                            )
                            DatabaseConstants.FollowUpStatus.ALL_STATUSES.forEach { st ->
                                FilterChip(
                                    selected = uiState.participantHistoryFilter.status == st,
                                    onClick = {
                                        val next = if (uiState.participantHistoryFilter.status == st) null else st
                                        viewModel.loadParticipantFollowUpHistory(
                                            participantId,
                                            uiState.participantHistoryFilter.copy(status = next),
                                        )
                                    },
                                    label = { Text(DatabaseConstants.FollowUpStatus.displayLabel(st)) },
                                )
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Daftar Tindak Lanjut (${bundle.followUps.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    if (bundle.followUps.isEmpty()) {
                        item {
                            SessionEmptyStateCard(
                                title = "Belum Ada Catatan Tindak Lanjut",
                                description = "Peserta belum memiliki catatan tindak lanjut yang sesuai filter.",
                            )
                        }
                    } else {
                        items(bundle.followUps, key = { it.followUpId }) { rec ->
                            FollowUpSummaryCard(
                                record = rec,
                                onClick = { onOpenFollowUpDetail(rec.followUpId) },
                                testTag = "participant_followup_card_${rec.followUpId}",
                            )
                        }
                    }

                    if (uiState.canViewReferrals) {
                        item {
                            Text(
                                text = "Riwayat Rujukan (${bundle.referrals.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (bundle.referrals.isEmpty()) {
                            item {
                                SessionEmptyStateCard(
                                    title = "Belum Ada Rujukan",
                                    description = "Peserta ini belum memiliki catatan rujukan ke fasilitas kesehatan.",
                                )
                            }
                        } else {
                            items(bundle.referrals, key = { it.referralId }) { ref ->
                                ReferralSummaryCard(
                                    record = ref,
                                    onClick = { onOpenReferralDetail(ref.referralId) },
                                    testTag = "participant_referral_card_${ref.referralId}",
                                )
                            }
                        }
                    }

                    item {
                        FollowUpHistoryCard(history = bundle.history)
                    }
                }
            }
        }
    }
}
