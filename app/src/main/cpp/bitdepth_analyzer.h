#pragma once

#include "dsp_types.h"
#include <cstdint>
#include <vector>

namespace qaudio {

class BitDepthAnalyzer {
public:
    // Expects right-aligned integer PCM samples in [-2^(containerBits-1), 2^(containerBits-1)-1]
    BitDepthStats analyze(const std::vector<int32_t>& rawSamples, int32_t containerBits) const;
};

} // namespace qaudio
