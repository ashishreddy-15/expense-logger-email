package dev.expenselogger.email.data.reminders

import dev.expenselogger.email.data.reminders.privateOnLockScreen
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.expenselogger.email.MainActivity
import dev.expenselogger.email.R
import dev.expenselogger.email.data.LedgerRepository
import dev.expenselogger.email.data.Prefs
import dev.expenselogger.email.ui.EXTRA_OPEN
import java.time.ZoneId

/** Builds and posts a reminder notification. Call off the main thread (it reads the local ledger). */
object ReminderNotifier {

    private fun channelId(kind: ReminderKind) = when (kind) {
        ReminderKind.DAILY_REVIEW -> "reminder_daily"
        ReminderKind.MORNING_BRIEF -> "reminder_morning"
        ReminderKind.WEEKLY_RECAP -> "reminder_weekly"
    }

    /** What a locked phone shows instead of the amounts. */
    private fun publicTitle(kind: ReminderKind) = when (kind) {
        ReminderKind.DAILY_REVIEW -> "Daily check-in"
        ReminderKind.MORNING_BRIEF -> "Morning brief"
        ReminderKind.WEEKLY_RECAP -> "Weekly recap"
    }

    private fun channel(kind: ReminderKind) = when (kind) {
        ReminderKind.DAILY_REVIEW -> NotificationChannel(
            channelId(kind), "Daily check-in", NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = "Evening summary of today's spending and what's left to rate" }
        ReminderKind.MORNING_BRIEF -> NotificationChannel(
            channelId(kind), "Morning brief", NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = "Today's limit and how yesterday went" }
        ReminderKind.WEEKLY_RECAP -> NotificationChannel(
            channelId(kind), "Weekly recap", NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = "Sunday look back at your week" }
    }

    fun show(ctx: Context, kind: ReminderKind) {
        if (!canPostNotifications(ctx)) return
        // The alarm may be stale if the setting was just turned off.
        if (!Prefs(ctx).onboarded || !ReminderSchedule.enabled(kind, Prefs(ctx).reminders)) return

        val snap = LedgerRepository.reparse(ctx)
        val msg = ReminderText.compose(
            kind, snap.report, snap.categoryReport, snap.streaks, snap.payments, ZoneId.systemDefault(),
        ) ?: return

        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(ReminderKind.entries.map { channel(it) })

        val open = PendingIntent.getActivity(
            ctx,
            kind.requestCode,
            Intent(ctx, MainActivity::class.java)
                .putExtra(EXTRA_OPEN, msg.openTab)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, channelId(kind))
            .setSmallIcon(R.drawable.ic_stat_spend)
            .setContentTitle(msg.title)
            .setContentText(msg.lines.firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(msg.body))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .privateOnLockScreen(ctx, channelId(kind), publicTitle(kind))
            .build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(ctx).notify(kind.requestCode, n)
    }
}
