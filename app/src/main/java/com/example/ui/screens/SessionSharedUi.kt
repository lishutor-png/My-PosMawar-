package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import com.example.core.session.AssignableCadreUser
import com.example.core.session.SessionDetailSummary
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.ui.theme.PosMawarThemeTokens

fun sessionStatusBadgeTone(canonicalStatus: String): BadgeTone {
    return when (DatabaseConstants.SessionStatus.normalizeCanonical(canonicalStatus)) {
        DatabaseConstants.SessionStatus.OPEN -> BadgeTone.SUCCESS
        DatabaseConstants.SessionStatus.DRAFT -> BadgeTone.PRIMARY
        DatabaseConstants.SessionStatus.CLOSED -> BadgeTone.NEUTRAL
        DatabaseConstants.SessionStatus.CANCELLED -> BadgeTone.ERROR
        else -> BadgeTone.NEUTRAL
    }
}

fun formatSessionDateDisplay(isoDate: String): String {
    return runCatching {
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
        val date = parser.parse(isoDate) ?: return isoDate
        val out = SimpleDateFormat("dd MMM yyyy", Locale.forLanguageTag("id-ID"))
        out.format(date)
    }.getOrDefault(isoDate)
}

fun formatSessionTimestamp(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0L) return "-"
    val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.forLanguageTag("id-ID"))
    return fmt.format(Date(epochMs))
}

fun formatTimeWindow(start: String?, end: String?): String {
    return when {
        !start.isNullOrBlank() && !end.isNullOrBlank() -> "$start – $end WIB"
        !start.isNullOrBlank() -> "Mulai $start WIB"
        !end.isNullOrBlank() -> "Selesai $end WIB"
        else -> "Waktu fleksibel"
    }
}

@Composable
fun SessionFeedbackBanner(
    message: String,
    isError: Boolean,
    onDismiss: (() -> Unit)? = null,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        },
        border = BorderStroke(
            1.dp,
            if (isError) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (onDismiss != null) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Tutup")
                }
            }
        }
    }
}

@Composable
fun SessionAccessRequiredCard(
    title: String,
    description: String,
    actionLabel: String?,
    onActionClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (actionLabel != null && onActionClick != null) {
                Button(
                    onClick = onActionClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("session_access_action_button"),
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun SessionEmptyStateCard(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.EventBusy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SessionSummaryListCard(
    summary: SessionDetailSummary,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val session = summary.session
    val isOpen = summary.canonicalStatus == DatabaseConstants.SessionStatus.OPEN
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (isOpen) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = BorderStroke(
            width = if (isOpen) 1.5.dp else 1.dp,
            color = if (isOpen) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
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
                    text = session.sessionCode,
                    style = MaterialTheme.typography.labelMedium,
                    color = PosMawarThemeTokens.semantic.primaryText,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (summary.isActorAssigned) {
                        PosMawarBadge(
                            text = if (summary.actorAssignmentRole == DatabaseConstants.SessionCadreRole.PENANGGUNG_JAWAB) {
                                "PJ Sesi"
                            } else {
                                "Tugas Anda"
                            },
                            tone = BadgeTone.ROSE,
                        )
                    }
                    PosMawarBadge(
                        text = DatabaseConstants.SessionStatus.displayLabel(summary.canonicalStatus),
                        tone = sessionStatusBadgeTone(summary.canonicalStatus),
                    )
                }
            }

            Text(
                text = session.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Text(
                text = "${formatSessionDateDisplay(session.sessionDate)} • ${formatTimeWindow(session.plannedStartTime, session.plannedEndTime)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = "Lokasi: ${session.locationName} • Sasaran: ${summary.targetCategoryScopeLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "PJ: ${summary.personInChargeName ?: "Belum ditetapkan"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${summary.assignedCadres.size} kader • ${summary.totalVisitsCount} kunjungan",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun OpenSessionConfirmDialog(
    sessionTitle: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buka Sesi Posyandu?") },
        text = {
            Text(
                "Sesi '$sessionTitle' akan diubah menjadi Berlangsung (OPEN). Sesuai aturan operasional, hanya satu sesi yang dapat berstatus OPEN pada satu waktu.",
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("dialog_open_session_confirm"),
            ) {
                Text("Ya, Buka Sesi")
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
fun CloseSessionDialog(
    summary: SessionDetailSummary,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var closingNote by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tutup Sesi Posyandu?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (summary.unfinishedVisitsCount > 0) {
                        "Terdapat ${summary.unfinishedVisitsCount} dari ${summary.totalVisitsCount} kunjungan yang belum selesai. Menutup sesi akan merangkum kondisi akhir dengan aman tanpa menghapus data peserta, keluarga, maupun catatan pemeriksaan."
                    } else {
                        "Menutup sesi '${summary.session.title}' akan mengarsipkan ringkasan akhir (${summary.totalVisitsCount} kunjungan) dan tidak dapat dibuka ulang."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = closingNote,
                    onValueChange = { closingNote = it },
                    label = { Text("Catatan Penutupan (Opsional)") },
                    placeholder = { Text("Contoh: Kegiatan berjalan tertib, 1 kunjungan dirujuk.") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_close_session_note_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(closingNote.trim().takeIf { it.isNotEmpty() }) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("dialog_close_session_confirm"),
            ) {
                Text("Tutup Sesi")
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
fun CancelSessionDialog(
    sessionTitle: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var reason by remember { mutableStateOf("") }
    val trimmed = reason.trim()
    val isValid = trimmed.length >= 3

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Batalkan Sesi Posyandu?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Sesi '$sessionTitle' akan berstatus Dibatalkan (CANCELLED) dan tetap tersimpan sebagai arsip audit tanpa menghapus data peserta atau riwayat.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Alasan Pembatalan (Wajib)") },
                    placeholder = { Text("Minimal 3 karakter, contoh: Hujan deras / jadwal digeser") },
                    isError = reason.isNotEmpty() && !isValid,
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_cancel_session_reason_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(trimmed) },
                enabled = isValid,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("dialog_cancel_session_confirm"),
            ) {
                Text("Batalkan Sesi")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Kembali")
            }
        },
    )
}

@Composable
fun AssignCadreDialog(
    cadres: List<AssignableCadreUser>,
    onConfirm: (userId: String, assignmentRole: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedUserId by remember { mutableStateOf(cadres.firstOrNull()?.userId.orEmpty()) }
    var selectedRole by remember { mutableStateOf(DatabaseConstants.SessionCadreRole.KADER_PELAKSANA) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.PersonAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Tugaskan Kader ke Sesi")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Pilih peran pada sesi:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DatabaseConstants.SessionCadreRole.ALL_ROLES.forEach { roleCode ->
                        FilterChip(
                            selected = selectedRole == roleCode,
                            onClick = { selectedRole = roleCode },
                            label = {
                                Text(
                                    if (roleCode == DatabaseConstants.SessionCadreRole.PENANGGUNG_JAWAB) {
                                        "Penanggung Jawab"
                                    } else {
                                        "Kader Pelaksana"
                                    },
                                )
                            },
                            modifier = Modifier.testTag("assign_role_chip_${roleCode.lowercase()}"),
                        )
                    }
                }
                Text(
                    text = "Pilih akun kader aktif:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (cadres.isEmpty()) {
                    Text(
                        text = "Tidak ada daftar kader aktif yang tersedia.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        cadres.take(10).forEach { user ->
                            val isSelected = selectedUserId == user.userId
                            OutlinedButton(
                                onClick = { selectedUserId = user.userId },
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("assign_user_option_${user.userId}"),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = user.fullName,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = user.roleDisplayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedUserId, selectedRole) },
                enabled = selectedUserId.isNotBlank(),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("dialog_assign_cadre_confirm"),
            ) {
                Text("Simpan Penugasan")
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
