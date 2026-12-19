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
            density = sp.getString("density", "comfortable") ?: "comfortable",
            arabicDigits = sp.getBoolean("arabic_digits", false),
            showGroups = sp.getBoolean("show_groups", true),
            favouritesFirst = sp.getBoolean("favourites_first", true),
            keepAwake = sp.getBoolean("keep_awake", true),
            tabThemes = tabs
        )
    }

    fun save(s: Settings) {
        val e = sp.edit()
        e.putString("theme", s.theme)
        e.putInt("accent", s.accent)
        e.putString("density", s.density)
        e.putBoolean("arabic_digits", s.arabicDigits)
        e.putBoolean("show_groups", s.showGroups)
        e.putBoolean("favourites_first", s.favouritesFirst)
        e.putBoolean("keep_awake", s.keepAwake)
        for (t in Settings.TABS) {
            val v = s.tabThemes[t]
            if (v == null) e.remove("theme_$t") else e.putString("theme_$t", v)
        }
        e.apply()
    }
}
