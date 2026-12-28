#pragma once

#include "dsp_types.h"
#include "fft_engine.h"
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

namespace qaudio {

struct AlignmentResult {
    // skipA = max(0, lagSamples), skipB = max(0, -lagSamples), so A[skipA + i] aligns with B[skipB + i].
    int64_t lagSamples = 0;
    float fractionalShiftSamples = 0.0f; // sub-sample shift (-0.5 .. +0.5) applied to B for finest null
    bool isPolarityInverted = false;
    bool applyGainMatch = false;
    float gainMatchRatio = 1.0f;
    float correlation = 0.0f;
    float gainDiffDb = 0.0f;
};

class NullTestEngine {
public:
    // Finds best sample-accurate alignment & polarity between two mono float lead-ins at sampleRate.
    static AlignmentResult findBestAlignment(
        const std::vector<float>& leadA,
        const std::vector<float>& leadB,
        int32_t sampleRate
    );

    // Convenience full in-memory comparison (used by tests & short clips).
    static NullTestReport compareBuffers(
        const std::vector<float>& bufA,
        const std::vector<float>& bufB,
        int32_t sampleRate,
        int32_t fftSize,
        WindowType windowType
    );
};

// Streaming Null Test accumulator for large tracks decoded frame-by-frame.
class NullTestSession {
public:
    NullTestSession() = default;
    ~NullTestSession();

    void begin(
        int32_t sampleRate,
        double estimatedOverlapSeconds,
        int32_t fftSize,
        WindowType windowType,
        const AlignmentResult& alignment,
        const std::string& diffFloatPath = ""
    );

    void pushAlignedSamples(const float* a, const float* b, size_t count);

    NullTestReport finish();

private:
    int32_t sampleRate_ = 44100;
    AlignmentResult alignment_{};
    FftEngine fft_{8192, WindowType::HANN};

    uint64_t overlapSamples_ = 0;
    double sumSqA_ = 0.0;
    double sumSqB_ = 0.0;
    double dotAB_ = 0.0;
    double resSqSum_ = 0.0;
    float resMaxPeak_ = 0.0f;
    float bPrevHist_[4] = {0.0f, 0.0f, 0.0f, 0.0f};
    float aPrevHist_[2] = {0.0f, 0.0f};
    uint64_t fracWarmup_ = 0;

    // Difference-over-time buckets (0.5 s resolution merged to <=120 display buckets on finish)
    size_t timelineBucketSamples_ = 22050;
    size_t curBucketSamples_ = 0;
    double curBucketRefSq_ = 0.0;
    double curBucketResSq_ = 0.0;
    struct TimelineBucket {
        double timeSec = 0.0;
        float relDb = -120.0f;
    };
    std::vector<TimelineBucket> timeline_;
    std::vector<float> diffScratch_;
    std::vector<float> alignedAScratch_;
    std::vector<float> alignedBScratch_;
    std::FILE* diffFileA_ = nullptr;
    std::FILE* diffFileB_ = nullptr;
};

} // namespace qaudio
