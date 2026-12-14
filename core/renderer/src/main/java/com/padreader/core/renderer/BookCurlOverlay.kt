package com.padreader.core.renderer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun BookCurlOverlay(
    progress: Float,
    isForward: Boolean,
    paperColor: Color,
    modifier: Modifier = Modifier
) {
    if (progress <= 0.005f || progress >= 0.995f) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val foldX = if (isForward) w * (1f - progress) else w * progress
        val curlWidth = (w * 0.16f * sin(progress * PI).toFloat()).coerceAtLeast(18f)

        if (isForward) {
            val shadowW = (curlWidth * 0.9f).coerceAtLeast(24f)
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.26f), Color.Transparent),
                    startX = foldX,
                    endX = (foldX + shadowW).coerceAtMost(w)
                ),
                topLeft = Offset(foldX, 0f),
                size = Size(shadowW.coerceAtMost(w - foldX), h)
            )
            val stripLeft = (foldX - curlWidth).coerceAtLeast(0f)
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.14f),
                        paperColor.copy(alpha = 0.96f),
                        Color.White.copy(alpha = 0.85f),
                        paperColor.copy(alpha = 0.90f),
                        Color.Black.copy(alpha = 0.18f)
                    ),
                    startX = stripLeft,
                    endX = foldX
                ),
                topLeft = Offset(stripLeft, 0f),
                size = Size((foldX - stripLeft).coerceAtLeast(1f), h)
            )
        } else {
            val shadowW = (curlWidth * 0.9f).coerceAtLeast(24f)
            val shadowStart = (foldX - shadowW).coerceAtLeast(0f)
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.26f)),
                    startX = shadowStart,
                    endX = foldX
                ),
                topLeft = Offset(shadowStart, 0f),
                size = Size((foldX - shadowStart).coerceAtLeast(1f), h)
            )
            val stripRight = (foldX + curlWidth).coerceAtMost(w)
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.18f),
                        paperColor.copy(alpha = 0.90f),
                        Color.White.copy(alpha = 0.85f),
                        paperColor.copy(alpha = 0.96f),
                        Color.Black.copy(alpha = 0.14f)
                    ),
                    startX = foldX,
                    endX = stripRight
                ),
                topLeft = Offset(foldX, 0f),
                size = Size((stripRight - foldX).coerceAtLeast(1f), h)
            )
        }
    }
}
