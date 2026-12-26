package com.lephono.bisto.core

/**
 * Clear History outcome rules (item 13). A bulk delete that removed
 * *some* rows is not a success: the old code reported "cleared" for any
 * deleted count above zero, so a provider that deleted a few rows (or
 * refused the rest) left the list standing under a success message.
 * Success now requires a verified empty call log afterwards.
 */
object CallHistoryClear {

    enum class Outcome { SUCCESS, PARTIAL, FAILED }

    /**
     * [deleted] rows the provider removed, [remaining] rows verified
     * still present afterwards (-1 when the remaining count could not
     * be read, e.g. READ_CALL_LOG missing), [refused] when the delete
     * itself threw (missing WRITE_CALL_LOG / not the default dialer).
     */
    fun outcome(deleted: Int, remaining: Int, refused: Boolean): Outcome = when {
        remaining == 0 && !refused -> Outcome.SUCCESS
        remaining > 0 && deleted > 0 -> Outcome.PARTIAL
        else -> Outcome.FAILED
    }
}
