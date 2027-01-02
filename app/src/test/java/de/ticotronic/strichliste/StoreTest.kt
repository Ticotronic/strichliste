package de.ticotronic.strichliste

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class StoreTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private val day = LocalDate.of(2026, 10, 14)

    /** Exakt das Schema der veröffentlichten Version 1.0. */
    private fun createV1() {
        val db = context.openOrCreateDatabase("strichliste.db", Context.MODE_PRIVATE, null)
        db.execSQL("CREATE TABLE category(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, color INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE entry(category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE, " +
                "day INTEGER NOT NULL, PRIMARY KEY(category_id, day)) WITHOUT ROWID"
        )
        db.execSQL("INSERT INTO category(id, name, color) VALUES(3, 'Fitnessstudio', 2), (5, 'Sauna', 0)")
        for (i in 0..9) db.execSQL("INSERT INTO entry VALUES(3, ${day.toEpochDay() - i})")
        db.execSQL("INSERT INTO entry VALUES(5, ${day.toEpochDay()})")
        db.version = 1
        db.close()
    }

    @Test fun updateVon10BehaeltAlles() {
        createV1()
        val s = Store(context)
        assertEquals(listOf("Fitnessstudio" to 2, "Sauna" to 0), s.categories.map { it.name to it.color })
        assertEquals((9 downTo 0).map { day.minusDays(it.toLong()) }, s.of(3).map { it.day })
        assertEquals(1, s.of(5).size)
        assertEquals(11, s.entries.values.flatten().map { it.uid }.toSet().size)
        assertNotEquals(s.categories[0].uid, s.categories[1].uid)
        s.add(3, day, "zweites Training")
        assertEquals(s.entries, Store(context).entries)
        s.deleteCategory(3) // Fremdschlüssel zeigt nach dem Umbau auf die richtige Tabelle
        assertEquals(setOf(5L), Store(context).entries.keys)
    }

    @Test fun eintragAendernLoeschenWiederherstellen() {
        val s = Store(context)
        val id = s.addCategory("Sauna", 3)
        val a = s.add(id, day)
        s.add(id, day, "b")
        s.update(a.copy(day = day.plusDays(1), note = "Notiz mit „Umlauten“ äöü"))
        assertEquals(listOf("b", "Notiz mit „Umlauten“ äöü"), s.of(id).map { it.note })
        val e = s.of(id).last()
        s.delete(e)
        assertEquals(1, s.of(id).size)
        s.restore(e)
        s.restore(e)
        assertEquals(e.uid to e.note, s.of(id).last().let { it.uid to it.note })
        assertEquals(s.entries, Store(context).entries)
    }

    @Test fun sicherung() {
        val s = Store(context)
        val id = s.addCategory("Sauna", 3)
        s.add(id, day, "x"); s.add(id, day)
        val json = s.export()
        assertEquals(0, s.import(json))
        s.updateCategory(s.categories.single().copy(name = "Dampfbad")) // Umbenannt: trotzdem dieselbe Kategorie
        assertEquals(0, s.import(json))
        assertEquals(1, s.categories.size)
        s.deleteCategory(id)
        assertEquals(2, s.import(json))
        assertEquals(listOf("x", ""), s.of(s.categories.single().id).map { it.note })
    }

    @Test fun sicherungAus10() {
        val s = Store(context)
        val old = """{"format":"strichliste","version":1,"categories":[{"name":"Sauna","color":3,"days":["2026-10-13","2026-10-14"]}]}"""
        s.add(s.addCategory("sauna", 1), day, "schon da")
        assertEquals(1, s.import(old))
        assertEquals(0, s.import(old))
        assertEquals(1, s.categories.size)
    }

    @Test fun kaputteSicherungAendertNichts() {
        val s = Store(context)
        for (bad in listOf(
            "kein json",
            """{"format":"strichliste","version":3,"categories":[]}""",
            """{"format":"strichliste","version":1,"categories":[{"name":"X","color":1,"days":["2026-01-01","kaputt"]}]}""",
        )) assertThrows(Exception::class.java) { s.import(bad) }
        assertTrue(Store(context).categories.isEmpty())
        s.addCategory("geht noch", 0)
        assertEquals(1, Store(context).categories.size)
    }

    @Test fun erinnerung() {
        val nm = shadowOf(context.getSystemService(NotificationManager::class.java))
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        nm.setNotificationsEnabled(true)
        val prefs = Prefs(context)
        prefs.lastTracked = LocalDate.of(2026, 5, 1)
        fun fire(s: String, categories: Boolean = true) = Reminder.fire(context, prefs, categories, LocalDateTime.parse(s))

        fire("2026-05-20T19:00") // ausgeschaltet
        assertEquals(0, nm.size()); assertEquals(0, alarms.scheduledAlarms.size)

        prefs.reminderOn = true
        fire("2026-05-07T19:05") // zu früh
        assertEquals(0, nm.size()); assertEquals(1, alarms.scheduledAlarms.size)
        fire("2026-05-08T19:05", categories = false)
        fire("2026-05-08T08:00") // z. B. Neustart am Morgen
        assertEquals(0, nm.size())
        fire("2026-05-08T19:05")
        assertEquals(1, nm.size())
        val n = nm.allNotifications.single()
        assertEquals("Seit 7 Tagen nichts getrackt", n.extras.getCharSequence("android.title").toString())
        nm.setNotificationsEnabled(true)
        Reminder.clear(context)
        fire("2026-05-09T19:05") // nicht täglich nerven
        assertEquals(0, nm.size())
        fire("2026-05-15T19:05")
        assertEquals("Seit 14 Tagen nichts getrackt", nm.allNotifications.single().extras.getCharSequence("android.title").toString())
        assertEquals(1, alarms.scheduledAlarms.size)
    }

    /** Exakt das Schema einer frisch installierten 1.1. */
    @Test fun updateVon11BehaeltAlles() {
        val db = context.openOrCreateDatabase("strichliste.db", Context.MODE_PRIVATE, null)
        db.execSQL("CREATE TABLE category(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, color INTEGER NOT NULL, uid TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE UNIQUE INDEX category_uid ON category(uid)")
        db.execSQL(
            "CREATE TABLE entry(id INTEGER PRIMARY KEY AUTOINCREMENT, uid TEXT NOT NULL UNIQUE, " +
                "category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE, " +
                "day INTEGER NOT NULL, note TEXT NOT NULL DEFAULT '')"
        )
        db.execSQL("CREATE INDEX entry_category_day ON entry(category_id, day)")
        db.execSQL("INSERT INTO category(id, name, color, uid) VALUES(1, 'Sauna', 4, 'k1')")
        db.execSQL("INSERT INTO entry(uid, category_id, day, note) VALUES('e1', 1, ${day.toEpochDay()}, 'mit Aufguss'), ('e2', 1, ${day.toEpochDay()}, '')")
        db.version = 2
        db.close()

        val s = Store(context)
        assertEquals(Category(1, "k1", "Sauna", 4, null), s.categories.single())
        assertEquals(listOf("e1" to "mit Aufguss", "e2" to ""), s.of(1).map { it.uid to it.note })
        val goal = Goal(2, GoalUnit.WEEK)
        s.updateCategory(s.categories.single().copy(goal = goal))
        assertEquals(goal, Store(context).categories.single().goal)
        s.updateCategory(s.categories.single().copy(goal = null))
        assertEquals(null, Store(context).categories.single().goal)
    }

    @Test fun zieleInDerSicherung() {
        val s = Store(context)
        s.addCategory("A", 0, Goal(100, GoalUnit.YEAR))
        s.addCategory("B", 0, Goal(2, GoalUnit.WEEK, atMost = true))
        s.addCategory("C", 0)
        val before = s.categories.map { it.name to it.goal }
        val json = s.export()
        for (c in s.categories) s.deleteCategory(c.id)
        s.import(json)
        assertEquals(before, s.categories.map { it.name to it.goal })
        s.import("""{"format":"strichliste","version":2,"categories":[{"uid":"x","name":"D","color":1,"goal":{"count":1,"unit":"DECADE"},"entries":[]}]}""")
        assertEquals(null, s.categories.last().goal)
    }

    @Test fun widgetTippen() {
        val s = Store(context)
        val id = s.addCategory("Sauna", 3)
        Widget.tap(s, id, add = true, today = day)
        Widget.tap(s, id, add = true, today = day)
        assertEquals(2, s.of(id).size)
        s.update(s.of(id).last().copy(note = "wichtig"))
        Widget.tap(s, id, add = false, today = day)
        Widget.tap(s, id, add = false, today = day) // nur noch der mit Notiz: bleibt
        assertEquals(listOf("wichtig"), s.of(id).map { it.note })
        Widget.tap(s, id, add = false, today = day.plusDays(1)) // gestrige Einträge bleiben
        Widget.tap(s, 999, add = true, today = day)
        assertEquals(1, s.entries.values.flatten().size)
    }

    /** Ganzer Weg mit platziertem Widget: zeichnen, Mitternachtswecker, Tipp über den Broadcast. */
    @Test @Config(application = App::class) fun widgetImSystem() {
        val app = context as App
        val id = app.store.addCategory("Sauna", 3)
        val manager = shadowOf(android.appwidget.AppWidgetManager.getInstance(app))
        manager.createWidget(Widget::class.java, R.layout.widget)
        Widget.updateAll(app, app.store)
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        assertEquals(1, alarms.scheduledAlarms.size)
        Widget().onReceive(app, android.content.Intent(Widget.ACTION_TAP).putExtra(Widget.EXTRA_CATEGORY, id).putExtra(Widget.EXTRA_ADD, true))
        assertEquals(LocalDate.now(), app.store.of(id).single().day)
        assertEquals(1, alarms.scheduledAlarms.size)
    }

    /** Exakt das Schema von 1.2 und 1.2.1. */
    @Test fun updateVon12BehaeltAlles() {
        val db = context.openOrCreateDatabase("strichliste.db", Context.MODE_PRIVATE, null)
        db.execSQL("CREATE TABLE category(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, color INTEGER NOT NULL, uid TEXT NOT NULL DEFAULT '')")
        db.execSQL("ALTER TABLE category ADD COLUMN goal_count INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE category ADD COLUMN goal_unit TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE category ADD COLUMN goal_at_most INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE UNIQUE INDEX category_uid ON category(uid)")
        db.execSQL(
            "CREATE TABLE entry(id INTEGER PRIMARY KEY AUTOINCREMENT, uid TEXT NOT NULL UNIQUE, " +
                "category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE, " +
                "day INTEGER NOT NULL, note TEXT NOT NULL DEFAULT '')"
        )
        db.execSQL("CREATE INDEX entry_category_day ON entry(category_id, day)")
        db.execSQL("INSERT INTO category VALUES(7, 'Fast Food', 1, 'k7', 2, 'WEEK', 1)")
        db.execSQL("INSERT INTO entry VALUES(9, 'e9', 7, ${day.toEpochDay()}, 'Pizza')")
        db.version = 3
        db.close()
        val s = Store(context)
        assertEquals(Category(7, "k7", "Fast Food", 1, Goal(2, GoalUnit.WEEK, atMost = true)), s.categories.single())
        assertEquals(Entry(9, "e9", 7, day, "Pizza"), s.of(7).single())
        assertEquals(1L, s.syncData().entries.getValue("e9").mod)
    }

    @Test fun zeitraum() {
        val s = Store(context)
        val id = s.addCategory("Urlaub", 3)
        s.add(id, day, "bleibt")
        var tracked = 0; s.onTracked = { tracked++ }
        val days = daysBetween(LocalDate.of(2026, 3, 27), LocalDate.of(2026, 4, 2)) // über Monatswechsel und Sommerzeit
        assertEquals(7, days.size)
        val ids = s.addAll(id, days).map { it.id }.toSet()
        assertEquals(1, tracked)
        assertEquals(days + day, s.of(id).map { it.day })
        s.setNotes(ids, "Ostsee")
        assertEquals(List(7) { "Ostsee" } + "bleibt", s.of(id).map { it.note })
        assertEquals(s.entries, Store(context).entries)
        s.delete(s.of(id).first())
        s.deleteAll(ids)
        assertEquals(listOf("bleibt"), Store(context).of(id).map { it.note })
        assertEquals(7, s.syncData().entries.values.count { it.deleted && it.day == LocalDate.EPOCH }) // wird auch anderswo gelöscht
    }
}
