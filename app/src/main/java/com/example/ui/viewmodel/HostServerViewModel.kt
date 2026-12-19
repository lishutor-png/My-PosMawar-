package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.hostserver.HostServerConstants
import com.example.core.hostserver.HostServerStatusSnapshot
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.pairing.PinnedHttpsClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HostSelfTestState(
    val isTesting: Boolean = false,
    val succeeded: Boolean? = null,
    val summary: String? = null,
    val healthPayload: String? = null,
    val infoPayload: String? = null,
    val statusPayload: String? = null,
)

data class HostServerUiState(
    val serverStatus: HostServerStatusSnapshot = HostServerStatusSnapshot(),
    val portInput: String = HostServerConstants.DEFAULT_PORT.toString(),
    val portValidationError: String? = null,
    val uptimeSeconds: Long = 0L,
    val selfTest: HostSelfTestState = HostSelfTestState(),
    val certRotationMessage: String? = null,
)

class HostServerViewModel(
    private val serverManager: LocalHostServerManager,
    private val startServiceAction: (Context, Int) -> Unit,
    private val restartServiceAction: (Context, Int) -> Unit,
    private val stopServiceAction: (Context) -> Unit,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HostServerUiState(
            serverStatus = serverManager.status.value,
            portInput = serverManager.status.value.port.toString(),
            uptimeSeconds = serverManager.status.value.uptimeSeconds(),
        ),
    )
    val uiState: StateFlow<HostServerUiState> = _uiState.asStateFlow()

    private var uptimeTickerJob: Job? = null

    init {
        viewModelScope.launch {
            serverManager.status.collect { snapshot ->
                _uiState.update { current ->
                    current.copy(
                        serverStatus = snapshot,
                        uptimeSeconds = snapshot.uptimeSeconds(),
                        portInput = if (snapshot.isRunning) snapshot.port.toString() else current.portInput,
                    )
                }
                if (snapshot.isRunning) {
                    ensureUptimeTicker()
                } else {
                    uptimeTickerJob?.cancel()
                    uptimeTickerJob = null
                }
            }
        }
        serverManager.refreshDiagnostics()
    }

    fun updatePortInput(raw: String) {
        val filtered = raw.filter { it.isDigit() }.take(5)
        val validationError = validatePortInput(filtered)
        _uiState.update {
            it.copy(
                portInput = filtered,
                portValidationError = validationError,
            )
        }
        filtered.toIntOrNull()?.let { parsed ->
            if (validationError == null) {
                serverManager.updatePortPreference(parsed)
            }
        }
    }

    fun refreshDiagnostics() {
        serverManager.refreshDiagnostics()
    }

    fun startServer(context: Context) {
        val port = parseAndValidatePort() ?: return
        _uiState.update { it.copy(selfTest = HostSelfTestState(), certRotationMessage = null) }
        startServiceAction(context, port)
    }

    fun restartServer(context: Context) {
        val port = parseAndValidatePort() ?: return
        _uiState.update { it.copy(selfTest = HostSelfTestState(), certRotationMessage = null) }
        restartServiceAction(context, port)
    }

    fun stopServer(context: Context) {
        _uiState.update { it.copy(selfTest = HostSelfTestState()) }
        stopServiceAction(context)
    }

    fun resumeServerIfWantedAfterRestart(context: Context) {
        val identityStore = com.example.core.hostserver.HostIdentityStore(context)
        if (identityStore.wasServerWantedRunning() &&
            !identityStore.wasStoppedExplicitlyByUser() &&
            !serverManager.status.value.isRunning
        ) {
            startServiceAction(context, identityStore.getConfiguredPort())
        }
    }

    fun rotateTlsCertificate() {
        viewModelScope.launch {
            val newFp = withContext(Dispatchers.IO) {
                serverManager.rotateCertificateAndRestartIfRunning()
            }
            _uiState.update {
                it.copy(
                    certRotationMessage = "Sertifikat TLS Host berhasil diperbarui (${newFp.take(16)}…). Perangkat Client perlu pairing ulang dengan QR baru.",
                )
            }
        }
    }

    fun clearCertRotationMessage() {
        _uiState.update { it.copy(certRotationMessage = null) }
    }

    fun runLocalSelfTest() {
        val snap = _uiState.value.serverStatus
        val baseUrl = snap.baseUrl()
        val fingerprint = snap.certFingerprintSha256
        if (baseUrl == null || fingerprint.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    selfTest = HostSelfTestState(
                        isTesting = false,
                        succeeded = false,
                        summary = "Server HTTPS Host belum berjalan atau sertifikat belum siap.",
                    ),
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                selfTest = HostSelfTestState(
                    isTesting = true,
                    summary = "Menghubungi $baseUrl melalui HTTPS TLS Certificate Pinning…",
                ),
            )
        }

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val client = PinnedHttpsClientFactory.buildPinnedClient(fingerprint)
                    val healthRes = PinnedHttpsClientFactory.executeGet(client, "$baseUrl/api/v1/health")
                    val infoRes = PinnedHttpsClientFactory.executeGet(client, "$baseUrl/api/v1/host/info")
                    val statusRes = PinnedHttpsClientFactory.executeGet(client, "$baseUrl/api/v1/host/status")
                    Triple(
                        healthRes.statusCode to healthRes.body,
                        infoRes.statusCode to infoRes.body,
                        statusRes.statusCode to statusRes.body,
                    )
                }
            }

            result.fold(
                onSuccess = { (health, info, status) ->
                    val allOk = health.first == 200 && info.first == 200 && status.first == 200
                    _uiState.update {
                        it.copy(
                            selfTest = HostSelfTestState(
                                isTesting = false,
                                succeeded = allOk,
                                summary = if (allOk) {
                                    "Uji HTTPS TLS Pinning berhasil (${health.first}/${info.first}/${status.first}) pada $baseUrl."
                                } else {
                                    "Endpoint merespons kode status HTTPS ${health.first}/${info.first}/${status.first}."
                                },
                                healthPayload = health.second,
                                infoPayload = info.second,
                                statusPayload = status.second,
                            ),
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            selfTest = HostSelfTestState(
                                isTesting = false,
                                succeeded = false,
                                summary = "Gagal menghubungi server HTTPS lokal: ${error.message ?: "kesalahan TLS/jaringan"}",
                            ),
                        )
                    }
                },
            )
        }
    }

    private fun parseAndValidatePort(): Int? {
        val raw = _uiState.value.portInput
        val error = validatePortInput(raw)
        if (error != null) {
            _uiState.update { it.copy(portValidationError = error) }
            return null
        }
        val port = raw.toInt()
        _uiState.update { it.copy(portValidationError = null) }
        return port
    }

    private fun validatePortInput(raw: String): String? {
        if (raw.isBlank()) return "Port server wajib diisi."
        val parsed = raw.toIntOrNull() ?: return "Port harus berupa angka."
        if (parsed !in HostServerConstants.MIN_PORT..HostServerConstants.MAX_PORT) {
            return "Gunakan port antara ${HostServerConstants.MIN_PORT} hingga ${HostServerConstants.MAX_PORT}."
        }
        return null
    }

    private fun ensureUptimeTicker() {
        if (uptimeTickerJob?.isActive == true) return
        uptimeTickerJob = viewModelScope.launch {
            while (isActive) {
                val snapshot = serverManager.status.value
                if (!snapshot.isRunning) break
                _uiState.update { it.copy(uptimeSeconds = snapshot.uptimeSeconds()) }
                delay(1000L)
            }
        }
    }

    override fun onCleared() {
        uptimeTickerJob?.cancel()
        super.onCleared()
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return HostServerViewModel(
                        serverManager = LocalHostServerManager.getInstance(appContext),
                        startServiceAction = { ctx, port ->
                            com.example.service.HostServerForegroundService.startServer(ctx, port)
                        },
                        restartServiceAction = { ctx, port ->
                            com.example.service.HostServerForegroundService.restartServer(ctx, port)
                        },
                        stopServiceAction = { ctx ->
                            com.example.service.HostServerForegroundService.stopServer(ctx)
                        },
                    ) as T
                }
            }
        }
    }
}
