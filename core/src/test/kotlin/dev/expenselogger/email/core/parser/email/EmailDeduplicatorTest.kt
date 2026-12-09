package dev.expenselogger.email.core.parser.email

import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.parser.*
import org.junit.Assert.*
import org.junit.Test

class EmailDeduplicatorTest {
    private fun row(id: String, bank: Boolean = true, time: Long = 1_000_000L, ref: String? = null, amount: Double = 245.5, outflow: Boolean = true, text: String = id): ParsedEmail {
        val from = if (bank) "alerts@hdfcbank.bank.in" else "alerts@phonepe.com"
        val email = NormalizedEmail(id, "synthetic", time, from, from, from.substringAfter('@'), "Transaction alert", text, "")
        return ParsedEmail(email, ParseResult.Transaction(if (outflow) TxnKind.DEBIT else TxnKind.CREDIT, amount, outflow, "9001", null, null, null, ref, false))
    }
    private fun live(rows: List<ParsedEmail>) = rows.filter { it.result is ParseResult.Transaction }.map { it.email.id }.toSet()

    @Test fun `reference beats arrival order even beyond five minutes`() {
        val bank = row("bank", time = 9_000_000L, ref = "SYNTHUTR000001")
        val app = row("app", false, ref = "synthutr000001")
        listOf(listOf(app, bank), listOf(bank, app)).forEach { input ->
            val result = EmailDeduplicator.deduplicate(input)
            assertEquals(setOf("bank"), live(result))
            assertEquals(input.map { it.email.id }, result.map { it.email.id })
            assertEquals("bank", result.first { it.email.id == "app" }.duplicateOf)
        }
    }

    @Test fun `cross tier window is inclusive and symmetric`() {
        listOf(-300_000L, 0L, 300_000L).forEach { delta ->
            assertEquals(setOf("bank"), live(EmailDeduplicator.deduplicate(listOf(row("app", false, time = 1_000_000L + delta), row("bank")))))
        }
        listOf(-300_001L, 300_001L).forEach { delta ->
            assertEquals(setOf("bank", "app"), live(EmailDeduplicator.deduplicate(listOf(row("bank"), row("app", false, time = 1_000_000L + delta)))))
        }
    }

    @Test fun `different amounts directions references and same tier purchases survive`() {
        listOf(row("app", false, amount = 245.51), row("app", false, outflow = false)).forEach {
            assertEquals(2, live(EmailDeduplicator.deduplicate(listOf(row("bank"), it))).size)
        }
        assertEquals(2, live(EmailDeduplicator.deduplicate(listOf(row("bank", ref = "900000000001"), row("app", false, ref = "900000000002")))).size)
        assertEquals(2, live(EmailDeduplicator.deduplicate(listOf(row("bank1"), row("bank2")))).size)
        assertEquals(2, live(EmailDeduplicator.deduplicate(listOf(row("app1", false), row("app2", false)))).size)
        assertEquals(2, live(EmailDeduplicator.deduplicate(listOf(row("bank", ref = "900000000001"), row("app", false, ref = "900000000001", outflow = false)))).size)
    }

    @Test fun `one bank cannot swallow two different app purchases`() {
        val rows = EmailDeduplicator.deduplicate(listOf(row("app2", false, time = 1_002_000), row("bank"), row("app1", false)))
        assertEquals(setOf("bank", "app2"), live(rows))
        val exact = EmailDeduplicator.deduplicate(listOf(row("bank", ref = "900000000001"), row("app1", false, ref = "900000000001"), row("app2", false)))
        assertEquals(setOf("bank", "app2"), live(exact))
    }

    @Test fun `two banks and two apps pair once each`() {
        val rows = listOf(row("app1", false), row("app2", false, time = 1_100_000), row("bank1"), row("bank2", time = 1_100_000))
        assertEquals(setOf("bank1", "bank2"), live(EmailDeduplicator.deduplicate(rows)))
    }

    @Test fun `stable and RFC identities win before amount matching`() {
        assertEquals(1, live(EmailDeduplicator.deduplicate(listOf(row("same"), row("same", amount = 500.0)))).size)
        val rows = listOf(row("app", false).copy(messageIdHeader = " <synthetic@example.invalid> "), row("bank", amount = 500.0).copy(messageIdHeader = "<synthetic@example.invalid>"))
        assertEquals(setOf("bank"), live(EmailDeduplicator.deduplicate(rows)))
        assertEquals(2, live(EmailDeduplicator.deduplicate(listOf(row("a").copy(messageIdHeader = ""), row("b").copy(messageIdHeader = "")))).size)
    }

    @Test fun `normalized redelivery text uses three minute window`() {
        val a = row("a", text = "INR 245.50 debited")
        val b = row("b", text = " inr  245.50\nDEBITED ", time = a.email.timeMillis + 180_000)
        assertEquals(1, live(EmailDeduplicator.deduplicate(listOf(b, a))).size)
        assertEquals(2, live(EmailDeduplicator.deduplicate(listOf(a, b.copy(email = b.email.copy(timeMillis = a.email.timeMillis + 180_001))))).size)
    }

    @Test fun `bank merchant enrichment uses matched app without overwriting a bank label`() {
        val bank = row("bank", ref = "SYNTH000001")
        val app = row("app", false, ref = "SYNTH000001")
        val labelledApp = app.copy(result = (app.result as ParseResult.Transaction).copy(counterparty = "Synthetic Cafe"))
        listOf(null, "synthetic@upi", "Bank Merchant").forEach { party ->
            val labelledBank = bank.copy(result = (bank.result as ParseResult.Transaction).copy(counterparty = party))
            val result = EmailDeduplicator.deduplicate(listOf(labelledApp, labelledBank))
            assertEquals("bank", result[0].duplicateOf)
            assertEquals(if (party == "Bank Merchant") party else "Synthetic Cafe",
                (result[1].result as ParseResult.Transaction).counterparty)
            assertEquals(result, EmailDeduplicator.deduplicate(result))
        }
    }

    @Test fun `ignored messages never suppress transactions and dedupe is idempotent`() {
        val ignored = row("ignored").copy(result = ParseResult.Ignored(IgnoreReason.STATEMENT))
        val result = EmailDeduplicator.deduplicate(listOf(ignored, row("app", false), row("bank")))
        assertEquals(setOf("bank"), live(result))
        assertEquals(ignored, result.first())
        assertEquals(result, EmailDeduplicator.deduplicate(result))
    }
}
