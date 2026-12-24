package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.qr.PosMawarQrCodec
import com.example.ui.theme.PosMawarPureBlack
import com.example.ui.theme.PosMawarWhite
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Komponen QR Code kontras maksimum (hitam pekat #000000 di atas putih bersih #FFFFFF)
 * dengan quiet zone memadai dan modul persegi tajam bebas distorsi agar mudah dipindai kamera.
 * Modul dirender langsung dari BitMatrix asli pada resolusi layar penuh (bukan upscale bitmap).
 */
@Composable
fun PosMawarQrCodeView(
    payload: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 200.dp,
    quietZone: Dp = 16.dp,
    showBorder: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val matrix = remember(payload) {
        PosMawarQrCodec.encodeQrMatrix(payload, size = 0)
    }

    val clickableModifier = if (onClick != null) {
        Modifier.clickable(
            role = Role.Button,
            onClick = onClick,
        )
    } else {
        Modifier
    }

    Surface(
        modifier = modifier
            .size(size)
            .semantics { this.contentDescription = contentDescription }
            .then(clickableModifier),
        shape = RoundedCornerShape(14.dp),
        color = PosMawarWhite,
        border = if (showBorder) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        } else {
            null
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(quietZone),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cols = matrix.width
                val rows = matrix.height
                if (cols <= 0 || rows <= 0) return@Canvas

                // Gunakan modul persegi tajam yang diratakan ke batas piksel bulat
                // sehingga tidak ada celah subpiksel maupun efek buram saat diperbesar.
                val rawModuleSize = min(this.size.width / cols, this.size.height / rows)
                val qrWidth = rawModuleSize * cols
                val qrHeight = rawModuleSize * rows
                val offsetX = floor((this.size.width - qrWidth) / 2f)
                val offsetY = floor((this.size.height - qrHeight) / 2f)

                drawRect(color = PosMawarWhite)

                for (y in 0 until rows) {
                    val top = (offsetY + y * rawModuleSize).roundToInt().toFloat()
                    val bottom = (offsetY + (y + 1) * rawModuleSize).roundToInt().toFloat()
                    val cellHeight = bottom - top
                    if (cellHeight <= 0f) continue
                    for (x in 0 until cols) {
                        if (matrix.get(x, y)) {
                            val left = (offsetX + x * rawModuleSize).roundToInt().toFloat()
                            val right = (offsetX + (x + 1) * rawModuleSize).roundToInt().toFloat()
                            val cellWidth = right - left
                            if (cellWidth > 0f) {
                                drawRect(
                                    color = PosMawarPureBlack,
                                    topLeft = Offset(left, top),
                                    size = Size(cellWidth, cellHeight),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
