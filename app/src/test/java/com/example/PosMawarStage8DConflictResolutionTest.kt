package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.ClientUserAuthRepository
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRbacEngine
import com.example.core.auth.PosMawarRoleCatalog
import com.example.core.auth.RemoteCallOutcome
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserSessionValidationOutcome
import com.example.core.backup.AndroidKeyStoreMasterKeyProvider
import com.example.core.backup.BackupVerificationStatus
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.HostServerStartResult
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.hostserver.LocalNetworkStateProvider
import com.example.core.hostserver.NetworkConnectivityState
import com.example.core.model.DeviceMode
import com.example.core.model.ParticipantCategory
import com.example.core.pairing.ClientPairingRepository
import com.example.core.pairing.ClientPairingStepOutcome
import com.example.core.pairing.ClientSecureCredentialStore
import com.example.core.pairing.HostCertificateManager
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.HostPairingVaultStore
import com.example.core.session.CreateSessionRequest
import com.example.core.session.PosyanduSessionManager
import com.example.core.sync.ClientChangeApplier
import com.example.core.sync.ClientConflictReconciliationService
import com.example.core.sync.ConflictPolicyRegistry
import com.example.core.sync.ConflictQueryOutcome
import com.example.core.sync.ConflictTransportOutcome
import com.example.core.sync.DefaultConnectionMonitor
import com.example.core.sync.DefaultInboundSyncResultRepository
import com.example.core.sync.DefaultMutationStatusManager
import com.example.core.sync.DefaultSyncPolicyRegistry
import com.example.core.sync.DefaultSyncQueueRepository
import com.example.core.sync.DefaultSyncResultRepository
import com.example.core.sync.HostChangeJournalRecorder
import com.example.core.sync.HostConflictDetector
import com.example.core.sync.HostConflictResolutionService
import com.example.core.sync.HostInboundSyncService
import com.example.core.sync.HostOutboundMutationService
import com.example.core.sync.InboundSyncProtocolConstants
import com.example.core.sync.InboundSyncService
import com.example.core.sync.MutationBatchBuilder
import com.example.core.sync.MutationPayloadProtector
import com.example.core.sync.MutationResponseHandler
import com.example.core.sync.OutboundMutationWireItem
import com.example.core.sync.OutboundSyncService
import com.example.core.sync.PinnedHttpsConflictSyncRepository
import com.example.core.sync.PinnedHttpsHostConnectivityChecker
import com.example.core.sync.PinnedHttpsInboundSyncRepository
import com.example.core.sync.PinnedHttpsMutationUploadRepository
import com.example.core.sync.ResolveConflictRequest
import com.example.core.sync.RoomMutationStore
import com.example.core.sync.SyncEnqueueOutcome
import com.example.core.sync.SyncEnqueueRequest
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.client.ClientDatabaseMigrations
import com.example.data.local.client.PosMawarClientDatabase
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.HostDatabaseMigrations
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.data.repository.BackupRestoreRepository
import com.example.data.repository.ParticipantRepository
import com.example.ui.screens.ConflictDetailScreen
import com.example.ui.screens.ConflictListScreen
import com.example.ui.theme.PosMawarTheme
import com.example.ui.viewmodel.ConflictResolutionViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class PosMawarStage8DConflictResolutionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var hostDbName: String
    private lateinit var dbManager: PosMawarDatabaseManager
    private lateinit var identityStore: HostIdentityStore
    private lateinit var tlsFile: File
    private lateinit var hostVaultFile: File
    private lateinit var sharedHostTlsMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var sharedHostVaultMasterKey: AndroidKeyStoreMasterKeyProvider
    private lateinit var currentTimeMs: AtomicLong
    private lateinit var networkProvider: MutableTestNetworkProvider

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

        hostDbName = "test_stage8d_host_${UUID.randomUUID()}.db"
        dbManager = PosMawarDatabaseManager.createIsolatedForTest(
            context = context,
            hostDatabaseName = hostDbName,
        )
        identityStore = HostIdentityStore(context)
        tlsFile = File(context.noBackupFilesDir, "stage8d_tls_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        hostVaultFile = File(context.noBackupFilesDir, "stage8d_hv_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        sharedHostTlsMasterKey = AndroidKeyStoreMasterKeyProvider("stage8d_tls_${UUID.randomUUID()}")
        sharedHostVaultMasterKey = AndroidKeyStoreMasterKeyProvider("stage8d_hv_${UUID.randomUUID()}")
        currentTimeMs = AtomicLong(1_810_000_000_000L)

        networkProvider = MutableTestNetworkProvider(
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
        tempFilesToClean.forEach { runCatching { it.delete() } }
        tempFilesToClean.clear()
    }

    // -----------------------------------------------------------------------------------------
    // 1. SCHEMA, MIGRASI NON-DESTRUKTIF v13->v14 & CLIENT v3->v4, RBAC SEEDING, BACKUP/RESTORE
    // -----------------------------------------------------------------------------------------

    @Test
    fun `01 migrasi Host v13 ke v14 dan Client v3 ke v4 non-destruktif dengan 40 tabel Host 8 tabel Client dan 7 izin konflik`(): Unit = runBlocking {
        assertEquals(14, DatabaseConstants.HOST_DATABASE_VERSION)
        assertEquals(4, DatabaseConstants.CLIENT_DATABASE_VERSION)
        assertTrue(HostDatabaseMigrations.isMigrationPathSupported(1, 14))
        assertTrue(HostDatabaseMigrations.isMigrationPathSupported(13, 14))

        // Uji database Host fresh v14 memiliki 40 tabel dan seeding RBAC Tahap 8D akurat
        val hostDb = dbManager.hostDatabase
        val hostTables = mutableSetOf<String>()
        hostDb.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'room_%' AND name != 'android_metadata'",
        ).use { c ->
            while (c.moveToNext()) {
                hostTables += c.getString(0)
            }
        }
        assertEquals(40, hostTables.size)
        assertTrue("conflict_records" in hostTables)
        assertTrue("conflict_field_details" in hostTables)
        assertTrue("conflict_resolution_history" in hostTables)

        val ketuaPerms = hostDb.managementDao().getAllowedPermissionsForRole(PosMawarRoleCatalog.ROLE_KETUA_POSYANDU)
            .map { it.permissionCode }.toSet()
        val adminPerms = hostDb.managementDao().getAllowedPermissionsForRole(PosMawarRoleCatalog.ROLE_ADMIN)
            .map { it.permissionCode }.toSet()
        val kaderPerms = hostDb.managementDao().getAllowedPermissionsForRole(PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN)
            .map { it.permissionCode }.toSet()

        assertTrue(PosMawarPermission.CONFLICTS_VIEW.code in ketuaPerms)
        assertTrue(PosMawarPermission.CONFLICTS_RESOLVE_CLINICAL.code in ketuaPerms)
        assertTrue(PosMawarPermission.CONFLICTS_RESOLVE_REFERRAL.code in ketuaPerms)

        assertTrue(PosMawarPermission.CONFLICTS_RESOLVE.code in adminPerms)
        assertTrue(PosMawarPermission.CONFLICTS_ACCEPT_CLIENT.code in adminPerms)
        assertTrue(PosMawarPermission.CONFLICTS_CREATE_CORRECTION.code in adminPerms)
        assertFalse(PosMawarPermission.CONFLICTS_RESOLVE_CLINICAL.code in adminPerms)
        assertFalse(PosMawarPermission.CONFLICTS_RESOLVE_REFERRAL.code in adminPerms)

        assertTrue(PosMawarPermission.CONFLICTS_VIEW.code in kaderPerms)
        assertFalse(PosMawarPermission.CONFLICTS_RESOLVE.code in kaderPerms)
        assertFalse(PosMawarPermission.CONFLICTS_RESOLVE_CLINICAL.code in kaderPerms)

        // Uji migrasi Client v1 -> v2 -> v3 -> v4 mempertahankan data antrean lama + menambah client_conflict_summaries
        val clientMigName = "test_mig_client_v4_${UUID.randomUUID()}.db"
        val v1Helper = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(clientMigName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_cached_families` (`family_id` TEXT NOT NULL, `head_of_family_name` TEXT NOT NULL, `address` TEXT NOT NULL, `rw` TEXT NOT NULL, `version` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `synced_at` INTEGER NOT NULL, PRIMARY KEY(`family_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_families_head_of_family_name` ON `client_cached_families` (`head_of_family_name`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_families_is_deleted` ON `client_cached_families` (`is_deleted`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_cached_participants` (`participant_id` TEXT NOT NULL, `family_id` TEXT, `participant_code` TEXT NOT NULL, `full_name` TEXT NOT NULL, `normalized_name` TEXT NOT NULL, `birth_date` TEXT NOT NULL, `primary_category` TEXT NOT NULL, `address` TEXT NOT NULL, `primary_contact` TEXT, `qr_token` TEXT, `version` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `synced_at` INTEGER NOT NULL, PRIMARY KEY(`participant_id`))")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_client_cached_participants_participant_code` ON `client_cached_participants` (`participant_code`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_participants_family_id` ON `client_cached_participants` (`family_id`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_participants_primary_category_is_deleted` ON `client_cached_participants` (`primary_category`, `is_deleted`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_participants_normalized_name` ON `client_cached_participants` (`normalized_name`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_cached_sessions` (`session_id` TEXT NOT NULL, `session_code` TEXT NOT NULL, `session_date` TEXT NOT NULL, `title` TEXT NOT NULL, `status` TEXT NOT NULL, `version` INTEGER NOT NULL, `is_deleted` INTEGER NOT NULL, `synced_at` INTEGER NOT NULL, PRIMARY KEY(`session_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_sessions_session_date` ON `client_cached_sessions` (`session_date`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_cached_sessions_is_deleted` ON `client_cached_sessions` (`is_deleted`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_pending_mutations` (`mutation_id` TEXT NOT NULL, `entity_type` TEXT NOT NULL, `entity_id` TEXT NOT NULL, `operation_type` TEXT NOT NULL, `base_version` INTEGER NOT NULL, `payload_json` TEXT NOT NULL, `idempotency_key` TEXT NOT NULL, `actor_user_id` TEXT, `status` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`mutation_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_pending_mutations_status` ON `client_pending_mutations` (`status`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_pending_mutations_entity_type_entity_id` ON `client_pending_mutations` (`entity_type`, `entity_id`)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_client_pending_mutations_idempotency_key` ON `client_pending_mutations` (`idempotency_key`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_sync_logs` (`log_id` TEXT NOT NULL, `mutation_id` TEXT, `outcome` TEXT NOT NULL, `message` TEXT NOT NULL, `logged_at` INTEGER NOT NULL, PRIMARY KEY(`log_id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_sync_logs_logged_at` ON `client_sync_logs` (`logged_at`)")

                        db.execSQL("CREATE TABLE IF NOT EXISTS `client_device_state` (`state_id` TEXT NOT NULL, `paired_host_device_id` TEXT, `paired_host_ip` TEXT, `paired_host_port` INTEGER, `last_sync_epoch_ms` INTEGER, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`state_id`))")
                        db.execSQL("INSERT INTO `client_device_state` VALUES ('singleton_client_state', 'dev_1', '127.0.0.1', 8443, 100, 100)")
                        db.execSQL("INSERT INTO `client_pending_mutations` VALUES ('mut_keep_v2','PARTICIPANT','psr_1','OFFLINE_PARTICIPANT_DRAFT',1,'{}','idem_keep','usr_1','PENDING',0,100,100)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            )
            .build()
            .let { FrameworkSQLiteOpenHelperFactory().create(it) }
        v1Helper.writableDatabase.close()
        v1Helper.close()

        val v2Helper = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(clientMigName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        ClientDatabaseMigrations.MIGRATION_1_2.migrate(db)
                    }
                },
            )
            .build()
            .let { FrameworkSQLiteOpenHelperFactory().create(it) }
        v2Helper.writableDatabase.close()
        v2Helper.close()

        val clientV4Db = PosMawarClientDatabase.build(context, clientMigName)
        clientDbsToClean += clientV4Db to clientMigName
        assertEquals(4, clientV4Db.openHelper.readableDatabase.version)
        val clientTables = mutableSetOf<String>()
        clientV4Db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'room_%' AND name != 'android_metadata'",
        ).use { c ->
            while (c.moveToNext()) {
                clientTables += c.getString(0)
            }
        }
        assertEquals(8, clientTables.size)
        assertTrue("client_conflict_summaries" in clientTables)
        assertNotNull(clientV4Db.clientLocalDao().getMutationById("mut_keep_v2"))

        // Uji backup/restore .posmawar mendukung 40 tabel termasuk conflict_records
        val detector = HostConflictDetector(clock = { currentTimeMs.get() })
        val userMgr = UserAuthAccountManager(dbManager, { identityStore.getOrCreateHostId() }, clock = { currentTimeMs.get() })
        val ketua = userMgr.bootstrapInitialKetua("ketua_bk", "Ibu Ketua", "739152")
        detector.recordDomainConflict(
            db = hostDb,
            entityType = "PARTICIPANT",
            entityId = "psr_bk_1",
            entityDisplayLabel = "PM-BK • Peserta Backup",
            operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
            conflictType = DatabaseConstants.ConflictType.VERSION_CONFLICT,
            clientBaseVersion = 1L,
            currentHostVersion = 2L,
            safeSummary = "Uji backup konflik Tahap 8D",
            reasonCode = "VERSION_CONFLICT",
            sourceUserId = ketua.user.userId,
        )
        val backupRepo = BackupRestoreRepository(
            databaseController = dbManager,
            clock = { currentTimeMs.get() },
        )
        val backupRes = backupRepo.createBackupPackage(
            password = "RahasiaPosmawar8D!".toCharArray(),
            actorUserId = ketua.user.userId,
        )
        assertTrue(backupRes.verifiedBeforeReturn)
        assertEquals(40, backupRes.metadata.tableCount)
        val verificationReport = backupRepo.verifyBackupPackage(
            fileName = backupRes.defaultFileName,
            rawBytes = backupRes.bytes,
            password = "RahasiaPosmawar8D!".toCharArray(),
        )
        assertEquals(BackupVerificationStatus.VERIFIED, verificationReport.status)
        assertEquals(40, verificationReport.actualTableCount)
        assertEquals(1, hostDb.conflictDao().countUnresolvedConflicts())
    }

    // -----------------------------------------------------------------------------------------
    // 2. FIELD DIFFING: DISJOINT AUTO-MERGE AMAN VS COLLIDING FIELD VS LOCKSTEP GROUP
    // -----------------------------------------------------------------------------------------

    @Test
    fun `02 perubahan kolom terpisah aman di-auto-merge sementara benturan kolom atau lockstep group menghasilkan FIELD_CONFLICT`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = partRepo.createFamily(
            headOfFamilyName = "Bapak Adi",
            address = "Jl. Melati No. 1",
            rt = "01",
            rw = "RW 04",
            village = "Kelurahan Manyaran",
            notes = "Catatan awal",
            actorUserId = env.ketuaUserId,
        )
        val part = partRepo.registerParticipant(
            fullName = "Ananda Sinta",
            gender = "P",
            birthDate = "2023-05-01",
            category = ParticipantCategory.BALITA,
            address = "Jl. Melati No. 1",
            familyId = fam.familyId,
            guardianName = "Ibu Sari",
            guardianRelationship = "IBU",
            registrationNote = "Catatan daftar v1",
            actorUserId = env.ketuaUserId,
        )
        // Rekam snapshot v1 ke host_change_journal sebagai base pembanding
        val hostPartV1 = dbManager.hostDatabase.identityDao().getActiveParticipantById(part.participantId)!!
        val hostFamV1 = dbManager.hostDatabase.identityDao().getActiveFamilyById(fam.familyId)!!
        HostChangeJournalRecorder.recordParticipantChange(
            db = dbManager.hostDatabase,
            participant = hostPartV1,
            operation = DatabaseConstants.InboundChangeOperation.INSERT,
            actorUserId = env.ketuaUserId,
            originDeviceId = null,
            changedAt = currentTimeMs.get(),
        )
        HostChangeJournalRecorder.recordFamilyChange(
            db = dbManager.hostDatabase,
            family = hostFamV1,
            operation = DatabaseConstants.InboundChangeOperation.INSERT,
            actorUserId = env.ketuaUserId,
            originDeviceId = null,
            changedAt = currentTimeMs.get(),
        )

        // A. Host ubah 'address' peserta menjadi v2; Client (baseVersion=1) hanya ubah 'registrationNote' -> AUTO_MERGE_SAFE!
        val hostPartV2 = hostPartV1.copy(
            address = "Jl. Melati Baru No. 9",
            updatedAt = currentTimeMs.incrementAndGet(),
            updatedByUserId = env.ketuaUserId,
            version = 2L,
        )
        dbManager.hostDatabase.identityDao().updateParticipantSafe(hostPartV2)
        HostChangeJournalRecorder.recordParticipantChange(
            db = dbManager.hostDatabase,
            participant = hostPartV2,
            operation = DatabaseConstants.InboundChangeOperation.UPDATE,
            actorUserId = env.ketuaUserId,
            originDeviceId = null,
            changedAt = currentTimeMs.get(),
        )

        val enqDisjoint = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                entityId = part.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("registrationNote", "Update jadwal timbang dari Client")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued

        val syncRes1 = env.outboundSyncService.uploadPendingMutations()
        assertEquals(1, syncRes1.acceptedCount)
        assertEquals(0, syncRes1.conflictCount)

        val mergedHostPart = dbManager.hostDatabase.identityDao().getActiveParticipantById(part.participantId)!!
        assertEquals(3L, mergedHostPart.version)
        assertEquals("Jl. Melati Baru No. 9", mergedHostPart.address)
        assertEquals("Update jadwal timbang dari Client", mergedHostPart.registrationNote)

        val autoMergedRecord = dbManager.hostDatabase.conflictDao().findLatestConflictByMutationId(enqDisjoint.mutationId)
        assertNotNull(autoMergedRecord)
        assertEquals(DatabaseConstants.ConflictStatus.AUTO_MERGED, autoMergedRecord!!.conflictStatus)
        assertEquals(DatabaseConstants.ConflictResolutionStrategy.AUTO_MERGE_SAFE, autoMergedRecord.resolutionStrategy)

        // B. Lockstep group addressGroup pada Family: Host ubah 'address' (v2), Client ubah 'rt' (baseVersion=1) -> FIELD_CONFLICT!
        val hostFamV2 = hostFamV1.copy(
            address = "Jl. Kenanga No. 12",
            updatedAt = currentTimeMs.incrementAndGet(),
            updatedByUserId = env.ketuaUserId,
            version = 2L,
        )
        dbManager.hostDatabase.identityDao().updateFamilySafe(hostFamV2)
        HostChangeJournalRecorder.recordFamilyChange(
            db = dbManager.hostDatabase,
            family = hostFamV2,
            operation = DatabaseConstants.InboundChangeOperation.UPDATE,
            actorUserId = env.ketuaUserId,
            originDeviceId = null,
            changedAt = currentTimeMs.get(),
        )

        val enqLockstep = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DatabaseConstants.InboundSyncEntityType.FAMILY,
                entityId = fam.familyId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("rt", "05")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued

        val syncRes2 = env.outboundSyncService.uploadPendingMutations()
        assertEquals(1, syncRes2.conflictCount)

        val lockstepConflict = dbManager.hostDatabase.conflictDao().findLatestConflictByMutationId(enqLockstep.mutationId)!!
        assertEquals(DatabaseConstants.ConflictType.FIELD_CONFLICT, lockstepConflict.conflictType)
        assertEquals(DatabaseConstants.ConflictStatus.OPEN, lockstepConflict.conflictStatus)

        val fields = dbManager.hostDatabase.conflictDao().getFieldDetailsForConflict(lockstepConflict.conflictId)
        assertTrue(fields.any { it.fieldName == "address" && it.fieldStatus == DatabaseConstants.ConflictFieldStatus.CONFLICTING })
        assertTrue(fields.any { it.fieldName == "rt" && it.fieldStatus == DatabaseConstants.ConflictFieldStatus.CONFLICTING })

        // Lockstep split manual resolution harus diblokir (address=HOST, rt=CLIENT)
        val splitTry = env.conflictResolutionService.resolveConflict(
            userSessionToken = env.ketuaSessionToken,
            conflictId = lockstepConflict.conflictId,
            request = ResolveConflictRequest(
                strategy = DatabaseConstants.ConflictResolutionStrategy.MANUAL_RESOLUTION,
                resolutionNote = "Coba belah addressGroup",
                manualFieldChoices = mapOf("address" to "HOST", "rt" to "CLIENT"),
            ),
        )
        assertTrue(splitTry is ConflictQueryOutcome.Failed)
        assertEquals("LOCKSTEP_GROUP_SPLIT_FORBIDDEN", (splitTry as ConflictQueryOutcome.Failed).errorCode)

        // Memilih paket addressGroup utuh dari CLIENT berhasil menyelesaikan konflik
        val validManual = env.conflictResolutionService.resolveConflict(
            userSessionToken = env.ketuaSessionToken,
            conflictId = lockstepConflict.conflictId,
            request = ResolveConflictRequest(
                strategy = DatabaseConstants.ConflictResolutionStrategy.MANUAL_RESOLUTION,
                resolutionNote = "Pilih paket alamat terbaru dari kader lapangan",
                manualFieldChoices = mapOf("address" to "CLIENT", "rt" to "CLIENT", "rw" to "CLIENT", "village" to "CLIENT"),
            ),
        )
        assertTrue(validManual is ConflictQueryOutcome.Success)
        assertEquals(DatabaseConstants.ConflictStatus.RESOLVED, (validManual as ConflictQueryOutcome.Success).data.conflictStatus)
    }

    // -----------------------------------------------------------------------------------------
    // 3. SELURUH 8 JENIS KONFLIK, DEDUP MUTASI BERULANG & RECOVERY IN-FLIGHT SYNCING
    // -----------------------------------------------------------------------------------------

    @Test
    fun `03 deteksi lengkap 8 jenis konflik deduplikasi upload berulang serta pemulihan status SYNCING terputus`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val sessionMgr = PosyanduSessionManager(dbManager, env.userAuthManager, clock = { currentTimeMs.get() })

        val fam = partRepo.createFamily("Bapak Budi", "Jl. Mawar 1", actorUserId = env.ketuaUserId)
        val pVer = partRepo.registerParticipant(
            fullName = "Peserta Versi",
            gender = "L",
            birthDate = "2022-01-01",
            category = ParticipantCategory.BALITA,
            address = "Jl. Mawar 1",
            familyId = fam.familyId,
            actorUserId = env.ketuaUserId,
        )
        // Naikkan versi di Host tanpa change journal -> memicu VERSION_CONFLICT fallback
        val pVerEntity = dbManager.hostDatabase.identityDao().getActiveParticipantById(pVer.participantId)!!
        dbManager.hostDatabase.identityDao().updateParticipantSafe(pVerEntity.copy(version = 3L, address = "Jl. Host v3"))

        // 1) VERSION_CONFLICT + Deduplikasi upload ulang (baseVersion=2L belum punya snapshot di journal -> fallback VERSION_CONFLICT)
        val enqVer = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                entityId = pVer.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 2L,
                payloadJson = JSONObject().put("address", "Jl. Client v2").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued
        val r1 = env.outboundSyncService.uploadPendingMutations()
        assertEquals(1, r1.conflictCount)
        val verConflict = dbManager.hostDatabase.conflictDao().findLatestConflictByMutationId(enqVer.mutationId)!!
        assertEquals(DatabaseConstants.ConflictType.VERSION_CONFLICT, verConflict.conflictType)

        // Upload batch ulang secara langsung dengan mutationId yang sama -> tidak boleh membuat baris conflict_records ganda!
        val decryptedPayload = env.queueRepository.decryptOwnedPayload(enqVer.mutationId).getOrThrow()
        val reuploadOutcome = env.hostOutboundService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = com.example.core.sync.OutboundMutationBatchRequest(
                batchId = "reupload_${UUID.randomUUID()}",
                clientDeviceId = env.clientDeviceId,
                sentAtClient = currentTimeMs.get(),
                mutations = listOf(
                    OutboundMutationWireItem(
                        mutationId = enqVer.mutationId,
                        idempotencyKey = enqVer.idempotencyKey,
                        sequenceNumber = enqVer.sequenceNumber,
                        entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                        entityId = pVer.participantId,
                        operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                        baseVersion = 2L,
                        payloadVersion = 1,
                        actorUserId = env.ketuaUserId,
                        createdAtClient = currentTimeMs.get(),
                        payload = JSONObject(decryptedPayload),
                    ),
                ),
            ),
        )
        assertTrue(reuploadOutcome is com.example.core.sync.BatchHostOutcome.Processed)
        val allByMut = dbManager.hostDatabase.conflictDao().findConflictsByMutationIds(listOf(enqVer.mutationId))
        assertEquals("Upload berulang tidak boleh menggandakan conflict_records", 1, allByMut.size)

        // Client conflict summary & flag has_pending_conflict harus tercatat
        assertNotNull(env.clientDb.clientLocalDao().getConflictSummaryByMutationId(enqVer.mutationId))

        // 2) UPDATE_DELETE_CONFLICT (peserta sudah diarsipkan di Host)
        val pDel = partRepo.registerParticipant(
            fullName = "Peserta Arsip",
            gender = "P",
            birthDate = "2022-02-02",
            category = ParticipantCategory.BALITA,
            address = "Jl. Mawar 2",
            familyId = fam.familyId,
            actorUserId = env.ketuaUserId,
        )
        dbManager.hostDatabase.identityDao().softDeleteParticipant(
            participantId = pDel.participantId,
            deletedAt = currentTimeMs.get(),
            deletedByUserId = env.ketuaUserId,
            updatedAt = currentTimeMs.get(),
        )
        val enqDel = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                entityId = pDel.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().put("registrationNote", "Edit sesudah arsip").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued
        env.outboundSyncService.uploadPendingMutations()
        assertEquals(
            DatabaseConstants.ConflictType.UPDATE_DELETE_CONFLICT,
            dbManager.hostDatabase.conflictDao().findLatestConflictByMutationId(enqDel.mutationId)!!.conflictType,
        )

        // 3) DEPENDENCY_CONFLICT (sessionId tidak ada di Host)
        val enqDep = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_dep_1",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("sessionId", "ses_tidak_ada")
                    put("title", "Catatan Sesi Hilang")
                    put("note", "Isi catatan")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued
        env.outboundSyncService.uploadPendingMutations()
        assertEquals(
            DatabaseConstants.ConflictType.DEPENDENCY_CONFLICT,
            dbManager.hostDatabase.conflictDao().findLatestConflictByMutationId(enqDep.mutationId)!!.conflictType,
        )

        // 4) DOMAIN_RULE_CONFLICT (sesi dibatalkan)
        val sesCancelled = sessionMgr.createSession(
            env.ketuaSessionToken,
            CreateSessionRequest(title = "Sesi Batal 8D", sessionDate = "2026-12-17", locationName = "Balai RW 04"),
        )
        sessionMgr.cancelSession(env.ketuaSessionToken, sesCancelled.session.sessionId, "Hujan deras")
        val enqCancelled = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_cancel_1",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("sessionId", sesCancelled.session.sessionId)
                    put("title", "Catatan Sesi Batal")
                    put("note", "Draf saat offline")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued
        env.outboundSyncService.uploadPendingMutations()
        assertEquals(
            DatabaseConstants.ConflictType.DOMAIN_RULE_CONFLICT,
            dbManager.hostDatabase.conflictDao().findLatestConflictByMutationId(enqCancelled.mutationId)!!.conflictType,
        )

        // 5) HISTORICAL_DATA_CONFLICT (sesi sudah ditutup)
        val sesClosed = sessionMgr.createSession(
            env.ketuaSessionToken,
            CreateSessionRequest(title = "Sesi Tutup 8D", sessionDate = "2026-12-16", locationName = "Balai RW 04"),
        )
        sessionMgr.openSession(env.ketuaSessionToken, sesClosed.session.sessionId)
        sessionMgr.closeSession(env.ketuaSessionToken, sesClosed.session.sessionId, "Selesai rapi")
        val enqClosed = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DefaultSyncPolicyRegistry.ENTITY_OPERATIONAL_NOTE,
                entityId = "note_closed_1",
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_DRAFT_NOTE,
                baseVersion = 1L,
                payloadJson = JSONObject().apply {
                    put("sessionId", sesClosed.session.sessionId)
                    put("title", "Susulan Sesi Tutup")
                    put("note", "Catatan susulan")
                }.toString(),
            ),
        ) as SyncEnqueueOutcome.Queued
        env.outboundSyncService.uploadPendingMutations()
        assertEquals(
            DatabaseConstants.ConflictType.HISTORICAL_DATA_CONFLICT,
            dbManager.hostDatabase.conflictDao().findLatestConflictByMutationId(enqClosed.mutationId)!!.conflictType,
        )

        // 6) PERMISSION_CONFLICT (izin Kader dicabut live sebelum upload mutasi tertunda)
        val kaderUser = env.userAuthManager.createUser(
            actorSessionToken = env.ketuaSessionToken,
            username = "kader_pencabut",
            fullName = "Kader Dicabut",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_KADER_PENDAFTARAN,
            initialPin = "482913",
        )
        val clientAuth = ClientUserAuthRepository(env.credentialStore, env.userSessionStore)
        val kaderLogin = clientAuth.login("kader_pencabut", "482913") as RemoteCallOutcome.Success
        val enqPerm = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                entityId = pVer.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().put("registrationNote", "Diubah saat offline").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued
        // Ketua mencabut izin participants.edit milik kader tsb
        env.userAuthManager.setUserPermissionOverride(
            actorSessionToken = env.ketuaSessionToken,
            targetUserId = kaderUser.user.userId,
            permissionCode = PosMawarPermission.PARTICIPANTS_EDIT.code,
            effect = PosMawarRbacEngine.EFFECT_DENY,
        )
        env.outboundSyncService.uploadPendingMutations()
        val permConflict = dbManager.hostDatabase.conflictDao().findLatestConflictByMutationId(enqPerm.mutationId)
        assertNotNull(permConflict)
        assertEquals(DatabaseConstants.ConflictType.PERMISSION_CONFLICT, permConflict!!.conflictType)
        assertEquals(DatabaseConstants.ConflictStatus.REJECTED, permConflict.conflictStatus)

        // 7) DELETE_UPDATE_CONFLICT (via domain conflict recorder) + verifikasi pemulihan SYNCING -> CONFLICT
        val delUpd = HostConflictDetector { currentTimeMs.get() }.recordDomainConflict(
            db = dbManager.hostDatabase,
            entityType = DatabaseConstants.InboundSyncEntityType.FAMILY,
            entityId = fam.familyId,
            entityDisplayLabel = fam.headOfFamilyName,
            operationType = "HOST_ARCHIVE_VS_CLIENT_EDIT",
            conflictType = DatabaseConstants.ConflictType.DELETE_UPDATE_CONFLICT,
            clientBaseVersion = 1L,
            currentHostVersion = 2L,
            safeSummary = "Arsip di satu perangkat berbenturan dengan ubah di perangkat lain.",
            reasonCode = DatabaseConstants.ConflictType.DELETE_UPDATE_CONFLICT,
            sourceUserId = env.ketuaUserId,
        )
        assertEquals(DatabaseConstants.ConflictType.DELETE_UPDATE_CONFLICT, delUpd.conflictType)

        // Login kembali sebagai Ketua untuk menguji pemulihan mutasi SYNCING yang terputus
        clientAuth.login("ketua_stage8d", "739152")
        val enqStuck = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                entityId = pVer.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 2L,
                payloadJson = JSONObject().put("registrationNote", "Simulasi putus saat SYNCING").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued
        // Host sudah memproses konflik ini, namun Client mengira statusnya masih SYNCING karena jaringan putus saat respons
        val stuckPayload = env.queueRepository.decryptOwnedPayload(enqStuck.mutationId).getOrThrow()
        env.hostOutboundService.processBatch(
            authenticatedDeviceId = env.clientDeviceId,
            userSessionToken = env.ketuaSessionToken,
            request = com.example.core.sync.OutboundMutationBatchRequest(
                batchId = "stuck_${UUID.randomUUID()}",
                clientDeviceId = env.clientDeviceId,
                sentAtClient = currentTimeMs.get(),
                mutations = listOf(
                    OutboundMutationWireItem(
                        mutationId = enqStuck.mutationId,
                        idempotencyKey = enqStuck.idempotencyKey,
                        sequenceNumber = enqStuck.sequenceNumber,
                        entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                        entityId = pVer.participantId,
                        operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                        baseVersion = 2L,
                        payloadVersion = 1,
                        actorUserId = env.ketuaUserId,
                        createdAtClient = currentTimeMs.get(),
                        payload = JSONObject(stuckPayload),
                    ),
                ),
            ),
        )
        val rawStuck = env.clientDb.clientLocalDao().getMutationById(enqStuck.mutationId)!!
        env.clientDb.clientLocalDao().updatePendingMutation(
            rawStuck.copy(status = DatabaseConstants.ClientMutationStatus.SYNCING),
        )
        env.outboundSyncService.uploadPendingMutations()
        val recoveredMut = env.clientDb.clientLocalDao().getMutationById(enqStuck.mutationId)!!
        assertEquals(DatabaseConstants.ClientMutationStatus.CONFLICT, recoveredMut.status)
        assertNotNull(env.clientDb.clientLocalDao().getConflictSummaryByMutationId(enqStuck.mutationId))
        assertNotNull(kaderLogin.data.sessionToken)
    }

    // -----------------------------------------------------------------------------------------
    // 4. STRATEGI RESOLUSI, PROTEKSI KLINIS/HISTORIS, CONCURRENT GUARD & RBAC HTTPS ENDPOINT
    // -----------------------------------------------------------------------------------------

    @Test
    fun `04 seluruh strategi resolusi koreksi resmi data klinis proteksi RBAC HTTPS pinning dan rekonsiliasi Client`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val sessionMgr = PosyanduSessionManager(dbManager, env.userAuthManager, clock = { currentTimeMs.get() })

        val fam = partRepo.createFamily("Bapak Joko", "Jl. Anggrek 3", familyCardNumber = "3374010101018888", actorUserId = env.ketuaUserId)
        val participant = partRepo.registerParticipant(
            fullName = "Balita Dani",
            gender = "L",
            birthDate = "2023-03-10",
            category = ParticipantCategory.BALITA,
            address = "Jl. Anggrek 3",
            familyId = fam.familyId,
            nik = "3374011003230009",
            actorUserId = env.ketuaUserId,
        )
        val session = sessionMgr.createSession(
            env.ketuaSessionToken,
            CreateSessionRequest(title = "Posyandu Klinis 8D", sessionDate = "2026-12-17", locationName = "Balai RW 04"),
        )
        sessionMgr.openSession(env.ketuaSessionToken, session.session.sessionId)
        val visitId = "vis_8d_1"
        val now = currentTimeMs.get()
        dbManager.hostDatabase.activityDao().insertVisitRaw(
            VisitEntity(
                visitId = visitId,
                sessionId = session.session.sessionId,
                participantId = participant.participantId,
                categoryAtVisit = ParticipantCategory.BALITA.name,
                queueNumber = 1,
                visitStatus = DatabaseConstants.VisitStatus.IN_PROGRESS,
                arrivedAt = now,
                registeredAt = now,
                registeredByUserId = env.ketuaUserId,
                createdAt = now,
                updatedAt = now,
                createdByUserId = env.ketuaUserId,
                updatedByUserId = env.ketuaUserId,
                version = 1L,
            ),
        )
        val measId = "meas_8d_1"
        dbManager.hostDatabase.examinationDao().insertMeasurement(
            MeasurementEntity(
                measurementId = measId,
                visitId = visitId,
                participantId = participant.participantId,
                measurementType = "WEIGHT_KG",
                valueNumeric = 11.4,
                unit = "kg",
                recordedAt = now,
                recordedByUserId = env.ketuaUserId,
                createdAt = now,
                updatedAt = now,
                createdByUserId = env.ketuaUserId,
                updatedByUserId = env.ketuaUserId,
                version = 1L,
                sessionId = session.session.sessionId,
                measuredAt = now,
                notes = "Timbangan awal",
            ),
        )

        val detector = HostConflictDetector(clock = { currentTimeMs.get() })
        // Konflik Klinis (MEASUREMENT)
        val clinicalConflict = detector.recordDomainConflict(
            db = dbManager.hostDatabase,
            entityType = "MEASUREMENT",
            entityId = measId,
            entityDisplayLabel = "Berat Badan Balita Dani",
            operationType = "CLINICAL_MEASUREMENT_CONFLICT",
            conflictType = DatabaseConstants.ConflictType.HISTORICAL_DATA_CONFLICT,
            clientBaseVersion = 1L,
            currentHostVersion = 1L,
            safeSummary = "Perbedaan pembacaan berat badan; nilai klinis asli tidak boleh ditimpa.",
            reasonCode = "HISTORICAL_CLINICAL_PROTECTION",
            baseSnapshot = JSONObject().put("valueNumeric", 11.4),
            hostSnapshot = JSONObject().put("valueNumeric", 11.4).put("measurementType", "WEIGHT_KG"),
            clientSnapshot = JSONObject().put("valueNumeric", 11.8).put("measurementType", "WEIGHT_KG"),
            sourceUserId = env.ketuaUserId,
        )

        // Tidak boleh memakai ACCEPT_CLIENT_CHANGE / AUTO_MERGE_SAFE / MANUAL_RESOLUTION pada data klinis
        val policyBlocked = env.conflictResolutionService.resolveConflict(
            userSessionToken = env.ketuaSessionToken,
            conflictId = clinicalConflict.conflictId,
            request = ResolveConflictRequest(
                strategy = DatabaseConstants.ConflictResolutionStrategy.ACCEPT_CLIENT_CHANGE,
                resolutionNote = "Coba timpa langsung",
            ),
        )
        assertTrue(policyBlocked is ConflictQueryOutcome.Failed)
        assertEquals("RESOLUTION_POLICY_BLOCKED", (policyBlocked as ConflictQueryOutcome.Failed).errorCode)

        // ADMIN tidak boleh menyelesaikan konflik klinis (harus Ketua Posyandu -> 403 PERMISSION_DENIED)
        val adminUser = env.userAuthManager.createUser(
            actorSessionToken = env.ketuaSessionToken,
            username = "admin_8d",
            fullName = "Admin PosMawar",
            nickname = null,
            phoneNumber = null,
            roleCode = PosMawarRoleCatalog.ROLE_ADMIN,
            initialPin = "654321",
        )
        val clientAuth = ClientUserAuthRepository(env.credentialStore, env.userSessionStore)
        clientAuth.login("admin_8d", "654321")
        val adminRemoteRepo = PinnedHttpsConflictSyncRepository(env.credentialStore, env.userSessionStore)
        val adminTryClinical = adminRemoteRepo.resolveConflict(
            conflictId = clinicalConflict.conflictId,
            request = ResolveConflictRequest(
                strategy = DatabaseConstants.ConflictResolutionStrategy.CREATE_CORRECTION,
                resolutionNote = "Admin coba koreksi klinis",
                correctionNote = "Tes koreksi admin",
            ),
        )
        assertTrue(adminTryClinical is ConflictTransportOutcome.AuthFailure)
        assertEquals("PERMISSION_DENIED", (adminTryClinical as ConflictTransportOutcome.AuthFailure).errorCode)
        assertNotNull(adminUser)

        // Login kembali sebagai Ketua Posyandu dan gunakan HTTPS endpoint untuk CREATE_CORRECTION
        clientAuth.login("ketua_stage8d", "739152")
        val ketuaRemoteRepo = PinnedHttpsConflictSyncRepository(env.credentialStore, env.userSessionStore)

        val listRes = ketuaRemoteRepo.fetchConflicts()
        assertTrue(listRes is ConflictTransportOutcome.Success)
        val detailRes = ketuaRemoteRepo.fetchConflictDetail(clinicalConflict.conflictId, markUnderReview = true)
        assertTrue(detailRes is ConflictTransportOutcome.Success)
        val detailDto = (detailRes as ConflictTransportOutcome.Success).data
        // Pastikan field sensitif valueNumeric & NIK/KK ter-masking [TERLINDUNG], bukan nilai mentah
        assertTrue(detailDto.fieldDetails.any { it.fieldName == "valueNumeric" && it.hostValue == "[TERLINDUNG]" })
        assertFalse(detailDto.hostSnapshotJson.orEmpty().contains("11.4"))

        val resolveClinical = ketuaRemoteRepo.resolveConflict(
            conflictId = clinicalConflict.conflictId,
            request = ResolveConflictRequest(
                strategy = DatabaseConstants.ConflictResolutionStrategy.CREATE_CORRECTION,
                resolutionNote = "Ketua mengesahkan pengukuran ulang yang valid",
                correctionNote = "Pembacaan ulang timbangan dacin 11.8 kg",
            ),
        )
        assertTrue(resolveClinical is ConflictTransportOutcome.Success)
        val corResult = (resolveClinical as ConflictTransportOutcome.Success).data
        assertEquals(DatabaseConstants.ConflictStatus.RESOLVED, corResult.conflictStatus)
        assertNotNull(corResult.correctionEntityId)

        // Pengukuran asli TIDAK hilang/tertimpa — statusnya menjadi CORRECTED dan ada baris pengganti ACTIVE
        val origMeas = dbManager.hostDatabase.examinationDao().getMeasurementById(measId)!!
        assertEquals(DatabaseConstants.MeasurementRecordStatus.CORRECTED, origMeas.recordStatus)
        assertEquals(11.4, origMeas.valueNumeric!!, 0.001)
        val replacementMeas = dbManager.hostDatabase.examinationDao().getMeasurementById(corResult.correctionEntityId!!)
        assertNotNull(replacementMeas)
        assertEquals(DatabaseConstants.MeasurementRecordStatus.ACTIVE, replacementMeas!!.recordStatus)

        // Uji Concurrent Host Modification Guard + DEFER_RESOLUTION + ACCEPT_HOST_VERSION + ACCEPT_CLIENT_CHANGE + REJECT_MUTATION + Client Reconciliation
        val part2 = partRepo.registerParticipant(
            fullName = "Peserta Rekonsiliasi",
            gender = "P",
            birthDate = "2024-01-01",
            category = ParticipantCategory.BAYI,
            address = "Jl. Awal",
            familyId = fam.familyId,
            nik = "3374010101240005",
            actorUserId = env.ketuaUserId,
        )
        val p2Entity = dbManager.hostDatabase.identityDao().getActiveParticipantById(part2.participantId)!!
        dbManager.hostDatabase.identityDao().updateParticipantSafe(p2Entity.copy(version = 2L, address = "Jl. Host v2"))

        // Sinkronisasi awal ke Client agar cache peserta ada & flag has_pending_conflict dapat diuji
        env.inboundSyncService.syncInbound()

        val enqAcceptClient = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                entityId = part2.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().put("address", "Jl. Client Baru").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued
        env.outboundSyncService.uploadPendingMutations()
        assertTrue(env.clientDb.clientLocalDao().getCachedParticipantById(part2.participantId)!!.hasPendingConflict)

        val cfl2 = dbManager.hostDatabase.conflictDao().findLatestConflictByMutationId(enqAcceptClient.mutationId)!!
        // DEFER_RESOLUTION
        val deferRes = ketuaRemoteRepo.resolveConflict(
            cfl2.conflictId,
            ResolveConflictRequest(strategy = DatabaseConstants.ConflictResolutionStrategy.DEFER_RESOLUTION, resolutionNote = "Tunggu konfirmasi RT"),
        ) as ConflictTransportOutcome.Success
        assertEquals(DatabaseConstants.ConflictStatus.DEFERRED, deferRes.data.conflictStatus)

        // Simulasikan perubahan bersamaan di Host menjadi v3 -> resolveConflict harus menolak dengan CONCURRENT_HOST_MODIFICATION
        val latestP2 = dbManager.hostDatabase.identityDao().getActiveParticipantById(part2.participantId)!!
        dbManager.hostDatabase.identityDao().updateParticipantSafe(latestP2.copy(version = 3L, address = "Jl. Host v3"))
        val concurrentTry = ketuaRemoteRepo.resolveConflict(
            cfl2.conflictId,
            ResolveConflictRequest(
                strategy = DatabaseConstants.ConflictResolutionStrategy.ACCEPT_CLIENT_CHANGE,
                expectedHostVersion = 2L,
                resolutionNote = "Coba sebelum reload",
            ),
        )
        assertTrue(concurrentTry is ConflictTransportOutcome.Failure)

        // Reload dengan expectedHostVersion=3L dan pilih ACCEPT_CLIENT_CHANGE -> berhasil & rekonsiliasi Client bersihkan has_pending_conflict!
        val reloadList = ketuaRemoteRepo.fetchConflicts() as ConflictTransportOutcome.Success
        assertTrue(reloadList.data.unresolvedCount >= 1)
        val acceptClientRes = ketuaRemoteRepo.resolveConflict(
            cfl2.conflictId,
            ResolveConflictRequest(
                strategy = DatabaseConstants.ConflictResolutionStrategy.ACCEPT_CLIENT_CHANGE,
                expectedHostVersion = 3L,
                resolutionNote = "Gunakan alamat baru hasil kunjungan rumah",
            ),
        ) as ConflictTransportOutcome.Success
        assertEquals(DatabaseConstants.ConflictStatus.RESOLVED, acceptClientRes.data.conflictStatus)
        assertEquals("Jl. Client Baru", dbManager.hostDatabase.identityDao().getActiveParticipantById(part2.participantId)!!.address)

        val reconcileRes = env.clientReconciliationService.syncAndReconcileFromHost()
        assertTrue(reconcileRes is ConflictTransportOutcome.Success)
        val mutAfter = env.clientDb.clientLocalDao().getMutationById(enqAcceptClient.mutationId)!!
        assertEquals(DatabaseConstants.ClientMutationStatus.ACKNOWLEDGED, mutAfter.status)
        assertFalse(env.clientDb.clientLocalDao().getCachedParticipantById(part2.participantId)!!.hasPendingConflict)

        // Uji REJECT_MUTATION -> mutasi Client berstatus REJECTED
        val enqReject = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                entityId = part2.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().put("address", "Draf alamat salah ketik").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued
        env.outboundSyncService.uploadPendingMutations()
        val cflReject = dbManager.hostDatabase.conflictDao().findLatestConflictByMutationId(enqReject.mutationId)!!
        assertEquals(DatabaseConstants.ConflictStatus.OPEN, cflReject.conflictStatus)
        ketuaRemoteRepo.resolveConflict(
            cflReject.conflictId,
            ResolveConflictRequest(strategy = DatabaseConstants.ConflictResolutionStrategy.REJECT_MUTATION, resolutionNote = "Data tidak akurat"),
        )
        env.clientReconciliationService.syncAndReconcileFromHost()
        assertEquals(
            DatabaseConstants.ClientMutationStatus.REJECTED,
            env.clientDb.clientLocalDao().getMutationById(enqReject.mutationId)!!.status,
        )

        // Uji TLS Certificate Pin Mismatch pada endpoint konflik -> CertificateFailure
        val savedCreds = env.credentialStore.load()!!
        env.credentialStore.save(savedCreds.copy(pinnedCertFingerprintSha256 = "0".repeat(64)))
        val badPinRepo = PinnedHttpsConflictSyncRepository(env.credentialStore, env.userSessionStore)
        val tlsFail = badPinRepo.fetchConflicts()
        assertTrue(tlsFail is ConflictTransportOutcome.CertificateFailure)
        assertEquals("TLS_PIN_MISMATCH", (tlsFail as ConflictTransportOutcome.CertificateFailure).errorCode)

        // Audit logs & conflict_records tidak pernah membocorkan NIK/KK/PIN mentah
        val allAudits = dbManager.hostDatabase.syncSecurityDao().observeRecentAuditLogs(100).first()
        val joinedAudit = allAudits.joinToString("\n") { it.summary }
        assertFalse(joinedAudit.contains("3374011003230009"))
        assertFalse(joinedAudit.contains("3374010101018888"))
        assertFalse(joinedAudit.contains("739152"))
    }

    // -----------------------------------------------------------------------------------------
    // 5. COMPOSE UI TEST: CONFLICT LIST & CONFLICT DETAIL SCREENS + RBAC GATING
    // -----------------------------------------------------------------------------------------

    @Test
    fun `05 UI ConflictListScreen dan ConflictDetailScreen menampilkan filter detail kolom dan menyelesaikan konflik`(): Unit = runBlocking {
        val env = bootstrapPairedAndLoggedInClient()
        val partRepo = ParticipantRepository(dbManager.hostDatabase, clock = { currentTimeMs.get() })
        val fam = partRepo.createFamily("Keluarga UI 8D", "Jl. UI Lama", actorUserId = env.ketuaUserId)
        val part = partRepo.registerParticipant(
            fullName = "Peserta UI 8D",
            gender = "P",
            birthDate = "2023-07-07",
            category = ParticipantCategory.BALITA,
            address = "Jl. UI Lama",
            familyId = fam.familyId,
            registrationNote = "Catatan Awal",
            actorUserId = env.ketuaUserId,
        )
        val pV1 = dbManager.hostDatabase.identityDao().getActiveParticipantById(part.participantId)!!
        HostChangeJournalRecorder.recordParticipantChange(
            db = dbManager.hostDatabase,
            participant = pV1,
            operation = DatabaseConstants.InboundChangeOperation.INSERT,
            actorUserId = env.ketuaUserId,
            originDeviceId = null,
            changedAt = currentTimeMs.get(),
        )
        val pV2 = pV1.copy(registrationNote = "Catatan Resmi Host", version = 2L)
        dbManager.hostDatabase.identityDao().updateParticipantSafe(pV2)
        HostChangeJournalRecorder.recordParticipantChange(
            db = dbManager.hostDatabase,
            participant = pV2,
            operation = DatabaseConstants.InboundChangeOperation.UPDATE,
            actorUserId = env.ketuaUserId,
            originDeviceId = null,
            changedAt = currentTimeMs.get(),
        )

        val enqUi = env.queueRepository.enqueueMutation(
            SyncEnqueueRequest(
                entityType = DatabaseConstants.InboundSyncEntityType.PARTICIPANT,
                entityId = part.participantId,
                operationType = DefaultSyncPolicyRegistry.OP_OFFLINE_PARTICIPANT_DRAFT,
                baseVersion = 1L,
                payloadJson = JSONObject().put("registrationNote", "Catatan Versi Client").toString(),
            ),
        ) as SyncEnqueueOutcome.Queued
        env.outboundSyncService.uploadPendingMutations()

        val conflictRec = dbManager.hostDatabase.conflictDao().findLatestConflictByMutationId(enqUi.mutationId)!!
        val ketuaSession = env.userAuthManager.validateSessionToken(env.ketuaSessionToken) as UserSessionValidationOutcome.Valid

        val viewModel = ConflictResolutionViewModel(
            hostConflictService = env.conflictResolutionService,
            remoteConflictRepository = PinnedHttpsConflictSyncRepository(env.credentialStore, env.userSessionStore),
            clientReconciliationService = env.clientReconciliationService,
            clientDatabase = env.clientDb,
        )
        viewModel.syncEnvironment(DeviceMode.HOST, ketuaSession.toActiveSnapshot(env.ketuaSessionToken))

        var clickedConflictId: String? = null
        composeRule.setContent {
            PosMawarTheme {
                var activeDetailId by remember { mutableStateOf<String?>(null) }
                if (activeDetailId == null) {
                    ConflictListScreen(
                        viewModel = viewModel,
                        onOpenConflictDetail = {
                            clickedConflictId = it
                            activeDetailId = it
                        },
                        onBack = {},
                    )
                } else {
                    ConflictDetailScreen(
                        viewModel = viewModel,
                        conflictId = activeDetailId!!,
                        onBack = { activeDetailId = null },
                    )
                }
            }
        }
        composeRule.waitUntil(8_000L) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.conflicts.value.any { it.conflictId == conflictRec.conflictId }
        }
        composeRule.onNodeWithTag("conflict_list_unresolved_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("conflict_filter_all").assertHasClickAction()
        composeRule.onNodeWithTag("conflict_card_${conflictRec.conflictId}").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(conflictRec.conflictId, clickedConflictId)

        // Transisi otomatis ke ConflictDetailScreen dan selesaikan dengan ACCEPT_HOST_VERSION
        composeRule.waitUntil(8_000L) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.selectedDetail.value?.summary?.conflictId == conflictRec.conflictId
        }
        composeRule.onNodeWithTag("conflict_detail_column").performScrollToNode(hasTestTag("conflict_field_card_registrationNote"))
        composeRule.onNodeWithTag("conflict_field_card_registrationNote").assertIsDisplayed()

        composeRule.onNodeWithTag("conflict_detail_column").performScrollToNode(hasTestTag("conflict_resolution_note_input"))
        composeRule.onNodeWithTag("conflict_resolution_note_input").performTextInput("Pertahankan catatan resmi Host")

        val acceptHostBtnTag = "resolve_btn_${DatabaseConstants.ConflictResolutionStrategy.ACCEPT_HOST_VERSION}"
        composeRule.onNodeWithTag("conflict_detail_column").performScrollToNode(hasTestTag(acceptHostBtnTag))
        composeRule.onNodeWithTag(acceptHostBtnTag).performClick()

        composeRule.waitUntil(8_000L) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.selectedDetail.value?.summary?.conflictStatus == DatabaseConstants.ConflictStatus.RESOLVED
        }
        composeRule.onNodeWithTag("conflict_detail_column").performScrollToNode(hasTestTag("conflict_detail_status_badge"))
        composeRule.onNodeWithTag("conflict_detail_status_badge").assertIsDisplayed()
        assertNotEquals(
            DatabaseConstants.ConflictStatus.OPEN,
            dbManager.hostDatabase.conflictDao().getConflictById(conflictRec.conflictId)!!.conflictStatus,
        )
    }

    // -----------------------------------------------------------------------------------------
    // HELPERS
    // -----------------------------------------------------------------------------------------

    private data class Stage8DTestEnv(
        val serverManager: LocalHostServerManager,
        val pairingManager: HostPairingManager,
        val userAuthManager: UserAuthAccountManager,
        val hostOutboundService: HostOutboundMutationService,
        val conflictResolutionService: HostConflictResolutionService,
        val clientDb: PosMawarClientDatabase,
        val clientDbName: String,
        val credentialStore: ClientSecureCredentialStore,
        val userSessionStore: ClientUserSessionStore,
        val payloadProtector: MutationPayloadProtector,
        val mutationStore: RoomMutationStore,
        val statusManager: DefaultMutationStatusManager,
        val connectionMonitor: DefaultConnectionMonitor,
        val queueRepository: DefaultSyncQueueRepository,
        val resultRepository: DefaultSyncResultRepository,
        val outboundSyncService: OutboundSyncService,
        val inboundSyncService: InboundSyncService,
        val clientReconciliationService: ClientConflictReconciliationService,
        val clientDeviceId: String,
        val ketuaUserId: String,
        val ketuaSessionToken: String,
        val port: Int,
    )

    private data class HostStack(
        val serverManager: LocalHostServerManager,
        val pairingManager: HostPairingManager,
        val userAuthManager: UserAuthAccountManager,
        val outboundSvc: HostOutboundMutationService,
        val conflictSvc: HostConflictResolutionService,
    )

    private fun buildHostStack(): HostStack {
        val certMgr = HostCertificateManager(
            storageFile = tlsFile,
            masterKeyProvider = sharedHostTlsMasterKey,
            clock = { currentTimeMs.get() },
        )
        val vaultStore = HostPairingVaultStore(
            storageFile = hostVaultFile,
            masterKeyProvider = sharedHostVaultMasterKey,
        )
        val pairingMgr = HostPairingManager(
            databaseController = dbManager,
            identityStore = identityStore,
            certificateManager = certMgr,
            vaultStore = vaultStore,
            clock = { currentTimeMs.get() },
        )
        val userAuthMgr = UserAuthAccountManager(
            databaseController = dbManager,
            hostDeviceIdProvider = { identityStore.getOrCreateHostId() },
            clock = { currentTimeMs.get() },
        )
        val outboundSvc = HostOutboundMutationService(
            databaseController = dbManager,
            pairingManager = pairingMgr,
            userAuthManager = userAuthMgr,
            clock = { currentTimeMs.get() },
        )
        val inboundSvc = HostInboundSyncService(
            databaseController = dbManager,
            pairingManager = pairingMgr,
            userAuthManager = userAuthMgr,
            clock = { currentTimeMs.get() },
        )
        val conflictSvc = HostConflictResolutionService(
            databaseController = dbManager,
            userAuthManager = userAuthMgr,
            pairingManager = pairingMgr,
            clock = { currentTimeMs.get() },
        )
        val serverMgr = LocalHostServerManager(
            databaseController = dbManager,
            identityStore = identityStore,
            networkStateProvider = networkProvider,
            certificateManager = certMgr,
            pairingManager = pairingMgr,
            authValidator = pairingMgr,
            userAuthManager = userAuthMgr,
            outboundMutationService = outboundSvc,
            inboundSyncService = inboundSvc,
            conflictResolutionService = conflictSvc,
            bindHostOverride = "127.0.0.1",
        ).also { serversToClean += it }

        return HostStack(serverMgr, pairingMgr, userAuthMgr, outboundSvc, conflictSvc)
    }

    private suspend fun bootstrapPairedAndLoggedInClient(): Stage8DTestEnv {
        val hostStack = buildHostStack()
        val port = findPort()
        assertTrue(hostStack.serverManager.start(port) is HostServerStartResult.Started)

        val ketua = hostStack.userAuthManager.bootstrapInitialKetua(
            username = "ketua_stage8d",
            fullName = "Ibu Ketua Stage 8D",
            pin = "739152",
            nickname = "Bu Ketua",
        )

        val clientDbName = "test_stage8d_client_${UUID.randomUUID()}.db"
        val clientDb = PosMawarClientDatabase.build(context, clientDbName)
        clientDbsToClean += clientDb to clientDbName

        val credFile = File(context.noBackupFilesDir, "stage8d_cli_cred_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val sessFile = File(context.noBackupFilesDir, "stage8d_cli_sess_${UUID.randomUUID()}.json").also { tempFilesToClean += it }
        val credStore = ClientSecureCredentialStore(credFile, AndroidKeyStoreMasterKeyProvider("stage8d_cc_${UUID.randomUUID()}"))
        val sessStore = ClientUserSessionStore(sessFile, AndroidKeyStoreMasterKeyProvider("stage8d_cs_${UUID.randomUUID()}"))

        val pairingRepo = ClientPairingRepository(
            clientDatabase = clientDb,
            credentialStore = credStore,
            clock = { currentTimeMs.get() },
        )
        val invitation = hostStack.pairingManager.generateInvitation("127.0.0.1", port)
        val waiting = pairingRepo.startPairingFromQrText(invitation.qrPayloadString) as ClientPairingStepOutcome.WaitingHostApproval
        hostStack.pairingManager.approveDeviceRequest(clientDeviceId = waiting.clientDeviceId)
        assertTrue(pairingRepo.pollOnce(waiting) is ClientPairingStepOutcome.Paired)

        val clientAuthRepo = ClientUserAuthRepository(credStore, sessStore)
        val loginOutcome = clientAuthRepo.login("ketua_stage8d", "739152") as RemoteCallOutcome.Success
        val ketuaSessionToken = loginOutcome.data.sessionToken

        val checker = PinnedHttpsHostConnectivityChecker(
            networkStateProvider = networkProvider,
            credentialStore = credStore,
            userSessionStore = sessStore,
            clock = { currentTimeMs.get() },
        )
        val monitor = DefaultConnectionMonitor(
            connectivityChecker = checker,
            clientDatabase = clientDb,
            credentialStore = credStore,
            clock = { currentTimeMs.get() },
        )
        val store = RoomMutationStore(clientDb)
        val statusMgr = DefaultMutationStatusManager(store) { currentTimeMs.get() }
        val protector = MutationPayloadProtector(
            masterKeyProvider = AndroidKeyStoreMasterKeyProvider("stage8d_mut_${UUID.randomUUID()}"),
        )
        val policy = DefaultSyncPolicyRegistry()
        val queueRepo = DefaultSyncQueueRepository(
            mutationStore = store,
            statusManager = statusMgr,
            policyRegistry = policy,
            payloadProtector = protector,
            credentialStore = credStore,
            userSessionStore = sessStore,
            clock = { currentTimeMs.get() },
        )
        val resultRepo = DefaultSyncResultRepository()
        val outboundService = OutboundSyncService(
            connectionMonitor = monitor,
            mutationStore = store,
            statusManager = statusMgr,
            batchBuilder = MutationBatchBuilder(policy, protector) { currentTimeMs.get() },
            uploadRepository = PinnedHttpsMutationUploadRepository(credStore, sessStore),
            responseHandler = MutationResponseHandler(store, statusMgr, clientDb) { currentTimeMs.get() },
            credentialStore = credStore,
            userSessionStore = sessStore,
            resultRepository = resultRepo,
            clock = { currentTimeMs.get() },
        )
        val inboundService = InboundSyncService(
            connectionMonitor = monitor,
            inboundRepository = PinnedHttpsInboundSyncRepository(credStore, sessStore),
            changeApplier = ClientChangeApplier(clientDb) { currentTimeMs.get() },
            clientDatabase = clientDb,
            credentialStore = credStore,
            userSessionStore = sessStore,
            resultRepository = DefaultInboundSyncResultRepository(),
            deltaPageLimit = InboundSyncProtocolConstants.DEFAULT_DELTA_LIMIT,
            snapshotPageLimit = InboundSyncProtocolConstants.DEFAULT_SNAPSHOT_LIMIT,
            clock = { currentTimeMs.get() },
        )
        val reconService = ClientConflictReconciliationService(
            clientDatabase = clientDb,
            conflictRepository = PinnedHttpsConflictSyncRepository(credStore, sessStore),
            clock = { currentTimeMs.get() },
        )

        return Stage8DTestEnv(
            serverManager = hostStack.serverManager,
            pairingManager = hostStack.pairingManager,
            userAuthManager = hostStack.userAuthManager,
            hostOutboundService = hostStack.outboundSvc,
            conflictResolutionService = hostStack.conflictSvc,
            clientDb = clientDb,
            clientDbName = clientDbName,
            credentialStore = credStore,
            userSessionStore = sessStore,
            payloadProtector = protector,
            mutationStore = store,
            statusManager = statusMgr,
            connectionMonitor = monitor,
            queueRepository = queueRepo,
            resultRepository = resultRepo,
            outboundSyncService = outboundService,
            inboundSyncService = inboundService,
            clientReconciliationService = reconService,
            clientDeviceId = credStore.load()!!.clientDeviceId,
            ketuaUserId = ketua.user.userId,
            ketuaSessionToken = ketuaSessionToken,
            port = port,
        )
    }

    private fun UserSessionValidationOutcome.Valid.toActiveSnapshot(
        rawToken: String,
    ): ActiveUserSessionSnapshot = ActiveUserSessionSnapshot(
        sessionToken = rawToken,
        sessionId = session.sessionId,
        userId = user.userId,
        username = user.username,
        fullName = user.fullName,
        nickname = user.nickname,
        phoneNumber = user.phoneNumber,
        roleCode = user.roleCode,
        roleDisplayName = permissions.roleDisplayName,
        hierarchyLevel = permissions.hierarchyLevel,
        effectivePermissions = permissions.effectivePermissions,
        boundDeviceId = session.deviceId,
        authChannel = session.authChannel,
        issuedAtEpochMs = session.issuedAt,
        lastActivityAtEpochMs = session.lastActivityAt,
        idleTimeoutMs = session.idleTimeoutMs,
        expiresAtEpochMs = session.expiresAt,
    )

    private fun findPort(): Int =
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private class MutableTestNetworkProvider(
        initialState: NetworkConnectivityState,
    ) : LocalNetworkStateProvider {
        private val _state = MutableStateFlow(initialState)
        override val networkState: StateFlow<NetworkConnectivityState> = _state.asStateFlow()

        override fun refreshNow(): NetworkConnectivityState = _state.value
        override fun startMonitoring() = Unit
        override fun stopMonitoring() = Unit
    }
}
