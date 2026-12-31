package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.model.DeviceMode
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarCard
import com.example.ui.components.PosMawarHeaderBar
import com.example.ui.components.PosMawarLogoMark
import com.example.ui.components.PosMawarStatusNotice
import com.example.ui.theme.PosMawarThemeTokens
import com.example.ui.viewmodel.UserAuthViewModel

/**
 * Layar login sederhana untuk Ketua Posyandu:
 * - Username, Password (dengan tombol tampilkan/sembunyikan), tombol Masuk.
 * - Pada login pertama akun bootstrap, mewajibkan penggantian password sebelum membuka menu Ketua.
 * - Mendukung pembukaan kunci idle & pergantian akun dengan aman.
 */
@Composable
fun UserAuthLoginScreen(
    viewModel: UserAuthViewModel,
    onOpenProfile: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onAuthenticatedReady: () -> Unit = onBack,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var usernameInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    var unlockSecret by remember { mutableStateOf("") }
    var showUnlockSecret by remember { mutableStateOf(false) }

    // Form wajib ganti password saat login pertama
    var currentPasswordInput by remember { mutableStateOf("") }
    var newPasswordInput by remember { mutableStateOf("") }
    var confirmPasswordInput by remember { mutableStateOf("") }
    var showCurrentPassword by remember { mutableStateOf(false) }
    var showNewPassword by remember { mutableStateOf(false) }

    val session = state.activeSession
    // Tahap 9B: Tidak memaksa ganti password saat login pertama. Perubahan username & password
    // tersedia kapan saja melalui menu Pengaturan Akun / Akun & Keamanan Ketua Posyandu.
    val requiresPasswordChange = false

    val headerTitle = when {
        session != null && state.isIdleLocked -> "Buka Kunci Sesi"
        else -> "Masuk Ketua Posyandu"
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PosMawarHeaderBar(
                title = headerTitle,
                onBack = onBack,
                backTestTag = "user_login_back_button",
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
                    .widthIn(max = 520.dp)
                    .fillMaxSize()
                    .imePadding()
                    .testTag("user_login_list"),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                state.errorMessage?.let { err ->
                    item {
                        PosMawarStatusNotice(
                            title = "Periksa Kembali",
                            message = err,
                            icon = Icons.Outlined.Lock,
                            tone = BadgeTone.ERROR,
                            modifier = Modifier.testTag("login_error_notice"),
                            action = {
                                TextButton(
                                    onClick = viewModel::clearMessages,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Tutup")
                                }
                            },
                        )
                    }
                }

                state.statusMessage?.let { msg ->
                    item {
                        PosMawarStatusNotice(
                            title = "Informasi",
                            message = msg,
                            icon = Icons.Outlined.Person,
                            tone = BadgeTone.PRIMARY,
                            action = {
                                TextButton(
                                    onClick = viewModel::clearMessages,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("OK")
                                }
                            },
                        )
                    }
                }

                // 1. WAJIB GANTI PASSWORD PADA LOGIN PERTAMA
                if (requiresPasswordChange && session != null) {
                    item {
                        PosMawarCard(modifier = Modifier.testTag("force_password_change_card")) {
                            Text(
                                text = "Amankan Akun Ketua Posyandu",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Anda masuk menggunakan kredensial awal. Wajib buat password baru (minimal 6 karakter, berbeda dari password awal) sebelum mengakses menu administrasi.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            OutlinedTextField(
                                value = currentPasswordInput,
                                onValueChange = { currentPasswordInput = it },
                                label = { Text("Password Saat Ini") },
                                singleLine = true,
                                visualTransformation = if (showCurrentPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = {
                                    IconButton(onClick = { showCurrentPassword = !showCurrentPassword }) {
                                        Icon(
                                            imageVector = if (showCurrentPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = "Tampilkan atau sembunyikan password saat ini",
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("force_change_current_password_input"),
                            )

                            OutlinedTextField(
                                value = newPasswordInput,
                                onValueChange = { newPasswordInput = it },
                                label = { Text("Password Baru (min. 6 karakter)") },
                                singleLine = true,
                                visualTransformation = if (showNewPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = {
                                    IconButton(onClick = { showNewPassword = !showNewPassword }) {
                                        Icon(
                                            imageVector = if (showNewPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = "Tampilkan atau sembunyikan password baru",
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("force_change_new_password_input"),
                            )

                            OutlinedTextField(
                                value = confirmPasswordInput,
                                onValueChange = { confirmPasswordInput = it },
                                label = { Text("Ulangi Password Baru") },
                                singleLine = true,
                                visualTransformation = if (showNewPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("force_change_confirm_password_input"),
                            )

                            Button(
                                onClick = {
                                    viewModel.changeOwnPassword(
                                        currentPassword = currentPasswordInput,
                                        newPassword = newPasswordInput,
                                        confirmPassword = confirmPasswordInput,
                                    ) {
                                        currentPasswordInput = ""
                                        newPasswordInput = ""
                                        confirmPasswordInput = ""
                                        onAuthenticatedReady()
                                    }
                                },
                                enabled = !state.isLoading &&
                                    currentPasswordInput.isNotEmpty() &&
                                    newPasswordInput.length >= 6 &&
                                    confirmPasswordInput.isNotEmpty(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .testTag("force_change_submit_button"),
                            ) {
                                if (state.isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text("Simpan Password Baru")
                            }

                            OutlinedButton(
                                onClick = viewModel::logout,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("force_change_logout_button"),
                            ) {
                                Text("Keluar")
                            }
                        }
                    }
                } else if (session != null && state.isIdleLocked) {
                    // 2. SESI TERKUNCI OTOMATIS (IDLE LOCK)
                    item {
                        PosMawarCard(modifier = Modifier.testTag("idle_lock_card")) {
                            Text(
                                text = "Sesi Terkunci Sementara",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "${session.fullName} (@${session.username}) • ${session.roleDisplayName}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = unlockSecret,
                                onValueChange = { unlockSecret = it },
                                label = { Text("Masukkan Password atau PIN") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                visualTransformation = if (showUnlockSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showUnlockSecret = !showUnlockSecret }) {
                                        Icon(
                                            imageVector = if (showUnlockSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = "Tampilkan atau sembunyikan password",
                                        )
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("idle_unlock_pin_input"),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        viewModel.unlockWithPin(unlockSecret)
                                        unlockSecret = ""
                                    },
                                    enabled = !state.isLoading && unlockSecret.isNotEmpty(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("idle_unlock_button"),
                                ) {
                                    Text("Buka Kunci")
                                }
                                OutlinedButton(
                                    onClick = viewModel::logout,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("idle_logout_button"),
                                ) {
                                    Text("Keluar")
                                }
                            }
                        }
                    }
                } else {
                    // 3. KARTU SESI AKTIF (JIKA SUDAH MASUK & PASSWORD SUDAH AMAN)
                    if (session != null) {
                        item {
                            PosMawarCard(modifier = Modifier.testTag("login_active_session_card")) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = session.fullName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = "@${session.username}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    PosMawarBadge(text = session.roleDisplayName, tone = BadgeTone.SUCCESS)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        onClick = onOpenProfile,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("login_open_profile_button"),
                                    ) {
                                        Text("Profil Akun")
                                    }
                                    OutlinedButton(
                                        onClick = viewModel::logout,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("login_logout_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.Logout,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Keluar")
                                    }
                                }
                            }
                        }
                    }

                    // 4. FORM LOGIN SEDERHANA (USERNAME, PASSWORD, SHOW/HIDE, MASUK)
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (session == null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                PosMawarLogoMark(size = 72.dp)
                                Text(
                                    text = "Masuk Ketua Posyandu",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = PosMawarThemeTokens.semantic.primaryText,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = "Gunakan akun pengelola untuk membuka administrasi Posyandu.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            } else {
                                Text(
                                    text = "Ganti Akun Pengelola",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            if (state.currentDeviceMode == DeviceMode.CLIENT && !state.isClientPaired) {
                                PosMawarStatusNotice(
                                    title = "Perangkat Belum Terhubung",
                                    message = "Hubungkan perangkat ke Host melalui QR pairing terlebih dahulu.",
                                    icon = Icons.Outlined.Lock,
                                    tone = BadgeTone.WARNING,
                                )
                            }

                            OutlinedTextField(
                                value = usernameInput,
                                onValueChange = { usernameInput = it },
                                label = { Text("Username") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("login_username_input"),
                            )

                            OutlinedTextField(
                                value = passwordInput,
                                onValueChange = { passwordInput = it },
                                label = { Text("Password") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(
                                        onClick = { showPassword = !showPassword },
                                        modifier = Modifier.testTag("login_toggle_password_visibility"),
                                    ) {
                                        Icon(
                                            imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = if (showPassword) "Sembunyikan password" else "Tampilkan password",
                                        )
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("login_pin_input"),
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            Button(
                                onClick = {
                                    viewModel.login(usernameInput, passwordInput) {
                                        passwordInput = ""
                                        val nextSession = viewModel.uiState.value.activeSession
                                        if (nextSession != null) {
                                            onAuthenticatedReady()
                                        }
                                    }
                                },
                                enabled = !state.isLoading &&
                                    usernameInput.trim().length >= 3 &&
                                    passwordInput.isNotEmpty() &&
                                    (state.currentDeviceMode != DeviceMode.CLIENT || state.isClientPaired),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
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
                                Text("Masuk")
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            Text(
                                text = "Password disimpan sebagai hash PBKDF2 ter-salt. Lima kali salah masuk mengunci akun sementara untuk menjaga keamanan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}
