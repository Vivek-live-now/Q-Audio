package com.qaudio.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale
import kotlin.math.roundToInt

enum class SpectrogramPalette {
    ASPECT_BLUE,
    INFERNO,
    LAB_CYAN
}

@Composable
fun SpectrogramCanvas(
    result: NativeAnalysisResult,
    dbFloor: Float = -120f,
    palette: SpectrogramPalette = SpectrogramPalette.ASPECT_BLUE,
    playbackProgress: Float = 0f,
    onSeekFraction: ((Float) -> Unit)? = null,
    isFullScreen: Boolean = false,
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

    val containerMod = if (isFullScreen) {
        modifier.fillMaxSize()
    } else {
        modifier
            .fillMaxWidth()
            .height(420.dp)
            .clip(RoundedCornerShape(12.dp))
    }

    Column(
        modifier = containerMod
            .background(Color.Black)
            .padding(top = 4.dp, bottom = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            // Left Frequency Axis (Hz)
            Column(
                modifier = Modifier
                    .width(42.dp)
                    .fillMaxHeight()
                    .padding(end = 4.dp),
                horizontalAlignment = Alignment.End
            ) {
                val ticks = 8
                for (i in 0..ticks) {
                    val freq = result.maxFreqHz * (1f - i.toFloat() / ticks)
                    val label = if (freq >= 1000f) {
                        String.format(Locale.US, "%.0fk", freq / 1000f)
                    } else {
                        String.format(Locale.US, "%.0f", freq)
                    }
                    Text(
                        text = label,
                        color = QAudioColors.TextSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    if (i < ticks) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            // Main Spectrogram Viewport
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Color.Black)
                    .pointerInput(onSeekFraction) {
                        detectTapGestures { tapOffset ->
                            if (onSeekFraction != null && size.width > 0) {
                                val totalW = size.width * zoom
                                val frac = ((tapOffset.x - offsetX) / totalW).coerceIn(0f, 1f)
                                onSeekFraction(frac)
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            zoom = (zoom * gestureZoom).coerceIn(1f, 8f)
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
                            dstSize = IntSize(dstW, size.height.roundToInt()),
                            filterQuality = FilterQuality.None
                        )
                    }

                    // Subtle frequency gridlines
                    val steps = 8
                    for (i in 1 until steps) {
                        val y = size.height * (i.toFloat() / steps)
                        drawLine(
                            color = Color.White.copy(alpha = 0.07f),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1f
                        )
                    }

                    // Cutoff indicator line
                    if (result.maxFreqHz > 0f && result.detectedCutoffHz > 0f) {
                        val ratio = (result.detectedCutoffHz / result.maxFreqHz).coerceIn(0f, 1f)
                        val cutoffY = size.height * (1f - ratio)
                        drawLine(
                            color = QAudioColors.LabCyan.copy(alpha = 0.65f),
                            start = Offset(0f, cutoffY),
                            end = Offset(size.width, cutoffY),
                            strokeWidth = 1.5f
                        )
                    }

                    // Playhead line synchronized with audio player
                    if (playbackProgress > 0f) {
                        val playX = offsetX + playbackProgress * size.width * zoom
                        if (playX in 0f..size.width) {
                            drawLine(
                                color = Color.White.copy(alpha = 0.92f),
                                start = Offset(playX, 0f),
                                end = Offset(playX, size.height),
                                strokeWidth = 2.5f
                            )
                        }
                    }
                }
            }

            // Right dB Color Scale Bar
            Row(
                modifier = Modifier
                    .width(42.dp)
                    .fillMaxHeight()
                    .padding(start = 4.dp, end = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(10.dp)
                        .fillMaxHeight()
                        .background(
                            Brush.verticalGradient(
                                colors = scalePreviewColors(palette)
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(start = 3.dp)
                ) {
                    val dbSteps = 6
                    val floorInt = dbFloor.roundToInt()
                    for (i in 0..dbSteps) {
                        val dbVal = (floorInt * i) / dbSteps
                        Text(
                            text = "$dbVal",
                            color = QAudioColors.TextSecondary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        if (i < dbSteps) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Bottom Time Axis (0:00 .. duration)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 42.dp, end = 42.dp, top = 2.dp)
        ) {
            val totalSec = result.durationSeconds.coerceAtLeast(0.0)
            val timeTicks = 4
            for (i in 0..timeTicks) {
                val sec = ((totalSec * i) / timeTicks).roundToInt()
                val label = String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
                Text(
                    text = label,
                    color = QAudioColors.TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
                if (i < timeTicks) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

private fun scalePreviewColors(palette: SpectrogramPalette): List<Color> = when (palette) {
    SpectrogramPalette.ASPECT_BLUE -> listOf(
        Color(0xFFFF1700),
        Color(0xFFFFFF00),
        Color(0xFF00FF44),
        Color(0xFF00E5FF),
        Color(0xFF0020FF),
        Color(0xFF3A0078),
        Color(0xFF000000)
    )
    SpectrogramPalette.INFERNO -> listOf(
        Color(0xFFFFF5D0),
        Color(0xFFFC9B2A),
        Color(0xFFD23943),
        Color(0xFF4B0C6B),
        Color(0xFF000000)
    )
    SpectrogramPalette.LAB_CYAN -> listOf(
        Color(0xFFEBF5FF),
        Color(0xFF4DD0E1),
        Color(0xFF004F58),
        Color(0xFF000000)
    )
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
            val y = bins - 1 - b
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
    when (palette) {
        SpectrogramPalette.ASPECT_BLUE -> {
            when {
                t < 0.14f -> {
                    val u = t / 0.14f
                    r = (u * 58f).toInt()
                    g = 0
                    b = (u * 120f).toInt()
                }
                t < 0.30f -> {
                    val u = (t - 0.14f) / 0.16f
                    r = (58f * (1f - u)).toInt()
                    g = (u * 24f).toInt()
                    b = (120f + u * 135f).toInt()
                }
                t < 0.48f -> {
                    val u = (t - 0.30f) / 0.18f
                    r = 0
                    g = (24f + u * 216f).toInt()
                    b = 255
                }
                t < 0.65f -> {
                    val u = (t - 0.48f) / 0.17f
                    r = 0
                    g = (240f + u * 15f).toInt().coerceIn(0, 255)
                    b = (255f * (1f - u)).toInt()
                }
                t < 0.82f -> {
                    val u = (t - 0.65f) / 0.17f
                    r = (u * 255f).toInt()
                    g = 255
                    b = 0
                }
                else -> {
                    val u = (t - 0.82f) / 0.18f
                    r = 255
                    g = (255f * (1f - u * 0.9f)).toInt()
                    b = 0
                }
            }
        }
        SpectrogramPalette.LAB_CYAN -> {
            r = (t * t * 235f).toInt().coerceIn(0, 255)
            g = (t * 225f).toInt().coerceIn(0, 255)
            b = (15f + t * 240f).toInt().coerceIn(0, 255)
        }
        SpectrogramPalette.INFERNO -> {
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
    }
    return (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}
