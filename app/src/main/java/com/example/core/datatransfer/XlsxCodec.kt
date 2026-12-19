package com.example.core.datatransfer

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

object XlsxCodec {

    private const val MAX_ZIP_ENTRIES = 128
    private const val MAX_ENTRY_BYTES = 15 * 1024 * 1024

    fun writeXlsx(sheets: List<SpreadsheetSheet>): ByteArray {
        require(sheets.isNotEmpty()) { "Minimal 1 sheet diperlukan untuk membuat file Excel (.xlsx)." }
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            writeZipEntry(zos, "[Content_Types].xml", buildContentTypesXml(sheets.size))
            writeZipEntry(zos, "_rels/.rels", buildRootRelsXml())
            writeZipEntry(zos, "xl/workbook.xml", buildWorkbookXml(sheets))
            writeZipEntry(zos, "xl/_rels/workbook.xml.rels", buildWorkbookRelsXml(sheets.size))
            writeZipEntry(zos, "xl/styles.xml", buildStylesXml())
            sheets.forEachIndexed { idx, sheet ->
                writeZipEntry(
                    zos = zos,
                    name = "xl/worksheets/sheet${idx + 1}.xml",
                    content = buildWorksheetXml(sheet),
                )
            }
        }
        return baos.toByteArray()
    }

    fun parseXlsx(bytes: ByteArray): ParsedSpreadsheet {
        require(bytes.size >= 4) { "File Excel (.xlsx) kosong atau tidak valid." }
        val entries = unzipEntries(bytes)
        if (!entries.containsKey("xl/workbook.xml") && !entries.containsKey("xl/worksheets/sheet1.xml")) {
            throw IllegalArgumentException("File bukan dokumen Excel (.xlsx) yang valid.")
        }

        val sharedStrings = entries["xl/sharedStrings.xml"]
            ?.let(::parseSharedStrings)
            ?: emptyList()

        val (sheetName, sheetPath) = resolveFirstSheetPath(entries)
        val sheetBytes = entries[sheetPath]
            ?: entries["xl/worksheets/sheet1.xml"]
            ?: throw IllegalArgumentException("Worksheet utama tidak ditemukan di dalam file Excel (.xlsx).")

        val rawRows = parseWorksheetRows(sheetBytes, sharedStrings)
        val nonEmptyRows = rawRows.filter { row -> row.cells.any { it.isNotBlank() } }
        require(nonEmptyRows.isNotEmpty()) {
            "Lembar kerja '$sheetName' tidak berisi baris header atau data."
        }

        val headerRow = nonEmptyRows.first()
        val headers = headerRow.cells.map { it.trim() }
        val dateColIndices = headers.mapIndexedNotNull { idx, title ->
            val norm = title.lowercase(Locale.ROOT)
            if (norm.contains("tanggal")) idx else null
        }.toSet()

        val dataRows = nonEmptyRows.drop(1).mapNotNull { row ->
            val converted = row.cells.mapIndexed { idx, rawVal ->
                if (idx in dateColIndices && row.numericFlags.getOrNull(idx) == true) {
                    tryConvertExcelSerialToIsoDate(rawVal) ?: rawVal
                } else {
                    rawVal
                }
            }
            if (converted.all { it.isBlank() }) {
                null
            } else {
                SpreadsheetRow(
                    rowNumber = row.rowNumber,
                    cells = converted,
                )
            }
        }

        return ParsedSpreadsheet(
            format = DataFileFormat.XLSX,
            sheetName = sheetName,
            headerRowNumber = headerRow.rowNumber,
            headers = headers,
            rows = dataRows,
        )
    }

    private fun unzipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val map = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            var count = 0
            while (entry != null) {
                count++
                if (count > MAX_ZIP_ENTRIES) {
                    throw IllegalArgumentException("Struktur arsip .xlsx melebihi batas entri aman.")
                }
                if (!entry.isDirectory) {
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    var read = zis.read(buffer)
                    while (read != -1) {
                        total += read
                        if (total > MAX_ENTRY_BYTES) {
                            throw IllegalArgumentException("Ukuran entri XML di dalam .xlsx terlalu besar.")
                        }
                        out.write(buffer, 0, read)
                        read = zis.read(buffer)
                    }
                    val cleanName = entry.name.trimStart('/')
                    map[cleanName] = out.toByteArray()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }

    private data class RawParsedRow(
        val rowNumber: Int,
        val cells: List<String>,
        val numericFlags: List<Boolean>,
    )

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val parser = newXmlPullParser(xmlBytes)
        val strings = mutableListOf<String>()
        var inSi = false
        var inText = false
        val current = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser)) {
                        "si" -> {
                            inSi = true
                            current.clear()
                        }
                        "t" -> if (inSi) inText = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inSi && inText) {
                        current.append(parser.text.orEmpty())
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (localName(parser)) {
                        "t" -> inText = false
                        "si" -> {
                            inSi = false
                            strings.add(current.toString())
                        }
                    }
                }
            }
            event = parser.next()
        }
        return strings
    }

    private fun resolveFirstSheetPath(entries: Map<String, ByteArray>): Pair<String, String> {
        val workbookBytes = entries["xl/workbook.xml"] ?: return "Sheet1" to "xl/worksheets/sheet1.xml"
        val relsBytes = entries["xl/_rels/workbook.xml.rels"]

        var firstSheetName = "Sheet1"
        var firstRelId: String? = null

        val wbParser = newXmlPullParser(workbookBytes)
        var event = wbParser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && localName(wbParser) == "sheet") {
                firstSheetName = wbParser.getAttributeValue(null, "name") ?: "Sheet1"
                firstRelId = (0 until wbParser.attributeCount)
                    .firstOrNull { wbParser.getAttributeName(it).endsWith(":id") || wbParser.getAttributeName(it) == "id" }
                    ?.let { wbParser.getAttributeValue(it) }
                break
            }
            event = wbParser.next()
        }

        if (relsBytes != null && firstRelId != null) {
            val relParser = newXmlPullParser(relsBytes)
            var relEvent = relParser.eventType
            while (relEvent != XmlPullParser.END_DOCUMENT) {
                if (relEvent == XmlPullParser.START_TAG && localName(relParser) == "Relationship") {
                    val id = relParser.getAttributeValue(null, "Id")
                    val target = relParser.getAttributeValue(null, "Target")
                    if (id == firstRelId && !target.isNullOrBlank()) {
                        val normalized = target.trimStart('/').let { t ->
                            if (t.startsWith("xl/")) t else "xl/$t"
                        }
                        return firstSheetName to normalized
                    }
                }
                relEvent = relParser.next()
            }
        }
        return firstSheetName to "xl/worksheets/sheet1.xml"
    }

    private fun parseWorksheetRows(
        sheetBytes: ByteArray,
        sharedStrings: List<String>,
    ): List<RawParsedRow> {
        val parser = newXmlPullParser(sheetBytes)
        val rows = mutableListOf<RawParsedRow>()

        var currentRowNumber = 0
        var rowCells = mutableMapOf<Int, Pair<String, Boolean>>()
        var fallbackColIdx = 0

        var inCell = false
        var cellColIndex = 0
        var cellType = ""
        var inValue = false
        var inInlineText = false
        val valueBuilder = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser)) {
                        "row" -> {
                            currentRowNumber = parser.getAttributeValue(null, "r")?.toIntOrNull()
                                ?: (rows.size + 1)
                            rowCells = mutableMapOf()
                            fallbackColIdx = 0
                        }
                        "c" -> {
                            inCell = true
                            val ref = parser.getAttributeValue(null, "r")
                            cellColIndex = ref?.let(::columnIndexFromRef) ?: fallbackColIdx
                            fallbackColIdx = cellColIndex + 1
                            cellType = parser.getAttributeValue(null, "t").orEmpty()
                            valueBuilder.clear()
                        }
                        "v" -> if (inCell) inValue = true
                        "t" -> if (inCell) inInlineText = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inCell && (inValue || inInlineText)) {
                        valueBuilder.append(parser.text.orEmpty())
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (localName(parser)) {
                        "v" -> inValue = false
                        "t" -> inInlineText = false
                        "c" -> {
                            val rawText = valueBuilder.toString()
                            val (resolved, isNumeric) = when (cellType) {
                                "s" -> {
                                    val idx = rawText.trim().toIntOrNull()
                                    val str = if (idx != null && idx in sharedStrings.indices) {
                                        sharedStrings[idx]
                                    } else {
                                        ""
                                    }
                                    str to false
                                }
                                "inlineStr", "str" -> rawText to false
                                "b" -> (if (rawText.trim() == "1") "TRUE" else "FALSE") to false
                                "e" -> rawText to false
                                else -> formatPlainNumberIfWhole(rawText) to rawText.trim().isNotEmpty()
                            }
                            rowCells[cellColIndex] = resolved to isNumeric
                            inCell = false
                        }
                        "row" -> {
                            val maxCol = rowCells.keys.maxOrNull() ?: -1
                            if (maxCol >= 0) {
                                val cellList = (0..maxCol).map { idx -> rowCells[idx]?.first ?: "" }
                                val numFlags = (0..maxCol).map { idx -> rowCells[idx]?.second ?: false }
                                rows.add(RawParsedRow(currentRowNumber, cellList, numFlags))
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun formatPlainNumberIfWhole(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.endsWith(".0")) {
            val withoutDotZero = trimmed.removeSuffix(".0")
            if (withoutDotZero.all { it.isDigit() || it == '-' }) {
                return withoutDotZero
            }
        }
        return trimmed
    }

    private fun tryConvertExcelSerialToIsoDate(raw: String): String? {
        val serial = raw.trim().toDoubleOrNull() ?: return null
        if (serial < 1.0 || serial > 80_000.0) return null
        val wholeDays = floor(serial).toInt()
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(1899, Calendar.DECEMBER, 30, 0, 0, 0)
            add(Calendar.DAY_OF_YEAR, wholeDays)
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(cal.time)
    }

    private fun columnIndexFromRef(cellRef: String): Int {
        var index = 0
        for (ch in cellRef) {
            if (ch in 'A'..'Z') {
                index = index * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                index = index * 26 + (ch - 'a' + 1)
            } else {
                break
            }
        }
        return (index - 1).coerceAtLeast(0)
    }

    private fun columnLetter(colIndexZeroBased: Int): String {
        var n = colIndexZeroBased + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun newXmlPullParser(xmlBytes: ByteArray): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newPullParser().apply {
            setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        }
    }

    private fun localName(parser: XmlPullParser): String {
        return parser.name.substringAfter(':', parser.name)
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, content: String) {
        val entry = ZipEntry(name)
        zos.putNextEntry(entry)
        zos.write(content.toByteArray(StandardCharsets.UTF_8))
        zos.closeEntry()
    }

    private fun buildContentTypesXml(sheetCount: Int): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        sb.append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">\n")
        sb.append("  <Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>\n")
        sb.append("  <Default Extension=\"xml\" ContentType=\"application/xml\"/>\n")
        sb.append("  <Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.workbook+xml\"/>\n")
        sb.append("  <Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>\n")
        for (idx in 1..sheetCount) {
            sb.append("  <Override PartName=\"/xl/worksheets/sheet$idx.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>\n")
        }
        sb.append("</Types>")
        return sb.toString()
    }

    private fun buildRootRelsXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
        </Relationships>
    """.trimIndent()

    private fun buildWorkbookXml(sheets: List<SpreadsheetSheet>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        sb.append("<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">\n")
        sb.append("  <sheets>\n")
        sheets.forEachIndexed { idx, sheet ->
            val safeName = escapeXml(sanitizeSheetName(sheet.name))
            sb.append("    <sheet name=\"$safeName\" sheetId=\"${idx + 1}\" r:id=\"rId${idx + 1}\"/>\n")
        }
        sb.append("  </sheets>\n")
        sb.append("</workbook>")
        return sb.toString()
    }

    private fun buildWorkbookRelsXml(sheetCount: Int): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        sb.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">\n")
        for (idx in 1..sheetCount) {
            sb.append("  <Relationship Id=\"rId$idx\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet$idx.xml\"/>\n")
        }
        val styleId = sheetCount + 1
        sb.append("  <Relationship Id=\"rId$styleId\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>\n")
        sb.append("</Relationships>")
        return sb.toString()
    }

    private fun buildStylesXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
          <fonts count="2">
            <font><sz val="11"/><name val="Calibri"/></font>
            <font><b/><sz val="11"/><color rgb="FF065F46"/><name val="Calibri"/></font>
          </fonts>
          <fills count="3">
            <fill><patternFill patternType="none"/></fill>
            <fill><patternFill patternType="gray125"/></fill>
            <fill><patternFill patternType="solid"><fgColor rgb="FFD1FAE5"/><bgColor indexed="64"/></patternFill></fill>
          </fills>
          <borders count="2">
            <border><left/><right/><top/><bottom/><diagonal/></border>
            <border>
              <left style="thin"><color rgb="FFD1D5DB"/></left>
              <right style="thin"><color rgb="FFD1D5DB"/></right>
              <top style="thin"><color rgb="FFD1D5DB"/></top>
              <bottom style="thin"><color rgb="FFD1D5DB"/></bottom>
              <diagonal/>
            </border>
          </borders>
          <cellStyleXfs count="1">
            <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
          </cellStyleXfs>
          <cellXfs count="3">
            <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
            <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>
            <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1"><alignment wrapText="1" vertical="top"/></xf>
          </cellXfs>
          <cellStyles count="1">
            <cellStyle name="Normal" xfId="0" builtinId="0"/>
          </cellStyles>
        </styleSheet>
    """.trimIndent()

    private fun buildWorksheetXml(sheet: SpreadsheetSheet): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append('\n')
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append('\n')

        val colWidths = sheet.headers.mapIndexed { colIdx, header ->
            val maxContent = max(
                header.length,
                sheet.rows.maxOfOrNull { it.getOrElse(colIdx) { "" }.length } ?: 12,
            )
            min(44, max(14, maxContent + 4))
        }
        if (colWidths.isNotEmpty()) {
            sb.append("  <cols>\n")
            colWidths.forEachIndexed { idx, width ->
                sb.append("""    <col min="${idx + 1}" max="${idx + 1}" width="$width" customWidth="1"/>""")
                sb.append('\n')
            }
            sb.append("  </cols>\n")
        }

        sb.append("  <sheetData>\n")
        appendXmlRow(sb, rowNumber = 1, cells = sheet.headers, styleIndex = 1)
        sheet.rows.forEachIndexed { idx, row ->
            val padded = sheet.headers.indices.map { c -> row.getOrElse(c) { "" } }
            appendXmlRow(sb, rowNumber = idx + 2, cells = padded, styleIndex = 2)
        }
        sb.append("  </sheetData>\n")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun appendXmlRow(
        sb: StringBuilder,
        rowNumber: Int,
        cells: List<String>,
        styleIndex: Int,
    ) {
        sb.append("""    <row r="$rowNumber">""")
        cells.forEachIndexed { colIdx, value ->
            val ref = "${columnLetter(colIdx)}$rowNumber"
            val escaped = escapeXml(stripInvalidXmlChars(value))
            sb.append("""<c r="$ref" t="inlineStr" s="$styleIndex"><is><t xml:space="preserve">$escaped</t></is></c>""")
        }
        sb.append("</row>\n")
    }

    private fun sanitizeSheetName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/?*\\[\\]:]"), " ").trim()
        return (cleaned.ifEmpty { "Data" }).take(31)
    }

    private fun stripInvalidXmlChars(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val valid = ch == '\t' || ch == '\n' || ch == '\r' ||
                (ch in '\u0020'..'\uD7FF') || (ch in '\uE000'..'\uFFFD')
            if (valid) sb.append(ch)
        }
        return sb.toString()
    }

    private fun escapeXml(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
