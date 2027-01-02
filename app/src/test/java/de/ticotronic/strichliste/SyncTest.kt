package de.ticotronic.strichliste

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class SyncTest {
    private val day = LocalDate.of(2026, 10, 14)

    /** Eigenes "Gerät" mit eigener Datenbank und eigenen Einstellungen. */
    private class Device(val name: String) : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getDatabasePath(db: String): File = File(baseContext.filesDir, "$name-$db")
        override fun getSharedPreferences(n: String, mode: Int): SharedPreferences = baseContext.getSharedPreferences("$name-$n", mode)
        override fun getApplicationContext(): Context = this
        val store by lazy { Store(this) }
        val prefs by lazy { Prefs(this) }
        val sync by lazy { Sync(this, store, prefs, CoroutineScope(Dispatchers.Unconfined + Job())) }
    }

    private fun Store.view() = categories.associate { c -> c.name to of(c.id).map { it.day to it.note }.sortedBy { it.toString() } }
    private fun exchange(a: Store, b: Store) { a.applySync(merge(a.syncData(), b.syncData())); b.applySync(merge(b.syncData(), a.syncData())) }

    @Test fun zweiGeraete() {
        val a = Device("a").store; val b = Device("b").store
        val id = a.addCategory("Sauna", 3, Goal(2, GoalUnit.WEEK, atMost = true))
        val e = a.add(id, day, "x"); a.add(id, day)
        exchange(a, b)
        assertEquals(a.view(), b.view()); assertEquals(a.syncData(), b.syncData())
        assertEquals(a.categories.single().goal, b.categories.single().goal)

        // Ändern hier, löschen dort, neu auf beiden
        a.update(a.entry(e.id)!!.copy(note = "neu"))
        val bid = b.categories.single().id
        b.delete(b.of(bid).first { it.note.isEmpty() })
        a.add(id, day.plusDays(1), "von a"); b.add(bid, day.plusDays(2), "von b")
        exchange(a, b)
        assertEquals(listOf("neu", "von a", "von b"), a.of(id).map { it.note })
        assertEquals(a.view(), b.view())

        // Rückgängig nach dem Abgleich holt den Eintrag überall zurück
        val x = a.of(id).first(); a.delete(x); exchange(a, b)
        assertEquals(2, b.of(bid).size)
        a.restore(x); exchange(a, b)
        assertEquals(3, b.of(bid).size)
    }

    @Test fun gleicheKategorieGetrenntAngelegt() {
        val a = Device("a").store; val b = Device("b").store
        a.add(a.addCategory("Sauna", 3), day, "a"); b.add(b.addCategory("sauna ", 5, Goal(1, GoalUnit.WEEK)), day, "b")
        exchange(a, b)
        assertEquals(1, a.categories.size)
        assertEquals(setOf("a", "b"), a.of(a.categories.single().id).map { it.note }.toSet())
        assertEquals(a.view(), b.view())
        assertNotNull(a.categories.single().goal)
        val before = a.syncData(); exchange(a, b); assertEquals(before, a.syncData())
    }

    @Test fun kategorieLoeschen() {
        val a = Device("a").store; val b = Device("b").store
        val id = a.addCategory("Sauna", 3); a.add(id, day, "alt")
        exchange(a, b)
        a.deleteCategory(id)
        assertFalse(a.syncData().toJson().contains("alt")) // Inhalt verschwindet wirklich
        exchange(a, b)
        assertTrue(b.categories.isEmpty())

        // B war offline und hat danach noch eingetragen: Kategorie lebt mit diesem Eintrag weiter
        val c = a.addCategory("Joggen", 1); a.add(c, day, "alt"); exchange(a, b)
        a.deleteCategory(c); Thread.sleep(5); b.add(b.categories.single().id, day, "neu")
        exchange(a, b)
        assertEquals(mapOf("Joggen" to listOf(day to "neu")), a.view()); assertEquals(a.view(), b.view())
    }

    @Test fun sicherungHoltGeloeschtesZurueck() {
        val a = Device("a").store; val b = Device("b").store
        val id = a.addCategory("Sauna", 3); a.add(id, day, "x")
        val backup = a.export()
        exchange(a, b); a.deleteCategory(id); exchange(a, b)
        assertEquals(1, a.import(backup))
        exchange(a, b)
        assertEquals(mapOf("Sauna" to listOf(day to "x")), b.view())
    }

    /** Zufällige Stände: Reihenfolge und Wiederholung dürfen nichts ändern, sonst schaukeln sich Geräte auf. */
    @Test fun zusammenfuehrenIstEindeutig() {
        val r = java.util.Random(7)
        fun random(): SyncData {
            val cats = (0..3).filter { r.nextInt(3) > 0 }.map { i ->
                val del = r.nextInt(4) == 0
                SyncCategory("c$i", listOf("A", "a", "B")[r.nextInt(3)], r.nextInt(3), if (r.nextBoolean()) Goal(1 + r.nextInt(2), GoalUnit.WEEK) else null, 1L + r.nextInt(6), del)
            }
            val entries = if (cats.isEmpty()) emptyList() else (0..6).filter { r.nextBoolean() }.map { i ->
                val e = SyncEntry("e$i", cats[r.nextInt(cats.size)].uid, day.plusDays(r.nextInt(3).toLong()), "n${r.nextInt(3)}", 1L + r.nextInt(6))
                if (r.nextInt(4) == 0) e.tombstone(e.mod) else e
            }
            return SyncData(cats, entries)
        }
        repeat(20_000) {
            val a = random(); val b = random(); val c = random()
            val ab = merge(a, b)
            assertEquals(ab, merge(b, a))
            assertEquals(ab, SyncData.parse(ab.toJson()))
            // Drei Geräte über eine gemeinsame Datei: nach wenigen Runden ruhig und gleich
            val dev = arrayOf(a, b, c); var file = SyncData.EMPTY
            repeat(5) { for (i in dev.indices) { file = merge(dev[i], file); dev[i] = file } }
            val settled = file
            for (i in dev.indices) { file = merge(dev[i], file); dev[i] = file }
            assertEquals(settled, file)
            val live = settled.categories.values.filter { !it.deleted }
            assertEquals(live.size, live.map { it.name.lowercase() }.toSet().size)
            assertTrue(settled.entries.values.all { it.deleted || !settled.categories.getValue(it.category).deleted })
        }
    }

    @Test fun unlesbareDateien() {
        val ok = SyncData.EMPTY.toJson()
        assertEquals(SyncData.EMPTY, SyncData.parse(ok))
        assertThrows(SyncData.NewerVersion::class.java) { SyncData.parse(ok.replace("\"version\": 1", "\"version\": 2")) }
        for (bad in listOf("", "{}", ok.dropLast(3), """{"format":"strichliste-sync","version":1,"categories":[],"entries":[{"uid":"e","category":"weg","mod":1,"day":"2026-01-01"}]}"""))
            assertThrows(Exception::class.java) { SyncData.parse(bad) }
    }

    @Test fun adressen() {
        assertEquals("https://cloud.example.de", Nextcloud.normalize(" cloud.example.de/ "))
        assertEquals("https://example.de/nextcloud", Nextcloud.normalize("https://example.de/nextcloud/index.php/apps/files/?dir=/"))
        assertEquals("https://example.de:8443", Nextcloud.normalize("HTTPS://example.de:8443/login"))
        assertNull(Nextcloud.normalize("http://example.de"))
        assertNull(Nextcloud.normalize("  "))
    }

    // --- Gegen eine echte Nextcloud, nur wenn NC_URL gesetzt ist (siehe docs/sync-format.md) ---

    private fun account(): Account {
        val url = System.getenv("NC_URL"); assumeTrue(url != null)
        return Account(url!!, System.getenv("NC_USER")!!, System.getenv("NC_PASS")!!, System.getenv("NC_USER")!!)
    }
    private fun Sync.now() = runBlocking { run() }

    @Test fun echteNextcloud() {
        val acc = account()
        val cloud = Nextcloud(acc)
        val a = Device("a"); val b = Device("b")
        b.prefs.lastTracked = LocalDate.of(2020, 1, 1)
        // Ausgangslage: keine Datei
        Nextcloud(acc).let { c -> c.read()?.let { c.write(SyncData.EMPTY.toJson(), it.etag) } }
        val id = a.store.addCategory("Öl & Sauna 🧖", 3); a.store.add(id, day, "Zeile 1\nZeile 2 „ä“")
        a.sync.connected(acc); assertTrue(a.sync.now()); assertNull(a.sync.error)
        b.sync.connected(acc); assertTrue(b.sync.now())
        assertEquals(a.store.view(), b.store.view())
        assertEquals(LocalDate.now(), b.prefs.lastTracked)

        // Nichts geändert: Datei bleibt unberührt
        val etag = cloud.read()!!.etag
        a.sync.now(); b.sync.now(); assertEquals(etag, cloud.read()!!.etag)

        // Veraltetes ETag wird abgelehnt, ebenso Anlegen über eine vorhandene Datei
        b.store.add(b.store.categories.single().id, day.plusDays(1), "b"); b.sync.now()
        assertFalse(cloud.write("x", etag)); assertFalse(cloud.write("x", null))
        a.sync.now(); assertEquals(2, a.store.of(id).size)

        // Beschädigte Datei wird gemeldet und nicht überschrieben
        assertTrue(cloud.write("{kaputt", cloud.read()!!.etag))
        a.store.add(id, day); a.sync.now()
        assertTrue(a.sync.error!!.contains("beschädigt")); assertEquals("{kaputt", cloud.read()!!.text)
        cloud.write(b.store.syncData().toJson(), cloud.read()!!.etag)
        a.sync.now(); assertNull(a.sync.error)
        b.sync.now(); assertEquals(3, b.store.entries.values.flatten().size)

        // Falsches Passwort, kein Netz
        b.sync.connected(acc.copy(appPassword = "falsch")); b.sync.now()
        assertTrue(b.sync.error!!.startsWith("Anmeldung nicht mehr gültig"))
        b.sync.connected(acc.copy(server = "http://localhost:1")); assertFalse(b.sync.now()); assertTrue(b.sync.offline)
    }

    /** Ein Skript klickt währenddessen auf der Anmeldeseite auf "Zugriff gewähren" (Adresse in NC_LOGIN_FILE). */
    @Test fun echteAnmeldung() {
        val acc = account()
        val file = System.getenv("NC_LOGIN_FILE"); assumeTrue(file != null)
        val flow = Nextcloud.Login.start(acc.server)
        assertNull(flow.poll())
        File(file!!).writeText(flow.page)
        var got: Account? = null
        for (i in 1..60) { got = flow.poll(); if (got != null) break; Thread.sleep(1000) }
        assertEquals(acc.userId, got!!.userId)
        val cloud = Nextcloud(got)
        cloud.read()
        cloud.revoke()
        assertEquals(401, assertThrows(HttpError::class.java) { cloud.read() }.code)
    }
}
