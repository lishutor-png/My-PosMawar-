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
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.examination.DangerSignCatalogEntry
import com.example.core.examination.SelectedDangerSignInput
import com.example.ui.theme.PosMawarThemeTokens

/**
 * Seksi pengamatan tanda yang memerlukan perhatian dan tanda bahaya terverifikasi resmi.
 * - Tidak pernah mengarang daftar tanda bahaya sendiri.
 * - Hanya menampilkan entri katalog yang dikonfigurasi dengan sumber resmi terverifikasi.
 * - Menampilkan pengingat jelas bahwa fitur ini bukan diagnosis otomatis maupun resep obat.
 */
@Composable
fun DangerSignSection(
    catalog: List<DangerSignCatalogEntry>,
    registryNotice: String,
    selectedDangerSigns: List<SelectedDangerSignInput>,
    needsAttentionFlag: Boolean,
    enabled: Boolean,
    errorText: String?,
    onToggleDangerSign: (String) -> Unit,
    onToggleNeedsAttention: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (needsAttentionFlag || selectedDangerSigns.isNotEmpty()) {
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("examination_danger_sign_section"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Tanda Perlu Perhatian & Tanda Bahaya",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Bukan diagnosis otomatis atau resep/dosis obat. Gunakan penanda ini untuk eskalasi evaluasi oleh petugas kesehatan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tandai Perlu Perhatian Petugas",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (needsAttentionFlag) "Status: Perlu perhatian / evaluasi lanjut" else "Tidak ada penanda perhatian khusus",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = needsAttentionFlag,
                    onCheckedChange = onToggleNeedsAttention,
                    enabled = enabled,
                    modifier = Modifier.testTag("examination_switch_needs_attention"),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = registryNotice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (catalog.isNotEmpty()) {
                catalog.forEach { entry ->
                    val selectedItem = selectedDangerSigns.firstOrNull {
                        it.code.equals(entry.code, ignoreCase = true)
                    }
                    val isChecked = selectedItem != null
                    Surface(
                        onClick = { if (enabled) onToggleDangerSign(entry.code) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (isChecked) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isChecked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("examination_danger_sign_${entry.code.lowercase()}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { if (enabled) onToggleDangerSign(entry.code) },
                                enabled = enabled,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (entry.description.isNotBlank() && entry.description != entry.label) {
                                    Text(
                                        text = entry.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = "${entry.sourceName} • ${entry.guidelineVersion} (${entry.effectiveDate})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PosMawarThemeTokens.semantic.primaryText,
                                )
                                if (selectedItem != null) {
                                    val roleBadge = if (selectedItem.recordedByRoleType == "TENAGA_KESEHATAN") {
                                        "Diverifikasi Tenaga Kesehatan"
                                    } else {
                                        "Penanda Awal Kader"
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    PosMawarBadge(
                                        text = roleBadge,
                                        tone = if (selectedItem.recordedByRoleType == "TENAGA_KESEHATAN") {
                                            BadgeTone.ERROR
                                        } else {
                                            BadgeTone.DEMO
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            errorText?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
