package de.ticotronic.strichliste

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

class StatsTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun days(vararg s: String) = s.map(::d)
    private fun run(all: List<LocalDate>, p: Period, today: String): Stats {
        val span = p.span(all.minOrNull(), d(today))
        return stats(all, span, p.previous(span), d(today))
    }
    private fun year(y: Int) = Period(PeriodKind.YEAR, year = y)

    @Test fun zeitraeume() {
        val t = d("2027-01-01")
        assertEquals(Span(d("2026-01-02"), t), Period().span(null, t))
        assertEquals(365, Period().span(null, t).length)
        assertEquals(Span(d("2027-01-01"), t), year(2027).span(null, t))
        assertEquals(Span(d("2026-01-01"), d("2026-12-31")), year(2026).span(null, t))
        assertEquals(Span(d("2025-03-04"), t), Period(PeriodKind.ALL).span(d("2025-03-04"), t))
        assertEquals(Span(t, t), Period(PeriodKind.ALL).span(null, t))
        // vertauscht und in der Zukunft
        val c = Period(PeriodKind.CUSTOM, from = d("2027-06-01"), to = d("2026-12-01"))
        assertEquals(Span(d("2026-12-01"), t), c.span(null, t))
        assertEquals(Span(d("2026-10-30"), d("2026-11-30")), c.previous(c.span(null, t)))
        assertEquals(366, Period().span(null, d("2028-02-29")).length)
    }

    @Test fun zeitraumSpeichern() {
        val p = Period(PeriodKind.CUSTOM, 2026, d("2026-01-02"), d("2026-02-03"))
        assertEquals(p, Period.decode(p.encode()))
        assertEquals(Period(), Period.decode(null))
        assertEquals(Period(), Period.decode("Unsinn"))
    }

    @Test fun mehrfachAmTag() {
        val s = run(days("2026-03-01", "2026-03-01", "2026-03-02", "2026-03-10"), year(2026), "2026-03-12")
        assertEquals(4, s.total)
        assertEquals(3, s.activeDays)
        assertEquals(2, s.longestStreak) // doppelter Tag verlängert die Serie nicht
        assertEquals(7, s.longestPause)
        assertEquals(4, s.perMonth.toMap()[YearMonth.of(2026, 3)])
        assertEquals(listOf(1, 1, 0, 0, 0, 0, 2), s.perWeekday)
        assertEquals(4 * 7.0 / 12, s.perWeek, 1e-9)
    }

    @Test fun laufendePauseZaehltOhneHeute() {
        assertEquals(9, run(days("2026-05-01"), Period(), "2026-05-11").longestPause)
        assertEquals(0, run(days("2026-05-10"), Period(), "2026-05-11").longestPause)
    }

    @Test fun abgeschlossenesJahr() {
        val s = run(days("2025-12-30", "2026-12-29", "2027-01-01"), year(2026), "2027-01-01")
        assertEquals(1, s.total)
        assertEquals(2, s.longestPause)
        assertEquals(7.0 / 365, s.perWeek, 1e-9)
        assertEquals(1, s.previous)
        assertEquals(12, s.perMonth.size)
    }

    @Test fun vergleich() {
        val all = days("2025-02-01", "2025-08-01", "2026-02-01")
        assertEquals(1, run(all, year(2026), "2026-03-01").previous)
        assertNull(run(all, year(2025), "2026-03-01").previous)
        assertNull(run(all, Period(PeriodKind.ALL), "2026-03-01").previous)
    }

    @Test fun leerUndVorDemErstenEintrag() {
        assertEquals(0, run(emptyList(), Period(), "2027-01-01").total)
        val s = run(days("2026-12-01"), year(2024), "2027-01-01")
        assertEquals(0, s.total)
        assertEquals(0.0, s.perWeek, 0.0)
    }

    @Test fun erinnerung() {
        val tracked = d("2026-05-01")
        assertEquals(d("2026-05-08"), reminderDue(tracked, null, 7))
        assertEquals(d("2026-05-15"), reminderDue(tracked, d("2026-05-08"), 7))
        assertEquals(d("2026-05-17"), reminderDue(d("2026-05-10"), d("2026-05-08"), 7))
        val due = d("2026-05-08")
        fun at(s: String) = LocalDateTime.parse(s)
        assertEquals(at("2026-05-08T19:00"), nextAlarm(due, at("2026-05-02T10:00")))
        assertEquals(at("2026-05-20T19:00"), nextAlarm(due, at("2026-05-20T10:00")))
        assertEquals(at("2026-05-21T19:00"), nextAlarm(due, at("2026-05-20T19:00")))
    }
}
