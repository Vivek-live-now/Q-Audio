#pragma once

#include "dsp_types.h"
#include "fft_engine.h"
#include "loudness_analyzer.h"
#include "null_test_engine.h"
#include "stereo_analyzer.h"
#include <cstdint>
#include <string>
#include <vector>

namespace qaudio {

struct DecodedAnalysisInput {
    AudioMetadata metadata;
    SpectrogramData spectrogram;
    LoudnessStats loudness;
    StereoStats stereo;
    std::vector<int32_t> rawIntSamples;
    std::vector<float> liveBitActivitySlices;
    std::string error;
};

class FfmpegDecoder {
public:
    // Streams the entire track from an open POSIX fd directly into FftEngine, LoudnessAnalyzer & StereoAnalyzer.
    // channelMode: 0 = Mono (L+R), 1 = Channel 1 (Left), 2 = Channel 2 (Right)
    DecodedAnalysisInput decodeAndAnalyzeFromFd(
        int fd,
        int32_t fftSize,
        WindowType windowType,
        int32_t channelMode = 0,
        bool summaryOnly = false
    ) const;

    // Performs sample-aligned streaming Null Test (A - B) across two open POSIX fds.
    // channelMode: 0 = Mix (L+R), 1 = Ch 1 (Left), 2 = Ch 2 (Right)
    NullTestReport compareFds(
        int fdA,
        int fdB,
        int32_t fftSize,
        WindowType windowType,
        int32_t channelMode = 0,
        const std::string& diffFloatPath = ""
    ) const;

    // Extracts a zoomed raw PCM window centered at centerSec plus its 4x Kaiser FIR curve.
    WaveWindowData extractWaveWindowFromFd(
        int fd,
        double centerSec,
        int32_t windowSamples = 256,
        int32_t channelMode = 0
    ) const;
};

// Lightweight real-time stereo float PCM streaming decoder for live 60/120 FPS scopes.
class LivePcmDecoder {
public:
    LivePcmDecoder() = default;
    ~LivePcmDecoder();

    LivePcmDecoder(const LivePcmDecoder&) = delete;
    LivePcmDecoder& operator=(const LivePcmDecoder&) = delete;

    bool openFd(int dupFd, int32_t& outSampleRate, int32_t& outChannels, int64_t& outDurationMs);
    int32_t readInterleavedStereo(float* outBuf, int32_t maxFrames);
    bool seekMs(int64_t targetMs);
    void close();

private:
    int fd_ = -1;
    void* avioCtx_ = nullptr;
    void* fmtCtx_ = nullptr;
    void* codecCtx_ = nullptr;
    void* pkt_ = nullptr;
    void* frame_ = nullptr;
    int streamIdx_ = -1;
    int32_t sampleRate_ = 48000;
    int32_t channels_ = 2;
    int frameReadPos_ = 0;
    bool hasPendingFrame_ = false;
    bool eof_ = false;
};

} // namespace qaudio
