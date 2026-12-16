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
    std::vector<double> subEnergies_;
    std::vector<float> subPeaks_;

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

    // Overall peak / true peak / RMS / clipping
    double totalSqSum_ = 0.0;
    uint64_t totalSampleCount_ = 0;
    double totalSqSumL_ = 0.0;
    double totalSqSumR_ = 0.0;
    uint64_t totalFrames_ = 0;
    float maxSamplePeak_ = 0.0f;
    float maxSamplePeakL_ = 0.0f;
    float maxSamplePeakR_ = 0.0f;
    float maxTruePeak_ = 0.0f;
    int32_t clippedSamples_ = 0;
    int32_t clippedSamplesL_ = 0;
    int32_t clippedSamplesR_ = 0;

    // 4-sample history per channel for 4x cubic True Peak oversampling
    float histL_[4] = {0.0f, 0.0f, 0.0f, 0.0f};
    float histR_[4] = {0.0f, 0.0f, 0.0f, 0.0f};

    void initKWeightingFilters();
    static float cubicInterpolate(float y0, float y1, float y2, float y3, float t);
    void updateTruePeak(float sample, float hist[4]);
    static int32_t computeDrScore(
        const std::vector<double>& rmsList,
        const std::vector<float>& peakList,
        float fallbackCrestDb
    );
};

} // namespace qaudio
