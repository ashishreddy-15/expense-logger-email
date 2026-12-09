package dev.expenselogger.email.data.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalDate
import kotlin.concurrent.thread

/**
 * Gets the reminder alarms, plus boot / app update / clock and time-zone changes (which clear or shift
 * alarms) to schedule them again. Not exported: only this app and the system can reach it.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext ?: context
        val kind = ReminderKind.fromAction(intent.action)
        if (kind == null && intent.action !in SYSTEM_ACTIONS) return
        // Record before anything else, so an app resume right now can't schedule this one again.
        if (kind != null) runCatching { Reminders.markFired(app, kind, LocalDate.now()) }

        val pending = goAsync()
        thread(name = "reminders") {
            try {
                if (kind != null) {
                    try {
                        ReminderNotifier.show(app, kind)
                    } catch (_: Exception) {
                        // Best-effort: a reminder that can't be built is simply skipped.
                    }
                    try {
                        MissedSavingAlert.check(app)
                    } catch (_: Exception) {
                    }
                }
                Reminders.reschedule(app)
            } catch (_: Throwable) {
                // Never crash in the background.
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val SYSTEM_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, // "android.intent.action.TIME_SET"
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}
