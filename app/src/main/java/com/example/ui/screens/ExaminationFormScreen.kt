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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AssignmentInd
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.example.core.examination.ExaminationFormContext
import com.example.core.examination.ExaminationFormGroup
import com.example.core.examination.ExaminationRecordSummary
import com.example.core.examination.ExaminationValidationEngine
import com.example.core.visit.VisitDetailBundle
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.CategorySpecificObservationFields
import com.example.ui.components.ClinicianAuthoritySectionCard
import com.example.ui.components.DangerSignSection
import com.example.ui.components.ExamPairRow
import com.example.ui.components.ExamTextField
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.ReadOnlyMeasurementReferenceCard
import com.example.ui.components.ReferralDialog
import com.example.ui.viewmodel.ExaminationViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExaminationFormScreen(
    viewModel: ExaminationViewModel,
    visitId: String,
    editExaminationId: String? = null,
    onSaved: (ExaminationRecordSummary) -> Unit,
    onStageCompleted: (ExaminationRecordSummary, VisitDetailBundle) -> Unit,
    onOpenParticipantHistory: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(visitId, editExaminationId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadForm(visitId, editExaminationId)
    }

    val ctx = uiState.formContext
    val isEditing = uiState.editingExaminationId != null

    if (uiState.showReferralDialog && ctx != null) {
        ReferralDialog(
            participantName = ctx.participantName,
            destination = uiState.referralDestinationInput,
            reason = uiState.referralReasonInput,
            destinationError = uiState.fieldErrors[ExaminationValidationEngine.FIELD_REFERRAL_DESTINATION],
            reasonError = uiState.fieldErrors[ExaminationValidationEngine.FIELD_REFERRAL_REASON],
            onDestinationChange = viewModel::updateReferralDestinationInput,
            onReasonChange = viewModel::updateReferralReasonInput,
            onConfirm = { viewModel.submitReferral(onStageCompleted) },
            onDismiss = viewModel::dismissReferralDialog,
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = if (isEditing) "Koreksi Pemeriksaan" else "Pemeriksaan Kesehatan",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("examination_form_back_button"),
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
                    .testTag("examination_form_list"),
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
                            title = "Masuk Akun Kader Diperlukan",
                            description = "Silakan masuk akun kader atau tenaga kesehatan sebelum mencatat pemeriksaan.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (ctx == null && !uiState.isLoadingForm) {
                    item {
                        SessionEmptyStateCard(
                            title = "Formulir Pemeriksaan Tidak Tersedia",
                            description = "Data kunjungan tidak dapat dimuat dari Host.",
                        )
                    }
                } else if (ctx != null) {
                    val hasBasePermission = if (isEditing) ctx.canEdit else ctx.canCreate
                    val canMutateStage = isEditing ||
                        (DatabaseConstants.SessionStatus.isOpenLike(ctx.sessionStatus) &&
                            ctx.currentStage == DatabaseConstants.VisitStage.EXAMINATION &&
                            ctx.isLeaseOwnedByActor)

                    item {
                        ExaminationParticipantSummaryCard(
                            context = ctx,
                            onOpenHistory = { onOpenParticipantHistory(ctx.participantId) },
                            canViewHistory = uiState.canViewHistory,
                        )
                    }

                    item {
                        ReadOnlyMeasurementReferenceCard(measurement = ctx.measurementReference)
                    }

                    if (!hasBasePermission) {
                        item {
                            SessionAccessRequiredCard(
                                title = "Hak Akses Ditolak",
                                description = if (isEditing) {
                                    "Akun Anda tidak memiliki izin examinations.edit."
                                } else {
                                    "Akun Anda tidak memiliki izin examinations.create."
                                },
                                actionLabel = null,
                                onActionClick = null,
                            )
                        }
                    } else if (!canMutateStage) {
                        item {
                            val blockingText = when {
                                !DatabaseConstants.SessionStatus.isOpenLike(ctx.sessionStatus) ->
                                    "Sesi berstatus ${DatabaseConstants.SessionStatus.displayLabel(ctx.sessionStatus)}. Pemeriksaan baru hanya dibuka pada sesi OPEN."
                                ctx.currentStage != DatabaseConstants.VisitStage.EXAMINATION ->
                                    "Kunjungan saat ini berada di tahap ${DatabaseConstants.VisitStage.displayLabel(ctx.currentStage)}."
                                ctx.activeLease == null ->
                                    "Kunjungan belum diklaim pada meja Pemeriksaan. Silakan klaim antrean terlebih dahulu."
                                else ->
                                    "Kunjungan sedang diklaim oleh ${ctx.activeLease.userName}. Hanya pemegang klaim aktif yang dapat mengisi."
                            }
                            SessionEmptyStateCard(
                                title = "Menunggu Syarat Tahap Pemeriksaan",
                                description = blockingText,
                            )
                        }
                    } else {
                        // 1. Bagian Kader Posyandu: keluhan, kondisi umum, pengamatan, catatan non-klinis
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("examination_kader_section"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Keluhan & Pengamatan Kader",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        PosMawarBadge(
                                            text = if (ctx.canRecordObservation) "KADER AKTIF" else "BACA SAJA",
                                            tone = if (ctx.canRecordObservation) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                                        )
                                    }

                                    Text(
                                        text = "Status Keluhan Peserta",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        DatabaseConstants.ComplaintStatus.ALL_STATUSES.forEach { st ->
                                            FilterChip(
                                                selected = uiState.complaintStatus == st,
                                                onClick = { if (ctx.canRecordObservation) viewModel.selectComplaintStatus(st) },
                                                enabled = ctx.canRecordObservation,
                                                label = { Text(DatabaseConstants.ComplaintStatus.displayLabel(st)) },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("exam_complaint_status_${st.lowercase()}"),
                                            )
                                        }
                                    }

                                    ExamTextField(
                                        value = uiState.complaintText,
                                        onValueChange = viewModel::updateComplaintText,
                                        label = "Detail Keluhan Peserta / Keluarga",
                                        placeholder = "Wajib diisi jika status 'Ada Keluhan'",
                                        enabled = ctx.canRecordObservation,
                                        errorText = uiState.fieldErrors[ExaminationValidationEngine.FIELD_COMPLAINT_TEXT],
                                        minLines = 2,
                                        testTag = "exam_complaint_text_input",
                                    )
                                    ExamTextField(
                                        value = uiState.generalCondition,
                                        onValueChange = viewModel::updateGeneralCondition,
                                        label = "Kondisi Umum yang Terlihat",
                                        placeholder = "Mis. Tampak bugar / Lemas / Rewel",
                                        enabled = ctx.canRecordObservation,
                                        testTag = "exam_general_condition_input",
                                    )
                                    ExamTextField(
                                        value = uiState.visibleObservationNote,
                                        onValueChange = viewModel::updateVisibleObservationNote,
                                        label = "Catatan Pengamatan Kader",
                                        placeholder = "Pengamatan objektif selama kunjungan Posyandu",
                                        enabled = ctx.canRecordObservation,
                                        minLines = 2,
                                        testTag = "exam_visible_observation_input",
                                    )

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

                                    CategorySpecificObservationFields(
                                        formGroup = ctx.formGroup,
                                        uiState = uiState,
                                        enabled = ctx.canRecordObservation,
                                        onBayiAppetiteChange = viewModel::updateBayiAppetiteStatus,
                                        onBayiActivityChange = viewModel::updateBayiActivityStatus,
                                        onBayiDevelopmentChange = viewModel::updateBayiDevelopmentObservation,
                                        onBayiAdditionalChange = viewModel::updateBayiAdditionalObservation,
                                        onHamilComplaintChange = viewModel::updateHamilComplaintSummary,
                                        onHamilFetalChange = viewModel::updateHamilFetalMovementNote,
                                        onHamilMaternalChange = viewModel::updateHamilMaternalNote,
                                        onHamilNutritionChange = viewModel::updateHamilNutritionNote,
                                        onNifasRecoveryChange = viewModel::updateNifasRecoveryStatus,
                                        onNifasBreastfeedingChange = viewModel::updateNifasBreastfeedingStatus,
                                        onNifasComplaintChange = viewModel::updateNifasComplaint,
                                        onNifasLactationChange = viewModel::updateNifasLactationObservation,
                                        onLansiaDailyActivityChange = viewModel::updateLansiaDailyActivityStatus,
                                        onLansiaMobilityChange = viewModel::updateLansiaMobilityObservation,
                                        onLansiaChronicComplaintChange = viewModel::updateLansiaChronicComplaintNote,
                                        onLansiaSupportChange = viewModel::updateLansiaSupportNote,
                                    )

                                    ExamTextField(
                                        value = uiState.kaderAdminNote,
                                        onValueChange = viewModel::updateKaderAdminNote,
                                        label = "Catatan Administratif Kader (Opsional)",
                                        placeholder = "Catatan non-klinis untuk koordinasi sesi",
                                        enabled = ctx.canRecordObservation,
                                        testTag = "exam_kader_admin_note_input",
                                    )
                                    ExamTextField(
                                        value = uiState.summaryNote,
                                        onValueChange = viewModel::updateSummaryNote,
                                        label = "Ringkasan Catatan Pemeriksaan (Opsional)",
                                        placeholder = "Ringkasan singkat kunjungan pemeriksaan",
                                        enabled = ctx.canRecordObservation || ctx.canRecordClinicalFinding,
                                        testTag = "exam_summary_note_input",
                                    )
                                }
                            }
                        }

                        // 2. Tanda perlu perhatian & tanda bahaya resmi terverifikasi
                        item {
                            DangerSignSection(
                                catalog = ctx.verifiedDangerSignCatalog,
                                registryNotice = ctx.dangerSignRegistryNotice,
                                selectedDangerSigns = uiState.selectedDangerSigns,
                                needsAttentionFlag = uiState.needsAttentionFlag,
                                enabled = ctx.canRecordObservation || ctx.canRecordClinicalFinding,
                                errorText = uiState.fieldErrors[ExaminationValidationEngine.FIELD_DANGER_SIGNS],
                                onToggleDangerSign = viewModel::toggleDangerSign,
                                onToggleNeedsAttention = viewModel::setNeedsAttentionFlag,
                            )
                        }

                        // 3. Bagian Tenaga Kesehatan Berizin (terkunci untuk Kader biasa)
                        item {
                            ClinicianAuthoritySectionCard(
                                clinicalFinding = uiState.clinicalFinding,
                                professionalAssessment = uiState.professionalAssessment,
                                followUpStatus = uiState.followUpStatus,
                                followUpPlan = uiState.followUpPlan,
                                canRecordClinicalFinding = ctx.canRecordClinicalFinding,
                                canRecordProfessionalAssessment = ctx.canRecordProfessionalAssessment,
                                canRecordFollowUp = ctx.canRecordFollowUp,
                                onClinicalFindingChange = viewModel::updateClinicalFinding,
                                onProfessionalAssessmentChange = viewModel::updateProfessionalAssessment,
                                onFollowUpStatusChange = viewModel::updateFollowUpStatus,
                                onFollowUpPlanChange = viewModel::updateFollowUpPlan,
                            )
                        }

                        // 4. Status kerja pemeriksaan (non-diagnostik)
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
                                    Text(
                                        text = "Status Tindak Lanjut Pemeriksaan",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    val selectableStatuses = if (ctx.canRecordFollowUp) {
                                        listOf(
                                            DatabaseConstants.ExaminationWorkflowStatus.EXAMINED,
                                            DatabaseConstants.ExaminationWorkflowStatus.NEEDS_ATTENTION,
                                            DatabaseConstants.ExaminationWorkflowStatus.NEEDS_FOLLOW_UP,
                                        )
                                    } else {
                                        listOf(
                                            DatabaseConstants.ExaminationWorkflowStatus.EXAMINED,
                                            DatabaseConstants.ExaminationWorkflowStatus.NEEDS_ATTENTION,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        selectableStatuses.forEach { wf ->
                                            FilterChip(
                                                selected = uiState.workflowStatus == wf,
                                                onClick = { viewModel.selectWorkflowStatus(wf) },
                                                label = { Text(DatabaseConstants.ExaminationWorkflowStatus.displayLabel(wf)) },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("exam_workflow_chip_${wf.lowercase()}"),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 5. Alasan Koreksi (khusus mode koreksi)
                        if (isEditing) {
                            item {
                                Card(
                                    shape = MaterialTheme.shapes.large,
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "Alasan Koreksi Catatan Pemeriksaan",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        ExamTextField(
                                            value = uiState.correctionReasonInput,
                                            onValueChange = viewModel::updateCorrectionReasonInput,
                                            label = "Alasan Koreksi (Wajib)",
                                            placeholder = "Contoh: Melengkapi keterangan keluhan dari keluarga",
                                            enabled = true,
                                            errorText = uiState.fieldErrors["correction_reason"],
                                            minLines = 2,
                                            testTag = "exam_correction_reason_input",
                                        )
                                    }
                                }
                            }
                        }

                        // 6. Tombol Aksi
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { viewModel.saveExamination(onSaved = onSaved) },
                                    enabled = !uiState.isSubmitting,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("exam_save_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Save,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(if (isEditing) "Simpan Koreksi Pemeriksaan" else "Simpan Catatan Pemeriksaan")
                                }

                                if (!isEditing && ctx.existingRecord != null) {
                                    OutlinedButton(
                                        onClick = { viewModel.completeExaminationStage(onCompleted = onStageCompleted) },
                                        enabled = !uiState.isSubmitting,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("exam_complete_stage_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.CheckCircleOutline,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Selesai Tahap Pemeriksaan (Lanjut ke Pelayanan)")
                                    }

                                    if (ctx.canRecordFollowUp) {
                                        OutlinedButton(
                                            onClick = viewModel::openReferralDialog,
                                            enabled = !uiState.isSubmitting,
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error,
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("exam_open_referral_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.LocalHospital,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Rujuk Peserta ke Fasilitas Kesehatan")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun ExaminationParticipantSummaryCard(
    context: ExaminationFormContext,
    canViewHistory: Boolean,
    onOpenHistory: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("examination_participant_summary_card"),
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AssignmentInd,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    PosMawarBadge(
                        text = "${context.participantCode} • ${context.categoryLabel}",
                        tone = BadgeTone.PRIMARY,
                    )
                }
                PosMawarBadge(
                    text = DatabaseConstants.VisitStage.displayLabel(context.currentStage),
                    tone = BadgeTone.NEUTRAL,
                )
            }
            Text(
                text = context.participantName,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Sesi ${context.sessionCode} • ${context.sessionTitle}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (context.formGroup) {
                ExaminationFormGroup.BAYI_BALITA -> {
                    context.ageDisplayText?.let { ExamPairRow("Usia Saat Kunjungan", it) }
                    context.childReference?.motherName?.let { ExamPairRow("Ibu Kandung", it) }
                }
                ExaminationFormGroup.IBU_HAMIL -> {
                    context.pregnancyReference?.let { preg ->
                        ExamPairRow("Kehamilan", "Ke-${preg.pregnancyOrder} (${preg.estimatedWeeksText ?: "-"})")
                    }
                }
                ExaminationFormGroup.IBU_NIFAS_MENYUSUI -> {
                    context.motherReference?.breastfeedingStatus?.let { ExamPairRow("Status Menyusui", it) }
                }
                ExaminationFormGroup.LANSIA -> {
                    context.elderlyReference?.mobilityStatus?.let { ExamPairRow("Mobilitas Tercatat", it) }
                }
            }

            if (canViewHistory) {
                OutlinedButton(
                    onClick = onOpenHistory,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("examination_form_open_history_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Lihat Riwayat Pemeriksaan Peserta")
                }
            }
        }
    }
}
