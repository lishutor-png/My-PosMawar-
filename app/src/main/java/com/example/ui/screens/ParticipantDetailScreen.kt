package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PregnantWoman
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.model.ParticipantCategory
import com.example.core.model.ParticipantCategoryHelper
import com.example.core.model.PosyanduIdentityData
import com.example.core.qr.ParticipantQrCardData
import com.example.core.qr.ParticipantQrCardExporter
import com.example.data.local.common.DatabaseConstants
import com.example.ui.components.BadgeTone
import com.example.ui.components.ParticipantQrActionSection
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.followUpPriorityBadgeTone
import com.example.ui.components.followUpStatusBadgeTone
import com.example.ui.components.referralStatusBadgeTone
import com.example.ui.viewmodel.ParticipantProfileBundle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParticipantDetailScreen(
    bundle: ParticipantProfileBundle?,
    onBack: () -> Unit,
    onEditParticipant: (String) -> Unit,
    onOpenFamilyDetail: (String) -> Unit,
    onChangeCategory: (participantId: String, newCategory: ParticipantCategory, reason: String) -> Unit,
    onIssueOrReplaceQr: (String) -> Unit,
    onRevokeQr: (String) -> Unit,
    onArchiveParticipant: (participantId: String, reason: String) -> Unit,
    onRestoreParticipant: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenMeasurementHistory: ((String) -> Unit)? = null,
    onOpenExaminationHistory: ((String) -> Unit)? = null,
    onOpenServiceHistory: ((String) -> Unit)? = null,
    onOpenFollowUpHistory: ((String) -> Unit)? = null,
    onCreateFollowUp: ((String) -> Unit)? = null,
    onCreateReferral: ((String) -> Unit)? = null,
    onOpenFollowUpDetail: ((String) -> Unit)? = null,
    onOpenReferralDetail: ((String) -> Unit)? = null,
    posyanduIdentity: PosyanduIdentityData? = null,
) {
    var showCategoryDialog by remember { mutableStateOf(false) }
    var showArchiveDialog by remember { mutableStateOf(false) }
    var followUpStatusFilter by remember { mutableStateOf<String?>(null) }
    var followUpCategoryFilter by remember { mutableStateOf<String?>(null) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = bundle?.participant?.fullName ?: "Profil Peserta",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (bundle != null) {
                            Text(
                                text = bundle.participant.participantCode,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("participant_detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.cd_back_button),
                        )
                    }
                },
                actions = {
                    if (bundle != null && !bundle.participant.isDeleted) {
                        IconButton(
                            onClick = { onEditParticipant(bundle.participant.participantId) },
                            modifier = Modifier.testTag("edit_participant_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = "Edit Peserta",
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (bundle == null) {
                EmptyDirectoryCard(
                    icon = Icons.Outlined.Person,
                    title = "Peserta Tidak Ditemukan",
                    description = "Data peserta tidak tersedia di database lokal.",
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                val p = bundle.participant
                val primaryCategory = ParticipantCategory.entries.firstOrNull {
                    it.name == p.primaryCategory
                }
                val primaryContact = bundle.contacts.firstOrNull { it.isPrimary }?.contactValue
                    ?: bundle.contacts.firstOrNull()?.contactValue

                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 780.dp)
                        .fillMaxSize()
                        .testTag("participant_detail_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // 1. IDENTITAS
                    item {
                        ProfileSectionCard(
                            title = "Identitas Peserta",
                            icon = Icons.Outlined.Person,
                            badgeText = if (p.isDeleted) "ARSIP" else p.status,
                            badgeTone = if (p.isDeleted) BadgeTone.DEMO else BadgeTone.SUCCESS,
                        ) {
                            InfoPairRow("ID Permanen", p.participantId)
                            InfoPairRow("Kode Peserta", p.participantCode)
                            InfoPairRow("Nama Lengkap", p.fullName)
                            InfoPairRow(
                                "Tanggal Lahir",
                                ParticipantCategoryHelper.formatIsoToIndonesianDisplay(p.birthDate),
                            )
                            InfoPairRow(
                                "Jenis Kelamin",
                                if (p.gender == "L") "Laki-laki" else "Perempuan",
                            )
                            InfoPairRow("NIK", p.nikNormalized ?: "Tidak dicantumkan")
                            InfoPairRow("Alamat", p.address)
                            InfoPairRow("Kontak", primaryContact ?: "Belum dicatat")
                            InfoPairRow("Nama Wali", p.guardianName ?: "-")
                            InfoPairRow("Hubungan Wali", p.guardianRelationship ?: "-")
                        }
                    }

                    // 1B. DATA KEHAMILAN (bila tercatat atau kategori IBU_HAMIL)
                    if (bundle.activePregnancy != null || primaryCategory == ParticipantCategory.IBU_HAMIL) {
                        item {
                            val preg = bundle.activePregnancy
                            val parsed = ParticipantCategoryHelper.parsePregnancyRiskNote(preg?.riskNote)
                            val gestational = preg?.hphtDate?.let {
                                ParticipantCategoryHelper.calculateGestationalAge(it)
                            }
                            ProfileSectionCard(
                                title = "Data Kehamilan",
                                icon = Icons.Outlined.PregnantWoman,
                                badgeText = preg?.pregnancyStatus ?: "BELUM DIISI",
                                badgeTone = if (preg != null) BadgeTone.PRIMARY else BadgeTone.WARNING,
                            ) {
                                if (preg == null) {
                                    Text(
                                        text = "Data kehamilan belum dilengkapi. Gunakan tombol Edit Peserta untuk menambahkan status kehamilan, HPHT, atau catatan bidan.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    InfoPairRow("Status Kehamilan", preg.pregnancyStatus)
                                    InfoPairRow(
                                        "HPHT",
                                        if (preg.hphtDate.isNullOrBlank()) {
                                            "Belum diketahui"
                                        } else {
                                            ParticipantCategoryHelper.formatIsoToIndonesianDisplay(preg.hphtDate)
                                        },
                                    )
                                    InfoPairRow(
                                        "Perkiraan HPL",
                                        if (preg.estimatedDueDate.isNullOrBlank()) {
                                            "Belum ditetapkan"
                                        } else {
                                            ParticipantCategoryHelper.formatIsoToIndonesianDisplay(preg.estimatedDueDate)
                                        },
                                    )
                                    val ageText = when {
                                        gestational != null -> gestational.displayLabel
                                        parsed.gestationalAgeNote.isNotBlank() -> parsed.gestationalAgeNote
                                        else -> "Belum tersedia"
                                    }
                                    InfoPairRow("Perkiraan Usia Kehamilan", ageText)
                                    if (parsed.dataSource.isNotBlank()) {
                                        InfoPairRow("Sumber Data / Nakes", parsed.dataSource)
                                    }
                                    if (parsed.note.isNotBlank()) {
                                        InfoPairRow("Catatan Kehamilan", parsed.note)
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Perkiraan HPL dan usia kehamilan hanya alat bantu administratif, bukan diagnosis medis.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    // 2. KELUARGA
                    item {
                        ProfileSectionCard(
                            title = "Keluarga",
                            icon = Icons.Outlined.FamilyRestroom,
                        ) {
                            val fam = bundle.family
                            if (fam == null) {
                                Text(
                                    text = "Peserta belum terhubung ke kartu keluarga.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                InfoPairRow("Kepala Keluarga", fam.headOfFamilyName)
                                InfoPairRow("Nomor KK", fam.familyCardNumber ?: "Tidak dicantumkan")
                                InfoPairRow("Alamat KK", "${fam.address}, ${fam.rw}, ${fam.village}")
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = { onOpenFamilyDetail(fam.familyId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("open_linked_family_button"),
                                ) {
                                    Text("Lihat Detail Keluarga")
                                }
                            }
                        }
                    }

                    // 3. KATEGORI & RIWAYAT KATEGORI
                    item {
                        ProfileSectionCard(
                            title = "Kategori & Perjalanan Sasaran",
                            icon = Icons.Outlined.Category,
                            badgeText = primaryCategory?.shortLabel ?: p.primaryCategory,
                            badgeTone = BadgeTone.ROSE,
                        ) {
                            Text(
                                text = "Perubahan kategori tidak membuat peserta baru dan tidak menghapus riwayat kunjungan/pemeriksaan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            if (!p.isDeleted) {
                                OutlinedButton(
                                    onClick = { showCategoryDialog = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("change_category_button"),
                                ) {
                                    Text("Ubah Kategori Peserta")
                                }
                            }
                            if (bundle.categoryHistory.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Riwayat Kategori:",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                bundle.categoryHistory.forEach { hist ->
                                    val catTitle = ParticipantCategory.entries
                                        .firstOrNull { it.name == hist.categoryCode }?.title
                                        ?: hist.categoryCode
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = catTitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = "${formatEpochDate(hist.effectiveFrom)} • ${hist.changeReason ?: "-"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        PosMawarBadge(
                                            text = if (hist.isActive) "AKTIF" else "SELESAI",
                                            tone = if (hist.isActive) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. QR PESERTA
                    item {
                        ProfileSectionCard(
                            title = "QR Identitas Peserta",
                            icon = Icons.Outlined.QrCode2,
                            badgeText = if (bundle.activeQr != null) "QR AKTIF" else "BELUM ADA / DICABUT",
                            badgeTone = if (bundle.activeQr != null) BadgeTone.PRIMARY else BadgeTone.NEUTRAL,
                        ) {
                            val activeQr = bundle.activeQr
                            if (activeQr != null) {
                                val rtRwLabel = ParticipantQrCardExporter.formatRtRwLabel(
                                    rt = bundle.family?.rt ?: posyanduIdentity?.rt,
                                    rw = bundle.family?.rw ?: posyanduIdentity?.rw,
                                    fallbackAddress = bundle.family?.address ?: p.address,
                                )
                                val cardData = ParticipantQrCardData(
                                    participantId = p.participantId,
                                    qrPayload = activeQr.qrToken,
                                    fullName = p.fullName,
                                    rtRwLabel = rtRwLabel,
                                    posyanduName = posyanduIdentity?.namaPosyandu.orEmpty(),
                                    posyanduRegion = posyanduIdentity?.regionSummary.orEmpty(),
                                )
                                ParticipantQrActionSection(
                                    cardData = cardData,
                                    savedPhoneRaw = primaryContact,
                                )
                            } else {
                                Text(
                                    text = "Peserta belum memiliki QR identitas aktif (atau QR sebelumnya telah dicabut).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            if (!p.isDeleted) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = { onIssueOrReplaceQr(p.participantId) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("issue_replace_qr_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (activeQr == null) "Buat QR" else "Ganti QR")
                                    }
                                    if (activeQr != null) {
                                        OutlinedButton(
                                            onClick = { onRevokeQr(p.participantId) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("revoke_qr_button"),
                                        ) {
                                            Text("Cabut QR")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 5. RIWAYAT KUNJUNGAN
                    item {
                        ProfileSectionCard(
                            title = "Riwayat Kunjungan",
                            icon = Icons.Outlined.History,
                            badgeText = "${bundle.visits.size}",
                            badgeTone = BadgeTone.PRIMARY,
                        ) {
                            if (bundle.visits.isEmpty()) {
                                Text(
                                    text = "Belum ada riwayat kunjungan yang tercatat untuk peserta ini.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                bundle.visits.forEach { visit ->
                                    InfoPairRow(
                                        "Antrean #${visit.queueNumber} (${visit.visitStatus})",
                                        "${formatEpochDate(visit.arrivedAt)} • ${visit.categoryAtVisit}",
                                    )
                                }
                            }
                        }
                    }

                    // 6. RIWAYAT PEMERIKSAAN (JIKA TERSEDIA — TANPA DATA PALSU)
                    item {
                        ProfileSectionCard(
                            title = "Riwayat Pemeriksaan",
                            icon = Icons.Outlined.MedicalServices,
                            badgeText = "${bundle.measurements.size + bundle.examinations.size}",
                            badgeTone = BadgeTone.NEUTRAL,
                        ) {
                            if (bundle.measurements.isEmpty() && bundle.examinations.isEmpty()) {
                                Text(
                                    text = "Belum ada catatan pengukuran atau pemeriksaan tersimpan.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                bundle.measurements.forEach { m ->
                                    val valStr = m.valueNumeric?.toString() ?: m.valueText ?: "-"
                                    InfoPairRow(m.measurementType, "$valStr ${m.unit}")
                                }
                                bundle.examinations.forEach { e ->
                                    InfoPairRow(e.examCategory, e.summaryNote ?: e.clinicalNote ?: "-")
                                }
                            }
                            if (onOpenMeasurementHistory != null) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = { onOpenMeasurementHistory(p.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("participant_open_measurement_history_button"),
                                ) {
                                    Text("Lihat Riwayat Pengukuran Lengkap")
                                }
                            }
                            if (onOpenExaminationHistory != null) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = { onOpenExaminationHistory(p.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("participant_open_examination_history_button"),
                                ) {
                                    Text("Lihat Riwayat Pemeriksaan Lengkap")
                                }
                            }
                            if (onOpenServiceHistory != null) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = { onOpenServiceHistory(p.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("participant_open_service_history_button"),
                                ) {
                                    Text("Lihat Riwayat Pelayanan Lengkap")
                                }
                            }
                        }
                    }

                    // 6B. TINDAK LANJUT & RUJUKAN (TAHAP 7B-5)
                    item {
                        val activeFollowUps = bundle.followUps.filter {
                            DatabaseConstants.FollowUpStatus.isActivePending(it.status)
                        }
                        val categoryCodes = bundle.followUps.map { it.categoryCode }.distinct()
                        val filteredFollowUps = bundle.followUps.filter { item ->
                            val matchesStatus = when (followUpStatusFilter) {
                                null -> true
                                "ACTIVE" -> DatabaseConstants.FollowUpStatus.isActivePending(item.status)
                                else -> item.status.equals(followUpStatusFilter, ignoreCase = true)
                            }
                            val matchesCat = followUpCategoryFilter == null ||
                                item.categoryCode.equals(followUpCategoryFilter, ignoreCase = true)
                            matchesStatus && matchesCat
                        }

                        ProfileSectionCard(
                            title = "Tindak Lanjut & Rujukan",
                            icon = Icons.Outlined.AssignmentTurnedIn,
                            badgeText = "${activeFollowUps.size} aktif • ${bundle.referrals.size} rujukan",
                            badgeTone = if (activeFollowUps.isNotEmpty()) BadgeTone.PRIMARY else BadgeTone.NEUTRAL,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = followUpStatusFilter == null,
                                    onClick = { followUpStatusFilter = null },
                                    label = { Text("Semua Status") },
                                    modifier = Modifier.testTag("participant_followup_filter_all"),
                                )
                                FilterChip(
                                    selected = followUpStatusFilter == "ACTIVE",
                                    onClick = { followUpStatusFilter = "ACTIVE" },
                                    label = { Text("Aktif (${activeFollowUps.size})") },
                                    modifier = Modifier.testTag("participant_followup_filter_active"),
                                )
                                DatabaseConstants.FollowUpStatus.ALL_STATUSES.forEach { st ->
                                    FilterChip(
                                        selected = followUpStatusFilter == st,
                                        onClick = { followUpStatusFilter = st },
                                        label = { Text(DatabaseConstants.FollowUpStatus.displayLabel(st)) },
                                        modifier = Modifier.testTag("participant_followup_filter_$st"),
                                    )
                                }
                            }

                            if (categoryCodes.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FilterChip(
                                        selected = followUpCategoryFilter == null,
                                        onClick = { followUpCategoryFilter = null },
                                        label = { Text("Semua Jenis") },
                                    )
                                    categoryCodes.forEach { code ->
                                        FilterChip(
                                            selected = followUpCategoryFilter == code,
                                            onClick = { followUpCategoryFilter = code },
                                            label = { Text(code) },
                                        )
                                    }
                                }
                            }

                            if (filteredFollowUps.isEmpty()) {
                                Text(
                                    text = if (bundle.followUps.isEmpty()) {
                                        "Belum ada catatan tindak lanjut untuk peserta ini."
                                    } else {
                                        "Tidak ada tindak lanjut yang sesuai filter status/jenis."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                filteredFollowUps.forEach { fu ->
                                    Surface(
                                        onClick = { onOpenFollowUpDetail?.invoke(fu.followUpId) },
                                        enabled = onOpenFollowUpDetail != null,
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("participant_followup_item_${fu.followUpId}"),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = fu.reason,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                PosMawarBadge(
                                                    text = DatabaseConstants.FollowUpStatus.displayLabel(fu.status),
                                                    tone = followUpStatusBadgeTone(fu.status),
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                PosMawarBadge(
                                                    text = DatabaseConstants.FollowUpPriority.displayLabel(fu.priority),
                                                    tone = followUpPriorityBadgeTone(fu.priority),
                                                )
                                                PosMawarBadge(
                                                    text = fu.categoryCode,
                                                    tone = BadgeTone.NEUTRAL,
                                                )
                                            }
                                            InfoPairRow(
                                                "Sumber",
                                                DatabaseConstants.FollowUpSourceType.displayLabel(fu.sourceType),
                                            )
                                            InfoPairRow("Rencana Tanggal", fu.plannedDate ?: "-")
                                            InfoPairRow(
                                                "Penanggung Jawab",
                                                if (fu.assignedToUserId.isNullOrBlank()) "Belum ditugaskan" else "Sudah ditugaskan",
                                            )
                                            if (!fu.completionResult.isNullOrBlank()) {
                                                InfoPairRow("Hasil Penyelesaian", fu.completionResult)
                                            }
                                        }
                                    }
                                }
                            }

                            if (bundle.referrals.isNotEmpty()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                                Text(
                                    text = "Riwayat Rujukan (${bundle.referrals.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                bundle.referrals.forEach { ref ->
                                    Surface(
                                        onClick = { onOpenReferralDetail?.invoke(ref.referralId) },
                                        enabled = onOpenReferralDetail != null,
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("participant_referral_item_${ref.referralId}"),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = ref.destinationFacility,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                PosMawarBadge(
                                                    text = DatabaseConstants.FollowUpReferralStatus.displayLabel(ref.status),
                                                    tone = referralStatusBadgeTone(ref.status),
                                                )
                                            }
                                            InfoPairRow("Tanggal Rujukan", ref.referralDate)
                                            InfoPairRow("Alasan", ref.referralReason)
                                            if (!ref.resultNotes.isNullOrBlank()) {
                                                InfoPairRow("Hasil Rujukan", ref.resultNotes)
                                            }
                                        }
                                    }
                                }
                            }

                            if (onCreateFollowUp != null && !p.isDeleted) {
                                Button(
                                    onClick = { onCreateFollowUp(p.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("participant_create_followup_button"),
                                ) {
                                    Text("Buat Tindak Lanjut")
                                }
                            }
                            if (onCreateReferral != null && !p.isDeleted) {
                                OutlinedButton(
                                    onClick = { onCreateReferral(p.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("participant_create_referral_button"),
                                ) {
                                    Text("Buat Rujukan")
                                }
                            }
                            if (onOpenFollowUpHistory != null) {
                                OutlinedButton(
                                    onClick = { onOpenFollowUpHistory(p.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("participant_open_followup_history_button"),
                                ) {
                                    Text("Lihat Riwayat Tindak Lanjut Lengkap")
                                }
                            }
                        }
                    }

                    // 7. CATATAN, STATUS & AKSI ARSIP / PEMULIHAN
                    item {
                        ProfileSectionCard(
                            title = "Catatan & Status Peserta",
                            icon = Icons.Outlined.EventNote,
                        ) {
                            InfoPairRow("Status Data", if (p.isDeleted) "DIARSIPKAN (Soft Delete)" else p.status)
                            InfoPairRow("Versi Revisi", "v${p.version}")
                            InfoPairRow("Terakhir Diubah", formatEpochDate(p.updatedAt))
                            InfoPairRow("Catatan Pendaftaran", p.registrationNote ?: "-")

                            Spacer(modifier = Modifier.height(6.dp))
                            if (p.isDeleted) {
                                Button(
                                    onClick = { onRestoreParticipant(p.participantId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("restore_participant_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.RestoreFromTrash,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Pulihkan Peserta dari Arsip")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { showArchiveDialog = true },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.tertiary,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("archive_participant_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Archive,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Arsipkan Peserta (Soft Delete)")
                                }
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Pengarsipan memakai soft delete sehingga riwayat kunjungan dan pemeriksaan peserta tetap terjaga.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCategoryDialog && bundle != null) {
        val currentCat = ParticipantCategory.entries.firstOrNull {
            it.name == bundle.participant.primaryCategory
        } ?: ParticipantCategory.BALITA
        var selectedCat by remember { mutableStateOf(currentCat) }
        var reason by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text("Ubah Kategori Peserta") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ParticipantCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = selectedCat == cat,
                                onClick = { selectedCat = cat },
                                label = { Text(cat.shortLabel) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Alasan perubahan (opsional)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onChangeCategory(bundle.participant.participantId, selectedCat, reason)
                        showCategoryDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Simpan Kategori")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCategoryDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Batal")
                }
            },
        )
    }

    if (showArchiveDialog && bundle != null) {
        var reason by remember { mutableStateOf("Pindah wilayah / tidak aktif") }
        AlertDialog(
            onDismissRequest = { showArchiveDialog = false },
            title = { Text("Arsipkan Peserta?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${bundle.participant.fullName} akan dipindahkan ke Arsip (soft delete). Riwayat kunjungan dan data medis tidak dihapus dan tetap dapat dipulihkan.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Alasan pengarsipan") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onArchiveParticipant(bundle.participant.participantId, reason)
                        showArchiveDialog = false
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_archive_button"),
                ) {
                    Text("Arsipkan")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showArchiveDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Batal")
                }
            },
        )
    }
}

@Composable
private fun ProfileSectionCard(
    title: String,
    icon: ImageVector,
    badgeText: String? = null,
    badgeTone: BadgeTone = BadgeTone.NEUTRAL,
    content: @Composable () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (badgeText != null) {
                    PosMawarBadge(text = badgeText, tone = badgeTone)
                }
            }
            content()
        }
    }
}

private fun formatEpochDate(epochMillis: Long): String {
    val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID"))
    return fmt.format(Date(epochMillis))
}
