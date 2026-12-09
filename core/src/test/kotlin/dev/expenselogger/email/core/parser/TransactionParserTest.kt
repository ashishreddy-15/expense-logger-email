package dev.expenselogger.email.core.parser

import dev.expenselogger.email.core.contracts.EmailSenderTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The messages below are SYNTHETIC: written to resemble common Indian bank alert formats,
 * not copied from real messages. Replace or extend them with (anonymised) samples from
 * your own inbox; that is the real accuracy test.
 */
class TransactionParserTest {

    private val cfg = ParserConfig()

    private fun txn(body: String, config: ParserConfig = cfg): ParseResult.Transaction {
        val r = TransactionParser.parseContent(body, config)
        assertTrue("Expected a transaction but got $r for: $body", r is ParseResult.Transaction)
        return r as ParseResult.Transaction
    }

    private fun ignored(body: String, config: ParserConfig = cfg): IgnoreReason {
        val r = TransactionParser.parseContent(body, config)
        assertTrue("Expected ignored but got $r for: $body", r is ParseResult.Ignored)
        return (r as ParseResult.Ignored).reason
    }

    // ---------- Debits ----------

    @Test fun upiSentStyle() {
        val t = txn(
            "Sent Rs.250.00\nFrom HDFC Bank A/C *1234\nTo SHARMA TEA STALL\nOn 01/12/26\nRef 634512987654\nNot You?\nCall 18002586161/SMS BLOCK UPI to 7308080808",
        )
        assertEquals(TxnKind.DEBIT, t.kind)
        assertEquals(250.0, t.amount, 0.001)
        assertEquals("1234", t.account)
        assertEquals("SHARMA TEA STALL", t.counterparty)
        assertEquals("634512987654", t.reference)
        assertTrue(t.outflow)
    }

    @Test fun debitedByWithoutCurrencySymbol() {
        val t = txn(
            "Dear UPI user A/C X5678 debited by 120.0 on date 01Dec26 trf to SWIGGY Refno 634500011122. If not u? call 1800111109. -SBI",
        )
        assertEquals(TxnKind.DEBIT, t.kind)
        assertEquals(120.0, t.amount, 0.001)
        assertEquals("5678", t.account)
        assertEquals("SWIGGY", t.counterparty)
    }

    @Test fun debitThenCreditedToMerchant() {
        val t = txn(
            "ICICI Bank Acct XX321 debited for Rs 499.00 on 01-Dec-26; ZOMATO LTD credited. UPI:634599988877. Call 18002662 for dispute. SMS BLOCK 321 to 9215676766.",
        )
        assertEquals(TxnKind.DEBIT, t.kind)
        assertEquals(499.0, t.amount, 0.001)
        assertEquals("321", t.account)
        assertEquals("ZOMATO LTD", t.counterparty)
    }

    @Test fun cardSpendWithAvailableLimit() {
        val t = txn(
            "Spent Rs.1,299.00 On HDFC Bank Card 9876 At AMAZON PAY INDIA On 2026-12-01:10:15:22. Avl Lmt Rs.45,201.00. Not You? Call 18002586161",
        )
        assertEquals(TxnKind.DEBIT, t.kind)
        assertEquals(1299.0, t.amount, 0.001)
        assertEquals("9876", t.account)
        assertEquals("AMAZON PAY INDIA", t.counterparty)
        assertEquals(45201.0, t.availableLimit!!, 0.001)
    }

    @Test fun atmWithdrawalWithBalance() {
        val t = txn(
            "INR 2,000.00 withdrawn from A/c no. XX4455 at ATM AXIS KORAMANGALA on 01-12-2026 18:02. Avl Bal INR 12,345.67",
        )
        assertEquals(TxnKind.DEBIT, t.kind)
        assertEquals(2000.0, t.amount, 0.001)
        assertEquals("4455", t.account)
        assertEquals(12345.67, t.balance!!, 0.001)
    }

    @Test fun balanceIsNotMistakenForAmount() {
        val t = txn(
            "Avl Bal Rs 8,000.00 in A/c XX7788 after Rs 150.00 debited on 01-12-26 to VPA chai@ybl",
        )
        assertEquals(150.0, t.amount, 0.001)
        assertEquals(8000.0, t.balance!!, 0.001)
    }

    @Test fun utrReferenceIsExtracted() {
        val t = txn(
            "INR 1,500.00 debited from A/c XX1234 on 01-12-26 to MERCHANT ONE. UTR: 634500112233",
        )
        assertEquals("634500112233", t.reference)
    }

    // ---------- Credits, refunds, non-spending ----------

    @Test fun credit() {
        val t = txn(
            "Dear Customer, Acct XX321 is credited with Rs 5,000.00 on 01-Dec-26 from RAHUL K. UPI:634511122233-ICICI Bank.",
        )
        assertEquals(TxnKind.CREDIT, t.kind)
        assertEquals(5000.0, t.amount, 0.001)
        assertEquals("RAHUL K", t.counterparty)
    }

    @Test fun refund() {
        val t = txn(
            "Rs.499.00 refunded to your HDFC Bank A/c XX1234 by ZOMATO on 02-12-26. Ref 634599988877",
        )
        assertEquals(TxnKind.REFUND, t.kind)
        assertTrue(!t.outflow)
    }

    @Test fun reversalOfFailedTxnCountsAsRefund() {
        val t = txn(
            "Your failed UPI txn of Rs 300.00 has been reversed and credited to A/c X5678 on 01Dec26. -SBI",
        )
        assertEquals(TxnKind.REFUND, t.kind)
    }

    @Test fun cardBillPaymentReceived() {
        val t = txn(
            "Payment of Rs 15,000.00 received towards your HDFC Bank Credit Card ending 9876 on 01-12-26. Thank you.",
        )
        assertEquals(TxnKind.CARD_BILL_PAYMENT, t.kind)
    }

    @Test fun cardBillPaidFromBank() {
        val t = txn(
            "INR 15,000.00 debited from A/c no. XX4455 on 01-12-2026 towards credit card bill payment. Avl Bal INR 3,000.00",
        )
        assertEquals(TxnKind.CARD_BILL_PAYMENT, t.kind)
    }

    @Test fun selfTransfer() {
        val config = ParserConfig(myAccounts = setOf("1234", "4455"))
        val t = txn(
            "Rs.10,000.00 debited from A/c XX1234 on 01-12-26 and credited to A/c XX4455 (IMPS Ref 634500099988).",
            config,
        )
        assertEquals(TxnKind.SELF_TRANSFER, t.kind)
    }

    @Test fun selfTransferByLearnedPayeeName() {
        // Only the sending side names the transfer, and it names a person (you), not an account.
        val body = "Sent Rs.5,000.00\nFrom HDFC Bank A/C *1234\nTo RAVI KUMAR S\nOn 01/12/26\nRef 634512900001"
        assertEquals(TxnKind.DEBIT, txn(body).kind)
        val learned = ParserConfig(selfPayees = setOf(TransactionParser.normalizePayee("Ravi Kumar S")))
        assertEquals(TxnKind.SELF_TRANSFER, txn(body, learned).kind)
    }

    @Test fun learnedPayeeNeedsExactMatch() {
        val learned = ParserConfig(selfPayees = setOf("ravi kumar s"))
        val t = txn("Sent Rs.300.00 From HDFC Bank A/C *1234 To RAVI KUMAR S STORES On 01/12/26 Ref 634512900002", learned)
        assertEquals(TxnKind.DEBIT, t.kind)
    }

    @Test fun selfTransferByUpiId() {
        val learned = ParserConfig(selfPayees = setOf("ravi.k@oksbi"))
        val t = txn(
            "Dear UPI user A/C X5678 debited by 2000.0 on date 01Dec26 trf to RAVI.K@OKSBI Refno 634500011199. -SBI",
            learned,
        )
        assertEquals(TxnKind.SELF_TRANSFER, t.kind)
    }

    @Test fun selfTransferByKeyword() {
        val t = txn(
            "INR 3,000.00 debited from A/c no. XX4455 on 01-12-2026 via IMPS to SELF. Avl Bal INR 9,000.00",
        )
        assertEquals(TxnKind.SELF_TRANSFER, t.kind)
        assertTrue(t.outflow)
    }

    @Test fun pairedDebitAndCreditAcrossOwnAccounts() {
        val mine = setOf("1234", "5678")
        val d = txn("Sent Rs.5,000.00 From HDFC Bank A/C *1234 To RAVI KUMAR S On 01/12/26 Ref 634512900001")
        val c = txn("Dear SBI UPI User, ur A/c X5678 credited by Rs5000 on 01Dec26 by RAVI KUMAR S (Ref no 634512900001)")
        val spend = txn("Sent Rs.5,000.00 From HDFC Bank A/C *1234 To LANDLORD On 05/12/26 Ref 634512900003")
        val paired = Analysis.pairedSelfTransfers(
            listOf(seen("gmail:acc1:1", 0, d), seen("gmail:acc1:2", 3, c), seen("gmail:acc1:3", 6000, spend)),
            mine,
        )
        assertEquals(setOf("gmail:acc1:1", "gmail:acc1:2"), paired)
        // Without your account list nothing is paired (too easy to pair a spend with an unrelated credit).
        assertTrue(Analysis.pairedSelfTransfers(listOf(seen("gmail:acc1:1", 0, d), seen("gmail:acc1:2", 3, c)), emptySet()).isEmpty())
    }

    @Test fun upiLiteSummaryIsFlagged() {
        val t = txn(
            "UPI Lite: Rs 230.00 debited from your UPI Lite balance for 4 txns on 01Dec26. Lite Bal Rs 270.00 -SBI",
        )
        assertTrue(t.upiLite)
    }

    // ---------- Things that must be ignored ----------

    @Test fun ignoresOtp() {
        assertEquals(
            IgnoreReason.OTP,
            ignored("OTP for txn of Rs 2,499.00 at FLIPKART on card ending 9876 is 482913. Valid for 5 mins. Do not share."),
        )
    }

    @Test fun ignoresFutureDebit() {
        assertEquals(
            IgnoreReason.REMINDER_OR_REQUEST,
            ignored("Rs 649.00 will be debited from A/c XX4455 on 03-12-26 towards NETFLIX mandate. To cancel visit..."),
        )
    }

    @Test fun ignoresAutoPayAlert() {
        // "will be deducted" used to read as a completed debit ("deducted").
        assertEquals(
            IgnoreReason.REMINDER_OR_REQUEST,
            ignored(
                "AutoPay Alert!\nYour HDFC Bank Credit Card 1111 bill\nTotal Amt: Rs.3044\nwill be deducted from your A/C 2222 on 05/DEC/2026. Ignore if paid",
            ),
        )
    }

    @Test fun ignoresOtherFutureWording() {
        listOf(
            "Rs 1,200.00 will be auto-debited from A/c XX4455 on 10-12-26 for your SIP.",
            "Standing instruction of Rs 5,000 scheduled for 07-12-26 from A/c XX4455.",
            "EMI of INR 4,500 is to be deducted from A/c XX4455 on 05-12-26.",
        ).forEach { assertEquals(it, IgnoreReason.REMINDER_OR_REQUEST, ignored(it)) }
    }

    @Test fun executedStandingInstructionStillCounts() {
        val t = txn("Standing instruction executed: Rs 5,000.00 debited from A/c XX4455 on 07-12-26 to RENT ACCOUNT.")
        assertEquals(TxnKind.DEBIT, t.kind)
        assertEquals(5000.0, t.amount, 0.001)
    }

    @Test fun cardBillWithCardNumberBetween() {
        val t = txn(
            "Rs.3044.00 debited from A/c XX2222 on 05-12-26 for HDFC Bank Credit Card XX1111 bill payment. Avl Bal Rs 12,000.00",
        )
        assertEquals(TxnKind.CARD_BILL_PAYMENT, t.kind)
    }

    @Test fun ignoresCardDue() {
        assertEquals(
            IgnoreReason.REMINDER_OR_REQUEST,
            ignored("Total Amt Due Rs 18,250.00, Min Amt Due Rs 920.00 for Card 9876 is due on 15-12-26."),
        )
    }

    @Test fun ignoresCollectRequest() {
        assertEquals(
            IgnoreReason.REMINDER_OR_REQUEST,
            ignored("RAVI has requested money Rs 1,000 from you on UPI. Ignore if not known."),
        )
    }

    @Test fun ignoresFailed() {
        assertEquals(
            IgnoreReason.FAILED,
            ignored("Txn of Rs 899.00 on ICICI Card XX111 at MYNTRA declined due to insufficient limit."),
        )
    }

    @Test fun ignoresMarketingFromBank() {
        assertEquals(
            IgnoreReason.MARKETING,
            ignored("Exclusive offer! Get 10% cashback up to Rs 500 on your HDFC Bank Credit Card at Myntra."),
        )
    }

    @Test fun ignoresBalanceEnquiry() {
        assertEquals(
            IgnoreReason.NO_DIRECTION,
            ignored("Balance in A/c XX4455 as on 01-12-26 is INR 12,345.67"),
        )
    }

    @Test fun ignoresAccountNotMine() {
        val config = ParserConfig(myAccounts = setOf("1234"))
        assertEquals(
            IgnoreReason.NOT_MY_ACCOUNT,
            ignored("INR 500.00 debited from A/c no. XX4455 on 01-12-2026.", config),
        )
    }

    // ---------- Analysis & Marks ----------

    private fun seen(id: String, minute: Long, t: ParseResult.Transaction) = SeenTxn(id, minute * 60_000, "email", t)

    @Test fun balanceGapDetectsMissedSpend() {
        val a = txn("INR 100.00 debited from A/c XX4455. Avl Bal INR 1,000.00")
        // Between these two alerts, Rs 80 left with no message (e.g. a small UPI payment).
        val b = txn("INR 200.00 debited from A/c XX4455. Avl Bal INR 720.00")
        val gaps = Analysis.balanceGaps(listOf(seen("gmail:a:1", 1, a), seen("gmail:a:2", 60, b)))
        assertEquals(1, gaps.size)
        assertEquals(-80.0, gaps[0].unexplained, 0.001)
    }

    @Test fun balanceGapNoneWhenConsistent() {
        val a = txn("INR 100.00 debited from A/c XX4455. Avl Bal INR 1,000.00")
        val c = txn("INR 50.00 credited to A/c XX4455. Avl Bal INR 1,050.00")
        val b = txn("INR 200.00 debited from A/c XX4455. Avl Bal INR 850.00")
        assertTrue(Analysis.balanceGaps(listOf(seen("gmail:a:1", 1, a), seen("gmail:a:2", 5, c), seen("gmail:a:3", 60, b))).isEmpty())
    }

    @Test fun notificationOnlyMatching() {
        val email = txn("Sent Rs.250.00 From HDFC Bank A/C *1234 To X On 01/12/26 Ref 111111111")
        val sameNotif = TransactionParser.parseContent("Rs 250.00 debited from A/c XX1234 to X") as ParseResult.Transaction
        val extraNotif = TransactionParser.parseContent("₹40 paid to Chai Point from A/c XX1234") as ParseResult.Transaction
        assertNotNull(extraNotif)
        val only = Analysis.notificationOnly(
            notifications = listOf(seen("notif:10", 2, sameNotif), seen("notif:11", 30, extraNotif)),
            emails = listOf(seen("gmail:a:1", 1, email)),
        )
        assertEquals(setOf("notif:11"), only)
    }

    @Test fun duplicatesPreferBankTierOverUpiAppEvenIfUpiArrivedEarlier() {
        val upiBody = "Paid Rs 250.00 to SHARMA TEA STALL. UPI Ref 634512987654"
        val bankBody = "Sent Rs.250.00 From HDFC Bank A/C *1234 To SHARMA TEA STALL On 01/12/26 Ref 634512987654"
        val upiTxn = txn(upiBody)
        val bankTxn = txn(bankBody)
        val dups = Duplicates.find(
            listOf(
                Duplicates.Item("gmail:a:upi1", 10_000L, upiBody, upiTxn, EmailSenderTier.UPI_APP),
                Duplicates.Item("gmail:a:bank1", 15_000L, bankBody, bankTxn, EmailSenderTier.BANK_OR_CARD),
            ),
        )
        assertEquals(setOf("gmail:a:upi1"), dups)
    }

    @Test fun fingerprintMasksNumbersAndScopesToSender() {
        val a = Fingerprint.of("hdfcbank.net", "AutoPay Alert! Rs.2810 will be deducted on 05/DEC/2026")
        val b = Fingerprint.of("HDFCBANK.NET", "AutoPay Alert! Rs.3100 will be deducted on 05/JAN/2027")
        val otherBank = Fingerprint.of("icicibank.com", "AutoPay Alert! Rs.3100 will be deducted on 05/JAN/2027")
        assertEquals(a, b)
        assertTrue(a != otherBank)
    }

    // HDFC credit card on UPI (RuPay): "Txn Rs.X On HDFC Bank Card NNNN At <vpa> by UPI <ref>".
    // Anonymised: card, VPA and reference numbers are made up.
    @Test fun hdfcCreditCardUpiTxn() {
        val t = txn(
            "Txn Rs.25.00\nOn HDFC Bank Card 1234\nAt *0000@ybl \nby UPI 600000000001\nOn 02-12\nNot You?\n" +
                "Call 18002586161/SMS BLOCK CC 1234 to 7308080808",
        )
        assertEquals(TxnKind.DEBIT, t.kind)
        assertEquals(25.0, t.amount, 0.001)
        assertEquals("1234", t.account)
        assertEquals("*0000@ybl", t.counterparty)
    }

    @Test fun hdfcCreditCardUpiTxnWithoutPayee() {
        val t = txn(
            "Txn Rs.37.91\nOn HDFC Bank Card 1234\nAt NA \nby UPI 600000000002\nOn 02-12\nNot You?\n" +
                "Call 18002586161/SMS BLOCK CC 1234 to 7308080808",
        )
        assertEquals(TxnKind.DEBIT, t.kind)
        assertEquals(37.91, t.amount, 0.001)
        assertEquals(null, t.counterparty)
    }

    // ---------- Savings & investments ----------

    private fun content(body: String, savingPayees: Set<String> = emptySet(), myAccounts: Set<String> = emptySet()) =
        TransactionParser.parseContent(body, myAccounts, emptySet(), savingPayees)

    private fun kindOf(body: String, savingPayees: Set<String> = emptySet()): TxnKind {
        val r = content(body, savingPayees)
        assertTrue("Expected a transaction but got $r for: $body", r is ParseResult.Transaction)
        return (r as ParseResult.Transaction).kind
    }

    @Test fun nachToIcclIsInvestment() {
        val t = txn("Rs.5000.00 debited from A/c XX1234 on 05-12-26 towards ACH D- ICCL MF SIP Ref 1234567")
        assertEquals(TxnKind.INVESTMENT, t.kind)
        assertTrue(t.outflow)
    }

    @Test fun nachToBseIsInvestment() {
        assertEquals(
            TxnKind.INVESTMENT,
            kindOf("Your A/c XX1234 is debited for INR 2,000.00 on 05/12/26 by NACH-DR BSE LIMITED. Avl Bal INR 40,000"),
        )
    }

    @Test fun upiToGrowwIsInvestment() {
        assertEquals(
            TxnKind.INVESTMENT,
            kindOf("Sent Rs.1000.00 From HDFC Bank A/C *1234 To NEXTBILLION TECHNOLOGY PRIVATE LIMITED On 05/12/26 Ref 634812094411"),
        )
    }

    @Test fun upiToZerodhaIsInvestment() {
        assertEquals(
            TxnKind.INVESTMENT,
            kindOf("Rs 10000 debited from a/c XX1234 on 05-12-26 to VPA zerodhabroking@hdfcbank (UPI Ref 123456). "),
        )
    }

    @Test fun rdAndPpfAreInvestments() {
        assertEquals(TxnKind.INVESTMENT, kindOf("Rs.3000 debited from your A/c XX1234 towards RD instalment for A/c XX9876 on 05-12-26"))
        assertEquals(TxnKind.INVESTMENT, kindOf("INR 5,000.00 debited from A/c XX1234 on 05-DEC-26 for PPF A/c XX4321 contribution"))
    }

    @Test fun otherSavingKeywordsAreInvestments() {
        assertEquals(TxnKind.INVESTMENT, kindOf("Rs.1500 debited from A/c XX1234 on 05-12-26 NPS Trust contribution PRAN 1100"))
        assertEquals(TxnKind.INVESTMENT, kindOf("Rs.2000 debited from A/c XX1234 on 05-12-26 towards Sukanya Samriddhi A/c"))
        assertEquals(TxnKind.INVESTMENT, kindOf("Rs.50000 debited from A/c XX1234 on 05-12-26 for Fixed Deposit opened"))
        assertEquals(TxnKind.INVESTMENT, kindOf("Rs.5000 debited from A/c XX1234 on 05-12-26 to PARAG PARIKH FINANCIAL ADVISORY"))
        assertEquals(TxnKind.INVESTMENT, kindOf("Rs.5000 debited from A/c XX1234 on 05-12-26 NACH-DR HDFC MUTUAL FUND"))
    }

    @Test fun savingPayeeFromSettingsIsInvestment() {
        val body = "Sent Rs.500.00 From HDFC Bank A/C *1234 To ASHA RAO On 05/12/26 Ref 634812094411"
        assertEquals(TxnKind.DEBIT, kindOf(body))
        assertEquals(TxnKind.INVESTMENT, kindOf(body, setOf("asha rao")))
    }

    @Test fun redemptionCreditIsInvestmentInflow() {
        val r = content("Rs.25,000.00 credited to A/c XX1234 on 05-12-26 by NEFT from ICICI PRUDENTIAL MUTUAL FUND")
        r as ParseResult.Transaction
        assertEquals(TxnKind.INVESTMENT, r.kind)
        assertTrue(!r.outflow)
    }

    @Test fun nachLoansInsuranceAndShopsStayDebit() {
        assertEquals(TxnKind.DEBIT, kindOf("Rs 12,500 debited from A/c XX1234 on 05-12-26 towards ACH D- BAJAJ FINANCE LTD EMI"))
        assertEquals(TxnKind.DEBIT, kindOf("INR 2,100 debited from A/c XX1234 on 05-12-26 by NACH LIC OF INDIA premium"))
        assertEquals(TxnKind.DEBIT, kindOf("Sent Rs.250.00 From HDFC Bank A/C *1234 To SWIGGY On 05/12/26 Ref 634812094412"))
        assertEquals(TxnKind.DEBIT, kindOf("Rs.500 spent on HDFC Bank Card x9012 at SIPPY STORES on 05-12-26"))
        assertEquals(TxnKind.DEBIT, kindOf("Rs.800 spent on HDFC Bank Card x9012 at CAMSTORE on 05-12-26"))
    }

    @Test fun unitsAllottedIsIgnored() {
        val r = content("Dear Investor, 45.123 units allotted in SBI Bluechip Fund-Reg-G at NAV 85.12 for Rs.5000 SIP on 05-Dec-2026")
        assertEquals(IgnoreReason.INVESTMENT_CONFIRMATION, (r as ParseResult.Ignored).reason)
    }

    @Test fun ownTransferMentioningRdStaysSelfTransfer() {
        val r = content(
            "Rs.3000 debited from A/c XX1234 on 05-12-26 and credited to A/c XX9876 RD instalment",
            myAccounts = setOf("1234", "9876"),
        )
        assertEquals(TxnKind.SELF_TRANSFER, (r as ParseResult.Transaction).kind)
    }

    @Test fun namesLikeBrokerOrNpsWordsStaySpending() {
        for (payee in listOf("DHAN SINGH", "PRAN FOODS")) {
            val body = "Sent Rs.250.00 From HDFC Bank A/C *1234 To $payee On 05/12/26 Ref 634812094411"
            assertEquals(payee, TxnKind.DEBIT, txn(body).kind)
        }
    }
}
