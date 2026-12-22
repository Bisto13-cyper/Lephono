package com.lephono.bisto.core

import java.util.Locale

/**
 * Pure logic for Memory Management (enhancement Batch 7, spec §10):
 * size formatting and the wipe plan — exactly which categories of
 * Lephono-local data each destructive action removes, and what remains.
 * The UI renders this plan in the warning dialogs and
 * data/AppDataWipe executes it, so the promise and the behaviour are
 * the same list. No Android types; unit-tested.
 */
object MemoryFormat {

    /** "0 B", "512 B", "1.5 KB", "9.1 MB", "2 GB". Binary units, one decimal max. */
    fun bytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024.0 && unit < units.lastIndex) {
            value /= 1024.0
            unit++
        }
        return if (unit == 0) {
            "$bytes B"
        } else {
            val text = String.format(Locale.US, "%.1f", value)
                .removeSuffix(".0")
            "$text ${units[unit]}"
        }
    }

    /** Recording length: "0:07", "12:34", "1:02:03". Negative/unknown -> "". */
    fun durationClock(durationMs: Long): String {
        if (durationMs < 0L) return ""
        val totalSec = durationMs / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }
}

/** One category of Lephono-local data a wipe can remove. */
enum class WipeCategory {
    CACHE,
    SETTINGS,
    NOTES,
    CALL_EXTRAS,
    RECORDINGS,
    CONTACT_EXTRAS,
    MESSAGE_META,
    SIM_IDENTITIES,
    DATABASE,
    SAVED_THEMES,
    LOCAL_BACKUPS,
    APP_LOCK_PIN,
    DIAGNOSTICS
}

/** What a wipe can never touch, stated in the warning so nothing is oversold. */
enum class WipeRemains {
    SYSTEM_CONTACTS,
    SYSTEM_CALL_LOG_AND_SMS,
    EXPORTED_FILES,
    ROLES_AND_PERMISSIONS
}

object WipePlan {

    /** Clearing cache removes temporary files only — nothing the user made. */
    fun clearCache(): List<WipeCategory> = listOf(WipeCategory.CACHE)

    /**
     * In-app "clear app data": every Lephono-local store and file the app
     * controls (all SharedPreferences files, files/, external files,
     * databases, cache). Android does not let an app invoke the system's
     * own Clear data; the UI also deep-links to App info for that.
     */
    fun clearAppData(): List<WipeCategory> = WipeCategory.entries.toList()

    fun remainsAfterClearAppData(): List<WipeRemains> = WipeRemains.entries.toList()

    fun remainsAfterClearCache(): List<WipeRemains> = WipeRemains.entries.toList()

    /** Cache clearing must never include user data. Guard for tests/UI. */
    fun isCacheOnly(plan: List<WipeCategory>): Boolean =
        plan.all { it == WipeCategory.CACHE }
}
