package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.SelfCheckReveal

/**
 * 1.9.28 item 3: Self-Check reveal state, in its own SharedPreferences
 * file (same pattern as platform/ScreeningPrefs) so this slice does not
 * touch core/Settings or the main prefs store.
 *
 * Hidden by default. Tapping the version row in Settings > About
 * [SelfCheckReveal.TAPS_TO_REVEAL] times reveals it (developer-mode
 * style); the button inside Self-Check hides it again. The revealed
 * state persists across restarts until hidden.
 *
 * Backup/wipe: this is device-local UI state, deliberately NOT backed
 * up (like the app-lock PIN hash, a restored backup must not silently
 * reveal a hidden screen on another phone). A full in-app wipe should
 * clear this file via [clear] - see the integration notes for 1.9.28.
 */
object SelfCheckPrefs {

    const val PREFS_NAME = "lephono_selfcheck"

    private const val KEY_REVEALED = "selfcheck_revealed"
    private const val KEY_TAP_COUNT = "selfcheck_tap_count"
    private const val KEY_TAP_LAST_AT = "selfcheck_tap_last_at"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isRevealed(context: Context): Boolean = try {
        prefs(context).getBoolean(KEY_REVEALED, false)
    } catch (t: Throwable) {
        false
    }

    /**
     * Register one tap on the version row. Returns how many taps remain
     * (0 once revealed, including when it was already revealed) and
     * whether this tap is the one that revealed it, so the caller can
     * show the "Self-Check is now visible" message exactly once.
     */
    fun onVersionTap(context: Context, nowMs: Long = System.currentTimeMillis()): TapOutcome {
        val p = prefs(context)
        val revealed = isRevealed(context)
        val state = SelfCheckReveal.TapState(
            count = try {
                p.getInt(KEY_TAP_COUNT, 0)
            } catch (t: Throwable) {
                0
            },
            lastTapAtMs = try {
                p.getLong(KEY_TAP_LAST_AT, 0L)
            } catch (t: Throwable) {
                0L
            }
        )
        val result = SelfCheckReveal.onTap(state, nowMs, revealed)
        try {
            val e = p.edit()
            if (result.revealedNow) e.putBoolean(KEY_REVEALED, true)
            e.putInt(KEY_TAP_COUNT, result.state.count)
            e.putLong(KEY_TAP_LAST_AT, result.state.lastTapAtMs)
            e.apply()
        } catch (t: Throwable) {
            // A prefs failure must never break the About screen; the
            // reveal simply does not stick.
        }
        return TapOutcome(
            revealedNow = result.revealedNow,
            remaining = result.remaining,
            revealed = revealed || result.revealedNow
        )
    }

    /** Hide Self-Check again (the button inside it). Tap count resets. */
    fun hide(context: Context) {
        try {
            prefs(context).edit()
                .putBoolean(KEY_REVEALED, false)
                .remove(KEY_TAP_COUNT)
                .remove(KEY_TAP_LAST_AT)
                .apply()
        } catch (t: Throwable) {
        }
    }

    /** Full wipe hook: forget reveal state and any partial tap count. */
    fun clear(context: Context) {
        try {
            prefs(context).edit().clear().apply()
        } catch (t: Throwable) {
        }
    }

    data class TapOutcome(
        val revealedNow: Boolean,
        val remaining: Int,
        val revealed: Boolean
    )
}
