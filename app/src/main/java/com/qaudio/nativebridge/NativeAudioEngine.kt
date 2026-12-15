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
    val vectorscopePoints: FloatArray
) {
    val verdict: ForensicVerdict
        get() = ForensicVerdict.fromCode(verdictCode)
}

object NativeAudioEngine {
    init {
        System.loadLibrary("qaudio_native")
    }

    external fun analyzeFd(
        fd: Int,
        fftSize: Int,
        windowType: Int,
        channelMode: Int = 0
    ): NativeAnalysisResult
}
