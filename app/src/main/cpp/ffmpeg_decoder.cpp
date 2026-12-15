#include "ffmpeg_decoder.h"

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/dict.h>
#include <libavutil/opt.h>
#include <libavutil/samplefmt.h>
}

#include <algorithm>
#include <cmath>
#include <cstring>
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
    int32_t channelMode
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

    out.metadata.codecName = codec->name ? codec->name : "unknown";
    out.metadata.containerFormat = (fmtCtx->iformat && fmtCtx->iformat->name)
        ? fmtCtx->iformat->name : "unknown";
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

    if (AVDictionaryEntry* tag = av_dict_get(fmtCtx->metadata, "encoder", nullptr, 0)) {
        out.metadata.encoderTag = tag->value ? tag->value : "";
    } else if (AVDictionaryEntry* stag = av_dict_get(stream->metadata, "encoder", nullptr, 0)) {
        out.metadata.encoderTag = stag->value ? stag->value : "";
    }

    FftEngine fft(fftSize, windowType);
    fft.beginStream(
        codecCtx->sample_rate,
        out.metadata.durationSeconds,
        1080,
        1440
    );

    LoudnessAnalyzer loudnessAnalyzer;
    loudnessAnalyzer.reset(codecCtx->sample_rate, codecCtx->ch_layout.nb_channels);

    StereoAnalyzer stereoAnalyzer;
    stereoAnalyzer.reset(
        codecCtx->sample_rate,
        codecCtx->ch_layout.nb_channels,
        out.metadata.durationSeconds
    );

    pkt = av_packet_alloc();
    frame = av_frame_alloc();
    std::vector<float> frameMono;
    std::vector<float> frameLeft;
    std::vector<float> frameRight;
    uint64_t totalSamples = 0;

    while (av_read_frame(fmtCtx, pkt) >= 0) {
        if (pkt->stream_index == streamIdx) {
            if (avcodec_send_packet(codecCtx, pkt) >= 0) {
                while (avcodec_receive_frame(codecCtx, frame) >= 0) {
                    const int chCount = std::max(1, frame->ch_layout.nb_channels);
                    const int targetCh = (channelMode == 2 && chCount >= 2) ? 1 : 0;
                    frameMono.resize(frame->nb_samples);
                    frameLeft.resize(frame->nb_samples);
                    frameRight.resize(frame->nb_samples);
                    for (int i = 0; i < frame->nb_samples; ++i) {
                        float sL = readSampleAsFloat(frame, 0, i);
                        float sR = (chCount >= 2) ? readSampleAsFloat(frame, 1, i) : sL;
                        frameLeft[i] = sL;
                        frameRight[i] = sR;

                        if (channelMode == 1 || channelMode == 2) {
                            frameMono[i] = (targetCh == 1) ? sR : sL;
                        } else {
                            float mono = 0.0f;
                            for (int ch = 0; ch < chCount; ++ch) {
                                mono += readSampleAsFloat(frame, ch, i);
                            }
                            frameMono[i] = mono / static_cast<float>(chCount);
                        }
                        if (out.rawIntSamples.size() < 500000) {
                            out.rawIntSamples.push_back(
                                readSampleAsRawInt(frame, targetCh, i, out.metadata.containerBits)
                            );
                        }
                    }
                    totalSamples += static_cast<uint64_t>(frame->nb_samples);
                    fft.pushStreamSamples(frameMono.data(), frameMono.size());
                    loudnessAnalyzer.pushFrames(
                        frameLeft.data(),
                        (chCount >= 2) ? frameRight.data() : nullptr,
                        frame->nb_samples
                    );
                    stereoAnalyzer.pushFrames(
                        frameLeft.data(),
                        (chCount >= 2) ? frameRight.data() : nullptr,
                        frame->nb_samples
                    );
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
    out.spectrogram = fft.finishStream();
    out.loudness = loudnessAnalyzer.finish();
    out.stereo = stereoAnalyzer.finish();
    return out;
}

} // namespace qaudio
