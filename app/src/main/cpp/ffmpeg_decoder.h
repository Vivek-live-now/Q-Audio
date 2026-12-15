#pragma once

#include "dsp_types.h"
#include "fft_engine.h"
#include <cstdint>
#include <string>
#include <vector>

namespace qaudio {

struct DecodedAnalysisInput {
    AudioMetadata metadata;
    SpectrogramData spectrogram;
    std::vector<int32_t> rawIntSamples;
    std::string error;
};

class FfmpegDecoder {
public:
    // Streams the entire track from an open POSIX fd directly into FftEngine.
    DecodedAnalysisInput decodeAndAnalyzeFromFd(
        int fd,
        int32_t fftSize,
        WindowType windowType
    ) const;
};

} // namespace qaudio
