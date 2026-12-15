#include "bitdepth_analyzer.h"

#include <algorithm>

namespace qaudio {

BitDepthStats BitDepthAnalyzer::analyze(
    const std::vector<int32_t>& rawSamples,
    int32_t containerBits
) const {
    BitDepthStats stats;
    stats.containerBits = std::clamp(containerBits, 8, 32);
    stats.bitActivity.assign(32, 0.0f);

    if (rawSamples.empty()) {
        return stats;
    }

    std::vector<uint64_t> onesCount(32, 0);
    const size_t n = rawSamples.size();

    for (int32_t s : rawSamples) {
        uint32_t u = static_cast<uint32_t>(s);
        for (int b = 0; b < stats.containerBits; ++b) {
            if ((u >> b) & 1U) {
                onesCount[b]++;
            }
        }
    }

    int32_t lowestActiveBit = stats.containerBits;
    for (int b = 0; b < stats.containerBits; ++b) {
        double p1 = static_cast<double>(onesCount[b]) / static_cast<double>(n);
        // Activity = 1.0 when 50% 0s and 50% 1s; 0.0 when stuck at 0 or 1
        float activity = static_cast<float>(2.0 * std::min(p1, 1.0 - p1));
        stats.bitActivity[b] = activity;
        if (activity > 0.01f && b < lowestActiveBit) {
            lowestActiveBit = b;
        }
    }

    stats.effectiveBits = std::max(0, stats.containerBits - lowestActiveBit);
    stats.isFake24Bit = (stats.containerBits >= 24 && stats.effectiveBits <= 16);
    return stats;
}

} // namespace qaudio
