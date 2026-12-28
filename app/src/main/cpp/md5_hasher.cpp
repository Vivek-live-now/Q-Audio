#include "md5_hasher.h"

#include <cstring>

namespace qaudio {

namespace {

inline uint32_t rotl(uint32_t x, uint32_t n) {
    return (x << n) | (x >> (32U - n));
}

constexpr uint32_t kShifts[64] = {
    7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
    5,  9, 14, 20, 5,  9, 14, 20, 5,  9, 14, 20, 5,  9, 14, 20,
    4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
    6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21
};

constexpr uint32_t kTable[64] = {
    0xd76aa478U, 0xe8c7b756U, 0x242070dbU, 0xc1bdceeeU,
    0xf57c0fafU, 0x4787c62aU, 0xa8304613U, 0xfd469501U,
    0x698098d8U, 0x8b44f7afU, 0xffff5bb1U, 0x895cd7beU,
    0x6b901122U, 0xfd987193U, 0xa679438eU, 0x49b40821U,
    0xf61e2562U, 0xc040b340U, 0x265e5a51U, 0xe9b6c7aaU,
    0xd62f105dU, 0x02441453U, 0xd8a1e681U, 0xe7d3fbc8U,
    0x21e1cde6U, 0xc33707d6U, 0xf4d50d87U, 0x455a14edU,
    0xa9e3e905U, 0xfcefa3f8U, 0x676f02d9U, 0x8d2a4c8aU,
    0xfffa3942U, 0x8771f681U, 0x6d9d6122U, 0xfde5380cU,
    0xa4beea44U, 0x4bdecfa9U, 0xf6bb4b60U, 0xbebfbc70U,
    0x289b7ec6U, 0xeaa127faU, 0xd4ef3085U, 0x04881d05U,
    0xd9d4d039U, 0xe6db99e5U, 0x1fa27cf8U, 0xc4ac5665U,
    0xf4292244U, 0x432aff97U, 0xab9423a7U, 0xfc93a039U,
    0x655b59c3U, 0x8f0ccc92U, 0xffeff47dU, 0x85845dd1U,
    0x6fa87e4fU, 0xfe2ce6e0U, 0xa3014314U, 0x4e0811a1U,
    0xf7537e82U, 0xbd3af235U, 0x2ad7d2bbU, 0xeb86d391U
};

} // namespace

Md5Hasher::Md5Hasher() {
    reset();
}

void Md5Hasher::reset() {
    state_[0] = 0x67452301U;
    state_[1] = 0xefcdab89U;
    state_[2] = 0x98badcfeU;
    state_[3] = 0x10325476U;
    bitCount_ = 0;
    bufferLen_ = 0;
    std::memset(buffer_, 0, sizeof(buffer_));
}

void Md5Hasher::transform(const uint8_t block[64]) {
    uint32_t m[16];
    for (int i = 0; i < 16; ++i) {
        m[i] = static_cast<uint32_t>(block[i * 4]) |
               (static_cast<uint32_t>(block[i * 4 + 1]) << 8) |
               (static_cast<uint32_t>(block[i * 4 + 2]) << 16) |
               (static_cast<uint32_t>(block[i * 4 + 3]) << 24);
    }

    uint32_t a = state_[0];
    uint32_t b = state_[1];
    uint32_t c = state_[2];
    uint32_t d = state_[3];

    for (uint32_t i = 0; i < 64; ++i) {
        uint32_t f = 0;
        uint32_t g = 0;
        if (i < 16) {
            f = (b & c) | ((~b) & d);
            g = i;
        } else if (i < 32) {
            f = (d & b) | ((~d) & c);
            g = (5U * i + 1U) & 15U;
        } else if (i < 48) {
            f = b ^ c ^ d;
            g = (3U * i + 5U) & 15U;
        } else {
            f = c ^ (b | (~d));
            g = (7U * i) & 15U;
        }
        uint32_t tmp = d;
        d = c;
        c = b;
        b = b + rotl(a + f + kTable[i] + m[g], kShifts[i]);
        a = tmp;
    }

    state_[0] += a;
    state_[1] += b;
    state_[2] += c;
    state_[3] += d;
}

void Md5Hasher::update(const uint8_t* data, size_t len) {
    if (!data || len == 0) return;
    bitCount_ += static_cast<uint64_t>(len) * 8ULL;

    size_t offset = 0;
    if (bufferLen_ > 0) {
        size_t take = (len < (64 - bufferLen_)) ? len : (64 - bufferLen_);
        std::memcpy(buffer_ + bufferLen_, data, take);
        bufferLen_ += take;
        offset += take;
        if (bufferLen_ == 64) {
            transform(buffer_);
            bufferLen_ = 0;
        }
    }

    while (offset + 64 <= len) {
        transform(data + offset);
        offset += 64;
    }

    if (offset < len) {
        bufferLen_ = len - offset;
        std::memcpy(buffer_, data + offset, bufferLen_);
    }
}

void Md5Hasher::finalize(uint8_t digest[16]) {
    uint8_t bitLenBytes[8];
    for (int i = 0; i < 8; ++i) {
        bitLenBytes[i] = static_cast<uint8_t>((bitCount_ >> (i * 8)) & 0xFFULL);
    }

    uint8_t pad = 0x80;
    update(&pad, 1);
    uint8_t zero = 0;
    while (bufferLen_ != 56) {
        update(&zero, 1);
    }
    // Restore original length bytes directly (avoid mutating bitCount_)
    std::memcpy(buffer_ + 56, bitLenBytes, 8);
    transform(buffer_);

    for (int i = 0; i < 4; ++i) {
        digest[i * 4 + 0] = static_cast<uint8_t>(state_[i] & 0xFFU);
        digest[i * 4 + 1] = static_cast<uint8_t>((state_[i] >> 8) & 0xFFU);
        digest[i * 4 + 2] = static_cast<uint8_t>((state_[i] >> 16) & 0xFFU);
        digest[i * 4 + 3] = static_cast<uint8_t>((state_[i] >> 24) & 0xFFU);
    }
}

std::string Md5Hasher::toHex(const uint8_t digest[16]) {
    static constexpr char kHex[] = "0123456789abcdef";
    std::string out(32, '0');
    for (int i = 0; i < 16; ++i) {
        out[i * 2] = kHex[(digest[i] >> 4) & 0x0F];
        out[i * 2 + 1] = kHex[digest[i] & 0x0F];
    }
    return out;
}

std::string Md5Hasher::finalizeHex() {
    uint8_t digest[16];
    finalize(digest);
    return toHex(digest);
}

} // namespace qaudio
