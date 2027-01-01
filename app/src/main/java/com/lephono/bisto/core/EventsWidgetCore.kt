package com.lephono.bisto.core

/**
 * Events & Reminders Widget (1.9.28 item 43): pure row selection.
 *
 * The data itself comes from [UpcomingEvents.build] — the same merge
 * Recent > Events shows: birthdays and reminders due today or within
 * [UpcomingEvents.WINDOW_DAYS] days, plus overdue active reminders.
 * The widget only decides what fits: today's (and overdue) reminders
 * first because they need action today, then everything else in
 * chronological order, capped at [MAX_ROWS].
 */
object EventsWidgetCore {

    const val MAX_ROWS = 5

    /** How a row's day reads, for the provider's localized subtitle. */
    enum class When { OVERDUE, TODAY, TOMORROW, IN_DAYS }

    fun whenLabel(daysUntil: Long): When = when {
        daysUntil < 0 -> When.OVERDUE
        daysUntil == 0L -> When.TODAY
        daysUntil == 1L -> When.TOMORROW
        else -> When.IN_DAYS
    }

    /** A reminder due today or already overdue: the actionable rows. */
    fun isTodayReminder(event: UpcomingEvents.Event): Boolean =
        event.kind != UpcomingEvents.Kind.BIRTHDAY && event.daysUntil <= 0

    /**
     * Rows to show, at most [maxRows]: today's/overdue reminders
     * first (soonest trigger first), then the remaining events in
     * the chronological order [UpcomingEvents.build] returned.
     * De-duplicated by event id.
     */
    fun selectRows(
        events: List<UpcomingEvents.Event>,
        maxRows: Int = MAX_ROWS
    ): List<UpcomingEvents.Event> {
        if (maxRows <= 0) return emptyList()
        val todayReminders = events
            .filter { isTodayReminder(it) }
            .sortedWith(
                compareBy<UpcomingEvents.Event> { it.sortMillis }
                    .thenBy { it.id }
            )
        val rest = events.filter { !isTodayReminder(it) }
        return (todayReminders + rest)
            .distinctBy { it.id }
            .take(maxRows)
    }
}
