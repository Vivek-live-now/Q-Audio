#pragma once

#include "dsp_types.h"

namespace qaudio {

class CutoffDetector {
public:
    CutoffAnalysis analyze(
        const SpectrogramData& spec,
        int32_t sampleRate,
        bool isLosslessCodec
    ) const;
};

} // namespace qaudio
