# Q-Audio

**Q-Audio** is an open-source Material 3 Android audio forensics and analyzer app built to inspect lossless masters, expose **fake hi-res** files (lossy transcodes, upsampled 44.1 kHz CD sources, and zero-padded 24-bit containers), monitor **live 60 fps playback telemetry**, and run sample-accurate **A − B Null Tests** with a fluid, album-art-adaptive lab UI.

## Screenshots

| True Hi-Res (96 kHz / 24-bit) | Upsampled CD (22.1 kHz V-Notch) | Fullscreen + Live Strip & 2-Axis Zoom |
| :---: | :---: | :---: |
| <img src="docs/screenshots/verdict-true-hires.jpg" width="240" alt="True Hi-Res Spectrogram"/> | <img src="docs/screenshots/verdict-upsampled-cd.jpg" width="240" alt="Upsampled CD Detection"/> | <img src="docs/screenshots/fullscreen-live-zoom.jpg" width="240" alt="Fullscreen Live Telemetry and 2-Axis Zoom"/> |

| Forensic Confidence Breakdown | Live RTA Spectrum | EBU R128 LUFS & TT DR Meter |
| :---: | :---: | :---: |
| <img src="docs/screenshots/confidence-breakdown.jpg" width="240" alt="Forensic Confidence Breakdown"/> | <img src="docs/screenshots/rta-spectrum.jpg" width="240" alt="Peak vs Mean RTA Spectrum"/> | <img src="docs/screenshots/lufs-dynamics.jpg" width="240" alt="EBU R128 Loudness and Dynamics"/> |

| Vectorscope & Phase Correlation | PCM Bit-Activity & Metadata | Null Test (`A − B`) Scorecard & Diff |
| :---: | :---: | :---: |
| <img src="docs/screenshots/vectorscope-phase.jpg" width="240" alt="Vectorscope and Phase Correlation"/> | <img src="docs/screenshots/pcm-bits-activity.jpg" width="240" alt="PCM Bit-Activity Chart"/> | <img src="docs/screenshots/null-test-scorecard.jpg" width="240" alt="Null Test Quality Scorecard"/> |

| Folder Audit — Flagged Tracks | Folder Audit — True Hi-Res | Interactive Forensic Glossary |
| :---: | :---: | :---: |
| <img src="docs/screenshots/folder-audit-flagged.jpg" width="240" alt="Folder Audit Flagged Tracks"/> | <img src="docs/screenshots/folder-audit-hires.jpg" width="240" alt="Folder Audit Hi-Res Tracks"/> | <img src="docs/screenshots/forensic-glossary.jpg" width="240" alt="Interactive Forensic Glossary"/> |

## Features
- **Automated Cutoff & Upsample Forensics:** Dual-band energy drop (`1–10 kHz` peak + `8–12 kHz` air anchor) and `21.2–23.6 kHz` CD-Nyquist V-notch + ultrasonic rebound analysis (`cutoff_detector.cpp`) to flag genuine hi-res, CD quality, upsampled CD masters, fake 24-bit containers, and lossy transcodes.
- **Forensic Confidence Breakdown:** Tapping the confidence pill (`XX% conf ⓘ`) opens an itemized modal showing the exact measured DSP inputs, thresholds, V-notch readings, PCM bit-activity check, and active heuristic rule weight—paired with an explicit notice that heuristic rule certainty is not a calibrated probability of authenticity.
- **High-Res STFT Spectrogram (`Spectro`) & Band Energy:** Full-range STFT up to Nyquist (`96 kHz+`), `1080×1440` `FilterQuality.None` rendering, Spek dBFS / Standard Blue / Classic Blue / Inferno / Lab Cyan palettes, `Mix / Ch 1 / Ch 2` channel switching, **independent two-axis zoom & 2D pan** (`⤢ X·Y`, `↔ Time`, `↕ Freq` axis lock, dynamic sub-kHz Y-axis ticks, and auto-hiding HUD), double-tap audio seek, long-press crosshair scrub (`kHz • m:ss • dBFS`), fullscreen inspection, PNG export to `Pictures/Q-Audio/`, and **energy-conserving relative 4-band energy balance** (`Subsonic <30 Hz`, `Bass 30–250 Hz`, `Mid 250–4k Hz`, `Treble >4k Hz`).
- **60 fps Live Playback Telemetry (`LivePlaybackStrip`):** Elapsed / total / remaining timestamps, smooth active-playback seeking (`MediaPlayer` & `AudioTrack`) + Stop control, dominant peak frequency, active bandwidth, `>20 kHz` ultrasonic level readout, and 20-band animated live spectrum bars in both Normal & Fullscreen views.
- **Interactive Live RTA Spectrum (`RTA`):** Real-time Peak vs Mean spectral curves overlaid with a 60 fps interpolated Live trace plus touch/drag crosshair inspection (`kHz • Peak • Mean dB`) and relative band balance summary.
- **EBU R128 / ITU-R BS.1770-4 Loudness, Clipping & ReplayGain (`LUFS`):** K-weighted Integrated LUFS, live & static **Max Momentary (400 ms)** and **Max Short-Term (3 s)** with `@ m:ss.s` timestamps, **True Peak (`64-tap 4× Kaiser polyphase FIR` dBTP)** with timestamp, Sample Peak with timestamp, **PLR**, RMS, Crest Factor, TT DR Score (plus Ch 1 / Ch 2 split), Loudness Range (LRA), **DC Offset (%)**, **three-tier Headroom & Clipping Diagnostics** (near-FS samples + strict `>0 dBFS` float overs, consecutive same-polarity clip runs with first/longest timestamps, confirmed flat-top events, and 4× intersample overs), and **ReplayGain 2.0 (`−18 LUFS`)** suggested/tag gain + headroom projections.
- **Live Vectorscope & Phase (`Stereo`):** Lissajous Mid/Side phase plot with phosphor-trail live playback sweep, live Stereo Phase Correlation (plus overall & min block), M/S Ratio, and L/R Level Balance.
- **PCM Bit-Activity, Silence/Gaps & Full Metadata (`Bits`):** Raw integer PCM bit-activity chart (`LSB` to `MSB`) with live time-sliced playback metering for lossless files (clearly marked `— / N/A` for lossy codecs so decoded float width is never misread as source bit depth), **friendly codec labels**, **leading/trailing silence & internal gap detection (`−60 dBFS`, gaps `≥ 0.5 s`)**, technical stream properties, embedded album art, and **all** embedded container/stream tags (with `UNSYNCEDLYRICS`/`USLT`/`SYLT`/`LYRICS` merged into a single collapsible `LYRICS` reader).
- **Two-Pass Null Test (`A − B`) Engine:** Cross-sample-rate FFT coarse alignment (`±12 s`), `0.125`-sample cubic Hermite fractional refinement, polarity check, gain-matching, `UNRELATED TRACKS` detection for uncorrelated songs, `Mix / Ch 1 (L) / Ch 2 (R)` switching, A vs B Quality Scorecard, Diff Spectrogram / Diff RTA / Interactive Diff Timeline, Residual Audition player (`+0 / +20 / +40 dB` with Stop & Seek), and text report sharing.
- **Scalable Folder Audit & Live Forensic Glossary:** Recursive SAF batch folder scanner (up to 500 tracks per audit) using a lightweight `summaryOnly` C++ pass to avoid heap bloat, with per-file error isolation, **`All / Hi-Res / CD / Flagged / Clip`** scrollable filters, Stop control, plus tap / long-press context-aware metric explanations with live track telemetry and target gauges.
- **Clean Navigation & Signed Releases:** Centered **Analyze Song** / **Audit Folder** start actions, decluttered TopAppBar with a labeled `⋮` overflow menu (`Analyze Song`, `Audit Folder`, `Forensic Glossary`) to prevent accidental folder taps, and persistent RSA-2048 release signing via GitHub Actions.
- **FFmpeg 7.1 NDK Decoding:** Decodes FLAC, WAV, ALAC, DSD (DSF/DFF), APE, WavPack, MP3, AAC/M4A, Opus, OGG, and AIFF locally on device.

## Architecture
- **UI & Audio:** Kotlin + Jetpack Compose (Material 3 Dynamic Album-Art Glass theme), `MediaPlayer`, `DiffAudioPlayer` (`AudioTrack`)
- **Native DSP Engine:** C++17 (`app/src/main/cpp/`) decoupled from Android/JNI so core DSP logic compiles and tests cleanly standalone

## Running Native C++ DSP Tests (CLI)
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
