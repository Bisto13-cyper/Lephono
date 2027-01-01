package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.VibrationChoice
import com.lephono.bisto.core.VibrationPattern

/**
 * 1.9.28 item 47: vibration pattern per contact, per group and per SIM.
 *
 * Same precedence as the ringtone (contact > group > SIM; logic in
 * core/VibrationChoice). Unlike the ringtone there was no per-contact
 * layer before, so all three live here: contact keyed by lookup key,
 * group by [com.lephono.bisto.core.Group.hideKey], SIM by subscription
 * id. [VibrationPattern.NONE] is stored explicitly ("do not vibrate")
 * and stops the fall-through; removing a choice returns to unset.
 *
 * Silent mode is NOT decided here — the alert player checks the ringer
 * mode at ring time (core/VibrationChoice.mayVibrate), so a pattern
 * chosen today can never buzz through tomorrow's silent mode.
 */
object VibrationPrefs {

    private const val PREFS = "lephono_vibration_prefs"
    private const val CONTACT_PREFIX = "contact:"
    private const val GROUP_PREFIX = "group:"
    private const val SIM_PREFIX = "sim:"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun contactPattern(context: Context, lookupKey: String): VibrationPattern? {
        if (lookupKey.isBlank()) return null
        return VibrationPattern.fromName(
            prefs(context).getString(CONTACT_PREFIX + lookupKey, null)
        )
    }

    fun setContactPattern(
        context: Context,
        lookupKey: String,
        pattern: VibrationPattern?
    ) {
        if (lookupKey.isBlank()) return
        prefs(context).edit().apply {
            if (pattern == null) remove(CONTACT_PREFIX + lookupKey)
            else putString(CONTACT_PREFIX + lookupKey, pattern.name)
        }.apply()
    }

    fun groupPattern(context: Context, groupKey: String): VibrationPattern? =
        VibrationPattern.fromName(
            prefs(context).getString(GROUP_PREFIX + groupKey, null)
        )

    fun setGroupPattern(
        context: Context,
        groupKey: String,
        pattern: VibrationPattern?
    ) {
        if (groupKey.isBlank()) return
        prefs(context).edit().apply {
            if (pattern == null) remove(GROUP_PREFIX + groupKey)
            else putString(GROUP_PREFIX + groupKey, pattern.name)
        }.apply()
    }

    fun simPattern(context: Context, subId: Int): VibrationPattern? {
        if (subId < 0) return null
        return VibrationPattern.fromName(
            prefs(context).getString(SIM_PREFIX + subId, null)
        )
    }

    fun setSimPattern(context: Context, subId: Int, pattern: VibrationPattern?) {
        if (subId < 0) return
        prefs(context).edit().apply {
            if (pattern == null) remove(SIM_PREFIX + subId)
            else putString(SIM_PREFIX + subId, pattern.name)
        }.apply()
    }

    fun groupPatterns(context: Context): Map<String, VibrationPattern> {
        val out = LinkedHashMap<String, VibrationPattern>()
        for ((key, value) in prefs(context).all) {
            if (!key.startsWith(GROUP_PREFIX)) continue
            val pattern = VibrationPattern.fromName(value as? String) ?: continue
            out[key.removePrefix(GROUP_PREFIX)] = pattern
        }
        return out
    }

    /**
     * The pattern layer for an incoming call. Blocking reads; call
     * once per ringing call (the alert player caches by call id).
     */
    fun resolveForCall(
        context: Context,
        lookupKey: String,
        number: String,
        simSubId: Int
    ): VibrationChoice.Resolved {
        val contact = contactPattern(context, lookupKey)
        if (contact != null) {
            return VibrationChoice.resolve(contact, emptyList(), null)
        }
        val tuned = groupPatterns(context)
        val groupPatterns = if (tuned.isEmpty()) {
            emptyList()
        } else {
            ContactGroupsLookup.groupKeysFor(context, lookupKey, number)
                .mapNotNull { key -> tuned[key]?.let { key to it } }
        }
        return VibrationChoice.resolve(
            contact = null,
            groupPatterns = groupPatterns,
            sim = simPattern(context, simSubId)
        )
    }

    // ---- Backup / wipe ----------------------------------------------------

    fun exportAll(context: Context): Map<String, String> =
        prefs(context).all.mapNotNull { (k, v) ->
            (v as? String)?.let { k to it }
        }.toMap()

    /** Merge [values] in; unknown pattern names are dropped, not stored. */
    fun importAll(context: Context, values: Map<String, String>): Int {
        val clean = values.filter { (k, v) ->
            (k.startsWith(CONTACT_PREFIX) || k.startsWith(GROUP_PREFIX) ||
                k.startsWith(SIM_PREFIX)) &&
                VibrationPattern.fromName(v) != null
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
