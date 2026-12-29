#include "fft_engine.h"

#include <algorithm>
#include <cmath>

namespace qaudio {

namespace {
constexpr float kPi = 3.14159265358979323846f;
constexpr float kMinDb = -120.0f;
} // namespace

FftEngine::FftEngine(int32_t fftSize, WindowType windowType)
    : fftSize_(fftSize), windowType_(windowType) {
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

void FftEngine::beginStream(
    int32_t sampleRate,
    double expectedDurationSeconds,
    int32_t targetColumns,
    int32_t targetFreqBins,
    bool skipSpectrogramMatrix
) {
    streamSampleRate_ = sampleRate;
    streamTargetCols_ = std::max(1, targetColumns);
    streamSkipMatrix_ = skipSpectrogramMatrix;
    const int32_t numBins = fftSize_ / 2 + 1;
    streamOutBins_ = std::max(32, std::min(targetFreqBins, numBins));

    if (expectedDurationSeconds > 0.0 && sampleRate > 0) {
        double totalSamples = expectedDurationSeconds * static_cast<double>(sampleRate);
        streamHopSamples_ = std::max<size_t>(
            fftSize_ / 2,
            static_cast<size_t>(totalSamples / static_cast<double>(streamTargetCols_))
        );
    } else {
        streamHopSamples_ = std::max<size_t>(fftSize_ / 2, static_cast<size_t>(sampleRate / 2));
    }

    streamRing_.clear();
    streamRing_.reserve(static_cast<size_t>(fftSize_) * 2);
    streamColsDb_.clear();
    streamMeanLinear_.assign(numBins, 0.0);
    streamLogDbSum_.assign(numBins, 0.0);
    streamPeakDb_.assign(numBins, kMinDb);
    streamColCount_ = 0;
    streamSamplesSinceLastFft_ = 0;
}

void FftEngine::processFrame(const float* frameSamples) {
    const int32_t numBins = fftSize_ / 2 + 1;
    const float scale = 2.0f / (static_cast<float>(fftSize_) * coherentGain_);

    std::vector<std::complex<float>> buf(fftSize_);
    for (int32_t i = 0; i < fftSize_; ++i) {
        buf[i] = std::complex<float>(frameSamples[i] * window_[i], 0.0f);
    }

    fftRadix2(buf);

    std::vector<float> frameMag(numBins);
    for (int32_t b = 0; b < numBins; ++b) {
        float mag = std::abs(buf[b]) * scale;
        if (b == 0 || b == fftSize_ / 2) {
            mag *= 0.5f;
        }
        frameMag[b] = mag;
        float db = (mag > 1e-6f) ? (20.0f * std::log10(mag)) : kMinDb;
        db = std::clamp(db, kMinDb, 0.0f);
        streamMeanLinear_[b] += static_cast<double>(mag);
        streamLogDbSum_[b] += static_cast<double>(db);
        if (db > streamPeakDb_[b]) {
            streamPeakDb_[b] = db;
        }
    }

    if (!streamSkipMatrix_) {
        size_t baseIdx = streamColsDb_.size();
        streamColsDb_.resize(baseIdx + streamOutBins_, kMinDb);
        for (int32_t ob = 0; ob < streamOutBins_; ++ob) {
            int32_t bStart = (ob * numBins) / streamOutBins_;
            int32_t bEnd = std::max(bStart + 1, ((ob + 1) * numBins) / streamOutBins_);
            double powerSum = 0.0;
            int32_t count = 0;
            for (int32_t b = bStart; b < bEnd && b < numBins; ++b) {
                double m = static_cast<double>(frameMag[b]);
                powerSum += m * m;
                count++;
            }
            float rms = (count > 0) ? static_cast<float>(std::sqrt(powerSum / count)) : 0.0f;
            float db = (rms > 1e-6f) ? (20.0f * std::log10(rms)) : kMinDb;
            streamColsDb_[baseIdx + ob] = std::clamp(db, kMinDb, 0.0f);
        }
    }
    streamColCount_++;
}

void FftEngine::pushStreamSamples(const float* samples, size_t count) {
    if (count == 0 || streamSampleRate_ <= 0) return;

    streamRing_.insert(streamRing_.end(), samples, samples + count);

    while (streamRing_.size() >= static_cast<size_t>(fftSize_)) {
        if (streamSamplesSinceLastFft_ == 0 || streamSamplesSinceLastFft_ >= streamHopSamples_) {
            processFrame(streamRing_.data());
            streamSamplesSinceLastFft_ = 0;
        }
        size_t advance = std::min(streamHopSamples_, streamRing_.size() - fftSize_ + 1);
        if (advance == 0) advance = 1;
        streamRing_.erase(streamRing_.begin(), streamRing_.begin() + advance);
        streamSamplesSinceLastFft_ += advance;
        if (streamSamplesSinceLastFft_ >= streamHopSamples_) {
            streamSamplesSinceLastFft_ = 0;
        }
    }
}

SpectrogramData FftEngine::finishStream() {
    SpectrogramData result;
    result.maxFreqHz = static_cast<float>(streamSampleRate_) * 0.5f;
    const int32_t numBins = fftSize_ / 2 + 1;

    if (streamColCount_ == 0 && !streamRing_.empty()) {
        streamRing_.resize(fftSize_, 0.0f);
        processFrame(streamRing_.data());
    }

    result.freqBins = streamOutBins_;
    result.meanSpectrumDb.assign(numBins, kMinDb);
    result.logMeanSpectrumDb.assign(numBins, kMinDb);
    result.peakSpectrumDb = streamPeakDb_;

    if (streamColCount_ == 0) {
        return result;
    }

    for (int32_t b = 0; b < numBins; ++b) {
        double avgMag = streamMeanLinear_[b] / streamColCount_;
        float avgDb = (avgMag > 1e-6) ? static_cast<float>(20.0 * std::log10(avgMag)) : kMinDb;
        result.meanSpectrumDb[b] = std::clamp(avgDb, kMinDb, 0.0f);
        result.logMeanSpectrumDb[b] = std::clamp(
            static_cast<float>(streamLogDbSum_[b] / streamColCount_),
            kMinDb,
            0.0f
        );
    }

    if (streamSkipMatrix_) {
        result.timeColumns = 0;
        result.freqBins = 0;
        return result;
    }

    // If stream produced more columns than target, downsample time columns cleanly
    if (streamColCount_ > streamTargetCols_) {
        result.timeColumns = streamTargetCols_;
        result.magnitudesDb.assign(static_cast<size_t>(streamTargetCols_) * streamOutBins_, kMinDb);
        for (int32_t c = 0; c < streamTargetCols_; ++c) {
            int32_t srcStart = (c * streamColCount_) / streamTargetCols_;
            int32_t srcEnd = std::max(srcStart + 1, ((c + 1) * streamColCount_) / streamTargetCols_);
            for (int32_t ob = 0; ob < streamOutBins_; ++ob) {
                double sum = 0.0;
                int32_t count = 0;
                for (int32_t sc = srcStart; sc < srcEnd && sc < streamColCount_; ++sc) {
                    sum += static_cast<double>(streamColsDb_[static_cast<size_t>(sc) * streamOutBins_ + ob]);
                    count++;
                }
                result.magnitudesDb[static_cast<size_t>(c) * streamOutBins_ + ob] =
                    (count > 0) ? static_cast<float>(sum / count) : kMinDb;
            }
        }
    } else {
        result.timeColumns = streamColCount_;
        result.magnitudesDb = std::move(streamColsDb_);
    }

    return result;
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
