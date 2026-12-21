package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.UssdHistoryCodec
import com.lephono.bisto.core.UssdHistoryEntry

/** Persisted USSD attempt history (own prefs file, newest first, capped). */
object UssdHistoryStore {
    private const val KEY = "entries"

    private fun prefs(context: Context) =
        context.getSharedPreferences("lephono_ussd_history", Context.MODE_PRIVATE)

    fun all(context: Context): List<UssdHistoryEntry> =
        UssdHistoryCodec.decode(prefs(context).getString(KEY, null))

    fun record(context: Context, entry: UssdHistoryEntry) {
        try {
            val next = UssdHistoryCodec.prepend(all(context), entry)
            prefs(context).edit().putString(KEY, UssdHistoryCodec.encode(next)).apply()
        } catch (t: Throwable) {
            // History must never break sending a code.
        }
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).apply()
    }
}
