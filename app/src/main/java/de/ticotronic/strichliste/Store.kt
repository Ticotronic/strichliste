package de.ticotronic.strichliste

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

data class Category(val id: Long, val uid: String, val name: String, val color: Int, val goal: Goal? = null)

/** [uid] bleibt über Sicherung und Wiederherstellung gleich und erkennt so doppelte Einträge. */
data class Entry(val id: Long, val uid: String, val categoryId: Long, val day: LocalDate, val note: String)

private fun newUid() = UUID.randomUUID().toString()

private class Db(context: Context) : SQLiteOpenHelper(context, "strichliste.db", null, 4) {
    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE category(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, color INTEGER NOT NULL, uid TEXT NOT NULL DEFAULT '')")
        addGoal(db)
        db.execSQL("CREATE UNIQUE INDEX category_uid ON category(uid)")
        createEntry(db)
        addSync(db)
    }

    /**
     * mod: Zeitpunkt der letzten Änderung in ms; Bestand aus älteren Versionen bekommt 1 und verliert gegen jede echte Änderung.
     * Gelöschtes bleibt als Marke in der Tabelle, damit es beim Abgleich nicht wiederkommt.
     */
    private fun addSync(db: SQLiteDatabase) {
        for (t in listOf("category", "entry")) {
            db.execSQL("ALTER TABLE $t ADD COLUMN mod INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE $t ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
        }
        db.execSQL("ALTER TABLE category ADD COLUMN merged_into TEXT NOT NULL DEFAULT ''")
    }

    /** goal_count 0 = kein Ziel. */
    private fun addGoal(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE category ADD COLUMN goal_count INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE category ADD COLUMN goal_unit TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE category ADD COLUMN goal_at_most INTEGER NOT NULL DEFAULT 0")
    }

    private fun createEntry(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE entry(id INTEGER PRIMARY KEY AUTOINCREMENT, uid TEXT NOT NULL UNIQUE, " +
                "category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE, " +
                "day INTEGER NOT NULL, note TEXT NOT NULL DEFAULT '')"
        )
        db.execSQL("CREATE INDEX entry_category_day ON entry(category_id, day)")
    }

    // Läuft in einer Transaktion: Schlägt etwas fehl, bleibt die alte Datenbank unverändert.
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) { // 1.1: mehrere Einträge pro Tag, Notizen, uid
            db.execSQL("ALTER TABLE category ADD COLUMN uid TEXT NOT NULL DEFAULT ''")
            val ids = db.rawQuery("SELECT id FROM category", null).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
            for (id in ids) db.execSQL("UPDATE category SET uid=? WHERE id=?", arrayOf<Any>(newUid(), id))
            db.execSQL("CREATE UNIQUE INDEX category_uid ON category(uid)")
            db.execSQL("ALTER TABLE entry RENAME TO entry_v1")
            createEntry(db)
            db.rawQuery("SELECT category_id, day FROM entry_v1 ORDER BY day", null).use { c ->
                while (c.moveToNext()) db.execSQL(
                    "INSERT INTO entry(uid, category_id, day) VALUES(?,?,?)", arrayOf<Any>(newUid(), c.getLong(0), c.getLong(1))
                )
            }
            db.execSQL("DROP TABLE entry_v1")
        }
        if (old < 3) addGoal(db) // 1.2
        if (old < 4) addSync(db) // 1.3
    }
}

/** Hält alle Daten im Speicher (ein paar hundert Zeilen pro Jahr) und schreibt jede Änderung sofort in SQLite. */
class Store(context: Context) {
    private val db = Db(context).writableDatabase

    var categories by mutableStateOf(emptyList<Category>())
        private set

    /** Je Kategorie nach Tag sortiert, innerhalb eines Tages nach Eingabe. */
    var entries by mutableStateOf(emptyMap<Long, List<Entry>>())
        private set

    /** Wird nach jedem neuen Eintrag gerufen (nicht beim Import). */
    var onTracked: () -> Unit = {}

    /** Wird nach jeder Änderung an Kategorien oder Einträgen gerufen. */
    var onChanged: () -> Unit = {}

    /** Wird nach jeder Änderung durch den Nutzer gerufen, nicht nach einem Abgleich. */
    var onEdited: () -> Unit = {}

    init { reload() }

    fun of(categoryId: Long): List<Entry> = entries[categoryId].orEmpty()
    fun entry(id: Long): Entry? = entries.values.firstNotNullOfOrNull { l -> l.find { it.id == id } }

    fun addCategory(name: String, color: Int, goal: Goal? = null): Long {
        val id = insertCategory(newUid(), name, color, goal)
        reload()
        onEdited()
        return id
    }

    fun updateCategory(c: Category) {
        db.update("category", categoryValues(c.name, c.color, c.goal), "id=?", arrayOf("${c.id}"))
        touch("category", c.id)
        reload()
        onEdited()
    }

    fun deleteCategory(id: Long) {
        transaction {
            db.execSQL("UPDATE entry SET deleted=1, day=0, note='', mod=MAX(?, mod+1) WHERE category_id=? AND deleted=0", arrayOf<Any>(now(), id))
            db.execSQL("UPDATE category SET deleted=1 WHERE id=?", arrayOf<Any>(id))
            touch("category", id)
        }
        reload()
        onEdited()
    }

    fun add(categoryId: Long, day: LocalDate, note: String = ""): Entry {
        val uid = newUid()
        val e = Entry(insertEntry(uid, categoryId, day, note), uid, categoryId, day, note)
        setList(categoryId, of(categoryId) + e)
        onTracked()
        onEdited()
        return e
    }

    /** Je Tag ein Eintrag, alle oder keiner. */
    fun addAll(categoryId: Long, days: List<LocalDate>): List<Entry> {
        if (days.isEmpty()) return emptyList()
        val new = mutableListOf<Entry>()
        transaction {
            for (d in days) newUid().let { new += Entry(insertEntry(it, categoryId, d, ""), it, categoryId, d, "") }
        }
        setList(categoryId, of(categoryId) + new)
        onTracked()
        onEdited()
        return new
    }

    /** Ändert bzw. löscht mehrere Einträge einer Kategorie; inzwischen gelöschte werden übergangen. */
    fun setNotes(ids: Set<Long>, note: String) = changeAll(ids) { it.copy(note = note) }
    fun deleteAll(ids: Set<Long>) = changeAll(ids) { null }

    private fun changeAll(ids: Set<Long>, change: (Entry) -> Entry?) {
        val old = entries.values.flatten().filter { it.id in ids }
        if (old.isEmpty()) return
        val new = old.associate { it.id to change(it) }
        transaction {
            for (e in old) new[e.id].let { n -> writeEntry(n ?: e.copy(day = LocalDate.EPOCH, note = ""), deleted = n == null) }
        }
        for (c in old.map { it.categoryId }.distinct()) setList(c, of(c).mapNotNull { if (it.id in new) new[it.id] else it })
        onEdited()
    }

    fun update(e: Entry) {
        writeEntry(e, deleted = false)
        setList(e.categoryId, of(e.categoryId).map { if (it.id == e.id) e else it })
        onEdited()
    }

    fun delete(e: Entry) {
        writeEntry(e.copy(day = LocalDate.EPOCH, note = ""), deleted = true)
        setList(e.categoryId, of(e.categoryId).filter { it.id != e.id })
        onEdited()
    }

    /** Macht [delete] rückgängig. */
    fun restore(e: Entry) {
        if (categories.none { it.id == e.categoryId } || of(e.categoryId).any { it.uid == e.uid }) return
        writeEntry(e, deleted = false)
        setList(e.categoryId, of(e.categoryId) + e)
        onEdited()
    }

    private fun writeEntry(e: Entry, deleted: Boolean) = db.execSQL(
        "UPDATE entry SET day=?, note=?, deleted=?, mod=MAX(?, mod+1) WHERE id=?",
        arrayOf<Any>(e.day.toEpochDay(), e.note, if (deleted) 1 else 0, now(), e.id),
    )

    private fun now() = System.currentTimeMillis()

    /** Immer neuer als der bisherige Stand, auch wenn die Uhr nachgeht. */
    private fun touch(table: String, id: Long) = db.execSQL("UPDATE $table SET mod=MAX(?, mod+1) WHERE id=?", arrayOf<Any>(now(), id))

    private fun transaction(block: () -> Unit) {
        db.beginTransaction()
        try { block(); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    /** Vollständiger Stand samt Löschmarken. */
    fun syncData(): SyncData {
        val uids = mutableMapOf<Long, String>()
        val cats = db.rawQuery("SELECT id, uid, name, color, goal_count, goal_unit, goal_at_most, mod, deleted, merged_into FROM category", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    uids[c.getLong(0)] = c.getString(1)
                    add(SyncCategory(c.getString(1), c.getString(2), c.getInt(3), goalAt(c), c.getLong(7), c.getInt(8) == 1, c.getString(9).ifEmpty { null }))
                }
            }
        }
        val list = db.rawQuery("SELECT uid, category_id, day, note, mod, deleted FROM entry", null).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    SyncEntry(c.getString(0), uids.getValue(c.getLong(1)), LocalDate.ofEpochDay(c.getLong(2)), c.getString(3), c.getLong(4), c.getInt(5) == 1)
                )
            }
        }
        return SyncData(cats, list)
    }

    /** Übernimmt einen zusammengeführten Stand; schreibt nur Unterschiede. */
    fun applySync(new: SyncData) {
        val old = syncData()
        if (old == new) return
        transaction {
            for (c in new.categories.values) if (old.categories[c.uid] != c) {
                val v = categoryValues(c.name, c.color, c.goal).apply {
                    put("uid", c.uid); put("mod", c.mod); put("deleted", if (c.deleted) 1 else 0); put("merged_into", c.into ?: "")
                }
                if (db.update("category", v, "uid=?", arrayOf(c.uid)) == 0) db.insertOrThrow("category", null, v)
            }
            val ids = db.rawQuery("SELECT uid, id FROM category", null).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getLong(1)) } }
            for (e in new.entries.values) if (old.entries[e.uid] != e) {
                val category = requireNotNull(ids[e.category]) { "Eintrag ohne Kategorie" }
                val v = ContentValues().apply {
                    put("uid", e.uid); put("category_id", category); put("day", e.day.toEpochDay()); put("note", e.note)
                    put("mod", e.mod); put("deleted", if (e.deleted) 1 else 0)
                }
                if (db.update("entry", v, "uid=?", arrayOf(e.uid)) == 0) db.insertOrThrow("entry", null, v)
            }
        }
        reload()
    }

    private fun setList(categoryId: Long, list: List<Entry>) {
        entries = entries + (categoryId to list.sortedWith(compareBy({ it.day }, { it.id })))
        onChanged()
    }

    fun export(): String {
        val cats = JSONArray()
        for (c in categories) {
            val list = JSONArray()
            for (e in of(c.id)) list.put(
                JSONObject().put("uid", e.uid).put("day", e.day.toString()).apply { if (e.note.isNotEmpty()) put("note", e.note) }
            )
            cats.put(JSONObject().put("uid", c.uid).put("name", c.name).put("color", c.color).put("entries", list).apply {
                c.goal?.let { put("goal", it.toJson()) }
            })
        }
        return JSONObject().put("format", "strichliste").put("version", 2).put("categories", cats).toString(2)
    }

    /**
     * Ergänzt vorhandene Daten, ändert oder löscht nie etwas. Liefert die Zahl neuer Einträge.
     * Liest auch Sicherungen aus 1.0. Wirft bei ungültiger Datei, ohne etwas zu übernehmen.
     */
    fun import(json: String): Int {
        val root = JSONObject(json)
        require(root.getString("format") == "strichliste" && root.getInt("version") in 1..2)
        var added = 0
        transaction {
            val byUid = db.rawQuery("SELECT uid, id, deleted FROM category", null).use { c ->
                buildMap { while (c.moveToNext()) put(c.getString(0), c.getLong(1) to (c.getInt(2) == 1)) }
            }
            val byName = categories.associate { it.name.lowercase() to it.id }.toMutableMap()
            val uids = entries.values.flatten().mapTo(mutableSetOf()) { it.uid }
            for (c in root.getJSONArray("categories").objects()) {
                val uid = c.optString("uid").ifEmpty { newUid() }
                val name = c.getString("name")
                val known = byUid[uid]
                val id = when {
                    known != null && !known.second -> known.first
                    name.lowercase() in byName -> byName.getValue(name.lowercase())
                    known != null -> known.first.also { // bewusst aus der Sicherung zurückgeholt
                        db.execSQL("UPDATE category SET deleted=0, merged_into='', name=? WHERE id=?", arrayOf<Any>(name, it))
                        touch("category", it)
                    }
                    else -> insertCategory(uid, name, c.getInt("color"), c.optJSONObject("goal")?.let(::readGoal))
                }
                byName[name.lowercase()] = id
                if (c.has("entries")) {
                    for (e in c.getJSONArray("entries").objects()) if (uids.add(e.getString("uid"))) {
                        val day = LocalDate.parse(e.getString("day"))
                        val old = db.rawQuery("SELECT id FROM entry WHERE uid=?", arrayOf(e.getString("uid"))).use { q -> if (q.moveToFirst()) q.getLong(0) else null }
                        if (old == null) insertEntry(e.getString("uid"), id, day, e.optString("note"))
                        else {
                            db.execSQL("UPDATE entry SET category_id=? WHERE id=?", arrayOf<Any>(id, old))
                            writeEntry(Entry(old, e.getString("uid"), id, day, e.optString("note")), deleted = false)
                        }
                        added++
                    }
                } else { // 1.0: höchstens ein Eintrag pro Tag, ohne uid
                    val knownDays = of(id).mapTo(mutableSetOf()) { it.day }
                    val days = c.getJSONArray("days")
                    for (i in 0 until days.length()) {
                        val day = LocalDate.parse(days.getString(i))
                        if (knownDays.add(day)) { insertEntry(newUid(), id, day, ""); added++ }
                    }
                }
            }
        }
        reload()
        onEdited()
        return added
    }

    private fun categoryValues(name: String, color: Int, goal: Goal?) = ContentValues().apply {
        put("name", name)
        put("color", color)
        put("goal_count", goal?.count ?: 0)
        put("goal_unit", goal?.unit?.name ?: "")
        put("goal_at_most", if (goal?.atMost == true) 1 else 0)
    }

    private fun insertCategory(uid: String, name: String, color: Int, goal: Goal?) =
        db.insertOrThrow("category", null, categoryValues(name, color, goal).apply { put("uid", uid); put("mod", now()) })

    private fun insertEntry(uid: String, categoryId: Long, day: LocalDate, note: String) = db.insertOrThrow(
        "entry", null,
        ContentValues().apply { put("uid", uid); put("category_id", categoryId); put("day", day.toEpochDay()); put("note", note); put("mod", now()) },
    )

    /** Erwartet goal_count, goal_unit, goal_at_most in den Spalten 4 bis 6. */
    private fun goalAt(c: Cursor) = if (c.getInt(4) > 0) Goal(c.getInt(4), GoalUnit.valueOf(c.getString(5)), c.getInt(6) == 1) else null

    private fun reload() {
        categories = db.rawQuery("SELECT id, uid, name, color, goal_count, goal_unit, goal_at_most FROM category WHERE deleted=0 ORDER BY id", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(Category(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3), goalAt(c)))
                }
            }
        }
        entries = db.rawQuery("SELECT id, uid, category_id, day, note FROM entry WHERE deleted=0 ORDER BY day, id", null).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Entry(c.getLong(0), c.getString(1), c.getLong(2), LocalDate.ofEpochDay(c.getLong(3)), c.getString(4))
                )
            }
        }.groupBy { it.categoryId }
        onChanged()
    }
}
