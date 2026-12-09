package dev.expenselogger.email.data

import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.parser.IgnoreReason
import dev.expenselogger.email.core.parser.MarkReason
import dev.expenselogger.email.core.parser.ParseResult
import dev.expenselogger.email.core.parser.ParserConfig
import dev.expenselogger.email.core.parser.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailPipelineTest {

    private val defaultInputs = EmailPipeline.Inputs(
        config = ParserConfig(
            allowedDomains = Prefs.DEFAULT_BANK_DOMAINS + Prefs.DEFAULT_UPI_DOMAINS,
            myAccounts = setOf("1234", "5678"),
        ),
        allowedAddresses = Prefs.DEFAULT_UPI_ADDRESSES,
    )

    @Test
    fun promoSubdomainsAndMerchantReceiptsAreAutoDropped() {
        val emails = listOf(
            email(
                id = "m1",
                from = "HDFC Offers <no-reply@mailers.hdfcbank.bank.in>",
                subject = "Instant Loan Rs. 50,000",
                body = "Rs. 50,000 debited? No, pre-approved offer for you!",
            ),
            email(
                id = "m2",
                from = "SBI Card Offers <offers@offers.sbicard.com>",
                subject = "Cashback Rs. 500",
                body = "Spend Rs. 5000 and get Rs. 500 cashback",
            ),
            email(
                id = "m3",
                from = "Amazon <auto-confirm@amazon.in>",
                subject = "Your order of Rs. 999",
                body = "Paid Rs. 999 for headphones",
            ),
        )
        val rows = EmailPipeline.process(emails, defaultInputs)
        assertTrue(rows.all { (it.result as? ParseResult.Ignored)?.reason == IgnoreReason.BULK_OR_PROMO })
    }

    @Test
    fun googlePayIsAddressScopedNotBlanketGoogleDomain() {
        val gpay = email(
            id = "g1",
            from = "Google Pay <googlepay-noreply@google.com>",
            subject = "You paid Rs. 250",
            body = "Rs. 250 paid to Cafe Coffee Day via UPI from A/c XX1234",
        )
        val googleSecurity = email(
            id = "g2",
            from = "Google <no-reply@accounts.google.com>",
            subject = "Security alert",
            body = "Rs. 250 debited from A/c XX1234",
        )
        val rows = EmailPipeline.process(listOf(gpay, googleSecurity), defaultInputs)
        assertTrue(rows[0].result is ParseResult.Transaction)
        assertEquals(ParseResult.Ignored(IgnoreReason.NOT_BANK_SENDER), rows[1].result)
    }

    @Test
    fun statementGuardIgnoresMonthlyCreditCardStatement() {
        val stmt = email(
            id = "s1",
            from = "SBI Card <statements@sbicard.com>",
            subject = "Your SBI Card e-statement for November",
            body = "Total Amount Due: Rs. 14,500.00. Minimum Amount Due: Rs. 725.00. Statement for the period 01 Nov to 30 Nov.",
        )
        val rows = EmailPipeline.process(listOf(stmt), defaultInputs)
        assertEquals(ParseResult.Ignored(IgnoreReason.STATEMENT), rows[0].result)
    }

    @Test
    fun tier1BankWinsOverTier2UpiWithin5MinAndEnrichesPayee() {
        val t0 = 1_700_000_000_000L
        val bank = email(
            id = "bank-1",
            from = "HDFC Bank <alerts@hdfcbank.bank.in>",
            subject = "UPI transaction alert",
            body = "Rs. 320.00 debited from A/c XX1234 to vpa swiggy123@okaxis on 09-12-26",
            time = t0,
        )
        val upi = email(
            id = "upi-1",
            from = "Paytm <no-reply@info.paytm.com>",
            subject = "Payment of Rs. 320.00 successful",
            body = "Rs. 320.00 paid to Swiggy Instamart from A/c XX1234",
            time = t0 + 90_000L, // 90 seconds later
        )

        val rows = EmailPipeline.process(listOf(bank, upi), defaultInputs)
        val bankRes = rows[0].result as ParseResult.Transaction
        assertEquals(TxnKind.DEBIT, bankRes.kind)
        assertEquals(320.0, bankRes.amount, 0.001)
        assertEquals("Swiggy Instamart", bankRes.counterparty)
        assertEquals(ParseResult.Ignored(IgnoreReason.DUPLICATE), rows[1].result)
    }

    @Test
    fun userKeepMarkOverridesCrossTierDuplicateAndMarksWork() {
        val t0 = 1_700_000_000_000L
        val bank = email(
            id = "bank-1",
            from = "HDFC Bank <alerts@hdfcbank.bank.in>",
            subject = "Alert",
            body = "Rs. 100.00 debited from A/c XX1234 at Metro",
            time = t0,
        )
        val upi = email(
            id = "upi-1",
            from = "Paytm <no-reply@info.paytm.com>",
            subject = "Alert",
            body = "Rs. 100.00 paid to Metro from A/c XX1234",
            time = t0 + 30_000L,
        )
        val inputs = defaultInputs.copy(marks = mapOf("upi-1" to MarkReason.KEEP))
        val rows = EmailPipeline.process(listOf(bank, upi), inputs)
        assertTrue(rows[0].result is ParseResult.Transaction)
        assertTrue(rows[1].result is ParseResult.Transaction)
    }

    @Test
    fun flattenedTableUsesCoreAmountExtractionAndOfflineReparseIsStable() {
        val alert = email(
            id = "table-bank", from = "alerts@hdfcbank.bank.in", subject = "Transaction alert",
            body = """Available balance: INR 90000.00
                |Transaction amount: INR 245.50
                |Transaction type: Debit
                |Transaction status: Successful
                |Account number: XX1234
                |Merchant name: Synthetic Cafe
                |UTR: SYNTHUTR000001""".trimMargin(),
        )
        val rows = EmailPipeline.process(listOf(alert), defaultInputs)
        val transaction = rows.single().result as ParseResult.Transaction
        assertEquals(245.5, transaction.amount, 0.001)
        assertEquals("Synthetic Cafe", transaction.counterparty)
        assertEquals("SYNTHUTR000001", transaction.reference)
        assertEquals(rows, EmailPipeline.process(rows.map { it.email }, defaultInputs))
    }

    @Test
    fun statementsWithFutureDebitsAndInvestmentConfirmationsStayIgnored() {
        val statement = email(
            "statement", "statements@sbicard.com", "Monthly statement",
            "Total Amount Due: Rs. 500. Your account will be debited Rs. 500.",
        )
        val investment = email(
            "investment", "alerts@groww.in", "Units allotted", "Rs. 500 paid for mutual fund units",
        )
        val rows = EmailPipeline.process(listOf(statement, investment), defaultInputs.copy(
            config = defaultInputs.config.copy(allowedDomains = defaultInputs.config.allowedDomains + "groww.in"),
        ))
        assertEquals(ParseResult.Ignored(IgnoreReason.STATEMENT), rows[0].result)
        assertEquals(ParseResult.Ignored(IgnoreReason.INVESTMENT_CONFIRMATION), rows[1].result)
    }

    private fun email(
        id: String,
        from: String,
        subject: String,
        body: String,
        time: Long = 1_700_000_000_000L,
    ): NormalizedEmail {
        val addr = EmailNormalizationBridge.extractAddress(from)
        val dom = EmailNormalizationBridge.extractDomain(addr)
        return NormalizedEmail(
            id = id,
            accountId = "acct-1",
            timeMillis = time,
            fromRaw = from,
            fromAddress = addr,
            fromDomain = dom,
            subject = subject,
            cleanBody = body,
            snippet = body.take(120),
        )
    }
}
