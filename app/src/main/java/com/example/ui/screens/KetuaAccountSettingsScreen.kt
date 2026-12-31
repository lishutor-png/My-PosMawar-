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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarCard
import com.example.ui.components.PosMawarGroupTitle
import com.example.ui.components.PosMawarHeaderBar
import com.example.ui.components.PosMawarStatusNotice
import com.example.ui.theme.PosMawarThemeTokens
import com.example.ui.viewmodel.UserAuthViewModel

/**
 * Halaman Pengaturan Akun / Akun & Keamanan untuk Ketua Posyandu.
 * Menampilkan username aktif serta menyediakan form ganti username dan ganti password
 * yang divalidasi oleh Host dengan konfirmasi password saat ini tanpa menyimpan password plaintext.
 */
@Composable
fun KetuaAccountSettingsScreen(
    viewModel: UserAuthViewModel,
    onOpenLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val session = state.activeSession

    // Form ubah username
    var newUsernameInput by remember { mutableStateOf("") }
    var usernameCurrentPassword by remember { mutableStateOf("") }
    var showUsernameCurrentPassword by remember { mutableStateOf(false) }

    // Form ubah password
    var currentPasswordInput by remember { mutableStateOf("") }
    var newPasswordInput by remember { mutableStateOf("") }
    var confirmPasswordInput by remember { mutableStateOf("") }
    var showCurrentPassword by remember { mutableStateOf(false) }
    var showNewPassword by remember { mutableStateOf(false) }
    var showConfirmPassword by remember { mutableStateOf(false) }

    val passwordMismatch = confirmPasswordInput.isNotEmpty() && newPasswordInput != confirmPasswordInput

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("ketua_account_settings_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PosMawarHeaderBar(
                title = "Pengaturan Akun",
                subtitle = "Akun & Keamanan",
                onBack = onBack,
                backTestTag = "account_settings_back_button",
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
                    .imePadding()
                    .testTag("account_settings_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                state.statusMessage?.let { msg ->
                    item {
                        PosMawarStatusNotice(
                            title = "Berhasil",
                            message = msg,
                            icon = Icons.Outlined.CheckCircle,
                            tone = BadgeTone.SUCCESS,
                            modifier = Modifier.testTag("account_settings_status_notice"),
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

                state.errorMessage?.let { err ->
                    item {
                        PosMawarStatusNotice(
                            title = "Perubahan Belum Tersimpan",
                            message = err,
                            icon = Icons.Outlined.Lock,
                            tone = BadgeTone.ERROR,
                            modifier = Modifier.testTag("account_settings_error_notice"),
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

                if (session == null) {
                    item {
                        PosMawarStatusNotice(
                            title = "Masuk Akun Diperlukan",
                            message = "Silakan masuk dengan akun Ketua Posyandu terlebih dahulu untuk mengelola username dan password.",
                            icon = Icons.Outlined.Lock,
                            tone = BadgeTone.WARNING,
                            action = {
                                Button(
                                    onClick = onOpenLogin,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("account_settings_login_button"),
                                ) {
                                    Text("Masuk Akun", textAlign = TextAlign.Center, softWrap = true, maxLines = 2)
                                }
                            },
                        )
                    }
                    return@LazyColumn
                }

                item {
                    PosMawarCard(modifier = Modifier.testTag("account_settings_summary_card")) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AdminPanelSettings,
                                contentDescription = null,
                                tint = PosMawarThemeTokens.semantic.primaryText,
                                modifier = Modifier.size(30.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = session.fullName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Username aktif: @${session.username}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("account_settings_current_username"),
                                )
                            }
                            PosMawarBadge(
                                text = session.roleDisplayName.ifBlank { "Ketua Posyandu" },
                                tone = BadgeTone.PRIMARY,
                            )
                        }
                    }
                }

                item { PosMawarGroupTitle("Ubah Username") }
                item {
                    PosMawarCard(modifier = Modifier.testTag("account_settings_username_card")) {
                        Text(
                            text = "Ganti username login akun Anda. Wajib mengonfirmasi password saat ini.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = newUsernameInput,
                            onValueChange = { newUsernameInput = it },
                            label = { Text("Username Baru") },
                            placeholder = { Text("Minimal 3 karakter, tanpa spasi") },
                            leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("account_settings_new_username_input"),
                        )
                        OutlinedTextField(
                            value = usernameCurrentPassword,
                            onValueChange = { usernameCurrentPassword = it },
                            label = { Text("Password Saat Ini") },
                            leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = if (showUsernameCurrentPassword) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showUsernameCurrentPassword = !showUsernameCurrentPassword },
                                    modifier = Modifier.testTag("account_settings_toggle_username_pw"),
                                ) {
                                    Icon(
                                        imageVector = if (showUsernameCurrentPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = "Tampilkan atau sembunyikan password",
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("account_settings_username_current_pw_input"),
                        )
                        Button(
                            onClick = {
                                val nextName = newUsernameInput
                                val pw = usernameCurrentPassword
                                viewModel.changeOwnUsername(
                                    currentPassword = pw,
                                    newUsername = nextName,
                                    onSuccess = {
                                        newUsernameInput = ""
                                        usernameCurrentPassword = ""
                                    },
                                )
                            },
                            enabled = !state.isLoading &&
                                newUsernameInput.trim().length >= 3 &&
                                usernameCurrentPassword.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("account_settings_save_username_button"),
                        ) {
                            if (state.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = "Simpan Username Baru",
                                textAlign = TextAlign.Center,
                                softWrap = true,
                                maxLines = 2,
                            )
                        }
                    }
                }

                item { PosMawarGroupTitle("Ubah Password") }
                item {
                    PosMawarCard(modifier = Modifier.testTag("account_settings_password_card")) {
                        Text(
                            text = "Password disimpan sebagai hash PBKDF2 ter-salt dan tidak pernah dicatat di log audit.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = currentPasswordInput,
                            onValueChange = { currentPasswordInput = it },
                            label = { Text("Password Saat Ini") },
                            leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = if (showCurrentPassword) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showCurrentPassword = !showCurrentPassword },
                                    modifier = Modifier.testTag("account_settings_toggle_current_pw"),
                                ) {
                                    Icon(
                                        imageVector = if (showCurrentPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = "Tampilkan atau sembunyikan password saat ini",
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("account_settings_current_pw_input"),
                        )
                        OutlinedTextField(
                            value = newPasswordInput,
                            onValueChange = { newPasswordInput = it },
                            label = { Text("Password Baru") },
                            placeholder = { Text("Minimal 8 karakter, kombinasi huruf/angka/simbol") },
                            leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = if (showNewPassword) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showNewPassword = !showNewPassword },
                                    modifier = Modifier.testTag("account_settings_toggle_new_pw"),
                                ) {
                                    Icon(
                                        imageVector = if (showNewPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = "Tampilkan atau sembunyikan password baru",
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("account_settings_new_pw_input"),
                        )
                        OutlinedTextField(
                            value = confirmPasswordInput,
                            onValueChange = { confirmPasswordInput = it },
                            label = { Text("Konfirmasi Password Baru") },
                            isError = passwordMismatch,
                            supportingText = if (passwordMismatch) {
                                { Text("Konfirmasi password baru belum sama dengan password baru.") }
                            } else {
                                null
                            },
                            leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = if (showConfirmPassword) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showConfirmPassword = !showConfirmPassword },
                                    modifier = Modifier.testTag("account_settings_toggle_confirm_pw"),
                                ) {
                                    Icon(
                                        imageVector = if (showConfirmPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = "Tampilkan atau sembunyikan konfirmasi password",
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("account_settings_confirm_pw_input"),
                        )
                        Button(
                            onClick = {
                                viewModel.changeOwnPassword(
                                    currentPassword = currentPasswordInput,
                                    newPassword = newPasswordInput,
                                    confirmPassword = confirmPasswordInput,
                                    onSuccess = {
                                        currentPasswordInput = ""
                                        newPasswordInput = ""
                                        confirmPasswordInput = ""
                                    },
                                )
                            },
                            enabled = !state.isLoading &&
                                currentPasswordInput.isNotEmpty() &&
                                newPasswordInput.isNotEmpty() &&
                                confirmPasswordInput.isNotEmpty() &&
                                !passwordMismatch,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("account_settings_save_password_button"),
                        ) {
                            if (state.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = "Simpan Password Baru",
                                textAlign = TextAlign.Center,
                                softWrap = true,
                                maxLines = 2,
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}
