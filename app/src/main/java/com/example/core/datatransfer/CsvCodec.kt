package com.example.core.datatransfer

import java.nio.charset.StandardCharsets

object CsvCodec {
    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    fun writeCsv(
        headers: List<String>,
        rows: List<List<String>>,
        commentLines: List<String> = emptyList(),
        delimiter: Char = ',',
    ): ByteArray {
        val sb = StringBuilder()
        commentLines.forEach { comment ->
            sb.append(comment).append("\r\n")
        }
        sb.append(formatCsvLine(headers, delimiter)).append("\r\n")
        rows.forEach { row ->
            val padded = headers.indices.map { idx -> row.getOrElse(idx) { "" } }
            sb.append(formatCsvLine(padded, delimiter)).append("\r\n")
        }
        val contentBytes = sb.toString().toByteArray(StandardCharsets.UTF_8)
        return UTF8_BOM + contentBytes
    }

    fun parseCsv(bytes: ByteArray): ParsedSpreadsheet {
        require(bytes.isNotEmpty()) { "File CSV kosong dan tidak memiliki baris header." }
        val text = decodeUtf8StrippingBom(bytes)
        val rawRecords = splitCsvLogicalRecords(text)

        val nonCommentRecords = rawRecords.filter { rec ->
            val trimmed = rec.rawText.trim()
            trimmed.isNotEmpty() && !trimmed.startsWith("#")
        }
        require(nonCommentRecords.isNotEmpty()) {
            "Header CSV tidak ditemukan. Pastikan file memiliki baris nama kolom."
        }

        val headerRecord = nonCommentRecords.first()
        val delimiter = detectDelimiter(headerRecord.rawText)
        val headers = parseCsvRecordFields(headerRecord.rawText, delimiter).map { it.trim() }
        require(headers.any { it.isNotBlank() }) { "Baris header CSV kosong." }

        val dataRows = nonCommentRecords.drop(1).mapNotNull { rec ->
            val cells = parseCsvRecordFields(rec.rawText, delimiter)
            if (cells.all { it.isBlank() }) {
                null
            } else {
                SpreadsheetRow(
                    rowNumber = rec.startLineNumber,
                    cells = cells,
                )
            }
        }

        return ParsedSpreadsheet(
            format = DataFileFormat.CSV,
            sheetName = "CSV",
            headerRowNumber = headerRecord.startLineNumber,
            headers = headers,
            rows = dataRows,
        )
    }

    private fun decodeUtf8StrippingBom(bytes: ByteArray): String {
        val hasBom = bytes.size >= 3 &&
            bytes[0] == UTF8_BOM[0] &&
            bytes[1] == UTF8_BOM[1] &&
            bytes[2] == UTF8_BOM[2]
        val start = if (hasBom) 3 else 0
        return String(bytes, start, bytes.size - start, StandardCharsets.UTF_8)
    }

    private data class RawLogicalRecord(
        val startLineNumber: Int,
        val rawText: String,
    )

    private fun splitCsvLogicalRecords(text: String): List<RawLogicalRecord> {
        val result = mutableListOf<RawLogicalRecord>()
        val current = StringBuilder()
        var inQuotes = false
        var lineNumber = 1
        var recordStartLine = 1
        var i = 0

        while (i < text.length) {
            val ch = text[i]
            if (ch == '"') {
                if (inQuotes && i + 1 < text.length && text[i + 1] == '"') {
                    current.append("\"\"")
                    i += 2
                    continue
                } else {
                    inQuotes = !inQuotes
                    current.append(ch)
                }
            } else if ((ch == '\n' || ch == '\r') && !inQuotes) {
                result.add(RawLogicalRecord(recordStartLine, current.toString()))
                current.clear()
                if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') {
                    i++
                }
                lineNumber++
                recordStartLine = lineNumber
            } else {
                if (ch == '\n') {
                    lineNumber++
                }
                current.append(ch)
            }
            i++
        }

        if (current.isNotEmpty()) {
            result.add(RawLogicalRecord(recordStartLine, current.toString()))
        }
        return result
    }

    private fun detectDelimiter(headerLine: String): Char {
        val commaCount = countUnquoted(headerLine, ',')
        val semicolonCount = countUnquoted(headerLine, ';')
        return if (semicolonCount > commaCount) ';' else ','
    }

    private fun countUnquoted(line: String, target: Char): Int {
        var inQuotes = false
        var count = 0
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                    i += 2
                    continue
                }
                inQuotes = !inQuotes
            } else if (ch == target && !inQuotes) {
                count++
            }
            i++
        }
        return count
    }

    private fun parseCsvRecordFields(record: String, delimiter: Char): List<String> {
        val fields = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < record.length) {
            val ch = record[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < record.length && record[i + 1] == '"') {
                        sb.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    sb.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    delimiter -> {
                        fields.add(sb.toString())
                        sb.clear()
                    }
                    else -> sb.append(ch)
                }
            }
            i++
        }
        fields.add(sb.toString())
        return fields
    }

    private fun formatCsvLine(fields: List<String>, delimiter: Char): String {
        return fields.joinToString(separator = delimiter.toString()) { value ->
            val needsQuotes = value.contains(delimiter) ||
                value.contains('"') ||
                value.contains('\n') ||
                value.contains('\r')
            if (needsQuotes) {
                "\"${value.replace("\"", "\"\"")}\""
            } else {
                value
            }
        }
    }
}
