package dev.expenselogger.email.core.parser

import org.junit.Assert.*
import org.junit.Test

class AccountEndingTest {
    @Test fun parenthesizedAndPlainEndingsIdentifyTheCardOrAccount() {
        for (label in listOf("RuPay Credit Card (ending 9001)", "Credit Card (ending with 9001)",
            "Card (ending in XX9001)", "account number (ending with 9001)",
            "Card ending with 9001", "A/C (ending 9001)", "Card ( ENDING WITH *9001 )")) {
            val result = TransactionParser.parseContent("INR 125 debited from your $label.") as ParseResult.Transaction
            assertEquals(label, "9001", result.account)
        }
    }

    @Test fun endingIsAppliedToOwnAccountFiltering() {
        val body = "INR 125 debited from your RuPay Credit Card (ending with 9001)."
        assertEquals("9001", (TransactionParser.parseContent(body, ParserConfig(myAccounts = setOf("9001"))) as ParseResult.Transaction).account)
        assertEquals(ParseResult.Ignored(IgnoreReason.NOT_MY_ACCOUNT),
            TransactionParser.parseContent(body, ParserConfig(myAccounts = setOf("9002"))))
    }

    @Test fun unrelatedEndingNumbersAreNotAccounts() {
        for (suffix in listOf("Offer ending 9001", "Reference ending with 9001", "postcard 9001", "Call 18000009001")) {
            assertNull((TransactionParser.parseContent("INR 125 debited. $suffix") as ParseResult.Transaction).account)
        }
    }
}
