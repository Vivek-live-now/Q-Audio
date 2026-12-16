package com.qaudio.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qaudio.nativebridge.ForensicVerdict
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.nativebridge.NativeNullTestResult
import com.qaudio.ui.theme.LocalDynamicLabTheme
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale

val LocalGlossaryOpener = staticCompositionLocalOf<(String) -> Unit> { {} }

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.glossaryTrigger(termKey: String): Modifier = composed {
    val openGlossary = LocalGlossaryOpener.current
    val haptic = LocalHapticFeedback.current
    this.combinedClickable(
        onClick = { openGlossary(termKey) },
        onLongClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            openGlossary(termKey)
        }
    )
}

data class GlossaryEntry(
    val key: String,
    val title: String,
    val category: String,
    val meaning: String,
    val targets: String,
    val liveInsight: (NativeAnalysisResult?, NativeNullTestResult?) -> String?
)

object ForensicGlossaryCatalog {
    val entries: List<GlossaryEntry> = listOf(
        GlossaryEntry(
            key = "cutoff",
            title = "Spectral Cutoff & Aliasing",
            category = "Spectral Forensics",
            meaning = "The highest frequency where real musical energy drops off into the background noise floor. Lossy codecs (MP3/AAC) slice off highs around 16–20 kHz, while upsampled 44.1 kHz masters hit a wall around 21–22 kHz.",
            targets = "True Hi-Res: continuous >24.5 kHz • Clean CD: ~21–22 kHz • Lossy MP3/AAC: <20.5 kHz",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(
                        Locale.US,
                        "This track reaches %.1f kHz (%s): %s",
                        it.detectedCutoffHz / 1000f,
                        it.verdict.label,
                        it.explanation
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "true_bits",
            title = "True Bit Depth (LSB Activity)",
            category = "Quantization Forensics",
            meaning = "Counts how many PCM quantization bits actually carry real signal/noise entropy. Zero-padded 24-bit files have dead lowest 8 bits because the audio originally came from 16-bit CD.",
            targets = "Genuine 24-bit: 20–24 active bits • Clean 16-bit CD: 16/16 bits • Fake 24-bit: 16/24 bits",
            liveInsight = { res, _ ->
                res?.let {
                    if (it.isFake24Bit) {
                        "Detected ${it.effectiveBits} active bits inside a ${it.containerBits}-bit container — lower bits are zero-padded."
                    } else {
                        "${it.effectiveBits} active bits inside a ${it.containerBits}-bit container with normal LSB entropy."
                    }
                }
            }
        ),
        GlossaryEntry(
            key = "sample_rate",
            title = "Sample Rate & Nyquist Limit",
            category = "Digital Sampling",
            meaning = "Number of audio snapshots taken per second. By Nyquist's theorem, the maximum frequency a file can represent is half the sample rate (e.g., 44.1 kHz -> 22.05 kHz; 96 kHz -> 48.0 kHz).",
            targets = "CD Standard: 44.1 kHz • Video/Studio: 48 kHz • Hi-Res: 88.2 / 96 / 192 kHz",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(
                        Locale.US,
                        "%.1f kHz sample rate supports up to %.1f kHz Nyquist frequency.",
                        it.sampleRate / 1000f,
                        it.sampleRate / 2000f
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "lufs",
            title = "Integrated LUFS (EBU R128 / BS.1770-4)",
            category = "Loudness & Dynamics",
            meaning = "Perceptual loudness averaged across the full song using K-weighting (modeling human ear sensitivity) with silence gating. Unlike raw RMS, it tracks how loud a track actually feels.",
            targets = "Streaming Reference: -14 LUFS • Dynamic Masters: -16 to -12 LUFS • Heavily Limited: >-9 LUFS",
            liveInsight = { res, _ ->
                res?.let {
                    val note = when {
                        it.integratedLufs > -9f -> "Very loud master — heavily compressed/limited."
                        it.integratedLufs > -13f -> "Moderately hot modern master."
                        else -> "Preserves comfortable headroom for streaming."
                    }
                    String.format(Locale.US, "Measured %.1f LUFS (LRA %.1f LU). %s", it.integratedLufs, it.loudnessRangeLu, note)
                }
            }
        ),
        GlossaryEntry(
            key = "true_peak",
            title = "True Peak (dBTP)",
            category = "Headroom & Clipping",
            meaning = "Measures analog reconstruction peaks BETWEEN digital samples using 4× oversampling. A song with 0.00 dBFS digital samples can still overshoot +0.5 dBTP inside your DAC.",
            targets = "Ideal: <= -1.0 dBTP • Safe: <= 0.0 dBTP • Intersample Overs: > 0.0 dBTP",
            liveInsight = { res, _ ->
                res?.let {
                    if (it.truePeakDbtp > 0.0f) {
                        String.format(Locale.US, "%+.2f dBTP — inter-sample reconstruction peaks exceed 0 dBFS!", it.truePeakDbtp)
                    } else {
                        String.format(Locale.US, "%+.2f dBTP — clean true-peak headroom with no inter-sample overs.", it.truePeakDbtp)
                    }
                }
            }
        ),
        GlossaryEntry(
            key = "dr_score",
            title = "TT Dynamic Range (DR Score)",
            category = "Dynamics Forensics",
            meaning = "Compares the 2nd highest peak against the RMS loudness of the loudest 20% of 3-second blocks. Lower DR means transients were squashed by brickwall limiting.",
            targets = "DR12+: Very Dynamic • DR8–DR11: Balanced Modern • DR7 or lower: Loudness-War Squashed",
            liveInsight = { res, _ ->
                res?.let {
                    "Scores DR${it.drScore} (Crest Factor ${String.format(Locale.US, "%.1f dB", it.crestFactorDb)})."
                }
            }
        ),
        GlossaryEntry(
            key = "clipped_samples",
            title = "Clipped Samples",
            category = "Headroom & Clipping",
            meaning = "Count of raw PCM samples hitting >= -0.001 dBFS full-scale ceiling. Flat-topped waveforms add harsh odd-order harmonic distortion.",
            targets = "Clean Master: 0 clips • Minor Peaks: <50 • Heavy Digital Clipping: >200",
            liveInsight = { res, _ ->
                res?.let {
                    "Total: ${it.clippedSamples} clips (Ch 1: ${it.ch1ClippedSamples}, Ch 2: ${it.ch2ClippedSamples})."
                }
            }
        ),
        GlossaryEntry(
            key = "lra",
            title = "Loudness Range (LRA)",
            category = "Loudness & Dynamics",
            meaning = "Variation in short-term (3-second) loudness between the 10th and 95th percentiles. Tells you how much quiet verses contrast against loud choruses.",
            targets = "Wide Acoustic/Classical: >8 LU • Balanced Pop/Rock: 4–7 LU • Flat Wall of Sound: <3 LU",
            liveInsight = { res, _ ->
                res?.let { String.format(Locale.US, "Loudness variation across track is %.1f LU.", it.loudnessRangeLu) }
            }
        ),
        GlossaryEntry(
            key = "correlation",
            title = "Stereo Phase Correlation",
            category = "Stereo Forensics",
            meaning = "Measures similarity between Left and Right channels from -1.0 (completely out-of-phase, cancels in mono) to +1.0 (identical mono). Healthy stereo music normally sits between +0.25 and +0.85.",
            targets = "Healthy Stereo: +0.25 to +0.85 • Dual-Mono Fake Stereo: >= +0.99 • Phase Problem: < 0.0",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(
                        Locale.US,
                        "Average %+.3f (min block %+.3f) — %s.",
                        it.stereoCorrelation,
                        it.minStereoCorrelation,
                        it.stereoStatusLabel
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "ms_ratio",
            title = "Mid / Side Ratio & L/R Balance",
            category = "Stereo Forensics",
            meaning = "Mid = (L+R) center mono energy; Side = (L−R) stereo width energy. Positive M/S dB means center-focused mix; near 0 dB means very wide stereo.",
            targets = "Typical Stereo Mix: +3 to +12 dB • Wide Spatial Mix: -1 to +3 dB • Balance Offset: ~0.0 dB",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(Locale.US, "M/S ratio %+.1f dB, L/R level balance %+.2f dB.", it.midSideRatioDb, it.stereoBalanceDb)
                }
            }
        ),
        GlossaryEntry(
            key = "null_depth",
            title = "Null Depth (A − B Residual)",
            category = "Null Test Forensics",
            meaning = "After sample-rate matching, fractional alignment, polarity check, and gain matching, subtracts File B from File A. Lower dB means closer audio match (-120 dB = exact cancellation).",
            targets = "Bit-Identical: <= -95 dB • Near-Identical/Dither: -60 to -95 dB • SRC/Lossy Diff: -22 to -60 dB",
            liveInsight = { _, nt ->
                nt?.let {
                    String.format(
                        Locale.US,
                        "Residual sits %.1f dB below reference (%+.2f ms / %.1f smp offset, %.5f correlation).",
                        it.nullDepthDb,
                        it.offsetMs,
                        it.offsetSamples + it.fractionalOffsetSamples,
                        it.correlation
                    )
                }
            }
        )
    )

    fun find(key: String): GlossaryEntry =
        entries.firstOrNull { it.key == key } ?: entries.first()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForensicGlossarySheet(
    activeKey: String?,
    analysisResult: NativeAnalysisResult?,
    nullTestResult: NativeNullTestResult?,
    onSelectKey: (String) -> Unit,
    onDismiss: () -> Unit
) {
    if (activeKey == null) return
    val entry = ForensicGlossaryCatalog.find(activeKey)
    val dynTheme = LocalDynamicLabTheme.current
    val liveText = entry.liveInsight(analysisResult, nullTestResult)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = QAudioColors.SurfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(dynTheme.accent.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = entry.category,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = dynTheme.accent
                    )
                }
                Text(
                    text = "Tap or hold any metric",
                    style = MaterialTheme.typography.labelSmall,
                    color = QAudioColors.TextSecondary
                )
            }

            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = QAudioColors.TextPrimary
            )

            Text(
                text = entry.meaning,
                style = MaterialTheme.typography.bodyMedium,
                color = QAudioColors.TextPrimary
            )

            if (!liveText.isNullOrBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, dynTheme.secondaryAccent.copy(alpha = 0.35f)),
                    colors = CardDefaults.cardColors(containerColor = dynTheme.secondaryAccent.copy(alpha = 0.10f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "LIVE READING ON THIS TRACK",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = dynTheme.secondaryAccent
                        )
                        Text(
                            text = liveText,
                            style = MaterialTheme.typography.bodySmall,
                            color = QAudioColors.TextPrimary
                        )
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = QAudioColors.ViewportBlack)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "REFERENCE TARGETS",
                        style = MaterialTheme.typography.labelSmall,
                        color = QAudioColors.TextSecondary
                    )
                    Text(
                        text = entry.targets,
                        style = MaterialTheme.typography.bodySmall,
                        color = QAudioColors.LabTeal
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ForensicGlossaryCatalog.entries.forEach { item ->
                    FilterChip(
                        selected = item.key == entry.key,
                        onClick = { onSelectKey(item.key) },
                        label = { Text(item.title.substringBefore(" ("), fontSize = 11.sp) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}
