package com.qaudio.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections

/**
 * Lightweight per-track lazy thumbnail cache for Folder Audit.
 * Keeps up to 160 96x96 RGB_565 ImageBitmaps (~3 MB max).
 * Strictly keyed per track URI so mixed-album folders never share wrong art.
 */
object AlbumArtCache {
    private const val MAX_ENTRIES = 160
    private const val THUMB_PX = 96
    private const val MAX_MISSES = 4000

    private val trackCache = LruCache<String, ImageBitmap>(MAX_ENTRIES)
    private val missingUris: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    fun getCached(uri: Uri): ImageBitmap? = trackCache.get(uri.toString())

    suspend fun loadThumbnail(context: Context, uri: Uri): ImageBitmap? {
        val uKey = uri.toString()
        trackCache.get(uKey)?.let { return it }
        if (missingUris.contains(uKey)) return null

        val appCtx = context.applicationContext
        return withContext(Dispatchers.IO) {
            val bmp = decodeEmbeddedThumb(appCtx, uri)
            if (bmp != null) {
                val img = bmp.asImageBitmap()
                trackCache.put(uKey, img)
                img
            } else {
                synchronized(missingUris) {
                    if (missingUris.size >= MAX_MISSES) {
                        val first = missingUris.firstOrNull()
                        if (first != null) missingUris.remove(first)
                    }
                    missingUris.add(uKey)
                }
                null
            }
        }
    }

    private fun decodeEmbeddedThumb(context: Context, uri: Uri): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val bytes = mmr.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sample = 1
            val minDim = minOf(srcW, srcH)
            while (minDim / (sample * 2) >= THUMB_PX) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val side = minOf(raw.width, raw.height)
            val cropped = if (raw.width != raw.height) {
                val x = (raw.width - side) / 2
                val y = (raw.height - side) / 2
                Bitmap.createBitmap(raw, x, y, side, side).also {
                    if (it !== raw) raw.recycle()
                }
            } else raw
            if (cropped.width > THUMB_PX) {
                Bitmap.createScaledBitmap(cropped, THUMB_PX, THUMB_PX, true).also {
                    if (it !== cropped) cropped.recycle()
                }
            } else {
                cropped
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }
}
