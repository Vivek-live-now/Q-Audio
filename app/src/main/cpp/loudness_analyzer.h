#pragma once

#include "dsp_types.h"
#include <cstdint>
#include <vector>

namespace qaudio {

// Streaming ITU-R BS.1770-4 / EBU R128 loudness, True Peak, and Dynamic Range (DR) analyzer
class LoudnessAnalyzer {
public:
    void reset(int32_t sampleRate, int32_t channels);
    void pushFrames(const float* left, const float* right, size_t count);
    LoudnessStats finish() const;

    // Reconstructs a 4x oversampled curve using the exact BS.1770-4 64-tap Kaiser FIR taps.
    // Input must contain at least outCount samples starting at padLeft (with 8 samples left/right guard).
    // Output point (k*4 + p) lies at exact fractional sample position k + 0.125 + p * 0.25.
    static std::vector<float> reconstruct4xFir(
        const std::vector<float>& padded,
        size_t padLeft,
        size_t outCount
    );

private:
    struct Biquad {
        double b0 = 1.0, b1 = 0.0, b2 = 0.0;
        double a1 = 0.0, a2 = 0.0;
        double z1 = 0.0, z2 = 0.0;

        float process(float x) {
            double y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return static_cast<float>(y);
        }
    };

    // 4th-order Butterworth power-complementary crossover split (24 dB/oct, |LP4|^2 + |HP4|^2 = 1)
    struct Bw4Split {
        Biquad lp1, lp2;
        Biquad hp1, hp2;
        void init(double fs, double fc);
        void split(float x, float& low, float& high) {
            low = lp2.process(lp1.process(x));
            high = hp2.process(hp1.process(x));
        }
    };

    int32_t sampleRate_ = 48000;
    int32_t channels_ = 2;

    // K-weighting stage 1 (high-shelf) & stage 2 (high-pass) per channel
    Biquad preL_, preR_, hpfL_, hpfR_;

    // 100 ms sub-blocks for BS.1770 gating (400 ms = 4 blocks, 3 s = 30 blocks)
    size_t step100msSamples_ = 4800;
    size_t curSubSamples_ = 0;
    double curSubEnergyL_ = 0.0;
    double curSubEnergyR_ = 0.0;
    float curSubPeak_ = 0.0f;
    float curSubTruePeak_ = 0.0f;
    std::vector<double> subEnergies_;
    std::vector<float> subPeaks_;
    std::vector<float> subTruePeaks_;

    // 3 s blocks for Dynamic Range (DR) score
    size_t drBlockSamples_ = 144000;
    size_t curDrSamples_ = 0;
    double curDrSqL_ = 0.0;
    double curDrSqR_ = 0.0;
    float curDrPeakL_ = 0.0f;
    float curDrPeakR_ = 0.0f;
    std::vector<double> drRmsList_;
    std::vector<float> drPeakList_;
    std::vector<double> drRmsListL_;
    std::vector<float> drPeakListL_;
    std::vector<double> drRmsListR_;
    std::vector<float> drPeakListR_;

    struct ClipChannelState {
        // Consecutive same-polarity ceiling run (|x| >= 0.9999f)
        int32_t runLen = 0;
        int8_t runSign = 0;
        uint64_t runStartFrame = 0;

        // Consecutive same-polarity flat-top run (|x| >= 0.98f, |dx| <= 0.0005f)
        int32_t flatLen = 0;
        int8_t flatSign = 0;
        float prevSample = 0.0f;
        bool hasPrev = false;

        void finalize(
            int32_t& clipEvents,
            int32_t& longestClipSamples,
            uint64_t& longestClipStartFrame,
            bool& hasFirstClip,
            uint64_t& firstClipFrame,
            int32_t& flatTopEvents,
            int32_t& flatTopSamples
        ) {
            if (runLen >= 2) {
                clipEvents++;
                if (!hasFirstClip || runStartFrame < firstClipFrame) {
                    firstClipFrame = runStartFrame;
                    hasFirstClip = true;
                }
                if (runLen > longestClipSamples) {
                    longestClipSamples = runLen;
                    longestClipStartFrame = runStartFrame;
                }
            }
            runLen = 0;
            runSign = 0;
            if (flatLen >= 3) {
                flatTopEvents++;
                flatTopSamples += flatLen;
            }
            flatLen = 0;
            flatSign = 0;
        }
    };

    static constexpr int kTpTaps = 16;

    // Overall peak / true peak / RMS / clipping / DC / silence / band energy
    double totalSqSum_ = 0.0;
    double totalSumL_ = 0.0;
    double totalSumR_ = 0.0;
    uint64_t totalSampleCount_ = 0;
    double totalSqSumL_ = 0.0;
    double totalSqSumR_ = 0.0;
    uint64_t totalFrames_ = 0;
    float maxSamplePeak_ = 0.0f;
    uint64_t maxSamplePeakFrame_ = 0;
    float maxSamplePeakL_ = 0.0f;
    float maxSamplePeakR_ = 0.0f;
    float maxTruePeak_ = 0.0f;
    uint64_t maxTruePeakFrame_ = 0;
    int32_t clippedSamples_ = 0;
    int32_t clippedSamplesL_ = 0;
    int32_t clippedSamplesR_ = 0;
    int32_t strictOverSamples_ = 0;
    int32_t clipEvents_ = 0;
    bool hasFirstClip_ = false;
    uint64_t firstClipFrame_ = 0;
    int32_t longestClipSamples_ = 0;
    uint64_t longestClipStartFrame_ = 0;
    int32_t flatTopEvents_ = 0;
    int32_t flatTopSamples_ = 0;
    int32_t intersampleOvers_ = 0;
    ClipChannelState clipStateL_;
    ClipChannelState clipStateR_;

    // Silence & internal gap tracking (-60 dBFS = 0.001f, internal gaps >= 0.5 s)
    bool seenActive_ = false;
    uint64_t firstActiveFrame_ = 0;
    uint64_t lastActiveFrame_ = 0;
    bool inSilenceRun_ = false;
    uint64_t curSilenceStartFrame_ = 0;
    uint64_t curSilenceLen_ = 0;
    int32_t internalGapCount_ = 0;
    uint64_t longestGapLen_ = 0;
    uint64_t longestGapStartFrame_ = 0;

    // 4-band power-complementary BW4 crossover filters (30 Hz, 250 Hz, 4000 Hz)
    Bw4Split split30L_, split30R_;
    Bw4Split split250L_, split250R_;
    Bw4Split split4kL_, split4kR_;
    double bandSqSub_ = 0.0;
    double bandSqBass_ = 0.0;
    double bandSqMid_ = 0.0;
    double bandSqTreble_ = 0.0;
    double curBandSqSub_ = 0.0;
    double curBandSqBass_ = 0.0;
    double curBandSqMid_ = 0.0;
    double curBandSqTreble_ = 0.0;
    std::vector<float> liveBandSlices_;

    // Doubled 16-tap history per channel for branchless SIMD 64-tap 4x polyphase FIR True Peak
    float histL_[kTpTaps * 2] = {};
    float histR_[kTpTaps * 2] = {};
    int histPosL_ = 0;
    int histPosR_ = 0;
    int tpActiveL_ = 0;
    int tpActiveR_ = 0;
    int tpSubActiveL_ = 0;
    int tpSubActiveR_ = 0;

    void initKWeightingFilters();
    void initBandSplitFilters();
    void updateTruePeak(float sample, float hist[kTpTaps * 2], int& histPos, int& tpActive, int& tpSubActive, uint64_t frameIdx);
    void updateClipState(float sample, ClipChannelState& state, uint64_t frameIdx);
    static Biquad makeLowpass(double fs, double fc, double q);
    static Biquad makeHighpass(double fs, double fc, double q);
    static int32_t computeDrScore(
        const std::vector<double>& rmsList,
        const std::vector<float>& peakList,
        float fallbackCrestDb
    );
};

} // namespace qaudio
