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
    jint windowType
) {
    qaudio::FfmpegDecoder decoder;
    qaudio::DecodedAudio decoded = decoder.decodeFromFd(fd, 90.0);

    jclass resultCls = env->FindClass("com/qaudio/nativebridge/NativeAnalysisResult");
    jmethodID ctor = env->GetMethodID(
        resultCls,
        "<init>",
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;"
        "IIIDJZIIZ[FIIFFFLjava/lang/String;[F[F[F)V"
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
            env->NewFloatArray(0)
        );
    }

    qaudio::WindowType win = (windowType == 1)
        ? qaudio::WindowType::BLACKMAN_HARRIS
        : qaudio::WindowType::HANN;

    qaudio::FftEngine fft(fftSize, win);
    qaudio::SpectrogramData spec = fft.computeSpectrogram(
        decoded.monoFloat,
        decoded.metadata.sampleRate,
        320,
        256
    );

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
        toFloatArray(spec.peakSpectrumDb)
    );
}
