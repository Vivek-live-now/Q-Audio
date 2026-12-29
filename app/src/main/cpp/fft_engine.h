#pragma once

#include "dsp_types.h"
#include <complex>
#include <vector>

namespace qaudio {

class FftEngine {
public:
    explicit FftEngine(int32_t fftSize = 8192, WindowType windowType = WindowType::HANN);

    // Computes spectrogram + full-res mean/peak spectra from mono float PCM [-1, 1]
    SpectrogramData computeSpectrogram(
        const std::vector<float>& monoSamples,
        int32_t sampleRate,
        int32_t targetColumns = 480,
        int32_t targetFreqBins = 256
    ) const;

    // Streaming interface for full-track decoding with minimal RAM
    void beginStream(
        int32_t sampleRate,
        double expectedDurationSeconds,
        int32_t targetColumns = 480,
        int32_t targetFreqBins = 256,
        bool skipSpectrogramMatrix = false
    );
    void pushStreamSamples(const float* samples, size_t count);
    SpectrogramData finishStream();

    int32_t fftSize() const { return fftSize_; }

private:
    int32_t fftSize_;
    WindowType windowType_;
    std::vector<float> window_;
    float coherentGain_ = 1.0f;

    // Streaming state
    int32_t streamSampleRate_ = 0;
    int32_t streamTargetCols_ = 480;
    int32_t streamOutBins_ = 256;
    size_t streamHopSamples_ = 4096;
    size_t streamSamplesSinceLastFft_ = 0;
    std::vector<float> streamRing_;
    std::vector<float> streamColsDb_;
    std::vector<double> streamMeanLinear_;
    std::vector<double> streamLogDbSum_;
    std::vector<float> streamPeakDb_;
    int32_t streamColCount_ = 0;
    bool streamSkipMatrix_ = false;

    void buildWindow();
    void fftRadix2(std::vector<std::complex<float>>& data) const;
    void processFrame(const float* frameSamples);
};

} // namespace qaudio
