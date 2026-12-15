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
        int32_t targetColumns = 320,
        int32_t targetFreqBins = 256
    ) const;

    int32_t fftSize() const { return fftSize_; }

private:
    int32_t fftSize_;
    WindowType windowType_;
    std::vector<float> window_;
    float coherentGain_ = 1.0f;

    void buildWindow();
    void fftRadix2(std::vector<std::complex<float>>& data) const;
};

} // namespace qaudio
