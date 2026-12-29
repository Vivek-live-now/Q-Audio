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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    onOpenFullScreenCard: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val dynTheme = LocalDynamicLabTheme.current
    val pts = result.vectorscopePoints
    val totalPts = pts.size / 2
    val hasLivePcm = isPlaying && liveSnapshot != null
    val isLive = hasLivePcm || ((isPlaying || playbackProgress > 0.001f) && totalPts >= 4)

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
                    if (!isFullScreen && onOpenFullScreenCard != null) {
                        IconButton(
                            onClick = { onOpenFullScreenCard("vectorscope") },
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
                onFullscreen = if (!isFullScreen && onOpenFullScreenCard != null) ({ onOpenFullScreenCard("nebula") }) else null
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

/**
 * In-place fullscreen overlay for Vectorscope / Nebula / Stereo Timeline.
 * Renders directly in the main Activity window (NO separate Dialog surface -> locked 60-120 FPS
 * and zero hidden inline scopes double-rendering underneath!).
 */
@Composable
fun StereoFullScreenOverlay(
    cardType: String,
    result: NativeAnalysisResult,
    playbackProgress: Float,
    isPlaying: Boolean,
    liveSnapshot: LiveScopeSnapshot?,
    onSeekFraction: ((Float) -> Unit)?,
    onDismiss: () -> Unit
) {
    val pts = result.vectorscopePoints
    val totalPts = pts.size / 2
    val hasLivePcm = isPlaying && liveSnapshot != null
    val isLive = hasLivePcm || ((isPlaying || playbackProgress > 0.001f) && totalPts >= 4)
    val dynTheme = LocalDynamicLabTheme.current
    var showTune by remember { mutableStateOf(false) }
    var vecFadeAlpha by remember { mutableFloatStateOf(42f) }

    var liveCorr = liveSnapshot?.correlation ?: result.stereoCorrelation
    var liveMsDb = liveSnapshot?.midSideDb ?: result.midSideRatioDb
    var activeStart = 0
    var activeEnd = -1

    if (!hasLivePcm && isLive && totalPts >= 4) {
        val endIdx = (playbackProgress.coerceIn(0f, 1f) * (totalPts - 1)).roundToInt().coerceIn(0, totalPts - 1)
        val winSize = (totalPts / 32).coerceIn(28, 76)
        activeStart = (endIdx - winSize + 1).coerceAtLeast(0)
        activeEnd = endIdx

        var sumLL = 0.0
        var sumRR = 0.0
        var sumLR = 0.0
        var sumMid = 0.0
        var sumSide = 0.0
        val invSqrt2 = 0.7071067811865475
        for (p in activeStart..activeEnd) {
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
        if (denom > 1e-8) liveCorr = (sumLR / denom).toFloat().coerceIn(-1f, 1f)
        if (sumSide > 1e-8 && sumMid > 1e-8) liveMsDb = (10.0 * log10(sumMid / sumSide)).toFloat()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(dynTheme.backdropTop, dynTheme.backdropBottom)))
    ) {
        if (dynTheme.blurredBackdrop != null) {
            Image(
                bitmap = dynTheme.blurredBackdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.22f,
                modifier = Modifier.fillMaxSize()
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val title = when (cardType) {
                    "vectorscope" -> "Vectorscope • Live Lissajous"
                    else -> "Nebula • Spatial Spectrogram"
                }
                Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (cardType == "nebula" || cardType == "vectorscope") {
                        IconButton(onClick = { showTune = !showTune }) {
                            Icon(
                                Icons.Default.Tune,
                                contentDescription = "Tune Scope",
                                tint = if (showTune) dynTheme.accent else Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.FullscreenExit, contentDescription = "Exit Fullscreen", tint = Color.White)
                    }
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when (cardType) {
                    "vectorscope" -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                                fadeAlpha = vecFadeAlpha,
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                            )
                            if (showTune) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .padding(horizontal = 12.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Smooth", fontSize = 10.sp, color = QAudioColors.TextSecondary)
                                    Slider(
                                        value = vecFadeAlpha,
                                        onValueChange = { vecFadeAlpha = it },
                                        valueRange = 14f..72f,
                                        modifier = Modifier.weight(1f),
                                        colors = SliderDefaults.colors(
                                            thumbColor = Color(0xFFFFE041),
                                            activeTrackColor = Color(0xFFFFE041)
                                        )
                                    )
                                    Text("Snappy", fontSize = 10.sp, color = QAudioColors.TextSecondary)
                                }
                            }
                            Text(
                                text = String.format(Locale.US, "%sCorr %+.3f  •  M/S %+.1f dB", if (isLive) "LIVE " else "", liveCorr, liveMsDb),
                                style = MonoReadoutStyle,
                                color = when {
                                    liveCorr < 0f -> QAudioColors.StatusDanger
                                    isLive -> Color(0xFFFFEE58)
                                    else -> dynTheme.accent
                                }
                            )
                        }
                    }
                    "nebula" -> StereoNebulaCard(
                        result = result,
                        playbackProgress = playbackProgress,
                        isLive = isLive,
                        liveSnapshot = if (hasLivePcm) liveSnapshot else null,
                        isFullScreen = true,
                        showTune = showTune
                    )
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
    fadeAlpha: Float = 42f,
    modifier: Modifier = Modifier
) {
    // FLUX:: MiRA phosphor-trail Bitmap renderer (540x540 SCREEN persistence + single GPU drawImage blit!)
    // Razor-thin golden-yellow filament + translucent amber aura matching MiRA-Studio_Scope.png!
    val vecSize = 540
    val vecBmp = remember {
        Bitmap.createBitmap(vecSize, vecSize, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(android.graphics.Color.rgb(3, 5, 11))
        }
    }
    val vecCanvas = remember { android.graphics.Canvas(vecBmp) }
    val vecFadePaint = remember {
        android.graphics.Paint().apply {
            // Faster clean decay clears muddy ghost silhouettes while keeping a soft warm trail
            color = android.graphics.Color.argb(42, 3, 5, 11)
            style = android.graphics.Paint.Style.FILL
        }
    }
    val vecFloats = remember { FloatArray(512 * 4) }
    val vecOuterGlowPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(24, 255, 130, 12)
            strokeWidth = 8.5f
            strokeCap = android.graphics.Paint.Cap.ROUND
            style = android.graphics.Paint.Style.STROKE
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SCREEN)
        }
    }
    val vecGlowPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(44, 255, 200, 32)
            strokeWidth = 3.2f
            strokeCap = android.graphics.Paint.Cap.ROUND
            style = android.graphics.Paint.Style.STROKE
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SCREEN)
        }
    }
    val vecCorePaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(240, 255, 224, 65)
            strokeWidth = 1.25f
            strokeCap = android.graphics.Paint.Cap.BUTT
            style = android.graphics.Paint.Style.STROKE
        }
    }
    val reticleLabelPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(196, 224, 232, 244)
            textSize = 24f
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    val liveVecBitmap = if (liveSnapshot != null && liveSnapshot.vectorL.size >= 4) {
        remember(liveSnapshot.frameCounter, fadeAlpha) {
            vecFadePaint.color = android.graphics.Color.argb(fadeAlpha.toInt().coerceIn(10, 80), 3, 5, 11)
            vecCanvas.drawRect(0f, 0f, vecSize.toFloat(), vecSize.toFloat(), vecFadePaint)
            val vL = liveSnapshot.vectorL
            val vR = liveSnapshot.vectorR
            val segCount = minOf(vL.size - 1, vecFloats.size / 4)
            val vcx = vecSize * 0.5f
            val vcy = vecSize * 0.5f
            val vr = vecSize * 0.40f
            val maxEdge = vecSize - 2f
            val invSqrt2 = 0.70710677f
            var prevX = (vcx + ((vL[0] - vR[0]) * invSqrt2) * vr).coerceIn(2f, maxEdge)
            var prevY = (vcy - ((vL[0] + vR[0]) * invSqrt2) * vr).coerceIn(2f, maxEdge)
            var idx = 0
            for (i in 1..segCount) {
                val curX = (vcx + ((vL[i] - vR[i]) * invSqrt2) * vr).coerceIn(2f, maxEdge)
                val curY = (vcy - ((vL[i] + vR[i]) * invSqrt2) * vr).coerceIn(2f, maxEdge)
                vecFloats[idx++] = prevX
                vecFloats[idx++] = prevY
                vecFloats[idx++] = curX
                vecFloats[idx++] = curY
                prevX = curX
                prevY = curY
            }
            vecCanvas.drawLines(vecFloats, 0, segCount * 4, vecOuterGlowPaint)
            vecCanvas.drawLines(vecFloats, 0, segCount * 4, vecGlowPaint)
            vecCanvas.drawLines(vecFloats, 0, segCount * 4, vecCorePaint)
            vecBmp.asImageBitmap()
        }
    } else null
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
        val r = size.minDimension * 0.40f

        if (liveVecBitmap != null) {
            drawImage(
                image = liveVecBitmap,
                dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.Low
            )
        }

        drawCircle(color = QAudioColors.GridLine.copy(alpha = 0.65f), radius = r, center = Offset(cx, cy), style = Stroke(1.3f))
        drawCircle(color = QAudioColors.GridLine.copy(alpha = 0.35f), radius = r * 0.5f, center = Offset(cx, cy), style = Stroke(1f))
        drawLine(QAudioColors.GridLine.copy(alpha = 0.55f), Offset(cx, cy - r), Offset(cx, cy + r), strokeWidth = 1.2f)
        drawLine(QAudioColors.GridLine.copy(alpha = 0.55f), Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = 1.2f)
        val diag = r * 0.7071f
        drawLine(QAudioColors.GridLine.copy(alpha = 0.30f), Offset(cx - diag, cy - diag), Offset(cx + diag, cy + diag), strokeWidth = 1f)
        drawLine(QAudioColors.GridLine.copy(alpha = 0.30f), Offset(cx - diag, cy + diag), Offset(cx + diag, cy - diag), strokeWidth = 1f)
        // Subtle MiRA-Studio_Scope reticle labels (MONO / +S / -S)
        val lblNc = drawContext.canvas.nativeCanvas
        reticleLabelPaint.textSize = (size.minDimension * 0.028f).coerceIn(18f, 30f)
        reticleLabelPaint.textAlign = android.graphics.Paint.Align.CENTER
        lblNc.drawText("MONO", cx, (cy - r - 10f).coerceAtLeast(reticleLabelPaint.textSize), reticleLabelPaint)
        reticleLabelPaint.textAlign = android.graphics.Paint.Align.LEFT
        lblNc.drawText("+S", (cx - r).coerceAtLeast(4f), cy - 8f, reticleLabelPaint)
        reticleLabelPaint.textAlign = android.graphics.Paint.Align.RIGHT
        lblNc.drawText("-S", (cx + r).coerceAtMost(size.width - 4f), cy - 8f, reticleLabelPaint)

        // Full-track background point cloud shown when stopped/offline (live uses pure CRT phosphor Bitmap!)
        if (liveVecBitmap == null && cachedUnitDots.size >= 2) {
            val offsets = ArrayList<Offset>(totalPts)
            var p = 0
            while (p < totalPts) {
                offsets.add(Offset(cx + cachedUnitDots[p * 2 + 1] * r, cy - cachedUnitDots[p * 2] * r))
                p++
            }
            drawPoints(
                points = offsets,
                pointMode = PointMode.Points,
                color = accent.copy(alpha = 0.72f),
                strokeWidth = 2.6f
            )
        }

        if (liveVecBitmap == null && isLive && activeEnd >= activeStart && cachedUnitDots.size >= 2) {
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
    showTune: Boolean = false,
    onFullscreen: (() -> Unit)? = null
) {
    val dynTheme = LocalDynamicLabTheme.current
    val fBins = result.nebulaFreqBins
    val pBins = result.nebulaPanBins
    val grid = result.nebulaGrid
    val hasRealtimeNeb = liveSnapshot != null && liveSnapshot.binAmpL.size >= 32
    // Official FLUX:: MiRA controls (collapsed inside fullscreen Tune drawer -> 95% clean canvas!)
    var focusDb by remember { mutableFloatStateOf(18f) }
    var fadeAlpha by remember { mutableFloatStateOf(18f) }
    var autoScaleOn by remember { mutableStateOf(true) }
    var colorMode by remember { mutableIntStateOf(0) } // 0 = Freq, 1 = Power, 2 = Phase
    var phaseWarn by remember { mutableStateOf(true) }
    val autoScaleRef = remember { DoubleArray(1) { 1e-4 } }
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
    val gridFreqs = remember(nyquist) {
        listOf(
            30.0, 40.0, 50.0, 60.0, 70.0, 80.0, 100.0,
            200.0, 300.0, 400.0, 500.0, 600.0, 700.0, 800.0,
            1000.0, 2000.0, 3000.0, 4000.0, 5000.0, 6000.0, 7000.0, 8000.0, 10000.0
        ).filter { it < nyquist * 0.96 }
    }
    val labelFreqs = remember(nyquist, isFullScreen) {
        if (isFullScreen) {
            gridFreqs
        } else {
            listOf(30.0, 50.0, 80.0, 100.0, 200.0, 300.0, 500.0, 800.0, 1000.0, 2000.0, 3000.0, 5000.0, 8000.0, 10000.0)
                .filter { it < nyquist * 0.96 }
        }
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
            if (!isFullScreen) {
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
                            text = if (hasRealtimeNeb && liveSnapshot != null) {
                                "LIVE ${(liveSnapshot.binAmpL.size - 1) * 2}-pt"
                            } else {
                                "4096-pt L/R"
                            },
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
            }

            // TRUE TWO-LAYER HD FLUX:: NEBULA PIPELINE (exact match to Stereo.png!):
            //   Layer 1 (Tight Mist Trail): 480x720 SCREEN-blended buffer + 64x64 sharper Gaussian ALPHA_8 sprite
            //                               with log-density attenuation so 8-20 K stays neon magenta (no blowout!)
            //   Layer 2 (Dense Starfield):  Native 1080p/1440p GPU 4096-pt micro-stars + jewel peak cores!
            val offW = 480
            val offH = 720
            val offBmp = remember {
                Bitmap.createBitmap(offW, offH, Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(android.graphics.Color.rgb(3, 5, 11))
                }
            }
            val offCanvas = remember { android.graphics.Canvas(offBmp) }
            // Pre-rendered 64x64 luminous Gaussian plasma sprite (rich glow matching MiRA-Studio_Immersive-1!)
            val glowSprite = remember {
                val sz = 64
                val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ALPHA_8)
                val c = android.graphics.Canvas(bmp)
                val half = sz * 0.5f
                val grad = android.graphics.RadialGradient(
                    half, half, half,
                    intArrayOf(
                        android.graphics.Color.argb(255, 255, 255, 255),
                        android.graphics.Color.argb(155, 255, 255, 255),
                        android.graphics.Color.argb(46, 255, 255, 255),
                        android.graphics.Color.argb(10, 255, 255, 255),
                        android.graphics.Color.argb(0, 255, 255, 255)
                    ),
                    floatArrayOf(0f, 0.28f, 0.56f, 0.80f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { shader = grad }
                c.drawCircle(half, half, half, p)
                bmp
            }
            val spriteDst = remember { android.graphics.RectF() }
            val fadePaint = remember {
                android.graphics.Paint().apply {
                    // Rich intense MiRA-Studio_Immersive-1 plasma persistence!
                    color = android.graphics.Color.argb(18, 3, 5, 11)
                    style = android.graphics.Paint.Style.FILL
                }
            }
            val trailDotPaint = remember {
                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
                    xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SCREEN)
                }
            }
            val starPaint = remember {
                android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    style = android.graphics.Paint.Style.FILL
                }
            }
            val liveNebulaBitmap = if (hasRealtimeNeb && liveSnapshot != null) {
                remember(liveSnapshot.frameCounter, focusDb, fadeAlpha, autoScaleOn, colorMode, phaseWarn) {
                    fadePaint.color = android.graphics.Color.argb(fadeAlpha.toInt().coerceIn(8, 70), 3, 5, 11)
                    offCanvas.drawRect(0f, 0f, offW.toFloat(), offH.toFloat(), fadePaint)

                    val aL = liveSnapshot.binAmpL
                    val aR = liveSnapshot.binAmpR
                    val cArr = liveSnapshot.binCorr
                    val halfBins = aL.size - 1
                    val nyq = (liveSnapshot.sampleRate.toDouble() * 0.5).coerceAtLeast(4000.0)
                    val fMinD = 20.0
                    val logSpanD = ln(nyq / fMinD).coerceAtLeast(1e-6)
                    // Exact +2.85 dB/oct pink tilt exponent: 2.85 * log2(10) / 20 = 0.47337
                    val tiltExp = 0.47337

                    if (autoScaleOn) {
                        var maxTilt = 1e-7
                        for (k in 1..halfBins) {
                            val freq = (k.toDouble() / halfBins) * nyq
                            if (freq < fMinD) continue
                            val tVal = (aL[k] + aR[k]).toDouble() * (freq / fMinD).pow(tiltExp)
                            if (tVal > maxTilt) maxTilt = tVal
                        }
                        // Official FLUX:: AutoScale Release smoothing (keeps 1-5 K vivid across drum transients!)
                        val prevScale = autoScaleRef[0]
                        val effMax = if (maxTilt >= prevScale) {
                            prevScale + (maxTilt - prevScale) * 0.72
                        } else {
                            (prevScale * 0.94).coerceAtLeast(maxTilt)
                        }
                        autoScaleRef[0] = effMax.coerceAtLeast(1e-7)
                    } else {
                        // Fixed mastering reference ceiling (compare quiet intro vs loud chorus!)
                        autoScaleRef[0] = 0.45
                    }

                    val floorDb = -46.0
                    val focusD = focusDb.toDouble()
                    fun stampMist(freq: Double, ampL: Float, ampR: Float, corr: Float, radScale: Float) {
                        val sum = (ampL + ampR).toDouble()
                        if (sum <= 1e-7 || freq < fMinD || freq > nyq) return
                        val tVal = sum * (freq / fMinD).pow(tiltExp)
                        val relDb = 20.0 * log10((tVal / autoScaleRef[0]).coerceAtLeast(1e-9))
                        val energy = ((relDb - floorDb) / (-floorDb)).toFloat().coerceIn(0f, 1f)
                        if (energy <= 0.13f) return
                        // Official FLUX:: L/R dB-ratio panning mapped to ±focusDb (clamped at edges!)
                        val lrDb = 20.0 * log10(ampR.toDouble().coerceAtLeast(1e-7) / ampL.toDouble().coerceAtLeast(1e-7))
                        val pan = (lrDb / focusD).toFloat().coerceIn(-1f, 1f)
                        val x = ((pan + 1f) * 0.5f) * offW
                        val fNorm = (ln(freq / fMinD) / logSpanD).toFloat().coerceIn(0f, 1f)
                        val y = (1f - fNorm) * offH

                        val rgb = nebulaPaletteColor(colorMode, fNorm, energy, corr, phaseWarn)
                        // Vibrant electric neon plasma while keeping 10-20 K crisp magenta (no frosty whiteout!)
                        val densityComp = (1f - fNorm * 0.48f).coerceIn(0.46f, 1f)
                        val pop = energy.toDouble().pow(1.30).toFloat()
                        val alpha = ((0.11f + pop * 0.37f) * densityComp * 255f).toInt().coerceIn(12, 98)
                        trailDotPaint.color = android.graphics.Color.argb(
                            alpha,
                            android.graphics.Color.red(rgb),
                            android.graphics.Color.green(rgb),
                            android.graphics.Color.blue(rgb)
                        )
                        val rad = (9f + energy * 11f) * radScale
                        spriteDst.set(x - rad, y - rad * 0.56f, x + rad, y + rad * 0.56f)
                        offCanvas.drawBitmap(glowSprite, null, spriteDst, trailDotPaint)
                    }

                    val interpEnd = minOf((halfBins * 0.028).toInt().coerceAtLeast(24), halfBins - 1)
                    for (k in 1..interpEnd) {
                        val f0 = (k.toDouble() / halfBins) * nyq
                        val f1 = ((k + 1).toDouble() / halfBins) * nyq
                        val c0 = if (k < cArr.size) cArr[k] else 1f
                        val c1 = if (k + 1 < cArr.size) cArr[k + 1] else c0
                        val steps = if (k < 10) 6 else if (k < 24) 3 else 2
                        for (s in 0 until steps) {
                            val t = s.toFloat() / steps
                            stampMist(
                                f0 + (f1 - f0) * t,
                                aL[k] + (aL[k + 1] - aL[k]) * t,
                                aR[k] + (aR[k + 1] - aR[k]) * t,
                                c0 + (c1 - c0) * t,
                                1.05f
                            )
                        }
                    }
                    // Step 4 on soft mist locks steady 50-60 FPS (ALL 2048 real bins stay crisp in Layer 2!)
                    for (k in (interpEnd + 1)..halfBins step 4) {
                        val c = if (k < cArr.size) cArr[k] else 1f
                        stampMist((k.toDouble() / halfBins) * nyq, aL[k], aR[k], c, 1.0f)
                    }
                    offBmp.asImageBitmap()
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
                if (liveNebulaBitmap != null && !hasRealtimeNeb) {
                    Image(
                        bitmap = liveNebulaBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (hasRealtimeNeb && liveSnapshot != null && liveNebulaBitmap != null) {
                        drawImage(
                            image = liveNebulaBitmap,
                            dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
                            filterQuality = FilterQuality.Low
                        )
                    }
                    val cx = size.width * 0.5f
                    drawLine(Color.White.copy(alpha = 0.16f), Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1f)
                    gridFreqs.forEach { f ->
                        val fracFromBottom = (ln(f / fMin) / logSpan).toFloat().coerceIn(0f, 1f)
                        val y = size.height * (1f - fracFromBottom)
                        drawLine(Color.White.copy(alpha = 0.09f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    }

                    // LAYER 2: Dense HD 4096-pt unblurred starfield via zero-alloc nativeCanvas!
                    if (hasRealtimeNeb && liveSnapshot != null) {
                        val nc = drawContext.canvas.nativeCanvas
                        val aL = liveSnapshot.binAmpL
                        val aR = liveSnapshot.binAmpR
                        val cArr = liveSnapshot.binCorr
                        val halfBins = aL.size - 1
                        val nyq = (liveSnapshot.sampleRate.toDouble() * 0.5).coerceAtLeast(4000.0)
                        val fMinD = 20.0
                        val logSpanD = ln(nyq / fMinD).coerceAtLeast(1e-6)
                        val tiltExp = 0.47337
                        val baseScale = (size.width / 900f).coerceIn(0.75f, 1.35f)

                        val effMaxTilt = autoScaleRef[0].coerceAtLeast(1e-7)
                        val floorDb = -46.0
                        val focusD = focusDb.toDouble()
                        fun drawStar(freq: Double, ampL: Float, ampR: Float, corr: Float, bassBoost: Boolean) {
                            val sum = (ampL + ampR).toDouble()
                            if (sum <= 1e-7 || freq < fMinD || freq > nyq) return
                            val tVal = sum * (freq / fMinD).pow(tiltExp)
                            val relDb = 20.0 * log10((tVal / effMaxTilt).coerceAtLeast(1e-9))
                            val energy = ((relDb - floorDb) / (-floorDb)).toFloat().coerceIn(0f, 1f)
                            if (energy <= 0.13f) return
                            // Official FLUX:: L/R dB-ratio panning mapped to ±focusDb (clamped at edges!)
                            val lrDb = 20.0 * log10(ampR.toDouble().coerceAtLeast(1e-7) / ampL.toDouble().coerceAtLeast(1e-7))
                            val pan = (lrDb / focusD).toFloat().coerceIn(-1f, 1f)
                            val x = ((pan + 1f) * 0.5f) * size.width
                            val fNorm = (ln(freq / fMinD) / logSpanD).toFloat().coerceIn(0f, 1f)
                            val y = (1f - fNorm) * size.height

                            val rgb = nebulaPaletteColor(colorMode, fNorm, energy, corr, phaseWarn)
                            var r = android.graphics.Color.red(rgb)
                            var g = android.graphics.Color.green(rgb)
                            var b = android.graphics.Color.blue(rgb)
                            // Subtle jewel-like peak highlight only at >0.78 energy (vivid neon without whiteout!)
                            if (energy > 0.78f && colorMode != 1) {
                                val core = ((energy - 0.78f) / 0.22f) * 0.30f
                                r = (r + (255 - r) * core).toInt()
                                g = (g + (255 - g) * core).toInt()
                                b = (b + (255 - b) * core).toInt()
                            }
                            // Steeper energy^1.42 curve makes loud leads pop cleanly above quieter reverb tails!
                            val pop = energy.toDouble().pow(1.42).toFloat()
                            val topAtten = if (!bassBoost && fNorm > 0.80f) 0.92f else 1.0f
                            val minA = if (bassBoost) 0.45f else 0.28f
                            val alpha = ((minA + pop * (1f - minA)) * topAtten * 255f).toInt().coerceIn(28, 255)
                            starPaint.color = android.graphics.Color.argb(alpha, r, g, b)
                            // Pronounced freq-dependent dot taper: 2.45px bass ribbon -> 1.15px razor-sharp air sparkles!
                            val freqRadius = 2.45f - 1.30f * fNorm
                            val rad = (freqRadius + energy * 1.45f) * baseScale
                            nc.drawCircle(x, y, rad, starPaint)
                        }

                        // Ultra-dense beaded ribbon in sub-bass & low-mids (~20..655 Hz)
                        val interpEnd = minOf((halfBins * 0.028).toInt().coerceAtLeast(24), halfBins - 1)
                        for (k in 1..interpEnd) {
                            val f0 = (k.toDouble() / halfBins) * nyq
                            val f1 = ((k + 1).toDouble() / halfBins) * nyq
                            val c0 = if (k < cArr.size) cArr[k] else 1f
                            val c1 = if (k + 1 < cArr.size) cArr[k + 1] else c0
                            val steps = if (k < 10) 9 else if (k < 24) 5 else 3
                            for (s in 0 until steps) {
                                val t = s.toFloat() / steps
                                drawStar(
                                    f0 + (f1 - f0) * t,
                                    aL[k] + (aL[k + 1] - aL[k]) * t,
                                    aR[k] + (aR[k + 1] - aR[k]) * t,
                                    c0 + (c1 - c0) * t,
                                    true
                                )
                            }
                        }
                        // ~2,000 crisp real FFT micro-stars across mid, cyan, violet & neon magenta!
                        for (k in (interpEnd + 1)..halfBins) {
                            val c = if (k < cArr.size) cArr[k] else 1f
                            drawStar((k.toDouble() / halfBins) * nyq, aL[k], aR[k], c, false)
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
                    Text("Left", fontSize = 8.5.sp, color = Color.White.copy(alpha = 0.56f))
                    Text("Center", fontSize = 8.5.sp, color = Color.White.copy(alpha = 0.72f))
                    Text("Right", fontSize = 8.5.sp, color = Color.White.copy(alpha = 0.56f))
                }
                // Log-positioned frequency labels on BOTH Left and Right edges (exact Stereo.png style!)
                androidx.compose.foundation.layout.BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val hDp = maxHeight
                    labelFreqs.forEach { f ->
                        val fracFromBottom = (ln(f / fMin) / logSpan).toFloat().coerceIn(0.03f, 0.96f)
                        val yOffset = hDp * (1f - fracFromBottom) - 6.dp
                        val lbl = if (f >= 1000.0) String.format(Locale.US, "%.0f K", f / 1000.0) else String.format(Locale.US, "%.0f", f)
                        Text(
                            text = lbl,
                            fontSize = 7.5.sp,
                            color = Color.White.copy(alpha = 0.56f),
                            modifier = Modifier.align(Alignment.TopStart).padding(start = 5.dp, top = yOffset.coerceAtLeast(14.dp))
                        )
                        Text(
                            text = lbl,
                            fontSize = 7.5.sp,
                            color = Color.White.copy(alpha = 0.56f),
                            modifier = Modifier.align(Alignment.TopEnd).padding(end = 5.dp, top = yOffset.coerceAtLeast(14.dp))
                        )
                    }
                }
                // Isolated zero-slop crosshair overlay (120/240 Hz drag without recomposing Nebula or 46 labels!)
                NebulaCrosshairOverlay(
                    isFullScreen = isFullScreen,
                    nyquist = nyquist,
                    fMin = fMin,
                    focusDb = focusDb,
                    accent = dynTheme.accent,
                    liveSnapshot = liveSnapshot
                )
            }

            // Collapsible Tune drawer in fullscreen (clean obsidian canvas when closed!)
            if (isFullScreen && showTune && hasRealtimeNeb) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            listOf(0 to "Freq", 1 to "Power", 2 to "Phase").forEach { (idx, lbl) ->
                                val active = colorMode == idx
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (active) dynTheme.accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.08f))
                                        .clickable { colorMode = idx }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(lbl, fontSize = 9.5.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, color = if (active) dynTheme.accent else QAudioColors.TextSecondary)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (autoScaleOn) dynTheme.accent.copy(alpha = 0.25f) else Color(0x33FFD84A))
                                    .clickable { autoScaleOn = !autoScaleOn }
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    if (autoScaleOn) "Auto" else "Abs dB",
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (autoScaleOn) dynTheme.accent else Color(0xFFFFD84A)
                                )
                            }
                            if (colorMode == 0) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (phaseWarn) Color(0x38FF2B46) else Color.White.copy(alpha = 0.08f))
                                        .clickable { phaseWarn = !phaseWarn }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        "Φ Alert",
                                        fontSize = 9.5.sp,
                                        fontWeight = if (phaseWarn) FontWeight.Bold else FontWeight.Normal,
                                        color = if (phaseWarn) Color(0xFFFF5C72) else QAudioColors.TextSecondary
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Smooth", fontSize = 9.sp, color = QAudioColors.TextSecondary)
                        Slider(
                            value = fadeAlpha,
                            onValueChange = { fadeAlpha = it },
                            valueRange = 8f..60f,
                            modifier = Modifier.weight(1f).height(22.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = dynTheme.accent,
                                activeTrackColor = dynTheme.accent
                            )
                        )
                        Text("Snappy", fontSize = 9.sp, color = QAudioColors.TextSecondary)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Hard Left", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                if (isFullScreen && hasRealtimeNeb) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Focus:", fontSize = 9.sp, color = QAudioColors.TextSecondary)
                        listOf(12f, 18f, 24f).forEach { db ->
                            val active = focusDb == db
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (active) dynTheme.accent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f))
                                    .clickable { focusDb = db }
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "±${db.toInt()} dB",
                                    fontSize = 9.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    color = if (active) dynTheme.accent else QAudioColors.TextSecondary
                                )
                            }
                        }
                    }
                } else {
                    val modeLbl = when (colorMode) {
                        1 -> "Power"
                        2 -> "Phase"
                        else -> "Freq"
                    }
                    val hint = if (isFullScreen) "Drag/tap to inspect" else "Tap to inspect"
                    Text("Focus ±${focusDb.toInt()} dB • $modeLbl • $hint", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                }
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
 * Isolated zero-slop crosshair overlay for Nebula.
 * Keeping touch state here means dragging at 120/240 Hz NEVER recomposes StereoNebulaCard,
 * its 46 frequency labels, or the 4096-pt starfield / mist pipeline!
 */
@Composable
private fun NebulaCrosshairOverlay(
    isFullScreen: Boolean,
    nyquist: Double,
    fMin: Double,
    focusDb: Float,
    accent: Color,
    liveSnapshot: LiveScopeSnapshot?
) {
    var inspectNorm by remember { mutableStateOf<Offset?>(null) }

    val gestureMod = if (isFullScreen) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.coerceAtLeast(1).toFloat()
                val h = size.height.coerceAtLeast(1).toFloat()
                val prev = inspectNorm
                val startNorm = Offset((down.position.x / w).coerceIn(0f, 1f), (down.position.y / h).coerceIn(0f, 1f))
                var moved = false
                var curNorm = startNorm
                inspectNorm = startNorm

                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        change.consume()
                        break
                    }
                    val nextNorm = Offset((change.position.x / w).coerceIn(0f, 1f), (change.position.y / h).coerceIn(0f, 1f))
                    if (abs(nextNorm.x - startNorm.x) > 0.018f || abs(nextNorm.y - startNorm.y) > 0.018f) {
                        moved = true
                    }
                    if (nextNorm != curNorm) {
                        curNorm = nextNorm
                        inspectNorm = nextNorm
                    }
                    change.consume()
                }

                // Tapping near an already-pinned crosshair without dragging dismisses it cleanly
                if (!moved && prev != null && abs(prev.x - startNorm.x) < 0.05f && abs(prev.y - startNorm.y) < 0.05f) {
                    inspectNorm = null
                }
            }
        }
    } else {
        Modifier.pointerInput(Unit) {
            detectTapGestures { offset ->
                val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                val prev = inspectNorm
                inspectNorm = if (prev != null && abs(prev.x - nx) < 0.05f && abs(prev.y - ny) < 0.05f) {
                    null
                } else {
                    Offset(nx, ny)
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().then(gestureMod)) {
        val iPos = inspectNorm
        if (iPos != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val ix = iPos.x * size.width
                val iy = iPos.y * size.height
                drawLine(Color.White.copy(alpha = 0.58f), Offset(ix, 0f), Offset(ix, size.height), strokeWidth = 1.2f)
                drawLine(Color.White.copy(alpha = 0.58f), Offset(0f, iy), Offset(size.width, iy), strokeWidth = 1.2f)
                drawCircle(Color.White, radius = 6f, center = Offset(ix, iy), style = Stroke(1.8f))
                drawCircle(accent, radius = 2.6f, center = Offset(ix, iy))
            }

            val liveNyq = if (liveSnapshot != null) (liveSnapshot.sampleRate * 0.5).coerceAtLeast(4000.0) else nyquist
            val liveSpan = ln(liveNyq / fMin).coerceAtLeast(1e-6)
            val iFreq = fMin * kotlin.math.exp(liveSpan * (1f - iPos.y).toDouble())
            val freqLbl = if (iFreq >= 1000.0) String.format(Locale.US, "%.2f kHz", iFreq / 1000.0) else String.format(Locale.US, "%.0f Hz", iFreq)
            val iPanDb = (iPos.x * 2f - 1f) * focusDb
            val panLbl = when {
                abs(iPanDb) < 0.25f -> "C 0.0 dB"
                iPanDb < 0f -> String.format(Locale.US, "L %.1f dB", abs(iPanDb))
                else -> String.format(Locale.US, "R %.1f dB", iPanDb)
            }
            var extraLvl = ""
            var isOutOfPhase = false
            if (liveSnapshot != null && liveSnapshot.binAmpL.size >= 32) {
                val hBins = liveSnapshot.binAmpL.size - 1
                val kIdx = ((iFreq / liveNyq) * hBins).roundToInt().coerceIn(1, hBins)
                val avgAmp = 0.5 * (liveSnapshot.binAmpL[kIdx] + liveSnapshot.binAmpR[kIdx])
                val lvlDb = if (avgAmp > 1e-6) 20.0 * log10(avgAmp) else -120.0
                val bCorr = if (kIdx < liveSnapshot.binCorr.size) liveSnapshot.binCorr[kIdx] else 1f
                isOutOfPhase = bCorr < -0.25f && lvlDb > -70.0
                extraLvl = String.format(Locale.US, " • %.0f dB • Φ%+.2f", lvlDb, bCorr)
            }
            val pillAlign = if (iPos.y < 0.22f) Alignment.BottomCenter else Alignment.TopCenter
            Row(
                modifier = Modifier
                    .align(pillAlign)
                    .padding(vertical = 22.dp, horizontal = 8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xE00A0F1D))
                    .clickable { inspectNorm = null }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "$freqLbl • $panLbl$extraLvl",
                    style = MonoReadoutStyle,
                    fontSize = 10.sp,
                    color = if (isOutOfPhase) QAudioColors.StatusDanger else Color.White
                )
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Clear crosshair",
                    tint = QAudioColors.TextSecondary,
                    modifier = Modifier.size(12.dp)
                )
            }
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
    // Goldilocks MiRA ramp: saturated crimson->amber->emerald->cyan->violet; white spark ONLY at >0.84 peaks!
    val glow = if (vividBoost) v.toDouble().pow(0.92).toFloat() else v.toDouble().pow(1.45).toFloat()
    val coreThresh = if (vividBoost) 0.84f else 0.72f
    val core = ((v - coreThresh) / (1f - coreThresh)).coerceIn(0f, 1f).let { it * it * (if (vividBoost) 0.65f else 0.75f) }

    val r = (bgR + (baseR - bgR) * glow) * (1f - core) + 255f * core
    val g = (bgG + (baseG - bgG) * glow) * (1f - core) + 255f * core
    val b = (bgB + (baseB - bgB) * glow) * (1f - core) + 255f * core
    return android.graphics.Color.rgb(
        r.toInt().coerceIn(0, 255),
        g.toInt().coerceIn(0, 255),
        b.toInt().coerceIn(0, 255)
    )
}

private fun nebulaPaletteColor(
    mode: Int,
    freqNorm: Float,
    energy: Float,
    corr: Float,
    phaseWarn: Boolean
): Int {
    return when (mode) {
        1 -> { // Power heatmap (Deep Indigo -> Magenta -> Orange -> Gold -> White-hot)
            val e = energy.coerceIn(0f, 1f)
            val r: Float
            val g: Float
            val b: Float
            when {
                e < 0.30f -> {
                    val k = e / 0.30f
                    r = 30f + 168f * k; g = 18f + 12f * k; b = 95f + 50f * k
                }
                e < 0.60f -> {
                    val k = (e - 0.30f) / 0.30f
                    r = 198f + 57f * k; g = 30f + 85f * k; b = 145f - 115f * k
                }
                e < 0.85f -> {
                    val k = (e - 0.60f) / 0.25f
                    r = 255f; g = 115f + 115f * k; b = 30f + 40f * k
                }
                else -> {
                    val k = (e - 0.85f) / 0.15f
                    r = 255f; g = 230f + 25f * k; b = 70f + 175f * k
                }
            }
            android.graphics.Color.rgb(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255))
        }
        2 -> { // Phase correlation (Teal Mono +1 -> Warm Gold Wide 0 -> Alarm Red Out-of-Phase -1)
            val c = corr.coerceIn(-1f, 1f)
            val r: Float
            val g: Float
            val b: Float
            if (c >= 0f) {
                r = 255f - 237f * c; g = 216f + 6f * c; b = 74f + 128f * c
            } else {
                val k = -c
                r = 255f; g = 216f - 178f * k; b = 74f - 12f * k
            }
            android.graphics.Color.rgb(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255))
        }
        else -> { // Frequency mode (FLUX:: Stereo.png rainbow + optional crimson out-of-phase alert!)
            val base = nebulaMiraHueRich(freqNorm)
            if (phaseWarn && corr < -0.25f && energy > 0.22f) {
                val w = ((-corr - 0.25f) / 0.75f).coerceIn(0f, 1f) * 0.72f
                val r = (android.graphics.Color.red(base) * (1f - w) + 255f * w).toInt().coerceIn(0, 255)
                val g = (android.graphics.Color.green(base) * (1f - w) + 26f * w).toInt().coerceIn(0, 255)
                val b = (android.graphics.Color.blue(base) * (1f - w) + 52f * w).toInt().coerceIn(0, 255)
                android.graphics.Color.rgb(r, g, b)
            } else {
                base
            }
        }
    }
}

/** Exact FLUX:: Stereo.png rainbow spectrum: Red -> Orange -> Yellow -> Green -> Cyan -> Blue -> Neon Magenta! */
private fun nebulaMiraHueRich(freqNorm: Float): Int {
    val f = freqNorm.coerceIn(0f, 1f)
    val r: Float
    val g: Float
    val b: Float
    when {
        f < 0.18f -> { // 20..70 Hz: Fiery crimson red
            val k = f / 0.18f
            r = 255f; g = 22f + 48f * k; b = 32f - 22f * k
        }
        f < 0.32f -> { // 70..170 Hz: Orange -> Warm Gold
            val k = (f - 0.18f) / 0.14f
            r = 255f; g = 70f + 165f * k; b = 10f + 8f * k
        }
        f < 0.45f -> { // 170..400 Hz: Sunny Yellow -> Lime
            val k = (f - 0.32f) / 0.13f
            r = 255f - 105f * k; g = 235f + 18f * k; b = 18f + 10f * k
        }
        f < 0.60f -> { // 400..1.2 kHz: Pure Vivid Green
            val k = (f - 0.45f) / 0.15f
            r = 150f - 135f * k; g = 253f - 18f * k; b = 28f + 82f * k
        }
        f < 0.74f -> { // 1.2..3.5 kHz: Turquoise -> Electric Cyan
            val k = (f - 0.60f) / 0.14f
            r = 15f + 5f * k; g = 235f - 25f * k; b = 110f + 145f * k
        }
        f < 0.87f -> { // 3.5..9 kHz: Sky Blue -> Electric Violet
            val k = (f - 0.74f) / 0.13f
            r = 20f + 145f * k; g = 210f - 125f * k; b = 255f
        }
        else -> { // 9..22 kHz: Vivid Neon Magenta (exact Stereo.png top tip!)
            val k = (f - 0.87f) / 0.13f
            r = 165f + 85f * k; g = 85f - 30f * k; b = 255f
        }
    }
    return android.graphics.Color.rgb(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255))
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
