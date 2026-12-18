package com.lephono.bisto.data

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("lephono", Context.MODE_PRIVATE)

    var theme: String
        get() = sp.getString("theme", "dark") ?: "dark"
        set(v) = sp.edit().putString("theme", v).apply()

    var accent: Int
        get() = sp.getInt("accent", 0)
        set(v) = sp.edit().putInt("accent", v).apply()

    var density: String
        get() = sp.getString("density", "comfortable") ?: "comfortable"
        set(v) = sp.edit().putString("density", v).apply()

    var arabicDigits: Boolean
        get() = sp.getBoolean("arabic_digits", false)
        set(v) = sp.edit().putBoolean("arabic_digits", v).apply()

    var showGroups: Boolean
        get() = sp.getBoolean("show_groups", true)
        set(v) = sp.edit().putBoolean("show_groups", v).apply()

    var favouritesFirst: Boolean
        get() = sp.getBoolean("favourites_first", true)
        set(v) = sp.edit().putBoolean("favourites_first", v).apply()

    var showPhotos: Boolean
        get() = sp.getBoolean("show_photos", true)
        set(v) = sp.edit().putBoolean("show_photos", v).apply()

    var keepAwake: Boolean
        get() = sp.getBoolean("keep_awake", true)
        set(v) = sp.edit().putBoolean("keep_awake", v).apply()
}
