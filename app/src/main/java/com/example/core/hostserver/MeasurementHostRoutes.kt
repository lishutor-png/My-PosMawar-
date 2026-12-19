package com.example.core.hostserver

import com.example.core.auth.UserAuthAccountManager
import com.example.core.measurement.MeasurementJsonCodec
import com.example.core.measurement.MeasurementManager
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
 * Rute HTTPS ter-pinning untuk Pengukuran Dasar Peserta Posyandu (Tahap 7B-2).
 * Seluruh endpoint mensyaratkan kredensial ganda:
 * 1. Header `Authorization: Bearer <deviceAccessToken>`
 * 2. Header `X-User-Session-Token: <userSessionToken>`
 */
internal object MeasurementHostRoutes {

    fun install(
        route: Route,
        authValidator: HostAuthValidator,
        measurementManager: MeasurementManager,
        runAuthorizedBlock: suspend (ApplicationCall, suspend () -> Unit) -> Unit,
        respondError: suspend (ApplicationCall, HttpStatusCode, String, String) -> Unit,
    ) {
        with(route) {
            get("/visits/{visitId}/measurements/form-context") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                runAuthorizedBlock(call) {
                    val context = measurementManager.getFormContext(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("formContext", MeasurementJsonCodec.toFormContextJson(context)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/visits/{visitId}/measurements") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                runAuthorizedBlock(call) {
                    val items = measurementManager.getMeasurementsForVisit(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val arr = JSONArray().apply {
                        items.forEach { put(MeasurementJsonCodec.toRecordSummaryJson(it)) }
                    }
                    call.respondText(
                        text = JSONObject().put("measurements", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/measurements") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pengukuran tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val expectedParticipantId = bodyJson.optString("participantId").takeIf { it.isNotBlank() && it != "null" }
                val expectedSessionId = bodyJson.optString("sessionId").takeIf { it.isNotBlank() && it != "null" }
                val payload = MeasurementJsonCodec.fromInputPayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val outcome = measurementManager.saveVisitMeasurement(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        payload = payload,
                        expectedParticipantId = expectedParticipantId,
                        expectedSessionId = expectedSessionId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = MeasurementJsonCodec.toSaveOutcomeJson(outcome).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.Created,
                    )
                }
            }

            get("/participants/{participantId}/measurements") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val participantId = call.parameters["participantId"].orEmpty()
                val fromDate = call.request.queryParameters["fromDate"]
                val toDate = call.request.queryParameters["toDate"]
                runAuthorizedBlock(call) {
                    val bundle = measurementManager.getParticipantMeasurementHistory(
                        actorSessionToken = userToken,
                        participantId = participantId,
                        fromDateIso = fromDate,
                        toDateIso = toDate,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("history", MeasurementJsonCodec.toHistoryBundleJson(bundle)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/measurements/{measurementId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val measurementId = call.parameters["measurementId"].orEmpty()
                runAuthorizedBlock(call) {
                    val record = measurementManager.getMeasurementDetail(
                        actorSessionToken = userToken,
                        measurementIdOrGroupId = measurementId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", MeasurementJsonCodec.toRecordSummaryJson(record)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            put("/measurements/{measurementId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@put
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@put respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload koreksi pengukuran tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val measurementId = call.parameters["measurementId"].orEmpty()
                val correctionReason = bodyJson.optString("correctionReason", "")
                val payload = MeasurementJsonCodec.fromInputPayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val updated = measurementManager.updateMeasurement(
                        actorSessionToken = userToken,
                        measurementIdOrGroupId = measurementId,
                        payload = payload,
                        correctionReason = correctionReason,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", MeasurementJsonCodec.toRecordSummaryJson(updated)).toString(),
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
