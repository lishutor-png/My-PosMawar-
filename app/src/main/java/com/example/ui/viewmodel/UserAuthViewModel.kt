package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.auth.ActiveUserSessionSnapshot
import com.example.core.auth.AllowedKaderRoleOption
import com.example.core.auth.ClientUserAuthRepository
import com.example.core.auth.ClientUserSessionStore
import com.example.core.auth.PosMawarPermission
import com.example.core.auth.RemoteCallOutcome
import com.example.core.auth.RoleWithPermissionsSummary
import com.example.core.auth.UserAccountSummary
import com.example.core.auth.UserAuthAccountManager
import com.example.core.auth.UserLoginOutcome
import com.example.core.auth.UserSessionValidationOutcome
import com.example.core.hostserver.HostIdentityStore
import com.example.core.hostserver.LocalHostServerManager
import com.example.core.model.DeviceMode
import com.example.core.sync.DefaultSyncQueueRepository
import com.example.core.sync.SyncQueueRepository
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.RoleEntity
import com.example.data.local.host.entity.UserEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UserAuthUiState(
    val currentDeviceMode: DeviceMode = DeviceMode.UNCONFIGURED,
    val isLoading: Boolean = false,
    val needsInitialKetuaSetup: Boolean = false,
    val activeSession: ActiveUserSessionSnapshot? = null,
    val isIdleLocked: Boolean = false,
    val isClientPaired: Boolean = false,
    val allowedKaderRoles: List<AllowedKaderRoleOption> = emptyList(),
    val isLoadingKaderRoles: Boolean = false,
    val kaderRolesErrorMessage: String? = null,
    val selectedKaderModuleKey: String? = null,
    val users: List<UserAccountSummary> = emptyList(),
    val roles: List<RoleWithPermissionsSummary> = emptyList(),
    val securityAuditLogs: List<AuditLogEntity> = emptyList(),
    val selectedUserLogs: List<AuditLogEntity> = emptyList(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    fun hasPermission(permission: PosMawarPermission): Boolean {
        val session = activeSession ?: return false
        if (isIdleLocked) return false
        return session.hasPermission(permission)
    }
}

class UserAuthViewModel(
    private val hostUserManager: UserAuthAccountManager,
    private val clientAuthRepository: ClientUserAuthRepository,
    private val localSessionStore: ClientUserSessionStore,
    private val hostDeviceIdProvider: () -> String,
    private val syncQueueRepository: SyncQueueRepository? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        UserAuthUiState(
            activeSession = localSessionStore.load(),
            isClientPaired = clientAuthRepository.hasDevicePairing(),
        ),
    )
    val uiState: StateFlow<UserAuthUiState> = _uiState.asStateFlow()

    private var usersObserverJob: Job? = null
    private var rolesObserverJob: Job? = null
    private var auditObserverJob: Job? = null
    private var userAuditObserverJob: Job? = null

    init {
        refreshBootstrapAndSession(DeviceMode.UNCONFIGURED)
    }

    fun syncDeviceMode(mode: DeviceMode) {
        if (_uiState.value.currentDeviceMode == mode) {
            refreshBootstrapAndSession(mode)
            return
        }
        _uiState.update {
            it.copy(
                currentDeviceMode = mode,
                isClientPaired = clientAuthRepository.hasDevicePairing(),
                errorMessage = null,
            )
        }
        refreshBootstrapAndSession(mode)
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    fun refreshBootstrapAndSession(mode: DeviceMode = _uiState.value.currentDeviceMode) {
        viewModelScope.launch {
            val isClient = mode == DeviceMode.CLIENT
            val paired = clientAuthRepository.hasDevicePairing()
            if (!isClient) {
                runCatching { hostUserManager.ensureInitialAdminBootstrapIfNeeded() }
            }
            val needsSetup = if (!isClient) {
                runCatching { hostUserManager.needsInitialKetuaSetup() }.getOrDefault(false)
            } else {
                false
            }
            _uiState.update {
                it.copy(
                    currentDeviceMode = mode,
                    needsInitialKetuaSetup = needsSetup,
                    isClientPaired = paired,
                )
            }

            if (!isClient) {
                startHostObservers()
                validateStoredHostSessionIfPresent()
            } else {
                stopHostObservers()
                if (paired) {
                    loadAllowedKaderRolesForTrustedDevice()
                    if (localSessionStore.load() != null) {
                        refreshClientSessionFromHost()
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            allowedKaderRoles = emptyList(),
                            kaderRolesErrorMessage = null,
                            selectedKaderModuleKey = null,
                        )
                    }
                }
            }
        }
    }

    fun loadAllowedKaderRolesForTrustedDevice() {
        viewModelScope.launch {
            val paired = clientAuthRepository.hasDevicePairing()
            if (!paired) {
                _uiState.update {
                    it.copy(
                        isClientPaired = false,
                        isLoadingKaderRoles = false,
                        allowedKaderRoles = emptyList(),
                        kaderRolesErrorMessage = null,
                    )
                }
                return@launch
            }
            _uiState.update {
                it.copy(
                    isClientPaired = true,
                    isLoadingKaderRoles = true,
                    kaderRolesErrorMessage = null,
                )
            }
            when (val res = clientAuthRepository.fetchAllowedKaderRoles()) {
                is RemoteCallOutcome.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoadingKaderRoles = false,
                            allowedKaderRoles = res.data,
                            kaderRolesErrorMessage = null,
                        )
                    }
                }
                is RemoteCallOutcome.Error -> {
                    _uiState.update { state ->
                        state.copy(
                            isLoadingKaderRoles = false,
                            allowedKaderRoles = emptyList(),
                            kaderRolesErrorMessage = res.message,
                            activeSession = if (res.httpStatusCode == 401 || res.httpStatusCode == 403) null else state.activeSession,
                        )
                    }
                }
            }
        }
    }

    fun selectKaderRoleModule(moduleKey: String, onSuccess: (ActiveUserSessionSnapshot) -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    statusMessage = null,
                )
            }
            when (val res = clientAuthRepository.openKaderRoleSession(moduleKey)) {
                is RemoteCallOutcome.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            activeSession = res.data,
                            isIdleLocked = false,
                            selectedKaderModuleKey = moduleKey,
                            statusMessage = null,
                        )
                    }
                    onSuccess(res.data)
                }
                is RemoteCallOutcome.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = res.message,
                            kaderRolesErrorMessage = res.message,
                        )
                    }
                }
            }
        }
    }

    fun setupInitialKetua(
        username: String,
        fullName: String,
        nickname: String?,
        phoneNumber: String?,
        pin: String,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val created = hostUserManager.bootstrapInitialKetua(
                    username = username,
                    fullName = fullName,
                    pin = pin,
                    nickname = nickname,
                    phoneNumber = phoneNumber,
                )
                val hostDeviceId = hostDeviceIdProvider()
                when (
                    val loginRes = hostUserManager.loginUser(
                        username = created.user.username,
                        pin = pin,
                        deviceId = hostDeviceId,
                        authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
                        clientIp = "127.0.0.1",
                    )
                ) {
                    is UserLoginOutcome.Success -> {
                        val snapshot = toSessionSnapshot(loginRes)
                        localSessionStore.save(snapshot)
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                needsInitialKetuaSetup = false,
                                activeSession = snapshot,
                                isIdleLocked = false,
                                statusMessage = "Akun Ketua Posyandu '${snapshot.fullName}' siap digunakan.",
                            )
                        }
                        startHostObservers()
                    }
                    is UserLoginOutcome.Failed -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                needsInitialKetuaSetup = false,
                                errorMessage = loginRes.message,
                            )
                        }
                    }
                }
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = ex.message ?: "Gagal menyiapkan akun Ketua Posyandu.",
                    )
                }
            }
        }
    }

    fun login(username: String, pin: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            val mode = _uiState.value.currentDeviceMode
            if (mode == DeviceMode.CLIENT) {
                when (val res = clientAuthRepository.login(username, pin)) {
                    is RemoteCallOutcome.Success -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                activeSession = res.data,
                                isIdleLocked = false,
                                statusMessage = "Masuk sebagai ${res.data.fullName} (${res.data.roleDisplayName}).",
                            )
                        }
                        loadClientAuthorizedManagementData(res.data)
                        onSuccess()
                    }
                    is RemoteCallOutcome.Error -> {
                        _uiState.update {
                            it.copy(isLoading = false, errorMessage = res.message)
                        }
                    }
                }
            } else {
                val hostDeviceId = hostDeviceIdProvider()
                when (
                    val res = hostUserManager.loginUser(
                        username = username,
                        pin = pin,
                        deviceId = hostDeviceId,
                        authChannel = UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL,
                        clientIp = "127.0.0.1",
                    )
                ) {
                    is UserLoginOutcome.Success -> {
                        val snapshot = toSessionSnapshot(res)
                        localSessionStore.save(snapshot)
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                activeSession = snapshot,
                                isIdleLocked = false,
                                statusMessage = "Masuk sebagai ${snapshot.fullName} (${snapshot.roleDisplayName}).",
                            )
                        }
                        startHostObservers()
                        onSuccess()
                    }
                    is UserLoginOutcome.Failed -> {
                        _uiState.update {
                            it.copy(isLoading = false, errorMessage = res.message)
                        }
                    }
                }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val current = _uiState.value.activeSession
            if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) {
                clientAuthRepository.logout()
            } else {
                hostUserManager.logoutByToken(current?.sessionToken)
                localSessionStore.clear()
            }
            runCatching {
                syncQueueRepository?.handleUserLogoutPreservingQueue(current?.userId)
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    activeSession = null,
                    isIdleLocked = false,
                    selectedKaderModuleKey = null,
                    users = if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) emptyList() else it.users,
                    roles = if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) emptyList() else it.roles,
                    securityAuditLogs = if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) emptyList() else it.securityAuditLogs,
                    statusMessage = "Anda telah keluar akun. Pairing perangkat tetap tersimpan.",
                )
            }
        }
    }

    fun lockSessionForIdleTest() {
        if (_uiState.value.activeSession != null) {
            _uiState.update {
                it.copy(
                    isIdleLocked = true,
                    statusMessage = "Sesi dikunci sementara untuk melindungi akun.",
                )
            }
        }
    }

    fun unlockWithPin(pin: String) {
        val current = _uiState.value.activeSession ?: return
        login(current.username, pin)
    }

    fun checkIdleTimeout() {
        val current = _uiState.value.activeSession ?: return
        val now = clock()
        if (now - current.lastActivityAtEpochMs > current.idleTimeoutMs) {
            _uiState.update {
                it.copy(
                    isIdleLocked = true,
                    errorMessage = "Sesi login dikunci karena tidak aktif. Masukkan PIN untuk melanjutkan.",
                )
            }
        }
    }

    fun refreshSessionAndPermissions() {
        viewModelScope.launch {
            if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) {
                refreshClientSessionFromHost()
            } else {
                validateStoredHostSessionIfPresent()
            }
        }
    }

    fun changeOwnPin(currentPin: String, newPin: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            val session = _uiState.value.activeSession ?: return@launch
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientAuthRepository.changeOwnPin(currentPin, newPin)) {
                    is RemoteCallOutcome.Success -> {
                        _uiState.update { it.copy(isLoading = false, statusMessage = res.data) }
                        onSuccess()
                    }
                    is RemoteCallOutcome.Error -> {
                        _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                    }
                }
            } else {
                try {
                    hostUserManager.changeOwnPin(
                        sessionToken = session.sessionToken,
                        currentPin = currentPin,
                        newPin = newPin,
                    )
                    _uiState.update {
                        it.copy(isLoading = false, statusMessage = "PIN akun Anda berhasil diubah.")
                    }
                    onSuccess()
                } catch (ex: Throwable) {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal mengganti PIN.")
                    }
                }
            }
        }
    }

    fun changeOwnPassword(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val session = _uiState.value.activeSession ?: run {
                _uiState.update { it.copy(errorMessage = "Silakan masuk terlebih dahulu.") }
                return@launch
            }
            if (currentPassword.isEmpty()) {
                _uiState.update { it.copy(errorMessage = "Masukkan password saat ini terlebih dahulu.") }
                return@launch
            }
            if (newPassword != confirmPassword) {
                _uiState.update { it.copy(errorMessage = "Konfirmasi password baru tidak cocok.") }
                return@launch
            }
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientAuthRepository.changeOwnPassword(currentPassword, newPassword)) {
                    is RemoteCallOutcome.Success -> {
                        val updatedSession = session.copy(mustChangePassword = false)
                        localSessionStore.save(updatedSession)
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                activeSession = updatedSession,
                                statusMessage = res.data,
                            )
                        }
                        onSuccess()
                    }
                    is RemoteCallOutcome.Error -> {
                        _uiState.update {
                            it.copy(isLoading = false, errorMessage = res.message)
                        }
                    }
                }
            } else {
                try {
                    hostUserManager.changeOwnPassword(
                        sessionToken = session.sessionToken,
                        currentPassword = currentPassword,
                        newPassword = newPassword,
                    )
                    val updatedSession = session.copy(mustChangePassword = false)
                    localSessionStore.save(updatedSession)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            activeSession = updatedSession,
                            statusMessage = "Password berhasil diperbarui.",
                        )
                    }
                    onSuccess()
                } catch (ex: Throwable) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = ex.message ?: "Gagal memperbarui password.",
                        )
                    }
                }
            }
        }
    }

    fun changeOwnUsername(
        currentPassword: String,
        newUsername: String,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val session = _uiState.value.activeSession ?: run {
                _uiState.update { it.copy(errorMessage = "Silakan masuk terlebih dahulu.") }
                return@launch
            }
            if (currentPassword.isEmpty()) {
                _uiState.update { it.copy(errorMessage = "Masukkan password saat ini untuk mengonfirmasi perubahan username.") }
                return@launch
            }
            val cleaned = newUsername.trim()
            if (cleaned.length < 3) {
                _uiState.update { it.copy(errorMessage = "Username baru minimal 3 karakter.") }
                return@launch
            }
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) {
                when (val res = clientAuthRepository.changeOwnUsername(currentPassword, cleaned)) {
                    is RemoteCallOutcome.Success -> {
                        val updatedSession = session.copy(username = res.data)
                        localSessionStore.save(updatedSession)
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                activeSession = updatedSession,
                                statusMessage = "Username berhasil diperbarui menjadi '@${res.data}'.",
                            )
                        }
                        onSuccess()
                    }
                    is RemoteCallOutcome.Error -> {
                        _uiState.update {
                            it.copy(isLoading = false, errorMessage = res.message)
                        }
                    }
                }
            } else {
                try {
                    val updated = hostUserManager.changeOwnUsername(
                        sessionToken = session.sessionToken,
                        currentPassword = currentPassword,
                        newUsername = cleaned,
                    )
                    val updatedSession = session.copy(username = updated.user.username)
                    localSessionStore.save(updatedSession)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            activeSession = updatedSession,
                            statusMessage = "Username berhasil diperbarui menjadi '@${updated.user.username}'.",
                        )
                    }
                    onSuccess()
                } catch (ex: Throwable) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = ex.message ?: "Gagal memperbarui username.",
                        )
                    }
                }
            }
        }
    }

    fun updateOwnProfile(fullName: String, nickname: String?, phoneNumber: String?, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            val session = _uiState.value.activeSession ?: return@launch
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = "Perubahan profil langsung dilakukan melalui Host saat mode sinkronisasi tersedia.")
                    }
                    return@launch
                }
                val updated = hostUserManager.updateOwnProfile(
                    sessionToken = session.sessionToken,
                    fullName = fullName,
                    nickname = nickname,
                    phoneNumber = phoneNumber,
                )
                val nextSession = session.copy(
                    fullName = updated.user.fullName,
                    nickname = updated.user.nickname,
                    phoneNumber = updated.user.phoneNumber,
                )
                localSessionStore.save(nextSession)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        activeSession = nextSession,
                        statusMessage = "Profil akun Anda diperbarui.",
                    )
                }
                onSuccess()
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal memperbarui profil.")
                }
            }
        }
    }

    fun saveUser(
        editingUserId: String?,
        username: String,
        fullName: String,
        nickname: String?,
        phoneNumber: String?,
        roleCode: String,
        initialPin: String,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val session = _uiState.value.activeSession
            if (session == null) {
                _uiState.update { it.copy(errorMessage = "Silakan login terlebih dahulu untuk mengelola pengguna.") }
                return@launch
            }
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) {
                    if (editingUserId == null) {
                        when (
                            val res = clientAuthRepository.createUser(
                                username = username,
                                fullName = fullName,
                                nickname = nickname,
                                phoneNumber = phoneNumber,
                                roleCode = roleCode,
                                initialPin = initialPin,
                            )
                        ) {
                            is RemoteCallOutcome.Success -> {
                                loadClientAuthorizedManagementData(session)
                                _uiState.update {
                                    it.copy(isLoading = false, statusMessage = "Akun '${res.data.fullName}' berhasil dibuat.")
                                }
                                onSuccess()
                            }
                            is RemoteCallOutcome.Error -> {
                                _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                            }
                        }
                    } else {
                        _uiState.update { it.copy(isLoading = false, errorMessage = "Pengeditan detail akun dilakukan di perangkat Host.") }
                    }
                    return@launch
                }

                if (editingUserId == null) {
                    val created = hostUserManager.createUser(
                        actorSessionToken = session.sessionToken,
                        username = username,
                        fullName = fullName,
                        nickname = nickname,
                        phoneNumber = phoneNumber,
                        roleCode = roleCode,
                        initialPin = initialPin,
                    )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Akun '${created.user.fullName}' berhasil ditambahkan.",
                        )
                    }
                } else {
                    val updated = hostUserManager.updateUserIdentityAndRole(
                        actorSessionToken = session.sessionToken,
                        targetUserId = editingUserId,
                        fullName = fullName,
                        nickname = nickname,
                        phoneNumber = phoneNumber,
                        newRoleCode = roleCode,
                    )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Data akun '${updated.user.fullName}' diperbarui.",
                        )
                    }
                    if (editingUserId == session.userId) {
                        validateStoredHostSessionIfPresent()
                    }
                }
                onSuccess()
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal menyimpan akun pengguna.")
                }
            }
        }
    }

    fun toggleUserActiveStatus(targetUserId: String, nextActive: Boolean, reason: String = "") {
        viewModelScope.launch {
            val session = _uiState.value.activeSession ?: return@launch
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val updated = hostUserManager.setUserActiveStatus(
                    actorSessionToken = session.sessionToken,
                    targetUserId = targetUserId,
                    isActive = nextActive,
                    reason = reason,
                )
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = if (nextActive) {
                            "Akun '${updated.user.fullName}' diaktifkan."
                        } else {
                            "Akun '${updated.user.fullName}' dinonaktifkan dan seluruh sesinya dicabut."
                        },
                    )
                }
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal mengubah status akun.")
                }
            }
        }
    }

    fun resetUserPin(targetUserId: String, newPin: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            val session = _uiState.value.activeSession ?: return@launch
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) {
                    when (val res = clientAuthRepository.resetUserPin(targetUserId, newPin)) {
                        is RemoteCallOutcome.Success -> {
                            _uiState.update { it.copy(isLoading = false, statusMessage = res.data) }
                            onSuccess()
                        }
                        is RemoteCallOutcome.Error -> {
                            _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                        }
                    }
                    return@launch
                }
                val updated = hostUserManager.resetUserPinByAuthorizedActor(
                    actorSessionToken = session.sessionToken,
                    targetUserId = targetUserId,
                    newPin = newPin,
                )
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "PIN '${updated.user.fullName}' direset dan sesi lamanya dihentikan.",
                    )
                }
                onSuccess()
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal mereset PIN pengguna.")
                }
            }
        }
    }

    fun setUserPermissionOverride(
        targetUserId: String,
        permissionCode: String,
        effect: String?,
        reason: String? = null,
    ) {
        viewModelScope.launch {
            val session = _uiState.value.activeSession ?: return@launch
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val updated = hostUserManager.setUserPermissionOverride(
                    actorSessionToken = session.sessionToken,
                    targetUserId = targetUserId,
                    permissionCode = permissionCode,
                    effect = effect,
                    reason = reason,
                )
                if (targetUserId == session.userId) {
                    validateStoredHostSessionIfPresent()
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "Hak akses khusus '${updated.user.fullName}' diperbarui.",
                    )
                }
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal mengatur hak akses khusus.")
                }
            }
        }
    }

    fun createCustomRole(
        roleCode: String,
        displayName: String,
        description: String,
        permissionCodes: Set<String>,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val session = _uiState.value.activeSession ?: return@launch
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val created = hostUserManager.createCustomRole(
                    actorSessionToken = session.sessionToken,
                    roleCodeRaw = roleCode,
                    displayName = displayName,
                    description = description,
                    permissionCodes = permissionCodes,
                )
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "Peran '${created.role.displayName}' berhasil dibuat.",
                    )
                }
                onSuccess()
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal membuat peran baru.")
                }
            }
        }
    }

    fun updateRolePermissions(
        roleCode: String,
        permissionCodes: Set<String>,
        newDisplayName: String? = null,
        newDescription: String? = null,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val session = _uiState.value.activeSession ?: return@launch
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                val updated = hostUserManager.updateRolePermissions(
                    actorSessionToken = session.sessionToken,
                    roleCode = roleCode,
                    permissionCodes = permissionCodes,
                    newDisplayName = newDisplayName,
                    newDescription = newDescription,
                )
                validateStoredHostSessionIfPresent()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "Hak akses peran '${updated.role.displayName}' diperbarui dan langsung berlaku.",
                    )
                }
                onSuccess()
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal memperbarui hak akses peran.")
                }
            }
        }
    }

    fun deleteCustomRole(roleCode: String) {
        viewModelScope.launch {
            val session = _uiState.value.activeSession ?: return@launch
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            try {
                hostUserManager.deleteCustomRole(
                    actorSessionToken = session.sessionToken,
                    roleCode = roleCode,
                )
                _uiState.update {
                    it.copy(isLoading = false, statusMessage = "Peran khusus berhasil dihapus.")
                }
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = ex.message ?: "Gagal menghapus peran.")
                }
            }
        }
    }

    fun observeLogsForUser(userId: String) {
        userAuditObserverJob?.cancel()
        if (_uiState.value.currentDeviceMode == DeviceMode.CLIENT) {
            _uiState.update {
                it.copy(
                    selectedUserLogs = it.securityAuditLogs.filter { l ->
                        l.actorUserId == userId || l.recordId == userId
                    },
                )
            }
            return
        }
        userAuditObserverJob = viewModelScope.launch {
            hostUserManager.observeAuditLogsForUser(userId)
                .catch { }
                .collect { logs ->
                    _uiState.update { it.copy(selectedUserLogs = logs) }
                }
        }
    }

    private fun startHostObservers() {
        if (usersObserverJob == null) {
            usersObserverJob = viewModelScope.launch {
                hostUserManager.observeUsersWithDetails()
                    .catch { }
                    .collect { users ->
                        _uiState.update { it.copy(users = users) }
                    }
            }
        }
        if (rolesObserverJob == null) {
            rolesObserverJob = viewModelScope.launch {
                hostUserManager.observeRolesWithPermissions()
                    .catch { }
                    .collect { roles ->
                        _uiState.update { it.copy(roles = roles) }
                    }
            }
        }
        if (auditObserverJob == null) {
            auditObserverJob = viewModelScope.launch {
                hostUserManager.observeUserSecurityAuditLogs()
                    .catch { }
                    .collect { logs ->
                        _uiState.update { it.copy(securityAuditLogs = logs) }
                    }
            }
        }
    }

    private fun stopHostObservers() {
        usersObserverJob?.cancel()
        usersObserverJob = null
        rolesObserverJob?.cancel()
        rolesObserverJob = null
        auditObserverJob?.cancel()
        auditObserverJob = null
    }

    private suspend fun validateStoredHostSessionIfPresent() {
        val stored = localSessionStore.load()
        if (stored == null) {
            _uiState.update { it.copy(activeSession = null, isIdleLocked = false) }
            return
        }
        if (stored.authChannel != UserAuthAccountManager.AUTH_CHANNEL_HOST_LOCAL) {
            return
        }
        when (val res = hostUserManager.validateSessionToken(stored.sessionToken, touchActivity = false)) {
            is UserSessionValidationOutcome.Valid -> {
                val refreshed = ActiveUserSessionSnapshot(
                    sessionToken = stored.sessionToken,
                    sessionId = res.session.sessionId,
                    userId = res.user.userId,
                    username = res.user.username,
                    fullName = res.user.fullName,
                    nickname = res.user.nickname,
                    phoneNumber = res.user.phoneNumber,
                    roleCode = res.permissions.roleCode,
                    roleDisplayName = res.permissions.roleDisplayName,
                    hierarchyLevel = res.permissions.hierarchyLevel,
                    effectivePermissions = res.permissions.effectivePermissions,
                    boundDeviceId = res.session.deviceId,
                    authChannel = res.session.authChannel,
                    issuedAtEpochMs = res.session.issuedAt,
                    lastActivityAtEpochMs = res.session.lastActivityAt,
                    idleTimeoutMs = res.session.idleTimeoutMs,
                    expiresAtEpochMs = res.session.expiresAt,
                    mustChangePassword = res.mustChangePassword,
                )
                localSessionStore.save(refreshed)
                _uiState.update { it.copy(activeSession = refreshed, isIdleLocked = false) }
            }
            is UserSessionValidationOutcome.Invalid -> {
                if (res.errorCode == "USER_SESSION_IDLE_LOCKED") {
                    _uiState.update {
                        it.copy(
                            isIdleLocked = true,
                            errorMessage = res.message,
                        )
                    }
                } else {
                    localSessionStore.clear()
                    _uiState.update {
                        it.copy(
                            activeSession = null,
                            isIdleLocked = false,
                            errorMessage = res.message,
                        )
                    }
                }
            }
        }
    }

    private suspend fun refreshClientSessionFromHost() {
        when (val res = clientAuthRepository.refreshSessionFromHost()) {
            is RemoteCallOutcome.Success -> {
                _uiState.update {
                    it.copy(
                        activeSession = res.data,
                        isIdleLocked = false,
                    )
                }
                loadClientAuthorizedManagementData(res.data)
            }
            is RemoteCallOutcome.Error -> {
                if (res.httpStatusCode == 401 || res.httpStatusCode == 403) {
                    _uiState.update {
                        it.copy(
                            activeSession = null,
                            isIdleLocked = false,
                            users = emptyList(),
                            roles = emptyList(),
                            securityAuditLogs = emptyList(),
                            errorMessage = res.message,
                        )
                    }
                }
            }
        }
    }

    private suspend fun loadClientAuthorizedManagementData(session: ActiveUserSessionSnapshot) {
        if (session.hasPermission(PosMawarPermission.USERS_VIEW)) {
            val usersRes = clientAuthRepository.fetchUsers()
            if (usersRes is RemoteCallOutcome.Success) {
                val mapped = usersRes.data.map { item ->
                    UserAccountSummary(
                        user = UserEntity(
                            userId = item.userId,
                            username = item.username,
                            fullName = item.fullName,
                            roleCode = item.roleCode,
                            isActive = item.isActive,
                            createdAt = 0L,
                            updatedAt = 0L,
                            nickname = item.nickname,
                            phoneNumber = item.phoneNumber,
                            lastActiveAt = item.lastActiveAt,
                        ),
                        roleDisplayName = item.roleDisplayName,
                        hierarchyLevel = item.hierarchyLevel,
                        effectivePermissions = item.effectivePermissions,
                        activeSessionCount = item.activeSessionCount,
                        userOverrides = emptyList(),
                    )
                }
                _uiState.update { it.copy(users = mapped) }
            }
        } else {
            _uiState.update { it.copy(users = emptyList()) }
        }

        if (session.hasPermission(PosMawarPermission.ROLES_MANAGE) ||
            session.hasPermission(PosMawarPermission.USERS_VIEW)
        ) {
            val rolesRes = clientAuthRepository.fetchRoles()
            if (rolesRes is RemoteCallOutcome.Success) {
                val mappedRoles = rolesRes.data.map { r ->
                    RoleWithPermissionsSummary(
                        role = RoleEntity(
                            roleCode = r.roleCode,
                            displayName = r.displayName,
                            description = r.description,
                            isSystemRole = r.isSystemRole,
                            hierarchyLevel = r.hierarchyLevel,
                            createdAt = 0L,
                            updatedAt = 0L,
                        ),
                        permissionCodes = r.permissionCodes,
                        assignedUserCount = r.assignedUserCount,
                    )
                }
                _uiState.update { it.copy(roles = mappedRoles) }
            }
        } else {
            _uiState.update { it.copy(roles = emptyList()) }
        }

        if (session.hasPermission(PosMawarPermission.AUDIT_VIEW)) {
            val auditRes = clientAuthRepository.fetchUserAuditLogs()
            if (auditRes is RemoteCallOutcome.Success) {
                val mappedLogs = auditRes.data.map { l ->
                    AuditLogEntity(
                        auditId = l.auditId,
                        tableName = l.tableName,
                        recordId = l.recordId,
                        action = l.action,
                        actorUserId = l.actorUserId,
                        actorDeviceId = l.actorDeviceId,
                        summary = l.summary,
                        createdAt = l.createdAt,
                    )
                }
                _uiState.update { it.copy(securityAuditLogs = mappedLogs) }
            }
        } else {
            _uiState.update { it.copy(securityAuditLogs = emptyList()) }
        }
    }

    private fun toSessionSnapshot(outcome: UserLoginOutcome.Success): ActiveUserSessionSnapshot {
        return ActiveUserSessionSnapshot(
            sessionToken = outcome.sessionToken,
            sessionId = outcome.session.sessionId,
            userId = outcome.user.userId,
            username = outcome.user.username,
            fullName = outcome.user.fullName,
            nickname = outcome.user.nickname,
            phoneNumber = outcome.user.phoneNumber,
            roleCode = outcome.permissions.roleCode,
            roleDisplayName = outcome.permissions.roleDisplayName,
            hierarchyLevel = outcome.permissions.hierarchyLevel,
            effectivePermissions = outcome.permissions.effectivePermissions,
            boundDeviceId = outcome.session.deviceId,
            authChannel = outcome.session.authChannel,
            issuedAtEpochMs = outcome.session.issuedAt,
            lastActivityAtEpochMs = outcome.session.lastActivityAt,
            idleTimeoutMs = outcome.session.idleTimeoutMs,
            expiresAtEpochMs = outcome.session.expiresAt,
            mustChangePassword = outcome.mustChangePassword,
        )
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val appCtx = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val serverMgr = LocalHostServerManager.getInstance(appCtx)
                    val identityStore = HostIdentityStore(appCtx)
                    return UserAuthViewModel(
                        hostUserManager = serverMgr.userAuthManager,
                        clientAuthRepository = ClientUserAuthRepository(appCtx),
                        localSessionStore = ClientUserSessionStore(appCtx),
                        hostDeviceIdProvider = { identityStore.getOrCreateHostId() },
                        syncQueueRepository = DefaultSyncQueueRepository(appCtx),
                    ) as T
                }
            }
        }
    }
}
