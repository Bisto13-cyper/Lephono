package com.lephono.bisto.core

/**
 * 1.9.28 item 8: unknown-caller reputation from the owner's OWN data
 * only — their call history and blocklist. No network, no shared spam
 * database, no INTERNET: the label always means "based on your history
 * with this number", and the UI must say so.
 *
 * Pure and explainable: [assess] returns a 0..100 score, a coarse
 * [Label], and the [Reason]s (with counts) that moved the score, so
 * the UI can show *why* instead of a bare verdict. A saved contact is
 * never scored down; a blocked number is simply [Label.BLOCKED].
 */
object CallerReputation {

    // CallLog.Calls.TYPE_* values, mirrored so core stays Android-free.
    const val TYPE_INCOMING = 1
    const val TYPE_OUTGOING = 2
    const val TYPE_MISSED = 3
    const val TYPE_VOICEMAIL = 4
    const val TYPE_REJECTED = 5
    const val TYPE_BLOCKED = 6
    const val TYPE_ANSWERED_EXTERNALLY = 7

    enum class Label {
        /** Saved contact: reputation does not apply. */
        CONTACT,

        /** On the owner's blocklist. */
        BLOCKED,

        /** No history with this number at all. */
        UNKNOWN,

        /** History looks like nuisance/spam behaviour. */
        LIKELY_NUISANCE,

        /** Some warning signs, not conclusive. */
        SUSPICIOUS,

        /** Ordinary two-way history. */
        FAMILIAR,

        /** Long, regular two-way history. */
        REGULAR
    }

    enum class Reason {
        BLOCKED_BY_YOU,
        YOU_CALLED_THEM,
        YOU_TALKED,
        THEY_LEFT_VOICEMAIL,
        MISSED_CALLS,
        YOU_REJECTED,
        VERY_SHORT_CALLS,
        CALL_BURST,
        NEVER_ANSWERED,
        NO_HISTORY
    }

    data class Event(
        val type: Int,
        val dateMillis: Long,
        val durationSeconds: Long
    )

    data class Assessment(
        val score: Int,
        val label: Label,
        /** Reason -> how many events support it, strongest first. */
        val reasons: List<Pair<Reason, Int>>,
        val totalCalls: Int,
        val lastCallMillis: Long
    ) {
        /** Worth surfacing on an incoming call / history row. */
        val noteworthy: Boolean
            get() = label == Label.BLOCKED ||
                label == Label.LIKELY_NUISANCE ||
                label == Label.SUSPICIOUS
    }

    private const val DAY_MS = 24L * 60 * 60 * 1000

    /**
     * Same-number test for history matching: exact normalised equality,
     * or one side a >=9-digit suffix of the other (national vs
     * international form — the blocklist's rule, kept identical so the
     * two surfaces never disagree about which rows belong to a number).
     */
    fun sameNumber(a: String, b: String): Boolean {
        val da = Phones.digits(Phones.normalize(a))
        val db = Phones.digits(Phones.normalize(b))
        if (da.isEmpty() || db.isEmpty()) return false
        if (da == db) return true
        if (da.length < 9 || db.length < 9) return false
        return da.endsWith(db) || db.endsWith(da)
    }

    /** [rows] belonging to [number], as reputation [Event]s. */
    fun eventsFor(number: String, rows: List<CallRow>): List<Event> =
        rows.filter { sameNumber(number, it.number) }
            .map { Event(it.type, it.date, it.duration) }

    fun assess(
        number: String,
        rows: List<CallRow>,
        blocked: Boolean,
        isContact: Boolean,
        nowMillis: Long
    ): Assessment = assessEvents(
        eventsFor(number, rows), blocked, isContact, nowMillis
    )

    /**
     * Score [events] (already filtered to one number).
     *
     * Starts at 50 (no opinion). Two-way contact is the strongest
     * positive; repeated missed/rejected/very-short calls and bursts
     * are the negatives. Every contribution is capped so one behaviour
     * cannot drown the rest, and the result is clamped to 0..100.
     */
    fun assessEvents(
        events: List<Event>,
        blocked: Boolean,
        isContact: Boolean,
        nowMillis: Long
    ): Assessment {
        val last = events.maxOfOrNull { it.dateMillis } ?: 0L
        if (isContact) {
            return Assessment(100, Label.CONTACT, emptyList(), events.size, last)
        }
        if (blocked) {
            return Assessment(
                0, Label.BLOCKED,
                listOf(Reason.BLOCKED_BY_YOU to 1), events.size, last
            )
        }
        if (events.isEmpty()) {
            return Assessment(
                50, Label.UNKNOWN,
                listOf(Reason.NO_HISTORY to 0), 0, 0L
            )
        }

        val outgoing = events.count { it.type == TYPE_OUTGOING }
        val talked = events.count {
            (it.type == TYPE_INCOMING ||
                it.type == TYPE_ANSWERED_EXTERNALLY) &&
                it.durationSeconds >= 10
        }
        val voicemail = events.count { it.type == TYPE_VOICEMAIL }
        val missed = events.count { it.type == TYPE_MISSED }
        val rejected = events.count {
            it.type == TYPE_REJECTED || it.type == TYPE_BLOCKED
        }
        val veryShort = events.count {
            it.type == TYPE_INCOMING && it.durationSeconds in 1..3
        }
        val incomingish = events.count {
            it.type == TYPE_INCOMING || it.type == TYPE_MISSED ||
                it.type == TYPE_REJECTED
        }
        val burst = maxInWindow(events, DAY_MS)

        var score = 50
        score += minOf(outgoing, 5) * 8          // you call them: +40 max
        score += minOf(talked, 5) * 7            // real conversations: +35
        score += minOf(voicemail, 2) * 4         // left a message: +8
        score -= minOf(missed, 6) * 5            // never picked up: -30
        score -= minOf(rejected, 4) * 8          // you keep rejecting: -32
        score -= minOf(veryShort, 4) * 4         // 1-3s answered: -16
        if (burst >= 5) score -= 15              // >=5 calls in a day
        if (incomingish >= 3 && outgoing == 0 && talked == 0) {
            score -= 12                          // one-way, never engaged
        }
        // A long silence after a bad patch softens, never erases: +5
        // when the last call is over 180 days ago and score is low.
        if (score < 50 && last > 0 && nowMillis - last > 180 * DAY_MS) {
            score += 5
        }
        score = score.coerceIn(0, 100)

        val label = when {
            score < 25 -> Label.LIKELY_NUISANCE
            score < 45 -> Label.SUSPICIOUS
            score >= 85 -> Label.REGULAR
            score >= 62 -> Label.FAMILIAR
            // History exists but proves little either way.
            else -> Label.UNKNOWN
        }

        val reasons = ArrayList<Pair<Reason, Int>>()
        if (rejected > 0) reasons += Reason.YOU_REJECTED to rejected
        if (burst >= 5) reasons += Reason.CALL_BURST to burst
        if (incomingish >= 3 && outgoing == 0 && talked == 0) {
            reasons += Reason.NEVER_ANSWERED to incomingish
        }
        if (missed > 0) reasons += Reason.MISSED_CALLS to missed
        if (veryShort > 0) reasons += Reason.VERY_SHORT_CALLS to veryShort
        if (outgoing > 0) reasons += Reason.YOU_CALLED_THEM to outgoing
        if (talked > 0) reasons += Reason.YOU_TALKED to talked
        if (voicemail > 0) reasons += Reason.THEY_LEFT_VOICEMAIL to voicemail
        return Assessment(score, label, reasons, events.size, last)
    }

    /** Most events inside any [windowMs] span (burst detection). */
    fun maxInWindow(events: List<Event>, windowMs: Long): Int {
        if (events.isEmpty()) return 0
        val times = events.map { it.dateMillis }.sorted()
        var best = 1
        var start = 0
        for (end in times.indices) {
            while (times[end] - times[start] > windowMs) start++
            best = maxOf(best, end - start + 1)
        }
        return best
    }
}
