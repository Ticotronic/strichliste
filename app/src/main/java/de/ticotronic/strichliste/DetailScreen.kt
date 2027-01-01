package de.ticotronic.strichliste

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
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.SnackbarHost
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    store: Store, c: Category, today: LocalDate, snackbar: SnackbarHostState,
    setEntry: SetEntry, onBack: () -> Unit,
) {
    val days = store.days(c.id)
    val now = YearMonth.from(today)
    // Ein einziger Zustand für Jahr und Kalendermonat, damit beides nie auseinanderläuft.
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(days.maxOrNull() ?: today).toString()) }
    val month = YearMonth.parse(monthText)
    fun show(m: YearMonth) { monthText = minOf(m, now).toString() }

    val s = remember(days, month.year, today) { yearStats(days, month.year, today) }
    val color = categoryColor(c.color)
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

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
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Stepper("${month.year}", "Jahr", month.year < today.year, { show(month.minusYears(1)) }, { show(month.plusYears(1)) })

            Row(verticalAlignment = Alignment.Bottom) {
                Text("${s.total}×", style = MaterialTheme.typography.displayLarge)
                Column(Modifier.padding(start = 12.dp, bottom = 10.dp)) {
                    Text("Ø ${"%.1f".format(Locale.GERMAN, s.perWeek)} pro Woche", style = MaterialTheme.typography.titleMedium)
                    s.previousYear?.let {
                        val until = if (month.year == today.year) " bis zum gleichen Tag" else ""
                        Text("${month.year - 1}$until: $it×", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("Zuletzt", days.maxOrNull()?.let { ago(it, today) } ?: "–")
                Tile("Längste Serie", if (s.total == 0) "–" else daysText(s.longestStreak))
                Tile("Längste Pause", if (s.total == 0) "–" else daysText(s.longestPause))
            }

            Section("Pro Monat") {
                Bars(
                    s.perMonth, (1..12).map { monthName(it).take(1) }, (1..12).map(::monthName), color,
                    selected = month.monthValue - 1,
                    enabled = { YearMonth.of(month.year, it + 1) <= now },
                ) { show(YearMonth.of(month.year, it + 1)) }
            }

            Section("Kalender") {
                Stepper(
                    "${monthName(month.monthValue)} ${month.year}", "Monat", month < now,
                    { show(month.minusMonths(1)) }, { show(month.plusMonths(1)) },
                )
                MonthGrid(month, days, today, color) { d -> setEntry(c, d, d !in days) }
                Text(
                    "Tippe auf einen Tag, um ihn ein- oder auszutragen.",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Section("Nach Wochentag") { Bars(s.perWeekday, weekdays, weekdaysLong, color) }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (editing) CategoryDialog(
        "Kategorie bearbeiten", c.name, c.color, (store.categories - c).map { it.name }, { editing = false },
    ) { name, col -> store.updateCategory(c.copy(name = name, color = col)); editing = false }

    if (deleting) AlertDialog(
        { deleting = false },
        title = { Text("„${c.name}“ löschen?") },
        text = { Text("Alle Einträge dieser Kategorie (${days.size}) werden endgültig gelöscht.") },
        confirmButton = {
            TextButton({ deleting = false; onBack(); store.deleteCategory(c.id) }) {
                Text("Löschen", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton({ deleting = false }) { Text("Abbrechen") } },
    )
}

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
    selected: Int? = null, enabled: (Int) -> Boolean = { true }, onClick: ((Int) -> Unit)? = null,
) {
    val max = maxOf(1, values.max())
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth()) {
        values.forEachIndexed { i, v ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                    .then(if (onClick != null) Modifier.clickable(enabled(i), role = Role.Button) { onClick(i) } else Modifier)
                    .clearAndSetSemanticsIf(onClick == null, "${longLabels[i]}: $v")
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.fillMaxWidth().height(130.dp),
                    Arrangement.Bottom, Alignment.CenterHorizontally,
                ) {
                    if (v > 0) {
                        Text("$v", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(2.dp))
                        Box(
                            Modifier.padding(horizontal = 3.dp).widthIn(max = 24.dp).fillMaxWidth()
                                .height((104f * v / max).dp)
                                .background(color, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Text(
                    labels[i], Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium,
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
private fun MonthGrid(month: YearMonth, days: Set<LocalDate>, today: LocalDate, color: Color, onToggle: (LocalDate) -> Unit) {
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
                val on = d in days
                val future = d > today
                Box(
                    Modifier.weight(1f).height(48.dp).clip(CircleShape)
                        .toggleable(on, enabled = !future, role = Role.Checkbox) { onToggle(d) }
                        .semantics { contentDescription = longDate(d) },
                    Alignment.Center,
                ) {
                    Box(
                        Modifier.width(38.dp).height(38.dp)
                            .then(if (on) Modifier.background(color, CircleShape) else Modifier)
                            .then(if (d == today) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                        Alignment.Center,
                    ) {
                        Text(
                            "$n", Modifier.clearAndSetSemantics { },
                            color = when {
                                on -> onColor(color)
                                future -> MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            }
        }
    }
}
