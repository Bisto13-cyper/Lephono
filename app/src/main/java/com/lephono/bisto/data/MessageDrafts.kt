package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.MessageSend
import com.lephono.bisto.core.PendingMessage
import com.lephono.bisto.core.SendFailure
import com.lephono.bisto.core.SendState

/**
 * Per-conversation composer drafts, persisted so typed text survives
 * recomposition, leaving the thread, rotation and process death. Keyed by
 * [MessageSend.draftKey]; cleared only after a send is accepted.
 */
object MessageDrafts {

    private fun prefs(context: Context) =
        context.getSharedPreferences("lephono_message_drafts", Context.MODE_PRIVATE)

    fun get(context: Context, threadId: Long, address: String): String =
        prefs(context).getString(MessageSend.draftKey(threadId, address), "") ?: ""

    fun put(context: Context, threadId: Long, address: String, draft: String) {
        val key = MessageSend.draftKey(threadId, address)
        val edit = prefs(context).edit()
        if (draft.isEmpty()) edit.remove(key) else edit.putString(key, draft)
        edit.apply()
    }

    fun clear(context: Context, threadId: Long, address: String) {
        prefs(context).edit()
            .remove(MessageSend.draftKey(threadId, address))
            .apply()
    }

    fun hasDraft(context: Context, threadId: Long, address: String): Boolean =
        get(context, threadId, address).isNotEmpty()

    /** Every saved draft by its storage key (Backup v5). */
    fun all(context: Context): Map<String, String> =
        prefs(context).all.entries
            .mapNotNull { (key, value) ->
                (value as? String)?.takeIf { it.isNotEmpty() }?.let { key to it }
            }
            .toMap()

    /** Merge restored drafts over current ones, same key wins (Backup v5). */
    fun restoreAll(context: Context, drafts: Map<String, String>): Int {
        val edit = prefs(context).edit()
        var count = 0
        for ((key, text) in drafts) {
            if (key.isBlank() || text.isEmpty()) continue
            edit.putString(key, text)
            count++
        }
        edit.apply()
        return count
    }

    /** Thread ids with a saved draft, for a draft badge in the list. */
    fun draftThreadIds(context: Context): Set<Long> =
        prefs(context).all.entries
            .filter { (it.value as? String)?.isNotEmpty() == true }
            .mapNotNull { it.key.removePrefix("t:").toLongOrNull() }
            .toSet()

    /** Normalised addresses with a draft but no provider thread yet. */
    fun draftAddresses(context: Context): Set<String> =
        prefs(context).all.entries
            .filter { (it.value as? String)?.isNotEmpty() == true }
            .mapNotNull {
                if (it.key.startsWith("a:")) it.key.drop(2) else null
            }
            .toSet()
}

/**
 * Local record of outgoing messages Lephono sent, persisted across process
 * death. This is what keeps a sent bubble visible when the Telephony
 * provider write was refused (not the default SMS app) and what carries
 * the Sending/Sent/Failed state + failure reason the provider has no
 * columns for. Records are pruned once Sent and old; Failed records are
 * kept until retried or edited away so they can never silently vanish.
 */
object OutgoingMessages {

    private const val MAX = 100
    private const val KEEP_SENT_MS = 7L * 24 * 60 * 60 * 1000

    private fun prefs(context: Context) =
        context.getSharedPreferences("lephono_outgoing_messages", Context.MODE_PRIVATE)

    @Synchronized
    fun all(context: Context): List<PendingMessage> {
        val now = System.currentTimeMillis()
        return (prefs(context).getStringSet("records", emptySet()) ?: emptySet())
            .mapNotNull { decode(it) }
            .map { MessageSend.settleStale(it, now) }
            .sortedBy { it.date }
    }

    fun forThread(context: Context, threadId: Long, address: String): List<PendingMessage> {
        val tail = com.lephono.bisto.core.Phones.tail(
            com.lephono.bisto.core.Phones.normalize(address)
        )
        return all(context).filter { record ->
            (threadId > 0 && record.threadId == threadId) ||
                (tail.length >= 7 &&
                    com.lephono.bisto.core.Phones.tail(
                        com.lephono.bisto.core.Phones.normalize(record.address)
                    ) == tail)
        }
    }

    fun get(context: Context, clientId: String): PendingMessage? =
        all(context).firstOrNull { it.clientId == clientId }

    @Synchronized
    fun put(context: Context, record: PendingMessage) {
        val now = System.currentTimeMillis()
        val kept = all(context)
            .filter { it.clientId != record.clientId }
            .filter {
                it.state != SendState.SENT || now - it.date <= KEEP_SENT_MS
            }
        save(context, (kept + record).sortedBy { it.date }.takeLast(MAX))
    }

    @Synchronized
    fun remove(context: Context, clientId: String) {
        save(context, all(context).filter { it.clientId != clientId })
    }

    /**
     * Apply an asynchronous sentIntent result. Returns the updated record,
     * or null when the clientId is unknown (spoofed/legacy broadcast) or
     * the result was stale/terminal and changed nothing.
     */
    @Synchronized
    fun applyPartResult(
        context: Context,
        clientId: String,
        attempt: Int,
        resultCode: Int
    ): PendingMessage? {
        val current = get(context, clientId) ?: return null
        val updated = MessageSend.applyPartResult(current, attempt, resultCode)
        if (updated == current) return null
        put(context, updated)
        return updated
    }

    /**
     * Apply a delivery-report result. Returns the updated record, or null
     * when unknown/stale/not-yet-sent/already-delivered — so the receiver
     * only stamps the provider row on a real confirmation.
     */
    @Synchronized
    fun applyDeliveryResult(
        context: Context,
        clientId: String,
        attempt: Int,
        resultCode: Int
    ): PendingMessage? {
        val current = get(context, clientId) ?: return null
        val updated = MessageSend.applyDeliveryResult(
            current, attempt, resultCode, System.currentTimeMillis()
        )
        if (updated == current) return null
        put(context, updated)
        return updated
    }

    private fun save(context: Context, records: List<PendingMessage>) {
        prefs(context).edit()
            .putStringSet("records", records.map { encode(it) }.toSet())
            .apply()
    }

    // Tab-separated with %-escaping, same lightweight pattern as
    // RecentActivityLog; bodies may contain tabs/newlines/percent signs.
    private fun esc(s: String): String = s
        .replace("%", "%25").replace("\t", "%09")
        .replace("\n", "%0A").replace("\r", "%0D")

    private fun unesc(s: String): String = s
        .replace("%09", "\t").replace("%0A", "\n")
        .replace("%0D", "\r").replace("%25", "%")

    private fun encode(r: PendingMessage): String = listOf(
        esc(r.clientId),
        r.threadId.toString(),
        esc(r.address),
        esc(r.body),
        r.date.toString(),
        r.state.name,
        r.failure?.name ?: "",
        r.providerId.toString(),
        r.attempt.toString(),
        r.partsTotal.toString(),
        r.partsOk.toString(),
        // Appended 1.9.19; older records decode with defaults below.
        r.subscriptionId.toString(),
        r.partsDelivered.toString(),
        r.deliveredAt.toString()
    ).joinToString("\t")

    private fun decode(line: String): PendingMessage? {
        val p = line.split("\t")
        if (p.size < 11) return null
        return PendingMessage(
            clientId = unesc(p[0]),
            threadId = p[1].toLongOrNull() ?: -1L,
            address = unesc(p[2]),
            body = unesc(p[3]),
            date = p[4].toLongOrNull() ?: return null,
            state = SendState.entries.firstOrNull { it.name == p[5] }
                ?: SendState.FAILED,
            failure = SendFailure.entries.firstOrNull { it.name == p[6] },
            providerId = p[7].toLongOrNull() ?: -1L,
            attempt = p[8].toIntOrNull() ?: 1,
            partsTotal = p[9].toIntOrNull() ?: 1,
            partsOk = p[10].toIntOrNull() ?: 0,
            subscriptionId = p.getOrNull(11)?.toIntOrNull() ?: -1,
            partsDelivered = p.getOrNull(12)?.toIntOrNull() ?: 0,
            deliveredAt = p.getOrNull(13)?.toLongOrNull() ?: 0L
        )
    }
}
