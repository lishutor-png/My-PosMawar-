package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.model.PosyanduIdentityData
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarCard
import com.example.ui.components.PosMawarHeaderBar
import com.example.ui.components.PosMawarStatusNotice


@Composable
fun PosyanduIdentityEditScreen(
    identityData: PosyanduIdentityData,
    canEdit: Boolean,
    onSave: (PosyanduIdentityData) -> Unit,
    onOpenInfo: () -> Unit,
    onOpenLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var namaPosyandu by remember(identityData) { mutableStateOf(identityData.namaPosyandu) }
    var alamat by remember(identityData) { mutableStateOf(identityData.alamat) }
    var rt by remember(identityData) { mutableStateOf(identityData.rt) }
    var rw by remember(identityData) { mutableStateOf(identityData.rw) }
    var kelurahan by remember(identityData) { mutableStateOf(identityData.kelurahan) }
    var kecamatan by remember(identityData) { mutableStateOf(identityData.kecamatan) }
    var namaPengelola by remember(identityData) { mutableStateOf(identityData.namaPengelola) }
    var kontakPengelola by remember(identityData) { mutableStateOf(identityData.kontakPengelola) }
    var catatanOperasional by remember(identityData) { mutableStateOf(identityData.catatanOperasional) }
    var savedFeedback by remember { mutableStateOf<String?>(null) }
    var errorFeedback by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PosMawarHeaderBar(
                title = "Identitas Posyandu",
                subtitle = if (canEdit) "Pengelolaan profil resmi" else "Mode baca saja",
                onBack = onBack,
                backTestTag = "identity_edit_back_button",
            )
        },
        modifier = modifier.testTag("posyandu_identity_edit_screen"),
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!canEdit) {
                    PosMawarStatusNotice(
                        title = "Akses Ubah Dibatasi",
                        message = "Perubahan identitas Posyandu memerlukan login akun Ketua Posyandu atau Admin yang memiliki izin kelola.",
                        icon = Icons.Outlined.Lock,
                        tone = BadgeTone.WARNING,
                        action = {
                            OutlinedButton(
                                onClick = onOpenLogin,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("identity_open_login_button"),
                            ) {
                                Text("Login / Verifikasi Akun")
                            }
                        },
                    )
                }

                savedFeedback?.let { msg ->
                    PosMawarStatusNotice(
                        title = "Identitas Tersimpan",
                        message = msg,
                        icon = Icons.Outlined.CheckCircle,
                        tone = BadgeTone.SUCCESS,
                    )
                }

                errorFeedback?.let { msg ->
                    PosMawarStatusNotice(
                        title = "Periksa Isian",
                        message = msg,
                        icon = Icons.Outlined.Info,
                        tone = BadgeTone.ERROR,
                    )
                }

                PosMawarCard {
                    Text(
                        text = "Profil Utama Posyandu",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    OutlinedTextField(
                        value = namaPosyandu,
                        onValueChange = {
                            namaPosyandu = it
                            savedFeedback = null
                        },
                        label = { Text("Nama Posyandu *") },
                        singleLine = true,
                        enabled = canEdit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("identity_name_input"),
                    )
                    OutlinedTextField(
                        value = alamat,
                        onValueChange = {
                            alamat = it
                            savedFeedback = null
                        },
                        label = { Text("Alamat Lengkap") },
                        minLines = 2,
                        enabled = canEdit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("identity_address_input"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedTextField(
                            value = rt,
                            onValueChange = {
                                rt = it
                                savedFeedback = null
                            },
                            label = { Text("RT") },
                            singleLine = true,
                            enabled = canEdit,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("identity_rt_input"),
                        )
                        OutlinedTextField(
                            value = rw,
                            onValueChange = {
                                rw = it
                                savedFeedback = null
                            },
                            label = { Text("RW") },
                            singleLine = true,
                            enabled = canEdit,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("identity_rw_input"),
                        )
                    }
                    OutlinedTextField(
                        value = kelurahan,
                        onValueChange = {
                            kelurahan = it
                            savedFeedback = null
                        },
                        label = { Text("Kelurahan / Desa") },
                        singleLine = true,
                        enabled = canEdit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("identity_village_input"),
                    )
                    OutlinedTextField(
                        value = kecamatan,
                        onValueChange = {
                            kecamatan = it
                            savedFeedback = null
                        },
                        label = { Text("Kecamatan") },
                        singleLine = true,
                        enabled = canEdit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("identity_district_input"),
                    )
                }

                PosMawarCard {
                    Text(
                        text = "Informasi Pengelola",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    OutlinedTextField(
                        value = namaPengelola,
                        onValueChange = {
                            namaPengelola = it
                            savedFeedback = null
                        },
                        label = { Text("Nama Pengelola / Ketua") },
                        singleLine = true,
                        enabled = canEdit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("identity_manager_input"),
                    )
                    OutlinedTextField(
                        value = kontakPengelola,
                        onValueChange = {
                            kontakPengelola = it
                            savedFeedback = null
                        },
                        label = { Text("Kontak Pengelola (Opsional)") },
                        singleLine = true,
                        enabled = canEdit,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("identity_contact_input"),
                    )
                    OutlinedTextField(
                        value = catatanOperasional,
                        onValueChange = {
                            catatanOperasional = it
                            savedFeedback = null
                        },
                        label = { Text("Catatan Operasional") },
                        minLines = 3,
                        enabled = canEdit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("identity_note_input"),
                    )
                }

                if (canEdit) {
                    Button(
                        onClick = {
                            if (namaPosyandu.isBlank()) {
                                errorFeedback = "Nama Posyandu tidak boleh kosong."
                                savedFeedback = null
                                return@Button
                            }
                            errorFeedback = null
                            onSave(
                                PosyanduIdentityData(
                                    namaPosyandu = namaPosyandu,
                                    alamat = alamat,
                                    rt = rt,
                                    rw = rw,
                                    kelurahan = kelurahan,
                                    kecamatan = kecamatan,
                                    namaPengelola = namaPengelola,
                                    kontakPengelola = kontakPengelola,
                                    catatanOperasional = catatanOperasional,
                                ),
                            )
                            savedFeedback = "Identitas Posyandu berhasil diperbarui di perangkat ini."
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("identity_save_button"),
                    ) {
                        Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Simpan Identitas Posyandu")
                    }
                }

                OutlinedButton(
                    onClick = onOpenInfo,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("identity_open_info_button"),
                ) {
                    Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Lihat Prinsip Perlindungan Data & Info Lengkap")
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
