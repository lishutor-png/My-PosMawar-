package com.example.core.qr

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Data tampilan Kartu QR Peserta PosMawar.
 * CATATAN KEAMANAN: `qrPayload` WAJIB hanya berformat `POSMAWAR:PID:<uuid_hex>`
 * tanpa NIK, nama, alamat, nomor HP, atau data kesehatan.
 */
data class ParticipantQrCardData(
    val participantId: String,
    val qrPayload: String,
    val fullName: String,
    val rtRwLabel: String,
    val posyanduName: String = "",
    val posyanduRegion: String = "",
)

object ParticipantQrCardExporter {

    private val PARTICIPANT_QR_REGEX = Regex("^POSMAWAR:PID:[A-Za-z0-9_-]{8,128}$")
    const val QR_EXPORT_SUBDIR = "qr_exports"

    const val CARD_WIDTH_PX = 1080
    const val CARD_HEIGHT_PX = 1480

    // Ukuran halaman PDF A6 proporsional (105 mm x 148 mm dalam poin 72 DPI)
    const val PDF_PAGE_WIDTH_PT = 298
    const val PDF_PAGE_HEIGHT_PT = 420

    fun isValidParticipantQrPayload(payload: String): Boolean {
        return PARTICIPANT_QR_REGEX.matches(payload.trim())
    }

    /**
     * Format label RT/RW yang rapi dari data keluarga atau alamat peserta.
     */
    fun formatRtRwLabel(rt: String?, rw: String?, fallbackAddress: String? = null): String {
        val cleanRt = rt?.trim()?.removePrefix("RT")?.removePrefix("rt")?.trim().orEmpty()
        val cleanRw = rw?.trim()?.removePrefix("RW")?.removePrefix("rw")?.trim().orEmpty()

        if (cleanRt.isNotEmpty() || cleanRw.isNotEmpty()) {
            val rtPart = if (cleanRt.isNotEmpty()) "RT ${cleanRt.padStart(2, '0')}" else null
            val rwPart = if (cleanRw.isNotEmpty()) "RW ${cleanRw.padStart(2, '0')}" else null
            return listOfNotNull(rtPart, rwPart).joinToString(" / ")
        }

        val addr = fallbackAddress?.trim().orEmpty()
        val rtMatch = Regex("""\bRT\s*0*(\d{1,3})\b""", RegexOption.IGNORE_CASE).find(addr)?.groupValues?.getOrNull(1)
        val rwMatch = Regex("""\bRW\s*0*(\d{1,3})\b""", RegexOption.IGNORE_CASE).find(addr)?.groupValues?.getOrNull(1)
        if (rtMatch != null || rwMatch != null) {
            val rtPart = rtMatch?.let { "RT ${it.padStart(2, '0')}" }
            val rwPart = rwMatch?.let { "RW ${it.padStart(2, '0')}" }
            return listOfNotNull(rtPart, rwPart).joinToString(" / ")
        }
        return ""
    }

    /**
     * Normalisasi nomor telepon Indonesia untuk WhatsApp:
     * - `0812-3456-7890` -> `6281234567890`
     * - `+62 812 3456 7890` -> `6281234567890`
     * - `81234567890` -> `6281234567890`
     * Mengembalikan null jika format tidak valid.
     */
    fun normalizeIndonesianPhoneForWhatsApp(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var cleaned = raw.trim()
            .replace(" ", "")
            .replace("-", "")
            .replace(".", "")
            .replace("(", "")
            .replace(")", "")
        if (cleaned.startsWith("+")) {
            cleaned = cleaned.substring(1)
        }
        if (cleaned.isEmpty() || !cleaned.all { it.isDigit() }) return null

        val normalized = when {
            cleaned.startsWith("62") -> cleaned
            cleaned.startsWith("0") -> "62${cleaned.substring(1)}"
            cleaned.startsWith("8") -> "62$cleaned"
            else -> return null
        }

        val nationalDigits = normalized.removePrefix("62")
        if (nationalDigits.length !in 9..13) return null
        if (!nationalDigits.startsWith("8")) return null
        return normalized
    }

    fun formatWhatsAppDisplayNumber(normalizedDigits: String): String {
        return "+$normalizedDigits"
    }

    fun sanitizeFileNameSegment(raw: String): String {
        val cleaned = raw.trim().lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(40)
        return cleaned.ifEmpty { "peserta" }
    }

    /**
     * Menggambar kartu QR peserta beresolusi tinggi:
     * Logo PosMawar kecil, info Posyandu (bila tersedia), QR besar tajam,
     * nama lengkap di bawah QR, dan RT/RW di bawah nama.
     */
    fun renderParticipantCardBitmap(
        context: Context?,
        cardData: ParticipantQrCardData,
        widthPx: Int = CARD_WIDTH_PX,
        heightPx: Int = CARD_HEIGHT_PX,
    ): Bitmap {
        require(isValidParticipantQrPayload(cardData.qrPayload)) {
            "Format QR peserta tidak valid. Hanya token POSMAWAR:PID yang diizinkan."
        }

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Latar belakang putih bersih
        canvas.drawColor(Color.WHITE)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#DCE8F0")
            strokeWidth = 4f
        }
        val cardRect = RectF(32f, 32f, widthPx - 32f, heightPx - 32f)
        canvas.drawRoundRect(cardRect, 40f, 40f, borderPaint)

        // Garis aksen biru tipis di atas kartu
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#0095D9")
        }
        canvas.drawRoundRect(RectF(80f, 64f, widthPx - 80f, 76f), 6f, 6f, accentPaint)

        var cursorY = 112f

        // Logo PosMawar kecil
        val logoSize = 112
        val logoDrawable = context?.let {
            runCatching { ContextCompat.getDrawable(it, R.drawable.ic_posmawar_fg) }.getOrNull()
        }
        if (logoDrawable != null) {
            val left = (widthPx - logoSize) / 2
            val top = cursorY.toInt()
            logoDrawable.setBounds(left, top, left + logoSize, top + logoSize)
            logoDrawable.draw(canvas)
            cursorY += logoSize + 18f
        } else {
            val fallbackTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0095D9")
                textSize = 46f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText("PosMawar", widthPx / 2f, cursorY + 56f, fallbackTextPaint)
            cursorY += 86f
        }

        // Nama Posyandu (opsional)
        val posyanduTitle = cardData.posyanduName.trim().ifEmpty { "PosMawar" }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0095D9")
            textSize = 38f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(posyanduTitle, widthPx / 2f, cursorY + 26f, titlePaint)
        cursorY += 46f

        if (cardData.posyanduRegion.isNotBlank()) {
            val regionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#5A6D7E")
                textSize = 26f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(cardData.posyanduRegion.trim(), widthPx / 2f, cursorY + 20f, regionPaint)
            cursorY += 42f
        } else {
            cursorY += 16f
        }

        // QR Code besar dan tajam
        val qrDisplaySize = 680
        val qrLeft = (widthPx - qrDisplaySize) / 2f
        val qrTop = cursorY + 18f
        val qrFrameRect = RectF(qrLeft - 24f, qrTop - 24f, qrLeft + qrDisplaySize + 24f, qrTop + qrDisplaySize + 24f)
        val qrFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#E6EEF4")
            strokeWidth = 3f
        }
        canvas.drawRoundRect(qrFrameRect, 28f, 28f, qrFramePaint)

        val matrix = PosMawarQrCodec.encodeQrMatrix(cardData.qrPayload.trim(), size = qrDisplaySize)
        val darkPaint = Paint().apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#0A2540")
            isAntiAlias = false
        }
        val cols = matrix.width
        val rows = matrix.height
        val cellW = qrDisplaySize.toFloat() / cols
        val cellH = qrDisplaySize.toFloat() / rows
        for (y in 0 until rows) {
            for (x in 0 until cols) {
                if (matrix.get(x, y)) {
                    val rx = qrLeft + x * cellW
                    val ry = qrTop + y * cellH
                    canvas.drawRect(rx, ry, rx + cellW + 0.5f, ry + cellH + 0.5f, darkPaint)
                }
            }
        }

        cursorY = qrTop + qrDisplaySize + 92f

        // Nama Lengkap Peserta di bawah QR
        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#263746")
            textSize = 54f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val nameLines = wrapTextToLines(cardData.fullName.trim(), namePaint, widthPx - 140f, maxLines = 2)
        nameLines.forEachIndexed { idx, line ->
            canvas.drawText(line, widthPx / 2f, cursorY + idx * 64f, namePaint)
        }
        cursorY += nameLines.size * 64f + 4f

        // RT / RW di bawah nama
        if (cardData.rtRwLabel.isNotBlank()) {
            val rtRwPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#5A6D7E")
                textSize = 38f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            canvas.drawText(cardData.rtRwLabel.trim(), widthPx / 2f, cursorY + 18f, rtRwPaint)
            cursorY += 60f
        }

        // Kaki kartu singkat & informatif
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#7A8C9B")
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Kartu Identitas Peserta PosMawar", widthPx / 2f, heightPx - 86f, footerPaint)

        return bitmap
    }

    fun encodeCardPngBytes(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    fun generateCardPdfBytes(
        context: Context?,
        cardData: ParticipantQrCardData,
    ): ByteArray {
        val cardBitmap = renderParticipantCardBitmap(context, cardData)
        return try {
            try {
                val pdfDoc = PdfDocument()
                try {
                    val pageInfo = PdfDocument.PageInfo.Builder(PDF_PAGE_WIDTH_PT, PDF_PAGE_HEIGHT_PT, 1).create()
                    val page = pdfDoc.startPage(pageInfo)
                    val destRect = RectF(10f, 10f, PDF_PAGE_WIDTH_PT - 10f, PDF_PAGE_HEIGHT_PT - 10f)
                    val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawBitmap(cardBitmap, null, destRect, bitmapPaint)
                    pdfDoc.finishPage(page)

                    val out = ByteArrayOutputStream()
                    pdfDoc.writeTo(out)
                    out.toByteArray()
                } finally {
                    runCatching { pdfDoc.close() }
                }
            } catch (_: IllegalStateException) {
                encodeBitmapAsSinglePagePdf(cardBitmap)
            }
        } finally {
            cardBitmap.recycle()
        }
    }

    /**
     * Fallback pembuat dokumen PDF 1.4 satu halaman (ukuran A6) berbasis JPEG
     * yang kompatibel dengan penampil PDF standar dan lingkungan pengujian JVM.
     */
    internal fun encodeBitmapAsSinglePagePdf(bitmap: Bitmap): ByteArray {
        val jpegOut = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, jpegOut)
        val jpegBytes = jpegOut.toByteArray()

        val margin = 10f
        val drawW = PDF_PAGE_WIDTH_PT - margin * 2f
        val drawH = PDF_PAGE_HEIGHT_PT - margin * 2f
        val contentStream = "q\n$drawW 0 0 $drawH $margin $margin cm\n/Im0 Do\nQ\n".toByteArray(Charsets.US_ASCII)

        val out = ByteArrayOutputStream()
        val offsets = IntArray(6)

        fun writeAscii(text: String) {
            out.write(text.toByteArray(Charsets.US_ASCII))
        }

        writeAscii("%PDF-1.4\n")
        out.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

        offsets[1] = out.size()
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        offsets[2] = out.size()
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n")

        offsets[3] = out.size()
        writeAscii(
            "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $PDF_PAGE_WIDTH_PT $PDF_PAGE_HEIGHT_PT] " +
                "/Resources << /XObject << /Im0 4 0 R >> >> /Contents 5 0 R >>\nendobj\n",
        )

        offsets[4] = out.size()
        writeAscii(
            "4 0 obj\n<< /Type /XObject /Subtype /Image /Width ${bitmap.width} /Height ${bitmap.height} " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpegBytes.size} >>\nstream\n",
        )
        out.write(jpegBytes)
        writeAscii("\nendstream\nendobj\n")

        offsets[5] = out.size()
        writeAscii("5 0 obj\n<< /Length ${contentStream.size} >>\nstream\n")
        out.write(contentStream)
        writeAscii("endstream\nendobj\n")

        val xrefOffset = out.size()
        writeAscii("xref\n0 6\n")
        writeAscii("0000000000 65535 f \n")
        for (i in 1..5) {
            writeAscii(String.format(java.util.Locale.US, "%010d 00000 n \n", offsets[i]))
        }
        writeAscii("trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        return out.toByteArray()
    }

    fun writeTempExportFile(
        context: Context,
        fileName: String,
        bytes: ByteArray,
    ): File {
        val dir = File(context.cacheDir, QR_EXPORT_SUBDIR).apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return file
    }

    fun getFileProviderUri(context: Context, file: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return FileProvider.getUriForFile(context, authority, file)
    }

    fun saveBytesToUri(context: Context, targetUri: Uri, bytes: ByteArray): Result<Unit> {
        return runCatching {
            val out = context.contentResolver.openOutputStream(targetUri)
                ?: throw IllegalStateException("Tidak dapat membuka lokasi penyimpanan.")
            out.use { it.write(bytes) }
        }
    }

    fun buildShareCardIntent(
        context: Context,
        file: File,
        mimeType: String,
        shareText: String,
    ): Intent {
        val uri = getFileProviderUri(context, file)
        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, shareText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(baseIntent, "Bagikan Kartu QR Peserta")
    }

    /**
     * Membuat Intent WhatsApp (atau fallback Sharesheet jika WhatsApp tidak terpasang)
     * dengan lampiran kartu QR PNG dan pesan pengantar.
     * Catatan: aplikasi tidak pernah mengeklaim pesan sudah terkirim sebelum pengguna menekan Kirim.
     */
    fun buildWhatsAppShareIntent(
        context: Context,
        pngFile: File,
        normalizedPhoneDigits: String?,
        shareText: String,
    ): Pair<Intent, Boolean> {
        val uri = getFileProviderUri(context, pngFile)
        val installedWaPackage = findInstalledWhatsAppPackage(context)
        return if (installedWaPackage != null) {
            val waIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                setPackage(installedWaPackage)
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, shareText)
                if (!normalizedPhoneDigits.isNullOrBlank()) {
                    putExtra("jid", "$normalizedPhoneDigits@s.whatsapp.net")
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            waIntent to true
        } else {
            buildShareCardIntent(context, pngFile, "image/png", shareText) to false
        }
    }

    fun printParticipantCardPdf(
        context: Context,
        jobName: String,
        pdfBytes: ByteArray,
    ): Boolean {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return false
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?,
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder("$jobName.pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(1)
                    .build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?,
            ) {
                if (destination == null) {
                    callback?.onWriteFailed("Tujuan cetak tidak tersedia.")
                    return
                }
                runCatching {
                    FileOutputStream(destination.fileDescriptor).use { out ->
                        out.write(pdfBytes)
                    }
                }.onSuccess {
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                }.onFailure { err ->
                    callback?.onWriteFailed(err.message ?: "Gagal menulis dokumen cetak.")
                }
            }
        }
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
        return true
    }

    fun buildDefaultShareMessage(cardData: ParticipantQrCardData): String {
        val posyandu = cardData.posyanduName.trim().ifEmpty { "PosMawar" }
        val rtRw = if (cardData.rtRwLabel.isNotBlank()) " (${cardData.rtRwLabel.trim()})" else ""
        return "Kartu QR Peserta $posyandu atas nama ${cardData.fullName.trim()}$rtRw. Tunjukkan QR ini saat hadir di Posyandu."
    }

    private fun findInstalledWhatsAppPackage(context: Context): String? {
        val pm = context.packageManager
        val candidates = listOf("com.whatsapp", "com.whatsapp.w4b")
        return candidates.firstOrNull { pkg ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
            }.isSuccess
        }
    }

    private fun wrapTextToLines(
        text: String,
        paint: Paint,
        maxWidth: Float,
        maxLines: Int,
    ): List<String> {
        if (text.isEmpty()) return listOf("")
        val words = text.split(Regex("\\s+"))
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
        if (lines.size == maxLines) {
            val last = lines.last()
            if (paint.measureText(last) > maxWidth) {
                var trimmed = last
                while (trimmed.length > 3 && paint.measureText("$trimmed…") > maxWidth) {
                    trimmed = trimmed.dropLast(1)
                }
                lines[lines.lastIndex] = "$trimmed…"
            }
        }
        return lines
    }
}
