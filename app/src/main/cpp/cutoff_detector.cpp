#include "cutoff_detector.h"

#include <algorithm>
#include <cmath>
#include <iomanip>
#include <sstream>

namespace qaudio {

namespace {

std::string fmt1(float v) {
    std::ostringstream s;
    s << std::fixed << std::setprecision(1) << v;
    return s.str();
}

float bandPeakDb(const std::vector<float>& specDb, float nyquistHz, float fLow, float fHigh) {
    if (specDb.empty() || nyquistHz <= 0.0f) return -120.0f;
    const int32_t numBins = static_cast<int32_t>(specDb.size());
    int32_t b0 = std::clamp(static_cast<int32_t>((fLow / nyquistHz) * (numBins - 1)), 0, numBins - 1);
    int32_t b1 = std::clamp(static_cast<int32_t>((fHigh / nyquistHz) * (numBins - 1)), 0, numBins - 1);
    float peak = -120.0f;
    for (int32_t b = b0; b <= b1; ++b) {
        if (specDb[b] > peak) peak = specDb[b];
    }
    return peak;
}

float bandMeanDb(const std::vector<float>& specDb, float nyquistHz, float fLow, float fHigh) {
    if (specDb.empty() || nyquistHz <= 0.0f) return -120.0f;
    const int32_t numBins = static_cast<int32_t>(specDb.size());
    int32_t b0 = std::clamp(static_cast<int32_t>((fLow / nyquistHz) * (numBins - 1)), 0, numBins - 1);
    int32_t b1 = std::clamp(static_cast<int32_t>((fHigh / nyquistHz) * (numBins - 1)), 0, numBins - 1);
    if (b1 < b0) return -120.0f;
    double sum = 0.0;
    for (int32_t b = b0; b <= b1; ++b) {
        sum += specDb[b];
    }
    return static_cast<float>(sum / (b1 - b0 + 1));
}

} // namespace

CutoffAnalysis CutoffDetector::analyze(
    const SpectrogramData& spec,
    int32_t sampleRate,
    bool isLosslessCodec
) const {
    CutoffAnalysis out;
    if (spec.peakSpectrumDb.empty() || sampleRate <= 0) {
        out.verdict = ForensicVerdict::INCONCLUSIVE;
        out.explanation = "Insufficient audio frames for spectral analysis.";
        out.confidenceDetails =
            "Heuristic Rule\t0% (Inconclusive)\tInsufficient FFT spectral bins to evaluate cutoff.\n";
        return out;
    }

    const float nyquist = static_cast<float>(sampleRate) * 0.5f;
    const auto& peak = spec.peakSpectrumDb;
    const float refDb = bandPeakDb(peak, nyquist, 1000.0f, 10000.0f);
    const float highMidRefDb = bandMeanDb(peak, nyquist, 8000.0f, 12000.0f);

    if (refDb < -70.0f) {
        out.verdict = ForensicVerdict::INCONCLUSIVE;
        out.explanation = "Track is near-silent; cannot reliably detect spectral cutoff.";
        out.confidenceDetails =
            "1–10 kHz Ref Peak\t" + fmt1(refDb) + " dBFS\tBelow -70 dBFS silence floor; cutoff gate disabled.\n"
            "Heuristic Rule\t0% (Inconclusive)\tNear-silent track cannot establish reliable spectral bandwidth.\n";
        return out;
    }

    // Compare against both global peak and upper-mid air band (8-12 kHz) so loud -6 LUFS masters
    // with natural HF slope aren't truncated mid-slope before their true brickwall floor drop.
    const float stepHz = 250.0f;
    const float thresholdDb = std::clamp(
        std::min(refDb - 68.0f, highMidRefDb - 45.0f),
        -96.0f,
        -84.0f
    );
    float detectedCutoff = nyquist;

    for (float f = nyquist * 0.98f; f >= 10000.0f; f -= stepHz) {
        float localMean = bandMeanDb(peak, nyquist, std::max(0.0f, f - 500.0f), f);
        if (localMean > thresholdDb) {
            detectedCutoff = f;
            break;
        }
        detectedCutoff = f;
    }

    // Dual-curve spike suppression: rare broadband clicks/clipping transients can keep
    // peakSpectrumDb above threshold even after meanSpectrumDb drops off a brickwall cliff
    // (e.g. a 16 kHz MP3 with clipping spikes re-encoded into FLAC).
    bool spikeSuppressed = false;
    bool shelfDropped = false;
    float shelfDropDb = 0.0f;
    float rawPeakCeilingHz = detectedCutoff;
    float meanPreDb = -120.0f;
    float meanPostDb = -120.0f;
    if (!spec.meanSpectrumDb.empty()) {
        const auto& meanSpec = spec.meanSpectrumDb;
        constexpr float kMeanFloorDb = -108.0f;
        float meanCutoff = 10000.0f;
        for (float f = nyquist * 0.98f; f >= 10000.0f; f -= stepHz) {
            float localMean = bandMeanDb(meanSpec, nyquist, std::max(0.0f, f - 500.0f), f);
            if (localMean > kMeanFloorDb) {
                meanCutoff = f;
                break;
            }
        }
        if ((detectedCutoff - meanCutoff) >= 1500.0f &&
            (meanCutoff + 500.0f) < nyquist * 0.98f) {
            const float preLow = std::max(10000.0f, meanCutoff - 1500.0f);
            const float postLow = meanCutoff + 500.0f;
            const float postHigh = std::min(nyquist * 0.98f, meanCutoff + 3500.0f);
            meanPreDb = bandMeanDb(meanSpec, nyquist, preLow, meanCutoff);
            meanPostDb = bandMeanDb(meanSpec, nyquist, postLow, postHigh);
            if (meanPostDb <= -110.0f && (meanPreDb - meanPostDb) >= 28.0f) {
                detectedCutoff = meanCutoff;
                spikeSuppressed = true;
            }
        }

        // Sharp HF Shelf-Drop Detector (Part A: log-dB time-column mean).
        // Linear magnitude averaging hides sparse burst artifacts (e.g. 30% bursts at -60 dB +
        // 70% silence at -120 dB looks like -70.5 dB linear, vs -102 dB in log-dB!).
        // Prefer FftEngine's streaming logMeanSpectrumDb (computed identically in BOTH full and
        // summaryOnly Folder Audit scans!); fall back to magnitudesDb for synthetic unit tests.
        const bool hasLogMean = spec.logMeanSpectrumDb.size() >= 64;
        const bool hasMatrix = spec.timeColumns >= 8 && spec.freqBins >= 64 &&
            spec.magnitudesDb.size() >= static_cast<size_t>(spec.timeColumns) * spec.freqBins;
        if (!spikeSuppressed && nyquist >= 20000.0f && detectedCutoff >= 17500.0f &&
            (hasLogMean || hasMatrix)) {
            std::vector<float> fallbackColMean;
            const std::vector<float>& colMeanDb = hasLogMean ? spec.logMeanSpectrumDb : fallbackColMean;
            if (!hasLogMean) {
                const int32_t cols = spec.timeColumns;
                const int32_t bins = spec.freqBins;
                fallbackColMean.assign(bins, -120.0f);
                const int32_t bStart = std::clamp(
                    static_cast<int32_t>((10500.0f / nyquist) * (bins - 1)),
                    0,
                    bins - 1
                );
                for (int32_t b = bStart; b < bins; ++b) {
                    double sum = 0.0;
                    for (int32_t c = 0; c < cols; ++c) {
                        sum += static_cast<double>(spec.magnitudesDb[static_cast<size_t>(c) * bins + b]);
                    }
                    fallbackColMean[b] = static_cast<float>(sum / cols);
                }
            }

            float bestFreq = 0.0f;
            float bestDrop = 0.0f;
            float bestBelow = -120.0f;
            float bestAbove = -120.0f;
            const float scanMax = std::min(22000.0f, nyquist - 1000.0f);
            for (float f = 13000.0f; f <= scanMax; f += stepHz) {
                const float below = bandMeanDb(colMeanDb, nyquist, f - 800.0f, f - 150.0f);
                const float above = bandMeanDb(colMeanDb, nyquist, f + 150.0f, f + 800.0f);
                const float prevBand = bandMeanDb(colMeanDb, nyquist, f - 1650.0f, f - 950.0f);
                const float drop = below - above;
                const float prevSlope = std::max(0.0f, prevBand - below);
                if (below >= -92.0f &&
                    drop >= 10.5f && drop >= (prevSlope * 2.2f + 4.0f) &&
                    (detectedCutoff - f) >= 1000.0f) {
                    if (drop > bestDrop) {
                        bestDrop = drop;
                        bestFreq = f;
                        bestBelow = below;
                        bestAbove = above;
                    }
                }
            }
            // Only snap onto genuine lossy shelves (<= 19.5 kHz); leave CD anti-alias cliffs (> 19.5 kHz) untouched
            if (bestFreq > 0.0f && bestFreq <= 19500.0f) {
                detectedCutoff = bestFreq;
                shelfDropped = true;
                shelfDropDb = bestDrop;
                meanPreDb = bestBelow;
                meanPostDb = bestAbove;
            }
        }

        // Sharp HF Shelf-Drop Detector (Part B: fallback on meanSpectrumDb for summaryOnly scans
        // where the spectrogram matrix is omitted).
        if (!spikeSuppressed && !shelfDropped && nyquist >= 20000.0f && detectedCutoff >= 17500.0f) {
            float bestFreq = 0.0f;
            float bestDrop = 0.0f;
            float bestBelow = -120.0f;
            float bestAbove = -120.0f;
            const float scanMax = std::min(22000.0f, nyquist - 2000.0f);
            for (float f = 13000.0f; f <= scanMax; f += stepHz) {
                const float below = bandMeanDb(meanSpec, nyquist, f - 1250.0f, f - 250.0f);
                const float above = bandMeanDb(meanSpec, nyquist, f + 250.0f, f + 2000.0f);
                const float prevBand = bandMeanDb(meanSpec, nyquist, f - 2750.0f, f - 1500.0f);
                const float drop = below - above;
                const float prevSlope = std::max(0.0f, prevBand - below);
                if (below >= -92.0f && above <= -74.0f &&
                    drop >= 11.0f && drop >= (prevSlope * 2.0f + 4.0f) &&
                    (detectedCutoff - f) >= 1000.0f) {
                    if (drop > bestDrop) {
                        bestDrop = drop;
                        bestFreq = f;
                        bestBelow = below;
                        bestAbove = above;
                    }
                }
            }
            if (bestFreq > 0.0f && bestFreq <= 19500.0f) {
                detectedCutoff = bestFreq;
                shelfDropped = true;
                shelfDropDb = bestDrop;
                meanPreDb = bestBelow;
                meanPostDb = bestAbove;
            }
        }
    }

    out.detectedCutoffHz = detectedCutoff;
    const bool hasUltrasonicRange = (nyquist > 26000.0f);
    if (hasUltrasonicRange) {
        out.ultrasonicEnergyDb = bandMeanDb(peak, nyquist, 26000.0f, nyquist * 0.92f);
    } else {
        out.ultrasonicEnergyDb = bandMeanDb(peak, nyquist, nyquist * 0.85f, nyquist * 0.98f);
    }

    std::ostringstream det;
    det << "1–10 kHz Ref Peak\t" << fmt1(refDb) << " dBFS\tMid-band reference peak anchors the dynamic ceiling.\n"
        << "8–12 kHz Ref Mean\t" << fmt1(highMidRefDb) << " dBFS\tUpper-mid air anchor avoids false cutoffs on sloped masters.\n"
        << "Adaptive Cutoff Floor\t" << fmt1(thresholdDb) << " dBFS\tclamp(min(Ref-68, Air-45), -96..-84 dBFS) brickwall threshold.\n"
        << "Detected Ceiling\t" << fmt1(detectedCutoff / 1000.0f) << " kHz / " << fmt1(nyquist / 1000.0f)
        << " kHz\tHighest active band above cutoff floor.\n";
    if (spikeSuppressed) {
        det << "Spike Suppression\t" << fmt1(meanPreDb) << " → " << fmt1(meanPostDb)
            << " dBFS\tMean spectrum collapsed ≥28 dB below -110 dBFS; upper peak spikes ignored.\n";
    }
    if (shelfDropped) {
        det << "HF Shelf Drop\t-" << fmt1(shelfDropDb) << " dB @ " << fmt1(detectedCutoff / 1000.0f)
            << " kHz\tMean dropped " << fmt1(meanPreDb) << " → " << fmt1(meanPostDb)
            << " dBFS (sparse bursts up to " << fmt1(rawPeakCeilingHz / 1000.0f) << " kHz).\n";
    }
    det << (hasUltrasonicRange ? "Ultrasonic (>26 kHz)" : "Top-Octave (85–98% Nyq)")
        << "\t" << fmt1(out.ultrasonicEnergyDb) << " dBFS\tMean upper-spectrum energy level.\n"
        << "Codec Check\t" << (isLosslessCodec ? "Lossless" : "Lossy")
        << "\tContainer codec classification (" << fmt1(sampleRate / 1000.0f) << " kHz container).\n";

    if (!isLosslessCodec) {
        out.verdict = ForensicVerdict::LOSSY_TRANSCODE;
        out.confidence = 0.98f;
        std::ostringstream ss;
        if (shelfDropped) {
            ss << "Lossy codec detected; sharp " << fmt1(detectedCutoff / 1000.0f)
               << " kHz shelf drop (sparse bursts to " << fmt1(rawPeakCeilingHz / 1000.0f) << " kHz).";
        } else {
            ss << "Lossy codec detected; spectral ceiling at "
               << fmt1(detectedCutoff / 1000.0f) << " kHz.";
        }
        out.explanation = ss.str();
        det << "Heuristic Rule\t98% weight\tLossy codec detected directly in container stream header.\n";
        out.confidenceDetails = det.str();
        return out;
    }

    // Lossless container: check for hidden lossy transcode or CD upsample
    if (detectedCutoff < 20500.0f) {
        out.verdict = ForensicVerdict::LOSSY_TRANSCODE;
        out.confidence = (detectedCutoff < 18500.0f) ? 0.95f : 0.85f;
        std::ostringstream ss;
        ss << "Sharp spectral cutoff at "
           << fmt1(detectedCutoff / 1000.0f)
           << " kHz inside a lossless container (typical MP3/AAC transcode).";
        out.explanation = ss.str();
        if (detectedCutoff < 18500.0f) {
            det << "Heuristic Rule\t95% weight\tCutoff below 18.5 kHz strongly matches lossy low-pass filtering.\n";
        } else {
            det << "Heuristic Rule\t85% weight\tCeiling between 18.5–20.5 kHz suggests lossy transcode or soft filter.\n";
        }
    } else if (sampleRate > 48000 && detectedCutoff <= 24500.0f) {
        out.verdict = ForensicVerdict::UPSAMPLED_CD;
        out.confidence = 0.88f;
        std::ostringstream ss;
        ss << "No significant ultrasonic content above "
           << fmt1(detectedCutoff / 1000.0f)
           << " kHz in a " << fmt1(sampleRate / 1000.0f) << " kHz container (likely upsampled CD/48k master).";
        out.explanation = ss.str();
        det << "Heuristic Rule\t88% weight\tContainer >48 kHz lacks energy above 24.5 kHz (typical 44.1/48k upsample).\n";
    } else if (sampleRate > 48000) {
        // Check for a CD-Nyquist V-notch (~21.5-23.6 kHz) followed by an ultrasonic rebound
        // (characteristic of upsampling aliasing / HF replication rather than native hi-res).
        const auto& meanCurve = (!spec.meanSpectrumDb.empty()) ? spec.meanSpectrumDb : peak;
        const float preBandDb = bandMeanDb(meanCurve, nyquist, 18500.0f, 20500.0f);
        float minNotchDb = 0.0f;
        float notchFreqHz = 22050.0f;
        for (float f = 21200.0f; f <= 23600.0f; f += 100.0f) {
            float v = bandMeanDb(meanCurve, nyquist, f - 50.0f, f + 50.0f);
            if (f == 21200.0f || v < minNotchDb) {
                minNotchDb = v;
                notchFreqHz = f;
            }
        }
        float reboundDb = -120.0f;
        for (float f = 23800.0f; f <= std::min(nyquist * 0.90f, 29000.0f); f += 500.0f) {
            float v = bandMeanDb(meanCurve, nyquist, f, f + 500.0f);
            if (v > reboundDb) reboundDb = v;
        }
        const float dropFromPre = preBandDb - minNotchDb;
        const float riseAboveNotch = reboundDb - minNotchDb;

        det << "CD-Nyquist V-Notch\t" << fmt1(minNotchDb) << " dBFS @ " << fmt1(notchFreqHz / 1000.0f)
            << " kHz\tDrop " << fmt1(dropFromPre) << " dB from 19.5 kHz, rebound +" << fmt1(riseAboveNotch)
            << " dB (triggers if <=-86 dBFS, drop>=18 dB, rise>=12 dB).\n";

        if (minNotchDb <= -86.0f && dropFromPre >= 18.0f && riseAboveNotch >= 12.0f) {
            out.verdict = ForensicVerdict::UPSAMPLED_CD;
            out.confidence = 0.87f;
            out.detectedCutoffHz = notchFreqHz;
            std::ostringstream ss;
            ss << "Sharp notch at " << fmt1(notchFreqHz / 1000.0f)
               << " kHz followed by ultrasonic rebound (likely upsampling aliasing or HF synthesis).";
            out.explanation = ss.str();
            det << "Heuristic Rule\t87% weight\tDeep CD-Nyquist V-notch + ultrasonic rebound matches SRC aliasing/SBR.\n";
        } else {
            out.verdict = ForensicVerdict::TRUE_HIRES;
            out.confidence = 0.90f;
            std::ostringstream ss;
            ss << "Continuous spectral content up to "
               << fmt1(detectedCutoff / 1000.0f) << " kHz.";
            out.explanation = ss.str();
            det << "Heuristic Rule\t90% weight\tContinuous >24.5 kHz spectrum without a CD-Nyquist V-notch.\n";
        }
    } else if (sampleRate == 48000 && detectedCutoff < 22200.0f) {
        out.verdict = ForensicVerdict::CD_QUALITY;
        out.confidence = 0.90f;
        std::ostringstream ss;
        ss << "CD-bandwidth lossless audio ("
           << fmt1(detectedCutoff / 1000.0f)
           << " kHz ceiling) inside a 48 kHz container.";
        out.explanation = ss.str();
        det << "Heuristic Rule\t90% weight\tLossless 48 kHz container with spectral ceiling at 20.5–22.2 kHz.\n";
    } else {
        out.verdict = ForensicVerdict::CD_QUALITY;
        out.confidence = 0.92f;
        out.explanation = "Full-bandwidth 44.1/48 kHz lossless audio.";
        det << "Heuristic Rule\t92% weight\tLossless <=48 kHz stream holding energy above 20.5 kHz / 22.2 kHz gate.\n";
    }

    out.confidenceDetails = det.str();
    return out;
}

} // namespace qaudio
