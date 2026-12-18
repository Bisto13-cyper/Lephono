package com.lephono.bisto.data

import android.content.Context
import android.provider.CallLog
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.Phones

class CallLogRepo(private val context: Context) {

    fun load(limit: Int = 400): List<CallRow> {
        val out = ArrayList<CallRow>(limit)
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.TYPE,
            CallLog.Calls.NEW
        )
        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI, projection, null, null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val number = c.getString(1) ?: ""
                    out.add(
                        CallRow(
                            id = c.getLong(0),
                            number = number,
                            name = c.getString(2),
                            date = c.getLong(3),
                            duration = c.getLong(4),
                            type = c.getInt(5),
                            isNew = c.getInt(6) == 1,
                            normalized = Phones.normalize(number)
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            return emptyList()
        }
        return out
    }
}
