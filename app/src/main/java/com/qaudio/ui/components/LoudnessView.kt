package com.qaudio.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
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
    onSeekFraction: ((Float) -> Unit)? = null,
    onInspectWave: ((centerSec: Double, label: String) -> Unit)? = null,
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

    // Live 3 s window telemetry (LUFS_ST & PSR(3 s)) from shared 10 Hz dynamicsTimeline
    val dynCount = result.dynamicsTimeline.size / 3
    val hasDynLive = (isPlaying || playbackProgress > 0.001f) && dynCount > 0
    val dynIdx = if (hasDynLive) {
        (playbackProgress.coerceIn(0f, 1f) * (dynCount - 1)).roundToInt().coerceIn(0, dynCount - 1)
    } else 0
    val liveShortTermLufs = if (hasDynLive) result.dynamicsTimeline[dynIdx * 3] else null
    val livePsrDb = if (hasDynLive) {
        val v = result.dynamicsTimeline[dynIdx * 3 + 1]
        if (v > -50f) v else null
    } else null
    var selectedRefLufs by remember { mutableStateOf<Float?>(null) }
    var fullScreenCard by remember { mutableStateOf<String?>(null) }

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
                            text = String.format(Locale.US, "LIVE Mom: %.1f LUFS", liveMomentaryLufs),
                            style = MonoReadoutStyle,
                            fontSize = 11.sp,
                            color = dynTheme.accent
                        )
                        Text(
                            text = if (livePsrDb != null) {
                                String.format(Locale.US, "PSR %.1f dB", livePsrDb)
                            } else {
                                String.format(Locale.US, "Peak %+.1f dBFS", liveBlockPeak)
                            },
                            style = MonoReadoutStyle,
                            fontSize = 11.sp,
                            color = when {
                                livePsrDb == null -> QAudioColors.TextSecondary
                                livePsrDb < 6f -> QAudioColors.StatusDanger
                                livePsrDb < 8f -> QAudioColors.StatusWarning
                                else -> QAudioColors.LabTeal
                            }
                        )
                    }
                }
            }
        }

        if (dynCount >= 2) {
            PsrTimelineCard(
                result = result,
                playbackProgress = playbackProgress,
                isLive = hasDynLive,
                livePsrDb = livePsrDb,
                onSeekFraction = onSeekFraction,
                onFullscreen = if (!isFullScreen) ({ fullScreenCard = "psr" }) else null
            )
        }

        if (result.lufsHistogram.size >= 10) {
            LoudnessHistogramCard(
                result = result,
                selectedRefLufs = selectedRefLufs,
                onSelectRefLufs = { selectedRefLufs = it },
                liveShortTermLufs = liveShortTermLufs,
                onFullscreen = if (!isFullScreen) ({ fullScreenCard = "histogram" }) else null
            )
        }

        if (onInspectWave != null) {
            WaveScopeLauncherCard(
                result = result,
                playbackProgress = playbackProgress,
                onInspectWave = onInspectWave
            )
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
                if (result.hasPsrStats) {
                    val psrColor = when {
                        result.minPsrDb < 6f -> QAudioColors.StatusDanger
                        result.minPsrDb < 8f -> QAudioColors.StatusWarning
                        else -> QAudioColors.LabTeal
                    }
                    LoudnessRow(
                        label = "Min PSR (3 s window)",
                        value = formatTimedMetric(
                            String.format(Locale.US, "%.1f dB", result.minPsrDb),
                            result.minPsrSec,
                            showTime = true
                        ),
                        valueColor = psrColor,
                        glossaryKey = "psr"
                    )
                    LoudnessRow(
                        label = "Avg PSR (3 s window)",
                        value = String.format(Locale.US, "%.1f dB", result.avgPsrDb),
                        glossaryKey = "psr"
                    )
                }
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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (fullScreenCard == "psr") "PSR Dynamics Timeline (3 s)" else "Loudness Distribution (Short-Term 3 s)",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    IconButton(onClick = { fullScreenCard = null }) {
                        Icon(Icons.Default.FullscreenExit, contentDescription = "Exit Fullscreen", tint = Color.White)
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when (fullScreenCard) {
                        "psr" -> PsrTimelineCard(
                            result = result,
                            playbackProgress = playbackProgress,
                            isLive = hasDynLive,
                            livePsrDb = livePsrDb,
                            onSeekFraction = onSeekFraction,
                            chartHeightDp = 260
                        )
                        "histogram" -> LoudnessHistogramCard(
                            result = result,
                            selectedRefLufs = selectedRefLufs,
                            onSelectRefLufs = { selectedRefLufs = it },
                            liveShortTermLufs = liveShortTermLufs,
                            chartHeightDp = 260
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PsrTimelineCard(
    result: NativeAnalysisResult,
    playbackProgress: Float,
    isLive: Boolean,
    livePsrDb: Float?,
    onSeekFraction: ((Float) -> Unit)?,
    chartHeightDp: Int = 86,
    onFullscreen: (() -> Unit)? = null
) {
    val dynTheme = LocalDynamicLabTheme.current
    val tl = result.dynamicsTimeline
    val count = tl.size / 3
    if (count < 2) return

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
                    .glossaryTrigger("psr"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PSR Dynamics Timeline (3 s window) ?",
                    style = MaterialTheme.typography.labelMedium,
                    color = QAudioColors.TextPrimary
                )
                val badgeText = when {
                    isLive && livePsrDb != null -> String.format(Locale.US, "LIVE %.1f dB", livePsrDb)
                    result.hasPsrStats -> String.format(Locale.US, "Min %.1f @ %s", result.minPsrDb, formatPreciseTime(result.minPsrSec))
                    else -> "Gated"
                }
                val badgeColor = when {
                    isLive && livePsrDb != null -> if (livePsrDb < 6f) QAudioColors.StatusDanger else if (livePsrDb < 8f) QAudioColors.StatusWarning else QAudioColors.LabTeal
                    result.hasPsrStats && result.minPsrDb < 6f -> QAudioColors.StatusDanger
                    result.hasPsrStats && result.minPsrDb < 8f -> QAudioColors.StatusWarning
                    else -> QAudioColors.LabTeal
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(badgeText, style = MonoReadoutStyle, fontSize = 10.5.sp, color = badgeColor)
                    if (onFullscreen != null) {
                        IconButton(onClick = onFullscreen, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Default.Fullscreen, contentDescription = "Fullscreen PSR", tint = QAudioColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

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

            val minScale = 0f
            val maxScale = 24f
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeightDp.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(QAudioColors.ViewportBlack)
                    .then(seekMod)
            ) {
                fun yFor(psr: Float): Float =
                    size.height * (1f - ((psr - minScale) / (maxScale - minScale)).coerceIn(0f, 1f))

                // Subtle zone bands: < 6 dB (heavily limited), 6–8 dB (loud master), > 8 dB (dynamic)
                val y6 = yFor(6f)
                val y8 = yFor(8f)
                val y12 = yFor(12f)
                drawRect(QAudioColors.StatusDanger.copy(alpha = 0.08f), Offset(0f, y6), Size(size.width, size.height - y6))
                drawRect(QAudioColors.StatusWarning.copy(alpha = 0.06f), Offset(0f, y8), Size(size.width, y6 - y8))
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                drawLine(QAudioColors.StatusDanger.copy(alpha = 0.35f), Offset(0f, y6), Offset(size.width, y6), strokeWidth = 1f, pathEffect = dash)
                drawLine(QAudioColors.StatusWarning.copy(alpha = 0.35f), Offset(0f, y8), Offset(size.width, y8), strokeWidth = 1f, pathEffect = dash)
                drawLine(Color.White.copy(alpha = 0.14f), Offset(0f, y12), Offset(size.width, y12), strokeWidth = 1f, pathEffect = dash)

                val step = ((count / 360).coerceAtLeast(1))
                val path = Path()
                var penDown = false
                for (i in 0 until count step step) {
                    val psr = tl[i * 3 + 1]
                    if (psr <= -50f) {
                        penDown = false
                        continue
                    }
                    val x = (i.toFloat() / (count - 1).coerceAtLeast(1)) * size.width
                    val y = yFor(psr)
                    if (!penDown) {
                        path.moveTo(x, y)
                        penDown = true
                    } else {
                        path.lineTo(x, y)
                    }
                }
                drawPath(
                    path = path,
                    color = dynTheme.accent,
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // Mark global Min PSR point (3 s sliding windows span 0 .. duration - 3.0)
                if (result.hasPsrStats && result.durationSeconds > 0.0) {
                    val maxWinStart = (result.durationSeconds - 3.0).coerceAtLeast(1.0)
                    val minX = (result.minPsrSec / maxWinStart).toFloat().coerceIn(0f, 1f) * size.width
                    val minY = yFor(result.minPsrDb)
                    drawCircle(color = QAudioColors.StatusDanger, radius = 5f, center = Offset(minX, minY))
                }

                if (isLive) {
                    val px = playbackProgress.coerceIn(0f, 1f) * size.width
                    drawLine(Color.White.copy(alpha = 0.9f), Offset(px, 0f), Offset(px, size.height), strokeWidth = 2f)
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("0:00  •  <6 dB limited", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                Text("6–8 dB loud  •  >8 dB open", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                Text(formatPreciseTime(result.durationSeconds), fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun LoudnessHistogramCard(
    result: NativeAnalysisResult,
    selectedRefLufs: Float?,
    onSelectRefLufs: (Float?) -> Unit,
    liveShortTermLufs: Float?,
    chartHeightDp: Int = 82,
    onFullscreen: (() -> Unit)? = null
) {
    val dynTheme = LocalDynamicLabTheme.current
    val bins = result.lufsHistogram
    val binCount = bins.size
    val maxVal = bins.maxOrNull()?.coerceAtLeast(1e-4f) ?: 1f
    val refOptions = listOf(null to "Off", -14f to "−14", -16f to "−16", -18f to "−18", -23f to "−23")
    var tappedBin by remember(result) { mutableStateOf<Int?>(null) }
    val liveBin = if (liveShortTermLufs != null && liveShortTermLufs >= -45f) {
        (liveShortTermLufs + 45f).toInt().coerceIn(0, (binCount - 1).coerceAtLeast(0))
    } else null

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
                    .glossaryTrigger("lufs_histogram"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Loudness Distribution (Short-Term 3 s) ?",
                    style = MaterialTheme.typography.labelMedium,
                    color = QAudioColors.TextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val infoText = tappedBin?.let { b ->
                        val lo = -45 + b
                        val hi = lo + 1
                        String.format(Locale.US, "%.1f%% [%d..%d]", bins.getOrElse(b) { 0f } * 100f, lo, hi)
                    } ?: String.format(Locale.US, "I %.1f", result.integratedLufs)
                    Text(
                        text = infoText,
                        style = MonoReadoutStyle,
                        fontSize = 10.sp,
                        color = if (tappedBin != null) Color.White else dynTheme.accent
                    )
                    if (onFullscreen != null) {
                        IconButton(onClick = onFullscreen, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Default.Fullscreen, contentDescription = "Fullscreen Histogram", tint = QAudioColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeightDp.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(QAudioColors.ViewportBlack)
                    .pointerInput(result) {
                        detectTapGestures { offset ->
                            val b = ((offset.x / size.width.coerceAtLeast(1)) * binCount).toInt().coerceIn(0, binCount - 1)
                            tappedBin = if (tappedBin == b) null else b
                        }
                    }
                    .pointerInput(result) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            val b = ((change.position.x / size.width.coerceAtLeast(1)) * binCount).toInt().coerceIn(0, binCount - 1)
                            tappedBin = b
                        }
                    }
            ) {
                val barSlot = size.width / binCount
                val barW = (barSlot - 1.5f).coerceAtLeast(1.5f)
                for (b in 0 until binCount) {
                    val norm = (bins[b] / maxVal).coerceIn(0f, 1f)
                    if (norm <= 0f) continue
                    val lufsCenter = -45f + b + 0.5f
                    val isHot = (b == liveBin || b == tappedBin)
                    val baseColor = when {
                        lufsCenter > -9f -> QAudioColors.StatusDanger
                        lufsCenter > -13f -> QAudioColors.StatusWarning
                        else -> dynTheme.accent
                    }
                    val color = if (isHot) Color.White else baseColor.copy(alpha = 0.84f)
                    val h = (norm * (size.height - 6f)).coerceAtLeast(2f)
                    drawRect(
                        color = color,
                        topLeft = Offset(b * barSlot, size.height - h),
                        size = Size(barW, h)
                    )
                }
                // Integrated LUFS vertical reference line
                val intX = ((result.integratedLufs + 45f) / 45f).coerceIn(0f, 1f) * size.width
                drawLine(Color.White.copy(alpha = 0.9f), Offset(intX, 0f), Offset(intX, size.height), strokeWidth = 2f)

                // Optional playback normalization reference line
                if (selectedRefLufs != null) {
                    val refX = ((selectedRefLufs + 45f) / 45f).coerceIn(0f, 1f) * size.width
                    drawLine(
                        color = dynTheme.secondaryAccent,
                        start = Offset(refX, 0f),
                        end = Offset(refX, size.height),
                        strokeWidth = 2.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                    )
                }

                // Live short-term LUFS marker
                if (liveShortTermLufs != null && liveShortTermLufs >= -45f) {
                    val liveX = ((liveShortTermLufs + 45f) / 45f).coerceIn(0f, 1f) * size.width
                    drawCircle(
                        color = Color.White,
                        radius = 4.5f,
                        center = Offset(liveX, 8f)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("-45 LUFS", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                Text("-30", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                Text("-15", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
                Text("0 LUFS", fontSize = 9.5.sp, color = QAudioColors.TextSecondary)
            }

            Text(
                text = "Playback normalization references",
                fontSize = 9.5.sp,
                color = QAudioColors.TextSecondary.copy(alpha = 0.85f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                refOptions.forEach { (value, label) ->
                    val isSel = selectedRefLufs == value
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isSel) dynTheme.accent.copy(alpha = 0.24f)
                                else QAudioColors.ViewportBlack.copy(alpha = 0.65f)
                            )
                            .clickable { onSelectRefLufs(value) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 10.5.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSel) dynTheme.accent else QAudioColors.TextSecondary,
                            maxLines = 1
                        )
                    }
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

@Composable
private fun WaveScopeLauncherCard(
    result: NativeAnalysisResult,
    playbackProgress: Float,
    onInspectWave: (centerSec: Double, label: String) -> Unit
) {
    val dynTheme = LocalDynamicLabTheme.current
    val tpHighlight = result.truePeakDbtp > 0.0f
    val actions = buildList {
        add(
            Triple(
                "True Peak",
                String.format(Locale.US, "%+.2f dBTP • %s", result.truePeakDbtp, formatPreciseTime(result.truePeakSec)),
                result.truePeakSec
            )
        )
        add(
            Triple(
                "Sample Peak",
                String.format(Locale.US, "%+.2f dBFS • %s", result.samplePeakDbfs, formatPreciseTime(result.samplePeakSec)),
                result.samplePeakSec
            )
        )
        if (result.firstClipSec >= 0.0) {
            add(
                Triple(
                    "1st Clip",
                    String.format(Locale.US, "Run @ %s", formatPreciseTime(result.firstClipSec)),
                    result.firstClipSec
                )
            )
        }
        if (result.longestClipSec >= 0.0) {
            add(
                Triple(
                    "Longest Clip",
                    String.format(Locale.US, "%d smp @ %s", result.longestClipSamples, formatPreciseTime(result.longestClipSec)),
                    result.longestClipSec
                )
            )
        }
        if (result.durationSeconds > 0.0) {
            val phSec = playbackProgress.coerceIn(0f, 1f) * result.durationSeconds
            add(
                Triple(
                    "Playhead",
                    String.format(Locale.US, "Inspect @ %s", formatPreciseTime(phSec)),
                    phSec
                )
            )
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (tpHighlight) QAudioColors.StatusDanger.copy(alpha = 0.38f) else dynTheme.accent.copy(alpha = 0.25f)
        ),
        colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .glossaryTrigger("wave_scope"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = if (tpHighlight) QAudioColors.StatusDanger else dynTheme.accent
                )
                Column {
                    Text(
                        text = "Zoomable Wave Scope ?",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = QAudioColors.TextPrimary
                    )
                    Text(
                        text = "Inspect raw PCM dots + 4× Kaiser FIR curve",
                        fontSize = 10.sp,
                        color = QAudioColors.TextSecondary
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                actions.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        pair.forEach { (title, subtitle, sec) ->
                            val isTpHot = title == "True Peak" && tpHighlight
                            Card(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onInspectWave(sec, title) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isTpHot) QAudioColors.StatusDanger.copy(alpha = 0.55f)
                                    else Color.White.copy(alpha = 0.10f)
                                ),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isTpHot) QAudioColors.StatusDanger.copy(alpha = 0.14f)
                                    else QAudioColors.ViewportBlack.copy(alpha = 0.65f)
                                )
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                    Text(
                                        text = title,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isTpHot) QAudioColors.StatusDanger else QAudioColors.TextPrimary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = subtitle,
                                        style = MonoReadoutStyle,
                                        fontSize = 9.sp,
                                        color = QAudioColors.TextSecondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

private fun formatChannelStat(peak: Float, rms: Float, dr: Int, clips: Int): String = buildString {
    val cleanPeak = if (kotlin.math.abs(peak) < 0.05f) 0f else peak
    append(String.format(Locale.US, "P %.1f / R %.1f / DR%d", cleanPeak, rms, dr))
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
