package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.backup.BackupFileHeaderInfo
import com.example.core.backup.BackupHostSummary
import com.example.core.backup.BackupVerificationReport
import com.example.core.backup.RestoreResult
import com.example.core.backup.SchemaCompatibility
import com.example.data.local.host.entity.DataTransferHistoryEntity
import com.example.data.repository.BackupRestoreRepository
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupRestoreSectionContent(
    isBusy: Boolean,
    liveSummary: BackupHostSummary?,
    latestBackup: DataTransferHistoryEntity?,
    inspectedHeader: BackupFileHeaderInfo?,
    verificationReport: BackupVerificationReport?,
    lastRestoreResult: RestoreResult?,
    onStartCreateBackup: () -> Unit,
    onPickBackupFileToVerifyOrRestore: () -> Unit,
    onVerifyWithPassword: (String) -> Unit,
    onRequestConfirmRestore: (String) -> Unit,
    onCancelInspection: () -> Unit,
) {
    var restorePassword by remember(inspectedHeader?.fileName) { mutableStateOf("") }
    var showRestorePassword by remember(inspectedHeader?.fileName) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. Buat Backup Penuh (.posmawar)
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Backup,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Buat Backup Penuh (.posmawar)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    PosMawarBadge(text = "AES-256-GCM", tone = BadgeTone.PRIMARY)
                }

                Text(
                    text = "Mencadangkan seluruh 31 tabel database Host (keluarga, peserta, ID permanen, riwayat kategori, QR, akun kader, peran, hak akses, sesi Posyandu, penugasan kader sesi, kunjungan, antrean stasiun, klaim/lease, pemeriksaan, layanan, perangkat, dan log audit). Database Client tidak disertakan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (liveSummary != null) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Database Host Aktif (Versi Skema v${liveSummary.schemaVersion} • ${liveSummary.tableCount} Tabel)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${liveSummary.familyCount} keluarga • ${liveSummary.participantCount} peserta • ${liveSummary.visitCount} kunjungan",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                Button(
                    onClick = onStartCreateBackup,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("create_backup_button"),
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Buat Backup Terenkripsi (.posmawar)")
                }
                if (isBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // 2. Informasi Backup Terakhir
        LatestBackupInfoCard(latestBackup = latestBackup)

        // 3. Verifikasi File & Pulihkan Backup (.posmawar)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Restore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Verifikasi & Pulihkan Backup",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Text(
                    text = "Pilih file `.posmawar` melalui pemilih dokumen Android (SAF) untuk memeriksa metadata, keaslian enkripsi, checksum SHA-256, dan kompatibilitas skema sebelum memulihkan database — mendukung pemindahan ke perangkat Host baru.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedButton(
                    onClick = onPickBackupFileToVerifyOrRestore,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("pick_backup_file_button"),
                ) {
                    Icon(Icons.Outlined.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pilih & Verifikasi File Backup (.posmawar)")
                }

                if (inspectedHeader != null) {
                    InspectedBackupCard(
                        header = inspectedHeader,
                        verificationReport = verificationReport,
                        password = restorePassword,
                        showPassword = showRestorePassword,
                        isBusy = isBusy,
                        onPasswordChange = { restorePassword = it },
                        onToggleShowPassword = { showRestorePassword = !showRestorePassword },
                        onVerifyClick = { onVerifyWithPassword(restorePassword) },
                        onRestoreClick = { onRequestConfirmRestore(restorePassword) },
                        onCancelClick = {
                            restorePassword = ""
                            onCancelInspection()
                        },
                    )
                }
            }
        }

        if (lastRestoreResult != null) {
            RestoreSuccessCard(result = lastRestoreResult)
        }
    }
}

@Composable
private fun LatestBackupInfoCard(latestBackup: DataTransferHistoryEntity?) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("latest_backup_info_card"),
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
                    text = "Informasi Backup Terakhir",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                PosMawarBadge(
                    text = if (latestBackup != null) "TERVERIFIKASI" else "BELUM ADA",
                    tone = if (latestBackup != null) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                )
            }

            if (latestBackup == null) {
                Text(
                    text = "Belum ada catatan backup penuh yang tersimpan dari sesi ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val sizeLabel = latestBackup.errorDetails
                    ?.substringAfter("Ukuran file: ", "")
                    ?.substringBefore(" |")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: "-"
                InfoKeyValueRow("Nama file", latestBackup.fileName)
                InfoKeyValueRow("Tanggal backup", formatBackupDateTime(latestBackup.createdAt))
                InfoKeyValueRow("Ukuran file", sizeLabel)
                InfoKeyValueRow("Versi database", "v${latestBackup.skippedRows}")
                InfoKeyValueRow("Jumlah peserta", "${latestBackup.totalRows} peserta")
                InfoKeyValueRow("Jumlah keluarga", "${latestBackup.validRows} keluarga")
                InfoKeyValueRow("Status verifikasi", "Terverifikasi (AES-256-GCM & SHA-256)")
            }
        }
    }
}

@Composable
private fun InspectedBackupCard(
    header: BackupFileHeaderInfo,
    verificationReport: BackupVerificationReport?,
    password: String,
    showPassword: Boolean,
    isBusy: Boolean,
    onPasswordChange: (String) -> Unit,
    onToggleShowPassword: () -> Unit,
    onVerifyClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onCancelClick: () -> Unit,
) {
    val meta = header.metadata
    val isCompatible = header.schemaCompatibility == SchemaCompatibility.EXACT_MATCH ||
        header.schemaCompatibility == SchemaCompatibility.UPGRADABLE_OLDER_VERSION

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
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
                Text(
                    text = "Pratinjau File Backup",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                PosMawarBadge(
                    text = if (verificationReport?.isReadyForRestore == true) "SIAP DIPULIHKAN" else "PERLU VERIFIKASI",
                    tone = if (verificationReport?.isReadyForRestore == true) BadgeTone.SUCCESS else BadgeTone.DEMO,
                )
            }

            InfoKeyValueRow("Nama file", header.fileName)
            InfoKeyValueRow("Tanggal backup", formatBackupDateTime(meta.createdAtEpochMillis))
            InfoKeyValueRow("Ukuran file", BackupRestoreRepository.formatByteSize(header.totalFileSizeBytes))
            InfoKeyValueRow("Posyandu", "${meta.institutionName} (${meta.rw}, ${meta.kelurahan})")
            InfoKeyValueRow("Versi database", "v${meta.schemaVersion} (Format kontainer v${meta.backupFormatVersion})")
            InfoKeyValueRow("Jumlah data", "${meta.familyCount} keluarga • ${meta.participantCount} peserta • ${meta.visitCount} kunjungan")
            InfoKeyValueRow("Kompatibilitas", header.compatibilityMessage)

            if (!isCompatible) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = header.compatibilityMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            } else {
                OutlinedTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    label = { Text("Kata Sandi Backup") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = onToggleShowPassword) {
                            Icon(
                                imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (showPassword) "Sembunyikan kata sandi" else "Tampilkan kata sandi",
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("restore_password_input"),
                )

                Button(
                    onClick = onVerifyClick,
                    enabled = !isBusy && password.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("verify_backup_button"),
                ) {
                    Icon(Icons.Outlined.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Verifikasi Keaslian & Integritas File")
                }

                if (verificationReport != null) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Hasil Verifikasi: ${verificationReport.status.label}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = verificationReport.message,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = "Data terverifikasi: ${verificationReport.actualFamilyCount} keluarga, ${verificationReport.actualParticipantCount} peserta, ${verificationReport.actualVisitCount} kunjungan (${verificationReport.actualTableCount} tabel).",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }

                    if (verificationReport.isReadyForRestore) {
                        Button(
                            onClick = onRestoreClick,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.tertiary,
                                contentColor = MaterialTheme.colorScheme.onTertiary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("proceed_restore_button"),
                        ) {
                            Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pulihkan Database dari Backup Ini")
                        }
                    }
                }
            }

            TextButton(
                onClick = onCancelClick,
                enabled = !isBusy,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text("Tutup Pratinjau File")
            }
        }
    }
}

@Composable
private fun RestoreSuccessCard(result: RestoreResult) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Pemulihan Database Selesai",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(text = result.message, style = MaterialTheme.typography.bodySmall)
            InfoKeyValueRow("Skema asal backup", "v${result.sourceSchemaVersion}")
            InfoKeyValueRow("Skema hasil pemulihan", "v${result.restoredSchemaVersion}")
            InfoKeyValueRow("Total tabel dipulihkan", "${result.tableCount} tabel Host")
        }
    }
}

@Composable
fun CreateBackupPasswordDialog(
    onDismiss: () -> Unit,
    onConfirmCreate: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    val tooShort = password.isNotEmpty() && password.length < BackupRestoreRepository.MIN_PASSWORD_LENGTH
    val mismatch = confirmPassword.isNotEmpty() && password != confirmPassword
    val isValid = password.length >= BackupRestoreRepository.MIN_PASSWORD_LENGTH && password == confirmPassword

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("Kata Sandi Enkripsi Backup") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Backup `.posmawar` dienkripsi AES-256-GCM menggunakan kata sandi ini agar dapat dipulihkan dengan aman di perangkat Host lain. Kata sandi tidak disimpan di aplikasi.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Kata Sandi (min. 6 karakter)") },
                    singleLine = true,
                    isError = tooShort,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (showPassword) "Sembunyikan sandi" else "Lihat sandi",
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_create_password_input"),
                )
                if (tooShort) {
                    Text(
                        text = "Minimal ${BackupRestoreRepository.MIN_PASSWORD_LENGTH} karakter.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = { Text("Ulangi Kata Sandi Backup") },
                    singleLine = true,
                    isError = mismatch,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_confirm_password_input"),
                )
                if (mismatch) {
                    Text(
                        text = "Konfirmasi kata sandi tidak cocok.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmCreate(password) },
                enabled = isValid,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_create_backup_dialog_button"),
            ) {
                Text("Enkripsi & Simpan Backup")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Batal")
            }
        },
    )
}

@Composable
fun ConfirmRestoreDialog(
    report: BackupVerificationReport,
    onDismiss: () -> Unit,
    onConfirmRestore: () -> Unit,
) {
    var acknowledged by remember(report.fileName) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
            )
        },
        title = { Text("Konfirmasi Pemulihan Database") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Database Host saat ini akan diganti dengan isi backup '${report.fileName}'. Sebelum mengganti, aplikasi otomatis membuat backup pengaman lokal terenkripsi Android Keystore untuk rollback bila terjadi gangguan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }

                InfoKeyValueRow("Versi backup -> target", "v${report.metadata.schemaVersion} -> v${report.targetSchemaVersion}")
                InfoKeyValueRow("Jumlah keluarga", "${report.actualFamilyCount}")
                InfoKeyValueRow("Jumlah peserta", "${report.actualParticipantCount}")
                InfoKeyValueRow("Jumlah kunjungan", "${report.actualVisitCount}")
                InfoKeyValueRow("Tabel dipulihkan", "${report.actualTableCount} tabel")

                HorizontalDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { acknowledged = !acknowledged }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = acknowledged,
                        onCheckedChange = { acknowledged = it },
                        modifier = Modifier.testTag("confirm_restore_checkbox"),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Saya mengerti database Host saat ini akan digantikan oleh file backup yang telah terverifikasi di atas.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmRestore,
                enabled = acknowledged,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_execute_restore_button"),
            ) {
                Text("Ya, Pulihkan Database")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Batalkan")
            }
        },
    )
}

@Composable
private fun InfoKeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(0.58f),
        )
    }
}

private fun formatBackupDateTime(epochMillis: Long): String {
    val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID"))
    return fmt.format(Date(epochMillis))
}
