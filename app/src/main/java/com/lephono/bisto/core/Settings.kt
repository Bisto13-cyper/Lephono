package com.lephono.bisto.core

/**
 * Every setting in one immutable value, held in a StateFlow so a change repaints the app
 * immediately instead of waiting for the next screen.
 */
data class Settings(
    val theme: String = THEME_DARK,
    /** Preset index (see [ACCENT_PRESET_INDICES]), or [ACCENT_CUSTOM] to use [customAccent]. */
    val accent: Int = 0,
    /** ARGB custom accent colour; 0 = none chosen yet. See [AccentColor]. */
    val customAccent: Int = 0,
    /** [LANG_SYSTEM] follows the phone; otherwise a language tag: en, ar or de. */
    val language: String = LANG_SYSTEM,
    val density: String = "comfortable",
    val arabicDigits: Boolean = java.util.Locale.getDefault().language == "ar",
    val showGroups: Boolean = true,
    val favouritesFirst: Boolean = true,
    val keepAwake: Boolean = true,
    val tabThemes: Map<String, String> = emptyMap(),
    val speedDial: Map<String, String> = emptyMap(),
    // Opt-in call gestures (all off by default; see ui/CallGestures.kt).
    val flashOnIncoming: Boolean = false,
    val flipToSilence: Boolean = false,
    val shakeToAnswer: Boolean = false,
    // Repeat notification for a missed call, and grouped Recent rows.
    val missedCallReminder: Boolean = false,
    val missedReminderMinutes: Int = 15,
    val groupRecents: Boolean = true,

    // ---- 1.8 Theme Manager: custom theme builder ---------------------------
    // ARGB colours for THEME_CUSTOM; 0 = unset, Theme.kt falls back per slot.
    val customThemeBackground: Int = 0,
    val customThemeSurface: Int = 0,
    val customThemeText: Int = 0,

    // ---- Batch 8 theme engine (spec §11) -----------------------------------
    /** ARGB shadow colour for cards/elevation/scrim; 0 = platform default. */
    val customThemeShadow: Int = 0,
    /** Global font size scale, clamped 0.85..1.30 (ThemeEngine). */
    val fontScale: Float = 1f,
    /** One of [FONT_STYLES]. */
    val fontStyle: String = FONT_DEFAULT,
    /**
     * Per-section overrides (tab key -> override), layered over
     * [tabThemes] presets and the global custom theme. See ThemeEngine
     * for the precedence rules.
     */
    val sectionThemes: Map<String, SectionThemeOverride> = emptyMap(),

    // ---- 1.8 icon style packs + per-tab icon choice ------------------------
    /** One of [ICON_STYLES]: filled / outline / rounded. */
    val iconStyle: String = ICON_FILLED,
    /**
     * Per-tab icon override, tab key -> one of [ICON_CHOICES] ("default" or
     * absent = the tab's own icon). INTEGRATION (MainActivity): render the
     * bottom bar with `lephonoTabIcon(tab.key, settings.iconStyle,
     * settings.tabIcons[tab.key])` from ui/Theme.kt.
     */
    val tabIcons: Map<String, String> = emptyMap(),
    // ---- Batch 9 icon system (spec §12) ------------------------------------
    /** ARGB icon fill colour; 0 = inherit the accent. See [IconSystem]. */
    val iconFillColor: Int = 0,
    /**
     * How selected vs unselected tab icons differ: one of
     * [ICON_STATE_MODES]. CONTRAST (default) = selected filled + fill
     * colour, unselected outline + muted.
     */
    val iconStateMode: String = ICON_STATE_CONTRAST,

    // ---- 1.8 SIM Management -------------------------------------------------
    /** Owner label per subscription id (key = subId as string). */
    val simLabels: Map<String, String> = emptyMap(),
    /** ARGB badge colour per subscription id (key = subId as string). */
    val simColors: Map<String, Int> = emptyMap(),
    /**
     * Lephono default outgoing-call SIM (subId, -1 = system/auto). An app
     * cannot change the system default SIM. INTEGRATION: Dialer.place falls
     * back to this when no per-call/per-contact/dialpad SIM was chosen.
     */
    val defaultSimSubId: Int = -1,
    /** Lephono default SMS SIM (subId, -1 = system/auto). INTEGRATION: SmsSender. */
    val defaultSmsSimSubId: Int = -1,

    // ---- 1.8 Feature Toggles / Experimental Features -----------------------
    /** Feature gates, key -> on/off; absent = [FEATURE_DEFAULTS]. See [featureEnabled]. */
    val featureToggles: Map<String, Boolean> = emptyMap(),
    /** Experimental flags, key -> on/off; absent = off. See [EXPERIMENTAL_KEYS]. */
    val experimentalFlags: Map<String, Boolean> = emptyMap(),

    // ---- 1.8 App lock + hidden contacts ------------------------------------
    /**
     * Biometric/PIN app lock master switch. The PIN hash is NOT here
     * (data/AppLock.kt, never backed up). INTEGRATION (MainActivity): when
     * enabled and the gate below is on and AppLock.isUnlocked(gate) is
     * false, show AppLockGateScreen instead of that tab / the codes vault;
     * call AppLock.lockAll() when the app backgrounds.
     */
    val appLockEnabled: Boolean = false,
    val appLockContacts: Boolean = true,
    val appLockMessages: Boolean = true,
    val appLockVault: Boolean = true,
    /**
     * Hide contacts until unlocked. INTEGRATION (MainActivity/
     * ContactsScreen): gate the contacts tab behind AppLockGateScreen
     * (CONTACTS) even if [appLockContacts] is off, or hide the tab.
     */
    val hideContacts: Boolean = false,

    // ---- 1.9 post-call bar + fast reconnect --------------------------------
    /** Show the post-call bar (call again / message / note) after a call ends. */
    val postCallBar: Boolean = true,
    /** Seconds before the post-call bar dismisses itself. */
    val postCallDismissSec: Int = 12,
    /** Do not show the post-call bar for very short calls. */
    val postCallSkipShort: Boolean = true,
    /** Do not show the post-call bar for blocked numbers. */
    val postCallSkipBlocked: Boolean = true,
    /** Offer one-tap reconnect (redial last call, same SIM) after a drop/end. */
    val reconnectPrompt: Boolean = true,
    /** Seconds the reconnect prompt counts down before it goes away. */
    val reconnectCountdownSec: Int = 10,

    // ---- 1.9.23 item 12: dialpad chrome visibility (UI only) ---------------
    /**
     * Show the speed-dial slot strip on the Phone tab. Hiding it never
     * clears the slots and never disables long-pressing a dialpad digit.
     */
    val showSpeedDialStrip: Boolean = true,
    /**
     * Show the Copy / Select all / Paste chip row under the dialpad
     * entry. Hiding it leaves system text selection (long-press handles
     * and its menu) fully working.
     */
    val showDialpadEditToolbar: Boolean = true
) {
    fun themeFor(tab: String): String = tabThemes[tab] ?: theme

    fun featureEnabled(key: String): Boolean =
        featureToggles[key] ?: (FEATURE_DEFAULTS[key] ?: true)

    fun experimentalEnabled(key: String): Boolean = experimentalFlags[key] == true

    fun simLabel(subId: Int): String? = simLabels[subId.toString()]?.takeIf { it.isNotBlank() }

    fun simColor(subId: Int): Int? = simColors[subId.toString()]?.takeIf { it != 0 }

    companion object {
        const val THEME_DARK = "dark"
        const val THEME_AMOLED = "amoled"
        const val THEME_DARK_BLUE = "darkblue"
        const val THEME_MIDNIGHT = "midnight"
        const val THEME_LIGHT = "light"
        const val THEME_CUSTOM = "custom"

        val THEMES = listOf(
            THEME_DARK, THEME_AMOLED, THEME_DARK_BLUE,
            THEME_MIDNIGHT, THEME_LIGHT, THEME_CUSTOM
        )

        // All five main sections. "notes" was missing here, which silently
        // dropped Notes tab-theme/icon choices at save time (Batch 8 audit).
        val TABS = listOf("contacts", "phone", "messages", "recent", "notes")

        const val FONT_DEFAULT = "default"
        const val FONT_SANS = "sans"
        const val FONT_SERIF = "serif"
        const val FONT_MONO = "monospace"
        const val FONT_CURSIVE = "cursive"

        val FONT_STYLES = listOf(
            FONT_DEFAULT, FONT_SANS, FONT_SERIF, FONT_MONO, FONT_CURSIVE
        )

        /**
         * [accent] value meaning "use [Settings.customAccent]". Kept at 5
         * (already in owners' prefs/backups), so the 1.8 extended palette
         * presets live at 6..10; ui/Theme.kt Accents[5] is a placeholder.
         */
        const val ACCENT_CUSTOM = 5

        val ACCENT_PRESET_INDICES = listOf(0, 1, 2, 3, 4, 6, 7, 8, 9, 10)

        const val LANG_SYSTEM = "system"
        const val LANG_EN = "en"
        const val LANG_AR = "ar"
        const val LANG_DE = "de"

        val LANGUAGES = listOf(LANG_SYSTEM, LANG_EN, LANG_AR, LANG_DE)

        fun sanitizedLanguage(value: String?): String =
            if (value in LANGUAGES) value!! else LANG_SYSTEM

        const val ICON_FILLED = "filled"
        const val ICON_OUTLINE = "outline"
        const val ICON_ROUNDED = "rounded"
        val ICON_STYLES = listOf(ICON_FILLED, ICON_OUTLINE, ICON_ROUNDED)

        /**
         * Every selectable tab icon. The Batch 9 family variants
         * (person_hair, mail_open, …) are custom vectors in
         * ui/LephonoIcons.kt; the rest are material-icons-core.
         * IconSystem.TAB_FAMILIES groups them per section.
         */
        val ICON_CHOICES = listOf(
            "default",
            "person", "person_hair", "person_phone",
            "call", "dialpad", "phone_wave",
            "mail", "mail_open", "mail_half", "chat",
            "list", "clock", "history",
            "note", "note_page", "note_sticky",
            "star", "search", "lock", "settings"
        )

        const val ICON_STATE_CONTRAST = "contrast"
        const val ICON_STATE_CLASSIC = "classic"
        const val ICON_STATE_UNIFORM = "uniform"
        val ICON_STATE_MODES = listOf(
            ICON_STATE_CONTRAST, ICON_STATE_CLASSIC, ICON_STATE_UNIFORM
        )

        fun sanitizedIconStyle(value: String?): String =
            if (value in ICON_STYLES) value!! else ICON_FILLED

        const val FEATURE_CALL_RECORDING = "call_recording"
        const val FEATURE_SCREENING = "screening"
        const val FEATURE_SPEED_DIAL = "speed_dial"
        const val FEATURE_CODES_VAULT = "codes_vault"
        const val FEATURE_SMART_SEARCH = "smart_search"
        const val FEATURE_GROUP_MESSAGING = "group_messaging"

        val FEATURE_KEYS = listOf(
            FEATURE_CALL_RECORDING, FEATURE_SCREENING, FEATURE_SPEED_DIAL,
            FEATURE_CODES_VAULT, FEATURE_SMART_SEARCH, FEATURE_GROUP_MESSAGING
        )

        val FEATURE_DEFAULTS: Map<String, Boolean> = FEATURE_KEYS.associateWith { true }

        const val EXP_THEME_ENGINE = "theme_engine"
        const val EXP_BACKUP_V2 = "backup_v2"
        const val EXP_APP_LOCK = "app_lock"
        const val EXP_DIAGNOSTICS = "diagnostics"
        const val EXP_SIM_MANAGER = "sim_manager"

        val EXPERIMENTAL_KEYS = listOf(
            EXP_THEME_ENGINE, EXP_BACKUP_V2, EXP_APP_LOCK, EXP_DIAGNOSTICS, EXP_SIM_MANAGER
        )
    }
}
