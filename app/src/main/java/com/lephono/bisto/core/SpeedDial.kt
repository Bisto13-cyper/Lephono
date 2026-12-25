package com.lephono.bisto.core

/**
 * Speed dial slots 1..9 (Batch C item 7). Pure and unit-tested.
 *
 * Every slot is empty by default: nothing is prefilled, not even slot 1
 * (the voicemail number is the owner's to set). A slot holds either a
 * phone number or a complete USSD/MMI code; tapping it must route codes
 * to the USSD path and numbers to the call path, and a half-typed code
 * must never be voice-dialled as digits.
 */
object SpeedDial {

    val SLOTS: List<String> = (1..9).map { it.toString() }

    enum class Action { EMPTY, CALL, USSD, INVALID_CODE }

    /** What tapping [target] should do. */
    fun actionFor(target: String?): Action {
        val t = target?.trim().orEmpty()
        return when {
            t.isBlank() -> Action.EMPTY
            Phones.ussdCode(t) != null -> Action.USSD
            Phones.isCode(t) -> Action.INVALID_CODE
            Phones.digits(t).isEmpty() -> Action.INVALID_CODE
            else -> Action.CALL
        }
    }

    /**
     * [map] with [slot] set to [value] (trimmed), or removed when [value]
     * is blank. Unknown slots are ignored, so a corrupt map can never
     * grow a tenth slot. Other slots are untouched (isolation).
     */
    fun withSlot(
        map: Map<String, String>,
        slot: String,
        value: String
    ): Map<String, String> {
        if (slot !in SLOTS) return sanitized(map)
        val clean = sanitized(map).toMutableMap()
        val v = value.trim()
        if (v.isBlank()) clean.remove(slot) else clean[slot] = v
        return clean
    }

    fun cleared(map: Map<String, String>, slot: String): Map<String, String> =
        withSlot(map, slot, "")

    /** Only slots 1..9 with a non-blank, trimmed target survive. */
    fun sanitized(map: Map<String, String>): Map<String, String> =
        SLOTS.mapNotNull { slot ->
            map[slot]?.trim()?.takeIf { it.isNotBlank() }?.let { slot to it }
        }.toMap()
}
