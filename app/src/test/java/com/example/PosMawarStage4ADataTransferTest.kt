package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.datatransfer.CsvCodec
import com.example.core.datatransfer.DataFileFormat
import com.example.core.datatransfer.DuplicateReason
import com.example.core.datatransfer.DuplicateResolution
import com.example.core.datatransfer.ExportColumn
import com.example.core.datatransfer.ExportRequest
import com.example.core.datatransfer.ExportScope
import com.example.core.datatransfer.OfficialTemplateSpec
import com.example.core.datatransfer.PosMawarTemplateBuilder
import com.example.core.datatransfer.SpreadsheetSheet
import com.example.core.datatransfer.XlsxCodec
import com.example.core.model.ParticipantCategory
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.repository.DataImportExportRepository
import com.example.data.repository.ParticipantRepository
import com.example.data.repository.VisitActivityRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage4ADataTransferTest {

    private lateinit var context: Context
    private lateinit var hostDb: PosMawarHostDatabase
    private lateinit var participantRepo: ParticipantRepository
    private lateinit var visitRepo: VisitActivityRepository
    private lateinit var transferRepo: DataImportExportRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        hostDb = Room.inMemoryDatabaseBuilder(context, PosMawarHostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        participantRepo = ParticipantRepository(hostDb)
        visitRepo = VisitActivityRepository(hostDb)
        transferRepo = DataImportExportRepository(hostDb)
    }

    @After
    fun tearDown() {
        hostDb.close()
    }

    @Test
    fun `import excel xlsx valid menyimpan keluarga peserta relasi dan riwayat import`() = runTest {
        val xlsxBytes = PosMawarTemplateBuilder.buildOfficialTemplateBytes(DataFileFormat.XLSX)
        val preview = transferRepo.parseAndValidateImport(
            fileName = "template_posmawar_peserta_keluarga.xlsx",
            rawBytes = xlsxBytes,
        )

        assertTrue(preview.structureError ?: "structureValid was false", preview.structureValid)
        assertEquals(DataFileFormat.XLSX, preview.format)
        assertEquals(3, preview.totalRows)
        assertEquals(3, preview.validNewRows.size)
        assertEquals(0, preview.invalidRowCount)
        assertEquals(0, preview.duplicateCount)

        val result = transferRepo.executeImport(
            preview = preview,
            duplicateDecisions = emptyMap(),
            confirmedUpdateRows = emptySet(),
        )

        assertEquals("BERHASIL", result.status)
        assertEquals(3, result.savedNewCount)
        assertEquals(0, result.updatedCount)

        val families = participantRepo.observeActiveFamilies().first()
        assertEquals(2, families.size)

        val participants = participantRepo.observeActiveParticipants().first()
        assertEquals(3, participants.size)

        val baby = participants.first { it.fullName == "Bima Contoh" }
        assertEquals("Rina Contoh", baby.guardianName)
        assertEquals("Ibu Kandung", baby.guardianRelationship)
        assertEquals(null, baby.nikNormalized)

        val history = transferRepo.getImportHistory()
        assertEquals(1, history.size)
        assertEquals(3, history.first().savedRows)
    }

    @Test
    fun `import csv valid termasuk delimiter titik koma dan komentar petunjuk`() = runTest {
        // 1. Template CSV resmi (dengan komentar petunjuk #)
        val templateCsv = PosMawarTemplateBuilder.buildOfficialTemplateBytes(DataFileFormat.CSV)
        val previewTemplate = transferRepo.parseAndValidateImport(
            fileName = "template.csv",
            rawBytes = templateCsv,
        )
        assertTrue(previewTemplate.structureValid)
        assertEquals(3, previewTemplate.validNewRows.size)

        // 2. CSV dengan pemisah titik koma ';' (format Excel regional Indonesia)
        val semicolonCsv = """
            Nomor KK;Nama kepala keluarga;Alamat;RT;RW;Nama peserta;NIK;Tanggal lahir;Jenis kelamin;Nomor telepon;Nama wali;Hubungan dengan wali;Kategori peserta;Catatan pendaftaran
            3374990000000010;Hendra Wijaya;Jl. Mawar Blok A;03;RW 04;Maya Wijaya;3374991204930001;12/04/1993;Perempuan;081233445566;;;Ibu Nifas dan Menyusui;Nifas minggu ke-2
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val previewSemicolon = transferRepo.parseAndValidateImport(
            fileName = "data_semicolon.csv",
            rawBytes = semicolonCsv,
        )
        assertTrue(previewSemicolon.structureValid)
        assertEquals(1, previewSemicolon.validNewRows.size)

        val res = transferRepo.executeImport(
            preview = previewSemicolon,
            duplicateDecisions = emptyMap(),
            confirmedUpdateRows = emptySet(),
        )
        assertEquals(1, res.savedNewCount)

        val saved = participantRepo.observeActiveParticipants().first().first()
        assertEquals("1993-04-12", saved.birthDate)
        assertEquals("P", saved.gender)
        assertEquals(ParticipantCategory.IBU_NIFAS_MENYUSUI.name, saved.primaryCategory)
    }

    @Test
    fun `validasi menolak format tanggal salah dan kolom wajib kosong serta struktur kolom rusak`() = runTest {
        val badRowsCsv = CsvCodec.writeCsv(
            headers = OfficialTemplateSpec.OFFICIAL_HEADERS,
            rows = listOf(
                // Tanggal tidak valid di kalender (30 Feb)
                listOf("3374990000000001", "Keluarga A", "Jl. Mawar 1", "01", "RW 04", "Siti Uji", "", "2024-02-30", "P", "", "", "", "Balita", ""),
                // Kolom wajib kosong (Nama peserta, jenis kelamin tidak dikenal, NIK 5 digit, tanggal masa depan)
                listOf("12345", "", "Jl. Mawar 2", "02", "RW 04", "", "999", "2099-01-01", "X", "12", "", "", "Kategori Asing", ""),
            ),
        )

        val preview = transferRepo.parseAndValidateImport("uji_invalid.csv", badRowsCsv)
        assertTrue(preview.structureValid)
        assertEquals(2, preview.totalRows)
        assertEquals(0, preview.validRowCount)
        assertEquals(2, preview.invalidRowCount)
        assertTrue(preview.rowErrors[0].messages.any { it.contains("tanggal lahir", ignoreCase = true) })
        assertTrue(preview.rowErrors[1].messages.any { it.contains("Nama kepala keluarga wajib", ignoreCase = true) })
        assertTrue(preview.rowErrors[1].messages.any { it.contains("Nama peserta wajib", ignoreCase = true) })
        assertTrue(preview.rowErrors[1].messages.any { it.contains("16 digit", ignoreCase = true) })

        // File dengan struktur kolom tidak sesuai template
        val wrongHeaderCsv = "KolomA,KolomB\n1,2\n".toByteArray(StandardCharsets.UTF_8)
        val badStruct = transferRepo.parseAndValidateImport("struktur_salah.csv", wrongHeaderCsv)
        assertFalse(badStruct.structureValid)
        assertNotNull(badStruct.structureError)
    }

    @Test
    fun `deteksi nomor KK konflik dan NIK duplikat di dalam file import`() = runTest {
        participantRepo.createFamily(
            headOfFamilyName = "Bapak Santoso",
            address = "Jl. Mawar 10",
            familyCardNumber = "3374010101010001",
        )

        val conflictBytes = XlsxCodec.writeXlsx(
            sheets = listOf(
                SpreadsheetSheet(
                    name = "Data",
                    headers = OfficialTemplateSpec.OFFICIAL_HEADERS,
                    rows = listOf(
                        // Konflik Nomor KK dengan kepala keluarga berbeda di DB
                        listOf("3374010101010001", "Bapak Lain", "Jl. Mawar 10", "01", "RW 04", "Anak A", "3374010101220001", "2022-01-01", "L", "", "", "", "Balita", ""),
                        // Baris valid pertama memakai NIK 3374010202230002
                        listOf("3374010101010009", "Keluarga Baru", "Jl. Mawar 11", "01", "RW 04", "Anak B", "3374010202230002", "2023-02-02", "P", "", "", "", "Balita", ""),
                        // Baris berikutnya memakai NIK yang sama persis di dalam satu file
                        listOf("3374010101010009", "Keluarga Baru", "Jl. Mawar 11", "01", "RW 04", "Anak C", "3374010202230002", "2024-03-03", "P", "", "", "", "Bayi", ""),
                    ),
                ),
            ),
        )

        val preview = transferRepo.parseAndValidateImport("konflik_kk_nik.xlsx", conflictBytes)
        assertTrue(preview.structureValid)
        assertEquals(3, preview.totalRows)
        assertEquals(1, preview.validNewRows.size)
        assertEquals(2, preview.invalidRowCount)
        assertTrue(preview.rowErrors.any { err -> err.messages.any { it.contains("Nomor KK") } })
        assertTrue(preview.rowErrors.any { err -> err.messages.any { it.contains("duplikat di dalam file") } })
    }

    @Test
    fun `deteksi duplikat peserta membutuhkan konfirmasi eksplisit dan menjaga ID permanen serta riwayat kunjungan`() = runTest {
        val fam = participantRepo.createFamily(
            headOfFamilyName = "Wahyu Pratama",
            address = "Jl. Melati No. 5",
            familyCardNumber = "3374010505050001",
        )
        val existing = participantRepo.registerParticipant(
            fullName = "Dewi Anggraini",
            gender = "P",
            birthDate = "1995-08-17",
            category = ParticipantCategory.IBU_HAMIL,
            address = "Jl. Melati No. 5",
            participantCode = "PM-0777",
            familyId = fam.familyId,
            nik = "3374015708950001",
            primaryPhone = "081299990001",
        )
        val session = visitRepo.openSession("2026-12-UJI", "2026-12-09", "Posyandu Uji")
        val visit = visitRepo.registerVisit(session.sessionId, existing.participantId)
        visitRepo.recordBasicMeasurement(visit.visitId, "WEIGHT_KG", 56.0, unit = "kg")
        visitRepo.recordBasicExamination(visit.visitId, "KEHAMILAN", "Kontrol awal")

        val xlsx = XlsxCodec.writeXlsx(
            sheets = listOf(
                SpreadsheetSheet(
                    name = "Import",
                    headers = OfficialTemplateSpec.OFFICIAL_HEADERS,
                    rows = listOf(
                        // Cocok NIK yang sama (data baru: alamat diperbarui & naik kategori ke Ibu Nifas)
                        listOf("3374010505050001", "Wahyu Pratama", "Jl. Melati No. 5B", "02", "RW 04", "Dewi Anggraini", "3374015708950001", "1995-08-17", "Perempuan", "081299998888", "", "", "Ibu Nifas dan Menyusui", "Sudah melahirkan"),
                        // Cocok kemiripan keluarga + nama mirip + tanggal lahir sama (tanpa NIK)
                        listOf("3374010505050001", "Wahyu Pratama", "Jl. Melati No. 5", "02", "RW 04", "Dewi Anggraini", "", "1995-08-17", "P", "", "", "", "Ibu Nifas dan Menyusui", ""),
                    ),
                ),
            ),
        )

        val preview = transferRepo.parseAndValidateImport("duplikat.xlsx", xlsx)
        assertTrue(preview.structureValid)
        // Baris kedua ditolak sebagai duplikat internal file dari baris pertama, baris pertama terdeteksi duplikat DB
        assertEquals(1, preview.duplicateCount)
        assertEquals(DuplicateReason.SAME_NIK, preview.duplicateCandidates.first().reason)
        val dupRow = preview.duplicateCandidates.first().rowNumber

        // Tanpa konfirmasi eksplisit -> wajib menolak
        try {
            transferRepo.executeImport(
                preview = preview,
                duplicateDecisions = mapOf(dupRow to DuplicateResolution.UPDATE_EXISTING),
                confirmedUpdateRows = emptySet(),
            )
            fail("Pembaruan duplikat tanpa konfirmasi eksplisit seharusnya ditolak")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message?.contains("konfirmasi", ignoreCase = true) == true)
        }

        // Dengan konfirmasi eksplisit -> memperbarui profil tetapi mempertahankan participant_id, participant_code & riwayat
        val result = transferRepo.executeImport(
            preview = preview,
            duplicateDecisions = mapOf(dupRow to DuplicateResolution.UPDATE_EXISTING),
            confirmedUpdateRows = setOf(dupRow),
        )
        assertEquals(1, result.updatedCount)

        val updated = participantRepo.getActiveParticipant(existing.participantId)!!
        assertEquals(existing.participantId, updated.participantId)
        assertEquals("PM-0777", updated.participantCode)
        assertEquals("Jl. Melati No. 5B", updated.address)
        assertEquals(ParticipantCategory.IBU_NIFAS_MENYUSUI.name, updated.primaryCategory)

        val visits = visitRepo.getVisitsForParticipant(existing.participantId)
        assertEquals(1, visits.size)
        val bundle = visitRepo.getVisitWithClinicalRecords(visit.visitId)!!
        assertEquals(1, bundle.measurements.size)
        assertEquals(1, bundle.examinations.size)
    }

    @Test
    fun `import dengan sebagian baris bermasalah menyimpan baris valid dan melaporkan error per baris`() = runTest {
        val mixedCsv = CsvCodec.writeCsv(
            headers = OfficialTemplateSpec.OFFICIAL_HEADERS,
            rows = listOf(
                listOf("3374990000000101", "Keluarga Satu", "Jl. Mawar 1", "01", "RW 04", "Balita Satu", "", "2023-05-01", "L", "081211110001", "Ibu Satu", "Ibu", "Balita", ""),
                listOf("3374990000000102", "Keluarga Dua", "Jl. Mawar 2", "01", "RW 04", "Salah Tanggal", "", "99-99-9999", "P", "", "", "", "Bayi", ""),
                listOf("3374990000000103", "Keluarga Tiga", "Jl. Mawar 3", "02", "RW 04", "Lansia Tiga", "", "1957-09-20", "P", "081211110003", "", "", "Lansia", ""),
            ),
        )

        val preview = transferRepo.parseAndValidateImport("campuran.csv", mixedCsv)
        assertEquals(3, preview.totalRows)
        assertEquals(2, preview.validNewRows.size)
        assertEquals(1, preview.invalidRowCount)

        val result = transferRepo.executeImport(
            preview = preview,
            duplicateDecisions = emptyMap(),
            confirmedUpdateRows = emptySet(),
        )
        assertEquals("SEBAGIAN", result.status)
        assertEquals(2, result.savedNewCount)
        assertEquals(1, result.invalidRowsCount)
        assertEquals(2, participantRepo.observeActiveParticipants().first().size)
    }

    @Test
    fun `import gagal di tengah transaksi melakukan rollback penuh sehingga data lama tetap utuh`() = runTest {
        val existingFam = participantRepo.createFamily("Keluarga Lama", "Jl. Lama No. 1")
        val existingParticipant = participantRepo.registerParticipant(
            fullName = "Peserta Lama Tetap Utuh",
            gender = "P",
            birthDate = "1990-01-01",
            category = ParticipantCategory.IBU_HAMIL,
            address = "Jl. Lama No. 1",
            familyId = existingFam.familyId,
        )

        val incomingCsv = CsvCodec.writeCsv(
            headers = OfficialTemplateSpec.OFFICIAL_HEADERS,
            rows = listOf(
                listOf("3374990000000888", "Keluarga Gagal", "Jl. Baru 88", "04", "RW 04", "Peserta Tidak Tersimpan", "", "2024-04-04", "L", "", "", "", "Bayi", ""),
            ),
        )
        val preview = transferRepo.parseAndValidateImport("gagal_tengah.csv", incomingCsv)
        assertEquals(1, preview.validNewRows.size)

        try {
            transferRepo.executeImport(
                preview = preview,
                duplicateDecisions = emptyMap(),
                confirmedUpdateRows = emptySet(),
                beforeCommitHookForTest = {
                    throw IllegalStateException("Simulasi kegagalan penyimpanan di tengah transaksi")
                },
            )
            fail("Import seharusnya melempar exception")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message?.contains("Simulasi kegagalan") == true)
        }

        // Data baru tidak boleh tersimpan setengah, dan data lama tetap utuh 100%
        val allParticipants = participantRepo.observeActiveParticipants().first()
        assertEquals(1, allParticipants.size)
        assertEquals(existingParticipant.participantId, allParticipants.first().participantId)

        val allFamilies = participantRepo.observeActiveFamilies().first()
        assertEquals(1, allFamilies.size)
        assertEquals(existingFam.familyId, allFamilies.first().familyId)

        val history = transferRepo.getImportHistory()
        assertEquals(1, history.size)
        assertEquals("GAGAL", history.first().status)
    }

    @Test
    fun `export excel dan csv menghasilkan file valid berdasarkan cakupan dan tidak menyertakan data pemeriksaan`() = runTest {
        val fam = participantRepo.createFamily(
            headOfFamilyName = "Susanto",
            address = "Jl. Kenanga 12",
            familyCardNumber = "3374011212120001",
            rt = "03",
        )
        val ibu = participantRepo.registerParticipant(
            fullName = "Ratna Sari",
            gender = "P",
            birthDate = "1994-06-10",
            category = ParticipantCategory.IBU_HAMIL,
            address = "Jl. Kenanga 12",
            familyId = fam.familyId,
            nik = "3374015006940001",
            primaryPhone = "081234567890",
        )
        val bayi = participantRepo.registerParticipant(
            fullName = "Adit Pratama",
            gender = "L",
            birthDate = "2026-01-05",
            category = ParticipantCategory.BAYI,
            address = "Jl. Kenanga 12",
            familyId = fam.familyId,
            guardianName = "Ratna Sari",
            guardianRelationship = "Ibu Kandung",
        )

        // Catat pemeriksaan rahasia -> TIDAK boleh pernah muncul dalam export peserta umum
        val session = visitRepo.openSession("2026-12-EXP", "2026-12-09", "Posyandu Ekspor")
        val visit = visitRepo.registerVisit(session.sessionId, ibu.participantId)
        visitRepo.recordBasicExamination(visit.visitId, "KEHAMILAN", "DIAGNOSIS_RAHASIA_KLINIS_123")

        // 1. Export Excel peserta berdasarkan kategori Ibu Hamil
        val xlsxPrepared = transferRepo.prepareExport(
            ExportRequest(
                scope = ExportScope.BY_CATEGORY,
                format = DataFileFormat.XLSX,
                selectedColumns = listOf(
                    ExportColumn.PARTICIPANT_CODE,
                    ExportColumn.NAMA_PESERTA,
                    ExportColumn.NIK,
                    ExportColumn.KATEGORI,
                ),
                categoryFilter = ParticipantCategory.IBU_HAMIL,
            ),
        )
        assertEquals(1, xlsxPrepared.rowCount)
        assertTrue(xlsxPrepared.sensitiveColumns.contains(ExportColumn.NIK))
        val parsedXlsx = XlsxCodec.parseXlsx(xlsxPrepared.bytes)
        assertEquals(1, parsedXlsx.rows.size)
        assertEquals("Ratna Sari", parsedXlsx.rows.first().cells[1])
        assertFalse(
            String(xlsxPrepared.bytes, StandardCharsets.UTF_8).contains("DIAGNOSIS_RAHASIA_KLINIS_123"),
        )
        transferRepo.recordCompletedExport(xlsxPrepared, "export_ibu_hamil.xlsx")

        // 2. Export CSV berdasarkan keluarga (termasuk ibu & bayi)
        val csvPrepared = transferRepo.prepareExport(
            ExportRequest(
                scope = ExportScope.BY_FAMILY,
                format = DataFileFormat.CSV,
                selectedColumns = listOf(
                    ExportColumn.NAMA_PESERTA,
                    ExportColumn.HUBUNGAN_WALI,
                    ExportColumn.KATEGORI,
                ),
                familyIdFilter = fam.familyId,
            ),
        )
        assertEquals(2, csvPrepared.rowCount)
        assertTrue(csvPrepared.sensitiveColumns.isEmpty())
        val parsedCsv = CsvCodec.parseCsv(csvPrepared.bytes)
        assertEquals(2, parsedCsv.rows.size)
        assertFalse(
            String(csvPrepared.bytes, StandardCharsets.UTF_8).contains("DIAGNOSIS_RAHASIA_KLINIS_123"),
        )
        transferRepo.recordCompletedExport(csvPrepared, "export_keluarga_susanto.csv")

        // 3. Export Excel Data Keluarga
        val familyExport = transferRepo.prepareExport(
            ExportRequest(
                scope = ExportScope.FAMILIES,
                format = DataFileFormat.XLSX,
                selectedColumns = ExportColumn.availableFor(ExportScope.FAMILIES),
            ),
        )
        assertEquals(1, familyExport.rowCount)
        val parsedFamXlsx = XlsxCodec.parseXlsx(familyExport.bytes)
        val famCols = ExportColumn.availableFor(ExportScope.FAMILIES)
        val countColIndex = famCols.indexOf(ExportColumn.JUMLAH_ANGGOTA)
        assertEquals("Susanto", parsedFamXlsx.rows.first().cells[1])
        assertEquals("2", parsedFamXlsx.rows.first().cells[countColIndex])

        val exportHistory = transferRepo.getExportHistory()
        assertEquals(2, exportHistory.size)
        assertEquals(ibu.participantId, participantRepo.getActiveParticipant(ibu.participantId)?.participantId)
        assertEquals(bayi.participantId, participantRepo.getActiveParticipant(bayi.participantId)?.participantId)
    }
}
