package de.ticotronic.strichliste

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm")

@Composable
fun SyncDialog(sync: Sync, onDismiss: () -> Unit) = SyncDialogContent(
    sync.account, sync.running, sync.connecting, sync.offline, sync.error, sync.lastSuccess,
    sync::connect, sync::cancelLogin, { sync.start() }, sync::disconnect, onDismiss,
)

@Composable
fun SyncDialogContent(
    account: Account?, running: Boolean, connecting: Boolean, offline: Boolean, error: String?, lastSuccess: Instant?,
    onConnect: (String, (String) -> Unit) -> Unit, onCancelLogin: () -> Unit, onSync: () -> Unit, onDisconnect: () -> Unit, onDismiss: () -> Unit,
) {
    val browser = LocalUriHandler.current
    var server by rememberSaveable { mutableStateOf("") }
    val connect = { onConnect(server) { browser.openUri(it) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nextcloud-Sync") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                when {
                    account != null -> {
                        Text("Verbunden mit ${account.server.removePrefix("https://")} als ${account.userId}")
                        Text(
                            when {
                                running -> "Gleicht gerade ab …"
                                offline -> "Server gerade nicht erreichbar, wird später nachgeholt."
                                lastSuccess != null -> "Zuletzt abgeglichen: ${lastSuccess.atZone(ZoneId.systemDefault()).format(timeFormat)}"
                                else -> "Noch nicht abgeglichen"
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    connecting -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text("Bestätige die Anmeldung im Browser und komm dann hierher zurück.", Modifier.padding(start = 16.dp))
                    }
                    else -> {
                        Text("Speichert alles in der Datei ${Nextcloud.FILE} in deiner Nextcloud und gleicht es mit anderen Geräten ab.")
                        OutlinedTextField(
                            server, { server = it }, Modifier.fillMaxWidth(), label = { Text("Serveradresse") },
                            placeholder = { Text("cloud.example.de") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { connect() }),
                        )
                    }
                }
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                if (account != null) TextButton(onDisconnect) { Text("Verbindung trennen", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            when {
                account != null -> TextButton(onSync, enabled = !running) { Text("Jetzt abgleichen") }
                connecting -> TextButton(onCancelLogin) { Text("Abbrechen") }
                else -> TextButton({ connect() }, enabled = server.isNotBlank()) { Text("Verbinden") }
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Schließen") } },
    )
}
