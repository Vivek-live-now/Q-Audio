package com.qaudio.ui.components

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qaudio.audio.LiveScopeSnapshot
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.ui.theme.LocalDynamicLabTheme
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Composable
fun StereoView(
    result: NativeAnalysisResult,
    playbackProgress: Float = 0f,
    isPlaying: Boolean = false,
    isFullScreen: Boolean = false,
    liveSnapshot: LiveScopeSnapshot? = null,
    onSeekFraction: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val dynTheme = LocalDynamicLabTheme.current
    val pts = result.vectorscopePoints
    val totalPts = pts.size / 2
    val hasLivePcm = isPlaying && liveSnapshot != null
    val isLive = hasLivePcm || ((isPlaying || playbackProgress > 0.001f) && totalPts >= 4)
    var fullScreenCard by remember { mutableStateOf<String?>(null) }

    var liveCorr = liveSnapshot?.correlation ?: result.stereoCorrelation
    var liveMsDb = liveSnapshot?.midSideDb ?: result.midSideRatioDb
    var liveBalDb = liveSnapshot?.balanceDb ?: result.stereoBalanceDb
    var activeStart = 0
    var activeEnd = -1

    if (!hasLivePcm && isLive && totalPts >= 4) {
        val endIdx = (playbackProgress.coerceIn(0f, 1f) * (totalPts - 1)).roundToInt().coerceIn(0, totalPts - 1)
        val winSize = (totalPts / 32).coerceIn(28, 76)
        val startIdx = (endIdx - winSize + 1).coerceAtLeast(0)
        activeStart = startIdx
        activeEnd = endIdx

        var sumLL = 0.0
        var sumRR = 0.0
        var sumLR = 0.0
        var sumMid = 0.0
        var sumSide = 0.0
        val invSqrt2 = 0.7071067811865475
        for (p in startIdx..endIdx) {
            val mid = pts[p * 2].toDouble()
            val side = pts[p * 2 + 1].toDouble()
            val l = (mid + side) * invSqrt2
            val r = (mid - side) * invSqrt2
            sumLL += l * l
            sumRR += r * r
            sumLR += l * r
            sumMid += mid * mid
            sumSide += side * side
        }
        val denom = sqrt(sumLL * sumRR)
        if (denom > 1e-8) {
            liveCorr = (sumLR / denom).toFloat().coerceIn(-1f, 1f)
        }
        if (sumSide > 1e-8 && sumMid > 1e-8) {
            liveMsDb = (10.0 * log10(sumMid / sumSide)).toFloat()
        }
        if (sumLL > 1e-8 && sumRR > 1e-8) {
            liveBalDb = (10.0 * log10(sumRR / sumLL)).toFloat()
        }
    }

    val statusColor = when {
        result.isFakeStereo || result.isPhaseInverted -> QAudioColors.StatusDanger
        liveCorr < 0.25f -> QAudioColors.StatusWarning
        else -> QAudioColors.LabTeal
    }
    val animCorrNorm by animateFloatAsState(
        targetValue = ((liveCorr + 1f) * 0.5f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = if (isLive) 48 else 600, easing = if (isLive) LinearEasing else FastOutSlowInEasing),
        label = "corrNorm"
    )

    val rootMod = if (isFullScreen) {
        modifier
            .fillMaxSize()
            .background(dynTheme.backdropBottom)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    } else {
        modifier.fillMaxWidth()
    }

    Column(modifier = rootMod, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
            colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.glossaryTrigger("vectorscope"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Vectorscope & Phase",
                            style = MaterialTheme.typography.titleSmall,
                            color = QAudioColors.TextPrimary
                        )
                        Text(
                            text = "?",
                            style = MaterialTheme.typography.labelSmall,
                            color = QAudioColors.TextSecondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(statusColor.copy(alpha = 0.18f))
                            .glossaryTrigger("correlation")
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = result.stereoStatusLabel.ifBlank { "Stereo" },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = statusColor
                        )
                    }
                    if (!isFullScreen) {
                        IconButton(
                            onClick = { fullScreenCard = "vectorscope" },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Default.Fullscreen,
                                contentDescription = "Fullscreen Vectorscope",
                                tint = QAudioColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                val scopeMod = if (isFullScreen) {
                    Modifier
                        .fillMaxWidth(0.76f)
                        .aspectRatio(1f)
                } else {
                    Modifier
                        .fillMaxWidth(0.82f)
                        .aspectRatio(1f)
                }

                VectorscopeCanvas(
                    pts = pts,
                    totalPts = totalPts,
                    liveSnapshot = if (hasLivePcm) liveSnapshot else null,
                    isLive = isLive,
                    activeStart = activeStart,
                    activeEnd = activeEnd,
                    accent = dynTheme.accent,
                    modifier = scopeMod
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Phase Correlation Bar (-1 .. 0 .. +1)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(QAudioColors.ViewportBlack)
                ) {
                    val center = size.width * 0.5f
                    drawLine(Color.White.copy(alpha = 0.4f), Offset(center, 0f), Offset(center, size.height), strokeWidth = 2f)
                    val markerX = size.width * animCorrNorm
                    drawCircle(
                        color = statusColor,
                        radius = size.height * 0.45f,
                        center = Offset(markerX, size.height * 0.5f)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glossaryTrigger("correlation"),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("-1.0 (Out)", style = MaterialTheme.typography.labelSmall, color = QAudioColors.StatusDanger)
                    Text(
                        text = String.format(
                            Locale.US,
                            "%sCorr %+.3f",
                            if (isLive) "LIVE " else "",
                            liveCorr
                        ),
                        style = MonoReadoutStyle,
                        color = if (isLive) Color.White else statusColor
                    )
                    Text("+1.0 (Mono)", style = MaterialTheme.typography.labelSmall, color = QAudioColors.LabTeal)
                }
            }
        }

        if (result.nebulaFreqBins > 0 && result.nebulaPanBins > 0 &&
            result.nebulaGrid.size >= result.nebulaFreqBins * result.nebulaPanBins
        ) {
            StereoNebulaCard(
                result = result,
                playbackProgress = playbackProgress,
                isLive = isLive,
                liveSnapshot = if (hasLivePcm) liveSnapshot else null,
                onFullscreen = if (!isFullScreen) ({ fullScreenCard = "nebula" }) else null
            )
        }

        if (result.stereoTimeline.size >= 4) {
            StereoTimelineCard(
                result = result,
                playbackProgress = playbackProgress,
                isLive = isLive,
                onSeekFraction = onSeekFraction,
                onFullscreen = if (!isFullScreen) ({ fullScreenCard = "timeline" }) else null
            )
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
            colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StereoMetaRow("Min Block Correlation", String.format(Locale.US, "%+.3f", result.minStereoCorrelation), "correlation")
                StereoMetaRow(
                    if (isLive) "Live M/S Ratio" else "Mid / Side Ratio",
                    String.format(Locale.US, "%+.1f dB", liveMsDb),
                    "ms_ratio"
                )
                StereoMetaRow(
                    if (isLive) "Live L/R Balance" else "L / R Balance",
                    String.format(Locale.US, "%+.2f dB", liveBalDb),
                    "ms_ratio"
                )
            }
        }
    }

    // Per-card fullscreen dialogs
    if (fullScreenCard != null) {
        Dialog(
            onDismissRequest = { fullScreenCard = null },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            BackHandler { fullScreenCard = null }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF03050B))
                    .safeDrawingPadding()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val title = when (fullScreenCard) {
                        "vectorscope" -> "Vectorscope • Live Lissajous"
                        "nebula" -> "Nebula • Spatial Spectrogram"
                        else -> "Correlation & Width Timeline"
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
                    IconButton(onClick = { fullScreenCard = null }) {
                        Icon(Icons.Default.FullscreenExit, contentDescription = "Exit Fullscreen", tint = Color.White)
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when (fullScreenCard) {
                        "vectorscope" -> Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            VectorscopeCanvas(
                                pts = pts,
                                totalPts = totalPts,
                                liveSnapshot = if (hasLivePcm) liveSnapshot else null,
                                isLive = isLive,
                                activeStart = activeStart,
                                activeEnd = activeEnd,
                                accent = dynTheme.accent,
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                            )
                            Text(
                                text = String.format(Locale.US, "%sCorr %+.3f  •  M/S %+.1f dB", if (isLive) "LIVE " else "", liveCorr, liveMsDb),
                                style = MonoReadoutStyle,
                                color = if (liveCorr < 0f) QAudioColors.StatusDanger else Color(0xFFFFEE58)
                            )
                        }
                        "nebula" -> StereoNebulaCard(
                            result = result,
                            playbackProgress = playbackProgress,
                            isLive = isLive,
                            liveSnapshot = if (hasLivePcm) liveSnapshot else null,
                            isFullScreen = true
                        )
                        "timeline" -> StereoTimelineCard(
                            result = result,
                            playbackProgress = playbackProgress,
                            isLive = isLive,
                            onSeekFraction = onSeekFraction,
                            onFullscreen = null
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VectorscopeCanvas(
    pts: FloatArray,
    totalPts: Int,
    liveSnapshot: LiveScopeSnapshot?,
    isLive: Boolean,
    activeStart: Int,
    activeEnd: Int,
    accent: Color,
    modifier: Modifier = Modifier
) {
    // Reuse a single Path + cached unit-space dot array to eliminate 288k allocs/sec @ 120 FPS!
    val ribbonPath = remember { Path() }
    val cachedUnitDots = remember(pts, totalPts) {
        if (totalPts <= 0) FloatArray(0) else pts
    }

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF03050B))
            .padding(12.dp)
    ) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val r = size.minDimension * 0.48f

        drawCircle(color = QAudioColors.GridLine.copy(alpha = 0.65f), radius = r, center = Offset(cx, cy), style = Stroke(1.3f))
        drawCircle(color = QAudioColors.GridLine.copy(alpha = 0.35f), radius = r * 0.5f, center = Offset(cx, cy), style = Stroke(1f))
        drawLine(QAudioColors.GridLine.copy(alpha = 0.55f), Offset(cx, cy - r), Offset(cx, cy + r), strokeWidth = 1.2f)
        drawLine(QAudioColors.GridLine.copy(alpha = 0.55f), Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = 1.2f)
        val diag = r * 0.7071f
        drawLine(QAudioColors.GridLine.copy(alpha = 0.30f), Offset(cx - diag, cy - diag), Offset(cx + diag, cy + diag), strokeWidth = 1f)
        drawLine(QAudioColors.GridLine.copy(alpha = 0.30f), Offset(cx - diag, cy + diag), Offset(cx + diag, cy - diag), strokeWidth = 1f)

        // Subtle full-track background point cloud (every 4th dot during live playback for locked 120 FPS)
        if (cachedUnitDots.size >= 2) {
            val step = if (liveSnapshot != null) 4 else 1
            val dotAlpha = if (liveSnapshot != null) 0.10f else 0.72f
            val dotColor = if (liveSnapshot != null) Color(0xFFFFEE58).copy(alpha = dotAlpha) else accent.copy(alpha = dotAlpha)
            val offsets = ArrayList<Offset>((totalPts + step - 1) / step)
            var p = 0
            while (p < totalPts) {
                offsets.add(Offset(cx + cachedUnitDots[p * 2 + 1] * r, cy - cachedUnitDots[p * 2] * r))
                p += step
            }
            drawPoints(
                points = offsets,
                pointMode = PointMode.Points,
                color = dotColor,
                strokeWidth = if (liveSnapshot != null) 1.8f else 2.6f
            )
        }

        // TRUE REAL-TIME consecutive PCM Lissajous with slight neon yellow glow!
        if (liveSnapshot != null && liveSnapshot.vectorL.size >= 4) {
            val vL = liveSnapshot.vectorL
            val vR = liveSnapshot.vectorR
            val n = vL.size
            val invSqrt2 = 0.70710677f
            ribbonPath.reset()
            for (i in 0 until n) {
                val mid = (vL[i] + vR[i]) * invSqrt2
                val side = (vL[i] - vR[i]) * invSqrt2
                val x = cx + side * r
                val y = cy - mid * r
                if (i == 0) ribbonPath.moveTo(x, y) else ribbonPath.lineTo(x, y)
            }
            val neonYellow = Color(0xFFFFEA38)
            val neonCore = Color(0xFFFFFBE0)
            drawPath(ribbonPath, color = neonYellow.copy(alpha = 0.14f), style = Stroke(width = 14f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(ribbonPath, color = neonYellow.copy(alpha = 0.34f), style = Stroke(width = 6.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(ribbonPath, color = neonYellow.copy(alpha = 0.78f), style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(ribbonPath, color = neonCore.copy(alpha = 0.96f), style = Stroke(width = 1.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else if (isLive && activeEnd >= activeStart && cachedUnitDots.size >= 2) {
            val shortStart = (activeEnd - 20).coerceAtLeast(activeStart)
            val neonYellow = Color(0xFFFFEA38)
            for (k in (shortStart + 1)..activeEnd) {
                val p0 = Offset(cx + cachedUnitDots[(k - 1) * 2 + 1] * r, cy - cachedUnitDots[(k - 1) * 2] * r)
                val p1 = Offset(cx + cachedUnitDots[k * 2 + 1] * r, cy - cachedUnitDots[k * 2] * r)
                drawLine(neonYellow.copy(alpha = 0.55f), p0, p1, strokeWidth = 2.2f, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun StereoNebulaCard(
    result: NativeAnalysisResult,
    playbackProgress: Float,
    isLive: Boolean,
    liveSnapshot: LiveScopeSnapshot? = null,
    isFullScreen: Boolean = false,
    onFullscreen: (() -> Unit)? = null
) {
    val dynTheme = LocalDynamicLabTheme.current
    val fBins = result.nebulaFreqBins
    val pBins = result.nebulaPanBins
    val grid = result.nebulaGrid
    val hasRealtimeNeb = liveSnapshot != null && liveSnapshot.nebulaGrid.isNotEmpty()
    val hasLiveSparks = hasRealtimeNeb || (isLive && result.nebulaLiveSlices > 0 && result.nebulaLiveRows > 0 &&
        result.nebulaLiveFrames.size >= result.nebulaLiveSlices * result.nebulaLiveRows * 2)

    val nebulaBitmap = remember(grid, fBins, pBins) {
        val pixels = IntArray(fBins * pBins)
        val denomF = (fBins - 1).coerceAtLeast(1).toFloat()
        for (row in 0 until fBins) {
            // Flip vertically so crimson sub-bass sits at bottom, airy cyan/violet at top
            val dstRow = (fBins - 1) - row
            val freqNorm = row.toFloat() / denomF
            for (col in 0 until pBins) {
                val v = grid[row * pBins + col].coerceIn(0f, 1f)
                pixels[dstRow * pBins + col] = nebulaMiraColorArgb(freqNorm, v)
            }
        }
        Bitmap.createBitmap(pixels, pBins, fBins, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    val nyquist = (result.sampleRate * 0.5).coerceAtLeast(1000.0)
    val fMin = 20.0
    val logSpan = ln(nyquist / fMin).coerceAtLeast(1e-6)
    val tickFreqs = remember(nyquist) {
        listOf(50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0, 20000.0)
            .filter { it < nyquist * 0.96 }
    }

    Card(
        modifier = if (isFullScreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
        colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
    ) {
        Column(
            modifier = (if (isFullScreen) Modifier.fillMaxSize() else Modifier).padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .glossaryTrigger("nebula_scope"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Nebula • Spatial Spectrogram ?",
                        style = MaterialTheme.typography.labelMedium,
                        color = QAudioColors.TextPrimary
                    )
                    if (hasLiveSparks) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(dynTheme.accent.copy(alpha = 0.2f))
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Text("LIVE", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = dynTheme.accent)
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (hasRealtimeNeb) "LIVE 2048-pt" else "4096-pt L/R",
                        style = MonoReadoutStyle,
                        fontSize = 10.sp,
                        color = if (hasRealtimeNeb) dynTheme.accent else QAudioColors.TextSecondary
                    )
                    if (onFullscreen != null) {
                        IconButton(onClick = onFullscreen, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Default.Fullscreen, contentDescription = "Fullscreen Nebula", tint = QAudioColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // TRUE real-time electric MiRA Nebula — REUSES one Bitmap + IntArray (zero GC jitter!)
            val liveNebRows = liveSnapshot?.nebulaRows ?: 48
            val liveNebCols = liveSnapshot?.nebulaCols ?: 81
            val reusableBmp = remember(liveNebRows, liveNebCols) {
                Bitmap.createBitmap(liveNebCols, liveNebRows, Bitmap.Config.ARGB_8888)
            }
            val reusablePixels = remember(liveNebRows, liveNebCols) {
                IntArray(liveNebRows * liveNebCols)
            }
            val liveNebulaBitmap = if (hasRealtimeNeb && liveSnapshot != null) {
                remember(liveSnapshot.frameCounter) {
                    val rows = liveSnapshot.nebulaRows
                    val cols = liveSnapshot.nebulaCols
                    val data = liveSnapshot.nebulaGrid
                    val denomF = (rows - 1).coerceAtLeast(1).toFloat()
                    for (r in 0 until rows) {
                        val dstRow = (rows - 1) - r
                        val freqNorm = r.toFloat() / denomF
                        for (c in 0 until cols) {
                            val energy = data[r * cols + c].coerceIn(0f, 1f)
                            reusablePixels[dstRow * cols + c] = if (energy <= 0.025f) {
                                android.graphics.Color.TRANSPARENT
                            } else {
                                val rgb = nebulaMiraColorArgb(freqNorm, energy, vividBoost = true)
                                // Single clean brightness curve (fixes previous energy^2.45 dimness bug!)
                                val alpha = (energy.toDouble().pow(0.72).toFloat().coerceIn(0f, 1f) * 255f).toInt()
                                android.graphics.Color.argb(
                                    alpha,
                                    android.graphics.Color.red(rgb),
                                    android.graphics.Color.green(rgb),
                                    android.graphics.Color.blue(rgb)
                                )
                            }
                        }
                    }
                    reusableBmp.setPixels(reusablePixels, 0, cols, 0, 0, cols, rows)
                    reusableBmp.asImageBitmap()
                }
            } else if (hasLiveSparks) {
                val slices = result.nebulaLiveSlices
                val rows = result.nebulaLiveRows
                val frames = result.nebulaLiveFrames
                val stride = rows * 2
                val liveCols = 81
                remember(result, playbackProgress, slices, rows) {
                    val posF = playbackProgress.coerceIn(0f, 1f) * (slices - 1).coerceAtLeast(1)
                    val s0 = posF.toInt().coerceIn(0, slices - 1)
                    val s1 = (s0 + 1).coerceAtMost(slices - 1)
                    val lerpT = posF - s0
                    val prevS = (s0 - 1).coerceAtLeast(0)

                    val panArr = FloatArray(rows)
                    val magArr = FloatArray(rows)
                    for (r in 0 until rows) {
                        val p0 = frames[s0 * stride + r * 2].toInt() and 0xFF
                        val m0 = (frames[s0 * stride + r * 2 + 1].toInt() and 0xFF) / 255f
                        val p1 = frames[s1 * stride + r * 2].toInt() and 0xFF
                        val m1 = (frames[s1 * stride + r * 2 + 1].toInt() and 0xFF) / 255f
                        val pm = frames[prevS * stride + r * 2].toInt() and 0xFF
                        val mm = (frames[prevS * stride + r * 2 + 1].toInt() and 0xFF) / 255f

                        val livePan = when {
                            p0 < 255 && p1 < 255 -> (p0 + (p1 - p0) * lerpT) / 254f
                            p0 < 255 -> p0 / 254f
                            p1 < 255 -> p1 / 254f
                            pm < 255 -> pm / 254f
                            else -> 0.5f
                        }
                        panArr[r] = livePan.coerceIn(0.04f, 0.96f)
                        magArr[r] = maxOf(m0 + (m1 - m0) * lerpT, mm * 0.45f).coerceIn(0f, 1f)
                    }

                    // Gentle vertical [1, 2, 1] smoothing for buttery flame continuity
                    val sPan = FloatArray(rows)
                    val sMag = FloatArray(rows)
                    for (r in 0 until rows) {
                        val rLo = (r - 1).coerceAtLeast(0)
                        val rHi = (r + 1).coerceAtMost(rows - 1)
                        sMag[r] = (magArr[rLo] + 2f * magArr[r] + magArr[rHi]) * 0.25f
                        sPan[r] = (panArr[rLo] + 2f * panArr[r] + panArr[rHi]) * 0.25f
                    }

                    val pixels = IntArray(rows * liveCols)
                    val denomF = (rows - 1).coerceAtLeast(1).toFloat()
                    val denomC = (liveCols - 1).toFloat()
                    for (r in 0 until rows) {
                        val dstRow = (rows - 1) - r
                        val freqNorm = r.toFloat() / denomF
                        val mag = sMag[r]
                        val center = sPan[r]
                        // Subtle narrower sigma keeps the flame tight, crisp & electric like MiRA
                        val sigma = 0.042f + mag * 0.068f
                        val invTwoSigSq = 1f / (2f * sigma * sigma)
                        for (c in 0 until liveCols) {
                            val d = (c.toFloat() / denomC) - center
                            val gauss = kotlin.math.exp((-d * d * invTwoSigSq).toDouble()).toFloat()
                            val energy = (mag * gauss).coerceIn(0f, 1f)
                            pixels[dstRow * liveCols + c] = if (energy <= 0.025f) {
                                android.graphics.Color.TRANSPARENT
                            } else {
                                val rgb = nebulaMiraColorArgb(freqNorm, energy)
                                val alpha = ((energy * 1.15f).coerceIn(0f, 1f) * 255f).toInt()
                                android.graphics.Color.argb(
                                    alpha,
                                    android.graphics.Color.red(rgb),
                                    android.graphics.Color.green(rgb),
                                    android.graphics.Color.blue(rgb)
                                )
                            }
                        }
                    }
                    Bitmap.createBitmap(pixels, liveCols, rows, Bitmap.Config.ARGB_8888).asImageBitmap()
                }
            } else null

            // Tall slim portrait plume (MiRA proportions!) — fills full vertical space in fullscreen!
            val nebulaBoxMod = if (isFullScreen) {
                Modifier.fillMaxWidth(0.94f).weight(1f)
            } else {
                Modifier.fillMaxWidth(0.84f).height(380.dp)
            }
            Box(
                modifier = nebulaBoxMod
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF03050B))
            ) {
                Image(
                    bitmap = nebulaBitmap,
                    contentDescription = "Stereo Nebula Spatial Spectrogram",
                    contentScale = ContentScale.FillBounds,
                    filterQuality = FilterQuality.High,
                    alpha = if (hasLiveSparks) 0.24f else 1f,
                    modifier = Modifier.fillMaxSize()
                )
                if (liveNebulaBitmap != null) {
                    Image(
                        bitmap = liveNebulaBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width * 0.5f
                    // Subtle center & quarter pan hairlines
                    drawLine(Color.White.copy(alpha = 0.16f), Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1f)
                    drawLine(Color.White.copy(alpha = 0.06f), Offset(size.width * 0.25f, 0f), Offset(size.width * 0.25f, size.height), strokeWidth = 1f)
                    drawLine(Color.White.copy(alpha = 0.06f), Offset(size.width * 0.75f, 0f), Offset(size.width * 0.75f, size.height), strokeWidth = 1f)
                    // Subtle log-spaced horizontal frequency hairlines
                    tickFreqs.forEach { f ->
                        val fracFromBottom = (ln(f / fMin) / logSpan).toFloat().coerceIn(0f, 1f)
                        val y = size.height * (1f - fracFromBottom)
                        drawLine(Color.White.copy(alpha = 0.09f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Left", fontSize = 8.5.sp, color = Color.White.copy(alpha = 0.52f))
                    Text("Center", fontSize = 8.5.sp, color = Color.White.copy(alpha = 0.70f))
                    Text("Right", fontSize = 8.5.sp, color = Color.White.copy(alpha = 0.52f))
                }
                androidx.compose.foundation.layout.BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val hDp = maxHeight
                    tickFreqs.forEach { f ->
                        val fracFromBottom = (ln(f / fMin) / logSpan).toFloat().coerceIn(0.03f, 0.96f)
                        val yOffset = hDp * (1f - fracFromBottom) - 6.dp
                        val lbl = if (f >= 1000.0) String.format(Locale.US, "%.0fk", f / 1000.0) else String.format(Locale.US, "%.0f", f)
                        Text(
                            text = lbl,
                            fontSize = 8.sp,
                            color = Color.White.copy(alpha = 0.54f),
                            modifier = Modifier.padding(start = 6.dp, top = yOffset.coerceAtLeast(14.dp))
                        )
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Hard Left", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                Text("Color = Freq • Glow = Energy", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                Text("Hard Right", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
            }
            Text(
                text = "High-frequency narrowing may reflect mixing choices, stereo encoding, or joint-stereo processing.",
                fontSize = 9.5.sp,
                color = QAudioColors.TextSecondary.copy(alpha = 0.78f)
            )
        }
    }
}

/**
 * Crisp FLUX MiRA-inspired spatial spectrogram coloring:
 *   Pure obsidian black background (#03050B) with zero fog haze;
 *   Hue maps to log frequency (Crimson bass -> Amber -> Emerald -> Cyan -> Violet highs);
 *   Steep luminance ramp blooms only active energy cores toward bright white.
 */
private fun nebulaMiraColorArgb(freqNorm: Float, intensity: Float, vividBoost: Boolean = false): Int {
    val bgR = 3f
    val bgG = 5f
    val bgB = 11f
    if (intensity <= 0.015f) return android.graphics.Color.rgb(bgR.toInt(), bgG.toInt(), bgB.toInt())

    val f = freqNorm.coerceIn(0f, 1f)
    val baseR: Float
    val baseG: Float
    val baseB: Float
    when {
        f < 0.22f -> {
            val k = f / 0.22f
            baseR = 255f
            baseG = 14f + 56f * k
            baseB = 22f - 14f * k
        }
        f < 0.38f -> {
            val k = (f - 0.22f) / 0.16f
            baseR = 255f
            baseG = 70f + 160f * k
            baseB = 8f + 12f * k
        }
        f < 0.56f -> {
            val k = (f - 0.38f) / 0.18f
            baseR = 255f - 220f * k
            baseG = 230f + 22f * k
            baseB = 20f + 95f * k
        }
        f < 0.76f -> {
            val k = (f - 0.56f) / 0.20f
            baseR = 35f - 15f * k
            baseG = 252f - 22f * k
            baseB = 115f + 140f * k
        }
        else -> {
            val k = (f - 0.76f) / 0.24f
            baseR = 20f + 165f * k
            baseG = 230f - 115f * k
            baseB = 255f
        }
    }

    val v = intensity.coerceIn(0f, 1f)
    // Vivid boost removes double-exponent dimness so live Nebula blazes as brightly as Rainbow RTA!
    val glow = if (vividBoost) v.toDouble().pow(0.66).toFloat() else v.toDouble().pow(1.45).toFloat()
    val coreThresh = if (vividBoost) 0.58f else 0.68f
    val core = ((v - coreThresh) / (1f - coreThresh)).coerceIn(0f, 1f).let { it * it * (if (vividBoost) 0.85f else 0.82f) }

    val r = (bgR + (baseR - bgR) * glow) * (1f - core) + 255f * core
    val g = (bgG + (baseG - bgG) * glow) * (1f - core) + 255f * core
    val b = (bgB + (baseB - bgB) * glow) * (1f - core) + 255f * core
    return android.graphics.Color.rgb(
        r.toInt().coerceIn(0, 255),
        g.toInt().coerceIn(0, 255),
        b.toInt().coerceIn(0, 255)
    )
}

@Composable
private fun StereoTimelineCard(
    result: NativeAnalysisResult,
    playbackProgress: Float,
    isLive: Boolean,
    onSeekFraction: ((Float) -> Unit)?,
    onFullscreen: (() -> Unit)? = null
) {
    val dynTheme = LocalDynamicLabTheme.current
    val tl = result.stereoTimeline
    val count = tl.size / 2
    if (count < 2) return

    val seekMod = if (onSeekFraction != null) {
        Modifier
            .pointerInput(result) {
                detectTapGestures { offset ->
                    onSeekFraction((offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                }
            }
            .pointerInput(result) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onSeekFraction((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                }
            }
    } else Modifier

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
        colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .glossaryTrigger("stereo_timeline"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Correlation & Width Timeline ?",
                    style = MaterialTheme.typography.labelMedium,
                    color = QAudioColors.TextPrimary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "10 Hz",
                        style = MonoReadoutStyle,
                        fontSize = 10.sp,
                        color = QAudioColors.TextSecondary
                    )
                    if (onFullscreen != null) {
                        IconButton(onClick = onFullscreen, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Default.Fullscreen, contentDescription = "Fullscreen Stereo Timeline", tint = QAudioColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Trace 1: Phase Correlation (-1 .. +1) with red dip highlighting below 0
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Phase Correlation", fontSize = 10.sp, color = QAudioColors.TextSecondary)
                Text("-1  •  0  •  +1", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(QAudioColors.ViewportBlack)
                    .then(seekMod)
            ) {
                val zeroY = size.height * 0.5f
                drawRect(
                    color = QAudioColors.StatusDanger.copy(alpha = 0.08f),
                    topLeft = Offset(0f, zeroY),
                    size = Size(size.width, size.height - zeroY)
                )
                drawLine(Color.White.copy(alpha = 0.25f), Offset(0f, zeroY), Offset(size.width, zeroY), strokeWidth = 1f)

                val step = (count / 360).coerceAtLeast(1)
                val path = Path()
                var penDown = false
                for (i in 0 until count step step) {
                    val c = tl[i * 2]
                    if (c < -1.5f) {
                        penDown = false
                        continue
                    }
                    val x = (i.toFloat() / (count - 1).coerceAtLeast(1)) * size.width
                    val y = size.height * (1f - ((c + 1f) * 0.5f).coerceIn(0f, 1f))
                    if (c < 0f) {
                        drawLine(
                            color = QAudioColors.StatusDanger.copy(alpha = 0.45f),
                            start = Offset(x, zeroY),
                            end = Offset(x, y),
                            strokeWidth = 2.5f
                        )
                    }
                    if (!penDown) {
                        path.moveTo(x, y)
                        penDown = true
                    } else {
                        path.lineTo(x, y)
                    }
                }
                drawPath(
                    path = path,
                    color = QAudioColors.LabTeal,
                    style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                if (isLive) {
                    val px = playbackProgress.coerceIn(0f, 1f) * size.width
                    drawLine(Color.White.copy(alpha = 0.9f), Offset(px, 0f), Offset(px, size.height), strokeWidth = 2f)
                }
            }

            // Trace 2: Stereo Width (0% .. 100% Side energy share)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Stereo Width (Side Energy)", fontSize = 10.sp, color = QAudioColors.TextSecondary)
                Text("0% Mono  •  50% Wide", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(QAudioColors.ViewportBlack)
                    .then(seekMod)
            ) {
                val midY = size.height * 0.5f
                drawLine(Color.White.copy(alpha = 0.14f), Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1f)
                val step = (count / 360).coerceAtLeast(1)
                val path = Path()
                val fillPath = Path()
                var penDown = false
                var firstX = 0f
                var lastX = 0f
                for (i in 0 until count step step) {
                    val w = tl[i * 2 + 1]
                    if (w < 0f) {
                        if (penDown) {
                            fillPath.lineTo(lastX, size.height)
                            fillPath.lineTo(firstX, size.height)
                            fillPath.close()
                        }
                        penDown = false
                        continue
                    }
                    val x = (i.toFloat() / (count - 1).coerceAtLeast(1)) * size.width
                    val y = size.height * (1f - w.coerceIn(0f, 1f))
                    if (!penDown) {
                        path.moveTo(x, y)
                        fillPath.moveTo(x, y)
                        firstX = x
                        penDown = true
                    } else {
                        path.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                    lastX = x
                }
                if (penDown) {
                    fillPath.lineTo(lastX, size.height)
                    fillPath.lineTo(firstX, size.height)
                    fillPath.close()
                }
                drawPath(path = fillPath, color = dynTheme.secondaryAccent.copy(alpha = 0.18f))
                drawPath(
                    path = path,
                    color = dynTheme.secondaryAccent,
                    style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                if (isLive) {
                    val px = playbackProgress.coerceIn(0f, 1f) * size.width
                    drawLine(Color.White.copy(alpha = 0.9f), Offset(px, 0f), Offset(px, size.height), strokeWidth = 2f)
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("0:00", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                Text(formatPreciseTime(result.durationSeconds), fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun StereoMetaRow(label: String, value: String, glossaryKey: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (glossaryKey != null) Modifier.glossaryTrigger(glossaryKey) else Modifier),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = QAudioColors.TextSecondary)
        Text(value, style = MonoReadoutStyle, color = QAudioColors.TextPrimary)
    }
}
