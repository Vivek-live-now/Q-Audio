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
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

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
    val cols = result.timeColumns
    val bins = result.freqBins
    val data = result.spectrogramDb
    if (cols <= 0 || bins <= 0 || data.size < cols * bins || result.maxFreqHz <= 0f) return null

    val posF = progress.coerceIn(0f, 1f) * (cols - 1).coerceAtLeast(1)
    val col0 = posF.toInt().coerceIn(0, cols - 1)
    val col1 = (col0 + 1).coerceAtMost(cols - 1)
    val lerpT = posF - col0
    val base0 = col0 * bins
    val base1 = col1 * bins
    val denom = (bins - 1).coerceAtLeast(1).toFloat()

    val bandPow = DoubleArray(4)
    for (b in 0 until bins) {
        val db = (data[base0 + b] + (data[base1 + b] - data[base0 + b]) * lerpT).coerceAtLeast(dbFloor)
        val linPow = if (db <= dbFloor + 0.5f) 0.0 else 10.0.pow(db.toDouble() / 10.0)
        val fHz = (b.toFloat() / denom) * result.maxFreqHz
        val idx = when {
            fHz < 30f -> 0
            fHz < 250f -> 1
            fHz < 4000f -> 2
            else -> 3
        }
        bandPow[idx] += linPow
    }

    val total = bandPow[0] + bandPow[1] + bandPow[2] + bandPow[3]
    if (total <= 1e-18) {
        return floatArrayOf(-120f, -120f, -120f, -120f)
    }
    return FloatArray(4) { i ->
        val ratio = bandPow[i] / total
        if (ratio <= 1e-12) -120f else (10.0 * log10(ratio)).toFloat().coerceIn(-120f, 0f)
    }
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

    for (b in 0 until bins) {
        val db = data[base0 + b] + (data[base1 + b] - data[base0 + b]) * lerpT
        val fHz = (b.toFloat() / (bins - 1).coerceAtLeast(1)) * result.maxFreqHz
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
        val bandIdx = ((b * bandCount) / bins).coerceIn(0, bandCount - 1)
        val norm = ((db - dbFloor) / range).coerceIn(0f, 1f)
        if (norm > bands[bandIdx]) bands[bandIdx] = norm
        if (fHz >= 20000f) ultraMask[bandIdx] = true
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
                                accent = dynTheme.accent,
                                secondaryAccent = dynTheme.secondaryAccent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(20.dp)
                            )
                        }
                        if (result.hasExtendedStats) {
                            val liveBands = remember(result, activeProgress, dbFloor) {
                                computeLiveBandEnergy(result, activeProgress, dbFloor)
                            }
                            if (liveBands != null) {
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
                                            text = if (db <= -119f) "$lbl —" else String.format(Locale.US, "%s %.0f", lbl, db),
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
}

@Composable
private fun MiniLiveSpectrumBars(
    bands: FloatArray,
    ultrasonicMask: BooleanArray,
    accent: Color,
    secondaryAccent: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val count = bands.size.coerceAtLeast(1)
        val slotW = size.width / count
        val barW = (slotW * 0.72f).coerceAtLeast(2f)
        val gapX = (slotW - barW) * 0.5f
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
