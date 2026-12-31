package com.example.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.ui.graphics.vector.ImageVector

object PosMawarRoutes {
    const val ROUTE_SPLASH = "splash"
    const val ROUTE_DASHBOARD = "dashboard"
    const val ROUTE_KETUA_HUB = "ketua_hub"
    const val ROUTE_KETUA_REPORTS = "ketua_reports"
    const val ROUTE_KETUA_ACCOUNT_SETTINGS = "ketua_account_settings"
    const val ROUTE_KADER_HUB = "kader_hub"
    const val ROUTE_POSYANDU_IDENTITY_EDIT = "posyandu_identity_edit"
    const val ROUTE_PARTICIPANTS = "participants"
    const val ROUTE_FAMILIES = "families"
    const val ROUTE_MODE_SELECTION = "mode_selection"
    const val ROUTE_POSYANDU_INFO = "posyandu_info"
    const val ROUTE_MODULE_PREVIEW = "module_preview/{menuId}"
    const val ROUTE_FAMILY_DETAIL = "family_detail/{familyId}"
    const val ROUTE_PARTICIPANT_DETAIL = "participant_detail/{participantId}"
    const val ROUTE_PARTICIPANT_FORM = "participant_form?participantId={participantId}&familyId={familyId}"
    const val ROUTE_QR_SCANNER = "qr_scanner"
    const val ROUTE_BULK_QR_EXPORT = "bulk_qr_export"
    const val ROUTE_DATA_MANAGEMENT = "data_management"
    const val ROUTE_HOST_SERVER = "host_server"
    const val ROUTE_HOST_PAIRING = "host_pairing"
    const val ROUTE_DEVICE_REQUESTS = "host_device_requests"
    const val ROUTE_CONNECTED_DEVICES = "host_connected_devices"
    const val ROUTE_CLIENT_PAIRING = "client_pairing"
    const val ROUTE_USER_LOGIN = "user_login"
    const val ROUTE_USER_PROFILE = "user_profile"
    const val ROUTE_USER_LIST = "user_list"
    const val ROUTE_USER_FORM = "user_form?userId={userId}"
    const val ROUTE_USER_DETAIL = "user_detail/{userId}"
    const val ROUTE_ROLE_MANAGEMENT = "role_management"
    const val ROUTE_USER_PERMISSION_OVERRIDE = "user_permissions/{userId}"
    const val ROUTE_USER_AUDIT_HISTORY = "user_audit_history"
    const val ROUTE_SESSION_LIST = "session_list"
    const val ROUTE_SESSION_FORM = "session_form?sessionId={sessionId}"
    const val ROUTE_SESSION_DETAIL = "session_detail/{sessionId}"
    const val ROUTE_SESSION_HISTORY = "session_history"
    const val ROUTE_VISIT_REGISTRATION = "visit_registration?sessionId={sessionId}"
    const val ROUTE_VISIT_LIST = "visit_list/{sessionId}"
    const val ROUTE_QUEUE = "queue?sessionId={sessionId}&stage={stage}"
    const val ROUTE_VISIT_DETAIL = "visit_detail/{visitId}"
    const val ROUTE_MEASUREMENT_FORM = "measurement_form/{visitId}?editMeasurementId={editMeasurementId}"
    const val ROUTE_MEASUREMENT_DETAIL = "measurement_detail/{measurementId}"
    const val ROUTE_MEASUREMENT_HISTORY = "measurement_history/{participantId}"
    const val ROUTE_EXAMINATION_FORM = "examination_form/{visitId}?editExaminationId={editExaminationId}"
    const val ROUTE_EXAMINATION_DETAIL = "examination_detail/{examinationId}"
    const val ROUTE_EXAMINATION_HISTORY = "examination_history/{participantId}"
    const val ROUTE_SERVICE_FORM = "service_form/{visitId}?editServiceId={editServiceId}"
    const val ROUTE_SERVICE_DETAIL = "service_detail/{serviceId}"
    const val ROUTE_SERVICE_HISTORY = "service_history/{participantId}"
    const val ROUTE_SERVICE_CATALOG = "service_catalog"
    const val ROUTE_SERVICE_SUMMARY = "service_summary/{sessionId}"
    const val ROUTE_FOLLOW_UP_DASHBOARD = "followup_dashboard"
    const val ROUTE_FOLLOW_UP_LIST =
        "followup_list?status={status}&priority={priority}&onlyOverdue={onlyOverdue}&onlyUnassigned={onlyUnassigned}"
    const val ROUTE_FOLLOW_UP_FORM =
        "followup_form?participantId={participantId}&visitId={visitId}&editFollowUpId={editFollowUpId}&sourceType={sourceType}&sourceRecordId={sourceRecordId}"
    const val ROUTE_FOLLOW_UP_DETAIL = "followup_detail/{followUpId}"
    const val ROUTE_REFERRAL_FORM =
        "referral_form?participantId={participantId}&followUpId={followUpId}&visitId={visitId}&sourceExaminationId={sourceExaminationId}&sourceServiceId={sourceServiceId}"
    const val ROUTE_REFERRAL_DETAIL = "referral_detail/{referralId}"
    const val ROUTE_FOLLOW_UP_HISTORY = "followup_history/{participantId}"
    const val ROUTE_VISIT_COMPLETION = "visit_completion/{visitId}"
    const val ROUTE_VISIT_SUMMARY = "visit_summary/{visitId}"
    const val ROUTE_SESSION_OPERATIONAL_SUMMARY = "session_operational_summary/{sessionId}"
    const val ROUTE_SESSION_CLOSING_REVIEW = "session_closing_review/{sessionId}"
    const val ROUTE_SYNC_STATUS = "sync_status"
    const val ROUTE_PENDING_MUTATIONS = "pending_mutations"
    const val ROUTE_MUTATION_DETAIL = "mutation_detail/{mutationId}"
    const val ROUTE_CONFLICT_LIST = "sync_conflicts"
    const val ROUTE_CONFLICT_DETAIL = "sync_conflict_detail/{conflictId}"

    fun modulePreviewRoute(menuIdArg: String): String = "module_preview/$menuIdArg"
    fun familyDetailRoute(familyId: String): String = "family_detail/$familyId"
    fun participantDetailRoute(participantId: String): String = "participant_detail/$participantId"
    fun participantFormRoute(participantId: String? = null, familyId: String? = null): String {
        val params = buildList {
            if (!participantId.isNullOrBlank()) add("participantId=$participantId")
            if (!familyId.isNullOrBlank()) add("familyId=$familyId")
        }
        return if (params.isEmpty()) "participant_form" else "participant_form?${params.joinToString("&")}"
    }
    fun userFormRoute(userId: String? = null): String {
        return if (userId.isNullOrBlank()) "user_form" else "user_form?userId=$userId"
    }
    fun userDetailRoute(userId: String): String = "user_detail/$userId"
    fun userPermissionOverrideRoute(userId: String): String = "user_permissions/$userId"
    fun sessionFormRoute(sessionId: String? = null): String {
        return if (sessionId.isNullOrBlank()) "session_form" else "session_form?sessionId=$sessionId"
    }
    fun sessionDetailRoute(sessionId: String): String = "session_detail/$sessionId"
    fun visitRegistrationRoute(sessionId: String? = null): String {
        return if (sessionId.isNullOrBlank()) "visit_registration" else "visit_registration?sessionId=$sessionId"
    }
    fun visitListRoute(sessionId: String): String = "visit_list/$sessionId"
    fun queueRoute(sessionId: String? = null, stage: String? = null): String {
        val params = buildList {
            if (!sessionId.isNullOrBlank()) add("sessionId=$sessionId")
            if (!stage.isNullOrBlank()) add("stage=$stage")
        }
        return if (params.isEmpty()) "queue" else "queue?${params.joinToString("&")}"
    }
    fun visitDetailRoute(visitId: String): String = "visit_detail/$visitId"
    fun measurementFormRoute(visitId: String, editMeasurementId: String? = null): String {
        return if (editMeasurementId.isNullOrBlank()) {
            "measurement_form/$visitId"
        } else {
            "measurement_form/$visitId?editMeasurementId=$editMeasurementId"
        }
    }
    fun measurementDetailRoute(measurementId: String): String = "measurement_detail/$measurementId"
    fun measurementHistoryRoute(participantId: String): String = "measurement_history/$participantId"
    fun examinationFormRoute(visitId: String, editExaminationId: String? = null): String {
        return if (editExaminationId.isNullOrBlank()) {
            "examination_form/$visitId"
        } else {
            "examination_form/$visitId?editExaminationId=$editExaminationId"
        }
    }
    fun examinationDetailRoute(examinationId: String): String = "examination_detail/$examinationId"
    fun examinationHistoryRoute(participantId: String): String = "examination_history/$participantId"
    fun serviceFormRoute(visitId: String, editServiceId: String? = null): String {
        return if (editServiceId.isNullOrBlank()) {
            "service_form/$visitId"
        } else {
            "service_form/$visitId?editServiceId=$editServiceId"
        }
    }
    fun serviceDetailRoute(serviceId: String): String = "service_detail/$serviceId"
    fun serviceHistoryRoute(participantId: String): String = "service_history/$participantId"
    fun serviceSummaryRoute(sessionId: String): String = "service_summary/$sessionId"

    fun followUpListRoute(
        status: String? = null,
        priority: String? = null,
        onlyOverdue: Boolean = false,
        onlyUnassigned: Boolean = false,
    ): String {
        val params = buildList {
            if (!status.isNullOrBlank()) add("status=$status")
            if (!priority.isNullOrBlank()) add("priority=$priority")
            if (onlyOverdue) add("onlyOverdue=true")
            if (onlyUnassigned) add("onlyUnassigned=true")
        }
        return if (params.isEmpty()) "followup_list" else "followup_list?${params.joinToString("&")}"
    }

    fun followUpFormRoute(
        participantId: String? = null,
        visitId: String? = null,
        editFollowUpId: String? = null,
        sourceType: String? = null,
        sourceRecordId: String? = null,
    ): String {
        val params = buildList {
            if (!participantId.isNullOrBlank()) add("participantId=$participantId")
            if (!visitId.isNullOrBlank()) add("visitId=$visitId")
            if (!editFollowUpId.isNullOrBlank()) add("editFollowUpId=$editFollowUpId")
            if (!sourceType.isNullOrBlank()) add("sourceType=$sourceType")
            if (!sourceRecordId.isNullOrBlank()) add("sourceRecordId=$sourceRecordId")
        }
        return if (params.isEmpty()) "followup_form" else "followup_form?${params.joinToString("&")}"
    }

    fun followUpDetailRoute(followUpId: String): String = "followup_detail/$followUpId"

    fun referralFormRoute(
        participantId: String? = null,
        followUpId: String? = null,
        visitId: String? = null,
        sourceExaminationId: String? = null,
        sourceServiceId: String? = null,
    ): String {
        val params = buildList {
            if (!participantId.isNullOrBlank()) add("participantId=$participantId")
            if (!followUpId.isNullOrBlank()) add("followUpId=$followUpId")
            if (!visitId.isNullOrBlank()) add("visitId=$visitId")
            if (!sourceExaminationId.isNullOrBlank()) add("sourceExaminationId=$sourceExaminationId")
            if (!sourceServiceId.isNullOrBlank()) add("sourceServiceId=$sourceServiceId")
        }
        return if (params.isEmpty()) "referral_form" else "referral_form?${params.joinToString("&")}"
    }

    fun referralDetailRoute(referralId: String): String = "referral_detail/$referralId"
    fun followUpHistoryRoute(participantId: String): String = "followup_history/$participantId"
    fun visitCompletionRoute(visitId: String): String = "visit_completion/$visitId"
    fun visitSummaryRoute(visitId: String): String = "visit_summary/$visitId"
    fun sessionOperationalSummaryRoute(sessionId: String): String = "session_operational_summary/$sessionId"
    fun sessionClosingReviewRoute(sessionId: String): String = "session_closing_review/$sessionId"
    fun mutationDetailRoute(mutationId: String): String = "mutation_detail/$mutationId"
    fun conflictDetailRoute(conflictId: String): String = "sync_conflict_detail/$conflictId"
}

enum class TopLevelDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    DASHBOARD(
        route = PosMawarRoutes.ROUTE_DASHBOARD,
        label = "Beranda",
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_dashboard",
    ),
    PARTICIPANTS(
        route = PosMawarRoutes.ROUTE_PARTICIPANTS,
        label = "Peserta",
        selectedIcon = Icons.Filled.Groups,
        unselectedIcon = Icons.Outlined.Groups,
        testTag = "nav_participants",
    ),
    FAMILIES(
        route = PosMawarRoutes.ROUTE_FAMILIES,
        label = "Keluarga",
        selectedIcon = Icons.Filled.FamilyRestroom,
        unselectedIcon = Icons.Outlined.FamilyRestroom,
        testTag = "nav_families",
    ),
    MODE_SELECTION(
        route = PosMawarRoutes.ROUTE_MODE_SELECTION,
        label = "Mode",
        selectedIcon = Icons.Filled.SwapHoriz,
        unselectedIcon = Icons.Outlined.SwapHoriz,
        testTag = "nav_mode_selection",
    ),
    POSYANDU_INFO(
        route = PosMawarRoutes.ROUTE_POSYANDU_INFO,
        label = "Info",
        selectedIcon = Icons.Filled.Info,
        unselectedIcon = Icons.Outlined.Info,
        testTag = "nav_posyandu_info",
    ),
}
