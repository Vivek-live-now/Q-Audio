#include "bitdepth_analyzer.h"
#include "cutoff_detector.h"
#include "fft_engine.h"
#include "loudness_analyzer.h"
#include "stereo_analyzer.h"

#include <cassert>
#include <cmath>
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

    std::cout << "All Q-Audio C++ DSP tests passed!\n";
    return 0;
}
