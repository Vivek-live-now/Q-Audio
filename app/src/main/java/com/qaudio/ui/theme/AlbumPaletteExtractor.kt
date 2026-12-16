package com.qaudio.ui.theme

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.ColorUtils
import kotlin.math.max

data class DynamicLabTheme(
    val accent: Color = QAudioColors.LabCyan,
    val backdropTop: Color = QAudioColors.SurfaceGraphite,
    val backdropBottom: Color = QAudioColors.SurfaceGraphite,
    val cardSurface: Color = QAudioColors.SurfaceContainer,
    val pillBackground: Color = QAudioColors.SurfaceContainer.copy(alpha = 0.9f)
)

object AlbumPaletteExtractor {

    fun extract(albumArt: ImageBitmap?): DynamicLabTheme {
        if (albumArt == null) return DynamicLabTheme()
        return runCatching {
            val src = albumArt.asAndroidBitmap()
            val scaled = Bitmap.createScaledBitmap(src, 36, 36, true)
            val pixels = IntArray(36 * 36)
            scaled.getPixels(pixels, 0, 36, 0, 0, 36, 36)
            if (scaled !== src) scaled.recycle()

            // Quantize RGB into 12-bit buckets (4 bits per channel = 4096 bins)
            val counts = IntArray(4096)
            val rSums = LongArray(4096)
            val gSums = LongArray(4096)
            val bSums = LongArray(4096)

            for (px in pixels) {
                val a = (px ushr 24) and 0xFF
                if (a < 128) continue
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val key = ((r ushr 4) shl 8) or ((g ushr 4) shl 4) or (b ushr 4)
                counts[key]++
                rSums[key] += r
                gSums[key] += g
                bSums[key] += b
            }

            var bestDominantScore = -1f
            var bestDominantRgb = 0x1A1F26
            var bestVibrantScore = -1f
            var bestVibrantRgb = 0x4DD0E1

            val hsl = FloatArray(3)
            for (k in 0 until 4096) {
                val c = counts[k]
                if (c < 4) continue
                val r = (rSums[k] / c).toInt().coerceIn(0, 255)
                val g = (gSums[k] / c).toInt().coerceIn(0, 255)
                val b = (bSums[k] / c).toInt().coerceIn(0, 255)
                val rgb = (r shl 16) or (g shl 8) or b
                ColorUtils.RGBToHSL(r, g, b, hsl)
                val sat = hsl[1]
                val light = hsl[2]

                // Dominant moody backdrop prefers mid-dark to mid-bright saturated colors
                val domScore = c.toFloat() * (0.4f + sat * 1.8f) * if (light in 0.12f..0.75f) 1.2f else 0.45f
                if (domScore > bestDominantScore) {
                    bestDominantScore = domScore
                    bestDominantRgb = rgb
                }

                // Vibrant accent prefers saturated non-washed-out colors
                val vibScore = (sat * sat * 2.5f + 0.15f) * c.toFloat() * if (light in 0.25f..0.78f) 1.4f else 0.35f
                if (vibScore > bestVibrantScore) {
                    bestVibrantScore = vibScore
                    bestVibrantRgb = rgb
                }
            }

            // Build Poweramp-inspired deep dark-tinted backdrop & crisp legible accent
            val accentHsl = FloatArray(3)
            ColorUtils.colorToHSL(0xFF000000.toInt() or bestVibrantRgb, accentHsl)
            accentHsl[1] = accentHsl[1].coerceIn(0.45f, 0.90f)
            accentHsl[2] = max(accentHsl[2], 0.64f).coerceAtMost(0.78f)
            val accentInt = ColorUtils.HSLToColor(accentHsl)

            val domHsl = FloatArray(3)
            ColorUtils.colorToHSL(0xFF000000.toInt() or bestDominantRgb, domHsl)
            domHsl[1] = domHsl[1].coerceIn(0.35f, 0.85f)

            val topGlowHsl = domHsl.copyOf().apply { this[2] = 0.15f }
            val botBgHsl = domHsl.copyOf().apply { this[2] = 0.06f }
            val cardHsl = domHsl.copyOf().apply {
                this[1] = this[1] * 0.65f
                this[2] = 0.12f
            }
            val pillHsl = domHsl.copyOf().apply {
                this[1] = this[1] * 0.75f
                this[2] = 0.18f
            }

            DynamicLabTheme(
                accent = Color(accentInt),
                backdropTop = Color(ColorUtils.HSLToColor(topGlowHsl)),
                backdropBottom = Color(ColorUtils.HSLToColor(botBgHsl)),
                cardSurface = Color(ColorUtils.HSLToColor(cardHsl)),
                pillBackground = Color(ColorUtils.HSLToColor(pillHsl))
            )
        }.getOrElse { DynamicLabTheme() }
    }
}
