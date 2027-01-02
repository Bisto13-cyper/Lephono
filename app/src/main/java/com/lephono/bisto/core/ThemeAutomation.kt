package com.lephono.bisto.core

/**
 * Theme structure (1.9.30): Manual / Gallery / Automation / App icons.
 *
 * One coherent model, replacing the 1.9.28 day/night pair:
 *
 *  - There is always a DEFAULT theme, never subject to time. The
 *    default is the manual theme while Manual is enabled, otherwise
 *    the default snapshot chosen from the gallery (initially the
 *    theme the owner already had). Automation off, or a time no
 *    slot covers, shows the default — never a blank/unknown theme.
 *  - Manual is the hand customization. Enabling it makes it the
 *    default; disabling keeps the edits stored but the gallery
 *    default shows. Applying a gallery preset goes into Manual and
 *    enables it, so it can then be tweaked by hand.
 *  - Automation holds any number of free time ranges
 *    [startMinute, endMinute). Ranges may cross midnight
 *    (start > end). Each slot's theme source is one of:
 *    DEFAULT (use the default theme in this range), MANUAL (a
 *    hand-made snapshot belonging only to this slot), or GALLERY
 *    (a preset/saved reference). Editing a slot's manual theme
 *    never alters the global manual or default theme.
 *  - Overlap rule, explicit: overlapping ranges are REFUSED on
 *    add/edit. The UI shows the exact overlapping time and the
 *    conflicting slot; there is no silent priority. Touching
 *    endpoints (one ends 10:00, the next starts 10:00) do not
 *    overlap, because ranges are [start, end).
 *  - The resolved theme is the BASE theme. Per-section overrides
 *    (Settings.tabThemes / sectionThemes) stay on top of whichever
 *    base is active, in every period.
 *
 * Pure logic + codec; storage/application live in
 * data/AutoThemeStore.kt. The codec is "v2|..." in the same backup
 * string field the v1 day/night config used, so backup format and
 * section mapping are unchanged; v1 strings migrate (see
 * [fromLegacy]).
 */
object ThemeAutomation {

    /** The base-theme fields a snapshot carries (sections excluded). */
    data class ThemeSpec(
        val theme: String = Settings.THEME_DARK,
        val accent: Int = 0,
        val customAccent: Int = 0,
        val customBackground: Int = 0,
        val customSurface: Int = 0,
        val customText: Int = 0,
        val shadowColor: Int = 0,
        val fontScale: Float = 1f,
        val fontStyle: String = Settings.FONT_DEFAULT
    ) {
        /** Apply as base theme, preserving sections and all else. */
        fun appliedTo(settings: Settings): Settings = settings.copy(
            theme = ThemeEngine.sanitizedTheme(theme),
            accent = accent,
            customAccent = customAccent,
            customThemeBackground = customBackground,
            customThemeSurface = customSurface,
            customThemeText = customText,
            customThemeShadow = shadowColor,
            fontScale = ThemeEngine.clampFontScale(fontScale),
            fontStyle = ThemeEngine.sanitizedFontStyle(fontStyle)
        )

        /** Stable identity for change detection. */
        fun key(): String = listOf(
            theme, accent, customAccent, customBackground,
            customSurface, customText, shadowColor,
            ThemeEngine.clampFontScale(fontScale),
            ThemeEngine.sanitizedFontStyle(fontStyle)
        ).joinToString(":")
    }

    fun specFrom(settings: Settings): ThemeSpec = ThemeSpec(
        theme = settings.theme,
        accent = settings.accent,
        customAccent = settings.customAccent,
        customBackground = settings.customThemeBackground,
        customSurface = settings.customThemeSurface,
        customText = settings.customThemeText,
        shadowColor = settings.customThemeShadow,
        fontScale = ThemeEngine.clampFontScale(settings.fontScale),
        fontStyle = ThemeEngine.sanitizedFontStyle(settings.fontStyle)
    )

    enum class Source { DEFAULT, MANUAL, GALLERY }

    data class Slot(
        val id: String,
        /** Minutes after local midnight, 0..1439; range is [start, end). */
        val startMinute: Int,
        val endMinute: Int,
        val source: Source = Source.DEFAULT,
        /** "preset:<id>" / "saved:<id>" when source is GALLERY. */
        val ref: String = "",
        /** Slot-only hand theme when source is MANUAL. */
        val manual: ThemeSpec = ThemeSpec()
    ) {
        val isValid: Boolean
            get() = id.isNotBlank() &&
                startMinute in 0..1439 && endMinute in 0..1439 &&
                startMinute != endMinute &&
                (source != Source.GALLERY || AutoTheme.isValidRef(ref))

        /** True when [minute] is inside [start, end), wrap-aware. */
        fun contains(minute: Int): Boolean {
            val m = minute.coerceIn(0, 1439)
            return if (startMinute < endMinute) {
                m in startMinute until endMinute
            } else {
                m >= startMinute || m < endMinute
            }
        }

        /** Minutes covered per day (1..1439 for a valid slot). */
        val lengthMinutes: Int
            get() = (endMinute - startMinute + 1440) % 1440
    }

    data class Config(
        val automationEnabled: Boolean = false,
        val manualEnabled: Boolean = true,
        val manual: ThemeSpec = ThemeSpec(),
        /** Gallery-chosen default, used while Manual is disabled. */
        val defaultSpec: ThemeSpec = ThemeSpec(),
        /** "preset:<id>"/"saved:<id>" label for [defaultSpec]; "" = none. */
        val defaultRef: String = "",
        val slots: List<Slot> = emptyList(),
        /** Identity of the last applied effective theme; "" = never. */
        val lastAppliedKey: String = "",
        /** True once a config exists (migration/ensure has run). */
        val initialized: Boolean = false
    ) {
        /** The always-available default theme spec. */
        val effectiveDefault: ThemeSpec
            get() = if (manualEnabled) manual else defaultSpec
    }

    /** Active slot at [minute], or null (automation off / uncovered).
     *  Overlaps cannot be saved, so at most one slot matches; the
     *  first match is taken defensively for restored legacy data. */
    fun activeSlot(config: Config, minute: Int): Slot? {
        if (!config.automationEnabled) return null
        return config.slots.firstOrNull { it.isValid && it.contains(minute) }
    }

    /** One exact overlapping stretch, [startMinute, endMinute). */
    data class Overlap(
        val slot: Slot,
        val startMinute: Int,
        /** 1440 means midnight at the end of the day. */
        val endMinute: Int
    )

    /**
     * Exact overlaps between [candidate] and the saved slots,
     * midnight-crossing aware. The candidate's own id is excluded,
     * so editing a slot never conflicts with itself. Touching
     * endpoints share no minute and are not overlaps.
     */
    fun overlaps(config: Config, candidate: Slot): List<Overlap> {
        if (!candidate.isValid) return emptyList()
        val out = ArrayList<Overlap>()
        for (other in config.slots) {
            if (other.id == candidate.id || !other.isValid) continue
            var runStart = -1
            for (m in 0..1440) {
                val inside = m < 1440 &&
                    candidate.contains(m) && other.contains(m)
                if (inside && runStart < 0) runStart = m
                if (!inside && runStart >= 0) {
                    out.add(Overlap(other, runStart, m))
                    runStart = -1
                }
            }
        }
        return out
    }

    /** True when [candidate] may be saved (valid, no overlap). */
    fun canSave(config: Config, candidate: Slot): Boolean =
        candidate.isValid && overlaps(config, candidate).isEmpty()

    /**
     * Minutes until the effective theme may next change (next slot
     * start/end), or null when automation is off / no valid slots.
     * The app checks on resume and at this boundary while open.
     */
    fun minutesToNextBoundary(config: Config, minute: Int): Int? {
        if (!config.automationEnabled) return null
        val boundaries = config.slots.filter { it.isValid }
            .flatMap { listOf(it.startMinute, it.endMinute) }
        if (boundaries.isEmpty()) return null
        val m = minute.coerceIn(0, 1439)
        return boundaries.minOf { b ->
            val d = (b - m + 1440) % 1440
            if (d == 0) 1440 else d
        }
    }

    /**
     * Identity of what should be showing at [minute], given whether
     * a gallery reference currently resolves. A missing gallery
     * theme falls back to the default and keys differently, so it
     * applies by itself if the theme reappears (e.g. after restore).
     */
    fun effectiveKey(
        config: Config,
        minute: Int,
        refExists: (String) -> Boolean
    ): String {
        val slot = activeSlot(config, minute)
            ?: return "default:" + config.effectiveDefault.key()
        return when (slot.source) {
            Source.DEFAULT ->
                "default:" + config.effectiveDefault.key()
            Source.MANUAL ->
                "slot:${slot.id}:manual:" + slot.manual.key()
            Source.GALLERY ->
                if (refExists(slot.ref)) "slot:${slot.id}:gallery:${slot.ref}"
                else "missing:${slot.ref}:default:" +
                    config.effectiveDefault.key()
        }
    }

    // ---- Migration from the 1.9.28 day/night config ----------------
    // Day range [dayStart, nightStart) with the day reference, night
    // range [nightStart, dayStart) with the night reference. The
    // owner's current theme becomes manual + default, so nothing
    // visibly changes on upgrade beyond the new structure.

    fun fromLegacy(
        legacy: AutoTheme.Config,
        current: Settings,
        newId: () -> String
    ): Config {
        val spec = specFrom(current)
        val slots = if (legacy.isValid) {
            listOf(
                Slot(
                    id = newId(),
                    startMinute = legacy.dayStartMinute,
                    endMinute = legacy.nightStartMinute,
                    source = Source.GALLERY,
                    ref = legacy.dayRef,
                    manual = spec
                ),
                Slot(
                    id = newId(),
                    startMinute = legacy.nightStartMinute,
                    endMinute = legacy.dayStartMinute,
                    source = Source.GALLERY,
                    ref = legacy.nightRef,
                    manual = spec
                )
            )
        } else {
            emptyList()
        }
        return Config(
            automationEnabled = legacy.enabled && legacy.isValid,
            manualEnabled = true,
            manual = spec,
            defaultSpec = spec,
            slots = slots,
            initialized = true
        )
    }

    fun fresh(current: Settings): Config {
        val spec = specFrom(current)
        return Config(
            manualEnabled = true,
            manual = spec,
            defaultSpec = spec,
            initialized = true
        )
    }

    // ---- Codec: "v2|..." one flat string (backup field unchanged) --
    // Spec: theme,accent,customAccent,bg,surface,text,shadow,scale,style
    // Slot: id,start,end,source,ref,manualSpec   (';' between slots)
    // Refs/ids are escaped for the separators they may contain.

    private fun esc(value: String): String = value
        .replace("%", "%25").replace("|", "%7C")
        .replace(";", "%3B").replace(",", "%2C").replace(":", "%3A")

    private fun unesc(value: String): String = value
        .replace("%3A", ":").replace("%2C", ",")
        .replace("%3B", ";").replace("%7C", "|")
        .replace("%25", "%")

    private fun encodeSpec(spec: ThemeSpec): String = listOf(
        esc(spec.theme), spec.accent, spec.customAccent,
        spec.customBackground, spec.customSurface, spec.customText,
        spec.shadowColor, spec.fontScale, esc(spec.fontStyle)
    ).joinToString(",")

    private fun decodeSpec(raw: String?): ThemeSpec {
        val p = raw?.split(',') ?: return ThemeSpec()
        fun intAt(i: Int) = p.getOrNull(i)?.toIntOrNull() ?: 0
        return ThemeSpec(
            theme = ThemeEngine.sanitizedTheme(
                p.getOrNull(0)?.let { unesc(it) }
            ),
            accent = intAt(1),
            customAccent = intAt(2),
            customBackground = intAt(3),
            customSurface = intAt(4),
            customText = intAt(5),
            shadowColor = intAt(6),
            fontScale = ThemeEngine.clampFontScale(
                p.getOrNull(7)?.toFloatOrNull() ?: 1f
            ),
            fontStyle = ThemeEngine.sanitizedFontStyle(
                p.getOrNull(8)?.let { unesc(it) }
            )
        )
    }

    fun encode(config: Config): String {
        val slots = config.slots.joinToString(";") { slot ->
            listOf(
                esc(slot.id), slot.startMinute, slot.endMinute,
                slot.source.name, esc(slot.ref),
                // Spec contains ','; nest it escaped as one field.
                esc(encodeSpec(slot.manual))
            ).joinToString(",")
        }
        return listOf(
            "v2",
            if (config.automationEnabled) "1" else "0",
            if (config.manualEnabled) "1" else "0",
            esc(encodeSpec(config.manual)),
            esc(encodeSpec(config.defaultSpec)),
            esc(config.defaultRef),
            esc(slots),
            esc(config.lastAppliedKey),
            if (config.initialized) "1" else "0"
        ).joinToString("|")
    }

    /** Tolerant decode; null when [raw] is not a v2 config. */
    fun decode(raw: String?): Config? {
        if (raw.isNullOrBlank()) return null
        val p = raw.split('|')
        if (p.size < 9 || p[0] != "v2") return null
        val slotsRaw = unesc(p[6])
        val slots = if (slotsRaw.isBlank()) {
            emptyList()
        } else {
            slotsRaw.split(';').mapNotNull { entry ->
                val f = entry.split(',')
                if (f.size < 6) {
                    null
                } else {
                    val source = runCatching {
                        Source.valueOf(f[3])
                    }.getOrNull() ?: Source.DEFAULT
                    Slot(
                        id = unesc(f[0]),
                        startMinute = f[1].toIntOrNull()
                            ?.takeIf { it in 0..1439 } ?: return@mapNotNull null,
                        endMinute = f[2].toIntOrNull()
                            ?.takeIf { it in 0..1439 } ?: return@mapNotNull null,
                        source = source,
                        ref = unesc(f[4]),
                        manual = decodeSpec(unesc(f[5]))
                    ).takeIf { it.id.isNotBlank() }
                }
            }
        }
        return Config(
            automationEnabled = p[1] == "1",
            manualEnabled = p[2] == "1",
            manual = decodeSpec(unesc(p[3])),
            defaultSpec = decodeSpec(unesc(p[4])),
            defaultRef = unesc(p[5]),
            slots = slots,
            lastAppliedKey = unesc(p[7]),
            initialized = p[8] == "1"
        )
    }
}
