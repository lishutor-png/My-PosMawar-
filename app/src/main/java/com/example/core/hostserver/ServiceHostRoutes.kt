package com.example.core.hostserver

import com.example.core.auth.UserAuthAccountManager
import com.example.core.service.ServiceJsonCodec
import com.example.core.service.ServiceManager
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
 * Rute HTTPS ter-pinning untuk Modul Meja Layanan Posyandu (Tahap 7B-4).
 * Seluruh endpoint mensyaratkan kredensial ganda:
 * 1. Header `Authorization: Bearer <deviceAccessToken>`
 * 2. Header `X-User-Session-Token: <userSessionToken>`
 */
internal object ServiceHostRoutes {

    fun install(
        route: Route,
        authValidator: HostAuthValidator,
        serviceManager: ServiceManager,
        runAuthorizedBlock: suspend (ApplicationCall, suspend () -> Unit) -> Unit,
        respondError: suspend (ApplicationCall, HttpStatusCode, String, String) -> Unit,
    ) {
        with(route) {
            // Rute statis `/services/catalog*` didaftarkan terlebih dahulu agar tidak bertabrakan dengan `/services/{serviceId}`
            get("/services/catalog") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val categoryGroup = call.request.queryParameters["categoryGroup"]
                val includeInactive = call.request.queryParameters["includeInactive"]?.toBooleanStrictOrNull() ?: false
                runAuthorizedBlock(call) {
                    val items = serviceManager.getCatalog(
                        actorSessionToken = userToken,
                        categoryGroup = categoryGroup,
                        includeInactive = includeInactive,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val arr = JSONArray().apply { items.forEach { put(ServiceJsonCodec.toCatalogItemJson(it)) } }
                    call.respondText(
                        text = JSONObject().put("items", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/services/catalog") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload item katalog layanan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val payload = ServiceJsonCodec.fromCatalogUpsertJson(bodyJson)
                runAuthorizedBlock(call) {
                    val created = serviceManager.createCatalogItem(
                        actorSessionToken = userToken,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("item", ServiceJsonCodec.toCatalogItemJson(created)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.Created,
                    )
                }
            }

            put("/services/catalog/{catalogItemId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@put
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@put respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pembaruan katalog layanan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val catalogItemId = call.parameters["catalogItemId"].orEmpty()
                val payload = ServiceJsonCodec.fromCatalogUpsertJson(bodyJson)
                runAuthorizedBlock(call) {
                    val updated = serviceManager.updateCatalogItem(
                        actorSessionToken = userToken,
                        catalogItemId = catalogItemId,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("item", ServiceJsonCodec.toCatalogItemJson(updated)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/services/catalog/{catalogItemId}/toggle-active") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload status aktif katalog tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val catalogItemId = call.parameters["catalogItemId"].orEmpty()
                if (!bodyJson.has("isActive")) {
                    return@post respondError(call, HttpStatusCode.BadRequest, "MISSING_FIELD", "Field isActive wajib diisi.")
                }
                val isActive = bodyJson.getBoolean("isActive")
                runAuthorizedBlock(call) {
                    val updated = serviceManager.toggleCatalogItemActive(
                        actorSessionToken = userToken,
                        catalogItemId = catalogItemId,
                        isActive = isActive,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("item", ServiceJsonCodec.toCatalogItemJson(updated)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/visits/{visitId}/services/form-context") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                runAuthorizedBlock(call) {
                    val context = serviceManager.getFormContext(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("formContext", ServiceJsonCodec.toFormContextJson(context)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/visits/{visitId}/services") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                runAuthorizedBlock(call) {
                    val items = serviceManager.getServicesForVisit(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val arr = JSONArray().apply { items.forEach { put(ServiceJsonCodec.toServiceRecordJson(it)) } }
                    call.respondText(
                        text = JSONObject().put("services", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/services") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pencatatan layanan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val expectedParticipantId = bodyJson.optString("participantId").takeIf { it.isNotBlank() && it != "null" }
                val expectedSessionId = bodyJson.optString("sessionId").takeIf { it.isNotBlank() && it != "null" }
                val payload = ServiceJsonCodec.fromInputPayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val saved = serviceManager.saveVisitService(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        payload = payload,
                        expectedParticipantId = expectedParticipantId,
                        expectedSessionId = expectedSessionId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", ServiceJsonCodec.toServiceRecordJson(saved)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.Created,
                    )
                }
            }

            get("/services/{serviceId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val serviceId = call.parameters["serviceId"].orEmpty()
                runAuthorizedBlock(call) {
                    val record = serviceManager.getServiceDetail(
                        actorSessionToken = userToken,
                        serviceId = serviceId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", ServiceJsonCodec.toServiceRecordJson(record)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            put("/services/{serviceId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@put
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@put respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload koreksi layanan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val serviceId = call.parameters["serviceId"].orEmpty()
                val correctionReason = bodyJson.optString("correctionReason", "")
                val payload = ServiceJsonCodec.fromInputPayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val updated = serviceManager.updateService(
                        actorSessionToken = userToken,
                        serviceId = serviceId,
                        payload = payload,
                        correctionReason = correctionReason,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", ServiceJsonCodec.toServiceRecordJson(updated)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/services/{serviceId}/complete") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull() ?: JSONObject()
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val serviceId = call.parameters["serviceId"].orEmpty()
                val notes = bodyJson.optString("notes").takeIf { it.isNotBlank() && it != "null" }
                runAuthorizedBlock(call) {
                    val outcome = serviceManager.completeServiceStage(
                        actorSessionToken = userToken,
                        serviceIdOrVisitId = serviceId,
                        completionNotes = notes,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = ServiceJsonCodec.toSaveOutcomeJson(outcome).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/participants/{participantId}/services") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val participantId = call.parameters["participantId"].orEmpty()
                val fromDate = call.request.queryParameters["fromDate"]
                val toDate = call.request.queryParameters["toDate"]
                runAuthorizedBlock(call) {
                    val bundle = serviceManager.getParticipantServiceHistory(
                        actorSessionToken = userToken,
                        participantId = participantId,
                        fromDateIso = fromDate,
                        toDateIso = toDate,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("history", ServiceJsonCodec.toParticipantHistoryJson(bundle)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/sessions/{sessionId}/services/summary") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val sessionId = call.parameters["sessionId"].orEmpty()
                runAuthorizedBlock(call) {
                    val summary = serviceManager.getSessionServiceSummary(
                        actorSessionToken = userToken,
                        sessionId = sessionId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("summary", ServiceJsonCodec.toSessionSummaryJson(summary)).toString(),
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
