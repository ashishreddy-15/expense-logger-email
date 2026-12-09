package dev.expenselogger.email.data.notif

import android.content.ComponentName
import android.app.NotificationManager
import android.app.Notification
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.ledger.PaymentSource
import dev.expenselogger.email.core.parser.*
import dev.expenselogger.email.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationFallbackTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private lateinit var store: LedgerStore
    private lateinit var notifications: NotificationStore
    private lateinit var prefs: Prefs
    private val now = 1_796_800_000_000L
    private val phonepe = "com.phonepe.app"

    @Before fun setup() {
        ctx.getSharedPreferences(Prefs.PREFS_NAME, 0).edit().clear().commit()
        prefs = Prefs(ctx)
        store = LedgerStore(ctx, dbName = null)
        notifications = NotificationStore(ctx, dbName = null)
    }
    @After fun cleanup() { store.close(); notifications.close() }

    private fun alert(id: Long = 1, time: Long = now, text: String = "INR 400 paid to SAMPLE SHOP.", pkg: String = phonepe) =
        LoggedNotification(id, time, pkg, "Payment completed", text)

    private fun bank(time: Long = now, text: String = "INR 400 debited from account XX1234 at SAMPLE SHOP.") = NormalizedEmail(
        "gmail:a:1", "a", time, "HDFC <alerts@hdfcbank.bank.in>", "alerts@hdfcbank.bank.in", "hdfcbank.bank.in", "UPI payment", text, text)

    private fun build(emails: List<NormalizedEmail>, alerts: List<LoggedNotification>) =
        LedgerRepository.build(ctx, emails, now, store, prefs, notifications = alerts)

    @Test fun fallbackDefaultsOffAndUsesOnlyFiveExactPackages() {
        assertFalse(prefs.notificationFallback)
        assertTrue(build(emptyList(), listOf(alert())).payments.isEmpty())
        assertEquals(setOf("com.google.android.apps.nbu.paisa.user", phonepe, "net.one97.paytm", "in.org.npci.upiapp", "com.dreamplug.androidapp"), NotificationPipeline.PACKAGES.keys)
        prefs.notificationFallback = true
        val bogus = listOf("com.whatsapp", "com.google.android.apps.messaging", "com.hdfcbank", "$phonepe.fake", "in.amazon.mShop.android.shopping")
        for (pkg in bogus) assertFalse(notifications.insert(alert(pkg = pkg), "key"))
        for (pkg in NotificationPipeline.PACKAGES.keys) assertTrue(notifications.insert(alert(pkg = pkg), "key"))
        assertEquals(5, notifications.all().size)
    }

    @Test fun listenerRejectsUnrelatedPackagesDisabledOptInAndRevokedAccessBeforeReadingExtras() {
        val service = Robolectric.buildService(MoneyNotificationListener::class.java).create()
        try {
            val manager = ctx.getSystemService(NotificationManager::class.java)
            val component = ComponentName(ctx, MoneyNotificationListener::class.java)
            // Deliberately unreadable extras: touching them would throw.
            fun post(pkg: String) {
                val notification = Notification().apply { extras = null }
                service.get().onNotificationPosted(StatusBarNotification(pkg, pkg, 1, null, 1000, 0, 0,
                    notification, UserHandle.getUserHandleForUid(1000), now))
            }
            shadowOf(manager).setNotificationListenerAccessGranted(component, true)
            post(phonepe) // app opt-in still false
            prefs.notificationFallback = true
            post("com.whatsapp")
            post("$phonepe.fake")
            shadowOf(manager).setNotificationListenerAccessGranted(component, false)
            post(phonepe)
            assertTrue(NotificationStore.get(ctx).all().isEmpty())
        } finally { service.destroy() }
    }

    @Test fun cachesOnlyCompletedPaymentsAndDropsExactRepostsAcrossMinuteBoundaries() {
        listOf("Get INR 400 cashback", "INR 400 payment pending", "INR 400 paid but failed", "INR 400 requested money", "INR 400 will be paid tomorrow", "Your OTP is 123456 for INR 400").forEach {
            assertFalse(it, notifications.insert(alert(text = it), "key"))
        }
        assertTrue(notifications.insert(alert(), "key"))
        assertFalse(notifications.insert(alert(time = now + 120_000), "key"))
        assertTrue(notifications.insert(alert(text = "INR 400 paid to SECOND SHOP."), "second-key"))
        assertEquals(2, notifications.all().size)
        notifications.prune(now + 1)
        assertTrue(notifications.all().isEmpty())
    }

    @Test fun capsTextAt16KiBUtf8AndClearDeletesIt() {
        assertTrue(notifications.insert(alert(text = "INR 400 paid to SAMPLE SHOP. " + "🍵".repeat(10_000)), "key"))
        val saved = notifications.all().single()
        assertTrue((saved.title + saved.text).toByteArray(Charsets.UTF_8).size <= 16 * 1024)
        assertFalse(saved.text.endsWith('\uD83C'))
        notifications.clear()
        assertTrue(notifications.all().isEmpty())
    }

    @Test fun missingAccountAllowedButExplicitForeignAccountRejected() {
        val config = ParserConfig(myAccounts = setOf("1234"))
        assertTrue(NotificationPipeline.parse("Paid", "INR 400 paid to SAMPLE SHOP.", config) is ParseResult.Transaction)
        assertEquals(ParseResult.Ignored(IgnoreReason.NOT_MY_ACCOUNT), NotificationPipeline.parse("Paid", "INR 400 paid from account XX9999 to SAMPLE SHOP.", config))
    }

    @Test fun notificationGapBecomesBankPaymentWhenEmailArrivesAndRetainsSource() {
        prefs.notificationFallback = true
        val n = alert(text = "INR 400 paid to SAMPLE SHOP. UTR: SYNTH123456")
        assertEquals(PaymentSource.NOTIFICATION, build(emptyList(), listOf(n)).payments.single().source)
        // Reference match survives a delay longer than the amount-only time window.
        val email = bank(time = now - 30 * 60_000, text = "INR 400 debited from account XX1234 at SAMPLE SHOP. UTR: SYNTH123456")
        // Labelled fields are supported by the email parser.
        val labelled = email.copy(cleanBody = email.cleanBody + "\nUTR: SYNTH123456")
        val merged = build(listOf(labelled), listOf(n))
        assertEquals(400.0, merged.payments.sumOf { it.amount }, 0.0)
        assertEquals(PaymentSource.EMAIL, merged.payments.single().source)
        assertEquals(ParseResult.Ignored(IgnoreReason.DUPLICATE), merged.rows.first { it.source == PaymentSource.NOTIFICATION }.result)
        assertFalse(prefs.includeUpiApps) // independent of the UPI-email switch
    }

    @Test fun amountWindowIsInclusiveAndDoesNotSwallowRepeatedPurchases() {
        prefs.notificationFallback = true
        val n = alert(time = now - 5 * 60_000)
        assertEquals(1, build(listOf(bank()), listOf(n)).payments.size)
        assertEquals(2, build(listOf(bank()), listOf(n.copy(timeMillis = n.timeMillis - 1))).payments.size)
        val two = build(listOf(bank()), listOf(n, alert(id = 2, text = "INR 400 paid to SECOND SHOP.")))
        assertEquals(2, two.payments.size)
    }

    @Test fun differentReferencesAndOppositeDirectionsDoNotMatch() {
        prefs.notificationFallback = true
        val email = bank(text = "INR 400 debited from account XX1234.\nRRN: 111111111111")
        assertEquals(2, build(listOf(email), listOf(alert(text = "INR 400 paid to SAMPLE SHOP. RRN: 222222222222"))).payments.size)
        val merged = build(listOf(email), listOf(alert(text = "INR 400 received from SAMPLE PERSON.")))
        assertEquals(1, merged.payments.size)
        assertTrue(merged.rows.all { it.result is ParseResult.Transaction })
    }

    @Test fun userMarksAndSavingRulesApplyToNotificationPayments() {
        prefs.notificationFallback = true
        store.setMark("notif:1", MarkReason.NOT_PAYMENT)
        assertTrue(build(emptyList(), listOf(alert())).payments.isEmpty())
        store.setMark("notif:1", null)
        prefs.savingIds = setOf("notif:1")
        val saving = build(emptyList(), listOf(alert()))
        assertTrue(saving.payments.isEmpty())
        assertEquals(TxnKind.INVESTMENT, (saving.rows.single().result as ParseResult.Transaction).kind)
    }

    @Test fun revokedAccessStopsCountingAndTurningOffPurgesCache() {
        val manager = ctx.getSystemService(NotificationManager::class.java)
        val component = ComponentName(ctx, MoneyNotificationListener::class.java)
        val cache = NotificationStore.get(ctx)
        cache.clear()
        cache.insert(alert(), "key")
        prefs.notificationFallback = true
        shadowOf(manager).setNotificationListenerAccessGranted(component, true)
        assertEquals(1, LedgerRepository.reparse(ctx, nowMillis = now, store = store, prefs = prefs).payments.size)
        shadowOf(manager).setNotificationListenerAccessGranted(component, false)
        assertTrue(LedgerRepository.reparse(ctx, nowMillis = now, store = store, prefs = prefs).payments.isEmpty())
        MoneyNotificationListener.setEnabled(ctx, false)
        assertFalse(prefs.notificationFallback)
        assertTrue(cache.all().isEmpty())
    }
}
