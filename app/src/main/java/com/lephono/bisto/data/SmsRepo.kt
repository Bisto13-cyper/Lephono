package com.lephono.bisto.data

import android.content.Context
import android.provider.Telephony
import com.lephono.bisto.core.SmsMessage
import com.lephono.bisto.core.SmsThread

class SmsRepo(private val context: Context) {

    fun threads(limit: Int = 200): List<SmsThread> {
        val seen = LinkedHashMap<Long, SmsThread>()
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE
        )
        try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI, projection, null, null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                var scanned = 0
                while (c.moveToNext() && seen.size < limit && scanned < 1500) {
                    scanned++
                    val threadId = c.getLong(1)
                    if (seen.containsKey(threadId)) continue
                    val body = c.getString(3) ?: ""
                    seen[threadId] = SmsThread(
                        threadId = threadId,
                        address = c.getString(2) ?: "",
                        snippet = body.replace('\n', ' ').take(140),
                        date = c.getLong(4),
                        count = 1,
                        name = null
                    )
                }
            }
        } catch (t: Throwable) {
            return emptyList()
        }
        return seen.values.toList()
    }

    fun messages(threadId: Long, limit: Int = 300): List<SmsMessage> {
        val out = ArrayList<SmsMessage>()
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE
        )
        try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI, projection,
                "${Telephony.Sms.THREAD_ID} = ?", arrayOf(threadId.toString()),
                "${Telephony.Sms.DATE} ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    out.add(
                        SmsMessage(
                            id = c.getLong(0),
                            threadId = c.getLong(1),
                            address = c.getString(2) ?: "",
                            body = c.getString(3) ?: "",
                            date = c.getLong(4),
                            type = c.getInt(5)
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            return emptyList()
        }
        return if (out.size > limit) out.subList(out.size - limit, out.size) else out
    }

    /** Which field a smart search looks at. ALL = body or address. */
    enum class SearchScope { ALL, CONTENT, NUMBER }

    /**
     * Smart search over the whole SMS store (not just the newest snippet per
     * thread, which is all [threads] keeps): message body and/or sender
     * number, optionally only messages at/after [sinceMillis]. Newest first.
     * Contact-name matching stays in the UI layer, which owns the contacts.
     */
    fun search(
        query: String,
        scope: SearchScope = SearchScope.ALL,
        sinceMillis: Long = 0L,
        limit: Int = 80
    ): List<SmsMessage> {
        val q = query.trim()
        if (q.isEmpty() && sinceMillis <= 0L) return emptyList()
        val like = "%" + q.replace("\\", "\\\\").replace("%", "\\%")
            .replace("_", "\\_") + "%"
        val clauses = ArrayList<String>()
        val args = ArrayList<String>()
        if (q.isNotEmpty()) {
            when (scope) {
                SearchScope.CONTENT -> {
                    clauses.add("${Telephony.Sms.BODY} LIKE ? ESCAPE '\\'")
                    args.add(like)
                }
                SearchScope.NUMBER -> {
                    clauses.add("${Telephony.Sms.ADDRESS} LIKE ? ESCAPE '\\'")
                    args.add(like)
                }
                SearchScope.ALL -> {
                    clauses.add(
                        "(${Telephony.Sms.BODY} LIKE ? ESCAPE '\\' OR " +
                            "${Telephony.Sms.ADDRESS} LIKE ? ESCAPE '\\')"
                    )
                    args.add(like); args.add(like)
                }
            }
        }
        if (sinceMillis > 0L) {
            clauses.add("${Telephony.Sms.DATE} >= ?")
            args.add(sinceMillis.toString())
        }
        return queryMessages(
            if (clauses.isEmpty()) null else clauses.joinToString(" AND "),
            if (args.isEmpty()) null else args.toTypedArray(),
            limit
        )
    }

    /** Newest messages across all threads, for the recent-activity feed. */
    fun recentMessages(limit: Int = 20): List<SmsMessage> =
        queryMessages(null, null, limit)

    /** Thread id of the newest message from/to [address], or -1. */
    fun threadIdForAddress(address: String): Long {
        val tail = com.lephono.bisto.core.Phones.tail(
            com.lephono.bisto.core.Phones.normalize(address)
        )
        if (tail.length < 7) return -1L
        return queryMessages(
            "${Telephony.Sms.ADDRESS} LIKE ?",
            arrayOf("%$tail"), 1
        ).firstOrNull()?.threadId ?: -1L
    }

    private fun queryMessages(
        selection: String?,
        args: Array<String>?,
        limit: Int
    ): List<SmsMessage> {
        val out = ArrayList<SmsMessage>()
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE
        )
        try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI, projection, selection, args,
                "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    out.add(
                        SmsMessage(
                            id = c.getLong(0),
                            threadId = c.getLong(1),
                            address = c.getString(2) ?: "",
                            body = c.getString(3) ?: "",
                            date = c.getLong(4),
                            type = c.getInt(5)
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
