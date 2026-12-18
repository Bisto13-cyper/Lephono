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
}
