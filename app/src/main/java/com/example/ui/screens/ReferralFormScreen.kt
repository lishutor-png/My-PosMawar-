package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.followup.ReferralRecordSummary
import com.example.ui.components.BadgeTone
import com.example.ui.components.DemoNoticeBanner
import com.example.ui.components.ExamPairRow
import com.example.ui.components.PosMawarBadge
import com.example.ui.viewmodel.FollowUpViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReferralFormScreen(
    viewModel: FollowUpViewModel,
    participantId: String?,
    followUpId: String?,
    visitId: String?,
    sourceExaminationId: String?,
    sourceServiceId: String?,
    onSaved: (ReferralRecordSummary) -> Unit,
    onOpenUserLogin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(participantId, followUpId, visitId, sourceExaminationId, sourceServiceId, uiState.activeUserSession?.sessionToken) {
        viewModel.loadReferralForm(
            participantId = participantId,
            followUpId = followUpId,
            visitId = visitId,
            sourceExaminationId = sourceExaminationId,
            sourceServiceId = sourceServiceId,
        )
    }

    val ctx = uiState.referralFormContext

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Formulir Rujukan Peserta",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("referral_form_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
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
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 820.dp)
                    .fillMaxSize()
                    .imePadding()
                    .testTag("referral_form_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.isLoadingReferralForm || uiState.isSubmitting) {
                    item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
                }

                uiState.errorMessage?.let { err ->
                    item {
                        VisitQueueFeedbackBanner(
                            message = err,
                            isError = true,
                            onDismiss = viewModel::clearMessages,
                        )
                    }
                }

                if (uiState.activeUserSession == null) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Masuk Akun Diperlukan",
                            description = "Silakan masuk akun kader untuk mencatat rujukan peserta.",
                            actionLabel = "Masuk Akun",
                            onActionClick = onOpenUserLogin,
                        )
                    }
                } else if (!uiState.canCreateReferral) {
                    item {
                        SessionAccessRequiredCard(
                            title = "Hak Akses Ditolak",
                            description = "Akun Anda tidak memiliki izin referrals.create.",
                            actionLabel = null,
                            onActionClick = null,
                        )
                    }
                } else if (ctx != null) {
                    item {
                        DemoNoticeBanner(
                            title = "Penentuan Rujukan Manual",
                            message = "Fasilitas tujuan dan alasan rujukan diisi secara manual oleh petugas berwenang. Sistem tidak menentukan diagnosis maupun fasilitas rujukan otomatis.",
                        )
                    }

                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "${ctx.participantName} (${ctx.participantCode})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                PosMawarBadge(ctx.participantCategoryLabel, BadgeTone.PRIMARY)
                                if (ctx.followUpId != null) {
                                    ExamPairRow("Tindak Lanjut Terkait", ctx.followUpId)
                                }
                                if (ctx.sessionTitle != null) {
                                    ExamPairRow("Sesi Asal", "${ctx.sessionTitle} (${ctx.sessionDate ?: "-"})")
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.referralDestinationInput,
                            onValueChange = { viewModel.updateReferralFormFields(destinationFacility = it) },
                            label = { Text("Fasilitas Kesehatan Tujuan (Manual) *") },
                            placeholder = { Text("Contoh: Puskesmas Kecamatan / RSUD") },
                            isError = uiState.fieldErrors.containsKey("destinationFacility"),
                            supportingText = uiState.fieldErrors["destinationFacility"]?.let { err -> { Text(err) } },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("referral_form_destination_input"),
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.referralDateInput,
                            onValueChange = { viewModel.updateReferralFormFields(referralDate = it) },
                            label = { Text("Tanggal Rujukan (YYYY-MM-DD) *") },
                            isError = uiState.fieldErrors.containsKey("referralDate"),
                            supportingText = uiState.fieldErrors["referralDate"]?.let { err -> { Text(err) } },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("referral_form_date_input"),
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.referralReasonInput,
                            onValueChange = { viewModel.updateReferralFormFields(reason = it) },
                            label = { Text("Alasan Rujukan *") },
                            isError = uiState.fieldErrors.containsKey("referralReason"),
                            supportingText = uiState.fieldErrors["referralReason"]?.let { err -> { Text(err) } },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("referral_form_reason_input"),
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.referralBasisFindingsInput,
                            onValueChange = { viewModel.updateReferralFormFields(basisFindings = it) },
                            label = { Text("Temuan Dasar / Ringkasan Sumber") },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("referral_form_basis_input"),
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.referralDocumentNumberInput,
                            onValueChange = { viewModel.updateReferralFormFields(documentNumber = it) },
                            label = { Text("Nomor Surat / Dokumen Rujukan (Opsional)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("referral_form_doc_number_input"),
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.referralDocumentNotesInput,
                            onValueChange = { viewModel.updateReferralFormFields(documentNotes = it) },
                            label = { Text("Catatan Dokumen Rujukan (Opsional)") },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("referral_form_doc_notes_input"),
                        )
                    }

                    item {
                        Button(
                            onClick = { viewModel.submitReferralForm(onSaved) },
                            enabled = !uiState.isSubmitting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("referral_form_submit_button"),
                        ) {
                            Icon(Icons.Outlined.Save, contentDescription = null)
                            Text("  Simpan Usulan / Data Rujukan")
                        }
                    }
                }
            }
        }
    }
}
