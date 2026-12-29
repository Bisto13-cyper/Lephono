package com.lephono.bisto.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Call-screen customisation: backgrounds (general + per-contact), scrim dim/blur,
 * the end-call button's look, and which grid buttons are shown.
 *
 * Stored in its own SharedPreferences file so the settings UI (integration slice)
 * and the in-call screen can read/write it without touching [Prefs]/Settings.
 * Background images are copied into app-private `files/callbg/` at pick time
 * (see [importBackground]) so a revoked SAF grant or a deleted gallery photo
 * never breaks the call screen; only the private path is remembered.
 *
 * Precedence when resolving a background: per-contact > general > gradient
 * (the gradient itself is drawn by `ui/CallBackground.kt` when this returns null).
 */
object CallScreenPrefs {

    private const val PREFS = "lephono_call_screen"
    private const val KEY_GENERAL_BG = "general_bg_path"
    private const val KEY_CONTACT_BG_PREFIX = "contact_bg:"
    private const val KEY_DIM = "dim"
    private const val KEY_BLUR_DP = "blur_dp"
    private const val KEY_END_STYLE = "end_style"
    private const val KEY_END_COLOR = "end_color_hex"
    private const val KEY_END_SIZE_DP = "end_size_dp"
    private const val KEY_END_SHOW_LABEL = "end_show_label"
    private const val KEY_END_ICON = "end_icon"
    private const val KEY_SHOW_RECORD = "show_record"
    private const val KEY_SHOW_BLUETOOTH = "show_bluetooth"
    private const val KEY_SHOW_MORE = "show_more"

    /** Samsung-ish defaults: clearly dimmed photo, big red circle, phone-down icon. */
    const val DEFAULT_DIM = 0.45f
    const val DEFAULT_BLUR_DP = 0f
    const val DEFAULT_END_COLOR_HEX = "#E53935"
    const val DEFAULT_END_SIZE_DP = 72
    const val MIN_END_SIZE_DP = 48
    const val MAX_END_SIZE_DP = 112
    const val MAX_BLUR_DP = 40f
    private const val MAX_IMPORT_BYTES = 25L * 1024 * 1024

    // SQUARE added 1.9.26 item 1.6; geometry in core/EndButtonShape.
    // Backup/restore and prefs loading are name-based, so existing
    // CIRCLE/PILL values and old backups are unaffected.
    enum class EndButtonStyle { CIRCLE, PILL, SQUARE }
    enum class EndButtonIcon { PHONE_DOWN, X }

    data class Config(
        val generalBackgroundPath: String? = null,
        /** Dark scrim alpha over the background, 0f..0.8f. */
        val dim: Float = DEFAULT_DIM,
        /** Background blur radius in dp, 0f..[MAX_BLUR_DP] (API 31+; see CallBackground). */
        val blurRadiusDp: Float = DEFAULT_BLUR_DP,
        val endStyle: EndButtonStyle = EndButtonStyle.CIRCLE,
        val endColorHex: String = DEFAULT_END_COLOR_HEX,
        val endSizeDp: Int = DEFAULT_END_SIZE_DP,
        val endShowLabel: Boolean = false,
        val endIcon: EndButtonIcon = EndButtonIcon.PHONE_DOWN,
        val showRecord: Boolean = true,
        val showBluetooth: Boolean = true,
        val showMore: Boolean = true
    ) {
        /** ARGB int for [endColorHex], falling back to the default red. */
        val endColorArgb: Int get() = parseColorHex(endColorHex)
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): Config {
        val sp = prefs(context)
        return Config(
            generalBackgroundPath = sp.getString(KEY_GENERAL_BG, null)
                ?.takeIf { it.isNotBlank() && File(it).isFile },
            dim = sp.getFloat(KEY_DIM, DEFAULT_DIM).coerceIn(0f, 0.8f),
            blurRadiusDp = sp.getFloat(KEY_BLUR_DP, DEFAULT_BLUR_DP)
                .coerceIn(0f, MAX_BLUR_DP),
            endStyle = enumOrDefault(
                sp.getString(KEY_END_STYLE, null), EndButtonStyle.CIRCLE
            ),
            endColorHex = sp.getString(KEY_END_COLOR, null)
                ?.takeIf { parseColorHexOrNull(it) != null } ?: DEFAULT_END_COLOR_HEX,
            endSizeDp = sp.getInt(KEY_END_SIZE_DP, DEFAULT_END_SIZE_DP)
                .coerceIn(MIN_END_SIZE_DP, MAX_END_SIZE_DP),
            endShowLabel = sp.getBoolean(KEY_END_SHOW_LABEL, false),
            endIcon = enumOrDefault(
                sp.getString(KEY_END_ICON, null), EndButtonIcon.PHONE_DOWN
            ),
            showRecord = sp.getBoolean(KEY_SHOW_RECORD, true),
            showBluetooth = sp.getBoolean(KEY_SHOW_BLUETOOTH, true),
            showMore = sp.getBoolean(KEY_SHOW_MORE, true)
        )
    }

    /** Persist a whole [Config] (settings UI convenience). */
    fun save(context: Context, config: Config) {
        prefs(context).edit().apply {
            putOrRemove(KEY_GENERAL_BG, config.generalBackgroundPath)
            putFloat(KEY_DIM, config.dim.coerceIn(0f, 0.8f))
            putFloat(KEY_BLUR_DP, config.blurRadiusDp.coerceIn(0f, MAX_BLUR_DP))
            putString(KEY_END_STYLE, config.endStyle.name)
            putString(
                KEY_END_COLOR,
                config.endColorHex.takeIf { parseColorHexOrNull(it) != null }
                    ?: DEFAULT_END_COLOR_HEX
            )
            putInt(
                KEY_END_SIZE_DP,
                config.endSizeDp.coerceIn(MIN_END_SIZE_DP, MAX_END_SIZE_DP)
            )
            putBoolean(KEY_END_SHOW_LABEL, config.endShowLabel)
            putString(KEY_END_ICON, config.endIcon.name)
            putBoolean(KEY_SHOW_RECORD, config.showRecord)
            putBoolean(KEY_SHOW_BLUETOOTH, config.showBluetooth)
            putBoolean(KEY_SHOW_MORE, config.showMore)
        }.apply()
    }

    // ---- Individual setters (settings UI) ------------------------------------

    fun setGeneralBackgroundPath(context: Context, path: String?) {
        prefs(context).edit().putOrRemove(KEY_GENERAL_BG, path).apply()
    }

    fun setDim(context: Context, dim: Float) {
        prefs(context).edit().putFloat(KEY_DIM, dim.coerceIn(0f, 0.8f)).apply()
    }

    fun setBlurRadiusDp(context: Context, blurDp: Float) {
        prefs(context).edit()
            .putFloat(KEY_BLUR_DP, blurDp.coerceIn(0f, MAX_BLUR_DP)).apply()
    }

    fun setEndStyle(context: Context, style: EndButtonStyle) {
        prefs(context).edit().putString(KEY_END_STYLE, style.name).apply()
    }

    /** Ignores an unparseable [hex] so a bad settings value can't break the button. */
    fun setEndColorHex(context: Context, hex: String) {
        if (parseColorHexOrNull(hex) == null) return
        prefs(context).edit().putString(KEY_END_COLOR, hex.trim()).apply()
    }

    fun setEndSizeDp(context: Context, sizeDp: Int) {
        prefs(context).edit()
            .putInt(KEY_END_SIZE_DP, sizeDp.coerceIn(MIN_END_SIZE_DP, MAX_END_SIZE_DP))
            .apply()
    }

    fun setEndShowLabel(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_END_SHOW_LABEL, show).apply()
    }

    fun setEndIcon(context: Context, icon: EndButtonIcon) {
        prefs(context).edit().putString(KEY_END_ICON, icon.name).apply()
    }

    fun setShowRecord(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_RECORD, show).apply()
    }

    fun setShowBluetooth(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_BLUETOOTH, show).apply()
    }

    fun setShowMore(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_MORE, show).apply()
    }

    // ---- Per-contact backgrounds ----------------------------------------------
    // Keyed by the contact's lookup key (stable across edits, same key ContactStyle
    // uses). The in-call service resolves a number to its lookup key for us.

    fun contactBackgroundPath(context: Context, contactKey: String?): String? {
        if (contactKey.isNullOrBlank()) return null
        return prefs(context).getString(KEY_CONTACT_BG_PREFIX + contactKey, null)
            ?.takeIf { it.isNotBlank() && File(it).isFile }
    }

    fun contactBackgrounds(context: Context): Map<String, String> {
        val out = HashMap<String, String>()
        for ((key, value) in prefs(context).all) {
            if (!key.startsWith(KEY_CONTACT_BG_PREFIX)) continue
            val path = value as? String ?: continue
            if (path.isNotBlank() && File(path).isFile) {
                out[key.removePrefix(KEY_CONTACT_BG_PREFIX)] = path
            }
        }
        return out
    }

    /** Set (or clear, when [path] is null) one contact's background. Does not delete files. */
    fun setContactBackgroundPath(context: Context, contactKey: String, path: String?) {
        if (contactKey.isBlank()) return
        prefs(context).edit()
            .putOrRemove(KEY_CONTACT_BG_PREFIX + contactKey, path).apply()
    }

    /** Clear one contact's background and delete its private copy. */
    fun removeContactBackground(context: Context, contactKey: String) {
        val old = contactBackgroundPath(context, contactKey)
        setContactBackgroundPath(context, contactKey, null)
        deleteIfPrivate(context, old)
    }

    /** Clear the general background and delete its private copy. */
    fun removeGeneralBackground(context: Context) {
        val old = load(context).generalBackgroundPath
        setGeneralBackgroundPath(context, null)
        deleteIfPrivate(context, old)
    }

    /**
     * Background to show for a call: the contact's own image first, then the
     * general one, else null (caller draws the gradient).
     */
    fun resolveBackgroundPath(context: Context, contactKey: String?): String? =
        contactBackgroundPath(context, contactKey) ?: load(context).generalBackgroundPath

    // ---- Importing a picked image ----------------------------------------------

    /**
     * Copy a SAF-picked image into app-private `files/callbg/`, remember it as the
     * general background (or [contactKey]'s when given), delete the image it
     * replaced, and return the private path. Null on any failure; never throws.
     */
    suspend fun importBackground(
        context: Context,
        uri: Uri,
        contactKey: String? = null
    ): String? = withContext(Dispatchers.IO) {
        val path = copyImageToPrivate(context, uri, contactKey ?: "general")
            ?: return@withContext null
        val old = if (contactKey.isNullOrBlank()) {
            load(context).generalBackgroundPath
        } else {
            contactBackgroundPath(context, contactKey)
        }
        if (contactKey.isNullOrBlank()) {
            setGeneralBackgroundPath(context, path)
        } else {
            setContactBackgroundPath(context, contactKey, path)
        }
        if (old != path) deleteIfPrivate(context, old)
        path
    }

    /**
     * Blocking copy of [uri] into `files/callbg/`; call off the main thread.
     * Validates the bytes actually decode as an image and caps the size, so a
     * mis-picked file can't fill storage or crash the call screen later.
     */
    fun copyImageToPrivate(context: Context, uri: Uri, nameHint: String): String? {
        return try {
            val dir = backgroundDir(context)
            val safeHint = nameHint.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
                .take(40).ifBlank { "bg" }
            val dest = File(dir, "${safeHint}_${System.currentTimeMillis()}.img")
            var total = 0L
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { ins ->
                FileOutputStream(dest).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = ins.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_IMPORT_BYTES) {
                            dest.delete()
                            return null
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(dest.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                dest.delete()
                return null
            }
            dest.absolutePath
        } catch (t: Throwable) {
            null
        }
    }

    fun backgroundDir(context: Context): File =
        File(context.applicationContext.filesDir, "callbg").apply { mkdirs() }

    private fun deleteIfPrivate(context: Context, path: String?) {
        if (path.isNullOrBlank()) return
        try {
            val file = File(path)
            // Only ever delete inside our own callbg dir.
            if (file.parentFile?.canonicalPath == backgroundDir(context).canonicalPath) {
                file.delete()
            }
        } catch (t: Throwable) {
        }
    }

    // ---- Bitmap loading ----------------------------------------------------------

    /**
     * Decode [path] downsampled to roughly [targetWidth]x[targetHeight], apply EXIF
     * rotation, then centre-crop to the target aspect. Blocking; call off main.
     * Downsampling first is what keeps a 50MP gallery photo from OOM-ing the call.
     */
    fun loadCenterCropBitmap(
        path: String?,
        targetWidth: Int,
        targetHeight: Int
    ): Bitmap? {
        if (path.isNullOrBlank() || targetWidth <= 0 || targetHeight <= 0) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetWidth &&
                bounds.outHeight / (sample * 2) >= targetHeight
            ) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var bitmap = BitmapFactory.decodeFile(path, opts) ?: return null
            bitmap = applyExifRotation(path, bitmap)
            centerCrop(bitmap, targetWidth, targetHeight)
        } catch (t: Throwable) {
            null
        }
    }

    private fun centerCrop(bitmap: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        val targetAspect = targetWidth.toFloat() / targetHeight.toFloat()
        val aspect = bitmap.width.toFloat() / bitmap.height.toFloat()
        val cropWidth: Int
        val cropHeight: Int
        if (aspect > targetAspect) {
            cropHeight = bitmap.height
            cropWidth = (bitmap.height * targetAspect).toInt().coerceIn(1, bitmap.width)
        } else {
            cropWidth = bitmap.width
            cropHeight = (bitmap.width / targetAspect).toInt().coerceIn(1, bitmap.height)
        }
        if (cropWidth == bitmap.width && cropHeight == bitmap.height) return bitmap
        val x = (bitmap.width - cropWidth) / 2
        val y = (bitmap.height - cropHeight) / 2
        return try {
            Bitmap.createBitmap(bitmap, x, y, cropWidth, cropHeight)
        } catch (t: Throwable) {
            bitmap
        }
    }

    private fun applyExifRotation(path: String, bitmap: Bitmap): Bitmap {
        val degrees = try {
            when (ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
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

    // ---- Colour parsing ------------------------------------------------------------

    /** Parse "#RRGGBB", "#AARRGGBB" (with or without '#') to ARGB; null if invalid. */
    fun parseColorHexOrNull(hex: String?): Int? =
        // Shared parser: alpha forced opaque so #00RRGGBB cannot make the
        // end-call button invisible.
        hex?.let { com.lephono.bisto.core.AccentColor.parseHex(it) }

    fun parseColorHex(hex: String?): Int =
        parseColorHexOrNull(hex) ?: parseColorHexOrNull(DEFAULT_END_COLOR_HEX)!!

    // ---- Helpers ---------------------------------------------------------------------

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, fallback: T): T =
        try {
            if (name.isNullOrBlank()) fallback else enumValueOf<T>(name)
        } catch (t: Throwable) {
            fallback
        }

    private fun android.content.SharedPreferences.Editor.putOrRemove(
        key: String,
        value: String?
    ): android.content.SharedPreferences.Editor =
        if (value.isNullOrBlank()) remove(key) else putString(key, value)
}
