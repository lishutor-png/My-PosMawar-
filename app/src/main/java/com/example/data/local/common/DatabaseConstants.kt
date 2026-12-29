package com.example.data.local.common

object DatabaseConstants {
    const val HOST_DATABASE_NAME = "posmawar_host.db"
    const val HOST_DATABASE_VERSION = 14

    const val CLIENT_DATABASE_NAME = "posmawar_client.db"
    const val CLIENT_DATABASE_VERSION = 4

    object ParticipantStatus {
        const val AKTIF = "AKTIF"
        const val PINDAH = "PINDAH"
        const val MENINGGAL = "MENINGGAL"
        const val ARSIP = "ARSIP"
    }

    object VisitStatus {
        // Status resmi kanonis Tahap 7B-1
        const val REGISTERED = "REGISTERED"
        const val IN_PROGRESS = "IN_PROGRESS"
        const val COMPLETED = "COMPLETED"
        const val CANCELLED = "CANCELLED"

        // Alias warisan Tahap 2–7A demi kompatibilitas mundur pengujian terdahulu
        const val MENUNGGU = "MENUNGGU"
        const val BERJALAN = "BERJALAN"
        const val SELESAI = "SELESAI"
        const val BATAL = "BATAL"

        val CANONICAL_STATUSES: List<String> = listOf(
            REGISTERED,
            IN_PROGRESS,
            COMPLETED,
            CANCELLED,
        )

        fun normalizeCanonical(status: String): String = when (status.trim().uppercase()) {
            MENUNGGU, REGISTERED -> REGISTERED
            BERJALAN, IN_PROGRESS -> IN_PROGRESS
            SELESAI, COMPLETED -> COMPLETED
            BATAL, CANCELLED -> CANCELLED
            else -> status.trim().uppercase()
        }

        fun isActiveLike(status: String): Boolean {
            val c = normalizeCanonical(status)
            return c == REGISTERED || c == IN_PROGRESS
        }

        fun isCompletedLike(status: String): Boolean = normalizeCanonical(status) == COMPLETED

        fun isCancelledLike(status: String): Boolean = normalizeCanonical(status) == CANCELLED

        fun displayLabel(status: String): String = when (normalizeCanonical(status)) {
            REGISTERED -> "Terdaftar"
            IN_PROGRESS -> "Sedang Dilayani"
            COMPLETED -> "Selesai"
            CANCELLED -> "Dibatalkan"
            else -> status
        }
    }

    object VisitStage {
        const val REGISTRATION = "REGISTRATION"
        const val MEASUREMENT = "MEASUREMENT"
        const val EXAMINATION = "EXAMINATION"
        const val SERVICE = "SERVICE"
        const val COMPLETED = "COMPLETED"

        val ALL_STAGES: List<String> = listOf(
            REGISTRATION,
            MEASUREMENT,
            EXAMINATION,
            SERVICE,
            COMPLETED,
        )

        val SERVICE_STATIONS: List<String> = listOf(
            MEASUREMENT,
            EXAMINATION,
            SERVICE,
        )

        fun stageOrder(stage: String): Int = when (stage.trim().uppercase()) {
            REGISTRATION -> 1
            MEASUREMENT -> 2
            EXAMINATION -> 3
            SERVICE -> 4
            COMPLETED -> 5
            else -> 0
        }

        fun nextServiceStationAfter(stage: String): String? = when (stage.trim().uppercase()) {
            REGISTRATION -> MEASUREMENT
            MEASUREMENT -> EXAMINATION
            EXAMINATION -> SERVICE
            SERVICE -> null
            else -> null
        }

        fun isValidServiceStation(stationType: String): Boolean =
            stationType.trim().uppercase() in SERVICE_STATIONS

        fun displayLabel(stage: String): String = when (stage.trim().uppercase()) {
            REGISTRATION -> "Pendaftaran"
            MEASUREMENT -> "Pengukuran"
            EXAMINATION -> "Pemeriksaan"
            SERVICE -> "Pelayanan"
            COMPLETED -> "Selesai"
            else -> stage
        }
    }

    object StationQueueStatus {
        const val QUEUED = "QUEUED"
        const val CLAIMED = "CLAIMED"
        const val IN_PROGRESS = "IN_PROGRESS"
        const val COMPLETED = "COMPLETED"
        const val CANCELLED = "CANCELLED"

        fun displayLabel(status: String): String = when (status.trim().uppercase()) {
            QUEUED, VisitStatus.MENUNGGU -> "Menunggu"
            CLAIMED -> "Diklaim Kader"
            IN_PROGRESS, VisitStatus.BERJALAN -> "Sedang Berjalan"
            COMPLETED, VisitStatus.SELESAI -> "Selesai"
            CANCELLED, VisitStatus.BATAL -> "Dibatalkan"
            else -> status
        }
    }

    object VisitEventType {
        const val REGISTERED = "REGISTERED"
        const val CANCELLED = "CANCELLED"
        const val QUEUED_TO_STATION = "QUEUED_TO_STATION"
        const val CLAIMED = "CLAIMED"
        const val LEASE_RENEWED = "LEASE_RENEWED"
        const val LEASE_RELEASED = "LEASE_RELEASED"
        const val LEASE_EXPIRED = "LEASE_EXPIRED"
        const val STAGE_STARTED = "STAGE_STARTED"
        const val STAGE_COMPLETED = "STAGE_COMPLETED"
        const val MOVED_TO_NEXT_STAGE = "MOVED_TO_NEXT_STAGE"
        const val VISIT_COMPLETED = "VISIT_COMPLETED"
        const val STATUS_TRANSITION = "STATUS_TRANSITION"
        const val MEASUREMENT_RECORDED = "MEASUREMENT_RECORDED"
        const val MEASUREMENT_CORRECTED = "MEASUREMENT_CORRECTED"
        const val EXAMINATION_RECORDED = "EXAMINATION_RECORDED"
        const val EXAMINATION_CORRECTED = "EXAMINATION_CORRECTED"
        const val EXAMINATION_COMPLETED = "EXAMINATION_COMPLETED"
        const val EXAMINATION_REFERRED = "EXAMINATION_REFERRED"
        const val SERVICE_RECORDED = "SERVICE_RECORDED"
        const val SERVICE_CORRECTED = "SERVICE_CORRECTED"
        const val SERVICE_COMPLETED = "SERVICE_COMPLETED"
        const val SERVICE_NOT_PROVIDED = "SERVICE_NOT_PROVIDED"
        const val SERVICE_DEFERRED = "SERVICE_DEFERRED"
        const val SERVICE_FOLLOW_UP_DIRECTED = "SERVICE_FOLLOW_UP_DIRECTED"
        const val FOLLOW_UP_CREATED = "FOLLOW_UP_CREATED"
        const val FOLLOW_UP_UPDATED = "FOLLOW_UP_UPDATED"
        const val FOLLOW_UP_ASSIGNED = "FOLLOW_UP_ASSIGNED"
        const val FOLLOW_UP_STATUS_CHANGED = "FOLLOW_UP_STATUS_CHANGED"
        const val FOLLOW_UP_COMPLETED = "FOLLOW_UP_COMPLETED"
        const val FOLLOW_UP_CANCELLED = "FOLLOW_UP_CANCELLED"
        const val REFERRAL_CREATED = "REFERRAL_CREATED"
        const val REFERRAL_APPROVED = "REFERRAL_APPROVED"
        const val REFERRAL_STATUS_CHANGED = "REFERRAL_STATUS_CHANGED"
        const val VISIT_STAGE_EXEMPTED = "VISIT_STAGE_EXEMPTED"
        const val VISIT_COMPLETED_WITH_REVIEW = "VISIT_COMPLETED_WITH_REVIEW"
        const val VISIT_CORRECTION_FLAGGED = "VISIT_CORRECTION_FLAGGED"
        const val VISIT_CORRECTED = "VISIT_CORRECTED"
    }

    object VisitCompletionDecision {
        const val NORMAL_COMPLETE = "NORMAL_COMPLETE"
        const val COMPLETED_WITH_EXCEPTION = "COMPLETED_WITH_EXCEPTION"
        const val PARTICIPANT_LEFT_COMPLETED = "PARTICIPANT_LEFT_COMPLETED"
        const val PARTICIPANT_REFUSED_COMPLETED = "PARTICIPANT_REFUSED_COMPLETED"

        val ALL_DECISIONS: List<String> = listOf(
            NORMAL_COMPLETE,
            COMPLETED_WITH_EXCEPTION,
            PARTICIPANT_LEFT_COMPLETED,
            PARTICIPANT_REFUSED_COMPLETED,
        )

        fun isValid(decision: String?): Boolean =
            decision != null && decision.trim().uppercase() in ALL_DECISIONS

        fun displayLabel(decision: String?): String = when (decision?.trim()?.uppercase()) {
            NORMAL_COMPLETE -> "Selesai Lengkap"
            COMPLETED_WITH_EXCEPTION -> "Selesai dengan Pengecualian Terkendali"
            PARTICIPANT_LEFT_COMPLETED -> "Selesai — Peserta Pulang Lebih Awal"
            PARTICIPANT_REFUSED_COMPLETED -> "Selesai — Peserta Menolak Tahap"
            else -> decision ?: "Selesai"
        }
    }

    object VisitStageDisposition {
        const val PENDING = "PENDING"
        const val IN_PROGRESS = "IN_PROGRESS"
        const val COMPLETED = "COMPLETED"
        const val SKIPPED_WITH_REASON = "SKIPPED_WITH_REASON"
        const val NOT_REQUIRED = "NOT_REQUIRED"
        const val NEEDS_CORRECTION = "NEEDS_CORRECTION"
        const val CANCELLED = "CANCELLED"

        val TERMINAL_OR_SATISFIED_DISPOSITIONS: Set<String> = setOf(
            COMPLETED,
            SKIPPED_WITH_REASON,
            NOT_REQUIRED,
        )

        fun isSatisfiedForCompletion(disposition: String?): Boolean =
            disposition?.trim()?.uppercase() in TERMINAL_OR_SATISFIED_DISPOSITIONS

        fun displayLabel(disposition: String?): String = when (disposition?.trim()?.uppercase()) {
            PENDING -> "Belum selesai"
            IN_PROGRESS -> "Sedang berlangsung"
            COMPLETED -> "Selesai"
            SKIPPED_WITH_REASON -> "Dilewati dengan alasan"
            NOT_REQUIRED -> "Tidak diperlukan"
            NEEDS_CORRECTION -> "Memerlukan koreksi"
            CANCELLED -> "Dibatalkan"
            else -> disposition ?: "Belum selesai"
        }
    }

    object StageExceptionCode {
        const val STAGE_NOT_REQUIRED = "STAGE_NOT_REQUIRED"
        const val PARTICIPANT_REFUSED = "PARTICIPANT_REFUSED"
        const val PARTICIPANT_LEFT = "PARTICIPANT_LEFT"
        const val CANNOT_PERFORM = "CANNOT_PERFORM"
        const val OTHER_CONDITION = "OTHER_CONDITION"

        val ALL_CODES: List<String> = listOf(
            STAGE_NOT_REQUIRED,
            PARTICIPANT_REFUSED,
            PARTICIPANT_LEFT,
            CANNOT_PERFORM,
            OTHER_CONDITION,
        )

        fun isValid(code: String?): Boolean =
            code != null && code.trim().uppercase() in ALL_CODES

        fun defaultDispositionForCode(code: String): String = when (code.trim().uppercase()) {
            STAGE_NOT_REQUIRED -> VisitStageDisposition.NOT_REQUIRED
            else -> VisitStageDisposition.SKIPPED_WITH_REASON
        }

        fun displayLabel(code: String?): String = when (code?.trim()?.uppercase()) {
            STAGE_NOT_REQUIRED -> "Tahap tidak diperlukan bagi peserta"
            PARTICIPANT_REFUSED -> "Peserta / keluarga menolak tahap ini"
            PARTICIPANT_LEFT -> "Peserta meninggalkan Posyandu lebih awal"
            CANNOT_PERFORM -> "Tidak dapat dilakukan karena kondisi lapangan"
            OTHER_CONDITION -> "Kondisi khusus lain dengan alasan tercatat"
            else -> code ?: "-"
        }
    }

    object VisitCorrectionAction {
        const val FLAG_FOR_CORRECTION = "FLAG_FOR_CORRECTION"
        const val RESOLVE_CORRECTION_FLAG = "RESOLVE_CORRECTION_FLAG"
        const val UPDATE_COMPLETION_NOTE = "UPDATE_COMPLETION_NOTE"
        const val REOPEN_STAGE_FOR_CORRECTION = "REOPEN_STAGE_FOR_CORRECTION"

        val ALL_ACTIONS: List<String> = listOf(
            FLAG_FOR_CORRECTION,
            RESOLVE_CORRECTION_FLAG,
            UPDATE_COMPLETION_NOTE,
            REOPEN_STAGE_FOR_CORRECTION,
        )

        fun isValid(action: String?): Boolean =
            action != null && action.trim().uppercase() in ALL_ACTIONS

        fun displayLabel(action: String?): String = when (action?.trim()?.uppercase()) {
            FLAG_FOR_CORRECTION -> "Tandai Memerlukan Koreksi"
            RESOLVE_CORRECTION_FLAG -> "Selesaikan Tanda Koreksi"
            UPDATE_COMPLETION_NOTE -> "Koreksi Catatan Penyelesaian"
            REOPEN_STAGE_FOR_CORRECTION -> "Buka Kembali Tahap untuk Koreksi Resmi"
            else -> action ?: "-"
        }
    }

    object MeasurementType {
        const val WEIGHT_KG = "WEIGHT_KG"
        const val LENGTH_OR_HEIGHT_CM = "LENGTH_OR_HEIGHT_CM"
        const val HEIGHT_METHOD = "HEIGHT_METHOD"
        const val MEASUREMENT_POSITION = "MEASUREMENT_POSITION"
        const val HEAD_CIRCUMFERENCE_CM = "HEAD_CIRCUMFERENCE_CM"
        const val AGE_AT_MEASUREMENT_MONTHS = "AGE_AT_MEASUREMENT_MONTHS"
        const val LILA_CM = "LILA_CM"
        const val BP_SYSTOLIC_MMHG = "BP_SYSTOLIC_MMHG"
        const val BP_DIASTOLIC_MMHG = "BP_DIASTOLIC_MMHG"
        const val BLOOD_GLUCOSE_MG_DL = "BLOOD_GLUCOSE_MG_DL"
        const val BLOOD_GLUCOSE_TYPE = "BLOOD_GLUCOSE_TYPE"
    }

    object MeasurementHeightMethod {
        const val PANJANG_BADAN = "PANJANG_BADAN"
        const val TINGGI_BADAN = "TINGGI_BADAN"

        fun isValid(value: String): Boolean = value == PANJANG_BADAN || value == TINGGI_BADAN

        fun displayLabel(value: String?): String = when (value?.trim()?.uppercase()) {
            PANJANG_BADAN -> "Panjang Badan"
            TINGGI_BADAN -> "Tinggi Badan"
            else -> "-"
        }
    }

    object MeasurementPosition {
        const val TERLENTANG = "TERLENTANG"
        const val BERDIRI = "BERDIRI"

        fun isValid(value: String): Boolean = value == TERLENTANG || value == BERDIRI

        fun displayLabel(value: String?): String = when (value?.trim()?.uppercase()) {
            TERLENTANG -> "Terlentang / Berbaring"
            BERDIRI -> "Berdiri"
            else -> "-"
        }
    }

    object BloodGlucoseType {
        const val PUASA = "PUASA"
        const val SEWAKTU = "SEWAKTU"
        const val DUA_JAM_PP = "DUA_JAM_PP"

        val ALL_TYPES: List<String> = listOf(PUASA, SEWAKTU, DUA_JAM_PP)

        fun isValid(value: String?): Boolean = value != null && value.trim().uppercase() in ALL_TYPES

        fun displayLabel(value: String?): String = when (value?.trim()?.uppercase()) {
            PUASA -> "Puasa"
            SEWAKTU -> "Sewaktu"
            DUA_JAM_PP -> "2 Jam Setelah Makan"
            else -> "-"
        }
    }

    object MeasurementRecordStatus {
        const val ACTIVE = "ACTIVE"
        const val CORRECTED = "CORRECTED"
        const val CANCELLED = "CANCELLED"

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            CORRECTED -> "Dikoreksi"
            CANCELLED -> "Dibatalkan"
            else -> "Aktif"
        }
    }

    object ExaminationWorkflowStatus {
        const val NOT_EXAMINED = "NOT_EXAMINED"
        const val EXAMINED = "EXAMINED"
        const val NEEDS_ATTENTION = "NEEDS_ATTENTION"
        const val NEEDS_FOLLOW_UP = "NEEDS_FOLLOW_UP"
        const val REFERRED = "REFERRED"

        val ALL_STATUSES: List<String> = listOf(
            NOT_EXAMINED,
            EXAMINED,
            NEEDS_ATTENTION,
            NEEDS_FOLLOW_UP,
            REFERRED,
        )

        fun isValid(status: String?): Boolean =
            status != null && status.trim().uppercase() in ALL_STATUSES

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            NOT_EXAMINED -> "Belum Diperiksa"
            EXAMINED -> "Sudah Diperiksa"
            NEEDS_ATTENTION -> "Perlu Perhatian"
            NEEDS_FOLLOW_UP -> "Perlu Tindak Lanjut"
            REFERRED -> "Dirujuk"
            else -> status ?: "Belum Diperiksa"
        }
    }

    object ComplaintStatus {
        const val NO_COMPLAINT_REPORTED = "NO_COMPLAINT_REPORTED"
        const val HAS_COMPLAINT = "HAS_COMPLAINT"
        const val NOT_YET_EXAMINED = "NOT_YET_EXAMINED"
        const val NEEDS_FURTHER_EXAM = "NEEDS_FURTHER_EXAM"

        val ALL_STATUSES: List<String> = listOf(
            NO_COMPLAINT_REPORTED,
            HAS_COMPLAINT,
            NOT_YET_EXAMINED,
            NEEDS_FURTHER_EXAM,
        )

        fun isValid(status: String?): Boolean =
            status != null && status.trim().uppercase() in ALL_STATUSES

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            NO_COMPLAINT_REPORTED -> "Tidak Ada Keluhan yang Dilaporkan"
            HAS_COMPLAINT -> "Ada Keluhan"
            NOT_YET_EXAMINED -> "Belum Diperiksa"
            NEEDS_FURTHER_EXAM -> "Perlu Pemeriksaan Lanjutan"
            else -> "-"
        }
    }

    object ExaminationRecordStatus {
        const val ACTIVE = "ACTIVE"
        const val CORRECTED = "CORRECTED"
        const val CANCELLED = "CANCELLED"

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            CORRECTED -> "Dikoreksi"
            CANCELLED -> "Dibatalkan"
            else -> "Tercatat"
        }
    }

    object ReferralStatus {
        const val NONE = "NONE"
        const val REFERRED = "REFERRED"

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            REFERRED -> "Dirujuk"
            else -> "Tidak Dirujuk"
        }
    }

    object SessionStatus {
        const val DRAFT = "DRAFT"
        const val OPEN = "OPEN"
        const val CLOSED = "CLOSED"
        const val CANCELLED = "CANCELLED"

        // Alias warisan Tahap 2–5 untuk kompatibilitas mundur pengujian terdahulu
        const val TERBUKA = "TERBUKA"
        const val SELESAI = "SELESAI"
        const val ARSIP = "ARSIP"

        fun isOpenLike(status: String): Boolean = status == OPEN || status == TERBUKA
        fun isClosedLike(status: String): Boolean = status == CLOSED || status == SELESAI
        fun isCancelledLike(status: String): Boolean = status == CANCELLED || status == ARSIP

        fun normalizeCanonical(status: String): String = when (status) {
            TERBUKA -> OPEN
            SELESAI -> CLOSED
            ARSIP -> CANCELLED
            else -> status
        }

        fun displayLabel(status: String): String = when (normalizeCanonical(status)) {
            DRAFT -> "Belum Dimulai"
            OPEN -> "Berlangsung"
            CLOSED -> "Selesai"
            CANCELLED -> "Dibatalkan"
            else -> status
        }
    }

    object SessionCategoryScope {
        const val SEMUA = "SEMUA"
        const val BAYI_BALITA = "BAYI_BALITA"
        const val IBU_HAMIL = "IBU_HAMIL"
        const val IBU_NIFAS_MENYUSUI = "IBU_NIFAS_MENYUSUI"
        const val LANSIA = "LANSIA"

        val ALL_SCOPES: List<String> = listOf(
            SEMUA,
            BAYI_BALITA,
            IBU_HAMIL,
            IBU_NIFAS_MENYUSUI,
            LANSIA,
        )

        fun isValid(scope: String): Boolean = scope in ALL_SCOPES

        fun displayLabel(scope: String): String = when (scope) {
            SEMUA -> "Semua Sasaran Posyandu"
            BAYI_BALITA -> "Bayi & Balita"
            IBU_HAMIL -> "Ibu Hamil"
            IBU_NIFAS_MENYUSUI -> "Ibu Nifas & Menyusui"
            LANSIA -> "Lansia"
            else -> scope
        }
    }

    object SessionCadreRole {
        const val PENANGGUNG_JAWAB = "PENANGGUNG_JAWAB"
        const val KADER_PELAKSANA = "KADER_PELAKSANA"

        val ALL_ROLES: List<String> = listOf(PENANGGUNG_JAWAB, KADER_PELAKSANA)

        fun isValid(role: String): Boolean = role in ALL_ROLES

        fun displayLabel(role: String): String = when (role) {
            PENANGGUNG_JAWAB -> "Penanggung Jawab Sesi"
            KADER_PELAKSANA -> "Kader Pelaksana"
            else -> role
        }
    }

    object SyncStatus {
        const val PENDING = "PENDING"
        const val IN_PROGRESS = "IN_PROGRESS"
        const val SYNCED = "SYNCED"
        const val FAILED = "FAILED"
    }

    object ClientConnectionStatus {
        const val ONLINE = "ONLINE"
        const val OFFLINE = "OFFLINE"
        const val RECONNECTING = "RECONNECTING"
        const val AUTH_REQUIRED = "AUTH_REQUIRED"
        const val HOST_UNAVAILABLE = "HOST_UNAVAILABLE"
        const val CERTIFICATE_ERROR = "CERTIFICATE_ERROR"

        val ALL_STATUSES: List<String> = listOf(
            ONLINE,
            OFFLINE,
            RECONNECTING,
            AUTH_REQUIRED,
            HOST_UNAVAILABLE,
            CERTIFICATE_ERROR,
        )

        fun isValid(status: String?): Boolean =
            status != null && status.trim().uppercase() in ALL_STATUSES

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            ONLINE -> "Terhubung (Online)"
            OFFLINE -> "Offline"
            RECONNECTING -> "Menyambung Ulang"
            AUTH_REQUIRED -> "Autentikasi Diperlukan"
            HOST_UNAVAILABLE -> "Host Tidak Terjangkau"
            CERTIFICATE_ERROR -> "Kesalahan Sertifikat TLS"
            else -> status ?: "Offline"
        }
    }

    object ClientMutationStatus {
        const val PENDING = "PENDING"
        const val SYNCING = "SYNCING"
        const val ACKNOWLEDGED = "ACKNOWLEDGED"
        const val RETRY_WAIT = "RETRY_WAIT"
        const val CONFLICT = "CONFLICT"
        const val REJECTED = "REJECTED"
        const val CANCELLED = "CANCELLED"

        val ALL_STATUSES: List<String> = listOf(
            PENDING,
            SYNCING,
            ACKNOWLEDGED,
            RETRY_WAIT,
            CONFLICT,
            REJECTED,
            CANCELLED,
        )

        val RETRYABLE_STATUSES: Set<String> = setOf(
            PENDING,
            RETRY_WAIT,
        )

        val ACTIVE_UNACKNOWLEDGED_STATUSES: Set<String> = setOf(
            PENDING,
            SYNCING,
            RETRY_WAIT,
            CONFLICT,
            REJECTED,
        )

        val FAILED_OR_CONFLICT_STATUSES: Set<String> = setOf(
            CONFLICT,
            REJECTED,
        )

        val TERMINAL_STATUSES: Set<String> = setOf(
            ACKNOWLEDGED,
            CANCELLED,
        )

        fun isValid(status: String?): Boolean =
            status != null && status.trim().uppercase() in ALL_STATUSES

        fun isRetryable(status: String?): Boolean =
            status?.trim()?.uppercase() in RETRYABLE_STATUSES

        fun isTerminal(status: String?): Boolean =
            status?.trim()?.uppercase() in TERMINAL_STATUSES

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            PENDING -> "Menunggu Kirim"
            SYNCING -> "Sedang Mengirim"
            ACKNOWLEDGED -> "Diakui Host"
            RETRY_WAIT -> "Menunggu Coba Ulang"
            CONFLICT -> "Konflik Data"
            REJECTED -> "Ditolak Host"
            CANCELLED -> "Dibatalkan"
            else -> status ?: "Menunggu Kirim"
        }
    }

    object OfflineOperationPolicy {
        const val READ_ONLY_CACHE = "READ_ONLY_CACHE"
        const val OFFLINE_QUEUE_ALLOWED = "OFFLINE_QUEUE_ALLOWED"
        const val ONLINE_ONLY = "ONLINE_ONLY"
        const val REQUIRES_AUTHORIZATION = "REQUIRES_AUTHORIZATION"

        val ALL_POLICIES: List<String> = listOf(
            READ_ONLY_CACHE,
            OFFLINE_QUEUE_ALLOWED,
            ONLINE_ONLY,
            REQUIRES_AUTHORIZATION,
        )

        fun displayLabel(policy: String?): String = when (policy?.trim()?.uppercase()) {
            READ_ONLY_CACHE -> "Cache Baca Saja"
            OFFLINE_QUEUE_ALLOWED -> "Boleh Antre Offline"
            ONLINE_ONLY -> "Wajib Online Host"
            REQUIRES_AUTHORIZATION -> "Wajib Otorisasi & Online"
            else -> policy ?: "-"
        }
    }

    object AuditAction {
        const val CREATE = "CREATE"
        const val UPDATE = "UPDATE"
        const val SOFT_DELETE = "SOFT_DELETE"
        const val RESTORE = "RESTORE"
        const val MIGRATION = "MIGRATION"
        const val IMPORT = "IMPORT"
        const val EXPORT = "EXPORT"
        const val TEMPLATE_DOWNLOAD = "TEMPLATE_DOWNLOAD"
        const val BACKUP = "BACKUP"
        const val PAIRING_INVITATION_CREATED = "PAIRING_INVITATION_CREATED"
        const val PAIRING_INVITATION_CANCELLED = "PAIRING_INVITATION_CANCELLED"
        const val PAIRING_REGISTRATION_CLOSED = "PAIRING_REGISTRATION_CLOSED"
        const val PAIRING_REGISTRATION_REOPENED = "PAIRING_REGISTRATION_REOPENED"
        const val PAIRING_REQUESTED = "PAIRING_REQUESTED"
        const val PAIRING_APPROVED = "PAIRING_APPROVED"
        const val PAIRING_REJECTED = "PAIRING_REJECTED"
        const val DEVICE_REVOKED = "DEVICE_REVOKED"
        const val TOKEN_REFRESHED = "TOKEN_REFRESHED"
        const val PAIRING_AUTH_FAILED = "PAIRING_AUTH_FAILED"
        const val CERT_ROTATED = "CERT_ROTATED"
        const val USER_LOGIN_SUCCESS = "USER_LOGIN_SUCCESS"
        const val USER_LOGIN_FAILED = "USER_LOGIN_FAILED"
        const val USER_LOGOUT = "USER_LOGOUT"
        const val USER_PIN_CHANGED = "USER_PIN_CHANGED"
        const val USER_PIN_RESET = "USER_PIN_RESET"
        const val USER_ROLE_CHANGED = "USER_ROLE_CHANGED"
        const val ROLE_CREATED = "ROLE_CREATED"
        const val ROLE_UPDATED = "ROLE_UPDATED"
        const val ROLE_DELETED = "ROLE_DELETED"
        const val PERMISSION_CHANGED = "PERMISSION_CHANGED"
        const val USER_DEACTIVATED = "USER_DEACTIVATED"
        const val USER_ACTIVATED = "USER_ACTIVATED"
        const val USER_SESSION_REVOKED = "USER_SESSION_REVOKED"
        const val UNAUTHORIZED_ACCESS_DENIED = "UNAUTHORIZED_ACCESS_DENIED"
        const val SESSION_CREATED = "SESSION_CREATED"
        const val SESSION_UPDATED = "SESSION_UPDATED"
        const val SESSION_OPENED = "SESSION_OPENED"
        const val SESSION_CLOSED = "SESSION_CLOSED"
        const val SESSION_CANCELLED = "SESSION_CANCELLED"
        const val SESSION_CADRE_ASSIGNED = "SESSION_CADRE_ASSIGNED"
        const val SESSION_CADRE_REMOVED = "SESSION_CADRE_REMOVED"
        const val VISIT_REGISTERED = "VISIT_REGISTERED"
        const val VISIT_CANCELLED = "VISIT_CANCELLED"
        const val VISIT_CLAIMED = "VISIT_CLAIMED"
        const val VISIT_LEASE_RENEWED = "VISIT_LEASE_RENEWED"
        const val VISIT_LEASE_RELEASED = "VISIT_LEASE_RELEASED"
        const val VISIT_STAGE_STARTED = "VISIT_STAGE_STARTED"
        const val VISIT_STAGE_COMPLETED = "VISIT_STAGE_COMPLETED"
        const val VISIT_COMPLETED = "VISIT_COMPLETED"
        const val QUEUE_ADVANCED = "QUEUE_ADVANCED"
        const val MEASUREMENT_CREATED = "MEASUREMENT_CREATED"
        const val MEASUREMENT_CORRECTED = "MEASUREMENT_CORRECTED"
        const val MEASUREMENT_CANCELLED = "MEASUREMENT_CANCELLED"
        const val EXAMINATION_CREATED = "EXAMINATION_CREATED"
        const val EXAMINATION_CORRECTED = "EXAMINATION_CORRECTED"
        const val EXAMINATION_COMPLETED = "EXAMINATION_COMPLETED"
        const val EXAMINATION_REFERRED = "EXAMINATION_REFERRED"
        const val DANGER_SIGN_CONFIG_UPDATED = "DANGER_SIGN_CONFIG_UPDATED"
        const val SERVICE_CREATED = "SERVICE_CREATED"
        const val SERVICE_CORRECTED = "SERVICE_CORRECTED"
        const val SERVICE_COMPLETED = "SERVICE_COMPLETED"
        const val SERVICE_NOT_PROVIDED = "SERVICE_NOT_PROVIDED"
        const val SERVICE_DEFERRED = "SERVICE_DEFERRED"
        const val SERVICE_PRODUCT_RECORDED = "SERVICE_PRODUCT_RECORDED"
        const val SERVICE_FOLLOW_UP_RECORDED = "SERVICE_FOLLOW_UP_RECORDED"
        const val SERVICE_CATALOG_CREATED = "SERVICE_CATALOG_CREATED"
        const val SERVICE_CATALOG_UPDATED = "SERVICE_CATALOG_UPDATED"
        const val SERVICE_CATALOG_STATUS_CHANGED = "SERVICE_CATALOG_STATUS_CHANGED"
        const val FOLLOW_UP_CATEGORY_CREATED = "FOLLOW_UP_CATEGORY_CREATED"
        const val FOLLOW_UP_CATEGORY_UPDATED = "FOLLOW_UP_CATEGORY_UPDATED"
        const val FOLLOW_UP_CREATED = "FOLLOW_UP_CREATED"
        const val FOLLOW_UP_UPDATED = "FOLLOW_UP_UPDATED"
        const val FOLLOW_UP_ASSIGNED = "FOLLOW_UP_ASSIGNED"
        const val FOLLOW_UP_HOME_VISIT_RECORDED = "FOLLOW_UP_HOME_VISIT_RECORDED"
        const val FOLLOW_UP_STATUS_CHANGED = "FOLLOW_UP_STATUS_CHANGED"
        const val FOLLOW_UP_COMPLETED = "FOLLOW_UP_COMPLETED"
        const val FOLLOW_UP_CANCELLED = "FOLLOW_UP_CANCELLED"
        const val REFERRAL_CREATED = "REFERRAL_CREATED"
        const val REFERRAL_APPROVED = "REFERRAL_APPROVED"
        const val REFERRAL_STATUS_CHANGED = "REFERRAL_STATUS_CHANGED"
        const val VISIT_STAGE_EXEMPTED = "VISIT_STAGE_EXEMPTED"
        const val VISIT_COMPLETED_WITH_REVIEW = "VISIT_COMPLETED_WITH_REVIEW"
        const val VISIT_CORRECTION_FLAGGED = "VISIT_CORRECTION_FLAGGED"
        const val VISIT_CORRECTED = "VISIT_CORRECTED"
        const val SESSION_CLOSING_REVIEWED = "SESSION_CLOSING_REVIEWED"
        const val SESSION_CLOSED_CORRECTED = "SESSION_CLOSED_CORRECTED"
        const val SYNC_MUTATION_ACCEPTED = "SYNC_MUTATION_ACCEPTED"
        const val SYNC_MUTATION_REJECTED = "SYNC_MUTATION_REJECTED"
        const val SYNC_MUTATION_CONFLICT = "SYNC_MUTATION_CONFLICT"
        const val SYNC_OFFLINE_DRAFT_NOTE_APPLIED = "SYNC_OFFLINE_DRAFT_NOTE_APPLIED"
        const val SYNC_PARTICIPANT_DRAFT_APPLIED = "SYNC_PARTICIPANT_DRAFT_APPLIED"
        const val SYNC_FAMILY_DRAFT_APPLIED = "SYNC_FAMILY_DRAFT_APPLIED"
        const val SYNC_INBOUND_APPLIED = "SYNC_INBOUND_APPLIED"
        const val SYNC_INBOUND_CONFLICT_DEFERRED = "SYNC_INBOUND_CONFLICT_DEFERRED"
        const val SYNC_INBOUND_FULL_RESYNC = "SYNC_INBOUND_FULL_RESYNC"
        const val CONFLICT_DETECTED = "CONFLICT_DETECTED"
        const val CONFLICT_AUTO_MERGED = "CONFLICT_AUTO_MERGED"
        const val CONFLICT_RESOLVED = "CONFLICT_RESOLVED"
        const val CONFLICT_DEFERRED = "CONFLICT_DEFERRED"
        const val CONFLICT_REJECTED = "CONFLICT_REJECTED"
        const val CONFLICT_CORRECTION_CREATED = "CONFLICT_CORRECTION_CREATED"
    }

    object InboundSyncEntityType {
        const val FAMILY = "FAMILY"
        const val PARTICIPANT = "PARTICIPANT"
        const val SESSION = "SESSION"

        val ALL_TYPES: List<String> = listOf(FAMILY, PARTICIPANT, SESSION)

        fun normalize(raw: String?): String = when (raw?.trim()?.uppercase()) {
            FAMILY, "FAMILIES" -> FAMILY
            PARTICIPANT, "PARTICIPANTS" -> PARTICIPANT
            SESSION, "POSYANDU_SESSIONS", "SESSIONS" -> SESSION
            else -> raw?.trim()?.uppercase().orEmpty()
        }
    }

    object InboundChangeOperation {
        const val INSERT = "INSERT"
        const val UPDATE = "UPDATE"
        const val ARCHIVE = "ARCHIVE"
        const val RESTORE = "RESTORE"
        const val STATUS_CHANGE = "STATUS_CHANGE"
        const val TOMBSTONE = "TOMBSTONE"

        val ALL_OPERATIONS: Set<String> = setOf(
            INSERT,
            UPDATE,
            ARCHIVE,
            RESTORE,
            STATUS_CHANGE,
            TOMBSTONE,
        )
    }

    object InboundSyncStatus {
        const val IDLE = "IDLE"
        const val SYNCING = "SYNCING"
        const val UP_TO_DATE = "UP_TO_DATE"
        const val FULL_RESYNC_REQUIRED = "FULL_RESYNC_REQUIRED"
        const val FAILED = "FAILED"
        const val AUTH_REQUIRED = "AUTH_REQUIRED"
        const val CERTIFICATE_ERROR = "CERTIFICATE_ERROR"
        const val OFFLINE = "OFFLINE"

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            IDLE -> "Belum Disinkronkan"
            SYNCING -> "Sedang Menarik Perubahan"
            UP_TO_DATE -> "Tersinkronisasi"
            FULL_RESYNC_REQUIRED -> "Perlu Resync Penuh"
            FAILED -> "Gagal Sementara"
            AUTH_REQUIRED -> "Perlu Autentikasi"
            CERTIFICATE_ERROR -> "Kesalahan Sertifikat TLS"
            OFFLINE -> "Offline"
            else -> status ?: "Belum Disinkronkan"
        }
    }

    object ServiceStatus {
        const val NOT_STARTED = "NOT_STARTED"
        const val IN_PROGRESS = "IN_PROGRESS"
        const val COMPLETED = "COMPLETED"
        const val NOT_PROVIDED = "NOT_PROVIDED"
        const val DEFERRED = "DEFERRED"
        const val NEEDS_FOLLOW_UP = "NEEDS_FOLLOW_UP"

        // Alias warisan Tahap 2-7A
        const val DIBERIKAN = "DIBERIKAN"
        const val SELESAI = "SELESAI"

        val ALL_CANONICAL_STATUSES: List<String> = listOf(
            NOT_STARTED,
            IN_PROGRESS,
            COMPLETED,
            NOT_PROVIDED,
            DEFERRED,
            NEEDS_FOLLOW_UP,
        )

        val OUTCOME_FINAL_STATUSES: Set<String> = setOf(
            COMPLETED,
            NOT_PROVIDED,
            DEFERRED,
            NEEDS_FOLLOW_UP,
        )

        fun normalizeCanonical(status: String?): String = when (status?.trim()?.uppercase()) {
            DIBERIKAN, SELESAI, COMPLETED -> COMPLETED
            IN_PROGRESS -> IN_PROGRESS
            NOT_PROVIDED -> NOT_PROVIDED
            DEFERRED -> DEFERRED
            NEEDS_FOLLOW_UP -> NEEDS_FOLLOW_UP
            NOT_STARTED -> NOT_STARTED
            else -> NOT_STARTED
        }

        fun isValidCanonical(status: String?): Boolean =
            status != null && status.trim().uppercase() in ALL_CANONICAL_STATUSES

        fun isTerminalOutcome(status: String?): Boolean =
            normalizeCanonical(status) in OUTCOME_FINAL_STATUSES

        fun displayLabel(status: String?): String = when (normalizeCanonical(status)) {
            NOT_STARTED -> "Belum Dilayani"
            IN_PROGRESS -> "Sedang Berlangsung"
            COMPLETED -> "Selesai Diberikan"
            NOT_PROVIDED -> "Tidak Diberikan"
            DEFERRED -> "Ditunda"
            NEEDS_FOLLOW_UP -> "Perlu Tindak Lanjut"
            else -> status ?: "Belum Dilayani"
        }
    }

    object ServiceRecordingKind {
        const val SERVICE_GIVEN = "SERVICE_GIVEN"
        const val EDUCATION_COUNSELING = "EDUCATION_COUNSELING"
        const val PRODUCT_AID = "PRODUCT_AID"
        const val NOT_PROVIDED = "NOT_PROVIDED"
        const val DEFERRED = "DEFERRED"
        const val FOLLOW_UP_DIRECTED = "FOLLOW_UP_DIRECTED"

        val ALL_KINDS: List<String> = listOf(
            SERVICE_GIVEN,
            EDUCATION_COUNSELING,
            PRODUCT_AID,
            NOT_PROVIDED,
            DEFERRED,
            FOLLOW_UP_DIRECTED,
        )

        fun isValid(kind: String?): Boolean =
            kind != null && kind.trim().uppercase() in ALL_KINDS

        fun displayLabel(kind: String?): String = when (kind?.trim()?.uppercase()) {
            SERVICE_GIVEN -> "Layanan Diberikan"
            EDUCATION_COUNSELING -> "Edukasi / Konseling"
            PRODUCT_AID -> "Bantuan / Produk"
            NOT_PROVIDED -> "Layanan Tidak Diberikan"
            DEFERRED -> "Layanan Ditunda"
            FOLLOW_UP_DIRECTED -> "Diarahkan Tindak Lanjut"
            else -> kind ?: "Layanan Diberikan"
        }
    }

    object ServiceCatalogKind {
        const val LAYANAN = "LAYANAN"
        const val EDUKASI_KONSELING = "EDUKASI_KONSELING"
        const val BANTUAN_PRODUK = "BANTUAN_PRODUK"
        const val TINDAK_LANJUT = "TINDAK_LANJUT"

        val ALL_KINDS: List<String> = listOf(
            LAYANAN,
            EDUKASI_KONSELING,
            BANTUAN_PRODUK,
            TINDAK_LANJUT,
        )

        fun isValid(kind: String?): Boolean =
            kind != null && kind.trim().uppercase() in ALL_KINDS

        fun displayLabel(kind: String?): String = when (kind?.trim()?.uppercase()) {
            LAYANAN -> "Layanan Posyandu"
            EDUKASI_KONSELING -> "Edukasi & Konseling"
            BANTUAN_PRODUK -> "Bantuan & Produk"
            TINDAK_LANJUT -> "Tindak Lanjut & Rujukan"
            else -> kind ?: "Layanan Posyandu"
        }
    }

    object ServiceRecordStatus {
        const val ACTIVE = "ACTIVE"
        const val CORRECTED = "CORRECTED"
        const val CANCELLED = "CANCELLED"

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            CORRECTED -> "Dikoreksi"
            CANCELLED -> "Dibatalkan"
            else -> "Tercatat"
        }
    }

    object ServiceFollowUpStatus {
        const val NONE = "NONE"
        const val RECOMMENDED = "RECOMMENDED"
        const val SCHEDULED = "SCHEDULED"
        const val REFERRED_TO_FASKES = "REFERRED_TO_FASKES"
        const val COMPLETED = "COMPLETED"

        val ALL_STATUSES: List<String> = listOf(
            NONE,
            RECOMMENDED,
            SCHEDULED,
            REFERRED_TO_FASKES,
            COMPLETED,
        )

        fun isValid(status: String?): Boolean =
            status != null && status.trim().uppercase() in ALL_STATUSES

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            NONE -> "Tidak Ada"
            RECOMMENDED -> "Disarankan Tindak Lanjut"
            SCHEDULED -> "Terjadwal Tindak Lanjut"
            REFERRED_TO_FASKES -> "Diarahkan ke Fasilitas Kesehatan"
            COMPLETED -> "Selesai Ditindaklanjuti"
            else -> status ?: "Tidak Ada"
        }
    }

    object FollowUpSourceType {
        const val MEASUREMENT = "MEASUREMENT"
        const val EXAMINATION = "EXAMINATION"
        const val SERVICE = "SERVICE"
        const val HEALTH_WORKER_RECOMMENDATION = "HEALTH_WORKER_RECOMMENDATION"
        const val REFERRAL = "REFERRAL"
        const val CONTROL_REQUEST = "CONTROL_REQUEST"
        const val MANUAL = "MANUAL"

        val ALL_TYPES: List<String> = listOf(
            MEASUREMENT,
            EXAMINATION,
            SERVICE,
            HEALTH_WORKER_RECOMMENDATION,
            REFERRAL,
            CONTROL_REQUEST,
            MANUAL,
        )

        fun isValid(value: String?): Boolean = value != null && value.trim().uppercase() in ALL_TYPES

        fun displayLabel(value: String?): String = when (value?.trim()?.uppercase()) {
            MEASUREMENT -> "Hasil Pengukuran"
            EXAMINATION -> "Hasil Pemeriksaan"
            SERVICE -> "Hasil Layanan"
            HEALTH_WORKER_RECOMMENDATION -> "Rekomendasi Tenaga Kesehatan"
            REFERRAL -> "Rujukan"
            CONTROL_REQUEST -> "Permintaan Kontrol / Pemantauan Ulang"
            MANUAL -> "Catatan Manual Petugas"
            else -> value ?: "-"
        }
    }

    object FollowUpStatus {
        const val OPEN = "OPEN"
        const val SCHEDULED = "SCHEDULED"
        const val IN_PROGRESS = "IN_PROGRESS"
        const val COMPLETED = "COMPLETED"
        const val UNREACHABLE = "UNREACHABLE"
        const val DECLINED = "DECLINED"
        const val CANCELLED = "CANCELLED"

        val ALL_STATUSES: List<String> = listOf(
            OPEN,
            SCHEDULED,
            IN_PROGRESS,
            COMPLETED,
            UNREACHABLE,
            DECLINED,
            CANCELLED,
        )

        val ACTIVE_PENDING_STATUSES: Set<String> = setOf(
            OPEN,
            SCHEDULED,
            IN_PROGRESS,
            UNREACHABLE,
        )

        val TERMINAL_STATUSES: Set<String> = setOf(
            COMPLETED,
            DECLINED,
            CANCELLED,
        )

        fun isValid(status: String?): Boolean = status != null && status.trim().uppercase() in ALL_STATUSES

        fun isTerminal(status: String?): Boolean = status?.trim()?.uppercase() in TERMINAL_STATUSES

        fun isActivePending(status: String?): Boolean = status?.trim()?.uppercase() in ACTIVE_PENDING_STATUSES

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            OPEN -> "Terbuka"
            SCHEDULED -> "Dijadwalkan"
            IN_PROGRESS -> "Sedang Berjalan"
            COMPLETED -> "Selesai"
            UNREACHABLE -> "Tidak Dapat Dihubungi"
            DECLINED -> "Ditolak Peserta / Keluarga"
            CANCELLED -> "Dibatalkan"
            else -> status ?: "Terbuka"
        }
    }

    object FollowUpPriority {
        const val NORMAL = "NORMAL"
        const val PRIORITAS = "PRIORITAS"
        const val SEGERA = "SEGERA"

        val ALL_PRIORITIES: List<String> = listOf(NORMAL, PRIORITAS, SEGERA)

        fun isValid(priority: String?): Boolean = priority != null && priority.trim().uppercase() in ALL_PRIORITIES

        fun displayLabel(priority: String?): String = when (priority?.trim()?.uppercase()) {
            NORMAL -> "Normal"
            PRIORITAS -> "Prioritas"
            SEGERA -> "Segera"
            else -> priority ?: "Normal"
        }
    }

    object FollowUpActivityType {
        const val POSYANDU_MONITORING = "POSYANDU_MONITORING"
        const val NAKES_RECHECK = "NAKES_RECHECK"
        const val COUNSELING = "COUNSELING"
        const val HOME_VISIT = "HOME_VISIT"
        const val REFERRAL = "REFERRAL"
        const val ADMINISTRATIVE = "ADMINISTRATIVE"
        const val OTHER = "OTHER"

        val ALL_TYPES: List<String> = listOf(
            POSYANDU_MONITORING,
            NAKES_RECHECK,
            COUNSELING,
            HOME_VISIT,
            REFERRAL,
            ADMINISTRATIVE,
            OTHER,
        )

        fun isValid(type: String?): Boolean = type != null && type.trim().uppercase() in ALL_TYPES

        fun displayLabel(type: String?): String = when (type?.trim()?.uppercase()) {
            POSYANDU_MONITORING -> "Pemantauan Ulang di Posyandu"
            NAKES_RECHECK -> "Pemeriksaan Ulang Tenaga Kesehatan"
            COUNSELING -> "Konseling Lanjutan"
            HOME_VISIT -> "Kunjungan Rumah"
            REFERRAL -> "Rujukan Fasilitas Kesehatan"
            ADMINISTRATIVE -> "Tindak Lanjut Administratif"
            OTHER -> "Kegiatan Lainnya"
            else -> type ?: "-"
        }
    }

    object FollowUpHistoryAction {
        const val CREATED = "CREATED"
        const val EDITED = "EDITED"
        const val PRIORITY_CHANGED = "PRIORITY_CHANGED"
        const val ASSIGNED = "ASSIGNED"
        const val HOME_VISIT_RECORDED = "HOME_VISIT_RECORDED"
        const val STATUS_CHANGED = "STATUS_CHANGED"
        const val COMPLETED = "COMPLETED"
        const val CANCELLED = "CANCELLED"
        const val REFERRAL_LINKED = "REFERRAL_LINKED"
    }

    object FollowUpReferralStatus {
        const val RECOMMENDED = "RECOMMENDED"
        const val ISSUED = "ISSUED"
        const val IN_PROGRESS = "IN_PROGRESS"
        const val COMPLETED = "COMPLETED"
        const val NOT_ATTENDED = "NOT_ATTENDED"
        const val CANCELLED = "CANCELLED"

        val ALL_STATUSES: List<String> = listOf(
            RECOMMENDED,
            ISSUED,
            IN_PROGRESS,
            COMPLETED,
            NOT_ATTENDED,
            CANCELLED,
        )

        val TERMINAL_STATUSES: Set<String> = setOf(
            COMPLETED,
            NOT_ATTENDED,
            CANCELLED,
        )

        fun isValid(status: String?): Boolean = status != null && status.trim().uppercase() in ALL_STATUSES

        fun isTerminal(status: String?): Boolean = status?.trim()?.uppercase() in TERMINAL_STATUSES

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            RECOMMENDED -> "Direkomendasikan"
            ISSUED -> "Diterbitkan / Disahkan"
            IN_PROGRESS -> "Sedang Berjalan"
            COMPLETED -> "Selesai"
            NOT_ATTENDED -> "Tidak Hadir / Belum Terlaksana"
            CANCELLED -> "Dibatalkan"
            else -> status ?: "Direkomendasikan"
        }
    }

    object ConflictType {
        const val VERSION_CONFLICT = "VERSION_CONFLICT"
        const val FIELD_CONFLICT = "FIELD_CONFLICT"
        const val DELETE_UPDATE_CONFLICT = "DELETE_UPDATE_CONFLICT"
        const val UPDATE_DELETE_CONFLICT = "UPDATE_DELETE_CONFLICT"
        const val DOMAIN_RULE_CONFLICT = "DOMAIN_RULE_CONFLICT"
        const val PERMISSION_CONFLICT = "PERMISSION_CONFLICT"
        const val HISTORICAL_DATA_CONFLICT = "HISTORICAL_DATA_CONFLICT"
        const val DEPENDENCY_CONFLICT = "DEPENDENCY_CONFLICT"

        val ALL_TYPES: List<String> = listOf(
            VERSION_CONFLICT,
            FIELD_CONFLICT,
            DELETE_UPDATE_CONFLICT,
            UPDATE_DELETE_CONFLICT,
            DOMAIN_RULE_CONFLICT,
            PERMISSION_CONFLICT,
            HISTORICAL_DATA_CONFLICT,
            DEPENDENCY_CONFLICT,
        )

        fun isValid(type: String?): Boolean = type != null && type.trim().uppercase() in ALL_TYPES

        fun displayLabel(type: String?): String = when (type?.trim()?.uppercase()) {
            VERSION_CONFLICT -> "Konflik Versi Data"
            FIELD_CONFLICT -> "Konflik Kolom Berbeda"
            DELETE_UPDATE_CONFLICT -> "Konflik Arsip vs Ubah"
            UPDATE_DELETE_CONFLICT -> "Data Sudah Diarsipkan di Host"
            DOMAIN_RULE_CONFLICT -> "Benturan Aturan Posyandu"
            PERMISSION_CONFLICT -> "Izin Akses Tidak Memenuhi"
            HISTORICAL_DATA_CONFLICT -> "Data Klinis / Riwayat Terkunci"
            DEPENDENCY_CONFLICT -> "Data Induk Tidak Tersedia"
            else -> type ?: "Konflik Sinkronisasi"
        }
    }

    object ConflictStatus {
        const val OPEN = "OPEN"
        const val UNDER_REVIEW = "UNDER_REVIEW"
        const val AUTO_MERGED = "AUTO_MERGED"
        const val RESOLVED = "RESOLVED"
        const val DEFERRED = "DEFERRED"
        const val REJECTED = "REJECTED"

        val ALL_STATUSES: List<String> = listOf(
            OPEN,
            UNDER_REVIEW,
            AUTO_MERGED,
            RESOLVED,
            DEFERRED,
            REJECTED,
        )

        val UNRESOLVED_STATUSES: Set<String> = setOf(OPEN, UNDER_REVIEW, DEFERRED)
        val TERMINAL_STATUSES: Set<String> = setOf(AUTO_MERGED, RESOLVED, REJECTED)

        fun isValid(status: String?): Boolean = status != null && status.trim().uppercase() in ALL_STATUSES

        fun isUnresolved(status: String?): Boolean = status?.trim()?.uppercase() in UNRESOLVED_STATUSES

        fun isTerminal(status: String?): Boolean = status?.trim()?.uppercase() in TERMINAL_STATUSES

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            OPEN -> "Menunggu Keputusan"
            UNDER_REVIEW -> "Sedang Ditinjau"
            AUTO_MERGED -> "Digabung Otomatis Aman"
            RESOLVED -> "Selesai Diselesaikan"
            DEFERRED -> "Ditunda Tinjauannya"
            REJECTED -> "Mutasi Ditolak"
            else -> status ?: "Menunggu Keputusan"
        }
    }

    object ConflictResolutionStrategy {
        const val AUTO_MERGE_SAFE = "AUTO_MERGE_SAFE"
        const val MANUAL_RESOLUTION = "MANUAL_RESOLUTION"
        const val ACCEPT_HOST_VERSION = "ACCEPT_HOST_VERSION"
        const val ACCEPT_CLIENT_CHANGE = "ACCEPT_CLIENT_CHANGE"
        const val CREATE_CORRECTION = "CREATE_CORRECTION"
        const val REJECT_MUTATION = "REJECT_MUTATION"
        const val DEFER_RESOLUTION = "DEFER_RESOLUTION"

        val ALL_STRATEGIES: List<String> = listOf(
            AUTO_MERGE_SAFE,
            MANUAL_RESOLUTION,
            ACCEPT_HOST_VERSION,
            ACCEPT_CLIENT_CHANGE,
            CREATE_CORRECTION,
            REJECT_MUTATION,
            DEFER_RESOLUTION,
        )

        fun isValid(strategy: String?): Boolean =
            strategy != null && strategy.trim().uppercase() in ALL_STRATEGIES

        fun displayLabel(strategy: String?): String = when (strategy?.trim()?.uppercase()) {
            AUTO_MERGE_SAFE -> "Gabung Otomatis Aman"
            MANUAL_RESOLUTION -> "Pilih Nilai per Kolom"
            ACCEPT_HOST_VERSION -> "Pertahankan Data Host"
            ACCEPT_CLIENT_CHANGE -> "Gunakan Perubahan Client"
            CREATE_CORRECTION -> "Buat Catatan Koreksi Resmi"
            REJECT_MUTATION -> "Tolak Perubahan Offline"
            DEFER_RESOLUTION -> "Tunda Penyelesaian"
            else -> strategy ?: "-"
        }
    }

    object ConflictFieldStatus {
        const val HOST_ONLY = "HOST_ONLY"
        const val CLIENT_ONLY = "CLIENT_ONLY"
        const val SAME = "SAME"
        const val CONFLICTING = "CONFLICTING"
        const val AUTO_MERGED = "AUTO_MERGED"
        const val CHOSEN_HOST = "CHOSEN_HOST"
        const val CHOSEN_CLIENT = "CHOSEN_CLIENT"
        const val MANUAL_VALUE = "MANUAL_VALUE"

        fun displayLabel(status: String?): String = when (status?.trim()?.uppercase()) {
            HOST_ONLY -> "Hanya Diubah di Host"
            CLIENT_ONLY -> "Hanya Diubah di Client"
            SAME -> "Nilai Sama"
            CONFLICTING -> "Berbeda di Host & Client"
            AUTO_MERGED -> "Digabung Otomatis"
            CHOSEN_HOST -> "Memilih Nilai Host"
            CHOSEN_CLIENT -> "Memilih Nilai Client"
            MANUAL_VALUE -> "Diisi Nilai Manual"
            else -> status ?: "-"
        }
    }

    object ConflictSeverity {
        const val INFO = "INFO"
        const val MEDIUM = "MEDIUM"
        const val HIGH = "HIGH"
        const val CRITICAL = "CRITICAL"
    }

    const val BACKUP_FILE_EXTENSION = "posmawar"
    const val BACKUP_FORMAT_VERSION = 1
}
