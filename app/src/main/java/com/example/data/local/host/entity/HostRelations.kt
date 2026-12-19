package com.example.data.local.host.entity

import androidx.room.Embedded
import androidx.room.Relation

data class FamilyWithParticipants(
    @Embedded val family: FamilyEntity,
    @Relation(
        parentColumn = "family_id",
        entityColumn = "family_id",
    )
    val participants: List<ParticipantEntity>,
)

data class ParticipantFullDetails(
    @Embedded val participant: ParticipantEntity,
    @Relation(
        parentColumn = "family_id",
        entityColumn = "family_id",
    )
    val family: FamilyEntity?,
    @Relation(
        parentColumn = "participant_id",
        entityColumn = "participant_id",
    )
    val contacts: List<ParticipantContactEntity>,
    @Relation(
        parentColumn = "participant_id",
        entityColumn = "participant_id",
    )
    val qrCodes: List<ParticipantQrEntity>,
    @Relation(
        parentColumn = "participant_id",
        entityColumn = "participant_id",
    )
    val categoryHistory: List<ParticipantCategoryHistoryEntity>,
)

data class VisitWithClinicalRecords(
    @Embedded val visit: VisitEntity,
    @Relation(
        parentColumn = "participant_id",
        entityColumn = "participant_id",
    )
    val participant: ParticipantEntity,
    @Relation(
        parentColumn = "visit_id",
        entityColumn = "visit_id",
    )
    val stations: List<VisitStationEntity>,
    @Relation(
        parentColumn = "visit_id",
        entityColumn = "visit_id",
    )
    val measurements: List<MeasurementEntity>,
    @Relation(
        parentColumn = "visit_id",
        entityColumn = "visit_id",
    )
    val examinations: List<ExaminationEntity>,
    @Relation(
        parentColumn = "visit_id",
        entityColumn = "visit_id",
    )
    val services: List<ServiceEntity>,
)

data class ServiceWithDetails(
    @Embedded val service: ServiceEntity,
    @Relation(
        parentColumn = "service_id",
        entityColumn = "service_id",
    )
    val details: List<ServiceDetailEntity>,
)

data class CategoryCountRow(
    val category: String,
    val total: Int,
)
