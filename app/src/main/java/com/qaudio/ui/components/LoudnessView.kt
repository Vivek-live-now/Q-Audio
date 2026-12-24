package com.qaudio.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.ui.theme.LocalDynamicLabTheme
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun LoudnessView(
    result: NativeAnalysisResult,
    playbackProgress: Float = 0f,
    isPlaying: Boolean = false,
    isFullScreen: Boolean = false,
    modifier: Modifier = Modifier
) {
    val dynTheme = LocalDynamicLabTheme.current
    val drColor = when {
        result.drScore >= 10 -> QAudioColors.LabTeal
        result.drScore >= 6 -> QAudioColors.StatusWarning
        else -> QAudioColors.StatusDanger
    }
    val tpColor = if (result.truePeakDbtp > 0.0f) QAudioColors.StatusDanger else QAudioColors.LabTeal

    val hasLive = (isPlaying || playbackProgress > 0.001f) && result.momentaryLufsTimeline.isNotEmpty()
    val liveMomPosF = if (hasLive) {
        playbackProgress.coerceIn(0f, 1f) * (result.momentaryLufsTimeline.size - 1).coerceAtLeast(1)
    } else 0f
    val liveIdx0 = liveMomPosF.toInt().coerceIn(0, (result.momentaryLufsTimeline.size - 1).coerceAtLeast(0))
    val liveIdx1 = (liveIdx0 + 1).coerceAtMost((result.momentaryLufsTimeline.size - 1).coerceAtLeast(0))
    val liveFrac = liveMomPosF - liveIdx0
    val liveMomentaryLufs = if (hasLive) {
        val m0 = result.momentaryLufsTimeline[liveIdx0]
        val m1 = result.momentaryLufsTimeline[liveIdx1]
        m0 + (m1 - m0) * liveFrac
    } else result.integratedLufs
    val liveBlockPeak = if (hasLive && result.blockPeakDbfsTimeline.isNotEmpty()) {
        val p0 = result.blockPeakDbfsTimeline.getOrElse(liveIdx0) { result.samplePeakDbfs }
        val p1 = result.blockPeakDbfsTimeline.getOrElse(liveIdx1) { p0 }
        p0 + (p1 - p0) * liveFrac
    } else result.samplePeakDbfs

    val targetNorm = ((result.integratedLufs + 40f) / 40f).coerceIn(0f, 1f)
    val animNorm by animateFloatAsState(
        targetValue = targetNorm,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "lufsNorm"
    )
    val liveNorm = ((liveMomentaryLufs + 40f) / 40f).coerceIn(0f, 1f)
    val animLiveNorm by animateFloatAsState(
        targetValue = liveNorm,
        animationSpec = tween(durationMillis = 48, easing = LinearEasing),
        label = "liveLufsNorm"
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
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glossaryTrigger("ebu_r128"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "EBU R128 / ITU-R BS.1770-4 Loudness & Dynamics",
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
                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.glossaryTrigger("lufs")) {
                        Text("INTEGRATED", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                        Text(
                            text = String.format(Locale.US, "%.1f LUFS", result.integratedLufs),
                            style = MonoReadoutStyle,
                            fontSize = 20.sp,
                            color = dynTheme.accent
                        )
                    }
                    Column(modifier = Modifier.glossaryTrigger("true_peak")) {
                        Text("TRUE PEAK", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                        Text(
                            text = String.format(Locale.US, "%+.2f dBTP", result.truePeakDbtp),
                            style = MonoReadoutStyle,
                            fontSize = 20.sp,
                            color = tpColor
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(drColor.copy(alpha = 0.18f))
                            .glossaryTrigger("dr_score")
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("DR", style = MaterialTheme.typography.labelSmall, color = drColor)
                            Text(
                                text = "DR${result.drScore}",
                                style = MonoReadoutStyle,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = drColor
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Integrated LUFS Meter Bar (-40 .. 0 LUFS, with -14 LUFS target marker)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(QAudioColors.ViewportBlack)
                ) {
                    val barColor = when {
                        result.integratedLufs > -9f -> QAudioColors.StatusDanger
                        result.integratedLufs > -13f -> QAudioColors.StatusWarning
                        else -> dynTheme.accent
                    }
                    drawRect(
                        color = barColor.copy(alpha = if (hasLive) 0.42f else 1f),
                        topLeft = Offset.Zero,
                        size = Size(size.width * animNorm, size.height)
                    )
                    if (hasLive) {
                        val liveColor = when {
                            liveMomentaryLufs > -9f -> QAudioColors.StatusDanger
                            liveMomentaryLufs > -13f -> QAudioColors.StatusWarning
                            else -> dynTheme.accent
                        }
                        drawRect(
                            color = liveColor,
                            topLeft = Offset(0f, 3f),
                            size = Size(size.width * animLiveNorm, (size.height - 6f).coerceAtLeast(4f))
                        )
                    }
                    // -14 LUFS streaming reference marker
                    val refX = size.width * ((-14f + 40f) / 40f)
                    drawLine(
                        color = Color.White.copy(alpha = 0.85f),
                        start = Offset(refX, 0f),
                        end = Offset(refX, size.height),
                        strokeWidth = 2.dp.toPx()
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("-40 LUFS", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                    Text("-14 Ref", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                    Text("0 LUFS", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                }
                if (hasLive) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = String.format(Locale.US, "LIVE Momentary: %.1f LUFS", liveMomentaryLufs),
                            style = MonoReadoutStyle,
                            fontSize = 12.sp,
                            color = dynTheme.accent
                        )
                        Text(
                            text = String.format(Locale.US, "Block Peak: %+.1f dBFS", liveBlockPeak),
                            style = MonoReadoutStyle,
                            fontSize = 11.sp,
                            color = QAudioColors.TextSecondary
                        )
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
            colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LoudnessRow(
                    label = "Max Momentary (400 ms)",
                    value = formatTimedMetric(
                        String.format(Locale.US, "%.1f LUFS", result.maxMomentaryLufs),
                        result.maxMomentarySec,
                        showTime = result.hasExtendedStats
                    ),
                    glossaryKey = "lufs"
                )
                LoudnessRow(
                    label = "Max Short-Term (3 s)",
                    value = formatTimedMetric(
                        String.format(Locale.US, "%.1f LUFS", result.maxShortTermLufs),
                        result.maxShortTermSec,
                        showTime = result.hasExtendedStats
                    ),
                    glossaryKey = "lufs"
                )
                LoudnessRow("Loudness Range (LRA)", String.format(Locale.US, "%.1f LU", result.loudnessRangeLu), glossaryKey = "lra")
                LoudnessRow("PLR (Peak-to-Loudness)", String.format(Locale.US, "%.1f dB", result.plrDb), glossaryKey = "plr")
                LoudnessRow(
                    label = "Sample Peak",
                    value = formatTimedMetric(
                        String.format(Locale.US, "%.2f dBFS", result.samplePeakDbfs),
                        result.samplePeakSec,
                        showTime = result.hasExtendedStats
                    ),
                    glossaryKey = "sample_peak"
                )
                LoudnessRow(
                    label = "True Peak (4× FIR)",
                    value = formatTimedMetric(
                        String.format(Locale.US, "%+.2f dBTP", result.truePeakDbtp),
                        result.truePeakSec,
                        showTime = result.hasExtendedStats
                    ),
                    valueColor = tpColor,
                    glossaryKey = "true_peak"
                )
                LoudnessRow("Average RMS", String.format(Locale.US, "%.2f dBFS", result.rmsDbfs), glossaryKey = "sample_peak")
                LoudnessRow("Crest Factor", String.format(Locale.US, "%.1f dB", result.crestFactorDb), glossaryKey = "crest_factor")
                if (result.hasExtendedStats) {
                    val dcColor = if (kotlin.math.abs(result.dcOffsetPct) > 0.1f) QAudioColors.StatusWarning else QAudioColors.LabTeal
                    LoudnessRow(
                        label = "DC Offset",
                        value = String.format(Locale.US, "%+.4f%%", result.dcOffsetPct),
                        valueColor = dcColor,
                        glossaryKey = "dc_offset"
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = QAudioColors.GridLine
                )
                Text(
                    text = "Headroom & Clipping Diagnostics",
                    style = MaterialTheme.typography.labelMedium,
                    color = dynTheme.accent
                )
                val nearFsText = if (result.strictOverSamples > 0) {
                    String.format(Locale.US, "%,d (%,d >0)", result.clippedSamples, result.strictOverSamples)
                } else {
                    String.format(Locale.US, "%,d", result.clippedSamples)
                }
                LoudnessRow(
                    label = "Near-FS (≥ −0.001 dB)",
                    value = nearFsText,
                    valueColor = if (result.clippedSamples > 0) QAudioColors.StatusWarning else QAudioColors.LabTeal,
                    glossaryKey = "clipped_samples"
                )
                if (result.hasExtendedStats) {
                    val runDetail = if (result.clipEvents > 0 && result.firstClipSec >= 0.0) {
                        String.format(Locale.US, "%,d events · 1st %s", result.clipEvents, formatPreciseTime(result.firstClipSec))
                    } else {
                        "0 events"
                    }
                    LoudnessRow(
                        label = "Clip Runs (≥ 2 consec.)",
                        value = runDetail,
                        valueColor = if (result.clipEvents > 0) QAudioColors.StatusDanger else QAudioColors.LabTeal,
                        glossaryKey = "clipped_samples"
                    )
                    if (result.longestClipSamples > 0) {
                        LoudnessRow(
                            label = "Longest Clip Run",
                            value = formatTimedMetric(
                                "${result.longestClipSamples} smp",
                                result.longestClipSec,
                                showTime = result.longestClipSec >= 0.0
                            ),
                            valueColor = QAudioColors.StatusDanger,
                            glossaryKey = "clipped_samples"
                        )
                    }
                    val flatText = if (result.flatTopEvents > 0) {
                        String.format(Locale.US, "%,d events (%,d smp)", result.flatTopEvents, result.flatTopSamples)
                    } else {
                        "None"
                    }
                    LoudnessRow(
                        label = "Flat-Top Events (≥ 3 flat)",
                        value = flatText,
                        valueColor = if (result.flatTopEvents > 0) QAudioColors.StatusDanger else QAudioColors.LabTeal,
                        glossaryKey = "flat_top"
                    )
                    LoudnessRow(
                        label = "Intersample Overs (> 0 dBTP)",
                        value = String.format(Locale.US, "%,d", result.intersampleOvers),
                        valueColor = if (result.intersampleOvers > 0) QAudioColors.StatusWarning else QAudioColors.LabTeal,
                        glossaryKey = "intersample_overs"
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = QAudioColors.GridLine
                )
                Text(
                    text = "ReplayGain 2.0 & Headroom (−18 LUFS Ref)",
                    style = MaterialTheme.typography.labelMedium,
                    color = dynTheme.accent
                )
                val tagGain = result.tagTrackGainDb
                val afterTag = result.afterTagGainDbtp
                LoudnessRow(
                    label = "Suggested Track Gain",
                    value = String.format(Locale.US, "%+.2f dB", result.suggestedTrackGainDb),
                    glossaryKey = "replay_gain"
                )
                LoudnessRow(
                    label = "Tag Track Gain",
                    value = tagGain?.let { String.format(Locale.US, "%+.2f dB", it) } ?: "No tag",
                    valueColor = if (tagGain != null) QAudioColors.TextPrimary else QAudioColors.TextSecondary,
                    glossaryKey = "replay_gain"
                )
                LoudnessRow(
                    label = "Headroom (vs −1.0 dBTP)",
                    value = String.format(Locale.US, "%+.2f dB", result.headroomDb),
                    valueColor = if (result.headroomDb < 0f) QAudioColors.StatusDanger else QAudioColors.LabTeal,
                    glossaryKey = "replay_gain"
                )
                LoudnessRow(
                    label = "After Suggested Gain",
                    value = String.format(Locale.US, "%+.2f dBTP", result.afterSuggestedGainDbtp),
                    valueColor = if (result.afterSuggestedGainDbtp > 0f) QAudioColors.StatusDanger else QAudioColors.LabTeal,
                    glossaryKey = "replay_gain"
                )
                LoudnessRow(
                    label = "After Tag Gain",
                    value = afterTag?.let { String.format(Locale.US, "%+.2f dBTP", it) } ?: "No tag",
                    valueColor = when {
                        afterTag == null -> QAudioColors.TextSecondary
                        afterTag > 0f -> QAudioColors.StatusDanger
                        else -> QAudioColors.LabTeal
                    },
                    glossaryKey = "replay_gain"
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = QAudioColors.GridLine
                )
                Text(
                    text = "Per-channel Stats",
                    style = MaterialTheme.typography.labelMedium,
                    color = dynTheme.accent
                )
                LoudnessRow(
                    label = if (result.channels >= 2) "Ch 1 (Left)" else "Channel 1",
                    value = formatChannelStat(
                        result.ch1PeakDbfs,
                        result.ch1RmsDbfs,
                        result.ch1DrScore,
                        result.ch1ClippedSamples
                    )
                )
                if (result.channels >= 2) {
                    LoudnessRow(
                        label = "Ch 2 (Right)",
                        value = formatChannelStat(
                            result.ch2PeakDbfs,
                            result.ch2RmsDbfs,
                            result.ch2DrScore,
                            result.ch2ClippedSamples
                        )
                    )
                }
            }
        }
    }
}

internal fun formatPreciseTime(seconds: Double): String {
    val safe = seconds.coerceAtLeast(0.0)
    val mins = (safe / 60.0).toInt()
    val rem = safe - (mins * 60.0)
    return String.format(Locale.US, "%d:%04.1f", mins, rem)
}

private fun formatTimedMetric(value: String, seconds: Double, showTime: Boolean): String {
    return if (showTime && seconds >= 0.0) "$value @ ${formatPreciseTime(seconds)}" else value
}

private fun formatChannelStat(peak: Float, rms: Float, dr: Int, clips: Int): String = buildString {
    append(String.format(Locale.US, "P %.1f / R %.1f / DR%d", peak, rms, dr))
    if (clips > 0) {
        append(" / ")
        if (clips >= 1000) {
            append(String.format(Locale.US, "%.1fK", clips / 1000f))
        } else {
            append("$clips")
        }
        append("c")
    }
}

@Composable
private fun LoudnessRow(
    label: String,
    value: String,
    valueColor: Color = QAudioColors.TextPrimary,
    glossaryKey: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (glossaryKey != null) Modifier.glossaryTrigger(glossaryKey) else Modifier),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = QAudioColors.TextSecondary,
            modifier = Modifier.weight(1f).padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MonoReadoutStyle,
            color = valueColor
        )
    }
}
