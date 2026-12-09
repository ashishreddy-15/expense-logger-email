package dev.expenselogger.email.data

import dev.expenselogger.email.core.contracts.EmailAccountConfig
import dev.expenselogger.email.core.contracts.EmailConnector
import dev.expenselogger.email.core.contracts.EmailEnvelope
import dev.expenselogger.email.core.contracts.EmailSenderTier
import dev.expenselogger.email.core.contracts.FetchResult
import dev.expenselogger.email.core.contracts.RawEmail
import dev.expenselogger.email.core.contracts.SyncCursor
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.parser.MarkReason
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LedgerRepositoryTest {

    private lateinit var store: LedgerStore
    private lateinit var credentials: CredentialStore
    private lateinit var prefs: Prefs

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        store = LedgerStore(ctx, dbName = null)
        credentials = CredentialStore(ctx, InMemoryAesGcmCipher())
        credentials.clearAll()
        prefs = Prefs(ctx)
        ctx.getSharedPreferences(Prefs.PREFS_NAME, android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        store.close()
    }

    @Test
    fun accountReportIsPreparedWithPeriodAliasesAndCurrentNames() {
        val ctx = RuntimeEnvironment.getApplication()
        val now = java.time.Instant.parse("2026-12-14T12:00:00Z").toEpochMilli()
        fun email(id: String, body: String, time: Long = now) = NormalizedEmail(
            id, "synthetic", time, "alerts@hdfcbank.bank.in", "alerts@hdfcbank.bank.in",
            "hdfcbank.bank.in", "Transaction alert", body, "Transaction alert",
        )
        val emails = listOf(
            email("a", "Rs.500.00 debited from A/c XX1234"),
            email("b", "Rs.300.00 debited from card XX5678"),
            email("c", "Rs.50.00 debited via UPI"),
            email("old", "Rs.700.00 debited from A/c XX1234", now - 45L * 86_400_000),
        )
        prefs.myAccounts = setOf("1234", "5678")
        prefs.accountAliases = mapOf("5678" to "1234")
        prefs.accountNames = mapOf("1234" to "Household")
        store.addCash(now, 20.0, "Test cash", null)
        fun load() = LedgerRepository.build(ctx, emails, nowMillis = now, store = store, prefs = prefs,
            zone = java.time.ZoneId.of("UTC")).accountReport
        val first = load()
        assertEquals("Household", first.accounts.single().name)
        assertEquals(800.0, first.accounts.single().spent, 0.01)
        assertEquals(setOf("a", "b"), first.accounts.single().paymentIds.toSet())
        prefs.accountNames = mapOf("1234" to "Daily account")
        assertEquals("Daily account", load().accounts.single().name)
        prefs.accountAliases = emptyMap()
        assertEquals(2, load().accounts.size)
    }

    @Test
    fun syncAllPersistsCacheAndHandlesUidValidityResetWithoutDuplicates() {
        val ctx = RuntimeEnvironment.getApplication()
        val acct = EmailAccountConfig(id = "gmail-1", label = "Gmail", username = "a@example.com")
        store.saveEmailAccount(acct)
        credentials.putPassword("gmail-1", "app-pass-1234")

        val t0 = 1_765_200_000_000L
        val raw1 = RawEmail(
            envelope = EmailEnvelope(
                id = "gmail:gmail-1:1001",
                accountId = "gmail-1",
                uid = 10L,
                gmailMsgId = 1001L,
                timeMillis = t0,
                fromRaw = "HDFC Bank <alerts@hdfcbank.bank.in>",
                subject = "UPI Alert",
            ),
            plainBody = "Rs. 500.00 debited from A/c XX1234 at Zomato on 09-12-26",
        )
        val raw2 = RawEmail(
            envelope = EmailEnvelope(
                id = "gmail:gmail-1:1002",
                accountId = "gmail-1",
                uid = 2L,
                gmailMsgId = 1002L,
                timeMillis = t0 + 60_000L,
                fromRaw = "ICICI Bank <alerts@icici.bank.in>",
                subject = "Card Alert",
            ),
            plainBody = "INR 1,200.00 spent on ICICI Card XX5678 at Amazon Fresh",
        )

        // First sync: caches raw1 with uidValidity=100, lastUid=10
        val connector1 = FakeConnector(
            fetchResult = FetchResult(
                emails = listOf(raw1),
                nextCursor = SyncCursor(uidValidity = 100L, lastUid = 10L, lastSyncMillis = t0 + 10_000L),
                uidValidityReset = false,
            ),
        )
        val s1 = LedgerRepository.syncAll(ctx, nowMillis = t0 + 10_000L, connector = connector1, store = store, credentials = credentials, prefs = prefs)
        assertEquals(1, s1.accountsSynced)
        assertEquals(1, s1.newEmailsCached)
        assertEquals(0, s1.uidValidityResets)
        assertEquals(100L, store.emailAccount("gmail-1")!!.cursor.uidValidity)

        // Second sync: UIDVALIDITY changed to 200, re-fetches raw1 + new raw2
        val connector2 = FakeConnector(
            fetchResult = FetchResult(
                emails = listOf(raw1, raw2),
                nextCursor = SyncCursor(uidValidity = 200L, lastUid = 2L, lastSyncMillis = t0 + 120_000L),
                uidValidityReset = true,
            ),
        )
        val s2 = LedgerRepository.syncAll(ctx, nowMillis = t0 + 120_000L, connector = connector2, store = store, credentials = credentials, prefs = prefs)
        assertEquals(1, s2.accountsSynced)
        assertEquals(1, s2.newEmailsCached) // raw1 was already cached by msg_id PK!
        assertEquals(1, s2.uidValidityResets)
        assertEquals(200L, store.emailAccount("gmail-1")!!.cursor.uidValidity)
        assertEquals(2, store.emailCacheCount())

        // Offline reparse reads straight from SQLite without any connector/network
        val snap = LedgerRepository.reparse(ctx, days = 90, nowMillis = t0 + 200_000L, store = store, prefs = prefs)
        assertEquals(2, snap.payments.size)
        assertEquals(1700.0, snap.payments.sumOf { it.amount }, 0.01)

        // Marking one message as NOT_PAYMENT updates offline reparse immediately
        store.setMark("gmail:gmail-1:1001", MarkReason.NOT_PAYMENT)
        val snapAfterMark = LedgerRepository.reparse(ctx, days = 90, nowMillis = t0 + 200_000L, store = store, prefs = prefs)
        assertEquals(1, snapAfterMark.payments.size)
        assertEquals(1200.0, snapAfterMark.payments.sumOf { it.amount }, 0.01)
    }

    @Test
    fun syncAllReportsMissingCredentialsAndTransientNetworkErrors() {
        val ctx = RuntimeEnvironment.getApplication()
        store.saveEmailAccount(EmailAccountConfig(id = "a1", label = "No Creds", username = "x@example.com"))
        store.saveEmailAccount(EmailAccountConfig(id = "a2", label = "Offline", username = "y@example.com"))
        credentials.putPassword("a2", "secret")

        val failingConnector = FakeConnector(throwOnFetch = IOException("Socket timeout"))
        val summary = LedgerRepository.syncAll(ctx, connector = failingConnector, store = store, credentials = credentials, prefs = prefs)
        assertEquals(0, summary.accountsSynced)
        assertEquals(SyncErrorKind.MISSING_CREDENTIALS, summary.errors["a1"])
        assertEquals(SyncErrorKind.NETWORK_OR_TIMEOUT, summary.errors["a2"])
        assertTrue(summary.hasTransientError)
    }

    @Test
    fun discoverSendersGroupsAndRanksBanksBeforePromo() {
        val acct = EmailAccountConfig(id = "g1", label = "Gmail", username = "u@example.com")
        val connector = FakeConnector(
            envelopes = listOf(
                EmailEnvelope("1", "g1", 1, null, null, 1000L, "HDFC Offers <no-reply@mailers.hdfcbank.bank.in>", "Offer"),
                EmailEnvelope("2", "g1", 2, null, null, 2000L, "HDFC Bank <alerts@hdfcbank.bank.in>", "Alert 1"),
                EmailEnvelope("3", "g1", 3, null, null, 3000L, "HDFC Bank <alerts@hdfcbank.bank.in>", "Alert 2"),
                EmailEnvelope("4", "g1", 4, null, null, 2500L, "Paytm <no-reply@info.paytm.com>", "Paid"),
            ),
        )
        val groups = LedgerRepository.discoverSenders(acct, "pw", 0L, connector)
        assertEquals(3, groups.size)
        assertEquals("hdfcbank.bank.in", groups[0].domain)
        assertEquals(EmailSenderTier.BANK_OR_CARD, groups[0].tier)
        assertEquals(2, groups[0].messageCount)
        assertFalse(groups[0].isBulkOrPromo)

        assertEquals("info.paytm.com", groups[1].domain)
        assertEquals(EmailSenderTier.UPI_APP, groups[1].tier)

        assertEquals("mailers.hdfcbank.bank.in", groups[2].domain)
        assertTrue(groups[2].isBulkOrPromo)
    }

    private class FakeConnector(
        private val envelopes: List<EmailEnvelope> = emptyList(),
        private val fetchResult: FetchResult = FetchResult(emptyList(), SyncCursor()),
        private val throwOnFetch: Throwable? = null,
    ) : EmailConnector {
        override fun testConnection(account: EmailAccountConfig, password: String): Result<Unit> = Result.success(Unit)
        override fun listFolders(account: EmailAccountConfig, password: String): List<String> = listOf("INBOX")
        override fun discoverEnvelopes(account: EmailAccountConfig, password: String, sinceMillis: Long): List<EmailEnvelope> = envelopes
        override fun fetchAlerts(
            account: EmailAccountConfig,
            password: String,
            senderDomains: Set<String>,
            sinceMillis: Long,
            cursor: SyncCursor?,
        ): FetchResult {
            throwOnFetch?.let { throw it }
            return fetchResult
        }
    }
}
