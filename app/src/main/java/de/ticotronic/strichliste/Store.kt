package de.ticotronic.strichliste

import android.content.ContentValues
import android.content.Context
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

private class Db(context: Context) : SQLiteOpenHelper(context, "strichliste.db", null, 3) {
    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE category(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, color INTEGER NOT NULL, uid TEXT NOT NULL DEFAULT '')")
        addGoal(db)
        db.execSQL("CREATE UNIQUE INDEX category_uid ON category(uid)")
        createEntry(db)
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

    init { reload() }

    fun of(categoryId: Long): List<Entry> = entries[categoryId].orEmpty()
    fun entry(id: Long): Entry? = entries.values.firstNotNullOfOrNull { l -> l.find { it.id == id } }

    fun addCategory(name: String, color: Int, goal: Goal? = null): Long {
        val id = insertCategory(newUid(), name, color, goal)
        reload()
        return id
    }

    fun updateCategory(c: Category) {
        db.update("category", categoryValues(c.name, c.color, c.goal), "id=?", arrayOf("${c.id}"))
        reload()
    }

    fun deleteCategory(id: Long) {
        db.delete("category", "id=?", arrayOf("$id"))
        reload()
    }

    fun add(categoryId: Long, day: LocalDate, note: String = ""): Entry {
        val uid = newUid()
        val e = Entry(insertEntry(uid, categoryId, day, note), uid, categoryId, day, note)
        setList(categoryId, of(categoryId) + e)
        onTracked()
        return e
    }

    fun update(e: Entry) {
        db.update("entry", ContentValues().apply { put("day", e.day.toEpochDay()); put("note", e.note) }, "id=?", arrayOf("${e.id}"))
        setList(e.categoryId, of(e.categoryId).map { if (it.id == e.id) e else it })
    }

    fun delete(e: Entry) {
        db.delete("entry", "id=?", arrayOf("${e.id}"))
        setList(e.categoryId, of(e.categoryId).filter { it.id != e.id })
    }

    /** Macht [delete] rückgängig. */
    fun restore(e: Entry) {
        if (categories.none { it.id == e.categoryId } || of(e.categoryId).any { it.uid == e.uid }) return
        setList(e.categoryId, of(e.categoryId) + e.copy(id = insertEntry(e.uid, e.categoryId, e.day, e.note)))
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
                c.goal?.let { put("goal", JSONObject().put("count", it.count).put("unit", it.unit.name).put("atMost", it.atMost)) }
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
        db.beginTransaction()
        try {
            val byUid = categories.associate { it.uid to it.id }
            val byName = categories.associate { it.name.lowercase() to it.id }.toMutableMap()
            val uids = entries.values.flatten().mapTo(mutableSetOf()) { it.uid }
            for (c in root.getJSONArray("categories").objects()) {
                val uid = c.optString("uid").ifEmpty { newUid() }
                val name = c.getString("name")
                val id = byUid[uid] ?: byName.getOrPut(name.lowercase()) { insertCategory(uid, name, c.getInt("color"), c.optJSONObject("goal")?.let(::readGoal)) }
                if (c.has("entries")) {
                    for (e in c.getJSONArray("entries").objects()) if (uids.add(e.getString("uid"))) {
                        insertEntry(e.getString("uid"), id, LocalDate.parse(e.getString("day")), e.optString("note"))
                        added++
                    }
                } else { // 1.0: höchstens ein Eintrag pro Tag, ohne uid
                    val known = of(id).mapTo(mutableSetOf()) { it.day }
                    val days = c.getJSONArray("days")
                    for (i in 0 until days.length()) {
                        val day = LocalDate.parse(days.getString(i))
                        if (known.add(day)) { insertEntry(newUid(), id, day, ""); added++ }
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        reload()
        return added
    }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    /** Ein unbekanntes Ziel aus einer neueren Version soll den Import nicht verhindern. */
    private fun readGoal(o: JSONObject): Goal? = runCatching {
        Goal(o.getInt("count"), GoalUnit.valueOf(o.getString("unit")), o.optBoolean("atMost")).also { require(it.count > 0) }
    }.getOrNull()

    private fun categoryValues(name: String, color: Int, goal: Goal?) = ContentValues().apply {
        put("name", name)
        put("color", color)
        put("goal_count", goal?.count ?: 0)
        put("goal_unit", goal?.unit?.name ?: "")
        put("goal_at_most", if (goal?.atMost == true) 1 else 0)
    }

    private fun insertCategory(uid: String, name: String, color: Int, goal: Goal?) =
        db.insertOrThrow("category", null, categoryValues(name, color, goal).apply { put("uid", uid) })

    private fun insertEntry(uid: String, categoryId: Long, day: LocalDate, note: String) = db.insertOrThrow(
        "entry", null,
        ContentValues().apply { put("uid", uid); put("category_id", categoryId); put("day", day.toEpochDay()); put("note", note) },
    )

    private fun reload() {
        categories = db.rawQuery("SELECT id, uid, name, color, goal_count, goal_unit, goal_at_most FROM category ORDER BY id", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val goal = if (c.getInt(4) > 0) Goal(c.getInt(4), GoalUnit.valueOf(c.getString(5)), c.getInt(6) == 1) else null
                    add(Category(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3), goal))
                }
            }
        }
        entries = db.rawQuery("SELECT id, uid, category_id, day, note FROM entry ORDER BY day, id", null).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Entry(c.getLong(0), c.getString(1), c.getLong(2), LocalDate.ofEpochDay(c.getLong(3)), c.getString(4))
                )
            }
        }.groupBy { it.categoryId }
        onChanged()
    }
}
