package com.example.core.hostserver

import com.example.core.auth.PosMawarPermission
import com.example.core.auth.UserAuthAccountManager
import com.example.core.model.ParticipantCategory
import com.example.data.local.HostDatabaseController
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.repository.ParticipantRepository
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
 * Rute HTTPS ter-pinning untuk membaca dan mendaftarkan Keluarga/Peserta langsung di database Host.
 * Memastikan input dari perangkat Kader (Client) tersimpan otoritatif di Host dan langsung terlihat Ketua.
 */
internal object ParticipantHostRoutes {

    fun install(
        route: Route,
        authValidator: HostAuthValidator,
        databaseController: HostDatabaseController,
        userAuthManager: UserAuthAccountManager,
        runAuthorizedBlock: suspend (ApplicationCall, suspend () -> Unit) -> Unit,
        respondError: suspend (ApplicationCall, HttpStatusCode, String, String) -> Unit,
    ) {
        with(route) {
            get("/families") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                runAuthorizedBlock(call) {
                    userAuthManager.requireValidActorWithPermission(
                        userToken,
                        PosMawarPermission.FAMILIES_VIEW,
                        deviceAuth.clientId,
                    )
                    val families = databaseController.hostDatabase.identityDao().getAllActiveFamilies()
                    val arr = JSONArray().apply { families.forEach { put(familyToJson(it)) } }
                    call.respondText(
                        text = JSONObject().put("families", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/families") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val body = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload data keluarga tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                runAuthorizedBlock(call) {
                    val actor = userAuthManager.requireValidActorWithPermission(
                        userToken,
                        PosMawarPermission.FAMILIES_CREATE,
                        deviceAuth.clientId,
                    )
                    val repo = ParticipantRepository(databaseController.hostDatabase)
                    val head = body.optString("headOfFamilyName", "").trim()
                    val address = body.optString("address", "").trim()
                    if (head.isEmpty() || address.isEmpty()) {
                        respondError(call, HttpStatusCode.BadRequest, "VALIDATION_ERROR", "Nama kepala keluarga dan alamat wajib diisi.")
                        return@runAuthorizedBlock
                    }
                    val created = repo.createFamily(
                        headOfFamilyName = head,
                        address = address,
                        familyCardNumber = body.optString("familyCardNumber").takeIf { it.isNotBlank() && it != "null" },
                        rt = body.optString("rt").takeIf { it.isNotBlank() && it != "null" },
                        rw = body.optString("rw", "RW 04").ifBlank { "RW 04" },
                        village = body.optString("village", "Kelurahan Manyaran").ifBlank { "Kelurahan Manyaran" },
                        actorUserId = actor.user.userId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("family", familyToJson(created)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.Created,
                    )
                }
            }

            get("/participants") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@get
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                runAuthorizedBlock(call) {
                    userAuthManager.requireValidActorWithPermission(
                        userToken,
                        PosMawarPermission.PARTICIPANTS_VIEW,
                        deviceAuth.clientId,
                    )
                    val participants = databaseController.hostDatabase.identityDao()
                        .getAllParticipantsIncludingDeleted()
                        .filter { !it.isDeleted }
                    val arr = JSONArray().apply { participants.forEach { put(participantToJson(it)) } }
                    call.respondText(
                        text = JSONObject().put("participants", arr).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK,
                    )
                }
            }

            post("/participants") {
                val deviceAuth = validateDeviceAuth(call, authValidator, respondError) ?: return@post
                val body = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    ?: return@post respondError(call, HttpStatusCode.BadRequest, "INVALID_JSON", "Payload data peserta tidak valid.")
                val userToken = call.request.headers[UserAuthAccountManager.HEADER_USER_SESSION_TOKEN].orEmpty()
                runAuthorizedBlock(call) {
                    val actor = userAuthManager.requireValidActorWithPermission(
                        userToken,
                        PosMawarPermission.PARTICIPANTS_CREATE,
                        deviceAuth.clientId,
                    )
                    val fullName = body.optString("fullName", "").trim()
                    val address = body.optString("address", "").trim()
                    if (fullName.isEmpty() || address.isEmpty()) {
                        respondError(call, HttpStatusCode.BadRequest, "VALIDATION_ERROR", "Nama lengkap dan alamat wajib diisi.")
                        return@runAuthorizedBlock
                    }
                    val categoryName = body.optString("category", ParticipantCategory.BALITA.name)
                    val category = ParticipantCategory.entries.firstOrNull { it.name == categoryName }
                        ?: return@runAuthorizedBlock respondError(
                            call,
                            HttpStatusCode.BadRequest,
                            "VALIDATION_ERROR",
                            "Kategori peserta tidak valid.",
                        )
                    val repo = ParticipantRepository(databaseController.hostDatabase)
                    val created = repo.registerParticipant(
                        fullName = fullName,
                        gender = body.optString("gender", "L"),
                        birthDate = body.optString("birthDate", ""),
                        category = category,
                        address = address,
                        familyId = body.optString("familyId").takeIf { it.isNotBlank() && it != "null" },
                        nik = body.optString("nik").takeIf { it.isNotBlank() && it != "null" },
                        primaryPhone = body.optString("primaryPhone").takeIf { it.isNotBlank() && it != "null" },
                        guardianName = body.optString("guardianName").takeIf { it.isNotBlank() && it != "null" },
                        guardianRelationship = body.optString("guardianRelationship").takeIf { it.isNotBlank() && it != "null" },
                        registrationNote = body.optString("registrationNote").takeIf { it.isNotBlank() && it != "null" },
                        issueQrCode = true,
                        actorUserId = actor.user.userId,
                        actorDeviceId = deviceAuth.clientId,
                    )
                    call.respondText(
                        text = JSONObject().put("participant", participantToJson(created)).toString(),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.Created,
                    )
                }
            }
        }
    }

    internal fun familyToJson(family: FamilyEntity): JSONObject = JSONObject().apply {
        put("familyId", family.familyId)
        put("familyCardNumber", family.familyCardNumber ?: JSONObject.NULL)
        put("headOfFamilyName", family.headOfFamilyName)
        put("address", family.address)
        put("rt", family.rt ?: JSONObject.NULL)
        put("rw", family.rw)
        put("village", family.village)
        put("notes", family.notes ?: JSONObject.NULL)
        put("createdAt", family.createdAt)
        put("updatedAt", family.updatedAt)
        put("version", family.version)
    }

    internal fun participantToJson(p: ParticipantEntity): JSONObject = JSONObject().apply {
        put("participantId", p.participantId)
        put("participantCode", p.participantCode)
        put("familyId", p.familyId ?: JSONObject.NULL)
        put("fullName", p.fullName)
        put("normalizedName", p.normalizedName)
        put("gender", p.gender)
        put("birthDate", p.birthDate)
        put("primaryCategory", p.primaryCategory)
        put("address", p.address)
        put("guardianName", p.guardianName ?: JSONObject.NULL)
        put("guardianRelationship", p.guardianRelationship ?: JSONObject.NULL)
        put("status", p.status)
        put("registrationNote", p.registrationNote ?: JSONObject.NULL)
        put("createdAt", p.createdAt)
        put("updatedAt", p.updatedAt)
        put("version", p.version)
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
