package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.qr.PosMawarQrCodec

@Composable
fun PosMawarQrCodeView(
    payload: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
) {
    val matrix = remember(payload) {
        PosMawarQrCodec.encodeQrMatrix(payload, size = 220)
    }

    Surface(
        modifier = modifier
            .size(size)
            .semantics { this.contentDescription = contentDescription },
        shape = MaterialTheme.shapes.medium,
        color = Color.White,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cols = matrix.width
                val rows = matrix.height
                if (cols <= 0 || rows <= 0) return@Canvas
                val cellWidth = this.size.width / cols
                val cellHeight = this.size.height / rows
                val cellSize = Size(cellWidth + 0.5f, cellHeight + 0.5f)
                val darkColor = Color(0xFF0A2540)

                for (y in 0 until rows) {
                    for (x in 0 until cols) {
                        if (matrix.get(x, y)) {
                            drawRect(
                                color = darkColor,
                                topLeft = Offset(x * cellWidth, y * cellHeight),
                                size = cellSize,
                            )
                        }
                    }
                }
            }
        }
    }
}
