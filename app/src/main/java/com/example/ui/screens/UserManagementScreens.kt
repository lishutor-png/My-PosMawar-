package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.UserAccountSummary
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SectionHeaderRow
import com.example.ui.viewmodel.UserAuthViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserListScreen(
    viewModel: UserAuthViewModel,
    onAddUser: () -> Unit,
    onOpenUserDetail: (String) -> Unit,
    onOpenRoles: () -> Unit,
    onOpenAuditLogs: () -> Unit,
    onOpenLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var searchQuery by remember { mutableStateOf("") }
    var selectedRoleFilter by remember { mutableStateOf<String?>(null) }

    val canManageUsers = state.hasPermission(PosMawarPermission.USERS_MANAGE)
    val canViewUsers = state.hasPermission(PosMawarPermission.USERS_VIEW)
    val canManageRoles = state.hasPermission(PosMawarPermission.ROLES_MANAGE)
    val canViewAudit = state.hasPermission(PosMawarPermission.AUDIT_VIEW)

    val filteredUsers = remember(state.users, searchQuery, selectedRoleFilter) {
        state.users.filter { item ->
            val q = searchQuery.trim()
            val matchQuery = q.isEmpty() ||
                item.user.fullName.contains(q, ignoreCase = true) ||
                item.user.username.contains(q, ignoreCase = true) ||
                (item.user.nickname?.contains(q, ignoreCase = true) == true)
            val matchRole = selectedRoleFilter == null || item.user.roleCode == selectedRoleFilter
            matchQuery && matchRole
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Manajemen Pengguna", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("user_list_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    if (canManageRoles) {
                        IconButton(onClick = onOpenRoles, modifier = Modifier.testTag("user_list_roles_button")) {
                            Icon(Icons.Outlined.Shield, contentDescription = "Manajemen Peran")
                        }
                    }
                    if (canViewAudit) {
                        IconButton(onClick = onOpenAuditLogs, modifier = Modifier.testTag("user_list_audit_button")) {
                            Icon(Icons.Outlined.History, contentDescription = "Riwayat Aktivitas Pengguna")
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        floatingActionButton = {
            if (canManageUsers) {
                FloatingActionButton(
                    onClick = {
                        viewModel.clearMessages()
                        onAddUser()
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("user_list_add_fab"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Tambah Pengguna Baru")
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
                if (state.activeSession == null || !canViewUsers) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = if (state.activeSession == null) {
                                        "Belum Ada Pengguna yang Masuk"
                                    } else {
                                        "Akses Terbatas (${state.activeSession?.roleDisplayName})"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (state.activeSession == null) {
                                        "Masuk sebagai Ketua Posyandu atau Admin untuk melihat dan mengelola daftar kader."
                                    } else {
                                        "Peran akun Anda tidak memiliki izin melihat daftar akun pengguna (users.view)."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(
                                    onClick = onOpenLogin,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("user_list_login_cta"),
                                ) {
                                    Text(if (state.activeSession == null) "Masuk Akun Kader" else "Ganti Akun")
                                }
                            }
                        }
                    }
                    return@LazyColumn
                }

                item {
                    SectionHeaderRow(
                        title = "Daftar Kader & Pengelola",
                        subtitle = "Akun terpisah dari perangkat • Masuk sebagai ${state.activeSession?.fullName}",
                        badgeText = "${filteredUsers.size} AKUN",
                        badgeTone = BadgeTone.PRIMARY,
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (canManageRoles) {
                            OutlinedButton(
                                onClick = onOpenRoles,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("user_list_open_roles_card_btn"),
                            ) {
                                Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Peran & Izin")
                            }
                        }
                        if (canViewAudit) {
                            OutlinedButton(
                                onClick = onOpenAuditLogs,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("user_list_open_audit_card_btn"),
                            ) {
                                Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Riwayat Audit")
                            }
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        label = { Text("Cari nama atau username kader") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("user_list_search_input"),
                    )
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedRoleFilter == null,
                            onClick = { selectedRoleFilter = null },
                            label = { Text("Semua Peran") },
                        )
                        state.roles.forEach { roleItem ->
                            FilterChip(
                                selected = selectedRoleFilter == roleItem.role.roleCode,
                                onClick = { selectedRoleFilter = roleItem.role.roleCode },
                                label = { Text(roleItem.role.displayName) },
                            )
                        }
                    }
                }

                items(filteredUsers, key = { it.user.userId }) { summary ->
                    UserSummaryCard(
                        summary = summary,
                        onClick = { onOpenUserDetail(summary.user.userId) },
                    )
                }

                item { Spacer(modifier = Modifier.height(72.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UserSummaryCard(
    summary: UserAccountSummary,
    onClick: () -> Unit,
) {
    val u = summary.user
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("user_card_${u.username}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = u.fullName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "@${u.username}" + (u.nickname?.let { " • $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PosMawarBadge(
                    text = if (u.isActive) "AKTIF" else "NONAKTIF",
                    tone = if (u.isActive) BadgeTone.SUCCESS else BadgeTone.ROSE,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PosMawarBadge(text = summary.roleDisplayName, tone = BadgeTone.PRIMARY)
                Text(
                    text = "${summary.effectivePermissions.size} izin • ${summary.activeSessionCount} sesi aktif",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserFormScreen(
    viewModel: UserAuthViewModel,
    editingUserId: String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val editingSummary = remember(state.users, editingUserId) {
        state.users.firstOrNull { it.user.userId == editingUserId }
    }
    val actorHierarchy = state.activeSession?.hierarchyLevel ?: 0
    val actorIsKetua = state.activeSession?.roleCode == PosMawarRoleCatalog.ROLE_KETUA_POSYANDU

    val assignableRoles = remember(state.roles, actorHierarchy, actorIsKetua) {
        state.roles.filter { roleItem ->
            actorIsKetua || (roleItem.role.roleCode != PosMawarRoleCatalog.ROLE_KETUA_POSYANDU &&
                roleItem.role.hierarchyLevel < actorHierarchy)
        }
    }

    var username by remember(editingSummary?.user?.userId) {
        mutableStateOf(editingSummary?.user?.username.orEmpty())
    }
    var fullName by remember(editingSummary?.user?.userId) {
        mutableStateOf(editingSummary?.user?.fullName.orEmpty())
    }
    var nickname by remember(editingSummary?.user?.userId) {
        mutableStateOf(editingSummary?.user?.nickname.orEmpty())
    }
    var phoneNumber by remember(editingSummary?.user?.userId) {
        mutableStateOf(editingSummary?.user?.phoneNumber.orEmpty())
    }
    var selectedRoleCode by remember(editingSummary?.user?.userId, assignableRoles) {
        mutableStateOf(
            editingSummary?.user?.roleCode
                ?: assignableRoles.firstOrNull()?.role?.roleCode
                ?: PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
        )
    }
    var initialPin by remember { mutableStateOf("") }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = if (editingUserId == null) "Tambah Akun Pengguna" else "Ubah Data Pengguna",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("user_form_back_button")) {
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
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.errorMessage?.let { err ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { if (editingUserId == null) username = it },
                        enabled = editingUserId == null,
                        label = { Text("Username Kader (bukan NIK)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("user_form_username_input"),
                    )
                }

                item {
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it },
                        label = { Text("Nama Lengkap") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("user_form_fullname_input"),
                    )
                }

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = nickname,
                            onValueChange = { nickname = it },
                            label = { Text("Nama Panggilan") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = phoneNumber,
                            onValueChange = { phoneNumber = it },
                            label = { Text("Nomor HP (Opsional)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                item {
                    Text(
                        text = "Pilih Peran Pengguna",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        assignableRoles.forEach { roleItem ->
                            val selected = selectedRoleCode == roleItem.role.roleCode
                            Card(
                                onClick = { selectedRoleCode = roleItem.role.roleCode },
                                shape = MaterialTheme.shapes.small,
                                colors = CardDefaults.cardColors(
                                    containerColor = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("user_form_role_${roleItem.role.roleCode}"),
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = roleItem.role.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "${roleItem.permissionCodes.size} izin bawaan • ${roleItem.role.description}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                if (editingUserId == null) {
                    item {
                        OutlinedTextField(
                            value = initialPin,
                            onValueChange = { initialPin = it.filter(Char::isDigit).take(12) },
                            label = { Text("PIN Awal (6–12 digit angka)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("user_form_pin_input"),
                        )
                    }
                }

                item {
                    Button(
                        onClick = {
                            viewModel.saveUser(
                                editingUserId = editingUserId,
                                username = username,
                                fullName = fullName,
                                nickname = nickname,
                                phoneNumber = phoneNumber,
                                roleCode = selectedRoleCode,
                                initialPin = initialPin,
                                onSuccess = onBack,
                            )
                        },
                        enabled = !state.isLoading &&
                            username.trim().length >= 3 &&
                            fullName.trim().length >= 2 &&
                            (editingUserId != null || initialPin.length >= 6),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("user_form_save_button"),
                    ) {
                        Text(if (editingUserId == null) "Simpan Akun Baru" else "Simpan Perubahan")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserDetailScreen(
    viewModel: UserAuthViewModel,
    userId: String,
    onEditUser: (String) -> Unit,
    onOpenPermissionOverrides: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val detail = remember(state.users, userId) {
        state.users.firstOrNull { it.user.userId == userId }
    }
    LaunchedEffect(userId) {
        viewModel.observeLogsForUser(userId)
    }

    var showResetPinDialog by remember { mutableStateOf(false) }
    var newPinInput by remember { mutableStateOf("") }

    if (showResetPinDialog && detail != null) {
        AlertDialog(
            onDismissRequest = { showResetPinDialog = false },
            title = { Text("Reset PIN ${detail.user.fullName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sesi login aktif pengguna ini di perangkat mana pun akan langsung dicabut.")
                    OutlinedTextField(
                        value = newPinInput,
                        onValueChange = { newPinInput = it.filter(Char::isDigit).take(12) },
                        label = { Text("PIN Baru (6–12 digit)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reset_pin_dialog_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.resetUserPin(detail.user.userId, newPinInput) {
                            newPinInput = ""
                            showResetPinDialog = false
                        }
                    },
                    enabled = newPinInput.length >= 6,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Reset PIN")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetPinDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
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
                title = { Text("Detail Pengguna", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("user_detail_back_button")) {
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
            if (detail == null) {
                Text(
                    text = "Data pengguna tidak ditemukan.",
                    modifier = Modifier.padding(24.dp),
                )
                return@Box
            }

            val canManageUsers = state.hasPermission(PosMawarPermission.USERS_MANAGE)
            val canManageRoles = state.hasPermission(PosMawarPermission.ROLES_MANAGE)
            val actorIsKetua = state.activeSession?.roleCode == PosMawarRoleCatalog.ROLE_KETUA_POSYANDU
            val canEditTarget = canManageUsers &&
                (actorIsKetua || detail.hierarchyLevel < (state.activeSession?.hierarchyLevel ?: 0))

            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.errorMessage?.let { err ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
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
                                    text = detail.user.fullName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                PosMawarBadge(
                                    text = if (detail.user.isActive) "AKTIF" else "NONAKTIF",
                                    tone = if (detail.user.isActive) BadgeTone.SUCCESS else BadgeTone.ROSE,
                                )
                            }
                            Text("Username: @${detail.user.username}")
                            Text("Nama Panggilan: ${detail.user.nickname ?: "-"}")
                            Text("No. HP: ${detail.user.phoneNumber ?: "-"}")
                            Text("Peran: ${detail.roleDisplayName}")
                            Text("Sesi Login Aktif: ${detail.activeSessionCount} perangkat")
                            Text("Terakhir Aktif: ${formatDateMillis(detail.user.lastActiveAt)}")

                            if (canEditTarget) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = { onEditUser(detail.user.userId) },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("user_detail_edit_button"),
                                    ) {
                                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Ubah Identitas & Peran",
                                            softWrap = true,
                                            maxLines = 2,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { showResetPinDialog = true },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("user_detail_reset_pin_button"),
                                    ) {
                                        Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Reset PIN",
                                            softWrap = true,
                                            maxLines = 2,
                                        )
                                    }
                                    if (canManageRoles) {
                                        OutlinedButton(
                                            onClick = { onOpenPermissionOverrides(detail.user.userId) },
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("user_detail_permissions_button"),
                                        ) {
                                            Icon(Icons.Outlined.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Hak Khusus",
                                                softWrap = true,
                                                maxLines = 2,
                                            )
                                        }
                                    }
                                    Button(
                                        onClick = {
                                            viewModel.toggleUserActiveStatus(
                                                targetUserId = detail.user.userId,
                                                nextActive = !detail.user.isActive,
                                            )
                                        },
                                        colors = if (detail.user.isActive) {
                                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                                        } else {
                                            ButtonDefaults.buttonColors()
                                        },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("user_detail_toggle_active_button"),
                                    ) {
                                        Text(
                                            text = if (detail.user.isActive) "Nonaktifkan Akun" else "Aktifkan Akun",
                                            softWrap = true,
                                            maxLines = 2,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    SectionHeaderRow(
                        title = "Hak Akses Efektif (${detail.effectivePermissions.size})",
                        subtitle = "Gabungan hak peran + override khusus akun (default-deny)",
                        badgeText = detail.user.roleCode,
                        badgeTone = BadgeTone.PRIMARY,
                    )
                }

                item {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (detail.effectivePermissions.isEmpty()) {
                                Text("Tidak memiliki izin aktif.", style = MaterialTheme.typography.bodySmall)
                            } else {
                                detail.effectivePermissions.sorted().forEach { code ->
                                    val label = PosMawarPermission.fromCode(code)?.label ?: code
                                    Text("• $label ($code)", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }

                item {
                    SectionHeaderRow(
                        title = "Riwayat Aktivitas Akun",
                        subtitle = "Log login, perubahan peran, reset PIN, dan akses",
                        badgeText = "${state.selectedUserLogs.size}",
                        badgeTone = BadgeTone.NEUTRAL,
                    )
                }

                items(state.selectedUserLogs, key = { it.auditId }) { log ->
                    AuditLogRowCard(log = log)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserProfileScreen(
    viewModel: UserAuthViewModel,
    onOpenLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val session = state.activeSession

    var showChangePinDialog by remember { mutableStateOf(false) }
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }

    var editFullName by remember(session?.userId) { mutableStateOf(session?.fullName.orEmpty()) }
    var editNickname by remember(session?.userId) { mutableStateOf(session?.nickname.orEmpty()) }
    var editPhone by remember(session?.userId) { mutableStateOf(session?.phoneNumber.orEmpty()) }

    if (showChangePinDialog) {
        AlertDialog(
            onDismissRequest = { showChangePinDialog = false },
            title = { Text("Ubah PIN Akun Sendiri") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = { currentPin = it.filter(Char::isDigit).take(12) },
                        label = { Text("PIN Lama") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it.filter(Char::isDigit).take(12) },
                        label = { Text("PIN Baru (6–12 digit)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.changeOwnPin(currentPin, newPin) {
                            currentPin = ""
                            newPin = ""
                            showChangePinDialog = false
                        }
                    },
                    enabled = currentPin.length >= 6 && newPin.length >= 6,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Simpan PIN")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showChangePinDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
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
                title = { Text("Profil Akun Kader", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("user_profile_back_button")) {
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
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (session == null) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text("Belum ada akun yang masuk di perangkat ini.")
                                Button(
                                    onClick = onOpenLogin,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Masuk Sekarang")
                                }
                            }
                        }
                    }
                    return@LazyColumn
                }

                state.statusMessage?.let { msg ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(msg, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                state.errorMessage?.let { err ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                err,
                                modifier = Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }

                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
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
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Outlined.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(session.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                }
                                PosMawarBadge(text = session.roleDisplayName, tone = BadgeTone.PRIMARY)
                            }
                            Text("Username: @${session.username}", style = MaterialTheme.typography.bodySmall)
                            Text("Saluran Login: ${session.authChannel} • Perangkat: ${session.boundDeviceId.take(12)}…", style = MaterialTheme.typography.bodySmall)

                            OutlinedTextField(
                                value = editFullName,
                                onValueChange = { editFullName = it },
                                label = { Text("Nama Lengkap") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = editNickname,
                                onValueChange = { editNickname = it },
                                label = { Text("Nama Panggilan / Tampilan") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = editPhone,
                                onValueChange = { editPhone = it },
                                label = { Text("Nomor HP (Opsional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = {
                                        viewModel.updateOwnProfile(editFullName, editNickname, editPhone)
                                    },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("user_profile_save_button"),
                                ) {
                                    Text("Simpan Profil", softWrap = true, maxLines = 2)
                                }
                                OutlinedButton(
                                    onClick = { showChangePinDialog = true },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("user_profile_change_pin_button"),
                                ) {
                                    Text("Ubah PIN", softWrap = true, maxLines = 2)
                                }
                                OutlinedButton(
                                    onClick = onOpenLogin,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("user_profile_switch_button"),
                                ) {
                                    Text("Ganti Akun", softWrap = true, maxLines = 2)
                                }
                                Button(
                                    onClick = {
                                        viewModel.logout()
                                        onBack()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("user_profile_logout_button"),
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Logout", softWrap = true, maxLines = 2)
                                }
                            }
                        }
                    }
                }

                item {
                    SectionHeaderRow(
                        title = "Hak Akses Saya (${session.effectivePermissions.size})",
                        subtitle = "Hak akses dievaluasi di Host PosMawar pada setiap permintaan",
                        badgeText = session.roleCode,
                        badgeTone = BadgeTone.PRIMARY,
                    )
                }

                item {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            session.effectivePermissions.sorted().forEach { code ->
                                val label = PosMawarPermission.fromCode(code)?.label ?: code
                                Text("• $label ($code)", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun formatDateMillis(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0L) return "-"
    val sdf = SimpleDateFormat("dd MMM yyyy HH:mm", Locale("id", "ID"))
    return sdf.format(Date(epochMs))
}
