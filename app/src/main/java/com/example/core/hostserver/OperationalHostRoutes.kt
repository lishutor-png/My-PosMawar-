package com.example.core.hostserver

import com.example.core.auth.UserAuthAccountManager
import com.example.core.operations.OperationalJsonCodec
import com.example.core.operations.VisitCompletionAndSessionSummaryManager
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
import org.json.JSONObject

/**
 * Rute HTTPS ter-pinning untuk Tahap 7B-6:
 * - Checklist & pengecualian tahapan kunjungan
 * - Penyelesaian & koreksi resmi kunjungan
 * - Ringkasan kunjungan individu
 * - Rekap operasional sesi Posyandu
 * - Tinjauan penutupan sesi & koreksi resmi sesi tertutup
 */
internal object OperationalHostRoutes {

    fun install(
        route: Route,
        authValidator: HostAuthValidator,
        operationalManager: VisitCompletionAndSessionSummaryManager,
        runAuthorizedBlock: suspend (ApplicationCall, suspend () -> Unit) -> Unit,
        respondError: suspend (ApplicationCall, HttpStatusCode, String, String) -> Unit,
    ) {
        with(route) {
            get("/visits/{visitId}/completion-checklist") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                runAuthorizedBlock(call) {
                    val checklist = operationalManager.getVisitCompletionChecklist(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("checklist", OperationalJsonCodec.toChecklistJson(checklist)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/stage-exception") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pengecualian tahap tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val request = OperationalJsonCodec.fromRecordStageExceptionJson(bodyJson)
                runAuthorizedBlock(call) {
                    val checklist = operationalManager.recordStageException(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        request = request,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("checklist", OperationalJsonCodec.toChecklistJson(checklist)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/complete") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload penyelesaian kunjungan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val request = OperationalJsonCodec.fromCompleteVisitJson(bodyJson)
                runAuthorizedBlock(call) {
                    val checklist = operationalManager.completeVisit(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        request = request,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("checklist", OperationalJsonCodec.toChecklistJson(checklist)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/correct") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload koreksi kunjungan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val request = OperationalJsonCodec.fromCorrectCompletedVisitJson(bodyJson)
                runAuthorizedBlock(call) {
                    val checklist = operationalManager.correctCompletedVisit(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        request = request,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("checklist", OperationalJsonCodec.toChecklistJson(checklist)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/visits/{visitId}/summary") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                runAuthorizedBlock(call) {
                    val summary = operationalManager.getVisitOperationalSummary(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("summary", OperationalJsonCodec.toVisitOperationalSummaryJson(summary)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/sessions/{sessionId}/operational-summary") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val sessionId = call.parameters["sessionId"].orEmpty()
                runAuthorizedBlock(call) {
                    val summary = operationalManager.getSessionOperationalSummary(
                        actorSessionToken = userToken,
                        sessionId = sessionId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("summary", OperationalJsonCodec.toSessionOperationalSummaryJson(summary)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/sessions/{sessionId}/closing-review") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val sessionId = call.parameters["sessionId"].orEmpty()
                runAuthorizedBlock(call) {
                    val review = operationalManager.getSessionClosingReview(
                        actorSessionToken = userToken,
                        sessionId = sessionId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("review", OperationalJsonCodec.toSessionClosingReviewJson(review)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/sessions/{sessionId}/close-with-review") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload penutupan sesi tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val sessionId = call.parameters["sessionId"].orEmpty()
                val request = OperationalJsonCodec.fromCloseSessionWithReviewJson(bodyJson)
                runAuthorizedBlock(call) {
                    val review = operationalManager.closeSessionWithReview(
                        actorSessionToken = userToken,
                        sessionId = sessionId,
                        request = request,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("review", OperationalJsonCodec.toSessionClosingReviewJson(review)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/sessions/{sessionId}/correct-closed") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload koreksi sesi tertutup tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val sessionId = call.parameters["sessionId"].orEmpty()
                val request = OperationalJsonCodec.fromCorrectClosedSessionJson(bodyJson)
                runAuthorizedBlock(call) {
                    val review = operationalManager.correctClosedSession(
                        actorSessionToken = userToken,
                        sessionId = sessionId,
                        request = request,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("review", OperationalJsonCodec.toSessionClosingReviewJson(review)).toString(),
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
