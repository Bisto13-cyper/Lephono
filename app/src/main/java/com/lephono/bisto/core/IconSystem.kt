package com.lephono.bisto.core

/**
 * Batch 9 (spec §12): the pure half of the icon system — which variant a
 * tab shows, which style (filled / outline / rounded) it renders in for
 * the selected vs unselected state, and where its colour comes from.
 * No Compose here so the precedence rules are unit-testable; ui/Theme.kt
 * and ui/LephonoIcons.kt turn the result into vectors and tints.
 *
 * Precedence, highest first:
 *  1. An explicit per-tab icon choice (Settings.tabIcons) beats the
 *     tab's own family default; "default"/blank/unknown = family default.
 *  2. The state mode (Settings.iconStateMode) decides the style pair:
 *     - CONTRAST: selected = filled (rounded stays rounded), unselected
 *       = outline + muted, whatever pack was picked.
 *     - CLASSIC: both states use the picked pack; only the selected
 *       tab takes the fill colour.
 *     - UNIFORM: both states use the picked pack and the fill colour.
 *  3. The fill colour (Settings.iconFillColor) beats the accent; 0 =
 *     inherit the accent (the UI maps that to the theme primary).
 */
object IconSystem {

    /** Where an icon's tint comes from. */
    enum class TintRole {
        /** The owner's fill colour, or the accent when none was picked. */
        FILL,

        /** Muted secondary colour (unselected tab in CONTRAST). */
        MUTED,

        /** Leave it to Material (navigation item colours). */
        DEFAULT
    }

    data class ResolvedState(val style: String, val tint: TintRole)

    /**
     * Creative variants per main section, family first. Every name here
     * must also be in [Settings.ICON_CHOICES] and drawable by
     * ui/LephonoIcons.kt; the test suite pins that.
     */
    val TAB_FAMILIES: Map<String, List<String>> = mapOf(
        "contacts" to listOf("person", "person_hair", "person_phone"),
        "phone" to listOf("call", "dialpad", "phone_wave"),
        "messages" to listOf("mail", "mail_open", "mail_half", "chat"),
        "recent" to listOf("list", "clock", "history"),
        "notes" to listOf("note", "note_page", "note_sticky")
    )

    /** The icon a tab shows when the owner picked nothing for it. */
    fun defaultChoiceForTab(tabKey: String): String =
        TAB_FAMILIES[tabKey]?.first() ?: "call"

    /** Sanitized per-tab choice; unknown/blank/"default" collapse to null. */
    fun sanitizedChoice(choice: String?): String? =
        choice?.takeIf { it in Settings.ICON_CHOICES && it != "default" }

    /** The variant actually drawn for [tabKey] given the stored choice. */
    fun resolvedChoice(tabKey: String, choice: String?): String =
        sanitizedChoice(choice) ?: defaultChoiceForTab(tabKey)

    /**
     * Choices offered for a tab in the Icons manager: its own family
     * first (the creative variants), then every other choice, so any
     * icon can still be put on any tab.
     */
    fun choicesForTab(tabKey: String): List<String> {
        val family = TAB_FAMILIES[tabKey].orEmpty()
        return listOf("default") + family +
            Settings.ICON_CHOICES.filter { it != "default" && it !in family }
    }

    fun sanitizedStateMode(value: String?): String =
        if (value in Settings.ICON_STATE_MODES) value!!
        else Settings.ICON_STATE_CONTRAST

    /**
     * Style + tint for one tab in one state. [iconStyle] is the picked
     * pack, [stateMode] one of Settings.ICON_STATE_*.
     */
    fun resolveState(iconStyle: String, stateMode: String, selected: Boolean): ResolvedState {
        val pack = Settings.sanitizedIconStyle(iconStyle)
        return when (sanitizedStateMode(stateMode)) {
            Settings.ICON_STATE_CLASSIC ->
                ResolvedState(pack, if (selected) TintRole.FILL else TintRole.DEFAULT)
            Settings.ICON_STATE_UNIFORM ->
                ResolvedState(pack, TintRole.FILL)
            else -> // CONTRAST
                if (selected) {
                    // Rounded is already a filled family; keep its corners.
                    val style = if (pack == Settings.ICON_ROUNDED) {
                        Settings.ICON_ROUNDED
                    } else {
                        Settings.ICON_FILLED
                    }
                    ResolvedState(style, TintRole.FILL)
                } else {
                    ResolvedState(Settings.ICON_OUTLINE, TintRole.MUTED)
                }
        }
    }

    /**
     * The ARGB fill colour to paint with, or 0 when the owner picked
     * none and the accent should be inherited.
     */
    fun fillColorArgb(iconFillColor: Int): Int = iconFillColor
}
