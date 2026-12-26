package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.GroupVisibility

/**
 * Samsung-style per-group visibility (1.9): the user can hide specific
 * groups in Settings. A hidden group leaves the Contacts group list, the
 * group filter chips and their counts (and the other group pickers), but
 * stays listed in Settings so it can be shown again. Nothing is deleted
 * and membership is untouched.
 *
 * Keys are [Group.hideKey] ("sys:<provider id>" / "my:<Lephono id>") in
 * their own SharedPreferences file — no database migration.
 */
object GroupPrefs {

    private const val KEY_HIDDEN = "hidden_groups"

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences("lephono_group_prefs", Context.MODE_PRIVATE)

    fun hiddenKeys(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_HIDDEN, emptySet())?.toSet() ?: emptySet()

    fun isHidden(context: Context, group: Group): Boolean =
        group.hideKey in hiddenKeys(context)

    fun setHidden(context: Context, group: Group, hidden: Boolean) {
        val next = hiddenKeys(context).toMutableSet()
        if (hidden) next.add(group.hideKey) else next.remove(group.hideKey)
        prefs(context).edit().putStringSet(KEY_HIDDEN, next).apply()
    }

    /**
     * Batch 3 multi-select: Hide Selected / Show Selected for [keys]
     * ([Group.hideKey] values) in one write. Contact groups only —
     * message groups are a separate store and are never touched here.
     */
    fun setHiddenKeys(context: Context, keys: Set<String>, hidden: Boolean) {
        if (keys.isEmpty()) return
        val next = GroupVisibility.apply(hiddenKeys(context), keys, hidden)
        prefs(context).edit().putStringSet(KEY_HIDDEN, next).apply()
    }

    /** Backup v6 restore: union [keys] into the hidden set (never unhides). */
    fun restoreHiddenKeys(context: Context, keys: Set<String>): Int {
        val clean = keys.filter { it.isNotBlank() }.toSet()
        val before = hiddenKeys(context)
        if (clean.isNotEmpty()) {
            prefs(context).edit()
                .putStringSet(KEY_HIDDEN, before + clean).apply()
        }
        return (clean - before).size
    }

    /** [groups] minus the hidden ones, order preserved. */
    fun visible(context: Context, groups: List<Group>): List<Group> {
        val hidden = hiddenKeys(context)
        return if (hidden.isEmpty()) groups
        else groups.filter { it.hideKey !in hidden }
    }
}
