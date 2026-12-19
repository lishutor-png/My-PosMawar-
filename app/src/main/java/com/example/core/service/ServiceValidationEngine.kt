package com.example.core.service

import com.example.core.auth.AuthorizationException
import com.example.core.auth.EffectivePermissionSnapshot
import com.example.core.auth.PosMawarPermission
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.ServiceCatalogEntity
import java.util.Locale

data class ValidatedServiceInput(
    val catalogItemId: String?,
    val serviceCode: String,
    val serviceType: String,
    val serviceName: String,
    val serviceDescription: String?,
    val recordingKind: String,
    val serviceStatus: String,
    val providedAt: Long,
    val notes: String?,
    val notProvidedReason: String?,
    val deferralReason: String?,
    val educationTopic: String?,
    val productName: String?,
    val productQuantity: Double?,
    val productUnit: String?,
    val productGivenAt: Long?,
    val followUpReason: String?,
    val followUpType: String?,
    val followUpPlannedDate: String?,
    val followUpStatus: String?,
    val followUpNotes: String?,
    val extraDetails: List<ServiceDetailAttribute>,
    val hasProductAidData: Boolean,
    val hasFollowUpData: Boolean,
    val requiresClinicalProductAuthority: Boolean,
)

data class ValidatedCatalogPayload(
    val serviceCode: String,
    val serviceName: String,
    val categoryGroup: String,
    val serviceKind: String,
    val description: String,
    val defaultUnit: String?,
    val requiresAuthorizedClinicalRole: Boolean,
    val sortOrder: Int,
    val isActive: Boolean,
)

object ServiceValidationEngine {

    private val PLANNED_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun hasClinicalProductAuthority(permissions: EffectivePermissionSnapshot): Boolean {
        return permissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_CLINICAL_FINDING) ||
            permissions.hasPermission(PosMawarPermission.EXAMINATIONS_RECORD_FOLLOW_UP) ||
            permissions.hasPermission(PosMawarPermission.ROLES_MANAGE)
    }

    fun validateCatalogPayload(payload: CatalogUpsertPayload): ValidatedCatalogPayload {
        val errors = linkedMapOf<String, String>()
        val cleanCode = payload.serviceCode.trim()
            .uppercase(Locale.ROOT)
            .replace(Regex("[^A-Z0-9_]+"), "_")
            .trim('_')
        if (cleanCode.length < 3) {
            errors["serviceCode"] = "Kode layanan minimal 3 karakter alfanumerik."
        }
        val cleanName = payload.serviceName.trim()
        if (cleanName.length < 3) {
            errors["serviceName"] = "Nama layanan minimal 3 karakter."
        }
        val cleanGroup = payload.categoryGroup.trim().uppercase(Locale.ROOT)
        if (!DatabaseConstants.SessionCategoryScope.isValid(cleanGroup)) {
            errors["categoryGroup"] = "Kelompok kategori layanan tidak valid."
        }
        val cleanKind = payload.serviceKind.trim().uppercase(Locale.ROOT)
        if (!DatabaseConstants.ServiceCatalogKind.isValid(cleanKind)) {
            errors["serviceKind"] = "Jenis layanan katalog tidak valid."
        }
        val cleanDesc = payload.description.trim()
        if (cleanDesc.length < 3) {
            errors["description"] = "Deskripsi singkat layanan minimal 3 karakter."
        }
        if (errors.isNotEmpty()) {
            throw ServiceValidationException(
                code = "INVALID_CATALOG_INPUT",
                message = errors.values.first(),
                fieldErrors = errors,
            )
        }
        return ValidatedCatalogPayload(
            serviceCode = cleanCode,
            serviceName = cleanName,
            categoryGroup = cleanGroup,
            serviceKind = cleanKind,
            description = cleanDesc,
            defaultUnit = payload.defaultUnit?.trim()?.takeIf { it.isNotEmpty() },
            requiresAuthorizedClinicalRole = payload.requiresAuthorizedClinicalRole,
            sortOrder = payload.sortOrder.coerceIn(1, 9999),
            isActive = payload.isActive,
        )
    }

    fun checkAndValidateService(
        categoryCode: String,
        payload: ServiceInputPayload,
        catalogItem: ServiceCatalogEntity?,
        actorPermissions: EffectivePermissionSnapshot,
        nowMs: Long,
    ): ValidatedServiceInput {
        val errors = linkedMapOf<String, String>()
        val participantGroup = ServiceCategoryGroup.fromParticipantCategory(categoryCode)

        if (catalogItem != null) {
            if (!catalogItem.isActive) {
                errors["catalogItemId"] = "Layanan '${catalogItem.serviceName}' sedang nonaktif dan tidak dapat dipilih."
            }
            val itemGroup = catalogItem.categoryGroup.trim().uppercase(Locale.ROOT)
            if (itemGroup != DatabaseConstants.SessionCategoryScope.SEMUA && itemGroup != participantGroup.name) {
                errors["catalogItemId"] = "Layanan '${catalogItem.serviceName}' khusus untuk kategori ${DatabaseConstants.SessionCategoryScope.displayLabel(itemGroup)}."
            }
        }

        val cleanKind = payload.recordingKind.trim().uppercase(Locale.ROOT)
        if (!DatabaseConstants.ServiceRecordingKind.isValid(cleanKind)) {
            errors["recordingKind"] = "Jenis pencatatan layanan tidak valid: '${payload.recordingKind}'."
        }

        val resolvedName = (payload.serviceName.trim().takeIf { it.isNotEmpty() }
            ?: catalogItem?.serviceName.orEmpty()).trim()
        if (resolvedName.length < 3) {
            errors["serviceName"] = "Nama layanan minimal 3 karakter."
        }

        val resolvedCode = (payload.serviceCode?.trim()?.takeIf { it.isNotEmpty() }
            ?: catalogItem?.serviceCode
            ?: resolvedName.uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9_]+"), "_").trim('_'))
            .uppercase(Locale.ROOT)

        val resolvedType = (payload.serviceType?.trim()?.takeIf { it.isNotEmpty() }
            ?: catalogItem?.serviceKind
            ?: when (cleanKind) {
                DatabaseConstants.ServiceRecordingKind.EDUCATION_COUNSELING -> DatabaseConstants.ServiceCatalogKind.EDUKASI_KONSELING
                DatabaseConstants.ServiceRecordingKind.PRODUCT_AID -> DatabaseConstants.ServiceCatalogKind.BANTUAN_PRODUK
                DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED -> DatabaseConstants.ServiceCatalogKind.TINDAK_LANJUT
                else -> DatabaseConstants.ServiceCatalogKind.LAYANAN
            })

        val cleanNotes = payload.notes?.trim()?.takeIf { it.isNotEmpty() }
        val cleanNotProvidedReason = payload.notProvidedReason?.trim()?.takeIf { it.isNotEmpty() }
        val cleanDeferralReason = payload.deferralReason?.trim()?.takeIf { it.isNotEmpty() }
        val cleanEduTopic = payload.educationTopic?.trim()?.takeIf { it.isNotEmpty() }

        val cleanProductName = payload.productName?.trim()?.takeIf { it.isNotEmpty() }
        val cleanProductUnit = (payload.productUnit?.trim()?.takeIf { it.isNotEmpty() }
            ?: catalogItem?.defaultUnit?.takeIf { cleanProductName != null })
        val qty = payload.productQuantity
        val hasProductData = cleanKind == DatabaseConstants.ServiceRecordingKind.PRODUCT_AID ||
            cleanProductName != null ||
            qty != null ||
            payload.productUnit?.trim()?.isNotEmpty() == true

        val cleanFollowUpReason = payload.followUpReason?.trim()?.takeIf { it.isNotEmpty() }
        val cleanFollowUpType = payload.followUpType?.trim()?.takeIf { it.isNotEmpty() }
        val cleanFollowUpPlannedDate = payload.followUpPlannedDate?.trim()?.takeIf { it.isNotEmpty() }
        val cleanFollowUpNotes = payload.followUpNotes?.trim()?.takeIf { it.isNotEmpty() }
        val rawFollowUpStatus = payload.followUpStatus?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val hasFollowUpData = cleanKind == DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED ||
            cleanFollowUpReason != null ||
            cleanFollowUpType != null ||
            cleanFollowUpPlannedDate != null ||
            cleanFollowUpNotes != null ||
            (rawFollowUpStatus != null && rawFollowUpStatus != DatabaseConstants.ServiceFollowUpStatus.NONE)

        // RBAC checks before field validation for security clarity
        val requiresClinicalRole = catalogItem?.requiresAuthorizedClinicalRole == true ||
            (hasProductData && looksLikeSupplementOrVitamin(resolvedCode, resolvedName, cleanProductName))
        if (hasProductData) {
            if (!actorPermissions.hasPermission(PosMawarPermission.SERVICES_RECORD_PRODUCT)) {
                throw AuthorizationException(
                    code = "PERMISSION_DENIED",
                    message = "Pengguna tidak memiliki izin 'services.record_product' untuk mencatat bantuan/produk.",
                )
            }
            if (requiresClinicalRole && !hasClinicalProductAuthority(actorPermissions)) {
                throw AuthorizationException(
                    code = "PERMISSION_DENIED",
                    message = "Pemberian vitamin atau suplemen program hanya boleh dicatat oleh petugas/nakes berwenang.",
                )
            }
        }
        if (hasFollowUpData && !actorPermissions.hasPermission(PosMawarPermission.SERVICES_RECORD_FOLLOW_UP)) {
            throw AuthorizationException(
                code = "PERMISSION_DENIED",
                message = "Pengguna tidak memiliki izin 'services.record_follow_up' untuk mencatat tindak lanjut layanan.",
            )
        }

        // Recording-kind specific validation
        if (cleanKind == DatabaseConstants.ServiceRecordingKind.NOT_PROVIDED) {
            if (cleanNotProvidedReason == null || cleanNotProvidedReason.length < 3) {
                errors["notProvidedReason"] = "Alasan wajib diisi minimal 3 karakter bila layanan tidak diberikan."
            }
        }

        if (cleanKind == DatabaseConstants.ServiceRecordingKind.PRODUCT_AID || hasProductData) {
            if (cleanProductName == null || cleanProductName.length < 2) {
                errors["productName"] = "Nama produk atau bantuan wajib diisi."
            }
            if (qty == null || qty <= 0.0 || qty > 10000.0) {
                errors["productQuantity"] = "Jumlah produk harus lebih besar dari 0."
            }
            if (cleanProductUnit == null) {
                errors["productUnit"] = "Satuan produk wajib diisi (misal: porsi, kapsul, paket)."
            }
        }

        if (cleanKind == DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED) {
            if (cleanFollowUpReason == null || cleanFollowUpReason.length < 3) {
                errors["followUpReason"] = "Alasan tindak lanjut wajib diisi minimal 3 karakter."
            }
            if (cleanFollowUpType == null || cleanFollowUpType.length < 2) {
                errors["followUpType"] = "Jenis atau bentuk tindak lanjut wajib diisi."
            }
        } else if (hasFollowUpData && rawFollowUpStatus != null && rawFollowUpStatus != DatabaseConstants.ServiceFollowUpStatus.NONE) {
            if (cleanFollowUpReason == null && cleanFollowUpNotes == null) {
                errors["followUpReason"] = "Isi alasan atau catatan tindak lanjut."
            }
        }

        if (cleanFollowUpPlannedDate != null && !PLANNED_DATE_REGEX.matches(cleanFollowUpPlannedDate)) {
            errors["followUpPlannedDate"] = "Format tanggal rencana tindak lanjut harus YYYY-MM-DD."
        }

        if (rawFollowUpStatus != null && !DatabaseConstants.ServiceFollowUpStatus.isValid(rawFollowUpStatus)) {
            errors["followUpStatus"] = "Status tindak lanjut layanan tidak valid."
        }

        val resolvedStatus = resolveServiceStatus(
            recordingKind = cleanKind,
            requestedStatus = payload.serviceStatus,
            errors = errors,
        )

        val resolvedFollowUpStatus = when {
            rawFollowUpStatus != null -> rawFollowUpStatus
            cleanKind == DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED ->
                DatabaseConstants.ServiceFollowUpStatus.RECOMMENDED
            hasFollowUpData -> DatabaseConstants.ServiceFollowUpStatus.RECOMMENDED
            else -> null
        }

        val providedAt = payload.providedAtMs?.takeIf { it > 0L } ?: nowMs
        if (providedAt > nowMs + 24L * 60L * 60L * 1000L) {
            errors["providedAtMs"] = "Waktu pelayanan tidak boleh jauh di masa depan."
        }

        if (errors.isNotEmpty()) {
            throw ServiceValidationException(
                code = "INVALID_SERVICE_INPUT",
                message = errors.values.first(),
                fieldErrors = errors,
            )
        }

        val mergedDetails = buildList {
            if (cleanEduTopic != null) {
                add(ServiceDetailAttribute(key = "education_topic", value = cleanEduTopic))
            }
            payload.extraDetails
                .filter { it.key.isNotBlank() && it.value.isNotBlank() }
                .forEach { d ->
                    val k = d.key.trim().lowercase(Locale.ROOT)
                    if (none { it.key == k }) {
                        add(ServiceDetailAttribute(key = k, value = d.value.trim(), unit = d.unit?.trim()?.takeIf { it.isNotEmpty() }))
                    }
                }
        }

        return ValidatedServiceInput(
            catalogItemId = catalogItem?.catalogItemId ?: payload.catalogItemId?.trim()?.takeIf { it.isNotEmpty() },
            serviceCode = resolvedCode,
            serviceType = resolvedType,
            serviceName = resolvedName,
            serviceDescription = payload.serviceDescription?.trim()?.takeIf { it.isNotEmpty() }
                ?: catalogItem?.description,
            recordingKind = cleanKind,
            serviceStatus = resolvedStatus,
            providedAt = providedAt,
            notes = cleanNotes,
            notProvidedReason = cleanNotProvidedReason,
            deferralReason = cleanDeferralReason,
            educationTopic = cleanEduTopic,
            productName = cleanProductName,
            productQuantity = qty,
            productUnit = cleanProductUnit,
            productGivenAt = if (hasProductData) (payload.productGivenAtMs?.takeIf { it > 0L } ?: providedAt) else null,
            followUpReason = cleanFollowUpReason,
            followUpType = cleanFollowUpType,
            followUpPlannedDate = cleanFollowUpPlannedDate,
            followUpStatus = resolvedFollowUpStatus,
            followUpNotes = cleanFollowUpNotes,
            extraDetails = mergedDetails,
            hasProductAidData = hasProductData,
            hasFollowUpData = hasFollowUpData,
            requiresClinicalProductAuthority = requiresClinicalRole,
        )
    }

    private fun resolveServiceStatus(
        recordingKind: String,
        requestedStatus: String?,
        errors: MutableMap<String, String>,
    ): String {
        val normalizedRequested = requestedStatus?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { DatabaseConstants.ServiceStatus.normalizeCanonical(it) }

        if (requestedStatus != null &&
            requestedStatus.isNotBlank() &&
            !DatabaseConstants.ServiceStatus.isValidCanonical(requestedStatus.trim().uppercase(Locale.ROOT)) &&
            requestedStatus.trim().uppercase(Locale.ROOT) != DatabaseConstants.ServiceStatus.DIBERIKAN &&
            requestedStatus.trim().uppercase(Locale.ROOT) != DatabaseConstants.ServiceStatus.SELESAI
        ) {
            errors["serviceStatus"] = "Status layanan '$requestedStatus' tidak valid."
            return DatabaseConstants.ServiceStatus.IN_PROGRESS
        }

        return when (recordingKind) {
            DatabaseConstants.ServiceRecordingKind.NOT_PROVIDED -> {
                if (normalizedRequested != null && normalizedRequested != DatabaseConstants.ServiceStatus.NOT_PROVIDED) {
                    errors["serviceStatus"] = "Jenis 'Layanan Tidak Diberikan' harus berstatus NOT_PROVIDED."
                }
                DatabaseConstants.ServiceStatus.NOT_PROVIDED
            }
            DatabaseConstants.ServiceRecordingKind.DEFERRED -> {
                if (normalizedRequested != null && normalizedRequested != DatabaseConstants.ServiceStatus.DEFERRED) {
                    errors["serviceStatus"] = "Jenis 'Layanan Ditunda' harus berstatus DEFERRED."
                }
                DatabaseConstants.ServiceStatus.DEFERRED
            }
            DatabaseConstants.ServiceRecordingKind.FOLLOW_UP_DIRECTED -> {
                if (normalizedRequested != null &&
                    normalizedRequested != DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP &&
                    normalizedRequested != DatabaseConstants.ServiceStatus.IN_PROGRESS
                ) {
                    errors["serviceStatus"] = "Jenis 'Diarahkan Tindak Lanjut' tidak boleh berstatus '$normalizedRequested'."
                }
                normalizedRequested ?: DatabaseConstants.ServiceStatus.NEEDS_FOLLOW_UP
            }
            else -> {
                normalizedRequested ?: DatabaseConstants.ServiceStatus.COMPLETED
            }
        }
    }

    private fun looksLikeSupplementOrVitamin(
        serviceCode: String,
        serviceName: String,
        productName: String?,
    ): Boolean {
        val combined = "$serviceCode $serviceName ${productName.orEmpty()}".lowercase(Locale.ROOT)
        return combined.contains("vitamin") ||
            combined.contains("suplemen") ||
            combined.contains("tablet_tambah_darah") ||
            combined.contains("ttd")
    }
}
