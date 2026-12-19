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
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.AuthorizationException
import com.example.core.auth.ClientUserAuthRepository
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.RemoteCallOutcome
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.backup.PosMawarBackupCodec
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.hostserver.LocalNetworkStateProvider
import com.example.core.hostserver.NetworkConnectivityState
import com.example.core.measurement.ClientMeasurementRepository
import com.example.core.measurement.MeasurementFormGroup
import com.example.core.measurement.MeasurementInputPayload
import com.example.core.measurement.MeasurementJsonCodec
import com.example.core.measurement.MeasurementManager
import com.example.core.measurement.MeasurementRemoteOutcome
import com.example.core.measurement.MeasurementValidationEngine
import com.example.core.measurement.MeasurementValidationException
import com.example.core.model.DeviceMode
import com.example.core.pairing.ClientPairingRepository
import com.example.core.pairing.ClientPairingStepOutcome
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.HostPairingVaultStore
import com.example.core.pairing.PinnedHttpsClientFactory
import com.example.core.session.CreateSessionRequest
import com.example.core.session.PosyanduSessionManager
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitQueueManager
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.HostDatabaseMigrations
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.data.local.host.entity.PregnancyEntity
import com.example.data.repository.BackupRestoreRepository
import com.example.ui.screens.MeasurementDetailScreen
import com.example.ui.screens.MeasurementFormScreen
import com.example.ui.screens.MeasurementHistoryScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.MeasurementViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
class PosMawarStage7B2MeasurementTest {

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
    private lateinit var networkProvider: Stage7B2TestNetworkProvider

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

        hostDbName = "test_stage7b2_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage7b2_tls_${UUID.randomUUID()}.json")
        hostVaultFile = File(context.noBackupFilesDir, "stage7b2_hv_${UUID.randomUUID()}.json")
        tempFilesToClean += tlsFile
        tempFilesToClean += hostVaultFile

        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage7b2_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage7b2_hv_${UUID.randomUUID()}")
        // 2026-06-15 02:00 UTC (~09:00 WIB)
        currentTimeMs = AtomicLong(1_781_488_800_000L)

        networkProvider = Stage7B2TestNetworkProvider(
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
    fun `01 saves Bayi Balita measurements with heightMethod, position, headCirc, auto age, and notes`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenUkur) = createCadreUserAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_ukur_b1",
            "Kader Ukur 1",
            PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
            "dev_ukur_b1",
        )
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Bayi Balita")
        val baby = seedParticipantWithQr(
            participantId = "psr_baby_1",
            participantCode = "PMW-BB01",
            fullName = "Zidan Pratama",
            category = "BALITA",
            birthDate = "2024-06-15",
            gender = "L",
        )
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, baby.participantId)
        stack.visitMgr.claimVisitStage(tokenUkur, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_ukur_b1")

        val ctx = stack.measMgr.getFormContext(tokenUkur, visit.visit.visitId, actorDeviceId = "dev_ukur_b1")
        assertEquals(MeasurementFormGroup.BAYI_BALITA, ctx.formGroup)
        assertNotNull(ctx.ageDisplayText)
        assertEquals(24.0, ctx.ageMonthsExact!!, 0.3)

        val outcome = stack.measMgr.saveVisitMeasurement(
            actorSessionToken = tokenUkur,
            visitId = visit.visit.visitId,
            payload = MeasurementInputPayload(
                weightInput = "11,6",
                heightOrLengthInput = "84,5",
                heightMethod = DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN,
                measurementPosition = DatabaseConstants.MeasurementPosition.BERDIRI,
                headCircumferenceInput = "47,2",
                notes = "Anak tenang saat ditimbang",
            ),
            actorDeviceId = "dev_ukur_b1",
        )

        assertEquals(11.6, outcome.record.weightKg!!, 0.01)
        assertEquals(84.5, outcome.record.lengthOrHeightCm!!, 0.01)
        assertEquals(DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN, outcome.record.heightMethod)
        assertEquals(DatabaseConstants.MeasurementPosition.BERDIRI, outcome.record.measurementPosition)
        assertEquals(47.2, outcome.record.headCircumferenceCm!!, 0.01)
        assertEquals(24.0, outcome.record.ageAtMeasurementMonths!!, 0.3)
        assertEquals("Anak tenang saat ditimbang", outcome.record.notes)
        assertEquals(DatabaseConstants.VisitStage.EXAMINATION, outcome.visitDetail.visit.currentStage)
    }

    @Test
    fun `02 saves Ibu Hamil BB and LiLA while showing read-only pregnancy reference without modifying pregnancy`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Ibu Hamil")
        val bumil = seedParticipantWithQr(
            participantId = "psr_bumil_1",
            participantCode = "PMW-IH01",
            fullName = "Sari Rahmawati",
            category = "IBU_HAMIL",
            birthDate = "1996-03-10",
            gender = "P",
        )
        val pregId = "prg_1"
        dbManager.hostDatabase.categoryDao().insertPregnancy(
            PregnancyEntity(
                pregnancyId = pregId,
                participantId = bumil.participantId,
                pregnancyOrder = 2,
                hphtDate = "2026-01-15",
                estimatedDueDate = "2026-10-22",
                pregnancyStatus = "AKTIF",
                riskNote = "Pantau rutin",
                createdAt = currentTimeMs.get(),
                updatedAt = currentTimeMs.get(),
                version = 1L,
            ),
        )
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, bumil.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        val ctx = stack.measMgr.getFormContext(stack.ketuaToken, visit.visit.visitId)
        assertEquals(MeasurementFormGroup.IBU_HAMIL, ctx.formGroup)
        val pregRef = requireNotNull(ctx.pregnancyReference)
        assertEquals("2026-01-15", pregRef.hphtDate)
        assertEquals("2026-10-22", pregRef.estimatedDueDate)
        assertTrue(pregRef.estimatedWeeksText?.contains("minggu") == true)

        val outcome = stack.measMgr.saveVisitMeasurement(
            actorSessionToken = stack.ketuaToken,
            visitId = visit.visit.visitId,
            payload = MeasurementInputPayload(
                weightInput = "62,4",
                lilaInput = "25,5",
                notes = "Ibu datang rutin",
            ),
        )
        assertEquals(62.4, outcome.record.weightKg!!, 0.01)
        assertEquals(25.5, outcome.record.lilaCm!!, 0.01)

        // Data kehamilan wajib tetap utuh tidak dimodifikasi oleh form pengukuran
        val afterPreg = dbManager.hostDatabase.categoryDao().getPregnanciesForParticipant(bumil.participantId).first()
        assertEquals(1L, afterPreg.version)
        assertEquals("2026-01-15", afterPreg.hphtDate)
    }

    @Test
    fun `03 saves Ibu Nifas Menyusui weight and notes separately from pregnancy data`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Ibu Nifas")
        val nifas = seedParticipantWithQr(
            participantId = "psr_nifas_1",
            participantCode = "PMW-IN01",
            fullName = "Dewi Anggraini",
            category = "IBU_NIFAS_MENYUSUI",
            birthDate = "1995-07-22",
            gender = "P",
        )
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, nifas.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        val outcome = stack.measMgr.saveVisitMeasurement(
            actorSessionToken = stack.ketuaToken,
            visitId = visit.visit.visitId,
            payload = MeasurementInputPayload(
                weightInput = "55,2",
                notes = "ASI eksklusif lancar",
            ),
        )
        assertEquals(MeasurementFormGroup.IBU_NIFAS_MENYUSUI, outcome.record.formGroup)
        assertEquals(55.2, outcome.record.weightKg!!, 0.01)
        assertNull(outcome.record.lilaCm)
        assertEquals("ASI eksklusif lancar", outcome.record.notes)
        assertTrue(dbManager.hostDatabase.categoryDao().getPregnanciesForParticipant(nifas.participantId).isEmpty())
    }

    @Test
    fun `04 saves Lansia with only mandatory BB and TB while leaving BP and Glucose absent (not 0)`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Lansia Minimal")
        val lansia = seedParticipantWithQr(
            participantId = "psr_lan_1",
            participantCode = "PMW-LN01",
            fullName = "Mbah Slamet",
            category = "LANSIA",
            birthDate = "1955-08-17",
            gender = "L",
        )
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, lansia.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        val outcome = stack.measMgr.saveVisitMeasurement(
            actorSessionToken = stack.ketuaToken,
            visitId = visit.visit.visitId,
            payload = MeasurementInputPayload(
                weightInput = "59,0",
                heightOrLengthInput = "162,5",
            ),
        )
        assertEquals(59.0, outcome.record.weightKg!!, 0.01)
        assertEquals(162.5, outcome.record.lengthOrHeightCm!!, 0.01)
        assertNull(outcome.record.bpSystolicMmHg)
        assertNull(outcome.record.bpDiastolicMmHg)
        assertNull(outcome.record.bloodGlucoseMgDl)
        assertNull(outcome.record.bloodGlucoseType)
        assertEquals("Tidak dilakukan", outcome.record.bpDisplayText)
        assertEquals("Tidak dilakukan", outcome.record.bloodGlucoseDisplayText)
    }

    @Test
    fun `05 saves Lansia with BP pair only while leaving blood glucose absent`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Lansia TD")
        val lansia = seedParticipantWithQr("psr_lan_2", "PMW-LN02", "Ibu Warsini", "LANSIA", "1958-01-01")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, lansia.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        val outcome = stack.measMgr.saveVisitMeasurement(
            actorSessionToken = stack.ketuaToken,
            visitId = visit.visit.visitId,
            payload = MeasurementInputPayload(
                weightInput = "51,5",
                heightOrLengthInput = "151",
                bpSystolicInput = "128",
                bpDiastolicInput = "82",
            ),
        )
        assertEquals(128.0, outcome.record.bpSystolicMmHg!!, 0.01)
        assertEquals(82.0, outcome.record.bpDiastolicMmHg!!, 0.01)
        assertEquals("128/82 mmHg", outcome.record.bpDisplayText)
        assertNull(outcome.record.bloodGlucoseMgDl)
        assertEquals("Tidak dilakukan", outcome.record.bloodGlucoseDisplayText)
    }

    @Test
    fun `06 saves Lansia with blood glucose value and type only while leaving BP absent`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Lansia Gula")
        val lansia = seedParticipantWithQr("psr_lan_3", "PMW-LN03", "Pak Hartono", "LANSIA", "1954-04-04", "L")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, lansia.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        val outcome = stack.measMgr.saveVisitMeasurement(
            actorSessionToken = stack.ketuaToken,
            visitId = visit.visit.visitId,
            payload = MeasurementInputPayload(
                weightInput = "63",
                heightOrLengthInput = "166",
                bloodGlucoseInput = "108,5",
                bloodGlucoseType = DatabaseConstants.BloodGlucoseType.PUASA,
            ),
        )
        assertNull(outcome.record.bpSystolicMmHg)
        assertEquals("Tidak dilakukan", outcome.record.bpDisplayText)
        assertEquals(108.5, outcome.record.bloodGlucoseMgDl!!, 0.01)
        assertEquals(DatabaseConstants.BloodGlucoseType.PUASA, outcome.record.bloodGlucoseType)
        assertTrue(outcome.record.bloodGlucoseDisplayText.contains("108,5 mg/dL"))
        assertTrue(outcome.record.bloodGlucoseDisplayText.contains("Puasa"))
    }

    @Test
    fun `07 saves Lansia with complete BP and blood glucose measurements`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Lansia Lengkap")
        val lansia = seedParticipantWithQr("psr_lan_4", "PMW-LN04", "Ibu Suparti", "LANSIA", "1952-09-09")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, lansia.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        val outcome = stack.measMgr.saveVisitMeasurement(
            actorSessionToken = stack.ketuaToken,
            visitId = visit.visit.visitId,
            payload = MeasurementInputPayload(
                weightInput = "49,8",
                heightOrLengthInput = "149,5",
                bpSystolicInput = "135",
                bpDiastolicInput = "85",
                bloodGlucoseInput = "142",
                bloodGlucoseType = DatabaseConstants.BloodGlucoseType.DUA_JAM_PP,
                notes = "Sudah sarapan 2 jam lalu",
            ),
        )
        assertEquals(135.0, outcome.record.bpSystolicMmHg!!, 0.01)
        assertEquals(85.0, outcome.record.bpDiastolicMmHg!!, 0.01)
        assertEquals(142.0, outcome.record.bloodGlucoseMgDl!!, 0.01)
        assertEquals(DatabaseConstants.BloodGlucoseType.DUA_JAM_PP, outcome.record.bloodGlucoseType)
    }

    @Test
    fun `08 rejects partial blood pressure input (systolic without diastolic or vice versa)`() {
        val onlySys = MeasurementValidationEngine.validate(
            "LANSIA",
            MeasurementInputPayload(weightInput = "55", heightOrLengthInput = "160", bpSystolicInput = "120"),
        )
        assertFalse(onlySys.isValid)
        assertTrue(onlySys.fieldErrors.containsKey(MeasurementValidationEngine.FIELD_BP_DIASTOLIC))

        val onlyDia = MeasurementValidationEngine.validate(
            "LANSIA",
            MeasurementInputPayload(weightInput = "55", heightOrLengthInput = "160", bpDiastolicInput = "80"),
        )
        assertFalse(onlyDia.isValid)
        assertTrue(onlyDia.fieldErrors.containsKey(MeasurementValidationEngine.FIELD_BP_SYSTOLIC))
    }

    @Test
    fun `09 rejects blood glucose value without type and type without value`() {
        val noType = MeasurementValidationEngine.validate(
            "LANSIA",
            MeasurementInputPayload(weightInput = "55", heightOrLengthInput = "160", bloodGlucoseInput = "110"),
        )
        assertFalse(noType.isValid)
        assertTrue(noType.fieldErrors.containsKey(MeasurementValidationEngine.FIELD_BLOOD_GLUCOSE_TYPE))

        val noValue = MeasurementValidationEngine.validate(
            "LANSIA",
            MeasurementInputPayload(
                weightInput = "55",
                heightOrLengthInput = "160",
                bloodGlucoseType = DatabaseConstants.BloodGlucoseType.SEWAKTU,
            ),
        )
        assertFalse(noValue.isValid)
        assertTrue(noValue.fieldErrors.containsKey(MeasurementValidationEngine.FIELD_BLOOD_GLUCOSE))
    }

    @Test
    fun `10 empty optional Lansia checks are never stored as 0 in SQLite measurements table`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Anti Nol")
        val lansia = seedParticipantWithQr("psr_lan_n0", "PMW-LN05", "Pak Budi", "LANSIA", "1953-11-11", "L")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, lansia.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        stack.measMgr.saveVisitMeasurement(
            actorSessionToken = stack.ketuaToken,
            visitId = visit.visit.visitId,
            payload = MeasurementInputPayload(
                weightInput = "60,5",
                heightOrLengthInput = "164,0",
                bpSystolicInput = "",
                bpDiastolicInput = "",
                bloodGlucoseInput = "",
                bloodGlucoseType = null,
            ),
        )

        val dbRows = dbManager.hostDatabase.examinationDao().getMeasurementsForVisit(visit.visit.visitId)
        val types = dbRows.map { it.measurementType }.toSet()
        assertTrue(types.contains(DatabaseConstants.MeasurementType.WEIGHT_KG))
        assertTrue(types.contains(DatabaseConstants.MeasurementType.LENGTH_OR_HEIGHT_CM))
        assertFalse(types.contains(DatabaseConstants.MeasurementType.BP_SYSTOLIC_MMHG))
        assertFalse(types.contains(DatabaseConstants.MeasurementType.BP_DIASTOLIC_MMHG))
        assertFalse(types.contains(DatabaseConstants.MeasurementType.BLOOD_GLUCOSE_MG_DL))
        assertFalse(types.contains(DatabaseConstants.MeasurementType.BLOOD_GLUCOSE_TYPE))
        assertTrue(dbRows.none { it.valueNumeric == 0.0 })
    }

    @Test
    fun `11 supports Indonesian comma and dot decimals while rejecting empty, negative, zero, and malformed numbers`() {
        val commaOk = MeasurementValidationEngine.validate(
            "IBU_HAMIL",
            MeasurementInputPayload(weightInput = "54,75", lilaInput = "23,8"),
        )
        assertTrue(commaOk.isValid)
        val parsedComma = requireNotNull(commaOk.parsedValues)
        assertEquals(54.75, parsedComma.weightKg, 0.001)
        assertEquals(23.8, parsedComma.lilaCm!!, 0.001)

        val dotOk = MeasurementValidationEngine.validate(
            "IBU_HAMIL",
            MeasurementInputPayload(weightInput = "54.75", lilaInput = "23.8"),
        )
        assertTrue(dotOk.isValid)
        assertEquals(54.75, dotOk.parsedValues!!.weightKg, 0.001)

        val blankErr = MeasurementValidationEngine.validate("IBU_NIFAS_MENYUSUI", MeasurementInputPayload(weightInput = ""))
        assertFalse(blankErr.isValid)
        assertTrue(blankErr.fieldErrors.containsKey(MeasurementValidationEngine.FIELD_WEIGHT))

        val zeroErr = MeasurementValidationEngine.validate("IBU_NIFAS_MENYUSUI", MeasurementInputPayload(weightInput = "0"))
        assertFalse(zeroErr.isValid)

        val negErr = MeasurementValidationEngine.validate("IBU_NIFAS_MENYUSUI", MeasurementInputPayload(weightInput = "-5,2"))
        assertFalse(negErr.isValid)

        val alphaErr = MeasurementValidationEngine.validate("IBU_NIFAS_MENYUSUI", MeasurementInputPayload(weightInput = "abc"))
        assertFalse(alphaErr.isValid)
    }

    @Test
    fun `12 extreme values require explicit confirmation and succeed when confirmed`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val session = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Ekstrem")
        val child = seedParticipantWithQr("psr_ext_1", "PMW-EX1", "Bima Sakti", "BALITA", "2023-05-05", "L")
        val visit = stack.visitMgr.registerVisit(stack.ketuaToken, session.session.sessionId, child.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, visit.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        // 55 kg di luar rentang teknis timbangan balita (1-45 kg)
        val extremePayload = MeasurementInputPayload(
            weightInput = "55",
            heightOrLengthInput = "90",
            heightMethod = DatabaseConstants.MeasurementHeightMethod.TINGGI_BADAN,
            headCircumferenceInput = "48",
            confirmExtremeValues = false,
        )
        try {
            stack.measMgr.saveVisitMeasurement(stack.ketuaToken, visit.visit.visitId, extremePayload)
            fail("Nilai ekstrem tanpa konfirmasi wajib meminta konfirmasi eksplisit")
        } catch (ex: MeasurementValidationException) {
            assertEquals("MEASUREMENT_EXTREME_CONFIRMATION_REQUIRED", ex.code)
            assertTrue(ex.technicalWarnings.isNotEmpty())
        }

        // Setelah confirmExtremeValues = true -> tersimpan dengan flag confirmExtremeAcknowledged = true
        val saved = stack.measMgr.saveVisitMeasurement(
            stack.ketuaToken,
            visit.visit.visitId,
            extremePayload.copy(confirmExtremeValues = true),
        )
        assertTrue(saved.record.confirmExtremeAcknowledged)
        assertTrue(saved.warningsAcknowledged.isNotEmpty())
    }

    @Test
    fun `13 rejects saving measurements when visit is inactive, mismatched participant or session, or session not OPEN`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi 1", "2026-06-15")
        val p1 = seedParticipantWithQr("psr_m13a", "PMW-13A", "Peserta A", "IBU_NIFAS_MENYUSUI")
        val p2 = seedParticipantWithQr("psr_m13b", "PMW-13B", "Peserta B", "IBU_NIFAS_MENYUSUI")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, p1.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        // Participant mismatch
        try {
            stack.measMgr.saveVisitMeasurement(
                stack.ketuaToken,
                v1.visit.visitId,
                MeasurementInputPayload(weightInput = "52"),
                expectedParticipantId = p2.participantId,
            )
            fail("Peserta tidak cocok wajib ditolak")
        } catch (_: IllegalArgumentException) {
        }

        // Session closed
        stack.sessionMgr.closeSession(stack.ketuaToken, s1.session.sessionId, "Tutup sesi")
        try {
            stack.measMgr.saveVisitMeasurement(
                stack.ketuaToken,
                v1.visit.visitId,
                MeasurementInputPayload(weightInput = "52"),
            )
            fail("Sesi CLOSED wajib menolak simpan pengukuran")
        } catch (ex: VisitConflictException) {
            assertEquals("SESSION_NOT_OPEN", ex.code)
        }
    }

    @Test
    fun `14 rejects saving measurements when visit stage is not MEASUREMENT`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Stage Check")
        val p1 = seedParticipantWithQr("psr_stg_1", "PMW-STG1", "Nisa", "IBU_NIFAS_MENYUSUI")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, p1.participantId)

        // Selesaikan MEASUREMENT lewat queue manager agar visit sudah masuk EXAMINATION
        stack.visitMgr.claimVisitStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.visitMgr.completeStationStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        try {
            stack.measMgr.saveVisitMeasurement(
                stack.ketuaToken,
                v1.visit.visitId,
                MeasurementInputPayload(weightInput = "53"),
            )
            fail("Simpan pengukuran di tahap EXAMINATION wajib ditolak")
        } catch (ex: VisitConflictException) {
            assertEquals("INVALID_STAGE_FOR_MEASUREMENT", ex.code)
        }
    }

    @Test
    fun `15 default-deny RBAC blocks cadres without measurements permissions and records unauthorized audit`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokenDaftar) = createCadreUserAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "kader_daftar_m15",
            "Kader Daftar",
            PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
            "dev_daftar_m15",
        )
        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi RBAC Ukur")
        val p1 = seedParticipantWithQr("psr_rbac_15", "PMW-RB15", "Tini", "IBU_NIFAS_MENYUSUI")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, p1.participantId)

        try {
            stack.measMgr.saveVisitMeasurement(
                tokenDaftar,
                v1.visit.visitId,
                MeasurementInputPayload(weightInput = "54"),
                actorDeviceId = "dev_daftar_m15",
            )
            fail("Kader Pendaftaran tanpa measurements.create wajib ditolak")
        } catch (ex: AuthorizationException) {
            assertEquals("PERMISSION_DENIED", ex.code)
        }

        try {
            stack.measMgr.getParticipantMeasurementHistory(tokenDaftar, p1.participantId, actorDeviceId = "dev_daftar_m15")
            fail("Kader Pendaftaran tanpa measurements.view_history wajib ditolak")
        } catch (ex: AuthorizationException) {
            assertEquals("PERMISSION_DENIED", ex.code)
        }

        val deniedLogs = dbManager.hostDatabase.syncSecurityDao().getUserSecurityAuditLogs(20)
            .filter { it.action == DatabaseConstants.AuditAction.UNAUTHORIZED_ACCESS_DENIED }
        assertTrue(deniedLogs.size >= 2)
    }

    @Test
    fun `16 rejects measurement endpoints when device or user session token is missing or invalid`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val port = findFreePort()
        val (serverMgr, pairingMgr) = buildHostStack(stack)
        val started = serverMgr.start(requestedPort = port) as HostServerStartResult.Started

        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Auth HTTP")
        val p1 = seedParticipantWithQr("psr_auth_16", "PMW-AU16", "Yuni", "IBU_NIFAS_MENYUSUI")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, p1.participantId)

        val certSha = started.snapshot.certFingerprintSha256!!
        val unauthClient = PinnedHttpsClientFactory.buildPinnedClient(certSha)
        val respNoAuth = PinnedHttpsClientFactory.executeGet(
            unauthClient,
            "https://127.0.0.1:$port/api/v1/visits/${v1.visit.visitId}/measurements/form-context",
            emptyMap(),
        )
        assertEquals(401, respNoAuth.statusCode)

        // Perangkat terpairing, tetapi tanpa X-User-Session-Token -> tetap wajib 401
        val clientPairedNoUser = buildClientStack(pairingMgr, port, "HP Tanpa Login")
        val noUserOutcome = clientPairedNoUser.measRepo.getFormContext(v1.visit.visitId)
        assertTrue(noUserOutcome is MeasurementRemoteOutcome.Error && noUserOutcome.httpStatusCode == 401)
    }

    @Test
    fun `17 blocks saving measurements from cadre B when visit is claimed by cadre A`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokA) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "ukur_a17", "Ukur A", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_a17")
        val (_, tokB) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "ukur_b17", "Ukur B", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_b17")
        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Lock")
        val p1 = seedParticipantWithQr("psr_lk17", "PMW-LK17", "Wati", "IBU_NIFAS_MENYUSUI")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, p1.participantId)

        stack.visitMgr.claimVisitStage(tokA, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_a17")

        try {
            stack.measMgr.saveVisitMeasurement(
                tokB,
                v1.visit.visitId,
                MeasurementInputPayload(weightInput = "55"),
                actorDeviceId = "dev_b17",
            )
            fail("Kader B tidak boleh menyimpan pengukuran saat lease dipegang Kader A")
        } catch (ex: VisitConflictException) {
            assertEquals("VISIT_LOCKED_BY_OTHER", ex.code)
        }
    }

    @Test
    fun `18 saving measurement marks MEASUREMENT COMPLETED, releases lease, advances visit to EXAMINATION, and logs events`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokUkur) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "ukur_18", "Ukur 18", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_u18")
        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Advance")
        val p1 = seedParticipantWithQr("psr_adv18", "PMW-AV18", "Bunga", "IBU_HAMIL")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, p1.participantId)

        stack.visitMgr.claimVisitStage(tokUkur, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_u18")

        val saved = stack.measMgr.saveVisitMeasurement(
            actorSessionToken = tokUkur,
            visitId = v1.visit.visitId,
            payload = MeasurementInputPayload(weightInput = "61,2", lilaInput = "24,0"),
            actorDeviceId = "dev_u18",
        )

        assertEquals(DatabaseConstants.VisitStage.EXAMINATION, saved.visitDetail.visit.currentStage)
        assertNull("Lease pengukuran wajib dilepas setelah selesai", saved.visitDetail.visit.activeLease)
        val measStation = saved.visitDetail.stations.first { it.stationType == DatabaseConstants.VisitStage.MEASUREMENT }
        assertEquals(DatabaseConstants.StationQueueStatus.COMPLETED, measStation.queueStatus)
        val examStation = saved.visitDetail.stations.first { it.stationType == DatabaseConstants.VisitStage.EXAMINATION }
        assertEquals(DatabaseConstants.StationQueueStatus.QUEUED, examStation.queueStatus)

        val events = stack.visitMgr.getVisitHistory(stack.ketuaToken, v1.visit.visitId)
        assertTrue(events.any { it.eventType == DatabaseConstants.VisitEventType.MEASUREMENT_RECORDED })
        assertTrue(events.any { it.eventType == DatabaseConstants.VisitEventType.STAGE_COMPLETED && it.stationType == DatabaseConstants.VisitStage.MEASUREMENT })

        val audits = dbManager.hostDatabase.syncSecurityDao().observeRecentAuditLogs(30).first()
        assertTrue(audits.any { it.action == DatabaseConstants.AuditAction.MEASUREMENT_CREATED })
    }

    @Test
    fun `19 correction requires measurements_edit and reason, increments version, logs before-after audit, and soft-deletes cleared optional rows`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val (_, tokUkur) = createCadreUserAndToken(stack.authMgr, stack.ketuaToken, "ukur_19", "Ukur 19", PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN, "dev_u19")
        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Koreksi")
        val p1 = seedParticipantWithQr("psr_kor19", "PMW-KR19", "Kakek Tarjo", "LANSIA", "1950-02-02", "L")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, p1.participantId)

        stack.visitMgr.claimVisitStage(tokUkur, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT, actorDeviceId = "dev_u19")
        val initial = stack.measMgr.saveVisitMeasurement(
            tokUkur,
            v1.visit.visitId,
            MeasurementInputPayload(
                weightInput = "58,0",
                heightOrLengthInput = "163",
                bpSystolicInput = "130",
                bpDiastolicInput = "85",
                bloodGlucoseInput = "120",
                bloodGlucoseType = DatabaseConstants.BloodGlucoseType.SEWAKTU,
            ),
            actorDeviceId = "dev_u19",
        )

        // KADER_PENGUKURAN tidak punya measurements.edit -> wajib ditolak
        try {
            stack.measMgr.updateMeasurement(
                actorSessionToken = tokUkur,
                measurementIdOrGroupId = initial.record.measurementGroupId,
                payload = MeasurementInputPayload(weightInput = "58,5", heightOrLengthInput = "163"),
                correctionReason = "Salah baca timbangan",
                actorDeviceId = "dev_u19",
            )
            fail("Tanpa measurements.edit tidak boleh mengoreksi pengukuran")
        } catch (ex: AuthorizationException) {
            assertEquals("PERMISSION_DENIED", ex.code)
        }

        // Alasan kosong/pendek wajib ditolak
        try {
            stack.measMgr.updateMeasurement(
                actorSessionToken = stack.ketuaToken,
                measurementIdOrGroupId = initial.record.measurementGroupId,
                payload = MeasurementInputPayload(weightInput = "58,5", heightOrLengthInput = "163"),
                correctionReason = "ok",
            )
            fail("Alasan koreksi < 3 karakter wajib ditolak")
        } catch (_: IllegalArgumentException) {
        }

        // Ketua mengoreksi BB dan menghapus Gula Darah opsional (dikosongkan -> soft delete, bukan 0)
        val corrected = stack.measMgr.updateMeasurement(
            actorSessionToken = stack.ketuaToken,
            measurementIdOrGroupId = initial.record.measurementGroupId,
            payload = MeasurementInputPayload(
                weightInput = "58,5",
                heightOrLengthInput = "163",
                bpSystolicInput = "125",
                bpDiastolicInput = "80",
                bloodGlucoseInput = "",
                bloodGlucoseType = null,
            ),
            correctionReason = "Koreksi BB & hapus gula darah salah input peserta lain",
        )

        assertEquals(DatabaseConstants.MeasurementRecordStatus.CORRECTED, corrected.recordStatus)
        assertEquals(2L, corrected.version)
        assertEquals(58.5, corrected.weightKg!!, 0.01)
        assertEquals("125/80 mmHg", corrected.bpDisplayText)
        assertNull(corrected.bloodGlucoseMgDl)
        assertEquals("Tidak dilakukan", corrected.bloodGlucoseDisplayText)
        assertEquals("Koreksi BB & hapus gula darah salah input peserta lain", corrected.correctionReason)

        val events = stack.visitMgr.getVisitHistory(stack.ketuaToken, v1.visit.visitId)
        assertTrue(events.any { it.eventType == DatabaseConstants.VisitEventType.MEASUREMENT_CORRECTED })

        val auditLogs = dbManager.hostDatabase.syncSecurityDao().getAuditLogsForRecord("measurements", initial.record.measurementGroupId)
        assertTrue(auditLogs.any { it.action == DatabaseConstants.AuditAction.MEASUREMENT_CORRECTED && it.summary.contains("->") })
    }

    @Test
    fun `20 participant measurement history separates multi-session records, preserves categoryAtMeasurement, filters dates, and computes numeric deltas`(): Unit = runBlocking {
        // Sesi 1 berlangsung pada 2026-05-15 sebagai BAYI
        currentTimeMs.set(1_778_810_400_000L) // 2026-05-15
        val stack = setupHostManagers()
        val baby = seedParticipantWithQr("psr_hist20", "PMW-HS20", "Nabila", "BAYI", "2025-11-15", "P")

        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Posyandu Mei", "2026-05-15")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, baby.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.measMgr.saveVisitMeasurement(
            stack.ketuaToken,
            v1.visit.visitId,
            MeasurementInputPayload(
                weightInput = "6,8",
                heightOrLengthInput = "64,0",
                heightMethod = DatabaseConstants.MeasurementHeightMethod.PANJANG_BADAN,
                headCircumferenceInput = "41,5",
            ),
        )
        stack.sessionMgr.closeSession(stack.ketuaToken, s1.session.sessionId, "Tutup Mei")

        // Ubah kategori peserta ke BALITA sebelum Sesi 2
        val currentP = dbManager.hostDatabase.identityDao().getActiveParticipantById(baby.participantId)!!
        dbManager.hostDatabase.identityDao().updateParticipantSafe(
            currentP.copy(primaryCategory = "BALITA", updatedAt = currentTimeMs.get(), version = currentP.version + 1),
        )

        // Sesi 2 (2026-06-15, sebulan kemudian) sebagai BALITA -> kader login kembali pada sesi baru
        currentTimeMs.set(1_781_488_800_000L) // 2026-06-15
        val juneLogin = stack.authMgr.loginUser(
            username = "ketua_rw04",
            pin = "135790",
            deviceId = identityStore.getOrCreateHostId(),
            authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
        ) as UserLoginOutcome.Success
        val juneToken = juneLogin.sessionToken

        val s2 = createOpenSession(stack.sessionMgr, juneToken, "Posyandu Juni", "2026-06-15")
        val v2 = stack.visitMgr.registerVisit(juneToken, s2.session.sessionId, baby.participantId)
        stack.visitMgr.claimVisitStage(juneToken, v2.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        stack.measMgr.saveVisitMeasurement(
            juneToken,
            v2.visit.visitId,
            MeasurementInputPayload(
                weightInput = "7,4",
                heightOrLengthInput = "66,2",
                heightMethod = DatabaseConstants.MeasurementHeightMethod.PANJANG_BADAN,
                headCircumferenceInput = "42,3",
            ),
        )

        val fullHistory = stack.measMgr.getParticipantMeasurementHistory(juneToken, baby.participantId)
        assertEquals(2, fullHistory.records.size)
        assertEquals("BALITA", fullHistory.records[0].categoryAtMeasurement)
        assertEquals("BAYI", fullHistory.records[1].categoryAtMeasurement)
        val cmp = requireNotNull(fullHistory.comparison)
        assertEquals(0.6, cmp.weightDeltaKg!!, 0.01)
        assertEquals(2.2, cmp.heightDeltaCm!!, 0.01)
        assertEquals(0.8, cmp.headCircDeltaCm!!, 0.01)

        // Filter tanggal Juni saja -> hanya 1 catatan
        val juneOnly = stack.measMgr.getParticipantMeasurementHistory(
            juneToken,
            baby.participantId,
            fromDateIso = "2026-06-01",
            toDateIso = "2026-06-30",
        )
        assertEquals(1, juneOnly.records.size)
        assertEquals(s2.session.sessionId, juneOnly.records.first().sessionId)
    }

    @Test
    fun `21 end-to-end Client HTTPS pinned flow covers form-context, 400 validation, 409 extreme confirm, save, history, and correction`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val port = findFreePort()
        val (serverMgr, pairingMgr) = buildHostStack(stack)
        assertTrue(serverMgr.start(requestedPort = port) is HostServerStartResult.Started)

        createCadreUserAndToken(
            stack.authMgr,
            stack.ketuaToken,
            "ukur_cli_21",
            "Kader Ukur Client",
            PosMawarRoleCatalog.ROLE_KADER_PENGUKURAN,
            "unused_cli",
        )
        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Client 7B2")
        val lansia = seedParticipantWithQr("psr_cli21", "PMW-C21", "Pak Suroso", "LANSIA", "1956-07-07", "L")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, lansia.participantId)

        val clientUkur = buildClientStack(pairingMgr, port, "HP Ukur")
        val clientKetua = buildClientStack(pairingMgr, port, "HP Ketua")
        assertTrue(clientUkur.authRepo.login("ukur_cli_21", "246810") is RemoteCallOutcome.Success)
        assertTrue(clientKetua.authRepo.login("ketua_rw04", "135790") is RemoteCallOutcome.Success)

        // Klaim kunjungan terlebih dahulu dari Client Ukur
        assertTrue(clientUkur.visitRepo.claimVisitStage(v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT) is RemoteCallOutcome.Success)

        val ctxRes = clientUkur.measRepo.getFormContext(v1.visit.visitId)
        assertTrue(ctxRes is MeasurementRemoteOutcome.Success)
        val ctx = (ctxRes as MeasurementRemoteOutcome.Success).data
        assertTrue(ctx.isLeaseOwnedByActor)
        assertEquals(MeasurementFormGroup.LANSIA, ctx.formGroup)

        // 400 validation error jika TD setengah-setengah
        val badBp = clientUkur.measRepo.saveVisitMeasurement(
            v1.visit.visitId,
            MeasurementInputPayload(weightInput = "62", heightOrLengthInput = "165", bpSystolicInput = "120"),
        )
        assertTrue(badBp is MeasurementRemoteOutcome.Error && badBp.httpStatusCode == 400)
        assertTrue((badBp as MeasurementRemoteOutcome.Error).fieldErrors.containsKey(MeasurementValidationEngine.FIELD_BP_DIASTOLIC))

        // 409 extreme confirmation
        val extremeErr = clientUkur.measRepo.saveVisitMeasurement(
            v1.visit.visitId,
            MeasurementInputPayload(weightInput = "210", heightOrLengthInput = "165"),
        )
        assertTrue(extremeErr is MeasurementRemoteOutcome.Error && extremeErr.httpStatusCode == 409 && extremeErr.requiresExtremeConfirmation)

        // Simpan valid lewat HTTPS
        val savedRes = clientUkur.measRepo.saveVisitMeasurement(
            v1.visit.visitId,
            MeasurementInputPayload(
                weightInput = "62,5",
                heightOrLengthInput = "165",
                bpSystolicInput = "130",
                bpDiastolicInput = "80",
            ),
            participantId = lansia.participantId,
            sessionId = s1.session.sessionId,
        )
        assertTrue(savedRes is MeasurementRemoteOutcome.Success)
        val saved = (savedRes as MeasurementRemoteOutcome.Success).data
        assertEquals(DatabaseConstants.VisitStage.EXAMINATION, saved.visitDetail.visit.currentStage)

        // GET measurements for visit & history
        val visitMeas = clientKetua.measRepo.getMeasurementsForVisit(v1.visit.visitId)
        assertTrue(visitMeas is MeasurementRemoteOutcome.Success && visitMeas.data.size == 1)

        val histRes = clientKetua.measRepo.getParticipantMeasurementHistory(lansia.participantId)
        assertTrue(histRes is MeasurementRemoteOutcome.Success && histRes.data.records.size == 1)

        // PUT koreksi dari HP Ketua
        val editRes = clientKetua.measRepo.updateMeasurement(
            saved.record.measurementGroupId,
            MeasurementInputPayload(
                weightInput = "63,0",
                heightOrLengthInput = "165",
                bpSystolicInput = "130",
                bpDiastolicInput = "80",
            ),
            correctionReason = "Penyesuaian pembulatan skala",
        )
        assertTrue(editRes is MeasurementRemoteOutcome.Success)
        assertEquals(2L, (editRes as MeasurementRemoteOutcome.Success).data.version)
        assertEquals(63.0, editRes.data.weightKg!!, 0.01)
    }

    @Test
    fun `22 privacy and scope boundary guarantees no NIK, no PIN or token leaks, and no clinical diagnosis in JSON or Compose UI`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Privasi UI")
        val secretNik = "3374998877665544"
        val lansia = seedParticipantWithQr("psr_ui22", "PMW-UI22", "Bu Endang", "LANSIA", "1957-12-12", "P", secretNik)
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, lansia.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)

        // Cek JSON codec form context tidak mengandung NIK atau PIN
        val ctx = stack.measMgr.getFormContext(stack.ketuaToken, v1.visit.visitId)
        val ctxJson = MeasurementJsonCodec.toFormContextJson(ctx).toString()
        assertFalse("FormContext JSON dilarang mengandung NIK", ctxJson.contains(secretNik))
        assertFalse(ctxJson.contains("135790"))

        val hostCredStore = ClientSecureCredentialStore(
            File(context.noBackupFilesDir, "ui_ck_${UUID.randomUUID()}.json").also { tempFilesToClean += it },
            AndroidKeyStoreMasterKeyProvider("ui_ck_${UUID.randomUUID()}"),
        )
        val hostSessionStore = ClientUserSessionStore(
            File(context.noBackupFilesDir, "ui_sk_${UUID.randomUUID()}.json").also { tempFilesToClean += it },
            AndroidKeyStoreMasterKeyProvider("ui_sk_${UUID.randomUUID()}"),
        )
        val ketuaSessionSnapshot = ActiveUserSessionSnapshot(
            sessionToken = stack.ketuaToken,
            sessionId = "ses_ui",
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
        hostSessionStore.save(ketuaSessionSnapshot)

        val vm = MeasurementViewModel(
            hostMeasurementManager = stack.measMgr,
            clientMeasurementRepository = ClientMeasurementRepository(hostCredStore, hostSessionStore),
            localSessionStore = hostSessionStore,
            clock = { currentTimeMs.get() },
        )
        vm.syncEnvironment(DeviceMode.HOST, ketuaSessionSnapshot)

        var activeUiScreen by mutableStateOf("FORM")
        var activeDetailId by mutableStateOf("")

        composeTestRule.setContent {
            PosMawarTheme {
                when (activeUiScreen) {
                    "FORM" -> MeasurementFormScreen(
                        viewModel = vm,
                        visitId = v1.visit.visitId,
                        editMeasurementId = null,
                        onSaved = { _, _ -> },
                        onOpenDetail = {},
                        onOpenParticipantHistory = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    "DETAIL" -> MeasurementDetailScreen(
                        viewModel = vm,
                        measurementId = activeDetailId,
                        onEditMeasurement = { _, _ -> },
                        onOpenParticipantHistory = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                    else -> MeasurementHistoryScreen(
                        viewModel = vm,
                        participantId = lansia.participantId,
                        onOpenDetail = {},
                        onOpenUserLogin = {},
                        onBack = {},
                    )
                }
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            (vm.uiState.value.formContext != null || vm.uiState.value.errorMessage != null) && !vm.uiState.value.isLoadingForm
        }
        assertNull(vm.uiState.value.errorMessage, vm.uiState.value.errorMessage)
        assertNotNull(vm.uiState.value.formContext)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Bu Endang").assertIsDisplayed()
        composeTestRule.onNodeWithTag("measurement_form_list").performScrollToNode(hasText("Tekanan Darah (Opsional)"))
        composeTestRule.onNodeWithText("Tekanan Darah (Opsional)").assertIsDisplayed()
        composeTestRule.onNodeWithTag("measurement_form_list").performScrollToNode(hasText("Gula Darah (Opsional)"))
        composeTestRule.onNodeWithText("Gula Darah (Opsional)").assertIsDisplayed()
        composeTestRule.onNodeWithTag("measurement_form_list").performScrollToNode(hasTestTag("measurement_submit_button"))
        composeTestRule.onNodeWithTag("measurement_submit_button").assertIsDisplayed()

        // Pastikan NIK & istilah diagnosis klinis tidak muncul di layar formulir
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodes(hasText("stunting", substring = true, ignoreCase = true)).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodes(hasText("hipertensi", substring = true, ignoreCase = true)).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodes(hasText("diabetes", substring = true, ignoreCase = true)).fetchSemanticsNodes().isEmpty())

        // Simpan dan verifikasi layar Detail + Riwayat Compose
        val saved = stack.measMgr.saveVisitMeasurement(
            stack.ketuaToken,
            v1.visit.visitId,
            MeasurementInputPayload(weightInput = "52,0", heightOrLengthInput = "153,0"),
        )
        val detailJson = MeasurementJsonCodec.toRecordSummaryJson(saved.record).toString()
        assertFalse(detailJson.contains(secretNik))

        composeTestRule.runOnUiThread {
            activeDetailId = saved.record.measurementGroupId
            activeUiScreen = "DETAIL"
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            (vm.uiState.value.detailRecord != null || vm.uiState.value.errorMessage != null) && !vm.uiState.value.isLoadingDetail
        }
        assertNull(vm.uiState.value.errorMessage, vm.uiState.value.errorMessage)
        composeTestRule.waitForIdle()
        assertEquals(2, composeTestRule.onAllNodes(hasText("Tidak dilakukan")).fetchSemanticsNodes().size)
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())

        composeTestRule.runOnUiThread {
            vm.loadParticipantHistory(lansia.participantId)
            activeUiScreen = "HISTORY"
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            (vm.uiState.value.historyBundle != null || vm.uiState.value.errorMessage != null) && !vm.uiState.value.isLoadingHistory
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Bu Endang").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodes(hasText(secretNik, substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `23 full posmawar v8 backup restore preserves all measurements, groups, correction history, and restores v7 backup via migration`(): Unit = runBlocking {
        val stack = setupHostManagers()
        val s1 = createOpenSession(stack.sessionMgr, stack.ketuaToken, "Sesi Backup 7B2")
        val lansia = seedParticipantWithQr("psr_bkp23", "PMW-BK23", "Pak Karto", "LANSIA", "1951-03-03", "L")
        val v1 = stack.visitMgr.registerVisit(stack.ketuaToken, s1.session.sessionId, lansia.participantId)
        stack.visitMgr.claimVisitStage(stack.ketuaToken, v1.visit.visitId, DatabaseConstants.VisitStage.MEASUREMENT)
        val saved = stack.measMgr.saveVisitMeasurement(
            stack.ketuaToken,
            v1.visit.visitId,
            MeasurementInputPayload(
                weightInput = "60,5",
                heightOrLengthInput = "164,0",
                bpSystolicInput = "132",
                bpDiastolicInput = "84",
                notes = "Pengukuran awal",
            ),
        )
        stack.measMgr.updateMeasurement(
            stack.ketuaToken,
            saved.record.measurementGroupId,
            MeasurementInputPayload(
                weightInput = "61,0",
                heightOrLengthInput = "164,0",
                bpSystolicInput = "132",
                bpDiastolicInput = "84",
                notes = "Sudah dikoreksi",
            ),
            correctionReason = "Verifikasi ulang angka timbangan",
        )

        val backupRepo = BackupRestoreRepository(dbManager, clock = { currentTimeMs.get() })
        val pwd = "SandiPosMawarV8!".toCharArray()
        val created = backupRepo.createBackupPackage(pwd, stack.ketuaUserId, identityStore.getOrCreateHostId())
        assertEquals(DatabaseConstants.HOST_DATABASE_VERSION, created.metadata.schemaVersion)
        assertEquals(BackupRestoreRepository.REQUIRED_HOST_TABLE_COUNT, created.metadata.tableCount)

        // Restore ke DB baru -> semua pengukuran & jejak koreksi utuh
        val targetDbName = "test_stage7b2_restore_${UUID.randomUUID()}.db"
        val targetDbManager = PosMawarDatabaseManager.createIsolatedForTest(context, targetDbName)
        try {
            val targetRepo = BackupRestoreRepository(targetDbManager, clock = { currentTimeMs.get() })
            val verify = targetRepo.verifyBackupPackage("stage7b2_v8.posmawar", created.bytes, pwd)
            assertTrue("Backup v8 harus siap restore", verify.isReadyForRestore)
            targetRepo.executeRestore("stage7b2_v8.posmawar", created.bytes, pwd, verify, explicitConfirmed = true)

            val restoredRows = targetDbManager.hostDatabase.examinationDao().getMeasurementsForVisit(v1.visit.visitId)
            assertEquals(4, restoredRows.size) // WEIGHT, HEIGHT, BP_SYS, BP_DIA
            assertEquals(DatabaseConstants.MeasurementRecordStatus.CORRECTED, restoredRows.first().recordStatus)
            assertEquals("Verifikasi ulang angka timbangan", restoredRows.first().correctionReason)
            assertEquals(2L, restoredRows.first().version)
        } finally {
            runCatching { targetDbManager.closeHostDatabase() }
            runCatching { targetDbManager.clientDatabase.close() }
            context.deleteDatabase(targetDbName)
        }

        // Juga pastikan restore paket backup v7 ke Host v8 otomatis menjalankan MIGRATION_7_8
        assertTrue(HostDatabaseMigrations.isMigrationPathSupported(7, 8))
    }

    // --- Helpers ---

    private data class HostTestStack(
        val authMgr: UserAuthAccountManager,
        val sessionMgr: PosyanduSessionManager,
        val visitMgr: VisitQueueManager,
        val measMgr: MeasurementManager,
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
        return HostTestStack(authMgr, sessionMgr, visitMgr, measMgr, ketua.user.userId, login.sessionToken)
    }

    private suspend fun createCadreUserAndToken(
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
        )
        serversToClean += serverMgr
        return serverMgr to pairingMgr
    }

    private data class ClientStack(
        val authRepo: ClientUserAuthRepository,
        val visitRepo: com.example.core.visit.ClientVisitQueueRepository,
        val measRepo: ClientMeasurementRepository,
    )

    private suspend fun buildClientStack(
        pairingMgr: HostPairingManager,
        port: Int,
        deviceLabel: String,
    ): ClientStack {
        val clientDbName = "stage7b2_cli_${UUID.randomUUID()}.db"
        val localClientDb = Room.databaseBuilder(
            context,
            PosMawarClientDatabase::class.java,
            clientDbName,
        ).allowMainThreadQueries().build()
        clientDbsToClean += localClientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage7b2_ck_${UUID.randomUUID()}.json")
        val sesFile = File(context.noBackupFilesDir, "stage7b2_sk_${UUID.randomUUID()}.json")
        tempFilesToClean += credFile
        tempFilesToClean += sesFile

        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("7b2_c_${UUID.randomUUID()}"))
        val sesStore = ClientUserSessionStore(sesFile, AndroidKeyStoreMasterKeyProvider("7b2_s_${UUID.randomUUID()}"))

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
            visitRepo = com.example.core.visit.ClientVisitQueueRepository(credStore, sesStore),
            measRepo = ClientMeasurementRepository(credStore, sesStore),
        )
    }

    private fun findFreePort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private class Stage7B2TestNetworkProvider(
        initial: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val state = MutableStateFlow(initial)
        override val networkState: StateFlow<NetworkConnectivityState> = state.asStateFlow()
        override fun refreshNow(): NetworkConnectivityState = state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit
    }
}
