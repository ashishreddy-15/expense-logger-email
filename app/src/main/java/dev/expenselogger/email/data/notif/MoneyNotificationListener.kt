package dev.expenselogger.email.data.notif

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.expenselogger.email.data.Prefs
import java.util.concurrent.Executors

/** Passive, allowlisted UPI fallback. Never cancels, replies to, or changes a notification. */
class MoneyNotificationListener : NotificationListenerService() {
    private val writer = Executors.newSingleThreadExecutor()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Check identity and both opt-ins BEFORE touching extras. No messaging/bank packages.
        if (sbn.packageName !in NotificationPipeline.PACKAGES || !Prefs(this).notificationFallback || !hasAccess(this)) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().take(1024)
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().take(15360)
        val big = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty().take(15360)
        val body = if (big.length > text.length) big else text
        val item = LoggedNotification(0, sbn.postTime, sbn.packageName, title, body)
        val key = sbn.key
        writer.execute {
            runCatching {
                synchronized(STATE_LOCK) {
                    if (Prefs(this).notificationFallback && hasAccess(this)) {
                        NotificationStore.get(this).insert(item, key)
                        NotificationStore.get(this).prune(System.currentTimeMillis() - 365L * 86_400_000L)
                    }
                }
            }
        }
    }

    override fun onDestroy() { writer.shutdown(); super.onDestroy() }

    companion object {
        internal val STATE_LOCK = Any()
        fun hasAccess(context: Context): Boolean = context.getSystemService(android.app.NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(ComponentName(context, MoneyNotificationListener::class.java)) == true

        fun setEnabled(context: Context, enabled: Boolean) = synchronized(STATE_LOCK) {
            Prefs(context).notificationFallback = enabled
            if (!enabled) NotificationStore.get(context).clear()
        }
    }
}
