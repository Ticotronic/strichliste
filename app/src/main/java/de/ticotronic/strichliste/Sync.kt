package de.ticotronic.strichliste

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

private class BrokenFile(cause: Exception) : Exception(cause)

/** Gleicht den Bestand mit der Datei in der Nextcloud ab. [scope] läuft auf dem Haupt-Thread, nur das Netz nicht. */
class Sync(private val context: Context, private val store: Store, private val prefs: Prefs, private val scope: CoroutineScope) {
    private val sp = context.getSharedPreferences("account", Context.MODE_PRIVATE) // nicht in Backups, siehe data_extraction.xml

    var account by mutableStateOf(load())
        private set
    var running by mutableStateOf(false)
        private set
    /** Wartet auf die Bestätigung im Browser. */
    var connecting by mutableStateOf(false)
        private set
    /** Braucht Aufmerksamkeit. Fehlendes Netz ist kein Fehler, sondern [offline]. */
    var error by mutableStateOf<String?>(null)
        private set
    var offline by mutableStateOf(false)
        private set
    var lastSuccess by mutableStateOf(sp.getLong("lastSuccess", 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli))
        private set

    private val mutex = Mutex()
    private var pending: Job? = null
    private var login: Job? = null

    private fun load(): Account? {
        val server = sp.getString("server", null) ?: return null
        return Account(server, sp.getString("loginName", "")!!, sp.getString("appPassword", "")!!, sp.getString("userId", "")!!)
    }

    /** Nach einer Änderung: kurz sammeln, dann abgleichen. Der Job springt ein, falls das System die App vorher beendet. */
    fun changed() {
        if (account == null) return
        jobs().schedule(
            job(JOB_ONCE).setMinimumLatency(15_000).setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build()
        )
        start(2_000)
    }

    fun start(delayMs: Long = 0) {
        if (account == null) return
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            pending = null // ab hier nicht mehr abbrechen
            run()
        }
    }

    /** True, wenn alles abgeglichen ist oder ein neuer Versuch nichts bringen würde. */
    suspend fun run(): Boolean = mutex.withLock {
        val account = account ?: return true
        running = true
        try {
            exchange(Nextcloud(account))
            if (this.account != account) return true // währenddessen getrennt
            error = null
            offline = false
            lastSuccess = Instant.now().also { sp.edit { putLong("lastSuccess", it.toEpochMilli()) } }
            jobs().cancel(JOB_ONCE)
            true
        } catch (e: HttpError) {
            error = when (e.code) {
                401 -> "Anmeldung nicht mehr gültig. Bitte trennen und neu verbinden."
                403 -> "Der Server verweigert den Zugriff auf die Datei."
                423 -> "Die Datei ist auf dem Server gerade gesperrt."
                507 -> "Der Speicherplatz in der Nextcloud ist voll."
                else -> "Der Server meldet Fehler ${e.code}."
            }
            e.code in 400..499 && e.code != 423 && e.code != 429
        } catch (e: IOException) {
            offline = true
            if (e is javax.net.ssl.SSLException) error = "Keine sichere Verbindung: Das Zertifikat des Servers wird nicht akzeptiert."
            false
        } catch (e: SyncData.NewerVersion) {
            error = "Die Datei stammt von einer neueren Version. Bitte die App aktualisieren."
            true
        } catch (e: BrokenFile) {
            error = BROKEN
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // der Sync darf die App nie mitreißen
            error = "Unerwarteter Fehler beim Abgleich: ${e.message ?: e.javaClass.simpleName}"
            true
        } finally {
            running = false
        }
    }

    private suspend fun exchange(cloud: Nextcloud) {
        repeat(5) {
            val file = withContext(Dispatchers.IO) { cloud.read() }
            val remote = file?.let { f ->
                try { SyncData.parse(f.text) }
                catch (e: SyncData.NewerVersion) { throw e }
                catch (e: Exception) { throw BrokenFile(e) }
            }
            val local = store.syncData()
            val merged = merge(local, remote ?: SyncData.EMPTY)
            if (merged != local) {
                store.applySync(merged)
                noteTracked(merged.entries.values.filter { !it.deleted && it.uid !in local.entries }.maxOfOrNull { it.mod })
            }
            if (merged == remote) return
            if (withContext(Dispatchers.IO) { cloud.write(merged.toJson(), file?.etag) }) return
            // Zwischen Lesen und Schreiben hat ein anderes Gerät geschrieben: mit dessen Stand noch einmal.
        }
        throw HttpError(412)
    }

    /** Auch am PC Eingetragenes zählt für die Erinnerung als getrackt. */
    private fun noteTracked(mod: Long?) {
        val day = Instant.ofEpochMilli(mod ?: return).atZone(ZoneId.systemDefault()).toLocalDate().coerceAtMost(LocalDate.now())
        if (day > prefs.lastTracked) {
            prefs.lastTracked = day
            Reminder.schedule(context, prefs)
        }
    }

    /** [open] zeigt die Anmeldeseite im Browser. */
    fun connect(input: String, open: (String) -> Unit) {
        val server = Nextcloud.normalize(input)
        if (server == null) {
            error = "Bitte eine https-Adresse eingeben, z. B. cloud.example.de"
            return
        }
        login?.cancel()
        error = null
        connecting = true
        login = scope.launch {
            try {
                val flow = withContext(Dispatchers.IO) { Nextcloud.Login.start(server) }
                open(flow.page)
                val end = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(20) // so lange gilt die Anfrage
                while (System.currentTimeMillis() < end) {
                    delay(2_000)
                    // Solange der Browser vorn ist, kann das Netz kurz fehlen: einfach weiter fragen.
                    val a = try { withContext(Dispatchers.IO) { flow.poll() } } catch (e: HttpError) { throw e } catch (e: IOException) { null }
                    if (a != null) { connected(a); return@launch }
                }
                error = "Die Anmeldung wurde nicht bestätigt."
            } catch (e: HttpError) {
                error = "Unter dieser Adresse antwortet keine Nextcloud (Fehler ${e.code})."
            } catch (e: JSONException) {
                error = "Unter dieser Adresse antwortet keine Nextcloud."
            } catch (e: javax.net.ssl.SSLException) {
                error = "Keine sichere Verbindung: Das Zertifikat des Servers wird nicht akzeptiert."
            } catch (e: IOException) {
                error = "Server nicht erreichbar. Stimmt die Adresse, und darf die App ins Netzwerk?"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // z. B. kein Browser installiert
                error = "Die Anmeldeseite ließ sich nicht öffnen."
            } finally {
                connecting = false
            }
        }
    }

    fun cancelLogin() { login?.cancel() }

    fun connected(a: Account) {
        sp.edit { putString("server", a.server); putString("loginName", a.loginName); putString("appPassword", a.appPassword); putString("userId", a.userId) }
        account = a
        jobs().schedule(job(JOB_PERIODIC).setPeriodic(TimeUnit.HOURS.toMillis(3)).build())
        start()
    }

    /** Daten bleiben auf dem Handy und in der Nextcloud. */
    fun disconnect() {
        val old = account ?: return
        pending?.cancel()
        jobs().cancel(JOB_ONCE)
        jobs().cancel(JOB_PERIODIC)
        sp.edit { clear() }
        account = null
        error = null
        offline = false
        lastSuccess = null
        scope.launch(Dispatchers.IO) { runCatching { Nextcloud(old).revoke() } }
    }

    private fun jobs() = context.getSystemService(JobScheduler::class.java)
    private fun job(id: Int) = JobInfo.Builder(id, ComponentName(context, SyncJob::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)

    private companion object {
        const val JOB_ONCE = 1
        const val JOB_PERIODIC = 2
        const val BROKEN = "${Nextcloud.FILE} auf dem Server ist beschädigt und wurde nicht überschrieben. " +
            "In der Nextcloud lässt sich eine ältere Version der Datei wiederherstellen."
    }
}

class SyncJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext as? App ?: return false
        work = app.scope.launch { jobFinished(params, !app.sync.run()) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }
}
