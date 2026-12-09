package dev.expenselogger.email.data.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import dev.expenselogger.email.data.Prefs
import java.time.LocalDate
import java.time.ZoneId

/**
 * Scheduling for the evening check-in, morning brief and weekly recap.
 * CONTRACT: safe to call any time, idempotent; reads Prefs.reminders and (re)schedules or cancels every
 * reminder accordingly. Uses inexact alarms (setWindow), so no special alarm permission is needed.
 */
object Reminders {
    private const val STATE = "reminders_state"

    fun reschedule(context: Context) {
        try {
            val ctx = context.applicationContext ?: context
            val am = ctx.getSystemService(AlarmManager::class.java) ?: return
            val prefs = Prefs(ctx)
            val settings = if (prefs.onboarded) prefs.reminders else
                prefs.reminders.copy(dailyReview = false, morningBrief = false, weeklyRecap = false)
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            for (kind in ReminderKind.entries) {
                val at = ReminderSchedule.nextTrigger(kind, settings, now, zone, lastFired(ctx, kind))
                if (at == null) {
                    existing(ctx, kind)?.let { am.cancel(it); it.cancel() }
                } else {
                    am.setWindow(AlarmManager.RTC_WAKEUP, at, ReminderSchedule.WINDOW_MILLIS, alarmIntent(ctx, kind))
                }
            }
        } catch (_: Exception) {
            // Reminders are best-effort; never take the app down over scheduling.
        }
    }

    /** Remember that [kind] went off today, so a reschedule doesn't fire it again. */
    internal fun markFired(context: Context, kind: ReminderKind, day: LocalDate) {
        state(context).edit { putLong("last_${kind.name}", day.toEpochDay()) }
    }

    private fun lastFired(context: Context, kind: ReminderKind): LocalDate? =
        state(context).getLong("last_${kind.name}", Long.MIN_VALUE)
            .takeIf { it != Long.MIN_VALUE }?.let { LocalDate.ofEpochDay(it) }

    private fun state(context: Context) = context.getSharedPreferences(STATE, Context.MODE_PRIVATE)

    private fun intent(context: Context, kind: ReminderKind) =
        Intent(context, ReminderReceiver::class.java).setAction(kind.action)

    private fun alarmIntent(context: Context, kind: ReminderKind): PendingIntent = PendingIntent.getBroadcast(
        context, kind.requestCode, intent(context, kind),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun existing(context: Context, kind: ReminderKind): PendingIntent? = PendingIntent.getBroadcast(
        context, kind.requestCode, intent(context, kind),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
    )
}
