package dev.expenselogger.email.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.contracts.*
import dev.expenselogger.email.core.insights.Commitment
import dev.expenselogger.email.core.insights.CommitmentKind
import dev.expenselogger.email.core.ledger.PaymentSource
import dev.expenselogger.email.data.*
import dev.expenselogger.email.data.notif.LoggedNotification
import dev.expenselogger.email.data.notif.MoneyNotificationListener
import dev.expenselogger.email.data.reminders.*
import dev.expenselogger.email.ui.EXTRA_OPEN
import java.time.LocalDate
import java.time.ZoneId
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReminderIntegrationTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private lateinit var prefs: Prefs
    private lateinit var ledger: LedgerStore
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 10)
    private val now = today.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)

    @Before fun setup() {
        ctx.getSharedPreferences(Prefs.PREFS_NAME, 0).edit().clear().commit()
        ctx.getSharedPreferences("reminders_state", 0).edit().clear().commit()
        prefs = Prefs(ctx)
        prefs.onboarded = true
        ledger = LedgerStore(ctx, dbName = null)
        shadowOf(ctx).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        nm.cancelAll()
    }
    @After fun cleanup() { ledger.close() }

    private fun email(id: String = "gmail:a:1", time: Long = now, body: String = "INR 400 debited from account XX1234 at SAMPLE SHOP.") =
        NormalizedEmail(id, "a", time, "HDFC <alerts@hdfcbank.bank.in>", "alerts@hdfcbank.bank.in", "hdfcbank.bank.in", "Payment", body, body)
    private fun snap(emails: List<NormalizedEmail> = emptyList()) = LedgerRepository.build(ctx, emails, now, ledger, prefs)

    @Test fun schedulingIsIdempotentAndCancelsDisabledReminders() {
        val alarms = shadowOf(ctx.getSystemService(AlarmManager::class.java))
        Reminders.reschedule(ctx)
        assertEquals(2, alarms.scheduledAlarms.size)
        Reminders.reschedule(ctx)
        assertEquals(2, alarms.scheduledAlarms.size)
        prefs.reminders = prefs.reminders.copy(morningBrief = true)
        Reminders.reschedule(ctx)
        assertEquals(3, alarms.scheduledAlarms.size)
        prefs.reminders = ReminderSettings(false, morningBrief = false, weeklyRecap = false)
        Reminders.reschedule(ctx)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        prefs.reminders = ReminderSettings()
        prefs.onboarded = false
        Reminders.reschedule(ctx)
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun manifestRegistersPrivateReceiverAndPermissionProtectedListener() {
        val receiver = ctx.packageManager.getReceiverInfo(ComponentName(ctx, ReminderReceiver::class.java), 0)
        assertFalse(receiver.exported)
        val service = ctx.packageManager.getServiceInfo(ComponentName(ctx, MoneyNotificationListener::class.java), 0)
        assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", service.permission)
    }

    @Test fun nudgeIsOptInAndPrivateAndOpensToday() {
        val before = snap().copy(lastSyncMillis = now - 60_000)
        val after = snap(listOf(email()))
        PostSyncNudge.show(ctx, before, after, now)
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
        prefs.nudges = true
        PostSyncNudge.show(ctx, before, after, now)
        val n = shadowOf(nm).allNotifications.single()
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertEquals("New spending", n.publicVersion.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("TODAY", shadowOf(n.contentIntent).savedIntent.getStringExtra(EXTRA_OPEN))
        assertTrue(n.extras.getString(Notification.EXTRA_TITLE)!!.contains("400"))
    }

    @Test fun initialHistoryReplayOldPaymentsAndRefundsAreSilent() {
        val before = snap()
        val after = snap(listOf(email()))
        assertNull(PostSyncNudge.compose(before, after, now))
        assertNull(PostSyncNudge.compose(after.copy(lastSyncMillis = now), after, now))
        val old = snap(listOf(email(time = now - 86_400_000L)))
        assertNull(PostSyncNudge.compose(before.copy(lastSyncMillis = now - 60_000), old, now))
        val refund = snap(listOf(email(body = "INR 400 refunded to account XX1234 from SAMPLE SHOP.")))
        assertNull(PostSyncNudge.compose(before.copy(lastSyncMillis = now - 60_000), refund, now))
    }

    @Test fun manualAndBackgroundSyncEntryPointPostsOnlyForNewCountedSpending() {
        val account = EmailAccountConfig("a", "Test Gmail", username = "person@example.test")
        ledger.saveEmailAccount(account)
        ledger.updateSyncCursor("a", SyncCursor(1, 1, now - 60_000))
        val credentials = CredentialStore(ctx, InMemoryAesGcmCipher())
        credentials.putPassword("a", "synthetic-app-password")
        prefs.nudges = true
        val raw = RawEmail(EmailEnvelope("gmail:a:2", "a", 2, null, null, now,
            "HDFC <alerts@hdfcbank.bank.in>", "Payment"), plainBody = "INR 400 debited from account XX1234 at SAMPLE SHOP.")
        val connector = object : EmailConnector {
            override fun testConnection(account: EmailAccountConfig, password: String) = Result.success(Unit)
            override fun listFolders(account: EmailAccountConfig, password: String) = listOf("INBOX")
            override fun discoverEnvelopes(account: EmailAccountConfig, password: String, sinceMillis: Long) = emptyList<EmailEnvelope>()
            override fun fetchAlerts(account: EmailAccountConfig, password: String, senderDomains: Set<String>, sinceMillis: Long, cursor: SyncCursor?) =
                FetchResult(listOf(raw), SyncCursor(1, 2, now), false)
        }
        val first = LedgerRepository.syncAll(ctx, now, connector, ledger, credentials, prefs)
        assertEquals(1, first.newEmailsCached)
        assertEquals(1, shadowOf(nm).allNotifications.size)
        nm.cancelAll()
        val again = LedgerRepository.syncAll(ctx, now, connector, ledger, credentials, prefs)
        assertEquals(0, again.newEmailsCached)
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
    }

    @Test fun bankReplacingUpiFallbackDoesNotNudgeAgain() {
        prefs.notificationFallback = true
        val notification = LoggedNotification(1, now - 60_000, "com.phonepe.app", "Paid", "INR 400 paid to SAMPLE SHOP. RRN: 111111111111")
        val before = LedgerRepository.build(ctx, emptyList(), now, ledger, prefs, notifications = listOf(notification)).copy(lastSyncMillis = now - 60_000)
        assertEquals(PaymentSource.NOTIFICATION, before.payments.single().source)
        val after = snap(listOf(email(body = "INR 400 debited from account XX1234 at SAMPLE SHOP.\nRRN: 111111111111")))
        assertNull(PostSyncNudge.compose(before, after, now))
    }

    @Test fun missedSipPostsOncePerBudgetMonthAndRespectsSwitch() {
        ledger.upsertCommitment(Commitment("SAMPLE FUND", "SAMPLE FUND", 5000.0, CommitmentKind.SAVING))
        val lastMonth = today.minusMonths(1).withDayOfMonth(5).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val snapshot = snap(listOf(email(time = lastMonth, body = "INR 5000 debited from account XX1234 at SAMPLE FUND. SIP mutual fund.")))
        prefs.missedSavingEnabled = false
        MissedSavingAlert.check(ctx, today, snapshot)
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
        prefs.missedSavingEnabled = true
        MissedSavingAlert.check(ctx, today, snapshot)
        assertEquals(1, shadowOf(nm).allNotifications.size)
        assertEquals(1, prefs.missedSavingAlerts.size)
        nm.cancelAll()
        MissedSavingAlert.check(ctx, today, snapshot)
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
    }

    @Test @Config(sdk = [31]) fun android12DoesNotRequireAndroid13NotificationPermission() {
        prefs.nudges = true
        val before = snap().copy(lastSyncMillis = now - 60_000)
        PostSyncNudge.show(ctx, before, snap(listOf(email())), now)
        assertEquals(1, shadowOf(nm).allNotifications.size)
    }
}
