package com.example.core.hostserver

import com.example.core.auth.UserAuthAccountManager
import com.example.core.visit.VisitQueueJsonCodec
import com.example.core.visit.VisitQueueManager
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import org.json.JSONArray
import org.json.JSONObject

/**
 * Rute HTTPS ter-pinning untuk Pendaftaran Kunjungan, Antrean Stasiun, dan Klaim/Lease Atomik (Tahap 7B-1).
 * Seluruh endpoint mensyaratkan kredensial ganda:
 * 1. Header `Authorization: Bearer <deviceAccessToken>`
 * 2. Header `X-User-Session-Token: <userSessionToken>`
 */
internal object VisitQueueHostRoutes {

    fun install(
        route: Route,
        authValidator: HostAuthValidator,
        visitQueueManager: VisitQueueManager,
        runAuthorizedBlock: suspend (ApplicationCall, suspend () -> Unit) -> Unit,
        respondError: suspend (ApplicationCall, HttpStatusCode, String, String) -> Unit,
    ) {
        with(route) {
            get("/visits/participants/lookup") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val sessionId = call.request.queryParameters["sessionId"].orEmpty()
                val query = call.request.queryParameters["query"].orEmpty()
                runAuthorizedBlock(call) {
                    val items = visitQueueManager.searchParticipantsForRegistration(
                        actorSessionToken = userToken,
                        sessionId = sessionId,
                        rawQuery = query,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val arr = JSONArray().apply {
                        items.forEach { put(VisitQueueJsonCodec.toLookupJson(it)) }
                    }
                    call.respondText(
                        text = JSONObject().put("participants", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/register") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pendaftaran kunjungan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val sessionId = bodyJson.optString("sessionId", "")
                val participantIdOrQr = bodyJson.optString("participantIdOrQr", "")
                val notes = bodyJson.optString("notes").takeIf { it.isNotBlank() && it != "null" }
                runAuthorizedBlock(call) {
                    val detail = visitQueueManager.registerVisit(
                        actorSessionToken = userToken,
                        sessionId = sessionId,
                        participantIdOrQr = participantIdOrQr,
                        notes = notes,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(detail)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.Created,
                    )
                }
            }

            get("/sessions/{sessionId}/visits") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val sessionId = call.parameters["sessionId"].orEmpty()
                val qp = call.request.queryParameters
                val search = qp["search"].orEmpty()
                val statusFilter = qp["status"]
                val stageFilter = qp["stage"]
                runAuthorizedBlock(call) {
                    val list = visitQueueManager.listVisitsForSession(
                        actorSessionToken = userToken,
                        sessionId = sessionId,
                        search = search,
                        statusFilter = statusFilter,
                        stageFilter = stageFilter,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val arr = JSONArray().apply {
                        list.forEach { put(VisitQueueJsonCodec.toVisitSummaryJson(it)) }
                    }
                    call.respondText(
                        text = JSONObject().put("visits", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/sessions/{sessionId}/queues") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val sessionId = call.parameters["sessionId"].orEmpty()
                runAuthorizedBlock(call) {
                    val snapshot = visitQueueManager.getSessionQueues(
                        actorSessionToken = userToken,
                        sessionId = sessionId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("queues", VisitQueueJsonCodec.toSessionQueuesJson(snapshot)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/visits/{visitId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                runAuthorizedBlock(call) {
                    val detail = visitQueueManager.getVisitDetail(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(detail)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/visits/{visitId}/history") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                runAuthorizedBlock(call) {
                    val events = visitQueueManager.getVisitHistory(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val arr = JSONArray().apply {
                        events.forEach { put(VisitQueueJsonCodec.toEventJson(it)) }
                    }
                    call.respondText(
                        text = JSONObject().put("events", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/cancel") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pembatalan kunjungan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val reason = bodyJson.optString("reason", "")
                runAuthorizedBlock(call) {
                    val detail = visitQueueManager.cancelVisit(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        reason = reason,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(detail)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            put("/visits/{visitId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@put
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@put respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pembaruan kunjungan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val notes = bodyJson.optString("notes").takeIf { it.isNotBlank() && it != "null" }
                val correctionReason = bodyJson.optString("correctionReason", "")
                val expectedVersion = if (bodyJson.has("expectedVersion") && !bodyJson.isNull("expectedVersion")) {
                    bodyJson.optLong("expectedVersion")
                } else {
                    null
                }
                runAuthorizedBlock(call) {
                    val detail = visitQueueManager.updateVisitDetails(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        notes = notes,
                        correctionReason = correctionReason,
                        expectedVersion = expectedVersion,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(detail)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/claim") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload klaim kunjungan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val stationType = bodyJson.optString("stationType", "")
                val leaseDurationMs = if (bodyJson.has("leaseDurationMs") && !bodyJson.isNull("leaseDurationMs")) {
                    bodyJson.optLong("leaseDurationMs", VisitQueueManager.DEFAULT_LEASE_DURATION_MS)
                } else {
                    VisitQueueManager.DEFAULT_LEASE_DURATION_MS
                }
                runAuthorizedBlock(call) {
                    val detail = visitQueueManager.claimVisitStage(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        stationType = stationType,
                        leaseDurationMs = leaseDurationMs,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(detail)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/renew-lease") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val rawBody = runCatching { call.receiveText() }.getOrDefault("{}")
                val bodyJson = if (rawBody.isBlank()) JSONObject() else runCatching { JSONObject(rawBody) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload perpanjangan klaim tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val leaseDurationMs = if (bodyJson.has("leaseDurationMs") && !bodyJson.isNull("leaseDurationMs")) {
                    bodyJson.optLong("leaseDurationMs", VisitQueueManager.DEFAULT_LEASE_DURATION_MS)
                } else {
                    VisitQueueManager.DEFAULT_LEASE_DURATION_MS
                }
                runAuthorizedBlock(call) {
                    val detail = visitQueueManager.renewLease(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        leaseDurationMs = leaseDurationMs,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(detail)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/release-claim") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val rawBody = runCatching { call.receiveText() }.getOrDefault("{}")
                val bodyJson = if (rawBody.isBlank()) JSONObject() else runCatching { JSONObject(rawBody) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pelepasan klaim tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val reason = bodyJson.optString("reason").takeIf { it.isNotBlank() && it != "null" }
                runAuthorizedBlock(call) {
                    val detail = visitQueueManager.releaseLease(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        reason = reason,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(detail)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/start-stage") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload mulai tahap tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val stationType = bodyJson.optString("stationType", "")
                runAuthorizedBlock(call) {
                    val detail = visitQueueManager.startStationStage(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        stationType = stationType,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(detail)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/complete-stage") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload selesai tahap tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val stationType = bodyJson.optString("stationType", "")
                val notes = bodyJson.optString("notes").takeIf { it.isNotBlank() && it != "null" }
                runAuthorizedBlock(call) {
                    val detail = visitQueueManager.completeStationStage(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        stationType = stationType,
                        notes = notes,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("visitDetail", VisitQueueJsonCodec.toVisitDetailJson(detail)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }
        }
    }

    private suspend fun validateDeviceAuth(
        call: ApplicationCall,
        authValidator: HostAuthValidator,
        respondError: suspend (ApplicationCall, HttpStatusCode, String, String) -> Unit,
    ): HostAuthValidationResult.Allowed? {
        val allowed = authValidator.validate(
            call.request.headers["Authorization"],
            call.request.origin.remoteHost,
        ) as? HostAuthValidationResult.Allowed
        if (allowed == null) {
            respondError(
                call,
                HttpStatusCode.Unauthorized,
                "MISSING_DEVICE_AUTH",
                "Perangkat belum terautentikasi.",
            )
            return null
        }
        return allowed
    }
}
