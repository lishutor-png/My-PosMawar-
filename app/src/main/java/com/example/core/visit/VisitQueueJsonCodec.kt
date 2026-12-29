package com.example.core.visit

import com.example.data.local.common.DatabaseConstants
import org.json.JSONArray
import org.json.JSONObject

/**
 * Codec JSON bersama untuk DTO Kunjungan & Antrean Stasiun Tahap 7B-1 antara server HTTPS Host
 * dan repositori Client. Tidak pernah menyertakan NIK peserta di payload daftar maupun antrean.
 */
object VisitQueueJsonCodec {

    fun toLookupJson(item: ParticipantRegistrationLookupItem): JSONObject {
        return JSONObject().apply {
            put("participantId", item.participantId)
            put("participantCode", item.participantCode)
            put("fullName", item.fullName)
            put("category", item.category)
            put("categoryLabel", item.categoryLabel)
            put("gender", item.gender)
            put("birthDate", item.birthDate)
            put("guardianName", item.guardianName ?: JSONObject.NULL)
            put("status", item.status)
            put("matchedByQr", item.matchedByQr)
            put("alreadyRegisteredVisitId", item.alreadyRegisteredVisitId ?: JSONObject.NULL)
            put("alreadyRegisteredQueueNumber", item.alreadyRegisteredQueueNumber ?: JSONObject.NULL)
            put("alreadyRegisteredStatus", item.alreadyRegisteredStatus ?: JSONObject.NULL)
        }
    }

    fun fromLookupJson(obj: JSONObject): ParticipantRegistrationLookupItem {
        return ParticipantRegistrationLookupItem(
            participantId = obj.getString("participantId"),
            participantCode = obj.getString("participantCode"),
            fullName = obj.getString("fullName"),
            category = obj.getString("category"),
            categoryLabel = obj.optString("categoryLabel", obj.getString("category")),
            gender = obj.optString("gender", ""),
            birthDate = obj.optString("birthDate", ""),
            guardianName = obj.optNullableString("guardianName"),
            status = obj.optString("status", DatabaseConstants.ParticipantStatus.AKTIF),
            matchedByQr = obj.optBoolean("matchedByQr", false),
            alreadyRegisteredVisitId = obj.optNullableString("alreadyRegisteredVisitId"),
            alreadyRegisteredQueueNumber = if (obj.has("alreadyRegisteredQueueNumber") && !obj.isNull("alreadyRegisteredQueueNumber")) {
                obj.optInt("alreadyRegisteredQueueNumber")
            } else {
                null
            },
            alreadyRegisteredStatus = obj.optNullableString("alreadyRegisteredStatus"),
        )
    }

    fun toLeaseJson(lease: VisitLeaseSummary): JSONObject {
        return JSONObject().apply {
            put("leaseId", lease.leaseId)
            put("visitId", lease.visitId)
            put("sessionId", lease.sessionId)
            put("stationType", lease.stationType)
            put("stationLabel", lease.stationLabel)
            put("userId", lease.userId)
            put("userName", lease.userName)
            put("deviceId", lease.deviceId)
            put("deviceName", lease.deviceName ?: JSONObject.NULL)
            put("claimedAt", lease.claimedAt)
            put("expiresAt", lease.expiresAt)
            put("lastRenewedAt", lease.lastRenewedAt)
            put("releasedAt", lease.releasedAt ?: JSONObject.NULL)
            put("releaseReason", lease.releaseReason ?: JSONObject.NULL)
            put("isActive", lease.isActive)
        }
    }

    fun fromLeaseJson(obj: JSONObject): VisitLeaseSummary {
        return VisitLeaseSummary(
            leaseId = obj.getString("leaseId"),
            visitId = obj.getString("visitId"),
            sessionId = obj.getString("sessionId"),
            stationType = obj.getString("stationType"),
            stationLabel = obj.optString("stationLabel", DatabaseConstants.VisitStage.displayLabel(obj.getString("stationType"))),
            userId = obj.getString("userId"),
            userName = obj.optString("userName", obj.getString("userId")),
            deviceId = obj.getString("deviceId"),
            deviceName = obj.optNullableString("deviceName"),
            claimedAt = obj.optLong("claimedAt", 0L),
            expiresAt = obj.optLong("expiresAt", 0L),
            lastRenewedAt = obj.optLong("lastRenewedAt", 0L),
            releasedAt = obj.optNullableLong("releasedAt"),
            releaseReason = obj.optNullableString("releaseReason"),
            isActive = obj.optBoolean("isActive", false),
        )
    }

    fun toStationEntryJson(entry: StationQueueEntrySummary): JSONObject {
        return JSONObject().apply {
            put("stationId", entry.stationId)
            put("visitId", entry.visitId)
            put("sessionId", entry.sessionId)
            put("stationType", entry.stationType)
            put("stationLabel", entry.stationLabel)
            put("stageOrder", entry.stageOrder)
            put("queueNumber", entry.queueNumber)
            put("visitQueueNumber", entry.visitQueueNumber)
            put("queueStatus", entry.queueStatus)
            put("queueStatusLabel", entry.queueStatusLabel)
            put("participantId", entry.participantId)
            put("participantCode", entry.participantCode)
            put("participantName", entry.participantName)
            put("categoryAtVisit", entry.categoryAtVisit)
            put("categoryLabel", entry.categoryLabel)
            put("visitStatus", entry.visitStatus)
            put("currentStage", entry.currentStage)
            put("queuedAt", entry.queuedAt)
            put("startedAt", entry.startedAt ?: JSONObject.NULL)
            put("finishedAt", entry.finishedAt ?: JSONObject.NULL)
            put("handledByUserId", entry.handledByUserId ?: JSONObject.NULL)
            put("handledByName", entry.handledByName ?: JSONObject.NULL)
            put("completedByUserId", entry.completedByUserId ?: JSONObject.NULL)
            put("completedByName", entry.completedByName ?: JSONObject.NULL)
            put("notes", entry.notes ?: JSONObject.NULL)
            put("activeLease", entry.activeLease?.let(::toLeaseJson) ?: JSONObject.NULL)
        }
    }

    fun fromStationEntryJson(obj: JSONObject): StationQueueEntrySummary {
        return StationQueueEntrySummary(
            stationId = obj.getString("stationId"),
            visitId = obj.getString("visitId"),
            sessionId = obj.getString("sessionId"),
            stationType = obj.getString("stationType"),
            stationLabel = obj.optString("stationLabel", obj.getString("stationType")),
            stageOrder = obj.optInt("stageOrder", 0),
            queueNumber = obj.optInt("queueNumber", 0),
            visitQueueNumber = obj.optInt("visitQueueNumber", 0),
            queueStatus = obj.getString("queueStatus"),
            queueStatusLabel = obj.optString("queueStatusLabel", obj.getString("queueStatus")),
            participantId = obj.getString("participantId"),
            participantCode = obj.optString("participantCode", "-"),
            participantName = obj.optString("participantName", "Peserta"),
            categoryAtVisit = obj.optString("categoryAtVisit", ""),
            categoryLabel = obj.optString("categoryLabel", ""),
            visitStatus = obj.optString("visitStatus", DatabaseConstants.VisitStatus.REGISTERED),
            currentStage = obj.optString("currentStage", DatabaseConstants.VisitStage.REGISTRATION),
            queuedAt = obj.optLong("queuedAt", 0L),
            startedAt = obj.optNullableLong("startedAt"),
            finishedAt = obj.optNullableLong("finishedAt"),
            handledByUserId = obj.optNullableString("handledByUserId"),
            handledByName = obj.optNullableString("handledByName"),
            completedByUserId = obj.optNullableString("completedByUserId"),
            completedByName = obj.optNullableString("completedByName"),
            notes = obj.optNullableString("notes"),
            activeLease = obj.optJSONObject("activeLease")?.let(::fromLeaseJson),
        )
    }

    fun toEventJson(evt: VisitEventSummary): JSONObject {
        return JSONObject().apply {
            put("eventId", evt.eventId)
            put("visitId", evt.visitId)
            put("sessionId", evt.sessionId ?: JSONObject.NULL)
            put("eventType", evt.eventType)
            put("eventDetail", evt.eventDetail ?: JSONObject.NULL)
            put("previousStatus", evt.previousStatus ?: JSONObject.NULL)
            put("newStatus", evt.newStatus ?: JSONObject.NULL)
            put("stationType", evt.stationType ?: JSONObject.NULL)
            put("actorUserId", evt.actorUserId ?: JSONObject.NULL)
            put("actorName", evt.actorName ?: JSONObject.NULL)
            put("actorDeviceId", evt.actorDeviceId ?: JSONObject.NULL)
            put("occurredAt", evt.occurredAt)
        }
    }

    fun fromEventJson(obj: JSONObject): VisitEventSummary {
        return VisitEventSummary(
            eventId = obj.getString("eventId"),
            visitId = obj.getString("visitId"),
            sessionId = obj.optNullableString("sessionId"),
            eventType = obj.getString("eventType"),
            eventDetail = obj.optNullableString("eventDetail"),
            previousStatus = obj.optNullableString("previousStatus"),
            newStatus = obj.optNullableString("newStatus"),
            stationType = obj.optNullableString("stationType"),
            actorUserId = obj.optNullableString("actorUserId"),
            actorName = obj.optNullableString("actorName"),
            actorDeviceId = obj.optNullableString("actorDeviceId"),
            occurredAt = obj.optLong("occurredAt", 0L),
        )
    }

    fun toVisitSummaryJson(v: VisitSummary): JSONObject {
        return JSONObject().apply {
            put("visitId", v.visitId)
            put("sessionId", v.sessionId)
            put("sessionCode", v.sessionCode)
            put("sessionTitle", v.sessionTitle)
            put("sessionStatus", v.sessionStatus)
            put("participantId", v.participantId)
            put("participantCode", v.participantCode)
            put("participantName", v.participantName)
            put("categoryAtVisit", v.categoryAtVisit)
            put("categoryLabel", v.categoryLabel)
            put("queueNumber", v.queueNumber)
            put("visitStatus", v.visitStatus)
            put("visitStatusLabel", v.visitStatusLabel)
            put("currentStage", v.currentStage)
            put("currentStageLabel", v.currentStageLabel)
            put("arrivedAt", v.arrivedAt)
            put("registeredAt", v.registeredAt)
            put("completedAt", v.completedAt ?: JSONObject.NULL)
            put("cancelledAt", v.cancelledAt ?: JSONObject.NULL)
            put("cancellationReason", v.cancellationReason ?: JSONObject.NULL)
            put("cancelledByName", v.cancelledByName ?: JSONObject.NULL)
            put("registeredByUserId", v.registeredByUserId ?: JSONObject.NULL)
            put("registeredByName", v.registeredByName ?: JSONObject.NULL)
            put("registeredDeviceId", v.registeredDeviceId ?: JSONObject.NULL)
            put("notes", v.notes ?: JSONObject.NULL)
            put("activeLease", v.activeLease?.let(::toLeaseJson) ?: JSONObject.NULL)
            put("currentStationQueueNumber", v.currentStationQueueNumber ?: JSONObject.NULL)
            put("version", v.version)
        }
    }

    fun fromVisitSummaryJson(obj: JSONObject): VisitSummary {
        return VisitSummary(
            visitId = obj.getString("visitId"),
            sessionId = obj.getString("sessionId"),
            sessionCode = obj.optString("sessionCode", ""),
            sessionTitle = obj.optString("sessionTitle", ""),
            sessionStatus = obj.optString("sessionStatus", DatabaseConstants.SessionStatus.OPEN),
            participantId = obj.getString("participantId"),
            participantCode = obj.optString("participantCode", "-"),
            participantName = obj.optString("participantName", "Peserta"),
            categoryAtVisit = obj.optString("categoryAtVisit", ""),
            categoryLabel = obj.optString("categoryLabel", ""),
            queueNumber = obj.optInt("queueNumber", 0),
            visitStatus = obj.optString("visitStatus", DatabaseConstants.VisitStatus.REGISTERED),
            visitStatusLabel = obj.optString("visitStatusLabel", ""),
            currentStage = obj.optString("currentStage", DatabaseConstants.VisitStage.REGISTRATION),
            currentStageLabel = obj.optString("currentStageLabel", ""),
            arrivedAt = obj.optLong("arrivedAt", 0L),
            registeredAt = obj.optLong("registeredAt", 0L),
            completedAt = obj.optNullableLong("completedAt"),
            cancelledAt = obj.optNullableLong("cancelledAt"),
            cancellationReason = obj.optNullableString("cancellationReason"),
            cancelledByName = obj.optNullableString("cancelledByName"),
            registeredByUserId = obj.optNullableString("registeredByUserId"),
            registeredByName = obj.optNullableString("registeredByName"),
            registeredDeviceId = obj.optNullableString("registeredDeviceId"),
            notes = obj.optNullableString("notes"),
            activeLease = obj.optJSONObject("activeLease")?.let(::fromLeaseJson),
            currentStationQueueNumber = if (obj.has("currentStationQueueNumber") && !obj.isNull("currentStationQueueNumber")) {
                obj.optInt("currentStationQueueNumber")
            } else {
                null
            },
            version = obj.optLong("version", 1L),
        )
    }

    fun toVisitDetailJson(bundle: VisitDetailBundle): JSONObject {
        return JSONObject().apply {
            put("visit", toVisitSummaryJson(bundle.visit))
            put("stations", JSONArray().apply { bundle.stations.forEach { put(toStationEntryJson(it)) } })
            put("events", JSONArray().apply { bundle.events.forEach { put(toEventJson(it)) } })
            put("leaseHistory", JSONArray().apply { bundle.leaseHistory.forEach { put(toLeaseJson(it)) } })
        }
    }

    fun fromVisitDetailJson(obj: JSONObject): VisitDetailBundle {
        val stationsArr = obj.optJSONArray("stations") ?: JSONArray()
        val eventsArr = obj.optJSONArray("events") ?: JSONArray()
        val leasesArr = obj.optJSONArray("leaseHistory") ?: JSONArray()
        return VisitDetailBundle(
            visit = fromVisitSummaryJson(obj.getJSONObject("visit")),
            stations = List(stationsArr.length()) { idx -> fromStationEntryJson(stationsArr.getJSONObject(idx)) },
            events = List(eventsArr.length()) { idx -> fromEventJson(eventsArr.getJSONObject(idx)) },
            leaseHistory = List(leasesArr.length()) { idx -> fromLeaseJson(leasesArr.getJSONObject(idx)) },
        )
    }

    fun toBucketJson(bucket: StationQueueBucket): JSONObject {
        return JSONObject().apply {
            put("stationType", bucket.stationType)
            put("stationLabel", bucket.stationLabel)
            put("waiting", JSONArray().apply { bucket.waiting.forEach { put(toStationEntryJson(it)) } })
            put("inProgress", JSONArray().apply { bucket.inProgress.forEach { put(toStationEntryJson(it)) } })
            put("completed", JSONArray().apply { bucket.completed.forEach { put(toStationEntryJson(it)) } })
        }
    }

    fun fromBucketJson(obj: JSONObject): StationQueueBucket {
        val waitingArr = obj.optJSONArray("waiting") ?: JSONArray()
        val inProgressArr = obj.optJSONArray("inProgress") ?: JSONArray()
        val completedArr = obj.optJSONArray("completed") ?: JSONArray()
        return StationQueueBucket(
            stationType = obj.getString("stationType"),
            stationLabel = obj.optString("stationLabel", obj.getString("stationType")),
            waiting = List(waitingArr.length()) { idx -> fromStationEntryJson(waitingArr.getJSONObject(idx)) },
            inProgress = List(inProgressArr.length()) { idx -> fromStationEntryJson(inProgressArr.getJSONObject(idx)) },
            completed = List(completedArr.length()) { idx -> fromStationEntryJson(completedArr.getJSONObject(idx)) },
        )
    }

    fun toSessionQueuesJson(snapshot: SessionQueuesSnapshot): JSONObject {
        return JSONObject().apply {
            put("sessionId", snapshot.sessionId)
            put("sessionCode", snapshot.sessionCode)
            put("sessionTitle", snapshot.sessionTitle)
            put("sessionStatus", snapshot.sessionStatus)
            put("measurement", toBucketJson(snapshot.measurement))
            put("examination", toBucketJson(snapshot.examination))
            put("service", toBucketJson(snapshot.service))
            put("totalActiveLeases", snapshot.totalActiveLeases)
        }
    }

    fun fromSessionQueuesJson(obj: JSONObject): SessionQueuesSnapshot {
        return SessionQueuesSnapshot(
            sessionId = obj.getString("sessionId"),
            sessionCode = obj.optString("sessionCode", ""),
            sessionTitle = obj.optString("sessionTitle", ""),
            sessionStatus = obj.optString("sessionStatus", DatabaseConstants.SessionStatus.OPEN),
            measurement = fromBucketJson(obj.getJSONObject("measurement")),
            examination = fromBucketJson(obj.getJSONObject("examination")),
            service = fromBucketJson(obj.getJSONObject("service")),
            totalActiveLeases = obj.optInt("totalActiveLeases", 0),
        )
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    private fun JSONObject.optNullableLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key)
    }
}
