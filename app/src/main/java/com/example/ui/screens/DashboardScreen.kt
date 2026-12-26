package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Elderly
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PregnantWoman
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.PosMawarPermission
import com.example.core.model.DashboardMenuItem
import com.example.core.model.DeviceMode
import com.example.core.model.MenuId
import com.example.core.model.ParticipantCategory
import com.example.core.model.ParticipantSummaryItem
import com.example.core.model.UserRole
import com.example.core.pairing.ClientPairingUiSnapshot
import com.example.core.pairing.PairingDeviceStatus
import com.example.core.session.SessionDetailSummary
import com.example.core.sync.SyncStatusSnapshot
import com.example.ui.components.BadgeTone
import com.example.ui.components.DemoNoticeBanner
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarEmblem
import com.example.ui.components.SectionHeaderRow
import com.example.ui.components.SyncStatusBannerCard
import com.example.ui.viewmodel.PosMawarUiState
import com.example.ui.theme.PosMawarThemeTokens

@Composable
fun DashboardScreen(
    uiState: PosMawarUiState,
    clientPairingState: ClientPairingUiSnapshot? = null,
    activeUserSession: ActiveUserSessionSnapshot? = null,
    activeOpenSession: SessionDetailSummary? = null,
    needsInitialKetuaSetup: Boolean = false,
    onOpenModeSelection: () -> Unit,
    onOpenPosyanduInfo: () -> Unit,
    onOpenMenuPreview: (MenuId) -> Unit,
    onSelectPreviewRole: (UserRole) -> Unit,
    onOpenHostServer: () -> Unit = {},
    onOpenClientPairing: () -> Unit = {},
    onOpenUserLogin: () -> Unit = {},
    onOpenUserProfile: () -> Unit = {},
    onOpenUserManagement: () -> Unit = {},
    onOpenSessions: () -> Unit = {},
    onOpenFollowUps: () -> Unit = {},
    onOpenActiveSessionOperationalSummary: (String) -> Unit = {},
    syncStatus: SyncStatusSnapshot? = null,
    onCheckSyncConnection: () -> Unit = {},
    onOpenSyncStatus: () -> Unit = {},
    onOpenPendingMutations: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val isWideScreen = maxWidth >= 600.dp

        LazyColumn(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item {
                IdentityAndStatusCard(
                    uiState = uiState,
                    clientPairingState = clientPairingState,
                    activeUserSession = activeUserSession,
                    activeOpenSession = activeOpenSession,
                    needsInitialKetuaSetup = needsInitialKetuaSetup,
                    onOpenModeSelection = onOpenModeSelection,
                    onOpenHostServer = onOpenHostServer,
                    onOpenClientPairing = onOpenClientPairing,
                    onOpenUserLogin = onOpenUserLogin,
                    onOpenUserProfile = onOpenUserProfile,
                    onOpenUserManagement = onOpenUserManagement,
                    onOpenSessions = onOpenSessions,
                    onOpenFollowUps = onOpenFollowUps,
                    onOpenActiveSessionOperationalSummary = onOpenActiveSessionOperationalSummary,
                    onOpenPosyanduInfo = onOpenPosyanduInfo,
                    onSelectPreviewRole = onSelectPreviewRole,
                )
            }

            if (syncStatus != null) {
                item {
                    SyncStatusBannerCard(
                        syncStatus = syncStatus,
                        deviceMode = uiState.selectedDeviceMode,
                        onCheckConnection = onCheckSyncConnection,
                        onOpenSyncStatus = onOpenSyncStatus,
                        onOpenPendingMutations = onOpenPendingMutations,
                    )
                }
            }

            item {
                DemoNoticeBanner(
                    title = "Tahap 8A Aktif (Fondasi Sinkronisasi Offline Client)",
                    message = "Status koneksi Host HTTPS ter-pinning, antrean mutasi lokal terenkripsi, retry terkontrol, serta seluruh alur pelayanan Posyandu aktif.",
                )
            }

            item {
                ParticipantSummarySection(
                    summaries = uiState.participantSummaries,
                    totalDemoCount = uiState.totalDemoParticipants,
                )
            }

            item {
                MenuGridSection(
                    menus = uiState.dashboardMenus,
                    columns = if (isWideScreen) 3 else 2,
                    onMenuClick = onOpenMenuPreview,
                )
            }

            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun IdentityAndStatusCard(
    uiState: PosMawarUiState,
    clientPairingState: ClientPairingUiSnapshot?,
    activeUserSession: ActiveUserSessionSnapshot?,
    activeOpenSession: SessionDetailSummary?,
    needsInitialKetuaSetup: Boolean,
    onOpenModeSelection: () -> Unit,
    onOpenHostServer: () -> Unit,
    onOpenClientPairing: () -> Unit,
    onOpenUserLogin: () -> Unit,
    onOpenUserProfile: () -> Unit,
    onOpenUserManagement: () -> Unit,
    onOpenSessions: () -> Unit,
    onOpenFollowUps: () -> Unit,
    onOpenActiveSessionOperationalSummary: (String) -> Unit,
    onOpenPosyanduInfo: () -> Unit,
    onSelectPreviewRole: (UserRole) -> Unit,
) {
    val modeBadgeTone = when (uiState.selectedDeviceMode) {
        DeviceMode.UNCONFIGURED -> BadgeTone.NEUTRAL
        DeviceMode.HOST -> BadgeTone.PRIMARY
        DeviceMode.CLIENT -> BadgeTone.ROSE
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PosMawarEmblem(size = 52.dp)
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = uiState.profile.appName,
                            style = MaterialTheme.typography.labelLarge,
                            color = PosMawarThemeTokens.semantic.primaryText,
                        )
                        PosMawarBadge(text = "TAHAP 7A", tone = BadgeTone.PRIMARY)
                    }
                    Text(
                        text = uiState.profile.institutionName,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = uiState.profile.regionName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = if (uiState.selectedDeviceMode == DeviceMode.UNCONFIGURED) {
                                    Icons.Outlined.WifiOff
                                } else {
                                    Icons.Outlined.Wifi
                                },
                                contentDescription = null,
                                tint = if (uiState.selectedDeviceMode == DeviceMode.UNCONFIGURED) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Status Koneksi Perangkat",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = uiState.connectionStatus.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Peran Perangkat (Host / Client)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            PosMawarBadge(
                                text = uiState.selectedDeviceMode.shortBadge,
                                tone = modeBadgeTone,
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenModeSelection,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("dashboard_mode_button"),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SwapHoriz,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "Atur Mode")
                        }
                    }

                    val serverSnap = uiState.hostServerStatus
                    if (uiState.selectedDeviceMode == DeviceMode.HOST || serverSnap?.isRunning == true) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Server HTTPS Lokal Host",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = when {
                                        serverSnap?.isRunning == true ->
                                            "Aktif • ${serverSnap.baseUrl() ?: "Port ${serverSnap.port}"}"
                                        serverSnap != null ->
                                            "${serverSnap.state.label} • ${serverSnap.networkState.statusSummary}"
                                        else -> "Siap Dijalankan"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = onOpenHostServer,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("dashboard_host_server_button"),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text(text = "Kelola Server")
                            }
                        }
                    }

                    if (uiState.selectedDeviceMode == DeviceMode.CLIENT || clientPairingState?.isPaired == true) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Koneksi Pairing Client",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = when (clientPairingState?.pairingStatus) {
                                        PairingDeviceStatus.ACTIVE ->
                                            "Terhubung • ${clientPairingState.hostName ?: "Host PosMawar"}"
                                        PairingDeviceStatus.PENDING -> "Menunggu persetujuan Host"
                                        PairingDeviceStatus.REVOKED -> "Akses dicabut oleh Host"
                                        else -> "Belum terhubung ke Host"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = onOpenClientPairing,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("dashboard_client_pairing_button"),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text(text = "Pairing QR")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Akun Pengguna Aktif",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = when {
                                        activeUserSession != null ->
                                            "${activeUserSession.fullName} • ${activeUserSession.roleDisplayName}"
                                        needsInitialKetuaSetup && uiState.selectedDeviceMode != DeviceMode.CLIENT ->
                                            "Belum dibuat — Atur Ketua Posyandu"
                                        else -> "Belum Login Kader"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    if (activeUserSession != null) onOpenUserProfile() else onOpenUserLogin()
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("dashboard_user_auth_button"),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text(
                                    text = when {
                                        activeUserSession != null -> "Profil"
                                        needsInitialKetuaSetup && uiState.selectedDeviceMode != DeviceMode.CLIENT -> "Atur Ketua"
                                        else -> "Masuk"
                                    },
                                )
                            }
                            if (activeUserSession?.hasPermission(PosMawarPermission.USERS_VIEW) == true) {
                                OutlinedButton(
                                    onClick = onOpenUserManagement,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("dashboard_user_management_button"),
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Text(text = "Kader")
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.EventAvailable,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Status Sesi Posyandu (Tahap 7B-1)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = if (activeOpenSession != null) {
                                        "OPEN • ${activeOpenSession.session.title} (${activeOpenSession.session.sessionDate})"
                                    } else {
                                        "Belum ada sesi yang sedang dibuka"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onOpenSessions,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("dashboard_sessions_button"),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Text(text = "Sesi Posyandu")
                        }
                    }

                    if (activeOpenSession != null &&
                        activeUserSession?.hasPermission(PosMawarPermission.SESSIONS_VIEW_OPERATIONAL_SUMMARY) == true
                    ) {
                        OutlinedButton(
                            onClick = { onOpenActiveSessionOperationalSummary(activeOpenSession.session.sessionId) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("dashboard_active_session_op_summary_button"),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Assessment,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "Rekap Operasional Sesi Aktif")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AssignmentTurnedIn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Tindak Lanjut & Rujukan (Tahap 7B-5)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "Pantau tugas aktif, kunjungan rumah, & rujukan",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onOpenFollowUps,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("dashboard_followups_button"),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Text(text = "Tindak Lanjut")
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Pratinjau Peran Pengguna (DEMO)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onOpenPosyanduInfo,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("dashboard_info_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "Info Posyandu",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    UserRole.entries.forEach { role ->
                        val selected = uiState.previewRole == role
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectPreviewRole(role) },
                            label = { Text(role.title) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            modifier = Modifier.testTag("role_chip_${role.name.lowercase()}"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParticipantSummarySection(
    summaries: List<ParticipantSummaryItem>,
    totalDemoCount: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeaderRow(
            title = "Ringkasan Jumlah Peserta",
            subtitle = "5 kelompok sasaran Posyandu Mawar Indah (data SQLite lokal)",
            badgeText = "TOTAL • $totalDemoCount",
            badgeTone = BadgeTone.PRIMARY,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            summaries.forEach { item ->
                ParticipantSummaryCard(item = item)
            }
        }
    }
}

@Composable
private fun ParticipantSummaryCard(
    item: ParticipantSummaryItem,
) {
    val icon = when (item.category) {
        ParticipantCategory.IBU_HAMIL -> Icons.Outlined.PregnantWoman
        ParticipantCategory.IBU_NIFAS_MENYUSUI -> Icons.Outlined.FavoriteBorder
        ParticipantCategory.BAYI -> Icons.Outlined.ChildCare
        ParticipantCategory.BALITA -> Icons.Outlined.ChildCare
        ParticipantCategory.LANSIA -> Icons.Outlined.Elderly
    }
    val isRoseAccent = item.category == ParticipantCategory.IBU_HAMIL ||
        item.category == ParticipantCategory.IBU_NIFAS_MENYUSUI

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier.width(142.dp),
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
                Surface(
                    shape = CircleShape,
                    color = if (isRoseAccent) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = item.category.title,
                            tint = if (isRoseAccent) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                PosMawarBadge(text = "DEMO", tone = BadgeTone.DEMO)
            }

            Text(
                text = "${item.demoCount}",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Text(
                text = item.category.shortLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MenuGridSection(
    menus: List<DashboardMenuItem>,
    columns: Int,
    onMenuClick: (MenuId) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeaderRow(
            title = "Menu Utama PosMawar",
            subtitle = "Ketuk setiap menu untuk membuka fitur & status kesiapan modul",
            badgeText = "6 MODUL",
            badgeTone = BadgeTone.PRIMARY,
        )

        val rows = menus.chunked(columns)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowItems.forEach { menu ->
                        MenuFeatureCard(
                            item = menu,
                            onClick = { onMenuClick(menu.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MenuFeatureCard(
    item: DashboardMenuItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val icon: ImageVector = when (item.id) {
        MenuId.PESERTA -> Icons.Outlined.Groups
        MenuId.PELAYANAN -> Icons.Outlined.MedicalServices
        MenuId.ANTREAN -> Icons.Outlined.ConfirmationNumber
        MenuId.LAPORAN -> Icons.Outlined.Assessment
        MenuId.MANAJEMEN_DATA -> Icons.Outlined.Storage
        MenuId.PENGATURAN -> Icons.Outlined.Settings
    }

    val useRoseAccent = item.id == MenuId.PELAYANAN || item.id == MenuId.MANAJEMEN_DATA

    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("menu_${item.id.routeArg}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (useRoseAccent) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = item.title,
                            tint = if (useRoseAccent) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                val badgeText = when {
                    item.statusBadge.contains("AKTIF") -> "AKTIF"
                    item.statusBadge.contains("DEMO") -> "DEMO"
                    else -> "TAHAP 4+"
                }
                val badgeTone = when {
                    item.statusBadge.contains("AKTIF") -> BadgeTone.SUCCESS
                    item.statusBadge.contains("DEMO") -> BadgeTone.DEMO
                    else -> BadgeTone.NEUTRAL
                }
                PosMawarBadge(
                    text = badgeText,
                    tone = badgeTone,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.shortDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
