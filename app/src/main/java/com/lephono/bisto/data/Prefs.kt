package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.Settings

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("lephono", Context.MODE_PRIVATE)

    fun load(): Settings {
        val tabs = HashMap<String, String>()
        for (t in Settings.TABS) {
            val v = sp.getString("theme_$t", null)
            if (v != null) tabs[t] = v
        }
        return Settings(
            theme = sp.getString("theme", Settings.THEME_DARK) ?: Settings.THEME_DARK,
            accent = sp.getInt("accent", 0),
            customAccent = sp.getInt("custom_accent", 0),
            language = Settings.sanitizedLanguage(sp.getString("language", Settings.LANG_SYSTEM)),
            density = sp.getString("density", "comfortable") ?: "comfortable",
            // An Arabic phone starts with Arabic digits: the old default of false is what
            // made the digit style look broken on his device.
            arabicDigits = sp.getBoolean(
                "arabic_digits",
                java.util.Locale.getDefault().language == "ar"
            ),
            showGroups = sp.getBoolean("show_groups", true),
            favouritesFirst = sp.getBoolean("favourites_first", true),
            keepAwake = sp.getBoolean("keep_awake", true),
            tabThemes = tabs,
            speedDial = loadSpeedDial(),
            flashOnIncoming = sp.getBoolean("flash_on_incoming", false),
            flipToSilence = sp.getBoolean("flip_to_silence", false),
            shakeToAnswer = sp.getBoolean("shake_to_answer", false),
            missedCallReminder = sp.getBoolean("missed_call_reminder", false),
            missedReminderMinutes = sp.getInt("missed_reminder_minutes", 15),
            groupRecents = sp.getBoolean("group_recents", true)
        )
    }

    private fun loadSpeedDial(): Map<String, String> {
        val out = HashMap<String, String>()
        for (d in 1..9) {
            val v = sp.getString("speed_$d", null)
            if (!v.isNullOrBlank()) out[d.toString()] = v
        }
        return out
    }

    fun save(s: Settings) {
        val e = sp.edit()
        e.putString("theme", s.theme)
        e.putInt("accent", s.accent)
        e.putInt("custom_accent", s.customAccent)
        e.putString("language", Settings.sanitizedLanguage(s.language))
        e.putString("density", s.density)
        e.putBoolean("arabic_digits", s.arabicDigits)
        e.putBoolean("show_groups", s.showGroups)
        e.putBoolean("favourites_first", s.favouritesFirst)
        e.putBoolean("keep_awake", s.keepAwake)
        for (t in Settings.TABS) {
            val v = s.tabThemes[t]
            if (v == null) e.remove("theme_$t") else e.putString("theme_$t", v)
        }
        for (d in 1..9) {
            val v = s.speedDial[d.toString()]
            if (v.isNullOrBlank()) e.remove("speed_$d") else e.putString("speed_$d", v)
        }
        e.putBoolean("flash_on_incoming", s.flashOnIncoming)
        e.putBoolean("flip_to_silence", s.flipToSilence)
        e.putBoolean("shake_to_answer", s.shakeToAnswer)
        e.putBoolean("missed_call_reminder", s.missedCallReminder)
        e.putInt("missed_reminder_minutes", s.missedReminderMinutes)
        e.putBoolean("group_recents", s.groupRecents)
        e.apply()
    }
}
