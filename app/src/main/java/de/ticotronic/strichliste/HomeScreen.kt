package de.ticotronic.strichliste

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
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
import androidx.compose.material.icons.filled.Warning
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    store: Store, prefs: Prefs, sync: Sync?, today: LocalDate, snackbar: SnackbarHostState,
    actions: Actions, onOpen: (Long) -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    var creating by rememberSaveable { mutableStateOf(false) }
    var pickingFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var reminder by rememberSaveable { mutableStateOf(false) }
    var syncing by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    val exporter = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri != null) actions.notify(
            runCatching {
                resolver.openOutputStream(uri, "wt")!!.use { it.write(store.export().toByteArray()) }
            }.fold({ "Sicherung gespeichert" }, { "Sicherung konnte nicht gespeichert werden" })
        )
    }
    val importer = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) actions.notify(
            runCatching { store.import(resolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }) }
                .fold({ "Import fertig, neue Einträge: $it" }, { "Das ist keine gültige Strichliste-Sicherung" })
        )
    }

    Scaffold(
        topBar = {
            TopAppBar({ Text("Strichliste") }, actions = {
                if (sync?.error != null && sync.account != null) IconButton({ syncing = true }) {
                    Icon(Icons.Default.Warning, "Problem beim Nextcloud-Sync", tint = MaterialTheme.colorScheme.error)
                }
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Menü") }
                DropdownMenu(menu, { menu = false }) {
                    if (sync != null) DropdownMenuItem({ Text("Nextcloud-Sync") }, { menu = false; syncing = true })
                    DropdownMenuItem({ Text("Erinnerung") }, { menu = false; reminder = true })
                    DropdownMenuItem({ Text("Sicherung speichern") }, {
                        menu = false; exporter.launch("strichliste-$today.json")
                    }, enabled = store.categories.isNotEmpty())
                    DropdownMenuItem({ Text("Sicherung einlesen") }, {
                        menu = false; importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                    })
                }
            })
        },
        snackbarHost = { Messages(snackbar) },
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
                CategoryCard(c, store.of(c.id), today, actions, { pickingFor = c.id }, { onOpen(c.id) })
            }
        }
    }

    if (creating) {
        val used = store.categories.map { it.color }
        CategoryDialog(
            "Neue Kategorie", "", (0..7).minBy { i -> used.count { it == i } }, null, store.categories.map { it.name },
            { creating = false },
        ) { name, color, goal -> store.addCategory(name, color, goal); creating = false }
    }

    store.categories.find { it.id == pickingFor }?.let { c ->
        DayOrRangePicker(
            c.name, today, store.of(c.id).mapTo(mutableSetOf()) { it.day }, { pickingFor = null },
            onDay = { pickingFor = null; actions.add(c, it) },
            onRange = { from, to -> pickingFor = null; actions.addRange(c, from, to) },
        )
    }

    if (syncing && sync != null) SyncDialog(sync) { syncing = false }

    if (reminder) ReminderDialog(prefs) { reminder = false }
}

@Composable
private fun CategoryCard(
    c: Category, entries: List<Entry>, today: LocalDate,
    actions: Actions, onPick: () -> Unit, onOpen: () -> Unit,
) {
    val yesterday = today.minusDays(1)
    val span = Period().span(null, today)
    Card(onOpen, Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).background(categoryColor(c.color), CircleShape))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        entries.lastOrNull()?.let { "Zuletzt ${ago(it.day, today)}" } ?: "Noch kein Eintrag",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${entries.count { it.day in span }}×", style = MaterialTheme.typography.headlineMedium)
                    Text("12 Monate", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            c.goal?.let { g ->
                GoalBar(g, entries.map { it.day }, today, categoryColor(c.color), Modifier.padding(top = 12.dp))
            }
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DayChip("Heute", entries.count { it.day == today }) { actions.add(c, today) }
                DayChip("Gestern", entries.count { it.day == yesterday }) { actions.add(c, yesterday) }
                FilterChip(false, onPick, { Text("Datum") }, leadingIcon = { Icon(Icons.Default.DateRange, null, Modifier.size(18.dp)) })
            }
        }
    }
}

/** Jeder Tipp trägt einen weiteren Eintrag ein; ab zweien zeigt der Knopf die Anzahl. */
@Composable
private fun DayChip(label: String, count: Int, onClick: () -> Unit) = FilterChip(
    count > 0, onClick, { Text(if (count > 1) "$label $count×" else label) },
    leadingIcon = { Icon(if (count > 0) Icons.Default.Check else Icons.Default.Add, null, Modifier.size(18.dp)) },
)

@Composable
private fun ReminderDialog(prefs: Prefs, onDismiss: () -> Unit) {
    val context = LocalContext.current
    fun allowed() = NotificationManagerCompat.from(context).areNotificationsEnabled()
    var permitted by remember { mutableStateOf(allowed()) }
    fun change(block: () -> Unit) { block(); Reminder.schedule(context, prefs) }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { permitted = allowed() }
    val settings = rememberLauncherForActivityResult(StartActivityForResult()) { permitted = allowed() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Erinnerung") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Meldet sich gegen 19 Uhr, wenn du länger in keiner Kategorie etwas eingetragen hast.")
                Row(
                    Modifier.fillMaxWidth().toggleable(prefs.reminderOn, role = Role.Switch) { on ->
                        change { prefs.reminderOn = on }
                        if (on && !permitted && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Erinnern", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(prefs.reminderOn, null)
                }
                if (prefs.reminderOn) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Nach ${daysDative(prefs.reminderDays)}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        FilledTonalIconButton({ change { prefs.reminderDays-- } }, enabled = prefs.reminderDays > 1) {
                            Text("−", Modifier.semantics { contentDescription = "Weniger Tage" }, style = MaterialTheme.typography.titleLarge)
                        }
                        FilledTonalIconButton({ change { prefs.reminderDays++ } }, enabled = prefs.reminderDays < 90) {
                            Icon(Icons.Default.Add, "Mehr Tage")
                        }
                    }
                    if (!permitted) {
                        Text("Benachrichtigungen sind für die App gesperrt, es kommt also keine Erinnerung.", color = MaterialTheme.colorScheme.error)
                        TextButton({
                            settings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        }) { Text("In den Einstellungen erlauben") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Fertig") } },
    )
}
