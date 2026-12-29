#pragma once

#include "dsp_types.h"
#include <cstdint>
#include <vector>

namespace qaudio {

class StereoAnalyzer {
public:
    void reset(int32_t sampleRate, int32_t channels, double expectedDurationSeconds);
    void pushFrames(const float* left, const float* right, size_t count);
    StereoStats finish() const;

private:
    int32_t sampleRate_ = 48000;
    int32_t channels_ = 2;

    double sumLL_ = 0.0;
    double sumRR_ = 0.0;
    double sumLR_ = 0.0;
    double sumMidSq_ = 0.0;
    double sumSideSq_ = 0.0;

    // Block correlation & width tracking (100 ms / 10 Hz)
    size_t blockSamples_ = 4096;
    size_t curBlockCount_ = 0;
    double blkLL_ = 0.0;
    double blkRR_ = 0.0;
    double blkLR_ = 0.0;
    double blkMidSq_ = 0.0;
    double blkSideSq_ = 0.0;
    float minCorr_ = 1.0f;
    std::vector<float> rawStereoTimeline_;

    // Strided vectorscope point sampling (up to 2400 (mid, side) points)
    size_t pointStride_ = 64;
    size_t sampleCounter_ = 0;
    std::vector<float> points_;

    // v1.7.1: High-rate smooth MiRA Nebula (up to 1600 slices ~8-10 Hz, pink-tilted continuous plume)
    static constexpr int kNebulaFftSize = 4096;
    static constexpr int kNebulaFreqBins = 96;
    static constexpr int kNebulaPanBins = 81; // odd so bin 40 = exact center pan 0.0
    static constexpr int kNebulaLiveRows = 48;
    static constexpr int kNebulaMaxLiveSlices = 1600;
    size_t nebulaHop_ = 4096;
    size_t nebulaSinceLast_ = 0;
    int nebulaBufPos_ = 0;
    std::vector<float> nebulaBufL_;
    std::vector<float> nebulaBufR_;
    std::vector<float> nebulaHann_;
    std::vector<double> nebulaAccum_;
    std::vector<int> nebulaBinToRow_;
    std::vector<uint8_t> nebulaRawLiveFrames_;
    void processNebulaFrame();
};

} // namespace qaudio
