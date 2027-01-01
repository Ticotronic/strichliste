package de.ticotronic.strichliste

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import androidx.core.widget.RemoteViewsCompat
import java.time.LocalDate
import java.time.ZoneId

/** Liste aller Kategorien: "+" trägt für heute ein, "−" nimmt den letzten heutigen Eintrag ohne Notiz zurück. */
class Widget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? App ?: return
        if (intent.action == ACTION_TAP) {
            tap(app.store, intent.getLongExtra(EXTRA_CATEGORY, -1), intent.getBooleanExtra(EXTRA_ADD, true), LocalDate.now())
        }
        // Auch bei Mitternachtswecker, neuer Uhrzeit, neuem Widget und App-Update einfach alles neu zeichnen.
        updateAll(app, app.store)
    }

    companion object {
        const val ACTION_TAP = "de.ticotronic.strichliste.TAP"
        const val EXTRA_CATEGORY = "category"
        const val EXTRA_ADD = "add"

        fun tap(store: Store, categoryId: Long, add: Boolean, today: LocalDate) {
            if (store.categories.none { it.id == categoryId }) return // inzwischen gelöscht
            if (add) store.add(categoryId, today) else removable(store.of(categoryId), today)?.let(store::delete)
        }

        /** Einträge mit Notiz gehen nicht durch einen versehentlichen Tipp verloren. */
        private fun removable(entries: List<Entry>, today: LocalDate) = entries.lastOrNull { it.day == today && it.note.isEmpty() }

        fun updateAll(context: Context, store: Store) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, Widget::class.java))
            if (ids.isEmpty()) return
            val today = LocalDate.now()
            for (id in ids) manager.updateAppWidget(id, views(context, store, id, today))
            scheduleMidnight(context, today)
        }

        private fun views(context: Context, store: Store, widgetId: Int, today: LocalDate): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget)
            v.setOnClickPendingIntent(
                R.id.widget_title,
                PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            // Veränderlich, weil jede Zeile Kategorie und Richtung ergänzt; das Ziel ist fest auf diese Klasse gesetzt.
            v.setPendingIntentTemplate(
                R.id.widget_list,
                PendingIntent.getBroadcast(
                    context, 2, Intent(context, Widget::class.java).setAction(ACTION_TAP),
                    PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
                ),
            )
            val items = RemoteViewsCompat.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
            for (c in store.categories) items.addItem(c.id, row(context, c, store.of(c.id), today))
            RemoteViewsCompat.setRemoteAdapter(context, v, widgetId, R.id.widget_list, items.build())
            v.setEmptyView(R.id.widget_list, R.id.widget_empty)
            return v
        }

        fun row(context: Context, c: Category, entries: List<Entry>, today: LocalDate) =
            RemoteViews(context.packageName, R.layout.widget_row).apply {
                val n = entries.count { it.day == today }
                setInt(R.id.row_dot, "setColorFilter", categoryArgb(c.color))
                setTextViewText(R.id.row_name, c.name)
                setTextViewText(
                    R.id.row_state,
                    if (n > 0) "Heute $n×" else entries.lastOrNull { it.day < today }?.let { "Zuletzt ${ago(it.day, today)}" } ?: "Noch kein Eintrag",
                )
                fun tap(add: Boolean) = Intent().putExtra(EXTRA_CATEGORY, c.id).putExtra(EXTRA_ADD, add)
                setOnClickFillInIntent(R.id.row_add, tap(true))
                setContentDescription(R.id.row_add, "${c.name} heute eintragen")
                setViewVisibility(R.id.row_remove, if (removable(entries, today) != null) View.VISIBLE else View.GONE)
                setOnClickFillInIntent(R.id.row_remove, tap(false))
                setContentDescription(R.id.row_remove, "${c.name}: letzten Eintrag von heute entfernen")
            }

        /** Weckt das Gerät nicht: Ist der Bildschirm aus, kommt der Wechsel beim nächsten Aufwachen. */
        private fun scheduleMidnight(context: Context, today: LocalDate) {
            val at = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 1_000
            context.getSystemService(AlarmManager::class.java).set(
                AlarmManager.RTC, at,
                PendingIntent.getBroadcast(context, 3, Intent(context, Widget::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
        }
    }
}
