package com.lephono.bisto.core

/**
 * Custom Font Import (1.9.28 item 34): pure rules.
 *
 * An imported font joins the existing font settings as a font-style
 * value "custom:<fontId>" (see [styleValue]), so it can be the app
 * font ([Settings.fontStyle]) or one section's font
 * ([SectionThemeOverride.fontStyle]) through the same paths the
 * builtin styles use. ThemeEngine.sanitizedFontStyle accepts the
 * shape; the file itself lives in app-private storage
 * (data/CustomFontStore.kt) and ui/Theme.kt loads it.
 *
 * Format honesty: Android's Typeface loads TTF, OTF and TTC font
 * files. WOFF/WOFF2 are web formats Android cannot load, so they are
 * rejected by name instead of being copied in and silently falling
 * back. Magic bytes decide, never the file extension — a renamed
 * text file is not a font, and the store additionally proves the
 * file with Typeface.createFromFile before keeping it.
 */
object CustomFontCore {

    /** Hard cap for one imported font file (20 MiB). */
    const val MAX_BYTES: Long = 20L * 1024 * 1024

    /** Anything smaller cannot be a real font file. */
    const val MIN_BYTES: Long = 512

    /**
     * Backup cap per font: the backup is one JSON file, so a font
     * larger than this is named as skipped instead of bloating every
     * backup. The font keeps working on this device either way.
     */
    const val BACKUP_MAX_BYTES: Long = 8L * 1024 * 1024

    enum class Format(val extension: String) {
        TTF("ttf"), OTF("otf"), TTC("ttc")
    }

    /**
     * Format from the first bytes, or null when the header is not a
     * font Android can load (including WOFF/WOFF2 — see [isWoff]).
     */
    fun detectFormat(header: ByteArray): Format? {
        if (header.size < 4) return null
        val b0 = header[0].toInt() and 0xFF
        val b1 = header[1].toInt() and 0xFF
        val b2 = header[2].toInt() and 0xFF
        val b3 = header[3].toInt() and 0xFF
        fun tag(text: String): Boolean =
            b0 == text[0].code && b1 == text[1].code &&
                b2 == text[2].code && b3 == text[3].code
        return when {
            // TrueType: version 1.0, or the legacy 'true' tag.
            b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00 ->
                Format.TTF
            tag("true") -> Format.TTF
            tag("OTTO") -> Format.OTF
            tag("ttcf") -> Format.TTC
            else -> null
        }
    }

    /** WOFF/WOFF2 header: a real font, but not one Android can load. */
    fun isWoff(header: ByteArray): Boolean {
        if (header.size < 4) return false
        val tag = String(header, 0, 4, Charsets.US_ASCII)
        return tag == "wOFF" || tag == "wOF2"
    }

    // ---- Font-style value ------------------------------------------

    private const val STYLE_PREFIX = "custom:"

    fun styleValue(fontId: String): String = STYLE_PREFIX + fontId

    /** Font id inside a "custom:<id>" style, or null for any other. */
    fun fontIdFromStyle(style: String?): String? {
        if (style == null || !style.startsWith(STYLE_PREFIX)) return null
        val id = style.removePrefix(STYLE_PREFIX)
        return id.takeIf { isValidFontId(it) }
    }

    fun isCustomStyle(style: String?): Boolean =
        fontIdFromStyle(style) != null

    /** Ids are ours (UUIDs); keep the charset codec-safe regardless. */
    fun isValidFontId(id: String): Boolean =
        id.length in 1..64 && id.all { it.isLetterOrDigit() || it == '-' }

    /**
     * Display name from a picked file name: no path, no font
     * extension, no control characters, capped. "" when nothing
     * usable remains (the UI then shows its own fallback label).
     */
    fun sanitizeDisplayName(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var name = raw.substringAfterLast('/').substringAfterLast('\\')
        val dot = name.lastIndexOf('.')
        if (dot >= 0) {
            val ext = name.substring(dot + 1).lowercase()
            if (ext in listOf("ttf", "otf", "ttc", "woff", "woff2")) {
                name = name.substring(0, dot)
            }
        }
        return name
            .filter { it.code >= 0x20 }
            .trim()
            .take(60)
            .trim()
    }

    // ---- Metadata codec (prefs) -------------------------------------
    // One line per font: id \t name \t fileName \t sizeBytes \t addedAt
    // Names are sanitized on the way in; tabs/newlines are stripped
    // again here so a hand-edited value cannot corrupt the codec.

    data class FontMeta(
        val id: String,
        val name: String,
        val fileName: String,
        val sizeBytes: Long,
        val addedAt: Long
    )

    fun encodeMetas(metas: List<FontMeta>): String =
        metas.joinToString("\n") { meta ->
            listOf(
                meta.id,
                meta.name.replace('\t', ' ').replace('\n', ' '),
                meta.fileName,
                meta.sizeBytes.toString(),
                meta.addedAt.toString()
            ).joinToString("\t")
        }

    fun decodeMetas(raw: String?): List<FontMeta> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split('\n').mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 5) return@mapNotNull null
            val id = parts[0]
            val fileName = parts[2]
            // A stored file name must stay inside the fonts folder.
            if (!isValidFontId(id) || fileName.contains('/') ||
                fileName.contains('\\') || fileName.isBlank()
            ) {
                return@mapNotNull null
            }
            FontMeta(
                id = id,
                name = parts[1],
                fileName = fileName,
                sizeBytes = parts[3].toLongOrNull() ?: 0L,
                addedAt = parts[4].toLongOrNull() ?: 0L
            )
        }.distinctBy { it.id }
    }
}
