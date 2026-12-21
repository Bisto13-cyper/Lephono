package com.lephono.bisto

import com.lephono.bisto.core.Birthday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class BirthdayTest {

    @Test
    fun parsesWithAndWithoutYear() {
        assertEquals(Birthday.Parts(1990, 3, 12), Birthday.parse("1990-03-12"))
        assertEquals(Birthday.Parts(null, 3, 12), Birthday.parse("--03-12"))
        assertEquals(Birthday.Parts(1990, 3, 12), Birthday.parse("19900312"))
    }

    @Test
    fun rejectsImpossibleDates() {
        assertNull(Birthday.parse(""))
        assertNull(Birthday.parse(null))
        assertNull(Birthday.parse("1990-13-01"))
        assertNull(Birthday.parse("2023-02-29")) // 2023 is not a leap year
        assertEquals(Birthday.Parts(null, 2, 29), Birthday.parse("--02-29"))
    }

    @Test
    fun formatDropsYearWhenOptional() {
        assertEquals("1990-03-12", Birthday.format(1990, 3, 12, includeYear = true))
        assertEquals("--03-12", Birthday.format(1990, 3, 12, includeYear = false))
        assertEquals(
            "--03-12",
            Birthday.withYear("1990-03-12", includeYear = false, fallbackYear = 2026)
        )
        assertEquals(
            "2026-03-12",
            Birthday.withYear("--03-12", includeYear = true, fallbackYear = 2026)
        )
    }

    @Test
    fun ageNeedsYearAndCountsWholeYears() {
        val today = LocalDate.of(2026, 12, 21)
        assertEquals(36, Birthday.ageOn("1990-03-12", today))
        assertEquals(35, Birthday.ageOn("1990-12-25", today))
        assertNull(Birthday.ageOn("--03-12", today))
        assertNull(Birthday.ageOn("2030-01-01", today))
    }

    @Test
    fun leapDayAgeTurnsOnMarchFirstInNonLeapYears() {
        assertEquals(24, Birthday.ageOn("2000-02-29", LocalDate.of(2025, 2, 28)))
        assertEquals(25, Birthday.ageOn("2000-02-29", LocalDate.of(2025, 3, 1)))
    }
}
