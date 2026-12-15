#pragma once

#include "dsp_types.h"
#include <cstdint>
#include <string>
#include <vector>

namespace qaudio {

struct DecodedAudio {
    AudioMetadata metadata;
    std::vector<float> monoFloat;
    std::vector<int32_t> rawIntSamples;
    std::string error;
};

class FfmpegDecoder {
public:
    // Decodes from an open POSIX file descriptor (duplicates fd internally).
    DecodedAudio decodeFromFd(int fd, double maxSeconds = 90.0) const;
};

} // namespace qaudio
