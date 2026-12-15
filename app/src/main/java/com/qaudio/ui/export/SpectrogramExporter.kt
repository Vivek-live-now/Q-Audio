package com.qaudio.ui.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.ui.components.SpectrogramPalette
import com.qaudio.ui.components.buildAndroidSpectrogramBitmap
import com.qaudio.ui.components.buildFrequencyTicks
import com.qaudio.ui.components.paletteColorInt
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.roundToInt

object SpectrogramExporter {

    fun exportPng(
        context: Context,
        fileName: String,
        trackTitle: String?,
        result: NativeAnalysisResult,
        dbFloor: Float,
        palette: SpectrogramPalette
    ): Result<String> {
        val specBmp = buildAndroidSpectrogramBitmap(
            cols = result.timeColumns,
            bins = result.freqBins,
            magnitudesDb = result.spectrogramDb,
            dbFloor = dbFloor,
            palette = palette
        ) ?: return Result.failure(IllegalStateException("Spectrogram data is empty."))

        val width = 1760
        val height = 1080
        val outBmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBmp)
        canvas.drawColor(Color.parseColor("#090B0E"))

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#4DD0E1")
            textSize = 22f
            typeface = Typeface.MONOSPACE
        }
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B0BEC5")
            textSize = 20f
            typeface = Typeface.MONOSPACE
        }
        val gridPaint = Paint().apply {
            color = Color.argb(65, 255, 255, 255)
            strokeWidth = 1f
        }

        val displayTitle = trackTitle?.takeIf { it.isNotBlank() } ?: fileName
        canvas.drawText(displayTitle, 92f, 44f, titlePaint)
        val summary = String.format(
            Locale.US,
            "%s  •  %.1f kHz  •  %d/%d-bit  •  Cutoff %.1f kHz  •  %.1f LUFS  •  DR%d  •  %s",
            result.verdict.label,
            result.sampleRate / 1000f,
            result.effectiveBits,
            result.containerBits,
            result.detectedCutoffHz / 1000f,
            result.integratedLufs,
            result.drScore,
            result.codecName.uppercase(Locale.US)
        )
        canvas.drawText(summary, 92f, 76f, subPaint)

        val plotLeft = 92
        val plotTop = 100
        val plotRight = width - 124
        val plotBottom = height - 60
        val plotRect = Rect(plotLeft, plotTop, plotRight, plotBottom)

        val bmpPaint = Paint().apply {
            isFilterBitmap = false
        }
        canvas.drawBitmap(specBmp, null, plotRect, bmpPaint)
        specBmp.recycle()

        // Border around plot
        val borderPaint = Paint().apply {
            color = Color.parseColor("#2A323D")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRect(plotRect, borderPaint)

        // Frequency Y-axis labels & subtle ticks
        axisPaint.textAlign = Paint.Align.RIGHT
        val ticks = buildFrequencyTicks(result.maxFreqHz)
        val plotH = (plotBottom - plotTop).toFloat()
        for (freq in ticks) {
            val ratio = (freq / result.maxFreqHz.coerceAtLeast(1f)).coerceIn(0f, 1f)
            val y = plotBottom - ratio * plotH
            canvas.drawLine(plotLeft.toFloat(), y, plotRight.toFloat(), y, gridPaint)
            val lbl = when {
                freq == 0f -> "0"
                freq >= 1000f -> String.format(Locale.US, "%.0fk", freq / 1000f)
                else -> String.format(Locale.US, "%.0f", freq)
            }
            canvas.drawText(lbl, plotLeft - 12f, y + 7f, axisPaint)
        }

        // Bottom Time axis labels
        axisPaint.textAlign = Paint.Align.CENTER
        val timeSteps = 6
        val plotW = (plotRight - plotLeft).toFloat()
        for (i in 0..timeSteps) {
            val frac = i.toFloat() / timeSteps
            val x = plotLeft + frac * plotW
            val sec = (result.durationSeconds * frac).roundToInt()
            val lbl = String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
            canvas.drawText(lbl, x, plotBottom + 32f, axisPaint)
        }

        // Right dB colorbar
        val barLeft = plotRight + 22
        val barRight = barLeft + 22
        val barPaint = Paint()
        for (y in plotTop until plotBottom) {
            val norm = 1f - (y - plotTop).toFloat() / plotH
            barPaint.color = paletteColorInt(norm, palette)
            canvas.drawLine(barLeft.toFloat(), y.toFloat(), barRight.toFloat(), y.toFloat(), barPaint)
        }
        canvas.drawRect(Rect(barLeft, plotTop, barRight, plotBottom), borderPaint)

        axisPaint.textAlign = Paint.Align.LEFT
        val dbSteps = 4
        for (i in 0..dbSteps) {
            val dbVal = (0f + (dbFloor * i / dbSteps)).roundToInt()
            val y = plotTop + (plotH * i / dbSteps)
            canvas.drawText("${dbVal}dB", barRight + 8f, y + 7f, axisPaint)
        }

        val sanitizedBase = displayTitle
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(48)
            .ifBlank { "spectrogram" }
        val exportName = "QAudio_${sanitizedBase}_${System.currentTimeMillis()}.png"

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, exportName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Q-Audio")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Failed to create MediaStore image entry.")
                resolver.openOutputStream(uri)?.use { stream ->
                    if (!outBmp.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                        error("Failed to encode PNG.")
                    }
                } ?: error("Failed to open output stream.")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Saved Pictures/Q-Audio/$exportName"
            } else {
                val dir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                    "Q-Audio"
                ).apply { mkdirs() }
                val file = File(dir, exportName)
                FileOutputStream(file).use { stream ->
                    if (!outBmp.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                        error("Failed to encode PNG.")
                    }
                }
                "Saved ${file.absolutePath}"
            }
        }.also {
            outBmp.recycle()
        }
    }
}
