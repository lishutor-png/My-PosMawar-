package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.PosMawarLogoMark
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.delay

/**
 * Splash screen minimalis PosMawar: latar putih bersih dan hanya menampilkan logo di tengah layar.
 * Durasi tampil sekitar 2,3 detik sebelum masuk ke halaman utama.
 */
@Composable
fun SplashScreen(
    onEnterApp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) {
        delay(2300)
        onEnterApp()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("splash_screen_root"),
        contentAlignment = Alignment.Center,
    ) {
        PosMawarLogoMark(
            size = 148.dp,
            modifier = Modifier.testTag("splash_logo"),
        )
    }
}
