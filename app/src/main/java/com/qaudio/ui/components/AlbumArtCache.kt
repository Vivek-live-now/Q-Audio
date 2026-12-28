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
 * Lightweight lazy thumbnail cache for Folder Audit.
 * Keeps ~120 96x96 ImageBitmaps in memory (~4 MB max) with folder-level cover fallback
 * so album folders avoid decoding identical art repeatedly.
 */
object AlbumArtCache {
    private const val MAX_ENTRIES = 120
    private const val THUMB_PX = 96
    private const val MAX_MISSES = 2000

    private val trackCache = LruCache<String, ImageBitmap>(MAX_ENTRIES)
    private val folderCache = LruCache<String, ImageBitmap>(MAX_ENTRIES)
    private val missingUris: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    fun getCached(uri: Uri, folderKey: String): ImageBitmap? {
        val uKey = uri.toString()
        trackCache.get(uKey)?.let { return it }
        if (folderKey.isNotBlank()) {
            folderCache.get(folderKey)?.let { return it }
        }
        return null
    }

    suspend fun loadThumbnail(
        context: Context,
        uri: Uri,
        folderKey: String
    ): ImageBitmap? {
        val uKey = uri.toString()
        getCached(uri, folderKey)?.let { return it }
        if (missingUris.contains(uKey)) return null

        val appCtx = context.applicationContext
        return withContext(Dispatchers.IO) {
            val bmp = decodeEmbeddedThumb(appCtx, uri)
            if (bmp != null) {
                val img = bmp.asImageBitmap()
                trackCache.put(uKey, img)
                if (folderKey.isNotBlank() && folderCache.get(folderKey) == null) {
                    folderCache.put(folderKey, img)
                }
                img
            } else {
                synchronized(missingUris) {
                    if (missingUris.size >= MAX_MISSES) {
                        val first = missingUris.firstOrNull()
                        if (first != null) missingUris.remove(first)
                    }
                    missingUris.add(uKey)
                }
                // Check again if sibling track populated folder cache while we decoded
                if (folderKey.isNotBlank()) folderCache.get(folderKey) else null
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
