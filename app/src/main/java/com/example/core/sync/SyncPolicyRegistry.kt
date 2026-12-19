package com.example.core.sync

import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.PosMawarPermission
import org.json.JSONObject

/**
 * Kontrak klasifikasi operasi offline PosMawar.
 * Memisahkan secara tegas operasi yang hanya boleh membaca cache, boleh masuk antrean & dikirim
 * melalui sinkronisasi outbound allowlist (Tahap 8B), wajib online langsung ke Host,
 * atau membutuhkan otorisasi khusus Host.
 */
interface SyncPolicyRegistry {
    fun getAllPolicies(): List<OfflineOperationPolicyEntry>
    fun getOutboundAllowlistPolicies(): List<OfflineOperationPolicyEntry>
    fun classifyOperation(operationType: String): OfflineOperationPolicyEntry
    fun evaluateQueueEligibility(
        operationType: String,
        activeSession: ActiveUserSessionSnapshot?,
    ): PolicyEvaluationResult

    fun evaluateOutboundUploadEligibility(
        operationType: String,
        entityType: String,
        payloadVersion: Int,
    ): PolicyEvaluationResult
}

sealed class PolicyEvaluationResult {
    data class Allowed(val entry: OfflineOperationPolicyEntry) : PolicyEvaluationResult()
    data class Denied(
        val entry: OfflineOperationPolicyEntry,
        val errorCode: String,
        val reason: String,
    ) : PolicyEvaluationResult()
}

class DefaultSyncPolicyRegistry : SyncPolicyRegistry {

    private val registryMap: LinkedHashMap<String, OfflineOperationPolicyEntry> = linkedMapOf<String, OfflineOperationPolicyEntry>().apply {
        val entries = listOf(
            // A. Read-only cache
            OfflineOperationPolicyEntry(
                operationType = OP_CACHE_PARTICIPANTS_READ,
                displayTitle = "Lihat Daftar & Detail Peserta (Cache)",
                category = OfflineOperationCategory.READ_ONLY_CACHE,
                stage8aQueueEnabled = false,
                requiredPermissionCode = PosMawarPermission.PARTICIPANTS_VIEW.code,
                policyReason = "Data cache peserta bersifat baca-saja saat Client offline.",
                outboundSyncAllowed = false,
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_CACHE_SESSIONS_READ,
                displayTitle = "Lihat Daftar Sesi Posyandu (Cache)",
                category = OfflineOperationCategory.READ_ONLY_CACHE,
                stage8aQueueEnabled = false,
                requiredPermissionCode = PosMawarPermission.SESSIONS_VIEW.code,
                policyReason = "Informasi sesi Posyandu di Client bersumber dari cache Host.",
                outboundSyncAllowed = false,
            ),

            // B. Operasi allowlist resmi Tahap 8B yang boleh antre lokal & dikirim ke Host secara terkontrol
            OfflineOperationPolicyEntry(
                operationType = OP_OFFLINE_DRAFT_NOTE,
                displayTitle = "Draf Catatan Operasional Lokal",
                category = OfflineOperationCategory.OFFLINE_QUEUE_ALLOWED,
                stage8aQueueEnabled = true,
                requiredPermissionCode = null,
                policyReason = "Allowlist 8B: draf operasional non-klinis diantrekan terenkripsi dan diaudit di Host.",
                outboundSyncAllowed = true,
                supportedEntityTypes = setOf(ENTITY_OPERATIONAL_NOTE, ENTITY_SESSION_NOTE),
                supportedPayloadVersions = setOf(1),
                validationRulesSummary = "Field 'note' wajib terisi (maks 1000 karakter); 'sessionId' jika ada harus merujuk sesi aktif/ada; dilarang token/PIN.",
                idempotencyStrategy = "Unik per idempotency_key + SHA-256 payload kanonis (replay -> ALREADY_APPLIED; payload berbeda -> REJECTED).",
                conflictStrategy = "Append-only audit operasional; tidak menimpa data historis atau sesi tertutup.",
                dataLimitsSummary = "Maks payload 16 KB, 'title' <= 120 karakter, 'note' <= 1000 karakter.",
                expiredSessionPolicy = "Tahan pengiriman (AUTH_REQUIRED), pertahankan antrean lokal terenkripsi hingga login ulang.",
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_OFFLINE_PARTICIPANT_DRAFT,
                displayTitle = "Draf Pembaruan Alamat/Wali Peserta",
                category = OfflineOperationCategory.OFFLINE_QUEUE_ALLOWED,
                stage8aQueueEnabled = true,
                requiredPermissionCode = PosMawarPermission.PARTICIPANTS_EDIT.code,
                policyReason = "Allowlist 8B: hanya pembaruan non-klinis peserta aktif dengan optimistic locking (base_version) & izin participants.edit.",
                outboundSyncAllowed = true,
                supportedEntityTypes = setOf(ENTITY_PARTICIPANT),
                supportedPayloadVersions = setOf(1),
                validationRulesSummary = "Peserta aktif wajib ada di Host; minimal 1 field non-klinis (address, guardianName, guardianRelationship, registrationNote); dilarang ubah NIK/kategori klinis/token.",
                idempotencyStrategy = "Unik per idempotency_key + SHA-256 payload kanonis + optimistic version lock.",
                conflictStrategy = "Optimistic concurrency: base_version harus cocok dengan version peserta di Host (jika tidak -> CONFLICT).",
                dataLimitsSummary = "Maks payload 16 KB; address <= 250, guardianName <= 120, registrationNote <= 500 karakter.",
                expiredSessionPolicy = "Hentikan upload & minta login ulang; hak akses tetap dievaluasi live di Host saat sinkronisasi.",
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_OFFLINE_FAMILY_CONTACT_DRAFT,
                displayTitle = "Draf Pembaruan Alamat/Catatan Keluarga",
                category = OfflineOperationCategory.OFFLINE_QUEUE_ALLOWED,
                stage8aQueueEnabled = true,
                requiredPermissionCode = PosMawarPermission.FAMILIES_EDIT.code,
                policyReason = "Allowlist 8B: pembaruan non-klinis alamat/catatan keluarga aktif dengan optimistic locking (base_version) & izin families.edit.",
                outboundSyncAllowed = true,
                supportedEntityTypes = setOf(ENTITY_FAMILY),
                supportedPayloadVersions = setOf(1),
                validationRulesSummary = "Keluarga aktif wajib ada di Host; minimal 1 field (address, rt, rw, village, notes); dilarang ubah nomor KK atau token.",
                idempotencyStrategy = "Unik per idempotency_key + SHA-256 payload kanonis + optimistic version lock.",
                conflictStrategy = "Optimistic concurrency: base_version harus cocok dengan version keluarga di Host (jika tidak -> CONFLICT).",
                dataLimitsSummary = "Maks payload 16 KB; address <= 250, notes <= 500 karakter.",
                expiredSessionPolicy = "Hentikan upload & minta login ulang; permission dievaluasi live oleh Host.",
            ),

            // C. Operasi bisnis sensitif/klinis yang tetap diblokir pada sinkronisasi offline (Tahap 8B tetap default-deny)
            OfflineOperationPolicyEntry(
                operationType = OP_CLINICAL_MEASUREMENT_SUBMIT,
                displayTitle = "Sinkronisasi Pengukuran Klinis Offline",
                category = OfflineOperationCategory.REQUIRES_AUTHORIZATION,
                stage8aQueueEnabled = false,
                requiredPermissionCode = PosMawarPermission.MEASUREMENTS_CREATE.code,
                policyReason = "Tahap 8B tetap menahan pengiriman pengukuran klinis offline sebelum validasi klinis & rekonsiliasi kunjungan penuh.",
                outboundSyncAllowed = false,
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_CLINICAL_EXAMINATION_SUBMIT,
                displayTitle = "Sinkronisasi Pemeriksaan Kesehatan Offline",
                category = OfflineOperationCategory.REQUIRES_AUTHORIZATION,
                stage8aQueueEnabled = false,
                requiredPermissionCode = PosMawarPermission.EXAMINATIONS_CREATE.code,
                policyReason = "Pemeriksaan kesehatan membutuhkan otorisasi & verifikasi tanda bahaya langsung pada Host.",
                outboundSyncAllowed = false,
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_CLINICAL_SERVICE_SUBMIT,
                displayTitle = "Sinkronisasi Meja Layanan Offline",
                category = OfflineOperationCategory.REQUIRES_AUTHORIZATION,
                stage8aQueueEnabled = false,
                requiredPermissionCode = PosMawarPermission.SERVICES_CREATE.code,
                policyReason = "Meja Layanan membutuhkan sinkronisasi stok/kewenangan petugas langsung pada Host.",
                outboundSyncAllowed = false,
            ),

            // D. Operasi wajib ONLINE_ONLY (tidak pernah diizinkan offline!)
            OfflineOperationPolicyEntry(
                operationType = OP_USER_ACCOUNT_MANAGE,
                displayTitle = "Manajemen Akun, Peran & Permission",
                category = OfflineOperationCategory.ONLINE_ONLY,
                stage8aQueueEnabled = false,
                requiredPermissionCode = PosMawarPermission.USERS_VIEW.code,
                policyReason = "Kebijakan keamanan RBAC mewajibkan koneksi langsung & terverifikasi ke Host.",
                outboundSyncAllowed = false,
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_DEVICE_PAIRING_OR_REVOKE,
                displayTitle = "Pairing Perangkat & Pencabutan Akses",
                category = OfflineOperationCategory.ONLINE_ONLY,
                stage8aQueueEnabled = false,
                requiredPermissionCode = PosMawarPermission.DEVICES_MANAGE.code,
                policyReason = "Kepercayaan perangkat dan token hanya dapat ditetapkan secara online oleh Host.",
                outboundSyncAllowed = false,
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_USER_PIN_CHANGE_OR_RESET,
                displayTitle = "Perubahan PIN & Reset Autentikasi",
                category = OfflineOperationCategory.ONLINE_ONLY,
                stage8aQueueEnabled = false,
                requiredPermissionCode = null,
                policyReason = "Perubahan kredensial autentikasi wajib langsung diverifikasi Host melalui HTTPS ter-pinning.",
                outboundSyncAllowed = false,
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_SESSION_CLOSE,
                displayTitle = "Penutupan Sesi Posyandu",
                category = OfflineOperationCategory.ONLINE_ONLY,
                stage8aQueueEnabled = false,
                requiredPermissionCode = PosMawarPermission.SESSIONS_CLOSE.code,
                policyReason = "Penutupan sesi berdampak global pada seluruh antrean dan wajib online di Host.",
                outboundSyncAllowed = false,
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_VISIT_COMPLETE,
                displayTitle = "Penyelesaian Kunjungan Resmi",
                category = OfflineOperationCategory.ONLINE_ONLY,
                stage8aQueueEnabled = false,
                requiredPermissionCode = PosMawarPermission.VISITS_COMPLETE.code,
                policyReason = "Validasi kelengkapan final kunjungan harus diverifikasi langsung oleh Host.",
                outboundSyncAllowed = false,
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_REFERRAL_APPROVE,
                displayTitle = "Pengesahan Rujukan Fasilitas Kesehatan",
                category = OfflineOperationCategory.ONLINE_ONLY,
                stage8aQueueEnabled = false,
                requiredPermissionCode = PosMawarPermission.REFERRALS_APPROVE.code,
                policyReason = "Pengesahan rujukan merupakan tindakan kritis yang wajib online & terotorisasi.",
                outboundSyncAllowed = false,
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_OFFICIAL_HISTORICAL_CORRECTION,
                displayTitle = "Koreksi Data Historis Resmi",
                category = OfflineOperationCategory.ONLINE_ONLY,
                stage8aQueueEnabled = false,
                requiredPermissionCode = PosMawarPermission.VISITS_CORRECT_COMPLETED.code,
                policyReason = "Koreksi riwayat resmi membutuhkan jejak audit Host secara real-time.",
                outboundSyncAllowed = false,
            ),
            OfflineOperationPolicyEntry(
                operationType = OP_HOST_DIRECT_AUTHORIZATION,
                displayTitle = "Tindakan Otorisasi Langsung Host",
                category = OfflineOperationCategory.ONLINE_ONLY,
                stage8aQueueEnabled = false,
                requiredPermissionCode = null,
                policyReason = "Otorisasi langsung ke Host tidak boleh diantrekan secara offline.",
                outboundSyncAllowed = false,
            ),
        )
        entries.forEach { put(it.operationType, it) }
    }

    override fun getAllPolicies(): List<OfflineOperationPolicyEntry> = registryMap.values.toList()

    override fun getOutboundAllowlistPolicies(): List<OfflineOperationPolicyEntry> =
        registryMap.values.filter { it.outboundSyncAllowed }

    override fun classifyOperation(operationType: String): OfflineOperationPolicyEntry {
        val normalized = operationType.trim().uppercase()
        registryMap[normalized]?.let { return it }

        // Default-deny: operasi tidak dikenal ditolak dari outbound sync; hanya FOUNDATION_TEST_MUTATION diizinkan lokal tanpa outbound
        return when (normalized) {
            "FOUNDATION_TEST_MUTATION" -> {
                OfflineOperationPolicyEntry(
                    operationType = normalized,
                    displayTitle = "Antrean Uji Fondasi Lokal ($normalized)",
                    category = OfflineOperationCategory.OFFLINE_QUEUE_ALLOWED,
                    stage8aQueueEnabled = true,
                    requiredPermissionCode = null,
                    policyReason = "Operasi uji fondasi antrean lokal Tahap 8A (tidak masuk allowlist upload Host).",
                    outboundSyncAllowed = false,
                )
            }
            else -> {
                OfflineOperationPolicyEntry(
                    operationType = normalized,
                    displayTitle = normalized,
                    category = OfflineOperationCategory.ONLINE_ONLY,
                    stage8aQueueEnabled = false,
                    requiredPermissionCode = null,
                    policyReason = "Operasi '$normalized' tidak terdaftar dalam allowlist offline (default-deny).",
                    outboundSyncAllowed = false,
                )
            }
        }
    }

    override fun evaluateQueueEligibility(
        operationType: String,
        activeSession: ActiveUserSessionSnapshot?,
    ): PolicyEvaluationResult {
        val entry = classifyOperation(operationType)
        if (entry.category == OfflineOperationCategory.ONLINE_ONLY) {
            return PolicyEvaluationResult.Denied(
                entry = entry,
                errorCode = "ONLINE_ONLY_OPERATION_BLOCKED",
                reason = "Operasi '${entry.displayTitle}' wajib dilakukan saat terhubung online ke Host (${entry.policyReason})",
            )
        }
        if (entry.category == OfflineOperationCategory.READ_ONLY_CACHE) {
            return PolicyEvaluationResult.Denied(
                entry = entry,
                errorCode = "READ_ONLY_OPERATION_BLOCKED",
                reason = "Operasi '${entry.displayTitle}' bersifat baca-saja dan tidak dapat masuk antrean mutasi.",
            )
        }
        if (!entry.stage8aQueueEnabled) {
            return PolicyEvaluationResult.Denied(
                entry = entry,
                errorCode = "STAGE_8A_QUEUE_DISABLED",
                reason = entry.policyReason,
            )
        }
        val perm = entry.requiredPermissionCode
        if (perm != null && activeSession?.hasPermission(perm) != true) {
            return PolicyEvaluationResult.Denied(
                entry = entry,
                errorCode = "OFFLINE_AUTH_PERMISSION_REQUIRED",
                reason = "Izin '$perm' diperlukan dari sesi kader terautentikasi; mode offline tidak melewati kontrol hak akses.",
            )
        }
        if (activeSession == null) {
            return PolicyEvaluationResult.Denied(
                entry = entry,
                errorCode = "USER_SESSION_REQUIRED",
                reason = "Login kader terautentikasi diperlukan sebelum mencatat perubahan lokal.",
            )
        }
        return PolicyEvaluationResult.Allowed(entry)
    }

    override fun evaluateOutboundUploadEligibility(
        operationType: String,
        entityType: String,
        payloadVersion: Int,
    ): PolicyEvaluationResult {
        val entry = classifyOperation(operationType)
        if (entry.category == OfflineOperationCategory.ONLINE_ONLY) {
            return PolicyEvaluationResult.Denied(
                entry = entry,
                errorCode = "ONLINE_ONLY_OPERATION_BLOCKED",
                reason = "Operasi '${entry.displayTitle}' hanya boleh dilakukan online langsung ke Host.",
            )
        }
        if (entry.category == OfflineOperationCategory.READ_ONLY_CACHE || !entry.outboundSyncAllowed) {
            return PolicyEvaluationResult.Denied(
                entry = entry,
                errorCode = "OPERATION_NOT_ALLOWLISTED",
                reason = "Operasi '${entry.operationType}' tidak termasuk allowlist sinkronisasi outbound.",
            )
        }
        val normalizedEntity = entityType.trim().uppercase()
        if (entry.supportedEntityTypes.isNotEmpty() && normalizedEntity !in entry.supportedEntityTypes) {
            return PolicyEvaluationResult.Denied(
                entry = entry,
                errorCode = "UNSUPPORTED_ENTITY_TYPE",
                reason = "Jenis entitas '$normalizedEntity' tidak sesuai kebijakan operasi '${entry.operationType}'.",
            )
        }
        if (payloadVersion !in entry.supportedPayloadVersions) {
            return PolicyEvaluationResult.Denied(
                entry = entry,
                errorCode = "UNSUPPORTED_PAYLOAD_VERSION",
                reason = "Versi payload v$payloadVersion tidak didukung oleh operasi '${entry.operationType}'.",
            )
        }
        return PolicyEvaluationResult.Allowed(entry)
    }

    companion object {
        const val ENTITY_OPERATIONAL_NOTE = "OPERATIONAL_NOTE"
        const val ENTITY_SESSION_NOTE = "SESSION_NOTE"
        const val ENTITY_PARTICIPANT = "PARTICIPANT"
        const val ENTITY_FAMILY = "FAMILY"

        const val OP_CACHE_PARTICIPANTS_READ = "CACHE_PARTICIPANTS_READ"
        const val OP_CACHE_SESSIONS_READ = "CACHE_SESSIONS_READ"
        const val OP_OFFLINE_DRAFT_NOTE = "OFFLINE_DRAFT_NOTE"
        const val OP_OFFLINE_PARTICIPANT_DRAFT = "OFFLINE_PARTICIPANT_DRAFT"
        const val OP_OFFLINE_FAMILY_CONTACT_DRAFT = "OFFLINE_FAMILY_CONTACT_DRAFT"
        const val OP_CLINICAL_MEASUREMENT_SUBMIT = "CLINICAL_MEASUREMENT_SUBMIT"
        const val OP_CLINICAL_EXAMINATION_SUBMIT = "CLINICAL_EXAMINATION_SUBMIT"
        const val OP_CLINICAL_SERVICE_SUBMIT = "CLINICAL_SERVICE_SUBMIT"
        const val OP_USER_ACCOUNT_MANAGE = "USER_ACCOUNT_MANAGE"
        const val OP_DEVICE_PAIRING_OR_REVOKE = "DEVICE_PAIRING_OR_REVOKE"
        const val OP_USER_PIN_CHANGE_OR_RESET = "USER_PIN_CHANGE_OR_RESET"
        const val OP_SESSION_CLOSE = "SESSION_CLOSE"
        const val OP_VISIT_COMPLETE = "VISIT_COMPLETE"
        const val OP_REFERRAL_APPROVE = "REFERRAL_APPROVE"
        const val OP_OFFICIAL_HISTORICAL_CORRECTION = "OFFICIAL_HISTORICAL_CORRECTION"
        const val OP_HOST_DIRECT_AUTHORIZATION = "HOST_DIRECT_AUTHORIZATION"

        fun validatePayloadSchema(
            operationType: String,
            payload: JSONObject,
            requireRequiredFields: Boolean = true,
        ): String? {
            if (SafeSyncLogSanitizer.containsForbiddenAuthToken(payload.toString())) {
                return "Payload mutasi dilarang mengandung token autentikasi, PIN, atau kredensial."
            }
            val payloadBytes = payload.toString().toByteArray(Charsets.UTF_8).size
            if (payloadBytes > OutboundSyncBatchConstants.MAX_SINGLE_PAYLOAD_BYTES) {
                return "Ukuran payload ($payloadBytes byte) melebihi batas maksimum per mutasi."
            }
            return when (operationType.trim().uppercase()) {
                OP_OFFLINE_DRAFT_NOTE -> {
                    val note = payload.optString("note", "").trim()
                    val title = payload.optString("title", "").trim()
                    val sessionId = payload.optString("sessionId", "").trim()
                    val missingRequiredNote = if (requireRequiredFields) {
                        note.isBlank()
                    } else {
                        payload.has("note") && note.isBlank()
                    }
                    when {
                        missingRequiredNote -> "Catatan operasional ('note') wajib diisi."
                        note.length > 1000 -> "Catatan operasional maksimal 1000 karakter."
                        title.length > 120 -> "Judul catatan maksimal 120 karakter."
                        sessionId.length > 80 -> "Referensi ID sesi tidak valid."
                        else -> null
                    }
                }
                OP_OFFLINE_PARTICIPANT_DRAFT -> {
                    if (payload.has("nik") || payload.has("nikNormalized") || payload.has("primaryCategory")) {
                        return "Perubahan offline tidak boleh mengubah NIK atau kategori klinis peserta."
                    }
                    val address = payload.optString("address", "").trim()
                    val guardianName = payload.optString("guardianName", "").trim()
                    val guardianRel = payload.optString("guardianRelationship", "").trim()
                    val regNote = payload.optString("registrationNote", "").trim()
                    val hasAnyUpdate = listOf("address", "guardianName", "guardianRelationship", "registrationNote")
                        .any { payload.has(it) && !payload.isNull(it) && payload.optString(it, "").isNotBlank() }
                    when {
                        requireRequiredFields && !hasAnyUpdate -> "Minimal satu field pembaruan non-klinis peserta wajib diisi."
                        address.length > 250 -> "Alamat peserta maksimal 250 karakter."
                        guardianName.length > 120 -> "Nama wali/pendamping maksimal 120 karakter."
                        guardianRel.length > 60 -> "Hubungan wali maksimal 60 karakter."
                        regNote.length > 500 -> "Catatan pendaftaran maksimal 500 karakter."
                        else -> null
                    }
                }
                OP_OFFLINE_FAMILY_CONTACT_DRAFT -> {
                    if (payload.has("familyCardNumber") || payload.has("headOfFamilyName")) {
                        return "Perubahan offline tidak boleh mengubah nomor KK atau kepala keluarga."
                    }
                    val address = payload.optString("address", "").trim()
                    val rt = payload.optString("rt", "").trim()
                    val rw = payload.optString("rw", "").trim()
                    val village = payload.optString("village", "").trim()
                    val notes = payload.optString("notes", "").trim()
                    val hasAnyUpdate = listOf("address", "rt", "rw", "village", "notes")
                        .any { payload.has(it) && !payload.isNull(it) && payload.optString(it, "").isNotBlank() }
                    when {
                        requireRequiredFields && !hasAnyUpdate -> "Minimal satu field alamat/catatan keluarga wajib diisi."
                        address.length > 250 -> "Alamat keluarga maksimal 250 karakter."
                        rt.length > 16 || rw.length > 16 || village.length > 120 -> "Batas panjang wilayah keluarga terlampaui."
                        notes.length > 500 -> "Catatan keluarga maksimal 500 karakter."
                        else -> null
                    }
                }
                else -> "Operasi '$operationType' tidak terdaftar dalam allowlist offline."
            }
        }
    }
}
