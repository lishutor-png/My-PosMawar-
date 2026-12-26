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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.measurement.MeasurementFormContext
import com.example.core.measurement.MeasurementFormGroup
import com.example.core.measurement.MeasurementRecordSummary
import com.example.core.measurement.MeasurementValidationEngine
import com.example.core.visit.VisitDetailBundle
import com.example.data.local.common.DatabaseConstants
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.measurement.HeadCircumferenceMeasurementSection
import com.example.ui.components.measurement.HeightMeasurementSection
import com.example.ui.components.measurement.SingleMeasurementModuleState
import com.example.ui.components.measurement.WeightMeasurementSection
import com.example.ui.viewmodel.MeasurementViewModel
import com.example.ui.theme.PosMawarThemeTokens

enum class MeasurementFormTab(val label: String, val testTag: String) {
    SEMUA("Semua", "measurement_tab_all"),
    TINGGI_BADAN("Tinggi Badan", "measurement_tab_height"),
    BERAT_BADAN("Berat Badan", "measurement_tab_weight"),
    LINGKAR_KEPALA("Lingkar Kepala", "measurement_tab_head_circ"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeasurementFormScreen(
    viewModel: MeasurementViewModel,
    visitId: String,
    editMeasurementId: String? = null,
    onSaved: (MeasurementRecordSummary, VisitDetailBundle?) -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenParticipantHistory: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showReviewDialog by remember { mutableStateOf(false) }
    var selectedModuleTab by remember { mutableStateOf(MeasurementFormTab.SEMUA) }

    LaunchedEffect(visitId, editMeasurementId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadForm(visitId, editMeasurementId)
    }

    if (uiState.showExtremeConfirmDialog && uiState.pendingExtremeWarnings.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = viewModel::dismissExtremeDialog,
            icon = {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                )
            },
            title = { Text("Periksa Kembali Angka Pengukuran") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Angka berikut berada di luar rentang teknis umum alat ukur. Pastikan bukan salah ketik sebelum menyimpan:",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    uiState.pendingExtremeWarnings.forEach { warn ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "• ${warn.message}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.submitMeasurement(confirmExtremeValues = true, onSaved = onSaved) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("measurement_confirm_extreme_button"),
                ) {
                    Text("Angka Benar, Simpan")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissExtremeDialog,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Periksa Lagi")
                }
            },
        )
    }

    val ctx = uiState.formContext
    val isEditing = uiState.editingMeasurementGroupId != null

    if (showReviewDialog && ctx != null) {
        val reviewEntries = buildList {
            if (uiState.weightInput.isNotBlank()) add("Berat Badan" to "${uiState.weightInput.trim()} kg")
            if (uiState.heightOrLengthInput.isNotBlank()) {
                val methodSuffix = when (uiState.heightMethod) {
                    DatabaseConstants.MeasurementHeightMethod.PANJANG_BADAN -> " (PB)"
                    DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN -> " (TB)"
                    else -> ""
                }
                add("Panjang / Tinggi Badan" to "${uiState.heightOrLengthInput.trim()} cm$methodSuffix")
            }
            if (uiState.headCircumferenceInput.isNotBlank()) add("Lingkar Kepala" to "${uiState.headCircumferenceInput.trim()} cm")
            if (uiState.lilaInput.isNotBlank()) add("LiLA" to "${uiState.lilaInput.trim()} cm")
            if (uiState.optionalBpEnabled && (uiState.bpSystolicInput.isNotBlank() || uiState.bpDiastolicInput.isNotBlank())) {
                add("Tekanan Darah" to "${uiState.bpSystolicInput.trim()}/${uiState.bpDiastolicInput.trim()} mmHg")
            }
            if (uiState.optionalGlucoseEnabled && uiState.bloodGlucoseInput.isNotBlank()) {
                add("Gula Darah" to "${uiState.bloodGlucoseInput.trim()} mg/dL")
            }
            if (uiState.notesInput.isNotBlank()) add("Catatan" to uiState.notesInput.trim())
            if (isEditing && uiState.correctionReasonInput.isNotBlank()) {
                add("Alasan Koreksi" to uiState.correctionReasonInput.trim())
            }
        }
        AlertDialog(
            onDismissRequest = { showReviewDialog = false },
            title = { Text("Ringkasan Sebelum Simpan") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${ctx.participantName} (${ctx.categoryLabel})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if (reviewEntries.isEmpty()) {
                        Text(
                            text = "Belum ada nilai pengukuran yang diisi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                reviewEntries.forEach { (label, value) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = value,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        text = "Periksa kembali angka di atas sebelum disimpan ke Host Posyandu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showReviewDialog = false
                        viewModel.submitMeasurement(
                            confirmExtremeValues = false,
                            onSaved = onSaved,
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("measurement_review_confirm_button"),
                ) {
                    Text("Konfirmasi & Simpan")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showReviewDialog = false },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("measurement_review_cancel_button"),
                ) {
                    Text("Batal / Ubah")
                }
            },
            modifier = Modifier.testTag("measurement_review_dialog"),
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = if (isEditing) "Koreksi Pengukuran" else "Formulir Pengukuran Dasar",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("measurement_form_back_button"),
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
                    .testTag("measurement_form_list"),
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
                            description = "Silakan masuk dengan akun kader terlebih dahulu untuk mencatat pengukuran peserta.",
                            actionLabel = "Masuk Akun Kader",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (ctx == null) {
                    item {
                        SessionEmptyStateCard(
                            title = "Menyiapkan Formulir Pengukuran",
                            description = "Konteks kunjungan sedang dimuat dari Host Posyandu.",
                        )
                    }
                } else {
                    // 1. Kartu ringkas identitas peserta (TANPA NIK)
                    item {
                        MeasurementContextSummaryCard(
                            context = ctx,
                            canViewHistory = uiState.canViewHistory,
                            onOpenHistory = { onOpenParticipantHistory(ctx.participantId) },
                        )
                    }

                    // 2. Cek prasyarat hak akses, tahap kunjungan, & lease saat buat baru
                    val blockingPrecondition = resolveFormBlockingReason(
                        context = ctx,
                        isEditing = isEditing,
                        canCreate = uiState.canCreateMeasurement,
                        canEdit = uiState.canEditMeasurement,
                    )

                    if (blockingPrecondition != null) {
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = blockingPrecondition.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = blockingPrecondition.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (ctx.existingRecord != null) {
                                        Button(
                                            onClick = { onOpenDetail(ctx.existingRecord.measurementGroupId) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("measurement_open_existing_detail_button"),
                                        ) {
                                            Text("Lihat Hasil Pengukuran Tersimpan")
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // 3. Banner catatan khusus sesuai kelompok sasaran
                        item {
                            GroupFormGuidanceCard(context = ctx)
                        }

                        // 3b. Pemilih tab modul pengukuran mandiri (Semua / Tinggi Badan / Berat Badan / Lingkar Kepala)
                        item {
                            val availableTabs = buildList {
                                add(MeasurementFormTab.SEMUA)
                                if (ctx.formGroup == MeasurementFormGroup.BAYI_BALITA || ctx.formGroup == MeasurementFormGroup.LANSIA) {
                                    add(MeasurementFormTab.TINGGI_BADAN)
                                }
                                add(MeasurementFormTab.BERAT_BADAN)
                                if (ctx.formGroup == MeasurementFormGroup.BAYI_BALITA) {
                                    add(MeasurementFormTab.LINGKAR_KEPALA)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .testTag("measurement_module_tab_row"),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                availableTabs.forEach { tab ->
                                    FilterChip(
                                        selected = selectedModuleTab == tab,
                                        onClick = { selectedModuleTab = tab },
                                        label = { Text(tab.label, maxLines = 1) },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag(tab.testTag),
                                    )
                                }
                            }
                        }

                        val showHeightModule = (ctx.formGroup == MeasurementFormGroup.BAYI_BALITA || ctx.formGroup == MeasurementFormGroup.LANSIA) &&
                            (selectedModuleTab == MeasurementFormTab.SEMUA || selectedModuleTab == MeasurementFormTab.TINGGI_BADAN)
                        val showWeightModule = selectedModuleTab == MeasurementFormTab.SEMUA || selectedModuleTab == MeasurementFormTab.BERAT_BADAN
                        val showHeadCircModule = ctx.formGroup == MeasurementFormGroup.BAYI_BALITA &&
                            (selectedModuleTab == MeasurementFormTab.SEMUA || selectedModuleTab == MeasurementFormTab.LINGKAR_KEPALA)

                        // 4A. Modul Pengukuran Tinggi Badan (cm) — komponen berdiri sendiri (pola dasar)
                        if (showHeightModule) {
                            item {
                                HeightMeasurementSection(
                                    state = SingleMeasurementModuleState(
                                        input = uiState.heightOrLengthInput,
                                        errorText = uiState.fieldErrors[MeasurementValidationEngine.FIELD_HEIGHT],
                                        successText = uiState.metricSuccessMessages[DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM],
                                        isSaving = uiState.savingMetricType == DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM,
                                        history = uiState.heightHistory,
                                    ),
                                    onInputChange = viewModel::updateHeightOrLengthInput,
                                    onSaveClick = viewModel::saveHeightMeasurement,
                                    saveEnabled = !uiState.isSubmitting,
                                    label = if (ctx.formGroup == MeasurementFormGroup.LANSIA) {
                                        "Tinggi Badan (cm) *Wajib"
                                    } else {
                                        "Panjang / Tinggi Badan (cm) *Wajib"
                                    },
                                    extraContent = if (ctx.formGroup == MeasurementFormGroup.BAYI_BALITA) {
                                        {
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text(
                                                    text = "Metode Pengukuran Tinggi *Wajib",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    listOf(
                                                        DatabaseConstants.MeasurementHeightMethod.PANJANG_BADAN to "Panjang Badan (PB)",
                                                        DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN to "Tinggi Badan (TB)",
                                                    ).forEach { (code, label) ->
                                                        FilterChip(
                                                            selected = uiState.heightMethod == code,
                                                            onClick = { viewModel.selectHeightMethod(code) },
                                                            label = { Text(label) },
                                                            modifier = Modifier
                                                                .heightIn(min = 48.dp)
                                                                .testTag("measurement_chip_method_${code.lowercase()}"),
                                                        )
                                                    }
                                                }
                                                uiState.fieldErrors[MeasurementValidationEngine.FIELD_HEIGHT_METHOD]?.let { err ->
                                                    Text(
                                                        text = err,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.error,
                                                    )
                                                }

                                                Text(
                                                    text = "Posisi Pengukuran (Opsional)",
                                                    style = MaterialTheme.typography.labelMedium,
                                                )
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    listOf(
                                                        DatabaseConstants.MeasurementPosition.TERLENTANG to "Terlentang",
                                                        DatabaseConstants.MeasurementPosition.BERDIRI to "Berdiri",
                                                    ).forEach { (code, label) ->
                                                        FilterChip(
                                                            selected = uiState.measurementPosition == code,
                                                            onClick = { viewModel.toggleMeasurementPosition(code) },
                                                            label = { Text(label) },
                                                            modifier = Modifier
                                                                .heightIn(min = 48.dp)
                                                                .testTag("measurement_chip_pos_${code.lowercase()}"),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }

                        // 4B. Modul Pengukuran Berat Badan (kg) — komponen berdiri sendiri
                        if (showWeightModule) {
                            item {
                                WeightMeasurementSection(
                                    state = SingleMeasurementModuleState(
                                        input = uiState.weightInput,
                                        errorText = uiState.fieldErrors[MeasurementValidationEngine.FIELD_WEIGHT],
                                        successText = uiState.metricSuccessMessages[DatabaseConstants.MeasurementType.WEIGHT_KG],
                                        isSaving = uiState.savingMetricType == DatabaseConstants.MeasurementType.WEIGHT_KG,
                                        history = uiState.weightHistory,
                                    ),
                                    onInputChange = viewModel::updateWeightInput,
                                    onSaveClick = viewModel::saveWeightMeasurement,
                                    saveEnabled = !uiState.isSubmitting,
                                    placeholder = if (ctx.formGroup == MeasurementFormGroup.BAYI_BALITA) "Contoh: 8,4" else "Contoh: 54,5",
                                )
                            }
                        }

                        // 4C. Modul Pengukuran Lingkar Kepala (cm) — komponen berdiri sendiri (Bayi & Balita)
                        if (showHeadCircModule) {
                            item {
                                HeadCircumferenceMeasurementSection(
                                    state = SingleMeasurementModuleState(
                                        input = uiState.headCircumferenceInput,
                                        errorText = uiState.fieldErrors[MeasurementValidationEngine.FIELD_HEAD_CIRC],
                                        successText = uiState.metricSuccessMessages[DatabaseConstants.MeasurementType.HEAD_CIRCUMFERENCE_CM],
                                        isSaving = uiState.savingMetricType == DatabaseConstants.MeasurementType.HEAD_CIRCUMFERENCE_CM,
                                        history = uiState.headCircHistory,
                                    ),
                                    onInputChange = viewModel::updateHeadCircumferenceInput,
                                    onSaveClick = viewModel::saveHeadCircumferenceMeasurement,
                                    saveEnabled = !uiState.isSubmitting,
                                )
                            }
                        }

                        // 4D. Pengukuran tambahan spesifik kelompok (LiLA Ibu Hamil / catatan Ibu Nifas)
                        if (selectedModuleTab == MeasurementFormTab.SEMUA && ctx.formGroup == MeasurementFormGroup.IBU_HAMIL) {
                            item {
                                Card(
                                    shape = MaterialTheme.shapes.large,
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Text(
                                            text = "Lingkar Lengan Atas (LiLA)",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        MeasurementDecimalField(
                                            value = uiState.lilaInput,
                                            onValueChange = viewModel::updateLilaInput,
                                            label = "Lingkar Lengan Atas / LiLA (cm) *Wajib",
                                            placeholder = "Contoh: 24,5",
                                            errorText = uiState.fieldErrors[MeasurementValidationEngine.FIELD_LILA],
                                            testTag = "measurement_input_lila",
                                        )
                                    }
                                }
                            }
                        } else if (selectedModuleTab == MeasurementFormTab.SEMUA && ctx.formGroup == MeasurementFormGroup.IBU_NIFAS_MENYUSUI) {
                            item {
                                Card(
                                    shape = MaterialTheme.shapes.large,
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "Pengukuran Ibu Nifas / Menyusui hanya mencatat berat badan serta catatan pendukung, terpisah dari catatan kehamilan sebelumnya.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                        }

                        // 5. Kartu Pemeriksaan Opsional khusus Lansia (TEKANAN DARAH & GULA DARAH)
                        if (selectedModuleTab == MeasurementFormTab.SEMUA && ctx.formGroup == MeasurementFormGroup.LANSIA) {
                            item {
                                ElderlyOptionalChecksCard(
                                    bpEnabled = uiState.optionalBpEnabled,
                                    bpSystolicInput = uiState.bpSystolicInput,
                                    bpDiastolicInput = uiState.bpDiastolicInput,
                                    bpSysError = uiState.fieldErrors[MeasurementValidationEngine.FIELD_BP_SYSTOLIC],
                                    bpDiaError = uiState.fieldErrors[MeasurementValidationEngine.FIELD_BP_DIASTOLIC],
                                    onToggleBp = viewModel::setOptionalBpEnabled,
                                    onSysChange = viewModel::updateBpSystolicInput,
                                    onDiaChange = viewModel::updateBpDiastolicInput,
                                    glucoseEnabled = uiState.optionalGlucoseEnabled,
                                    glucoseInput = uiState.bloodGlucoseInput,
                                    glucoseType = uiState.bloodGlucoseType,
                                    glucoseValError = uiState.fieldErrors[MeasurementValidationEngine.FIELD_BLOOD_GLUCOSE],
                                    glucoseTypeError = uiState.fieldErrors[MeasurementValidationEngine.FIELD_BLOOD_GLUCOSE_TYPE],
                                    onToggleGlucose = viewModel::setOptionalGlucoseEnabled,
                                    onGlucoseChange = viewModel::updateBloodGlucoseInput,
                                    onGlucoseTypeSelect = viewModel::selectBloodGlucoseType,
                                )
                            }
                        }

                        // 6. Catatan & Alasan Koreksi
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedTextField(
                                        value = uiState.notesInput,
                                        onValueChange = viewModel::updateNotesInput,
                                        label = { Text("Catatan Tambahan Pengukuran (Opsional)") },
                                        placeholder = { Text("Contoh: Anak sempat rewel saat ditimbang, pengukuran diulang 2x") },
                                        minLines = 2,
                                        maxLines = 4,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("measurement_input_notes"),
                                    )

                                    if (isEditing) {
                                        OutlinedTextField(
                                            value = uiState.correctionReasonInput,
                                            onValueChange = viewModel::updateCorrectionReasonInput,
                                            label = { Text("Alasan Koreksi Pengukuran *Wajib") },
                                            placeholder = { Text("Contoh: Salah ketik angka desimal saat penimbangan") },
                                            isError = uiState.fieldErrors.containsKey("correction_reason"),
                                            supportingText = uiState.fieldErrors["correction_reason"]?.let { err ->
                                                { Text(err) }
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("measurement_input_correction_reason"),
                                        )
                                    }
                                }
                            }
                        }

                        // 7. Tombol Simpan
                        item {
                            Button(
                                onClick = { showReviewDialog = true },
                                enabled = !uiState.isSubmitting,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .testTag("measurement_submit_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircleOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isEditing) {
                                        "Simpan Koreksi Pengukuran"
                                    } else {
                                        "Simpan & Lanjut ke Pemeriksaan"
                                    },
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

private data class FormBlockingNotice(
    val title: String,
    val message: String,
)

private fun resolveFormBlockingReason(
    context: MeasurementFormContext,
    isEditing: Boolean,
    canCreate: Boolean,
    canEdit: Boolean,
): FormBlockingNotice? {
    if (isEditing) {
        if (!canEdit) {
            return FormBlockingNotice(
                title = "Hak Akses Koreksi Tidak Tersedia",
                message = "Akun Anda tidak memiliki izin measurements.edit untuk mengoreksi hasil pengukuran yang sudah tersimpan.",
            )
        }
        return null
    }

    if (!canCreate) {
        return FormBlockingNotice(
            title = "Hak Akses Pengukuran Tidak Tersedia",
            message = "Akun Anda tidak memiliki izin measurements.create untuk mengisi formulir pengukuran baru.",
        )
    }
    if (context.existingRecord != null) {
        return FormBlockingNotice(
            title = "Pengukuran Kunjungan Sudah Tercatat",
            message = "Kunjungan ini sudah memiliki hasil pengukuran dasar tersimpan. Buka detail untuk melihat atau melakukan koreksi jika berwenang.",
        )
    }
    if (!DatabaseConstants.SessionStatus.isOpenLike(context.sessionStatus)) {
        return FormBlockingNotice(
            title = "Sesi Posyandu Tidak Terbuka",
            message = "Pengukuran baru hanya dapat diisi saat status sesi Posyandu adalah Terbuka (OPEN).",
        )
    }
    val isMeasurementEligibleStage =
        context.currentStage == DatabaseConstants.VisitStage.MEASUREMENT ||
            context.currentStage == DatabaseConstants.VisitStage.REGISTRATION
    if (!isMeasurementEligibleStage) {
        return FormBlockingNotice(
            title = "Bukan Tahap Pengukuran",
            message = "Kunjungan saat ini berada pada tahap ${DatabaseConstants.VisitStage.displayLabel(context.currentStage)}, bukan tahap Pengukuran.",
        )
    }
    if (!context.isLeaseOwnedByActor) {
        val holder = context.activeLease?.userName
        return FormBlockingNotice(
            title = "Klaim Antrean Diperlukan",
            message = if (holder != null) {
                "Kunjungan sedang diklaim oleh $holder. Hanya pemegang lease aktif meja Pengukuran yang dapat mengisi hasil."
            } else {
                "Klaim kunjungan pada tab Pengukuran di Antrean terlebih dahulu sebelum mengisi formulir."
            },
        )
    }
    return null
}

@Composable
private fun MeasurementContextSummaryCard(
    context: MeasurementFormContext,
    canViewHistory: Boolean,
    onOpenHistory: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PosMawarBadge(
                    text = context.participantCode,
                    tone = BadgeTone.PRIMARY,
                )
                PosMawarBadge(
                    text = context.categoryLabel,
                    tone = BadgeTone.ROSE,
                )
            }
            Text(
                text = context.participantName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Sesi: ${context.sessionCode} • ${context.sessionTitle}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Petugas Pengukur: ${context.actorName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (canViewHistory) {
                OutlinedButton(
                    onClick = onOpenHistory,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(top = 4.dp)
                        .testTag("measurement_form_open_history_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Lihat Riwayat Pengukuran Peserta")
                }
            }
        }
    }
}

@Composable
private fun GroupFormGuidanceCard(context: MeasurementFormContext) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Konteks Kelompok ${context.formGroup.displayLabel}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = PosMawarThemeTokens.semantic.primaryText,
                )
            }
            when (context.formGroup) {
                MeasurementFormGroup.BAYI_BALITA -> {
                    Text(
                        text = "Usia otomatis pada tanggal ukur Host: ${context.ageDisplayText ?: "Tanggal lahir belum valid"} (Tgl lahir ${context.birthDate} — read-only).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                MeasurementFormGroup.IBU_HAMIL -> {
                    val preg = context.pregnancyReference
                    if (preg != null) {
                        Text(
                            text = "Referensi Kehamilan ke-${preg.pregnancyOrder} (read-only): HPHT ${preg.hphtDate ?: "-"} • HPL ${preg.estimatedDueDate ?: "-"} • Perkiraan Usia Kehamilan: ${preg.estimatedWeeksText ?: "-"}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        Text(
                            text = "Data referensi HPHT/kehamilan aktif belum tercatat. Formulir tetap dapat disimpan untuk Berat Badan dan LiLA.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                MeasurementFormGroup.IBU_NIFAS_MENYUSUI -> {
                    Text(
                        text = "Mencatat berat badan Ibu Nifas / Menyusui secara terpisah dari data kehamilan.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                MeasurementFormGroup.LANSIA -> {
                    Text(
                        text = "Berat badan & tinggi badan wajib diisi. Tekanan darah dan gula darah bersifat OPSIONAL.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun ElderlyOptionalChecksCard(
    bpEnabled: Boolean,
    bpSystolicInput: String,
    bpDiastolicInput: String,
    bpSysError: String?,
    bpDiaError: String?,
    onToggleBp: (Boolean) -> Unit,
    onSysChange: (String) -> Unit,
    onDiaChange: (String) -> Unit,
    glucoseEnabled: Boolean,
    glucoseInput: String,
    glucoseType: String?,
    glucoseValError: String?,
    glucoseTypeError: String?,
    onToggleGlucose: (Boolean) -> Unit,
    onGlucoseChange: (String) -> Unit,
    onGlucoseTypeSelect: (String?) -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Pemeriksaan Tambahan Lansia (Opsional)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Kosong berarti TIDAK DILAKUKAN, bukan angka 0.",
                style = MaterialTheme.typography.labelSmall,
                color = PosMawarThemeTokens.semantic.primaryText,
            )

            // Tekanan darah (opsional berpasangan)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tekanan Darah (Opsional)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (bpEnabled) "Isi Sistolik & Diastolik berpasangan" else "Status saat ini: Tidak dilakukan",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = bpEnabled,
                    onCheckedChange = onToggleBp,
                    modifier = Modifier.testTag("measurement_switch_optional_bp"),
                )
            }

            if (bpEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MeasurementDecimalField(
                        value = bpSystolicInput,
                        onValueChange = onSysChange,
                        label = "Sistolik (mmHg)",
                        placeholder = "120",
                        errorText = bpSysError,
                        testTag = "measurement_input_bp_systolic",
                        modifier = Modifier.weight(1f),
                    )
                    MeasurementDecimalField(
                        value = bpDiastolicInput,
                        onValueChange = onDiaChange,
                        label = "Diastolik (mmHg)",
                        placeholder = "80",
                        errorText = bpDiaError,
                        testTag = "measurement_input_bp_diastolic",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            // Gula darah (opsional nilai + jenis)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Gula Darah (Opsional)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (glucoseEnabled) "Isi nilai (mg/dL) dan pilih jenis pemeriksaan" else "Status saat ini: Tidak dilakukan",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = glucoseEnabled,
                    onCheckedChange = onToggleGlucose,
                    modifier = Modifier.testTag("measurement_switch_optional_glucose"),
                )
            }

            if (glucoseEnabled) {
                MeasurementDecimalField(
                    value = glucoseInput,
                    onValueChange = onGlucoseChange,
                    label = "Nilai Gula Darah (mg/dL)",
                    placeholder = "Contoh: 112",
                    errorText = glucoseValError,
                    testTag = "measurement_input_blood_glucose",
                )
                Text(
                    text = "Jenis Pemeriksaan Gula Darah",
                    style = MaterialTheme.typography.labelMedium,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        DatabaseConstants.BloodGlucoseType.PUASA to "Puasa",
                        DatabaseConstants.BloodGlucoseType.SEWAKTU to "Sewaktu",
                        DatabaseConstants.BloodGlucoseType.DUA_JAM_PP to "2 Jam Setelah Makan",
                    ).forEach { (code, label) ->
                        FilterChip(
                            selected = glucoseType == code,
                            onClick = { onGlucoseTypeSelect(code) },
                            label = { Text(label) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("measurement_chip_glucose_${code.lowercase()}"),
                        )
                    }
                }
                glucoseTypeError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun MeasurementDecimalField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    errorText: String?,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        isError = errorText != null,
        supportingText = errorText?.let { err -> { Text(err) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        trailingIcon = if (value.isNotEmpty()) {
            {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(
                        imageVector = Icons.Outlined.Clear,
                        contentDescription = "Kosongkan $label",
                    )
                }
            }
        } else {
            null
        },
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
    )
}
