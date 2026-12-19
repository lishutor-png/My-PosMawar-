package com.example.data.local.host.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.host.entity.ChildEntity
import com.example.data.local.host.entity.ElderlyEntity
import com.example.data.local.host.entity.MotherEntity
import com.example.data.local.host.entity.PregnancyEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPregnancy(pregnancy: PregnancyEntity)

    @Update
    suspend fun updatePregnancy(pregnancy: PregnancyEntity)

    @Query("SELECT * FROM pregnancies WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY pregnancy_order DESC")
    fun observePregnanciesForParticipant(participantId: String): Flow<List<PregnancyEntity>>

    @Query("SELECT * FROM pregnancies WHERE participant_id = :participantId AND is_deleted = 0 ORDER BY pregnancy_order DESC")
    suspend fun getPregnanciesForParticipant(participantId: String): List<PregnancyEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMother(mother: MotherEntity)

    @Update
    suspend fun updateMother(mother: MotherEntity)

    @Query("SELECT * FROM mothers WHERE participant_id = :participantId AND is_deleted = 0 LIMIT 1")
    suspend fun getActiveMotherProfile(participantId: String): MotherEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertChild(child: ChildEntity)

    @Update
    suspend fun updateChild(child: ChildEntity)

    @Query("SELECT * FROM children WHERE participant_id = :participantId AND is_deleted = 0 LIMIT 1")
    suspend fun getActiveChildProfile(participantId: String): ChildEntity?

    @Query("SELECT * FROM children WHERE mother_participant_id = :motherParticipantId AND is_deleted = 0")
    fun observeChildrenOfMother(motherParticipantId: String): Flow<List<ChildEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertElderly(elderly: ElderlyEntity)

    @Update
    suspend fun updateElderly(elderly: ElderlyEntity)

    @Query("SELECT * FROM elderly WHERE participant_id = :participantId AND is_deleted = 0 LIMIT 1")
    suspend fun getActiveElderlyProfile(participantId: String): ElderlyEntity?
}
