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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.Groups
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
import com.example.ui.theme.PosMawarPrimaryBlue
import com.example.ui.theme.PosMawarWhite
import com.example.ui.viewmodel.UserAuthUiState

/**
 * Area Ketua Posyandu: pusat administrasi & pangkalan data dengan pengelompokan A–F.
 * Seluruh menu tetap menghormati autentikasi nyata & RBAC default-deny.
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
        containerColor = PosMawarWhite,
        topBar = {
            PosMawarHeaderBar(
                title = "Area Ketua Posyandu",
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
                    .widthIn(max = 760.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    if (!isAuthenticated) {
                        PosMawarStatusNotice(
                            title = if (authState.isIdleLocked) {
                                "Sesi Terkunci — Verifikasi PIN Diperlukan"
                            } else {
                                "Autentikasi Ketua Diperlukan"
                            },
                            message = "Memilih menu Ketua Posyandu tidak otomatis memberikan hak akses. Silakan login atau atur akun Ketua terlebih dahulu untuk membuka menu administrasi.",
                            icon = Icons.Outlined.Lock,
                            tone = BadgeTone.WARNING,
                            modifier = Modifier.testTag("ketua_auth_required_notice"),
                            action = {
                                Button(
                                    onClick = onOpenLogin,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("ketua_open_login_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Login,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        if (authState.needsInitialKetuaSetup) {
                                            "Atur Akun Ketua Awal"
                                        } else {
                                            "Login / Buka Kunci Akun"
                                        },
                                    )
                                }
                            },
                        )
                    } else {
                        PosMawarCard(
                            modifier = Modifier.testTag("ketua_active_account_card"),
                        ) {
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
                                        tint = PosMawarPrimaryBlue,
                                        modifier = Modifier.size(28.dp),
                                    )
                                    Column {
                                        Text(
                                            text = activeSession!!.fullName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = activeSession.roleDisplayName.ifBlank { "Petugas" },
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
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onOpenProfile,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("ketua_open_profile_button"),
                                ) {
                                    Text("Profil Akun")
                                }
                                OutlinedButton(
                                    onClick = onOpenLogin,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("ketua_switch_account_button"),
                                ) {
                                    Text("Ganti / Kunci")
                                }
                            }
                        }
                    }
                }

                // A. IDENTITAS POSYANDU
                item {
                    PosMawarGroupTitle("A. Identitas Posyandu")
                }
                item {
                    PosMawarMenuRow(
                        title = "Profil & Identitas Posyandu",
                        subtitle = "${identityData.fullAddressSummary.ifBlank { identityData.regionSummary }} • Pengelola: ${identityData.namaPengelola.ifBlank { "-" }}",
                        icon = Icons.Outlined.Storefront,
                        onClick = onOpenIdentityEdit,
                        testTag = "ketua_menu_identity_edit",
                        badgeText = if (can(PosMawarPermission.SESSIONS_MANAGE) || can(PosMawarPermission.USERS_MANAGE)) "Edit" else "Baca",
                        badgeTone = BadgeTone.PRIMARY,
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Informasi & Perlindungan Data",
                        subtitle = "5 kelompok sasaran, panduan peran, dan prinsip keamanan data lokal.",
                        icon = Icons.Outlined.Policy,
                        onClick = onOpenPosyanduInfo,
                        testTag = "ketua_menu_info",
                    )
                }

                // B. DATA PESERTA
                item {
                    PosMawarGroupTitle("B. Data Peserta")
                }
                item {
                    PosMawarMenuRow(
                        title = "Data Keluarga",
                        subtitle = "Kelola kartu keluarga, kepala keluarga, alamat, dan anggota terkait.",
                        icon = Icons.Outlined.FamilyRestroom,
                        onClick = guarded(PosMawarPermission.FAMILIES_VIEW, onOpenFamilies),
                        testTag = "ketua_menu_families",
                        locked = !can(PosMawarPermission.FAMILIES_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Tambah Peserta Baru",
                        subtitle = "Form registrasi lengkap dengan DatePicker, saran kategori, dan data kehamilan.",
                        icon = Icons.Outlined.PersonAdd,
                        onClick = guarded(PosMawarPermission.PARTICIPANTS_CREATE, onOpenAddParticipant),
                        testTag = "ketua_menu_add_participant",
                        locked = !can(PosMawarPermission.PARTICIPANTS_CREATE),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Daftar, Cari & Arsip Peserta",
                        subtitle = "Lihat profil, filter kategori, edit data, riwayat kategori, arsip & pulihkan.",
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
                        title = "Scan QR Identitas Peserta",
                        subtitle = "Pindai kartu QR peserta untuk membuka profil & riwayat kunjungan.",
                        icon = Icons.Outlined.QrCodeScanner,
                        onClick = guarded(PosMawarPermission.PARTICIPANTS_VIEW, onOpenQrScanner),
                        testTag = "ketua_menu_qr_scanner",
                        locked = !can(PosMawarPermission.PARTICIPANTS_VIEW),
                    )
                }

                // C. IMPOR DAN EKSPOR DATA
                item {
                    PosMawarGroupTitle("C. Impor dan Ekspor Data")
                }
                item {
                    val canDataTransfer = can(PosMawarPermission.DATA_IMPORT) ||
                        can(PosMawarPermission.DATA_EXPORT) ||
                        can(PosMawarPermission.BACKUP_CREATE) ||
                        can(PosMawarPermission.BACKUP_RESTORE)
                    PosMawarMenuRow(
                        title = "Excel, CSV & Backup Database",
                        subtitle = "Template resmi, validasi, deteksi duplikat, preview, ekspor, dan backup .posmawar.",
                        icon = Icons.Outlined.TableChart,
                        onClick = {
                            if (canDataTransfer) onOpenDataManagement() else onOpenLogin()
                        },
                        testTag = "ketua_menu_data_management",
                        locked = !canDataTransfer,
                    )
                }

                // D. DATA KEGIATAN
                item {
                    PosMawarGroupTitle("D. Data Kegiatan")
                }
                item {
                    PosMawarMenuRow(
                        title = "Kelola Sesi Posyandu",
                        subtitle = "Jadwal sesi aktif, pembukaan/penutupan kegiatan, dan penugasan kader.",
                        icon = Icons.Outlined.EventAvailable,
                        onClick = guarded(PosMawarPermission.SESSIONS_VIEW, onOpenSessions),
                        testTag = "ketua_menu_sessions",
                        locked = !can(PosMawarPermission.SESSIONS_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Riwayat Kegiatan Posyandu",
                        subtitle = "Arsip sesi selesai, rekap operasional, dan status penutupan.",
                        icon = Icons.Outlined.History,
                        onClick = guarded(PosMawarPermission.SESSIONS_VIEW_HISTORY, onOpenSessionHistory),
                        testTag = "ketua_menu_session_history",
                        locked = !can(PosMawarPermission.SESSIONS_VIEW_HISTORY),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Kunjungan & Antrean Pelayanan",
                        subtitle = "Pantau antrean meja pendaftaran, pengukuran, pemeriksaan, dan layanan.",
                        icon = Icons.Outlined.Queue,
                        onClick = guarded(PosMawarPermission.QUEUES_VIEW, onOpenQueue),
                        testTag = "ketua_menu_queue",
                        locked = !can(PosMawarPermission.QUEUES_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Tindak Lanjut & Rujukan",
                        subtitle = "Pemantauan peserta prioritas, kunjungan rumah, dan status rujukan.",
                        icon = Icons.AutoMirrored.Outlined.Assignment,
                        onClick = guarded(PosMawarPermission.FOLLOWUPS_VIEW, onOpenFollowUpDashboard),
                        testTag = "ketua_menu_followups",
                        locked = !can(PosMawarPermission.FOLLOWUPS_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Katalog Layanan Posyandu",
                        subtitle = "Atur daftar layanan, edukasi, produk/PMT sesuai kelompok sasaran.",
                        icon = Icons.Outlined.MedicalServices,
                        onClick = guarded(PosMawarPermission.SERVICES_VIEW, onOpenServiceCatalog),
                        testTag = "ketua_menu_service_catalog",
                        locked = !can(PosMawarPermission.SERVICES_VIEW),
                    )
                }

                // E. KONEKSI PERANGKAT
                item {
                    PosMawarGroupTitle("E. Koneksi Perangkat")
                }
                item {
                    PosMawarMenuRow(
                        title = "Host Server HTTPS Lokal",
                        subtitle = if (isServerRunning) {
                            "Aktif di ${hostServerStatus?.baseUrl().orEmpty()} (TLS pinning)."
                        } else {
                            "Aktifkan server lokal untuk menerima koneksi perangkat kader."
                        },
                        icon = Icons.Outlined.Dns,
                        onClick = guarded(PosMawarPermission.DEVICES_VIEW, onOpenHostServer),
                        testTag = "ketua_menu_host_server",
                        badgeText = if (isServerRunning) "Aktif" else "Nonaktif",
                        badgeTone = if (isServerRunning) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                        locked = !can(PosMawarPermission.DEVICES_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "QR Pairing Host",
                        subtitle = "Buat QR pairing terenkripsi lengkap dengan certificate pin SHA-256.",
                        icon = Icons.Outlined.QrCode2,
                        onClick = guarded(PosMawarPermission.DEVICES_MANAGE, onOpenHostPairing),
                        testTag = "ketua_menu_host_pairing",
                        locked = !can(PosMawarPermission.DEVICES_MANAGE),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Permintaan & Perangkat Client",
                        subtitle = "Setujui, tolak, atau cabut izin perangkat kader yang terhubung.",
                        icon = Icons.Outlined.Devices,
                        onClick = guarded(PosMawarPermission.DEVICES_VIEW, onOpenConnectedDevices),
                        testTag = "ketua_menu_connected_devices",
                        locked = !can(PosMawarPermission.DEVICES_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Antrean Permintaan Pairing",
                        subtitle = "Tinjau perangkat baru yang meminta koneksi ke Host.",
                        icon = Icons.Outlined.VerifiedUser,
                        onClick = guarded(PosMawarPermission.DEVICES_MANAGE, onOpenDeviceRequests),
                        testTag = "ketua_menu_device_requests",
                        locked = !can(PosMawarPermission.DEVICES_MANAGE),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Status Sinkronisasi",
                        subtitle = "Pantau status koneksi, antrean mutasi, dan diagnostik sinkronisasi.",
                        icon = Icons.Outlined.CloudSync,
                        onClick = onOpenSyncStatus,
                        testTag = "ketua_menu_sync_status",
                        badgeText = syncStatus.counts.waitingCount.takeIf { it > 0 }?.let { "$it antre" },
                        badgeTone = BadgeTone.WARNING,
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Resolusi Konflik Data",
                        subtitle = "Tinjau perbedaan versi Host dan Client serta selesaikan secara aman.",
                        icon = Icons.Outlined.SyncProblem,
                        onClick = guarded(PosMawarPermission.CONFLICTS_VIEW, onOpenConflicts),
                        testTag = "ketua_menu_conflicts",
                        badgeText = syncStatus.counts.failedOrConflictCount.takeIf { it > 0 }?.let { "$it" },
                        badgeTone = BadgeTone.ERROR,
                        locked = !can(PosMawarPermission.CONFLICTS_VIEW),
                    )
                }

                // F. PENGGUNA DAN HAK AKSES
                item {
                    PosMawarGroupTitle("F. Pengguna dan Hak Akses")
                }
                item {
                    PosMawarMenuRow(
                        title = "Akun Kader & Pengaturan PIN",
                        subtitle = "Tambah akun petugas, atur status aktif, dan reset PIN login.",
                        icon = Icons.Outlined.Badge,
                        onClick = guarded(PosMawarPermission.USERS_VIEW, onOpenUsers),
                        testTag = "ketua_menu_users",
                        locked = !can(PosMawarPermission.USERS_VIEW),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Role & Permission",
                        subtitle = "Atur hak akses granular default-deny per peran petugas.",
                        icon = Icons.Outlined.Security,
                        onClick = guarded(PosMawarPermission.ROLES_MANAGE, onOpenRoles),
                        testTag = "ketua_menu_roles",
                        locked = !can(PosMawarPermission.ROLES_MANAGE),
                    )
                }
                item {
                    PosMawarMenuRow(
                        title = "Audit Aktivitas & Keamanan",
                        subtitle = "Riwayat login, perubahan data, pencabutan akses, dan aksi sensitif.",
                        icon = Icons.Outlined.WarningAmber,
                        onClick = guarded(PosMawarPermission.AUDIT_VIEW, onOpenAuditLogs),
                        testTag = "ketua_menu_audit",
                        locked = !can(PosMawarPermission.AUDIT_VIEW),
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}
