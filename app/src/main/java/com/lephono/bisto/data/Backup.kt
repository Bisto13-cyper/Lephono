package com.lephono.bisto.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CallLog
import android.provider.DocumentsContract
import android.provider.Telephony
import androidx.core.app.NotificationCompat
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactStyle
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.NotificationPrivacy
import com.lephono.bisto.core.SavedText
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.SmartKind
import com.lephono.bisto.core.SimIdentitiesCodec
import com.lephono.bisto.core.SimIdentity
import com.lephono.bisto.core.SimManualNumber
import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.core.BackupCrypto
import com.lephono.bisto.core.BackupRotation
import com.lephono.bisto.core.FamilyTree
import com.lephono.bisto.core.NotificationMode
import com.lephono.bisto.core.UssdHistoryEntry
import com.lephono.bisto.platform.Lines
import com.lephono.bisto.platform.ScreeningAction
import com.lephono.bisto.platform.ScreeningConfig
import com.lephono.bisto.platform.ScreeningLogEntry
import com.lephono.bisto.platform.ScreeningPrefs
import com.lephono.bisto.core.ThemeEngine
import com.lephono.bisto.core.TreeBuilder
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lephono backup as one readable JSON file.
 *
 * v1: settings, per-contact customisation, groups.
 * v2 (1.8 Backup Manager): + contacts (name/numbers/starred), messages
 * (SMS address/body/date/type), and the blocklist, so a restore can be
 * selective — see [RestoreSelection] / [applySelective].
 * v3 (1.9.13-debug): + tags (global/contact-local definitions,
 * assignments, phone/email field attachments), notes (Notes section,
 * call notes, timed in-call notes, callmarks) and SIM identities
 * (labels/colours/default, per-contact line prefs) — everything the
 * Memory Management wipe clears, so wipe -> restore loses none of it.
 * v4 (1.9.20-debug): the messages section also carries message meta
 * (starred/pinned/muted/saved texts/SIM capture + Messages preferences
 * from lephono_message_meta), conversation meta (pin/archive/colour,
 * bubble shape/default colour) and message groups. Group background
 * image files are not included, so restored groups keep colour only.
 * v5 (Batch B): + trees (every named Tree Builder tree, the active
 * tree and the Relationship Manager definitions, as its own selective
 * section) and message drafts (per-conversation composer drafts,
 * carried with the messages section).
 * v6 (1.9.22-debug): + appData section closing every undisclosed
 * wipe-vs-backup gap found in the store audit — saved themes,
 * call-screening config + log, call-screen config, hidden contact
 * groups, per-contact meta (custom fields/relations/reminders/
 * hidden/ringtone/local birthday) + contacts sort mode, activity
 * log, USSD history, call-back reminders, legacy Family Tree state,
 * hidden-photo tombstones, and the loose main-prefs choices
 * (incoming style, notification mode, dialpad SIM, scheduled-backup
 * on/off + interval, Android-Bubbles opt-in). Settings also now
 * carries the post-call/reconnect fields it previously dropped.
 * Item 6 (1.9.23) rich reminders ride the same v6 sections, no
 * version bump: linked contacts, actions and the temporary-note text
 * are extra keys on each appData contactMeta reminder, and the temp
 * note itself is a Notes-section note (source "reminder", with its
 * reminderKey). Either section alone can rebuild the other side on
 * restore (see ContactReminders.reconcileTempNotes).
 * v1-v5 files still restore; absent sections simply stay untouched.
 * 1.9.23 item 8 (no version bump, optional fields only): contacts also
 * carry lookupKey + emails when known, so a selective import can map
 * group membership and per-field tag attachments (both keyed by
 * lookup key) onto the contact it creates or matches. Older files
 * without them still import; their associations map only where a
 * bare-number member, a field-tag value or a duplicate match makes
 * the target unambiguous, and the rest is reported, not guessed.
 * Item 4 (no version bump, optional field only): the trees section
 * also carries the tree text colours (name/relation/other, stored
 * under their own TreeStore key and previously lost in a wipe even
 * after a restore) as a "textColors" object inside "trees". Older
 * files lack it and leave the colours untouched; older readers
 * ignore the extra key. A trees section with no trees still
 * restores: its Relationship Manager definitions (incl. the
 * limited-repeat cap) are data even when every tree was deleted.
 *
 * Item 6 (no version bump, optional keys only): the App backup screen
 * is organised as eight sections — Graph / Tree / Contacts / Themes /
 * Messages / Notes / App settings / Recents ([SectionKind]) — each
 * with its own section-scoped export/import file in this same format.
 * A section file carries only that section's slice (see
 * [sliceForSection] / [exportSection]); importing one, or importing
 * that section out of an old full backup, applies only that slice.
 * The one genuinely new datum is Recents call history ("recents"
 * key: number/name/date/duration/type/new + phone-account refs),
 * which full backups now also carry; older readers ignore the key
 * and older files simply have no call history to restore. Themes
 * carries the current theme-owned Settings fields as "themeSettings"
 * (only those keys) plus saved themes; App settings carries the
 * Settings object without the theme keys, so neither section import
 * can silently overwrite the other half. Importing call history
 * inserts into the system call log (WRITE_CALL_LOG / default-dialer
 * rules apply; duplicates already in the log are skipped and any
 * provider refusal is counted, never reported as success).
 *
 * 1.9.28 items 5/37/38 (no version bump, optional keys only): a
 * "complete" object now closes every remaining gap — all app-private
 * files as base64 with size+SHA-256 (group/message-group pictures,
 * photo overrides, call-screen backgrounds, call recordings,
 * diagnostics), every SharedPreferences file raw (typed), any
 * non-structured Db table raw, and registered store providers; see
 * BackupComplete.kt / [BackupSectionRegistry] for the registry and
 * how a new store joins. Contact rows also carry birthday, nickname,
 * note, websites, ringtone, phone/email types+labels and the contact
 * photo; groups carry colour + picture; message-group and call-screen
 * backgrounds carry their file. A "checksum" (SHA-256 over the
 * canonical JSON) lets a created backup be test-read and verified
 * before it is trusted; pre-1.9.28 files have none and still restore.
 * The codes vault and app-lock PIN hash ride a "secrets" object ONLY
 * in a password-encrypted backup ([collectFullEncrypted], PBKDF2 +
 * AES-GCM, core/BackupCrypto) or a plaintext backup the owner
 * explicitly chose after a warning — never silently, never scheduled.
 * Still never included: the scheduled-backup folder URI, local backup
 * copies (no nesting), transient state (pending outgoing-message
 * status, pending call artifacts, last post-call card, backup
 * last-run results), and files over the size caps, which are named
 * in complete.skipped instead of dropped silently.
 *
 * 1.9.26 item 1.3: Google Drive backup/restore was removed completely
 * (UI, transport, stored account, INTERNET permission). Backup is
 * local only: full + eight sections + scheduled backup to a picked
 * folder. Old backup files — including ones once downloaded from
 * Drive — still restore through the same file picker; the format did
 * not change.
 *
 * 1.9.26 items 2.1/6 (no version bump, optional keys only): each
 * backup contact also carries its Job (jobTitle/company/department),
 * Address (street/city/country/postalCode, legacy formatted
 * "address", mapLink) and pinned flag, and appData contactMeta
 * carries pinned + mapLink, so the Contacts section and the full
 * backup both restore them; the Memory wipe clears the local parts
 * (pin, map link) with the rest of ContactMeta. Older files without
 * these keys restore exactly as before.
 */
object Backup {

    /** Newest backup format this build can restore (v5, Batch B). */
    const val FORMAT_VERSION = 6

    const val HEADER =
        "Lephono backup v6. May contain: settings (incl. post-call/reconnect), " +
            "per-contact colours and ring modes, groups and their members, contacts " +
            "(incl. job/address, birthday, nickname, note, websites, photo), " +
            "messages and message drafts, message/conversation meta and message groups, " +
            "blocklist, tags, notes, call notes and callmarks, SIM identities, " +
            "trees (incl. tree text colours), " +
            "saved themes, call-screening and call-screen settings, hidden groups, " +
            "per-contact extras, call history, activity/USSD history, " +
            "call-back reminders, and a complete section with app-private files " +
            "(pictures, call backgrounds, photo overrides, call recordings) " +
            "plus raw preferences/database rows for stores without a structured " +
            "section. A checksum verifies the file. " +
            "The codes vault and app-lock PIN are included ONLY in a " +
            "password-encrypted backup or one the owner explicitly chose to " +
            "export unencrypted after a warning. " +
            "Does not contain: the backup folder choice, local backup copies, " +
            "or transient pending state."

    const val SECTION_CONTACTS = "contacts"
    const val SECTION_MESSAGES = "messages"
    const val SECTION_SETTINGS = "settings"
    const val SECTION_BLOCKLIST = "blocklist"
    const val SECTION_TAGS = "tags"
    const val SECTION_NOTES = "notes"
    const val SECTION_SIMS = "sims"
    const val SECTION_TREES = "trees"
    const val SECTION_APP_DATA = "appData"
    const val SECTION_RECENTS = "recents"
    /** 1.9.28 item 5: files + raw prefs/Db + providers (BackupComplete.kt). */
    const val SECTION_COMPLETE = "complete"
    /** 1.9.28 items 5/37: vault + PIN; encrypted or warned exports only. */
    const val SECTION_SECRETS = "secrets"
    val ALL_SECTIONS = setOf(
        SECTION_CONTACTS, SECTION_MESSAGES, SECTION_SETTINGS, SECTION_BLOCKLIST,
        SECTION_TAGS, SECTION_NOTES, SECTION_SIMS, SECTION_TREES,
        SECTION_APP_DATA, SECTION_RECENTS, SECTION_COMPLETE
    )

    /**
     * Item 6: the eight App backup sections, in screen order. [id] is
     * written into a section file's "sections" array as "section:<id>"
     * beside the underlying legacy section names, so old full backups
     * (which have no marker) and new section files both slice the
     * same way on import.
     */
    enum class SectionKind(val id: String, val fileName: String) {
        GRAPH("graph", "lephono-graph.json"),
        TREE("tree", "lephono-tree.json"),
        CONTACTS("contacts", "lephono-contacts-backup.json"),
        THEMES("themes", "lephono-themes.json"),
        MESSAGES("messages", "lephono-messages.json"),
        NOTES("notes", "lephono-notes.json"),
        APP_SETTINGS("app-settings", "lephono-app-settings.json"),
        RECENTS("recents", "lephono-recents.json");

        val marker: String get() = "section:$id"
    }

    /** One system call-log row (Recents section, item 6). */
    data class BackupCall(
        val number: String,
        val name: String = "",
        val date: Long = 0L,
        val duration: Long = 0L,
        /** CallLog.Calls TYPE_* (1 incoming, 2 outgoing, 3 missed...). */
        val type: Int = 1,
        val isNew: Boolean = false,
        val phoneAccountId: String = "",
        val phoneAccountComponent: String = ""
    ) {
        /** Duplicate identity against rows already in the call log. */
        val dedupeKey: String
            get() = listOf(
                Phones.normalize(number), date.toString(),
                duration.toString(), type.toString()
            ).joinToString("|")
    }

    /** Settings JSON keys owned by the Themes section (item 6). */
    val THEME_SETTING_KEYS = listOf(
        "theme", "accent", "customAccent", "tabThemes",
        "customThemeBackground", "customThemeSurface", "customThemeText",
        "customThemeShadow", "fontScale", "fontStyle", "sectionThemes",
        "iconStyle", "tabIcons", "iconFillColor", "iconStateMode"
    )

    /** [current] with only the theme-owned fields taken from [theme]. */
    fun withThemeFields(current: Settings, theme: Settings): Settings =
        current.copy(
            theme = theme.theme, accent = theme.accent,
            customAccent = theme.customAccent, tabThemes = theme.tabThemes,
            customThemeBackground = theme.customThemeBackground,
            customThemeSurface = theme.customThemeSurface,
            customThemeText = theme.customThemeText,
            customThemeShadow = theme.customThemeShadow,
            fontScale = theme.fontScale, fontStyle = theme.fontStyle,
            sectionThemes = theme.sectionThemes,
            iconStyle = theme.iconStyle, tabIcons = theme.tabIcons,
            iconFillColor = theme.iconFillColor,
            iconStateMode = theme.iconStateMode
        )

    /** [current] with every non-theme field taken from [source]. */
    fun withNonThemeFields(current: Settings, source: Settings): Settings =
        withThemeFields(source, current)

    data class BackupContact(
        val name: String,
        val numbers: List<String>,
        val starred: Boolean = false,
        /** Lookup key on the exporting device (1.9.23, optional). */
        val lookupKey: String = "",
        val emails: List<String> = emptyList(),
        // 1.9.26 items 2.1/6, all optional; absent in older files.
        val jobTitle: String = "",
        val company: String = "",
        val department: String = "",
        val street: String = "",
        val city: String = "",
        val country: String = "",
        val postalCode: String = "",
        /** Legacy formatted address (only when no structured parts). */
        val address: String = "",
        val mapLink: String = "",
        val pinned: Boolean = false,
        // 1.9.28 item 5, all optional; absent in older files.
        val birthday: String = "",
        val nickname: String = "",
        val note: String = "",
        val websites: List<String> = emptyList(),
        val ringtoneUri: String = "",
        /** Parallel to [numbers] / [emails]: provider type + custom label. */
        val numberTypes: List<Int> = emptyList(),
        val numberLabels: List<String> = emptyList(),
        val emailTypes: List<Int> = emptyList(),
        val emailLabels: List<String> = emptyList(),
        /** Contact photo bytes, base64; "" = none / over the size cap. */
        val photoBase64: String = ""
    ) {
        val job: com.lephono.bisto.core.ContactProfile.JobInfo
            get() = com.lephono.bisto.core.ContactProfile.JobInfo(
                jobTitle, company, department
            )

        val addressInfo: com.lephono.bisto.core.ContactProfile.AddressInfo
            get() = com.lephono.bisto.core.ContactProfile.AddressInfo(
                street, city, country, postalCode, mapLink, address
            )
    }

    /** Item 2.1/6 fields of [c] as JSON keys (blank parts omitted). */
    private fun putProfileFields(o: JSONObject, c: BackupContact) {
        com.lephono.bisto.core.ContactProfile.jobToFields(c.job)
            .forEach { (k, v) -> o.put(k, v) }
        com.lephono.bisto.core.ContactProfile
            .addressToFields(c.addressInfo)
            .forEach { (k, v) -> o.put(k, v) }
        if (c.pinned) o.put("pinned", true)
    }

    /** Group colour + picture file (1.9.28 item 5), keyed by group title. */
    data class BackupGroupExtra(
        val colour: Int = 0,
        /** Relative path inside the complete files ("groups/<name>"). */
        val imageRelPath: String = ""
    )

    data class BackupMessage(
        val address: String,
        val body: String,
        val date: Long,
        /** Telephony.Sms TYPE_* (1 inbox, 2 sent, ...). */
        val type: Int,
        val read: Boolean = true
    )

    /** Tags section: definitions + assignments + field attachments. */
    data class BackupTags(
        val global: List<ContactTags.Tag> = emptyList(),
        val locals: Map<String, List<ContactTags.Tag>> = emptyMap(),
        val assignments: Map<String, Set<String>> = emptyMap(),
        val fieldTags: Map<String, List<ContactTags.FieldTag>> = emptyMap()
    ) {
        val isEmpty: Boolean
            get() = global.isEmpty() && locals.isEmpty() &&
                assignments.isEmpty() && fieldTags.isEmpty()
        val definitionCount: Int get() = global.size + locals.values.sumOf { it.size }
    }

    /** Notes section: Notes store + call notes + timed notes + callmarks. */
    data class BackupNotes(
        val notes: List<NotesStore.Note> = emptyList(),
        /** Call-log id -> note text (CallNotes). */
        val callNotes: Map<Long, String> = emptyMap(),
        val timedNotes: List<TimedNote> = emptyList(),
        val marks: List<Mark> = emptyList()
    ) {
        val isEmpty: Boolean
            get() = notes.isEmpty() && callNotes.isEmpty() &&
                timedNotes.isEmpty() && marks.isEmpty()
        val count: Int get() = notes.size + callNotes.size + timedNotes.size + marks.size
    }

    /** SIM section: identities + per-contact line prefs (lookupKey -> subId). */
    data class BackupSims(
        val identities: List<SimIdentity> = emptyList(),
        val contactLines: Map<String, Int> = emptyMap()
    ) {
        val isEmpty: Boolean get() = identities.isEmpty() && contactLines.isEmpty()
    }

    /** Message meta (lephono_message_meta) carried with the messages section. */
    data class BackupMessageMeta(
        val starredKeys: Set<String> = emptySet(),
        val pinnedKeys: Set<String> = emptySet(),
        val mutedThreadIds: Set<Long> = emptySet(),
        val savedTexts: List<SavedText> = emptyList(),
        val simMap: Map<Long, Int> = emptyMap(),
        val notificationPrivacy: String = "",
        val notificationSound: Boolean? = null,
        val deliveryReports: Boolean? = null,
        val smartRecognition: Boolean? = null,
        val smartDisabledKinds: Set<String> = emptySet(),
        val textSizePercent: Int = 0,
        val saveDrafts: Boolean? = null,
        val partialSelection: Boolean? = null,
        val copyIncludesSender: Boolean? = null,
        val incomingBubbleColor: Int = 0
    ) {
        val isEmpty: Boolean
            get() = starredKeys.isEmpty() && pinnedKeys.isEmpty() &&
                mutedThreadIds.isEmpty() && savedTexts.isEmpty() &&
                simMap.isEmpty() && notificationPrivacy.isEmpty() &&
                notificationSound == null && deliveryReports == null &&
                smartRecognition == null && textSizePercent == 0 &&
                smartDisabledKinds.isEmpty() && saveDrafts == null &&
                partialSelection == null && copyIncludesSender == null &&
                incomingBubbleColor == 0
        val count: Int
            get() = starredKeys.size + pinnedKeys.size + mutedThreadIds.size +
                savedTexts.size + simMap.size
    }

    /** Conversation meta (pin/archive/colour + global bubble style). */
    data class BackupConversationMeta(
        val entries: Map<Long, ConversationMeta.Meta> = emptyMap(),
        val bubbleShape: String = "",
        val defaultBubbleColor: Int = 0
    ) {
        val isEmpty: Boolean
            get() = entries.isEmpty() && bubbleShape.isEmpty() &&
                defaultBubbleColor == 0
    }

    /** Loose main-prefs / conversation choices (v6, appData section). */
    data class BackupExtraPrefs(
        val incomingStyle: String = "",
        val notificationMode: String = "",
        /** -1 = Auto/none chosen. */
        val dialpadSimSubId: Int = -1,
        val scheduledBackupEnabled: Boolean = false,
        val scheduledBackupIntervalDays: Int = 7,
        val androidBubbles: Boolean = true
    )

    /**
     * v6 appData section. A null field means the file does not carry
     * that store (older file / partial export): restore leaves it
     * untouched. A present-but-empty/default value is a real value
     * from the exporting device and is applied.
     */
    data class BackupAppData(
        val savedThemes: List<SavedThemes.SavedTheme>? = null,
        val screening: ScreeningConfig? = null,
        val screeningLog: List<ScreeningLogEntry>? = null,
        /** Call-screen look; background image files are not included. */
        val callScreen: CallScreenPrefs.Config? = null,
        val hiddenGroups: Set<String>? = null,
        val contactMeta: Map<String, ContactMeta.Meta>? = null,
        val contactsSortMode: String? = null,
        val activityLog: List<ActivityLog.Entry>? = null,
        val ussdHistory: List<UssdHistoryEntry>? = null,
        val callReminders: List<RecentActivityLog.ReminderEntry>? = null,
        val legacyFamilyTree: FamilyTree.State? = null,
        /** Lookup keys whose provider photo is hidden locally. */
        val hiddenPhotoKeys: Set<String>? = null,
        val extraPrefs: BackupExtraPrefs? = null,
        // 1.9.28: themes-section stores (auto theme / custom fonts /
        // app icon) and the scheduled-SMS / activity-report /
        // note-folder / note-template stores, as their export JSON.
        val autoTheme: String? = null,
        val customFonts: List<CustomFontStore.BackupFont>? = null,
        val appIcon: String? = null,
        val scheduledSms: String? = null,
        val activityReport: String? = null,
        val noteFolders: String? = null,
        val noteTemplates: String? = null
    ) {
        /** Rough item count for the selective-restore checkbox. */
        val count: Int
            get() = (savedThemes?.size ?: 0) + (screeningLog?.size ?: 0) +
                (hiddenGroups?.size ?: 0) + (contactMeta?.size ?: 0) +
                (activityLog?.size ?: 0) + (ussdHistory?.size ?: 0) +
                (callReminders?.size ?: 0) + (hiddenPhotoKeys?.size ?: 0) +
                (legacyFamilyTree?.members?.size ?: 0) +
                (if (screening != null) 1 else 0) +
                (if (callScreen != null) 1 else 0) +
                (if (extraPrefs != null) 1 else 0) +
                (if (autoTheme != null) 1 else 0) +
                (customFonts?.size ?: 0) +
                (if (appIcon != null) 1 else 0) +
                (if (scheduledSms != null) 1 else 0) +
                (if (activityReport != null) 1 else 0) +
                (if (noteFolders != null) 1 else 0) +
                (if (noteTemplates != null) 1 else 0)

        /** True when no field carries anything (empty section slice). */
        val isEmpty: Boolean
            get() = savedThemes.isNullOrEmpty() && screening == null &&
                screeningLog.isNullOrEmpty() && callScreen == null &&
                hiddenGroups.isNullOrEmpty() && contactMeta.isNullOrEmpty() &&
                contactsSortMode == null && activityLog.isNullOrEmpty() &&
                ussdHistory.isNullOrEmpty() && callReminders.isNullOrEmpty() &&
                legacyFamilyTree == null && hiddenPhotoKeys.isNullOrEmpty() &&
                extraPrefs == null && autoTheme == null &&
                customFonts.isNullOrEmpty() && appIcon == null &&
                scheduledSms == null && activityReport == null &&
                noteFolders == null && noteTemplates == null
    }

    /** Which sections a restore applies (Backup Manager checkboxes). */
    data class RestoreSelection(
        val contacts: Boolean = true,
        val messages: Boolean = true,
        val settings: Boolean = true,
        val blocklist: Boolean = true,
        val tags: Boolean = true,
        val notes: Boolean = true,
        val sims: Boolean = true,
        val trees: Boolean = true,
        val appData: Boolean = true,
        /** Item 6: call-history rows (Recents section). */
        val recents: Boolean = true,
        /** Item 6: current theme fields (Themes section). */
        val themes: Boolean = true,
        /**
         * Per-contact styles + contact groups. They belong to the
         * Contacts section since item 6 (they used to ride the
         * settings checkbox); default on for a full restore.
         */
        val stylesGroups: Boolean = true,
        /**
         * 1.9.28 item 5: which sections' complete-payload items
         * (files/raw prefs/raw Db/providers) to apply. Null = every
         * kind present in the file (full restore). Section restores
         * set this via [selectionForSection] so a section import can
         * never pull another section's files in through the raw layer.
         */
        val completeKinds: Set<SectionKind>? = null
    ) {
        fun includes(section: String): Boolean = when (section) {
            SECTION_CONTACTS -> contacts
            SECTION_MESSAGES -> messages
            SECTION_SETTINGS -> settings
            SECTION_BLOCKLIST -> blocklist
            SECTION_TAGS -> tags
            SECTION_NOTES -> notes
            SECTION_SIMS -> sims
            SECTION_TREES -> trees
            SECTION_APP_DATA -> appData
            SECTION_RECENTS -> recents
            else -> false
        }
    }

    data class Restored(
        val settings: Settings?,
        val styles: List<ContactStyle>,
        val groups: List<Pair<String, List<String>>>,
        val contacts: List<BackupContact> = emptyList(),
        val messages: List<BackupMessage> = emptyList(),
        val blocklist: List<String> = emptyList(),
        val tags: BackupTags = BackupTags(),
        val notes: BackupNotes = BackupNotes(),
        val sims: BackupSims = BackupSims(),
        val messageMeta: BackupMessageMeta = BackupMessageMeta(),
        val conversationMeta: BackupConversationMeta = BackupConversationMeta(),
        val messageGroups: List<MessageGroup> = emptyList(),
        /** Tree Builder workspace (v5); null when the file has no trees. */
        val trees: TreeBuilder.Workspace? = null,
        /**
         * Tree text colours (item 4, inside the trees section); null
         * when the file does not carry them (pre-item-4 files), in
         * which case restore leaves the current colours untouched.
         */
        val treeTextColors: TreeBuilder.TextColors? = null,
        /** Message drafts by storage key (v5, with the messages section). */
        val messageDrafts: Map<String, String> = emptyMap(),
        /** v6 appData section; null when the file has none (v1-v5). */
        val appData: BackupAppData? = null,
        /** Call-history rows (item 6); empty in pre-item-6 files. */
        val recents: List<BackupCall> = emptyList(),
        /**
         * Current theme-owned Settings fields (item 6 Themes file);
         * only the theme fields are meaningful, the rest hold
         * defaults. Null when the file carries none — a full/old
         * backup's theme fields live in [settings] instead and
         * [sliceForSection] lifts them from there.
         */
        val themeSettings: Settings? = null,
        /** Sections actually present in the file (v1 files: settings only). */
        val sectionsPresent: Set<String> = emptySet(),
        /** Backup format version from the file, 0 when absent/unknown. */
        val version: Int = 0,
        /** When the backup was exported (epoch ms), 0 when absent. */
        val exportedAt: Long = 0L,
        /** 1.9.28 item 5 complete payload; null in older files. */
        val complete: BackupCompleteData? = null,
        /** 1.9.28 secrets; only in encrypted / warned-plaintext files. */
        val secrets: BackupSecretsData? = null,
        /** Group colour/picture by title (1.9.28 item 5). */
        val groupExtras: Map<String, BackupGroupExtra> = emptyMap(),
        /** Checksum state of the file this was parsed from (item 38). */
        val checksum: Checksum = Checksum.ABSENT,
        /** True when parsed via [parseEncrypted] (secrets may apply). */
        val fromEncrypted: Boolean = false
    ) {
        /**
         * The trees section carries something restorable: named trees,
         * Relationship Manager definitions (a workspace with every
         * tree deleted still has those) or tree text colours.
         */
        val hasTreeData: Boolean
            get() = trees != null || treeTextColors != null

        val isEmpty: Boolean
            get() = settings == null && styles.isEmpty() && groups.isEmpty() &&
                contacts.isEmpty() && messages.isEmpty() && blocklist.isEmpty() &&
                tags.isEmpty && notes.isEmpty && sims.isEmpty &&
                messageMeta.isEmpty && conversationMeta.isEmpty &&
                messageGroups.isEmpty() &&
                !hasTreeData &&
                messageDrafts.isEmpty() && appData == null &&
                recents.isEmpty() && themeSettings == null &&
                (complete == null || complete.isEmpty) &&
                (secrets == null || secrets.isEmpty)
    }

    data class Applied(
        val contactsAdded: Int = 0,
        val contactsSkipped: Int = 0,
        val messagesAdded: Int = 0,
        val messagesFailed: Int = 0,
        val settingsApplied: Boolean = false,
        val blocklistAdded: Int = 0,
        val tagsAdded: Int = 0,
        val notesAdded: Int = 0,
        val simsApplied: Int = 0,
        val messageMetaApplied: Int = 0,
        val treesApplied: Int = 0,
        val draftsApplied: Int = 0,
        val appDataApplied: Int = 0,
        val recentsAdded: Int = 0,
        /** Already in the call log; skipped, never duplicated. */
        val recentsSkipped: Int = 0,
        /** Provider refused (permission / not default dialer). */
        val recentsFailed: Int = 0,
        /** Restored identities no inserted SIM matched (kept, unmatched). */
        val simsUnmatched: List<String> = emptyList(),
        /** 1.9.28 item 5: complete-payload outcomes. */
        val filesRestored: Int = 0,
        val filesSkipped: Int = 0,
        val rawStoresApplied: Int = 0,
        /** Secrets applied / present-but-not-allowed (item 5/37). */
        val secretsRestored: Int = 0,
        val secretsSkipped: Int = 0
    ) {
        val anyApplied: Boolean
            get() = contactsAdded > 0 || messagesAdded > 0 || settingsApplied ||
                blocklistAdded > 0 || tagsAdded > 0 || notesAdded > 0 || simsApplied > 0 || messageMetaApplied > 0 ||
                treesApplied > 0 || draftsApplied > 0 || appDataApplied > 0 ||
                recentsAdded > 0 || filesRestored > 0 ||
                rawStoresApplied > 0 || secretsRestored > 0
    }

    /** Why a candidate backup file can or cannot be restored. */
    enum class Inspection {
        OK,
        /** Not JSON, or not a Lephono backup at all. */
        NOT_A_BACKUP,
        /** Made by a newer Lephono; restoring it here could lose data. */
        TOO_NEW,
        /** Recognizable but carries no restorable section. */
        EMPTY
    }

    /** Item 38: integrity state of a candidate backup file. */
    enum class Checksum {
        /** Checksum present and matches the canonical content. */
        OK,
        /** Pre-1.9.28 file: no checksum; still restorable. */
        ABSENT,
        /** Checksum present but does not match: corrupt or altered. */
        MISMATCH
    }

    /** Result of test-reading a backup right after creating it (item 38). */
    data class Verification(
        val inspection: Inspection,
        val checksum: Checksum,
        val encrypted: Boolean,
        val bytes: Int,
        val sectionsPresent: Set<String> = emptySet(),
        val fileCount: Int = 0,
        val fileBytes: Long = 0L,
        val skipped: List<String> = emptyList(),
        val hasSecrets: Boolean = false
    ) {
        /** Safe to hand to the owner as their backup. */
        val ok: Boolean
            get() = inspection == Inspection.OK &&
                checksum != Checksum.MISMATCH
    }

    /**
     * Validate a candidate backup before offering restore: only
     * importable backups are applied. This checks format, version and
     * that something restorable exists.
     */
    fun inspect(text: String): Inspection {
        // Encrypted backups (item 37) are not JSON: callers check
        // [isEncrypted] first and ask for the password; inspect alone
        // honestly reports them as not-a-plain-backup.
        if (isEncrypted(text)) return Inspection.NOT_A_BACKUP
        val root = try {
            JSONObject(text)
        } catch (t: Throwable) {
            return Inspection.NOT_A_BACKUP
        }
        if (root.optString("format") != "lephono-backup") {
            return Inspection.NOT_A_BACKUP
        }
        if (root.optInt("version", 1) > FORMAT_VERSION) return Inspection.TOO_NEW
        return if (parse(text).isEmpty) Inspection.EMPTY else Inspection.OK
    }

    // ---- Export -------------------------------------------------------------

    /** v1-compatible export (AppModel.exportData); settings section only. */
    fun export(
        settings: Settings,
        styles: Map<String, ContactStyle>,
        groups: List<Group>,
        membership: Map<Long, Set<String>>
    ): String = exportFull(
        settings = settings,
        styles = styles,
        groups = groups,
        membership = membership,
        contacts = emptyList(),
        messages = emptyList(),
        blocklist = emptyList(),
        sections = setOf(SECTION_SETTINGS)
    )

    fun exportFull(
        settings: Settings,
        styles: Map<String, ContactStyle>,
        groups: List<Group>,
        membership: Map<Long, Set<String>>,
        contacts: List<BackupContact>,
        messages: List<BackupMessage>,
        blocklist: Collection<String>,
        sections: Set<String> = ALL_SECTIONS,
        tags: BackupTags = BackupTags(),
        notes: BackupNotes = BackupNotes(),
        sims: BackupSims = BackupSims(),
        messageMeta: BackupMessageMeta = BackupMessageMeta(),
        conversationMeta: BackupConversationMeta = BackupConversationMeta(),
        messageGroups: List<MessageGroup> = emptyList(),
        trees: TreeBuilder.Workspace? = null,
        treeTextColors: TreeBuilder.TextColors? = null,
        messageDrafts: Map<String, String> = emptyMap(),
        appData: BackupAppData? = null,
        recents: List<BackupCall> = emptyList(),
        /** Item 6 Themes file: only theme keys are written. */
        themeSettings: Settings? = null,
        /** Decouple the Settings object from styles/groups (item 6). */
        includeSettings: Boolean = SECTION_SETTINGS in sections,
        includeStylesGroups: Boolean = SECTION_SETTINGS in sections,
        /** Item 6 App-settings file: theme keys stay out of the file. */
        settingsExcludeThemeKeys: Boolean = false,
        /** Item 5 complete payload (files/raw/providers); null = omit. */
        complete: BackupCompleteData? = null,
        /**
         * Item 5/37 secrets. The name is the guardrail: pass this ONLY
         * when the result will be encrypted with a password
         * ([collectFullEncrypted]) or the owner explicitly chose a
         * warned plaintext export. Never from scheduled backup.
         */
        secretsEncryptedOrWarnedPlaintext: BackupSecretsData? = null,
        /** Item 5 group colour/picture by title. */
        groupExtras: Map<String, BackupGroupExtra> = emptyMap()
    ): String {
        val root = JSONObject()
        root.put("format", "lephono-backup")
        root.put("version", FORMAT_VERSION)
        root.put("note", HEADER)
        root.put("exportedAt", System.currentTimeMillis())
        root.put("sections", JSONArray(sections.sorted()))

        if (includeSettings) {
            val settingsJson = settingsToJson(settings)
            if (settingsExcludeThemeKeys) {
                THEME_SETTING_KEYS.forEach { settingsJson.remove(it) }
            }
            root.put("settings", settingsJson)
        }
        themeSettings?.let { theme ->
            val full = settingsToJson(theme)
            val only = JSONObject()
            THEME_SETTING_KEYS.forEach { key ->
                if (full.has(key)) only.put(key, full.get(key))
            }
            root.put("themeSettings", only)
        }
        if (includeStylesGroups) {
            val styleArray = JSONArray()
            styles.values.forEach { st ->
                styleArray.put(
                    JSONObject().apply {
                        put("lookupKey", st.lookupKey)
                        put("colour", st.colour)
                        put("ringMode", st.ringMode)
                        put("lineSubId", st.lineSubId)
                        put("note", st.note)
                    }
                )
            }
            root.put("styles", styleArray)

            val groupArray = JSONArray()
            groups.forEach { g ->
                val members = JSONArray()
                membership[g.id]?.forEach { members.put(it) }
                groupArray.put(
                    JSONObject().apply {
                        put("title", g.title)
                        put("members", members)
                        // Item 5: colour + picture file (the file itself
                        // rides the complete section; older readers
                        // ignore both keys).
                        val extra = groupExtras[g.title]
                        if (extra != null && extra.colour != 0) {
                            put("colour", extra.colour)
                        }
                        val imageRel = extra?.imageRelPath?.ifBlank { null }
                            ?: g.image?.let { relPathOfAppFile(it) }
                        if (!imageRel.isNullOrBlank()) put("image", imageRel)
                    }
                )
            }
            root.put("groups", groupArray)
        }

        if (SECTION_CONTACTS in sections) {
            val arr = JSONArray()
            contacts.forEach { c ->
                arr.put(
                    JSONObject().apply {
                        put("name", c.name)
                        put("numbers", JSONArray(c.numbers))
                        put("starred", c.starred)
                        if (c.lookupKey.isNotBlank()) {
                            put("lookupKey", c.lookupKey)
                        }
                        if (c.emails.isNotEmpty()) {
                            put("emails", JSONArray(c.emails))
                        }
                        putProfileFields(this, c)
                        putContactExtras(this, c)
                    }
                )
            }
            root.put("contacts", arr)
        }

        if (SECTION_MESSAGES in sections) {
            val arr = JSONArray()
            messages.forEach { m ->
                arr.put(
                    JSONObject().apply {
                        put("address", m.address)
                        put("body", m.body)
                        put("date", m.date)
                        put("type", m.type)
                        put("read", m.read)
                    }
                )
            }
            root.put("messages", arr)
            if (!messageMeta.isEmpty) {
                root.put("messageMeta", messageMetaToJson(messageMeta))
            }
            if (!conversationMeta.isEmpty) {
                root.put(
                    "conversationMeta",
                    conversationMetaToJson(conversationMeta)
                )
            }
            if (messageGroups.isNotEmpty()) {
                root.put("messageGroups", messageGroupsToJson(messageGroups))
            }
            if (messageDrafts.isNotEmpty()) {
                val drafts = JSONArray()
                for ((key, text) in messageDrafts.toSortedMap()) {
                    drafts.put(
                        JSONObject().put("key", key).put("text", text)
                    )
                }
                root.put("messageDrafts", drafts)
            }
        }

        if (SECTION_BLOCKLIST in sections) {
            root.put("blocklist", JSONArray(blocklist.sorted()))
        }

        if (SECTION_TAGS in sections) root.put("tags", tagsToJson(tags))
        if (SECTION_NOTES in sections) root.put("notes", notesToJson(notes))
        if (SECTION_SIMS in sections) root.put("sims", simsToJson(sims))
        if (SECTION_TREES in sections &&
            (trees != null || treeTextColors != null)
        ) {
            val treesJson = TreeStore.toJson(
                trees ?: TreeBuilder.Workspace()
            )
            // Item 4: colours ride the trees section; TreeStore.fromJson
            // ignores the extra key, so older readers still parse.
            treeTextColors?.let {
                treesJson.put(
                    "textColors",
                    JSONObject(TreeStore.encodeTextColors(it))
                )
            }
            root.put("trees", treesJson)
        }
        if (SECTION_APP_DATA in sections && appData != null) {
            root.put("appData", appDataToJson(appData))
        }
        if (SECTION_RECENTS in sections) {
            val arr = JSONArray()
            recents.forEach { c ->
                arr.put(
                    JSONObject().apply {
                        put("number", c.number)
                        if (c.name.isNotBlank()) put("name", c.name)
                        put("date", c.date)
                        put("duration", c.duration)
                        put("type", c.type)
                        put("new", c.isNew)
                        if (c.phoneAccountId.isNotBlank()) {
                            put("phoneAccountId", c.phoneAccountId)
                        }
                        if (c.phoneAccountComponent.isNotBlank()) {
                            put("phoneAccountComponent", c.phoneAccountComponent)
                        }
                    }
                )
            }
            root.put("recents", arr)
        }
        if (SECTION_COMPLETE in sections && complete != null &&
            !complete.isEmpty
        ) {
            root.put("complete", BackupCompleteStore.completeToJson(complete))
        }
        if (secretsEncryptedOrWarnedPlaintext != null &&
            !secretsEncryptedOrWarnedPlaintext.isEmpty
        ) {
            root.put(
                "secrets",
                BackupCompleteStore.secretsToJson(
                    secretsEncryptedOrWarnedPlaintext
                )
            )
        }
        // Item 38: integrity checksum over the canonical content.
        root.put("checksum", checksumOf(root))
        return root.toString(2)
    }

    /** Item 5 contact fields beyond job/address (blank parts omitted). */
    private fun putContactExtras(o: JSONObject, c: BackupContact) {
        if (c.birthday.isNotBlank()) o.put("birthday", c.birthday)
        if (c.nickname.isNotBlank()) o.put("nickname", c.nickname)
        if (c.note.isNotBlank()) o.put("note", c.note)
        if (c.websites.isNotEmpty()) o.put("websites", JSONArray(c.websites))
        if (c.ringtoneUri.isNotBlank()) o.put("ringtone", c.ringtoneUri)
        if (c.numberTypes.isNotEmpty()) {
            o.put("numberTypes", JSONArray(c.numberTypes))
        }
        if (c.numberLabels.any { it.isNotBlank() }) {
            o.put("numberLabels", JSONArray(c.numberLabels))
        }
        if (c.emailTypes.isNotEmpty()) {
            o.put("emailTypes", JSONArray(c.emailTypes))
        }
        if (c.emailLabels.any { it.isNotBlank() }) {
            o.put("emailLabels", JSONArray(c.emailLabels))
        }
        if (c.photoBase64.isNotBlank()) o.put("photo", c.photoBase64)
    }

    /**
     * App-private file URI/path -> complete-section relative path
     * ("groups/<name>", "callbg/<name>", ...), or null when the file
     * is not under a known app-private directory.
     */
    fun relPathOfAppFile(pathOrUri: String): String? {
        val path = pathOrUri.removePrefix("file://")
        for (dir in listOf(
            "groups", "contact_photos", "callbg", "recordings"
        )) {
            val marker = "/files/$dir/"
            val at = path.indexOf(marker)
            if (at >= 0) {
                val rest = path.substring(at + marker.length)
                if (rest.isNotBlank() && !rest.contains("..")) {
                    return "$dir/$rest"
                }
            }
        }
        return null
    }

    // ---- Item 38: checksum + verification -----------------------------------

    /**
     * SHA-256 over the canonical JSON of [root] without the checksum
     * and exportedAt fields: object keys sorted recursively, numbers
     * normalised, so export and re-parse of the same content agree.
     */
    fun checksumOf(root: JSONObject): String {
        val copy = JSONObject(root.toString())
        copy.remove("checksum")
        copy.remove("exportedAt")
        return BackupCrypto.sha256Hex(canonicalJson(copy))
    }

    private fun canonicalJson(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> value.keys().asSequence().sorted().joinToString(
            ",", "{", "}"
        ) { key -> JSONObject.quote(key) + ":" + canonicalJson(value.opt(key)) }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") {
            canonicalJson(value.opt(it))
        }
        is String -> JSONObject.quote(value)
        is Boolean -> value.toString()
        is Number -> {
            val d = value.toDouble()
            if (d == d.toLong().toDouble() &&
                kotlin.math.abs(d) < 9.0e15
            ) {
                d.toLong().toString()
            } else {
                d.toString()
            }
        }
        else -> JSONObject.quote(value.toString())
    }

    /** Checksum state of a plain backup text (item 38). */
    fun checksumState(text: String): Checksum {
        val root = try {
            JSONObject(text)
        } catch (t: Throwable) {
            return Checksum.ABSENT
        }
        val stored = root.optString("checksum")
        if (stored.isBlank()) return Checksum.ABSENT
        return if (stored == checksumOf(root)) Checksum.OK
        else Checksum.MISMATCH
    }

    /**
     * Test-read a just-created backup (item 38): parse it back, check
     * the checksum and report what is actually inside, including file
     * count/bytes and named skips. For an encrypted backup pass the
     * [password] used to create it; without one, only the envelope is
     * recognised and [Verification.ok] is false.
     */
    fun verify(text: String, password: CharArray? = null): Verification {
        val bytes = text.toByteArray(Charsets.UTF_8).size
        if (isEncrypted(text)) {
            if (password == null) {
                return Verification(
                    Inspection.NOT_A_BACKUP, Checksum.ABSENT,
                    encrypted = true, bytes = bytes
                )
            }
            return when (val result = BackupCrypto.decrypt(text, password)) {
                is BackupCrypto.DecryptResult.Ok ->
                    verify(result.plaintext).copy(
                        encrypted = true, bytes = bytes
                    )
                else -> Verification(
                    Inspection.NOT_A_BACKUP, Checksum.MISMATCH,
                    encrypted = true, bytes = bytes
                )
            }
        }
        val restored = parse(text)
        return Verification(
            inspection = inspect(text),
            checksum = checksumState(text),
            encrypted = false,
            bytes = bytes,
            sectionsPresent = restored.sectionsPresent,
            fileCount = restored.complete?.files?.size ?: 0,
            fileBytes = restored.complete?.totalFileBytes ?: 0L,
            skipped = restored.complete?.skipped ?: emptyList(),
            hasSecrets = restored.secrets?.isEmpty == false
        )
    }

    // ---- Item 37: encrypted backup -------------------------------------------

    /** True when [text] is a password-encrypted Lephono backup. */
    fun isEncrypted(text: String): Boolean = BackupCrypto.isEncrypted(text)

    /** Encrypt a plain backup text under [password] (item 37). */
    fun encryptBackup(plainText: String, password: CharArray): String =
        BackupCrypto.encrypt(plainText, password)

    /** Outcome of opening an encrypted backup with a password. */
    sealed interface EncryptedOpen {
        data class Ok(val restored: Restored, val plainText: String) :
            EncryptedOpen

        /** Wrong password or damaged file; nothing was restored. */
        data object WrongPasswordOrCorrupt : EncryptedOpen
        data object NotEncryptedBackup : EncryptedOpen
        data object UnsupportedVersion : EncryptedOpen
    }

    /**
     * Decrypt + parse an encrypted backup. A wrong password is an
     * honest [EncryptedOpen.WrongPasswordOrCorrupt], never a partial
     * restore. The returned [Restored.fromEncrypted] is true, which is
     * what lets the UI pass `allowSecrets = true` to [applySelective].
     */
    fun parseEncrypted(text: String, password: CharArray): EncryptedOpen =
        when (val result = BackupCrypto.decrypt(text, password)) {
            is BackupCrypto.DecryptResult.Ok -> EncryptedOpen.Ok(
                parse(result.plaintext).copy(fromEncrypted = true),
                result.plaintext
            )
            BackupCrypto.DecryptResult.WrongPasswordOrCorrupt ->
                EncryptedOpen.WrongPasswordOrCorrupt
            BackupCrypto.DecryptResult.NotEncryptedBackup ->
                EncryptedOpen.NotEncryptedBackup
            BackupCrypto.DecryptResult.UnsupportedVersion ->
                EncryptedOpen.UnsupportedVersion
        }

    /**
     * Export choices for [collectFull] / [collectSection] (items 5/37).
     * Secrets are collected only when [password] is set (the result is
     * encrypted) or [includeSecretsPlaintextWarned] is true (the owner
     * explicitly chose that after a warning). Default: no secrets.
     */
    data class ExportOptions(
        val includeFiles: Boolean = true,
        val password: CharArray? = null,
        val includeSecretsPlaintextWarned: Boolean = false
    ) {
        val includeSecrets: Boolean
            get() = password != null || includeSecretsPlaintextWarned

        // CharArray identity equality would surprise; compare by content
        // presence only (passwords are never compared for equality here).
        override fun equals(other: Any?): Boolean =
            other is ExportOptions &&
                includeFiles == other.includeFiles &&
                (password == null) == (other.password == null) &&
                includeSecretsPlaintextWarned ==
                other.includeSecretsPlaintextWarned

        override fun hashCode(): Int =
            listOf(
                includeFiles, password != null, includeSecretsPlaintextWarned
            ).hashCode()
    }

    // ---- Item 6: eight App backup sections ----------------------------------
    //
    // Partition of every backed-up store (full backup = union):
    //  Graph        contactMeta relations only
    //  Tree         Tree Builder workspace + text colours + legacy tree
    //  Contacts     contacts, styles, groups, tags, blocklist,
    //               contactMeta without relations, hidden groups/photos,
    //               contacts sort mode
    //  Themes       saved themes + current theme-owned Settings fields
    //  Messages     SMS, message/conversation meta, message groups, drafts
    //  Notes        notes, call notes, timed notes, callmarks
    //  App settings Settings without theme keys, SIM identities,
    //               screening config, call-screen look, extra prefs
    //  Recents      call history, activity log, USSD history,
    //               call-back reminders, screening log
    // Nothing backed up falls outside a section, and no section
    // import touches another section's stores.

    private fun sliceAppData(
        kind: SectionKind,
        data: BackupAppData?
    ): BackupAppData? {
        val sliced = sliceAppDataFields(kind, data)
        // An all-empty slice is no app data at all: section files for
        // kinds with nothing stored stay free of an empty appData
        // object (and parse back with appData == null).
        return sliced?.takeUnless { it.isEmpty }
    }

    private fun sliceAppDataFields(
        kind: SectionKind,
        data: BackupAppData?
    ): BackupAppData? = when (kind) {
        SectionKind.GRAPH -> BackupAppData(
            contactMeta = data?.contactMeta.orEmpty()
                .filterValues { it.relations.isNotEmpty() }
                .mapValues { (_, meta) ->
                    ContactMeta.Meta(
                        relations = meta.relations,
                        contactName = meta.contactName
                    )
                }
        )
        SectionKind.TREE -> BackupAppData(
            legacyFamilyTree = data?.legacyFamilyTree
        )
        SectionKind.CONTACTS -> BackupAppData(
            hiddenGroups = data?.hiddenGroups,
            contactMeta = data?.contactMeta?.mapValues { (_, meta) ->
                meta.copy(relations = emptyList())
            }?.filterValues { meta ->
                meta.hidden || meta.customFields.isNotEmpty() ||
                    meta.reminders.isNotEmpty() ||
                    meta.ringtoneUri != null || meta.localBirthday != null ||
                    meta.pinned || meta.mapLink.isNotBlank() ||
                    meta.editHistory.isNotEmpty() ||
                    meta.customDates.isNotEmpty()
            },
            contactsSortMode = data?.contactsSortMode,
            hiddenPhotoKeys = data?.hiddenPhotoKeys
        )
        SectionKind.THEMES -> BackupAppData(
            savedThemes = data?.savedThemes ?: emptyList(),
            autoTheme = data?.autoTheme,
            customFonts = data?.customFonts,
            appIcon = data?.appIcon
        )
        SectionKind.MESSAGES -> BackupAppData(
            scheduledSms = data?.scheduledSms
        )
        SectionKind.NOTES -> BackupAppData(
            noteFolders = data?.noteFolders,
            noteTemplates = data?.noteTemplates
        )
        SectionKind.APP_SETTINGS -> BackupAppData(
            screening = data?.screening,
            callScreen = data?.callScreen,
            extraPrefs = data?.extraPrefs
        )
        SectionKind.RECENTS -> BackupAppData(
            screeningLog = data?.screeningLog,
            activityLog = data?.activityLog,
            ussdHistory = data?.ussdHistory,
            callReminders = data?.callReminders,
            activityReport = data?.activityReport
        )
    }

    /** Only [kind]'s slice of a parsed backup (full or section file). */
    fun sliceForSection(kind: SectionKind, restored: Restored): Restored {
        val base = Restored(
            settings = null, styles = emptyList(), groups = emptyList(),
            sectionsPresent = setOf(kind.marker),
            version = restored.version, exportedAt = restored.exportedAt
        )
        val sliced = when (kind) {
            SectionKind.GRAPH -> base.copy(
                appData = sliceAppData(kind, restored.appData)
            )
            SectionKind.TREE -> base.copy(
                trees = restored.trees,
                treeTextColors = restored.treeTextColors,
                appData = sliceAppData(kind, restored.appData)
            )
            SectionKind.CONTACTS -> base.copy(
                styles = restored.styles, groups = restored.groups,
                contacts = restored.contacts, blocklist = restored.blocklist,
                tags = restored.tags,
                appData = sliceAppData(kind, restored.appData)
            )
            SectionKind.THEMES -> base.copy(
                // Old/full files carry theme fields inside settings.
                themeSettings = restored.themeSettings ?: restored.settings,
                appData = sliceAppData(kind, restored.appData)
            )
            SectionKind.MESSAGES -> base.copy(
                messages = restored.messages,
                messageMeta = restored.messageMeta,
                conversationMeta = restored.conversationMeta,
                messageGroups = restored.messageGroups,
                messageDrafts = restored.messageDrafts,
                appData = sliceAppData(kind, restored.appData)
            )
            SectionKind.NOTES -> base.copy(
                notes = restored.notes,
                appData = sliceAppData(kind, restored.appData)
            )
            SectionKind.APP_SETTINGS -> base.copy(
                settings = restored.settings, sims = restored.sims,
                appData = sliceAppData(kind, restored.appData)
            )
            SectionKind.RECENTS -> base.copy(
                recents = restored.recents,
                appData = sliceAppData(kind, restored.appData)
            )
        }
        // Item 5: complete payload slices by the same kind; secrets
        // belong to the App settings card (vault + PIN are app-level),
        // group extras ride Contacts with the groups themselves.
        return sliced.copy(
            complete = restored.complete?.slice(kind),
            secrets = if (kind == SectionKind.APP_SETTINGS) {
                restored.secrets
            } else {
                null
            },
            groupExtras = if (kind == SectionKind.CONTACTS) {
                restored.groupExtras
            } else {
                emptyMap()
            },
            checksum = restored.checksum,
            fromEncrypted = restored.fromEncrypted
        )
    }

    /** Restore switches that apply exactly [kind]'s slice. */
    fun selectionForSection(kind: SectionKind): RestoreSelection {
        val none = RestoreSelection(
            contacts = false, messages = false, settings = false,
            blocklist = false, tags = false, notes = false, sims = false,
            trees = false, appData = false, recents = false,
            themes = false, stylesGroups = false
        )
        val picked = when (kind) {
            SectionKind.GRAPH -> none.copy(appData = true)
            SectionKind.TREE -> none.copy(trees = true, appData = true)
            SectionKind.CONTACTS -> none.copy(
                contacts = true, blocklist = true, tags = true,
                appData = true, stylesGroups = true
            )
            SectionKind.THEMES -> none.copy(themes = true, appData = true)
            SectionKind.MESSAGES -> none.copy(messages = true, appData = true)
            SectionKind.NOTES -> none.copy(notes = true, appData = true)
            SectionKind.APP_SETTINGS -> none.copy(
                settings = true, sims = true, appData = true
            )
            SectionKind.RECENTS -> none.copy(recents = true, appData = true)
        }
        return picked.copy(completeKinds = setOf(kind))
    }

    /** Union of [selectionForSection] over [kinds] (full-restore picks). */
    fun selectionForSections(kinds: Collection<SectionKind>): RestoreSelection {
        var out = selectionForSection(SectionKind.GRAPH)
            .copy(appData = false, completeKinds = emptySet())
        for (kind in kinds) {
            val s = selectionForSection(kind)
            out = RestoreSelection(
                contacts = out.contacts || s.contacts,
                messages = out.messages || s.messages,
                settings = out.settings || s.settings,
                blocklist = out.blocklist || s.blocklist,
                tags = out.tags || s.tags,
                notes = out.notes || s.notes,
                sims = out.sims || s.sims,
                trees = out.trees || s.trees,
                appData = out.appData || s.appData,
                recents = out.recents || s.recents,
                themes = out.themes || s.themes,
                stylesGroups = out.stylesGroups || s.stylesGroups,
                completeKinds = (out.completeKinds ?: emptySet()) +
                    (s.completeKinds ?: emptySet())
            )
        }
        return out
    }

    /**
     * Merge section slices back into one [Restored] for a combined
     * selective restore. Slices are disjoint except appData (merged
     * field by field; contactMeta merges per contact so Graph
     * relations and Contacts extras recombine).
     */
    fun mergeSlices(slices: List<Restored>): Restored {
        fun <T> firstOf(pick: (Restored) -> T?): T? =
            slices.firstNotNullOfOrNull(pick)
        val appDatas = slices.mapNotNull { it.appData }
        val contactMeta = LinkedHashMap<String, ContactMeta.Meta>()
        for (data in appDatas) {
            for ((key, meta) in data.contactMeta.orEmpty()) {
                val cur = contactMeta[key]
                contactMeta[key] = if (cur == null) meta else ContactMeta.Meta(
                    hidden = cur.hidden || meta.hidden,
                    customFields = (cur.customFields + meta.customFields).distinct(),
                    relations = (cur.relations + meta.relations).distinct(),
                    reminders = (cur.reminders + meta.reminders)
                        .distinctBy { it.id },
                    ringtoneUri = cur.ringtoneUri ?: meta.ringtoneUri,
                    ringtoneTitle = cur.ringtoneTitle ?: meta.ringtoneTitle,
                    contactName = cur.contactName.ifBlank { meta.contactName },
                    localBirthday = cur.localBirthday ?: meta.localBirthday,
                    pinned = cur.pinned || meta.pinned,
                    mapLink = cur.mapLink.ifBlank { meta.mapLink },
                    editHistory = com.lephono.bisto.core.ContactTimeline
                        .appendRecords(cur.editHistory, meta.editHistory),
                    customDates = com.lephono.bisto.core.CustomDates
                        .union(cur.customDates, meta.customDates)
                )
            }
        }
        val appData = if (appDatas.isEmpty()) null else BackupAppData(
            savedThemes = appDatas.flatMap { it.savedThemes.orEmpty() }
                .distinctBy { it.id }
                .takeIf { appDatas.any { d -> d.savedThemes != null } },
            screening = appDatas.firstNotNullOfOrNull { it.screening },
            screeningLog = appDatas.flatMap { it.screeningLog.orEmpty() }
                .takeIf { appDatas.any { d -> d.screeningLog != null } },
            callScreen = appDatas.firstNotNullOfOrNull { it.callScreen },
            hiddenGroups = appDatas.flatMap { it.hiddenGroups.orEmpty() }
                .toSet()
                .takeIf { appDatas.any { d -> d.hiddenGroups != null } },
            contactMeta = contactMeta
                .takeIf { appDatas.any { d -> d.contactMeta != null } },
            contactsSortMode =
                appDatas.firstNotNullOfOrNull { it.contactsSortMode },
            activityLog = appDatas.flatMap { it.activityLog.orEmpty() }
                .takeIf { appDatas.any { d -> d.activityLog != null } },
            ussdHistory = appDatas.flatMap { it.ussdHistory.orEmpty() }
                .takeIf { appDatas.any { d -> d.ussdHistory != null } },
            callReminders = appDatas.flatMap { it.callReminders.orEmpty() }
                .takeIf { appDatas.any { d -> d.callReminders != null } },
            legacyFamilyTree =
                appDatas.firstNotNullOfOrNull { it.legacyFamilyTree },
            hiddenPhotoKeys = appDatas.flatMap { it.hiddenPhotoKeys.orEmpty() }
                .toSet()
                .takeIf { appDatas.any { d -> d.hiddenPhotoKeys != null } },
            extraPrefs = appDatas.firstNotNullOfOrNull { it.extraPrefs },
            autoTheme = appDatas.firstNotNullOfOrNull { it.autoTheme },
            customFonts = appDatas.flatMap { it.customFonts.orEmpty() }
                .distinctBy { it.id }
                .takeIf { appDatas.any { d -> d.customFonts != null } },
            appIcon = appDatas.firstNotNullOfOrNull { it.appIcon },
            scheduledSms =
                appDatas.firstNotNullOfOrNull { it.scheduledSms },
            activityReport =
                appDatas.firstNotNullOfOrNull { it.activityReport },
            noteFolders =
                appDatas.firstNotNullOfOrNull { it.noteFolders },
            noteTemplates =
                appDatas.firstNotNullOfOrNull { it.noteTemplates }
        )
        return Restored(
            settings = firstOf { it.settings },
            styles = slices.flatMap { it.styles }.distinctBy { it.lookupKey },
            groups = slices.flatMap { it.groups },
            contacts = slices.flatMap { it.contacts }.distinct(),
            messages = slices.flatMap { it.messages },
            blocklist = slices.flatMap { it.blocklist }.distinct(),
            tags = BackupTags(
                global = slices.flatMap { it.tags.global }.distinctBy { it.id },
                locals = slices.flatMap { it.tags.locals.entries }
                    .groupBy({ it.key }, { it.value })
                    .mapValues { (_, v) -> v.flatten().distinctBy { it.id } },
                assignments = slices.flatMap { it.tags.assignments.entries }
                    .groupBy({ it.key }, { it.value })
                    .mapValues { (_, v) -> v.flatten().toSet() },
                fieldTags = slices.flatMap { it.tags.fieldTags.entries }
                    .groupBy({ it.key }, { it.value })
                    .mapValues { (_, v) -> v.flatten().distinct() }
            ),
            notes = BackupNotes(
                notes = slices.flatMap { it.notes.notes }.distinctBy { it.id },
                callNotes = slices.fold(emptyMap<Long, String>()) { acc, s ->
                    acc + s.notes.callNotes
                },
                timedNotes = slices.flatMap { it.notes.timedNotes }
                    .distinctBy { it.id },
                marks = slices.flatMap { it.notes.marks }.distinctBy { it.id }
            ),
            sims = firstOf { it.sims.takeIf { s -> !s.isEmpty } }
                ?: BackupSims(),
            messageMeta = firstOf {
                it.messageMeta.takeIf { m -> !m.isEmpty }
            } ?: BackupMessageMeta(),
            conversationMeta = firstOf {
                it.conversationMeta.takeIf { m -> !m.isEmpty }
            } ?: BackupConversationMeta(),
            messageGroups = slices.flatMap { it.messageGroups }
                .distinctBy { it.title.lowercase() },
            trees = firstOf { it.trees },
            treeTextColors = firstOf { it.treeTextColors },
            messageDrafts = slices.fold(emptyMap<String, String>()) { acc, s ->
                acc + s.messageDrafts
            },
            appData = appData,
            recents = slices.flatMap { it.recents }
                .distinctBy { it.dedupeKey },
            themeSettings = firstOf { it.themeSettings },
            sectionsPresent = slices.flatMap { it.sectionsPresent }.toSet(),
            version = slices.maxOfOrNull { it.version } ?: 0,
            exportedAt = slices.maxOfOrNull { it.exportedAt } ?: 0L,
            complete = BackupCompleteData.merge(
                slices.mapNotNull { it.complete }
            ),
            secrets = slices.firstNotNullOfOrNull { it.secrets },
            groupExtras = slices.fold(emptyMap()) { acc, slice ->
                acc + slice.groupExtras
            },
            checksum = slices.firstOrNull()?.checksum ?: Checksum.ABSENT,
            fromEncrypted = slices.any { it.fromEncrypted }
        )
    }

    /** Rough item count of [kind]'s slice, for import previews. */
    fun sectionCount(kind: SectionKind, restored: Restored): Int {
        val slice = sliceForSection(kind, restored)
        val data = slice.appData
        val completeCount = slice.complete?.countFor(kind) ?: 0
        val secretsCount = slice.secrets?.count ?: 0
        return completeCount + secretsCount + when (kind) {
            SectionKind.GRAPH -> data?.contactMeta.orEmpty().values
                .sumOf { it.relations.size }
            SectionKind.TREE -> (slice.trees?.trees?.size ?: 0) +
                (if (slice.trees != null) 1 else 0) +
                (if (slice.treeTextColors != null) 1 else 0) +
                (data?.legacyFamilyTree?.members?.size ?: 0)
            SectionKind.CONTACTS -> slice.contacts.size + slice.groups.size +
                slice.tags.definitionCount + slice.blocklist.size +
                (data?.contactMeta?.size ?: 0) +
                (data?.hiddenGroups?.size ?: 0) +
                (data?.hiddenPhotoKeys?.size ?: 0)
            SectionKind.THEMES -> (data?.savedThemes?.size ?: 0) +
                (if (slice.themeSettings != null) 1 else 0) +
                (if (data?.autoTheme != null) 1 else 0) +
                (data?.customFonts?.size ?: 0) +
                (if (data?.appIcon != null) 1 else 0)
            SectionKind.MESSAGES -> slice.messages.size +
                slice.messageDrafts.size + slice.messageGroups.size +
                slice.messageMeta.count +
                (if (data?.scheduledSms != null) 1 else 0)
            SectionKind.NOTES -> slice.notes.count +
                (if (data?.noteFolders != null) 1 else 0) +
                (if (data?.noteTemplates != null) 1 else 0)
            SectionKind.APP_SETTINGS ->
                (if (slice.settings != null) 1 else 0) +
                    slice.sims.identities.size +
                    (if (data?.screening != null) 1 else 0) +
                    (if (data?.callScreen != null) 1 else 0) +
                    (if (data?.extraPrefs != null) 1 else 0)
            SectionKind.RECENTS -> slice.recents.size +
                (data?.activityLog?.size ?: 0) +
                (data?.ussdHistory?.size ?: 0) +
                (data?.callReminders?.size ?: 0) +
                (data?.screeningLog?.size ?: 0) +
                (if (data?.activityReport != null) 1 else 0)
        }
    }

    fun hasSectionData(kind: SectionKind, restored: Restored): Boolean =
        sectionCount(kind, restored) > 0

    /**
     * Section-scoped export file (item 6). Takes the same collected
     * data as [exportFull] and writes only [kind]'s slice, whatever
     * else the caller passed in.
     */
    fun exportSection(
        kind: SectionKind,
        settings: Settings,
        styles: Map<String, ContactStyle>,
        groups: List<Group>,
        membership: Map<Long, Set<String>>,
        contacts: List<BackupContact>,
        messages: List<BackupMessage>,
        blocklist: Collection<String>,
        tags: BackupTags = BackupTags(),
        notes: BackupNotes = BackupNotes(),
        sims: BackupSims = BackupSims(),
        messageMeta: BackupMessageMeta = BackupMessageMeta(),
        conversationMeta: BackupConversationMeta = BackupConversationMeta(),
        messageGroups: List<MessageGroup> = emptyList(),
        trees: TreeBuilder.Workspace? = null,
        treeTextColors: TreeBuilder.TextColors? = null,
        messageDrafts: Map<String, String> = emptyMap(),
        appData: BackupAppData? = null,
        recents: List<BackupCall> = emptyList(),
        /** Item 5 complete payload; sliced to [kind] here. */
        complete: BackupCompleteData? = null,
        /** Secrets: App settings section only, encrypted/warned only. */
        secretsEncryptedOrWarnedPlaintext: BackupSecretsData? = null,
        groupExtras: Map<String, BackupGroupExtra> = emptyMap()
    ): String {
        val underlying = when (kind) {
            SectionKind.GRAPH -> setOf(SECTION_APP_DATA)
            SectionKind.TREE -> setOf(SECTION_TREES, SECTION_APP_DATA)
            SectionKind.CONTACTS -> setOf(
                SECTION_CONTACTS, SECTION_TAGS, SECTION_BLOCKLIST,
                SECTION_APP_DATA, "groups"
            )
            SectionKind.THEMES -> setOf(SECTION_APP_DATA)
            SectionKind.MESSAGES -> setOf(SECTION_MESSAGES, SECTION_APP_DATA)
            SectionKind.NOTES -> setOf(SECTION_NOTES, SECTION_APP_DATA)
            SectionKind.APP_SETTINGS -> setOf(
                SECTION_SETTINGS, SECTION_SIMS, SECTION_APP_DATA
            )
            SectionKind.RECENTS -> setOf(SECTION_RECENTS, SECTION_APP_DATA)
        } + SECTION_COMPLETE
        return exportFull(
            settings = settings,
            styles = if (kind == SectionKind.CONTACTS) styles else emptyMap(),
            groups = if (kind == SectionKind.CONTACTS) groups else emptyList(),
            membership = if (kind == SectionKind.CONTACTS) {
                membership
            } else {
                emptyMap()
            },
            contacts = if (kind == SectionKind.CONTACTS) {
                contacts
            } else {
                emptyList()
            },
            messages = if (kind == SectionKind.MESSAGES) {
                messages
            } else {
                emptyList()
            },
            blocklist = if (kind == SectionKind.CONTACTS) {
                blocklist
            } else {
                emptyList()
            },
            sections = underlying + kind.marker,
            tags = if (kind == SectionKind.CONTACTS) tags else BackupTags(),
            notes = if (kind == SectionKind.NOTES) notes else BackupNotes(),
            sims = if (kind == SectionKind.APP_SETTINGS) sims else BackupSims(),
            messageMeta = if (kind == SectionKind.MESSAGES) {
                messageMeta
            } else {
                BackupMessageMeta()
            },
            conversationMeta = if (kind == SectionKind.MESSAGES) {
                conversationMeta
            } else {
                BackupConversationMeta()
            },
            messageGroups = if (kind == SectionKind.MESSAGES) {
                messageGroups
            } else {
                emptyList()
            },
            trees = if (kind == SectionKind.TREE) trees else null,
            treeTextColors = if (kind == SectionKind.TREE) {
                treeTextColors
            } else {
                null
            },
            messageDrafts = if (kind == SectionKind.MESSAGES) {
                messageDrafts
            } else {
                emptyMap()
            },
            appData = sliceAppData(kind, appData),
            recents = if (kind == SectionKind.RECENTS) recents else emptyList(),
            themeSettings = if (kind == SectionKind.THEMES) settings else null,
            includeSettings = kind == SectionKind.APP_SETTINGS,
            includeStylesGroups = kind == SectionKind.CONTACTS,
            settingsExcludeThemeKeys = kind == SectionKind.APP_SETTINGS,
            complete = complete?.slice(kind),
            secretsEncryptedOrWarnedPlaintext =
                if (kind == SectionKind.APP_SETTINGS) {
                    secretsEncryptedOrWarnedPlaintext
                } else {
                    null
                },
            groupExtras = if (kind == SectionKind.CONTACTS) {
                groupExtras
            } else {
                emptyMap()
            }
        )
    }

    private fun messageMetaToJson(meta: BackupMessageMeta): JSONObject {
        val o = JSONObject()
        o.put("starred", JSONArray(meta.starredKeys.sorted()))
        o.put("pinned", JSONArray(meta.pinnedKeys.sorted()))
        o.put("mutedThreads", JSONArray(meta.mutedThreadIds.sorted()))
        o.put(
            "savedTexts",
            JSONArray(meta.savedTexts.map {
                com.lephono.bisto.core.SavedTextCodec.encode(it)
            })
        )
        val sims = JSONObject()
        meta.simMap.forEach { (k, v) -> sims.put(k.toString(), v) }
        o.put("simByMessage", sims)
        if (meta.notificationPrivacy.isNotEmpty()) {
            o.put("notifPrivacy", meta.notificationPrivacy)
        }
        meta.notificationSound?.let { o.put("notifSound", it) }
        meta.deliveryReports?.let { o.put("deliveryReports", it) }
        meta.smartRecognition?.let { o.put("smartRecognition", it) }
        o.put("smartDisabledKinds", JSONArray(meta.smartDisabledKinds.sorted()))
        if (meta.textSizePercent > 0) o.put("textSizePercent", meta.textSizePercent)
        meta.saveDrafts?.let { o.put("saveDrafts", it) }
        meta.partialSelection?.let { o.put("partialSelection", it) }
        meta.copyIncludesSender?.let { o.put("copyIncludesSender", it) }
        if (meta.incomingBubbleColor != 0) {
            o.put("incomingBubbleColor", meta.incomingBubbleColor)
        }
        return o
    }

    private fun conversationMetaToJson(
        meta: BackupConversationMeta
    ): JSONObject {
        val o = JSONObject()
        val entries = JSONObject()
        meta.entries.forEach { (threadId, entry) ->
            entries.put(
                threadId.toString(),
                JSONObject()
                    .put("pinned", entry.pinned)
                    .put("archived", entry.archived)
                    .put("color", entry.colorArgb)
            )
        }
        o.put("entries", entries)
        if (meta.bubbleShape.isNotEmpty()) o.put("bubbleShape", meta.bubbleShape)
        if (meta.defaultBubbleColor != 0) {
            o.put("defaultBubbleColor", meta.defaultBubbleColor)
        }
        return o
    }

    private fun messageGroupsToJson(groups: List<MessageGroup>): JSONArray {
        val arr = JSONArray()
        groups.forEach { g ->
            arr.put(
                JSONObject()
                    .put("title", g.title)
                    .put("addresses", JSONArray(g.addresses.sorted()))
                    .put("backgroundColor", g.backgroundColorArgb)
                    // Item 5: background picture file rides the complete
                    // section; this is its relative path there.
                    .apply {
                        relPathOfAppFile(g.backgroundImage)?.let {
                            put("backgroundImage", it)
                        }
                    }
            )
        }
        return arr
    }

    private fun tagToJson(tag: ContactTags.Tag): JSONObject = JSONObject().apply {
        put("id", tag.id)
        put("name", tag.name)
        put("color", tag.color)
        put("category", tag.category)
        put("local", tag.local)
    }

    private fun tagsToJson(tags: BackupTags): JSONObject {
        val o = JSONObject()
        o.put("global", JSONArray(tags.global.map { tagToJson(it) }))
        val locals = JSONObject()
        tags.locals.forEach { (k, v) -> locals.put(k, JSONArray(v.map { tagToJson(it) })) }
        o.put("locals", locals)
        val assignments = JSONObject()
        tags.assignments.forEach { (k, v) -> assignments.put(k, JSONArray(v.sorted())) }
        o.put("assignments", assignments)
        val fields = JSONObject()
        tags.fieldTags.forEach { (k, v) ->
            fields.put(k, JSONArray(v.map { f ->
                JSONObject().put("t", f.tagId).put("k", f.kind).put("v", f.value)
            }))
        }
        o.put("fieldTags", fields)
        return o
    }

    private fun notesToJson(notes: BackupNotes): JSONObject {
        val o = JSONObject()
        o.put("notes", JSONArray(NotesStore.encode(notes.notes)))
        val callNotes = JSONObject()
        notes.callNotes.forEach { (k, v) -> callNotes.put(k.toString(), v) }
        o.put("callNotes", callNotes)
        o.put("timedNotes", JSONArray(CallExtras.encodeNotes(notes.timedNotes)))
        o.put("marks", JSONArray(CallExtras.encodeMarks(notes.marks)))
        return o
    }

    private fun simsToJson(sims: BackupSims): JSONObject {
        val o = JSONObject()
        // Reuse the store codec (Base64 fields, hashed ICCID only).
        o.put("identities", SimIdentitiesCodec.encode(sims.identities))
        val lines = JSONObject()
        sims.contactLines.forEach { (k, v) -> lines.put(k, v) }
        o.put("contactLines", lines)
        return o
    }

    private fun settingsToJson(settings: Settings): JSONObject {
        val s = JSONObject()
        s.put("theme", settings.theme)
        s.put("accent", settings.accent)
        s.put("customAccent", settings.customAccent)
        s.put("language", settings.language)
        s.put("density", settings.density)
        s.put("arabicDigits", settings.arabicDigits)
        s.put("showGroups", settings.showGroups)
        s.put("favouritesFirst", settings.favouritesFirst)
        s.put("keepAwake", settings.keepAwake)
        s.put("tabThemes", JSONObject(settings.tabThemes))
        s.put("speedDial", JSONObject(settings.speedDial))
        s.put("flashOnIncoming", settings.flashOnIncoming)
        s.put("flipToSilence", settings.flipToSilence)
        s.put("shakeToAnswer", settings.shakeToAnswer)
        s.put("missedCallReminder", settings.missedCallReminder)
        s.put("missedReminderMinutes", settings.missedReminderMinutes)
        s.put("groupRecents", settings.groupRecents)
        s.put("customThemeBackground", settings.customThemeBackground)
        s.put("customThemeSurface", settings.customThemeSurface)
        s.put("customThemeText", settings.customThemeText)
        s.put("customThemeShadow", settings.customThemeShadow)
        s.put("fontScale", settings.fontScale.toDouble())
        s.put("fontStyle", settings.fontStyle)
        s.put("sectionThemes", ThemeEngine.encodeSectionThemes(settings.sectionThemes))
        s.put("iconStyle", settings.iconStyle)
        s.put("tabIcons", JSONObject(settings.tabIcons))
        s.put("iconFillColor", settings.iconFillColor)
        s.put("iconStateMode", settings.iconStateMode)
        s.put("simLabels", JSONObject(settings.simLabels))
        s.put("simColors", JSONObject(settings.simColors.mapValues { it.value }))
        s.put("defaultSimSubId", settings.defaultSimSubId)
        s.put("defaultSmsSimSubId", settings.defaultSmsSimSubId)
        s.put("featureToggles", JSONObject(settings.featureToggles))
        // App-lock gate choices travel; the PIN hash never does. The master
        // switch is exported as-is: on a new phone the owner must set a PIN
        // before the gate can actually lock (AppLockGateScreen fails open
        // with an explanation until then).
        s.put("appLockEnabled", settings.appLockEnabled)
        s.put("appLockContacts", settings.appLockContacts)
        s.put("appLockMessages", settings.appLockMessages)
        s.put("appLockVault", settings.appLockVault)
        s.put("hideContacts", settings.hideContacts)
        // v6: post-call bar + fast reconnect (dropped before 1.9.22).
        s.put("postCallBar", settings.postCallBar)
        s.put("postCallDismissSec", settings.postCallDismissSec)
        s.put("postCallSkipShort", settings.postCallSkipShort)
        s.put("postCallSkipBlocked", settings.postCallSkipBlocked)
        s.put("reconnectPrompt", settings.reconnectPrompt)
        s.put("reconnectCountdownSec", settings.reconnectCountdownSec)
        s.put("showSpeedDialStrip", settings.showSpeedDialStrip)
        s.put("showDialpadEditToolbar", settings.showDialpadEditToolbar)
        return s
    }

    // ---- v6 appData codec ---------------------------------------------------

    private fun appDataToJson(data: BackupAppData): JSONObject {
        val o = JSONObject()
        data.savedThemes?.let {
            o.put("savedThemes", JSONArray(SavedThemes.encode(it)))
        }
        data.screening?.let { c ->
            o.put("screening", JSONObject()
                .put("enabled", c.enabled)
                .put("blocklistAction", c.blocklistAction.name)
                .put("privateAction", c.privateAction.name)
                .put("unknownAction", c.unknownAction.name)
                .put("spamAction", c.spamAction.name)
                .put("spamPrefixes", JSONArray(c.spamPrefixes.sorted()))
                .put("internationalAction", c.internationalAction.name)
                .put("homeCountryCode", c.homeCountryCode)
                .put("allowContacts", c.allowContacts)
                .put("repeatAllowMinutes", c.repeatAllowMinutes))
        }
        data.screeningLog?.let { log ->
            val arr = JSONArray()
            log.forEach { e ->
                arr.put(JSONObject()
                    .put("t", e.timeMillis).put("n", e.number)
                    .put("nn", e.normalized).put("a", e.action.name)
                    .put("r", e.reason))
            }
            o.put("screeningLog", arr)
        }
        data.callScreen?.let { c ->
            o.put("callScreen", JSONObject()
                // Item 5: general background file rides the complete
                // section; per-contact backgrounds ride raw prefs+files.
                .apply {
                    c.generalBackgroundPath?.let { relPathOfAppFile(it) }
                        ?.let { put("generalBackground", it) }
                }
                .put("dim", c.dim.toDouble())
                .put("blurDp", c.blurRadiusDp.toDouble())
                .put("endStyle", c.endStyle.name)
                .put("endColorHex", c.endColorHex)
                .put("endSizeDp", c.endSizeDp)
                .put("endShowLabel", c.endShowLabel)
                .put("endIcon", c.endIcon.name)
                .put("showRecord", c.showRecord)
                .put("showBluetooth", c.showBluetooth)
                .put("showMore", c.showMore))
        }
        data.hiddenGroups?.let {
            o.put("hiddenGroups", JSONArray(it.sorted()))
        }
        data.contactMeta?.let { metas ->
            val m = JSONObject()
            for ((key, meta) in metas) {
                m.put(key, JSONObject()
                    .put("hidden", meta.hidden)
                    .put("name", meta.contactName)
                    .put("fields", JSONArray(meta.customFields.map { f ->
                        JSONObject().put("l", f.label).put("v", f.value)
                    }))
                    .put("relations", JSONArray(meta.relations.map { r ->
                        JSONObject().put("k", r.lookupKey)
                            .put("n", r.nameSnapshot).put("kind", r.kind)
                            .put("l", r.label).put("mode", r.mode)
                            .put("il", r.inverseLabel).put("pair", r.pairId)
                    }))
                    .put("reminders", JSONArray(meta.reminders.map { r ->
                        // Item 6 rich fields ride the same v6 appData
                        // section; older readers ignore the extra keys,
                        // older files simply lack them (legacy reminder).
                        JSONObject().put("id", r.id).put("t", r.title)
                            .put("at", r.triggerAt).put("kind", r.kind)
                            .put("b", r.birthday)
                            .put("contacts", JSONArray(r.contacts.map { c ->
                                JSONObject().put("k", c.lookupKey)
                                    .put("n", c.name).put("num", c.number)
                            }))
                            .put("actions", JSONArray(r.actions.map { a ->
                                JSONObject().put("kind", a.kind)
                                    .put("k", a.lookupKey)
                                    .put("n", a.name).put("num", a.number)
                            }))
                            .put("note", r.noteText)
                            // 1.9.28 recurrence (#25); absent in older
                            // files = one-shot on decode.
                            .put("recur", r.recurrence)
                            .put("seriesEnd", r.seriesEndAt)
                            .put("anchorMonth", r.anchorMonth)
                            .put("anchorDay", r.anchorDay)
                    }))
                    .put("ring", meta.ringtoneUri ?: "")
                    .put("ringTitle", meta.ringtoneTitle ?: "")
                    .apply {
                        if (meta.localBirthday != null) {
                            put("lb", meta.localBirthday)
                        }
                        if (meta.pinned) put("pinned", true)
                        if (meta.mapLink.isNotBlank()) {
                            put("mapLink", meta.mapLink)
                        }
                        if (meta.editHistory.isNotEmpty()) {
                            put("edits", JSONArray(meta.editHistory.map { r ->
                                JSONObject().put("at", r.atMillis)
                                    .put("f", r.field)
                                    .put("o", r.oldValue)
                                    .put("n", r.newValue)
                            }))
                        }
                        if (meta.customDates.isNotEmpty()) {
                            put("dates", JSONArray(meta.customDates.map { d ->
                                JSONObject().put("id", d.id)
                                    .put("l", d.label).put("d", d.date)
                                    .put("remind", d.remind)
                            }))
                        }
                    })
            }
            o.put("contactMeta", m)
        }
        data.contactsSortMode?.let { o.put("contactsSortMode", it) }
        data.activityLog?.let {
            o.put("activityLog", ActivityLog.encode(it))
        }
        data.ussdHistory?.let {
            o.put("ussdHistory",
                com.lephono.bisto.core.UssdHistoryCodec.encode(it))
        }
        data.callReminders?.let { reminders ->
            val arr = JSONArray()
            reminders.forEach { r ->
                arr.put(JSONObject()
                    .put("number", r.number).put("title", r.title)
                    .put("triggerAt", r.triggerAt)
                    .put("createdAt", r.createdAt).put("id", r.id)
                    .put("requestCode", r.requestCode)
                    .put("body", r.body))
            }
            o.put("callReminders", arr)
        }
        data.legacyFamilyTree?.let {
            o.put("legacyFamilyTree", JSONObject(FamilyTreeStore.encode(it)))
        }
        data.hiddenPhotoKeys?.let {
            o.put("hiddenPhotoKeys", JSONArray(it.sorted()))
        }
        data.extraPrefs?.let { e ->
            o.put("extraPrefs", JSONObject()
                .put("incomingStyle", e.incomingStyle)
                .put("notificationMode", e.notificationMode)
                .put("dialpadSimSubId", e.dialpadSimSubId)
                .put("scheduledBackupEnabled", e.scheduledBackupEnabled)
                .put("scheduledBackupIntervalDays",
                    e.scheduledBackupIntervalDays)
                .put("androidBubbles", e.androidBubbles))
        }
        // 1.9.28 stores: embedded JSON where the store exports JSON,
        // plain strings for autoTheme/appIcon.
        data.autoTheme?.let { o.put("autoTheme", it) }
        data.customFonts?.let { fonts ->
            o.put("customFonts", JSONArray(fonts.map { f ->
                JSONObject().put("id", f.id).put("name", f.name)
                    .put("fileName", f.fileName)
                    .put("sizeBytes", f.sizeBytes)
                    .put("addedAt", f.addedAt)
                    .put("base64", f.base64)
            }))
        }
        data.appIcon?.let { o.put("appIcon", it) }
        data.scheduledSms?.let { o.put("scheduledSms", JSONArray(it)) }
        data.activityReport?.let {
            o.put("activityReport", JSONObject(it))
        }
        data.noteFolders?.let { o.put("noteFolders", JSONArray(it)) }
        data.noteTemplates?.let {
            o.put("noteTemplates", JSONArray(it))
        }
        return o
    }

    private fun appDataFromJson(o: JSONObject): BackupAppData {
        fun <T> arr(key: String, map: (JSONObject) -> T?): List<T>? {
            val a = o.optJSONArray(key) ?: return null
            val out = ArrayList<T>()
            for (i in 0 until a.length()) {
                a.optJSONObject(i)?.let { map(it)?.let { v -> out.add(v) } }
            }
            return out
        }
        val screening = o.optJSONObject("screening")?.let { c ->
            val d = ScreeningConfig()
            ScreeningConfig(
                enabled = c.optBoolean("enabled", d.enabled),
                blocklistAction = ScreeningAction.fromName(
                    c.optString("blocklistAction"), d.blocklistAction),
                privateAction = ScreeningAction.fromName(
                    c.optString("privateAction"), d.privateAction),
                unknownAction = ScreeningAction.fromName(
                    c.optString("unknownAction"), d.unknownAction),
                spamAction = ScreeningAction.fromName(
                    c.optString("spamAction"), d.spamAction),
                spamPrefixes = stringSet(c.optJSONArray("spamPrefixes"))
                    .map { ScreeningPrefs.normalizePrefix(it) }
                    .filter { it.isNotEmpty() }.toSet(),
                internationalAction = ScreeningAction.fromName(
                    c.optString("internationalAction"),
                    d.internationalAction),
                homeCountryCode = ScreeningPrefs.normalizePrefix(
                    c.optString("homeCountryCode", "")),
                allowContacts = c.optBoolean("allowContacts", d.allowContacts),
                repeatAllowMinutes = c.optInt(
                    "repeatAllowMinutes", d.repeatAllowMinutes)
                    .coerceIn(0, 24 * 60)
            )
        }
        val callScreen = o.optJSONObject("callScreen")?.let { c ->
            val d = CallScreenPrefs.Config()
            CallScreenPrefs.Config(
                // Relative complete-section path or null (older files);
                // applySelective resolves it after files land.
                generalBackgroundPath = c.optString("generalBackground")
                    .ifBlank { null },
                dim = c.optDouble("dim", d.dim.toDouble()).toFloat()
                    .coerceIn(0f, 0.8f),
                blurRadiusDp = c.optDouble("blurDp", d.blurRadiusDp.toDouble())
                    .toFloat().coerceIn(0f, CallScreenPrefs.MAX_BLUR_DP),
                endStyle = CallScreenPrefs.EndButtonStyle.entries
                    .firstOrNull { it.name == c.optString("endStyle") }
                    ?: d.endStyle,
                endColorHex = c.optString("endColorHex")
                    .takeIf { CallScreenPrefs.parseColorHexOrNull(it) != null }
                    ?: d.endColorHex,
                endSizeDp = c.optInt("endSizeDp", d.endSizeDp).coerceIn(
                    CallScreenPrefs.MIN_END_SIZE_DP,
                    CallScreenPrefs.MAX_END_SIZE_DP),
                endShowLabel = c.optBoolean("endShowLabel", d.endShowLabel),
                endIcon = CallScreenPrefs.EndButtonIcon.entries
                    .firstOrNull { it.name == c.optString("endIcon") }
                    ?: d.endIcon,
                showRecord = c.optBoolean("showRecord", d.showRecord),
                showBluetooth = c.optBoolean("showBluetooth", d.showBluetooth),
                showMore = c.optBoolean("showMore", d.showMore)
            )
        }
        val contactMeta = o.optJSONObject("contactMeta")?.let { m ->
            val out = LinkedHashMap<String, ContactMeta.Meta>()
            for (key in m.keys()) {
                if (key.isBlank()) continue
                val e = m.optJSONObject(key) ?: continue
                fun <T> objs(field: String, map: (JSONObject) -> T?): List<T> {
                    val a = e.optJSONArray(field) ?: return emptyList()
                    val list = ArrayList<T>()
                    for (i in 0 until a.length()) {
                        a.optJSONObject(i)?.let {
                            map(it)?.let { v -> list.add(v) }
                        }
                    }
                    return list
                }
                out[key] = ContactMeta.Meta(
                    hidden = e.optBoolean("hidden", false),
                    customFields = objs("fields") { f ->
                        ContactMeta.CustomField(
                            f.optString("l"), f.optString("v"))
                            .takeIf { it.label.isNotBlank() ||
                                it.value.isNotBlank() }
                    },
                    relations = objs("relations") { r ->
                        ContactMeta.Relation(
                            lookupKey = r.optString("k"),
                            nameSnapshot = r.optString("n"),
                            kind = r.optString(
                                "kind", ContactMeta.Relation.CUSTOM),
                            label = r.optString("l"),
                            mode = r.optString("mode",
                                com.lephono.bisto.core.Relations.MODE_ONEWAY),
                            inverseLabel = r.optString("il"),
                            pairId = r.optString("pair")
                        ).takeIf { it.lookupKey.isNotBlank() }
                    },
                    reminders = objs("reminders") { r ->
                        fun <T> sub(field: String, map: (JSONObject) -> T): List<T> {
                            val a = r.optJSONArray(field) ?: return emptyList()
                            val list = ArrayList<T>()
                            for (i in 0 until a.length()) {
                                a.optJSONObject(i)?.let { list.add(map(it)) }
                            }
                            return list
                        }
                        ContactMeta.Reminder(
                            id = r.optLong("id"),
                            title = r.optString("t"),
                            triggerAt = r.optLong("at"),
                            kind = r.optString("kind",
                                ContactMeta.Reminder.KIND_CUSTOM),
                            birthday = r.optString("b"),
                            // Absent in pre-item-6 files: empty here,
                            // owner-contact migration happens on read
                            // in ContactMeta.load, not in the codec.
                            contacts = com.lephono.bisto.core.ReminderCore
                                .normalizeContacts(sub("contacts") { c ->
                                    com.lephono.bisto.core.ReminderCore
                                        .ContactRef(
                                            c.optString("k"),
                                            c.optString("n"),
                                            c.optString("num")
                                        )
                                }),
                            actions = com.lephono.bisto.core.ReminderCore
                                .normalizeActions(sub("actions") { a ->
                                    com.lephono.bisto.core.ReminderCore.Action(
                                        a.optString("kind"),
                                        a.optString("k"),
                                        a.optString("n"),
                                        a.optString("num")
                                    )
                                }),
                            noteText = r.optString("note"),
                            recurrence = r.optString("recur", "none"),
                            seriesEndAt = r.optLong("seriesEnd"),
                            anchorMonth = r.optInt("anchorMonth"),
                            anchorDay = r.optInt("anchorDay")
                        ).takeIf { it.triggerAt > 0 }
                    },
                    ringtoneUri = e.optString("ring").ifBlank { null },
                    ringtoneTitle = e.optString("ringTitle").ifBlank { null },
                    contactName = e.optString("name"),
                    localBirthday = if (e.has("lb")) e.optString("lb")
                        else null,
                    pinned = e.optBoolean("pinned", false),
                    mapLink = e.optString("mapLink"),
                    editHistory = objs("edits") { r ->
                        com.lephono.bisto.core.ContactTimeline.EditRecord(
                            atMillis = r.optLong("at"),
                            field = r.optString("f"),
                            oldValue = r.optString("o"),
                            newValue = r.optString("n")
                        ).takeIf { it.atMillis > 0 && it.field.isNotBlank() }
                    },
                    customDates = com.lephono.bisto.core.CustomDates
                        .sanitize(objs("dates") { d ->
                            com.lephono.bisto.core.CustomDateField(
                                id = d.optLong("id"),
                                label = d.optString("l"),
                                date = d.optString("d"),
                                remind = d.optBoolean("remind", false)
                            )
                        })
                )
            }
            out
        }
        return BackupAppData(
            savedThemes = o.optJSONArray("savedThemes")?.let {
                SavedThemes.decode(it.toString())
                    .mapNotNull { theme -> SavedThemes.sanitized(theme) }
            },
            screening = screening,
            screeningLog = arr("screeningLog") { e ->
                ScreeningLogEntry(
                    timeMillis = e.optLong("t"),
                    number = e.optString("n"),
                    normalized = e.optString("nn"),
                    action = ScreeningAction.fromName(
                        e.optString("a"), ScreeningAction.ALLOW),
                    reason = e.optString("r")
                )
            },
            callScreen = callScreen,
            hiddenGroups = o.optJSONArray("hiddenGroups")
                ?.let { stringSet(it) },
            contactMeta = contactMeta,
            contactsSortMode = o.optString("contactsSortMode")
                .takeIf { o.has("contactsSortMode") && it.isNotBlank() },
            activityLog = if (o.has("activityLog")) {
                ActivityLog.decode(o.optString("activityLog"))
            } else null,
            ussdHistory = if (o.has("ussdHistory")) {
                com.lephono.bisto.core.UssdHistoryCodec.decode(
                    o.optString("ussdHistory"))
            } else null,
            callReminders = arr("callReminders") { r ->
                RecentActivityLog.ReminderEntry(
                    number = r.optString("number"),
                    title = r.optString("title"),
                    triggerAt = r.optLong("triggerAt"),
                    createdAt = r.optLong("createdAt"),
                    id = r.optLong("id", r.optLong("createdAt")),
                    requestCode = r.optInt("requestCode", 0),
                    body = r.optString("body")
                ).takeIf { it.number.isNotBlank() && it.triggerAt > 0 }
            },
            legacyFamilyTree = o.optJSONObject("legacyFamilyTree")?.let {
                FamilyTreeStore.decode(it.toString())
            },
            hiddenPhotoKeys = o.optJSONArray("hiddenPhotoKeys")
                ?.let { stringSet(it) },
            extraPrefs = o.optJSONObject("extraPrefs")?.let { e ->
                BackupExtraPrefs(
                    incomingStyle = e.optString("incomingStyle"),
                    notificationMode = e.optString("notificationMode"),
                    dialpadSimSubId = e.optInt("dialpadSimSubId", -1),
                    scheduledBackupEnabled =
                        e.optBoolean("scheduledBackupEnabled", false),
                    scheduledBackupIntervalDays =
                        e.optInt("scheduledBackupIntervalDays", 7)
                            .coerceIn(1, 90),
                    androidBubbles = e.optBoolean("androidBubbles", true)
                )
            },
            autoTheme = o.optString("autoTheme")
                .takeIf { o.has("autoTheme") && it.isNotBlank() },
            customFonts = arr("customFonts") { f ->
                CustomFontStore.BackupFont(
                    id = f.optString("id"),
                    name = f.optString("name"),
                    fileName = f.optString("fileName"),
                    sizeBytes = f.optLong("sizeBytes"),
                    addedAt = f.optLong("addedAt"),
                    base64 = f.optString("base64")
                ).takeIf { it.id.isNotBlank() && it.base64.isNotBlank() }
            },
            appIcon = o.optString("appIcon")
                .takeIf { o.has("appIcon") && it.isNotBlank() },
            scheduledSms = o.optJSONArray("scheduledSms")?.toString()
                ?: o.optString("scheduledSms")
                    .takeIf { o.has("scheduledSms") && it.isNotBlank() },
            activityReport = o.optJSONObject("activityReport")
                ?.toString()
                ?: o.optString("activityReport")
                    .takeIf { o.has("activityReport") && it.isNotBlank() },
            noteFolders = o.optJSONArray("noteFolders")?.toString()
                ?: o.optString("noteFolders")
                    .takeIf { o.has("noteFolders") && it.isNotBlank() },
            noteTemplates = o.optJSONArray("noteTemplates")?.toString()
                ?: o.optString("noteTemplates")
                    .takeIf { o.has("noteTemplates") && it.isNotBlank() }
        )
    }

    /** Everything a full or section export can carry, collected once. */
    private data class Collected(
        val styles: Map<String, ContactStyle>,
        val groups: List<Group>,
        val membership: Map<Long, Set<String>>,
        val contacts: List<BackupContact>,
        val messages: List<BackupMessage>,
        val blocklist: Set<String>,
        val tags: BackupTags,
        val notes: BackupNotes,
        val sims: BackupSims,
        val messageMeta: BackupMessageMeta,
        val conversationMeta: BackupConversationMeta,
        val messageGroups: List<MessageGroup>,
        val trees: TreeBuilder.Workspace?,
        val treeTextColors: TreeBuilder.TextColors?,
        val messageDrafts: Map<String, String>,
        val appData: BackupAppData,
        val recents: List<BackupCall>,
        val groupExtras: Map<String, BackupGroupExtra> = emptyMap()
    )

    /**
     * Collect a full backup straight from providers/repos. Used by the
     * Backup Manager export and by scheduled backup (no AppModel there).
     * Missing permissions simply yield empty sections. Call off the main thread.
     */
    fun collectFull(context: Context, settings: Settings): String =
        collectFull(context, settings, ExportOptions())

    /**
     * Full backup with item 5/37 choices. With a password in [options]
     * the result is the encrypted envelope (secrets included); with
     * the warned-plaintext flag secrets ride in plain JSON; otherwise
     * no secrets are collected at all.
     */
    fun collectFull(
        context: Context,
        settings: Settings,
        options: ExportOptions
    ): String {
        val c = collectData(context)
        val plain = exportFull(
            settings = settings, styles = c.styles, groups = c.groups,
            membership = c.membership, contacts = c.contacts,
            messages = c.messages, blocklist = c.blocklist, tags = c.tags,
            notes = c.notes, sims = c.sims, messageMeta = c.messageMeta,
            conversationMeta = c.conversationMeta,
            messageGroups = c.messageGroups, trees = c.trees,
            treeTextColors = c.treeTextColors,
            messageDrafts = c.messageDrafts, appData = c.appData,
            recents = c.recents,
            complete = BackupCompleteStore.collect(
                context, includeFiles = options.includeFiles
            ),
            secretsEncryptedOrWarnedPlaintext =
                if (options.includeSecrets) {
                    BackupCompleteStore.collectSecrets(context)
                } else {
                    null
                },
            groupExtras = c.groupExtras
        )
        val password = options.password
        return if (password != null) {
            BackupCrypto.encrypt(plain, password)
        } else {
            plain
        }
    }

    /** Item 6: one section's export file, collected the same way. */
    fun collectSection(
        context: Context,
        settings: Settings,
        kind: SectionKind
    ): String = collectSection(context, settings, kind, ExportOptions())

    /** Section export with item 5/37 choices (see [collectFull]). */
    fun collectSection(
        context: Context,
        settings: Settings,
        kind: SectionKind,
        options: ExportOptions
    ): String {
        val c = collectData(context)
        val plain = exportSection(
            kind = kind, settings = settings, styles = c.styles,
            groups = c.groups, membership = c.membership,
            contacts = c.contacts, messages = c.messages,
            blocklist = c.blocklist, tags = c.tags, notes = c.notes,
            sims = c.sims, messageMeta = c.messageMeta,
            conversationMeta = c.conversationMeta,
            messageGroups = c.messageGroups, trees = c.trees,
            treeTextColors = c.treeTextColors,
            messageDrafts = c.messageDrafts, appData = c.appData,
            recents = c.recents,
            complete = BackupCompleteStore.collect(
                context, kinds = setOf(kind),
                includeFiles = options.includeFiles
            ),
            secretsEncryptedOrWarnedPlaintext =
                if (options.includeSecrets &&
                    kind == SectionKind.APP_SETTINGS
                ) {
                    BackupCompleteStore.collectSecrets(context)
                } else {
                    null
                },
            groupExtras = c.groupExtras
        )
        val password = options.password
        return if (password != null) {
            BackupCrypto.encrypt(plain, password)
        } else {
            plain
        }
    }

    /** System call history for the Recents section; empty without permission. */
    fun collectRecents(context: Context, limit: Int = 10000): List<BackupCall> =
        try {
            CallLogRepo(context).load(limit).map { row ->
                BackupCall(
                    number = row.number, name = row.name.orEmpty(),
                    date = row.date, duration = row.duration,
                    type = row.type, isNew = row.isNew,
                    phoneAccountId = row.simRef.phoneAccountId,
                    phoneAccountComponent = row.simRef.phoneAccountComponent
                )
            }.reversed()
        } catch (t: Throwable) {
            emptyList()
        }

    private fun collectData(context: Context): Collected {
        val db = Db(context.applicationContext)
        val styles = try {
            StylesRepo(db).all()
        } catch (t: Throwable) {
            emptyMap()
        }
        val groupsRepo = GroupsRepo(db)
        val groups = try {
            groupsRepo.all()
        } catch (t: Throwable) {
            emptyList()
        }
        val membership = try {
            groupsRepo.membership()
        } catch (t: Throwable) {
            emptyMap()
        }
        val blocklist = try {
            BlocklistRepo(db).all()
        } catch (t: Throwable) {
            emptySet()
        }
        val contacts = try {
            val profiles = try {
                collectContactExtras(context)
            } catch (t: Throwable) {
                emptyMap()
            }
            val metas = try {
                ContactMeta.all(context)
            } catch (t: Throwable) {
                emptyMap()
            }
            ContactsRepo(context).load().contacts.map { contact ->
                val extra = profiles[contact.id]
                val meta = metas[contact.lookupKey]
                contact.toBackupContact().copy(
                    jobTitle = extra?.jobTitle.orEmpty(),
                    company = extra?.company.orEmpty(),
                    department = extra?.department.orEmpty(),
                    street = extra?.street.orEmpty(),
                    city = extra?.city.orEmpty(),
                    country = extra?.country.orEmpty(),
                    postalCode = extra?.postalCode.orEmpty(),
                    address = extra?.address.orEmpty(),
                    mapLink = meta?.mapLink.orEmpty(),
                    pinned = meta?.pinned ?: false,
                    birthday = extra?.birthday.orEmpty(),
                    nickname = extra?.nickname.orEmpty(),
                    note = extra?.note.orEmpty(),
                    websites = extra?.websites.orEmpty(),
                    ringtoneUri = contact.customRingtone.orEmpty(),
                    numberTypes = contact.numbers.map { it.type },
                    numberLabels = contact.numbers.map { it.label },
                    emailTypes = contact.emails.map { it.type },
                    emailLabels = contact.emails.map { it.label },
                    photoBase64 = collectContactPhoto(context, contact)
                )
            }
        } catch (t: Throwable) {
            emptyList()
        }
        val tags = try {
            BackupTags(
                global = ContactTags.all(context),
                locals = ContactTags.locals(context),
                assignments = ContactTags.assignments(context),
                fieldTags = ContactTags.allFieldTags(context)
            )
        } catch (t: Throwable) {
            BackupTags()
        }
        val notes = try {
            BackupNotes(
                notes = NotesStore.all(context),
                callNotes = CallNotes.all(context),
                timedNotes = CallExtras.allTimedNotes(context),
                marks = CallExtras.allMarks(context)
            )
        } catch (t: Throwable) {
            BackupNotes()
        }
        val sims = try {
            BackupSims(
                identities = SimIdentities.all(context),
                contactLines = styles.values
                    .filter { it.lineSubId >= 0 }
                    .associate { it.lookupKey to it.lineSubId }
            )
        } catch (t: Throwable) {
            BackupSims()
        }
        val messageMeta = try {
            BackupMessageMeta(
                starredKeys = MessageMetaStore.starredKeys(context),
                pinnedKeys = MessageMetaStore.pinnedKeys(context),
                mutedThreadIds = MessageMetaStore.mutedThreadIds(context),
                savedTexts = MessageMetaStore.savedTexts(context),
                simMap = MessageMetaStore.simMap(context),
                notificationPrivacy =
                    MessageMetaStore.notificationPrivacy(context).name,
                notificationSound = MessageMetaStore.notificationSound(context),
                deliveryReports = MessageMetaStore.deliveryReports(context),
                smartRecognition = MessageMetaStore.smartRecognition(context),
                smartDisabledKinds = MessageMetaStore.smartDisabledKinds(context)
                    .map { it.name }.toSet(),
                textSizePercent = MessageMetaStore.messageTextSizePercent(context),
                saveDrafts = MessageMetaStore.saveDrafts(context),
                partialSelection = MessageMetaStore.partialSelection(context),
                copyIncludesSender =
                    MessageMetaStore.copyIncludesSender(context),
                incomingBubbleColor =
                    MessageMetaStore.incomingBubbleColor(context)
            )
        } catch (t: Throwable) {
            BackupMessageMeta()
        }
        val conversationMeta = try {
            BackupConversationMeta(
                entries = ConversationMeta.all(context),
                bubbleShape = ConversationMeta.bubbleShape(context).name,
                defaultBubbleColor =
                    ConversationMeta.defaultBubbleColor(context)
            )
        } catch (t: Throwable) {
            BackupConversationMeta()
        }
        val messageGroups = try {
            MessageGroups.all(context)
        } catch (t: Throwable) {
            emptyList()
        }
        val trees = try {
            TreeStore.load(
                context, context.getString(R.string.family_tree_title)
            )
        } catch (t: Throwable) {
            null
        }
        val treeTextColors = try {
            TreeStore.loadTextColors(context)
        } catch (t: Throwable) {
            null
        }
        val messageDrafts = try {
            MessageDrafts.all(context)
        } catch (t: Throwable) {
            emptyMap()
        }
        // v6 appData: every remaining user-data store (see class doc).
        // Each read is isolated so one broken store cannot empty the rest.
        fun <T> safe(block: () -> T): T? = try {
            block()
        } catch (t: Throwable) {
            null
        }
        val prefs = Prefs(context)
        val appData = BackupAppData(
            savedThemes = safe { SavedThemes.all(context) },
            screening = safe { ScreeningPrefs.load(context) },
            screeningLog = safe { ScreeningPrefs.log(context) },
            callScreen = safe { CallScreenPrefs.load(context) },
            hiddenGroups = safe { GroupPrefs.hiddenKeys(context) },
            contactMeta = safe { ContactMeta.all(context) },
            contactsSortMode = safe { ContactMeta.sortMode(context) },
            activityLog = safe { ActivityLogStore.all(context) },
            ussdHistory = safe { UssdHistoryStore.all(context) },
            callReminders = safe { RecentActivityLog.reminders(context) },
            legacyFamilyTree = safe { FamilyTreeStore.load(context) },
            hiddenPhotoKeys = safe {
                ContactPhotoOverrides.all(context)
                    .filterValues { it == null }.keys
            },
            extraPrefs = safe {
                BackupExtraPrefs(
                    incomingStyle = prefs.incomingStyle().name,
                    notificationMode = prefs.notificationMode().name,
                    dialpadSimSubId = prefs.dialpadSimSubId() ?: -1,
                    scheduledBackupEnabled = prefs.scheduledBackupEnabled(),
                    scheduledBackupIntervalDays =
                        prefs.scheduledBackupIntervalDays(),
                    androidBubbles =
                        ConversationMeta.androidBubblesEnabled(context)
                )
            },
            autoTheme = safe { AutoThemeStore.exportString(context) },
            customFonts = safe {
                CustomFontStore.exportForBackup(context).first
                    .takeIf { it.isNotEmpty() }
            },
            appIcon = safe {
                com.lephono.bisto.platform.AppIconSwitcher
                    .exportValue(context)
            },
            scheduledSms = safe { ScheduledSmsStore.exportJson(context) },
            activityReport = safe {
                ActivityReportStore.exportJson(context)
            },
            noteFolders = safe { NoteFoldersStore.exportJson(context) },
            noteTemplates = safe {
                NoteTemplatesStore.exportJson(context)
            }
        )
        return Collected(
            styles = styles, groups = groups, membership = membership,
            contacts = contacts, messages = collectMessages(context),
            blocklist = blocklist, tags = tags, notes = notes, sims = sims,
            messageMeta = messageMeta, conversationMeta = conversationMeta,
            messageGroups = messageGroups, trees = trees,
            treeTextColors = treeTextColors, messageDrafts = messageDrafts,
            appData = appData, recents = collectRecents(context),
            groupExtras = collectGroupExtras(context, groups)
        )
    }

    /** Group colour (Db) + picture rel path, by title (item 5). */
    private fun collectGroupExtras(
        context: Context,
        groups: List<Group>
    ): Map<String, BackupGroupExtra> {
        val colours = HashMap<String, Int>()
        try {
            Db(context.applicationContext).readableDatabase.rawQuery(
                "SELECT title, colour FROM grp", null
            ).use { c ->
                while (c.moveToNext()) {
                    colours[c.getString(0)] = c.getInt(1)
                }
            }
        } catch (t: Throwable) {
        }
        return groups.associate { g ->
            g.title to BackupGroupExtra(
                colour = colours[g.title] ?: 0,
                imageRelPath = g.image?.let { relPathOfAppFile(it) } ?: ""
            )
        }.filterValues { it.colour != 0 || it.imageRelPath.isNotBlank() }
    }

    /**
     * Every provider extra for every contact in one query (item 5):
     * birthday, websites, note, nickname beside job/address.
     * ContactExtras.loadProfiles only filled job/address.
     */
    private fun collectContactExtras(
        context: Context
    ): Map<Long, ContactExtras.Extras> {
        val out = HashMap<Long, ContactExtras.Extras>()
        val kinds = arrayOf(
            android.provider.ContactsContract.CommonDataKinds.Event
                .CONTENT_ITEM_TYPE,
            android.provider.ContactsContract.CommonDataKinds.Website
                .CONTENT_ITEM_TYPE,
            android.provider.ContactsContract.CommonDataKinds.Note
                .CONTENT_ITEM_TYPE,
            android.provider.ContactsContract.CommonDataKinds.Nickname
                .CONTENT_ITEM_TYPE,
            android.provider.ContactsContract.CommonDataKinds.Organization
                .CONTENT_ITEM_TYPE,
            android.provider.ContactsContract.CommonDataKinds
                .StructuredPostal.CONTENT_ITEM_TYPE
        )
        try {
            context.contentResolver.query(
                android.provider.ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    android.provider.ContactsContract.Data.CONTACT_ID,
                    android.provider.ContactsContract.Data.MIMETYPE,
                    android.provider.ContactsContract.Data.DATA1,
                    android.provider.ContactsContract.Data.DATA2,
                    android.provider.ContactsContract.Data.DATA4,
                    android.provider.ContactsContract.Data.DATA5,
                    android.provider.ContactsContract.Data.DATA7,
                    android.provider.ContactsContract.Data.DATA9,
                    android.provider.ContactsContract.Data.DATA10
                ),
                android.provider.ContactsContract.Data.MIMETYPE +
                    " IN (?,?,?,?,?,?)",
                kinds, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val cur = out[id] ?: ContactExtras.Extras(null, emptyList())
                    fun keep(old: String, v: String?): String =
                        v?.takeIf { it.isNotBlank() } ?: old
                    val value = c.getString(2)
                    out[id] = when (c.getString(1)) {
                        kinds[0] -> {
                            val type = if (c.isNull(3)) 0 else c.getInt(3)
                            if (type == android.provider.ContactsContract
                                    .CommonDataKinds.Event.TYPE_BIRTHDAY &&
                                !value.isNullOrBlank()
                            ) {
                                cur.copy(birthday = value)
                            } else {
                                cur
                            }
                        }
                        kinds[1] -> if (value.isNullOrBlank()) {
                            cur
                        } else {
                            cur.copy(
                                websites = (cur.websites + value).distinct()
                            )
                        }
                        kinds[2] -> cur.copy(note = keep(cur.note, value))
                        kinds[3] -> cur.copy(
                            nickname = keep(cur.nickname, value)
                        )
                        kinds[4] -> cur.copy(
                            company = keep(cur.company, value),
                            jobTitle = keep(cur.jobTitle, c.getString(4)),
                            department = keep(cur.department, c.getString(5))
                        )
                        else -> cur.copy(
                            address = keep(cur.address, value),
                            street = keep(cur.street, c.getString(4)),
                            city = keep(cur.city, c.getString(6)),
                            postalCode = keep(cur.postalCode, c.getString(7)),
                            country = keep(cur.country, c.getString(8))
                        )
                    }
                }
            }
        } catch (t: Throwable) {
        }
        return out
    }

    /** Contact photo as base64, capped; "" when none/unreadable/too big. */
    private fun collectContactPhoto(
        context: Context,
        contact: Contact
    ): String {
        val uri = contact.photoUri?.takeIf { it.isNotBlank() } ?: return ""
        // Local photo overrides already ride the complete files; only
        // provider photos need carrying on the contact row itself.
        if (relPathOfAppFile(uri) != null) return ""
        return try {
            val bytes = context.contentResolver
                .openInputStream(Uri.parse(uri))?.use { input ->
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = input.read(chunk)
                        if (read < 0) break
                        total += read
                        if (total > MAX_CONTACT_PHOTO_BYTES) return ""
                        buffer.write(chunk, 0, read)
                    }
                    buffer.toByteArray()
                } ?: return ""
            if (bytes.isEmpty()) {
                ""
            } else {
                java.util.Base64.getEncoder().encodeToString(bytes)
            }
        } catch (t: Throwable) {
            ""
        }
    }

    private const val MAX_CONTACT_PHOTO_BYTES = 2 * 1024 * 1024

    fun Contact.toBackupContact(): BackupContact = BackupContact(
        name = name,
        numbers = numbers.map { it.number }.filter { it.isNotBlank() },
        starred = starred,
        lookupKey = lookupKey,
        emails = emails.map { it.address }.filter { it.isNotBlank() }
    )

    /**
     * Selected-contacts backup (item 8 export): same file format, but
     * only the contacts section plus their groups and tags - no
     * settings, messages or anything else rides along. [groups] is
     * (title, member lookup keys / bare-number keys) already filtered
     * to the selection by the caller; [tags] likewise. The file
     * imports through the selective importer and is also a valid
     * (partial) backup for Backup Manager restore.
     */
    fun exportSelectedContacts(
        contacts: List<BackupContact>,
        groups: List<Pair<String, List<String>>>,
        tags: BackupTags
    ): String {
        val root = JSONObject()
        root.put("format", "lephono-backup")
        root.put("version", FORMAT_VERSION)
        root.put("note", HEADER)
        root.put("exportedAt", System.currentTimeMillis())
        root.put(
            "sections",
            JSONArray(listOf(SECTION_CONTACTS, SECTION_TAGS, "groups"))
        )
        val arr = JSONArray()
        contacts.forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("name", c.name)
                    put("numbers", JSONArray(c.numbers))
                    put("starred", c.starred)
                    if (c.lookupKey.isNotBlank()) put("lookupKey", c.lookupKey)
                    if (c.emails.isNotEmpty()) put("emails", JSONArray(c.emails))
                    putProfileFields(this, c)
                    putContactExtras(this, c)
                }
            )
        }
        root.put("contacts", arr)
        val groupArray = JSONArray()
        groups.forEach { (title, members) ->
            groupArray.put(
                JSONObject().apply {
                    put("title", title)
                    put("members", JSONArray(members))
                }
            )
        }
        root.put("groups", groupArray)
        root.put("tags", tagsToJson(tags))
        root.put("checksum", checksumOf(root))
        return root.toString(2)
    }

    /** All SMS (newest [limit]), oldest first in the file. Empty without READ_SMS. */
    fun collectMessages(context: Context, limit: Int = 10000): List<BackupMessage> {
        val out = ArrayList<BackupMessage>()
        try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(
                    Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE,
                    Telephony.Sms.TYPE, Telephony.Sms.READ
                ),
                null, null, "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    out.add(
                        BackupMessage(
                            address = c.getString(0) ?: "",
                            body = c.getString(1) ?: "",
                            date = c.getLong(2),
                            type = c.getInt(3),
                            read = c.getInt(4) != 0
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            return emptyList()
        }
        return out.reversed()
    }

    // ---- Parse ---------------------------------------------------------------

    fun parse(text: String): Restored {
        return try {
            val root = JSONObject(text)
            if (root.optString("format") != "lephono-backup" ||
                root.optInt("version", 1) > FORMAT_VERSION
            ) {
                // Wrong format, or a newer Lephono's backup: refuse whole
                // rather than half-applying sections we may misread.
                Restored(null, emptyList(), emptyList())
            } else {
                val present = HashSet<String>()
                root.optJSONArray("sections")?.let { arr ->
                    for (i in 0 until arr.length()) present.add(arr.optString(i))
                }
                if (root.has("settings")) present.add(SECTION_SETTINGS)
                if (root.has("contacts")) present.add(SECTION_CONTACTS)
                if (root.has("messages")) present.add(SECTION_MESSAGES)
                if (root.has("blocklist")) present.add(SECTION_BLOCKLIST)
                if (root.has("tags")) present.add(SECTION_TAGS)
                if (root.has("notes")) present.add(SECTION_NOTES)
                if (root.has("sims")) present.add(SECTION_SIMS)
                if (root.has("trees")) present.add(SECTION_TREES)
                if (root.has("appData")) present.add(SECTION_APP_DATA)
                if (root.has("recents")) present.add(SECTION_RECENTS)
                if (root.has("complete")) present.add(SECTION_COMPLETE)
                if (root.has("secrets")) present.add(SECTION_SECRETS)
                if (root.has("messageMeta") || root.has("conversationMeta") ||
                    root.has("messageGroups") || root.has("messageDrafts")
                ) {
                    present.add(SECTION_MESSAGES)
                }

                val settings = root.optJSONObject("settings")?.let { settingsFromJson(it) }

                val styles = ArrayList<ContactStyle>()
                root.optJSONArray("styles")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        styles.add(
                            ContactStyle(
                                lookupKey = o.optString("lookupKey"),
                                colour = o.optInt("colour", 0),
                                ringMode = o.optInt("ringMode", 0),
                                lineSubId = o.optInt("lineSubId", -1),
                                note = o.optString("note", "")
                            )
                        )
                    }
                }
                val groups = ArrayList<Pair<String, List<String>>>()
                val groupExtras = LinkedHashMap<String, BackupGroupExtra>()
                root.optJSONArray("groups")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val members = ArrayList<String>()
                        o.optJSONArray("members")?.let { m ->
                            for (j in 0 until m.length()) members.add(m.optString(j))
                        }
                        val title = o.optString("title")
                        groups.add(title to members)
                        val colour = o.optInt("colour", 0)
                        val image = o.optString("image")
                        if (colour != 0 || image.isNotBlank()) {
                            groupExtras[title] =
                                BackupGroupExtra(colour, image)
                        }
                    }
                }
                val contacts = ArrayList<BackupContact>()
                root.optJSONArray("contacts")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val numbers = ArrayList<String>()
                        o.optJSONArray("numbers")?.let { n ->
                            for (j in 0 until n.length()) {
                                n.optString(j).takeIf { it.isNotBlank() }?.let { numbers.add(it) }
                            }
                        }
                        val emails = ArrayList<String>()
                        o.optJSONArray("emails")?.let { e ->
                            for (j in 0 until e.length()) {
                                e.optString(j).takeIf { it.isNotBlank() }
                                    ?.let { emails.add(it) }
                            }
                        }
                        contacts.add(
                            BackupContact(
                                name = o.optString("name"),
                                numbers = numbers,
                                starred = o.optBoolean("starred", false),
                                lookupKey = o.optString("lookupKey"),
                                emails = emails,
                                jobTitle = o.optString("jobTitle"),
                                company = o.optString("company"),
                                department = o.optString("department"),
                                street = o.optString("street"),
                                city = o.optString("city"),
                                country = o.optString("country"),
                                postalCode = o.optString("postalCode"),
                                address = o.optString("address"),
                                mapLink = o.optString("mapLink"),
                                pinned = o.optBoolean("pinned", false),
                                birthday = o.optString("birthday"),
                                nickname = o.optString("nickname"),
                                note = o.optString("note"),
                                websites = stringSet(
                                    o.optJSONArray("websites")
                                ).toList(),
                                ringtoneUri = o.optString("ringtone"),
                                numberTypes = intList(
                                    o.optJSONArray("numberTypes")
                                ),
                                numberLabels = stringList(
                                    o.optJSONArray("numberLabels")
                                ),
                                emailTypes = intList(
                                    o.optJSONArray("emailTypes")
                                ),
                                emailLabels = stringList(
                                    o.optJSONArray("emailLabels")
                                ),
                                photoBase64 = o.optString("photo")
                            )
                        )
                    }
                }
                val messages = ArrayList<BackupMessage>()
                root.optJSONArray("messages")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        messages.add(
                            BackupMessage(
                                address = o.optString("address"),
                                body = o.optString("body"),
                                date = o.optLong("date", 0L),
                                type = o.optInt("type", Telephony.Sms.MESSAGE_TYPE_INBOX),
                                read = o.optBoolean("read", true)
                            )
                        )
                    }
                }
                val blocklist = ArrayList<String>()
                root.optJSONArray("blocklist")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optString(i).takeIf { it.isNotBlank() }?.let { blocklist.add(it) }
                    }
                }
                Restored(
                    settings, styles, groups, contacts, messages, blocklist,
                    tags = root.optJSONObject("tags")?.let { tagsFromJson(it) }
                        ?: BackupTags(),
                    notes = root.optJSONObject("notes")?.let { notesFromJson(it) }
                        ?: BackupNotes(),
                    sims = root.optJSONObject("sims")?.let { simsFromJson(it) }
                        ?: BackupSims(),
                    messageMeta = root.optJSONObject("messageMeta")
                        ?.let { messageMetaFromJson(it) } ?: BackupMessageMeta(),
                    conversationMeta = root.optJSONObject("conversationMeta")
                        ?.let { conversationMetaFromJson(it) }
                        ?: BackupConversationMeta(),
                    messageGroups = root.optJSONArray("messageGroups")
                        ?.let { messageGroupsFromJson(it) } ?: emptyList(),
                    trees = root.optJSONObject("trees")
                        ?.let { TreeStore.fromJson(it) },
                    treeTextColors = root.optJSONObject("trees")
                        ?.optJSONObject("textColors")
                        ?.let { TreeStore.decodeTextColors(it.toString()) },
                    messageDrafts = messageDraftsFromJson(
                        root.optJSONArray("messageDrafts")
                    ),
                    appData = root.optJSONObject("appData")
                        ?.let { appDataFromJson(it) },
                    recents = recentsFromJson(root.optJSONArray("recents")),
                    themeSettings = root.optJSONObject("themeSettings")
                        ?.let { settingsFromJson(it) },
                    sectionsPresent = present,
                    version = root.optInt("version", 1),
                    exportedAt = root.optLong("exportedAt", 0L),
                    complete = root.optJSONObject("complete")
                        ?.let { BackupCompleteStore.completeFromJson(it) },
                    secrets = root.optJSONObject("secrets")
                        ?.let { BackupCompleteStore.secretsFromJson(it) },
                    groupExtras = groupExtras,
                    checksum = checksumState(text)
                )
            }
        } catch (t: Throwable) {
            Restored(null, emptyList(), emptyList())
        }
    }

    private fun recentsFromJson(arr: JSONArray?): List<BackupCall> {
        val out = ArrayList<BackupCall>()
        arr?.let {
            for (i in 0 until it.length()) {
                val o = it.optJSONObject(i) ?: continue
                val call = BackupCall(
                    number = o.optString("number"),
                    name = o.optString("name"),
                    date = o.optLong("date", 0L),
                    duration = o.optLong("duration", 0L).coerceAtLeast(0L),
                    type = o.optInt("type", CallLog.Calls.INCOMING_TYPE),
                    isNew = o.optBoolean("new", false),
                    phoneAccountId = o.optString("phoneAccountId"),
                    phoneAccountComponent =
                        o.optString("phoneAccountComponent")
                )
                if (call.number.isNotBlank() && call.date > 0) out.add(call)
            }
        }
        return out
    }

    private fun messageDraftsFromJson(
        arr: JSONArray?
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        arr?.let {
            for (i in 0 until it.length()) {
                val o = it.optJSONObject(i) ?: continue
                val key = o.optString("key")
                val text = o.optString("text")
                if (key.isNotBlank() && text.isNotEmpty()) out[key] = text
            }
        }
        return out
    }

    private fun stringList(arr: JSONArray?): List<String> {
        val out = ArrayList<String>()
        arr?.let {
            for (i in 0 until it.length()) out.add(it.optString(i))
        }
        return out
    }

    private fun intList(arr: JSONArray?): List<Int> {
        val out = ArrayList<Int>()
        arr?.let {
            for (i in 0 until it.length()) out.add(it.optInt(i))
        }
        return out
    }

    private fun stringSet(arr: JSONArray?): Set<String> {
        val out = LinkedHashSet<String>()
        arr?.let {
            for (i in 0 until it.length()) {
                it.optString(i).takeIf { v -> v.isNotBlank() }?.let { v ->
                    out.add(v)
                }
            }
        }
        return out
    }

    private fun messageMetaFromJson(o: JSONObject): BackupMessageMeta {
        val muted = LinkedHashSet<Long>()
        o.optJSONArray("mutedThreads")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optLong(i, -1L).takeIf { it > 0 }?.let { muted.add(it) }
            }
        }
        val sims = HashMap<Long, Int>()
        o.optJSONObject("simByMessage")?.let { m ->
            for (k in m.keys()) {
                val id = k.toLongOrNull() ?: continue
                val sub = m.optInt(k, -1)
                if (id > 0 && sub >= 0) sims[id] = sub
            }
        }
        fun optBool(key: String): Boolean? =
            if (o.has(key)) o.optBoolean(key) else null
        return BackupMessageMeta(
            starredKeys = stringSet(o.optJSONArray("starred")),
            pinnedKeys = stringSet(o.optJSONArray("pinned")),
            mutedThreadIds = muted,
            savedTexts = stringSet(o.optJSONArray("savedTexts"))
                .mapNotNull { com.lephono.bisto.core.SavedTextCodec.decode(it) },
            simMap = sims,
            notificationPrivacy = o.optString("notifPrivacy", ""),
            notificationSound = optBool("notifSound"),
            deliveryReports = optBool("deliveryReports"),
            smartRecognition = optBool("smartRecognition"),
            smartDisabledKinds = stringSet(o.optJSONArray("smartDisabledKinds")),
            textSizePercent = o.optInt("textSizePercent", 0),
            saveDrafts = optBool("saveDrafts"),
            partialSelection = optBool("partialSelection"),
            copyIncludesSender = optBool("copyIncludesSender"),
            incomingBubbleColor = o.optInt("incomingBubbleColor", 0)
        )
    }

    private fun conversationMetaFromJson(
        o: JSONObject
    ): BackupConversationMeta {
        val entries = HashMap<Long, ConversationMeta.Meta>()
        o.optJSONObject("entries")?.let { m ->
            for (k in m.keys()) {
                val id = k.toLongOrNull() ?: continue
                val e = m.optJSONObject(k) ?: continue
                if (id > 0) {
                    entries[id] = ConversationMeta.Meta(
                        pinned = e.optBoolean("pinned", false),
                        archived = e.optBoolean("archived", false),
                        colorArgb = e.optInt("color", 0)
                    )
                }
            }
        }
        return BackupConversationMeta(
            entries = entries,
            bubbleShape = o.optString("bubbleShape", ""),
            defaultBubbleColor = o.optInt("defaultBubbleColor", 0)
        )
    }

    private fun messageGroupsFromJson(arr: JSONArray): List<MessageGroup> {
        val out = ArrayList<MessageGroup>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("title").trim()
            if (title.isBlank()) continue
            out.add(
                MessageGroup(
                    id = 0,
                    title = title,
                    addresses = stringSet(o.optJSONArray("addresses")),
                    backgroundColorArgb = o.optInt("backgroundColor", 0),
                    // Relative complete-section path; applySelective
                    // resolves it to the restored file (item 5).
                    backgroundImage = o.optString("backgroundImage")
                )
            )
        }
        return out
    }

    private fun tagFromJson(o: JSONObject): ContactTags.Tag? {
        val id = o.optString("id")
        val name = o.optString("name").trim()
        if (id.isBlank() || name.isBlank()) return null
        return ContactTags.Tag(
            id = id,
            name = name,
            color = o.optInt("color", ContactTags.PALETTE[0]),
            category = o.optString("category", "general"),
            local = o.optBoolean("local", false)
        )
    }

    private fun tagsFromJson(o: JSONObject): BackupTags {
        fun tagList(arr: JSONArray?): List<ContactTags.Tag> {
            val out = ArrayList<ContactTags.Tag>()
            arr?.let {
                for (i in 0 until it.length()) {
                    it.optJSONObject(i)?.let { j -> tagFromJson(j)?.let { tag -> out.add(tag) } }
                }
            }
            return out
        }
        val locals = HashMap<String, List<ContactTags.Tag>>()
        o.optJSONObject("locals")?.let { m ->
            for (k in m.keys()) tagList(m.optJSONArray(k))
                .takeIf { it.isNotEmpty() }?.let { locals[k] = it }
        }
        val assignments = HashMap<String, Set<String>>()
        o.optJSONObject("assignments")?.let { m ->
            for (k in m.keys()) {
                val ids = LinkedHashSet<String>()
                m.optJSONArray(k)?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optString(i).takeIf { it.isNotBlank() }?.let { ids.add(it) }
                    }
                }
                if (ids.isNotEmpty()) assignments[k] = ids
            }
        }
        val fieldTags = HashMap<String, List<ContactTags.FieldTag>>()
        o.optJSONObject("fieldTags")?.let { m ->
            for (k in m.keys()) {
                val fields = ArrayList<ContactTags.FieldTag>()
                m.optJSONArray(k)?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val f = arr.optJSONObject(i) ?: continue
                        val tagId = f.optString("t")
                        val kind = f.optString("k")
                        val value = f.optString("v")
                        if (tagId.isNotBlank() && value.isNotBlank()) {
                            fields.add(ContactTags.FieldTag(tagId, kind, value))
                        }
                    }
                }
                if (fields.isNotEmpty()) fieldTags[k] = fields
            }
        }
        return BackupTags(tagList(o.optJSONArray("global")), locals, assignments, fieldTags)
    }

    private fun notesFromJson(o: JSONObject): BackupNotes {
        val callNotes = HashMap<Long, String>()
        o.optJSONObject("callNotes")?.let { m ->
            for (k in m.keys()) {
                k.toLongOrNull()?.let { id ->
                    m.optString(k).takeIf { it.isNotBlank() }
                        ?.let { callNotes[id] = it }
                }
            }
        }
        return BackupNotes(
            notes = o.optJSONArray("notes")
                ?.let { NotesStore.decode(it.toString()) } ?: emptyList(),
            callNotes = callNotes,
            timedNotes = o.optJSONArray("timedNotes")
                ?.let { CallExtras.decodeNotes(it.toString()) } ?: emptyList(),
            marks = o.optJSONArray("marks")
                ?.let { CallExtras.decodeMarks(it.toString()) } ?: emptyList()
        )
    }

    private fun simsFromJson(o: JSONObject): BackupSims {
        val lines = HashMap<String, Int>()
        o.optJSONObject("contactLines")?.let { m ->
            for (k in m.keys()) {
                val subId = m.optInt(k, -1)
                if (k.isNotBlank() && subId >= 0) lines[k] = subId
            }
        }
        return BackupSims(
            identities = SimIdentitiesCodec.decode(o.optString("identities", "")),
            contactLines = lines
        )
    }

    private fun settingsFromJson(it: JSONObject): Settings {
        fun stringMap(key: String): Map<String, String> {
            val out = HashMap<String, String>()
            it.optJSONObject(key)?.let { o ->
                for (k in o.keys()) out[k] = o.optString(k)
            }
            return out
        }
        fun intMap(key: String): Map<String, Int> {
            val out = HashMap<String, Int>()
            it.optJSONObject(key)?.let { o ->
                for (k in o.keys()) out[k] = o.optInt(k, 0)
            }
            return out
        }
        fun boolMap(key: String): Map<String, Boolean> {
            val out = HashMap<String, Boolean>()
            it.optJSONObject(key)?.let { o ->
                for (k in o.keys()) out[k] = o.optBoolean(k, false)
            }
            return out
        }
        return Settings(
            theme = it.optString("theme", Settings.THEME_DARK),
            accent = it.optInt("accent", 0),
            customAccent = it.optInt("customAccent", 0),
            language = Settings.sanitizedLanguage(
                it.optString("language", Settings.LANG_SYSTEM)
            ),
            density = it.optString("density", "comfortable"),
            arabicDigits = it.optBoolean("arabicDigits", false),
            showGroups = it.optBoolean("showGroups", true),
            favouritesFirst = it.optBoolean("favouritesFirst", true),
            keepAwake = it.optBoolean("keepAwake", true),
            tabThemes = stringMap("tabThemes"),
            speedDial = stringMap("speedDial"),
            flashOnIncoming = it.optBoolean("flashOnIncoming", false),
            flipToSilence = it.optBoolean("flipToSilence", false),
            shakeToAnswer = it.optBoolean("shakeToAnswer", false),
            missedCallReminder = it.optBoolean("missedCallReminder", false),
            missedReminderMinutes = it.optInt("missedReminderMinutes", 15),
            groupRecents = it.optBoolean("groupRecents", true),
            customThemeBackground = it.optInt("customThemeBackground", 0),
            customThemeSurface = it.optInt("customThemeSurface", 0),
            customThemeText = it.optInt("customThemeText", 0),
            customThemeShadow = it.optInt("customThemeShadow", 0),
            fontScale = ThemeEngine.clampFontScale(
                it.optDouble("fontScale", 1.0).toFloat()
            ),
            fontStyle = ThemeEngine.sanitizedFontStyle(it.optString("fontStyle", null)),
            sectionThemes = ThemeEngine.decodeSectionThemes(
                it.optString("sectionThemes", null)
            ),
            iconStyle = Settings.sanitizedIconStyle(it.optString("iconStyle", null)),
            tabIcons = stringMap("tabIcons")
                .filterKeys { it in Settings.TABS }
                .filterValues { it in Settings.ICON_CHOICES },
            iconFillColor = it.optInt("iconFillColor", 0),
            iconStateMode = com.lephono.bisto.core.IconSystem
                .sanitizedStateMode(it.optString("iconStateMode", null)),
            simLabels = stringMap("simLabels"),
            simColors = intMap("simColors"),
            defaultSimSubId = it.optInt("defaultSimSubId", -1),
            defaultSmsSimSubId = it.optInt("defaultSmsSimSubId", -1),
            featureToggles = boolMap("featureToggles"),
            appLockEnabled = it.optBoolean("appLockEnabled", false),
            appLockContacts = it.optBoolean("appLockContacts", true),
            appLockMessages = it.optBoolean("appLockMessages", true),
            appLockVault = it.optBoolean("appLockVault", true),
            hideContacts = it.optBoolean("hideContacts", false),
            postCallBar = it.optBoolean("postCallBar", true),
            postCallDismissSec = it.optInt("postCallDismissSec", 12)
                .coerceIn(0, 60),
            postCallSkipShort = it.optBoolean("postCallSkipShort", true),
            postCallSkipBlocked = it.optBoolean("postCallSkipBlocked", true),
            reconnectPrompt = it.optBoolean("reconnectPrompt", true),
            reconnectCountdownSec = it.optInt("reconnectCountdownSec", 10)
                .coerceIn(0, 60),
            showSpeedDialStrip = it.optBoolean("showSpeedDialStrip", true),
            showDialpadEditToolbar = it.optBoolean("showDialpadEditToolbar", true)
        )
    }

    // ---- Selective restore ----------------------------------------------------

    /**
     * Apply only the ticked sections. Settings (incl. styles/groups) go
     * through [applySettings] so AppModel's StateFlow repaints; contacts are
     * de-duplicated by normalised number; messages are inserted into the SMS
     * provider, which Android only allows the default SMS app to write —
     * failures are counted, not hidden. Call off the main thread.
     */
    /**
     * Apply a selective restore. [currentSettings] lets the Themes
     * and App settings sections merge their half of Settings without
     * overwriting the other half (item 6); without it, a settings
     * restore applies the file's Settings whole (legacy behaviour)
     * and a themes-only restore cannot merge, so it is skipped
     * rather than resetting every other setting to defaults.
     */
    fun applySelective(
        context: Context,
        restored: Restored,
        selection: RestoreSelection,
        applySettings: (Settings) -> Unit,
        currentSettings: Settings? = null,
        /**
         * Item 5/37: apply the secrets section (vault + PIN). Pass
         * true ONLY when the backup was decrypted with its password
         * ([Restored.fromEncrypted]) or the owner explicitly chose a
         * warned plaintext restore. Otherwise secrets present in the
         * file are counted in [Applied.secretsSkipped], never applied
         * silently.
         */
        allowSecrets: Boolean = false
    ): Applied {
        var contactsAdded = 0
        var contactsSkipped = 0
        var messagesAdded = 0
        var messagesFailed = 0
        var settingsApplied = false
        var blocklistAdded = 0
        var tagsAdded = 0
        var notesAdded = 0
        var simsApplied = 0
        var messageMetaApplied = 0
        var treesApplied = 0
        var draftsApplied = 0
        var appDataApplied = 0
        var recentsAdded = 0
        var recentsSkipped = 0
        var recentsFailed = 0
        val simsUnmatched = ArrayList<String>()
        var filesRestored = 0
        var filesSkipped = 0
        var rawStoresApplied = 0
        var secretsRestored = 0
        var secretsSkipped = 0
        val db = Db(context.applicationContext)

        // Item 5 complete payload first: files land before anything
        // references them (group/call-screen/message-group pictures,
        // photo overrides, recordings), raw prefs/Db rows land before
        // the structured merges below, which then win where both
        // model the same store. Keys only the raw layer knows
        // (future stores) survive untouched.
        val anySectionPicked = selection.contacts || selection.messages ||
            selection.settings || selection.blocklist || selection.tags ||
            selection.notes || selection.sims || selection.trees ||
            selection.appData || selection.recents || selection.themes ||
            selection.stylesGroups
        restored.complete?.takeIf {
            selection.completeKinds != null || anySectionPicked
        }?.let { complete ->
            try {
                val counts = BackupCompleteStore.apply(
                    context, complete, selection.completeKinds
                )
                filesRestored = counts.filesRestored
                filesSkipped = counts.filesSkipped
                rawStoresApplied = counts.rawPrefsApplied +
                    counts.rawDbRowsApplied + counts.providersApplied
            } catch (t: Throwable) {
            }
        }

        // Settings halves (item 6): App settings takes the non-theme
        // fields, Themes the theme fields; both together recombine
        // into the file's full Settings. One applySettings call.
        run {
            val themeSource = restored.themeSettings ?: restored.settings
            val wantSettings = selection.settings && restored.settings != null
            val wantThemes = selection.themes && themeSource != null &&
                (restored.themeSettings != null || !selection.settings ||
                    restored.settings != null)
            if (wantSettings || wantThemes) {
                val merged: Settings? = when {
                    currentSettings != null -> {
                        var out = currentSettings
                        if (wantSettings) {
                            out = withNonThemeFields(out, restored.settings!!)
                        }
                        if (wantThemes) {
                            out = withThemeFields(out, themeSource!!)
                        }
                        out
                    }
                    wantSettings -> restored.settings
                    else -> null // themes-only, nothing to merge onto
                }
                if (merged != null) {
                    applySettings(merged)
                    settingsApplied = true
                }
            }
        }
        if (selection.stylesGroups) {
            try {
                val stylesRepo = StylesRepo(db)
                restored.styles.forEach { stylesRepo.put(it) }
                val groupsRepo = GroupsRepo(db)
                // Merge, never skip-and-lose: a group whose title
                // already exists gains the backup's members (union;
                // nobody is removed, nothing overwritten).
                val byTitle = groupsRepo.all()
                    .associateBy { it.title.lowercase() }.toMutableMap()
                for ((title, members) in restored.groups) {
                    if (title.isBlank()) continue
                    val existing = byTitle[title.lowercase()]
                    val id = existing?.id ?: groupsRepo.add(title).also {
                        if (it > 0) {
                            byTitle[title.lowercase()] =
                                Group(it, title, system = false, count = 0)
                        }
                    }
                    if (id > 0) {
                        members.forEach { m ->
                            groupsRepo.setMember(id, m, true)
                        }
                    }
                }
                // Item 5: group colour + picture (file already landed
                // with the complete payload above).
                for ((title, extra) in restored.groupExtras) {
                    val group = byTitle[title.lowercase()] ?: continue
                    if (extra.colour != 0) {
                        try {
                            val values = ContentValues()
                                .apply { put("colour", extra.colour) }
                            db.writableDatabase.update(
                                "grp", values, "id = ?",
                                arrayOf(group.id.toString())
                            )
                        } catch (t: Throwable) {
                        }
                    }
                    if (extra.imageRelPath.isNotBlank()) {
                        val file = java.io.File(
                            context.applicationContext.filesDir,
                            extra.imageRelPath
                        )
                        if (file.isFile) {
                            groupsRepo.setImage(
                                group.id, "file://" + file.absolutePath
                            )
                        }
                    }
                }
            } catch (t: Throwable) {
            }
        }

        if (selection.contacts && restored.contacts.isNotEmpty()) {
            // Same duplicate rules as every import route (item 8):
            // any shared normalised number or email, or a name-only
            // match. The old "skip only when ALL numbers exist" rule
            // created a near-duplicate whenever a backup contact had
            // one new number beside a known one.
            val existingRefs = try {
                ContactsRepo(context).load().contacts.map { c ->
                    com.lephono.bisto.core.ContactTransfer.ExistingRef(
                        c.lookupKey, c.name,
                        c.numbers.map { it.number },
                        c.emails.map { it.address }
                    )
                }
            } catch (t: Throwable) {
                emptyList()
            }
            val candidates = restored.contacts.mapIndexed { index, c ->
                com.lephono.bisto.core.ContactTransfer.Candidate(
                    index = index, name = c.name, numbers = c.numbers,
                    emails = c.emails, sourceKey = c.lookupKey
                )
            }
            val classified = com.lephono.bisto.core.ContactTransfer
                .classify(candidates, existingRefs)
            for ((index, contact) in restored.contacts.withIndex()) {
                if (contact.name.isBlank() && contact.numbers.isEmpty() &&
                    contact.emails.isEmpty()
                ) {
                    contactsSkipped++
                    continue
                }
                if (classified.getOrNull(index)?.classification !=
                    com.lephono.bisto.core.ContactTransfer
                        .DuplicateClass.NEW
                ) {
                    // Duplicate of an existing contact or of an earlier
                    // contact in this same file: skipped, never
                    // overwritten and never duplicated silently.
                    contactsSkipped++
                    continue
                }
                val parts = contact.name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                val created = ContactsWriter.addFull(
                    context,
                    ContactsWriter.NewContact(
                        givenName = parts.firstOrNull() ?: contact.name.trim(),
                        familyName = parts.drop(1).joinToString(" "),
                        nickname = contact.nickname,
                        phones = contact.numbers.mapIndexed { i, number ->
                            ContactsWriter.PhoneEntry(
                                number,
                                contact.numberTypes.getOrElse(i) {
                                    android.provider.ContactsContract
                                        .CommonDataKinds.Phone.TYPE_MOBILE
                                },
                                contact.numberLabels.getOrElse(i) { "" }
                            )
                        },
                        emails = contact.emails.mapIndexed { i, address ->
                            ContactsWriter.EmailEntry(
                                address,
                                contact.emailTypes.getOrElse(i) {
                                    android.provider.ContactsContract
                                        .CommonDataKinds.Email.TYPE_HOME
                                },
                                contact.emailLabels.getOrElse(i) { "" }
                            )
                        },
                        photoJpeg = contact.photoBase64
                            .takeIf { it.isNotBlank() }
                            ?.let {
                                try {
                                    java.util.Base64.getDecoder().decode(it)
                                } catch (t: Throwable) {
                                    null
                                }
                            },
                        note = contact.note,
                        birthday = contact.birthday,
                        websites = contact.websites,
                        company = contact.company,
                        jobTitle = contact.jobTitle,
                        department = contact.department,
                        address = contact.address,
                        street = contact.street,
                        city = contact.city,
                        country = contact.country,
                        postalCode = contact.postalCode,
                        starred = contact.starred
                    )
                )
                if (created != null) {
                    contactsAdded++
                    // Pin + map link are Lephono-local and keyed by
                    // lookup key: land them on the NEW contact's key,
                    // not the exporting device's (item 2.1/6). A
                    // duplicate-skipped contact keeps its current
                    // pin/link untouched, like its other fields.
                    val newKey = created.lookupKey
                    if (contact.ringtoneUri.isNotBlank() &&
                        created.contactId != null
                    ) {
                        try {
                            ContactsWriter.setCustomRingtone(
                                context, created.contactId,
                                contact.ringtoneUri
                            )
                        } catch (t: Throwable) {
                        }
                    }
                    if (newKey != null &&
                        (contact.pinned || contact.mapLink.isNotBlank())
                    ) {
                        try {
                            ContactMeta.update(context, newKey) { meta ->
                                meta.copy(
                                    pinned = meta.pinned || contact.pinned,
                                    mapLink = meta.mapLink.ifBlank {
                                        contact.mapLink
                                    },
                                    contactName = meta.contactName
                                        .ifBlank { contact.name }
                                )
                            }
                        } catch (t: Throwable) {
                        }
                    }
                } else {
                    contactsSkipped++
                }
            }
        }

        if (selection.messages && restored.messages.isNotEmpty()) {
            for (m in restored.messages) {
                if (m.address.isBlank() && m.body.isBlank()) {
                    messagesFailed++
                    continue
                }
                try {
                    val values = ContentValues().apply {
                        put(Telephony.Sms.ADDRESS, m.address)
                        put(Telephony.Sms.BODY, m.body)
                        put(Telephony.Sms.DATE, if (m.date > 0) m.date else System.currentTimeMillis())
                        put(Telephony.Sms.TYPE, m.type)
                        put(Telephony.Sms.READ, if (m.read) 1 else 0)
                    }
                    val uri = context.contentResolver.insert(Telephony.Sms.CONTENT_URI, values)
                    if (uri != null) messagesAdded++ else messagesFailed++
                } catch (t: Throwable) {
                    // Not the default SMS app: provider refuses the write.
                    messagesFailed++
                }
            }
        }

        if (selection.messages &&
            (!restored.messageMeta.isEmpty ||
                !restored.conversationMeta.isEmpty ||
                restored.messageGroups.isNotEmpty())
        ) {
            try {
                val meta = restored.messageMeta
                MessageMetaStore.restoreStarredKeys(context, meta.starredKeys)
                MessageMetaStore.restorePinnedKeys(context, meta.pinnedKeys)
                MessageMetaStore.restoreMutedThreadIds(
                    context, meta.mutedThreadIds
                )
                MessageMetaStore.restoreSavedTexts(context, meta.savedTexts)
                MessageMetaStore.restoreSimMap(context, meta.simMap)
                if (meta.notificationPrivacy.isNotEmpty()) {
                    MessageMetaStore.setNotificationPrivacy(
                        context,
                        NotificationPrivacy.fromName(meta.notificationPrivacy)
                    )
                }
                meta.notificationSound?.let {
                    MessageMetaStore.setNotificationSound(context, it)
                }
                meta.deliveryReports?.let {
                    MessageMetaStore.setDeliveryReports(context, it)
                }
                meta.smartRecognition?.let {
                    MessageMetaStore.setSmartRecognition(context, it)
                }
                meta.smartDisabledKinds.forEach { name ->
                    SmartKind.entries.firstOrNull { it.name == name }?.let {
                        MessageMetaStore.setSmartKindEnabled(context, it, false)
                    }
                }
                if (meta.textSizePercent > 0) {
                    MessageMetaStore.setMessageTextSizePercent(
                        context, meta.textSizePercent
                    )
                }
                meta.saveDrafts?.let {
                    MessageMetaStore.setSaveDrafts(context, it)
                }
                meta.partialSelection?.let {
                    MessageMetaStore.setPartialSelection(context, it)
                }
                meta.copyIncludesSender?.let {
                    MessageMetaStore.setCopyIncludesSender(context, it)
                }
                if (meta.incomingBubbleColor != 0) {
                    MessageMetaStore.setIncomingBubbleColor(
                        context, meta.incomingBubbleColor
                    )
                }
                messageMetaApplied += meta.count

                val conv = restored.conversationMeta
                for ((threadId, entry) in conv.entries) {
                    if (entry.pinned) {
                        ConversationMeta.setPinned(context, threadId, true)
                    }
                    if (entry.archived) {
                        ConversationMeta.setArchived(context, threadId, true)
                    }
                    if (entry.colorArgb != 0) {
                        ConversationMeta.setColor(
                            context, threadId, entry.colorArgb
                        )
                    }
                    messageMetaApplied++
                }
                ConversationMeta.BubbleShape.entries
                    .firstOrNull { it.name == conv.bubbleShape }?.let {
                        ConversationMeta.setBubbleShape(context, it)
                    }
                if (conv.defaultBubbleColor != 0) {
                    ConversationMeta.setDefaultBubbleColor(
                        context, conv.defaultBubbleColor
                    )
                }

                // Restored groups exist: never re-seed from contact groups.
                MessageGroups.markSeeded(context)
                val existingTitles = MessageGroups.all(context)
                    .map { it.title.lowercase() }.toSet()
                for (group in restored.messageGroups) {
                    if (group.title.lowercase() in existingTitles) continue
                    // Item 5: resolve the relative background path to
                    // the file the complete payload restored.
                    val resolved = if (
                        group.backgroundImage.isNotBlank() &&
                        !group.backgroundImage.startsWith("file://")
                    ) {
                        val file = java.io.File(
                            context.applicationContext.filesDir,
                            group.backgroundImage
                        )
                        if (file.isFile) {
                            group.copy(
                                backgroundImage =
                                    "file://" + file.absolutePath
                            )
                        } else {
                            group.copy(backgroundImage = "")
                        }
                    } else {
                        group
                    }
                    if (MessageGroups.saveGroup(context, resolved) != null) {
                        messageMetaApplied++
                    }
                }
            } catch (t: Throwable) {
            }
        }

        if (selection.blocklist && restored.blocklist.isNotEmpty()) {
            try {
                val repo = BlocklistRepo(db)
                val before = repo.all()
                restored.blocklist.forEach { repo.add(it) }
                blocklistAdded = (repo.all() - before).size
            } catch (t: Throwable) {
            }
        }

        if (selection.tags && !restored.tags.isEmpty) {
            try {
                tagsAdded = ContactTags.importAll(
                    context, restored.tags.global, restored.tags.locals,
                    restored.tags.assignments, restored.tags.fieldTags
                )
            } catch (t: Throwable) {
            }
        }

        if (selection.notes && !restored.notes.isEmpty) {
            try {
                val existing = NotesStore.all(context).associateBy { it.id }
                for (note in restored.notes.notes) {
                    val current = existing[note.id]
                    // Merge: new notes land; a newer edit wins over an older copy.
                    if (current == null || note.updatedAt > current.updatedAt) {
                        NotesStore.upsert(context, note)
                        notesAdded++
                    }
                }
                val existingCallNotes = CallNotes.all(context)
                for ((callId, text) in restored.notes.callNotes) {
                    if (existingCallNotes[callId] != text) {
                        CallNotes.setNote(context, callId, text)
                        notesAdded++
                    }
                }
                notesAdded += CallExtras.importTimedNotes(
                    context, restored.notes.timedNotes
                )
                notesAdded += CallExtras.importMarks(context, restored.notes.marks)
            } catch (t: Throwable) {
            }
        }

        if (selection.sims && !restored.sims.isEmpty) {
            try {
                val lines = try {
                    Lines.list(context)
                } catch (t: Throwable) {
                    emptyList()
                }
                var defaultKey: String? = null
                for (identity in restored.sims.identities) {
                    // Match an inserted SIM: ICCID hash, then subId, then
                    // carrier+manual number (SimIdentitiesCodec.find order).
                    val line = lines.firstOrNull { candidate ->
                        SimIdentitiesCodec.find(
                            listOf(identity), candidate.subId,
                            candidate.iccidHash, candidate.carrier, candidate.number
                        ) != null
                    }
                    // Batch D item 11: a manual number (or badge label)
                    // already on this device is never blanked by a
                    // restore whose copy lacks it.
                    val existingIdentity = SimIdentities.all(context)
                        .firstOrNull { it.key == identity.key }
                        ?: line?.let { SimIdentities.forLine(context, it) }
                    val merged = SimManualNumber.mergeRestored(
                        existingIdentity, identity
                    )
                    val toStore = if (line != null) {
                        merged.copy(
                            subId = line.subId,
                            iccidHash = line.iccidHash.ifBlank { identity.iccidHash },
                            carrier = line.carrier.ifBlank { identity.carrier },
                            slotHistory = if (
                                line.slot >= 0 &&
                                merged.slotHistory.lastOrNull() != line.slot
                            ) {
                                merged.slotHistory + line.slot
                            } else {
                                merged.slotHistory
                            }
                        )
                    } else {
                        // No matching SIM inserted: keep the identity so it
                        // reattaches when that SIM returns, and report it.
                        simsUnmatched.add(
                            identity.displayName.ifBlank {
                                identity.carrier.ifBlank { identity.key }
                            }
                        )
                        merged
                    }
                    SimIdentities.put(context, toStore)
                    if (identity.isDefault) defaultKey = toStore.key
                    simsApplied++
                }
                if (defaultKey != null) SimIdentities.setDefault(context, defaultKey)
                // Per-contact line prefs: merge into styles, other fields kept.
                if (restored.sims.contactLines.isNotEmpty()) {
                    val stylesRepo = StylesRepo(db)
                    val current = stylesRepo.all()
                    for ((lookupKey, subId) in restored.sims.contactLines) {
                        val style = current[lookupKey]
                        stylesRepo.put(
                            style?.copy(lineSubId = subId)
                                ?: ContactStyle(lookupKey, 0, 0, subId, "")
                        )
                    }
                }
            } catch (t: Throwable) {
            }
        }

        if (selection.messages && restored.messageDrafts.isNotEmpty()) {
            try {
                draftsApplied = MessageDrafts.restoreAll(
                    context, restored.messageDrafts
                )
            } catch (t: Throwable) {
            }
        }

        if (selection.trees && restored.hasTreeData) {
            try {
                restored.trees?.let { restoredTrees ->
                    // No isNotEmpty gate: a workspace whose trees were
                    // all deleted still carries its Relationship
                    // Manager definitions (incl. limited-repeat caps),
                    // and merge keeps this device's trees either way.
                    val current = TreeStore.load(
                        context,
                        context.getString(R.string.family_tree_title)
                    )
                    val merged = TreeBuilder.merge(current, restoredTrees)
                    TreeStore.save(context, merged)
                    treesApplied = restoredTrees.trees.size
                }
                // Absent in pre-item-4 files: colours stay untouched.
                restored.treeTextColors?.let {
                    TreeStore.saveTextColors(context, it)
                    treesApplied++
                }
            } catch (t: Throwable) {
            }
        }

        if (selection.appData && restored.appData != null) {
            val data = restored.appData
            try {
                data.savedThemes?.let { themes ->
                    val existing = SavedThemes.all(context)
                        .associateBy { it.id }
                    for (theme in themes) {
                        val current = existing[theme.id]
                        if (current == null ||
                            theme.updatedAt >= current.updatedAt
                        ) {
                            SavedThemes.upsert(context, theme)
                            appDataApplied++
                        }
                    }
                }
                data.screening?.let {
                    ScreeningPrefs.save(context, it)
                    appDataApplied++
                }
                data.screeningLog?.let {
                    appDataApplied += ScreeningPrefs.restoreLog(context, it)
                }
                data.callScreen?.let { config ->
                    // Item 5: the backup's background file landed with
                    // the complete payload; resolve its relative path.
                    // Older files carry none: keep this device's image
                    // rather than clearing it.
                    val current = CallScreenPrefs.load(context)
                    val restoredBg = config.generalBackgroundPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { rel ->
                            if (rel.startsWith("/")) {
                                rel.takeIf { java.io.File(it).isFile }
                            } else {
                                java.io.File(
                                    context.applicationContext.filesDir, rel
                                ).takeIf { it.isFile }?.absolutePath
                            }
                        }
                    CallScreenPrefs.save(
                        context,
                        config.copy(
                            generalBackgroundPath = restoredBg
                                ?: current.generalBackgroundPath
                        )
                    )
                    appDataApplied++
                }
                data.hiddenGroups?.let {
                    appDataApplied += GroupPrefs.restoreHiddenKeys(context, it)
                }
                data.contactMeta?.let { metas ->
                    for ((key, meta) in metas) {
                        val current = ContactMeta.load(context, key)
                        val merged = ContactMeta.Meta(
                            hidden = current.hidden || meta.hidden,
                            customFields = (current.customFields +
                                meta.customFields).distinct(),
                            relations = (current.relations + meta.relations)
                                .distinctBy {
                                    Triple(it.lookupKey, it.kind, it.pairId)
                                },
                            reminders = (current.reminders + meta.reminders)
                                .distinctBy { it.id },
                            ringtoneUri = meta.ringtoneUri
                                ?: current.ringtoneUri,
                            ringtoneTitle = meta.ringtoneTitle
                                ?: current.ringtoneTitle,
                            contactName = meta.contactName.ifBlank {
                                current.contactName
                            },
                            localBirthday = meta.localBirthday
                                ?: current.localBirthday,
                            pinned = current.pinned || meta.pinned,
                            mapLink = meta.mapLink.ifBlank {
                                current.mapLink
                            },
                            editHistory = com.lephono.bisto.core
                                .ContactTimeline.appendRecords(
                                    current.editHistory, meta.editHistory
                                ),
                            customDates = com.lephono.bisto.core
                                .CustomDates.union(
                                    current.customDates, meta.customDates
                                )
                        )
                        if (merged != current) {
                            ContactMeta.save(context, key, merged)
                            appDataApplied++
                        }
                    }
                    // Re-arm contact/birthday reminder alarms.
                    try {
                        ContactReminders.rescheduleAll(context)
                    } catch (t: Throwable) {
                    }
                }
                data.contactsSortMode?.let {
                    ContactMeta.setSortMode(context, it)
                    appDataApplied++
                }
                data.activityLog?.let {
                    appDataApplied += ActivityLogStore.restoreAll(context, it)
                }
                data.ussdHistory?.let {
                    appDataApplied += UssdHistoryStore.restoreAll(context, it)
                }
                data.callReminders?.let { reminders ->
                    val added = RecentActivityLog.restoreReminders(
                        context, reminders
                    )
                    // Re-arm future call-back alarms under their codes.
                    val now = System.currentTimeMillis()
                    for (entry in added) {
                        if (entry.triggerAt > now &&
                            entry.requestCode != 0
                        ) {
                            CallReminders.schedule(
                                context, entry.number, entry.title,
                                entry.body, entry.triggerAt,
                                entry.requestCode
                            )
                        }
                    }
                    appDataApplied += added.size
                }
                data.legacyFamilyTree?.let { legacy ->
                    if (legacy.members.isNotEmpty() &&
                        FamilyTreeStore.load(context).members.isEmpty()
                    ) {
                        FamilyTreeStore.save(context, legacy)
                        appDataApplied += legacy.members.size
                    }
                }
                data.hiddenPhotoKeys?.let { keys ->
                    for (key in keys) {
                        ContactPhotoOverrides.hide(context, key)
                        appDataApplied++
                    }
                }
                data.extraPrefs?.let { extra ->
                    val prefs = Prefs(context)
                    IncomingCallStyle.entries
                        .firstOrNull { it.name == extra.incomingStyle }
                        ?.let { prefs.setIncomingStyle(it) }
                    NotificationMode.fromName(extra.notificationMode)
                        ?.let { prefs.setNotificationMode(it) }
                    prefs.setDialpadSimSubId(
                        extra.dialpadSimSubId.takeIf { it >= 0 }
                    )
                    prefs.setScheduledBackupEnabled(
                        extra.scheduledBackupEnabled
                    )
                    prefs.setScheduledBackupIntervalDays(
                        extra.scheduledBackupIntervalDays
                    )
                    ConversationMeta.setAndroidBubblesEnabled(
                        context, extra.androidBubbles
                    )
                    try {
                        ScheduledBackup.schedule(context)
                    } catch (t: Throwable) {
                    }
                    appDataApplied++
                }
                // 1.9.28 themes-section stores.
                data.autoTheme?.let {
                    if (AutoThemeStore.importString(context, it)) {
                        appDataApplied++
                    }
                }
                data.customFonts?.let { fonts ->
                    appDataApplied +=
                        CustomFontStore.importFromBackup(context, fonts)
                }
                data.appIcon?.let {
                    if (com.lephono.bisto.platform.AppIconSwitcher
                            .importValue(context, it)
                    ) {
                        appDataApplied++
                    }
                }
                data.noteFolders?.let {
                    appDataApplied += NoteFoldersStore.importJson(context, it)
                }
                data.noteTemplates?.let {
                    appDataApplied +=
                        NoteTemplatesStore.importJson(context, it)
                }
                // Scheduled SMS / activity report LAST: importing them
                // re-arms alarms and immediately sends overdue messages
                // / generates due reports.
                data.scheduledSms?.let {
                    appDataApplied += ScheduledSmsStore.importJson(context, it)
                }
                data.activityReport?.let {
                    appDataApplied +=
                        ActivityReportStore.importJson(context, it)
                }
            } catch (t: Throwable) {
            }
        }

        if (selection.recents && restored.recents.isNotEmpty()) {
            // Call history into the system log. Rows already present
            // (same normalised number/date/duration/type) are skipped
            // so re-importing never duplicates; a provider refusal
            // (WRITE_CALL_LOG missing / not the default dialer) is
            // counted as failed, never as success.
            val existing = try {
                collectRecents(context).map { it.dedupeKey }.toMutableSet()
            } catch (t: Throwable) {
                mutableSetOf()
            }
            for (call in restored.recents) {
                if (!existing.add(call.dedupeKey)) {
                    recentsSkipped++
                    continue
                }
                try {
                    val values = ContentValues().apply {
                        put(CallLog.Calls.NUMBER, call.number)
                        if (call.name.isNotBlank()) {
                            put(CallLog.Calls.CACHED_NAME, call.name)
                        }
                        put(CallLog.Calls.DATE, call.date)
                        put(CallLog.Calls.DURATION, call.duration)
                        put(CallLog.Calls.TYPE, call.type)
                        put(CallLog.Calls.NEW, if (call.isNew) 1 else 0)
                        if (call.phoneAccountId.isNotBlank()) {
                            put(
                                CallLog.Calls.PHONE_ACCOUNT_ID,
                                call.phoneAccountId
                            )
                        }
                        if (call.phoneAccountComponent.isNotBlank()) {
                            put(
                                CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME,
                                call.phoneAccountComponent
                            )
                        }
                    }
                    val uri = context.contentResolver.insert(
                        CallLog.Calls.CONTENT_URI, values
                    )
                    if (uri != null) recentsAdded++ else recentsFailed++
                } catch (t: Throwable) {
                    recentsFailed++
                }
            }
        }

        // Item 6: whichever of notes/appData was restored, make the
        // temporary reminder notes match the reminders now on device —
        // rebuild a mirror from a restored reminder's note text, drop
        // a restored temp note whose reminder was not restored.
        // Normal notes are never touched by this.
        if ((selection.notes && !restored.notes.isEmpty) ||
            (selection.appData && restored.appData?.contactMeta != null)
        ) {
            try {
                ContactReminders.reconcileTempNotes(context)
            } catch (t: Throwable) {
            }
        }

        // Item 5/37 secrets last, and only when allowed (decrypted
        // backup or explicit warned-plaintext choice by the caller).
        restored.secrets?.let { secrets ->
            if (!secrets.isEmpty) {
                if (allowSecrets) {
                    secretsRestored = try {
                        BackupCompleteStore.applySecrets(context, secrets)
                    } catch (t: Throwable) {
                        0
                    }
                } else {
                    secretsSkipped = secrets.count
                }
            }
        }

        return Applied(
            contactsAdded = contactsAdded,
            contactsSkipped = contactsSkipped,
            messagesAdded = messagesAdded,
            messagesFailed = messagesFailed,
            settingsApplied = settingsApplied,
            blocklistAdded = blocklistAdded,
            tagsAdded = tagsAdded,
            notesAdded = notesAdded,
            simsApplied = simsApplied,
            messageMetaApplied = messageMetaApplied,
            treesApplied = treesApplied,
            draftsApplied = draftsApplied,
            appDataApplied = appDataApplied,
            recentsAdded = recentsAdded,
            recentsSkipped = recentsSkipped,
            recentsFailed = recentsFailed,
            simsUnmatched = simsUnmatched,
            filesRestored = filesRestored,
            filesSkipped = filesSkipped,
            rawStoresApplied = rawStoresApplied,
            secretsRestored = secretsRestored,
            secretsSkipped = secretsSkipped
        )
    }
}

/**
 * Scheduled backup (1.8): AlarmManager (inexact, no exact-alarm permission)
 * writes a full backup into the owner-picked SAF folder; the persistable
 * URI permission is what lets the alarm write there later. A failure posts a
 * reminder notification and is recorded for the Backup Manager UI.
 * Receivers are declared in the manifest (exported=false, plus a boot
 * receiver that re-arms the alarm).
 */
object ScheduledBackup {

    const val ACTION = "com.lephono.bisto.SCHEDULED_BACKUP"
    const val CHANNEL_ID = "lephono_backup"
    private const val REQUEST_CODE = 1808
    private const val NOTIFICATION_ID = 1808

    // Item 38 rotation: how many scheduled backups to keep in the
    // picked folder. Own prefs file (registered in
    // BackupSectionRegistry, so the choice itself is backed up).
    private const val ROTATION_PREFS = "lephono_backup_rotation"
    private const val KEY_KEEP = "keep_count"

    fun keepCount(context: Context): Int = BackupRotation.clampKeep(
        context.applicationContext
            .getSharedPreferences(ROTATION_PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_KEEP, BackupRotation.DEFAULT_KEEP)
    )

    fun setKeepCount(context: Context, keep: Int) {
        context.applicationContext
            .getSharedPreferences(ROTATION_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_KEEP, BackupRotation.clampKeep(keep))
            .apply()
    }

    /** (Re)arm or cancel the alarm from current prefs. */
    fun schedule(context: Context) {
        val prefs = Prefs(context)
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = pendingIntent(context)
        // Local only (item 1.3): the alarm serves the picked SAF
        // folder; with no folder/enabled switch it is cancelled.
        val safWanted = prefs.scheduledBackupEnabled() &&
            prefs.backupFolderUri() != null
        if (!safWanted) {
            try {
                alarms.cancel(pending)
            } catch (t: Throwable) {
            }
            return
        }
        val intervalMs = prefs.scheduledBackupIntervalDays() * 24L * 60L * 60L * 1000L
        val lastOk = prefs.lastBackupSuccessAt()
        val next = if (lastOk > 0) {
            maxOf(System.currentTimeMillis() + 60_000L, lastOk + intervalMs)
        } else {
            System.currentTimeMillis() + intervalMs
        }
        try {
            // Inexact on purpose: a daily/weekly backup needs no exact alarm.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
        } catch (t: Throwable) {
        }
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ScheduledBackupReceiver::class.java).apply {
            action = ACTION
        }
        return PendingIntent.getBroadcast(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Run one backup now. Returns null on success, an error message on
     * failure (also recorded + notified). Call off the main thread.
     */
    fun runNow(context: Context, notifyOnFailure: Boolean = true): String? {
        val prefs = Prefs(context)
        val folderUri = prefs.backupFolderUri()
        if (folderUri == null) {
            return fail(context, prefs, "no folder chosen", notifyOnFailure)
        }
        return try {
            val settings = prefs.load()
            // Scheduled backups are never encrypted and never carry
            // secrets: no password is available to an alarm, and a
            // stored password would defeat the encryption (item 37).
            val text = Backup.collectFull(context, settings)
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                .format(Date())
            val fileName = "lephono-backup-$stamp.json"
            val treeUri = Uri.parse(folderUri)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val fileUri = DocumentsContract.createDocument(
                context.contentResolver, parentUri, "application/json", fileName
            ) ?: return fail(context, prefs, "could not create file in folder", notifyOnFailure)
            context.contentResolver.openOutputStream(fileUri)?.use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
            } ?: return fail(context, prefs, "could not open backup file", notifyOnFailure)
            // Item 38: test-read what was actually written and verify
            // its checksum before calling it a backup. A file that
            // does not verify is deleted and reported as a failure,
            // never left behind looking trustworthy.
            val readBack = context.contentResolver
                .openInputStream(fileUri)?.use { input ->
                    String(input.readBytes(), Charsets.UTF_8)
                }
            val verification = readBack?.let { Backup.verify(it) }
            if (verification == null || !verification.ok) {
                try {
                    DocumentsContract.deleteDocument(
                        context.contentResolver, fileUri
                    )
                } catch (t: Throwable) {
                }
                return fail(
                    context, prefs,
                    "backup verification failed (checksum " +
                        "${verification?.checksum}, " +
                        "${verification?.inspection})",
                    notifyOnFailure
                )
            }
            // Item 38 rotation: keep the newest N scheduled backups.
            rotate(context, treeUri, parentUri)
            prefs.recordBackupResult(success = true)
            null
        } catch (t: Throwable) {
            fail(context, prefs, t.message ?: t.javaClass.simpleName, notifyOnFailure)
        }
    }

    /**
     * Delete scheduled backups beyond [keepCount] in the picked
     * folder. Only files matching Lephono's own scheduled-backup name
     * are candidates ([BackupRotation.planDeletion]); anything else
     * in the owner's folder is untouchable. Best-effort: a provider
     * that refuses listing/deletion simply keeps extra copies.
     */
    private fun rotate(context: Context, treeUri: Uri, parentUri: Uri) {
        try {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri, DocumentsContract.getTreeDocumentId(treeUri)
            )
            val candidates = ArrayList<BackupRotation.Candidate>()
            val uriByName = HashMap<String, Uri>()
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (!BackupRotation.isScheduledBackupName(name)) continue
                    candidates.add(
                        BackupRotation.Candidate(
                            name,
                            if (c.isNull(2)) 0L else c.getLong(2)
                        )
                    )
                    uriByName[name] = DocumentsContract
                        .buildDocumentUriUsingTree(treeUri, c.getString(0))
                }
            }
            for (name in BackupRotation.planDeletion(
                candidates, keepCount(context)
            )) {
                uriByName[name]?.let { uri ->
                    try {
                        DocumentsContract.deleteDocument(
                            context.contentResolver, uri
                        )
                    } catch (t: Throwable) {
                    }
                }
            }
        } catch (t: Throwable) {
        }
    }

    private fun fail(
        context: Context,
        prefs: Prefs,
        error: String,
        notifyOnFailure: Boolean
    ): String {
        prefs.recordBackupResult(success = false, error = error)
        if (notifyOnFailure) notifyFailure(context)
        return error
    }

    fun ensureChannel(context: Context) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.s18_backup_channel),
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = context.getString(R.string.s18_backup_channel_desc)
                    }
                )
            }
        } catch (t: Throwable) {
        }
    }

    /** The fail reminder: tap opens Lephono (Backup Manager shows the error). */
    fun notifyFailure(context: Context) {
        try {
            ensureChannel(context)
            val openIntent = Intent().apply {
                setClassName(context.packageName, "com.lephono.bisto.MainActivity")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context, NOTIFICATION_ID, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(context.getString(R.string.s18_backup_failed_title))
                .setContentText(context.getString(R.string.s18_backup_failed_body))
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(context.getString(R.string.s18_backup_failed_body))
                )
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, notification)
        } catch (t: Throwable) {
            // POST_NOTIFICATIONS denied etc.: the error is still in prefs/UI.
        }
    }
}

/** Alarm target for scheduled backup. Declared exported=false in the manifest. */
class ScheduledBackupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val appContext = context.applicationContext
        Thread {
            try {
                ScheduledBackup.runNow(appContext)
            } catch (t: Throwable) {
            } finally {
                // Re-arm for the next interval whatever happened.
                ScheduledBackup.schedule(appContext)
                pending.finish()
            }
        }.start()
    }
}

/** Re-arms the scheduled-backup alarm after reboot. */
class BackupBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            ScheduledBackup.schedule(context.applicationContext)
        }
    }
}
