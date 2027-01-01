package de.ticotronic.strichliste

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate

private const val DAY_MS = 86_400_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    store: Store, today: LocalDate, snackbar: SnackbarHostState,
    setEntry: SetEntry, notify: (String) -> Unit, onOpen: (Long) -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    var creating by rememberSaveable { mutableStateOf(false) }
    var pickingFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var menu by remember { mutableStateOf(false) }

    val exporter = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri != null) notify(
            runCatching {
                resolver.openOutputStream(uri, "wt")!!.use { it.write(store.export().toByteArray()) }
            }.fold({ "Sicherung gespeichert" }, { "Sicherung konnte nicht gespeichert werden" })
        )
    }
    val importer = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) notify(
            runCatching { store.import(resolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }) }
                .fold({ "Import fertig, neue Einträge: $it" }, { "Das ist keine gültige Strichliste-Sicherung" })
        )
    }

    Scaffold(
        topBar = {
            TopAppBar({ Text("Strichliste") }, actions = {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Menü") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Sicherung speichern") }, {
                        menu = false; exporter.launch("strichliste-$today.json")
                    }, enabled = store.categories.isNotEmpty())
                    DropdownMenuItem({ Text("Sicherung einlesen") }, {
                        menu = false; importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                    })
                }
            })
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton({ creating = true }) {
                Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Kategorie")
            }
        },
    ) { pad ->
        if (store.categories.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(pad).padding(32.dp), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Was möchtest du zählen?", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Lege eine Kategorie an, zum Beispiel Fitnessstudio. Danach reicht ein Tipp auf „Heute“ oder „Gestern“.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                }
            }
        } else LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(store.categories, key = { it.id }) { c ->
                CategoryCard(c, store.days(c.id), today, setEntry, { pickingFor = c.id }, { onOpen(c.id) })
            }
        }
    }

    if (creating) {
        val used = store.categories.map { it.color }
        CategoryDialog(
            "Neue Kategorie", "", (0..7).minBy { i -> used.count { it == i } }, store.categories.map { it.name },
            { creating = false },
        ) { name, color -> store.addCategory(name, color); creating = false }
    }

    store.categories.find { it.id == pickingFor }?.let { c ->
        val last = today.toEpochDay() * DAY_MS
        val state = rememberDatePickerState(
            initialSelectedDateMillis = last - 2 * DAY_MS,
            yearRange = 2000..today.year,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= last
                override fun isSelectableYear(year: Int) = year <= today.year
            },
        )
        DatePickerDialog(
            { pickingFor = null },
            confirmButton = {
                TextButton({
                    pickingFor = null
                    state.selectedDateMillis?.let { setEntry(c, LocalDate.ofEpochDay(it / DAY_MS), true) }
                }, enabled = state.selectedDateMillis != null) { Text("Eintragen") }
            },
            dismissButton = { TextButton({ pickingFor = null }) { Text("Abbrechen") } },
        ) { DatePicker(state, title = { Text(c.name, Modifier.padding(start = 24.dp, top = 16.dp)) }) }
    }
}

@Composable
private fun CategoryCard(
    c: Category, days: Set<LocalDate>, today: LocalDate,
    setEntry: SetEntry, onPick: () -> Unit, onOpen: () -> Unit,
) {
    val yesterday = today.minusDays(1)
    Card(onOpen, Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).background(categoryColor(c.color), CircleShape))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        days.maxOrNull()?.let { "Zuletzt ${ago(it, today)}" } ?: "Noch kein Eintrag",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${days.count { it.year == today.year }}×", style = MaterialTheme.typography.headlineMedium)
                    Text("in ${today.year}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DayChip("Heute", today in days) { setEntry(c, today, today !in days) }
                DayChip("Gestern", yesterday in days) { setEntry(c, yesterday, yesterday !in days) }
                FilterChip(false, onPick, { Text("Datum") }, leadingIcon = { Icon(Icons.Default.DateRange, null, Modifier.size(18.dp)) })
            }
        }
    }
}

@Composable
private fun DayChip(label: String, on: Boolean, onClick: () -> Unit) = FilterChip(
    on, onClick, { Text(label) },
    leadingIcon = { Icon(if (on) Icons.Default.Check else Icons.Default.Add, null, Modifier.size(18.dp)) },
)
