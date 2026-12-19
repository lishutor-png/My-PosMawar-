package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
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
import com.example.core.followup.FollowUpCategorySummary
import com.example.core.followup.FollowUpCategoryUpsertPayload
import com.example.core.followup.FollowUpFilterQuery
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.DemoNoticeBanner
import com.example.ui.components.FollowUpOverviewItemCard
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.ReferralSummaryCard
import com.example.ui.viewmodel.FollowUpViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FollowUpDashboardScreen(
    viewModel: FollowUpViewModel,
    onOpenList: (FollowUpFilterQuery) -> Unit,
    onOpenFollowUpDetail: (String) -> Unit,
    onOpenReferralDetail: (String) -> Unit,
    onOpenParticipantDirectory: () -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showCategoryDialog by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<FollowUpCategorySummary?>(null) }

    LaunchedEffect(uiState.activeUserSession?.sessionToken) {
        viewModel.loadDashboard()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Tindak Lanjut & Rujukan",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("followup_dashboard_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadDashboard() },
                        modifier = Modifier.testTag("followup_dashboard_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan dashboard tindak lanjut",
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
                    .testTag("followup_dashboard_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isLoadingDashboard || uiState.isSubmitting) {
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
                            description = "Silakan masuk akun kader Posyandu untuk mengakses tindak lanjut dan rujukan peserta.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canViewFollowUps) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = "Akun Anda tidak memiliki izin followups.view untuk melihat modul tindak lanjut.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else {
                    val dash = uiState.dashboard
                    if (dash != null) {
                        item {
                            DemoNoticeBanner(
                                title = "Ringkasan Administratif Non-Diagnostik",
                                message = dash.privacyNotice,
                            )
                        }

                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Ringkasan Status (Tanggal Acuan: ${dash.referenceDate})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        PosMawarBadge("Selesai: ${dash.completedCount}", BadgeTone.SUCCESS)
                                    }
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        DashboardCounterChip(
                                            label = "Terbuka (${dash.openCount})",
                                            tone = BadgeTone.ROSE,
                                            testTag = "followup_metric_open",
                                            onClick = { onOpenList(FollowUpFilterQuery(status = DatabaseConstants.FollowUpStatus.OPEN)) },
                                        )
                                        DashboardCounterChip(
                                            label = "Dijadwalkan (${dash.scheduledCount})",
                                            tone = BadgeTone.PRIMARY,
                                            testTag = "followup_metric_scheduled",
                                            onClick = { onOpenList(FollowUpFilterQuery(status = DatabaseConstants.FollowUpStatus.SCHEDULED)) },
                                        )
                                        DashboardCounterChip(
                                            label = "Berjalan (${dash.inProgressCount})",
                                            tone = BadgeTone.PRIMARY,
                                            testTag = "followup_metric_in_progress",
                                            onClick = { onOpenList(FollowUpFilterQuery(status = DatabaseConstants.FollowUpStatus.IN_PROGRESS)) },
                                        )
                                        DashboardCounterChip(
                                            label = "Lewat Tanggal (${dash.overdueCount})",
                                            tone = BadgeTone.ERROR,
                                            testTag = "followup_metric_overdue",
                                            onClick = { onOpenList(FollowUpFilterQuery(onlyOverdue = true)) },
                                        )
                                        DashboardCounterChip(
                                            label = "Segera (${dash.urgentCount})",
                                            tone = BadgeTone.ERROR,
                                            testTag = "followup_metric_urgent",
                                            onClick = { onOpenList(FollowUpFilterQuery(priority = DatabaseConstants.FollowUpPriority.SEGERA)) },
                                        )
                                        DashboardCounterChip(
                                            label = "Belum PJ (${dash.unassignedCount})",
                                            tone = BadgeTone.DEMO,
                                            testTag = "followup_metric_unassigned",
                                            onClick = { onOpenList(FollowUpFilterQuery(onlyUnassigned = true)) },
                                        )
                                        DashboardCounterChip(
                                            label = "Tak Terhubung (${dash.unreachableCount})",
                                            tone = BadgeTone.DEMO,
                                            testTag = "followup_metric_unreachable",
                                            onClick = { onOpenList(FollowUpFilterQuery(status = DatabaseConstants.FollowUpStatus.UNREACHABLE)) },
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Button(
                                onClick = { onOpenList(FollowUpFilterQuery()) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("followup_dashboard_open_list_button"),
                            ) {
                                Icon(Icons.Outlined.FormatListBulleted, contentDescription = null)
                                Text("  Lihat Semua Tindak Lanjut & Rujukan")
                            }
                        }

                        if (uiState.canCreateFollowUp) {
                            item {
                                OutlinedButton(
                                    onClick = onOpenParticipantDirectory,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("followup_dashboard_pick_participant_button"),
                                ) {
                                    Icon(Icons.Outlined.PersonSearch, contentDescription = null)
                                    Text("  Pilih Peserta untuk Buat Tindak Lanjut / Rujukan")
                                }
                            }
                        }

                        if (uiState.canEditFollowUp) {
                            item {
                                OutlinedButton(
                                    onClick = {
                                        editingCategory = null
                                        showCategoryDialog = true
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("followup_dashboard_manage_categories_button"),
                                ) {
                                    Icon(Icons.Outlined.Category, contentDescription = null)
                                    Text("  Kelola Kategori Tindak Lanjut (${uiState.categories.size})")
                                }
                            }
                        }

                        if (dash.urgentItems.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Prioritas SEGERA (${dash.urgentItems.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            items(dash.urgentItems, key = { "urg_${it.followUpId}" }) { item ->
                                FollowUpOverviewItemCard(
                                    item = item,
                                    onClick = { onOpenFollowUpDetail(item.followUpId) },
                                    testTag = "followup_urgent_card_${item.followUpId}",
                                )
                            }
                        }

                        if (dash.overdueItems.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Melewati Rencana Tanggal (${dash.overdueItems.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            items(dash.overdueItems, key = { "ov_${it.followUpId}" }) { item ->
                                FollowUpOverviewItemCard(
                                    item = item,
                                    onClick = { onOpenFollowUpDetail(item.followUpId) },
                                    testTag = "followup_overdue_card_${item.followUpId}",
                                )
                            }
                        }

                        if (dash.openItems.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Menunggu Penjadwalan / Terbuka (${dash.openItems.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            items(dash.openItems, key = { "op_${it.followUpId}" }) { item ->
                                FollowUpOverviewItemCard(
                                    item = item,
                                    onClick = { onOpenFollowUpDetail(item.followUpId) },
                                    testTag = "followup_open_card_${item.followUpId}",
                                )
                            }
                        }

                        if (uiState.canViewReferrals && dash.unfinishedReferrals.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Rujukan Aktif / Belum Selesai (${dash.unfinishedReferrals.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            items(dash.unfinishedReferrals, key = { "ref_${it.referralId}" }) { ref ->
                                ReferralSummaryCard(
                                    record = ref,
                                    onClick = { onOpenReferralDetail(ref.referralId) },
                                    testTag = "followup_dashboard_referral_card_${ref.referralId}",
                                )
                            }
                        }

                        if (dash.urgentItems.isEmpty() &&
                            dash.overdueItems.isEmpty() &&
                            dash.openItems.isEmpty() &&
                            dash.unfinishedReferrals.isEmpty()
                        ) {
                            item {
                                SessionEmptyStateCard(
                                    title = "Belum Ada Tindak Lanjut Aktif",
                                    description = "Tindak lanjut baru dapat dibuat dari detail peserta, kunjungan, hasil pemeriksaan, atau meja layanan.",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCategoryDialog) {
        FollowUpCategoryDialog(
            categories = uiState.categories,
            editing = editingCategory,
            onSelectEdit = { editingCategory = it },
            onClearEdit = { editingCategory = null },
            onSave = { catId, payload ->
                viewModel.saveCategory(catId, payload) {
                    editingCategory = null
                }
            },
            onDismiss = { showCategoryDialog = false },
        )
    }
}

@Composable
private fun DashboardCounterChip(
    label: String,
    tone: BadgeTone,
    testTag: String,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(testTag),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            PosMawarBadge(text = label, tone = tone)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FollowUpCategoryDialog(
    categories: List<FollowUpCategorySummary>,
    editing: FollowUpCategorySummary?,
    onSelectEdit: (FollowUpCategorySummary) -> Unit,
    onClearEdit: () -> Unit,
    onSave: (String?, FollowUpCategoryUpsertPayload) -> Unit,
    onDismiss: () -> Unit,
) {
    var code by remember(editing?.categoryId) { mutableStateOf(editing?.categoryCode.orEmpty()) }
    var name by remember(editing?.categoryId) { mutableStateOf(editing?.categoryName.orEmpty()) }
    var description by remember(editing?.categoryId) { mutableStateOf(editing?.description.orEmpty()) }
    var defaultActivity by remember(editing?.categoryId) {
        mutableStateOf(editing?.defaultActivityType ?: DatabaseConstants.FollowUpActivityType.OTHER)
    }
    var isActive by remember(editing?.categoryId) { mutableStateOf(editing?.isActive ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) "Kelola Kategori Tindak Lanjut" else "Ubah Kategori: ${editing.categoryName}") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (categories.isNotEmpty() && editing == null) {
                    Text("Kategori Tersedia (ketuk untuk ubah):", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = cat.isActive,
                                onClick = { onSelectEdit(cat) },
                                label = { Text("${cat.categoryName}${if (!cat.isActive) " (Nonaktif)" else ""}") },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("Kode Kategori") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("followup_category_code_input"),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama Kategori") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("followup_category_name_input"),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Deskripsi Kategori") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("followup_category_desc_input"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Kategori Aktif")
                    Switch(
                        checked = isActive,
                        onCheckedChange = { isActive = it },
                        modifier = Modifier.testTag("followup_category_active_switch"),
                    )
                }
                if (editing != null) {
                    TextButton(onClick = onClearEdit) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Text(" Buat Kategori Baru")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        editing?.categoryId,
                        FollowUpCategoryUpsertPayload(
                            categoryCode = code,
                            categoryName = name,
                            description = description,
                            defaultActivityType = defaultActivity,
                            sortOrder = editing?.sortOrder ?: 100,
                            isActive = isActive,
                        ),
                    )
                },
                modifier = Modifier.testTag("followup_category_save_button"),
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup")
            }
        },
    )
}
