package de.ticotronic.strichliste

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Auswertung einer Kategorie für ein Kalenderjahr. Reine Logik ohne Android. */
data class YearStats(
    val total: Int,
    /** Einträge des Vorjahres bis zum gleichen Stichtag; null, wenn es im Vorjahr keine Einträge gab. */
    val previousYear: Int?,
    val perWeek: Double,
    val longestStreak: Int,
    /** Meiste aufeinanderfolgende Tage ohne Eintrag (ab dem ersten Eintrag des Jahres). */
    val longestPause: Int,
    val perMonth: List<Int>,
    /** Montag = 0. */
    val perWeekday: List<Int>,
)

fun yearStats(all: Set<LocalDate>, year: Int, today: LocalDate): YearStats {
    val days = all.filter { it.year == year }.sorted()
    val start = LocalDate.of(year, 1, 1)
    val end = minOf(today, LocalDate.of(year, 12, 31))

    // Wer mitten im Jahr anfängt, soll keinen durch Leerwochen verwässerten Schnitt sehen.
    val first = all.minOrNull()
    val from = if (first != null && first > start) first else start
    val span = maxOf(7L, ChronoUnit.DAYS.between(from, end) + 1)

    var streak = 0
    var longestStreak = 0
    var longestPause = 0
    var prev: LocalDate? = null
    for (d in days) {
        val gap = prev?.let { ChronoUnit.DAYS.between(it, d).toInt() - 1 } ?: 0
        streak = if (prev != null && gap == 0) streak + 1 else 1
        longestStreak = maxOf(longestStreak, streak)
        longestPause = maxOf(longestPause, gap)
        prev = d
    }
    // Laufende Pause; der heutige Tag zählt noch nicht als ausgelassen.
    prev?.let {
        val until = if (year == today.year) today else end.plusDays(1)
        longestPause = maxOf(longestPause, ChronoUnit.DAYS.between(it, until).toInt() - 1)
    }

    val before = all.filter { it.year == year - 1 }
    return YearStats(
        total = days.size,
        previousYear = if (before.isEmpty()) null else before.count { it <= end.minusYears(1) },
        perWeek = days.size * 7.0 / span,
        longestStreak = longestStreak,
        longestPause = longestPause,
        perMonth = (1..12).map { m -> days.count { it.monthValue == m } },
        perWeekday = (1..7).map { w -> days.count { it.dayOfWeek.value == w } },
    )
}
