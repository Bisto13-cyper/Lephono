package com.lephono.bisto.data

import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import com.lephono.bisto.core.MessageSearch
import com.lephono.bisto.core.SmsMessage
import com.lephono.bisto.core.SmsThread
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Instant in-process signal that the SMS store changed (1.9.19). The
 * receiver, sender, status receiver and delete/mark-read paths emit here
 * the moment they write, so an open conversation/list refreshes without
 * polling. UI: collect [changes] and re-query; [SmsRepo.observeProvider]
 * additionally catches writes by other apps (when Lephono is not the
 * default SMS app the platform/another app writes the store).
 */
object SmsEvents {

    enum class Kind { INCOMING, OUTGOING, STATUS, DELETED, READ, OTHER }

    data class Change(
        val kind: Kind,
        val threadId: Long = -1L,
        val messageId: Long = -1L,
        val address: String = ""
    )

    private val _changes = MutableSharedFlow<Change>(extraBufferCapacity = 64)
    val changes: SharedFlow<Change> = _changes.asSharedFlow()

    fun emit(change: Change) {
        _changes.tryEmit(change)
    }
}

class SmsRepo(private val context: Context) {

    // SUBSCRIPTION_ID ("sub_id") is a public provider column, but a few OEM
    // providers reject unknown columns outright; every query/insert retries
    // once without it rather than returning nothing.
    private val fullProjection = arrayOf(
        Telephony.Sms._ID,
        Telephony.Sms.THREAD_ID,
        Telephony.Sms.ADDRESS,
        Telephony.Sms.BODY,
        Telephony.Sms.DATE,
        Telephony.Sms.TYPE,
        Telephony.Sms.READ,
        Telephony.Sms.DATE_SENT,
        Telephony.Sms.STATUS,
        Telephony.Sms.SUBSCRIPTION_ID
    )
    private val basicProjection = fullProjection.dropLast(1).toTypedArray()

    private fun readRow(c: android.database.Cursor, sims: Map<Long, Int>): SmsMessage {
        val id = c.getLong(0)
        val providerSub = if (c.columnCount > 9 && !c.isNull(9)) c.getInt(9) else -1
        return SmsMessage(
            id = id,
            threadId = c.getLong(1),
            address = c.getString(2) ?: "",
            body = c.getString(3) ?: "",
            date = c.getLong(4),
            type = c.getInt(5),
            read = c.getInt(6) != 0,
            dateSent = if (c.isNull(7)) 0L else c.getLong(7),
            status = if (c.isNull(8)) -1 else c.getInt(8),
            // Provider column first; Lephono's own capture only fills gaps.
            subscriptionId = if (providerSub >= 0) providerSub
            else sims[id] ?: -1
        )
    }

    private fun query(
        selection: String?,
        args: Array<String>?,
        sortOrder: String,
        limit: Int
    ): List<SmsMessage> {
        val sims = try {
            MessageMetaStore.simMap(context)
        } catch (t: Throwable) {
            emptyMap()
        }
        for (projection in listOf(fullProjection, basicProjection)) {
            try {
                val out = ArrayList<SmsMessage>()
                context.contentResolver.query(
                    Telephony.Sms.CONTENT_URI, projection, selection, args, sortOrder
                )?.use { c ->
                    while (c.moveToNext() && out.size < limit) {
                        out.add(readRow(c, sims))
                    }
                }
                return out
            } catch (t: Throwable) {
                // Retry without the subscription column; a second failure
                // (no READ_SMS etc.) honestly returns empty below.
            }
        }
        return emptyList()
    }

    /**
     * Conversation list, newest first, with real per-thread counts and
     * unread counts (the old version reported count = 1 for every thread).
     * Scans at most [scanCap] newest rows; counts are exact within that.
     */
    fun threads(limit: Int = 200, scanCap: Int = 5000): List<SmsThread> {
        val rows = query(null, null, "${Telephony.Sms.DATE} DESC", scanCap)
        val order = LinkedHashMap<Long, SmsThread>()
        val counts = HashMap<Long, Int>()
        val unread = HashMap<Long, Int>()
        for (row in rows) {
            counts[row.threadId] = (counts[row.threadId] ?: 0) + 1
            if (!row.read && row.type == Telephony.Sms.MESSAGE_TYPE_INBOX) {
                unread[row.threadId] = (unread[row.threadId] ?: 0) + 1
            }
            if (!order.containsKey(row.threadId)) {
                order[row.threadId] = SmsThread(
                    threadId = row.threadId,
                    address = row.address,
                    snippet = row.body.replace('\n', ' ').take(140),
                    date = row.date,
                    count = 1,
                    name = null,
                    lastType = row.type,
                    lastSubscriptionId = row.subscriptionId
                )
            }
        }
        return order.values.take(limit).map { thread ->
            thread.copy(
                count = counts[thread.threadId] ?: 1,
                unreadCount = unread[thread.threadId] ?: 0
            )
        }
    }

    fun messages(threadId: Long, limit: Int = 300): List<SmsMessage> {
        // Newest [limit] rows, returned oldest-first for display. Querying
        // DESC with a cap avoids loading a huge thread just to trim it.
        val rows = query(
            "${Telephony.Sms.THREAD_ID} = ?", arrayOf(threadId.toString()),
            "${Telephony.Sms.DATE} DESC, ${Telephony.Sms._ID} DESC", limit
        )
        return rows.reversed()
    }

    fun messageById(providerId: Long): SmsMessage? =
        if (providerId <= 0) null else query(
            "${Telephony.Sms._ID} = ?", arrayOf(providerId.toString()),
            "${Telephony.Sms.DATE} DESC", 1
        ).firstOrNull()

    /** Unread inbox count, whole store or one thread. */
    fun unreadCount(threadId: Long = -1L): Int {
        val selection = if (threadId > 0) {
            "${Telephony.Sms.TYPE} = ? AND ${Telephony.Sms.READ} = 0 AND " +
                "${Telephony.Sms.THREAD_ID} = ?"
        } else {
            "${Telephony.Sms.TYPE} = ? AND ${Telephony.Sms.READ} = 0"
        }
        val args = if (threadId > 0) {
            arrayOf(
                Telephony.Sms.MESSAGE_TYPE_INBOX.toString(), threadId.toString()
            )
        } else {
            arrayOf(Telephony.Sms.MESSAGE_TYPE_INBOX.toString())
        }
        return try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID),
                selection, args, null
            )?.use { it.count } ?: 0
        } catch (t: Throwable) {
            0
        }
    }

    /** Unread inbox messages of a thread, oldest first (notification style). */
    fun unreadMessages(threadId: Long, limit: Int = 5): List<SmsMessage> =
        if (threadId <= 0) emptyList() else query(
            "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.TYPE} = ? AND " +
                "${Telephony.Sms.READ} = 0",
            arrayOf(
                threadId.toString(),
                Telephony.Sms.MESSAGE_TYPE_INBOX.toString()
            ),
            "${Telephony.Sms.DATE} DESC, ${Telephony.Sms._ID} DESC", limit
        ).reversed()

    /**
     * Mark a thread read in the provider. Returns rows changed, or -1 when
     * the write was refused (not the default SMS app: only it may write).
     * The UI must not claim read state the provider rejected.
     */
    fun markThreadRead(threadId: Long): Int {
        if (threadId <= 0) return 0
        val values = ContentValues().apply {
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
        }
        return try {
            val rows = context.contentResolver.update(
                Telephony.Sms.CONTENT_URI, values,
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0",
                arrayOf(threadId.toString())
            )
            if (rows > 0) {
                SmsEvents.emit(
                    SmsEvents.Change(SmsEvents.Kind.READ, threadId = threadId)
                )
            }
            rows
        } catch (t: Throwable) {
            -1
        }
    }

    fun markMessageRead(providerId: Long): Int {
        if (providerId <= 0) return 0
        val values = ContentValues().apply {
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
        }
        return try {
            context.contentResolver.update(
                Telephony.Sms.CONTENT_URI, values,
                "${Telephony.Sms._ID} = ?", arrayOf(providerId.toString())
            )
        } catch (t: Throwable) {
            -1
        }
    }

    /**
     * Store an incoming text as the default SMS app must (while Lephono
     * holds ROLE_SMS the platform writes nothing itself). [date] is the
     * receive time, [dateSent] the SMSC timestamp. Returns the new row id,
     * or -1 when the provider refused (not the default SMS app).
     */
    fun insertIncoming(
        address: String,
        body: String,
        date: Long,
        dateSent: Long,
        subscriptionId: Int = -1
    ): Long {
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, date)
            if (dateSent > 0) put(Telephony.Sms.DATE_SENT, dateSent)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_NONE)
            if (subscriptionId >= 0) {
                put(Telephony.Sms.SUBSCRIPTION_ID, subscriptionId)
            }
        }
        val id = insertWithFallback(Telephony.Sms.Inbox.CONTENT_URI, values)
        if (id > 0 && subscriptionId >= 0) {
            MessageMetaStore.recordSim(context, id, subscriptionId)
        }
        return id
    }

    /**
     * Id of an identical inbox row already stored (same sender, body and
     * SMSC timestamp, received within [windowMs]) — the redelivery guard so
     * a repeated SMS_DELIVER broadcast never duplicates a message or its
     * notification. -1 when there is none.
     */
    fun findRecentIncoming(
        address: String,
        body: String,
        dateSent: Long,
        windowMs: Long = 2 * 60 * 1000L
    ): Long {
        if (dateSent <= 0) return -1L
        val rows = query(
            "${Telephony.Sms.ADDRESS} = ? AND ${Telephony.Sms.TYPE} = ? AND " +
                "${Telephony.Sms.DATE_SENT} = ?",
            arrayOf(
                address, Telephony.Sms.MESSAGE_TYPE_INBOX.toString(),
                dateSent.toString()
            ),
            "${Telephony.Sms.DATE} DESC", 5
        )
        val now = System.currentTimeMillis()
        return rows.firstOrNull {
            it.body == body && kotlin.math.abs(now - it.date) <= windowMs
        }?.id ?: -1L
    }

    /**
     * Write an outgoing message into the Telephony provider (1.9.18).
     * SmsManager alone never stores anything: while Lephono holds the SMS
     * role the platform does not write sent messages either, so without
     * this insert a sent text vanished on the next thread refresh.
     * Returns the provider row id, or -1 when the write was refused
     * (not the default SMS app) — callers keep a local record then.
     * [type] is a Telephony.Sms.MESSAGE_TYPE_* (OUTBOX while sending).
     */
    fun insertOutgoing(
        address: String,
        body: String,
        date: Long,
        type: Int,
        subscriptionId: Int = -1
    ): Long {
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, date)
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
            put(Telephony.Sms.TYPE, type)
            put(
                Telephony.Sms.STATUS,
                if (type == Telephony.Sms.MESSAGE_TYPE_FAILED) {
                    Telephony.Sms.STATUS_FAILED
                } else {
                    Telephony.Sms.STATUS_PENDING
                }
            )
            if (subscriptionId >= 0) {
                put(Telephony.Sms.SUBSCRIPTION_ID, subscriptionId)
            }
        }
        val id = insertWithFallback(Telephony.Sms.CONTENT_URI, values)
        if (id > 0 && subscriptionId >= 0) {
            MessageMetaStore.recordSim(context, id, subscriptionId)
        }
        return id
    }

    private fun insertWithFallback(uri: Uri, values: ContentValues): Long {
        fun attempt(v: ContentValues): Long = try {
            context.contentResolver.insert(uri, v)
                ?.lastPathSegment?.toLongOrNull() ?: -1L
        } catch (t: Throwable) {
            -1L
        }
        val first = attempt(values)
        if (first > 0 || !values.containsKey(Telephony.Sms.SUBSCRIPTION_ID)) {
            return first
        }
        // Provider rejected the subscription column: store without it; the
        // SIM is still captured in MessageMetaStore by the caller.
        val stripped = ContentValues(values).apply {
            remove(Telephony.Sms.SUBSCRIPTION_ID)
        }
        return attempt(stripped)
    }

    /**
     * Move an outgoing row between OUTBOX / SENT / FAILED. Best effort.
     * STATUS follows honestly: SENT without a delivery report is
     * STATUS_NONE (not COMPLETE — that is reserved for a confirmed
     * delivery report, see [markDelivered]).
     */
    fun updateOutgoingType(providerId: Long, type: Int, date: Long? = null) {
        if (providerId <= 0) return
        val values = ContentValues().apply {
            put(Telephony.Sms.TYPE, type)
            put(
                Telephony.Sms.STATUS,
                when (type) {
                    Telephony.Sms.MESSAGE_TYPE_SENT -> Telephony.Sms.STATUS_NONE
                    Telephony.Sms.MESSAGE_TYPE_FAILED -> Telephony.Sms.STATUS_FAILED
                    else -> Telephony.Sms.STATUS_PENDING
                }
            )
            if (date != null) put(Telephony.Sms.DATE, date)
        }
        try {
            context.contentResolver.update(
                Telephony.Sms.CONTENT_URI, values,
                "${Telephony.Sms._ID} = ?", arrayOf(providerId.toString())
            )
        } catch (t: Throwable) {
            // Not the default SMS app: the local record still carries state.
        }
    }

    /**
     * Stamp a provider row delivery-confirmed. Called only from a delivery
     * report RESULT_OK — never inferred from Sent. Returns rows changed,
     * -1 when the provider refused the write.
     */
    fun markDelivered(providerId: Long): Int {
        if (providerId <= 0) return 0
        val values = ContentValues().apply {
            put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_COMPLETE)
        }
        return try {
            context.contentResolver.update(
                Telephony.Sms.CONTENT_URI, values,
                "${Telephony.Sms._ID} = ?", arrayOf(providerId.toString())
            )
        } catch (t: Throwable) {
            -1
        }
    }

    /**
     * Delete one provider row. True only when a row was really deleted;
     * false when it was already gone or the provider refused (not the
     * default SMS app) — the UI must report that, not pretend success.
     * Star/pin/SIM metadata for the row is dropped with it.
     */
    fun deleteMessage(providerId: Long): Boolean {
        if (providerId <= 0) return false
        val rows = try {
            context.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms._ID} = ?", arrayOf(providerId.toString())
            )
        } catch (t: Throwable) {
            -1
        }
        if (rows > 0) {
            MessageMetaStore.forgetMessages(context, listOf(providerId))
            SmsEvents.emit(
                SmsEvents.Change(SmsEvents.Kind.DELETED, messageId = providerId)
            )
        }
        return rows > 0
    }

    /** Delete several rows; returns how many were really deleted (-1 = refused). */
    fun deleteMessages(providerIds: Collection<Long>): Int {
        val ids = providerIds.filter { it > 0 }.distinct()
        if (ids.isEmpty()) return 0
        val rows = try {
            context.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms._ID} IN (${ids.joinToString(",") { "?" }})",
                ids.map { it.toString() }.toTypedArray()
            )
        } catch (t: Throwable) {
            -1
        }
        if (rows > 0) {
            MessageMetaStore.forgetMessages(context, ids)
            SmsEvents.emit(SmsEvents.Change(SmsEvents.Kind.DELETED))
        }
        return rows
    }

    /**
     * Delete a whole conversation from the provider. Returns rows deleted,
     * 0 when the thread was already empty, -1 when refused (not the default
     * SMS app). This is a real provider delete, unlike ConversationMeta
     * archiving which only hides.
     */
    fun deleteConversation(threadId: Long): Int {
        if (threadId <= 0) return 0
        val ids = messages(threadId, limit = 5000).map { it.id }
        val rows = try {
            context.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms.THREAD_ID} = ?", arrayOf(threadId.toString())
            )
        } catch (t: Throwable) {
            -1
        }
        if (rows > 0) {
            MessageMetaStore.forgetMessages(context, ids)
            MessageMetaStore.setMuted(context, threadId, false)
            SmsEvents.emit(
                SmsEvents.Change(SmsEvents.Kind.DELETED, threadId = threadId)
            )
        }
        return rows
    }

    /** Which field a smart search looks at. */
    enum class SearchScope { ALL, CONTENT, NUMBER, OTP, LINK, STARRED }

    /**
     * Smart search over the whole SMS store (not just the newest snippet per
     * thread, which is all [threads] keeps): message body and/or sender
     * number, one-time codes, links, or starred messages (via
     * MessageMetaStore), optionally bounded to [[sinceMillis], [untilMillis])
     * and/or one [threadId]. Newest first. Contact-name matching stays in
     * the UI layer, which owns the contacts. OTP/LINK with an empty query
     * lists every code/link message; with a query it also matches the text.
     */
    fun search(
        query: String,
        scope: SearchScope = SearchScope.ALL,
        sinceMillis: Long = 0L,
        limit: Int = 80,
        untilMillis: Long = 0L,
        threadId: Long = -1L
    ): List<SmsMessage> {
        val q = query.trim()
        if (q.isEmpty() && sinceMillis <= 0L && untilMillis <= 0L &&
            scope != SearchScope.OTP && scope != SearchScope.LINK &&
            scope != SearchScope.STARRED
        ) {
            return emptyList()
        }
        if (scope == SearchScope.STARRED) {
            val ids = MessageMetaStore.starredProviderIds(context)
            if (ids.isEmpty()) return emptyList()
            val rows = query(
                "${Telephony.Sms._ID} IN (${ids.joinToString(",") { "?" }})",
                ids.map { it.toString() }.toTypedArray(),
                "${Telephony.Sms.DATE} DESC, ${Telephony.Sms._ID} DESC",
                ids.size
            )
            return rows.filter { row ->
                inRange(row, sinceMillis, untilMillis, threadId) &&
                    (q.isEmpty() || row.body.contains(q, ignoreCase = true) ||
                        MessageSearch.numberMatches(row.address, q))
            }.take(limit)
        }

        val clauses = ArrayList<String>()
        val args = ArrayList<String>()
        // OTP/LINK/NUMBER are refined in Kotlin (regex / digit matching the
        // provider LIKE cannot express), so they scan a wider candidate set.
        val refine = scope == SearchScope.OTP || scope == SearchScope.LINK ||
            scope == SearchScope.NUMBER
        if (q.isNotEmpty() && !refine) {
            val like = "%" + q.replace("\\", "\\\\").replace("%", "\\%")
                .replace("_", "\\_") + "%"
            when (scope) {
                SearchScope.CONTENT -> {
                    clauses.add("${Telephony.Sms.BODY} LIKE ? ESCAPE '\\'")
                    args.add(like)
                }
                else -> {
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
        if (untilMillis > 0L) {
            clauses.add("${Telephony.Sms.DATE} < ?")
            args.add(untilMillis.toString())
        }
        if (threadId > 0) {
            clauses.add("${Telephony.Sms.THREAD_ID} = ?")
            args.add(threadId.toString())
        }
        val candidates = query(
            if (clauses.isEmpty()) null else clauses.joinToString(" AND "),
            if (args.isEmpty()) null else args.toTypedArray(),
            "${Telephony.Sms.DATE} DESC, ${Telephony.Sms._ID} DESC",
            if (refine) maxOf(limit * 20, 1000) else limit
        )
        if (!refine) return candidates
        return candidates.filter { row ->
            when (scope) {
                SearchScope.OTP -> MessageSearch.hasOtp(row.body) &&
                    (q.isEmpty() || row.body.contains(q, ignoreCase = true) ||
                        MessageSearch.otpCode(row.body) == q)
                SearchScope.LINK -> MessageSearch.hasLink(row.body) &&
                    (q.isEmpty() || row.body.contains(q, ignoreCase = true))
                SearchScope.NUMBER -> MessageSearch.numberMatches(row.address, q)
                else -> true
            }
        }.take(limit)
    }

    private fun inRange(
        row: SmsMessage,
        sinceMillis: Long,
        untilMillis: Long,
        threadId: Long
    ): Boolean =
        (sinceMillis <= 0 || row.date >= sinceMillis) &&
            (untilMillis <= 0 || row.date < untilMillis) &&
            (threadId <= 0 || row.threadId == threadId)

    /** Messages in a date range, newest first (date-filtered browsing). */
    fun messagesBetween(
        sinceMillis: Long,
        untilMillis: Long,
        limit: Int = 200
    ): List<SmsMessage> = search(
        "", SearchScope.ALL, sinceMillis, limit, untilMillis
    )

    /** Newest messages across all threads, for the recent-activity feed. */
    fun recentMessages(limit: Int = 20): List<SmsMessage> =
        query(
            null, null,
            "${Telephony.Sms.DATE} DESC, ${Telephony.Sms._ID} DESC", limit
        )

    /** Thread id of the newest message from/to [address], or -1. */
    fun threadIdForAddress(address: String): Long {
        val tail = com.lephono.bisto.core.Phones.tail(
            com.lephono.bisto.core.Phones.normalize(address)
        )
        if (tail.length < 7) {
            // Short codes / alphanumeric senders: exact address match.
            return query(
                "${Telephony.Sms.ADDRESS} = ?", arrayOf(address),
                "${Telephony.Sms.DATE} DESC", 1
            ).firstOrNull()?.threadId ?: -1L
        }
        return query(
            "${Telephony.Sms.ADDRESS} LIKE ?",
            arrayOf("%$tail"),
            "${Telephony.Sms.DATE} DESC", 1
        ).firstOrNull()?.threadId ?: -1L
    }

    /**
     * Watch the provider itself for writes by anyone (the platform or
     * another SMS app when Lephono is not the default). Returns the
     * observer to pass to [stopObservingProvider]; callbacks arrive on the
     * main thread. Pair with [SmsEvents] for Lephono's own writes, which
     * this also sees — debounce refreshes in the UI.
     */
    fun observeProvider(onChange: () -> Unit): ContentObserver {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                onChange()
            }
        }
        try {
            context.contentResolver.registerContentObserver(
                Telephony.Sms.CONTENT_URI, true, observer
            )
        } catch (t: Throwable) {
            // No READ_SMS: observer simply never fires.
        }
        return observer
    }

    fun stopObservingProvider(observer: ContentObserver) {
        try {
            context.contentResolver.unregisterContentObserver(observer)
        } catch (t: Throwable) {
        }
    }
}
