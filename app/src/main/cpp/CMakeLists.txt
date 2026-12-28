cmake_minimum_required(VERSION 3.22.1)
project("qaudio_native" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(FFMPEG_DIR "${CMAKE_SOURCE_DIR}/../../../../third_party/ffmpeg-android/${ANDROID_ABI}")

add_library(qaudio_native SHARED
    fft_engine.cpp
    cutoff_detector.cpp
    bitdepth_analyzer.cpp
    loudness_analyzer.cpp
    stereo_analyzer.cpp
    null_test_engine.cpp
    md5_hasher.cpp
    ffmpeg_decoder.cpp
    qaudio_jni.cpp
)

target_include_directories(qaudio_native PRIVATE
    "${CMAKE_SOURCE_DIR}"
    "${FFMPEG_DIR}/include"
)

find_library(log-lib log)
find_library(z-lib z)

target_link_libraries(qaudio_native
    "${FFMPEG_DIR}/lib/libavformat.a"
    "${FFMPEG_DIR}/lib/libavcodec.a"
    "${FFMPEG_DIR}/lib/libswresample.a"
    "${FFMPEG_DIR}/lib/libavutil.a"
    ${z-lib}
    ${log-lib}
    m
)
