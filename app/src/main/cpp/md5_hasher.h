#pragma once

#include <cstddef>
#include <cstdint>
#include <string>

namespace qaudio {

// Minimal standalone RFC-1321 MD5 streaming hasher (used for FLAC STREAMINFO integrity verification).
class Md5Hasher {
public:
    Md5Hasher();

    void reset();
    void update(const uint8_t* data, size_t len);
    void finalize(uint8_t digest[16]);
    std::string finalizeHex();

    static std::string toHex(const uint8_t digest[16]);

private:
    void transform(const uint8_t block[64]);

    uint32_t state_[4] = {};
    uint64_t bitCount_ = 0;
    uint8_t buffer_[64] = {};
    size_t bufferLen_ = 0;
};

} // namespace qaudio
