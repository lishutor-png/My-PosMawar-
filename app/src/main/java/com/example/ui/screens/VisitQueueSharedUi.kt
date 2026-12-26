package com.example.ui.screens

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.qr.PosMawarQrCodec
import com.example.core.visit.StationQueueEntrySummary
import com.example.core.visit.VisitLeaseSummary
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

fun visitStatusBadgeTone(status: String): BadgeTone {
    return when (DatabaseConstants.VisitStatus.normalizeCanonical(status)) {
        DatabaseConstants.VisitStatus.REGISTERED -> BadgeTone.PRIMARY
        DatabaseConstants.VisitStatus.IN_PROGRESS -> BadgeTone.DEMO
        DatabaseConstants.VisitStatus.COMPLETED -> BadgeTone.SUCCESS
        DatabaseConstants.VisitStatus.CANCELLED -> BadgeTone.ERROR
        else -> BadgeTone.NEUTRAL
    }
}

fun stationStatusBadgeTone(queueStatus: String): BadgeTone {
    return when (queueStatus.trim().uppercase(Locale.ROOT)) {
        DatabaseConstants.StationQueueStatus.QUEUED -> BadgeTone.PRIMARY
        DatabaseConstants.StationQueueStatus.CLAIMED,
        DatabaseConstants.StationQueueStatus.IN_PROGRESS,
        -> BadgeTone.DEMO
        DatabaseConstants.StationQueueStatus.COMPLETED -> BadgeTone.SUCCESS
        DatabaseConstants.StationQueueStatus.CANCELLED -> BadgeTone.ERROR
        else -> BadgeTone.NEUTRAL
    }
}

fun formatVisitTimeShort(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0L) return "-"
    val fmt = SimpleDateFormat("HH:mm", Locale.forLanguageTag("id-ID"))
    return fmt.format(Date(epochMs))
}

fun formatVisitDateTime(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0L) return "-"
    val fmt = SimpleDateFormat("dd MMM, HH:mm", Locale.forLanguageTag("id-ID"))
    return fmt.format(Date(epochMs))
}

fun formatLeaseRemainingText(expiresAtEpochMs: Long, nowEpochMs: Long = System.currentTimeMillis()): String {
    val diffSec = ((expiresAtEpochMs - nowEpochMs) / 1000L).coerceAtLeast(0L)
    val mins = diffSec / 60L
    val secs = diffSec % 60L
    return if (diffSec <= 0L) {
        "Kedaluwarsa"
    } else if (mins > 0L) {
        "Sisa ${mins}m ${secs}d (s.d. ${formatVisitTimeShort(expiresAtEpochMs)})"
    } else {
        "Sisa ${secs}d (s.d. ${formatVisitTimeShort(expiresAtEpochMs)})"
    }
}

@Composable
fun VisitQueueFeedbackBanner(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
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
            if (isError) MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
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
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Tutup")
            }
        }
    }
}

@Composable
fun VisitConflictAlertDialog(
    message: String,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = {
            Text(
                text = "Konflik Antrean / Klaim",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(text = message, style = MaterialTheme.typography.bodyMedium)
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("visit_conflict_ok_button"),
            ) {
                Text("Mengerti")
            }
        },
    )
}

@Composable
fun ClaimConfirmationDialog(
    entry: StationQueueEntrySummary,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Klaim Antrean #${entry.queueNumber}?",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "${entry.participantName} (${entry.participantCode})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Stasiun: ${entry.stationLabel} • Kategori: ${entry.categoryLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Selama kunjungan diklaim oleh Anda, perangkat/kader lain tidak dapat mengklaim kunjungan ini secara bersamaan.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_claim_button"),
            ) {
                Text("Ya, Klaim")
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
fun CompleteStageNotesDialog(
    participantName: String,
    stationLabel: String,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var notes by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Selesaikan $stationLabel?",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Peserta: $participantName. Setelah selesai, kunjungan otomatis masuk antrean stasiun berikutnya atau selesai seluruh layanan.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Catatan operasional (opsional)") },
                    placeholder = { Text("Misal: Arahkan ke meja berikutnya") },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("complete_stage_notes_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(notes.trim().takeIf { it.isNotEmpty() }) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_complete_stage_button"),
            ) {
                Text("Selesaikan Tahap")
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
fun CancelVisitDialog(
    participantName: String,
    queueNumber: Int,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var reason by remember { mutableStateOf("") }
    val valid = reason.trim().length >= 3
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Batalkan Kunjungan #$queueNumber?",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Kunjungan atas nama $participantName akan ditandai CANCELLED. Riwayat kejadian tetap tersimpan permanen.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Alasan pembatalan (wajib min. 3 karakter)") },
                    isError = reason.isNotEmpty() && !valid,
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cancel_visit_reason_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(reason.trim()) },
                enabled = valid,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_cancel_visit_button"),
            ) {
                Text("Batalkan Kunjungan")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Tutup")
            }
        },
    )
}

@Composable
fun ActiveLeaseBadgeRow(
    lease: VisitLeaseSummary,
    isOwnedByCurrentUser: Boolean,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (isOwnedByCurrentUser) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isOwnedByCurrentUser) {
                        "Diklaim oleh Anda (${lease.userName})"
                    } else {
                        "Diklaim oleh ${lease.userName}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = formatLeaseRemainingText(lease.expiresAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PosMawarBadge(
                text = if (isOwnedByCurrentUser) "MILIK ANDA" else "TERKLAIM",
                tone = if (isOwnedByCurrentUser) BadgeTone.PRIMARY else BadgeTone.DEMO,
            )
        }
    }
}

@Composable
fun VisitStageProgressStepper(
    currentStage: String,
    visitStatus: String,
    modifier: Modifier = Modifier,
) {
    val isCancelled = DatabaseConstants.VisitStatus.isCancelledLike(visitStatus)
    val stages = listOf(
        DatabaseConstants.VisitStage.REGISTRATION to "Daftar",
        DatabaseConstants.VisitStage.MEASUREMENT to "Ukur",
        DatabaseConstants.VisitStage.EXAMINATION to "Periksa",
        DatabaseConstants.VisitStage.SERVICE to "Pelayanan",
        DatabaseConstants.VisitStage.COMPLETED to "Selesai",
    )
    val activeOrder = DatabaseConstants.VisitStage.stageOrder(currentStage)

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth(),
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
                Text(
                    text = "Progres Alur Kunjungan",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                PosMawarBadge(
                    text = if (isCancelled) "Dibatalkan" else DatabaseConstants.VisitStage.displayLabel(currentStage),
                    tone = if (isCancelled) BadgeTone.ERROR else visitStatusBadgeTone(visitStatus),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                stages.forEach { (code, shortLabel) ->
                    val order = DatabaseConstants.VisitStage.stageOrder(code)
                    val reached = !isCancelled && order <= activeOrder
                    val isCurrent = !isCancelled && code == currentStage
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = when {
                            isCancelled -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                            isCurrent -> MaterialTheme.colorScheme.primary
                            reached -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "$order",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Text(
                                text = shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VisitQrCameraPreviewBox(
    onQrDetected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            analyzerExecutor.shutdown()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(MaterialTheme.shapes.medium),
    ) {
        AndroidView(
            factory = { viewContext ->
                val previewView = PreviewView(viewContext).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                }
                val cameraProviderFuture = ProcessCameraProvider.getInstance(viewContext)
                cameraProviderFuture.addListener(
                    {
                        val cameraProvider = runCatching { cameraProviderFuture.get() }.getOrNull()
                            ?: return@addListener
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                            .build()
                            .also { imageAnalysis ->
                                imageAnalysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                                    try {
                                        val yPlane = imageProxy.planes.firstOrNull()
                                        if (yPlane != null) {
                                            val buffer = yPlane.buffer
                                            val bytes = ByteArray(buffer.remaining())
                                            buffer.get(bytes)
                                            val decoded = PosMawarQrCodec.decodeFromYPlane(
                                                yBytes = bytes,
                                                rowStride = yPlane.rowStride,
                                                width = imageProxy.width,
                                                height = imageProxy.height,
                                            )
                                            if (!decoded.isNullOrBlank()) {
                                                ContextCompat.getMainExecutor(context).execute {
                                                    onQrDetected(decoded)
                                                }
                                            }
                                        }
                                    } finally {
                                        imageProxy.close()
                                    }
                                }
                            }
                        runCatching {
                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis,
                            )
                        }
                    },
                    ContextCompat.getMainExecutor(viewContext),
                )
                previewView
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
