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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import com.example.core.auth.PosMawarPermission
import com.example.core.session.CreateSessionRequest
import com.example.core.session.PosyanduSessionManager
import com.example.core.session.UpdateSessionRequest
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.DemoNoticeBanner
import com.example.ui.viewmodel.PosyanduSessionViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionFormScreen(
    viewModel: PosyanduSessionViewModel,
    editingSessionId: String?,
    onSaved: (sessionId: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isEditing = !editingSessionId.isNullOrBlank()
    val requiredPerm = if (isEditing) PosMawarPermission.SESSIONS_EDIT else PosMawarPermission.SESSIONS_CREATE
    val hasPermission = uiState.hasPermission(requiredPerm)

    var title by remember { mutableStateOf("") }
    var sessionCode by remember { mutableStateOf("") }
    var sessionDate by remember { mutableStateOf(PosyanduSessionManager.formatTodayIso()) }
    var startTime by remember { mutableStateOf("08:00") }
    var endTime by remember { mutableStateOf("11:30") }
    var locationName by remember { mutableStateOf(PosyanduSessionManager.DEFAULT_LOCATION_NAME) }
    var notes by remember { mutableStateOf("") }
    var selectedScope by remember { mutableStateOf(DatabaseConstants.SessionCategoryScope.SEMUA) }
    var selectedPicUserId by remember { mutableStateOf<String?>(null) }
    var selectedExecutorIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var initializedForEditId by remember { mutableStateOf<String?>(null) }
    var validationError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(editingSessionId) {
        viewModel.loadAssignableCadres()
        if (!editingSessionId.isNullOrBlank()) {
            viewModel.loadSessionDetail(editingSessionId)
        }
    }

    val editingDetail = if (isEditing) {
        uiState.selectedSessionDetail?.takeIf { it.session.sessionId == editingSessionId }
            ?: uiState.allSessions.firstOrNull { it.session.sessionId == editingSessionId }
    } else {
        null
    }

    LaunchedEffect(editingDetail?.session?.sessionId) {
        if (isEditing && editingDetail != null && initializedForEditId != editingDetail.session.sessionId) {
            val s = editingDetail.session
            title = s.title
            sessionCode = s.sessionCode
            sessionDate = s.sessionDate
            startTime = s.plannedStartTime.orEmpty()
            endTime = s.plannedEndTime.orEmpty()
            locationName = s.locationName
            notes = s.notes.orEmpty()
            selectedScope = s.targetCategoryScope
            selectedPicUserId = s.personInChargeUserId
            selectedExecutorIds = editingDetail.assignedCadres
                .filter { it.assignmentRole == DatabaseConstants.SessionCadreRole.KADER_PELAKSANA }
                .map { it.userId }
                .toSet()
            initializedForEditId = s.sessionId
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = if (isEditing) "Ubah Informasi Sesi" else "Buat Sesi Posyandu",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("session_form_back_button"),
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
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (uiState.isLoading) {
                    item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
                }

                validationError?.let { err ->
                    item {
                        SessionFeedbackBanner(
                            message = err,
                            isError = true,
                            onDismiss = { validationError = null },
                        )
                    }
                }

                uiState.errorMessage?.let { err ->
                    item {
                        SessionFeedbackBanner(
                            message = err,
                            isError = true,
                            onDismiss = viewModel::clearMessages,
                        )
                    }
                }

                if (!hasPermission) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Izin Tidak Mencukupi",
                            description = "Akun Anda tidak memiliki izin '${requiredPerm.code}' untuk ${if (isEditing) "mengubah" else "membuat"} sesi Posyandu.",
                            actionLabel = "Kembali",
                            onActionClick = onBack,
                        )
                    }
                } else {
                    val immutableReason = editingDetail?.let {
                        val st = it.canonicalStatus
                        if (st != DatabaseConstants.SessionStatus.DRAFT && st != DatabaseConstants.SessionStatus.OPEN) {
                            "Sesi berstatus '${DatabaseConstants.SessionStatus.displayLabel(st)}' merupakan arsip historis dan tidak boleh diubah."
                        } else {
                            null
                        }
                    }

                    if (immutableReason != null) {
                        item {
                            SessionFeedbackBanner(message = immutableReason, isError = true)
                        }
                    } else {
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
                                        text = "Informasi Pokok Kegiatan",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )

                                    OutlinedTextField(
                                        value = title,
                                        onValueChange = { title = it },
                                        label = { Text("Judul Kegiatan Sesi *") },
                                        placeholder = { Text("Contoh: Posyandu Mawar Indah Mei 2026") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("session_form_title_input"),
                                    )

                                    OutlinedTextField(
                                        value = sessionCode,
                                        onValueChange = { sessionCode = it },
                                        enabled = !isEditing,
                                        label = {
                                            Text(
                                                if (isEditing) "Kode Sesi (Permanen)" else "Kode Sesi (Opsional, Otomatis jika kosong)",
                                            )
                                        },
                                        placeholder = { Text("SES-20260512-01") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("session_form_code_input"),
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        OutlinedTextField(
                                            value = sessionDate,
                                            onValueChange = { sessionDate = it },
                                            label = { Text("Tanggal Kegiatan (YYYY-MM-DD) *") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("session_form_date_input"),
                                        )
                                        OutlinedButton(
                                            onClick = { sessionDate = PosyanduSessionManager.formatTodayIso() },
                                            modifier = Modifier
                                                .heightIn(min = 52.dp)
                                                .testTag("session_form_today_button"),
                                        ) {
                                            Text("Hari Ini")
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        OutlinedTextField(
                                            value = startTime,
                                            onValueChange = { startTime = it },
                                            label = { Text("Jam Mulai (JJ:MM)") },
                                            placeholder = { Text("08:00") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("session_form_start_input"),
                                        )
                                        OutlinedTextField(
                                            value = endTime,
                                            onValueChange = { endTime = it },
                                            label = { Text("Jam Selesai (JJ:MM)") },
                                            placeholder = { Text("11:30") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("session_form_end_input"),
                                        )
                                    }

                                    OutlinedTextField(
                                        value = locationName,
                                        onValueChange = { locationName = it },
                                        label = { Text("Lokasi Kegiatan") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("session_form_location_input"),
                                    )

                                    OutlinedTextField(
                                        value = notes,
                                        onValueChange = { notes = it },
                                        label = { Text("Catatan Kegiatan (Opsional)") },
                                        minLines = 2,
                                        maxLines = 4,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("session_form_notes_input"),
                                    )
                                }
                            }
                        }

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
                                    Text(
                                        text = "Cakupan Sasaran Kategori Sesi",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "Menentukan fokus sasaran kegiatan hari ini tanpa mengubah kategori utama permanen milik peserta.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        DatabaseConstants.SessionCategoryScope.ALL_SCOPES.forEach { scope ->
                                            FilterChip(
                                                selected = selectedScope == scope,
                                                onClick = { selectedScope = scope },
                                                label = {
                                                    Text(DatabaseConstants.SessionCategoryScope.displayLabel(scope))
                                                },
                                                modifier = Modifier.testTag("session_scope_chip_${scope.lowercase()}"),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            CadreAssignmentFormCard(
                                cadres = uiState.assignableCadres,
                                selectedPicUserId = selectedPicUserId,
                                selectedExecutorIds = selectedExecutorIds,
                                onSelectPic = { uid ->
                                    selectedPicUserId = if (selectedPicUserId == uid) null else uid
                                    if (uid != null) {
                                        selectedExecutorIds = selectedExecutorIds - uid
                                    }
                                },
                                onToggleExecutor = { uid ->
                                    if (uid != selectedPicUserId) {
                                        selectedExecutorIds = if (uid in selectedExecutorIds) {
                                            selectedExecutorIds - uid
                                        } else {
                                            selectedExecutorIds + uid
                                        }
                                    }
                                },
                            )
                        }

                        if (!isEditing) {
                            item {
                                DemoNoticeBanner(
                                    title = "Status Awal Sesi: Draf (DRAFT)",
                                    message = "Sesi baru disimpan sebagai Draf terlebih dahulu agar penjadwalan aman. Gunakan tombol 'Buka Sesi' pada detail sesi ketika kegiatan dimulai.",
                                )
                            }
                        }

                        item {
                            Button(
                                onClick = {
                                    val cleanTitle = title.trim()
                                    if (cleanTitle.length < 3) {
                                        validationError = "Judul kegiatan sesi wajib diisi minimal 3 karakter."
                                        return@Button
                                    }
                                    validationError = null
                                    if (isEditing && editingSessionId != null) {
                                        viewModel.updateSession(
                                            sessionId = editingSessionId,
                                            request = UpdateSessionRequest(
                                                title = cleanTitle,
                                                sessionDate = sessionDate.trim(),
                                                plannedStartTime = startTime.trim().ifBlank { null },
                                                plannedEndTime = endTime.trim().ifBlank { null },
                                                locationName = locationName.trim().ifBlank {
                                                    PosyanduSessionManager.DEFAULT_LOCATION_NAME
                                                },
                                                notes = notes.trim().ifBlank { null },
                                                targetCategoryScope = selectedScope,
                                                personInChargeUserId = selectedPicUserId,
                                                updatePersonInCharge = true,
                                                executorUserIds = selectedExecutorIds.toList(),
                                            ),
                                            onUpdated = { updated -> onSaved(updated.session.sessionId) },
                                        )
                                    } else {
                                        viewModel.createSession(
                                            request = CreateSessionRequest(
                                                title = cleanTitle,
                                                sessionCode = sessionCode.trim().ifBlank { null },
                                                sessionDate = sessionDate.trim(),
                                                plannedStartTime = startTime.trim().ifBlank { null },
                                                plannedEndTime = endTime.trim().ifBlank { null },
                                                locationName = locationName.trim().ifBlank {
                                                    PosyanduSessionManager.DEFAULT_LOCATION_NAME
                                                },
                                                notes = notes.trim().ifBlank { null },
                                                targetCategoryScope = selectedScope,
                                                personInChargeUserId = selectedPicUserId,
                                                executorUserIds = selectedExecutorIds.toList(),
                                            ),
                                            onCreated = { created -> onSaved(created.session.sessionId) },
                                        )
                                    }
                                },
                                enabled = !uiState.isLoading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .testTag("session_form_save_button"),
                            ) {
                                Text(if (isEditing) "Simpan Perubahan Sesi" else "Simpan Draf Sesi")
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
private fun CadreAssignmentFormCard(
    cadres: List<com.example.core.session.AssignableCadreUser>,
    selectedPicUserId: String?,
    selectedExecutorIds: Set<String>,
    onSelectPic: (String?) -> Unit,
    onToggleExecutor: (String) -> Unit,
) {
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
            Text(
                text = "Penanggung Jawab & Kader Pelaksana",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (cadres.isEmpty()) {
                Text(
                    text = "Daftar akun kader belum dimuat atau Anda dapat menugaskan kader setelah menyimpan sesi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "Pilih Penanggung Jawab Sesi (opsional):",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedPicUserId == null,
                        onClick = { onSelectPic(null) },
                        label = { Text("Belum Ditentukan") },
                        modifier = Modifier.testTag("session_form_pic_none"),
                    )
                    cadres.forEach { user ->
                        FilterChip(
                            selected = selectedPicUserId == user.userId,
                            onClick = { onSelectPic(user.userId) },
                            label = { Text("${user.fullName} (${user.roleDisplayName})") },
                            modifier = Modifier.testTag("session_form_pic_${user.userId}"),
                        )
                    }
                }

                Text(
                    text = "Kader Pelaksana Tambahan:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                cadres.forEach { user ->
                    val isPic = selectedPicUserId == user.userId
                    val isChecked = isPic || user.userId in selectedExecutorIds
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = isChecked,
                            enabled = !isPic,
                            onCheckedChange = { onToggleExecutor(user.userId) },
                            modifier = Modifier.testTag("session_form_exec_${user.userId}"),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user.fullName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = if (isPic) {
                                    "${user.roleDisplayName} • Sudah menjadi Penanggung Jawab"
                                } else {
                                    "${user.roleDisplayName} (@${user.username})"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
