package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.MessageKeys
import com.lephono.bisto.core.NotificationPrivacy
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.SavedText
import com.lephono.bisto.core.SavedTextCodec
import com.lephono.bisto.core.SmartKind

/**
 * Message-management state the Telephony provider has no columns for
 * (1.9.19): starred / pinned messages, muted conversations, saved texts,
 * the SIM a message arrived on when the provider row does not say, and the
 * message-notification preferences. Own SharedPreferences file
 * (`lephono_message_meta`), same pattern as ConversationMeta, so no
 * database migration and nothing existing is touched.
 *
 * Preference keys (Settings UI reads/writes through the accessors below;
 * the raw keys are documented here so backup/diagnostics can name them):
 *  - `notif_privacy`        String, NotificationPrivacy name, default FULL
 *                           (sender + body, lock screen included).
 *                           SENDER_ONLY hides the body everywhere,
 *                           HIDDEN hides sender and body and shows nothing
 *                           on the lock screen.
 *  - `notif_sound`          Boolean, default true. False posts message
 *                           notifications on the silent channel (no sound,
 *                           no heads-up peek). Muted conversations always
 *                           use that channel regardless.
 *  - `delivery_reports`     Boolean, default true. Requests a carrier
 *                           delivery report per sent part; "Delivered" is
 *                           shown only when one confirms. False never
 *                           requests one, so nothing claims Delivered.
 *
 * Per-message keys are [MessageKeys] strings: `p:<providerId>` or
 * `c:<clientId>`. Muted conversations are keyed by thread id with an
 * address index (same trick as ConversationMeta) so the notification path,
 * which knows the sender before the thread, can check mute too.
 */
object MessageMetaStore {

    const val KEY_NOTIF_PRIVACY = "notif_privacy"
    const val KEY_NOTIF_SOUND = "notif_sound"
    const val KEY_DELIVERY_REPORTS = "delivery_reports"

    private const val MAX_SIM_ENTRIES = 1000
    private const val MAX_SAVED = 200

    private fun prefs(context: Context) =
        context.getSharedPreferences("lephono_message_meta", Context.MODE_PRIVATE)

    // ---- Notification / delivery preferences -------------------------------

    fun notificationPrivacy(context: Context): NotificationPrivacy =
        NotificationPrivacy.fromName(prefs(context).getString(KEY_NOTIF_PRIVACY, null))

    fun setNotificationPrivacy(context: Context, privacy: NotificationPrivacy) {
        prefs(context).edit().putString(KEY_NOTIF_PRIVACY, privacy.name).apply()
    }

    /** Whether notification bodies may preview message text at all. */
    fun showNotificationPreview(context: Context): Boolean =
        notificationPrivacy(context) == NotificationPrivacy.FULL

    fun setShowNotificationPreview(context: Context, show: Boolean) {
        setNotificationPrivacy(
            context,
            if (show) NotificationPrivacy.FULL else NotificationPrivacy.SENDER_ONLY
        )
    }

    fun notificationSound(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIF_SOUND, true)

    fun setNotificationSound(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIF_SOUND, enabled).apply()
    }

    fun deliveryReports(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DELIVERY_REPORTS, true)

    fun setDeliveryReports(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DELIVERY_REPORTS, enabled).apply()
    }

    // ---- Messages UI preferences (1.9.20 Settings > Messages) ---------------
    // All on-device only. Smart recognition never alters the stored raw
    // body; it only controls which spans the thread view highlights.

    /** Master switch for smart span highlighting in bubbles. */
    fun smartRecognition(context: Context): Boolean =
        prefs(context).getBoolean("smart_recognition", true)

    fun setSmartRecognition(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("smart_recognition", enabled).apply()
    }

    /** Kinds the user turned off individually (empty = all kinds on). */
    fun smartDisabledKinds(context: Context): Set<SmartKind> =
        (prefs(context).getStringSet("smart_disabled_kinds", emptySet()) ?: emptySet())
            .mapNotNull { name -> SmartKind.entries.firstOrNull { it.name == name } }
            .toSet()

    fun setSmartKindEnabled(context: Context, kind: SmartKind, enabled: Boolean) {
        val disabled = smartDisabledKinds(context).toMutableSet()
        if (enabled) disabled.remove(kind) else disabled.add(kind)
        prefs(context).edit()
            .putStringSet("smart_disabled_kinds", disabled.map { it.name }.toSet())
            .apply()
    }

    /** Kinds to recognize right now (empty when the master switch is off). */
    fun smartEnabledKinds(context: Context): Set<SmartKind> =
        if (!smartRecognition(context)) emptySet()
        else SmartKind.entries.toSet() - smartDisabledKinds(context)

    /** Bubble text size as a percent of the theme body size (80..140). */
    fun messageTextSizePercent(context: Context): Int =
        prefs(context).getInt("msg_text_size_percent", 100).coerceIn(80, 140)

    fun setMessageTextSizePercent(context: Context, percent: Int) {
        prefs(context).edit()
            .putInt("msg_text_size_percent", percent.coerceIn(80, 140)).apply()
    }

    /**
     * Persist composer drafts per conversation (default on). Off keeps the
     * draft only in memory for the open thread; nothing is written to disk.
     */
    fun saveDrafts(context: Context): Boolean =
        prefs(context).getBoolean("save_drafts", true)

    fun setSaveDrafts(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("save_drafts", enabled).apply()
    }

    /** Allow partial (handle) text selection inside a bubble. */
    fun partialSelection(context: Context): Boolean =
        prefs(context).getBoolean("partial_selection", true)

    fun setPartialSelection(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("partial_selection", enabled).apply()
    }

    /** Multi-message copy/share prefixes each message with sender + date. */
    fun copyIncludesSender(context: Context): Boolean =
        prefs(context).getBoolean("copy_includes_sender", false)

    fun setCopyIncludesSender(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("copy_includes_sender", enabled).apply()
    }

    /** Default incoming-bubble colour (ARGB); 0 = theme surface variant. */
    fun incomingBubbleColor(context: Context): Int =
        prefs(context).getInt("incoming_bubble_color", 0)

    fun setIncomingBubbleColor(context: Context, colorArgb: Int) {
        prefs(context).edit().putInt("incoming_bubble_color", colorArgb).apply()
    }

    // ---- Starred / pinned messages ------------------------------------------

    private fun keySet(context: Context, name: String): MutableSet<String> =
        HashSet(prefs(context).getStringSet(name, emptySet()) ?: emptySet())

    private fun putKeySet(context: Context, name: String, keys: Set<String>) {
        prefs(context).edit().putStringSet(name, HashSet(keys)).apply()
    }

    fun starredKeys(context: Context): Set<String> = keySet(context, "starred")
    fun pinnedKeys(context: Context): Set<String> = keySet(context, "pinned_msgs")

    fun isStarred(context: Context, key: String): Boolean =
        key in starredKeys(context)

    fun isStarred(context: Context, providerId: Long): Boolean =
        providerId > 0 && isStarred(context, MessageKeys.forProvider(providerId))

    fun isPinnedMessage(context: Context, key: String): Boolean =
        key in pinnedKeys(context)

    fun isPinnedMessage(context: Context, providerId: Long): Boolean =
        providerId > 0 && isPinnedMessage(context, MessageKeys.forProvider(providerId))

    /** Set/clear a star; returns the new state. */
    @Synchronized
    fun setStarred(context: Context, key: String, starred: Boolean): Boolean {
        val keys = keySet(context, "starred")
        if (starred) keys.add(key) else keys.remove(key)
        putKeySet(context, "starred", keys)
        return starred
    }

    fun setStarred(context: Context, providerId: Long, starred: Boolean): Boolean =
        if (providerId > 0) {
            setStarred(context, MessageKeys.forProvider(providerId), starred)
        } else starred

    /** Toggle a star; returns the new state (for the star button). */
    @Synchronized
    fun toggleStarred(context: Context, key: String): Boolean =
        setStarred(context, key, !isStarred(context, key))

    /** Set/clear a pinned message (pinned inside its conversation). */
    @Synchronized
    fun setPinnedMessage(context: Context, key: String, pinned: Boolean): Boolean {
        val keys = keySet(context, "pinned_msgs")
        if (pinned) keys.add(key) else keys.remove(key)
        putKeySet(context, "pinned_msgs", keys)
        return pinned
    }

    fun setPinnedMessage(context: Context, providerId: Long, pinned: Boolean): Boolean =
        if (providerId > 0) {
            setPinnedMessage(context, MessageKeys.forProvider(providerId), pinned)
        } else pinned

    @Synchronized
    fun togglePinnedMessage(context: Context, key: String): Boolean =
        setPinnedMessage(context, key, !isPinnedMessage(context, key))

    /** Provider ids of starred messages, for SmsRepo's STARRED search. */
    fun starredProviderIds(context: Context): List<Long> =
        starredKeys(context).mapNotNull { MessageKeys.providerIdOf(it) }

    fun pinnedProviderIds(context: Context): List<Long> =
        pinnedKeys(context).mapNotNull { MessageKeys.providerIdOf(it) }

    // ---- Muted conversations -------------------------------------------------

    fun mutedThreadIds(context: Context): Set<Long> =
        (prefs(context).getStringSet("muted_threads", emptySet()) ?: emptySet())
            .mapNotNull { it.toLongOrNull() }.toSet()

    fun isMuted(context: Context, threadId: Long): Boolean =
        threadId > 0 && threadId in mutedThreadIds(context)

    /**
     * Mute check for the notification path: thread id when known, else the
     * address index written by [setMuted] / [noteThreadAddress].
     */
    fun isMuted(context: Context, threadId: Long, address: String?): Boolean {
        if (isMuted(context, threadId)) return true
        if (address.isNullOrBlank()) return false
        val indexed = prefs(context)
            .getLong("mute_addr_" + Phones.normalize(address), -1L)
        return indexed > 0 && isMuted(context, indexed)
    }

    /** Mute/unmute a conversation; returns the new state. */
    @Synchronized
    fun setMuted(
        context: Context,
        threadId: Long,
        muted: Boolean,
        address: String? = null
    ): Boolean {
        if (threadId <= 0) return false
        val ids = mutedThreadIds(context).toMutableSet()
        if (muted) ids.add(threadId) else ids.remove(threadId)
        val edit = prefs(context).edit()
            .putStringSet("muted_threads", ids.map { it.toString() }.toSet())
        if (!address.isNullOrBlank()) {
            edit.putLong("mute_addr_" + Phones.normalize(address), threadId)
        }
        edit.apply()
        return muted
    }

    @Synchronized
    fun toggleMuted(
        context: Context,
        threadId: Long,
        address: String? = null
    ): Boolean = setMuted(context, threadId, !isMuted(context, threadId), address)

    /** Remember which thread an address belongs to (receiver calls this). */
    fun noteThreadAddress(context: Context, threadId: Long, address: String) {
        if (threadId <= 0 || address.isBlank()) return
        prefs(context).edit()
            .putLong("mute_addr_" + Phones.normalize(address), threadId)
            .apply()
    }

    // ---- Saved texts ----------------------------------------------------------

    fun savedTexts(context: Context): List<SavedText> =
        (prefs(context).getStringSet("saved_texts", emptySet()) ?: emptySet())
            .mapNotNull { SavedTextCodec.decode(it) }
            .sortedByDescending { it.createdAt }

    /** Save a piece of text (kept message or reusable snippet). */
    @Synchronized
    fun saveText(
        context: Context,
        text: String,
        sourceKey: String? = null
    ): SavedText? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val now = System.currentTimeMillis()
        val entry = SavedText(
            id = now * 1000 + (0..999).random(),
            text = trimmed,
            createdAt = now,
            sourceKey = sourceKey
        )
        val kept = (listOf(entry) + savedTexts(context)).take(MAX_SAVED)
        prefs(context).edit()
            .putStringSet("saved_texts", kept.map { SavedTextCodec.encode(it) }.toSet())
            .apply()
        return entry
    }

    @Synchronized
    fun deleteSavedText(context: Context, id: Long) {
        val kept = savedTexts(context).filter { it.id != id }
        prefs(context).edit()
            .putStringSet("saved_texts", kept.map { SavedTextCodec.encode(it) }.toSet())
            .apply()
    }

    // ---- SIM capture ------------------------------------------------------------
    // The provider SUBSCRIPTION_ID column is the primary record; this is the
    // fallback for rows where Android left it empty but Lephono itself saw
    // the subscription (SMS_DELIVER extra / the SIM it sent from). -1 is
    // never stored: unknown stays unknown.

    @Synchronized
    fun recordSim(context: Context, providerId: Long, subscriptionId: Int) {
        if (providerId <= 0 || subscriptionId < 0) return
        val entries = simEntries(context).toMutableMap()
        entries[providerId] = subscriptionId
        val kept = entries.entries
            .sortedByDescending { it.key }
            .take(MAX_SIM_ENTRIES)
        prefs(context).edit()
            .putStringSet(
                "sim_by_message",
                kept.map { "${it.key}:${it.value}" }.toSet()
            )
            .apply()
    }

    /** Captured subscription for a provider row, or -1 when none was seen. */
    fun simFor(context: Context, providerId: Long): Int =
        if (providerId <= 0) -1 else simEntries(context)[providerId] ?: -1

    fun simMap(context: Context): Map<Long, Int> = simEntries(context)

    private fun simEntries(context: Context): Map<Long, Int> =
        (prefs(context).getStringSet("sim_by_message", emptySet()) ?: emptySet())
            .mapNotNull { line ->
                val parts = line.split(":")
                val id = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
                val sub = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
                id to sub
            }.toMap()

    // ---- Backup restore (merge, never wipe what is already here) ------------

    @Synchronized
    fun restoreStarredKeys(context: Context, keys: Collection<String>) {
        putKeySet(context, "starred", starredKeys(context) + keys)
    }

    @Synchronized
    fun restorePinnedKeys(context: Context, keys: Collection<String>) {
        putKeySet(context, "pinned_msgs", pinnedKeys(context) + keys)
    }

    @Synchronized
    fun restoreMutedThreadIds(context: Context, threadIds: Collection<Long>) {
        val ids = mutedThreadIds(context) + threadIds.filter { it > 0 }
        prefs(context).edit()
            .putStringSet("muted_threads", ids.map { it.toString() }.toSet())
            .apply()
    }

    @Synchronized
    fun restoreSavedTexts(context: Context, entries: List<SavedText>) {
        val byId = savedTexts(context).associateBy { it.id }.toMutableMap()
        for (entry in entries) byId.putIfAbsent(entry.id, entry)
        val kept = byId.values.sortedByDescending { it.createdAt }.take(MAX_SAVED)
        prefs(context).edit()
            .putStringSet("saved_texts", kept.map { SavedTextCodec.encode(it) }.toSet())
            .apply()
    }

    @Synchronized
    fun restoreSimMap(context: Context, sims: Map<Long, Int>) {
        val merged = simEntries(context).toMutableMap()
        for ((id, sub) in sims) if (id > 0 && sub >= 0) merged.putIfAbsent(id, sub)
        val kept = merged.entries.sortedByDescending { it.key }.take(MAX_SIM_ENTRIES)
        prefs(context).edit()
            .putStringSet("sim_by_message", kept.map { "${it.key}:${it.value}" }.toSet())
            .apply()
    }

    // ---- Cleanup when messages are deleted --------------------------------------

    /** Drop star/pin/SIM metadata for deleted provider rows. */
    @Synchronized
    fun forgetMessages(context: Context, providerIds: Collection<Long>) {
        if (providerIds.isEmpty()) return
        val keys = providerIds.map { MessageKeys.forProvider(it) }.toSet()
        putKeySet(context, "starred", starredKeys(context) - keys)
        putKeySet(context, "pinned_msgs", pinnedKeys(context) - keys)
        val sims = simEntries(context).filterKeys { it !in providerIds }
        prefs(context).edit()
            .putStringSet(
                "sim_by_message",
                sims.map { "${it.key}:${it.value}" }.toSet()
            )
            .apply()
    }
}
