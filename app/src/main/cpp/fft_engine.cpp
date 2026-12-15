#include "fft_engine.h"

#include <algorithm>
#include <cmath>
#include <numeric>

namespace qaudio {

namespace {
constexpr float kPi = 3.14159265358979323846f;
constexpr float kMinDb = -120.0f;
} // namespace

FftEngine::FftEngine(int32_t fftSize, WindowType windowType)
    : fftSize_(fftSize), windowType_(windowType) {
    // Clamp to power of 2 >= 256
    int32_t n = 256;
    while (n < fftSize_ && n < 32768) {
        n <<= 1;
    }
    fftSize_ = n;
    buildWindow();
}

void FftEngine::buildWindow() {
    window_.resize(fftSize_);
    double sum = 0.0;
    for (int32_t i = 0; i < fftSize_; ++i) {
        double phase = (2.0 * kPi * i) / (fftSize_ - 1);
        double w = 1.0;
        if (windowType_ == WindowType::HANN) {
            w = 0.5 * (1.0 - std::cos(phase));
        } else {
            // 4-term Blackman-Harris
            w = 0.35875
                - 0.48829 * std::cos(phase)
                + 0.14128 * std::cos(2.0 * phase)
                - 0.01168 * std::cos(3.0 * phase);
        }
        window_[i] = static_cast<float>(w);
        sum += w;
    }
    coherentGain_ = static_cast<float>(sum / fftSize_);
    if (coherentGain_ <= 1e-6f) coherentGain_ = 1.0f;
}

void FftEngine::fftRadix2(std::vector<std::complex<float>>& a) const {
    const int32_t n = static_cast<int32_t>(a.size());
    // Bit-reversal permutation
    for (int32_t i = 1, j = 0; i < n; ++i) {
        int32_t bit = n >> 1;
        for (; j & bit; bit >>= 1) {
            j ^= bit;
        }
        j ^= bit;
        if (i < j) {
            std::swap(a[i], a[j]);
        }
    }

    // Cooley-Tukey iterative FFT
    for (int32_t len = 2; len <= n; len <<= 1) {
        float ang = -2.0f * kPi / static_cast<float>(len);
        std::complex<float> wlen(std::cos(ang), std::sin(ang));
        for (int32_t i = 0; i < n; i += len) {
            std::complex<float> w(1.0f, 0.0f);
            for (int32_t j = 0; j < len / 2; ++j) {
                std::complex<float> u = a[i + j];
                std::complex<float> v = a[i + j + len / 2] * w;
                a[i + j] = u + v;
                a[i + j + len / 2] = u - v;
                w *= wlen;
            }
        }
    }
}

SpectrogramData FftEngine::computeSpectrogram(
    const std::vector<float>& monoSamples,
    int32_t sampleRate,
    int32_t targetColumns,
    int32_t targetFreqBins
) const {
    SpectrogramData result;
    result.maxFreqHz = static_cast<float>(sampleRate) * 0.5f;

    const int32_t numBins = fftSize_ / 2 + 1;
    result.meanSpectrumDb.assign(numBins, kMinDb);
    result.peakSpectrumDb.assign(numBins, kMinDb);

    if (monoSamples.size() < static_cast<size_t>(fftSize_) || sampleRate <= 0) {
        return result;
    }

    const int32_t totalFrames = static_cast<int32_t>(monoSamples.size()) - fftSize_;
    const int32_t cols = std::max(1, std::min(targetColumns, totalFrames / 16 + 1));
    const int32_t outBins = std::max(32, std::min(targetFreqBins, numBins));

    result.timeColumns = cols;
    result.freqBins = outBins;
    result.magnitudesDb.assign(static_cast<size_t>(cols) * outBins, kMinDb);

    std::vector<double> meanLinear(numBins, 0.0);
    std::vector<std::complex<float>> buf(fftSize_);
    std::vector<float> frameDb(numBins);

    const float scale = 2.0f / (static_cast<float>(fftSize_) * coherentGain_);

    for (int32_t c = 0; c < cols; ++c) {
        size_t start = (cols == 1)
            ? 0
            : static_cast<size_t>((static_cast<double>(c) / (cols - 1)) * totalFrames);

        for (int32_t i = 0; i < fftSize_; ++i) {
            buf[i] = std::complex<float>(monoSamples[start + i] * window_[i], 0.0f);
        }

        fftRadix2(buf);

        for (int32_t b = 0; b < numBins; ++b) {
            float mag = std::abs(buf[b]) * scale;
            if (b == 0 || b == fftSize_ / 2) {
                mag *= 0.5f;
            }
            float db = (mag > 1e-6f) ? (20.0f * std::log10(mag)) : kMinDb;
            db = std::clamp(db, kMinDb, 0.0f);
            frameDb[b] = db;
            meanLinear[b] += static_cast<double>(mag);
            if (db > result.peakSpectrumDb[b]) {
                result.peakSpectrumDb[b] = db;
            }
        }

        // Downsample frequency bins into outBins using max-pooling to preserve narrow peaks/shelves
        for (int32_t ob = 0; ob < outBins; ++ob) {
            int32_t bStart = (ob * numBins) / outBins;
            int32_t bEnd = std::max(bStart + 1, ((ob + 1) * numBins) / outBins);
            float peak = kMinDb;
            for (int32_t b = bStart; b < bEnd && b < numBins; ++b) {
                if (frameDb[b] > peak) peak = frameDb[b];
            }
            result.magnitudesDb[static_cast<size_t>(c) * outBins + ob] = peak;
        }
    }

    for (int32_t b = 0; b < numBins; ++b) {
        double avgMag = meanLinear[b] / cols;
        float avgDb = (avgMag > 1e-6) ? static_cast<float>(20.0 * std::log10(avgMag)) : kMinDb;
        result.meanSpectrumDb[b] = std::clamp(avgDb, kMinDb, 0.0f);
    }

    return result;
}

} // namespace qaudio
