package dev.expenselogger.email.data

import android.database.sqlite.SQLiteDatabase
import dev.expenselogger.email.core.contracts.EmailAccountConfig
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.insights.Commitment
import dev.expenselogger.email.core.insights.CommitmentKind
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PaymentPayeeTest {
    @Test fun emailNameSurvivesOfflineReparseAndIsPurgedWithItsAccount() {
        val ctx = RuntimeEnvironment.getApplication()
        LedgerStore(ctx, dbName = null).use { store ->
            val now = System.currentTimeMillis()
            val email = NormalizedEmail("gmail:synthetic:1", "synthetic", now,
                "HDFC Bank <alerts@hdfcbank.bank.in>", "alerts@hdfcbank.bank.in", "hdfcbank.bank.in",
                "Transaction alert", "Rs.500.00 debited from your card (ending 8246)", "Transaction alert")
            store.saveEmailAccount(EmailAccountConfig("synthetic", "Test", username = "user@example.com"))
            store.upsertCachedEmails(listOf(email))
            fun load() = LedgerRepository.reparse(ctx, nowMillis = now, store = store, prefs = Prefs(ctx))
            assertNull(load().payments.single().payee)
            store.setPaymentPayee(email.id, "Internet bill")
            store.upsertCommitment(Commitment("INTERNET BILL", "Internet bill", 500.0, CommitmentKind.BILL))
            val payment = load().payments.single()
            assertEquals(email.id, payment.id)
            assertEquals("Internet bill", payment.payee)
            assertTrue(payment.isBill)
            assertEquals(email.cleanBody, store.cachedEmails().single().cleanBody)
            store.deleteEmailAccount("synthetic")
            assertTrue(store.paymentPayees().isEmpty())
            assertTrue(store.cachedEmails().isEmpty())
        }
    }

    @Test fun namingAnUnknownPaymentEnablesPersistedBillGrouping() {
        val ctx = RuntimeEnvironment.getApplication()
        LedgerStore(ctx, dbName = null).use { store ->
            val id = store.addCash(System.currentTimeMillis(), 500.0, null, null)
            store.setPaymentPayee(id, "  Internet   bill  ")
            store.upsertCommitment(Commitment("INTERNET BILL", "Internet bill", 500.0, CommitmentKind.BILL))
            fun load() = LedgerRepository.reparse(ctx, store = store, prefs = Prefs(ctx))
            val payment = load().payments.single()
            assertEquals(id, payment.id)
            assertEquals("Internet bill", payment.payee)
            assertTrue(payment.isBill)
            assertTrue(load().payments.single().isBill)
            val second = store.addCash(System.currentTimeMillis(), 500.0, null, null)
            assertFalse(load().payments.first { it.id == second }.isBill)
            store.setPaymentPayee(second, "Internet bill")
            assertTrue(load().payments.all { it.isBill })
            store.deleteCash(id)
            assertFalse(id in store.paymentPayees())
        }
    }

    @Test fun upgradingFromVersionOnePreservesExistingData() {
        val ctx = RuntimeEnvironment.getApplication()
        val file = ctx.getDatabasePath("payment-payee-migration-test.db")
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE cash(id INTEGER PRIMARY KEY, time INTEGER, amount REAL, payee TEXT, note TEXT)")
            db.execSQL("INSERT INTO cash VALUES(1, 1000, 500, NULL, 'Synthetic note')")
            db.version = 1
        }
        LedgerStore(ctx, "payment-payee-migration-test.db").use { store ->
            store.setPaymentPayee("cash:1", "Internet bill")
            assertEquals("Internet bill", store.paymentPayees()["cash:1"])
            assertEquals("Synthetic note", store.cash().single().note)
            assertEquals(2, store.readableDatabase.version)
        }
        ctx.deleteDatabase("payment-payee-migration-test.db")
    }
}
