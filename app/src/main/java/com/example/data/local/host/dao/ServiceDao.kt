package com.example.data.local.host.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.local.host.entity.ServiceCatalogEntity
import com.example.data.local.host.entity.ServiceDetailEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.local.host.entity.ServiceWithDetails
import kotlinx.coroutines.flow.Flow

@Dao
interface ServiceDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertService(service: ServiceEntity)

    @Update
    suspend fun updateService(service: ServiceEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertServiceDetail(detail: ServiceDetailEntity)

    @Update
    suspend fun updateServiceDetail(detail: ServiceDetailEntity)

    @Query("SELECT * FROM services WHERE service_id = :serviceId AND is_deleted = 0 LIMIT 1")
    suspend fun getServiceById(serviceId: String): ServiceEntity?

    @Transaction
    @Query("SELECT * FROM services WHERE service_id = :serviceId AND is_deleted = 0 LIMIT 1")
    suspend fun getServiceWithDetailsById(serviceId: String): ServiceWithDetails?

    @Query("SELECT * FROM services WHERE idempotency_key = :idempotencyKey AND is_deleted = 0 LIMIT 1")
    suspend fun getServiceByIdempotencyKey(idempotencyKey: String): ServiceEntity?

    @Query("SELECT * FROM services WHERE visit_id = :visitId AND is_deleted = 0 AND record_status != 'CANCELLED' ORDER BY provided_at ASC, created_at ASC")
    suspend fun getActiveServicesForVisit(visitId: String): List<ServiceEntity>

    @Transaction
    @Query("SELECT * FROM services WHERE visit_id = :visitId AND is_deleted = 0 AND record_status != 'CANCELLED' ORDER BY provided_at ASC, created_at ASC")
    suspend fun getServicesWithDetailsForVisit(visitId: String): List<ServiceWithDetails>

    @Transaction
    @Query("SELECT * FROM services WHERE visit_id = :visitId AND is_deleted = 0 AND record_status != 'CANCELLED' ORDER BY provided_at ASC, created_at ASC")
    fun observeServicesForVisit(visitId: String): Flow<List<ServiceWithDetails>>

    @Transaction
    @Query("SELECT * FROM services WHERE participant_id = :participantId AND is_deleted = 0 AND record_status != 'CANCELLED' ORDER BY provided_at DESC, created_at DESC")
    suspend fun getServicesWithDetailsForParticipant(participantId: String): List<ServiceWithDetails>

    @Transaction
    @Query("SELECT * FROM services WHERE participant_id = :participantId AND is_deleted = 0 AND record_status != 'CANCELLED' ORDER BY provided_at DESC, created_at DESC")
    fun observeServicesForParticipant(participantId: String): Flow<List<ServiceWithDetails>>

    @Transaction
    @Query("SELECT * FROM services WHERE session_id = :sessionId AND is_deleted = 0 AND record_status != 'CANCELLED' ORDER BY provided_at DESC, created_at DESC")
    suspend fun getServicesWithDetailsForSession(sessionId: String): List<ServiceWithDetails>

    @Transaction
    @Query("SELECT * FROM services WHERE session_id = :sessionId AND is_deleted = 0 AND record_status != 'CANCELLED' ORDER BY provided_at DESC, created_at DESC")
    fun observeServicesForSession(sessionId: String): Flow<List<ServiceWithDetails>>

    @Transaction
    @Query("SELECT * FROM services WHERE is_deleted = 0 AND record_status != 'CANCELLED' ORDER BY provided_at DESC, created_at DESC")
    suspend fun getAllServicesWithDetails(): List<ServiceWithDetails>

    @Query("SELECT * FROM service_details WHERE service_id = :serviceId AND is_deleted = 0 ORDER BY created_at ASC")
    suspend fun getDetailsForService(serviceId: String): List<ServiceDetailEntity>

    @Query(
        """
        UPDATE service_details
        SET is_deleted = 1,
            deleted_at = :deletedAt,
            deleted_by_user_id = :deletedByUserId,
            updated_at = :deletedAt,
            updated_by_user_id = :deletedByUserId,
            version = version + 1
        WHERE service_id = :serviceId AND is_deleted = 0
        """,
    )
    suspend fun softDeleteDetailsForService(
        serviceId: String,
        deletedAt: Long,
        deletedByUserId: String?,
    )

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCatalogItem(item: ServiceCatalogEntity)

    @Update
    suspend fun updateCatalogItem(item: ServiceCatalogEntity)

    @Query("SELECT * FROM service_catalog WHERE catalog_item_id = :catalogItemId AND is_deleted = 0 LIMIT 1")
    suspend fun getCatalogItemById(catalogItemId: String): ServiceCatalogEntity?

    @Query("SELECT * FROM service_catalog WHERE UPPER(service_code) = UPPER(:serviceCode) AND is_deleted = 0 LIMIT 1")
    suspend fun getCatalogItemByCode(serviceCode: String): ServiceCatalogEntity?

    @Query("SELECT * FROM service_catalog WHERE is_deleted = 0 ORDER BY category_group ASC, sort_order ASC, service_name ASC")
    suspend fun getAllCatalogItems(): List<ServiceCatalogEntity>

    @Query("SELECT * FROM service_catalog WHERE is_deleted = 0 ORDER BY category_group ASC, sort_order ASC, service_name ASC")
    fun observeAllCatalogItems(): Flow<List<ServiceCatalogEntity>>

    @Query(
        """
        SELECT * FROM service_catalog
        WHERE is_deleted = 0
          AND is_active = 1
          AND (category_group = :categoryGroup OR category_group = 'SEMUA')
        ORDER BY sort_order ASC, service_name ASC
        """,
    )
    suspend fun getActiveCatalogItemsForCategory(categoryGroup: String): List<ServiceCatalogEntity>
}
