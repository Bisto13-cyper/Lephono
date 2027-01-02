package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.AutoTheme
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.ThemeAutomation
import java.time.LocalDateTime
import java.util.UUID

/**
 * Theme structure store (1.9.30): Manual / Gallery default /
 * Automation slots, in the same SharedPreferences file and backup
 * string field the 1.9.28 day/night config used — backup format,
 * section mapping (Themes) and raw-prefs capture are unchanged.
 * The stored string is now ThemeAutomation's "v2|..." codec; a v1
 * string (old backup or pre-upgrade prefs) migrates on first use.
 *
 * Applying writes only the base-theme fields into Settings;
 * per-section overrides stay on top in every period (see
 * ThemeAutomation). A gallery reference that no longer resolves
 * falls back to the default theme and applies by itself if the
 * theme reappears.
 *
 * Wipe: the prefs file is cleared wholesale by the app-data wipe,
 * as before. No secrets are stored here.
 */
object AutoThemeStore {

    private const val PREFS = "lephono_auto_theme"
    private const val KEY_CONFIG = "config"

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun raw(context: Context): String? =
        prefs(context).getString(KEY_CONFIG, null)

    /**
     * The config, migrating/creating it from the owner's current
     * theme on first use so the default theme is always real.
     */
    fun ensure(
        context: Context,
        settings: Settings
    ): ThemeAutomation.Config {
        val stored = raw(context)
        ThemeAutomation.decode(stored)?.let {
            if (it.initialized) return it
        }
        val migrated = if (stored.isNullOrBlank()) {
            ThemeAutomation.fresh(settings)
        } else {
            ThemeAutomation.fromLegacy(
                AutoTheme.decode(stored), settings
            ) { UUID.randomUUID().toString() }
        }
        save(context, migrated)
        return migrated
    }

    /** Stored config without migration (backup export path). */
    fun loadStored(context: Context): ThemeAutomation.Config? =
        ThemeAutomation.decode(raw(context))

    fun save(context: Context, config: ThemeAutomation.Config) {
        prefs(context).edit()
            .putString(KEY_CONFIG, ThemeAutomation.encode(config))
            .apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /**
     * Backup export: the encoded config, or null when the owner
     * never opened Themes (nothing to carry; defaults re-derive).
     * A not-yet-migrated v1 string is exported as-is so no setup
     * is lost by exporting before opening Themes.
     */
    fun exportString(context: Context): String? {
        val stored = raw(context)
        if (stored.isNullOrBlank()) return null
        val config = ThemeAutomation.decode(stored)
        return when {
            config != null ->
                if (config.initialized) ThemeAutomation.encode(config)
                else null
            AutoTheme.decode(stored) != AutoTheme.Config() -> stored
            else -> null
        }
    }

    /**
     * Backup import (v2, or v1 from an older backup). Returns false
     * when the value is neither. The last-applied key is cleared so
     * the restored structure applies on the next check.
     */
    fun importString(context: Context, rawValue: String?): Boolean {
        if (rawValue.isNullOrBlank()) return false
        val config = ThemeAutomation.decode(rawValue)
        if (config != null) {
            save(
                context,
                config.copy(lastAppliedKey = "", initialized = true)
            )
            return true
        }
        val legacy = AutoTheme.decode(rawValue)
        if (legacy == AutoTheme.Config() &&
            rawValue != AutoTheme.encode(legacy)
        ) {
            return false
        }
        // Keep the v1 string; ensure() migrates it against the
        // then-current theme on next use.
        prefs(context).edit().putString(KEY_CONFIG, rawValue).apply()
        return true
    }

    /** The theme a gallery reference names, or null if it is gone. */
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

    fun refExists(context: Context, ref: String): Boolean =
        resolve(context, ref) != null

    /** Base-theme spec a saved/preset theme contributes. */
    fun specOf(theme: SavedThemes.SavedTheme): ThemeAutomation.ThemeSpec =
        ThemeAutomation.ThemeSpec(
            theme = theme.theme,
            accent = theme.accent,
            customAccent = theme.customAccent,
            customBackground = theme.customBackground,
            customSurface = theme.customSurface,
            customText = theme.customText,
            shadowColor = theme.shadowColor,
            fontScale = theme.fontScale,
            fontStyle = theme.fontStyle
        )

    /** The spec that should be showing at [minute]. */
    fun effectiveSpec(
        context: Context,
        config: ThemeAutomation.Config,
        minute: Int
    ): ThemeAutomation.ThemeSpec {
        val slot = ThemeAutomation.activeSlot(config, minute)
            ?: return config.effectiveDefault
        return when (slot.source) {
            ThemeAutomation.Source.DEFAULT -> config.effectiveDefault
            ThemeAutomation.Source.MANUAL -> slot.manual
            ThemeAutomation.Source.GALLERY ->
                resolve(context, slot.ref)?.let { specOf(it) }
                    ?: config.effectiveDefault
        }
    }

    /**
     * Apply whatever should be showing now. Returns the settings to
     * store, or null when the effective theme is already applied
     * (and [force] is false). Called on resume, at slot boundaries
     * while the app is open, and after every Themes change.
     */
    fun applyEffective(
        context: Context,
        settings: Settings,
        force: Boolean = false,
        now: LocalDateTime = LocalDateTime.now()
    ): Settings? {
        val config = ensure(context, settings)
        val minute = now.hour * 60 + now.minute
        val key = ThemeAutomation.effectiveKey(config, minute) { ref ->
            refExists(context, ref)
        }
        if (!force && key == config.lastAppliedKey) return null
        save(context, config.copy(lastAppliedKey = key))
        return effectiveSpec(context, config, minute).appliedTo(settings)
    }

    /** Resume/boundary check (name kept from 1.9.28). */
    fun applyIfDue(
        context: Context,
        settings: Settings,
        now: LocalDateTime = LocalDateTime.now()
    ): Settings? = applyEffective(context, settings, false, now)

    /** Minutes until the next slot boundary, for the open-app check. */
    fun minutesToNextBoundary(
        context: Context,
        settings: Settings,
        now: LocalDateTime = LocalDateTime.now()
    ): Int? = ThemeAutomation.minutesToNextBoundary(
        ensure(context, settings), now.hour * 60 + now.minute
    )
}
