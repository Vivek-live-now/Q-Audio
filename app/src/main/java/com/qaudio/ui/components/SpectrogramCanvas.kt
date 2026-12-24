package com.qaudio.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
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
    SPEK,
    STANDARD_BLUE,
    CLASSIC_BLUE,
    INFERNO,
    LAB_CYAN
}

private enum class SpectroZoomAxis(val label: String) {
    BOTH("⤢ X·Y"),
    TIME_X("↔ Time"),
    FREQ_Y("↕ Freq");

    fun next(): SpectroZoomAxis = when (this) {
        BOTH -> TIME_X
        TIME_X -> FREQ_Y
        FREQ_Y -> BOTH
    }
}

private data class CrosshairInfo(
    val xPx: Float,
    val yPx: Float,
    val timeSec: Int,
    val freqHz: Float,
    val db: Float
)

private data class ColorStop(val t: Float, val r: Int, val g: Int, val b: Int)

private val STANDARD_BLUE_STOPS = listOf(
    ColorStop(0.00f, 0, 0, 0),
    ColorStop(0.17f, 58, 0, 128),
    ColorStop(0.33f, 0, 32, 255),
    ColorStop(0.50f, 0, 229, 255),
    ColorStop(0.67f, 0, 255, 64),
    ColorStop(0.83f, 255, 255, 0),
    ColorStop(1.00f, 255, 0, 0)
)

private val CLASSIC_BLUE_STOPS = listOf(
    ColorStop(0.00f, 0, 0, 0),
    ColorStop(0.08f, 59, 0, 122),
    ColorStop(0.22f, 0, 24, 255),
    ColorStop(0.41f, 0, 229, 255),
    ColorStop(0.58f, 0, 255, 32),
    ColorStop(0.79f, 255, 255, 0),
    ColorStop(1.00f, 255, 16, 0)
)

private val INFERNO_STOPS = listOf(
    ColorStop(0.00f, 0, 0, 0),
    ColorStop(0.25f, 75, 12, 107),
    ColorStop(0.55f, 210, 57, 67),
    ColorStop(0.82f, 252, 155, 42),
    ColorStop(1.00f, 255, 245, 208)
)

private val LAB_CYAN_STOPS = listOf(
    ColorStop(0.00f, 0, 0, 0),
    ColorStop(0.35f, 0, 79, 88),
    ColorStop(0.72f, 77, 208, 225),
    ColorStop(1.00f, 235, 245, 255)
)

@Composable
fun SpectrogramCanvas(
    result: NativeAnalysisResult,
    dbFloor: Float = -120f,
    palette: SpectrogramPalette = SpectrogramPalette.STANDARD_BLUE,
    playbackProgress: Float = 0f,
    onSeekFraction: ((Float) -> Unit)? = null,
    isFullScreen: Boolean = false,
    useLogScale: Boolean = false,
    modifier: Modifier = Modifier
) {
    var zoomX by remember(result) { mutableFloatStateOf(1f) }
    var zoomY by remember(result) { mutableFloatStateOf(1f) }
    var offsetX by remember(result) { mutableFloatStateOf(0f) }
    var offsetY by remember(result) { mutableFloatStateOf(0f) }
    var zoomAxisMode by remember { mutableStateOf(SpectroZoomAxis.BOTH) }
    var viewportWidthPx by remember { mutableFloatStateOf(1f) }
    var crosshair by remember { mutableStateOf<CrosshairInfo?>(null) }
    var touchPing by remember { mutableIntStateOf(0) }
    var controlsVisible by remember { mutableStateOf(false) }

    val isZoomed = zoomX > 1.05f || zoomY > 1.05f

    LaunchedEffect(touchPing, isZoomed) {
        if (touchPing > 0 || isZoomed) {
            controlsVisible = true
            delay(2500L)
            controlsVisible = false
        } else {
            controlsVisible = false
        }
    }

    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val currentZoomX by rememberUpdatedState(zoomX)
    val currentZoomY by rememberUpdatedState(zoomY)
    val currentOffsetX by rememberUpdatedState(offsetX)
    val currentOffsetY by rememberUpdatedState(offsetY)
    val currentAxisMode by rememberUpdatedState(zoomAxisMode)
    val currentOnSeek by rememberUpdatedState(onSeekFraction)
    val currentUseLog by rememberUpdatedState(useLogScale)

    val bitmap: ImageBitmap? = remember(
        result.timeColumns,
        result.freqBins,
        result.spectrogramDb,
        result.maxFreqHz,
        dbFloor,
        palette,
        useLogScale
    ) {
        buildAndroidSpectrogramBitmap(
            cols = result.timeColumns,
            bins = result.freqBins,
            magnitudesDb = result.spectrogramDb,
            dbFloor = dbFloor,
            palette = palette,
            useLogScale = useLogScale,
            maxFreqHz = result.maxFreqHz
        )?.asImageBitmap()
    }

    val revealProgress = remember(result) { Animatable(0f) }
    LaunchedEffect(result) {
        revealProgress.snapTo(0f)
        revealProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing)
        )
    }

    val visibleFreqSpanHz = (result.maxFreqHz / zoomY.coerceAtLeast(1f)).coerceAtLeast(1f)
    val freqTicks = remember(result.maxFreqHz, visibleFreqSpanHz, useLogScale) {
        buildFrequencyTicks(result.maxFreqHz, visibleFreqSpanHz, useLogScale)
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
        val totalW = width * currentZoomX
        val totalH = height * currentZoomY
        val timeFrac = ((clampedX - currentOffsetX) / totalW).coerceIn(0f, 1f)
        val yRatio = (1f - (clampedY - currentOffsetY) / totalH).coerceIn(0f, 1f)
        val freqHz = ratioToFrequency(yRatio, result.maxFreqHz, currentUseLog)
        val freqFrac = (freqHz / result.maxFreqHz).coerceIn(0f, 1f)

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
            freqHz = freqHz,
            db = db
        )
        currentOnSeek?.invoke(timeFrac)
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
            // Left Frequency Axis (Hz) dynamically scaled & shifted with Y-zoom/pan
            BoxWithConstraints(
                modifier = Modifier
                    .width(46.dp)
                    .fillMaxHeight()
                    .clipToBounds()
                    .padding(end = 4.dp)
            ) {
                val heightPx = with(LocalDensity.current) { maxHeight.toPx() }
                val textHalfPx = with(LocalDensity.current) { 8.dp.toPx() }
                freqTicks.forEach { freq ->
                    val ratio = frequencyToRatio(freq, result.maxFreqHz, useLogScale)
                    val screenY = offsetY + (1f - ratio) * heightPx * zoomY
                    if (screenY in -textHalfPx..(heightPx + textHalfPx)) {
                        val yPx = (screenY - textHalfPx)
                            .coerceIn(0f, (heightPx - textHalfPx * 2).coerceAtLeast(0f))
                        val label = when {
                            freq <= 0f -> "0"
                            freq >= 1000f -> {
                                val khz = freq / 1000f
                                val whole = khz.roundToInt().toFloat()
                                val tenths = (khz * 10f).roundToInt() / 10f
                                when {
                                    kotlin.math.abs(khz - whole) < 0.02f -> String.format(Locale.US, "%.0fk", khz)
                                    kotlin.math.abs(khz - tenths) < 0.02f -> String.format(Locale.US, "%.1fk", khz)
                                    else -> String.format(Locale.US, "%.2fk", khz)
                                }
                            }
                            else -> String.format(Locale.US, "%.0f", freq)
                        }
                        Text(
                            text = label,
                            color = QAudioColors.TextSecondary,
                            fontSize = 10.sp,
                            lineHeight = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset { IntOffset(0, yPx.roundToInt()) }
                        )
                    }
                }
            }

            // Main Spectrogram Viewport with independent 2-axis pinch & pan + long-press crosshair
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clipToBounds()
                    .background(Color.Black)
                    .pointerInput(result) {
                        var lastTapTime = 0L
                        var lastTapPos = Offset.Zero
                        val touchSlop = viewConfiguration.touchSlop
                        val minAxisSpanPx = with(density) { 20.dp.toPx() }
                        val longPressMs = 300L
                        val doubleTapMs = viewConfiguration.doubleTapTimeoutMillis

                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            touchPing++
                            var mode = 0 // 0=pending, 1=scrub, 2=transform
                            var currentPos = down.position

                            val waitResult = withTimeoutOrNull(longPressMs) {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2) {
                                        mode = 2
                                        return@withTimeoutOrNull "transform"
                                    }
                                    val ch = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                    if (ch == null || !ch.pressed) {
                                        val now = System.currentTimeMillis()
                                        if (now - lastTapTime <= doubleTapMs &&
                                            (currentPos - lastTapPos).getDistance() <= touchSlop * 4f
                                        ) {
                                            if (size.width > 0) {
                                                val totalW = size.width * currentZoomX
                                                val frac = ((currentPos.x - currentOffsetX) / totalW)
                                                    .coerceIn(0f, 1f)
                                                currentOnSeek?.invoke(frac)
                                            }
                                            lastTapTime = 0L
                                        } else {
                                            lastTapTime = now
                                            lastTapPos = currentPos
                                        }
                                        return@withTimeoutOrNull "up"
                                    }
                                    currentPos = ch.position
                                    if ((currentPos - down.position).getDistance() > touchSlop) {
                                        if (currentZoomX > 1.01f || currentZoomY > 1.01f) {
                                            mode = 2
                                            return@withTimeoutOrNull "transform"
                                        }
                                        return@withTimeoutOrNull "scroll"
                                    }
                                }
                            }

                            if (waitResult == null) {
                                // Long-press timeout reached: enter crosshair scrub mode
                                mode = 1
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                updateCrosshair(currentPos, size.width, size.height)

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val active = event.changes.firstOrNull { it.pressed } ?: break
                                    active.consume()
                                    updateCrosshair(active.position, size.width, size.height)
                                }
                                crosshair = null
                            } else if (mode == 2) {
                                // Independent two-axis pinch-to-zoom & 2D pan mode
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break

                                    val rawPan = event.calculatePan()
                                    val pan = if (rawPan == Offset.Unspecified) Offset.Zero else rawPan
                                    val centroid = event.calculateCentroid(useCurrent = false)

                                    var scaleX = 1f
                                    var scaleY = 1f
                                    if (pressed.size >= 2) {
                                        when (currentAxisMode) {
                                            SpectroZoomAxis.TIME_X -> {
                                                scaleX = event.calculateZoom().coerceIn(0.65f, 1.55f)
                                            }
                                            SpectroZoomAxis.FREQ_Y -> {
                                                scaleY = event.calculateZoom().coerceIn(0.65f, 1.55f)
                                            }
                                            SpectroZoomAxis.BOTH -> {
                                                val prevMinX = pressed.minOf { it.previousPosition.x }
                                                val prevMaxX = pressed.maxOf { it.previousPosition.x }
                                                val currMinX = pressed.minOf { it.position.x }
                                                val currMaxX = pressed.maxOf { it.position.x }
                                                val prevSpanX = prevMaxX - prevMinX
                                                val currSpanX = currMaxX - currMinX

                                                val prevMinY = pressed.minOf { it.previousPosition.y }
                                                val prevMaxY = pressed.maxOf { it.previousPosition.y }
                                                val currMinY = pressed.minOf { it.position.y }
                                                val currMaxY = pressed.maxOf { it.position.y }
                                                val prevSpanY = prevMaxY - prevMinY
                                                val currSpanY = currMaxY - currMinY

                                                if (prevSpanX >= minAxisSpanPx && currSpanX >= minAxisSpanPx) {
                                                    scaleX = (currSpanX / prevSpanX).coerceIn(0.65f, 1.55f)
                                                }
                                                if (prevSpanY >= minAxisSpanPx && currSpanY >= minAxisSpanPx) {
                                                    scaleY = (currSpanY / prevSpanY).coerceIn(0.65f, 1.55f)
                                                }
                                            }
                                        }
                                    }

                                    val oldZoomX = currentZoomX
                                    val oldZoomY = currentZoomY
                                    val newZoomX = (oldZoomX * scaleX).coerceIn(1f, 12f)
                                    val newZoomY = (oldZoomY * scaleY).coerceIn(1f, 12f)
                                    val ratioX = newZoomX / oldZoomX
                                    val ratioY = newZoomY / oldZoomY

                                    val anchorX = if (centroid == Offset.Unspecified) size.width * 0.5f else centroid.x
                                    val anchorY = if (centroid == Offset.Unspecified) size.height * 0.5f else centroid.y

                                    val maxNegOffX = -(size.width * (newZoomX - 1f)).coerceAtLeast(0f)
                                    val maxNegOffY = -(size.height * (newZoomY - 1f)).coerceAtLeast(0f)
                                    val newOffX = ((currentOffsetX - anchorX) * ratioX + anchorX + pan.x)
                                        .coerceIn(maxNegOffX, 0f)
                                    val newOffY = ((currentOffsetY - anchorY) * ratioY + anchorY + pan.y)
                                        .coerceIn(maxNegOffY, 0f)

                                    zoomX = newZoomX
                                    zoomY = newZoomY
                                    offsetX = newOffX
                                    offsetY = newOffY
                                    touchPing++
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    viewportWidthPx = size.width.coerceAtLeast(1f)
                    val rev = revealProgress.value
                    val revealRight = size.width * rev

                    clipRect(left = 0f, top = 0f, right = revealRight, bottom = size.height) {
                        bitmap?.let { img ->
                            val dstW = (size.width * zoomX).roundToInt().coerceAtLeast(1)
                            val dstH = (size.height * zoomY).roundToInt().coerceAtLeast(1)
                            drawImage(
                                image = img,
                                dstOffset = IntOffset(offsetX.roundToInt(), offsetY.roundToInt()),
                                dstSize = IntSize(dstW, dstH),
                                filterQuality = FilterQuality.None
                            )
                        }
                    }

                    if (rev < 0.999f) {
                        val trailW = 24.dp.toPx()
                        val trailLeft = (revealRight - trailW).coerceAtLeast(0f)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, QAudioColors.LabCyan.copy(alpha = 0.35f)),
                                startX = trailLeft,
                                endX = revealRight
                            ),
                            topLeft = Offset(trailLeft, 0f),
                            size = Size(revealRight - trailLeft, size.height)
                        )
                        drawLine(
                            color = QAudioColors.LabCyan,
                            start = Offset(revealRight, 0f),
                            end = Offset(revealRight, size.height),
                            strokeWidth = 2.dp.toPx()
                        )
                    }

                    // Frequency gridlines matching zoomed Y-axis ticks
                    freqTicks.forEach { freq ->
                        if (freq > 0f && freq < result.maxFreqHz) {
                            val ratio = frequencyToRatio(freq, result.maxFreqHz, useLogScale)
                            val y = offsetY + (1f - ratio) * size.height * zoomY
                            if (y in 0f..size.height) {
                                drawLine(
                                    color = Color.White.copy(alpha = 0.08f),
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = 1f
                                )
                            }
                        }
                    }

                    // Cutoff indicator line
                    if (result.maxFreqHz > 0f && result.detectedCutoffHz > 0f) {
                        val ratio = frequencyToRatio(result.detectedCutoffHz, result.maxFreqHz, useLogScale)
                        val cutoffY = offsetY + (1f - ratio) * size.height * zoomY
                        if (cutoffY in 0f..size.height) {
                            drawLine(
                                color = QAudioColors.LabCyan.copy(alpha = 0.65f),
                                start = Offset(0f, cutoffY),
                                end = Offset(size.width, cutoffY),
                                strokeWidth = 1.5f
                            )
                        }
                    }

                    // Playhead line synchronized with audio player & horizontal zoom
                    if (playbackProgress > 0f) {
                        val playX = offsetX + playbackProgress * size.width * zoomX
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
                    val freqStr = String.format(Locale.US, "%.2f kHz", ch.freqHz / 1000f)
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

                // Independent 2-Axis Zoom HUD (auto-hides after 2.5s idle, reappears on touch)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = controlsVisible,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = zoomAxisMode.label,
                                color = if (zoomAxisMode == SpectroZoomAxis.BOTH) {
                                    Color.White
                                } else {
                                    QAudioColors.LabCyan
                                },
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black.copy(alpha = 0.80f))
                                    .clickable {
                                        zoomAxisMode = zoomAxisMode.next()
                                        touchPing++
                                    }
                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                            if (isZoomed) {
                                Text(
                                    text = String.format(Locale.US, "T %.1f× F %.1f× ↺", zoomX, zoomY),
                                    color = QAudioColors.LabCyan,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.Black.copy(alpha = 0.80f))
                                        .clickable {
                                            zoomX = 1f
                                            zoomY = 1f
                                            offsetX = 0f
                                            offsetY = 0f
                                            touchPing++
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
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

        // Bottom Time Axis (updates dynamically with horizontal X zoom & pan)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 46.dp, end = 42.dp, top = 2.dp)
        ) {
            val totalSec = result.durationSeconds.coerceAtLeast(0.0)
            val startFrac = (-offsetX / (viewportWidthPx * zoomX)).coerceIn(0f, 1f)
            val spanFrac = (1f / zoomX).coerceIn(0f, 1f)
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

private const val kLogMinFreqHz = 20f

internal fun frequencyToRatio(freqHz: Float, maxFreqHz: Float, useLogScale: Boolean): Float {
    val maxF = maxFreqHz.coerceAtLeast(kLogMinFreqHz * 2f)
    if (!useLogScale) return (freqHz / maxF).coerceIn(0f, 1f)
    val f = freqHz.coerceIn(kLogMinFreqHz, maxF)
    return (kotlin.math.ln(f / kLogMinFreqHz) / kotlin.math.ln(maxF / kLogMinFreqHz)).coerceIn(0f, 1f)
}

internal fun ratioToFrequency(ratio: Float, maxFreqHz: Float, useLogScale: Boolean): Float {
    val maxF = maxFreqHz.coerceAtLeast(kLogMinFreqHz * 2f)
    val r = ratio.coerceIn(0f, 1f)
    if (!useLogScale) return r * maxF
    return (kLogMinFreqHz * Math.pow((maxF / kLogMinFreqHz).toDouble(), r.toDouble())).toFloat()
}

internal fun buildFrequencyTicks(
    maxFreqHz: Float,
    visibleSpanHz: Float = maxFreqHz,
    useLogScale: Boolean = false
): List<Float> {
    if (maxFreqHz <= 0f) return listOf(0f)
    if (useLogScale) {
        val candidates = listOf(20f, 50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f, 20000f, 40000f, 80000f)
        return candidates.filter { it <= maxFreqHz * 0.995f }.ifEmpty { listOf(kLogMinFreqHz, maxFreqHz) }
    }
    val span = visibleSpanHz.coerceIn(500f, maxFreqHz)
    val step = when {
        span <= 3000f -> 250f
        span <= 6500f -> 500f
        span <= 14000f -> 1000f
        span <= 28000f -> 2000f
        span <= 56000f -> 4000f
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

private fun stopsForPalette(palette: SpectrogramPalette): List<ColorStop> = when (palette) {
    SpectrogramPalette.SPEK -> STANDARD_BLUE_STOPS // unused directly; spekColor() handles SPEK
    SpectrogramPalette.STANDARD_BLUE -> STANDARD_BLUE_STOPS
    SpectrogramPalette.CLASSIC_BLUE -> CLASSIC_BLUE_STOPS
    SpectrogramPalette.INFERNO -> INFERNO_STOPS
    SpectrogramPalette.LAB_CYAN -> LAB_CYAN_STOPS
}

private fun scalePreviewColors(palette: SpectrogramPalette): List<Color> {
    if (palette == SpectrogramPalette.SPEK) {
        return (20 downTo 0).map { i -> Color(spekColor(i / 20f)) }
    }
    return stopsForPalette(palette).reversed().map { Color(it.r, it.g, it.b) }
}

// Exact Spek (src/spek-palette.cc) PALETTE_SPECTRUM dBFS color formula
private fun spekColor(t: Float): Int {
    val level = t.coerceIn(0f, 1f) * 0.6625f
    val r: Float
    val g: Float
    val b: Float
    when {
        level < 0.15f -> {
            r = (0.15f - level) / (0.15f + 0.075f)
            g = 0f
            b = 1f
        }
        level < 0.275f -> {
            r = 0f
            g = (level - 0.15f) / (0.275f - 0.15f)
            b = 1f
        }
        level < 0.325f -> {
            r = 0f
            g = 1f
            b = (0.325f - level) / (0.325f - 0.275f)
        }
        level < 0.5f -> {
            r = (level - 0.325f) / (0.5f - 0.325f)
            g = 1f
            b = 0f
        }
        level < 0.6625f -> {
            r = 1f
            g = (0.6625f - level) / (0.6625f - 0.5f)
            b = 0f
        }
        else -> {
            r = 1f
            g = 0f
            b = 0f
        }
    }
    var cf = 1f
    if (level < 0.1f) {
        cf = level / 0.1f
    }
    val ri = (r * cf * 255f).toInt().coerceIn(0, 255)
    val gi = (g * cf * 255f).toInt().coerceIn(0, 255)
    val bi = (b * cf * 255f).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
}

internal fun paletteColorInt(norm: Float, palette: SpectrogramPalette): Int =
    if (palette == SpectrogramPalette.SPEK) {
        spekColor(norm)
    } else {
        interpolateStops(norm, stopsForPalette(palette))
    }

internal fun buildAndroidSpectrogramBitmap(
    cols: Int,
    bins: Int,
    magnitudesDb: FloatArray,
    dbFloor: Float,
    palette: SpectrogramPalette,
    useLogScale: Boolean = false,
    maxFreqHz: Float = 24000f
): android.graphics.Bitmap? {
    if (cols <= 0 || bins <= 0 || magnitudesDb.size < cols * bins) return null
    val pixels = IntArray(cols * bins)
    val range = (0f - dbFloor).coerceAtLeast(10f)
    val stops = stopsForPalette(palette)

    // Precompute source bin index per output row for instant linear/log remapping
    val srcBinForY = IntArray(bins) { y ->
        val ratio = (bins - 1 - y).toFloat() / (bins - 1).coerceAtLeast(1)
        val linFrac = if (useLogScale && maxFreqHz > kLogMinFreqHz * 2f) {
            (ratioToFrequency(ratio, maxFreqHz, true) / maxFreqHz).coerceIn(0f, 1f)
        } else {
            ratio
        }
        (linFrac * (bins - 1)).roundToInt().coerceIn(0, bins - 1)
    }

    for (x in 0 until cols) {
        val base = x * bins
        for (y in 0 until bins) {
            val db = magnitudesDb[base + srcBinForY[y]]
            val norm = ((db - dbFloor) / range).coerceIn(0f, 1f)
            pixels[y * cols + x] = if (palette == SpectrogramPalette.SPEK) {
                spekColor(norm)
            } else {
                interpolateStops(norm, stops)
            }
        }
    }

    return android.graphics.Bitmap.createBitmap(
        pixels,
        cols,
        bins,
        android.graphics.Bitmap.Config.ARGB_8888
    )
}

private fun interpolateStops(t: Float, stops: List<ColorStop>): Int {
    val clamped = t.coerceIn(0f, 1f)
    for (i in 0 until stops.lastIndex) {
        val a = stops[i]
        val b = stops[i + 1]
        if (clamped <= b.t) {
            val span = (b.t - a.t).coerceAtLeast(1e-5f)
            val u = (clamped - a.t) / span
            val r = (a.r + (b.r - a.r) * u).toInt().coerceIn(0, 255)
            val g = (a.g + (b.g - a.g) * u).toInt().coerceIn(0, 255)
            val bl = (a.b + (b.b - a.b) * u).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
        }
    }
    val last = stops.last()
    return (0xFF shl 24) or (last.r shl 16) or (last.g shl 8) or last.b
}
