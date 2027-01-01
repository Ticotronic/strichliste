package de.ticotronic.strichliste

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val light = listOf(0xFF257DE0, 0xFFF47230, 0xFF00B894, 0xFFF2A600, 0xFFEE7FAC, 0xFF008A17, 0xFF6A4CE2, 0xFFEC4647)
private val dark = listOf(0xFF338CED, 0xFFE76624, 0xFF00A888, 0xFFD28E05, 0xFFE24D8B, 0xFF0AAC23, 0xFF9887EF, 0xFFEB6263)
private val colorNames = listOf("Blau", "Orange", "Türkis", "Gelb", "Pink", "Grün", "Violett", "Rot")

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
    title: String, name: String, color: Int, taken: List<String>,
    onDismiss: () -> Unit, onSave: (String, Int) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(name) }
    var selected by rememberSaveable { mutableIntStateOf(color) }
    val clean = text.trim()
    val duplicate = taken.any { it.equals(clean, ignoreCase = true) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
            }
        },
        confirmButton = {
            TextButton({ onSave(clean, selected) }, enabled = clean.isNotEmpty() && !duplicate) { Text("Speichern") }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PastDatePicker(title: String, initial: LocalDate, today: LocalDate, confirm: String, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val last = today.toEpochDay() * DAY_MS
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.toEpochDay() * DAY_MS,
        yearRange = 2000..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= last
            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(
        onDismiss,
        confirmButton = {
            TextButton({ state.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(it / DAY_MS)) } }, enabled = state.selectedDateMillis != null) {
                Text(confirm)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    ) { DatePicker(state, title = { Text(title, Modifier.padding(start = 24.dp, top = 16.dp)) }) }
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
