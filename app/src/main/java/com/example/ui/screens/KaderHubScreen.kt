package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.HowToReg
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.SyncProblem
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.auth.AllowedKaderRoleOption
import com.example.core.auth.KaderWorkModule
import com.example.core.auth.PosMawarPermission
import com.example.core.model.PosyanduIdentityData
import com.example.core.pairing.ClientPairingUiSnapshot
import com.example.core.sync.ClientConnectionState
import com.example.core.sync.SyncStatusSnapshot
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarCard
import com.example.ui.components.PosMawarGroupTitle
import com.example.ui.components.PosMawarHeaderBar
import com.example.ui.components.PosMawarMenuRow
import com.example.ui.components.PosMawarRoleCard
import com.example.ui.components.PosMawarStatusNotice
import com.example.ui.theme.PosMawarThemeTokens
import com.example.ui.viewmodel.UserAuthUiState

/**
 * Empat tab menu utama Kader Posyandu:
 * 1. Pengukuran (Tinggi Badan, Berat Badan, Lingkar Kepala, serta antrean pengukuran)
 * 2. Pemeriksaan (Antrean pemeriksaan kesehatan, keluhan, pengamatan kader)
 * 3. Layanan (Layanan Posyandu, katalog layanan, tindak lanjut)
 * 4. Kunjungan (Pendaftaran kunjungan, pindai QR peserta, daftar peserta, data keluarga)
 */
enum class KaderHubTab(val label: String, val testTag: String) {
    PENGUKURAN("Pengukuran", "kader_tab_pengukuran"),
    PEMERIKSAAN("Pemeriksaan", "kader_tab_pemeriksaan"),
    PELAYANAN("Layanan", "kader_tab_pelayanan"),
    KUNJUNGAN("Kunjungan", "kader_tab_kunjungan"),
}

/**
 * Area Kader Posyandu dengan pemisahan 4 tab utama (Pengukuran, Pemeriksaan, Layanan, Kunjungan):
 * - Bila perangkat belum terpairing/dipercaya Host: arahkan ke Pairing QR Host.
 * - Bila perangkat sudah dipercaya Host: tampilkan 4 tab terpisah dengan hanya menampilkan
 *   modul/peran yang diizinkan Host (RBAC default-deny tetap terjaga).
 * - Memilih peran langsung membuka modul kerja terkait melalui sesi Host yang tervalidasi.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KaderHubScreen(
    identityData: PosyanduIdentityData,
    pairingState: ClientPairingUiSnapshot,
    authState: UserAuthUiState,
    syncStatus: SyncStatusSnapshot,
    onBackToHome: () -> Unit,
    onOpenClientPairing: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenVisitRegistration: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenParticipants: () -> Unit,
    onOpenFamilies: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenFollowUpDashboard: () -> Unit,
    onOpenServiceCatalog: () -> Unit,
    onOpenSyncStatus: () -> Unit,
    onOpenPendingMutations: () -> Unit,
    onOpenConflicts: () -> Unit,
    modifier: Modifier = Modifier,
    onRefreshRoles: () -> Unit = {},
    onSelectRoleModule: ((String) -> Unit)? = null,
    initialTab: KaderHubTab? = null,
) {
    val isPaired = pairingState.isPaired
    val activeSession = authState.activeSession
    val isLoggedIn = activeSession != null && !authState.isIdleLocked
    val connState = syncStatus.connection.connectionState

    // Daftar peran yang diizinkan Host (prioritas utama), atau fallback ketat dari permission sesi aktif
    val displayedRoles: List<AllowedKaderRoleOption> = when {
        authState.allowedKaderRoles.isNotEmpty() -> authState.allowedKaderRoles
        isLoggedIn && activeSession != null -> {
            KaderWorkModule.entries
                .filter { it.isAllowedBy(activeSession.effectivePermissions) }
                .map { module ->
                    AllowedKaderRoleOption(
                        moduleKey = module.moduleKey,
                        title = module.title,
                        subtitle = module.subtitle,
                        roleCode = activeSession.roleCode,
                        roleDisplayName = activeSession.roleDisplayName,
                    )
                }
        }
        else -> emptyList()
    }

    val measurementRoles = displayedRoles.filter {
        KaderWorkModule.fromKey(it.moduleKey) == KaderWorkModule.PENGUKURAN
    }
    val examinationRoles = displayedRoles.filter {
        KaderWorkModule.fromKey(it.moduleKey) == KaderWorkModule.PEMERIKSAAN
    }
    val serviceRoles = displayedRoles.filter {
        val m = KaderWorkModule.fromKey(it.moduleKey)
        m == KaderWorkModule.PELAYANAN || m == KaderWorkModule.TINDAK_LANJUT
    }
    val visitRoles = displayedRoles.filter {
        KaderWorkModule.fromKey(it.moduleKey) == KaderWorkModule.PENDAFTARAN
    }

    val computedDefaultTab = when {
        initialTab != null -> initialTab
        measurementRoles.isNotEmpty() -> KaderHubTab.PENGUKURAN
        examinationRoles.isNotEmpty() -> KaderHubTab.PEMERIKSAAN
        serviceRoles.isNotEmpty() -> KaderHubTab.PELAYANAN
        visitRoles.isNotEmpty() -> KaderHubTab.KUNJUNGAN
        else -> KaderHubTab.PENGUKURAN
    }

    var selectedTab by rememberSaveable { mutableStateOf(computedDefaultTab) }
    var userChangedTab by rememberSaveable { mutableStateOf(false) }

    // Jika peran dari Host baru selesai dimuat dan pengguna belum memilih tab manual,
    // arahkan ke tab pertama yang memiliki peran diizinkan agar tidak mendarat di tab kosong.
    LaunchedEffect(
        measurementRoles.size,
        examinationRoles.size,
        serviceRoles.size,
        visitRoles.size,
        initialTab,
    ) {
        if (!userChangedTab && initialTab == null) {
            selectedTab = when {
                measurementRoles.isNotEmpty() -> KaderHubTab.PENGUKURAN
                examinationRoles.isNotEmpty() -> KaderHubTab.PEMERIKSAAN
                serviceRoles.isNotEmpty() -> KaderHubTab.PELAYANAN
                visitRoles.isNotEmpty() -> KaderHubTab.KUNJUNGAN
                else -> KaderHubTab.PENGUKURAN
            }
        }
    }

    fun directOpenForModule(moduleKey: String) {
        if (onSelectRoleModule != null) {
            onSelectRoleModule(moduleKey)
        } else {
            when (KaderWorkModule.fromKey(moduleKey)) {
                KaderWorkModule.PENDAFTARAN -> onOpenVisitRegistration()
                KaderWorkModule.PENGUKURAN -> onOpenQueue()
                KaderWorkModule.PEMERIKSAAN -> onOpenQueue()
                KaderWorkModule.PELAYANAN -> onOpenQueue()
                KaderWorkModule.TINDAK_LANJUT -> onOpenFollowUpDashboard()
                null -> Unit
            }
        }
    }

    val canRegisterVisit = isLoggedIn && authState.hasPermission(PosMawarPermission.VISITS_REGISTER)
    val canViewParticipants = isLoggedIn && authState.hasPermission(PosMawarPermission.PARTICIPANTS_VIEW)
    val canViewFamilies = isLoggedIn && authState.hasPermission(PosMawarPermission.FAMILIES_VIEW)
    val canManageServiceCatalog = isLoggedIn && authState.hasPermission(PosMawarPermission.SERVICES_VIEW)
    val canViewFollowUps = isLoggedIn && authState.hasPermission(PosMawarPermission.FOLLOWUPS_VIEW)
    val canOpenMeasurementQueue = measurementRoles.any {
        KaderWorkModule.fromKey(it.moduleKey) == KaderWorkModule.PENGUKURAN
    }

    val canOpenExaminationQueue = examinationRoles.any {
        KaderWorkModule.fromKey(it.moduleKey) == KaderWorkModule.PEMERIKSAAN
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                PosMawarHeaderBar(
                    title = if (isPaired) "Menu Kader Posyandu" else "Kader Posyandu",
                    subtitle = identityData.namaPosyandu,
                    onBack = onBackToHome,
                    backTestTag = "kader_hub_back_button",
                )
                if (isPaired) {
                    PrimaryScrollableTabRow(
                        selectedTabIndex = selectedTab.ordinal,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = PosMawarThemeTokens.semantic.primaryText,
                        edgePadding = 16.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("kader_hub_tab_row"),
                    ) {
                        KaderHubTab.entries.forEach { tab ->
                            Tab(
                                selected = selectedTab == tab,
                                onClick = {
                                    userChangedTab = true
                                    selectedTab = tab
                                },
                                text = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(tab.testTag),
                            )
                        }
                    }
                }
            }
        },
        modifier = modifier.testTag("kader_hub_screen"),
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .testTag("kader_hub_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 1. BELUM TERPAIRING -> ARAHKAN KE PAIRING QR HOST
                if (!isPaired) {
                    item {
                        PosMawarStatusNotice(
                            title = "Hubungkan Perangkat ke Host",
                            message = "Perangkat ini belum dipercaya oleh Host Posyandu. Pindai QR pairing dari perangkat Ketua Posyandu terlebih dahulu.",
                            icon = Icons.Outlined.QrCodeScanner,
                            tone = BadgeTone.PRIMARY,
                            modifier = Modifier.testTag("kader_pairing_required_notice"),
                            action = {
                                Button(
                                    onClick = onOpenClientPairing,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .testTag("kader_open_pairing_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.QrCodeScanner,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Pindai QR Pairing Host")
                                }
                            },
                        )
                    }
                } else {
                    // Status koneksi perangkat terpairing yang ringkas
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("kader_connection_status_row"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = pairingState.hostName ?: pairingState.hostIp ?: "Host Posyandu",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            PosMawarBadge(
                                text = when (connState) {
                                    ClientConnectionState.ONLINE -> "Terhubung"
                                    ClientConnectionState.CERTIFICATE_ERROR -> "Error TLS"
                                    ClientConnectionState.RECONNECTING -> "Menghubungkan"
                                    else -> "Offline"
                                },
                                tone = when (connState) {
                                    ClientConnectionState.ONLINE -> BadgeTone.SUCCESS
                                    ClientConnectionState.CERTIFICATE_ERROR -> BadgeTone.ERROR
                                    ClientConnectionState.RECONNECTING -> BadgeTone.PRIMARY
                                    else -> BadgeTone.WARNING
                                },
                            )
                        }
                    }

                    // Ringkasan ringkas status koneksi, sinkronisasi, dan antrean belum terkirim
                    item {
                        val waiting = syncStatus.counts.waitingCount
                        val failedOrConflict = syncStatus.counts.failedOrConflictCount
                        val syncSummaryText = when {
                            failedOrConflict > 0 -> "$failedOrConflict gagal / ditolak Host"
                            waiting > 0 -> "$waiting menunggu sinkronisasi"
                            connState == ClientConnectionState.ONLINE -> "Semua terkirim dan tersimpan Host"
                            else -> "Belum ada antrean pengiriman"
                        }
                        val syncBadgeTone = when {
                            failedOrConflict > 0 -> BadgeTone.ERROR
                            waiting > 0 -> BadgeTone.WARNING
                            connState == ClientConnectionState.ONLINE -> BadgeTone.SUCCESS
                            else -> BadgeTone.NEUTRAL
                        }
                        val syncBadgeLabel = when {
                            failedOrConflict > 0 -> "$failedOrConflict perlu cek"
                            waiting > 0 -> "$waiting antre"
                            connState == ClientConnectionState.ONLINE -> "Terkirim"
                            else -> "Siaga"
                        }
                        PosMawarCard(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.testTag("kader_sync_summary_card"),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Status Pengiriman Data",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = syncSummaryText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                PosMawarBadge(
                                    text = syncBadgeLabel,
                                    tone = syncBadgeTone,
                                )
                            }
                        }
                    }

                    // Peringatan jelas saat sertifikat tidak cocok atau Host belum terjangkau
                    if (connState == ClientConnectionState.CERTIFICATE_ERROR) {
                        item {
                            PosMawarStatusNotice(
                                title = "Peringatan Keamanan Sertifikat Host",
                                message = "Sidik jari sertifikat TLS Host tidak cocok. Sinkronisasi dihentikan demi keamanan. Lakukan pairing ulang bersama Ketua.",
                                icon = Icons.Outlined.GppBad,
                                tone = BadgeTone.ERROR,
                                modifier = Modifier.testTag("kader_offline_notice"),
                            )
                        }
                    } else if (connState != ClientConnectionState.ONLINE) {
                        item {
                            PosMawarStatusNotice(
                                title = "Host Belum Terjangkau",
                                message = syncStatus.connection.safeStatusMessage,
                                icon = Icons.Outlined.CloudOff,
                                tone = BadgeTone.WARNING,
                                modifier = Modifier.testTag("kader_offline_notice"),
                            )
                        }
                    }

                    if (authState.isLoadingKaderRoles || authState.isLoading) {
                        item {
                            PosMawarCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = PosMawarThemeTokens.semantic.primaryText,
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "Memuat peran dari Host...",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    }

                    if (!authState.kaderRolesErrorMessage.isNullOrBlank()) {
                        item {
                            PosMawarStatusNotice(
                                title = "Akses Peran Perlu Diperiksa",
                                message = authState.kaderRolesErrorMessage,
                                icon = Icons.Outlined.Lock,
                                tone = BadgeTone.WARNING,
                                modifier = Modifier.testTag("kader_roles_error_notice"),
                                action = {
                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        OutlinedButton(
                                            onClick = onRefreshRoles,
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("kader_refresh_roles_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Muat Ulang", softWrap = true, maxLines = 2)
                                        }
                                        OutlinedButton(
                                            onClick = onOpenClientPairing,
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("kader_manage_pairing_button"),
                                        ) {
                                            Text("Pairing QR", softWrap = true, maxLines = 2)
                                        }
                                    }
                                },
                            )
                        }
                    }

                    // Konten terpisah untuk setiap tab: Pengukuran / Pelayanan / Kunjungan
                    when (selectedTab) {
                        KaderHubTab.PENGUKURAN -> {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Pengukuran",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.testTag("kader_section_title_pengukuran"),
                                    )
                                    Text(
                                        text = "Catat tinggi badan, berat badan, lingkar kepala, dan kelola antrean pengukuran peserta.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            if (measurementRoles.isNotEmpty()) {
                                items(measurementRoles, key = { it.moduleKey }) { roleOption ->
                                    val isSelected = authState.selectedKaderModuleKey == roleOption.moduleKey
                                    PosMawarRoleCard(
                                        title = roleOption.title,
                                        description = roleOption.subtitle,
                                        icon = iconForKaderModule(roleOption.moduleKey),
                                        onClick = { directOpenForModule(roleOption.moduleKey) },
                                        highlighted = isSelected,
                                        testTag = "kader_role_card_${roleOption.moduleKey.lowercase()}",
                                    )
                                }
                            } else if (!authState.isLoadingKaderRoles) {
                                item {
                                    PosMawarStatusNotice(
                                        title = "Akses Pengukuran Belum Aktif",
                                        message = "Peran Pengukuran belum diizinkan untuk perangkat atau akun ini. Hubungi Ketua Posyandu atau periksa tab lain.",
                                        icon = Icons.Outlined.Lock,
                                        tone = BadgeTone.NEUTRAL,
                                        modifier = Modifier.testTag("kader_empty_roles_notice"),
                                        action = {
                                            Button(
                                                onClick = onRefreshRoles,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("kader_retry_load_roles_button"),
                                            ) {
                                                Text("Muat Ulang Peran dari Host")
                                            }
                                        },
                                    )
                                }
                            }

                            if (canOpenMeasurementQueue) {
                                item {
                                    PosMawarGroupTitle("Formulir Pengukuran Terpisah")
                                }
                                item {
                                    PosMawarMenuRow(
                                        title = "Pengukuran Tinggi Badan (cm)",
                                        subtitle = "Pilih peserta dari antrean pengukuran untuk mencatat tinggi badan.",
                                        icon = Icons.Outlined.Straighten,
                                        onClick = { directOpenForModule(KaderWorkModule.PENGUKURAN.moduleKey) },
                                        testTag = "kader_quick_height_measurement",
                                    )
                                }
                                item {
                                    PosMawarMenuRow(
                                        title = "Pengukuran Berat Badan (kg)",
                                        subtitle = "Pilih peserta dari antrean pengukuran untuk mencatat berat badan.",
                                        icon = Icons.Outlined.MonitorWeight,
                                        onClick = { directOpenForModule(KaderWorkModule.PENGUKURAN.moduleKey) },
                                        testTag = "kader_quick_weight_measurement",
                                    )
                                }
                                item {
                                    PosMawarMenuRow(
                                        title = "Pengukuran Lingkar Kepala (cm)",
                                        subtitle = "Pilih peserta bayi/balita dari antrean untuk mencatat lingkar kepala.",
                                        icon = Icons.Outlined.HealthAndSafety,
                                        onClick = { directOpenForModule(KaderWorkModule.PENGUKURAN.moduleKey) },
                                        testTag = "kader_quick_head_circ_measurement",
                                    )
                                }
                            }
                        }

                        KaderHubTab.PEMERIKSAAN -> {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Pemeriksaan",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.testTag("kader_section_title_pemeriksaan"),
                                    )
                                    Text(
                                        text = "Catat keluhan, pengamatan kader, dan lihat atau koreksi hasil pemeriksaan peserta.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            if (examinationRoles.isNotEmpty()) {
                                items(examinationRoles, key = { it.moduleKey }) { roleOption ->
                                    val isSelected = authState.selectedKaderModuleKey == roleOption.moduleKey
                                    PosMawarRoleCard(
                                        title = roleOption.title,
                                        description = roleOption.subtitle,
                                        icon = iconForKaderModule(roleOption.moduleKey),
                                        onClick = { directOpenForModule(roleOption.moduleKey) },
                                        highlighted = isSelected,
                                        testTag = "kader_role_card_${roleOption.moduleKey.lowercase()}",
                                    )
                                }
                            } else if (!authState.isLoadingKaderRoles) {
                                item {
                                    PosMawarStatusNotice(
                                        title = "Akses Pemeriksaan Belum Aktif",
                                        message = "Peran Pemeriksaan belum diizinkan untuk perangkat atau akun ini. Hubungi Ketua Posyandu atau periksa tab lain.",
                                        icon = Icons.Outlined.Lock,
                                        tone = BadgeTone.NEUTRAL,
                                        modifier = Modifier.testTag("kader_empty_examination_roles_notice"),
                                        action = {
                                            Button(
                                                onClick = onRefreshRoles,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("kader_retry_load_roles_button"),
                                            ) {
                                                Text("Muat Ulang Peran dari Host")
                                            }
                                        },
                                    )
                                }
                            }

                            if (canOpenExaminationQueue) {
                                item {
                                    PosMawarGroupTitle("Alur Pemeriksaan")
                                }
                                item {
                                    PosMawarMenuRow(
                                        title = "Buka Antrean Pemeriksaan",
                                        subtitle = "Pilih peserta, isi formulir pemeriksaan, tinjau, lalu simpan ke Host.",
                                        icon = Icons.Outlined.HealthAndSafety,
                                        onClick = { directOpenForModule(KaderWorkModule.PEMERIKSAAN.moduleKey) },
                                        testTag = "kader_quick_open_examination_queue",
                                    )
                                }
                            }
                        }

                        KaderHubTab.PELAYANAN -> {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Layanan",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.testTag("kader_section_title_pelayanan"),
                                    )
                                    Text(
                                        text = "Kelola pencatatan layanan Posyandu, katalog layanan, serta tindak lanjut peserta.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            if (serviceRoles.isNotEmpty()) {
                                items(serviceRoles, key = { it.moduleKey }) { roleOption ->
                                    val isSelected = authState.selectedKaderModuleKey == roleOption.moduleKey
                                    PosMawarRoleCard(
                                        title = roleOption.title,
                                        description = roleOption.subtitle,
                                        icon = iconForKaderModule(roleOption.moduleKey),
                                        onClick = { directOpenForModule(roleOption.moduleKey) },
                                        highlighted = isSelected,
                                        testTag = "kader_role_card_${roleOption.moduleKey.lowercase()}",
                                    )
                                }
                            } else if (!authState.isLoadingKaderRoles) {
                                item {
                                    PosMawarStatusNotice(
                                        title = "Akses Layanan Belum Aktif",
                                        message = "Peran Layanan belum diizinkan untuk perangkat atau akun ini. Hubungi Ketua Posyandu atau periksa tab lain.",
                                        icon = Icons.Outlined.Lock,
                                        tone = BadgeTone.NEUTRAL,
                                        modifier = Modifier.testTag("kader_empty_service_roles_notice"),
                                        action = {
                                            Button(
                                                onClick = onRefreshRoles,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("kader_retry_load_roles_button"),
                                            ) {
                                                Text("Muat Ulang Peran dari Host")
                                            }
                                        },
                                    )
                                }
                            }

                            if (canManageServiceCatalog || canViewFollowUps) {
                                item {
                                    PosMawarGroupTitle("Pengelolaan Layanan")
                                }
                            }
                            if (canManageServiceCatalog) {
                                item {
                                    PosMawarMenuRow(
                                        title = "Katalog Layanan Posyandu",
                                        subtitle = "Lihat daftar jenis layanan, edukasi, dan produk/PMT.",
                                        icon = Icons.Outlined.MedicalServices,
                                        onClick = onOpenServiceCatalog,
                                        testTag = "kader_menu_service_catalog",
                                    )
                                }
                            }
                            if (canViewFollowUps) {
                                item {
                                    PosMawarMenuRow(
                                        title = "Daftar Tindak Lanjut",
                                        subtitle = "Pantau kunjungan rumah, jadwal ulang, dan rujukan.",
                                        icon = Icons.AutoMirrored.Outlined.Assignment,
                                        onClick = onOpenFollowUpDashboard,
                                        testTag = "kader_menu_followups",
                                    )
                                }
                            }
                        }

                        KaderHubTab.KUNJUNGAN -> {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Kunjungan",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.testTag("kader_section_title_kunjungan"),
                                    )
                                    Text(
                                        text = "Kelola pendaftaran kunjungan sesi aktif, pindai QR peserta, dan data peserta/keluarga.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            if (visitRoles.isNotEmpty()) {
                                items(visitRoles, key = { it.moduleKey }) { roleOption ->
                                    val isSelected = authState.selectedKaderModuleKey == roleOption.moduleKey
                                    PosMawarRoleCard(
                                        title = roleOption.title,
                                        description = roleOption.subtitle,
                                        icon = iconForKaderModule(roleOption.moduleKey),
                                        onClick = { directOpenForModule(roleOption.moduleKey) },
                                        highlighted = isSelected,
                                        testTag = "kader_role_card_${roleOption.moduleKey.lowercase()}",
                                    )
                                }
                            } else if (!authState.isLoadingKaderRoles) {
                                item {
                                    PosMawarStatusNotice(
                                        title = "Akses Kunjungan Belum Aktif",
                                        message = "Peran Pendaftaran Kunjungan belum diizinkan untuk perangkat atau akun ini. Hubungi Ketua Posyandu atau periksa tab lain.",
                                        icon = Icons.Outlined.Lock,
                                        tone = BadgeTone.NEUTRAL,
                                        modifier = Modifier.testTag("kader_empty_visit_roles_notice"),
                                        action = {
                                            Button(
                                                onClick = onRefreshRoles,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("kader_retry_load_roles_button"),
                                            ) {
                                                Text("Muat Ulang Peran dari Host")
                                            }
                                        },
                                    )
                                }
                            }

                            if (canRegisterVisit || canViewParticipants || canViewFamilies) {
                                item {
                                    PosMawarGroupTitle("Pengelolaan Kunjungan & Peserta")
                                }
                            }
                            if (canRegisterVisit) {
                                item {
                                    PosMawarMenuRow(
                                        title = "Pindai QR Peserta",
                                        subtitle = "Temukan peserta cepat dan daftarkan kunjungan sesi aktif.",
                                        icon = Icons.Outlined.QrCodeScanner,
                                        onClick = onOpenQrScanner,
                                        testTag = "kader_menu_qr_scanner",
                                    )
                                }
                            }
                            if (canViewParticipants) {
                                item {
                                    PosMawarMenuRow(
                                        title = "Daftar Peserta Posyandu",
                                        subtitle = "Cari data peserta dan riwayat kunjungannya.",
                                        icon = Icons.Outlined.PeopleOutline,
                                        onClick = onOpenParticipants,
                                        testTag = "kader_menu_participants",
                                    )
                                }
                            }
                            if (canViewFamilies) {
                                item {
                                    PosMawarMenuRow(
                                        title = "Data Keluarga",
                                        subtitle = "Lihat daftar keluarga binaan Posyandu.",
                                        icon = Icons.Outlined.Groups,
                                        onClick = onOpenFamilies,
                                        testTag = "kader_menu_families",
                                    )
                                }
                            }
                        }
                    }

                    // Utilitas ringkas untuk perangkat kader
                    item {
                        PosMawarGroupTitle("Perangkat & Sinkronisasi")
                    }
                    item {
                        PosMawarMenuRow(
                            title = "Status Koneksi & Sinkronisasi",
                            subtitle = "Pantau status Host dan antrean data offline.",
                            icon = Icons.Outlined.CloudSync,
                            onClick = onOpenSyncStatus,
                            testTag = "kader_menu_sync_status",
                            badgeText = syncStatus.counts.waitingCount.takeIf { it > 0 }?.let { "$it antre" },
                            badgeTone = BadgeTone.WARNING,
                        )
                    }
                    item {
                        PosMawarMenuRow(
                            title = "Antrean Perubahan Offline",
                            subtitle = "Lihat catatan lokal yang menunggu dikirim ke Host.",
                            icon = Icons.Outlined.CloudOff,
                            onClick = onOpenPendingMutations,
                            testTag = "kader_menu_pending_mutations",
                        )
                    }
                    item {
                        PosMawarMenuRow(
                            title = "Kelola Koneksi Pairing Host",
                            subtitle = "Periksa atau perbarui koneksi QR ke perangkat Host.",
                            icon = Icons.Outlined.QrCodeScanner,
                            onClick = onOpenClientPairing,
                            testTag = "kader_menu_pairing",
                        )
                    }
                }

                // Tampilkan opsi konflik hanya bila sesi aktif punya izin melihat konflik
                if (isLoggedIn && authState.hasPermission(PosMawarPermission.CONFLICTS_VIEW)) {
                    item {
                        PosMawarMenuRow(
                            title = "Konflik Sinkronisasi",
                            subtitle = "Lihat perbedaan versi data dengan Host.",
                            icon = Icons.Outlined.SyncProblem,
                            onClick = onOpenConflicts,
                            testTag = "kader_menu_conflicts",
                            badgeText = syncStatus.counts.failedOrConflictCount.takeIf { it > 0 }?.let { "$it" },
                            badgeTone = BadgeTone.ERROR,
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

private fun iconForKaderModule(moduleKey: String): ImageVector {
    return when (KaderWorkModule.fromKey(moduleKey)) {
        KaderWorkModule.PENDAFTARAN -> Icons.Outlined.HowToReg
        KaderWorkModule.PENGUKURAN -> Icons.Outlined.MonitorWeight
        KaderWorkModule.PEMERIKSAAN -> Icons.Outlined.HealthAndSafety
        KaderWorkModule.PELAYANAN -> Icons.Outlined.MedicalServices
        KaderWorkModule.TINDAK_LANJUT -> Icons.AutoMirrored.Outlined.Assignment
        null -> Icons.Outlined.HowToReg
    }
}
