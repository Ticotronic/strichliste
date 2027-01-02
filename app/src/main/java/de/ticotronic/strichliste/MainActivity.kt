package de.ticotronic.strichliste

import android.app.Application
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val prefs by lazy { Prefs(this) }
    val sync: Sync by lazy { Sync(this, store, prefs, scope) }
    val store: Store by lazy {
        Store(this).apply {
            onTracked = {
                prefs.lastTracked = LocalDate.now()
                Reminder.clear(this@App)
                Reminder.schedule(this@App, prefs)
            }
            onEdited = { sync.changed() }
            onChanged = { Widget.updateAll(this@App, this) }
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as App
        Reminder.schedule(app, app.prefs)
        setContent {
            // Datum mitlaufen lassen, damit "Heute" auch nach Mitternacht stimmt.
            var today by remember { mutableStateOf(LocalDate.now()) }
            LaunchedEffect(Unit) { while (true) { today = LocalDate.now(); delay(5_000) } }
            AppTheme { Root(app.store, app.prefs, today, app.sync) }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as App).sync.start()
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xFF8FD5BC), onPrimary = Color(0xFF00382A))
        else -> lightColorScheme(primary = Color(0xFF1B6B54))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Aktionen auf Einträgen, die Liste und Statistik gemeinsam nutzen. */
class Actions(
    /** Trägt sofort ein und bietet danach "Notiz" und "Rückgängig" an. */
    val add: (Category, LocalDate) -> Unit,
    /** Trägt jeden Tag von–bis einmal ein; schon eingetragene Tage bleiben, wie sie sind. */
    val addRange: (Category, LocalDate, LocalDate) -> Unit,
    /** Öffnet den Dialog für Datum, Notiz und Löschen. */
    val edit: (Entry) -> Unit,
    val notify: (String) -> Unit,
)

@Composable
fun Root(store: Store, prefs: Prefs, today: LocalDate, sync: Sync? = null) {
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editId by rememberSaveable { mutableStateOf<Long?>(null) }
    var noteFor by rememberSaveable { mutableStateOf<LongArray?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun show(v: Message) {
        snackbar.currentSnackbarData?.dismiss()
        scope.launch { snackbar.showSnackbar(v) }
    }

    val actions = Actions(
        add = { c, day ->
            val e = store.add(c.id, day)
            val hint = limitHint(store.of(c.id).map { it.day }, c.goal, day, today)?.let { "\n$it" }.orEmpty()
            show(Message("${c.name}: ${longDate(day)} eingetragen$hint", listOf(
                "Notiz" to { editId = e.id },
                "Rückgängig" to { store.entry(e.id)?.let(store::delete) },
            )))
        },
        addRange = { c, from, to ->
            val (known, days) = daysBetween(from, to).partition { d -> store.of(c.id).any { it.day == d } }
            val ids = store.addAll(c.id, days).map { it.id }
            val skipped = if (known.isEmpty()) "" else "\n${daysText(known.size)} ${if (known.size == 1) "war" else "waren"} schon eingetragen"
            val hint = days.lastOrNull { limitHint(store.of(c.id).map { e -> e.day }, c.goal, it, today) != null }
                ?.let { "\n" + limitHint(store.of(c.id).map { e -> e.day }, c.goal, it, today) }.orEmpty()
            show(Message("${c.name}: ${daysText(days.size)} eingetragen (${shortDate(from)} bis ${shortDate(to)})$skipped$hint", listOf(
                "Notiz" to { noteFor = ids.toLongArray() },
                "Rückgängig" to { store.deleteAll(ids.toSet()) },
            )))
        },
        edit = { editId = it.id },
        notify = { show(Message(it)) },
    )

    val open = store.categories.find { it.id == openId }
    if (open == null) {
        HomeScreen(store, prefs, sync, today, snackbar, actions, onOpen = { openId = it })
    } else {
        BackHandler { openId = null }
        DetailScreen(store, prefs, open, today, snackbar, actions, onBack = { openId = null })
    }

    noteFor?.let { ids ->
        NoteDialog("Notiz für ${daysText(ids.size)}", { noteFor = null }) { store.setNotes(ids.toSet(), it); noteFor = null }
    }

    editId?.let(store::entry)?.let { e ->
        EntryDialog(
            e, store.categories.first { it.id == e.categoryId }.name, today,
            onDismiss = { editId = null },
            onSave = { store.update(it); editId = null },
            onDelete = {
                store.delete(e)
                editId = null
                show(Message("Eintrag vom ${longDate(e.day)} gelöscht", listOf("Rückgängig" to { store.restore(e) })))
            },
        )
    }
}
