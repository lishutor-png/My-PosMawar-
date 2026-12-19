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
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HowToReg
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Queue
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.SyncProblem
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import com.example.ui.components.PosMawarStatusNotice
import com.example.ui.theme.PosMawarPrimaryBlue
import com.example.ui.theme.PosMawarSuccessGreen
import com.example.ui.theme.PosMawarWhite
import com.example.ui.viewmodel.UserAuthUiState

/**
 * Area Kader Posyandu dengan alur terarah:
 * 1. Pairing QR ke Host (validasi identitas Host & SHA-256 certificate pin)
 * 2. Login akun kader (autentikasi pengguna nyata)
 * 3. Pilihan pekerjaan sesuai permission akun (A. Pendaftaran & B. Pelayanan Posyandu)
 * Status offline / koneksi Host ditampilkan jelas dan tidak pernah memalsukan koneksi atau login.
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
) {
    val isPaired = pairingState.isPaired
    val activeSession = authState.activeSession
    val isLoggedIn = activeSession != null && !authState.isIdleLocked
    val connState = syncStatus.connection.connectionState

    fun can(permission: PosMawarPermission): Boolean = authState.hasPermission(permission)

    val hasAnyRegistrationPerm = can(PosMawarPermission.VISITS_REGISTER) ||
        can(PosMawarPermission.PARTICIPANTS_VIEW) ||
        can(PosMawarPermission.FAMILIES_VIEW)

    val hasAnyServicePerm = can(PosMawarPermission.QUEUES_VIEW) ||
        can(PosMawarPermission.MEASUREMENTS_VIEW) ||
        can(PosMawarPermission.MEASUREMENTS_CREATE) ||
        can(PosMawarPermission.EXAMINATIONS_VIEW) ||
        can(PosMawarPermission.EXAMINATIONS_CREATE) ||
        can(PosMawarPermission.SERVICES_VIEW) ||
        can(PosMawarPermission.SERVICES_CREATE) ||
        can(PosMawarPermission.FOLLOWUPS_VIEW) ||
        can(PosMawarPermission.REFERRALS_VIEW)

    Scaffold(
        containerColor = PosMawarWhite,
        topBar = {
            PosMawarHeaderBar(
                title = "Area Kader Posyandu",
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
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
                    .testTag("kader_hub_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Indikator alur 3 langkah
                item {
                    PosMawarCard(modifier = Modifier.testTag("kader_workflow_steps_card")) {
                        Text(
                            text = "Alur Masuk Kader",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        WorkflowStepRow(
                            number = "1",
                            title = "Koneksi QR Host",
                            subtitle = if (isPaired) {
                                "Terhubung ke ${pairingState.hostName ?: pairingState.hostIp ?: "Host Posyandu"} (pin TLS terverifikasi)."
                            } else {
                                "Pindai QR pairing dari perangkat Ketua Posyandu."
                            },
                            completed = isPaired,
                        )
                        WorkflowStepRow(
                            number = "2",
                            title = "Login Akun Kader",
                            subtitle = if (isLoggedIn) {
                                "${activeSession!!.fullName} • ${activeSession.roleDisplayName}"
                            } else if (authState.isIdleLocked) {
                                "Sesi terkunci — masukkan PIN untuk melanjutkan."
                            } else {
                                "Autentikasi menggunakan akun kader yang aktif di Host."
                            },
                            completed = isLoggedIn,
                        )
                        WorkflowStepRow(
                            number = "3",
                            title = "Pilih Modul Pekerjaan",
                            subtitle = if (isPaired && isLoggedIn) {
                                "Menampilkan tugas sesuai izin akun Anda."
                            } else {
                                "Menu tugas terbuka otomatis sesuai permission setelah login."
                            },
                            completed = isPaired && isLoggedIn,
                        )
                    }
                }

                // Peringatan / aksi sesuai status langkah
                if (!isPaired) {
                    item {
                        PosMawarStatusNotice(
                            title = "Belum Terhubung ke Host",
                            message = "Perangkat ini belum memiliki pairing Host yang sah. Pindai QR koneksi Host untuk memvalidasi identitas dan SHA-256 certificate pin sebelum bekerja.",
                            icon = Icons.Outlined.QrCodeScanner,
                            tone = BadgeTone.PRIMARY,
                            modifier = Modifier.testTag("kader_pairing_required_notice"),
                            action = {
                                Button(
                                    onClick = onOpenClientPairing,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("kader_open_pairing_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.QrCodeScanner,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Scan QR Koneksi Host")
                                }
                            },
                        )
                    }
                } else if (!isLoggedIn) {
                    item {
                        PosMawarStatusNotice(
                            title = if (authState.isIdleLocked) "Sesi Kader Terkunci" else "Login Akun Kader Diperlukan",
                            message = "Perangkat sudah terpairing. Lakukan autentikasi akun kader agar menu Pendaftaran atau Pelayanan ditampilkan sesuai hak akses.",
                            icon = Icons.Outlined.Lock,
                            tone = BadgeTone.WARNING,
                            modifier = Modifier.testTag("kader_login_required_notice"),
                            action = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onOpenLogin,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("kader_open_login_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.Login,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(if (authState.isIdleLocked) "Buka Kunci dengan PIN" else "Login Akun Kader")
                                    }
                                    OutlinedButton(
                                        onClick = onOpenClientPairing,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("kader_manage_pairing_button"),
                                    ) {
                                        Text("Kelola / Perbarui Koneksi Host")
                                    }
                                }
                            },
                        )
                    }
                } else {
                    // Kartu status akun & tombol cepat ganti/kelola koneksi
                    item {
                        PosMawarCard(modifier = Modifier.testTag("kader_active_session_card")) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Badge,
                                        contentDescription = null,
                                        tint = PosMawarPrimaryBlue,
                                        modifier = Modifier.size(26.dp),
                                    )
                                    Column {
                                        Text(
                                            text = activeSession!!.fullName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = activeSession.roleDisplayName.ifBlank { "Kader" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                PosMawarBadge(
                                    text = when (connState) {
                                        ClientConnectionState.ONLINE -> "Host Online"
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onOpenProfile,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("kader_open_profile_button"),
                                ) {
                                    Text("Profil")
                                }
                                OutlinedButton(
                                    onClick = onOpenClientPairing,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("kader_manage_pairing_button"),
                                ) {
                                    Text("Koneksi Host")
                                }
                            }
                        }
                    }
                }

                // Pemberitahuan jelas saat Host tidak tersedia / offline / cert error
                if (isPaired && connState != ClientConnectionState.ONLINE) {
                    item {
                        val isCertError = connState == ClientConnectionState.CERTIFICATE_ERROR
                        PosMawarStatusNotice(
                            title = if (isCertError) {
                                "Peringatan Keamanan Sertifikat Host"
                            } else {
                                "Mode Offline — Host Belum Terjangkau"
                            },
                            message = if (isCertError) {
                                "Sidik jari sertifikat TLS Host tidak cocok. Sinkronisasi dihentikan demi keamanan. Lakukan pairing ulang bersama Ketua."
                            } else {
                                "${syncStatus.connection.safeStatusMessage} Anda tetap dapat bekerja dengan data lokal dan mengirim perubahan saat Host kembali terhubung."
                            },
                            icon = if (isCertError) Icons.Outlined.GppBad else Icons.Outlined.CloudOff,
                            tone = if (isCertError) BadgeTone.ERROR else BadgeTone.WARNING,
                            modifier = Modifier.testTag("kader_offline_notice"),
                        )
                    }
                }

                // A. PENDAFTARAN (hanya ditampilkan jika login & memiliki permission pendaftaran)
                if (isLoggedIn && hasAnyRegistrationPerm) {
                    item {
                        PosMawarGroupTitle("A. Pendaftaran")
                    }
                    if (can(PosMawarPermission.VISITS_REGISTER)) {
                        item {
                            PosMawarMenuRow(
                                title = "Daftarkan Peserta ke Sesi Aktif",
                                subtitle = "Scan QR atau cari peserta untuk membuat nomor kunjungan baru.",
                                icon = Icons.Outlined.HowToReg,
                                onClick = onOpenVisitRegistration,
                                testTag = "kader_menu_visit_registration",
                            )
                        }
                    }
                    if (can(PosMawarPermission.PARTICIPANTS_VIEW)) {
                        item {
                            PosMawarMenuRow(
                                title = "Scan QR Identitas Peserta",
                                subtitle = "Pindai kartu peserta untuk melihat profil dan riwayat kunjungan.",
                                icon = Icons.Outlined.QrCodeScanner,
                                onClick = onOpenQrScanner,
                                testTag = "kader_menu_qr_scanner",
                            )
                        }
                        item {
                            PosMawarMenuRow(
                                title = "Cari & Kelola Data Peserta",
                                subtitle = "Periksa biodata, kategori, dan riwayat kunjungan peserta.",
                                icon = Icons.Outlined.Groups,
                                onClick = onOpenParticipants,
                                testTag = "kader_menu_participants",
                            )
                        }
                    }
                    if (can(PosMawarPermission.FAMILIES_VIEW)) {
                        item {
                            PosMawarMenuRow(
                                title = "Data Keluarga",
                                subtitle = "Periksa dan perbarui hubungan anggota keluarga peserta.",
                                icon = Icons.Outlined.FamilyRestroom,
                                onClick = onOpenFamilies,
                                testTag = "kader_menu_families",
                            )
                        }
                    }
                }

                // B. PELAYANAN POSYANDU (hanya ditampilkan jika login & memiliki permission pelayanan)
                if (isLoggedIn && hasAnyServicePerm) {
                    item {
                        PosMawarGroupTitle("B. Pelayanan Posyandu")
                    }
                    if (can(PosMawarPermission.QUEUES_VIEW)) {
                        item {
                            PosMawarMenuRow(
                                title = "Antrean Pelayanan Sesi",
                                subtitle = "Ambil klaim peserta pada meja Pengukuran, Pemeriksaan, dan Layanan.",
                                icon = Icons.Outlined.Queue,
                                onClick = onOpenQueue,
                                testTag = "kader_menu_queue",
                            )
                        }
                    }
                    if (can(PosMawarPermission.MEASUREMENTS_VIEW) || can(PosMawarPermission.MEASUREMENTS_CREATE)) {
                        item {
                            PosMawarMenuRow(
                                title = "Pengukuran Dasar",
                                subtitle = "Masuk lewat antrean kunjungan untuk mencatat berat, tinggi, LiLA, dan vital.",
                                icon = Icons.Outlined.MonitorWeight,
                                onClick = onOpenQueue,
                                testTag = "kader_menu_measurements",
                            )
                        }
                    }
                    if (can(PosMawarPermission.EXAMINATIONS_VIEW) || can(PosMawarPermission.EXAMINATIONS_CREATE)) {
                        item {
                            PosMawarMenuRow(
                                title = "Pemeriksaan & Catatan",
                                subtitle = "Buka antrean pemeriksaan untuk mencatat keluhan dan pengamatan kader.",
                                icon = Icons.Outlined.HealthAndSafety,
                                onClick = onOpenQueue,
                                testTag = "kader_menu_examinations",
                            )
                        }
                    }
                    if (can(PosMawarPermission.SERVICES_VIEW) || can(PosMawarPermission.SERVICES_CREATE)) {
                        item {
                            PosMawarMenuRow(
                                title = "Meja Layanan & Katalog",
                                subtitle = "Lihat katalog layanan, PMT, dan edukasi sesuai kategori peserta.",
                                icon = Icons.Outlined.MedicalServices,
                                onClick = onOpenServiceCatalog,
                                testTag = "kader_menu_services",
                            )
                        }
                    }
                    if (can(PosMawarPermission.FOLLOWUPS_VIEW) || can(PosMawarPermission.REFERRALS_VIEW)) {
                        item {
                            PosMawarMenuRow(
                                title = "Tindak Lanjut & Rujukan",
                                subtitle = "Pantau tugas kunjungan rumah, jadwal ulang, dan status rujukan.",
                                icon = Icons.AutoMirrored.Outlined.Assignment,
                                onClick = onOpenFollowUpDashboard,
                                testTag = "kader_menu_followups",
                            )
                        }
                    }
                }

                // Pesan jika sudah login namun belum diberi permission pendaftaran/pelayanan
                if (isLoggedIn && !hasAnyRegistrationPerm && !hasAnyServicePerm) {
                    item {
                        PosMawarStatusNotice(
                            title = "Belum Ada Tugas Ditugaskan",
                            message = "Akun Anda belum memiliki hak akses modul Pendaftaran maupun Pelayanan. Hubungi Ketua Posyandu untuk mengatur permission.",
                            icon = Icons.Outlined.Lock,
                            tone = BadgeTone.WARNING,
                        )
                    }
                }

                // C. OFFLINE & SINKRONISASI (tetap dapat diakses saat terpairing untuk memantau antrean lokal)
                item {
                    PosMawarGroupTitle("C. Offline & Sinkronisasi")
                }
                item {
                    PosMawarMenuRow(
                        title = "Status Koneksi & Sinkronisasi",
                        subtitle = "Cek koneksi Host, riwayat sync, dan antrean data offline.",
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
                        subtitle = "Lihat catatan lokal yang menunggu dikirim ke Host saat online.",
                        icon = Icons.Outlined.CloudOff,
                        onClick = onOpenPendingMutations,
                        testTag = "kader_menu_pending_mutations",
                    )
                }
                if (isLoggedIn && can(PosMawarPermission.CONFLICTS_VIEW)) {
                    item {
                        PosMawarMenuRow(
                            title = "Konflik Sinkronisasi",
                            subtitle = "Pantau perbedaan versi data antara perangkat Client dan Host.",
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

@Composable
private fun WorkflowStepRow(
    number: String,
    title: String,
    subtitle: String,
    completed: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = androidx.compose.foundation.shape.CircleShape,
            color = if (completed) PosMawarSuccessGreen.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(28.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (completed) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = PosMawarSuccessGreen,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Text(
                        text = number,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = PosMawarPrimaryBlue,
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (completed) Color(0xFF13684B) else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
