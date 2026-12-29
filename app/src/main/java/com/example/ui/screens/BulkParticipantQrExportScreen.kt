package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.model.DeviceMode
import com.example.core.model.ParticipantCategoryHelper
import com.example.core.qr.BulkParticipantQrPdfGenerator
import com.example.core.qr.BulkQrCardItem
import com.example.core.qr.BulkQrFilterMode
import com.example.core.qr.BulkQrLayoutPreset
import com.example.core.qr.BulkQrPageOrientation
import com.example.core.qr.BulkQrParticipantFilterHelper
import com.example.core.qr.BulkQrPdfConfig
import com.example.core.qr.BulkQrPdfGenerationResult
import com.example.core.qr.BulkQrPdfLayoutCalculator
import com.example.core.qr.BulkQrPdfLayoutMetrics
import com.example.core.qr.ParticipantQrCardExporter
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarCard
import com.example.ui.components.PosMawarHeaderBar
import com.example.ui.components.PosMawarStatusNotice
import com.example.ui.theme.PosMawarPureBlack
import com.example.ui.theme.PosMawarThemeTokens
import com.example.ui.theme.PosMawarWhite
import com.example.ui.viewmodel.ParticipantDirectoryViewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun BulkParticipantQrExportScreen(
    viewModel: ParticipantDirectoryViewModel,
    deviceMode: DeviceMode,
    posyanduName: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeParticipants by viewModel.activeParticipants.collectAsStateWithLifecycle()
    val archivedParticipants by viewModel.archivedParticipants.collectAsStateWithLifecycle()
    val families by viewModel.activeFamilies.collectAsStateWithLifecycle()
    val activeQrMap by viewModel.activeQrByParticipantId.collectAsStateWithLifecycle()
    val isBulkBusy by viewModel.isBulkQrBusy.collectAsStateWithLifecycle()

    LaunchedEffect(activeParticipants.size, archivedParticipants.size) {
        viewModel.refreshBulkQrMap()
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var generatedResult by remember { mutableStateOf<BulkQrPdfGenerationResult?>(null) }
    var generatedBytes by remember { mutableStateOf<ByteArray?>(null) }
    var generatedFileName by remember { mutableStateOf(BulkParticipantQrPdfGenerator.defaultFileName(ParticipantCategoryHelper.todayIsoLocal())) }
    var isGenerating by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf<String?>(null) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { targetUri ->
        val file = generatedResult?.outputFile
        if (targetUri == null || file == null || !file.exists()) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = file.readBytes()
                    ParticipantQrCardExporter.saveBytesToUri(context, targetUri, bytes).getOrThrow()
                }
            }
            saved.onSuccess {
                feedbackMessage = "File PDF berhasil disimpan ke perangkat ($generatedFileName)."
                errorMessage = null
            }.onFailure { err ->
                errorMessage = err.message ?: "Gagal menyimpan file PDF."
            }
        }
    }

    BulkParticipantQrExportContent(
        activeParticipants = activeParticipants,
        archivedParticipants = archivedParticipants,
        families = families,
        activeQrByParticipantId = activeQrMap,
        deviceMode = deviceMode,
        posyanduName = posyanduName,
        isBusyIssuingQr = isBulkBusy,
        isGeneratingPdf = isGenerating,
        generationProgressText = progressText,
        generatedResult = generatedResult,
        generatedFileName = generatedFileName,
        feedbackMessage = feedbackMessage,
        errorMessage = errorMessage,
        onIssueMissingQrs = { missingIds ->
            viewModel.issueMissingParticipantQrs(missingIds) { issuedCount ->
                feedbackMessage = "Berhasil menerbitkan $issuedCount QR peserta baru tanpa mengubah ID peserta."
                errorMessage = null
            }
        },
        onGeneratePdf = { cards, config ->
            if (cards.isEmpty()) {
                errorMessage = "Tidak ada QR peserta valid untuk dibuat ke PDF."
                return@BulkParticipantQrExportContent
            }
            isGenerating = true
            generatedResult = null
            generatedBytes = null
            errorMessage = null
            feedbackMessage = null
            val fileName = BulkParticipantQrPdfGenerator.defaultFileName(ParticipantCategoryHelper.todayIsoLocal())
            generatedFileName = fileName
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val exportDir = File(context.cacheDir, ParticipantQrCardExporter.QR_EXPORT_SUBDIR).apply { mkdirs() }
                        val targetFile = File(exportDir, fileName)
                        val result = BulkParticipantQrPdfGenerator.generateToFile(
                            outputFile = targetFile,
                            items = cards,
                            config = config,
                            posyanduName = posyanduName.ifBlank { "PosMawar" },
                            onProgress = { cur, total ->
                                progressText = "Membuat halaman $cur / $total…"
                            },
                        )
                        result
                    }
                }
                isGenerating = false
                progressText = null
                outcome.onSuccess { res ->
                    generatedResult = res
                    feedbackMessage = "PDF A4 siap: ${res.cardCount} QR dalam ${res.pageCount} halaman (${formatFileSizeKb(res.byteSize)})."
                    errorMessage = null
                }.onFailure { err ->
                    generatedResult = null
                    errorMessage = err.message ?: "Gagal membuat file PDF QR peserta."
                }
            }
        },
        onSavePdf = {
            if (generatedResult?.outputFile?.exists() == true) {
                savePdfLauncher.launch(generatedFileName)
            }
        },
        onSharePdf = {
            val file = generatedResult?.outputFile
            if (file != null && file.exists()) {
                val shareIntent = ParticipantQrCardExporter.buildShareCardIntent(
                    context = context,
                    file = file,
                    mimeType = "application/pdf",
                    shareText = "Dokumen cetak QR Peserta PosMawar ($generatedFileName) - ukuran kertas A4.",
                )
                runCatching { context.startActivity(shareIntent) }
                    .onFailure { err -> errorMessage = err.message ?: "Gagal membuka menu berbagi." }
            }
        },
        onPrintPdf = {
            val file = generatedResult?.outputFile
            if (file != null && file.exists()) {
                scope.launch {
                    val bytes = withContext(Dispatchers.IO) { runCatching { file.readBytes() }.getOrNull() }
                    if (bytes != null) {
                        val started = ParticipantQrCardExporter.printParticipantCardPdf(
                            context = context,
                            jobName = generatedFileName.removeSuffix(".pdf"),
                            pdfBytes = bytes,
                        )
                        if (!started) {
                            errorMessage = "Layanan cetak Android tidak tersedia pada perangkat ini."
                        }
                    } else {
                        errorMessage = "Gagal membaca file PDF untuk dicetak."
                    }
                }
            }
        },
        onDismissFeedback = {
            feedbackMessage = null
            errorMessage = null
        },
        onBack = onBack,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BulkParticipantQrExportContent(
    activeParticipants: List<ParticipantEntity>,
    archivedParticipants: List<ParticipantEntity>,
    families: List<FamilyEntity>,
    activeQrByParticipantId: Map<String, ParticipantQrEntity>,
    deviceMode: DeviceMode,
    posyanduName: String,
    isBusyIssuingQr: Boolean,
    isGeneratingPdf: Boolean,
    generationProgressText: String?,
    generatedResult: BulkQrPdfGenerationResult?,
    generatedFileName: String,
    feedbackMessage: String?,
    errorMessage: String?,
    onIssueMissingQrs: (List<String>) -> Unit,
    onGeneratePdf: (List<BulkQrCardItem>, BulkQrPdfConfig) -> Unit,
    onSavePdf: () -> Unit,
    onSharePdf: () -> Unit,
    onPrintPdf: () -> Unit,
    onDismissFeedback: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var filterMode by remember { mutableStateOf(BulkQrFilterMode.ALL_ACTIVE) }
    var includeArchived by remember { mutableStateOf(false) }
    var selectedRts by remember { mutableStateOf(emptySet<String>()) }
    var manualSelectedIds by remember { mutableStateOf(emptySet<String>()) }
    var manualSearchQuery by remember { mutableStateOf("") }

    var orientation by remember { mutableStateOf(BulkQrPageOrientation.PORTRAIT) }
    var preset by remember { mutableStateOf(BulkQrLayoutPreset.GRID_2X3) }
    var manualCols by remember { mutableIntStateOf(2) }
    var manualRows by remember { mutableIntStateOf(3) }
    var marginMm by remember { mutableFloatStateOf(10f) }
    var spacingMm by remember { mutableFloatStateOf(4f) }
    var useAutoQrSize by remember { mutableStateOf(true) }
    var customQrSizeMm by remember { mutableFloatStateOf(40f) }
    var nameFontSizePt by remember { mutableFloatStateOf(9f) }
    var showCutGuides by remember { mutableStateOf(true) }
    var showParticipantCode by remember { mutableStateOf(true) }
    var previewPageIndex by remember { mutableIntStateOf(0) }

    val availablePool = remember(activeParticipants, archivedParticipants, includeArchived) {
        (if (includeArchived) activeParticipants + archivedParticipants else activeParticipants)
            .distinctBy { it.participantId }
    }
    val availableRts = remember(availablePool, families) {
        BulkQrParticipantFilterHelper.extractAvailableRtOptions(availablePool, families)
    }

    val selection = remember(
        activeParticipants,
        archivedParticipants,
        families,
        activeQrByParticipantId,
        filterMode,
        includeArchived,
        selectedRts,
        manualSelectedIds,
    ) {
        BulkQrParticipantFilterHelper.resolveSelection(
            activeParticipants = activeParticipants,
            archivedParticipants = archivedParticipants,
            families = families,
            activeQrByParticipantId = activeQrByParticipantId,
            filterMode = filterMode,
            includeArchived = includeArchived,
            selectedRts = selectedRts,
            manualParticipantIds = manualSelectedIds,
        )
    }

    val rawConfig = BulkQrPdfConfig(
        orientation = orientation,
        preset = preset,
        columns = manualCols,
        rows = manualRows,
        marginMm = marginMm,
        spacingMm = spacingMm,
        qrSizeOverrideMm = if (useAutoQrSize) null else customQrSizeMm,
        nameFontSizePt = nameFontSizePt,
        showCutGuides = showCutGuides,
        showParticipantCode = showParticipantCode,
    )
    val metrics = remember(rawConfig, selection.printableCards.size) {
        BulkQrPdfLayoutCalculator.calculate(rawConfig, selection.printableCards.size)
    }
    val maxPageIndex = (metrics.pageCount - 1).coerceAtLeast(0)
    val safePreviewPage = previewPageIndex.coerceIn(0, maxPageIndex)
    if (safePreviewPage != previewPageIndex) {
        previewPageIndex = safePreviewPage
    }

    val semantic = PosMawarThemeTokens.semantic

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("bulk_qr_export_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PosMawarHeaderBar(
                title = "Cetak Semua QR Peserta",
                onBack = onBack,
                backTestTag = "bulk_qr_back_button",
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
                    .testTag("bulk_qr_export_list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 1. Ringkasan singkat peserta & perkiraan halaman PDF
                item {
                    PosMawarCard(modifier = Modifier.testTag("bulk_qr_summary_card")) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Ringkasan Cetak PDF A4",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SummaryMetricPill(
                                    label = "Dipilih",
                                    value = "${selection.selectedParticipants.size}",
                                    modifier = Modifier.weight(1f).testTag("bulk_qr_selected_count"),
                                )
                                SummaryMetricPill(
                                    label = "QR Siap",
                                    value = "${selection.printableCards.size}",
                                    modifier = Modifier.weight(1f).testTag("bulk_qr_printable_count"),
                                )
                                SummaryMetricPill(
                                    label = "Halaman A4",
                                    value = "${metrics.pageCount}",
                                    modifier = Modifier.weight(1f).testTag("bulk_qr_page_count"),
                                )
                            }
                            Text(
                                text = "Kertas A4 ${if (orientation == BulkQrPageOrientation.PORTRAIT) "Portrait" else "Landscape"} • ${metrics.config.columns} × ${metrics.config.rows} (${metrics.cardsPerPage} QR/hal) • Ukuran QR ±${String.format(Locale.US, "%.1f", metrics.effectiveQrSizeMm)} mm",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Peringatan jika ada peserta yang belum memiliki QR valid
                if (selection.missingQrParticipantIds.isNotEmpty()) {
                    item {
                        PosMawarStatusNotice(
                            title = "${selection.missingQrParticipantIds.size} Peserta Belum Memiliki QR Valid",
                            message = if (deviceMode == DeviceMode.HOST) {
                                "Aplikasi tidak pernah membuat QR kosong atau palsu. Terbitkan QR asli agar peserta tersebut ikut dicetak dengan UUID tetap sama."
                            } else {
                                "Peserta tanpa QR valid dilewati pada mode Client. Terbitkan QR melalui perangkat Host."
                            },
                            icon = Icons.Outlined.QrCode2,
                            tone = BadgeTone.WARNING,
                            modifier = Modifier.testTag("bulk_qr_missing_notice"),
                            action = if (deviceMode == DeviceMode.HOST) {
                                {
                                    Button(
                                        onClick = { onIssueMissingQrs(selection.missingQrParticipantIds) },
                                        enabled = !isBusyIssuingQr && !isGeneratingPdf,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("bulk_qr_issue_missing_button"),
                                    ) {
                                        if (isBusyIssuingQr) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Menerbitkan QR…")
                                        } else {
                                            Text("Terbitkan QR yang Belum Ada")
                                        }
                                    }
                                }
                            } else {
                                null
                            },
                        )
                    }
                }

                // Feedback / Error
                feedbackMessage?.let { msg ->
                    item {
                        PosMawarStatusNotice(
                            title = "Berhasil",
                            message = msg,
                            icon = Icons.Outlined.CheckCircle,
                            tone = BadgeTone.SUCCESS,
                            modifier = Modifier.testTag("bulk_qr_feedback_notice"),
                            action = {
                                TextButton(
                                    onClick = onDismissFeedback,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Tutup", color = semantic.onSuccessContainer)
                                }
                            },
                        )
                    }
                }

                errorMessage?.let { err ->
                    item {
                        PosMawarStatusNotice(
                            title = "Gagal",
                            message = err,
                            icon = Icons.Outlined.ErrorOutline,
                            tone = BadgeTone.ERROR,
                            modifier = Modifier.testTag("bulk_qr_export_error"),
                            action = {
                                TextButton(
                                    onClick = onDismissFeedback,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Tutup", color = semantic.onErrorContainer)
                                }
                            },
                        )
                    }
                }

                // 2. Filter Peserta
                item {
                    PosMawarCard {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Filter Peserta",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                BulkQrFilterMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = filterMode == mode,
                                        onClick = {
                                            filterMode = mode
                                            previewPageIndex = 0
                                        },
                                        label = { Text(mode.label) },
                                        modifier = Modifier.testTag("bulk_qr_filter_${mode.name.lowercase()}"),
                                    )
                                }
                            }
                            if (filterMode == BulkQrFilterMode.BALITA) {
                                Text(
                                    text = "Filter Balita mencakup peserta Bayi (0–11 bulan) dan Balita (1–5 tahun).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            // Pilihan RT saat mode BY_RT
                            if (filterMode == BulkQrFilterMode.BY_RT) {
                                if (availableRts.isEmpty()) {
                                    Text(
                                        text = "Belum ada data RT pada alamat/keluarga peserta.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        availableRts.forEach { rt ->
                                            val checked = rt in selectedRts
                                            FilterChip(
                                                selected = checked,
                                                onClick = {
                                                    selectedRts = if (checked) selectedRts - rt else selectedRts + rt
                                                    previewPageIndex = 0
                                                },
                                                label = { Text(rt) },
                                            )
                                        }
                                    }
                                }
                            }

                            // Pilihan manual peserta
                            if (filterMode == BulkQrFilterMode.MANUAL) {
                                OutlinedTextField(
                                    value = manualSearchQuery,
                                    onValueChange = { manualSearchQuery = it },
                                    placeholder = { Text("Cari nama atau kode peserta") },
                                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                val q = manualSearchQuery.trim().lowercase()
                                val manualList = availablePool
                                    .filter {
                                        q.isEmpty() ||
                                            it.fullName.lowercase().contains(q) ||
                                            it.participantCode.lowercase().contains(q)
                                    }
                                    .sortedBy { it.fullName.lowercase() }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    TextButton(
                                        onClick = {
                                            manualSelectedIds = manualList.map { it.participantId }.toSet()
                                            previewPageIndex = 0
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text("Pilih Semua (${manualList.size})")
                                    }
                                    TextButton(
                                        onClick = {
                                            manualSelectedIds = emptySet()
                                            previewPageIndex = 0
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text("Hapus Pilihan")
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    manualList.take(40).forEach { p ->
                                        val isChecked = p.participantId in manualSelectedIds
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    manualSelectedIds = if (isChecked) {
                                                        manualSelectedIds - p.participantId
                                                    } else {
                                                        manualSelectedIds + p.participantId
                                                    }
                                                    previewPageIndex = 0
                                                }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Checkbox(
                                                checked = isChecked,
                                                onCheckedChange = { checked ->
                                                    manualSelectedIds = if (checked) {
                                                        manualSelectedIds + p.participantId
                                                    } else {
                                                        manualSelectedIds - p.participantId
                                                    }
                                                    previewPageIndex = 0
                                                },
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = p.fullName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = "${p.participantCode} • ${p.primaryCategory}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    if (manualList.size > 40) {
                                        Text(
                                            text = "Menampilkan 40 dari ${manualList.size} peserta. Gunakan pencarian untuk menemukan peserta lain.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Sertakan peserta nonaktif (arsip)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = "${archivedParticipants.size} peserta arsip tersedia",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = includeArchived,
                                    onCheckedChange = {
                                        includeArchived = it
                                        previewPageIndex = 0
                                    },
                                    modifier = Modifier.testTag("bulk_qr_include_archived_switch"),
                                )
                            }
                        }
                    }
                }

                // 3. Pengaturan Jumlah QR & Halaman A4
                item {
                    PosMawarCard {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Pengaturan Halaman A4 & Layout",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Orientasi Kertas",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                BulkQrPageOrientation.entries.forEach { ori ->
                                    FilterChip(
                                        selected = orientation == ori,
                                        onClick = { orientation = ori },
                                        label = { Text(ori.label) },
                                        modifier = Modifier.testTag("bulk_qr_orient_${ori.name.lowercase()}"),
                                    )
                                }
                            }

                            Text(
                                text = "Jumlah QR per Halaman",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                BulkQrLayoutPreset.entries.forEach { p ->
                                    FilterChip(
                                        selected = preset == p,
                                        onClick = {
                                            preset = p
                                            if (p != BulkQrLayoutPreset.MANUAL) {
                                                manualCols = p.columns
                                                manualRows = p.rows
                                            }
                                            previewPageIndex = 0
                                        },
                                        label = { Text("${p.label} (${p.description})") },
                                        modifier = Modifier.testTag("bulk_qr_preset_${p.name.lowercase()}"),
                                    )
                                }
                            }

                            if (preset == BulkQrLayoutPreset.MANUAL) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CompactStepper(
                                        label = "Kolom",
                                        value = manualCols,
                                        range = 1..6,
                                        onValueChange = { manualCols = it; previewPageIndex = 0 },
                                        modifier = Modifier.weight(1f),
                                    )
                                    CompactStepper(
                                        label = "Baris",
                                        value = manualRows,
                                        range = 1..8,
                                        onValueChange = { manualRows = it; previewPageIndex = 0 },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            // Slider margin, jarak, ukuran QR, ukuran nama
                            LabeledSlider(
                                label = "Margin halaman: ${marginMm.roundToInt()} mm",
                                value = marginMm,
                                valueRange = 5f..25f,
                                onValueChange = { marginMm = it },
                            )
                            LabeledSlider(
                                label = "Jarak antar QR: ${spacingMm.roundToInt()} mm",
                                value = spacingMm,
                                valueRange = 2f..12f,
                                onValueChange = { spacingMm = it },
                            )
                            LabeledSlider(
                                label = "Ukuran tulisan nama: ${nameFontSizePt.roundToInt()} pt",
                                value = nameFontSizePt,
                                valueRange = 6f..14f,
                                onValueChange = { nameFontSizePt = it },
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Ukuran QR otomatis maksimal", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = useAutoQrSize,
                                    onCheckedChange = {
                                        useAutoQrSize = it
                                        if (!it) customQrSizeMm = metrics.maxAllowedQrMm
                                    },
                                )
                            }
                            if (!useAutoQrSize) {
                                LabeledSlider(
                                    label = "Ukuran QR manual: ${String.format(Locale.US, "%.0f", metrics.effectiveQrSizeMm)} mm (maks ${metrics.maxAllowedQrMm.roundToInt()} mm)",
                                    value = customQrSizeMm.coerceIn(12f, metrics.maxAllowedQrMm.coerceAtLeast(13f)),
                                    valueRange = 12f..metrics.maxAllowedQrMm.coerceAtLeast(13f),
                                    onValueChange = { customQrSizeMm = it },
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Tampilkan garis potong", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = showCutGuides, onCheckedChange = { showCutGuides = it })
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Tampilkan kode peserta", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = showParticipantCode, onCheckedChange = { showParticipantCode = it })
                            }
                        }
                    }
                }

                // Peringatan jika ukuran QR terlalu kecil untuk dipindai
                metrics.scannabilityWarning?.let { warning ->
                    item {
                        PosMawarStatusNotice(
                            title = "Peringatan Ukuran QR",
                            message = warning,
                            icon = Icons.Outlined.WarningAmber,
                            tone = BadgeTone.WARNING,
                            modifier = Modifier.testTag("bulk_qr_size_warning"),
                        )
                    }
                }

                // 4. Pratinjau Susunan Halaman A4
                item {
                    PosMawarCard(modifier = Modifier.testTag("bulk_qr_preview_card")) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Pratinjau Halaman A4",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (metrics.pageCount > 0) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = { if (safePreviewPage > 0) previewPageIndex = safePreviewPage - 1 },
                                            enabled = safePreviewPage > 0,
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                                                contentDescription = "Halaman sebelumnya",
                                            )
                                        }
                                        Text(
                                            text = "${safePreviewPage + 1} / ${metrics.pageCount}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        IconButton(
                                            onClick = { if (safePreviewPage < maxPageIndex) previewPageIndex = safePreviewPage + 1 },
                                            enabled = safePreviewPage < maxPageIndex,
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                                contentDescription = "Halaman berikutnya",
                                            )
                                        }
                                    }
                                }
                            }

                            if (selection.printableCards.isEmpty()) {
                                Text(
                                    text = "Belum ada QR peserta siap cetak pada filter ini.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 20.dp),
                                )
                            } else {
                                val startIdx = safePreviewPage * metrics.cardsPerPage
                                val endIdx = min(selection.printableCards.size, startIdx + metrics.cardsPerPage)
                                val pageCards = selection.printableCards.subList(startIdx, endIdx)
                                BulkQrA4PagePreview(
                                    pageCards = pageCards,
                                    metrics = metrics,
                                    posyanduName = posyanduName.ifBlank { "PosMawar" },
                                )
                            }
                        }
                    }
                }

                // 5. Tombol Buat PDF
                item {
                    Button(
                        onClick = { onGeneratePdf(selection.printableCards, metrics.config) },
                        enabled = selection.printableCards.isNotEmpty() && !isGeneratingPdf && !isBusyIssuingQr,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("bulk_qr_generate_pdf_button"),
                    ) {
                        if (isGeneratingPdf) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(generationProgressText ?: "Membuat PDF A4…")
                        } else {
                            Icon(Icons.Outlined.PictureAsPdf, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Buat PDF",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                // Aksi Simpan / Bagikan / Cetak setelah PDF berhasil dibuat
                if (generatedResult != null && generatedResult.outputFile?.exists() == true) {
                    item {
                        PosMawarCard(modifier = Modifier.testTag("bulk_qr_export_success")) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PosMawarBadge(text = "PDF SIAP", tone = BadgeTone.SUCCESS)
                                    Text(
                                        text = generatedFileName,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Text(
                                    text = "${generatedResult.cardCount} kartu QR • ${generatedResult.pageCount} halaman A4 • ${formatFileSizeKb(generatedResult.byteSize)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = onSavePdf,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("bulk_qr_save_pdf_button"),
                                    ) {
                                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Simpan PDF")
                                    }
                                    OutlinedButton(
                                        onClick = onSharePdf,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("bulk_qr_share_pdf_button"),
                                    ) {
                                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Bagikan")
                                    }
                                }
                                OutlinedButton(
                                    onClick = onPrintPdf,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("bulk_qr_print_pdf_button"),
                                ) {
                                    Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Cetak Langsung")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryMetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = PosMawarThemeTokens.semantic.primaryText,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CompactStepper(
    label: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = { if (value > range.first) onValueChange(value - 1) },
                enabled = value > range.first,
            ) {
                Icon(Icons.Outlined.Remove, contentDescription = "Kurangi $label")
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(
                onClick = { if (value < range.last) onValueChange(value + 1) },
                enabled = value < range.last,
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Tambah $label")
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
        )
    }
}

@Composable
private fun BulkQrA4PagePreview(
    pageCards: List<BulkQrCardItem>,
    metrics: BulkQrPdfLayoutMetrics,
    posyanduName: String,
) {
    val aspect = (metrics.pageWidthMm / metrics.pageHeightMm).coerceIn(0.5f, 2f)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .background(PosMawarWhite, RoundedCornerShape(6.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
            .padding(2.dp)
            .testTag("bulk_qr_a4_preview_canvas"),
    ) {
        val scale = maxWidth.value / metrics.pageWidthMm
        val scaleY = maxHeight.value / metrics.pageHeightMm
        val s = min(scale, scaleY)

        pageCards.forEachIndexed { slotIdx, card ->
            val col = slotIdx % metrics.config.columns
            val row = slotIdx / metrics.config.columns
            val leftDp = (metrics.config.marginMm + col * (metrics.cardWidthMm + metrics.config.spacingMm)) * s
            val topDp = (metrics.config.marginMm + row * (metrics.cardHeightMm + metrics.config.spacingMm)) * s
            val widthDp = (metrics.cardWidthMm * s).coerceAtLeast(16f)
            val heightDp = (metrics.cardHeightMm * s).coerceAtLeast(20f)
            val qrSizeDp = (metrics.effectiveQrSizeMm * s).coerceAtLeast(10f)

            Box(
                modifier = Modifier
                    .offset(x = leftDp.dp, y = topDp.dp)
                    .size(width = widthDp.dp, height = heightDp.dp)
                    .background(PosMawarWhite),
            ) {
                if (metrics.config.showCutGuides) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            color = Color(0xFFB8C7D4),
                            style = Stroke(
                                width = 1f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f),
                            ),
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = posyanduName.take(16),
                        fontSize = (metrics.headerReserveMm * s * 0.45f).coerceIn(4f, 8f).sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF006699),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(1.dp))
                    MiniQrPreviewCanvas(
                        payload = card.qrPayload,
                        modifier = Modifier.size(qrSizeDp.dp),
                    )
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = card.fullName,
                        fontSize = (metrics.config.nameFontSizePt * s * 0.35f).coerceIn(4.5f, 9f).sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF263746),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = listOf(card.categoryLabel, card.rtRwLabel).filter { it.isNotBlank() }.joinToString(" • "),
                        fontSize = (metrics.config.nameFontSizePt * s * 0.27f).coerceIn(4f, 7f).sp,
                        color = Color(0xFF4A5D6E),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniQrPreviewCanvas(
    payload: String,
    modifier: Modifier = Modifier,
) {
    val matrix = remember(payload) {
        runCatching {
            val hints = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 1,
            )
            QRCodeWriter().encode(payload.trim(), BarcodeFormat.QR_CODE, 0, 0, hints)
        }.getOrNull()
    }
    Canvas(modifier = modifier.background(PosMawarWhite)) {
        val m = matrix ?: return@Canvas
        val cell = min(size.width / m.width, size.height / m.height)
        for (y in 0 until m.height) {
            for (x in 0 until m.width) {
                if (m.get(x, y)) {
                    drawRect(
                        color = PosMawarPureBlack,
                        topLeft = Offset(x * cell, y * cell),
                        size = Size(cell + 0.3f, cell + 0.3f),
                    )
                }
            }
        }
    }
}

private fun formatFileSizeKb(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    return if (kb < 1024.0) {
        String.format(Locale.US, "%.1f KB", kb)
    } else {
        String.format(Locale.US, "%.2f MB", kb / 1024.0)
    }
}
