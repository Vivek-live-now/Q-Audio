#include "loudness_analyzer.h"

#include <algorithm>
#include <cmath>
#include <numeric>

namespace qaudio {

namespace {
constexpr double kPi = 3.14159265358979323846;
} // namespace

void LoudnessAnalyzer::reset(int32_t sampleRate, int32_t channels) {
    sampleRate_ = std::max(8000, sampleRate);
    channels_ = std::clamp(channels, 1, 2);

    initKWeightingFilters();

    step100msSamples_ = std::max<size_t>(1, static_cast<size_t>(sampleRate_ * 0.1));
    curSubSamples_ = 0;
    curSubEnergyL_ = 0.0;
    curSubEnergyR_ = 0.0;
    curSubPeak_ = 0.0f;
    subEnergies_.clear();
    subPeaks_.clear();

    drBlockSamples_ = std::max<size_t>(1, static_cast<size_t>(sampleRate_ * 3));
    curDrSamples_ = 0;
    curDrSqL_ = 0.0;
    curDrSqR_ = 0.0;
    curDrPeakL_ = 0.0f;
    curDrPeakR_ = 0.0f;
    drRmsList_.clear();
    drPeakList_.clear();
    drRmsListL_.clear();
    drPeakListL_.clear();
    drRmsListR_.clear();
    drPeakListR_.clear();

    totalSqSum_ = 0.0;
    totalSampleCount_ = 0;
    totalSqSumL_ = 0.0;
    totalSqSumR_ = 0.0;
    totalFrames_ = 0;
    maxSamplePeak_ = 0.0f;
    maxSamplePeakL_ = 0.0f;
    maxSamplePeakR_ = 0.0f;
    maxTruePeak_ = 0.0f;
    clippedSamples_ = 0;
    clippedSamplesL_ = 0;
    clippedSamplesR_ = 0;

    for (int i = 0; i < 4; ++i) {
        histL_[i] = 0.0f;
        histR_[i] = 0.0f;
    }
}

void LoudnessAnalyzer::initKWeightingFilters() {
    const double fs = static_cast<double>(sampleRate_);

    // ITU-R BS.1770-4 Stage 1: High-shelf filter (+4 dB above ~1681.97 Hz)
    {
        const double db = 3.999843853973347;
        const double f0 = 1681.974450955533;
        const double Q = 0.7071752369554196;
        const double K = std::tan(kPi * f0 / fs);
        const double Vh = std::pow(10.0, db / 20.0);
        const double Vb = std::pow(Vh, 0.4996667741545416);
        const double a0 = 1.0 + K / Q + K * K;

        preL_.b0 = (Vh + Vb * K / Q + K * K) / a0;
        preL_.b1 = 2.0 * (K * K - Vh) / a0;
        preL_.b2 = (Vh - Vb * K / Q + K * K) / a0;
        preL_.a1 = 2.0 * (K * K - 1.0) / a0;
        preL_.a2 = (1.0 - K / Q + K * K) / a0;
        preL_.z1 = preL_.z2 = 0.0;
        preR_ = preL_;
    }

    // ITU-R BS.1770-4 Stage 2: High-pass RLB weighting filter (~38.135 Hz)
    {
        const double f0 = 38.13547087602444;
        const double Q = 0.5003270373238773;
        const double K = std::tan(kPi * f0 / fs);
        const double a0 = 1.0 + K / Q + K * K;

        hpfL_.b0 = 1.0 / a0;
        hpfL_.b1 = -2.0 / a0;
        hpfL_.b2 = 1.0 / a0;
        hpfL_.a1 = 2.0 * (K * K - 1.0) / a0;
        hpfL_.a2 = (1.0 - K / Q + K * K) / a0;
        hpfL_.z1 = hpfL_.z2 = 0.0;
        hpfR_ = hpfL_;
    }
}

float LoudnessAnalyzer::cubicInterpolate(float y0, float y1, float y2, float y3, float t) {
    float a0 = -0.5f * y0 + 1.5f * y1 - 1.5f * y2 + 0.5f * y3;
    float a1 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
    float a2 = -0.5f * y0 + 0.5f * y2;
    float a3 = y1;
    return ((a0 * t + a1) * t + a2) * t + a3;
}

void LoudnessAnalyzer::updateTruePeak(float sample, float hist[4]) {
    hist[0] = hist[1];
    hist[1] = hist[2];
    hist[2] = hist[3];
    hist[3] = sample;

    for (int phase = 0; phase < 4; ++phase) {
        float t = static_cast<float>(phase) * 0.25f;
        float v = std::abs(cubicInterpolate(hist[0], hist[1], hist[2], hist[3], t));
        if (v > maxTruePeak_) {
            maxTruePeak_ = v;
        }
    }
}

void LoudnessAnalyzer::pushFrames(const float* left, const float* right, size_t count) {
    if (!left || count == 0) return;
    const bool stereo = (channels_ >= 2 && right != nullptr);

    for (size_t i = 0; i < count; ++i) {
        float l = left[i];
        float r = stereo ? right[i] : l;

        float absL = std::abs(l);
        float absR = std::abs(r);
        if (absL > maxSamplePeakL_) maxSamplePeakL_ = absL;
        if (stereo && absR > maxSamplePeakR_) maxSamplePeakR_ = absR;
        if (absL > maxSamplePeak_) maxSamplePeak_ = absL;
        if (stereo && absR > maxSamplePeak_) maxSamplePeak_ = absR;
        if (absL >= 0.9999f) {
            clippedSamples_++;
            clippedSamplesL_++;
        }
        if (stereo && absR >= 0.9999f) {
            clippedSamples_++;
            clippedSamplesR_++;
        }

        updateTruePeak(l, histL_);
        if (stereo) {
            updateTruePeak(r, histR_);
        }

        totalSqSumL_ += static_cast<double>(l) * l;
        totalSqSum_ += static_cast<double>(l) * l;
        totalSampleCount_++;
        totalFrames_++;
        if (stereo) {
            totalSqSumR_ += static_cast<double>(r) * r;
            totalSqSum_ += static_cast<double>(r) * r;
            totalSampleCount_++;
        }

        // K-weighted energy for BS.1770-4
        float kwL = hpfL_.process(preL_.process(l));
        curSubEnergyL_ += static_cast<double>(kwL) * kwL;
        if (stereo) {
            float kwR = hpfR_.process(preR_.process(r));
            curSubEnergyR_ += static_cast<double>(kwR) * kwR;
        }
        if (absL > curSubPeak_) curSubPeak_ = absL;
        if (stereo && absR > curSubPeak_) curSubPeak_ = absR;
        curSubSamples_++;

        if (curSubSamples_ >= step100msSamples_) {
            double e = curSubEnergyL_ / static_cast<double>(curSubSamples_);
            if (stereo) {
                e += curSubEnergyR_ / static_cast<double>(curSubSamples_);
            }
            subEnergies_.push_back(e);
            subPeaks_.push_back(curSubPeak_);
            curSubSamples_ = 0;
            curSubEnergyL_ = 0.0;
            curSubEnergyR_ = 0.0;
            curSubPeak_ = 0.0f;
        }

        // 3 s DR accumulation
        curDrSqL_ += static_cast<double>(l) * l;
        if (absL > curDrPeakL_) curDrPeakL_ = absL;
        if (stereo) {
            curDrSqR_ += static_cast<double>(r) * r;
            if (absR > curDrPeakR_) curDrPeakR_ = absR;
        }
        curDrSamples_++;

        if (curDrSamples_ >= drBlockSamples_) {
            double rmsL = std::sqrt(2.0 * curDrSqL_ / static_cast<double>(curDrSamples_));
            drRmsList_.push_back(rmsL);
            drPeakList_.push_back(curDrPeakL_);
            drRmsListL_.push_back(rmsL);
            drPeakListL_.push_back(curDrPeakL_);
            if (stereo) {
                double rmsR = std::sqrt(2.0 * curDrSqR_ / static_cast<double>(curDrSamples_));
                drRmsList_.push_back(rmsR);
                drPeakList_.push_back(curDrPeakR_);
                drRmsListR_.push_back(rmsR);
                drPeakListR_.push_back(curDrPeakR_);
            }
            curDrSamples_ = 0;
            curDrSqL_ = 0.0;
            curDrSqR_ = 0.0;
            curDrPeakL_ = 0.0f;
            curDrPeakR_ = 0.0f;
        }
    }
}

int32_t LoudnessAnalyzer::computeDrScore(
    const std::vector<double>& rmsList,
    const std::vector<float>& peakList,
    float fallbackCrestDb
) {
    if (!rmsList.empty() && peakList.size() == rmsList.size()) {
        std::vector<double> sortedRms = rmsList;
        std::vector<float> sortedPeaks = peakList;
        std::sort(sortedRms.begin(), sortedRms.end(), std::greater<double>());
        std::sort(sortedPeaks.begin(), sortedPeaks.end(), std::greater<float>());

        size_t topCount = std::max<size_t>(1, sortedRms.size() / 5);
        double sqMean = 0.0;
        for (size_t i = 0; i < topCount; ++i) {
            sqMean += sortedRms[i] * sortedRms[i];
        }
        double top20Rms = std::sqrt(sqMean / static_cast<double>(topCount));
        float refPeak = (sortedPeaks.size() >= 2) ? sortedPeaks[1] : sortedPeaks[0];
        if (top20Rms > 1e-9 && refPeak > 1e-9) {
            double drDb = 20.0 * std::log10(static_cast<double>(refPeak) / top20Rms);
            return std::clamp(static_cast<int32_t>(std::llround(drDb)), 0, 30);
        }
    }
    if (fallbackCrestDb > 0.0f) {
        return std::clamp(static_cast<int32_t>(std::llround(fallbackCrestDb)), 0, 30);
    }
    return 0;
}

LoudnessStats LoudnessAnalyzer::finish() const {
    LoudnessStats out;
    out.clippedSamples = clippedSamples_;

    if (totalSampleCount_ == 0) {
        return out;
    }

    auto toDb = [](double lin, double floorDb) -> float {
        if (lin <= 1e-12) return static_cast<float>(floorDb);
        return static_cast<float>(std::max(floorDb, 20.0 * std::log10(lin)));
    };

    out.samplePeakDbfs = toDb(maxSamplePeak_, -120.0);
    out.truePeakDbtp = toDb(std::max(maxSamplePeak_, maxTruePeak_), -120.0);
    double rmsLin = std::sqrt(totalSqSum_ / static_cast<double>(totalSampleCount_));
    out.rmsDbfs = toDb(rmsLin, -120.0);
    out.crestFactorDb = std::max(0.0f, out.samplePeakDbfs - out.rmsDbfs);

    if (totalFrames_ > 0) {
        out.ch1PeakDbfs = toDb(maxSamplePeakL_, -120.0);
        double rmsL = std::sqrt(totalSqSumL_ / static_cast<double>(totalFrames_));
        out.ch1RmsDbfs = toDb(rmsL, -120.0);
        float crestL = std::max(0.0f, out.ch1PeakDbfs - out.ch1RmsDbfs);
        out.ch1DrScore = computeDrScore(drRmsListL_, drPeakListL_, (rmsL > 1e-9 && maxSamplePeakL_ > 1e-9) ? crestL : 0.0f);
        out.ch1ClippedSamples = clippedSamplesL_;

        if (channels_ >= 2) {
            out.ch2PeakDbfs = toDb(maxSamplePeakR_, -120.0);
            double rmsR = std::sqrt(totalSqSumR_ / static_cast<double>(totalFrames_));
            out.ch2RmsDbfs = toDb(rmsR, -120.0);
            float crestR = std::max(0.0f, out.ch2PeakDbfs - out.ch2RmsDbfs);
            out.ch2DrScore = computeDrScore(drRmsListR_, drPeakListR_, (rmsR > 1e-9 && maxSamplePeakR_ > 1e-9) ? crestR : 0.0f);
            out.ch2ClippedSamples = clippedSamplesR_;
        } else {
            out.ch2PeakDbfs = out.ch1PeakDbfs;
            out.ch2RmsDbfs = out.ch1RmsDbfs;
            out.ch2DrScore = out.ch1DrScore;
            out.ch2ClippedSamples = out.ch1ClippedSamples;
        }
    }

    // BS.1770-4 Integrated LUFS (400 ms sliding blocks = 4 x 100 ms sub-blocks)
    if (subEnergies_.size() >= 4) {
        std::vector<double> blockEnergy;
        std::vector<double> blockLufs;
        std::vector<float> allMomLufs;
        blockEnergy.reserve(subEnergies_.size() - 3);
        blockLufs.reserve(subEnergies_.size() - 3);
        allMomLufs.reserve(subEnergies_.size() - 3);

        for (size_t i = 0; i + 3 < subEnergies_.size(); ++i) {
            double z = 0.25 * (subEnergies_[i] + subEnergies_[i + 1] + subEnergies_[i + 2] + subEnergies_[i + 3]);
            double l = (z > 1e-12) ? (-0.691 + 10.0 * std::log10(z)) : -70.0;
            allMomLufs.push_back(static_cast<float>(std::clamp(l, -70.0, 6.0)));
            if (l > -70.0) {
                blockEnergy.push_back(z);
                blockLufs.push_back(l);
            }
        }

        const size_t kTargetPts = 240;
        const size_t rawCount = allMomLufs.size();
        const size_t outCount = std::min(kTargetPts, rawCount);
        out.momentaryLufsTimeline.reserve(outCount);
        out.blockPeakDbfsTimeline.reserve(outCount);
        for (size_t idx = 0; idx < outCount; ++idx) {
            size_t b = (outCount > 1) ? ((idx * (rawCount - 1)) / (outCount - 1)) : 0;
            out.momentaryLufsTimeline.push_back(allMomLufs[b]);
            size_t peakIdx = std::min(b + 3, subPeaks_.size() - 1);
            float maxP = subPeaks_[peakIdx];
            for (size_t k = b; k <= peakIdx; ++k) {
                if (subPeaks_[k] > maxP) maxP = subPeaks_[k];
            }
            out.blockPeakDbfsTimeline.push_back(toDb(maxP, -120.0));
        }

        if (!blockEnergy.empty()) {
            double absMean = std::accumulate(blockEnergy.begin(), blockEnergy.end(), 0.0) /
                             static_cast<double>(blockEnergy.size());
            double absLufs = -0.691 + 10.0 * std::log10(std::max(1e-12, absMean));
            double relGate = absLufs - 10.0;

            double relSum = 0.0;
            size_t relCount = 0;
            for (size_t i = 0; i < blockEnergy.size(); ++i) {
                if (blockLufs[i] >= relGate) {
                    relSum += blockEnergy[i];
                    relCount++;
                }
            }
            if (relCount > 0) {
                double intMean = relSum / static_cast<double>(relCount);
                out.integratedLufs = static_cast<float>(-0.691 + 10.0 * std::log10(std::max(1e-12, intMean)));
            }
        }
    }

    // Short-term (3 s = 30 x 100 ms sub-blocks) max & LRA
    if (subEnergies_.size() >= 30) {
        std::vector<double> stEnergy;
        std::vector<double> stLufs;
        stEnergy.reserve(subEnergies_.size() - 29);
        stLufs.reserve(subEnergies_.size() - 29);

        float maxSt = -70.0f;
        for (size_t i = 0; i + 29 < subEnergies_.size(); ++i) {
            double sum = 0.0;
            for (size_t k = 0; k < 30; ++k) sum += subEnergies_[i + k];
            double z = sum / 30.0;
            double l = (z > 1e-12) ? (-0.691 + 10.0 * std::log10(z)) : -120.0;
            if (l > maxSt) maxSt = static_cast<float>(l);
            if (l > -70.0) {
                stEnergy.push_back(z);
                stLufs.push_back(l);
            }
        }
        out.maxShortTermLufs = maxSt;

        if (!stEnergy.empty()) {
            double absMean = std::accumulate(stEnergy.begin(), stEnergy.end(), 0.0) /
                             static_cast<double>(stEnergy.size());
            double relGate = (-0.691 + 10.0 * std::log10(std::max(1e-12, absMean))) - 20.0;

            std::vector<double> gated;
            for (size_t i = 0; i < stLufs.size(); ++i) {
                if (stLufs[i] >= relGate) gated.push_back(stLufs[i]);
            }
            if (gated.size() >= 2) {
                std::sort(gated.begin(), gated.end());
                size_t p10 = static_cast<size_t>(0.10 * (gated.size() - 1));
                size_t p95 = static_cast<size_t>(0.95 * (gated.size() - 1));
                out.loudnessRangeLu = static_cast<float>(std::max(0.0, gated[p95] - gated[p10]));
            }
        }
    } else {
        out.maxShortTermLufs = out.integratedLufs;
    }

    // Dynamic Range (DR) score
    out.drScore = computeDrScore(
        drRmsList_,
        drPeakList_,
        (rmsLin > 1e-9 && maxSamplePeak_ > 1e-9) ? out.crestFactorDb : 0.0f
    );

    return out;
}

} // namespace qaudio
