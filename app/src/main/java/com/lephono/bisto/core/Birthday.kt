package com.lephono.bisto.core

import java.time.LocalDate

/**
 * Birthday values as the contacts provider stores them: `YYYY-MM-DD` when the
 * year is known, `--MM-DD` when it is not (the vCard / Event.START_DATE
 * convention). Pure logic, no Android, so the picker, the age label and the
 * reminder scheduler all agree on what a stored value means.
 */
object Birthday {

    data class Parts(val year: Int?, val month: Int, val day: Int)

    private val WITH_YEAR = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")
    private val WITHOUT_YEAR = Regex("""^--(\d{2})-(\d{2})$""")
    private val COMPACT = Regex("""^(\d{4})(\d{2})(\d{2})$""")

    /** Parse a stored birthday; null when blank or not a real calendar date. */
    fun parse(value: String?): Parts? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        WITHOUT_YEAR.matchEntire(text)?.let { m ->
            return valid(null, m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        WITH_YEAR.matchEntire(text)?.let { m ->
            return valid(
                m.groupValues[1].toInt(),
                m.groupValues[2].toInt(),
                m.groupValues[3].toInt()
            )
        }
        COMPACT.matchEntire(text)?.let { m ->
            return valid(
                m.groupValues[1].toInt(),
                m.groupValues[2].toInt(),
                m.groupValues[3].toInt()
            )
        }
        return null
    }

    private fun valid(year: Int?, month: Int, day: Int): Parts? {
        if (month !in 1..12 || day !in 1..31) return null
        // 2000 is a leap year, so a yearless 29 Feb stays representable; with a
        // real year the date must exist in that year.
        return try {
            LocalDate.of(year ?: 2000, month, day)
            Parts(year, month, day)
        } catch (t: Throwable) {
            null
        }
    }

    /** Store [parts], dropping the year when [includeYear] is off. */
    fun format(parts: Parts, includeYear: Boolean): String =
        if (includeYear && parts.year != null) {
            "%04d-%02d-%02d".format(parts.year, parts.month, parts.day)
        } else {
            "--%02d-%02d".format(parts.month, parts.day)
        }

    fun format(year: Int?, month: Int, day: Int, includeYear: Boolean): String =
        format(Parts(year, month, day), includeYear)

    /** The same date with the year kept or dropped; invalid input is returned trimmed. */
    fun withYear(value: String, includeYear: Boolean, fallbackYear: Int): String {
        val parts = parse(value) ?: return value.trim()
        return if (includeYear) {
            format(parts.copy(year = parts.year ?: fallbackYear), includeYear = true)
        } else {
            format(parts, includeYear = false)
        }
    }

    /**
     * Age on [today], or null when the year is unknown or the date is in the
     * future. A 29 Feb birthday turns a year older on 1 Mar in non-leap years,
     * matching the reminder scheduler's next-occurrence rule.
     */
    fun ageOn(value: String?, today: LocalDate = LocalDate.now()): Int? {
        val parts = parse(value) ?: return null
        val year = parts.year ?: return null
        if (year > today.year) return null
        var age = today.year - year
        val birthdayThisYear = try {
            LocalDate.of(today.year, parts.month, parts.day)
        } catch (t: Throwable) {
            // 29 Feb in a non-leap year.
            LocalDate.of(today.year, 3, 1)
        }
        if (today.isBefore(birthdayThisYear)) age -= 1
        return age.takeIf { it >= 0 }
    }
}
