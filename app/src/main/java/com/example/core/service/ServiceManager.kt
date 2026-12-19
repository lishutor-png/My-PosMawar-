package com.example.core.service

import androidx.room.withTransaction
import com.example.core.auth.AuthorizationException
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.examination.ExaminationJsonCodec
import com.example.core.measurement.MeasurementManager
import com.example.core.measurement.MeasurementRecordSummary
import com.example.core.measurement.MeasurementValidationEngine
import com.example.core.model.ParticipantCategory
import com.example.core.visit.VisitConflictException
import com.example.core.visit.VisitLeaseSummary
import com.example.core.visit.VisitQueueManager
import com.example.data.local.HostDatabaseController
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.common.EntityNotFoundException
import com.example.data.local.common.IdGenerator
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.ServiceCatalogEntity
import com.example.data.local.host.entity.ServiceDetailEntity
import com.example.data.local.host.entity.ServiceEntity
import com.example.data.local.host.entity.ServiceWithDetails
import com.example.data.local.host.entity.VisitEventEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import java.util.Locale

/**
 * Pengelola domain Meja Layanan Posyandu (`SERVICE`, Tahap 7B-4).
 *
 * Seluruh katalog layanan, pencatatan layanan/edukasi/bantuan/penundaan/tidak-diberikan/tindak-lanjut,
 * validasi kewenangan petugas, klaim meja layanan, penyelesaian tahap kunjungan, dan ringkasan sesi
 * diproses di Host.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ServiceManager(
    private val databaseController: HostDatabaseController,
    private val userAuthManager: UserAuthAccountManager,
    private val visitQueueManager: VisitQueueManager,
    private val measurementManager: MeasurementManager,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    fun observeVisitServices(visitId: String): Flow<List<ServiceRecordSummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.serviceDao().observeServicesForVisit(visitId).map { rows ->
                rows.map { toRecordSummary(db, it) }
            }
        }
    }

    fun observeParticipantServices(participantId: String): Flow<List<ServiceRecordSummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.serviceDao().observeServicesForParticipant(participantId).map { rows ->
                rows.map { toRecordSummary(db, it) }
            }
        }
    }

    fun observeCatalog(): Flow<List<ServiceCatalogItemSummary>> {
        return databaseController.hostDatabaseFlow.flatMapLatest { db ->
            db.serviceDao().observeAllCatalogItems().map { rows ->
                rows.map(::toCatalogSummary)
            }
        }
    }

    suspend fun getCatalog(
        actorSessionToken: String,
        categoryGroup: String? = null,
        includeInactive: Boolean = false,
        actorDeviceId: String? = null,
    ): List<ServiceCatalogItemSummary> {
        userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.SERVICES_VIEW,
                PosMawarPermission.SERVICES_CREATE,
                PosMawarPermission.SERVICES_MANAGE_CATALOG,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val cleanGroup = categoryGroup?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val items = databaseController.hostDatabase.serviceDao().getAllCatalogItems()
        return items
            .asSequence()
            .filter { includeInactive || it.isActive }
            .filter {
                cleanGroup == null ||
                    cleanGroup == DatabaseConstants.SessionCategoryScope.SEMUA ||
                    it.categoryGroup == cleanGroup ||
                    it.categoryGroup == DatabaseConstants.SessionCategoryScope.SEMUA
            }
            .map(::toCatalogSummary)
            .toList()
    }

    suspend fun createCatalogItem(
        actorSessionToken: String,
        payload: CatalogUpsertPayload,
        actorDeviceId: String? = null,
    ): ServiceCatalogItemSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SERVICES_MANAGE_CATALOG,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val validated = ServiceValidationEngine.validateCatalogPayload(payload)
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var createdId: String

        db.withTransaction {
            val dup = db.serviceDao().getCatalogItemByCode(validated.serviceCode)
            if (dup != null) {
                throw VisitConflictException(
                    code = "DUPLICATE_CATALOG_CODE",
                    message = "Kode layanan '${validated.serviceCode}' sudah ada di katalog.",
                    blockingId = dup.catalogItemId,
                )
            }
            createdId = IdGenerator.newPermanentId("svc_cat")
            db.serviceDao().insertCatalogItem(
                ServiceCatalogEntity(
                    catalogItemId = createdId,
                    serviceCode = validated.serviceCode,
                    serviceName = validated.serviceName,
                    categoryGroup = validated.categoryGroup,
                    serviceKind = validated.serviceKind,
                    description = validated.description,
                    defaultUnit = validated.defaultUnit,
                    requiresAuthorizedClinicalRole = validated.requiresAuthorizedClinicalRole,
                    sortOrder = validated.sortOrder,
                    isActive = validated.isActive,
                    isDeleted = false,
                    createdAt = now,
                    updatedAt = now,
                    createdByUserId = actor.user.userId,
                    updatedByUserId = actor.user.userId,
                    version = 1L,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "service_catalog",
                    recordId = createdId,
                    action = DatabaseConstants.AuditAction.SERVICE_CATALOG_CREATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Item katalog layanan '${validated.serviceName}' (${validated.categoryGroup}) dibuat oleh '${actor.user.fullName}'.",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
        }

        val entity = db.serviceDao().getCatalogItemById(createdId)
            ?: throw EntityNotFoundException("Item katalog layanan tidak ditemukan setelah disimpan.")
        return toCatalogSummary(entity)
    }

    suspend fun updateCatalogItem(
        actorSessionToken: String,
        catalogItemId: String,
        payload: CatalogUpsertPayload,
        actorDeviceId: String? = null,
    ): ServiceCatalogItemSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SERVICES_MANAGE_CATALOG,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val validated = ServiceValidationEngine.validateCatalogPayload(payload)
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            val existing = db.serviceDao().getCatalogItemById(catalogItemId)
                ?: throw EntityNotFoundException("Item katalog layanan tidak ditemukan.")
            val dup = db.serviceDao().getCatalogItemByCode(validated.serviceCode)
            if (dup != null && dup.catalogItemId != existing.catalogItemId) {
                throw VisitConflictException(
                    code = "DUPLICATE_CATALOG_CODE",
                    message = "Kode layanan '${validated.serviceCode}' sudah digunakan item katalog lain.",
                    blockingId = dup.catalogItemId,
                )
            }
            val nextVersion = existing.version + 1L
            db.serviceDao().updateCatalogItem(
                existing.copy(
                    serviceCode = validated.serviceCode,
                    serviceName = validated.serviceName,
                    categoryGroup = validated.categoryGroup,
                    serviceKind = validated.serviceKind,
                    description = validated.description,
                    defaultUnit = validated.defaultUnit,
                    requiresAuthorizedClinicalRole = validated.requiresAuthorizedClinicalRole,
                    sortOrder = validated.sortOrder,
                    isActive = validated.isActive,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "service_catalog",
                    recordId = existing.catalogItemId,
                    action = DatabaseConstants.AuditAction.SERVICE_CATALOG_UPDATED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Item katalog '${validated.serviceName}' diperbarui oleh '${actor.user.fullName}'.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        val updated = db.serviceDao().getCatalogItemById(catalogItemId)
            ?: throw EntityNotFoundException("Item katalog layanan tidak ditemukan.")
        return toCatalogSummary(updated)
    }

    suspend fun toggleCatalogItemActive(
        actorSessionToken: String,
        catalogItemId: String,
        isActive: Boolean,
        actorDeviceId: String? = null,
    ): ServiceCatalogItemSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SERVICES_MANAGE_CATALOG,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            val existing = db.serviceDao().getCatalogItemById(catalogItemId)
                ?: throw EntityNotFoundException("Item katalog layanan tidak ditemukan.")
            val nextVersion = existing.version + 1L
            db.serviceDao().updateCatalogItem(
                existing.copy(
                    isActive = isActive,
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "service_catalog",
                    recordId = existing.catalogItemId,
                    action = DatabaseConstants.AuditAction.SERVICE_CATALOG_STATUS_CHANGED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Status katalog '${existing.serviceName}' diubah menjadi ${if (isActive) "Aktif" else "Nonaktif"} oleh '${actor.user.fullName}'.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        val updated = db.serviceDao().getCatalogItemById(catalogItemId)
            ?: throw EntityNotFoundException("Item katalog layanan tidak ditemukan.")
        return toCatalogSummary(updated)
    }

    suspend fun getFormContext(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String? = null,
    ): ServiceFormContext {
        val actor = userAuthManager.requireValidActorWithAnyPermission(
            sessionToken = actorSessionToken,
            requiredPermissions = listOf(
                PosMawarPermission.SERVICES_VIEW,
                PosMawarPermission.SERVICES_CREATE,
                PosMawarPermission.SERVICES_EDIT,
            ),
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)
        }

        val visit = db.activityDao().getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
        val session = db.activityDao().getActiveSessionById(visit.sessionId)
            ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")
        val participant = db.identityDao().getParticipantByIdIncludingDeleted(visit.participantId)
            ?: throw EntityNotFoundException("Peserta tidak ditemukan.")

        val category = visit.categoryAtVisit
        val group = ServiceCategoryGroup.fromParticipantCategory(category)
        val ageCalc = MeasurementValidationEngine.calculateAgeAtDate(participant.birthDate, now)

        val measurementRef = loadReadOnlyMeasurementForVisit(
            actorSessionToken = actorSessionToken,
            visitId = visit.visitId,
            actorDeviceId = resolvedDeviceId,
        )
        val examRef = loadReadOnlyExaminationForVisit(db, visit.visitId)
        val examStation = db.activityDao().getStationForVisitAndCode(
            visit.visitId,
            DatabaseConstants.VisitStage.EXAMINATION,
        )
        val examCompleted = examStation?.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED

        val activeLeaseEntity = db.activityDao().getActiveLeaseForVisit(visit.visitId)
        val leaseSummary = if (activeLeaseEntity != null) {
            val userMap = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
            val deviceMap = db.managementDao().getActiveDevices().associateBy { it.deviceId }
            VisitLeaseSummary(
                leaseId = activeLeaseEntity.leaseId,
                visitId = activeLeaseEntity.visitId,
                sessionId = activeLeaseEntity.sessionId,
                stationType = activeLeaseEntity.stationType,
                stationLabel = DatabaseConstants.VisitStage.displayLabel(activeLeaseEntity.stationType),
                userId = activeLeaseEntity.userId,
                userName = userMap[activeLeaseEntity.userId]?.fullName ?: activeLeaseEntity.userId,
                deviceId = activeLeaseEntity.deviceId,
                deviceName = deviceMap[activeLeaseEntity.deviceId]?.deviceName,
                claimedAt = activeLeaseEntity.claimedAt,
                expiresAt = activeLeaseEntity.expiresAt,
                lastRenewedAt = activeLeaseEntity.lastRenewedAt,
                releasedAt = activeLeaseEntity.releasedAt,
                releaseReason = activeLeaseEntity.releaseReason,
                isActive = activeLeaseEntity.isActive,
            )
        } else {
            null
        }

        val isOwner = leaseSummary != null &&
            leaseSummary.stationType == DatabaseConstants.VisitStage.SERVICE &&
            leaseSummary.userId == actor.user.userId &&
            leaseSummary.deviceId == resolvedDeviceId

        val catalogItems = db.serviceDao().getActiveCatalogItemsForCategory(group.name).map(::toCatalogSummary)
        val existingServices = db.serviceDao().getServicesWithDetailsForVisit(visit.visitId).map { toRecordSummary(db, it) }

        return ServiceFormContext(
            visitId = visit.visitId,
            sessionId = session.sessionId,
            sessionCode = session.sessionCode,
            sessionTitle = session.title,
            sessionStatus = DatabaseConstants.SessionStatus.normalizeCanonical(session.status),
            participantId = participant.participantId,
            participantCode = participant.participantCode,
            participantName = participant.fullName,
            gender = participant.gender,
            birthDate = participant.birthDate,
            categoryAtVisit = category,
            categoryLabel = MeasurementManager.categoryDisplayLabel(category),
            categoryGroup = group,
            ageDisplayText = ageCalc?.displayText,
            measurementReference = measurementRef,
            examinationReference = examRef,
            currentStage = visit.currentStage,
            visitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus),
            examinationCompleted = examCompleted,
            actorUserId = actor.user.userId,
            actorName = actor.user.fullName,
            actorRoleCode = actor.permissions.roleCode,
            activeLease = leaseSummary,
            isLeaseOwnedByActor = isOwner,
            canView = actor.permissions.hasPermission(PosMawarPermission.SERVICES_VIEW),
            canCreate = actor.permissions.hasPermission(PosMawarPermission.SERVICES_CREATE),
            canEdit = actor.permissions.hasPermission(PosMawarPermission.SERVICES_EDIT),
            canComplete = actor.permissions.hasPermission(PosMawarPermission.SERVICES_COMPLETE),
            canRecordProduct = actor.permissions.hasPermission(PosMawarPermission.SERVICES_RECORD_PRODUCT),
            canRecordFollowUp = actor.permissions.hasPermission(PosMawarPermission.SERVICES_RECORD_FOLLOW_UP),
            canManageCatalog = actor.permissions.hasPermission(PosMawarPermission.SERVICES_MANAGE_CATALOG),
            hasClinicalProductAuthority = ServiceValidationEngine.hasClinicalProductAuthority(actor.permissions),
            catalogItems = catalogItems,
            existingServices = existingServices,
            hostCurrentTimeMs = now,
        )
    }

    suspend fun getServicesForVisit(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String? = null,
    ): List<ServiceRecordSummary> {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SERVICES_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        db.activityDao().getActiveVisitById(visitId)
            ?: throw EntityNotFoundException("Kunjungan tidak ditemukan.")
        return db.serviceDao().getServicesWithDetailsForVisit(visitId).map { toRecordSummary(db, it) }
    }

    suspend fun getServiceDetail(
        actorSessionToken: String,
        serviceId: String,
        actorDeviceId: String? = null,
    ): ServiceRecordSummary {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SERVICES_VIEW,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val cleanId = serviceId.trim()
        val withDetails = db.serviceDao().getServiceWithDetailsById(cleanId)
            ?: db.serviceDao().getServicesWithDetailsForVisit(cleanId).lastOrNull()
            ?: throw EntityNotFoundException("Catatan layanan Posyandu tidak ditemukan.")
        return toRecordSummary(db, withDetails)
    }

    suspend fun getParticipantServiceHistory(
        actorSessionToken: String,
        participantId: String,
        fromDateIso: String? = null,
        toDateIso: String? = null,
        actorDeviceId: String? = null,
    ): ParticipantServiceHistoryBundle {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SERVICES_VIEW_HISTORY,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val participant = db.identityDao().getParticipantByIdIncludingDeleted(participantId)
            ?: throw EntityNotFoundException("Peserta tidak ditemukan.")
        var summaries = db.serviceDao().getServicesWithDetailsForParticipant(participantId)
            .map { toRecordSummary(db, it) }
            .sortedByDescending { it.providedAt }

        val cleanFrom = fromDateIso?.trim()?.takeIf { it.isNotEmpty() }
        val cleanTo = toDateIso?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanFrom != null || cleanTo != null) {
            summaries = summaries.filter { rec ->
                val dateStr = rec.sessionDate.takeIf { it.isNotBlank() }
                    ?: MeasurementValidationEngine.formatDateIso(rec.providedAt)
                (cleanFrom == null || dateStr >= cleanFrom) &&
                    (cleanTo == null || dateStr <= cleanTo)
            }
        }

        return ParticipantServiceHistoryBundle(
            participantId = participant.participantId,
            participantCode = participant.participantCode,
            participantName = participant.fullName,
            currentCategory = participant.primaryCategory,
            currentCategoryLabel = MeasurementManager.categoryDisplayLabel(participant.primaryCategory),
            gender = participant.gender,
            birthDate = participant.birthDate,
            records = summaries,
        )
    }

    suspend fun getSessionServiceSummary(
        actorSessionToken: String,
        sessionId: String,
        actorDeviceId: String? = null,
    ): SessionServiceSummaryBundle {
        userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SERVICES_VIEW_HISTORY,
            expectedDeviceId = actorDeviceId,
        )
        val db = databaseController.hostDatabase
        val session = db.activityDao().getActiveSessionById(sessionId)
            ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")

        val records = db.serviceDao().getServicesWithDetailsForSession(session.sessionId)
            .map { toRecordSummary(db, it) }
            .sortedByDescending { it.providedAt }
        val visits = db.activityDao().getVisitsForSession(session.sessionId)
        val completedVisits = visits.count {
            DatabaseConstants.VisitStatus.normalizeCanonical(it.visitStatus) == DatabaseConstants.VisitStatus.COMPLETED
        }

        val byCat = records.groupBy { it.categoryGroup }.entries
            .map { (group, list) ->
                SessionServiceCategoryCount(
                    categoryGroup = group.name,
                    categoryLabel = group.displayLabel,
                    total = list.size,
                )
            }
            .sortedBy { it.categoryGroup }

        val byStatus = records.groupBy { it.serviceStatus }.entries
            .map { (status, list) ->
                SessionServiceStatusCount(
                    serviceStatus = status,
                    statusLabel = DatabaseConstants.ServiceStatus.displayLabel(status),
                    total = list.size,
                )
            }
            .sortedBy { it.serviceStatus }

        return SessionServiceSummaryBundle(
            sessionId = session.sessionId,
            sessionCode = session.sessionCode,
            sessionTitle = session.title,
            sessionDate = session.sessionDate,
            sessionStatus = DatabaseConstants.SessionStatus.normalizeCanonical(session.status),
            totalServiceRecords = records.size,
            uniqueParticipantsServed = records.map { it.participantId }.distinct().size,
            completedVisitsCount = completedVisits,
            productAidCount = records.count {
                it.recordingKind == DatabaseConstants.ServiceRecordingKind.PRODUCT_AID || !it.productName.isNullOrBlank()
            },
            educationCounselingCount = records.count {
                it.recordingKind == DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING
            },
            notProvidedCount = records.count {
                it.serviceStatus == DatabaseConstants.ServiceStatus.NOT_PROVIDED
            },
            deferredCount = records.count {
                it.serviceStatus == DatabaseConstants.ServiceStatus.DEFERRED
            },
            followUpCount = records.count {
                it.serviceStatus == DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP ||
                    (!it.followUpStatus.isNullOrBlank() && it.followUpStatus != DatabaseConstants.ServiceFollowUpStatus.NONE)
            },
            byCategory = byCat,
            byStatus = byStatus,
            records = records,
        )
    }

    /**
     * Mencatat layanan baru pada kunjungan aktif saat berada di tahap `SERVICE` dengan lease aktif.
     * Mendukung `idempotencyKey` serta pencegahan pencatatan ganda identik pada kunjungan yang sama.
     */
    suspend fun saveVisitService(
        actorSessionToken: String,
        visitId: String,
        payload: ServiceInputPayload,
        expectedParticipantId: String? = null,
        expectedSessionId: String? = null,
        actorDeviceId: String? = null,
    ): ServiceRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SERVICES_CREATE,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        val cleanIdempotency = payload.idempotencyKey?.trim()?.takeIf { it.isNotEmpty() }
        lateinit var savedServiceId: String

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)

            if (cleanIdempotency != null) {
                val existingByIdem = db.serviceDao().getServiceByIdempotencyKey(cleanIdempotency)
                if (existingByIdem != null) {
                    if (existingByIdem.visitId != visitId) {
                        throw VisitConflictException(
                            code = "IDEMPOTENCY_CONFLICT",
                            message = "Kunci idempotency sudah dipakai untuk kunjungan lain.",
                            blockingId = existingByIdem.serviceId,
                        )
                    }
                    savedServiceId = existingByIdem.serviceId
                    return@withTransaction
                }
            }

            val visit = db.activityDao().getActiveVisitById(visitId)
                ?: throw EntityNotFoundException("Kunjungan tidak ditemukan. Layanan wajib terhubung ke kunjungan aktif.")
            val canonicalVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            if (canonicalVisitStatus == DatabaseConstants.VisitStatus.COMPLETED ||
                canonicalVisitStatus == DatabaseConstants.VisitStatus.CANCELLED
            ) {
                throw VisitConflictException(
                    code = "VISIT_NOT_ACTIVE",
                    message = "Kunjungan sudah berstatus ${DatabaseConstants.VisitStatus.displayLabel(canonicalVisitStatus)}.",
                )
            }
            if (!expectedParticipantId.isNullOrBlank() && expectedParticipantId.trim() != visit.participantId) {
                throw IllegalArgumentException("Identitas peserta tidak cocok dengan kunjungan target.")
            }
            if (!expectedSessionId.isNullOrBlank() && expectedSessionId.trim() != visit.sessionId) {
                throw IllegalArgumentException("Sesi Posyandu tidak cocok dengan sesi kunjungan.")
            }

            val session = db.activityDao().getActiveSessionById(visit.sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu tidak ditemukan.")
            if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                throw VisitConflictException(
                    code = "SESSION_NOT_OPEN",
                    message = "Layanan hanya dapat dicatat pada sesi berstatus Terbuka (OPEN).",
                )
            }

            val examStation = db.activityDao().getStationForVisitAndCode(
                visit.visitId,
                DatabaseConstants.VisitStage.EXAMINATION,
            )
            if (examStation == null || examStation.queueStatus != DatabaseConstants.StationQueueStatus.COMPLETED) {
                throw VisitConflictException(
                    code = "EXAMINATION_NOT_COMPLETED",
                    message = "Tahap Pemeriksaan Kesehatan harus diselesaikan sebelum mencatat layanan pada Meja Layanan.",
                )
            }

            val serviceStation = db.activityDao().getStationForVisitAndCode(
                visit.visitId,
                DatabaseConstants.VisitStage.SERVICE,
            )
            if (serviceStation == null ||
                visit.currentStage != DatabaseConstants.VisitStage.SERVICE ||
                serviceStation.queueStatus == DatabaseConstants.StationQueueStatus.COMPLETED ||
                serviceStation.queueStatus == DatabaseConstants.StationQueueStatus.CANCELLED
            ) {
                throw VisitConflictException(
                    code = "INVALID_STAGE_FOR_SERVICE",
                    message = "Layanan hanya dapat dicatat saat kunjungan berada pada Meja Layanan (tahap saat ini: ${DatabaseConstants.VisitStage.displayLabel(visit.currentStage)}).",
                )
            }

            val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
            if (activeLease == null || activeLease.stationType != DatabaseConstants.VisitStage.SERVICE) {
                throw VisitConflictException(
                    code = "LEASE_REQUIRED",
                    message = "Klaim kunjungan pada Meja Layanan terlebih dahulu sebelum mencatat layanan Posyandu.",
                )
            }
            if (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId) {
                val holder = db.managementDao().getActiveUserById(activeLease.userId)?.fullName ?: activeLease.userId
                throw VisitConflictException(
                    code = "VISIT_LOCKED_BY_OTHER",
                    message = "Kunjungan sedang diklaim oleh $holder. Hanya pemegang klaim aktif yang dapat mencatat layanan.",
                    blockingId = activeLease.leaseId,
                )
            }

            db.identityDao().getActiveParticipantById(visit.participantId)
                ?: throw EntityNotFoundException("Peserta tidak ditemukan atau sudah diarsipkan.")

            val catalogItem = payload.catalogItemId?.trim()?.takeIf { it.isNotEmpty() }?.let { cid ->
                db.serviceDao().getCatalogItemById(cid)
                    ?: throw EntityNotFoundException("Item katalog layanan '$cid' tidak ditemukan.")
            } ?: payload.serviceCode?.trim()?.takeIf { it.isNotEmpty() }?.let { code ->
                db.serviceDao().getCatalogItemByCode(code)
            }

            val validated = try {
                ServiceValidationEngine.checkAndValidateService(
                    categoryCode = visit.categoryAtVisit,
                    payload = payload,
                    catalogItem = catalogItem,
                    actorPermissions = actor.permissions,
                    nowMs = now,
                )
            } catch (ex: AuthorizationException) {
                userAuthManager.logUnauthorizedAccessAttempt(
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    actionTarget = "services.authority",
                    reason = ex.message,
                )
                throw ex
            }

            val existingForVisit = db.serviceDao().getActiveServicesForVisit(visit.visitId)
            val duplicateService = existingForVisit.firstOrNull {
                val existingCode = (it.serviceCode ?: it.serviceType).trim().uppercase(Locale.ROOT)
                existingCode == validated.serviceCode &&
                    it.recordingKind == validated.recordingKind
            }
            if (duplicateService != null) {
                throw VisitConflictException(
                    code = "DUPLICATE_SERVICE_RECORD",
                    message = "Layanan '${validated.serviceName}' (${DatabaseConstants.ServiceRecordingKind.displayLabel(validated.recordingKind)}) sudah tercatat pada kunjungan ini. Gunakan koreksi/ubah layanan bila perlu memperbarui.",
                    blockingId = duplicateService.serviceId,
                )
            }

            savedServiceId = IdGenerator.newPermanentId("svc")
            val isTerminalCompleted = DatabaseConstants.ServiceStatus.isTerminalOutcome(validated.serviceStatus)
            val entity = ServiceEntity(
                serviceId = savedServiceId,
                visitId = visit.visitId,
                participantId = visit.participantId,
                serviceType = validated.serviceType,
                serviceStatus = validated.serviceStatus,
                providedAt = validated.providedAt,
                providedByUserId = actor.user.userId,
                isDeleted = false,
                createdAt = now,
                updatedAt = now,
                createdByUserId = actor.user.userId,
                updatedByUserId = actor.user.userId,
                version = 1L,
                sessionId = visit.sessionId,
                categoryAtService = visit.categoryAtVisit,
                deviceId = resolvedDeviceId,
                catalogItemId = validated.catalogItemId,
                serviceCode = validated.serviceCode,
                serviceName = validated.serviceName,
                serviceDescription = validated.serviceDescription,
                recordingKind = validated.recordingKind,
                providerNameSnapshot = actor.user.fullName,
                notes = validated.notes,
                notProvidedReason = validated.notProvidedReason,
                deferralReason = validated.deferralReason,
                productName = validated.productName,
                productQuantity = validated.productQuantity,
                productUnit = validated.productUnit,
                productGivenAt = validated.productGivenAt,
                followUpReason = validated.followUpReason,
                followUpType = validated.followUpType,
                followUpSuggestedByUserId = if (validated.hasFollowUpData) actor.user.userId else null,
                followUpSuggestedByName = if (validated.hasFollowUpData) actor.user.fullName else null,
                followUpPlannedDate = validated.followUpPlannedDate,
                followUpStatus = validated.followUpStatus,
                followUpNotes = validated.followUpNotes,
                completedAt = if (isTerminalCompleted) now else null,
                completedByUserId = if (isTerminalCompleted) actor.user.userId else null,
                recordStatus = DatabaseConstants.ServiceRecordStatus.ACTIVE,
                idempotencyKey = cleanIdempotency,
            )
            db.serviceDao().insertService(entity)

            validated.extraDetails.forEach { d ->
                db.serviceDao().insertServiceDetail(
                    ServiceDetailEntity(
                        serviceDetailId = IdGenerator.newPermanentId("svcd"),
                        serviceId = savedServiceId,
                        detailKey = d.key,
                        detailValue = d.value,
                        unit = d.unit,
                        isDeleted = false,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actor.user.userId,
                        updatedByUserId = actor.user.userId,
                        version = 1L,
                    ),
                )
            }

            val visitEventType = when (validated.serviceStatus) {
                DatabaseConstants.ServiceStatus.NOT_PROVIDED -> DatabaseConstants.VisitEventType.SERVICE_NOT_PROVIDED
                DatabaseConstants.ServiceStatus.DEFERRED -> DatabaseConstants.VisitEventType.SERVICE_DEFERRED
                DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP -> DatabaseConstants.VisitEventType.SERVICE_FOLLOW_UP_DIRECTED
                else -> DatabaseConstants.VisitEventType.SERVICE_RECORDED
            }
            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = visitEventType,
                    eventDetail = "Layanan '${validated.serviceName}' (${DatabaseConstants.ServiceStatus.displayLabel(validated.serviceStatus)}) dicatat oleh ${actor.user.fullName}.",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = visit.sessionId,
                    previousStatus = serviceStation.queueStatus,
                    newStatus = validated.serviceStatus,
                    stationType = DatabaseConstants.VisitStage.SERVICE,
                ),
            )

            val auditAction = when {
                validated.hasProductAidData -> DatabaseConstants.AuditAction.SERVICE_PRODUCT_RECORDED
                validated.hasFollowUpData -> DatabaseConstants.AuditAction.SERVICE_FOLLOW_UP_RECORDED
                validated.serviceStatus == DatabaseConstants.ServiceStatus.NOT_PROVIDED -> DatabaseConstants.AuditAction.SERVICE_NOT_PROVIDED
                validated.serviceStatus == DatabaseConstants.ServiceStatus.DEFERRED -> DatabaseConstants.AuditAction.SERVICE_DEFERRED
                else -> DatabaseConstants.AuditAction.SERVICE_CREATED
            }
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "services",
                    recordId = savedServiceId,
                    action = auditAction,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Layanan '${validated.serviceName}' [${validated.recordingKind}/${validated.serviceStatus}] untuk kunjungan #${visit.queueNumber} oleh '${actor.user.fullName}'.",
                    previousVersion = null,
                    newVersion = 1L,
                    createdAt = now,
                ),
            )
        }

        return getServiceDetail(actorSessionToken, savedServiceId, actorDeviceId)
    }

    /**
     * Mengoreksi atau memperbarui catatan layanan yang sudah tersimpan beserta alasan koreksi
     * dan riwayat perubahan yang tidak dapat dihapus.
     */
    suspend fun updateService(
        actorSessionToken: String,
        serviceId: String,
        payload: ServiceInputPayload,
        correctionReason: String,
        actorDeviceId: String? = null,
    ): ServiceRecordSummary {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SERVICES_EDIT,
            expectedDeviceId = actorDeviceId,
        )
        val cleanReason = correctionReason.trim()
        if (cleanReason.length < 3) {
            throw ServiceValidationException(
                code = "INVALID_CORRECTION_REASON",
                message = "Alasan koreksi catatan layanan wajib diisi minimal 3 karakter.",
                fieldErrors = mapOf("correctionReason" to "Alasan koreksi catatan layanan wajib diisi minimal 3 karakter."),
            )
        }
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedId: String

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)

            val existing = db.serviceDao().getServiceById(serviceId.trim())
                ?: throw EntityNotFoundException("Catatan layanan Posyandu tidak ditemukan.")
            resolvedId = existing.serviceId

            val visit = db.activityDao().getActiveVisitById(existing.visitId)
                ?: throw EntityNotFoundException("Kunjungan terkait layanan tidak ditemukan.")
            val session = db.activityDao().getActiveSessionById(visit.sessionId)
                ?: throw EntityNotFoundException("Sesi Posyandu terkait layanan tidak ditemukan.")
            val canonicalVisitStatus = DatabaseConstants.VisitStatus.normalizeCanonical(visit.visitStatus)
            if (canonicalVisitStatus == DatabaseConstants.VisitStatus.CANCELLED) {
                throw VisitConflictException(
                    code = "VISIT_CANCELLED",
                    message = "Layanan pada kunjungan yang dibatalkan tidak dapat dikoreksi.",
                )
            }
            if (canonicalVisitStatus == DatabaseConstants.VisitStatus.COMPLETED) {
                throw VisitConflictException(
                    code = "VISIT_COMPLETED_LOCKED",
                    message = "Kunjungan sudah berstatus COMPLETED dan dikunci. Gunakan koreksi kunjungan selesai dengan izin khusus.",
                )
            }
            if (!DatabaseConstants.SessionStatus.isOpenLike(session.status)) {
                throw VisitConflictException(
                    code = "SESSION_CLOSED_LOCKED",
                    message = "Sesi Posyandu sudah ditutup sehingga layanan terkunci.",
                )
            }

            val activeLease = db.activityDao().getActiveLeaseForVisit(visit.visitId)
            if (activeLease != null &&
                activeLease.stationType == DatabaseConstants.VisitStage.SERVICE &&
                (activeLease.userId != actor.user.userId || activeLease.deviceId != resolvedDeviceId)
            ) {
                val holder = db.managementDao().getActiveUserById(activeLease.userId)?.fullName ?: activeLease.userId
                throw VisitConflictException(
                    code = "VISIT_LOCKED_BY_OTHER",
                    message = "Kunjungan sedang diklaim oleh $holder pada Meja Layanan.",
                    blockingId = activeLease.leaseId,
                )
            }

            val catalogItem = (payload.catalogItemId?.trim()?.takeIf { it.isNotEmpty() } ?: existing.catalogItemId)
                ?.let { db.serviceDao().getCatalogItemById(it) }
            val category = existing.categoryAtService ?: visit.categoryAtVisit

            val validated = try {
                ServiceValidationEngine.checkAndValidateService(
                    categoryCode = category,
                    payload = payload,
                    catalogItem = catalogItem,
                    actorPermissions = actor.permissions,
                    nowMs = now,
                )
            } catch (ex: AuthorizationException) {
                userAuthManager.logUnauthorizedAccessAttempt(
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    actionTarget = "services.edit.authority",
                    reason = ex.message,
                )
                throw ex
            }

            val prevHistory = existing.correctionHistoryJson?.let { raw ->
                runCatching { ServiceJsonCodec.fromCorrectionHistoryJsonArray(JSONArray(raw)) }.getOrNull()
            }.orEmpty()
            val nextHistory = prevHistory + ServiceCorrectionHistoryEntry(
                correctedAt = now,
                correctedByUserId = actor.user.userId,
                correctedByName = actor.user.fullName,
                deviceId = resolvedDeviceId,
                reason = cleanReason,
                summary = "${existing.serviceName ?: existing.serviceType} (${existing.serviceStatus} -> ${validated.serviceStatus})",
            )

            val nextVersion = existing.version + 1L
            val isTerminalCompleted = DatabaseConstants.ServiceStatus.isTerminalOutcome(validated.serviceStatus)
            db.serviceDao().updateService(
                existing.copy(
                    sessionId = existing.sessionId ?: visit.sessionId,
                    categoryAtService = category,
                    catalogItemId = validated.catalogItemId ?: existing.catalogItemId,
                    serviceCode = validated.serviceCode,
                    serviceType = validated.serviceType,
                    serviceName = validated.serviceName,
                    serviceDescription = validated.serviceDescription ?: existing.serviceDescription,
                    recordingKind = validated.recordingKind,
                    serviceStatus = validated.serviceStatus,
                    providedAt = validated.providedAt,
                    notes = validated.notes,
                    notProvidedReason = validated.notProvidedReason,
                    deferralReason = validated.deferralReason,
                    productName = validated.productName,
                    productQuantity = validated.productQuantity,
                    productUnit = validated.productUnit,
                    productGivenAt = validated.productGivenAt,
                    followUpReason = validated.followUpReason,
                    followUpType = validated.followUpType,
                    followUpSuggestedByUserId = if (validated.hasFollowUpData) {
                        existing.followUpSuggestedByUserId ?: actor.user.userId
                    } else {
                        null
                    },
                    followUpSuggestedByName = if (validated.hasFollowUpData) {
                        existing.followUpSuggestedByName ?: actor.user.fullName
                    } else {
                        null
                    },
                    followUpPlannedDate = validated.followUpPlannedDate,
                    followUpStatus = validated.followUpStatus,
                    followUpNotes = validated.followUpNotes,
                    completedAt = if (isTerminalCompleted) (existing.completedAt ?: now) else null,
                    completedByUserId = if (isTerminalCompleted) (existing.completedByUserId ?: actor.user.userId) else null,
                    recordStatus = DatabaseConstants.ServiceRecordStatus.CORRECTED,
                    correctionReason = cleanReason,
                    correctedAt = now,
                    correctedByUserId = actor.user.userId,
                    correctionHistoryJson = ServiceJsonCodec.toCorrectionHistoryJsonArray(nextHistory).toString(),
                    updatedAt = now,
                    updatedByUserId = actor.user.userId,
                    version = nextVersion,
                ),
            )

            db.serviceDao().softDeleteDetailsForService(existing.serviceId, now, actor.user.userId)
            validated.extraDetails.forEach { d ->
                db.serviceDao().insertServiceDetail(
                    ServiceDetailEntity(
                        serviceDetailId = IdGenerator.newPermanentId("svcd"),
                        serviceId = existing.serviceId,
                        detailKey = d.key,
                        detailValue = d.value,
                        unit = d.unit,
                        isDeleted = false,
                        createdAt = now,
                        updatedAt = now,
                        createdByUserId = actor.user.userId,
                        updatedByUserId = actor.user.userId,
                        version = 1L,
                    ),
                )
            }

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = visit.visitId,
                    eventType = DatabaseConstants.VisitEventType.SERVICE_CORRECTED,
                    eventDetail = "Koreksi layanan '${validated.serviceName}' oleh ${actor.user.fullName} ($cleanReason).",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = visit.sessionId,
                    previousStatus = existing.serviceStatus,
                    newStatus = validated.serviceStatus,
                    stationType = DatabaseConstants.VisitStage.SERVICE,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "services",
                    recordId = existing.serviceId,
                    action = DatabaseConstants.AuditAction.SERVICE_CORRECTED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Koreksi layanan '${existing.serviceId}' alasan '$cleanReason' oleh '${actor.user.fullName}'.",
                    previousVersion = existing.version,
                    newVersion = nextVersion,
                    createdAt = now,
                ),
            )
        }

        return getServiceDetail(actorSessionToken, resolvedId, actorDeviceId)
    }

    /**
     * Menyelesaikan layanan kunjungan dan menutup tahap `SERVICE` sehingga kunjungan berstatus `COMPLETED`.
     * Ditolak apabila belum ada catatan layanan yang sah pada kunjungan terkait.
     */
    suspend fun completeServiceStage(
        actorSessionToken: String,
        serviceIdOrVisitId: String,
        completionNotes: String? = null,
        actorDeviceId: String? = null,
    ): SaveServiceOutcome {
        val actor = userAuthManager.requireValidActorWithPermission(
            sessionToken = actorSessionToken,
            requiredPermission = PosMawarPermission.SERVICES_COMPLETE,
            expectedDeviceId = actorDeviceId,
        )
        val resolvedDeviceId = actorDeviceId?.trim()?.takeIf { it.isNotEmpty() } ?: actor.session.deviceId
        val db = databaseController.hostDatabase
        val now = clock()
        lateinit var resolvedVisitId: String
        lateinit var resolvedServiceId: String

        db.withTransaction {
            visitQueueManager.cleanupExpiredLeasesLocked(db, now)

            val cleanRef = serviceIdOrVisitId.trim()
            val byId = db.serviceDao().getServiceById(cleanRef)
            val targetService = byId ?: db.serviceDao().getActiveServicesForVisit(cleanRef).lastOrNull()
                ?: throw VisitConflictException(
                    code = "SERVICE_RECORD_REQUIRED",
                    message = "Catat minimal satu layanan Posyandu sebelum menyelesaikan Meja Layanan.",
                )

            resolvedServiceId = targetService.serviceId
            resolvedVisitId = targetService.visitId

            val normalizedStatus = DatabaseConstants.ServiceStatus.normalizeCanonical(targetService.serviceStatus)
            val finalStatus = if (!DatabaseConstants.ServiceStatus.isTerminalOutcome(normalizedStatus)) {
                DatabaseConstants.ServiceStatus.COMPLETED
            } else {
                normalizedStatus
            }
            if (finalStatus == DatabaseConstants.ServiceStatus.NOT_PROVIDED &&
                targetService.notProvidedReason.isNullOrBlank()
            ) {
                throw ServiceValidationException(
                    code = "NOT_PROVIDED_REASON_REQUIRED",
                    message = "Alasan wajib diisi apabila layanan tidak diberikan.",
                    fieldErrors = mapOf("notProvidedReason" to "Alasan wajib diisi."),
                )
            }

            if (finalStatus != targetService.serviceStatus || targetService.completedAt == null) {
                val nextVersion = targetService.version + 1L
                db.serviceDao().updateService(
                    targetService.copy(
                        serviceStatus = finalStatus,
                        completedAt = targetService.completedAt ?: now,
                        completedByUserId = targetService.completedByUserId ?: actor.user.userId,
                        notes = completionNotes?.trim()?.takeIf { it.isNotEmpty() } ?: targetService.notes,
                        updatedAt = now,
                        updatedByUserId = actor.user.userId,
                        version = nextVersion,
                    ),
                )
            }

            visitQueueManager.completeStationStageLocked(
                db = db,
                actor = actor,
                resolvedDeviceId = resolvedDeviceId,
                visitId = targetService.visitId,
                cleanStation = DatabaseConstants.VisitStage.SERVICE,
                cleanNotes = completionNotes?.trim()?.takeIf { it.isNotEmpty() } ?: targetService.notes,
                now = now,
            )

            db.activityDao().insertVisitEvent(
                VisitEventEntity(
                    eventId = IdGenerator.newPermanentId("evt"),
                    visitId = targetService.visitId,
                    eventType = DatabaseConstants.VisitEventType.SERVICE_COMPLETED,
                    eventDetail = "Meja Layanan diselesaikan (${DatabaseConstants.ServiceStatus.displayLabel(finalStatus)}) oleh ${actor.user.fullName}.",
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    occurredAt = now,
                    createdAt = now,
                    sessionId = targetService.sessionId,
                    previousStatus = targetService.serviceStatus,
                    newStatus = finalStatus,
                    stationType = DatabaseConstants.VisitStage.SERVICE,
                ),
            )
            db.syncSecurityDao().insertAuditLog(
                AuditLogEntity(
                    auditId = IdGenerator.newPermanentId("aud"),
                    tableName = "services",
                    recordId = targetService.serviceId,
                    action = DatabaseConstants.AuditAction.SERVICE_COMPLETED,
                    actorUserId = actor.user.userId,
                    actorDeviceId = resolvedDeviceId,
                    summary = "Layanan '${targetService.serviceId}' selesai dengan status $finalStatus oleh '${actor.user.fullName}'.",
                    previousVersion = targetService.version,
                    newVersion = targetService.version + 1L,
                    createdAt = now,
                ),
            )
        }

        val record = getServiceDetail(actorSessionToken, resolvedServiceId, actorDeviceId)
        val visitDetail = visitQueueManager.getVisitDetail(actorSessionToken, resolvedVisitId, actorDeviceId)
        return SaveServiceOutcome(record = record, visitDetail = visitDetail)
    }

    private suspend fun loadReadOnlyMeasurementForVisit(
        actorSessionToken: String,
        visitId: String,
        actorDeviceId: String?,
    ): MeasurementRecordSummary? {
        return runCatching {
            measurementManager.getMeasurementsForVisit(
                actorSessionToken = actorSessionToken,
                visitId = visitId,
                actorDeviceId = actorDeviceId,
            ).firstOrNull()
        }.getOrNull()
    }

    private suspend fun loadReadOnlyExaminationForVisit(
        db: PosMawarHostDatabase,
        visitId: String,
    ): ServiceExaminationReferenceSummary? {
        val exam = db.examinationDao().getLatestExaminationForVisit(visitId) ?: return null
        val dangerSigns = exam.dangerSignsJson?.let { raw ->
            runCatching { ExaminationJsonCodec.fromRecordedDangerSignsJsonArray(JSONArray(raw)) }.getOrNull()
        }.orEmpty()
        val complaint = exam.complaintStatus ?: DatabaseConstants.ComplaintStatus.NOT_YET_EXAMINED
        return ServiceExaminationReferenceSummary(
            examinationId = exam.examinationId,
            workflowStatus = exam.workflowStatus,
            workflowStatusLabel = DatabaseConstants.ExaminationWorkflowStatus.displayLabel(exam.workflowStatus),
            complaintStatus = complaint,
            complaintStatusLabel = DatabaseConstants.ComplaintStatus.displayLabel(complaint),
            complaintText = exam.complaintText,
            summaryNote = exam.summaryNote,
            clinicalFinding = exam.clinicalFinding,
            followUpStatus = exam.followUpStatus,
            followUpPlan = exam.followUpPlan,
            referralStatus = exam.referralStatus,
            referralDestination = exam.referralDestination,
            needsAttentionFlag = exam.needsAttentionFlag,
            dangerSignLabels = dangerSigns.map { it.label },
            examinedAt = exam.examinedAt,
        )
    }

    private fun toCatalogSummary(entity: ServiceCatalogEntity): ServiceCatalogItemSummary {
        return ServiceCatalogItemSummary(
            catalogItemId = entity.catalogItemId,
            serviceCode = entity.serviceCode,
            serviceName = entity.serviceName,
            categoryGroup = entity.categoryGroup,
            categoryGroupLabel = DatabaseConstants.SessionCategoryScope.displayLabel(entity.categoryGroup),
            serviceKind = entity.serviceKind,
            serviceKindLabel = DatabaseConstants.ServiceCatalogKind.displayLabel(entity.serviceKind),
            description = entity.description,
            defaultUnit = entity.defaultUnit,
            requiresAuthorizedClinicalRole = entity.requiresAuthorizedClinicalRole,
            sortOrder = entity.sortOrder,
            isActive = entity.isActive,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
            version = entity.version,
        )
    }

    internal suspend fun toRecordSummary(
        db: PosMawarHostDatabase,
        withDetails: ServiceWithDetails,
    ): ServiceRecordSummary {
        val entity = withDetails.service
        val userMap = db.managementDao().getAllNonDeletedUsers().associateBy { it.userId }
        val deviceMap = db.managementDao().getActiveDevices().associateBy { it.deviceId }
        val visit = db.activityDao().getActiveVisitById(entity.visitId)
        val resolvedSessionId = entity.sessionId ?: visit?.sessionId.orEmpty()
        val session = if (resolvedSessionId.isNotEmpty()) {
            db.activityDao().getActiveSessionById(resolvedSessionId)
        } else {
            null
        }
        val participant = db.identityDao().getParticipantByIdIncludingDeleted(entity.participantId)
        val category = entity.categoryAtService
            ?: visit?.categoryAtVisit
            ?: participant?.primaryCategory
            ?: ParticipantCategory.BALITA.name
        val group = ServiceCategoryGroup.fromParticipantCategory(category)
        val canonicalStatus = DatabaseConstants.ServiceStatus.normalizeCanonical(entity.serviceStatus)
        val serviceName = entity.serviceName?.takeIf { it.isNotBlank() } ?: entity.serviceType
        val serviceCode = entity.serviceCode?.takeIf { it.isNotBlank() } ?: entity.serviceType

        val correctionHistory = entity.correctionHistoryJson?.let { raw ->
            runCatching { ServiceJsonCodec.fromCorrectionHistoryJsonArray(JSONArray(raw)) }.getOrNull()
        }.orEmpty()

        val activeDetails = withDetails.details
            .filter { !it.isDeleted }
            .map { ServiceDetailAttribute(key = it.detailKey, value = it.detailValue, unit = it.unit) }

        val summaryParts = buildList {
            add(serviceName)
            add(DatabaseConstants.ServiceStatus.displayLabel(canonicalStatus))
            if (!entity.productName.isNullOrBlank()) {
                val qtyStr = entity.productQuantity?.let { q ->
                    if (q % 1.0 == 0.0) q.toInt().toString() else q.toString()
                }.orEmpty()
                add("Produk: ${entity.productName} ${qtyStr} ${entity.productUnit.orEmpty()}".trim())
            }
            if (!entity.followUpStatus.isNullOrBlank() &&
                entity.followUpStatus != DatabaseConstants.ServiceFollowUpStatus.NONE
            ) {
                add("TL: ${DatabaseConstants.ServiceFollowUpStatus.displayLabel(entity.followUpStatus)}")
            }
        }

        val providerName = entity.providerNameSnapshot?.takeIf { it.isNotBlank() }
            ?: entity.providedByUserId?.let { userMap[it]?.fullName ?: it }
        val followUpSuggesterName = entity.followUpSuggestedByName?.takeIf { it.isNotBlank() }
            ?: entity.followUpSuggestedByUserId?.let { userMap[it]?.fullName ?: it }

        return ServiceRecordSummary(
            serviceId = entity.serviceId,
            visitId = entity.visitId,
            sessionId = resolvedSessionId,
            sessionCode = session?.sessionCode ?: "-",
            sessionTitle = session?.title ?: "Sesi Posyandu",
            sessionDate = session?.sessionDate ?: MeasurementValidationEngine.formatDateIso(entity.providedAt),
            participantId = entity.participantId,
            participantCode = participant?.participantCode ?: visit?.participantCode ?: "-",
            participantName = participant?.fullName ?: "Peserta Posyandu",
            categoryAtService = category,
            categoryLabel = MeasurementManager.categoryDisplayLabel(category),
            categoryGroup = group,
            catalogItemId = entity.catalogItemId,
            serviceCode = serviceCode,
            serviceType = entity.serviceType,
            serviceName = serviceName,
            serviceDescription = entity.serviceDescription,
            recordingKind = entity.recordingKind,
            recordingKindLabel = DatabaseConstants.ServiceRecordingKind.displayLabel(entity.recordingKind),
            serviceStatus = canonicalStatus,
            serviceStatusLabel = DatabaseConstants.ServiceStatus.displayLabel(canonicalStatus),
            providedAt = entity.providedAt,
            providedByUserId = entity.providedByUserId,
            providedByName = providerName,
            deviceId = entity.deviceId,
            deviceName = entity.deviceId?.let { deviceMap[it]?.deviceName ?: it },
            notes = entity.notes,
            notProvidedReason = entity.notProvidedReason,
            deferralReason = entity.deferralReason,
            productName = entity.productName,
            productQuantity = entity.productQuantity,
            productUnit = entity.productUnit,
            productGivenAt = entity.productGivenAt,
            followUpReason = entity.followUpReason,
            followUpType = entity.followUpType,
            followUpSuggestedByUserId = entity.followUpSuggestedByUserId,
            followUpSuggestedByName = followUpSuggesterName,
            followUpPlannedDate = entity.followUpPlannedDate,
            followUpStatus = entity.followUpStatus,
            followUpStatusLabel = entity.followUpStatus?.let { DatabaseConstants.ServiceFollowUpStatus.displayLabel(it) },
            followUpNotes = entity.followUpNotes,
            completedAt = entity.completedAt,
            completedByUserId = entity.completedByUserId,
            completedByName = entity.completedByUserId?.let { userMap[it]?.fullName ?: it },
            recordStatus = entity.recordStatus,
            recordStatusLabel = DatabaseConstants.ServiceRecordStatus.displayLabel(entity.recordStatus),
            version = entity.version,
            correctionReason = entity.correctionReason,
            correctedAt = entity.correctedAt,
            correctedByName = entity.correctedByUserId?.let { userMap[it]?.fullName ?: it },
            correctionHistory = correctionHistory,
            details = activeDetails,
            idempotencyKey = entity.idempotencyKey,
            primarySummaryLine = summaryParts.joinToString(" • "),
        )
    }
}
