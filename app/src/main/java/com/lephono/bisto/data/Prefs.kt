package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.NotificationMode
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.ThemeEngine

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
    private val appContext = context.applicationContext
    private val sp = context.getSharedPreferences("lephono", Context.MODE_PRIVATE)

    fun load(): Settings {
        // Legacy per-tab keys, then the encoded map (which also carries
        // the groups / messages_groups views the old loop dropped).
        val tabs = HashMap<String, String>()
        for (t in Settings.TABS) {
            val v = sp.getString("theme_$t", null)
            if (v != null) tabs[t] = v
        }
        tabs.putAll(decodeStringMap(sp.getString("tab_themes", null))
            .filterKeys { it in ThemeEngine.SECTIONS })
        return Settings(
            theme = sp.getString("theme", Settings.THEME_DARK) ?: Settings.THEME_DARK,
            accent = sp.getInt("accent", 0),
            customAccent = sp.getInt("custom_accent", 0),
            language = Settings.sanitizedLanguage(sp.getString("language", Settings.LANG_SYSTEM)),
            density = sp.getString("density", "comfortable") ?: "comfortable",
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
            groupRecents = sp.getBoolean("group_recents", true),
            // 1.8 managers.
            customThemeBackground = sp.getInt("custom_theme_bg", 0),
            customThemeSurface = sp.getInt("custom_theme_surface", 0),
            customThemeText = sp.getInt("custom_theme_text", 0),
            customThemeShadow = sp.getInt("custom_theme_shadow", 0),
            fontScale = ThemeEngine.clampFontScale(sp.getFloat("font_scale", 1f)),
            fontStyle = ThemeEngine.sanitizedFontStyle(sp.getString("font_style", null)),
            sectionThemes = ThemeEngine.decodeSectionThemes(
                sp.getString("section_themes", null)
            ),
            iconStyle = Settings.sanitizedIconStyle(sp.getString("icon_style", null)),
            tabIcons = decodeStringMap(sp.getString("tab_icons", null))
                .filterKeys { it in Settings.TABS }
                .filterValues { it in Settings.ICON_CHOICES },
            iconFillColor = sp.getInt("icon_fill_color", 0),
            iconStateMode = com.lephono.bisto.core.IconSystem
                .sanitizedStateMode(sp.getString("icon_state_mode", null)),
            simLabels = decodeStringMap(sp.getString("sim_labels", null)),
            simColors = decodeIntMap(sp.getString("sim_colors", null)),
            defaultSimSubId = sp.getInt("default_sim_sub_id", -1),
            defaultSmsSimSubId = sp.getInt("default_sms_sim_sub_id", -1),
            featureToggles = decodeBoolMap(sp.getString("feature_toggles", null)),
            experimentalFlags = decodeBoolMap(sp.getString("experimental_flags", null)),
            appLockEnabled = sp.getBoolean("app_lock_enabled", false),
            appLockContacts = sp.getBoolean("app_lock_contacts", true),
            appLockMessages = sp.getBoolean("app_lock_messages", true),
            appLockVault = sp.getBoolean("app_lock_vault", true),
            hideContacts = sp.getBoolean("hide_contacts", false),
            // 1.9 post-call bar + fast reconnect.
            postCallBar = sp.getBoolean("post_call_bar", true),
            postCallDismissSec = sp.getInt("post_call_dismiss_sec", 12).coerceIn(0, 60),
            postCallSkipShort = sp.getBoolean("post_call_skip_short", true),
            postCallSkipBlocked = sp.getBoolean("post_call_skip_blocked", true),
            reconnectPrompt = sp.getBoolean("reconnect_prompt", true),
            reconnectCountdownSec = sp.getInt("reconnect_countdown_sec", 10).coerceIn(0, 60),
            showSpeedDialStrip = sp.getBoolean("show_speed_dial_strip", true),
            showDialpadEditToolbar = sp.getBoolean("show_dialpad_edit_toolbar", true)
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
     * Precedence note (1.8): this per-dialpad choice wins over
     * [Settings.defaultSimSubId], which is only the fallback default.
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

    /**
     * Message-notification presentation mode (Batch 6: pop-up / bubbles /
     * standard), kept outside [Settings] like [incomingStyle] so the SMS
     * receiver path can read it synchronously. Until the owner picks one,
     * it derives from the pre-existing Android-Bubbles toggle so behaviour
     * does not change under them.
     */
    fun notificationMode(): NotificationMode =
        NotificationMode.fromName(sp.getString(KEY_NOTIFICATION_MODE, null))
            ?: NotificationMode.legacyDefault(
                ConversationMeta.androidBubblesEnabled(appContext)
            )

    fun setNotificationMode(mode: NotificationMode) {
        sp.edit().putString(KEY_NOTIFICATION_MODE, mode.name).apply()
        // Keep the legacy toggle in step so the Messages bubble-style
        // dialog and this setting never disagree.
        ConversationMeta.setAndroidBubblesEnabled(
            appContext, mode == NotificationMode.BUBBLES
        )
    }

    // ---- 1.8 scheduled backup (Backup Manager) -----------------------------
    // Kept outside Settings: the alarm receiver reads these without loading
    // settings, and the SAF folder URI must never travel inside a backup file.

    /** Persisted SAF tree URI (may point at Google Drive), or null. */
    fun backupFolderUri(): String? = sp.getString(KEY_BACKUP_FOLDER, null)?.takeIf { it.isNotBlank() }

    fun setBackupFolderUri(uri: String?) {
        val e = sp.edit()
        if (uri.isNullOrBlank()) e.remove(KEY_BACKUP_FOLDER) else e.putString(KEY_BACKUP_FOLDER, uri)
        e.apply()
    }

    fun scheduledBackupEnabled(): Boolean = sp.getBoolean(KEY_BACKUP_ENABLED, false)

    fun setScheduledBackupEnabled(enabled: Boolean) {
        sp.edit().putBoolean(KEY_BACKUP_ENABLED, enabled).apply()
    }

    /** Interval in days, clamped to the offered choices' range. */
    fun scheduledBackupIntervalDays(): Int =
        sp.getInt(KEY_BACKUP_INTERVAL_DAYS, 7).coerceIn(1, 90)

    fun setScheduledBackupIntervalDays(days: Int) {
        sp.edit().putInt(KEY_BACKUP_INTERVAL_DAYS, days.coerceIn(1, 90)).apply()
    }

    fun lastBackupSuccessAt(): Long = sp.getLong(KEY_BACKUP_LAST_OK, 0L)

    fun lastBackupError(): String? = sp.getString(KEY_BACKUP_LAST_ERROR, null)?.takeIf { it.isNotBlank() }

    fun recordBackupResult(success: Boolean, error: String? = null) {
        val e = sp.edit()
        if (success) {
            e.putLong(KEY_BACKUP_LAST_OK, System.currentTimeMillis())
            e.remove(KEY_BACKUP_LAST_ERROR)
        } else {
            e.putString(KEY_BACKUP_LAST_ERROR, error?.take(300) ?: "unknown")
        }
        e.apply()
    }

    // ---- Batch D: Google Drive backup (data/DriveBackup.kt) ----------------
    // Outside Settings and never inside a backup file: the chosen Google
    // account, the auto-backup switch and the last Drive result. No OAuth
    // token is ever stored; tokens are fetched per operation from the
    // system account authenticator and discarded.

    /** Google account the owner picked for Drive backup, or null. */
    fun driveAccount(): String? =
        sp.getString(KEY_DRIVE_ACCOUNT, null)?.takeIf { it.isNotBlank() }

    fun setDriveAccount(account: String?) {
        val e = sp.edit()
        if (account.isNullOrBlank()) {
            e.remove(KEY_DRIVE_ACCOUNT)
            e.putBoolean(KEY_DRIVE_AUTO, false)
        } else {
            e.putString(KEY_DRIVE_ACCOUNT, account)
        }
        e.apply()
    }

    /** Automatic Drive backup on the scheduled-backup interval. */
    fun driveAutoEnabled(): Boolean =
        sp.getBoolean(KEY_DRIVE_AUTO, false) && driveAccount() != null

    fun setDriveAutoEnabled(enabled: Boolean) {
        sp.edit().putBoolean(KEY_DRIVE_AUTO, enabled).apply()
    }

    fun lastDriveSuccessAt(): Long = sp.getLong(KEY_DRIVE_LAST_OK, 0L)

    fun lastDriveError(): String? =
        sp.getString(KEY_DRIVE_LAST_ERROR, null)?.takeIf { it.isNotBlank() }

    fun recordDriveResult(success: Boolean, error: String? = null) {
        val e = sp.edit()
        if (success) {
            e.putLong(KEY_DRIVE_LAST_OK, System.currentTimeMillis())
            e.remove(KEY_DRIVE_LAST_ERROR)
        } else {
            e.putString(KEY_DRIVE_LAST_ERROR, error?.take(300) ?: "unknown")
        }
        e.apply()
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
        e.putString(
            "tab_themes",
            encodeStringMap(s.tabThemes.filterKeys { it in ThemeEngine.SECTIONS })
        )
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
        // 1.8 managers.
        e.putInt("custom_theme_bg", s.customThemeBackground)
        e.putInt("custom_theme_surface", s.customThemeSurface)
        e.putInt("custom_theme_text", s.customThemeText)
        e.putInt("custom_theme_shadow", s.customThemeShadow)
        e.putFloat("font_scale", ThemeEngine.clampFontScale(s.fontScale))
        e.putString("font_style", ThemeEngine.sanitizedFontStyle(s.fontStyle))
        e.putString("section_themes", ThemeEngine.encodeSectionThemes(s.sectionThemes))
        e.putString("icon_style", Settings.sanitizedIconStyle(s.iconStyle))
        e.putString("tab_icons", encodeStringMap(s.tabIcons.filterValues { it != "default" }))
        e.putInt("icon_fill_color", s.iconFillColor)
        e.putString(
            "icon_state_mode",
            com.lephono.bisto.core.IconSystem.sanitizedStateMode(s.iconStateMode)
        )
        e.putString("sim_labels", encodeStringMap(s.simLabels.filterValues { it.isNotBlank() }))
        e.putString("sim_colors", encodeIntMap(s.simColors.filterValues { it != 0 }))
        e.putInt("default_sim_sub_id", s.defaultSimSubId)
        e.putInt("default_sms_sim_sub_id", s.defaultSmsSimSubId)
        e.putString("feature_toggles", encodeBoolMap(s.featureToggles))
        e.putString("experimental_flags", encodeBoolMap(s.experimentalFlags))
        e.putBoolean("app_lock_enabled", s.appLockEnabled)
        e.putBoolean("app_lock_contacts", s.appLockContacts)
        e.putBoolean("app_lock_messages", s.appLockMessages)
        e.putBoolean("app_lock_vault", s.appLockVault)
        e.putBoolean("hide_contacts", s.hideContacts)
        // 1.9 post-call bar + fast reconnect.
        e.putBoolean("post_call_bar", s.postCallBar)
        e.putInt("post_call_dismiss_sec", s.postCallDismissSec.coerceIn(0, 60))
        e.putBoolean("post_call_skip_short", s.postCallSkipShort)
        e.putBoolean("post_call_skip_blocked", s.postCallSkipBlocked)
        e.putBoolean("reconnect_prompt", s.reconnectPrompt)
        e.putInt("reconnect_countdown_sec", s.reconnectCountdownSec.coerceIn(0, 60))
        e.putBoolean("show_speed_dial_strip", s.showSpeedDialStrip)
        e.putBoolean("show_dialpad_edit_toolbar", s.showDialpadEditToolbar)
        e.apply()
    }

    companion object {
        private const val KEY_DIALPAD_SIM = "dialpad_sim_sub_id"

        /** SharedPreferences key for [incomingStyle]; value is the enum name. */
        const val KEY_INCOMING_STYLE = "incoming_call_style"
        const val INCOMING_STYLE_FULL = "FULL"
        const val INCOMING_STYLE_TOP = "TOP"
        const val INCOMING_STYLE_SQUARE = "SQUARE"

        /** SharedPreferences key for [notificationMode]; value is the enum name. */
        const val KEY_NOTIFICATION_MODE = "notification_mode"

        const val KEY_BACKUP_FOLDER = "s18_backup_folder_uri"
        const val KEY_BACKUP_ENABLED = "s18_backup_scheduled_enabled"
        const val KEY_BACKUP_INTERVAL_DAYS = "s18_backup_interval_days"
        const val KEY_BACKUP_LAST_OK = "s18_backup_last_ok"
        const val KEY_BACKUP_LAST_ERROR = "s18_backup_last_error"
        const val KEY_DRIVE_ACCOUNT = "drive_backup_account"
        const val KEY_DRIVE_AUTO = "drive_backup_auto"
        const val KEY_DRIVE_LAST_OK = "drive_backup_last_ok"
        const val KEY_DRIVE_LAST_ERROR = "drive_backup_last_error"

        // Map encoding for prefs: "key=value" pairs joined by '\n', with the
        // value URL-escaped so labels containing '=' or newlines survive.
        // Keys are ours (tab names, subIds, flag keys) and never contain '='.
        internal fun encodeStringMap(map: Map<String, String>): String =
            map.entries.joinToString("\n") { (k, v) ->
                k + "=" + java.net.URLEncoder.encode(v, "UTF-8")
            }

        internal fun decodeStringMap(raw: String?): Map<String, String> {
            if (raw.isNullOrBlank()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (line in raw.split("\n")) {
                val i = line.indexOf('=')
                if (i <= 0) continue
                val v = try {
                    java.net.URLDecoder.decode(line.substring(i + 1), "UTF-8")
                } catch (t: Throwable) {
                    line.substring(i + 1)
                }
                out[line.substring(0, i)] = v
            }
            return out
        }

        internal fun encodeIntMap(map: Map<String, Int>): String =
            map.entries.joinToString("\n") { (k, v) -> "$k=$v" }

        internal fun decodeIntMap(raw: String?): Map<String, Int> =
            decodeStringMap(raw).mapNotNull { (k, v) -> v.toIntOrNull()?.let { k to it } }.toMap()

        internal fun encodeBoolMap(map: Map<String, Boolean>): String =
            map.entries.joinToString("\n") { (k, v) -> "$k=${if (v) 1 else 0}" }

        internal fun decodeBoolMap(raw: String?): Map<String, Boolean> =
            decodeStringMap(raw).mapValues { it.value == "1" || it.value == "true" }
    }
}
