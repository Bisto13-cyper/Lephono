package com.lephono.bisto.core

/**
 * Pure dialpad entry editing (1.9.14): the number field is a real text
 * selection, not an append-only string. The cursor can sit anywhere, a
 * selection can cover part or all of the input, dialpad keys insert at the
 * cursor (replacing any selection), tap-delete removes the selection or
 * the character before the cursor, and long-press delete clears all.
 *
 * Offsets are always into the *raw* input; [formatted] describes the
 * grouped display text and how raw offsets map into it, so the Compose
 * visual transformation and these rules can never disagree.
 */
object DialpadInput {

    data class State(
        val text: String = "",
        val selectionStart: Int = text.length,
        val selectionEnd: Int = text.length
    ) {
        val start: Int get() = minOf(selectionStart, selectionEnd)
            .coerceIn(0, text.length)
        val end: Int get() = maxOf(selectionStart, selectionEnd)
            .coerceIn(0, text.length)
        val hasSelection: Boolean get() = start != end
    }

    /** Restore [text] (history tap, prefill) with the cursor at the end. */
    fun restored(text: String): State = State(text, text.length, text.length)

    fun selectAll(state: State): State =
        state.copy(selectionStart = 0, selectionEnd = state.text.length)

    /** Insert [insert] at the cursor, replacing any selection. */
    fun insert(state: State, insert: String): State {
        if (insert.isEmpty()) return state
        val next = state.text.substring(0, state.start) + insert +
            state.text.substring(state.end)
        val cursor = state.start + insert.length
        return State(next, cursor, cursor)
    }

    /**
     * Tap-delete: a selection is removed whole; otherwise the character
     * before the cursor goes. At position 0 with no selection, no-op.
     */
    fun delete(state: State): State = when {
        state.hasSelection -> {
            val next = state.text.substring(0, state.start) +
                state.text.substring(state.end)
            State(next, state.start, state.start)
        }
        state.start > 0 -> {
            val at = state.start
            val next = state.text.substring(0, at - 1) +
                state.text.substring(at)
            State(next, at - 1, at - 1)
        }
        else -> state
    }

    /** Long-press delete: clear the whole input. */
    fun clear(): State = State("", 0, 0)

    /**
     * A real edit arriving from the editable entry field (item 11):
     * hardware-keyboard typing, system-selection paste/cut, or a plain
     * cursor/selection move. [newText] is reduced to what the dialpad
     * can hold (digits, Arabic digits normalised, `*`/`#`, a leading
     * `+` only; spaces/dashes/letters dropped, capped like paste) and
     * the selection is remapped to the kept characters before each
     * endpoint, so typing or pasting mid-number lands the cursor after
     * the inserted text and a rejected character never moves it.
     */
    fun applyEdit(newText: String, selectionStart: Int, selectionEnd: Int): State {
        val start = selectionStart.coerceIn(0, newText.length)
        val end = selectionEnd.coerceIn(0, newText.length)
        val out = StringBuilder()
        var mappedStart = 0
        var mappedEnd = 0
        for ((index, c) in newText.withIndex()) {
            val kept: Char? = when {
                c in '0'..'9' -> c
                c in '٠'..'٩' -> '0' + (c - '٠')
                c in '۰'..'۹' -> '0' + (c - '۰')
                c == '*' || c == '#' -> c
                c == '+' && out.isEmpty() -> c
                else -> null
            }
            if (kept != null && out.length < 32) out.append(kept)
            if (index < start) mappedStart = out.length
            if (index < end) mappedEnd = out.length
        }
        if (start == newText.length) mappedStart = out.length
        if (end == newText.length) mappedEnd = out.length
        return State(out.toString(), mappedStart, mappedEnd)
    }

    /**
     * Clipboard text reduced to what the dialpad can hold, for paste at
     * the cursor (replacing any selection via [insert]): digits (Arabic
     * digits normalised), `*` and `#` for codes, and a `+` only when it
     * leads. Spaces, dashes and letters are dropped, so pasting
     * "+20 100-123" or "call *100# now" lands as a dialable string.
     * Capped so a huge clipboard cannot wedge the entry field.
     */
    fun sanitizedPaste(text: String?): String {
        if (text.isNullOrBlank()) return ""
        val out = StringBuilder()
        for (c in text.trim()) {
            when {
                c in '0'..'9' -> out.append(c)
                c in '٠'..'٩' -> out.append('0' + (c - '٠'))
                c in '۰'..'۹' -> out.append('0' + (c - '۰'))
                c == '*' || c == '#' -> out.append(c)
                c == '+' && out.isEmpty() -> out.append(c)
            }
            if (out.length >= 32) break
        }
        return out.toString()
    }

    // ---- Display formatting with an exact offset map ----

    /**
     * [text] is what is drawn; [rawToDisplay] has one entry per raw offset
     * (0..raw.length) giving the display offset for that cursor position.
     * Grouping spaces belong to the following group, so a cursor before a
     * digit draws before its group space only at a group boundary start.
     */
    data class Formatted(val text: String, val rawToDisplay: List<Int>) {
        fun toDisplay(rawOffset: Int): Int =
            rawToDisplay[rawOffset.coerceIn(0, rawToDisplay.size - 1)]

        fun toRaw(displayOffset: Int): Int {
            val d = displayOffset.coerceIn(0, text.length)
            // Nearest raw offset whose display position is <= d; a tap on a
            // grouping space lands before the next digit.
            var best = 0
            for (i in rawToDisplay.indices) {
                if (rawToDisplay[i] <= d) best = i
            }
            return best
        }
    }

    /**
     * Group a plain number like [Phones.format] (3-3-4 style from the
     * right), keeping every raw character addressable. Codes (`*…#`),
     * short inputs and anything with non-digit characters other than a
     * leading `+` are shown verbatim, exactly as [Phones.format] does.
     * [arabicDigits] swaps digit glyphs 1:1, so offsets are unaffected.
     */
    fun formatted(raw: String, arabicDigits: Boolean = false): Formatted {
        fun glyph(c: Char): Char =
            if (arabicDigits && c in '0'..'9') '٠' + (c - '0') else c
        val identity = Formatted(
            raw.map(::glyph).joinToString(""),
            (0..raw.length).toList()
        )
        if (raw.isEmpty() || Phones.isCode(raw)) return identity
        val plus = raw.startsWith("+")
        val digits = if (plus) raw.drop(1) else raw
        if (digits.length < 7 || digits.any { it !in '0'..'9' }) return identity

        // Group sizes from the left, mirroring Phones.format exactly.
        val groups = ArrayList<Int>()
        var remaining = digits.length
        while (remaining > 0) {
            val take = when {
                remaining > 8 -> 3
                remaining > 4 -> 4
                else -> remaining
            }
            groups.add(take)
            remaining -= take
        }
        val out = StringBuilder()
        val map = IntArray(raw.length + 1)
        var rawIndex = 0
        if (plus) {
            map[0] = 0
            out.append('+')
            rawIndex = 1
            map[1] = 1
        } else {
            map[0] = 0
        }
        groups.forEachIndexed { groupIndex, size ->
            if (groupIndex > 0) out.append(' ')
            repeat(size) {
                // Cursor before this digit: after any group space.
                map[rawIndex] = out.length
                out.append(glyph(raw[rawIndex]))
                rawIndex++
            }
            map[rawIndex] = out.length
        }
        return Formatted(out.toString(), map.toList())
    }
}
