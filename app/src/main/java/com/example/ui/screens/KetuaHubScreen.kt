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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Queue
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.SyncProblem
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.auth.PosMawarPermission
import com.example.core.hostserver.HostServerState
import com.example.core.hostserver.HostServerStatusSnapshot
import com.example.core.model.PosyanduIdentityData
import com.example.core.sync.SyncStatusSnapshot
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarCard
import com.example.ui.components.PosMawarGroupTitle
import com.example.ui.components.PosMawarHeaderBar
import com.example.ui.components.PosMawarMenuRow
import com.example.ui.components.PosMawarStatusNotice
import com.example.ui.theme.PosMawarThemeTokens
import com.example.ui.viewmodel.UserAuthUiState

/**
 * Area Ketua Posyandu: bersih, dominan putih, dan terorganisir sesuai izin nyata (RBAC default-deny).
 * Seluruh menu dikunci bila belum login, idle-locked, atau masih wajib ganti password awal.
 */
@Composable
fun KetuaHubScreen(
    identityData: PosyanduIdentityData,
    authState: UserAuthUiState,
    hostServerStatus: HostServerStatusSnapshot?,
    syncStatus: SyncStatusSnapshot,
    totalParticipants: Int,
    onBackToHome: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenIdentityEdit: () -> Unit,
    onOpenPosyanduInfo: () -> Unit,
    onOpenFamilies: () -> Unit,
    onOpenAddParticipant: () -> Unit,
    onOpenParticipants: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenDataManagement: () -> Unit,
    onOpenSessions: () -> Unit,
    onOpenSessionHistory: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenFollowUpDashboard: () -> Unit,
    onOpenServiceCatalog: () -> Unit,
    onOpenHostServer: () -> Unit,
    onOpenHostPairing: () -> Unit,
    onOpenDeviceRequests: () -> Unit,
    onOpenConnectedDevices: () -> Unit,
    onOpenSyncStatus: () -> Unit,
    onOpenConflicts: () -> Unit,
    onOpenUsers: () -> Unit,
    onOpenRoles: () -> Unit,
    onOpenAuditLogs: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenReports: () -> Unit = {},
    onOpenAccountSettings: () -> Unit = onOpenProfile,
) {
    val activeSession = authState.activeSession
    val isAuthenticated = activeSession != null && !authState.isIdleLocked
    val isServerRunning = hostServerStatus?.state == HostServerState.RUNNING

    fun can(permission: PosMawarPermission): Boolean = authState.hasPermission(permission)

    fun guarded(permission: PosMawarPermission, target: () -> Unit): () -> Unit = {
        if (can(permission)) {
            target()
        } else {
            onOpenLogin()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PosMawarHeaderBar(
                title = "Ketua Posyandu",
                subtitle = identityData.namaPosyandu,
                onBack = onBackToHome,
                backTestTag = "ketua_hub_back_button",
            )
        },
        modifier = modifier.testTag("ketua_hub_screen"),
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
                    .testTag("ketua_hub_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    if (!isAuthenticated || activeSession == null) {
                        val noticeTitle = when {
                            authState.isIdleLocked -> "Sesi Terkunci"
                            else -> "Masuk Diperlukan"
                        }
                        val noticeMsg = when {
                            authState.isIdleLocked -> "Sesi dikunci sementara. Masukkan password atau PIN untuk melanjutkan."
                            else -> "Silakan masuk dengan akun Ketua Posyandu untuk membuka pengelolaan data, kegiatan, perangkat, dan audit."
                        }
                        val buttonText = when {
                            authState.isIdleLocked -> "Buka Kunci Akun"
                            else -> "Masuk Ketua Posyandu"
                        }
                        PosMawarStatusNotice(
                            title = noticeTitle,
                            message = noticeMsg,
                            icon = Icons.Outlined.Lock,
                            tone = BadgeTone.WARNING,
                            modifier = Modifier.testTag("ketua_auth_required_notice"),
                            action = {
                                Button(
                                    onClick = onOpenLogin,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("ketua_open_login_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Login,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(buttonText)
                                }
                            },
                        )
                    } else {
                        PosMawarCard(modifier = Modifier.testTag("ketua_active_account_card")) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AdminPanelSettings,
                                        contentDescription = null,
                                        tint = PosMawarThemeTokens.semantic.primaryText,
                                        modifier = Modifier.size(28.dp),
                                    )
                                    Column {
                                        Text(
                                            text = activeSession.fullName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = activeSession.roleDisplayName.ifBlank { "Ketua Posyandu" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                PosMawarBadge(
                                    text = if (isServerRunning) "Host Aktif" else "Host Siaga",
                                    tone = if (isServerRunning) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onOpenAccountSettings,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("ketua_open_account_settings_button"),
                                ) {
                                    Text("Akun & Sandi", maxLines = 2)
                                }
                                OutlinedButton(
                                    onClick = onOpenLogin,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("ketua_switch_account_button"),
                                ) {
                                    Text("Ganti Akun", maxLines = 2)
                                }
                            }
                        }
                    }
                }

                // 1. DATA POSYANDU
                item { PosMawarGroupTitle("Data Posyandu") }
                item {
                    PosMawarMenuRow(
                        title = "Profil & Identitas Posyandu",
                        subtitle = "${identityData.fullAddressSummary.ifBlank { identityData.regionSummary }} • Pengelola: ${identityData.namaPengelola.ifBlank { "-" }}",
                        icon = Icons.Outlined.Storefront,
                        onClick = onOpenIdentityEdit,
                        testTag = "ketua_menu_identity_edit",
                        badgeText = if (can(PosMawarPermission.SESSIONS_MANAGE) || can(PosMawarPermission.USERS_MANAGE)) "Edit" else "Lihat",
                        badgeTone = BadgeTone.PRIMARY,
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Informasi & Perlindungan Data",
                        subtitle = "Kelompok sasaran, panduan peran, dan prinsip keamanan data lokal.",
                        icon = Icons.Outlined.Policy,
                        onClick = onOpenPosyanduInfo,
                        testTag = "ketua_menu_info",
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Data Keluarga",
                        subtitle = "Kartu keluarga, kepala keluarga, alamat, dan anggota.",
                        icon = Icons.Outlined.FamilyRestroom,
                        onClick = guarded(PosMawarPermission.FAMILIES_VIEW, onOpenFamilies),
                        testTag = "ketua_menu_families",
                        locked = !can(PosMawarPermission.FAMILIES_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Daftar & Arsip Peserta",
                        subtitle = "Cari peserta, lihat QR kartu, edit data, dan kelola arsip.",
                        icon = Icons.Outlined.Groups,
                        onClick = guarded(PosMawarPermission.PARTICIPANTS_VIEW, onOpenParticipants),
                        testTag = "ketua_menu_participants",
                        badgeText = if (totalParticipants > 0) "$totalParticipants" else null,
                        badgeTone = BadgeTone.PRIMARY,
                        locked = !can(PosMawarPermission.PARTICIPANTS_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Input Data Peserta Baru",
                        subtitle = "Form registrasi lengkap dengan kalender tanggal & kategori.",
                        icon = Icons.Outlined.PersonAdd,
                        onClick = guarded(PosMawarPermission.PARTICIPANTS_CREATE, onOpenAddParticipant),
                        testTag = "ketua_menu_add_participant",
                        locked = !can(PosMawarPermission.PARTICIPANTS_CREATE),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Pindai QR Peserta",
                        subtitle = "Buka profil peserta dengan memindai QR kartu identitas.",
                        icon = Icons.Outlined.QrCodeScanner,
                        onClick = guarded(PosMawarPermission.PARTICIPANTS_VIEW, onOpenQrScanner),
                        testTag = "ketua_menu_qr_scanner",
                        locked = !can(PosMawarPermission.PARTICIPANTS_VIEW),
                    )
                }

                // 2. KEGIATAN (termasuk Laporan dan Ekspor)
                item { PosMawarGroupTitle("Kegiatan") }
                item {
                    val canReports = can(PosMawarPermission.REPORTS_VIEW) ||
                        can(PosMawarPermission.SESSIONS_VIEW_OPERATIONAL_SUMMARY) ||
                        can(PosMawarPermission.DATA_EXPORT)
                    PosMawarMenuRow(
                        title = "Laporan dan Ekspor",
                        subtitle = "Ringkasan hasil input kader dari Host, filter lengkap, dan ekspor Excel, CSV, atau PDF.",
                        icon = Icons.Outlined.Assessment,
                        onClick = { if (canReports) onOpenReports() else onOpenLogin() },
                        testTag = "ketua_menu_reports",
                        badgeText = "Laporan",
                        badgeTone = BadgeTone.PRIMARY,
                        locked = !canReports,
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Kelola Sesi Posyandu",
                        subtitle = "Jadwal, pembukaan/penutupan kegiatan, dan penugasan kader.",
                        icon = Icons.Outlined.EventAvailable,
                        onClick = guarded(PosMawarPermission.SESSIONS_VIEW, onOpenSessions),
                        testTag = "ketua_menu_sessions",
                        locked = !can(PosMawarPermission.SESSIONS_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Kunjungan & Antrean",
                        subtitle = "Pantau antrean pendaftaran, pengukuran, pemeriksaan, dan layanan.",
                        icon = Icons.Outlined.Queue,
                        onClick = guarded(PosMawarPermission.QUEUES_VIEW, onOpenQueue),
                        testTag = "ketua_menu_queue",
                        locked = !can(PosMawarPermission.QUEUES_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Tindak Lanjut & Rujukan",
                        subtitle = "Kunjungan rumah, peserta prioritas, dan status rujukan.",
                        icon = Icons.AutoMirrored.Outlined.Assignment,
                        onClick = guarded(PosMawarPermission.FOLLOWUPS_VIEW, onOpenFollowUpDashboard),
                        testTag = "ketua_menu_followups",
                        locked = !can(PosMawarPermission.FOLLOWUPS_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Katalog Pelayanan Posyandu",
                        subtitle = "Atur layanan, edukasi, dan produk/PMT per kelompok sasaran.",
                        icon = Icons.Outlined.MedicalServices,
                        onClick = guarded(PosMawarPermission.SERVICES_VIEW, onOpenServiceCatalog),
                        testTag = "ketua_menu_service_catalog",
                        locked = !can(PosMawarPermission.SERVICES_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Riwayat Kegiatan",
                        subtitle = "Arsip sesi selesai dan rekap operasional.",
                        icon = Icons.Outlined.History,
                        onClick = guarded(PosMawarPermission.SESSIONS_VIEW_HISTORY, onOpenSessionHistory),
                        testTag = "ketua_menu_session_history",
                        locked = !can(PosMawarPermission.SESSIONS_VIEW_HISTORY),
                    )
                }

                // 3. PENGELOLAAN
                item { PosMawarGroupTitle("Pengelolaan") }
                item {
                    PosMawarMenuRow(
                        title = "Pengaturan Akun & Keamanan",
                        subtitle = "Ubah username, ubah password, atau periksa sesi akun Ketua Posyandu Anda.",
                        icon = Icons.Outlined.Lock,
                        onClick = {
                            if (isAuthenticated) onOpenAccountSettings() else onOpenLogin()
                        },
                        testTag = "ketua_menu_account_settings",
                        badgeText = if (isAuthenticated) "Aktif" else null,
                        badgeTone = BadgeTone.PRIMARY,
                        locked = !isAuthenticated,
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Pengguna & Kader",
                        subtitle = "Tambah akun petugas, atur status aktif, dan reset kredensial.",
                        icon = Icons.Outlined.Badge,
                        onClick = guarded(PosMawarPermission.USERS_VIEW, onOpenUsers),
                        testTag = "ketua_menu_users",
                        locked = !can(PosMawarPermission.USERS_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Peran & Hak Akses",
                        subtitle = "Atur izin default-deny untuk tiap peran kader.",
                        icon = Icons.Outlined.Security,
                        onClick = guarded(PosMawarPermission.ROLES_MANAGE, onOpenRoles),
                        testTag = "ketua_menu_roles",
                        locked = !can(PosMawarPermission.ROLES_MANAGE),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Host Server HTTPS Lokal",
                        subtitle = if (isServerRunning) {
                            "Aktif di ${hostServerStatus?.baseUrl().orEmpty()}."
                        } else {
                            "Nyalakan server lokal untuk menerima koneksi perangkat kader."
                        },
                        icon = Icons.Outlined.Dns,
                        onClick = guarded(PosMawarPermission.DEVICES_VIEW, onOpenHostServer),
                        testTag = "ketua_menu_host_server",
                        badgeText = if (isServerRunning) "Aktif" else "Siaga",
                        badgeTone = if (isServerRunning) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                        locked = !can(PosMawarPermission.DEVICES_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "QR Pairing Host",
                        subtitle = "Tampilkan QR pairing aman dengan certificate pin SHA-256.",
                        icon = Icons.Outlined.QrCode2,
                        onClick = guarded(PosMawarPermission.DEVICES_MANAGE, onOpenHostPairing),
                        testTag = "ketua_menu_host_pairing",
                        locked = !can(PosMawarPermission.DEVICES_MANAGE),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Perangkat Kader Terhubung",
                        subtitle = "Kelola atau cabut izin perangkat kader yang terpairing.",
                        icon = Icons.Outlined.Devices,
                        onClick = guarded(PosMawarPermission.DEVICES_VIEW, onOpenConnectedDevices),
                        testTag = "ketua_menu_connected_devices",
                        locked = !can(PosMawarPermission.DEVICES_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Permintaan Pairing Baru",
                        subtitle = "Setujui atau tolak perangkat yang meminta koneksi ke Host.",
                        icon = Icons.Outlined.VerifiedUser,
                        onClick = guarded(PosMawarPermission.DEVICES_MANAGE, onOpenDeviceRequests),
                        testTag = "ketua_menu_device_requests",
                        locked = !can(PosMawarPermission.DEVICES_MANAGE),
                    )
                }
                item {
                    val canDataTransfer = can(PosMawarPermission.DATA_IMPORT) ||
                        can(PosMawarPermission.DATA_EXPORT) ||
                        can(PosMawarPermission.BACKUP_CREATE) ||
                        can(PosMawarPermission.BACKUP_RESTORE)
                    PosMawarMenuRow(
                        title = "Impor, Ekspor & Backup/Restore",
                        subtitle = "Excel/CSV, template resmi, validasi, dan cadangan .posmawar.",
                        icon = Icons.Outlined.TableChart,
                        onClick = {
                            if (canDataTransfer) onOpenDataManagement() else onOpenLogin()
                        },
                        testTag = "ketua_menu_data_management",
                        locked = !canDataTransfer,
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Pemeriksaan Data & Konflik",
                        subtitle = "Tinjau kualitas data sinkronisasi dan selesaikan perbedaan versi.",
                        icon = Icons.Outlined.SyncProblem,
                        onClick = guarded(PosMawarPermission.CONFLICTS_VIEW, onOpenConflicts),
                        testTag = "ketua_menu_conflicts",
                        badgeText = syncStatus.counts.failedOrConflictCount.takeIf { it > 0 }?.let { "$it" },
                        badgeTone = BadgeTone.ERROR,
                        locked = !can(PosMawarPermission.CONFLICTS_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Status Sinkronisasi",
                        subtitle = "Pantau antrean perubahan dan kondisi jaringan lokal.",
                        icon = Icons.Outlined.CloudSync,
                        onClick = onOpenSyncStatus,
                        testTag = "ketua_menu_sync_status",
                        badgeText = syncStatus.counts.waitingCount.takeIf { it > 0 }?.let { "$it antre" },
                        badgeTone = BadgeTone.WARNING,
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Audit Aktivitas & Keamanan",
                        subtitle = "Catatan login, perubahan data, pencabutan akses, dan aktivitas sensitif.",
                        icon = Icons.Outlined.WarningAmber,
                        onClick = guarded(PosMawarPermission.AUDIT_VIEW, onOpenAuditLogs),
                        testTag = "ketua_menu_audit",
                        locked = !can(PosMawarPermission.AUDIT_VIEW),
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }
}
