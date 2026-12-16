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
    val confidenceDetails: String = ""
) {
    val verdict: ForensicVerdict
        get() = ForensicVerdict.fromCode(verdictCode)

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
            else entry.substring(0, sep) to entry.substring(sep + 1)
        }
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
}
