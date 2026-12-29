package com.example.core.qr

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.core.model.ParticipantCategory
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.Collator
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

enum class BulkQrFilterMode(val label: String) {
    ALL_ACTIVE("Semua Aktif"),
    BALITA("Balita"),
    IBU_HAMIL("Ibu Hamil"),
    IBU_MENYUSUI("Ibu Menyusui"),
    LANSIA("Lansia"),
    BY_RT("Berdasarkan RT"),
    MANUAL("Pilih Manual"),
}

enum class BulkQrPageOrientation(
    val label: String,
    val widthMm: Float,
    val heightMm: Float,
    val widthPt: Int,
    val heightPt: Int,
) {
    PORTRAIT("Portrait (210 × 297 mm)", 210f, 297f, 595, 842),
    LANDSCAPE("Landscape (297 × 210 mm)", 297f, 210f, 842, 595),
}

enum class BulkQrLayoutPreset(
    val columns: Int,
    val rows: Int,
    val label: String,
    val description: String,
) {
    GRID_2X3(2, 3, "2 × 3", "6 QR / halaman"),
    GRID_3X4(3, 4, "3 × 4", "12 QR / halaman"),
    GRID_4X5(4, 5, "4 × 5", "20 QR / halaman"),
    MANUAL(2, 3, "Manual", "Atur sendiri"),
}

data class BulkQrPdfConfig(
    val orientation: BulkQrPageOrientation = BulkQrPageOrientation.PORTRAIT,
    val preset: BulkQrLayoutPreset = BulkQrLayoutPreset.GRID_2X3,
    val columns: Int = 2,
    val rows: Int = 3,
    val marginMm: Float = 10f,
    val spacingMm: Float = 4f,
    val qrSizeOverrideMm: Float? = null,
    val nameFontSizePt: Float = 9f,
    val showCutGuides: Boolean = true,
    val showParticipantCode: Boolean = true,
) {
    fun normalized(): BulkQrPdfConfig {
        val safeCols = if (preset == BulkQrLayoutPreset.MANUAL) columns.coerceIn(1, 6) else preset.columns
        val safeRows = if (preset == BulkQrLayoutPreset.MANUAL) rows.coerceIn(1, 8) else preset.rows
        return copy(
            columns = safeCols,
            rows = safeRows,
            marginMm = marginMm.coerceIn(5f, 25f),
            spacingMm = spacingMm.coerceIn(2f, 12f),
            nameFontSizePt = nameFontSizePt.coerceIn(6f, 14f),
        )
    }
}

data class BulkQrCardItem(
    val participantId: String,
    val participantCode: String,
    val fullName: String,
    val categoryLabel: String,
    val rtRwLabel: String,
    val qrPayload: String,
    val isArchived: Boolean = false,
)

data class BulkQrPdfLayoutMetrics(
    val config: BulkQrPdfConfig,
    val pageWidthMm: Float,
    val pageHeightMm: Float,
    val pageWidthPt: Int,
    val pageHeightPt: Int,
    val cardWidthMm: Float,
    val cardHeightMm: Float,
    val cardPaddingMm: Float,
    val maxAllowedQrMm: Float,
    val effectiveQrSizeMm: Float,
    val quietZoneMm: Float,
    val headerReserveMm: Float,
    val textReserveMm: Float,
    val cardsPerPage: Int,
    val totalItems: Int,
    val pageCount: Int,
    val isQrTooSmallForScanning: Boolean,
    val scannabilityWarning: String?,
) {
    fun cardRectPt(slotIndexOnPage: Int): RectF {
        val col = slotIndexOnPage % config.columns
        val row = slotIndexOnPage / config.columns
        val leftMm = config.marginMm + col * (cardWidthMm + config.spacingMm)
        val topMm = config.marginMm + row * (cardHeightMm + config.spacingMm)
        return RectF(
            leftMm * BulkQrPdfLayoutCalculator.PT_PER_MM,
            topMm * BulkQrPdfLayoutCalculator.PT_PER_MM,
            (leftMm + cardWidthMm) * BulkQrPdfLayoutCalculator.PT_PER_MM,
            (topMm + cardHeightMm) * BulkQrPdfLayoutCalculator.PT_PER_MM,
        )
    }
}

object BulkQrPdfLayoutCalculator {
    const val PT_PER_MM = 72f / 25.4f
    const val MIN_RECOMMENDED_QR_MM = 25f
    const val MIN_HARD_QR_MM = 12f

    fun calculate(rawConfig: BulkQrPdfConfig, itemCount: Int): BulkQrPdfLayoutMetrics {
        val cfg = rawConfig.normalized()
        val pageW = cfg.orientation.widthMm
        val pageH = cfg.orientation.heightMm
        val usableW = max(20f, pageW - cfg.marginMm * 2f - cfg.spacingMm * (cfg.columns - 1))
        val usableH = max(20f, pageH - cfg.marginMm * 2f - cfg.spacingMm * (cfg.rows - 1))
        val cardW = usableW / cfg.columns
        val cardH = usableH / cfg.rows
        val cardPad = min(3.5f, min(cardW, cardH) * 0.06f).coerceAtLeast(1.2f)
        val headerReserve = min(6.5f, cardH * 0.08f).coerceAtLeast(3.0f)

        val nameLineMm = (cfg.nameFontSizePt / PT_PER_MM) * 1.25f
        val subLineMm = (max(5.5f, cfg.nameFontSizePt - 2.2f) / PT_PER_MM) * 1.22f
        val textLinesCount = if (cfg.showParticipantCode) 3 else 2
        val desiredTextReserve = nameLineMm * 2f + subLineMm * textLinesCount + 2.5f
        val textReserve = desiredTextReserve.coerceIn(cardH * 0.24f, cardH * 0.42f)

        val availQrW = max(MIN_HARD_QR_MM, cardW - cardPad * 2f)
        val availQrH = max(MIN_HARD_QR_MM, cardH - cardPad * 2f - headerReserve - textReserve)
        val maxAllowedQr = max(MIN_HARD_QR_MM, min(availQrW, availQrH))
        val effectiveQr = cfg.qrSizeOverrideMm?.coerceIn(MIN_HARD_QR_MM, maxAllowedQr) ?: maxAllowedQr
        val quietZone = (effectiveQr * 0.08f).coerceAtLeast(1.2f)

        val perPage = (cfg.columns * cfg.rows).coerceAtLeast(1)
        val safeItems = itemCount.coerceAtLeast(0)
        val pages = if (safeItems == 0) 0 else ceil(safeItems.toDouble() / perPage.toDouble()).toInt()
        val tooSmall = effectiveQr < MIN_RECOMMENDED_QR_MM
        val warning = if (tooSmall) {
            val formatted = String.format(Locale.US, "%.1f", effectiveQr)
            "Ukuran QR sekitar $formatted mm terlalu kecil untuk pemindaian optimal (minimal 25 mm). Kurangi jumlah QR per halaman atau perkecil margin."
        } else {
            null
        }

        return BulkQrPdfLayoutMetrics(
            config = cfg,
            pageWidthMm = pageW,
            pageHeightMm = pageH,
            pageWidthPt = cfg.orientation.widthPt,
            pageHeightPt = cfg.orientation.heightPt,
            cardWidthMm = cardW,
            cardHeightMm = cardH,
            cardPaddingMm = cardPad,
            maxAllowedQrMm = maxAllowedQr,
            effectiveQrSizeMm = effectiveQr,
            quietZoneMm = quietZone,
            headerReserveMm = headerReserve,
            textReserveMm = textReserve,
            cardsPerPage = perPage,
            totalItems = safeItems,
            pageCount = pages,
            isQrTooSmallForScanning = tooSmall,
            scannabilityWarning = warning,
        )
    }
}

data class BulkQrFilterSelectionResult(
    val selectedParticipants: List<ParticipantEntity>,
    val printableCards: List<BulkQrCardItem>,
    val missingQrParticipantIds: List<String>,
)

object BulkQrParticipantFilterHelper {
    private val idCollator = Collator.getInstance(Locale("id", "ID")).apply {
        strength = Collator.SECONDARY
    }

    fun extractRtLabel(family: FamilyEntity?, participant: ParticipantEntity): String? {
        val rawRt = family?.rt?.trim()?.removePrefix("RT")?.removePrefix("rt")?.trim().orEmpty()
        if (rawRt.isNotEmpty()) {
            return "RT ${rawRt.padStart(2, '0')}"
        }
        val addr = (family?.address ?: participant.address).trim()
        val match = Regex("""\bRT\s*0*(\d{1,3})\b""", RegexOption.IGNORE_CASE).find(addr)
        return match?.groupValues?.getOrNull(1)?.let { "RT ${it.padStart(2, '0')}" }
    }

    fun extractAvailableRtOptions(
        participants: List<ParticipantEntity>,
        families: List<FamilyEntity>,
    ): List<String> {
        val familyMap = families.associateBy { it.familyId }
        return participants
            .mapNotNull { p -> extractRtLabel(p.familyId?.let { familyMap[it] }, p) }
            .distinct()
            .sorted()
    }

    fun resolveSelection(
        activeParticipants: List<ParticipantEntity>,
        archivedParticipants: List<ParticipantEntity>,
        families: List<FamilyEntity>,
        activeQrByParticipantId: Map<String, ParticipantQrEntity>,
        filterMode: BulkQrFilterMode,
        includeArchived: Boolean,
        selectedRts: Set<String>,
        manualParticipantIds: Set<String>,
        searchQuery: String = "",
    ): BulkQrFilterSelectionResult {
        val familyMap = families.associateBy { it.familyId }
        val pool = (if (includeArchived) activeParticipants + archivedParticipants else activeParticipants)
            .distinctBy { it.participantId }

        val filtered = pool.filter { p ->
            when (filterMode) {
                BulkQrFilterMode.ALL_ACTIVE -> true
                BulkQrFilterMode.BALITA ->
                    p.primaryCategory == ParticipantCategory.BALITA.name ||
                        p.primaryCategory == ParticipantCategory.BAYI.name
                BulkQrFilterMode.IBU_HAMIL -> p.primaryCategory == ParticipantCategory.IBU_HAMIL.name
                BulkQrFilterMode.IBU_MENYUSUI -> p.primaryCategory == ParticipantCategory.IBU_NIFAS_MENYUSUI.name
                BulkQrFilterMode.LANSIA -> p.primaryCategory == ParticipantCategory.LANSIA.name
                BulkQrFilterMode.BY_RT -> {
                    val rt = extractRtLabel(p.familyId?.let { familyMap[it] }, p)
                    selectedRts.isNotEmpty() && rt != null && rt in selectedRts
                }
                BulkQrFilterMode.MANUAL -> p.participantId in manualParticipantIds
            }
        }.let { list ->
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty() || filterMode == BulkQrFilterMode.MANUAL) {
                list
            } else {
                list.filter {
                    it.fullName.lowercase().contains(q) || it.participantCode.lowercase().contains(q)
                }
            }
        }.sortedWith { a, b ->
            val cmp = idCollator.compare(a.fullName.trim(), b.fullName.trim())
            if (cmp != 0) cmp else a.participantCode.compareTo(b.participantCode)
        }

        val printable = mutableListOf<BulkQrCardItem>()
        val missingIds = mutableListOf<String>()

        filtered.forEach { participant ->
            val family = participant.familyId?.let { familyMap[it] }
            val qr = activeQrByParticipantId[participant.participantId]
            val token = qr?.qrToken?.trim().orEmpty()
            if (qr != null && qr.isActive && !qr.isDeleted && ParticipantQrCardExporter.isValidParticipantQrPayload(token)) {
                val category = ParticipantCategory.entries.firstOrNull { it.name == participant.primaryCategory }
                val rtRw = ParticipantQrCardExporter.formatRtRwLabel(
                    rt = family?.rt,
                    rw = family?.rw,
                    fallbackAddress = family?.address ?: participant.address,
                )
                printable += BulkQrCardItem(
                    participantId = participant.participantId,
                    participantCode = participant.participantCode,
                    fullName = participant.fullName.trim(),
                    categoryLabel = category?.shortLabel ?: participant.primaryCategory,
                    rtRwLabel = rtRw,
                    qrPayload = token,
                    isArchived = participant.isDeleted,
                )
            } else {
                missingIds += participant.participantId
            }
        }

        return BulkQrFilterSelectionResult(
            selectedParticipants = filtered,
            printableCards = printable,
            missingQrParticipantIds = missingIds,
        )
    }
}

data class BulkQrPdfGenerationResult(
    val outputFile: File?,
    val pageCount: Int,
    val cardCount: Int,
    val byteSize: Long,
    val metrics: BulkQrPdfLayoutMetrics,
    val usedFallbackRenderer: Boolean,
)

/**
 * Generator PDF A4 massal untuk Kartu QR Peserta PosMawar.
 * - Murni lokal/offline tanpa internet.
 * - QR dirender sebagai vektor tajam (`drawRect` / PDF path `re f`) tanpa kompresi buram.
 * - Tidak pernah memuat seluruh bitmap peserta ke memori; dirender bertahap halaman demi halaman.
 * - Hanya menerima payload peserta `POSMAWAR:PID:<uuid_hex>` tanpa PII.
 */
object BulkParticipantQrPdfGenerator {

    fun defaultFileName(isoDate: String): String {
        val cleanDate = isoDate.trim().replace(Regex("[^0-9-]"), "").ifEmpty { "export" }
        return "QR_Peserta_PosMawar_$cleanDate.pdf"
    }

    fun generateToFile(
        outputFile: File,
        items: List<BulkQrCardItem>,
        config: BulkQrPdfConfig,
        posyanduName: String = "PosMawar",
        onProgress: ((currentPage: Int, totalPages: Int) -> Unit)? = null,
    ): BulkQrPdfGenerationResult {
        val safeItems = sanitizeAndValidateItems(items)
        val metrics = BulkQrPdfLayoutCalculator.calculate(config, safeItems.size)
        require(safeItems.isNotEmpty()) { "Tidak ada QR peserta valid untuk diekspor ke PDF." }

        outputFile.parentFile?.mkdirs()
        var usedFallback = false
        val tmpFile = File(outputFile.parentFile, "${outputFile.name}.tmp")
        try {
            try {
                FileOutputStream(tmpFile).use { fos ->
                    renderWithAndroidPdfDocument(
                        outputStream = fos,
                        items = safeItems,
                        metrics = metrics,
                        posyanduName = posyanduName,
                        onProgress = onProgress,
                    )
                }
            } catch (_: Throwable) {
                usedFallback = true
                FileOutputStream(tmpFile).use { fos ->
                    renderWithVectorPdf14Fallback(
                        outputStream = fos,
                        items = safeItems,
                        metrics = metrics,
                        posyanduName = posyanduName,
                        onProgress = onProgress,
                    )
                }
            }
            if (!tmpFile.renameTo(outputFile)) {
                tmpFile.copyTo(outputFile, overwrite = true)
                tmpFile.delete()
            }
        } catch (ex: Exception) {
            tmpFile.delete()
            throw ex
        }

        return BulkQrPdfGenerationResult(
            outputFile = outputFile,
            pageCount = metrics.pageCount,
            cardCount = safeItems.size,
            byteSize = outputFile.length(),
            metrics = metrics,
            usedFallbackRenderer = usedFallback,
        )
    }

    fun generateToByteArray(
        items: List<BulkQrCardItem>,
        config: BulkQrPdfConfig,
        posyanduName: String = "PosMawar",
        onProgress: ((currentPage: Int, totalPages: Int) -> Unit)? = null,
    ): Pair<ByteArray, BulkQrPdfGenerationResult> {
        val safeItems = sanitizeAndValidateItems(items)
        val metrics = BulkQrPdfLayoutCalculator.calculate(config, safeItems.size)
        require(safeItems.isNotEmpty()) { "Tidak ada QR peserta valid untuk diekspor ke PDF." }

        val out = ByteArrayOutputStream()
        var usedFallback = false
        try {
            renderWithAndroidPdfDocument(
                outputStream = out,
                items = safeItems,
                metrics = metrics,
                posyanduName = posyanduName,
                onProgress = onProgress,
            )
        } catch (_: Throwable) {
            out.reset()
            usedFallback = true
            renderWithVectorPdf14Fallback(
                outputStream = out,
                items = safeItems,
                metrics = metrics,
                posyanduName = posyanduName,
                onProgress = onProgress,
            )
        }
        val bytes = out.toByteArray()
        return bytes to BulkQrPdfGenerationResult(
            outputFile = null,
            pageCount = metrics.pageCount,
            cardCount = safeItems.size,
            byteSize = bytes.size.toLong(),
            metrics = metrics,
            usedFallbackRenderer = usedFallback,
        )
    }

    private fun sanitizeAndValidateItems(items: List<BulkQrCardItem>): List<BulkQrCardItem> {
        val deduped = items.distinctBy { it.participantId }
        deduped.forEach { item ->
            require(ParticipantQrCardExporter.isValidParticipantQrPayload(item.qrPayload)) {
                "Payload QR tidak valid untuk peserta '${item.fullName}'. Hanya POSMAWAR:PID yang diizinkan."
            }
        }
        return deduped
    }

    private fun renderWithAndroidPdfDocument(
        outputStream: OutputStream,
        items: List<BulkQrCardItem>,
        metrics: BulkQrPdfLayoutMetrics,
        posyanduName: String,
        onProgress: ((currentPage: Int, totalPages: Int) -> Unit)?,
    ) {
        val pdfDoc = PdfDocument()
        try {
            val ptPerMm = BulkQrPdfLayoutCalculator.PT_PER_MM
            val bgWhitePaint = Paint().apply {
                style = Paint.Style.FILL
                color = Color.WHITE
            }
            val qrBlackPaint = Paint().apply {
                style = Paint.Style.FILL
                color = Color.BLACK
                isAntiAlias = false
            }
            val cutGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = Color.parseColor("#B8C7D4")
                strokeWidth = 0.6f
                pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
            }
            val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = Color.parseColor("#0095D9")
            }
            val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#006699")
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                textSize = (metrics.headerReserveMm * ptPerMm * 0.42f).coerceIn(5.0f, 8.5f)
            }
            val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#263746")
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                textSize = metrics.config.nameFontSizePt
            }
            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#4A5D6E")
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                textAlign = Paint.Align.CENTER
                textSize = max(5.2f, metrics.config.nameFontSizePt - 2.1f)
            }
            val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#6B7C8C")
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                textAlign = Paint.Align.CENTER
                textSize = max(4.8f, metrics.config.nameFontSizePt - 2.6f)
            }
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#8A99A8")
                textAlign = Paint.Align.RIGHT
                textSize = 6.5f
            }

            val totalPages = metrics.pageCount
            for (pageIndex in 0 until totalPages) {
                val pageInfo = PdfDocument.PageInfo.Builder(
                    metrics.pageWidthPt,
                    metrics.pageHeightPt,
                    pageIndex + 1,
                ).create()
                val page = pdfDoc.startPage(pageInfo)
                val canvas: Canvas = page.canvas
                canvas.drawColor(Color.WHITE)

                val startIdx = pageIndex * metrics.cardsPerPage
                val endIdx = min(items.size, startIdx + metrics.cardsPerPage)
                for (itemIdx in startIdx until endIdx) {
                    val slotIdx = itemIdx - startIdx
                    val rect = metrics.cardRectPt(slotIdx)
                    drawCardOnCanvas(
                        canvas = canvas,
                        rect = rect,
                        item = items[itemIdx],
                        metrics = metrics,
                        posyanduName = posyanduName,
                        bgWhitePaint = bgWhitePaint,
                        qrBlackPaint = qrBlackPaint,
                        cutGuidePaint = cutGuidePaint,
                        accentPaint = accentPaint,
                        headerPaint = headerPaint,
                        namePaint = namePaint,
                        metaPaint = metaPaint,
                        codePaint = codePaint,
                    )
                }

                // Footer halaman ringkas di luar area kartu
                val footerY = metrics.pageHeightPt - max(6f, metrics.config.marginMm * ptPerMm * 0.4f)
                val footerX = metrics.pageWidthPt - metrics.config.marginMm * ptPerMm
                canvas.drawText(
                    "$posyanduName • Halaman ${pageIndex + 1} / $totalPages",
                    footerX,
                    footerY,
                    footerPaint,
                )

                pdfDoc.finishPage(page)
                onProgress?.invoke(pageIndex + 1, totalPages)
            }
            pdfDoc.writeTo(outputStream)
        } finally {
            runCatching { pdfDoc.close() }
        }
    }

    private fun drawCardOnCanvas(
        canvas: Canvas,
        rect: RectF,
        item: BulkQrCardItem,
        metrics: BulkQrPdfLayoutMetrics,
        posyanduName: String,
        bgWhitePaint: Paint,
        qrBlackPaint: Paint,
        cutGuidePaint: Paint,
        accentPaint: Paint,
        headerPaint: Paint,
        namePaint: Paint,
        metaPaint: Paint,
        codePaint: Paint,
    ) {
        val ptPerMm = BulkQrPdfLayoutCalculator.PT_PER_MM
        val padPt = metrics.cardPaddingMm * ptPerMm
        val headerPt = metrics.headerReserveMm * ptPerMm
        val qrSizePt = metrics.effectiveQrSizeMm * ptPerMm
        val centerX = rect.centerX()

        canvas.drawRect(rect, bgWhitePaint)
        if (metrics.config.showCutGuides) {
            canvas.drawRect(rect, cutGuidePaint)
        }

        // Garis aksen tipis hemat tinta
        val barH = 1.6f
        val barW = min(rect.width() * 0.42f, 48f)
        canvas.drawRect(
            centerX - barW / 2f,
            rect.top + padPt * 0.55f,
            centerX + barW / 2f,
            rect.top + padPt * 0.55f + barH,
            accentPaint,
        )

        // Header kecil PosMawar
        val brand = posyanduName.trim().ifEmpty { "PosMawar" }.take(28)
        canvas.drawText(brand, centerX, rect.top + padPt * 0.55f + barH + headerPt * 0.62f, headerPaint)

        // QR Code vektor murni hitam di atas putih dengan quiet zone memadai
        val qrTop = rect.top + padPt + headerPt
        val qrLeft = centerX - qrSizePt / 2f
        val matrix = encodeMinimalQrMatrix(item.qrPayload)
        val quietModules = 3
        val totalModules = matrix.width + quietModules * 2
        val modulePt = qrSizePt / totalModules.toFloat()
        val matrixLeft = qrLeft + quietModules * modulePt
        val matrixTop = qrTop + quietModules * modulePt

        // Latar quiet zone putih bersih
        canvas.drawRect(qrLeft, qrTop, qrLeft + qrSizePt, qrTop + qrSizePt, bgWhitePaint)
        for (y in 0 until matrix.height) {
            var x = 0
            while (x < matrix.width) {
                if (matrix.get(x, y)) {
                    val runStart = x
                    while (x < matrix.width && matrix.get(x, y)) x++
                    val rLeft = matrixLeft + runStart * modulePt
                    val rRight = matrixLeft + x * modulePt
                    val rTop = matrixTop + y * modulePt
                    val rBottom = rTop + modulePt + 0.05f
                    canvas.drawRect(rLeft, rTop, rRight, rBottom, qrBlackPaint)
                } else {
                    x++
                }
            }
        }

        // Teks di bawah QR: Nama, Kategori, RT/RW, Kode peserta (dibatasi aman dalam kartu)
        val maxTextW = max(20f, rect.width() - padPt * 2f)
        var textY = qrTop + qrSizePt + namePaint.textSize * 1.1f
        val bottomLimit = rect.bottom - padPt * 0.6f

        val nameLines = wrapTextToLines(item.fullName, namePaint, maxTextW, maxLines = 2)
        for (line in nameLines) {
            if (textY > bottomLimit) break
            canvas.drawText(line, centerX, textY, namePaint)
            textY += namePaint.textSize * 1.18f
        }

        val catLine = fitSingleLine(item.categoryLabel, metaPaint, maxTextW)
        if (textY <= bottomLimit && catLine.isNotEmpty()) {
            canvas.drawText(catLine, centerX, textY, metaPaint)
            textY += metaPaint.textSize * 1.18f
        }

        if (item.rtRwLabel.isNotBlank() && textY <= bottomLimit) {
            val rtLine = fitSingleLine(item.rtRwLabel, metaPaint, maxTextW)
            canvas.drawText(rtLine, centerX, textY, metaPaint)
            textY += metaPaint.textSize * 1.18f
        }

        if (metrics.config.showParticipantCode && item.participantCode.isNotBlank() && textY <= bottomLimit) {
            val codeLine = fitSingleLine(item.participantCode, codePaint, maxTextW)
            canvas.drawText(codeLine, centerX, textY, codePaint)
        }
    }

    /**
     * Fallback pembuat dokumen PDF 1.4 multi-halaman berbasis vektor murni (tanpa bitmap)
     * yang kompatibel dengan penampil PDF standar dan lingkungan pengujian JVM/Robolectric.
     */
    internal fun renderWithVectorPdf14Fallback(
        outputStream: OutputStream,
        items: List<BulkQrCardItem>,
        metrics: BulkQrPdfLayoutMetrics,
        posyanduName: String,
        onProgress: ((currentPage: Int, totalPages: Int) -> Unit)? = null,
    ) {
        val pageW = metrics.pageWidthPt
        val pageH = metrics.pageHeightPt
        val totalPages = metrics.pageCount
        val ptPerMm = BulkQrPdfLayoutCalculator.PT_PER_MM

        val objects = mutableListOf<ByteArray>()
        fun addObj(content: String): Int {
            objects.add(content.toByteArray(Charsets.ISO_8859_1))
            return objects.size
        }

        // Reserve obj 1 (Catalog), 2 (Pages), 3 (Helvetica), 4 (Helvetica-Bold)
        objects.add(ByteArray(0))
        objects.add(ByteArray(0))
        val fontRegularId = addObj("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        val fontBoldId = addObj("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>")

        val pageObjectIds = mutableListOf<Int>()

        for (pageIndex in 0 until totalPages) {
            val sb = StringBuilder(8192)
            // Latar putih halaman penuh
            sb.append("1 1 1 rg 0 0 $pageW $pageH re f\n")

            val startIdx = pageIndex * metrics.cardsPerPage
            val endIdx = min(items.size, startIdx + metrics.cardsPerPage)
            for (itemIdx in startIdx until endIdx) {
                val slotIdx = itemIdx - startIdx
                val item = items[itemIdx]
                val rect = metrics.cardRectPt(slotIdx)
                val padPt = metrics.cardPaddingMm * ptPerMm
                val headerPt = metrics.headerReserveMm * ptPerMm
                val qrSizePt = metrics.effectiveQrSizeMm * ptPerMm
                val cx = (rect.left + rect.right) / 2f

                // PDF origin berada di kiri-bawah, sehingga konversi y = pageH - yTopDown
                val yCardBottom = pageH - rect.bottom
                if (metrics.config.showCutGuides) {
                    sb.append(
                        String.format(
                            Locale.US,
                            "0.72 0.78 0.83 RG 0.6 w [3 2] 0 d %.2f %.2f %.2f %.2f re S [] 0 d\n",
                            rect.left, yCardBottom, rect.width(), rect.height(),
                        ),
                    )
                }

                // Garis aksen biru tipis
                val barW = min(rect.width() * 0.42f, 48f)
                val barTop = rect.top + padPt * 0.55f
                sb.append(
                    String.format(
                        Locale.US,
                        "0 0.584 0.851 rg %.2f %.2f %.2f 1.6 re f\n",
                        cx - barW / 2f, pageH - barTop - 1.6f, barW,
                    ),
                )

                // Header kecil
                val brand = sanitizePdfText(posyanduName.trim().ifEmpty { "PosMawar" }.take(28))
                val brandSize = (headerPt * 0.42f).coerceIn(5.0f, 8.5f)
                val brandY = pageH - (barTop + 1.6f + headerPt * 0.62f)
                appendCenteredPdfText(sb, "F2", brandSize, cx, brandY, brand, "0 0.40 0.60")

                // QR vektor murni hitam
                val qrTop = rect.top + padPt + headerPt
                val qrLeft = cx - qrSizePt / 2f
                val matrix = encodeMinimalQrMatrix(item.qrPayload)
                val quietModules = 3
                val modulePt = qrSizePt / (matrix.width + quietModules * 2).toFloat()
                val matLeft = qrLeft + quietModules * modulePt
                val matTop = qrTop + quietModules * modulePt

                sb.append("0 0 0 rg\n")
                for (y in 0 until matrix.height) {
                    var x = 0
                    while (x < matrix.width) {
                        if (matrix.get(x, y)) {
                            val runStart = x
                            while (x < matrix.width && matrix.get(x, y)) x++
                            val rx = matLeft + runStart * modulePt
                            val rw = (x - runStart) * modulePt
                            val ry = pageH - (matTop + (y + 1) * modulePt)
                            sb.append(String.format(Locale.US, "%.2f %.2f %.2f %.2f re f\n", rx, ry, rw, modulePt))
                        } else {
                            x++
                        }
                    }
                }

                // Teks nama, kategori, RT/RW, kode peserta
                val namePt = metrics.config.nameFontSizePt
                val metaPt = max(5.2f, namePt - 2.1f)
                val approxMaxChars = max(8, floor((rect.width() - padPt * 2f) / (namePt * 0.54f)).toInt())
                val nameLines = wrapByChars(item.fullName, approxMaxChars, 2)
                var textTop = qrTop + qrSizePt + namePt * 1.15f
                val bottomLimit = rect.bottom - padPt * 0.5f

                nameLines.forEach { line ->
                    if (textTop <= bottomLimit) {
                        appendCenteredPdfText(sb, "F2", namePt, cx, pageH - textTop, sanitizePdfText(line), "0.149 0.216 0.275")
                        textTop += namePt * 1.18f
                    }
                }
                if (textTop <= bottomLimit) {
                    appendCenteredPdfText(sb, "F1", metaPt, cx, pageH - textTop, sanitizePdfText(item.categoryLabel), "0.29 0.365 0.431")
                    textTop += metaPt * 1.2f
                }
                if (item.rtRwLabel.isNotBlank() && textTop <= bottomLimit) {
                    appendCenteredPdfText(sb, "F1", metaPt, cx, pageH - textTop, sanitizePdfText(item.rtRwLabel), "0.29 0.365 0.431")
                    textTop += metaPt * 1.2f
                }
                if (metrics.config.showParticipantCode && item.participantCode.isNotBlank() && textTop <= bottomLimit) {
                    appendCenteredPdfText(sb, "F1", max(4.8f, namePt - 2.6f), cx, pageH - textTop, sanitizePdfText(item.participantCode), "0.42 0.49 0.55")
                }
            }

            // Footer halaman
            val footerText = sanitizePdfText("$posyanduName - Halaman ${pageIndex + 1} / $totalPages")
            val footerX = pageW - metrics.config.marginMm * ptPerMm - footerText.length * 3.1f
            val footerY = max(6f, metrics.config.marginMm * ptPerMm * 0.4f)
            sb.append(
                String.format(
                    Locale.US,
                    "BT /F1 6.5 Tf 0.54 0.60 0.66 rg %.2f %.2f Td (%s) Tj ET\n",
                    max(metrics.config.marginMm * ptPerMm, footerX),
                    footerY,
                    escapePdfLiteral(footerText),
                ),
            )

            val streamBytes = sb.toString().toByteArray(Charsets.ISO_8859_1)
            val contentId = addObj("<< /Length ${streamBytes.size} >>\nstream\n${String(streamBytes, Charsets.ISO_8859_1)}endstream")
            val pageId = addObj(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageW $pageH] " +
                    "/Resources << /Font << /F1 $fontRegularId 0 R /F2 $fontBoldId 0 R >> >> " +
                    "/Contents $contentId 0 R >>",
            )
            pageObjectIds.add(pageId)
            onProgress?.invoke(pageIndex + 1, totalPages)
        }

        objects[0] = "<< /Type /Catalog /Pages 2 0 R >>".toByteArray(Charsets.ISO_8859_1)
        val kids = pageObjectIds.joinToString(" ") { "$it 0 R" }
        objects[1] = "<< /Type /Pages /Kids [$kids] /Count ${pageObjectIds.size} >>".toByteArray(Charsets.ISO_8859_1)

        val pdfOut = ByteArrayOutputStream(16_384)
        fun writeAscii(s: String) = pdfOut.write(s.toByteArray(Charsets.ISO_8859_1))

        writeAscii("%PDF-1.4\n")
        pdfOut.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

        val offsets = IntArray(objects.size + 1)
        objects.forEachIndexed { idx, bytes ->
            val objNum = idx + 1
            offsets[objNum] = pdfOut.size()
            writeAscii("$objNum 0 obj\n")
            pdfOut.write(bytes)
            writeAscii("\nendobj\n")
        }

        val xrefOffset = pdfOut.size()
        writeAscii("xref\n0 ${objects.size + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for (i in 1..objects.size) {
            writeAscii(String.format(Locale.US, "%010d 00000 n \n", offsets[i]))
        }
        writeAscii("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        outputStream.write(pdfOut.toByteArray())
    }

    private fun encodeMinimalQrMatrix(payload: String): com.google.zxing.common.BitMatrix {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 0,
        )
        return QRCodeWriter().encode(payload.trim(), BarcodeFormat.QR_CODE, 0, 0, hints)
    }

    private fun wrapTextToLines(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return listOf("")
        val words = clean.split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = candidate
            } else {
                if (current.isNotEmpty()) lines.add(current)
                current = word
                if (lines.size == maxLines - 1) break
            }
        }
        if (current.isNotEmpty() && lines.size < maxLines) {
            lines.add(current)
        }
        if (lines.isNotEmpty()) {
            lines[lines.lastIndex] = fitSingleLine(lines.last(), paint, maxWidth)
        }
        return lines
    }

    private fun fitSingleLine(text: String, paint: Paint, maxWidth: Float): String {
        val clean = text.trim()
        if (paint.measureText(clean) <= maxWidth) return clean
        var trimmed = clean
        while (trimmed.length > 2 && paint.measureText("$trimmed…") > maxWidth) {
            trimmed = trimmed.dropLast(1)
        }
        return "$trimmed…"
    }

    private fun wrapByChars(text: String, maxChars: Int, maxLines: Int): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return listOf("")
        val words = clean.split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (candidate.length <= maxChars) {
                current = candidate
            } else {
                if (current.isNotEmpty()) lines.add(current)
                current = if (word.length > maxChars) word.take(maxChars - 1) + "." else word
                if (lines.size == maxLines - 1) break
            }
        }
        if (current.isNotEmpty() && lines.size < maxLines) {
            lines.add(current.take(maxChars))
        }
        return lines
    }

    private fun appendCenteredPdfText(
        sb: StringBuilder,
        fontKey: String,
        fontSizePt: Float,
        centerX: Float,
        baselineY: Float,
        text: String,
        rgb: String,
    ) {
        val estWidth = text.length * fontSizePt * 0.5f
        val x = max(2f, centerX - estWidth / 2f)
        sb.append(
            String.format(
                Locale.US,
                "BT /%s %.2f Tf %s rg %.2f %.2f Td (%s) Tj ET\n",
                fontKey, fontSizePt, rgb, x, baselineY, escapePdfLiteral(text),
            ),
        )
    }

    private fun sanitizePdfText(input: String): String {
        return input
            .replace("•", "-")
            .replace("–", "-")
            .replace("—", "-")
            .replace("…", "...")
            .map { ch -> if (ch.code in 32..126) ch else ' ' }
            .joinToString("")
            .trim()
    }

    private fun escapePdfLiteral(input: String): String {
        return input
            .replace("\\", "\\\\")
            .replace("(", "\\(")
            .replace(")", "\\)")
    }
}
