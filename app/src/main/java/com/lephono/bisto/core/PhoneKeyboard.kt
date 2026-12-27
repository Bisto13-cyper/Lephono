package com.lephono.bisto.core

/**
 * Soft-input (system keyboard) policy for the Phone tab.
 *
 * The dialpad is the keyboard in Phone, so while that tab is composed the
 * activity window runs with STATE_ALWAYS_HIDDEN; everywhere else (search,
 * messages, notes, forms) the window keeps the manifest mode,
 * ADJUST_RESIZE with the state unspecified, and the system keyboard opens
 * normally. Leaving Phone — another tab, or an overlay such as Settings
 * or a thread replacing the pager — restores that normal mode.
 *
 * The values mirror android.view.WindowManager.LayoutParams exactly
 * (SOFT_INPUT_*), kept as plain ints so this stays pure logic with no
 * Android dependency, like the rest of core/. PhoneScreen is the only
 * caller: it applies [suppressedMode] on entering Phone and
 * [restoredMode] on leaving it. Dialogs shown over the dialpad (USSD
 * reply, post-call note) live in their own windows, so this activity
 * mode never blocks typing in them.
 */
object PhoneKeyboard {

    // WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE
    const val MASK_STATE = 0x0f

    // WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
    const val STATE_UNSPECIFIED = 0

    // WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
    const val STATE_ALWAYS_HIDDEN = 3

    // WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
    const val MASK_ADJUST = 0xf0

    // WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
    const val ADJUST_RESIZE = 0x10

    /**
     * Mode while Phone is active: keyboard state forced to always-hidden,
     * adjust forced to resize (the manifest behaviour, so nothing else
     * about layout changes). Bits outside the state/adjust masks (e.g.
     * IS_FORWARD_NAVIGATION) are preserved.
     */
    fun suppressedMode(current: Int): Int =
        (current and (MASK_STATE or MASK_ADJUST).inv()) or
            STATE_ALWAYS_HIDDEN or ADJUST_RESIZE

    /**
     * Mode restored on leaving Phone: exactly the manifest mode
     * (adjustResize, state unspecified), so search/messages/notes/forms
     * get the normal system keyboard again. Bits outside the
     * state/adjust masks are preserved.
     */
    fun restoredMode(current: Int): Int =
        (current and (MASK_STATE or MASK_ADJUST).inv()) or
            STATE_UNSPECIFIED or ADJUST_RESIZE

    fun isSuppressed(mode: Int): Boolean =
        mode and MASK_STATE == STATE_ALWAYS_HIDDEN
}
