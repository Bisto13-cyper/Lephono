package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.AutoTheme
import com.lephono.bisto.core.Settings
import java.time.LocalDateTime

/**
 * Auto Theme by Time store (1.9.28 item 32): the [AutoTheme.Config]
 * in its own SharedPreferences file, plus resolving a chosen
 * reference to a theme and applying it.
 *
 * Applying preserves per-section choices ([Settings.tabThemes] /
 * [Settings.sectionThemes]) even for a saved theme: auto theme runs
 * unattended twice a day, and wiping section overrides on every
 * switch would destroy setup the owner made by hand. Applying that
 * same saved theme manually in the Theme Manager still replaces
 * everything it captured, as before.
 *
 * Backup: [exportString] / [importString] carry the whole config as
 * one string for the Themes backup section. Import clears the
 * last-applied period, so the restored schedule applies on the next
 * resume instead of waiting for a boundary. A "saved:<id>" reference
 * only resolves after the saved themes themselves are restored;
 * until then [applyIfDue] leaves the theme alone (and does not mark
 * the period applied, so it lands as soon as the theme exists).
 * Wipe: the prefs file is cleared wholesale by the app-data wipe.
 */
object AutoThemeStore {

    private const val PREFS = "lephono_auto_theme"
    private const val KEY_CONFIG = "config"

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): AutoTheme.Config =
        AutoTheme.decode(prefs(context).getString(KEY_CONFIG, null))

    fun save(context: Context, config: AutoTheme.Config) {
        prefs(context).edit()
            .putString(KEY_CONFIG, AutoTheme.encode(config))
            .apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /** Backup export: the encoded config, or null when never set up. */
    fun exportString(context: Context): String? {
        val config = load(context)
        return if (config == AutoTheme.Config()) null
        else AutoTheme.encode(config)
    }

    /** Backup import; returns false when the value is not a config. */
    fun importString(context: Context, raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val config = AutoTheme.decode(raw)
        if (config == AutoTheme.Config() && raw != AutoTheme.encode(config)) {
            return false
        }
        save(context, config.copy(lastPeriodKey = ""))
        return true
    }

    /** The theme a reference names, or null when it no longer exists. */
    fun resolve(
        context: Context,
        ref: String
    ): SavedThemes.SavedTheme? = when {
        ref.startsWith(AutoTheme.REF_PRESET_PREFIX) ->
            ThemePresets.byId(
                ref.removePrefix(AutoTheme.REF_PRESET_PREFIX)
            )?.let { ThemePresets.asSavedTheme(it) }
        ref.startsWith(AutoTheme.REF_SAVED_PREFIX) -> {
            val id = ref.removePrefix(AutoTheme.REF_SAVED_PREFIX)
            SavedThemes.all(context).firstOrNull { it.id == id }
        }
        else -> null
    }

    /** Display lookup for the UI: preset id or saved-theme name. */
    fun refExists(context: Context, ref: String): Boolean =
        resolve(context, ref) != null

    private fun appliedPreservingSections(
        theme: SavedThemes.SavedTheme,
        settings: Settings
    ): Settings = SavedThemes.appliedTo(theme, settings).copy(
        tabThemes = settings.tabThemes,
        sectionThemes = settings.sectionThemes
    )

    /**
     * The resume check. Returns the settings to store when a switch
     * is due, or null when nothing should change. [now] is the
     * device clock; it is a parameter only so the rule is testable.
     */
    fun applyIfDue(
        context: Context,
        settings: Settings,
        now: LocalDateTime = LocalDateTime.now()
    ): Settings? {
        val config = load(context)
        val epochDay = now.toLocalDate().toEpochDay()
        val minute = now.hour * 60 + now.minute
        val slot = AutoTheme.dueSlot(config, epochDay, minute)
            ?: return null
        val theme = resolve(context, AutoTheme.refFor(config, slot))
            ?: return null
        val key = AutoTheme.periodKey(config, epochDay, minute)
            ?: return null
        save(context, config.copy(lastPeriodKey = key))
        return appliedPreservingSections(theme, settings)
    }

    /**
     * Apply the current slot immediately (the owner just enabled
     * auto theme or changed a choice/time), recording the period so
     * the next resume does not re-apply over a manual tweak.
     */
    fun applyNow(
        context: Context,
        settings: Settings,
        now: LocalDateTime = LocalDateTime.now()
    ): Settings? {
        val config = load(context)
        val epochDay = now.toLocalDate().toEpochDay()
        val minute = now.hour * 60 + now.minute
        val slot = AutoTheme.slotAt(config, minute) ?: return null
        val theme = resolve(context, AutoTheme.refFor(config, slot))
            ?: return null
        val key = AutoTheme.periodKey(config, epochDay, minute)
            ?: return null
        save(context, config.copy(lastPeriodKey = key))
        return appliedPreservingSections(theme, settings)
    }
}
