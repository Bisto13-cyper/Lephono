package com.lephono.bisto.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Contact photos: decode once at row size, keep them in a small memory cache. */
object PhotoLoader {

    private val cache = LruCache<String, Bitmap>(80)

    /** Drop a cached decode (the provider thumbnail URI can survive a photo change). */
    fun invalidate(uriString: String?) {
        if (!uriString.isNullOrBlank()) cache.remove(uriString)
    }

    suspend fun load(context: Context, uriString: String?): Bitmap? {
        if (uriString.isNullOrBlank()) return null
        cache.get(uriString)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bitmap = decode(context, Uri.parse(uriString), target = 192)
            if (bitmap != null) cache.put(uriString, bitmap)
            bitmap
        }
    }

    /**
     * Reads a picked image, shrinks it, and hands back JPEG bytes for the
     * provider / local override. Decoded immediately while the picker's read
     * grant is alive, EXIF-rotated (gallery photos are usually stored
     * sideways), and flattened onto white so a transparent PNG does not
     * become a black square. Null when the pick cannot be decoded at all.
     */
    suspend fun toJpeg(context: Context, uri: Uri, max: Int = 512): ByteArray? =
        withContext(Dispatchers.IO) {
            val decoded = decode(context, uri, target = max) ?: return@withContext null
            val scaled = scaleDown(decoded, max)
            val flat = if (scaled.hasAlpha()) {
                Bitmap.createBitmap(
                    scaled.width, scaled.height, Bitmap.Config.ARGB_8888
                ).also { canvasBitmap ->
                    val canvas = Canvas(canvasBitmap)
                    canvas.drawColor(Color.WHITE)
                    canvas.drawBitmap(scaled, 0f, 0f, null)
                }
            } else {
                scaled
            }
            val out = ByteArrayOutputStream()
            if (!flat.compress(Bitmap.CompressFormat.JPEG, 88, out)) {
                return@withContext null
            }
            out.toByteArray().takeIf { it.isNotEmpty() }
        }

    private fun decode(context: Context, uri: Uri, target: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= target &&
                bounds.outHeight / (sample * 2) >= target
            ) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            applyExifRotation(context, uri, bitmap)
        } catch (t: Throwable) {
            null
        }
    }

    private fun applyExifRotation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val degrees = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                when (
                    ExifInterface(input).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                ) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (t: Throwable) {
            0f
        }
        if (degrees == 0f) return bitmap
        return try {
            val matrix = Matrix().apply { postRotate(degrees) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (t: Throwable) {
            bitmap
        }
    }

    private fun scaleDown(bitmap: Bitmap, max: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= max) return bitmap
        val ratio = max.toFloat() / largest.toFloat()
        return try {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } catch (t: Throwable) {
            bitmap
        }
    }
}
