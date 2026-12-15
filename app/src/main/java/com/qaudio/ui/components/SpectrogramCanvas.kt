package com.qaudio.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale
import kotlin.math.roundToInt

enum class SpectrogramPalette {
    INFERNO,
    LAB_CYAN
}

@Composable
fun SpectrogramCanvas(
    result: NativeAnalysisResult,
    dbFloor: Float = -110f,
    palette: SpectrogramPalette = SpectrogramPalette.INFERNO,
    modifier: Modifier = Modifier
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }

    val bitmap: ImageBitmap? = remember(
        result.timeColumns,
        result.freqBins,
        result.spectrogramDb,
        dbFloor,
        palette
    ) {
        buildSpectrogramBitmap(
            cols = result.timeColumns,
            bins = result.freqBins,
            magnitudesDb = result.spectrogramDb,
            dbFloor = dbFloor,
            palette = palette
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(280.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(QAudioColors.ViewportBlack)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    zoom = (zoom * gestureZoom).coerceIn(1f, 6f)
                    offsetX = (offsetX + pan.x).coerceIn(-(size.width * (zoom - 1f)), 0f)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            bitmap?.let { img ->
                val dstW = (size.width * zoom).roundToInt()
                drawImage(
                    image = img,
                    dstOffset = IntOffset(offsetX.roundToInt(), 0),
                    dstSize = IntSize(dstW, size.height.roundToInt())
                )
            }

            // Horizontal frequency gridlines (4 divisions)
            val steps = 4
            for (i in 1 until steps) {
                val y = size.height * (i.toFloat() / steps)
                drawLine(
                    color = QAudioColors.GridLine.copy(alpha = 0.65f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f
                )
            }

            // Cutoff marker line
            if (result.maxFreqHz > 0f && result.detectedCutoffHz > 0f) {
                val ratio = (result.detectedCutoffHz / result.maxFreqHz).coerceIn(0f, 1f)
                val cutoffY = size.height * (1f - ratio)
                drawLine(
                    color = QAudioColors.LabCyan.copy(alpha = 0.85f),
                    start = Offset(0f, cutoffY),
                    end = Offset(size.width, cutoffY),
                    strokeWidth = 2f
                )
            }
        }

        // Nyquist label
        Text(
            text = String.format(Locale.US, "%.1f kHz", result.maxFreqHz / 1000f),
            style = MonoReadoutStyle,
            color = QAudioColors.TextSecondary,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
        )

        Text(
            text = String.format(Locale.US, "Cutoff %.1f kHz", result.detectedCutoffHz / 1000f),
            style = MonoReadoutStyle,
            color = QAudioColors.LabCyan,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
        )
    }
}

private fun buildSpectrogramBitmap(
    cols: Int,
    bins: Int,
    magnitudesDb: FloatArray,
    dbFloor: Float,
    palette: SpectrogramPalette
): ImageBitmap? {
    if (cols <= 0 || bins <= 0 || magnitudesDb.size < cols * bins) return null
    val pixels = IntArray(cols * bins)
    val range = (0f - dbFloor).coerceAtLeast(10f)

    for (x in 0 until cols) {
        for (b in 0 until bins) {
            val db = magnitudesDb[x * bins + b]
            val norm = ((db - dbFloor) / range).coerceIn(0f, 1f)
            val y = bins - 1 - b // Flip so high frequencies are at the top
            pixels[y * cols + x] = mapColor(norm, palette)
        }
    }

    val bmp = android.graphics.Bitmap.createBitmap(
        pixels,
        cols,
        bins,
        android.graphics.Bitmap.Config.ARGB_8888
    )
    return bmp.asImageBitmap()
}

private fun mapColor(t: Float, palette: SpectrogramPalette): Int {
    val r: Int
    val g: Int
    val b: Int
    if (palette == SpectrogramPalette.LAB_CYAN) {
        r = (t * t * 235f).toInt().coerceIn(0, 255)
        g = (t * 225f).toInt().coerceIn(0, 255)
        b = (15f + t * 240f).toInt().coerceIn(0, 255)
    } else {
        // Perceptual Inferno-inspired ramp
        when {
            t < 0.25f -> {
                val u = t / 0.25f
                r = (u * 75f).toInt()
                g = (u * 12f).toInt()
                b = (12f + u * 95f).toInt()
            }
            t < 0.55f -> {
                val u = (t - 0.25f) / 0.30f
                r = (75f + u * 135f).toInt()
                g = (12f + u * 45f).toInt()
                b = (107f - u * 40f).toInt()
            }
            t < 0.82f -> {
                val u = (t - 0.55f) / 0.27f
                r = (210f + u * 42f).toInt()
                g = (57f + u * 130f).toInt()
                b = (67f - u * 50f).toInt()
            }
            else -> {
                val u = (t - 0.82f) / 0.18f
                r = 255
                g = (187f + u * 68f).toInt().coerceIn(0, 255)
                b = (17f + u * 210f).toInt().coerceIn(0, 255)
            }
        }
    }
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
