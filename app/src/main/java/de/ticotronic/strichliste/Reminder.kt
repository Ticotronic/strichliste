package de.ticotronic.strichliste

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val REMIND_AT: LocalTime = LocalTime.of(19, 0)

/** Erster Tag, an dem erinnert werden darf: [days] Tage nach dem letzten Eintragen bzw. der letzten Erinnerung. */
fun reminderDue(lastTracked: LocalDate, lastReminded: LocalDate?, days: Int): LocalDate =
    maxOf(lastTracked, lastReminded ?: lastTracked).plusDays(days.toLong())

/** Nächster Weckzeitpunkt. Ist der Termin schon verstrichen (Handy war aus), die nächste 19-Uhr-Marke. */
fun nextAlarm(due: LocalDate, now: LocalDateTime): LocalDateTime {
    val planned = due.atTime(REMIND_AT)
    if (planned > now) return planned
    val today = now.toLocalDate().atTime(REMIND_AT)
    return if (today > now) today else today.plusDays(1)
}

/** Erinnert, wenn in keiner Kategorie etwas eingetragen wurde. Der Wecker ist ungenau, spart dafür Akku. */
object Reminder {
    private const val CHANNEL = "inactivity"
    const val NOTIFICATION_ID = 1

    fun schedule(context: Context, prefs: Prefs, now: LocalDateTime = LocalDateTime.now()) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        alarms.cancel(intent)
        if (!prefs.reminderOn) return
        val at = nextAlarm(reminderDue(prefs.lastTracked, prefs.lastReminded, prefs.reminderDays), now)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), intent)
    }

    fun fire(context: Context, prefs: Prefs, hasCategories: Boolean, now: LocalDateTime = LocalDateTime.now()) {
        val today = now.toLocalDate()
        val due = reminderDue(prefs.lastTracked, prefs.lastReminded, prefs.reminderDays)
        if (prefs.reminderOn && hasCategories && today >= due && now.toLocalTime() >= REMIND_AT) {
            show(context, (today.toEpochDay() - prefs.lastTracked.toEpochDay()).toInt())
            prefs.lastReminded = today
        }
        schedule(context, prefs, now)
    }

    fun clear(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)

    private fun show(context: Context, days: Int) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Erinnerung", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        nm.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("Seit ${daysDative(days)} nichts getrackt")
                .setContentText("Hat sich etwas von deinen Sachen ereignet?")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? App ?: return
        Reminder.fire(app, app.prefs, app.store.categories.isNotEmpty())
    }
}
