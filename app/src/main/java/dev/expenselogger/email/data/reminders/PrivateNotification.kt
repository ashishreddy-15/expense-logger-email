package dev.expenselogger.email.data.reminders

import android.content.Context
import androidx.core.app.NotificationCompat
import dev.expenselogger.email.R

internal fun canPostNotifications(ctx: Context): Boolean =
    (android.os.Build.VERSION.SDK_INT < 33 || androidx.core.content.ContextCompat.checkSelfPermission(
        ctx, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) &&
        androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()

/**
 * Amounts and payees stay off the lock screen: the notification is PRIVATE, and the locked
 * phone shows only [publicTitle] ("New payment"). The full text appears once unlocked.
 */
fun NotificationCompat.Builder.privateOnLockScreen(ctx: Context, channel: String, publicTitle: String): NotificationCompat.Builder =
    setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(
        NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_spend)
            .setContentTitle(publicTitle)
            .setContentText("Unlock to see details")
            .build(),
    )
