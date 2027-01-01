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
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

class App : Application() {
    val store by lazy { Store(this) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            // Datum mitlaufen lassen, damit "Heute" auch nach Mitternacht stimmt.
            var today by remember { mutableStateOf(LocalDate.now()) }
            LaunchedEffect(Unit) { while (true) { today = LocalDate.now(); delay(5_000) } }
            AppTheme { Root((application as App).store, today) }
        }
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

/** Trägt ein oder aus und bietet immer "Rückgängig" an. */
typealias SetEntry = (Category, LocalDate, Boolean) -> Unit

@Composable
fun Root(store: Store, today: LocalDate) {
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun notify(text: String, undo: (() -> Unit)? = null) {
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            val r = snackbar.showSnackbar(text, if (undo != null) "Rückgängig" else null, duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) undo?.invoke()
        }
    }

    val setEntry: SetEntry = { c, day, present ->
        if ((day in store.days(c.id)) == present) {
            notify("${c.name}: ${longDate(day)} ist schon eingetragen")
        } else {
            store.set(c.id, day, present)
            notify("${c.name}: ${longDate(day)} ${if (present) "eingetragen" else "entfernt"}") {
                store.set(c.id, day, !present)
            }
        }
    }

    val open = store.categories.find { it.id == openId }
    if (open == null) {
        HomeScreen(store, today, snackbar, setEntry, { notify(it) }, onOpen = { openId = it })
    } else {
        BackHandler { openId = null }
        DetailScreen(store, open, today, snackbar, setEntry, onBack = { openId = null })
    }
}
