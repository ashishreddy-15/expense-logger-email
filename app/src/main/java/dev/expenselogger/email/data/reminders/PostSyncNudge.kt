package dev.expenselogger.email.data.reminders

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
import dev.expenselogger.email.core.parser.ParseResult
import dev.expenselogger.email.data.Prefs
import dev.expenselogger.email.data.Snapshot
import dev.expenselogger.email.ui.EXTRA_OPEN
import dev.expenselogger.email.ui.money
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/** One opt-in summary after sync, using the very same counted ledger as Today. */
object PostSyncNudge {
    private const val CHANNEL = "spend_nudges"
    private const val ID = 2200

    internal fun compose(before: Snapshot, after: Snapshot, now: Long, zone: ZoneId = ZoneId.systemDefault()): ReminderMessage? {
        // Initial history download is silent. Later syncs announce only new spending today.
        if (before.lastSyncMillis == 0L) return null
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val oldIds = before.payments.map { it.id }.toSet()
        val oldRows = before.rows.filter { row -> before.payments.any { it.id == row.email.id } }
        val added = after.payments.filter { p ->
            p.id !in oldIds && !p.isRefund && p.timeMillis <= now &&
                Instant.ofEpochMilli(p.timeMillis).atZone(zone).toLocalDate() == today &&
                // A bank email replacing an already-counted UPI alert is no new spending.
                oldRows.none { row ->
                    val old = row.result as? ParseResult.Transaction
                    val fresh = after.rows.firstOrNull { it.email.id == p.id }?.result as? ParseResult.Transaction
                    old != null && fresh != null && old.amount == fresh.amount && old.outflow == fresh.outflow &&
                        ((old.reference != null && old.reference.equals(fresh.reference, true)) ||
                            (row.source != p.source && abs(row.email.timeMillis - p.timeMillis) <= 5 * 60_000L &&
                                (old.reference == null || fresh.reference == null)))
                }
        }
        if (added.isEmpty()) return null
        val title = "${money(added.sumOf { it.amount })} in new spending"
        val billsOnly = added.all { it.isBill }
        val r = after.report
        val line = if (billsOnly) "Monthly bills, already kept aside: today's limit unchanged"
        else r.leftToday?.let { if (it >= 0) "${money(it)} left for today" else "Over today's limit by ${money(-it)}" }
            ?: "Today ${money(r.spentToday)} · this month ${money(r.spentPeriod)}"
        return ReminderMessage(title, listOf(line), "TODAY")
    }

    fun show(ctx: Context, before: Snapshot, after: Snapshot, now: Long) {
        if (!Prefs(ctx).nudges || !Prefs(ctx).onboarded || !canPostNotifications(ctx)) return
        val message = compose(before, after, now) ?: return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Spending nudges", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, ID,
            Intent(ctx, MainActivity::class.java).putExtra(EXTRA_OPEN, message.openTab)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_stat_spend)
            .setContentTitle(message.title).setContentText(message.body).setContentIntent(open)
            .setAutoCancel(true).privateOnLockScreen(ctx, CHANNEL, "New spending").build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(ctx).notify(ID, notification)
    }
}
