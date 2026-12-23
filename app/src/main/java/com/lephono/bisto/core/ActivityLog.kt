package com.lephono.bisto.core

import java.util.Base64

/**
 * App-wide recent-activity entries (1.9.14): one small, local record of a
 * relevant thing the user did or received, plus just enough routing data to
 * *revisit* it later. Revisiting never repeats the action: a call entry
 * opens call details, a message opens its thread, a USSD entry restores the
 * code into the dialpad without running it, a note opens the note, and so on.
 *
 * Blocked numbers are excluded twice: callers do not record block actions,
 * and [visible] drops any entry whose number is currently blocked (a number
 * blocked after the activity happened must not resurface here either).
 *
 * Pure codec + list logic so it is unit-testable without Android.
 */
object ActivityLog {

    // Kinds (stored values; add, never rename).
    const val CALL = "call"
    const val MESSAGE = "message"
    const val USSD = "ussd"
    const val NOTE = "note"
    const val CONTACT = "contact"
    const val REMINDER = "reminder"
    const val MESSAGE_GROUP = "message_group"
    const val RELATIONSHIP = "relationship"
    const val FAMILY_TREE = "family_tree"
    const val CODES = "codes"
    const val SETTINGS = "settings"
    const val PHONE = "phone"

    // Revisit routes (stored values; add, never rename).
    const val ROUTE_CALL_DETAILS = "call_details"
    const val ROUTE_THREAD = "thread"
    const val ROUTE_PHONE_INPUT = "phone_input"
    const val ROUTE_NOTE = "note"
    const val ROUTE_CONTACT = "contact"
    const val ROUTE_MESSAGES_GROUPS = "messages_groups"
    const val ROUTE_FAMILY_TREE = "family_tree"
    const val ROUTE_CODES = "codes"
    const val ROUTE_SETTINGS = "settings"
    const val ROUTE_NONE = "none"

    const val MAX_ENTRIES = 300

    data class Entry(
        val id: String,
        val timeMillis: Long,
        val kind: String,
        val title: String,
        val subtitle: String = "",
        val route: String = ROUTE_NONE,
        /** Route argument: note id, contact lookup key, group id, … */
        val arg: String = "",
        val number: String = "",
        val threadId: Long = -1L,
        val callId: Long = -1L,
        val contactId: Long = -1L
    )

    /**
     * Prepend [entry], newest first, capped. A repeat of the same kind +
     * route + target within [dedupeWindowMs] replaces the older copy instead
     * of stacking (opening the same thread three times is one activity).
     */
    fun prepend(
        existing: List<Entry>,
        entry: Entry,
        dedupeWindowMs: Long = 10 * 60_000L
    ): List<Entry> {
        val kept = existing.filterNot { old ->
            old.kind == entry.kind && old.route == entry.route &&
                old.arg == entry.arg && old.number == entry.number &&
                old.threadId == entry.threadId && old.callId == entry.callId &&
                kotlin.math.abs(entry.timeMillis - old.timeMillis) <= dedupeWindowMs
        }
        return (listOf(entry) + kept)
            .sortedByDescending { it.timeMillis }
            .take(MAX_ENTRIES)
    }

    /** Drop entries for currently-blocked numbers; [blocked] is normalised. */
    fun visible(entries: List<Entry>, blocked: Set<String>): List<Entry> {
        if (blocked.isEmpty()) return entries
        return entries.filter { entry ->
            val norm = Phones.normalize(entry.number)
            norm.isEmpty() || norm !in blocked
        }
    }

    /**
     * Merge stored entries with derived ones (existing call log, SMS,
     * reminders, USSD history, notes) so the tab is useful on first open.
     * A derived entry that describes the same target at nearly the same
     * time as a stored one is dropped in favour of the stored copy.
     */
    fun merged(stored: List<Entry>, derived: List<Entry>): List<Entry> {
        fun sameTarget(a: Entry, b: Entry): Boolean =
            a.kind == b.kind &&
                ((a.callId > 0 && a.callId == b.callId) ||
                    (a.threadId > 0 && a.threadId == b.threadId &&
                        kotlin.math.abs(a.timeMillis - b.timeMillis) < 120_000L) ||
                    (a.arg.isNotBlank() && a.arg == b.arg &&
                        kotlin.math.abs(a.timeMillis - b.timeMillis) < 120_000L) ||
                    (a.number.isNotBlank() &&
                        Phones.normalize(a.number) == Phones.normalize(b.number) &&
                        kotlin.math.abs(a.timeMillis - b.timeMillis) < 120_000L))
        val extra = derived.filter { d -> stored.none { sameTarget(it, d) } }
        return (stored + extra).sortedByDescending { it.timeMillis }
            .take(MAX_ENTRIES)
    }

    // ---- Codec: one entry per line, tab-separated, text Base64url ----

    private val encoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder: Base64.Decoder = Base64.getUrlDecoder()

    private fun enc(s: String): String =
        encoder.encodeToString(s.toByteArray(Charsets.UTF_8))

    private fun dec(s: String): String = try {
        String(decoder.decode(s), Charsets.UTF_8)
    } catch (t: Throwable) {
        ""
    }

    fun encode(entries: List<Entry>): String =
        entries.take(MAX_ENTRIES).joinToString("\n") { e ->
            listOf(
                enc(e.id), e.timeMillis.toString(), enc(e.kind),
                enc(e.title), enc(e.subtitle), enc(e.route), enc(e.arg),
                enc(e.number), e.threadId.toString(), e.callId.toString(),
                e.contactId.toString()
            ).joinToString("\t")
        }

    fun decode(raw: String?): List<Entry> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val p = line.split("\t")
            if (p.size < 11) return@mapNotNull null
            val time = p[1].toLongOrNull() ?: return@mapNotNull null
            val kind = dec(p[2])
            if (kind.isBlank()) return@mapNotNull null
            Entry(
                id = dec(p[0]).ifBlank { "t$time" },
                timeMillis = time,
                kind = kind,
                title = dec(p[3]),
                subtitle = dec(p[4]),
                route = dec(p[5]).ifBlank { ROUTE_NONE },
                arg = dec(p[6]),
                number = dec(p[7]),
                threadId = p[8].toLongOrNull() ?: -1L,
                callId = p[9].toLongOrNull() ?: -1L,
                contactId = p[10].toLongOrNull() ?: -1L
            )
        }.sortedByDescending { it.timeMillis }.take(MAX_ENTRIES)
    }
}
