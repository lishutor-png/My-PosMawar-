package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PregnantWoman
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.model.ParticipantCategory
import com.example.core.model.ParticipantCategoryHelper
import com.example.core.model.PregnancyFormInput
import com.example.data.local.host.entity.FamilyEntity
import com.example.data.local.host.entity.ParticipantEntity
import com.example.data.local.host.entity.PregnancyEntity
import com.example.ui.components.BadgeTone
import com.example.ui.components.PosMawarBadge
import com.example.ui.components.PosMawarCard
import com.example.ui.components.PosMawarHeaderBar
import com.example.ui.components.PosMawarStatusNotice
import com.example.ui.theme.PosMawarThemeTokens

private enum class ActiveDatePickerTarget {
    BIRTH_DATE,
    HPHT,
    MANUAL_EDD,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParticipantFormScreen(
    editingParticipant: ParticipantEntity?,
    initialPrimaryPhone: String,
    initialFamilyId: String?,
    families: List<FamilyEntity>,
    errorMessage: String?,
    onClearError: () -> Unit,
    onSave: (
        fullName: String,
        birthDate: String,
        gender: String,
        category: ParticipantCategory,
        familyId: String?,
        address: String,
        phoneNumber: String?,
        guardianName: String?,
        guardianRelationship: String?,
        nik: String?,
        registrationNote: String?,
        categoryChangeReason: String?,
        unknownBirthDate: Boolean,
        pregnancyInput: PregnancyFormInput?,
    ) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialPregnancy: PregnancyEntity? = null,
) {
    val isEditing = editingParticipant != null
    val parsedInitialPregnancy = remember(initialPregnancy) {
        ParticipantCategoryHelper.parsePregnancyRiskNote(initialPregnancy?.riskNote)
    }

    var fullName by remember(editingParticipant) { mutableStateOf(editingParticipant?.fullName.orEmpty()) }
    var birthDate by remember(editingParticipant) { mutableStateOf(editingParticipant?.birthDate.orEmpty()) }
    var unknownBirthDate by remember(editingParticipant) {
        mutableStateOf(isEditing && editingParticipant?.birthDate.isNullOrBlank())
    }
    var gender by remember(editingParticipant) { mutableStateOf(editingParticipant?.gender ?: "P") }
    var selectedCategory by remember(editingParticipant) {
        mutableStateOf(
            ParticipantCategory.entries.firstOrNull { it.name == editingParticipant?.primaryCategory }
                ?: ParticipantCategory.BALITA,
        )
    }
    var categoryTouchedManually by remember(editingParticipant) { mutableStateOf(isEditing) }
    var selectedFamilyId by remember(editingParticipant, initialFamilyId) {
        mutableStateOf(editingParticipant?.familyId ?: initialFamilyId)
    }
    var address by remember(editingParticipant) { mutableStateOf(editingParticipant?.address.orEmpty()) }
    var phoneNumber by remember(editingParticipant, initialPrimaryPhone) { mutableStateOf(initialPrimaryPhone) }
    var guardianName by remember(editingParticipant) { mutableStateOf(editingParticipant?.guardianName.orEmpty()) }
    var guardianRelationship by remember(editingParticipant) {
        mutableStateOf(editingParticipant?.guardianRelationship.orEmpty())
    }
    var nik by remember(editingParticipant) { mutableStateOf(editingParticipant?.nikNormalized.orEmpty()) }
    var registrationNote by remember(editingParticipant) {
        mutableStateOf(editingParticipant?.registrationNote.orEmpty())
    }
    var categoryChangeReason by remember { mutableStateOf("") }

    // Pregnancy form fields (disimpan ke tabel `pregnancies` yang sudah ada)
    var pregnancyStatus by remember(initialPregnancy) {
        mutableStateOf(initialPregnancy?.pregnancyStatus?.ifBlank { "AKTIF" } ?: "AKTIF")
    }
    var isHphtUnknown by remember(initialPregnancy) {
        mutableStateOf(initialPregnancy != null && initialPregnancy.hphtDate.isNullOrBlank())
    }
    var hphtDate by remember(initialPregnancy) { mutableStateOf(initialPregnancy?.hphtDate.orEmpty()) }
    var manualEddDate by remember(initialPregnancy) {
        mutableStateOf(
            if (initialPregnancy != null && initialPregnancy.hphtDate.isNullOrBlank()) {
                initialPregnancy.estimatedDueDate.orEmpty()
            } else {
                ""
            },
        )
    }
    var manualGestationalAgeNote by remember(initialPregnancy) {
        mutableStateOf(parsedInitialPregnancy.gestationalAgeNote)
    }
    var pregnancyDataSource by remember(initialPregnancy) {
        mutableStateOf(parsedInitialPregnancy.dataSource)
    }
    var pregnancyNote by remember(initialPregnancy) {
        mutableStateOf(parsedInitialPregnancy.note)
    }

    var familyDropdownExpanded by remember { mutableStateOf(false) }
    var activeDatePicker by remember { mutableStateOf<ActiveDatePickerTarget?>(null) }

    LaunchedEffect(selectedFamilyId, families) {
        if (!isEditing && address.isBlank() && selectedFamilyId != null) {
            families.firstOrNull { it.familyId == selectedFamilyId }?.let { fam ->
                address = fam.address
            }
        }
    }

    val isBirthDateFuture = !unknownBirthDate && birthDate.isNotBlank() &&
        ParticipantCategoryHelper.isFutureDate(birthDate)
    val calculatedAge = if (!unknownBirthDate && !isBirthDateFuture) {
        ParticipantCategoryHelper.calculateAge(birthDate)
    } else {
        null
    }
    val categorySuggestion = remember(birthDate, unknownBirthDate, gender) {
        ParticipantCategoryHelper.suggestCategory(
            birthDateIso = if (unknownBirthDate) null else birthDate,
            gender = gender,
        )
    }
    val allowedCategories = remember(gender) {
        ParticipantCategoryHelper.allowedCategoriesForGender(gender)
    }
    val genderCategoryMismatch = !ParticipantCategoryHelper.isCategoryAllowedForGender(selectedCategory, gender)

    // Saran otomatis hanya mengisi kategori berbasis usia (tidak pernah otomatis menetapkan Ibu Hamil/Nifas)
    LaunchedEffect(categorySuggestion.suggestedCategory, isEditing, categoryTouchedManually) {
        if (!isEditing && !categoryTouchedManually && categorySuggestion.suggestedCategory != null) {
            selectedCategory = categorySuggestion.suggestedCategory
        }
    }

    // Perhitungan HPL & usia kehamilan otomatis saat HPHT diisi
    val calculatedEdd = remember(hphtDate, isHphtUnknown) {
        if (!isHphtUnknown && hphtDate.isNotBlank()) {
            ParticipantCategoryHelper.calculateEddFromHpht(hphtDate)
        } else {
            null
        }
    }
    val calculatedGestationalAge = remember(hphtDate, isHphtUnknown) {
        if (!isHphtUnknown && hphtDate.isNotBlank()) {
            ParticipantCategoryHelper.calculateGestationalAge(hphtDate)
        } else {
            null
        }
    }

    val categoryChanged = isEditing && editingParticipant?.primaryCategory != selectedCategory.name
    val selectedFamily = families.firstOrNull { it.familyId == selectedFamilyId }
    val canSubmit = fullName.isNotBlank() &&
        address.isNotBlank() &&
        (unknownBirthDate || (birthDate.isNotBlank() && !isBirthDateFuture)) &&
        !genderCategoryMismatch &&
        (selectedCategory != ParticipantCategory.IBU_HAMIL || isHphtUnknown || calculatedGestationalAge?.isFutureHpht != true)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize(),
        topBar = {
            PosMawarHeaderBar(
                title = if (isEditing) "Edit Data Peserta" else "Tambah Peserta Baru",
                subtitle = editingParticipant?.let { "Kode ${it.participantCode} • ID Permanen Terjaga" },
                onBack = onBack,
                backTestTag = "participant_form_back_button",
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (errorMessage != null) {
                    item {
                        PosMawarStatusNotice(
                            title = "Gagal Menyimpan",
                            message = errorMessage,
                            icon = Icons.Outlined.WarningAmber,
                            tone = BadgeTone.ERROR,
                            action = {
                                TextButton(onClick = onClearError) {
                                    Text("Tutup")
                                }
                            },
                        )
                    }
                }

                // 1. IDENTITAS UTAMA
                item {
                    PosMawarCard {
                        Text(
                            text = "Identitas Utama Peserta",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        OutlinedTextField(
                            value = fullName,
                            onValueChange = { fullName = it },
                            label = { Text("Nama Lengkap *") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("participant_name_input"),
                        )

                        // Pemilih Tanggal Lahir (Material DatePicker + format DD MMMM YYYY)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Tanggal lahir belum diketahui",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Jangan menebak tanggal lahir; kosongkan bila belum ada data.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = unknownBirthDate,
                                onCheckedChange = { checked ->
                                    unknownBirthDate = checked
                                    if (checked) birthDate = ""
                                },
                                modifier = Modifier.testTag("participant_unknown_birthdate_switch"),
                            )
                        }

                        if (!unknownBirthDate) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { activeDatePicker = ActiveDatePickerTarget.BIRTH_DATE }
                                    .testTag("participant_birthdate_picker_field"),
                            ) {
                                OutlinedTextField(
                                    value = if (birthDate.isNotBlank()) {
                                        ParticipantCategoryHelper.formatIsoToIndonesianDisplay(birthDate)
                                    } else {
                                        ""
                                    },
                                    onValueChange = {},
                                    readOnly = true,
                                    enabled = false,
                                    isError = isBirthDateFuture,
                                    label = { Text("Tanggal Lahir *") },
                                    placeholder = { Text("Ketuk untuk memilih tanggal lahir") },
                                    supportingText = {
                                        when {
                                            isBirthDateFuture -> Text(
                                                "Tanggal lahir tidak boleh berada di masa depan.",
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                            calculatedAge != null -> Text(
                                                "Usia saat ini: ${calculatedAge.formatIndonesian()}",
                                                color = PosMawarThemeTokens.semantic.primaryText,
                                            )
                                            else -> Text("Format tampilan: DD MMMM YYYY (tersimpan YYYY-MM-DD)")
                                        }
                                    },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.CalendarToday,
                                            contentDescription = "Pilih tanggal lahir",
                                            tint = PosMawarThemeTokens.semantic.primaryText,
                                        )
                                    },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("participant_birthdate_input"),
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Jenis Kelamin *",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = gender == "P",
                                    onClick = { gender = "P" },
                                    label = { Text("Perempuan") },
                                    modifier = Modifier.testTag("gender_p_chip"),
                                )
                                FilterChip(
                                    selected = gender == "L",
                                    onClick = { gender = "L" },
                                    label = { Text("Laki-laki") },
                                    modifier = Modifier.testTag("gender_l_chip"),
                                )
                            }
                        }
                    }
                }

                // 2. KATEGORI PESERTA & SARAN OTOMATIS
                item {
                    PosMawarCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Kategori Peserta *",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            if (categorySuggestion.suggestedCategory != null) {
                                PosMawarBadge(
                                    text = "Saran: ${categorySuggestion.suggestedCategory.shortLabel}",
                                    tone = BadgeTone.PRIMARY,
                                )
                            }
                        }

                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (categorySuggestion.needsExplicitChoice) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                PosMawarThemeTokens.semantic.primaryContainer
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = if (categorySuggestion.needsExplicitChoice) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        PosMawarThemeTokens.semantic.primaryText
                                    },
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = categorySuggestion.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        if (genderCategoryMismatch) {
                            PosMawarStatusNotice(
                                title = "Kategori Tidak Sesuai Jenis Kelamin",
                                message = "Kategori ${selectedCategory.title} tidak dapat digunakan untuk peserta Laki-laki. Silakan pilih kategori yang sesuai.",
                                icon = Icons.Outlined.WarningAmber,
                                tone = BadgeTone.ERROR,
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ParticipantCategory.entries.forEach { category ->
                                val isAllowed = category in allowedCategories
                                FilterChip(
                                    selected = selectedCategory == category,
                                    onClick = {
                                        if (isAllowed) {
                                            selectedCategory = category
                                            categoryTouchedManually = true
                                        }
                                    },
                                    enabled = isAllowed,
                                    label = { Text(category.title) },
                                    modifier = Modifier.testTag("form_cat_${category.name.lowercase()}"),
                                )
                            }
                        }

                        if (categoryChanged) {
                            OutlinedTextField(
                                value = categoryChangeReason,
                                onValueChange = { categoryChangeReason = it },
                                label = { Text("Alasan Perubahan Kategori") },
                                placeholder = { Text("Contoh: Naik usia Bayi ke Balita / Masa Nifas") },
                                supportingText = {
                                    Text("Perubahan dicatat ke riwayat kategori tanpa menghapus data sebelumnya.")
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("category_change_reason_input"),
                            )
                        }
                    }
                }

                // 3. BAGIAN KHUSUS KEHAMILAN (hanya tampil bila kategori IBU_HAMIL)
                if (selectedCategory == ParticipantCategory.IBU_HAMIL) {
                    item {
                        PosMawarCard(
                            borderColor = PosMawarThemeTokens.semantic.primaryText.copy(alpha = 0.4f),
                            modifier = Modifier.testTag("pregnancy_section_card"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PregnantWoman,
                                    contentDescription = null,
                                    tint = PosMawarThemeTokens.semantic.primaryText,
                                    modifier = Modifier.size(22.dp),
                                )
                                Text(
                                    text = "Data Khusus Kehamilan",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = PosMawarThemeTokens.semantic.primaryText,
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Status Kehamilan",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ParticipantCategoryHelper.PREGNANCY_STATUS_OPTIONS.forEach { (code, label) ->
                                        FilterChip(
                                            selected = pregnancyStatus == code,
                                            onClick = { pregnancyStatus = code },
                                            label = { Text(label) },
                                            modifier = Modifier.testTag("pregnancy_status_${code.lowercase()}"),
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "HPHT belum diketahui",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = "Aktifkan jika ibu tidak mengingat HPHT. Aplikasi tidak akan mengarang tanggal.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = isHphtUnknown,
                                    onCheckedChange = { checked ->
                                        isHphtUnknown = checked
                                        if (checked) hphtDate = ""
                                    },
                                    modifier = Modifier.testTag("pregnancy_unknown_hpht_switch"),
                                )
                            }

                            if (!isHphtUnknown) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { activeDatePicker = ActiveDatePickerTarget.HPHT }
                                        .testTag("pregnancy_hpht_picker_field"),
                                ) {
                                    OutlinedTextField(
                                        value = if (hphtDate.isNotBlank()) {
                                            ParticipantCategoryHelper.formatIsoToIndonesianDisplay(hphtDate)
                                        } else {
                                            ""
                                        },
                                        onValueChange = {},
                                        readOnly = true,
                                        enabled = false,
                                        isError = calculatedGestationalAge?.isFutureHpht == true,
                                        label = { Text("HPHT (Hari Pertama Haid Terakhir)") },
                                        placeholder = { Text("Ketuk untuk memilih tanggal HPHT") },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.CalendarToday,
                                                contentDescription = "Pilih tanggal HPHT",
                                                tint = PosMawarThemeTokens.semantic.primaryText,
                                            )
                                        },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }

                                if (calculatedEdd != null && calculatedGestationalAge != null) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = if (calculatedGestationalAge.isFutureHpht || calculatedGestationalAge.isOutOfRange) {
                                            MaterialTheme.colorScheme.tertiaryContainer
                                        } else {
                                            PosMawarThemeTokens.semantic.primaryContainer
                                        },
                                        border = BorderStroke(1.dp, PosMawarThemeTokens.semantic.primaryText.copy(alpha = 0.25f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("pregnancy_auto_calc_summary"),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = "Perkiraan HPL (HPHT + 280 hari): ${ParticipantCategoryHelper.formatIsoToIndonesianDisplay(calculatedEdd)}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = "Perkiraan usia kehamilan: ${calculatedGestationalAge.displayLabel}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            if (calculatedGestationalAge.isOutOfRange && !calculatedGestationalAge.isFutureHpht) {
                                                Text(
                                                    text = "Perhatian: usia kehamilan melebihi 44 minggu, harap periksa kembali tanggal HPHT.",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { activeDatePicker = ActiveDatePickerTarget.MANUAL_EDD }
                                        .testTag("pregnancy_manual_edd_picker_field"),
                                ) {
                                    OutlinedTextField(
                                        value = if (manualEddDate.isNotBlank()) {
                                            ParticipantCategoryHelper.formatIsoToIndonesianDisplay(manualEddDate)
                                        } else {
                                            ""
                                        },
                                        onValueChange = {},
                                        readOnly = true,
                                        enabled = false,
                                        label = { Text("HPL dari Tenaga Kesehatan (Opsional)") },
                                        placeholder = { Text("Ketuk jika HPL diketahui dari buku KIA / bidan") },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.CalendarToday,
                                                contentDescription = "Pilih tanggal HPL",
                                                tint = PosMawarThemeTokens.semantic.primaryText,
                                            )
                                        },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                OutlinedTextField(
                                    value = manualGestationalAgeNote,
                                    onValueChange = { manualGestationalAgeNote = it },
                                    label = { Text("Usia Kehamilan Menurut Nakes (Opsional)") },
                                    placeholder = { Text("Contoh: 20 minggu (berdasarkan pemeriksaan bidan)") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pregnancy_manual_uk_input"),
                                )
                            }

                            OutlinedTextField(
                                value = pregnancyDataSource,
                                onValueChange = { pregnancyDataSource = it },
                                label = { Text("Sumber Data / Tenaga Kesehatan (Opsional)") },
                                placeholder = { Text("Contoh: Buku KIA / Bidan Desa / USG Puskesmas") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pregnancy_source_input"),
                            )
                            OutlinedTextField(
                                value = pregnancyNote,
                                onValueChange = { pregnancyNote = it },
                                label = { Text("Catatan Kehamilan (Opsional)") },
                                minLines = 2,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pregnancy_note_input"),
                            )
                            Text(
                                text = "Catatan: Perhitungan HPL dan usia kehamilan hanya perkiraan administratif, bukan diagnosis medis.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // 4. KELUARGA, ALAMAT & KONTAK
                item {
                    PosMawarCard {
                        Text(
                            text = "Keluarga, Alamat & Kontak",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        ExposedDropdownMenuBox(
                            expanded = familyDropdownExpanded,
                            onExpandedChange = { familyDropdownExpanded = !familyDropdownExpanded },
                        ) {
                            OutlinedTextField(
                                value = selectedFamily?.let { "${it.headOfFamilyName} (${it.rw})" }
                                    ?: "Belum dihubungkan ke keluarga",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Keluarga (Opsional)") },
                                leadingIcon = { Icon(Icons.Outlined.FamilyRestroom, contentDescription = null) },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = familyDropdownExpanded)
                                },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                                    .testTag("participant_family_dropdown"),
                            )
                            ExposedDropdownMenu(
                                expanded = familyDropdownExpanded,
                                onDismissRequest = { familyDropdownExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Tanpa keluarga") },
                                    onClick = {
                                        selectedFamilyId = null
                                        familyDropdownExpanded = false
                                    },
                                )
                                families.forEach { fam ->
                                    DropdownMenuItem(
                                        text = { Text("${fam.headOfFamilyName} — ${fam.address}") },
                                        onClick = {
                                            selectedFamilyId = fam.familyId
                                            if (address.isBlank()) address = fam.address
                                            familyDropdownExpanded = false
                                        },
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it },
                            label = { Text("Alamat *") },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("participant_address_input"),
                        )

                        OutlinedTextField(
                            value = phoneNumber,
                            onValueChange = { phoneNumber = it },
                            label = { Text("Nomor Kontak / WhatsApp (Opsional)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("participant_phone_input"),
                        )

                        OutlinedTextField(
                            value = guardianName,
                            onValueChange = { guardianName = it },
                            label = { Text("Nama Wali / Pendamping (Jika Diperlukan)") },
                            placeholder = { Text("Diisi untuk Bayi, Balita, atau Lansia") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("participant_guardian_input"),
                        )

                        OutlinedTextField(
                            value = guardianRelationship,
                            onValueChange = { guardianRelationship = it },
                            label = { Text("Hubungan dengan Wali (Opsional)") },
                            placeholder = { Text("Contoh: Ibu Kandung, Ayah, Anak") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("participant_guardian_relationship_input"),
                        )
                    }
                }

                // 5. IDENTITAS TAMBAHAN & CATATAN
                item {
                    PosMawarCard {
                        Text(
                            text = "Identitas Tambahan & Catatan",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        OutlinedTextField(
                            value = nik,
                            onValueChange = { nik = it },
                            label = { Text("NIK (Opsional — Tidak Wajib)") },
                            supportingText = {
                                Text("Kosongkan jika belum tersedia. Sistem tetap mencegah duplikasi.")
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("participant_nik_input"),
                        )
                        OutlinedTextField(
                            value = registrationNote,
                            onValueChange = { registrationNote = it },
                            label = { Text("Catatan Pendaftaran (Opsional)") },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("participant_note_input"),
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            val pregnancyInput = if (selectedCategory == ParticipantCategory.IBU_HAMIL) {
                                PregnancyFormInput(
                                    pregnancyStatus = pregnancyStatus,
                                    isHphtUnknown = isHphtUnknown,
                                    hphtDate = hphtDate.takeIf { !isHphtUnknown && it.isNotBlank() },
                                    manualEstimatedDueDate = manualEddDate.takeIf { isHphtUnknown && it.isNotBlank() },
                                    manualGestationalAgeNote = manualGestationalAgeNote.takeIf { isHphtUnknown && it.isNotBlank() },
                                    dataSource = pregnancyDataSource.takeIf { it.isNotBlank() },
                                    note = pregnancyNote.takeIf { it.isNotBlank() },
                                )
                            } else {
                                null
                            }
                            onSave(
                                fullName,
                                if (unknownBirthDate) "" else birthDate,
                                gender,
                                selectedCategory,
                                selectedFamilyId,
                                address,
                                phoneNumber.takeIf { it.isNotBlank() },
                                guardianName.takeIf { it.isNotBlank() },
                                guardianRelationship.takeIf { it.isNotBlank() },
                                nik.takeIf { it.isNotBlank() },
                                registrationNote.takeIf { it.isNotBlank() },
                                categoryChangeReason.takeIf { it.isNotBlank() },
                                unknownBirthDate,
                                pregnancyInput,
                            )
                        },
                        enabled = canSubmit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("save_participant_button"),
                    ) {
                        Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isEditing) "Simpan Perubahan Peserta" else "Simpan Peserta Baru")
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    activeDatePicker?.let { target ->
        val initialIso = when (target) {
            ActiveDatePickerTarget.BIRTH_DATE -> birthDate
            ActiveDatePickerTarget.HPHT -> hphtDate
            ActiveDatePickerTarget.MANUAL_EDD -> manualEddDate
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = ParticipantCategoryHelper.isoDateToUtcMillis(initialIso),
        )
        DatePickerDialog(
            onDismissRequest = { activeDatePicker = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val iso = ParticipantCategoryHelper.formatMillisToIsoUtc(millis)
                            when (target) {
                                ActiveDatePickerTarget.BIRTH_DATE -> birthDate = iso
                                ActiveDatePickerTarget.HPHT -> hphtDate = iso
                                ActiveDatePickerTarget.MANUAL_EDD -> manualEddDate = iso
                            }
                        }
                        activeDatePicker = null
                    },
                    modifier = Modifier.testTag("date_picker_confirm_button"),
                ) {
                    Text("Pilih")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { activeDatePicker = null },
                    modifier = Modifier.testTag("date_picker_cancel_button"),
                ) {
                    Text("Batal")
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}
