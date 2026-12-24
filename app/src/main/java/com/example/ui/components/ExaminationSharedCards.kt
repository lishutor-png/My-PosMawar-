package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.examination.ExaminationFormGroup
import com.example.core.measurement.MeasurementFormGroup
import com.example.core.measurement.MeasurementRecordSummary
import com.example.core.measurement.MeasurementValidationEngine
import com.example.data.local.common.DatabaseConstants
import com.example.ui.screens.formatVisitDateTime
import com.example.ui.viewmodel.ExaminationUiState
import com.example.ui.theme.PosMawarThemeTokens

@Composable
fun ReadOnlyMeasurementReferenceCard(
    measurement: MeasurementRecordSummary?,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("examination_readonly_measurement_card"),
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
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MonitorWeight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Hasil Pengukuran Dasar (Tahap 7B-2)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                PosMawarBadge(text = "READ-ONLY", tone = BadgeTone.PRIMARY)
            }

            if (measurement == null) {
                Text(
                    text = "Belum ada catatan pengukuran dasar pada kunjungan ini. Data pengukuran tetap diisi melalui meja Pengukuran.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                ExamPairRow(
                    "Berat Badan",
                    measurement.weightKg?.let { "${MeasurementValidationEngine.formatIndonesianDecimal(it)} kg" } ?: "Tidak dilakukan",
                )
                when (measurement.formGroup) {
                    MeasurementFormGroup.BAYI_BALITA -> {
                        ExamPairRow(
                            measurement.heightMethodLabel ?: "Panjang / Tinggi Badan",
                            measurement.lengthOrHeightCm?.let { "${MeasurementValidationEngine.formatIndonesianDecimal(it)} cm" } ?: "Tidak dilakukan",
                        )
                        ExamPairRow(
                            "Lingkar Kepala",
                            measurement.headCircumferenceCm?.let { "${MeasurementValidationEngine.formatIndonesianDecimal(it)} cm" } ?: "Tidak dilakukan",
                        )
                    }
                    MeasurementFormGroup.IBU_HAMIL -> {
                        ExamPairRow(
                            "Lingkar Lengan Atas (LiLA)",
                            measurement.lilaCm?.let { "${MeasurementValidationEngine.formatIndonesianDecimal(it)} cm" } ?: "Tidak dilakukan",
                        )
                    }
                    MeasurementFormGroup.IBU_NIFAS_MENYUSUI -> Unit
                    MeasurementFormGroup.LANSIA -> {
                        ExamPairRow(
                            "Tinggi Badan",
                            measurement.lengthOrHeightCm?.let { "${MeasurementValidationEngine.formatIndonesianDecimal(it)} cm" } ?: "Tidak dilakukan",
                        )
                        ExamPairRow("Tekanan Darah", measurement.bpDisplayText)
                        ExamPairRow("Gula Darah", measurement.bloodGlucoseDisplayText)
                    }
                }
                ExamPairRow("Petugas Pengukur", measurement.recordedByName ?: "-")
                ExamPairRow("Waktu Ukur (Host)", formatVisitDateTime(measurement.measuredAt))
                if (!measurement.notes.isNullOrBlank()) {
                    ExamPairRow("Catatan Pengukuran", measurement.notes)
                }
            }
        }
    }
}

@Composable
fun CategorySpecificObservationFields(
    formGroup: ExaminationFormGroup,
    uiState: ExaminationUiState,
    enabled: Boolean,
    onBayiAppetiteChange: (String) -> Unit,
    onBayiActivityChange: (String) -> Unit,
    onBayiDevelopmentChange: (String) -> Unit,
    onBayiAdditionalChange: (String) -> Unit,
    onHamilComplaintChange: (String) -> Unit,
    onHamilFetalChange: (String) -> Unit,
    onHamilMaternalChange: (String) -> Unit,
    onHamilNutritionChange: (String) -> Unit,
    onNifasRecoveryChange: (String) -> Unit,
    onNifasBreastfeedingChange: (String) -> Unit,
    onNifasComplaintChange: (String) -> Unit,
    onNifasLactationChange: (String) -> Unit,
    onLansiaDailyActivityChange: (String) -> Unit,
    onLansiaMobilityChange: (String) -> Unit,
    onLansiaChronicComplaintChange: (String) -> Unit,
    onLansiaSupportChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Pengamatan Khusus ${formGroup.displayLabel}",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = PosMawarThemeTokens.semantic.primaryText,
        )
        when (formGroup) {
            ExaminationFormGroup.BAYI_BALITA -> {
                ExamTextField(
                    value = uiState.bayiAppetiteStatus,
                    onValueChange = onBayiAppetiteChange,
                    label = "Nafsu Makan / Menyusu",
                    placeholder = "Mis. Baik / Kurang mau makan",
                    enabled = enabled,
                    testTag = "exam_bayi_appetite_input",
                )
                ExamTextField(
                    value = uiState.bayiActivityStatus,
                    onValueChange = onBayiActivityChange,
                    label = "Keaktifan & Respons Anak",
                    placeholder = "Mis. Aktif bermain / Cenderung lesu",
                    enabled = enabled,
                    testTag = "exam_bayi_activity_input",
                )
                ExamTextField(
                    value = uiState.bayiDevelopmentObservation,
                    onValueChange = onBayiDevelopmentChange,
                    label = "Pengamatan Tumbuh Kembang Umum",
                    placeholder = "Catat pengamatan tanpa diagnosis",
                    enabled = enabled,
                    testTag = "exam_bayi_development_input",
                )
                ExamTextField(
                    value = uiState.bayiAdditionalObservation,
                    onValueChange = onBayiAdditionalChange,
                    label = "Catatan Pengamatan Tambahan Anak",
                    placeholder = "Opsional",
                    enabled = enabled,
                    testTag = "exam_bayi_additional_input",
                )
            }
            ExaminationFormGroup.IBU_HAMIL -> {
                ExamTextField(
                    value = uiState.hamilComplaintSummary,
                    onValueChange = onHamilComplaintChange,
                    label = "Ringkasan Keluhan Kehamilan",
                    placeholder = "Mis. Mual ringan / Pusing / Kaki bengkak",
                    enabled = enabled,
                    testTag = "exam_hamil_complaint_input",
                )
                ExamTextField(
                    value = uiState.hamilFetalMovementNote,
                    onValueChange = onHamilFetalChange,
                    label = "Catatan Gerakan Janin (Laporan Ibu)",
                    placeholder = "Mis. Gerakan terasa aktif hari ini",
                    enabled = enabled,
                    testTag = "exam_hamil_fetal_input",
                )
                ExamTextField(
                    value = uiState.hamilMaternalNote,
                    onValueChange = onHamilMaternalChange,
                    label = "Kondisi Umum Ibu Hamil",
                    placeholder = "Mis. Tampak bugar / Perlu evaluasi bidan",
                    enabled = enabled,
                    testTag = "exam_hamil_maternal_input",
                )
                ExamTextField(
                    value = uiState.hamilNutritionNote,
                    onValueChange = onHamilNutritionChange,
                    label = "Catatan Pola Makan / Dukungan Gizi",
                    placeholder = "Tanpa resep atau dosis obat",
                    enabled = enabled,
                    testTag = "exam_hamil_nutrition_input",
                )
            }
            ExaminationFormGroup.IBU_NIFAS_MENYUSUI -> {
                ExamTextField(
                    value = uiState.nifasRecoveryStatus,
                    onValueChange = onNifasRecoveryChange,
                    label = "Kondisi Pemulihan Pasca Persalinan",
                    placeholder = "Mis. Pemulihan baik / Ada keluhan nyeri",
                    enabled = enabled,
                    testTag = "exam_nifas_recovery_input",
                )
                ExamTextField(
                    value = uiState.nifasBreastfeedingStatus,
                    onValueChange = onNifasBreastfeedingChange,
                    label = "Kelancaran Menyusui / ASI",
                    placeholder = "Mis. Lancar / Perlu pendampingan laktasi",
                    enabled = enabled,
                    testTag = "exam_nifas_breastfeeding_input",
                )
                ExamTextField(
                    value = uiState.nifasComplaint,
                    onValueChange = onNifasComplaintChange,
                    label = "Keluhan Masa Nifas",
                    placeholder = "Opsional",
                    enabled = enabled,
                    testTag = "exam_nifas_complaint_input",
                )
                ExamTextField(
                    value = uiState.nifasLactationObservation,
                    onValueChange = onNifasLactationChange,
                    label = "Catatan Pengamatan Menyusui",
                    placeholder = "Opsional",
                    enabled = enabled,
                    testTag = "exam_nifas_lactation_input",
                )
            }
            ExaminationFormGroup.LANSIA -> {
                ExamTextField(
                    value = uiState.lansiaDailyActivityStatus,
                    onValueChange = onLansiaDailyActivityChange,
                    label = "Kemampuan Aktivitas Harian",
                    placeholder = "Mis. Mandiri / Dibantu keluarga",
                    enabled = enabled,
                    testTag = "exam_lansia_daily_input",
                )
                ExamTextField(
                    value = uiState.lansiaMobilityObservation,
                    onValueChange = onLansiaMobilityChange,
                    label = "Pengamatan Mobilitas",
                    placeholder = "Mis. Berjalan stabil / Menggunakan alat bantu",
                    enabled = enabled,
                    testTag = "exam_lansia_mobility_input",
                )
                ExamTextField(
                    value = uiState.lansiaChronicComplaintNote,
                    onValueChange = onLansiaChronicComplaintChange,
                    label = "Keluhan Rutin yang Disampaikan",
                    placeholder = "Mis. Nyeri sendi / Cepat lelah",
                    enabled = enabled,
                    testTag = "exam_lansia_chronic_input",
                )
                ExamTextField(
                    value = uiState.lansiaSupportNote,
                    onValueChange = onLansiaSupportChange,
                    label = "Catatan Pendampingan Keluarga",
                    placeholder = "Opsional",
                    enabled = enabled,
                    testTag = "exam_lansia_support_input",
                )
            }
        }
    }
}

@Composable
fun ClinicianAuthoritySectionCard(
    clinicalFinding: String,
    professionalAssessment: String,
    followUpStatus: String,
    followUpPlan: String,
    canRecordClinicalFinding: Boolean,
    canRecordProfessionalAssessment: Boolean,
    canRecordFollowUp: Boolean,
    onClinicalFindingChange: (String) -> Unit,
    onProfessionalAssessmentChange: (String) -> Unit,
    onFollowUpStatusChange: (String) -> Unit,
    onFollowUpPlanChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasAnyClinicalAuth = canRecordClinicalFinding || canRecordProfessionalAssessment || canRecordFollowUp
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (hasAnyClinicalAuth) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("examination_clinician_section"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        imageVector = Icons.Outlined.MedicalServices,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Bagian Tenaga Kesehatan Berizin",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                PosMawarBadge(
                    text = if (hasAnyClinicalAuth) "WEWENANG KLINIS" else "TERKUNCI",
                    tone = if (hasAnyClinicalAuth) BadgeTone.PRIMARY else BadgeTone.NEUTRAL,
                )
            }

            if (!hasAnyClinicalAuth) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Khusus Tenaga Kesehatan Berizin. Kader hanya dapat mencatat keluhan dan pengamatan awal; bagian temuan klinis, penilaian profesional, tindak lanjut, dan rujukan dikunci otomatis.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            ExamTextField(
                value = clinicalFinding,
                onValueChange = onClinicalFindingChange,
                label = "Temuan Pemeriksaan Klinis",
                placeholder = if (canRecordClinicalFinding) "Catat temuan pemeriksaan oleh petugas kesehatan" else "Memerlukan izin examinations.record_clinical_finding",
                enabled = canRecordClinicalFinding,
                minLines = 2,
                testTag = "exam_clinical_finding_input",
            )
            ExamTextField(
                value = professionalAssessment,
                onValueChange = onProfessionalAssessmentChange,
                label = "Catatan Penilaian Tenaga Kesehatan",
                placeholder = if (canRecordProfessionalAssessment) "Ringkasan penilaian tenaga kesehatan (bukan diagnosis otomatis)" else "Memerlukan izin examinations.record_professional_assessment",
                enabled = canRecordProfessionalAssessment,
                minLines = 2,
                testTag = "exam_professional_assessment_input",
            )
            ExamTextField(
                value = followUpStatus,
                onValueChange = onFollowUpStatusChange,
                label = "Status Tindak Lanjut",
                placeholder = if (canRecordFollowUp) "Mis. Pantau ulang sesi berikutnya / Evaluasi Puskesmas" else "Memerlukan izin examinations.record_follow_up",
                enabled = canRecordFollowUp,
                testTag = "exam_follow_up_status_input",
            )
            ExamTextField(
                value = followUpPlan,
                onValueChange = onFollowUpPlanChange,
                label = "Saran Tindak Lanjut",
                placeholder = if (canRecordFollowUp) "Anjuran evaluasi atau tindak lanjut (tanpa resep/dosis obat)" else "Memerlukan izin examinations.record_follow_up",
                enabled = canRecordFollowUp,
                minLines = 2,
                testTag = "exam_follow_up_plan_input",
            )
        }
    }
}

@Composable
fun ExamTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    enabled: Boolean,
    testTag: String,
    errorText: String? = null,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        minLines = minLines,
        isError = errorText != null,
        supportingText = errorText?.let { err -> { Text(err) } },
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    )
}

@Composable
fun ExamPairRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.44f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.56f),
        )
    }
}

fun examinationWorkflowBadgeTone(workflowStatus: String): BadgeTone {
    return when (workflowStatus) {
        DatabaseConstants.ExaminationWorkflowStatus.REFERRED -> BadgeTone.ERROR
        DatabaseConstants.ExaminationWorkflowStatus.NEEDS_ATTENTION,
        DatabaseConstants.ExaminationWorkflowStatus.NEEDS_FOLLOW_UP,
        -> BadgeTone.DEMO
        DatabaseConstants.ExaminationWorkflowStatus.EXAMINED -> BadgeTone.SUCCESS
        else -> BadgeTone.NEUTRAL
    }
}
