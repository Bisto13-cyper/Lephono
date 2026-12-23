package com.lephono.bisto.core

/**
 * Phone History (1.9.14): calls and USSD attempts in one chronological
 * list, replacing the old USSD-only history. Tapping an entry only
 * restores its number/code into the dialpad input — it never dials and
 * never re-runs a code. Pure merge logic, unit-testable.
 */
object PhoneHistory {

    sealed class Entry {
        abstract val timeMillis: Long
        /** What a tap puts back into the entry field. */
        abstract val restoreText: String

        data class Call(val call: CallRow) : Entry() {
            override val timeMillis: Long get() = call.date
            override val restoreText: String get() = call.number
        }

        data class Ussd(val attempt: UssdHistoryEntry) : Entry() {
            override val timeMillis: Long get() = attempt.timeMillis
            override val restoreText: String get() = attempt.code
        }
    }

    /**
     * Newest first. Blocked numbers are excluded (their calls must not
     * resurface here); USSD codes are not numbers and always show.
     * [blocked] holds normalised numbers.
     */
    fun merged(
        calls: List<CallRow>,
        ussd: List<UssdHistoryEntry>,
        blocked: Set<String> = emptySet(),
        limit: Int = 100
    ): List<Entry> {
        val callEntries = calls
            .filter { it.number.isNotBlank() }
            .filter {
                val norm = it.normalized.ifBlank { Phones.normalize(it.number) }
                norm.isEmpty() || norm !in blocked
            }
            .map { Entry.Call(it) }
        val ussdEntries = ussd
            .filter { it.code.isNotBlank() }
            .map { Entry.Ussd(it) }
        return (callEntries + ussdEntries)
            .sortedByDescending { it.timeMillis }
            .take(limit)
    }
}
