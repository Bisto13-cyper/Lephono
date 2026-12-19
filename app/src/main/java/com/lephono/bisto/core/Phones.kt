package com.lephono.bisto.core

object Phones {
    private const val DEFAULT_CC = "+20"

    /**
     * Arabic-Indic (٠-٩) and Persian (۰-۹) digits are Unicode digits, so a plain
     * isDigit() filter kept them as they were and every number typed on an Arabic
     * keyboard fell through: no match in search, and a tel: URI the dialer refuses.
     * Everything is reduced to ASCII here, once, for the whole app.
     */
    fun digits(s: String): String = buildString(s.length) {
        for (c in s) {
            val ascii = when (c) {
                in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
                in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
                else -> c
            }
            if (ascii in '0'..'9') append(ascii)
        }
    }

    fun normalize(raw: String): String {
        val t = raw.trim()
        val d = digits(t)
        if (d.isEmpty()) return ""
        return when {
            t.startsWith("+") -> "+$d"
            d.startsWith("00") && d.length > 9 -> "+" + d.drop(2)
            d.startsWith("0") && d.length >= 9 -> DEFAULT_CC + d.drop(1)
            d.length >= 11 -> "+$d"
            d.length == 10 -> DEFAULT_CC + d
            else -> d
        }
    }

    fun tail(normalized: String, n: Int = 7): String {
        val d = digits(normalized)
        return if (d.length <= n) d else d.takeLast(n)
    }

    fun isCode(s: String): Boolean {
        val t = s.trim()
        return t.startsWith("*") || t.startsWith("#")
    }

    /** Groups digits for reading: 010 1234 5678, +20 10 1234 5678. */
    fun format(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        if (isCode(t)) return t
        val plus = t.startsWith("+")
        val d = digits(t)
        if (d.length < 7) return t
        val grouped = buildString {
            if (plus) append('+')
            var i = 0
            while (i < d.length) {
                val remaining = d.length - i
                val take = when {
                    remaining > 8 -> 3
                    remaining > 4 -> 4
                    else -> remaining
                }
                if (i > 0) append(' ')
                append(d.substring(i, i + take))
                i += take
            }
        }
        return grouped
    }
}
