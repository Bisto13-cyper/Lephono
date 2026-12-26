package com.lephono.bisto.data

import android.content.Context
import android.database.Cursor
import android.provider.CallLog
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.CallSimRef
import com.lephono.bisto.core.Phones

class CallLogRepo(private val context: Context) {

    fun load(limit: Int = 400): List<CallRow> {
        // Standard columns first (PHONE_ACCOUNT_ID/_COMPONENT_NAME are
        // public since API 23; minSdk is 29). Some OEM providers also
        // expose a subscription/slot column, but naming a column the
        // provider does not have fails the whole query — so the wider
        // projections are tried first and each failure falls back to a
        // narrower one, ending at the plain standard projection.
        for (projection in PROJECTIONS) {
            val rows = query(projection, limit)
            if (rows != null) return rows
        }
        return emptyList()
    }

    /** Verified result of a Clear History attempt (item 13). */
    data class ClearResult(
        val deleted: Int,
        /** Rows verified still present afterwards; -1 = could not read. */
        val remaining: Int,
        /** The delete itself was refused (permission / role / provider). */
        val refused: Boolean
    ) {
        val outcome: com.lephono.bisto.core.CallHistoryClear.Outcome
            get() = com.lephono.bisto.core.CallHistoryClear
                .outcome(deleted, remaining, refused)
    }

    /**
     * Clear History (item 13): delete every row of the system call log
     * and nothing else — contacts, messages, call notes, recordings
     * and the app activity log are not touched.
     *
     * Why the 1.9.21 version still looked broken: it trusted the bulk
     * delete's row count, so any count above zero was reported as
     * "cleared" even when rows remained, and the Settings entry point
     * never requested WRITE_CALL_LOG at all. Now the result is
     * verified by re-reading the log: if the bulk delete left rows
     * behind (some OEM providers refuse a null-selection delete or
     * delete only part), each remaining row is deleted by id, then
     * the log is counted again. Only a verified-empty log is success
     * (see core/CallHistoryClear); partial and refused are reported
     * as what they are. Call on a background dispatcher.
     */
    fun clearHistoryResult(): ClearResult {
        val resolver = context.contentResolver
        val before = rowIds()
        var refused = false
        try {
            resolver.delete(CallLog.Calls.CONTENT_URI, null, null)
        } catch (t: Throwable) {
            refused = true
        }
        var remainingIds = rowIds()
        if (!remainingIds.isNullOrEmpty()) {
            // Bulk delete left rows (or was refused): per-row fallback.
            var anyDeleted = false
            for (id in remainingIds) {
                try {
                    val n = resolver.delete(
                        android.content.ContentUris.withAppendedId(
                            CallLog.Calls.CONTENT_URI, id
                        ),
                        null, null
                    )
                    if (n > 0) anyDeleted = true
                } catch (t: Throwable) {
                    refused = true
                }
            }
            if (anyDeleted) refused = false
            remainingIds = rowIds()
        }
        val remaining = remainingIds?.size ?: -1
        val deleted = when {
            before != null && remaining >= 0 ->
                (before.size - remaining).coerceAtLeast(0)
            remaining == 0 -> before?.size ?: 0
            else -> 0
        }
        return ClearResult(deleted, remaining, refused && remaining != 0)
    }

    /**
     * Compatibility count: rows deleted, but only when the log is
     * verified empty afterwards; -1 for partial/refused/unverifiable,
     * so no caller can mistake a partial clear for success.
     */
    fun clearHistory(): Int {
        val result = clearHistoryResult()
        return if (result.outcome ==
            com.lephono.bisto.core.CallHistoryClear.Outcome.SUCCESS
        ) {
            result.deleted
        } else {
            -1
        }
    }

    /** Every call-log row id, or null when the log cannot be read. */
    private fun rowIds(): List<Long>? { return try {
        val out = ArrayList<Long>()
        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls._ID), null, null, null
        )?.use { c ->
            while (c.moveToNext()) out.add(c.getLong(0))
        } ?: return null
        out
    } catch (t: Throwable) {
        null
    } }

    /** Null when the provider rejects this projection (unknown column). */
    private fun query(projection: Array<String>, limit: Int): List<CallRow>? {
        val out = ArrayList<CallRow>(limit)
        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI, projection, null, null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                val idx = HashMap<String, Int>()
                for (name in projection) idx[name] = c.getColumnIndex(name)
                fun str(row: Cursor, name: String): String {
                    val i = idx[name] ?: -1
                    return if (i < 0 || row.isNull(i)) "" else row.getString(i).orEmpty()
                }
                fun int(row: Cursor, name: String): Int {
                    val i = idx[name] ?: -1
                    return if (i < 0 || row.isNull(i)) -1 else row.getInt(i)
                }
                while (c.moveToNext() && out.size < limit) {
                    val number = str(c, CallLog.Calls.NUMBER)
                    // OEM "sim_id" is an account-ish id, not a proven
                    // subscription id: it only fills the account id
                    // when the standard column is blank.
                    val accountId = str(c, CallLog.Calls.PHONE_ACCOUNT_ID)
                        .ifBlank { str(c, COL_SIM_ID) }
                    val slot = int(c, COL_SLOT_ID).let {
                        if (it >= 0) it else int(c, COL_SIM_SLOT)
                    }
                    out.add(
                        CallRow(
                            id = c.getLong(idx.getValue(CallLog.Calls._ID)),
                            number = number,
                            name = str(c, CallLog.Calls.CACHED_NAME)
                                .takeIf { it.isNotEmpty() },
                            date = c.getLong(idx.getValue(CallLog.Calls.DATE)),
                            duration = c.getLong(
                                idx.getValue(CallLog.Calls.DURATION)
                            ),
                            type = c.getInt(idx.getValue(CallLog.Calls.TYPE)),
                            isNew = c.getInt(idx.getValue(CallLog.Calls.NEW)) == 1,
                            normalized = Phones.normalize(number),
                            simRef = CallSimRef(
                                phoneAccountId = accountId,
                                phoneAccountComponent = str(
                                    c, CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME
                                ),
                                subscriptionId = int(c, COL_SUBSCRIPTION_ID),
                                phoneAccountAddress = str(
                                    c, COL_PHONE_ACCOUNT_ADDRESS
                                ),
                                slot = slot
                            )
                        )
                    )
                }
            } ?: return null
        } catch (t: Throwable) {
            return null
        }
        return out
    }

    private companion object {
        const val COL_SUBSCRIPTION_ID = "subscription_id"
        const val COL_SIM_ID = "sim_id"
        const val COL_SLOT_ID = "slot_id"
        const val COL_SIM_SLOT = "sim_slot"
        const val COL_PHONE_ACCOUNT_ADDRESS = "phone_account_address"

        val BASE_PROJECTION = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.TYPE,
            CallLog.Calls.NEW,
            CallLog.Calls.PHONE_ACCOUNT_ID,
            CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME
        )

        /**
         * Widest first; then the standard projection; finally the
         * pre-1.9.18 legacy projection, so a provider that rejects
         * even the standard phone-account columns still lists calls
         * (with the SIM honestly unavailable).
         */
        val PROJECTIONS: List<Array<String>> = listOf(
            BASE_PROJECTION + arrayOf(
                COL_SUBSCRIPTION_ID, COL_SIM_ID, COL_SLOT_ID,
                COL_SIM_SLOT, COL_PHONE_ACCOUNT_ADDRESS
            ),
            BASE_PROJECTION + arrayOf(
                COL_SUBSCRIPTION_ID, COL_PHONE_ACCOUNT_ADDRESS
            ),
            BASE_PROJECTION + COL_SUBSCRIPTION_ID,
            BASE_PROJECTION + COL_SIM_ID,
            BASE_PROJECTION + COL_SLOT_ID,
            BASE_PROJECTION,
            BASE_PROJECTION.dropLast(2).toTypedArray()
        )
    }
}
