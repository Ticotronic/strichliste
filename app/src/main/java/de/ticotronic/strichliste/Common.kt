package de.ticotronic.strichliste

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val light = listOf(0xFF257DE0, 0xFFF47230, 0xFF00B894, 0xFFF2A600, 0xFFEE7FAC, 0xFF008A17, 0xFF6A4CE2, 0xFFEC4647)
private val dark = listOf(0xFF338CED, 0xFFE76624, 0xFF00A888, 0xFFD28E05, 0xFFE24D8B, 0xFF0AAC23, 0xFF9887EF, 0xFFEB6263)
private val colorNames = listOf("Blau", "Orange", "Türkis", "Gelb", "Pink", "Grün", "Violett", "Rot")

/** Für das Widget, das nicht mit Compose gezeichnet wird. */
fun categoryArgb(index: Int): Int = light[index.mod(light.size)].toInt()

@Composable
fun categoryColor(index: Int): Color =
    Color((if (isSystemInDarkTheme()) dark else light)[index.mod(light.size)])

/** Schwarz oder Weiß, je nachdem, was auf der Farbe stärker kontrastiert. */
fun onColor(c: Color): Color = if (c.luminance() > 0.18f) Color.Black else Color.White

private val longFormat = DateTimeFormatter.ofPattern("EEE, d. MMMM yyyy", Locale.GERMAN)
fun longDate(d: LocalDate): String = d.format(longFormat)

private val shortFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN)
fun shortDate(d: LocalDate): String = d.format(shortFormat)

fun ago(day: LocalDate, today: LocalDate): String = when (val n = today.toEpochDay() - day.toEpochDay()) {
    0L -> "heute"
    1L -> "gestern"
    else -> "vor $n Tagen"
}

fun daysDative(n: Int) = if (n == 1) "1 Tag" else "$n Tagen"
fun daysText(n: Int) = if (n == 1) "1 Tag" else "$n Tage"

@Composable
fun CategoryDialog(
    title: String, name: String, color: Int, goal: Goal?, taken: List<String>,
    onDismiss: () -> Unit, onSave: (String, Int, Goal?) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(name) }
    var selected by rememberSaveable { mutableIntStateOf(color) }
    var hasGoal by rememberSaveable { mutableStateOf(goal != null) }
    var atMost by rememberSaveable { mutableStateOf(goal?.atMost == true) }
    var countText by rememberSaveable { mutableStateOf("${goal?.count ?: 2}") }
    var unit by rememberSaveable { mutableStateOf(goal?.unit ?: GoalUnit.WEEK) }
    val count = countText.toIntOrNull()?.takeIf { it in 1..9999 }
    val clean = text.trim()
    val duplicate = taken.any { it.equals(clean, ignoreCase = true) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    text, { text = it },
                    Modifier.fillMaxWidth().focusRequester(focus),
                    label = { Text("Name") },
                    placeholder = { Text("z. B. Fitnessstudio") },
                    singleLine = true,
                    isError = duplicate,
                    supportingText = if (duplicate) ({ Text("Diese Kategorie gibt es schon") }) else null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                for (row in 0..1) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    for (i in row * 4 until row * 4 + 4) ColorChoice(i, i == selected) { selected = i }
                }
                Column {
                    Text("Ziel", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!hasGoal, { hasGoal = false }, { Text("Kein Ziel") })
                        FilterChip(hasGoal && !atMost, { hasGoal = true; atMost = false }, { Text("Mindestens") })
                        FilterChip(hasGoal && atMost, { hasGoal = true; atMost = true }, { Text("Höchstens") })
                    }
                    if (hasGoal) {
                        OutlinedTextField(
                            countText, { countText = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(),
                            label = { Text("Wie oft") }, suffix = { Text("×") }, singleLine = true, isError = count == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((u, label) in listOf(GoalUnit.WEEK to "pro Woche", GoalUnit.MONTH to "pro Monat", GoalUnit.YEAR to "pro Jahr"))
                                FilterChip(unit == u, { unit = u }, { Text(label) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                { onSave(clean, selected, if (hasGoal) Goal(count!!, unit, atMost) else null) },
                enabled = clean.isNotEmpty() && !duplicate && (!hasGoal || count != null),
            ) { Text("Speichern") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun ColorChoice(index: Int, selected: Boolean, onClick: () -> Unit) {
    val c = categoryColor(index)
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = colorNames[index] }
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
            .padding(6.dp).background(c, CircleShape),
        Alignment.Center,
    ) { if (selected) Icon(Icons.Default.Check, null, tint = onColor(c)) }
}

/** Meldung mit beliebig vielen Knöpfen (das normale Snackbar-Objekt kann nur einen). */
class Message(override val message: String, val buttons: List<Pair<String, () -> Unit>> = emptyList()) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = if (buttons.isEmpty()) SnackbarDuration.Short else SnackbarDuration.Long
}

@Composable
fun Messages(state: SnackbarHostState) = SnackbarHost(state) { data ->
    val buttons = (data.visuals as? Message)?.buttons.orEmpty()
    Snackbar(
        Modifier.padding(12.dp),
        action = if (buttons.isEmpty()) null else ({
            Row {
                for ((label, onClick) in buttons) TextButton({ data.dismiss(); onClick() }) {
                    Text(label, color = MaterialTheme.colorScheme.inversePrimary)
                }
            }
        }),
        actionOnNewLine = buttons.size > 1,
    ) { Text(data.visuals.message) }
}

private const val DAY_MS = 86_400_000L

fun daysBetween(from: LocalDate, to: LocalDate): List<LocalDate> =
    (from.toEpochDay()..to.toEpochDay()).map(LocalDate::ofEpochDay)

@OptIn(ExperimentalMaterial3Api::class)
private class PastDates(private val today: LocalDate) : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today.toEpochDay() * DAY_MS
    override fun isSelectableYear(year: Int) = year <= today.year
}

private fun Long.toDay(): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(this, DAY_MS))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PastDatePicker(title: String, initial: LocalDate, today: LocalDate, confirm: String, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.toEpochDay() * DAY_MS, yearRange = 2000..today.year, selectableDates = PastDates(today),
    )
    DatePickerDialog(
        onDismiss,
        confirmButton = {
            TextButton({ state.selectedDateMillis?.let { onPick(it.toDay()) } }, enabled = state.selectedDateMillis != null) { Text(confirm) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    ) { DatePicker(state, title = { Text(title, Modifier.padding(start = 24.dp, top = 16.dp)) }) }
}

/** Zum Eintragen: ein einzelner Tag oder von–bis. [taken]: Tage, die beim Zeitraum übersprungen werden. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayOrRangePicker(
    title: String, today: LocalDate, taken: Set<LocalDate>,
    onDismiss: () -> Unit, onDay: (LocalDate) -> Unit, onRange: (LocalDate, LocalDate) -> Unit,
) {
    var ranged by rememberSaveable { mutableStateOf(false) }
    val single = rememberDatePickerState(
        initialSelectedDateMillis = today.minusDays(2).toEpochDay() * DAY_MS, yearRange = 2000..today.year, selectableDates = PastDates(today),
    )
    val range = rememberDateRangePickerState(
        initialDisplayedMonthMillis = today.toEpochDay() * DAY_MS, yearRange = 2000..today.year, selectableDates = PastDates(today),
    )
    val from = range.selectedStartDateMillis?.toDay()
    val to = range.selectedEndDateMillis?.toDay()
    val all = if (from != null && to != null) daysBetween(from, to) else emptyList()
    val new = all.count { it !in taken }
    DatePickerDialog(
        onDismiss,
        confirmButton = {
            if (ranged) TextButton({ onRange(from!!, to!!) }, enabled = new > 0) {
                Text(if (new > 0) "${daysText(new)} eintragen" else "Eintragen")
            } else TextButton({ onDay(single.selectedDateMillis!!.toDay()) }, enabled = single.selectedDateMillis != null) { Text("Eintragen") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    ) {
        Column { // der Dialog selbst stapelt seinen Inhalt übereinander
            Text(title, Modifier.padding(start = 24.dp, top = 12.dp, end = 24.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(8.dp)) {
                FilterChip(!ranged, { ranged = false }, { Text("Ein Tag") })
                FilterChip(ranged, { ranged = true }, { Text("Von–bis") })
            }
            if (ranged) {
                Text(
                    when {
                        from == null -> "Ersten Tag antippen"
                        to == null -> "${shortDate(from)} bis … letzten Tag antippen"
                        else -> "${shortDate(from)} bis ${shortDate(to)}" + if (all.size > new) "\n${all.size - new} davon schon eingetragen" else ""
                    },
                    Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium, minLines = 2,
                )
                DateRangePicker(range, Modifier.weight(1f), title = null, headline = null, showModeToggle = false)
            } else Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                // Ohne die große Datumszeile, sonst passt der Umschalter nicht mehr in den Dialog.
                DatePicker(single, title = null, headline = null, showModeToggle = false)
            }
        }
    }
}

@Composable
fun NoteDialog(title: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Notiz") }, minLines = 2, maxLines = 6,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        },
        confirmButton = { TextButton({ onSave(note.trim()) }) { Text("Speichern") } },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
fun EntryDialog(
    entry: Entry, category: String, today: LocalDate,
    onDismiss: () -> Unit, onSave: (Entry) -> Unit, onDelete: () -> Unit,
) {
    var note by rememberSaveable(entry.id) { mutableStateOf(entry.note) }
    var day by rememberSaveable(entry.id) { mutableLongStateOf(entry.day.toEpochDay()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val date = LocalDate.ofEpochDay(day)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(category) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ picking = true }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.DateRange, "Datum ändern")
                    Text(longDate(date), Modifier.padding(start = 8.dp))
                }
                OutlinedTextField(
                    note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Notiz") }, minLines = 2, maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                TextButton(onDelete) { Text("Eintrag löschen", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton({ onSave(entry.copy(day = date, note = note.trim())) }) { Text("Speichern") } },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    )
    if (picking) PastDatePicker(category, date, today, "Übernehmen", { picking = false }) { day = it.toEpochDay(); picking = false }
}

/** Fortschritt im laufenden Abschnitt: Balken plus Text, nie nur Farbe. */
@Composable
fun GoalBar(goal: Goal, days: List<LocalDate>, today: LocalDate, color: Color, modifier: Modifier = Modifier) {
    val p = goalProgress(days, goal, today)
    val whenText = when (goal.unit) { GoalUnit.WEEK -> "diese Woche"; GoalUnit.MONTH -> "diesen Monat"; GoalUnit.YEAR -> "dieses Jahr" }
    val over = p.done - p.target
    val state = when {
        goal.atMost && over > 0 -> "$over× darüber"
        goal.atMost && over == 0 -> "Grenze erreicht"
        goal.atMost -> "noch ${-over}× frei"
        p.reached -> "Ziel erreicht"
        goal.unit == GoalUnit.WEEK -> "noch ${p.target - p.done}×"
        p.behind > 0 -> "${p.behind}× hinter Plan"
        else -> "im Plan"
    }
    Column(modifier.semantics(mergeDescendants = true) {}) {
        val track = MaterialTheme.colorScheme.outlineVariant
        val error = if (isSystemInDarkTheme()) Color(0xFFFF6659) else MaterialTheme.colorScheme.error
        // Obergrenze: ab „erreicht“ gelb, alles darüber rot. Der Text sagt immer dasselbe wie die Farbe.
        val fill = if (goal.atMost && over >= 0) (if (isSystemInDarkTheme()) Color(0xFFFFB95C) else Color(0xFFD98200)) else color
        val steps = if (goal.atMost) maxOf(p.target, p.done) else p.target
        // Wenige Schritte einzeln zeigen, viele als durchgehenden Balken.
        if (steps <= 10) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (i in 1..steps) Box(
                Modifier.weight(1f).height(6.dp)
                    .background(if (i > p.target) error else if (i <= p.done) fill else track, RoundedCornerShape(3.dp))
            )
        } else Box(Modifier.fillMaxWidth().height(6.dp).background(track, RoundedCornerShape(3.dp))) {
            Box(Modifier.fillMaxWidth(minOf(1f, p.done / p.target.toFloat())).height(6.dp)
                .background(if (goal.atMost && over > 0) error else fill, RoundedCornerShape(3.dp)))
        }
        Text(
            "${p.done} von ${p.target} $whenText · $state", Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
