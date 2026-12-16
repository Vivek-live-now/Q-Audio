package com.qaudio.ui.theme

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class DynamicLabTheme(
    val accent: Color = QAudioColors.LabCyan,
    val secondaryAccent: Color = QAudioColors.LabTeal,
    val tertiaryAccent: Color = Color(0xFF80CBC4),
    val backdropTop: Color = QAudioColors.SurfaceGraphite,
    val backdropBottom: Color = QAudioColors.SurfaceGraphite,
    val cardSurface: Color = QAudioColors.SurfaceContainer,
    val pillBackground: Color = QAudioColors.SurfaceContainer.copy(alpha = 0.9f),
    val blurredBackdrop: ImageBitmap? = null
)

object AlbumPaletteExtractor {

    private data class ColorCandidate(
        val rgb: Int,
        val hue: Float,
        val sat: Float,
        val light: Float,
        val domScore: Float,
        val vibScore: Float
    )

    fun extract(albumArt: ImageBitmap?): DynamicLabTheme {
        if (albumArt == null) return DynamicLabTheme()
        return runCatching {
            val src = albumArt.asAndroidBitmap()
            val scaled = Bitmap.createScaledBitmap(src, 48, 48, true)
            val pixels = IntArray(48 * 48)
            scaled.getPixels(pixels, 0, 48, 0, 0, 48, 48)

            val blurred = buildSoftBlurredBackdrop(scaled, 48, 48)
            if (scaled !== src) scaled.recycle()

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

            val candidates = ArrayList<ColorCandidate>()
            val hsl = FloatArray(3)
            for (k in 0 until 4096) {
                val c = counts[k]
                if (c < 5) continue
                val r = (rSums[k] / c).toInt().coerceIn(0, 255)
                val g = (gSums[k] / c).toInt().coerceIn(0, 255)
                val b = (bSums[k] / c).toInt().coerceIn(0, 255)
                val rgb = (r shl 16) or (g shl 8) or b
                ColorUtils.RGBToHSL(r, g, b, hsl)
                val hue = hsl[0]
                val sat = hsl[1]
                val light = hsl[2]

                val domScore = c.toFloat() * (0.4f + sat * 1.8f) * if (light in 0.12f..0.75f) 1.2f else 0.45f
                val vibScore = (sat * sat * 2.6f + 0.15f) * c.toFloat() * if (light in 0.24f..0.80f) 1.45f else 0.35f
                candidates.add(ColorCandidate(rgb, hue, sat, light, domScore, vibScore))
            }

            if (candidates.isEmpty()) {
                return@runCatching DynamicLabTheme(blurredBackdrop = blurred)
            }

            val primaryCand = candidates.maxByOrNull { it.vibScore }!!
            val dominantCand = candidates.maxByOrNull { it.domScore }!!

            val secondaryCand = candidates
                .filter { hueDistance(it.hue, primaryCand.hue) >= 28f && it.sat >= 0.22f }
                .maxByOrNull { it.vibScore }
                ?: candidates
                    .filter { hueDistance(it.hue, primaryCand.hue) >= 16f }
                    .maxByOrNull { it.vibScore }

            val secHue = secondaryCand?.hue ?: ((primaryCand.hue + 40f) % 360f)
            val tertiaryCand = candidates
                .filter {
                    hueDistance(it.hue, primaryCand.hue) >= 22f &&
                        hueDistance(it.hue, secHue) >= 22f
                }
                .maxByOrNull { it.domScore + it.vibScore * 0.5f }

            fun polishAccent(hue: Float, sat: Float, light: Float): Color {
                val out = floatArrayOf(
                    hue,
                    sat.coerceIn(0.50f, 0.92f),
                    max(light, 0.64f).coerceAtMost(0.78f)
                )
                return Color(ColorUtils.HSLToColor(out))
            }

            val primaryColor = polishAccent(primaryCand.hue, primaryCand.sat, primaryCand.light)
            val secondaryColor = if (secondaryCand != null) {
                polishAccent(secondaryCand.hue, secondaryCand.sat, secondaryCand.light)
            } else {
                polishAccent((primaryCand.hue + 42f) % 360f, primaryCand.sat, primaryCand.light)
            }
            val tertiaryColor = if (tertiaryCand != null) {
                polishAccent(tertiaryCand.hue, tertiaryCand.sat, tertiaryCand.light)
            } else {
                polishAccent((primaryCand.hue + 320f) % 360f, primaryCand.sat * 0.85f, primaryCand.light)
            }

            val domHsl = floatArrayOf(dominantCand.hue, dominantCand.sat.coerceIn(0.35f, 0.82f), 0.14f)
            val botHsl = floatArrayOf(
                tertiaryCand?.hue ?: secHue,
                (tertiaryCand?.sat ?: dominantCand.sat).coerceIn(0.28f, 0.72f),
                0.06f
            )
            val cardHsl = floatArrayOf(dominantCand.hue, (dominantCand.sat * 0.55f).coerceIn(0.18f, 0.65f), 0.11f)
            val pillHsl = floatArrayOf(secHue, (secondaryCand?.sat ?: primaryCand.sat).coerceIn(0.45f, 0.85f), 0.22f)

            DynamicLabTheme(
                accent = primaryColor,
                secondaryAccent = secondaryColor,
                tertiaryAccent = tertiaryColor,
                backdropTop = Color(ColorUtils.HSLToColor(domHsl)),
                backdropBottom = Color(ColorUtils.HSLToColor(botHsl)),
                cardSurface = Color(ColorUtils.HSLToColor(cardHsl)).copy(alpha = 0.64f),
                pillBackground = Color(ColorUtils.HSLToColor(pillHsl)).copy(alpha = 0.58f),
                blurredBackdrop = blurred
            )
        }.getOrElse { DynamicLabTheme() }
    }

    private fun hueDistance(h1: Float, h2: Float): Float {
        val d = abs(h1 - h2)
        return min(d, 360f - d)
    }

    private fun buildSoftBlurredBackdrop(src: Bitmap, w: Int, h: Int): ImageBitmap {
        val bufA = IntArray(w * h)
        val bufB = IntArray(w * h)
        src.getPixels(bufA, 0, w, 0, 0, w, h)

        // Pre-darken pixels gently so UI text over the blurred atmospheric canvas stays crisp
        for (i in bufA.indices) {
            val px = bufA[i]
            val r = (((px ushr 16) and 0xFF) * 0.58f).toInt()
            val g = (((px ushr 8) and 0xFF) * 0.58f).toInt()
            val b = ((px and 0xFF) * 0.58f).toInt()
            bufA[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        // Two-pass separable box blur (radius 6) -> smooth Gaussian-like atmospheric art backdrop
        boxBlurPass(bufA, bufB, w, h, 6)
        boxBlurPass(bufB, bufA, w, h, 6)

        return Bitmap.createBitmap(bufA, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    private fun boxBlurPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val temp = IntArray(w * h)
        val div = radius * 2 + 1
        // Horizontal
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (k in -radius..radius) {
                    val sx = (x + k).coerceIn(0, w - 1)
                    val px = src[row + sx]
                    rSum += (px ushr 16) and 0xFF
                    gSum += (px ushr 8) and 0xFF
                    bSum += px and 0xFF
                }
                temp[row + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
            }
        }
        // Vertical
        for (x in 0 until w) {
            for (y in 0 until h) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (k in -radius..radius) {
                    val sy = (y + k).coerceIn(0, h - 1)
                    val px = temp[sy * w + x]
                    rSum += (px ushr 16) and 0xFF
                    gSum += (px ushr 8) and 0xFF
                    bSum += px and 0xFF
                }
                dst[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
            }
        }
    }
}
