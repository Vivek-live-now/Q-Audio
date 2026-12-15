package com.qaudio.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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

private data class CrosshairInfo(
    val xPx: Float,
    val yPx: Float,
    val timeSec: Int,
    val freqHz: Float,
    val db: Float
)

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
    var viewportWidthPx by remember { mutableFloatStateOf(1f) }
    var crosshair by remember { mutableStateOf<CrosshairInfo?>(null) }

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

    val freqTicks = remember(result.maxFreqHz) {
        buildFrequencyTicks(result.maxFreqHz)
    }

    val containerMod = if (isFullScreen) {
        modifier.fillMaxSize()
    } else {
        modifier
            .fillMaxWidth()
            .height(420.dp)
            .clip(RoundedCornerShape(12.dp))
    }

    fun updateCrosshair(pos: Offset, width: Int, height: Int) {
        if (width <= 0 || height <= 0 || result.maxFreqHz <= 0f) return
        val clampedX = pos.x.coerceIn(0f, width.toFloat())
        val clampedY = pos.y.coerceIn(0f, height.toFloat())
        val totalW = width * zoom
        val timeFrac = ((clampedX - offsetX) / totalW).coerceIn(0f, 1f)
        val freqFrac = (1f - clampedY / height).coerceIn(0f, 1f)

        val col = (timeFrac * (result.timeColumns - 1)).roundToInt()
            .coerceIn(0, (result.timeColumns - 1).coerceAtLeast(0))
        val bin = (freqFrac * (result.freqBins - 1)).roundToInt()
            .coerceIn(0, (result.freqBins - 1).coerceAtLeast(0))
        val idx = col * result.freqBins + bin
        val db = result.spectrogramDb.getOrElse(idx) { dbFloor }

        crosshair = CrosshairInfo(
            xPx = clampedX,
            yPx = clampedY,
            timeSec = (timeFrac * result.durationSeconds).roundToInt(),
            freqHz = freqFrac * result.maxFreqHz,
            db = db
        )
        onSeekFraction?.invoke(timeFrac)
    }

    Column(
        modifier = containerMod
            .background(Color.Black)
            .padding(top = 6.dp, bottom = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            // Left Frequency Axis (Hz) aligned exactly to gridlines
            BoxWithConstraints(
                modifier = Modifier
                    .width(42.dp)
                    .fillMaxHeight()
                    .padding(end = 4.dp)
            ) {
                val heightPx = with(LocalDensity.current) { maxHeight.toPx() }
                val textHalfPx = with(LocalDensity.current) { 6.dp.toPx() }
                freqTicks.forEach { freq ->
                    val ratio = (freq / result.maxFreqHz.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val yPx = ((1f - ratio) * heightPx - textHalfPx)
                        .coerceIn(0f, (heightPx - textHalfPx * 2).coerceAtLeast(0f))
                    val label = if (freq == 0f) {
                        "0"
                    } else if (freq >= 1000f) {
                        String.format(Locale.US, "%.0fk", freq / 1000f)
                    } else {
                        String.format(Locale.US, "%.0f", freq)
                    }
                    Text(
                        text = label,
                        color = QAudioColors.TextSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset { IntOffset(0, yPx.roundToInt()) }
                    )
                }
            }

            // Main Spectrogram Viewport
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Color.Black)
                    .pointerInput(result, zoom, offsetX) {
                        detectTapGestures(
                            onDoubleTap = { tapOffset ->
                                if (size.width > 0) {
                                    val totalW = size.width * zoom
                                    val frac = ((tapOffset.x - offsetX) / totalW).coerceIn(0f, 1f)
                                    onSeekFraction?.invoke(frac)
                                }
                            }
                        )
                    }
                    .pointerInput(result, zoom, offsetX) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { start ->
                                updateCrosshair(start, size.width, size.height)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                updateCrosshair(change.position, size.width, size.height)
                            },
                            onDragEnd = { crosshair = null },
                            onDragCancel = { crosshair = null }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { centroid, pan, gestureZoom, _ ->
                            val oldZoom = zoom
                            val newZoom = (oldZoom * gestureZoom).coerceIn(1f, 10f)
                            val zoomChange = newZoom / oldZoom
                            val newOffset = (offsetX - centroid.x) * zoomChange + centroid.x + pan.x
                            zoom = newZoom
                            offsetX = newOffset.coerceIn(-(size.width * (newZoom - 1f)), 0f)
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    viewportWidthPx = size.width.coerceAtLeast(1f)
                    bitmap?.let { img ->
                        val dstW = (size.width * zoom).roundToInt()
                        drawImage(
                            image = img,
                            dstOffset = IntOffset(offsetX.roundToInt(), 0),
                            dstSize = IntSize(dstW, size.height.roundToInt()),
                            filterQuality = FilterQuality.None
                        )
                    }

                    // Frequency gridlines matching exact Y-axis ticks
                    freqTicks.forEach { freq ->
                        if (freq > 0f && freq < result.maxFreqHz) {
                            val ratio = (freq / result.maxFreqHz).coerceIn(0f, 1f)
                            val y = size.height * (1f - ratio)
                            drawLine(
                                color = Color.White.copy(alpha = 0.08f),
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1f
                            )
                        }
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

                    // Precision long-press crosshair
                    crosshair?.let { ch ->
                        drawLine(
                            color = QAudioColors.LabCyan.copy(alpha = 0.9f),
                            start = Offset(ch.xPx, 0f),
                            end = Offset(ch.xPx, size.height),
                            strokeWidth = 1.5f
                        )
                        drawLine(
                            color = QAudioColors.LabCyan.copy(alpha = 0.9f),
                            start = Offset(0f, ch.yPx),
                            end = Offset(size.width, ch.yPx),
                            strokeWidth = 1.5f
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 5.dp.toPx(),
                            center = Offset(ch.xPx, ch.yPx)
                        )
                    }
                }

                // Live Crosshair Readout Pill
                crosshair?.let { ch ->
                    val timeStr = String.format(Locale.US, "%d:%02d", ch.timeSec / 60, ch.timeSec % 60)
                    val freqStr = String.format(Locale.US, "%.1f kHz", ch.freqHz / 1000f)
                    val dbStr = String.format(Locale.US, "%.0f dB", ch.db)
                    Text(
                        text = "$timeStr • $freqStr • $dbStr",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                // 1x Zoom Reset Pill
                if (zoom > 1.05f) {
                    Text(
                        text = String.format(Locale.US, "%.1f× Reset", zoom),
                        color = QAudioColors.LabCyan,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .clickable {
                                zoom = 1f
                                offsetX = 0f
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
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

        // Bottom Time Axis (updates dynamically with zoom & pan)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 42.dp, end = 42.dp, top = 2.dp)
        ) {
            val totalSec = result.durationSeconds.coerceAtLeast(0.0)
            val startFrac = (-offsetX / (viewportWidthPx * zoom)).coerceIn(0f, 1f)
            val spanFrac = (1f / zoom).coerceIn(0f, 1f)
            val timeTicks = 4
            for (i in 0..timeTicks) {
                val frac = (startFrac + (spanFrac * i) / timeTicks).coerceIn(0f, 1f)
                val sec = (totalSec * frac).roundToInt()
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

private fun buildFrequencyTicks(maxFreqHz: Float): List<Float> {
    if (maxFreqHz <= 0f) return listOf(0f)
    val step = when {
        maxFreqHz <= 26000f -> 2000f
        maxFreqHz <= 52000f -> 4000f
        else -> 8000f
    }
    val ticks = mutableListOf<Float>()
    var f = 0f
    while (f <= maxFreqHz + 1f) {
        ticks.add(f)
        f += step
    }
    return ticks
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
