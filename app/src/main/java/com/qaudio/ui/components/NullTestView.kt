package com.qaudio.ui.components

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qaudio.audio.NullListenMode
import com.qaudio.nativebridge.ForensicVerdict
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.nativebridge.NativeNullTestResult
import com.qaudio.nativebridge.NullTestVerdict
import com.qaudio.ui.NullTestUiState
import com.qaudio.ui.theme.LocalDynamicLabTheme
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NullTestDialog(
    state: NullTestUiState,
    dbFloor: Float,
    palette: SpectrogramPalette,
    diffIsPlaying: Boolean = false,
    diffProgress: Float = 0f,
    diffBoostDb: Float = 20f,
    diffListenMode: NullListenMode = NullListenMode.DIFF,
    diffGainMatch: Boolean = false,
    diffPolarityInverted: Boolean = false,
    diffLoopEnabled: Boolean = false,
    diffLoopStart: Float = 0f,
    diffLoopEnd: Float = 1f,
    abxActive: Boolean = false,
    abxCorrect: Int = 0,
    abxAttempts: Int = 0,
    abxFeedback: String? = null,
    onToggleDiffPlay: () -> Unit = {},
    onStopDiff: () -> Unit = {},
    onSeekDiffFraction: (Float) -> Unit = {},
    onSetDiffBoostDb: (Float) -> Unit = {},
    onSetListenMode: (NullListenMode) -> Unit = {},
    onSetGainMatch: (Boolean) -> Unit = {},
    onSetPolarityInverted: (Boolean) -> Unit = {},
    onSetLoopStart: () -> Unit = {},
    onSetLoopEnd: () -> Unit = {},
    onLoopPeakSpike: () -> Unit = {},
    onClearLoop: () -> Unit = {},
    onToggleAbx: () -> Unit = {},
    onGuessAbx: (Boolean) -> Unit = {},
    onExportWav: () -> Unit = {},
    onSwitchChannelMode: (Int) -> Unit = {},
    onPickAnotherFile: () -> Unit,
    onDismiss: () -> Unit
) {
    if (state is NullTestUiState.Idle) return

    var graphTab by remember { mutableIntStateOf(0) } // 0 = Diff Spectro, 1 = Diff RTA, 2 = Timeline
    var diffFullScreen by remember { mutableIntStateOf(0) }
    var activeGlossaryKey by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    Dialog(
        onDismissRequest = {
            if (diffFullScreen == 1) diffFullScreen = 0 else onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalGlossaryOpener provides { key -> activeGlossaryKey = key }) {
        BackHandler(enabled = true) {
            if (diffFullScreen == 1) {
                diffFullScreen = 0
            } else {
                onDismiss()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(QAudioColors.SurfaceGraphite)
                .safeDrawingPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Null Test (A − B)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = QAudioColors.TextPrimary
                    )
                    if (state is NullTestUiState.Success) {
                        Text(
                            text = "${state.fileNameA}  vs  ${state.fileNameB}",
                            style = MaterialTheme.typography.labelSmall,
                            color = QAudioColors.LabCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onPickAnotherFile) {
                    Icon(
                        imageVector = Icons.Default.CompareArrows,
                        contentDescription = "Choose another file",
                        tint = QAudioColors.LabCyan
                    )
                }
                if (state is NullTestUiState.Success) {
                    IconButton(onClick = {
                        val report = buildNullTestReport(state)
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Q-Audio Null Test: ${state.fileNameA} vs ${state.fileNameB}")
                            putExtra(Intent.EXTRA_TEXT, report)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(shareIntent, "Share Null Test Report"))
                        }
                    }) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Share Null Report",
                            tint = QAudioColors.TextPrimary
                        )
                    }
                    IconButton(onClick = { diffFullScreen = if (diffFullScreen == 1) 0 else 1 }) {
                        Icon(
                            imageVector = if (diffFullScreen == 1) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = "Toggle Diff Fullscreen",
                            tint = Color.White
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = QAudioColors.TextPrimary
                    )
                }
            }

            when (state) {
                is NullTestUiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(24.dp)
                        ) {
                            CircularProgressIndicator(color = QAudioColors.LabCyan)
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Aligning waveforms, comparing specs & subtracting...",
                                style = MaterialTheme.typography.titleSmall,
                                color = QAudioColors.TextPrimary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "${state.fileNameA}\nvs\n${state.fileNameB}",
                                style = MaterialTheme.typography.bodySmall,
                                color = QAudioColors.TextSecondary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                is NullTestUiState.Error -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = state.message,
                                color = QAudioColors.StatusDanger,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = onPickAnotherFile,
                                colors = ButtonDefaults.buttonColors(containerColor = QAudioColors.LabCyan)
                            ) {
                                Text("Choose Another File", color = QAudioColors.SurfaceGraphite)
                            }
                        }
                    }
                }

                is NullTestUiState.Success -> {
                    val r = state.result
                    val spectralResult = remember(r) { r.asSpectralAnalysisResult() }
                    val activeSpectralResult = when (diffListenMode) {
                        NullListenMode.SOLO_A -> state.resultA ?: spectralResult
                        NullListenMode.SOLO_B -> state.resultB ?: spectralResult
                        NullListenMode.DIFF, NullListenMode.SUM, NullListenMode.BLIND_X -> spectralResult
                    }
                    val activeGraphPrefix = when (diffListenMode) {
                        NullListenMode.SOLO_A -> "A"
                        NullListenMode.SOLO_B -> "B"
                        NullListenMode.DIFF, NullListenMode.SUM, NullListenMode.BLIND_X -> "Diff"
                    }
                    val bothCleanLossless = state.resultA?.let { a ->
                        state.resultB?.let { b ->
                            a.isLosslessCodec && b.isLosslessCodec &&
                                a.verdict != ForensicVerdict.LOSSY_TRANSCODE &&
                                b.verdict != ForensicVerdict.LOSSY_TRANSCODE
                        }
                    } ?: false
                    val verdictLabel = if (r.verdict == NullTestVerdict.LOSSY_ARTIFACTS && bothCleanLossless) {
                        "SRC / MASTER DIFF"
                    } else {
                        r.verdict.label
                    }
                    val hasUpsampledOrPadded = state.resultA?.let { a ->
                        state.resultB?.let { b ->
                            a.verdict == ForensicVerdict.UPSAMPLED_CD ||
                                b.verdict == ForensicVerdict.UPSAMPLED_CD ||
                                a.verdict == ForensicVerdict.FAKE_24BIT ||
                                b.verdict == ForensicVerdict.FAKE_24BIT
                        }
                    } ?: false
                    val verdictExplanation = if (r.verdict == NullTestVerdict.LOSSY_ARTIFACTS && bothCleanLossless) {
                        if (hasUpsampledOrPadded) {
                            "Both files use lossless containers, though one is upsampled or padded; residual comes from upsampling/SRC filtering, limiting, or subtle mastering differences."
                        } else {
                            "Both sources are verified lossless; residual comes from sample-rate filtering, limiting, or subtle mastering differences."
                        }
                    } else {
                        r.explanation
                    }
                    val verdictColor = when (r.verdict) {
                        NullTestVerdict.BIT_IDENTICAL, NullTestVerdict.NEAR_IDENTICAL -> QAudioColors.LabTeal
                        NullTestVerdict.LOSSY_ARTIFACTS, NullTestVerdict.INCONCLUSIVE -> QAudioColors.StatusWarning
                        NullTestVerdict.DIFFERENT_MASTER, NullTestVerdict.UNRELATED_AUDIO -> QAudioColors.StatusDanger
                    }

                    if (diffFullScreen == 1) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            when (graphTab) {
                                0 -> SpectrogramCanvas(
                                    result = activeSpectralResult,
                                    dbFloor = dbFloor,
                                    palette = palette,
                                    playbackProgress = diffProgress,
                                    onSeekFraction = onSeekDiffFraction,
                                    isFullScreen = true
                                )
                                1 -> SpectrumRtaView(
                                    result = activeSpectralResult,
                                    dbFloor = dbFloor,
                                    isFullScreen = true
                                )
                                else -> DiffTimelineCard(
                                    result = r,
                                    diffProgress = diffProgress,
                                    isFullScreen = true
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Stereo Null Channel Selector (Mix / Ch 1 Left / Ch 2 Right)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Channel:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = QAudioColors.TextSecondary
                                )
                                listOf(0 to "Mix", 1 to "Ch 1 (L)", 2 to "Ch 2 (R)").forEach { (mode, lbl) ->
                                    FilterChip(
                                        selected = state.channelMode == mode,
                                        onClick = { onSwitchChannelMode(mode) },
                                        label = { Text(lbl, fontSize = 11.sp) }
                                    )
                                }
                            }

                            // Null Test Summary Card
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(verdictColor.copy(alpha = 0.18f))
                                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = verdictLabel,
                                                color = verdictColor,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = buildString {
                                                append(String.format(Locale.US, "%.1f kHz", r.targetSampleRate / 1000f))
                                                if (r.isGainMatched) append(" • Gain-Matched")
                                            },
                                            style = MonoReadoutStyle,
                                            fontSize = 11.sp,
                                            color = QAudioColors.TextSecondary
                                        )
                                    }

                                    Text(
                                        text = verdictExplanation,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = QAudioColors.TextSecondary
                                    )

                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        NullMetricCell(
                                            "NULL DEPTH",
                                            String.format(Locale.US, "%.1f dB", r.nullDepthDb),
                                            modifier = Modifier.weight(1f),
                                            glossaryKey = "null_depth"
                                        )
                                        NullMetricCell(
                                            "CORRELATION",
                                            String.format(Locale.US, "%.5f", r.correlation),
                                            modifier = Modifier.weight(1f),
                                            glossaryKey = "null_depth"
                                        )
                                    }
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        val smpTotal = r.offsetSamples + r.fractionalOffsetSamples
                                        val offsetStr = if (kotlin.math.abs(r.offsetMs) >= 1000.0) {
                                            String.format(Locale.US, "%+.2f s (%d smp)", r.offsetMs / 1000.0, smpTotal.roundToInt())
                                        } else {
                                            String.format(Locale.US, "%+.2f ms (%.1f smp)", r.offsetMs, smpTotal)
                                        }
                                        NullMetricCell(
                                            "TIME OFFSET",
                                            offsetStr,
                                            modifier = Modifier.weight(1f),
                                            glossaryKey = "time_offset"
                                        )
                                        NullMetricCell(
                                            "GAIN DIFF",
                                            String.format(Locale.US, "%+.2f dB", r.gainDiffDb),
                                            modifier = Modifier.weight(1f),
                                            glossaryKey = "gain_diff"
                                        )
                                    }
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        NullMetricCell(
                                            "RESIDUAL PEAK",
                                            String.format(Locale.US, "%.1f dBFS", r.residualPeakDbfs),
                                            modifier = Modifier.weight(1f),
                                            glossaryKey = "residual_levels"
                                        )
                                        NullMetricCell(
                                            "RESIDUAL RMS",
                                            String.format(Locale.US, "%.1f dBFS", r.residualRmsDbfs),
                                            modifier = Modifier.weight(1f),
                                            glossaryKey = "residual_levels"
                                        )
                                    }
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        NullMetricCell(
                                            "POLARITY",
                                            if (r.isPolarityInverted) "Inverted (Corrected)" else "In-Phase",
                                            modifier = Modifier.weight(1f),
                                            glossaryKey = "polarity_phase"
                                        )
                                        val overlapSec = r.overlapDurationSeconds.toInt().coerceAtLeast(0)
                                        NullMetricCell(
                                            "OVERLAP",
                                            String.format(Locale.US, "%d:%02d", overlapSec / 60, overlapSec % 60),
                                            modifier = Modifier.weight(1f),
                                            glossaryKey = "null_overlap"
                                        )
                                    }
                                }
                            }

                            // Null Test Studio: Solo A / Solo B / A - B / A + B / ABX / Loop / WAV Export
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(onClick = onToggleDiffPlay) {
                                                Icon(
                                                    imageVector = if (diffIsPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                    contentDescription = "Play / Pause Null Studio",
                                                    tint = QAudioColors.LabCyan
                                                )
                                            }
                                            if (diffIsPlaying || diffProgress > 0.001f) {
                                                IconButton(onClick = onStopDiff) {
                                                    Icon(
                                                        imageVector = Icons.Default.Stop,
                                                        contentDescription = "Stop Playback",
                                                        tint = QAudioColors.TextSecondary
                                                    )
                                                }
                                            }
                                            Column {
                                                Text(
                                                    text = "Null Studio · ${diffListenMode.label}",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = QAudioColors.TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                val safeHint = when (diffListenMode) {
                                                    NullListenMode.DIFF -> "Boost +${diffBoostDb.toInt()} dB (limiter-protected)"
                                                    NullListenMode.SOLO_A -> "Track A aligned · unity 0 dB"
                                                    NullListenMode.SOLO_B -> "Track B aligned · unity 0 dB" +
                                                        (if (diffGainMatch) " · GM" else "") +
                                                        (if (diffPolarityInverted) " · Ø" else "")
                                                    NullListenMode.SUM -> "Phase sum (A + B) · −6 dB safe"
                                                    NullListenMode.BLIND_X -> "Blind ABX mystery X · unity 0 dB"
                                                }
                                                Text(
                                                    text = safeHint,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = QAudioColors.TextSecondary
                                                )
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(onClick = { activeGlossaryKey = "null_studio_modes" }) {
                                                Icon(
                                                    imageVector = Icons.Default.HelpOutline,
                                                    contentDescription = "Null Studio Guide",
                                                    tint = QAudioColors.TextSecondary
                                                )
                                            }
                                            IconButton(onClick = onExportWav) {
                                                Icon(
                                                    imageVector = Icons.Default.Download,
                                                    contentDescription = "Export WAV",
                                                    tint = QAudioColors.LabCyan
                                                )
                                            }
                                        }
                                    }

                                    // Monitor Mode Switcher (A-B | Solo A | Solo B | A+B | X)
                                    val listenModes = if (abxActive) {
                                        listOf(NullListenMode.SOLO_A, NullListenMode.SOLO_B, NullListenMode.BLIND_X)
                                    } else {
                                        listOf(NullListenMode.DIFF, NullListenMode.SOLO_A, NullListenMode.SOLO_B, NullListenMode.SUM)
                                    }
                                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                        listenModes.forEachIndexed { idx, mode ->
                                            SegmentedButton(
                                                selected = diffListenMode == mode,
                                                onClick = { onSetListenMode(mode) },
                                                shape = SegmentedButtonDefaults.itemShape(idx, listenModes.size),
                                                icon = {}
                                            ) {
                                                Text(mode.label, fontSize = 11.sp, maxLines = 1)
                                            }
                                        }
                                    }

                                    // Gain / Live Alignment Toggles / Loop Controls (wrapped cleanly with zero right-edge clipping!)
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (diffListenMode == NullListenMode.DIFF) {
                                            listOf(0f, 20f, 40f).forEach { db ->
                                                FilterChip(
                                                    selected = kotlin.math.abs(diffBoostDb - db) < 0.5f,
                                                    onClick = { onSetDiffBoostDb(db) },
                                                    label = { Text("+${db.toInt()} dB", fontSize = 11.sp, maxLines = 1) }
                                                )
                                            }
                                        }
                                        FilterChip(
                                            selected = diffGainMatch,
                                            onClick = { onSetGainMatch(!diffGainMatch) },
                                            label = { Text("Gain-Match", fontSize = 11.sp, maxLines = 1) }
                                        )
                                        FilterChip(
                                            selected = diffPolarityInverted,
                                            onClick = { onSetPolarityInverted(!diffPolarityInverted) },
                                            label = { Text("Polarity Ø", fontSize = 11.sp, maxLines = 1) }
                                        )
                                        FilterChip(
                                            selected = abxActive,
                                            onClick = onToggleAbx,
                                            label = { Text("ABX", fontSize = 11.sp, maxLines = 1) }
                                        )
                                    }

                                    // Seek slider with optional loop region highlight
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (diffLoopEnabled && diffLoopEnd > diffLoopStart) {
                                            Canvas(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(4.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(Color.White.copy(alpha = 0.08f))
                                            ) {
                                                drawRect(
                                                    color = QAudioColors.LabTeal.copy(alpha = 0.85f),
                                                    topLeft = Offset(size.width * diffLoopStart, 0f),
                                                    size = androidx.compose.ui.geometry.Size(
                                                        size.width * (diffLoopEnd - diffLoopStart),
                                                        size.height
                                                    )
                                                )
                                            }
                                        }
                                        Slider(
                                            value = diffProgress,
                                            onValueChange = onSeekDiffFraction,
                                            valueRange = 0f..1f
                                        )
                                    }

                                    // Loop Controls Row
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Loop:", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                                        FilterChip(
                                            selected = false,
                                            onClick = onSetLoopStart,
                                            label = { Text("In", fontSize = 10.5.sp) }
                                        )
                                        FilterChip(
                                            selected = false,
                                            onClick = onSetLoopEnd,
                                            label = { Text("Out", fontSize = 10.5.sp) }
                                        )
                                        FilterChip(
                                            selected = false,
                                            onClick = onLoopPeakSpike,
                                            label = { Text("Peak ±2s", fontSize = 10.5.sp) }
                                        )
                                        if (diffLoopEnabled) {
                                            TextButton(onClick = onClearLoop) {
                                                Text("Clear", fontSize = 11.sp, color = QAudioColors.StatusWarning)
                                            }
                                        }
                                    }

                                    // Blind ABX Quiz Panel
                                    if (abxActive) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(Color.White.copy(alpha = 0.05f))
                                                .padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Blind ABX Test",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = QAudioColors.LabCyan
                                                )
                                                Text(
                                                    text = "Score: $abxCorrect / $abxAttempts",
                                                    style = MonoReadoutStyle,
                                                    fontSize = 11.sp,
                                                    color = QAudioColors.TextPrimary
                                                )
                                            }
                                            if (!abxFeedback.isNullOrBlank()) {
                                                Text(
                                                    text = abxFeedback,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = QAudioColors.TextSecondary
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = { onGuessAbx(true) },
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text("X is A", fontSize = 12.sp, color = QAudioColors.TextPrimary)
                                                }
                                                OutlinedButton(
                                                    onClick = { onGuessAbx(false) },
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text("X is B", fontSize = 12.sp, color = QAudioColors.TextPrimary)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Side-by-side A vs B Quality Scorecard
                            if (state.resultA != null && state.resultB != null) {
                                QualityScorecardCard(
                                    fileNameA = state.fileNameA,
                                    a = state.resultA,
                                    fileNameB = state.fileNameB,
                                    b = state.resultB,
                                    nullResult = r
                                )
                            }

                            val tabs = listOf("$activeGraphPrefix Spectro", "$activeGraphPrefix RTA", "Timeline")
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                tabs.forEachIndexed { idx, label ->
                                    SegmentedButton(
                                        selected = graphTab == idx,
                                        onClick = { graphTab = idx },
                                        shape = SegmentedButtonDefaults.itemShape(idx, tabs.size),
                                        icon = {}
                                    ) {
                                        Text(label, fontSize = 11.sp, maxLines = 1)
                                    }
                                }
                            }

                            when (graphTab) {
                                0 -> SpectrogramCanvas(
                                    result = activeSpectralResult,
                                    dbFloor = dbFloor,
                                    palette = palette,
                                    playbackProgress = diffProgress,
                                    onSeekFraction = onSeekDiffFraction,
                                    isFullScreen = false
                                )
                                1 -> SpectrumRtaView(
                                    result = activeSpectralResult,
                                    dbFloor = dbFloor,
                                    isFullScreen = false
                                )
                                else -> DiffTimelineCard(
                                    result = r,
                                    diffProgress = diffProgress,
                                    isFullScreen = false
                                )
                            }
                        }
                    }
                }

                NullTestUiState.Idle -> Unit
            }
        }
        ForensicGlossarySheet(
            activeKey = activeGlossaryKey,
            analysisResult = (state as? NullTestUiState.Success)?.resultA,
            nullTestResult = (state as? NullTestUiState.Success)?.result,
            onSelectKey = { activeGlossaryKey = it },
            onDismiss = { activeGlossaryKey = null }
        )
        }
    }
}

@Composable
private fun QualityScorecardCard(
    fileNameA: String,
    a: NativeAnalysisResult,
    fileNameB: String,
    b: NativeAnalysisResult,
    nullResult: NativeNullTestResult
) {
    val summary = remember(a, b, nullResult) { buildQualityComparisonSummary(fileNameA, a, fileNameB, b, nullResult) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "A vs B Quality Scorecard",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = QAudioColors.TextPrimary
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(summary.badgeColor.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = summary.badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = summary.badgeColor
                    )
                }
            }

            Text(
                text = summary.reason,
                style = MaterialTheme.typography.bodySmall,
                color = QAudioColors.TextSecondary
            )

            HorizontalDivider(color = QAudioColors.GridLine)

            ScoreRow("Track", fileNameA.take(14), fileNameB.take(14), isHeader = true)
            ScoreRow("Verdict", a.verdict.label, b.verdict.label)
            ScoreRow(
                "Format",
                String.format(Locale.US, "%s %.1fk", shortScoreCodec(a.codecName), a.sampleRate / 1000f),
                String.format(Locale.US, "%s %.1fk", shortScoreCodec(b.codecName), b.sampleRate / 1000f)
            )
            ScoreRow(
                "File Size",
                formatFileSizeCompact(a.fileSizeBytes),
                formatFileSizeCompact(b.fileSizeBytes)
            )
            ScoreRow(
                "Cutoff",
                String.format(Locale.US, "%.1f kHz", a.detectedCutoffHz / 1000f),
                String.format(Locale.US, "%.1f kHz", b.detectedCutoffHz / 1000f)
            )
            ScoreRow(
                "True Bits",
                "${a.effectiveBits}/${a.containerBits}-bit",
                "${b.effectiveBits}/${b.containerBits}-bit"
            )
            ScoreRow(
                "True Peak",
                String.format(Locale.US, "%+.2f dBTP", a.truePeakDbtp),
                String.format(Locale.US, "%+.2f dBTP", b.truePeakDbtp)
            )
            ScoreRow("Clipped", "${a.clippedSamples}", "${b.clippedSamples}")
            ScoreRow(
                "DR / LUFS",
                String.format(Locale.US, "DR%d / %.1f", a.drScore, a.integratedLufs),
                String.format(Locale.US, "DR%d / %.1f", b.drScore, b.integratedLufs)
            )
        }
    }
}

private data class QualitySummary(
    val badgeText: String,
    val badgeColor: Color,
    val reason: String
)

private fun buildQualityComparisonSummary(
    nameA: String,
    a: NativeAnalysisResult,
    nameB: String,
    b: NativeAnalysisResult,
    nullResult: NativeNullTestResult
): QualitySummary {
    if (nullResult.verdict == NullTestVerdict.BIT_IDENTICAL) {
        return QualitySummary(
            badgeText = "IDENTICAL AUDIO",
            badgeColor = QAudioColors.LabTeal,
            reason = "Both files cancel to noise floor — identical PCM audio."
        )
    }
    if (nullResult.verdict == NullTestVerdict.UNRELATED_AUDIO) {
        return QualitySummary(
            badgeText = "DIFFERENT SONGS",
            badgeColor = QAudioColors.StatusWarning,
            reason = String.format(
                Locale.US,
                "Waveforms are uncorrelated (r = %.4f) — showing raw file specs only; null comparison requires two versions of the same track.",
                nullResult.correlation
            )
        )
    }

    var scoreA = 0
    var scoreB = 0
    val notes = mutableListOf<String>()

    fun rankVerdict(v: ForensicVerdict): Int = when (v) {
        ForensicVerdict.TRUE_HIRES -> 4
        ForensicVerdict.CD_QUALITY -> 3
        ForensicVerdict.UPSAMPLED_CD, ForensicVerdict.FAKE_24BIT -> 2
        ForensicVerdict.INCONCLUSIVE -> 1
        ForensicVerdict.LOSSY_TRANSCODE -> 0
    }

    val rvA = rankVerdict(a.verdict)
    val rvB = rankVerdict(b.verdict)
    if (rvA > rvB) {
        scoreA += 3
        notes += "A has cleaner source integrity (${a.verdict.label} vs ${b.verdict.label})"
    } else if (rvB > rvA) {
        scoreB += 3
        notes += "B has cleaner source integrity (${b.verdict.label} vs ${a.verdict.label})"
    }

    val validHighExtA = a.verdict == ForensicVerdict.TRUE_HIRES || a.verdict == ForensicVerdict.CD_QUALITY
    val validHighExtB = b.verdict == ForensicVerdict.TRUE_HIRES || b.verdict == ForensicVerdict.CD_QUALITY
    if (validHighExtA && a.detectedCutoffHz > b.detectedCutoffHz + 2000f) {
        scoreA += 2
        notes += String.format(Locale.US, "A extends higher (%.1f vs %.1f kHz)", a.detectedCutoffHz / 1000f, b.detectedCutoffHz / 1000f)
    } else if (validHighExtB && b.detectedCutoffHz > a.detectedCutoffHz + 2000f) {
        scoreB += 2
        notes += String.format(Locale.US, "B extends higher (%.1f vs %.1f kHz)", b.detectedCutoffHz / 1000f, a.detectedCutoffHz / 1000f)
    }

    val cleanPeakA = a.truePeakDbtp <= 0.0f && a.clippedSamples == 0
    val cleanPeakB = b.truePeakDbtp <= 0.0f && b.clippedSamples == 0
    if (cleanPeakA && !cleanPeakB) {
        scoreA += 2
        notes += String.format(Locale.US, "A avoids inter-sample clipping (%+.2f vs %+.2f dBTP)", a.truePeakDbtp, b.truePeakDbtp)
    } else if (cleanPeakB && !cleanPeakA) {
        scoreB += 2
        notes += String.format(Locale.US, "B avoids inter-sample clipping (%+.2f vs %+.2f dBTP)", b.truePeakDbtp, a.truePeakDbtp)
    } else if (b.clippedSamples >= maxOf(10, a.clippedSamples * 3) && b.clippedSamples - a.clippedSamples >= 200) {
        scoreA += 2
        notes += "A has far fewer clipped samples (${a.clippedSamples} vs ${b.clippedSamples})"
    } else if (a.clippedSamples >= maxOf(10, b.clippedSamples * 3) && a.clippedSamples - b.clippedSamples >= 200) {
        scoreB += 2
        notes += "B has far fewer clipped samples (${b.clippedSamples} vs ${a.clippedSamples})"
    }

    if (a.drScore >= b.drScore + 2) {
        scoreA += 2
        notes += "A has higher Dynamic Range (DR${a.drScore} vs DR${b.drScore})"
    } else if (b.drScore >= a.drScore + 2) {
        scoreB += 2
        notes += "B has higher Dynamic Range (DR${b.drScore} vs DR${a.drScore})"
    }

    val reasonText = if (notes.isEmpty()) {
        "Both releases show equivalent spectral bandwidth, headroom, and dynamics."
    } else {
        notes.joinToString("; ") + "."
    }

    return when {
        scoreA > scoreB -> QualitySummary("FILE A CLEANER", QAudioColors.LabCyan, reasonText)
        scoreB > scoreA -> QualitySummary("FILE B CLEANER", QAudioColors.LabTeal, reasonText)
        else -> QualitySummary("EQUIVALENT QUALITY", QAudioColors.TextSecondary, reasonText)
    }
}

@Composable
private fun ScoreRow(
    metric: String,
    valA: String,
    valB: String,
    isHeader: Boolean = false
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = metric,
            style = if (isHeader) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
            color = QAudioColors.TextSecondary,
            modifier = Modifier.weight(0.9f)
        )
        Text(
            text = valA,
            style = if (isHeader) MaterialTheme.typography.labelSmall else MonoReadoutStyle,
            color = if (isHeader) QAudioColors.LabCyan else QAudioColors.TextPrimary,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.1f).padding(end = 6.dp)
        )
        Text(
            text = valB,
            style = if (isHeader) MaterialTheme.typography.labelSmall else MonoReadoutStyle,
            color = if (isHeader) QAudioColors.LabTeal else QAudioColors.TextPrimary,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.1f)
        )
    }
}

@Composable
private fun DiffTimelineCard(
    result: NativeNullTestResult,
    diffProgress: Float = 0f,
    isFullScreen: Boolean
) {
    val dynTheme = LocalDynamicLabTheme.current
    val peakSec = result.maxDiffTimeSeconds.toInt().coerceAtLeast(0)
    val peakTimeStr = String.format(Locale.US, "%d:%02d", peakSec / 60, peakSec % 60)
    var scrubFraction by remember(result) { mutableStateOf<Float?>(null) }

    val cardMod = if (isFullScreen) {
        Modifier
            .fillMaxSize()
            .background(QAudioColors.SurfaceGraphite)
            .padding(16.dp)
    } else {
        Modifier.fillMaxWidth()
    }

    Card(
        modifier = cardMod,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Difference Over Time (dB)",
                    style = MaterialTheme.typography.titleSmall,
                    color = QAudioColors.TextPrimary
                )
                val frac = scrubFraction
                if (frac != null && result.diffTimelineDb.isNotEmpty()) {
                    val pts = result.diffTimelineDb
                    val idx = (frac * (pts.size - 1)).roundToInt().coerceIn(0, pts.lastIndex)
                    val tSec = (result.overlapDurationSeconds * frac).roundToInt().coerceAtLeast(0)
                    Text(
                        text = String.format(Locale.US, "%d:%02d • %.1f dB", tSec / 60, tSec % 60, pts[idx]),
                        style = MonoReadoutStyle,
                        fontSize = 11.sp,
                        color = dynTheme.accent
                    )
                } else {
                    Text(
                        text = String.format(Locale.US, "Peak @ %s: %.1f dB", peakTimeStr, result.maxDiffRelDb),
                        style = MonoReadoutStyle,
                        fontSize = 11.sp,
                        color = QAudioColors.StatusWarning
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isFullScreen) Modifier.weight(1f) else Modifier.height(220.dp))
            ) {
                Column(
                    modifier = Modifier
                        .width(34.dp)
                        .fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    listOf("0", "-30", "-60", "-90", "-120").forEach { lbl ->
                        Text(
                            text = lbl,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = QAudioColors.TextSecondary
                        )
                    }
                }

                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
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
                                onHorizontalDrag = { change, _ ->
                                    change.consume()
                                    if (size.width > 0) {
                                        scrubFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                                    }
                                }
                            )
                        }
                ) {
                    for (i in 1..3) {
                        val y = size.height * (i / 4f)
                        drawLine(
                            color = QAudioColors.GridLine.copy(alpha = 0.5f),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1f
                        )
                    }

                    val pts = result.diffTimelineDb
                    if (pts.size >= 2) {
                        val linePath = Path()
                        pts.forEachIndexed { idx, db ->
                            val x = (idx.toFloat() / (pts.size - 1)) * size.width
                            val norm = ((db + 120f) / 120f).coerceIn(0f, 1f)
                            val y = size.height * (1f - norm)
                            if (idx == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
                        }
                        drawPath(linePath, color = dynTheme.accent, style = Stroke(width = 2.5f))
                    }

                    if (diffProgress > 0f) {
                        val px = diffProgress.coerceIn(0f, 1f) * size.width
                        drawLine(
                            color = Color.White.copy(alpha = 0.7f),
                            start = Offset(px, 0f),
                            end = Offset(px, size.height),
                            strokeWidth = 1.5f
                        )
                    }

                    scrubFraction?.let { frac ->
                        val sx = frac * size.width
                        drawLine(
                            color = dynTheme.secondaryAccent.copy(alpha = 0.85f),
                            start = Offset(sx, 0f),
                            end = Offset(sx, size.height),
                            strokeWidth = 1.5f
                        )
                        if (pts.isNotEmpty()) {
                            val idx = (frac * (pts.size - 1)).roundToInt().coerceIn(0, pts.lastIndex)
                            val norm = ((pts[idx] + 120f) / 120f).coerceIn(0f, 1f)
                            val sy = size.height * (1f - norm)
                            drawCircle(color = dynTheme.secondaryAccent, radius = 5f, center = Offset(sx, sy))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 34.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val dur = result.overlapDurationSeconds.coerceAtLeast(0.0)
                for (i in 0..4) {
                    val sec = (dur * i / 4.0).roundToInt()
                    Text(
                        text = String.format(Locale.US, "%d:%02d", sec / 60, sec % 60),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = QAudioColors.TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun NullMetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    glossaryKey: String? = null
) {
    Column(
        modifier = modifier
            .padding(end = 8.dp)
            .then(if (glossaryKey != null) Modifier.glossaryTrigger(glossaryKey) else Modifier)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = QAudioColors.TextSecondary
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MonoReadoutStyle,
            color = QAudioColors.TextPrimary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun shortScoreCodec(rawCodec: String): String {
    val c = rawCodec.trim().lowercase(Locale.US)
    return when {
        c.startsWith("mp3") -> "MP3"
        c == "flac" -> "FLAC"
        c == "alac" -> "ALAC"
        c == "aac" -> "AAC"
        c == "opus" -> "Opus"
        c == "vorbis" -> "OGG"
        c == "ape" -> "APE"
        c == "wavpack" -> "WV"
        c.startsWith("dsd_") -> "DSD"
        c.startsWith("pcm_") -> "PCM"
        c.isBlank() -> "AUDIO"
        else -> rawCodec.uppercase(Locale.US)
    }
}

private fun buildNullTestReport(state: NullTestUiState.Success): String {
    val r = state.result
    val chLabel = when (state.channelMode) {
        1 -> "Ch 1 (Left)"
        2 -> "Ch 2 (Right)"
        else -> "Stereo Mix"
    }
    val peakSec = r.maxDiffTimeSeconds.toInt().coerceAtLeast(0)
    return buildString {
        appendLine("Q-Audio Null Test Forensic Report")
        appendLine("==============================")
        appendLine("File A: ${state.fileNameA}")
        appendLine("File B: ${state.fileNameB}")
        appendLine("Channel: $chLabel")
        appendLine("Verdict: ${r.verdict.label}")
        appendLine(String.format(Locale.US, "Null Depth: %.2f dB (RMS residual %.2f dBFS)", r.nullDepthDb, r.residualRmsDbfs))
        appendLine(String.format(Locale.US, "Peak Residual: %.2f dB @ %d:%02d", r.maxDiffRelDb, peakSec / 60, peakSec % 60))
        appendLine(String.format(Locale.US, "Correlation: %.6f", r.correlation))
        appendLine(
            String.format(
                Locale.US,
                "Alignment: %d samples + %+.3f sub-sample (%+.3f ms) @ %d Hz",
                r.offsetSamples,
                r.fractionalOffsetSamples,
                r.offsetMs,
                r.targetSampleRate
            )
        )
        appendLine(String.format(Locale.US, "Gain Diff: %+.3f dB • Polarity: %s", r.gainDiffDb, if (r.isPolarityInverted) "Inverted" else "Normal"))
        state.resultA?.let { a ->
            appendLine(String.format(Locale.US, "A Specs: %s | %.1f kHz %d-bit | %.1f LUFS | %+.2f dBTP | DR%d | %d clips", a.codecName, a.sampleRate / 1000f, a.containerBits, a.integratedLufs, a.truePeakDbtp, a.drScore, a.clippedSamples))
        }
        state.resultB?.let { b ->
            appendLine(String.format(Locale.US, "B Specs: %s | %.1f kHz %d-bit | %.1f LUFS | %+.2f dBTP | DR%d | %d clips", b.codecName, b.sampleRate / 1000f, b.containerBits, b.integratedLufs, b.truePeakDbtp, b.drScore, b.clippedSamples))
        }
    }
}
