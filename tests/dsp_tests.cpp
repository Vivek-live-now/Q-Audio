#include "bitdepth_analyzer.h"
#include "cutoff_detector.h"
#include "fft_engine.h"
#include "loudness_analyzer.h"
#include "md5_hasher.h"
#include "null_test_engine.h"
#include "stereo_analyzer.h"

#include <algorithm>
#include <cassert>
#include <cmath>
#include <cstring>
#include <cstdint>
#include <iostream>
#include <vector>

namespace {
constexpr float kPi = 3.14159265358979323846f;

std::vector<float> makeLogSweep(int32_t sampleRate, double seconds, float fStart, float fEnd) {
    size_t n = static_cast<size_t>(sampleRate * seconds);
    std::vector<float> out(n, 0.0f);
    double k = std::log(fEnd / fStart) / seconds;
    for (size_t i = 0; i < n; ++i) {
        double t = static_cast<double>(i) / sampleRate;
        double phase = 2.0 * kPi * fStart * (std::exp(k * t) - 1.0) / k;
        out[i] = 0.5f * static_cast<float>(std::sin(phase));
    }
    return out;
}
} // namespace

int main() {
    qaudio::FftEngine fft(8192, qaudio::WindowType::HANN);
    qaudio::CutoffDetector cutoffDetector;
    qaudio::BitDepthAnalyzer bitAnalyzer;

    // 1. True 96 kHz sweep up to 44 kHz -> TRUE_HIRES
    {
        auto sweep = makeLogSweep(96000, 1.5, 100.0f, 44000.0f);
        auto spec = fft.computeSpectrogram(sweep, 96000);
        auto res = cutoffDetector.analyze(spec, 96000, true);
        std::cout << "[Test 1] True 96k cutoff=" << res.detectedCutoffHz
                  << " Hz verdict=" << static_cast<int>(res.verdict) << "\n";
        assert(res.verdict == qaudio::ForensicVerdict::TRUE_HIRES);
        assert(res.detectedCutoffHz > 38000.0f);
        assert(!res.confidenceDetails.empty());
        assert(res.confidenceDetails.find("Heuristic Rule") != std::string::npos);
    }

    // 2. Upsampled 44.1 kHz CD (sweep capped at 21.8 kHz) in 96 kHz container -> UPSAMPLED_CD
    {
        auto sweep = makeLogSweep(96000, 1.5, 100.0f, 21800.0f);
        auto spec = fft.computeSpectrogram(sweep, 96000);
        auto res = cutoffDetector.analyze(spec, 96000, true);
        std::cout << "[Test 2] Upsampled CD cutoff=" << res.detectedCutoffHz
                  << " Hz verdict=" << static_cast<int>(res.verdict) << "\n";
        assert(res.verdict == qaudio::ForensicVerdict::UPSAMPLED_CD);
    }

    // 3. 16 kHz / 19.5 kHz low-passed transcode in 44.1 kHz FLAC -> LOSSY_TRANSCODE
    {
        auto sweep = makeLogSweep(44100, 1.5, 100.0f, 16000.0f);
        auto spec = fft.computeSpectrogram(sweep, 44100);
        auto res = cutoffDetector.analyze(spec, 44100, true);
        std::cout << "[Test 3] Lossy transcode cutoff=" << res.detectedCutoffHz
                  << " Hz verdict=" << static_cast<int>(res.verdict) << "\n";
        assert(res.verdict == qaudio::ForensicVerdict::LOSSY_TRANSCODE);
    }

    // 4. Bit-depth: 16-bit zero-padded into 24-bit -> effectiveBits == 16, isFake24Bit == true
    {
        std::vector<int32_t> padded(4096);
        for (size_t i = 0; i < padded.size(); ++i) {
            int16_t s16 = static_cast<int16_t>((i * 137) % 32767 - 16384);
            padded[i] = static_cast<int32_t>(s16) << 8;
        }
        auto stats = bitAnalyzer.analyze(padded, 24);
        std::cout << "[Test 4] Padded 24-bit effectiveBits=" << stats.effectiveBits
                  << " fake=" << stats.isFake24Bit << "\n";
        assert(stats.effectiveBits == 16);
        assert(stats.isFake24Bit);
    }

    // 5. Bit-depth: genuine 24-bit signal -> effectiveBits == 24, isFake24Bit == false
    {
        std::vector<int32_t> true24(4096);
        for (size_t i = 0; i < true24.size(); ++i) {
            true24[i] = static_cast<int32_t>((i * 7919 + 1) & 0xFFFFFF) - 0x800000;
        }
        auto stats = bitAnalyzer.analyze(true24, 24);
        std::cout << "[Test 5] True 24-bit effectiveBits=" << stats.effectiveBits
                  << " fake=" << stats.isFake24Bit << "\n";
        assert(stats.effectiveBits == 24);
        assert(!stats.isFake24Bit);
    }

    // 6. Streaming FFT matches full-track detection
    {
        auto sweep = makeLogSweep(96000, 1.5, 100.0f, 44000.0f);
        fft.beginStream(96000, 1.5, 120, 256);
        for (size_t i = 0; i < sweep.size(); i += 4096) {
            size_t chunk = std::min<size_t>(4096, sweep.size() - i);
            fft.pushStreamSamples(sweep.data() + i, chunk);
        }
        auto spec = fft.finishStream();
        auto res = cutoffDetector.analyze(spec, 96000, true);
        std::cout << "[Test 6] Streaming 96k cutoff=" << res.detectedCutoffHz
                  << " Hz cols=" << spec.timeColumns << "\n";
        assert(res.verdict == qaudio::ForensicVerdict::TRUE_HIRES);
    }

    // 7. Loudness & DR: 1 kHz 0.5-amplitude stereo sine (~ -6.02 dBFS peak, ~ -9.03 dBFS RMS, DR ~ 3)
    {
        const int sr = 48000;
        const size_t n = sr * 4;
        std::vector<float> l(n), r(n);
        for (size_t i = 0; i < n; ++i) {
            float s = 0.5f * std::sin(2.0f * kPi * 1000.0f * static_cast<float>(i) / sr);
            l[i] = s;
            r[i] = s;
        }
        qaudio::LoudnessAnalyzer la;
        la.reset(sr, 2);
        la.pushFrames(l.data(), r.data(), n);
        auto ls = la.finish();
        std::cout << "[Test 7] Loudness LUFS=" << ls.integratedLufs
                  << " dBTP=" << ls.truePeakDbtp
                  << " DR=" << ls.drScore << "\n";
        assert(ls.integratedLufs > -10.0f && ls.integratedLufs < -3.0f);
        assert(ls.truePeakDbtp > -6.5f && ls.truePeakDbtp < -5.5f);
        assert(ls.clippedSamples == 0);
    }

    // 8. Stereo analyzer: dual-mono -> fake stereo; inverted R -> phase inverted
    {
        const int sr = 48000;
        const size_t n = sr * 1;
        std::vector<float> l(n), rSame(n), rInv(n);
        for (size_t i = 0; i < n; ++i) {
            float s = 0.4f * std::sin(2.0f * kPi * 440.0f * static_cast<float>(i) / sr);
            l[i] = s;
            rSame[i] = s;
            rInv[i] = -s;
        }
        qaudio::StereoAnalyzer sa1;
        sa1.reset(sr, 2, 1.0);
        sa1.pushFrames(l.data(), rSame.data(), n);
        auto st1 = sa1.finish();
        std::cout << "[Test 8a] Dual-mono corr=" << st1.correlation
                  << " fakeStereo=" << st1.isFakeStereo << "\n";
        assert(st1.isFakeStereo);
        assert(st1.correlation > 0.999f);

        qaudio::StereoAnalyzer sa2;
        sa2.reset(sr, 2, 1.0);
        sa2.pushFrames(l.data(), rInv.data(), n);
        auto st2 = sa2.finish();
        std::cout << "[Test 8b] Inverted corr=" << st2.correlation
                  << " inverted=" << st2.isPhaseInverted << "\n";
        assert(st2.isPhaseInverted);
        assert(st2.correlation < -0.999f);
    }

    // 9. Per-channel loudness stats (asymmetric L vs R)
    {
        const int sr = 48000;
        const size_t n = sr * 4;
        std::vector<float> l(n), r(n);
        for (size_t i = 0; i < n; ++i) {
            float s = std::sin(2.0f * kPi * 1000.0f * static_cast<float>(i) / sr);
            l[i] = 0.5f * s;   // ~ -6.02 dBFS peak
            r[i] = 0.125f * s; // ~ -18.06 dBFS peak
        }
        qaudio::LoudnessAnalyzer la;
        la.reset(sr, 2);
        la.pushFrames(l.data(), r.data(), n);
        auto ls = la.finish();
        std::cout << "[Test 9] Ch1 Peak=" << ls.ch1PeakDbfs
                  << " Ch2 Peak=" << ls.ch2PeakDbfs << "\n";
        assert(ls.ch1PeakDbfs > -6.5f && ls.ch1PeakDbfs < -5.5f);
        assert(ls.ch2PeakDbfs > -18.5f && ls.ch2PeakDbfs < -17.5f);
        assert(ls.ch1RmsDbfs > ls.ch2RmsDbfs + 11.0f);
    }

    // 10. Null test: shifted + polarity-inverted identical sweep -> exact lag + BIT_IDENTICAL
    {
        const int sr = 44100;
        auto base = makeLogSweep(sr, 2.0, 80.0f, 18000.0f);
        const size_t shift = 1350; // ~30.6 ms offset
        std::vector<float> shiftedInv(base.size() + shift, 0.0f);
        for (size_t i = 0; i < base.size(); ++i) {
            shiftedInv[i + shift] = -base[i];
        }
        auto nt = qaudio::NullTestEngine::compareBuffers(
            base, shiftedInv, sr, 4096, qaudio::WindowType::HANN
        );
        std::cout << "[Test 10] Null Identical lag=" << nt.offsetSamples
                  << " inv=" << nt.isPolarityInverted
                  << " depth=" << nt.nullDepthDb
                  << " verdict=" << static_cast<int>(nt.verdict) << "\n";
        assert(nt.offsetSamples == -static_cast<int64_t>(shift));
        assert(nt.isPolarityInverted);
        assert(nt.verdict == qaudio::NullTestVerdict::BIT_IDENTICAL);
        assert(nt.nullDepthDb < -95.0f);
    }

    // 11. Null test: broadband signal vs high-cut residual -> LOSSY_ARTIFACTS / structured diff
    {
        const int sr = 44100;
        const size_t n = sr * 2;
        std::vector<float> a(n), b(n);
        for (size_t i = 0; i < n; ++i) {
            float t = static_cast<float>(i) / sr;
            float low = 0.5f * std::sin(2.0f * kPi * 1000.0f * t);
            float high = 0.015f * std::sin(2.0f * kPi * 17500.0f * t);
            a[i] = low + high;
            b[i] = low; // missing 17.5 kHz band (~ -30 dB diff)
        }
        auto nt = qaudio::NullTestEngine::compareBuffers(
            a, b, sr, 4096, qaudio::WindowType::HANN
        );
        std::cout << "[Test 11] Null High-cut depth=" << nt.nullDepthDb
                  << " corr=" << nt.correlation
                  << " verdict=" << static_cast<int>(nt.verdict) << "\n";
        assert(nt.verdict == qaudio::NullTestVerdict::LOSSY_ARTIFACTS);
        assert(nt.nullDepthDb < -25.0f && nt.nullDepthDb > -40.0f);
        assert(nt.correlation > 0.99f);
    }

    // 12. Loud -7 LUFS sloped full-bandwidth CD track must NOT falsely trip 16 kHz cutoff
    {
        qaudio::SpectrogramData loudSpec;
        loudSpec.maxFreqHz = 22050.0f;
        const size_t bins = 4097;
        loudSpec.peakSpectrumDb.resize(bins, -120.0f);
        for (size_t b = 0; b < bins; ++b) {
            float freq = (static_cast<float>(b) / (bins - 1)) * loudSpec.maxFreqHz;
            if (freq < 21400.0f) {
                // -5 dB at 1-2 kHz sloping naturally down to -75 dB by 21.3 kHz
                float t = std::clamp((freq - 1000.0f) / 20400.0f, 0.0f, 1.0f);
                loudSpec.peakSpectrumDb[b] = -5.0f - 70.0f * t;
            } else {
                loudSpec.peakSpectrumDb[b] = -115.0f;
            }
        }
        auto res = cutoffDetector.analyze(loudSpec, 44100, true);
        std::cout << "[Test 12] Loud sloped CD cutoff=" << res.detectedCutoffHz
                  << " Hz verdict=" << static_cast<int>(res.verdict) << "\n";
        assert(res.verdict == qaudio::ForensicVerdict::CD_QUALITY);
        assert(res.detectedCutoffHz >= 21000.0f);
    }

    // 13. Gain-matched Null Test (+0.5 dB master level difference still cancels cleanly)
    {
        const int sr = 44100;
        auto base = makeLogSweep(sr, 2.0, 100.0f, 18000.0f);
        std::vector<float> louder(base.size());
        const float gain = std::pow(10.0f, 0.5f / 20.0f);
        for (size_t i = 0; i < base.size(); ++i) louder[i] = base[i] * gain;
        auto nt = qaudio::NullTestEngine::compareBuffers(
            base, louder, sr, 4096, qaudio::WindowType::HANN
        );
        std::cout << "[Test 13] Gain-matched diffDb=" << nt.gainDiffDb
                  << " matched=" << nt.isGainMatched
                  << " depth=" << nt.nullDepthDb
                  << " timelinePts=" << nt.diffTimelineDb.size() << "\n";
        assert(nt.isGainMatched);
        assert(nt.nullDepthDb < -95.0f);
        assert(!nt.diffTimelineDb.empty());
    }

    // 14. 96 kHz file with narrow (~300 Hz) 22.6 kHz V-notch & 24-28 kHz rebound -> UPSAMPLED_CD
    {
        qaudio::SpectrogramData aliased96k;
        aliased96k.maxFreqHz = 48000.0f;
        const size_t bins = 4097;
        aliased96k.peakSpectrumDb.resize(bins, -100.0f);
        aliased96k.meanSpectrumDb.resize(bins, -120.0f);
        for (size_t b = 0; b < bins; ++b) {
            float f = (static_cast<float>(b) / (bins - 1)) * aliased96k.maxFreqHz;
            if (f < 22450.0f) {
                aliased96k.meanSpectrumDb[b] = -60.0f - (f / 22450.0f) * 20.0f;
                aliased96k.peakSpectrumDb[b] = aliased96k.meanSpectrumDb[b] + 15.0f;
            } else if (f <= 22750.0f) {
                aliased96k.meanSpectrumDb[b] = -108.0f;
                aliased96k.peakSpectrumDb[b] = -76.0f;
            } else if (f <= 28500.0f) {
                aliased96k.meanSpectrumDb[b] = -81.0f;
                aliased96k.peakSpectrumDb[b] = -56.0f;
            } else {
                aliased96k.meanSpectrumDb[b] = -120.0f;
                aliased96k.peakSpectrumDb[b] = -95.0f;
            }
        }
        auto res = cutoffDetector.analyze(aliased96k, 96000, true);
        std::cout << "[Test 14] Aliased 96k narrow notchHz=" << res.detectedCutoffHz
                  << " verdict=" << static_cast<int>(res.verdict) << "\n";
        assert(res.verdict == qaudio::ForensicVerdict::UPSAMPLED_CD);
        assert(res.detectedCutoffHz >= 21200.0f && res.detectedCutoffHz <= 23600.0f);
    }

    // 15) Unrelated songs/signals must be flagged as UNRELATED_AUDIO rather than DIFFERENT_MASTER
    {
        const int32_t sr = 44100;
        const size_t n = static_cast<size_t>(sr) * 3;
        std::vector<float> a(n), b(n);
        for (size_t i = 0; i < n; ++i) {
            double t = static_cast<double>(i) / sr;
            a[i] = 0.40f * std::sin(2.0 * M_PI * 330.0 * t);
            b[i] = 0.40f * std::sin(2.0 * M_PI * 711.7 * t);
        }
        auto res = qaudio::NullTestEngine::compareBuffers(a, b, sr, 4096, qaudio::WindowType::HANN);
        std::cout << "[Test 15] Unrelated corr=" << res.correlation
                  << " depth=" << res.nullDepthDb
                  << " verdict=" << static_cast<int>(res.verdict) << "\n";
        assert(res.verdict == qaudio::NullTestVerdict::UNRELATED_AUDIO);
    }

    // 16) Lightweight batch-scan summary stream skips spectrogram matrix while preserving cutoff verdict
    {
        auto sweep = makeLogSweep(96000, 1.5, 100.0f, 44000.0f);
        fft.beginStream(96000, 1.5, 240, 256, true);
        for (size_t i = 0; i < sweep.size(); i += 4096) {
            size_t chunk = std::min<size_t>(4096, sweep.size() - i);
            fft.pushStreamSamples(sweep.data() + i, chunk);
        }
        auto spec = fft.finishStream();
        auto res = cutoffDetector.analyze(spec, 96000, true);
        std::cout << "[Test 16] Summary stream cutoff=" << res.detectedCutoffHz
                  << " cols=" << spec.timeColumns
                  << " matSize=" << spec.magnitudesDb.size() << "\n";
        assert(spec.timeColumns == 0);
        assert(spec.magnitudesDb.empty());
        assert(res.verdict == qaudio::ForensicVerdict::TRUE_HIRES);
    }

    // 17) 64-tap 4x Kaiser FIR True Peak catches intersample overs on fs/4 +45deg sine
    {
        const int sr = 48000;
        const size_t n = sr / 2;
        std::vector<float> sig(n);
        for (size_t i = 0; i < n; ++i) {
            // Peak amplitude 1.25 (> 0 dBTP), discrete samples +/-0.884 (<= -1.07 dBFS)
            sig[i] = 1.25f * std::sin(2.0f * kPi * 0.25f * static_cast<float>(i) + kPi * 0.25f);
        }
        qaudio::LoudnessAnalyzer la;
        la.reset(sr, 1);
        la.pushFrames(sig.data(), nullptr, n);
        auto ls = la.finish();
        std::cout << "[Test 17] Intersample samplePeak=" << ls.samplePeakDbfs
                  << " dBFS truePeak=" << ls.truePeakDbtp
                  << " dBTP overs=" << ls.intersampleOvers << "\n";
        assert(ls.samplePeakDbfs < -1.0f);
        assert(ls.truePeakDbtp > 1.5f);
        assert(ls.intersampleOvers > 0);
        assert(ls.clippedSamples == 0);
    }

    // 18) Three-tier clipping: isolated sample, reduced flat-top, hard clip run, float over (single-channel!)
    {
        const int sr = 48000;
        std::vector<float> l(sr, 0.0f);
        std::vector<float> r(sr, 0.1f); // quiet right channel proves single-channel detection works
        // Isolated 1-sample ceiling touch at 0.1s
        l[4800] = 1.0f;
        // 5-sample flat-top below 0 dBFS (0.985f) at 0.2s
        for (int k = 0; k < 5; ++k) l[9600 + k] = 0.985f;
        // 4-sample hard-clipped run at 1.0f at 0.5s
        for (int k = 0; k < 4; ++k) l[24000 + k] = 1.0f;
        // Strict float over at 0.7s (isolated)
        l[33600] = 1.12f;

        qaudio::LoudnessAnalyzer la;
        la.reset(sr, 2);
        la.pushFrames(l.data(), r.data(), l.size());
        auto ls = la.finish();
        std::cout << "[Test 18] Clip nearFS=" << ls.clippedSamples
                  << " strictOver=" << ls.strictOverSamples
                  << " events=" << ls.clipEvents
                  << " longest=" << ls.longestClipSamples
                  << " flatEvents=" << ls.flatTopEvents
                  << " flatSmp=" << ls.flatTopSamples
                  << " firstSec=" << ls.firstClipSec
                  << " peakSec=" << ls.samplePeakSec << "\n";
        assert(ls.clippedSamples == 6); // 1 + 4 + 1
        assert(ls.strictOverSamples == 1);
        assert(ls.clipEvents == 1);
        assert(ls.longestClipSamples == 4);
        assert(std::abs(ls.firstClipSec - 0.5) < 0.001);
        assert(ls.flatTopEvents == 2);   // 5-sample 0.985f flat-top + 4-sample 1.0f hard-clip flat-top
        assert(ls.flatTopSamples == 9);  // 5 + 4
        assert(std::abs(ls.samplePeakSec - 0.7) < 0.001);
    }

    // 19) DC offset (%) per channel and overall
    {
        const int sr = 48000;
        const size_t n = sr;
        std::vector<float> l(n, 0.05f);
        std::vector<float> r(n, 0.0f);
        qaudio::LoudnessAnalyzer la;
        la.reset(sr, 2);
        la.pushFrames(l.data(), r.data(), n);
        auto ls = la.finish();
        std::cout << "[Test 19] DC overall=" << ls.dcOffsetPct
                  << "% ch1=" << ls.ch1DcOffsetPct
                  << "% ch2=" << ls.ch2DcOffsetPct << "%\n";
        assert(std::abs(ls.ch1DcOffsetPct - 5.0f) < 0.01f);
        assert(std::abs(ls.ch2DcOffsetPct) < 0.001f);
        assert(std::abs(ls.dcOffsetPct - 2.5f) < 0.01f);
    }

    // 20) Silence & internal gap detection
    {
        const int sr = 48000;
        std::vector<float> sig;
        auto pushSilence = [&](double sec) {
            sig.insert(sig.end(), static_cast<size_t>(sr * sec), 0.0f);
        };
        auto pushTone = [&](double sec) {
            size_t cnt = static_cast<size_t>(sr * sec);
            for (size_t i = 0; i < cnt; ++i) {
                sig.push_back(0.4f * std::sin(2.0f * kPi * 440.0f * static_cast<float>(i) / sr));
            }
        };
        pushSilence(0.8);
        pushTone(1.0);
        pushSilence(0.9);
        pushTone(1.0);
        pushSilence(0.6);

        qaudio::LoudnessAnalyzer la;
        la.reset(sr, 1);
        la.pushFrames(sig.data(), nullptr, sig.size());
        auto ls = la.finish();
        std::cout << "[Test 20] Lead=" << ls.leadingSilenceSec
                  << "s trail=" << ls.trailingSilenceSec
                  << "s gaps=" << ls.internalGapCount
                  << " longest=" << ls.longestGapSec
                  << "s @ " << ls.longestGapStartSec << "s\n";
        assert(std::abs(ls.leadingSilenceSec - 0.8) < 0.02);
        assert(std::abs(ls.trailingSilenceSec - 0.6) < 0.02);
        assert(ls.internalGapCount == 1);
        assert(std::abs(ls.longestGapSec - 0.9) < 0.02);
        assert(std::abs(ls.longestGapStartSec - 1.8) < 0.02);
    }

    // 21) Relative frequency band energy share (1 kHz -> Mid, 100 Hz -> Bass)
    {
        const int sr = 48000;
        const size_t n = sr * 2;
        std::vector<float> midTone(n), bassTone(n);
        for (size_t i = 0; i < n; ++i) {
            float t = static_cast<float>(i) / sr;
            midTone[i] = 0.5f * std::sin(2.0f * kPi * 1000.0f * t);
            bassTone[i] = 0.5f * std::sin(2.0f * kPi * 100.0f * t);
        }
        qaudio::LoudnessAnalyzer laMid;
        laMid.reset(sr, 1);
        laMid.pushFrames(midTone.data(), nullptr, n);
        auto m = laMid.finish();
        std::cout << "[Test 21a] 1kHz bands sub=" << m.bandSubsonicDb
                  << " bass=" << m.bandBassDb
                  << " mid=" << m.bandMidDb
                  << " treb=" << m.bandTrebleDb << " dB\n";
        assert(m.bandMidDb > -0.2f);
        assert(m.bandSubsonicDb < -50.0f);
        assert(m.bandTrebleDb < -35.0f);
        assert(m.bandBassDb < -35.0f);
        assert(!m.liveBandEnergyTimeline.empty() && m.liveBandEnergyTimeline.size() % 4 == 0);

        qaudio::LoudnessAnalyzer laBass;
        laBass.reset(sr, 1);
        laBass.pushFrames(bassTone.data(), nullptr, n);
        auto b = laBass.finish();
        std::cout << "[Test 21b] 100Hz bands sub=" << b.bandSubsonicDb
                  << " bass=" << b.bandBassDb
                  << " mid=" << b.bandMidDb
                  << " treb=" << b.bandTrebleDb << " dB\n";
        assert(b.bandBassDb > -0.2f);
        assert(b.bandSubsonicDb < -35.0f);
        assert(b.bandMidDb < -25.0f);
        assert(b.bandTrebleDb < -50.0f);
    }

    // 22) Spike-resistant cutoff: 16.2 kHz lowpass with -80 dB broadband peak spikes (above -84 dB gate!)
    // inside a 44.1 kHz lossless container MUST trigger Spike Suppression and flag LOSSY_TRANSCODE
    {
        qaudio::SpectrogramData spiky;
        spiky.maxFreqHz = 22050.0f;
        const size_t bins = 4097;
        spiky.peakSpectrumDb.resize(bins, -80.0f);
        spiky.meanSpectrumDb.resize(bins, -124.0f);
        for (size_t b = 0; b < bins; ++b) {
            float f = (static_cast<float>(b) / (bins - 1)) * spiky.maxFreqHz;
            if (f < 16200.0f) {
                float t = std::clamp((f - 1000.0f) / 15200.0f, 0.0f, 1.0f);
                spiky.meanSpectrumDb[b] = -42.0f - 36.0f * t;
                spiky.peakSpectrumDb[b] = -12.0f - 40.0f * t;
            }
        }
        auto res = cutoffDetector.analyze(spiky, 44100, true);
        std::cout << "[Test 22] Spiky 16k transcode cutoff=" << res.detectedCutoffHz
                  << " Hz verdict=" << static_cast<int>(res.verdict) << "\n";
        assert(res.verdict == qaudio::ForensicVerdict::LOSSY_TRANSCODE);
        assert(res.detectedCutoffHz < 17500.0f);
        assert(res.confidenceDetails.find("Spike Suppression") != std::string::npos);
    }

    // 23) Genuine CD track sloping gently to -102 dB mean near 21.6 kHz must stay CD_QUALITY
    {
        qaudio::SpectrogramData realCd;
        realCd.maxFreqHz = 22050.0f;
        const size_t bins = 4097;
        realCd.peakSpectrumDb.resize(bins, -80.0f);
        realCd.meanSpectrumDb.resize(bins, -104.0f);
        for (size_t b = 0; b < bins; ++b) {
            float f = (static_cast<float>(b) / (bins - 1)) * realCd.maxFreqHz;
            float t = std::clamp(f / 21800.0f, 0.0f, 1.0f);
            realCd.meanSpectrumDb[b] = -45.0f - 57.0f * t;
            realCd.peakSpectrumDb[b] = -10.0f - 62.0f * t;
        }
        auto res = cutoffDetector.analyze(realCd, 44100, true);
        std::cout << "[Test 23] Genuine sloped CD cutoff=" << res.detectedCutoffHz
                  << " Hz verdict=" << static_cast<int>(res.verdict) << "\n";
        assert(res.verdict == qaudio::ForensicVerdict::CD_QUALITY);
        assert(res.detectedCutoffHz >= 21000.0f);
    }

    // 24) Sharp HF shelf drop (e.g. Khuda Tune 16 kHz MP3 shelf with sparse upper bursts up to 21.6 kHz)
    {
        qaudio::SpectrogramData shelf;
        shelf.maxFreqHz = 22050.0f;
        const size_t bins = 4097;
        shelf.peakSpectrumDb.resize(bins, -120.0f);
        shelf.meanSpectrumDb.resize(bins, -120.0f);
        for (size_t i = 0; i < bins; ++i) {
            float f = (static_cast<float>(i) / (bins - 1)) * 22050.0f;
            if (f <= 16000.0f) {
                float slope = -0.0007f * f;
                shelf.peakSpectrumDb[i] = -18.0f + slope * 1.4f;
                shelf.meanSpectrumDb[i] = -58.0f + slope;
            } else if (f <= 21600.0f) {
                // Sparse quantizer bursts above shelf keep peak high & mean above -110 dBFS
                shelf.peakSpectrumDb[i] = -56.0f;
                shelf.meanSpectrumDb[i] = -88.0f - (f - 16000.0f) * 0.002f;
            }
        }
        qaudio::CutoffDetector cd;
        auto res = cd.analyze(shelf, 44100, false);
        std::cout << "[Test 24] HF shelf-drop cutoff=" << res.detectedCutoffHz
                  << " Hz explanation=\"" << res.explanation << "\"\n";
        assert(res.verdict == qaudio::ForensicVerdict::LOSSY_TRANSCODE);
        assert(res.detectedCutoffHz >= 15700.0f && res.detectedCutoffHz <= 16400.0f);
    }

    // 25) Smooth genuine sloped CD master (no shelf cliff) must stay CD_QUALITY near 21.6+ kHz
    {
        qaudio::SpectrogramData smoothCd;
        smoothCd.maxFreqHz = 22050.0f;
        const size_t bins = 4097;
        smoothCd.peakSpectrumDb.resize(bins, -120.0f);
        smoothCd.meanSpectrumDb.resize(bins, -120.0f);
        for (size_t i = 0; i < bins; ++i) {
            float f = (static_cast<float>(i) / (bins - 1)) * 22050.0f;
            smoothCd.peakSpectrumDb[i] = std::max(-110.0f, -15.0f - f * 0.0028f);
            smoothCd.meanSpectrumDb[i] = std::max(-115.0f, -45.0f - f * 0.0026f);
        }
        qaudio::CutoffDetector cd;
        auto res = cd.analyze(smoothCd, 44100, true);
        std::cout << "[Test 25] Smooth CD slope cutoff=" << res.detectedCutoffHz
                  << " Hz verdict=" << static_cast<int>(res.verdict) << "\n";
        assert(res.verdict == qaudio::ForensicVerdict::CD_QUALITY);
        assert(res.detectedCutoffHz >= 20500.0f);
    }

    // 26) Log-dB sparse burst shelf (exact Khuda Tune physics): 30% bursts at -60 dB + 70% silence at -120 dB
    // keeps linear meanSpectrumDb around -70.5 dB, but log-dB column mean drops -34 dB at 16.0 kHz!
    {
        qaudio::SpectrogramData khuda;
        khuda.maxFreqHz = 22050.0f;
        khuda.timeColumns = 40;
        khuda.freqBins = 512;
        khuda.peakSpectrumDb.assign(khuda.freqBins, -120.0f);
        khuda.meanSpectrumDb.assign(khuda.freqBins, -120.0f);
        khuda.magnitudesDb.assign(static_cast<size_t>(khuda.timeColumns) * khuda.freqBins, -120.0f);
        for (int b = 0; b < khuda.freqBins; ++b) {
            float f = (static_cast<float>(b) / (khuda.freqBins - 1)) * 22050.0f;
            if (f <= 16000.0f) {
                khuda.peakSpectrumDb[b] = -40.0f;
                khuda.meanSpectrumDb[b] = -68.0f;
                for (int c = 0; c < khuda.timeColumns; ++c) {
                    khuda.magnitudesDb[static_cast<size_t>(c) * khuda.freqBins + b] = -68.0f;
                }
            } else if (f <= 21600.0f) {
                khuda.peakSpectrumDb[b] = -58.0f;
                khuda.meanSpectrumDb[b] = -71.0f; // linear magnitude mean fooled!
                for (int c = 0; c < khuda.timeColumns; ++c) {
                    // Only 30% of frames contain bursts -> log-dB mean is -102 dB
                    khuda.magnitudesDb[static_cast<size_t>(c) * khuda.freqBins + b] =
                        (c % 3 == 0) ? -60.0f : -120.0f;
                }
            }
        }
        qaudio::CutoffDetector cd;
        auto res = cd.analyze(khuda, 44100, false);
        std::cout << "[Test 26] Log-dB sparse burst shelf cutoff=" << res.detectedCutoffHz
                  << " Hz explanation=\"" << res.explanation << "\"\n";
        assert(res.verdict == qaudio::ForensicVerdict::LOSSY_TRANSCODE);
        assert(res.detectedCutoffHz >= 15500.0f && res.detectedCutoffHz <= 16500.0f);
    }

    // 27) 48 kHz lossless CD master with steep anti-aliasing roll-off at 20.5 kHz (like Jaavedaan Hai ALAC)
    // MUST stay CD_QUALITY and NOT be downgraded to LOSSY_TRANSCODE by the shelf-drop detector.
    {
        qaudio::SpectrogramData cd48;
        cd48.maxFreqHz = 24000.0f;
        cd48.timeColumns = 40;
        cd48.freqBins = 512;
        cd48.peakSpectrumDb.assign(cd48.freqBins, -120.0f);
        cd48.meanSpectrumDb.assign(cd48.freqBins, -120.0f);
        cd48.magnitudesDb.assign(static_cast<size_t>(cd48.timeColumns) * cd48.freqBins, -120.0f);
        for (int b = 0; b < cd48.freqBins; ++b) {
            float f = (static_cast<float>(b) / (cd48.freqBins - 1)) * 24000.0f;
            if (f <= 20300.0f) {
                cd48.peakSpectrumDb[b] = -40.0f;
                cd48.meanSpectrumDb[b] = -68.0f;
                for (int c = 0; c < cd48.timeColumns; ++c) {
                    cd48.magnitudesDb[static_cast<size_t>(c) * cd48.freqBins + b] = -68.0f;
                }
            } else if (f <= 21600.0f) {
                cd48.peakSpectrumDb[b] = -62.0f;
                cd48.meanSpectrumDb[b] = -82.0f;
                for (int c = 0; c < cd48.timeColumns; ++c) {
                    cd48.magnitudesDb[static_cast<size_t>(c) * cd48.freqBins + b] =
                        (c % 3 == 0) ? -65.0f : -118.0f;
                }
            }
        }
        qaudio::CutoffDetector cd;
        auto res = cd.analyze(cd48, 48000, true);
        std::cout << "[Test 27] 48k CD anti-alias cutoff=" << res.detectedCutoffHz
                  << " Hz verdict=" << static_cast<int>(res.verdict) << "\n";
        assert(res.verdict == qaudio::ForensicVerdict::CD_QUALITY);
        assert(res.detectedCutoffHz >= 20500.0f);
    }

    // 28) Standalone RFC-1321 MD5 vectors (powers FLAC STREAMINFO integrity check)
    {
        auto hashStr = [](const char* s) -> std::string {
            qaudio::Md5Hasher h;
            h.update(reinterpret_cast<const uint8_t*>(s), std::strlen(s));
            return h.finalizeHex();
        };
        assert(hashStr("") == "d41d8cd98f00b204e9800998ecf8427e");
        assert(hashStr("a") == "0cc175b9c0f1b6a831c399e269772661");
        assert(hashStr("abc") == "900150983cd24fb0d6963f7d28e17f72");
        assert(hashStr("message digest") == "f96b697d7cb7938d525a2f31aaf161d0");
        // Exact 56-byte boundary test
        assert(hashStr("abcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyzabcd") == "31fcfb5165169eb55898e7e4cf34d19a");
        std::cout << "[Test 28] RFC-1321 MD5 vectors OK\n";
    }

    // 29) PSR (3 s window) uses the 3-second window's own peak (not global track peak)
    //     and gates out silence (LUFS_ST <= -40 LUFS).
    {
        constexpr int fs = 48000;
        qaudio::LoudnessAnalyzer la;
        la.reset(fs, 2);
        std::vector<float> bufL(fs), bufR(fs);
        // 4 seconds of silence -> must be gated out (-99 sentinel)
        std::fill(bufL.begin(), bufL.end(), 0.0f);
        std::fill(bufR.begin(), bufR.end(), 0.0f);
        for (int s = 0; s < 4; ++s) la.pushFrames(bufL.data(), bufR.data(), fs);

        // 5 seconds of steady 1 kHz sine at -12 dBFS (amp ~0.2512) -> crest ~3 dB, PSR ~3 dB
        const float ampSteady = std::pow(10.0f, -12.0f / 20.0f);
        for (int s = 0; s < 5; ++s) {
            for (int i = 0; i < fs; ++i) {
                float v = ampSteady * std::sin(2.0 * 3.14159265358979323846 * 1000.0 * (s * fs + i) / fs);
                bufL[i] = v;
                bufR[i] = v;
            }
            la.pushFrames(bufL.data(), bufR.data(), fs);
        }

        // 4 seconds of same sine with ONE loud 0 dBFS transient at the end (12 dB louder!)
        for (int s = 0; s < 4; ++s) {
            for (int i = 0; i < fs; ++i) {
                float v = ampSteady * std::sin(2.0 * 3.14159265358979323846 * 1000.0 * (s * fs + i) / fs);
                bufL[i] = v;
                bufR[i] = v;
            }
            if (s == 3) {
                bufL[fs - 10] = 0.99f;
                bufR[fs - 10] = 0.99f;
            }
            la.pushFrames(bufL.data(), bufR.data(), fs);
        }

        auto st = la.finish();
        const size_t nDyn = st.dynamicsTimeline.size() / 3;
        assert(nDyn >= 90);
        // Window 0 (pure silence 0..3 s) must be gated out (-99)
        assert(st.dynamicsTimeline[1] <= -50.0f);
        // Window at t=5 s (5..8 s, steady -12 dBFS dual-mono sine before the transient)
        // BS.1770-4 sums L+R power (+3 dB), so a dual-mono sine has TP == LUFS_ST -> PSR ~ 0.0 dB!
        // It must NOT include the late 0.99 transient (+12 dB higher)!
        const size_t midIdx = 50;
        const float midPsr = st.dynamicsTimeline[midIdx * 3 + 1];
        assert(midPsr > -0.5f && midPsr < 1.0f);
        // Window near end (10..13 s) MUST include the 0.99 transient -> PSR jumps > 10 dB
        const float endPsr = st.dynamicsTimeline[(nDyn - 1) * 3 + 1];
        assert(endPsr > 10.0f);
        assert(st.minPsrSec >= 0.0 && st.minPsrDb > -0.5f && st.minPsrDb < 1.0f);
        std::cout << "[Test 29] PSR(3s) local window mid=" << midPsr
                  << " dB end=" << endPsr << " dB min=" << st.minPsrDb
                  << " dB @ " << st.minPsrSec << "s OK\n";
    }

    // 30) Short-term LUFS histogram sums to 1.0 and peaks at expected 1 LU bin
    {
        constexpr int fs = 48000;
        qaudio::LoudnessAnalyzer la;
        la.reset(fs, 2);
        std::vector<float> buf(fs * 5);
        const float amp = std::pow(10.0f, -15.0f / 20.0f);
        for (size_t i = 0; i < buf.size(); ++i) {
            buf[i] = amp * std::sin(2.0 * 3.14159265358979323846 * 1000.0 * i / fs);
        }
        la.pushFrames(buf.data(), buf.data(), buf.size());
        auto st = la.finish();
        assert(st.lufsHistogram.size() == 45);
        double sum = 0.0;
        int peakBin = 0;
        for (int b = 0; b < 45; ++b) {
            sum += st.lufsHistogram[b];
            if (st.lufsHistogram[b] > st.lufsHistogram[peakBin]) peakBin = b;
        }
        const float peakLufs = -45.0f + peakBin + 0.5f;
        assert(std::abs(sum - 1.0) < 1e-4);
        assert(std::abs(peakLufs - st.integratedLufs) <= 1.5f);
        std::cout << "[Test 30] LUFS histogram sum=" << sum << " peakBin=" << peakLufs
                  << " LUFS vs I=" << st.integratedLufs << " LUFS OK\n";
    }

    // 31) StereoAnalyzer 10 Hz correlation & width timeline tracks mono, L-only, and phase-inverted segments
    {
        constexpr int fs = 48000;
        qaudio::StereoAnalyzer sa;
        sa.reset(fs, 2, 1.5);
        const size_t half = fs / 2;
        std::vector<float> L(half), R(half);
        // 0.0-0.5 s: mono (L == R) -> corr +1, width 0
        for (size_t i = 0; i < half; ++i) {
            float v = 0.5f * std::sin(2.0 * 3.14159265358979323846 * 440.0 * i / fs);
            L[i] = v; R[i] = v;
        }
        sa.pushFrames(L.data(), R.data(), half);
        // 0.5-1.0 s: L-only hard pan -> corr undefined (-2), width 0.5
        std::fill(R.begin(), R.end(), 0.0f);
        sa.pushFrames(L.data(), R.data(), half);
        // 1.0-1.5 s: phase-inverted (L == -R) -> corr -1, width 1.0
        for (size_t i = 0; i < half; ++i) R[i] = -L[i];
        sa.pushFrames(L.data(), R.data(), half);

        auto st = sa.finish();
        const size_t n = st.stereoTimeline.size() / 2;
        assert(n >= 14);
        // Mono segment (slice 2)
        assert(std::abs(st.stereoTimeline[2 * 2] - 1.0f) < 0.01f);
        assert(st.stereoTimeline[2 * 2 + 1] < 0.01f);
        // Hard-pan L-only segment (slice 7)
        assert(st.stereoTimeline[7 * 2] < -1.5f);
        assert(std::abs(st.stereoTimeline[7 * 2 + 1] - 0.5f) < 0.02f);
        // Phase-inverted segment (slice 12)
        assert(std::abs(st.stereoTimeline[12 * 2] - (-1.0f)) < 0.01f);
        assert(st.stereoTimeline[12 * 2 + 1] > 0.99f);
        std::cout << "[Test 31] Stereo 10 Hz timeline (mono/pan/inverted) OK\n";
    }

    // 32) Stereo Nebula Scope (packed L+iR STFT frequency x pan heatmap)
    {
        constexpr int fs = 48000;
        qaudio::StereoAnalyzer sa;
        sa.reset(fs, 2, 0.25);
        const size_t n = fs / 4; // 12000 samples
        std::vector<float> L(n), R(n);
        for (size_t i = 0; i < n; ++i) {
            // Hard-left 440 Hz + Hard-right 8000 Hz + Centered 1500 Hz
            float lowL = 0.6f * std::sin(2.0 * 3.14159265358979323846 * 440.0 * i / fs);
            float hiR = 0.6f * std::sin(2.0 * 3.14159265358979323846 * 8000.0 * i / fs);
            float midC = 0.4f * std::sin(2.0 * 3.14159265358979323846 * 1500.0 * i / fs);
            L[i] = lowL + midC;
            R[i] = hiR + midC;
        }
        sa.pushFrames(L.data(), R.data(), n);
        auto st = sa.finish();
        assert(st.nebulaFreqBins == 96 && st.nebulaPanBins == 81);
        assert(st.nebulaGrid.size() == 96 * 81);

        // Find dominant pan column for low rows (~440 Hz), mid rows (~1.5k), high rows (~8k)
        auto peakCol = [&](int rStart, int rEnd) {
            float best = -1.0f; int bestC = -1;
            for (int r = rStart; r <= rEnd; ++r) {
                for (int c = 0; c < 81; ++c) {
                    float v = st.nebulaGrid[r * 81 + c];
                    if (v > best) { best = v; bestC = c; }
                }
            }
            return bestC;
        };
        int cLow = peakCol(34, 48);
        int cMid = peakCol(50, 62);
        int cHigh = peakCol(74, 84);
        assert(cLow <= 6);              // Hard Left
        assert(std::abs(cMid - 40) <= 3); // Center (bin 40)
        assert(cHigh >= 74);            // Hard Right
        assert(st.nebulaLiveSlices > 0 && st.nebulaLiveRows == 48);
        assert(st.nebulaLiveFrames.size() == static_cast<size_t>(st.nebulaLiveSlices) * 48 * 2);
        std::cout << "[Test 32] Stereo Nebula pan cols: 440Hz(L)=" << cLow
                  << " 1.5kHz(C)=" << cMid << " 8kHz(R)=" << cHigh
                  << " liveSlices=" << st.nebulaLiveSlices << " OK\n";
    }

    // 33) LoudnessAnalyzer::reconstruct4xFir exposes intersample overs between raw PCM dots
    {
        const size_t pad = 16;
        const size_t body = 128;
        std::vector<float> sig(pad + body + pad, 0.0f);
        // Classic fs/4 intersample over: raw samples stay <= 0.98 (-0.18 dBFS), peak between samples > 1.3 (+2.3 dBTP)
        for (size_t i = 0; i < sig.size(); ++i) {
            sig[i] = 0.98f * std::sqrt(2.0f) * std::sin(2.0f * 3.14159265f * 0.25f * i + 3.14159265f * 0.25f);
        }
        float rawMax = 0.0f;
        for (size_t i = pad; i < pad + body; ++i) rawMax = std::max(rawMax, std::abs(sig[i]));
        auto fir = qaudio::LoudnessAnalyzer::reconstruct4xFir(sig, pad, body);
        assert(fir.size() == body * 4);
        float firMax = 0.0f;
        for (float v : fir) firMax = std::max(firMax, std::abs(v));
        assert(rawMax < 1.0f);
        assert(firMax > 1.25f);
        std::cout << "[Test 33] 4x FIR Wave Scope rawMax=" << rawMax
                  << " firMax=" << firMax << " OK\n";
    }

    std::cout << "All Q-Audio C++ DSP tests passed!\n";
    return 0;
}
