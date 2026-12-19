package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.hostserver.HostServerStatusSnapshot
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.pairing.ClientPairingRepository
import com.example.core.pairing.ClientPairingStepOutcome
import com.example.core.pairing.ClientPairingUiSnapshot
import com.example.core.pairing.HostPairingManager
import com.example.core.pairing.PairedClientDeviceRecord
import com.example.core.pairing.PairingDeviceStatus
import com.example.core.pairing.PairingHistoryItem
import com.example.core.pairing.PairingInvitationSnapshot
import com.example.core.pairing.PairingInvitationStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PairingUiState(
    val serverStatus: HostServerStatusSnapshot = HostServerStatusSnapshot(),
    val activeInvitation: PairingInvitationSnapshot? = null,
    val invitationRemainingSeconds: Long = 0L,
    val pendingRequests: List<PairedClientDeviceRecord> = emptyList(),
    val recentRejectedRequests: List<PairedClientDeviceRecord> = emptyList(),
    val connectedDevices: List<PairedClientDeviceRecord> = emptyList(),
    val pairingHistory: List<PairingHistoryItem> = emptyList(),
    val clientPairingState: ClientPairingUiSnapshot = ClientPairingUiSnapshot(),
    val isClientBusy: Boolean = false,
    val hostFeedbackMessage: String? = null,
    val hostErrorMessage: String? = null,
) {
    val activeClientCount: Int
        get() = connectedDevices.count { it.pairingStatus == PairingDeviceStatus.ACTIVE }
}

class PairingViewModel(
    private val serverManager: LocalHostServerManager,
    private val pairingManager: HostPairingManager,
    private val clientPairingRepository: ClientPairingRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PairingUiState(
            serverStatus = serverManager.status.value,
            activeInvitation = pairingManager.activeInvitation.value,
            clientPairingState = clientPairingRepository.uiState.value,
        ),
    )
    val uiState: StateFlow<PairingUiState> = _uiState.asStateFlow()

    private var countdownTickerJob: Job? = null
    private var clientPollJob: Job? = null

    init {
        viewModelScope.launch {
            serverManager.status.collect { serverSnapshot ->
                _uiState.update { it.copy(serverStatus = serverSnapshot) }
            }
        }
        viewModelScope.launch {
            pairingManager.activeInvitation.collect { inv ->
                val remaining = inv?.remainingSeconds() ?: 0L
                _uiState.update {
                    it.copy(
                        activeInvitation = inv,
                        invitationRemainingSeconds = remaining,
                    )
                }
                if (inv != null && inv.status == PairingInvitationStatus.ACTIVE) {
                    ensureInvitationTicker()
                } else {
                    countdownTickerJob?.cancel()
                    countdownTickerJob = null
                }
            }
        }
        viewModelScope.launch {
            pairingManager.devicesSnapshot.collect { devices ->
                _uiState.update { state ->
                    state.copy(
                        pendingRequests = devices.filter { it.pairingStatus == PairingDeviceStatus.PENDING },
                        recentRejectedRequests = devices.filter { it.pairingStatus == PairingDeviceStatus.REJECTED },
                        connectedDevices = devices.filter {
                            it.pairingStatus == PairingDeviceStatus.ACTIVE ||
                                it.pairingStatus == PairingDeviceStatus.APPROVED ||
                                it.pairingStatus == PairingDeviceStatus.REVOKED
                        },
                    )
                }
            }
        }
        viewModelScope.launch {
            pairingManager.observePairingHistory()
                .catch { /* Abaikan jika DB sementara ditutup saat restore */ }
                .collect { history ->
                    _uiState.update { it.copy(pairingHistory = history) }
                }
        }
        viewModelScope.launch {
            clientPairingRepository.uiState.collect { clientSnap ->
                _uiState.update { it.copy(clientPairingState = clientSnap) }
            }
        }
    }

    fun generateHostInvitation() {
        val status = serverManager.status.value
        val ip = status.displayIpAddress ?: status.bindHost
        if (!status.isRunning || ip.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    hostErrorMessage = "Server HTTPS Host belum berjalan. Aktifkan Server Host terlebih dahulu sebelum membuat QR pairing.",
                )
            }
            return
        }
        viewModelScope.launch {
            runCatching {
                pairingManager.generateInvitation(
                    hostIp = ip,
                    port = status.port,
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        hostFeedbackMessage = "QR Undangan Pairing baru dibuat dan berlaku selama 3 menit (sekali pakai).",
                        hostErrorMessage = null,
                    )
                }
            }.onFailure { ex ->
                _uiState.update {
                    it.copy(hostErrorMessage = ex.message ?: "Gagal membuat QR undangan pairing.")
                }
            }
        }
    }

    fun cancelHostInvitation() {
        viewModelScope.launch {
            pairingManager.cancelActiveInvitation()
            _uiState.update {
                it.copy(
                    hostFeedbackMessage = "QR Undangan Pairing aktif telah dibatalkan.",
                    hostErrorMessage = null,
                )
            }
        }
    }

    fun approveDeviceRequest(clientDeviceId: String) {
        viewModelScope.launch {
            runCatching {
                pairingManager.approveDeviceRequest(clientDeviceId)
            }.onSuccess { rec ->
                _uiState.update {
                    it.copy(
                        hostFeedbackMessage = "Perangkat '${rec.deviceName} (${rec.deviceModel})' disetujui dan siap diaktifkan Client.",
                        hostErrorMessage = null,
                    )
                }
            }.onFailure { ex ->
                _uiState.update {
                    it.copy(hostErrorMessage = ex.message ?: "Gagal menyetujui permintaan perangkat.")
                }
            }
        }
    }

    fun rejectDeviceRequest(clientDeviceId: String) {
        viewModelScope.launch {
            runCatching {
                pairingManager.rejectDeviceRequest(clientDeviceId)
            }.onSuccess { rec ->
                _uiState.update {
                    it.copy(
                        hostFeedbackMessage = "Permintaan '${rec.deviceName} (${rec.deviceModel})' ditolak.",
                        hostErrorMessage = null,
                    )
                }
            }.onFailure { ex ->
                _uiState.update {
                    it.copy(hostErrorMessage = ex.message ?: "Gagal menolak permintaan perangkat.")
                }
            }
        }
    }

    fun revokeConnectedDevice(clientDeviceId: String) {
        viewModelScope.launch {
            runCatching {
                pairingManager.revokeDeviceAccess(clientDeviceId)
            }.onSuccess { rec ->
                _uiState.update {
                    it.copy(
                        hostFeedbackMessage = "Akses '${rec.deviceName} (${rec.deviceModel})' berhasil dicabut. Seluruh token perangkat tersebut tidak lagi berlaku.",
                        hostErrorMessage = null,
                    )
                }
            }.onFailure { ex ->
                _uiState.update {
                    it.copy(hostErrorMessage = ex.message ?: "Gagal mencabut akses perangkat.")
                }
            }
        }
    }

    fun submitClientPairingQr(
        rawQrText: String,
        customDeviceName: String? = null,
    ) {
        clientPollJob?.cancel()
        _uiState.update { it.copy(isClientBusy = true) }
        clientPollJob = viewModelScope.launch {
            try {
                when (val outcome = clientPairingRepository.startPairingFromQrText(rawQrText, customDeviceName)) {
                    is ClientPairingStepOutcome.WaitingHostApproval -> {
                        _uiState.update { it.copy(isClientBusy = false) }
                        clientPairingRepository.awaitHostApproval(outcome)
                    }
                    else -> {
                        _uiState.update { it.copy(isClientBusy = false) }
                    }
                }
            } finally {
                _uiState.update { it.copy(isClientBusy = false) }
            }
        }
    }

    fun cancelClientWaiting() {
        clientPollJob?.cancel()
        clientPollJob = null
        _uiState.update {
            it.copy(
                isClientBusy = false,
                clientPairingState = it.clientPairingState.copy(
                    isWaitingApproval = false,
                    statusMessage = "Pemantauan pairing dihentikan oleh pengguna.",
                ),
            )
        }
    }

    fun verifyClientConnection() {
        _uiState.update { it.copy(isClientBusy = true) }
        viewModelScope.launch {
            clientPairingRepository.verifyConnectionStatus()
            _uiState.update { it.copy(isClientBusy = false) }
        }
    }

    fun refreshClientToken() {
        _uiState.update { it.copy(isClientBusy = true) }
        viewModelScope.launch {
            clientPairingRepository.refreshAccessToken()
            _uiState.update { it.copy(isClientBusy = false) }
        }
    }

    fun updatePairedHostAddress(newHostIp: String, newHostPort: Int? = null) {
        _uiState.update { it.copy(isClientBusy = true) }
        viewModelScope.launch {
            clientPairingRepository.updateHostAddress(newHostIp = newHostIp, newHostPort = newHostPort)
            _uiState.update { it.copy(isClientBusy = false) }
        }
    }

    fun clearClientPairing() {
        clientPollJob?.cancel()
        viewModelScope.launch {
            clientPairingRepository.clearLocalPairingCredentials()
        }
    }

    fun clearHostMessages() {
        _uiState.update { it.copy(hostFeedbackMessage = null, hostErrorMessage = null) }
    }

    private fun ensureInvitationTicker() {
        if (countdownTickerJob?.isActive == true) return
        countdownTickerJob = viewModelScope.launch {
            while (isActive) {
                pairingManager.expireInvitationIfNeeded()
                val inv = pairingManager.activeInvitation.value ?: break
                val remaining = inv.remainingSeconds()
                _uiState.update { it.copy(invitationRemainingSeconds = remaining) }
                if (inv.status != PairingInvitationStatus.ACTIVE || remaining <= 0L) break
                delay(1000L)
            }
        }
    }

    override fun onCleared() {
        countdownTickerJob?.cancel()
        clientPollJob?.cancel()
        super.onCleared()
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val serverMgr = LocalHostServerManager.getInstance(appContext)
                    return PairingViewModel(
                        serverManager = serverMgr,
                        pairingManager = serverMgr.pairingManager,
                        clientPairingRepository = ClientPairingRepository(appContext),
                    ) as T
                }
            }
        }
    }
}
