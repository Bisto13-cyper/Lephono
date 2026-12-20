package com.lephono.bisto.core

/**
 * T9 keys are computed here and never taken from a keyboard: Arabic keypads differ
 * between OEMs, so the mapping has to be ours on both sides of the comparison.
 */
object T9 {

    private val ARABIC: Map<Char, Char> = buildMap {
        for (c in "ابتثأإآٱ") put(c, '2')
        for (c in "جحخ") put(c, '3')
        for (c in "دذرز") put(c, '4')
        for (c in "سشصض") put(c, '5')
        for (c in "طظعغ") put(c, '6')
        for (c in "فقكل") put(c, '7')
        for (c in "منهوؤ") put(c, '8')
        for (c in "يىئءة") put(c, '9')
    }

    private val LATIN: Map<Char, Char> = buildMap {
        for (c in "abc") put(c, '2')
        for (c in "def") put(c, '3')
        for (c in "ghi") put(c, '4')
        for (c in "jkl") put(c, '5')
        for (c in "mno") put(c, '6')
        for (c in "pqrs") put(c, '7')
        for (c in "tuv") put(c, '8')
        for (c in "wxyz") put(c, '9')
    }

    /** Arabic to Latin, only so that "Ahmed" and "احمد" meet on one key. */
    private val TRANSLIT: Map<Char, Char> = buildMap {
        put('ا', 'a'); put('أ', 'a'); put('إ', 'a'); put('آ', 'a'); put('ٱ', 'a')
        put('ب', 'b'); put('ت', 't'); put('ث', 't'); put('ج', 'g'); put('ح', 'h')
        put('خ', 'k'); put('د', 'd'); put('ذ', 'z'); put('ر', 'r'); put('ز', 'z')
        put('س', 's'); put('ش', 's'); put('ص', 's'); put('ض', 'd'); put('ط', 't')
        put('ظ', 'z'); put('ع', 'a'); put('غ', 'g'); put('ف', 'f'); put('ق', 'k')
        put('ك', 'k'); put('ل', 'l'); put('م', 'm'); put('ن', 'n'); put('ه', 'h')
        put('و', 'w'); put('ي', 'y'); put('ى', 'y'); put('ئ', 'y'); put('ؤ', 'w')
        put('ء', 'a'); put('ة', 'h')
    }

    private fun stripMarks(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            val code = c.code
            val isMark = (code in 0x064B..0x0652) || code == 0x0640 || code == 0x0670 ||
                (code in 0x0610..0x061A) || (code in 0x06D6..0x06ED)
            if (!isMark) sb.append(c)
        }
        return sb.toString()
    }

    /** Same normalisation for the stored name and for the typed query. */
    fun normalizeName(input: String): String {
        val s = stripMarks(input).lowercase()
        val sb = StringBuilder(s.length)
        for (c in s) {
            val mapped = when (c) {
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ى' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                'ئ' -> 'ي'
                // German umlauts fold to their base letter so "Müller" is found by
                // typing "muller" and gets a full T9 key instead of a gap.
                'ä' -> 'a'
                'ö' -> 'o'
                'ü' -> 'u'
                else -> c
            }
            // ß is two letters when spelled out, so it cannot fold to one char:
            // "Straße" and "Strasse" must land on the same key.
            if (c == 'ß') sb.append("ss")
            else if (mapped.isLetterOrDigit()) sb.append(mapped)
        }
        return sb.toString()
    }

    fun arabicKey(input: String): String = buildString {
        for (c in normalizeName(input)) {
            val k = ARABIC[c]
            if (k != null) append(k)
        }
    }

    fun latinKey(input: String): String = buildString {
        for (c in normalizeName(input)) {
            val k = LATIN[c]
            if (k != null) append(k)
        }
    }

    private fun translitKey(input: String): String = buildString {
        for (c in normalizeName(input)) {
            val l = TRANSLIT[c]
            if (l != null) {
                val k = LATIN[l]
                if (k != null) append(k)
            } else {
                val k = LATIN[c]
                if (k != null) append(k)
            }
        }
    }

    /** Every key a name can be found by. Duplicates removed, empties dropped. */
    fun keysFor(name: String): List<String> {
        val out = LinkedHashSet<String>(4)
        arabicKey(name).takeIf { it.isNotEmpty() }?.let { out.add(it) }
        latinKey(name).takeIf { it.isNotEmpty() }?.let { out.add(it) }
        translitKey(name).takeIf { it.isNotEmpty() }?.let { out.add(it) }
        return out.toList()
    }
}
