package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Save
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
import androidx.compose.material3.OutlinedTextField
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
import com.example.core.followup.FollowUpRecordSummary
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.ExamPairRow
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.FollowUpViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FollowUpFormScreen(
    viewModel: FollowUpViewModel,
    participantId: String?,
    visitId: String?,
    editFollowUpId: String?,
    sourceType: String?,
    sourceRecordId: String?,
    onSaved: (FollowUpRecordSummary) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(participantId, visitId, editFollowUpId, sourceType, sourceRecordId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadFollowUpForm(
            participantId = participantId,
            visitId = visitId,
            editFollowUpId = editFollowUpId,
            initialSourceType = sourceType,
            initialSourceRecordId = sourceRecordId,
        )
    }

    val isEdit = !uiState.editingFollowUpId.isNullOrBlank()
    val hasPermission = if (isEdit) uiState.canEditFollowUp else uiState.canCreateFollowUp
    val ctx = uiState.formContext

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = if (isEdit) "Ubah Tindak Lanjut" else "Buat Tindak Lanjut",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("followup_form_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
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
                    .imePadding()
                    .testTag("followup_form_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isLoadingForm || uiState.isSubmitting) {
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
                            description = "Silakan masuk akun kader untuk mencatat atau mengubah tindak lanjut peserta.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!hasPermission) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = if (isEdit) {
                                "Akun Anda tidak memiliki izin followups.edit."
                            } else {
                                "Akun Anda tidak memiliki izin followups.create."
                            },
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (ctx != null) {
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
                                    text = "${ctx.participantName} (${ctx.participantCode})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                PosMawarBadge(ctx.participantCategoryLabel, BadgeTone.PRIMARY)
                                if (ctx.sessionTitle != null) {
                                    ExamPairRow("Sesi Terkait", "${ctx.sessionTitle} (${ctx.sessionDate ?: "-"})")
                                }
                                if (ctx.visitId != null) {
                                    ExamPairRow("Kunjungan Asal", ctx.visitId)
                                }
                            }
                        }
                    }

                    if (!isEdit && ctx.sourcePreviews.isNotEmpty()) {
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Tautkan ke Catatan Sumber (Read-Only)",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        FilterChip(
                                            selected = uiState.sourceRecordIdInput == null,
                                            onClick = { viewModel.selectSourcePreview(null) },
                                            label = { Text("Input Manual / Tanpa Tautan Record") },
                                        )
                                        ctx.sourcePreviews.forEach { preview ->
                                            FilterChip(
                                                selected = uiState.sourceRecordIdInput == preview.sourceRecordId,
                                                onClick = { viewModel.selectSourcePreview(preview) },
                                                label = { Text("${preview.sourceTypeLabel}: ${preview.summaryText.take(36)}") },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!isEdit) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Sumber Tindak Lanjut", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    DatabaseConstants.FollowUpSourceType.ALL_TYPES.forEach { st ->
                                        FilterChip(
                                            selected = uiState.sourceTypeInput == st,
                                            onClick = { viewModel.updateFollowUpFormFields(sourceType = st) },
                                            label = { Text(DatabaseConstants.FollowUpSourceType.displayLabel(st)) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Kategori Tindak Lanjut", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ctx.categories.forEach { cat ->
                                    FilterChip(
                                        selected = uiState.categoryCodeInput == cat.categoryCode,
                                        onClick = { viewModel.updateFollowUpFormFields(categoryCode = cat.categoryCode) },
                                        label = { Text(cat.categoryName) },
                                        modifier = Modifier.testTag("followup_form_cat_${cat.categoryCode}"),
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Jenis Aktivitas", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                DatabaseConstants.FollowUpActivityType.ALL_TYPES.forEach { act ->
                                    FilterChip(
                                        selected = uiState.activityTypeInput == act,
                                        onClick = { viewModel.updateFollowUpFormFields(activityType = act) },
                                        label = { Text(DatabaseConstants.FollowUpActivityType.displayLabel(act)) },
                                        modifier = Modifier.testTag("followup_form_act_$act"),
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Prioritas (Ditentukan Manual oleh Petugas)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                DatabaseConstants.FollowUpPriority.ALL_PRIORITIES.forEach { pr ->
                                    FilterChip(
                                        selected = uiState.priorityInput == pr,
                                        onClick = { viewModel.updateFollowUpFormFields(priority = pr) },
                                        label = { Text(DatabaseConstants.FollowUpPriority.displayLabel(pr)) },
                                        modifier = Modifier.testTag("followup_form_priority_$pr"),
                                    )
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.reasonInput,
                            onValueChange = { viewModel.updateFollowUpFormFields(reason = it) },
                            label = { Text("Alasan Tindak Lanjut *") },
                            isError = uiState.fieldErrors.containsKey("reason"),
                            supportingText = uiState.fieldErrors["reason"]?.let { err -> { Text(err) } },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("followup_form_reason_input"),
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.descriptionInput,
                            onValueChange = { viewModel.updateFollowUpFormFields(description = it) },
                            label = { Text("Rincian / Keterangan Tambahan") },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("followup_form_description_input"),
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.plannedDateInput,
                            onValueChange = { viewModel.updateFollowUpFormFields(plannedDate = it) },
                            label = { Text("Rencana Tanggal (YYYY-MM-DD, opsional)") },
                            placeholder = { Text("Contoh: 2026-12-20") },
                            isError = uiState.fieldErrors.containsKey("plannedDate"),
                            supportingText = uiState.fieldErrors["plannedDate"]?.let { err -> { Text(err) } },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("followup_form_planned_date_input"),
                        )
                    }

                    if (!isEdit && uiState.canAssignFollowUp && ctx.assignableOfficers.isNotEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Penanggung Jawab (Opsional)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    FilterChip(
                                        selected = uiState.assignedToUserIdInput == null,
                                        onClick = { viewModel.updateFollowUpFormFields(assignedToUserId = null) },
                                        label = { Text("Belum Ditugaskan") },
                                    )
                                    ctx.assignableOfficers.forEach { officer ->
                                        FilterChip(
                                            selected = uiState.assignedToUserIdInput == officer.userId,
                                            onClick = { viewModel.updateFollowUpFormFields(assignedToUserId = officer.userId) },
                                            label = { Text("${officer.fullName} (${officer.roleDisplayName})") },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.notesInput,
                            onValueChange = { viewModel.updateFollowUpFormFields(notes = it) },
                            label = { Text("Catatan Tindak Lanjut") },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("followup_form_notes_input"),
                        )
                    }

                    if (isEdit) {
                        item {
                            OutlinedTextField(
                                value = uiState.editNoteInput,
                                onValueChange = { viewModel.updateFollowUpFormFields(editNote = it) },
                                label = { Text("Catatan Perubahan (untuk Riwayat)") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("followup_form_edit_note_input"),
                            )
                        }
                    }

                    item {
                        Button(
                            onClick = { viewModel.submitFollowUpForm(onSaved) },
                            enabled = !uiState.isSubmitting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("followup_form_submit_button"),
                        ) {
                            Icon(Icons.Outlined.Save, contentDescription = null)
                            Text(if (isEdit) "  Simpan Perubahan" else "  Simpan Tindak Lanjut")
                        }
                    }
                }
            }
        }
    }
}
