package com.example.ui.screens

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
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.followup.FollowUpFilterQuery
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.FollowUpSummaryCard
import com.example.ui.components.ReferralSummaryCard
import com.example.ui.viewmodel.FollowUpViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowUpListScreen(
    viewModel: FollowUpViewModel,
    initialFilter: FollowUpFilterQuery = FollowUpFilterQuery(),
    onOpenFollowUpDetail: (String) -> Unit,
    onOpenReferralDetail: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var activeTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember(initialFilter) { mutableStateOf(initialFilter.searchQuery) }

    LaunchedEffect(initialFilter, uiState.activeUserSession?.sessionToken) {
        viewModel.updateListFilter(initialFilter)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Daftar Tindak Lanjut & Rujukan",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("followup_list_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadList() },
                        modifier = Modifier.testTag("followup_list_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan daftar",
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
            Column(
                modifier = Modifier
                    .widthIn(max = 820.dp)
                    .fillMaxSize(),
            ) {
                if (uiState.canViewReferrals) {
                    val tabActiveColor = com.example.ui.theme.PosMawarThemeTokens.semantic.primaryText
                    val tabInactiveColor = MaterialTheme.colorScheme.onSurfaceVariant
                    TabRow(
                        selectedTabIndex = activeTab,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = tabActiveColor,
                    ) {
                        Tab(
                            selected = activeTab == 0,
                            onClick = { activeTab = 0 },
                            selectedContentColor = tabActiveColor,
                            unselectedContentColor = tabInactiveColor,
                            text = { Text("Tindak Lanjut (${uiState.followUpList.size})") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("followup_tab_followups"),
                        )
                        Tab(
                            selected = activeTab == 1,
                            onClick = { activeTab = 1 },
                            selectedContentColor = tabActiveColor,
                            unselectedContentColor = tabInactiveColor,
                            text = { Text("Rujukan (${uiState.referralsList.size})") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("followup_tab_referrals"),
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("followup_list_items"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (uiState.isLoadingList) {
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
                                description = "Silakan masuk akun kader untuk melihat daftar tindak lanjut dan rujukan.",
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
                    } else {
                        item {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = {
                                    searchQuery = it
                                    viewModel.updateListFilter(uiState.filter.copy(searchQuery = it))
                                },
                                label = { Text("Cari nama peserta, kode, alasan, atau fasilitas") },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(
                                            onClick = {
                                                searchQuery = ""
                                                viewModel.updateListFilter(uiState.filter.copy(searchQuery = ""))
                                            },
                                        ) {
                                            Icon(Icons.Outlined.Clear, contentDescription = "Hapus pencarian")
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("followup_list_search_input"),
                            )
                        }

                        if (activeTab == 0) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FilterChip(
                                        selected = uiState.filter.status == null && !uiState.filter.onlyOverdue && !uiState.filter.onlyUnassigned,
                                        onClick = {
                                            viewModel.updateListFilter(
                                                uiState.filter.copy(
                                                    status = null,
                                                    onlyOverdue = false,
                                                    onlyUnassigned = false,
                                                ),
                                            )
                                        },
                                        label = { Text("Semua") },
                                    )
                                    DatabaseConstants.FollowUpStatus.ALL_STATUSES.forEach { st ->
                                        FilterChip(
                                            selected = uiState.filter.status == st,
                                            onClick = {
                                                val next = if (uiState.filter.status == st) null else st
                                                viewModel.updateListFilter(uiState.filter.copy(status = next))
                                            },
                                            label = { Text(DatabaseConstants.FollowUpStatus.displayLabel(st)) },
                                        )
                                    }
                                    FilterChip(
                                        selected = uiState.filter.onlyOverdue,
                                        onClick = {
                                            viewModel.updateListFilter(uiState.filter.copy(onlyOverdue = !uiState.filter.onlyOverdue))
                                        },
                                        label = { Text("Terlambat") },
                                    )
                                    FilterChip(
                                        selected = uiState.filter.onlyUnassigned,
                                        onClick = {
                                            viewModel.updateListFilter(uiState.filter.copy(onlyUnassigned = !uiState.filter.onlyUnassigned))
                                        },
                                        label = { Text("Tanpa PJ") },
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
                                    DatabaseConstants.FollowUpPriority.ALL_PRIORITIES.forEach { pr ->
                                        FilterChip(
                                            selected = uiState.filter.priority == pr,
                                            onClick = {
                                                val next = if (uiState.filter.priority == pr) null else pr
                                                viewModel.updateListFilter(uiState.filter.copy(priority = next))
                                            },
                                            label = { Text("Prioritas: ${DatabaseConstants.FollowUpPriority.displayLabel(pr)}") },
                                        )
                                    }
                                    uiState.categories.forEach { cat ->
                                        FilterChip(
                                            selected = uiState.filter.categoryCode == cat.categoryCode,
                                            onClick = {
                                                val next = if (uiState.filter.categoryCode == cat.categoryCode) null else cat.categoryCode
                                                viewModel.updateListFilter(uiState.filter.copy(categoryCode = next))
                                            },
                                            label = { Text(cat.categoryName) },
                                        )
                                    }
                                }
                            }

                            if (uiState.followUpList.isEmpty() && !uiState.isLoadingList) {
                                item {
                                    SessionEmptyStateCard(
                                        title = "Tidak Ada Data Tindak Lanjut",
                                        description = "Ubah filter atau buat tindak lanjut baru dari halaman peserta, kunjungan, pemeriksaan, atau meja layanan.",
                                    )
                                }
                            } else {
                                items(uiState.followUpList, key = { it.followUpId }) { record ->
                                    FollowUpSummaryCard(
                                        record = record,
                                        onClick = { onOpenFollowUpDetail(record.followUpId) },
                                        testTag = "followup_list_card_${record.followUpId}",
                                    )
                                }
                            }
                        } else {
                            if (uiState.referralsList.isEmpty() && !uiState.isLoadingList) {
                                item {
                                    SessionEmptyStateCard(
                                        title = "Tidak Ada Data Rujukan",
                                        description = "Belum ada catatan rujukan peserta yang cocok dengan pencarian.",
                                    )
                                }
                            } else {
                                items(uiState.referralsList, key = { it.referralId }) { ref ->
                                    ReferralSummaryCard(
                                        record = ref,
                                        onClick = { onOpenReferralDetail(ref.referralId) },
                                        testTag = "referral_list_card_${ref.referralId}",
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
