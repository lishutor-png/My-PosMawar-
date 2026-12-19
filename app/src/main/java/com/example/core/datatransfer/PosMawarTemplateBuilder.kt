package com.example.core.datatransfer

object PosMawarTemplateBuilder {

    fun buildOfficialTemplateBytes(format: DataFileFormat): ByteArray {
        return when (format) {
            DataFileFormat.XLSX -> {
                XlsxCodec.writeXlsx(
                    sheets = listOf(
                        SpreadsheetSheet(
                            name = "Template Peserta",
                            headers = OfficialTemplateSpec.OFFICIAL_HEADERS,
                            rows = OfficialTemplateSpec.FICTIONAL_EXAMPLE_ROWS,
                        ),
                        SpreadsheetSheet(
                            name = "Petunjuk Pengisian",
                            headers = OfficialTemplateSpec.INSTRUCTION_HEADERS,
                            rows = OfficialTemplateSpec.INSTRUCTION_ROWS,
                        ),
                    ),
                )
            }
            DataFileFormat.CSV -> {
                CsvCodec.writeCsv(
                    headers = OfficialTemplateSpec.OFFICIAL_HEADERS,
                    rows = OfficialTemplateSpec.FICTIONAL_EXAMPLE_ROWS,
                    commentLines = OfficialTemplateSpec.CSV_COMMENT_INSTRUCTIONS,
                )
            }
        }
    }

    fun defaultTemplateFileName(format: DataFileFormat): String {
        return "template_posmawar_peserta_keluarga.${format.extension}"
    }
}
