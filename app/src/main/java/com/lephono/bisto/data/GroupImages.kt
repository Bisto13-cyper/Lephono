package com.lephono.bisto.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID

/** Group pictures live in the app's own files: no storage permission, no MediaStore row. */
object GroupImages {

    fun save(context: Context, uri: Uri): String? {
        return try {
            val dir = File(context.filesDir, "groups").apply { mkdirs() }
            val file = File(dir, UUID.randomUUID().toString() + ".jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            "file://" + file.absolutePath
        } catch (t: Throwable) {
            null
        }
    }
}
