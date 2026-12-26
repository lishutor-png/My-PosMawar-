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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.material3.Surface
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
import com.example.core.service.ServiceCatalogItemSummary
import com.example.core.service.ServiceFormContext
import com.example.core.service.ServiceRecordSummary
import com.example.core.visit.VisitDetailBundle
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.ExamPairRow
import com.example.ui.components.ExamTextField
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.ReadOnlyExaminationReferenceCard
import com.example.ui.components.ReadOnlyMeasurementReferenceCard
import com.example.ui.components.ServiceRecordOverviewCard
import com.example.ui.viewmodel.ServiceUiState
import com.example.ui.viewmodel.ServiceViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceFormScreen(
    viewModel: ServiceViewModel,
    visitId: String,
    editServiceId: String? = null,
    onSaved: (ServiceRecordSummary) -> Unit,
    onStageCompleted: (ServiceRecordSummary, VisitDetailBundle) -> Unit,
    onOpenServiceDetail: (String) -> Unit,
    onOpenParticipantHistory: (String) -> Unit,
    onOpenCatalog: () -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(visitId, editServiceId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadForm(visitId, editServiceId)
    }

    val ctx = uiState.formContext
    val isEditing = uiState.editingServiceId != null

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = if (isEditing) "Koreksi Pelayanan" else "Meja Pelayanan Posyandu",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("service_form_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                actions = {
                    if (uiState.canManageCatalog) {
                        IconButton(
                            onClick = onOpenCatalog,
                            modifier = Modifier.testTag("service_form_catalog_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Category,
                                contentDescription = "Kelola Katalog Pelayanan",
                            )
                        }
                    }
                    IconButton(
                        onClick = { viewModel.loadForm(visitId, editServiceId) },
                        modifier = Modifier.testTag("service_form_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Segarkan konteks layanan",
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
                    .testTag("service_form_list"),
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
                            description = "Silakan masuk akun kader sebelum mencatat pelayanan Posyandu.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (ctx == null && !uiState.isLoadingForm) {
                    item {
                        SessionEmptyStateCard(
                            title = "Formulir Meja Pelayanan Tidak Tersedia",
                            description = "Data kunjungan tidak dapat dimuat dari Host.",
                        )
                    }
                } else if (ctx != null) {
                    val hasBasePermission = if (isEditing) ctx.canEdit else ctx.canCreate
                    val canMutateStage = isEditing ||
                        (ctx.examinationCompleted &&
                            DatabaseConstants.SessionStatus.isOpenLike(ctx.sessionStatus) &&
                            ctx.currentStage == DatabaseConstants.VisitStage.SERVICE &&
                            ctx.isLeaseOwnedByActor)

                    item {
                        ServiceParticipantContextCard(
                            context = ctx,
                            canViewHistory = uiState.canViewServiceHistory,
                            onOpenHistory = { onOpenParticipantHistory(ctx.participantId) },
                        )
                    }

                    item {
                        ReadOnlyMeasurementReferenceCard(measurement = ctx.measurementReference)
                    }

                    item {
                        ReadOnlyExaminationReferenceCard(examination = ctx.examinationReference)
                    }

                    if (ctx.existingServices.isNotEmpty()) {
                        item {
                            Text(
                                text = "Pelayanan Tercatat pada Kunjungan Ini (${ctx.existingServices.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        items(ctx.existingServices, key = { it.serviceId }) { rec ->
                            ServiceRecordOverviewCard(
                                record = rec,
                                onClick = { onOpenServiceDetail(rec.serviceId) },
                                testTag = "service_form_existing_card_${rec.serviceId}",
                            )
                        }
                        if (!isEditing &&
                            ctx.canComplete &&
                            ctx.currentStage == DatabaseConstants.VisitStage.SERVICE &&
                            ctx.isLeaseOwnedByActor
                        ) {
                            item {
                                Button(
                                    onClick = {
                                        viewModel.completeServiceStageForVisit(
                                            serviceIdOrVisitId = ctx.visitId,
                                        ) { outcome ->
                                            onStageCompleted(outcome.record, outcome.visitDetail)
                                        }
                                    },
                                    enabled = !uiState.isSubmitting,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.secondary,
                                        contentColor = MaterialTheme.colorScheme.onSecondary,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("service_form_complete_existing_button"),
                                ) {
                                    Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Selesaikan Meja Pelayanan & Kunjungan")
                                }
                            }
                        }
                    }

                    if (!hasBasePermission) {
                        item {
                            SessionAccessRequiredCard(
                                title = "Hak Akses Ditolak",
                                description = if (isEditing) {
                                    "Akun Anda tidak memiliki izin services.edit."
                                } else {
                                    "Akun Anda tidak memiliki izin services.create."
                                },
                                actionLabel = null,
                                onActionClick = null,
                            )
                        }
                    } else if (!canMutateStage) {
                        item {
                            val blockingText = when {
                                !ctx.examinationCompleted ->
                                    "Tahap Pemeriksaan Kesehatan harus diselesaikan terlebih dahulu sebelum mencatat pelayanan di Meja Pelayanan."
                                !DatabaseConstants.SessionStatus.isOpenLike(ctx.sessionStatus) ->
                                    "Sesi berstatus ${DatabaseConstants.SessionStatus.displayLabel(ctx.sessionStatus)}. Pelayanan baru hanya dibuka pada sesi OPEN."
                                ctx.currentStage != DatabaseConstants.VisitStage.SERVICE ->
                                    "Kunjungan saat ini berada di tahap ${DatabaseConstants.VisitStage.displayLabel(ctx.currentStage)}."
                                ctx.activeLease == null ->
                                    "Kunjungan belum diklaim pada Meja Pelayanan. Silakan klaim antrean terlebih dahulu."
                                else ->
                                    "Kunjungan sedang diklaim oleh ${ctx.activeLease.userName}. Hanya pemegang klaim aktif yang dapat mencatat pelayanan."
                            }
                            SessionEmptyStateCard(
                                title = "Menunggu Syarat Meja Pelayanan",
                                description = blockingText,
                            )
                        }
                    } else {
                        item {
                            ServiceFormInputCard(
                                ctx = ctx,
                                uiState = uiState,
                                isEditing = isEditing,
                                viewModel = viewModel,
                            )
                        }
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = { viewModel.saveService(onSaved) },
                                    enabled = !uiState.isSubmitting,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("service_save_button"),
                                ) {
                                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isEditing) "Simpan Koreksi Pelayanan" else "Simpan Catatan Pelayanan")
                                }

                                if (!isEditing && ctx.canComplete) {
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.saveService { saved ->
                                                viewModel.completeServiceStageForVisit(saved.serviceId) { outcome ->
                                                    onStageCompleted(outcome.record, outcome.visitDetail)
                                                }
                                            }
                                        },
                                        enabled = !uiState.isSubmitting,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("service_save_and_complete_button"),
                                    ) {
                                        Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Simpan & Selesaikan Kunjungan")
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
private fun ServiceParticipantContextCard(
    context: ServiceFormContext,
    canViewHistory: Boolean,
    onOpenHistory: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("service_participant_context_card"),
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
                PosMawarBadge(
                    text = "${context.participantCode} • ${context.categoryLabel}",
                    tone = BadgeTone.PRIMARY,
                )
                PosMawarBadge(
                    text = DatabaseConstants.VisitStage.displayLabel(context.currentStage),
                    tone = if (context.isLeaseOwnedByActor) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                )
            }
            Text(
                text = context.participantName,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Sesi ${context.sessionCode} • ${context.sessionTitle}" +
                    (context.ageDisplayText?.let { " • Usia: $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ExamPairRow(
                "Klaim Meja Pelayanan",
                context.activeLease?.let { "${it.userName} (${it.stationLabel})" } ?: "Belum diklaim",
            )
            if (canViewHistory) {
                OutlinedButton(
                    onClick = onOpenHistory,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("service_form_open_history_button"),
                ) {
                    Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Lihat Riwayat Pelayanan Peserta")
                }
            }
        }
    }
}

@Composable
private fun ServiceFormInputCard(
    ctx: ServiceFormContext,
    uiState: ServiceUiState,
    isEditing: Boolean,
    viewModel: ServiceViewModel,
) {
    val activeCatalogForParticipant = ctx.catalogItems.filter { it.isActive }
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("service_form_input_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Pencatatan Pelayanan ${ctx.categoryGroup.displayLabel}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = PosMawarThemeTokens.semantic.primaryText,
            )

            if (activeCatalogForParticipant.isNotEmpty()) {
                Text(
                    text = "Pilih dari Katalog Pelayanan (mengisi kolom tanpa menyimpan otomatis):",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    activeCatalogForParticipant.forEach { item: ServiceCatalogItemSummary ->
                        val selected = uiState.selectedCatalogItemId == item.catalogItemId
                        val label = if (item.requiresAuthorizedClinicalRole) {
                            "${item.serviceName} [Berwenang]"
                        } else {
                            item.serviceName
                        }
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.selectCatalogItem(item) },
                            label = { Text(label) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("service_catalog_pick_${item.serviceCode.lowercase()}"),
                        )
                    }
                }
            }

            Text(
                text = "Jenis Pencatatan Pelayanan",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DatabaseConstants.ServiceRecordingKind.ALL_KINDS.forEach { kind ->
                    FilterChip(
                        selected = uiState.recordingKind == kind,
                        onClick = { viewModel.updateRecordingKind(kind) },
                        label = { Text(DatabaseConstants.ServiceRecordingKind.displayLabel(kind)) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("service_kind_chip_${kind.lowercase()}"),
                    )
                }
            }

            ExamTextField(
                value = uiState.serviceNameInput,
                onValueChange = viewModel::updateServiceName,
                label = "Nama Pelayanan *",
                placeholder = "Mis. Edukasi Gizi Seimbang Balita",
                enabled = !uiState.isSubmitting,
                errorText = uiState.fieldErrors["serviceName"],
                testTag = "service_name_input",
            )

            ExamTextField(
                value = uiState.serviceDescriptionInput,
                onValueChange = viewModel::updateServiceDescription,
                label = "Deskripsi Singkat Layanan",
                placeholder = "Opsional — uraikan layanan yang diberikan",
                enabled = !uiState.isSubmitting,
                minLines = 2,
                testTag = "service_description_input",
            )

            if (uiState.recordingKind == DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING) {
                ExamTextField(
                    value = uiState.educationTopicInput,
                    onValueChange = viewModel::updateEducationTopic,
                    label = "Topik Edukasi / Konseling",
                    placeholder = "Mis. MP-ASI usia 6–8 bulan / Tanda bahaya kehamilan",
                    enabled = !uiState.isSubmitting,
                    testTag = "service_education_topic_input",
                )
            }

            if (uiState.recordingKind == DatabaseConstants.ServiceRecordingKind.NOT_PROVIDED) {
                ExamTextField(
                    value = uiState.notProvidedReasonInput,
                    onValueChange = viewModel::updateNotProvidedReason,
                    label = "Alasan Pelayanan Tidak Diberikan *",
                    placeholder = "Wajib diisi minimal 3 karakter",
                    enabled = !uiState.isSubmitting,
                    minLines = 2,
                    errorText = uiState.fieldErrors["notProvidedReason"],
                    testTag = "service_not_provided_reason_input",
                )
            }

            if (uiState.recordingKind == DatabaseConstants.ServiceRecordingKind.DEFERRED) {
                ExamTextField(
                    value = uiState.deferralReasonInput,
                    onValueChange = viewModel::updateDeferralReason,
                    label = "Alasan Penundaan Layanan",
                    placeholder = "Mis. Peserta perlu dirujuk dulu / menunggu jadwal berikutnya",
                    enabled = !uiState.isSubmitting,
                    minLines = 2,
                    testTag = "service_deferral_reason_input",
                )
            }

            if (uiState.recordingKind == DatabaseConstants.ServiceRecordingKind.PRODUCT_AID ||
                uiState.productNameInput.isNotBlank()
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Bantuan / Produk yang Diberikan",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    PosMawarBadge(
                        text = if (ctx.canRecordProduct) "DIIZINKAN" else "TERKUNCI",
                        tone = if (ctx.canRecordProduct) BadgeTone.PRIMARY else BadgeTone.NEUTRAL,
                    )
                }
                if (!ctx.canRecordProduct) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Memerlukan izin services.record_product untuk mencatat bantuan/produk.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                } else if (!ctx.hasClinicalProductAuthority) {
                    Text(
                        text = "Catatan: Vitamin atau suplemen program hanya boleh dicatat oleh petugas/nakes berwenang.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                ExamTextField(
                    value = uiState.productNameInput,
                    onValueChange = viewModel::updateProductName,
                    label = "Nama Produk / Bantuan",
                    placeholder = "Mis. PMT Biskuit Balita / Paket Edukasi",
                    enabled = ctx.canRecordProduct && !uiState.isSubmitting,
                    errorText = uiState.fieldErrors["productName"],
                    testTag = "service_product_name_input",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        ExamTextField(
                            value = uiState.productQuantityInput,
                            onValueChange = viewModel::updateProductQuantity,
                            label = "Jumlah",
                            placeholder = "Mis. 2",
                            enabled = ctx.canRecordProduct && !uiState.isSubmitting,
                            errorText = uiState.fieldErrors["productQuantity"],
                            testTag = "service_product_quantity_input",
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        ExamTextField(
                            value = uiState.productUnitInput,
                            onValueChange = viewModel::updateProductUnit,
                            label = "Satuan",
                            placeholder = "porsi / paket / kapsul",
                            enabled = ctx.canRecordProduct && !uiState.isSubmitting,
                            errorText = uiState.fieldErrors["productUnit"],
                            testTag = "service_product_unit_input",
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Rekomendasi Tindak Lanjut",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                PosMawarBadge(
                    text = if (ctx.canRecordFollowUp) "TERSEDIA" else "TERKUNCI",
                    tone = if (ctx.canRecordFollowUp) BadgeTone.PRIMARY else BadgeTone.NEUTRAL,
                )
            }
            if (ctx.canRecordFollowUp) {
                ExamTextField(
                    value = uiState.followUpTypeInput,
                    onValueChange = viewModel::updateFollowUpType,
                    label = "Jenis Tindak Lanjut",
                    placeholder = "Mis. Pemantauan Ulang Sesi Berikutnya / Puskesmas",
                    enabled = !uiState.isSubmitting,
                    errorText = uiState.fieldErrors["followUpType"],
                    testTag = "service_followup_type_input",
                )
                ExamTextField(
                    value = uiState.followUpReasonInput,
                    onValueChange = viewModel::updateFollowUpReason,
                    label = "Alasan Tindak Lanjut",
                    placeholder = "Uraikan alasan singkat tindak lanjut",
                    enabled = !uiState.isSubmitting,
                    minLines = 2,
                    errorText = uiState.fieldErrors["followUpReason"],
                    testTag = "service_followup_reason_input",
                )
                ExamTextField(
                    value = uiState.followUpPlannedDateInput,
                    onValueChange = viewModel::updateFollowUpPlannedDate,
                    label = "Rencana Tanggal (YYYY-MM-DD)",
                    placeholder = "Opsional, mis. 2026-12-20",
                    enabled = !uiState.isSubmitting,
                    errorText = uiState.fieldErrors["followUpPlannedDate"],
                    testTag = "service_followup_planned_date_input",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        DatabaseConstants.ServiceFollowUpStatus.RECOMMENDED,
                        DatabaseConstants.ServiceFollowUpStatus.SCHEDULED,
                        DatabaseConstants.ServiceFollowUpStatus.REFERRED_TO_FASKES,
                        DatabaseConstants.ServiceFollowUpStatus.COMPLETED,
                        DatabaseConstants.ServiceFollowUpStatus.NONE,
                    ).forEach { st ->
                        FilterChip(
                            selected = uiState.followUpStatusInput == st,
                            onClick = { viewModel.updateFollowUpStatus(st) },
                            label = { Text(DatabaseConstants.ServiceFollowUpStatus.displayLabel(st)) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("service_followup_status_chip_${st.lowercase()}"),
                        )
                    }
                }
                ExamTextField(
                    value = uiState.followUpNotesInput,
                    onValueChange = viewModel::updateFollowUpNotes,
                    label = "Catatan Tindak Lanjut",
                    placeholder = "Opsional",
                    enabled = !uiState.isSubmitting,
                    testTag = "service_followup_notes_input",
                )
            } else {
                Text(
                    text = "Akun tidak memiliki izin services.record_follow_up untuk mencatat rekomendasi tindak lanjut.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ExamTextField(
                value = uiState.notesInput,
                onValueChange = viewModel::updateNotes,
                label = "Catatan Pelayanan",
                placeholder = "Catatan umum pemberian layanan",
                enabled = !uiState.isSubmitting,
                minLines = 2,
                testTag = "service_notes_input",
            )

            if (isEditing) {
                ExamTextField(
                    value = uiState.correctionReasonInput,
                    onValueChange = viewModel::updateCorrectionReason,
                    label = "Alasan Koreksi Data *",
                    placeholder = "Wajib diisi minimal 3 karakter",
                    enabled = !uiState.isSubmitting,
                    errorText = uiState.fieldErrors["correctionReason"],
                    testTag = "service_correction_reason_input",
                )
            }
        }
    }
}
