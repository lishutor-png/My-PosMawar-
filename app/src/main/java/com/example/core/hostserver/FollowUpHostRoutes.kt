package com.example.core.hostserver

import com.example.core.auth.UserAuthAccountManager
import com.example.core.followup.FollowUpCancelPayload
import com.example.core.followup.FollowUpFilterQuery
import com.example.core.followup.FollowUpJsonCodec
import com.example.core.followup.FollowUpManager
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
 * Rute HTTPS ter-pinning untuk Modul Tindak Lanjut & Rujukan Peserta Posyandu (Tahap 7B-5).
 * Seluruh endpoint mensyaratkan kredensial ganda:
 * 1. Header `Authorization: Bearer <deviceAccessToken>`
 * 2. Header `X-User-Session-Token: <userSessionToken>`
 */
internal object FollowUpHostRoutes {

    fun install(
        route: Route,
        authValidator: HostAuthValidator,
        followUpManager: FollowUpManager,
        runAuthorizedBlock: suspend (ApplicationCall, suspend () -> Unit) -> Unit,
        respondError: suspend (ApplicationCall, HttpStatusCode, String, String) -> Unit,
    ) {
        with(route) {
            // Rute statis didaftarkan lebih dahulu agar tidak bertabrakan dengan `{followUpId}` / `{referralId}`
            get("/followups/dashboard") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                runAuthorizedBlock(call) {
                    val summary = followUpManager.getDashboardSummary(
                        actorSessionToken = userToken,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("dashboard", FollowUpJsonCodec.toDashboardJson(summary)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/followups/categories") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val includeInactive = call.request.queryParameters["includeInactive"]?.toBooleanStrictOrNull() ?: false
                runAuthorizedBlock(call) {
                    val items = followUpManager.getCategories(
                        actorSessionToken = userToken,
                        includeInactive = includeInactive,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val arr = JSONArray().apply { items.forEach { put(FollowUpJsonCodec.toCategoryJson(it)) } }
                    call.respondText(
                        text = JSONObject().put("categories", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/followups/categories") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload kategori tindak lanjut tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val payload = FollowUpJsonCodec.fromCategoryUpsertJson(bodyJson)
                runAuthorizedBlock(call) {
                    val created = followUpManager.createCategory(
                        actorSessionToken = userToken,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("category", FollowUpJsonCodec.toCategoryJson(created)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.Created,
                    )
                }
            }

            put("/followups/categories/{categoryId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@put
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@put respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pembaruan kategori tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val categoryId = call.parameters["categoryId"].orEmpty()
                val payload = FollowUpJsonCodec.fromCategoryUpsertJson(bodyJson)
                runAuthorizedBlock(call) {
                    val updated = followUpManager.updateCategory(
                        actorSessionToken = userToken,
                        categoryId = categoryId,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("category", FollowUpJsonCodec.toCategoryJson(updated)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/followups/form-context") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val participantId = call.request.queryParameters["participantId"]
                val visitId = call.request.queryParameters["visitId"]
                val editFollowUpId = call.request.queryParameters["editFollowUpId"]
                runAuthorizedBlock(call) {
                    val context = followUpManager.loadFollowUpFormContext(
                        actorSessionToken = userToken,
                        participantId = participantId,
                        visitId = visitId,
                        editFollowUpId = editFollowUpId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("formContext", FollowUpJsonCodec.toFollowUpFormContextJson(context)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/followups") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val filter = FollowUpFilterQuery(
                    searchQuery = call.request.queryParameters["search"].orEmpty(),
                    status = call.request.queryParameters["status"],
                    priority = call.request.queryParameters["priority"],
                    categoryCode = call.request.queryParameters["categoryCode"],
                    assignedToUserId = call.request.queryParameters["assignedToUserId"],
                    fromDate = call.request.queryParameters["fromDate"],
                    toDate = call.request.queryParameters["toDate"],
                    onlyOverdue = call.request.queryParameters["onlyOverdue"]?.toBooleanStrictOrNull() ?: false,
                    onlyUnassigned = call.request.queryParameters["onlyUnassigned"]?.toBooleanStrictOrNull() ?: false,
                )
                runAuthorizedBlock(call) {
                    val items = followUpManager.listFollowUps(
                        actorSessionToken = userToken,
                        filter = filter,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val arr = JSONArray().apply { items.forEach { put(FollowUpJsonCodec.toFollowUpRecordJson(it)) } }
                    call.respondText(
                        text = JSONObject().put("followUps", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/followups") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload tindak lanjut tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val payload = FollowUpJsonCodec.fromCreatePayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val created = followUpManager.createFollowUp(
                        actorSessionToken = userToken,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", FollowUpJsonCodec.toFollowUpRecordJson(created)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.Created,
                    )
                }
            }

            get("/followups/{followUpId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val followUpId = call.parameters["followUpId"].orEmpty()
                runAuthorizedBlock(call) {
                    val detail = followUpManager.getFollowUpDetail(
                        actorSessionToken = userToken,
                        followUpId = followUpId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("detail", FollowUpJsonCodec.toFollowUpDetailBundleJson(detail)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            put("/followups/{followUpId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@put
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@put respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload ubah tindak lanjut tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val followUpId = call.parameters["followUpId"].orEmpty()
                val payload = FollowUpJsonCodec.fromEditPayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val updated = followUpManager.editFollowUp(
                        actorSessionToken = userToken,
                        followUpId = followUpId,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", FollowUpJsonCodec.toFollowUpRecordJson(updated)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/followups/{followUpId}/assign") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload penugasan tindak lanjut tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val followUpId = call.parameters["followUpId"].orEmpty()
                val payload = FollowUpJsonCodec.fromAssignPayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val updated = followUpManager.assignFollowUp(
                        actorSessionToken = userToken,
                        followUpId = followUpId,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", FollowUpJsonCodec.toFollowUpRecordJson(updated)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/followups/{followUpId}/status") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pembaruan status tindak lanjut tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val followUpId = call.parameters["followUpId"].orEmpty()
                val payload = FollowUpJsonCodec.fromStatusUpdatePayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val updated = followUpManager.updateFollowUpStatus(
                        actorSessionToken = userToken,
                        followUpId = followUpId,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", FollowUpJsonCodec.toFollowUpRecordJson(updated)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/followups/{followUpId}/complete") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload penyelesaian tindak lanjut tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val followUpId = call.parameters["followUpId"].orEmpty()
                val payload = FollowUpJsonCodec.fromCompletePayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val updated = followUpManager.completeFollowUp(
                        actorSessionToken = userToken,
                        followUpId = followUpId,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", FollowUpJsonCodec.toFollowUpRecordJson(updated)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/followups/{followUpId}/cancel") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload pembatalan tindak lanjut tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val followUpId = call.parameters["followUpId"].orEmpty()
                val reason = bodyJson.optString("cancellationReason", "")
                runAuthorizedBlock(call) {
                    val updated = followUpManager.cancelFollowUp(
                        actorSessionToken = userToken,
                        followUpId = followUpId,
                        payload = FollowUpCancelPayload(cancellationReason = reason),
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", FollowUpJsonCodec.toFollowUpRecordJson(updated)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/participants/{participantId}/followups") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val participantId = call.parameters["participantId"].orEmpty()
                val filter = FollowUpFilterQuery(
                    searchQuery = call.request.queryParameters["search"].orEmpty(),
                    status = call.request.queryParameters["status"],
                    priority = call.request.queryParameters["priority"],
                    categoryCode = call.request.queryParameters["categoryCode"],
                    assignedToUserId = call.request.queryParameters["assignedToUserId"],
                    fromDate = call.request.queryParameters["fromDate"],
                    toDate = call.request.queryParameters["toDate"],
                )
                runAuthorizedBlock(call) {
                    val bundle = followUpManager.getParticipantFollowUpBundle(
                        actorSessionToken = userToken,
                        participantId = participantId,
                        filter = filter,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("bundle", FollowUpJsonCodec.toParticipantFollowUpBundleJson(bundle)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/referrals/form-context") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val participantId = call.request.queryParameters["participantId"]
                val followUpId = call.request.queryParameters["followUpId"]
                val visitId = call.request.queryParameters["visitId"]
                val sourceExaminationId = call.request.queryParameters["sourceExaminationId"]
                val sourceServiceId = call.request.queryParameters["sourceServiceId"]
                runAuthorizedBlock(call) {
                    val context = followUpManager.loadReferralFormContext(
                        actorSessionToken = userToken,
                        participantId = participantId,
                        followUpId = followUpId,
                        visitId = visitId,
                        sourceExaminationId = sourceExaminationId,
                        sourceServiceId = sourceServiceId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("formContext", FollowUpJsonCodec.toReferralFormContextJson(context)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            get("/referrals") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val status = call.request.queryParameters["status"]
                val participantId = call.request.queryParameters["participantId"]
                val search = call.request.queryParameters["search"].orEmpty()
                runAuthorizedBlock(call) {
                    val items = followUpManager.listReferrals(
                        actorSessionToken = userToken,
                        status = status,
                        participantId = participantId,
                        searchQuery = search,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    val arr = JSONArray().apply { items.forEach { put(FollowUpJsonCodec.toReferralRecordJson(it)) } }
                    call.respondText(
                        text = JSONObject().put("referrals", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/referrals") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload rujukan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val payload = FollowUpJsonCodec.fromReferralCreatePayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val created = followUpManager.createReferral(
                        actorSessionToken = userToken,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", FollowUpJsonCodec.toReferralRecordJson(created)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.Created,
                    )
                }
            }

            get("/referrals/{referralId}") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val referralId = call.parameters["referralId"].orEmpty()
                runAuthorizedBlock(call) {
                    val record = followUpManager.getReferralDetail(
                        actorSessionToken = userToken,
                        referralId = referralId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", FollowUpJsonCodec.toReferralRecordJson(record)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/referrals/{referralId}/approve") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull() ?: JSONObject()
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val referralId = call.parameters["referralId"].orEmpty()
                val payload = FollowUpJsonCodec.fromReferralApprovePayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val updated = followUpManager.approveReferral(
                        actorSessionToken = userToken,
                        referralId = referralId,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", FollowUpJsonCodec.toReferralRecordJson(updated)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/referrals/{referralId}/status") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val bodyJson = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload status rujukan tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                val referralId = call.parameters["referralId"].orEmpty()
                val payload = FollowUpJsonCodec.fromReferralStatusUpdatePayloadJson(bodyJson)
                runAuthorizedBlock(call) {
                    val updated = followUpManager.updateReferralStatus(
                        actorSessionToken = userToken,
                        referralId = referralId,
                        payload = payload,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("record", FollowUpJsonCodec.toReferralRecordJson(updated)).toString(),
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
