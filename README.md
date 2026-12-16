# Q-Audio

**Q-Audio** is an open-source Material 3 Android audio forensics and analyzer app built to inspect lossless masters, expose **fake hi-res** files (lossy transcodes, upsampled 44.1 kHz CD sources, and zero-padded 24-bit containers), and run sample-accurate **A − B Null Tests** with a fluid, album-art-adaptive lab UI.

## Features
- **Automated Cutoff & Upsample Forensics:** Dual-band energy drop and 21.2–23.6 kHz CD-Nyquist V-notch + ultrasonic rebound analysis (`cutoff_detector.cpp`) to flag genuine hi-res vs upsampled CD masters vs lossy transcodes.
- **High-Res STFT Spectrogram (`Spectro`):** Full-range STFT up to Nyquist (up to 96 kHz+), `1080×1440` `FilterQuality.None` rendering, Spek dBFS / Standard Blue / Classic Blue / Inferno / Lab Cyan palettes, `Mix / Ch 1 / Ch 2` channel switching, pinch-to-zoom & pan, double-tap audio seek, long-press crosshair scrub (`kHz • m:ss • dBFS`), fullscreen inspection, and one-tap PNG export to `Pictures/Q-Audio/`.
- **Interactive RTA Spectrum (`RTA`):** Real-time Peak vs Mean spectral curves with touch/drag crosshair inspection (`kHz • Peak • Mean dB`).
- **EBU R128 / ITU-R BS.1770-4 Loudness & Dynamics (`LUFS`):** K-weighted Integrated LUFS, True Peak (`4×` oversampled dBTP), Sample Peak, RMS, Crest Factor, TT DR Score (plus Ch 1 / Ch 2 split), Loudness Range (LRA), and Clipped Sample counters.
- **Vectorscope & Phase (`Stereo`):** Lissajous Mid/Side phase plot, Stereo Phase Correlation (average & min block), M/S Ratio, and L/R Level Balance.
- **PCM Bit-Activity & Container Audit (`Bits`):** Raw integer PCM bit-activity chart (`LSB` to `MSB`) detecting zero-padded 16-in-24 masters, plus decoded codec, sample format, file size, container metadata, and embedded album art.
- **Two-Pass Null Test (`A − B`) Engine:** Cross-sample-rate FFT coarse alignment (`±12 s`), `0.125`-sample cubic Hermite fractional refinement, polarity check, gain-matching, `Mix / Ch 1 (L) / Ch 2 (R)` switching, A vs B Quality Scorecard, Diff Spectrogram / Diff RTA / Interactive Diff Timeline, Residual Audition player (`+0 / +20 / +40 dB`), and text report sharing.
- **Folder Audit Scanner & Live Forensic Glossary:** Recursive SAF folder batch auditing with stop control, plus tap / long-press context-aware metric explanations with live track readouts and target gauges.
- **FFmpeg 7.1 NDK Decoding:** Decodes FLAC, WAV, ALAC, DSD (DSF/DFF), APE, WavPack, MP3, AAC/M4A, Opus, OGG, and AIFF locally on device.

## Architecture
- **UI & Audio:** Kotlin + Jetpack Compose (Material 3 Dynamic Album-Art Glass theme), `MediaPlayer`, `DiffAudioPlayer` (`AudioTrack`)
- **Native DSP Engine:** C++17 (`app/src/main/cpp/`) decoupled from Android/JNI so core DSP logic compiles and tests directly on Linux/Termux

## Running Native C++ DSP Tests (Termux / Linux)
```bash
clang++ -std=c++17 -O2 -Wall -Wextra -Werror -Iapp/src/main/cpp \
  tests/dsp_tests.cpp \
  app/src/main/cpp/fft_engine.cpp \
  app/src/main/cpp/cutoff_detector.cpp \
  app/src/main/cpp/bitdepth_analyzer.cpp \
  app/src/main/cpp/loudness_analyzer.cpp \
  app/src/main/cpp/null_test_engine.cpp \
  app/src/main/cpp/stereo_analyzer.cpp \
  -lm -o dsp_tests && ./dsp_tests
```
