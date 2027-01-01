package com.lephono.bisto.data

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.compose.ui.text.font.FontFamily
import com.lephono.bisto.core.CustomFontCore
import java.io.File
import java.io.InputStream
import java.util.UUID

/**
 * Custom Font Import store (1.9.28 item 34).
 *
 * Imported font files are copied into app-private storage
 * (filesDir/fonts/<id>.<ext>) — the picked document is never
 * referenced in place, so deleting/moving the original cannot break
 * the theme, and no storage permission is held. Metadata lives in
 * its own SharedPreferences file (core/CustomFont.kt codec).
 *
 * A file is kept only after two proofs: its magic bytes are a font
 * format Android loads (TTF/OTF/TTC; WOFF/WOFF2 are rejected by
 * name) and Typeface.createFromFile actually builds a typeface from
 * it. Anything else is deleted and reported as an honest error;
 * nothing is half-imported.
 *
 * Backup: [exportForBackup] returns each font's metadata + file as
 * Base64 for the Themes backup section, skipping (and naming) any
 * font over [CustomFontCore.BACKUP_MAX_BYTES] so one huge font
 * cannot bloat every backup. [importFromBackup] re-validates magic
 * bytes and typeface before writing. Wipe: filesDir and the prefs
 * file are cleared wholesale by the app-data wipe; [clearAll] is
 * for a targeted reset.
 */
object CustomFontStore {

    private const val PREFS = "lephono_custom_fonts"
    private const val KEY_FONTS = "fonts"
    private const val DIR = "fonts"

    sealed class ImportResult {
        data class Success(val meta: CustomFontCore.FontMeta) : ImportResult()
        /** Not a font file (bad magic bytes or unloadable). */
        object InvalidFont : ImportResult()
        /** A WOFF/WOFF2 web font, which Android cannot load. */
        object UnsupportedWoff : ImportResult()
        object TooLarge : ImportResult()
        object IoError : ImportResult()
    }

    /** One font as carried in a backup file. */
    data class BackupFont(
        val id: String,
        val name: String,
        val fileName: String,
        val sizeBytes: Long,
        val addedAt: Long,
        val base64: String
    )

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun fontsDir(context: Context): File =
        File(context.applicationContext.filesDir, DIR)

    fun list(context: Context): List<CustomFontCore.FontMeta> =
        CustomFontCore.decodeMetas(
            prefs(context).getString(KEY_FONTS, null)
        ).sortedBy { it.name.lowercase() }

    fun meta(context: Context, id: String): CustomFontCore.FontMeta? =
        list(context).firstOrNull { it.id == id }

    private fun store(context: Context, metas: List<CustomFontCore.FontMeta>) {
        prefs(context).edit()
            .putString(KEY_FONTS, CustomFontCore.encodeMetas(metas))
            .apply()
    }

    private fun fileFor(context: Context, meta: CustomFontCore.FontMeta): File =
        File(fontsDir(context), meta.fileName)

    /**
     * Copy the picked document into app storage and validate it.
     * Call on IO. The display name comes from the provider, falling
     * back to the URI's last segment.
     */
    fun importFont(context: Context, uri: Uri): ImportResult {
        val app = context.applicationContext
        val displayName = queryDisplayName(app, uri)
            ?: uri.lastPathSegment
        val id = UUID.randomUUID().toString()
        val dir = fontsDir(app)
        if (!dir.exists()) dir.mkdirs()
        val temp = File(dir, "$id.importing")
        try {
            val copied = app.contentResolver.openInputStream(uri)?.use { input ->
                copyCapped(input, temp, CustomFontCore.MAX_BYTES)
            } ?: return ImportResult.IoError
            if (copied < 0) return ImportResult.TooLarge
            if (copied < CustomFontCore.MIN_BYTES) {
                return ImportResult.InvalidFont
            }
            val header = ByteArray(4)
            temp.inputStream().use { it.read(header) }
            if (CustomFontCore.isWoff(header)) {
                return ImportResult.UnsupportedWoff
            }
            val format = CustomFontCore.detectFormat(header)
                ?: return ImportResult.InvalidFont
            if (!isLoadableTypeface(temp)) return ImportResult.InvalidFont

            val fileName = "$id.${format.extension}"
            val target = File(dir, fileName)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            val meta = CustomFontCore.FontMeta(
                id = id,
                name = CustomFontCore.sanitizeDisplayName(displayName),
                fileName = fileName,
                sizeBytes = target.length(),
                addedAt = System.currentTimeMillis()
            )
            store(app, list(app) + meta)
            return ImportResult.Success(meta)
        } catch (t: Throwable) {
            return ImportResult.IoError
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    /** Bytes copied, or -1 when the stream exceeds [cap]. */
    private fun copyCapped(input: InputStream, target: File, cap: Long): Long {
        var total = 0L
        val buffer = ByteArray(64 * 1024)
        target.outputStream().use { output ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > cap) return -1
                output.write(buffer, 0, read)
            }
        }
        return total
    }

    private fun isLoadableTypeface(file: File): Boolean = try {
        Typeface.createFromFile(file) != null
    } catch (t: Throwable) {
        false
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? =
        try {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        } catch (t: Throwable) {
            null
        }

    /**
     * Delete a font file + metadata. The caller resets any setting
     * still pointing at it (the UI does); a dangling "custom:<id>"
     * style renders in the default font, never a crash.
     */
    fun delete(context: Context, id: String): Boolean {
        val app = context.applicationContext
        val meta = meta(app, id) ?: return false
        familyCache.remove(id)
        fileFor(app, meta).delete()
        store(app, list(app).filter { it.id != id })
        return true
    }

    fun clearAll(context: Context) {
        val app = context.applicationContext
        familyCache.clear()
        fontsDir(app).listFiles()?.forEach { it.delete() }
        prefs(app).edit().clear().apply()
    }

    // ---- Rendering ---------------------------------------------------

    private val familyCache = HashMap<String, FontFamily>()

    /**
     * Compose font family for a "custom:<id>" style, or null when
     * the style is not custom or the file is missing/unloadable
     * (ui/Theme.kt then falls back to the default font).
     */
    fun fontFamily(context: Context, style: String): FontFamily? {
        val id = CustomFontCore.fontIdFromStyle(style) ?: return null
        familyCache[id]?.let { return it }
        val app = context.applicationContext
        val meta = meta(app, id) ?: return null
        val file = fileFor(app, meta)
        if (!file.isFile) return null
        val typeface = try {
            Typeface.createFromFile(file)
        } catch (t: Throwable) {
            null
        } ?: return null
        val family = FontFamily(typeface)
        familyCache[id] = family
        return family
    }

    // ---- Backup --------------------------------------------------------

    /**
     * Fonts for the backup file plus the names skipped for size, so
     * the export can say honestly what was left out. Call on IO.
     */
    fun exportForBackup(
        context: Context
    ): Pair<List<BackupFont>, List<String>> {
        val app = context.applicationContext
        val included = ArrayList<BackupFont>()
        val skipped = ArrayList<String>()
        for (meta in list(app)) {
            val file = fileFor(app, meta)
            if (!file.isFile) continue
            if (file.length() > CustomFontCore.BACKUP_MAX_BYTES) {
                skipped.add(meta.name.ifBlank { meta.id })
                continue
            }
            try {
                included.add(
                    BackupFont(
                        id = meta.id,
                        name = meta.name,
                        fileName = meta.fileName,
                        sizeBytes = file.length(),
                        addedAt = meta.addedAt,
                        base64 = Base64.encodeToString(
                            file.readBytes(), Base64.NO_WRAP
                        )
                    )
                )
            } catch (t: Throwable) {
                skipped.add(meta.name.ifBlank { meta.id })
            }
        }
        return included to skipped
    }

    /**
     * Restore backup fonts, re-validating each file before keeping
     * it. Existing ids are replaced. Returns how many were restored.
     * Call on IO.
     */
    fun importFromBackup(context: Context, fonts: List<BackupFont>): Int {
        val app = context.applicationContext
        val dir = fontsDir(app)
        if (!dir.exists()) dir.mkdirs()
        var restored = 0
        val metas = list(app).toMutableList()
        for (font in fonts) {
            if (!CustomFontCore.isValidFontId(font.id)) continue
            val bytes = try {
                Base64.decode(font.base64, Base64.NO_WRAP)
            } catch (t: Throwable) {
                continue
            }
            if (bytes.size < CustomFontCore.MIN_BYTES ||
                bytes.size > CustomFontCore.MAX_BYTES
            ) {
                continue
            }
            val format = CustomFontCore.detectFormat(bytes.copyOf(4))
                ?: continue
            val fileName = "${font.id}.${format.extension}"
            val target = File(dir, fileName)
            try {
                target.writeBytes(bytes)
                if (!isLoadableTypeface(target)) {
                    target.delete()
                    continue
                }
            } catch (t: Throwable) {
                target.delete()
                continue
            }
            familyCache.remove(font.id)
            metas.removeAll { it.id == font.id }
            metas.add(
                CustomFontCore.FontMeta(
                    id = font.id,
                    name = CustomFontCore.sanitizeDisplayName(font.name)
                        .ifBlank { font.name.take(60) },
                    fileName = fileName,
                    sizeBytes = target.length(),
                    addedAt = font.addedAt
                )
            )
            restored++
        }
        if (restored > 0) store(app, metas)
        return restored
    }
}
