package com.qaudio.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qaudio.audio.LiveScopeSnapshot
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.ui.WaveScopeUiState
import com.qaudio.ui.theme.LocalDynamicLabTheme
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

@Composable
fun WaveScopeDialog(
    state: WaveScopeUiState,
    result: NativeAnalysisResult?,
    playbackProgress: Float,
    isPlaying: Boolean = false,
    liveSnapshot: LiveScopeSnapshot? = null,
    onJumpTo: (centerSec: Double, label: String, silent: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    if (state is WaveScopeUiState.Idle) return
    val dynTheme = LocalDynamicLabTheme.current
    var followLive by remember { mutableStateOf(false) }
    val latestProgress by rememberUpdatedState(playbackProgress)
    val latestJump by rememberUpdatedState(onJumpTo)
    val useRealtimeRing = followLive && isPlaying && liveSnapshot != null

    val currentLabel = when (state) {
        is WaveScopeUiState.Ready -> state.label
        is WaveScopeUiState.Loading -> state.label
        else -> ""
    }
    // Only fall back to silent FFmpeg re-seek when LiveAudioEngine PCM ring isn't active
    LaunchedEffect(followLive, isPlaying, currentLabel, result, useRealtimeRing) {
        if (followLive && isPlaying && !useRealtimeRing && currentLabel == "Playhead" && result != null && result.durationSeconds > 0.0) {
            while (true) {
                latestJump(latestProgress.coerceIn(0f, 1f) * result.durationSeconds, "Playhead", true)
                kotlinx.coroutines.delay(140L)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        BackHandler(onBack = onDismiss)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(dynTheme.backdropBottom)
                .safeDrawingPadding()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).glossaryTrigger("wave_scope")) {
                    Text(
                        text = "Wave Scope (PCM + 4× FIR) ?",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = QAudioColors.TextPrimary
                    )
                    val sub = when (state) {
                        is WaveScopeUiState.Ready -> String.format(
                            Locale.US,
                            "%s @ %s • Ch %s • %,d Hz",
                            state.label,
                            formatPreciseTime(state.centerSec),
                            state.window.channelLabel,
                            state.window.sampleRate
                        )
                        is WaveScopeUiState.Loading -> String.format(
                            Locale.US,
                            "Loading %s @ %s…",
                            state.label,
                            formatPreciseTime(state.centerSec)
                        )
                        is WaveScopeUiState.Error -> state.message
                        WaveScopeUiState.Idle -> ""
                    }
                    Text(sub, style = MonoReadoutStyle, fontSize = 10.5.sp, color = QAudioColors.TextSecondary)
                }
                if (result != null && result.durationSeconds > 0.0) {
                    FilterChip(
                        selected = followLive,
                        onClick = {
                            val next = !followLive
                            followLive = next
                            if (next) {
                                onJumpTo(latestProgress.coerceIn(0f, 1f) * result.durationSeconds, "Playhead", currentLabel == "Playhead")
                            }
                        },
                        label = { Text(if (followLive) "LIVE ●" else "LIVE", fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.padding(end = 2.dp)
                    )
                }
                if (result != null && currentLabel == "Playhead") {
                    IconButton(
                        onClick = {
                            onJumpTo(latestProgress.coerceIn(0f, 1f) * result.durationSeconds, "Playhead", true)
                        }
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Playhead", tint = dynTheme.accent)
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close Wave Scope", tint = QAudioColors.TextPrimary)
                }
            }

            // Quick timestamp jump chips
            if (result != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = (state as? WaveScopeUiState.Ready)?.label == "True Peak",
                        onClick = { followLive = false; onJumpTo(result.truePeakSec, "True Peak", false) },
                        label = { Text("True Peak", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = (state as? WaveScopeUiState.Ready)?.label == "Sample Peak",
                        onClick = { followLive = false; onJumpTo(result.samplePeakSec, "Sample Peak", false) },
                        label = { Text("Sample Peak", fontSize = 11.sp) }
                    )
                    if (result.firstClipSec >= 0.0) {
                        FilterChip(
                            selected = (state as? WaveScopeUiState.Ready)?.label == "1st Clip",
                            onClick = { followLive = false; onJumpTo(result.firstClipSec, "1st Clip", false) },
                            label = { Text("1st Clip", fontSize = 11.sp) }
                        )
                    }
                    if (result.longestClipSec >= 0.0) {
                        FilterChip(
                            selected = (state as? WaveScopeUiState.Ready)?.label == "Longest Clip",
                            onClick = { followLive = false; onJumpTo(result.longestClipSec, "Longest Clip", false) },
                            label = { Text("Longest Clip", fontSize = 11.sp) }
                        )
                    }
                    if (result.durationSeconds > 0.0) {
                        FilterChip(
                            selected = currentLabel == "Playhead",
                            onClick = {
                                onJumpTo(latestProgress.coerceIn(0f, 1f) * result.durationSeconds, "Playhead", currentLabel == "Playhead")
                            },
                            label = { Text("Playhead", fontSize = 11.sp) }
                        )
                    }
                }
            }

            when (state) {
                is WaveScopeUiState.Loading -> {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = dynTheme.accent)
                    }
                }
                is WaveScopeUiState.Error -> {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(state.message, color = QAudioColors.StatusDanger, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                is WaveScopeUiState.Ready -> {
                    val win = state.window
                    var zoom by remember(state.label) { mutableFloatStateOf(2f) }
                    var panCenter by remember(state.label) { mutableFloatStateOf(0.5f) }
                    var showDots by remember { mutableStateOf(true) }
                    var showCurve by remember { mutableStateOf(true) }

                    LaunchedEffect(state.label) {
                        zoom = 2f
                        panCenter = 0.5f
                    }

                    val raw = if (useRealtimeRing && liveSnapshot != null) liveSnapshot.waveRaw else win.rawSamples
                    val fir = if (useRealtimeRing) FloatArray(0) else win.reconstructed4x
                    val effSr = if (useRealtimeRing && liveSnapshot != null) liveSnapshot.sampleRate else win.sampleRate
                    val rawPeak = remember(raw) { raw.maxOfOrNull { abs(it) } ?: 0f }
                    val firPeak = remember(fir) { fir.maxOfOrNull { abs(it) } ?: 0f }
                    val rawPeakDb = if (rawPeak > 1e-6f) 20f * log10(rawPeak) else -120f
                    val firPeakDb = if (firPeak > 1e-6f) 20f * log10(firPeak) else -120f
                    val yMax = remember(rawPeak, firPeak) { max(1.12f, max(rawPeak, firPeak) * 1.12f) }

                    // Layer toggles + Zoom chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = showDots,
                            onClick = { showDots = !showDots },
                            label = { Text("PCM Dots", fontSize = 10.5.sp) }
                        )
                        FilterChip(
                            selected = showCurve,
                            onClick = { showCurve = !showCurve },
                            label = { Text("4× FIR", fontSize = 10.5.sp) }
                        )
                        listOf(1f, 2f, 4f, 8f).forEach { z ->
                            FilterChip(
                                selected = abs(zoom - z) < 0.2f,
                                onClick = { zoom = z },
                                label = { Text("${z.toInt()}×", fontSize = 10.5.sp) }
                            )
                        }
                    }

                    Card(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
                        colors = CardDefaults.cardColors(containerColor = QAudioColors.ViewportBlack)
                    ) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp, vertical = 14.dp)
                                .pointerInput(win) {
                                    detectTransformGestures { _, pan, gestureZoom, _ ->
                                        val newZoom = (zoom * gestureZoom).coerceIn(1f, 12f)
                                        val span = 1f / newZoom
                                        val deltaFrac = -(pan.x / size.width.coerceAtLeast(1)) * span
                                        zoom = newZoom
                                        panCenter = (panCenter + deltaFrac).coerceIn(span * 0.5f, 1f - span * 0.5f)
                                    }
                                }
                        ) {
                            val totalSmp = raw.size.coerceAtLeast(2)
                            val span = (1f / zoom).coerceIn(0.05f, 1f)
                            val startFrac = (panCenter - span * 0.5f).coerceIn(0f, 1f - span)
                            val endFrac = startFrac + span
                            val startSmp = startFrac * (totalSmp - 1)
                            val endSmp = endFrac * (totalSmp - 1)
                            val smpRange = (endSmp - startSmp).coerceAtLeast(1f)

                            fun xFor(sIdx: Float): Float = ((sIdx - startSmp) / smpRange) * size.width
                            fun yFor(amp: Float): Float = size.height * 0.5f - (amp / yMax) * (size.height * 0.46f)

                            val zeroY = yFor(0f)
                            val pos1Y = yFor(1f)
                            val neg1Y = yFor(-1f)
                            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)

                            // Zero axis & ±1.0 (0 dBFS) ceiling lines
                            drawLine(Color.White.copy(alpha = 0.22f), Offset(0f, zeroY), Offset(size.width, zeroY), strokeWidth = 1f)
                            drawLine(QAudioColors.StatusDanger.copy(alpha = 0.55f), Offset(0f, pos1Y), Offset(size.width, pos1Y), strokeWidth = 1.5f, pathEffect = dash)
                            drawLine(QAudioColors.StatusDanger.copy(alpha = 0.55f), Offset(0f, neg1Y), Offset(size.width, neg1Y), strokeWidth = 1.5f, pathEffect = dash)

                            // Live zero-latency curve connecting consecutive real PCM samples when in LIVE oscilloscope mode
                            if (useRealtimeRing && raw.size >= 2) {
                                val oscPath = Path()
                                val iStart = startSmp.toInt().coerceIn(0, totalSmp - 1)
                                val iEnd = (endSmp.toInt() + 1).coerceIn(iStart, totalSmp - 1)
                                var started = false
                                for (k in iStart..iEnd) {
                                    val pt = Offset(xFor(k.toFloat()), yFor(raw[k]))
                                    if (!started) {
                                        oscPath.moveTo(pt.x, pt.y)
                                        started = true
                                    } else {
                                        oscPath.lineTo(pt.x, pt.y)
                                    }
                                }
                                drawPath(oscPath, color = dynTheme.accent.copy(alpha = 0.25f), style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                drawPath(oscPath, color = dynTheme.accent, style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }

                            // 4x Kaiser FIR reconstructed curve (exact phase positions k + 0.125 + p*0.25)
                            if (showCurve && fir.size >= 4) {
                                val firPath = Path()
                                var started = false
                                val iStart = (startSmp.toInt() - 1).coerceAtLeast(0)
                                val iEnd = (endSmp.toInt() + 1).coerceAtMost((fir.size / 4) - 1)
                                for (k in iStart..iEnd) {
                                    for (p in 0 until 4) {
                                        val sPos = k + 0.125f + p * 0.25f
                                        val v = fir[k * 4 + p]
                                        val pt = Offset(xFor(sPos), yFor(v))
                                        if (!started) {
                                            firPath.moveTo(pt.x, pt.y)
                                            started = true
                                        } else {
                                            firPath.lineTo(pt.x, pt.y)
                                        }
                                        // Highlight reconstructed intersample overs (> ±1.0) in bright red
                                        if (abs(v) > 1.0f) {
                                            drawCircle(
                                                color = QAudioColors.StatusDanger,
                                                radius = 3.5f,
                                                center = pt
                                            )
                                        }
                                    }
                                }
                                drawPath(
                                    path = firPath,
                                    color = dynTheme.secondaryAccent.copy(alpha = 0.92f),
                                    style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }

                            // Raw PCM sample dots (and stems when zoomed in closely)
                            if (showDots) {
                                val visibleCount = (endSmp - startSmp).coerceAtLeast(1f)
                                val drawStems = visibleCount <= 96f
                                val dotRadius = when {
                                    visibleCount <= 48f -> 5.5f
                                    visibleCount <= 128f -> 4.0f
                                    else -> 2.8f
                                }
                                val iStart = startSmp.toInt().coerceIn(0, totalSmp - 1)
                                val iEnd = (endSmp.toInt() + 1).coerceIn(iStart, totalSmp - 1)
                                for (k in iStart..iEnd) {
                                    val v = raw[k]
                                    val x = xFor(k.toFloat())
                                    val y = yFor(v)
                                    val isOver = abs(v) >= 0.9999f
                                    val dotColor = if (isOver) QAudioColors.StatusDanger else dynTheme.accent
                                    if (drawStems) {
                                        drawLine(
                                            color = dotColor.copy(alpha = 0.32f),
                                            start = Offset(x, zeroY),
                                            end = Offset(x, y),
                                            strokeWidth = 1.4f
                                        )
                                    }
                                    drawCircle(
                                        color = dotColor,
                                        radius = dotRadius,
                                        center = Offset(x, y)
                                    )
                                }
                            }
                        }
                    }

                    // Bottom telemetry bar
                    val visibleMs = ((raw.size / zoom) / effSr.coerceAtLeast(1).toFloat()) * 1000f
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                        colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("RAW SAMPLE PEAK", fontSize = 9.sp, color = QAudioColors.TextSecondary)
                                Text(
                                    text = String.format(Locale.US, "%+.2f dBFS", rawPeakDb),
                                    style = MonoReadoutStyle,
                                    color = if (rawPeak > 0.9999f) QAudioColors.StatusDanger else dynTheme.accent
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("4× FIR TRUE PEAK", fontSize = 9.sp, color = QAudioColors.TextSecondary)
                                Text(
                                    text = String.format(Locale.US, "%+.2f dBTP", firPeakDb),
                                    style = MonoReadoutStyle,
                                    color = if (firPeak > 1.0f) QAudioColors.StatusDanger else dynTheme.secondaryAccent
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("WINDOW SPAN", fontSize = 9.sp, color = QAudioColors.TextSecondary)
                                Text(
                                    text = String.format(Locale.US, "%.2f ms", visibleMs),
                                    style = MonoReadoutStyle,
                                    color = QAudioColors.TextPrimary
                                )
                            }
                        }
                    }
                    Text(
                        text = "Pinch to zoom • Drag to pan • Red dashed lines = 0 dBFS (±1.0)",
                        fontSize = 10.sp,
                        color = QAudioColors.TextSecondary
                    )
                }
                WaveScopeUiState.Idle -> {}
            }
        }
    }
}
