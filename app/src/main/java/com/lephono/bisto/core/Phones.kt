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
                in '\uFF10'..'\uFF19' -> '0' + (c - '\uFF10')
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
            (t.startsWith("+") || t.startsWith("\uFF0B")) -> "+$d"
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

    /**
     * A complete USSD / MMI code, normalised (Arabic-Indic digits become ASCII,
     * spaces dropped), or null when [s] is not one.
     *
     * Accepted shapes (GSM 22.030 MMI, plus the `*#*#…#*#*` service codes):
     *  - `*100#`, `*123*1*2#`        activation, `*` separated parameters
     *  - `**21*01012345678#`         registration (parameter may carry a `+`)
     *  - `#31#`, `##002#`            deactivation / erasure
     *  - `*#06#`, `*#21#`            interrogation
     *  - `*#*#4636#*#*`              hidden service code
     *
     * Rejected on purpose: a bare prefix (`*`, `*#`), a code with no closing
     * `#` (`*100` — dialling that as a voice call to "100" is the bug this
     * guards), letters, and plain numbers (`010…`, `+20…`, `100#`).
     */
    /**
     * Batch D item 12: one ASCII reduction for codes — Arabic-Indic,
     * Persian and fullwidth digits, fullwidth ＊＃＋, and every space
     * variant (incl. narrow NBSP) dropped. SmartText detection and the
     * dialer share this via [ussdCode], so they cannot disagree.
     */
    private fun codeAscii(s: String): String = buildString(s.length) {
        for (c in s.trim()) {
            when {
                c == ' ' || c == '\u00A0' || c == '\u202F' -> Unit
                // Bidi / zero-width marks carriers wrap codes in
                // (RLM, embeddings, isolates, BOM): not part of the code.
                c in '\u200B'..'\u200F' || c in '\u202A'..'\u202E' ||
                    c in '\u2066'..'\u2069' || c == '\uFEFF' -> Unit
                c in '\u0660'..'\u0669' -> append('0' + (c - '\u0660'))
                c in '\u06F0'..'\u06F9' -> append('0' + (c - '\u06F0'))
                c in '\uFF10'..'\uFF19' -> append('0' + (c - '\uFF10'))
                c == '\uFF0A' || c == '\u066D' || c == '\u2217' -> append('*')
                c == '\uFF03' -> append('#')
                c == '\uFF0B' -> append('+')
                else -> append(c)
            }
        }
    }

    fun ussdCode(s: String): String? {
        val t = codeAscii(s)
        return if (USSD_REGEX.matches(t)) t else null
    }

    fun isUssd(s: String): Boolean = ussdCode(s) != null

    /** Hidden service code (*#*#4636#*#*): only the system dialer can run it;
     *  sendUssdRequest rejects it, so callers hand it off instead. */
    fun isServiceCode(s: String): Boolean =
        ussdCode(s)?.startsWith("*#*#") == true

    /** A USSD menu reply, normalised (Arabic digits, spaces), or null. */
    fun ussdReply(s: String): String? {
        val t = codeAscii(s)
        return t.takeIf { it.isNotEmpty() && it.length <= 32 &&
            it.all { ch -> ch in '0'..'9' || ch == '*' || ch == '#' || ch == '+' } }
    }

    /**
     * True for anything that is meant to be a code rather than a number,
     * complete or not. Callers use this to refuse voice-dialling a half-typed
     * code; use [isUssd] to decide whether it can actually be sent.
     */
    fun isCode(s: String): Boolean {
        val t = codeAscii(s)
        return t.startsWith("*") || t.startsWith("#")
    }

    /** Why a USSD request failed, mapped from TelephonyManager's raw codes. */
    enum class UssdFailure {
        /** USSD_RETURN_FAILURE (-1): the network answered with an error. */
        RETURN_FAILURE,

        /** USSD_ERROR_SERVICE_UNAVAIL (-2): no USSD service on this line. */
        SERVICE_UNAVAILABLE,

        /** USSD_ERROR_NOT_ALLOWED (-3, Android 17 QPR2): app not exempt. */
        NOT_ALLOWED,

        /** Anything else the platform hands back. */
        UNKNOWN
    }

    fun ussdFailure(failureCode: Int): UssdFailure = when (failureCode) {
        -1 -> UssdFailure.RETURN_FAILURE
        -2 -> UssdFailure.SERVICE_UNAVAILABLE
        -3 -> UssdFailure.NOT_ALLOWED
        else -> UssdFailure.UNKNOWN
    }

    /**
     * The dialpad SIM selector's cycle: Auto (null) -> first line -> second
     * line -> … -> Auto. A [current] subId that is no longer present (SIM
     * removed, stale preference) restarts at Auto instead of sticking.
     */
    fun nextSimSelection(current: Int?, subIds: List<Int>): Int? {
        if (subIds.isEmpty()) return null
        if (current == null) return subIds.first()
        val index = subIds.indexOf(current)
        if (index < 0) return null
        return subIds.getOrNull(index + 1)
    }

    /** [saved] if that line still exists, otherwise Auto (null). */
    fun resolveSimSelection(saved: Int?, subIds: List<Int>): Int? =
        saved?.takeIf { it in subIds }

    private val USSD_REGEX = Regex(
        """(?:\*#\*#[0-9]+#\*#\*|(?:\*{1,2}|#{1,2}|\*#)[0-9]+(?:\*[0-9+]+)*#)"""
    )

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
