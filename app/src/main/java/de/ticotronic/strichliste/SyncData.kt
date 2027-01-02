package de.ticotronic.strichliste

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

// Inhalt der Sync-Datei und das Zusammenführen zweier Stände. Beschreibung für andere Programme: docs/sync-format.md

/** [into]: Diese Kategorie ging wegen gleichen Namens in einer anderen auf. */
data class SyncCategory(
    val uid: String, val name: String, val color: Int, val goal: Goal?,
    val mod: Long, val deleted: Boolean = false, val into: String? = null,
)

/** Gelöschte Einträge bleiben als Marke ohne Inhalt erhalten, sonst kämen sie vom anderen Gerät zurück. */
data class SyncEntry(
    val uid: String, val category: String, val day: LocalDate, val note: String,
    val mod: Long, val deleted: Boolean = false,
) {
    fun tombstone(mod: Long) = SyncEntry(uid, category, LocalDate.EPOCH, "", mod, true)
}

data class SyncData(val categories: Map<String, SyncCategory>, val entries: Map<String, SyncEntry>) {
    constructor(c: Collection<SyncCategory>, e: Collection<SyncEntry>) : this(c.associateBy { it.uid }, e.associateBy { it.uid })

    fun toJson(): String {
        val cats = JSONArray()
        for (c in categories.values.sortedBy { it.uid }) cats.put(JSONObject().apply {
            put("uid", c.uid); put("name", c.name); put("color", c.color); put("mod", c.mod)
            c.goal?.let { put("goal", it.toJson()) }
            if (c.deleted) put("deleted", true)
            c.into?.let { put("into", it) }
        })
        val list = JSONArray()
        for (e in entries.values.sortedWith(compareBy({ it.day }, { it.uid }))) list.put(JSONObject().apply {
            put("uid", e.uid); put("category", e.category); put("mod", e.mod)
            if (e.deleted) put("deleted", true) else put("day", e.day.toString())
            if (e.note.isNotEmpty()) put("note", e.note)
        })
        return JSONObject().put("format", FORMAT).put("version", VERSION).put("categories", cats).put("entries", list).toString(1)
    }

    companion object {
        private const val FORMAT = "strichliste-sync"
        private const val VERSION = 1
        val EMPTY = SyncData(emptyMap(), emptyMap())

        /** Wirft [NewerVersion] oder eine JSON-/Argument-Exception; eine unlesbare Datei darf nie als leer gelten. */
        fun parse(json: String): SyncData {
            val root = JSONObject(json)
            require(root.getString("format") == FORMAT)
            if (root.getInt("version") > VERSION) throw NewerVersion()
            val cats = root.getJSONArray("categories").objects().map { c ->
                SyncCategory(
                    c.getString("uid"), c.getString("name"), c.getInt("color"), c.optJSONObject("goal")?.let(::readGoal),
                    c.getLong("mod"), c.optBoolean("deleted"), c.optString("into").ifEmpty { null },
                )
            }
            val entries = root.getJSONArray("entries").objects().map { e ->
                val deleted = e.optBoolean("deleted")
                SyncEntry(
                    e.getString("uid"), e.getString("category"),
                    if (deleted) LocalDate.EPOCH else LocalDate.parse(e.getString("day")),
                    if (deleted) "" else e.optString("note"), e.getLong("mod"), deleted,
                )
            }
            require(cats.mapTo(mutableSetOf()) { it.uid }.containsAll(entries.map { it.category })) { "Eintrag ohne Kategorie" }
            return SyncData(cats, entries)
        }
    }

    class NewerVersion : Exception()
}

fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

fun Goal.toJson(): JSONObject = JSONObject().put("count", count).put("unit", unit.name).put("atMost", atMost)

/** Ein unbekanntes Ziel aus einer neueren Version soll das Einlesen nicht verhindern. */
fun readGoal(o: JSONObject): Goal? = runCatching {
    Goal(o.getInt("count"), GoalUnit.valueOf(o.getString("unit")), o.optBoolean("atMost")).also { require(it.count > 0) }
}.getOrNull()

/**
 * Je Kategorie und Eintrag gewinnt die neuere Änderung. Das Ergebnis hängt nicht von der Reihenfolge ab,
 * alle Geräte landen also beim selben Stand.
 */
fun merge(a: SyncData, b: SyncData): SyncData {
    fun <T : Any> union(x: Map<String, T>, y: Map<String, T>, mod: (T) -> Long): MutableMap<String, T> {
        val out = x.toMutableMap()
        for ((uid, v) in y) out.merge(uid, v) { o, n ->
            // Bei gleicher Zeit irgendeine feste Regel, Hauptsache auf allen Geräten dieselbe.
            if (compareValuesBy(o, n, { mod(it) }, { it.toString() }) >= 0) o else n
        }
        return out
    }
    val cats = union(a.categories, b.categories) { it.mod }
    val entries = union(a.entries, b.entries) { it.mod }

    // Auf zwei Geräten getrennt angelegte Kategorien mit gleichem Namen zu einer machen.
    for (same in cats.values.filter { !it.deleted }.groupBy { it.name.trim().lowercase() }.values) {
        if (same.size < 2) continue
        val sorted = same.sortedBy { it.uid }
        val keep = sorted.first()
        for (c in sorted.drop(1)) cats[c.uid] = c.copy(mod = c.mod + 1, deleted = true, into = keep.uid)
        val goal = sorted.firstNotNullOfOrNull { it.goal }
        if (keep.goal != goal) cats[keep.uid] = keep.copy(goal = goal, mod = keep.mod + 1)
    }
    fun target(uid: String): String {
        var u = uid
        val seen = mutableSetOf<String>()
        while (seen.add(u)) { val c = cats[u] ?: break; u = if (c.deleted) c.into ?: break else break }
        return u
    }
    for (e in entries.values.toList()) {
        val t = target(e.category)
        if (t != e.category) entries[e.uid] = e.copy(category = t, mod = e.mod + 1)
    }

    // Kategorie gelöscht: ihre Einträge gehen mit. Kam danach noch ein Eintrag dazu, lebt sie für diesen weiter.
    for (c in cats.values.filter { it.deleted && it.into == null }) {
        val live = entries.values.filter { it.category == c.uid && !it.deleted }
        val newest = live.maxOfOrNull { it.mod } ?: continue
        if (newest > c.mod) cats[c.uid] = c.copy(deleted = false, mod = newest)
        for (e in live) if (e.mod <= c.mod) entries[e.uid] = e.tombstone(c.mod)
    }
    return SyncData(cats, entries)
}
