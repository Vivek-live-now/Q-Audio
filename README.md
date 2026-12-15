# Q-Audio

**Q-Audio** is an Android audio forensics and analyzer app in the Q-series, built to detect **fake hi-res** audio files (lossy transcodes, upsampled CDs, and zero-padded 24-bit containers) with a **Material 3 Lab** interface.

## v1 Features (Core Forensics)
- **Automated Cutoff & Upsample Detector:** Measures spectral roll-off slope and high-band noise floor to distinguish true hi-res, upsampled 44.1 kHz CD masters, and lossy MP3/AAC transcodes.
- **High-Res Spectrogram:** Full-range STFT up to Nyquist (48 kHz / 96 kHz+), selectable FFT sizes (`4096` / `8192` / `16384`), Hann & Blackman-Harris windows, perceptual Inferno & Lab Cyan colormaps, and pinch/pan zoom.
- **True Bit-Depth Analyzer:** Inspects raw integer PCM bit activity (bits 0–31) to catch 16-bit audio zero-padded into 24-bit/32-bit containers.
- **Full Format Support (FFmpeg NDK):** Decodes FLAC, WAV, ALAC, DSD (DSF/DFF), APE, WavPack, MP3, AAC/M4A, Opus, OGG, and AIFF via Android Storage Access Framework (SAF).

## Architecture
- **UI:** Kotlin + Jetpack Compose (Material 3)
- **DSP Engine:** C++17 (`app/src/main/cpp/`) decoupled from Android/JNI for fast local testing with `clang++`

## Running Native C++ DSP Tests (Termux / Linux)
```bash
clang++ -std=c++17 -O2 -Iapp/src/main/cpp \
  tests/dsp_tests.cpp \
  app/src/main/cpp/fft_engine.cpp \
  app/src/main/cpp/cutoff_detector.cpp \
  app/src/main/cpp/bitdepth_analyzer.cpp \
  -lm -o dsp_tests && ./dsp_tests
```
