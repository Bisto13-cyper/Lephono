package com.lephono.bisto.core

/**
 * Pure hex-colour parsing for custom colours, kept out of the UI so it can be
 * unit-tested without Android. Colours are ARGB ints; 0 means "no custom
 * colour". Alpha is always forced opaque: an entered #00RRGGBB used to parse
 * to a non-zero but fully transparent colour, so the accent silently vanished
 * ("custom colour doesn't work") even though it had saved.
 */
object AccentColor {

    /** Accepts "#RGB", "#RRGGBB", "RRGGBB" and "#AARRGGBB" (alpha ignored). */
    fun parseHex(input: String): Int? {
        val hex = input.trim().removePrefix("#")
        val expanded = if (hex.length == 3) {
            buildString(6) { for (c in hex) { append(c); append(c) } }
        } else hex
        if (expanded.length != 6 && expanded.length != 8) return null
        val value = expanded.toLongOrNull(16) ?: return null
        return (0xFF000000L or (value and 0xFFFFFFL)).toInt()
    }

    /** "#RRGGBB" for display in the picker; alpha is not shown. */
    fun formatHex(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)
}
