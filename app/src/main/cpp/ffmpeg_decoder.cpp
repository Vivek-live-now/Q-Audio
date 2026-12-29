#include "ffmpeg_decoder.h"
#include "md5_hasher.h"

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/channel_layout.h>
#include <libavutil/dict.h>
#include <libavutil/opt.h>
#include <libavutil/samplefmt.h>
#include <libswresample/swresample.h>
}

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstring>
#include <set>
#include <sys/stat.h>
#include <unistd.h>

namespace qaudio {

namespace {

constexpr int kAvioBufSize = 32768;

struct FdContext {
    int fd = -1;
};

int readFdPacket(void* opaque, uint8_t* buf, int bufSize) {
    auto* ctx = static_cast<FdContext*>(opaque);
    ssize_t n = ::read(ctx->fd, buf, static_cast<size_t>(bufSize));
    if (n == 0) return AVERROR_EOF;
    if (n < 0) return AVERROR(errno);
    return static_cast<int>(n);
}

int64_t seekFdPacket(void* opaque, int64_t offset, int whence) {
    auto* ctx = static_cast<FdContext*>(opaque);
    if (whence == AVSEEK_SIZE) {
        off_t cur = ::lseek(ctx->fd, 0, SEEK_CUR);
        off_t end = ::lseek(ctx->fd, 0, SEEK_END);
        if (cur >= 0) ::lseek(ctx->fd, cur, SEEK_SET);
        return (end >= 0) ? static_cast<int64_t>(end) : AVERROR(errno);
    }
    off_t res = ::lseek(ctx->fd, static_cast<off_t>(offset), whence & ~AVSEEK_FORCE);
    return (res >= 0) ? static_cast<int64_t>(res) : AVERROR(errno);
}

bool isLosslessCodecId(AVCodecID id) {
    switch (id) {
        case AV_CODEC_ID_FLAC:
        case AV_CODEC_ID_ALAC:
        case AV_CODEC_ID_APE:
        case AV_CODEC_ID_WAVPACK:
        case AV_CODEC_ID_DSD_LSBF:
        case AV_CODEC_ID_DSD_MSBF:
        case AV_CODEC_ID_DSD_LSBF_PLANAR:
        case AV_CODEC_ID_DSD_MSBF_PLANAR:
        case AV_CODEC_ID_PCM_S16LE:
        case AV_CODEC_ID_PCM_S16BE:
        case AV_CODEC_ID_PCM_S24LE:
        case AV_CODEC_ID_PCM_S24BE:
        case AV_CODEC_ID_PCM_S32LE:
        case AV_CODEC_ID_PCM_S32BE:
        case AV_CODEC_ID_PCM_F32LE:
        case AV_CODEC_ID_PCM_F32BE:
        case AV_CODEC_ID_PCM_F64LE:
        case AV_CODEC_ID_PCM_U8:
            return true;
        default:
            return false;
    }
}

float readSampleAsFloat(const AVFrame* frame, int ch, int i) {
    const AVSampleFormat fmt = static_cast<AVSampleFormat>(frame->format);
    const int channels = frame->ch_layout.nb_channels;
    const uint8_t* ptr = av_sample_fmt_is_planar(fmt)
        ? frame->data[ch]
        : frame->data[0];
    const int stride = av_sample_fmt_is_planar(fmt) ? 1 : channels;
    const int idx = av_sample_fmt_is_planar(fmt) ? i : (i * stride + ch);

    switch (fmt) {
        case AV_SAMPLE_FMT_U8:
        case AV_SAMPLE_FMT_U8P:
            return (static_cast<int>(ptr[idx]) - 128) / 128.0f;
        case AV_SAMPLE_FMT_S16:
        case AV_SAMPLE_FMT_S16P:
            return reinterpret_cast<const int16_t*>(ptr)[idx] / 32768.0f;
        case AV_SAMPLE_FMT_S32:
        case AV_SAMPLE_FMT_S32P:
            return static_cast<float>(reinterpret_cast<const int32_t*>(ptr)[idx] / 2147483648.0);
        case AV_SAMPLE_FMT_FLT:
        case AV_SAMPLE_FMT_FLTP:
            return reinterpret_cast<const float*>(ptr)[idx];
        case AV_SAMPLE_FMT_DBL:
        case AV_SAMPLE_FMT_DBLP:
            return static_cast<float>(reinterpret_cast<const double*>(ptr)[idx]);
        default:
            return 0.0f;
    }
}

int32_t readSampleAsRawInt(const AVFrame* frame, int ch, int i, int containerBits) {
    const AVSampleFormat fmt = static_cast<AVSampleFormat>(frame->format);
    const int channels = frame->ch_layout.nb_channels;
    const uint8_t* ptr = av_sample_fmt_is_planar(fmt)
        ? frame->data[ch]
        : frame->data[0];
    const int stride = av_sample_fmt_is_planar(fmt) ? 1 : channels;
    const int idx = av_sample_fmt_is_planar(fmt) ? i : (i * stride + ch);

    if (fmt == AV_SAMPLE_FMT_S16 || fmt == AV_SAMPLE_FMT_S16P) {
        return static_cast<int32_t>(reinterpret_cast<const int16_t*>(ptr)[idx]);
    }
    if (fmt == AV_SAMPLE_FMT_S32 || fmt == AV_SAMPLE_FMT_S32P) {
        int32_t s = reinterpret_cast<const int32_t*>(ptr)[idx];
        int shift = std::clamp(32 - containerBits, 0, 16);
        return s >> shift;
    }
    float f = readSampleAsFloat(frame, ch, i);
    double scale = static_cast<double>(1ULL << std::clamp(containerBits - 1, 7, 30));
    return static_cast<int32_t>(std::llround(std::clamp(static_cast<double>(f), -1.0, 1.0) * scale));
}

} // namespace

DecodedAnalysisInput FfmpegDecoder::decodeAndAnalyzeFromFd(
    int fd,
    int32_t fftSize,
    WindowType windowType,
    int32_t channelMode,
    bool summaryOnly
) const {
    DecodedAnalysisInput out;
    int dupFd = ::dup(fd);
    if (dupFd < 0) {
        out.error = "Failed to duplicate file descriptor.";
        return out;
    }
    ::lseek(dupFd, 0, SEEK_SET);

    FdContext fdCtx{dupFd};
    uint8_t* avioBuf = static_cast<uint8_t*>(av_malloc(kAvioBufSize));
    if (!avioBuf) {
        ::close(dupFd);
        out.error = "Out of memory allocating AVIO buffer.";
        return out;
    }

    AVIOContext* avioCtx = avio_alloc_context(
        avioBuf, kAvioBufSize, 0, &fdCtx, readFdPacket, nullptr, seekFdPacket
    );
    AVFormatContext* fmtCtx = avformat_alloc_context();
    if (!avioCtx || !fmtCtx) {
        if (avioCtx) {
            av_freep(&avioCtx->buffer);
            avio_context_free(&avioCtx);
        } else {
            av_free(avioBuf);
        }
        if (fmtCtx) avformat_free_context(fmtCtx);
        ::close(dupFd);
        out.error = "Failed to initialize FFmpeg contexts.";
        return out;
    }

    fmtCtx->pb = avioCtx;
    fmtCtx->flags |= AVFMT_FLAG_CUSTOM_IO;

    AVCodecContext* codecCtx = nullptr;
    AVPacket* pkt = nullptr;
    AVFrame* frame = nullptr;

    auto cleanup = [&]() {
        if (frame) av_frame_free(&frame);
        if (pkt) av_packet_free(&pkt);
        if (codecCtx) avcodec_free_context(&codecCtx);
        avformat_close_input(&fmtCtx);
        if (avioCtx) {
            av_freep(&avioCtx->buffer);
            avio_context_free(&avioCtx);
        }
        ::close(dupFd);
    };

    if (avformat_open_input(&fmtCtx, nullptr, nullptr, nullptr) < 0) {
        cleanup();
        out.error = "Unsupported or unreadable audio container.";
        return out;
    }

    if (avformat_find_stream_info(fmtCtx, nullptr) < 0) {
        cleanup();
        out.error = "Could not probe audio stream info.";
        return out;
    }

    int streamIdx = av_find_best_stream(fmtCtx, AVMEDIA_TYPE_AUDIO, -1, -1, nullptr, 0);
    if (streamIdx < 0) {
        cleanup();
        out.error = "No audio stream found in file.";
        return out;
    }

    AVStream* stream = fmtCtx->streams[streamIdx];
    const AVCodec* codec = avcodec_find_decoder(stream->codecpar->codec_id);
    if (!codec) {
        cleanup();
        out.error = "No FFmpeg decoder available for this codec.";
        return out;
    }

    codecCtx = avcodec_alloc_context3(codec);
    if (!codecCtx || avcodec_parameters_to_context(codecCtx, stream->codecpar) < 0 ||
        avcodec_open2(codecCtx, codec, nullptr) < 0) {
        cleanup();
        out.error = "Failed to open audio codec.";
        return out;
    }

    if (codecCtx->sample_rate <= 0 || codecCtx->ch_layout.nb_channels <= 0) {
        cleanup();
        out.error = "Invalid audio stream sample rate or channel count.";
        return out;
    }

    out.metadata.codecName = codec->name ? codec->name : "unknown";
    out.metadata.containerFormat = (fmtCtx->iformat && fmtCtx->iformat->name)
        ? fmtCtx->iformat->name : "unknown";
    const char* sfmtName = av_get_sample_fmt_name(codecCtx->sample_fmt);
    out.metadata.decodedSampleFormat = sfmtName ? sfmtName : "unknown";
    struct stat stBuf {};
    if (::fstat(dupFd, &stBuf) == 0 && stBuf.st_size > 0) {
        out.metadata.fileSizeBytes = static_cast<int64_t>(stBuf.st_size);
    } else {
        off_t endSz = ::lseek(dupFd, 0, SEEK_END);
        if (endSz > 0) out.metadata.fileSizeBytes = static_cast<int64_t>(endSz);
        ::lseek(dupFd, 0, SEEK_SET);
    }
    out.metadata.sampleRate = codecCtx->sample_rate;
    out.metadata.channels = codecCtx->ch_layout.nb_channels;
    out.metadata.bitRate = (stream->codecpar->bit_rate > 0)
        ? stream->codecpar->bit_rate : fmtCtx->bit_rate;
    out.metadata.isLosslessCodec = isLosslessCodecId(codec->id);

    int rawBits = stream->codecpar->bits_per_raw_sample;
    if (rawBits <= 0) {
        rawBits = av_get_bytes_per_sample(codecCtx->sample_fmt) * 8;
    }
    out.metadata.containerBits = std::clamp(rawBits, 8, 32);

    if (fmtCtx->duration > 0) {
        out.metadata.durationSeconds = static_cast<double>(fmtCtx->duration) / AV_TIME_BASE;
    }

    std::set<std::string> seenPairs;
    int lyricsTagIdx = -1;
    bool lyricsIsSynced = false;
    auto appendDictTags = [&](const AVDictionary* dict) {
        if (!dict) return;
        AVDictionaryEntry* entry = nullptr;
        while ((entry = av_dict_get(dict, "", entry, AV_DICT_IGNORE_SUFFIX)) != nullptr) {
            std::string key = entry->key ? entry->key : "";
            std::string val = entry->value ? entry->value : "";
            if (key.empty() || val.empty()) continue;

            std::string lowerKey = key;
            std::transform(lowerKey.begin(), lowerKey.end(), lowerKey.begin(),
                [](unsigned char ch) { return static_cast<char>(std::tolower(ch)); });

            const bool isLyricsKey = (
                lowerKey == "lyrics" ||
                lowerKey == "unsyncedlyrics" ||
                lowerKey == "unsynced lyrics" ||
                lowerKey == "unsynced_lyrics" ||
                lowerKey == "uslt" ||
                lowerKey == "sylt" ||
                lowerKey == "©lyr" ||
                lowerKey.rfind("lyrics-", 0) == 0 ||
                lowerKey.rfind("unsyncedlyrics", 0) == 0 ||
                lowerKey.rfind("uslt", 0) == 0
            );

            if (isLyricsKey) {
                key = "LYRICS";
                lowerKey = "lyrics";
                if (val.size() > 8192) {
                    val = val.substr(0, 8189) + "...";
                }
                const bool hasTimestamps = (val.find("[0") != std::string::npos);
                if (lyricsTagIdx >= 0) {
                    if (hasTimestamps && !lyricsIsSynced) {
                        out.metadata.metadataTags[lyricsTagIdx].second = std::move(val);
                        lyricsIsSynced = true;
                    }
                    continue;
                }
                lyricsTagIdx = static_cast<int>(out.metadata.metadataTags.size());
                lyricsIsSynced = hasTimestamps;
                out.metadata.metadataTags.emplace_back(std::move(key), std::move(val));
                continue;
            }

            if (lowerKey == "metadata_block_picture" || lowerKey == "apic" || lowerKey == "cover") {
                val = "[Embedded Image]";
            } else if (val.size() > 600) {
                val = val.substr(0, 597) + "...";
            }

            if (out.metadata.encoderTag.empty() &&
                (lowerKey == "encoder" || lowerKey == "tool" || lowerKey == "encoded_by" || lowerKey == "writing_library")) {
                out.metadata.encoderTag = val;
            }

            std::string dedup = lowerKey + "\n" + val;
            if (seenPairs.insert(dedup).second) {
                out.metadata.metadataTags.emplace_back(std::move(key), std::move(val));
            }
        }
    };
    if (!summaryOnly) {
        appendDictTags(fmtCtx->metadata);
        appendDictTags(stream->metadata);
    }

    FftEngine fft(fftSize, windowType);
    fft.beginStream(
        codecCtx->sample_rate,
        out.metadata.durationSeconds,
        summaryOnly ? 240 : 1080,
        summaryOnly ? 256 : 1440,
        summaryOnly
    );

    LoudnessAnalyzer loudnessAnalyzer;
    loudnessAnalyzer.reset(codecCtx->sample_rate, codecCtx->ch_layout.nb_channels);

    StereoAnalyzer stereoAnalyzer;
    if (!summaryOnly) {
        stereoAnalyzer.reset(
            codecCtx->sample_rate,
            codecCtx->ch_layout.nb_channels,
            out.metadata.durationSeconds
        );
    }

    pkt = av_packet_alloc();
    frame = av_frame_alloc();
    std::vector<float> frameMono;
    std::vector<float> frameLeft;
    std::vector<float> frameRight;
    uint64_t totalSamples = 0;
    constexpr int kBitSlices = 600;
    const uint64_t expectedTotalSamples = std::max<uint64_t>(
        1,
        (out.metadata.durationSeconds > 0.0 && codecCtx->sample_rate > 0)
            ? static_cast<uint64_t>(out.metadata.durationSeconds * codecCtx->sample_rate)
            : static_cast<uint64_t>(codecCtx->sample_rate) * 240ULL
    );
    std::vector<uint64_t> sliceSampleCount(kBitSlices, 0);
    std::vector<uint64_t> sliceOnesCount(kBitSlices * 32, 0);
    const int cBits = out.metadata.containerBits;

    // Optional RFC-1321 FLAC STREAMINFO MD5 integrity verification (full analysis only)
    bool verifyFlacMd5 = false;
    bool hasExpectedFlacMd5 = false;
    std::string expectedFlacMd5Hex;
    Md5Hasher flacMd5;
    std::vector<uint8_t> md5Buf;
    const int md5BytesPerSample = (cBits == 16 || cBits == 24 || cBits == 32) ? (cBits / 8) : 0;
    if (!summaryOnly && codecCtx->codec_id == AV_CODEC_ID_FLAC && md5BytesPerSample > 0) {
        const AVCodecParameters* cp = fmtCtx->streams[streamIdx]->codecpar;
        if (cp && cp->extradata && cp->extradata_size >= 34) {
            const int md5Off = (cp->extradata_size >= 42 && std::memcmp(cp->extradata, "fLaC", 4) == 0) ? 26 : 18;
            if (md5Off + 16 <= cp->extradata_size) {
                const uint8_t* rawMd5 = cp->extradata + md5Off;
                bool allZero = true;
                for (int i = 0; i < 16; ++i) {
                    if (rawMd5[i] != 0) { allZero = false; break; }
                }
                verifyFlacMd5 = true;
                if (!allZero) {
                    hasExpectedFlacMd5 = true;
                    expectedFlacMd5Hex = Md5Hasher::toHex(rawMd5);
                }
            }
        }
    }

    while (av_read_frame(fmtCtx, pkt) >= 0) {
        if (pkt->stream_index == streamIdx) {
            if (avcodec_send_packet(codecCtx, pkt) >= 0) {
                while (avcodec_receive_frame(codecCtx, frame) >= 0) {
                    const int chCount = std::max(1, frame->ch_layout.nb_channels);
                    const int targetCh = (channelMode == 2 && chCount >= 2) ? 1 : 0;
                    frameMono.resize(frame->nb_samples);
                    frameLeft.resize(frame->nb_samples);
                    frameRight.resize(frame->nb_samples);
                    if (verifyFlacMd5) {
                        md5Buf.resize(static_cast<size_t>(frame->nb_samples) * chCount * md5BytesPerSample);
                    }
                    size_t md5Pos = 0;
                    for (int i = 0; i < frame->nb_samples; ++i) {
                        float sL = readSampleAsFloat(frame, 0, i);
                        float sR = (chCount >= 2) ? readSampleAsFloat(frame, 1, i) : sL;
                        frameLeft[i] = sL;
                        frameRight[i] = sR;

                        if (verifyFlacMd5) {
                            for (int ch = 0; ch < chCount; ++ch) {
                                uint32_t rawU = static_cast<uint32_t>(readSampleAsRawInt(frame, ch, i, cBits));
                                for (int k = 0; k < md5BytesPerSample; ++k) {
                                    md5Buf[md5Pos++] = static_cast<uint8_t>((rawU >> (k * 8)) & 0xFFU);
                                }
                            }
                        }

                        if (channelMode == 1 || channelMode == 2) {
                            frameMono[i] = (targetCh == 1) ? sR : sL;
                        } else {
                            float mono = 0.0f;
                            for (int ch = 0; ch < chCount; ++ch) {
                                mono += readSampleAsFloat(frame, ch, i);
                            }
                            frameMono[i] = mono / static_cast<float>(chCount);
                        }
                        int32_t rawS = readSampleAsRawInt(frame, targetCh, i, cBits);
                        if (out.rawIntSamples.size() < 500000) {
                            out.rawIntSamples.push_back(rawS);
                        }
                        if (!summaryOnly) {
                            // Stride 8x into time-indexed PCM bit slices for ultra-fast live Bit-Activity meter
                            uint64_t absIdx = totalSamples + static_cast<uint64_t>(i);
                            if ((absIdx & 7ULL) == 0ULL) {
                                int slice = static_cast<int>(std::min<uint64_t>(
                                    kBitSlices - 1,
                                    (absIdx * kBitSlices) / expectedTotalSamples
                                ));
                                sliceSampleCount[slice]++;
                                uint32_t u = static_cast<uint32_t>(rawS);
                                size_t rowBase = static_cast<size_t>(slice) * 32;
                                for (int b = 0; b < cBits; ++b) {
                                    if ((u >> b) & 1U) {
                                        sliceOnesCount[rowBase + b]++;
                                    }
                                }
                            }
                        }
                    }
                    totalSamples += static_cast<uint64_t>(frame->nb_samples);
                    if (verifyFlacMd5 && md5Pos > 0) {
                        flacMd5.update(md5Buf.data(), md5Pos);
                    }
                    fft.pushStreamSamples(frameMono.data(), frameMono.size());
                    loudnessAnalyzer.pushFrames(
                        frameLeft.data(),
                        (chCount >= 2) ? frameRight.data() : nullptr,
                        frame->nb_samples
                    );
                    if (!summaryOnly) {
                        stereoAnalyzer.pushFrames(
                            frameLeft.data(),
                            (chCount >= 2) ? frameRight.data() : nullptr,
                            frame->nb_samples
                        );
                    }
                }
            }
        }
        av_packet_unref(pkt);
    }

    cleanup();
    if (totalSamples == 0) {
        out.error = "Decoded zero audio samples.";
        return out;
    }
    if (out.metadata.durationSeconds <= 0.0 && out.metadata.sampleRate > 0) {
        out.metadata.durationSeconds = static_cast<double>(totalSamples) / out.metadata.sampleRate;
    }
    out.metadata.totalSamples = totalSamples;
    if (verifyFlacMd5) {
        out.metadata.flacMd5Computed = flacMd5.finalizeHex();
        if (!hasExpectedFlacMd5) {
            out.metadata.flacMd5Status = 3; // Missing / all-zero header MD5
        } else {
            out.metadata.flacMd5Expected = expectedFlacMd5Hex;
            out.metadata.flacMd5Status = (out.metadata.flacMd5Computed == expectedFlacMd5Hex) ? 1 : 2;
        }
    }
    out.spectrogram = fft.finishStream();
    out.loudness = loudnessAnalyzer.finish();
    if (!summaryOnly) {
        out.stereo = stereoAnalyzer.finish();
        out.liveBitActivitySlices.assign(kBitSlices * 32, 0.0f);
        for (int s = 0; s < kBitSlices; ++s) {
            uint64_t cnt = sliceSampleCount[s];
            if (cnt == 0) continue;
            size_t rowBase = static_cast<size_t>(s) * 32;
            for (int b = 0; b < cBits; ++b) {
                double p1 = static_cast<double>(sliceOnesCount[rowBase + b]) / static_cast<double>(cnt);
                out.liveBitActivitySlices[rowBase + b] = static_cast<float>(2.0 * std::min(p1, 1.0 - p1));
            }
        }
    }
    return out;
}

namespace {

class AudioMonoStream {
public:
    AudioMonoStream() = default;
    ~AudioMonoStream() { close(); }

    AudioMonoStream(const AudioMonoStream&) = delete;
    AudioMonoStream& operator=(const AudioMonoStream&) = delete;

    bool open(int fd, std::string& outError) {
        close();
        dupFd_ = ::dup(fd);
        if (dupFd_ < 0) {
            outError = "Failed to duplicate file descriptor.";
            return false;
        }
        ::lseek(dupFd_, 0, SEEK_SET);
        fdCtx_.fd = dupFd_;

        uint8_t* avioBuf = static_cast<uint8_t*>(av_malloc(kAvioBufSize));
        if (!avioBuf) {
            outError = "Out of memory allocating AVIO buffer.";
            close();
            return false;
        }
        avioCtx_ = avio_alloc_context(
            avioBuf, kAvioBufSize, 0, &fdCtx_, readFdPacket, nullptr, seekFdPacket
        );
        fmtCtx_ = avformat_alloc_context();
        if (!avioCtx_ || !fmtCtx_) {
            if (!avioCtx_) av_free(avioBuf);
            outError = "Failed to initialize FFmpeg contexts.";
            close();
            return false;
        }
        fmtCtx_->pb = avioCtx_;
        fmtCtx_->flags |= AVFMT_FLAG_CUSTOM_IO;

        if (avformat_open_input(&fmtCtx_, nullptr, nullptr, nullptr) < 0 ||
            avformat_find_stream_info(fmtCtx_, nullptr) < 0) {
            outError = "Unsupported or unreadable audio file.";
            close();
            return false;
        }

        streamIdx_ = av_find_best_stream(fmtCtx_, AVMEDIA_TYPE_AUDIO, -1, -1, nullptr, 0);
        if (streamIdx_ < 0) {
            outError = "No audio stream found.";
            close();
            return false;
        }

        AVStream* stream = fmtCtx_->streams[streamIdx_];
        const AVCodec* codec = avcodec_find_decoder(stream->codecpar->codec_id);
        if (!codec) {
            outError = "No FFmpeg decoder available.";
            close();
            return false;
        }

        codecCtx_ = avcodec_alloc_context3(codec);
        if (!codecCtx_ || avcodec_parameters_to_context(codecCtx_, stream->codecpar) < 0 ||
            avcodec_open2(codecCtx_, codec, nullptr) < 0) {
            outError = "Failed to open audio codec.";
            close();
            return false;
        }

        pkt_ = av_packet_alloc();
        frame_ = av_frame_alloc();
        if (!pkt_ || !frame_) {
            outError = "Failed to allocate FFmpeg frame buffers.";
            close();
            return false;
        }

        sampleRate_ = codecCtx_->sample_rate;
        if (fmtCtx_->duration > 0) {
            durationSec_ = static_cast<double>(fmtCtx_->duration) / AV_TIME_BASE;
        }
        return true;
    }

    bool initResampler(int32_t targetSampleRate, int32_t channelMode) {
        channelMode_ = std::clamp(channelMode, 0, 2);
        AVChannelLayout outLayout = (channelMode_ == 0)
            ? AVChannelLayout(AV_CHANNEL_LAYOUT_MONO)
            : AVChannelLayout(AV_CHANNEL_LAYOUT_STEREO);
        if (swr_alloc_set_opts2(
                &swrCtx_,
                &outLayout, AV_SAMPLE_FMT_FLT, targetSampleRate,
                &codecCtx_->ch_layout, codecCtx_->sample_fmt, codecCtx_->sample_rate,
                0, nullptr) < 0 || !swrCtx_ || swr_init(swrCtx_) < 0) {
            return false;
        }
        return true;
    }

    // Appends decoded & resampled float samples into `out`. Returns false at clean EOF.
    bool readMoreSamples(std::vector<float>& out, size_t minWanted) {
        if (eof_) return false;
        const size_t initialSize = out.size();
        const int outChannels = (channelMode_ == 0) ? 1 : 2;
        const int targetCh = (channelMode_ == 2) ? 1 : 0;

        auto convertFrame = [&](AVFrame* f) {
            int maxOut = std::max(64, swr_get_out_samples(swrCtx_, f ? f->nb_samples : 0));
            scratch_.resize(static_cast<size_t>(maxOut) * static_cast<size_t>(outChannels));
            uint8_t* outPtr[1] = { reinterpret_cast<uint8_t*>(scratch_.data()) };
            int got = swr_convert(
                swrCtx_, outPtr, maxOut,
                f ? const_cast<const uint8_t**>(f->extended_data) : nullptr,
                f ? f->nb_samples : 0
            );
            if (got > 0) {
                if (outChannels == 1) {
                    out.insert(out.end(), scratch_.data(), scratch_.data() + got);
                } else {
                    out.reserve(out.size() + static_cast<size_t>(got));
                    for (int i = 0; i < got; ++i) {
                        out.push_back(scratch_[i * 2 + targetCh]);
                    }
                }
            }
        };

        while (out.size() - initialSize < minWanted && !eof_) {
            if (!flushingDecoder_) {
                int r = av_read_frame(fmtCtx_, pkt_);
                if (r < 0) {
                    avcodec_send_packet(codecCtx_, nullptr);
                    flushingDecoder_ = true;
                } else {
                    if (pkt_->stream_index == streamIdx_) {
                        avcodec_send_packet(codecCtx_, pkt_);
                    }
                    av_packet_unref(pkt_);
                }
            }

            while (avcodec_receive_frame(codecCtx_, frame_) >= 0) {
                convertFrame(frame_);
                av_frame_unref(frame_);
            }

            if (flushingDecoder_) {
                size_t before = out.size();
                convertFrame(nullptr);
                if (out.size() == before) {
                    eof_ = true;
                }
            }
        }
        return out.size() > initialSize;
    }

    int32_t sampleRate() const { return sampleRate_; }
    double durationSeconds() const { return durationSec_; }

    void close() {
        if (swrCtx_) swr_free(&swrCtx_);
        if (frame_) av_frame_free(&frame_);
        if (pkt_) av_packet_free(&pkt_);
        if (codecCtx_) avcodec_free_context(&codecCtx_);
        if (fmtCtx_) avformat_close_input(&fmtCtx_);
        if (avioCtx_) {
            av_freep(&avioCtx_->buffer);
            avio_context_free(&avioCtx_);
        }
        if (dupFd_ >= 0) {
            ::close(dupFd_);
            dupFd_ = -1;
        }
    }

private:
    int dupFd_ = -1;
    FdContext fdCtx_{-1};
    AVIOContext* avioCtx_ = nullptr;
    AVFormatContext* fmtCtx_ = nullptr;
    AVCodecContext* codecCtx_ = nullptr;
    SwrContext* swrCtx_ = nullptr;
    AVPacket* pkt_ = nullptr;
    AVFrame* frame_ = nullptr;
    int streamIdx_ = -1;
    int32_t channelMode_ = 0;
    int32_t sampleRate_ = 0;
    double durationSec_ = 0.0;
    bool flushingDecoder_ = false;
    bool eof_ = false;
    std::vector<float> scratch_;
};

} // namespace

NullTestReport FfmpegDecoder::compareFds(
    int fdA,
    int fdB,
    int32_t fftSize,
    WindowType windowType,
    int32_t channelMode,
    const std::string& diffFloatPath
) const {
    NullTestReport report;

    int32_t targetSr = 44100;
    double estDur = 0.0;
    AlignmentResult align;

    // Pass 1: probe sample rates & capture up to 30 seconds lead-in for alignment
    {
        AudioMonoStream streamA;
        AudioMonoStream streamB;
        std::string err;
        if (!streamA.open(fdA, err)) {
            report.error = "File A: " + err;
            return report;
        }
        if (!streamB.open(fdB, err)) {
            report.error = "File B: " + err;
            return report;
        }

        targetSr = std::max(streamA.sampleRate(), streamB.sampleRate());
        if (targetSr <= 0) targetSr = 44100;
        estDur = std::min(streamA.durationSeconds(), streamB.durationSeconds());

        if (!streamA.initResampler(targetSr, channelMode) || !streamB.initResampler(targetSr, channelMode)) {
            report.error = "Failed to initialize audio resampler.";
            return report;
        }

        const size_t leadTargetSamples = static_cast<size_t>(targetSr) * 30;
        std::vector<float> leadA;
        std::vector<float> leadB;
        leadA.reserve(leadTargetSamples + 16384);
        leadB.reserve(leadTargetSamples + 16384);

        while (leadA.size() < leadTargetSamples && streamA.readMoreSamples(leadA, 16384)) {}
        while (leadB.size() < leadTargetSamples && streamB.readMoreSamples(leadB, 16384)) {}
        if (leadA.size() > leadTargetSamples) leadA.resize(leadTargetSamples);
        if (leadB.size() > leadTargetSamples) leadB.resize(leadTargetSamples);

        align = NullTestEngine::findBestAlignment(leadA, leadB, targetSr);
    }

    // Pass 2: stream aligned tracks into NullTestSession
    {
        AudioMonoStream streamA;
        AudioMonoStream streamB;
        std::string err;
        if (!streamA.open(fdA, err) || !streamB.open(fdB, err)) {
            report.error = "Failed to reopen audio streams for difference pass.";
            return report;
        }
        if (!streamA.initResampler(targetSr, channelMode) || !streamB.initResampler(targetSr, channelMode)) {
            report.error = "Failed to initialize resampler for difference pass.";
            return report;
        }

        const uint64_t skipA = static_cast<uint64_t>(std::max<int64_t>(0, align.lagSamples));
        const uint64_t skipB = static_cast<uint64_t>(std::max<int64_t>(0, -align.lagSamples));
        const double offsetSec = static_cast<double>(std::max(skipA, skipB)) / targetSr;
        const double overlapEst = std::max(0.0, estDur - offsetSec);

        NullTestSession session;
        session.begin(targetSr, overlapEst, fftSize, windowType, align, diffFloatPath);

        std::vector<float> bufA;
        std::vector<float> bufB;
        size_t posA = 0;
        size_t posB = 0;
        uint64_t skippedA = 0;
        uint64_t skippedB = 0;
        bool eofA = false;
        bool eofB = false;

        auto discardSkipped = [](
            AudioMonoStream& stream,
            std::vector<float>& buf,
            size_t& pos,
            uint64_t targetSkip,
            uint64_t& skipped,
            bool& eof
        ) {
            while (skipped < targetSkip && !eof) {
                if (pos >= buf.size()) {
                    buf.clear();
                    pos = 0;
                    if (!stream.readMoreSamples(buf, 16384)) {
                        eof = true;
                        break;
                    }
                }
                size_t avail = buf.size() - pos;
                size_t take = static_cast<size_t>(std::min<uint64_t>(avail, targetSkip - skipped));
                pos += take;
                skipped += take;
            }
        };

        discardSkipped(streamA, bufA, posA, skipA, skippedA, eofA);
        discardSkipped(streamB, bufB, posB, skipB, skippedB, eofB);

        while (!eofA && !eofB) {
            if (posA >= bufA.size()) {
                bufA.clear();
                posA = 0;
                if (!streamA.readMoreSamples(bufA, 16384)) {
                    eofA = true;
                    break;
                }
            }
            if (posB >= bufB.size()) {
                bufB.clear();
                posB = 0;
                if (!streamB.readMoreSamples(bufB, 16384)) {
                    eofB = true;
                    break;
                }
            }

            size_t availA = bufA.size() - posA;
            size_t availB = bufB.size() - posB;
            size_t n = std::min(availA, availB);
            if (n > 0) {
                session.pushAlignedSamples(bufA.data() + posA, bufB.data() + posB, n);
                posA += n;
                posB += n;
            }
        }

        report = session.finish();
    }

    return report;
}

WaveWindowData FfmpegDecoder::extractWaveWindowFromFd(
    int fd,
    double centerSec,
    int32_t windowSamples,
    int32_t channelMode
) const {
    WaveWindowData out;
    if (fd < 0) {
        out.error = "Invalid file descriptor.";
        return out;
    }
    const int32_t winLen = std::clamp(windowSamples, 32, 1024);
    const double targetSec = std::max(0.0, centerSec);

    FdContext fdCtx{fd};
    ::lseek(fd, 0, SEEK_SET);
    auto* avioBuf = static_cast<unsigned char*>(av_malloc(kAvioBufSize));
    if (!avioBuf) {
        out.error = "Out of memory.";
        return out;
    }
    AVIOContext* avioCtx = avio_alloc_context(
        avioBuf, kAvioBufSize, 0, &fdCtx, readFdPacket, nullptr, seekFdPacket
    );
    AVFormatContext* fmtCtx = avformat_alloc_context();
    AVCodecContext* codecCtx = nullptr;
    AVPacket* pkt = nullptr;
    AVFrame* frame = nullptr;

    auto cleanup = [&]() {
        if (frame) av_frame_free(&frame);
        if (pkt) av_packet_free(&pkt);
        if (codecCtx) avcodec_free_context(&codecCtx);
        if (fmtCtx) {
            avformat_close_input(&fmtCtx);
        }
        if (avioCtx) {
            av_freep(&avioCtx->buffer);
            avio_context_free(&avioCtx);
        }
    };

    if (!avioCtx || !fmtCtx) {
        cleanup();
        out.error = "Failed to initialize audio context.";
        return out;
    }
    fmtCtx->pb = avioCtx;
    fmtCtx->flags |= AVFMT_FLAG_CUSTOM_IO;

    if (avformat_open_input(&fmtCtx, nullptr, nullptr, nullptr) < 0 ||
        avformat_find_stream_info(fmtCtx, nullptr) < 0) {
        cleanup();
        out.error = "Failed to open audio stream.";
        return out;
    }

    const AVCodec* codec = nullptr;
    int streamIdx = av_find_best_stream(fmtCtx, AVMEDIA_TYPE_AUDIO, -1, -1, &codec, 0);
    if (streamIdx < 0 || !codec) {
        cleanup();
        out.error = "No audio stream found.";
        return out;
    }

    codecCtx = avcodec_alloc_context3(codec);
    if (!codecCtx || avcodec_parameters_to_context(codecCtx, fmtCtx->streams[streamIdx]->codecpar) < 0 ||
        avcodec_open2(codecCtx, codec, nullptr) < 0) {
        cleanup();
        out.error = "Failed to open audio decoder.";
        return out;
    }

    const int32_t sr = std::max(8000, codecCtx->sample_rate);
    const int chCount = std::max(1, codecCtx->ch_layout.nb_channels);
    out.sampleRate = sr;

    // Seek slightly before target so decoder bit-reservoir & FIR guard samples settle cleanly
    constexpr int32_t kFirPad = 16;
    const double preRollSec = std::max(0.0, targetSec - 0.10);
    const AVRational tb = fmtCtx->streams[streamIdx]->time_base;
    if (preRollSec > 0.0 && tb.num > 0 && tb.den > 0) {
        int64_t seekTs = av_rescale_q(
            static_cast<int64_t>(preRollSec * AV_TIME_BASE),
            AV_TIME_BASE_Q,
            tb
        );
        av_seek_frame(fmtCtx, streamIdx, seekTs, AVSEEK_FLAG_BACKWARD);
        avcodec_flush_buffers(codecCtx);
    }

    const int64_t targetFrame = static_cast<int64_t>(std::llround(targetSec * sr));
    const int64_t winStartFrame = std::max<int64_t>(0, targetFrame - (winLen / 2));
    const int64_t capStartFrame = std::max<int64_t>(0, winStartFrame - kFirPad);
    const int64_t capEndFrame = winStartFrame + winLen + kFirPad;

    std::vector<float> capL;
    std::vector<float> capR;
    capL.reserve(static_cast<size_t>(capEndFrame - capStartFrame + 16));
    capR.reserve(static_cast<size_t>(capEndFrame - capStartFrame + 16));

    int64_t decodedFramePos = -1;
    pkt = av_packet_alloc();
    frame = av_frame_alloc();
    bool done = false;

    while (!done && av_read_frame(fmtCtx, pkt) >= 0) {
        if (pkt->stream_index == streamIdx && avcodec_send_packet(codecCtx, pkt) >= 0) {
            while (!done && avcodec_receive_frame(codecCtx, frame) >= 0) {
                if (decodedFramePos < 0) {
                    if (frame->best_effort_timestamp != AV_NOPTS_VALUE && tb.num > 0 && tb.den > 0) {
                        double ptsSec = static_cast<double>(frame->best_effort_timestamp) * av_q2d(tb);
                        decodedFramePos = std::max<int64_t>(0, static_cast<int64_t>(std::llround(ptsSec * sr)));
                    } else {
                        decodedFramePos = static_cast<int64_t>(std::llround(preRollSec * sr));
                    }
                }
                const int64_t fStart = decodedFramePos;
                const int64_t fEnd = decodedFramePos + frame->nb_samples;
                if (fEnd > capStartFrame && fStart < capEndFrame) {
                    for (int i = 0; i < frame->nb_samples; ++i) {
                        int64_t absF = fStart + i;
                        if (absF >= capStartFrame && absF < capEndFrame) {
                            float sL = readSampleAsFloat(frame, 0, i);
                            float sR = (chCount >= 2) ? readSampleAsFloat(frame, 1, i) : sL;
                            capL.push_back(sL);
                            capR.push_back(sR);
                        }
                    }
                }
                decodedFramePos = fEnd;
                if (decodedFramePos >= capEndFrame) {
                    done = true;
                }
            }
        }
        av_packet_unref(pkt);
    }

    cleanup();

    if (capL.size() < static_cast<size_t>(kFirPad * 2 + 16)) {
        out.error = "Unable to decode enough samples at that timestamp.";
        return out;
    }

    // Choose channel: explicit L/R or whichever channel holds the larger peak in Auto/Mix mode
    int useRight = 0;
    if (chCount == 1) {
        out.channelLabel = "Mono";
    } else if (channelMode == 1) {
        useRight = 0;
        out.channelLabel = "L";
    } else if (channelMode == 2) {
        useRight = 1;
        out.channelLabel = "R";
    } else {
        float peakL = 0.0f, peakR = 0.0f;
        for (size_t i = 0; i < capL.size(); ++i) {
            peakL = std::max(peakL, std::abs(capL[i]));
            peakR = std::max(peakR, std::abs(capR[i]));
        }
        useRight = (peakR > peakL) ? 1 : 0;
        out.channelLabel = (useRight == 1) ? "R" : "L";
    }

    const std::vector<float>& chosen = (useRight == 1) ? capR : capL;
    const size_t padLeft = std::min<size_t>(
        static_cast<size_t>(winStartFrame - capStartFrame),
        chosen.size()
    );
    const size_t avail = (chosen.size() > padLeft)
        ? (chosen.size() - padLeft)
        : 0;
    const size_t outCount = std::min<size_t>(winLen, avail);
    if (outCount == 0) {
        out.error = "Window out of bounds.";
        return out;
    }

    out.startSec = static_cast<double>(winStartFrame) / static_cast<double>(sr);
    out.rawSamples.assign(chosen.begin() + padLeft, chosen.begin() + padLeft + outCount);
    out.reconstructed4x = LoudnessAnalyzer::reconstruct4xFir(chosen, padLeft, outCount);
    return out;
}

LivePcmDecoder::~LivePcmDecoder() {
    close();
}

void LivePcmDecoder::close() {
    auto* frame = static_cast<AVFrame*>(frame_);
    auto* pkt = static_cast<AVPacket*>(pkt_);
    auto* codecCtx = static_cast<AVCodecContext*>(codecCtx_);
    auto* fmtCtx = static_cast<AVFormatContext*>(fmtCtx_);
    auto* avioCtx = static_cast<AVIOContext*>(avioCtx_);

    if (frame) av_frame_free(&frame);
    if (pkt) av_packet_free(&pkt);
    if (codecCtx) avcodec_free_context(&codecCtx);
    if (fmtCtx) avformat_close_input(&fmtCtx);
    if (avioCtx) {
        if (avioCtx->opaque) {
            delete static_cast<FdContext*>(avioCtx->opaque);
            avioCtx->opaque = nullptr;
        }
        av_freep(&avioCtx->buffer);
        avio_context_free(&avioCtx);
    }
    if (fd_ >= 0) {
        ::close(fd_);
        fd_ = -1;
    }
    frame_ = nullptr;
    pkt_ = nullptr;
    codecCtx_ = nullptr;
    fmtCtx_ = nullptr;
    avioCtx_ = nullptr;
    streamIdx_ = -1;
    frameReadPos_ = 0;
    hasPendingFrame_ = false;
    eof_ = false;
}

bool LivePcmDecoder::openFd(int dupFd, int32_t& outSampleRate, int32_t& outChannels, int64_t& outDurationMs) {
    close();
    if (dupFd < 0) return false;
    fd_ = dupFd;
    ::lseek(fd_, 0, SEEK_SET);

    auto* fdCtx = new FdContext{fd_};
    auto* avioBuf = static_cast<unsigned char*>(av_malloc(kAvioBufSize));
    if (!avioBuf) {
        delete fdCtx;
        close();
        return false;
    }
    auto* avioCtx = avio_alloc_context(
        avioBuf, kAvioBufSize, 0, fdCtx, readFdPacket, nullptr, seekFdPacket
    );
    auto* fmtCtx = avformat_alloc_context();
    if (!avioCtx || !fmtCtx) {
        if (avioCtx) {
            av_freep(&avioCtx->buffer);
            avio_context_free(&avioCtx);
        } else {
            av_free(avioBuf);
        }
        delete fdCtx;
        if (fmtCtx) avformat_free_context(fmtCtx);
        ::close(fd_);
        fd_ = -1;
        return false;
    }
    avioCtx_ = avioCtx;
    fmtCtx_ = fmtCtx;
    fmtCtx->pb = avioCtx;
    fmtCtx->flags |= AVFMT_FLAG_CUSTOM_IO;

    if (avformat_open_input(&fmtCtx, nullptr, nullptr, nullptr) < 0) {
        fmtCtx_ = nullptr;
        close();
        return false;
    }
    fmtCtx_ = fmtCtx;
    if (avformat_find_stream_info(fmtCtx, nullptr) < 0) {
        close();
        return false;
    }

    const AVCodec* codec = nullptr;
    streamIdx_ = av_find_best_stream(fmtCtx, AVMEDIA_TYPE_AUDIO, -1, -1, &codec, 0);
    if (streamIdx_ < 0 || !codec) {
        close();
        return false;
    }

    auto* codecCtx = avcodec_alloc_context3(codec);
    if (!codecCtx || avcodec_parameters_to_context(codecCtx, fmtCtx->streams[streamIdx_]->codecpar) < 0 ||
        avcodec_open2(codecCtx, codec, nullptr) < 0) {
        if (codecCtx) avcodec_free_context(&codecCtx);
        close();
        return false;
    }
    codecCtx_ = codecCtx;
    pkt_ = av_packet_alloc();
    frame_ = av_frame_alloc();
    sampleRate_ = std::max(8000, codecCtx->sample_rate);
    channels_ = std::max(1, codecCtx->ch_layout.nb_channels);

    double durSec = 0.0;
    const AVStream* st = fmtCtx->streams[streamIdx_];
    if (st->duration != AV_NOPTS_VALUE && st->time_base.num > 0 && st->time_base.den > 0) {
        durSec = static_cast<double>(st->duration) * av_q2d(st->time_base);
    } else if (fmtCtx->duration > 0) {
        durSec = static_cast<double>(fmtCtx->duration) / static_cast<double>(AV_TIME_BASE);
    }
    outSampleRate = sampleRate_;
    outChannels = channels_;
    outDurationMs = static_cast<int64_t>(std::max(0.0, durSec * 1000.0));
    return true;
}

bool LivePcmDecoder::seekMs(int64_t targetMs) {
    auto* fmtCtx = static_cast<AVFormatContext*>(fmtCtx_);
    auto* codecCtx = static_cast<AVCodecContext*>(codecCtx_);
    auto* frame = static_cast<AVFrame*>(frame_);
    if (!fmtCtx || !codecCtx || streamIdx_ < 0) return false;

    const int64_t safeMs = std::max<int64_t>(0, targetMs);
    const AVRational tb = fmtCtx->streams[streamIdx_]->time_base;
    int64_t seekTs = (tb.num > 0 && tb.den > 0)
        ? av_rescale_q(safeMs * 1000LL, AV_TIME_BASE_Q, tb)
        : 0;
    if (av_seek_frame(fmtCtx, streamIdx_, seekTs, AVSEEK_FLAG_BACKWARD) < 0) {
        return false;
    }
    avcodec_flush_buffers(codecCtx);
    if (frame) av_frame_unref(frame);
    frameReadPos_ = 0;
    hasPendingFrame_ = false;
    eof_ = false;
    return true;
}

int32_t LivePcmDecoder::readInterleavedStereo(float* outBuf, int32_t maxFrames) {
    auto* fmtCtx = static_cast<AVFormatContext*>(fmtCtx_);
    auto* codecCtx = static_cast<AVCodecContext*>(codecCtx_);
    auto* pkt = static_cast<AVPacket*>(pkt_);
    auto* frame = static_cast<AVFrame*>(frame_);
    if (!fmtCtx || !codecCtx || !pkt || !frame || !outBuf || maxFrames <= 0 || eof_) {
        return 0;
    }

    int32_t written = 0;
    while (written < maxFrames) {
        if (hasPendingFrame_) {
            const int chCount = std::max(1, frame->ch_layout.nb_channels);
            while (frameReadPos_ < frame->nb_samples && written < maxFrames) {
                float l = readSampleAsFloat(frame, 0, frameReadPos_);
                float r = (chCount >= 2) ? readSampleAsFloat(frame, 1, frameReadPos_) : l;
                outBuf[written * 2] = l;
                outBuf[written * 2 + 1] = r;
                written++;
                frameReadPos_++;
            }
            if (frameReadPos_ >= frame->nb_samples) {
                av_frame_unref(frame);
                hasPendingFrame_ = false;
                frameReadPos_ = 0;
            }
            if (written >= maxFrames) break;
        }

        int recv = avcodec_receive_frame(codecCtx, frame);
        if (recv == 0) {
            hasPendingFrame_ = true;
            frameReadPos_ = 0;
            continue;
        }

        if (av_read_frame(fmtCtx, pkt) >= 0) {
            if (pkt->stream_index == streamIdx_) {
                avcodec_send_packet(codecCtx, pkt);
            }
            av_packet_unref(pkt);
        } else {
            // Drain decoder
            avcodec_send_packet(codecCtx, nullptr);
            if (avcodec_receive_frame(codecCtx, frame) == 0) {
                hasPendingFrame_ = true;
                frameReadPos_ = 0;
            } else {
                eof_ = true;
                break;
            }
        }
    }
    return written;
}

} // namespace qaudio
