#pragma once

#include "dsp_types.h"
#include "fft_engine.h"
#include <cstdint>
#include <vector>

namespace qaudio {

struct AlignmentResult {
    // Positive lagSamples means Track B starts later relative to A (align A[i + lag] with B[i]).
    // Wait: let's define lagSamples consistently:
    // skipA = max(0, lagSamples), skipB = max(0, -lagSamples), so A[skipA + i] aligns with B[skipB + i].
    int64_t lagSamples = 0;
    bool isPolarityInverted = false;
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
    void begin(
        int32_t sampleRate,
        double estimatedOverlapSeconds,
        int32_t fftSize,
        WindowType windowType,
        const AlignmentResult& alignment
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
    std::vector<float> diffScratch_;
};

} // namespace qaudio
