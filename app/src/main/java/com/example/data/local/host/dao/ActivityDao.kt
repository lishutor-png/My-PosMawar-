package com.example.data.local.host.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.DuplicateVisitException
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.SessionCadreEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.data.local.host.entity.VisitEventEntity
import com.example.data.local.host.entity.VisitLeaseEntity
import com.example.data.local.host.entity.VisitStationEntity
import com.example.data.local.host.entity.VisitWithClinicalRecords
import kotlinx.coroutines.flow.Flow

@Dao
interface ActivityDao {
    // --- Posyandu Sessions ---
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSession(session: PosyanduSessionEntity)

    @Update
    suspend fun updateSession(session: PosyanduSessionEntity)

    @Query("SELECT * FROM posyandu_sessions WHERE session_id = :sessionId AND is_deleted = 0 LIMIT 1")
    suspend fun getActiveSessionById(sessionId: String): PosyanduSessionEntity?

    @Query("SELECT * FROM posyandu_sessions WHERE session_code = :sessionCode AND is_deleted = 0 LIMIT 1")
    suspend fun getSessionByCode(sessionCode: String): PosyanduSessionEntity?

    @Query("SELECT * FROM posyandu_sessions WHERE closing_review_idempotency_key = :key AND is_deleted = 0 LIMIT 1")
    suspend fun getSessionByClosingReviewIdempotencyKey(key: String): PosyanduSessionEntity?

    @Query("SELECT * FROM posyandu_sessions WHERE is_deleted = 0 ORDER BY session_date DESC, created_at DESC")
    suspend fun getAllNonDeletedSessions(): List<PosyanduSessionEntity>

    @Query("SELECT * FROM posyandu_sessions ORDER BY is_deleted ASC, session_date DESC, created_at DESC")
    suspend fun getAllSessionsIncludingDeleted(): List<PosyanduSessionEntity>

    @Query("SELECT * FROM posyandu_sessions WHERE is_deleted = 0 ORDER BY session_date DESC, created_at DESC")
    fun observeActiveSessions(): Flow<List<PosyanduSessionEntity>>

    @Query(
        """
        SELECT * FROM posyandu_sessions
        WHERE is_deleted = 0
          AND status IN ('OPEN', 'TERBUKA')
        ORDER BY opened_at DESC, created_at DESC
        LIMIT 1
        """,
    )
    suspend fun getCurrentlyOpenSession(): PosyanduSessionEntity?

    @Query(
        """
        SELECT * FROM posyandu_sessions
        WHERE is_deleted = 0
          AND status IN ('OPEN', 'TERBUKA')
        ORDER BY opened_at DESC, created_at DESC
        LIMIT 1
        """,
    )
    fun observeCurrentlyOpenSession(): Flow<PosyanduSessionEntity?>

    @Query(
        """
        SELECT * FROM posyandu_sessions
        WHERE is_deleted = 0
          AND status IN ('OPEN', 'TERBUKA')
          AND session_id != :excludeSessionId
        ORDER BY opened_at DESC, created_at DESC
        """,
    )
    suspend fun getOtherOpenSessions(excludeSessionId: String): List<PosyanduSessionEntity>

    @Query("SELECT COUNT(*) FROM visits WHERE session_id = :sessionId AND is_deleted = 0")
    suspend fun countVisitsInSession(sessionId: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM visits
        WHERE session_id = :sessionId
          AND is_deleted = 0
          AND visit_status IN ('${DatabaseConstants.VisitStatus.COMPLETED}', '${DatabaseConstants.VisitStatus.SELESAI}')
        """,
    )
    suspend fun countCompletedVisitsInSession(sessionId: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM visits
        WHERE session_id = :sessionId
          AND is_deleted = 0
          AND visit_status IN (
            '${DatabaseConstants.VisitStatus.REGISTERED}',
            '${DatabaseConstants.VisitStatus.IN_PROGRESS}',
            '${DatabaseConstants.VisitStatus.MENUNGGU}',
            '${DatabaseConstants.VisitStatus.BERJALAN}'
          )
        """,
    )
    suspend fun countUnfinishedVisitsInSession(sessionId: String): Int

    @Query("SELECT COUNT(DISTINCT participant_id) FROM visits WHERE session_id = :sessionId AND is_deleted = 0")
    suspend fun countDistinctParticipantsInSession(sessionId: String): Int

    // --- Session Cadres ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSessionCadre(cadre: SessionCadreEntity)

    @Update
    suspend fun updateSessionCadre(cadre: SessionCadreEntity)

    @Query("SELECT * FROM session_cadres WHERE session_id = :sessionId AND user_id = :userId LIMIT 1")
    suspend fun getSessionCadreRecord(sessionId: String, userId: String): SessionCadreEntity?

    @Query("SELECT * FROM session_cadres WHERE session_id = :sessionId AND is_active = 1 ORDER BY assignment_role DESC, assigned_at ASC")
    suspend fun getActiveCadresForSession(sessionId: String): List<SessionCadreEntity>

    @Query("SELECT * FROM session_cadres WHERE is_active = 1 ORDER BY assigned_at ASC")
    suspend fun getAllActiveSessionCadres(): List<SessionCadreEntity>

    @Query("SELECT * FROM session_cadres WHERE is_active = 1 ORDER BY assigned_at ASC")
    fun observeAllActiveSessionCadres(): Flow<List<SessionCadreEntity>>

    @Query("SELECT session_id FROM session_cadres WHERE user_id = :userId AND is_active = 1")
    suspend fun getActiveAssignedSessionIdsForUser(userId: String): List<String>

    @Query(
        """
        UPDATE session_cadres
        SET assignment_role = '${DatabaseConstants.SessionCadreRole.KADER_PELAKSANA}',
            updated_at = :updatedAt,
            version = version + 1
        WHERE session_id = :sessionId
          AND is_active = 1
          AND assignment_role = '${DatabaseConstants.SessionCadreRole.PENANGGUNG_JAWAB}'
          AND user_id != :keepUserId
        """,
    )
    suspend fun demoteOtherPersonInChargeInSession(
        sessionId: String,
        keepUserId: String,
        updatedAt: Long,
    )

    // --- Visits ---
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertVisitRaw(visit: VisitEntity)

    @Update
    suspend fun updateVisitRaw(visit: VisitEntity)

    @Query(
        """
        SELECT * FROM visits
        WHERE session_id = :sessionId
          AND participant_id = :participantId
          AND is_deleted = 0
          AND visit_status NOT IN ('${DatabaseConstants.VisitStatus.CANCELLED}', '${DatabaseConstants.VisitStatus.BATAL}')
        LIMIT 1
        """,
    )
    suspend fun findActiveVisitInSession(sessionId: String, participantId: String): VisitEntity?

    @Query("SELECT COALESCE(MAX(queue_number), 0) FROM visits WHERE session_id = :sessionId AND is_deleted = 0")
    suspend fun getMaxQueueNumberInSession(sessionId: String): Int

    @Transaction
    suspend fun insertVisitSafe(visit: VisitEntity) {
        val existing = findActiveVisitInSession(
            sessionId = visit.sessionId,
            participantId = visit.participantId,
        )
        if (existing != null) {
            throw DuplicateVisitException(
                message = "Peserta sudah memiliki kunjungan aktif (antrean #${existing.queueNumber}) pada sesi Posyandu ini.",
                existingVisitId = existing.visitId,
            )
        }
        insertVisitRaw(visit)
    }

    @Query("SELECT * FROM visits WHERE visit_id = :visitId AND is_deleted = 0 LIMIT 1")
    suspend fun getActiveVisitById(visitId: String): VisitEntity?

    @Query("SELECT * FROM visits WHERE completion_idempotency_key = :key AND is_deleted = 0 LIMIT 1")
    suspend fun getVisitByCompletionIdempotencyKey(key: String): VisitEntity?

    @Query("SELECT * FROM visits WHERE session_id = :sessionId AND is_deleted = 0 ORDER BY queue_number ASC")
    suspend fun getVisitsForSession(sessionId: String): List<VisitEntity>

    @Query("SELECT * FROM visits WHERE is_deleted = 0 ORDER BY arrived_at DESC")
    suspend fun getAllVisits(): List<VisitEntity>

    @Query("SELECT * FROM visits WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY arrived_at DESC")
    suspend fun getVisitsForParticipant(participantId: String): List<VisitEntity>

    @Query("SELECT * FROM visits WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY arrived_at DESC")
    fun observeVisitsForParticipant(participantId: String): Flow<List<VisitEntity>>

    @Query("SELECT * FROM visits WHERE session_id = :sessionId AND is_deleted = 0 ORDER BY queue_number ASC")
    fun observeVisitsForSession(sessionId: String): Flow<List<VisitEntity>>

    @Transaction
    @Query("SELECT * FROM visits WHERE visit_id = :visitId AND is_deleted = 0 LIMIT 1")
    suspend fun getVisitWithClinicalRecords(visitId: String): VisitWithClinicalRecords?

    @Query(
        """
        UPDATE visits
        SET is_deleted = 1,
            active_registration_key = NULL,
            deleted_at = :deletedAt,
            deleted_by_user_id = :deletedByUserId,
            updated_at = :updatedAt,
            updated_by_user_id = :deletedByUserId,
            version = version + 1
        WHERE visit_id = :visitId AND is_deleted = 0
        """,
    )
    suspend fun softDeleteVisit(
        visitId: String,
        deletedAt: Long,
        deletedByUserId: String?,
        updatedAt: Long,
    ): Int

    // --- Stations & Events ---
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertVisitStation(station: VisitStationEntity)

    @Update
    suspend fun updateVisitStation(station: VisitStationEntity)

    @Query("SELECT * FROM visit_stations WHERE visit_id = :visitId AND is_deleted = 0 ORDER BY stage_order ASC, created_at ASC")
    fun observeStationsForVisit(visitId: String): Flow<List<VisitStationEntity>>

    @Query("SELECT * FROM visit_stations WHERE visit_id = :visitId AND is_deleted = 0 ORDER BY stage_order ASC, created_at ASC")
    suspend fun getStationsForVisit(visitId: String): List<VisitStationEntity>

    @Query(
        """
        SELECT * FROM visit_stations
        WHERE visit_id = :visitId
          AND station_code = :stationCode
          AND is_deleted = 0
        ORDER BY created_at DESC
        LIMIT 1
        """,
    )
    suspend fun getStationForVisitAndCode(visitId: String, stationCode: String): VisitStationEntity?

    @Query(
        """
        SELECT * FROM visit_stations
        WHERE session_id = :sessionId
          AND station_code = :stationCode
          AND is_deleted = 0
        ORDER BY queue_number ASC, created_at ASC
        """,
    )
    suspend fun getStationsForSessionAndCode(sessionId: String, stationCode: String): List<VisitStationEntity>

    @Query(
        """
        SELECT * FROM visit_stations
        WHERE session_id = :sessionId
          AND is_deleted = 0
        ORDER BY stage_order ASC, queue_number ASC, created_at ASC
        """,
    )
    suspend fun getStationsForSession(sessionId: String): List<VisitStationEntity>

    @Query(
        """
        SELECT * FROM visit_stations
        WHERE session_id = :sessionId
          AND is_deleted = 0
        ORDER BY stage_order ASC, queue_number ASC, created_at ASC
        """,
    )
    fun observeStationsForSession(sessionId: String): Flow<List<VisitStationEntity>>

    @Query(
        """
        SELECT COALESCE(MAX(queue_number), 0) FROM visit_stations
        WHERE session_id = :sessionId
          AND station_code = :stationCode
          AND is_deleted = 0
        """,
    )
    suspend fun getMaxStationQueueNumber(sessionId: String, stationCode: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertVisitEvent(event: VisitEventEntity)

    @Query("SELECT * FROM visit_events WHERE visit_id = :visitId ORDER BY occurred_at ASC, created_at ASC")
    suspend fun getEventsForVisit(visitId: String): List<VisitEventEntity>

    @Query("SELECT * FROM visit_events WHERE visit_id = :visitId ORDER BY occurred_at ASC, created_at ASC")
    fun observeEventsForVisit(visitId: String): Flow<List<VisitEventEntity>>

    // --- Visit Leases (Tahap 7B-1) ---
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertVisitLease(lease: VisitLeaseEntity)

    @Update
    suspend fun updateVisitLease(lease: VisitLeaseEntity)

    @Query("SELECT * FROM visit_leases WHERE visit_id = :visitId AND is_active = 1 LIMIT 1")
    suspend fun getActiveLeaseForVisit(visitId: String): VisitLeaseEntity?

    @Query("SELECT * FROM visit_leases WHERE visit_id = :visitId ORDER BY claimed_at DESC")
    suspend fun getLeasesForVisit(visitId: String): List<VisitLeaseEntity>

    @Query("SELECT * FROM visit_leases WHERE session_id = :sessionId AND is_active = 1 ORDER BY claimed_at ASC")
    suspend fun getActiveLeasesForSession(sessionId: String): List<VisitLeaseEntity>

    @Query("SELECT * FROM visit_leases WHERE session_id = :sessionId AND is_active = 1 ORDER BY claimed_at ASC")
    fun observeActiveLeasesForSession(sessionId: String): Flow<List<VisitLeaseEntity>>

    @Query("SELECT * FROM visit_leases WHERE is_active = 1 AND expires_at <= :nowMillis ORDER BY expires_at ASC")
    suspend fun getExpiredActiveLeases(nowMillis: Long): List<VisitLeaseEntity>
}
