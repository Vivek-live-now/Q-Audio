#include "loudness_analyzer.h"

#include <algorithm>
#include <cmath>
#include <numeric>

namespace qaudio {

namespace {
constexpr double kPi = 3.14159265358979323846;
constexpr float kNearFsThreshold = 0.9999f;     // ~ -0.00087 dBFS
constexpr float kFlatTopFloor = 0.98f;          // ~ -0.18 dBFS
constexpr float kFlatTopMaxDelta = 0.0005f;
constexpr float kSilenceThreshold = 0.001f;     // -60 dBFS

// Reversed 64-tap (4 phases x 16 taps) Kaiser-windowed sinc 4x polyphase FIR (beta=5.5, fc=0.125)
// Ordered oldest->newest for contiguous branchless SIMD dot products.
// Max L1 norm across all 4 phases is 1.984061 (< 2.0f).
constexpr float kTruePeakFirRev[4][16] = {
    { -0.001169794f, 0.003315626f, -0.007329842f, 0.014241118f, -0.025975972f, 0.047700677f, -0.102922539f, 0.974116379f, 0.135027354f, -0.056339170f, 0.030113478f, -0.016609698f, 0.008733719f, -0.004111622f, 0.001572670f, -0.000362384f },
    { -0.002027329f, 0.006362836f, -0.014738319f, 0.029368612f, -0.054114982f, 0.098347140f, -0.198258925f, 0.780168736f, 0.463425617f, -0.162708786f, 0.084429174f, -0.046637131f, 0.024959515f, -0.012160921f, 0.004968769f, -0.001384007f },
    { -0.001384007f, 0.004968769f, -0.012160921f, 0.024959515f, -0.046637131f, 0.084429174f, -0.162708786f, 0.463425617f, 0.780168736f, -0.198258925f, 0.098347140f, -0.054114982f, 0.029368612f, -0.014738319f, 0.006362836f, -0.002027329f },
    { -0.000362384f, 0.001572670f, -0.004111622f, 0.008733719f, -0.016609698f, 0.030113478f, -0.056339170f, 0.135027354f, 0.974116379f, -0.102922539f, 0.047700677f, -0.025975972f, 0.014241118f, -0.007329842f, 0.003315626f, -0.001169794f },
};
} // namespace

void LoudnessAnalyzer::reset(int32_t sampleRate, int32_t channels) {
    sampleRate_ = std::max(8000, sampleRate);
    channels_ = std::clamp(channels, 1, 2);

    initKWeightingFilters();
    initBandSplitFilters();

    step100msSamples_ = std::max<size_t>(1, static_cast<size_t>(sampleRate_ * 0.1));
    curSubSamples_ = 0;
    curSubEnergyL_ = 0.0;
    curSubEnergyR_ = 0.0;
    curSubPeak_ = 0.0f;
    curSubTruePeak_ = 0.0f;
    subEnergies_.clear();
    subPeaks_.clear();
    subTruePeaks_.clear();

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
    totalSumL_ = 0.0;
    totalSumR_ = 0.0;
    totalSampleCount_ = 0;
    totalSqSumL_ = 0.0;
    totalSqSumR_ = 0.0;
    totalFrames_ = 0;
    maxSamplePeak_ = 0.0f;
    maxSamplePeakFrame_ = 0;
    maxSamplePeakL_ = 0.0f;
    maxSamplePeakR_ = 0.0f;
    maxTruePeak_ = 0.0f;
    maxTruePeakFrame_ = 0;
    clippedSamples_ = 0;
    clippedSamplesL_ = 0;
    clippedSamplesR_ = 0;
    strictOverSamples_ = 0;
    clipEvents_ = 0;
    hasFirstClip_ = false;
    firstClipFrame_ = 0;
    longestClipSamples_ = 0;
    longestClipStartFrame_ = 0;
    flatTopEvents_ = 0;
    flatTopSamples_ = 0;
    intersampleOvers_ = 0;
    clipStateL_ = ClipChannelState{};
    clipStateR_ = ClipChannelState{};

    seenActive_ = false;
    firstActiveFrame_ = 0;
    lastActiveFrame_ = 0;
    inSilenceRun_ = false;
    curSilenceStartFrame_ = 0;
    curSilenceLen_ = 0;
    internalGapCount_ = 0;
    longestGapLen_ = 0;
    longestGapStartFrame_ = 0;

    bandSqSub_ = 0.0;
    bandSqBass_ = 0.0;
    bandSqMid_ = 0.0;
    bandSqTreble_ = 0.0;
    curBandSqSub_ = 0.0;
    curBandSqBass_ = 0.0;
    curBandSqMid_ = 0.0;
    curBandSqTreble_ = 0.0;
    liveBandSlices_.clear();

    for (int i = 0; i < kTpTaps * 2; ++i) {
        histL_[i] = 0.0f;
        histR_[i] = 0.0f;
    }
    histPosL_ = 0;
    histPosR_ = 0;
    tpActiveL_ = 0;
    tpActiveR_ = 0;
    tpSubActiveL_ = 0;
    tpSubActiveR_ = 0;
}

LoudnessAnalyzer::Biquad LoudnessAnalyzer::makeLowpass(double fs, double fc, double q) {
    Biquad b;
    const double clampedFc = std::clamp(fc, 10.0, fs * 0.45);
    const double K = std::tan(kPi * clampedFc / fs);
    const double a0 = 1.0 + K / q + K * K;
    b.b0 = (K * K) / a0;
    b.b1 = 2.0 * b.b0;
    b.b2 = b.b0;
    b.a1 = 2.0 * (K * K - 1.0) / a0;
    b.a2 = (1.0 - K / q + K * K) / a0;
    return b;
}

LoudnessAnalyzer::Biquad LoudnessAnalyzer::makeHighpass(double fs, double fc, double q) {
    Biquad b;
    const double clampedFc = std::clamp(fc, 10.0, fs * 0.45);
    const double K = std::tan(kPi * clampedFc / fs);
    const double a0 = 1.0 + K / q + K * K;
    b.b0 = 1.0 / a0;
    b.b1 = -2.0 * b.b0;
    b.b2 = b.b0;
    b.a1 = 2.0 * (K * K - 1.0) / a0;
    b.a2 = (1.0 - K / q + K * K) / a0;
    return b;
}

void LoudnessAnalyzer::Bw4Split::init(double fs, double fc) {
    constexpr double q1 = 0.541196100146197;
    constexpr double q2 = 1.3065629648763765;
    lp1 = makeLowpass(fs, fc, q1);
    lp2 = makeLowpass(fs, fc, q2);
    hp1 = makeHighpass(fs, fc, q1);
    hp2 = makeHighpass(fs, fc, q2);
}

void LoudnessAnalyzer::initBandSplitFilters() {
    const double fs = static_cast<double>(sampleRate_);
    split30L_.init(fs, 30.0);
    split30R_.init(fs, 30.0);
    split250L_.init(fs, 250.0);
    split250R_.init(fs, 250.0);
    split4kL_.init(fs, 4000.0);
    split4kR_.init(fs, 4000.0);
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

void LoudnessAnalyzer::updateTruePeak(
    float sample,
    float hist[kTpTaps * 2],
    int& histPos,
    int& tpActive,
    int& tpSubActive,
    uint64_t frameIdx
) {
    hist[histPos] = sample;
    hist[histPos + kTpTaps] = sample;

    // Exact L1-norm skip bound: max phase L1 = 1.984061 < 2.0f.
    // Global True Peak & intersample overs track maxTruePeak_ / 1.0f;
    // Block-local curSubTruePeak_ tracks accurate TP_3s(t) for PSR(t) down to -46 dBFS.
    const float absS = std::abs(sample);
    const float skipThresh = std::min(maxTruePeak_, 1.0f) * 0.5f;
    if (absS > skipThresh) {
        tpActive = kTpTaps;
    }
    const float subSkipThresh = std::max(0.005f, std::min(curSubTruePeak_, 1.0f) * 0.5f);
    if (absS > subSkipThresh) {
        tpSubActive = kTpTaps;
    }

    if (tpActive > 0 || tpSubActive > 0) {
        const float* x = hist + (histPos + 1); // contiguous oldest -> newest
        bool hasIntersampleOver = false;
        for (int phase = 0; phase < 4; ++phase) {
            const float* coef = kTruePeakFirRev[phase];
            float acc = 0.0f;
            for (int k = 0; k < kTpTaps; ++k) {
                acc += coef[k] * x[k];
            }
            float v = std::abs(acc);
            if (v > curSubTruePeak_) {
                curSubTruePeak_ = v;
            }
            if (v > maxTruePeak_) {
                maxTruePeak_ = v;
                maxTruePeakFrame_ = (frameIdx >= 8) ? (frameIdx - 8) : 0;
            }
            if (phase > 0 && v > 1.0f) {
                hasIntersampleOver = true;
            }
        }
        if (tpActive > 0 && hasIntersampleOver && absS <= 1.0f) {
            intersampleOvers_++;
        }
        if (tpActive > 0) tpActive--;
        if (tpSubActive > 0) tpSubActive--;
    }

    histPos = (histPos + 1) & (kTpTaps - 1);
}

void LoudnessAnalyzer::updateClipState(float sample, ClipChannelState& state, uint64_t frameIdx) {
    const float absS = std::abs(sample);
    const int8_t sign = (sample >= 0.0f) ? 1 : -1;

    // 1. Consecutive same-polarity ceiling runs (|x| >= 0.9999f, run >= 2 samples)
    if (absS >= kNearFsThreshold) {
        if (state.runLen > 0 && state.runSign == sign) {
            state.runLen++;
        } else {
            if (state.runLen >= 2) {
                clipEvents_++;
                if (!hasFirstClip_ || state.runStartFrame < firstClipFrame_) {
                    firstClipFrame_ = state.runStartFrame;
                    hasFirstClip_ = true;
                }
                if (state.runLen > longestClipSamples_) {
                    longestClipSamples_ = state.runLen;
                    longestClipStartFrame_ = state.runStartFrame;
                }
            }
            state.runLen = 1;
            state.runSign = sign;
            state.runStartFrame = frameIdx;
        }
    } else if (state.runLen > 0) {
        if (state.runLen >= 2) {
            clipEvents_++;
            if (!hasFirstClip_ || state.runStartFrame < firstClipFrame_) {
                firstClipFrame_ = state.runStartFrame;
                hasFirstClip_ = true;
            }
            if (state.runLen > longestClipSamples_) {
                longestClipSamples_ = state.runLen;
                longestClipStartFrame_ = state.runStartFrame;
            }
        }
        state.runLen = 0;
        state.runSign = 0;
    }

    // 2. Confirmed flat-top detection (|x| >= 0.98f, |dx| <= 0.0005f, run >= 3 samples)
    if (absS >= kFlatTopFloor) {
        const bool isFlatStep = state.hasPrev && state.flatSign == sign &&
            std::abs(sample - state.prevSample) <= kFlatTopMaxDelta;
        if (state.flatLen > 0 && isFlatStep) {
            state.flatLen++;
        } else {
            if (state.flatLen >= 3) {
                flatTopEvents_++;
                flatTopSamples_ += state.flatLen;
            }
            state.flatLen = 1;
            state.flatSign = sign;
        }
    } else if (state.flatLen > 0) {
        if (state.flatLen >= 3) {
            flatTopEvents_++;
            flatTopSamples_ += state.flatLen;
        }
        state.flatLen = 0;
        state.flatSign = 0;
    }

    state.prevSample = sample;
    state.hasPrev = true;
}

void LoudnessAnalyzer::pushFrames(const float* left, const float* right, size_t count) {
    if (!left || count == 0) return;
    const bool stereo = (channels_ >= 2 && right != nullptr);
    const uint64_t minGapFrames = static_cast<uint64_t>(std::max(1, sampleRate_ / 2)); // 0.5 s

    for (size_t i = 0; i < count; ++i) {
        const uint64_t frameIdx = totalFrames_;
        float l = left[i];
        float r = stereo ? right[i] : l;

        float absL = std::abs(l);
        float absR = std::abs(r);
        if (absL > maxSamplePeakL_) maxSamplePeakL_ = absL;
        if (stereo && absR > maxSamplePeakR_) maxSamplePeakR_ = absR;
        if (absL > maxSamplePeak_) {
            maxSamplePeak_ = absL;
            maxSamplePeakFrame_ = frameIdx;
        }
        if (stereo && absR > maxSamplePeak_) {
            maxSamplePeak_ = absR;
            maxSamplePeakFrame_ = frameIdx;
        }

        if (absL >= kNearFsThreshold) {
            clippedSamples_++;
            clippedSamplesL_++;
        }
        if (absL > 1.0f) strictOverSamples_++;
        if (stereo) {
            if (absR >= kNearFsThreshold) {
                clippedSamples_++;
                clippedSamplesR_++;
            }
            if (absR > 1.0f) strictOverSamples_++;
        }

        updateClipState(l, clipStateL_, frameIdx);
        if (stereo) {
            updateClipState(r, clipStateR_, frameIdx);
        }

        updateTruePeak(l, histL_, histPosL_, tpActiveL_, tpSubActiveL_, frameIdx);
        if (stereo) {
            updateTruePeak(r, histR_, histPosR_, tpActiveR_, tpSubActiveR_, frameIdx);
        }

        // Silence & internal gap tracking
        const float frameAbs = stereo ? std::max(absL, absR) : absL;
        if (frameAbs > kSilenceThreshold) {
            if (!seenActive_) {
                seenActive_ = true;
                firstActiveFrame_ = frameIdx;
            } else if (inSilenceRun_ && curSilenceLen_ >= minGapFrames) {
                internalGapCount_++;
                if (curSilenceLen_ > longestGapLen_) {
                    longestGapLen_ = curSilenceLen_;
                    longestGapStartFrame_ = curSilenceStartFrame_;
                }
            }
            lastActiveFrame_ = frameIdx;
            inSilenceRun_ = false;
            curSilenceLen_ = 0;
        } else if (seenActive_) {
            if (!inSilenceRun_) {
                inSilenceRun_ = true;
                curSilenceStartFrame_ = frameIdx;
                curSilenceLen_ = 1;
            } else {
                curSilenceLen_++;
            }
        }

        // DC offset & RMS accumulators
        totalSumL_ += static_cast<double>(l);
        totalSqSumL_ += static_cast<double>(l) * l;
        totalSqSum_ += static_cast<double>(l) * l;
        totalSampleCount_++;
        totalFrames_++;
        if (stereo) {
            totalSumR_ += static_cast<double>(r);
            totalSqSumR_ += static_cast<double>(r) * r;
            totalSqSum_ += static_cast<double>(r) * r;
            totalSampleCount_++;
        }

        // 4th-order Butterworth power-complementary 4-band split (24 dB/oct, |LP4|^2 + |HP4|^2 = 1)
        {
            float subL, rem1L, bassL, rem2L, midL, trebL;
            split30L_.split(l, subL, rem1L);
            split250L_.split(rem1L, bassL, rem2L);
            split4kL_.split(rem2L, midL, trebL);
            double eSub = static_cast<double>(subL) * subL;
            double eBass = static_cast<double>(bassL) * bassL;
            double eMid = static_cast<double>(midL) * midL;
            double eTreb = static_cast<double>(trebL) * trebL;
            if (stereo) {
                float subR, rem1R, bassR, rem2R, midR, trebR;
                split30R_.split(r, subR, rem1R);
                split250R_.split(rem1R, bassR, rem2R);
                split4kR_.split(rem2R, midR, trebR);
                eSub += static_cast<double>(subR) * subR;
                eBass += static_cast<double>(bassR) * bassR;
                eMid += static_cast<double>(midR) * midR;
                eTreb += static_cast<double>(trebR) * trebR;
            }
            bandSqSub_ += eSub;
            bandSqBass_ += eBass;
            bandSqMid_ += eMid;
            bandSqTreble_ += eTreb;
            curBandSqSub_ += eSub;
            curBandSqBass_ += eBass;
            curBandSqMid_ += eMid;
            curBandSqTreble_ += eTreb;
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
            subTruePeaks_.push_back(std::max(curSubTruePeak_, curSubPeak_));

            double bt = curBandSqSub_ + curBandSqBass_ + curBandSqMid_ + curBandSqTreble_;
            auto toSliceDb = [&](double v) -> float {
                if (bt <= 1e-18 || v <= 1e-18) return -120.0f;
                return static_cast<float>(std::max(-120.0, 10.0 * std::log10(v / bt)));
            };
            liveBandSlices_.push_back(toSliceDb(curBandSqSub_));
            liveBandSlices_.push_back(toSliceDb(curBandSqBass_));
            liveBandSlices_.push_back(toSliceDb(curBandSqMid_));
            liveBandSlices_.push_back(toSliceDb(curBandSqTreble_));

            curSubSamples_ = 0;
            curSubEnergyL_ = 0.0;
            curSubEnergyR_ = 0.0;
            curSubPeak_ = 0.0f;
            curSubTruePeak_ = 0.0f;
            curBandSqSub_ = 0.0;
            curBandSqBass_ = 0.0;
            curBandSqMid_ = 0.0;
            curBandSqTreble_ = 0.0;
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
    out.strictOverSamples = strictOverSamples_;
    out.intersampleOvers = intersampleOvers_;

    // Finalize trailing clip/flat-top runs on local copies so finish() remains const
    int32_t clipEvents = clipEvents_;
    int32_t longestClipSamples = longestClipSamples_;
    uint64_t longestClipStartFrame = longestClipStartFrame_;
    bool hasFirstClip = hasFirstClip_;
    uint64_t firstClipFrame = firstClipFrame_;
    int32_t flatTopEvents = flatTopEvents_;
    int32_t flatTopSamples = flatTopSamples_;
    ClipChannelState tmpL = clipStateL_;
    tmpL.finalize(clipEvents, longestClipSamples, longestClipStartFrame,
                  hasFirstClip, firstClipFrame, flatTopEvents, flatTopSamples);
    if (channels_ >= 2) {
        ClipChannelState tmpR = clipStateR_;
        tmpR.finalize(clipEvents, longestClipSamples, longestClipStartFrame,
                      hasFirstClip, firstClipFrame, flatTopEvents, flatTopSamples);
    }
    const double fs = static_cast<double>(sampleRate_);
    out.clipEvents = clipEvents;
    out.firstClipSec = hasFirstClip ? (static_cast<double>(firstClipFrame) / fs) : -1.0;
    out.longestClipSamples = longestClipSamples;
    out.longestClipSec = (longestClipSamples > 0) ? (static_cast<double>(longestClipStartFrame) / fs) : -1.0;
    out.flatTopEvents = flatTopEvents;
    out.flatTopSamples = flatTopSamples;

    if (totalSampleCount_ == 0) {
        return out;
    }

    auto toDb = [](double lin, double floorDb) -> float {
        if (lin <= 1e-12) return static_cast<float>(floorDb);
        return static_cast<float>(std::max(floorDb, 20.0 * std::log10(lin)));
    };

    out.samplePeakDbfs = toDb(maxSamplePeak_, -120.0);
    out.samplePeakSec = static_cast<double>(maxSamplePeakFrame_) / fs;
    if (maxTruePeak_ >= maxSamplePeak_) {
        out.truePeakDbtp = toDb(maxTruePeak_, -120.0);
        out.truePeakSec = static_cast<double>(maxTruePeakFrame_) / fs;
    } else {
        out.truePeakDbtp = out.samplePeakDbfs;
        out.truePeakSec = out.samplePeakSec;
    }
    double rmsLin = std::sqrt(totalSqSum_ / static_cast<double>(totalSampleCount_));
    out.rmsDbfs = toDb(rmsLin, -120.0);
    out.crestFactorDb = std::max(0.0f, out.samplePeakDbfs - out.rmsDbfs);

    // DC offset (%)
    if (totalFrames_ > 0) {
        out.ch1DcOffsetPct = static_cast<float>((totalSumL_ / static_cast<double>(totalFrames_)) * 100.0);
        if (channels_ >= 2) {
            out.ch2DcOffsetPct = static_cast<float>((totalSumR_ / static_cast<double>(totalFrames_)) * 100.0);
            out.dcOffsetPct = static_cast<float>(((totalSumL_ + totalSumR_) / static_cast<double>(totalSampleCount_)) * 100.0);
        } else {
            out.ch2DcOffsetPct = out.ch1DcOffsetPct;
            out.dcOffsetPct = out.ch1DcOffsetPct;
        }
    }

    // Silence & internal gaps
    if (seenActive_ && totalFrames_ > 0) {
        out.leadingSilenceSec = static_cast<double>(firstActiveFrame_) / fs;
        uint64_t trailingFrames = (totalFrames_ > lastActiveFrame_ + 1) ? (totalFrames_ - 1 - lastActiveFrame_) : 0;
        out.trailingSilenceSec = static_cast<double>(trailingFrames) / fs;
    } else if (totalFrames_ > 0) {
        out.leadingSilenceSec = static_cast<double>(totalFrames_) / fs;
        out.trailingSilenceSec = 0.0;
    }
    out.internalGapCount = internalGapCount_;
    out.longestGapSec = static_cast<double>(longestGapLen_) / fs;
    out.longestGapStartSec = (internalGapCount_ > 0) ? (static_cast<double>(longestGapStartFrame_) / fs) : -1.0;

    // Relative band energy share (dB, summing to 0 dB total energy)
    const double totalBandEnergy = bandSqSub_ + bandSqBass_ + bandSqMid_ + bandSqTreble_;
    auto toRelBandDb = [&](double e) -> float {
        if (totalBandEnergy <= 1e-18 || e <= 1e-18) return -120.0f;
        return static_cast<float>(std::max(-120.0, 10.0 * std::log10(e / totalBandEnergy)));
    };
    out.bandSubsonicDb = toRelBandDb(bandSqSub_);
    out.bandBassDb = toRelBandDb(bandSqBass_);
    out.bandMidDb = toRelBandDb(bandSqMid_);
    out.bandTrebleDb = toRelBandDb(bandSqTreble_);

    // Downsample 100 ms live band slices only for very long mixes (> 1200 slices = 2 min+? wait: keep up to 3600 = 6 min @ true 10 Hz!)
    {
        const size_t totalSlices = liveBandSlices_.size() / 4;
        const size_t kMaxSlices = 3600;
        if (totalSlices <= kMaxSlices) {
            out.liveBandEnergyTimeline = liveBandSlices_;
        } else {
            out.liveBandEnergyTimeline.reserve(kMaxSlices * 4);
            for (size_t i = 0; i < kMaxSlices; ++i) {
                size_t src = (i * (totalSlices - 1)) / (kMaxSlices - 1);
                for (size_t k = 0; k < 4; ++k) {
                    out.liveBandEnergyTimeline.push_back(liveBandSlices_[src * 4 + k]);
                }
            }
        }
    }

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

        float maxMom = -70.0f;
        size_t maxMomIdx = 0;
        for (size_t i = 0; i + 3 < subEnergies_.size(); ++i) {
            double z = 0.25 * (subEnergies_[i] + subEnergies_[i + 1] + subEnergies_[i + 2] + subEnergies_[i + 3]);
            double l = (z > 1e-12) ? (-0.691 + 10.0 * std::log10(z)) : -70.0;
            float lf = static_cast<float>(std::clamp(l, -70.0, 6.0));
            allMomLufs.push_back(lf);
            if (l > maxMom) {
                maxMom = static_cast<float>(l);
                maxMomIdx = i;
            }
            if (l > -70.0) {
                blockEnergy.push_back(z);
                blockLufs.push_back(l);
            }
        }
        out.maxMomentaryLufs = maxMom;
        out.maxMomentarySec = static_cast<double>(maxMomIdx) * (static_cast<double>(step100msSamples_) / fs);

        const size_t kTargetPts = 3600;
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

    // Short-term (3 s = 30 x 100 ms sub-blocks) max, LRA, PSR(t) = TP_3s(t) - LUFS_ST(t), & histogram
    if (subEnergies_.size() >= 30) {
        std::vector<double> stEnergy;
        std::vector<double> stLufs;
        std::vector<float> rawStLufs;
        std::vector<float> rawPsr;
        std::vector<float> rawTp3s;
        const size_t nWin = subEnergies_.size() - 29;
        stEnergy.reserve(nWin);
        stLufs.reserve(nWin);
        rawStLufs.reserve(nWin);
        rawPsr.reserve(nWin);
        rawTp3s.reserve(nWin);

        constexpr int kHistBins = 45; // [-45, 0) LUFS, 1 LU/bin
        std::vector<double> histCounts(kHistBins, 0.0);
        double histTotal = 0.0;

        float maxSt = -70.0f;
        size_t maxStIdx = 0;
        double minPsr = 1e9;
        size_t minPsrIdx = 0;
        bool hasPsr = false;
        double sumPsr = 0.0;
        size_t psrCount = 0;

        for (size_t i = 0; i < nWin; ++i) {
            double sum = 0.0;
            float tp3sLin = 0.0f;
            for (size_t k = 0; k < 30; ++k) {
                sum += subEnergies_[i + k];
                if (i + k < subTruePeaks_.size() && subTruePeaks_[i + k] > tp3sLin) {
                    tp3sLin = subTruePeaks_[i + k];
                }
            }
            double z = sum / 30.0;
            double l = (z > 1e-12) ? (-0.691 + 10.0 * std::log10(z)) : -120.0;
            float tp3sDb = toDb(tp3sLin, -120.0);
            rawStLufs.push_back(static_cast<float>(std::clamp(l, -70.0, 6.0)));
            rawTp3s.push_back(tp3sDb);

            if (l > maxSt) {
                maxSt = static_cast<float>(l);
                maxStIdx = i;
            }
            if (l > -70.0) {
                stEnergy.push_back(z);
                stLufs.push_back(l);
                if (l >= -45.0) {
                    int bin = std::clamp(static_cast<int>(std::floor(l + 45.0)), 0, kHistBins - 1);
                    histCounts[bin] += 1.0;
                    histTotal += 1.0;
                }
            }
            // Industry-standard PSR(3 s): TP_3s(t) - LUFS_ST(t), gated to LUFS_ST > -40 LUFS
            if (l > -40.0) {
                double psr = tp3sDb - l;
                rawPsr.push_back(static_cast<float>(std::clamp(psr, -10.0, 60.0)));
                sumPsr += psr;
                psrCount++;
                if (!hasPsr || psr < minPsr) {
                    minPsr = psr;
                    minPsrIdx = i;
                    hasPsr = true;
                }
            } else {
                rawPsr.push_back(-99.0f); // gated sentinel
            }
        }
        out.maxShortTermLufs = maxSt;
        out.maxShortTermSec = static_cast<double>(maxStIdx) * (static_cast<double>(step100msSamples_) / fs);

        if (hasPsr && psrCount > 0) {
            out.minPsrDb = static_cast<float>(minPsr);
            out.minPsrSec = static_cast<double>(minPsrIdx) * (static_cast<double>(step100msSamples_) / fs);
            out.avgPsrDb = static_cast<float>(sumPsr / static_cast<double>(psrCount));
        }

        if (histTotal > 0.0) {
            out.lufsHistogram.resize(kHistBins, 0.0f);
            for (int b = 0; b < kHistBins; ++b) {
                out.lufsHistogram[b] = static_cast<float>(histCounts[b] / histTotal);
            }
        }

        // Pack interleaved [shortTermLufs, psrDb, blockTruePeakDbtp] (up to 3600 points = 6 min @ 10 Hz)
        const size_t kMaxPts = 3600;
        const size_t outCount = std::min(kMaxPts, nWin);
        out.dynamicsTimeline.reserve(outCount * 3);
        for (size_t idx = 0; idx < outCount; ++idx) {
            size_t src = (outCount > 1) ? ((idx * (nWin - 1)) / (outCount - 1)) : 0;
            out.dynamicsTimeline.push_back(rawStLufs[src]);
            out.dynamicsTimeline.push_back(rawPsr[src]);
            out.dynamicsTimeline.push_back(rawTp3s[src]);
        }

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
        out.maxShortTermSec = 0.0;
        if (subEnergies_.size() < 4) {
            out.maxMomentaryLufs = out.integratedLufs;
            out.maxMomentarySec = 0.0;
        }
    }

    // Dynamic Range (DR) score
    out.drScore = computeDrScore(
        drRmsList_,
        drPeakList_,
        (rmsLin > 1e-9 && maxSamplePeak_ > 1e-9) ? out.crestFactorDb : 0.0f
    );

    return out;
}

std::vector<float> LoudnessAnalyzer::reconstruct4xFir(
    const std::vector<float>& padded,
    size_t padLeft,
    size_t outCount
) {
    std::vector<float> out;
    if (padded.empty() || outCount == 0 || padLeft >= padded.size()) return out;
    const size_t n = padded.size();
    out.reserve(outCount * 4);
    for (size_t k = 0; k < outCount; ++k) {
        const ptrdiff_t center = static_cast<ptrdiff_t>(padLeft + k);
        for (int phase = 0; phase < 4; ++phase) {
            const float* coef = kTruePeakFirRev[phase];
            float acc = 0.0f;
            for (int t = 0; t < kTpTaps; ++t) {
                // t=7 -> center (s[k]), t=8 -> center+1 (s[k+1])
                ptrdiff_t idx = center - 7 + t;
                float s = (idx >= 0 && idx < static_cast<ptrdiff_t>(n)) ? padded[static_cast<size_t>(idx)] : 0.0f;
                acc += coef[t] * s;
            }
            out.push_back(acc);
        }
    }
    return out;
}

} // namespace qaudio
