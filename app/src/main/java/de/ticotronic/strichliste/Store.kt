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

data class Category(val id: Long, val name: String, val color: Int)

private class Db(context: Context) : SQLiteOpenHelper(context, "strichliste.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE category(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, color INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE entry(category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE, " +
                "day INTEGER NOT NULL, PRIMARY KEY(category_id, day)) WITHOUT ROWID"
        )
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
}

/** Hält alle Daten im Speicher (ein paar hundert Zeilen pro Jahr) und schreibt jede Änderung sofort in SQLite. */
class Store(context: Context) {
    private val db = Db(context).writableDatabase

    var categories by mutableStateOf(emptyList<Category>())
        private set
    var entries by mutableStateOf(emptyMap<Long, Set<LocalDate>>())
        private set

    init { reload() }

    fun days(categoryId: Long): Set<LocalDate> = entries[categoryId].orEmpty()

    fun addCategory(name: String, color: Int): Long {
        val id = insertCategory(name, color)
        reload()
        return id
    }

    fun updateCategory(c: Category) {
        db.update("category", values(c.name, c.color), "id=?", arrayOf(c.id.toString()))
        reload()
    }

    fun deleteCategory(id: Long) {
        db.delete("category", "id=?", arrayOf(id.toString()))
        reload()
    }

    fun set(categoryId: Long, day: LocalDate, present: Boolean) {
        if (present) insertEntry(categoryId, day)
        else db.delete("entry", "category_id=? AND day=?", arrayOf(categoryId.toString(), day.toEpochDay().toString()))
        entries = entries + (categoryId to if (present) days(categoryId) + day else days(categoryId) - day)
    }

    fun export(): String {
        val cats = JSONArray()
        for (c in categories) cats.put(
            JSONObject().put("name", c.name).put("color", c.color)
                .put("days", JSONArray(days(c.id).sorted().map { it.toString() }))
        )
        return JSONObject().put("format", "strichliste").put("version", 1).put("categories", cats).toString(2)
    }

    /** Ergänzt vorhandene Daten, löscht nie etwas. Liefert die Zahl neuer Einträge. Wirft bei ungültiger Datei. */
    fun import(json: String): Int {
        val root = JSONObject(json)
        require(root.getString("format") == "strichliste")
        val before = entries.values.sumOf { it.size }
        db.beginTransaction()
        try {
            val known = categories.associate { it.name to it.id }.toMutableMap()
            val cats = root.getJSONArray("categories")
            for (i in 0 until cats.length()) {
                val c = cats.getJSONObject(i)
                val name = c.getString("name")
                val id = known.getOrPut(name) { insertCategory(name, c.getInt("color")) }
                val days = c.getJSONArray("days")
                for (j in 0 until days.length()) insertEntry(id, LocalDate.parse(days.getString(j)))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        reload()
        return entries.values.sumOf { it.size } - before
    }

    private fun values(name: String, color: Int) = ContentValues().apply { put("name", name); put("color", color) }

    private fun insertCategory(name: String, color: Int) = db.insertOrThrow("category", null, values(name, color))

    private fun insertEntry(categoryId: Long, day: LocalDate) {
        val v = ContentValues().apply { put("category_id", categoryId); put("day", day.toEpochDay()) }
        db.insertWithOnConflict("entry", null, v, SQLiteDatabase.CONFLICT_IGNORE)
    }

    private fun reload() {
        categories = db.rawQuery("SELECT id, name, color FROM category ORDER BY id", null).use { c ->
            buildList { while (c.moveToNext()) add(Category(c.getLong(0), c.getString(1), c.getInt(2))) }
        }
        entries = db.rawQuery("SELECT category_id, day FROM entry", null).use { c ->
            buildMap<Long, MutableSet<LocalDate>> {
                while (c.moveToNext()) getOrPut(c.getLong(0)) { mutableSetOf() }.add(LocalDate.ofEpochDay(c.getLong(1)))
            }
        }
    }
}
