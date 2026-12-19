package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.ParticipantCategory
import com.example.core.qr.PosMawarQrCodec
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.repository.ParticipantRepository
import com.example.data.repository.QrLookupResult
import com.example.data.repository.VisitActivityRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarTahap3Test {

    private lateinit var context: Context
    private lateinit var dbFile: File
    private lateinit var hostDb: PosMawarHostDatabase
    private lateinit var participantRepo: ParticipantRepository
    private lateinit var visitRepo: VisitActivityRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbFile = context.getDatabasePath("posmawar_tahap3_persist_test.db")
        if (dbFile.exists()) dbFile.delete()
        hostDb = Room.inMemoryDatabaseBuilder(context, PosMawarHostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        participantRepo = ParticipantRepository(hostDb)
        visitRepo = VisitActivityRepository(hostDb)
    }

    @After
    fun tearDown() {
        hostDb.close()
        if (dbFile.exists()) dbFile.delete()
    }

    @Test
    fun `tambah peserta tanpa NIK dengan wali dan edit identitas mempertahankan ID permanen serta riwayat kunjungan`() = runTest {
        val family = participantRepo.createFamily(
            headOfFamilyName = "Wahyu Hidayat",
            address = "Jl. Melati No. 14",
            familyCardNumber = null,
            rt = "03",
            rw = "RW 04",
        )

        val baby = participantRepo.registerParticipant(
            fullName = "Bayi Aisyah",
            gender = "P",
            birthDate = "2026-03-01",
            category = ParticipantCategory.BAYI,
            address = family.address,
            familyId = family.familyId,
            nik = null, // NIK opsional / tidak wajib
            primaryPhone = "081211112222",
            guardianName = "Ibu Rina",
            registrationNote = "Lahir normal",
        )
        assertEquals(null, baby.nikNormalized)
        assertEquals("Ibu Rina", baby.guardianName)
        assertTrue(baby.participantCode.startsWith("PM-"))

        val session = visitRepo.openSession("2026-12-T3", "2026-12-09", "Posyandu Tahap 3")
        val visit = visitRepo.registerVisit(session.sessionId, baby.participantId)
        visitRepo.recordBasicMeasurement(visit.visitId, "WEIGHT_KG", 7.2, unit = "kg")

        // Edit identitas peserta tanpa mengubah participantId
        val edited = participantRepo.updateParticipantProfile(
            participantId = baby.participantId,
            newFullName = "Aisyah Putri Hidayat",
            newAddress = "Jl. Melati No. 15",
            newGuardianName = "Rina Hidayat",
        )
        assertEquals(baby.participantId, edited.participantId)
        assertEquals(baby.participantCode, edited.participantCode)

        val linkedVisits = visitRepo.getVisitsForParticipant(baby.participantId)
        assertEquals(1, linkedVisits.size)
        assertEquals(visit.visitId, linkedVisits.first().visitId)
    }

    @Test
    fun `perubahan kategori mencatat riwayat kategori berurutan tanpa membuat peserta baru atau menghapus pemeriksaan`() = runTest {
        val participant = participantRepo.registerParticipant(
            fullName = "Putri Lestari",
            gender = "P",
            birthDate = "1996-07-12",
            category = ParticipantCategory.IBU_HAMIL,
            address = "Jl. Kenanga 2",
        )
        val session = visitRepo.openSession("2026-12-CAT", "2026-12-09", "Posyandu Kategori")
        val visit = visitRepo.registerVisit(session.sessionId, participant.participantId)
        visitRepo.recordBasicExamination(visit.visitId, "KEHAMILAN", "Kontrol kehamilan normal")

        val updated = participantRepo.changeParticipantCategory(
            participantId = participant.participantId,
            newCategory = ParticipantCategory.IBU_NIFAS_MENYUSUI,
            reason = "Ibu sudah melahirkan",
        )

        assertEquals(participant.participantId, updated.participantId)
        assertEquals(ParticipantCategory.IBU_NIFAS_MENYUSUI.name, updated.primaryCategory)
        assertEquals(1, participantRepo.observeActiveParticipants().first().size)

        val history = participantRepo.getCategoryHistory(participant.participantId)
        assertEquals(2, history.size)
        assertEquals(1, history.count { it.isActive })
        assertEquals(ParticipantCategory.IBU_NIFAS_MENYUSUI.name, history.first { it.isActive }.categoryCode)
        assertEquals(ParticipantCategory.IBU_HAMIL.name, history.first { !it.isActive }.categoryCode)

        // Riwayat kunjungan & pemeriksaan lama tetap ada
        val visitBundle = visitRepo.getVisitWithClinicalRecords(visit.visitId)
        assertNotNull(visitBundle)
        assertEquals(1, visitBundle!!.examinations.size)
    }

    @Test
    fun `relasi keluarga edit keluarga dan pencarian peserta berdasarkan nama atau kode`() = runTest {
        val family = participantRepo.createFamily(
            headOfFamilyName = "Slamet Riyadi",
            address = "Jl. Mawar 7",
            familyCardNumber = "3374011122334455",
            rt = "01",
            rw = "RW 04",
        )
        val updatedFamily = participantRepo.updateFamily(
            familyId = family.familyId,
            headOfFamilyName = "Slamet Riyadi, S.Pd",
            address = "Jl. Mawar 7A",
            familyCardNumber = "3374011122334455",
            rt = "02",
            rw = "RW 04",
            village = "Kelurahan Manyaran",
        )
        assertEquals("Jl. Mawar 7A", updatedFamily.address)

        val p1 = participantRepo.registerParticipant(
            fullName = "Dewi Kartika",
            gender = "P",
            birthDate = "1998-01-05",
            category = ParticipantCategory.IBU_HAMIL,
            address = updatedFamily.address,
            participantCode = "PM-1010",
            familyId = family.familyId,
        )
        val p2 = participantRepo.registerParticipant(
            fullName = "Bima Pratama",
            gender = "L",
            birthDate = "2024-02-10",
            category = ParticipantCategory.BALITA,
            address = updatedFamily.address,
            participantCode = "PM-1011",
            familyId = family.familyId,
        )

        val familyRelation = participantRepo.getFamilyWithParticipants(family.familyId)
        assertNotNull(familyRelation)
        assertEquals(2, familyRelation!!.participants.size)

        val byName = participantRepo.searchActiveParticipants("Kartika").first()
        assertEquals(1, byName.size)
        assertEquals(p1.participantId, byName.first().participantId)

        val byCode = participantRepo.searchActiveParticipants("PM-1011").first()
        assertEquals(1, byCode.size)
        assertEquals(p2.participantId, byCode.first().participantId)
    }

    @Test
    fun `pembuatan pemindaian penggantian pencabutan QR acak dan pemisahan QR Host`() = runTest {
        val participant = participantRepo.registerParticipant(
            fullName = "Rahma Yanti",
            gender = "P",
            birthDate = "1958-10-12",
            category = ParticipantCategory.LANSIA,
            address = "Jl. Rahasia No. 99",
            nik = "3374019999887766",
            issueQrCode = true,
        )
        val details = participantRepo.getParticipantFullDetails(participant.participantId)!!
        val originalQr = details.qrCodes.first { it.isActive }

        // QR harus acak dan TIDAK mengandung NIK, nama, alamat, atau info kesehatan
        assertTrue(originalQr.qrToken.startsWith(IdGenerator.PARTICIPANT_QR_PREFIX))
        assertFalse(originalQr.qrToken.contains("Rahma", ignoreCase = true))
        assertFalse(originalQr.qrToken.contains("337401"))
        assertFalse(originalQr.qrToken.contains("LANSIA"))

        // Encode ke BitMatrix & decode kembali menggunakan PosMawarQrCodec
        val matrix = PosMawarQrCodec.encodeQrMatrix(originalQr.qrToken, size = 160)
        val decodedPayload = PosMawarQrCodec.decodeFromBitMatrix(matrix)
        assertEquals(originalQr.qrToken, decodedPayload)

        // Lookup berhasil menemukan peserta
        val found = participantRepo.findParticipantByQrPayload(decodedPayload!!)
        assertTrue(found is QrLookupResult.Found)
        assertEquals(participant.participantId, (found as QrLookupResult.Found).participant.participantId)

        // QR koneksi Host harus dibedakan dan tidak dianggap QR peserta
        val hostQrResult = participantRepo.findParticipantByQrPayload("POSMAWAR:NET:192.168.43.1:8080")
        assertTrue(hostQrResult is QrLookupResult.HostConnectionQrDetected)

        // Penggantian QR menonaktifkan QR lama dan membuat token baru
        val replacedQr = participantRepo.issueOrReplaceParticipantQr(participant.participantId)
        assertNotEquals(originalQr.qrToken, replacedQr.qrToken)
        assertTrue(participantRepo.findParticipantByQrPayload(originalQr.qrToken) is QrLookupResult.NotFoundOrRevoked)
        assertTrue(participantRepo.findParticipantByQrPayload(replacedQr.qrToken) is QrLookupResult.Found)

        // Pencabutan QR membuat QR tidak bisa dipakai lagi
        val revokedCount = participantRepo.revokeParticipantQr(participant.participantId)
        assertEquals(1, revokedCount)
        assertTrue(participantRepo.findParticipantByQrPayload(replacedQr.qrToken) is QrLookupResult.NotFoundOrRevoked)
    }

    @Test
    fun `arsip dan pemulihan peserta serta persistensi data setelah database ditutup dan dibuka kembali`() = runTest {
        // Buka database file nyata
        val dbFirstSession = PosMawarHostDatabase.build(context, dbFile.name)
        val repo1 = ParticipantRepository(dbFirstSession)
        val savedId: String
        try {
            val fam = repo1.createFamily("Eko Prasetyo", "Jl. Dahlia No. 5")
            val p = repo1.registerParticipant(
                fullName = "Zaki Prasetyo",
                gender = "L",
                birthDate = "2022-05-05",
                category = ParticipantCategory.BALITA,
                address = fam.address,
                familyId = fam.familyId,
            )
            savedId = p.participantId
            assertTrue(repo1.softDeleteParticipant(savedId, reason = "Uji arsip"))
            assertEquals(null, repo1.getActiveParticipant(savedId))
            assertTrue(repo1.restoreParticipant(savedId))
            assertNotNull(repo1.getActiveParticipant(savedId))
        } finally {
            dbFirstSession.close()
        }

        // Simulasikan aplikasi ditutup dan dibuka kembali dengan file database yang sama
        val dbSecondSession = PosMawarHostDatabase.build(context, dbFile.name)
        val repo2 = ParticipantRepository(dbSecondSession)
        try {
            val persisted = repo2.getActiveParticipant(savedId)
            assertNotNull("Data peserta harus tetap tersimpan setelah aplikasi dibuka ulang", persisted)
            assertEquals("Zaki Prasetyo", persisted!!.fullName)
            assertFalse(persisted.isDeleted)
            val full = repo2.getParticipantFullDetails(savedId)
            assertNotNull(full?.family)
            assertEquals("Eko Prasetyo", full?.family?.headOfFamilyName)
            assertEquals(1, full?.qrCodes?.count { it.isActive })
        } finally {
            dbSecondSession.close()
        }
    }
}
