#include "cutoff_detector.h"

#include <algorithm>
#include <cmath>
#include <sstream>

namespace qaudio {

namespace {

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
        return out;
    }

    const float nyquist = static_cast<float>(sampleRate) * 0.5f;
    const auto& peak = spec.peakSpectrumDb;
    const float refDb = bandPeakDb(peak, nyquist, 1000.0f, 10000.0f);
    const float highMidRefDb = bandMeanDb(peak, nyquist, 8000.0f, 12000.0f);

    if (refDb < -70.0f) {
        out.verdict = ForensicVerdict::INCONCLUSIVE;
        out.explanation = "Track is near-silent; cannot reliably detect spectral cutoff.";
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

    out.detectedCutoffHz = detectedCutoff;
    if (nyquist > 26000.0f) {
        out.ultrasonicEnergyDb = bandMeanDb(peak, nyquist, 26000.0f, nyquist * 0.92f);
    } else {
        out.ultrasonicEnergyDb = bandMeanDb(peak, nyquist, nyquist * 0.85f, nyquist * 0.98f);
    }

    if (!isLosslessCodec) {
        out.verdict = ForensicVerdict::LOSSY_TRANSCODE;
        out.confidence = 0.98f;
        std::ostringstream ss;
        ss << "Lossy codec detected; spectral ceiling at "
           << static_cast<int>(detectedCutoff / 100.0f) / 10.0f << " kHz.";
        out.explanation = ss.str();
        return out;
    }

    // Lossless container: check for hidden lossy transcode or CD upsample
    if (detectedCutoff < 20500.0f) {
        out.verdict = ForensicVerdict::LOSSY_TRANSCODE;
        out.confidence = (detectedCutoff < 18500.0f) ? 0.95f : 0.85f;
        std::ostringstream ss;
        ss << "Sharp spectral cutoff at "
           << static_cast<int>(detectedCutoff / 100.0f) / 10.0f
           << " kHz inside a lossless container (typical MP3/AAC transcode).";
        out.explanation = ss.str();
    } else if (sampleRate > 48000 && detectedCutoff <= 24500.0f) {
        out.verdict = ForensicVerdict::UPSAMPLED_CD;
        out.confidence = 0.88f;
        std::ostringstream ss;
        ss << "No significant ultrasonic content above "
           << static_cast<int>(detectedCutoff / 100.0f) / 10.0f
           << " kHz in a " << (sampleRate / 1000.0f) << " kHz container (likely upsampled CD/48k master).";
        out.explanation = ss.str();
    } else if (sampleRate > 48000) {
        // Check for a CD-Nyquist V-notch (~21.5-23.6 kHz) followed by an ultrasonic rebound
        // (characteristic of upsampling aliasing / HF replication rather than native hi-res).
        const auto& meanCurve = (!spec.meanSpectrumDb.empty()) ? spec.meanSpectrumDb : peak;
        const float preBandDb = bandMeanDb(meanCurve, nyquist, 18500.0f, 20500.0f);
        float minNotchDb = 0.0f;
        float notchFreqHz = 22050.0f;
        for (float f = 21200.0f; f <= 23600.0f; f += 400.0f) {
            float v = bandMeanDb(meanCurve, nyquist, f - 200.0f, f + 200.0f);
            if (f == 21200.0f || v < minNotchDb) {
                minNotchDb = v;
                notchFreqHz = f;
            }
        }
        float reboundDb = -120.0f;
        for (float f = 24000.0f; f <= std::min(nyquist * 0.90f, 29000.0f); f += 1000.0f) {
            float v = bandMeanDb(meanCurve, nyquist, f, f + 1000.0f);
            if (v > reboundDb) reboundDb = v;
        }
        const float dropFromPre = preBandDb - minNotchDb;
        const float riseAboveNotch = reboundDb - minNotchDb;

        if (minNotchDb <= -88.0f && dropFromPre >= 18.0f && riseAboveNotch >= 12.0f) {
            out.verdict = ForensicVerdict::UPSAMPLED_CD;
            out.confidence = 0.87f;
            out.detectedCutoffHz = notchFreqHz;
            std::ostringstream ss;
            ss << "Sharp notch at " << static_cast<int>(notchFreqHz / 100.0f) / 10.0f
               << " kHz followed by ultrasonic rebound (likely upsampling aliasing or HF synthesis).";
            out.explanation = ss.str();
        } else {
            out.verdict = ForensicVerdict::TRUE_HIRES;
            out.confidence = 0.90f;
            std::ostringstream ss;
            ss << "Continuous spectral content up to "
               << static_cast<int>(detectedCutoff / 100.0f) / 10.0f << " kHz.";
            out.explanation = ss.str();
        }
    } else if (sampleRate == 48000 && detectedCutoff < 22200.0f) {
        out.verdict = ForensicVerdict::CD_QUALITY;
        out.confidence = 0.90f;
        std::ostringstream ss;
        ss << "CD-bandwidth lossless audio ("
           << static_cast<int>(detectedCutoff / 100.0f) / 10.0f
           << " kHz ceiling) inside a 48 kHz container.";
        out.explanation = ss.str();
    } else {
        out.verdict = ForensicVerdict::CD_QUALITY;
        out.confidence = 0.92f;
        out.explanation = "Full-bandwidth 44.1/48 kHz lossless audio.";
    }

    return out;
}

} // namespace qaudio
