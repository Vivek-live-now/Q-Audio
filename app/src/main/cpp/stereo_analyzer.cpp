#include "stereo_analyzer.h"

#include <algorithm>
#include <cmath>

namespace qaudio {

namespace {
constexpr float kInvSqrt2 = 0.7071067811865475f;
constexpr size_t kMaxPlotPoints = 2400;
} // namespace

void StereoAnalyzer::reset(int32_t sampleRate, int32_t channels, double expectedDurationSeconds) {
    sampleRate_ = std::max(8000, sampleRate);
    channels_ = std::max(1, channels);

    sumLL_ = sumRR_ = sumLR_ = 0.0;
    sumMidSq_ = sumSideSq_ = 0.0;

    blockSamples_ = std::max<size_t>(1024, static_cast<size_t>(sampleRate_ / 10));
    curBlockCount_ = 0;
    blkLL_ = blkRR_ = blkLR_ = 0.0;
    minCorr_ = 1.0f;

    double estSamples = (expectedDurationSeconds > 0.0)
        ? (expectedDurationSeconds * sampleRate_)
        : (sampleRate_ * 240.0);
    pointStride_ = std::max<size_t>(1, static_cast<size_t>(estSamples / kMaxPlotPoints));
    sampleCounter_ = 0;
    points_.clear();
    points_.reserve(kMaxPlotPoints * 2);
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
        curBlockCount_++;

        if (curBlockCount_ >= blockSamples_) {
            double denom = std::sqrt(blkLL_ * blkRR_);
            if (denom > 1e-10) {
                float c = static_cast<float>(std::clamp(blkLR_ / denom, -1.0, 1.0));
                if (c < minCorr_) minCorr_ = c;
            }
            blkLL_ = blkRR_ = blkLR_ = 0.0;
            curBlockCount_ = 0;
        }

        if ((sampleCounter_ % pointStride_) == 0 && points_.size() < kMaxPlotPoints * 2) {
            points_.push_back(static_cast<float>(std::clamp(mid, -1.0, 1.0)));
            points_.push_back(static_cast<float>(std::clamp(side, -1.0, 1.0)));
        }
        sampleCounter_++;
    }
}

StereoStats StereoAnalyzer::finish() const {
    StereoStats out;
    out.vectorscopePoints = points_;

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
