package com.lephono.bisto.core

import java.util.Calendar
import java.util.TimeZone

/**
 * Pure logic for the periodic activity report (#28, 1.9.28), shown in
 * Recent > Extras.
 *
 * The owner picks the period freely — every N days, any N from 1 to
 * [MAX_INTERVAL_DAYS] (10 is as valid as 7 or 30). A period is
 * [periodStart, periodStart + N calendar days) at the same wall-clock
 * time; when it elapses a report is generated from the call log and
 * the message store for exactly that window and the next period
 * starts where the previous ended, so periods tile without gaps or
 * overlaps even if the phone was off (elapsed periods are caught up
 * one report each, capped — see [elapsedPeriods]).
 *
 * Aggregation counts what the providers actually hold for the window:
 * if the owner cleared the call log, the report honestly shows the
 * smaller numbers. Call types are CallLog.Calls values, inlined:
 * INCOMING=1, OUTGOING=2, MISSED=3, REJECTED=5, BLOCKED=6.
 */
object ActivityReportCore {

    const val MIN_INTERVAL_DAYS = 1
    const val MAX_INTERVAL_DAYS = 365

    /** Catch-up cap: more elapsed periods than this merge into one. */
    const val MAX_CATCH_UP_PERIODS = 24

    fun clampIntervalDays(days: Int): Int =
        days.coerceIn(MIN_INTERVAL_DAYS, MAX_INTERVAL_DAYS)

    /** End (exclusive) of the period starting at [periodStart]. */
    fun periodEnd(
        periodStart: Long,
        intervalDays: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long = Calendar.getInstance(timeZone).apply {
        timeInMillis = periodStart
        add(Calendar.DAY_OF_YEAR, clampIntervalDays(intervalDays))
    }.timeInMillis

    data class Period(val start: Long, val end: Long)

    /**
     * Periods that have fully elapsed by [now], oldest first, tiling
     * from [periodStart]. When more than [MAX_CATCH_UP_PERIODS] have
     * elapsed (report off / phone off for a very long time), the
     * oldest ones merge into a single period so the catch-up stays
     * bounded while no time is silently skipped.
     */
    fun elapsedPeriods(
        periodStart: Long,
        intervalDays: Int,
        now: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<Period> {
        if (periodStart <= 0L) return emptyList()
        val periods = ArrayList<Period>()
        var start = periodStart
        while (true) {
            val end = periodEnd(start, intervalDays, timeZone)
            if (end > now) break
            periods.add(Period(start, end))
            start = end
            // Safety bound against a corrupt periodStart decades ago.
            if (periods.size > 10_000) break
        }
        if (periods.size <= MAX_CATCH_UP_PERIODS) return periods
        val mergedCount = periods.size - (MAX_CATCH_UP_PERIODS - 1)
        val merged = Period(periods.first().start, periods[mergedCount - 1].end)
        return listOf(merged) + periods.drop(mergedCount)
    }

    /** Start of the current (not yet elapsed) period after catch-up. */
    fun currentPeriodStart(
        periodStart: Long,
        intervalDays: Int,
        now: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val elapsed = elapsedPeriods(periodStart, intervalDays, now, timeZone)
        return elapsed.lastOrNull()?.end ?: periodStart
    }

    data class ContactActivity(
        val name: String,
        val number: String,
        val calls: Int,
        val messages: Int,
        val talkSeconds: Long
    ) {
        val total: Int get() = calls + messages
    }

    data class Report(
        val id: String,
        val periodStart: Long,
        val periodEnd: Long,
        val generatedAt: Long,
        val intervalDays: Int,
        val callsTotal: Int,
        val callsIncoming: Int,
        val callsOutgoing: Int,
        val callsMissed: Int,
        val talkSeconds: Long,
        val messagesIncoming: Int,
        val messagesOutgoing: Int,
        val topContacts: List<ContactActivity>
    )

    /**
     * Aggregate [calls] and [messages] over [period] ([start, end)).
     * Inputs may cover a wider window; out-of-period rows are ignored.
     * Top contacts group by number tail (so +20… and 0… forms of one
     * number count together), display name from the newest row that
     * has one, ranked by calls+messages then talk time.
     */
    fun aggregate(
        id: String,
        period: Period,
        intervalDays: Int,
        generatedAt: Long,
        calls: List<CallRow>,
        messages: List<SmsMessage>,
        topLimit: Int = 5
    ): Report {
        val inCalls = calls.filter { it.date in period.start until period.end }
        val inMessages = messages.filter {
            it.date in period.start until period.end
        }
        var incoming = 0
        var outgoing = 0
        var missed = 0
        var talk = 0L
        // key -> accumulator
        class Acc(var name: String, var number: String) {
            var calls = 0
            var messages = 0
            var talkSeconds = 0L
            var newest = 0L
        }
        val byKey = LinkedHashMap<String, Acc>()
        fun accFor(number: String, name: String?, date: Long): Acc {
            val key = Phones.tail(Phones.normalize(number))
                .ifBlank { number.trim().lowercase() }
            val acc = byKey.getOrPut(key) { Acc("", number) }
            if (date >= acc.newest) {
                acc.newest = date
                if (!name.isNullOrBlank()) acc.name = name
                if (number.isNotBlank()) acc.number = number
            }
            return acc
        }
        for (call in inCalls) {
            when (call.type) {
                1 -> incoming++
                2 -> outgoing++
                3, 5, 6 -> missed++
            }
            if (call.duration > 0) talk += call.duration
            val acc = accFor(call.number, call.name, call.date)
            acc.calls++
            if (call.duration > 0) acc.talkSeconds += call.duration
        }
        var msgIn = 0
        var msgOut = 0
        for (message in inMessages) {
            when (ConversationExportCore.directionOf(message.type)) {
                ConversationExportCore.Direction.INCOMING -> msgIn++
                ConversationExportCore.Direction.OUTGOING -> msgOut++
                else -> continue
            }
            accFor(message.address, null, message.date).messages++
        }
        val top = byKey.values
            .map {
                ContactActivity(
                    name = it.name, number = it.number,
                    calls = it.calls, messages = it.messages,
                    talkSeconds = it.talkSeconds
                )
            }
            .sortedWith(
                compareByDescending<ContactActivity> { it.total }
                    .thenByDescending { it.talkSeconds }
                    .thenBy { it.name.lowercase() }
            )
            .take(topLimit.coerceAtLeast(0))
        return Report(
            id = id,
            periodStart = period.start,
            periodEnd = period.end,
            generatedAt = generatedAt,
            intervalDays = clampIntervalDays(intervalDays),
            callsTotal = inCalls.size,
            callsIncoming = incoming,
            callsOutgoing = outgoing,
            callsMissed = missed,
            talkSeconds = talk,
            messagesIncoming = msgIn,
            messagesOutgoing = msgOut,
            topContacts = top
        )
    }
}
