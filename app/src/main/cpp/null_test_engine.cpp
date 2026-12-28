#include "null_test_engine.h"

#include <algorithm>
#include <cmath>
#include <complex>
#include <cstdio>

namespace qaudio {

namespace {

constexpr double kPi = 3.14159265358979323846;

size_t nextPow2(size_t v) {
    size_t p = 1;
    while (p < v) p <<= 1;
    return p;
}

void fftInPlace(std::vector<std::complex<double>>& buf, bool inverse) {
    const size_t n = buf.size();
    for (size_t i = 1, j = 0; i < n; ++i) {
        size_t bit = n >> 1;
        for (; j & bit; bit >>= 1) {
            j ^= bit;
        }
        j ^= bit;
        if (i < j) std::swap(buf[i], buf[j]);
    }

    for (size_t len = 2; len <= n; len <<= 1) {
        double ang = (inverse ? 2.0 : -2.0) * kPi / static_cast<double>(len);
        std::complex<double> wlen(std::cos(ang), std::sin(ang));
        for (size_t i = 0; i < n; i += len) {
            std::complex<double> w(1.0, 0.0);
            for (size_t j = 0; j < len / 2; ++j) {
                std::complex<double> u = buf[i + j];
                std::complex<double> v = buf[i + j + len / 2] * w;
                buf[i + j] = u + v;
                buf[i + j + len / 2] = u - v;
                w *= wlen;
            }
        }
    }

    if (inverse) {
        double invN = 1.0 / static_cast<double>(n);
        for (auto& c : buf) c *= invN;
    }
}

double computeCorrelationAtLag(
    const std::vector<float>& a,
    const std::vector<float>& b,
    int64_t lag,
    size_t maxEvalSamples
) {
    int64_t startA = std::max<int64_t>(0, lag);
    int64_t startB = std::max<int64_t>(0, -lag);
    if (startA >= static_cast<int64_t>(a.size()) || startB >= static_cast<int64_t>(b.size())) {
        return 0.0;
    }

    size_t avail = static_cast<size_t>(std::min(
        static_cast<int64_t>(a.size()) - startA,
        static_cast<int64_t>(b.size()) - startB
    ));
    size_t count = std::min(avail, maxEvalSamples);
    if (count < 64) return 0.0;

    double dot = 0.0, sqA = 0.0, sqB = 0.0;
    const float* pa = a.data() + startA;
    const float* pb = b.data() + startB;
    for (size_t i = 0; i < count; ++i) {
        double va = pa[i];
        double vb = pb[i];
        dot += va * vb;
        sqA += va * va;
        sqB += vb * vb;
    }
    double denom = std::sqrt(sqA * sqB);
    return (denom > 1e-12) ? (dot / denom) : 0.0;
}

float evalCubic(float y0, float y1, float y2, float y3, float t) {
    float a0 = -0.5f * y0 + 1.5f * y1 - 1.5f * y2 + 0.5f * y3;
    float a1 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
    float a2 = -0.5f * y0 + 0.5f * y2;
    float a3 = y1;
    return ((a0 * t + a1) * t + a2) * t + a3;
}

double computeFractionalCorrelation(
    const std::vector<float>& a,
    const std::vector<float>& b,
    int64_t intLag,
    float frac,
    size_t maxEvalSamples
) {
    int64_t startA = std::max<int64_t>(0, intLag) + 2;
    int64_t startB = std::max<int64_t>(0, -intLag) + 2;
    if (startA >= static_cast<int64_t>(a.size()) || startB + 2 >= static_cast<int64_t>(b.size())) {
        return 0.0;
    }
    size_t avail = static_cast<size_t>(std::min(
        static_cast<int64_t>(a.size()) - startA,
        static_cast<int64_t>(b.size()) - startB - 2
    ));
    size_t count = std::min(avail, maxEvalSamples);
    if (count < 64) return 0.0;

    double dot = 0.0, sqA = 0.0, sqB = 0.0;
    const float* pa = a.data() + startA;
    const float* pb = b.data() + startB;
    for (size_t i = 0; i < count; ++i) {
        double va = pa[i];
        double vb = (frac >= 0.0f)
            ? evalCubic(pb[i - 1], pb[i], pb[i + 1], pb[i + 2], frac)
            : evalCubic(pb[i - 2], pb[i - 1], pb[i], pb[i + 1], 1.0f + frac);
        dot += va * vb;
        sqA += va * va;
        sqB += vb * vb;
    }
    double denom = std::sqrt(sqA * sqB);
    return (denom > 1e-12) ? (dot / denom) : 0.0;
}

} // namespace

AlignmentResult NullTestEngine::findBestAlignment(
    const std::vector<float>& leadA,
    const std::vector<float>& leadB,
    int32_t sampleRate
) {
    AlignmentResult best;
    if (leadA.empty() || leadB.empty() || sampleRate <= 0) {
        return best;
    }

    // Coarse FFT cross-correlation downsampled near ~4 kHz over up to 30 s
    const size_t coarseStep = static_cast<size_t>(std::max(1, sampleRate / 4000));
    const size_t nCoarseA = leadA.size() / coarseStep;
    const size_t nCoarseB = leadB.size() / coarseStep;
    if (nCoarseA < 32 || nCoarseB < 32) {
        double corr = computeCorrelationAtLag(leadA, leadB, 0, leadA.size());
        best.isPolarityInverted = (corr < 0.0);
        best.correlation = static_cast<float>(std::abs(corr));
        return best;
    }

    std::vector<double> cA(nCoarseA, 0.0);
    std::vector<double> cB(nCoarseB, 0.0);
    for (size_t i = 0; i < nCoarseA; ++i) {
        double sum = 0.0;
        for (size_t k = 0; k < coarseStep; ++k) sum += leadA[i * coarseStep + k];
        cA[i] = sum / static_cast<double>(coarseStep);
    }
    for (size_t i = 0; i < nCoarseB; ++i) {
        double sum = 0.0;
        for (size_t k = 0; k < coarseStep; ++k) sum += leadB[i * coarseStep + k];
        cB[i] = sum / static_cast<double>(coarseStep);
    }

    const size_t fftN = nextPow2(nCoarseA + nCoarseB);
    std::vector<std::complex<double>> fa(fftN, {0.0, 0.0});
    std::vector<std::complex<double>> fb(fftN, {0.0, 0.0});
    for (size_t i = 0; i < nCoarseA; ++i) fa[i] = {cA[i], 0.0};
    for (size_t i = 0; i < nCoarseB; ++i) fb[i] = {cB[i], 0.0};

    fftInPlace(fa, false);
    fftInPlace(fb, false);
    for (size_t i = 0; i < fftN; ++i) {
        fa[i] *= std::conj(fb[i]);
    }
    fftInPlace(fa, true);

    // Search lags within +-12 seconds (or max half track)
    int64_t maxCoarseLag = static_cast<int64_t>(
        std::min<size_t>(std::min(nCoarseA, nCoarseB) / 2, static_cast<size_t>(12) * (sampleRate / coarseStep))
    );

    struct PeakCand {
        int64_t coarseLag = 0;
        double score = 0.0;
    };
    PeakCand topCands[3];

    for (int64_t k = -maxCoarseLag; k <= maxCoarseLag; ++k) {
        size_t idx = (k >= 0) ? static_cast<size_t>(k) : (fftN + static_cast<size_t>(k));
        double val = std::abs(fa[idx].real());
        if (val > topCands[0].score) {
            topCands[2] = topCands[1];
            topCands[1] = topCands[0];
            topCands[0] = {k, val};
        } else if (val > topCands[1].score) {
            topCands[2] = topCands[1];
            topCands[1] = {k, val};
        } else if (val > topCands[2].score) {
            topCands[2] = {k, val};
        }
    }

    // Refine at full sample rate around candidate peaks (plus lag 0)
    const int64_t refineRadius = static_cast<int64_t>(coarseStep * 2 + 64);
    const size_t maxEvalSamples = static_cast<size_t>(sampleRate) * 6;

    double bestAbsCorr = -1.0;
    double bestSignedCorr = 0.0;
    int64_t bestLag = 0;

    auto evalWindow = [&](int64_t centerLag) {
        for (int64_t lag = centerLag - refineRadius; lag <= centerLag + refineRadius; ++lag) {
            double r = computeCorrelationAtLag(leadA, leadB, lag, maxEvalSamples);
            double ar = std::abs(r);
            if (ar > bestAbsCorr) {
                bestAbsCorr = ar;
                bestSignedCorr = r;
                bestLag = lag;
            }
        }
    };

    evalWindow(0);
    for (const auto& cand : topCands) {
        if (cand.score > 0.0) {
            evalWindow(cand.coarseLag * static_cast<int64_t>(coarseStep));
        }
    }

    best.lagSamples = bestLag;
    best.isPolarityInverted = (bestSignedCorr < -0.15);
    best.correlation = static_cast<float>(std::clamp(bestAbsCorr, 0.0, 1.0));

    // Sub-sample fractional search (-0.5 .. +0.5 in 0.125 steps) if integer match isn't already near-exact
    if (bestAbsCorr < 0.99999 && bestAbsCorr > 0.5) {
        float bestFrac = 0.0f;
        double bestFracAbs = bestAbsCorr;
        double bestFracSigned = bestSignedCorr;
        for (int step = -4; step <= 4; ++step) {
            if (step == 0) continue;
            float frac = step * 0.125f;
            double r = computeFractionalCorrelation(leadA, leadB, bestLag, frac, maxEvalSamples);
            if (std::abs(r) > bestFracAbs + 1e-5) {
                bestFracAbs = std::abs(r);
                bestFracSigned = r;
                bestFrac = frac;
            }
        }
        if (bestFrac != 0.0f) {
            best.fractionalShiftSamples = bestFrac;
            best.isPolarityInverted = (bestFracSigned < -0.15);
            best.correlation = static_cast<float>(std::clamp(bestFracAbs, 0.0, 1.0));
        }
    }

    // Estimate gain difference on aligned segment
    int64_t sA = std::max<int64_t>(0, bestLag);
    int64_t sB = std::max<int64_t>(0, -bestLag);
    size_t avail = static_cast<size_t>(std::min(
        static_cast<int64_t>(leadA.size()) - sA,
        static_cast<int64_t>(leadB.size()) - sB
    ));
    size_t nGain = std::min(avail, maxEvalSamples);
    if (nGain > 0) {
        double sqA = 0.0, sqB = 0.0;
        for (size_t i = 0; i < nGain; ++i) {
            double va = leadA[sA + i];
            double vb = leadB[sB + i];
            sqA += va * va;
            sqB += vb * vb;
        }
        double rmsA = std::sqrt(sqA / static_cast<double>(nGain));
        double rmsB = std::sqrt(sqB / static_cast<double>(nGain));
        if (rmsA > 1e-9 && rmsB > 1e-9) {
            best.gainDiffDb = static_cast<float>(20.0 * std::log10(rmsB / rmsA));
            if (std::abs(best.gainDiffDb) >= 0.002f && std::abs(best.gainDiffDb) <= 6.0f && best.correlation >= 0.80f) {
                best.applyGainMatch = true;
                best.gainMatchRatio = static_cast<float>(rmsA / rmsB);
            }
        }
    }

    return best;
}

NullTestSession::~NullTestSession() {
    if (diffFileA_) {
        std::fclose(diffFileA_);
        diffFileA_ = nullptr;
    }
    if (diffFileB_) {
        std::fclose(diffFileB_);
        diffFileB_ = nullptr;
    }
}

void NullTestSession::begin(
    int32_t sampleRate,
    double estimatedOverlapSeconds,
    int32_t fftSize,
    WindowType windowType,
    const AlignmentResult& alignment,
    const std::string& diffFloatPath
) {
    if (diffFileA_) {
        std::fclose(diffFileA_);
        diffFileA_ = nullptr;
    }
    if (diffFileB_) {
        std::fclose(diffFileB_);
        diffFileB_ = nullptr;
    }
    if (!diffFloatPath.empty()) {
        std::string pathA = diffFloatPath + ".a";
        std::string pathB = diffFloatPath + ".b";
        diffFileA_ = std::fopen(pathA.c_str(), "wb");
        diffFileB_ = std::fopen(pathB.c_str(), "wb");
    }
    sampleRate_ = std::max(8000, sampleRate);
    alignment_ = alignment;
    fft_ = FftEngine(fftSize, windowType);
    fft_.beginStream(sampleRate_, estimatedOverlapSeconds, 1080, 1440);

    overlapSamples_ = 0;
    sumSqA_ = 0.0;
    sumSqB_ = 0.0;
    dotAB_ = 0.0;
    resSqSum_ = 0.0;
    resMaxPeak_ = 0.0f;
    fracWarmup_ = 0;
    for (int i = 0; i < 4; ++i) bPrevHist_[i] = 0.0f;
    aPrevHist_[0] = 0.0f;
    aPrevHist_[1] = 0.0f;

    timelineBucketSamples_ = std::max<size_t>(1, static_cast<size_t>(sampleRate_ / 2));
    curBucketSamples_ = 0;
    curBucketRefSq_ = 0.0;
    curBucketResSq_ = 0.0;
    timeline_.clear();
}

void NullTestSession::pushAlignedSamples(const float* a, const float* b, size_t count) {
    if (!a || !b || count == 0) return;
    diffScratch_.resize(count);
    const bool writePair = (diffFileA_ != nullptr && diffFileB_ != nullptr);
    if (writePair) {
        alignedAScratch_.resize(count);
        alignedBScratch_.resize(count);
    }
    const float polScale = (alignment_.isPolarityInverted ? -1.0f : 1.0f) *
        (alignment_.applyGainMatch ? alignment_.gainMatchRatio : 1.0f);
    const bool useFrac = std::abs(alignment_.fractionalShiftSamples) > 1e-4f;
    const float frac = alignment_.fractionalShiftSamples;

    for (size_t i = 0; i < count; ++i) {
        float rawA = a[i];
        float rawB = b[i];
        float sa = rawA;
        float sbInterp = rawB;
        if (useFrac) {
            bPrevHist_[0] = bPrevHist_[1];
            bPrevHist_[1] = bPrevHist_[2];
            bPrevHist_[2] = bPrevHist_[3];
            bPrevHist_[3] = rawB;
            float a2 = aPrevHist_[0];
            float a1 = aPrevHist_[1];
            aPrevHist_[0] = aPrevHist_[1];
            aPrevHist_[1] = rawA;
            if (fracWarmup_ < 3) {
                fracWarmup_++;
                sa = rawA;
                sbInterp = rawB;
            } else if (frac >= 0.0f) {
                sa = a2;
                sbInterp = evalCubic(bPrevHist_[0], bPrevHist_[1], bPrevHist_[2], bPrevHist_[3], frac);
            } else {
                sa = a1;
                sbInterp = evalCubic(bPrevHist_[0], bPrevHist_[1], bPrevHist_[2], bPrevHist_[3], 1.0f + frac);
            }
        }
        if (writePair) {
            alignedAScratch_[i] = sa;
            alignedBScratch_[i] = sbInterp;
        }
        float sb = sbInterp * polScale;
        float d = sa - sb;
        diffScratch_[i] = d;

        float ad = std::abs(d);
        if (ad > resMaxPeak_) resMaxPeak_ = ad;

        double sqA = static_cast<double>(sa) * sa;
        double sqD = static_cast<double>(d) * d;
        sumSqA_ += sqA;
        sumSqB_ += static_cast<double>(sb) * sb;
        dotAB_ += static_cast<double>(sa) * sb;
        resSqSum_ += sqD;

        curBucketRefSq_ += sqA;
        curBucketResSq_ += sqD;
        curBucketSamples_++;
        overlapSamples_++;

        if (curBucketSamples_ >= timelineBucketSamples_) {
            double refRms = std::sqrt(curBucketRefSq_ / static_cast<double>(curBucketSamples_));
            double resRms = std::sqrt(curBucketResSq_ / static_cast<double>(curBucketSamples_));
            float relDb = -120.0f;
            if (refRms > 1e-7) {
                double ratio = resRms / refRms;
                relDb = (ratio > 1e-6) ? static_cast<float>(std::clamp(20.0 * std::log10(ratio), -120.0, 0.0)) : -120.0f;
            }
            double tSec = static_cast<double>(overlapSamples_ - curBucketSamples_ / 2) / sampleRate_;
            timeline_.push_back({tSec, relDb});
            curBucketSamples_ = 0;
            curBucketRefSq_ = 0.0;
            curBucketResSq_ = 0.0;
        }
    }

    if (writePair) {
        std::fwrite(alignedAScratch_.data(), sizeof(float), count, diffFileA_);
        std::fwrite(alignedBScratch_.data(), sizeof(float), count, diffFileB_);
    }
    fft_.pushStreamSamples(diffScratch_.data(), count);
}

NullTestReport NullTestSession::finish() {
    if (diffFileA_) {
        std::fclose(diffFileA_);
        diffFileA_ = nullptr;
    }
    if (diffFileB_) {
        std::fclose(diffFileB_);
        diffFileB_ = nullptr;
    }
    NullTestReport out;
    out.targetSampleRate = sampleRate_;
    out.offsetSamples = alignment_.lagSamples;
    out.fractionalOffsetSamples = alignment_.fractionalShiftSamples;
    double totalShift = static_cast<double>(alignment_.lagSamples) + alignment_.fractionalShiftSamples;
    out.offsetMs = (sampleRate_ > 0)
        ? (totalShift * 1000.0 / static_cast<double>(sampleRate_))
        : 0.0;
    out.isPolarityInverted = alignment_.isPolarityInverted;
    out.isGainMatched = alignment_.applyGainMatch;
    out.gainDiffDb = alignment_.gainDiffDb;

    if (curBucketSamples_ > static_cast<size_t>(std::max(1, sampleRate_ / 8))) {
        double refRms = std::sqrt(curBucketRefSq_ / static_cast<double>(curBucketSamples_));
        double resRms = std::sqrt(curBucketResSq_ / static_cast<double>(curBucketSamples_));
        float relDb = -120.0f;
        if (refRms > 1e-7) {
            double ratio = resRms / refRms;
            relDb = (ratio > 1e-6) ? static_cast<float>(std::clamp(20.0 * std::log10(ratio), -120.0, 0.0)) : -120.0f;
        }
        double tSec = static_cast<double>(overlapSamples_ - curBucketSamples_ / 2) / sampleRate_;
        timeline_.push_back({tSec, relDb});
    }

    if (overlapSamples_ == 0) {
        out.verdict = NullTestVerdict::INCONCLUSIVE;
        out.explanation = "No overlapping audio samples remained after alignment.";
        return out;
    }

    out.overlapDurationSeconds = static_cast<double>(overlapSamples_) / static_cast<double>(sampleRate_);

    // Peak timeline spike + downsample to <= 120 points via max-pooling so spikes stay sharp
    float maxRel = -120.0f;
    double maxTime = 0.0;
    for (const auto& pt : timeline_) {
        if (pt.relDb > maxRel) {
            maxRel = pt.relDb;
            maxTime = pt.timeSec;
        }
    }
    out.maxDiffRelDb = maxRel;
    out.maxDiffTimeSeconds = maxTime;

    const size_t targetPts = 120;
    if (timeline_.size() <= targetPts) {
        out.diffTimelineDb.reserve(timeline_.size());
        for (const auto& pt : timeline_) out.diffTimelineDb.push_back(pt.relDb);
    } else {
        out.diffTimelineDb.reserve(targetPts);
        for (size_t i = 0; i < targetPts; ++i) {
            size_t b0 = (i * timeline_.size()) / targetPts;
            size_t b1 = std::min(timeline_.size(), ((i + 1) * timeline_.size()) / targetPts);
            float peakVal = -120.0f;
            for (size_t k = b0; k < b1; ++k) {
                if (timeline_[k].relDb > peakVal) peakVal = timeline_[k].relDb;
            }
            out.diffTimelineDb.push_back(peakVal);
        }
    }

    auto toDb = [](double lin) -> float {
        if (lin <= 1e-12) return -120.0f;
        return static_cast<float>(std::max(-120.0, 20.0 * std::log10(lin)));
    };

    double rmsA = std::sqrt(sumSqA_ / static_cast<double>(overlapSamples_));
    double rmsRes = std::sqrt(resSqSum_ / static_cast<double>(overlapSamples_));
    double denom = std::sqrt(sumSqA_ * sumSqB_);
    out.correlation = (denom > 1e-12)
        ? static_cast<float>(std::clamp(dotAB_ / denom, -1.0, 1.0))
        : alignment_.correlation;

    out.refRmsDbfs = toDb(rmsA);
    out.residualRmsDbfs = toDb(rmsRes);
    out.residualPeakDbfs = toDb(resMaxPeak_);
    out.nullDepthDb = out.residualRmsDbfs - out.refRmsDbfs;
    out.diffSpectrogram = fft_.finishStream();

    if (out.residualPeakDbfs <= -108.0f || out.nullDepthDb <= -95.0f) {
        out.verdict = NullTestVerdict::BIT_IDENTICAL;
        out.explanation = "Signal cancels down to the noise floor — effectively identical audio.";
    } else if (out.nullDepthDb <= -55.0f && out.correlation >= 0.999f) {
        out.verdict = NullTestVerdict::NEAR_IDENTICAL;
        out.explanation = "Near-identical signal; residual is ultra-low-level dither, rounding, or ultrasonic variance.";
    } else if (out.nullDepthDb <= -22.0f && out.correlation >= 0.95f) {
        out.verdict = NullTestVerdict::LOSSY_ARTIFACTS;
        out.explanation = "High waveform correlation with structured residual — typical of lossy compression, cutoff, or subtle EQ.";
    } else if (std::abs(out.correlation) < 0.10f && std::abs(alignment_.correlation) < 0.12f && out.nullDepthDb > -6.0f) {
        out.verdict = NullTestVerdict::UNRELATED_AUDIO;
        out.explanation = "Waveforms are uncorrelated across the alignment search window — these appear to be two completely different tracks or recordings.";
    } else {
        out.verdict = NullTestVerdict::DIFFERENT_MASTER;
        out.explanation = "Large residual energy — different master, level/timing drift, or distinct mix processing.";
    }

    return out;
}

NullTestReport NullTestEngine::compareBuffers(
    const std::vector<float>& bufA,
    const std::vector<float>& bufB,
    int32_t sampleRate,
    int32_t fftSize,
    WindowType windowType
) {
    size_t leadCap = std::min(bufA.size(), static_cast<size_t>(sampleRate) * 30);
    size_t leadCapB = std::min(bufB.size(), static_cast<size_t>(sampleRate) * 30);
    std::vector<float> leadA(bufA.begin(), bufA.begin() + leadCap);
    std::vector<float> leadB(bufB.begin(), bufB.begin() + leadCapB);

    AlignmentResult align = findBestAlignment(leadA, leadB, sampleRate);
    int64_t skipA = std::max<int64_t>(0, align.lagSamples);
    int64_t skipB = std::max<int64_t>(0, -align.lagSamples);
    if (skipA >= static_cast<int64_t>(bufA.size()) || skipB >= static_cast<int64_t>(bufB.size())) {
        NullTestReport empty;
        empty.explanation = "Buffers do not overlap after alignment.";
        return empty;
    }

    size_t overlap = static_cast<size_t>(std::min(
        static_cast<int64_t>(bufA.size()) - skipA,
        static_cast<int64_t>(bufB.size()) - skipB
    ));

    NullTestSession session;
    session.begin(
        sampleRate,
        static_cast<double>(overlap) / static_cast<double>(sampleRate),
        fftSize,
        windowType,
        align
    );
    session.pushAlignedSamples(bufA.data() + skipA, bufB.data() + skipB, overlap);
    return session.finish();
}

} // namespace qaudio
