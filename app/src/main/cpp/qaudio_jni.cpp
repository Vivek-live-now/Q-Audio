#include <jni.h>

#include "bitdepth_analyzer.h"
#include "cutoff_detector.h"
#include "fft_engine.h"
#include "ffmpeg_decoder.h"

#include <algorithm>
#include <mutex>
#include <string>
#include <unistd.h>

extern "C" JNIEXPORT jobject JNICALL
Java_com_qaudio_nativebridge_NativeAudioEngine_analyzeFd(
    JNIEnv* env,
    jobject /* thiz */,
    jint fd,
    jint fftSize,
    jint windowType,
    jint channelMode,
    jboolean summaryOnly
) {
    qaudio::WindowType win = (windowType == 1)
        ? qaudio::WindowType::BLACKMAN_HARRIS
        : qaudio::WindowType::HANN;

    const bool isSummary = (summaryOnly == JNI_TRUE);
    qaudio::FfmpegDecoder decoder;
    qaudio::DecodedAnalysisInput decoded = decoder.decodeAndAnalyzeFromFd(
        fd, fftSize, win, channelMode, isSummary
    );

    jclass resultCls = env->FindClass("com/qaudio/nativebridge/NativeAnalysisResult");
    jmethodID ctor = env->GetMethodID(
        resultCls,
        "<init>",
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;"
        "IIIDJZIIZ[FIIFFFLjava/lang/String;[F[F[F"
        "FFFFFFFIIFFFFZZLjava/lang/String;[F"
        "Ljava/lang/String;JJFFIIFFII[Ljava/lang/String;[F[F[FLjava/lang/String;[D[I[F[F[F[FII[FII[B)V"
    );

    jclass stringCls = env->FindClass("java/lang/String");

    auto sanitizeUtf8 = [](const std::string& input) -> std::string {
        std::string out;
        out.reserve(input.size());
        size_t i = 0;
        const size_t n = input.size();
        while (i < n) {
            unsigned char c = static_cast<unsigned char>(input[i]);
            if (c < 0x80) {
                if (c != '\0') out.push_back(static_cast<char>(c));
                ++i;
            } else if ((c & 0xE0) == 0xC0 && i + 1 < n &&
                       (static_cast<unsigned char>(input[i + 1]) & 0xC0) == 0x80 && c >= 0xC2) {
                out.push_back(input[i]);
                out.push_back(input[i + 1]);
                i += 2;
            } else if ((c & 0xF0) == 0xE0 && i + 2 < n &&
                       (static_cast<unsigned char>(input[i + 1]) & 0xC0) == 0x80 &&
                       (static_cast<unsigned char>(input[i + 2]) & 0xC0) == 0x80) {
                out.push_back(input[i]);
                out.push_back(input[i + 1]);
                out.push_back(input[i + 2]);
                i += 3;
            } else if ((c & 0xF8) == 0xF0 && i + 3 < n &&
                       (static_cast<unsigned char>(input[i + 1]) & 0xC0) == 0x80 &&
                       (static_cast<unsigned char>(input[i + 2]) & 0xC0) == 0x80 &&
                       (static_cast<unsigned char>(input[i + 3]) & 0xC0) == 0x80) {
                // Skip 4-byte UTF-8 safely (NewStringUTF expects Modified UTF-8, replace >BMP with '?')
                out.push_back('?');
                i += 4;
            } else {
                out.push_back('?');
                ++i;
            }
        }
        return out;
    };

    auto makeStr = [&](const std::string& s) {
        return env->NewStringUTF(sanitizeUtf8(s).c_str());
    };

    if (!decoded.error.empty()) {
        return env->NewObject(
            resultCls, ctor,
            makeStr(decoded.error),
            makeStr(""), makeStr(""), makeStr(""),
            0, 0, 0, 0.0, static_cast<jlong>(0), JNI_FALSE,
            5, 0, JNI_FALSE,
            env->NewFloatArray(0),
            0, 0, 0.0f, 0.0f, 0.0f,
            makeStr(decoded.error),
            env->NewFloatArray(0),
            env->NewFloatArray(0),
            env->NewFloatArray(0),
            -70.0f, -70.0f, 0.0f, -120.0f, -120.0f, -120.0f, 0.0f,
            0, 0,
            1.0f, 1.0f, 0.0f, 0.0f,
            JNI_FALSE, JNI_FALSE,
            makeStr(""),
            env->NewFloatArray(0),
            makeStr(""),
            static_cast<jlong>(0),
            static_cast<jlong>(0),
            -120.0f, -120.0f, 0, 0,
            -120.0f, -120.0f, 0, 0,
            env->NewObjectArray(0, stringCls, nullptr),
            env->NewFloatArray(0),
            env->NewFloatArray(0),
            env->NewFloatArray(0),
            makeStr(""),
            env->NewDoubleArray(0),
            env->NewIntArray(0),
            env->NewFloatArray(0),
            env->NewFloatArray(0),
            env->NewFloatArray(0),
            env->NewFloatArray(0),
            0,
            0,
            env->NewFloatArray(0),
            0,
            0,
            env->NewByteArray(0)
        );
    }

    const qaudio::SpectrogramData& spec = decoded.spectrogram;

    qaudio::CutoffDetector cutoffDetector;
    qaudio::CutoffAnalysis cutoff = cutoffDetector.analyze(
        spec,
        decoded.metadata.sampleRate,
        decoded.metadata.isLosslessCodec
    );

    qaudio::BitDepthAnalyzer bitAnalyzer;
    qaudio::BitDepthStats bitStats = bitAnalyzer.analyze(
        decoded.rawIntSamples,
        decoded.metadata.containerBits
    );

    if (decoded.metadata.isLosslessCodec) {
        if (bitStats.isFake24Bit && cutoff.verdict == qaudio::ForensicVerdict::TRUE_HIRES) {
            cutoff.verdict = qaudio::ForensicVerdict::FAKE_24BIT;
            cutoff.explanation += " However, lower 8 bits are inactive (16-bit padded to 24-bit).";
        } else if (bitStats.isFake24Bit && cutoff.verdict == qaudio::ForensicVerdict::CD_QUALITY) {
            cutoff.explanation += " Note: stored in a zero-padded 24-bit container (16-bit active audio).";
        }
        cutoff.confidenceDetails +=
            "PCM Bit Activity\t" +
            std::to_string(bitStats.effectiveBits) + "/" + std::to_string(decoded.metadata.containerBits) +
            "-bit\t" +
            (bitStats.isFake24Bit
                ? (cutoff.verdict == qaudio::ForensicVerdict::FAKE_24BIT
                    ? "Lower 8 LSBs inactive (zero-padded 16-bit); overrides TRUE HI-RES to FAKE 24-BIT."
                    : "Lower 8 LSBs inactive (16-bit CD master stored inside a 24-bit container).")
                : "LSB entropy checked alongside spectral ceiling.");
        if (decoded.metadata.flacMd5Status > 0) {
            std::string md5Label = (decoded.metadata.flacMd5Status == 1)
                ? "MATCH ✓"
                : (decoded.metadata.flacMd5Status == 2 ? "MISMATCH!" : "No MD5 tag");
            std::string md5Detail = (decoded.metadata.flacMd5Status == 1)
                ? ("Decoded PCM matches embedded STREAMINFO MD5 (" + decoded.metadata.flacMd5Computed + ").")
                : (decoded.metadata.flacMd5Status == 2
                    ? ("CORRUPT/MODIFIED! Expected " + decoded.metadata.flacMd5Expected + ", got " + decoded.metadata.flacMd5Computed + ".")
                    : ("FLAC STREAMINFO MD5 is all zeros (computed " + decoded.metadata.flacMd5Computed + ")."));
            cutoff.confidenceDetails += "\nFLAC MD5 Integrity\t" + md5Label + "\t" + md5Detail;
            decoded.metadata.metadataTags.emplace_back(
                "_QAUDIO_FLAC_MD5",
                decoded.metadata.flacMd5Expected + "|" + decoded.metadata.flacMd5Computed
            );
        }
    } else {
        cutoff.confidenceDetails +=
            "PCM Bit Activity\tN/A (lossy)\tLossy codec has no native PCM bit depth; decoder outputs " +
            decoded.metadata.decodedSampleFormat + ".";
    }

    auto toFloatArray = [&](const std::vector<float>& vec) {
        jfloatArray arr = env->NewFloatArray(static_cast<jsize>(vec.size()));
        if (!vec.empty()) {
            env->SetFloatArrayRegion(arr, 0, static_cast<jsize>(vec.size()), vec.data());
        }
        return arr;
    };

    auto toByteArray = [&](const std::vector<uint8_t>& vec) {
        jbyteArray arr = env->NewByteArray(static_cast<jsize>(vec.size()));
        if (!vec.empty()) {
            env->SetByteArrayRegion(
                arr, 0, static_cast<jsize>(vec.size()),
                reinterpret_cast<const jbyte*>(vec.data())
            );
        }
        return arr;
    };

    const auto& l = decoded.loudness;
    const auto& st = decoded.stereo;

    const jdouble extStatsVals[21] = {
        l.samplePeakSec,
        l.truePeakSec,
        static_cast<jdouble>(l.maxMomentaryLufs),
        l.maxMomentarySec,
        l.maxShortTermSec,
        static_cast<jdouble>(l.dcOffsetPct),
        static_cast<jdouble>(l.ch1DcOffsetPct),
        static_cast<jdouble>(l.ch2DcOffsetPct),
        l.firstClipSec,
        l.longestClipSec,
        l.leadingSilenceSec,
        l.trailingSilenceSec,
        l.longestGapSec,
        l.longestGapStartSec,
        static_cast<jdouble>(l.bandSubsonicDb),
        static_cast<jdouble>(l.bandBassDb),
        static_cast<jdouble>(l.bandMidDb),
        static_cast<jdouble>(l.bandTrebleDb),
        static_cast<jdouble>(l.minPsrDb),
        l.minPsrSec,
        static_cast<jdouble>(l.avgPsrDb)
    };
    jdoubleArray extStatsArr = env->NewDoubleArray(21);
    env->SetDoubleArrayRegion(extStatsArr, 0, 21, extStatsVals);

    const jint extCountVals[8] = {
        l.strictOverSamples,
        l.clipEvents,
        l.longestClipSamples,
        l.flatTopEvents,
        l.flatTopSamples,
        l.intersampleOvers,
        l.internalGapCount,
        decoded.metadata.flacMd5Status
    };
    jintArray extCountArr = env->NewIntArray(8);
    env->SetIntArrayRegion(extCountArr, 0, 8, extCountVals);

    jobjectArray tagArr = env->NewObjectArray(
        isSummary ? 0 : static_cast<jsize>(decoded.metadata.metadataTags.size()),
        stringCls,
        nullptr
    );
    if (!isSummary) {
        for (size_t i = 0; i < decoded.metadata.metadataTags.size(); ++i) {
            std::string key = decoded.metadata.metadataTags[i].first;
            std::string val = decoded.metadata.metadataTags[i].second;
            std::replace(key.begin(), key.end(), '\t', ' ');
            std::replace(val.begin(), val.end(), '\t', ' ');
            jstring jEntry = makeStr(key + "\t" + val);
            env->SetObjectArrayElement(tagArr, static_cast<jsize>(i), jEntry);
            env->DeleteLocalRef(jEntry);
        }
    }

    auto emptyFloats = [&]() { return env->NewFloatArray(0); };

    return env->NewObject(
        resultCls, ctor,
        makeStr(""),
        makeStr(decoded.metadata.codecName),
        makeStr(decoded.metadata.containerFormat),
        makeStr(decoded.metadata.encoderTag),
        decoded.metadata.sampleRate,
        decoded.metadata.channels,
        decoded.metadata.containerBits,
        decoded.metadata.durationSeconds,
        static_cast<jlong>(decoded.metadata.bitRate),
        decoded.metadata.isLosslessCodec ? JNI_TRUE : JNI_FALSE,
        static_cast<jint>(cutoff.verdict),
        bitStats.effectiveBits,
        bitStats.isFake24Bit ? JNI_TRUE : JNI_FALSE,
        isSummary ? emptyFloats() : toFloatArray(bitStats.bitActivity),
        isSummary ? 0 : spec.timeColumns,
        isSummary ? 0 : spec.freqBins,
        spec.maxFreqHz,
        cutoff.detectedCutoffHz,
        cutoff.confidence,
        makeStr(isSummary ? "" : cutoff.explanation),
        isSummary ? emptyFloats() : toFloatArray(spec.magnitudesDb),
        isSummary ? emptyFloats() : toFloatArray(spec.meanSpectrumDb),
        isSummary ? emptyFloats() : toFloatArray(spec.peakSpectrumDb),
        l.integratedLufs,
        l.maxShortTermLufs,
        l.loudnessRangeLu,
        l.truePeakDbtp,
        l.samplePeakDbfs,
        l.rmsDbfs,
        l.crestFactorDb,
        l.drScore,
        l.clippedSamples,
        st.correlation,
        st.minCorrelation,
        st.midSideRatioDb,
        st.balanceDb,
        st.isFakeStereo ? JNI_TRUE : JNI_FALSE,
        st.isPhaseInverted ? JNI_TRUE : JNI_FALSE,
        makeStr(st.statusLabel),
        isSummary ? emptyFloats() : toFloatArray(st.vectorscopePoints),
        makeStr(decoded.metadata.decodedSampleFormat),
        static_cast<jlong>(decoded.metadata.fileSizeBytes),
        static_cast<jlong>(decoded.metadata.totalSamples),
        l.ch1PeakDbfs,
        l.ch1RmsDbfs,
        l.ch1DrScore,
        l.ch1ClippedSamples,
        l.ch2PeakDbfs,
        l.ch2RmsDbfs,
        l.ch2DrScore,
        l.ch2ClippedSamples,
        tagArr,
        isSummary ? emptyFloats() : toFloatArray(l.momentaryLufsTimeline),
        isSummary ? emptyFloats() : toFloatArray(l.blockPeakDbfsTimeline),
        isSummary ? emptyFloats() : toFloatArray(decoded.liveBitActivitySlices),
        makeStr(isSummary ? "" : cutoff.confidenceDetails),
        extStatsArr,
        extCountArr,
        isSummary ? emptyFloats() : toFloatArray(l.liveBandEnergyTimeline),
        isSummary ? emptyFloats() : toFloatArray(l.dynamicsTimeline),
        isSummary ? emptyFloats() : toFloatArray(l.lufsHistogram),
        isSummary ? emptyFloats() : toFloatArray(st.stereoTimeline),
        isSummary ? 0 : st.nebulaFreqBins,
        isSummary ? 0 : st.nebulaPanBins,
        isSummary ? emptyFloats() : toFloatArray(st.nebulaGrid),
        isSummary ? 0 : st.nebulaLiveSlices,
        isSummary ? 0 : st.nebulaLiveRows,
        isSummary ? env->NewByteArray(0) : toByteArray(st.nebulaLiveFrames)
    );
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_qaudio_nativebridge_NativeAudioEngine_compareFds(
    JNIEnv* env,
    jobject /* thiz */,
    jint fdA,
    jint fdB,
    jint fftSize,
    jint windowType,
    jint channelMode,
    jstring diffFloatPath
) {
    qaudio::WindowType win = (windowType == 1)
        ? qaudio::WindowType::BLACKMAN_HARRIS
        : qaudio::WindowType::HANN;

    std::string diffPathStr;
    if (diffFloatPath != nullptr) {
        const char* chars = env->GetStringUTFChars(diffFloatPath, nullptr);
        if (chars != nullptr) {
            diffPathStr = chars;
            env->ReleaseStringUTFChars(diffFloatPath, chars);
        }
    }

    qaudio::FfmpegDecoder decoder;
    qaudio::NullTestReport r = decoder.compareFds(
        fdA, fdB, fftSize, win, channelMode, diffPathStr
    );

    jclass resultCls = env->FindClass("com/qaudio/nativebridge/NativeNullTestResult");
    jmethodID ctor = env->GetMethodID(
        resultCls,
        "<init>",
        "(Ljava/lang/String;IIDDJFZZFFFFFFDF[FLjava/lang/String;IIF[F[F[F)V"
    );

    auto makeStr = [&](const std::string& s) {
        return env->NewStringUTF(s.c_str());
    };
    auto toFloatArray = [&](const std::vector<float>& vec) {
        jfloatArray arr = env->NewFloatArray(static_cast<jsize>(vec.size()));
        if (!vec.empty()) {
            env->SetFloatArrayRegion(arr, 0, static_cast<jsize>(vec.size()), vec.data());
        }
        return arr;
    };

    const auto& spec = r.diffSpectrogram;
    return env->NewObject(
        resultCls, ctor,
        makeStr(r.error),
        static_cast<jint>(r.verdict),
        r.targetSampleRate,
        r.overlapDurationSeconds,
        r.offsetMs,
        static_cast<jlong>(r.offsetSamples),
        r.fractionalOffsetSamples,
        r.isPolarityInverted ? JNI_TRUE : JNI_FALSE,
        r.isGainMatched ? JNI_TRUE : JNI_FALSE,
        r.gainDiffDb,
        r.correlation,
        r.residualPeakDbfs,
        r.residualRmsDbfs,
        r.nullDepthDb,
        r.refRmsDbfs,
        r.maxDiffTimeSeconds,
        r.maxDiffRelDb,
        toFloatArray(r.diffTimelineDb),
        makeStr(r.explanation),
        spec.timeColumns,
        spec.freqBins,
        spec.maxFreqHz,
        toFloatArray(spec.magnitudesDb),
        toFloatArray(spec.meanSpectrumDb),
        toFloatArray(spec.peakSpectrumDb)
    );
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_qaudio_nativebridge_NativeAudioEngine_extractWaveWindowFd(
    JNIEnv* env,
    jobject /* thiz */,
    jint fd,
    jdouble centerSec,
    jint windowSamples,
    jint channelMode
) {
    qaudio::FfmpegDecoder decoder;
    qaudio::WaveWindowData w = decoder.extractWaveWindowFromFd(
        fd, centerSec, windowSamples, channelMode
    );

    jclass cls = env->FindClass("com/qaudio/nativebridge/NativeWaveWindow");
    jmethodID ctor = env->GetMethodID(
        cls,
        "<init>",
        "(Ljava/lang/String;IDLjava/lang/String;[F[F)V"
    );

    auto toFloatArray = [&](const std::vector<float>& vec) {
        jfloatArray arr = env->NewFloatArray(static_cast<jsize>(vec.size()));
        if (!vec.empty()) {
            env->SetFloatArrayRegion(arr, 0, static_cast<jsize>(vec.size()), vec.data());
        }
        return arr;
    };

    return env->NewObject(
        cls, ctor,
        env->NewStringUTF(w.error.c_str()),
        w.sampleRate,
        w.startSec,
        env->NewStringUTF(w.channelLabel.c_str()),
        toFloatArray(w.rawSamples),
        toFloatArray(w.reconstructed4x)
    );
}

namespace {
std::mutex gLiveMutex;
qaudio::LivePcmDecoder gLiveDecoder;
} // namespace

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_qaudio_nativebridge_NativeAudioEngine_liveOpenFd(
    JNIEnv* env,
    jobject /* thiz */,
    jint fd
) {
    std::lock_guard<std::mutex> lock(gLiveMutex);
    int dupFd = (fd >= 0) ? ::dup(fd) : -1;
    int32_t sr = 0;
    int32_t ch = 0;
    int64_t durMs = 0;
    jlong vals[3] = {0, 0, 0};
    if (dupFd >= 0 && gLiveDecoder.openFd(dupFd, sr, ch, durMs)) {
        vals[0] = sr;
        vals[1] = ch;
        vals[2] = durMs;
    }
    jlongArray arr = env->NewLongArray(3);
    env->SetLongArrayRegion(arr, 0, 3, vals);
    return arr;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_qaudio_nativebridge_NativeAudioEngine_liveReadPcm(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray outStereo,
    jint maxFrames
) {
    std::lock_guard<std::mutex> lock(gLiveMutex);
    if (!outStereo || maxFrames <= 0) return 0;
    const jsize arrLen = env->GetArrayLength(outStereo);
    const int32_t safeFrames = std::min<int32_t>(maxFrames, arrLen / 2);
    if (safeFrames <= 0) return 0;
    jfloat* ptr = env->GetFloatArrayElements(outStereo, nullptr);
    if (!ptr) return 0;
    int32_t read = gLiveDecoder.readInterleavedStereo(ptr, safeFrames);
    env->ReleaseFloatArrayElements(outStereo, ptr, 0);
    return read;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_qaudio_nativebridge_NativeAudioEngine_liveSeekMs(
    JNIEnv* env,
    jobject /* thiz */,
    jlong targetMs
) {
    (void)env;
    std::lock_guard<std::mutex> lock(gLiveMutex);
    return gLiveDecoder.seekMs(static_cast<int64_t>(targetMs)) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_qaudio_nativebridge_NativeAudioEngine_liveClose(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    std::lock_guard<std::mutex> lock(gLiveMutex);
    gLiveDecoder.close();
}
