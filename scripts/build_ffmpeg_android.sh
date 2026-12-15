#!/usr/bin/env bash
set -euo pipefail

# Builds an audio-only static FFmpeg for Android NDK (arm64-v8a by default)
FFMPEG_VERSION="${FFMPEG_VERSION:-7.1}"
ANDROID_API="${ANDROID_API:-26}"
ABI="${ABI:-arm64-v8a}"
OUT_DIR="${1:-$(pwd)/third_party/ffmpeg-android/${ABI}}"

if [ -f "${OUT_DIR}/lib/libavcodec.a" ] && [ -f "${OUT_DIR}/lib/libavformat.a" ]; then
  echo "FFmpeg already built at ${OUT_DIR}"
  exit 0
fi

if [ -z "${ANDROID_NDK_HOME:-}" ]; then
  echo "ERROR: ANDROID_NDK_HOME is not set"
  exit 1
fi

HOST_TAG="linux-x86_64"
TOOLCHAIN="${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/${HOST_TAG}"

case "${ABI}" in
  arm64-v8a)
    ARCH="aarch64"
    CPU="armv8-a"
    TARGET="aarch64-linux-android"
    ;;
  armeabi-v7a)
    ARCH="arm"
    CPU="armv7-a"
    TARGET="armv7a-linux-androideabi"
    ;;
  *)
    echo "Unsupported ABI: ${ABI}"
    exit 1
    ;;
esac

CC="${TOOLCHAIN}/bin/${TARGET}${ANDROID_API}-clang"
CXX="${TOOLCHAIN}/bin/${TARGET}${ANDROID_API}-clang++"
AR="${TOOLCHAIN}/bin/llvm-ar"
NM="${TOOLCHAIN}/bin/llvm-nm"
RANLIB="${TOOLCHAIN}/bin/llvm-ranlib"
STRIP="${TOOLCHAIN}/bin/llvm-strip"

mkdir -p ffmpeg-src "${OUT_DIR}"
if [ ! -d "ffmpeg-src/ffmpeg-${FFMPEG_VERSION}" ]; then
  curl -fsSL "https://ffmpeg.org/releases/ffmpeg-${FFMPEG_VERSION}.tar.xz" -o ffmpeg-src/ffmpeg.tar.xz
  tar -xf ffmpeg-src/ffmpeg.tar.xz -C ffmpeg-src
fi

pushd "ffmpeg-src/ffmpeg-${FFMPEG_VERSION}" >/dev/null
make distclean >/dev/null 2>&1 || true

./configure \
  --prefix="${OUT_DIR}" \
  --target-os=android \
  --arch="${ARCH}" \
  --cpu="${CPU}" \
  --cc="${CC}" \
  --cxx="${CXX}" \
  --ar="${AR}" \
  --nm="${NM}" \
  --ranlib="${RANLIB}" \
  --strip="${STRIP}" \
  --enable-cross-compile \
  --enable-pic \
  --disable-asm \
  --enable-static \
  --disable-shared \
  --disable-programs \
  --disable-doc \
  --disable-avdevice \
  --disable-avfilter \
  --disable-swscale \
  --disable-network \
  --disable-everything \
  --enable-protocol=file,pipe \
  --enable-demuxer=flac,wav,mp3,aac,mov,ogg,dsf,iff,ape,wv,aiff \
  --enable-decoder=flac,alac,mp3,mp3float,aac,aac_fixed,opus,vorbis,dsd_lsbf,dsd_msbf,dsd_lsbf_planar,dsd_msbf_planar,ape,wavpack,pcm_s16le,pcm_s16be,pcm_s24le,pcm_s24be,pcm_s32le,pcm_s32be,pcm_f32le,pcm_f32be,pcm_f64le,pcm_u8 \
  --enable-parser=flac,mpegaudio,aac,opus,vorbis

make -j"$(nproc)"
make install
popd >/dev/null
