package com.qaudio.ui.components

import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.nativebridge.NativeNullTestResult
import com.qaudio.ui.theme.LocalDynamicLabTheme
import com.qaudio.ui.theme.MonoReadoutStyle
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

data class GlossaryGaugeSpec(
    val minLabel: String,
    val midLabel: String,
    val maxLabel: String,
    val markerFraction: Float, // 0..1 position of this track's reading
    val goodStart: Float,      // 0..1 green zone start
    val goodEnd: Float         // 0..1 green zone end
)

data class GlossaryEntry(
    val key: String,
    val title: String,
    val category: String,
    val meaning: String,
    val targets: String,
    val liveInsight: (NativeAnalysisResult?, NativeNullTestResult?) -> String?,
    val gaugeSpec: (NativeAnalysisResult?, NativeNullTestResult?) -> GlossaryGaugeSpec? = { _, _ -> null }
)

object ForensicGlossaryCatalog {
    val entries: List<GlossaryEntry> = listOf(
        GlossaryEntry(
            key = "cutoff",
            title = "Spectral Cutoff & Aliasing",
            category = "Spectral Forensics",
            meaning = "The highest frequency where real musical energy drops off into the background noise floor. Lossy codecs (MP3/AAC) slice off highs around 16–20 kHz, while upsampled 44.1 kHz masters hit a wall around 21–22 kHz. Q-Audio also applies dual-curve spike suppression and log-dB HF shelf detection to catch faint bursts above a 16 kHz shelf.",
            targets = "True Hi-Res: >24.5 kHz continuous • Clean CD: ~21–22 kHz • Lossy MP3/AAC: <20.5 kHz",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(
                        Locale.US,
                        "Reaches %.1f kHz (%s): %s",
                        it.detectedCutoffHz / 1000f,
                        it.verdict.label,
                        it.explanation
                    )
                }
            },
            gaugeSpec = { res, _ ->
                res?.let {
                    val nyq = (it.sampleRate / 2f).coerceAtLeast(22050f)
                    val frac = (it.detectedCutoffHz / nyq).coerceIn(0f, 1f)
                    GlossaryGaugeSpec(
                        minLabel = "0 kHz",
                        midLabel = String.format(Locale.US, "%.1fk", nyq / 2000f),
                        maxLabel = String.format(Locale.US, "%.1fk Nyq", nyq / 1000f),
                        markerFraction = frac,
                        goodStart = (20600f / nyq).coerceIn(0f, 0.95f),
                        goodEnd = 1f
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "true_bits",
            title = "True Bit Depth (LSB Activity)",
            category = "Quantization Forensics",
            meaning = "Counts how many PCM quantization bits actually carry real signal/noise entropy. Zero-padded 24-bit files have dead lowest 8 bits because the audio originally came from 16-bit CD. Lossy codecs (MP3/AAC/Opus) have no native PCM bit depth.",
            targets = "Genuine 24-bit: 20–24 active bits • Clean 16-bit CD: 16/16 bits • Fake 24-bit: 16/24 bits",
            liveInsight = { res, _ ->
                res?.let {
                    when {
                        !it.isLosslessCodec -> "Lossy codec (${it.friendlyCodecName}) — no fixed PCM bit depth; decoder outputs ${it.decodedSampleFormat}."
                        it.isFake24Bit -> "Detected ${it.effectiveBits} active bits inside a ${it.containerBits}-bit container — lower bits are zero-padded."
                        else -> "${it.effectiveBits} active bits inside a ${it.containerBits}-bit container with normal LSB entropy."
                    }
                }
            },
            gaugeSpec = { res, _ ->
                res?.takeIf { it.isLosslessCodec }?.let {
                    val maxB = it.containerBits.coerceAtLeast(16).toFloat()
                    GlossaryGaugeSpec(
                        minLabel = "0 bit",
                        midLabel = "16 bit",
                        maxLabel = "${it.containerBits} bit",
                        markerFraction = (it.effectiveBits / maxB).coerceIn(0f, 1f),
                        goodStart = (16f / maxB).coerceIn(0f, 1f),
                        goodEnd = 1f
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "sample_rate",
            title = "Sample Rate & Nyquist Limit",
            category = "Digital Sampling",
            meaning = "Number of audio snapshots taken per second. By Nyquist's theorem, the maximum frequency a file can represent is half the sample rate (44.1 kHz -> 22.05 kHz; 96 kHz -> 48.0 kHz).",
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
            key = "codec",
            title = "Codec & Container Format",
            category = "Encoding Forensics",
            meaning = "Audio compression codec (FLAC, ALAC, PCM, DSD = lossless; MP3, AAC, Opus = lossy) and file wrapper. Lossless wrappers preserve exact studio PCM — unless a lossy file was re-saved inside FLAC/ALAC.",
            targets = "Archival Lossless: FLAC / ALAC / WAV / DSD • Avoid upscaled/FFmpeg-repacked transcodes",
            liveInsight = { res, _ ->
                res?.let {
                    val enc = it.encoderTag.ifBlank { "No encoder tag" }
                    "${it.codecName.uppercase(Locale.US)} (${if (it.isLosslessCodec) "Lossless" else "Lossy"}) • $enc"
                }
            }
        ),
        GlossaryEntry(
            key = "lufs",
            title = "Integrated LUFS (EBU R128)",
            category = "Loudness & Dynamics",
            meaning = "Perceptual loudness averaged across the full song using K-weighting (modeling human ear sensitivity) with silence gating. Unlike raw RMS, it reflects how loud a track actually sounds.",
            targets = "Streaming Ref: -14 LUFS • Dynamic Masters: -16 to -12 LUFS • Loudness-War: >-9 LUFS",
            liveInsight = { res, _ ->
                res?.let {
                    val note = when {
                        it.integratedLufs > -9f -> "Very loud master — heavily limited."
                        it.integratedLufs > -13f -> "Moderately hot modern master."
                        else -> "Preserves clean streaming headroom."
                    }
                    String.format(Locale.US, "%.1f LUFS (LRA %.1f LU). %s", it.integratedLufs, it.loudnessRangeLu, note)
                }
            },
            gaugeSpec = { res, _ ->
                res?.let {
                    // Range -30 .. 0 LUFS; ideal -24..-12
                    GlossaryGaugeSpec(
                        minLabel = "-30",
                        midLabel = "-14 Ref",
                        maxLabel = "0 LUFS",
                        markerFraction = ((it.integratedLufs + 30f) / 30f).coerceIn(0f, 1f),
                        goodStart = ((-24f + 30f) / 30f),
                        goodEnd = ((-11f + 30f) / 30f)
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "true_peak",
            title = "True Peak (dBTP)",
            category = "Headroom & Clipping",
            meaning = "Estimates analog peaks BETWEEN digital samples via a 64-tap 4× oversampling Kaiser polyphase FIR filter. A track hitting 0.00 dBFS digitally can still overshoot inside your DAC reconstruction filter. Note: >0 dBTP indicates inter-sample overs, not proof that the original master was hard-clipped.",
            targets = "Ideal: <= -1.0 dBTP • Safe: <= 0.0 dBTP • Inter-sample Overs: > 0.0 dBTP",
            liveInsight = { res, _ ->
                res?.let {
                    if (it.truePeakDbtp > 0.0f) {
                        String.format(Locale.US, "%+.2f dBTP — inter-sample peaks exceed 0 dBFS!", it.truePeakDbtp)
                    } else {
                        String.format(Locale.US, "%+.2f dBTP — clean headroom with no inter-sample overs.", it.truePeakDbtp)
                    }
                }
            },
            gaugeSpec = { res, _ ->
                res?.let {
                    // Range -6 .. +2 dBTP; safe <= 0 (0.75)
                    GlossaryGaugeSpec(
                        minLabel = "-6 dBTP",
                        midLabel = "0.0 Limit",
                        maxLabel = "+2 dBTP",
                        markerFraction = ((it.truePeakDbtp + 6f) / 8f).coerceIn(0f, 1f),
                        goodStart = 0f,
                        goodEnd = 0.75f
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "sample_peak",
            title = "Sample Peak vs RMS",
            category = "Level Metering",
            meaning = "Sample Peak is the single highest discrete PCM sample relative to 0 dBFS. Average RMS is long-term average energy — the gap between them reflects transient punch.",
            targets = "Clean Sample Peak: <= -0.1 dBFS • RMS near -7 to -9 dBFS means heavily limited pop",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(Locale.US, "Sample Peak %.2f dBFS, Average RMS %.2f dBFS.", it.samplePeakDbfs, it.rmsDbfs)
                }
            }
        ),
        GlossaryEntry(
            key = "dr_score",
            title = "TT Dynamic Range (DR Score)",
            category = "Dynamics Forensics",
            meaning = "Compares the 2nd highest peak against the RMS loudness of the loudest 20% of 3-second blocks. Lower DR means drum hits and transients were crushed by brickwall limiting.",
            targets = "DR12+: Very Dynamic • DR8–DR11: Balanced Modern • DR7 or lower: Brickwall Squashed",
            liveInsight = { res, _ ->
                res?.let {
                    "Overall DR${it.drScore} (Ch 1 DR${it.ch1DrScore}, Ch 2 DR${it.ch2DrScore})."
                }
            },
            gaugeSpec = { res, _ ->
                res?.let {
                    GlossaryGaugeSpec(
                        minLabel = "DR0",
                        midLabel = "DR10",
                        maxLabel = "DR20",
                        markerFraction = (it.drScore / 20f).coerceIn(0f, 1f),
                        goodStart = 0.50f,
                        goodEnd = 1.0f
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "crest_factor",
            title = "Crest Factor (Peak − RMS)",
            category = "Dynamics Forensics",
            meaning = "Exact difference in dB between Peak level and long-term Average RMS level across the entire song (many apps label this 'Dynamic Range (dB)').",
            targets = "Acoustic/Dynamic: >13 dB • Balanced: 10–13 dB • Heavily Limited: <9.5 dB",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(Locale.US, "Crest Factor is %.1f dB (Peak %.2f − RMS %.2f).", it.crestFactorDb, it.samplePeakDbfs, it.rmsDbfs)
                }
            }
        ),
        GlossaryEntry(
            key = "clipped_samples",
            title = "Near-FS Samples & Clip Runs",
            category = "Headroom & Clipping",
            meaning = "Separates isolated near-full-scale touches (|x| ≥ 0.9999 / −0.0009 dBFS) from consecutive same-polarity runs (≥ 2 samples). Float-decoded lossy audio (MP3/AAC) can exceed 1.0 (+dBFS) via MDCT overshoot, so strict >0 dBFS overs are shown separately.",
            targets = "Clean Master: 0 runs • Isolated peaks: minor • Sustained consecutive runs: audible distortion risk",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(
                        Locale.US,
                        "Near-FS: %,d smp (%,d > 0 dBFS) • %,d consecutive runs (longest %d smp).",
                        it.clippedSamples,
                        it.strictOverSamples,
                        it.clipEvents,
                        it.longestClipSamples
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "flat_top",
            title = "Flat-Top Clipping Events",
            category = "Headroom & Clipping",
            meaning = "Detects ≥ 3 consecutive same-polarity samples near full scale (|x| ≥ 0.98 / −0.18 dBFS) whose step difference is tiny (|Δx| ≤ 0.0005). Catches true hard-clipped peaks even if a master was later turned down slightly below 0 dBFS. Note: lossy re-encoding can round off originally flat tops.",
            targets = "Clean Master: None • Hard-limited / clipped PCM master: multiple flat-top events",
            liveInsight = { res, _ ->
                res?.let {
                    if (it.flatTopEvents > 0) {
                        String.format(Locale.US, "%,d flat-top events (%,d samples).", it.flatTopEvents, it.flatTopSamples)
                    } else {
                        "No sustained flat-top runs detected."
                    }
                }
            }
        ),
        GlossaryEntry(
            key = "intersample_overs",
            title = "Intersample Overs (> 0 dBTP)",
            category = "Headroom & Clipping",
            meaning = "Counts reconstructed inter-sample points from the 4× Kaiser FIR filter exceeding 0.0 dBTP while discrete samples remain ≤ 0 dBFS. Signals potential DAC reconstruction clipping rather than proof of hard mastering clips.",
            targets = "Clean Headroom: 0 overs • Loud modern masters often trigger hundreds–thousands",
            liveInsight = { res, _ ->
                res?.let { String.format(Locale.US, "%,d reconstructed inter-sample points exceed 0 dBTP.", it.intersampleOvers) }
            }
        ),
        GlossaryEntry(
            key = "plr",
            title = "PLR (Peak-to-Loudness Ratio)",
            category = "Loudness & Dynamics",
            meaning = "Difference between True Peak (dBTP) and Integrated Loudness (LUFS). Measures macro dynamic breathing room relative to perceived volume.",
            targets = "Very Dynamic: ≥ 14 dB • Balanced: 10–13 dB • Heavily Limited: < 9 dB",
            liveInsight = { res, _ ->
                res?.let { String.format(Locale.US, "PLR %.1f dB (True Peak %+.2f − Integrated %.1f).", it.plrDb, it.truePeakDbtp, it.integratedLufs) }
            }
        ),
        GlossaryEntry(
            key = "dc_offset",
            title = "DC Offset (%)",
            category = "Signal Integrity",
            meaning = "Mean sample value across the track as a percentage of full scale. A non-zero DC bias shifts the waveform off-center, wasting headroom and risking pops on edits or filters.",
            targets = "Clean: within ±0.05% • Noticeable bias: > ±0.2%",
            liveInsight = { res, _ ->
                res?.let { String.format(Locale.US, "Overall %+.4f%% (Ch 1 %+.4f%%, Ch 2 %+.4f%%).", it.dcOffsetPct, it.ch1DcOffsetPct, it.ch2DcOffsetPct) }
            }
        ),
        GlossaryEntry(
            key = "replay_gain",
            title = "ReplayGain 2.0 & Headroom",
            category = "Loudness Standards",
            meaning = "Suggested Track Gain normalizes perceived loudness to −18.0 LUFS (ReplayGain 2.0). Headroom shows remaining space below −1.0 dBTP before applying gain; 'After Gain' projects the resulting True Peak.",
            targets = "After Gain <= −1.0 dBTP: safe DAC headroom • Negative Headroom: true peak exceeds −1.0 dBTP",
            liveInsight = { res, _ ->
                res?.let {
                    val tag = it.tagTrackGainDb?.let { g -> String.format(Locale.US, "%+.2f dB", g) } ?: "No tag"
                    String.format(Locale.US, "Suggested %+.2f dB (post %+.2f dBTP) • Tag: %s.", it.suggestedTrackGainDb, it.afterSuggestedGainDbtp, tag)
                }
            }
        ),
        GlossaryEntry(
            key = "silence_gaps",
            title = "Leading/Trailing Silence & Gaps",
            category = "Signal Integrity",
            meaning = "Measures continuous silence below −60 dBFS before the track starts, after it ends, and any internal dropouts lasting ≥ 0.5 s between first and last active audio.",
            targets = "Clean master: minimal leading silence, no unintended internal gaps",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(Locale.US, "Lead %.2f s • Trail %.2f s • Internal gaps: %d.", it.leadingSilenceSec, it.trailingSilenceSec, it.internalGapCount)
                }
            }
        ),
        GlossaryEntry(
            key = "band_energy",
            title = "Relative Frequency Band Balance",
            category = "Frequency Forensics",
            meaning = "Splits the track with 4th-order Butterworth (BW4, 24 dB/oct) power-complementary crossover filters into Subsonic (<30 Hz), Bass (30–250 Hz), Mid (250–4000 Hz), and Treble (>4000 Hz). Values show each band's share of total energy in dB (all 4 sum to 0 dB). During playback, live bars run at 10 Hz (100 ms) from the exact same BW4 filters over white tick marks showing the whole-track average.",
            targets = "Subsonic < −20 dB typically • Balanced mixes anchor power in Bass & Mid",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(Locale.US, "Sub %.1f • Bass %.1f • Mid %.1f • Treble %.1f dB.", it.bandSubsonicDb, it.bandBassDb, it.bandMidDb, it.bandTrebleDb)
                }
            }
        ),
        GlossaryEntry(
            key = "psr",
            title = "PSR (3 s Peak-to-Short-Term Loudness)",
            category = "Loudness & Dynamics",
            meaning = "Short-window dynamic headroom defined as TP_3s(t) − LUFS_ST(t), gated to active sections where LUFS_ST > −40 LUFS. Unlike track-wide PLR, PSR uses each 3-second window's own True Peak so one loud transient never distorts quieter sections.",
            targets = "Open/Dynamic: >8 dB • Loud Master: 6–8 dB • Heavily Limited: <6 dB",
            liveInsight = { res, _ ->
                if (res != null && res.hasPsrStats) {
                    String.format(Locale.US, "Min PSR %.1f dB @ %s • Avg PSR %.1f dB.", res.minPsrDb, formatPreciseTime(res.minPsrSec), res.avgPsrDb)
                } else null
            }
        ),
        GlossaryEntry(
            key = "lufs_histogram",
            title = "Short-Term Loudness Distribution",
            category = "Loudness & Dynamics",
            meaning = "Histogram of 3-second short-term LUFS values across −45 to 0 LUFS (1 LU bins). A wide spread indicates expressive verses and choruses; a tall narrow spike means constant loudness. Target chips are optional playback normalization references, not hard mastering rules.",
            targets = "Streaming ref: −14 LUFS • Apple ref: −16 LUFS • RG2 ref: −18 LUFS • EBU R128: −23 LUFS",
            liveInsight = { res, _ ->
                res?.let { String.format(Locale.US, "Integrated %.1f LUFS • LRA %.1f LU.", it.integratedLufs, it.loudnessRangeLu) }
            }
        ),
        GlossaryEntry(
            key = "nebula_scope",
            title = "Stereo Nebula Scope (Frequency × Pan)",
            category = "Stereo Forensics",
            meaning = "2D heatmap built from packed L/R STFT frames plotting log frequency vertically (20 Hz to Nyquist) against energy pan horizontally (Hard Left to Hard Right). Shows where stereo width actually lives across the spectrum.",
            targets = "Typical mix: centered bass (<120 Hz), wider mids/highs. Narrowing at high frequencies may reflect mixing choices, stereo encoding, or joint-stereo processing.",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(Locale.US, "Track average correlation %+.3f • M/S %+.1f dB.", it.stereoCorrelation, it.midSideRatioDb)
                }
            }
        ),
        GlossaryEntry(
            key = "wave_scope",
            title = "Zoomable Wave Scope (PCM + 4× FIR)",
            category = "Loudness & Dynamics",
            meaning = "Inspects exact decoded PCM samples alongside the BS.1770-4 64-tap 4× Kaiser FIR reconstructed curve around peaks, clips, or the playhead. Red dots above ±1.0 (0 dBFS) expose intersample overs that hide between raw samples.",
            targets = "Clean master: 4× FIR curve stays below −1.0 dBTP (or 0.0 dBTP ceiling) with rounded transient peaks.",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(Locale.US, "Sample Peak %.2f dBFS • True Peak %+.2f dBTP • %,d intersample overs.", it.samplePeakDbfs, it.truePeakDbtp, it.intersampleOvers)
                }
            }
        ),
        GlossaryEntry(
            key = "stereo_timeline",
            title = "Correlation & Width Timeline",
            category = "Stereo Forensics",
            meaning = "Plots two separate 10 Hz traces over time: Phase Correlation (−1 out-of-phase to +1 mono, red dips show cancellation risk) and Stereo Width (Side energy share: 0% mono, ~50% uncorrelated wide stereo, 100% pure side).",
            targets = "Correlation > 0.0 (avoid sustained red dips) • Width 5–50% typical stereo music",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(Locale.US, "Track avg correlation %+.3f • min block %+.3f.", it.stereoCorrelation, it.minStereoCorrelation)
                }
            }
        ),
        GlossaryEntry(
            key = "lra",
            title = "Loudness Range (LRA)",
            category = "Loudness & Dynamics",
            meaning = "Variation in short-term (3-second) loudness between the 10th and 95th percentiles. Shows how much quiet verses breathe compared to loud choruses.",
            targets = "Wide Acoustic/Classical: >8 LU • Balanced Pop/Rock: 4–7 LU • Flat Wall: <3 LU",
            liveInsight = { res, _ ->
                res?.let { String.format(Locale.US, "Loudness variation across track is %.1f LU.", it.loudnessRangeLu) }
            }
        ),
        GlossaryEntry(
            key = "correlation",
            title = "Stereo Phase Correlation",
            category = "Stereo Forensics",
            meaning = "Measures similarity between Left and Right channels from -1.0 (out-of-phase, cancels in mono) to +1.0 (identical dual-mono). Normal stereo music sits between +0.25 and +0.85.",
            targets = "Healthy Stereo: +0.25 to +0.85 • Dual-Mono Fake Stereo: >= +0.99 • Phase Issue: <0.0",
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
            },
            gaugeSpec = { res, _ ->
                res?.let {
                    GlossaryGaugeSpec(
                        minLabel = "-1.0 Out",
                        midLabel = "0.0",
                        maxLabel = "+1.0 Mono",
                        markerFraction = ((it.stereoCorrelation + 1f) * 0.5f).coerceIn(0f, 1f),
                        goodStart = 0.625f,
                        goodEnd = 0.96f
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "ms_ratio",
            title = "Mid / Side Ratio & Balance",
            category = "Stereo Forensics",
            meaning = "Mid = (L+R) center mono energy; Side = (L−R) stereo width energy. Positive M/S dB indicates center-anchored vocals/bass; near 0 dB indicates very wide stereo.",
            targets = "Balanced Stereo: +3 to +12 dB • Wide Spatial Mix: -1 to +3 dB • L/R Balance: ~0.0 dB",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(Locale.US, "M/S ratio %+.1f dB, L/R level balance %+.2f dB.", it.midSideRatioDb, it.stereoBalanceDb)
                }
            }
        ),
        GlossaryEntry(
            key = "spectrogram",
            title = "STFT Spectrogram",
            category = "Frequency Forensics",
            meaning = "Short-Time Fourier Transform (Hann-windowed FFT) plots frequency vertically vs time horizontally and amplitude as brightness/color. Sharp horizontal brick walls at 16–20 kHz or a 21.5 kHz CD-Nyquist V-notch prove lossy or upsampled origins.",
            targets = "Genuine Hi-Res: Energy slopes naturally >24 kHz • Red Book CD: Brick wall near 22.05 kHz",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(
                        Locale.US,
                        "Displaying 0–%.1f kHz • Detected cutoff %.1f kHz (%s).",
                        it.maxFreqHz / 1000f,
                        it.detectedCutoffHz / 1000f,
                        it.verdict.label
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "rta",
            title = "RTA Spectrum (Peak vs Mean)",
            category = "Frequency Forensics",
            meaning = "Real-Time Analyzer plots FFT magnitude vs frequency across the full song. The bright Peak trace shows maximum bin energy at any moment; the secondary Mean trace shows time-averaged spectral balance.",
            targets = "Natural Master: Smooth downward roll-off • Lossy/Upsampled: Sudden cliff then flat floor",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(
                        Locale.US,
                        "Cutoff near %.1f kHz across 0–%.1f kHz span (%s).",
                        it.detectedCutoffHz / 1000f,
                        it.maxFreqHz / 1000f,
                        it.verdict.label
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "ebu_r128",
            title = "EBU R128 / ITU-R BS.1770-4",
            category = "Loudness Standards",
            meaning = "International broadcast loudness standard using K-weighting filters (approximating human ear sensitivity) and dual-stage gating (-70 LUFS absolute, -10 LU relative) to measure perceived loudness, True Peak, and LRA.",
            targets = "Apple Music: -16 LUFS / -1 dBTP • Spotify: -14 LUFS • EBU Broadcast: -23 LUFS",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(
                        Locale.US,
                        "Measured %.1f LUFS Integrated, %+.2f dBTP True Peak, %.1f LU LRA.",
                        it.integratedLufs,
                        it.truePeakDbtp,
                        it.loudnessRangeLu
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "vectorscope",
            title = "Vectorscope / Lissajous Phase",
            category = "Stereo Forensics",
            meaning = "Projects Left vs Right waveform samples rotated 45° so vertical = Mid (L+R) center mono and horizontal = Side (L−R) stereo difference. A razor-thin vertical line means mono; a balanced diamond cloud means natural stereo.",
            targets = "Thin vertical line: Mono / Fake Stereo • Upright cloud: Healthy Stereo • Flat horizontal fan: Phase cancellation",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(
                        Locale.US,
                        "Image status: %s (corr %+.3f, M/S %+.1f dB).",
                        it.stereoStatusLabel.ifBlank { "Stereo" },
                        it.stereoCorrelation,
                        it.midSideRatioDb
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "bit_activity",
            title = "PCM Bit-Activity Chart",
            category = "Bit-Depth Forensics",
            meaning = "Measures how often each PCM bit from Bit 1 (LSB) up to Bit 24/32 (MSB) switches between 0 and 1. Real 24-bit recordings carry continuous dither/noise down to the LSBs; zero-padded 16-bit files have dead lower bits.",
            targets = "True 24-bit: LSBs show activity • Zero-padded 16-in-24: Dead lower 8 bits near zero",
            liveInsight = { res, _ ->
                res?.let {
                    "${it.effectiveBits}-bit active out of ${it.containerBits}-bit container (${if (it.isFake24Bit) "zero-padded 16-bit detected" else "normal LSB entropy"})."
                }
            }
        ),
        GlossaryEntry(
            key = "null_depth",
            title = "Null Depth (A − B Residual)",
            category = "Null Test Forensics",
            meaning = "After sample-rate matching, fractional alignment, polarity check, and gain matching, subtracts File B from File A. Lower dB means closer match (-120 dB = exact cancellation).",
            targets = "Bit-Identical: <= -95 dB • Near-Identical: -60 to -95 dB • SRC/Lossy Diff: -22 to -60 dB",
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
            },
            gaugeSpec = { _, nt ->
                nt?.let {
                    // -120 dB (best, 0.0) .. 0 dB (worst, 1.0)
                    GlossaryGaugeSpec(
                        minLabel = "-120 dB (Exact)",
                        midLabel = "-60 dB",
                        maxLabel = "0 dB",
                        markerFraction = ((it.nullDepthDb + 120f) / 120f).coerceIn(0f, 1f),
                        goodStart = 0f,
                        goodEnd = 0.50f
                    )
                }
            }
        ),
        GlossaryEntry(
            key = "hf_shelf_drop",
            title = "HF Shelf Drop (Log-dB Cliff)",
            category = "Spectral Forensics",
            meaning = "Detects sudden horizontal cliffs (e.g., 16.0 kHz MP3 sfb21 low-pass shelves) even when sparse upper quantizer bursts keep peak and linear-mean curves elevated. Measured across spectrogram columns in log-dB so it matches what your eyes see.",
            targets = "Smooth roll-off: genuine CD/Hi-Res • Sudden >=10.5 dB shelf cliff: lossy low-pass/re-encode",
            liveInsight = { res, _ ->
                res?.let {
                    String.format(Locale.US, "Detected ceiling: %.1f kHz (%s).", it.detectedCutoffHz / 1000f, it.explanation)
                }
            }
        ),
        GlossaryEntry(
            key = "null_studio_modes",
            title = "Null Studio Monitor Modes",
            category = "Null Test Forensics",
            meaning = "Instant sample-accurate switching over time-aligned A and B streams: A − B isolates the difference (limiter-protected +0/+20/+40 dB boost); Solo A and Solo B play each aligned track safely at unity 0 dB; A + B sums both channels (−6 dB headroom) to check phase cancellation. Selecting Solo A or Solo B also swaps the Spectrogram & RTA to that track.",
            targets = "Toggle Gain-Match & Polarity Ø live • Use Peak ±2s loop to inspect the loudest residual spike",
            liveInsight = { _, nt ->
                nt?.let {
                    String.format(Locale.US, "Null depth %.1f dB • %s • %s.", it.nullDepthDb, if (it.isGainMatched) "Gain-Matched" else "Raw Gain", if (it.isPolarityInverted) "Polarity Inverted" else "In-Phase")
                }
            }
        ),
        GlossaryEntry(
            key = "blind_abx",
            title = "Blind ABX Listening Test",
            category = "Null Test Forensics",
            meaning = "Randomly assigns mystery stream X to either aligned Track A or Track B at unity 0 dB so you can test whether an audible difference actually exists without bias. While ABX is active, the Spectrogram & RTA stay on Diff so X is never spoiled.",
            targets = "Statistically meaningful difference usually needs ~8+/10 or >=12/16 correct trials",
            liveInsight = { _, nt ->
                nt?.let {
                    String.format(Locale.US, "Current pair offset %+.2f ms, gain diff %+.2f dB, correlation %.5f.", it.offsetMs, it.gainDiffDb, it.correlation)
                }
            }
        ),
        GlossaryEntry(
            key = "null_loop_wav",
            title = "Loop Region & Residual WAV Export",
            category = "Null Test Forensics",
            meaning = "Mark In / Out around any passage (or tap Peak ±2s to jump straight to the loudest residual spike) and loop seamlessly while flipping modes. Tapping the download icon exports a 16-bit PCM .wav of the active mode (and active loop region) into Downloads/Q-Audio.",
            targets = "Great for sharing proof clips of lossy artifacts, clipping differences, or SRC shifts",
            liveInsight = { _, nt ->
                nt?.let {
                    val s = it.maxDiffTimeSeconds.toInt().coerceAtLeast(0)
                    String.format(Locale.US, "Loudest residual spike: %.1f dB at %d:%02d.", it.maxDiffRelDb, s / 60, s % 60)
                }
            }
        ),
        GlossaryEntry(
            key = "decoded_format",
            title = "Decoded Sample Format",
            category = "Stream Metadata",
            meaning = "Internal sample representation returned by FFmpeg during analysis: s16/s16p (16-bit integer PCM), s32/s32p (24/32-bit integer PCM), or fltp (32-bit floating-point). Lossy codecs (MP3/AAC/Opus) have no native bit depth, so decoders always output fltp.",
            targets = "Lossless: s16 / s32 integer • Lossy: fltp float (not a true 32-bit master)",
            liveInsight = { res, _ ->
                res?.let { "Decoded as '${it.decodedSampleFormat.ifBlank { "unknown" }}' (${if (it.isLosslessCodec) "lossless PCM" else "lossy float output"})." }
            }
        ),
        GlossaryEntry(
            key = "bitrate_size",
            title = "Bitrate & File Size",
            category = "Stream Metadata",
            meaning = "Average encoded data rate (kbps) and total container size. CD lossless FLAC typically runs ~700–1,000 kbps (~25–40 MB for 4 min), uncompressed WAV 16/44.1 is 1,411 kbps, and 24/96 hi-res FLAC often exceeds 2,500 kbps.",
            targets = "MP3 320 / AAC 256: lossy • CD WAV: 1,411 kbps • 24/96 FLAC: ~2,500–4,500 kbps",
            liveInsight = { res, _ ->
                res?.let {
                    val br = if (it.bitRate > 0) "${it.bitRate / 1000} kbps" else "VBR / Lossless"
                    "$br • ${formatFileSizeCompact(it.fileSizeBytes)} (${it.friendlyCodecName})."
                }
            }
        ),
        GlossaryEntry(
            key = "total_samples",
            title = "Duration & Total Samples",
            category = "Stream Metadata",
            meaning = "Total decoded audio frames per channel (Duration × Sample Rate). Comparing exact sample counts helps spot extra padding, trimmed intros, or encoder delay between releases.",
            targets = "Example: 4:00 at 44.1 kHz = 10.6M samples; at 96 kHz = 23.0M samples",
            liveInsight = { res, _ ->
                res?.let {
                    val s = it.durationSeconds.toInt().coerceAtLeast(0)
                    String.format(Locale.US, "%d:%02d • %,d frames/ch at %d Hz.", s / 60, s % 60, it.totalSamples, it.sampleRate)
                }
            }
        ),
        GlossaryEntry(
            key = "encoder_tag",
            title = "Encoder / Tool Tag",
            category = "Stream Metadata",
            meaning = "Software signature embedded in the container header (e.g., LAME, Lavf/FFmpeg, libFLAC, iTunes). A useful forensic clue for spotting web rips, re-encodes, or official store masters.",
            targets = "Watch for unexpected web-rip tags or Lavf re-encodes inside 'hi-res' files",
            liveInsight = { res, _ ->
                res?.let { "Header encoder tag: ${it.encoderTag.ifBlank { "None present" }}." }
            }
        ),
        GlossaryEntry(
            key = "time_offset",
            title = "Time Offset (Sample Alignment)",
            category = "Null Test Forensics",
            meaning = "Exact delay found via cross-sample-rate FFT correlation plus 0.125-sample cubic Hermite refinement before subtracting A − B. Swapping File A and File B flips only the +/− sign.",
            targets = "Typical encoder/padding shift: ±1 to ±50 ms • Exact CD rips: often 0 to ±30 ms",
            liveInsight = { _, nt ->
                nt?.let {
                    String.format(Locale.US, "Aligned shift: %+.2f ms (%.1f samples at %.1f kHz).", it.offsetMs, it.offsetSamples + it.fractionalOffsetSamples, it.targetSampleRate / 1000f)
                }
            }
        ),
        GlossaryEntry(
            key = "gain_diff",
            title = "Gain Difference (RMS Match)",
            category = "Null Test Forensics",
            meaning = "Average loudness difference between File B and File A (in dB). When within ±6 dB on correlated tracks, Q-Audio auto-applies Gain-Match so small mastering volume offsets don't mask whether the audio is identical.",
            targets = "0.00 dB = identical level • Toggle Gain-Match live in Null Studio",
            liveInsight = { _, nt ->
                nt?.let {
                    String.format(Locale.US, "B minus A level: %+.2f dB (%s).", it.gainDiffDb, if (it.isGainMatched) "auto-matched" else "raw")
                }
            }
        ),
        GlossaryEntry(
            key = "residual_levels",
            title = "Residual Peak & RMS",
            category = "Null Test Forensics",
            meaning = "Loudness of what remains after subtracting A − B. Residual Peak catches the single loudest transient difference (limiter hit, codec pre-echo, SRC ringing); Residual RMS measures the average leftover energy across the whole track.",
            targets = "Identical: −120 dBFS • Lossy/SRC diff: −55 to −20 dBFS RMS",
            liveInsight = { _, nt ->
                nt?.let {
                    String.format(Locale.US, "Peak %.1f dBFS • RMS %.1f dBFS (null depth %.1f dB).", it.residualPeakDbfs, it.residualRmsDbfs, it.nullDepthDb)
                }
            }
        ),
        GlossaryEntry(
            key = "polarity_phase",
            title = "Polarity (Phase Inversion)",
            category = "Null Test Forensics",
            meaning = "Checks whether one file's waveform is flipped upside-down (180° inverted). Without inverting it back, identical songs would add instead of canceling. Q-Audio corrects polarity automatically and lets you toggle Ø live.",
            targets = "In-Phase = normal • Inverted (Corrected) = flipped 180° to cancel cleanly",
            liveInsight = { _, nt ->
                nt?.let { if (it.isPolarityInverted) "Detected 180° polarity inversion — auto-corrected." else "Both files are in-phase." }
            }
        ),
        GlossaryEntry(
            key = "null_overlap",
            title = "Aligned Overlap Duration",
            category = "Null Test Forensics",
            meaning = "Total song duration compared after trimming the start/end offset between File A and File B. Shorter overlap means one file had extra silence, fade-out, or a different edit.",
            targets = "Full track matches should show nearly the entire song duration",
            liveInsight = { _, nt ->
                nt?.let {
                    val s = it.overlapDurationSeconds.toInt().coerceAtLeast(0)
                    String.format(Locale.US, "Compared %d:%02d of overlapping aligned audio.", s / 60, s % 60)
                }
            }
        ),
        GlossaryEntry(
            key = "padded_24bit",
            title = "Zero-Padded 24-Bit CD Container",
            category = "Bit Depth Forensics",
            meaning = "A genuine 44.1 / 48 kHz 16-bit CD master stored inside a 24-bit file with the lower 8 bits permanently zeroed. Audio quality is still 100% lossless CD Quality — it just uses extra storage space for empty bits.",
            targets = "Normal CD audio (not corrupted or lossy) • Only >48 kHz padded files are flagged FAKE 24-BIT",
            liveInsight = { res, _ ->
                res?.let {
                    "Active ${it.effectiveBits}-bit audio inside a ${it.containerBits}-bit container (${it.verdict.label})."
                }
            }
        ),
        GlossaryEntry(
            key = "flac_md5",
            title = "FLAC Integrity (Embedded MD5)",
            category = "Stream Metadata",
            meaning = "Every standard FLAC header stores an MD5 checksum of the original uncompressed PCM samples. Q-Audio hashes the decoded audio samples and compares them byte-for-byte to verify zero bit-rot, download corruption, or silent modification.",
            targets = "MATCH ✓ = bit-exact intact audio • MISMATCH! = corrupt or altered FLAC stream",
            liveInsight = { res, _ ->
                res?.let {
                    when (it.flacMd5Status) {
                        1 -> "MATCH ✓ — ${it.flacMd5Computed ?: ""}"
                        2 -> "MISMATCH! Expected ${it.flacMd5Expected ?: "?"}, got ${it.flacMd5Computed ?: "?"}"
                        3 -> "Header MD5 is all zeros (computed ${it.flacMd5Computed ?: "?"})."
                        else -> "Applies to FLAC files only."
                    }
                }
            }
        )
    )

    fun find(key: String): GlossaryEntry =
        entries.firstOrNull { it.key == key } ?: entries.first()
}

@Composable
internal fun TransparentSheetNavigationBar() {
    val view = LocalView.current
    SideEffect {
        var parent: android.view.ViewParent? = view.parent
        var dialogWindow: android.view.Window? = null
        while (parent != null) {
            if (parent is DialogWindowProvider) {
                dialogWindow = parent.window
                break
            }
            parent = parent.parent
        }
        val window = dialogWindow ?: return@SideEffect
        @Suppress("DEPRECATION")
        window.navigationBarColor = AndroidColor.TRANSPARENT
        @Suppress("DEPRECATION")
        window.statusBarColor = AndroidColor.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightNavigationBars = false
            isAppearanceLightStatusBars = false
        }
    }
}

@Composable
internal fun sheetNavigationBarBottomPadding(): Dp {
    val view = LocalView.current
    val density = LocalDensity.current
    val insetPx = ViewCompat.getRootWindowInsets(view.rootView)
        ?.getInsets(WindowInsetsCompat.Type.navigationBars())
        ?.bottom ?: 0
    return with(density) { insetPx.toDp() }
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
    val gauge = entry.gaugeSpec(analysisResult, nullTestResult)

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = QAudioColors.SurfaceContainer
    ) {
        TransparentSheetNavigationBar()
        val navBottom = sheetNavigationBarBottomPadding()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp + navBottom),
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

            if (gauge != null) {
                GlossaryRangeGauge(spec = gauge)
            }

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

@Composable
private fun GlossaryRangeGauge(spec: GlossaryGaugeSpec) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(QAudioColors.ViewportBlack)
        ) {
            drawRect(
                color = QAudioColors.StatusWarning.copy(alpha = 0.32f),
                topLeft = Offset.Zero,
                size = size
            )
            val gs = spec.goodStart.coerceIn(0f, 1f) * size.width
            val gw = (spec.goodEnd.coerceIn(0f, 1f) - spec.goodStart.coerceIn(0f, 1f)).coerceAtLeast(0.01f) * size.width
            drawRect(
                color = QAudioColors.LabTeal.copy(alpha = 0.60f),
                topLeft = Offset(gs, 0f),
                size = Size(gw, size.height)
            )
            val pinX = spec.markerFraction.coerceIn(0f, 1f) * size.width
            drawCircle(
                color = Color.White,
                radius = size.height * 0.42f,
                center = Offset(pinX, size.height * 0.5f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(spec.minLabel, style = MonoReadoutStyle, fontSize = 10.sp, color = QAudioColors.TextSecondary)
            Text(spec.midLabel, style = MonoReadoutStyle, fontSize = 10.sp, color = QAudioColors.TextSecondary)
            Text(spec.maxLabel, style = MonoReadoutStyle, fontSize = 10.sp, color = QAudioColors.TextSecondary)
        }
    }
}
