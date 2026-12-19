package com.example.core.hostserver

import com.example.core.auth.UserAuthAccountManager
import com.example.core.examination.ExaminationFormGroup
import com.example.core.examination.ExaminationJsonCodec
import com.example.core.examination.ExaminationManager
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
 * Rute HTTPS ter-pinning untuk Pemeriksaan Kesehatan Peserta Posyandu (Tahap 7B-3).
 * Seluruh endpoint mensyaratkan kredensial ganda:
 * 1. Header `Authorization: Bearer <deviceAccessToken>`
 * 2. Header `X-User-Session-Token: <userSessionToken>`
 */
internal object ExaminationHostRoutes {

    fun install(
        route: Route,
        authValidator: HostAuthValidator,
        examinationManager: ExaminationManager,
        runAuthorizedBlock: suspend (ApplicationCall, suspend () -> Unit) -> Unit,
        respondError: suspend (ApplicationCall, HttpStatusCode, String, String) -> Unit,
    ) {
        with(route) {
            get("/examinations/danger-signs/catalog") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val formGroup = call.request.queryParameters["formGroup"]
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { raw -> runCatching { ExaminationFormGroup.valueOf(raw) }.getOrNull() }
                runAuthorizedBlock(call) {
                    val (entries, notice) = examinationManager.getDangerSignCatalog(
                        actorSessionToken = userToken,
                        formGroup = formGroup,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val arr = JSONArray().apply {
                        entries.forEach { put(ExaminationJsonCodec.toCatalogEntryJson(it)) }
                    }
                    call.respondText(
                        text = JSONObject()
                            .put("entries", arr)
                            .put("notice", notice)
                            .toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/examinations/danger-signs/catalog") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload konfigurasi tanda bahaya tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val arr = bodyJson.optJSONArray("entries") ?: JSONArray()
                val entries = List(arr.length()) { idx -> ExaminationJsonCodec.fromCatalogEntryJson(arr.getJSONObject(idx)) }
                runAuthorizedBlock(call) {
                    val saved = examinationManager.configureDangerSignGuidelines(
                        actorSessionToken = userToken,
                        entries = entries,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val outArr = JSONArray().apply {
                        saved.forEach { put(ExaminationJsonCodec.toCatalogEntryJson(it)) }
                    }
                    call.respondText(
                        text = JSONObject()
                            .put("entries", outArr)
                            .put("notice", examinationManager.dangerSignRegistry.getStatusNotice())
                            .toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/visits/{visitId}/examinations/form-context") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                runAuthorizedBlock(call) {
                    val context = examinationManager.getFormContext(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("formContext", ExaminationJsonCodec.toFormContextJson(context)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/visits/{visitId}/examinations") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                runAuthorizedBlock(call) {
                    val items = examinationManager.getExaminationsForVisit(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val arr = JSONArray().apply {
                        items.forEach { put(ExaminationJsonCodec.toRecordSummaryJson(it)) }
                    }
                    call.respondText(
                        text = JSONObject().put("examinations", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/visits/{visitId}/examinations") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pemeriksaan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val visitId = call.parameters["visitId"].orEmpty()
                val expectedParticipantId = bodyJson.optString("participantId").takeIf { it.isNotBlank() && it != "null" }
                val expectedSessionId = bodyJson.optString("sessionId").takeIf { it.isNotBlank() && it != "null" }
                val payload = ExaminationJsonCodec.fromInputPayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val saved = examinationManager.saveVisitExamination(
                        actorSessionToken = userToken,
                        visitId = visitId,
                        payload = payload,
                        expectedParticipantId = expectedParticipantId,
                        expectedSessionId = expectedSessionId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", ExaminationJsonCodec.toRecordSummaryJson(saved)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.Created,
                    )
                }
            }

            get("/participants/{participantId}/examinations") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val participantId = call.parameters["participantId"].orEmpty()
                val fromDate = call.request.queryParameters["fromDate"]
                val toDate = call.request.queryParameters["toDate"]
                runAuthorizedBlock(call) {
                    val bundle = examinationManager.getParticipantExaminationHistory(
                        actorSessionToken = userToken,
                        participantId = participantId,
                        fromDateIso = fromDate,
                        toDateIso = toDate,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("history", ExaminationJsonCodec.toHistoryBundleJson(bundle)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/examinations/{examinationId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val examinationId = call.parameters["examinationId"].orEmpty()
                runAuthorizedBlock(call) {
                    val record = examinationManager.getExaminationDetail(
                        actorSessionToken = userToken,
                        examinationIdOrVisitId = examinationId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", ExaminationJsonCodec.toRecordSummaryJson(record)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            put("/examinations/{examinationId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@put
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@put respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload koreksi pemeriksaan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val examinationId = call.parameters["examinationId"].orEmpty()
                val correctionReason = bodyJson.optString("correctionReason", "")
                val payload = ExaminationJsonCodec.fromInputPayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val updated = examinationManager.updateExamination(
                        actorSessionToken = userToken,
                        examinationId = examinationId,
                        payload = payload,
                        correctionReason = correctionReason,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", ExaminationJsonCodec.toRecordSummaryJson(updated)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/examinations/{examinationId}/complete") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull() ?: JSONObject()
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val examinationId = call.parameters["examinationId"].orEmpty()
                val notes = bodyJson.optString("notes").takeIf { it.isNotBlank() && it != "null" }
                runAuthorizedBlock(call) {
                    val outcome = examinationManager.completeExaminationStage(
                        actorSessionToken = userToken,
                        examinationId = examinationId,
                        completionNotes = notes,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = ExaminationJsonCodec.toSaveOutcomeJson(outcome).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/examinations/{examinationId}/refer") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload rujukan pemeriksaan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val examinationId = call.parameters["examinationId"].orEmpty()
                val referralReason = bodyJson.optString("referralReason", "")
                val referralDestination = bodyJson.optString("referralDestination", "")
                runAuthorizedBlock(call) {
                    val outcome = examinationManager.referExamination(
                        actorSessionToken = userToken,
                        examinationId = examinationId,
                        referralReason = referralReason,
                        referralDestination = referralDestination,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = ExaminationJsonCodec.toSaveOutcomeJson(outcome).toString(),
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
