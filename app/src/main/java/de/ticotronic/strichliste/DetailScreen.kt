package de.ticotronic.strichliste

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

private val weekdays = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")
private val weekdaysLong = listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag")
private fun monthName(m: Int): String = Month.of(m).getDisplayName(TextStyle.FULL_STANDALONE, Locale.GERMAN)

private const val SHOWN_ENTRIES = 10

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    store: Store, prefs: Prefs, c: Category, today: LocalDate, snackbar: SnackbarHostState,
    actions: Actions, onBack: () -> Unit,
) {
    val entries = store.of(c.id)
    val days = remember(entries) { entries.map { it.day } }
    val perDay = remember(days) { days.groupingBy { it }.eachCount() }
    val period = prefs.period
    val span = period.span(days.firstOrNull(), today)
    val s = remember(days, period, today) { stats(days, span, period.previous(span), today) }
    val color = categoryColor(c.color)

    val now = YearMonth.from(today)
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(days.lastOrNull() ?: today).toString()) }
    val month = YearMonth.parse(monthText)
    fun show(m: YearMonth) { monthText = minOf(m, now).toString() }

    var dayOpen by rememberSaveable { mutableStateOf<Long?>(null) }
    var notesOnly by rememberSaveable { mutableStateOf(false) }
    var allShown by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    val listed = remember(entries, span, notesOnly) {
        entries.filter { it.day in span && (!notesOnly || it.note.isNotEmpty()) }.asReversed()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                { Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
                actions = {
                    IconButton({ editing = true }) { Icon(Icons.Default.Edit, "Kategorie bearbeiten") }
                    IconButton({ deleting = true }) { Icon(Icons.Default.Delete, "Kategorie löschen") }
                },
            )
        },
        snackbarHost = { Messages(snackbar) },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).testTag("detail"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { PeriodPicker(period, span, today) { prefs.period = it } }

            item {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${s.total}×", style = MaterialTheme.typography.displayLarge)
                    Column(Modifier.padding(start = 12.dp, bottom = 10.dp)) {
                        Text("Ø ${"%.1f".format(Locale.GERMAN, s.perWeek)} pro Woche", style = MaterialTheme.typography.titleMedium)
                        val muted = MaterialTheme.colorScheme.onSurfaceVariant
                        if (s.activeDays != s.total) Text("an ${daysDative(s.activeDays)}", color = muted)
                        s.previous?.let { Text("Zeitraum davor: $it×", color = muted) }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tile("Zuletzt", days.lastOrNull()?.let { ago(it, today) } ?: "–")
                    Tile("Längste Serie", if (s.total == 0) "–" else daysText(s.longestStreak))
                    Tile("Längste Pause", if (s.total == 0) "–" else daysText(s.longestPause))
                }
            }

            item { Section("Heatmap") { Heatmap(span, perDay, color) { dayOpen = it.toEpochDay() } } }

            item {
                Section("Pro Monat") {
                    Bars(
                        s.perMonth.map { it.second },
                        s.perMonth.mapIndexed { i, (m, _) ->
                            monthName(m.monthValue).take(1) + if (i == 0 || m.monthValue == 1) "\n’${"%02d".format(m.year % 100)}" else "\n"
                        },
                        s.perMonth.map { (m, _) -> "${monthName(m.monthValue)} ${m.year}" }, color,
                        selected = s.perMonth.indexOfFirst { it.first == month },
                    ) { show(s.perMonth[it].first) }
                }
            }

            item {
                Section("Kalender") {
                    Stepper(
                        "${monthName(month.monthValue)} ${month.year}", "Monat", month < now,
                        { show(month.minusMonths(1)) }, { show(month.plusMonths(1)) },
                    )
                    MonthGrid(month, perDay, today, color) { d -> if (d in perDay) dayOpen = d.toEpochDay() else actions.add(c, d) }
                    Text(
                        "Tippe auf einen leeren Tag, um ihn einzutragen, oder auf einen markierten für Notizen und weitere Einträge.",
                        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item { Section("Nach Wochentag") { Bars(s.perWeekday, weekdays, weekdaysLong, color) } }

            item {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Einträge", style = MaterialTheme.typography.titleMedium)
                    FilterChip(notesOnly, { notesOnly = !notesOnly }, { Text("Nur mit Notiz") })
                }
            }
            if (listed.isEmpty()) item {
                Text(
                    if (notesOnly) "Keine Notizen in diesem Zeitraum" else "Keine Einträge in diesem Zeitraum",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(if (allShown) listed else listed.take(SHOWN_ENTRIES), key = { it.id }) { e -> EntryRow(longDate(e.day), e.note) { actions.edit(e) } }
            if (!allShown && listed.size > SHOWN_ENTRIES) item {
                TextButton({ allShown = true }, Modifier.fillMaxWidth()) { Text("Alle ${listed.size} anzeigen") }
            }
        }
    }

    dayOpen?.let(LocalDate::ofEpochDay)?.let { day ->
        val ofDay = entries.filter { it.day == day }
        AlertDialog(
            { dayOpen = null },
            title = { Text(longDate(day)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    if (ofDay.isEmpty()) Text("Kein Eintrag")
                    ofDay.forEachIndexed { i, e -> EntryRow(if (ofDay.size > 1) "${i + 1}. Eintrag" else "Eintrag", e.note) { dayOpen = null; actions.edit(e) } }
                }
            },
            confirmButton = {
                TextButton({ dayOpen = null; actions.add(c, day) }) { Text(if (ofDay.isEmpty()) "Eintragen" else "Weiterer Eintrag") }
            },
            dismissButton = { TextButton({ dayOpen = null }) { Text("Schließen") } },
        )
    }

    if (editing) CategoryDialog(
        "Kategorie bearbeiten", c.name, c.color, (store.categories - c).map { it.name }, { editing = false },
    ) { name, col -> store.updateCategory(c.copy(name = name, color = col)); editing = false }

    if (deleting) AlertDialog(
        { deleting = false },
        title = { Text("„${c.name}“ löschen?") },
        text = { Text("Alle Einträge dieser Kategorie (${entries.size}) werden endgültig gelöscht.") },
        confirmButton = {
            TextButton({ deleting = false; onBack(); store.deleteCategory(c.id) }) {
                Text("Löschen", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton({ deleting = false }) { Text("Abbrechen") } },
    )
}

@Composable
private fun PeriodPicker(p: Period, span: Span, today: LocalDate, onChange: (Period) -> Unit) {
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable
            fun Choice(kind: PeriodKind, label: String, period: Period) =
                FilterChip(p.kind == kind, { if (p.kind != kind) onChange(period) }, { Text(label) })
            Choice(PeriodKind.LAST12, "12 Monate", Period())
            Choice(PeriodKind.YEAR, "Jahr", Period(PeriodKind.YEAR, year = today.year))
            Choice(PeriodKind.ALL, "Alles", Period(PeriodKind.ALL))
            Choice(PeriodKind.CUSTOM, "Von/Bis", Period(PeriodKind.CUSTOM, from = span.from, to = span.to))
        }
        when (p.kind) {
            PeriodKind.YEAR -> Stepper(
                "${p.year}", "Jahr", p.year < today.year,
                { onChange(p.copy(year = p.year - 1)) }, { onChange(p.copy(year = p.year + 1)) },
            )
            PeriodKind.CUSTOM -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ picking = "from" }, Modifier.weight(1f)) { Text("Von ${shortDate(span.from)}") }
                OutlinedButton({ picking = "to" }, Modifier.weight(1f)) { Text("Bis ${shortDate(span.to)}") }
            }
            else -> Text("${shortDate(span.from)} bis ${shortDate(span.to)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    when (picking) {
        "from" -> PastDatePicker("Von", span.from, today, "Übernehmen", { picking = null }) {
            picking = null; onChange(p.copy(from = it, to = maxOf(it, span.to)))
        }
        "to" -> PastDatePicker("Bis", span.to, today, "Übernehmen", { picking = null }) {
            picking = null; onChange(p.copy(from = minOf(it, span.from), to = it))
        }
    }
}

@Composable
private fun EntryRow(title: String, note: String, onClick: () -> Unit) {
    Card(onClick, Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(note.ifEmpty { "Ohne Notiz" }, color = if (note.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
        }
    }
}

/** Eine Spalte pro Woche, Montag oben. Für Vorlesefunktionen ist der Kalender darunter der bedienbare Weg. */
@Composable
private fun Heatmap(span: Span, perDay: Map<LocalDate, Int>, color: Color, onDay: (LocalDate) -> Unit) {
    val start = monday(span.from)
    val weeks = ((monday(span.to).toEpochDay() - start.toEpochDay()) / 7 + 1).toInt()
    val max = perDay.filterKeys { it in span }.values.maxOrNull() ?: 1
    val empty = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.labelSmall.copy(color = muted)
    val measurer = rememberTextMeasurer()
    val labelHeight = with(LocalDensity.current) { measurer.measure("Jan", style).size.height.toDp() } + 4.dp
    fun shade(n: Int) = if (max == 1) color else color.copy(alpha = .35f + .65f * n / max)

    Row {
        Column(Modifier.padding(top = labelHeight, end = 6.dp)) {
            weekdays.forEachIndexed { i, w ->
                Box(Modifier.height(CELL), Alignment.CenterStart) { if (i % 2 == 0) Text(w, style = style, maxLines = 1) }
            }
        }
        // Beginnt am rechten Rand, also bei den neuesten Wochen.
        Row(Modifier.horizontalScroll(rememberScrollState(Int.MAX_VALUE))) {
            Canvas(
                Modifier.size(CELL * weeks, CELL * 7 + labelHeight)
                    .semantics { contentDescription = "Heatmap: ${daysText(perDay.keys.count { it in span })} mit Einträgen" }
                    .pointerInput(span, perDay) {
                        detectTapGestures { o ->
                            val row = ((o.y - labelHeight.toPx()) / CELL.toPx()).toInt()
                            val d = start.plusDays((o.x / CELL.toPx()).toInt() * 7L + row)
                            if (o.y >= labelHeight.toPx() && row in 0..6 && d in span) onDay(d)
                        }
                    },
            ) {
                val cell = CELL.toPx()
                val gap = 2.dp.toPx()
                var d = span.from
                while (d <= span.to) {
                    val i = d.toEpochDay() - start.toEpochDay()
                    drawRoundRect(
                        perDay[d]?.let(::shade) ?: empty,
                        Offset(i / 7 * cell + gap / 2, i % 7 * cell + labelHeight.toPx() + gap / 2),
                        Size(cell - gap, cell - gap), CornerRadius(3.dp.toPx()),
                    )
                    d = d.plusDays(1)
                }
                var free = 0f
                for (m in span.months) {
                    val x = (maxOf(m.atDay(1), span.from).toEpochDay() - start.toEpochDay()) / 7 * cell
                    val text = measurer.measure(monthName(m.monthValue).take(3) + if (m.monthValue == 1) " ${m.year}" else "", style)
                    if (x >= free && x + text.size.width <= size.width) {
                        drawText(text, topLeft = Offset(x, 0f))
                        free = x + text.size.width + gap * 2
                    }
                }
            }
        }
    }
    if (max > 1) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Text("1×", style = style)
        for (n in (if (max <= 5) (1..max).toList() else listOf(1, max / 3, max * 2 / 3, max)).distinct()) {
            Box(Modifier.size(12.dp).background(shade(n), RoundedCornerShape(3.dp)))
        }
        Text("$max× am Tag", style = style)
    }
}

private val CELL = 18.dp

@Composable
private fun Stepper(label: String, unit: String, canForward: Boolean, back: () -> Unit, forward: () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconButton(back) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "$unit zurück") }
        Text(label, style = MaterialTheme.typography.titleLarge)
        IconButton(forward, enabled = canForward) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "$unit vor") }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Tile(label: String, value: String) {
    Card(Modifier.weight(1f)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun Bars(
    values: List<Int>, labels: List<String>, longLabels: List<String>, color: Color,
    selected: Int? = null, onClick: ((Int) -> Unit)? = null,
) {
    val max = maxOf(1, values.max())
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // Bis 13 Balken (ein Jahr) passen nebeneinander, mehr werden gescrollt.
    val scroll = values.size > 13
    Row(Modifier.fillMaxWidth().then(if (scroll) Modifier.horizontalScroll(rememberScrollState(Int.MAX_VALUE)) else Modifier)) {
        values.forEachIndexed { i, v ->
            Column(
                (if (scroll) Modifier.width(30.dp) else Modifier.weight(1f)).clip(RoundedCornerShape(8.dp))
                    .then(if (onClick != null) Modifier.clickable(role = Role.Button) { onClick(i) } else Modifier)
                    .clearAndSetSemanticsIf(onClick == null, "${longLabels[i]}: $v")
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.fillMaxWidth().height(130.dp),
                    Arrangement.Bottom, Alignment.CenterHorizontally,
                ) {
                    if (v > 0) {
                        Text("$v", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                        Spacer(Modifier.height(2.dp))
                        Box(
                            Modifier.padding(horizontal = 3.dp).widthIn(max = 24.dp).fillMaxWidth()
                                .height((100f * v / max).dp)
                                .background(color, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Text(
                    labels[i], Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center, softWrap = false,
                    color = if (i == selected) MaterialTheme.colorScheme.onSurface else muted,
                    fontWeight = if (i == selected) FontWeight.Black else FontWeight.Normal,
                )
            }
        }
    }
}

private fun Modifier.clearAndSetSemanticsIf(clear: Boolean, text: String) =
    if (clear) clearAndSetSemantics { contentDescription = text } else semantics { contentDescription = text }

@Composable
private fun MonthGrid(month: YearMonth, perDay: Map<LocalDate, Int>, today: LocalDate, color: Color, onDay: (LocalDate) -> Unit) {
    Row(Modifier.clearAndSetSemantics { }) {
        for (w in weekdays) Text(
            w, Modifier.weight(1f), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val offset = month.atDay(1).dayOfWeek.value - 1
    val weeks = (offset + month.lengthOfMonth() + 6) / 7
    for (week in 0 until weeks) Row {
        for (wd in 0..6) {
            val n = week * 7 + wd - offset + 1
            if (n !in 1..month.lengthOfMonth()) {
                Spacer(Modifier.weight(1f).height(48.dp))
            } else {
                val d = month.atDay(n)
                val count = perDay[d] ?: 0
                val on = count > 0
                val future = d > today
                Box(
                    Modifier.weight(1f).height(48.dp).clip(CircleShape)
                        .clickable(!future, role = Role.Button) { onDay(d) }
                        .semantics {
                            contentDescription = longDate(d)
                            stateDescription = when (count) { 0 -> "kein Eintrag"; 1 -> "1 Eintrag"; else -> "$count Einträge" }
                        },
                    Alignment.Center,
                ) {
                    Box(
                        Modifier.width(38.dp).height(38.dp)
                            .then(if (on) Modifier.background(color, CircleShape) else Modifier)
                            .then(if (d == today) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                        Alignment.Center,
                    ) {
                        val ink = when {
                            on -> onColor(color)
                            future -> MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Text("$n", Modifier.clearAndSetSemantics { }, color = ink)
                    }
                    if (count > 1) Text(
                        "$count×",
                        Modifier.align(Alignment.TopEnd).clearAndSetSemantics { }
                            .background(MaterialTheme.colorScheme.inverseSurface, CircleShape).padding(horizontal = 4.dp),
                        color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}
