package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.ParticipantCategory
import com.example.core.model.UserRole
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.client.entity.ClientCachedParticipantEntity
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.DuplicateParticipantException
import com.example.data.local.common.DuplicateVisitException
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.repository.ClientCacheRepository
import com.example.data.repository.ManagementSyncRepository
import com.example.data.repository.ParticipantRepository
import com.example.data.repository.VisitActivityRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarDatabaseRepositoryTest {

    private lateinit var context: Context
    private lateinit var hostDb: PosMawarHostDatabase
    private lateinit var clientDb: PosMawarClientDatabase
    private lateinit var participantRepo: ParticipantRepository
    private lateinit var visitRepo: VisitActivityRepository
    private lateinit var managementRepo: ManagementSyncRepository
    private lateinit var clientRepo: ClientCacheRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        hostDb = Room.inMemoryDatabaseBuilder(context, PosMawarHostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clientDb = Room.inMemoryDatabaseBuilder(context, PosMawarClientDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        participantRepo = ParticipantRepository(hostDb)
        visitRepo = VisitActivityRepository(hostDb)
        managementRepo = ManagementSyncRepository(hostDb)
        clientRepo = ClientCacheRepository(clientDb)
    }

    @After
    fun tearDown() {
        hostDb.close()
        clientDb.close()
    }

    @Test
    fun `simpan dan ambil peserta dengan relasi keluarga kontak dan QR`() = runTest {
        val kader = managementRepo.registerUser("kader_ani", "Ani Rahmawati", UserRole.KADER)
        val family = participantRepo.createFamily(
            headOfFamilyName = "Budi Santoso",
            address = "Jl. Mawar No. 12 RT 02 RW 04",
            familyCardNumber = "3374010101010001",
            actorUserId = kader.userId,
        )

        val mother = participantRepo.registerParticipant(
            fullName = "Siti Aminah",
            gender = "P",
            birthDate = "1995-04-10",
            category = ParticipantCategory.IBU_HAMIL,
            address = family.address,
            participantCode = "PM-001",
            familyId = family.familyId,
            nik = "3374015004950002",
            primaryPhone = "+62 812-3456-7890",
            registrationNote = "Hamil anak pertama",
            actorUserId = kader.userId,
        )

        val fetched = participantRepo.getActiveParticipant(mother.participantId)
        assertNotNull(fetched)
        assertEquals(mother.participantId, fetched!!.participantId)
        assertEquals("Siti Aminah", fetched.fullName)
        assertEquals(kader.userId, fetched.createdByUserId)
        assertEquals(1L, fetched.version)

        val details = participantRepo.getParticipantFullDetails(mother.participantId)
        assertNotNull(details)
        assertEquals(family.familyId, details!!.family?.familyId)
        assertEquals(1, details.contacts.size)
        assertEquals("081234567890", details.contacts.first().contactValue)
        assertEquals(1, details.qrCodes.size)

        val familyRelation = participantRepo.getFamilyWithParticipants(family.familyId)
        assertNotNull(familyRelation)
        assertEquals(1, familyRelation!!.participants.size)
        assertEquals(mother.participantId, familyRelation.participants.first().participantId)
    }

    @Test
    fun `ubah nama alamat dan kontak peserta mempertahankan ID permanen dan riwayat kunjungan`() = runTest {
        val kader = managementRepo.registerUser("kader_sari", "Sari Dewi", UserRole.KADER)
        val session = visitRepo.openSession("2026-12-RW04", "2026-12-09", "Posyandu Desember", kader.userId)
        val participant = participantRepo.registerParticipant(
            fullName = "Rina Wati",
            gender = "P",
            birthDate = "2023-06-15",
            category = ParticipantCategory.BALITA,
            address = "Jl. Melati No. 3",
            participantCode = "PM-002",
            primaryPhone = "081300001111",
            actorUserId = kader.userId,
        )

        val visit = visitRepo.registerVisit(
            sessionId = session.sessionId,
            participantId = participant.participantId,
            recordedByUserId = kader.userId,
        )
        visitRepo.recordBasicMeasurement(visit.visitId, "WEIGHT_KG", 12.4, unit = "kg", recordedByUserId = kader.userId)
        visitRepo.recordBasicExamination(visit.visitId, "TUMBUH_KEMBANG", "Pertumbuhan baik", "Nafsu makan normal", kader.userId)
        visitRepo.recordBasicService(visit.visitId, "VITAMIN", mapOf("jenis" to ("Vitamin A Biru" to null)), kader.userId)

        val updated = participantRepo.updateParticipantProfile(
            participantId = participant.participantId,
            newFullName = "Rina Wati Kusuma",
            newAddress = "Jl. Anggrek No. 9 RW 04",
            actorUserId = kader.userId,
        )
        participantRepo.upsertPrimaryContact(
            participantId = participant.participantId,
            newContactValue = "081988887777",
            actorUserId = kader.userId,
        )

        assertEquals(participant.participantId, updated.participantId)
        assertEquals(participant.participantCode, updated.participantCode)
        assertEquals("Rina Wati Kusuma", updated.fullName)
        assertEquals("Jl. Anggrek No. 9 RW 04", updated.address)
        assertEquals(2L, updated.version)

        // Riwayat kunjungan tetap terhubung ke participantId permanen meski nama peserta sudah berubah
        val visitsAfterRename = visitRepo.getVisitsForParticipant(participant.participantId)
        assertEquals(1, visitsAfterRename.size)
        assertEquals(visit.visitId, visitsAfterRename.first().visitId)

        val visitBundle = visitRepo.getVisitWithClinicalRecords(visit.visitId)
        assertNotNull(visitBundle)
        assertEquals("Rina Wati Kusuma", visitBundle!!.participant.fullName)
        assertEquals(1, visitBundle.measurements.size)
        assertEquals(1, visitBundle.examinations.size)
        assertEquals(1, visitBundle.services.size)

        val auditLogs = managementRepo.getAuditLogsForRecord("participants", participant.participantId)
        assertEquals(2, auditLogs.size)
    }

    @Test
    fun `soft delete menyembunyikan dari daftar aktif tanpa menghapus riwayat dan dapat dipulihkan`() = runTest {
        val admin = managementRepo.registerUser("admin_rw04", "Dewi Lestari", UserRole.ADMIN)
        val session = visitRepo.openSession("2026-12-RW04-S2", "2026-12-10", "Posyandu Lansia", admin.userId)
        val elderly = participantRepo.registerParticipant(
            fullName = "Mbah Slamet",
            gender = "L",
            birthDate = "1954-02-11",
            category = ParticipantCategory.LANSIA,
            address = "Jl. Kenanga No. 8",
            participantCode = "PM-003",
            actorUserId = admin.userId,
        )
        val visit = visitRepo.registerVisit(session.sessionId, elderly.participantId, admin.userId)

        val deleted = participantRepo.softDeleteParticipant(
            participantId = elderly.participantId,
            actorUserId = admin.userId,
            reason = "Pindah alamat sementara",
        )
        assertTrue(deleted)
        assertNull(participantRepo.getActiveParticipant(elderly.participantId))
        assertTrue(participantRepo.observeActiveParticipants().first().isEmpty())

        // Data dan relasi historis tetap tersimpan secara permanen
        val archived = participantRepo.getParticipantIncludingDeleted(elderly.participantId)
        assertNotNull(archived)
        assertTrue(archived!!.isDeleted)
        assertEquals(admin.userId, archived.deletedByUserId)
        assertEquals(1, visitRepo.getVisitsForParticipant(elderly.participantId).size)
        assertEquals(visit.visitId, visitRepo.getVisitsForParticipant(elderly.participantId).first().visitId)

        // Pemulihan dari arsip
        val restored = participantRepo.restoreParticipant(elderly.participantId, admin.userId)
        assertTrue(restored)
        assertNotNull(participantRepo.getActiveParticipant(elderly.participantId))
    }

    @Test
    fun `pencegahan duplikasi peserta berdasarkan NIK dan identitas serta duplikasi kunjungan dalam satu sesi`() = runTest {
        val family = participantRepo.createFamily("Hendro", "Jl. Mawar 5")
        val session = visitRepo.openSession("2026-12-RW04-DUP", "2026-12-12", "Posyandu Uji Duplikasi")

        val first = participantRepo.registerParticipant(
            fullName = "Andi Pratama",
            gender = "L",
            birthDate = "2024-01-20",
            category = ParticipantCategory.BAYI,
            address = "Jl. Mawar 5",
            participantCode = "PM-004",
            familyId = family.familyId,
            nik = "3374012001240001",
        )

        // 1. Tolak duplikasi NIK
        try {
            participantRepo.registerParticipant(
                fullName = "Andi P.",
                gender = "L",
                birthDate = "2024-01-20",
                category = ParticipantCategory.BAYI,
                address = "Jl. Mawar 5",
                participantCode = "PM-005",
                familyId = family.familyId,
                nik = "3374-0120-0124-0001",
            )
            fail("Seharusnya menolak duplikasi NIK")
        } catch (ex: DuplicateParticipantException) {
            assertEquals(first.participantId, ex.existingParticipantId)
        }

        // 2. Tolak duplikasi nama + tanggal lahir + keluarga yang sama meski tanpa NIK
        try {
            participantRepo.registerParticipant(
                fullName = "  andi   pratama ",
                gender = "L",
                birthDate = "2024-01-20",
                category = ParticipantCategory.BAYI,
                address = "Jl. Mawar 5",
                participantCode = "PM-006",
                familyId = family.familyId,
                nik = null,
            )
            fail("Seharusnya menolak duplikasi identitas peserta dalam keluarga")
        } catch (ex: DuplicateParticipantException) {
            assertEquals(first.participantId, ex.existingParticipantId)
        }

        // 3. Tolak duplikasi kunjungan aktif peserta yang sama dalam sesi yang sama
        val firstVisit = visitRepo.registerVisit(session.sessionId, first.participantId)
        try {
            visitRepo.registerVisit(session.sessionId, first.participantId)
            fail("Seharusnya menolak duplikasi kunjungan pada sesi yang sama")
        } catch (ex: DuplicateVisitException) {
            assertEquals(firstVisit.visitId, ex.existingVisitId)
        }
    }

    @Test
    fun `pemisahan database Host dan database lokal Client bekerja independen`() = runTest {
        // Host menyimpan master peserta
        val hostParticipant = participantRepo.registerParticipant(
            fullName = "Nurul Hidayah",
            gender = "P",
            birthDate = "1992-08-17",
            category = ParticipantCategory.IBU_NIFAS_MENYUSUI,
            address = "Jl. Mawar No. 20",
            participantCode = "PM-HOST-01",
        )

        // Client database awalnya kosong dan terpisah dari Host
        assertTrue(clientRepo.observeCachedParticipants().first().isEmpty())

        // Client menyimpan cache snapshot & antrean offline mutasi sendiri
        clientRepo.cacheHostSnapshots(
            families = emptyList(),
            participants = listOf(
                ClientCachedParticipantEntity(
                    participantId = hostParticipant.participantId,
                    familyId = null,
                    participantCode = hostParticipant.participantCode,
                    fullName = hostParticipant.fullName,
                    normalizedName = hostParticipant.normalizedName,
                    birthDate = hostParticipant.birthDate,
                    primaryCategory = hostParticipant.primaryCategory,
                    address = hostParticipant.address,
                    version = hostParticipant.version,
                    syncedAt = System.currentTimeMillis(),
                ),
            ),
            sessions = emptyList(),
        )
        clientRepo.enqueueOfflineMutation(
            entityType = "visits",
            entityId = "vis_offline_1",
            operationType = "INSERT",
            baseVersion = 1L,
            payloadJson = """{"participantId":"${hostParticipant.participantId}"}""",
        )

        assertEquals(1, clientRepo.observeCachedParticipants().first().size)
        assertEquals(1, clientRepo.observePendingMutationCount().first())
        assertEquals(DatabaseConstants.HOST_DATABASE_NAME, "posmawar_host.db")
        assertEquals(DatabaseConstants.CLIENT_DATABASE_NAME, "posmawar_client.db")
    }
}
