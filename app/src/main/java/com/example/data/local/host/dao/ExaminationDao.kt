package com.example.data.local.host.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.local.host.entity.ExaminationEntity
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.ServiceDetailEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.local.host.entity.ServiceWithDetails
import kotlinx.coroutines.flow.Flow

@Dao
interface ExaminationDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMeasurement(measurement: MeasurementEntity)

    @Update
    suspend fun updateMeasurement(measurement: MeasurementEntity)

    @Query("SELECT * FROM measurements WHERE visit_id = :visitId AND is_deleted = 0 ORDER BY recorded_at ASC")
    suspend fun getMeasurementsForVisit(visitId: String): List<MeasurementEntity>

    @Query("SELECT * FROM measurements WHERE visit_id = :visitId AND is_deleted = 0 ORDER BY measured_at ASC, recorded_at ASC")
    fun observeMeasurementsForVisit(visitId: String): Flow<List<MeasurementEntity>>

    @Query("SELECT * FROM measurements WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY measured_at DESC, recorded_at DESC")
    suspend fun getMeasurementsForParticipant(participantId: String): List<MeasurementEntity>

    @Query("SELECT * FROM measurements WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY recorded_at DESC")
    fun observeMeasurementsForParticipant(participantId: String): Flow<List<MeasurementEntity>>

    @Query("SELECT * FROM measurements WHERE measurement_group_id = :groupId AND is_deleted = 0 ORDER BY created_at ASC")
    suspend fun getMeasurementsByGroupId(groupId: String): List<MeasurementEntity>

    @Query("SELECT * FROM measurements WHERE measurement_id = :measurementId AND is_deleted = 0 LIMIT 1")
    suspend fun getMeasurementById(measurementId: String): MeasurementEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertExamination(examination: ExaminationEntity)

    @Update
    suspend fun updateExamination(examination: ExaminationEntity)

    @Query("SELECT * FROM examinations WHERE visit_id = :visitId AND is_deleted = 0 ORDER BY examined_at ASC")
    suspend fun getExaminationsForVisit(visitId: String): List<ExaminationEntity>

    @Query("SELECT * FROM examinations WHERE visit_id = :visitId AND is_deleted = 0 ORDER BY examined_at DESC, created_at DESC LIMIT 1")
    suspend fun getLatestExaminationForVisit(visitId: String): ExaminationEntity?

    @Query("SELECT * FROM examinations WHERE visit_id = :visitId AND is_deleted = 0 ORDER BY examined_at ASC, created_at ASC")
    fun observeExaminationsForVisit(visitId: String): Flow<List<ExaminationEntity>>

    @Query("SELECT * FROM examinations WHERE examination_id = :examinationId AND is_deleted = 0 LIMIT 1")
    suspend fun getExaminationById(examinationId: String): ExaminationEntity?

    @Query("SELECT * FROM examinations WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY recorded_at DESC, examined_at DESC")
    suspend fun getExaminationsForParticipant(participantId: String): List<ExaminationEntity>

    @Query("SELECT * FROM examinations WHERE session_id = :sessionId AND is_deleted = 0 ORDER BY examined_at DESC")
    suspend fun getExaminationsForSession(sessionId: String): List<ExaminationEntity>

    @Query("SELECT * FROM examinations WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY examined_at DESC")
    fun observeExaminationsForParticipant(participantId: String): Flow<List<ExaminationEntity>>

    @Query("SELECT * FROM measurements WHERE is_deleted = 0 ORDER BY measured_at DESC, recorded_at DESC")
    suspend fun getAllMeasurements(): List<MeasurementEntity>

    @Query("SELECT * FROM examinations WHERE is_deleted = 0 ORDER BY examined_at DESC, recorded_at DESC")
    suspend fun getAllExaminations(): List<ExaminationEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertService(service: ServiceEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertServiceDetail(detail: ServiceDetailEntity)

    @Transaction
    @Query("SELECT * FROM services WHERE visit_id = :visitId AND is_deleted = 0 ORDER BY provided_at ASC")
    suspend fun getServicesWithDetailsForVisit(visitId: String): List<ServiceWithDetails>
}
