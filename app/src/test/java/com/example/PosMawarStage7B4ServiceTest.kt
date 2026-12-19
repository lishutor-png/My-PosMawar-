package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.AuthorizationException
import com.example.core.auth.ClientUserAuthRepository
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRbacEngine
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.RemoteCallOutcome
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.examination.ExaminationInputPayload
import com.example.core.examination.ExaminationManager
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.hostserver.LocalNetworkStateProvider
import com.example.core.hostserver.NetworkConnectivityState
import com.example.core.measurement.MeasurementInputPayload
import com.example.core.measurement.MeasurementManager
import com.example.core.model.DeviceMode
import com.example.core.pairing.ClientPairingRepository
import com.example.core.pairing.ClientPairingStepOutcome
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.HostPairingVaultStore
import com.example.core.service.CatalogUpsertPayload
import com.example.core.service.ClientServiceRepository
import com.example.core.service.ServiceCategoryGroup
import com.example.core.service.ServiceInputPayload
import com.example.core.service.ServiceJsonCodec
import com.example.core.service.ServiceManager
import com.example.core.service.ServiceRemoteOutcome
import com.example.core.service.ServiceValidationException
import com.example.core.session.CreateSessionRequest
import com.example.core.session.PosyanduSessionManager
import com.example.core.visit.ClientVisitQueueRepository
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitQueueManager
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.HostDatabaseMigrations
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.data.repository.BackupRestoreRepository
import com.example.ui.screens.ServiceCatalogScreen
import com.example.ui.screens.ServiceDetailScreen
import com.example.ui.screens.ServiceFormScreen
import com.example.ui.screens.ServiceHistoryScreen
import com.example.ui.screens.ServiceSummaryScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.ServiceViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage7B4ServiceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var identityStore: HostIdentityStore
    private lateinit var tlsFile: File
    private lateinit var hostVaultFile: File
    private lateinit var sharedHostTlsMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var sharedHostVaultMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var currentTimeMs: AtomicLong
    private lateinit var networkProvider: Stage7B4TestNetworkProvider

    private val serversToClean = mutableListOf<LocalHostServerManager>()
    private val clientDbsToClean = mutableListOf<Pair<PosMawarClientDatabase, String>>()
    private val tempFilesToClean = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("posmawar_host_server_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        hostDbName = "test_stage7b4_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage7b4_tls_${UUID.randomUUID()}.json")
        hostVaultFile = File(context.noBackupFilesDir, "stage7b4_hv_${UUID.randomUUID()}.json")
        tempFilesToClean += tlsFile
        tempFilesToClean += hostVaultFile

        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage7b4_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage7b4_hv_${UUID.randomUUID()}")
        currentTimeMs = AtomicLong(1_783_000_000_000L)

        networkProvider = Stage7B4TestNetworkProvider(
            NetworkConnectivityState(
                wifiConnected = true,
                hotspotActive = false,
                localIpAddress = "127.0.0.1",
                availableLocalIpv4s = listOf("127.0.0.1"),
                activeInterfaceName = "wlan0",
            ),
        )
    }

    @After
    fun tearDown() {
        runBlocking {
            serversToClean.forEach { manager ->
                runCatching { manager.stop(explicitUserAction = false) }
                runCatching { manager.shutdownObserver() }
            }
        }
        serversToClean.clear()
        clientDbsToClean.forEach { (cdb, dbName) ->
            runCatching { cdb.close() }
            runCatching { context.deleteDatabase(dbName) }
        }
        clientDbsToClean.clear()
        runCatching { dbManager.closeHostDatabase() }
        runCatching { dbManager.clientDatabase.close() }
        runCatching { context.deleteDatabase(hostDbName) }
        tempFilesToClean.forEach { it.delete() }
        tempFilesToClean.clear()
    }

    @Test
    fun `01 pre-seeds 22 service catalog items across 4 groups and enforces services manage_catalog RBAC`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenLayanan) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_layanan_cat",
            "Kader Layanan",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_lay_1",
        )

        val initialCatalog = stack.serviceMgr.getCatalog(stack.ketuaToken, includeInactive = true)
        assertEquals("Database v10 baru harus terisi 22 item katalog awal", 22, initialCatalog.size)
        assertTrue(initialCatalog.any { it.categoryGroup == "BAYI_BALITA" && it.serviceCode == "BB_PMT_PENYULUHAN" })
        assertTrue(initialCatalog.any { it.categoryGroup == "IBU_HAMIL" && it.serviceCode == "IH_EDUKASI_KEHAMILAN" })
        assertTrue(initialCatalog.any { it.categoryGroup == "IBU_NIFAS_MENYUSUI" && it.serviceCode == "IN_KONSELING_ASI_MENYUSUI" })
        assertTrue(initialCatalog.any { it.categoryGroup == "LANSIA" && it.serviceCode == "LN_EDUKASI_GAYA_HIDUP_SEHAT" })

        // Kader Layanan dilarang menambah/mengubah/menonaktifkan katalog
        try {
            stack.serviceMgr.createCatalogItem(
                tokenLayanan,
                CatalogUpsertPayload(
                    serviceCode = "CUSTOM_FAIL",
                    serviceName = "Layanan Tanpa Izin",
                    categoryGroup = "LANSIA",
                    serviceKind = DatabaseConstants.ServiceCatalogKind.LAYANAN,
                    description = "Seharusnya ditolak RBAC",
                ),
                actorDeviceId = "dev_lay_1",
            )
            fail("Kader Layanan tanpa izin services.manage_catalog harus ditolak")
        } catch (_: AuthorizationException) {
        }

        // Ketua Posyandu dapat menambah, memperbarui, dan menonaktifkan item katalog
        val created = stack.serviceMgr.createCatalogItem(
            stack.ketuaToken,
            CatalogUpsertPayload(
                serviceCode = "LN_SENAM_RINGAN",
                serviceName = "Edukasi Senam Ringan Lansia",
                categoryGroup = "LANSIA",
                serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
                description = "Panduan aktivitas fisik aman untuk lansia",
            ),
        )
        assertEquals("LN_SENAM_RINGAN", created.serviceCode)
        assertTrue(created.isActive)

        val updated = stack.serviceMgr.updateCatalogItem(
            stack.ketuaToken,
            created.catalogItemId,
            CatalogUpsertPayload(
                serviceCode = "LN_SENAM_RINGAN",
                serviceName = "Edukasi Senam Bugar Lansia",
                categoryGroup = "LANSIA",
                serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
                description = "Panduan latihan ringan harian untuk lansia RW 04",
            ),
        )
        assertEquals("Edukasi Senam Bugar Lansia", updated.serviceName)

        val toggledOff = stack.serviceMgr.toggleCatalogItemActive(stack.ketuaToken, created.catalogItemId, isActive = false)
        assertFalse(toggledOff.isActive)

        val activeOnly = stack.serviceMgr.getCatalog(stack.ketuaToken, categoryGroup = "LANSIA", includeInactive = false)
        assertFalse(activeOnly.any { it.catalogItemId == created.catalogItemId })
    }

    @Test
    fun `02 records services across all 4 participant categories with read-only 7B2 and 7B3 context intact`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenLayanan) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_layanan_4cat",
            "Sari Layanan",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_lay_4cat",
        )
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Pelayanan Lengkap RW 04")

        val balita = seedParticipantWithQr("psr_s_bb", "PMW-S01", "Dika Balita", "BALITA", "2024-03-01", "L")
        val hamil = seedParticipantWithQr("psr_s_ih", "PMW-S02", "Rina Ibu Hamil", "IBU_HAMIL", "1996-04-12", "P")
        val nifas = seedParticipantWithQr("psr_s_in", "PMW-S03", "Dewi Ibu Nifas", "IBU_NIFAS_MENYUSUI", "1995-09-20", "P")
        val lansia = seedParticipantWithQr("psr_s_ln", "PMW-S04", "Pak Darmo Lansia", "LANSIA", "1957-11-08", "L")

        val visits = listOf(
            balita to ServiceCategoryGroup.BAYI_BALITA,
            hamil to ServiceCategoryGroup.IBU_HAMIL,
            nifas to ServiceCategoryGroup.IBU_NIFAS_MENYUSUI,
            lansia to ServiceCategoryGroup.LANSIA,
        )

        visits.forEach { (participant, expectedGroup) ->
            val v = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, participant.participantId)
            advanceVisitToServiceStage(stack, v.visit.visitId)

            stack.visitMgr.claimVisitStage(tokenLayanan, v.visit.visitId, DatabaseConstants.VisitStage.SERVICE, actorDeviceId = "dev_lay_4cat")
            val ctx = stack.serviceMgr.getFormContext(tokenLayanan, v.visit.visitId, actorDeviceId = "dev_lay_4cat")
            assertEquals(expectedGroup, ctx.categoryGroup)
            assertTrue(ctx.examinationCompleted)
            assertNotNull("Konteks pengukuran 7B-2 read-only wajib tampil", ctx.measurementReference)
            assertNotNull("Konteks pemeriksaan 7B-3 read-only wajib tampil", ctx.examinationReference)
            assertTrue(ctx.catalogItems.isNotEmpty())
            assertTrue(ctx.catalogItems.all { it.categoryGroup == expectedGroup.name || it.categoryGroup == "SEMUA" })

            val firstCatalog = ctx.catalogItems.first { !it.requiresAuthorizedClinicalRole }
            val saved = stack.serviceMgr.saveVisitService(
                actorSessionToken = tokenLayanan,
                visitId = v.visit.visitId,
                payload = ServiceInputPayload(
                    catalogItemId = firstCatalog.catalogItemId,
                    serviceName = firstCatalog.serviceName,
                    recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                    educationTopic = "Edukasi rutin ${expectedGroup.displayLabel}",
                    notes = "Peserta memahami materi edukasi.",
                ),
                actorDeviceId = "dev_lay_4cat",
            )
            assertEquals(expectedGroup, saved.categoryGroup)
            assertEquals("Sari Layanan", saved.providedByName)
            assertEquals("dev_lay_4cat", saved.deviceId)

            val outcome = stack.serviceMgr.completeServiceStage(
                actorSessionToken = tokenLayanan,
                serviceIdOrVisitId = saved.serviceId,
                completionNotes = "Meja layanan selesai untuk ${participant.fullName}",
                actorDeviceId = "dev_lay_4cat",
            )
            assertEquals(DatabaseConstants.VisitStatus.COMPLETED, outcome.visitDetail.visit.visitStatus)
            assertEquals(DatabaseConstants.VisitStage.COMPLETED, outcome.visitDetail.visit.currentStage)
            assertNotNull(outcome.record.completedAt)
        }
    }

    @Test
    fun `03 enforces product aid and vitamin clinical authority RBAC rules`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenLayanan) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_lay_prod",
            "Kader Layanan Produk",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_prod_1",
        )
        // Kader tanpa services.record_product (KADER_PENDAFTARAN dengan override create/complete)
        val (uNoProd, tokenNoProd) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_no_prod",
            "Kader Non Produk",
            PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
            "dev_prod_2",
        )
        stack.authMgr.setUserPermissionOverride(stack.ketuaToken, uNoProd.userId, PosMawarPermission.SERVICES_CREATE.code, PosMawarRbacEngine.EFFECT_ALLOW, "Uji RBAC produk")
        stack.authMgr.setUserPermissionOverride(stack.ketuaToken, uNoProd.userId, PosMawarPermission.SERVICES_VIEW.code, PosMawarRbacEngine.EFFECT_ALLOW, "Uji RBAC produk")
        stack.authMgr.setUserPermissionOverride(stack.ketuaToken, uNoProd.userId, PosMawarPermission.VISITS_CLAIM.code, PosMawarRbacEngine.EFFECT_ALLOW, "Uji RBAC produk")
        stack.authMgr.setUserPermissionOverride(stack.ketuaToken, uNoProd.userId, PosMawarPermission.VISITS_RELEASE_CLAIM.code, PosMawarRbacEngine.EFFECT_ALLOW, "Uji RBAC produk")

        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Produk & Vitamin")
        val balita = seedParticipantWithQr("psr_prod_bb", "PMW-PR1", "Rafi Balita", "BALITA", "2024-01-10", "L")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, balita.participantId)
        advanceVisitToServiceStage(stack, v1.visit.visitId)

        // 1. Kader tanpa services.record_product ditolak mencatat PMT
        stack.visitMgr.claimVisitStage(tokenNoProd, v1.visit.visitId, DatabaseConstants.VisitStage.SERVICE, actorDeviceId = "dev_prod_2")
        try {
            stack.serviceMgr.saveVisitService(
                tokenNoProd,
                v1.visit.visitId,
                ServiceInputPayload(
                    serviceName = "Pemberian Makanan Tambahan (PMT)",
                    recordingKind = DatabaseConstants.ServiceRecordingKind.PRODUCT_AID,
                    productName = "Biskuit PMT Balita",
                    productQuantity = 2.0,
                    productUnit = "bungkus",
                ),
                actorDeviceId = "dev_prod_2",
            )
            fail("Pengguna tanpa services.record_product tidak boleh mencatat bantuan produk")
        } catch (_: AuthorizationException) {
        }
        stack.visitMgr.releaseLease(tokenNoProd, v1.visit.visitId, actorDeviceId = "dev_prod_2")

        // 2. Kader Layanan memiliki services.record_product -> boleh mencatat PMT biasa
        stack.visitMgr.claimVisitStage(tokenLayanan, v1.visit.visitId, DatabaseConstants.VisitStage.SERVICE, actorDeviceId = "dev_prod_1")
        val pmtCatalog = stack.serviceMgr.getCatalog(tokenLayanan, "BAYI_BALITA").first { it.serviceCode == "BB_PMT_PENYULUHAN" }
        val pmtSaved = stack.serviceMgr.saveVisitService(
            tokenLayanan,
            v1.visit.visitId,
            ServiceInputPayload(
                catalogItemId = pmtCatalog.catalogItemId,
                serviceName = pmtCatalog.serviceName,
                recordingKind = DatabaseConstants.ServiceRecordingKind.PRODUCT_AID,
                productName = "PMT Biskuit Balita",
                productQuantity = 2.0,
                productUnit = "porsi",
            ),
            actorDeviceId = "dev_prod_1",
        )
        assertEquals(DatabaseConstants.ServiceStatus.COMPLETED, pmtSaved.serviceStatus)
        assertEquals("PMT Biskuit Balita", pmtSaved.productName)
        assertEquals(2.0, pmtSaved.productQuantity!!, 0.01)

        // 3. Kader Layanan TANPA wewenang klinis dilarang mencatat Vitamin A
        val vitACatalog = stack.serviceMgr.getCatalog(tokenLayanan, "BAYI_BALITA").first { it.serviceCode == "BB_VITAMIN_SUPLEMEN" }
        try {
            stack.serviceMgr.saveVisitService(
                tokenLayanan,
                v1.visit.visitId,
                ServiceInputPayload(
                    catalogItemId = vitACatalog.catalogItemId,
                    serviceName = vitACatalog.serviceName,
                    recordingKind = DatabaseConstants.ServiceRecordingKind.PRODUCT_AID,
                    productName = "Kapsul Vitamin A Biru",
                    productQuantity = 1.0,
                    productUnit = "kapsul",
                ),
                actorDeviceId = "dev_prod_1",
            )
            fail("Pemberian vitamin/suplemen wajib ditolak bagi kader layanan non-klinis")
        } catch (_: AuthorizationException) {
        }
        stack.visitMgr.releaseLease(tokenLayanan, v1.visit.visitId, actorDeviceId = "dev_prod_1")

        // 4. Ketua Posyandu (memiliki ROLES_MANAGE + clinical authority) dapat mencatat Vitamin A
        stack.visitMgr.claimVisitStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.SERVICE)
        val vitASaved = stack.serviceMgr.saveVisitService(
            stack.ketuaToken,
            v1.visit.visitId,
            ServiceInputPayload(
                catalogItemId = vitACatalog.catalogItemId,
                serviceName = vitACatalog.serviceName,
                recordingKind = DatabaseConstants.ServiceRecordingKind.PRODUCT_AID,
                productName = "Kapsul Vitamin A Biru",
                productQuantity = 1.0,
                productUnit = "kapsul",
            ),
        )
        assertEquals("BB_VITAMIN_SUPLEMEN", vitASaved.serviceCode)
        assertEquals("Kapsul Vitamin A Biru", vitASaved.productName)
    }

    @Test
    fun `04 validates NOT_PROVIDED reasons, DEFERRED, and FOLLOW_UP_DIRECTED records`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenLayanan) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_lay_status",
            "Kader Status",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_st_1",
        )
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Status Layanan")
        val hamil = seedParticipantWithQr("psr_st_ih", "PMW-ST1", "Lina Ibu Hamil", "IBU_HAMIL", "1994-05-11", "P")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, hamil.participantId)
        advanceVisitToServiceStage(stack, v1.visit.visitId)

        stack.visitMgr.claimVisitStage(tokenLayanan, v1.visit.visitId, DatabaseConstants.VisitStage.SERVICE, actorDeviceId = "dev_st_1")

        // 1. NOT_PROVIDED tanpa alasan ditolak
        try {
            stack.serviceMgr.saveVisitService(
                tokenLayanan,
                v1.visit.visitId,
                ServiceInputPayload(
                    serviceName = "Pemberian PMT Pemulihan Bumil",
                    recordingKind = DatabaseConstants.ServiceRecordingKind.NOT_PROVIDED,
                    notProvidedReason = "ab",
                ),
                actorDeviceId = "dev_st_1",
            )
            fail("NOT_PROVIDED dengan alasan < 3 karakter harus ditolak")
        } catch (ex: ServiceValidationException) {
            assertTrue(ex.fieldErrors.containsKey("notProvidedReason"))
        }

        // 2. NOT_PROVIDED valid
        val notProvided = stack.serviceMgr.saveVisitService(
            tokenLayanan,
            v1.visit.visitId,
            ServiceInputPayload(
                serviceName = "Pemberian PMT Pemulihan Bumil",
                recordingKind = DatabaseConstants.ServiceRecordingKind.NOT_PROVIDED,
                notProvidedReason = "Stok PMT bumil sesi hari ini belum tersedia",
            ),
            actorDeviceId = "dev_st_1",
        )
        assertEquals(DatabaseConstants.ServiceStatus.NOT_PROVIDED, notProvided.serviceStatus)
        assertEquals("Stok PMT bumil sesi hari ini belum tersedia", notProvided.notProvidedReason)

        // 3. DEFERRED valid
        val deferred = stack.serviceMgr.saveVisitService(
            tokenLayanan,
            v1.visit.visitId,
            ServiceInputPayload(
                serviceName = "Konseling Persiapan Persalinan",
                recordingKind = DatabaseConstants.ServiceRecordingKind.DEFERRED,
                deferralReason = "Ibu meminta lanjut sesi konseling minggu depan bersama suami",
            ),
            actorDeviceId = "dev_st_1",
        )
        assertEquals(DatabaseConstants.ServiceStatus.DEFERRED, deferred.serviceStatus)

        // 4. FOLLOW_UP_DIRECTED dengan tanggal tidak valid ditolak, lalu valid disimpan
        try {
            stack.serviceMgr.saveVisitService(
                tokenLayanan,
                v1.visit.visitId,
                ServiceInputPayload(
                    serviceName = "Arahan Pemantauan Tekanan Darah",
                    recordingKind = DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED,
                    followUpType = "Evaluasi Puskesmas",
                    followUpReason = "Pantau tekanan darah minggu depan",
                    followUpPlannedDate = "20-12-2026",
                ),
                actorDeviceId = "dev_st_1",
            )
            fail("Format tanggal non-ISO harus ditolak")
        } catch (ex: ServiceValidationException) {
            assertTrue(ex.fieldErrors.containsKey("followUpPlannedDate"))
        }

        val followUp = stack.serviceMgr.saveVisitService(
            tokenLayanan,
            v1.visit.visitId,
            ServiceInputPayload(
                serviceName = "Arahan Pemantauan Tekanan Darah",
                recordingKind = DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED,
                followUpType = "Evaluasi Puskesmas",
                followUpReason = "Pantau ulang kondisi kehamilan bersama bidan",
                followUpPlannedDate = "2026-06-22",
                followUpStatus = DatabaseConstants.ServiceFollowUpStatus.RECOMMENDED,
                followUpNotes = "Bawa buku KIA saat kunjungan ulang.",
            ),
            actorDeviceId = "dev_st_1",
        )
        assertEquals(DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP, followUp.serviceStatus)
        assertEquals("2026-06-22", followUp.followUpPlannedDate)
        assertEquals("Kader Status", followUp.followUpSuggestedByName)
    }

    @Test
    fun `05 enforces upstream examination gate, SERVICE lease lock conflict, and VisitQueueManager completion guard`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenLayananA) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_lay_a",
            "Kader Layanan A",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_lock_a",
        )
        val (_, tokenLayananB) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_lay_b",
            "Kader Layanan B",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_lock_b",
        )
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Gate & Lease")
        val lansia = seedParticipantWithQr("psr_gate_ln", "PMW-GT1", "Mbah Yatno", "LANSIA", "1955-08-17", "L")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, lansia.participantId)

        // 1. Ditolak saat kunjungan masih di tahap MEASUREMENT / EXAMINATION
        try {
            stack.serviceMgr.saveVisitService(
                tokenLayananA,
                visit.visit.visitId,
                ServiceInputPayload(serviceName = "Edukasi Lansia"),
                actorDeviceId = "dev_lock_a",
            )
            fail("Tidak boleh mencatat layanan sebelum tahap Pemeriksaan Kesehatan selesai")
        } catch (ex: VisitConflictException) {
            assertEquals("EXAMINATION_NOT_COMPLETED", ex.code)
        }

        // Majukan ke tahap SERVICE
        advanceVisitToServiceStage(stack, visit.visit.visitId)

        // 2. Ditolak sebelum SERVICE lease diklaim
        try {
            stack.serviceMgr.saveVisitService(
                tokenLayananA,
                visit.visit.visitId,
                ServiceInputPayload(serviceName = "Edukasi Lansia"),
                actorDeviceId = "dev_lock_a",
            )
            fail("Wajib mengklaim lease Meja Layanan terlebih dahulu")
        } catch (ex: VisitConflictException) {
            assertEquals("LEASE_REQUIRED", ex.code)
        }

        // Kader A klaim SERVICE
        stack.visitMgr.claimVisitStage(tokenLayananA, visit.visit.visitId, DatabaseConstants.VisitStage.SERVICE, actorDeviceId = "dev_lock_a")

        // 3. VisitQueueManager dilarang menyelesaikan tahap SERVICE sebelum ada layanan tercatat
        try {
            stack.visitMgr.completeStationStage(
                actorSessionToken = tokenLayananA,
                visitId = visit.visit.visitId,
                stationType = DatabaseConstants.VisitStage.SERVICE,
                actorDeviceId = "dev_lock_a",
            )
            fail("VisitQueueManager.completeStationStage tidak boleh menuntaskan SERVICE tanpa catatan layanan")
        } catch (ex: VisitConflictException) {
            assertEquals("SERVICE_RECORD_REQUIRED", ex.code)
        }

        // 4. Kader B di perangkat lain dilarang mengklaim atau menyimpan di bawah lease Kader A
        try {
            stack.serviceMgr.saveVisitService(
                tokenLayananB,
                visit.visit.visitId,
                ServiceInputPayload(serviceName = "Edukasi Lansia"),
                actorDeviceId = "dev_lock_b",
            )
            fail("Kader B tidak boleh memodifikasi kunjungan yang diklaim Kader A")
        } catch (ex: VisitConflictException) {
            assertEquals("VISIT_LOCKED_BY_OTHER", ex.code)
        }

        // 5. Kader A menyimpan layanan -> VisitQueueManager berhasil menuntaskan tahap SERVICE
        val saved = stack.serviceMgr.saveVisitService(
            tokenLayananA,
            visit.visit.visitId,
            ServiceInputPayload(
                serviceName = "Edukasi Gaya Hidup Sehat Lansia",
                recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
            ),
            actorDeviceId = "dev_lock_a",
        )
        assertNotNull(saved.serviceId)

        val completed = stack.visitMgr.completeStationStage(
            actorSessionToken = tokenLayananA,
            visitId = visit.visit.visitId,
            stationType = DatabaseConstants.VisitStage.SERVICE,
            actorDeviceId = "dev_lock_a",
        )
        assertEquals(DatabaseConstants.VisitStatus.COMPLETED, completed.visit.visitStatus)
        assertEquals(DatabaseConstants.VisitStage.COMPLETED, completed.visit.currentStage)
    }

    @Test
    fun `06 prevents duplicate services, supports idempotency key, and enforces correction audit history`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Idempotensi & Koreksi")
        val nifas = seedParticipantWithQr("psr_dup_in", "PMW-DP1", "Ibu Ani Nifas", "IBU_NIFAS_MENYUSUI", "1997-02-14", "P")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, nifas.participantId)
        advanceVisitToServiceStage(stack, visit.visit.visitId)

        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.SERVICE)
        val catalogItem = stack.serviceMgr.getCatalog(stack.ketuaToken, "IBU_NIFAS_MENYUSUI")
            .first { it.serviceCode == "IN_KONSELING_ASI_MENYUSUI" }

        val idemKey = "idem_asi_001"
        val first = stack.serviceMgr.saveVisitService(
            stack.ketuaToken,
            visit.visit.visitId,
            ServiceInputPayload(
                catalogItemId = catalogItem.catalogItemId,
                serviceName = catalogItem.serviceName,
                recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                educationTopic = "Teknik pelekatan menyusui",
                idempotencyKey = idemKey,
            ),
        )

        // Ulangi dengan idempotencyKey sama -> mengembalikan record yang sama tanpa duplikasi
        val replay = stack.serviceMgr.saveVisitService(
            stack.ketuaToken,
            visit.visit.visitId,
            ServiceInputPayload(
                catalogItemId = catalogItem.catalogItemId,
                serviceName = catalogItem.serviceName,
                recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                educationTopic = "Teknik pelekatan menyusui",
                idempotencyKey = idemKey,
            ),
        )
        assertEquals(first.serviceId, replay.serviceId)
        assertEquals(1, stack.serviceMgr.getServicesForVisit(stack.ketuaToken, visit.visit.visitId).size)

        // Kirim ulang layanan identik tanpa idempotencyKey -> ditolak sebagai duplikat
        try {
            stack.serviceMgr.saveVisitService(
                stack.ketuaToken,
                visit.visit.visitId,
                ServiceInputPayload(
                    catalogItemId = catalogItem.catalogItemId,
                    serviceName = catalogItem.serviceName,
                    recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                    idempotencyKey = "idem_asi_002",
                ),
            )
            fail("Pencatatan ganda layanan identik pada kunjungan yang sama harus ditolak")
        } catch (ex: VisitConflictException) {
            assertEquals("DUPLICATE_SERVICE_RECORD", ex.code)
        }

        // Koreksi tanpa alasan ditolak
        try {
            stack.serviceMgr.updateService(
                stack.ketuaToken,
                first.serviceId,
                ServiceInputPayload(
                    catalogItemId = catalogItem.catalogItemId,
                    serviceName = catalogItem.serviceName,
                    recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                    notes = "Koreksi tanpa alasan",
                ),
                correctionReason = "ab",
            )
            fail("Koreksi tanpa alasan valid harus ditolak")
        } catch (ex: ServiceValidationException) {
            assertTrue(ex.fieldErrors.containsKey("correctionReason"))
        }

        currentTimeMs.addAndGet(30_000L)
        val corrected = stack.serviceMgr.updateService(
            stack.ketuaToken,
            first.serviceId,
            ServiceInputPayload(
                catalogItemId = catalogItem.catalogItemId,
                serviceName = catalogItem.serviceName,
                recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                educationTopic = "Teknik pelekatan & posisi menyusui",
                notes = "Ibu sudah mempraktikkan posisi menyusui dengan benar.",
            ),
            correctionReason = "Menambahkan topik pelekatan yang terlewat dicatat",
        )
        assertEquals(DatabaseConstants.ServiceRecordStatus.CORRECTED, corrected.recordStatus)
        assertEquals(2L, corrected.version)
        assertEquals(1, corrected.correctionHistory.size)
        assertEquals("Menambahkan topik pelekatan yang terlewat dicatat", corrected.correctionHistory.first().reason)
    }

    @Test
    fun `07 supports participant service history filter, session summary, and leaks no NIK or tokens`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val secretNik = "3374019988776655"
        val (_, tokenLayanan) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_lay_hist",
            "Kader Riwayat",
            PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            "dev_hist_1",
        )
        val (uNoHist, tokenNoHist) = createUserWithRoleAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_no_hist",
            "Kader Non Riwayat",
            PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
            "dev_hist_2",
        )
        assertNotNull(uNoHist)

        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Juni", date = "2026-06-05")
        val baby = seedParticipantWithQr("psr_hist_bb", "PMW-HS1", "Nadia Balita", "BALITA", "2023-11-10", "P", nik = secretNik)

        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, baby.participantId)
        advanceVisitToServiceStage(stack, v1.visit.visitId)
        stack.visitMgr.claimVisitStage(tokenLayanan, v1.visit.visitId, DatabaseConstants.VisitStage.SERVICE, actorDeviceId = "dev_hist_1")
        val svc1 = stack.serviceMgr.saveVisitService(
            tokenLayanan,
            v1.visit.visitId,
            ServiceInputPayload(
                serviceName = "Konseling Tumbuh Kembang",
                recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                educationTopic = "Stimulasi motorik halus",
            ),
            actorDeviceId = "dev_hist_1",
        )
        stack.serviceMgr.completeServiceStage(tokenLayanan, svc1.serviceId, actorDeviceId = "dev_hist_1")
        stack.sessionMgr.closeSession(stack.ketuaToken, s1.session.sessionId, "Sesi Juni selesai")

        val s2 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Juli", date = "2026-07-05")
        val v2 = stack.visitMgr.registerVisit(stack.ketuaToken, s2.session.sessionId, baby.participantId)
        advanceVisitToServiceStage(stack, v2.visit.visitId)
        stack.visitMgr.claimVisitStage(tokenLayanan, v2.visit.visitId, DatabaseConstants.VisitStage.SERVICE, actorDeviceId = "dev_hist_1")
        val svc2 = stack.serviceMgr.saveVisitService(
            tokenLayanan,
            v2.visit.visitId,
            ServiceInputPayload(
                serviceName = "Pemberian Makanan Tambahan (PMT)",
                recordingKind = DatabaseConstants.ServiceRecordingKind.PRODUCT_AID,
                productName = "PMT Biskuit",
                productQuantity = 1.0,
                productUnit = "paket",
            ),
            actorDeviceId = "dev_hist_1",
        )
        stack.serviceMgr.completeServiceStage(tokenLayanan, svc2.serviceId, actorDeviceId = "dev_hist_1")

        // Tanpa services.view_history wajib ditolak
        try {
            stack.serviceMgr.getParticipantServiceHistory(tokenNoHist, baby.participantId, actorDeviceId = "dev_hist_2")
            fail("Tanpa services.view_history dilarang membuka riwayat layanan")
        } catch (_: AuthorizationException) {
        }

        val allHistory = stack.serviceMgr.getParticipantServiceHistory(tokenLayanan, baby.participantId, actorDeviceId = "dev_hist_1")
        assertEquals(2, allHistory.records.size)

        val julyOnly = stack.serviceMgr.getParticipantServiceHistory(
            tokenLayanan,
            baby.participantId,
            fromDateIso = "2026-07-01",
            toDateIso = "2026-07-31",
            actorDeviceId = "dev_hist_1",
        )
        assertEquals(1, julyOnly.records.size)
        assertEquals(svc2.serviceId, julyOnly.records.first().serviceId)

        val s2Summary = stack.serviceMgr.getSessionServiceSummary(tokenLayanan, s2.session.sessionId, actorDeviceId = "dev_hist_1")
        assertEquals(1, s2Summary.totalServiceRecords)
        assertEquals(1, s2Summary.uniqueParticipantsServed)
        assertEquals(1, s2Summary.completedVisitsCount)
        assertEquals(1, s2Summary.productAidCount)

        // Pastikan JSON serializer tidak pernah membocorkan NIK ataupun token rahasia
        val historyJson = ServiceJsonCodec.toParticipantHistoryJson(allHistory).toString()
        val summaryJson = ServiceJsonCodec.toSessionSummaryJson(s2Summary).toString()
        assertFalse(historyJson.contains(secretNik))
        assertFalse(historyJson.contains(tokenLayanan))
        assertFalse(summaryJson.contains(secretNik))
        assertFalse(summaryJson.contains(tokenLayanan))
    }

    @Test
    fun `08 executes Host to Client pinned HTTPS flow for catalog, form-context, save, complete, history, and summary`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (serverMgr, pairingMgr) = buildHostStack(stack)
        val port = findFreePort()
        val start = serverMgr.start(requestedPort = port)
        assertTrue(start is HostServerStartResult.Started)

        stack.authMgr.createUser(
            actorSessionToken = stack.ketuaToken,
            username = "kader_client_lay",
            fullName = "Kader Client Layanan",
            nickname = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_LAYANAN,
            initialPin = "654321",
            phoneNumber = null,
        )
        val client = buildClientStack(pairingMgr, port, "Tablet Meja Layanan")
        val loginOutcome = client.authRepo.login("kader_client_lay", "654321")
        assertTrue(loginOutcome is RemoteCallOutcome.Success)

        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Client HTTPS Layanan")
        val lansia = seedParticipantWithQr("psr_cli_ln", "PMW-CL4", "Ibu Kartini", "LANSIA", "1958-04-21", "P")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, lansia.participantId)
        advanceVisitToServiceStage(stack, visit.visit.visitId)

        // Klaim via Client VisitQueueRepository
        val claimRes = client.visitRepo.claimVisitStage(visit.visit.visitId, DatabaseConstants.VisitStage.SERVICE)
        assertTrue(claimRes is RemoteCallOutcome.Success)

        // Muat form context via pinned HTTPS
        val ctxOutcome = client.serviceRepo.getFormContext(visit.visit.visitId) as ServiceRemoteOutcome.Success
        assertEquals(ServiceCategoryGroup.LANSIA, ctxOutcome.data.categoryGroup)
        assertTrue(ctxOutcome.data.isLeaseOwnedByActor)
        assertNotNull(ctxOutcome.data.examinationReference)

        val eduItem = ctxOutcome.data.catalogItems.first { it.serviceCode == "LN_EDUKASI_GAYA_HIDUP_SEHAT" }
        val saveOutcome = client.serviceRepo.saveVisitService(
            visitId = visit.visit.visitId,
            payload = ServiceInputPayload(
                catalogItemId = eduItem.catalogItemId,
                serviceName = eduItem.serviceName,
                recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                educationTopic = "Pola makan rendah garam & aktivitas harian",
                notes = "Disimpan dari tablet Client via HTTPS pinned.",
                idempotencyKey = "idem_cli_https_001",
            ),
            participantId = lansia.participantId,
            sessionId = session.session.sessionId,
        ) as ServiceRemoteOutcome.Success
        assertEquals(DatabaseConstants.ServiceStatus.COMPLETED, saveOutcome.data.serviceStatus)

        val completeOutcome = client.serviceRepo.completeServiceStage(
            serviceIdOrVisitId = saveOutcome.data.serviceId,
            notes = "Kunjungan selesai via Client",
        ) as ServiceRemoteOutcome.Success
        assertEquals(DatabaseConstants.VisitStatus.COMPLETED, completeOutcome.data.visitDetail.visit.visitStatus)

        val detailOutcome = client.serviceRepo.getServiceDetail(saveOutcome.data.serviceId) as ServiceRemoteOutcome.Success
        assertEquals("Pola makan rendah garam & aktivitas harian", detailOutcome.data.details.firstOrNull { it.key == "education_topic" }?.value)

        val historyOutcome = client.serviceRepo.getParticipantServiceHistory(lansia.participantId) as ServiceRemoteOutcome.Success
        assertEquals(1, historyOutcome.data.records.size)

        val summaryOutcome = client.serviceRepo.getSessionServiceSummary(session.session.sessionId) as ServiceRemoteOutcome.Success
        assertEquals(1, summaryOutcome.data.totalServiceRecords)
        assertEquals(1, summaryOutcome.data.educationCounselingCount)

        // Katalog via Client
        val catalogOutcome = client.serviceRepo.getCatalog("LANSIA", includeInactive = false) as ServiceRemoteOutcome.Success
        assertTrue(catalogOutcome.data.isNotEmpty())
    }

    @Test
    fun `09 backup restore posmawar v10 preserves service catalog, recorded services, and correction history`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Backup 7B4")
        val baby = seedParticipantWithQr("psr_bkp_7b4", "PMW-B74", "Bayi Keenan", "BAYI", "2025-11-11", "L")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, baby.participantId)
        advanceVisitToServiceStage(stack, v1.visit.visitId)

        val customCat = stack.serviceMgr.createCatalogItem(
            stack.ketuaToken,
            CatalogUpsertPayload(
                serviceCode = "BB_CUSTOM_BKP",
                serviceName = "Konseling MP-ASI Lokal",
                categoryGroup = "BAYI_BALITA",
                serviceKind = DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING,
                description = "Panduan MP-ASI berbahan pangan lokal RW 04",
            ),
        )
        stack.visitMgr.claimVisitStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.SERVICE)
        val saved = stack.serviceMgr.saveVisitService(
            stack.ketuaToken,
            v1.visit.visitId,
            ServiceInputPayload(
                catalogItemId = customCat.catalogItemId,
                serviceName = customCat.serviceName,
                recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                educationTopic = "Tekstur MP-ASI 6 bulan",
                notes = "Catatan awal",
            ),
        )
        stack.serviceMgr.updateService(
            stack.ketuaToken,
            saved.serviceId,
            ServiceInputPayload(
                catalogItemId = customCat.catalogItemId,
                serviceName = customCat.serviceName,
                recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                educationTopic = "Tekstur & frekuensi MP-ASI 6 bulan",
                notes = "Catatan terkoreksi untuk backup",
            ),
            correctionReason = "Melengkapi frekuensi makan MP-ASI",
        )

        val backupRepo = BackupRestoreRepository(dbManager, clock = { currentTimeMs.get() })
        val pwd = "SandiPosMawarV10!".toCharArray()
        val created = backupRepo.createBackupPackage(pwd, stack.ketuaUserId, identityStore.getOrCreateHostId())
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, created.metadata.schemaVersion)
        assertEquals(BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, created.metadata.tableCount)

        val targetDbName = "test_stage7b4_restore_${UUID.randomUUID()}.db"
        val targetDbManager = PosMawarDatabaseManager.createIsolatedForTest(context, targetDbName)
        try {
            val targetRepo = BackupRestoreRepository(targetDbManager, clock = { currentTimeMs.get() })
            val verify = targetRepo.verifyBackupPackage("stage7b4_v10.posmawar", created.bytes, pwd)
            assertTrue("Backup v10 32 tabel harus siap restore", verify.isReadyForRestore)
            targetRepo.executeRestore("stage7b4_v10.posmawar", created.bytes, pwd, verify, explicitConfirmed = true)

            val restoredCat = targetDbManager.hostDatabase.serviceDao().getCatalogItemByCode("BB_CUSTOM_BKP")
            assertNotNull(restoredCat)
            assertEquals("Konseling MP-ASI Lokal", restoredCat!!.serviceName)

            val restoredSvc = targetDbManager.hostDatabase.serviceDao().getServiceWithDetailsById(saved.serviceId)
            assertNotNull(restoredSvc)
            assertEquals(DatabaseConstants.ServiceRecordStatus.CORRECTED, restoredSvc!!.service.recordStatus)
            assertEquals("Melengkapi frekuensi makan MP-ASI", restoredSvc.service.correctionReason)
            assertEquals("Tekstur & frekuensi MP-ASI 6 bulan", restoredSvc.details.firstOrNull { !it.isDeleted && it.detailKey == "education_topic" }?.detailValue)
        } finally {
            runCatching { targetDbManager.closeHostDatabase() }
            runCatching { targetDbManager.clientDatabase.close() }
            context.deleteDatabase(targetDbName)
        }
        assertTrue(HostDatabaseMigrations.isMigrationPathSupported(9, 10))
    }

    @Test
    fun `10 compose UI renders ServiceFormScreen, ServiceDetailScreen, ServiceHistoryScreen, ServiceCatalogScreen, and ServiceSummaryScreen cleanly without NIK leaks`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val secretNik = "3374018877665544"
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi UI Layanan")
        val ibu = seedParticipantWithQr("psr_ui_ih", "PMW-UI4", "Ibu Melati", "IBU_HAMIL", "1995-07-07", "P", nik = secretNik)
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, ibu.participantId)
        advanceVisitToServiceStage(stack, visit.visit.visitId)

        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.SERVICE)
        val saved = stack.serviceMgr.saveVisitService(
            stack.ketuaToken,
            visit.visit.visitId,
            ServiceInputPayload(
                serviceName = "Edukasi Gizi Ibu Hamil",
                recordingKind = DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING,
                educationTopic = "Pemenuhan zat besi dan protein harian",
                notes = "Ibu menerima leaflet edukasi.",
            ),
        )

        val credFile = File(context.noBackupFilesDir, "ui_7b4_ck_${UUID.randomUUID()}.json")
        val sesFile = File(context.noBackupFilesDir, "ui_7b4_sk_${UUID.randomUUID()}.json")
        tempFilesToClean += credFile
        tempFilesToClean += sesFile
        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("ui7b4c_${UUID.randomUUID()}"))
        val sessionStore = ClientUserSessionStore(sesFile, AndroidKeyStoreMasterKeyProvider("ui7b4s_${UUID.randomUUID()}"))
        val sessionSnapshot = ActiveUserSessionSnapshot(
            sessionToken = stack.ketuaToken,
            sessionId = "ses_ui_7b4",
            userId = stack.ketuaUserId,
            username = "ketua_rw04",
            fullName = "Ibu Ketua RW 04",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KETUA_POSYANDU,
            roleDisplayName = "Ketua Posyandu",
            hierarchyLevel = 100,
            effectivePermissions = PosMawarPermission.entries.map { it.code }.toSet(),
            boundDeviceId = identityStore.getOrCreateHostId(),
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
            issuedAtEpochMs = currentTimeMs.get(),
            lastActivityAtEpochMs = currentTimeMs.get(),
            idleTimeoutMs = 1_800_000L,
            expiresAtEpochMs = currentTimeMs.get() + 86_400_000L,
        )
        sessionStore.save(sessionSnapshot)
        val vm = ServiceViewModel(
            hostServiceManager = stack.serviceMgr,
            clientServiceRepository = ClientServiceRepository(credStore, sessionStore),
            localSessionStore = sessionStore,
        )
        vm.syncEnvironment(DeviceMode.HOST, sessionSnapshot)

        var activeScreen by mutableStateOf("FORM")
        composeTestRule.setContent {
            PosMawarTheme {
                when (activeScreen) {
                    "FORM" -> ServiceFormScreen(
                        viewModel = vm,
                        visitId = visit.visit.visitId,
                        editServiceId = null,
                        onSaved = {},
                        onStageCompleted = { _, _ -> },
                        onOpenServiceDetail = {},
                        onOpenParticipantHistory = {},
                        onOpenCatalog = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "DETAIL" -> ServiceDetailScreen(
                        viewModel = vm,
                        serviceId = saved.serviceId,
                        onEditService = { _, _ -> },
                        onStageCompleted = { _, _ -> },
                        onOpenParticipantHistory = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "HISTORY" -> ServiceHistoryScreen(
                        viewModel = vm,
                        participantId = ibu.participantId,
                        onOpenDetail = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "CATALOG" -> ServiceCatalogScreen(
                        viewModel = vm,
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "SUMMARY" -> ServiceSummaryScreen(
                        viewModel = vm,
                        sessionId = session.session.sessionId,
                        onOpenServiceDetail = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                }
            }
        }

        // 1. ServiceFormScreen
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.formContext != null && !vm.uiState.value.isLoadingForm
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Ibu Melati").assertIsDisplayed()
        composeTestRule.onNodeWithTag("service_form_list")
            .performScrollToNode(hasTestTag("service_readonly_examination_card"))
        composeTestRule.onNodeWithTag("service_readonly_examination_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("service_form_list")
            .performScrollToNode(hasTestTag("service_save_button"))
        composeTestRule.onNodeWithTag("service_save_button").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 2. ServiceDetailScreen
        composeTestRule.runOnUiThread {
            vm.loadServiceDetail(saved.serviceId)
            activeScreen = "DETAIL"
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.detailRecord != null && !vm.uiState.value.isLoadingDetail
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Edukasi Gizi Ibu Hamil").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 3. ServiceHistoryScreen
        composeTestRule.runOnUiThread {
            vm.loadParticipantHistory(ibu.participantId)
            activeScreen = "HISTORY"
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.historyBundle != null && !vm.uiState.value.isLoadingHistory
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Ibu Melati").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        // 4. ServiceCatalogScreen
        composeTestRule.runOnUiThread {
            vm.loadCatalog()
            activeScreen = "CATALOG"
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.catalogItems.isNotEmpty() && !vm.uiState.value.isLoadingCatalog
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("service_catalog_add_fab").assertIsDisplayed()

        // 5. ServiceSummaryScreen
        composeTestRule.runOnUiThread {
            vm.loadSessionSummary(session.session.sessionId)
            activeScreen = "SUMMARY"
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.sessionSummary != null && !vm.uiState.value.isLoadingSummary
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Sesi UI Layanan").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())
    }

    // --- Helpers ---

    private data class HostTestStack(
        val authMgr: UserAuthAccountManager,
        val sessionMgr: PosyanduSessionManager,
        val visitMgr: VisitQueueManager,
        val measMgr: MeasurementManager,
        val examMgr: ExaminationManager,
        val serviceMgr: ServiceManager,
        val ketuaUserId: String,
        val ketuaToken: String,
    )

    private suspend fun setupHostManagers(): HostTestStack {
        val authMgr = UserAuthAccountManager(
            databaseController = dbManager,
            hostDeviceIdProvider = { identityStore.getOrCreateHostId() },
            clock = { currentTimeMs.get() },
        )
        val ketua = authMgr.bootstrapInitialKetua(
            username = "ketua_rw04",
            fullName = "Ibu Ketua RW 04",
            pin = "135790",
        )
        val login = authMgr.loginUser(
            username = "ketua_rw04",
            pin = "135790",
            deviceId = identityStore.getOrCreateHostId(),
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Success

        val sessionMgr = PosyanduSessionManager(
            databaseController = dbManager,
            userAuthManager = authMgr,
            clock = { currentTimeMs.get() },
        )
        val visitMgr = VisitQueueManager(
            databaseController = dbManager,
            userAuthManager = authMgr,
            clock = { currentTimeMs.get() },
        )
        val measMgr = MeasurementManager(
            databaseController = dbManager,
            userAuthManager = authMgr,
            visitQueueManager = visitMgr,
            clock = { currentTimeMs.get() },
        )
        val examMgr = ExaminationManager(
            databaseController = dbManager,
            userAuthManager = authMgr,
            visitQueueManager = visitMgr,
            measurementManager = measMgr,
            clock = { currentTimeMs.get() },
        )
        val serviceMgr = ServiceManager(
            databaseController = dbManager,
            userAuthManager = authMgr,
            visitQueueManager = visitMgr,
            measurementManager = measMgr,
            clock = { currentTimeMs.get() },
        )
        return HostTestStack(authMgr, sessionMgr, visitMgr, measMgr, examMgr, serviceMgr, ketua.user.userId, login.sessionToken)
    }

    private suspend fun advanceVisitToServiceStage(
        stack: HostTestStack,
        visitId: String,
    ) {
        val visitEntity = dbManager.hostDatabase.activityDao().getActiveVisitById(visitId)
        val isChild = visitEntity?.categoryAtVisit == "BAYI" || visitEntity?.categoryAtVisit == "BALITA"
        val isPregnant = visitEntity?.categoryAtVisit == "IBU_HAMIL"
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.measMgr.saveVisitMeasurement(
            stack.ketuaToken,
            visitId,
            when {
                isChild -> MeasurementInputPayload(
                    weightInput = "11,5",
                    heightOrLengthInput = "82,0",
                    heightMethod = DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN,
                    headCircumferenceInput = "46,0",
                )
                isPregnant -> MeasurementInputPayload(
                    weightInput = "59,0",
                    lilaInput = "24,5",
                )
                visitEntity?.categoryAtVisit == "LANSIA" -> MeasurementInputPayload(
                    weightInput = "61,0",
                    heightOrLengthInput = "162,0",
                    bpSystolicInput = "128",
                    bpDiastolicInput = "82",
                )
                else -> MeasurementInputPayload(
                    weightInput = "55,0",
                )
            },
        )
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visitId, DatabaseConstants.VisitStage.EXAMINATION)
        val exam = stack.examMgr.saveVisitExamination(
            stack.ketuaToken,
            visitId,
            ExaminationInputPayload(
                complaintStatus = DatabaseConstants.ComplaintStatus.NO_COMPLAINT_REPORTED,
                generalCondition = "Kondisi stabil dan baik",
                summaryNote = "Siap menerima pelayanan Posyandu",
                workflowStatus = DatabaseConstants.ExaminationWorkflowStatus.EXAMINED,
            ),
        )
        stack.examMgr.completeExaminationStage(stack.ketuaToken, exam.examinationId)
    }

    private suspend fun createUserWithRoleAndToken(
        authMgr: UserAuthAccountManager,
        ketuaToken: String,
        username: String,
        fullName: String,
        roleCode: String,
        deviceId: String,
    ): Pair<com.example.data.local.host.entity.UserEntity, String> {
        val summary = authMgr.createUser(
            actorSessionToken = ketuaToken,
            username = username,
            fullName = fullName,
            nickname = null,
            roleCode = roleCode,
            initialPin = "246810",
            phoneNumber = null,
        )
        val dao = dbManager.hostDatabase.managementDao()
        if (dao.getDeviceById(deviceId) == null) {
            val now = currentTimeMs.get()
            dao.insertDevice(
                com.example.data.local.host.entity.DeviceEntity(
                    deviceId = deviceId,
                    deviceIdentifier = "id_$deviceId",
                    deviceName = "Perangkat Uji $deviceId",
                    deviceMode = "CLIENT",
                    isTrusted = true,
                    isDeleted = false,
                    createdAt = now,
                    updatedAt = now,
                    version = 1L,
                ),
            )
        }
        val login = authMgr.loginUser(
            username = username,
            pin = "246810",
            deviceId = deviceId,
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_CLIENT_HTTPS,
        ) as UserLoginOutcome.Success
        return summary.user to login.sessionToken
    }

    private suspend fun createOpenSession(
        sessionMgr: PosyanduSessionManager,
        ketuaToken: String,
        title: String,
        date: String = "2026-06-15",
    ): com.example.core.session.SessionDetailSummary {
        val created = sessionMgr.createSession(
            actorSessionToken = ketuaToken,
            request = CreateSessionRequest(title = title, sessionDate = date),
        )
        return sessionMgr.openSession(ketuaToken, created.session.sessionId)
    }

    private suspend fun seedParticipantWithQr(
        participantId: String,
        participantCode: String,
        fullName: String,
        category: String,
        birthDate: String = "2022-01-15",
        gender: String = "P",
        nik: String? = null,
    ): ParticipantEntity {
        val db = dbManager.hostDatabase
        val now = currentTimeMs.get()
        val famId = "fam_$participantId"
        db.identityDao().insertFamilySafe(
            FamilyEntity(
                familyId = famId,
                headOfFamilyName = "KK $fullName",
                address = "Jl. Mawar No. 4",
                rt = "01",
                rw = "RW 04",
                village = "Kelurahan Manyaran",
                createdAt = now,
                updatedAt = now,
            ),
        )
        val participant = ParticipantEntity(
            participantId = participantId,
            familyId = famId,
            participantCode = participantCode,
            nikNormalized = nik,
            fullName = fullName,
            normalizedName = fullName.lowercase(),
            gender = gender,
            birthDate = birthDate,
            primaryCategory = category,
            address = "Jl. Mawar No. 4",
            status = DatabaseConstants.ParticipantStatus.AKTIF,
            createdAt = now,
            updatedAt = now,
        )
        db.identityDao().insertParticipantSafe(participant)
        val qrToken = "POSMAWAR:PID:${UUID.randomUUID().toString().replace("-", "")}"
        db.identityDao().insertParticipantQr(
            ParticipantQrEntity(
                qrId = "qr_$participantId",
                participantId = participantId,
                qrToken = qrToken,
                isActive = true,
                issuedAt = now,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return participant
    }

    private fun buildHostStack(stack: HostTestStack): Pair<LocalHostServerManager, HostPairingManager> {
        val certMgr = HostCertificateManager(
            storageFile = tlsFile,
            masterKeyProvider = sharedHostTlsMasterKey,
            clock = { currentTimeMs.get() },
        )
        val vault = HostPairingVaultStore(
            storageFile = hostVaultFile,
            masterKeyProvider = sharedHostVaultMasterKey,
        )
        val pairingMgr = HostPairingManager(
            databaseController = dbManager,
            identityStore = identityStore,
            certificateManager = certMgr,
            vaultStore = vault,
            clock = { currentTimeMs.get() },
        )
        val serverMgr = LocalHostServerManager(
            databaseController = dbManager,
            identityStore = identityStore,
            networkStateProvider = networkProvider,
            certificateManager = certMgr,
            pairingManager = pairingMgr,
            authValidator = pairingMgr,
            bindHostOverride = "127.0.0.1",
            userAuthManager = stack.authMgr,
            sessionManager = stack.sessionMgr,
            visitQueueManager = stack.visitMgr,
            measurementManager = stack.measMgr,
            examinationManager = stack.examMgr,
            serviceManager = stack.serviceMgr,
        )
        serversToClean += serverMgr
        return serverMgr to pairingMgr
    }

    private data class ClientStack(
        val authRepo: ClientUserAuthRepository,
        val visitRepo: ClientVisitQueueRepository,
        val serviceRepo: ClientServiceRepository,
    )

    private suspend fun buildClientStack(
        pairingMgr: HostPairingManager,
        port: Int,
        deviceLabel: String,
    ): ClientStack {
        val clientDbName = "stage7b4_cli_${UUID.randomUUID()}.db"
        val localClientDb = Room.databaseBuilder(
            context,
            PosMawarClientDatabase::class.java,
            clientDbName,
        ).allowMainThreadQueries().build()
        clientDbsToClean += localClientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage7b4_ck_${UUID.randomUUID()}.json")
        val sesFile = File(context.noBackupFilesDir, "stage7b4_sk_${UUID.randomUUID()}.json")
        tempFilesToClean += credFile
        tempFilesToClean += sesFile

        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("7b4_c_${UUID.randomUUID()}"))
        val sesStore = ClientUserSessionStore(sesFile, AndroidKeyStoreMasterKeyProvider("7b4_s_${UUID.randomUUID()}"))

        val pairingRepo = ClientPairingRepository(
            clientDatabase = localClientDb,
            credentialStore = credStore,
            clock = { currentTimeMs.get() },
            deviceNameProvider = { deviceLabel },
        )
        val inv = pairingMgr.generateInvitation("127.0.0.1", port)
        val waiting = pairingRepo.startPairingFromQrText(inv.qrPayloadString, deviceLabel) as ClientPairingStepOutcome.WaitingHostApproval
        pairingMgr.approveDeviceRequest(waiting.clientDeviceId)
        val paired = pairingRepo.pollOnce(waiting)
        assertTrue(paired is ClientPairingStepOutcome.Paired)

        return ClientStack(
            authRepo = ClientUserAuthRepository(credStore, sesStore),
            visitRepo = ClientVisitQueueRepository(credStore, sesStore),
            serviceRepo = ClientServiceRepository(credStore, sesStore),
        )
    }

    private fun findFreePort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private class Stage7B4TestNetworkProvider(
        initial: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val state = MutableStateFlow(initial)
        override val networkState: StateFlow<NetworkConnectivityState> = state.asStateFlow()
        override fun refreshNow(): NetworkConnectivityState = state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit
    }
}
