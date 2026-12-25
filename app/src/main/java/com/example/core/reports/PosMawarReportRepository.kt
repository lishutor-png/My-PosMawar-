package com.example.core.reports

import com.example.core.model.ParticipantCategory
import com.example.core.model.PosyanduIdentityData
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.ExaminationEntity
import com.example.data.local.host.entity.FollowUpEntity
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.PosyanduSessionEntity
import com.example.data.local.host.entity.ReferralEntity
import com.example.data.local.host.entity.ServiceWithDetails
import com.example.data.local.host.entity.UserEntity
import com.example.data.local.host.entity.VisitEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Repositori laporan operasional Ketua Posyandu yang membaca langsung seluruh tabel aktual Host Room DB.
 * Tidak pernah memakai data dummy atau cache lokal Client.
 */
class PosMawarReportRepository(
    private val database: PosMawarHostDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun loadReport(
        identity: PosyanduIdentityData,
        filter: ReportFilterQuery,
    ): ReportSnapshot = withContext(Dispatchers.IO) {
        val now = clock()
        val participantsById = database.identityDao().getAllParticipantsIncludingDeleted()
            .associateBy { it.participantId }
        val sessions = database.activityDao().getAllNonDeletedSessions()
        val sessionsById = sessions.associateBy { it.sessionId }
        val users = database.managementDao().getAllNonDeletedUsers()
        val usersById = users.associateBy { it.userId }
        val followUpCategories = database.followUpDao().getAllCategories()
            .associateBy { it.categoryId }

        val visits = database.activityDao().getAllVisits()
        val measurements = database.examinationDao().getAllMeasurements()
        val examinations = database.examinationDao().getAllExaminations()
        val services = database.serviceDao().getAllServicesWithDetails()
        val followUps = database.followUpDao().getAllFollowUps()
        val referrals = database.followUpDao().getAllReferrals()

        val allRows = buildList<ReportActivityRow> {
            visits.forEach { add(mapVisit(it, participantsById, sessionsById, usersById)) }
            mapMeasurementsGrouped(measurements, participantsById, sessionsById, usersById).forEach(::add)
            examinations.forEach { add(mapExamination(it, participantsById, sessionsById, usersById)) }
            services.forEach { add(mapService(it, participantsById, sessionsById, usersById)) }
            followUps.forEach { add(mapFollowUp(it, participantsById, sessionsById, usersById, followUpCategories)) }
            referrals.forEach { add(mapReferral(it, participantsById, sessionsById, usersById)) }
        }
            .distinctBy { "${it.activityType.name}:${it.recordId}" }
            .sortedByDescending { it.occurredAtEpochMs }

        val (fromBound, toBound, periodLabel) = resolveDateRange(filter, now)
        val trimmedQuery = filter.searchQuery.trim().lowercase(Locale.ROOT)

        // Baris yang sudah difilter tanggal, sesi, kader, dan kata kunci (sebelum filter jenis kegiatan untuk ringkasan lengkap)
        val baseFiltered = allRows.filter { row ->
            val matchDate = (fromBound == null || row.dateIso >= fromBound) &&
                (toBound == null || row.dateIso <= toBound)
            val matchSession = filter.sessionId.isNullOrBlank() || row.sessionId == filter.sessionId
            val matchKader = filter.kaderUserId.isNullOrBlank() || row.kaderUserId == filter.kaderUserId
            val matchSearch = trimmedQuery.isEmpty() ||
                row.participantName.lowercase(Locale.ROOT).contains(trimmedQuery) ||
                row.participantCode.lowercase(Locale.ROOT).contains(trimmedQuery) ||
                row.kaderDisplayName.lowercase(Locale.ROOT).contains(trimmedQuery) ||
                row.summaryLine.lowercase(Locale.ROOT).contains(trimmedQuery) ||
                row.sessionLabel.lowercase(Locale.ROOT).contains(trimmedQuery)
            matchDate && matchSession && matchKader && matchSearch
        }

        val finalRows = if (filter.activityType == ReportActivityType.SEMUA) {
            baseFiltered
        } else {
            baseFiltered.filter { it.activityType == filter.activityType }
        }

        val summary = ReportSummaryMetrics(
            uniqueParticipantsServed = finalRows.map { it.participantId }.filter { it.isNotBlank() }.distinct().size,
            totalVisits = baseFiltered.count { it.activityType == ReportActivityType.KUNJUNGAN },
            totalMeasurements = baseFiltered.count { it.activityType == ReportActivityType.PENGUKURAN },
            totalExaminations = baseFiltered.count { it.activityType == ReportActivityType.PEMERIKSAAN },
            totalServices = baseFiltered.count { it.activityType == ReportActivityType.PELAYANAN },
            totalFollowUps = baseFiltered.count { it.activityType == ReportActivityType.TINDAK_LANJUT },
            totalReferrals = baseFiltered.count { it.activityType == ReportActivityType.RUJUKAN },
            incompleteRecords = finalRows.count { it.isIncomplete },
        )

        val sessionOptions = sessions.map { s ->
            ReportFilterOption(
                id = s.sessionId,
                label = "${s.sessionDate} • ${s.title}",
            )
        }
        val kaderOptions = users
            .sortedBy { it.fullName.lowercase(Locale.ROOT) }
            .map { u ->
                ReportFilterOption(
                    id = u.userId,
                    label = u.fullName,
                )
            }

        ReportSnapshot(
            posyanduName = identity.namaPosyandu.ifBlank { "PosMawar Posyandu" },
            posyanduAddress = identity.fullAddressSummary.ifBlank { identity.regionSummary },
            periodLabel = periodLabel,
            generatedAtEpochMs = now,
            filter = filter,
            summary = summary,
            rows = finalRows,
            sessionOptions = sessionOptions,
            kaderOptions = kaderOptions,
        )
    }

    private fun mapVisit(
        v: VisitEntity,
        participants: Map<String, ParticipantEntity>,
        sessions: Map<String, PosyanduSessionEntity>,
        users: Map<String, UserEntity>,
    ): ReportActivityRow {
        val p = participants[v.participantId]
        val s = sessions[v.sessionId]
        val kaderId = v.registeredByUserId ?: v.createdByUserId
        val statusLabel = DatabaseConstants.VisitStatus.displayLabel(v.visitStatus)
        val stageLabel = DatabaseConstants.VisitStage.displayLabel(v.currentStage)
        val isIncomplete = v.visitStatus in setOf(
            DatabaseConstants.VisitStatus.REGISTERED,
            DatabaseConstants.VisitStatus.IN_PROGRESS,
            DatabaseConstants.VisitStatus.MENUNGGU,
            DatabaseConstants.VisitStatus.BERJALAN,
        )
        return ReportActivityRow(
            recordId = v.visitId,
            activityType = ReportActivityType.KUNJUNGAN,
            occurredAtEpochMs = v.arrivedAt,
            dateIso = formatIsoDate(v.arrivedAt),
            sessionId = v.sessionId,
            sessionLabel = formatSessionLabel(s),
            participantId = v.participantId,
            participantName = p?.fullName ?: "Peserta",
            participantCode = p?.participantCode.orEmpty(),
            participantCategoryLabel = formatCategoryLabel(p?.primaryCategory),
            kaderUserId = kaderId,
            kaderDisplayName = users[kaderId]?.fullName ?: "Petugas Posyandu",
            statusLabel = statusLabel,
            isIncomplete = isIncomplete,
            summaryLine = "Antrean #${v.queueNumber} • Tahap: $stageLabel",
            detailFields = buildList {
                add("Nomor Antrean" to "#${v.queueNumber}")
                add("Tahap Saat Ini" to stageLabel)
                add("Status Kunjungan" to statusLabel)
                if (!v.notes.isNullOrBlank()) add("Catatan" to v.notes)
                if (!v.completionNote.isNullOrBlank()) add("Ringkasan Selesai" to v.completionNote)
            },
        )
    }

    private fun mapMeasurementsGrouped(
        items: List<MeasurementEntity>,
        participants: Map<String, ParticipantEntity>,
        sessions: Map<String, PosyanduSessionEntity>,
        users: Map<String, UserEntity>,
    ): List<ReportActivityRow> {
        val grouped = items.groupBy { it.measurementGroupId?.takeIf { id -> id.isNotBlank() } ?: it.measurementId }
        return grouped.entries.map { (groupId, rows) ->
            val head = rows.maxByOrNull { it.recordedAt } ?: rows.first()
            val p = participants[head.participantId]
            val s = head.sessionId?.let { sessions[it] }
            val kaderId = head.recordedByUserId ?: head.createdByUserId
            val details = mutableListOf<Pair<String, String>>()
            val chips = mutableListOf<String>()
            rows.sortedBy { it.measurementType }.forEach { m ->
                val valueText = if (m.valueNumeric != null) {
                    "${trimNumber(m.valueNumeric)} ${m.unit}".trim()
                } else {
                    m.valueText.orEmpty().ifBlank { "-" }
                }
                val label = measurementTypeLabel(m.measurementType)
                details.add(label to valueText)
                if (chips.size < 3) chips.add("$label: $valueText")
            }
            if (!head.notes.isNullOrBlank()) details.add("Catatan" to head.notes)
            val incomplete = rows.any { it.valueNumeric == null && it.valueText.isNullOrBlank() }
            val occurredAt = head.measuredAt.takeIf { it > 0L } ?: head.recordedAt
            ReportActivityRow(
                recordId = groupId,
                activityType = ReportActivityType.PENGUKURAN,
                occurredAtEpochMs = occurredAt,
                dateIso = formatIsoDate(occurredAt),
                sessionId = head.sessionId,
                sessionLabel = formatSessionLabel(s),
                participantId = head.participantId,
                participantName = p?.fullName ?: "Peserta",
                participantCode = p?.participantCode.orEmpty(),
                participantCategoryLabel = formatCategoryLabel(p?.primaryCategory),
                kaderUserId = kaderId,
                kaderDisplayName = users[kaderId]?.fullName ?: "Petugas Posyandu",
                statusLabel = if (incomplete) "Belum Lengkap" else "Tersimpan",
                isIncomplete = incomplete,
                summaryLine = chips.joinToString(" • ").ifBlank { "${rows.size} parameter tercatat" },
                detailFields = details,
            )
        }
    }

    private fun mapExamination(
        e: ExaminationEntity,
        participants: Map<String, ParticipantEntity>,
        sessions: Map<String, PosyanduSessionEntity>,
        users: Map<String, UserEntity>,
    ): ReportActivityRow {
        val p = participants[e.participantId]
        val s = e.sessionId?.let { sessions[it] }
        val kaderId = e.examinedByUserId ?: e.recordedByUserId ?: e.createdByUserId
        val isIncomplete = e.recordStatus.equals("DRAFT", ignoreCase = true) ||
            e.workflowStatus.equals("NOT_EXAMINED", ignoreCase = true)
        val details = buildList {
            if (!e.complaintText.isNullOrBlank()) add("Keluhan" to e.complaintText)
            if (!e.generalCondition.isNullOrBlank()) add("Kondisi Umum" to e.generalCondition)
            if (!e.visibleObservationNote.isNullOrBlank()) add("Observasi Kader" to e.visibleObservationNote)
            if (!e.summaryNote.isNullOrBlank()) add("Ringkasan" to e.summaryNote)
            if (!e.clinicalFinding.isNullOrBlank()) add("Temuan Klinis" to e.clinicalFinding)
            if (!e.clinicalNote.isNullOrBlank()) add("Catatan Klinis" to e.clinicalNote)
            if (!e.professionalAssessment.isNullOrBlank()) add("Penilaian Tenaga Kesehatan" to e.professionalAssessment)
            if (!e.followUpPlan.isNullOrBlank()) add("Rencana Tindak Lanjut" to e.followUpPlan)
            if (e.referralStatus.isNotBlank() && !e.referralStatus.equals("NONE", ignoreCase = true)) {
                add("Status Rujukan" to statusDisplayLabel(e.referralStatus))
                if (!e.referralDestination.isNullOrBlank()) add("Tujuan Rujukan" to e.referralDestination)
                if (!e.referralReason.isNullOrBlank()) add("Alasan Rujukan" to e.referralReason)
            }
            if (!e.kaderAdminNote.isNullOrBlank()) add("Catatan Kader" to e.kaderAdminNote)
        }
        val summaryLine = e.visibleObservationNote?.takeIf { it.isNotBlank() }
            ?: e.complaintText?.takeIf { it.isNotBlank() }
            ?: e.summaryNote?.takeIf { it.isNotBlank() }
            ?: e.clinicalFinding?.takeIf { it.isNotBlank() }
            ?: "Pemeriksaan ${e.examCategory}"
        return ReportActivityRow(
            recordId = e.examinationId,
            activityType = ReportActivityType.PEMERIKSAAN,
            occurredAtEpochMs = e.examinedAt,
            dateIso = formatIsoDate(e.examinedAt),
            sessionId = e.sessionId,
            sessionLabel = formatSessionLabel(s),
            participantId = e.participantId,
            participantName = p?.fullName ?: "Peserta",
            participantCode = p?.participantCode.orEmpty(),
            participantCategoryLabel = formatCategoryLabel(p?.primaryCategory),
            kaderUserId = kaderId,
            kaderDisplayName = users[kaderId]?.fullName ?: "Petugas Posyandu",
            statusLabel = statusDisplayLabel(e.workflowStatus.ifBlank { e.recordStatus }),
            isIncomplete = isIncomplete,
            summaryLine = summaryLine,
            detailFields = details.ifEmpty { listOf("Status" to statusDisplayLabel(e.recordStatus)) },
        )
    }

    private fun mapService(
        swd: ServiceWithDetails,
        participants: Map<String, ParticipantEntity>,
        sessions: Map<String, PosyanduSessionEntity>,
        users: Map<String, UserEntity>,
    ): ReportActivityRow {
        val svc = swd.service
        val p = participants[svc.participantId]
        val s = svc.sessionId?.let { sessions[it] }
        val kaderId = svc.providedByUserId ?: svc.createdByUserId
        val isIncomplete = svc.recordStatus.equals("DRAFT", ignoreCase = true) ||
            svc.serviceStatus.equals("DEFERRED", ignoreCase = true) ||
            svc.serviceStatus.equals("NOT_PROVIDED", ignoreCase = true)
        val detailPairs = swd.details.filter { !it.isDeleted }.map { d ->
            val unitSuffix = d.unit?.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
            d.detailKey.replace('_', ' ') to "${d.detailValue}$unitSuffix"
        }
        val details = buildList {
            if (!svc.serviceName.isNullOrBlank()) add("Layanan" to svc.serviceName)
            if (!svc.serviceDescription.isNullOrBlank()) add("Deskripsi" to svc.serviceDescription)
            if (!svc.productName.isNullOrBlank()) {
                val qty = svc.productQuantity?.let { " (${trimNumber(it)} ${svc.productUnit.orEmpty()})".trim() }.orEmpty()
                add("Produk / PMT" to "${svc.productName}$qty")
            }
            detailPairs.forEach { add(it) }
            if (!svc.notProvidedReason.isNullOrBlank()) add("Alasan Tidak Diberikan" to svc.notProvidedReason)
            if (!svc.deferralReason.isNullOrBlank()) add("Alasan Ditunda" to svc.deferralReason)
            if (!svc.followUpNotes.isNullOrBlank()) add("Catatan Tindak Lanjut" to svc.followUpNotes)
            if (!svc.notes.isNullOrBlank()) add("Catatan" to svc.notes)
        }
        val summaryLine = svc.serviceName?.takeIf { it.isNotBlank() }
            ?: svc.productName?.takeIf { it.isNotBlank() }
            ?: svc.serviceType.replace('_', ' ')
        return ReportActivityRow(
            recordId = svc.serviceId,
            activityType = ReportActivityType.PELAYANAN,
            occurredAtEpochMs = svc.providedAt,
            dateIso = formatIsoDate(svc.providedAt),
            sessionId = svc.sessionId,
            sessionLabel = formatSessionLabel(s),
            participantId = svc.participantId,
            participantName = p?.fullName ?: "Peserta",
            participantCode = p?.participantCode.orEmpty(),
            participantCategoryLabel = formatCategoryLabel(p?.primaryCategory),
            kaderUserId = kaderId,
            kaderDisplayName = users[kaderId]?.fullName ?: svc.providerNameSnapshot ?: "Petugas Posyandu",
            statusLabel = statusDisplayLabel(svc.serviceStatus),
            isIncomplete = isIncomplete,
            summaryLine = summaryLine,
            detailFields = details.ifEmpty { listOf("Status" to statusDisplayLabel(svc.serviceStatus)) },
        )
    }

    private fun mapFollowUp(
        f: FollowUpEntity,
        participants: Map<String, ParticipantEntity>,
        sessions: Map<String, PosyanduSessionEntity>,
        users: Map<String, UserEntity>,
        categories: Map<String, com.example.data.local.host.entity.FollowUpCategoryEntity>,
    ): ReportActivityRow {
        val p = participants[f.participantId]
        val s = f.sessionId?.let { sessions[it] }
        val kaderId = f.assignedToUserId ?: f.createdByUserId
        val catName = f.categoryId?.let { categories[it]?.categoryName } ?: f.categoryName.ifBlank { "Tindak Lanjut" }
        val isIncomplete = f.status in setOf("OPEN", "SCHEDULED", "IN_PROGRESS", "TERBUKA", "TERJADWAL")
        return ReportActivityRow(
            recordId = f.followUpId,
            activityType = ReportActivityType.TINDAK_LANJUT,
            occurredAtEpochMs = f.updatedAt,
            dateIso = formatIsoDate(f.updatedAt),
            sessionId = f.sessionId,
            sessionLabel = formatSessionLabel(s),
            participantId = f.participantId,
            participantName = p?.fullName ?: "Peserta",
            participantCode = p?.participantCode.orEmpty(),
            participantCategoryLabel = formatCategoryLabel(p?.primaryCategory),
            kaderUserId = kaderId,
            kaderDisplayName = users[kaderId]?.fullName ?: "Petugas Posyandu",
            statusLabel = statusDisplayLabel(f.status),
            isIncomplete = isIncomplete,
            summaryLine = "$catName • Prioritas: ${f.priority}",
            detailFields = buildList {
                add("Kategori" to catName)
                add("Prioritas" to f.priority)
                add("Status" to statusDisplayLabel(f.status))
                if (f.reason.isNotBlank()) add("Alasan" to f.reason)
                if (!f.plannedDate.isNullOrBlank()) add("Jadwal Rencana" to f.plannedDate)
                if (!f.description.isNullOrBlank()) add("Deskripsi" to f.description)
                if (!f.executionNotes.isNullOrBlank()) add("Catatan Pelaksanaan" to f.executionNotes)
                if (!f.completionResult.isNullOrBlank()) add("Hasil Penyelesaian" to f.completionResult)
                if (!f.notes.isNullOrBlank()) add("Catatan" to f.notes)
            },
        )
    }

    private fun mapReferral(
        r: ReferralEntity,
        participants: Map<String, ParticipantEntity>,
        sessions: Map<String, PosyanduSessionEntity>,
        users: Map<String, UserEntity>,
    ): ReportActivityRow {
        val p = participants[r.participantId]
        val s = r.sessionId?.let { sessions[it] }
        val kaderId = r.recommendingOfficerUserId ?: r.createdByUserId
        val isIncomplete = r.status in setOf("OPEN", "PENDING", "SENT", "MENUNGGU", "DRAFT", "RECOMMENDED")
        return ReportActivityRow(
            recordId = r.referralId,
            activityType = ReportActivityType.RUJUKAN,
            occurredAtEpochMs = r.updatedAt,
            dateIso = formatIsoDate(r.updatedAt),
            sessionId = r.sessionId,
            sessionLabel = formatSessionLabel(s),
            participantId = r.participantId,
            participantName = p?.fullName ?: "Peserta",
            participantCode = p?.participantCode.orEmpty(),
            participantCategoryLabel = formatCategoryLabel(p?.primaryCategory),
            kaderUserId = kaderId,
            kaderDisplayName = users[kaderId]?.fullName ?: r.recommendingOfficerName ?: "Petugas Posyandu",
            statusLabel = statusDisplayLabel(r.status),
            isIncomplete = isIncomplete,
            summaryLine = "Tujuan: ${r.destinationFacility}",
            detailFields = buildList {
                add("Fasilitas Tujuan" to r.destinationFacility)
                add("Alasan Rujukan" to r.referralReason)
                add("Status" to statusDisplayLabel(r.status))
                if (r.referralDate.isNotBlank()) add("Tanggal Rujukan" to r.referralDate)
                if (!r.basisFindings.isNullOrBlank()) add("Temuan Pendukung" to r.basisFindings)
                if (!r.documentNumber.isNullOrBlank()) add("No. Dokumen" to r.documentNumber)
                if (!r.resultNotes.isNullOrBlank()) add("Hasil / Umpan Balik" to r.resultNotes)
            },
        )
    }

    private fun resolveDateRange(
        filter: ReportFilterQuery,
        nowMs: Long,
    ): Triple<String?, String?, String> {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val today = formatIsoDate(cal.timeInMillis)
        return when (filter.datePreset) {
            ReportDatePreset.HARI_INI -> Triple(today, today, "Hari Ini ($today)")
            ReportDatePreset.MINGGU_INI -> {
                val start = Calendar.getInstance().apply {
                    timeInMillis = nowMs
                    firstDayOfWeek = Calendar.MONDAY
                    set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                }
                val from = formatIsoDate(start.timeInMillis)
                Triple(from, today, "Minggu Ini ($from s.d. $today)")
            }
            ReportDatePreset.BULAN_INI -> {
                val start = Calendar.getInstance().apply {
                    timeInMillis = nowMs
                    set(Calendar.DAY_OF_MONTH, 1)
                }
                val from = formatIsoDate(start.timeInMillis)
                Triple(from, today, "Bulan Ini ($from s.d. $today)")
            }
            ReportDatePreset.SEMUA -> Triple(null, null, "Semua Periode")
            ReportDatePreset.RENTANG_KUSTOM -> {
                val from = filter.fromDateIso.trim().takeIf { it.isNotBlank() }
                val to = filter.toDateIso.trim().takeIf { it.isNotBlank() }
                val label = when {
                    from != null && to != null -> "$from s.d. $to"
                    from != null -> "Mulai $from"
                    to != null -> "Sampai $to"
                    else -> "Semua Periode"
                }
                Triple(from, to, label)
            }
        }
    }

    private fun formatIsoDate(epochMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(epochMs))
    }

    private fun formatSessionLabel(session: PosyanduSessionEntity?): String {
        return session?.let { "${it.sessionDate} • ${it.title}" } ?: "Tanpa Sesi"
    }

    private fun formatCategoryLabel(categoryCode: String?): String {
        return ParticipantCategory.entries.firstOrNull { it.name == categoryCode }?.title ?: "-"
    }

    private fun measurementTypeLabel(type: String): String = when (type.uppercase(Locale.ROOT)) {
        "WEIGHT", "BERAT_BADAN" -> "Berat Badan"
        "HEIGHT", "TINGGI_BADAN" -> "Tinggi Badan"
        "LENGTH", "PANJANG_BADAN" -> "Panjang Badan"
        "HEAD_CIRCUMFERENCE", "LINGKAR_KEPALA" -> "Lingkar Kepala"
        "LILA" -> "LiLA"
        "BP_SYSTOLIC", "TEKANAN_DARAH_SISTOLIK" -> "TD Sistolik"
        "BP_DIASTOLIC", "TEKANAN_DARAH_DIASTOLIK" -> "TD Diastolik"
        "BLOOD_GLUCOSE", "GULA_DARAH" -> "Gula Darah"
        else -> type.replace('_', ' ')
    }

    private fun statusDisplayLabel(status: String): String = when (status.uppercase(Locale.ROOT)) {
        "DRAFT" -> "Draf (Belum Lengkap)"
        "FINAL", "COMPLETED", "SELESAI" -> "Selesai"
        "OPEN", "TERBUKA" -> "Terbuka"
        "SCHEDULED", "TERJADWAL" -> "Terjadwal"
        "IN_PROGRESS", "BERJALAN" -> "Berjalan"
        "PENDING", "MENUNGGU" -> "Menunggu"
        "CANCELLED", "BATAL" -> "Dibatalkan"
        else -> status
    }

    private fun trimNumber(value: Double): String {
        return if (value % 1.0 == 0.0) {
            value.toLong().toString()
        } else {
            String.format(Locale.ROOT, "%.1f", value)
        }
    }
}
