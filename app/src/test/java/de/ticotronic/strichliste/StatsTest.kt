package de.ticotronic.strichliste

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class StatsTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun days(vararg s: String) = s.map(::d).toSet()

    @Test fun serieUndPause() {
        val s = yearStats(days("2026-03-01", "2026-03-02", "2026-03-03", "2026-03-10"), 2026, d("2026-03-12"))
        assertEquals(4, s.total)
        assertEquals(3, s.longestStreak)
        assertEquals(6, s.longestPause)
        assertEquals(4, s.perMonth[2])
        assertEquals(listOf(1, 2, 0, 0, 0, 0, 1), s.perWeekday) // So, Mo, Di, Di
        assertEquals(4 * 7.0 / 12, s.perWeek, 1e-9) // 1.–12. März
    }

    @Test fun laufendePauseZaehltOhneHeute() {
        assertEquals(9, yearStats(days("2026-05-01"), 2026, d("2026-05-11")).longestPause)
        assertEquals(0, yearStats(days("2026-05-10"), 2026, d("2026-05-11")).longestPause)
    }

    @Test fun abgeschlossenesJahr() {
        val s = yearStats(days("2025-12-30", "2026-12-29", "2027-01-01"), 2026, d("2027-01-01"))
        assertEquals(1, s.total)
        assertEquals(2, s.longestPause) // 30. und 31.12.
        assertEquals(7.0 / 365, s.perWeek, 1e-9)
        assertEquals(1, s.previousYear)
    }

    @Test fun vorjahrNurBisStichtag() {
        val all = days("2025-02-01", "2025-08-01", "2026-02-01")
        assertEquals(1, yearStats(all, 2026, d("2026-03-01")).previousYear)
        assertEquals(null, yearStats(all, 2025, d("2026-03-01")).previousYear)
    }

    @Test fun neujahrUndLeer() {
        assertEquals(1.0, yearStats(days("2027-01-01"), 2027, d("2027-01-01")).perWeek, 1e-9)
        assertEquals(0, yearStats(emptySet(), 2027, d("2027-01-01")).total)
    }
}
