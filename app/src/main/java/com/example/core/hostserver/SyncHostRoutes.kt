package com.example.core.hostserver

import com.example.core.auth.UserAuthAccountManager
import com.example.core.sync.BatchHostOutcome
import com.example.core.sync.ConflictProtocolCodec
import com.example.core.sync.ConflictQueryOutcome
import com.example.core.sync.HostConflictResolutionService
import com.example.core.sync.HostInboundSyncService
import com.example.core.sync.HostOutboundMutationService
import com.example.core.sync.InboundChangesHostOutcome
import com.example.core.sync.InboundSnapshotHostOutcome
import com.example.core.sync.InboundSyncProtocolCodec
import com.example.core.sync.InboundSyncProtocolConstants
import com.example.core.sync.MutationLookupOutcome
import com.example.core.sync.OutboundSyncBatchConstants
import com.example.core.sync.OutboundSyncProtocolCodec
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
import org.json.JSONArray
import org.json.JSONObject

/**
 * Endpoint Ktor HTTPS untuk sinkronisasi dua arah Client <-> Host (Tahap 8B outbound & Tahap 8C inbound).
 * Semua rute ini diproteksi oleh `LocalHostAuthGuard` (device Bearer token) dan validasi live sesi kader.
 */
object SyncHostRoutes {

    fun install(
        route: Route,
        authValidator: HostAuthValidator,
        outboundMutationService: HostOutboundMutationService,
        inboundSyncService: HostInboundSyncService? = null,
        conflictResolutionService: HostConflictResolutionService? = null,
        respondError: suspend (ApplicationCall, HttpStatusCode, String, String) -> Unit,
    ) {
        route.get("/sync/status") {
            val diag = inboundSyncService?.let {
                runCatching { it.getSyncDiagnosticsSnapshot() }.getOrNull()
            }
            call.respondText(
                text = JSONObject().apply {
                    put("status", "READY_FOR_STAGE_8E")
                    put("outboundSyncEnabled", true)
                    put("inboundSyncEnabled", inboundSyncService != null)
                    put("conflictResolutionEnabled", conflictResolutionService != null)
                    put("inboundSchemaVersion", InboundSyncProtocolConstants.SCHEMA_VERSION)
                    put("maxInboundDeltaLimit", InboundSyncProtocolConstants.MAX_DELTA_LIMIT)
                    put("maxInboundSnapshotLimit", InboundSyncProtocolConstants.MAX_SNAPSHOT_LIMIT)
                    put("maxBatchMutations", OutboundSyncBatchConstants.MAX_BATCH_MUTATIONS)
                    put("maxBatchBytes", OutboundSyncBatchConstants.MAX_BATCH_BYTES)
                    put("maxPayloadBytes", OutboundSyncBatchConstants.MAX_SINGLE_PAYLOAD_BYTES)
                    if (diag != null) {
                        put("latestJournalCursor", diag.first)
                        put("hostSyncEpoch", diag.second)
                    }
                    put(
                        "allowlistedOperations",
                        JSONArray().apply {
                            put("OFFLINE_DRAFT_NOTE")
                            put("OFFLINE_PARTICIPANT_DRAFT")
                            put("OFFLINE_FAMILY_CONTACT_DRAFT")
                        },
                    )
                    put("message", "Host siap melayani sinkronisasi dua arah, resolusi konflik, & pemulihan (Tahap 8B-8E) melalui HTTPS ter-pinning.")
                }.toString(),
                contentType = ContentType.Application.Json,
                status = HttpStatusCode.OK,
            )
        }

        route.get("/sync/changes") {
            val service = inboundSyncService ?: return@get respondError(
                call,
                HttpStatusCode.ServiceUnavailable,
                "INBOUND_SYNC_UNAVAILABLE",
                "Layanan sinkronisasi inbound belum aktif pada server Host.",
            )
            val deviceAuth = authValidator.validate(
                call.request.headers["Authorization"],
                call.request.origin.remoteHost,
            ) as? HostAuthValidationResult.Allowed
                ?: return@get respondError(
                    call,
                    HttpStatusCode.Unauthorized,
                    "MISSING_DEVICE_AUTH",
                    "Perangkat Client belum terautentikasi.",
                )

            val rawCursor = call.request.queryParameters["cursor"]
            val cursor = if (rawCursor.isNullOrBlank()) {
                0L
            } else {
                rawCursor.trim().toLongOrNull() ?: return@get respondError(
                    call,
                    HttpStatusCode.BadRequest,
                    "INVALID_CURSOR",
                    "Parameter cursor harus berupa angka bulat.",
                )
            }
            val rawLimit = call.request.queryParameters["limit"]
            val limit = if (rawLimit.isNullOrBlank()) {
                InboundSyncProtocolConstants.DEFAULT_DELTA_LIMIT
            } else {
                rawLimit.trim().toIntOrNull() ?: return@get respondError(
                    call,
                    HttpStatusCode.BadRequest,
                    "INVALID_LIMIT",
                    "Parameter limit harus berupa angka bulat positif.",
                )
            }
            val scopes = call.request.queryParameters["scope"]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?: emptySet()
            val expectedHostEpoch = call.request.queryParameters["hostEpoch"]
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
            when (
                val outcome = service.fetchChanges(
                    authenticatedDeviceId = deviceAuth.clientId,
                    userSessionToken = userToken,
                    cursor = cursor,
                    limit = limit,
                    requestedScopes = scopes,
                    expectedHostEpoch = expectedHostEpoch,
                )
            ) {
                is InboundChangesHostOutcome.Success -> {
                    call.respondText(
                        text = InboundSyncProtocolCodec.encodeChangesResponse(outcome.response).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }

                is InboundChangesHostOutcome.AuthRejected -> {
                    respondError(
                        call,
                        HttpStatusCode.fromValue(outcome.httpStatusCode),
                        outcome.errorCode,
                        outcome.safeMessage,
                    )
                }

                is InboundChangesHostOutcome.BadRequest -> {
                    respondError(
                        call,
                        HttpStatusCode.BadRequest,
                        outcome.errorCode,
                        outcome.safeMessage,
                    )
                }
            }
        }

        route.get("/sync/snapshot") {
            val service = inboundSyncService ?: return@get respondError(
                call,
                HttpStatusCode.ServiceUnavailable,
                "INBOUND_SYNC_UNAVAILABLE",
                "Layanan sinkronisasi snapshot inbound belum aktif pada server Host.",
            )
            val deviceAuth = authValidator.validate(
                call.request.headers["Authorization"],
                call.request.origin.remoteHost,
            ) as? HostAuthValidationResult.Allowed
                ?: return@get respondError(
                    call,
                    HttpStatusCode.Unauthorized,
                    "MISSING_DEVICE_AUTH",
                    "Perangkat Client belum terautentikasi.",
                )

            val rawOffset = call.request.queryParameters["offset"]
            val offset = if (rawOffset.isNullOrBlank()) {
                0
            } else {
                rawOffset.trim().toIntOrNull() ?: return@get respondError(
                    call,
                    HttpStatusCode.BadRequest,
                    "INVALID_OFFSET",
                    "Parameter offset snapshot harus berupa angka bulat.",
                )
            }
            val rawLimit = call.request.queryParameters["limit"]
            val limit = if (rawLimit.isNullOrBlank()) {
                InboundSyncProtocolConstants.DEFAULT_SNAPSHOT_LIMIT
            } else {
                rawLimit.trim().toIntOrNull() ?: return@get respondError(
                    call,
                    HttpStatusCode.BadRequest,
                    "INVALID_LIMIT",
                    "Parameter limit snapshot harus berupa angka bulat positif.",
                )
            }
            val rawWatermark = call.request.queryParameters["watermark"]
            val requestedWatermark = if (rawWatermark.isNullOrBlank()) {
                null
            } else {
                rawWatermark.trim().toLongOrNull() ?: return@get respondError(
                    call,
                    HttpStatusCode.BadRequest,
                    "INVALID_WATERMARK",
                    "Parameter watermark snapshot tidak valid.",
                )
            }
            val scopes = call.request.queryParameters["scope"]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?: emptySet()

            val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
            when (
                val outcome = service.fetchSnapshot(
                    authenticatedDeviceId = deviceAuth.clientId,
                    userSessionToken = userToken,
                    offset = offset,
                    limit = limit,
                    requestedScopes = scopes,
                    requestedWatermark = requestedWatermark,
                )
            ) {
                is InboundSnapshotHostOutcome.Success -> {
                    call.respondText(
                        text = InboundSyncProtocolCodec.encodeSnapshotResponse(outcome.response).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }

                is InboundSnapshotHostOutcome.AuthRejected -> {
                    respondError(
                        call,
                        HttpStatusCode.fromValue(outcome.httpStatusCode),
                        outcome.errorCode,
                        outcome.safeMessage,
                    )
                }

                is InboundSnapshotHostOutcome.BadRequest -> {
                    respondError(
                        call,
                        HttpStatusCode.BadRequest,
                        outcome.errorCode,
                        outcome.safeMessage,
                    )
                }
            }
        }

        route.post("/sync/mutations/batch") {
            val deviceAuth = authValidator.validate(
                call.request.headers["Authorization"],
                call.request.origin.remoteHost,
            ) as? HostAuthValidationResult.Allowed
                ?: return@post respondError(
                    call,
                    HttpStatusCode.Unauthorized,
                    "MISSING_DEVICE_AUTH",
                    "Perangkat Client belum terautentikasi.",
                )

            val rawBody = runCatching { call.receiveText() }.getOrDefault("")
            val rawBytes = rawBody.toByteArray(Charsets.UTF_8).size
            val bodyJson = runCatching { JSONObject(rawBody) }.getOrNull()
                ?: return@post respondError(
                    call,
                    HttpStatusCode.BadRequest,
                    "INVALID_JSON",
                    "Payload batch sinkronisasi bukan JSON yang valid.",
                )

            val batchRequest = runCatching { OutboundSyncProtocolCodec.decodeBatchRequest(bodyJson) }.getOrElse { ex ->
                return@post respondError(
                    call,
                    HttpStatusCode.BadRequest,
                    "INVALID_BATCH_SCHEMA",
                    ex.message ?: "Struktur batch mutasi tidak valid.",
                )
            }

            val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
            when (
                val outcome = outboundMutationService.processBatch(
                    authenticatedDeviceId = deviceAuth.clientId,
                    userSessionToken = userToken,
                    request = batchRequest,
                    rawRequestBytes = rawBytes,
                )
            ) {
                is BatchHostOutcome.Processed -> {
                    call.respondText(
                        text = OutboundSyncProtocolCodec.encodeBatchResponse(outcome.response).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }

                is BatchHostOutcome.AuthRejected -> {
                    respondError(
                        call,
                        HttpStatusCode.fromValue(outcome.httpStatusCode),
                        outcome.errorCode,
                        outcome.safeMessage,
                    )
                }

                is BatchHostOutcome.BadRequest -> {
                    respondError(
                        call,
                        HttpStatusCode.BadRequest,
                        outcome.errorCode,
                        outcome.safeMessage,
                    )
                }
            }
        }

        route.get("/sync/mutations/status/{mutationId}") {
            val deviceAuth = authValidator.validate(
                call.request.headers["Authorization"],
                call.request.origin.remoteHost,
            ) as? HostAuthValidationResult.Allowed
                ?: return@get respondError(
                    call,
                    HttpStatusCode.Unauthorized,
                    "MISSING_DEVICE_AUTH",
                    "Perangkat Client belum terautentikasi.",
                )

            val mutationId = call.parameters["mutationId"].orEmpty()
            val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
            when (
                val outcome = outboundMutationService.lookupMutationStatus(
                    authenticatedDeviceId = deviceAuth.clientId,
                    userSessionToken = userToken,
                    mutationId = mutationId,
                )
            ) {
                is MutationLookupOutcome.Found -> {
                    call.respondText(
                        text = OutboundSyncProtocolCodec.encodeLookupResponse(outcome.response).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }

                is MutationLookupOutcome.AuthRejected -> {
                    respondError(
                        call,
                        HttpStatusCode.fromValue(outcome.httpStatusCode),
                        outcome.errorCode,
                        outcome.safeMessage,
                    )
                }
            }
        }

        // --- Stage 8D: Conflict Detection, Detail & Resolution Endpoints ---

        route.get("/sync/conflicts") {
            val service = conflictResolutionService ?: return@get respondError(
                call,
                HttpStatusCode.ServiceUnavailable,
                "CONFLICT_SERVICE_UNAVAILABLE",
                "Layanan resolusi konflik belum aktif pada server Host.",
            )
            val deviceAuth = authValidator.validate(
                call.request.headers["Authorization"],
                call.request.origin.remoteHost,
            ) as? HostAuthValidationResult.Allowed
                ?: return@get respondError(
                    call,
                    HttpStatusCode.Unauthorized,
                    "MISSING_DEVICE_AUTH",
                    "Perangkat Client belum terautentikasi.",
                )
            val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
            val statusFilter = call.request.queryParameters["status"]
            val typeFilter = call.request.queryParameters["type"]
            when (
                val outcome = service.listConflicts(
                    userSessionToken = userToken,
                    authenticatedDeviceId = deviceAuth.clientId,
                    statusFilter = statusFilter,
                    conflictTypeFilter = typeFilter,
                )
            ) {
                is ConflictQueryOutcome.Success -> call.respondText(
                    text = ConflictProtocolCodec.encodeListResponse(outcome.data).toString(),
                    contentType = ContentType.Application.Json,
                    status = HttpStatusCode.OK,
                )
                is ConflictQueryOutcome.AuthRejected -> respondError(
                    call,
                    HttpStatusCode.fromValue(outcome.httpStatusCode),
                    outcome.errorCode,
                    outcome.safeMessage,
                )
                is ConflictQueryOutcome.NotFound -> respondError(
                    call,
                    HttpStatusCode.NotFound,
                    outcome.errorCode,
                    outcome.safeMessage,
                )
                is ConflictQueryOutcome.Failed -> respondError(
                    call,
                    HttpStatusCode.BadRequest,
                    outcome.errorCode,
                    outcome.safeMessage,
                )
            }
        }

        route.get("/sync/conflicts/{conflictId}") {
            val service = conflictResolutionService ?: return@get respondError(
                call,
                HttpStatusCode.ServiceUnavailable,
                "CONFLICT_SERVICE_UNAVAILABLE",
                "Layanan resolusi konflik belum aktif pada server Host.",
            )
            val deviceAuth = authValidator.validate(
                call.request.headers["Authorization"],
                call.request.origin.remoteHost,
            ) as? HostAuthValidationResult.Allowed
                ?: return@get respondError(
                    call,
                    HttpStatusCode.Unauthorized,
                    "MISSING_DEVICE_AUTH",
                    "Perangkat Client belum terautentikasi.",
                )
            val conflictId = call.parameters["conflictId"].orEmpty().trim()
            val markReview = call.request.queryParameters["review"].equals("true", ignoreCase = true)
            val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
            when (
                val outcome = service.getConflictDetail(
                    userSessionToken = userToken,
                    conflictId = conflictId,
                    authenticatedDeviceId = deviceAuth.clientId,
                    markUnderReview = markReview,
                )
            ) {
                is ConflictQueryOutcome.Success -> call.respondText(
                    text = ConflictProtocolCodec.encodeDetail(outcome.data).toString(),
                    contentType = ContentType.Application.Json,
                    status = HttpStatusCode.OK,
                )
                is ConflictQueryOutcome.AuthRejected -> respondError(
                    call,
                    HttpStatusCode.fromValue(outcome.httpStatusCode),
                    outcome.errorCode,
                    outcome.safeMessage,
                )
                is ConflictQueryOutcome.NotFound -> respondError(
                    call,
                    HttpStatusCode.NotFound,
                    outcome.errorCode,
                    outcome.safeMessage,
                )
                is ConflictQueryOutcome.Failed -> respondError(
                    call,
                    HttpStatusCode.BadRequest,
                    outcome.errorCode,
                    outcome.safeMessage,
                )
            }
        }

        route.post("/sync/conflicts/{conflictId}/resolve") {
            val service = conflictResolutionService ?: return@post respondError(
                call,
                HttpStatusCode.ServiceUnavailable,
                "CONFLICT_SERVICE_UNAVAILABLE",
                "Layanan resolusi konflik belum aktif pada server Host.",
            )
            val deviceAuth = authValidator.validate(
                call.request.headers["Authorization"],
                call.request.origin.remoteHost,
            ) as? HostAuthValidationResult.Allowed
                ?: return@post respondError(
                    call,
                    HttpStatusCode.Unauthorized,
                    "MISSING_DEVICE_AUTH",
                    "Perangkat Client belum terautentikasi.",
                )
            val conflictId = call.parameters["conflictId"].orEmpty().trim()
            val rawBody = runCatching { call.receiveText() }.getOrDefault("")
            val bodyJson = runCatching { JSONObject(rawBody) }.getOrNull()
                ?: return@post respondError(
                    call,
                    HttpStatusCode.BadRequest,
                    "INVALID_JSON",
                    "Payload penyelesaian konflik bukan JSON yang valid.",
                )
            val req = ConflictProtocolCodec.decodeResolveRequest(bodyJson)
            val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN]
            when (
                val outcome = service.resolveConflict(
                    userSessionToken = userToken,
                    conflictId = conflictId,
                    request = req,
                    authenticatedDeviceId = deviceAuth.clientId,
                )
            ) {
                is ConflictQueryOutcome.Success -> call.respondText(
                    text = ConflictProtocolCodec.encodeResolveResult(outcome.data).toString(),
                    contentType = ContentType.Application.Json,
                    status = HttpStatusCode.OK,
                )
                is ConflictQueryOutcome.AuthRejected -> respondError(
                    call,
                    HttpStatusCode.fromValue(outcome.httpStatusCode),
                    outcome.errorCode,
                    outcome.safeMessage,
                )
                is ConflictQueryOutcome.NotFound -> respondError(
                    call,
                    HttpStatusCode.NotFound,
                    outcome.errorCode,
                    outcome.safeMessage,
                )
                is ConflictQueryOutcome.Failed -> respondError(
                    call,
                    HttpStatusCode.Conflict,
                    outcome.errorCode,
                    outcome.safeMessage,
                )
            }
        }
    }
}
