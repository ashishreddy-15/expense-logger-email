package dev.expenselogger.email.core.parser

import org.junit.Assert.assertEquals
import org.junit.Test

class HighlightsTest {
    private fun marked(body: String): List<String> {
        val t = TransactionParser.parseContent(body, ParserConfig()) as ParseResult.Transaction
        return Highlights.find(body, t).map { body.substring(it) }
    }

    @Test fun upiDebitMarksAmountPayeeAndAccount() {
        val body = "Sent Rs.349.00 From HDFC Bank A/C *1234 To SWIGGY On 03/12/26 Ref 123456789012 Not You? Call 18002586161"
        assertEquals(listOf("Rs.349.00", "*1234", "SWIGGY"), marked(body))
    }

    @Test fun balanceWithTheSameFigureIsNotMarkedFirst() {
        val body = "Rs 500.00 debited from a/c XX5678 on 03-12-26 to VPA shop@okaxis. Avl Bal Rs 500.00"
        val m = marked(body)
        assertEquals("Rs 500.00", m.first())
        assertEquals(1, m.count { it.startsWith("Rs") })
    }

    @Test fun payeeSpanningALineBreakIsFound() {
        val body = "INR 1,299.00 spent on card XX9012 at MYNTRA\nDESIGNS on 03-12-26. Avl Lmt INR 50,000"
        val t = TransactionParser.parseContent(body, ParserConfig()) as ParseResult.Transaction
        val ranges = Highlights.find(body, t)
        assertEquals("INR 1,299.00", body.substring(ranges.first()))
        val cp = requireNotNull(t.counterparty) { "parser found no payee" }
        assertEquals(cp.lowercase(), body.substring(ranges.last()).replace('\n', ' ').lowercase())
    }

    @Test fun accountDigitsInsideALongerNumberAreNotMarked() {
        val t = ParseResult.Transaction(TxnKind.DEBIT, 20.0, true, "1234", null, null, null, null, false)
        assertEquals(emptyList<IntRange>(), Highlights.find("Ref 9912345 paid", t))
    }

    @Test fun missingValuesGiveNoMarks() {
        val t = ParseResult.Transaction(TxnKind.DEBIT, 77.0, true, null, "NOBODY", null, null, null, false)
        assertEquals(emptyList<IntRange>(), Highlights.find("Rs 20 debited", t))
    }
}
