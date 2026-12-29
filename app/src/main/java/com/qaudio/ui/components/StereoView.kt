package com.qaudio.ui.components

import android.graphics.Bitmap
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
    onSeekFraction: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val dynTheme = LocalDynamicLabTheme.current
    val pts = result.vectorscopePoints
    val totalPts = pts.size / 2
    val isLive = (isPlaying || playbackProgress > 0.001f) && totalPts >= 4

    var liveCorr = result.stereoCorrelation
    var liveMsDb = result.midSideRatioDb
    var liveBalDb = result.stereoBalanceDb
    var activeStart = 0
    var activeEnd = -1

    if (isLive) {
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

                Canvas(
                    modifier = scopeMod
                        .clip(RoundedCornerShape(12.dp))
                        .background(QAudioColors.ViewportBlack)
                        .padding(12.dp)
                ) {
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val r = size.minDimension * 0.48f

                    // Polar rings
                    drawCircle(color = QAudioColors.GridLine, radius = r, center = Offset(cx, cy), style = Stroke(1.5f))
                    drawCircle(color = QAudioColors.GridLine.copy(alpha = 0.6f), radius = r * 0.5f, center = Offset(cx, cy), style = Stroke(1f))

                    // Mid (vertical) & Side (horizontal) axes + L/R 45 deg axes
                    drawLine(QAudioColors.GridLine, Offset(cx, cy - r), Offset(cx, cy + r), strokeWidth = 1.5f)
                    drawLine(QAudioColors.GridLine, Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = 1.5f)
                    val diag = r * 0.7071f
                    drawLine(QAudioColors.GridLine.copy(alpha = 0.5f), Offset(cx - diag, cy - diag), Offset(cx + diag, cy + diag), strokeWidth = 1f)
                    drawLine(QAudioColors.GridLine.copy(alpha = 0.5f), Offset(cx - diag, cy + diag), Offset(cx + diag, cy - diag), strokeWidth = 1f)

                    if (pts.size >= 2) {
                        val offsets = ArrayList<Offset>(totalPts)
                        for (p in 0 until totalPts) {
                            val mid = pts[p * 2]
                            val side = pts[p * 2 + 1]
                            offsets.add(Offset(cx + side * r, cy - mid * r))
                        }
                        if (isLive && activeEnd >= activeStart) {
                            drawPoints(
                                points = offsets,
                                pointMode = PointMode.Points,
                                color = dynTheme.accent.copy(alpha = 0.12f),
                                strokeWidth = 2.0f
                            )
                            val activeSlice = offsets.subList(activeStart, activeEnd + 1)
                            if (activeSlice.size >= 2) {
                                val ribbon = Path()
                                ribbon.moveTo(activeSlice[0].x, activeSlice[0].y)
                                for (k in 1 until activeSlice.size) {
                                    val prev = activeSlice[k - 1]
                                    val cur = activeSlice[k]
                                    val midX = (prev.x + cur.x) * 0.5f
                                    val midY = (prev.y + cur.y) * 0.5f
                                    ribbon.quadraticTo(prev.x, prev.y, midX, midY)
                                }
                                ribbon.lineTo(activeSlice.last().x, activeSlice.last().y)
                                // MiRA-style glowing golden-amber Lissajous ribbon (halo + body + hot core)
                                val flameColor = Color(0xFFFFB830)
                                drawPath(
                                    path = ribbon,
                                    color = flameColor.copy(alpha = 0.18f),
                                    style = Stroke(width = 11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                                drawPath(
                                    path = ribbon,
                                    color = flameColor.copy(alpha = 0.58f),
                                    style = Stroke(width = 4.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                                drawPath(
                                    path = ribbon,
                                    color = Color(0xFFFFF3C4).copy(alpha = 0.96f),
                                    style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        } else {
                            drawPoints(
                                points = offsets,
                                pointMode = PointMode.Points,
                                color = dynTheme.accent.copy(alpha = 0.78f),
                                strokeWidth = 3f
                            )
                        }
                    }
                }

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
                isLive = isLive
            )
        }

        if (result.stereoTimeline.size >= 4) {
            StereoTimelineCard(
                result = result,
                playbackProgress = playbackProgress,
                isLive = isLive,
                onSeekFraction = onSeekFraction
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
}

@Composable
private fun StereoNebulaCard(
    result: NativeAnalysisResult,
    playbackProgress: Float,
    isLive: Boolean
) {
    val dynTheme = LocalDynamicLabTheme.current
    val fBins = result.nebulaFreqBins
    val pBins = result.nebulaPanBins
    val grid = result.nebulaGrid
    val hasLiveSparks = isLive && result.nebulaLiveSlices > 0 && result.nebulaLiveRows > 0 &&
        result.nebulaLiveFrames.size >= result.nebulaLiveSlices * result.nebulaLiveRows * 2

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
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
        colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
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
                Text(
                    text = "4096-pt L/R",
                    style = MonoReadoutStyle,
                    fontSize = 10.sp,
                    color = QAudioColors.TextSecondary
                )
            }

            // Tall slim portrait plume (MiRA proportions!) so tight bass flares naturally into highs
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .height(380.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF03050B))
            ) {
                Image(
                    bitmap = nebulaBitmap,
                    contentDescription = "Stereo Nebula Spatial Spectrogram",
                    contentScale = ContentScale.FillBounds,
                    filterQuality = FilterQuality.High,
                    alpha = if (hasLiveSparks) 0.28f else 1f,
                    modifier = Modifier.fillMaxSize()
                )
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

                    // Continuous 60 FPS interpolated MiRA-style Nebula plume (zero isolated dots!)
                    if (hasLiveSparks) {
                        val slices = result.nebulaLiveSlices
                        val rows = result.nebulaLiveRows
                        val frames = result.nebulaLiveFrames
                        val stride = rows * 2
                        val posF = playbackProgress.coerceIn(0f, 1f) * (slices - 1).coerceAtLeast(1)
                        val s0 = posF.toInt().coerceIn(0, slices - 1)
                        val s1 = (s0 + 1).coerceAtMost(slices - 1)
                        val lerpT = posF - s0

                        // Helper to get smoothly interpolated (panNorm, mag) per row at any fractional slice
                        val panArr = FloatArray(rows)
                        val magArr = FloatArray(rows)
                        val prevS = (s0 - 1).coerceAtLeast(0)
                        for (r in 0 until rows) {
                            val p0 = frames[s0 * stride + r * 2].toInt() and 0xFF
                            val m0 = (frames[s0 * stride + r * 2 + 1].toInt() and 0xFF) / 255f
                            val p1 = frames[s1 * stride + r * 2].toInt() and 0xFF
                            val m1 = (frames[s1 * stride + r * 2 + 1].toInt() and 0xFF) / 255f
                            val pm = frames[prevS * stride + r * 2].toInt() and 0xFF
                            val mm = (frames[prevS * stride + r * 2 + 1].toInt() and 0xFF) / 255f

                            val livePan = when {
                                p0 < 255 && p1 < 255 -> ((p0 + (p1 - p0) * lerpT) / 254f)
                                p0 < 255 -> p0 / 254f
                                p1 < 255 -> p1 / 254f
                                pm < 255 -> pm / 254f
                                else -> 0.5f
                            }
                            val liveMag = m0 + (m1 - m0) * lerpT
                            val trailed = maxOf(liveMag, mm * 0.52f)
                            panArr[r] = livePan.coerceIn(0.03f, 0.97f)
                            magArr[r] = trailed.coerceIn(0f, 1f)
                        }

                        // Pass 1: Wide glowing volumetric aura plume (vertical gradient bands per row!)
                        val rowH = (size.height / (rows - 1).coerceAtLeast(1)) * 1.65f
                        for (r in 0 until rows) {
                            val mag = magArr[r]
                            if (mag <= 0.04f) continue
                            val freqNorm = r.toFloat() / (rows - 1).coerceAtLeast(1)
                            val y = size.height * (1f - freqNorm)
                            val cxRow = panArr[r] * size.width
                            val baseCol = Color(nebulaMiraHueArgb(freqNorm))
                            val halfW = (size.width * (0.04f + mag * 0.16f)).coerceAtLeast(8f)
                            drawLine(
                                color = baseCol.copy(alpha = (mag * 0.28f).coerceIn(0f, 0.42f)),
                                start = Offset((cxRow - halfW * 1.6f).coerceAtLeast(0f), y),
                                end = Offset((cxRow + halfW * 1.6f).coerceAtMost(size.width), y),
                                strokeWidth = rowH * 1.9f,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = baseCol.copy(alpha = (mag * 0.68f).coerceIn(0f, 0.85f)),
                                start = Offset((cxRow - halfW * 0.72f).coerceAtLeast(0f), y),
                                end = Offset((cxRow + halfW * 0.72f).coerceAtMost(size.width), y),
                                strokeWidth = rowH * 1.15f,
                                cap = StrokeCap.Round
                            )
                        }

                        // Pass 2: Continuous glowing white-hot center spine connecting every frequency row
                        val spine = Path()
                        var started = false
                        for (r in 0 until rows) {
                            val mag = magArr[r]
                            val freqNorm = r.toFloat() / (rows - 1).coerceAtLeast(1)
                            val pt = Offset(panArr[r] * size.width, size.height * (1f - freqNorm))
                            if (!started && mag > 0.05f) {
                                spine.moveTo(pt.x, pt.y)
                                started = true
                            } else if (started && mag > 0.05f) {
                                spine.lineTo(pt.x, pt.y)
                            }
                        }
                        if (started) {
                            drawPath(
                                path = spine,
                                color = Color.White.copy(alpha = 0.28f),
                                style = Stroke(width = 9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                            drawPath(
                                path = spine,
                                color = Color.White.copy(alpha = 0.72f),
                                style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        }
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
private fun nebulaMiraColorArgb(freqNorm: Float, intensity: Float): Int {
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
            baseR = 235f + 20f * k
            baseG = 10f + 46f * k
            baseB = 18f - 10f * k
        }
        f < 0.38f -> {
            val k = (f - 0.22f) / 0.16f
            baseR = 255f
            baseG = 56f + 162f * k
            baseB = 8f + 12f * k
        }
        f < 0.56f -> {
            val k = (f - 0.38f) / 0.18f
            baseR = 255f - 215f * k
            baseG = 218f + 22f * k
            baseB = 20f + 85f * k
        }
        f < 0.76f -> {
            val k = (f - 0.56f) / 0.20f
            baseR = 40f - 15f * k
            baseG = 240f - 18f * k
            baseB = 105f + 150f * k
        }
        else -> {
            val k = (f - 0.76f) / 0.24f
            baseR = 25f + 135f * k
            baseG = 222f - 102f * k
            baseB = 255f
        }
    }

                val v = intensity.coerceIn(0f, 1f)
    val glow = v.toDouble().pow(1.45).toFloat()
    val core = ((v - 0.68f) / 0.32f).coerceIn(0f, 1f).let { it * it * 0.82f }

    val r = (bgR + (baseR - bgR) * glow) * (1f - core) + 255f * core
    val g = (bgG + (baseG - bgG) * glow) * (1f - core) + 255f * core
    val b = (bgB + (baseB - bgB) * glow) * (1f - core) + 255f * core
    return android.graphics.Color.rgb(
        r.toInt().coerceIn(0, 255),
        g.toInt().coerceIn(0, 255),
        b.toInt().coerceIn(0, 255)
    )
}

private fun nebulaMiraHueArgb(freqNorm: Float): Int = nebulaMiraColorArgb(freqNorm, 1.0f)

@Composable
private fun StereoTimelineCard(
    result: NativeAnalysisResult,
    playbackProgress: Float,
    isLive: Boolean,
    onSeekFraction: ((Float) -> Unit)?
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
                Text(
                    text = "10 Hz",
                    style = MonoReadoutStyle,
                    fontSize = 10.sp,
                    color = QAudioColors.TextSecondary
                )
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
