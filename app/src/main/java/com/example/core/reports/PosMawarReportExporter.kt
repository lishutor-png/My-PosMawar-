package com.example.core.reports

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.core.datatransfer.CsvCodec
import com.example.core.datatransfer.SpreadsheetSheet
import com.example.core.datatransfer.XlsxCodec
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Mengekspor laporan aktual Posyandu dari Host DB ke Excel (.xlsx), CSV, dan PDF.
 * Menggunakan kolom rapi yang mudah dibaca, menyertakan identitas Posyandu & periode,
 * serta tidak menyertakan token, hash PIN, atau kolom sensitif yang tidak diperlukan.
 */
object PosMawarReportExporter {

    private val ACTIVITY_HEADERS = listOf(
        "Tanggal",
        "Jenis Kegiatan",
        "Sesi Posyandu",
        "Kode Peserta",
        "Nama Peserta",
        "Kategori",
        "Petugas / Kader",
        "Status",
        "Ringkasan Hasil",
    )

    fun suggestedFileName(snapshot: ReportSnapshot, format: ReportExportFormat): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.ROOT).format(Date(snapshot.generatedAtEpochMs))
        val typeSlug = snapshot.filter.activityType.name.lowercase(Locale.ROOT)
        return "laporan_posmawar_${typeSlug}_$stamp.${format.extension}"
    }

    fun export(snapshot: ReportSnapshot, format: ReportExportFormat): ByteArray {
        return when (format) {
            ReportExportFormat.XLSX -> exportXlsx(snapshot)
            ReportExportFormat.CSV -> exportCsv(snapshot)
            ReportExportFormat.PDF -> exportPdf(snapshot)
        }
    }

    private val MEASUREMENT_SHEET_HEADERS = listOf(
        "Tanggal Pengukuran",
        "Sesi Posyandu",
        "Kode Peserta",
        "Nama Peserta",
        "Kategori Peserta",
        "Tinggi Badan (cm)",
        "Berat Badan (kg)",
        "Lingkar Kepala (cm)",
        "LiLA (cm)",
        "Tekanan Darah (mmHg)",
        "Gula Darah (mg/dL)",
        "Data Pengukuran Lain",
        "Petugas / Kader",
        "Status",
        "Catatan",
    )

    private val SERVICE_SHEET_HEADERS = listOf(
        "Tanggal Pelayanan",
        "Sesi Posyandu",
        "Kode Peserta",
        "Nama Peserta",
        "Kategori Peserta",
        "Jenis Pelayanan",
        "Detail Pelayanan",
        "Petugas / Kader",
        "Status",
        "Keterangan Pelayanan",
    )

    private val VISIT_SHEET_HEADERS = listOf(
        "Tanggal Kunjungan",
        "Sesi Posyandu",
        "Kode Peserta",
        "Nama Peserta",
        "Kategori Peserta",
        "Jenis Kunjungan",
        "No. Antrean",
        "Hasil / Catatan Kunjungan",
        "Petugas / Kader",
        "Status",
        "Keterangan Tambahan",
    )

    fun exportXlsx(snapshot: ReportSnapshot): ByteArray {
        val measurementRows = snapshot.measurementExportRows.map { r ->
            listOf(
                r.measurementDate,
                r.sessionLabel,
                r.participantCode,
                r.participantName,
                r.participantCategoryLabel,
                r.heightCm,
                r.weightKg,
                r.headCircumferenceCm,
                r.lilaCm,
                r.bloodPressure,
                r.bloodGlucose,
                r.otherMeasurements,
                r.kaderDisplayName,
                r.statusLabel,
                r.notes,
            )
        }
        val serviceRows = snapshot.serviceExportRows.map { r ->
            listOf(
                r.serviceDate,
                r.sessionLabel,
                r.participantCode,
                r.participantName,
                r.participantCategoryLabel,
                r.serviceType,
                r.serviceDetail,
                r.kaderDisplayName,
                r.statusLabel,
                r.notes,
            )
        }
        val visitRows = snapshot.visitExportRows.map { r ->
            listOf(
                r.visitDate,
                r.sessionLabel,
                r.participantCode,
                r.participantName,
                r.participantCategoryLabel,
                r.visitType,
                r.queueNumber,
                r.resultOrNotes,
                r.kaderDisplayName,
                r.statusLabel,
                r.extraNotes,
            )
        }

        val measurementSheet = SpreadsheetSheet(
            name = "PENGUKURAN",
            headers = MEASUREMENT_SHEET_HEADERS,
            rows = measurementRows,
        )
        val serviceSheet = SpreadsheetSheet(
            name = "PELAYANAN",
            headers = SERVICE_SHEET_HEADERS,
            rows = serviceRows,
        )
        val visitSheet = SpreadsheetSheet(
            name = "KUNJUNGAN",
            headers = VISIT_SHEET_HEADERS,
            rows = visitRows,
        )
        return XlsxCodec.writeXlsx(listOf(measurementSheet, serviceSheet, visitSheet))
    }

    fun exportCsv(snapshot: ReportSnapshot): ByteArray {
        val comments = listOf(
            "# Laporan PosMawar - ${snapshot.posyanduName}",
            "# Wilayah: ${snapshot.posyanduAddress.ifBlank { "-" }}",
            "# Periode: ${snapshot.periodLabel}",
            "# Jenis Kegiatan: ${snapshot.filter.activityType.label}",
            "# Peserta Unik: ${snapshot.summary.uniqueParticipantsServed} | Total Baris: ${snapshot.rows.size}",
            "# Dibuat: ${formatDateTime(snapshot.generatedAtEpochMs)}",
        )
        val rows = snapshot.rows.map { row ->
            listOf(
                row.dateIso,
                row.activityType.label,
                row.sessionLabel,
                row.participantCode,
                row.participantName,
                row.participantCategoryLabel,
                row.kaderDisplayName,
                row.statusLabel,
                row.summaryLine,
            )
        }
        return CsvCodec.writeCsv(
            headers = ACTIVITY_HEADERS,
            rows = rows,
            commentLines = comments,
        )
    }

    fun exportPdf(snapshot: ReportSnapshot): ByteArray {
        // A4 landscape (842 x 595 pt) agar kolom tabel laporan terbaca lapang tanpa terpotong
        val pageWidth = 842
        val pageHeight = 595
        val margin = 32f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#263746")
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 9.5f
        }
        val headerBgPaint = Paint().apply {
            color = Color.parseColor("#EAF6FC")
        }
        val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#263746")
            textSize = 8.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#263746")
            textSize = 8f
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.7f
        }
        val colWidths = listOf(64f, 76f, 128f, 62f, 108f, 70f, 84f, 66f, 120f)
        val colHeaders = listOf("Tanggal", "Kegiatan", "Sesi", "Kode", "Peserta", "Kategori", "Kader", "Status", "Ringkasan")

        return try {
            val doc = PdfDocument()
            try {
                var pageNumber = 1
                var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                var canvas: Canvas = page.canvas
                var y = drawHeader(canvas, snapshot, margin, titlePaint, subtitlePaint, headerBgPaint, headerTextPaint, colWidths, colHeaders)

                val rowHeight = 20f
                if (snapshot.rows.isEmpty()) {
                    canvas.drawText("Tidak ada data kegiatan pada filter yang dipilih.", margin, y + 18f, cellPaint)
                } else {
                    snapshot.rows.forEach { row ->
                        if (y + rowHeight > pageHeight - 36f) {
                            canvas.drawText("Halaman $pageNumber", pageWidth - margin - 52f, pageHeight - 16f, subtitlePaint)
                            doc.finishPage(page)
                            pageNumber++
                            page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                            canvas = page.canvas
                            y = drawTableHeader(canvas, margin, 36f, headerBgPaint, headerTextPaint, colWidths, colHeaders)
                        }
                        val values = listOf(
                            row.dateIso,
                            row.activityType.label,
                            row.sessionLabel,
                            row.participantCode,
                            row.participantName,
                            row.participantCategoryLabel,
                            row.kaderDisplayName,
                            row.statusLabel,
                            row.summaryLine,
                        )
                        var x = margin
                        values.forEachIndexed { idx, value ->
                            val maxChars = (colWidths[idx] / 4.4f).toInt().coerceAtLeast(8)
                            val safe = if (value.length > maxChars) value.take(maxChars - 1) + "…" else value
                            canvas.drawText(safe, x + 3f, y + 13f, cellPaint)
                            x += colWidths[idx]
                        }
                        y += rowHeight
                        canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
                    }
                }
                canvas.drawText("Halaman $pageNumber • Total ${snapshot.rows.size} baris", pageWidth - margin - 115f, pageHeight - 16f, subtitlePaint)
                doc.finishPage(page)

                val baos = ByteArrayOutputStream()
                doc.writeTo(baos)
                baos.toByteArray()
            } finally {
                runCatching { doc.close() }
            }
        } catch (_: IllegalStateException) {
            buildFallbackPdf14(snapshot, pageWidth, pageHeight)
        }
    }

    /**
     * Fallback PDF 1.4 teks murni (A4 landscape) bila engine native PdfDocument tidak tersedia
     * (misalnya pada pengujian JVM/Robolectric). Menghasilkan berkas PDF valid yang dapat dibuka
     * oleh seluruh penampil PDF standar dan tidak pernah menyertakan data sensitif.
     */
    private fun buildFallbackPdf14(
        snapshot: ReportSnapshot,
        pageWidth: Int,
        pageHeight: Int,
    ): ByteArray {
        val lines = mutableListOf<String>()
        lines.add("Laporan Kegiatan Posyandu - ${snapshot.posyanduName}")
        lines.add("Wilayah: ${snapshot.posyanduAddress.ifBlank { "-" }} | Periode: ${snapshot.periodLabel}")
        lines.add("Dibuat: ${formatDateTime(snapshot.generatedAtEpochMs)}")
        lines.add(
            "Peserta Unik: ${snapshot.summary.uniqueParticipantsServed} | Kunjungan: ${snapshot.summary.totalVisits} | " +
                "Pengukuran: ${snapshot.summary.totalMeasurements} | Pemeriksaan: ${snapshot.summary.totalExaminations} | " +
                "Pelayanan: ${snapshot.summary.totalServices} | Tindak Lanjut: ${snapshot.summary.totalFollowUps} | " +
                "Rujukan: ${snapshot.summary.totalReferrals}",
        )
        lines.add("Tanggal | Kegiatan | Kode | Nama Peserta | Kader | Status | Ringkasan")
        if (snapshot.rows.isEmpty()) {
            lines.add("Tidak ada data kegiatan pada filter yang dipilih.")
        } else {
            snapshot.rows.forEach { row ->
                lines.add(
                    "${row.dateIso} | ${row.activityType.label} | ${row.participantCode} | " +
                        "${row.participantName} | ${row.kaderDisplayName} | ${row.statusLabel} | ${row.summaryLine}",
                )
            }
        }

        val streamContent = buildString {
            append("BT\n/F1 9 Tf\n13 TL\n32 ")
            append(pageHeight - 40)
            append(" Td\n")
            lines.take(40).forEach { line ->
                append("(")
                append(escapePdfText(line))
                append(") Tj T*\n")
            }
            append("ET\n")
        }.toByteArray(Charsets.ISO_8859_1)

        val out = ByteArrayOutputStream()
        val offsets = IntArray(6)
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))

        writeAscii("%PDF-1.4\n")
        offsets[1] = out.size()
        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        offsets[2] = out.size()
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n")
        offsets[3] = out.size()
        writeAscii("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageWidth $pageHeight] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>\nendobj\n")
        offsets[4] = out.size()
        writeAscii("4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n")
        offsets[5] = out.size()
        writeAscii("5 0 obj\n<< /Length ${streamContent.size} >>\nstream\n")
        out.write(streamContent)
        writeAscii("\nendstream\nendobj\n")
        val xrefPos = out.size()
        writeAscii("xref\n0 6\n0000000000 65535 f \n")
        for (i in 1..5) {
            writeAscii(String.format(Locale.ROOT, "%010d 00000 n \n", offsets[i]))
        }
        writeAscii("trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        return out.toByteArray()
    }

    private fun escapePdfText(input: String): String {
        val ascii = input.map { ch -> if (ch.code in 32..126) ch else ' ' }.joinToString("")
        return ascii.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
    }

    private fun drawHeader(
        canvas: Canvas,
        snapshot: ReportSnapshot,
        margin: Float,
        titlePaint: Paint,
        subtitlePaint: Paint,
        headerBgPaint: Paint,
        headerTextPaint: Paint,
        colWidths: List<Float>,
        colHeaders: List<String>,
    ): Float {
        var y = 40f
        canvas.drawText("Laporan Kegiatan Posyandu — ${snapshot.posyanduName}", margin, y, titlePaint)
        y += 16f
        canvas.drawText(
            "Wilayah: ${snapshot.posyanduAddress.ifBlank { "-" }}  •  Periode: ${snapshot.periodLabel}  •  Dibuat: ${formatDateTime(snapshot.generatedAtEpochMs)}",
            margin,
            y,
            subtitlePaint,
        )
        y += 14f
        canvas.drawText(
            "Peserta Unik: ${snapshot.summary.uniqueParticipantsServed}  |  Kunjungan: ${snapshot.summary.totalVisits}  |  Pengukuran: ${snapshot.summary.totalMeasurements}  |  Pemeriksaan: ${snapshot.summary.totalExaminations}  |  Pelayanan: ${snapshot.summary.totalServices}  |  Tindak Lanjut: ${snapshot.summary.totalFollowUps}  |  Rujukan: ${snapshot.summary.totalReferrals}  |  Belum Lengkap: ${snapshot.summary.incompleteRecords}",
            margin,
            y,
            subtitlePaint,
        )
        y += 16f
        return drawTableHeader(canvas, margin, y, headerBgPaint, headerTextPaint, colWidths, colHeaders)
    }

    private fun drawTableHeader(
        canvas: Canvas,
        margin: Float,
        topY: Float,
        headerBgPaint: Paint,
        headerTextPaint: Paint,
        colWidths: List<Float>,
        colHeaders: List<String>,
    ): Float {
        val totalWidth = colWidths.sum()
        canvas.drawRect(margin, topY, margin + totalWidth, topY + 22f, headerBgPaint)
        var x = margin
        colHeaders.forEachIndexed { idx, title ->
            canvas.drawText(title, x + 3f, topY + 14.5f, headerTextPaint)
            x += colWidths[idx]
        }
        return topY + 22f
    }

    private fun formatDateTime(epochMs: Long): String {
        return SimpleDateFormat("dd MMM yyyy HH:mm", Locale.forLanguageTag("id-ID")).format(Date(epochMs))
    }
}
