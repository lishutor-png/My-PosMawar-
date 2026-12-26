package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.HowToReg
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SyncProblem
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
 * Area Kader Posyandu (Revisi Tahap 9A):
 * - Bila perangkat belum terpairing/dipercaya Host: arahkan ke Pairing QR Host.
 * - Bila perangkat sudah dipercaya Host: langsung tampilkan pilihan peran bertugas
 *   (tanpa login username/password berulang), hanya menampilkan peran yang diizinkan Host.
 * - Memilih peran langsung membuka modul kerja terkait melalui sesi Host yang tervalidasi.
 */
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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PosMawarHeaderBar(
                title = if (isPaired) "Pilih Peran Bertugas" else "Kader Posyandu",
                subtitle = identityData.namaPosyandu,
                onBack = onBackToHome,
                backTestTag = "kader_hub_back_button",
            )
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

                    // Judul bagian pemilihan peran
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Pilih peran Anda hari ini",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Hanya peran yang diizinkan oleh Host yang ditampilkan di sini.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = onRefreshRoles,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("kader_refresh_roles_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Muat Ulang")
                                        }
                                        OutlinedButton(
                                            onClick = onOpenClientPairing,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("kader_manage_pairing_button"),
                                        ) {
                                            Text("Pairing QR")
                                        }
                                    }
                                },
                            )
                        }
                    }

                    if (displayedRoles.isNotEmpty()) {
                        items(displayedRoles, key = { it.moduleKey }) { roleOption ->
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
                                title = "Belum Ada Peran Tersedia",
                                message = "Pastikan perangkat ini aktif dan diizinkan oleh Ketua Posyandu di Host, lalu muat ulang.",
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
