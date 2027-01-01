package de.ticotronic.strichliste

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.time.LocalDate

/** Einstellungen; beobachtbar, damit die Oberfläche sofort reagiert. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private var periodState by mutableStateOf(Period.decode(sp.getString("period", null)))
    var period: Period
        get() = periodState
        set(v) { periodState = v; sp.edit { putString("period", v.encode()) } }

    private var onState by mutableStateOf(sp.getBoolean("reminderOn", false))
    var reminderOn: Boolean
        get() = onState
        set(v) { onState = v; sp.edit { putBoolean("reminderOn", v) } }

    private var daysState by mutableStateOf(sp.getInt("reminderDays", 7))
    var reminderDays: Int
        get() = daysState
        set(v) { daysState = v; sp.edit { putInt("reminderDays", v) } }

    /** Tag, an dem zuletzt etwas eingetragen wurde (nicht das Datum des Ereignisses). */
    var lastTracked: LocalDate
        get() = LocalDate.ofEpochDay(sp.getLong("lastTracked", 0))
        set(v) = sp.edit { putLong("lastTracked", v.toEpochDay()) }

    var lastReminded: LocalDate?
        get() = sp.getLong("lastReminded", 0).takeIf { it > 0 }?.let(LocalDate::ofEpochDay)
        set(v) = sp.edit { putLong("lastReminded", v?.toEpochDay() ?: 0) }

    init {
        // Erster Start (auch nach dem Update von 1.0): ab jetzt zählen.
        if (!sp.contains("lastTracked")) lastTracked = LocalDate.now()
    }
}
