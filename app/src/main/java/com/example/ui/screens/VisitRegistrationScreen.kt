package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.HowToReg
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.visit.ParticipantRegistrationLookupItem
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.VisitQueueViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisitRegistrationScreen(
    viewModel: VisitQueueViewModel,
    sessionId: String?,
    onOpenVisitDetail: (String) -> Unit,
    onOpenVisitList: (String) -> Unit,
    onOpenQueues: (String) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val effectiveSessionId = sessionId?.takeIf { it.isNotBlank() } ?: uiState.selectedSessionId

    var showCameraScanner by remember { mutableStateOf(false) }
    var lastScannedQr by remember { mutableStateOf<String?>(null) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            showCameraScanner = true
        }
    }

    LaunchedEffect(effectiveSessionId, uiState.activeUserSession?.sessionToken) {
        if (!effectiveSessionId.isNullOrBlank()) {
            viewModel.loadSessionContext(effectiveSessionId)
            if (uiState.canRegisterVisit) {
                viewModel.searchParticipantsForRegistration(effectiveSessionId, uiState.lookupQuery)
            }
        }
    }

    uiState.conflictDialogMessage?.let { msg ->
        VisitConflictAlertDialog(
            message = msg,
            onDismiss = viewModel::clearMessages,
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Pendaftaran Kunjungan",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("visit_registration_back_button"),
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
                    .widthIn(max = 800.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (uiState.isLoading || uiState.isMutating || uiState.isSearchingParticipants) {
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
                            description = "Silakan masuk terlebih dahulu sebelum mendaftarkan kunjungan peserta ke sesi Posyandu.",
                            actionLabel = "Masuk Akun Kader",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canRegisterVisit) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Pendaftaran Tidak Tersedia",
                            description = "Akun Anda (${uiState.activeUserSession?.roleDisplayName}) tidak memiliki izin visits.register untuk mendaftarkan kunjungan peserta.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (effectiveSessionId.isNullOrBlank()) {
                    item {
                        SessionEmptyStateCard(
                            title = "Belum Ada Sesi Dipilih",
                            description = "Buka menu Sesi Posyandu lalu pilih sesi berstatus Berlangsung (OPEN) untuk mulai mendaftarkan peserta.",
                        )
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
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = uiState.selectedSessionCode.ifBlank { "Sesi Posyandu" },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = PosMawarThemeTokens.semantic.primaryText,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    PosMawarBadge(
                                        text = DatabaseConstants.SessionStatus.displayLabel(uiState.selectedSessionStatus),
                                        tone = sessionStatusBadgeTone(uiState.selectedSessionStatus),
                                    )
                                }
                                Text(
                                    text = uiState.selectedSessionTitle.ifBlank { effectiveSessionId },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = { onOpenVisitList(effectiveSessionId) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("reg_open_visit_list_button"),
                                    ) {
                                        Text("Daftar Kunjungan")
                                    }
                                    if (uiState.canViewQueues) {
                                        OutlinedButton(
                                            onClick = { onOpenQueues(effectiveSessionId) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("reg_open_queues_button"),
                                        ) {
                                            Text("Antrean Meja")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!uiState.isSessionOpen && uiState.selectedSessionStatus.isNotBlank()) {
                        item {
                            VisitQueueFeedbackBanner(
                                message = "Pendaftaran ditolak: sesi ini berstatus ${DatabaseConstants.SessionStatus.displayLabel(uiState.selectedSessionStatus)}. Hanya sesi OPEN yang menerima kunjungan baru.",
                                isError = true,
                                onDismiss = viewModel::clearMessages,
                            )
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.QrCodeScanner,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = "Pindai QR / Cari Peserta",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (hasCameraPermission) {
                                                showCameraScanner = !showCameraScanner
                                            } else {
                                                permissionLauncher.launch(Manifest.permission.CAMERA)
                                            }
                                        },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("toggle_visit_qr_camera_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.CameraAlt,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (showCameraScanner) "Tutup Kamera" else "Kamera QR")
                                    }
                                }

                                if (showCameraScanner && hasCameraPermission) {
                                    VisitQrCameraPreviewBox(
                                        onQrDetected = { decoded ->
                                            if (decoded != lastScannedQr) {
                                                lastScannedQr = decoded
                                                showCameraScanner = false
                                                viewModel.searchParticipantsForRegistration(effectiveSessionId, decoded)
                                            }
                                        },
                                    )
                                    Text(
                                        text = "Arahkan kamera ke kartu QR peserta (POSMAWAR:PID:...). QR koneksi Host ditolak otomatis.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                OutlinedTextField(
                                    value = uiState.lookupQuery,
                                    onValueChange = { viewModel.updateLookupQuery(it) },
                                    label = { Text("Nama, Kode Peserta, atau Token QR (POSMAWAR:PID:...)") },
                                    placeholder = { Text("Cari tanpa menampilkan NIK...") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("visit_registration_search_input"),
                                )

                                OutlinedTextField(
                                    value = uiState.registrationNotes,
                                    onValueChange = { viewModel.updateRegistrationNotes(it) },
                                    label = { Text("Catatan pendaftaran (opsional)") },
                                    placeholder = { Text("Contoh: Diantar nenek, bawa buku KIA") },
                                    maxLines = 2,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("visit_registration_notes_input"),
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = {
                                            viewModel.searchParticipantsForRegistration(
                                                effectiveSessionId,
                                                uiState.lookupQuery,
                                            )
                                        },
                                        enabled = !uiState.isSearchingParticipants,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("visit_registration_search_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Search,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Cari Peserta")
                                    }

                                    if (uiState.lookupQuery.trim().startsWith("POSMAWAR:PID:", ignoreCase = true)) {
                                        Button(
                                            onClick = {
                                                viewModel.registerVisit(
                                                    sessionId = effectiveSessionId,
                                                    participantIdOrQr = uiState.lookupQuery.trim(),
                                                    notes = uiState.registrationNotes,
                                                    onRegistered = { detail ->
                                                        onOpenVisitDetail(detail.visit.visitId)
                                                    },
                                                )
                                            },
                                            enabled = uiState.isSessionOpen && !uiState.isMutating,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("visit_register_direct_qr_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.HowToReg,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Daftarkan QR")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PersonSearch,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Hasil Pencarian Peserta (${uiState.lookupCandidates.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    if (uiState.lookupCandidates.isEmpty()) {
                        item {
                            SessionEmptyStateCard(
                                title = "Belum Ada Kandidat Peserta",
                                description = "Ketik nama atau kode peserta (PMW-...) lalu tekan Cari Peserta, atau pindai QR identitas peserta.",
                            )
                        }
                    } else {
                        items(uiState.lookupCandidates, key = { it.participantId }) { item ->
                            ParticipantLookupCandidateCard(
                                item = item,
                                sessionOpen = uiState.isSessionOpen,
                                isMutating = uiState.isMutating,
                                onRegisterClick = {
                                    viewModel.registerVisit(
                                        sessionId = effectiveSessionId,
                                        participantIdOrQr = item.participantId,
                                        notes = uiState.registrationNotes,
                                    )
                                },
                                onOpenExistingVisit = { vid -> onOpenVisitDetail(vid) },
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun ParticipantLookupCandidateCard(
    item: ParticipantRegistrationLookupItem,
    sessionOpen: Boolean,
    isMutating: Boolean,
    onRegisterClick: () -> Unit,
    onOpenExistingVisit: (String) -> Unit,
) {
    val alreadyRegistered = !item.alreadyRegisteredVisitId.isNullOrBlank()
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (item.matchedByQr) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lookup_candidate_card_${item.participantCode}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.participantCode,
                    style = MaterialTheme.typography.labelMedium,
                    color = PosMawarThemeTokens.semantic.primaryText,
                    fontWeight = FontWeight.Bold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (item.matchedByQr) {
                        PosMawarBadge(text = "QR COCOK", tone = BadgeTone.SUCCESS)
                    }
                    PosMawarBadge(text = item.categoryLabel, tone = BadgeTone.PRIMARY)
                }
            }

            Text(
                text = item.fullName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            Text(
                text = "Lahir: ${item.birthDate} • ${item.gender}" +
                    if (!item.guardianName.isNullOrBlank()) " • Wali: ${item.guardianName}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (alreadyRegistered) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sudah Terdaftar di Sesi Ini (Antrean #${item.alreadyRegisteredQueueNumber ?: "-"})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Status: ${DatabaseConstants.VisitStatus.displayLabel(item.alreadyRegisteredStatus.orEmpty())}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = { onOpenExistingVisit(item.alreadyRegisteredVisitId!!) },
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text("Detail")
                        }
                    }
                }
            } else {
                Button(
                    onClick = onRegisterClick,
                    enabled = sessionOpen && !isMutating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("register_participant_button_${item.participantCode}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.HowToReg,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Daftarkan ke Sesi & Antrean")
                }
            }
        }
    }
}
