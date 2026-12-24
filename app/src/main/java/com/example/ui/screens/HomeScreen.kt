package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.PosMawarLogoMark
import com.example.ui.components.PosMawarRoleCard
import com.example.ui.theme.PosMawarThemeTokens

/**
 * Halaman utama PosMawar yang bersih dan fokus:
 * hanya menampilkan logo, nama PosMawar, label "Aplikasi Administrasi Posyandu",
 * serta dua pilihan utama: Ketua Posyandu dan Kader Posyandu.
 */
@Composable
fun HomeScreen(
    onSelectKetua: () -> Unit,
    onSelectKader: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("home_screen_root"),
        contentAlignment = Alignment.Center,
    ) {
        val isWide = maxWidth >= 600.dp

        Column(
            modifier = Modifier
                .widthIn(max = if (isWide) 680.dp else 460.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            PosMawarLogoMark(
                size = 104.dp,
                modifier = Modifier.testTag("home_logo"),
            )

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = stringResource(id = R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = PosMawarThemeTokens.semantic.primaryText,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("home_app_name"),
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = stringResource(id = R.string.app_tagline),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("home_app_tagline"),
            )

            Spacer(modifier = Modifier.height(40.dp))

            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PosMawarRoleCard(
                        title = stringResource(id = R.string.role_ketua_title),
                        description = stringResource(id = R.string.role_ketua_desc),
                        icon = Icons.Outlined.AdminPanelSettings,
                        onClick = onSelectKetua,
                        testTag = "home_role_ketua_card",
                        highlighted = true,
                        modifier = Modifier.weight(1f),
                    )
                    PosMawarRoleCard(
                        title = stringResource(id = R.string.role_kader_title),
                        description = stringResource(id = R.string.role_kader_desc),
                        icon = Icons.Outlined.Badge,
                        onClick = onSelectKader,
                        testTag = "home_role_kader_card",
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PosMawarRoleCard(
                        title = stringResource(id = R.string.role_ketua_title),
                        description = stringResource(id = R.string.role_ketua_desc),
                        icon = Icons.Outlined.AdminPanelSettings,
                        onClick = onSelectKetua,
                        testTag = "home_role_ketua_card",
                        highlighted = true,
                    )
                    PosMawarRoleCard(
                        title = stringResource(id = R.string.role_kader_title),
                        description = stringResource(id = R.string.role_kader_desc),
                        icon = Icons.Outlined.Badge,
                        onClick = onSelectKader,
                        testTag = "home_role_kader_card",
                    )
                }
            }
        }
    }
}
