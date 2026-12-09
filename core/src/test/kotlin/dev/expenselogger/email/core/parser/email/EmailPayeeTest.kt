package dev.expenselogger.email.core.parser.email

import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.parser.*
import org.junit.Assert.*
import org.junit.Test

class EmailPayeeTest {
    private fun parse(body: String, config: ParserConfig = ParserConfig()): ParseResult.Transaction {
        val email = NormalizedEmail("gmail:synthetic:1", "synthetic", 1000,
            "alerts@hdfcbank.bank.in", "alerts@hdfcbank.bank.in", "hdfcbank.bank.in", "Transaction alert", body, "")
        return EmailTransactionParser.parse(email, config) as ParseResult.Transaction
    }

    @Test fun footerAndGreetingCannotNameAPayee() {
        val body = "Dear SAMPLE CUSTOMER,\nINR 500 debited from account XX9001.\n" +
            "Write to Customer Service for help.\nContact us at Sample Help Centre."
        assertNull(parse(body).counterparty)
        assertNull(parse("INR 500 debited from account XX9001. If you need help write to Sample Help Centre.").counterparty)
        assertNull(parse("INR 500 debited from account XX9001. We are here to support you at every step.").counterparty)
        assertNull(parse("INR 500 debited from account XX9001. Additional information is available at Sample Centre.").counterparty)
        assertEquals(500.0, parse(body).amount, 0.0)
    }

    @Test fun tableNameBeatsUnrelatedAtAndToText() {
        val body = "To Sample Customer\nINR 500 debited from account XX9001.\n" +
            "Merchant Name : Sample Grocery : Reference Number : 900000000001\nContact us at Sample Help Centre."
        assertEquals("Sample Grocery", parse(body).counterparty)
    }

    @Test fun labelsOnSeparateLinesPreserveFullNamesAndDots() {
        assertEquals("SAMPLE CO. LTD", parse("INR 500 debited from account XX9001.\nPayee Name\nSAMPLE CO. LTD").counterparty)
        assertEquals("Sample Grocery", parse("INR 500 debited from account XX9001.\nBeneficiary Name: Sample Grocery").counterparty)
    }

    @Test fun transactionPhraseIsBoundedByDateAndInstructions() {
        assertEquals("Sample Grocery", parse("INR 500 spent on card XX9001 at Sample Grocery on 09-Dec-2026. Contact us at Sample Help Centre.").counterparty)
        assertEquals("sample.shop@okbank", parse("INR 500 paid to VPA sample.shop@okbank via UPI.").counterparty)
        assertEquals("Sample Grocery", parse("INR 500 debited to account XX9001 at Sample Grocery on 09-Dec-2026.").counterparty)
    }

    @Test fun creditsUseSenderAndDoNotNameOwnAccount() {
        assertEquals("Sample Person", parse("INR 500 credited to account XX9001 from Sample Person on 09-Dec-2026.").counterparty)
        assertNull(parse("INR 500 credited to account XX9001.\nThank you for banking with Sample Bank.").counterparty)
    }

    @Test fun unresolvedPayeeDoesNotTriggerWrongRememberedRule() {
        val config = ParserConfig(selfPayees = setOf("sample help centre"), savingPayees = setOf("sample support"))
        val payment = parse("INR 500 debited from account XX9001.\nContact us at Sample Help Centre.", config)
        assertEquals(TxnKind.DEBIT, payment.kind)
        assertNull(payment.counterparty)
    }

    @Test fun explicitFullNameDrivesSelfAndSavingRules() {
        val body = "INR 500 debited from account XX9001.\nPayee Name : SAMPLE CO. LTD"
        assertEquals(TxnKind.SELF_TRANSFER, parse(body, ParserConfig(selfPayees = setOf("sample co. ltd"))).kind)
        assertEquals(TxnKind.INVESTMENT, parse(body, ParserConfig(savingPayees = setOf("sample co. ltd"))).kind)
        assertEquals("SAMPLE FUND", parse("INR 500 debited from account XX9001 at SAMPLE FUND. SIP mutual fund.").counterparty)
    }

    @Test fun hdfcRupayPaidToLineBeatsEveryStepInSupportFooter() {
        // Recreated layout only: synthetic amount, digits, handle, date and reference.
        val body = """
            Dear Customer,
            Greetings from HDFC Bank!
            Transaction Details
            Rs.125.00 has been debited from your RuPay Credit Card (ending 9001)
            Paid to *******sample@ybl
            Date: 01-01-26
            UPI Transaction Reference Number: 900000000001
            Important Note
            If you made this transaction, no action is needed.
            If you did not make this transaction, please act immediately.
            We are here to support you at every step.
            What You Can Do
            Contact us at support@example.test.
            Thank you for banking with HDFC Bank.
        """.trimIndent()
        val transaction = parse(body)
        assertEquals(125.0, transaction.amount, 0.0)
        assertEquals("*******sample@ybl", transaction.counterparty)
        assertEquals(TxnKind.DEBIT, transaction.kind)
        assertEquals("9001", transaction.account)
    }
}
