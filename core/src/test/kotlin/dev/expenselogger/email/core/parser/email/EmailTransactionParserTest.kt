package dev.expenselogger.email.core.parser.email

import dev.expenselogger.email.core.contracts.EmailEnvelope
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.contracts.RawEmail
import dev.expenselogger.email.core.email.norm.EmailNormalizer
import dev.expenselogger.email.core.parser.*
import org.junit.Assert.*
import org.junit.Test

class EmailTransactionParserTest {
    private fun email(body: String = "", subject: String = "Transaction alert", from: String = "alerts@hdfcbank.bank.in"): NormalizedEmail =
        NormalizedEmail("gmail:synthetic:1", "synthetic", 1_000L, from, from, from.substringAfter('@'), subject, body, "")

    private fun resource(name: String) = javaClass.getResource("/fixtures/email/$name")!!.readText()
    private fun parse(body: String, subject: String = "Transaction alert", config: ParserConfig = ParserConfig()) =
        EmailTransactionParser.parse(email(body, subject), config)
    private fun ignored(reason: IgnoreReason, result: ParseResult) = assertEquals(ParseResult.Ignored(reason), result)

    @Test fun `all provider tables survive HTML normalization with exact fields`() {
        val providers = listOf(
            Triple("hdfc", "alerts@hdfcbank.bank.in", "SYNTHHDFC000001"),
            Triple("icici", "alerts@customer.icici.bank.in", "900000000002"),
            Triple("sbi", "alerts@alerts.sbi.bank.in", "900000000003"),
            Triple("sbicard", "alerts@sbicard.com", "SYNTHSBI000004"),
            Triple("amazonpay", "alerts@amazonpay.in", "900000000005"),
            Triple("paytm", "alerts@info.paytm.com", "900000000006"),
            Triple("cred", "alerts@cred.club", "900000000007"),
            Triple("phonepe", "alerts@phonepe.com", "900000000008"),
            Triple("googlepay", "googlepay-noreply@google.com", "900000000009"),
        )
        providers.forEachIndexed { index, (provider, from, reference) ->
            val envelope = EmailEnvelope("fixture:$provider", "synthetic", index.toLong(), timeMillis = 1000, fromRaw = from, subject = "Payment successful")
            val normalized = EmailNormalizer.normalize(RawEmail(envelope, htmlBody = resource("$provider.html")))
            val result = EmailTransactionParser.parse(normalized, includeUpiApps = true)
            assertTrue("$provider: $result", result is ParseResult.Transaction)
            val t = result as ParseResult.Transaction
            assertEquals(TxnKind.DEBIT, t.kind)
            assertEquals(245.50, t.amount, 0.0)
            assertEquals("Example Grocer", t.counterparty)
            assertEquals(reference, t.reference)
            assertTrue(t.outflow)
            if (index < 4) assertEquals("900${index + 1}", t.account)
            when (provider) {
                "hdfc" -> assertEquals(8754.50, t.balance!!, 0.0)
                "icici" -> assertEquals(12754.50, t.balance!!, 0.0)
                "sbi" -> assertEquals(5754.50, t.balance!!, 0.0)
                "sbicard" -> assertEquals(49754.50, t.availableLimit!!, 0.0)
            }
        }
    }

    @Test fun `subject and body contribute direction and amount in either order`() {
        assertEquals(245.5, (parse("INR 245.50 at Example Grocer", "Your account was debited") as ParseResult.Transaction).amount, 0.0)
        assertEquals(245.5, (parse("Debited from account XX9001", "INR 245.50 transaction") as ParseResult.Transaction).amount, 0.0)
        assertTrue(parse("", "INR 245.50 debited from account XX9001") is ParseResult.Transaction)
        assertTrue(parse("INR 245.50 spent at Example Grocer", "") is ParseResult.Transaction)
    }

    @Test fun `statement guard rejects balances and future debit language including PDFs`() {
        listOf(resource("statement.txt"), "Total Amount Due INR 500", "Minimum Amount Due INR 100", "Your e-statement is ready INR 500").forEach {
            ignored(IgnoreReason.STATEMENT, EmailTransactionParser.parse(email(it).copy(hasPdfAttachment = true)))
        }
        ignored(IgnoreReason.STATEMENT, parse("INR 500 not debited", "Monthly card statement"))
        assertTrue(parse("INR 245.50 debited from account XX9001. Total Amount Due INR 800") is ParseResult.Transaction)
    }

    @Test fun `failed requests OTP and pending tables cannot become spending`() {
        ignored(IgnoreReason.FAILED, parse("Amount : INR 245.50\nTransaction Type : Debit\nStatus : Failed"))
        ignored(IgnoreReason.REMINDER_OR_REQUEST, parse("Amount : INR 245.50\nTransaction Type : Debit\nStatus : Pending"))
        ignored(IgnoreReason.REMINDER_OR_REQUEST, parse("INR 245.50 will be debited tomorrow"))
        ignored(IgnoreReason.OTP, parse("OTP 000000 for INR 245.50"))
        ignored(IgnoreReason.NO_DIRECTION, parse("Amount : INR 245.50\nTransaction Type : Debit"))
    }

    @Test fun `sender routing is strict and UPI is opt in`() {
        listOf("alerts@hdfc.bank.in", "alerts@custcomm.icici.bank.in", "alerts@icici.bank.in", "alerts@alerts.sbi.co.in", "alerts@sbi.co.in", "alerts@hdfcbank.net", "alerts@icicibank.com").forEach {
            assertTrue(EmailTransactionParser.parse(email("INR 50 debited", from = it)) is ParseResult.Transaction)
        }
        listOf("someone@google.com", "alerts@hdfcbank.bank.in.evil.test", "alerts@amazon.in").forEach {
            assertTrue(EmailTransactionParser.parse(email("INR 50 debited", from = it)) is ParseResult.Ignored)
        }
        ignored(IgnoreReason.BULK_OR_PROMO, EmailTransactionParser.parse(email("INR 50 debited", from = "alerts@mailers.hdfcbank.bank.in")))
        ignored(IgnoreReason.BULK_OR_PROMO, EmailTransactionParser.parse(email("INR 50 debited").copy(hasListUnsubscribe = true)))
        ignored(IgnoreReason.NOT_BANK_SENDER, EmailTransactionParser.parse(email("INR 50 paid", from = "alerts@phonepe.com")))
        ignored(IgnoreReason.INVESTMENT_CONFIRMATION, EmailTransactionParser.parse(email("Units allotted INR 50", from = "alerts@kfintech.com")))
        ignored(IgnoreReason.NOT_BANK_SENDER, parse("INR 50 debited", config = ParserConfig(allowedDomains = setOf("icici.bank.in"))))
    }

    @Test fun `account rules and payee classification still use shared parser semantics`() {
        val body = "Amount : INR 245.50\nAccount Number : XX9001\nPayee : Example Grocer\nStatus : Successful\nTransaction Type : Debit"
        ignored(IgnoreReason.NOT_MY_ACCOUNT, parse(body, config = ParserConfig(myAccounts = setOf("9999"))))
        assertEquals(TxnKind.SELF_TRANSFER, (parse(body, config = ParserConfig(selfPayees = setOf("Example Grocer"))) as ParseResult.Transaction).kind)
        assertEquals(TxnKind.INVESTMENT, (parse(body, config = ParserConfig(savingPayees = setOf("Example Grocer"))) as ParseResult.Transaction).kind)
        assertEquals(TxnKind.REFUND, (parse("INR 245.50 refunded to account XX9001") as ParseResult.Transaction).kind)
        assertEquals(TxnKind.CARD_BILL_PAYMENT, (parse("INR 245.50 debited towards your credit card bill") as ParseResult.Transaction).kind)
    }
}
