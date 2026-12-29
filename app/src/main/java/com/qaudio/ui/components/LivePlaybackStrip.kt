package com.qaudio.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.ui.theme.LocalDynamicLabTheme
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Formats a relative band dB value without ugly negative zero ("-0.0" -> "0.0").
 */
fun formatBandDb(db: Float, decimals: Int = 1): String {
    if (db <= -119f) return "—"
    val clean = if (abs(db) < if (decimals == 0) 0.5f else 0.05f) 0f else db
    return if (decimals == 0) {
        String.format(Locale.US, "%.0f", clean)
    } else {
        String.format(Locale.US, "%.1f dB", clean)
    }
}

/**
 * Precomputes relative 4-band energy share (dB) for every spectrogram column as fallback
 * when a result doesn't include C++ BW4 liveBandEnergyTimeline.
 */
fun computeBandEnergyTimeline(
    result: NativeAnalysisResult,
    dbFloor: Float
): FloatArray? {
    val cols = result.timeColumns
    val bins = result.freqBins
    val data = result.spectrogramDb
    if (cols <= 0 || bins <= 0 || data.size < cols * bins || result.maxFreqHz <= 0f) return null

    val denom = (bins - 1).coerceAtLeast(1).toFloat()
    val bSubEnd = ((30f / result.maxFreqHz) * denom).toInt().coerceIn(0, bins)
    val bBassEnd = ((250f / result.maxFreqHz) * denom).toInt().coerceIn(bSubEnd, bins)
    val bMidEnd = ((4000f / result.maxFreqHz) * denom).toInt().coerceIn(bBassEnd, bins)

    val out = FloatArray(cols * 4)
    val threshDb = dbFloor + 0.5f

    for (c in 0 until cols) {
        val base = c * bins
        var pSub = 0.0
        var pBass = 0.0
        var pMid = 0.0
        var pTreb = 0.0
        for (b in 0 until bSubEnd) {
            val db = data[base + b]
            if (db > threshDb) pSub += 10.0.pow(db.toDouble() / 10.0)
        }
        for (b in bSubEnd until bBassEnd) {
            val db = data[base + b]
            if (db > threshDb) pBass += 10.0.pow(db.toDouble() / 10.0)
        }
        for (b in bBassEnd until bMidEnd) {
            val db = data[base + b]
            if (db > threshDb) pMid += 10.0.pow(db.toDouble() / 10.0)
        }
        for (b in bMidEnd until bins) {
            val db = data[base + b]
            if (db > threshDb) pTreb += 10.0.pow(db.toDouble() / 10.0)
        }
        val total = pSub + pBass + pMid + pTreb
        val oBase = c * 4
        if (total <= 1e-18) {
            out[oBase] = -120f
            out[oBase + 1] = -120f
            out[oBase + 2] = -120f
            out[oBase + 3] = -120f
        } else {
            out[oBase] = if (pSub / total <= 1e-12) -120f else (10.0 * log10(pSub / total)).toFloat().coerceIn(-120f, 0f)
            out[oBase + 1] = if (pBass / total <= 1e-12) -120f else (10.0 * log10(pBass / total)).toFloat().coerceIn(-120f, 0f)
            out[oBase + 2] = if (pMid / total <= 1e-12) -120f else (10.0 * log10(pMid / total)).toFloat().coerceIn(-120f, 0f)
            out[oBase + 3] = if (pTreb / total <= 1e-12) -120f else (10.0 * log10(pTreb / total)).toFloat().coerceIn(-120f, 0f)
        }
    }
    return out
}

/**
 * O(1) interpolated lookup into a precomputed BandEnergyTimeline.
 */
fun lookupLiveBandEnergy(
    timeline: FloatArray,
    timeColumns: Int,
    progress: Float
): FloatArray {
    val posF = progress.coerceIn(0f, 1f) * (timeColumns - 1).coerceAtLeast(1)
    val c0 = posF.toInt().coerceIn(0, timeColumns - 1)
    val c1 = (c0 + 1).coerceAtMost(timeColumns - 1)
    val t = posF - c0
    val b0 = c0 * 4
    val b1 = c1 * 4
    return FloatArray(4) { i ->
        timeline[b0 + i] + (timeline[b1 + i] - timeline[b0 + i]) * t
    }
}

/**
 * Computes live relative 4-band energy (dB share of total frame power)
 * matching FrequencyBandSummaryCard: Sub (<30 Hz), Bass (30–250 Hz),
 * Mid (250–4k Hz), Treble (>4k Hz).
 */
fun computeLiveBandEnergy(
    result: NativeAnalysisResult,
    progress: Float,
    dbFloor: Float
): FloatArray? {
    val tl = computeBandEnergyTimeline(result, dbFloor) ?: return null
    return lookupLiveBandEnergy(tl, result.timeColumns, progress)
}

private data class LiveFrameStats(
    val peakFreqKhz: Float,
    val peakDb: Float,
    val activeCeilingKhz: Float,
    val ultrasonicPeakDb: Float,
    val bandsNorm: FloatArray,
    val ultrasonicBandMask: BooleanArray
)

private fun computeLiveFrameStats(
    result: NativeAnalysisResult,
    progress: Float,
    dbFloor: Float,
    bandCount: Int = 20
): LiveFrameStats? {
    val cols = result.timeColumns
    val bins = result.freqBins
    val data = result.spectrogramDb
    if (cols <= 0 || bins <= 0 || data.size < cols * bins) return null

    val posF = progress.coerceIn(0f, 1f) * (cols - 1).coerceAtLeast(1)
    val col0 = posF.toInt().coerceIn(0, cols - 1)
    val col1 = (col0 + 1).coerceAtMost(cols - 1)
    val lerpT = posF - col0
    val base0 = col0 * bins
    val base1 = col1 * bins
    val range = (0f - dbFloor).coerceAtLeast(10f)
    val activeThreshold = (dbFloor + 20f).coerceAtMost(-62f)

    var peakBin = 0
    var peakDb = dbFloor
    var highestActiveBin = 0
    var ultraPeak = dbFloor

    val bands = FloatArray(bandCount)
    val ultraMask = BooleanArray(bandCount)
    val maxF = result.maxFreqHz.coerceAtLeast(1000f)
    val fMin = 20f.coerceAtMost(maxF * 0.5f)
    val logRatio = ln((maxF / fMin).toDouble()).coerceAtLeast(1e-6)
    val binDenom = (bins - 1).coerceAtLeast(1).toFloat()

    // Log-spaced frequency bins so Sub/Bass/Mid/Treb align musically & visually with the readout row
    for (i in 0 until bandCount) {
        val loHz = if (i == 0) 0f else (fMin * exp(logRatio * (i.toDouble() / bandCount))).toFloat()
        val hiHz = (fMin * exp(logRatio * ((i + 1).toDouble() / bandCount))).toFloat()
        val bStart = ((loHz / maxF) * binDenom).toInt().coerceIn(0, bins - 1)
        val bEnd = ((hiHz / maxF) * binDenom).toInt().coerceIn(bStart, bins - 1)
        var maxNorm = 0f
        var hasUltra = false
        for (b in bStart..bEnd) {
            val db = data[base0 + b] + (data[base1 + b] - data[base0 + b]) * lerpT
            val norm = ((db - dbFloor) / range).coerceIn(0f, 1f)
            if (norm > maxNorm) maxNorm = norm
            val fHz = (b.toFloat() / binDenom) * maxF
            if (fHz >= 20000f) hasUltra = true
        }
        bands[i] = maxNorm
        ultraMask[i] = hasUltra
    }

    for (b in 0 until bins) {
        val db = data[base0 + b] + (data[base1 + b] - data[base0 + b]) * lerpT
        val fHz = (b.toFloat() / binDenom) * maxF
        if (db > peakDb) {
            peakDb = db
            peakBin = b
        }
        if (db > activeThreshold) {
            highestActiveBin = b
        }
        if (fHz >= 20000f && db > ultraPeak) {
            ultraPeak = db
        }
    }

    val peakFreqKhz = ((peakBin.toFloat() / (bins - 1).coerceAtLeast(1)) * result.maxFreqHz) / 1000f
    val ceilingKhz = ((highestActiveBin.toFloat() / (bins - 1).coerceAtLeast(1)) * result.maxFreqHz) / 1000f

    return LiveFrameStats(
        peakFreqKhz = peakFreqKhz,
        peakDb = peakDb,
        activeCeilingKhz = ceilingKhz,
        ultrasonicPeakDb = ultraPeak,
        bandsNorm = bands,
        ultrasonicBandMask = ultraMask
    )
}

@Composable
fun LivePlaybackStrip(
    result: NativeAnalysisResult,
    isPlaying: Boolean,
    playbackProgress: Float,
    dbFloor: Float,
    compact: Boolean = false,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit = {},
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val visible = isPlaying || playbackProgress > 0.001f
    val dynTheme = LocalDynamicLabTheme.current
    var dragFraction by remember(result) { mutableStateOf<Float?>(null) }
    val smoothedBands = remember(result) { FloatArray(20) }
    val bandTimeline = remember(result, dbFloor) {
        when {
            result.liveBandEnergyTimeline.size >= 4 ->
                result.liveBandEnergyTimeline to (result.liveBandEnergyTimeline.size / 4)
            result.hasExtendedStats ->
                computeBandEnergyTimeline(result, dbFloor)?.let { it to result.timeColumns }
            else -> null
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        val activeProgress = (dragFraction ?: playbackProgress).coerceIn(0f, 1f)
        val totalSec = result.durationSeconds.coerceAtLeast(0.0)
        val curSec = (totalSec * activeProgress).roundToInt()
        val remSec = (totalSec - curSec).roundToInt().coerceAtLeast(0)
        val stats = remember(result, activeProgress, dbFloor) {
            computeLiveFrameStats(result, activeProgress, dbFloor)?.also { raw ->
                for (i in raw.bandsNorm.indices) {
                    val prev = smoothedBands[i]
                    val target = raw.bandsNorm[i]
                    val next = if (target >= prev) {
                        prev + (target - prev) * 0.72f
                    } else {
                        prev + (target - prev) * 0.26f
                    }
                    smoothedBands[i] = next
                    raw.bandsNorm[i] = next
                }
            }
        }

        val timeText = String.format(
            Locale.US,
            "%d:%02d / %d:%02d (-%d:%02d)",
            curSec / 60, curSec % 60,
            totalSec.roundToInt() / 60, totalSec.roundToInt() % 60,
            remSec / 60, remSec % 60
        )
        val telemetryText = if (stats != null) {
            buildString {
                append(String.format(Locale.US, "Peak %.1fkHz (%.0fdB) • BW %.1fkHz", stats.peakFreqKhz, stats.peakDb, stats.activeCeilingKhz))
                if (result.maxFreqHz > 21000f) {
                    append(String.format(Locale.US, " • >20k %.0fdB", stats.ultrasonicPeakDb))
                }
            }
        } else ""

        if (compact) {
            // Compact Fullscreen top telemetry strip (preserves maximum graph canvas area)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.88f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = timeText,
                        style = MonoReadoutStyle,
                        fontSize = 10.sp,
                        color = dynTheme.accent
                    )
                    Text(
                        text = telemetryText,
                        style = MonoReadoutStyle,
                        fontSize = 10.sp,
                        color = QAudioColors.TextSecondary,
                        maxLines = 1
                    )
                }
                if (stats != null) {
                    MiniLiveSpectrumBars(
                        bands = stats.bandsNorm,
                        ultrasonicMask = stats.ultrasonicBandMask,
                        maxFreqHz = result.maxFreqHz,
                        accent = dynTheme.accent,
                        secondaryAccent = dynTheme.secondaryAccent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                    )
                }
            }
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
                colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onTogglePlayPause,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = dynTheme.accent
                            )
                        }
                        IconButton(
                            onClick = onStop,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = "Stop Playback",
                                tint = QAudioColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Slider(
                            value = activeProgress,
                            onValueChange = { dragFraction = it.coerceIn(0f, 1f) },
                            onValueChangeFinished = {
                                dragFraction?.let(onSeekFraction)
                                dragFraction = null
                            },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = dynTheme.accent,
                                activeTrackColor = dynTheme.accent,
                                inactiveTrackColor = QAudioColors.TextSecondary.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(24.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = timeText,
                            style = MonoReadoutStyle,
                            fontSize = 10.sp,
                            color = dynTheme.accent
                        )
                        Text(
                            text = telemetryText,
                            style = MonoReadoutStyle,
                            fontSize = 10.sp,
                            color = QAudioColors.TextSecondary,
                            maxLines = 1
                        )
                    }

                    if (stats != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(QAudioColors.ViewportBlack.copy(alpha = 0.72f))
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            MiniLiveSpectrumBars(
                                bands = stats.bandsNorm,
                                ultrasonicMask = stats.ultrasonicBandMask,
                                maxFreqHz = result.maxFreqHz,
                                accent = dynTheme.accent,
                                secondaryAccent = dynTheme.secondaryAccent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(20.dp)
                            )
                        }
                        if (bandTimeline != null && bandTimeline.second > 0) {
                            val liveBands = remember(bandTimeline, activeProgress) {
                                lookupLiveBandEnergy(bandTimeline.first, bandTimeline.second, activeProgress)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                listOf(
                                    "Sub" to liveBands[0],
                                    "Bass" to liveBands[1],
                                    "Mid" to liveBands[2],
                                    "Treb" to liveBands[3]
                                ).forEach { (lbl, db) ->
                                    Text(
                                        text = if (db <= -119f) "$lbl —" else "$lbl ${formatBandDb(db, decimals = 0)}",
                                        style = MonoReadoutStyle,
                                        fontSize = 9.5.sp,
                                        color = if (db >= -6f) dynTheme.accent else QAudioColors.TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniLiveSpectrumBars(
    bands: FloatArray,
    ultrasonicMask: BooleanArray,
    maxFreqHz: Float,
    accent: Color,
    secondaryAccent: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val count = bands.size.coerceAtLeast(1)
        val slotW = size.width / count
        val barW = (slotW * 0.72f).coerceAtLeast(2f)
        val gapX = (slotW - barW) * 0.5f

        // Subtle vertical band dividers at 30 Hz, 250 Hz, and 4 kHz (log-spaced)
        val maxF = maxFreqHz.coerceAtLeast(1000f)
        val fMin = 20f.coerceAtMost(maxF * 0.5f)
        val logDenom = ln((maxF / fMin).toDouble()).coerceAtLeast(1e-6)
        listOf(30f, 250f, 4000f).forEach { cutHz ->
            if (cutHz > fMin && cutHz < maxF) {
                val frac = (ln((cutHz / fMin).toDouble()) / logDenom).toFloat().coerceIn(0f, 1f)
                val x = frac * size.width
                drawLine(
                    color = Color.White.copy(alpha = 0.20f),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 1f
                )
            }
        }

        for (i in 0 until count) {
            val v = bands[i].coerceIn(0f, 1f)
            val h = (size.height * v).coerceAtLeast(2f)
            val color = if (ultrasonicMask.getOrElse(i) { false }) {
                secondaryAccent.copy(alpha = 0.92f)
            } else {
                accent.copy(alpha = 0.90f)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(i * slotW + gapX, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(2f, 2f)
            )
        }
    }
}
