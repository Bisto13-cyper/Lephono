package com.lephono.bisto.core

/**
 * Auto Theme by Time (1.9.28 item 32): pure schedule logic.
 *
 * Two chosen themes — each a reference to a gallery preset
 * ("preset:<id>") or a saved theme ("saved:<id>") — and the local
 * time of day each one starts. The device clock is the only input:
 * no network, no sunrise/sunset lookup, no alarm. The app checks on
 * resume (and when the setting changes) and applies the theme whose
 * period the clock is currently in; while the app stays open across
 * a boundary, nothing changes until the next resume. The UI says so.
 *
 * A period is identified by [periodKey]: the most recent boundary
 * (day-start or night-start) at or before now, plus the reference
 * that boundary selects. Applying records the key, so:
 *  - a manual theme change inside a period is not stomped on the
 *    next resume (the key is unchanged);
 *  - crossing a boundary, changing a chosen theme, or changing a
 *    start time produces a new key and applies on the next check;
 *  - being away for days still lands on the current period exactly
 *    once, with no replay of missed switches.
 */
object AutoTheme {

    enum class Slot { DAY, NIGHT }

    data class Config(
        val enabled: Boolean = false,
        /** "preset:<id>" or "saved:<id>"; "" = not chosen yet. */
        val dayRef: String = "",
        val nightRef: String = "",
        /** Minutes after local midnight, 0..1439. */
        val dayStartMinute: Int = 7 * 60,
        val nightStartMinute: Int = 19 * 60,
        /** Last applied [periodKey]; "" = never applied. */
        val lastPeriodKey: String = ""
    ) {
        val isValid: Boolean
            get() = isValidRef(dayRef) && isValidRef(nightRef) &&
                dayStartMinute in 0..1439 && nightStartMinute in 0..1439 &&
                dayStartMinute != nightStartMinute
    }

    const val REF_PRESET_PREFIX = "preset:"
    const val REF_SAVED_PREFIX = "saved:"

    fun presetRef(presetId: String): String = REF_PRESET_PREFIX + presetId
    fun savedRef(savedThemeId: String): String = REF_SAVED_PREFIX + savedThemeId

    fun isValidRef(ref: String): Boolean =
        (ref.startsWith(REF_PRESET_PREFIX) &&
            ref.length > REF_PRESET_PREFIX.length) ||
            (ref.startsWith(REF_SAVED_PREFIX) &&
                ref.length > REF_SAVED_PREFIX.length)

    fun refFor(config: Config, slot: Slot): String =
        if (slot == Slot.DAY) config.dayRef else config.nightRef

    /**
     * Which slot [minuteOfDay] falls in, or null when the config is
     * disabled/invalid. Handles either order of start times (a night
     * theme starting before the day theme is unusual but coherent:
     * each slot runs from its start until the other's start).
     */
    fun slotAt(config: Config, minuteOfDay: Int): Slot? {
        if (!config.enabled || !config.isValid) return null
        val minute = minuteOfDay.coerceIn(0, 1439)
        val day = config.dayStartMinute
        val night = config.nightStartMinute
        val isDay = if (day < night) {
            minute in day until night
        } else {
            minute >= day || minute < night
        }
        return if (isDay) Slot.DAY else Slot.NIGHT
    }

    /**
     * Identity of the period containing ([epochDay], [minuteOfDay]):
     * "<boundaryEpochDay>:<SLOT>:<boundaryMinute>:<ref>". Null when
     * disabled/invalid. Yesterday's boundaries are candidates, so the
     * small hours belong to the period that started the evening
     * before rather than to a period that has not started yet.
     */
    fun periodKey(config: Config, epochDay: Long, minuteOfDay: Int): String? {
        if (!config.enabled || !config.isValid) return null
        val minute = minuteOfDay.coerceIn(0, 1439)
        // (day, boundaryMinute, slot); pick the latest at or before now.
        val candidates = listOf(
            Triple(epochDay, config.dayStartMinute, Slot.DAY),
            Triple(epochDay, config.nightStartMinute, Slot.NIGHT),
            Triple(epochDay - 1, config.dayStartMinute, Slot.DAY),
            Triple(epochDay - 1, config.nightStartMinute, Slot.NIGHT)
        )
        val current = candidates
            .filter { (day, boundary, _) ->
                day < epochDay || boundary <= minute
            }
            .maxWithOrNull(
                compareBy<Triple<Long, Int, Slot>> { it.first }
                    .thenBy { it.second }
            ) ?: return null
        return "${current.first}:${current.third.name}:" +
            "${current.second}:${refFor(config, current.third)}"
    }

    /**
     * The slot to apply now, or null when nothing is due (disabled,
     * invalid, or this period was already applied — including the
     * case where the owner then changed the theme by hand).
     */
    fun dueSlot(config: Config, epochDay: Long, minuteOfDay: Int): Slot? {
        val key = periodKey(config, epochDay, minuteOfDay) ?: return null
        if (key == config.lastPeriodKey) return null
        return slotAt(config, minuteOfDay)
    }

    /** Minutes until the next switch and the slot it switches to. */
    fun nextSwitch(config: Config, minuteOfDay: Int): Pair<Int, Slot>? {
        if (!config.enabled || !config.isValid) return null
        val minute = minuteOfDay.coerceIn(0, 1439)
        fun until(boundary: Int): Int =
            (boundary - minute + 1440) % 1440
        val toDay = until(config.dayStartMinute)
        val toNight = until(config.nightStartMinute)
        // Exactly on a boundary that slot has just started; the next
        // switch is the other one (until() gives 0 for the current).
        return when {
            toDay == 0 -> toNight to Slot.NIGHT
            toNight == 0 -> toDay to Slot.DAY
            toDay < toNight -> toDay to Slot.DAY
            else -> toNight to Slot.NIGHT
        }
    }

    // ---- Codec (prefs / backup): one flat string -------------------
    // "v1|<enabled>|<dayRef>|<nightRef>|<dayStart>|<nightStart>|<lastKey>"
    // References and period keys never contain '|' (ids are ours/UUIDs).

    fun encode(config: Config): String = listOf(
        "v1",
        if (config.enabled) "1" else "0",
        config.dayRef,
        config.nightRef,
        config.dayStartMinute.toString(),
        config.nightStartMinute.toString(),
        config.lastPeriodKey
    ).joinToString("|")

    /** Tolerant decode; anything unusable reads as the default config. */
    fun decode(raw: String?): Config {
        if (raw.isNullOrBlank()) return Config()
        val parts = raw.split('|')
        if (parts.size < 6 || parts[0] != "v1") return Config()
        fun minuteAt(index: Int, fallback: Int): Int =
            parts.getOrNull(index)?.toIntOrNull()
                ?.takeIf { it in 0..1439 } ?: fallback
        return Config(
            enabled = parts[1] == "1",
            dayRef = parts[2].takeIf { isValidRef(it) } ?: "",
            nightRef = parts[3].takeIf { isValidRef(it) } ?: "",
            dayStartMinute = minuteAt(4, 7 * 60),
            nightStartMinute = minuteAt(5, 19 * 60),
            lastPeriodKey = parts.getOrNull(6) ?: ""
        )
    }
}
