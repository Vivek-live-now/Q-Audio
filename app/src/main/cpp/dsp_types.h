#pragma once

#include <cstdint>
#include <string>
#include <utility>
#include <vector>

namespace qaudio {

enum class WindowType {
    HANN = 0,
    BLACKMAN_HARRIS = 1
};

enum class ForensicVerdict {
    TRUE_HIRES = 0,
    CD_QUALITY = 1,
    UPSAMPLED_CD = 2,
    LOSSY_TRANSCODE = 3,
    FAKE_24BIT = 4,
    INCONCLUSIVE = 5
};

struct AudioMetadata {
    std::string codecName;
    std::string containerFormat;
    std::string decodedSampleFormat;
    std::string encoderTag;
    int32_t sampleRate = 0;
    int32_t channels = 0;
    int32_t containerBits = 0;
    double durationSeconds = 0.0;
    int64_t bitRate = 0;
    int64_t fileSizeBytes = 0;
    uint64_t totalSamples = 0;
    bool isLosslessCodec = false;
    std::vector<std::pair<std::string, std::string>> metadataTags;
};

struct BitDepthStats {
    int32_t containerBits = 0;
    int32_t effectiveBits = 0;
    bool isFake24Bit = false;
    // Activity ratio [0.0, 1.0] for each bit from LSB (0) to MSB (31)
    std::vector<float> bitActivity;
};

struct CutoffAnalysis {
    ForensicVerdict verdict = ForensicVerdict::INCONCLUSIVE;
    float detectedCutoffHz = 0.0f;
    float confidence = 0.0f; // 0.0 .. 1.0
    float ultrasonicEnergyDb = -120.0f;
    std::string explanation;
    std::string confidenceDetails;
};

struct SpectrogramData {
    int32_t timeColumns = 0;
    int32_t freqBins = 0;
    float maxFreqHz = 0.0f;
    // Row-major [col * freqBins + bin], normalized dB values in [-120, 0]
    std::vector<float> magnitudesDb;
    // Full-resolution average & peak spectra (fftSize / 2 + 1)
    std::vector<float> meanSpectrumDb;
    std::vector<float> peakSpectrumDb;
};

struct LoudnessStats {
    float integratedLufs = -70.0f;
    float maxShortTermLufs = -70.0f;
    float loudnessRangeLu = 0.0f;
    float truePeakDbtp = -120.0f;
    float samplePeakDbfs = -120.0f;
    float rmsDbfs = -120.0f;
    float crestFactorDb = 0.0f;
    int32_t drScore = 0;
    int32_t clippedSamples = 0;
    float ch1PeakDbfs = -120.0f;
    float ch1RmsDbfs = -120.0f;
    int32_t ch1DrScore = 0;
    int32_t ch1ClippedSamples = 0;
    float ch2PeakDbfs = -120.0f;
    float ch2RmsDbfs = -120.0f;
    int32_t ch2DrScore = 0;
    int32_t ch2ClippedSamples = 0;
    std::vector<float> momentaryLufsTimeline;
    std::vector<float> blockPeakDbfsTimeline;
};

struct StereoStats {
    float correlation = 1.0f;       // -1.0 .. +1.0
    float minCorrelation = 1.0f;
    float midSideRatioDb = 0.0f;    // M/S ratio in dB
    float balanceDb = 0.0f;         // L vs R level difference in dB
    bool isFakeStereo = false;      // Dual-mono inside stereo container
    bool isPhaseInverted = false;
    std::string statusLabel;
    // Interleaved (mid, side) coordinates in [-1, 1] for vectorscope plotting
    std::vector<float> vectorscopePoints;
};

struct AnalysisReport {
    AudioMetadata metadata;
    BitDepthStats bitDepth;
    CutoffAnalysis cutoff;
    SpectrogramData spectrogram;
    LoudnessStats loudness;
    StereoStats stereo;
};

enum class NullTestVerdict {
    BIT_IDENTICAL = 0,
    NEAR_IDENTICAL = 1,
    LOSSY_ARTIFACTS = 2,
    DIFFERENT_MASTER = 3,
    INCONCLUSIVE = 4,
    UNRELATED_AUDIO = 5
};

struct NullTestReport {
    NullTestVerdict verdict = NullTestVerdict::INCONCLUSIVE;
    int32_t targetSampleRate = 0;
    double overlapDurationSeconds = 0.0;
    double offsetMs = 0.0;
    int64_t offsetSamples = 0;
    float fractionalOffsetSamples = 0.0f;
    bool isPolarityInverted = false;
    bool isGainMatched = false;
    float gainDiffDb = 0.0f;
    float correlation = 0.0f;
    float residualPeakDbfs = -120.0f;
    float residualRmsDbfs = -120.0f;
    float nullDepthDb = 0.0f;
    float refRmsDbfs = -120.0f;
    double maxDiffTimeSeconds = 0.0;
    float maxDiffRelDb = -120.0f;
    std::vector<float> diffTimelineDb;
    std::string explanation;
    SpectrogramData diffSpectrogram;
    std::string error;
};

} // namespace qaudio
