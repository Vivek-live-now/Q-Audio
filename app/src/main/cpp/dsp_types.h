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
    // FLAC embedded STREAMINFO MD5 check: 0 = N/A, 1 = MATCH, 2 = MISMATCH, 3 = MISSING/ZERO
    int32_t flacMd5Status = 0;
    std::string flacMd5Expected;
    std::string flacMd5Computed;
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
    // Full-resolution average, log-dB average & peak spectra (fftSize / 2 + 1)
    std::vector<float> meanSpectrumDb;
    std::vector<float> logMeanSpectrumDb;
    std::vector<float> peakSpectrumDb;
};

struct LoudnessStats {
    float integratedLufs = -70.0f;
    float maxMomentaryLufs = -70.0f;
    double maxMomentarySec = 0.0;
    float maxShortTermLufs = -70.0f;
    double maxShortTermSec = 0.0;
    float loudnessRangeLu = 0.0f;
    float truePeakDbtp = -120.0f;
    double truePeakSec = 0.0;
    float samplePeakDbfs = -120.0f;
    double samplePeakSec = 0.0;
    float rmsDbfs = -120.0f;
    float crestFactorDb = 0.0f;
    int32_t drScore = 0;
    // Clipping & over tiers
    int32_t clippedSamples = 0;      // Near-full-scale ceiling samples (|x| >= 0.9999f)
    int32_t strictOverSamples = 0;   // Float overs strictly > 1.0f (0.0 dBFS)
    int32_t clipEvents = 0;          // Consecutive same-polarity runs >= 2 samples at >= 0.9999f
    double firstClipSec = -1.0;      // -1.0 when none
    int32_t longestClipSamples = 0;
    double longestClipSec = -1.0;
    int32_t flatTopEvents = 0;       // Consecutive same-polarity runs >= 3 flat samples near ceiling
    int32_t flatTopSamples = 0;
    int32_t intersampleOvers = 0;    // 4x reconstructed inter-sample points > 1.0f (0.0 dBTP)
    // DC offset (%)
    float dcOffsetPct = 0.0f;
    float ch1DcOffsetPct = 0.0f;
    float ch2DcOffsetPct = 0.0f;
    // Silence & internal gap detection (-60 dBFS threshold, gaps >= 0.5 s)
    double leadingSilenceSec = 0.0;
    double trailingSilenceSec = 0.0;
    int32_t internalGapCount = 0;
    double longestGapSec = 0.0;
    double longestGapStartSec = -1.0;
    // Relative frequency band energy share (dB, summing to 0 dB total energy)
    float bandSubsonicDb = -120.0f;  // < 30 Hz
    float bandBassDb = -120.0f;      // 30 - 250 Hz
    float bandMidDb = -120.0f;       // 250 - 4000 Hz
    float bandTrebleDb = -120.0f;    // > 4000 Hz
    // Per-channel stats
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
    // Interleaved [sub, bass, mid, treble] relative dB share per time slice
    std::vector<float> liveBandEnergyTimeline;
    // v1.5.0: Shared 10 Hz loudness & PSR (3 s window) telemetry
    float minPsrDb = -1.0f;          // Minimum gated PSR(t) where LUFS_ST > -40 LUFS (-1 if none)
    double minPsrSec = -1.0;         // Timestamp of minimum gated PSR(t)
    float avgPsrDb = -1.0f;          // Mean gated PSR(t) (-1 if none)
    // Interleaved [shortTermLufs, psrDb, blockTruePeakDbtp] per 100 ms slice (up to 3600)
    // psrDb = -1.0f sentinel when gated (LUFS_ST <= -40 LUFS)
    std::vector<float> dynamicsTimeline;
    // 45-bin short-term LUFS distribution histogram covering [-45, 0) LUFS (1 LU/bin), normalized density
    std::vector<float> lufsHistogram;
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
    // v1.5.0: Interleaved [correlation (-1..+1 or -2 silent), width (0..1 or -1 silent)] @ 10 Hz (up to 3600)
    std::vector<float> stereoTimeline;
    // v1.6.0: Stereo Nebula Scope — log-freq x pan heatmap [freqRow * panBins + panCol], normalized [0..1]
    int32_t nebulaFreqBins = 0;
    int32_t nebulaPanBins = 0;
    std::vector<float> nebulaGrid;
    // v1.7.0: Live time-indexed Nebula frames for reactive playback
    // Packed bytes [slice * (liveRows * 2) + row * 2 + (0=pan 0..254 or 255 empty, 1=mag 0..255)]
    int32_t nebulaLiveSlices = 0;
    int32_t nebulaLiveRows = 0;
    std::vector<uint8_t> nebulaLiveFrames;
};

struct WaveWindowData {
    std::string error;
    int32_t sampleRate = 0;
    double startSec = 0.0;
    std::string channelLabel;
    std::vector<float> rawSamples;       // Exact decoded PCM samples
    std::vector<float> reconstructed4x;  // 4x BS.1770-4 Kaiser FIR reconstructed curve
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
