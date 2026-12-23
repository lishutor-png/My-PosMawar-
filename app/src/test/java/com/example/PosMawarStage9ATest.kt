package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.model.ParticipantCategory
import com.example.core.model.ParticipantCategoryHelper
import com.example.core.model.PosyanduIdentityData
import com.example.core.model.PosyanduIdentityStore
import com.example.core.model.PregnancyFormInput
import com.example.core.pairing.ClientPairingUiSnapshot
import com.example.core.sync.SyncStatusSnapshot
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.repository.ParticipantRepository
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.KaderHubScreen
import com.example.ui.screens.KetuaHubScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.UserAuthUiState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarStage9ATest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDb: PosMawarHostDatabase
    private lateinit var participantRepo: ParticipantRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        hostDb = Room.inMemoryDatabaseBuilder(context, PosMawarHostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        participantRepo = ParticipantRepository(hostDb)
    }

    @After
    fun tearDown() {
        hostDb.close()
    }

    @Test
    fun `format Indonesian date and UTC millis round trip avoids timezone drift`() {
        val originalTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val millis = ParticipantCategoryHelper.isoDateToUtcMillis("2023-08-17")
            assertNotNull(millis)
            assertEquals("2023-08-17", ParticipantCategoryHelper.formatMillisToIsoUtc(millis!!))
            assertEquals("17 Agustus 2023", ParticipantCategoryHelper.formatIsoToIndonesianDisplay("2023-08-17"))

            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Jakarta"))
            assertEquals("2023-08-17", ParticipantCategoryHelper.formatMillisToIsoUtc(millis))
            assertEquals("17 Agustus 2023", ParticipantCategoryHelper.formatIsoToIndonesianDisplay("2023-08-17"))
        } finally {
            TimeZone.setDefault(originalTz)
        }
        assertEquals("Belum diketahui", ParticipantCategoryHelper.formatIsoToIndonesianDisplay(""))
        assertNull(ParticipantCategoryHelper.parseIsoDateUtc("2023-02-30"))
    }

    @Test
    fun `future date validation and age calculation work accurately`() {
        assertTrue(ParticipantCategoryHelper.isFutureDate("2027-01-01", referenceDateIso = "2026-12-19"))
        assertFalse(ParticipantCategoryHelper.isFutureDate("2026-12-19", referenceDateIso = "2026-12-19"))

        val bayiAge = ParticipantCategoryHelper.calculateAge("2026-06-19", referenceDateIso = "2026-12-19")
        assertNotNull(bayiAge)
        assertEquals(6, bayiAge!!.totalMonths)
        assertEquals(0, bayiAge.years)
    }

    @Test
    fun `category suggestion never auto assigns maternal categories and rejects invalid male categories`() {
        val bayi = ParticipantCategoryHelper.suggestCategory("2026-06-19", "L", referenceDateIso = "2026-12-19")
        assertEquals(ParticipantCategory.BAYI, bayi.suggestedCategory)
        assertFalse(bayi.needsExplicitChoice)

        val balita = ParticipantCategoryHelper.suggestCategory("2024-01-01", "P", referenceDateIso = "2026-12-19")
        assertEquals(ParticipantCategory.BALITA, balita.suggestedCategory)
        assertFalse(balita.needsExplicitChoice)

        val lansia = ParticipantCategoryHelper.suggestCategory("1960-01-01", "L", referenceDateIso = "2026-12-19")
        assertEquals(ParticipantCategory.LANSIA, lansia.suggestedCategory)

        val adultFemale = ParticipantCategoryHelper.suggestCategory("1998-05-10", "P", referenceDateIso = "2026-12-19")
        assertNull(adultFemale.suggestedCategory)
        assertTrue(adultFemale.needsExplicitChoice)

        assertFalse(ParticipantCategoryHelper.isCategoryAllowedForGender(ParticipantCategory.IBU_HAMIL, "L"))
        assertFalse(ParticipantCategoryHelper.isCategoryAllowedForGender(ParticipantCategory.IBU_NIFAS_MENYUSUI, "L"))
        assertTrue(ParticipantCategoryHelper.isCategoryAllowedForGender(ParticipantCategory.IBU_HAMIL, "P"))
    }

    @Test
    fun `pregnancy HPHT calculates HPL plus 280 days and gestational age without fabricating unknown dates`() {
        val edd = ParticipantCategoryHelper.calculateEddFromHpht("2026-01-01")
        assertEquals("2026-10-08", edd)

        val ga = ParticipantCategoryHelper.calculateGestationalAge("2026-01-01", referenceDateIso = "2026-03-14")
        assertNotNull(ga)
        assertEquals(72, ga!!.totalDays)
        assertEquals(10, ga.weeks)
        assertEquals(2, ga.days)
        assertEquals("10 minggu 2 hari", ga.displayLabel)
        assertFalse(ga.isFutureHpht)

        val futureHpht = ParticipantCategoryHelper.calculateGestationalAge("2026-12-25", referenceDateIso = "2026-12-19")
        assertNotNull(futureHpht)
        assertTrue(futureHpht!!.isFutureHpht)

        val encoded = ParticipantCategoryHelper.formatPregnancyRiskNote(
            dataSource = "Buku KIA",
            gestationalAgeNote = "12 minggu (Bidan)",
            note = "Kontrol ulang bulan depan",
        )
        val parsed = ParticipantCategoryHelper.parsePregnancyRiskNote(encoded)
        assertEquals("Buku KIA", parsed.dataSource)
        assertEquals("12 minggu (Bidan)", parsed.gestationalAgeNote)
        assertEquals("Kontrol ulang bulan depan", parsed.note)
    }

    @Test
    fun `PosyanduIdentityStore persists updated fields`() {
        val prefs = context.getSharedPreferences("test_identity_store", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = PosyanduIdentityStore(prefs)

        val saved = store.save(
            PosyanduIdentityData(
                namaPosyandu = "Posyandu Mawar Indah 2",
                alamat = "Jl. Melati No. 10",
                rt = "03",
                rw = "RW 04",
                kelurahan = "Manyaran",
                kecamatan = "Semarang Barat",
                namaPengelola = "Ibu Sari",
                kontakPengelola = "08123456789",
                catatanOperasional = "Buka setiap tanggal 15",
            ),
        )
        val reloaded = store.load()
        assertEquals(saved.namaPosyandu, reloaded.namaPosyandu)
        assertEquals("Jl. Melati No. 10", reloaded.alamat)
        assertEquals("Ibu Sari", reloaded.namaPengelola)
        assertTrue(reloaded.fullAddressSummary.contains("RT 03"))
    }

    @Test
    fun `upsertActivePregnancy persists in existing pregnancies table with version bump and audit`() = runBlocking {
        val participant = participantRepo.registerParticipant(
            fullName = "Ibu Rina",
            gender = "P",
            birthDate = "1997-04-12",
            category = ParticipantCategory.IBU_HAMIL,
            address = "RW 04 Manyaran",
        )

        val created = participantRepo.upsertActivePregnancy(
            participantId = participant.participantId,
            input = PregnancyFormInput(
                pregnancyStatus = "AKTIF",
                isHphtUnknown = false,
                hphtDate = "2026-04-01",
                dataSource = "Buku KIA",
                note = "Kunjungan pertama",
            ),
        )
        assertEquals(1L, created.version)
        assertEquals("2026-04-01", created.hphtDate)
        assertEquals("2027-01-06", created.estimatedDueDate)

        // Update with unknown HPHT must clear HPHT without fabricating one
        val updated = participantRepo.upsertActivePregnancy(
            participantId = participant.participantId,
            input = PregnancyFormInput(
                pregnancyStatus = "AKTIF",
                isHphtUnknown = true,
                manualEstimatedDueDate = "2027-01-10",
                manualGestationalAgeNote = "24 minggu menurut bidan",
                dataSource = "Bidan Puskesmas",
                note = "Diperbarui saat kontrol",
            ),
        )
        assertEquals(created.pregnancyId, updated.pregnancyId)
        assertEquals(2L, updated.version)
        assertNull(updated.hphtDate)
        assertEquals("2027-01-10", updated.estimatedDueDate)

        val history = participantRepo.getCategoryHistory(participant.participantId)
        assertEquals(1, history.size)
        assertEquals("IBU_HAMIL", history.first().categoryCode)
    }

    @Test
    fun `SplashScreen shows minimalist logo only without extra labels`() {
        composeRule.setContent {
            PosMawarTheme {
                SplashScreen(onEnterApp = {})
            }
        }
        composeRule.onNodeWithTag("splash_screen_root").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_logo").assertIsDisplayed()
        assertTrue(composeRule.onAllNodes(hasTestTag("splash_enter_button")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `HomeScreen displays app identity and only two role selection cards`() {
        composeRule.setContent {
            PosMawarTheme {
                HomeScreen(onSelectKetua = {}, onSelectKader = {})
            }
        }
        composeRule.onNodeWithTag("home_logo").assertIsDisplayed()
        composeRule.onNodeWithText("PosMawar").assertIsDisplayed()
        composeRule.onNodeWithText("Aplikasi Administrasi Posyandu").assertIsDisplayed()
        composeRule.onNodeWithTag("home_role_ketua_card").assertIsDisplayed()
        composeRule.onNodeWithTag("home_role_kader_card").assertIsDisplayed()
        assertTrue(composeRule.onAllNodes(hasTestTag("nav_dashboard")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `KetuaHubScreen shows auth required notice when unauthenticated`() {
        composeRule.setContent {
            PosMawarTheme {
                KetuaHubScreen(
                    identityData = PosyanduIdentityData(),
                    authState = UserAuthUiState(),
                    hostServerStatus = null,
                    syncStatus = SyncStatusSnapshot(),
                    totalParticipants = 5,
                    onBackToHome = {},
                    onOpenLogin = {},
                    onOpenProfile = {},
                    onOpenIdentityEdit = {},
                    onOpenPosyanduInfo = {},
                    onOpenFamilies = {},
                    onOpenAddParticipant = {},
                    onOpenParticipants = {},
                    onOpenQrScanner = {},
                    onOpenDataManagement = {},
                    onOpenSessions = {},
                    onOpenSessionHistory = {},
                    onOpenQueue = {},
                    onOpenFollowUpDashboard = {},
                    onOpenServiceCatalog = {},
                    onOpenHostServer = {},
                    onOpenHostPairing = {},
                    onOpenDeviceRequests = {},
                    onOpenConnectedDevices = {},
                    onOpenSyncStatus = {},
                    onOpenConflicts = {},
                    onOpenUsers = {},
                    onOpenRoles = {},
                    onOpenAuditLogs = {},
                )
            }
        }
        composeRule.onNodeWithTag("ketua_auth_required_notice").assertIsDisplayed()
        composeRule.onNodeWithTag("ketua_open_login_button").assertIsDisplayed()
    }

    @Test
    fun `KaderHubScreen filters work menus strictly by active session permissions`() {
        val registrationOnlySession = ActiveUserSessionSnapshot(
            sessionToken = "tok-1",
            sessionId = "ses-1",
            userId = "usr-1",
            username = "kader_reg",
            fullName = "Kader Pendaftaran",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
            roleDisplayName = "Kader Pendaftaran",
            hierarchyLevel = PosMawarRoleCatalog.HIERARCHY_KADER,
            effectivePermissions = setOf(
                PosMawarPermission.VISITS_REGISTER.code,
                PosMawarPermission.PARTICIPANTS_VIEW.code,
            ),
            boundDeviceId = "dev-1",
            authChannel = "LOCAL",
            issuedAtEpochMs = 1L,
            lastActivityAtEpochMs = 1L,
            idleTimeoutMs = 60_000L,
            expiresAtEpochMs = 9_999_999_999L,
        )

        composeRule.setContent {
            PosMawarTheme {
                KaderHubScreen(
                    identityData = PosyanduIdentityData(),
                    pairingState = ClientPairingUiSnapshot(isPaired = true, hostName = "Host Mawar"),
                    authState = UserAuthUiState(activeSession = registrationOnlySession),
                    syncStatus = SyncStatusSnapshot(),
                    onBackToHome = {},
                    onOpenClientPairing = {},
                    onOpenLogin = {},
                    onOpenProfile = {},
                    onOpenVisitRegistration = {},
                    onOpenQrScanner = {},
                    onOpenParticipants = {},
                    onOpenFamilies = {},
                    onOpenQueue = {},
                    onOpenFollowUpDashboard = {},
                    onOpenServiceCatalog = {},
                    onOpenSyncStatus = {},
                    onOpenPendingMutations = {},
                    onOpenConflicts = {},
                )
            }
        }
        composeRule.onNodeWithTag("kader_hub_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("kader_hub_list")
            .performScrollToNode(hasTestTag("kader_connection_status_row"))
        composeRule.onNodeWithTag("kader_connection_status_row").assertIsDisplayed()
        composeRule.onNodeWithTag("kader_hub_list")
            .performScrollToNode(hasTestTag("kader_offline_notice"))
        composeRule.onNodeWithTag("kader_offline_notice").assertIsDisplayed()
        composeRule.onNodeWithTag("kader_hub_list")
            .performScrollToNode(hasTestTag("kader_role_card_pendaftaran"))
        composeRule.onNodeWithTag("kader_role_card_pendaftaran").assertIsDisplayed()
        assertTrue(composeRule.onAllNodes(hasTestTag("kader_role_card_pengukuran")).fetchSemanticsNodes().isEmpty())
    }
}
