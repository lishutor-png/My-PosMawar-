package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.PosMawarRadius
import com.example.ui.theme.PosMawarSpacing
import com.example.ui.theme.PosMawarThemeTokens

/**
 * Logo PosMawar bersih tanpa bingkai lingkaran tebal untuk Splash Screen dan Halaman Utama.
 */
@Composable
fun PosMawarLogoMark(
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(id = R.drawable.ic_posmawar_fg),
        contentDescription = stringResource(id = R.string.cd_app_emblem),
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}

/**
 * TopAppBar standar biru-putih PosMawar dengan tombol kembali 48dp dan garis pemisah tipis.
 * Menggunakan pasangan warna tema aktif agar kontras tetap tinggi di Light maupun Dark theme.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosMawarHeaderBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backTestTag: String = "posmawar_back_button",
    actions: @Composable () -> Unit = {},
) {
    Column {
        CenterAlignedTopAppBar(
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            navigationIcon = {
                if (onBack != null) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag(backTestTag),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.cd_back_button),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            },
            actions = { actions() },
            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                actionIconContentColor = MaterialTheme.colorScheme.onSurface,
            ),
        )
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
        )
    }
}

/**
 * Card bersih dengan garis tepi lembut dan ruang napas lega (adaptif Light/Dark theme).
 */
@Composable
fun PosMawarCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    contentPadding: Dp = PosMawarSpacing.cardPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PosMawarRadius.card),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(0.75.dp, borderColor.copy(alpha = 0.85f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/**
 * Card pilihan peran utama besar pada Halaman Utama (Ketua Posyandu / Kader Posyandu).
 */
@Composable
fun PosMawarRoleCard(
    title: String,
    description: String,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    val semantic = PosMawarThemeTokens.semantic
    val borderColor = if (highlighted) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outline
    }
    val iconContainer = if (highlighted) MaterialTheme.colorScheme.primary else semantic.primaryContainer
    val iconTint = if (highlighted) MaterialTheme.colorScheme.onPrimary else semantic.primaryText

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(PosMawarRadius.cardLarge),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = iconContainer,
                contentColor = iconTint,
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = semantic.primaryText,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/**
 * Judul kelompok menu dengan kontras teks biru AA (Light & Dark theme).
 */
@Composable
fun PosMawarGroupTitle(
    title: String,
    modifier: Modifier = Modifier,
) {
    val semantic = PosMawarThemeTokens.semantic
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = semantic.primaryText,
        modifier = modifier.padding(top = 6.dp, bottom = 2.dp),
    )
}

/**
 * Baris menu navigasi konsisten untuk area Ketua Posyandu dan area Kader Posyandu.
 * Mendukung status terkunci RBAC secara jelas dengan kontras terbaca.
 */
@Composable
fun PosMawarMenuRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    badgeTone: BadgeTone = BadgeTone.PRIMARY,
    locked: Boolean = false,
) {
    val semantic = PosMawarThemeTokens.semantic
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(PosMawarRadius.card),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            0.75.dp,
            if (locked) MaterialTheme.colorScheme.outline.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline,
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (locked) semantic.neutralContainer else semantic.primaryContainer,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (locked) Icons.Outlined.Lock else icon,
                        contentDescription = null,
                        tint = if (locked) semantic.onNeutralContainer else semantic.primaryText,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (locked) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 2,
                        softWrap = true,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!badgeText.isNullOrBlank()) {
                        PosMawarBadge(text = badgeText, tone = badgeTone)
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = if (locked) Icons.Outlined.Lock else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = if (locked) MaterialTheme.colorScheme.onSurfaceVariant else semantic.primaryText,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Mengembalikan pasangan (background, foreground) terverifikasi WCAG AA untuk setiap BadgeTone.
 */
@Composable
fun badgeToneColors(tone: BadgeTone): Pair<Color, Color> {
    val semantic = PosMawarThemeTokens.semantic
    return when (tone) {
        BadgeTone.SUCCESS -> semantic.successContainer to semantic.onSuccessContainer
        BadgeTone.WARNING, BadgeTone.DEMO -> semantic.warningContainer to semantic.onWarningContainer
        BadgeTone.ERROR -> semantic.errorContainer to semantic.onErrorContainer
        BadgeTone.NEUTRAL -> semantic.neutralContainer to semantic.onNeutralContainer
        BadgeTone.PRIMARY, BadgeTone.ROSE -> semantic.primaryContainer to semantic.primaryText
    }
}

/**
 * Status card sederhana untuk peringatan RBAC, status offline, atau pesan informasi.
 * Selalu memakai pasangan warna semantik dari tema aktif (WCAG AA >= 4.9:1).
 */
@Composable
fun PosMawarStatusNotice(
    title: String,
    message: String,
    icon: ImageVector,
    tone: BadgeTone,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val (bg, fg) = badgeToneColors(tone)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PosMawarRadius.card),
        color = bg,
        contentColor = fg,
        border = BorderStroke(0.75.dp, fg.copy(alpha = 0.22f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(20.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = fg,
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (action != null) {
                action()
            }
        }
    }
}

@Composable
fun PosMawarVerticalGap(height: Dp = PosMawarSpacing.md) {
    Spacer(modifier = Modifier.height(height))
}
