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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.model.DeviceMode
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SectionHeaderRow
import com.example.ui.viewmodel.UserAuthViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserAuthLoginScreen(
    viewModel: UserAuthViewModel,
    onOpenProfile: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var usernameInput by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var showPin by remember { mutableStateOf(false) }

    // Pengaturan awal Ketua Posyandu (hanya jika DB Host belum punya Ketua ber-PIN)
    var initUsername by remember { mutableStateOf("ketua_rw04") }
    var initFullName by remember { mutableStateOf("") }
    var initNickname by remember { mutableStateOf("") }
    var initPhone by remember { mutableStateOf("") }
    var initPin by remember { mutableStateOf("") }
    var showInitPin by remember { mutableStateOf(false) }

    var unlockPin by remember { mutableStateOf("") }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Masuk Akun Kader", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("user_login_back_button"),
                    ) {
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
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    val modeDesc = if (state.currentDeviceMode == DeviceMode.CLIENT) {
                        "Mode Client • Autentikasi diverifikasi melalui server HTTPS Host (terpisah dari pairing perangkat)"
                    } else {
                        "Mode Host / Siaga • Verifikasi akun langsung terhadap database PosMawar Host"
                    }
                    SectionHeaderRow(
                        title = "Autentikasi Kader Posyandu",
                        subtitle = modeDesc,
                        badgeText = if (state.activeSession != null) "TERMASUK" else "BELUM MASUK",
                        badgeTone = if (state.activeSession != null) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                    )
                }

                state.errorMessage?.let { err ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = viewModel::clearMessages,
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Text("Tutup")
                                }
                            }
                        }
                    }
                }

                state.statusMessage?.let { msg ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = viewModel::clearMessages,
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Text("OK")
                                }
                            }
                        }
                    }
                }

                val session = state.activeSession
                if (session != null && state.isIdleLocked) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                    Text(
                                        text = "Sesi Terkunci Otomatis (Idle Lock)",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Text(
                                    text = "Akun: ${session.fullName} (@${session.username}) • ${session.roleDisplayName}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                OutlinedTextField(
                                    value = unlockPin,
                                    onValueChange = { unlockPin = it.filter(Char::isDigit).take(12) },
                                    label = { Text("Masukkan PIN untuk Buka Kunci") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("idle_unlock_pin_input"),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = { viewModel.unlockWithPin(unlockPin) },
                                        enabled = !state.isLoading && unlockPin.length >= 6,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("idle_unlock_button"),
                                    ) {
                                        Text("Buka Kunci")
                                    }
                                    OutlinedButton(
                                        onClick = viewModel::logout,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("idle_logout_button"),
                                    ) {
                                        Text("Keluar")
                                    }
                                }
                            }
                        }
                    }
                } else if (session != null) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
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
                                        Icon(Icons.Outlined.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text(
                                            text = session.fullName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    PosMawarBadge(text = session.roleDisplayName, tone = BadgeTone.PRIMARY)
                                }
                                Text(
                                    text = "Username: @${session.username} • ${session.effectivePermissions.size} hak akses aktif",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        onClick = onOpenProfile,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("login_open_profile_button"),
                                    ) {
                                        Text("Profil & Hak Akses")
                                    }
                                    OutlinedButton(
                                        onClick = viewModel::logout,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("login_logout_button"),
                                    ) {
                                        Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Logout")
                                    }
                                }
                            }
                        }
                    }
                }

                if (state.currentDeviceMode != DeviceMode.CLIENT && state.needsInitialKetuaSetup) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "Buat Akun Ketua Posyandu Awal",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Text(
                                    text = "Belum ada akun Ketua Posyandu ber-PIN di Host. Buat akun pengelola utama tanpa kata sandi bawaan agar manajemen kader aman.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedTextField(
                                    value = initUsername,
                                    onValueChange = { initUsername = it },
                                    label = { Text("Username Ketua (bukan NIK)") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("init_ketua_username_input"),
                                )
                                OutlinedTextField(
                                    value = initFullName,
                                    onValueChange = { initFullName = it },
                                    label = { Text("Nama Lengkap Ketua") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("init_ketua_fullname_input"),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = initNickname,
                                        onValueChange = { initNickname = it },
                                        label = { Text("Nama Panggilan") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = initPhone,
                                        onValueChange = { initPhone = it },
                                        label = { Text("No. HP (Opsional)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                OutlinedTextField(
                                    value = initPin,
                                    onValueChange = { initPin = it.filter(Char::isDigit).take(12) },
                                    label = { Text("PIN Baru (6–12 digit angka)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                    visualTransformation = if (showInitPin) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showInitPin = !showInitPin }) {
                                            Icon(
                                                imageVector = if (showInitPin) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                contentDescription = "Tampilkan/Sembunyikan PIN",
                                            )
                                        }
                                    },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("init_ketua_pin_input"),
                                )
                                Button(
                                    onClick = {
                                        viewModel.setupInitialKetua(
                                            username = initUsername,
                                            fullName = initFullName,
                                            nickname = initNickname,
                                            phoneNumber = initPhone,
                                            pin = initPin,
                                        )
                                    },
                                    enabled = !state.isLoading && initUsername.trim().length >= 3 && initFullName.trim().length >= 2 && initPin.length >= 6,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("init_ketua_submit_button"),
                                ) {
                                    Text("Buat Akun Ketua & Masuk")
                                }
                            }
                        }
                    }
                }

                // Kartu Login standar (juga mendukung pindah akun / multi-user di perangkat yang sama)
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Outlined.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = if (session == null) "Login Akun Pengguna / Kader" else "Ganti Akun Pengguna di Perangkat Ini",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            if (state.currentDeviceMode == DeviceMode.CLIENT && !state.isClientPaired) {
                                Text(
                                    text = "Perangkat Client belum terhubung (pairing) ke Host. Selesaikan pairing QR terlebih dahulu agar dapat login akun kader.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }

                            OutlinedTextField(
                                value = usernameInput,
                                onValueChange = { usernameInput = it },
                                label = { Text("Username Kader (bukan NIK)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("login_username_input"),
                            )
                            OutlinedTextField(
                                value = pinInput,
                                onValueChange = { pinInput = it.filter(Char::isDigit).take(12) },
                                label = { Text("PIN (6–12 digit angka)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                visualTransformation = if (showPin) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showPin = !showPin }) {
                                        Icon(
                                            imageVector = if (showPin) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = "Tampilkan/Sembunyikan PIN",
                                        )
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("login_pin_input"),
                            )

                            Button(
                                onClick = {
                                    viewModel.login(usernameInput, pinInput) {
                                        pinInput = ""
                                    }
                                },
                                enabled = !state.isLoading &&
                                    usernameInput.trim().length >= 3 &&
                                    pinInput.length >= 6 &&
                                    (state.currentDeviceMode != DeviceMode.CLIENT || state.isClientPaired),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("login_submit_button"),
                            ) {
                                if (state.isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text("Masuk Sekarang")
                            }

                            Text(
                                text = "Catatan keamanan: PIN disimpan sebagai hash PBKDF2 ter-salt di Host. Gagal login 5 kali berturut-turut memicu kunci sementara. Logout akun tidak memutus pairing perangkat.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
