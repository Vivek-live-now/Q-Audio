# Q-Audio Material 3 Design Specification

## Visual Direction: Tactile Audio Lab
Q-Audio combines **Minimal Modern** clarity for quick verdicts with **Professional Audio Lab** precision for deep signal inspection.

### Surface Hierarchy (Dark Graphite)
- `surface`: `#0F1216` (base background)
- `surfaceContainer`: `#1A1F26` (Verdict & metadata cards, `24dp` corners)
- `surfaceContainerLowest`: `#090B0E` (Spectrogram & Bit-Depth viewports, `12dp` corners)

### Color System
- **Primary Accent:** Lab Cyan `#4DD0E1`
- **Semantic Forensic Statuses (Fixed):**
  - `TRUE_HIRES` / Clean: `#26A69A` (Teal)
  - `UPSAMPLED_CD` / Warning: `#FFB74D` (Amber)
  - `LOSSY_TRANSCODE` / `FAKE_24BIT`: `#EF5350` (Coral Red)

### Typography
- UI labels: Clean Material 3 hierarchy
- Numerical readouts (`Cutoff Hz`, `Sample Rate`, `Bit Depth`, `LUFS`): Monospace with tabular numerals (`tnum`) so values never jitter while scrubbing.
