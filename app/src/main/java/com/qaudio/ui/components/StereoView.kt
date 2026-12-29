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
import kotlin.math.log10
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
                                color = dynTheme.accent.copy(alpha = 0.14f),
                                strokeWidth = 2.4f
                            )
                            val activeSlice = offsets.subList(activeStart, activeEnd + 1)
                            val count = activeSlice.size
                            val split1 = (count * 0.45f).toInt().coerceIn(0, count)
                            val split2 = (count * 0.80f).toInt().coerceIn(split1, count)
                            if (split1 > 0) {
                                drawPoints(
                                    points = activeSlice.subList(0, split1),
                                    pointMode = PointMode.Points,
                                    color = dynTheme.accent.copy(alpha = 0.42f),
                                    strokeWidth = 3.2f
                                )
                            }
                            if (split2 > split1) {
                                drawPoints(
                                    points = activeSlice.subList(split1, split2),
                                    pointMode = PointMode.Points,
                                    color = dynTheme.accent.copy(alpha = 0.85f),
                                    strokeWidth = 4.0f
                                )
                            }
                            if (count > split2) {
                                drawPoints(
                                    points = activeSlice.subList(split2, count),
                                    pointMode = PointMode.Points,
                                    color = Color.White.copy(alpha = 0.96f),
                                    strokeWidth = 4.6f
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
            StereoNebulaCard(result = result)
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
private fun StereoNebulaCard(result: NativeAnalysisResult) {
    val dynTheme = LocalDynamicLabTheme.current
    val fBins = result.nebulaFreqBins
    val pBins = result.nebulaPanBins
    val grid = result.nebulaGrid

    val nebulaBitmap = remember(grid, fBins, pBins) {
        val pixels = IntArray(fBins * pBins)
        for (row in 0 until fBins) {
            // Flip vertically so low frequencies sit at bottom, high at top
            val dstRow = (fBins - 1) - row
            for (col in 0 until pBins) {
                val v = grid[row * pBins + col].coerceIn(0f, 1f)
                pixels[dstRow * pBins + col] = nebulaColorArgb(v)
            }
        }
        Bitmap.createBitmap(pixels, pBins, fBins, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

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
                    .glossaryTrigger("nebula_scope"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Stereo Nebula (Frequency × Pan) ?",
                    style = MaterialTheme.typography.labelMedium,
                    color = QAudioColors.TextPrimary
                )
                Text(
                    text = "L/R STFT",
                    style = MonoReadoutStyle,
                    fontSize = 10.sp,
                    color = QAudioColors.TextSecondary
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(QAudioColors.ViewportBlack)
            ) {
                Image(
                    bitmap = nebulaBitmap,
                    contentDescription = "Stereo Nebula Frequency by Pan Heatmap",
                    contentScale = ContentScale.FillBounds,
                    filterQuality = FilterQuality.Low,
                    modifier = Modifier.fillMaxSize()
                )
                // Crisp center axis hairline & subtle frequency labels
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width * 0.5f
                    drawLine(
                        color = Color.White.copy(alpha = 0.22f),
                        start = Offset(cx, 0f),
                        end = Offset(cx, size.height),
                        strokeWidth = 1f
                    )
                    // Subtle gridlines at 25%, 50%, 75% height
                    listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
                        val y = size.height * frac
                        drawLine(
                            color = Color.White.copy(alpha = 0.10f),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1f
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 6.dp, top = 4.dp, bottom = 4.dp)
                        .fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    val topKhz = String.format(Locale.US, "%.0fk", (result.sampleRate * 0.5f) / 1000f)
                    Text(topKhz, fontSize = 8.5.sp, color = Color.White.copy(alpha = 0.65f))
                    Text("2k", fontSize = 8.5.sp, color = Color.White.copy(alpha = 0.55f))
                    Text("200", fontSize = 8.5.sp, color = Color.White.copy(alpha = 0.55f))
                    Text("20", fontSize = 8.5.sp, color = Color.White.copy(alpha = 0.65f))
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Hard Left", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                Text("Center (Mono)", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                Text("Hard Right", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
            }
            Text(
                text = "High-frequency narrowing may reflect mixing choices, stereo encoding, or joint-stereo processing.",
                fontSize = 9.5.sp,
                color = QAudioColors.TextSecondary.copy(alpha = 0.80f)
            )
        }
    }
}

private fun nebulaColorArgb(t: Float): Int {
    val v = t.coerceIn(0f, 1f)
    if (v <= 0.01f) return android.graphics.Color.rgb(7, 10, 18)
    val r: Int
    val g: Int
    val b: Int
    when {
        v < 0.28f -> {
            val k = v / 0.28f
            r = (7 + k * 8).toInt()
            g = (10 + k * 58).toInt()
            b = (18 + k * 112).toInt()
        }
        v < 0.58f -> {
            val k = (v - 0.28f) / 0.30f
            r = (15 + k * 25).toInt()
            g = (68 + k * 140).toInt()
            b = (130 + k * 95).toInt()
        }
        v < 0.82f -> {
            val k = (v - 0.58f) / 0.24f
            r = (40 + k * 208).toInt()
            g = (208 - k * 18).toInt()
            b = (225 - k * 155).toInt()
        }
        else -> {
            val k = (v - 0.82f) / 0.18f
            r = (248 + k * 7).toInt()
            g = (190 + k * 62).toInt()
            b = (70 + k * 170).toInt()
        }
    }
    return android.graphics.Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
}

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
                var penDown = false
                for (i in 0 until count step step) {
                    val w = tl[i * 2 + 1]
                    if (w < 0f) {
                        penDown = false
                        continue
                    }
                    val x = (i.toFloat() / (count - 1).coerceAtLeast(1)) * size.width
                    val y = size.height * (1f - w.coerceIn(0f, 1f))
                    if (!penDown) {
                        path.moveTo(x, y)
                        penDown = true
                    } else {
                        path.lineTo(x, y)
                    }
                }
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
