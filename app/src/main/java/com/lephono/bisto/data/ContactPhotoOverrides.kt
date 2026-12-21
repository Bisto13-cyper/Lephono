package com.lephono.bisto.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID

/**
 * Lephono-local contact photo override (1.9): the fallback that makes editing
 * an old device contact's photo always succeed.
 *
 * Some contacts cannot take a provider photo write at all: the aggregate's
 * raw contacts may belong to read-only sync adapters (messengers), a SIM
 * store, or an account whose adapter silently drops Photo rows. Previously
 * the write just failed and the old photo stayed, so the contact looked
 * uneditable. Now, when every provider strategy in [ContactExtras.setPhoto]
 * is refused, the picked JPEG is copied into app-private storage and
 * remembered here by lookup key; [ContactsRepo] prefers it over the provider
 * thumbnail everywhere a contact photo is shown. A stored empty value is a
 * tombstone: the owner removed the photo but the provider refused the
 * delete, so Lephono hides it locally instead.
 */
object ContactPhotoOverrides {

    private const val PREFS = "lephono_photo_overrides"
    private const val DIR = "contact_photos"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun dir(context: Context): File =
        File(context.applicationContext.filesDir, DIR).apply { mkdirs() }

    /**
     * Every override, keyed by lookup key. A null value is the removal
     * tombstone; a missing key means "use the provider photo".
     */
    fun all(context: Context): Map<String, String?> {
        val out = HashMap<String, String?>()
        val directory = dir(context)
        for ((key, value) in prefs(context).all) {
            val name = value as? String ?: continue
            if (name.isBlank()) {
                out[key] = null
            } else {
                val file = File(directory, name)
                // A vanished file must not blank the contact forever; fall
                // back to whatever the provider has.
                if (file.isFile) out[key] = Uri.fromFile(file).toString()
            }
        }
        return out
    }

    /** Store [jpeg] as the local photo for [lookupKey]; returns its file URI. */
    fun store(context: Context, lookupKey: String, jpeg: ByteArray): String? {
        if (lookupKey.isBlank() || jpeg.isEmpty()) return null
        return try {
            val directory = dir(context)
            // Unique name per save: PhotoLoader caches by URI, so reusing a
            // name would keep showing the previous photo.
            val name = "photo_${UUID.randomUUID()}.jpg"
            val tmp = File(directory, "$name.tmp")
            tmp.writeBytes(jpeg)
            val dest = File(directory, name)
            if (!tmp.renameTo(dest)) {
                tmp.delete()
                return null
            }
            val old = prefs(context).getString(lookupKey, null)
            prefs(context).edit().putString(lookupKey, name).apply()
            if (!old.isNullOrBlank() && old != name) File(directory, old).delete()
            Uri.fromFile(dest).toString()
        } catch (t: Throwable) {
            null
        }
    }

    /** Hide the provider photo locally (removal the provider refused). */
    fun hide(context: Context, lookupKey: String) {
        if (lookupKey.isBlank()) return
        deleteFile(context, lookupKey)
        prefs(context).edit().putString(lookupKey, "").apply()
    }

    /** Forget any override; the provider photo shows again. */
    fun clear(context: Context, lookupKey: String) {
        if (lookupKey.isBlank()) return
        deleteFile(context, lookupKey)
        prefs(context).edit().remove(lookupKey).apply()
    }

    private fun deleteFile(context: Context, lookupKey: String) {
        val old = prefs(context).getString(lookupKey, null)
        if (!old.isNullOrBlank()) {
            try {
                File(dir(context), old).delete()
            } catch (t: Throwable) {
            }
        }
    }
}
