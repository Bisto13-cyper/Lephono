package com.lephono.bisto.core

/**
 * Pure hex-colour parsing for the custom accent, kept out of the UI so it can be
 * unit-tested without Android. Colours are ARGB ints; 0 means "no custom colour"
 * (fully transparent is never a usable accent).
 */
object AccentColor {

    /**
     * Accepts "#RRGGBB", "RRGGBB" and "#AARRGGBB" (alpha kept). A 6-digit value gets
     * an opaque alpha. Anything else — wrong length, non-hex, empty — is null.
     */
    fun parseHex(input: String): Int? {
        val hex = input.trim().removePrefix("#")
        if (hex.length != 6 && hex.length != 8) return null
        val value = hex.toLongOrNull(16) ?: return null
        return if (hex.length == 6) (0xFF000000L or value).toInt() else value.toInt()
    }

    /** "#RRGGBB" for display in the picker; alpha is not shown. */
    fun formatHex(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)
}
