package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.auth.RemoteCallOutcome
import com.example.core.model.DeviceMode
import com.example.core.model.ParticipantCategory
import com.example.core.model.ParticipantCategoryHelper
import com.example.core.model.PregnancyFormInput
import com.example.core.participant.ClientParticipantRepository
import com.example.data.local.PosMawarDatabaseManager
import com.example.data.local.common.DuplicateParticipantException
import com.example.data.local.common.DuplicateRecordException
import com.example.data.local.host.PosMawarHostDatabase
import com.example.data.local.host.entity.AuditLogEntity
import com.example.data.local.host.entity.ExaminationEntity
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.FamilyWithParticipants
import com.example.data.local.host.entity.FollowUpEntity
import com.example.data.local.host.entity.MeasurementEntity
import com.example.data.local.host.entity.ParticipantCategoryHistoryEntity
import com.example.data.local.host.entity.ParticipantContactEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.ParticipantQrEntity
import com.example.data.local.host.entity.PregnancyEntity
import com.example.data.local.host.entity.ReferralEntity
import com.example.data.local.host.entity.VisitEntity
import com.example.data.repository.ParticipantRepository
import com.example.data.repository.QrLookupResult
import com.example.data.repository.VisitActivityRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ParticipantProfileBundle(
    val participant: ParticipantEntity,
    val family: FamilyEntity?,
    val contacts: List<ParticipantContactEntity>,
    val qrCodes: List<ParticipantQrEntity>,
    val categoryHistory: List<ParticipantCategoryHistoryEntity>,
    val visits: List<VisitEntity>,
    val measurements: List<MeasurementEntity>,
    val examinations: List<ExaminationEntity>,
    val recentAuditLogs: List<AuditLogEntity>,
    val followUps: List<FollowUpEntity> = emptyList(),
    val referrals: List<ReferralEntity> = emptyList(),
    val activePregnancy: PregnancyEntity? = null,
) {
    val activeQr: ParticipantQrEntity?
        get() = qrCodes.firstOrNull { it.isActive && !it.isDeleted }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ParticipantDirectoryViewModel(
    private val participantRepository: ParticipantRepository,
    private val visitActivityRepository: VisitActivityRepository,
    private val hostDatabaseFlow: StateFlow<PosMawarHostDatabase>? = null,
    private val clientParticipantRepository: ClientParticipantRepository? = null,
) : ViewModel() {

    private val _deviceMode = MutableStateFlow(DeviceMode.HOST)

    fun syncDeviceMode(mode: DeviceMode) {
        _deviceMode.value = mode
    }

    private fun currentParticipantRepo(): ParticipantRepository {
        return hostDatabaseFlow?.value?.let(::ParticipantRepository) ?: participantRepository
    }

    private fun currentVisitRepo(): VisitActivityRepository {
        return hostDatabaseFlow?.value?.let(::VisitActivityRepository) ?: visitActivityRepository
    }

    val activeFamilies: StateFlow<List<FamilyEntity>> = (
        hostDatabaseFlow?.flatMapLatest { db -> ParticipantRepository(db).observeActiveFamilies() }
            ?: participantRepository.observeActiveFamilies()
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeParticipants: StateFlow<List<ParticipantEntity>> = (
        hostDatabaseFlow?.flatMapLatest { db -> ParticipantRepository(db).observeActiveParticipants() }
            ?: participantRepository.observeActiveParticipants()
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val archivedParticipants: StateFlow<List<ParticipantEntity>> = (
        hostDatabaseFlow?.flatMapLatest { db -> ParticipantRepository(db).observeArchivedParticipants() }
            ?: participantRepository.observeArchivedParticipants()
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _familySearchQuery = MutableStateFlow("")
    val familySearchQuery: StateFlow<String> = _familySearchQuery.asStateFlow()

    private val _selectedCategoryFilter = MutableStateFlow<ParticipantCategory?>(null)
    val selectedCategoryFilter: StateFlow<ParticipantCategory?> = _selectedCategoryFilter.asStateFlow()

    private val _showArchived = MutableStateFlow(false)
    val showArchived: StateFlow<Boolean> = _showArchived.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _qrScanMessage = MutableStateFlow<String?>(null)
    val qrScanMessage: StateFlow<String?> = _qrScanMessage.asStateFlow()

    private val _activeQrByParticipantId = MutableStateFlow<Map<String, ParticipantQrEntity>>(emptyMap())
    val activeQrByParticipantId: StateFlow<Map<String, ParticipantQrEntity>> = _activeQrByParticipantId.asStateFlow()

    private val _isBulkQrBusy = MutableStateFlow(false)
    val isBulkQrBusy: StateFlow<Boolean> = _isBulkQrBusy.asStateFlow()

    val filteredFamilies: StateFlow<List<FamilyEntity>> = combine(
        activeFamilies,
        _familySearchQuery,
    ) { families, query ->
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) {
            families
        } else {
            families.filter { family ->
                family.headOfFamilyName.lowercase().contains(trimmed) ||
                    (family.familyCardNumber?.lowercase()?.contains(trimmed) == true) ||
                    family.address.lowercase().contains(trimmed)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredParticipants: StateFlow<List<ParticipantEntity>> = combine(
        activeParticipants,
        archivedParticipants,
        _searchQuery,
        _selectedCategoryFilter,
        _showArchived,
    ) { active, archived, query, categoryFilter, includeArchived ->
        val source = if (includeArchived) archived else active
        val q = query.trim().lowercase()
        source.filter { item ->
            val matchesCategory = categoryFilter == null || item.primaryCategory == categoryFilter.name
            val matchesQuery = q.isEmpty() ||
                item.fullName.lowercase().contains(q) ||
                item.participantCode.lowercase().contains(q)
            matchesCategory && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateFamilySearchQuery(query: String) {
        _familySearchQuery.value = query
    }

    fun selectCategoryFilter(category: ParticipantCategory?) {
        _selectedCategoryFilter.value = category
    }

    fun toggleShowArchived(show: Boolean) {
        _showArchived.value = show
    }

    fun clearErrorMessage() {
        _errorMessage.value = null
    }

    fun clearQrScanMessage() {
        _qrScanMessage.value = null
    }

    fun observeFamilyDetail(familyId: String): Flow<FamilyWithParticipants?> {
        val rawFlow = hostDatabaseFlow?.flatMapLatest { db ->
            ParticipantRepository(db).observeFamilyWithParticipants(familyId)
        } ?: participantRepository.observeFamilyWithParticipants(familyId)
        return rawFlow.map { relation ->
            relation?.copy(
                participants = relation.participants.filter { !it.isDeleted },
            )
        }
    }

    fun observeParticipantProfile(participantId: String): Flow<ParticipantProfileBundle?> {
        val allParticipantsFlow = hostDatabaseFlow?.flatMapLatest { db ->
            ParticipantRepository(db).observeAllParticipantsIncludingArchived()
        } ?: participantRepository.observeAllParticipantsIncludingArchived()

        val contactsFlow = hostDatabaseFlow?.flatMapLatest { db ->
            ParticipantRepository(db).observeContactsForParticipant(participantId)
        } ?: participantRepository.observeContactsForParticipant(participantId)

        val qrFlow = hostDatabaseFlow?.flatMapLatest { db ->
            ParticipantRepository(db).observeQrCodesForParticipant(participantId)
        } ?: participantRepository.observeQrCodesForParticipant(participantId)

        val catHistoryFlow = hostDatabaseFlow?.flatMapLatest { db ->
            ParticipantRepository(db).observeCategoryHistory(participantId)
        } ?: participantRepository.observeCategoryHistory(participantId)

        val visitsFlow = hostDatabaseFlow?.flatMapLatest { db ->
            VisitActivityRepository(db).observeVisitsForParticipant(participantId)
        } ?: visitActivityRepository.observeVisitsForParticipant(participantId)

        val measurementsFlow = hostDatabaseFlow?.flatMapLatest { db ->
            VisitActivityRepository(db).observeMeasurementsForParticipant(participantId)
        } ?: visitActivityRepository.observeMeasurementsForParticipant(participantId)

        val examinationsFlow = hostDatabaseFlow?.flatMapLatest { db ->
            VisitActivityRepository(db).observeExaminationsForParticipant(participantId)
        } ?: visitActivityRepository.observeExaminationsForParticipant(participantId)

        val followUpsFlow = hostDatabaseFlow?.flatMapLatest { db ->
            db.followUpDao().observeFollowUpsForParticipant(participantId)
        } ?: flowOf(emptyList())

        val referralsFlow = hostDatabaseFlow?.flatMapLatest { db ->
            db.followUpDao().observeReferralsForParticipant(participantId)
        } ?: flowOf(emptyList())

        val pregnancyFlow = hostDatabaseFlow?.flatMapLatest { db ->
            ParticipantRepository(db).observeActivePregnancy(participantId)
        } ?: participantRepository.observeActivePregnancy(participantId)

        val baseFlow = combine(
            allParticipantsFlow,
            activeFamilies,
            contactsFlow,
            qrFlow,
            catHistoryFlow,
        ) { allParticipants, families, contacts, qrs, history ->
            val participant = allParticipants.firstOrNull { it.participantId == participantId }
                ?: return@combine null
            val family = participant.familyId?.let { fid -> families.firstOrNull { it.familyId == fid } }
            Triple(participant, family, Triple(contacts, qrs, history))
        }

        val followUpTripleFlow = combine(followUpsFlow, referralsFlow, pregnancyFlow) { followUps, referrals, pregnancy ->
            Triple(followUps, referrals, pregnancy)
        }

        return combine(
            baseFlow,
            visitsFlow,
            measurementsFlow,
            examinationsFlow,
            followUpTripleFlow,
        ) { base, visits, measurements, examinations, followUpTriple ->
            val (participant, family, triple) = base ?: return@combine null
            val (contacts, qrs, history) = triple
            val (followUps, referrals, pregnancy) = followUpTriple
            ParticipantProfileBundle(
                participant = participant,
                family = family,
                contacts = contacts,
                qrCodes = qrs,
                categoryHistory = history,
                visits = visits,
                measurements = measurements,
                examinations = examinations,
                recentAuditLogs = emptyList(),
                followUps = followUps,
                referrals = referrals,
                activePregnancy = pregnancy,
            )
        }
    }

    suspend fun loadParticipantForEdit(participantId: String): ParticipantEntity? {
        return currentParticipantRepo().getActiveParticipant(participantId)
    }

    suspend fun loadActivePregnancyForEdit(participantId: String): PregnancyEntity? {
        return currentParticipantRepo().getActivePregnancy(participantId)
    }

    suspend fun loadPrimaryContactForParticipant(participantId: String): String {
        val details = currentParticipantRepo().getParticipantFullDetails(participantId)
        return details?.contacts?.firstOrNull { it.isPrimary && !it.isDeleted }?.contactValue.orEmpty()
    }

    fun saveFamily(
        editingFamilyId: String?,
        headOfFamilyName: String,
        address: String,
        familyCardNumber: String?,
        rt: String?,
        rw: String,
        village: String,
        onSaved: (FamilyEntity) -> Unit,
    ) {
        if (headOfFamilyName.isBlank() || address.isBlank()) {
            _errorMessage.value = "Nama kepala keluarga dan alamat wajib diisi."
            return
        }
        viewModelScope.launch {
            try {
                if (_deviceMode.value == DeviceMode.CLIENT && editingFamilyId == null && clientParticipantRepository != null) {
                    when (
                        val res = clientParticipantRepository.createFamily(
                            headOfFamilyName = headOfFamilyName,
                            address = address,
                            familyCardNumber = familyCardNumber,
                            rt = rt,
                            rw = rw,
                            village = village,
                        )
                    ) {
                        is RemoteCallOutcome.Success -> {
                            _errorMessage.value = null
                            onSaved(res.data)
                        }
                        is RemoteCallOutcome.Error -> {
                            _errorMessage.value = res.message
                        }
                    }
                    return@launch
                }
                val repo = currentParticipantRepo()
                val saved = if (editingFamilyId == null) {
                    repo.createFamily(
                        headOfFamilyName = headOfFamilyName,
                        address = address,
                        familyCardNumber = familyCardNumber,
                        rt = rt,
                        rw = rw,
                        village = village,
                    )
                } else {
                    repo.updateFamily(
                        familyId = editingFamilyId,
                        headOfFamilyName = headOfFamilyName,
                        address = address,
                        familyCardNumber = familyCardNumber,
                        rt = rt,
                        rw = rw,
                        village = village,
                    )
                }
                _errorMessage.value = null
                onSaved(saved)
            } catch (ex: DuplicateRecordException) {
                _errorMessage.value = ex.message
            } catch (ex: Exception) {
                _errorMessage.value = ex.message ?: "Gagal menyimpan data keluarga."
            }
        }
    }

    fun saveParticipant(
        editingParticipantId: String?,
        fullName: String,
        birthDate: String,
        gender: String,
        category: ParticipantCategory,
        familyId: String?,
        address: String,
        phoneNumber: String?,
        guardianName: String?,
        guardianRelationship: String? = null,
        nik: String?,
        registrationNote: String?,
        categoryChangeReason: String?,
        unknownBirthDate: Boolean = false,
        pregnancyInput: PregnancyFormInput? = null,
        onSaved: (ParticipantEntity) -> Unit,
    ) {
        val resolvedBirthDate = if (unknownBirthDate) "" else birthDate.trim()
        if (fullName.isBlank() || address.isBlank()) {
            _errorMessage.value = "Nama lengkap dan alamat wajib diisi."
            return
        }
        if (!unknownBirthDate && resolvedBirthDate.isBlank()) {
            _errorMessage.value = "Pilih tanggal lahir atau aktifkan opsi tanggal lahir belum diketahui."
            return
        }
        if (!unknownBirthDate && ParticipantCategoryHelper.parseIsoDateUtc(resolvedBirthDate) == null) {
            _errorMessage.value = "Format tanggal lahir tidak valid. Gunakan pemilih tanggal."
            return
        }
        if (!unknownBirthDate && ParticipantCategoryHelper.isFutureDate(resolvedBirthDate)) {
            _errorMessage.value = "Tanggal lahir tidak boleh berada di masa depan."
            return
        }
        if (!ParticipantCategoryHelper.isCategoryAllowedForGender(category, gender)) {
            _errorMessage.value = "Kategori ${category.title} tidak sesuai untuk jenis kelamin Laki-laki."
            return
        }
        if (category == ParticipantCategory.IBU_HAMIL &&
            pregnancyInput != null &&
            !pregnancyInput.isHphtUnknown &&
            !pregnancyInput.hphtDate.isNullOrBlank() &&
            ParticipantCategoryHelper.isFutureDate(pregnancyInput.hphtDate)
        ) {
            _errorMessage.value = "Tanggal HPHT tidak boleh berada di masa depan."
            return
        }
        viewModelScope.launch {
            try {
                if (_deviceMode.value == DeviceMode.CLIENT && editingParticipantId == null && clientParticipantRepository != null) {
                    when (
                        val res = clientParticipantRepository.registerParticipant(
                            fullName = fullName,
                            gender = gender,
                            birthDate = resolvedBirthDate,
                            category = category,
                            address = address,
                            familyId = familyId,
                            nik = nik,
                            primaryPhone = phoneNumber,
                            guardianName = guardianName,
                            guardianRelationship = guardianRelationship,
                            registrationNote = registrationNote,
                        )
                    ) {
                        is RemoteCallOutcome.Success -> {
                            _errorMessage.value = null
                            onSaved(res.data)
                        }
                        is RemoteCallOutcome.Error -> {
                            _errorMessage.value = res.message
                        }
                    }
                    return@launch
                }
                val repo = currentParticipantRepo()
                val saved = if (editingParticipantId == null) {
                    repo.registerParticipant(
                        fullName = fullName,
                        gender = gender,
                        birthDate = resolvedBirthDate,
                        category = category,
                        address = address,
                        familyId = familyId,
                        nik = nik,
                        primaryPhone = phoneNumber,
                        guardianName = guardianName,
                        guardianRelationship = guardianRelationship,
                        registrationNote = registrationNote,
                        issueQrCode = true,
                    )
                } else {
                    val updated = repo.updateParticipantProfile(
                        participantId = editingParticipantId,
                        newFullName = fullName,
                        newBirthDate = resolvedBirthDate,
                        newGender = gender,
                        newFamilyId = familyId,
                        updateFamilyAssignment = true,
                        newAddress = address,
                        newNik = nik,
                        clearNik = nik.isNullOrBlank(),
                        newCategory = category,
                        categoryChangeReason = categoryChangeReason,
                        newGuardianName = guardianName,
                        clearGuardianName = guardianName.isNullOrBlank(),
                        newGuardianRelationship = guardianRelationship,
                        clearGuardianRelationship = guardianRelationship.isNullOrBlank(),
                        newRegistrationNote = registrationNote,
                        clearRegistrationNote = registrationNote.isNullOrBlank(),
                    )
                    if (!phoneNumber.isNullOrBlank()) {
                        repo.upsertPrimaryContact(
                            participantId = updated.participantId,
                            newContactValue = phoneNumber,
                        )
                    }
                    updated
                }
                if (category == ParticipantCategory.IBU_HAMIL && pregnancyInput != null) {
                    repo.upsertActivePregnancy(
                        participantId = saved.participantId,
                        input = pregnancyInput,
                    )
                }
                _errorMessage.value = null
                onSaved(saved)
            } catch (ex: DuplicateParticipantException) {
                _errorMessage.value = ex.message
            } catch (ex: Exception) {
                _errorMessage.value = ex.message ?: "Gagal menyimpan data peserta."
            }
        }
    }

    fun changeParticipantCategory(
        participantId: String,
        newCategory: ParticipantCategory,
        reason: String,
    ) {
        viewModelScope.launch {
            runCatching {
                currentParticipantRepo().changeParticipantCategory(
                    participantId = participantId,
                    newCategory = newCategory,
                    reason = reason,
                )
            }.onFailure {
                _errorMessage.value = it.message ?: "Gagal mengubah kategori peserta."
            }
        }
    }

    fun archiveParticipant(participantId: String, reason: String) {
        viewModelScope.launch {
            currentParticipantRepo().softDeleteParticipant(
                participantId = participantId,
                reason = reason.ifBlank { "Diarsipkan oleh petugas" },
            )
        }
    }

    fun restoreParticipant(participantId: String) {
        viewModelScope.launch {
            currentParticipantRepo().restoreParticipant(participantId = participantId)
        }
    }

    fun issueOrReplaceQr(participantId: String) {
        viewModelScope.launch {
            runCatching {
                currentParticipantRepo().issueOrReplaceParticipantQr(participantId = participantId)
            }.onFailure {
                _errorMessage.value = it.message ?: "Gagal menerbitkan QR peserta."
            }
        }
    }

    fun revokeQr(participantId: String) {
        viewModelScope.launch {
            runCatching {
                currentParticipantRepo().revokeParticipantQr(participantId = participantId)
            }.onFailure {
                _errorMessage.value = it.message ?: "Gagal mencabut QR peserta."
            }
        }
    }

    fun refreshBulkQrMap() {
        viewModelScope.launch {
            runCatching {
                loadActiveQrMap()
            }.onFailure {
                _errorMessage.value = it.message ?: "Gagal memuat data QR peserta."
            }
        }
    }

    fun issueMissingParticipantQrs(
        participantIds: List<String>,
        onCompleted: (Int) -> Unit = {},
    ) {
        if (participantIds.isEmpty()) {
            onCompleted(0)
            return
        }
        viewModelScope.launch {
            _isBulkQrBusy.value = true
            try {
                val repo = currentParticipantRepo()
                var issued = 0
                for (pid in participantIds.distinct()) {
                    val result = runCatching {
                        repo.issueOrReplaceParticipantQr(
                            participantId = pid,
                            reason = "Penerbitan QR untuk cetak massal PDF A4",
                        )
                    }
                    if (result.isSuccess) issued++
                }
                loadActiveQrMap()
                onCompleted(issued)
            } finally {
                _isBulkQrBusy.value = false
            }
        }
    }

    private suspend fun loadActiveQrMap() {
        val db = hostDatabaseFlow?.value
        val qrList = db?.identityDao()?.getAllActiveQrCodes().orEmpty()
        val mapped = LinkedHashMap<String, ParticipantQrEntity>(qrList.size)
        for (qr in qrList) {
            if (qr.isActive && !qr.isDeleted && !mapped.containsKey(qr.participantId)) {
                mapped[qr.participantId] = qr
            }
        }
        _activeQrByParticipantId.value = mapped
    }

    fun lookupQrPayload(
        rawPayload: String,
        onFound: (String) -> Unit,
    ) {
        viewModelScope.launch {
            when (val result = currentParticipantRepo().findParticipantByQrPayload(rawPayload)) {
                is QrLookupResult.Found -> {
                    _qrScanMessage.value = null
                    onFound(result.participant.participantId)
                }
                QrLookupResult.HostConnectionQrDetected -> {
                    _qrScanMessage.value =
                        "QR yang dipindai adalah QR koneksi Host–Client, bukan QR identitas peserta."
                }
                QrLookupResult.NotParticipantIdentityQr -> {
                    _qrScanMessage.value =
                        "Format QR tidak dikenali sebagai QR Identitas PosMawar (harus diawali POSMAWAR:PID:)."
                }
                QrLookupResult.NotFoundOrRevoked -> {
                    _qrScanMessage.value =
                        "Peserta tidak ditemukan di database lokal atau token QR sudah dicabut."
                }
            }
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val appCtx = context.applicationContext
            val dbManager = PosMawarDatabaseManager.getInstance(appCtx)
            val db = dbManager.hostDatabase
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ParticipantDirectoryViewModel(
                        participantRepository = ParticipantRepository(db),
                        visitActivityRepository = VisitActivityRepository(db),
                        hostDatabaseFlow = dbManager.hostDatabaseFlow,
                        clientParticipantRepository = ClientParticipantRepository(appCtx),
                    ) as T
                }
            }
        }
    }
}
