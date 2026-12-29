package com.qaudio.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.exp
import kotlin.math.ln
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qaudio.audio.LiveScopeSnapshot
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.ui.theme.LocalDynamicLabTheme
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun BitDepthView(
    result: NativeAnalysisResult,
    playbackProgress: Float = 0f,
    isPlaying: Boolean = false,
    isFullScreen: Boolean = false,
    modifier: Modifier = Modifier
) {
    val dynTheme = LocalDynamicLabTheme.current
    val bitReveal = remember(result) { Animatable(0f) }
    LaunchedEffect(result) {
        bitReveal.snapTo(0f)
        bitReveal.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
    }

    val sliceCount = result.liveBitActivitySlices.size / 32
    val isLive = (isPlaying || playbackProgress > 0.001f) && sliceCount > 0
    val slicePosF = if (isLive) playbackProgress.coerceIn(0f, 1f) * (sliceCount - 1).coerceAtLeast(1) else 0f
    val slice0 = slicePosF.toInt().coerceIn(0, (sliceCount - 1).coerceAtLeast(0))
    val slice1 = (slice0 + 1).coerceAtMost((sliceCount - 1).coerceAtLeast(0))
    val sliceT = slicePosF - slice0
    val smoothedBits = remember(result) { FloatArray(32) }

    val cardMod = if (isFullScreen) modifier.fillMaxSize() else modifier.fillMaxWidth()

    Card(
        modifier = cardMod,
        shape = RoundedCornerShape(if (isFullScreen) 0.dp else 16.dp),
        border = if (isFullScreen) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
        colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            val chartMod = if (isFullScreen) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxWidth().height(260.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .glossaryTrigger("bit_activity"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when {
                        !result.isLosslessCodec -> "Decoder Float Activity (${result.decodedSampleFormat.ifBlank { "fltp" }} — lossy codec)"
                        isLive -> "LIVE PCM Bit-Activity (${result.effectiveBits}/${result.containerBits}-bit)"
                        else -> "PCM Bit-Activity (${result.effectiveBits}-bit active / ${result.containerBits}-bit container)"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = QAudioColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "?",
                    style = MaterialTheme.typography.labelSmall,
                    color = QAudioColors.TextSecondary,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
            if (!result.isLosslessCodec) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Lossy codecs (${result.friendlyCodecName}) do not have a fixed PCM bit depth. Bars below show decoded float output entropy, not source bit depth.",
                    style = MaterialTheme.typography.bodySmall,
                    color = QAudioColors.StatusWarning
                )
            }
            Spacer(modifier = Modifier.height(12.dp))

            val bits = result.containerBits.coerceIn(8, 32)
            Canvas(
                modifier = chartMod
                    .clip(RoundedCornerShape(10.dp))
                    .background(QAudioColors.ViewportBlack)
                    .padding(12.dp)
            ) {
                val barW = size.width / bits
                for (b in 0 until bits) {
                    val baseAct = result.bitActivity.getOrElse(b) { 0f }.coerceIn(0f, 1f) * bitReveal.value
                    val liveAct = if (isLive) {
                        val a0 = result.liveBitActivitySlices.getOrElse(slice0 * 32 + b) { baseAct }.coerceIn(0f, 1f)
                        val a1 = result.liveBitActivitySlices.getOrElse(slice1 * 32 + b) { a0 }.coerceIn(0f, 1f)
                        val target = a0 + (a1 - a0) * sliceT
                        val prev = smoothedBits[b]
                        val next = if (target >= prev) prev + (target - prev) * 0.65f else prev + (target - prev) * 0.28f
                        smoothedBits[b] = next
                        next
                    } else baseAct
                    if (isLive) {
                        val ghostH = (size.height * baseAct).coerceAtLeast(2f)
                        drawRect(
                            color = dynTheme.accent.copy(alpha = 0.22f),
                            topLeft = Offset(b * barW + 2f, size.height - ghostH),
                            size = Size((barW - 4f).coerceAtLeast(2f), ghostH)
                        )
                    }
                    val h = (size.height * liveAct).coerceAtLeast(3f)
                    val color = if (liveAct > 0.01f) dynTheme.accent else QAudioColors.StatusDanger.copy(alpha = 0.4f)
                    drawRect(
                        color = color,
                        topLeft = Offset(b * barW + 2f, size.height - h),
                        size = Size((barW - 4f).coerceAtLeast(2f), h)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("LSB (Bit 1)", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                Text(
                    text = when {
                        !result.isLosslessCodec -> "Float output (lossy)"
                        result.isFake24Bit -> "Zero-padded 16-bit detected"
                        else -> "Normal LSB entropy"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        !result.isLosslessCodec -> QAudioColors.StatusWarning
                        result.isFake24Bit -> QAudioColors.StatusDanger
                        else -> QAudioColors.LabTeal
                    }
                )
                Text("MSB (Bit $bits)", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
            }
        }
    }
}

@Composable
fun SpectrumRtaView(
    result: NativeAnalysisResult,
    dbFloor: Float = -120f,
    playbackProgress: Float = 0f,
    isPlaying: Boolean = false,
    isFullScreen: Boolean = false,
    liveSnapshot: LiveScopeSnapshot? = null,
    modifier: Modifier = Modifier
) {
    val dynTheme = LocalDynamicLabTheme.current
    var pinkTilt by remember { mutableStateOf(false) }
    var zoomedDb by remember { mutableStateOf(false) }
    val effFloor = if (zoomedDb) -96f else dbFloor
    val effCeil = if (zoomedDb) -12f else 0f
    val containerMod = if (isFullScreen) {
        modifier.fillMaxSize()
    } else {
        modifier
            .fillMaxWidth()
            .height(360.dp)
            .clip(RoundedCornerShape(12.dp))
    }

    var scrubFraction by remember(result) { mutableStateOf<Float?>(null) }
    val hasRealtimeRta = isPlaying && liveSnapshot != null && liveSnapshot.rtaDb.isNotEmpty()
    val hasLiveRta = hasRealtimeRta || ((isPlaying || playbackProgress > 0.001f) &&
        result.timeColumns > 0 && result.freqBins > 0 &&
        result.spectrogramDb.size >= result.timeColumns * result.freqBins)
    val livePosF = if (hasLiveRta) {
        playbackProgress.coerceIn(0f, 1f) * (result.timeColumns - 1).coerceAtLeast(1)
    } else 0f
    val liveCol0 = livePosF.toInt().coerceIn(0, (result.timeColumns - 1).coerceAtLeast(0))
    val liveCol1 = (liveCol0 + 1).coerceAtMost((result.timeColumns - 1).coerceAtLeast(0))
    val liveLerpT = livePosF - liveCol0

    Column(
        modifier = containerMod
            .background(Color.Black)
            .padding(8.dp)
    ) {
        // RTA header + interactive crosshair readout + Glossary trigger
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 36.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.glossaryTrigger("rta"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "RTA",
                    style = MaterialTheme.typography.labelMedium,
                    color = QAudioColors.TextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dynTheme.accent))
                    Text("Peak", fontSize = 10.sp, color = QAudioColors.TextSecondary)
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dynTheme.secondaryAccent.copy(alpha = 0.8f))
                    )
                    Text("Mean", fontSize = 10.sp, color = QAudioColors.TextSecondary)
                    if (hasLiveRta) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(Color.White))
                        Text("Live", fontSize = 10.sp, color = Color.White)
                    }
                }
                Text(
                    text = if (pinkTilt) "+3dB" else "Flat",
                    fontSize = 9.sp,
                    color = if (pinkTilt) dynTheme.accent else QAudioColors.TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (pinkTilt) dynTheme.accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f))
                        .clickable { pinkTilt = !pinkTilt }
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
                Text(
                    text = if (zoomedDb) "Zoom" else "Full",
                    fontSize = 9.sp,
                    color = if (zoomedDb) dynTheme.accent else QAudioColors.TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (zoomedDb) dynTheme.accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f))
                        .clickable { zoomedDb = !zoomedDb }
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
                Text("?", fontSize = 11.sp, color = QAudioColors.TextSecondary)
            }

            val frac = scrubFraction
            val maxF = result.maxFreqHz.coerceAtLeast(1000f)
            val fMin = 20f.coerceAtMost(maxF * 0.5f)
            val logRatio = ln((maxF / fMin).toDouble()).coerceAtLeast(1e-6)
            if (frac != null && result.peakSpectrumDb.isNotEmpty()) {
                val peak = result.peakSpectrumDb
                val mean = result.meanSpectrumDb
                val freqHz = (fMin * exp(logRatio * frac.toDouble())).toFloat().coerceIn(0f, maxF)
                val idx = ((freqHz / maxF) * (peak.size - 1)).roundToInt().coerceIn(0, peak.lastIndex)
                val freqKhz = freqHz / 1000f
                val pDb = peak[idx]
                val mDb = mean.getOrElse(idx) { dbFloor }
                val freqLabel = if (freqHz >= 1000f) String.format(Locale.US, "%.1fk", freqKhz) else String.format(Locale.US, "%.0fHz", freqHz)
                Text(
                    text = String.format(Locale.US, "%s P:%.0f M:%.0f", freqLabel, pDb, mDb),
                    style = MonoReadoutStyle,
                    fontSize = 9.5.sp,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            } else if (hasLiveRta) {
                val bins = result.freqBins
                val base0 = liveCol0 * bins
                val base1 = liveCol1 * bins
                var bestBin = 0
                var bestDb = dbFloor
                for (b in 0 until bins) {
                    val v = result.spectrogramDb[base0 + b] +
                        (result.spectrogramDb[base1 + b] - result.spectrogramDb[base0 + b]) * liveLerpT
                    if (v > bestDb) {
                        bestDb = v
                        bestBin = b
                    }
                }
                val liveKhz = ((bestBin.toFloat() / (bins - 1).coerceAtLeast(1)) * maxF) / 1000f
                val liveFreqLbl = if (liveKhz >= 1f) String.format(Locale.US, "%.1fk", liveKhz) else String.format(Locale.US, "%.0fHz", liveKhz * 1000f)
                Text(
                    text = String.format(Locale.US, "LIVE %s %.0fdB", liveFreqLbl, bestDb),
                    style = MonoReadoutStyle,
                    fontSize = 9.sp,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            } else {
                Text(
                    text = "Tap/drag to inspect",
                    fontSize = 10.sp,
                    color = QAudioColors.TextSecondary
                )
            }
        }

        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // dB Y-axis
            Column(
                modifier = Modifier
                    .width(36.dp)
                    .fillMaxHeight()
                    .padding(end = 4.dp),
                horizontalAlignment = Alignment.End
            ) {
                val steps = 6
                for (i in 0..steps) {
                    val v = effCeil - ((effCeil - effFloor) * i) / steps
                    Text(
                        text = "${v.roundToInt()}",
                        color = QAudioColors.TextSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    if (i < steps) Spacer(modifier = Modifier.weight(1f))
                }
            }

            // Cache full-track Peak/Mean normalized curves across the 240 log columns
            // so even FFT Size 32768 (16,385 bins!) renders at a locked 120 FPS on playback!
            val cachedStaticCurves = remember(result, effFloor, effCeil, pinkTilt) {
                val peak = result.peakSpectrumDb
                val mean = result.meanSpectrumDb
                val cols = 240
                val pNorms = FloatArray(cols + 1)
                val mNorms = FloatArray(cols + 1)
                if (peak.isNotEmpty()) {
                    val range = (effCeil - effFloor).coerceAtLeast(10f)
                    val maxF = result.maxFreqHz.coerceAtLeast(1000f)
                    val fMin = 20f.coerceAtMost(maxF * 0.5f)
                    val logRatio = ln((maxF / fMin).toDouble()).coerceAtLeast(1e-6)
                    fun tiltAt(freqHz: Float): Float = if (!pinkTilt) 0f else {
                        val oct = (ln((freqHz.coerceAtLeast(20f) / 1000f).toDouble()) / ln(2.0)).toFloat()
                        (oct * 3.0f).coerceIn(-12f, 15f)
                    }
                    fun sampleInterp(arr: FloatArray, freqHz: Float): Float {
                        val last = arr.lastIndex
                        if (last <= 0) return effFloor
                        val pos = ((freqHz / maxF) * last).coerceIn(0f, last.toFloat())
                        val i0 = pos.toInt().coerceIn(0, last)
                        val i1 = (i0 + 1).coerceAtMost(last)
                        return arr[i0] + (arr[i1] - arr[i0]) * (pos - i0)
                    }
                    fun sampleSlice(arr: FloatArray, loHz: Float, hiHz: Float): Float {
                        val last = arr.lastIndex
                        if (last <= 0) return effFloor
                        val f0 = (loHz / maxF) * last
                        val f1 = (hiHz / maxF) * last
                        return if (f1 - f0 <= 1.5f) {
                            sampleInterp(arr, (loHz + hiHz) * 0.5f)
                        } else {
                            val i0 = f0.toInt().coerceIn(0, last)
                            val i1 = f1.toInt().coerceIn(i0, last)
                            var best = effFloor
                            for (k in i0..i1) if (arr[k] > best) best = arr[k]
                            best
                        }
                    }
                    for (col in 0..cols) {
                        val t = col.toFloat() / cols
                        val tNext = ((col + 1).toFloat() / cols).coerceAtMost(1f)
                        val loHz = (fMin * exp(logRatio * t.toDouble())).toFloat()
                        val hiHz = (fMin * exp(logRatio * tNext.toDouble())).toFloat().coerceAtLeast(loHz)
                        val tilt = tiltAt((loHz + hiHz) * 0.5f)
                        pNorms[col] = ((sampleSlice(peak, loHz, hiHz) + tilt - effFloor) / range).coerceIn(0f, 1f)
                        mNorms[col] = ((sampleSlice(mean, loHz, hiHz) + tilt - effFloor) / range).coerceIn(0f, 1f)
                    }
                }
                pNorms to mNorms
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(QAudioColors.ViewportBlack)
                    .pointerInput(result) {
                        detectTapGestures { offset ->
                            if (size.width > 0) {
                                scrubFraction = (offset.x / size.width).coerceIn(0f, 1f)
                            }
                        }
                    }
                    .pointerInput(result) {
                        detectHorizontalDragGestures(
                            onDragEnd = {},
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                if (size.width > 0) {
                                    scrubFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                                }
                            }
                        )
                    }
            ) {
                val peak = result.peakSpectrumDb
                val mean = result.meanSpectrumDb
                if (peak.isEmpty()) return@Canvas

                val range = (effCeil - effFloor).coerceAtLeast(10f)
                val maxF = result.maxFreqHz.coerceAtLeast(1000f)
                val fMin = 20f.coerceAtMost(maxF * 0.5f)
                val logRatio = ln((maxF / fMin).toDouble()).coerceAtLeast(1e-6)
                val columns = 240
                fun tiltOffsetDb(freqHz: Float): Float = if (!pinkTilt) 0f else {
                    val oct = (ln((freqHz.coerceAtLeast(20f) / 1000f).toDouble()) / ln(2.0)).toFloat()
                    (oct * 3.0f).coerceIn(-12f, 15f)
                }

                val rainbowColors = listOf(
                    Color(0xFFE6192E), // sub-bass crimson
                    Color(0xFFFF6D00), // bass orange
                    Color(0xFFFFD600), // low-mid gold
                    Color(0xFF28E67A), // mid emerald
                    Color(0xFF1BD4FF), // upper-mid cyan
                    Color(0xFF8C6EFF)  // air violet
                )
                val rainbowFill = Brush.horizontalGradient(
                    colors = rainbowColors.map { it.copy(alpha = 0.72f) },
                    startX = 0f,
                    endX = size.width
                )
                val rainbowSoft = Brush.horizontalGradient(
                    colors = rainbowColors.map { it.copy(alpha = 0.24f) },
                    startX = 0f,
                    endX = size.width
                )
                val rainbowStroke = Brush.horizontalGradient(
                    colors = rainbowColors,
                    startX = 0f,
                    endX = size.width
                )

                // Dark midnight obsidian background + subtle gridlines
                drawRect(color = Color(0xFF03050B), size = size)
                for (i in 1 until 6) {
                    val y = size.height * (i / 6f)
                    drawLine(
                        color = Color.White.copy(alpha = 0.08f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f
                    )
                }
                listOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f, 20000f).forEach { f ->
                    if (f > fMin && f < maxF) {
                        val xf = (ln((f / fMin).toDouble()) / logRatio).toFloat() * size.width
                        drawLine(
                            color = Color.White.copy(alpha = 0.07f),
                            start = Offset(xf, 0f),
                            end = Offset(xf, size.height),
                            strokeWidth = 1f
                        )
                    }
                }

                val peakLine = Path()
                val peakFill = Path()
                val meanLine = Path()
                val meanFill = Path()
                peakFill.moveTo(0f, size.height)
                meanFill.moveTo(0f, size.height)

                val pNormArr = cachedStaticCurves.first
                val mNormArr = cachedStaticCurves.second
                for (col in 0..columns) {
                    val t = col.toFloat() / columns
                    val x = t * size.width
                    val py = size.height * (1f - pNormArr[col])
                    val my = size.height * (1f - mNormArr[col])
                    if (col == 0) {
                        peakLine.moveTo(x, py)
                        meanLine.moveTo(x, my)
                    } else {
                        peakLine.lineTo(x, py)
                        meanLine.lineTo(x, my)
                    }
                    peakFill.lineTo(x, py)
                    meanFill.lineTo(x, my)
                }
                peakFill.lineTo(size.width, size.height)
                peakFill.close()
                meanFill.lineTo(size.width, size.height)
                meanFill.close()

                if (hasLiveRta) {
                    // Subtle full-track Peak ghost + vivid LIVE dancing Rainbow analyzer!
                    drawPath(peakFill, brush = rainbowSoft)
                    drawPath(peakLine, color = Color.White.copy(alpha = 0.28f), style = Stroke(width = 1.6f))

                    val liveLine = Path()
                    val liveFill = Path()
                    liveFill.moveTo(0f, size.height)
                    if (hasRealtimeRta && liveSnapshot != null) {
                        val liveArr = liveSnapshot.rtaDb
                        val liveMaxF = (liveSnapshot.sampleRate * 0.5f).coerceAtLeast(1000f)
                        for (col in 0..columns) {
                            val t = col.toFloat() / columns
                            val tNext = ((col + 1).toFloat() / columns).coerceAtMost(1f)
                            val loHz = (fMin * exp(logRatio * t.toDouble())).toFloat()
                            val hiHz = (fMin * exp(logRatio * tNext.toDouble())).toFloat().coerceAtLeast(loHz)
                            val fPos0 = (loHz / liveMaxF) * (liveArr.lastIndex)
                            val fPos1 = (hiHz / liveMaxF) * (liveArr.lastIndex)
                            val rawDb = if (fPos1 - fPos0 <= 1.5f) {
                                val mp = ((fPos0 + fPos1) * 0.5f).coerceIn(0f, liveArr.lastIndex.toFloat())
                                val i0 = mp.toInt().coerceIn(0, liveArr.lastIndex)
                                val i1 = (i0 + 1).coerceAtMost(liveArr.lastIndex)
                                liveArr[i0] + (liveArr[i1] - liveArr[i0]) * (mp - i0)
                            } else {
                                val i0 = fPos0.toInt().coerceIn(0, liveArr.lastIndex)
                                val i1 = fPos1.toInt().coerceIn(i0, liveArr.lastIndex)
                                var mDb = -120f
                                for (k in i0..i1) if (liveArr[k] > mDb) mDb = liveArr[k]
                                mDb
                            }
                            val x = t * size.width
                            val lNorm = ((rawDb + tiltOffsetDb((loHz + hiHz) * 0.5f) - effFloor) / range).coerceIn(0f, 1f)
                            val ly = size.height * (1f - lNorm)
                            if (col == 0) liveLine.moveTo(x, ly) else liveLine.lineTo(x, ly)
                            liveFill.lineTo(x, ly)
                        }
                    } else {
                        val bins = result.freqBins
                        val base0 = liveCol0 * bins
                        val base1 = liveCol1 * bins
                        for (col in 0..columns) {
                            val t = col.toFloat() / columns
                            val tNext = ((col + 1).toFloat() / columns).coerceAtMost(1f)
                            val loHz = (fMin * exp(logRatio * t.toDouble())).toFloat()
                            val hiHz = (fMin * exp(logRatio * tNext.toDouble())).toFloat().coerceAtLeast(loHz)
                            val fPos0 = (loHz / maxF) * (bins - 1)
                            val fPos1 = (hiHz / maxF) * (bins - 1)
                            val bestDb = if (fPos1 - fPos0 <= 1.5f) {
                                val midPos = ((fPos0 + fPos1) * 0.5f).coerceIn(0f, (bins - 1).coerceAtLeast(0).toFloat())
                                val b0 = midPos.toInt().coerceIn(0, (bins - 1).coerceAtLeast(0))
                                val b1 = (b0 + 1).coerceAtMost((bins - 1).coerceAtLeast(0))
                                val bf = midPos - b0
                                val v0 = result.spectrogramDb[base0 + b0] +
                                    (result.spectrogramDb[base1 + b0] - result.spectrogramDb[base0 + b0]) * liveLerpT
                                val v1 = result.spectrogramDb[base0 + b1] +
                                    (result.spectrogramDb[base1 + b1] - result.spectrogramDb[base0 + b1]) * liveLerpT
                                v0 + (v1 - v0) * bf
                            } else {
                                val i0 = fPos0.toInt().coerceIn(0, bins - 1)
                                val i1 = fPos1.toInt().coerceIn(i0, bins - 1)
                                var mDb = dbFloor
                                for (b in i0..i1) {
                                    val v = result.spectrogramDb[base0 + b] +
                                        (result.spectrogramDb[base1 + b] - result.spectrogramDb[base0 + b]) * liveLerpT
                                    if (v > mDb) mDb = v
                                }
                                mDb
                            }
                            val x = t * size.width
                            val lNorm = ((bestDb + tiltOffsetDb((loHz + hiHz) * 0.5f) - effFloor) / range).coerceIn(0f, 1f)
                            val ly = size.height * (1f - lNorm)
                            if (col == 0) liveLine.moveTo(x, ly) else liveLine.lineTo(x, ly)
                            liveFill.lineTo(x, ly)
                        }
                    }
                    liveFill.lineTo(size.width, size.height)
                    liveFill.close()
                    drawPath(liveFill, brush = rainbowFill)
                    drawPath(
                        liveLine,
                        color = Color.White.copy(alpha = 0.90f),
                        style = Stroke(width = 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                } else {
                    // Static gorgeous MiRA rainbow spectrum (Peak soft halo + Mean vivid core!)
                    drawPath(peakFill, brush = rainbowSoft)
                    drawPath(meanFill, brush = rainbowFill)
                    drawPath(peakLine, brush = rainbowStroke, style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(meanLine, color = Color.White.copy(alpha = 0.65f), style = Stroke(width = 1.4f))
                }

                // Soft dark fade right along bottom floor for depth
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xCC03050B)),
                        startY = size.height * 0.72f,
                        endY = size.height
                    ),
                    size = size
                )

                scrubFraction?.let { frac ->
                    val x = frac * size.width
                    val freqHz = (fMin * exp(logRatio * frac.toDouble())).toFloat().coerceIn(0f, maxF)
                    val idx = ((freqHz / maxF) * (peak.size - 1)).roundToInt().coerceIn(0, peak.lastIndex)
                    val pNorm = ((peak[idx] - dbFloor) / range).coerceIn(0f, 1f)
                    val mNorm = ((mean.getOrElse(idx) { dbFloor } - dbFloor) / range).coerceIn(0f, 1f)
                    val py = size.height * (1f - pNorm)
                    val my = size.height * (1f - mNorm)
                    drawLine(
                        color = Color.White.copy(alpha = 0.65f),
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1.5f
                    )
                    drawCircle(color = Color.White, radius = 5f, center = Offset(x, py))
                    drawCircle(color = Color(0xFFFFD600), radius = 4f, center = Offset(x, my))
                }
            }
        }

        // True log-positioned Frequency X-axis ticks aligned straight under gridlines!
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .padding(start = 36.dp, top = 4.dp, bottom = 2.dp)
        ) {
            val maxF = result.maxFreqHz.coerceAtLeast(1000f)
            val fMin = 20f.coerceAtMost(maxF * 0.5f)
            val logRatio = ln((maxF / fMin).toDouble()).coerceAtLeast(1e-6)
            val tickPairs = listOf(
                20f to "20",
                100f to "100",
                500f to "500",
                2000f to "2k",
                10000f to "10k",
                maxF to String.format(Locale.US, "%.0fk", maxF / 1000f)
            )
            val wDp = maxWidth
            tickPairs.forEach { (freq, lbl) ->
                val frac = (ln((freq.coerceIn(fMin, maxF) / fMin).toDouble()) / logRatio).toFloat().coerceIn(0f, 1f)
                val xOff = (wDp * frac - 10.dp).coerceIn(0.dp, (wDp - 24.dp).coerceAtLeast(0.dp))
                Text(
                    text = lbl,
                    color = QAudioColors.TextSecondary,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(start = xOff)
                )
            }
        }
    }
}

@Composable
fun MetadataPanel(
    result: NativeAnalysisResult,
    modifier: Modifier = Modifier
) {
    val dynTheme = LocalDynamicLabTheme.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
            colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Technical Stream Metadata",
                    style = MaterialTheme.typography.titleSmall,
                    color = QAudioColors.TextPrimary
                )
                MetaRow("Codec", result.friendlyCodecName, "codec")
                MetaRow("Stream / Container", "${result.codecName.uppercase(Locale.US)} / ${formatContainer(result.containerFormat)}", "codec")
                MetaRow("Decoded Format", result.decodedSampleFormat.ifBlank { "unknown" }, "decoded_format")
                MetaRow(
                    "Sample Rate / Nyquist",
                    String.format(
                        Locale.US,
                        "%d Hz / %.1f kHz",
                        result.sampleRate,
                        (result.sampleRate / 2f) / 1000f
                    ),
                    "sample_rate"
                )
                MetaRow(
                    "Bit Depth",
                    if (result.isLosslessCodec) "${result.containerBits}-bit (eff ${result.effectiveBits}-bit)"
                    else "— (lossy)",
                    "true_bits"
                )
                MetaRow("Channels", if (result.channels == 2) "2 (Stereo)" else "${result.channels}", "correlation")
                MetaRow("Duration", formatDuration(result.durationSeconds), "total_samples")
                MetaRow("File Size", formatFileSizeCompact(result.fileSizeBytes), "bitrate_size")
                MetaRow("Total Samples", formatSampleCount(result.totalSamples), "total_samples")
                MetaRow("Bitrate", if (result.bitRate > 0) "${result.bitRate / 1000} kbps" else "VBR / Lossless", "bitrate_size")
                MetaRow("Encoder Tag", result.encoderTag.ifBlank { "None" }, "encoder_tag")
                if (result.flacMd5Status > 0) {
                    val md5Text = when (result.flacMd5Status) {
                        1 -> "MATCH ✓"
                        2 -> "MISMATCH!"
                        else -> "No MD5 tag"
                    }
                    MetaRow("FLAC Integrity (MD5)", md5Text, "flac_md5")
                }
                if (result.hasExtendedStats) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Silence & Gaps (−60 dBFS)",
                        style = MaterialTheme.typography.labelMedium,
                        color = dynTheme.accent,
                        modifier = Modifier.glossaryTrigger("silence_gaps")
                    )
                    MetaRow("Leading Silence", String.format(Locale.US, "%.2f s", result.leadingSilenceSec), "silence_gaps")
                    MetaRow("Trailing Silence", String.format(Locale.US, "%.2f s", result.trailingSilenceSec), "silence_gaps")
                    val gapText = if (result.internalGapCount > 0) {
                        val at = if (result.longestGapStartSec >= 0.0) {
                            " @ ${formatPreciseTime(result.longestGapStartSec)}"
                        } else ""
                        String.format(Locale.US, "%d (max %.2f s%s)", result.internalGapCount, result.longestGapSec, at)
                    } else {
                        "None"
                    }
                    MetaRow("Internal Gaps (≥ 0.5 s)", gapText, "silence_gaps")
                }
            }
        }

        val tags = result.embeddedTags
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
            colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Embedded File Tags (${tags.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = QAudioColors.TextPrimary
                )
                if (tags.isEmpty()) {
                    Text(
                        text = "No embedded container or stream metadata tags found.",
                        style = MaterialTheme.typography.bodySmall,
                        color = QAudioColors.TextSecondary
                    )
                } else {
                    tags.forEach { (key, value) ->
                        val isLyrics = key.equals("LYRICS", ignoreCase = true)
                        var expanded by remember(result, key) { mutableStateOf(false) }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (isLyrics) Modifier.clickable { expanded = !expanded } else Modifier)
                                .padding(vertical = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = key.uppercase(Locale.US),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = dynTheme.secondaryAccent
                                )
                                if (isLyrics) {
                                    Text(
                                        text = if (expanded) "Collapse" else "Show all",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = dynTheme.accent
                                    )
                                }
                            }
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodySmall,
                                color = QAudioColors.TextPrimary,
                                maxLines = if (isLyrics && !expanded) 4 else Int.MAX_VALUE,
                                overflow = if (isLyrics && !expanded) TextOverflow.Ellipsis else TextOverflow.Clip
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatContainer(raw: String): String {
    val clean = raw.trim().lowercase(Locale.US)
    return when {
        "m4a" in clean || "mp4" in clean -> "M4A / MP4"
        else -> clean.substringBefore(',').uppercase(Locale.US)
    }
}

private fun formatDuration(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val mins = total / 60
    val secs = total % 60
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

internal fun formatFileSizeCompact(bytes: Long): String {
    if (bytes <= 0L) return "Unknown"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
}

private fun formatSampleCount(samples: Long): String {
    if (samples <= 0L) return "0"
    return when {
        samples >= 1_000_000L -> String.format(Locale.US, "%.1fM", samples / 1_000_000.0)
        samples >= 1_000L -> String.format(Locale.US, "%.1fK", samples / 1_000.0)
        else -> "$samples"
    }
}

@Composable
private fun MetaRow(label: String, value: String, glossaryKey: String? = null) {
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

@Composable
fun FrequencyBandSummaryCard(
    result: NativeAnalysisResult,
    playbackProgress: Float = 0f,
    isPlaying: Boolean = false,
    dbFloor: Float = -120f,
    modifier: Modifier = Modifier
) {
    if (!result.hasExtendedStats) return
    val dynTheme = LocalDynamicLabTheme.current
    val liveActive = isPlaying || playbackProgress > 0.001f
    val bandTimeline = remember(result, dbFloor) {
        if (result.liveBandEnergyTimeline.size >= 4) {
            result.liveBandEnergyTimeline to (result.liveBandEnergyTimeline.size / 4)
        } else {
            computeBandEnergyTimeline(result, dbFloor)?.let { it to result.timeColumns }
        }
    }
    val smoothedLive = remember(result) { floatArrayOf(-120f, -120f, -120f, -120f) }
    val liveDb = remember(bandTimeline, playbackProgress, liveActive) {
        if (!liveActive || bandTimeline == null || bandTimeline.second <= 0) null
        else lookupLiveBandEnergy(bandTimeline.first, bandTimeline.second, playbackProgress).also { raw ->
            for (i in 0 until 4) {
                val prev = smoothedLive[i]
                val target = raw[i]
                val next = if (prev <= -119f) target
                else if (target >= prev) prev + (target - prev) * 0.55f
                else prev + (target - prev) * 0.22f
                smoothedLive[i] = next
                raw[i] = next
            }
        }
    }

    val bands = listOf(
        Triple("Subsonic", "<30 Hz", result.bandSubsonicDb),
        Triple("Bass", "30–250 Hz", result.bandBassDb),
        Triple("Mid", "250–4k Hz", result.bandMidDb),
        Triple("Treble", ">4k Hz", result.bandTrebleDb)
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (isPlaying) dynTheme.accent.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.08f)
        ),
        colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glossaryTrigger("band_energy")
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Relative Band Energy",
                        style = MaterialTheme.typography.labelMedium,
                        color = QAudioColors.TextPrimary
                    )
                    if (liveActive) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(dynTheme.accent.copy(alpha = 0.18f))
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "LIVE",
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = dynTheme.accent
                            )
                        }
                    }
                }
                Text(
                    text = if (liveActive) "bar live · tick avg ?" else "share of total dB ?",
                    style = MaterialTheme.typography.labelSmall,
                    color = QAudioColors.TextSecondary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                bands.forEachIndexed { idx, (label, range, avgDb) ->
                    val displayDb = if (liveDb != null) liveDb[idx] else avgDb
                    val barFrac = ((displayDb + 40f) / 40f).coerceIn(0.03f, 1f)
                    val avgFrac = ((avgDb + 40f) / 40f).coerceIn(0.03f, 1f)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                        Text(
                            text = formatBandDb(displayDb, decimals = 1),
                            style = MonoReadoutStyle,
                            fontSize = 11.sp,
                            color = if (liveDb != null && displayDb > avgDb + 1.5f) dynTheme.accent else QAudioColors.TextPrimary
                        )
                        androidx.compose.foundation.Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(QAudioColors.ViewportBlack)
                        ) {
                            drawRect(
                                color = if (liveDb != null) dynTheme.accent else dynTheme.accent.copy(alpha = 0.9f),
                                size = androidx.compose.ui.geometry.Size(size.width * barFrac, size.height)
                            )
                            if (liveDb != null) {
                                val tickX = (size.width * avgFrac).coerceIn(1f, size.width - 1f)
                                drawLine(
                                    color = Color.White.copy(alpha = 0.88f),
                                    start = androidx.compose.ui.geometry.Offset(tickX, 0f),
                                    end = androidx.compose.ui.geometry.Offset(tickX, size.height),
                                    strokeWidth = 2.5f
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(range, fontSize = 9.sp, color = QAudioColors.TextSecondary)
                            if (liveDb != null && avgDb > -119f) {
                                Text(
                                    text = String.format(Locale.US, "avg %.0f", avgDb),
                                    fontSize = 8.5.sp,
                                    color = QAudioColors.TextSecondary.copy(alpha = 0.72f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
