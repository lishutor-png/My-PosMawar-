package com.example.ui.screens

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import com.example.core.auth.PosMawarRbacEngine
import com.example.core.auth.RoleWithPermissionsSummary
import com.example.data.local.host.entity.AuditLogEntity
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SectionHeaderRow
import com.example.ui.viewmodel.UserAuthViewModel
import com.example.ui.theme.PosMawarThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoleManagementScreen(
    viewModel: UserAuthViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val canManageRoles = state.hasPermission(PosMawarPermission.ROLES_MANAGE)

    var editingRole by remember { mutableStateOf<RoleWithPermissionsSummary?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    if (showCreateDialog) {
        var newCode by remember { mutableStateOf("") }
        var newName by remember { mutableStateOf("") }
        var newDesc by remember { mutableStateOf("") }
        var selectedPerms by remember {
            mutableStateOf(
                setOf(
                    PosMawarPermission.PARTICIPANTS_VIEW.code,
                    PosMawarPermission.FAMILIES_VIEW.code,
                    PosMawarPermission.SESSIONS_VIEW.code,
                ),
            )
        }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Buat Peran Khusus Baru") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newCode,
                        onValueChange = { newCode = it },
                        label = { Text("Kode Peran (mis. KADER_GIZI)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Nama Tampilan Peran") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newDesc,
                        onValueChange = { newDesc = it },
                        label = { Text("Deskripsi Singkat") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Pilih Hak Akses:", style = MaterialTheme.typography.labelLarge)
                    PosMawarPermission.entries.forEach { perm ->
                        val checked = selectedPerms.contains(perm.code)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selectedPerms = if (isChecked) {
                                        selectedPerms + perm.code
                                    } else {
                                        selectedPerms - perm.code
                                    }
                                },
                            )
                            Text(perm.label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.createCustomRole(newCode, newName, newDesc, selectedPerms) {
                            showCreateDialog = false
                        }
                    },
                    enabled = newCode.trim().length >= 3 && newName.trim().length >= 2,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Buat Peran")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Batal")
                }
            },
        )
    }

    editingRole?.let { targetRole ->
        var selectedPerms by remember(targetRole.role.roleCode) {
            mutableStateOf(targetRole.permissionCodes)
        }
        AlertDialog(
            onDismissRequest = { editingRole = null },
            title = { Text("Atur Izin: ${targetRole.role.displayName}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Perubahan berlaku langsung pada permintaan berikutnya tanpa perlu restart.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PosMawarPermission.entries.forEach { perm ->
                        val checked = selectedPerms.contains(perm.code)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selectedPerms = if (isChecked) {
                                        selectedPerms + perm.code
                                    } else {
                                        selectedPerms - perm.code
                                    }
                                },
                            )
                            Column {
                                Text(perm.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Text(perm.code, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateRolePermissions(
                            roleCode = targetRole.role.roleCode,
                            permissionCodes = selectedPerms,
                        ) {
                            editingRole = null
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Simpan Izin")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingRole = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Batal")
                }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Manajemen Peran & RBAC", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("role_mgmt_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        floatingActionButton = {
            if (canManageRoles) {
                FloatingActionButton(
                    onClick = { showCreateDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("role_mgmt_add_fab"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Buat Peran Khusus")
                }
            }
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
                    .widthIn(max = 780.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = "Daftar Peran PosMawar",
                        subtitle = "6 peran bawaan terlindungi + peran khusus Posyandu",
                        badgeText = "${state.roles.size} PERAN",
                        badgeTone = BadgeTone.PRIMARY,
                    )
                }

                state.errorMessage?.let { err ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
                state.statusMessage?.let { msg ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                        }
                    }
                }

                items(state.roles, key = { it.role.roleCode }) { roleItem ->
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("role_card_${roleItem.role.roleCode}"),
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = roleItem.role.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "${roleItem.role.roleCode} • ${roleItem.permissionCodes.size} hak akses • ${roleItem.assignedUserCount} akun",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                PosMawarBadge(
                                    text = if (roleItem.role.isSystemRole) "SISTEM" else "KHUSUS",
                                    tone = if (roleItem.role.isSystemRole) BadgeTone.PRIMARY else BadgeTone.NEUTRAL,
                                )
                            }
                            Text(
                                text = roleItem.role.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (canManageRoles) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { editingRole = roleItem },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("role_edit_perms_${roleItem.role.roleCode}"),
                                    ) {
                                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Atur Hak Akses")
                                    }
                                    if (!roleItem.role.isSystemRole) {
                                        OutlinedButton(
                                            onClick = { viewModel.deleteCustomRole(roleItem.role.roleCode) },
                                            enabled = roleItem.assignedUserCount == 0,
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error,
                                            ),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("role_delete_${roleItem.role.roleCode}"),
                                        ) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus Peran")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(72.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserPermissionOverrideScreen(
    viewModel: UserAuthViewModel,
    userId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val userSummary = remember(state.users, userId) {
        state.users.firstOrNull { it.user.userId == userId }
    }
    val overrideMap = remember(userSummary?.userOverrides) {
        userSummary?.userOverrides?.associateBy { it.permissionCode }.orEmpty()
    }
    val groupedPermissions = remember { PosMawarPermission.entries.groupBy { it.groupTitle } }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Hak Akses Khusus Pengguna", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("user_perm_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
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
            if (userSummary == null) {
                Text("Akun tidak ditemukan.", modifier = Modifier.padding(24.dp))
                return@Box
            }

            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 780.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = userSummary.user.fullName,
                        subtitle = "Peran dasar: ${userSummary.roleDisplayName} • Izin efektif: ${userSummary.effectivePermissions.size}",
                        badgeText = "OVERRIDE",
                        badgeTone = BadgeTone.PRIMARY,
                    )
                }

                state.errorMessage?.let { err ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                groupedPermissions.forEach { (group, perms) ->
                    item(key = "group_$group") {
                        Text(
                            text = group,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = PosMawarThemeTokens.semantic.primaryText,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    items(perms, key = { it.code }) { perm ->
                        val activeOverride = overrideMap[perm.code]?.effect
                        val isEffectivelyAllowed = userSummary.effectivePermissions.contains(perm.code)
                        Card(
                            shape = MaterialTheme.shapes.small,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(perm.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                        Text(perm.code, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    PosMawarBadge(
                                        text = if (isEffectivelyAllowed) "DIIZINKAN" else "DITOLAK",
                                        tone = if (isEffectivelyAllowed) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(
                                        selected = activeOverride == null,
                                        onClick = {
                                            viewModel.setUserPermissionOverride(userSummary.user.userId, perm.code, null)
                                        },
                                        label = { Text("Ikut Peran") },
                                    )
                                    FilterChip(
                                        selected = activeOverride == PosMawarRbacEngine.EFFECT_ALLOW,
                                        onClick = {
                                            viewModel.setUserPermissionOverride(
                                                userSummary.user.userId,
                                                perm.code,
                                                PosMawarRbacEngine.EFFECT_ALLOW,
                                            )
                                        },
                                        label = { Text("Izinkan Khusus") },
                                    )
                                    FilterChip(
                                        selected = activeOverride == PosMawarRbacEngine.EFFECT_DENY,
                                        onClick = {
                                            viewModel.setUserPermissionOverride(
                                                userSummary.user.userId,
                                                perm.code,
                                                PosMawarRbacEngine.EFFECT_DENY,
                                            )
                                        },
                                        label = { Text("Larang Khusus") },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserAuditHistoryScreen(
    viewModel: UserAuthViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Riwayat Aktivitas & Audit", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("user_audit_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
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
                    .widthIn(max = 780.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    SectionHeaderRow(
                        title = "Log Keamanan Akun & RBAC",
                        subtitle = "Login, kegagalan otentikasi, perubahan peran, reset PIN, & akses ditolak (tanpa PIN plaintext)",
                        badgeText = "${state.securityAuditLogs.size} LOG",
                        badgeTone = BadgeTone.PRIMARY,
                    )
                }

                if (state.securityAuditLogs.isEmpty()) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Belum ada catatan aktivitas pengguna atau akses Anda tidak memiliki izin audit.view.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                } else {
                    items(state.securityAuditLogs, key = { it.auditId }) { log ->
                        AuditLogRowCard(log = log)
                    }
                }
            }
        }
    }
}

@Composable
internal fun AuditLogRowCard(log: AuditLogEntity) {
    val isWarning = log.action.contains("FAILED") ||
        log.action.contains("DENIED") ||
        log.action.contains("DEACTIVATED") ||
        log.action.contains("REVOKED")
    Card(
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (isWarning) MaterialTheme.colorScheme.error.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PosMawarBadge(
                    text = log.action,
                    tone = if (isWarning) BadgeTone.ROSE else BadgeTone.PRIMARY,
                )
                Text(
                    text = formatDateMillis(log.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = log.summary,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = "User: ${log.actorUserId ?: "-"} • Perangkat: ${log.actorDeviceId ?: "-"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
