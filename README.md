# Q-Audio

**Q-Audio** is an open-source Material 3 Android audio forensics and analyzer app built to inspect lossless masters, expose **fake hi-res** files (lossy transcodes, upsampled 44.1 kHz CD sources, and zero-padded 24-bit containers), monitor **live 60 fps playback telemetry**, and run sample-accurate **A − B Null Tests** with a fluid, album-art-adaptive lab UI.

## Screenshots

| True Hi-Res (96 kHz / 24-bit) | Upsampled CD (22.1 kHz V-Notch) | Fullscreen + Live Strip & 2-Axis Zoom |
| :---: | :---: | :---: |
| <img src="docs/screenshots/verdict-true-hires.jpg" width="240" alt="True Hi-Res Spectrogram"/> | <img src="docs/screenshots/verdict-upsampled-cd.jpg" width="240" alt="Upsampled CD Detection"/> | <img src="docs/screenshots/fullscreen-live-zoom.jpg" width="240" alt="Fullscreen Live Telemetry and 2-Axis Zoom"/> |

| Forensic Confidence Breakdown | Live 4096-pt Rainbow RTA | EBU R128 LUFS, PSR & Histogram |
| :---: | :---: | :---: |
| <img src="docs/screenshots/confidence-breakdown.jpg" width="240" alt="Forensic Confidence Breakdown"/> | <img src="docs/screenshots/rta-spectrum.jpg" width="240" alt="Live 4096-pt Rainbow RTA Spectrum"/> | <img src="docs/screenshots/lufs-dynamics.jpg" width="240" alt="EBU R128 Loudness, PSR Dynamics and Histogram"/> |

| Clipping Forensics & ReplayGain 2.0 | CRT Phosphor Vectorscope & Nebula | Nebula Fullscreen (FLUX:: MiRA-Style) |
| :---: | :---: | :---: |
| <img src="docs/screenshots/lufs-forensics-details.jpg" width="240" alt="Headroom, Clipping Diagnostics and ReplayGain 2.0"/> | <img src="docs/screenshots/vectorscope-phase.jpg" width="240" alt="CRT Phosphor Vectorscope and Live Nebula"/> | <img src="docs/screenshots/nebula-fullscreen.jpg" width="240" alt="Nebula Spatial Spectrogram Fullscreen"/> |

| PCM Bit-Activity & Metadata | Null Test Studio Controls (`A − B`) | Null Test Scorecard & Diff Spectro |
| :---: | :---: | :---: |
| <img src="docs/screenshots/pcm-bits-activity.jpg" width="240" alt="PCM Bit-Activity and Technical Metadata"/> | <img src="docs/screenshots/null-studio-controls.jpg" width="240" alt="Null Test Studio Controls and Summary"/> | <img src="docs/screenshots/null-test-scorecard.jpg" width="240" alt="Null Test Quality Scorecard and 22 kHz SRC Diff"/> |

| Folder Audit — Live Scan & Verdicts | Folder Audit — True Hi-Res | Interactive Forensic Glossary |
| :---: | :---: | :---: |
| <img src="docs/screenshots/folder-audit-flagged.jpg" width="240" alt="Folder Audit Live Scan and Flagged Verdicts"/> | <img src="docs/screenshots/folder-audit-hires.jpg" width="240" alt="Folder Audit Hi-Res Tracks"/> | <img src="docs/screenshots/forensic-glossary.jpg" width="240" alt="Interactive Forensic Glossary"/> |

## Features
- **Automated Cutoff, Shelf-Drop & Upsample Forensics:** Dual-band energy drop (`1–10 kHz` peak + `8–12 kHz` air anchor), dual-curve **spike suppression**, **log-dB spectrogram HF shelf-drop detection** (catches `16–19.5 kHz` lossy shelves hidden by sparse upper bursts without downgrading genuine `20–22 kHz` CD anti-aliasing filters), and `21.2–23.6 kHz` CD-Nyquist V-notch + ultrasonic rebound analysis (`cutoff_detector.cpp`). Flags `TRUE HI-RES`, `CD QUALITY`, `UPSAMPLED CD`, `FAKE 24-BIT` (`>48 kHz` padded), and `LOSSY TRANSCODE` — plus a subtle amber **`PAD 24b`** note on genuine `44.1 / 48 kHz` `16-in-24` CD masters.
- **Forensic Confidence Breakdown:** Tapping the confidence pill (`XX% conf ⓘ`) opens an itemized modal showing exact measured DSP inputs, thresholds, V-notch readings, HF shelf-drop info, PCM bit-activity check, FLAC MD5 integrity result, and active heuristic rule weight—with an explicit notice that rule certainty is not a calibrated probability of authenticity.
- **High-Res STFT Spectrogram (`Spectro`) & Live Band Energy:** Full-range STFT up to Nyquist (`96 kHz+`), `1080×1440` `FilterQuality.None` rendering, `2048–32768` FFT size selector, Hann / Blackman-Harris windows, Spek / Standard Blue / Classic Blue / Inferno / Lab Cyan palettes, `Mix / Ch 1 / Ch 2` channel switching, **independent two-axis zoom & 2D pan** (`⤢ X·Y`, `↔ Time`, `↕ Freq` axis lock, dynamic sub-kHz Y-axis ticks, auto-hiding HUD), double-tap seek, long-press crosshair scrub (`kHz • m:ss • dBFS`), fullscreen inspection, PNG export to `Pictures/Q-Audio/`, and **`BW4` (`24 dB/oct`) power-complementary 4-band relative energy** (`Subsonic <30 Hz`, `Bass 30–250 Hz`, `Mid 250–4k Hz`, `Treble >4k Hz`) with live `10 Hz` bars over static average tick marks.
- **60 fps Live Playback Telemetry (`LivePlaybackStrip`):** Elapsed / total / remaining timestamps, smooth active-playback seeking (`MediaPlayer` & `AudioTrack`) + Stop control, dominant peak frequency, active bandwidth, `>20 kHz` ultrasonic level readout, compact live `Sub / Bass / Mid / Treb` balance, and 20-band animated spectrum bars in both Normal & Fullscreen views.
- **Real-Time PCM Engine (`LiveAudioEngine`) & Universal FPS:** Lock-free FFmpeg → `AudioTrack` `ENCODING_PCM_FLOAT` streaming ring buffer with a **`4096-pt` packed complex `L+i·R` FFT** (`2,049` bins, `~11.7 Hz/bin` at 48 kHz, plus per-bin phase correlation `binCorr`), `MediaPlayer` fallback, and a universal **`15 / 30 / 60 / 90 / 120 FPS`** selector in Lab Settings.
- **Interactive Live Rainbow RTA (`RTA`):** Log-frequency **Rainbow RTA** (crimson → orange → gold → emerald → cyan → violet) with cached full-track Peak & Mean curves, real-time `4096-pt` trace, **`+3 dB` Pink Tilt** & **`Zoom` (`−96..−12 dB`)** toggles, compact single-line live peak readout, touch/drag crosshair inspection (`kHz • P • M`), and live band balance card.
- **EBU R128 / ITU-R BS.1770-4 Loudness, PSR, Histogram & Zoomable Wave Scope (`LUFS`):** K-weighted Integrated LUFS, **`10 Hz` (`3,600`-pt) Momentary LUFS & Block Peak timelines**, **`PSR (3 s)` Dynamics Timeline** (`TP_3s − LUFS_ST`, `Min PSR @ m:ss.s`, `Avg PSR`), interactive **45-bin Short-Term Loudness Distribution Histogram** (`Off / −14 / −16 / −18 / −23` normalization chips + tap/drag `%` readout), **Zoomable Wave Scope** (raw PCM dots + **64-tap 4× Kaiser FIR** reconstruction, intersample-over markers, pinch-to-zoom/pan, 1-tap jumps to True Peak / Sample Peak / 1st Clip / Longest Clip / Playhead, plus **`Auto LIVE` oscilloscope mode**), Max Momentary (`400 ms`) & Max Short-Term (`3 s`) with timestamps, Sample Peak & True Peak (`dBTP`), **PLR**, RMS, Crest Factor, TT DR Score (plus Ch 1 / Ch 2 split), Loudness Range (LRA), **DC Offset (%)**, **three-tier Headroom & Clipping Diagnostics** (near-FS samples + strict `>0 dBFS` float overs, consecutive clip runs, confirmed flat-top events, 4× intersample overs), and **ReplayGain 2.0 (`−18 LUFS`)** suggested/tag gain + headroom projections.
- **FLUX:: MiRA-Inspired Vectorscope, Nebula & Stereo Timeline (`Stereo`):**
  - **Vectorscope & Phase:** **`540×540` CRT phosphor persistence `Bitmap`** (`400` consecutive live samples, 3-pass amber/gold/white-gold glow, `MONO / +S / -S` reticle, `0.40f` headroom clamp, live Corr & M/S readout), in-place fullscreen overlay (locked `55–60 FPS`), and `Smooth ↔ Snappy` fade slider.
  - **Nebula • Spatial Spectrogram:** True two-layer `LIVE 4096-pt` pipeline (`480×720` `ALPHA_8` Gaussian plasma trail buffer + native GPU starfield with `2.45 → 1.15 px` bass-to-air taper and `energy^1.42` contrast), official FLUX:: **`Focus ±12 / ±18 / ±24 dB`** dB-ratio panning, **`AutoScale Release`** smoothing, **Touch-to-Inspect crosshair** (`Freq • Pan L/R dB • Level dBFS • Φ Corr`), and a collapsible fullscreen **`Tune` drawer** (`Freq / Power / Phase` color modes, `Auto / Abs dB`, **`Φ Alert`** crimson phase-cancellation tint from live `binCorr`, and `Smooth ↔ Snappy` fade slider).
  - **Correlation & Width Timeline (`10 Hz`):** Separate phase-correlation trace (with negative phase-dip highlighting) and stereo width trace with seek-to-timestamp support.
- **PCM Bit-Activity, FLAC MD5 Integrity, Silence/Gaps & Full Metadata (`Bits`):** Raw integer PCM bit-activity chart (`LSB` to `MSB`) with **`600`-slice** live time-sliced playback metering for lossless files (clearly labeled float output for lossy codecs), standalone **RFC-1321 FLAC `STREAMINFO` MD5 integrity verifier** (`MATCH ✓` / `MISMATCH!` / `No MD5 tag`, plus red **`MD5 ERR`** badge if corrupt), **leading/trailing silence & internal gap detection (`−60 dBFS`, gaps `≥ 0.5 s`)**, full technical stream properties, embedded album art, all container/stream tags, and unified collapsible `LYRICS` reader.
- **Null Test Studio (`A − B`):** Two-pass cross-sample-rate FFT alignment + `0.125`-sample cubic Hermite fractional refinement, auto polarity & gain-matching, `UNRELATED TRACKS` detection, `Mix / Ch 1 (L) / Ch 2 (R)` switching, **instant live `A − B` / `Solo A` / `Solo B` / `A + B` monitor switcher** (ear-safe unity `0 dB` on Solo/X, limiter-protected `+0 / +20 / +40 dB` on residual), **active-mode Spectrogram & RTA** (swaps live to `Diff`, `A`, or `B`), live **Gain-Match** & **Polarity `Ø`** toggles, **Loop Region** (`In` / `Out` / 1-tap **`Peak ±2s`**), **Blind `ABX` Listening Test** with live score tracking (keeps graphs on `Diff`), A vs B Quality Scorecard, interactive Diff Timeline, text report sharing, and **16-bit PCM `.wav` export** to `Downloads/Q-Audio/`.
- **Unlimited Folder Audit & Saved In-App Reports:** Recursive SAF batch scanner with **no file limit**, progressive discovery counter, **Pause / Resume / Stop / Minimize** with ETA and auto-saved checkpoints every 10 tracks, non-overlapping `bottomBar` return strip, **skipped/corrupt file reporting**, **Saved In-App Reports** (reopened right in the same view with persistable URI permissions), lazy **per-track `96×96` album art thumbnails**, **`All / Hi-Res / CD / Flagged / Clip / Skipped`** filters, search, 8-mode sorting, collapsible folder grouping, Rich/Compact density toggle, mini cutoff bar, long-press **2-track Null Test launch**, **CSV export** to `Downloads/Q-Audio/`, and **Markdown/Text share**.
- **Interactive Forensic Glossary:** Tap any metric across `Spectro`, `RTA`, `LUFS`, `Stereo`, `Bits` (incl. every `Technical Stream Metadata` row, `PAD 24b`, and `FLAC MD5`), and `Null Test` (incl. `HF Shelf Drop`, monitor modes, `ABX`, loop/WAV export, offset, gain diff, residual levels, polarity, and overlap) for plain-English explanations, target gauges, and live track telemetry.
- **Clean Navigation & Signed Releases:** Centered **Analyze Song** / **Audit Folder** start actions, decluttered TopAppBar with a labeled `⋮` overflow menu (`Analyze Song`, `Audit Folder`, `Saved Audits`, `Forensic Glossary`), zero Android runtime permissions, and persistent RSA-2048 release signing via GitHub Actions (`4.7 MB` arm64-v8a release APK).
- **FFmpeg 7.1 NDK Decoding:** Decodes FLAC, WAV, ALAC, DSD (DSF/DFF), APE, WavPack, MP3, AAC/M4A, Opus, OGG, and AIFF locally on device.

## Architecture
- **UI & Audio:** Kotlin + Jetpack Compose (Material 3 Dynamic Album-Art Glass theme), `LiveAudioEngine` (`AudioTrack` `ENCODING_PCM_FLOAT`), `MediaPlayer`, `DiffAudioPlayer` (`AudioTrack`)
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
  app/src/main/cpp/md5_hasher.cpp \
  app/src/main/cpp/stereo_analyzer.cpp \
  -lm -o dsp_tests && ./dsp_tests
```
