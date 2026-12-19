package com.example.core.session

import androidx.room.withTransaction
import com.example.core.auth.AuthorizationException
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.PosMawarRbacEngine
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserSessionValidationOutcome
import com.example.core.sync.HostChangeJournalRecorder
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.EntityNotFoundException
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.SessionCadreEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class SessionCadreAssignmentDetail(
    val sessionCadreId: String,
    val sessionId: String,
    val userId: String,
    val username: String,
    val fullName: String,
    val roleCode: String,
    val roleDisplayName: String,
    val assignmentRole: String,
    val assignedByUserId: String?,
    val assignedAt: Long,
)

data class SessionClosingSummary(
    val totalVisits: Int,
    val completedVisits: Int,
    val unfinishedVisits: Int,
    val distinctParticipantsPreserved: Int,
    val closedAtEpochMs: Long,
    val closingNote: String?,
    val cancelledVisits: Int = 0,
    val bayiBalitaCount: Int = 0,
    val ibuHamilCount: Int = 0,
    val ibuNifasMenyusuiCount: Int = 0,
    val lansiaCount: Int = 0,
    val measurementsCount: Int = 0,
    val examinationsCount: Int = 0,
    val servicesProvidedCount: Int = 0,
    val servicesNotProvidedOrDeferredCount: Int = 0,
    val openFollowUpsCount: Int = 0,
    val unfinishedReferralsCount: Int = 0,
    val visitsNeedingAttentionCount: Int = 0,
) {
    fun toJsonString(): String {
        return JSONObject().apply {
            put("totalVisits", totalVisits)
            put("completedVisits", completedVisits)
            put("unfinishedVisits", unfinishedVisits)
            put("distinctParticipantsPreserved", distinctParticipantsPreserved)
            put("closedAtEpochMs", closedAtEpochMs)
            put("closingNote", closingNote ?: JSONObject.NULL)
            put("cancelledVisits", cancelledVisits)
            put("bayiBalitaCount", bayiBalitaCount)
            put("ibuHamilCount", ibuHamilCount)
            put("ibuNifasMenyusuiCount", ibuNifasMenyusuiCount)
            put("lansiaCount", lansiaCount)
            put("measurementsCount", measurementsCount)
            put("examinationsCount", examinationsCount)
            put("servicesProvidedCount", servicesProvidedCount)
            put("servicesNotProvidedOrDeferredCount", servicesNotProvidedOrDeferredCount)
            put("openFollowUpsCount", openFollowUpsCount)
            put("unfinishedReferralsCount", unfinishedReferralsCount)
            put("visitsNeedingAttentionCount", visitsNeedingAttentionCount)
        }.toString()
    }

    companion object {
        fun fromJsonOrNull(raw: String?): SessionClosingSummary? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val obj = JSONObject(raw)
                SessionClosingSummary(
                    totalVisits = obj.optInt("totalVisits", 0),
                    completedVisits = obj.optInt("completedVisits", 0),
                    unfinishedVisits = obj.optInt("unfinishedVisits", 0),
                    distinctParticipantsPreserved = obj.optInt("distinctParticipantsPreserved", 0),
                    closedAtEpochMs = obj.optLong("closedAtEpochMs", 0L),
                    closingNote = obj.optString("closingNote").takeIf { it.isNotBlank() && it != "null" },
                    cancelledVisits = obj.optInt("cancelledVisits", 0),
                    bayiBalitaCount = obj.optInt("bayiBalitaCount", 0),
                    ibuHamilCount = obj.optInt("ibuHamilCount", 0),
                    ibuNifasMenyusuiCount = obj.optInt("ibuNifasMenyusuiCount", 0),
                    lansiaCount = obj.optInt("lansiaCount", 0),
                    measurementsCount = obj.optInt("measurementsCount", 0),
                    examinationsCount = obj.optInt("examinationsCount", 0),
                    servicesProvidedCount = obj.optInt("servicesProvidedCount", 0),
                    servicesNotProvidedOrDeferredCount = obj.optInt("servicesNotProvidedOrDeferredCount", 0),
                    openFollowUpsCount = obj.optInt("openFollowUpsCount", 0),
                    unfinishedReferralsCount = obj.optInt("unfinishedReferralsCount", 0),
                    visitsNeedingAttentionCount = obj.optInt("visitsNeedingAttentionCount", 0),
                )
            }.getOrNull()
        }
    }
}

data class SessionDetailSummary(
    val session: PosyanduSessionEntity,
    val canonicalStatus: String,
    val targetCategoryScopeLabel: String,
    val personInChargeName: String?,
    val openedByName: String?,
    val closedByName: String?,
    val cancelledByName: String?,
    val assignedCadres: List<SessionCadreAssignmentDetail>,
    val totalVisitsCount: Int,
    val unfinishedVisitsCount: Int,
    val closingSummary: SessionClosingSummary?,
    val isActorAssigned: Boolean,
    val actorAssignmentRole: String?,
)

enum class SessionPeriodFilter(val label: String) {
    SEMUA("Semua"),
    HARI_INI("Hari Ini"),
    MINGGU_INI("Minggu Ini"),
    BULAN_INI("Bulan Ini"),
    TAHUN_INI("Tahun Ini"),
    ;

    companion object {
        fun fromRaw(raw: String?): SessionPeriodFilter {
            val clean = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
            return entries.firstOrNull { it.name == clean } ?: SEMUA
        }
    }
}

data class SessionFilterQuery(
    val search: String = "",
    val statusFilter: String? = null,
    val periodFilter: SessionPeriodFilter = SessionPeriodFilter.SEMUA,
    val assignedToMeOnly: Boolean = false,
)

data class CreateSessionRequest(
    val title: String,
    val sessionCode: String? = null,
    val sessionDate: String,
    val plannedStartTime: String? = null,
    val plannedEndTime: String? = null,
    val locationName: String = PosyanduSessionManager.DEFAULT_LOCATION_NAME,
    val notes: String? = null,
    val targetCategoryScope: String = DatabaseConstants.SessionCategoryScope.SEMUA,
    val personInChargeUserId: String? = null,
    val executorUserIds: List<String> = emptyList(),
)

data class UpdateSessionRequest(
    val title: String,
    val sessionDate: String,
    val plannedStartTime: String? = null,
    val plannedEndTime: String? = null,
    val locationName: String = PosyanduSessionManager.DEFAULT_LOCATION_NAME,
    val notes: String? = null,
    val targetCategoryScope: String = DatabaseConstants.SessionCategoryScope.SEMUA,
    val personInChargeUserId: String? = null,
    val updatePersonInCharge: Boolean = personInChargeUserId != null,
    val executorUserIds: List<String>? = null,
)

class SessionConflictException(
    val code: String,
    override val message: String,
    val blockingSessionId: String? = null,
) : IllegalStateException(message)

/**
 * Pengelola inti siklus hidup Sesi Kegiatan Posyandu Mawar Indah RW 04 (Tahap 7A).
 *
 * ATURAN BISNIS & KEAMANAN WAJIB:
 * - Seluruh aksi mutasi & pembacaan otoritatif wajib melewati evaluasi RBAC granular default-deny.
 * - Maksimal hanya SATU sesi yang berstatus `OPEN` dalam satu waktu secara transaksional di Host.
 * - Sesi baru selalu dibuat dalam status `DRAFT`.
 * - Sesi yang telah `CLOSED` atau `CANCELLED` bersifat historis (tidak bisa dibuka kembali, diedit, atau dihapus).
 * - Penutupan sesi merangkum kunjungan yang belum selesai tanpa merusak/menghapus peserta, keluarga,
 *   maupun hasil pengukuran/pemeriksaan/layanan.
 * - Target kategori sasaran sesi bersifat cakupan kegiatan dan TIDAK pernah mengubah `primaryCategory` peserta.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PosyanduSessionManager(
    private val databaseController: HostDatabaseController,
    private val userAuthManager: UserAuthAccountManager,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    fun observeSessions(currentUserId: String?): Flow<List<SessionDetailSummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            combine(
                db.activityDao().observeActiveSessions(),
                db.activityDao().observeAllActiveSessionCadres(),
                db.managementDao().observeActiveUsers(),
            ) { sessions, _, _ ->
                buildSummaries(sessions, actorUserId = currentUserId)
            }
        }
    }

    fun observeActiveOpenSession(currentUserId: String?): Flow<SessionDetailSummary?> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            combine(
                db.activityDao().observeCurrentlyOpenSession(),
                db.activityDao().observeAllActiveSessionCadres(),
            ) { openSession, _ ->
                openSession?.let { buildSummaries(listOf(it), actorUserId = currentUserId).firstOrNull() }
            }
        }
    }

    suspend fun listSessions(
        actorSessionToken: String,
        filter: SessionFilterQuery = SessionFilterQuery(),
        actorDeviceId: String? = null,
    ): List<SessionDetailSummary> {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SESSIONS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val rawStatusFilter = filter.statusFilter?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        if (rawStatusFilter == DatabaseConstants.SessionStatus.CLOSED ||
            rawStatusFilter == DatabaseConstants.SessionStatus.CANCELLED
        ) {
            if (!actor.permissions.hasPermission(PosMawarPermission.SESSIONS_VIEW_HISTORY) &&
                !actor.permissions.hasPermission(PosMawarPermission.SESSIONS_VIEW)
            ) {
                throw AuthorizationException(
                    "PERMISSION_DENIED",
                    "Akun Anda tidak memiliki izin melihat riwayat sesi Posyandu.",
                )
            }
        }

        val sessions = databaseController.hostDatabase.activityDao().getAllNonDeletedSessions()
        val summaries = buildSummaries(sessions, actorUserId = actor.user.userId)
        return applySessionFilter(summaries, filter, todayEpochMs = clock())
    }

    suspend fun listHistorySessions(
        actorSessionToken: String,
        filter: SessionFilterQuery = SessionFilterQuery(),
        actorDeviceId: String? = null,
    ): List<SessionDetailSummary> {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SESSIONS_VIEW_HISTORY,
            expectedDeviceId = actorDeviceId,
        )
        val sessions = databaseController.hostDatabase.activityDao().getAllNonDeletedSessions()
        val summaries = buildSummaries(sessions, actorUserId = actor.user.userId)
            .filter {
                it.canonicalStatus == DatabaseConstants.SessionStatus.CLOSED ||
                    it.canonicalStatus == DatabaseConstants.SessionStatus.CANCELLED
            }
        return applySessionFilter(summaries, filter, todayEpochMs = clock())
    }

    suspend fun getActiveOpenSession(
        actorSessionToken: String,
        actorDeviceId: String? = null,
    ): SessionDetailSummary? {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SESSIONS_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val open = databaseController.hostDatabase.activityDao().getCurrentlyOpenSession() ?: return null
        return buildSummaries(listOf(open), actorUserId = actor.user.userId).firstOrNull()
    }

    suspend fun getSessionDetail(
        actorSessionToken: String,
        sessionId: String,
        actorDeviceId: String? = null,
    ): SessionDetailSummary {
        val validated = when (
            val res = userAuthManager.validateSessionToken(
                rawSessionToken = actorSessionToken,
                expectedDeviceId = actorDeviceId,
                touchActivity = true,
            )
        ) {
            is UserSessionValidationOutcome.Valid -> res
            is UserSessionValidationOutcome.Invalid -> {
                userAuthManager.logUnauthorizedAccessAttempt(
                    actorUserId = null,
                    actorDeviceId = actorDeviceId,
                    actionTarget = PosMawarPermission.SESSIONS_VIEW.code,
                    reason = res.message,
                )
                throw AuthorizationException(res.errorCode, res.message)
            }
        }
        val session = databaseController.hostDatabase.activityDao().getActiveSessionById(sessionId)
            ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")

        val canonical = DatabaseConstants.SessionStatus.normalizeCanonical(session.status)
        val hasAccess = if (canonical == DatabaseConstants.SessionStatus.CLOSED ||
            canonical == DatabaseConstants.SessionStatus.CANCELLED
        ) {
            validated.permissions.hasPermission(PosMawarPermission.SESSIONS_VIEW) ||
                validated.permissions.hasPermission(PosMawarPermission.SESSIONS_VIEW_HISTORY)
        } else {
            validated.permissions.hasPermission(PosMawarPermission.SESSIONS_VIEW)
        }

        if (!hasAccess) {
            userAuthManager.logUnauthorizedAccessAttempt(
                actorUserId = validated.user.userId,
                actorDeviceId = actorDeviceId ?: validated.session.deviceId,
                actionTarget = PosMawarPermission.SESSIONS_VIEW.code,
                reason = "Pengguna '${validated.user.fullName}' tidak memiliki izin melihat detail sesi.",
            )
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akses ditolak: akun Anda tidak memiliki izin melihat detail sesi Posyandu.",
            )
        }

        return buildSummaries(listOf(session), actorUserId = validated.user.userId).first()
    }

    suspend fun getSessionAuditLogs(
        actorSessionToken: String,
        sessionId: String,
        actorDeviceId: String? = null,
    ): List<AuditLogEntity> {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SESSIONS_VIEW_HISTORY,
            expectedDeviceId = actorDeviceId,
        )
        requireNotNull(actor)
        return databaseController.hostDatabase.syncSecurityDao().getSessionAuditLogs(sessionId = sessionId)
    }

    suspend fun getAssignableUsers(
        actorSessionToken: String,
        actorDeviceId: String? = null,
    ): List<AssignableCadreUser> {
        val validated = when (
            val res = userAuthManager.validateSessionToken(
                rawSessionToken = actorSessionToken,
                expectedDeviceId = actorDeviceId,
                touchActivity = true,
            )
        ) {
            is UserSessionValidationOutcome.Valid -> res
            is UserSessionValidationOutcome.Invalid -> {
                throw AuthorizationException(res.errorCode, res.message)
            }
        }
        val canSelectCadres =
            validated.permissions.hasPermission(PosMawarPermission.SESSIONS_CREATE) ||
                validated.permissions.hasPermission(PosMawarPermission.SESSIONS_EDIT) ||
                validated.permissions.hasPermission(PosMawarPermission.SESSIONS_ASSIGN_CADRES) ||
                validated.permissions.hasPermission(PosMawarPermission.USERS_VIEW)
        if (!canSelectCadres) {
            userAuthManager.logUnauthorizedAccessAttempt(
                actorUserId = validated.user.userId,
                actorDeviceId = actorDeviceId ?: validated.session.deviceId,
                actionTarget = PosMawarPermission.SESSIONS_ASSIGN_CADRES.code,
                reason = "Tidak berwenang memuat daftar kader untuk penugasan sesi.",
            )
            throw AuthorizationException(
                "PERMISSION_DENIED",
                "Akses ditolak: Anda tidak memiliki izin memilih kader tugas sesi.",
            )
        }
        val dao = databaseController.hostDatabase.managementDao()
        val roles = dao.getAllActiveRoles().associateBy { it.roleCode }
        return dao.getAllNonDeletedUsers()
            .filter { it.isActive && !it.isDeleted }
            .map { user ->
                AssignableCadreUser(
                    userId = user.userId,
                    username = user.username,
                    fullName = user.fullName,
                    roleCode = user.roleCode,
                    roleDisplayName = roles[user.roleCode]?.displayName
                        ?: PosMawarRbacEngine.fallbackRoleDisplayName(user.roleCode),
                )
            }
    }

    suspend fun createSession(
        actorSessionToken: String,
        request: CreateSessionRequest,
        actorDeviceId: String? = null,
    ): SessionDetailSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SESSIONS_CREATE,
            expectedDeviceId = actorDeviceId,
        )

        val cleanTitle = validateTitle(request.title)
        val cleanDate = validateIsoDate(request.sessionDate)
        val (cleanStart, cleanEnd) = validateTimeWindow(request.plannedStartTime, request.plannedEndTime)
        val cleanLocation = validateLocation(request.locationName)
        val cleanNotes = request.notes?.trim()?.takeIf { it.isNotEmpty() }
        val cleanScope = validateScope(request.targetCategoryScope)
        val picUserId = request.personInChargeUserId?.trim()?.takeIf { it.isNotEmpty() }
        val executorIds = request.executorUserIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        val db = databaseController.hostDatabase
        val dao = db.activityDao()
        val mgmtDao = db.managementDao()
        val now = clock()
        val deviceId = actorDeviceId ?: actor.session.deviceId

        val sessionId = IdGenerator.newPermanentId("ses")
        val resolvedCode = resolveUniqueSessionCode(
            requestedCode = request.sessionCode,
            sessionDate = cleanDate,
            existingCheck = { code -> dao.getSessionByCode(code) != null },
        )

        db.withTransaction {
            if (picUserId != null) {
                val pic = mgmtDao.getActiveUserById(picUserId)
                    ?: throw IllegalArgumentException("Penanggung jawab yang dipilih tidak ditemukan.")
                require(pic.isActive && !pic.isDeleted) {
                    "Penanggung jawab '${pic.fullName}' berstatus nonaktif dan tidak dapat ditugaskan."
                }
            }
            executorIds.forEach { execId ->
                val exec = mgmtDao.getActiveUserById(execId)
                    ?: throw IllegalArgumentException("Kader pelaksana dengan ID '$execId' tidak ditemukan.")
                require(exec.isActive && !exec.isDeleted) {
                    "Kader '${exec.fullName}' berstatus nonaktif dan tidak dapat ditugaskan."
                }
            }

            val entity = PosyanduSessionEntity(
                sessionId = sessionId,
                sessionCode = resolvedCode,
                sessionDate = cleanDate,
                title = cleanTitle,
                locationName = cleanLocation,
                status = DatabaseConstants.SessionStatus.DRAFT,
                openedByUserId = null,
                isDeleted = false,
                createdAt = now,
                updatedAt = now,
                createdByUserId = actor.user.userId,
                updatedByUserId = actor.user.userId,
                version = 1L,
                plannedStartTime = cleanStart,
                plannedEndTime = cleanEnd,
                notes = cleanNotes,
                targetCategoryScope = cleanScope,
                personInChargeUserId = picUserId,
            )
            dao.insertSession(entity)

            if (picUserId != null) {
                dao.upsertSessionCadre(
                    SessionCadreEntity(
                        sessionCadreId = IdGenerator.newPermanentId("scd"),
                        sessionId = sessionId,
                        userId = picUserId,
                        assignmentRole = DatabaseConstants.SessionCadreRole.PENANGGUNG_JAWAB,
                        assignedByUserId = actor.user.userId,
                        isActive = true,
                        assignedAt = now,
                        createdAt = now,
                        updatedAt = now,
                        version = 1L,
                    ),
                )
            }

            executorIds.filter { it != picUserId }.forEach { execId ->
                dao.upsertSessionCadre(
                    SessionCadreEntity(
                        sessionCadreId = IdGenerator.newPermanentId("scd"),
                        sessionId = sessionId,
                        userId = execId,
                        assignmentRole = DatabaseConstants.SessionCadreRole.KADER_PELAKSANA,
                        assignedByUserId = actor.user.userId,
                        isActive = true,
                        assignedAt = now,
                        createdAt = now,
                        updatedAt = now,
                        version = 1L,
                    ),
                )
            }

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "posyandu_sessions",
                    recordId = sessionId,
                    action = DatabaseConstants.AuditAction.SESSION_CREATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = deviceId,
                    summary = "Membuat draf sesi '$cleanTitle' ($resolvedCode) tanggal $cleanDate dengan sasaran ${DatabaseConstants.SessionCategoryScope.displayLabel(cleanScope)}.",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
            HostChangeJournalRecorder.recordSessionChange(
                db = db,
                session = entity,
                operation = DatabaseConstants.InboundChangeOperation.INSERT,
                actorUserId = actor.user.userId,
                originDeviceId = deviceId,
                changedAt = now,
            )
        }

        val saved = dao.getActiveSessionById(sessionId)!!
        return buildSummaries(listOf(saved), actorUserId = actor.user.userId).first()
    }

    suspend fun updateSession(
        actorSessionToken: String,
        sessionId: String,
        request: UpdateSessionRequest,
        actorDeviceId: String? = null,
    ): SessionDetailSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SESSIONS_EDIT,
            expectedDeviceId = actorDeviceId,
        )

        val cleanTitle = validateTitle(request.title)
        val cleanDate = validateIsoDate(request.sessionDate)
        val (cleanStart, cleanEnd) = validateTimeWindow(request.plannedStartTime, request.plannedEndTime)
        val cleanLocation = validateLocation(request.locationName)
        val cleanNotes = request.notes?.trim()?.takeIf { it.isNotEmpty() }
        val cleanScope = validateScope(request.targetCategoryScope)
        val picUserId = request.personInChargeUserId?.trim()?.takeIf { it.isNotEmpty() }
        val requestedExecutors = request.executorUserIds?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()

        val db = databaseController.hostDatabase
        val dao = db.activityDao()
        val mgmtDao = db.managementDao()
        val now = clock()
        val deviceId = actorDeviceId ?: actor.session.deviceId

        db.withTransaction {
            val existing = dao.getActiveSessionById(sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")

            val canonical = DatabaseConstants.SessionStatus.normalizeCanonical(existing.status)
            if (canonical != DatabaseConstants.SessionStatus.DRAFT &&
                canonical != DatabaseConstants.SessionStatus.OPEN
            ) {
                throw SessionConflictException(
                    code = "SESSION_IMMUTABLE_STATE",
                    message = "Sesi berstatus '${DatabaseConstants.SessionStatus.displayLabel(canonical)}' merupakan arsip historis dan tidak boleh diubah.",
                )
            }

            if (picUserId != null) {
                val pic = mgmtDao.getActiveUserById(picUserId)
                    ?: throw IllegalArgumentException("Penanggung jawab yang dipilih tidak ditemukan.")
                require(pic.isActive && !pic.isDeleted) {
                    "Penanggung jawab '${pic.fullName}' berstatus nonaktif."
                }
            }
            requestedExecutors?.forEach { execId ->
                val exec = mgmtDao.getActiveUserById(execId)
                    ?: throw IllegalArgumentException("Kader pelaksana '$execId' tidak ditemukan.")
                require(exec.isActive && !exec.isDeleted) {
                    "Kader '${exec.fullName}' berstatus nonaktif."
                }
            }

            val effectivePicId = if (request.updatePersonInCharge) picUserId else existing.personInChargeUserId
            val nextVersion = existing.version + 1L
            val updated = existing.copy(
                title = cleanTitle,
                sessionDate = cleanDate,
                locationName = cleanLocation,
                plannedStartTime = cleanStart,
                plannedEndTime = cleanEnd,
                notes = cleanNotes,
                targetCategoryScope = cleanScope,
                personInChargeUserId = effectivePicId,
                updatedAt = now,
                updatedByUserId = actor.user.userId,
                version = nextVersion,
            )
            dao.updateSession(updated)

            if (request.updatePersonInCharge && picUserId != existing.personInChargeUserId) {
                if (picUserId != null) {
                    dao.demoteOtherPersonInChargeInSession(sessionId, keepUserId = picUserId, updatedAt = now)
                    upsertCadreInternal(
                        dao = dao,
                        sessionId = sessionId,
                        userId = picUserId,
                        assignmentRole = DatabaseConstants.SessionCadreRole.PENANGGUNG_JAWAB,
                        actorUserId = actor.user.userId,
                        now = now,
                    )
                } else {
                    dao.demoteOtherPersonInChargeInSession(sessionId, keepUserId = "__NONE__", updatedAt = now)
                }
            }

            if (requestedExecutors != null) {
                val desiredMemberMap = mutableMapOf<String, String>()
                if (!effectivePicId.isNullOrBlank()) {
                    desiredMemberMap[effectivePicId] = DatabaseConstants.SessionCadreRole.PENANGGUNG_JAWAB
                }
                requestedExecutors.filter { it != effectivePicId }.forEach { execId ->
                    desiredMemberMap[execId] = DatabaseConstants.SessionCadreRole.KADER_PELAKSANA
                }
                val currentActive = dao.getActiveCadresForSession(sessionId)
                currentActive.forEach { old ->
                    if (!desiredMemberMap.containsKey(old.userId)) {
                        dao.updateSessionCadre(
                            old.copy(
                                isActive = false,
                                removedAt = now,
                                removedByUserId = actor.user.userId,
                                updatedAt = now,
                                version = old.version + 1L,
                            ),
                        )
                    }
                }
                desiredMemberMap.forEach { (uid, role) ->
                    upsertCadreInternal(dao, sessionId, uid, role, actor.user.userId, now)
                }
            }

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "posyandu_sessions",
                    recordId = sessionId,
                    action = DatabaseConstants.AuditAction.SESSION_UPDATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = deviceId,
                    summary = "Memperbarui informasi sesi '$cleanTitle' (${existing.sessionCode}), tanggal $cleanDate, sasaran ${DatabaseConstants.SessionCategoryScope.displayLabel(cleanScope)}.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
            HostChangeJournalRecorder.recordSessionChange(
                db = db,
                session = updated,
                operation = DatabaseConstants.InboundChangeOperation.UPDATE,
                actorUserId = actor.user.userId,
                originDeviceId = deviceId,
                changedAt = now,
            )
        }

        val reloaded = dao.getActiveSessionById(sessionId)!!
        return buildSummaries(listOf(reloaded), actorUserId = actor.user.userId).first()
    }

    suspend fun openSession(
        actorSessionToken: String,
        sessionId: String,
        actorDeviceId: String? = null,
    ): SessionDetailSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SESSIONS_OPEN,
            expectedDeviceId = actorDeviceId,
        )

        val db = databaseController.hostDatabase
        val dao = db.activityDao()
        val now = clock()
        val deviceId = actorDeviceId ?: actor.session.deviceId

        db.withTransaction {
            val existing = dao.getActiveSessionById(sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")

            val canonical = DatabaseConstants.SessionStatus.normalizeCanonical(existing.status)
            when (canonical) {
                DatabaseConstants.SessionStatus.OPEN -> throw SessionConflictException(
                    code = "SESSION_ALREADY_OPEN",
                    message = "Sesi '${existing.title}' sudah berstatus Berlangsung (Terbuka).",
                    blockingSessionId = existing.sessionId,
                )

                DatabaseConstants.SessionStatus.CLOSED, DatabaseConstants.SessionStatus.CANCELLED -> {
                    throw SessionConflictException(
                        code = "SESSION_CANNOT_REOPEN",
                        message = "Sesi berstatus '${DatabaseConstants.SessionStatus.displayLabel(canonical)}' tidak boleh dibuka kembali. Buat sesi baru untuk kegiatan berikutnya.",
                    )
                }
            }

            val otherOpen = dao.getOtherOpenSessions(excludeSessionId = sessionId)
            if (otherOpen.isNotEmpty()) {
                val blocking = otherOpen.first()
                throw SessionConflictException(
                    code = "ACTIVE_SESSION_EXISTS",
                    message = "Masih ada 1 sesi yang sedang berlangsung: '${blocking.title}' (${blocking.sessionCode} • ${blocking.sessionDate}). Tutup atau batalkan sesi tersebut terlebih dahulu.",
                    blockingSessionId = blocking.sessionId,
                )
            }

            val nextVersion = existing.version + 1L
            val opened = existing.copy(
                status = DatabaseConstants.SessionStatus.OPEN,
                openedByUserId = actor.user.userId,
                openedAt = now,
                updatedAt = now,
                updatedByUserId = actor.user.userId,
                version = nextVersion,
            )
            dao.updateSession(opened)

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "posyandu_sessions",
                    recordId = sessionId,
                    action = DatabaseConstants.AuditAction.SESSION_OPENED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = deviceId,
                    summary = "Membuka sesi Posyandu '${existing.title}' (${existing.sessionCode}) oleh ${actor.user.fullName}.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
            HostChangeJournalRecorder.recordSessionChange(
                db = db,
                session = opened,
                operation = DatabaseConstants.InboundChangeOperation.STATUS_CHANGE,
                actorUserId = actor.user.userId,
                originDeviceId = deviceId,
                changedAt = now,
            )
        }

        val reloaded = dao.getActiveSessionById(sessionId)!!
        return buildSummaries(listOf(reloaded), actorUserId = actor.user.userId).first()
    }

    suspend fun closeSession(
        actorSessionToken: String,
        sessionId: String,
        closingNote: String? = null,
        actorDeviceId: String? = null,
    ): SessionDetailSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SESSIONS_CLOSE,
            expectedDeviceId = actorDeviceId,
        )

        val db = databaseController.hostDatabase
        val dao = db.activityDao()
        val now = clock()
        val deviceId = actorDeviceId ?: actor.session.deviceId
        val cleanNote = closingNote?.trim()?.takeIf { it.isNotEmpty() }

        db.withTransaction {
            val existing = dao.getActiveSessionById(sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")

            val canonical = DatabaseConstants.SessionStatus.normalizeCanonical(existing.status)
            if (canonical != DatabaseConstants.SessionStatus.OPEN) {
                throw SessionConflictException(
                    code = "SESSION_NOT_OPEN",
                    message = "Hanya sesi berstatus Berlangsung (OPEN) yang dapat ditutup. Status saat ini: ${DatabaseConstants.SessionStatus.displayLabel(canonical)}.",
                )
            }

            val visits = dao.getVisitsForSession(sessionId)
            val totalVisits = visits.size
            val completedVisits = visits.count { DatabaseConstants.VisitStatus.isCompletedLike(it.visitStatus) }
            val cancelledVisits = visits.count { DatabaseConstants.VisitStatus.isCancelledLike(it.visitStatus) }
            val unfinishedVisits = visits.count { DatabaseConstants.VisitStatus.isActiveLike(it.visitStatus) }
            val distinctParticipants = visits.map { it.participantId }.distinct().size
            val nonCancelledVisits = visits.filterNot { DatabaseConstants.VisitStatus.isCancelledLike(it.visitStatus) }

            val bayiBalitaCount = nonCancelledVisits.count {
                it.categoryAtVisit == "BAYI" || it.categoryAtVisit == "BALITA"
            }
            val ibuHamilCount = nonCancelledVisits.count { it.categoryAtVisit == "IBU_HAMIL" }
            val ibuNifasCount = nonCancelledVisits.count {
                it.categoryAtVisit == "IBU_NIFAS" || it.categoryAtVisit == "IBU_MENYUSUI" || it.categoryAtVisit == "IBU_NIFAS_MENYUSUI"
            }
            val lansiaCount = nonCancelledVisits.count { it.categoryAtVisit == "LANSIA" }

            var measurementsCount = 0
            nonCancelledVisits.forEach { v ->
                val rows = db.examinationDao().getMeasurementsForVisit(v.visitId)
                if (rows.isNotEmpty()) {
                    measurementsCount += rows.map { it.measurementGroupId ?: v.visitId }.distinct().size
                }
            }
            val examinationsCount = db.examinationDao().getExaminationsForSession(sessionId).size
            val services = db.serviceDao().getServicesWithDetailsForSession(sessionId).map { it.service }
            val servicesProvidedCount = services.count { svc ->
                val st = DatabaseConstants.ServiceStatus.normalizeCanonical(svc.serviceStatus)
                st == DatabaseConstants.ServiceStatus.COMPLETED || st == DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP
            }
            val servicesNotProvidedOrDeferredCount = services.count { svc ->
                val st = DatabaseConstants.ServiceStatus.normalizeCanonical(svc.serviceStatus)
                st == DatabaseConstants.ServiceStatus.NOT_PROVIDED || st == DatabaseConstants.ServiceStatus.DEFERRED
            }
            val followUps = db.followUpDao().getFollowUpsForSession(sessionId)
            val openFollowUpsCount = followUps.count { DatabaseConstants.FollowUpStatus.isActivePending(it.status) }
            val referrals = db.followUpDao().getAllReferrals().filter { it.sessionId == sessionId }
            val unfinishedReferralsCount = referrals.count { !DatabaseConstants.FollowUpReferralStatus.isTerminal(it.status) }
            val visitsNeedingAttentionCount = visits.count {
                DatabaseConstants.VisitStatus.isActiveLike(it.visitStatus) || it.requiresCorrection
            }

            val summary = SessionClosingSummary(
                totalVisits = totalVisits,
                completedVisits = completedVisits,
                unfinishedVisits = unfinishedVisits,
                distinctParticipantsPreserved = distinctParticipants,
                closedAtEpochMs = now,
                closingNote = cleanNote,
                cancelledVisits = cancelledVisits,
                bayiBalitaCount = bayiBalitaCount,
                ibuHamilCount = ibuHamilCount,
                ibuNifasMenyusuiCount = ibuNifasCount,
                lansiaCount = lansiaCount,
                measurementsCount = measurementsCount,
                examinationsCount = examinationsCount,
                servicesProvidedCount = servicesProvidedCount,
                servicesNotProvidedOrDeferredCount = servicesNotProvidedOrDeferredCount,
                openFollowUpsCount = openFollowUpsCount,
                unfinishedReferralsCount = unfinishedReferralsCount,
                visitsNeedingAttentionCount = visitsNeedingAttentionCount,
            )

            val nextVersion = existing.version + 1L
            val closed = existing.copy(
                status = DatabaseConstants.SessionStatus.CLOSED,
                closedAt = now,
                closedByUserId = actor.user.userId,
                closingNote = cleanNote,
                closingSummaryJson = summary.toJsonString(),
                updatedAt = now,
                updatedByUserId = actor.user.userId,
                version = nextVersion,
            )
            dao.updateSession(closed)

            val noteSummaryPart = if (unfinishedVisits > 0) {
                "$totalVisits kunjungan ($unfinishedVisits belum selesai dirangkum aman)"
            } else {
                "$totalVisits kunjungan selesai"
            }

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "posyandu_sessions",
                    recordId = sessionId,
                    action = DatabaseConstants.AuditAction.SESSION_CLOSED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = deviceId,
                    summary = "Menutup sesi '${existing.title}' (${existing.sessionCode}): $noteSummaryPart. Data peserta & pemeriksaan tetap utuh.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
            HostChangeJournalRecorder.recordSessionChange(
                db = db,
                session = closed,
                operation = DatabaseConstants.InboundChangeOperation.STATUS_CHANGE,
                actorUserId = actor.user.userId,
                originDeviceId = deviceId,
                changedAt = now,
            )
        }

        val reloaded = dao.getActiveSessionById(sessionId)!!
        return buildSummaries(listOf(reloaded), actorUserId = actor.user.userId).first()
    }

    suspend fun cancelSession(
        actorSessionToken: String,
        sessionId: String,
        cancellationReason: String,
        actorDeviceId: String? = null,
    ): SessionDetailSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SESSIONS_CANCEL,
            expectedDeviceId = actorDeviceId,
        )

        val cleanReason = cancellationReason.trim()
        require(cleanReason.length >= 3) {
            "Alasan pembatalan sesi wajib diisi minimal 3 karakter."
        }

        val db = databaseController.hostDatabase
        val dao = db.activityDao()
        val now = clock()
        val deviceId = actorDeviceId ?: actor.session.deviceId

        db.withTransaction {
            val existing = dao.getActiveSessionById(sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")

            val canonical = DatabaseConstants.SessionStatus.normalizeCanonical(existing.status)
            if (canonical != DatabaseConstants.SessionStatus.DRAFT &&
                canonical != DatabaseConstants.SessionStatus.OPEN
            ) {
                throw SessionConflictException(
                    code = "SESSION_CANNOT_CANCEL",
                    message = "Sesi berstatus '${DatabaseConstants.SessionStatus.displayLabel(canonical)}' tidak dapat dibatalkan lagi.",
                )
            }

            val nextVersion = existing.version + 1L
            val cancelled = existing.copy(
                status = DatabaseConstants.SessionStatus.CANCELLED,
                cancelledAt = now,
                cancelledByUserId = actor.user.userId,
                cancellationReason = cleanReason,
                updatedAt = now,
                updatedByUserId = actor.user.userId,
                version = nextVersion,
            )
            dao.updateSession(cancelled)

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "posyandu_sessions",
                    recordId = sessionId,
                    action = DatabaseConstants.AuditAction.SESSION_CANCELLED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = deviceId,
                    summary = "Membatalkan sesi '${existing.title}' (${existing.sessionCode}). Alasan: $cleanReason",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
            HostChangeJournalRecorder.recordSessionChange(
                db = db,
                session = cancelled,
                operation = DatabaseConstants.InboundChangeOperation.STATUS_CHANGE,
                actorUserId = actor.user.userId,
                originDeviceId = deviceId,
                changedAt = now,
            )
        }

        val reloaded = dao.getActiveSessionById(sessionId)!!
        return buildSummaries(listOf(reloaded), actorUserId = actor.user.userId).first()
    }

    suspend fun assignCadre(
        actorSessionToken: String,
        sessionId: String,
        targetUserId: String,
        assignmentRole: String = DatabaseConstants.SessionCadreRole.KADER_PELAKSANA,
        actorDeviceId: String? = null,
    ): SessionDetailSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SESSIONS_ASSIGN_CADRES,
            expectedDeviceId = actorDeviceId,
        )

        val cleanRole = assignmentRole.trim().uppercase(Locale.ROOT)
        require(DatabaseConstants.SessionCadreRole.isValid(cleanRole)) {
            "Peran penugasan sesi tidak valid: '$assignmentRole'."
        }

        val db = databaseController.hostDatabase
        val dao = db.activityDao()
        val mgmtDao = db.managementDao()
        val now = clock()
        val deviceId = actorDeviceId ?: actor.session.deviceId

        db.withTransaction {
            val existing = dao.getActiveSessionById(sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")

            val canonical = DatabaseConstants.SessionStatus.normalizeCanonical(existing.status)
            if (canonical != DatabaseConstants.SessionStatus.DRAFT &&
                canonical != DatabaseConstants.SessionStatus.OPEN
            ) {
                throw SessionConflictException(
                    code = "SESSION_IMMUTABLE_STATE",
                    message = "Penugasan kader tidak dapat diubah untuk sesi berstatus '${DatabaseConstants.SessionStatus.displayLabel(canonical)}'.",
                )
            }

            val targetUser = mgmtDao.getActiveUserById(targetUserId)
                ?: throw EntityNotFoundException("Akun kader '$targetUserId' tidak ditemukan.")
            require(targetUser.isActive && !targetUser.isDeleted) {
                "Akun '${targetUser.fullName}' tidak aktif sehingga tidak dapat ditugaskan ke sesi."
            }

            if (cleanRole == DatabaseConstants.SessionCadreRole.PENANGGUNG_JAWAB) {
                dao.demoteOtherPersonInChargeInSession(sessionId, keepUserId = targetUser.userId, updatedAt = now)
                dao.updateSession(
                    existing.copy(
                        personInChargeUserId = targetUser.userId,
                        updatedAt = now,
                        updatedByUserId = actor.user.userId,
                        version = existing.version + 1L,
                    ),
                )
            }

            upsertCadreInternal(
                dao = dao,
                sessionId = sessionId,
                userId = targetUser.userId,
                assignmentRole = cleanRole,
                actorUserId = actor.user.userId,
                now = now,
            )

            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "session_cadres",
                    recordId = "$sessionId:${targetUser.userId}",
                    action = DatabaseConstants.AuditAction.SESSION_CADRE_ASSIGNED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = deviceId,
                    summary = "Menugaskan '${targetUser.fullName}' sebagai ${DatabaseConstants.SessionCadreRole.displayLabel(cleanRole)} pada sesi '${existing.title}' (${existing.sessionCode}).",
                    createdAt = now,
                ),
            )
        }

        val reloaded = dao.getActiveSessionById(sessionId)!!
        return buildSummaries(listOf(reloaded), actorUserId = actor.user.userId).first()
    }

    suspend fun removeCadre(
        actorSessionToken: String,
        sessionId: String,
        targetUserId: String,
        actorDeviceId: String? = null,
    ): SessionDetailSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SESSIONS_ASSIGN_CADRES,
            expectedDeviceId = actorDeviceId,
        )

        val db = databaseController.hostDatabase
        val dao = db.activityDao()
        val mgmtDao = db.managementDao()
        val now = clock()
        val deviceId = actorDeviceId ?: actor.session.deviceId

        db.withTransaction {
            val existing = dao.getActiveSessionById(sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu '$sessionId' tidak ditemukan.")

            val canonical = DatabaseConstants.SessionStatus.normalizeCanonical(existing.status)
            if (canonical != DatabaseConstants.SessionStatus.DRAFT &&
                canonical != DatabaseConstants.SessionStatus.OPEN
            ) {
                throw SessionConflictException(
                    code = "SESSION_IMMUTABLE_STATE",
                    message = "Penugasan kader tidak dapat dihapus untuk sesi berstatus '${DatabaseConstants.SessionStatus.displayLabel(canonical)}'.",
                )
            }

            val cadreRecord = dao.getSessionCadreRecord(sessionId, targetUserId)
                ?: throw EntityNotFoundException("Kader tidak terdaftar pada sesi ini.")

            if (cadreRecord.isActive) {
                dao.updateSessionCadre(
                    cadreRecord.copy(
                        isActive = false,
                        removedAt = now,
                        removedByUserId = actor.user.userId,
                        updatedAt = now,
                        version = cadreRecord.version + 1L,
                    ),
                )
            }

            if (existing.personInChargeUserId == targetUserId) {
                dao.updateSession(
                    existing.copy(
                        personInChargeUserId = null,
                        updatedAt = now,
                        updatedByUserId = actor.user.userId,
                        version = existing.version + 1L,
                    ),
                )
            }

            val targetUser = mgmtDao.getActiveUserById(targetUserId)
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "session_cadres",
                    recordId = "$sessionId:$targetUserId",
                    action = DatabaseConstants.AuditAction.SESSION_CADRE_REMOVED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = deviceId,
                    summary = "Menghapus penugasan '${targetUser?.fullName ?: targetUserId}' dari sesi '${existing.title}' (${existing.sessionCode}).",
                    createdAt = now,
                ),
            )
        }

        val reloaded = dao.getActiveSessionById(sessionId)!!
        return buildSummaries(listOf(reloaded), actorUserId = actor.user.userId).first()
    }

    private suspend fun upsertCadreInternal(
        dao: com.example.data.local.host.dao.ActivityDao,
        sessionId: String,
        userId: String,
        assignmentRole: String,
        actorUserId: String,
        now: Long,
    ) {
        val existing = dao.getSessionCadreRecord(sessionId, userId)
        if (existing == null) {
            dao.upsertSessionCadre(
                SessionCadreEntity(
                    sessionCadreId = IdGenerator.newPermanentId("scd"),
                    sessionId = sessionId,
                    userId = userId,
                    assignmentRole = assignmentRole,
                    assignedByUserId = actorUserId,
                    isActive = true,
                    assignedAt = now,
                    createdAt = now,
                    updatedAt = now,
                    version = 1L,
                ),
            )
        } else {
            dao.upsertSessionCadre(
                existing.copy(
                    assignmentRole = assignmentRole,
                    assignedByUserId = actorUserId,
                    isActive = true,
                    assignedAt = now,
                    removedAt = null,
                    removedByUserId = null,
                    updatedAt = now,
                    version = existing.version + 1L,
                ),
            )
        }
    }

    private suspend fun buildSummaries(
        sessions: List<PosyanduSessionEntity>,
        actorUserId: String?,
    ): List<SessionDetailSummary> {
        if (sessions.isEmpty()) return emptyList()
        val db = databaseController.hostDatabase
        val activityDao = db.activityDao()
        val mgmtDao = db.managementDao()

        val usersById = mgmtDao.getAllNonDeletedUsers().associateBy { it.userId }
        val rolesByCode = mgmtDao.getAllActiveRoles().associateBy { it.roleCode }

        return sessions.map { session ->
            val canonicalStatus = DatabaseConstants.SessionStatus.normalizeCanonical(session.status)
            val cadreEntities = activityDao.getActiveCadresForSession(session.sessionId)
            val assignedCadres = cadreEntities.mapNotNull { entry ->
                val user = usersById[entry.userId] ?: return@mapNotNull null
                val roleDisplay = rolesByCode[user.roleCode]?.displayName
                    ?: PosMawarRbacEngine.fallbackRoleDisplayName(user.roleCode)
                SessionCadreAssignmentDetail(
                    sessionCadreId = entry.sessionCadreId,
                    sessionId = entry.sessionId,
                    userId = user.userId,
                    username = user.username,
                    fullName = user.fullName,
                    roleCode = user.roleCode,
                    roleDisplayName = roleDisplay,
                    assignmentRole = entry.assignmentRole,
                    assignedByUserId = entry.assignedByUserId,
                    assignedAt = entry.assignedAt,
                )
            }

            val totalVisits = activityDao.countVisitsInSession(session.sessionId)
            val unfinishedVisits = activityDao.countUnfinishedVisitsInSession(session.sessionId)
            val closingSummary = SessionClosingSummary.fromJsonOrNull(session.closingSummaryJson)

            val actorCadreEntry = if (!actorUserId.isNullOrBlank()) {
                assignedCadres.firstOrNull { it.userId == actorUserId }
            } else {
                null
            }
            val isPic = !actorUserId.isNullOrBlank() && session.personInChargeUserId == actorUserId
            val isActorAssigned = actorCadreEntry != null || isPic
            val actorRole = actorCadreEntry?.assignmentRole ?: if (isPic) {
                DatabaseConstants.SessionCadreRole.PENANGGUNG_JAWAB
            } else {
                null
            }

            val picName = session.personInChargeUserId?.let { usersById[it]?.fullName }
                ?: assignedCadres.firstOrNull {
                    it.assignmentRole == DatabaseConstants.SessionCadreRole.PENANGGUNG_JAWAB
                }?.fullName

            SessionDetailSummary(
                session = session,
                canonicalStatus = canonicalStatus,
                targetCategoryScopeLabel = DatabaseConstants.SessionCategoryScope.displayLabel(
                    session.targetCategoryScope,
                ),
                personInChargeName = picName,
                openedByName = session.openedByUserId?.let { usersById[it]?.fullName },
                closedByName = session.closedByUserId?.let { usersById[it]?.fullName },
                cancelledByName = session.cancelledByUserId?.let { usersById[it]?.fullName },
                assignedCadres = assignedCadres,
                totalVisitsCount = totalVisits,
                unfinishedVisitsCount = unfinishedVisits,
                closingSummary = closingSummary,
                isActorAssigned = isActorAssigned,
                actorAssignmentRole = actorRole,
            )
        }
    }

    private fun applySessionFilter(
        items: List<SessionDetailSummary>,
        filter: SessionFilterQuery,
        todayEpochMs: Long,
    ): List<SessionDetailSummary> {
        val searchClean = filter.search.trim()
        val statusClean = filter.statusFilter?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

        return items.filter { item ->
            val matchSearch = searchClean.isEmpty() ||
                item.session.title.contains(searchClean, ignoreCase = true) ||
                item.session.sessionCode.contains(searchClean, ignoreCase = true) ||
                item.session.sessionDate.contains(searchClean, ignoreCase = true) ||
                item.session.locationName.contains(searchClean, ignoreCase = true)

            val matchStatus = statusClean == null || item.canonicalStatus == statusClean
            val matchAssigned = !filter.assignedToMeOnly || item.isActorAssigned
            val matchPeriod = matchesPeriodFilter(item.session.sessionDate, filter.periodFilter, todayEpochMs)

            matchSearch && matchStatus && matchAssigned && matchPeriod
        }
    }

    private fun validateTitle(raw: String): String {
        val clean = raw.trim()
        require(clean.length >= 3) { "Judul kegiatan sesi minimal 3 karakter." }
        return clean
    }

    private fun validateLocation(raw: String): String {
        val clean = raw.trim()
        return if (clean.isEmpty()) DEFAULT_LOCATION_NAME else clean
    }

    private fun validateScope(raw: String): String {
        val clean = raw.trim().uppercase(Locale.ROOT)
        require(DatabaseConstants.SessionCategoryScope.isValid(clean)) {
            "Cakupan kategori sasaran tidak valid: '$raw'."
        }
        return clean
    }

    private suspend fun resolveUniqueSessionCode(
        requestedCode: String?,
        sessionDate: String,
        existingCheck: suspend (String) -> Boolean,
    ): String {
        val custom = requestedCode?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        if (custom != null) {
            require(custom.length in 3..40) { "Kode sesi harus 3–40 karakter." }
            require(custom.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
                "Kode sesi hanya boleh berisi huruf, angka, '-', atau '_'."
            }
            if (existingCheck(custom)) {
                throw SessionConflictException(
                    code = "DUPLICATE_SESSION_CODE",
                    message = "Kode sesi '$custom' sudah digunakan. Gunakan kode lain atau kosongkan agar dibuat otomatis.",
                )
            }
            return custom
        }

        val compactDate = sessionDate.replace("-", "")
        var seq = 1
        while (seq <= 999) {
            val candidate = String.format(Locale.US, "SES-%s-%02d", compactDate, seq)
            if (!existingCheck(candidate)) {
                return candidate
            }
            seq++
        }
        return "SES-$compactDate-${IdGenerator.newPermanentId("").takeLast(4).uppercase(Locale.ROOT)}"
    }

    companion object {
        const val DEFAULT_LOCATION_NAME = "Posyandu Mawar Indah RW 04"

        private val DATE_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")
        private val TIME_REGEX = Regex("""^([01]\d|2[0-3]):[0-5]\d$""")

        fun validateIsoDate(raw: String): String {
            val clean = raw.trim()
            require(DATE_REGEX.matches(clean)) {
                "Format tanggal kegiatan wajib YYYY-MM-DD (contoh: 2026-05-12)."
            }
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                isLenient = false
            }
            val parsed = runCatching { sdf.parse(clean) }.getOrNull()
                ?: throw IllegalArgumentException("Tanggal kegiatan '$clean' tidak valid.")
            require(sdf.format(parsed) == clean) {
                "Tanggal kegiatan '$clean' tidak valid."
            }
            return clean
        }

        fun validateTimeWindow(
            rawStart: String?,
            rawEnd: String?,
        ): Pair<String?, String?> {
            val start = rawStart?.trim()?.takeIf { it.isNotEmpty() }
            val end = rawEnd?.trim()?.takeIf { it.isNotEmpty() }
            if (start != null) {
                require(TIME_REGEX.matches(start)) {
                    "Jam mulai wajib berformat JJ:MM (contoh: 08:00)."
                }
            }
            if (end != null) {
                require(TIME_REGEX.matches(end)) {
                    "Jam selesai wajib berformat JJ:MM (contoh: 11:30)."
                }
            }
            if (start != null && end != null) {
                require(end > start) {
                    "Jam selesai ($end) harus lebih akhir daripada jam mulai ($start)."
                }
            }
            return start to end
        }

        fun matchesPeriodFilter(
            sessionDate: String,
            periodFilter: SessionPeriodFilter,
            referenceEpochMs: Long,
        ): Boolean {
            if (periodFilter == SessionPeriodFilter.SEMUA) return true
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            val parsed = runCatching { sdf.parse(sessionDate) }.getOrNull() ?: return false

            val refCal = Calendar.getInstance(Locale.US).apply { timeInMillis = referenceEpochMs }
            val targetCal = Calendar.getInstance(Locale.US).apply { time = parsed }

            return when (periodFilter) {
                SessionPeriodFilter.SEMUA -> true
                SessionPeriodFilter.HARI_INI -> {
                    refCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
                        refCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
                }

                SessionPeriodFilter.MINGGU_INI -> {
                    val startOfWeek = (refCal.clone() as Calendar).apply {
                        firstDayOfWeek = Calendar.MONDAY
                        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    val endOfWeek = (startOfWeek.clone() as Calendar).apply {
                        add(Calendar.DAY_OF_MONTH, 7)
                    }
                    val tMillis = targetCal.timeInMillis
                    tMillis >= startOfWeek.timeInMillis && tMillis < endOfWeek.timeInMillis
                }

                SessionPeriodFilter.BULAN_INI -> {
                    refCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
                        refCal.get(Calendar.MONTH) == targetCal.get(Calendar.MONTH)
                }

                SessionPeriodFilter.TAHUN_INI -> {
                    refCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR)
                }
            }
        }

        fun formatTodayIso(nowMs: Long = System.currentTimeMillis()): String {
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))
        }
    }
}

data class AssignableCadreUser(
    val userId: String,
    val username: String,
    val fullName: String,
    val roleCode: String,
    val roleDisplayName: String,
)
