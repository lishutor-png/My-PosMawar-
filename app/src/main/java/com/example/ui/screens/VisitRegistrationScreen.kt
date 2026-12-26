package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.visit.ParticipantRegistrationLookupItem
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.theme.PosMawarThemeTokens
import com.example.ui.viewmodel.VisitQueueViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val fontScale = LocalDensity.current.fontScale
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
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis,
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
                    .fillMaxSize()
                    .imePadding()
                    .testTag("visit_registration_list"),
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
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = uiState.selectedSessionCode.ifBlank { "Sesi Posyandu" },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = PosMawarThemeTokens.semantic.primaryText,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(end = 8.dp),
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
                                    softWrap = true,
                                )

                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    val stackButtons = maxWidth < 340.dp || fontScale > 1.2f
                                    if (stackButtons) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            OutlinedButton(
                                                onClick = { onOpenVisitList(effectiveSessionId) },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("reg_open_visit_list_button"),
                                            ) {
                                                Text(
                                                    text = "Daftar Kunjungan",
                                                    maxLines = 2,
                                                    textAlign = TextAlign.Center,
                                                    softWrap = true,
                                                )
                                            }
                                            if (uiState.canViewQueues) {
                                                OutlinedButton(
                                                    onClick = { onOpenQueues(effectiveSessionId) },
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp)
                                                        .testTag("reg_open_queues_button"),
                                                ) {
                                                    Text(
                                                        text = "Antrean Meja",
                                                        maxLines = 2,
                                                        textAlign = TextAlign.Center,
                                                        softWrap = true,
                                                    )
                                                }
                                            }
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            OutlinedButton(
                                                onClick = { onOpenVisitList(effectiveSessionId) },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("reg_open_visit_list_button"),
                                            ) {
                                                Text(
                                                    text = "Daftar Kunjungan",
                                                    maxLines = 2,
                                                    textAlign = TextAlign.Center,
                                                    softWrap = true,
                                                )
                                            }
                                            if (uiState.canViewQueues) {
                                                OutlinedButton(
                                                    onClick = { onOpenQueues(effectiveSessionId) },
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 48.dp)
                                                        .testTag("reg_open_queues_button"),
                                                ) {
                                                    Text(
                                                        text = "Antrean Meja",
                                                        maxLines = 2,
                                                        textAlign = TextAlign.Center,
                                                        softWrap = true,
                                                    )
                                                }
                                            }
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
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    val stackHeader = maxWidth < 340.dp || fontScale > 1.2f
                                    if (stackHeader) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                                    softWrap = true,
                                                )
                                            }
                                            CameraQrToggleButton(
                                                showCameraScanner = showCameraScanner,
                                                onClick = {
                                                    if (hasCameraPermission) {
                                                        showCameraScanner = !showCameraScanner
                                                    } else {
                                                        permissionLauncher.launch(Manifest.permission.CAMERA)
                                                    }
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f),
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
                                                    maxLines = 2,
                                                    softWrap = true,
                                                )
                                            }
                                            CameraQrToggleButton(
                                                showCameraScanner = showCameraScanner,
                                                onClick = {
                                                    if (hasCameraPermission) {
                                                        showCameraScanner = !showCameraScanner
                                                    } else {
                                                        permissionLauncher.launch(Manifest.permission.CAMERA)
                                                    }
                                                },
                                            )
                                        }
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

                                // Multiline field so long POSMAWAR:PID:... QR tokens stay legible without modifying payload
                                OutlinedTextField(
                                    value = uiState.lookupQuery,
                                    onValueChange = { viewModel.updateLookupQuery(it) },
                                    label = { Text("Nama, Kode Peserta, atau Token QR") },
                                    placeholder = { Text("Contoh: Siti, PMW-001, atau POSMAWAR:PID:...") },
                                    supportingText = {
                                        Text(
                                            text = "Token QR panjang dibaca utuh tanpa dipotong. Pencarian tanpa menampilkan NIK.",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    },
                                    singleLine = false,
                                    minLines = 1,
                                    maxLines = 3,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("visit_registration_search_input"),
                                )

                                OutlinedTextField(
                                    value = uiState.registrationNotes,
                                    onValueChange = { viewModel.updateRegistrationNotes(it) },
                                    label = { Text("Catatan pendaftaran (opsional)") },
                                    placeholder = { Text("Contoh: Diantar nenek, bawa buku KIA") },
                                    minLines = 2,
                                    maxLines = 4,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("visit_registration_notes_input"),
                                )

                                val hasQrToken = uiState.lookupQuery.trim().startsWith("POSMAWAR:PID:", ignoreCase = true)
                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    val stackActions = hasQrToken && (maxWidth < 340.dp || fontScale > 1.15f)
                                    if (stackActions) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            SearchParticipantButton(
                                                enabled = !uiState.isSearchingParticipants,
                                                onClick = {
                                                    viewModel.searchParticipantsForRegistration(
                                                        effectiveSessionId,
                                                        uiState.lookupQuery,
                                                    )
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                            DirectQrRegisterButton(
                                                enabled = uiState.isSessionOpen && !uiState.isMutating,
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
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            SearchParticipantButton(
                                                enabled = !uiState.isSearchingParticipants,
                                                onClick = {
                                                    viewModel.searchParticipantsForRegistration(
                                                        effectiveSessionId,
                                                        uiState.lookupQuery,
                                                    )
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (hasQrToken) {
                                                DirectQrRegisterButton(
                                                    enabled = uiState.isSessionOpen && !uiState.isMutating,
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
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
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
                                softWrap = true,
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

                item { Spacer(modifier = Modifier.height(32.dp)) }
            }
        }
    }
}

@Composable
private fun CameraQrToggleButton(
    showCameraScanner: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("toggle_visit_qr_camera_button"),
    ) {
        Icon(
            imageVector = Icons.Outlined.CameraAlt,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = if (showCameraScanner) "Tutup Kamera" else "Kamera QR",
            maxLines = 2,
            textAlign = TextAlign.Center,
            softWrap = true,
        )
    }
}

@Composable
private fun SearchParticipantButton(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("visit_registration_search_button"),
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "Cari Peserta",
            maxLines = 2,
            textAlign = TextAlign.Center,
            softWrap = true,
        )
    }
}

@Composable
private fun DirectQrRegisterButton(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("visit_register_direct_qr_button"),
    ) {
        Icon(
            imageVector = Icons.Outlined.HowToReg,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "Daftarkan QR",
            maxLines = 2,
            textAlign = TextAlign.Center,
            softWrap = true,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.participantCode,
                    style = MaterialTheme.typography.labelMedium,
                    color = PosMawarThemeTokens.semantic.primaryText,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(end = 8.dp),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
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
                softWrap = true,
            )

            Text(
                text = "Lahir: ${item.birthDate} • ${item.gender}" +
                    if (!item.guardianName.isNullOrBlank()) " • Wali: ${item.guardianName}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                softWrap = true,
            )

            if (alreadyRegistered) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .widthIn(min = 160.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Sudah Terdaftar di Sesi Ini (Antrean #${item.alreadyRegisteredQueueNumber ?: "-"})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                softWrap = true,
                            )
                            Text(
                                text = "Status: ${DatabaseConstants.VisitStatus.displayLabel(item.alreadyRegisteredStatus.orEmpty())}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                softWrap = true,
                            )
                        }
                        OutlinedButton(
                            onClick = { onOpenExistingVisit(item.alreadyRegisteredVisitId!!) },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Detail", maxLines = 1)
                        }
                    }
                }
            } else {
                Button(
                    onClick = onRegisterClick,
                    enabled = sessionOpen && !isMutating,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("register_participant_button_${item.participantCode}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.HowToReg,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Daftarkan ke Sesi & Antrean",
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        softWrap = true,
                    )
                }
            }
        }
    }
}
