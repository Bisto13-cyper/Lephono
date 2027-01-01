package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.RingtoneChoice

/**
 * 1.9.28 item 9: ringtone per group and per SIM.
 *
 * Precedence (stated in the UI, logic in core/RingtoneChoice):
 * contact > group > SIM > system default. The per-contact ringtone is
 * the existing one (provider CUSTOM_RINGTONE + ContactMeta) and is not
 * duplicated here; this store only holds the group and SIM layers.
 *
 * Group keys are [com.lephono.bisto.core.Group.hideKey] ("my:<id>" /
 * "sys:<id>"), SIM keys are subscription ids (the same identifier the
 * default-SIM setting uses; a reinserted SIM may get a new subId and
 * then needs its ringtone picked again — named honestly in the UI).
 * Own SharedPreferences file; backup/wipe via [exportAll]/[importAll]/
 * [clear] (coordinator wires these into Backup/Memory).
 */
object RingtonePrefs {

    private const val PREFS = "lephono_ringtone_prefs"
    private const val GROUP_PREFIX = "group:"
    private const val GROUP_TITLE_PREFIX = "group_title:"
    private const val SIM_PREFIX = "sim:"
    private const val SIM_TITLE_PREFIX = "sim_title:"

    data class Choice(val uri: String, val title: String)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun groupChoice(context: Context, groupKey: String): Choice? {
        val sp = prefs(context)
        val uri = sp.getString(GROUP_PREFIX + groupKey, null)
            ?.takeIf { it.isNotBlank() } ?: return null
        return Choice(uri, sp.getString(GROUP_TITLE_PREFIX + groupKey, "") ?: "")
    }

    fun setGroupChoice(context: Context, groupKey: String, choice: Choice?) {
        if (groupKey.isBlank()) return
        prefs(context).edit().apply {
            if (choice == null || choice.uri.isBlank()) {
                remove(GROUP_PREFIX + groupKey)
                remove(GROUP_TITLE_PREFIX + groupKey)
            } else {
                putString(GROUP_PREFIX + groupKey, choice.uri)
                putString(GROUP_TITLE_PREFIX + groupKey, choice.title)
            }
        }.apply()
    }

    fun simChoice(context: Context, subId: Int): Choice? {
        if (subId < 0) return null
        val sp = prefs(context)
        val uri = sp.getString(SIM_PREFIX + subId, null)
            ?.takeIf { it.isNotBlank() } ?: return null
        return Choice(uri, sp.getString(SIM_TITLE_PREFIX + subId, "") ?: "")
    }

    fun setSimChoice(context: Context, subId: Int, choice: Choice?) {
        if (subId < 0) return
        prefs(context).edit().apply {
            if (choice == null || choice.uri.isBlank()) {
                remove(SIM_PREFIX + subId)
                remove(SIM_TITLE_PREFIX + subId)
            } else {
                putString(SIM_PREFIX + subId, choice.uri)
                putString(SIM_TITLE_PREFIX + subId, choice.title)
            }
        }.apply()
    }

    fun groupChoices(context: Context): Map<String, Choice> {
        val out = LinkedHashMap<String, Choice>()
        for ((key, value) in prefs(context).all) {
            if (!key.startsWith(GROUP_PREFIX)) continue
            val uri = (value as? String)?.takeIf { it.isNotBlank() } ?: continue
            val groupKey = key.removePrefix(GROUP_PREFIX)
            out[groupKey] = Choice(
                uri,
                prefs(context).getString(GROUP_TITLE_PREFIX + groupKey, "") ?: ""
            )
        }
        return out
    }

    fun simChoices(context: Context): Map<Int, Choice> {
        val out = LinkedHashMap<Int, Choice>()
        for ((key, value) in prefs(context).all) {
            if (!key.startsWith(SIM_PREFIX)) continue
            val subId = key.removePrefix(SIM_PREFIX).toIntOrNull() ?: continue
            val uri = (value as? String)?.takeIf { it.isNotBlank() } ?: continue
            out[subId] = Choice(
                uri,
                prefs(context).getString(SIM_TITLE_PREFIX + subId, "") ?: ""
            )
        }
        return out
    }

    /**
     * The ringtone layer that applies to an incoming call from
     * [lookupKey]/[number] on SIM [simSubId]. Blocking provider/DB
     * reads; call once per ringing call (the alert player caches by
     * call id), never per UI frame.
     */
    fun resolveForCall(
        context: Context,
        lookupKey: String,
        number: String,
        simSubId: Int
    ): RingtoneChoice.Resolved {
        val contactUri = try {
            ContactGroupsLookup.contactRingtoneUri(context, lookupKey)
        } catch (t: Throwable) {
            null
        }
        if (!contactUri.isNullOrBlank()) {
            return RingtoneChoice.resolve(contactUri, emptyList(), null)
        }
        val tuned = groupChoices(context)
        val groupUris = if (tuned.isEmpty()) {
            emptyList()
        } else {
            ContactGroupsLookup.groupKeysFor(context, lookupKey, number)
                .mapNotNull { key -> tuned[key]?.let { key to it.uri } }
        }
        return RingtoneChoice.resolve(
            contactUri = null,
            groupUris = groupUris,
            simUri = simChoice(context, simSubId)?.uri
        )
    }

    // ---- Backup / wipe ----------------------------------------------------
    // Flat string map with the store's own keys, so Backup can carry it
    // verbatim in the app-settings section without knowing the schema.

    fun exportAll(context: Context): Map<String, String> =
        prefs(context).all.mapNotNull { (k, v) ->
            (v as? String)?.let { k to it }
        }.toMap()

    /** Merge [values] in (existing keys overwritten); returns count applied. */
    fun importAll(context: Context, values: Map<String, String>): Int {
        val clean = values.filterKeys {
            it.startsWith(GROUP_PREFIX) || it.startsWith(GROUP_TITLE_PREFIX) ||
                it.startsWith(SIM_PREFIX) || it.startsWith(SIM_TITLE_PREFIX)
        }
        if (clean.isEmpty()) return 0
        prefs(context).edit().apply {
            for ((k, v) in clean) putString(k, v)
        }.apply()
        return clean.size
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
