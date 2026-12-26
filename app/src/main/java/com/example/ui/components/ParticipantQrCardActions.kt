package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.core.qr.ParticipantQrCardData
import com.example.core.qr.ParticipantQrCardExporter
import com.example.ui.theme.PosMawarBorder
import com.example.ui.theme.PosMawarDarkText
import com.example.ui.theme.PosMawarMutedText
import com.example.ui.theme.PosMawarPrimaryBlue
import com.example.ui.theme.PosMawarPrimaryText
import com.example.ui.theme.PosMawarWhite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tampilan Kartu QR Peserta PosMawar:
 * logo PosMawar kecil, info Posyandu (bila tersedia), QR besar tajam,
 * nama lengkap di bawah QR, dan RT/RW di bawah nama.
 */
@Composable
fun ParticipantQrCardPreview(
    cardData: ParticipantQrCardData,
    modifier: Modifier = Modifier,
    qrSize: Dp = 220.dp,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("participant_qr_card_preview"),
        shape = RoundedCornerShape(18.dp),
        color = PosMawarWhite,
        border = BorderStroke(1.dp, PosMawarBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.7f)
                    .height(4.dp)
                    .background(PosMawarPrimaryBlue, RoundedCornerShape(2.dp)),
            )
            Spacer(modifier = Modifier.height(6.dp))
            PosMawarLogoMark(size = 44.dp)
            Text(
                text = cardData.posyanduName.ifBlank { "PosMawar" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = PosMawarPrimaryText,
                textAlign = TextAlign.Center,
            )
            if (cardData.posyanduRegion.isNotBlank()) {
                Text(
                    text = cardData.posyanduRegion,
                    style = MaterialTheme.typography.labelSmall,
                    color = PosMawarMutedText,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            PosMawarQrCodeView(
                payload = cardData.qrPayload,
                contentDescription = "QR Identitas untuk ${cardData.fullName}",
                size = qrSize,
                modifier = Modifier.testTag("participant_qr_view"),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = cardData.fullName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = PosMawarDarkText,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("participant_qr_card_name"),
            )
            if (cardData.rtRwLabel.isNotBlank()) {
                Text(
                    text = cardData.rtRwLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PosMawarMutedText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("participant_qr_card_rtrw"),
                )
            }
        }
    }
}

/**
 * Tombol aksi lengkap untuk Kartu QR Peserta:
 * perbesar, unduh PNG, bagikan (Sharesheet), kirim WhatsApp (pratinjau dulu), dan cetak/simpan PDF.
 */
@Composable
fun ParticipantQrActionSection(
    cardData: ParticipantQrCardData,
    savedPhoneRaw: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    var showEnlargedPreview by remember { mutableStateOf(false) }
    var showWhatsAppDialog by remember { mutableStateOf(false) }
    var showPdfDialog by remember { mutableStateOf(false) }

    val normalizedPhone = remember(savedPhoneRaw) {
        ParticipantQrCardExporter.normalizeIndonesianPhoneForWhatsApp(savedPhoneRaw)
    }
    val fileSlug = remember(cardData.fullName) {
        ParticipantQrCardExporter.sanitizeFileNameSegment(cardData.fullName)
    }
    val shareMessage = remember(cardData) {
        ParticipantQrCardExporter.buildDefaultShareMessage(cardData)
    }

    val savePngLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png"),
    ) { targetUri ->
        if (targetUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isWorking = true
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = ParticipantQrCardExporter.renderParticipantCardBitmap(context, cardData)
                    val bytes = try {
                        ParticipantQrCardExporter.encodeCardPngBytes(bmp)
                    } finally {
                        bmp.recycle()
                    }
                    ParticipantQrCardExporter.saveBytesToUri(context, targetUri, bytes).getOrThrow()
                }
            }
            isWorking = false
            statusMessage = result.fold(
                onSuccess = { "Kartu QR PNG berhasil disimpan." },
                onFailure = { it.message ?: "Gagal menyimpan file PNG." },
            )
        }
    }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { targetUri ->
        if (targetUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isWorking = true
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val pdfBytes = ParticipantQrCardExporter.generateCardPdfBytes(context, cardData)
                    ParticipantQrCardExporter.saveBytesToUri(context, targetUri, pdfBytes).getOrThrow()
                }
            }
            isWorking = false
            statusMessage = result.fold(
                onSuccess = { "Kartu QR PDF berhasil disimpan." },
                onFailure = { it.message ?: "Gagal menyimpan file PDF." },
            )
        }
    }

    fun launchSharePng() {
        scope.launch {
            isWorking = true
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = ParticipantQrCardExporter.renderParticipantCardBitmap(context, cardData)
                    val bytes = try {
                        ParticipantQrCardExporter.encodeCardPngBytes(bmp)
                    } finally {
                        bmp.recycle()
                    }
                    val file = ParticipantQrCardExporter.writeTempExportFile(
                        context = context,
                        fileName = "kartu_qr_$fileSlug.png",
                        bytes = bytes,
                    )
                    ParticipantQrCardExporter.buildShareCardIntent(
                        context = context,
                        file = file,
                        mimeType = "image/png",
                        shareText = shareMessage,
                    )
                }
            }
            isWorking = false
            res.onSuccess { intent ->
                runCatching { context.startActivity(intent) }
                    .onFailure { statusMessage = "Tidak ada aplikasi penerima untuk membagikan kartu." }
            }.onFailure {
                statusMessage = it.message ?: "Gagal menyiapkan kartu untuk dibagikan."
            }
        }
    }

    fun launchWhatsAppShare() {
        scope.launch {
            isWorking = true
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = ParticipantQrCardExporter.renderParticipantCardBitmap(context, cardData)
                    val bytes = try {
                        ParticipantQrCardExporter.encodeCardPngBytes(bmp)
                    } finally {
                        bmp.recycle()
                    }
                    val file = ParticipantQrCardExporter.writeTempExportFile(
                        context = context,
                        fileName = "kartu_qr_$fileSlug.png",
                        bytes = bytes,
                    )
                    ParticipantQrCardExporter.buildWhatsAppShareIntent(
                        context = context,
                        pngFile = file,
                        normalizedPhoneDigits = normalizedPhone,
                        shareText = shareMessage,
                    )
                }
            }
            isWorking = false
            res.onSuccess { (intent, openedWa) ->
                runCatching {
                    context.startActivity(intent)
                    statusMessage = if (openedWa) {
                        "Pratinjau dibuka di WhatsApp. Tekan tombol Kirim pada WhatsApp untuk menyelesaikan."
                    } else {
                        "WhatsApp tidak terpasang. Pilih aplikasi berbagi secara manual."
                    }
                }.onFailure {
                    statusMessage = "Gagal membuka aplikasi berbagi. Gunakan opsi Unduh PNG."
                }
            }.onFailure {
                statusMessage = it.message ?: "Gagal menyiapkan kartu QR untuk WhatsApp."
            }
        }
    }

    fun launchPrintPdf() {
        scope.launch {
            isWorking = true
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    ParticipantQrCardExporter.generateCardPdfBytes(context, cardData)
                }
            }
            isWorking = false
            res.onSuccess { pdfBytes ->
                val ok = ParticipantQrCardExporter.printParticipantCardPdf(
                    context = context,
                    jobName = "Kartu_QR_$fileSlug",
                    pdfBytes = pdfBytes,
                )
                statusMessage = if (ok) {
                    "Dialog cetak kartu QR dibuka."
                } else {
                    "Layanan cetak tidak tersedia di perangkat ini. Gunakan Simpan PDF."
                }
            }.onFailure {
                statusMessage = it.message ?: "Gagal menyiapkan dokumen cetak PDF."
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ParticipantQrCardPreview(cardData = cardData, qrSize = 220.dp)

        OutlinedButton(
            onClick = { showEnlargedPreview = true },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("qr_enlarge_button"),
        ) {
            Icon(
                imageVector = Icons.Outlined.ZoomIn,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Perbesar Tampilan QR")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { savePngLauncher.launch("kartu_qr_$fileSlug.png") },
                enabled = !isWorking,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("qr_download_png_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Unduh PNG")
            }
            OutlinedButton(
                onClick = { launchSharePng() },
                enabled = !isWorking,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("qr_share_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Bagikan")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { showWhatsAppDialog = true },
                enabled = !isWorking,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("qr_whatsapp_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Send,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("WhatsApp")
            }
            OutlinedButton(
                onClick = { showPdfDialog = true },
                enabled = !isWorking,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("qr_pdf_print_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.PictureAsPdf,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Cetak / PDF")
            }
        }

        Text(
            text = "Kode QR hanya berisi ID acak tanpa NIK, nama, atau data kesehatan. Terpisah dari QR pairing Host.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        statusMessage?.let { msg ->
            PosMawarStatusNotice(
                title = "Status Kartu QR",
                message = msg,
                icon = Icons.Outlined.Share,
                tone = BadgeTone.PRIMARY,
                modifier = Modifier.testTag("qr_action_status_notice"),
            )
        }
    }

    if (showEnlargedPreview) {
        Dialog(onDismissRequest = { showEnlargedPreview = false }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("qr_enlarged_dialog"),
            ) {
                Column(
                    modifier = Modifier
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ParticipantQrCardPreview(cardData = cardData, qrSize = 260.dp)
                    Button(
                        onClick = { showEnlargedPreview = false },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Tutup")
                    }
                }
            }
        }
    }

    if (showWhatsAppDialog) {
        AlertDialog(
            onDismissRequest = { showWhatsAppDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = if (normalizedPhone != null) "Kirim Kartu ke WhatsApp" else "Nomor WhatsApp Belum Tersimpan",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ParticipantQrCardPreview(cardData = cardData, qrSize = 180.dp)
                    if (normalizedPhone != null) {
                        Text(
                            text = "Nomor tujuan: ${ParticipantQrCardExporter.formatWhatsAppDisplayNumber(normalizedPhone)}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Aplikasi akan membuka pratinjau di WhatsApp. Pesan belum terkirim sampai Anda menekan tombol Kirim di WhatsApp.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = "Belum ada nomor HP peserta/wali yang valid. Anda tetap dapat mengunduh PNG atau membagikan kartu secara manual.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                if (normalizedPhone != null) {
                    Button(
                        onClick = {
                            showWhatsAppDialog = false
                            launchWhatsAppShare()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("qr_whatsapp_confirm_button"),
                    ) {
                        Text("Lanjut ke WhatsApp")
                    }
                } else {
                    Button(
                        onClick = {
                            showWhatsAppDialog = false
                            launchSharePng()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("qr_whatsapp_manual_share_button"),
                    ) {
                        Text("Bagikan Manual")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showWhatsAppDialog = false
                        if (normalizedPhone == null) {
                            savePngLauncher.launch("kartu_qr_$fileSlug.png")
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(if (normalizedPhone == null) "Unduh PNG" else "Batal")
                }
            },
        )
    }

    if (showPdfDialog) {
        AlertDialog(
            onDismissRequest = { showPdfDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    "Cetak atau Simpan PDF",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Pilih apakah ingin menyimpan kartu peserta sebagai file PDF ukuran A6 atau langsung mencetaknya.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Button(
                        onClick = {
                            showPdfDialog = false
                            savePdfLauncher.launch("kartu_qr_$fileSlug.pdf")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("qr_save_pdf_button"),
                    ) {
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Simpan sebagai PDF")
                    }
                    OutlinedButton(
                        onClick = {
                            showPdfDialog = false
                            launchPrintPdf()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("qr_print_now_button"),
                    ) {
                        Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cetak Kartu QR")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { showPdfDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Batal")
                }
            },
        )
    }
}
