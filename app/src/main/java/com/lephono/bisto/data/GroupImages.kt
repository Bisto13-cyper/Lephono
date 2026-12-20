package com.lephono.bisto.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.util.UUID

/** Group pictures live in the app's own files: no storage permission, no MediaStore row. */
object GroupImages {

    /**
     * Copy a SAF-picked image into app-private storage, downscaled to at most
     * [MAX_EDGE]px JPEG so a 50MP photo does not sit in filesDir at full size.
     * Falls back to a raw copy when the image cannot be decoded as a bitmap.
     * Returns the file:// URI stored on the group, or null.
     */
    fun save(context: Context, uri: Uri): String? {
        return try {
            val dir = File(context.filesDir, "groups").apply { mkdirs() }
            val file = File(dir, UUID.randomUUID().toString() + ".jpg")
            val bitmap = decodeSampled(context, uri)
            if (bitmap != null) {
                file.outputStream().use { output ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                } ?: return null
            }
            if (file.length() == 0L) {
                file.delete()
                return null
            }
            "file://" + file.absolutePath
        } catch (t: Throwable) {
            null
        }
    }

    /** Save [uri] as the group's new picture and delete the replaced file. */
    fun replace(context: Context, uri: Uri, oldImage: String?): String? {
        val saved = save(context, uri) ?: return null
        if (oldImage != null && oldImage != saved) delete(context, oldImage)
        return saved
    }

    /** Delete a stored group picture. Only ever touches filesDir/groups. */
    fun delete(context: Context, image: String?) {
        if (image.isNullOrBlank()) return
        try {
            val dir = File(context.filesDir, "groups").canonicalFile
            val file = File(Uri.parse(image).path ?: return).canonicalFile
            if (file.parentFile == dir) file.delete()
        } catch (t: Throwable) {
        }
    }

    private fun decodeSampled(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_EDGE) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    }

    private const val MAX_EDGE = 1024
}
