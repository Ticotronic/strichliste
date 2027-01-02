package de.ticotronic.strichliste

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

// Auswertungslogik ohne Android-Abhängigkeiten.

enum class PeriodKind { LAST12, YEAR, ALL, CUSTOM }

/** Vom Nutzer gewählter Zeitraum. [year] gilt nur für YEAR, [from]/[to] nur für CUSTOM. */
data class Period(
    val kind: PeriodKind = PeriodKind.LAST12,
    val year: Int = 0,
    val from: LocalDate = LocalDate.EPOCH,
    val to: LocalDate = LocalDate.EPOCH,
) {
    fun encode() = "$kind;$year;$from;$to"

    companion object {
        fun decode(s: String?): Period = runCatching {
            val (k, y, f, t) = s!!.split(";")
            Period(PeriodKind.valueOf(k), y.toInt(), LocalDate.parse(f), LocalDate.parse(t))
        }.getOrDefault(Period())
    }
}

/** Beide Enden einschließlich. */
data class Span(val from: LocalDate, val to: LocalDate) {
    operator fun contains(d: LocalDate) = d in from..to
    val length get() = ChronoUnit.DAYS.between(from, to) + 1
    val months: List<YearMonth>
        get() = generateSequence(YearMonth.from(from)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(to) }.toList()
}

/** Konkrete Tage des Zeitraums; endet nie in der Zukunft. */
fun Period.span(first: LocalDate?, today: LocalDate): Span = when (kind) {
    PeriodKind.LAST12 -> Span(today.minusYears(1).plusDays(1), today)
    PeriodKind.YEAR -> Span(LocalDate.of(year, 1, 1), minOf(today, LocalDate.of(year, 12, 31)))
    PeriodKind.ALL -> Span(minOf(first ?: today, today), today)
    PeriodKind.CUSTOM -> Span(minOf(from, to, today), minOf(maxOf(from, to), today))
}

/** Gleich langer Zeitraum davor; bei Jahren derselbe Abschnitt des Vorjahres. */
fun Period.previous(span: Span): Span? = when (kind) {
    PeriodKind.LAST12, PeriodKind.YEAR -> Span(span.from.minusYears(1), span.to.minusYears(1))
    PeriodKind.CUSTOM -> Span(span.from.minusDays(span.length), span.from.minusDays(1))
    PeriodKind.ALL -> null
}

data class Stats(
    val total: Int,
    /** Tage mit mindestens einem Eintrag. */
    val activeDays: Int,
    /** Einträge im Vergleichszeitraum; null, wenn damals noch nichts erfasst wurde. */
    val previous: Int?,
    val perWeek: Double,
    val longestStreak: Int,
    /** Meiste aufeinanderfolgende Tage ohne Eintrag (ab dem ersten Eintrag im Zeitraum). */
    val longestPause: Int,
    val perMonth: List<Pair<YearMonth, Int>>,
    /** Montag = 0. */
    val perWeekday: List<Int>,
)

/** [all] enthält einen Tag so oft, wie es Einträge gibt. */
fun stats(all: List<LocalDate>, span: Span, previous: Span?, today: LocalDate): Stats {
    val inSpan = all.filter { it in span }
    val days = inSpan.distinct().sorted()

    // Wer mitten im Zeitraum anfängt, soll keinen durch Leerwochen verwässerten Schnitt sehen.
    val first = all.minOrNull()
    val from = if (first != null && first > span.from) minOf(first, span.to) else span.from
    val weeks = maxOf(7L, Span(from, span.to).length) / 7.0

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
        val until = if (span.to == today) today else span.to.plusDays(1)
        longestPause = maxOf(longestPause, ChronoUnit.DAYS.between(it, until).toInt() - 1)
    }

    val byMonth = inSpan.groupingBy { YearMonth.from(it) }.eachCount()
    return Stats(
        total = inSpan.size,
        activeDays = days.size,
        previous = previous?.takeIf { first != null && first <= it.to }?.let { p -> all.count { it in p } },
        perWeek = inSpan.size / weeks,
        longestStreak = longestStreak,
        longestPause = longestPause,
        perMonth = span.months.map { it to (byMonth[it] ?: 0) },
        perWeekday = (1..7).map { w -> inSpan.count { it.dayOfWeek.value == w } },
    )
}

fun monday(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

enum class GoalUnit { WEEK, MONTH, YEAR }

/** [atMost] = Obergrenze („höchstens“) statt Mindestziel. */
data class Goal(val count: Int, val unit: GoalUnit, val atMost: Boolean = false)

/** Die ganze Woche (ab Montag), der ganze Monat oder das ganze Jahr, in dem [d] liegt. */
fun GoalUnit.around(d: LocalDate): Span = when (this) {
    GoalUnit.WEEK -> monday(d).let { Span(it, it.plusDays(6)) }
    GoalUnit.MONTH -> Span(d.withDayOfMonth(1), d.withDayOfMonth(d.lengthOfMonth()))
    GoalUnit.YEAR -> Span(d.withDayOfYear(1), d.withDayOfYear(d.lengthOfYear()))
}

/** [behind]: so viele Einträge fehlen, um bei gleichmäßigem Tempo im Plan zu sein (heute zählt noch nicht mit). */
data class GoalProgress(val done: Int, val target: Int, val behind: Int) {
    val reached get() = done >= target
}

fun goalProgress(all: List<LocalDate>, goal: Goal, today: LocalDate): GoalProgress {
    val span = goal.unit.around(today)
    val done = all.count { it in span }
    val elapsed = ChronoUnit.DAYS.between(span.from, today)
    val expected = (goal.count * elapsed / span.length).toInt()
    return GoalProgress(done, goal.count, maxOf(0, expected - done))
}

/**
 * In wie vielen abgeschlossenen Wochen/Monaten/Jahren des Zeitraums das Ziel erreicht bzw. die Obergrenze
 * eingehalten wurde, als (geschafft, gesamt).
 * Angefangene Abschnitte und die Zeit vor dem ersten Eintrag zählen nicht. Null, wenn nichts zu bewerten ist.
 */
fun goalHistory(all: List<LocalDate>, goal: Goal, span: Span, today: LocalDate): Pair<Int, Int>? {
    val first = all.minOrNull() ?: return null
    val from = maxOf(first, span.from)
    val periods = generateSequence(goal.unit.around(from)) { goal.unit.around(it.to.plusDays(1)) }
        .dropWhile { it.from < from }
        .takeWhile { it.to <= span.to && it.to < today }
        .toList()
    if (periods.isEmpty()) return null
    return periods.count { p -> all.count { it in p }.let { if (goal.atMost) it <= goal.count else it >= goal.count } } to periods.size
}

/**
 * Hinweis nach dem Eintragen an [day], wenn die Obergrenze damit erreicht oder überschritten ist.
 * Nur für den laufenden Abschnitt; Nachträge für frühere Wochen bleiben ohne Hinweis.
 */
fun limitHint(all: List<LocalDate>, goal: Goal?, day: LocalDate, today: LocalDate): String? {
    if (goal == null || !goal.atMost || day !in goal.unit.around(today)) return null
    val over = goalProgress(all, goal, today).done - goal.count
    val whenText = when (goal.unit) { GoalUnit.WEEK -> "diese Woche"; GoalUnit.MONTH -> "diesen Monat"; GoalUnit.YEAR -> "dieses Jahr" }
    return when {
        over < 0 -> null
        over == 0 -> "Grenze für $whenText erreicht"
        else -> "Grenze für $whenText um $over× überschritten"
    }
}
