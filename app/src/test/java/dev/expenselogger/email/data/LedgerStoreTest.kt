package dev.expenselogger.email.data

import dev.expenselogger.email.core.contracts.EmailAccountConfig
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.contracts.SyncCursor
import dev.expenselogger.email.core.insights.Commitment
import dev.expenselogger.email.core.insights.CommitmentKind
import dev.expenselogger.email.core.ledger.Categories
import dev.expenselogger.email.core.parser.MarkReason
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LedgerStoreTest {

    private lateinit var store: LedgerStore

    @Before
    fun setUp() {
        store = LedgerStore(RuntimeEnvironment.getApplication(), dbName = null)
    }

    @After
    fun tearDown() {
        store.close()
    }

    @Test
    fun seedsDefaultCategoriesOnCreate() {
        val cats = store.categories()
        assertEquals(Categories.DEFAULTS.size, cats.size)
        assertEquals("food", cats.first().id)
    }

    @Test
    fun emailAccountCrudAndCursorResetOnFolderChange() {
        val cfg = EmailAccountConfig(
            id = "gmail-1",
            label = "Personal Gmail",
            username = "user@example.com",
            folder = "INBOX",
        )
        store.saveEmailAccount(cfg)
        store.updateSyncCursor("gmail-1", SyncCursor(uidValidity = 100L, lastUid = 55L, lastSyncMillis = 12345L))

        val loaded = store.emailAccount("gmail-1")!!
        assertEquals(100L, loaded.cursor.uidValidity)
        assertEquals(55L, loaded.cursor.lastUid)

        // Updating label keeps cursor intact
        store.saveEmailAccount(cfg.copy(label = "Primary Gmail"))
        assertEquals(55L, store.emailAccount("gmail-1")!!.cursor.lastUid)

        // Changing folder resets cursor cleanly
        store.saveEmailAccount(cfg.copy(folder = "BankAlerts"))
        val afterFolderChange = store.emailAccount("gmail-1")!!
        assertEquals("BankAlerts", afterFolderChange.config.folder)
        assertEquals(0L, afterFolderChange.cursor.uidValidity)
        assertEquals(0L, afterFolderChange.cursor.lastUid)

        // Cache + account deletion purges cached emails for that account
        store.upsertCachedEmails(listOf(sampleEmail("gmail:gmail-1:1", "gmail-1", 1000L)))
        assertEquals(1, store.emailCacheCount("gmail-1"))
        store.deleteEmailAccount("gmail-1", purgeCachedEmails = true)
        assertNull(store.emailAccount("gmail-1"))
        assertEquals(0, store.emailCacheCount("gmail-1"))
    }

    @Test
    fun emailCacheEnforces16KbUtf8CapAndIdempotentUpsert() {
        // Multi-byte rupee symbol (3 bytes in UTF-8) repeated 7000 times = 21,000 bytes > 16 KB
        val hugeBody = "₹".repeat(7_000)
        val email = sampleEmail("gmail:a1:99", "a1", 5000L, body = hugeBody)

        assertEquals(1, store.upsertCachedEmails(listOf(email)))
        // Second upsert of same ID counts as 0 newly inserted
        assertEquals(0, store.upsertCachedEmails(listOf(email)))

        val cached = store.cachedEmail("gmail:a1:99")
        assertNotNull(cached)
        val byteLen = cached!!.cleanBody.toByteArray(StandardCharsets.UTF_8).size
        assertTrue("Expected <= 16384 bytes, got $byteLen", byteLen <= LedgerStore.MAX_CACHED_BODY_BYTES)
        assertTrue(byteLen >= LedgerStore.MAX_CACHED_BODY_BYTES - 3)
    }

    @Test
    fun stringMessageMarksAndLedgerTablesRoundTrip() {
        val msgId = "gmail:acct1:18493029485712"
        store.setMark(msgId, MarkReason.NOT_PAYMENT)
        assertEquals(MarkReason.NOT_PAYMENT, store.marks()[msgId])
        store.setMark(msgId, null)
        assertNull(store.marks()[msgId])

        store.setCategory(msgId, "food")
        store.setWorth(msgId, true)
        store.setNote(msgId, "Team lunch")
        val a = store.assignments()[msgId]!!
        assertEquals("food", a.categoryId)
        assertEquals(true, a.worth)
        assertEquals("Team lunch", a.note)

        store.setPayeeRule("swiggy", "food")
        assertEquals("food", store.payeeRules()["swiggy"])

        val cashId = store.addCash(9000L, 120.0, "Chai", "Evening")
        assertTrue(cashId.startsWith("cash:"))
        assertEquals(1, store.cash().size)
        store.deleteCash(cashId)
        assertTrue(store.cash().isEmpty())

        val day = LocalDate.of(2026, 12, 9)
        store.markReviewed(day)
        assertTrue(day in store.reviewedDays())

        val bill = Commitment("airtel", "Airtel Fiber", 999.0, CommitmentKind.BILL)
        store.upsertCommitment(bill)
        assertEquals(listOf(bill), store.commitments())
        store.removeCommitment("airtel")
        assertTrue(store.commitments().isEmpty())

        val pattern = IgnorePattern("HDFCBANK.BANK.IN|autopay #", "hdfcbank.bank.in", "AutoPay 123", 1000L)
        assertTrue(store.addIgnorePattern(pattern))
        assertFalse(store.addIgnorePattern(pattern))
        assertEquals(1, store.ignorePatterns().size)
        store.removeIgnorePattern(pattern.fingerprint)
        assertTrue(store.ignorePatterns().isEmpty())
    }

    private fun sampleEmail(
        id: String,
        accountId: String,
        time: Long,
        body: String = "Rs. 450.00 debited from A/c XX1234 at Swiggy",
    ) = NormalizedEmail(
        id = id,
        accountId = accountId,
        timeMillis = time,
        fromRaw = "HDFC Bank <alerts@hdfcbank.bank.in>",
        fromAddress = "alerts@hdfcbank.bank.in",
        fromDomain = "hdfcbank.bank.in",
        subject = "UPI Transaction Alert",
        cleanBody = body,
        snippet = body.take(120),
    )
}
