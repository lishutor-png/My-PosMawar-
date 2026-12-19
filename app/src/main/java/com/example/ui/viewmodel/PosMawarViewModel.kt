package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.hostserver.HostServerStatusSnapshot
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.model.ConnectionStatus
import com.example.core.model.DashboardMenuItem
import com.example.core.model.DeviceMode
import com.example.core.model.MenuId
import com.example.core.model.ParticipantCategory
import com.example.core.model.ParticipantSummaryItem
import com.example.core.model.PosyanduIdentityData
import com.example.core.model.PosyanduIdentityStore
import com.example.core.model.PosyanduProfile
import com.example.core.model.UserRole
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DatabaseConstants
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.repository.ClientCacheRepository
import com.example.data.repository.DemoPosMawarFoundationRepository
import com.example.data.repository.ParticipantRepository
import com.example.data.repository.PosMawarFoundationRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PosMawarUiState(
    val profile: PosyanduProfile,
    val identityData: PosyanduIdentityData = PosyanduIdentityData(),
    val selectedDeviceMode: DeviceMode = DeviceMode.UNCONFIGURED,
    val connectionStatus: ConnectionStatus = ConnectionStatus.STANDBY_LOCAL,
    val previewRole: UserRole = UserRole.KADER,
    val participantSummaries: List<ParticipantSummaryItem> = emptyList(),
    val dashboardMenus: List<DashboardMenuItem> = emptyList(),
    val isSplashCompleted: Boolean = false,
    val activeDatabaseName: String = DatabaseConstants.HOST_DATABASE_NAME,
    val hostServerStatus: HostServerStatusSnapshot? = null,
) {
    val totalDemoParticipants: Int
        get() = participantSummaries.sumOf { it.demoCount }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PosMawarViewModel(
    private val repository: PosMawarFoundationRepository = DemoPosMawarFoundationRepository(),
    private val participantRepository: ParticipantRepository? = null,
    private val clientCacheRepository: ClientCacheRepository? = null,
    private val hostDatabaseFlow: Flow<PosMawarHostDatabase>? = null,
    private val hostServerManager: LocalHostServerManager? = null,
    private val identityStore: PosyanduIdentityStore? = null,
) : ViewModel() {

    private val initialIdentity: PosyanduIdentityData = identityStore?.load() ?: PosyanduIdentityData()

    private val _uiState = MutableStateFlow(
        PosMawarUiState(
            profile = applyIdentityToProfile(repository.getPosyanduProfile(), initialIdentity),
            identityData = initialIdentity,
            participantSummaries = repository.getDemoParticipantSummaries(),
            dashboardMenus = repository.getDashboardMenus(),
        ),
    )
    val uiState: StateFlow<PosMawarUiState> = _uiState.asStateFlow()

    private var summaryCollectionJob: Job? = null

    init {
        observeCategorySummaries(DeviceMode.UNCONFIGURED)
        hostServerManager?.let { manager ->
            viewModelScope.launch {
                manager.status.collect { serverSnapshot ->
                    _uiState.update { it.copy(hostServerStatus = serverSnapshot) }
                }
            }
        }
    }

    fun savePosyanduIdentity(data: PosyanduIdentityData): PosyanduIdentityData {
        val saved = identityStore?.save(data) ?: data.copy(
            namaPosyandu = data.namaPosyandu.trim().ifBlank { PosyanduIdentityData().namaPosyandu },
        )
        _uiState.update { current ->
            current.copy(
                identityData = saved,
                profile = applyIdentityToProfile(current.profile, saved),
            )
        }
        return saved
    }

    private fun applyIdentityToProfile(
        base: PosyanduProfile,
        identity: PosyanduIdentityData,
    ): PosyanduProfile {
        return base.copy(
            institutionName = identity.namaPosyandu.ifBlank { base.institutionName },
            regionName = identity.regionSummary.ifBlank { base.regionName },
            operationalNote = identity.catatanOperasional.ifBlank { base.operationalNote },
        )
    }

    fun completeSplash() {
        _uiState.update { it.copy(isSplashCompleted = true) }
    }

    fun selectDeviceMode(mode: DeviceMode) {
        val nextConnectionStatus = when (mode) {
            DeviceMode.UNCONFIGURED -> ConnectionStatus.STANDBY_LOCAL
            DeviceMode.HOST -> ConnectionStatus.HOST_DEMO_READY
            DeviceMode.CLIENT -> ConnectionStatus.CLIENT_DEMO_READY
        }
        val nextDbName = when (mode) {
            DeviceMode.CLIENT -> DatabaseConstants.CLIENT_DATABASE_NAME
            DeviceMode.HOST, DeviceMode.UNCONFIGURED -> DatabaseConstants.HOST_DATABASE_NAME
        }
        _uiState.update {
            it.copy(
                selectedDeviceMode = mode,
                connectionStatus = nextConnectionStatus,
                activeDatabaseName = nextDbName,
            )
        }
        observeCategorySummaries(mode)
    }

    fun selectPreviewRole(role: UserRole) {
        _uiState.update { it.copy(previewRole = role) }
    }

    fun getMenuDetail(menuId: MenuId): DashboardMenuItem {
        return repository.getMenuDetail(menuId)
    }

    private fun observeCategorySummaries(mode: DeviceMode) {
        summaryCollectionJob?.cancel()
        val countFlow = when (mode) {
            DeviceMode.CLIENT -> clientCacheRepository?.observeCachedCategoryCountsMap()
            DeviceMode.HOST, DeviceMode.UNCONFIGURED -> {
                hostDatabaseFlow?.flatMapLatest { db ->
                    ParticipantRepository(db).observeCategoryCountsMap()
                } ?: participantRepository?.observeCategoryCountsMap()
            }
        } ?: return

        summaryCollectionJob = viewModelScope.launch {
            countFlow
                .catch { /* Pertahankan ringkasan sebelumnya jika DB sedang diganti atau belum siap */ }
                .collect { countsMap ->
                    val items = ParticipantCategory.entries.map { category ->
                        ParticipantSummaryItem(
                            category = category,
                            demoCount = countsMap[category] ?: 0,
                        )
                    }
                    _uiState.update { it.copy(participantSummaries = items) }
                }
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val dbManager = PosMawarDatabaseManager.getInstance(context)
            val serverManager = LocalHostServerManager.getInstance(context)
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return PosMawarViewModel(
                        repository = DemoPosMawarFoundationRepository(),
                        participantRepository = ParticipantRepository(dbManager.hostDatabase),
                        clientCacheRepository = ClientCacheRepository(dbManager.clientDatabase),
                        hostDatabaseFlow = dbManager.hostDatabaseFlow,
                        hostServerManager = serverManager,
                        identityStore = PosyanduIdentityStore.fromContext(context),
                    ) as T
                }
            }
        }
    }
}
