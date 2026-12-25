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

    /**
     * Clear History (Batch C item 13): delete every row of the system
     * call log and nothing else — contacts, messages, call notes,
     * recordings and the app activity log are not touched. Returns the
     * number of rows the provider says it deleted, or -1 when it
     * refused (missing WRITE_CALL_LOG, not the default dialer on OEM
     * builds that gate writes, provider error). Callers must report -1
     * honestly and refresh either way; a 0 with a non-empty log is
     * also a failure the caller names, never a silent success.
     */
    fun clearHistory(): Int = try {
        context.contentResolver.delete(CallLog.Calls.CONTENT_URI, null, null)
    } catch (t: Throwable) {
        -1
    }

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
