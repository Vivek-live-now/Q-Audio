#include <jni.h>

#include "bitdepth_analyzer.h"
#include "cutoff_detector.h"
#include "fft_engine.h"
#include "ffmpeg_decoder.h"

#include <string>

extern "C" JNIEXPORT jobject JNICALL
Java_com_qaudio_nativebridge_NativeAudioEngine_analyzeFd(
    JNIEnv* env,
    jobject /* thiz */,
    jint fd,
    jint fftSize,
    jint windowType,
    jint channelMode
) {
    qaudio::WindowType win = (windowType == 1)
        ? qaudio::WindowType::BLACKMAN_HARRIS
        : qaudio::WindowType::HANN;

    qaudio::FfmpegDecoder decoder;
    qaudio::DecodedAnalysisInput decoded = decoder.decodeAndAnalyzeFromFd(
        fd, fftSize, win, channelMode
    );

    jclass resultCls = env->FindClass("com/qaudio/nativebridge/NativeAnalysisResult");
    jmethodID ctor = env->GetMethodID(
        resultCls,
        "<init>",
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;"
        "IIIDJZIIZ[FIIFFFLjava/lang/String;[F[F[F"
        "FFFFFFFIIFFFFZZLjava/lang/String;[F"
        "Ljava/lang/String;JJFFIIFFII)V"
    );

    auto makeStr = [&](const std::string& s) {
        return env->NewStringUTF(s.c_str());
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
            -120.0f, -120.0f, 0, 0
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

    if (bitStats.isFake24Bit && cutoff.verdict == qaudio::ForensicVerdict::TRUE_HIRES) {
        cutoff.verdict = qaudio::ForensicVerdict::FAKE_24BIT;
        cutoff.explanation += " However, lower 8 bits are inactive (16-bit padded to 24-bit).";
    }

    auto toFloatArray = [&](const std::vector<float>& vec) {
        jfloatArray arr = env->NewFloatArray(static_cast<jsize>(vec.size()));
        if (!vec.empty()) {
            env->SetFloatArrayRegion(arr, 0, static_cast<jsize>(vec.size()), vec.data());
        }
        return arr;
    };

    const auto& l = decoded.loudness;
    const auto& st = decoded.stereo;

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
        toFloatArray(bitStats.bitActivity),
        spec.timeColumns,
        spec.freqBins,
        spec.maxFreqHz,
        cutoff.detectedCutoffHz,
        cutoff.confidence,
        makeStr(cutoff.explanation),
        toFloatArray(spec.magnitudesDb),
        toFloatArray(spec.meanSpectrumDb),
        toFloatArray(spec.peakSpectrumDb),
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
        toFloatArray(st.vectorscopePoints),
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
        l.ch2ClippedSamples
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
