#include "stereo_analyzer.h"

#include <algorithm>
#include <cmath>
#include <complex>

namespace qaudio {

namespace {
constexpr float kInvSqrt2 = 0.7071067811865475f;
constexpr size_t kMaxPlotPoints = 2400;
constexpr double kPi = 3.14159265358979323846;

void fftInPlace(std::vector<std::complex<float>>& a) {
    const size_t n = a.size();
    for (size_t i = 1, j = 0; i < n; ++i) {
        size_t bit = n >> 1;
        for (; j & bit; bit >>= 1) j ^= bit;
        j ^= bit;
        if (i < j) std::swap(a[i], a[j]);
    }
    for (size_t len = 2; len <= n; len <<= 1) {
        const float ang = static_cast<float>(-2.0 * kPi / static_cast<double>(len));
        const std::complex<float> wlen(std::cos(ang), std::sin(ang));
        for (size_t i = 0; i < n; i += len) {
            std::complex<float> w(1.0f, 0.0f);
            const size_t half = len >> 1;
            for (size_t j = 0; j < half; ++j) {
                std::complex<float> u = a[i + j];
                std::complex<float> v = a[i + j + half] * w;
                a[i + j] = u + v;
                a[i + j + half] = u - v;
                w *= wlen;
            }
        }
    }
}
} // namespace

void StereoAnalyzer::reset(int32_t sampleRate, int32_t channels, double expectedDurationSeconds) {
    sampleRate_ = std::max(8000, sampleRate);
    channels_ = std::max(1, channels);

    sumLL_ = sumRR_ = sumLR_ = 0.0;
    sumMidSq_ = sumSideSq_ = 0.0;

    blockSamples_ = std::max<size_t>(1024, static_cast<size_t>(sampleRate_ / 10));
    curBlockCount_ = 0;
    blkLL_ = blkRR_ = blkLR_ = 0.0;
    blkMidSq_ = blkSideSq_ = 0.0;
    minCorr_ = 1.0f;
    rawStereoTimeline_.clear();

    double estSamples = (expectedDurationSeconds > 0.0)
        ? (expectedDurationSeconds * sampleRate_)
        : (sampleRate_ * 240.0);
    pointStride_ = std::max<size_t>(1, static_cast<size_t>(estSamples / kMaxPlotPoints));
    sampleCounter_ = 0;
    points_.clear();
    points_.reserve(kMaxPlotPoints * 2);

    // Nebula Scope: sample ~220 evenly spaced 1024-pt STFT frames across the track
    nebulaHop_ = std::max<size_t>(kNebulaFftSize / 2, static_cast<size_t>(estSamples / 220.0));
    nebulaSinceLast_ = 0;
    nebulaBufPos_ = 0;
    nebulaBufL_.assign(kNebulaFftSize, 0.0f);
    nebulaBufR_.assign(kNebulaFftSize, 0.0f);
    nebulaAccum_.assign(kNebulaFreqBins * kNebulaPanBins, 0.0);
    nebulaHann_.resize(kNebulaFftSize);
    for (int i = 0; i < kNebulaFftSize; ++i) {
        nebulaHann_[i] = 0.5f * (1.0f - std::cos(static_cast<float>(2.0 * kPi * i / (kNebulaFftSize - 1))));
    }
    const int halfBins = kNebulaFftSize / 2;
    const double nyquist = static_cast<double>(sampleRate_) * 0.5;
    const double fMin = 20.0;
    const double fMax = std::max(fMin * 2.0, nyquist);
    const double logRatio = std::log(fMax / fMin);
    nebulaBinToRow_.resize(halfBins + 1, -1);
    for (int k = 1; k <= halfBins; ++k) {
        double freq = (static_cast<double>(k) / halfBins) * nyquist;
        if (freq < fMin) {
            nebulaBinToRow_[k] = 0;
        } else {
            int row = static_cast<int>((std::log(freq / fMin) / logRatio) * (kNebulaFreqBins - 1));
            nebulaBinToRow_[k] = std::clamp(row, 0, kNebulaFreqBins - 1);
        }
    }
}

void StereoAnalyzer::processNebulaFrame() {
    std::vector<std::complex<float>> z(kNebulaFftSize);
    for (int i = 0; i < kNebulaFftSize; ++i) {
        int idx = (nebulaBufPos_ + i) & (kNebulaFftSize - 1);
        float w = nebulaHann_[i];
        z[i] = std::complex<float>(nebulaBufL_[idx] * w, nebulaBufR_[idx] * w);
    }
    fftInPlace(z);

    // Unpack real FFT(L) and FFT(R) from packed complex FFT(L + i*R) via Hermitian symmetry
    const int halfBins = kNebulaFftSize / 2;
    const float invNorm = 1.0f / static_cast<float>(halfBins);
    for (int k = 1; k <= halfBins; ++k) {
        int row = nebulaBinToRow_[k];
        if (row < 0) continue;
        const std::complex<float> zk = z[k];
        const std::complex<float> zc = std::conj(z[(kNebulaFftSize - k) & (kNebulaFftSize - 1)]);
        const std::complex<float> xl = 0.5f * (zk + zc) * invNorm;
        const std::complex<float> xr = std::complex<float>(0.0f, -0.5f) * (zk - zc) * invNorm;
        const double pL = static_cast<double>(std::norm(xl));
        const double pR = static_cast<double>(std::norm(xr));
        const double tot = pL + pR;
        if (tot <= 1e-10) continue;
        // Energy pan [-1..+1]: -1 = hard L, 0 = center, +1 = hard R
        const double pan = std::clamp((pR - pL) / tot, -1.0, 1.0);
        const int panCol = std::clamp(
            static_cast<int>(std::llround((pan + 1.0) * 0.5 * (kNebulaPanBins - 1))),
            0, kNebulaPanBins - 1
        );
        nebulaAccum_[row * kNebulaPanBins + panCol] += tot;
    }
}

void StereoAnalyzer::pushFrames(const float* left, const float* right, size_t count) {
    if (!left || count == 0) return;
    const bool stereo = (channels_ >= 2 && right != nullptr);

    for (size_t i = 0; i < count; ++i) {
        float l = left[i];
        float r = stereo ? right[i] : l;

        double dl = l;
        double dr = r;
        sumLL_ += dl * dl;
        sumRR_ += dr * dr;
        sumLR_ += dl * dr;

        double mid = (dl + dr) * kInvSqrt2;
        double side = (dl - dr) * kInvSqrt2;
        sumMidSq_ += mid * mid;
        sumSideSq_ += side * side;

        blkLL_ += dl * dl;
        blkRR_ += dr * dr;
        blkLR_ += dl * dr;
        blkMidSq_ += mid * mid;
        blkSideSq_ += side * side;
        curBlockCount_++;

        if (curBlockCount_ >= blockSamples_) {
            double denom = std::sqrt(blkLL_ * blkRR_);
            float cVal = -2.0f; // silent/single-channel undefined sentinel
            if (denom > 1e-10) {
                float c = static_cast<float>(std::clamp(blkLR_ / denom, -1.0, 1.0));
                cVal = c;
                if (c < minCorr_) minCorr_ = c;
            }
            double msTotal = blkMidSq_ + blkSideSq_;
            float wVal = (msTotal > 1e-12)
                ? static_cast<float>(std::clamp(blkSideSq_ / msTotal, 0.0, 1.0))
                : -1.0f;
            rawStereoTimeline_.push_back(cVal);
            rawStereoTimeline_.push_back(wVal);
            blkLL_ = blkRR_ = blkLR_ = 0.0;
            blkMidSq_ = blkSideSq_ = 0.0;
            curBlockCount_ = 0;
        }

        if ((sampleCounter_ % pointStride_) == 0 && points_.size() < kMaxPlotPoints * 2) {
            points_.push_back(static_cast<float>(std::clamp(mid, -1.0, 1.0)));
            points_.push_back(static_cast<float>(std::clamp(side, -1.0, 1.0)));
        }
        nebulaBufL_[nebulaBufPos_] = l;
        nebulaBufR_[nebulaBufPos_] = r;
        nebulaBufPos_ = (nebulaBufPos_ + 1) & (kNebulaFftSize - 1);
        nebulaSinceLast_++;
        if (nebulaSinceLast_ >= nebulaHop_ && sampleCounter_ >= static_cast<size_t>(kNebulaFftSize)) {
            processNebulaFrame();
            nebulaSinceLast_ = 0;
        }
        sampleCounter_++;
    }
}

StereoStats StereoAnalyzer::finish() const {
    StereoStats out;
    out.vectorscopePoints = points_;

    const size_t totalSlices = rawStereoTimeline_.size() / 2;
    const size_t kMaxSlices = 3600;
    if (totalSlices <= kMaxSlices) {
        out.stereoTimeline = rawStereoTimeline_;
    } else {
        out.stereoTimeline.reserve(kMaxSlices * 2);
        for (size_t i = 0; i < kMaxSlices; ++i) {
            size_t src = (i * (totalSlices - 1)) / (kMaxSlices - 1);
            out.stereoTimeline.push_back(rawStereoTimeline_[src * 2]);
            out.stereoTimeline.push_back(rawStereoTimeline_[src * 2 + 1]);
        }
    }

    // Normalize Nebula frequency x pan heatmap over a 60 dB dynamic range
    double maxCell = 0.0;
    for (double v : nebulaAccum_) {
        if (v > maxCell) maxCell = v;
    }
    if (maxCell > 1e-12) {
        out.nebulaFreqBins = kNebulaFreqBins;
        out.nebulaPanBins = kNebulaPanBins;
        out.nebulaGrid.resize(kNebulaFreqBins * kNebulaPanBins, 0.0f);
        const double floorDb = -60.0;
        for (size_t i = 0; i < nebulaAccum_.size(); ++i) {
            double v = nebulaAccum_[i];
            if (v <= 1e-15) {
                out.nebulaGrid[i] = 0.0f;
            } else {
                double relDb = 10.0 * std::log10(v / maxCell);
                out.nebulaGrid[i] = static_cast<float>(std::clamp((relDb - floorDb) / (-floorDb), 0.0, 1.0));
            }
        }
    }

    double denom = std::sqrt(sumLL_ * sumRR_);
    if (denom > 1e-12) {
        out.correlation = static_cast<float>(std::clamp(sumLR_ / denom, -1.0, 1.0));
    } else {
        out.correlation = 1.0f;
    }
    out.minCorrelation = std::min(out.correlation, minCorr_);

    if (sumSideSq_ > 1e-12 && sumMidSq_ > 1e-12) {
        out.midSideRatioDb = static_cast<float>(10.0 * std::log10(sumMidSq_ / sumSideSq_));
    } else if (sumMidSq_ > 1e-12) {
        out.midSideRatioDb = 80.0f;
    }

    if (sumLL_ > 1e-12 && sumRR_ > 1e-12) {
        out.balanceDb = static_cast<float>(10.0 * std::log10(sumRR_ / sumLL_));
    }

    if (channels_ == 1) {
        out.statusLabel = "Mono Source";
    } else if (out.correlation > 0.999f && out.midSideRatioDb > 45.0f) {
        out.isFakeStereo = true;
        out.statusLabel = "Dual-Mono (Fake Stereo)";
    } else if (out.correlation < -0.15f) {
        out.isPhaseInverted = true;
        out.statusLabel = "Phase Inverted / Out of Phase";
    } else if (out.correlation < 0.25f) {
        out.statusLabel = "Very Wide Stereo (Check Mono)";
    } else if (out.correlation > 0.85f) {
        out.statusLabel = "Narrow Stereo";
    } else {
        out.statusLabel = "Healthy Stereo";
    }

    return out;
}

} // namespace qaudio
