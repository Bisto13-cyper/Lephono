package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.Settings

/**
 * How an incoming call presents while the phone is unlocked. On the lock screen
 * (or with the screen off) every style falls back to the full-screen call UI:
 * a heads-up or a card must never be the thing standing between the owner and
 * answering from a locked phone.
 */
enum class IncomingCallStyle {
    /** Existing behaviour: full-screen in-call activity. */
    FULL,

    /** Compact heads-up notification at the top, Answer / Reject actions. */
    TOP,

    /** Centered square card dialog (ui/IncomingSquareActivity). */
    SQUARE;

    companion object {
        fun fromName(name: String?): IncomingCallStyle =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: FULL
    }
}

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

    /**
     * Dialpad SIM selector choice: a subscription id, or null for Auto (the
     * system default line). Kept outside [Settings] so it can be written the
     * moment the selector is tapped, without a settings round-trip. A stored
     * id whose SIM is gone is resolved back to Auto by the dialpad.
     */
    fun dialpadSimSubId(): Int? =
        sp.getInt(KEY_DIALPAD_SIM, -1).takeIf { it >= 0 }

    fun setDialpadSimSubId(subId: Int?) {
        sp.edit().putInt(KEY_DIALPAD_SIM, subId?.takeIf { it >= 0 } ?: -1).apply()
    }

    /**
     * Incoming-call presentation style (FULL / TOP / SQUARE), kept outside
     * [Settings] like the dialpad SIM choice so the notification path can read
     * it synchronously at ring time without loading the whole settings value,
     * and so Settings UI can bind it directly. Default FULL = today's behaviour.
     */
    fun incomingStyle(): IncomingCallStyle =
        IncomingCallStyle.fromName(sp.getString(KEY_INCOMING_STYLE, null))

    fun setIncomingStyle(style: IncomingCallStyle) {
        sp.edit().putString(KEY_INCOMING_STYLE, style.name).apply()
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

    companion object {
        private const val KEY_DIALPAD_SIM = "dialpad_sim_sub_id"

        /** SharedPreferences key for [incomingStyle]; value is the enum name. */
        const val KEY_INCOMING_STYLE = "incoming_call_style"
        const val INCOMING_STYLE_FULL = "FULL"
        const val INCOMING_STYLE_TOP = "TOP"
        const val INCOMING_STYLE_SQUARE = "SQUARE"
    }
}
