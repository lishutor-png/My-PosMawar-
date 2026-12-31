package com.example.ui.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.core.followup.FollowUpFilterQuery
import com.example.core.model.DeviceMode
import com.example.core.model.MenuId
import com.example.core.auth.KaderWorkModule
import com.example.core.auth.PosMawarPermission
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.PregnancyEntity
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.SyncStatusCompactPill
import com.example.ui.screens.ClientPairingScreen
import com.example.ui.screens.ConflictDetailScreen
import com.example.ui.screens.ConflictListScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DataManagementScreen
import com.example.ui.screens.ExaminationDetailScreen
import com.example.ui.screens.ExaminationFormScreen
import com.example.ui.screens.ExaminationHistoryScreen
import com.example.ui.screens.FamiliesScreen
import com.example.ui.screens.FamilyDetailScreen
import com.example.ui.screens.FollowUpDashboardScreen
import com.example.ui.screens.FollowUpDetailScreen
import com.example.ui.screens.FollowUpFormScreen
import com.example.ui.screens.FollowUpHistoryScreen
import com.example.ui.screens.FollowUpListScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.HostConnectedDevicesScreen
import com.example.ui.screens.HostDeviceRequestsScreen
import com.example.ui.screens.HostPairingQrScreen
import com.example.ui.screens.HostServerScreen
import com.example.ui.screens.KaderHubScreen
import com.example.ui.screens.KetuaAccountSettingsScreen
import com.example.ui.screens.KetuaHubScreen
import com.example.ui.screens.KetuaReportScreen
import com.example.ui.screens.MeasurementDetailScreen
import com.example.ui.screens.MeasurementFormScreen
import com.example.ui.screens.MeasurementHistoryScreen
import com.example.ui.screens.ModeSelectionScreen
import com.example.ui.screens.ModulePreviewScreen
import com.example.ui.screens.MutationDetailScreen
import com.example.ui.screens.ParticipantDetailScreen
import com.example.ui.screens.ParticipantFormScreen
import com.example.ui.screens.ParticipantQrScannerScreen
import com.example.ui.screens.BulkParticipantQrExportScreen
import com.example.ui.screens.ParticipantsScreen
import com.example.ui.screens.PendingMutationListScreen
import com.example.ui.screens.PosyanduIdentityEditScreen
import com.example.ui.screens.PosyanduInfoScreen
import com.example.ui.screens.ReferralDetailScreen
import com.example.ui.screens.ReferralFormScreen
import com.example.ui.screens.RoleManagementScreen
import com.example.ui.screens.ServiceCatalogScreen
import com.example.ui.screens.ServiceDetailScreen
import com.example.ui.screens.ServiceFormScreen
import com.example.ui.screens.ServiceHistoryScreen
import com.example.ui.screens.ServiceSummaryScreen
import com.example.ui.screens.SessionDetailScreen
import com.example.ui.screens.SessionClosingReviewScreen
import com.example.ui.screens.SessionFormScreen
import com.example.ui.screens.SessionHistoryScreen
import com.example.ui.screens.SessionListScreen
import com.example.ui.screens.SessionOperationalSummaryScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.SyncStatusScreen
import com.example.ui.screens.UserAuditHistoryScreen
import com.example.ui.screens.UserAuthLoginScreen
import com.example.ui.screens.UserDetailScreen
import com.example.ui.screens.UserFormScreen
import com.example.ui.screens.UserListScreen
import com.example.ui.screens.UserPermissionOverrideScreen
import com.example.ui.screens.UserProfileScreen
import com.example.ui.screens.QueueScreen
import com.example.ui.screens.VisitCompletionScreen
import com.example.ui.screens.VisitDetailScreen
import com.example.ui.screens.VisitListScreen
import com.example.ui.screens.VisitRegistrationScreen
import com.example.ui.screens.VisitSummaryScreen
import com.example.ui.viewmodel.ConflictResolutionViewModel
import com.example.ui.viewmodel.DataManagementViewModel
import com.example.ui.viewmodel.ExaminationViewModel
import com.example.ui.viewmodel.FollowUpViewModel
import com.example.ui.viewmodel.HostServerViewModel
import com.example.ui.viewmodel.KetuaReportViewModel
import com.example.ui.viewmodel.MeasurementViewModel
import com.example.ui.viewmodel.OperationalViewModel
import com.example.ui.viewmodel.PairingViewModel
import com.example.ui.viewmodel.ParticipantDirectoryViewModel
import com.example.ui.viewmodel.PosMawarViewModel
import com.example.ui.viewmodel.PosyanduSessionViewModel
import com.example.ui.viewmodel.ServiceViewModel
import com.example.ui.viewmodel.SyncStatusViewModel
import com.example.ui.viewmodel.UserAuthViewModel
import com.example.ui.viewmodel.VisitQueueViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosMawarApp(
    viewModel: PosMawarViewModel = viewModel(
        factory = PosMawarViewModel.provideFactory(LocalContext.current),
    ),
    directoryViewModel: ParticipantDirectoryViewModel = viewModel(
        factory = ParticipantDirectoryViewModel.provideFactory(LocalContext.current),
    ),
    dataManagementViewModel: DataManagementViewModel = viewModel(
        factory = DataManagementViewModel.provideFactory(LocalContext.current),
    ),
    hostServerViewModel: HostServerViewModel = viewModel(
        factory = HostServerViewModel.provideFactory(LocalContext.current),
    ),
    pairingViewModel: PairingViewModel = viewModel(
        factory = PairingViewModel.provideFactory(LocalContext.current),
    ),
    userAuthViewModel: UserAuthViewModel = viewModel(
        factory = UserAuthViewModel.provideFactory(LocalContext.current),
    ),
    sessionViewModel: PosyanduSessionViewModel = viewModel(
        factory = PosyanduSessionViewModel.provideFactory(LocalContext.current),
    ),
    visitQueueViewModel: VisitQueueViewModel = viewModel(
        factory = VisitQueueViewModel.provideFactory(LocalContext.current),
    ),
    measurementViewModel: MeasurementViewModel = viewModel(
        factory = MeasurementViewModel.provideFactory(LocalContext.current),
    ),
    examinationViewModel: ExaminationViewModel = viewModel(
        factory = ExaminationViewModel.provideFactory(LocalContext.current),
    ),
    serviceViewModel: ServiceViewModel = viewModel(
        factory = ServiceViewModel.provideFactory(LocalContext.current),
    ),
    followUpViewModel: FollowUpViewModel = viewModel(
        factory = FollowUpViewModel.provideFactory(LocalContext.current),
    ),
    operationalViewModel: OperationalViewModel = viewModel(
        factory = OperationalViewModel.provideFactory(LocalContext.current),
    ),
    syncStatusViewModel: SyncStatusViewModel = viewModel(
        factory = SyncStatusViewModel.provideFactory(LocalContext.current),
    ),
    conflictResolutionViewModel: ConflictResolutionViewModel = viewModel(
        factory = ConflictResolutionViewModel.provideFactory(LocalContext.current),
    ),
    ketuaReportViewModel: KetuaReportViewModel = viewModel(
        factory = KetuaReportViewModel.provideFactory(LocalContext.current),
    ),
) {
    val navController = rememberNavController()
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pairingUiState by pairingViewModel.uiState.collectAsStateWithLifecycle()
    val userAuthUiState by userAuthViewModel.uiState.collectAsStateWithLifecycle()
    val sessionUiState by sessionViewModel.uiState.collectAsStateWithLifecycle()
    val syncStatusSnapshot by syncStatusViewModel.syncStatus.collectAsStateWithLifecycle()
    val unresolvedConflictCount by conflictResolutionViewModel.unresolvedCount.collectAsStateWithLifecycle()
    val hostServerUiState by hostServerViewModel.uiState.collectAsStateWithLifecycle()
    val latestSuccessfulBackup by dataManagementViewModel.latestSuccessfulBackup.collectAsStateWithLifecycle()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    syncStatusViewModel.onAppResumed()
                    syncStatusViewModel.startPeriodicMonitoring()
                }
                Lifecycle.Event.ON_STOP -> {
                    syncStatusViewModel.stopPeriodicMonitoring()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            syncStatusViewModel.stopPeriodicMonitoring()
        }
    }

    val canCreateMeasurement = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.MEASUREMENTS_CREATE) == true
    val canViewMeasurement = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.MEASUREMENTS_VIEW) == true
    val canViewMeasurementHistory = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.MEASUREMENTS_VIEW_HISTORY) == true

    val canCreateExamination = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.EXAMINATIONS_CREATE) == true
    val canViewExamination = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.EXAMINATIONS_VIEW) == true
    val canEditExamination = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.EXAMINATIONS_EDIT) == true
    val canViewExaminationHistory = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.EXAMINATIONS_VIEW_HISTORY) == true

    val canCreateService = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.SERVICES_CREATE) == true
    val canViewService = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.SERVICES_VIEW) == true
    val canViewServiceHistory = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.SERVICES_VIEW_HISTORY) == true
    val canManageServiceCatalog = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.SERVICES_MANAGE_CATALOG) == true

    val canViewFollowUps = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.FOLLOWUPS_VIEW) == true
    val canCreateFollowUp = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.FOLLOWUPS_CREATE) == true
    val canViewFollowUpHistory = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.FOLLOWUPS_VIEW_HISTORY) == true
    val canViewReferrals = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.REFERRALS_VIEW) == true
    val canCreateReferral = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.REFERRALS_CREATE) == true

    val canCompleteVisit = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.VISITS_COMPLETE) == true
    val canViewVisitSummary = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.VISITS_VIEW_SUMMARY) == true
    val canViewOperationalSummary = userAuthUiState.activeSession?.hasPermission(PosMawarPermission.SESSIONS_VIEW_OPERATIONAL_SUMMARY) == true

    val appContext = LocalContext.current
    LaunchedEffect(uiState.selectedDeviceMode) {
        userAuthViewModel.syncDeviceMode(uiState.selectedDeviceMode)
        directoryViewModel.syncDeviceMode(uiState.selectedDeviceMode)
        if (uiState.selectedDeviceMode == DeviceMode.HOST) {
            hostServerViewModel.resumeServerIfWantedAfterRestart(appContext)
        }
    }

    LaunchedEffect(uiState.selectedDeviceMode, userAuthUiState.activeSession) {
        sessionViewModel.syncEnvironment(
            mode = uiState.selectedDeviceMode,
            userSession = userAuthUiState.activeSession,
        )
        visitQueueViewModel.syncEnvironment(
            mode = uiState.selectedDeviceMode,
            userSession = userAuthUiState.activeSession,
        )
        measurementViewModel.syncEnvironment(
            mode = uiState.selectedDeviceMode,
            userSession = userAuthUiState.activeSession,
        )
        examinationViewModel.syncEnvironment(
            mode = uiState.selectedDeviceMode,
            userSession = userAuthUiState.activeSession,
        )
        serviceViewModel.syncEnvironment(
            mode = uiState.selectedDeviceMode,
            userSession = userAuthUiState.activeSession,
        )
        followUpViewModel.syncEnvironment(
            mode = uiState.selectedDeviceMode,
            userSession = userAuthUiState.activeSession,
        )
        operationalViewModel.syncEnvironment(
            mode = uiState.selectedDeviceMode,
            userSession = userAuthUiState.activeSession,
        )
        syncStatusViewModel.syncEnvironment(
            mode = uiState.selectedDeviceMode,
            activeSession = userAuthUiState.activeSession,
        )
        conflictResolutionViewModel.syncEnvironment(
            mode = uiState.selectedDeviceMode,
            session = userAuthUiState.activeSession,
        )
    }

    // Tahap 9A: Halaman utama bersih tanpa TopAppBar, Bottom Navigation, ataupun Navigation Rail.
    val showChrome = false

    val navigateToTopLevel: (String) -> Unit = { route ->
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
            topBar = {
                if (showChrome) {
                    val topTitle = when (currentRoute) {
                        PosMawarRoutes.ROUTE_PARTICIPANTS -> "Peserta"
                        PosMawarRoutes.ROUTE_FAMILIES -> "Keluarga"
                        PosMawarRoutes.ROUTE_MODE_SELECTION -> "Mode Perangkat"
                        PosMawarRoutes.ROUTE_POSYANDU_INFO -> "Info Posyandu"
                        else -> "PosMawar"
                    }
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = topTitle,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = {
                                    directoryViewModel.clearQrScanMessage()
                                    navController.navigate(PosMawarRoutes.ROUTE_QR_SCANNER)
                                },
                                modifier = Modifier.testTag("topbar_qr_scan_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.QrCodeScanner,
                                    contentDescription = "Pindai QR Peserta",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                        actions = {
                            SyncStatusCompactPill(
                                syncStatus = syncStatusSnapshot,
                                onClick = {
                                    syncStatusViewModel.clearMessages()
                                    navController.navigate(PosMawarRoutes.ROUTE_SYNC_STATUS)
                                },
                                modifier = Modifier.padding(end = 6.dp),
                            )
                            PosMawarBadge(
                                text = "TAHAP 8A • AMAN",
                                tone = BadgeTone.PRIMARY,
                                modifier = Modifier.padding(end = 12.dp),
                            )
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                    )
                }
            },
            bottomBar = {
                if (showChrome && !useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp,
                    ) {
                        TopLevelDestination.entries.forEach { destination ->
                            val selected = navBackStackEntry?.destination?.hierarchy?.any {
                                it.route == destination.route
                            } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTopLevel(destination.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                        contentDescription = destination.label,
                                    )
                                },
                                label = { Text(destination.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = com.example.ui.theme.PosMawarThemeTokens.semantic.primaryText,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                                modifier = Modifier.testTag(destination.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (showChrome && useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets(0)),
                    ) {
                        TopLevelDestination.entries.forEach { destination ->
                            val selected = navBackStackEntry?.destination?.hierarchy?.any {
                                it.route == destination.route
                            } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTopLevel(destination.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                        contentDescription = destination.label,
                                    )
                                },
                                label = { Text(destination.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = com.example.ui.theme.PosMawarThemeTokens.semantic.primaryText,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                                modifier = Modifier.testTag(destination.testTag),
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = PosMawarRoutes.ROUTE_SPLASH,
                    modifier = Modifier.weight(1f),
                ) {
                    composable(PosMawarRoutes.ROUTE_SPLASH) {
                        SplashScreen(
                            onEnterApp = {
                                viewModel.completeSplash()
                                navController.navigate(PosMawarRoutes.ROUTE_DASHBOARD) {
                                    popUpTo(PosMawarRoutes.ROUTE_SPLASH) {
                                        inclusive = true
                                    }
                                    launchSingleTop = true
                                }
                            },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_DASHBOARD) {
                        HomeScreen(
                            onSelectKetua = {
                                viewModel.selectDeviceMode(DeviceMode.HOST)
                                val session = userAuthUiState.activeSession
                                if (session == null || userAuthUiState.isIdleLocked) {
                                    userAuthViewModel.clearMessages()
                                    navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN) {
                                        launchSingleTop = true
                                    }
                                } else {
                                    navController.navigate(PosMawarRoutes.ROUTE_KETUA_HUB) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onSelectKader = {
                                viewModel.selectDeviceMode(DeviceMode.CLIENT)
                                if (!pairingUiState.clientPairingState.isPaired) {
                                    navController.navigate(PosMawarRoutes.ROUTE_CLIENT_PAIRING) {
                                        launchSingleTop = true
                                    }
                                } else {
                                    userAuthViewModel.loadAllowedKaderRolesForTrustedDevice()
                                    navController.navigate(PosMawarRoutes.ROUTE_KADER_HUB) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_KETUA_HUB) {
                        KetuaHubScreen(
                            identityData = uiState.identityData,
                            authState = userAuthUiState,
                            hostServerStatus = uiState.hostServerStatus,
                            syncStatus = syncStatusSnapshot,
                            totalParticipants = uiState.totalDemoParticipants,
                            onBackToHome = { navController.popBackStack() },
                            onOpenLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onOpenProfile = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_PROFILE)
                            },
                            onOpenIdentityEdit = {
                                navController.navigate(PosMawarRoutes.ROUTE_POSYANDU_IDENTITY_EDIT)
                            },
                            onOpenPosyanduInfo = {
                                navController.navigate(PosMawarRoutes.ROUTE_POSYANDU_INFO)
                            },
                            onOpenFamilies = {
                                navController.navigate(PosMawarRoutes.ROUTE_FAMILIES)
                            },
                            onOpenAddParticipant = {
                                directoryViewModel.clearErrorMessage()
                                navController.navigate(PosMawarRoutes.participantFormRoute())
                            },
                            onOpenParticipants = {
                                navController.navigate(PosMawarRoutes.ROUTE_PARTICIPANTS)
                            },
                            onOpenQrScanner = {
                                directoryViewModel.clearQrScanMessage()
                                navController.navigate(PosMawarRoutes.ROUTE_QR_SCANNER)
                            },
                            onOpenDataManagement = {
                                navController.navigate(PosMawarRoutes.ROUTE_DATA_MANAGEMENT)
                            },
                            onOpenSessions = {
                                sessionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SESSION_LIST)
                            },
                            onOpenSessionHistory = {
                                sessionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SESSION_HISTORY)
                            },
                            onOpenQueue = {
                                visitQueueViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.queueRoute(
                                        sessionUiState.activeOpenSession?.session?.sessionId,
                                    ),
                                )
                            },
                            onOpenFollowUpDashboard = {
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_FOLLOW_UP_DASHBOARD)
                            },
                            onOpenServiceCatalog = {
                                navController.navigate(PosMawarRoutes.ROUTE_SERVICE_CATALOG)
                            },
                            onOpenHostServer = {
                                navController.navigate(PosMawarRoutes.ROUTE_HOST_SERVER)
                            },
                            onOpenHostPairing = {
                                navController.navigate(PosMawarRoutes.ROUTE_HOST_PAIRING)
                            },
                            onOpenDeviceRequests = {
                                navController.navigate(PosMawarRoutes.ROUTE_DEVICE_REQUESTS)
                            },
                            onOpenConnectedDevices = {
                                navController.navigate(PosMawarRoutes.ROUTE_CONNECTED_DEVICES)
                            },
                            onOpenSyncStatus = {
                                syncStatusViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SYNC_STATUS)
                            },
                            onOpenConflicts = {
                                navController.navigate(PosMawarRoutes.ROUTE_CONFLICT_LIST)
                            },
                            onOpenUsers = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LIST)
                            },
                            onOpenRoles = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_ROLE_MANAGEMENT)
                            },
                            onOpenAuditLogs = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_AUDIT_HISTORY)
                            },
                            onOpenReports = {
                                ketuaReportViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_KETUA_REPORTS)
                            },
                            onOpenAccountSettings = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_KETUA_ACCOUNT_SETTINGS)
                            },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_KETUA_ACCOUNT_SETTINGS) {
                        KetuaAccountSettingsScreen(
                            viewModel = userAuthViewModel,
                            onOpenLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_KETUA_REPORTS) {
                        val canViewReports = userAuthUiState.hasPermission(PosMawarPermission.REPORTS_VIEW) ||
                            userAuthUiState.hasPermission(PosMawarPermission.SESSIONS_VIEW_OPERATIONAL_SUMMARY) ||
                            userAuthUiState.hasPermission(PosMawarPermission.DATA_EXPORT)
                        val canExportReports = userAuthUiState.hasPermission(PosMawarPermission.DATA_EXPORT) ||
                            userAuthUiState.hasPermission(PosMawarPermission.REPORTS_VIEW)
                        KetuaReportScreen(
                            viewModel = ketuaReportViewModel,
                            identityData = uiState.identityData,
                            canViewReports = canViewReports,
                            canExportReports = canExportReports,
                            onOpenLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_KADER_HUB) {
                        KaderHubScreen(
                            identityData = uiState.identityData,
                            pairingState = pairingUiState.clientPairingState,
                            authState = userAuthUiState,
                            syncStatus = syncStatusSnapshot,
                            onBackToHome = { navController.popBackStack() },
                            onOpenClientPairing = {
                                navController.navigate(PosMawarRoutes.ROUTE_CLIENT_PAIRING)
                            },
                            onOpenLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onOpenProfile = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_PROFILE)
                            },
                            onOpenVisitRegistration = {
                                visitQueueViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.visitRegistrationRoute(
                                        sessionUiState.activeOpenSession?.session?.sessionId,
                                    ),
                                )
                            },
                            onOpenQrScanner = {
                                directoryViewModel.clearQrScanMessage()
                                navController.navigate(PosMawarRoutes.ROUTE_QR_SCANNER)
                            },
                            onOpenParticipants = {
                                navController.navigate(PosMawarRoutes.ROUTE_PARTICIPANTS)
                            },
                            onOpenFamilies = {
                                navController.navigate(PosMawarRoutes.ROUTE_FAMILIES)
                            },
                            onOpenQueue = {
                                visitQueueViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.queueRoute(
                                        sessionUiState.activeOpenSession?.session?.sessionId,
                                    ),
                                )
                            },
                            onOpenFollowUpDashboard = {
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_FOLLOW_UP_DASHBOARD)
                            },
                            onOpenServiceCatalog = {
                                navController.navigate(PosMawarRoutes.ROUTE_SERVICE_CATALOG)
                            },
                            onOpenSyncStatus = {
                                syncStatusViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SYNC_STATUS)
                            },
                            onOpenPendingMutations = {
                                syncStatusViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_PENDING_MUTATIONS)
                            },
                            onOpenConflicts = {
                                navController.navigate(PosMawarRoutes.ROUTE_CONFLICT_LIST)
                            },
                            onRefreshRoles = {
                                userAuthViewModel.loadAllowedKaderRolesForTrustedDevice()
                            },
                            onSelectRoleModule = { moduleKey ->
                                userAuthViewModel.selectKaderRoleModule(moduleKey) { snapshot ->
                                    sessionViewModel.syncEnvironment(
                                        mode = uiState.selectedDeviceMode,
                                        userSession = snapshot,
                                    )
                                    val activeSessionId = sessionUiState.activeOpenSession?.session?.sessionId
                                    when (KaderWorkModule.fromKey(moduleKey)) {
                                        KaderWorkModule.PENDAFTARAN -> {
                                            visitQueueViewModel.clearMessages()
                                            navController.navigate(
                                                PosMawarRoutes.visitRegistrationRoute(activeSessionId),
                                            )
                                        }
                                        KaderWorkModule.PENGUKURAN -> {
                                            visitQueueViewModel.clearMessages()
                                            navController.navigate(
                                                PosMawarRoutes.queueRoute(
                                                    sessionId = activeSessionId,
                                                    stage = DatabaseConstants.VisitStage.MEASUREMENT,
                                                ),
                                            )
                                        }
                                        KaderWorkModule.PEMERIKSAAN -> {
                                            visitQueueViewModel.clearMessages()
                                            navController.navigate(
                                                PosMawarRoutes.queueRoute(
                                                    sessionId = activeSessionId,
                                                    stage = DatabaseConstants.VisitStage.EXAMINATION,
                                                ),
                                            )
                                        }
                                        KaderWorkModule.PELAYANAN -> {
                                            visitQueueViewModel.clearMessages()
                                            navController.navigate(
                                                PosMawarRoutes.queueRoute(
                                                    sessionId = activeSessionId,
                                                    stage = DatabaseConstants.VisitStage.SERVICE,
                                                ),
                                            )
                                        }
                                        KaderWorkModule.TINDAK_LANJUT -> {
                                            followUpViewModel.clearMessages()
                                            navController.navigate(PosMawarRoutes.ROUTE_FOLLOW_UP_DASHBOARD)
                                        }
                                        null -> Unit
                                    }
                                }
                            },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_POSYANDU_IDENTITY_EDIT) {
                        val canEditIdentity = userAuthUiState.hasPermission(PosMawarPermission.SESSIONS_MANAGE) ||
                            userAuthUiState.hasPermission(PosMawarPermission.USERS_MANAGE) ||
                            userAuthUiState.hasPermission(PosMawarPermission.ROLES_MANAGE)
                        PosyanduIdentityEditScreen(
                            identityData = uiState.identityData,
                            canEdit = canEditIdentity,
                            onSave = { updated -> viewModel.savePosyanduIdentity(updated) },
                            onOpenInfo = { navController.navigate(PosMawarRoutes.ROUTE_POSYANDU_INFO) },
                            onOpenLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_PARTICIPANTS) {
                        val participants by directoryViewModel.filteredParticipants.collectAsStateWithLifecycle()
                        val families by directoryViewModel.activeFamilies.collectAsStateWithLifecycle()
                        val query by directoryViewModel.searchQuery.collectAsStateWithLifecycle()
                        val categoryFilter by directoryViewModel.selectedCategoryFilter.collectAsStateWithLifecycle()
                        val showArchived by directoryViewModel.showArchived.collectAsStateWithLifecycle()

                        ParticipantsScreen(
                            participants = participants,
                            families = families,
                            searchQuery = query,
                            selectedCategory = categoryFilter,
                            showArchived = showArchived,
                            deviceMode = uiState.selectedDeviceMode,
                            onSearchChange = directoryViewModel::updateSearchQuery,
                            onSelectCategory = directoryViewModel::selectCategoryFilter,
                            onToggleArchived = directoryViewModel::toggleShowArchived,
                            onOpenQrScanner = {
                                directoryViewModel.clearQrScanMessage()
                                navController.navigate(PosMawarRoutes.ROUTE_QR_SCANNER)
                            },
                            onOpenFamilies = {
                                navController.navigate(PosMawarRoutes.ROUTE_FAMILIES)
                            },
                            onAddParticipant = {
                                directoryViewModel.clearErrorMessage()
                                navController.navigate(PosMawarRoutes.participantFormRoute())
                            },
                            onOpenParticipantDetail = { participantId ->
                                navController.navigate(PosMawarRoutes.participantDetailRoute(participantId))
                            },
                            onOpenBulkQrExport = {
                                directoryViewModel.refreshBulkQrMap()
                                navController.navigate(PosMawarRoutes.ROUTE_BULK_QR_EXPORT)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_BULK_QR_EXPORT) {
                        BulkParticipantQrExportScreen(
                            viewModel = directoryViewModel,
                            deviceMode = uiState.selectedDeviceMode,
                            posyanduName = uiState.identityData.namaPosyandu.ifBlank { "PosMawar" },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_FAMILIES) {
                        val families by directoryViewModel.filteredFamilies.collectAsStateWithLifecycle()
                        val query by directoryViewModel.familySearchQuery.collectAsStateWithLifecycle()
                        val errorMessage by directoryViewModel.errorMessage.collectAsStateWithLifecycle()

                        FamiliesScreen(
                            families = families,
                            searchQuery = query,
                            errorMessage = errorMessage,
                            onSearchChange = directoryViewModel::updateFamilySearchQuery,
                            onClearError = directoryViewModel::clearErrorMessage,
                            onSaveFamily = { editingId, head, addr, kk, rt, rw, village ->
                                directoryViewModel.saveFamily(
                                    editingFamilyId = editingId,
                                    headOfFamilyName = head,
                                    address = addr,
                                    familyCardNumber = kk,
                                    rt = rt,
                                    rw = rw,
                                    village = village,
                                    onSaved = { saved ->
                                        navController.navigate(PosMawarRoutes.familyDetailRoute(saved.familyId))
                                    },
                                )
                            },
                            onOpenFamilyDetail = { familyId ->
                                navController.navigate(PosMawarRoutes.familyDetailRoute(familyId))
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_FAMILY_DETAIL,
                        arguments = listOf(navArgument("familyId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val familyId = backStackEntry.arguments?.getString("familyId").orEmpty()
                        val familyDetail by directoryViewModel.observeFamilyDetail(familyId)
                            .collectAsStateWithLifecycle(initialValue = null)

                        FamilyDetailScreen(
                            familyDetail = familyDetail,
                            onBack = { navController.popBackStack() },
                            onUpdateFamily = { id, head, addr, kk, rt, rw, village ->
                                directoryViewModel.saveFamily(
                                    editingFamilyId = id,
                                    headOfFamilyName = head,
                                    address = addr,
                                    familyCardNumber = kk,
                                    rt = rt,
                                    rw = rw,
                                    village = village,
                                    onSaved = {},
                                )
                            },
                            onAddMember = { fid ->
                                directoryViewModel.clearErrorMessage()
                                navController.navigate(PosMawarRoutes.participantFormRoute(familyId = fid))
                            },
                            onOpenParticipant = { participantId ->
                                navController.navigate(PosMawarRoutes.participantDetailRoute(participantId))
                            },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_PARTICIPANT_FORM,
                        arguments = listOf(
                            navArgument("participantId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("familyId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { backStackEntry ->
                        val editingId = backStackEntry.arguments?.getString("participantId")
                        val initialFamilyId = backStackEntry.arguments?.getString("familyId")
                        val families by directoryViewModel.activeFamilies.collectAsStateWithLifecycle()
                        val errorMessage by directoryViewModel.errorMessage.collectAsStateWithLifecycle()

                        val editingParticipant by produceState<ParticipantEntity?>(
                            initialValue = null,
                            key1 = editingId,
                        ) {
                            value = if (editingId != null) {
                                directoryViewModel.loadParticipantForEdit(editingId)
                            } else {
                                null
                            }
                        }

                        val initialPhone by produceState(initialValue = "", key1 = editingId) {
                            value = if (editingId != null) {
                                directoryViewModel.loadPrimaryContactForParticipant(editingId)
                            } else {
                                ""
                            }
                        }

                        val initialPregnancy by produceState<PregnancyEntity?>(
                            initialValue = null,
                            key1 = editingId,
                        ) {
                            value = if (editingId != null) {
                                directoryViewModel.loadActivePregnancyForEdit(editingId)
                            } else {
                                null
                            }
                        }

                        ParticipantFormScreen(
                            editingParticipant = editingParticipant,
                            initialPrimaryPhone = initialPhone,
                            initialFamilyId = initialFamilyId,
                            families = families,
                            errorMessage = errorMessage,
                            onClearError = directoryViewModel::clearErrorMessage,
                            onSave = { name, birthDate, gender, category, familyId, address, phone, guardian, guardianRel, nik, note, catReason, unknownBirthDate, pregnancyInput ->
                                directoryViewModel.saveParticipant(
                                    editingParticipantId = editingId,
                                    fullName = name,
                                    birthDate = birthDate,
                                    gender = gender,
                                    category = category,
                                    familyId = familyId,
                                    address = address,
                                    phoneNumber = phone,
                                    guardianName = guardian,
                                    guardianRelationship = guardianRel,
                                    nik = nik,
                                    registrationNote = note,
                                    categoryChangeReason = catReason,
                                    unknownBirthDate = unknownBirthDate,
                                    pregnancyInput = pregnancyInput,
                                    onSaved = { saved ->
                                        navController.popBackStack()
                                        if (editingId == null) {
                                            navController.navigate(
                                                PosMawarRoutes.participantDetailRoute(saved.participantId),
                                            )
                                        }
                                    },
                                )
                            },
                            onBack = { navController.popBackStack() },
                            initialPregnancy = initialPregnancy,
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_PARTICIPANT_DETAIL,
                        arguments = listOf(navArgument("participantId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val participantId = backStackEntry.arguments?.getString("participantId").orEmpty()
                        val profileBundle by directoryViewModel.observeParticipantProfile(participantId)
                            .collectAsStateWithLifecycle(initialValue = null)

                        ParticipantDetailScreen(
                            bundle = profileBundle,
                            posyanduIdentity = uiState.identityData,
                            onBack = { navController.popBackStack() },
                            onEditParticipant = { pid ->
                                directoryViewModel.clearErrorMessage()
                                navController.navigate(PosMawarRoutes.participantFormRoute(participantId = pid))
                            },
                            onOpenFamilyDetail = { fid ->
                                navController.navigate(PosMawarRoutes.familyDetailRoute(fid))
                            },
                            onChangeCategory = directoryViewModel::changeParticipantCategory,
                            onIssueOrReplaceQr = directoryViewModel::issueOrReplaceQr,
                            onRevokeQr = directoryViewModel::revokeQr,
                            onArchiveParticipant = directoryViewModel::archiveParticipant,
                            onRestoreParticipant = directoryViewModel::restoreParticipant,
                            onOpenMeasurementHistory = { pid ->
                                measurementViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.measurementHistoryRoute(pid))
                            },
                            onOpenExaminationHistory = { pid ->
                                examinationViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.examinationHistoryRoute(pid))
                            },
                            onOpenServiceHistory = if (canViewServiceHistory) {
                                { pid ->
                                    serviceViewModel.clearMessages()
                                    navController.navigate(PosMawarRoutes.serviceHistoryRoute(pid))
                                }
                            } else null,
                            onOpenFollowUpHistory = if (canViewFollowUps || canViewFollowUpHistory) {
                                { pid ->
                                    followUpViewModel.clearMessages()
                                    navController.navigate(PosMawarRoutes.followUpHistoryRoute(pid))
                                }
                            } else null,
                            onCreateFollowUp = if (canCreateFollowUp) {
                                { pid ->
                                    followUpViewModel.clearMessages()
                                    navController.navigate(PosMawarRoutes.followUpFormRoute(participantId = pid))
                                }
                            } else null,
                            onCreateReferral = if (canCreateReferral) {
                                { pid ->
                                    followUpViewModel.clearMessages()
                                    navController.navigate(PosMawarRoutes.referralFormRoute(participantId = pid))
                                }
                            } else null,
                            onOpenFollowUpDetail = if (canViewFollowUps) {
                                { fid ->
                                    followUpViewModel.clearMessages()
                                    navController.navigate(PosMawarRoutes.followUpDetailRoute(fid))
                                }
                            } else null,
                            onOpenReferralDetail = if (canViewReferrals) {
                                { rid ->
                                    followUpViewModel.clearMessages()
                                    navController.navigate(PosMawarRoutes.referralDetailRoute(rid))
                                }
                            } else null,
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_QR_SCANNER) {
                        val scanMessage by directoryViewModel.qrScanMessage.collectAsStateWithLifecycle()

                        ParticipantQrScannerScreen(
                            scanMessage = scanMessage,
                            onScanPayload = { payload ->
                                directoryViewModel.lookupQrPayload(payload) { matchedParticipantId ->
                                    navController.popBackStack()
                                    navController.navigate(
                                        PosMawarRoutes.participantDetailRoute(matchedParticipantId),
                                    )
                                }
                            },
                            onClearMessage = directoryViewModel::clearQrScanMessage,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_MODE_SELECTION) {
                        ModeSelectionScreen(
                            selectedMode = uiState.selectedDeviceMode,
                            hostServerStatus = uiState.hostServerStatus,
                            clientPairingState = pairingUiState.clientPairingState,
                            onSelectMode = viewModel::selectDeviceMode,
                            onOpenHostServer = {
                                navController.navigate(PosMawarRoutes.ROUTE_HOST_SERVER)
                            },
                            onOpenClientPairing = {
                                navController.navigate(PosMawarRoutes.ROUTE_CLIENT_PAIRING)
                            },
                            syncStatus = syncStatusSnapshot,
                            onCheckSyncConnection = { syncStatusViewModel.checkConnectivityNow("MODE_SELECTION") },
                            onOpenSyncStatus = {
                                syncStatusViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SYNC_STATUS)
                            },
                            onOpenPendingMutations = {
                                syncStatusViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_PENDING_MUTATIONS)
                            },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_POSYANDU_INFO) {
                        PosyanduInfoScreen(
                            profile = uiState.profile,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_DATA_MANAGEMENT) {
                        DataManagementScreen(
                            viewModel = dataManagementViewModel,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_HOST_SERVER) {
                        HostServerScreen(
                            viewModel = hostServerViewModel,
                            selectedDeviceMode = uiState.selectedDeviceMode,
                            pendingPairingCount = pairingUiState.pendingRequests.size,
                            activeConnectedCount = pairingUiState.activeClientCount,
                            activeUserSession = userAuthUiState.activeSession,
                            userCount = userAuthUiState.users.size,
                            activeOpenSessionTitle = sessionUiState.activeOpenSession?.session?.title,
                            onSelectHostMode = { viewModel.selectDeviceMode(com.example.core.model.DeviceMode.HOST) },
                            onOpenHostPairingQr = { navController.navigate(PosMawarRoutes.ROUTE_HOST_PAIRING) },
                            onOpenDeviceRequests = { navController.navigate(PosMawarRoutes.ROUTE_DEVICE_REQUESTS) },
                            onOpenConnectedDevices = { navController.navigate(PosMawarRoutes.ROUTE_CONNECTED_DEVICES) },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                if (userAuthUiState.activeSession != null) {
                                    navController.navigate(PosMawarRoutes.ROUTE_USER_PROFILE)
                                } else {
                                    navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                                }
                            },
                            onOpenUserManagement = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LIST)
                            },
                            onOpenRoleManagement = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_ROLE_MANAGEMENT)
                            },
                            onOpenUserAuditHistory = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_AUDIT_HISTORY)
                            },
                            onOpenSessions = {
                                sessionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SESSION_LIST)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_HOST_PAIRING) {
                        HostPairingQrScreen(
                            viewModel = pairingViewModel,
                            onOpenHostServer = { navController.navigate(PosMawarRoutes.ROUTE_HOST_SERVER) },
                            onOpenDeviceRequests = { navController.navigate(PosMawarRoutes.ROUTE_DEVICE_REQUESTS) },
                            onOpenConnectedDevices = { navController.navigate(PosMawarRoutes.ROUTE_CONNECTED_DEVICES) },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_DEVICE_REQUESTS) {
                        HostDeviceRequestsScreen(
                            viewModel = pairingViewModel,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_CONNECTED_DEVICES) {
                        HostConnectedDevicesScreen(
                            viewModel = pairingViewModel,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_CLIENT_PAIRING) {
                        ClientPairingScreen(
                            viewModel = pairingViewModel,
                            activeUserSession = userAuthUiState.activeSession,
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onOpenUserProfile = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_PROFILE)
                            },
                            onOpenSessions = {
                                sessionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SESSION_LIST)
                            },
                            onOpenQueues = {
                                visitQueueViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.queueRoute(
                                        sessionUiState.activeOpenSession?.session?.sessionId,
                                    ),
                                )
                            },
                            syncStatus = syncStatusSnapshot,
                            onCheckSyncConnection = { syncStatusViewModel.checkConnectivityNow("CLIENT_PAIRING") },
                            onOpenSyncStatus = {
                                syncStatusViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SYNC_STATUS)
                            },
                            onOpenPendingMutations = {
                                syncStatusViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_PENDING_MUTATIONS)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_USER_LOGIN) {
                        UserAuthLoginScreen(
                            viewModel = userAuthViewModel,
                            onOpenProfile = {
                                navController.popBackStack()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_PROFILE)
                            },
                            onBack = { navController.popBackStack() },
                            onAuthenticatedReady = {
                                navController.navigate(PosMawarRoutes.ROUTE_KETUA_HUB) {
                                    popUpTo(PosMawarRoutes.ROUTE_USER_LOGIN) {
                                        inclusive = true
                                    }
                                    launchSingleTop = true
                                }
                            },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_USER_PROFILE) {
                        UserProfileScreen(
                            viewModel = userAuthViewModel,
                            onOpenLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_USER_LIST) {
                        UserListScreen(
                            viewModel = userAuthViewModel,
                            onAddUser = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.userFormRoute())
                            },
                            onOpenUserDetail = { uid ->
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.userDetailRoute(uid))
                            },
                            onOpenRoles = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_ROLE_MANAGEMENT)
                            },
                            onOpenAuditLogs = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_AUDIT_HISTORY)
                            },
                            onOpenLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_USER_FORM,
                        arguments = listOf(
                            navArgument("userId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { backStackEntry ->
                        val editingUserId = backStackEntry.arguments?.getString("userId")
                        UserFormScreen(
                            viewModel = userAuthViewModel,
                            editingUserId = editingUserId,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_USER_DETAIL,
                        arguments = listOf(navArgument("userId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val uid = backStackEntry.arguments?.getString("userId").orEmpty()
                        UserDetailScreen(
                            viewModel = userAuthViewModel,
                            userId = uid,
                            onEditUser = { targetId ->
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.userFormRoute(targetId))
                            },
                            onOpenPermissionOverrides = { targetId ->
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.userPermissionOverrideRoute(targetId))
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_ROLE_MANAGEMENT) {
                        RoleManagementScreen(
                            viewModel = userAuthViewModel,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_USER_PERMISSION_OVERRIDE,
                        arguments = listOf(navArgument("userId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val uid = backStackEntry.arguments?.getString("userId").orEmpty()
                        UserPermissionOverrideScreen(
                            viewModel = userAuthViewModel,
                            userId = uid,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_USER_AUDIT_HISTORY) {
                        UserAuditHistoryScreen(
                            viewModel = userAuthViewModel,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_SESSION_LIST) {
                        SessionListScreen(
                            viewModel = sessionViewModel,
                            onCreateSession = {
                                sessionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.sessionFormRoute())
                            },
                            onOpenSessionDetail = { sid ->
                                sessionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.sessionDetailRoute(sid))
                            },
                            onOpenSessionHistory = {
                                sessionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SESSION_HISTORY)
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_SESSION_FORM,
                        arguments = listOf(
                            navArgument("sessionId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { backStackEntry ->
                        val editingSessionId = backStackEntry.arguments?.getString("sessionId")
                        SessionFormScreen(
                            viewModel = sessionViewModel,
                            editingSessionId = editingSessionId,
                            onSaved = { savedSessionId ->
                                navController.popBackStack()
                                if (editingSessionId == null) {
                                    navController.navigate(PosMawarRoutes.sessionDetailRoute(savedSessionId))
                                } else {
                                    sessionViewModel.loadSessionDetail(savedSessionId)
                                }
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_SESSION_DETAIL,
                        arguments = listOf(navArgument("sessionId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val sessionId = backStackEntry.arguments?.getString("sessionId").orEmpty()
                        SessionDetailScreen(
                            viewModel = sessionViewModel,
                            sessionId = sessionId,
                            onEditSession = { sid ->
                                sessionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.sessionFormRoute(sid))
                            },
                            onOpenVisitRegistration = { sid ->
                                visitQueueViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitRegistrationRoute(sid))
                            },
                            onOpenVisitList = { sid ->
                                visitQueueViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitListRoute(sid))
                            },
                            onOpenQueues = { sid ->
                                visitQueueViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.queueRoute(sid))
                            },
                            onOpenServiceSummary = { sid ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceSummaryRoute(sid))
                            },
                            onOpenServiceCatalog = {
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SERVICE_CATALOG)
                            },
                            onOpenFollowUpDashboard = {
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_FOLLOW_UP_DASHBOARD)
                            },
                            onOpenOperationalSummary = { sid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.sessionOperationalSummaryRoute(sid))
                            },
                            onOpenClosingReview = { sid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.sessionClosingReviewRoute(sid))
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_SESSION_HISTORY) {
                        SessionHistoryScreen(
                            viewModel = sessionViewModel,
                            onOpenSessionDetail = { sid ->
                                sessionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.sessionDetailRoute(sid))
                            },
                            onOpenOperationalSummary = { sid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.sessionOperationalSummaryRoute(sid))
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_VISIT_REGISTRATION,
                        arguments = listOf(
                            navArgument("sessionId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { backStackEntry ->
                        val sid = backStackEntry.arguments?.getString("sessionId")
                            ?: sessionUiState.activeOpenSession?.session?.sessionId
                        VisitRegistrationScreen(
                            viewModel = visitQueueViewModel,
                            sessionId = sid,
                            onOpenVisitDetail = { vid ->
                                navController.navigate(PosMawarRoutes.visitDetailRoute(vid))
                            },
                            onOpenVisitList = { targetSid ->
                                navController.navigate(PosMawarRoutes.visitListRoute(targetSid))
                            },
                            onOpenQueues = { targetSid ->
                                navController.navigate(PosMawarRoutes.queueRoute(targetSid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_VISIT_LIST,
                        arguments = listOf(navArgument("sessionId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val sid = backStackEntry.arguments?.getString("sessionId").orEmpty()
                        VisitListScreen(
                            viewModel = visitQueueViewModel,
                            sessionId = sid,
                            onOpenRegistration = { targetSid ->
                                visitQueueViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitRegistrationRoute(targetSid))
                            },
                            onOpenQueues = { targetSid ->
                                visitQueueViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.queueRoute(targetSid))
                            },
                            onOpenVisitDetail = { vid ->
                                visitQueueViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitDetailRoute(vid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                            canViewOperationalSummary = canViewOperationalSummary,
                            onOpenOperationalSummary = { targetSid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.sessionOperationalSummaryRoute(targetSid))
                            },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_QUEUE,
                        arguments = listOf(
                            navArgument("sessionId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("stage") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { backStackEntry ->
                        val sid = backStackEntry.arguments?.getString("sessionId")
                            ?: sessionUiState.activeOpenSession?.session?.sessionId
                        val initialStage = backStackEntry.arguments?.getString("stage")
                        QueueScreen(
                            viewModel = visitQueueViewModel,
                            sessionId = sid,
                            initialStage = initialStage,
                            onOpenRegistration = { targetSid ->
                                visitQueueViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitRegistrationRoute(targetSid))
                            },
                            onOpenVisitList = { targetSid ->
                                visitQueueViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitListRoute(targetSid))
                            },
                            onOpenVisitDetail = { vid ->
                                visitQueueViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitDetailRoute(vid))
                            },
                            onOpenSessions = {
                                sessionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SESSION_LIST)
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                            canCreateMeasurement = canCreateMeasurement,
                            canViewMeasurement = canViewMeasurement,
                            onOpenMeasurementForm = { vid ->
                                measurementViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.measurementFormRoute(vid))
                            },
                            onOpenVisitMeasurement = { vid ->
                                measurementViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.measurementDetailRoute(vid))
                            },
                            canCreateExamination = canCreateExamination,
                            canViewExamination = canViewExamination,
                            canEditExamination = canEditExamination,
                            onOpenExaminationForm = { vid ->
                                examinationViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.examinationFormRoute(vid))
                            },
                            onOpenVisitExamination = { vid ->
                                examinationViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.examinationDetailRoute(vid))
                            },
                            onEditExamination = { vid ->
                                examinationViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.examinationDetailRoute(vid))
                            },
                            canCreateService = canCreateService,
                            canViewService = canViewService,
                            canViewServiceHistory = canViewServiceHistory,
                            canManageServiceCatalog = canManageServiceCatalog,
                            onOpenServiceForm = { vid ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceFormRoute(vid))
                            },
                            onOpenVisitService = { vid ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceDetailRoute(vid))
                            },
                            onOpenServiceSummary = { targetSid ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceSummaryRoute(targetSid))
                            },
                            onOpenServiceCatalog = {
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SERVICE_CATALOG)
                            },
                            syncStatus = syncStatusSnapshot,
                            onOpenSyncStatus = {
                                syncStatusViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SYNC_STATUS)
                            },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_VISIT_DETAIL,
                        arguments = listOf(navArgument("visitId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val vid = backStackEntry.arguments?.getString("visitId").orEmpty()
                        VisitDetailScreen(
                            viewModel = visitQueueViewModel,
                            visitId = vid,
                            onOpenQueues = { targetSid ->
                                visitQueueViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.queueRoute(targetSid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                            canCreateMeasurement = canCreateMeasurement,
                            canViewMeasurement = canViewMeasurement,
                            canViewMeasurementHistory = canViewMeasurementHistory,
                            onOpenMeasurementForm = { targetVid ->
                                measurementViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.measurementFormRoute(targetVid))
                            },
                            onOpenMeasurementResult = { targetVid ->
                                measurementViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.measurementDetailRoute(targetVid))
                            },
                            onOpenParticipantMeasurementHistory = { pid ->
                                measurementViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.measurementHistoryRoute(pid))
                            },
                            canCreateExamination = canCreateExamination,
                            canViewExamination = canViewExamination,
                            canEditExamination = canEditExamination,
                            canViewExaminationHistory = canViewExaminationHistory,
                            onOpenExaminationForm = { targetVid ->
                                examinationViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.examinationFormRoute(targetVid))
                            },
                            onOpenExaminationResult = { targetVid ->
                                examinationViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.examinationDetailRoute(targetVid))
                            },
                            onEditExamination = { targetVid ->
                                examinationViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.examinationDetailRoute(targetVid))
                            },
                            onOpenParticipantExaminationHistory = { pid ->
                                examinationViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.examinationHistoryRoute(pid))
                            },
                            canCreateService = canCreateService,
                            canViewService = canViewService,
                            canViewServiceHistory = canViewServiceHistory,
                            onOpenServiceForm = { targetVid ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceFormRoute(targetVid))
                            },
                            onOpenServiceResult = { targetVid ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceDetailRoute(targetVid))
                            },
                            onOpenParticipantServiceHistory = { pid ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceHistoryRoute(pid))
                            },
                            canCreateFollowUp = canCreateFollowUp,
                            canViewFollowUps = canViewFollowUps || canViewFollowUpHistory,
                            canCreateReferral = canCreateReferral,
                            onCreateFollowUp = { pid, targetVid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.followUpFormRoute(participantId = pid, visitId = targetVid),
                                )
                            },
                            onCreateReferral = { pid, targetVid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.referralFormRoute(participantId = pid, visitId = targetVid),
                                )
                            },
                            onOpenParticipantFollowUpHistory = { pid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpHistoryRoute(pid))
                            },
                            canCompleteVisit = canCompleteVisit,
                            canViewVisitSummary = canViewVisitSummary,
                            onOpenVisitCompletion = { targetVid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitCompletionRoute(targetVid))
                            },
                            onOpenVisitSummary = { targetVid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitSummaryRoute(targetVid))
                            },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_MEASUREMENT_FORM,
                        arguments = listOf(
                            navArgument("visitId") { type = NavType.StringType },
                            navArgument("editMeasurementId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { backStackEntry ->
                        val vid = backStackEntry.arguments?.getString("visitId").orEmpty()
                        val editId = backStackEntry.arguments?.getString("editMeasurementId")
                        MeasurementFormScreen(
                            viewModel = measurementViewModel,
                            visitId = vid,
                            editMeasurementId = editId,
                            onSaved = { savedRecord, _ ->
                                visitQueueViewModel.refreshSessionData()
                                visitQueueViewModel.loadVisitDetail(savedRecord.visitId)
                                navController.popBackStack()
                                if (editId == null) {
                                    navController.navigate(
                                        PosMawarRoutes.measurementDetailRoute(savedRecord.measurementGroupId),
                                    )
                                } else {
                                    measurementViewModel.loadMeasurementDetail(savedRecord.measurementGroupId)
                                }
                            },
                            onOpenDetail = { mid ->
                                navController.navigate(PosMawarRoutes.measurementDetailRoute(mid))
                            },
                            onOpenParticipantHistory = { pid ->
                                navController.navigate(PosMawarRoutes.measurementHistoryRoute(pid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_MEASUREMENT_DETAIL,
                        arguments = listOf(navArgument("measurementId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val mid = backStackEntry.arguments?.getString("measurementId").orEmpty()
                        MeasurementDetailScreen(
                            viewModel = measurementViewModel,
                            measurementId = mid,
                            onEditMeasurement = { targetVisitId, targetGroupId ->
                                measurementViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.measurementFormRoute(targetVisitId, targetGroupId),
                                )
                            },
                            onOpenParticipantHistory = { pid ->
                                measurementViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.measurementHistoryRoute(pid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                            canCreateFollowUp = canCreateFollowUp,
                            canViewFollowUps = canViewFollowUps || canViewFollowUpHistory,
                            onCreateFollowUpFromMeasurement = { pid, targetVid, measurementGroupId ->
                                followUpViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.followUpFormRoute(
                                        participantId = pid,
                                        visitId = targetVid,
                                        sourceType = DatabaseConstants.FollowUpSourceType.MEASUREMENT,
                                        sourceRecordId = measurementGroupId,
                                    ),
                                )
                            },
                            onOpenParticipantFollowUpHistory = { pid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpHistoryRoute(pid))
                            },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_MEASUREMENT_HISTORY,
                        arguments = listOf(navArgument("participantId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val pid = backStackEntry.arguments?.getString("participantId").orEmpty()
                        MeasurementHistoryScreen(
                            viewModel = measurementViewModel,
                            participantId = pid,
                            onOpenDetail = { mid ->
                                measurementViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.measurementDetailRoute(mid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_EXAMINATION_FORM,
                        arguments = listOf(
                            navArgument("visitId") { type = NavType.StringType },
                            navArgument("editExaminationId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { backStackEntry ->
                        val vid = backStackEntry.arguments?.getString("visitId").orEmpty()
                        val editId = backStackEntry.arguments?.getString("editExaminationId")
                        ExaminationFormScreen(
                            viewModel = examinationViewModel,
                            visitId = vid,
                            editExaminationId = editId,
                            onSaved = { savedRecord ->
                                visitQueueViewModel.refreshSessionData()
                                visitQueueViewModel.loadVisitDetail(savedRecord.visitId)
                                if (editId != null) {
                                    navController.popBackStack()
                                    examinationViewModel.loadExaminationDetail(savedRecord.examinationId)
                                }
                            },
                            onStageCompleted = { savedRecord, _ ->
                                visitQueueViewModel.refreshSessionData()
                                visitQueueViewModel.loadVisitDetail(savedRecord.visitId)
                                navController.popBackStack()
                                navController.navigate(
                                    PosMawarRoutes.examinationDetailRoute(savedRecord.examinationId),
                                )
                            },
                            onOpenParticipantHistory = { pid ->
                                examinationViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.examinationHistoryRoute(pid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_EXAMINATION_DETAIL,
                        arguments = listOf(navArgument("examinationId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val eid = backStackEntry.arguments?.getString("examinationId").orEmpty()
                        ExaminationDetailScreen(
                            viewModel = examinationViewModel,
                            examinationId = eid,
                            onEditExamination = { targetVisitId, targetExamId ->
                                examinationViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.examinationFormRoute(targetVisitId, targetExamId),
                                )
                            },
                            onOpenParticipantHistory = { pid ->
                                examinationViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.examinationHistoryRoute(pid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                            canCreateFollowUp = canCreateFollowUp,
                            canCreateReferral = canCreateReferral,
                            canViewFollowUps = canViewFollowUps || canViewFollowUpHistory,
                            onCreateFollowUpFromExam = { pid, targetVid, examId ->
                                followUpViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.followUpFormRoute(
                                        participantId = pid,
                                        visitId = targetVid,
                                        sourceType = DatabaseConstants.FollowUpSourceType.EXAMINATION,
                                        sourceRecordId = examId,
                                    ),
                                )
                            },
                            onCreateReferralFromExam = { pid, targetVid, examId ->
                                followUpViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.referralFormRoute(
                                        participantId = pid,
                                        visitId = targetVid,
                                        sourceExaminationId = examId,
                                    ),
                                )
                            },
                            onOpenParticipantFollowUpHistory = { pid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpHistoryRoute(pid))
                            },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_EXAMINATION_HISTORY,
                        arguments = listOf(navArgument("participantId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val pid = backStackEntry.arguments?.getString("participantId").orEmpty()
                        ExaminationHistoryScreen(
                            viewModel = examinationViewModel,
                            participantId = pid,
                            onOpenDetail = { eid ->
                                examinationViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.examinationDetailRoute(eid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_SERVICE_FORM,
                        arguments = listOf(
                            navArgument("visitId") { type = NavType.StringType },
                            navArgument("editServiceId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { backStackEntry ->
                        val vid = backStackEntry.arguments?.getString("visitId").orEmpty()
                        val editId = backStackEntry.arguments?.getString("editServiceId")
                        ServiceFormScreen(
                            viewModel = serviceViewModel,
                            visitId = vid,
                            editServiceId = editId,
                            onSaved = { savedRecord ->
                                visitQueueViewModel.refreshSessionData()
                                visitQueueViewModel.loadVisitDetail(savedRecord.visitId)
                                if (editId != null) {
                                    navController.popBackStack()
                                    serviceViewModel.loadServiceDetail(savedRecord.serviceId)
                                }
                            },
                            onStageCompleted = { savedRecord, _ ->
                                visitQueueViewModel.refreshSessionData()
                                visitQueueViewModel.loadVisitDetail(savedRecord.visitId)
                                navController.popBackStack()
                                navController.navigate(
                                    PosMawarRoutes.serviceDetailRoute(savedRecord.serviceId),
                                )
                            },
                            onOpenServiceDetail = { sid ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceDetailRoute(sid))
                            },
                            onOpenParticipantHistory = { pid ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceHistoryRoute(pid))
                            },
                            onOpenCatalog = {
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_SERVICE_CATALOG)
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_SERVICE_DETAIL,
                        arguments = listOf(navArgument("serviceId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val sid = backStackEntry.arguments?.getString("serviceId").orEmpty()
                        ServiceDetailScreen(
                            viewModel = serviceViewModel,
                            serviceId = sid,
                            onEditService = { targetVisitId, targetServiceId ->
                                serviceViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.serviceFormRoute(targetVisitId, targetServiceId),
                                )
                            },
                            onStageCompleted = { savedRecord, _ ->
                                visitQueueViewModel.refreshSessionData()
                                visitQueueViewModel.loadVisitDetail(savedRecord.visitId)
                            },
                            onOpenParticipantHistory = { pid ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceHistoryRoute(pid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                            canCreateFollowUp = canCreateFollowUp,
                            canCreateReferral = canCreateReferral,
                            canViewFollowUps = canViewFollowUps || canViewFollowUpHistory,
                            onCreateFollowUpFromService = { pid, targetVid, targetServiceId ->
                                followUpViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.followUpFormRoute(
                                        participantId = pid,
                                        visitId = targetVid,
                                        sourceType = DatabaseConstants.FollowUpSourceType.SERVICE,
                                        sourceRecordId = targetServiceId,
                                    ),
                                )
                            },
                            onCreateReferralFromService = { pid, targetVid, targetServiceId ->
                                followUpViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.referralFormRoute(
                                        participantId = pid,
                                        visitId = targetVid,
                                        sourceServiceId = targetServiceId,
                                    ),
                                )
                            },
                            onOpenParticipantFollowUpHistory = { pid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpHistoryRoute(pid))
                            },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_SERVICE_HISTORY,
                        arguments = listOf(navArgument("participantId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val pid = backStackEntry.arguments?.getString("participantId").orEmpty()
                        ServiceHistoryScreen(
                            viewModel = serviceViewModel,
                            participantId = pid,
                            onOpenDetail = { sid ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceDetailRoute(sid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_SERVICE_CATALOG) {
                        ServiceCatalogScreen(
                            viewModel = serviceViewModel,
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_SERVICE_SUMMARY,
                        arguments = listOf(navArgument("sessionId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val sid = backStackEntry.arguments?.getString("sessionId").orEmpty()
                        ServiceSummaryScreen(
                            viewModel = serviceViewModel,
                            sessionId = sid,
                            onOpenServiceDetail = { serviceId ->
                                serviceViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.serviceDetailRoute(serviceId))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_FOLLOW_UP_DASHBOARD) {
                        FollowUpDashboardScreen(
                            viewModel = followUpViewModel,
                            onOpenList = { filter ->
                                followUpViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.followUpListRoute(
                                        status = filter.status,
                                        priority = filter.priority,
                                        onlyOverdue = filter.onlyOverdue,
                                        onlyUnassigned = filter.onlyUnassigned,
                                    ),
                                )
                            },
                            onOpenFollowUpDetail = { fid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpDetailRoute(fid))
                            },
                            onOpenReferralDetail = { rid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.referralDetailRoute(rid))
                            },
                            onOpenParticipantDirectory = {
                                navigateToTopLevel(PosMawarRoutes.ROUTE_PARTICIPANTS)
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_FOLLOW_UP_LIST,
                        arguments = listOf(
                            navArgument("status") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("priority") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("onlyOverdue") {
                                type = NavType.BoolType
                                defaultValue = false
                            },
                            navArgument("onlyUnassigned") {
                                type = NavType.BoolType
                                defaultValue = false
                            },
                        ),
                    ) { backStackEntry ->
                        val statusArg = backStackEntry.arguments?.getString("status")
                        val priorityArg = backStackEntry.arguments?.getString("priority")
                        val onlyOverdueArg = backStackEntry.arguments?.getBoolean("onlyOverdue") ?: false
                        val onlyUnassignedArg = backStackEntry.arguments?.getBoolean("onlyUnassigned") ?: false
                        FollowUpListScreen(
                            viewModel = followUpViewModel,
                            initialFilter = FollowUpFilterQuery(
                                status = statusArg,
                                priority = priorityArg,
                                onlyOverdue = onlyOverdueArg,
                                onlyUnassigned = onlyUnassignedArg,
                            ),
                            onOpenFollowUpDetail = { fid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpDetailRoute(fid))
                            },
                            onOpenReferralDetail = { rid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.referralDetailRoute(rid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_FOLLOW_UP_FORM,
                        arguments = listOf(
                            navArgument("participantId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("visitId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("editFollowUpId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("sourceType") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("sourceRecordId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { backStackEntry ->
                        val pid = backStackEntry.arguments?.getString("participantId")
                        val vid = backStackEntry.arguments?.getString("visitId")
                        val editId = backStackEntry.arguments?.getString("editFollowUpId")
                        val srcType = backStackEntry.arguments?.getString("sourceType")
                        val srcRecordId = backStackEntry.arguments?.getString("sourceRecordId")
                        FollowUpFormScreen(
                            viewModel = followUpViewModel,
                            participantId = pid,
                            visitId = vid,
                            editFollowUpId = editId,
                            sourceType = srcType,
                            sourceRecordId = srcRecordId,
                            onSaved = { saved ->
                                navController.popBackStack()
                                if (editId == null) {
                                    navController.navigate(PosMawarRoutes.followUpDetailRoute(saved.followUpId))
                                } else {
                                    followUpViewModel.loadFollowUpDetail(saved.followUpId)
                                }
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_FOLLOW_UP_DETAIL,
                        arguments = listOf(navArgument("followUpId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val fid = backStackEntry.arguments?.getString("followUpId").orEmpty()
                        FollowUpDetailScreen(
                            viewModel = followUpViewModel,
                            followUpId = fid,
                            onEditFollowUp = { pid, targetFollowUpId ->
                                followUpViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.followUpFormRoute(
                                        participantId = pid,
                                        editFollowUpId = targetFollowUpId,
                                    ),
                                )
                            },
                            onCreateReferral = { pid, targetFollowUpId, targetVisitId ->
                                followUpViewModel.clearMessages()
                                navController.navigate(
                                    PosMawarRoutes.referralFormRoute(
                                        participantId = pid,
                                        followUpId = targetFollowUpId,
                                        visitId = targetVisitId,
                                    ),
                                )
                            },
                            onOpenReferralDetail = { rid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.referralDetailRoute(rid))
                            },
                            onOpenParticipantHistory = { pid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpHistoryRoute(pid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_REFERRAL_FORM,
                        arguments = listOf(
                            navArgument("participantId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("followUpId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("visitId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("sourceExaminationId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                            navArgument("sourceServiceId") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            },
                        ),
                    ) { backStackEntry ->
                        val pid = backStackEntry.arguments?.getString("participantId")
                        val fid = backStackEntry.arguments?.getString("followUpId")
                        val vid = backStackEntry.arguments?.getString("visitId")
                        val srcExamId = backStackEntry.arguments?.getString("sourceExaminationId")
                        val srcServiceId = backStackEntry.arguments?.getString("sourceServiceId")
                        ReferralFormScreen(
                            viewModel = followUpViewModel,
                            participantId = pid,
                            followUpId = fid,
                            visitId = vid,
                            sourceExaminationId = srcExamId,
                            sourceServiceId = srcServiceId,
                            onSaved = { saved ->
                                navController.popBackStack()
                                navController.navigate(PosMawarRoutes.referralDetailRoute(saved.referralId))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_REFERRAL_DETAIL,
                        arguments = listOf(navArgument("referralId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val rid = backStackEntry.arguments?.getString("referralId").orEmpty()
                        ReferralDetailScreen(
                            viewModel = followUpViewModel,
                            referralId = rid,
                            onOpenFollowUpDetail = { fid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpDetailRoute(fid))
                            },
                            onOpenParticipantHistory = { pid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpHistoryRoute(pid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_FOLLOW_UP_HISTORY,
                        arguments = listOf(navArgument("participantId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val pid = backStackEntry.arguments?.getString("participantId").orEmpty()
                        FollowUpHistoryScreen(
                            viewModel = followUpViewModel,
                            participantId = pid,
                            onCreateFollowUp = { targetPid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpFormRoute(participantId = targetPid))
                            },
                            onCreateReferral = { targetPid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.referralFormRoute(participantId = targetPid))
                            },
                            onOpenFollowUpDetail = { fid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpDetailRoute(fid))
                            },
                            onOpenReferralDetail = { rid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.referralDetailRoute(rid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_VISIT_COMPLETION,
                        arguments = listOf(navArgument("visitId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val vid = backStackEntry.arguments?.getString("visitId").orEmpty()
                        VisitCompletionScreen(
                            viewModel = operationalViewModel,
                            visitId = vid,
                            onOpenVisitSummary = { targetVid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitSummaryRoute(targetVid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = {
                                visitQueueViewModel.loadVisitDetail(vid)
                                navController.popBackStack()
                            },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_VISIT_SUMMARY,
                        arguments = listOf(navArgument("visitId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val vid = backStackEntry.arguments?.getString("visitId").orEmpty()
                        VisitSummaryScreen(
                            viewModel = operationalViewModel,
                            visitId = vid,
                            onOpenVisitCompletion = { targetVid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitCompletionRoute(targetVid))
                            },
                            onOpenFollowUpDetail = { fid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpDetailRoute(fid))
                            },
                            onOpenReferralDetail = { rid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.referralDetailRoute(rid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_SESSION_OPERATIONAL_SUMMARY,
                        arguments = listOf(navArgument("sessionId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val sid = backStackEntry.arguments?.getString("sessionId").orEmpty()
                        SessionOperationalSummaryScreen(
                            viewModel = operationalViewModel,
                            sessionId = sid,
                            onOpenVisitCompletion = { vid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitCompletionRoute(vid))
                            },
                            onOpenVisitSummary = { vid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitSummaryRoute(vid))
                            },
                            onOpenClosingReview = { targetSid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.sessionClosingReviewRoute(targetSid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_SESSION_CLOSING_REVIEW,
                        arguments = listOf(navArgument("sessionId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val sid = backStackEntry.arguments?.getString("sessionId").orEmpty()
                        SessionClosingReviewScreen(
                            viewModel = operationalViewModel,
                            sessionId = sid,
                            onOpenVisitCompletion = { vid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitCompletionRoute(vid))
                            },
                            onOpenVisitSummary = { vid ->
                                operationalViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.visitSummaryRoute(vid))
                            },
                            onOpenFollowUpDetail = { fid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.followUpDetailRoute(fid))
                            },
                            onOpenReferralDetail = { rid ->
                                followUpViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.referralDetailRoute(rid))
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = {
                                sessionViewModel.loadSessionDetail(sid)
                                navController.popBackStack()
                            },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_SYNC_STATUS) {
                        val lastBackupText = latestSuccessfulBackup?.let { bkp ->
                            "${bkp.status} (${bkp.fileName} • ${com.example.ui.components.formatSyncTimestamp(bkp.createdAt)})"
                        }
                        SyncStatusScreen(
                            viewModel = syncStatusViewModel,
                            onOpenPendingMutations = {
                                syncStatusViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_PENDING_MUTATIONS)
                            },
                            onOpenClientPairing = {
                                navController.navigate(PosMawarRoutes.ROUTE_CLIENT_PAIRING)
                            },
                            onOpenUserLogin = {
                                userAuthViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_USER_LOGIN)
                            },
                            onBack = { navController.popBackStack() },
                            onOpenConflictCenter = {
                                conflictResolutionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.ROUTE_CONFLICT_LIST)
                            },
                            unresolvedConflictCount = unresolvedConflictCount,
                            hostServerStatus = hostServerUiState.serverStatus,
                            lastBackupStatusSummary = lastBackupText,
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_CONFLICT_LIST) {
                        ConflictListScreen(
                            viewModel = conflictResolutionViewModel,
                            onOpenConflictDetail = { cid ->
                                conflictResolutionViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.conflictDetailRoute(cid))
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_CONFLICT_DETAIL,
                        arguments = listOf(navArgument("conflictId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val cid = backStackEntry.arguments?.getString("conflictId").orEmpty()
                        ConflictDetailScreen(
                            viewModel = conflictResolutionViewModel,
                            conflictId = cid,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(PosMawarRoutes.ROUTE_PENDING_MUTATIONS) {
                        PendingMutationListScreen(
                            viewModel = syncStatusViewModel,
                            onOpenMutationDetail = { mutationId ->
                                syncStatusViewModel.clearMessages()
                                navController.navigate(PosMawarRoutes.mutationDetailRoute(mutationId))
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_MUTATION_DETAIL,
                        arguments = listOf(navArgument("mutationId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val mid = backStackEntry.arguments?.getString("mutationId").orEmpty()
                        MutationDetailScreen(
                            viewModel = syncStatusViewModel,
                            mutationId = mid,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable(
                        route = PosMawarRoutes.ROUTE_MODULE_PREVIEW,
                        arguments = listOf(navArgument("menuId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val menuId = MenuId.fromRouteArg(backStackEntry.arguments?.getString("menuId"))
                        val menuItem = viewModel.getMenuDetail(menuId)
                        ModulePreviewScreen(
                            menuItem = menuItem,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }
}
