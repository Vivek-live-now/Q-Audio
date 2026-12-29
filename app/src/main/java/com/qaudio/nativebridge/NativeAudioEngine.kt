package com.qaudio.nativebridge

enum class ForensicVerdict(val code: Int, val label: String) {
    TRUE_HIRES(0, "TRUE HI-RES"),
    CD_QUALITY(1, "CD QUALITY"),
    UPSAMPLED_CD(2, "UPSAMPLED CD"),
    LOSSY_TRANSCODE(3, "LOSSY TRANSCODE"),
    FAKE_24BIT(4, "FAKE 24-BIT"),
    INCONCLUSIVE(5, "INCONCLUSIVE");

    companion object {
        fun fromCode(code: Int): ForensicVerdict =
            entries.firstOrNull { it.code == code } ?: INCONCLUSIVE
    }
}

class NativeAnalysisResult(
    val error: String,
    val codecName: String,
    val containerFormat: String,
    val encoderTag: String,
    val sampleRate: Int,
    val channels: Int,
    val containerBits: Int,
    val durationSeconds: Double,
    val bitRate: Long,
    val isLosslessCodec: Boolean,
    val verdictCode: Int,
    val effectiveBits: Int,
    val isFake24Bit: Boolean,
    val bitActivity: FloatArray,
    val timeColumns: Int,
    val freqBins: Int,
    val maxFreqHz: Float,
    val detectedCutoffHz: Float,
    val confidence: Float,
    val explanation: String,
    val spectrogramDb: FloatArray,
    val meanSpectrumDb: FloatArray,
    val peakSpectrumDb: FloatArray,
    val integratedLufs: Float,
    val maxShortTermLufs: Float,
    val loudnessRangeLu: Float,
    val truePeakDbtp: Float,
    val samplePeakDbfs: Float,
    val rmsDbfs: Float,
    val crestFactorDb: Float,
    val drScore: Int,
    val clippedSamples: Int,
    val stereoCorrelation: Float,
    val minStereoCorrelation: Float,
    val midSideRatioDb: Float,
    val stereoBalanceDb: Float,
    val isFakeStereo: Boolean,
    val isPhaseInverted: Boolean,
    val stereoStatusLabel: String,
    val vectorscopePoints: FloatArray,
    val decodedSampleFormat: String = "",
    val fileSizeBytes: Long = 0L,
    val totalSamples: Long = 0L,
    val ch1PeakDbfs: Float = -120f,
    val ch1RmsDbfs: Float = -120f,
    val ch1DrScore: Int = 0,
    val ch1ClippedSamples: Int = 0,
    val ch2PeakDbfs: Float = -120f,
    val ch2RmsDbfs: Float = -120f,
    val ch2DrScore: Int = 0,
    val ch2ClippedSamples: Int = 0,
    val rawMetadataTags: Array<String> = emptyArray(),
    val momentaryLufsTimeline: FloatArray = FloatArray(0),
    val blockPeakDbfsTimeline: FloatArray = FloatArray(0),
    val liveBitActivitySlices: FloatArray = FloatArray(0),
    val confidenceDetails: String = "",
    val extendedStats: DoubleArray = DoubleArray(0),
    val extendedCounts: IntArray = IntArray(0),
    val liveBandEnergyTimeline: FloatArray = FloatArray(0),
    val dynamicsTimeline: FloatArray = FloatArray(0),
    val lufsHistogram: FloatArray = FloatArray(0),
    val stereoTimeline: FloatArray = FloatArray(0),
    val nebulaFreqBins: Int = 0,
    val nebulaPanBins: Int = 0,
    val nebulaGrid: FloatArray = FloatArray(0),
    val nebulaLiveSlices: Int = 0,
    val nebulaLiveRows: Int = 0,
    val nebulaLiveFrames: ByteArray = ByteArray(0)
) {
    val verdict: ForensicVerdict
        get() = ForensicVerdict.fromCode(verdictCode)

    // Extended DSP timestamps & metrics (populated from C++ LoudnessStats)
    val samplePeakSec: Double get() = extendedStats.getOrElse(0) { 0.0 }
    val truePeakSec: Double get() = extendedStats.getOrElse(1) { 0.0 }
    val maxMomentaryLufs: Float get() = extendedStats.getOrElse(2) { integratedLufs.toDouble() }.toFloat()
    val maxMomentarySec: Double get() = extendedStats.getOrElse(3) { 0.0 }
    val maxShortTermSec: Double get() = extendedStats.getOrElse(4) { 0.0 }
    val dcOffsetPct: Float get() = extendedStats.getOrElse(5) { 0.0 }.toFloat()
    val ch1DcOffsetPct: Float get() = extendedStats.getOrElse(6) { 0.0 }.toFloat()
    val ch2DcOffsetPct: Float get() = extendedStats.getOrElse(7) { 0.0 }.toFloat()
    val firstClipSec: Double get() = extendedStats.getOrElse(8) { -1.0 }
    val longestClipSec: Double get() = extendedStats.getOrElse(9) { -1.0 }
    val leadingSilenceSec: Double get() = extendedStats.getOrElse(10) { 0.0 }
    val trailingSilenceSec: Double get() = extendedStats.getOrElse(11) { 0.0 }
    val longestGapSec: Double get() = extendedStats.getOrElse(12) { 0.0 }
    val longestGapStartSec: Double get() = extendedStats.getOrElse(13) { -1.0 }
    val bandSubsonicDb: Float get() = extendedStats.getOrElse(14) { -120.0 }.toFloat()
    val bandBassDb: Float get() = extendedStats.getOrElse(15) { -120.0 }.toFloat()
    val bandMidDb: Float get() = extendedStats.getOrElse(16) { -120.0 }.toFloat()
    val bandTrebleDb: Float get() = extendedStats.getOrElse(17) { -120.0 }.toFloat()
    val hasExtendedStats: Boolean get() = extendedStats.size >= 18
    // v1.5.0: PSR (3 s window) summary metrics
    val minPsrDb: Float get() = extendedStats.getOrElse(18) { -1.0 }.toFloat()
    val minPsrSec: Double get() = extendedStats.getOrElse(19) { -1.0 }
    val avgPsrDb: Float get() = extendedStats.getOrElse(20) { -1.0 }.toFloat()
    val hasPsrStats: Boolean get() = extendedStats.size >= 21 && minPsrSec >= 0.0

    val strictOverSamples: Int get() = extendedCounts.getOrElse(0) { 0 }
    val clipEvents: Int get() = extendedCounts.getOrElse(1) { 0 }
    val longestClipSamples: Int get() = extendedCounts.getOrElse(2) { 0 }
    val flatTopEvents: Int get() = extendedCounts.getOrElse(3) { 0 }
    val flatTopSamples: Int get() = extendedCounts.getOrElse(4) { 0 }
    val intersampleOvers: Int get() = extendedCounts.getOrElse(5) { 0 }
    val internalGapCount: Int get() = extendedCounts.getOrElse(6) { 0 }
    // FLAC embedded STREAMINFO MD5 status: 0 = N/A, 1 = MATCH, 2 = MISMATCH, 3 = MISSING/ZERO
    val flacMd5Status: Int get() = extendedCounts.getOrElse(7) { 0 }
    val flacMd5Expected: String?
        get() = rawMetadataTags.firstOrNull { it.startsWith("_QAUDIO_FLAC_MD5\t") }
            ?.substringAfter('\t')?.substringBefore('|')?.takeIf { it.isNotBlank() }
    val flacMd5Computed: String?
        get() = rawMetadataTags.firstOrNull { it.startsWith("_QAUDIO_FLAC_MD5\t") }
            ?.substringAfter('\t')?.substringAfter('|', "")?.takeIf { it.isNotBlank() }
    val isPadded24BitCd: Boolean
        get() = isLosslessCodec && containerBits >= 24 && effectiveBits in 1..16 && verdict == ForensicVerdict.CD_QUALITY

    // Derived loudness & ReplayGain 2.0 (-18 LUFS reference) metrics
    val plrDb: Float get() = truePeakDbtp - integratedLufs
    val suggestedTrackGainDb: Float get() = -18.0f - integratedLufs
    val headroomDb: Float get() = -1.0f - truePeakDbtp
    val afterSuggestedGainDbtp: Float get() = truePeakDbtp + suggestedTrackGainDb
    val tagTrackGainDb: Float?
        get() = parseReplayGainTagDb(embeddedTags)
    val afterTagGainDbtp: Float?
        get() = tagTrackGainDb?.let { truePeakDbtp + it }

    val friendlyCodecName: String
        get() = formatFriendlyCodec(codecName, isLosslessCodec)

    val confidenceFactorRows: List<Triple<String, String, String>>
        get() = confidenceDetails
            .lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size >= 3) Triple(parts[0], parts[1], parts[2]) else null
            }
            .toList()

    val embeddedTags: List<Pair<String, String>>
        get() = rawMetadataTags.mapNotNull { entry ->
            val sep = entry.indexOf('\t')
            if (sep <= 0) null
            else {
                val key = entry.substring(0, sep)
                if (key.startsWith("_QAUDIO_")) null else key to entry.substring(sep + 1)
            }
        }
}

fun formatFriendlyCodec(rawCodec: String, isLossless: Boolean): String {
    val c = rawCodec.trim().lowercase()
    val name = when {
        c.startsWith("mp3") -> "MP3"
        c == "flac" -> "FLAC"
        c == "alac" -> "ALAC"
        c == "aac" -> "AAC"
        c == "opus" -> "Opus"
        c == "vorbis" -> "Vorbis"
        c == "ape" -> "APE"
        c == "wavpack" -> "WavPack"
        c.startsWith("dsd_") -> "DSD"
        c.startsWith("pcm_") -> "PCM"
        c.isBlank() -> "Unknown"
        else -> rawCodec.uppercase()
    }
    return if (isLossless) "$name · Lossless" else "$name · Lossy"
}

fun parseReplayGainTagDb(tags: List<Pair<String, String>>): Float? {
    for ((key, value) in tags) {
        val k = key.trim().lowercase()
        if (k == "replaygain_track_gain" || k == "r128_track_gain") {
            val num = Regex("""[+-]?\d+(?:\.\d+)?""").find(value)?.value?.toFloatOrNull() ?: continue
            // R128_TRACK_GAIN is Q7.8 fixed-point (1/256 dB) with -23 LUFS reference (+5 dB vs RG2)
            return if (k == "r128_track_gain" && value.none { it == '.' || it.lowercaseChar() == 'd' }) {
                (num / 256.0f) + 5.0f
            } else {
                num
            }
        }
    }
    return null
}

enum class NullTestVerdict(val code: Int, val label: String) {
    BIT_IDENTICAL(0, "BIT IDENTICAL"),
    NEAR_IDENTICAL(1, "NEAR IDENTICAL"),
    LOSSY_ARTIFACTS(2, "LOSSY ARTIFACTS"),
    DIFFERENT_MASTER(3, "DIFFERENT MASTER"),
    INCONCLUSIVE(4, "INCONCLUSIVE"),
    UNRELATED_AUDIO(5, "UNRELATED TRACKS");

    companion object {
        fun fromCode(code: Int): NullTestVerdict =
            entries.firstOrNull { it.code == code } ?: INCONCLUSIVE
    }
}

class NativeNullTestResult(
    val error: String,
    val verdictCode: Int,
    val targetSampleRate: Int,
    val overlapDurationSeconds: Double,
    val offsetMs: Double,
    val offsetSamples: Long,
    val fractionalOffsetSamples: Float,
    val isPolarityInverted: Boolean,
    val isGainMatched: Boolean,
    val gainDiffDb: Float,
    val correlation: Float,
    val residualPeakDbfs: Float,
    val residualRmsDbfs: Float,
    val nullDepthDb: Float,
    val refRmsDbfs: Float,
    val maxDiffTimeSeconds: Double,
    val maxDiffRelDb: Float,
    val diffTimelineDb: FloatArray,
    val explanation: String,
    val timeColumns: Int,
    val freqBins: Int,
    val maxFreqHz: Float,
    val diffSpectrogramDb: FloatArray,
    val diffMeanSpectrumDb: FloatArray,
    val diffPeakSpectrumDb: FloatArray
) {
    val verdict: NullTestVerdict
        get() = NullTestVerdict.fromCode(verdictCode)

    fun asSpectralAnalysisResult(): NativeAnalysisResult = NativeAnalysisResult(
        error = error,
        codecName = "NULL",
        containerFormat = "DIFF",
        encoderTag = "",
        sampleRate = targetSampleRate,
        channels = 1,
        containerBits = 32,
        durationSeconds = overlapDurationSeconds,
        bitRate = 0L,
        isLosslessCodec = true,
        verdictCode = ForensicVerdict.INCONCLUSIVE.code,
        effectiveBits = 32,
        isFake24Bit = false,
        bitActivity = FloatArray(32),
        timeColumns = timeColumns,
        freqBins = freqBins,
        maxFreqHz = maxFreqHz,
        detectedCutoffHz = 0f,
        confidence = 1f,
        explanation = explanation,
        spectrogramDb = diffSpectrogramDb,
        meanSpectrumDb = diffMeanSpectrumDb,
        peakSpectrumDb = diffPeakSpectrumDb,
        integratedLufs = -70f,
        maxShortTermLufs = -70f,
        loudnessRangeLu = 0f,
        truePeakDbtp = residualPeakDbfs,
        samplePeakDbfs = residualPeakDbfs,
        rmsDbfs = residualRmsDbfs,
        crestFactorDb = 0f,
        drScore = 0,
        clippedSamples = 0,
        stereoCorrelation = correlation,
        minStereoCorrelation = correlation,
        midSideRatioDb = 0f,
        stereoBalanceDb = gainDiffDb,
        isFakeStereo = false,
        isPhaseInverted = isPolarityInverted,
        stereoStatusLabel = verdict.label,
        vectorscopePoints = FloatArray(0)
    )
}

object NativeAudioEngine {
    init {
        System.loadLibrary("qaudio_native")
    }

    external fun analyzeFd(
        fd: Int,
        fftSize: Int,
        windowType: Int,
        channelMode: Int = 0,
        summaryOnly: Boolean = false
    ): NativeAnalysisResult

    external fun compareFds(
        fdA: Int,
        fdB: Int,
        fftSize: Int,
        windowType: Int,
        channelMode: Int = 0,
        diffFloatPath: String = ""
    ): NativeNullTestResult

    external fun extractWaveWindowFd(
        fd: Int,
        centerSec: Double,
        windowSamples: Int = 256,
        channelMode: Int = 0
    ): NativeWaveWindow

    // v2.0.0: Real-time stereo float PCM streaming decoder for 60/120 FPS live scopes
    external fun liveOpenFd(fd: Int): LongArray
    external fun liveReadPcm(outStereo: FloatArray, maxFrames: Int): Int
    external fun liveSeekMs(targetMs: Long): Boolean
    external fun liveClose()
}

class NativeWaveWindow(
    val error: String,
    val sampleRate: Int,
    val startSec: Double,
    val channelLabel: String,
    val rawSamples: FloatArray,
    val reconstructed4x: FloatArray
)
