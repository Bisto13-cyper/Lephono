package com.lephono.bisto.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Contact photos: decode once at row size, keep them in a small memory cache. */
object PhotoLoader {

    private val cache = LruCache<String, Bitmap>(80)

    suspend fun load(context: Context, uriString: String?): Bitmap? {
        if (uriString.isNullOrBlank()) return null
        cache.get(uriString)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val uri = Uri.parse(uriString)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                var sample = 1
                val target = 128
                while (bounds.outWidth / (sample * 2) >= target) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bitmap = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
                if (bitmap != null) cache.put(uriString, bitmap)
                bitmap
            } catch (t: Throwable) {
                null
            }
        }
    }

    /** Reads a picked image, shrinks it, and hands back JPEG bytes for the provider. */
    suspend fun toJpeg(context: Context, uri: Uri, max: Int = 512): ByteArray? =
        withContext(Dispatchers.IO) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= max) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bitmap = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                } ?: return@withContext null
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                out.toByteArray()
            } catch (t: Throwable) {
                null
            }
        }
}
